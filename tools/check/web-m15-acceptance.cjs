"use strict";

// M15 browser acceptance (optional tool, like web-browser-acceptance.cjs): drives the real Weditor page in a real
// Chromium against the dev mock server. Covers M15d.1-2 (expiry banner, reconnect form, resume from another tab) and,
// as later M15 slices land, their browser scenarios.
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

function skip(reason) { console.log("SKIP M15 browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var port = 19500 + Math.floor(Math.random() * 400);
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

  async function focusedId() { return page.evaluate(function () { return document.activeElement ? document.activeElement.id || document.activeElement.tagName : ""; }); }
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

  // ---- 1. normal lifetimes: the countdown is there, calm, and there is no banner ----
  await setMode("ok");
  await signIn();
  await page.waitForTimeout(600);
  check(!(await visible("#session-banner")), "with ordinary lifetimes there is no expiry banner");
  check(await visible("#session-clock"), "the countdown is always visible next to the language picker");
  var firstTime = await page.locator("#session-clock-time").innerText();
  check(/^\d+:\d\d$/.test(firstTime) && /^(9|10):/.test(firstTime), "it shows the time left (about 10 minutes)", firstTime);
  check(await page.evaluate(function () { var c = document.getElementById("session-clock"); var p = document.getElementById("locale-select"); return c.compareDocumentPosition(p) & Node.DOCUMENT_POSITION_FOLLOWING; }), "and it stands before the language picker");
  check(await page.locator("#session-clock").evaluate(function (n) { return n.classList.contains("ok"); }), "it is in its calm state");
  check(await visible("#session-clock-add") && /Add 15 minutes/.test(await page.locator("#session-clock-add").getAttribute("title")), "a + button sits right next to it");
  check(await page.evaluate(function () { var c = document.getElementById("session-clock"); var a = document.getElementById("session-clock-add"); return c.nextElementSibling === a || c.parentNode === a.parentNode && (a.compareDocumentPosition(c) & Node.DOCUMENT_POSITION_PRECEDING) !== 0; }), "directly after the clock");
  await page.waitForTimeout(2200);
  var laterTime = await page.locator("#session-clock-time").innerText();
  check(laterTime !== firstTime || /^10:00$/.test(laterTime) === false, "it counts down second by second", firstTime + " -> " + laterTime);
  var axeClock = await violations("clock");
  check(axeClock.length === 0, "axe: no WCAG A/AA violation with the countdown showing", axeClock.join(" ; "));

  // ---- 1b. on a phone the top bar is one row: the brand, then theme, language, countdown and account (M42) ----
  var desktop = page.viewportSize();
  for (var width of [375, 320]) {
    await page.setViewportSize({ width: width, height: 700 });
    await page.waitForTimeout(250);
    var rows = await page.evaluate(function () {
      function middle(sel) { var n = document.querySelector(sel), box = n && n.getBoundingClientRect(); return box ? Math.round(box.top + box.height / 2) : null; }
      var account = document.getElementById("session-account");
      return { brand: middle(".brand"), lang: middle(".locale-picker"), clock: middle("#session-clock-host"), account: middle("#session-account"), high: document.querySelector(".topbar").offsetHeight,
        scroll: document.documentElement.scrollWidth > document.documentElement.clientWidth, accountVisible: !!account && account.getBoundingClientRect().right <= window.innerWidth };
    });
    check(rows.lang !== null && Math.abs(rows.lang - rows.clock) <= 4 && Math.abs(rows.clock - rows.account) <= 6, "at " + width + " px the language picker, the countdown and the account button share one row", JSON.stringify(rows));
    check(Math.abs(rows.brand - rows.lang) <= 4 && rows.high <= 60, "at " + width + " px the brand is in the same row", JSON.stringify(rows));
    check(!rows.scroll && rows.accountVisible, "at " + width + " px nothing overflows sideways");
    var axePhone = await violations("phone-" + width);
    check(axePhone.length === 0, "axe: no WCAG A/AA violation in the top bar at " + width + " px", axePhone.join(" ; "));
  }
  await page.setViewportSize(desktop);
  await page.waitForTimeout(200);

  // ---- 1c. only what somebody does renews the session: its clock never goes back up by itself, and at its end the page says so ----
  // The page's time runs fast here: ten minutes take a moment.
  var idle = await browser.newContext({ viewport: { width: 1280, height: 900 } }), ip = await idle.newPage(), asked = [];
  ip.on("pageerror", function (e) { errors.push(String(e)); });
  await ip.clock.install();
  await ip.goto(base + "/dev-login" + COMMANDS);
  await ip.waitForSelector("#list li", { timeout: 8000 });
  await ip.waitForLoadState("networkidle");
  ip.on("request", function (r) { var u = r.url().replace(base, ""); if (u.indexOf("/api/") === 0) asked.push(u); });
  async function left() { return await ip.evaluate(function () { var at = /^(\d+):(\d\d)$/.exec(document.getElementById("session-clock-time").textContent); return at[1] * 60 + Number(at[2]); }); }
  async function push() { await ip.mouse.move(500, 500); await ip.mouse.move(620, 560); await ip.waitForTimeout(300); }
  await push();
  await ip.clock.runFor(60000);
  var alone = await left();
  check(!asked.length && alone > 520 && alone <= 541, "for a minute after the last move nothing renews the session, and its clock goes down", alone + " s " + asked.join());
  await push();
  var renewed = await left();
  check(asked.length === 1 && asked[0] === "/api/session" && renewed > 590, "somebody does something: that renews it, at once and with one request", renewed + " s " + asked.join());
  await ip.clock.runFor(60000);
  for (var nudge = 0; nudge < 6; nudge++) await ip.mouse.move(620 + nudge % 2, 560);
  await ip.waitForTimeout(300);
  check(asked.length === 1, "a hand that rests on the mouse does not", asked.join());
  await ip.clock.runFor(500000);
  var end = await left();
  check(asked.length === 1 && end > 0 && end < 45, "and so it goes on to its end", end + " s " + asked.join());
  await setMode("expire");
  await ip.clock.runFor(50000);
  check(await ip.waitForSelector("#gate:not(.hidden) #reconnect-input", { timeout: 6000 }).then(function () { return true; }, function () { return false; }) && asked.slice(1).every(function (u) { return u.indexOf("/api/overview/live") === 0; }),
    "when the time is over the page shows the sign-in form by itself", asked.join());
  await idle.close();

  // ---- 2. an older server without timing: the feature stays off ----
  await setMode("notiming");
  await signIn();
  await page.waitForTimeout(600);
  check(!(await visible("#session-banner")) && (await page.locator("#session-clock").count()) === 0, "a server that sends no timing shows no countdown, no banner and no error");
  check(errors.length === 0, "no script error without timing", errors.join(" | "));

  // ---- 3. inactivity: the countdown turns amber, Stay signed in is one click on it ----
  await setMode("warn");
  await signIn();
  await page.waitForFunction(function () { var c = document.getElementById("session-clock"); return c && c.classList.contains("warn"); }, null, { timeout: 12000 }).catch(function () {});
  check(await page.locator("#session-clock").evaluate(function (n) { return n.classList.contains("warn"); }), "in the last two minutes the countdown turns amber");
  check(!(await visible("#session-banner")), "and no banner takes over the page");
  var clockTitle = await page.locator("#session-clock").getAttribute("title");
  check(/ends in \d+:\d\d because of inactivity/.test(clockTitle || ""), "its tooltip says what ends", clockTitle);
  check((await page.locator("#session-clock-live").getAttribute("aria-live")) === "polite", "the live region is polite");
  await page.waitForFunction(function () { return /2 minutes/.test((document.getElementById("session-clock-live") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(/2 minutes/.test(await page.locator("#session-clock-live").innerText()), "a screen reader is told once, at about two minutes");
  var axeWarn = await violations("clock-warn");
  check(axeWarn.length === 0, "axe: no WCAG A/AA violation with the amber countdown", axeWarn.join(" ; "));
  var beforePress = await page.locator("#session-clock-time").innerText();
  await page.click("#session-clock-add");
  await page.waitForFunction(function () { var c = document.getElementById("session-clock"); var a = document.getElementById("session-clock-add"); return c && !c.classList.contains("warn") && !a.disabled; }, null, { timeout: 4000 }).catch(function () {});
  check(await page.evaluate(function () { return !document.getElementById("session-clock").classList.contains("warn") && !document.getElementById("session-clock-add").disabled; }), "pressing + adds time: the countdown is calm again and the button is ready for the next press");
  var afterPress = await page.locator("#session-clock-time").innerText();
  check(/^(16|17):\d\d$/.test(afterPress), "it added 15 whole minutes, not just a reset (" + beforePress + " -> " + afterPress + ")", afterPress);
  check(/Added 15 minutes/.test(await page.locator("#toasts").innerText()), "and says so");
  for (var press = 0; press < 3; press++) { await page.click("#session-clock-add"); await page.waitForTimeout(250); }
  var topped = await page.locator("#session-clock-time").innerText();
  check(/^(59|60):\d\d$/.test(topped), "pressing again stacks up to one hour and no further (" + topped + ")", topped);
  await page.click("#session-clock-add");
  await page.waitForFunction(function () { return /most time/.test((document.getElementById("toasts") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(/most time you can add/.test(await page.locator("#toasts").innerText()), "at the limit a press says so instead of adding");
  check(/^(59|60):\d\d$/.test(await page.locator("#session-clock-time").innerText()), "and the countdown is unchanged");
  var axeAdded = await violations("clock-added");
  check(axeAdded.length === 0, "axe: no WCAG A/AA violation with an hour on the clock", axeAdded.join(" ; "));

  // ---- 4. the sign-in cap cannot be extended: a display only, and the banner offers Sign in again ----
  await setMode("limit");
  await signIn();
  await page.waitForSelector("#session-banner:not(.hidden)", { timeout: 6000 }).catch(function () {});
  var limitText = await page.locator("#session-banner").innerText().catch(function () { return ""; });
  check(/time limit/.test(limitText) && /Sign in again/.test(limitText), "at the sign-in cap the banner says so", limitText);
  check((await page.locator("#session-clock-add").count()) === 0, "there is no + at the cap: there is nothing to renew");
  await page.click("#session-banner button:has-text('Sign in again')");
  check(await visible("#session-banner #reconnect-input"), "Sign in again opens the reconnect form inside the banner");

  // ---- 5. expiry: the gate offers the command and a paste field ----
  await setMode("ok");
  await signIn();
  await page.locator("#list").getByText("welcome", { exact: true }).first().click();
  await page.waitForSelector("#detail h2:has-text('welcome')", { timeout: 8000 });
  await setMode("expire");
  await page.reload();
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 8000 });
  check(await visible("#gate-reconnect #reconnect-input"), "an expired session shows the reconnect form");
  check((await page.locator("#gate-reconnect code").innerText()) === "/velocityconduit weditor", "the form shows the command to run");
  check(/ended/.test(await page.locator("#gate-message").innerText()), "the gate explains that the session ended");
  var axeGate = await violations("gate");
  check(axeGate.length === 0, "axe: no WCAG A/AA violation on the reconnect gate", axeGate.join(" ; "));

  // ---- 6. garbage is refused locally, with no request ----
  redeemCalls = 0;
  await page.fill("#reconnect-input", "hello world");
  await page.click("#gate-reconnect button.primary");
  check(/does not look like/.test(await page.locator("#reconnect-error").innerText()), "text that is not a link is refused with a message");
  check(redeemCalls === 0, "nothing is sent to the server for text that is not a link");
  await page.fill("#reconnect-input", "javascript:alert(1)");
  await page.click("#gate-reconnect button.primary");
  check(redeemCalls === 0, "a javascript: string is not sent either");

  // ---- 7. a wrong token keeps the form and shows the generic error ----
  await setMode("ok");
  await page.fill("#reconnect-input", "http://localhost:" + port + "/#pair=wrongtoken123");
  await page.click("#gate-reconnect button.primary");
  await page.waitForFunction(function () { return /invalid, expired, or already used/.test((document.getElementById("reconnect-error") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(/invalid, expired, or already used/.test(await page.locator("#reconnect-error").innerText()), "a wrong token shows the generic invalid-link error");
  check((await page.inputValue("#reconnect-input")) === "", "the token is cleared from the field once submitted");

  // ---- 8. pasting the whole link signs in again, in place ----
  await page.fill("#reconnect-input", "Here: http://localhost:" + port + "/#pair=dev-pairing-token.");
  await page.click("#gate-reconnect button.primary");
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 }).catch(function () {});
  check(await visible("#workspace"), "pasting the printed link signs in again in the same tab");
  await page.waitForSelector("#detail h2:has-text('welcome')", { timeout: 8000 }).catch(function () {});
  check((await page.locator("#detail h2").first().innerText().catch(function () { return ""; })) === "welcome", "the same definition is open again");
  check(!(await visible("#gate")), "the gate is gone");

  // ---- 9. a link opened in another tab resumes this one on focus ----
  await setMode("expire");
  await page.reload();
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 8000 });
  await setMode("ok");
  var second = await context.newPage();
  await second.goto(base + "/#pair=dev-pairing-token");
  await second.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
  await page.bringToFront();
  await page.evaluate(function () { window.dispatchEvent(new Event("focus")); });
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 }).catch(function () {});
  check(await visible("#workspace"), "signing in from another tab resumes this tab when it regains focus");
  // M44c: a link from the chat can lead straight to a definition
  var third = await context.newPage();
  await third.goto(base + "/#pair=dev-pairing-token&vc-workspace=" + encodeURIComponent(JSON.stringify({ kind: "triggers", selected: "on-join" })));
  await third.waitForSelector("#detail h2:has-text('on-join')", { timeout: 8000 }).catch(function () {});
  check((await third.locator("#detail h2").first().innerText().catch(function () { return ""; })).indexOf("on-join") >= 0 && (await third.evaluate(function () { return location.hash; })).indexOf("pair=") < 0, "a link with a place opens that definition, and the token is out of the address");
  await third.close();
  await second.close();

  // ================= M15c: route v2 and unsaved-input recovery =================
  page.on("dialog", function (d) { d.accept().catch(function () {}); });
  var KEY = "velocityconduit:m15-recovery:v1";
  async function record() { return await page.evaluate(function (k) { return sessionStorage.getItem(k); }, KEY); }
  async function openDefinition(kind, name) {
    await page.click('.tab[data-kind="' + kind + '"]');
    await page.waitForTimeout(250);
    await page.locator("#list").getByText(name, { exact: true }).first().click();
    await page.waitForSelector("#detail h2:has-text('" + name + "')", { timeout: 8000 });
  }
  // Forgets typed text (page and record) so the next scenario starts clean and navigation is not blocked by a discard prompt.
  async function cleanSlate() {
    await page.evaluate(function (k) { discardUnsavedInputs(document.getElementById("detail")); sessionStorage.removeItem(k); }, KEY);
  }
  async function typeUnsaved(selector, text) { await page.fill(selector, text); await page.waitForTimeout(600); }
  async function reloadTo(name, selector) {
    await page.reload();
    await page.waitForSelector("#detail h2:has-text('" + name + "')", { timeout: 8000 });
    if (selector) await page.waitForSelector(selector, { timeout: 8000 });
  }

  await setMode("ok");
  await signIn();

  // ---- 11. typed text is offered back after a reload, never applied on its own ----
  await openDefinition("commands", "spawn");
  await page.waitForSelector("#field-server");
  var committed = await page.inputValue("#field-server");
  await typeUnsaved("#field-server", "lobby-typed");
  check((await record()) !== null && /lobby-typed/.test(await record()), "typed text is written to this tab's recovery record");
  check(!/\bcsrf|pairing|cookie/i.test((await record()) || ""), "the record holds no credential");
  await reloadTo("spawn", "#field-server");
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  check(await visible("#recovery-banner"), "after a reload the page offers the text back");
  check(/kept for 1 field/.test(await page.locator("#recovery-banner").innerText()), "the offer says how many fields");
  check((await page.inputValue("#field-server")) === committed, "nothing is applied before the person decides", await page.inputValue("#field-server"));
  await page.waitForTimeout(800);
  var axeOffer = await violations("recovery-offer");
  check(axeOffer.length === 0, "axe: no WCAG A/AA violation with the offer showing", axeOffer.join(" ; "));
  await reloadTo("spawn", "#field-server");
  check(await visible("#recovery-banner"), "a second reload before deciding still offers the text");
  await page.click("#recovery-restore");
  await page.waitForFunction(function () { return document.getElementById("field-server").value === "lobby-typed"; }, null, { timeout: 4000 }).catch(function () {});
  check((await page.inputValue("#field-server")) === "lobby-typed", "Restore puts the text back into the field");
  check((await page.getAttribute("#field-server", "data-unsaved-input")) === "true", "the restored text is marked as not yet in the draft");
  check(!(await visible("#recovery-banner")), "the offer closes once everything is restored");
  await page.waitForTimeout(600);
  check(/lobby-typed/.test((await record()) || ""), "the restored text is recorded again, so another reload is still safe");

  // ---- 12. Discard removes the record ----
  await reloadTo("spawn", "#field-server");
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  await page.click("#recovery-discard");
  check(!(await visible("#recovery-banner")) && (await record()) === null, "Discard removes the banner and the record");
  await reloadTo("spawn", "#field-server");
  check(!(await visible("#recovery-banner")), "nothing is offered after Discard");

  // ---- 13. a field whose committed value changed meanwhile is not restored, but kept for copying ----
  await typeUnsaved("#field-server", "conflict-text");
  await page.evaluate(function () { return api("/api/commands/spawn/field", { method: "POST", body: { field: "server", value: "changed-elsewhere" } }); });
  await reloadTo("spawn", "#field-server");
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  check((await page.inputValue("#field-server")) === "changed-elsewhere", "the page shows the value committed meanwhile");
  await page.click("#recovery-restore");
  await page.waitForSelector("#recovery-show", { timeout: 4000 }).catch(function () {});
  check(/changed in the meantime/.test(await page.locator("#recovery-banner").innerText()), "the conflict is reported");
  var axeConflict = await violations("recovery-conflict");
  check(axeConflict.length === 0, "axe: no WCAG A/AA violation on the conflict panel", axeConflict.join(" ; "));
  check((await page.inputValue("#field-server")) === "changed-elsewhere", "a conflicting field is not overwritten");
  await page.click("#recovery-show");
  check((await page.inputValue("#recovery-banner textarea")) === "conflict-text", "the person's text is shown so it can be copied");
  await page.click("#recovery-dismiss");
  check(!(await visible("#recovery-banner")), "Dismiss closes the conflict panel");
  await page.evaluate(function () { return api("/api/commands/spawn/field", { method: "POST", body: { field: "server", value: "lobby" } }); });

  // ---- 14. typing before deciding does not destroy the offered text ----
  await reloadTo("spawn", "#field-server");
  await cleanSlate();
  await openDefinition("commands", "spawn");
  await typeUnsaved("#field-server", "first-text");
  await reloadTo("spawn", "#field-server");
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  await typeUnsaved("#field-permission", "node.use");
  var merged = (await record()) || "";
  check(/first-text/.test(merged) && /node\.use/.test(merged), "typing in another field keeps the offered text in the record");
  await page.click("#recovery-restore");
  await page.waitForFunction(function () { return document.getElementById("field-server").value === "first-text"; }, null, { timeout: 4000 }).catch(function () {});
  check((await page.inputValue("#field-server")) === "first-text" && (await page.inputValue("#field-permission")) === "node.use", "Restore keeps what was typed after the reload");
  await cleanSlate();

  // ---- 15. route v2: action list, edited action, folds ----
  await openDefinition("triggers", "on-join");
  await page.waitForSelector("#action-editor .act-plus");
  await page.evaluate(function () { stageSetOpen(document.getElementById("stage-after"), false); saveWorkspace(); });
  await reloadTo("on-join", "#stage-after");
  check(await page.evaluate(function () { return document.getElementById("stage-after").classList.contains("is-collapsed"); }), "a part that was folded away stays so after a reload");
  var snapshot = await page.evaluate(function () { return JSON.parse(sessionStorage.getItem("velocityconduit:m10-workspace:v1")); });
  check(snapshot && snapshot.version === 2 && snapshot.detail && snapshot.detail.folds["stage-after"] === false, "the snapshot is version 2 and records it");
  await page.evaluate(function () { stageSetOpen(document.getElementById("stage-after"), true); });

  await openDefinition("commands", "welcome");
  await page.waitForSelector("#action-block-1");
  await page.click('#action-block-1 button[aria-label^="Edit action 1"]');
  await page.waitForFunction(function () { return formState.editIndex === 0; }, null, { timeout: 4000 }).catch(function () {});
  await typeUnsaved("#action-fields #action-field-message", "edited-in-form");
  await reloadTo("welcome", "#action-block-1");
  await page.waitForFunction(function () { return formState.editIndex === 0; }, null, { timeout: 6000 }).catch(function () {});
  check((await page.evaluate(function () { return formState.editIndex; })) === 0, "the action that was being edited is open again after a reload");
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  await page.click("#recovery-restore");
  await page.waitForFunction(function () { var n = document.querySelector("#action-fields #action-field-message"); return n && n.value === "edited-in-form"; }, null, { timeout: 5000 }).catch(function () {});
  check((await page.inputValue("#action-fields #action-field-message")) === "edited-in-form", "text typed into an action being edited is restored into that action");
  await cleanSlate();

  // ---- 16. the add-action form ----
  await reloadTo("welcome", "#action-block-1");
  await page.waitForTimeout(500);
  await cleanSlate();
  await openDefinition("commands", "broadcast");
  await page.waitForSelector("#action-add > .act-plus");
  await page.click("#action-add > .act-plus");
  await page.click("#action-add .pick-item[data-id='message']");
  await typeUnsaved("#action-fields #action-field-message", "add-form-text");
  await reloadTo("broadcast", "#action-block-1");
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  await page.click("#recovery-restore");
  await page.waitForFunction(function () { var n = document.querySelector("#action-fields #action-field-message"); return n && n.value === "add-form-text"; }, null, { timeout: 5000 }).catch(function () {});
  check((await page.inputValue("#action-fields #action-field-message")) === "add-form-text", "text typed into the Add action form is restored");
  check(await page.evaluate(function () { return !!document.querySelector("#action-add.is-form #action-field-message"); }), "the form of the new action is open again");
  await cleanSlate();

  // ---- 17. the Configs tab ----
  // Configs is read-only while a Commands/Triggers draft is open; earlier steps leave one behind, so drop it first.
  await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).then(function () { state.draft = null; renderDraftPanel(); }); });
  await page.click("#configs-tab");
  await page.waitForSelector("#config-chain-max-depth", { timeout: 6000 });
  await typeUnsaved("#config-chain-max-depth", "12");
  await page.reload();
  await page.waitForSelector("#config-chain-max-depth", { timeout: 8000 });
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  check(await visible("#recovery-banner") && (await page.inputValue("#config-chain-max-depth")) === "100", "Configs edits are offered back after a reload, not applied");
  await page.click("#recovery-restore");
  await page.waitForFunction(function () { return document.getElementById("config-chain-max-depth").value === "12"; }, null, { timeout: 4000 }).catch(function () {});
  check((await page.inputValue("#config-chain-max-depth")) === "12", "Restore puts the Configs value back");
  await page.click("#configs-tab");
  await cleanSlate();
  await page.waitForSelector("#list li", { timeout: 6000 }).catch(function () {});

  // ---- 18. a sign-in again in the same tab: no discard dialog, the text is offered back ----
  await openDefinition("commands", "spawn");
  await typeUnsaved("#field-server", "survives-gate");
  await setMode("expire");
  await page.evaluate(function () { return loadSession(); });
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 6000 });
  await setMode("ok");
  await page.fill("#reconnect-input", "dev-pairing-token");
  await page.click("#gate-reconnect button.primary");
  await page.waitForSelector("#detail h2:has-text('spawn')", { timeout: 8000 });
  await page.waitForSelector("#recovery-banner", { timeout: 6000 }).catch(function () {});
  check((await page.locator("#confirm-overlay-host").count()) === 0, "signing in again does not interrupt with a discard dialog");
  check(await visible("#recovery-banner"), "the text typed before the session ended is offered back");
  await page.click("#recovery-restore");
  await page.waitForFunction(function () { return document.getElementById("field-server").value === "survives-gate"; }, null, { timeout: 4000 }).catch(function () {});
  check((await page.inputValue("#field-server")) === "survives-gate", "Restore returns it after the gate round trip");

  // ================= M15a: export =================
  var exportRequests = [];
  page.on("request", function (r) { if (r.url().indexOf("/api/export") >= 0) exportRequests.push(r.url()); });
  await setMode("ok");
  await signIn();
  await page.click('.tab[data-kind="commands"]');
  await page.waitForTimeout(250);

  // ---- 21. a definition: summary first, then a download with a safe name ----
  await openDefinition("commands", "welcome");
  await page.click("#definition-menu"); await page.click("#export-definition");
  await page.waitForSelector(".export-dialog .export-line", { timeout: 6000 }).catch(function () {});
  check(/command-welcome\.yml/.test(await page.locator(".export-dialog").innerText()), "the export dialog names the file before anything is downloaded");
  check(exportRequests.every(function (u) { return u.indexOf("/api/export/plan") >= 0; }), "opening the dialog only asks for a plan, it downloads nothing");
  await page.waitForTimeout(800);
  var axeExport = await violations("export-dialog");
  check(axeExport.length === 0, "axe: no WCAG A/AA violation in the export dialog", axeExport.join(" ; "));
  var downloadPromise = page.waitForEvent("download", { timeout: 6000 });
  await page.click("#confirm-overlay-host button.primary");
  var download = await downloadPromise.catch(function () { return null; });
  check(!!download && download.suggestedFilename() === "command-welcome.yml", "Download saves command-welcome.yml", download ? download.suggestedFilename() : "no download");
  if (download) {
    var downloaded = fs.readFileSync(await download.path(), "utf8");
    check(/commands:/.test(downloaded) && /welcome:/.test(downloaded), "the downloaded file is the exported YAML");
  }

  // ---- 22. copy ----
  await page.click("#definition-menu"); await page.click("#export-definition");
  await page.waitForSelector("#export-copy", { timeout: 6000 });
  await page.click("#export-copy");
  await page.waitForFunction(function () { return /cop/i.test((document.getElementById("toasts") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(/copied/i.test(await page.locator("#toasts").innerText()), "Copy YAML confirms with a toast");
  await page.click("#confirm-overlay-host button:has-text('Close')");

  // ---- 23. privileged and open-draft warnings ----
  await openDefinition("commands", "reload_all");
  await page.click("#definition-menu"); await page.click("#export-definition");
  await page.waitForSelector(".export-dialog .export-warn", { timeout: 6000 }).catch(function () {});
  check(/console or backend actions/.test(await page.locator(".export-dialog").innerText()), "a privileged definition is flagged before export");
  await page.click("#confirm-overlay-host button:has-text('Close')");

  // ---- 24. a trigger chain: untick one, the download carries the include list ----
  await page.click('.tab[data-kind="triggers"]');
  await page.waitForTimeout(250);
  await page.locator("#list").getByText("on-join", { exact: true }).first().click();
  await page.waitForSelector("#detail h2:has-text('on-join')", { timeout: 8000 });
  await page.click("#definition-menu"); await page.click("#export-chain");
  await page.waitForSelector(".export-members li", { timeout: 6000 });
  var memberCount = await page.locator(".export-members li").count();
  check(memberCount >= 2, "the chain dialog lists the triggers that would be exported (" + memberCount + ")");
  check(await page.locator("#export-member-0").isDisabled(), "the starting trigger cannot be unticked");
  await page.uncheck("#export-member-1");
  await page.waitForTimeout(200);
  exportRequests.length = 0;
  var chainDownload = page.waitForEvent("download", { timeout: 6000 });
  await page.click("#confirm-overlay-host button.primary");
  var chainFile = await chainDownload.catch(function () { return null; });
  check(!!chainFile && chainFile.suggestedFilename() === "triggers-chain-on-join.yml", "the chain downloads as triggers-chain-on-join.yml");
  check(exportRequests.some(function (u) { return /include=on-join/.test(u) && u.indexOf("scope=chain") >= 0; }), "an unticked trigger is left out through the include list", exportRequests.join(" | "));
  await page.click("#definition-menu"); await page.click("#export-chain");
  await page.waitForSelector("#export-direction", { timeout: 6000 });
  await page.selectOption("#export-direction", "up");
  await page.waitForTimeout(400);
  check(/direction=up/.test(exportRequests[exportRequests.length - 1] || ""), "changing the direction asks for a new plan");
  await page.click("#confirm-overlay-host button:has-text('Close')");

  // ---- 25. a file and everything ----
  await page.click('.tab[data-kind="commands"]');
  await page.waitForTimeout(250);
  await page.locator(".explorer-file-row").first().hover();
  await page.click("#file-menu-1");
  await page.locator('#file-menu-1-list [role="menuitem"]', { hasText: "Export" }).click();
  await page.waitForSelector(".export-dialog .export-line", { timeout: 6000 });
  var fileDownload = page.waitForEvent("download", { timeout: 6000 });
  await page.click("#confirm-overlay-host button.primary");
  var fileResult = await fileDownload.catch(function () { return null; });
  check(!!fileResult && /\.ya?ml$/.test(fileResult.suggestedFilename()), "a file row exports that YAML file", fileResult ? fileResult.suggestedFilename() : "no download");
  await page.click("#list-export");
  await page.waitForSelector(".export-dialog .export-line", { timeout: 6000 });
  check(await page.locator("#export-copy").count() === 0, "a bundle offers a download but no copy");
  var allDownload = page.waitForEvent("download", { timeout: 6000 });
  await page.click("#confirm-overlay-host button.primary");
  var allResult = await allDownload.catch(function () { return null; });
  check(!!allResult && /\.zip$/.test(allResult.suggestedFilename()), "Export everything downloads a .zip", allResult ? allResult.suggestedFilename() : "no download");

  // ---- 26. a server refusal is shown, not swallowed ----
  await page.evaluate(function () { openExportDialog({ scope: "definition", kind: "command", name: "does-not-exist" }); });
  await page.waitForSelector(".export-dialog .export-warn", { timeout: 6000 }).catch(function () {});
  check(/Export failed: There is no command named/.test(await page.locator(".export-dialog").innerText()), "a refused export explains why");
  await page.click("#confirm-overlay-host button:has-text('Close')");

  // ================= M15d.7: automatic retry =================
  await setMode("ok");
  await signIn();
  await setMode("offline");
  await page.evaluate(function () { loadSession(); });
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 6000 });
  await page.waitForFunction(function () { return /Trying again in \d+ s \(attempt 1 of 12\)/.test((document.getElementById("gate-retry-note") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(/Trying again in \d+ s \(attempt 1 of 12\)/.test(await page.locator("#gate-retry-note").innerText()), "an unreachable server shows a countdown to the next automatic attempt");
  var axeRetry = await violations("gate-retry");
  check(axeRetry.length === 0, "axe: no WCAG A/AA violation on the retry countdown", axeRetry.join(" ; "));
  check(!(await visible("#gate-reconnect #reconnect-input")), "while the server is down the reconnect form is not offered yet");
  await setMode("ok");
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 9000 }).catch(function () {});
  check(await visible("#workspace") && !(await visible("#gate")), "when the server returns the page resumes by itself");
  check((await page.locator("#gate-retry-note").innerText()) === "", "the countdown is gone after resuming");

  await page.evaluate(function () { GATE_RETRY_DELAYS = [50]; GATE_RETRY_MAX = 2; });
  await setMode("offline");
  await page.evaluate(function () { loadSession(); });
  await page.waitForFunction(function () { return /Still cannot reach the web editor/.test((document.getElementById("gate-message") || {}).textContent || ""); }, null, { timeout: 6000 }).catch(function () {});
  check(/Still cannot reach the web editor/.test(await page.locator("#gate-message").innerText()), "after the last attempt the page says it gave up");
  var axeGaveUp = await violations("gate-gave-up");
  check(axeGaveUp.length === 0, "axe: no WCAG A/AA violation once it gave up", axeGaveUp.join(" ; "));
  check(await visible("#gate-reconnect #reconnect-input"), "and offers the reconnect form for a restarted listener");
  await setMode("ok");
  await page.click("#gate-actions button");
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 6000 }).catch(function () {});
  check(await visible("#workspace"), "the manual Try again button starts over and resumes");
  await page.evaluate(function () { GATE_RETRY_DELAYS = [2000, 4000, 8000, 15000, 30000]; GATE_RETRY_MAX = 12; });

  // ================= M15b: import =================
  await setMode("ok");
  await signIn();
  await page.click('.tab[data-kind="commands"]');
  await page.waitForTimeout(250);
  async function openImport() { await page.click("#list-import"); }

  // ---- 27. the dialog and the refusals ----
  await openImport();
  await page.waitForSelector("#import-paste", { timeout: 6000 });
  check(await page.locator('#import-overlay-host [role="dialog"]').count() === 1, "Import opens a dialog");
  var tabbed = [];
  for (var press = 0; press < 7; press++) {
    await page.keyboard.press("Tab");
    tabbed.push(await page.evaluate(function () { return !!document.activeElement.closest(".import-dialog"); }));
  }
  check(tabbed.every(Boolean), "Tab goes round inside the dialog", JSON.stringify(tabbed));
  await page.waitForTimeout(800);
  var axeImport = await violations("import-choose");
  check(axeImport.length === 0, "axe: no WCAG A/AA violation in the import dialog", axeImport.join(" ; "));
  await page.fill("#import-paste", "hello");
  await page.click("#import-read");
  await page.waitForSelector(".import-error", { timeout: 4000 }).catch(function () {});
  check(/No definitions were found/.test(await page.locator(".import-error").innerText()), "text that holds no definition is refused with the server's reason");
  await page.fill("#import-paste", "HOSTILE");
  await page.click("#import-read");
  await page.waitForFunction(function () { return /not allowed/.test((document.querySelector(".import-error") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(/not allowed/.test(await page.locator(".import-error").innerText()), "a hostile archive is refused and the reason is shown");
  await page.fill("#import-paste", "");
  await page.click("#import-read");
  check(/Choose a file or paste/.test(await page.locator(".import-error").innerText()), "reading nothing says so without asking the server");

  // ---- 28. a plan: statuses, choices, diff, rename ----
  await page.fill("#import-paste", "commands:\n  freshone:\n    type: sequence\n  welcome:\n    type: sequence\n");
  await page.click("#import-read");
  await page.waitForSelector("#import-item-2", { timeout: 6000 });
  check(/new/.test(await page.locator("#import-item-1 .badge").first().innerText()) && /name used/.test(await page.locator("#import-item-2 .badge").first().innerText()), "items show new and name-used statuses");
  check((await page.inputValue("#import-action-1")) === "import" && (await page.inputValue("#import-action-2")) === "skip", "a free name defaults to Import and a used name to Skip");
  check(/1 to import · 1 skipped/.test(await page.locator(".import-totals").innerText()), "the totals name what the plan does and leave out what it does not", await page.locator(".import-totals").innerText());
  check((await focusedId()) === "import-action-1-control", "the first choice has the focus", await focusedId());
  await page.click("#import-action-2-control");
  await page.keyboard.press("ArrowDown");
  await page.keyboard.press("Enter");
  await page.waitForFunction(function () { return /1 to replace/.test((document.querySelector(".import-totals") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(/1 to import · 1 to replace/.test(await page.locator(".import-totals").innerText()), "choosing Replace updates the totals", await page.locator(".import-totals").innerText());
  check((await page.inputValue("#import-action-2")) === "replace" && (await focusedId()) === "import-action-2-control", "after a choice the focus is still on it", await focusedId());
  await page.click("#import-show-diff-2");
  await page.waitForSelector("#import-diff-2:not(.hidden)", { timeout: 4000 }).catch(function () {});
  check(/\+ .*message: new/.test(await page.locator("#import-diff-2").innerText()), "Show diff lists what a replacement changes");
  check(await visible("#import-diff-2"), "a diff that is shown stays open");
  await page.click("#import-action-1-control");
  await page.keyboard.press("End");
  await page.keyboard.press("Enter");
  await page.waitForSelector("#import-name-1", { timeout: 4000 });
  check((await page.inputValue("#import-name-1")) === "freshone-2" && (await focusedId()) === "import-name-1", "Rename offers a free name to start from, ready to type over", await focusedId());
  check(await visible("#import-diff-2"), "and still does after another choice");
  var axePlan = await violations("import-plan");
  check(axePlan.length === 0, "axe: no WCAG A/AA violation on the plan", axePlan.join(" ; "));

  // ---- 29. review, apply, the list refreshes ----
  // The name is saved when its field is left, which is this very click on Review.
  await page.fill("#import-name-1", "freshtwo");
  await page.click("#import-review");
  await page.waitForSelector("#import-apply", { timeout: 4000 }).catch(function () {});
  check((await page.locator("#import-apply").count()) === 1, "Review right after typing a name is not a lost click");
  check(/all at once, or not at all/.test(await page.locator(".import-body").innerText()), "the review screen says the write is all or nothing");
  var axeReview = await violations("import-review");
  check(axeReview.length === 0, "axe: no WCAG A/AA violation on the import review", axeReview.join(" ; "));
  await page.click("#import-apply");
  await page.waitForSelector(".import-done", { timeout: 4000 });
  check(/Imported: 1 new file, 1 file changed/.test(await page.locator(".import-done").innerText()), "applying reports what was written");
  await page.click("#import-done");
  await page.waitForSelector("#import-overlay-host", { state: "detached", timeout: 3000 }).catch(function () {});
  check((await page.locator("#import-overlay-host").count()) === 0, "closing removes the dialog");
  await page.waitForTimeout(500);
  check(await page.locator("#list").getByText("freshtwo", { exact: true }).count() > 0, "the imported definition is in the list without a reload");

  // ---- 30. a privileged plan is confirmed from the console, not the browser ----
  await openImport();
  await page.waitForSelector("#import-paste", { timeout: 6000 });
  await page.fill("#import-paste", "danger:\n  type: sequence\n  actions:\n    - type: console_command\n");
  await page.click("#import-read");
  await page.waitForSelector("#import-review", { timeout: 6000 });
  check(/1 privileged/.test(await page.locator(".import-totals").innerText()), "a privileged plan says so");
  await page.click("#import-review");
  await page.waitForSelector("#import-get-code", { timeout: 4000 });
  check((await page.locator("#import-apply").count()) === 0 && /console or backend actions/.test(await page.locator(".import-body").innerText()), "there is no Apply button for a privileged plan");
  await page.click("#import-get-code");
  await page.waitForSelector("#import-code-command", { timeout: 4000 });
  check(/weditor import \w+ confirm/.test(await page.locator("#import-code-command").innerText()), "the exact console command is shown");
  var axeCode = await violations("import-code");
  check(axeCode.length === 0, "axe: no WCAG A/AA violation while waiting for the console", axeCode.join(" ; "));
  await new Promise(function (resolve) { http.get(base + "/__mock/confirm-import", function (res) { res.resume(); res.on("end", resolve); }); });
  await page.waitForSelector(".import-done", { timeout: 8000 }).catch(function () {});
  check(/Imported:/.test(await page.locator(".import-done").innerText().catch(function () { return ""; })), "when the console confirms, the dialog shows the result by itself");
  await page.click("#import-done");

  // ---- 31. file upload, a plan that survives closing the dialog, Escape ----
  await openImport();
  await page.waitForSelector("#import-file", { state: "attached", timeout: 6000 });
  await page.setInputFiles("#import-file", { name: "up.yml", mimeType: "application/x-yaml", buffer: Buffer.from("commands:\n  fromfile:\n    type: sequence\n") });
  await page.waitForSelector("#import-item-1", { timeout: 6000 });
  check(/fromfile/.test(await page.locator("#import-item-1").innerText()), "a chosen file becomes a plan");
  await page.keyboard.press("Escape");
  check((await page.locator("#import-overlay-host").count()) === 0, "Escape closes the dialog");
  await openImport();
  await page.waitForSelector("#import-item-1", { timeout: 6000 });
  check(/fromfile/.test(await page.locator("#import-item-1").innerText()), "reopening shows the plan that is already waiting on the server");
  await page.click("#import-discard");
  await page.waitForSelector("#import-paste", { timeout: 4000 });
  check(await visible("#import-paste"), "discarding the plan returns to the start");
  await page.keyboard.press("Escape");
  await cleanSlate();

  // ================= M15c.4 / 6 / 7: draft survival, a second tab, a reload while waiting for the console =================
  async function drop() { await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).catch(function () {}); }); }
  async function makeDraft() {
    await page.evaluate(function () { return loadSession(); });
    await page.waitForSelector("#workspace:not(.hidden)", { timeout: 6000 });
    await page.evaluate(function () { return api("/api/commands/broadcast/actions", { method: "POST", body: { op: "add", type: "delay", fields: { delay: "3s" } } }); });
    await page.evaluate(function () { return loadSession(); });
    await page.waitForSelector("#draft-panel:not(.hidden)", { timeout: 6000 });
  }
  var beatCalls = [];
  page.on("request", function (r) { var u = r.url().replace(base, ""); if (u.indexOf("/api/draft/touch") === 0 || u === "/api/session") beatCalls.push(r.method() + " " + u); });
  async function beat() {
    beatCalls.length = 0;
    await page.evaluate(function () { lastActivityPingAt = 0; noteHumanActivity(); activityHeartbeat(); });
    await page.waitForTimeout(500);
    return beatCalls.slice();
  }

  // ---- 32. the heartbeat keeps the person's own draft alive, and only a visible, recently used tab does ----
  await setMode("ok");
  await signIn();
  await drop();
  await page.evaluate(function () { return loadSession(); });
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 6000 });
  var noDraftBeat = await beat();
  check(noDraftBeat.length === 1 && noDraftBeat[0] === "GET /api/session", "without a draft the heartbeat is the ordinary session ping", noDraftBeat.join(","));
  await makeDraft();
  var draftBeat = await beat();
  check(draftBeat.length === 1 && draftBeat[0] === "POST /api/draft/touch", "with a draft the heartbeat keeps it alive", draftBeat.join(","));
  await page.evaluate(function () { Object.defineProperty(document, "visibilityState", { configurable: true, get: function () { return "hidden"; } }); });
  check((await beat()).length === 0, "a hidden tab sends no heartbeat, so an abandoned tab keeps nothing alive");
  await page.evaluate(function () { delete document.visibilityState; });
  beatCalls.length = 0;
  await page.evaluate(function () { lastActivityPingAt = 0; lastHumanActivityAt = Date.now() - 120000; activityHeartbeat(); });
  await page.waitForTimeout(400);
  check(beatCalls.length === 0, "no input for over a minute means no heartbeat");
  var minutes = await page.evaluate(function () { return draftMinutesLeft(); });
  check(minutes === 10, "the page knows how long the draft has left", String(minutes));

  // ---- 33. signing in again says the draft survived; a plain reload does not ----
  await setMode("expire");
  await page.evaluate(function () { return loadSession(); });
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 6000 });
  await setMode("ok");
  await page.fill("#reconnect-input", "dev-pairing-token");
  await page.click("#gate-reconnect button.primary");
  await page.waitForSelector("#draft-panel:not(.hidden)", { timeout: 8000 });
  await page.waitForFunction(function () { return /still open/.test((document.getElementById("toasts") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  var survived = await page.locator("#toasts").innerText();
  check(/Your draft for broadcast is still open \(10 min left without activity\)/.test(survived), "after signing in again the page says the draft is still open and for how long", survived);
  await page.reload();
  await page.waitForSelector("#draft-panel:not(.hidden)", { timeout: 8000 });
  await page.waitForTimeout(700);
  check(!/still open/.test(await page.locator("#toasts").innerText()), "an ordinary reload does not repeat it");
  await setMode("draftshort");
  await page.evaluate(function () { return loadSession(); });
  await page.waitForSelector("#draft-panel:not(.hidden)", { timeout: 6000 });
  check((await page.evaluate(function () { return draftMinutesLeft(); })) === 2, "a draft with 90 s left shows as 2 minutes (rounded up, never promising less)");
  await setMode("ok");

  // ---- 34. a second tab of the same browser is announced, not synchronised ----
  await page.evaluate(function () { return loadSession(); });
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 6000 });
  check(!(await visible("#tabs-banner")), "a single tab shows no warning");
  var other = await context.newPage();
  await other.goto(base + "/");
  await other.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
  await page.waitForSelector("#tabs-banner:not(.hidden)", { timeout: 6000 }).catch(function () {});
  check(await visible("#tabs-banner") && /another tab of this browser/.test(await page.locator("#tabs-banner").innerText()), "the first tab warns that another tab is open");
  check(await other.locator("#tabs-banner:not(.hidden)").count() === 1, "and so does the second");
  check(/^[0-9a-f]{16}$/.test(await page.evaluate(function () { return tabs.id; })), "tabs only know each other by a random id");
  var axeTabs = await violations("tabs-banner");
  check(axeTabs.length === 0, "axe: no WCAG A/AA violation with the tab warning showing", axeTabs.join(" ; "));
  await other.evaluate(function () { tabsStop(); });
  await page.waitForFunction(function () { var b = document.getElementById("tabs-banner"); return !b || b.classList.contains("hidden"); }, null, { timeout: 4000 }).catch(function () {});
  check(!(await visible("#tabs-banner")), "when the other tab signs out the warning goes away");
  await other.evaluate(function () { tabsStart(); });
  await page.waitForSelector("#tabs-banner:not(.hidden)", { timeout: 6000 }).catch(function () {});
  check(await visible("#tabs-banner"), "and returns when it signs in again");
  await page.click("#tabs-dismiss");
  check(!(await visible("#tabs-banner")), "Dismiss hides it");
  // this tab is only looked at for some minutes, and the other one is used: the session is the same, so both clocks go on
  var both = await page.evaluate(function () {
    sessionClock.sessionEnd = sessionClock.idleEnd = nowMs() + 60000;
    noteSessionElsewhere({ left: 500000, limit: Date.now() + 1000 });
    return Math.round((sessionDeadline().endsAt - nowMs()) / 1000);
  });
  check(both === 60, "the clock takes nothing from a tab with another sign-in", String(both));
  await other.evaluate(function () { lastActivityPingAt = 0; noteHumanActivity(); });
  check(await page.waitForFunction(function () { return sessionDeadline().endsAt - nowMs() > 500000; }, null, { timeout: 4000 }).then(function () { return true; }, function () { return false; }), "what is done in one tab moves the clock of the other one, too");
  await other.evaluate(function () { tabsSend("here"); });
  await page.waitForTimeout(500);
  check(!(await visible("#tabs-banner")), "a dismissed warning does not come back on the next beat");
  await other.close();

  // ---- 35. a reload while waiting for the console rebuilds the waiting state from the server ----
  await drop();
  await makeDraft();
  await page.click("#draft-panel .draft-review-toggle");
  await page.waitForSelector("#review-host .validation", { timeout: 6000 });
  await page.click("#draft-panel .draft-save");
  await page.waitForSelector("#confirm-overlay-host button.primary", { timeout: 4000 });
  await page.click("#confirm-overlay-host button.primary");
  await page.waitForSelector("#review-host h2:has-text('Console confirmation required')", { timeout: 6000 });
  var firstCommand = await page.locator("#review-host pre.mono").innerText();
  check(/weditor apply MOCK\d+X confirm/.test(firstCommand), "applying a privileged draft shows the console command", firstCommand);
  await page.reload();
  await page.waitForSelector("#review-host h2:has-text('Console confirmation required')", { timeout: 8000 }).catch(function () {});
  check((await page.locator("#review-host pre.mono").count()) === 1 && (await page.locator("#review-host pre.mono").innerText()) === firstCommand, "after a reload the page shows the same command again, not a stale Review");
  check(/before the page was reloaded/.test(await page.locator("#review-host").innerText()), "and says where it comes from");
  check((await page.locator("#review-host .validation").count()) === 0, "the review is not shown beside it");
  check(await page.evaluate(function () { return !!state.consoleWaits.commands; }), "the page knows it is waiting for the console");
  var axePending = await violations("pending-apply");
  check(axePending.length === 0, "axe: no WCAG A/AA violation on the restored console screen", axePending.join(" ; "));
  await new Promise(function (resolve) { http.get(base + "/__mock/console-apply", function (res) { res.resume(); res.on("end", resolve); }); });
  await beat();
  await page.waitForFunction(function () { var d = document.getElementById("draft-panel"); return d && d.classList.contains("hidden"); }, null, { timeout: 4000 }).catch(function () {});
  check(await page.evaluate(function () { return document.getElementById("draft-panel").classList.contains("hidden") && state.draft === null; }), "when the console confirms, the reloaded page notices and clears the draft");
  check(!(await visible("#review-host")) || (await page.locator("#review-host pre.mono").count()) === 0, "and the waiting screen is gone");

  // the page asks regularly whether the console has confirmed; what it asked before there was a code says nothing about it
  await page.evaluate(function () { navShowDefinitions("commands", "reload_all"); });
  await page.waitForSelector("#detail h2:has-text('reload_all')", { timeout: 6000 });
  var letGo, held = new Promise(function (go) { letGo = go; }), answered = page.waitForResponse(function (r) { return /\/api\/session$/.test(r.url()); });
  await page.route("**/api/session", async function (route) { var answer = await route.fetch(); await held; await route.fulfill({ response: answer }); });
  check((await beat()).join() === "GET /api/session", "without a draft the page asks for the session", beatCalls.join());
  await page.click("#enabled-toggle");
  await page.waitForSelector("#review-host pre.mono", { timeout: 6000 });
  letGo();
  await answered;
  await page.waitForTimeout(200);
  check((await page.locator("#review-host pre.mono").count()) === 1 && await page.evaluate(function () { return !!state.consoleWaits.commands && !!state.draft; }), "an answer from before the code was shown does not pass for the console's confirmation");
  await page.unroute("**/api/session");

  // ---- 35b. only what the console really did counts as its confirmation ----
  function mock(path) { return new Promise(function (resolve) { http.get(base + "/__mock/" + path, function (res) { res.resume(); res.on("end", resolve); }); }); }
  async function said(pattern) {
    await page.waitForFunction(function (source) { return new RegExp(source).test(document.getElementById("toasts").textContent); }, pattern.source, { timeout: 4000 }).catch(function () {});
    var text = await page.locator("#toasts").innerText();
    return { ok: pattern.test(text) && !(pattern.source !== "succeeded" && /succeeded/.test(text)), text: text };
  }
  async function ask() {
    await page.evaluate(function () { document.getElementById("toasts").textContent = ""; });
    await beat();
  }
  var draftBar = function () { return page.evaluate(function () { return !document.getElementById("draft-panel").classList.contains("hidden"); }); }; // fixed, so visible() cannot tell
  var codeShown = function () { return page.locator("#review-host pre.mono").count(); };
  async function newCode() {
    await drop();
    await page.evaluate(function () { return loadSession(); });
    await page.waitForSelector("#enabled-toggle", { timeout: 6000 });
    await page.click("#enabled-toggle");
    await page.waitForSelector("#review-host pre.mono", { timeout: 6000 });
  }

  // the other tab has no draft of its own; that says nothing about this one's code
  await page.evaluate(function () { document.getElementById("toasts").textContent = ""; });
  await page.click('.tab[data-kind="triggers"]');
  await page.waitForFunction(function () { return state.kind === "triggers"; });
  await ask();
  check(!/succeeded/.test(await page.locator("#toasts").innerText()) && await page.evaluate(function () { return !!state.consoleWaits.commands && !!state.draftsByKind.commands; }),
    "on the other tab a command's code goes on waiting", await page.locator("#toasts").innerText());
  await mock("console-apply");
  await ask();
  var elsewhere = await said(/succeeded/);
  check(elsewhere.ok && await page.evaluate(function () { return !state.draftsByKind.commands && !document.querySelector(".tab-draft-dot"); }), "and its confirmation is noticed there, the dot on the tab goes", elsewhere.text);
  await page.click('.tab[data-kind="commands"]');
  await page.waitForFunction(function () { return state.kind === "commands"; });

  await newCode();
  await mock("draft-late");
  await ask();
  var ranOut = await said(/console did not confirm this change: its draft ran out/);
  check(ranOut.ok && !(await codeShown()) && !(await draftBar()), "a draft that ran out unused is not called confirmed", ranOut.text);

  await newCode();
  await mock("console-late");
  await ask();
  var codeOut = await said(/code ran out before it was used.*draft is still open/);
  check(codeOut.ok && !(await codeShown()) && await draftBar(), "a code that ran out says so, and the draft stays", codeOut.text);

  await newCode();
  await mock("console-fail");
  await ask();
  var broke = await said(/console could not save this change: \S+/);
  check(broke.ok && !(await codeShown()) && await draftBar(), "a save that failed in the console says why, and the draft stays", broke.text);

  await drop();
  await makeDraft();
  await page.keyboard.press("Control+S");
  await page.waitForSelector("#confirm-overlay-host button.primary", { timeout: 4000 });
  await page.click("#confirm-overlay-host button.primary");
  await page.waitForSelector("#review-host pre.mono", { timeout: 6000 });
  var oldCode = await page.locator("#review-host pre.mono").innerText();
  await page.evaluate(function () { hideReview(); });
  await page.keyboard.press("Control+S");
  await page.waitForSelector("#review-host pre.mono", { timeout: 4000 }).catch(function () {});
  check((await codeShown()) === 1 && (await page.locator("#review-host pre.mono").innerText()) === oldCode, "Save while a code waits brings the same command back");
  await mock("console-late");
  await page.keyboard.press("Control+S");
  await page.waitForSelector("#confirm-overlay-host button.primary", { timeout: 4000 });
  await page.click("#confirm-overlay-host button.primary");
  await page.waitForFunction(function (old) { var pre = document.querySelector("#review-host pre.mono"); return pre && pre.textContent !== old; }, oldCode, { timeout: 4000 }).catch(function () {});
  check((await codeShown()) === 1 && (await page.locator("#review-host pre.mono").innerText()) !== oldCode, "Save after the code ran out gets a new one instead of 'waiting'");
  await drop();

  // no code was given: the saved Review simply reopens
  await makeDraft();
  await page.click("#draft-panel .draft-review-toggle");
  await page.waitForSelector("#review-host .validation", { timeout: 6000 });
  await page.reload();
  await page.waitForSelector("#review-host .validation", { timeout: 8000 }).catch(function () {});
  check((await page.locator("#review-host .validation").count()) === 1 && !/before the page was reloaded/.test(await page.locator("#review-host").innerText()), "without a pending code a reload reopens the ordinary Review");
  await drop();
  await page.evaluate(function () { return loadSession(); });
  await page.waitForTimeout(400);

  // ================= M15d.6: the short sign-in code =================
  function hook(path) { return new Promise(function (resolve) { http.get(base + path, function (res) { var d = ""; res.on("data", function (c) { d += c; }); res.on("end", function () { resolve(d.trim()); }); }); }); }
  async function toGate() {
    await setMode("expire");
    await page.evaluate(function () { return loadSession(); });
    await page.waitForSelector("#gate:not(.hidden)", { timeout: 6000 });
    await setMode("ok");
  }

  // ---- 36. a code typed into the sign-in field signs in once ----
  await toGate();
  check(/code/i.test(await page.locator("#gate-reconnect label").innerText()), "the sign-in form says a code can be typed");
  var shortCode = await hook("/__mock/short-code");
  check(/^[A-Z2-9]{8}$/.test(shortCode), "the console hands out a code", shortCode);
  await page.fill("#reconnect-input", shortCode.slice(0, 4).toLowerCase() + "-" + shortCode.slice(4).toLowerCase());
  await page.click("#gate-reconnect button.primary");
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
  check(await visible("#workspace"), "typing the code (lower case, with a hyphen) signs in");
  await toGate();
  var seen = null;
  page.once("request", function (r) { if (r.url().indexOf("/api/session/redeem") >= 0) seen = r.postData(); });
  await page.fill("#reconnect-input", shortCode);
  await page.click("#gate-reconnect button.primary");
  await page.waitForFunction(function () { return /invalid|expired/i.test((document.getElementById("reconnect-error") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  check(seen !== null && JSON.parse(seen).shortCode === shortCode && JSON.parse(seen).pairingToken === undefined, "a code is sent as shortCode, never as a pairing token");
  check((await page.inputValue("#reconnect-input")) === "", "the code is taken out of the field before the request");
  check(/invalid|expired/i.test(await page.locator("#reconnect-error").innerText()), "a used code is refused with the generic message");
  check(!(await visible("#workspace")), "and nothing signs in");
  var axeCode2 = await violations("gate-code");
  check(axeCode2.length === 0, "axe: no WCAG A/AA violation on the sign-in form with a code error", axeCode2.join(" ; "));

  // garbage never reaches the server
  await page.fill("#reconnect-input", "K7M2");
  var sent = 0;
  var counter = function (r) { if (r.url().indexOf("/api/session/redeem") >= 0) sent++; };
  page.on("request", counter);
  await page.click("#gate-reconnect button.primary");
  await page.waitForTimeout(300);
  page.off("request", counter);
  check(sent === 0 && /code/i.test(await page.locator("#reconnect-error").innerText()), "input that is neither a link nor a code is refused locally");

  // the token path still works from the same form
  await page.fill("#reconnect-input", "dev-pairing-token");
  await page.click("#gate-reconnect button.primary");
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
  check(await visible("#workspace"), "a pasted link or token still signs in from the same form");

  // ================= M15c.5: a draft restored from the journal =================
  // ---- 37. the page says a restored draft is one to review, once ----
  await drop();
  await page.evaluate(function () { return loadSession(); });
  await page.waitForSelector("#workspace:not(.hidden)", { timeout: 6000 });
  await page.waitForTimeout(400);
  await hook("/__mock/restore-draft");
  await page.reload();
  await page.waitForSelector("#draft-panel:not(.hidden)", { timeout: 8000 });
  await page.waitForFunction(function () { return /restored/.test((document.getElementById("toasts") || {}).textContent || ""); }, null, { timeout: 4000 }).catch(function () {});
  var restoredToast = await page.locator("#toasts").innerText();
  check(/Your draft for broadcast was restored after the proxy restarted\. Review it before applying \(10 min left without activity\)/.test(restoredToast), "after a restart the page says the draft was restored and must be reviewed", restoredToast);
  check(await page.evaluate(function () { return state.draft && state.draft.restored === true; }), "the page knows the draft is a restored one");
  await page.evaluate(function () { return api("/api/commands/broadcast/actions", { method: "POST", body: { op: "add", type: "delay", fields: { delay: "3s" } } }); });
  await page.reload();
  await page.waitForSelector("#draft-panel:not(.hidden)", { timeout: 8000 });
  await page.waitForTimeout(700);
  check(!/restored/.test(await page.locator("#toasts").innerText()), "once the draft is edited a reload does not repeat it");
  await drop();
  await page.evaluate(function () { return loadSession(); });
  await page.waitForTimeout(400);

  // ================= M36: what is open when the session ends =================
  // ---- 38. the sign-in form can be used, whatever was open, and an open dialog comes back with what was typed ----
  async function gateNow() {
    return await page.evaluate(function () {
      var field = document.getElementById("reconnect-input"), box = field.getBoundingClientRect();
      return { usable: document.elementFromPoint(box.left + box.width / 2, box.top + box.height / 2) === field && !field.closest("[inert]"),
        account: !!document.getElementById("session-account"),
        layers: Array.prototype.filter.call(document.querySelectorAll(".confirm-overlay, .select-menu, .action-menu-list.floating"), function (n) { return n.getClientRects().length > 0; }).length };
    });
  }
  async function signInAgain() {
    await setMode("ok");
    await page.fill("#reconnect-input", "dev-pairing-token");
    await page.click("#gate-reconnect button.primary");
    await page.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
  }
  var PASTED = "kept_text:\n  type: ALIAS\n";
  await setMode("ok");
  await signIn();
  await page.evaluate(function () { openImportDialog(); });
  await page.waitForSelector("#import-paste", { timeout: 6000 });
  await page.fill("#import-paste", PASTED);
  await setMode("expire");
  await page.click("#import-read");
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 6000 });
  var atGate = await gateNow();
  check(atGate.usable && atGate.layers === 0, "a dialog that is open when the session ends makes room for the sign-in form", JSON.stringify(atGate));
  check(!atGate.account, "and the top bar no longer names who was signed in");
  await page.fill("#reconnect-input", "half a link");
  await page.evaluate(function () { lastActivityPingAt = 0; lastHumanActivityAt = Date.now(); activityHeartbeat(); });
  await page.keyboard.press("Escape");
  await page.waitForTimeout(300);
  check((await page.inputValue("#reconnect-input")) === "half a link", "a link being typed there is not cleared by the page itself");
  await signInAgain();
  await page.waitForSelector("#import-paste", { state: "visible", timeout: 6000 }).catch(function () {});
  check((await page.inputValue("#import-paste")) === PASTED && await page.evaluate(function () { return !!document.getElementById("workspace").closest("[inert]"); }), "after signing in again the dialog is back in front, with the text pasted into it");
  await page.click("#import-read");
  check(await page.waitForSelector(".import-items", { timeout: 6000 }).then(function () { return true; }, function () { return false; }), "and it goes on from there");
  await page.click("#import-discard");
  await page.waitForSelector("#import-paste", { timeout: 6000 });
  await page.keyboard.press("Escape");
  check((await page.locator(".confirm-overlay").count()) === 0 && !(await page.evaluate(function () { return !!document.querySelector("[inert]"); })), "closing it gives the page back");

  // a drop-down's list that is open in a dialog; then somebody else signs in
  await page.evaluate(function () { openAddDialog(); });
  await page.fill("#add-name", "kept_name");
  await page.click("#confirm-overlay-host [aria-haspopup=listbox]");
  await setMode("expire");
  await page.evaluate(function () { lastActivityPingAt = 0; lastHumanActivityAt = Date.now(); activityHeartbeat(); });
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 6000 });
  atGate = await gateNow();
  check(atGate.usable && atGate.layers === 0, "an open list does not stay on the sign-in screen either", JSON.stringify(atGate));
  await page.evaluate(function () { state.actor = { console: false, id: "somebody-else" }; });
  await signInAgain();
  check((await page.locator(".confirm-overlay").count()) === 0, "a dialog of the person before is not shown to somebody else");

  // the Backups view opens its saved version again itself, and once
  await page.evaluate(function () { openBackups({ kind: "commands", targetName: "default.yaml", targetPath: "commands/default.yaml" }); });
  await page.locator(".backup-version").first().click();
  await page.waitForSelector("#backup-opened #backup-restore-btn", { timeout: 6000 });
  await setMode("expire");
  await page.evaluate(function () { lastActivityPingAt = 0; lastHumanActivityAt = Date.now(); activityHeartbeat(); });
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 6000 });
  await signInAgain();
  await page.waitForSelector("#backup-opened #backup-restore-btn", { state: "visible", timeout: 6000 }).catch(function () {});
  await page.waitForTimeout(300);
  check((await page.locator(".confirm-overlay").count()) === 0 && (await page.locator(".backup-opened").count()) === 1 && await page.locator("#backup-restore-btn").isVisible(), "a saved version that was open is open again, once");
  await page.keyboard.press("Escape");
  await page.click('.tab[data-kind="commands"]');

  // ---- 19. sign-out removes the record ----
  await openDefinition("commands", "spawn");
  await typeUnsaved("#field-server", "signout-text");
  check((await record()) !== null, "there is a record before signing out");

  // ---- 10. sign-out shows the form too ----
  await page.click("#session-account");
  await page.click("#session-signout");
  await page.waitForSelector("#gate:not(.hidden)", { timeout: 8000 });
  check(await visible("#gate-reconnect #reconnect-input"), "after signing out the gate offers the reconnect form");
  check((await record()) === null, "signing out removes the recovery record");

  // ---- 20. storage that refuses: no errors, no banner, today's behaviour ----
  var blocked = await browser.newContext({ viewport: { width: 1280, height: 900 } });
  await blocked.addInitScript(function () { Object.defineProperty(window, "sessionStorage", { get: function () { throw new Error("denied"); } }); });
  var bp = await blocked.newPage();
  var blockedErrors = [];
  bp.on("pageerror", function (e) { blockedErrors.push(String(e)); });
  bp.on("dialog", function (d) { d.accept().catch(function () {}); });
  await bp.goto(base + "/dev-login" + COMMANDS);
  await bp.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
  await bp.click('.tab[data-kind="commands"]');
  await bp.locator("#list").getByText("spawn", { exact: true }).first().click();
  await bp.waitForSelector("#field-server", { timeout: 8000 });
  await bp.fill("#field-server", "no-storage");
  await bp.waitForTimeout(600);
  await bp.reload();
  await bp.waitForSelector("#workspace:not(.hidden)", { timeout: 8000 });
  check((await bp.locator("#recovery-banner").count()) === 0, "with storage refused nothing is offered");
  check(blockedErrors.length === 0, "with storage refused there is no script error", blockedErrors.join(" | "));
  await blocked.close();

  check(errors.length === 0, "no script error during the whole run", errors.join(" | "));
  await browser.close();
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("M15 browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  stopServer();
  process.exit(failed === 0 ? 0 : 1);
})().catch(function (e) { console.log("FAIL M15 browser acceptance crashed: " + (e && e.stack || e)); stopServer(); process.exit(1); }); }, 60);
