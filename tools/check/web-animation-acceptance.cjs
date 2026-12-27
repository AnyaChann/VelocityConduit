"use strict";

// Animation creator browser acceptance (optional tool, like web-show-acceptance.cjs): drives the real Weditor page in a real
// Chromium against the dev mock server. Covers M41: a new animation out of an example with one's own words, animations that
// play together opened and saved as one, a text that stood still and gets moving, times and counts that are typed, pulled or
// stepped, frames by hand, undo and redo, a kind that is tried out under the mouse, the picture that is saved, playing it in
// the game while it is made, a draft that refuses it, and leaving without keeping it. At a laptop's 150% scale, on a wide
// screen, on a phone, on a very small one and, like the last, on a laptop with a wide font (Linux has one: what fits there
// fits everywhere), in both languages and themes, with motion and without.
//
// What an animation looks like at every moment is for animation-runtime.cjs and M41AnimationCheck, and that a player really
// sees it for the "animation" scenario of real-proxy-acceptance.cjs.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_ANIMATION_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Animation creator browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

// the mock has two triggers with animations then
var ENV = { VC_MOCK_ANIMATION: "1" };
var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true, moves: true, env: ENV },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark", moves: true, mouse: true, env: ENV },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true, moves: true, env: ENV },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana", env: ENV },
  wide: { width: 1280, height: 720, locale: "vi", theme: "dark", font: "Verdana, 'DejaVu Sans'", env: ENV }
};
var wanted = (process.env.VC_ANIMATION_RUNS || Object.keys(RUNS).join(",")).split(",");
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
  var context = await browser.newContext(Object.assign({ reducedMotion: how.moves ? "no-preference" : "reduce" }, how.scaled ? { viewport: null } : { viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch }));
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
        if (!r.width || style.visibility === "hidden" || e.closest("svg, .offscreen, .anim-tabs") || (innerWidth < 360 && style.textOverflow === "ellipsis")) return; // the row of tabs scrolls
        if (r.right > box.right + 1 || r.left < box.left - 1) out.push("outside: " + (e.className || e.tagName) + " in " + e.parentNode.className);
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
  async function hook(what) { return page.evaluate(function (what) { return fetch("/__mock/show/" + what).then(function (r) { return r.json(); }); }, what); }
  function words(key, params) { return page.evaluate(function (ask) { return t(ask[0], ask[1]); }, [key, params || {}]); }
  async function open(kind, name) {
    await page.evaluate(function (go) { navShowDefinitions(go[0], go[1]); state.revealSelection = true; loadList(); }, [kind, name]);
    await page.waitForFunction(function (name) { var h = document.querySelector("#detail h2"); return h && h.textContent === name && document.getElementById("definition-show"); }, name);
    await page.waitForTimeout(150);
  }
  // the creator as somebody reads it; drawn: a number for the picture on the screen
  function maker() {
    return page.evaluate(function () {
      var d = document.querySelector("#anim-overlay .anim-dialog");
      if (!d) return null;
      function text(e) { return e ? e.textContent.replace(/\s+/g, " ").trim() : ""; }
      function all(what) { return Array.from(d.querySelectorAll(what)); }
      var box = d.getBoundingClientRect(), canvas = d.querySelector(".game-canvas"), at = d.querySelector("#anim-at"), data = canvas.getContext("2d").getImageData(0, 0, canvas.width, canvas.height).data, drawn = 0;
      for (var i = 0; i < data.length; i += 4) drawn = (drawn * 31 + data[i] + data[i + 1] * 3 + data[i + 2] * 7) | 0;
      return { title: text(d.querySelector("h2")), tabs: all(".anim-tabs .detail-tab").map(text), tab: d.querySelector(".anim-tabs .active").id.slice(9), lines: all(".anim-line-name:not(.is-add)").map(text), line: text(d.querySelector(".anim-line-name[aria-pressed=true]")),
        blocks: all(".anim-block").length, note: text(d.querySelector(".anim-note")), wrong: text(d.querySelector(".ps-fail")), live: text(d.querySelector("#anim-live")), undo: !d.querySelector("#anim-undo").disabled, redo: !d.querySelector("#anim-redo").disabled,
        at: Number(at.value), lasts: Number(at.max), where: text(d.querySelector(".anim-where")), drawn: drawn, inside: box.left >= -1 && box.top >= -1 && box.right <= innerWidth + 1 && box.bottom <= innerHeight + 1 };
    });
  }
  async function pick(id, value) { // the page's own list for a select
    await press("#" + id + "-control");
    await page.waitForSelector(".select-menu");
    var place = await page.evaluate(function (ask) { return Array.from(document.getElementById(ask[0]).options).map(function (one) { return one.value; }).indexOf(ask[1]); }, [id, value]);
    await press(".select-menu .select-option:nth-child(" + (place + 1) + ")");
  }
  // what reached the game since the last question, once it is there
  async function called(what) {
    for (var got = [], left = 40; left && got.indexOf(what) < 0; left--) {
      if (got.length || left < 40) await page.waitForTimeout(100);
      got = got.concat((await hook("calls")).calls);
    }
    return got;
  }
  async function tab(name) { await press("#anim-tab-" + name); }
  async function type(field, text) { await page.fill(field, text); await page.press(field, "Enter"); return page.inputValue(field); }
  function value(field) { return page.inputValue(field); }
  function actions(kind, name) { return page.evaluate(function (ask) { return api("/api/" + ask[0] + "/" + ask[1] + "/actions").then(function (got) { return got.actions.items; }); }, [kind, name]); }
  function rows() { return page.evaluate(function () { return Array.from(document.querySelectorAll("#action-editor li.block .block-open")).map(function (one) { return one.textContent.replace(/\s+/g, " ").trim(); }); }); }
  async function gone() { await page.waitForSelector("#anim-overlay", { state: "detached" }); await page.waitForFunction(function () { return !state.busy; }); }
  function chosen() { return page.evaluate(function () { var one = document.querySelector(".anim-start[aria-pressed=true]"); return one ? one.id.slice(11) : ""; }); }
  async function example(name) { await page.evaluate(function (name) { document.getElementById("anim-start-" + name).scrollIntoView({ block: "center" }); }, name); await press("#anim-start-" + name); }

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#overview-host .ov-tiles");
    var bad = [], one;

    // ---- a new one ----
    await open("triggers", "on-first-join");
    var before = (await actions("triggers", "on-first-join")).length;
    await page.evaluate(function () { document.getElementById("action-add-fold").open = true; document.getElementById("action-type-control").scrollIntoView({ block: "center" }); });
    await pick("action-type", "animation");
    await page.waitForSelector("#anim-overlay");
    one = await maker();
    say(one.tab === "starts" && one.tabs.length === 5 && one.inside && await chosen() !== "" && !one.undo && !one.redo, "choosing the type opens the creator, with ready-made ones to begin with", one);
    await page.waitForTimeout(500);
    if (how.moves) say((await maker()).at > 0, "it plays by itself", await maker());
    else say((await maker()).at === one.at && one.at > 0, "who wants no motion gets it standing still, with its text", [one, await maker()]);
    for (var name of ["starts", "text", "in", "while", "out"]) {
      await tab(name);
      if (name === "while" && await page.locator("#anim-while-colors").count()) await press("#anim-while-colors");
      await page.waitForTimeout(120);
      var found = await faults("#anim-overlay .anim-dialog", true);
      if (found.length) bad.push([name, found]);
      await picture("new-" + name);
    }
    say(!bad.length, "every page of it is whole and in place", bad);
    await tab("starts");
    await example("tournament");
    say(await chosen() === "tournament" && (await maker()).undo, "another example is taken by a press", await maker());
    await tab("text");
    await page.fill("#anim-text", "Our own words");
    one = await maker();
    say(/Our own words/.test(await value("#anim-text")) && one.undo, "one's own words take its place", one);
    await tab("starts");
    await example("network");
    await tab("text");
    say(/Our own words/.test(await value("#anim-text")), "they stay when another example is chosen", await value("#anim-text"));
    await page.focus("#anim-tab-text");
    await page.keyboard.press("Control+z");
    one = await maker();
    say(one.redo && one.tab === "starts" && await chosen() !== "network" && await focus() === "anim-tab-starts", "Ctrl+Z takes one step back, to where it was changed", [one, await focus()]);
    await page.keyboard.press("Control+y");
    one = await maker();
    say(!one.redo && one.tab === "starts" && await chosen() === "network", "and Ctrl+Y goes there again", one);
    await press("#anim-done");
    await gone();
    one = await actions("triggers", "on-first-join");
    say(one.length > before && one.slice(before).every(function (a) { return a.type === "animation" && a.fields.wait !== "true"; }) && one.slice(before).some(function (a) { return /Our own words/.test(a.fields.text); }), "it is in the draft, a line for each place", one.slice(before));
    var listed = await rows();
    say(listed.length === one.length && /Our own words/.test(listed.slice(before).join()) && !/%|<|unfold|typewriter/.test(listed[before]) && await focus() === "block-open", "the list says in words what it looks like, and the focus is on it", [listed, await focus()]);
    await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }); });
    await page.reload();
    await page.waitForSelector("#detail h2, #overview-host .ov-tiles");

    // ---- two that play together ----
    await open("triggers", "event-tonight");
    var sent = [];
    page.on("request", function (request) { if (/\/actions$/.test(request.url()) && request.method() === "POST") sent.push(request.postDataJSON()); });
    var stood = await actions("triggers", "event-tonight");
    await press("#action-block-3 .block-open");
    await page.waitForSelector("#anim-overlay");
    one = await maker();
    say(one.lines.length === 2 && one.line === one.lines[1] && one.tab === "text", "a press on one of them opens both, and the pressed one is chosen", one);
    say(await page.locator("#anim-to-player").count() === 0 && await page.locator("#anim-only").count() === 1, "a trigger that runs for nobody in particular has no player to choose");
    await page.fill("#anim-text", "<white>Tonight</white>");
    await press("#anim-show-actionbar");
    one = await maker();
    say(one.lines[1] === await words("registry.option.show.actionbar"), "its place is changed by a press", one);
    await press("#anim-done");
    await gone();
    say(sent.length === 1 && sent[0].op === "replace" && sent[0].index === 1 && sent[0].count === 2 && sent[0].list.map(function (a) { return a.was; }).join() === "1,2" && sent[0].list[0].fields.wait === "false", "both are saved in one step, each where it stood", sent);
    one = await actions("triggers", "event-tonight");
    var moved = one.map(function (a, at) { return Object.keys(Object.assign({}, stood[at].fields, a.fields)).filter(function (key) { return a.fields[key] !== stood[at].fields[key]; }).sort().join(); });
    say(moved.join("/") === "//show,text/", "nothing is written differently that was not changed", [moved, stood, one]);
    say(one.length === 4 && one[1].type === "animation" && one.slice(1, 3).some(function (a) { return a.fields.show === "actionbar" && a.fields.text === "<white>Tonight</white>"; }), "and the others are where they were", one);
    await press("#action-block-2 .block-open");
    await page.waitForSelector("#anim-overlay");
    say((await maker()).lines.length === 2, "opened again it is the same");
    var beside = [];
    for (var row = 0; row < 2; row++) {
      await page.locator("#anim-overlay .anim-line-name:not(.is-add)").nth(row)[how.touch ? "tap" : "click"]();
      beside.push(await page.evaluate(function () {
        var at = document.getElementById("anim-at"), clock = document.querySelector("#anim-overlay .anim-where"), ruler = document.querySelector("#anim-overlay .anim-ruler");
        return { cut: Array.from(document.querySelectorAll("#anim-overlay .anim-line-name")).filter(function (e) { return e.scrollWidth > e.clientWidth + 1; }).map(function (e) { return e.textContent; }), begins: [0, .5, .97, 1].map(function (part) {
          at.value = String(at.max * part); at.dispatchEvent(new Event("input", { bubbles: true }));
          return clock.getBoundingClientRect().right > ruler.getBoundingClientRect().left ? "the clock is over it" : Math.round(ruler.getBoundingClientRect().left * 10) / 10;
        }) };
      }));
    }
    say(!beside[0].cut.length && !beside[1].cut.length && beside[0].begins.concat(beside[1].begins).every(function (left) { return left === beside[0].begins[0] && typeof left === "number"; }), "the names beside the time are whole, chosen or not, and the ruler stays where it is", beside);
    await page.keyboard.press("Escape");
    say(await maker() === null, "without a change it closes without a question");

    // ---- a text that stood still ----
    await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }); });
    await page.reload();
    await page.waitForSelector("#detail h2, #overview-host .ov-tiles");
    await open("triggers", "hello-again");
    await press("#action-block-2 .block-open");
    await page.waitForSelector("#action-move:not([hidden])");
    await page.locator("#action-move").scrollIntoViewIfNeeded();
    await picture("move");
    await press("#action-move");
    await page.waitForSelector("#anim-overlay");
    one = await maker();
    say(one.lines.length === 2 && one.tab === "in", "a title gets moving with its subtitle", one);
    await press("#anim-done");
    await gone();
    one = await actions("triggers", "hello-again");
    say(one.length === 3 && one[1].type === "animation" && /LOBBY/.test(one[1].fields.text) && one[2].fields.show === "subtitle" && one[2].fields.wait === "false", "it takes the place of the title, which held up nothing either", one);
    var heading = await page.evaluate(function () { return document.getElementById("stages").textContent; });
    say(heading.indexOf(await page.evaluate(function () { return t("ui.flow.inOrder", { count: tn("ui.count.action", 3) }); })) >= 0, "the heading counts them anew", heading.slice(0, 300));

    // ---- times and counts ----
    await press("#action-block-1 .block-open");
    await page.waitForSelector("#anim-overlay");
    await tab("while");
    var typed = [await type("#anim-stay-value", "800ms"), await type("#anim-stay-value", "1:30"), await type("#anim-stay-value", "5m"), await type("#anim-stay-value", "nonsense"), await type("#anim-stay-value", "2")];
    say(typed[1] === "1:30" && typed[2] === "5:00" && typed[3] === "5:00" && /^2\D/.test(typed[4]) && /^0[.,]8/.test(typed[0]), "a time is typed as it is meant", typed);
    one = await maker();
    await page.focus("#anim-stay");
    await page.keyboard.press("ArrowRight");
    say((await maker()).lasts === one.lasts + 50, "or moved by the keyboard, a tick at a time", [one.lasts, (await maker()).lasts]);
    await tab("text");
    await press(".anim-stepper button:last-child");
    typed = [await value("#anim-times"), await type("#anim-times", "250"), await type("#anim-times", "0"), await type("#anim-times", "3")];
    say(/^2\D/.test(typed[0]) && /^250\D/.test(typed[1]) && /^250\D/.test(typed[2]) && /^3\D/.test(typed[3]) && (await maker()).blocks > 6, "how often it plays is stepped or typed", typed);
    await pick("anim-busy", "wait");
    await press("#anim-wait");
    await tab("while");
    await press("#anim-count");
    await tab("text");
    say(/<count>/.test(await value("#anim-text")) && await page.locator(".anim-token").count() === 2, "a countdown puts its number into the text", await value("#anim-text"));

    // ---- in the game while it is made ----
    await page.waitForSelector("#anim-live:not([hidden])");
    await hook("calls");
    await press("#anim-live");
    var calls = await called("try 1 for Alex");
    say(calls.length === 1 && (await maker()).live === await words("ui.show.playingYou"), "it is played for the one who makes it", calls);
    await page.fill("#anim-text", "<gold>Soon <count></gold>");
    say((await called("try 1 for Alex")).length === 1, "and again after a change");
    await page.route("**/api/show/try", function (route) { return route.fulfill({ status: 422, contentType: "application/json", body: JSON.stringify({ message: "not like this" }) }); });
    await page.fill("#anim-text", "<gold>Very soon <count></gold>");
    await page.waitForFunction(function () { return document.querySelector(".anim-note").textContent === "not like this"; });
    await page.unroute("**/api/show/try");
    await page.fill("#anim-text", "<gold>Soon <count></gold>");
    await page.waitForFunction(function () { return document.querySelector(".anim-note").textContent !== "not like this"; });
    say((await maker()).live === await words("ui.show.playingYou"), "what the plugin cannot read is said, until it is put right", await maker());
    await hook("calls");
    await press("#anim-live");
    say((await called("stop Alex")).pop() === "stop Alex" && (await maker()).live === await words("ui.show.button"), "a second press ends it there");

    // ---- the draft refuses it ----
    await page.route("**/hello-again/actions", function (route) { return route.request().method() === "POST" ? route.fulfill({ status: 409, contentType: "application/json", body: JSON.stringify({ message: "somebody else has changed it" }) }) : route.continue(); });
    await press("#anim-done");
    await page.waitForSelector("#anim-overlay .ps-fail");
    await page.waitForTimeout(100);
    bad = await faults("#anim-overlay .anim-dialog", false);
    var overlaps = await page.evaluate(function () { var a = document.querySelector(".anim-time").getBoundingClientRect(), b = document.querySelector("#anim-overlay .ps-foot").getBoundingClientRect(); return a.bottom > b.top + 1; });
    say((await maker()).wrong === "somebody else has changed it" && !bad.length && !overlaps, "a draft that refuses it leaves it open, and says why", [await maker(), bad, overlaps]);
    await picture("refused");
    await page.unroute("**/hello-again/actions");
    await press("#anim-done");
    await gone();
    one = (await actions("triggers", "hello-again"))[0].fields;
    say(one["if-busy"] === "wait" && one.wait === "false" && one.times === "3" && /<count>/.test(one.text) && !("to" in one), "the second time it is kept, with all that was set", one);

    // ---- by hand ----
    await press("#action-block-1 .block-open");
    await page.waitForSelector("#anim-overlay");
    await tab("starts");
    await example("cat");
    await tab("text");
    one = await maker();
    var frames = await page.locator("#anim-frames li").count();
    say(one.tabs.length === 3 && frames > 5 && await page.locator("#anim-text").count() === 1, "one that is drawn shows its frames, and the words in it", [one, frames]);
    await page.waitForTimeout(150);
    bad = await faults("#anim-overlay .anim-dialog", true);
    say(!bad.length, "that page is whole and in place", bad);
    await picture("frames");
    await press("#anim-frame-copy");
    await page.fill("#anim-frame-text", "<red>*</red>");
    await press("#anim-frame-down");
    say(await page.locator("#anim-frames li").count() === frames + 1 && await page.locator("#anim-frames button[aria-pressed=true]").evaluate(function (b) { return b.querySelector(".anim-frame-no").textContent; }) === "3", "a frame is copied, written anew and moved down");
    await press("#anim-frame-remove");
    await press("#anim-lines");
    say((await value("#anim-lines-text")).split("\n").length === frames && !/<red>\*/.test(await value("#anim-lines-text")), "as a text it is a line for each frame", await value("#anim-lines-text"));
    await tab("whole");
    bad = await faults("#anim-overlay .anim-dialog", true);
    say(!bad.length, "and so is the page for the whole of it", bad);
    await press("#anim-ready");
    say((await maker()).tabs.length === 5, "from there it goes back to the ready kinds", await maker());
    await press("#anim-apart");
    say((await maker()).tabs.length === 3 && await page.locator("#anim-frames li").count() > 3, "and any of those is taken apart into frames");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".confirm-overlay:not(#anim-overlay)");
    await picture("discard");
    await page.keyboard.press("Escape");
    say(await maker() !== null, "a key pressed too soon loses nothing");
    await page.keyboard.press("Escape");
    await page.waitForSelector(".confirm-overlay:not(#anim-overlay)");
    await press(".confirm-overlay:not(#anim-overlay) .danger, .confirm-overlay:not(#anim-overlay) .confirm-actions button:last-child");
    await page.waitForSelector("#anim-overlay", { state: "detached" });
    say((await actions("triggers", "hello-again"))[0].fields.text === "<gold>Soon <count></gold>", "and who means it leaves without keeping it");

    if (how.mouse) {
      // ---- the mouse: a kind is tried out before it is chosen, and the time is pulled ----
      await press("#action-block-2 .block-open");
      await page.waitForSelector("#anim-overlay");
      await tab("in");
      one = await maker();
      await page.hover("#anim-in-scatter");
      await page.waitForTimeout(500);
      say((await maker()).lasts === one.lasts && !(await maker()).undo && await page.locator("#anim-in-scatter[aria-pressed=true]").count() === 0, "a kind under the mouse is only tried out", [one, await maker()]);
      await page.mouse.move(5, 5);
      var grip = await page.locator(".anim-track .anim-block.is-in .anim-grip").first().boundingBox(), length = await value("#anim-in-time-value");
      await page.mouse.move(grip.x + grip.width / 2, grip.y + grip.height / 2);
      await page.mouse.down();
      await page.mouse.move(grip.x + 60, grip.y + 5, { steps: 6 });
      await page.mouse.up();
      say(await value("#anim-in-time-value") !== length && (await maker()).undo, "the edge of a block is pulled, and it takes longer", [length, await value("#anim-in-time-value")]);
      await tab("text");
      await press(".anim-line-name >> nth=1");
      var begins = await value("#anim-after-value");
      var block = await page.locator(".anim-track").nth(1).locator(".anim-block.is-while").boundingBox();
      await page.mouse.move(block.x + block.width / 3, block.y + block.height / 2);
      await page.mouse.down();
      await page.mouse.move(block.x + block.width / 3 + 90, block.y + 5, { steps: 6 });
      await page.mouse.up();
      say(parseFloat(await value("#anim-after-value")) > parseFloat(begins) + .2, "a line is pulled to begin later", [begins, await value("#anim-after-value")]);
      // ---- the picture ----
      var saves = page.waitForEvent("download", { timeout: 20000 });
      await press("#anim-gif");
      var file = fs.readFileSync(await (await saves).path());
      say(file.slice(0, 6).toString("latin1") === "GIF89a" && file.length > 20000 && file[file.length - 1] === 0x3b, "it is saved as a moving picture", file.length);
      // ---- the keyboard alone ----
      await page.focus("#anim-tab-text");
      await page.keyboard.press("ArrowLeft");
      say((await maker()).tab === "starts" && await focus() === "anim-tab-starts", "the arrows go from page to page", await focus());
      await page.keyboard.press("Tab");
      await page.keyboard.press("Tab");
      var stood = await focus();
      await page.keyboard.press("ArrowRight");
      say(/^anim-start-/.test(stood) && /^anim-start-/.test(await focus()) && await focus() !== stood, "and through the examples, which are one stop of Tab", [stood, await focus()]);
      await page.keyboard.press("Enter");
      say("anim-start-" + await chosen() === await focus(), "Enter takes the one", await focus());
      await page.evaluate(function () { animMaker = { changed: function () { return false; } }; });
      await page.keyboard.press("Escape");
      // ---- a mouse that rests: what comes to stand under it is not tried out, only what it moves on ----
      await gone();
      var fresh = async function () {
        await page.evaluate(function () { document.getElementById("action-add-fold").open = true; var one = document.getElementById("action-type"); one.value = "animation"; one.dispatchEvent(new Event("change", { bubbles: true })); });
        await page.waitForSelector("#anim-overlay .anim-start");
      };
      await fresh();
      var tile = await page.locator(".anim-start[aria-pressed=false]").nth(2).boundingBox();
      await page.keyboard.press("Escape");
      await gone();
      await page.mouse.move(tile.x + tile.width / 2, tile.y + tile.height / 2);
      await fresh();
      await page.waitForTimeout(600);
      one = await maker();
      say(one.at >= 300, "it opens with its own example, although the mouse rests on another", one.at);
      await page.mouse.move(tile.x + tile.width / 2 + 3, tile.y + tile.height / 2);
      await page.waitForTimeout(300);
      one = [await maker()];
      await page.waitForTimeout(300);
      one.push(await maker());
      say(one[0].at === one[1].at && one[0].drawn !== one[1].drawn, "once it moves, the other one plays, and the time stays where it was", [one[0].at, one[1].at]);
      await page.mouse.move(5, 5);
      await page.waitForTimeout(300);
      say((await maker()).at !== one[1].at, "and goes on when the mouse has left", (await maker()).at);
      await page.keyboard.press("Escape");
      await gone();
    }

    // ---- somebody who may only look ----
    var viewer = await context.newPage();
    await viewer.goto(base + "/dev-login?role=viewer");
    await viewer.waitForSelector("#overview-host .ov-tiles");
    await viewer.evaluate(function () { navShowDefinitions("triggers", "event-tonight"); loadList(); });
    await viewer.waitForSelector("#detail .detail-head");
    await viewer.waitForTimeout(300);
    say(await viewer.locator("button.block-open, #action-add-fold").count() === 0 && /Tournament|TOURNAMENT/.test(await viewer.locator("#detail").innerText()), "somebody who may only look reads what it says and cannot open it");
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
  console.log("\nAnimation creator browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
