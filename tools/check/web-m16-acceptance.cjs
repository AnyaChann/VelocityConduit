"use strict";

// M16 browser acceptance (optional tool, like web-m15-acceptance.cjs): drives the real Weditor page in a real
// Chromium against the dev mock server. Covers the read-only Integrations section of the Configs tab (M16f).
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.

var path = require("path");
var fs = require("fs");
var os = require("os");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP M16 browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var port = 19900 + Math.floor(Math.random() * 400);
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
// A plain address opens the Overview (web-overview-acceptance.cjs); this one opens the commands.
var COMMANDS = "#vc-workspace=" + encodeURIComponent('{"kind":"commands"}');
function check(ok, name, extra) { results.push(!!ok); console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : "")); }

waitForServer(function () { (async function () {
  var browser;
  try { browser = await playwright.chromium.launch(); } catch (e) { stopServer(); skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var context = await browser.newContext({ viewport: { width: 1280, height: 900 }, deviceScaleFactor: 1 });
  await context.addInitScript(function () { try { localStorage.setItem("vc-weditor-all-parts", "1"); } catch (e) { /* no storage */ } }); // nothing waits under More options here
  await context.grantPermissions(["clipboard-read", "clipboard-write"], { origin: base }).catch(function () {});
  var page = await context.newPage();
  var redeemCalls = 0;
  page.on("request", function (r) { if (r.url().indexOf("/api/session/redeem") >= 0) redeemCalls++; });
  var errors = [];
  page.on("pageerror", function (e) { errors.push(String(e)); });

  async function violations(label) {
    if (!axeSource) return [];
    // Let entrance transitions and toasts settle: axe samples colours, and a half-faded element is a false contrast failure.
    await page.waitForTimeout(700);
    await page.evaluate(axeSource);
    var res = await page.evaluate(async function () { return await axe.run(document, { runOnly: { type: "tag", values: ["wcag2a", "wcag2aa"] } }); });
    return res.violations.map(function (v) { return v.id + " (" + v.impact + ") " + v.nodes[0].target.join(" "); });
  }
  async function openFold(id) {
    if (!(await page.evaluate(function (i) { return !!(document.getElementById(i) || {}).open; }, id))) await page.click("#" + id + " > summary");
  }
  async function signIn() {
    await page.goto(base + "/dev-login" + COMMANDS);
    await page.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
    await page.waitForSelector("#list li", { timeout: 8000 }).catch(function () {});
  }
  async function visible(selector) {
    return await page.evaluate(function (s) { var n = document.querySelector(s); return !!n && !n.classList.contains("hidden") && n.offsetParent !== null; }, selector);
  }

  // ---- the Integrations section of the Configs tab ----
  await setMode("ok");
  await signIn();
  await page.click("#configs-tab");
  await page.waitForSelector(".config-integrations", { timeout: 6000 });
  check((await page.locator("#config-part-integrations h3").innerText()) === "Integrations", "the Configs tab has an Integrations section");
  check(/set in config\.yaml/.test(await page.locator("#config-part-integrations > p").first().innerText()), "and it says where that is set");
  var text = await page.locator(".config-integrations").innerText();
  check(text.indexOf("Velocity") >= 0 && text.indexOf("Active") >= 0 && text.indexOf("3.4.0") >= 0, "the proxy is listed as active with its version", text);
  check(text.indexOf("VeloAuth") >= 0 && text.indexOf("Not installed") >= 0, "VeloAuth is listed as not installed");
  check(text.indexOf("on: veloauth_auth_success") >= 0 && text.indexOf("auth_method") >= 0, "what VeloAuth provides is listed");
  check(text.indexOf("1 loaded trigger depends on it: welcome-login") >= 0, "the trigger that depends on it is named", text);
  check(text.indexOf("%proxy_server_online:") >= 0, "the proxy's placeholders are listed");
  check((await page.locator("#config-part-integrations input, #config-part-integrations select, #config-part-integrations textarea, #config-part-integrations button").count()) === 0, "there is nothing to edit in it");
  await page.locator("#configs-find").pressSequentially("veloauth");
  var sifted = await page.evaluate(function () { return [Array.from(document.querySelectorAll(".config-group")).filter(function (one) { return one.offsetHeight > 0; }).map(function (one) { return one.dataset.part; }).join(), document.querySelectorAll(".config-integrations > dt:not(.hidden)").length]; });
  check(sifted[0] === "integrations" && sifted[1] === 1, "a search leaves the settings that it names", JSON.stringify(sifted));
  await page.keyboard.press("Escape");
  check(await page.locator("#config-part-language").isVisible() && (await page.inputValue("#configs-find")) === "", "Escape empties it, and all of them are back");
  var found = await violations("integrations section");
  check(found.length === 0, "no accessibility violations" + (axeSource ? "" : " (axe-core not installed, skipped)"), found.join(" | "));

  // ---- the pickers say when something needs an integration that is not active ----
  await page.click('.tab[data-kind="triggers"]');
  await page.locator("#list").getByText("on-join", { exact: true }).first().click();
  await page.click("#trigger-events-toggle");
  await page.locator("#trigger-event-picker .pick-group").last().click();
  var authCard = page.locator('#trigger-event-picker .pick-item[data-id="veloauth_auth_success"]');
  check((await authCard.locator(".pick-needs").textContent()) === "Needs VeloAuth: Not installed", "an event of an integration that is not installed says so");
  await page.fill("#trigger-event-picker .pick-input", "join");
  check(await page.locator('#trigger-event-picker .pick-item[data-id="join"]').count() === 1 && await page.locator('#trigger-event-picker .pick-item[data-id="join"] .pick-needs').count() === 0, "an event that needs nothing has no badge");
  var onlyWhen = page.locator('#trigger-settings details.trigger-settings-advanced[data-flow-group="Only when"]');
  if (await onlyWhen.count()) await onlyWhen.evaluate(function (d) { bringOutPartOf(d); d.open = true; }); // while it holds nothing it is a word to press
  var conditionAdd = page.locator('#trigger-field-conditions .way-add:has-text("Condition")').first();
  if (await conditionAdd.count()) {
    await conditionAdd.click();
    await page.fill("#trigger-field-conditions .pick-input", "luckperms_group");
    check((await page.locator('#trigger-field-conditions .pick-item[data-id="luckperms_group:yes"] .pick-needs').textContent()) === "Needs LuckPerms: Not installed", "the search for a condition says it, too");
    await page.click('#trigger-field-conditions .pick-item[data-id="luckperms_group:yes"]');
    var optionTexts = await page.locator("#trigger-field-conditions select.trigger-condition-type").last().locator("option").allInnerTexts();
    check(optionTexts.indexOf("is in LuckPerms group (Needs LuckPerms: Not installed)") >= 0 && optionTexts.indexOf("is not in LuckPerms group (Needs LuckPerms: Not installed)") >= 0, "a condition of an integration is marked in the condition picker, both ways", optionTexts.join(" | "));
    check(optionTexts.indexOf("is on server") >= 0, "other conditions are not marked", optionTexts.join(" | "));
  } else {
    check(false, "the condition builder offers + Condition");
  }
  var found2 = await violations("event picker");
  check(found2.length === 0, "no accessibility violations in the event picker" + (axeSource ? "" : " (axe-core not installed, skipped)"), found2.join(" | "));

  check(errors.length === 0, "no script error during the whole run", errors.join(" | "));
  await browser.close();
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("M16 browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  stopServer();
  process.exit(failed === 0 ? 0 : 1);
})().catch(function (e) { console.log("FAIL M16 browser acceptance crashed: " + (e && e.stack || e)); stopServer(); process.exit(1); }); }, 60);
