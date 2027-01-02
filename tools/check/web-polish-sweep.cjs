"use strict";

// M34b browser sweep (optional tool, like the other web-*.cjs checks): every Weditor screen at a phone, a laptop and a
// wide monitor width, in both themes and both languages, against the dev mock server. For each one it asks the page:
//   - is the page wider than the window?                      (a scroll bar sideways is a layout fault)
//   - does a control or a label run past the window's edge?  (cut off, or only reachable by scrolling sideways)
//   - is the text of a button or a badge clipped without an ellipsis?   (a word cut in half)
//   - does axe-core (WCAG 2 A and AA) find anything?
// It also visits the states that are not the happy path: no definitions, a server that does not answer, a session that
// ran out, and the read-only role. The result is the list of what a person would have seen on that screen.
//
// Not a substitute for a run against the real plugin on a real proxy. Needs `playwright` (with a Chromium); `axe-core`
// is used when present. With playwright missing it prints SKIP and exits 0, so the Java-only path never fails.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP M34b polish sweep: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var port = 20400 + Math.floor(Math.random() * 400);
var base = "http://localhost:" + port;
var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore" });
function stopServer() { try { server.kill(); } catch (e) { /* already gone */ } }
process.on("exit", stopServer);

function waitForServer(done, attempts) {
  http.get(base + "/", function (res) { res.resume(); done(); }).on("error", function () {
    if (attempts <= 0) { stopServer(); skip("the mock server did not start"); }
    setTimeout(function () { waitForServer(done, attempts - 1); }, 150);
  });
}
function setMode(mode) {
  return new Promise(function (resolve, reject) {
    http.get(base + "/__mock/mode/" + mode, function (res) { res.resume(); res.on("end", resolve); }).on("error", reject);
  });
}

var results = [];
// A plain address opens the Overview; this one opens the commands.
var COMMANDS = "#vc-workspace=" + encodeURIComponent('{"kind":"commands"}');
function check(ok, name, extra) { results.push(!!ok); console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : "")); }

// What the page itself can tell about its layout; runs inside the browser.
function layoutProblems() {
  var out = [];
  var width = window.innerWidth;
  var doc = document.documentElement;
  if (doc.scrollWidth > width + 1) out.push("the page is " + doc.scrollWidth + "px wide in a " + width + "px window");
  function label(el) {
    var id = el.id ? "#" + el.id : "";
    var cls = typeof el.className === "string" && el.className ? "." + el.className.trim().split(/\s+/).slice(0, 2).join(".") : "";
    return el.tagName.toLowerCase() + id + cls + " \"" + (el.innerText || el.getAttribute("aria-label") || "").trim().slice(0, 28) + "\"";
  }
  function insideScroller(el) {
    for (var p = el.parentElement; p && p !== document.body; p = p.parentElement) {
      var o = getComputedStyle(p).overflowX;
      if ((o === "auto" || o === "scroll" || o === "hidden") && p.scrollWidth > p.clientWidth + 1) return true;
      if (o === "hidden" || o === "clip") { if (p.getBoundingClientRect().right <= width + 1) return true; }
    }
    return false;
  }
  var controls = document.querySelectorAll("button, a[href], select, input, .badge, .chip, summary, label");
  for (var i = 0; i < controls.length && out.length < 12; i++) {
    var el = controls[i];
    var r = el.getBoundingClientRect();
    if (r.width === 0 || r.height === 0 || getComputedStyle(el).visibility === "hidden" || el.offsetParent === null) continue;
    if (r.right > width + 1 && !insideScroller(el)) out.push("runs past the window's right edge: " + label(el));
    var st = getComputedStyle(el);
    var clipsX = (st.overflowX === "hidden" || st.overflowX === "clip") && el.scrollWidth > el.clientWidth + 1;
    if (clipsX && st.textOverflow !== "ellipsis" && (el.innerText || "").trim() && el.tagName !== "SELECT" && el.tagName !== "INPUT") out.push("text clipped without an ellipsis: " + label(el));
  }
  return out;
}

async function openDefinition(p, kind, name) {
  await p.click('.tab[data-kind="' + kind + '"]');
  await p.waitForSelector("#list li", { state: "attached" });
  // M36d: on a phone a definition still open from before covers the list; its bar goes back to it. It comes back once the
  // list has been loaded, so wait for it when this page has opened one of this kind already.
  p.vcOpened = p.vcOpened || {};
  if (p.vcOpened[kind] && p.viewportSize().width <= 820) await p.waitForSelector("#detail-back", { state: "visible" }).catch(function () {});
  p.vcOpened[kind] = true;
  if (await p.locator("#detail-back").isVisible().catch(function () { return false; })) { await p.click("#detail-back"); await p.waitForTimeout(400); }
  await p.locator("#list").getByText(name, { exact: true }).first().click();
  await p.waitForSelector("#detail h2");
  await p.waitForTimeout(300);
}

