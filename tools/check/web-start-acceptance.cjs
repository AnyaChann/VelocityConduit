"use strict";

// Start page browser acceptance (optional tool, like web-overview-acceptance.cjs): drives the real Weditor page in a real
// Chromium against the dev mock server. Covers M40a's way in: the start page on the Overview of a new server and beside the
// list, every job up to Save, the panel that says what happens from now on, where the page stands afterwards, the name that
// goes with the chosen server, the console code, a clock that does not answer, and what somebody sees who may only look. At
// a laptop's 150% scale, on a wide screen, on a phone and on a very small one with a wide font, in both languages and themes,
// and on a server with a hundred triggers.
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_START_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Start page browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var NEW = { VC_MOCK_FRESH: "1" };
var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true, env: NEW },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark", env: NEW },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true, env: NEW },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana", env: NEW },
  busy: { width: 1280, height: 720, locale: "en", theme: "light", scaled: true, used: true, env: { VC_MOCK_BUSY: "1" } }
};
var wanted = (process.env.VC_START_RUNS || Object.keys(RUNS).join(",")).split(",");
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
  function happens(what) { return new Promise(function (resolve, reject) { http.get(base + "/__mock/" + what, function (res) { res.resume(); res.on("end", resolve); }).on("error", reject); }); }
  function focus() { return page.evaluate(function () { var a = document.activeElement; return a.id || a.dataset.start || a.className || a.tagName; }); }

  // what a person would see as broken in the start page or in the front dialog, and what the accessibility rules find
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
  // the start page as somebody reads it
  function start(where) {
    return page.evaluate(function (where) {
      var part = document.querySelector(where + " > .start");
      if (!part || !part.offsetWidth) return null;
      function text(e) { return e.textContent.replace(/\s+/g, " ").trim(); }
      var jobs = Array.from(part.querySelectorAll(".start-job")), rows = {};
      jobs.forEach(function (job) { var r = job.getBoundingClientRect(); (rows[Math.round(r.top)] = rows[Math.round(r.top)] || []).push(Math.round(r.height)); });
      var others = Array.from(part.querySelectorAll(".start-other button")), lines = {};
      others.forEach(function (b) { var r = b.getBoundingClientRect(); lines[Math.round(r.top)] = (lines[Math.round(r.top)] || 0) + 1; });
      return { level: part.firstElementChild.tagName, title: text(part.firstElementChild), hint: text(part.querySelector(".start-hint")), jobs: jobs.map(function (job) { return job.dataset.start; }), names: jobs.map(function (job) { return text(job.querySelector(".start-job-name")); }),
        drawn: jobs.every(function (job) { var icon = getComputedStyle(job.querySelector(".start-icon")); return icon.maskImage !== "none" && icon.maskImage !== ""; }),
        even: Object.keys(rows).every(function (top) { return Math.max.apply(null, rows[top]) - Math.min.apply(null, rows[top]) <= 1; }), rows: Object.keys(rows).length, tallest: Math.max.apply(null, jobs.map(function (job) { return job.getBoundingClientRect().height; })),
        others: others.map(function (b) { return b.dataset.start; }), lines: Object.keys(lines).map(function (top) { return lines[top]; }) };
    }, where);
  }
  // a job's questions, once the server has answered what they make
  async function questions() {
    await page.waitForFunction(function () { return document.querySelector(".ps-result .import-files") && document.getElementById("preset-in-name").value; });
  }
  // presses Save and reads the panel that follows
  async function save() {
    await press("#preset-save");
    await page.waitForSelector("#saved-overlay");
    return saved();
  }
  function saved() {
    return page.evaluate(function () {
      function text(e) { return e.textContent.replace(/\s+/g, " ").trim(); }
      return { title: text(document.querySelector("#saved-overlay h2")), lines: Array.from(document.querySelectorAll("#saved-overlay .saved-body p:not(.saved-see)")).map(function (p) { return p.children.length ? Array.from(p.children).map(text) : [text(p)]; }), see: !!document.querySelector("#saved-overlay .saved-see"), off: !!document.querySelector("#saved-overlay .saved-mark.is-off"),
        focus: document.activeElement.id, asks: !!document.getElementById("preset-overlay"), boxes: document.querySelectorAll(".confirm-overlay").length };
    });
  }
  function words(key, params) { return page.evaluate(function (ask) { return t(ask[0], ask[1]); }, [key, params || {}]); }
  async function closed() { await page.waitForSelector(".confirm-overlay", { state: "detached" }); }
  // the empty area beside the list, or on a phone the list itself
  async function show(kind) {
    await press('.tab[data-kind="' + kind + '"]');
    await page.waitForFunction(function (kind) { return state.kind === kind && !state.overviewOpen && document.getElementById("count").textContent; }, kind);
    if (!how.touch) await page.waitForSelector("#detail > .start");
  }

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#ov-players");
    var bundled = await page.evaluate(function () { return api("/api/presets?lang=" + I18N.locale).then(function (got) { return got.presets.filter(function (one) { return !one.own; }).map(function (one) { return one.id; }); }); });
    var seen, bad, made;

    if (!how.used) {
      // ---- the first page of a new server ----
      seen = await start(".overview");
      say(seen && seen.level === "H3" && seen.title === (vi ? "Bạn muốn làm gì?" : "What do you want to do?") && await page.evaluate(function () { return !!(document.querySelector(".overview > .start").compareDocumentPosition(document.querySelector(".ln-page")) & Node.DOCUMENT_POSITION_FOLLOWING); }), "a new server is asked what it wants to do, before anything else", seen);
      say(seen.jobs.length === 6 && seen.jobs.every(function (one) { return bundled.indexOf(one) >= 0; }) && new Set(seen.names).size === 6 && seen.drawn, "six jobs, each with an icon and a preset behind it", seen.jobs);
      say(seen.others.join() === "all,blank-commands,blank-triggers,import", "and the other ways to begin", seen.others);
      if (how.touch) say(seen.rows === 6 && seen.tallest <= 64 && seen.lines.join() === "2,2", "a line for each on a phone, and the other ways two by two", [seen.tallest, seen.lines]);
      else say(seen.rows === 2 && seen.even && seen.lines.join() === "4", "three in a row, equally high", [seen.rows, seen.even, seen.lines]);
      bad = await faults(".overview > .start", true);
      await picture("overview");
      say(!bad.length, "nothing is cut and no WCAG violation", bad);
      say(await page.evaluate(function () { var ids = Array.from(document.querySelectorAll("[id]")).map(function (e) { return e.id; }); return ids.filter(function (one, i) { return ids.indexOf(one) !== i; }).join(); }) === "", "no id is there twice");

      // ---- a job, with nothing typed ----
      await press('.overview [data-start="first-join"]');
      await questions();
      var asked = await page.evaluate(function () { return [document.querySelector("#preset-overlay h2").textContent, document.querySelector("#preset-overlay .ps-title p").textContent]; });
      say(asked[0] === seen.names[0] && asked[1].length > 10, "its questions come at once, under the words that were pressed", asked);
      bad = await faults("#preset-overlay .ps-dialog");
      await picture("questions");
      say(!bad.length, "and they fit", bad);
      await press(".ps-back");
      await page.waitForSelector("#preset-search");
      say(await page.locator(".ps-row").count() > bundled.length, "Back leads to every preset");
      await page.keyboard.press("Escape");
      await closed();
      say(await focus() === "first-join", "Escape leads back to the job", await focus());
      await press('.overview [data-start="first-join"]');
      await questions();
      await picture("answers");
      made = await save();
      say(made.title === (vi ? "first-welcome đang bật" : "first-welcome is on") && made.lines.length === 1 && made.lines[0].join() === await words("ui.saved.firstJoin") && !made.off, "after Save it says who gets it, and who does not", made);
      say(made.focus === "saved-show" && made.see && !made.asks && made.boxes === 1, "the questions are gone, and Show me is offered first", made);
      bad = await faults("#saved-overlay .ps-dialog", true);
      await picture("saved");
      say(!bad.length, "the panel fits, without a WCAG violation", bad);
      var panel = await page.evaluate(function () {
        var box = document.querySelector("#saved-overlay .ps-dialog").getBoundingClientRect(), style = getComputedStyle(document.querySelector("#saved-overlay .ps-dialog")), title = document.querySelector("#saved-overlay h2"), range = document.createRange();
        range.selectNodeContents(title);
        return { width: box.width, side: Math.min(box.left, innerWidth - box.right), round: parseFloat(style.borderTopLeftRadius), line: Math.abs(range.getBoundingClientRect().left - document.querySelector(".saved-body p").getBoundingClientRect().left) };
      });
      say(panel.width <= 520 && panel.side >= 12 && panel.round > 4 && panel.line < 1, "it is a small panel with room around it, its text under its heading", panel);
      await press("#saved-done");
      await closed();
      await page.waitForFunction(function () { return !document.querySelector(".overview > .start") && document.getElementById("ov-triggers").textContent.indexOf("1") >= 0; });
      say(await focus() === "overview-add", "behind it the Overview counts the new trigger and no longer asks where to begin", await focus());
    }

    // ---- beside the list ----
    await show("triggers");
    if (how.touch) say(await page.locator("#detail").isHidden() && await page.locator("#preset-add").isVisible(), "a phone shows the list, with Add above it");
    else {
      seen = await start("#detail");
      say(seen.level === "H2" && seen.title === (vi ? "Bạn muốn làm gì tiếp?" : "What do you want to do next?") && seen.others.join() === "all,blank-triggers,import", "beside the list the same page offers the next thing", seen);
      bad = await faults("#detail > .start", true);
      await picture("beside");
      say(!bad.length && seen.even, "it fits there too, without a WCAG violation", bad);
    }
    async function open(job) {
      if (!how.touch) await press('#detail [data-start="' + job + '"]');
      else { await press("#preset-add"); await page.waitForSelector("#preset-" + job); await press("#preset-" + job); }
      await questions();
    }

    // ---- each of the other jobs: what the panel says is what the server knows ----
    async function clockWords(name) {
      return page.evaluate(function (name) { return api("/api/overview").then(function (facts) {
        var one = facts.next.filter(function (row) { return row.name === name; })[0];
        return one.at ? t("ui.saved.at", overviewNextTime(one, facts.now)) : t("ui.saved.every", { every: overviewSpan(one.every) });
      }); }, name);
    }
    await open("announcement");
    made = await save();
    var name = made.title.split(" ")[0], says = made.lines[0].join(" ");
    say(says.indexOf(await clockWords(name)) === 0 && /30/.test(says) && says.endsWith(await words("ui.createTriggerConditionEditor.runsOnlyIf", { conditions: (vi ? "số người online là " : "online players are ") + await words("ui.createTriggerConditionEditor.atLeast", { value: 5 }) })), "what runs again and again says when it begins, and what it waits for", [made, await clockWords(name)]);
    await picture("every");
    await press("#saved-done");
    await closed();
    // in the list the new one is there, in view, and has the focus; it is not opened
    async function inList(name) {
      return page.evaluate(function (name) {
        var row = Array.from(document.querySelectorAll("#list .explorer-definition")).filter(function (li) { return li.querySelector(".row-name").textContent.trim() === name; })[0], list = document.getElementById("list").getBoundingClientRect();
        if (!row) return null;
        var r = row.getBoundingClientRect();
        return { view: r.top >= list.top - 1 && r.top >= 0 && r.bottom <= innerHeight + 1, focus: row.contains(document.activeElement), open: !!state.selected, kind: state.kind, query: document.getElementById("query").value, at: [r.top, r.bottom, list.top, innerHeight] };
      }, name);
    }
    var row = await inList(name);
    say(row && row.view && row.focus && !row.open && row.kind === "triggers", "the list shows it, with the focus on it", row);
    await picture("row");

    await open("restart");
    made = await save();
    name = made.title.split(" ")[0];
    say(made.lines[0].join(" ") === await clockWords(name) && /3[:.]55|03:55/.test(made.lines[0].join(" ")), "what runs at a time says when that is next", [made, await clockWords(name)]);
    await page.keyboard.press("Escape");
    await closed();

    // a command made from the triggers: the list goes over to the commands, a search does not hide it
    await page.fill("#query", "restart");
    await page.waitForFunction(function () { return state.query === "restart"; });
    if (how.touch) await press("#list-end"); // on a phone an open search lies over Preset: its cross gives the row back
    await open("staff-chat");
    made = await save();
    say(made.title === (vi ? "/sc đang bật" : "/sc is on") && made.lines[0].join() === await words("ui.saved.permission", { permission: "network.staff" }), "a command for some people names the permission they need", made);
    await press("#saved-done");
    await closed();
    row = await inList("sc") || await inList("staff-chat");
    say(row && row.view && row.focus && row.kind === "commands" && row.query === "", "the list goes over to the commands, without the search that would hide it", row);

    // the name goes with the server that is chosen, also when Save follows at once
    await open("server-shortcut");
    var servers = await page.evaluate(function () { return Array.from(document.getElementById("preset-in-server").options).map(function (o) { return o.value; }); });
    say(await page.inputValue("#preset-in-name") === await page.inputValue("#preset-in-server").then(function (one) { return one; }), "a shortcut is called like its server", [await page.inputValue("#preset-in-name"), servers]);
    await page.evaluate(function (server) {
      var select = document.getElementById("preset-in-server");
      select.value = server;
      select.dispatchEvent(new Event("change", { bubbles: true }));
      document.getElementById("preset-save").click();
    }, servers[1]);
    await page.waitForSelector("#saved-overlay");
    made = await saved();
    say(made.title.indexOf("/" + servers[1] + " ") === 0 && made.lines[0].join() === await words("ui.saved.command"), "another server gives another name, also right before Save", [made, servers[1]]);
    // on from the panel: the definition itself
    await press("#saved-more");
    await page.waitForFunction(function (name) { return state.kind === "commands" && state.detail && state.detail.name === name; }, servers[1]);
    say(await page.locator("#detail > .start").count() === 0 && await page.evaluate(function () { return state.detail.enabled; }), "Change more opens it, and the start page makes room");
    await picture("more");
    await show("triggers");
    if (!how.touch) say(!!await start("#detail"), "the start page is back when nothing is open");
    await open("server-shortcut");
    await page.fill("#preset-in-name", "go");
    await page.evaluate(function (server) { var select = document.getElementById("preset-in-server"); select.value = server; select.dispatchEvent(new Event("change", { bubbles: true })); }, servers[2]);
    await page.waitForFunction(function (server) { return document.querySelector(".ps-result").textContent.indexOf(server) >= 0; }, servers[2]);
    say(await page.inputValue("#preset-in-name") === "go", "a name somebody typed stays", await page.inputValue("#preset-in-name"));

    // switched off, it says that nothing happens yet
    await press("#preset-enabled");
    made = await save();
    say(made.off && made.title === (vi ? "/go đã lưu, đang tắt" : "/go is saved, and switched off") && made.lines[0].join() === await words("ui.saved.whenOff"), "what is saved switched off says so", made);
    await picture("off");
    await press("#saved-done");
    await closed();

    // several at once, a chain, and the console code
    async function choose(preset) {
      if (how.touch) await press("#preset-add"); else await press('#detail [data-start="all"]');
      await page.waitForSelector("#preset-" + preset);
      await press("#preset-" + preset);
      await questions();
    }
    await choose("join-leave");
    made = await save();
    say(made.title === (vi ? "2 trigger đang bật" : "2 triggers are on") && made.lines.length === 2 && made.lines[0][1] === (vi ? "Sẽ chạy mỗi khi người chơi vào mạng." : "It runs whenever a player joins.") && made.lines[1][1] === (vi ? "Sẽ chạy mỗi khi người chơi rời mạng." : "It runs whenever a player leaves."), "several get a line each", made);
    bad = await faults("#saved-overlay .ps-dialog");
    await picture("several");
    say(!bad.length, "and they fit", bad);
    await press("#saved-done");
    await closed();
    await choose("journey");
    await press("#preset-save");
    await page.waitForSelector("#preset-code");
    await happens("confirm-import");
    await page.waitForSelector("#saved-overlay");
    made = await saved();
    say(made.lines.length === 1 && made.lines[0][1] === await words("ui.saved.firstJoin") && /5/.test(made.title), "of a chain the one that begins it is named, also after a code in the console", made);
    await press("#saved-done");
    await closed();

    if (!how.touch) {
      // ---- without the clock's answer ----
      await page.route("**/api/overview", function () { /* never answered */ });
      await open("restart");
      var before = Date.now();
      made = await save();
      say(made.lines[0].join() === await words("ui.saved.timed") && Date.now() - before < 12000, "when the server does not say when it runs next, the panel does without", [made, Date.now() - before]);
      await page.unroute("**/api/overview");
      await page.keyboard.press("Escape");
      await closed();
      await happens("mode/ok");

      // ---- the keyboard alone ----
      await page.evaluate(function () { document.querySelector('#detail [data-start="link"]').focus(); });
      var ring = await page.evaluate(function () { var style = getComputedStyle(document.activeElement); return style.outlineStyle !== "none" && parseFloat(style.outlineWidth) > 0 || style.boxShadow !== "none"; });
      await page.keyboard.press("Enter");
      await questions();
      say(ring && await focus() === "preset-in-name", "with the keyboard the job is seen to have the focus, and its first question takes it", await focus());
      await page.keyboard.press("Escape");
      await closed();
      say(await focus() === "link", "and Escape gives it back", await focus());

      // ---- the other language, while it is shown ----
      await page.evaluate(function (other) { return setLocale(other); }, vi ? "en" : "vi");
      await page.waitForFunction(function (title) { return (document.querySelector("#detail > .start h2") || {}).textContent === title; }, vi ? "What do you want to do next?" : "Bạn muốn làm gì tiếp?");
      bad = await faults("#detail > .start");
      say(!bad.length, "the other language takes its place and fits", bad);
      await page.evaluate(function (own) { return setLocale(own); }, how.locale);

      // ---- somebody who may only look ----
      var viewer = await context.newPage();
      await viewer.goto(base + "/dev-login?role=viewer");
      await viewer.waitForSelector("#ov-players");
      var none = await viewer.locator(".start").count();
      await viewer.click('.tab[data-kind="commands"]');
      await viewer.waitForSelector("#detail > .detail-empty");
      say(none === 0 && await viewer.locator(".start").count() === 0 && (await viewer.locator("#detail > .detail-empty").innerText()).length > 20, "somebody who may only look is not asked, and reads what the area is for", await viewer.locator("#detail").innerText());
      await viewer.close();
    }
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
  var port = 21700 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nStart page browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
