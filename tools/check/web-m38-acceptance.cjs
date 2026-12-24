"use strict";

// M38 browser acceptance (optional tool, like web-m16-acceptance.cjs): drives the preset screens of the real Weditor page
// in a real Chromium against the dev mock server. Covers Add from a preset, every built-in preset, name clashes, the
// console code, Save as preset for a definition and a file, presets of your own, and an uploaded preset, at a laptop's
// 150% scale, on a phone and on a wide screen, in both languages and themes. The run "fresh" shows a new server, with
// nothing but the default files the plugin ships (M38a). The runs "check", "checkphone" and "checkdark" drive the
// Check-up page and a command's cooldown (M38d).
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_M38_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP M38 browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true, all: true },
  desk: { width: 1440, height: 900, locale: "en", theme: "dark", all: true },
  phone: { width: 390, height: 844, locale: "vi", theme: "dark", touch: true },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana", all: true },
  wide: { width: 1920, height: 1080, locale: "en", theme: "light" },
  fresh: { width: 1280, height: 720, locale: "vi", theme: "light", fresh: true },
  check: { width: 1280, height: 720, locale: "vi", theme: "light", checkup: true },
  checkphone: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana", checkup: true },
  checkdark: { width: 1920, height: 1080, locale: "en", theme: "dark", checkup: true }
};
var wanted = (process.env.VC_M38_RUNS || Object.keys(RUNS).join(",")).split(",");
var results = [];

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
  var how = RUNS[id], base = "http://localhost:" + port;
  var server = await startServer(port);
  // a real scaled display, not only a larger device pixel ratio
  var browser = await playwright.chromium.launch({ args: how.scaled ? ["--force-device-scale-factor=1.5", "--window-size=" + (how.width + 16) + "," + (how.height + 140)] : [] });
  var context = await browser.newContext(Object.assign({ reducedMotion: "reduce" }, how.scaled ? { viewport: null } : { viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch }));
  await context.grantPermissions(["clipboard-read", "clipboard-write"], { origin: base }).catch(function () {});
  await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale, how.theme]);
  var page = await context.newPage(), errors = [], step = 0;
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : typeof extra === "string" ? extra : JSON.stringify(extra).slice(0, 600)); }

  // A dialog has to hold its own content: nothing cut, nothing beside it, no page that scrolls sideways.
  async function look(name, scan) {
    await page.waitForTimeout(60);
    var faults = await page.evaluate(function () {
      var dialogs = document.querySelectorAll(".confirm-dialog"), dialog = dialogs[dialogs.length - 1], out = [];
      if (!dialog) return ["no dialog"];
      var box = dialog.getBoundingClientRect();
      dialog.querySelectorAll("*").forEach(function (e) {
        var style = getComputedStyle(e), r = e.getBoundingClientRect();
        if (!r.width || style.visibility === "hidden" || e.closest("svg, .offscreen")) return;
        if (e.scrollWidth > e.clientWidth + 1 && style.display !== "inline" && !e.matches("input, .ps-ask-value")) out.push("cut: " + e.tagName + "." + e.className + " " + e.scrollWidth + ">" + e.clientWidth);
        if (r.right > box.right + 1 || r.left < box.left - 1) out.push("outside: " + e.tagName + "." + e.className);
      });
      if (/\b(ui|diag|preset)\.[a-z]+\.[A-Za-z.]+/.test(dialog.textContent)) out.push("key shown: " + /\b(ui|diag|preset)\.[a-z]+\.[A-Za-z.]+/.exec(dialog.textContent)[0]);
      if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
      return out.slice(0, 5);
    });
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + String(++step).padStart(2, "0") + "-" + name.replace(/[^a-z0-9]+/gi, "-") + ".png") });
    if (scan && axeSource) {
      await page.evaluate(function (source) { if (!window.axe) (0, eval)(source); }, axeSource);
      faults = faults.concat(await page.evaluate(async function () {
        var found = await axe.run(document.querySelector(".confirm-dialog"), { runOnly: ["wcag2a", "wcag2aa", "wcag21aa"] });
        return found.violations.map(function (v) { return "axe " + v.id + ": " + v.nodes.slice(0, 2).map(function (n) { return n.target.join(" ") + " " + ((n.any[0] || {}).message || ""); }).join("; "); });
      }));
    }
    return faults;
  }
  async function clearToasts() { await page.evaluate(function () { document.querySelectorAll(".toast").forEach(function (n) { n.remove(); }); }); }
  async function settled() { await page.waitForFunction(function () { return !!document.querySelector(".ps-result .import-files"); }, null, { timeout: 5000 }); }
  async function toList() { if (!await page.locator("#preset-add").isVisible()) { await page.evaluate(function () { navShowDefinitions(state.kind, null); }); await page.waitForTimeout(300); } }
  async function openAdd() { await clearToasts(); await toList(); await page.click("#preset-add"); await page.waitForSelector("#preset-search"); }
  async function gone(selector) { await page.waitForSelector(selector, { state: "detached", timeout: 6000 }); }

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#list .row-name", { timeout: 10000 });
    // the page allows no inline style, so the rule goes into its own stylesheet
    if (how.font) await page.evaluate(function (font) { document.styleSheets[0].insertRule("* { font-family: " + font + " !important; }", 0); }, how.font);

    var bar = await page.evaluate(function () {
      var input = document.getElementById("query"), add = document.getElementById("preset-add").getBoundingClientRect(), field = input.getBoundingClientRect();
      var probe = document.createElement("span"); probe.textContent = input.placeholder; probe.style.cssText = "position:absolute;white-space:nowrap;font:" + getComputedStyle(input).font; document.body.appendChild(probe);
      var width = probe.getBoundingClientRect().width; probe.remove();
      return { sameRow: Math.abs((add.top + add.bottom) / 2 - (field.top + field.bottom) / 2) < 1, height: Math.abs(add.height - field.height) < 1, fits: width <= field.width - 40, apart: add.left > field.right };
    });
    say(bar.sameRow && bar.height && bar.fits && bar.apart, "Add stands beside the search, as high as it, and the search's hint is whole", bar);

    // choose
    await openAdd();
    var faults = await look("choose", true);
    say(!faults.length, "the list of presets fits and has no WCAG violation", faults);
    var list = await page.evaluate(async function () { return api("/api/presets?lang=" + I18N.locale); });
    var bundled = list.presets.filter(function (p) { return !p.own; });
    var rows = await page.evaluate(function () { return Array.from(document.querySelectorAll(".ps-row")).map(function (r) { return r.id; }); });
    say(rows[0] === "preset-blank" && bundled.length >= 20 && bundled.every(function (p) { return rows.indexOf("preset-" + p.id) >= 0; }), "Blank comes first, then every preset", rows);
    await page.fill("#preset-search", how.locale === "vi" ? "BAO TRI" : "maint");
    var found = await page.evaluate(function () { return Array.from(document.querySelectorAll(".ps-row")).map(function (r) { return r.id; }); });
    say(found.indexOf("preset-maintenance") >= 0 && found.length < 8, "the search finds words without accents and capitals", found);
    await page.fill("#preset-search", "zzzz");
    faults = await look("nothing found");
    say(!faults.length && await page.locator(".ps-nothing").isVisible(), "a search without a match says so", faults);
    await page.click(".ps-nothing button");

    // every preset opens with a free name, a preview and a file to write
    var heights = {}, wrong = [];
    for (var preset of how.all ? bundled : bundled.slice(0, 4)) {
      await page.click("#preset-" + preset.id);
      await settled();
      faults = await look("preset " + preset.id, preset === bundled[0]);
      var state = await page.evaluate(function () {
        var r = document.querySelector(".ps-dialog").getBoundingClientRect();
        return { raw: /\{|_players|:\s?true/.test(Array.from(document.querySelectorAll(".ps-def-head, .ps-def > .ps-hint")).map(function (n) { return n.textContent; }).join(" ")), at: Math.round(r.top) + "," + Math.round(r.height), name: document.getElementById("preset-in-name").value, steps: document.querySelectorAll(".ps-def .sim-step").length, errors: Array.from(document.querySelectorAll(".ps-form .ps-error, .ps-fail")).map(function (n) { return n.textContent; }).filter(Boolean) };
      });
      heights[state.at] = true;
      if (faults.length || !state.name || !state.steps || state.raw || state.errors.length) wrong.push(preset.id + " " + JSON.stringify([faults, state]));
      await page.click(".ps-back");
    }
    say(!wrong.length, "each preset opens with a free name, a drawn preview and its conditions in words, and nothing is cut", wrong);
    say(Object.keys(heights).length === 1, "the dialog stays where it is from one preset to the next", Object.keys(heights));
    say(await page.evaluate(function (last) { return document.activeElement && document.activeElement.id === last; }, "preset-" + (how.all ? bundled : bundled.slice(0, 4)).slice(-1)[0].id), "Back returns to the row it was opened from");

    // names and answers
    await page.click("#preset-announcement");
    await settled();
    var taken = await page.evaluate(function () { return api("/api/list?kind=triggers").then(function (r) { return r.items[0].name; }, function () { return null; }); }) || "on-join";
    await page.fill("#preset-in-name", taken);
    await page.waitForSelector("#preset-in-name-error .ps-inline");
    var clash = await page.locator("#preset-in-name-error").innerText();
    faults = await look("name taken", true);
    say(!faults.length && clash.indexOf(taken) >= 0, "a name in use is refused at once, with where it is used", [faults, clash]);
    await page.click("#preset-in-name-error .ps-inline");
    await page.waitForFunction(function () { return !document.getElementById("preset-in-name-error").textContent; });
    say(await page.inputValue("#preset-in-name") === taken + "-2", "one press takes the free name that is offered", await page.inputValue("#preset-in-name"));
    await page.fill("#preset-in-every", "soon");
    await page.waitForTimeout(500);
    say(!(await page.locator("#preset-in-every-error").innerText()), "a half-typed answer is not called wrong yet");
    await page.click("#preset-save");
    await page.waitForFunction(function () { return !document.getElementById("preset-save").disabled; });
    say(await page.evaluate(function () { return document.activeElement.id; }) === "preset-in-every", "Save goes to the answer that is wrong");
    await page.fill("#preset-in-every", "45m");
    await page.fill("#preset-in-name", "news-" + id);
    await page.waitForTimeout(450);
    await page.click("#preset-view-yaml");
    var yaml = await page.locator("#preset-yaml").innerText();
    faults = await look("yaml", true);
    say(!faults.length && yaml.indexOf("news-" + id + ":") >= 0 && yaml.indexOf("45m") >= 0 && !/\$\{/.test(yaml), "YAML shows the file with the answers in it", [faults, yaml]);
    await page.click("#preset-enabled");
    await page.waitForTimeout(300);
    say(/enabled: false/.test(await page.locator("#preset-yaml").innerText()), "switched off, the file says so");
    await page.click("#preset-enabled");
    await page.waitForTimeout(300);
    await page.click("#preset-save");
    await gone("#preset-overlay");
    await page.waitForFunction(function (name) { return state.kind === "triggers" && state.detail && state.detail.name === name; }, "news-" + id, { timeout: 5000 });
    say(await page.evaluate(function () { return !!state.detail.enabled && !document.getElementById("detail").textContent.match(/undefined|NaN/); }), "after Save the new trigger is open and on");
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-saved.png") });

    // a preset with a console command: the console confirms it
    await page.evaluate(function () { navShowDefinitions("commands", null); });
    await page.waitForTimeout(300);
    var viaConsole = bundled.filter(function (p) { return p.privileged; })[0];
    await openAdd();
    await page.click("#preset-" + viaConsole.id);
    await settled();
    await page.fill("#preset-in-name", "con-" + id);
    await page.waitForTimeout(450);
    await page.click("#preset-save");
    await page.waitForSelector("#preset-code");
    faults = await look("console code", true);
    say(!faults.length && /confirm$/.test((await page.locator("#preset-code").innerText()).trim()), "a console command asks for a code to run in the console", faults);
    await page.click(".ps-back");
    say(await page.inputValue("#preset-in-name") === "con-" + id, "back from the code, the answers are still there");
    await page.keyboard.press("Escape");
    await gone("#preset-overlay");
    say((await page.evaluate(function () { return api("/api/import/plan"); })).plan == null, "leaving gives the waiting plan up");
    say(await page.evaluate(function () { return document.activeElement.id; }) === "preset-add", "Esc closes the dialog and the focus is back on Add");

    // save a definition as a preset
    await page.evaluate(function (name) { navShowDefinitions("triggers", name); }, "news-" + id);
    await page.waitForFunction(function (name) { return state.detail && state.detail.name === name; }, "news-" + id);
    await clearToasts();
    await page.click("#definition-menu");
    await page.click("#definition-save-preset");
    await page.waitForSelector("#save-preset-name");
    faults = await look("save as preset", true);
    say(!faults.length, "Save as preset fits and has no WCAG violation", faults);
    await page.fill("#save-preset-name", "Tin hằng ngày " + id);
    say(/presets\/tin-hang-ngay-/.test(await page.locator("#save-preset-where").innerText()), "the file it goes to is shown as the name is typed", await page.locator("#save-preset-where").innerText());
    var asks = await page.locator(".ps-asks li").count();
    if (asks) { await page.locator(".ps-asks label").last().click(); }
    say(asks > 0 && await page.locator(".ps-asks li.on").count() > 0, "what can change is offered as questions", String(asks));
    await page.click("#save-preset");
    await gone("#save-preset-overlay");
    await openAdd();
    var own = page.locator(".has-menu .ps-row");
    say(await own.count() >= 1 && (await page.locator(".ps-results .ps-heading").first().innerText()).length > 0 && (await own.first().innerText()).indexOf("Tin hằng ngày") >= 0, "it is listed first, under Your presets");
    faults = await look("own presets", true);
    say(!faults.length, "the list with presets of your own fits", faults);
    await own.first().click();
    await settled();
    say(await page.inputValue("#preset-in-name") !== "news-" + id && !(await page.locator("#preset-in-name-error").innerText()), "using it proposes a name that is free", await page.inputValue("#preset-in-name"));
    await page.keyboard.press("Escape");
    await gone("#preset-overlay");

    // the same name again: refused, another one offered, or replaced after a question
    await page.evaluate(function (name) { openSavePreset("triggers", { name: name }); }, "news-" + id);
    await page.waitForSelector("#save-preset-name");
    await page.fill("#save-preset-name", "TIN HANG NGAY " + id.toUpperCase());
    faults = await look("preset name taken", true);
    say(!faults.length && await page.locator("#save-preset-replace").isVisible() && await page.locator("#save-preset-error .ps-inline").count() === 2, "a preset of yours with the same name is found without accents and capitals", faults);
    await page.click("#save-preset-replace");
    await page.waitForSelector("#confirm-overlay-host");
    faults = await look("replace a preset");
    say(!faults.length, "replacing asks first", faults);
    await page.click("#confirm-overlay-host .apply-actions .danger, #confirm-overlay-host .apply-actions .primary");
    await gone("#save-preset-overlay");
    await page.evaluate(function (name) { openSavePreset("triggers", { name: name }); }, "news-" + id);
    await page.waitForSelector("#save-preset-name");
    await page.fill("#save-preset-name", bundled[0].name);
    say(await page.locator("#save-preset-replace").count() === 0 && await page.locator("#save-preset-error .ps-inline").count() === 1, "a built-in preset's name cannot be replaced");
    await page.keyboard.press("Escape");
    await gone("#save-preset-overlay");

    // a whole file, with something to leave out
    var file = await page.evaluate(function () { var by = {}; state.items.forEach(function (i) { by[i.file] = (by[i.file] || 0) + 1; }); return Object.keys(by).sort(function (a, b) { return by[b] - by[a]; })[0]; });
    await toList();
    await page.evaluate(function (at) { openSavePreset(state.kind, { file: at.split("/").pop(), path: at }); }, file);
    await page.waitForSelector("#save-preset-name");
    faults = await look("save a file", true);
    say(!faults.length, "a whole file can be saved as a preset", faults);
    if (await page.locator(".ps-checks li").count()) {
      await page.evaluate(function () { document.querySelectorAll(".ps-checks input").forEach(function (box) { if (box.checked) box.click(); }); });
      await page.click("#save-preset");
      say(await page.locator("#save-preset-overlay").count() === 1 && (await page.locator(".ps-save > .ps-error").innerText()).length > 0, "with nothing ticked it is not saved, and it says why");
      await page.evaluate(function () { document.querySelector(".ps-checks input").click(); });
    }
    await page.keyboard.press("Escape");
    await gone("#save-preset-overlay");
    if (!how.touch) {
      var hover = page.locator(".explorer-definition").first();
      await hover.hover();
      var over = await hover.evaluate(function (li) { return { button: getComputedStyle(li.querySelector(".row-preset")).opacity, type: getComputedStyle(li.querySelector(".row-type-tag")).visibility }; });
      say(over.button === "1" && over.type === "hidden", "the row under the pointer offers Save as preset in place of its type", over);
    }

    // a preset as an upload: keep it, or use it now
    var text = await page.evaluate(function () { return api("/api/presets?lang=en").then(function (r) { var mine = r.presets.filter(function (p) { return p.own && !p.broken; })[0]; return fetch("/api/presets/own/" + mine.id, { credentials: "same-origin" }).then(function (x) { return x.text(); }); }); });
    say(/^preset:/m.test(text) && /format: 1/.test(text), "a preset of your own downloads as one file", text.slice(0, 200));
    await page.evaluate(function () { openImportDialog(); });
    await page.waitForSelector("#import-paste");
    await page.fill("#import-paste", text.replace(/^( +name:).*$/m, "$1 Bản tin " + id));
    await page.click("#import-read");
    await page.waitForSelector("#import-preset-keep");
    faults = await look("uploaded preset", true);
    say(!faults.length, "Import sees that the file is a preset and asks what to do with it", faults);
    await page.click("#import-preset-use");
    await page.waitForSelector("#preset-overlay");
    await settled();
    faults = await look("use the upload");
    say(!faults.length && await page.locator(".ps-back").count() === 0, "it can be used at once", faults);
    await page.keyboard.press("Escape");
    await gone("#preset-overlay");
    await page.evaluate(function () { openImportDialog(); });
    await page.waitForSelector("#import-paste");
    await page.fill("#import-paste", text.replace(/^( +name:).*$/m, "$1 Bản tin " + id));
    await page.click("#import-read");
    await page.click("#import-preset-keep");
    await gone("#import-overlay-host");
    await openAdd();
    say((await page.locator(".has-menu").allInnerTexts()).some(function (row) { return row.indexOf("Bản tin") >= 0; }), "or kept with your own");

    // a preset file that cannot be read says why and offers only its menu
    await page.keyboard.press("Escape");
    await gone("#preset-overlay");
    await fetch(base + "/__mock/presets/broken");
    await openAdd();
    faults = await look("broken preset", true);
    say(!faults.length && await page.locator("div.ps-row.is-broken").count() === 1 && await page.locator("button.ps-row.is-broken").count() === 0, "a preset file with a mistake in it is listed with the reason and cannot be opened", faults);

    // without the permission for console commands
    await page.keyboard.press("Escape");
    await gone("#preset-overlay");
    await fetch(base + "/__mock/mode/noprivilege");
    await openAdd();
    await page.click("#preset-" + viaConsole.id);
    await settled();
    faults = await look("no permission", true);
    say(!faults.length && await page.locator("#preset-save").isDisabled() && await page.locator(".ps-form .ps-note.warn").count() >= 1, "without the permission for it, the button is off and a note names the permission", faults);
    await fetch(base + "/__mock/mode/ok");
    await page.click(".ps-back");

    // the file is fetched by the page, so it also comes through the relay
    await page.locator(".has-menu:not(:has(.is-broken)) .action-menu-button").first().scrollIntoViewIfNeeded();
    await page.waitForTimeout(200);
    await page.locator(".has-menu:not(:has(.is-broken)) .action-menu-button").first().click();
    var saved = (await Promise.all([page.waitForEvent("download", { timeout: 5000 }), page.locator(".action-menu-list.floating [role=menuitem]").first().click()]))[0];
    say(/\.yml$/.test(saved.suggestedFilename()) && /^blob:/.test(saved.url()), "Download gives the preset's file", saved.suggestedFilename() + " " + saved.url());

    // delete it again
    var before = await page.locator(".has-menu").count();
    await page.locator(".has-menu .action-menu-button").first().scrollIntoViewIfNeeded();
    await page.waitForTimeout(200); // a menu closes when the list behind it scrolls
    await page.locator(".has-menu .action-menu-button").first().click();
    faults = await look("own menu");
    await page.locator(".action-menu-list.floating [role=menuitem]").last().click();
    await page.waitForSelector("#confirm-overlay-host");
    await page.click("#confirm-overlay-host .apply-actions .danger, #confirm-overlay-host .apply-actions .primary");
    await page.waitForFunction(function (n) { return document.querySelectorAll(".has-menu").length === n; }, before - 1, { timeout: 4000 });
    say(!faults.length, "a preset of your own can be deleted from its menu", faults);
    await page.click("#preset-blank");
    await page.waitForSelector("#add-name");
    say(await page.locator("#preset-overlay").count() === 0, "Blank opens the form it always was");
  } catch (e) {
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
    say(false, "the run reached its end", String(e && e.message).split("\n").slice(0, 3).join(" "));
  }
  say(!errors.length, "no script errors", errors.slice(0, 3));
  await browser.close();
  server.kill();
}