var VIEWPORTS = [{ name: "phone", width: 390, height: 844 }, { name: "laptop", width: 1280, height: 800 }, { name: "wide", width: 1920, height: 1000 }];
var THEMES = ["light", "dark"];
var LANGUAGES = ["en", "vi"];

waitForServer(function () { (async function () {
  var browser;
  try { browser = await playwright.chromium.launch(); } catch (e) { stopServer(); skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }

  async function violations(page) {
    if (!axeSource) return [];
    await page.waitForTimeout(500); // entrance transitions: a half-faded element is a false contrast failure
    await page.evaluate(axeSource);
    var res = await page.evaluate(async function () { return await axe.run(document, { runOnly: { type: "tag", values: ["wcag2a", "wcag2aa"] } }); });
    return res.violations.map(function (v) { return v.id + " (" + v.impact + ") " + v.nodes[0].target.join(" "); });
  }

  async function open(viewport, theme, lang, role) {
    var context = await browser.newContext({ viewport: { width: viewport.width, height: viewport.height }, deviceScaleFactor: 1, reducedMotion: "reduce" });
    await context.addInitScript(function (s) { try { localStorage.setItem("vc-weditor-locale", s.lang); localStorage.setItem("vc-weditor-theme", s.theme); } catch (e) { /* storage refused */ } }, { lang: lang, theme: theme });
    context.setDefaultTimeout(5000);
    var page = await context.newPage();
    var errors = [];
    page.on("pageerror", function (e) { errors.push(String(e)); });
    await page.goto(base + "/dev-login" + (role === "viewer" ? "?role=viewer" : "") + COMMANDS);
    await page.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
    await page.waitForSelector("#list li", { timeout: 8000 }).catch(function () {});
    return { context: context, page: page, errors: errors };
  }

  async function inspect(page, label) {
    var layout = await page.evaluate(layoutProblems);
    var axe = await violations(page);
    check(layout.length === 0, label + ": layout", layout.slice(0, 4).join(" | "));
    check(axe.length === 0, label + ": axe-core finds nothing", axe.slice(0, 3).join(" | "));
  }

  // ---- the screens, at every width, in both themes and both languages ----
  await setMode("ok");
  var screens = [
    { name: "Commands, a definition open", go: function (p) { return openDefinition(p, "commands", "welcome"); } },
    { name: "Triggers, a definition open", go: function (p) { return openDefinition(p, "triggers", "on-join"); } },
    { name: "Configs", go: async function (p) { await p.click("#configs-tab"); await p.waitForTimeout(400); } },
    { name: "Backups", go: async function (p) { await p.click("#backups-tab"); await p.waitForTimeout(400); } },
    { name: "Help", go: async function (p) { await p.click("#help-tab"); await p.waitForTimeout(400); } },
    { name: "About", go: async function (p) { if (await p.locator("#about-tab").isVisible()) await p.click("#about-tab"); else { await p.click("#session-account"); await p.waitForTimeout(150); await inspect(p, "the account panel"); await p.click("#session-about"); } await p.waitForSelector(".about-page"); await p.waitForTimeout(400); } },
    { name: "Overview", go: async function (p) { await p.click("#overview-tab"); await p.waitForSelector("#ov-players"); await p.waitForTimeout(200); } },
    { name: "a draft waiting, with the review panel open", go: async function (p) {
      await openDefinition(p, "commands", "welcome");
      await p.click("#definition-menu"); await p.click("#definition-rename");
      await p.waitForSelector("#rename-definition-name");
      await p.fill("#rename-definition-name", "renamed-in-sweep");
      await p.click("#confirm-overlay-host .confirm-dialog .primary");
      await p.waitForSelector("#draft-panel:not(.hidden)"); // staging a rename also opens the review panel
      await p.waitForTimeout(800);
    } }
  ];
  // three at a time, each in a browser context of its own: they only read the mock server, whose mode stays "ok" here
  var combinations = [];
  VIEWPORTS.forEach(function (viewport) { THEMES.forEach(function (theme) { LANGUAGES.forEach(function (language) { combinations.push([viewport, theme, language]); }); }); });
  async function sweep() {
    while (combinations.length) {
      var next = combinations.shift(), label = next[0].name + " " + next[1] + " " + next[2];
      var s = await open(next[0], next[1], next[2], "editor");
      for (var k = 0; k < screens.length; k++) {
        var tag = label + " / " + screens[k].name;
        try { await screens[k].go(s.page); } catch (e) { check(false, tag + ": the screen opens", String(e.message).split("\n")[0]); continue; }
        await inspect(s.page, tag);
      }
      check(s.errors.length === 0, label + ": the page raised no script error", s.errors.join(" | "));
      await s.context.close();
    }
  }
  await Promise.all([sweep(), sweep(), sweep()]);

  // ---- the states that are not the happy path, in both languages, on a phone and a laptop ----
  var states = [
    { name: "read-only role", mode: "ok", role: "viewer" },
    { name: "no definitions", mode: "empty", role: "editor" },
    { name: "server error", mode: "error", role: "editor" },
    { name: "offline", mode: "offline", role: "editor" }
  ];
  for (var si = 0; si < states.length; si++) {
    for (var vi = 0; vi < 2; vi++) {
      for (var li = 0; li < LANGUAGES.length; li++) {
        var viewport = VIEWPORTS[vi === 0 ? 0 : 1];
        await setMode("ok");
        var ctx;
        try {
          ctx = await open(viewport, "dark", LANGUAGES[li], states[si].role);
        } catch (e) {
          check(false, states[si].name + " " + viewport.name + " " + LANGUAGES[li] + ": signs in", String(e.message).split("\n")[0]);
          continue;
        }
        await setMode(states[si].mode);
        await ctx.page.click('.tab[data-kind="triggers"]').catch(function () {});
        await ctx.page.waitForTimeout(900);
        await inspect(ctx.page, states[si].name + ", " + viewport.name + " " + LANGUAGES[li]);
        await ctx.context.close();
      }
    }
  }
  await setMode("ok");

  // ---- keyboard only: the new Rename / Delete buttons are reachable, show focus, and focus returns after the dialog ----
  var kb = await open(VIEWPORTS[1], "dark", "en", "editor");
  await openDefinition(kb.page, "commands", "welcome");
  // M36: Rename and Delete are in the definition's menu ("more" button): Tab reaches the button, Enter opens the menu on
  // its first item, the arrows move, Esc closes it; a dialog opened from it gives focus back to the button.
  var reached = null;
  await kb.page.focus("#detail");
  for (var press = 0; press < 40 && !reached; press++) {
    await kb.page.keyboard.press("Tab");
    var at = await kb.page.evaluate(function () {
      var a = document.activeElement;
      if (!a) return null;
      var st = getComputedStyle(a);
      return { id: a.id, outline: st.outlineStyle !== "none" && parseFloat(st.outlineWidth) > 0, shadow: st.boxShadow !== "none" };
    });
    if (at && at.id === "definition-menu") reached = at;
  }
  check(!!reached, "keyboard: Tab reaches the definition's menu button", JSON.stringify(reached));
  check(!!reached && (reached.outline || reached.shadow), "keyboard: the focused menu button shows a focus ring", JSON.stringify(reached));
  await kb.page.keyboard.press("Enter");
  await kb.page.waitForTimeout(200);
  var first = await kb.page.evaluate(function () { return document.activeElement && document.activeElement.id; });
  check(first === "definition-rename" && await kb.page.getAttribute("#definition-menu", "aria-expanded") === "true", "keyboard: Enter opens the menu on its first item (Rename)", String(first));
  await kb.page.keyboard.press("End");
  var last = await kb.page.evaluate(function () { return document.activeElement && document.activeElement.id; });
  check(last === "definition-delete", "keyboard: End moves to the last item (Delete)", String(last));
  await kb.page.keyboard.press("Escape");
  await kb.page.waitForTimeout(200);
  var closed = await kb.page.evaluate(function () { return document.activeElement && document.activeElement.id; });
  check(closed === "definition-menu" && await kb.page.getAttribute("#definition-menu", "aria-expanded") === "false", "keyboard: Esc closes the menu and focus returns to its button", String(closed));
  await kb.page.keyboard.press("ArrowDown");
  await kb.page.waitForTimeout(200);
  await kb.page.keyboard.press("Enter");
  await kb.page.waitForTimeout(400);
  var inDialog = await kb.page.evaluate(function () { var a = document.activeElement; return !!a && !!a.closest("[role=dialog], dialog, .confirm-dialog"); });
  check(inDialog, "keyboard: Rename from the menu opens the rename dialog with focus in it", "");
  await kb.page.keyboard.press("Escape");
  await kb.page.waitForTimeout(400);
  var back = await kb.page.evaluate(function () { return document.activeElement && document.activeElement.id; });
  check(back === "definition-menu", "keyboard: Esc closes the dialog and focus returns to the menu button", String(back));
  await kb.context.close();

  await browser.close();
  stopServer();
  var passed = results.filter(Boolean).length;
  var failed = results.length - passed;
  console.log("M34b polish sweep: " + passed + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.log("FAIL the sweep itself: " + (e && e.stack || e)); stopServer(); process.exit(1); }); }, 60);
