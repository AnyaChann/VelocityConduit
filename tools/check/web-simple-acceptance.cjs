"use strict";

// Simple first browser acceptance (optional tool, like web-text-acceptance.cjs): drives the real Weditor page in a real
// Chromium against the dev mock server. Covers M40d: a command or a trigger shows the parts it uses, the empty ones wait under
// More options with a line that says when they are wanted; one that holds a value, unsaved text or an error is never out
// of sight; what is brought out stays for the visit; "Always show every part"; and the YAML tab, of what is saved and of the
// open draft. At a laptop's 150% scale, on a wide screen, on a phone and on a very small one with a wide font, in both
// languages and themes.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_SIMPLE_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Simple first browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark" },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana" }
};
var wanted = (process.env.VC_SIMPLE_RUNS || Object.keys(RUNS).join(",")).split(",");
var results = [];

function check(ok, name, extra) {
  results.push(!!ok);
  console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : ""));
}

function startServer(port, env) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, env || {}) });
  process.on("exit", function () { try { server.kill(); } catch (e) { /* already gone */ } });
  return new Promise(function (resolve, reject) {
    (function wait(left) {
      http.get("http://localhost:" + port + "/", function (res) { res.resume(); resolve(server); }).on("error", function () {
        if (left <= 0) reject(new Error("the mock server did not start")); else setTimeout(function () { wait(left - 1); }, 150);
      });
    })(40);
  });
}

