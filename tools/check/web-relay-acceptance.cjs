"use strict";

// M26c relay acceptance (optional tool, like web-m16-acceptance.cjs): the real Weditor page in a real Chromium, opened
// through the local copy of the relay (relay/test/local-relay.mjs), against a real plugin web server with no listener
// (RelayTunnelCheck host mode). See docs/M26_RELAY_MODE_SCOPE.md.
//
// Needs `playwright` (with a Chromium) and `ws`, found through NODE_PATH, and VC_RELAY_JAVA_CP: the classpath with the
// plugin's classes, its dependencies and the compiled checks (run.sh and run.ps1 set it). axe-core is used when present.
// When one is missing it prints SKIP and exits 0.
//
// VC_RELAY_URL=https://… runs the same checks against a real relay (a deployed Worker, or `wrangler dev`) instead of the
// local copy; the checks that need to control the relay (one channel held, a frame altered) are then left out.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var url = require("url");

function skip(reason) { console.log("SKIP relay acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
try { require.resolve("ws"); } catch (e) { skip("ws is not installed (set NODE_PATH to a folder that has it)"); }
var javaClasspath = process.env.VC_RELAY_JAVA_CP;
if (!javaClasspath) skip("VC_RELAY_JAVA_CP is not set (the plugin's classpath; run.sh and run.ps1 set it)");
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var results = [];
function check(ok, name, extra) { results.push(!!ok); console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : "")); }

var host = null;
var relay = null;
function cleanup() {
  if (host) { try { host.kill(); } catch (e) { /* gone */ } }
}
process.on("exit", cleanup);

/** Starts the plugin side; resolves with a function that waits for the next LINK line. */
function startHost(relayUrl) {
  host = cp.spawn("java", ["-cp", javaClasspath, "RelayTunnelCheck", "host", relayUrl], { cwd: root, stdio: ["pipe", "pipe", "pipe"] });
  var buffered = "";
  var lines = [];
  var waiting = [];
  var output = [];
  function take(line) {
    output.push(line);
    if (line.indexOf("LINK ") === 0 || line.indexOf("FAILED") === 0) {
      if (waiting.length) waiting.shift()(line); else lines.push(line);
    }
  }
  host.stdout.on("data", function (chunk) {
    buffered += chunk.toString("utf8");
    var parts = buffered.split(/\r?\n/);
    buffered = parts.pop();
    parts.forEach(take);
  });
  host.stderr.on("data", function (chunk) { output.push(chunk.toString("utf8")); });
  return {
    next: function (timeoutMs) {
      if (lines.length) return Promise.resolve(lines.shift());
      return new Promise(function (resolve, reject) {
        var timer = setTimeout(function () { reject(new Error("no LINK from the plugin within " + timeoutMs + " ms: " + output.join(" | "))); }, timeoutMs);
        waiting.push(function (line) { clearTimeout(timer); resolve(line); });
      });
    },
    send: function (line) { host.stdin.write(line + "\n"); },
    output: output,
  };
}

