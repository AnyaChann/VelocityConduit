"use strict";

// Small details browser acceptance (optional tool, like web-many-acceptance.cjs): drives the real Weditor page in a real Chromium against
// the dev mock server. Covers M44d: every page is written in six sizes of letters and its controls have the heights of the design; an
// action keeps what is typed without a button, and every change can be taken back and put back (buttons, Ctrl+Z, Ctrl+Y); the list marks
// what has unsaved changes; on a phone everything small can be pressed; a dry run supposes what it cannot work out; the seconds of a
// title; the way to the game's own pictures. On a laptop and on a phone, in both languages and themes.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When playwright is missing
// it prints SKIP and exits 0, so the Java-only path never fails. VC_ACCEPTANCE_DIR keeps pictures.

var path = require("path"), fs = require("fs"), cp = require("child_process"), http = require("http");

function skip(reason) { console.log("SKIP Small details browser acceptance: " + reason); process.exit(0); }
var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", ".."), pictures = process.env.VC_ACCEPTANCE_DIR || null, results = [];
if (pictures) fs.mkdirSync(pictures, { recursive: true });
function check(ok, name, extra) { results.push(!!ok); console.log((ok ? "PASS " : "FAIL ") + name + (extra !== undefined && !ok ? "  -> " + JSON.stringify(extra) : "")); }

function startServer(port) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore" });
  process.on("exit", function () { try { server.kill(); } catch (e) { /* already gone */ } });
  return new Promise(function (resolve, reject) {
    (function wait(left) {
      http.get("http://localhost:" + port + "/", function (res) { res.resume(); resolve(server); }).on("error", function () { if (left <= 0) reject(new Error("the mock server did not start")); else setTimeout(function () { wait(left - 1); }, 250); });
    })(40);
  });
}

// Letters and controls that are not as the design has them: [what, size]. What the game itself writes has the game's own sizes
function odd(phone) {
  var out = [], letters = [12, 13, 14, 16, 20, 28], probe = document.createElement("div"), heights;
  probe.style.cssText = "position:absolute;visibility:hidden"; document.body.appendChild(probe);
  heights = ["--control-h", "--control-h-sm", "--control-h-xs"].map(function (name) { probe.style.height = "var(" + name + ")"; return probe.getBoundingClientRect().height; });
  probe.remove();
  function name(e) { return (e.id ? "#" + e.id : "") + "." + String(e.getAttribute("class") || e.tagName).split(" ").slice(0, 3).join("."); }
  document.querySelectorAll("body *").forEach(function (e) {
    if (!e.getClientRects().length || e.closest("svg, .game-screen, .gs-screen, .game-canvas") || getComputedStyle(e).visibility === "hidden") return;
    var size = parseFloat(getComputedStyle(e).fontSize);
    if (Array.prototype.some.call(e.childNodes, function (one) { return one.nodeType === 3 && one.data.trim(); }) && size && !letters.some(function (one) { return Math.abs(one - size) < .51; })) out.push([name(e), size]);
    // the search over a list is as high as its row, and the signs in a row of the list as small as the row
    if (!e.closest("#list, #query, #backups-file-query") && e.matches("button.btn-sm, button.primary, .page-tool, .icon-btn, select, input:not([type=checkbox]):not([type=radio]):not([type=color]):not([type=range]):not([type=file])")) {
      var high = e.getBoundingClientRect().height;
      if (high > 2 && !heights.some(function (one) { return Math.abs(one - high) < 1; })) out.push([name(e), high + " high"]);
    }
  });
  return out.filter(function (one, at) { return out.findIndex(function (other) { return other[0] === one[0] && other[1] === one[1]; }) === at; }).slice(0, 12);
}