// M38a: a new server. Every default opens and reads well, and no preset has to look for another name.
async function runFresh(id, port) {
  var how = RUNS[id], base = "http://localhost:" + port, errors = [];
  var server = await startServer(port, { VC_MOCK_FRESH: "1" });
  var browser = await playwright.chromium.launch();
  var context = await browser.newContext({ reducedMotion: "reduce", viewport: { width: how.width, height: how.height }, deviceScaleFactor: 1.5 });
  await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale, how.theme]);
  var page = await context.newPage();
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : JSON.stringify(extra).slice(0, 600)); }
  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#list .row-name", { timeout: 10000 });
    var expected = { commands: ["showcase", "lobby", "discord", "rules", "alert"], triggers: ["welcome", "switch-notice", "rules-reminder", "restart-warning"] };
    for (var kind of ["commands", "triggers"]) {
      await page.click('.tab[data-kind="' + kind + '"]');
      await page.waitForFunction(function (name) { return Array.from(document.querySelectorAll("#list .row-name")).some(function (n) { return n.textContent.trim() === name; }); }, expected[kind][0], { timeout: 5000 });
      for (var name of expected[kind]) {
        await page.locator("#list").getByText(name, { exact: true }).first().click();
        await page.waitForSelector('#detail h2:has-text("' + name + '")', { timeout: 5000 });
        await page.waitForTimeout(150);
        var faults = await page.evaluate(function () {
          var out = [], detail = document.getElementById("detail");
          if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
          if (/\b(ui|diag|preset)\.[a-z]+\.[A-Za-z.]+/.test(detail.textContent)) out.push("a text key is shown");
          return out;
        });
        if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + kind + "-" + name + ".png") });
        say(!faults.length, kind + "/" + name + " opens", faults);
      }
    }
    await page.click("#checkup-tab");
    await page.waitForSelector(".checkup-clean", { timeout: 5000 });
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-checkup.png") });
    say(await page.locator(".checkup-card").count() === 0, "the check-up has nothing to report");
    var offers = await page.evaluate(async function () {
      var list = (await api("/api/presets?lang=en")).presets, out = [];
      for (var preset of list) {
        var made = await api("/api/presets/preview", { method: "POST", body: { id: preset.id, own: false } });
        out.push([preset.id, made.name]);
      }
      return out;
    });
    say(offers.length >= 22 && offers.every(function (o) { return o[1] && !/-\d+$/.test(o[1]); }), "every preset offers its own name, none a second choice", offers);
  } catch (e) {
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
    say(false, "the run reached its end", String(e && e.message).split("\n").slice(0, 3).join(" "));
  }
  say(!errors.length, "no script errors", errors.slice(0, 3));
  await browser.close();
  server.kill();
}

