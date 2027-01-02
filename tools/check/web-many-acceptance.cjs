"use strict";

// Many definitions browser acceptance (optional tool, like web-overview-acceptance.cjs): drives the real Weditor page in a real Chromium
// against the dev mock server with a thousand commands and a thousand triggers. Covers M44d: the list that is closed at first and has one
// group open at a time, by file, by event and by the first word of the names; what needs a look, is off or has not run, against the
// server's own answer; and Ctrl+K, which goes to any command, trigger, page, setting or article. On a laptop and on a phone, in both
// languages and themes; and with a few definitions, where the list is open as it was.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When playwright is missing
// it prints SKIP and exits 0, so the Java-only path never fails. VC_ACCEPTANCE_DIR keeps pictures.

var path = require("path"), fs = require("fs"), cp = require("child_process"), http = require("http");

function skip(reason) { console.log("SKIP Many definitions browser acceptance: " + reason); process.exit(0); }
var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", ".."), pictures = process.env.VC_ACCEPTANCE_DIR || null, results = [];
if (pictures) fs.mkdirSync(pictures, { recursive: true });
function check(ok, name, extra) { results.push(!!ok); console.log((ok ? "PASS " : "FAIL ") + name + (extra !== undefined && !ok ? "  -> " + JSON.stringify(extra) : "")); }

function startServer(port, env) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, env || {}) });
  process.on("exit", function () { try { server.kill(); } catch (e) { /* already gone */ } });
  return new Promise(function (resolve, reject) {
    (function wait(left) {
      http.get("http://localhost:" + port + "/", function (res) { res.resume(); resolve(server); }).on("error", function () { if (left <= 0) reject(new Error("the mock server did not start")); else setTimeout(function () { wait(left - 1); }, 150); });
    })(40);
  });
}

// What the list shows now
function seen() {
  var heads = Array.from(document.querySelectorAll("#list .explorer-file-toggle")), list = document.getElementById("list").getBoundingClientRect(), chosen = document.querySelector("#list .row.selected");
  function within(one) { var box = one.getBoundingClientRect(); return box.height > 0 && box.bottom > list.top - 1 && box.top < list.bottom + 1; }
  return { heads: heads.length, open: heads.filter(function (one) { return one.getAttribute("aria-expanded") === "true"; }).map(function (one) { return one.querySelector(".explorer-label").textContent; }),
    sum: heads.reduce(function (all, one) { return all + Number(one.querySelector(".explorer-count").textContent.replace(/\D/g, "")); }, 0), rows: document.querySelectorAll("#list .row").length, names: Array.from(document.querySelectorAll("#list .row")).map(function (one) { return one.dataset.name; }),
    count: document.getElementById("count").textContent, groups: document.querySelectorAll("#list .is-group").length, actions: document.querySelectorAll("#list .is-group .explorer-file-actions").length, selected: chosen && within(chosen) ? chosen.dataset.name : null, all: state.items.length, kind: state.kind };
}

