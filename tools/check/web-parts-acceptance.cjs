"use strict";

// M43c browser acceptance (optional tool, like web-m16-acceptance.cjs): drives the parts of a command in the real Weditor page in a
// real Chromium against the dev mock server: several ways to type it, subcommands at any depth, what follows a failure, the search
// that chooses an action, and "Try it", which says which way takes a line. At a laptop's 150% scale, on a phone and on a wide
// screen, in both languages and themes, and for somebody who may only look.
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_PARTS_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every step.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP M43 parts browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "dark", scaled: true },
  phone: { width: 390, height: 844, locale: "en", theme: "light", touch: true },
  small: { width: 320, height: 640, locale: "vi", theme: "dark", touch: true, font: "Verdana" },
  wide: { width: 1920, height: 1080, locale: "en", theme: "light" },
  viewer: { width: 1280, height: 720, locale: "en", theme: "dark", viewer: true }
};
var wanted = (process.env.VC_PARTS_RUNS || Object.keys(RUNS).join(",")).split(",");
var results = [];

function check(ok, name, extra) {
  results.push(!!ok);
  console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : ""));
}

function startServer(port) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, { VC_MOCK_PARTS: "1" }) });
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
  var how = RUNS[id], base = "http://localhost:" + port, server = await startServer(port);
  var browser = await playwright.chromium.launch({ args: how.scaled ? ["--force-device-scale-factor=1.5", "--window-size=" + (how.width + 16) + "," + (how.height + 140)] : [] });
  var context = await browser.newContext(Object.assign({ reducedMotion: "reduce" }, how.scaled ? { viewport: null } : { viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch }));
  await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale, how.theme]);
  var page = await context.newPage(), errors = [], step = 0;
  page.setDefaultTimeout(8000);
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : typeof extra === "string" ? extra : JSON.stringify(extra).slice(0, 700)); }

  // Nothing in the definition is cut, stands outside it, or shows the key of a text
  async function look(name, scan) {
    await page.waitForTimeout(120);
    var faults = await page.evaluate(function () {
      var out = [], detail = document.getElementById("detail"), box = detail.getBoundingClientRect();
      detail.querySelectorAll(".act-tree *, .try-host *, .command-args *").forEach(function (e) {
        var style = getComputedStyle(e), r = e.getBoundingClientRect();
        if (r.width < 2 || style.visibility === "hidden" || style.opacity === "0" || e.closest("svg, .offscreen, [hidden]")) return;
        if (e.scrollWidth > e.clientWidth + 1 && e.clientWidth && style.display !== "inline" && style.textOverflow !== "ellipsis" && !e.matches("input, textarea, pre, .btn-label") && !e.querySelector(".pick-items, .btn-label")) out.push("cut: " + e.tagName + "." + e.className + " " + e.scrollWidth + ">" + e.clientWidth);
        if (r.right > box.right + 1) out.push("outside: " + e.tagName + "." + e.className + " " + Math.round(r.right) + ">" + Math.round(box.right));
      });
      var key = /\b(ui|diag|registry|preview)\.[a-z]+\.[A-Za-z.]+/.exec(detail.textContent);
      if (key) out.push("key shown: " + key[0]);
      if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
      return out.slice(0, 5);
    });
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + String(++step).padStart(2, "0") + "-" + name.replace(/[^a-z0-9]+/gi, "-") + ".png") });
    if (scan && axeSource) {
      await page.evaluate(function (source) { if (!window.axe) (0, eval)(source); }, axeSource);
      faults = faults.concat(await page.evaluate(async function () {
        var found = await axe.run(document.getElementById("detail"), { runOnly: ["wcag2a", "wcag2aa", "wcag21aa"] });
        return found.violations.map(function (v) { return "axe " + v.id + ": " + v.nodes.slice(0, 2).map(function (n) { return n.target.join(" ") + " " + ((n.any[0] || {}).message || ""); }).join("; "); });
      }));
    }
    say(!faults.length, name + ": everything is whole and in its place", faults);
  }
  async function open(kind, name) {
    await page.evaluate(function (to) { navigateToDefinition(to[0], to[1]); }, [kind, name]);
    await page.waitForFunction(function (name) { return state.detail && state.detail.name === name && treeHere() && (state.kind !== "commands" || tree.parts); }, name);
    await page.waitForTimeout(150);
  }
  async function yaml(name) { return page.evaluate(async function (name) { var body = await api("/api/commands/" + name + "/yaml"); return String(body.draft || body.yaml || body.text || JSON.stringify(body)); }, name || "warp"); }
  async function quiet() { await page.waitForFunction(function () { return !state.busy; }); await page.evaluate(function () { return tree.saving; }); await page.waitForTimeout(80); }
  function lines() { return page.evaluate(function () { return tree.parts.parts.map(function (row) { return row.line; }); }); }
  // a tool of a branch: on a narrow page it stands in a menu
  async function tool(part, icon) {
    await page.evaluate(function (to) {
      var row = treePart(to[0]), label = t("ui.way." + to[1], { line: row.line });
      var found = Array.prototype.filter.call(document.getElementById(partId(to[0])).querySelectorAll(":scope > .way-head button, :scope > .way-head .block-menu button"), function (b) { return b.getAttribute("aria-label") === label; })[0];
      if (!found) throw new Error("no tool " + label);
      found.click();
    }, [part, icon]);
  }
  async function confirmed() { await page.locator(".confirm-dialog .danger, .confirm-dialog .primary").first().click(); await page.waitForSelector(".confirm-dialog", { state: "detached" }); }

  try {
    await page.goto(base + "/dev-login" + (how.viewer ? "?role=viewer" : "") + "#vc-workspace=" + encodeURIComponent('{"kind":"commands"}'));
    await page.waitForSelector("#list .row-name", { timeout: 10000 });
    if (how.font) await page.evaluate(function (font) { document.styleSheets[0].insertRule("* { font-family: " + font + " !important; }", 0); }, how.font);

    if (how.viewer) {
      await page.evaluate(function () { navigateToDefinition("commands", "warp"); });
      await page.waitForSelector("#still-parts .read-way");
      var still = await page.evaluate(function () { return { ways: document.querySelectorAll("#still-parts .read-way").length, words: document.getElementById("still-parts").textContent, buttons: document.querySelectorAll("#still-parts button:not(.block-open)").length }; });
      say(still.ways === 7 && /\/warp set place <name>/.test(still.words) && !still.buttons, "somebody who may only look reads every way and every subcommand, without a button", still);
      await look("only looking", true);
      throw null;
    }

    // ---- what is there
    await open("commands", "warp");
    var there = await page.evaluate(function () {
      var main = document.querySelectorAll("#action-editor .ways.is-main > .way");
      return { ways: Array.prototype.map.call(main, function (way) { return way.querySelector(".way-open").textContent.trim(); }), title: document.querySelector("#stage-run .stage-title, #stage-run .stage-head").textContent, chips: document.querySelectorAll("#way--u2 > .way-head .act-chip").length, icons: document.querySelectorAll("#way--u1 .block-icon.is-drawn svg").length };
    });
    say(there.ways.length === 4 && /^\/warp <place>$/.test(there.ways[1]) && /<place> <who>/.test(there.ways[2]), "the name alone, two more ways to type it and what follows a failure, each a branch", there);
    say(/3/.test(there.title) && there.chips === 2 && there.icons === 2, "the head of the actions counts the ways; permission and conditions stand beside theirs; every action has its icon", there);
    await look("ways", true);
    var wire = await page.evaluate(function () {
      var svg = document.querySelectorAll("#detail .wire-rings > *").length, dots = document.querySelectorAll("#action-editor .way-dot").length;
      return { drawn: svg, dots: dots };
    });
    say(wire.drawn > 0 && wire.dots === 4, "the line goes through the head of each branch", wire);

    // ---- another way to type it
    await page.locator("#action-editor .ways.is-main > .ways-foot .way-add").click();
    await page.waitForSelector("#way--u3 .use-arg");
    say(await page.evaluate(function () { return document.activeElement && document.activeElement.classList.contains("use-name"); }), "a new way opens with its first argument, ready for its name");
    await page.keyboard.type("Số Lần");
    await page.keyboard.press("Tab");
    await quiet();
    say(await page.inputValue("#way--u3 .use-name") === "so_lan", "a name typed with accents and a space becomes one that works", await page.inputValue("#way--u3 .use-name"));
    await page.evaluate(function () { var s = document.getElementById("use-type-0"); s.value = "number"; s.dispatchEvent(new Event("change", { bubbles: true })); });
    await page.locator("#way--u3 .use-more").fill("1-64");
    await page.locator("#way--u3 .use-more").blur();
    await page.locator("#way--u3 .use-free input").check();
    await page.locator("#way--u3 .use-value").fill("5");
    await page.locator("#way--u3 .use-value").blur();
    await quiet();
    var written = await yaml();
    say(written.indexOf("[so_lan:number(1-64)=5]") >= 0, "its kind, its range and what it is when it is left out are in the draft", written);
    say((await lines())[2] === "/warp [so_lan]", "the head of the branch reads as it is typed", await lines());
    await look("an argument", true);

    // ---- what a way is set to
    await page.locator("#way--u3 [data-part-link='permission']").click();
    await page.locator("#part-field-permission").fill("warp.many");
    await page.locator("#part-field-permission").blur();
    await page.locator("#way--u3 [data-part-link='more']").click();
    await page.locator("#way--u3 [data-part-link='missing']").click();
    await page.waitForSelector("#how-part-field-missing", { state: "attached" });
    await page.evaluate(function () { var s = document.getElementById("how-part-field-missing"); s.value = "usage"; s.dispatchEvent(new Event("change", { bubbles: true })); });
    await quiet();
    written = await yaml();
    say(/permission: warp\.many/.test(written) && (written.match(/missing: "?true/g) || []).length === 2, "a permission, and that the right way to type it is told, are saved as they are chosen", written);
    await look("settings of a way");
    await page.locator("#way--u3 .way-done").click();

    // ---- an action of its own
    await page.locator("#way--u3 .act-plus").first().click();
    await page.waitForSelector("#way--u3 .pick-input");
    await look("the search", true);
    await page.locator("#way--u3 .pick-input").fill(how.locale === "vi" ? "đếm số" : "countdown");
    var found = await page.evaluate(function () { return Array.prototype.map.call(document.querySelectorAll("#way--u3 .pick-item .pick-name"), function (n) { return n.textContent; }); });
    say(found.length >= 1 && found.length < 6, "a word about what it does finds the kind of action", found);
    await page.locator("#way--u3 .pick-input").fill("zzzz");
    say(await page.locator("#way--u3 .pick-none").textContent() !== "", "and says so when there is none");
    await page.locator("#way--u3 .pick-input").fill(how.locale === "vi" ? "tin nhan chat" : "chat message");
    await page.keyboard.press("Enter");
    await page.waitForSelector("#way--u3 #action-field-message");
    await page.fill("#action-field-message", "<green>%so_lan% times");
    await page.locator("#way--u3 .action-submit").click();
    await quiet();
    await page.waitForSelector("#way--u3 .blocks > .block");
    say(/%so_lan% times/.test(await yaml()) && await page.locator("#way--u1 .blocks > .block").count() === 2, "the action goes to the way it was added to, and to no other", await yaml());

    // ---- its tools
    await tool("#3", "copy");
    await page.waitForSelector("#way--u4");
    await quiet();
    say((await lines()).filter(function (one) { return one === "/warp [so_lan]"; }).length === 2, "a way is copied with everything in it", await lines());
    await tool("#4", "up");
    await quiet();
    await tool("#3", "remove");
    await confirmed();
    await quiet();
    say((await lines()).filter(function (one) { return one === "/warp [so_lan]"; }).length === 1, "and removed after asking", await lines());

    // ---- if it fails
    await page.evaluate(function () { var b = document.querySelector("#way-on-failure > .way-head button[aria-label*='" + tx(commandSlots()[0].label) + "']"); b.click(); });
    await confirmed();
    await quiet();
    say(!/on_failure/.test(await yaml()) && !await page.locator("#way-on-failure").count(), "what follows a failure can be taken out as a whole");

    // ---- subcommands
    if (!await page.locator("#sub-row-set").isVisible()) await page.locator("#sub-fold .stage-head").click();
    await page.waitForSelector("#sub-row-set");
    await look("subcommands", true);
    await page.evaluate(function () { document.querySelectorAll("#sub-row-set .ways-foot .way-add")[0].click(); });
    await page.fill("#sub-name", "bad name");
    await page.keyboard.press("Enter");
    await page.waitForFunction(function () { return !state.busy && document.querySelector(".toast, .validation.error, #nested-subcommands-validation:not(:empty)"); });
    say((await lines()).indexOf("/warp set bad name") < 0, "a name with a space is refused");
    await page.evaluate(function () { document.querySelectorAll(".toast").forEach(function (n) { n.remove(); }); });
    if (!await page.locator("#sub-name").count()) await page.evaluate(function () { document.querySelectorAll("#sub-row-set .ways-foot .way-add")[0].click(); });
    await page.fill("#sub-name", "colour");
    await page.keyboard.press("Enter");
    await page.waitForSelector("#way-set--colour");
    await quiet();
    say(/colour:/.test(await yaml()) && (await lines()).indexOf("/warp set colour") >= 0, "a subcommand of a subcommand stands in its place", await lines());
    await page.locator("#way-set--colour > .way-head > .way-open").click();
    await page.waitForSelector("#part-name");
    await page.fill("#part-name", "color");
    await page.locator("#part-name").blur();
    await page.waitForSelector("#way-set--color #part-name");
    say(/color:/.test(await yaml()) && !/colour/.test(await yaml()), "it is renamed, with the name in its own line", await yaml());
    await page.evaluate(function () { var s = document.getElementById("part-type"); s.value = "server"; s.dispatchEvent(new Event("change", { bubbles: true })); });
    await page.waitForSelector("#way-set--color #part-field-server", { state: "attached" });
    await quiet();
    say(await page.evaluate(function () { return treePart("set/color").type; }) === "server", "it can be of another kind");
    await look("a subcommand of another kind");
    await page.locator("#way-set--color .way-done").click();
    await tool("set/color", "remove");
    if (await page.locator(".confirm-dialog").count()) await confirmed();
    await quiet();
    say(!await page.locator("#way-set--color").count(), "and it goes again");

    // ---- the command's own arguments, beside its text
    await page.evaluate(function () { document.querySelector(".command-args .way-add").click(); });
    await page.locator(".command-args .use-name").fill("where");
    await page.locator(".command-args .use-name").blur();
    say(await page.inputValue("#field-command") === "/warp [where:word]", "an argument added in a row is written into the text of the command", await page.inputValue("#field-command"));
    await quiet();
    await page.evaluate(function () { var s = document.getElementById("how-field-missing"); s.value = "usage"; s.dispatchEvent(new Event("change", { bubbles: true })); });
    await quiet();
    written = await yaml();
    say(/\[where:word\]/.test(written) && /\n {0,4}missing: "?true/.test(written), "both the arguments and what is said when one is missing are saved for the command itself", written);
    await page.fill("#field-command", "/warp [there:server] [n:number(1-9)?]");
    say(await page.locator(".command-args .use-arg").count() === 2 && await page.locator(".command-args .use-more").inputValue() === "1-9", "and what is typed there stands in the rows");
    await look("arguments of the command");
    await page.fill("#field-command", "/warp");

    // ---- which way takes a line
    await page.evaluate(function () { document.getElementById("detail-tab-try").click(); });
    var dialog = page.locator(".confirm-dialog");
    if (await dialog.count()) await dialog.locator("button").last().click();
    await page.waitForSelector("#dryrun-line");
    await page.fill("#dryrun-line", "/warp shop Alex");
    await page.waitForFunction(function () { var on = document.querySelector(".try-way.is-taken"); return on && /<who>/.test(on.textContent); });
    var tried = await page.evaluate(function () { return Array.prototype.map.call(document.querySelectorAll(".try-way"), function (n) { return n.textContent; }); });
    say(/place = shop/.test(tried.join("|")) && /who = Alex/.test(tried.join("|")), "while a line is typed the page says which way takes it, and what was read", tried);
    await page.fill("#dryrun-line", "/warp nowhere");
    await page.waitForFunction(function () { return !document.querySelector(".try-way.is-taken") && document.querySelector(".try-said"); });
    say(/nowhere/.test(await page.locator(".try-ways").textContent()), "and why none does", await page.locator(".try-ways").textContent());
    await look("trying a line", true);
    await page.fill("#dryrun-line", "/warp mine");
    await page.locator("#dryrun-run").click();
    await page.waitForSelector(".dryrun-card.is-pass");
    say(await page.locator(".dryrun-steps > li").count() === 2, "what it would do is what that way does", await page.locator(".dryrun-card").textContent());

    // ---- a kind of command without a list
    await open("commands", "who");
    say(!await page.locator("#stage-run").isVisible(), "a command that does its own thing shows no list of actions");
    await look("a list of players", true);
    await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).catch(function () {}); });
    await page.evaluate(function () { state.draft = null; });
    await open("commands", "spawn");
    await page.evaluate(function () { (document.getElementById("detail-tab-what") || document.querySelector("#detail [role=tab]")).click(); });
    await look("a short command");

    // ---- a short form as a list of actions
    say(await page.locator(".full-form-link").isVisible(), "a short form can be turned into actions");
    await page.locator(".full-form-link").click();
    await page.waitForSelector(".full-form-dialog .diff-add");
    var change = await page.evaluate(function () {
      var box = document.querySelector(".full-form-dialog").getBoundingClientRect(), list = document.querySelector(".full-form"), text = function (kind) { return Array.prototype.map.call(list.querySelectorAll(kind), function (n) { return n.textContent.slice(1).trim(); }); };
      return { inside: box.left >= 0 && box.right <= innerWidth + .5 && box.top >= 0 && box.bottom <= innerHeight + .5, wide: Math.abs(list.getBoundingClientRect().width - box.width) < 3, gone: text(".diff-del"), come: text(".diff-add"), notes: text2() };
      function text2() { return Array.prototype.map.call(document.querySelectorAll(".full-form-dialog li"), function (n) { return n.textContent; }).join(); }
    });
    say(change.inside && change.wide && change.gone.join() === "type: server,server: lobby" && change.come[0] === "actions:" && change.come.indexOf("- type: connect") > 0 && / /.test(change.notes), "the lines that go and come are shown first, and what is different then", change);
    await look("a short command as actions, shown first");
    await page.locator(".full-form-dialog .apply-actions .link").click();
    say(!await page.locator(".full-form-dialog").count() && /type: server/.test(await yaml("spawn")), "to cancel changes nothing");
    await page.locator(".full-form-link").click();
    await page.locator(".full-form-dialog .primary").click();
    await page.waitForSelector("#way-on-failure");
    await quiet();
    written = await yaml("spawn");
    say(!/type: server/.test(written) && /actions:\n\s+- type: connect\n\s+server: lobby/.test(written) && !await page.locator(".full-form-link").count(), "then it is a list of actions", written);
    var room = await page.evaluate(function () {
      var mid = function (n) { var b = n.getBoundingClientRect(); return [(b.left + b.right) / 2, (b.top + b.bottom) / 2]; }, plus = mid(document.querySelector("#action-editor .act-tree > .act-add > .act-plus > .btn-icon")), dot = mid(document.querySelector("#way-on-failure .way-dot"));
      return { down: dot[1] - plus[1], needs: 13 + dot[0] - document.querySelector("#stage-run .stage-kicker").getBoundingClientRect().left };
    });
    say(room.down >= room.needs + 30, "and the line has the room to come back before the next branch leaves it", room);
    await look("a short command as actions", true);
    await open("triggers", "after-welcome");
    await look("a trigger");
  } catch (e) {
    if (e) {
      if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
      say(false, "the run reached its end", String(e && e.message).split("\n").slice(0, 3).join(" ") + " " + String(e.stack).split("\n").filter(function (l) { return /web-parts/.test(l); })[0]);
    }
  }
  say(!errors.length, "no script errors", errors.slice(0, 3));
  await browser.close();
  server.kill();
}

(async function () {
  try { await (await playwright.chromium.launch()).close(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var port = 21200 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nM43 parts browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error("HARNESS ERROR", e); process.exit(2); });
