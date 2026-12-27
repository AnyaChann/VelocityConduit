"use strict";

// Everyday jobs browser acceptance (optional tool, like web-simple-acceptance.cjs): drives the real Weditor page in a real
// Chromium against the dev mock server. Covers M40e: the presets "Lobby command" and "When a server stops" with several
// servers; the names of the proxy's servers under a server field, one click to add, and a list to search in on a big network;
// "which one first", which appears with the second server; and the Wiki's "How do I...?", found by its search, whose links open
// the preset. At a laptop's 150% scale, on a wide screen with 40 servers, on a phone and on a very small one with a wide font,
// in both languages and themes.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_JOBS_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Everyday jobs browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark", env: { VC_MOCK_BUSY: "1" } },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana" }
};
var wanted = (process.env.VC_JOBS_RUNS || Object.keys(RUNS).join(",")).split(",");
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
    // what still fades in has other colours for the moment
    await page.waitForFunction(function () { return document.getAnimations().every(function (a) { return a.playState !== "running" || a.effect.getComputedTiming().endTime === Infinity; }); }, null, { timeout: 3000 }).catch(function () {});
    var found = await page.evaluate(function (where) {
      var out = [], box = document.querySelector(where).getBoundingClientRect();
      if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
      if (/\b(ui|diag|nav|preset)\.[a-z]+\.?[A-Za-z.]+|\{[a-z]+[:}]/.test(document.querySelector(where).textContent)) out.push("a text key or a placeholder is shown");
      if (box.left < -1 || box.right > innerWidth + 1) out.push("beside the screen");
      document.querySelectorAll(where + " *").forEach(function (e) {
        var r = e.getBoundingClientRect(), style = getComputedStyle(e);
        if (r.width < 3 /* read aloud only */ || style.visibility === "hidden" || e.closest("svg, .offscreen")) return;
        if (r.right > box.right + 1 || r.left < box.left - 1) out.push("outside: " + (e.className || e.tagName));
        if (!e.children.length && e.textContent && style.display !== "inline" && style.textOverflow !== "ellipsis" && e.clientWidth && e.scrollWidth > e.clientWidth + 1) out.push("cut: " + e.textContent.slice(0, 40));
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
  async function until(test, name, arg) {
    var ok = await page.waitForFunction(test, arg, { timeout: 5000 }).then(function () { return true; }, function () { return false; });
    say(ok, name);
  }
  function value(selector) { return page.inputValue(selector); }
  // is it there to be seen
  function seen(selector) { return page.locator(selector).first().isVisible(); }
  // one more server for a field: a click where a few are offered, a word typed into the list where there are many
  async function add(field, server) {
    if (!busy) { await press("#" + field + "-add-" + server); return; }
    await press("#" + field + "-choose");
    await page.waitForSelector(".select-options .select-option");
    await page.keyboard.type(server);
    await page.waitForTimeout(150);
    await page.keyboard.press("Enter");
  }
  async function choose(select, option) {
    await page.selectOption("#" + select, option);
  }
  var busy = !!how.env;

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#overview-host .ov-tiles");

    // ---- the Wiki page, and from there to a preset ----
    await page.evaluate(function () { document.getElementById("help-tab").click(); });
    await page.waitForSelector("#wiki-query");
    await page.fill("#wiki-query", vi ? "giu nguoi choi o lai" : "server stops");
    await page.waitForSelector("#wiki-article .wiki-result, #wiki-article button, #wiki-article a");
    await until(function (title) { return document.getElementById("wiki-article").textContent.indexOf(title) >= 0; }, "the search of the Wiki finds the question", vi ? "Làm thế nào để…?" : "How do I…?");
    await page.fill("#wiki-query", "");
    await page.waitForTimeout(250);
    await page.evaluate(function () { openWikiPage("how-do-i"); });
    await page.waitForSelector(".wiki-preset");
    var links = await page.evaluate(function () { return Array.from(document.querySelectorAll(".wiki-preset")).map(function (b) { return b.dataset.preset; }); });
    var all = await page.evaluate(function () { return api("/api/presets?lang=" + I18N.locale).then(function (r) { return r.presets.filter(function (p) { return !p.own; }).map(function (p) { return p.id; }); }); });
    say(all.length >= 25 && all.every(function (id) { return links.indexOf(id) >= 0; }), "the page answers with every preset there is", all.filter(function (id) { return links.indexOf(id) < 0; }));
    var wrong = await faults("#wiki-article", true);
    say(!wrong.length, "it fits and has no WCAG violation", wrong);
    await picture("wiki");
    await press('.wiki-preset[data-preset="lobby"]');
    await page.waitForSelector("#preset-in-servers");

    // ---- the preset with several servers ----
    say(await page.locator(".ps-dialog h2, #preset-overlay h2").first().innerText() === await words("preset.lobby.name"), "a name there opens the questions of that preset, under its own title");
    var offered = await value("#preset-in-servers");
    say(busy ? /^lobby, lobby-2, lobby-3, lobby-4$/.test(offered) : offered === "lobby", "it proposes the servers that sound like a lobby", offered);
    if (!busy) await add("preset-in-servers", "survival");
    else { await add("preset-in-servers", "creative"); }
    var expected = busy ? "lobby, lobby-2, lobby-3, lobby-4, creative" : "lobby, survival";
    say(await value("#preset-in-servers") === expected, "one more server is one click away", await value("#preset-in-servers"));
    await until(function (names) { return Array.from(document.querySelectorAll(".ps-result .mono, .ps-result code")).some(function (n) { return n.textContent.indexOf(names) >= 0; }); }, "the preview names all of them", expected);
    await page.waitForTimeout(250);
    wrong = await faults("#preset-overlay [role=dialog]", true);
    say(!wrong.length, "the dialog fits and has no WCAG violation", wrong);
    await picture("preset");
    await page.fill("#preset-in-servers", "lobby, two words");
    await page.locator("#preset-in-servers").blur();
    await until(function () { return document.getElementById("preset-in-servers-error").textContent.length > 10; }, "a name with a space in it is refused below the field");
    await page.fill("#preset-in-servers", "lobby, survival");
    await until(function () { return !document.getElementById("preset-in-servers-error").textContent; }, "and a right answer clears that");
    await page.waitForTimeout(400);
    await press("#preset-save");
    await page.waitForSelector("#preset-overlay", { state: "detached" });
    await page.waitForTimeout(400);
    await page.keyboard.press("Escape");
    var made = await page.evaluate(function () { return api("/api/commands/lobby/yaml").then(function (r) { return r.yaml; }); });
    say(/server:\s*\n\s*- lobby\s*\n\s*- survival/.test(made) && /pick: fewest/.test(made), "the file has a list and the choice", made);

    // ---- the form of the command ----
    await open("commands", "lobby");
    say(await value("#field-server") === "lobby, survival" && await seen("#field-pick-control") && await value("#field-pick") === "fewest", "the command's page has both");
    wrong = await faults("#detail", true);
    say(!wrong.length, "it fits and has no WCAG violation", wrong);
    await page.locator("#field-server").scrollIntoViewIfNeeded();
    await picture("command");
    await open("commands", "spawn");
    say(await value("#field-server") === "lobby" && !await seen("#field-pick-control"), "with one server nothing asks which one comes first");
    await page.waitForSelector(busy ? "#field-server-choose" : "#field-server-add-survival");
    await add("field-server", "minigames");
    say(await value("#field-server") === "lobby, minigames" && await seen("#field-pick-control"), "with the second one the question appears", await value("#field-server"));
    say(await value("#field-pick") === "", "and says what happens as long as nobody chooses");
    await choose("field-pick", "random");
    await page.locator("#field-pick-control").focus();
    await page.waitForTimeout(700);
    await until(function () { return api("/api/commands/spawn/yaml").then(function (r) { return /- minigames[\s\S]*pick: random/.test(r.yaml); }); }, "both are in the draft");
    await page.fill("#field-server", "lobby");
    say(await seen("#field-pick-control"), "what is set stays in sight when one server is left");
    await choose("field-pick", "");
    say(!await seen("#field-pick-control"), "and goes once it says nothing");
    await discard();

    // ---- the trigger for a server that stops ----
    await page.evaluate(function () { openPresets(null, { preset: "server-stops" }); });
    await page.waitForSelector("#preset-in-servers");
    await page.waitForTimeout(500);
    await press("#preset-save");
    await page.waitForSelector("#preset-overlay", { state: "detached" });
    await page.waitForTimeout(400);
    await picture("saved");
    await page.keyboard.press("Escape");
    await open("triggers", "server-stops");
    var when = await page.locator('.event-chip[data-event="server_stopped"]').innerText();
    say(when.indexOf(vi ? "Server của người chơi bị dừng" : "A player's server stops") >= 0, "the trigger's page says when it runs, in words", when);
    say(/stopped_server/.test(await page.locator("#detail").innerText()), "and which value it brings");
    await page.evaluate(function () { document.querySelector("#action-block-1 button:not([id^=action-menu])").click(); });
    await page.waitForSelector("#action-field-server");
    if (!busy) say(await value("#action-field-server") === "lobby", "its first action is the way to the lobby");
    await add("action-field-server", "minigames");
    say(await seen("#action-field-pick-control") && await value("#action-field-pick") === "fewest", "the action has the same field and the same question");
    wrong = await faults("#detail", true);
    say(!wrong.length, "it fits and has no WCAG violation", wrong);
    await page.locator("#action-field-server").scrollIntoViewIfNeeded();
    await picture("action");
    await discard();

    // ---- somebody who may only look ----
    var viewer = await context.newPage();
    await viewer.goto(base + "/dev-login?role=viewer");
    await viewer.waitForSelector("#overview-host .ov-tiles");
    await viewer.evaluate(function () { document.getElementById("help-tab").click(); openWikiPage("how-do-i"); });
    await viewer.waitForSelector("#wiki-article strong");
    say(!await viewer.locator(".wiki-preset").count() && (await viewer.locator("#wiki-article").innerText()).indexOf(await words("preset.lobby.name")) >= 0, "somebody who may only look reads the names and has nothing to press");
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
  var port = 23700 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nEveryday jobs browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