async function run(id, base, how) {
  var many = how.many, vi = how.locale === "vi", browser = await playwright.chromium.launch(), errors = [];
  try {
    var context = await browser.newContext({ viewport: { width: how.width, height: how.height }, deviceScaleFactor: how.scale || 1, reducedMotion: how.moves ? "no-preference" : "reduce", isMobile: !!how.touch, hasTouch: !!how.touch });
    await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale, how.theme]);
    var page = await context.newPage();
    page.setDefaultTimeout(8000);
    page.on("pageerror", function (e) { errors.push(String(e)); });
    page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
    async function still() { await page.waitForLoadState("networkidle"); await page.waitForFunction(function () { return !document.querySelector("#list .skeleton, .is-sliding, .is-leaving"); }); await page.waitForTimeout(how.moves ? 450 : 120); }
    async function list(kind) { await page.evaluate(function (kind) { navShowDefinitions(kind); }, kind || "triggers"); await page.waitForFunction(function () { return state.items.length > 0 && document.querySelector("#list .explorer-file"); }); await still(); }
    async function picture(name) { if (pictures) await page.screenshot({ path: path.join(pictures, "many-" + id.replace(/\W/g, "-") + "-" + name + ".png") }); }
    async function axe(name, scope) {
      if (!axeSource) return;
      await page.evaluate(axeSource);
      var wrong = await page.evaluate(function (scope) { return axe.run(scope, { runOnly: ["wcag2a", "wcag2aa", "wcag21a", "wcag21aa"] }).then(function (got) { return got.violations.map(function (one) { return one.id + ": " + one.nodes[0].target; }); }); }, scope);
      check(!wrong.length, id + ": axe finds nothing in " + name, wrong);
    }
    var head = function (place) { return page.locator("#list .explorer-file-toggle").nth(place); };
    async function choose(item) { await page.click("#list-view"); await page.locator("#list-view-list .action-menu-item").nth(item).click(); await page.waitForFunction(function () { return !document.querySelector("#list-view-list"); }); await still(); }

    await page.goto(base + "/dev-login"); await page.waitForSelector("#ov-players"); await list();
    var got = await page.evaluate(seen), facts = await page.evaluate(function () { return api("/api/overview?span=30d"); });
    if (!many) {
      check(got.open.length === got.heads && got.rows === got.all && got.all < 200, id + ": a short list is open, as it always was", got);
      await head(0).click({ position: { x: 8, y: 12 } }); await still();
      var shut = await page.evaluate(seen);
      check(shut.open.length === got.heads - 1, id + ": one file is closed by itself, and the others stay open", shut.open);
      await page.reload(); await page.waitForSelector("#list .explorer-file"); await still();
      check((await page.evaluate(seen)).open.length === got.heads - 1, id + ": and stays closed after a reload");
    } else {
      check(got.all > 1000 && !got.open.length && !got.rows && got.heads > 20 && got.sum === got.all, id + ": of a thousand only the files are there at first", [got.all, got.open, got.rows, got.heads, got.sum]);
      // one at a time; what is pressed stays where it is
      await head(4).click(); await still();
      var one = await page.evaluate(seen);
      await page.evaluate(function () { if (explorerCanFold()) document.getElementById("list").scrollTop = 400; else window.scrollTo(0, 1000); }); await page.waitForTimeout(100);
      var before = await head(16).evaluate(function (node) { return node.getBoundingClientRect().top; });
      await head(16).click(); await still();
      var two = await page.evaluate(seen), after = await head(16).evaluate(function (node) { return node.getBoundingClientRect().top; });
      check(one.open.length === 1 && two.open.length === 1 && one.open[0] !== two.open[0] && two.rows > 0 && two.rows < 60, id + ": the file that is opened takes the place of the one that was open", [one.open, two.open]);
      check(Math.abs(after - before) < 2, id + ": what was pressed stays under the hand", [before, after]);
      await picture("open");
      await page.locator("#list .row").nth(1).click(); await page.waitForSelector("#detail h2"); await still();
      var name = await page.evaluate("state.selected");
      await page.reload(); await page.waitForFunction(function (name) { return state.selected === name && document.querySelector("#list .row.selected"); }, name); await still();
      got = await page.evaluate(seen);
      check(got.open.length === 1 && (how.touch || got.selected === name), id + ": after a reload the file of the open trigger is open, and the trigger is seen", [got.open, got.selected, name]);
      if (how.touch) { await page.click("#detail-back"); await still(); }
    }

    // ---- in groups ----
    await choose(1); got = await page.evaluate(seen);
    check(got.groups === got.heads && got.sum === got.all && !got.actions, id + ": by event every trigger is in one group, which is no file and offers nothing of one", [got.groups, got.sum, got.all, got.actions]);
    await choose(2); got = await page.evaluate(seen);
    check(got.groups === got.heads && got.sum === got.all, id + ": and so it is by the first word of the names", [got.groups, got.sum, got.all]);
    var other = await page.evaluate(function () { return [Array.from(document.querySelectorAll("#list .explorer-label")).pop().textContent, t("ui.arrange.otherNames")]; });
    check(other[0] === other[1], id + ": what shares its first word with nobody is in the last group", other);
    await picture("words");
    await list("commands"); got = await page.evaluate(seen);
    check(got.groups === got.heads && got.kind === "commands", id + ": the commands stand in the same way", [got.groups, got.heads]);
    await page.reload(); await page.waitForSelector("#list .explorer-file"); await still();
    check((await page.evaluate(seen)).groups > 0 && await page.evaluate("arrange.by") === "word", id + ": and it is remembered");
    await choose(0); await list(); got = await page.evaluate(seen);
    check(!got.groups && got.sum === got.all, id + ": by file again", [got.groups, got.sum]);

    // ---- only some of them ----
    var ran = {}, look = {}; facts.runs.triggers.forEach(function (one) { ran[one.name] = true; }); facts.findings.forEach(function (one) { if (one.kind === "triggers") look[one.name] = true; });
    var items = await page.evaluate(function () { return state.items.map(function (one) { return [one.name, !!one.enabled]; }); });
    var right = { look: items.filter(function (one) { return look[one[0]]; }), off: items.filter(function (one) { return !one[1]; }), quiet: items.filter(function (one) { return one[1] && !ran[one[0]]; }) }, place = { look: 4, off: 5, quiet: 6 };
    for (var only of ["look", "off", "quiet"]) {
      await choose(place[only]); got = await page.evaluate(seen);
      var number = Number((got.count.match(/[\d.,]+/) || ["0"])[0].replace(/\D/g, ""));
      check(got.sum === right[only].length && (right[only].length === 0 || number === right[only].length), id + ": only " + only + ": as many as the server says, and the foot says how many", [got.sum, right[only].length, got.count]);
      check(right[only].length > 100 ? got.open.length === 1 : got.open.length === got.heads, id + ": only " + only + ": " + (right[only].length > 100 ? "of too many the first file is open" : "all that was found is open"), [got.open.length, got.heads]);
      if (right[only].length && right[only].length <= 100) check(JSON.stringify(got.names.slice().sort()) === JSON.stringify(right[only].map(function (one) { return one[0]; }).sort()), id + ": only " + only + ": the right ones", got.names);
      if (!right[only].length) check(!!(await page.locator("#list .explorer-empty").count()), id + ": only " + only + ": that there are none is said");
    }
    await picture("quiet");
    // what is left out and opened from elsewhere is shown all the same
    var hidden = items.filter(function (one) { return !one[1]; })[0] || items.filter(function (one) { return ran[one[0]]; })[0];
    await page.evaluate(function (name) { navigateToDefinition("triggers", name); }, hidden[0]); await still();
    got = await page.evaluate(seen);
    check(await page.evaluate("arrange.only") === "all" && (how.touch || got.selected === hidden[0]), id + ": one that was left out is shown when it is opened from elsewhere", [hidden, got.selected]);
    if (how.touch) { await page.click("#detail-back"); await still(); }
    await choose(5); await page.click("#list-only-end"); await still();
    got = await page.evaluate(seen);
    check(got.sum === got.all && !(await page.locator("#list-only-end").count()), id + ": the way back to all of them stands under the list", [got.sum, got.all, got.count]);
    await page.click("#list-view"); await page.waitForFunction(function () { return /\(/.test(document.getElementById("list-only-look").textContent); });
    got = await page.locator("#list-view-list").evaluate(function (menu) { var box = menu.getBoundingClientRect(); return { left: box.left, right: box.right, wide: innerWidth, words: menu.innerText }; });
    check(got.left >= 0 && got.right <= got.wide, id + ": the menu is wholly on the screen", got);
    await axe("the menu of the list", "#list-view-list"); await picture("menu");
    await page.keyboard.press("Escape");

    // ---- Ctrl+K ----
    async function options() { return page.evaluate(function () { return Array.from(document.querySelectorAll("#jump-list [role=option]")).map(function (one) { return { name: one.querySelector(".jump-name").textContent, side: one.querySelector(".jump-side").textContent, chosen: one.getAttribute("aria-selected") === "true" }; }); }); }
    async function jump(words) { await page.keyboard.press("Control+k"); await page.waitForSelector("#jump-input"); await page.waitForFunction(function () { return jump.at > 0; }); if (words) { await page.fill("#jump-input", words); await page.waitForTimeout(60); } }
    await page.evaluate("showConfigs()"); await page.waitForSelector(".config-field"); await page.evaluate("document.getElementById('configs-find').focus()");
    await jump();
    got = await options();
    check(got.length >= 7 && got[0].chosen && await page.evaluate("document.activeElement.id") === "jump-input", id + ": Ctrl+K: what was opened lately and the pages, the field has the keyboard", got);
    check(got[0].name === hidden[0], id + ": what was opened last stands first", got[0]);
    await axe("the field that goes anywhere", ".jump-over"); await picture("jump");
    await page.keyboard.press("Escape"); await page.waitForTimeout(80);
    check(!(await page.locator(".jump-over").count()) && await page.evaluate("document.activeElement.id") === "configs-find", id + ": Escape closes it and gives the keyboard back");
    var target = many ? "bedwars-join-3" : "on-join";
    await jump(many ? "bed jo 3" : "on jo"); got = await options();
    check(got.length > 0 && got.length <= 50 && got.some(function (one) { return one.name === target; }) && got.filter(function (one) { return one.chosen; }).length === 1, id + ": some letters of each word are enough", got.slice(0, 4));
    await page.fill("#jump-input", target); await page.waitForTimeout(60); got = await options();
    for (var down = 0; down < got.findIndex(function (one, at) { return one.name === target && at >= 0 && (!many || at === 1); }); down++) await page.keyboard.press("ArrowDown");
    await page.keyboard.press("Enter"); await page.waitForFunction(function (name) { return state.detail && state.detail.name === name; }, target); await still();
    got = await page.evaluate(seen);
    check(await page.evaluate("!state.configsOpen") && got.kind === "triggers" && (how.touch || got.selected === target), id + ": from Configs to a trigger, which is seen in its list", [got.kind, got.selected]);
    await jump("/"); got = await options();
    check(got.length > 0 && await page.evaluate(function () { return jumpFind("/").rest.every(function (one) { return one.of === "commands"; }); }), id + ": a slash finds the commands only", got.slice(0, 3));
    await page.fill("#jump-input", "qqqqzz"); await page.waitForTimeout(60);
    check(!(await options()).length && (await page.locator("#jump-list").innerText()).length > 3, id + ": and it says when nothing fits");
    await page.fill("#jump-input", "keep-runs"); await page.keyboard.press("Enter");
    await page.waitForFunction(function () { return state.configsOpen && document.activeElement.closest('.config-field[data-key="state.keep-runs"]'); });
    got = await page.evaluate(function () { var box = document.activeElement.getBoundingClientRect(); return [box.top, box.bottom, innerHeight]; });
    check(got[0] > 50 && got[1] < got[2], id + ": to a setting by its name in the file: it is seen and has the keyboard", got);
    await jump(vi ? "chuoi" : "chains"); got = await options();
    var article = got.findIndex(function (one) { return one.side === "Wiki"; });
    check(article >= 0, id + ": the articles of the Wiki are found" + (vi ? ", without the accents" : ""), got.slice(0, 6));
    await page.locator("#jump-list [role=option]").nth(article).click(); await page.waitForSelector("#wiki-article h2");
    check(await page.evaluate("state.helpOpen && !state.configsOpen"), id + ": and one is opened with a click");
    await page.click("#jump-open"); await page.waitForSelector("#jump-input");
    check(true, id + ": the glass in the top bar does the same");
    await page.fill("#jump-input", vi ? "tong quan" : "overview"); await page.keyboard.press("Enter"); await page.waitForSelector("#ov-players");
    check(await page.evaluate("state.overviewOpen"), id + ": and a page");
    if (many) {
      await jump("a");
      got = await page.evaluate(function () { var from = performance.now(); for (var i = 0; i < 20; i++) jumpFind("a" + "eio"[i % 3]); return { took: (performance.now() - from) / 20, rows: document.querySelectorAll("#jump-list [role=option]").length, foot: document.querySelector(".jump-foot").textContent }; });
      check(got.rows === 50 && /50/.test(got.foot) && /\d{3}/.test(got.foot), id + ": of very many the first fifty, and how many there are", got);
      check(got.took < 300, id + ": a letter among two thousand names is answered at once", got.took);
      await page.keyboard.press("Escape");
    }
    got = await page.evaluate(function () { return [document.documentElement.scrollWidth, innerWidth]; });
    check(got[0] <= got[1], id + ": the page is not wider than the window", got);
    check(!errors.length, id + ": no script errors", errors.slice(0, 3));
  } catch (e) { check(false, id + ": ran to its end", String(e && e.stack || e).split("\n").slice(0, 4).join(" | ") + " " + errors.slice(0, 2)); }
  finally { await browser.close(); }
}

(async function () {
  var port = 20600 + Math.floor(Math.random() * 300), many = "http://localhost:" + port, few = "http://localhost:" + (port + 400);
  try { var probe = await playwright.chromium.launch(); await probe.close(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  await startServer(port, { VC_MOCK_MANY: "1" }); await startServer(port + 400);
  await Promise.all([
    run("a laptop, a thousand", many, { many: true, width: 1280, height: 760, scale: 1.5, locale: "vi", theme: "dark", moves: true }),
    run("a phone, a thousand", many, { many: true, width: 390, height: 800, scale: 2, locale: "en", theme: "light", touch: true }),
    run("a few", few, { many: false, width: 1600, height: 900, locale: "en", theme: "dark" })
  ]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nMany definitions browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})();