async function run(id, port) {
  var how = RUNS[id], base = "http://localhost:" + port, vi = how.locale === "vi";
  var server = await startServer(port, how.env);
  // a real scaled display, not only a larger device pixel ratio
  var browser = await playwright.chromium.launch({ args: how.scaled ? ["--force-device-scale-factor=1.5", "--window-size=" + (how.width + 16) + "," + (how.height + 140)] : [] });
  var context = await browser.newContext(Object.assign({ reducedMotion: "reduce" }, how.scaled ? { viewport: null } : { viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch }));
  await context.addInitScript(function (set) {
    localStorage.setItem("vc-weditor-locale", set[0]);
    localStorage.setItem("vc-weditor-theme", set[1]);
    if (set[2]) addEventListener("DOMContentLoaded", function () { document.styleSheets[0].insertRule("* { font-family: " + set[2] + " !important; }", 0); });
  }, [how.locale, how.theme, how.font || ""]);
  var page = await context.newPage(), errors = [], step = 0;
  page.setDefaultTimeout(8000);
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of [45]\d\d|ERR_FAILED/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : typeof extra === "string" ? extra : JSON.stringify(extra).slice(0, 900)); }
  async function picture(name) { if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + String(++step).padStart(2, "0") + "-" + name + ".png") }); }
  async function press(selector) { if (how.touch) await page.tap(selector); else await page.click(selector); }
  function focus() { return page.evaluate(function () { var a = document.activeElement; return a.id || a.className || a.tagName; }); }

  // what a person would see as broken in the panel, and what the accessibility rules find
  async function faults(where, scan) {
    await page.waitForTimeout(60);
    var found = await page.evaluate(function (where) {
      var out = [], box = document.querySelector(where).getBoundingClientRect();
      if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
      if (/\b(ui|diag|nav|preset)\.[a-z]+\.?[A-Za-z.]+|\{[a-z]+[:}]/.test(document.querySelector(where).textContent)) out.push("a text key or a placeholder is shown");
      if (box.left < -1 || box.right > innerWidth + 1) out.push("beside the screen");
      document.querySelectorAll(where + " *").forEach(function (e) {
        var r = e.getBoundingClientRect(), style = getComputedStyle(e);
        if (r.width < 3 /* read aloud only */ || style.visibility === "hidden" || e.closest("svg, .offscreen")) return;
        if (r.right > box.right + 1 || r.left < box.left - 1) out.push("outside: " + (e.className || e.tagName));
        if (!e.children.length && e.textContent && style.display !== "inline" && e.clientWidth && e.scrollWidth > e.clientWidth + 1) out.push("cut: " + e.textContent.slice(0, 40));
      });
      return Array.from(new Set(out)).slice(0, 6);
    }, where);
    if (scan && axeSource) {
      await page.evaluate(function (source) { if (!window.axe) (0, eval)(source); }, axeSource);
      found = found.concat(await page.evaluate(async function (where) {
        var rules = await axe.run(document.querySelector(where), { runOnly: ["wcag2a", "wcag2aa", "wcag21aa"] });
        return rules.violations.map(function (v) { return "axe " + v.id + ": " + v.nodes.slice(0, 2).map(function (n) { return n.target.join(" "); }).join(", "); });
      }, where));
    }
    return found;
  }
  function words(key, params) { return page.evaluate(function (ask) { return t(ask[0], ask[1]); }, [key, params || {}]); }
  async function open(kind, name) {
    await page.evaluate(function (go) { navShowDefinitions(go[0], go[1]); state.revealSelection = true; loadList(); }, [kind, name]);
    await page.waitForFunction(function (name) { var h = document.querySelector("#detail h2"); return h && h.textContent === name && document.getElementById("detail-tabs"); }, name);
    await page.waitForTimeout(150);
  }
  async function discard() { // what is typed and not saved yet would come back
    await page.evaluate(function () { document.activeElement.blur(); });
    await page.waitForTimeout(500);
    await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).catch(function () { return null; }).then(function () { location.reload(); }); });
    await page.waitForLoadState("load");
    await page.waitForSelector("#detail-tabs, #overview-host .ov-tiles");
  }
  // which parts can be seen, and which are listed under More options
  function parts() {
    return page.evaluate(function () {
      function seen(id) { var node = document.getElementById(id); return !!node && node.getClientRects().length > 0; }
      var groups = {};
      document.querySelectorAll("#trigger-settings .trigger-settings-advanced").forEach(function (fold) { groups[fold.dataset.flowGroup] = fold.getClientRects().length > 0; });
      return {
        away: Array.from(document.querySelectorAll(".more-part")).map(function (b) { return b.id.replace("more-part-", ""); }).join(),
        why: Array.from(document.querySelectorAll(".more-part-why")).every(function (w) { return w.textContent.length > 10; }),
        when: !!groups["Only when"], limits: !!groups["Per-player limits"], after: seen("stage-after"), subs: seen("sub-fold"),
        tabs: Array.from(document.querySelectorAll(".slot-tab")).filter(function (tab) { return tab.getClientRects().length; }).map(function (tab) { return tab.id.replace("action-slot-tab-", ""); }).join(),
        fields: Array.from(document.querySelectorAll("#form-fields .field-control")).filter(function (box) { return box.getClientRects().length; })
          .map(function (box) { return box.querySelector("[id^=field-]").id.slice(6); }).join(),
        last: document.getElementById("stages").lastElementChild.dataset.stage, more: seen("stage-more")
      };
    });
  }
  async function until(test, name) {
    var got = null;
    for (var i = 0; i < 30; i++) { got = await parts(); if (test(got)) break; await page.waitForTimeout(80); }
    say(test(got), name, got);
    return got;
  }
  async function unfold(open) {
    if ((await page.getAttribute("#stage-more .stage-head", "aria-expanded") === "true") !== open) await press("#stage-more .stage-head");
  }
  function inView(selector) { return page.locator(selector).evaluate(function (node) { var r = node.getBoundingClientRect(); return r.height > 0 && r.top >= 0 && r.top < innerHeight; }); }

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#overview-host .ov-tiles");

    // ---- a trigger ----
    await open("triggers", "on-join");
    var got = await until(function (p) { return p.away === "conditions,once,on_failure,on_error"; }, "the empty parts of a trigger are under More options");
    say(got.after && !got.when && !got.limits && !got.tabs && got.last === "more" && got.why, "what it uses is shown, and one list of actions needs no tabs", got);
    say(await page.getAttribute("#stage-more .stage-head", "aria-expanded") === "false", "More options starts folded");
    var named = await page.locator("#stage-more .stage-detail").textContent();
    say(named.split(" \u00b7 ").length === 4 && named.indexOf(vi ? "Khi th\u1ea5t b\u1ea1i" : "On failure") > 0, "its line names what is in it", named);
    await page.waitForTimeout(150);
    var bad = await faults("#detail");
    say(!bad.length, "nothing is cut or beside the page", bad);
    await picture("trigger");
    var tabs = await page.evaluate(function () {
      var bar = document.getElementById("detail-tabs"), all = Array.from(bar.children).map(function (tab) { return tab.getBoundingClientRect(); });
      return { count: all.length, fits: bar.scrollWidth <= bar.clientWidth + 1, line: all.every(function (r) { return Math.abs(r.top - all[0].top) < 2; }), high: Math.max.apply(null, all.map(function (r) { return r.height; })),
        name: document.getElementById("detail-tab-runs").getAttribute("aria-label") };
    });
    say(tabs.count === 5 && tabs.fits && tabs.line && (tabs.high < 50 || id === "small"), "five tabs fit in one line", tabs);
    say(tabs.name === await words("ui.detailTabs.runs"), "a short name is read aloud in full", tabs);

    await unfold(true);
    await page.locator("#stage-more").scrollIntoViewIfNeeded();
    bad = await faults("#stage-more", true);
    say(!bad.length, "More options has no fault", bad);
    var edges = await page.evaluate(function () { return ["#stage-more .stage-kicker", ".more-part-name", "#more-all .switch-track"].map(function (one) { return Math.round(document.querySelector(one).getBoundingClientRect().left); }); });
    say(edges[0] === edges[1] && edges[1] === edges[2], "its lines start where its title does", edges);
    await picture("more");
    await press("#more-part-conditions");
    got = await until(function (p) { return p.when && p.away === "once,on_failure,on_error"; }, "a press brings a part out");
    var at = await page.evaluate(function () { var fold = document.querySelector("#trigger-settings .trigger-settings-advanced:not(.in-more)"); return { open: fold.open, focus: fold.contains(document.activeElement) }; });
    say(at.open && at.focus && await inView("#trigger-settings .trigger-settings-advanced:not(.in-more)"), "it is open, on the screen and has the focus", at);
    bad = await faults("#stage-when");
    say(!bad.length, "it fits where it is", bad);
    await picture("conditions");
    await page.locator("#more-part-on_failure").focus();
    await page.keyboard.press("Enter");
    got = await until(function (p) { return p.tabs === "actions,on_failure" && p.away === "once,on_error"; }, "a second list of actions comes with its tab, by keyboard too");
    say(await page.getAttribute("#action-slot-tab-on_failure", "aria-pressed") === "true" && await focus() === "action-slot-tab-on_failure", "it is the list that is open", await focus());
    await page.waitForTimeout(150);
    bad = await faults("#stage-run");
    say(!bad.length, "the tabs fit", bad);
    await press("#action-slot-tab-actions");
    await until(function (p) { return p.tabs === "actions,on_failure"; }, "it stays when the other list is opened");
    await press("#enabled-toggle"); // the page is drawn again
    await page.waitForTimeout(500);
    await until(function (p) { return p.when && p.tabs === "actions,on_failure"; }, "and when the page is drawn again");
    await press("#enabled-toggle");
    await page.waitForTimeout(400);

    // ---- every part ----
    await unfold(true);
    await press("#more-all");
    got = await until(function (p) { return p.when && p.limits && p.after && p.tabs === "actions,on_failure,on_error" && !p.away; }, "every part is shown on request");
    say(await focus() === "more-all" && await page.getAttribute("#more-all", "aria-checked") === "true", "the switch keeps the focus", await focus());
    await page.reload();
    await page.waitForSelector("#stage-more");
    got = await until(function (p) { return p.when && p.limits && p.tabs === "actions,on_failure,on_error"; }, "the browser remembers it");
    say(await page.getAttribute("#stage-more .stage-head", "aria-expanded") === "true", "and that More options was open");
    await open("commands", "spawn");
    await until(function (p) { return p.fields === "command,aliases,permission,cooldown,sound,server,message" && p.subs && !p.away; }, "for commands as well");
    await press("#more-all");
    await until(function (p) { return p.away === "aliases,permission,cooldown,sound,message,subcommands" && p.fields === "command,server"; }, "and puts them away again");

    // ---- a command ----
    await page.waitForTimeout(100);
    bad = await faults("#stages", true);
    say(!bad.length, "a command has no fault", bad);
    await picture("command");
    await press("#more-part-aliases");
    say(await focus() === "field-aliases" && await inView("#field-aliases"), "a field that was brought out has the focus", await focus());
    await page.keyboard.type("hub");
    await page.keyboard.press("Enter");
    await page.waitForFunction(function () { return state.draft && state.detail.form.fields.some(function (f) { return f.key === "aliases" && f.value === "hub"; }); });
    got = await until(function (p) { return p.fields === "command,aliases,server"; }, "it keeps its place once it holds a value");
    await page.fill("#field-aliases", "");
    await page.keyboard.press("Enter");
    await page.waitForFunction(function () { return state.detail.form.fields.some(function (f) { return f.key === "aliases" && !f.value; }); });
    await page.waitForTimeout(100);
    await until(function (p) { return p.fields === "command,aliases,server"; }, "emptied by hand, it stays for now");
    await open("commands", "info");
    got = await until(function (p) { return p.subs && p.away === "aliases,permission,cooldown,sound"; }, "subcommands that exist are shown");
    await open("commands", "spawn");
    await until(function (p) { return p.fields === "command,server"; }, "opened again, the empty field is away");
    await press("#more-part-subcommands");
    await until(function (p) { return p.subs; }, "subcommands come out");
    say(await page.evaluate(function () { return document.getElementById("sub-fold").contains(document.activeElement); }), "with the focus in them", await focus());

    // ---- never out of sight ----
    await page.evaluate(function () { markValidationTarget(document.getElementById("field-cooldown"), "ERROR", "cooldown"); });
    await until(function (p) { return p.fields === "command,cooldown,server"; }, "a field with an error is shown");
    await page.evaluate(function () { clearValidationMark(document.getElementById("field-cooldown")); });
    await press("#more-part-permission");
    await page.keyboard.type("vip.sp");
    await page.waitForFunction(function () { return Object.keys(localStorage).concat(Object.keys(sessionStorage)).some(function (key) { return ((localStorage.getItem(key) || "") + (sessionStorage.getItem(key) || "")).indexOf("vip.sp") >= 0; }); }).catch(function () { });
    await page.reload();
    await page.waitForSelector("#field-command");
    var recover = page.locator("#recovery-restore, .recovery-bar button, .recovery-banner button").first();
    if (await recover.count()) { await recover.click(); await page.waitForTimeout(300); }
    say(await page.inputValue("#field-permission") === "vip.sp" && await page.isVisible("#field-permission"), "text that was typed and not saved comes back in sight", [await page.inputValue("#field-permission"), await recover.count()]);
    await page.fill("#field-permission", "");
    await page.keyboard.press("Enter");
    await page.waitForTimeout(400);

    // ---- a trigger for the whole proxy ----
    await open("triggers", "on-schedule");
    got = await until(function (p) { return p.when && p.away === "on_failure,on_error"; }, "only the parts that can be used there are listed");
    say(!got.after && !got.limits, "what cannot be used there is not on the page", got);
    await open("triggers", "after-welcome");
    await until(function (p) { return p.away === "conditions,once,on_failure,on_error,then" && !p.after; }, "the triggers that follow are an option too");
    await press("#more-part-then");
    say(await focus() === "trigger-field-then" && await inView("#trigger-field-then"), "they come out with the focus in the field", await focus());
    await page.evaluate(function () { flowJump("#action-editor", "on_error"); });
    await until(function (p) { return p.tabs === "actions,on_error"; }, "a jump to a list brings it out");

    // ---- YAML ----
    await open("triggers", "on-first-join");
    await press("#detail-tab-yaml");
    await page.waitForSelector("#definition-yaml");
    var yaml = await page.locator("#definition-yaml").textContent(), hint = await page.locator("#yaml-hint").textContent();
    say(/^triggers:\n  on-first-join:\n    on:\n/.test(yaml) && yaml.indexOf("title: First time?") > 0, "the tab shows the definition as YAML", yaml);
    say(hint === await words("ui.yaml.saved", { file: "triggers/on-first-join.yml" }), "and says where it is saved", hint);
    var keys = await page.locator("#definition-yaml .yaml-key").allTextContents();
    say(keys.join().indexOf("triggers,on-first-join,on,actions,type,title") === 0, "its keys are marked", keys);
    bad = await faults("#detail", true);
    say(!bad.length, "the YAML tab has no fault", bad);
    await picture("yaml");
    await context.grantPermissions(["clipboard-read", "clipboard-write"], { origin: base });
    await press("#yaml-copy");
    await page.waitForTimeout(150);
    say((await page.evaluate(function () { return navigator.clipboard.readText(); })).replace(/\r/g, "").trim() === yaml.trim(), "it can be copied whole");
    await page.evaluate(function () { return api("/api/triggers/on-first-join/trigger", { method: "POST", body: { op: "field", field: "cooldown", value: "5m" } }).then(function (answer) { state.draft = answer.draft; renderDraftPanel(); }); });
    await page.waitForFunction(function () { return /cooldown: 5m/.test(document.getElementById("definition-yaml").textContent); });
    say(await page.locator("#yaml-hint").textContent() === await words("ui.yaml.draft", { file: "triggers/on-first-join.yml" }), "a change is in it at once, and it says that this is the draft");
    await open("commands", "reload_all");
    await page.waitForFunction(function () { var box = document.getElementById("definition-yaml"); return box && /subcommands:/.test(box.textContent); });
    say(/^commands:\n  reload_all:/.test(await page.locator("#definition-yaml").textContent()), "the tab stays open for the next definition");
    var long = "commands:\n  # a note: here\n  talk:\n    message: |\n      hello: you\n\n      # not a note\n    'to-run':\n      1:\n        command: say <click:run_command:/a>x\n      - 'a: b'\n      - \"q\": " + "word".repeat(120) + "\n";
    await page.route("**/api/commands/info/yaml", function (route) { return route.fulfill({ json: { file: "commands/default.yaml", yaml: long, comments: false, fromDraft: false } }); });
    await open("commands", "info");
    await page.waitForFunction(function () { var box = document.getElementById("definition-yaml"); return box && /talk/.test(box.textContent); });
    keys = await page.locator("#definition-yaml .yaml-key").allTextContents();
    say(await page.locator("#definition-yaml").textContent() === long.trim() && keys.join() === "commands,talk,message,'to-run',1,command,\"q\"", "text inside a block is not taken for keys", keys);
    say((await page.locator("#yaml-hint").textContent()).indexOf(await words("ui.yaml.noComments")) > 0, "comments that are left out are mentioned");
    bad = await faults("#detail");
    say(!bad.length, "a very long line stays on the page", bad);
    await page.route("**/api/commands/spawn/yaml", function (route) { return route.fulfill({ status: 422, json: { message: "It cannot be shown." } }); });
    await open("commands", "spawn");
    await page.waitForSelector("#detail-panel-yaml > p");
    say(!await page.locator("#yaml-copy").count(), "what cannot be shown is said in its place");
    await page.unroute("**/api/commands/spawn/yaml");
    await press("#detail-tab-does");
    await press("#detail-tab-yaml");
    await page.waitForSelector("#definition-yaml");
    say(true, "the next look asks again");

    // ---- somebody who may only look ----
    var viewer = await context.newPage();
    await viewer.goto(base + "/dev-login?role=viewer");
    await viewer.waitForSelector("#overview-host .ov-tiles");
    await viewer.evaluate(function () { navShowDefinitions("triggers", "on-join"); loadList(); });
    await viewer.waitForSelector("#detail-tabs");
    say(!await viewer.locator("#stage-more").count(), "somebody who may only look is offered nothing to add");
    await viewer.click("#detail-tab-yaml");
    await viewer.waitForSelector("#definition-yaml");
    say(/after-welcome/.test(await viewer.locator("#definition-yaml").textContent()), "and can read the YAML");
    await viewer.close();
  } catch (e) {
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
    say(false, "the run reached its end", String(e && e.stack).split("\n").slice(0, 6).join(" "));
  }
  say(!errors.length, "no script errors", errors.slice(0, 3));
  await browser.close();
  server.kill();
}

(async function () {
  try { await (await playwright.chromium.launch()).close(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var port = 23300 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nSimple first browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
