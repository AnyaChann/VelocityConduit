"use strict";

// Show me browser acceptance (optional tool, like web-start-acceptance.cjs): drives the real Weditor page in a real Chromium
// against the dev mock server. Covers M40b and M41: the button beside a definition and after Save, the game's screen that is
// drawn on the page and follows the steps, someone signed in from the game who sees it there at once, the console that
// chooses a player (three of them, and 1,240), Stop and Again, what is left out, an unsaved change, a subcommand, nobody
// online, and somebody who may only look. At a laptop's 150% scale, on a wide screen, on a phone and on a very small one with
// a wide font, in both languages and themes, with motion and without.
//
// What is really shown, and that nothing else happens, is for M40ShowCheck and the "show" scenario of
// real-proxy-acceptance.cjs; what stands on the drawn screen at each moment is for animation-runtime.cjs.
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
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true, moves: true },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark" },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true, moves: true },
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
  // the dialog as somebody reads it; drawn: a number for the picture on the screen
  function dialog() {
    return page.evaluate(function () {
      var d = document.querySelector("#show-overlay .ps-dialog");
      if (!d) return null;
      function text(e) { return e ? e.textContent.replace(/\s+/g, " ").trim() : ""; }
      function all(what) { return Array.from(d.querySelectorAll(what)); }
      var rows = all(".show-steps li"), box = d.getBoundingClientRect(), canvas = d.querySelector(".game-canvas"), at = d.querySelector("#show-at"), data = canvas.getContext("2d").getImageData(0, 0, canvas.width, canvas.height).data, drawn = 0;
      for (var i = 0; i < data.length; i += 4) drawn = (drawn * 31 + data[i] + data[i + 1] * 3 + data[i + 2] * 7) | 0;
      return { of: text(d.querySelector(".show-name")), steps: rows.map(function (r) { return text(r.querySelector("button > span:nth-child(2)")); }), done: rows.filter(function (r) { return r.classList.contains("is-done"); }).length,
        now: rows.map(function (r, n) { return r.classList.contains("is-now") ? n : -1; }).filter(function (n) { return n >= 0; }), left: all(".show-left-list li").map(text), said: text(d.querySelector(".anim-hint[role=status]")),
        keys: all(".show-keys button").map(function (b) { return b.id; }), key: text(d.querySelector(".show-keys button")), hints: all(".anim-hint").map(text), wrong: text(d.querySelector(".ps-fail")), marks: all(".anim-mark").length,
        at: Number(at.value), lasts: Number(at.max), drawn: drawn, inside: box.left >= -1 && box.top >= -1 && box.right <= innerWidth + 1 && box.bottom <= innerHeight + 1 };
    });
  }
  async function until(said) {
    await page.waitForFunction(function (said) { var s = document.querySelector("#show-overlay .anim-hint[role=status]"); return s && s.textContent === said; }, said);
    return dialog();
  }
  // what reached the game since the last question, once it is there
  async function called(what) {
    for (var got = [], left = 40; left && got.indexOf(what) < 0; left--) {
      if (got.length || left < 40) await page.waitForTimeout(100);
      got = got.concat((await hook("calls")).calls);
    }
    return got;
  }
  // the page's own list for a select
  async function pick(id, value) {
    await press("#" + id + "-control");
    await page.waitForSelector(".select-menu");
    var place = await page.evaluate(function (ask) { return Array.from(document.getElementById(ask[0]).options).map(function (one) { return one.value; }).indexOf(ask[1]); }, [id, value]);
    await press(".select-menu .select-option:nth-child(" + (place + 1) + ")");
  }

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#overview-host .ov-tiles");
    var alex = "Alex", played = await words("ui.show.playedYou"), playing = await words("ui.show.playsYou"), again = await words("ui.show.again"), stopWord = await words("ui.show.stop"), window_ = await words("ui.show.window");

    // ---- signed in from the game ----
    await open("commands", "welcomedemo"); // it is switched off, which makes no difference here
    await hook("calls");
    var look = await page.evaluate(function () { var b = document.getElementById("definition-show"), r = b.getBoundingClientRect(), s = document.getElementById("enabled-toggle").getBoundingClientRect(); return { name: b.getAttribute("aria-label"), h: r.height, w: r.width, before: r.right <= s.left, level: Math.abs((r.top + r.bottom) / 2 - (s.top + s.bottom) / 2) }; });
    say(look.name === await words("ui.show.button") && Math.round(look.h) >= 32 && Math.round(look.w) >= 32 && look.before && look.level <= 1.5, "the button stands beside the switch, on one line with it", look);
    await press("#definition-show");
    var now = await until(playing);
    say(now.steps.length > 2 && now.key === stopWord && now.of === "/welcomedemo" && now.inside && now.marks > 0, "it is played for them at once, and the page has the steps and a screen", now);
    say((await hook("calls")).calls.join() === "show commands/welcomedemo to Alex", "for the one who is signed in");
    await page.waitForFunction(function () { return document.querySelector(".show-steps .is-now"); });
    if (how.moves) {
      now = await dialog();
      await page.waitForTimeout(700);
      var later = await dialog();
      say(later.at > now.at && later.now.length && later.drawn !== now.drawn, "the screen moves on with the steps", [now, later]);
    } else {
      now = await dialog();
      await page.waitForTimeout(500);
      say((await dialog()).at === now.at && now.now[0] === 0, "who wants no motion gets the first step standing still", now);
    }
    await picture("playing");
    var bad = await faults("#show-overlay .ps-dialog", true);
    say(!bad.length, "the dialog is whole and in place", bad);

    // a step is looked at by pressing it, and the bar goes there too
    var last = now.steps.length - 1;
    await press(".show-steps li:nth-child(" + (last + 1) + ") button");
    now = await dialog();
    say(now.now.indexOf(last) >= 0 && now.done === now.steps.length - now.now.length, "a press on a step shows its moment", now);
    await page.waitForTimeout(250);
    say((await dialog()).at === now.at, "and it stands still there");
    await page.focus("#show-at");
    await page.keyboard.press("Home");
    now = await dialog();
    say(now.at === 0 && now.now[0] === 0 && !now.done, "the bar goes back to the beginning by the keyboard", now);
    await page.keyboard.press("End");
    now = await dialog();
    say(now.done === now.steps.length && !now.now.length, "at the end all of them are done", now);

    // pressed within the server's short pause, however long the picture took
    await page.evaluate(function () { showReady = nowMs() + 1500; });
    await press("#show-live");
    now = await until(await words("ui.show.stopped"));
    say(now.key === again && (await hook("calls")).calls.join() === "stop Alex", "Stop ends it in the game", now);
    await press("#show-live");
    await until(playing);
    var calls = await called("show commands/welcomedemo to Alex");
    say(calls.join() === "show commands/welcomedemo to Alex", "Again plays it once more, as soon as the server takes it", calls);
    await page.keyboard.press("Escape");
    say(await dialog() === null && await focus() === "definition-show", "Escape closes it, and the button has the focus again", await focus());

    // ---- what is left out ----
    await open("commands", "welcome");
    await press("#definition-show");
    now = await until(playing);
    say(now.left.length === 2 && /server lobby/.test(now.left[0]) && /on-join/.test(now.left[1]) && now.steps.length === 3 && now.hints.indexOf(await words("ui.show.leftOutWhy")) >= 0, "a command and a trigger are named, not started, and why", now);
    await page.waitForFunction(function () { return document.querySelectorAll(".show-steps .is-now").length === 3; });
    say(true, "steps that begin together are shown together");
    await picture("left-out");
    now = await until(played); // its texts are gone after five seconds
    say(now.key === again, "when it is over in the game the page says so", now);
    await press("#show-overlay .ps-close");

    // ---- an unsaved change, typed a moment ago ----
    await open("commands", "info");
    await page.locator("#detail textarea").first().fill("typed just now");
    await press("#definition-show");
    now = await until(playing);
    var chat = await page.evaluate(function () { return showPanel && document.querySelector(".show-steps button") && document.getElementById("show-overlay") ? ANIM_RUN && true : false; });
    say(now.hints.indexOf(await words("ui.show.drafted")) >= 0 && chat, "what was typed is part of it", now);
    await picture("draft");
    await page.evaluate(function () { closeShow(); return api("/api/draft/discard", { method: "POST", body: {} }); });
    await page.reload();
    await page.waitForSelector("#definition-show, #overview-host .ov-tiles");

    // ---- a subcommand ----
    await open("commands", "reload_all");
    await press("#definition-show");
    await page.waitForSelector("#show-overlay");
    now = await dialog();
    say(!now.steps.length && !now.keys.length && now.left.length === 2 && now.hints.indexOf(await words("ui.show.nothing")) >= 0 && now.hints.indexOf(window_) < 0, "one with nothing to see says so", now);
    await pick("show-part", "quick");
    now = await until(playing);
    say(now.steps.length === 1 && (await page.locator("#show-part").inputValue()) === "quick" && await focus() === "show-part-control", "its subcommand can be looked at from there", [now, await focus()]);
    await pick("show-part", "");
    await page.waitForFunction(function () { return !document.querySelector(".show-steps"); });
    await pick("show-part", "quick");
    now = await until(playing);
    say(now.steps.length === 1 && !now.wrong && !(await page.locator("#toasts").innerText()).trim(), "again at once: the page waits out the short pause by itself", now);
    var soon = await words("diag.show.soon");
    await page.route("**/reload_all/show", function (route) { return route.fulfill({ status: 429, contentType: "application/json", body: JSON.stringify({ message: soon, text: { key: "diag.show.soon", params: {} } }) }); });
    await pick("show-part", "");
    await page.waitForSelector("#show-overlay .ps-fail");
    now = await dialog();
    say(now.wrong === soon && now.steps.length === 1 && (await page.locator("#show-part").inputValue()) === "quick" && now.inside, "one that is refused leaves the dialog as it was, and says why", now);
    bad = await faults("#show-overlay .ps-dialog", false);
    say(!bad.length, "also with that line above the screen", bad);
    await page.unroute("**/reload_all/show");
    await press("#show-overlay .ps-close");

    // ---- signed in from the console ----
    await hook("console");
    await hook("calls");
    await open("triggers", "on-join");
    await press("#definition-show");
    now = await until(await words("ui.show.toOne"));
    say(now.steps.length === 1 && now.keys.join() === "show-choose" && !(await hook("calls")).calls.length, "from the console the page plays it, and nobody in the game is sent anything", now);
    await press("#show-choose");
    await page.waitForSelector(".popover .show-person");
    function pop() {
      return page.evaluate(function () {
        var p = document.querySelector(".popover"), r = p.getBoundingClientRect(), rows = Array.from(p.querySelectorAll(".show-person"));
        return { rows: rows.map(function (b) { return b.title; }), servers: rows.every(function (b) { return b.children.length === 2 && b.children[1].textContent; }), find: !!p.querySelector("#show-find"), rest: (p.querySelector(".show-rest") || {}).textContent || "", height: Math.round(r.height),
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
      now = await until(await words("ui.show.plays", { name: found.rows[1] }));
      say(true, "with the arrows and Enter the second one is chosen");
      alex = found.rows[1];
    } else {
      say(!who.find && who.rows.join() === "Alex,Steve", "two people need no search", who);
      await press(".show-person");
      now = await until(await words("ui.show.plays", { name: "Alex" }));
      say(now.steps.length === 1 && now.left.length === 2 && now.key === stopWord, "the one who was chosen sees it", now);
    }
    calls = await called("show triggers/on-join to " + alex);
    say(calls.length === 1 && calls[0] === "show triggers/on-join to " + alex, "and nobody else", calls);
    await press("#show-live");
    now = await until(await words("ui.show.stopped"));
    say(now.keys.join() === "show-live,show-choose" && now.key === again, "then it can be played again, or for somebody else", now);
    await press("#show-choose");
    await page.waitForSelector(".popover");
    say((await pop()).rows[0] === alex && await page.locator(".show-person.is-on").count() === 1, "the next time they come first", await pop());
    await page.keyboard.press("Escape");
    say(await page.locator(".popover").count() === 0 && await focus() === "show-choose" && await dialog() !== null, "Escape closes the list alone", await focus());
    await press("#show-choose");
    await page.waitForSelector(".popover");
    await press("#show-choose");
    say(await page.locator(".popover").count() === 0, "a second press closes it too");
    await page.keyboard.press("Escape");
    await hook("calls");
    await press("#definition-show");
    now = await until(await words("ui.show.toOne"));
    say(now.key === await words("ui.show.toThis", { name: alex }) && !(await hook("calls")).calls.length, "the next definition offers the same player, and waits for the press", now);
    await page.keyboard.press("Escape");

    // ---- nobody online ----
    await hook("nobody");
    await press("#definition-show");
    now = await until(await words("ui.show.nobody"));
    say(now.steps.length === 1 && !now.keys.length, "with nobody online the page still plays it", now);
    await hook("game"); // they have joined their network meanwhile, and come back to the page
    await page.evaluate(function () { window.dispatchEvent(new Event("focus")); });
    now = await until(await words("ui.show.youAreIn"));
    say(now.key === await words("ui.show.toMe"), "who comes back from joining finds the button there", now);
    await page.keyboard.press("Escape");

    // ---- after Save ----
    await hook("console");
    await page.evaluate(function () { openSaved([{ kind: "triggers", name: "on-join", events: ["join"], details: [], conditions: null, proxyConditions: null }], true, null, null); });
    await page.waitForSelector("#saved-show");
    bad = await faults("#saved-overlay .ps-dialog", true);
    say(!bad.length && await focus() === "saved-show", "the panel after Save offers it first", [bad, await focus()]);
    await picture("saved");
    await press("#saved-show");
    await page.waitForSelector("#show-overlay");
    say(await page.locator("#saved-overlay").count() === 0 && (await dialog()).of === "on-join", "it takes the place of that panel", await dialog());
    await picture("after-save");
    await page.keyboard.press("Escape");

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