async function run(id, base, how) {
  var vi = how.locale === "vi", browser = await playwright.chromium.launch(), errors = [];
  try {
    var context = await browser.newContext({ viewport: { width: how.width, height: how.height }, reducedMotion: "reduce", isMobile: !!how.touch, hasTouch: !!how.touch });
    await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale, how.theme]);
    var page = await context.newPage(), posts = [];
    page.setDefaultTimeout(8000);
    page.on("pageerror", function (e) { errors.push(String(e)); });
    page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
    page.on("request", function (one) { if (one.method() === "POST") posts.push(one.url().replace(/.*\/api\//, "")); });
    async function still() { await page.waitForLoadState("networkidle"); await page.waitForTimeout(150); }
    async function open(kind, name) { await page.evaluate(function (to) { navShowDefinitions(to[0], to[1]); }, [kind, name]); await page.waitForFunction(function (name) { return state.detail && state.detail.name === name && document.querySelector("#detail h2"); }, name); await still(); }
    async function picture(name) { if (pictures) await page.screenshot({ path: path.join(pictures, "details-" + id.replace(/\W/g, "-") + "-" + name + ".png") }); }
    async function press(where) { var one = page.locator(where).first(); await one.scrollIntoViewIfNeeded(); await (how.touch ? one.tap() : one.click()); await still(); }
    async function axe(name) {
      if (!axeSource) return;
      await page.evaluate(axeSource);
      var wrong = await page.evaluate(function () { return axe.run(document, { runOnly: ["wcag2a", "wcag2aa"] }).then(function (got) { return got.violations.map(function (one) { return one.id + " " + one.nodes.slice(0, 3).map(function (node) { return node.target; }).join(", "); }); }); });
      check(!wrong.length, id + ": axe finds nothing in " + name, wrong);
    }
    async function first() { return page.evaluate(function () { return document.querySelector("#action-block-1 .block-open").innerText.replace(/\s+/g, " "); }); }
    async function bar() { return page.evaluate(function () { var bar = document.getElementById("draft-bar"), undo = document.getElementById("draft-undo"), redo = document.getElementById("draft-redo"); return { words: bar ? bar.innerText.replace(/\s+/g, " ") : "", undo: !!undo && !undo.disabled, redo: !!redo && !redo.disabled, marked: Array.from(document.querySelectorAll("#list .row.has-draft")).map(function (row) { return row.dataset.name || row.textContent; }).length }; }); }

    await page.goto(base + "/dev-login"); await page.waitForSelector("#ov-players"); await still();

    // ---- the measures of every page ----
    var places = [["Overview", ""], ["the list", "navShowDefinitions('triggers')"], ["a trigger", "navShowDefinitions('triggers', 'on-first-join')"], ["an open action", "document.querySelector('#action-block-1 .block-open').click()"],
      ["the search for an action", "document.querySelector('#action-add .act-plus').click()"], ["Try it", "showDetailTab('try', true)"], ["its answer", "document.getElementById('dryrun-run').click()"], ["Recent runs", "showDetailTab('runs', true)"], ["Links", "showDetailTab('links', true)"],
      ["a command", "showDetailTab('does', true); navShowDefinitions('commands', 'broadcast')"], ["Configs", "showConfigs()"], ["Backups", "openBackups({})"], ["the Wiki", "showHelp()"], ["its reference", "openWikiPage('action-types')"], ["About", "showAbout()"], ["the presets", "navShowDefinitions('commands'); document.getElementById('preset-add').click()"]];
    for (var at = 0; at < places.length; at++) {
      if (places[at][1]) await page.evaluate(places[at][1]);
      await still(); await page.waitForTimeout(250);
      var strange = await page.evaluate(odd, !!how.touch);
      check(!strange.length, id + ": six sizes of letters, and the heights of the design: " + places[at][0], strange);
    }
    await page.reload(); await page.waitForFunction(function () { return window.state && state.items && state.items.length; }); await still();

    // ---- an action keeps what is typed ----
    await open("triggers", "on-join");
    var was = await first(), before = await bar();
    check(!before.undo && !before.redo && !before.marked, id + ": nothing to take back, and nothing marked, before the first change", before);
    await press("#action-block-1 .block-open");
    check(await page.locator("#action-block-1 .action-submit").count() === 1 && await page.locator("#action-block-1 .form-actions button:not(.action-move)").count() === 1, id + ": an action that is there has one button, to close it");
    await page.fill("#action-field-message", "One"); await page.keyboard.press("Tab"); await still(); await page.waitForTimeout(200);
    var now = await bar();
    check(/One/.test(await first()) && now.undo && !now.redo, id + ": what is typed is kept when the field is left", [await first(), now]);
    check(await page.locator("#action-field-message").count() === 1, id + ": and the action stays open");
    check(how.touch || now.marked === 1, id + ": the list marks what has unsaved changes", now.marked);
    posts.length = 0;
    await page.fill("#action-field-message", "Two"); await press("#action-block-1 .action-submit");
    check(/Two/.test(await first()) && !(await page.locator("#action-field-message").count()) && posts.filter(function (one) { return /actions$/.test(one); }).length === 1, id + ": the button keeps it too, once, and closes the action", [await first(), posts]);
    await picture("kept");
    await axe("a definition with unsaved changes");

    // ---- undo and redo ----
    await press("#draft-undo"); check(/One/.test(await first()), id + ": undo takes back the last change", await first());
    await press("#draft-undo"); now = await bar();
    check(await first() === was && !now.undo && now.redo && !now.marked, id + ": and the first one; then the definition is as it was saved, and no longer marked", [await first(), was, now]);
    check(await page.evaluate(function () { return state.draft && state.draft.changed === false; }), id + ": the page knows that nothing is unsaved");
    if (!how.touch) {
      await page.evaluate(function () { if (document.activeElement) document.activeElement.blur(); });
      await page.keyboard.press("Control+y"); await still(); check(/One/.test(await first()), id + ": Ctrl+Y puts it back", await first());
      await page.keyboard.press("Control+z"); await still(); check(await first() === was, id + ": Ctrl+Z takes it back", await first());
    }
    await press("#draft-redo"); check(/One/.test(await first()), id + ": redo puts it back", await first());
    if (!(await page.locator("#action-field-message").count())) await press("#action-block-1 .block-open");
    await page.fill("#action-field-message", ""); await page.keyboard.press("Tab"); await still();
    check(/One/.test(await first()) && await page.locator("#action-field-message").count() === 1, id + ": a field that has to be filled is not kept empty", await first());
    await page.fill("#action-field-message", "One"); await press("#action-block-1 .action-submit");

    // ---- the seconds of a title ----
    await press("#action-add .act-plus"); await page.fill(".pick-input", "title"); await page.keyboard.press("Enter"); await page.waitForSelector("#action-field-stay"); await still();
    var seconds = function () { return page.evaluate(function () { return Array.from(document.querySelectorAll(".field-seconds")).map(function (one) { return one.textContent.replace(/[^\d.,]/g, "").replace(",", "."); }); }); };
    check(JSON.stringify(await seconds()) === '["0.5","3.5","1"]', id + ": a title says how many seconds its ticks are, also of what is left at the default", await seconds());
    await page.fill("#action-field-stay", "45"); check((await seconds())[1] === "2.25", id + ": and follows what is typed", await seconds());
    await page.fill("#action-field-stay", "soon"); check((await seconds())[1] === "", id + ": what is no number has none", await seconds());
    await press("#action-add .form-actions button:not(.primary, .action-move)");

    // ---- suppose a condition is true ----
    await page.evaluate(function () {
      return api("/api/triggers/on-join/yaml").then(function (got) {
        var lines = ["on: join", "conditions:", "  - var: \"coins >= 5\"", "actions:", "  - type: message", "    message: one", "    if:", "      - var: \"vip = yes\"", "  - type: message", "    message: two"];
        return api("/api/triggers/on-join/yaml", { method: "POST", body: { stamp: got.stamp, yaml: "triggers:\n  on-join:\n" + lines.map(function (line) { return "    " + line; }).join("\n") + "\n" } });
      });
    });
    await page.reload(); await still(); await open("triggers", "on-join");
    await page.evaluate("showDetailTab('try', true)"); await still(); await press("#dryrun-run");
    var asks = function () { return page.evaluate(function () { return Array.from(document.querySelectorAll(".dryrun-suppose button")).map(function (one) { return one.getAttribute("aria-pressed"); }).join(" "); }); };
    var verdict = function () { return page.evaluate(function () { return document.querySelector(".dryrun-card").className.replace(/.*is-/, ""); }); };
    check(await verdict() === "unsure" && await asks() === "false false", id + ": a dry run asks about the condition that it cannot work out", [await verdict(), await asks()]);
    await press(".dryrun-suppose button:nth-child(1)");
    check(await verdict() === "pass" && await asks() === "true false false false", id + ": supposed to be true, the trigger runs, and the next question comes up", [await verdict(), await asks()]);
    check(how.touch || await page.evaluate(function () { return document.activeElement.getAttribute("aria-pressed") === "true"; }), id + ": the focus stays on the answer");
    await picture("suppose"); await axe("the answer of a dry run");
    await page.locator(".dryrun-suppose button").nth(3).click(); await still();
    check(await page.locator(".dryrun-refused").count() === 1, id + ": an action whose condition is supposed to be false is left out");
    await page.locator(".dryrun-suppose button").nth(1).click(); await still(); check(await verdict() === "fail", id + ": and so is the trigger", await verdict());
    await page.locator(".dryrun-suppose button").nth(1).click(); await still(); check(await verdict() === "unsure", id + ": pressed once more it is an open question again", await verdict());

    // ---- big enough for a finger ----
    if (how.touch) {
      for (var place of [["a definition", "showDetailTab('does', true)"], ["Configs", "showConfigs()"], ["Backups", "openBackups({})"]]) {
        await page.evaluate(place[1]); await still(); await page.waitForTimeout(250);
        var small = await page.evaluate(function () {
          return Array.from(document.querySelectorAll("button, summary, a.link")).filter(function (one) {
            var box = one.getBoundingClientRect();
            if (!box.width || box.width < 2 || getComputedStyle(one).visibility === "hidden" || one.closest(".offscreen")) return false;
            var more = getComputedStyle(one, "::after"), reach = more.content !== "none" && more.position === "absolute" ? Math.max(0, -parseFloat(more.top) || 0) + Math.max(0, -parseFloat(more.bottom) || 0) : 0;
            return box.height + reach < (one.matches(".does-view") ? 35 : 39); // the switch is close below those two
          }).map(function (one) { return (one.id || one.className) + " " + Math.round(one.getBoundingClientRect().height); }).slice(0, 8);
        });
        check(!small.length, id + ": everything in " + place[0] + " can be pressed with a finger", small);
      }
    }

    // ---- the game's own pictures ----
    await page.evaluate(function () { var host = document.createElement("div"); host.id = "probe"; document.querySelector("main").prepend(host); window.probeLeft = 0; host.appendChild(itemChooser({ take: function () {}, leave: function (go) { probeLeft++; host.remove(); go(); } }).node); });
    await page.waitForSelector("#mm-pictures");
    await page.evaluate("document.getElementById('mm-pictures').click()"); await page.waitForFunction(function () { return state.configsOpen && document.querySelector('.config-field[data-key="editor.look.game-pictures"]'); }); await page.waitForTimeout(300);
    check(await page.evaluate(function () { var box = document.querySelector('.config-field[data-key="editor.look.game-pictures"]').getBoundingClientRect(); return probeLeft === 1 && box.top >= 0 && box.bottom <= window.innerHeight; }), id + ": the search for an item leads to the switch for the game's own pictures");
    await page.evaluate(function () { showConfigs(); }); await page.waitForSelector(".integration-cell", { state: "attached" });
    var why = await page.evaluate(function () { return Array.from(document.querySelectorAll(".integration-cell")).map(function (one) { return one.textContent; }).join(" | "); });
    check(why.indexOf(how.locale === "vi" ? "Chưa cài; các trigger veloauth_auth_success sẽ không chạy" : "Not installed; veloauth_auth_success triggers will not run") >= 0, id + ": Configs say in the reader's language why a plugin is not connected", why);
    check(!errors.length, id + ": no errors in the page", errors.slice(0, 4));
  } catch (error) {
    check(false, id + ": ran to the end", String(error && error.message).split("\n").slice(0, 3).join(" "));
  } finally { await browser.close(); }
}

(async function () {
  var port = 41000 + process.pid % 2000;
  await Promise.all([startServer(port), startServer(port + 2500)]);
  await Promise.all([run("laptop", "http://localhost:" + port, { width: 1280, height: 860, locale: "en", theme: "light" }),
    run("phone", "http://localhost:" + (port + 2500), { width: 390, height: 844, locale: "vi", theme: "dark", touch: true })]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nSmall details browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})();