(async function () {
  if (process.env.VC_RELAY_URL) {
    relay = { url: process.env.VC_RELAY_URL.replace(/\/+$/, ""), external: true, tamper: function () {}, channelCount: function () { return 1; }, close: function () {} };
    console.log("against the relay at " + relay.url);
  } else {
    var module = await import(url.pathToFileURL(path.join(root, "relay", "test", "local-relay.mjs")).href);
    relay = await module.startLocalRelay(0);
  }
  var plugin = startHost(relay.url);
  var first = await plugin.next(60000);
  if (first.indexOf("LINK ") !== 0) { check(false, "the plugin opened a relay channel", first); finish(); return; }
  var link = first.slice(5);
  check(link.indexOf(relay.url + "/#r=") === 0 && /&pair=/.test(link), "the plugin connected out to the relay and gave a link with the channel, key and pairing token");
  if (!relay.external) check(relay.channelCount() === 1, "the relay holds one channel");

  var browser;
  try { browser = await playwright.chromium.launch(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var context = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1 });
  var page = await context.newPage();
  var errors = [];
  page.on("pageerror", function (e) { errors.push(String(e)); });
  var httpToRelay = [];
  page.on("request", function (r) {
    if (r.url().indexOf(relay.url) === 0 && r.resourceType() !== "websocket") httpToRelay.push(new URL(r.url()).pathname);
  });

  await page.goto(link);
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 30000 });
  check(true, "Weditor loaded through the relay and signed in with the link");
  var key = link.slice(link.indexOf(".", link.indexOf("#r=")) + 1, link.indexOf("&pair="));
  check(page.url().indexOf(key) < 0 && page.url().indexOf("r=") < 0, "the key is taken out of the address bar", page.url());
  var blobs = await page.evaluate(function () { return document.querySelectorAll('script[src^="blob:"]').length; });
  check(blobs >= 20, "Weditor's own scripts came from the plugin through the tunnel (" + blobs + " blob scripts)");
  var look = await page.evaluate(function () {
    var said = JSON.parse(document.body.getAttribute("data-look"));
    applyLook(Object.assign({}, said, { colors: { normal: "#8b5cf6", warning: "auto", critical: "auto" }, animations: false }));
    var got = [said.grow, getComputedStyle(document.documentElement).getPropertyValue("--ok-a"), getComputedStyle(document.querySelector(".tab")).transitionDuration];
    applyLook(said);
    return got.concat(getComputedStyle(document.documentElement).getPropertyValue("--ok-a"));
  });
  check(look[0] === 2500 && look[1] === "#8b5cf6" && /^0s/.test(look[2]) && look[3] !== look[1], "how Weditor looks (editor.look) comes through the relay, and works on the page put together there", look.join(" | "));
  // /cdn-cgi/… is Cloudflare's own edge (Speed Brain's speculation rules, for example), answered before the Worker.
  check(httpToRelay.every(function (p) { return p === "/" || p === "/loader.js" || p.indexOf("/cdn-cgi/") === 0; }),
    "the relay served only the loader: every other request went through the tunnel", httpToRelay.join(", "));

  await page.waitForSelector("#overview-host .ov-tiles", { timeout: 15000 });
  check(true, "the Overview comes first (an API call with the session cookie, through the tunnel)");
  await page.click('.tab[data-kind="commands"]');
  await page.waitForSelector('#list :text("builtin")', { timeout: 15000 });
  check(true, "the commands are listed");

  await page.locator('#list :text("builtin")').first().click();
  await page.waitForSelector("#enabled-toggle", { timeout: 15000 });
  var before = await page.getAttribute("#enabled-toggle", "aria-checked");
  await page.click("#enabled-toggle");
  await page.waitForFunction(function (was) { var t = document.getElementById("enabled-toggle"); return t && t.getAttribute("aria-checked") !== was; }, before, { timeout: 15000 });
  var stored = await page.evaluate(function () {
    return fetch("/api/commands/builtin").then(function (r) { return r.json(); }).then(function (d) { return d.enabled; });
  });
  check(String(stored) === String(before !== "true"), "a change is saved through the tunnel (Enabled switched, CSRF and cookie included)", "before " + before + ", stored " + stored);

  // M41: here every script is a blob and the page has the relay's own rules for what it may load
  await page.evaluate(function () { document.getElementById("action-add-fold").open = true; document.getElementById("action-type-control").scrollIntoView({ block: "center" }); });
  await page.click("#action-type-control");
  await page.waitForSelector(".select-menu");
  await page.click(".select-menu .select-option:nth-child(" + (1 + await page.evaluate(function () { return Array.from(document.getElementById("action-type").options).map(function (one) { return one.value; }).indexOf("animation"); })) + ")");
  await page.waitForSelector("#anim-overlay .game-canvas", { timeout: 15000 });
  await page.waitForFunction(function () { return Number(document.getElementById("anim-at").value) >= 300; }, null, { timeout: 5000 });
  var saves = page.waitForEvent("download", { timeout: 30000 });
  await page.click("#anim-gif");
  var film = fs.readFileSync(await (await saves).path());
  check(film.slice(0, 6).toString("latin1") === "GIF89a" && film.length > 20000, "the animation creator plays and saves its moving picture through the tunnel", String(film.length));
  await page.keyboard.press("Escape");
  await page.waitForSelector("#anim-overlay", { state: "detached", timeout: 5000 });

  await page.click("#help-tab");
  await page.waitForSelector("#wiki-article h2", { timeout: 15000 });
  check(true, "the Wiki loads through the tunnel");

  // the relay lets no message through that is over 1 MiB, so what is larger travels in parts
  var large = await page.evaluate(function () {
    var text = "";
    for (var i = 0; i < 1000; i++) {
      text += "relay-large-" + i + ":\n  on: join\n  actions:\n    - type: message\n      message: \"" + "a line of words ".repeat(95) + "\"\n";
    }
    return uploadImport(text, "large.yml", "application/x-yaml").then(function (plan) {
      return { bytes: text.length, items: plan.items.length, added: plan.counts && plan.counts.new };
    }, function (error) { return { bytes: text.length, error: error.message || String(error) }; });
  });
  check(large.bytes > 1024 * 1024 && large.items === 1000, "an import of more than 1 MiB reaches the plugin, in parts, and its answer comes back", JSON.stringify(large));

  if (!relay.external) {
  relay.tamper(true);
  var tampered = await page.evaluate(function () {
    return Promise.race([
      fetch("/api/health").then(function () { return "answered"; }, function () { return "failed"; }),
      new Promise(function (resolve) { setTimeout(function () { resolve("no answer"); }, 3000); }),
    ]);
  });
  relay.tamper(false);
  check(tampered === "no answer", "a relay that alters a frame gets no answer: the plugin drops it", tampered);
  var after = await page.evaluate(function () { return fetch("/api/health").then(function (r) { return r.status; }); });
  check(after === 200, "the next honest frame is answered again", String(after));
  }

  await page.reload();
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 30000 });
  check(true, "a reload keeps the channel and the session (this tab only)");

  var stranger = await context.newPage();
  await stranger.goto(relay.url + "/");
  await stranger.waitForFunction(function () { var m = document.getElementById("vc-relay-message"); return m && /incomplete|không đầy đủ/.test(m.textContent); }, null, { timeout: 15000 });
  check(true, "a tab opened without the link says the link is incomplete");
  if (axeSource) {
    await stranger.evaluate(axeSource);
    var found = await stranger.evaluate(function () { return axe.run(document, { runOnly: { type: "tag", values: ["wcag2a", "wcag2aa"] } }).then(function (r) { return r.violations.map(function (v) { return v.id; }); }); });
    check(found.length === 0, "no accessibility violations on the loader page", found.join(", "));
  }
  var otherTab = await context.newPage();
  await otherTab.goto(relay.url + "/#r=" + "A".repeat(22) + "." + "B".repeat(43));
  await otherTab.waitForFunction(function () { var m = document.getElementById("vc-relay-message"); return m && /does not know|không nhận ra/.test(m.textContent); }, null, { timeout: 20000 });
  check(true, "a link to a channel the relay does not know says so");

  plugin.send("stop");
  await page.waitForFunction(function () { return /not connected|không kết nối/.test(document.body.textContent); }, null, { timeout: 20000 });
  check(true, "when the plugin stops, the page says the proxy is not connected");

  check(errors.length === 0, "no script error during the whole run", errors.join(" | "));
  await browser.close();
  finish();
})().catch(function (e) {
  console.log("FAIL relay acceptance crashed: " + (e && e.stack || e));
  if (host) console.log((host.spawnargs || []).join(" "));
  finish(true);
});

function finish(crashed) {
  var passed = results.filter(function (ok) { return ok; }).length;
  var failed = results.length - passed + (crashed ? 1 : 0);
  console.log("relay acceptance: " + passed + " passed, " + failed + " failed");
  cleanup();
  Promise.resolve(relay && relay.close()).then(function () { process.exit(failed === 0 ? 0 : 1); }, function () { process.exit(1); });
}
