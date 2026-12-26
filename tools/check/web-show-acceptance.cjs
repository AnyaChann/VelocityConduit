"use strict";

// Show me browser acceptance (optional tool, like web-start-acceptance.cjs): drives the real Weditor page in a real Chromium
// against the dev mock server. Covers M40b: the button beside a definition and after Save, someone signed in from the game
// who sees it at once, the console that chooses a player (three of them, and 1,240), the steps while they are played, Stop
// and Again, what is left out, an unsaved change, a subcommand, nobody online, and somebody who may only look. At a laptop's
// 150% scale, on a wide screen, on a phone and on a very small one with a wide font, in both languages and themes.
//
// What is really shown, and that nothing else happens, is for M40ShowCheck and the "show" scenario of
// real-proxy-acceptance.cjs.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_SHOW_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Show me browser acceptance: " + reason); process.exit(0); }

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
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana" },
  busy: { width: 1280, height: 720, locale: "en", theme: "light", scaled: true, env: { VC_MOCK_BUSY: "1" } }
};
var wanted = (process.env.VC_SHOW_RUNS || Object.keys(RUNS).join(",")).split(",");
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
        if (!r.width || style.visibility === "hidden" || e.closest("svg, .offscreen")) return;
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
  async function hook(what) { return page.evaluate(function (what) { return fetch("/__mock/show/" + what).then(function (r) { return r.json(); }); }, what); }
  function words(key, params) { return page.evaluate(function (ask) { return t(ask[0], ask[1]); }, [key, params || {}]); }
  async function open(kind, name) {
    await page.evaluate(function (go) { navShowDefinitions(go[0], go[1]); state.revealSelection = true; loadList(); }, [kind, name]);
    await page.waitForFunction(function (name) { var h = document.querySelector("#detail h2"); return h && h.textContent === name && document.getElementById("definition-show"); }, name);
    await page.waitForTimeout(150);
  }
  // the panel as somebody reads it
  function panel() {
    return page.evaluate(function () {
      var p = document.getElementById("show-panel");
      if (!p) return null;
      function text(e) { return e ? e.textContent.replace(/\s+/g, " ").trim() : ""; }
      var stop = p.querySelector("#show-stop"), rows = Array.from(p.querySelectorAll(".show-steps li")), box = p.getBoundingClientRect();
      var bar = document.querySelector(".draft-panel:not([hidden]):not(.hidden)"), nav = parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--nav-bar-h")) || 0;
      return { said: text(p.querySelector(".show-title strong")), of: text(p.querySelector(".show-title .mono")), steps: rows.map(text), done: rows.filter(function (r) { return r.classList.contains("is-done"); }).length,
        now: rows.map(function (r) { return r.classList.contains("is-now"); }).indexOf(true), left: Array.from(p.querySelectorAll(".show-left li"), text), notes: Array.from(p.querySelectorAll(".show-note"), text), stop: stop ? text(stop) : "", held: !!stop && stop.disabled,
        inside: box.left >= 0 && box.top >= 0 && box.right <= document.body.clientWidth + 1 && box.bottom <= innerHeight - nav + 1, clear: !bar || !bar.offsetHeight || box.bottom <= bar.getBoundingClientRect().top + 1 };
    });
  }
  async function until(said) { await page.waitForFunction(function (said) { var s = document.querySelector("#show-panel .show-title strong"); return s && s.textContent === said; }, said); return panel(); }

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#overview-host .ov-tiles");
    var alex = "Alex", played = await words("ui.show.playedYou"), playing = await words("ui.show.playingYou"), again = await words("ui.show.again"), stopWord = await words("ui.show.stop");

    // ---- signed in from the game ----
    await open("commands", "welcomedemo"); // it is switched off, which makes no difference here
    await hook("calls");
    var look = await page.evaluate(function () { var b = document.getElementById("definition-show"), r = b.getBoundingClientRect(), s = document.getElementById("enabled-toggle").getBoundingClientRect(); return { name: b.getAttribute("aria-label"), h: r.height, w: r.width, before: r.right <= s.left, level: Math.abs(r.top + r.height / 2 - s.top - s.height / 2) }; });
    say(look.name === await words("ui.show.button") && look.h >= 32 && look.w >= 32 && look.before && look.level <= 1.5, "the button stands beside the switch, on one line with it", look);
    await press("#definition-show");
    var now = await until(playing);
    say(now.now >= 0 && now.steps.length > now.done && now.stop === stopWord && now.of === "/welcomedemo" && now.inside, "it plays at once, and the page shows how far it is", now);
    say((await hook("calls")).calls.join() === "show commands/welcomedemo to Alex", "for the one who is signed in");
    await picture("playing");
    // pressed within the server's short pause, however long the picture took
    await page.evaluate(function () { showReady = nowMs() + 2000; });
    await press("#show-stop");
    now = await until(await words("ui.show.stopped"));
    say(now.stop === again && now.held && now.now === -1 && (await hook("calls")).calls.join() === "stop Alex", "Stop ends it, in the game too", now);
    await page.waitForFunction(function () { return !document.getElementById("show-stop").disabled; });
    await press("#show-stop");
    await until(playing);
    now = await until(played);
    say(now.done === now.steps.length && now.steps.length > 2 && now.stop === again, "Again plays it to its end", now);
    var bad = await faults("#show-panel", true);
    say(!bad.length, "the panel is whole and in place", bad);
    await page.focus("#show-close");
    await page.keyboard.press("Escape");
    say(await panel() === null && await focus() === "definition-show", "Escape closes it, and the button has the focus again", await focus());

    // ---- what is left out ----
    await page.waitForTimeout(1100);
    await open("commands", "welcome");
    await press("#definition-show");
    now = await until(played);
    say(now.left.length === 2 && /server lobby/.test(now.left[0]) && /on-join/.test(now.left[1]) && now.steps.length === 3, "a command and a trigger are named, not started", now.left);
    await picture("left-out");
    await open("commands", "broadcast");
    say(await panel() === null, "another definition takes the panel away");

    // ---- an unsaved change, typed a moment ago ----
    await page.waitForTimeout(1100);
    await open("commands", "info");
    await page.locator("#detail textarea").first().fill("typed just now");
    await press("#definition-show");
    now = await until(played);
    say(now.notes.indexOf(await words("ui.show.drafted")) >= 0 && now.clear && now.inside, "what was typed is part of it, and the panel leaves the draft's bar free", now);
    await picture("draft");
    await page.evaluate(function () { closeShow(); return api("/api/draft/discard", { method: "POST", body: {} }).then(function () { location.reload(); }); });
    await page.waitForLoadState("load");
    await page.waitForSelector("#definition-show, #overview-host .ov-tiles");

    // ---- a subcommand ----
    await open("commands", "reload_all");
    await press("#definition-show");
    now = await until(await words("ui.show.nothing"));
    say(!now.steps.length && !now.stop && now.left.length === 2, "one with nothing to see says so", now);
    await page.selectOption("#show-part", "quick");
    now = await until(played);
    say(now.steps.length === 1 && (await page.locator("#show-part").inputValue()) === "quick", "its subcommand can be looked at from there", now);
    await page.selectOption("#show-part", "");
    await until(await words("ui.show.nothing"));
    await page.selectOption("#show-part", "quick");
    now = await until(played);
    say(now.steps.length === 1 && !(await page.locator("#toasts").innerText()).trim(), "again at once: the page waits out the short pause by itself", now);
    await page.evaluate(function () { showReady = 0; });
    var soon = await words("diag.show.soon");
    await page.route("**/reload_all/show", function (route) { return route.fulfill({ status: 429, contentType: "application/json", body: JSON.stringify({ message: soon, text: { key: "diag.show.soon", params: {} } }) }); });
    await page.selectOption("#show-part", "");
    await page.waitForFunction(function (said) { return document.getElementById("toasts").textContent.indexOf(said) >= 0; }, soon);
    now = await panel();
    say(now.said === played && now.done === 1 && (await page.locator("#show-part").inputValue()) === "quick", "one that is refused leaves the panel as it was", now);
    await page.unroute("**/reload_all/show");
    await press("#show-close");
    await page.waitForTimeout(1100);

    // ---- signed in from the console ----
    await hook("console");
    await open("triggers", "on-join");
    await press("#definition-show");
    await page.waitForSelector(".popover .show-person");
    function pop() {
      return page.evaluate(function () {
        var p = document.querySelector(".popover"), r = p.getBoundingClientRect(), rows = Array.from(p.querySelectorAll(".show-person"));
        return { rows: rows.map(function (b) { return b.title; }), servers: rows.every(function (b) { return b.children.length === 2 && b.children[1].textContent; }), find: !!p.querySelector("#show-find"), rest: (p.querySelector(".show-rest") || {}).textContent || "", height: Math.round(r.height * 10) / 10,
          inside: r.left >= 0 && r.top >= 0 && r.right <= document.body.clientWidth + 1 && r.bottom <= innerHeight + 1, tall: rows.length ? rows[0].offsetHeight : 0 };
      });
    }
    var who = await pop();
    bad = await faults(".popover", true);
    say(!bad.length && who.inside && who.servers && who.tall >= (how.touch ? 40 : 32), "the list of who can see it is whole and in place", [bad, who]);
    await picture("who");
    if (how.env) {
      say(who.find && who.rows.length <= 8 && /1,23\d/.test(who.rest) && await focus() === "show-find", "1,240 people: a few names, how many more, and a field to type in", who);
      await page.keyboard.type("kiwi_13");
      var found = await pop();
      say(found.rows.length && found.rows.every(function (name) { return /kiwi_13/i.test(name); }) && found.height === who.height, "typing finds them, and nothing moves", found);
      await page.keyboard.type("nobody like that");
      found = await pop();
      say(!found.rows.length && found.rest === await words("ui.show.noneFound") && found.height === who.height, "or says that there is none", found);
      await page.fill("#show-find", "kiwi_13");
      found = await pop();
      await page.keyboard.press("ArrowDown");
      await page.keyboard.press("ArrowDown");
      await page.keyboard.press("Enter");
      now = await until(await words("ui.show.played", { name: found.rows[1] }));
      say(true, "with the arrows and Enter the second one is chosen");
      alex = found.rows[1];
    } else {
      say(!who.find && who.rows.join() === "Alex,Steve", "two people need no search", who);
      await press(".show-person");
      now = await until(await words("ui.show.played", { name: "Alex" }));
      say(now.steps.length === 1 && now.left.length === 2, "the one who was chosen sees it", now);
    }
    say((await hook("calls")).calls.pop() === "show triggers/on-join to " + alex, "and nobody else");
    await press("#definition-show");
    await page.waitForSelector(".popover");
    say((await pop()).rows[0] === alex && await page.locator(".show-person.is-on").count() === 1, "the next time they come first", await pop());
    await page.keyboard.press("Escape");
    say(await page.locator(".popover").count() === 0 && await focus() === "definition-show" && await panel() !== null, "Escape closes the list alone", await focus());
    await press("#definition-show");
    await page.waitForSelector(".popover");
    await press("#definition-show");
    say(await page.locator(".popover").count() === 0, "a second press closes it too");
    if (await panel()) await press("#show-close");

    // ---- nobody online ----
    await hook("nobody");
    await press("#definition-show");
    await page.waitForSelector(".popover");
    say((await page.locator(".popover").innerText()).trim() === await words("ui.show.nobody"), "with nobody online it says what to do first");
    await page.keyboard.press("Escape");

    // ---- after Save ----
    await hook("console");
    await page.evaluate(function () { openSaved([{ kind: "triggers", name: "on-join", events: ["join"], details: [], conditions: null, proxyConditions: null }], true, null, null); });
    await page.waitForSelector("#saved-show");
    bad = await faults("#saved-overlay .ps-dialog", true);
    say(!bad.length && await focus() === "saved-show", "the panel after Save offers it first", [bad, await focus()]);
    await picture("saved");
    await press("#saved-show");
    await page.waitForSelector(".popover .show-person");
    var over = await page.evaluate(function () { var b = document.querySelector(".show-person").getBoundingClientRect(); return document.elementFromPoint(b.left + 20, b.top + b.height / 2).closest(".show-person") !== null; });
    say(over && await page.locator("#saved-overlay").count() === 1, "who sees it is asked above that panel");
    await page.waitForTimeout(1500);
    await press(".show-person");
    await page.waitForSelector("#show-panel");
    say(await page.locator("#saved-overlay").count() === 0 && (await panel()).of === "on-join", "then it is played, and the panel is gone", await panel());
    await picture("after-save");

    // ---- somebody who may only look ----
    var viewer = await context.newPage();
    await viewer.goto(base + "/dev-login?role=viewer");
    await viewer.waitForSelector("#overview-host .ov-tiles");
    await viewer.evaluate(function () { navShowDefinitions("triggers", "on-join"); loadList(); });
    await viewer.waitForSelector("#detail .detail-head");
    say(await viewer.locator("#definition-show").count() === 0, "somebody who may only look has no such button");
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
  var port = 22300 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nShow me browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
