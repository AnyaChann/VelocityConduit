"use strict";

// Menu, dialog and sidebar creator browser acceptance (optional tool, like web-animation-acceptance.cjs): drives the real
// Weditor page in a real Chromium against the dev mock server. Covers M43f: one out of an example with the network's servers,
// items that are pulled, painted, copied and taken away, the search over every item with the oldest game, an item for older
// games, who sees it and what the others see, actions inside an item with a menu inside them, all parts of a dialog and a value
// that gets another name, the lines of a sidebar, undo and redo, the keys, an entry that is opened and kept as it was, a draft
// that refuses it, leaving without keeping it, the real game while it is made, the simulation of Show me and the dry run,
// and the game's own pictures of the items where they are wanted.
// At a laptop's 150% scale, on a phone, on a very small one and with a wide font, in both languages and themes.
//
// What a player really gets is for M43ScreensCheck and the trials with a real game. VC_WRITE=1 writes the examples of the
// creator to fixtures/screen-examples.json, which M43ScreensCheck reads with the plugin.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_SCREENS_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Menu creator browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true, moves: true, all: true },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark", moves: true, all: true, examples: true },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true, moves: true },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana" },
  wide: { width: 1280, height: 720, locale: "vi", theme: "dark", font: "Verdana, 'DejaVu Sans'" }
};
var wanted = (process.env.VC_SCREENS_RUNS || Object.keys(RUNS).join(",")).split(",");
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
  var server = await startServer(port, { VC_MOCK_PARTS: "1" });
  // a real scaled display, not only a larger device pixel ratio
  var browser = await playwright.chromium.launch({ args: how.scaled ? ["--force-device-scale-factor=1.5", "--window-size=" + (how.width + 16) + "," + (how.height + 140)] : [] });
  var context = await browser.newContext(Object.assign({ reducedMotion: how.moves ? "no-preference" : "reduce" }, how.scaled ? { viewport: null } : { viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch }));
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
  function focus() { return page.evaluate(function () { var a = document.activeElement; return a.id || a.className || a.tagName; }); }

  // what a person would see as broken in the panel, and what the accessibility rules find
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
        if (!r.width || style.visibility === "hidden" || e.clientWidth === 1 || e.closest("svg, .offscreen, .more-plus, .stage-detail, .anim-tabs, .mm-shelf, .mm-bar-tools, .mm-parts, .mm-versions") || ((innerWidth < 360 || e.closest(".loose-tree, .mm-parts, .act-chips")) && style.textOverflow === "ellipsis")) return; // the row of tabs scrolls, and beside a place its text only says which one it is
        if (r.right > box.right + 1 || r.left < box.left - 11) /* a flat button's text is in line with the page, not its frame */ out.push("outside: " + (e.className || e.tagName) + " in " + e.parentNode.className);
        if (!e.children.length && e.textContent && style.display !== "inline" && e.clientWidth && e.scrollWidth > e.clientWidth + 1) out.push("cut: " + e.textContent.slice(0, 40) + " (" + e.className + " " + e.scrollWidth + " in " + e.clientWidth + ")");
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
  async function hook(what) { return page.evaluate(function (what) { return fetch("/__mock/show/" + what).then(function (r) { return r.json(); }); }, what); }
  function words(key, params) { return page.evaluate(function (ask) { return t(ask[0], ask[1]); }, [key, params || {}]); }
  async function open(kind, name) {
    await page.evaluate(function (go) { navShowDefinitions(go[0], go[1]); state.revealSelection = true; loadList(); }, [kind, name]);
    await page.waitForFunction(function (name) { var h = document.querySelector("#detail h2"); return h && h.textContent === name && tree.alist; }, name);
    await page.waitForTimeout(150);
  }
  function source() { return page.evaluate(function () { return api("/api/commands/warp/yaml").then(function (got) { return got.yaml; }); }); }
  var top = ".mm-maker"; // the creator that is on top: the last one
  function makers() { return page.locator(".mm-maker").count(); }
  async function gone(many) { await page.waitForFunction(function (n) { return document.querySelectorAll(".mm-maker").length === n; }, many || 0); await page.waitForTimeout(150); }
  async function add(kind, words) { // through the search, as anybody does it
    var plus = page.locator("#action-add .act-plus").first();
    await plus.scrollIntoViewIfNeeded();
    if (how.touch) await plus.tap(); else await plus.click();
    await page.waitForSelector(".pick-input"); await page.fill(".pick-input", words); await page.waitForTimeout(120); await page.keyboard.press("Enter");
    await page.waitForSelector(".mm-" + kind); await page.waitForTimeout(250);
  }
  async function tap(selector, nth) { var one = page.locator(top).last().locator(selector).nth(nth || 0); await one.scrollIntoViewIfNeeded(); if (how.touch) await one.tap(); else await one.click(); await page.waitForTimeout(90); }
  async function write(id, text) { var field = page.locator(top).last().locator("#" + id); await field.fill(text); await field.dispatchEvent("change"); await page.waitForTimeout(60); }
  function slot(at) { return '[data-slot="' + at + '"]'; }
  function named(at) { return page.evaluate(function (at) { var all = document.querySelectorAll('.mm-maker [data-slot="' + at + '"]'); return all[all.length - 1].getAttribute("aria-label").replace(/^[^:]*: /, ""); }, at); }
  async function drawn() { return page.evaluate(function () { var c = document.querySelector(".mm-maker .game-canvas"), d = c.getContext("2d").getImageData(0, 0, c.width, c.height).data, n = 0; for (var i = 0; i < d.length; i += 16) n = (n * 31 + d[i] + 3 * d[i + 1] + 7 * d[i + 2]) % 1000000007; return n; }); }

  try {
  await page.goto(base + "/dev-login");
  await page.waitForFunction(function () { return window.state && state.session && !document.querySelector(".is-loading"); }).catch(function () { /* the next step says so */ });
  await page.waitForTimeout(400);
  if (how.examples) { // what the creator offers, for the plugin's own check
    var all = await page.evaluate(function () { return ["menu", "dialog", "sidebar"].reduce(function (list, kind) { return list.concat(screenStarts(kind, ["lobby", "survival", "skyblock"]).filter(function (one) { return !screenMissing(kind, one[1]); }).map(function (one) { return { name: kind + ": " + one[0], type: kind, fields: screenFields(kind, one[1], null) }; })); }, []); });
    all.push({ name: "menu: many servers", type: "menu", fields: await page.evaluate(function () { var names = []; for (var i = 1; i <= 20; i++) names.push("server-" + i); return screenFields("menu", screenStarts("menu", names)[0][1], null); }) });
    var file = path.join(root, "tools", "check", "fixtures", "screen-examples.json"), text = JSON.stringify(all, null, 1) + "\n";
    if (process.env.VC_WRITE) fs.writeFileSync(file, text);
    say(fs.existsSync(file) && fs.readFileSync(file, "utf8").replace(/\r/g, "") === text, "the examples are those that the plugin's check reads (VC_WRITE=1 writes them)", all.length);
  }
  await open("commands", "warp");

  // ---- a menu
  await add("menu", "menu");
  say(await page.locator(".mm-start").count() === 6, "a new menu begins with examples");
  say(/lobby|survival/i.test(await named(10)) || /lobby|survival/i.test(await named(13)), "the first one leads to the servers of this network", await named(10));
  await picture("menu-examples");
  var found = await faults(".mm-maker", true); say(!found.length, "the examples read well", found);
  await tap(".mm-start", 1);
  await tap(slot(10)); await picture("menu-item");
  found = await faults(".mm-maker", true); say(!found.length, "an item reads well", found);
  await write("mm-name", "<gold>House rules"); say((await named(10)) === "House rules", "its name", await named(10));
  await write("mm-amount", "%proxy_total_players%"); say(await page.locator("#mm-amount").inputValue() === "%proxy_total_players%", "an amount can be a value", await page.locator("#mm-amount").inputValue()); await tap("#mm-undo");
  await tap("#mm-undo"); say((await named(10)) !== "House rules", "undo", await named(10));
  await tap("#mm-redo"); say((await named(10)) === "House rules", "redo", await named(10));
  await tap("#mm-copy"); say((await named(11)) === "House rules" && (await named(10)) === "House rules", "copied to the next free slot", await named(11));
  await page.locator(slot(11)).last().focus(); await page.keyboard.press("Delete"); await page.waitForTimeout(100);
  say(/trống|empty/.test(await named(11)), "the Delete key takes it away", await named(11));
  say(await page.locator("#mm-find").count() === 1 && await page.locator(".mm-items .mm-pick").count() > 100, "an empty slot offers every item", await page.locator(".mm-items .mm-pick").count());
  // every item has a picture that fills some of its 32 x 32 dots, an unknown one too; only those that look the same in the game share one
  const icons = await page.evaluate(function (names) {
    const empty = [], looks = {};
    names.forEach(function (name) {
      const dots = GameItems.picture(name).getContext("2d").getImageData(0, 0, 32, 32).data; let n = 0;
      for (let i = 3; i < dots.length; i += 4) if (dots[i]) n++;
      if (n < 40) empty.push(name);
      looks[dots.join()] = 1;
    });
    return { all: names.length, empty: empty, looks: Object.keys(looks).length };
  }, require("./fixtures/game-items.json").items.map(function (one) { return one.split("@")[0]; }).concat("an_item_of_tomorrow", "constructor"));
  say(!icons.empty.length && icons.all > 1600 && icons.looks > icons.all * .9, "every item has a picture of its own", icons);
  await picture("menu-find"); found = await faults(".mm-maker", true); say(!found.length, "the search reads well", found);
  await page.fill("#mm-find", vi ? "kiếm sắt" : "iron sword"); await page.waitForTimeout(80);
  say(await page.locator(".mm-items .mm-pick").first().getAttribute("data-item") === "iron_sword", "found in one's own words");
  await page.fill("#mm-find", "copper golem statue"); await page.waitForTimeout(80);
  say(/1\.21\.9/.test(await page.locator(".mm-items .mm-pick").first().evaluate(function (one) { one.focus(); return document.querySelector(".mm-item-says").textContent; })), "since which game there is one", await page.locator(".mm-item-says").textContent());
  await tap(".mm-items .mm-pick"); await page.waitForTimeout(150);
  say(/1\.21\.9/.test(await page.locator(".mm-since").textContent()), "what older games see is said", await page.locator(".mm-since").textContent());
  await tap("#mm-instead"); await page.fill("#mm-find", "lightning rod"); await page.waitForTimeout(80); await tap(".mm-items .mm-pick"); await page.waitForTimeout(150);
  say(/Lightning Rod/.test(await page.locator(".mm-since").textContent()), "another item for them", await page.locator(".mm-since").textContent());
  await tap("#mm-change"); await page.evaluate(function () { var s = document.getElementById("mm-oldest"); s.value = "47"; s.dispatchEvent(new Event("change", { bubbles: true })); }); await page.fill("#mm-find", "copper golem"); await page.waitForTimeout(80);
  say(await page.locator(".mm-items .mm-pick").count() === 0, "for the oldest game only what it knows is offered");
  await page.evaluate(function () { var s = document.getElementById("mm-oldest"); s.value = "0"; s.dispatchEvent(new Event("change", { bubbles: true })); });
  await tap("#mm-back"); say(/Copper Golem/.test(await named(11)), "the item there was is kept", await named(11));

  // what it does
  await tap(slot(10)); await tap("#mm-tab-press"); await page.waitForTimeout(200);
  say(await page.locator(".loose-tree .block").count() === 1, "what a click does is there");
  await tap(".loose-tree .act-plus"); await page.fill(".loose-tree .pick-input", vi ? "tiêu đề" : "title"); await page.waitForTimeout(100); await page.keyboard.press("Enter"); await page.waitForTimeout(200);
  await picture("menu-action"); found = await faults(".mm-maker", true); say(!found.length, "an action inside reads well", found);
  await tap(".loose-tree .text-tool[data-tool=insert]"); say(/click/.test(await page.locator(".popover").last().textContent()), "how somebody clicked can be put into its text", await page.locator(".popover").last().textContent()); await page.keyboard.press("Escape");
  await page.locator(".loose-tree textarea").first().fill("<gold>Read them!"); await tap("#mm-tab-only"); await page.waitForTimeout(350);
  say(await page.locator("#mm-tab-only[aria-selected=true]").count() === 1, "what is being written goes in by itself");
  await tap("#mm-tab-press"); await page.waitForTimeout(250); say(await page.locator(".loose-tree .block").count() === 2, "and is there again", await page.locator(".loose-tree .block").count());
  await tap(".loose-tree .act-plus"); await page.fill(".loose-tree .pick-input", "menu"); await page.waitForTimeout(100); await page.keyboard.press("Enter"); await page.waitForTimeout(400);
  say(await makers() === 2, "a menu inside opens its own creator", await makers());
  await tap(".mm-start", 4); await tap("#mm-done"); await gone(1); await page.waitForTimeout(200);
  say(await page.locator(".loose-tree .block").count() >= 3, "and comes back into the item", await page.locator(".loose-tree .block").count());
  // who sees it
  await tap("#mm-tab-only");
  await page.locator(".anim-panel .trigger-condition-actions button").first().click(); await page.waitForTimeout(150);
  await page.fill(".anim-panel .trigger-condition-editor .pick-input", "server"); await page.locator('.anim-panel .trigger-condition-editor .pick-item[data-id="server:yes"]').click(); await page.waitForTimeout(150);
  await page.locator(".anim-panel .trigger-condition-node input[type=text]").first().fill("lobby"); await page.locator(".anim-panel .trigger-condition-node input[type=text]").first().dispatchEvent("change"); await page.waitForTimeout(650);
  await picture("menu-only"); found = await faults(".mm-maker", true); say(!found.length, "who sees it reads well", found);
  say(await page.locator("#mm-other-item").count() === 1, "what the others see is asked then");
  await page.locator("#mm-other-item").click(); await page.waitForTimeout(150);
  say(await page.locator(".mm-versions .mm-chip").count() === 2, "two items in one slot", await page.locator(".mm-versions .mm-chip").count());

  // laid by hand
  await page.locator('[data-shelf="gray_stained_glass_pane"]').click(); await tap(slot(0)); await tap(slot(1)); await page.locator('[data-shelf="gray_stained_glass_pane"]').click();
  say(/Glass Pane/.test(await named(0)) && /Glass Pane/.test(await named(1)), "painted with an item of the shelf", await named(0));
  await tap("#mm-edge"); say(/Glass Pane/.test(await named(26)) && /trống|empty/.test(await named(12 + 2)) === false, "a border all around", await named(26));
  await tap("#mm-tab-menu"); await tap("#mm-rows-more").catch(function () { return page.locator("#mm-rows").evaluate(function (n) { var b = n.parentNode.querySelectorAll("button"); b[b.length - 1].click(); }); }); await page.waitForTimeout(120);
  say(await page.locator(".mm-over [data-slot]").count() === 36 && /Glass Pane/.test(await named(35)) && /trống|empty/.test(await named(22)), "a row more takes the border along", [await page.locator(".mm-over [data-slot]").count(), await named(35), await named(22)]);
  if (!how.touch) {
    var a = await page.locator(slot(14)).boundingBox(), b = await page.locator(slot(24)).boundingBox(), was = await named(14);
    await page.mouse.move(a.x + a.width / 2, a.y + a.height / 2); await page.mouse.down(); await page.mouse.move(b.x + 4, b.y + 4, { steps: 6 }); await page.mouse.move(b.x + b.width / 2, b.y + b.height / 2, { steps: 3 }); await page.mouse.up(); await page.waitForTimeout(150);
    say((await named(24)) === was && /trống|empty/.test(await named(14)), "pulled to another slot", [was, await named(24)]);
    await tap("#mm-try"); await tap(slot(10)); say(/,/.test(await page.locator(".mm-said").textContent()), "tried out: what a click would do", await page.locator(".mm-said").textContent()); await tap("#mm-try");
  }
  await picture("menu-done");
  await tap("#mm-done"); await gone();
  var yaml = await source();
  say(/slot: border/.test(yaml) && /copper_golem_statue, lightning_rod/.test(yaml) && /rows: "?4/.test(yaml) && /server: "?lobby/.test(yaml), "it stands in the draft", yaml.slice(0, 900));
  say(await page.locator("#stages .act-tree .way-head").count() >= 3, "its clicks are branches in the list");
  found = await faults("#stages", true); say(!found.length, "the list reads well", found);
  await picture("list");

  // opened and kept as it was
  await page.evaluate(function () { var items = itemsAt(mainPlace()); screenOpen("menu", items, items.findIndex(function (one) { return one.type === "menu"; }), mainPlace(), 1); });
  await page.waitForSelector(top); await page.waitForTimeout(200);
  say(await page.locator("#mm-tab-press[aria-selected=true]").count() === 1, "opened at the item of a branch");
  await tap("#mm-done"); await gone(); say(await source() === yaml, "an entry that is opened and kept is written as before");

  // left without keeping it; a draft that refuses it
  await add("menu", "menu"); await tap(".mm-start", 2); await page.keyboard.press("Escape"); await page.waitForTimeout(150);
  say(await page.locator(".confirm-dialog.is-danger, .confirm-overlay, [role=alertdialog]").count() >= 1, "leaving asks once something was made");
  await page.keyboard.press("Escape"); await page.waitForTimeout(150); say(await makers() === 1, "and stays");
  await page.evaluate(function () { window.keptApi = api; api = function (at, what) { return /\/actions$/.test(at) ? Promise.reject({ status: 400, message: "no room" }) : keptApi(at, what); }; });
  await tap("#mm-done"); await page.waitForTimeout(250);
  say(await makers() === 1 && /no room/.test(await page.locator(top).textContent()), "what is refused stays open and says why");
  await page.evaluate(function () { api = keptApi; }); await tap("#mm-done"); await gone();

  // ---- a dialog
  await add("dialog", vi ? "hộp thoại" : "dialog"); await tap(".mm-start", 5);
  for (var kind of ["field", "switch", "range", "choice"]) { await tap("#mm-add-" + kind); found = await faults(".mm-maker", kind === "choice"); say(!found.length, "a part reads well: " + kind, found); await picture("dialog-" + kind); }
  say(await page.locator(".mm-parts [data-chip]").count() === 6, "every kind of part", await page.locator(".mm-parts [data-chip]").count());
  await tap('[data-chip="5"]'); await page.waitForTimeout(150);
  await tap(".loose-tree .act-plus"); await page.fill(".loose-tree .pick-input", vi ? "tin nhắn chat" : "chat message"); await page.waitForTimeout(100); await page.keyboard.press("Enter"); await page.waitForTimeout(200);
  await page.locator(".loose-tree textarea").first().fill("Hello %name%"); await tap('[data-chip="1"]'); await page.waitForTimeout(350);
  await write("mm-value", "who are you"); say(await page.locator("#mm-value").inputValue() === "name", "a name that cannot be is not taken", await page.locator("#mm-value").inputValue());
  await write("mm-value", "who"); await tap("#mm-right"); await picture("dialog"); await tap("#mm-done"); await gone();
  yaml = await source(); say(/field: who/.test(yaml) && /Hello %who%/.test(yaml) && /switch: agree/.test(yaml) && yaml.indexOf("switch: agree") < yaml.indexOf("field: who"), "a value with another name is called so in the buttons too, and a part is moved", yaml.slice(yaml.indexOf("type: dialog"), yaml.indexOf("type: dialog") + 900));

  // ---- the sidebar
  await add("sidebar", vi ? "bảng bên phải" : "sidebar"); await tap(".mm-start", 0);
  var before = await drawn(); await tap('[data-line="ping"]'); say(await drawn() !== before && /player_ping%[^]*player_ping/.test(await page.locator("#mm-lines").inputValue()), "a line that is often wanted is put in");
  await tap("#mm-tab-when"); found = await faults(".mm-maker", true); say(!found.length, "when and who reads well", found); await picture("sidebar");
  await page.locator("#mm-stay-while").click(); await page.waitForTimeout(120); await tap("#mm-done"); await gone();
  yaml = await source(); say(/type: sidebar/.test(yaml) && /duration: "?30s/.test(yaml), "for a while only", yaml.slice(yaml.indexOf("type: sidebar"), yaml.indexOf("type: sidebar") + 300));

  // ---- in the real game while it is made
  if (how.all) {
    await page.request.get(base + "/__mock/show/calls");
    await page.evaluate(function () { var items = itemsAt(mainPlace()); screenOpen("sidebar", items, items.findIndex(function (one) { return one.type === "sidebar"; }), mainPlace()); });
    await page.waitForSelector(top); await page.waitForTimeout(300); await tap("#mm-live"); await page.waitForTimeout(700); await write("mm-title", "<red>News"); await page.waitForTimeout(700); await tap("#mm-cancel").catch(function () { }); await page.waitForTimeout(150);
    await page.locator(".confirm-overlay button.danger, .confirm-dialog button.danger").first().click(); await gone(); await page.waitForTimeout(150);
    var calls = (await (await page.request.get(base + "/__mock/show/calls")).json()).calls;
    say(calls.filter(function (one) { return /^try 1/.test(one); }).length === 2 && /^stop/.test(calls[calls.length - 1]), "shown in the game, again after a change, and taken away in the end", calls);
    // the simulation and the dry run know it
    await page.click("#definition-show"); await page.waitForSelector("#show-overlay .game-canvas"); await page.waitForTimeout(500);
    say(/Menu/.test(await page.locator("#show-overlay .show-steps").textContent()) && await page.locator("#show-overlay .show-left-list li").count() >= 2, "Show me shows the menu and says what it leaves out", await page.locator("#show-overlay .anim-side").textContent());
    await page.locator("#show-overlay .show-steps button").nth(1).click(); await page.waitForTimeout(200); await picture("show"); found = await faults("#show-overlay .anim-dialog", true); say(!found.length, "Show me reads well", found);
    await page.keyboard.press("Escape"); await page.waitForTimeout(200);
  }
  // ---- the game's own pictures, where config.yaml wants them: the mock's sheet has a plain square for each item but the last
  const set = function (look) { return page.request.get(base + "/__mock/look?" + new URLSearchParams(look)); };
  const fixture = require("./fixtures/game-items.json").items.map(function (one) { return one.split("@")[0]; }), last = fixture[fixture.length - 1];
  const dot = function (at) { return page.evaluate(function (name) { return GameItems.picture(name).getContext("2d").getImageData(3, 3, 1, 1).data.join(); }, fixture[at]); };
  const whole = function () { return page.evaluate(function (name) { return GameItems.picture(name).toDataURL(); }, last); };
  await page.close(); page = await context.newPage(); page.setDefaultTimeout(8000); page.on("pageerror", function (e) { errors.push(String(e)); });
  let fetched = 0; page.on("request", function (r) { if (/game\/pictures/.test(r.url())) fetched++; });
  const enter = async function () { await page.goto(base + "/"); await page.waitForFunction(function () { return window.state && state.session && window.LOOK && !document.querySelector(".is-loading"); }); await page.waitForTimeout(300); };
  await enter(); const drawings = [await dot(0), await dot(300), await whole()];
  say(!fetched, "the game's pictures are not asked for where nobody wants them", fetched);
  await set({ pictures: "true", "pictures-state": "unread" }); await enter(); await press("#configs-tab");
  await page.waitForFunction(function () { return gamePictures.unread && document.querySelector(".pictures-state button:not(.hidden)"); });
  const often = fetched; for (let i = 0; i < 12; i++) await dot(20 + i);
  say(await dot(0) === drawings[0] && await dot(300) === drawings[1] && fetched === often, "a sheet the browser cannot read: the drawings stay, and it is not asked for again and again", [often, fetched, await page.locator(".pictures-state").textContent()]);
  await set({ pictures: "true", "pictures-state": "failed" }); await enter();
  const row = page.locator(".pictures-state"); await row.waitFor(); // the page comes back where it was
  await page.waitForFunction(function () { return /piston-meta/.test(document.querySelector(".pictures-state").textContent); });
  await row.scrollIntoViewIfNeeded(); await picture("pictures-failed");
  say(await dot(0) === drawings[0] && await row.locator("button").isVisible(), "what went wrong is said where it is switched on, and the drawings stay", await row.textContent());
  found = await faults(".pictures-state", true); say(!found.length, "the state reads well", found);
  await row.locator("button").scrollIntoViewIfNeeded(); await (how.touch ? row.locator("button").tap() : row.locator("button").click());
  await page.waitForFunction(function () { return !document.querySelector(".pictures-bar").classList.contains("hidden"); }); say(!await row.locator("button").isVisible(), "trying again shows how far it is");
  await page.waitForFunction(function () { return gamePictures.sheet; }, null, { timeout: 30000 });
  say(/26\.4\.1/.test(await row.textContent()) && !await row.locator(".pictures-bar").isVisible(), "and from which game they are", await row.textContent());
  say(await dot(0) === "0,0,200,255" && await dot(300) === "44,1,200,255", "every item has the picture of its name", [await dot(0), await dot(300)]);
  say(await whole() === drawings[2], "one that is not among them keeps its drawing");
  await open("commands", "warp"); await add("menu", "menu"); await tap(".mm-start", 1); await tap(slot(10)); await tap("#mm-change"); await picture("pictures-items");
  const shown = await page.evaluate(function () { return Array.from(document.querySelectorAll(".mm-items .mm-pick canvas")).slice(0, 40).map(function (c) { return c.getContext("2d").getImageData(c.width / 2, c.height / 2, 1, 1).data[2]; }); });
  say(shown.length === 40 && shown.every(function (blue) { return blue === 200; }), "the search shows them", shown);
  await page.evaluate(function () { applyLook(Object.assign({}, LOOK, { pictures: false })); });
  say(await dot(0) === drawings[0] && await dot(300) === drawings[1], "switched off, the drawings are back");
  } catch (e) {
    if (pictures) await page.screenshot({ path: path.join(pictures, id + "-stopped.png") }).catch(function () {});
    say(false, "the run reached its end", String(e && e.stack).split("\n").slice(0, 6).join(" "));
  }
  say(!errors.length, "no script errors", errors.join(" | "));
  await browser.close(); server.kill();
}

(async function () {
  try { await (await playwright.chromium.launch()).close(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var port = 23300 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nMenu creator browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
