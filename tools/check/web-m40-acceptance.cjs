"use strict";

// M40 browser acceptance (optional tool, like web-m38-acceptance.cjs): drives the real Weditor page in a real Chromium
// against the dev mock server. Covers M40f: a busy network, 1,240 players on 40 servers, and the lists that are too long to
// look through; and a page that is drawn again after a save while someone has already gone on. At a laptop's 150% scale, on
// a wide screen, on a phone and on a very small one with a wide font, in both languages and themes.
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_M40_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP M40 browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true },
  desk: { width: 1440, height: 900, locale: "en", theme: "dark" },
  phone: { width: 390, height: 844, locale: "vi", theme: "dark", touch: true },
  small: { width: 320, height: 640, locale: "en", theme: "light", touch: true, font: "Verdana" }
};
var wanted = (process.env.VC_M40_RUNS || Object.keys(RUNS).join(",")).split(",");
var results = [];
// A plain address opens the Overview (web-overview-acceptance.cjs); this one opens the commands.
var COMMANDS = "#vc-workspace=" + encodeURIComponent('{"kind":"commands"}');

function check(ok, name, extra) {
  results.push(!!ok);
  console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : ""));
}

function startServer(port, env) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, env) });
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
  var server = await startServer(port, { VC_MOCK_BUSY: "1" });
  // a real scaled display, not only a larger device pixel ratio
  var browser = await playwright.chromium.launch({ args: how.scaled ? ["--force-device-scale-factor=1.5", "--window-size=" + (how.width + 16) + "," + (how.height + 140)] : [] });
  var context = await browser.newContext(Object.assign({ reducedMotion: "reduce" }, how.scaled ? { viewport: null } : { viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch }));
  await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); localStorage.setItem("vc-weditor-all-parts", "1"); }, [how.locale, how.theme]);
  var page = await context.newPage(), errors = [], step = 0;
  page.setDefaultTimeout(8000);
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : typeof extra === "string" ? extra : JSON.stringify(extra).slice(0, 700)); }
  async function picture(name) { if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + String(++step).padStart(2, "0") + "-" + name.replace(/[^a-z0-9]+/gi, "-") + ".png") }); }
  function limits() { return page.evaluate(function () { var fold = document.getElementById("trigger-field-cooldown").closest("details"); bringOutPartOf(fold); fold.open = true; }); }
  async function press(selector) { if (how.touch) await page.tap(selector); else await page.click(selector); }

  // The open list: what it says and holds, and where it is.
  function list() {
    return page.evaluate(function () {
      var panel = document.querySelector(".select-menu.is-search");
      if (!panel) return null;
      var box = panel.getBoundingClientRect(), field = panel.querySelector("input"), rows = panel.querySelector(".select-options"), rest = panel.querySelector(".select-rest");
      var control = document.querySelector('[aria-expanded="true"][aria-haspopup="dialog"]'), at = control && control.getBoundingClientRect();
      var active = panel.querySelector(".is-active"), options = Array.from(panel.querySelectorAll(".select-option"));
      return {
        box: [box.left, box.top, box.width, box.height].map(function (n) { return Math.round(n * 100) / 100; }),
        rows: options.map(function (row) { return row.textContent; }), rest: rest.textContent, typed: field.value,
        active: active && active.textContent, chosen: options.filter(function (row) { return row.getAttribute("aria-selected") === "true"; }).map(function (row) { return row.textContent; }),
        tells: [field, rows].every(function (node) { return node.getAttribute("aria-activedescendant") === (active ? active.id : null); }),
        marks: panel.querySelectorAll(".is-active").length,
        seen: !active || active.offsetTop >= rows.scrollTop - 1 && active.offsetTop + active.offsetHeight <= rows.scrollTop + rows.clientHeight + 1,
        focus: document.activeElement === field ? "field" : document.activeElement === rows ? "rows" : document.activeElement.id || document.activeElement.tagName,
        inside: box.left >= 0 && box.top >= 0 && box.right <= innerWidth + .5 && box.bottom <= innerHeight + .5,
        covers: !!at && !(box.bottom <= at.top || box.top >= at.bottom), beside: !!at && Math.min(Math.abs(box.top - at.bottom), Math.abs(at.top - box.bottom)) < 6,
        cut: options.filter(function (row) { return row.scrollWidth > row.clientWidth + 1; }).length, sideways: document.documentElement.scrollWidth > innerWidth + 1, page: [scrollY, (document.getElementById("detail") || {}).scrollTop]
      };
    });
  }
  async function axeFaults() {
    if (!axeSource) return [];
    await page.evaluate(function (source) { if (!window.axe) (0, eval)(source); }, axeSource);
    return page.evaluate(async function () {
      var found = await axe.run(document, { runOnly: ["wcag2a", "wcag2aa", "wcag21aa"] });
      return found.violations.map(function (v) { return v.id + ": " + v.nodes.slice(0, 2).map(function (n) { return n.target.join(" ") + " " + ((n.any[0] || n.all[0] || n.none[0] || {}).message || ""); }).join("; "); });
    });
  }
  async function gone() { await page.waitForSelector(".select-menu.is-search", { state: "detached", timeout: 3000 }); }
  // the search for a condition: what it offers, null when none is open
  function found(host) {
    return page.evaluate(function (host) {
      var node = document.querySelector((host || "#trigger-field-conditions") + " .pick"), rows = node ? Array.from(node.querySelectorAll(".pick-item")) : [];
      return node && { ids: rows.map(function (row) { return row.dataset.id; }), names: rows.map(function (row) { return row.querySelector(".pick-name").textContent; }), on: rows.filter(function (row) { return row.classList.contains("is-on"); }).length, typed: node.querySelector("input").value, focus: document.activeElement === node.querySelector("input") };
    }, host);
  }
  async function shut(host) { await page.waitForSelector((host || "#trigger-field-conditions") + " .pick", { state: "detached", timeout: 3000 }); }
  function value(selector) { return page.evaluate(function (s) { return document.querySelector(s).value; }, selector); }
  function focused() { return page.evaluate(function () { return document.activeElement.id || document.activeElement.className || document.activeElement.tagName; }); }
  // the trigger with these conditions, everything open, and a count of how often it is drawn again
  async function start(tree) {
    await page.evaluate(function (tree) {
      if (!window.redraws) {
        window.redraws = [];
        new MutationObserver(function (changes) {
          changes.forEach(function (change) { change.addedNodes.forEach(function (node) { if (node.classList && node.classList.contains("detail-head")) window.redraws.push(Date.now()); }); });
        }).observe(document.getElementById("detail"), { childList: true });
      }
      closeAct();
      return api("/api/triggers/on-interval/trigger", { method: "POST", body: { op: "field", field: "conditions", value: tree } }).then(function () { refreshDetail(); });
    }, tree);
    await page.waitForFunction(function (many) { return document.querySelectorAll("#trigger-field-conditions .trigger-condition-type").length === many && document.querySelector("#action-block-1"); }, tree.length);
    await page.evaluate(function () { document.querySelectorAll("#trigger-settings details").forEach(function (fold) { fold.open = true; }); });
    await quiet();
    await page.evaluate(function () { window.redraws.length = 0; });
  }
  function drawn() { return page.evaluate(function () { return window.redraws.length; }); }
  // nothing is waiting to be saved or drawn any more
  async function quiet() {
    await page.waitForFunction(function () {
      var busy = Object.keys(pendingDraftWrites).length || writesUnderway || Object.keys(waitingRedraws).length;
      if (busy || window.lastSeq !== state.detailSeq) { window.lastSeq = state.detailSeq; window.calmSince = Date.now(); }
      return !busy && Date.now() - window.calmSince > 250;
    }, null, { timeout: 8000, polling: 40 });
  }
  function conditions() {
    return page.evaluate(function () {
      var root = document.getElementById("trigger-field-conditions");
      return { tree: root._conditionValue, waits: !root.querySelector(".trigger-condition-waiting").classList.contains("hidden"),
        kinds: Array.from(root.querySelectorAll("select.trigger-condition-type")).map(function (select) { return select.options[select.selectedIndex].textContent; }) };
    });
  }
  function saved(field) { return page.evaluate(function (f) { return api("/api/triggers/on-interval").then(function (d) { return triggerFieldValue(d.trigger, f); }); }, field); }

  try {
    await page.goto(base + "/dev-login" + COMMANDS);
    await page.waitForSelector("#workspace:not(.hidden)", { timeout: 10000 });
    // the page allows no inline style, so the rule goes into its own stylesheet
    if (how.font) await page.evaluate(function (font) { document.styleSheets[0].insertRule("* { font-family: " + font + " !important; }", 0); }, how.font);
    await page.evaluate(function () { navShowDefinitions("triggers", "on-interval"); });
    await page.waitForSelector("#trigger-field-conditions", { state: "attached", timeout: 8000 });
    await page.evaluate(function () { for (var fold = document.getElementById("trigger-field-conditions").closest("details"); fold; fold = fold.parentNode.closest("details")) fold.open = true; });

    // ---- one player of 1,240
    var who = '[id^="condition-test-player-"][id$="-control"]', native = 'select[id^="condition-test-player-"]';
    await page.waitForFunction(function (s) { return document.querySelector(s) && document.querySelector(s).options.length === 1240; }, native, { timeout: 5000 });
    await page.locator(who).scrollIntoViewIfNeeded();
    var before = await page.evaluate(function () { return [scrollY, document.getElementById("detail").scrollTop]; });
    await press(who);
    var open = await list();
    await picture("players");
    say(open && open.rows.length === 50 && open.rest.indexOf(vi ? "1.190" : "1,190") >= 0, "of 1,240 players it draws 50 and says how many more there are", open);
    say(open.inside && !open.covers && open.beside && !open.cut && !open.sideways && JSON.stringify(open.page) === JSON.stringify(before), "the list stands beside its control, inside the window, and the page did not move", open);
    say(open.focus === (how.touch ? "rows" : "field"), how.touch ? "on a touch screen the keyboard does not come up by itself" : "the field has the focus", open.focus);
    say(open.active === open.chosen[0] && open.chosen.length === 1 && open.tells && open.seen, "the chosen player is marked, and a screen reader is told", open);
    var faults = await axeFaults();
    say(!faults.length, "no WCAG violation while it is open", faults);

    if (how.touch) await page.tap(".select-menu.is-search input");
    await page.keyboard.type("sha", { delay: 15 });
    var typed = await list();
    await picture("typed");
    var first = typed.rows.findIndex(function (name) { return !/^sha/i.test(name); });
    say(typed.rows.length > 5 && typed.rows.every(function (name) { return /sha/i.test(name); }) && (first < 0 || typed.rows.slice(first).every(function (name) { return !/^sha/i.test(name); })), "typing keeps the names that hold it, the ones that begin with it first", typed.rows);
    say(JSON.stringify(typed.box) === JSON.stringify(open.box) && JSON.stringify(typed.page) === JSON.stringify(before), "the list keeps its place and its size while someone types", [open.box, typed.box]);
    say(typed.active === typed.rows[0] && typed.marks === 1 && typed.tells, "the first one is marked", typed);
    await page.keyboard.press("ArrowDown");
    await page.keyboard.press("ArrowDown");
    var moved = await list();
    say(moved.active === typed.rows[2] && moved.focus === "field" && moved.tells, "the arrow keys go through the rows while the field keeps the focus", moved);
    for (var i = 0; i < 12; i++) await page.keyboard.press("ArrowDown");
    moved = await list();
    say(moved.active === typed.rows[14 % typed.rows.length] && moved.seen && moved.marks === 1, "and the list scrolls along", moved);
    await page.keyboard.press("PageUp");
    moved = await list();
    say(moved.active === typed.rows[7] && moved.seen, "a page up goes seven back", moved);
    await page.keyboard.press("Enter");
    await gone();
    say(await value(native) === typed.rows[7] && await page.locator(who).innerText() === typed.rows[7] && await focused() === await page.locator(who).getAttribute("id"), "Enter takes the marked one, and the control has the focus again", [await value(native), typed.rows[7], await focused()]);

    // the chosen one is far down: it comes first when the list opens again
    await press(who);
    var again = await list();
    say(again.rows[0] === typed.rows[7] && again.chosen[0] === typed.rows[7] && again.rows.length === 50 && again.typed === "", "opened again, the chosen one stands first", again);
    if (how.touch) await page.tap(".select-menu.is-search input");
    await page.keyboard.type("qqqq");
    var none = await list();
    await picture("nothing");
    say(none.rows.length === 0 && none.rest.indexOf("qqqq") > 0 && JSON.stringify(none.box) === JSON.stringify(again.box), "nothing found is said, in the same place", none);
    await page.keyboard.press("Enter");
    say(!!await list(), "Enter then takes nothing");
    await page.keyboard.press("Escape");
    await gone();
    say(await value(native) === typed.rows[7] && await focused() === await page.locator(who).getAttribute("id"), "Escape closes it and changes nothing", await focused());

    // typing on the closed control
    await page.keyboard.type("TU");
    var direct = await list();
    say(direct && direct.typed === "TU" && direct.rows.length > 0 && /^tu/i.test(direct.rows[0]), "typing on the closed control searches at once", direct);
    await page.keyboard.press("Tab");
    await gone();
    say(await focused() !== "BODY", "Tab closes it and goes on", await focused());

    // the pointer: a row further down, reached with the wheel
    await press(who);
    if (!how.touch) {
      var target = page.locator(".select-options .select-option").nth(4);
      await target.hover();
      var hovered = await list();
      say(hovered.active === hovered.rows[4] && hovered.marks === 1 && hovered.focus === "field", "the pointer moves the same mark as the arrow keys", hovered);
      await page.mouse.wheel(0, 700);
      await page.waitForFunction(function () { return document.querySelector(".select-options").scrollTop > 300; }, null, { timeout: 3000 });
      say(JSON.stringify((await list()).page) === JSON.stringify(before), "the wheel scrolls the list, not the page");
      await page.locator(".select-options").evaluate(function (rows) { rows.scrollTop = 99999; });
      await page.mouse.wheel(0, 700);
      await page.waitForTimeout(150);
      say(JSON.stringify((await list()).page) === JSON.stringify(before) && !!await list(), "also at its end");
    }
    var name = (await list()).rows[30];
    await page.locator(".select-options .select-option").nth(30).scrollIntoViewIfNeeded();
    await press(".select-options .select-option:nth-child(31)");
    await gone();
    say(await value(native) === name, "a click takes the row under the pointer", [await value(native), name]);
    await press(who);
    await page.mouse.click(4, how.height / 2); // the margin: nothing else is there
    await gone();
    say(await page.locator(who).getAttribute("aria-expanded") === "false", "a click beside it closes it");

    // the test itself runs for the player who was chosen
    await page.locator(".condition-test-run").first().click();
    await page.waitForFunction(function (who) { var said = document.querySelector(".trigger-condition-test-result"); return said && said.textContent.indexOf(who) >= 0; }, name, { timeout: 4000 });
    say(true, "the test runs for the player who was chosen");
    var lit = await page.evaluate(function () {
      var root = document.querySelector(".trigger-condition-editor:not(.is-inner)"), passed = !!root.querySelector(".trigger-condition-test-result.test-pass"), kind = passed ? ".is-live" : ".is-dead";
      return { passed: passed, lamp: root.querySelectorAll(".gate-lamp" + kind).length, goesOn: root._circuit.runs === passed };
    });
    say(lit.lamp === 1 && lit.goesOn, "the lamp of the circuit says it too, and the line goes on from there only when it runs", JSON.stringify(lit));

    // the window changes while the list is open
    if (!how.scaled) {
      await press(who);
      await page.setViewportSize({ width: how.width, height: Math.round(how.height * .62) }); // as when a phone's keyboard comes up
      await page.waitForTimeout(120);
      var less = await list();
      await picture("less room");
      say(less && less.inside && less.box[3] >= 190, "with less room the list gets lower and stays inside", less);
      await page.setViewportSize({ width: how.width, height: how.height });
      await page.keyboard.press("Escape");
      await gone();
    }

    // ---- a condition's server: 40 of them are one button
    var choose = "#condition-conditions-0-choose", field = "#condition-conditions-0-value", kind = "#condition-conditions-0-kind-control";
    await page.locator(choose).scrollIntoViewIfNeeded();
    say(await page.locator("#trigger-field-conditions .suggest-chip").count() === 1 && (await page.locator(choose).innerText()).indexOf("40") >= 0, "40 servers are one button beside the value, not 40", await page.locator("#trigger-field-conditions .suggest-chip").allInnerTexts());
    await press(choose);
    open = await list();
    await picture("servers");
    say(open.rows.length === 39 && open.rows.indexOf("lobby") < 0 && open.rows.indexOf("lobby-2") >= 0 && open.rest === "" && open.active === null, "the list has the others, all of them, and none is marked yet", open);
    say(open.inside && !open.covers && !open.cut, "and stands beside the button", open);
    faults = await axeFaults();
    say(!faults.length, "no WCAG violation with the servers open", faults);
    await page.keyboard.type("hardcore");
    await page.keyboard.press("Enter");
    await gone();
    say(await value(field) === "lobby, survival-hardcore-season-12" && await focused() === field.slice(1), "the chosen server is added to the value, which has the focus", [await value(field), await focused()]);
    await page.waitForFunction(function () { return !!state.draft; }, null, { timeout: 6000 });
    await quiet();
    say(await focused() === field.slice(1), "also after it was saved and the page drawn again", await focused());
    await press(choose);
    open = await list();
    say(open.rows.length === 38 && open.rows.indexOf("survival-hardcore-season-12") < 0, "it is not offered twice", open.rows.length);
    await press(choose);
    say(!await list(), "the button closes its list");

    // ---- the kinds of a condition: searched without accents
    await page.locator(kind).scrollIntoViewIfNeeded();
    await press(kind);
    open = await found();
    await picture("conditions");
    say(open && open.focus && open.on === 1 && open.ids.indexOf("server:yes") >= 0, "a condition's kinds are searched too, and the one it is now is marked", open);
    await page.keyboard.type(vi ? "quyen" : "PERMISSION");
    typed = await found();
    say(typed.ids.length > 0 && typed.ids.length < 12 && typed.ids[0] === "permission:yes", "capitals and accents make no difference", typed);
    await page.keyboard.press("Escape");
    say((await found()).typed === "", "Escape empties the search first", await found());
    await page.keyboard.press("Escape");
    await shut();
    say(await focused() === kind.slice(1), "and then closes it, back to where it was opened", await focused());
    await page.keyboard.press("p");
    typed = await found();
    say(typed && typed.typed === "p" && typed.focus, "typing on the closed control searches at once here too", typed);
    await page.keyboard.press("Escape"); await page.keyboard.press("Escape");
    await shut();

    // ---- drawn again after a save, while someone has already gone on
    var second = "#condition-conditions-1-value", mine = [{ server: ["lobby"] }, { permission: "vc.one" }];
    await start(mine);
    await page.fill(field, "lobby-3");
    await press(kind);
    await page.waitForTimeout(700); // the draft is saved meanwhile
    say(!!await found() && await drawn() === 0, "a search opened straight from a changed text stays, and nothing is drawn again under it", await drawn());
    await page.keyboard.type(vi ? "quyen" : "permission");
    typed = await found();
    await page.keyboard.press("Enter");
    await shut();
    await quiet();
    var now = await conditions();
    say(now.kinds[0].toLowerCase() === typed.names[0].toLowerCase() && now.tree[0].permission === "" && now.waits && await drawn() === 1, "what is chosen in it counts, and the page is drawn again once", [now, typed.names[0], await drawn()]);
    say(await focused() === field.slice(1), "the value of what was chosen has the focus", await focused());
    say(JSON.stringify((await saved("conditions"))[0]) === '{"server":["lobby-3"]}', "the draft has the text from before", await saved("conditions"));
    await picture("after a choice");

    await start(mine);
    await page.fill(field, "lobby-3");
    await press(second);
    await page.keyboard.press("End");
    await page.keyboard.type(".two.three.four", { delay: 60 });
    say(await value(second) === "vc.one.two.three.four" && await drawn() === 0, "typing on in the next condition is not cut off", [await value(second), await drawn()]);
    await page.evaluate(function () { document.activeElement.blur(); });
    await quiet();
    say(JSON.stringify(await saved("conditions")) === '[{"server":["lobby-3"]},{"permission":"vc.one.two.three.four"}]', "and all of it is saved", await saved("conditions"));

    await start(mine);
    await press("#action-block-1 .block-open");
    await page.waitForSelector("#action-field-message");
    var message = await value("#action-field-message");
    if (how.touch) await page.waitForTimeout(400); // two taps at one place would be a double tap
    await page.fill(field, "lobby-3");
    await press("#action-field-message");
    await page.keyboard.press("Control+End");
    await page.keyboard.type(" and on it goes", { delay: 60 });
    say(await value("#action-field-message") === message + " and on it goes" && await focused() === "action-field-message" && await drawn() === 1, "nor is an action's text, with the page drawn again in the middle of it", [await value("#action-field-message"), await focused(), await drawn()]);

    await start(mine);
    await press("#condition-conditions-add");
    say(await page.evaluate(function () { return document.activeElement === document.querySelector("#trigger-field-conditions .pick-input"); }), "the search for a new condition has the focus", await focused());
    await page.keyboard.type(vi ? "quyen" : "permission");
    await page.keyboard.press("Enter");
    say(await focused() === "condition-conditions-2-value", "and then its value has it", await focused());
    await limits();
    await page.fill("#trigger-field-cooldown", "30");
    await page.keyboard.press("Enter");
    await quiet();
    now = await conditions();
    say(String(await saved("cooldown")) === "30" && now.tree.length === 3 && now.tree[2].permission === "" && now.waits, "a condition that still lacks its value stays when another setting is saved", now);
    await page.fill("#condition-conditions-2-value", "vc.third");
    await page.keyboard.press("Enter");
    await quiet();
    say(JSON.stringify(await saved("conditions")) === '[{"server":["lobby"]},{"permission":"vc.one"},{"permission":"vc.third"}]' && await focused() === "condition-conditions-2-value", "with its value it is saved", [await saved("conditions"), await focused()]);
    await press("#condition-conditions-0-remove");
    var next = await focused();
    await quiet();
    say(next === "condition-conditions-0-remove" && await focused() === next && (await conditions()).tree.length === 2, "one that is removed hands the focus to the next", [next, await focused()]);

    if (!how.touch) {
      await start(mine);
      await page.fill(field, "lobby-3");
      await page.keyboard.press("Tab");
      next = await focused();
      await quiet();
      say(next !== "BODY" && await focused() === next, "Tab goes on from there, not from the top of the page", [next, await focused()]);
      await page.fill(second, "vc.saved");
      await page.keyboard.press("Control+s");
      await page.waitForFunction(function () { return !state.draft; }, null, { timeout: 6000 });
      await quiet();
      await page.keyboard.type(".more");
      say(await value(second) === "vc.saved.more", "after Ctrl+S the caret is where it was", await value(second));
      await page.evaluate(function () { document.activeElement.blur(); });
      await quiet();
      // the menu of the definition
      await page.fill("#trigger-field-cooldown", "45");
      await page.click("#definition-menu");
      await page.waitForTimeout(500);
      say(await page.locator("#definition-menu").getAttribute("aria-expanded") === "true", "an open menu stays open");
      await page.keyboard.press("Escape");
      await quiet();
      say(await focused() === "definition-menu" && String(await saved("cooldown")) === "45", "and closes with Escape", await focused());
      // away right after a save, and back
      await page.fill("#trigger-field-cooldown", "50");
      await page.waitForTimeout(450); // what is typed is kept meanwhile, for a page that is loaded anew
      await page.keyboard.press("Enter");
      await page.waitForFunction(function () { return window.redraws.length && Date.now() - window.redraws[window.redraws.length - 1] < 1500; });
      await page.locator(".explorer-definition .row", { hasText: "on-join" }).first().click();
      await page.waitForFunction(function () { return state.detail && state.detail.name === "on-join"; });
      await page.locator(".explorer-definition .row", { hasText: "on-interval" }).first().click();
      await page.waitForFunction(function () { return state.detail && state.detail.name === "on-interval"; });
      await page.waitForTimeout(150);
      say(!await page.locator("#recovery-banner").count() && await value("#trigger-field-cooldown") === "50", "what was saved is not offered again as unsaved text");
    }

    // ---- away from what was just typed, at once: it is on its way into the draft, so nothing is asked
    async function away(change, answer) {
      await start(mine);
      await page.route("**/api/triggers/on-interval/**", async function (route) { // a slow line, or a server that refuses
        if (route.request().method() !== "POST") return route.continue();
        if (answer) return route.fulfill({ status: answer, contentType: "application/json", body: '{"message":"not now"}' });
        await new Promise(function (resolve) { setTimeout(resolve, 200); });
        return route.continue().catch(function () { /* the page is closed */ });
      });
      await change();
      if (how.touch) await press("#detail-back"); else await page.locator(".explorer-definition .row", { hasText: "on-join" }).first().click();
      var end = await page.waitForFunction(function (touch) {
        if (document.getElementById("confirm-overlay-host")) return "asked";
        return (touch ? !state.selected : !!state.detail && state.detail.name === "on-join") && "gone";
      }, !!how.touch, { timeout: 6000 }).then(function (answer) { return answer.jsonValue(); });
      await page.unroute("**/api/triggers/on-interval/**");
      return end;
    }
    async function back() {
      await page.evaluate(function () { navShowDefinitions("triggers", "on-interval"); });
      await page.waitForFunction(function () { return state.detail && state.detail.name === "on-interval" && document.querySelector("#action-block-1"); });
    }
    var end = await away(function () { return page.fill(field, "lobby-4"); });
    say(end === "gone" && JSON.stringify((await saved("conditions"))[0]) === '{"server":["lobby-4"]}', "a condition typed just before leaving is saved, and nothing is asked", [end, await saved("conditions")]);
    await back();
    end = await away(async function () { await limits(); await page.fill("#trigger-field-cooldown", "71"); });
    say(end === "gone" && String(await saved("cooldown")) === "71", "so is a setting", [end, await saved("cooldown")]);
    await back();
    end = await away(async function () { await press("#action-block-1 .block-open"); await page.waitForSelector("#action-field-message"); await page.fill("#action-field-message", "typed, not sent"); });
    say(end === "gone" && /typed, not sent/.test(JSON.stringify(await page.evaluate(function () { return api("/api/triggers/on-interval/yaml"); }))), "and an action's text (M44d)", end);
    await back();
    end = await away(async function () { await press("#action-add .act-plus"); await page.waitForSelector(".pick-input"); await page.fill(".pick-input", vi ? "tin nhan chat" : "chat message"); await page.keyboard.press("Enter"); await page.waitForSelector("#action-field-message"); await page.fill("#action-field-message", "typed, not sent"); });
    say(end === "asked", "an action that was not added yet is asked about", end);
    await page.locator("#confirm-overlay-host button.link").click();
    say(await value("#action-field-message") === "typed, not sent", "and is still there for someone who stays", await value("#action-field-message"));
    await page.evaluate(function () { closeAct(); });
    end = await away(async function () { await limits(); await page.fill("#trigger-field-cooldown", "72"); }, 422);
    say(end === "asked", "so is what the server refused", end);
    await page.locator("#confirm-overlay-host button.link").click();
    say(await value("#trigger-field-cooldown") === "72" && await page.evaluate(function () { return state.selected; }) === "on-interval", "and that stays too", await value("#trigger-field-cooldown"));
    await page.evaluate(function () { clearToasts(); });
    await page.fill("#trigger-field-cooldown", "71 "); // the space a phone's keyboard adds
    await page.keyboard.press("Enter");
    await quiet();
    var spaced = await page.evaluate(function () { return { value: document.getElementById("trigger-field-cooldown").value, unsaved: hasUnsavedInput(), said: Array.from(document.querySelectorAll(".toast")).map(function (toast) { return toast.textContent; }) }; });
    say(spaced.value === "71" && !spaced.unsaved && !spaced.said.length, "a space at the end is left out, and nothing says that the value is not in the draft", spaced);
    if (!how.touch) {
      await page.route("**/api/triggers/on-interval/**", async function (route) { await new Promise(function (resolve) { setTimeout(resolve, 300); }); return route.continue().catch(function () { /* the page is closed */ }); });
      await page.fill("#trigger-field-cooldown", "73");
      await page.locator(".explorer-definition .row", { hasText: "on-join" }).first().click();
      await page.locator('#list .row[data-name="welcome"]').click();
      await page.waitForFunction(function () { return state.detail && state.detail.name !== "on-interval"; });
      await page.unroute("**/api/triggers/on-interval/**");
      await page.waitForTimeout(400);
      say(await page.evaluate(function () { return state.detail && state.detail.name; }) === "welcome" && String(await saved("cooldown")) === "73", "of two choices in a row the last one counts", await page.evaluate(function () { return state.selected; }));
    }

    // ---- a command: the picker of its type, straight from a changed text
    await page.evaluate(function () { navShowDefinitions("commands", "spawn"); });
    await page.waitForSelector("#field-permission");
    await page.fill("#field-permission", "vc.fresh");
    await press("#form-type-toggle");
    await page.waitForTimeout(500);
    say(await page.locator("#form-type-picker").isVisible(), "the open picker of a command's type stays open");
    await page.keyboard.press("Escape");
    await quiet();
    say(await value("#field-permission") === "vc.fresh" && !await page.evaluate(function () { return hasUnsavedInput(); }), "and what was typed before it is saved");
    // the answer to a slow save comes when another command is open already
    await page.route("**/api/commands/spawn/field", async function (route) { await new Promise(function (resolve) { setTimeout(resolve, 700); }); return route.continue().catch(function () { /* the page is closed */ }); });
    await page.evaluate(function () { clearField("spawn", "permission"); navShowDefinitions("commands", "reload_all"); });
    await page.waitForFunction(function () { return state.detail && state.detail.name === "reload_all" && document.getElementById("field-command"); });
    await quiet();
    await page.unroute("**/api/commands/spawn/field");
    say(/reload_all/.test(await value("#field-command")), "an answer that comes late is not drawn on another command's page", await value("#field-command"));
    await page.evaluate(function () { navShowDefinitions("commands", "spawn"); });
    await page.waitForFunction(function () { return state.detail && state.detail.name === "spawn" && document.getElementById("field-permission"); });
    await page.fill("#field-permission", "vc.gone");
    await press('.tab[data-kind="triggers"]');
    end = await page.waitForFunction(function () { return document.getElementById("confirm-overlay-host") ? "asked" : state.kind === "triggers" && "gone"; }).then(function (answer) { return answer.jsonValue(); });
    var permission = await page.evaluate(function () { return api("/api/commands/spawn").then(function (d) { return d.form.fields.filter(function (f) { return f.key === "permission"; })[0].value; }); });
    say(end === "gone" && permission === "vc.gone", "a command's field typed just before going to the triggers is saved as well", [end, permission]);

    // ---- in a dialog: the event of a new trigger
    await page.evaluate(function () { navShowDefinitions("triggers", "on-interval"); });
    await page.waitForSelector("#trigger-field-conditions", { state: "attached" });
    await page.evaluate(function () { openAddDialog(); });
    await page.waitForSelector("#add-event-control");
    var event = await page.evaluate(function () { var all = document.getElementById("add-event").options, option = all[all.length - 3]; return [option.value, option.textContent, all.length]; });
    await press("#add-event-control");
    open = await found(".add-dialog");
    await picture("events");
    say(event[2] > 12 && open && open.focus && open.ids.length > 1, "a new trigger's event is searched in the dialog as well", open);
    say(await page.evaluate(function () { var row = document.querySelectorAll(".add-dialog .pick-item")[1], box = row.getBoundingClientRect(); return document.elementFromPoint(box.left + 20, box.top + 8).closest(".pick-item") === row; }), "and what it offers can be reached");
    faults = await axeFaults();
    say(!faults.length, "no WCAG violation with the events open", faults);
    await page.keyboard.press("Escape");
    await shut(".add-dialog");
    say(await page.locator("#add-event").count() === 1 && await focused() === "add-event-control", "Escape closes the search and not the dialog", await focused());
    await press("#add-event-control");
    await page.keyboard.type(event[0]);
    await page.keyboard.press("Enter");
    await shut(".add-dialog");
    say(await value("#add-event") === event[0], "and the event that was looked for is taken", [await value("#add-event"), event]);
    await page.keyboard.press("Escape");
    await page.waitForSelector("#add-event", { state: "detached", timeout: 3000 });
  } catch (e) {
    await picture("stopped").catch(function () {});
    say(false, "the run reached its end", String(e && e.message).split("\n").slice(0, 3).join(" "));
  }
  say(!errors.length, "no script errors", errors.slice(0, 3));
  await browser.close();
  server.kill();
}

(async function () {
  try { await (await playwright.chromium.launch()).close(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var port = 20900 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nM40 browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error("HARNESS ERROR", e); process.exit(2); });
