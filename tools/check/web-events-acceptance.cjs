"use strict";

// M43e browser acceptance (optional tool, like web-m16-acceptance.cjs): drives the events, conditions and settings of M43e in the
// real Weditor page in a real Chromium against the dev mock server, whose definitions are fixtures/example-events.yaml: one
// trigger for each new event. At a laptop's 150% scale, on a phone and on a wide screen, in both languages and themes, and for
// somebody who may only look.
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_EVENTS_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every step.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP M43 events browser acceptance: " + reason); process.exit(0); }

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
var ALL = ["our-line", "closed", "members-only", "new-players-first", "from-afar", "back-where-they-were", "after-the-vote", "how-to-join", "arena-won", "survival-is-back", "tell-staff", "crowd", "christmas"];
var wanted = (process.env.VC_EVENTS_RUNS || Object.keys(RUNS).join(",")).split(",");
var results = [];

function check(ok, name, extra) {
  results.push(!!ok);
  console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : ""));
}

function startServer(port) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, { VC_MOCK_EVENTS: "1" }) });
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
  var page = await context.newPage(), errors = [], step = 0, vi = how.locale === "vi";
  page.setDefaultTimeout(8000);
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : typeof extra === "string" ? extra : JSON.stringify(extra).slice(0, 700)); }

  // Nothing in the definition is cut, stands outside it, or shows the key of a text
  async function look(name, scan) {
    await page.waitForTimeout(120);
    var faults = await page.evaluate(function () {
      var out = [], detail = document.getElementById("detail"), box = detail.getBoundingClientRect();
      detail.querySelectorAll("*").forEach(function (e) {
        var style = getComputedStyle(e), r = e.getBoundingClientRect();
        if (r.width < 2 || style.visibility === "hidden" || style.opacity === "0" || e.closest("svg, .offscreen, [hidden]")) return;
        for (var up = e.parentElement; up && up !== detail; up = up.parentElement) if (/auto|scroll|hidden|clip/.test(getComputedStyle(up).overflowX)) return;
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
  async function open(name) {
    await page.evaluate(function (name) { navigateToDefinition("triggers", name); }, name);
    await page.waitForFunction(function (name) { return state.detail && state.detail.name === name && document.querySelector("#detail .event-chip, #detail .preview, #detail .stage"); }, name);
    await page.waitForTimeout(200);
  }
  async function tab(name) { await page.evaluate(function (name) { document.getElementById("detail-tab-" + name).click(); }, name); await page.waitForTimeout(120); }
  async function yaml(name) { return page.evaluate(async function (name) { var body = await api("/api/triggers/" + name + "/yaml"); return String(body.draft || body.yaml || body.text || JSON.stringify(body)); }, name); }
  async function quiet() { await page.waitForTimeout(150); await page.waitForFunction(function () { return !state.busy; }); await page.waitForTimeout(150); }
  async function dropped() {
    await page.locator(".draft-discard").click();
    await page.locator(".confirm-dialog .danger").first().click();
    await page.waitForSelector(".draft-discard", { state: "detached" });
    await quiet();
  }
  async function type(field, value) { var box = page.locator("#trigger-field-" + field); await box.fill(value); await box.blur(); await quiet(); }

  try {
    await page.goto(base + "/dev-login" + (how.viewer ? "?role=viewer" : "") + "#vc-workspace=" + encodeURIComponent('{"kind":"triggers"}'));
    await page.waitForSelector("#list .row-name", { timeout: 10000 });
    if (how.font) await page.evaluate(function (font) { document.styleSheets[0].insertRule("* { font-family: " + font + " !important; }", 0); }, how.font);

    // ---- every one of them opens, and says in words what starts it
    for (var name of ALL) {
      await open(name);
      var said = await page.evaluate(function () { return document.getElementById("detail").innerText; });
      say(said.length > 60 && !/undefined|\[object|NaN/.test(said), name + " opens", said.slice(0, 200));
      await look(name, name === "our-line" || name === "how-to-join" || name === "christmas");
    }
    if (how.viewer) throw null;

    // ---- the server list
    await open("our-line");
    var ours = await page.evaluate(function () {
      var branch = document.querySelector("#action-editor .way-open").textContent.replace(/\s+/g, " ").trim();
      return { branch: branch, show: !!document.getElementById("definition-show"), list: document.querySelectorAll("#detail .sim-list-entry, #detail [class*='sim-list-']").length };
    });
    say(vi ? /^Nếu\s*hôm nay là ngày 12-24/.test(ours.branch) : /^If\s*it is the day 12-24/.test(ours.branch), "a condition about the day does not begin with the player", ours);
    say(!ours.show, "what only the server list shows has no button for the game");
    say(ours.list > 0, "the preview is an entry of the server list", ours);
    var offered = await page.evaluate(async function () {
      document.querySelector("#action-editor .way .act-plus").click();
      await new Promise(function (r) { setTimeout(r, 400); });
      return Array.prototype.map.call(document.querySelectorAll(".pick-items [data-type], .pick-item"), function (n) { return n.getAttribute("data-type") || n.textContent; });
    });
    say(offered.length > 0 && offered.length <= 6, "only what has a meaning in the server list is offered there", offered);
    await page.keyboard.press("Escape");
    await open("how-to-join");
    say(await page.locator("#definition-show").count() === 1, "what a player sees keeps its button");

    // ---- the settings of the new events
    await type("words", "ip, address, where");
    say(/words:/.test(await yaml("how-to-join")) && /address/.test(await yaml("how-to-join")), "the words of a chat message are kept", await yaml("how-to-join"));
    await dropped();
    await open("christmas");
    await type("dates", "12-24, 12-31");
    say(/12-31/.test(await yaml("christmas")), "the days of a schedule are kept", await yaml("christmas"));
    await dropped();
    await open("arena-won");
    say(await page.inputValue("#trigger-field-channel") === "myplugin:events", "the channel of another plugin's message");
    await open("back-where-they-were");
    say(await page.inputValue("#trigger-field-cookie") === "mynetwork:origin", "the cookie that is asked for");

    // ---- a dry run
    async function dry(name) {
      await open(name);
      await tab("try");
      await page.locator("#dryrun-run").click();
      await page.waitForSelector("#dryrun-result .dryrun-check");
      var got = await page.evaluate(function () { return { words: document.getElementById("dryrun-result").innerText, player: document.getElementById("dryrun-player").offsetParent !== null, server: document.getElementById("dryrun-server").offsetParent !== null }; });
      await look("a dry run of " + name, true);
      await tab("does");
      return got;
    }
    var chat = await dry("how-to-join"), ping = await dry("our-line"), down = await dry("tell-staff");
    say(chat.player && /ip, /.test(chat.words), "a dry run of a chat message names the words it waits for", chat);
    say(!ping.player && !down.player && down.server, "where nobody is, no player is asked for", [ping.player, down.player, down.server]);

    // ---- conditions that are true at some moment
    await open("crowd");
    say(await page.evaluate(function () { return !!document.querySelector("#detail .trigger-condition-editor"); }), "the conditions are what starts it, and stand open");
    await look("the conditions of a crowd", true);
  } catch (e) {
    if (e) {
      if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
      say(false, "the run reached its end", String(e && e.message).split("\n").slice(0, 3).join(" ") + " " + String(e.stack).split("\n").filter(function (l) { return /web-events/.test(l); })[0]);
    }
  }
  say(!errors.length, "no script errors", errors.slice(0, 3));
  await browser.close();
  server.kill();
}

(async function () {
  try { await (await playwright.chromium.launch()).close(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var port = 22000 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nM43 events browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error("HARNESS ERROR", e); process.exit(2); });