// M38d: the Check-up page, from the rail and back, and the cooldown of a command.
async function runCheckup(id, port) {
  var how = RUNS[id], base = "http://localhost:" + port, errors = [], step = 0;
  var server = await startServer(port);
  var browser = await playwright.chromium.launch();
  var context = await browser.newContext({ reducedMotion: "reduce", viewport: { width: how.width, height: how.height }, deviceScaleFactor: how.width === 1280 ? 1.5 : 1, isMobile: !!how.touch, hasTouch: !!how.touch });
  await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale, how.theme]);
  var page = await context.newPage();
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of [45]\d\d/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : JSON.stringify(extra).slice(0, 600)); }
  async function look(name, scan) {
    await page.waitForTimeout(80);
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + String(++step).padStart(2, "0") + "-" + name + ".png") });
    var faults = await page.evaluate(function () {
      var out = [], host = document.getElementById("checkup-host"), rail = document.querySelector(".nav-rail");
      if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
      if (/\b(ui|diag|nav)\.[a-z]+\.?[A-Za-z.]+/.test(host.textContent)) out.push("a text key is shown");
      [host, rail].forEach(function (root) {
        root.querySelectorAll("*").forEach(function (e) {
          var r = e.getBoundingClientRect();
          if (r.width && (r.right > innerWidth + 1 || r.left < -1)) out.push("outside: " + e.className);
          // the labels of the bottom bar have to be whole
          if (e.matches(".tab-label") && r.width > 1 && e.scrollWidth > e.clientWidth + 1) out.push("cut: " + e.textContent + " " + e.scrollWidth + ">" + e.clientWidth);
        });
      });
      return out.slice(0, 6);
    });
    if (scan && axeSource) {
      await page.evaluate(function (source) { if (!window.axe) (0, eval)(source); }, axeSource);
      faults = faults.concat(await page.evaluate(async function () {
        var found = await axe.run(document.getElementById("checkup-host"), { runOnly: ["wcag2a", "wcag2aa", "wcag21aa"] });
        return found.violations.map(function (v) { return "axe " + v.id + ": " + v.nodes[0].target.join(" "); });
      }));
    }
    return faults;
  }
  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#list .row-name", { timeout: 10000 });
    if (how.font) await page.evaluate(function (font) { document.styleSheets[0].insertRule("* { font-family: " + font + " !important; }", 0); }, how.font);
    await page.click("#checkup-tab");
    await page.waitForSelector(".checkup-card", { timeout: 5000 });
    var faults = await look("findings", true);
    say(!faults.length, "the page opens from the rail", faults);
    var shown = await page.evaluate(function () {
      return { cards: document.querySelectorAll(".checkup-card").length, faults: document.querySelectorAll(".checkup-findings .is-fail").length, hints: document.querySelectorAll(".checkup-findings .is-unsure").length,
        counts: Array.from(document.querySelectorAll(".checkup-summary .badge")).map(function (n) { return parseInt(n.textContent, 10); }), said: document.querySelector(".checkup-findings p").textContent,
        current: document.getElementById("checkup-tab").getAttribute("aria-current") };
    });
    say(shown.cards === 3 && shown.faults === 3 && shown.hints === 1 && shown.counts.join() === "3,1" && shown.current === "page", "one card for each definition, with everything found in it", shown);
    say(/^\S.*lobby.*[.?]$/.test(shown.said) && /server/.test(shown.said) && (how.locale === "en") === /^Names/.test(shown.said), "a finding is a sentence in the page's language", shown.said);

    var calls = 0;
    page.on("request", function (r) { if (/\/api\/checkup$/.test(r.url())) calls++; });
    await page.click("#checkup-again");
    await page.waitForFunction(function () { var b = document.getElementById("checkup-again"); return b && !b.disabled && document.activeElement === b; }, null, { timeout: 4000 });
    say(calls === 1, "Check again asks once more and keeps the focus", calls);
    await page.route("**/api/checkup", function (route) { route.fulfill({ status: 500, contentType: "application/json", body: "{\"message\":\"boom\"}" }); });
    await page.click("#checkup-again");
    await page.waitForSelector("#checkup-host .state-box.error", { timeout: 4000 });
    faults = await look("failed");
    await page.unroute("**/api/checkup");
    await page.click("#checkup-host .state-box.error button");
    await page.waitForSelector(".checkup-card", { timeout: 4000 });
    say(!faults.length, "a failure says so, and Try again brings the list back", faults);

    await page.reload();
    await page.waitForSelector(".checkup-card", { timeout: 8000 });
    say(true, "a reload comes back to it");
    if (how.font) await page.evaluate(function (font) { document.styleSheets[0].insertRule("* { font-family: " + font + " !important; }", 0); }, how.font);
    var name = await page.locator(".checkup-card h3").nth(1).textContent();
    await page.locator(".checkup-open").nth(1).click();
    await page.waitForSelector('#detail h2:has-text("' + name + '")', { timeout: 5000 });
    say(await page.locator("#checkup-host").isHidden() && await page.evaluate(function () { return state.kind; }) === "triggers", "Open goes to the definition");
    await page.goBack();
    await page.waitForSelector(".checkup-card", { timeout: 5000 });
    say(await page.evaluate(function () { return state.checkupOpen; }), "and Back returns to the check-up");
    for (var tab of ["about", "configs", "backups", "help"]) {
      if (tab === "about" && !await page.locator("#about-tab").isVisible()) { await page.click("#session-account"); await page.click("#session-about"); }
      else await page.click("#" + tab + "-tab");
      await page.waitForSelector("#" + tab + "-host:not(.hidden)", { timeout: 4000 });
      var both = await page.locator("#checkup-host").isVisible();
      await page.click("#checkup-tab");
      await page.waitForSelector(".checkup-card", { timeout: 4000 });
      if (both || await page.locator("#" + tab + "-host").isVisible()) { say(false, "it shares the screen with " + tab); break; }
    }
    await page.click('.tab[data-kind="commands"]');
    say(await page.locator("#checkup-host").isHidden() && await page.locator("#list").isVisible(), "each tab replaces the other");

    // the cooldown: a field of every command, and a note under a dry run
    await page.evaluate(function () { navShowDefinitions("commands", "spawn"); });
    await page.waitForSelector("#field-cooldown", { timeout: 5000 });
    await page.fill("#field-cooldown", "30s");
    await page.locator("#field-cooldown").blur();
    await page.waitForFunction(function () { return !!state.draft; }, null, { timeout: 5000 });
    await page.waitForTimeout(300);
    if (pictures) { await page.locator("#field-cooldown").scrollIntoViewIfNeeded(); await page.screenshot({ path: path.join(pictures, id + "-cooldown.png") }); }
    say(await page.inputValue("#field-cooldown") === "30s" && await page.locator('label[for="field-cooldown"]').textContent() === (how.locale === "vi" ? "Thời gian chờ" : "Cooldown"), "a cooldown goes into the draft");
    await page.click("#detail-tab-try");
    await page.locator("#detail-panel-try .primary").first().click();
    await page.waitForSelector(".dryrun-notes", { timeout: 5000 });
    say(/30s/.test(await page.locator(".dryrun-notes").textContent()), "the dry run says how long the wait is", await page.locator(".dryrun-notes").textContent());
  } catch (e) {
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
    say(false, "the run reached its end", String(e && e.message).split("\n").slice(0, 3).join(" "));
  }
  say(!errors.length, "no script errors", errors.slice(0, 3));
  await browser.close();
  server.kill();
}

(async function () {
  try { await (await playwright.chromium.launch()).close(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var port = 20400 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) { var id = queue.shift(); await (RUNS[id].fresh ? runFresh : RUNS[id].checkup ? runCheckup : run)(id, port++); } }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nM38 browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error("HARNESS ERROR", e); process.exit(2); });
