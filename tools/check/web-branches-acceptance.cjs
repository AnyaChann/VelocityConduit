"use strict";

// M43d browser acceptance (optional tool, like web-parts-acceptance.cjs): drives the actions that hold lists of their own in the real
// Weditor page in a real Chromium against the dev mock server: a choice, a draw, a repeat and "for each player", at any depth; for whom
// an action is and when it is left out; the same branches in the preview, in "Try it" and in "Show me". At a laptop's 150% scale, on a
// phone and on a wide screen, in both languages and themes, and for somebody who may only look.
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_BRANCHES_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every step.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP M43 branches browser acceptance: " + reason); process.exit(0); }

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
var wanted = (process.env.VC_BRANCHES_RUNS || Object.keys(RUNS).join(",")).split(",");
var results = [];

function check(ok, name, extra) {
  results.push(!!ok);
  console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : ""));
}

function startServer(port) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, { VC_MOCK_PARTS: "1" }) });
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
  var page = await context.newPage(), errors = [], step = 0;
  page.setDefaultTimeout(8000);
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of 4\d\d/.test(m.text())) errors.push(m.text()); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : typeof extra === "string" ? extra : JSON.stringify(extra).slice(0, 700)); }

  // Nothing in the definition is cut, stands outside it, or shows the key of a text
  async function look(name, scan) {
    await page.waitForTimeout(120);
    var faults = await page.evaluate(function () {
      var out = [], detail = document.getElementById("detail"), box = detail.getBoundingClientRect();
      detail.querySelectorAll(".act-tree *, .dryrun-card *, .try-host *").forEach(function (e) {
        var style = getComputedStyle(e), r = e.getBoundingClientRect();
        if (r.width < 2 || style.visibility === "hidden" || style.opacity === "0" || e.closest("svg, .offscreen, [hidden]")) return;
        if (e.scrollWidth > e.clientWidth + 1 && e.clientWidth && style.display !== "inline" && style.textOverflow !== "ellipsis" && !e.matches("input, textarea, pre, .btn-label") && !e.closest(".trigger-condition-editor .gate-level") && !e.querySelector(".pick-items, .btn-label")) out.push("cut: " + e.tagName + "." + e.className + " " + e.scrollWidth + ">" + e.clientWidth);
        var builder = e.closest(".trigger-condition-editor"), block = e.closest(".trigger-condition-node-head");
        if (block && r.right > block.getBoundingClientRect().right + 1) out.push("out of its block: " + e.tagName + "." + e.className + " " + Math.round(r.right) + ">" + Math.round(block.getBoundingClientRect().right));
        if (builder && r.right > builder.getBoundingClientRect().right + (e.closest(".is-down") ? 7 : 12)) out.push("out of the builder: " + e.tagName + "." + e.className + " " + Math.round(r.right) + ">" + Math.round(builder.getBoundingClientRect().right));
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
  async function open(kind, name) {
    await page.evaluate(function (to) { navigateToDefinition(to[0], to[1]); }, [kind, name]);
    await page.waitForFunction(function (name) { return state.detail && state.detail.name === name && treeHere() && (state.kind !== "commands" || tree.parts); }, name);
    await page.waitForTimeout(150);
  }
  async function yaml(kind, name) { return page.evaluate(async function (of) { var body = await api("/api/" + of[0] + "/" + of[1] + "/yaml"); return String(body.draft || body.yaml || body.text || JSON.stringify(body)); }, [kind || "commands", name || "gift"]); }
  async function quiet() { await page.waitForFunction(function () { return !state.busy; }); await page.evaluate(function () { return tree.saving; }); await page.waitForTimeout(80); }
  async function written(what) { for (var left = 15, text; left--;) { text = await yaml(); if (what.test(text)) return true; await page.waitForTimeout(100); } console.log(text); return false; }
  async function confirmed() { await page.locator(".confirm-dialog .danger, .confirm-dialog .primary").first().click(); await page.waitForSelector(".confirm-dialog", { state: "detached" }); }
  // where a row or a branch is: the slot of its list as in the file, "actions.2.branches.1.actions"
  async function at(slot, number, list) { return "#" + await page.evaluate(function (to) { return to[2] ? branchId({ part: "", slot: to[0] }, to[1] - 1, to[2]) : placeId({ part: "", slot: to[0] }, to[1] - 1); }, [slot, number, list || null]); }
  async function heads(row) { return page.evaluate(function (row) { return Array.prototype.map.call(document.querySelectorAll(row + " > .ways > .way > .way-head > .way-open, " + row + " > .ways > .way > .way-open"), function (n) { return n.textContent.replace(/\s+/g, " ").trim(); }); }, row); }
  async function tool(where, icon, isRow) { // a tool of a branch or a row: on a narrow page it stands in a menu
    await page.evaluate(function (to) {
      var all = Array.prototype.slice.call(document.querySelector(to[0]).querySelectorAll(to[2] ? ":scope > .card-head button" : ":scope > .way-head button")), words = { up: 0, down: 1, copy: 2, remove: 3 }[to[1]];
      var tools = all.filter(function (b) { return b.closest(".block-controls"); });
      if (!tools[words]) throw new Error("no tool " + to[1] + " at " + to[0]);
      tools[words].click();
    }, [where, icon, !!isRow]);
  }
  async function choose(id, value) { await page.evaluate(function (to) { var s = document.getElementById(to[0]); s.value = to[1]; s.dispatchEvent(new Event("change", { bubbles: true })); }, [id, value]); }
  async function search(host, words) { await page.waitForSelector(host + " .pick-input"); await page.locator(host + " .pick-input").fill(words); await page.keyboard.press("Enter"); }
  var vi = how.locale === "vi";

  try {
    await page.goto(base + "/dev-login" + (how.viewer ? "?role=viewer" : "") + "#vc-workspace=" + encodeURIComponent('{"kind":"commands"}'));
    await page.waitForSelector("#list .row-name", { timeout: 10000 });
    if (how.font) await page.evaluate(function (font) { document.styleSheets[0].insertRule("* { font-family: " + font + " !important; }", 0); }, how.font);

    if (how.viewer) {
      await page.evaluate(function () { navigateToDefinition("commands", "gift"); });
      await page.waitForFunction(function () { return state.detail && state.detail.name === "gift" && /network\.vip/.test(document.getElementById("detail").textContent); });
      var still = await page.evaluate(function () { var d = document.getElementById("detail"); return { words: d.innerText, edits: d.querySelectorAll(".way-add, .act-plus, .block-controls button").length }; });
      say(/network\.vip/.test(still.words) && /90%/.test(still.words) && /Go to the lobby first/.test(still.words) && !still.edits, "somebody who may only look reads every branch and changes none", still);
      await look("only looking", true);
      throw null;
    }

    // ---- what is there
    await open("commands", "gift");
    var pick = await at("actions", 2), first = await at("actions", 2, "branches.1.actions"), draw = await at("actions.2.branches.1.actions", 2);
    var there = await page.evaluate(function (row) {
      var node = document.querySelector(row), ways = node.querySelectorAll(":scope > .ways > .way"), shares = node.querySelectorAll(".way-share > span");
      return { ways: ways.length, inside: ways[0] && ways[0].querySelectorAll(".way").length, numbers: Array.prototype.filter.call(node.querySelectorAll(".way .step"), function (n) { return n.offsetHeight; }).length, shares: Array.prototype.map.call(shares, function (n) { return n.style.width; }), words: node.innerText };
    }, pick);
    say(there.ways === 3 && there.inside === 2 && there.numbers === 0 && there.shares.join() === "90%,10%", "a branch for each of its lists, others inside them, and no number in a branch", there);
    say(/network\.vip/.test(there.words) && /lobby/.test(there.words) && /diamond/.test(there.words), "their conditions and what they do are said in words", there.words);
    var chips = await page.locator(await at("actions", 3) + " .act-chip").allInnerTexts();
    say(chips.length === 2, "for whom, and only if, stand at the end of a row that has them", chips);
    var line = await page.evaluate(function () { return { dots: document.querySelectorAll("#action-editor .way-dot").length, rings: document.querySelectorAll("#detail .wire-rings > *").length, lit: (document.querySelector("#detail .wire-lit") || { getAttribute: String }).getAttribute("d").split("M").length }; });
    say(line.dots >= 5 && line.lit > line.dots, "the line goes to every branch", line);
    await look("branches", true);

    // ---- the conditions of a branch
    await page.locator(first + " > .way-head > .way-open").click();
    await page.waitForSelector(first + " .way-set input");
    await page.locator(first + " .way-set input:not([type=hidden])").first().fill("network.gold");
    say(/network\.gold/.test(await page.locator(first + " > .way-head").innerText()), "while a condition is typed its words follow");
    await page.locator(first + " .way-set input:not([type=hidden])").first().blur();
    await quiet();
    say(await written(/permission: network\.gold/), "and it is saved as it is chosen");
    await look("a condition", true);
    await page.locator(first + " .way-set .way-done").click();

    // ---- another branch
    await page.locator(pick + " > .ways > .ways-foot .way-add").first().click();
    var third = await at("actions", 2, "branches.3.actions");
    await page.waitForSelector(third + " .way-set");
    await quiet();
    say((await heads(pick)).length === 4, "a new branch stands before the rest, with its conditions open", await heads(pick));
    var asks = await page.evaluate(function () { return document.activeElement === document.querySelector(".way-set .pick-input"); });
    say(asks, "the way to its first condition is open");
    await page.locator(third + ' .way-set .pick-item[data-id="server:yes"]').click();
    var value = page.locator(third + " .way-set input:not([type=hidden])").first();
    await value.fill("hub"); await value.blur();
    await quiet();
    say(await written(/server: hub|server: \[hub\]|- hub/), "its condition is in the file");
    await look("a new branch");
    await page.locator(third + " .way-set .way-done").click();

    // ---- an action in it, found by a word
    await page.locator(third + " .act-plus").first().click();
    await search(third, vi ? "tin nhan chat" : "chat message");
    await page.waitForSelector(third + " #action-field-message");
    await page.fill("#action-field-message", "<aqua>hello hub");
    await page.locator(third + " .action-submit").click();
    await quiet();
    var text = await yaml();
    say(text.indexOf("hello hub") > text.indexOf("hub") && await page.locator(third + " .blocks > .block").count() === 1, "an action goes into the branch it was added to", text);
    await page.locator(await at("actions.2.branches.3.actions", 1) + " .block-open").click();
    await page.waitForSelector("#action-field-message");
    say(await page.inputValue("#action-field-message") === "<aqua>hello hub", "and opens there again");
    await look("an action in a branch", true);
    await page.locator(third + " .act-form > .form-actions button").nth(1).click();
    await page.waitForSelector("#action-field-message", { state: "detached" });

    // ---- its tools
    await tool(third, "up"); await quiet();
    say(/hub/.test((await heads(pick))[1]), "a branch moves with everything in it", await heads(pick));
    await tool(await at("actions", 2, "branches.2.actions"), "copy"); await quiet();
    say((await heads(pick)).length === 5 && ((await yaml()).match(/hello hub/g) || []).length === 2, "is copied", await heads(pick));
    await tool(await at("actions", 2, "branches.3.actions"), "remove"); await confirmed(); await quiet();
    say((await heads(pick)).length === 4 && ((await yaml()).match(/hello hub/g) || []).length === 1, "and removed after asking", await heads(pick));

    // ---- how often each is drawn
    var rare = await at("actions.2.branches.1.actions", 2, "branches.2.actions");
    await page.locator(rare + " > .way-head > .way-open").click();
    await page.fill("#branch-weight", "3"); await page.locator("#branch-weight").blur(); await quiet();
    say((await heads(draw)).join() === "75%,25%", "a weight changes the share of every branch", await heads(draw));
    await look("how often", true);
    await page.locator(rare + " .way-set .way-done").click();

    // ---- the rest: taken out and put back
    await tool(await at("actions", 2, "else"), "up"); // it has one tool only
    await confirmed(); await quiet();
    say(!/else:/.test(await yaml()) && (await heads(pick)).length === 3, "what runs when no branch does can go", await yaml());
    await page.locator(pick + " > .ways > .ways-foot .way-add").nth(1).click();
    var rest = await at("actions", 2, "else");
    await search(rest, vi ? "tin nhan chat" : "chat message");
    await page.waitForSelector(rest + " #action-field-message");
    await page.fill("#action-field-message", "nothing for you");
    await page.locator(rest + " .action-submit").click(); await quiet();
    say(/else:[\s\S]*nothing for you/.test(await yaml()), "and comes back with its first action", await yaml());

    // ---- for whom, and only if
    var sound = await at("actions", 3);
    await page.locator(sound + " > .card-head > .block-open").click();
    await page.waitForSelector("#action-field-to", { state: "attached" });
    await choose("action-field-to-who", "server:");
    await page.fill("#action-field-to-name", "survival");
    await page.locator(sound + " .trigger-condition-tools > .gate-turn").first().click();
    say(await page.evaluate(function (row) { // the sign of a NOT is drawn in the block of what is turned round, before its words
      var head = document.querySelector(row + " .trigger-condition-node-head"), block = head.getBoundingClientRect(), words = head.querySelector(".not-sign + .select-control"), sign = document.querySelector(row + " .gate-sheet path.gate-not");
      if (!words || !sign) return false;
      var at = sign.getBoundingClientRect();
      return at.left > block.left && at.right < words.getBoundingClientRect().left && at.top > block.top && at.bottom < block.bottom;
    }, sound), "a condition of an action can be turned round, which shows in its block");
    var hangs = await page.evaluate(function (row) { // the line of the page leaves for the ring at their name, goes through them, and what comes out is back on it
      var editor = document.querySelector(row + " .act-if .trigger-condition-editor"), dot = document.querySelector(row + " .act-if-label > .way-dot").getBoundingClientRect(), circuit = editor._circuit, scale = devicePixelRatio, box = editor.getBoundingClientRect();
      if (!circuit) return "no circuit";
      var x = dot.left + dot.width / 2, page = document.getElementById("stages").wire, corner = page.svg.getBoundingClientRect(), rings = page.stops.map(function (ring) { return [corner.left + ring.x / wirePx.scale, corner.top + ring.y / wirePx.scale]; });
      function at(y) { return rings.some(function (ring) { return Math.abs(ring[0] - x) <= 1.5 && Math.abs(ring[1] - y) <= 1.5; }); }
      var step = document.querySelector(row + " .step").getBoundingClientRect(), lane = step.left + step.width / 2, low = box.top + circuit.out / scale, svg = document.querySelector("#stages > .wire"), home = svg.getBoundingClientRect(), size = svg.viewBox.baseVal.width ? home.width / svg.viewBox.baseVal.width : 1;
      var back = Array.from(svg.querySelectorAll("path")).some(function (path) { // one that is level at their foot, and turns down into the line there
        var marks = (path.getAttribute("d") || "").match(/-?[\d.]+/g) || [];
        for (var i = 0; i + 1 < marks.length; i += 2) { var px = home.left + marks[i] * size, py = home.top + marks[i + 1] * size; if (Math.abs(px - lane) <= 1.5 && py > low + 3 && py < low + 12) return true; }
        return false;
      });
      return [Math.abs(box.left + circuit.x / scale - x) <= 1.5, at(dot.top + dot.height / 2), back, !document.querySelector(row + " .gate-sheet .gate-wire")].join();
    }, sound);
    say(hangs === "true,true,true,true", "the line of the page goes through the conditions of an action, and what comes out of them is back on it", hangs);
    await look("only if not", true);
    await page.locator(sound + " .act-if-label + .field-control > .act-off").click();
    await page.waitForSelector(sound + " [data-more='if']");
    await look("for whom", true);
    await page.locator(sound + " .action-submit").click(); await quiet();
    text = await yaml();
    say(/to: ["']?server:survival/.test(text) && !/permission: network\.vip/.test(text.slice(text.indexOf("entity.player"))), "for a server by its name, and its condition is gone", text);
    chips = await page.locator(sound + " .act-chip").allInnerTexts();
    say(chips.length === 1 && /survival/.test(chips[0]), "the row says so", chips);

    // ---- where a command runs is said
    var shop = await at("actions.2.branches.1.actions.2.branches.2.actions", 2);
    await page.locator(shop + " .block-open").click();
    await page.waitForSelector("#action-field-server");
    await page.fill("#action-field-server", "lobby");
    await page.waitForFunction(function () { return document.querySelector(".act-server.is-ready"); });
    await page.fill("#action-field-server", "nowhere");
    await page.waitForFunction(function () { return document.querySelector(".act-server.is-absent"); });
    say(true, "whether the server that is named can run commands is told while it is typed");
    await look("a server", true);
    await page.locator(shop + " .act-form > .form-actions button").nth(1).click();
    if (await page.locator(".confirm-dialog").count()) await confirmed();

    // ---- a repeat that ends itself
    await page.locator("#action-editor > .blocks + .act-add, #action-editor .act-plus").last().click();
    await page.waitForSelector(".act-add .pick-input");
    await page.locator(".act-add .pick-input").fill(vi ? "lặp lại" : "repeat"); await page.keyboard.press("Enter");
    await page.waitForSelector("#action-field-times");
    await page.fill("#action-field-every", "2s");
    await page.locator(".action-submit").click(); await quiet();
    var each = await at("actions", 4, "actions");
    await page.waitForSelector(each);
    await page.locator(each + " .act-plus").first().click();
    await search(each, vi ? "dừng" : "stop");
    await page.waitForSelector(each + " .action-submit");
    await page.locator(each + " .action-submit").click(); await quiet();
    say(/type: repeat[\s\S]*every: 2s[\s\S]*type: stop\n/.test(await yaml()), "a repeat without an end holds what may stop it", await yaml());

    // ---- the preview below
    if (!await page.locator("#stage-preview .sim-way, #stage-preview .preview-sim-steps").count()) await page.evaluate(function () { var s = document.querySelector("#stage-preview summary, #stage-preview .stage-head"); if (s) s.click(); });
    await page.waitForTimeout(250);
    await look("the whole");

    // ---- trying it
    await page.evaluate(function () { document.getElementById("detail-tab-try").click(); });
    if (await page.locator(".confirm-dialog").count()) await page.locator(".confirm-dialog").locator("button").last().click();
    await page.waitForSelector("#dryrun-run");
    await page.locator("#dryrun-run").click();
    await page.waitForSelector(".dryrun-card .dryrun-branches");
    var tried = await page.evaluate(function () { return Array.prototype.map.call(document.querySelectorAll(".dryrun-body-lines > .dryrun-steps > li:nth-child(2) > .dryrun-called > .dryrun-branches > li > .dryrun-branch"), function (n) { return n.querySelector(".dryrun-mark").className.replace("dryrun-mark is-", "") + " " + n.innerText.replace(/\s+/g, " "); }); });
    say(tried.length === 1 && /^pass .*network\.gold/.test(tried[0]), "with every permission it goes the first way and says no more of the others", tried);
    await choose("dryrun-permissions-mode", "none").catch(function () {});
    await page.evaluate(function () { var s = document.querySelector("#dryrun-body select"); s.value = "none"; s.dispatchEvent(new Event("change", { bubbles: true })); });
    await page.locator("#dryrun-run").click();
    await page.waitForSelector(".dryrun-branch.is-off");
    tried = await page.evaluate(function () { return { marks: Array.prototype.map.call(document.querySelectorAll(".dryrun-branch > .dryrun-mark"), function (n) { return n.className.replace("dryrun-mark is-", ""); }), rows: document.querySelectorAll(".dryrun-branch.is-off + .dryrun-called").length }; });
    say(tried.marks.slice(0, 4).join() === "fail,unsure,unsure,plain" && !tried.rows, "without it that way is closed, and those nobody can tell stay open", tried);
    await look("trying it", true);

    // ---- looking at it
    await page.locator("#definition-show").click();
    await page.waitForSelector("#show-branch-0", { state: "attached" });
    var steps = function () { return page.locator(".show-steps li").count(); }, before = await steps();
    say(await page.evaluate(function () { return document.querySelectorAll("[id^='show-branch-']:not([id$='-control'])").length; }) === 2, "a field for each choice on the way");
    await choose("show-branch-0", "3");
    await page.waitForFunction(function () { return !document.getElementById("show-branch-1"); });
    say(await steps() !== before && await page.evaluate(function () { return document.getElementById("show-branch-0").value; }) === "3", "another branch is played, and the choices inside the first are gone", before + " -> " + await steps());
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-show.png") });
    await page.keyboard.press("Escape");
    await page.waitForSelector(".show-overlay", { state: "detached" }).catch(function () {});

    // ---- where no player is in play
    await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).catch(function () {}); });
    await page.evaluate(function () { state.draft = null; });
    await open("triggers", "countdown");
    await page.evaluate(function () { var b = document.getElementById("detail-tab-what") || document.querySelector("[role=tab]"); b.click(); });
    var person = await at("actions", 2, "actions");
    await page.waitForSelector(person);
    say(/network\.staff/.test(await page.locator(await at("actions", 2) + " > .card-head").innerText()), "for each of whom is said in its row");
    await page.locator("#action-editor .act-plus").last().click();
    await search("#action-editor", vi ? "tin nhan chat" : "chat message");
    await page.waitForSelector("#action-field-to", { state: "attached" });
    say(await page.inputValue("#action-field-to") === "everyone", "where no player is in play a message says for whom it is");
    await page.locator(".act-form > .form-actions button").nth(1).click();
    await page.locator(person + " .act-plus").first().click();
    await search(person, vi ? "tin nhan chat" : "chat message");
    await page.waitForSelector(person + " [data-more='to']");
    say(!await page.locator("#action-field-to").count(), "and inside it is for that player");
    await look("no player", true);
  } catch (e) {
    if (e) {
      if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
      say(false, "the run reached its end", String(e && e.message).split("\n").slice(0, 3).join(" ") + " " + String(e.stack).split("\n").filter(function (l) { return /web-branches/.test(l); })[0]);
    }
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
  console.log("\nM43 branches browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error("HARNESS ERROR", e); process.exit(2); });
