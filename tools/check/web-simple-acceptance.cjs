"use strict";

// Simple first browser acceptance (optional tool, like web-text-acceptance.cjs): drives the real Weditor page in a real
// Chromium against the dev mock server. Covers M40d: a command or a trigger shows the parts it uses, the empty ones wait under
// More options with a line that says when they are wanted; one that holds a value, unsaved text or an error is never out
// of sight; what is brought out stays for the visit; "Always show every part"; and the YAML view, of what is saved and of the
// open draft, and typing there: the keys, slips with their line, and that no text is lost. At a laptop's 150% scale, on a wide screen, on a phone and on a very small one with a wide font, in both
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
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, { VC_MOCK_MAX_ACTIONS: "100" }, env || {}) });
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
    // what still fades in has other colours for the moment
    await page.waitForFunction(function () { return document.getAnimations().every(function (a) { return a.playState !== "running" || a.effect.getComputedTiming().endTime === Infinity; }); }, null, { timeout: 3000 }).catch(function () {});
    var found = await page.evaluate(function (where) {
      var out = [], box = document.querySelector(where).getBoundingClientRect();
      if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
      if (/\b(ui|diag|nav|preset)\.[a-z]+\.?[A-Za-z.]+|\{[a-z]+[:}]/.test(document.querySelector(where).textContent)) out.push("a text key or a placeholder is shown");
      if (box.left < -1 || box.right > innerWidth + 1) out.push("beside the screen");
      document.querySelectorAll(where + " *").forEach(function (e) {
        var r = e.getBoundingClientRect(), style = getComputedStyle(e);
        if (r.width < 3 /* read aloud only */ || style.visibility === "hidden" || e.closest("svg, .offscreen, .more-plus") /* on the line beside the page */ || e.closest(".pick-say") /* one line, whole when it is pointed at */) return;
        if (r.right > box.right + 1 || r.left < box.left - 11) /* a flat button's text is in line with the page, not its frame */ out.push("outside: " + (e.className || e.tagName));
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
    await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).catch(function () { return null; }); });
    await page.reload();
    await page.waitForSelector("#detail-tabs, #overview-host .ov-tiles");
  }
  // which parts can be seen, and which are listed under More options
  function parts() {
    return page.evaluate(function () {
      function seen(id) { var node = document.getElementById(id); return !!node && node.getClientRects().length > 0; }
      var groups = {};
      document.querySelectorAll("#trigger-settings .trigger-settings-advanced").forEach(function (fold) { groups[fold.dataset.flowGroup] = fold.getClientRects().length > 0; });
      return {
        away: Array.from(document.querySelectorAll("#stage-more .pick-item")).map(function (b) { return b.dataset.id; }).join(),
        why: Array.from(document.querySelectorAll("#stage-more .pick-say")).every(function (w) { return w.textContent.length > 10; }),
        when: !!groups["Only when"], limits: !!groups["Per-player limits"], after: seen("stage-after"), subs: seen("sub-fold"),
        ways: Array.from(document.querySelectorAll("#action-editor .ways.is-main > .way")).map(function (way) { return way.id.replace("way-", ""); }).join(),
        adds: Array.from(document.querySelectorAll("#part-adds .way-add, #action-editor .ways.is-main > .ways-foot .way-add")).filter(function (add) { return add.getClientRects().length; }).length,
        fields: Array.from(document.querySelectorAll("#form-fields .field-control")).filter(function (box) { return box.getClientRects().length; })
          .map(function (box) { var field = box.querySelector("[id^=field-]"); return field ? field.id.slice(6).replace(/-control$/, "") : box.firstElementChild.id.replace("trigger-field-", ""); }).join(),
        last: Array.from(document.querySelectorAll("#stages > .stage")).pop().dataset.stage, more: seen("stage-more")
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
    var got = await until(function (p) { return p.away === "conditions,once,while-running,on_failure,on_error"; }, "the empty parts of a trigger are under More options");
    say(got.after && !got.when && !got.limits && !got.ways && !got.adds && got.last === "more" && got.why, "what it uses is shown, and nothing else", got);
    say(await page.getAttribute("#stage-more .stage-head", "aria-expanded") === "false", "More options starts folded");
    var named = await page.locator("#stage-more .stage-detail").textContent();
    say(named.split(" \u00b7 ").length === 5 && named.indexOf(vi ? "Khi th\u1ea5t b\u1ea1i" : "On failure") > 0, "its line names what is in it", named);
    await page.waitForTimeout(150);
    var bad = await faults("#detail");
    say(!bad.length, "nothing is cut or beside the page", bad);
    await picture("trigger");
    var tabs = await page.evaluate(function () {
      var bar = document.getElementById("detail-tabs"), all = Array.from(bar.children).map(function (tab) { return tab.getBoundingClientRect(); });
      return { count: all.length, fits: bar.scrollWidth <= bar.clientWidth + 1, line: all.every(function (r) { return Math.abs(r.top - all[0].top) < 2; }), high: Math.max.apply(null, all.map(function (r) { return r.height; })),
        name: document.getElementById("detail-tab-runs").getAttribute("aria-label") };
    });
    say(tabs.count === 4 && tabs.fits && tabs.line && (tabs.high < 50 || id === "small"), "four tabs fit in one line", tabs);
    say(tabs.name === await words("ui.detailTabs.runs"), "a short name is read aloud in full", tabs);

    await unfold(true);
    await page.locator("#stage-more").scrollIntoViewIfNeeded();
    bad = await faults("#stage-more", true);
    say(!bad.length, "More options has no fault", bad);
    var edges = await page.evaluate(function () { return ["#stage-more .stage-kicker", "#stage-more .pick-input", "#stage-more .pick-icon", "#more-all .switch-track"].map(function (one) { return Math.round(document.querySelector(one).getBoundingClientRect().left); }); });
    say(edges.every(function (edge) { return Math.abs(edge - edges[0]) <= 1; }), "its search, what it offers and the switch start under its title", edges);
    await picture("more");
    await press('#stage-more .pick-item[data-id="conditions"]');
    got = await until(function (p) { return p.when && p.away === "once,while-running,on_failure,on_error"; }, "a press brings a part out");
    var at = await page.evaluate(function () { var fold = document.querySelector("#trigger-settings .trigger-settings-advanced:not(.in-more)"); return { open: fold.open, focus: fold.contains(document.activeElement) }; });
    say(at.open && at.focus && await inView("#trigger-settings .trigger-settings-advanced:not(.in-more)"), "it is open, on the screen and has the focus", at);
    bad = await faults("#stage-when");
    say(!bad.length, "it fits where it is", bad);
    await picture("conditions");
    say(await page.locator("#stage-more .pick").isVisible(), "the search stays open for the next one");
    await page.locator("#stage-more .pick-input").focus();
    await page.keyboard.type(vi ? "that bai" : "failure");
    await page.keyboard.press("Enter");
    got = await until(function (p) { return p.ways === "on-failure" && p.away === "once,while-running,on_error"; }, "what follows a failure comes as a branch, by keyboard too");
    say(await page.evaluate(function () { return !!document.querySelector("#way-on-failure .pick") && document.getElementById("way-on-failure").contains(document.activeElement); }), "it asks what is done then", await focus());
    await page.waitForTimeout(150);
    bad = await faults("#stage-run");
    say(!bad.length, "the branch fits", bad);
    await page.keyboard.press("Escape");
    await until(function (p) { return p.ways === "on-failure"; }, "it stays when the search is closed");
    await press("#enabled-toggle"); // the page is drawn again
    await page.waitForTimeout(500);
    await until(function (p) { return p.when && p.ways === "on-failure"; }, "and when the page is drawn again");
    await press("#enabled-toggle");
    await page.waitForTimeout(400);

    // ---- every part ----
    await unfold(true);
    await press("#more-all");
    got = await until(function (p) { return p.when && !p.limits && p.after && p.ways === "on-failure" && p.adds === 3 && !p.away; }, "every part is shown on request, what holds nothing as a word to press");
    say(await focus() === "more-all" && await page.getAttribute("#more-all", "aria-checked") === "true", "the switch keeps the focus", await focus());
    await page.reload();
    await page.waitForSelector("#stage-more");
    got = await until(function (p) { return !p.when && !p.limits && !p.ways && p.adds === 5; }, "the browser remembers it");
    say(await page.getAttribute("#stage-more .stage-head", "aria-expanded") === "true", "and that More options was open");
    await open("commands", "spawn");
    await until(function (p) { return p.fields === "command,aliases,permission,cooldown,conditions,refused,missing,once,max_times,confirm,warmup,sound,server,message" && p.subs && !p.away; }, "for commands as well");
    await press("#more-all");
    await until(function (p) { return p.away === "aliases,permission,cooldown,conditions,refused,missing,once,max_times,confirm,warmup,sound,message,usages,subcommands" && p.fields === "command,server"; }, "and puts them away again");

    // ---- a command ----
    await page.waitForTimeout(100);
    bad = await faults("#stages", true);
    say(!bad.length, "a command has no fault", bad);
    await picture("command");
    await press('#stage-more .pick-item[data-id="aliases"]');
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
    got = await until(function (p) { return p.subs && p.away === "aliases,permission,cooldown,conditions,refused,missing,once,max_times,confirm,warmup,sound,usages"; }, "subcommands that exist are shown");
    await open("commands", "spawn");
    await until(function (p) { return p.fields === "command,server"; }, "opened again, the empty field is away");
    await press('#stage-more .pick-item[data-id="subcommands"]');
    await until(function (p) { return p.subs; }, "subcommands come out");
    say(await page.evaluate(function () { return document.getElementById("sub-fold").contains(document.activeElement); }), "with the focus in them", await focus());

    // ---- never out of sight ----
    await page.evaluate(function () { markValidationTarget(document.getElementById("field-cooldown"), "ERROR", "cooldown"); });
    await until(function (p) { return p.fields === "command,cooldown,server"; }, "a field with an error is shown");
    await page.evaluate(function () { clearValidationMark(document.getElementById("field-cooldown")); });
    await press('#stage-more .pick-item[data-id="permission"]');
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
    got = await until(function (p) { return p.when && p.away === "while-running,on_failure,on_error"; }, "only the parts that can be used there are listed");
    say(!got.after && !got.limits, "what cannot be used there is not on the page", got);
    await open("triggers", "after-welcome");
    await until(function (p) { return p.away === "conditions,once,while-running,on_failure,on_error,then" && !p.after; }, "the triggers that follow are an option too");
    await press('#stage-more .pick-item[data-id="then"]');
    say(await focus() === "trigger-field-then" && await inView("#trigger-field-then"), "they come out with the focus in the field", await focus());
    await press('#stage-more .pick-item[data-id="on_error"]');
    await until(function (p) { return p.ways === "on-error"; }, "and what follows an error as a branch");

    // ---- when it starts again before it is over (M43b) ----
    await discard();
    // chooses as a person does, and tells what the field holds once it is saved
    async function choose(field, value) {
      await press("#" + field + "-control");
      var place = await page.evaluate(function (ask) { return Array.from(document.getElementById(ask[0]).options).findIndex(function (one) { return one.value === ask[1]; }); }, [field, value]);
      await page.locator("#" + field + "-control-listbox [role=option]").nth(place).click();
      await page.waitForFunction(function (ask) { var node = document.getElementById(ask[0]); return !state.busy && state.draft && node && node.value === ask[1] && !node.hasAttribute("data-unsaved-input"); }, [field, value]).catch(function () {});
      return page.evaluate(function (id) { var node = document.getElementById(id); return [node.value, node.getAttribute("data-unsaved-input"), !!state.draft].join(); }, field);
    }
    await open("triggers", "on-interval");
    say(await choose("trigger-field-start", "join") === "join,,true", "a choice that is saved is not marked as unsaved");
    if (await page.getAttribute("#stage-more .stage-head", "aria-expanded") !== "true") await unfold(true);
    await press('#stage-more .pick-item[data-id="while-running"]');
    say(await inView("#trigger-field-while-running-control"), "a trigger: what happens when it starts again comes out");
    say(await choose("trigger-field-while-running", "restart") === "restart,,true", "it is saved as chosen");
    say(await page.evaluate(async function () { return (await api("/api/triggers/on-interval/yaml")).yaml.indexOf("while-running: restart") > 0; }), "in the file's own words");
    bad = await faults("#detail");
    say(!bad.length, "it fits", bad);
    await picture("while-running");
    say(await choose("trigger-field-while-running", "") === ",,true", "and taken back");
    await discard();
    await open("commands", "spawn");
    await discard(); // the draft of the command from further up, which would ask first
    await open("commands", "welcome");
    if (await page.getAttribute("#stage-more .stage-head", "aria-expanded") !== "true") await unfold(true);
    await press('#stage-more .pick-item[data-id="while-running"]');
    var chosen = await choose("field-while-running", "queue");
    say(chosen === "queue,,true", "a command has it too", chosen);
    await discard();

    // ---- the button beside the events stays under the mouse ----
    if (!how.touch) {
      await open("triggers", "on-first-join");
      await page.waitForTimeout(400);
      var places = [];
      for (var chip of await page.locator(".event-chip").all()) {
        await chip.hover();
        await page.waitForTimeout(150);
        places.push(await page.evaluate(function () { var r = document.getElementById("trigger-events-toggle").getBoundingClientRect(); return Math.round(r.left * 2) + "/" + Math.round(r.top * 2); }));
      }
      await page.hover("#trigger-events-toggle");
      await page.waitForTimeout(150);
      places.push(await page.evaluate(function () { var r = document.getElementById("trigger-events-toggle").getBoundingClientRect(); return Math.round(r.left * 2) + "/" + Math.round(r.top * 2); }));
      say(places.length > 1 && new Set(places).size === 1, "the button that adds an event does not move away from the mouse", places);
    }

    // ---- a limit that is switched off ----
    await press("#configs-tab");
    var runs = page.locator("#config-chain-max-runs");
    await runs.scrollIntoViewIfNeeded();
    say(!await page.locator(".config-none").count() || !await page.locator(".config-none").first().isVisible(), "a limit on the runs of a chain has no words beside it");
    await runs.fill("0");
    say(await page.locator(".config-none").first().isVisible() && await page.locator(".config-none").first().textContent() === await words("configs.field.maxRunsNone") && await runs.evaluate(function (node) { return node.checkValidity(); }), "0 is allowed, and says what it means");
    bad = await faults(".config-field:has(.config-none)");
    say(!bad.length, "the words fit", bad);
    await picture("no-limit");
    bad = await faults("#configs-bar");
    say(!bad.length, "and the bar with its buttons is all on the screen", bad);
    await runs.fill("100");
    say(!await page.locator(".config-none").first().isVisible(), "and they go with it");
    await open("triggers", "on-leave");

    // ---- a full list ----
    await discard();
    await open("triggers", "on-leave");
    await page.evaluate(async function () {
      for (var i = 1; i < 99; i++) await api("/api/triggers/on-leave/actions", { method: "POST", body: { op: "copy", index: 0, slot: "actions" } });
    });
    await page.reload();
    await page.waitForSelector("#action-block-99");
    var adder = "#action-add > .act-plus", typed = "#action-fields #action-field-message", full = await words("ui.actionEditor.limitReached", { count: 100, max: 100 });
    say(await page.isVisible(adder) && (await page.textContent("#action-editor")).indexOf(full) < 0, "99 of 100 actions: one more can be added");
    await press(adder);
    await press("#action-add .pick-item[data-id='message']");
    await page.fill(typed, "the one too many");
    await page.evaluate(function () { mutate({ op: "copy", index: 0 }); });
    await page.waitForSelector("#action-block-100");
    await page.waitForFunction(function () { return !state.busy; });
    say(await page.isVisible(typed) && await page.inputValue(typed) === "the one too many", "text that was typed when the list became full stays in sight");
    await press("#action-add .action-submit");
    var refused = await words("diag.actionParser.tooManyActions", { count: 101, max: 100 });
    await page.waitForFunction(function (text) { return document.body.textContent.indexOf(text) >= 0; }, refused).catch(function () { });
    say((await page.textContent("body")).indexOf(refused) >= 0 && await page.locator("#action-editor .blocks > li").count() === 100, "adding it is refused, with the reason");
    await page.locator("#action-add .form-actions button:not(.primary, .action-move)").click();
    say(!await page.isVisible("#action-add") && (await page.textContent("#action-editor")).indexOf(full) >= 0, "a full list says so and offers no other one");
    await page.locator("#action-block-100 .block-open").scrollIntoViewIfNeeded();
    await press("#action-block-100 .block-open");
    var form = await page.waitForSelector("#action-block-100 #action-field-message", { timeout: 2500 }).catch(function () { return null; });
    say(form && await form.isVisible(), "an action of a full list opens for editing");
    if (form) {
      bad = await faults("#action-block-100");
      say(!bad.length, "its form fits", bad);
      await form.fill("changed at the limit");
      await picture("full-list");
      await press("#action-block-100 .action-submit");
      await page.waitForFunction(function () { return !state.busy && document.querySelector("#action-block-100 .preview").textContent.indexOf("changed at the limit") >= 0; }).catch(function () { });
      say((await page.textContent("#action-block-100 .preview")).indexOf("changed at the limit") >= 0 && await page.locator("#action-editor .blocks > li").count() === 100, "it is saved, and there are still 100");
      say(!await page.isVisible(".add-form") && await page.evaluate(function () { return document.activeElement === document.querySelector("#action-block-100 .block-open"); }), "the form closes and its line has the focus", await focus());
    }
    await page.evaluate(function () { mutate({ op: "remove", index: 0 }); });
    await page.waitForFunction(function () { return !state.busy && !document.getElementById("action-block-100"); });
    say(await page.isVisible(adder), "with room again, one can be added");
    await discard();

    // ---- YAML ----
    await open("triggers", "on-first-join");
    await press("#does-view-yaml");
    await page.waitForSelector("#definition-yaml");
    var yaml = await page.locator("#definition-yaml").textContent(), hint = await page.locator("#yaml-hint").textContent();
    say(/^triggers:\n  on-first-join:\n    on:\n/.test(yaml) && yaml.indexOf("title: First time?") > 0, "What it does shows the definition as YAML", yaml);
    say(!await page.locator("#does-form").isVisible() && await page.getAttribute("#does-view-yaml", "aria-pressed") === "true" && await page.getAttribute("#does-view-form", "aria-pressed") === "false", "in place of the form");
    say(hint === await words("ui.yaml.saved", { file: "triggers/on-first-join.yml" }), "and says where it is saved", hint);
    var keys = await page.locator("#definition-yaml .yaml-key").allTextContents();
    say(keys.join().indexOf("triggers,on-first-join,on,actions,type,title") === 0, "its keys are marked", keys);
    bad = await faults("#detail", true);
    say(!bad.length, "the YAML view has no fault", bad);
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
    say(/^commands:\n  reload_all:/.test(await page.locator("#definition-yaml").textContent()), "the view stays for the next definition");
    await press("#detail-tab-links");
    say(!await page.locator("#does-views").isVisible(), "the other tabs have no switch");
    await press("#detail-tab-does");
    say(await page.locator("#definition-yaml").isVisible(), "and it is still the YAML on the way back");
    await page.evaluate(function () { flowJump("#stages", null); });
    say(await page.locator("#stages").isVisible() && !await page.locator("#definition-yaml").isVisible(), "a jump to a part of the form shows the form");
    await press("#does-view-yaml");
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
    await page.waitForSelector("#does-yaml > p");
    say(!await page.locator("#yaml-copy").count(), "what cannot be shown is said in its place");
    await page.unroute("**/api/commands/spawn/yaml");
    await press("#does-view-form");
    await press("#does-view-yaml");
    await page.waitForSelector("#definition-yaml");
    say(true, "the next look asks again");

    // ---- typing it ----
    // The coloured text and the field over it wrap alike: their heights are the same whatever is in them.
    function layers() {
      return page.evaluate(function () {
        var area = document.getElementById("yaml-text"), paint = document.querySelector(".yaml-paint"), lines = paint.children;
        area.style.height = "0"; area.style.minHeight = "0";
        var tall = area.scrollHeight, box = paint.getBoundingClientRect(), last = lines[lines.length - 1].getBoundingClientRect();
        area.style.height = ""; area.style.minHeight = "";
        return { same: Array.from(lines, function (line) { return line.textContent; }).join("") === area.value + "\n", field: tall, paint: Math.round(last.bottom - box.top + 14), wide: area.clientWidth === paint.clientWidth };
      });
    }
    async function typing(name) {
      await open("commands", name);
      if (!await page.locator("#does-yaml").isVisible()) await press("#does-view-yaml");
      await page.waitForSelector("#yaml-edit");
      await press("#yaml-edit");
    }
    var text = function () { return page.inputValue("#yaml-text"); };
    var caret = function (after) { return page.evaluate(function (after) { var a = document.getElementById("yaml-text"), at = a.value.indexOf(after) + after.length; a.focus(); a.setSelectionRange(at, at); }, after); };
    await discard(); // the draft of another one would ask first, as with a form
    await typing("broadcast");
    var was = await text();
    say(await focus() === "yaml-text" && /^commands:\n  broadcast:\n/.test(was) && await page.locator("#yaml-hint").textContent() === await words("ui.yaml.typing", { name: "broadcast" }), "Edit opens the same text to type in", was);
    bad = await faults("#does-yaml", true);
    say(!bad.length, "it fits, and the accessibility rules hold", bad);
    await picture("typing");
    await press("#yaml-cancel");
    say(await focus() === "yaml-edit" && await page.locator("#definition-yaml").count() === 1, "Cancel goes back without a question when nothing was typed", await focus());
    await press("#yaml-edit");
    await caret("command: /broadcast");
    await page.keyboard.press("Enter");
    await page.keyboard.type("aliases: [bc]");
    say((await text()).indexOf("    command: /broadcast\n    aliases: [bc]\n") > 0, "a new line stands under the one before", await text());
    await caret("actions:");
    await page.keyboard.press("Enter");
    await page.keyboard.type("- type: delay");
    await page.keyboard.press("Enter");
    await page.keyboard.type("delay: 1s");
    say((await text()).indexOf("    actions:\n      - type: delay\n        delay: 1s\n") > 0, "and further in after a key and in a list", await text());
    await page.keyboard.press("Shift+Tab");
    say((await text()).indexOf("\n      delay: 1s\n") > 0, "Shift+Tab moves the line out");
    await page.keyboard.press("Home");
    await page.keyboard.press("Tab");
    say((await text()).indexOf("\n        delay: 1s\n") > 0 && await focus() === "yaml-text", "Tab in", await text());
    await page.keyboard.press("ControlOrMeta+a");
    await page.keyboard.press("Tab");
    say(/^  commands:\n    broadcast:\n/.test(await text()), "several lines at once");
    await page.keyboard.press("Shift+Tab");
    await page.keyboard.press("ControlOrMeta+z");
    say(/^  commands:/.test(await text()), "and Undo takes back one step", await text());
    await page.keyboard.press("ControlOrMeta+z");
    say(/^commands:\n  broadcast:/.test(await text()), "and the next", await text());
    await page.keyboard.press("Escape");
    await page.keyboard.press("Tab");
    say(await focus() !== "yaml-text", "Escape, then Tab leaves the text", await focus());
    await page.fill("#yaml-text", was.replace("    enabled", "    # Xin chào mọi người, đây là một ghi chú rất dài để xem các dòng xuống hàng giống nhau ở cả hai lớp chữ 🎉 https://example.com/" + "rất-dài-".repeat(14) + "\n    note: |\n      be: kind\n\n    enabled"));
    var both = await layers();
    say(both.same && both.wide && Math.abs(both.field - both.paint) <= 1, "the colours lie exactly under the text", both);
    await picture("typing-long");

    await page.fill("#yaml-text", was.replace(/message: "[^"]*"/, "message: note: this"));
    await press("#yaml-put");
    await page.waitForSelector(".yaml-line.is-wrong");
    var said = await page.locator("#yaml-error").textContent(), row = await page.evaluate(function () { return Array.from(document.querySelectorAll(".yaml-line")).findIndex(function (line) { return line.classList.contains("is-wrong"); }) + 1; });
    say(said === await words("ui.yaml.atLine", { line: row, message: await words("diag.yamlEdit.colon") }) && row === 7 && await page.getAttribute("#yaml-text", "aria-invalid") === "true" && await focus() === "yaml-text", "a slip is said with its line, and the caret is there", [said, row]);
    bad = await faults("#does-yaml", true);
    say(!bad.length, "that fits too", bad);
    var seen = await page.evaluate(function () { var e = document.getElementById("yaml-error").getBoundingClientRect(), b = document.getElementById("yaml-put").getBoundingClientRect(), top = document.elementFromPoint(b.left + b.width / 2, b.top + b.height / 2); return [e.top > 0, b.bottom <= innerHeight, !!top && !!top.closest("#yaml-put")]; });
    say(seen.every(Boolean), "the message and the buttons are in sight", seen);
    await picture("typing-wrong");
    await page.keyboard.type(" ");
    say(await page.locator("#yaml-error").textContent() === "" && !await page.locator(".yaml-line.is-wrong").count(), "typing on clears it");

    // what is typed is not lost: another draw of the page, a way out, a reload
    var mine = was.replace("Restart in 5 minutes", "Restart in 9 minutes").replace("    type:", "    # mine\n    type:");
    await page.fill("#yaml-text", mine);
    await page.evaluate(function () { return loadDetail({ name: "broadcast" }); });
    say(await text() === mine, "drawing the definition again keeps the text");
    await page.evaluate(function () { guardUnsaved(function () { navShowDefinitions("commands", "spawn"); }); });
    await page.waitForSelector("#confirm-overlay-host");
    await press("#confirm-overlay-host button.link");
    say(await text() === mine, "leaving asks first");
    await press("#yaml-cancel");
    await page.waitForSelector("#confirm-overlay-host");
    await press("#confirm-overlay-host button.link");
    say(await text() === mine, "and so does Cancel");
    await page.waitForTimeout(600);
    page.once("dialog", function (dialog) { dialog.accept(); });
    await page.reload();
    await page.waitForSelector("#recovery-restore");
    await press("#recovery-restore");
    await page.waitForFunction(function (mine) { var a = document.getElementById("yaml-text"); return a && a.value === mine; }, mine);
    say(true, "a reload offers it again");
    await page.focus("#yaml-text");
    await page.keyboard.press("ControlOrMeta+Enter");
    await page.waitForFunction(function () { var box = document.getElementById("definition-yaml"); return box && /9 minutes/.test(box.textContent); });
    say(await page.locator("#definition-yaml").textContent() === mine.trim() && await page.locator("#yaml-hint").textContent() === await words("ui.yaml.draft", { file: "commands/broadcast.yml" }), "it goes into the draft as it was typed", await page.locator("#definition-yaml").textContent());
    await page.waitForFunction(function () { return !document.getElementById("draft-panel").classList.contains("hidden") && !state.busy; });
    say(!await page.evaluate(function () { return hasUnsavedInput(); }), "and nothing is left unsaved in the page");
    await press("#does-view-form");
    say(/9 minutes/.test(await page.locator("#detail-panel-does").textContent()), "the form shows it as well");
    say(await page.locator("#does-form").isVisible() && !await page.locator("#definition-yaml").isVisible(), "and the YAML is away");

    // somebody else, or another tab, was faster
    await press("#does-view-yaml");
    await page.waitForSelector("#yaml-edit");
    await press("#yaml-edit");
    await page.evaluate(function () { return api("/api/commands/broadcast/field", { method: "POST", body: { field: "command", value: "/broadcast [text]" } }); });
    await page.fill("#yaml-text", mine.replace("9 minutes", "1 minute"));
    await press("#yaml-put");
    await page.waitForFunction(function () { return document.getElementById("yaml-error").textContent; });
    say(await page.locator("#yaml-error").textContent() === await words("diag.yamlEdit.changed") && /1 minute/.test(await text()), "typed over an older text it is refused, and stays to be copied", await page.locator("#yaml-error").textContent());
    await press("#yaml-cancel");
    await page.waitForSelector("#confirm-overlay-host");
    await press("#confirm-overlay-host button.primary");
    await page.waitForSelector("#definition-yaml");

    // a long one stays quick to type in
    var pace = await page.evaluate(async function (big) {
      yamlTyping = null;
      var panel = document.getElementById("does-yaml");
      yamlTyping = { owner: yamlOwner(), got: { yaml: big, stamp: "" }, text: big };
      drawYamlEditor(panel);
      var area = document.getElementById("yaml-text"), times = [];
      area.focus();
      for (var i = 0; i < 12; i++) {
        area.setSelectionRange(9000, 9000);
        var from = performance.now();
        document.execCommand("insertText", false, "x");
        panel.getBoundingClientRect().height;
        times.push(performance.now() - from);
      }
      var count = document.querySelectorAll(".yaml-line").length;
      area.value = big;
      forgetYamlTyping(); discardUnsavedInputs(panel); panel.textContent = ""; syncYaml();
      times.sort(function (a, b) { return a - b; });
      return { usual: Math.round(times[6]), worst: Math.round(times[11]), lines: count };
    }, "commands:\n  broadcast:\n    actions:\n" + "      - type: message\n        message: hello there\n".repeat(500));
    // the usual one: a machine that pauses once says nothing about the page
    say(pace.usual < 300 && pace.lines === 1004, "a thousand lines stay quick to type in: " + pace.usual + " ms a letter", pace);
    await discard();

    // ---- somebody who may only look ----
    var viewer = await context.newPage();
    await viewer.goto(base + "/dev-login?role=viewer");
    await viewer.waitForSelector("#overview-host .ov-tiles");
    await viewer.evaluate(function () { navShowDefinitions("triggers", "on-join"); loadList(); });
    await viewer.waitForSelector("#detail-tabs");
    say(!await viewer.locator("#stage-more").count(), "somebody who may only look is offered nothing to add");
    await viewer.click("#does-view-yaml");
    await viewer.waitForSelector("#definition-yaml");
    say(/after-welcome/.test(await viewer.locator("#definition-yaml").textContent()) && !await viewer.locator("#yaml-edit").count(), "and can read the YAML, not type in it");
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
