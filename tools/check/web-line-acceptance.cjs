"use strict";

// One surface and one line, browser acceptance (optional tool, like web-show-acceptance.cjs): drives the real Weditor page
// in a real Chromium against the dev mock server. Covers M42: no part of a page is a box of its own, in both themes; the top
// bar is one row whose tools all have a name and whose clock moves nothing beside it; the line has its source at the clock and
// goes from there to the name, the open page, the open definition, the open page of the Wiki and an open search, and from the account through the switch and
// around the form's or the YAML's button, whichever is chosen, to the open tab and the small ring at the start of the row, from
// which hangs what the tab holds; its ring at the account stands still; it runs over no word and nothing that is pressed but its
// switch, and is on no other page; while an answer is waited for nothing of it is drawn elsewhere; nothing that is pressed lies
// under something else, nor what ends a change under a message; every pixel of the line is where it belongs, at the scales that
// displays have (line-pixels.cjs), and stays there however often the bar beside the list is pulled; its ring slides to another tab
// or page from either side, the line goes over from one view to the other with its ground, and in the list the light goes along
// the branches to what is opened; when a definition is turned on or off, or shown in its other view, the current runs from there to the last ring; its colours, the
// time in which it grows and whether it moves are as config.yaml has them (editor.look); what
// slides comes to its place though the page is scrolled meanwhile; a new colour runs out of the clock without a gap and leaves
// nothing behind; each press of the plus beside the clock sends a light along all that is lit, as many as there are presses; after
// signing in the page grows out of the name, each part when the line has come to it, and nobody waits for that; the contents of a
// Wiki page follow the reading. On screens from 320 to 1920 px, with a scrollbar and without, for a reader too, and with a wide
// font.
//
// How long something takes may be too long one time in ten, and what moves is looked at up to three times (timed.cjs). The places
// and the pixels are exact.
// Needs `playwright` (with a Chromium). Found through NODE_PATH or node_modules. When playwright is missing it prints SKIP
// and exits 0, so the Java-only path never fails. VC_LINE_PARTS=pages,bar,list,way,pixels,clock,grow,wiki,look runs only those, and
// VC_LINE_ONLY=<some words> of these only what has them in its name; VC_ACCEPTANCE_DIR keeps a picture of every page and size.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");
var pixels = require("./line-pixels.cjs");
var times = require("./timed.cjs");

function skip(reason) { console.log("SKIP Line browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });
var wanted = (process.env.VC_LINE_PARTS || "pages,bar,list,way,pixels,clock,grow,wiki,look").split(",");
var results = [], port = 23800 + Math.floor(Math.random() * 400), base = "http://localhost:" + port;

function tell(line, extra) { console.log(line + (extra === undefined ? "" : "  -> " + (typeof extra === "string" ? extra : JSON.stringify(extra)).slice(0, 900))); }
function check(ok, name, extra) { results.push(!!ok); tell((ok ? "PASS " : "FAIL ") + name, ok ? undefined : extra); }
var soon = times.soons(tell), glimpse = times.glimpses(tell, check); // the same for how long something takes, and for what is seen while it moves

function startServer() {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore", env: Object.assign({}, process.env, { VC_MOCK_ANIMATION: "1" }) });
  process.on("exit", function () { try { server.kill(); } catch (e) { /* already gone */ } });
  return new Promise(function (resolve, reject) {
    (function wait(left) {
      http.get(base + "/", function (res) { res.resume(); resolve(server); }).on("error", function () {
        if (left <= 0) reject(new Error("the mock server did not start")); else setTimeout(function () { wait(left - 1); }, 150);
      });
    })(40);
  });
}

// A browser at the scale of a real display. Without a graphics card Chromium paints only parts of a tile anew, and under load now
// and then over what another one has left in that memory: a page that is compared by its pixels is painted whole. bars: the window
// has a scrollbar, as it has on Windows; without a window Chromium hides it
function display(how) { return playwright.chromium.launch({ args: ["--force-device-scale-factor=" + how.scale, "--window-size=" + how.width + "," + how.height, "--disable-partial-raster"], ignoreDefaultArgs: how.bars ? ["--hide-scrollbars"] : [] }); }

// how: { width, height, locale, theme, role, font, moves, scale }. With a scale the browser itself runs at that one (see pixelsAt)
async function openPage(browser, how) {
  var small = how.width <= 820, size = how.scale ? { viewport: null } : { viewport: { width: how.width, height: how.height || 800 }, isMobile: small, hasTouch: small };
  var context = await browser.newContext(Object.assign({ reducedMotion: how.moves ? "no-preference" : "reduce" }, size));
  await context.addInitScript(function (set) {
    localStorage.setItem("vc-weditor-locale", set[0]);
    localStorage.setItem("vc-weditor-theme", set[1]);
    if (set[2]) addEventListener("DOMContentLoaded", function () { document.styleSheets[0].insertRule("* { font-family: " + set[2] + " !important; }", 0); });
  }, [how.locale || "vi", how.theme || "light", how.font || ""]);
  var page = await context.newPage();
  page.wrong = [];
  page.setDefaultTimeout(30000);
  page.on("pageerror", function (e) { page.wrong.push(String(e)); });
  await page.goto(base + "/dev-login" + (how.role ? "?role=" + how.role : ""));
  await page.waitForSelector("#ov-players");
  await page.waitForTimeout(200);
  return page;
}
async function rest(page) { // two frames: what is drawn after a change is there
  await page.evaluate(function () { return new Promise(function (done) { requestAnimationFrame(function () { requestAnimationFrame(function () { setTimeout(done, 30); }); }); }); });
}
async function opened(page, step) { // the next step is for what this one opens
  if (/navShowDefinitions\('\w+', /.test(step)) await until(page, "!!state.detail && state.detail.name === state.selected && !document.querySelector('#detail .skeleton')", 5000);
}
async function go(page, steps) {
  for (var step of [].concat(steps)) {
    await page.evaluate(step).catch(function (e) { if (!/Cannot read|is not/.test(String(e))) throw e; }); await page.waitForTimeout(120);
    await opened(page, step);
  }
  await page.waitForLoadState("networkidle").catch(function () {});
  await page.waitForTimeout(150);
  await rest(page);
}
function tab(id) { return "document.getElementById('" + id + "').click()"; }
function press(what) { return "document.querySelector(" + JSON.stringify(what) + ").click()"; }

var OPEN = "navShowDefinitions('triggers', 'on-join')", LIST_SEARCH = "#list-head .list-find", FILE_SEARCH = ".backups-columns .list-find", WIKI_SEARCH = "document.querySelector('#help-host .wiki-search input').focus()";
var PAGES = {
  overview: [tab("overview-tab")], configs: [tab("configs-tab")], backups: [tab("backups-tab"), "document.querySelector('.backup-file').click()"], wiki: [tab("help-tab")], about: ["document.getElementById('about-tab').click()"],
  start: ["navShowDefinitions('triggers')"], search: [press(LIST_SEARCH)], does: [OPEN], test: [OPEN, "showDetailTab('try', true)", "document.getElementById('dryrun-run').click()"],
  runs: [OPEN, "showDetailTab('runs', true)"], links: [OPEN, "showDetailTab('links', true)"], yaml: [OPEN, "showDetailTab('does', true); showDoesView(true, true)"],
  kept: ["showDoesView(false, true)", "state.recoveryOffer = { scope: recoveryScopeKey(), phase: 'offer', entry: { hosts: { form: { one: {}, two: {} } } } }; renderRecoveryBanner()"], // what was typed before the page was loaded again
  off: ["showDoesView(false, true); navShowDefinitions('triggers', 'welcome-kit')"], command: ["navShowDefinitions('commands', 'showcase')"], "a command's links": ["navShowDefinitions('commands', 'broadcast')", "showDetailTab('links', true)"],
  banners: [OPEN, "showDetailTab('does', true); dispatchEvent(new Event('offline'))", "tabs.peers = { one: Date.now() }; tabsPaint()"] // the last one: offline, and open in another tab, which move all of the page
};
var SIZES = [{ width: 1920 }, { width: 1280, theme: "dark" }, { width: 1000 }, { width: 820, theme: "dark" }, { width: 640 }, { width: 390, theme: "dark" }, { width: 320 }, { width: 844, height: 390 },
  { width: 1280, role: "viewer" }, { width: 390, role: "viewer", theme: "dark" }, { width: 1280, font: "Verdana, 'DejaVu Sans'", locale: "en" }, { width: 390, font: "Verdana, 'DejaVu Sans'", locale: "en" }];

// ---- what the page draws, measured inside the page ----
// The line belongs to the frame of the page and to what runs one after the other, a definition's parts and actions.
function lookAtLine() {
  var wrong = [], small = innerWidth <= 820, scale = devicePixelRatio, bar = document.querySelector(".topbar").getBoundingClientRect().bottom, back = document.getElementById("detail-back");
  // what is scrolled up is behind what stays at the upper end of the window, and what comes out from there is joined to it
  var under = !scrollY ? -Infinity : 1 + Math.max.apply(null, [0, bar].concat(Array.from(document.querySelectorAll(".net-banner, .session-banner, #detail-back")).filter(function (one) { return one.offsetHeight; }).map(function (one) { return one.getBoundingClientRect().bottom; })));
  function seen(node) { return !!node && node.isConnected && node.getClientRects().length > 0; }
  function all(what, within) { return Array.from((within || document).querySelectorAll(what)).filter(seen); }
  var LANES = ".overview, .about, #backups-body, #configs-host, .config-outline, .ln-tab"; // what hangs on the line of the page (js/lanes.js)
  var PLACES = ".topbar, .nav-rail, #list, #backups-groups, .list-head, .columns, #detail-back, #stages, #does-yaml, .wiki-nav, .wiki-search, .wiki-outline-body, #about-mark, .look-line, " + LANES;
  all(".wire").forEach(function (svg) { if (!svg.parentNode.matches(PLACES)) wrong.push("a line on a page that is one place: " + svg.parentNode.className); });

  // every way of every sheet, on the screen
  var lines = [];
  all(".topbar, .nav-rail, .list-head, #backups-groups, .columns, #detail-back, #stages, #does-yaml, .wiki-nav, .wiki-search, " + LANES).forEach(function (holder) {
    var sheet = holder.matches(LANES) ? holder.lanes : holder.wire;
    if (!sheet) return;
    placeWire(sheet, sheet.high);
    function place(at) { return [(at[0] + sheet.x) / scale, (at[1] + sheet.y) / scale]; }
    var plain = sheet.plain.getAttribute("d").split("M").filter(Boolean).map(function (way) { return way.split("L").map(function (at) { return at.trim().split(" ").map(Number); }); });
    sheet.svg.querySelectorAll("path").forEach(function (one) { if (/NaN|undefined|null|Infinity/.test(one.getAttribute("d"))) wrong.push("not a way: " + one.getAttribute("d").slice(0, 80)); });
    sheet.lits.concat(plain).filter(function (way) { return way.length > 1; }).forEach(function (way) {
      lines.push({ of: holder.id || holder.className, points: way.map(place) });
      way.slice(1).forEach(function (to, at) {
        var x = Math.abs(to[0] - way[at][0]), y = Math.abs(to[1] - way[at][1]);
        if (x > .02 && y > .02 && Math.abs(x - y) > .02) wrong.push("neither straight nor at 45°, in " + (holder.id || holder.className) + ": " + [way[at], to]);
      });
    });
    lines.push({ of: holder.id || holder.className, points: [], rings: sheet.stops.map(function (stop) { // the switch is as long as it is, a ring is round
      var at = place([stop.box ? (stop.box[0] + stop.box[2]) / 2 : stop.x, stop.y]), r = (stop.box ? stop.box[3] - stop.box[1] + wirePx.thick : stop.size) / 2 / scale;
      return { x: at[0], y: at[1], r: r, wide: stop.box ? r + (stop.box[2] - stop.box[0] - stop.box[3] + stop.box[1]) / 2 / scale : r, class: stop.class };
    }) });
  });
  // from the line of the top bar one gets to every other one, over the rings: none hangs loose or begins below a gap
  function apart(at, from, to) { var x = to[0] - from[0], y = to[1] - from[1], on = Math.max(0, Math.min(1, ((at[0] - from[0]) * x + (at[1] - from[1]) * y) / (x * x + y * y || 1))); return Math.hypot(at[0] - from[0] - on * x, at[1] - from[1] - on * y); }
  function meets(one, other) { return other.points.slice(1).some(function (to, i) { return one.points.some(function (at) { return apart(at, other.points[i], to) <= 2 + (one.r || 0); }); }); }
  var joined = [], loose = lines.reduce(function (all, one) { return all.concat(one.points.length ? one : [], (one.rings || []).map(function (ring) { return { of: one.of, points: [[ring.x, ring.y]], r: ring.r }; })); }, []);
  loose = loose.filter(function (one) { return !/topbar/.test(one.of) && !one.points.some(function (at) { return at[1] < under; }) || !joined.push(one); });
  for (var many = -1; many !== loose.length;) { many = loose.length; loose = loose.filter(function (one) { return !joined.some(function (other) { return meets(one, other) || meets(other, one); }) || !joined.push(one); }); }
  loose.forEach(function (one) { wrong.push("not joined to the line: " + one.of + " at " + one.points[0].map(Math.round)); });
  document.querySelectorAll("svg [clip-path]").forEach(function (one) { // Safari goes through a drawing in its order: what comes before the thing that clips it is not there at first
    var id = one.getAttribute("clip-path").replace(/^url\("?#|"?\)$/g, ""), clip = document.getElementById(id);
    if (!clip || !(clip.compareDocumentPosition(one) & Node.DOCUMENT_POSITION_FOLLOWING)) wrong.push("drawn before what clips it: " + id);
  });
  function ringsOf(name) { return lines.filter(function (one) { return one.rings && String(one.of).indexOf(name) >= 0; }).reduce(function (all, one) { return all.concat(one.rings); }, []); }
  function ringAt(node, rings, what, middle) { // a ring of these stands at the middle of it
    var box = node.getBoundingClientRect(), y = box.top + box.height / 2, x = box.left + box.width / 2;
    if (!rings.some(function (ring) { return (middle ? Math.abs(ring.x - x) : Math.abs(ring.y - y)) <= 1; })) wrong.push("no ring at " + what);
  }
  var nav = document.querySelector(".nav-rail"), marks = ringsOf("nav-rail");
  if (marks.length !== (small ? 0 : 1)) wrong.push("the menu has " + marks.length + " rings"); else if (!small) ringAt(nav.querySelector("button.active"), marks, "the open page");
  var open = all(".detail-tab.active")[0], kind = all(".backups-kind.active")[0], files = kind && kind.closest(".list-head"), row = open && open.closest(".detail-tabs-row").getBoundingClientRect();
  var mine = !open ? [] : ringsOf("columns").concat(ringsOf("stages"), ringsOf("does-yaml"), ringsOf("dryrun-body"), ringsOf("history-body"), ringsOf("links-host")).filter(function (ring) { return Math.abs(ring.y - row.bottom) < 3; }).sort(function (one, other) { return one.x - other.x; });
  if (open && mine.length !== 2) wrong.push(mine.length + " rings under the tabs"); // one at the open tab, and a small one where the row begins, whatever the tab holds
  else if (open) { ringAt(open, mine.slice(1), "the open tab", true); if (Math.abs(mine[0].x - row.left - 7) > 1 || mine[0].r >= mine[1].r) wrong.push(["no small ring where the row of the tabs begins", mine, row.left]); }
  var book = all(".wiki-nav-item.active")[0], beside = ringsOf("wiki-nav");
  if (beside.length !== (book && !small ? 1 : 0)) wrong.push("the list of the Wiki has " + beside.length + " rings"); else if (beside.length) ringAt(book, beside, "the open page of the Wiki");
  if (files) ringAt(files.hasAttribute("data-finding") ? files.querySelector(".list-end") : kind, ringsOf("list-head"), "the open kind of files, or at the cross of an open search", true);

  // over nothing that is pressed, but the switches that belong to it and the rows it leads to, and over no word
  lines.forEach(function (line) {
    line.points.slice(1).forEach(function (b, i) {
      var a = line.points[i], long = Math.hypot(b[0] - a[0], b[1] - a[1]);
      for (var far = 6; far < long - 6; far += 9) {
        var X = a[0] + (b[0] - a[0]) * far / long, Y = a[1] + (b[1] - a[1]) * far / long, top = Y > bar + 4 && Y < innerHeight - 70 && document.elementFromPoint(X, Y), one = top && top.closest("button, input, textarea, select, a, summary");
        if (!one || one.closest(".act-plus, .ln-run, .detail-head .switch, #detail-back")) continue;
        var box = one.getBoundingClientRect();
        if (X > box.left + 3 && X < box.right - 3 && Y > box.top + 1 && Y < box.bottom - 2) { wrong.push(line.of + " goes over " + (one.id || one.className)); return; }
      }
    });
  });
  var floor = small ? nav.getBoundingClientRect().top : Infinity, rings = lines.reduce(function (all, one) { // what stays while a page is scrolled lies over its rings, on a phone the menu too
    return all.concat((one.rings || []).filter(function (ring) { if (ring.y > floor) return false; var top = document.elementFromPoint(ring.x, ring.y), over = top && top.closest(".topbar, #detail-back, .nav-rail"); return top && (!over || over.className === one.of || over.id === one.of); }));
  }, []);
  all(".topbar, .nav-rail, .list-head, #detail, .backups-pane, .wiki-nav").forEach(function (part) {
    var words = document.createTreeWalker(part, NodeFilter.SHOW_TEXT), text;
    while ((text = words.nextNode())) {
      if (!text.data.trim() || !seen(text.parentElement) || text.parentElement.closest("svg, option, select, .offscreen, .step, .ln-knot, .session-identity") || getComputedStyle(text.parentElement).clip !== "auto") continue; // clipped away: only for a screen reader
      var range = document.createRange(), over = part.matches(".topbar"); range.selectNodeContents(text);
      Array.from(range.getClientRects()).forEach(function (box) { if (over || box.bottom > under + 4) rings.forEach(function (ring) { if (box.width > 1 && ring.x + ring.wide > box.left + .5 && ring.x - ring.wide < box.right && ring.y + ring.r > box.top + 3 && ring.y - ring.r < box.bottom - 3) wrong.push("a ring over \"" + text.data.trim().slice(0, 20) + "\""); }); });
    }
  });

  var rail = document.getElementById("stages"), times = [];
  if (seen(rail)) {
    var stages = all(":scope > .stage", rail), numbers = all(":is(#action-editor, #nested-steps) .blocks > * > .card-head > .step", rail), on = ringsOf("stages");
    if (on.length < stages.length + numbers.length) wrong.push(stages.length + " parts, " + numbers.length + " actions and " + on.length + " rings");
    stages.forEach(function (stage) { ringAt(stage.querySelector(".stage-kicker"), on, "a part"); });
    numbers.forEach(function (number) { var box = number.getBoundingClientRect(); if (!on.some(function (ring) { return Math.hypot(ring.x - box.left - ring.r, ring.y - box.top - box.height / 2) < 1; })) wrong.push("a number beside its ring: " + number.textContent); });
    var way = rail.wire.way, tabs = document.querySelector(".detail-tabs-row").getBoundingClientRect();
    if (Math.abs((way[0][1] + rail.wire.y + wirePx.half) / scale - tabs.bottom) > 1) wrong.push("the line of the parts does not begin at the tabs");
  }
  for (var i = 0; i < 9; i++) { var began = performance.now(); drawWires(); times.push(performance.now() - began); }
  if (document.documentElement.scrollWidth > innerWidth) wrong.push("the page scrolls sideways");
  return { wrong: Array.from(new Set(wrong)).slice(0, 6), stages: seen(rail), ms: Math.min.apply(null, times) }; // the quickest: other pages are looked at in the same moment
}
// A part of a page with a border all around it. What is typed in, pressed, laid over the page or written as code keeps its
// own, and so do a warning and the picture of a text as the game shows it.
function lookForBoxes() {
  var main = document.querySelector(".workspace-main"), wide = main.clientWidth, found = [];
  main.querySelectorAll("div, section, article, details, ul, ol, li, form, fieldset, p").forEach(function (node) {
    var box = node.getBoundingClientRect(), style = getComputedStyle(node);
    if (box.width < wide * .3 || box.height < 44 || node.closest(".popover, .confirm-overlay, [role=dialog], pre, .yaml-view, .draft-panel, .wiki-outline") || node.matches(".step, .event-chip, .config-banner, .recovery-banner, .field-linepreview")) return;
    var sides = ["Top", "Right", "Bottom", "Left"].filter(function (side) { return parseFloat(style["border" + side + "Width"]) > 0 && style["border" + side + "Style"] !== "none" && !/, 0\)$|transparent/.test(style["border" + side + "Color"]); });
    if (sides.length === 4 && style.borderImageSource === "none") found.push(node.className || node.tagName);
  });
  return Array.from(new Set(found)).slice(0, 8);
}

// What is pressed or typed in and lies under something else. Not what goes behind a bar that stays while the page or a list is
// scrolled, or is cut off by its list.
function lookForCovered() {
  var found = [];
  document.querySelectorAll(":is(.topbar, .workspace, .nav-rail) :is(button, a[href], input, textarea, summary, [role=button])").forEach(function (one) {
    var box = one.getBoundingClientRect(), seen = { left: Math.max(0, box.left), top: Math.max(0, box.top), right: Math.min(innerWidth, box.right), bottom: Math.min(innerHeight, box.bottom) };
    if (!one.getClientRects().length || !one.checkVisibility({ visibilityProperty: true }) || getComputedStyle(one).pointerEvents === "none" || one.matches(".list-find")) return; // the glass of an open search is part of it
    for (var node = one.parentElement; node && node !== document.body; node = node.parentElement) {
      var style = getComputedStyle(node), edge = node.getBoundingClientRect();
      if (style.overflowX !== "visible") { seen.left = Math.max(seen.left, edge.left); seen.right = Math.min(seen.right, edge.right); }
      if (style.overflowY !== "visible") { seen.top = Math.max(seen.top, edge.top); seen.bottom = Math.min(seen.bottom, edge.bottom); }
    }
    if (seen.right - seen.left < 12 || seen.bottom - seen.top < 12) return;
    var x = [seen.left + 5, (seen.left + seen.right) / 2, seen.right - 5], y = [seen.top + 5, (seen.top + seen.bottom) / 2, seen.bottom - 5];
    [[x[1], y[1]], [x[0], y[0]], [x[2], y[0]], [x[0], y[2]], [x[2], y[2]]].some(function (at) {
      var top = document.elementFromPoint(at[0], at[1]);
      if (!top || top.contains(one) || one.contains(top)) return false;
      for (var over = top; over && !over.contains(one); over = over.parentElement) if (/sticky|fixed/.test(getComputedStyle(over).position)) return false;
      return found.push((one.id || one.className || one.tagName) + " under " + (top.id || top.className || top.tagName));
    });
  });
  return Array.from(new Set(found)).slice(0, 8);
}

async function pagesAt(browser, how) {
  var id = how.width + (how.role ? " " + how.role : "") + (how.font ? " wide font" : ""), page = await openPage(browser, how), wrong = [], boxes = [], took = [], bare = [], covered = [];
  for (var name of Object.keys(PAGES)) {
    if (name === "kept" && how.role === "viewer") continue; // a reader types nothing
    await go(page, PAGES[name]);
    var got = await page.evaluate(lookAtLine);
    if (got.wrong.length) wrong.push([name, got.wrong]);
    if (got.stages !== (how.role !== "viewer" && /^(does|kept|off|command|banners)$/.test(name))) bare.push(name); // a reader has a plain summary
    took.push([name, Math.round(got.ms)]);
    var found = await page.evaluate(lookForBoxes);
    if (found.length) boxes.push([name, found]);
    var under = await page.evaluate(lookForCovered);
    if (under.length) covered.push([name, under]);
    if (pictures) await page.screenshot({ path: path.join(pictures, id.replace(/ /g, "-") + "-" + name.replace(/\W/g, "-") + ".png") });
  }
  check(!wrong.length, id + ": the line goes to what is open, in nobody's way, and is only in the frame and through a definition", wrong);
  check(!bare.length, id + ": the parts of a definition were there to look at, and nowhere else", bare);
  check(!boxes.length, id + ": no part of a page is a box of its own", boxes);
  check(!covered.length, id + ": nothing that is pressed lies under something else", covered);
  soon(times.most(took, function (one) { return one[1] < 100; }), id + ": drawing all of it again is quick", took);
  check(!page.wrong.length, id + ": no script errors", page.wrong);
  await page.context().close();
}

async function topBar(browser, how) {
  var page = await openPage(browser, how), id = how.width + " " + (how.locale || "vi");
  var bar = await page.evaluate(function () {
    var tools = Array.from(document.querySelectorAll(".topbar-tools button, .topbar-tools select")).filter(function (one) { return one.getClientRects().length && getComputedStyle(one).visibility !== "hidden" && !one.classList.contains("select-native-source"); });
    var middles = tools.map(function (one) { var box = one.getBoundingClientRect(); return box.top + box.height / 2; });
    return { high: document.querySelector(".topbar").offsetHeight, names: tools.map(function (one) { return (one.getAttribute("aria-label") || one.textContent).trim(); }), apart: Math.max.apply(null, middles) - Math.min.apply(null, middles), wide: document.documentElement.scrollWidth - innerWidth };
  });
  check(bar.high <= 60 && bar.apart < 3 && bar.wide <= 0 && bar.names.length >= 5, id + ": the top bar is one row", bar);
  check(bar.names.every(Boolean), id + ": each of its tools has a name", bar.names);
  var moved = await page.evaluate(function () {
    var time = document.getElementById("session-clock-time"), was = time.textContent;
    function places() { return Array.from(document.querySelectorAll(".topbar-tools > *")).filter(function (one) { return one.getClientRects().length; }).map(function (one) { return Math.round(one.getBoundingClientRect().left * 10) / 10; }).join(); }
    var all = ["10:00", "9:59", "1:11", "0:08"].map(function (words) { time.textContent = words; return places(); });
    time.textContent = was;
    return Array.from(new Set(all));
  });
  check(moved.length === 1, id + ": the clock moves nothing beside it, whatever it shows", moved);
  // the line goes up and around the clock, and has a mark only under a tool that is open; the name stands on it
  var around = await page.evaluate(function () {
    var bar = document.querySelector(".topbar"), wire = bar.wire, scale = devicePixelRatio, ways = wire.ways.around.map(function (at) { return [(at[0] + wire.x) / scale, (at[1] + wire.y) / scale]; }), face = document.querySelector(".session-clock-face").getBoundingClientRect();
    var next = document.querySelector(".locale-picker").getBoundingClientRect(), last = document.querySelector(".brand").getBoundingClientRect(), marks = [], low = bar.getBoundingClientRect().bottom;
    document.querySelectorAll(".topbar-tools :is(.theme-toggle, .select-trigger, .session-account)").forEach(function (one) { var mark = getComputedStyle(one, "::after"); if (one.getClientRects().length && mark.content !== "none" && mark.opacity !== "0") marks.push(one.id); });
    var wiki = document.getElementById("wiki-float-toggle");
    wiki.setAttribute("aria-pressed", "true"); var open = getComputedStyle(wiki, "::after").opacity; wiki.setAttribute("aria-pressed", "false");
    var brand = wire.brand, foot = brand.mark && brand.stand.getAttribute("d"), leg = brand.word && brand.wordInk.lastChild.getAttribute("d");
    return { eight: ways.length, feet: [ways[0][1], ways[7][1]].map(function (y) { return Math.abs(low - 1 - y); }), inside: face.left - ways[1][0] > 7 && ways[6][0] - face.right > 7 && face.top - ways[3][1] > 3 && ways[3][1] > 4, room: next.left - ways[7][0] > -1 && ways[0][0] >= last.left, marks: marks, open: open,
      foot: foot, leg: leg, name: document.querySelector(".brand-word").offsetWidth > 0 };
  });
  check(around.eight === 8 && Math.max.apply(null, around.feet) < 1 && around.inside && around.room, id + ": the line goes around the clock in one piece", around);
  check(!around.marks.length && around.open === "1", id + ": and it has a mark only under a tool that is open", around);
  check(!!around.foot && !!around.leg === around.name, id + ": the logo and the lettering stand on the line", around);
  // by the keyboard alone: every one of them is reached and seen, and the language is chosen
  await page.evaluate(function () { document.activeElement.blur(); document.querySelector(".brand").setAttribute("tabindex", "-1"); document.querySelector(".brand").focus(); });
  var reached = [];
  for (var i = 0; i < bar.names.length + 1; i++) {
    await page.keyboard.press("Tab");
    var now = await page.evaluate(function () { var a = document.activeElement, s = getComputedStyle(a), around = getComputedStyle(document.querySelector(".wire-focus")).opacity; return a.closest(".topbar-tools") ? { id: a.id, seen: s.outlineStyle !== "none" || s.boxShadow !== "none" || !!a.closest(".session-clock-host") && around === "1" } : null; });
    if (now) reached.push(now);
  }
  check(reached.length >= 5 && reached.every(function (one) { return one.seen; }), id + ": the keyboard reaches them, and one sees where it is", reached);
  await page.focus("#locale-select-control");
  await page.keyboard.press("Enter");
  await page.waitForSelector(".select-menu .select-option");
  await page.keyboard.press("ArrowUp");
  await page.keyboard.press("Enter");
  await page.waitForFunction(function (was) { return document.documentElement.lang !== was; }, how.locale || "vi").catch(function () {});
  var after = await page.evaluate(function () { return [document.documentElement.lang, document.getElementById("locale-code").textContent.toLowerCase()]; });
  check(after[0] !== (how.locale || "vi") && after[0] === after[1], id + ": the language is chosen without a mouse, and its letters stand there", after);
  check(!page.wrong.length, id + ": no script errors in the top bar", page.wrong);
  await page.context().close();
}

async function listLine(browser, width) {
  var page = await openPage(browser, { width: width, height: 900 });
  await go(page, "navShowDefinitions('commands', 'showcase')");
  if (width <= 820) await go(page, "document.querySelector('.explorer-pane').style.setProperty('display', 'block', 'important')");
  function lit() { return page.evaluate(function () { return document.getElementById("list").wire.live.length; }); }
  var open = await lit();
  await go(page, "document.getElementById('list').querySelector('.row.selected').closest('.explorer-file').querySelector('.explorer-toggle').click()");
  check(open === 2 && await lit() === 1, width + ": it is lit down to what is open, or to the file that holds it", open);
  if (width > 820) {
    await page.setViewportSize({ width: width, height: 520 });
    await rest(page);
    var row = await page.evaluate(function () { // opened from elsewhere, it is not left under the line at the foot
      var list = document.getElementById("list"), last = Array.from(list.querySelectorAll(".row")).pop();
      list.scrollTop = 0; revealInList(last.dataset.name);
      return { bottom: list.querySelector('.row[data-name="' + last.dataset.name + '"]').getBoundingClientRect().bottom, foot: list.getBoundingClientRect().bottom - 48 };
    });
    check(row.bottom <= row.foot + 1, width + ": a definition opened from elsewhere is brought into sight, above the foot of the list", row);
  }
  // an open search is a stop on the line, whether it was opened by a press or came back with its words
  await go(page, press(LIST_SEARCH));
  function search() { return page.evaluate(function () { var head = document.getElementById("list-head"), cross = head.querySelector(".list-end").getBoundingClientRect(), stop = head.wire.stops[0]; return { stops: head.wire.stops.length, off: stop ? Math.abs((stop.x + head.wire.x) / devicePixelRatio - cross.left - cross.width / 2) : null }; }); }
  var found = await search();
  await go(page, ["document.querySelector('#list-head input').value = 'a'; document.querySelector('#list-head input').dispatchEvent(new Event('input', { bubbles: true }))", "document.activeElement.blur()"]);
  var still = await search();
  await go(page, ["document.querySelector('#list-head input').focus()", "navShowDefinitions('triggers')"].concat(width > 820 ? [] : "document.querySelector('.explorer-pane').style.setProperty('display', 'block', 'important')"));
  var elsewhere = await search();
  await go(page, ["navShowDefinitions('commands')", press("#list-head .list-end")]);
  var closed = await search();
  check(found.stops === 1 && [found, still, elsewhere].every(function (one) { return one.stops === 1 && one.off <= 1; }) && !closed.stops, width + ": an open search has its ring under the cross that closes it, in the list of the triggers too, and gives it back", [found, still, elsewhere, closed]);
  var ms = await page.evaluate(function () {
    var one = state.items[0];
    state.items = Array.from({ length: 2000 }, function (_, i) { return Object.assign({}, one, { name: "c" + i, file: "commands/f" + Math.floor(i / 5) + ".yml" }); });
    state.selected = "c1990"; lastListSignature = null; renderList({ items: state.items, total: 2000 });
    var rows = Array.from(document.querySelectorAll("#list .row")), times = [];
    for (var i = 0; i < 14; i++) { var at = i % 2 ? 1990 : 3; rows.forEach(function (row, n) { row.classList.toggle("selected", n === at); }); var began = performance.now(); lightListWire(); if (i % 2) times.push(performance.now() - began); }
    return Math.min.apply(null, times); // the longest way, and the quickest of its runs: other pages are looked at in the same moment
  });
  soon(ms < 150, width + ": with 2,000 definitions another one is lit at once", ms);
  check(!page.wrong.length, width + ": no script errors in the list", page.wrong);
  await page.context().close();
}

// from the account down through the switch and around the view that is chosen, form or YAML, to the open tab, whatever is chosen,
// hidden or widened; the ring at the account stands still; and no branch hangs from the top bar that leads to nothing
async function wayThroughThePage(browser, how) {
  var page = await openPage(browser, { width: how.width, height: 700, role: how.role }), id = how.width + (how.role ? " " + how.role : ""), wrong = [], rings = [], small = [], off;
  async function ring() { rings.push(await page.evaluate("document.querySelector('.topbar').wire.last")); }
  async function whole(what) {
    await rest(page); await ring();
    var got = await page.evaluate(function () {
      var scale = devicePixelRatio, wire = document.querySelector(".columns").wire, box = function (node) { return node.getBoundingClientRect(); }, bad = [];
      if (!wire || !wire.way) return ["no line"];
      var way = wire.way.map(function (at) { return [(at[0] + wire.x) / scale, (at[1] + wire.y) / scale]; }), gate = box(document.querySelector(".detail-head :is(.switch-track, .detail-state-dot)")), views = document.querySelector(".does-views"), stop = [(wire.stop[0] + wire.x) / scale, (wire.stop[1] + wire.y) / scale], tab = box(document.querySelector(".detail-tab.active"));
      function through(what, name) { if (!way.some(function (at, i) { var from = way[i - 1]; return i && Math.abs(from[0] - at[0]) < .1 && Math.abs(at[0] - what.left - what.width / 2) < 4.5 && Math.min(from[1], at[1]) <= what.top + 1 && Math.max(from[1], at[1]) >= what.top + what.height / 2 - 1; })) bad.push("not through the " + name); }
      through(gate, "switch"); // straight down from the ring at the account, when that is over some part of it
      function around(view) { // close to it on both sides and over it; or where the two stand over the tabs, over it, beside it and under it
        var to = box(view), sides = ["left", "right", "top", "bottom"].filter(function (side) {
          var level = side === "top" || side === "bottom" ? 1 : 0, out = side === "left" || side === "top" ? -1 : 1, middle = level ? to.left + to.width / 2 : to.top + to.height / 2;
          return way.some(function (at, i) { var from = way[i - 1], far = (at[level] - to[side]) * out; return i && Math.abs(from[level] - at[level]) < .1 && far > 2 && far < 6 && (from[1 - level] - middle) * (at[1 - level] - middle) < 0; });
        }).join();
        return /^(left,right,top|left,top,bottom)$/.test(sides);
      }
      if (views && views.getClientRects().length) Array.from(views.children).forEach(function (view) { if (around(view) !== (view.getAttribute("aria-pressed") === "true")) bad.push(view.id + (around(view) ? " has the line around it" : " is chosen and the line does not go around it")); });
      if (Math.abs(stop[0] - tab.left - tab.width / 2) > 1 || stop[1] < tab.bottom - 3) bad.push(["no ring under the open tab", stop, tab.left, tab.right]);
      var bar = document.querySelector(".topbar").wire, account = (bar.last) / scale;
      if (Math.abs(account - way[0][0]) > .01) bad.push("does not begin under the account");
      var hold = Array.from(document.querySelectorAll("#stages, #does-yaml, .ln-tab")).filter(function (one) { return one.offsetHeight; })[0], holds = hold && (hold.lanes || hold.wire); // js/lanes.js
      if (hold && (!holds || !(holds.way || holds.lits[0]) || Math.abs(((holds.way || holds.lits[0])[0][1] + holds.y) / scale - stop[1]) > .1)) bad.push("what the tab holds is not joined to it");
      var ends = [], node = [], row = box(document.querySelector(".detail-tabs-row")); // under the tabs it goes on past the open one to a small ring at the start of the row, no further
      [wire].concat(holds || []).forEach(function (one) {
        function on(y) { return Math.abs((y + one.y) / scale - stop[1]) < .1; }
        one.lits.concat(wireWays(one.plain.getAttribute("d"))).forEach(function (way) { way.forEach(function (at) { if (on(at[1])) ends.push((at[0] + one.x) / scale); }); });
        one.stops.forEach(function (ring) { if (on(ring.y) && !ring.box && Math.abs((ring.x + one.x) / scale - stop[0]) > .1) node.push({ x: (ring.x + one.x) / scale, r: ring.size / 2 / scale }); });
      });
      var first = Math.min.apply(null, ends);
      if (node.length !== 1 || Math.abs(node[0].x - row.left - 7) > 1 || first < node[0].x - .1 || first > node[0].x + node[0].r + .1) bad.push(["the line under the tabs does not end at a small ring where the row begins", first, node, row.left]);
      return { bad: bad, small: node.length ? Math.round((node[0].x - row.left) * 100) / 100 : null };
    });
    small.push(got.small);
    if (!got.bad || got.bad.length) wrong.push([what, got.bad || got]);
  }
  await go(page, "navShowDefinitions('triggers', 'event-tonight')"); await whole("open");
  for (var name of ["try", "runs", "links", "does"]) { await go(page, "showDetailTab('" + name + "', true)"); await whole(name); }
  await go(page, "showDoesView(true, true)"); await whole("YAML");
  await go(page, "navShowDefinitions('commands', 'showcase')"); await whole("another one's YAML");
  await go(page, "showDoesView(false, true)"); await whole("form");
  if (how.width > 820) {
    await go(page, "document.getElementById('list-hide').click()"); await page.waitForTimeout(300); await whole("the list hidden");
    await go(page, "document.getElementById('list-show').click()"); await page.waitForTimeout(300); await whole("the list back");
    await page.evaluate("document.querySelector('.columns').style.setProperty('--explorer-w', '380px')"); await page.waitForTimeout(300); await whole("a wider list");
  }
  check(!wrong.length, id + ": one line from the account through the switch and around the chosen view to the open tab, whatever is chosen, hidden or widened", wrong);
  await go(page, "navShowDefinitions('triggers', 'welcome-kit')");
  off = await page.evaluate(function () { var wire = document.querySelector(".columns").wire, box = document.querySelector(".detail-head :is(.switch-track, .detail-state-dot)").getBoundingClientRect(), lit = wire.lits[0], end = lit[lit.length - 1], rail = document.getElementById("stages"); return { at: Math.abs((end[1] + wire.y) / devicePixelRatio - box.top - box.height / 2), stops: wire.stops.map(function (one) { return one.class; }).join(), parts: rail && rail.wire && rail.offsetHeight ? rail.wire.lits.length : 0 }; });
  check(new Set(small).size === 1, id + ": the small ring at the start of the row stands in one place, whatever the tab holds", small);
  check(off.at <= 1 && /^is-plain,is-plain(,is-plain)?$/.test(off.stops) && !off.parts, id + ": while a definition is off nothing goes on from its switch", off);
  // from one page to another and back at once, with a search open: the branch of a page goes with it
  var left = [];
  for (var step of ["showOverview()", "showConfigs()", "openBackups({})", "showHelp()", "showAbout()", "navShowDefinitions('commands')"]) { await go(page, step); await ring(); }
  check(new Set(rings).size === 1, id + ": on every page and every tab the ring at the account stands in one place", rings);
  for (var steps of [["navShowDefinitions('triggers')", press(LIST_SEARCH), "openBackups({})", press(FILE_SEARCH), "showHelp()"], ["navShowDefinitions('triggers')", "openBackups({}); showHelp()"], [WIKI_SEARCH, "navShowDefinitions('commands'); showConfigs()"], ["openBackups({})", "showAbout()"], ["navShowDefinitions('commands', 'showcase')", "showOverview()"]]) {
    await go(page, steps);
    var hangs = await page.evaluate(function () { return Object.keys(wireTaps.at).filter(function (name) { return wireTaps.at[name] && name !== "menu" && !(name === "wiki" && state.helpOpen) && !(name === "page" && lanePage()); }).concat(document.querySelector(".columns").wire.way ? "page" : []); });
    if (hangs.length) left.push([steps[steps.length - 1], hangs]);
  }
  check(!left.length, id + ": no branch is left hanging from the top bar when its page has gone", left);
  check(!page.wrong.length, id + ": no script errors on the way", page.wrong);
  await page.context().close();
}

// Another tab, whichever way it lies: the ring goes there through what is between, with the line behind it, and the light goes on
// into what the tab holds only when it has come. Nothing that has the page drawn again on the way cuts that short, as a scrollbar
// does that one tab has and the next one has not.
async function slides(browser, how, run) {
  var own = how.bars && (browser = await playwright.chromium.launch({ ignoreDefaultArgs: ["--hide-scrollbars"] }));
  try { await run(browser, how); } finally { if (own) await own.close(); }
}
async function slidesIn(browser, how) {
  var page = await openPage(browser, { width: how.width, height: how.height || 800, moves: true }), wrong = [], bars = [], rings = [];
  await go(page, "navShowDefinitions('triggers', 'on-join')");
  function film(act, what) { // frame by frame: the ring, and how much of the parts is lit
    return page.evaluate(async function (how) {
      function find() { return document.querySelector(how.what); }
      function at(wire) { return /nav/.test(how.what) ? wire.stops[0].y + wire.y : wire.stops[0].x + wire.x; } // the menu and the list of the Wiki go down
      var seen = [], was = at(find().wire), frames = 0;
      new Function(how.act)();
      for (var ends = performance.now() + 5000, still = 0; performance.now() < ends && still < 3;) {
        await new Promise(requestAnimationFrame);
        await new Promise(function (done) { var after = new MessageChannel(); after.port1.onmessage = done; after.port2.postMessage(0); }); // what is on the screen now
        var wire = find().wire, stop = wire.stops[0], holder = typeof doesHolder === "function" && doesHolder(), does = holder && holder.wire, lit = does && does.lits[0], long = lit ? wireLong(lit) : 0;
        var end = wire.lits[0][wire.lits[0].length - 1], far = Math.hypot(end[0] - stop.x, end[1] - stop.y), now = [at(wire), far <= stop.size / 2 + 1, long, document.querySelector(".topbar").wire.last];
        still = seen.length && String(now) === String(seen[seen.length - 1]) ? still + 1 : 0;
        seen.push(now);
        if (how.bars && frames++ % 2) drawWires(); // something else on the page has got another size, too
      }
      return { was: was, seen: seen, scale: devicePixelRatio, bar: innerWidth - document.documentElement.clientWidth };
    }, { act: act, what: what || ".columns", bars: how.bars });
  }
  function judge(name, got, light) { // a slow computer shows few pictures of it: two on the way are a slide, and one in ten may be between two of its moments
    var end = got.seen[got.seen.length - 1], between = got.seen.map(function (one) { return one[0]; }).filter(function (x, at, all) { return Math.abs(x - got.was) > 1 && Math.abs(x - end[0]) > 1 && all.indexOf(x) === at; });
    bars.push(got.bar); rings.push.apply(rings, got.seen.map(function (one) { return one[3]; }));
    if (between.length < 2 || !times.most(between, function (x) { return (x - got.was) * (x - end[0]) < 0; })) wrong.push([name + ": the ring does not slide", got.was, between, end[0]]);
    if (!times.most(got.seen, function (one) { return one[1]; })) wrong.push([name + ": the line does not end at its ring"]);
    if (!light) return;
    function after(one) { return Math.abs(one[0] - end[0]) <= 8 * got.scale || !one[2]; }
    var part = got.seen.filter(function (one) { return one[2] && one[2] < end[2] - 1; });
    if (!times.most(got.seen, after) || !part.length || !end[2]) wrong.push([name + ": the light does not come into what the tab holds after the ring", got.seen.filter(after).length, got.seen.length, part.length, end[2]]);
  }
  for (var to of ["try", "links", "try", "does", "links", "runs", "does"]) judge(to, await film("document.getElementById('detail-tab-" + to + "').click()"), to === "does");
  await go(page, "showDoesView(true, true)"); await film("document.getElementById('detail-tab-links').click()"); judge("its YAML", await film("document.getElementById('detail-tab-does').click()"), true);
  await go(page, ["showDoesView(false, true)", "navShowDefinitions('triggers', 'on-first-join')"]);
  for (var key of ["ArrowRight", "ArrowLeft"]) judge("by the keyboard, " + key, await film("var tab = document.querySelector('.detail-tab.active'); tab.focus(); tab.dispatchEvent(new KeyboardEvent('keydown', { key: '" + key + "', bubbles: true }))"));
  if (how.width > 820) for (var other of ["#backups-tab", "[data-kind=commands]", "#overview-tab"]) judge("the menu, " + other, await film("document.querySelector('.nav-rail " + other + "').click()", ".nav-rail"));
  await go(page, "openBackups({})");
  for (var kind of [2, 1]) judge("the files that were deleted, " + kind, await film("document.querySelectorAll('.backups-kind')[" + (kind - 1) + "].click()", ".backups-columns .list-head"));
  for (var press of [FILE_SEARCH, ".backups-columns .list-end"]) judge("a search of files, " + press, await film("document.querySelector('" + press + "').click()", ".backups-columns .list-head"));
  await go(page, "showHelp()");
  if (how.width > 820) for (var read of ["backups", "overview"]) judge("the Wiki, " + read, await film("document.querySelector('.wiki-nav-item[data-wiki-page=" + read + "]').click()", "#help-host .wiki-nav"));
  if (how.bars) check(bars.some(Boolean) && bars.some(function (one) { return !one; }), how.width + ": one tab has a scrollbar and another has none", bars);
  check(new Set(rings).size === 1, how.width + (how.bars ? ", with a scrollbar that comes and goes" : "") + ": the ring at the account does not move in any moment of that", Array.from(new Set(rings)));
  glimpse(!wrong.length, how.width + (how.bars ? ", with a scrollbar that comes and goes" : "") + ": the line slides to another tab or page in both directions, and on into what the tab holds", wrong);
  // the other view: the line goes over to it, and in every moment its ground is where the line is; and what slides in the switch
  await go(page, "navShowDefinitions('triggers', 'on-join')");
  var views = await page.evaluate(async function () {
    var wire = document.querySelector(".columns").wire, said = {};
    async function film(name, act, place) {
      var seen = [], loose = 0; act();
      for (var i = 0; i < 45; i++) {
        await new Promise(requestAnimationFrame);
        var way = wire.lits[0], ground = wireWays(wire.ground.getAttribute("d").replace("Z", ""))[0], now = place();
        if (ground.slice(0, -2).some(function (at) { return !wire.lits.concat(wireWays(wire.plain.getAttribute("d"))).some(function (way) { return wireFar(way, at) !== null; }); })) loose++;
        if (seen[seen.length - 1] !== now) seen.push(now);
      }
      said[name] = { places: seen, loose: loose };
    }
    function side() { var box = wire.ground.getBBox(); return Math.round((box.x + box.y) * 10) / 10; }
    await film("YAML", function () { document.getElementById("does-view-yaml").click(); }, side);
    await film("form", function () { document.getElementById("does-view-form").click(); }, side);
    for (var on of [false, true]) await film(on ? "on" : "off", function () { renderDetail(Object.assign({}, state.detail, { enabled: on })); }, function () { return wire.stops[1].knob[0]; });
    return said;
  });
  glimpse(Object.keys(views).every(function (name) { var all = views[name].places, way = all[all.length - 1] - all[0]; return all.length > 2 && views[name].loose <= 4 && times.most(all.slice(1), function (one, at) { return (one - all[at]) * way > 0; }); }), how.width + (how.bars ? ", with a scrollbar" : "") + ": the line goes over to the other view with its ground, and the switch slides", views);
  check(!page.wrong.length, how.width + ": no script errors while it slides", page.wrong);
  await page.context().close();
}

// The page is scrolled while something slides, and in the middle every sheet is put in its place again, as it is when another part of
// the page is drawn. What a run goes on with was measured before that, and it must come to where it belongs all the same: to what
// is there when everything is drawn anew. That does not depend on how fast the computer is.
async function scrolledIn(browser, how) {
  var page = await openPage(browser, { width: how.width, height: how.height, moves: true }), wrong = [], still = [], scrolled = 0;
  function turn(on) { return "renderDetail(Object.assign({}, state.detail, { enabled: " + on + " }))"; }
  var ACTS = [["the switch off", turn(false), OPEN], ["the switch on", turn(true)], ["YAML", tab("does-view-yaml")], ["form", tab("does-view-form")], ["a tab", tab("detail-tab-links")], ["and back", tab("detail-tab-does")],
    ["a search in the list", press(LIST_SEARCH), "navShowDefinitions('commands')"], ["and closed", press("#list-head .list-end")],
    ["the files that were deleted", press(".backups-kind:not(.active)"), "openBackups({})"], ["and the others", press(".backups-kind:not(.active)")], ["a search of files", press(FILE_SEARCH)], ["and it closed", press(".backups-columns .list-end")],
    ["the Wiki's search", WIKI_SEARCH.replace("focus()", "focus({ preventScroll: true })"), "showHelp()"], ["and left", "document.activeElement.blur()"]].concat(
    how.width > 820 ? [["another page of the Wiki, for which its list is scrolled", "openWikiPage('chains')"], ["and back", "openWikiPage('overview')"]] : []);
  for (var down of [90, 0]) for (var act of ACTS) {
    if (act[2]) await go(page, act[2]);
    var got = await page.evaluate(async function (how) {
      var act = new Function(how.act); // before the first wait: after that the page's own rules forbid it
      function frame() { return new Promise(requestAnimationFrame); }
      function sheets() { return Array.from(document.querySelectorAll(".wire")).map(function (svg) { return svg.parentNode.wire; }).filter(function (sheet) { return sheet && sheet.plain && sheet.svg.parentNode.getClientRects().length; }); }
      function moves() { return sheets().some(function (sheet) { return [sheet].concat(Object.values(sheet.parts || {})).some(function (one) { return one.run || one.turns && one.turns.length; }); }); }
      function place() { sheets().forEach(function (sheet) { placeWire(sheet, sheet.high); }); }
      function picture() { return sheets().map(function (sheet) { return JSON.stringify([sheet.svg.parentNode.id || sheet.svg.parentNode.className, sheet.lits, sheet.stops, sheet.hair.getAttribute("d"), sheet.plain.getAttribute("d"), sheet.within || null]); }); }
      window.scrollTo(0, 0); await frame(); await frame();
      act(); await frame(); await frame();
      var moved = moves();
      window.scrollTo(0, how.down); place();
      function comes() { return document.getAnimations().some(function (one) { return one.playState === "running" && one.effect.getComputedTiming().endTime < 2000; }); } // the kinds, after a search
      for (var ends = performance.now() + 10000; performance.now() < ends && (moves() || comes());) await frame();
      await frame(); place();
      var was = picture(), now;
      sheets().forEach(function (sheet) { sheet.now = null; }); drawWires(); now = picture();
      return { moved: moved, by: scrollY, wrong: was.filter(function (one, at) { return one !== now[at]; }).map(function (one) { return [one, now[was.indexOf(one)]]; }) };
    }, { act: act[1], down: down });
    if (got.by) scrolled++;
    if (!got.moved) still.push(act[0]);
    if (got.wrong.length) wrong.push([act[0] + ", " + got.by, got.wrong]);
  }
  check(!wrong.length && scrolled >= 6, how.width + ": what slides comes to its place, whether the page is scrolled meanwhile or not", wrong.length ? wrong : scrolled);
  glimpse(still.length <= 2, how.width + ": all of that was on its way when the page was scrolled", still);
  check(!page.wrong.length, how.width + ": no script errors while it is scrolled", page.wrong);
  await page.context().close();
}

// Another definition is opened in the list: the light goes there on the branches, out of the one that was open, back to where the
// two ways part and into the new one. In every moment all branches are there, lit or not, and what comes from under the row with the
// tools hangs on the line in that row. It goes on when the list is built again on its way, and it turns when a third one is opened.
async function slidesInList(browser, how) {
  var page = await openPage(browser, { width: how.width, height: how.height, moves: true }), id = how.width + " x " + how.height, wrong = [], jumps = []; // as above: one picture in ten may be between two moments
  await go(page, "navShowDefinitions('commands', 'messageself')");
  function film(act, anew) {
    return page.evaluate(async function (how) {
      var list = document.getElementById("list"), head = document.getElementById("list-head"), wire = list.wire, was = wire.lits[0], ends = [], bad = [], right = [];
      function wayTo(li) { for (var way = []; li && li.wireRow; li = li.parentElement.closest("li")) { var row = li.wireRow; way.unshift([row.side, row.from], [row.x, row.y]); if (row.end) way.push([row.end, row.y]); } return [[way[0][0], 0]].concat(way); }
      function on(ways, place) { return ways.some(function (way) { return wireFar(way, place) !== null; }); }
      function look() {
        var way = wire.lits[0], rows = Array.from(list.querySelectorAll("li")).filter(function (li) { return li.wireRow; }), drawn = wire.lits.slice(), edge = wireBox(head).bottom - wire.y, x = wireAt(way, edge), goes = head.wire.goes, before = bad.length;
        wire.drawings.forEach(function (two) { two.forEach(function (path) { drawn = drawn.concat(wireWays(path.getAttribute("d"))); }); });
        rows.forEach(function (li) { var row = li.wireRow; [[row.side, row.from], [row.x, row.y]].concat(row.end ? [[row.end, row.y]] : [row.arrow[0], row.arrow[2]]).forEach(function (place) { if (!on(drawn, place)) bad.push(["a branch is missing", place]); }); });
        var ways = rows.map(wayTo);
        way.forEach(function (place) { if (!on(ways, place)) bad.push(["the light is beside the branches", place]); });
        if (x !== null && (!goes || Math.abs(goes[0] + head.wire.x - wire.x - x) > .1)) bad.push(["it does not come from the line over the list", x, goes]);
        right.push(bad.length === before);
        return way[way.length - 1];
      }
      new Function(how.act)();
      for (var time = performance.now() + 5000, still = 0, frames = 0; performance.now() < time && (still < 3 || wire.run);) {
        await new Promise(requestAnimationFrame);
        if (how.anew && ++frames % 3 === 0) { lastListSignature = null; renderList(state.listBody); fitListWire(); }
        var end = look();
        still = ends.length && String(end) === String(ends[ends.length - 1]) ? still + 1 : 0;
        ends.push(end);
      }
      var goal = wayTo(list.querySelector(".row.selected").closest("li")), left = ends.map(function (end) { var far = wireFar(goal, end); return far === null ? wireLong(goal) + wireFar(was, end) : wireLong(goal) - far; }); // how far it still has to go
      return { left: left.filter(function (one, at) { return !at || one !== left[at - 1]; }).map(Math.round), bad: bad.slice(0, 3), right: right };
    }, { act: act, anew: anew });
  }
  function row(name) { return "document.querySelector('#list .row[data-name=\"" + name + "\"]').click()"; }
  function judge(name, got) {
    if (got.left.length < 3 || got.left[got.left.length - 1] || !times.most(got.left.slice(1), function (one, at) { return one <= got.left[at] + 1; })) wrong.push([name + ": the light does not go there bit by bit", got.left]);
    if (!times.most(got.right, Boolean)) wrong.push([name, got.bad]);
  }
  for (var to of ["showcase", "alert", "welcome", "broadcast"]) judge(to, await film(row(to)));
  judge("from a link", await film("navShowDefinitions('commands', 'info')"));
  for (var anew of ["alert", "welcome_back", "messageself"]) judge(anew + ", in a list that is built again", await film(row(anew), true));
  await page.evaluate(row("spawn")); await page.waitForTimeout(90);
  judge("a third one while it is on its way", await film(row("info")));
  await go(page, [row("broadcast"), "document.getElementById('list').scrollTop = 1e6"]);
  if (await page.evaluate("document.getElementById('list').scrollTop > 60")) judge("from one that is out of sight", await film(row("welcome_back")));
  glimpse(!wrong.length, id + ": in the list the light goes along the branches to what is opened, and every branch is there all the time", wrong);
  for (var other of ["document.querySelector('.row.selected').closest('.explorer-file').querySelector('.explorer-toggle').click()", "document.querySelector('.nav-rail [data-kind=triggers]').click()", "document.querySelector('.nav-rail [data-kind=commands]').click()"]) {
    var ran = await page.evaluate(async function (act) { new Function(act)(); for (var i = 0, ran = 0; i < 30; i++) { await new Promise(requestAnimationFrame); if (document.getElementById("list").wire.run) ran++; } return ran; }, other);
    if (ran) jumps.push([other, ran]);
  }
  check(!jumps.length, id + ": it is there at once where only the list has changed", jumps);
  check(!page.wrong.length, id + ": no script errors in the list while it slides", page.wrong);
  await page.context().close();
}

// The server takes its time: while a list or a definition is waited for nothing of the line is drawn outside of what holds it. The
// tree of the list once stood over the Overview's button, because what comes in its place had taken its sheet out of the page.
async function waitsForAnswers(browser, how) {
  var page = await openPage(browser, { width: how.width, height: 700, theme: "dark" }), slow = 0, wrong = [], waited = 0;
  await go(page, "navShowDefinitions('commands', 'broadcast')");
  await page.route("**/api/**", async function (route) { if (slow) await new Promise(function (done) { setTimeout(done, slow); }); route.continue().catch(function () { /* the page has closed */ }); });
  slow = 600;
  for (var to of ["[data-kind=triggers]", "[data-kind=commands]", "[data-kind=triggers]", "#overview-tab", "[data-kind=commands]"]) {
    await page.evaluate(press(".nav-rail " + to));
    for (var wait of [20, 130, 250, 900]) {
      await page.waitForTimeout(wait);
      var got = await page.evaluate(function () {
        var out = [];
        document.querySelectorAll(".wire").forEach(function (svg) {
          var holder = svg.parentNode, sheet = holder.wire;
          if (!sheet || !sheet.lits || !holder.getClientRects().length) return;
          placeWire(sheet, sheet.high);
          var box = wireBox(/^(stages|does-yaml)$/.test(holder.id) ? document.getElementById("detail") : holder), room = 4 * wirePx.scale, // that of the parts begins at the tabs over them
            tree = sheet.group ? Array.from(sheet.group.querySelectorAll("path")).map(function (path) { return path.getAttribute("d"); }).join("") : "";
          sheet.lits.concat(wireWays(sheet.plain.getAttribute("d")), wireWays(tree)).some(function (way) { return way.some(function (at) {
            var x = at[0] + sheet.x, y = at[1] + sheet.y;
            return (x < box.left - room || x > box.right + room || y < box.top - room || holder.id === "list-head" && y > box.bottom + room) && out.push([holder.id || holder.className, Math.round(x - box.left), Math.round(y - box.top)]);
          }); });
        });
        return { out: out, waits: document.querySelectorAll("#list .skeleton").length > 0 };
      });
      if (got.waits) waited++;
      if (got.out.length) wrong.push([to, wait, got.out]);
    }
  }
  glimpse(waited > 2, how.width + ": an answer was waited for", waited);
  check(!wrong.length, how.width + ": while a list is waited for nothing of the line is drawn outside of what holds it", wrong);
  check(!page.wrong.length, how.width + ": no script errors while an answer is waited for", page.wrong);
  await page.context().close();
}

// A definition is turned on: the current comes out of its switch, goes around the chosen view and under the tabs, and on into all that
// the open one holds. Turned off, what is on the way runs on and out at the end. What is drawn anew meanwhile does not stop it;
// turned to and fro each time follows the one before; and in the end the line is the same as one that is drawn anew.
async function turnedIn(browser, how) {
  var page = await openPage(browser, { width: how.width, height: how.height || 700, moves: !how.calm }), id = how.width + (how.calm ? ", without motion" : ""), wrong = [], few = [];
  await go(page, ["navShowDefinitions('triggers', 'after-welcome')"].concat(how.steps || []));
  function film(acts, anew, view) { // view: the other view is chosen, so it is looked at from where the line leaves that one. acts: [before which picture, what is done]. Of each picture: is it lit at 60 places, from the switch to the last ring
    return page.evaluate(async function (how) {
      var acts = how.acts.map(function (one) { return [one[0], new Function(one[1])]; }), seen = [], bad = [], began = false, left = null, name = state.selected, actions = many();
      function line() { return document.querySelector(".columns").wire; }
      function many() { return document.querySelectorAll("#stages .blocks > *").length; } // the actions of it come a moment after the rest
      function parts() { var holder = doesHolder(); return holder && holder.wire; }
      function lit(sheet, far) { var at = wireCut(sheet.way, far)[1][0]; return sheet.lits.some(function (way) { return wireFar(way, at) !== null; }); }
      function places(sheet, from) { var all = ""; for (var i = 0; i < 30; i++) all += +lit(sheet, from + (wireLong(sheet.way) - from) * (i + .5) / 30); return all; }
      function rings(sheet) { // lit when the line is on both sides of it, and plain when it is not. How far it is ever lit: the last ring there has no other side
        var most = sheet === parts() ? how.most : Infinity;
        sheet.stops.forEach(function (one) {
          var far = one.box ? null : wireFar(sheet.way, [one.x, one.y]), sides = far === null || far + one.size > most ? [] : [far - one.size, far + one.size].filter(function (at) { return at > 0 && at < wireLong(sheet.way); }).map(function (at) { return lit(sheet, at); });
          if (sides.length > (how.view ? 1 : 0) && sides.every(function (side) { return side === sides[0] && side !== (one.class !== "is-plain"); })) bad.push([seen.length, sheet.svg.parentNode.id || "page", one.class, Math.round(far)]);
        });
      }
      function picture() { return Array.from(document.querySelectorAll(".columns, #stages, #does-yaml, #detail-back")).filter(function (one) { return one.wire && one.getClientRects().length; }).map(function (one) { var sheet = one.wire; return JSON.stringify([one.id, sheet.lits, sheet.stops, sheet.plain.getAttribute("d"), sheet.within || null, sheet.heads ? sheet.heads.map(function (path) { return path.getAttribute("d"); }) : null]); }); }
      for (var ends = performance.now() + 12000, at = 0, still = 0; performance.now() < ends && (acts.length || still < 3); at++) {
        if (acts.length && acts[0][0] <= at) acts.shift()[1]();
        await new Promise(requestAnimationFrame);
        if (how.anew && at % 2) drawWires();
        var painted = many();
        await new Promise(function (done) { var after = new MessageChannel(); after.port1.onmessage = done; after.port2.postMessage(0); });
        var page = line(), runs = page.turns.length > 0, there = state.selected !== name || many() === actions;
        began = began || runs; still = runs || how.press && !began || !there ? 0 : still + 1; // a press asks the server first
        if (!page.way || many() !== painted) continue; // what has been put in after that picture is not on the screen yet
        var goes = page.out !== left; left = page.out;
        if (there && !(how.view && goes)) seen.push( // while the line goes over to that view it is not yet where it will be
          places(page, how.view ? page.out : page.gate) + (parts() ? places(parts(), 0) : ""));
        rings(page); if (parts()) rings(parts());
      }
      var was = picture();
      document.querySelectorAll(".columns, #stages, #does-yaml, #detail-back").forEach(function (one) { if (one.wire) one.wire.now = null; });
      drawWires();
      var now = picture(), other = was.map(function (one, at) { for (var i = 0; one[i] !== undefined && one[i] === (now[at] || "")[i];) i++; return one === now[at] ? null : [one.slice(0, 12), one.slice(Math.max(0, i - 20), i + 60), (now[at] || "").slice(Math.max(0, i - 20), i + 60)]; }).filter(Boolean);
      return { seen: seen.filter(function (one, at) { return !at || one !== seen[at - 1]; }), bad: bad.slice(0, 3), same: !other.length && was.length === now.length, other: other, over: !line().turns.length, ran: began, long: parts() && parts().lits[0] ? wireLong(parts().lits[0]) : 0 };
    }, { acts: acts, anew: !!anew, view: !!view, most: most, press: !how.calm && /enabled-toggle/.test(acts[0][1]) });
  }
  function turn(on) { return "renderDetail(Object.assign({}, state.detail, { enabled: " + on + " }))"; }
  var most = 0, atRest = await film([[0, ""]]), full = atRest.seen[0], all = full.replace(/0/g, "").length; // so far it is lit at rest: as far as something is set
  most = atRest.long;
  function bits(one) { return one.split("").filter(function (bit, at) { return full[at] === "1"; }).join(""); }
  function judge(name, got, on) {
    var seen = got.seen.map(bits), last = seen[seen.length - 1], many = seen.map(function (one) { return one.replace(/0/g, "").length; });
    if (got.bad.length) wrong.push([name + ": a ring is not as the line on both sides of it", got.bad]);
    if (!got.same || !got.over) wrong.push([name + ": in the end it is not as one that is drawn anew", got.other, got.over]);
    if (last !== (on ? "1" : "0").repeat(all)) wrong.push([name + ": in the end it is not " + (on ? "lit" : "dark"), last]);
    if (how.calm) { if (got.ran || seen.length > 2) wrong.push([name + ": it runs though it should not", seen]); return seen; }
    return seen.filter(function (one, at) { return !at || one !== seen[at - 1]; }).concat([many]);
  }
  function runs(name, got, on) { // out of the switch and on, place by place
    var seen = judge(name, got, on), many = seen.pop();
    if (how.calm) return;
    if (!seen.every(function (one) { return (on ? /^1*0*$/ : /^0*1*$/).test(one); }) || !many.every(function (one, at) { return !at || (on ? one >= many[at - 1] : one <= many[at - 1]); })) wrong.push([name + ": it does not run from the switch to the end", seen]);
    if (seen.length < 6) few.push([name, seen]);
  }
  if (all < 40) wrong.push(["what the tab holds is not lit", full]);
  runs("off", await film([[0, turn(false)]]), false); runs("on", await film([[0, turn(true)]]), true);
  runs("off, while the page is drawn anew", await film([[0, turn(false)]], true), false); runs("on, while the page is drawn anew", await film([[0, turn(true)]], true), true);
  if (how.press) { runs("a press on the switch", await film([[0, tab("enabled-toggle")]]), false); await page.waitForLoadState("networkidle"); await rest(page); runs("and once more", await film([[0, tab("enabled-toggle")]]), true); }
  if (!how.calm) {
    var many = judge("to and fro", await film([[0, turn(false)], [9, turn(true)], [18, turn(false)], [27, turn(true)]]), true);
    if (!many.some(function (one) { return /1+0+1+0+1|0+1+0+1/.test(one); })) few.push(["to and fro: each time does not follow the one before", many]);
    var next = await film([[0, turn(false)], [12, "navShowDefinitions('triggers', 'on-join')"]]);
    await until(page, "state.detail && state.detail.name === 'on-join' && !document.querySelector('#detail .skeleton')", 8000); await rest(page);
    var there = await film([[0, ""]]);
    if (!there.over || !there.same || there.seen.length !== 1 || !/^1{30}/.test(there.seen[0])) wrong.push(["another definition that is opened meanwhile is not there at once", there, next.over]);
  }
  await viewed();
  // the other view: what is behind it runs out, and a new current comes out of the chosen one and into what it shows
  async function viewed() {
    await go(page, ["navShowDefinitions('triggers', 'after-welcome')", "showDoesView(false, true)"]);
    async function view(name, acts, on) {
      var got = await film(acts, false, true), last = got.seen[got.seen.length - 1];
      if (got.bad.length) wrong.push([name + ": a ring is not as the line on both sides of it", got.bad]);
      if (!got.same || !got.over) wrong.push([name + ": in the end it is not as one that is drawn anew", got.other, got.over]);
      if (/^1{40,}0*$/.test(last) !== on) wrong.push([name + ": in the end it is not " + (on ? "lit" : "dark"), last]);
      if (how.calm || !on) { if (got.ran) wrong.push([name + ": it runs though it should not", got.seen]); return; }
      if (!got.seen.every(function (one) { return /^1*0*1*0*$/.test(one); })) wrong.push([name + ": it does not run from the chosen view to the end", got.seen]);
      if (got.seen.length < 6 || !got.seen.some(function (one) { return /0{4}/.test(one); })) few.push([name, got.seen]);
    }
    most = Infinity; full = "1".repeat(60);
    await view("to the YAML", [[0, "showDoesView(true, true)"]], true); await view("to the form", [[0, "showDoesView(false, true)"]], true);
    if (how.calm) return;
    var many = await film([[0, "showDoesView(true, true)"], [6, "showDoesView(false, true)"], [20, "showDoesView(true, true)"]], false, true), last = many.seen[many.seen.length - 1];
    if (!many.over || !many.same || many.bad.length || !/^1{40,}0*$/.test(last)) wrong.push(["to and fro between the views: it does not come to rest as it is", many.over, many.other, many.bad, last]);
    await film([[0, turn(false)]]); await view("to the form while it is off", [[0, "showDoesView(false, true)"]], false);
  }
  check(!wrong.length, id + ": turned on or off the current runs from the switch to the last ring, shown in the other view from that one, and the line is as at rest when it is through", wrong);
  glimpse(!few.length, id + ": and that is seen on its way", few);
  check(!page.wrong.length, id + ": no script errors while it runs", page.wrong);
  await page.context().close();
}

// The plus beside the clock is pressed, by the mouse and quickly. Each press sends a light along the line, and each light comes to
// every ring that is lit; another tab that is opened meanwhile does not cut them off. The server is asked no more often than there
// is time to add, since it counts these requests together with those that save. One message at a time, and none over the plus.
async function plusPressed(browser, how) {
  var page = await openPage(browser, { width: how.width, height: 700, moves: !how.calm, theme: how.theme }), id = "the plus at " + how.width + (how.calm ? ", without motion" : ""), asked = 0, PRESSES = 8;
  page.on("request", function (request) { if (/\/api\/session\/extend$/.test(request.url())) asked++; });
  await page.route("**/api/session/extend", function (route) { setTimeout(function () { route.continue().catch(function () { /* the page has closed */ }); }, 300); }); // as over a real connection: it is pressed again before the answer is there
  await go(page, "navShowDefinitions('triggers', 'after-welcome')");
  await page.evaluate(function () {
    var seen = window.seen = { lights: 0, most: 0, lit: {}, messages: 0, fell: 0 }, own = surgeLine, was = 0;
    function many() { return surge ? surge.fronts.length : 0; }
    window.surgeLine = function () { var before = many(); own(); seen.lights += many() - before; was = many(); };
    (function look() {
      if (surge && surge.map) document.querySelectorAll(".surge").forEach(function (svg) {
        svg.querySelectorAll(".current-head[opacity]").forEach(function (ring) { var name = (svg.parentNode.id || svg.parentNode.className) + " " + ring.getAttribute("d"); seen.lit[name] = Math.max(seen.lit[name] || 0, +ring.getAttribute("opacity")); });
      });
      if (many() < was && surge && surge.map && surge.fronts[0] < surge.map.longest * .5) seen.fell++; // one that is still on its way has gone
      was = many(); seen.most = Math.max(seen.most, was);
      seen.messages = Math.max(seen.messages, document.querySelectorAll("#toasts .toast:not(.leaving)").length);
      requestAnimationFrame(look);
    })();
  });
  function missed() { // the rings that are lit and seen, and at which no light has been
    return page.evaluate(function () {
      var not = [], all = 0;
      document.querySelectorAll(".topbar, .nav-rail, .columns, #stages, #does-yaml").forEach(function (holder) {
        var sheet = holder.wire;
        if (!sheet || !sheet.stops || !holder.getClientRects().length) return;
        sheet.stops.forEach(function (stop) {
          var y = (stop.y + sheet.y) / wirePx.scale, name = (holder.id || holder.className) + " " + ringWay(stop);
          if (stop.class === "is-plain" || y < 0 || y > innerHeight) return;
          all++; if (!(seen.lit[name] > .25)) not.push([name.slice(0, 60), seen.lit[name] || 0]);
        });
      });
      return { all: all, not: not };
    });
  }
  async function presses(many, apart) {
    var at = await page.evaluate(function () { var box = document.getElementById("session-clock-add").getBoundingClientRect(); return [box.left + box.width / 2, box.top + box.height / 2]; });
    for (var i = 0; i < many; i++) { await page.mouse.click(at[0], at[1]); await page.waitForTimeout(apart); }
    return page.evaluate(function (at) { var top = document.elementFromPoint(at[0], at[1]); return !!(top && top.closest("#session-clock-add")); }, at);
  }
  async function over() { await page.waitForFunction(function () { return !surge; }, null, { timeout: 20000 }).catch(function () {}); }
  var free = await presses(PRESSES, 120);
  await over(); await until(page, "/^(59|60):/.test(document.getElementById('session-clock-time').textContent)", 8000);
  var got = await page.evaluate(function () { return { lights: seen.lights, most: seen.most, messages: seen.messages, left: document.querySelectorAll(".surge").length + (surge ? 1 : 0), time: document.getElementById("session-clock-time").textContent, fell: seen.fell }; }), rings = await missed();
  check(/^(59|60):\d\d$/.test(got.time) && asked <= 5, id + ": the clock goes up as far as it can, and the server is asked no more often than that takes", [got.time, asked]);
  check(free && got.messages === 1, id + ": one message at a time, and none lies over the plus", [free, got.messages]);
  if (how.calm) check(!got.lights && !got.left, id + ": nothing runs", got);
  else {
    glimpse(got.lights === PRESSES && got.most > 2, id + ": each press sends a light along the line, and there are as many at once as it takes", got);
    check(!got.left && !got.fell, id + ": each runs to the end, and nothing of them is left", got);
    check(rings.all > 5 && !rings.not.length, id + ": the light comes to every ring that is lit", rings);
    // another tab is opened, and the definition turned off, while they run
    await page.evaluate("seen.lit = {}; seen.lights = seen.fell = 0");
    await presses(3, 90);
    await page.evaluate("document.getElementById('detail-tab-links').click()");
    await over();
    got = await page.evaluate(function () { return { lights: seen.lights, fell: seen.fell, left: document.querySelectorAll(".surge").length }; }); rings = await missed();
    glimpse(got.lights === 3 && !got.fell && !got.left && !rings.not.length, id + ": another tab that is opened meanwhile does not cut them off, and they come to its ring", [got, rings]);
  }
  check(!page.wrong.length, id + ": no script errors", page.wrong);
  await page.context().close();
}

// A message comes at the lower right, over each bar there that has buttons; while a dialog is open, whose buttons are below, at the
// top. It never lies over what ends a change or answers a press.
async function messages(browser, how) {
  var page = await openPage(browser, { width: how.width, height: 700 }), id = "a message at " + how.width, wrong = [], seen = [];
  var STATES = {
    "a definition": [OPEN], Configs: [tab("configs-tab"), "document.getElementById('config-language-follow-client').click()"], "the end of Configs": ["scrollTo(0, 1e6)"],
    "YAML that is written": ["navShowDefinitions('commands', 'showcase')", "showDoesView(true, true)", press("#yaml-edit")], "YAML that is short": [press("#yaml-cancel"), OPEN, press("#yaml-edit")],
    "a change that is not saved": [press("#yaml-cancel"), "showDoesView(false, true); rawApi('/api/triggers/on-join/actions', { method: 'POST', body: { op: 'add', type: 'delay', fields: { delay: '3s' } } }).then(loadSession)"], "its review": ["openDraftDiffPanel()"],
    "a dialog": ["closeDraftDiffPanel()", press("#list-head button")]
  };
  if (how.width <= 820) STATES["a dialog"].splice(1, 0, "navShowDefinitions('triggers')");
  for (var name of Object.keys(STATES)) {
    await go(page, STATES[name]);
    var got = await page.evaluate(function () {
      clearToasts(); toast("One message that is long enough for two lines beside each other, or three", "info"); toast("And another one", "success");
      var bars = ".topbar, .nav-rail, .detail-head, #detail-tabs, .configs-dock, .yaml-dock, #draft-panel, .draft-diff-panel-head, .draft-diff-panel .apply-actions, .confirm-overlay .apply-actions";
      var all = Array.from(document.querySelectorAll(bars)).filter(function (bar) { return bar.getClientRects().length && getComputedStyle(bar).visibility !== "hidden"; }), covers = Array.from(document.querySelectorAll("#toasts .toast, .back-to-top.is-visible")).map(function (one) { return one.getBoundingClientRect(); }), under = [];
      var dialog = document.querySelector(".confirm-overlay:not(.hidden)");
      all.forEach(function (bar) {
        if (dialog && !dialog.contains(bar)) return; // what lies behind a dialog is not pressed
        bar.querySelectorAll("button, [role=switch], a[href]").forEach(function (one) {
          var box = one.getBoundingClientRect();
          if (box.width && covers.some(function (cover) { return box.left < cover.right - 1 && box.right > cover.left + 1 && box.top < cover.bottom - 1 && box.bottom > cover.top + 1; })) under.push(one.id || one.className || one.textContent);
        });
      });
      var place = document.getElementById("toasts").getBoundingClientRect(), said = { under: under, bars: all.map(function (bar) { return bar.id || bar.className.split(" ")[0]; }).join(" "), low: place.top > innerHeight / 2, right: innerWidth - place.right, inside: place.left >= 0 && place.top >= 0 && place.bottom <= innerHeight, dialog: !!dialog };
      clearToasts();
      return said;
    });
    seen.push([name, got.bars]);
    if (got.under.length || !got.inside || got.right < 8 || got.right > 40 || got.low === got.dialog || /^a dialog/.test(name) !== got.dialog) wrong.push([name, got]);
  }
  await page.evaluate("(document.querySelector('.confirm-overlay .add-close, .confirm-overlay button') || {}).id"); await page.keyboard.press("Escape");
  await page.evaluate("rawApi('/api/draft/discard', { method: 'POST', body: {}, headers: { 'X-VC-Kind': 'triggers' } }).catch(function () {})");
  var bars = seen.map(function (one) { return one[1]; }).join(" ");
  check(["configs-dock", "yaml-dock", "draft-panel", "draft-diff-panel-head"].every(function (bar) { return bars.indexOf(bar) >= 0; }), id + ": each of those bars was there to look at", seen);
  check(!wrong.length, id + ": it comes at the lower right, over the bars there, and at the top over a dialog; it covers nothing that ends a change or is pressed again", wrong);
  check(!page.wrong.length, id + ": no script errors", page.wrong);
  await page.context().close();
}

// The bar between the list and the page is dragged out and in many times, and the window too. Each move is by parts of a pixel,
// and in the end everything stands where it stands on a page that has just been opened.
async function dragged(how) {
  var id = how.scale * 100 + " %", browser = await display(how), wrong = [];
  try {
    var page = await openPage(browser, how);
    var open = "navShowDefinitions('triggers', 'on-join')";
    await go(page, open);
    function stands() {
      return page.evaluate(function () {
        var said = {};
        document.querySelectorAll(".topbar, .nav-rail, #list, #list-head, .columns, #stages").forEach(function (holder) {
          var sheet = holder.wire;
          placeWire(sheet, sheet.high);
          said[holder.id || holder.className.split(" ")[0]] = [sheet.lits.map(function (way) { return way.map(function (at) { return [Math.round(at[0] + sheet.x), Math.round(at[1] + sheet.y)]; }).join(" "); }).join(" / "),
            sheet.stops.map(function (stop) { return [Math.round(stop.x + sheet.x), Math.round(stop.y + sheet.y)]; }).join(" "),
            Array.from(sheet.rings.querySelectorAll(":scope > .wire-ring")).map(function (path) { var box = path.getBBox(); return path.getAttribute("d").split("Z").filter(function (one) { var at = /^M(\S+) \S+H(\S+)A/.exec(one); return at && at[2] - at[1] > .01; }).length; }).join(" ")].join(" | ");
          if (Math.abs(sheet.left) > 1 || Math.abs(sheet.top) > 1) said[holder.id + " has left its holder"] = [sheet.left, sheet.top];
        });
        return said;
      });
    }
    var bar = await page.evaluate(function () { var box = document.getElementById("explorer-resizer").getBoundingClientRect(); return { x: box.left + box.width / 2, y: box.top + 160 }; });
    await page.mouse.move(bar.x, bar.y); await page.mouse.down();
    for (var turn = 0; turn < 6; turn++) for (var i = 0; i <= 60; i++) await page.mouse.move(bar.x + (turn % 2 ? 60 - i : i) * 2.33, bar.y);
    await page.mouse.up(); await page.mouse.move(700, 3); await rest(page);
    var after = await stands();
    await page.reload(); await page.waitForSelector("#stages .stage"); await go(page, open); // the width is kept
    var fresh = await stands();
    Object.keys(Object.assign({}, fresh, after)).forEach(function (key) { if (String(fresh[key]) !== String(after[key])) wrong.push([key, after[key], fresh[key]]); });
    check(!wrong.length, id + ": the bar beside the list dragged out and in many times, the line stands where it stood and every ring is round", wrong);
    check(!page.wrong.length, id + ": no script errors while it is dragged", page.wrong);
  } finally { await browser.close(); }
}

// ---- every pixel of it, on displays as they are ----
var SCALES = [
  { scale: 1.5, width: 1280, height: 640, theme: "dark", bars: true }, { scale: 1, width: 1920, height: 900 }, { scale: 1.25, width: 1536, height: 730 }, { scale: 1.75, width: 1097, height: 611, theme: "dark" }, { scale: 1.5, width: 1000, height: 611, arrow: true }, // a window is seldom a whole number of CSS pixels high
  { scale: 2, width: 390, height: 780 }, { scale: 2, width: 820, height: 1000 }, { scale: 2.625, width: 412, height: 800, theme: "dark" }, { scale: 3, width: 360, height: 780, role: "viewer" }, { scale: 1.5, width: 1280, height: 640, role: "viewer", arrow: true }
];
var END = ["window.scrollTo(0, 1e6)", "drawWires()"]; // it lies between two pixels there, and the line is drawn anew
function states(how) {
  var small = how.width <= 820, edits = how.role !== "viewer", all = {
    overview: [], "a dry run": ["navShowDefinitions('triggers', 'on-join')", "showDetailTab('try', true)", "document.getElementById('dryrun-run').click()"], open: ["window.scrollTo(0, 0)", "navShowDefinitions('triggers', 'after-welcome')", "showDetailTab('does', true)"], scrolled: ["window.scrollTo(0, 300)"], "the end of a page": END, tabs: ["window.scrollTo(0, 0)", "showDetailTab('links', true)"], "recent runs": ["navShowDefinitions('triggers', 'on-join')", "showDetailTab('runs', true)"], "links and what follows": ["showDetailTab('links', true)"], yaml: ["showDetailTab('does', true)", "showDoesView(true, true)"],
    "the end of its YAML": ["navShowDefinitions('commands', 'showcase')", "showDoesView(true, true)"].concat(END), "back from there": ["window.scrollTo(0, 0)", "navShowDefinitions('triggers', 'after-welcome')", "showDoesView(true, true)"],
    typing: [press("#yaml-edit")], off: [press("#yaml-cancel"), "showDoesView(false, true)", "navShowDefinitions('triggers', 'welcome-kit')"], actions: ["navShowDefinitions('commands', 'showcase')"],
    "what runs after": ["navShowDefinitions('triggers', 'on-join')", "document.querySelector('#action-add > .act-plus').scrollIntoView({ block: 'center' })"], // the line goes on after the plus sign, and stays lit
    "a scrolled list": small ? ["navShowDefinitions('triggers')", "window.scrollTo(0, 173)"] : ["document.getElementById('list').scrollTop = 53"],
    search: ["window.scrollTo(0, 0); document.getElementById('list').scrollTop = 0", press(LIST_SEARCH), "document.querySelector('#list-head input').value = 'a'; document.querySelector('#list-head input').dispatchEvent(new Event('input', { bubbles: true }))"],
    backups: ["openBackups({})", press(".backups-kind:not(.active)")], "a saved version": ["openBackups({ kind: 'triggers', targetName: 'default.yaml', targetPath: 'triggers/default.yaml' })", press(".is-pinned .backup-version")], "a search of files": [press(FILE_SEARCH)], wiki: ["showHelp()"], "a search in the Wiki": [WIKI_SEARCH],
    "what it finds": ["document.getElementById('wiki-query').value = 'relay'; document.getElementById('wiki-query').dispatchEvent(new Event('input', { bubbles: true }))", "document.querySelector('#wiki-article a') || new Promise(function (done) { setTimeout(done, 900); })"],
    "a page far down in its list": ["document.activeElement.blur(); openWikiPage('chains')"], about: ["showAbout()"], configs: ["showConfigs()"], "a change in them": ["document.getElementById('config-language-follow-client') && document.getElementById('config-language-follow-client').click()", "scrollTo(0, 420)"]
  };
  if (!edits) { delete all.typing; delete all["what runs after"]; all.off.shift(); }
  if (how.role === "viewer") delete all.backups, delete all["a saved version"], delete all["a search of files"];
  return all;
}
function pushedUp() { // the end of a page lies between two pixels. The columns that stay beside it are not pushed up by a part of one there: what is measured in them would be another pixel than the one it is painted on
  var page = Array.prototype.filter.call(document.querySelectorAll("#detail, .wiki-article, .backups-detail"), function (one) { return one.offsetHeight; })[0], was = scrollY, bar = document.querySelector(".topbar"), found = [];
  for (var more = 0; more < 1; more += .17) {
    page.style.minHeight = innerHeight + 300 + more + "px"; scrollTo(0, 1e6);
    document.querySelectorAll(".nav-rail, .explorer-pane, .backups-pane, .wiki-nav").forEach(function (one) { var off = (one.getBoundingClientRect().top - bar.getBoundingClientRect().bottom) * devicePixelRatio; if (one.offsetHeight && Math.abs(off) > .02) found.push([one.className, +more.toFixed(2), +off.toFixed(3)]); });
  }
  page.style.minHeight = ""; scrollTo(0, was);
  return found;
}
async function pixelsAt(how) {
  var id = how.scale * 100 + " %, " + how.width + (how.role ? " " + how.role : ""), wrong = [], bare = [], pushed = [], columns = [], rings = [], grounds = 0, clocks = 0, seen = 0;
  var browser = await display(how);
  try {
    var page = await openPage(browser, how), empty = await (await browser.newContext()).newPage(), real = await page.evaluate("devicePixelRatio");
    async function look(how) { // what is still being loaded moves the page between two pictures; what is really wrong is so the second time as well
      await page.waitForLoadState("networkidle"); await rest(page);
      var got = await pixels.look(page, empty, how);
      if (!Object.keys(got.wrong).length) return got;
      await page.waitForTimeout(600);
      return pixels.look(page, empty, how);
    }
    if (how.arrow) { // where the way back shows, by real presses: the name stands on the branches then
      await page.click(".nav-rail button[data-kind=triggers]"); await page.waitForTimeout(250); await page.click(".nav-rail button[data-kind=commands]"); await page.mouse.move(600, 3); await page.waitForTimeout(450);
      var got = await look(), stands = await page.evaluate(function () { var wire = document.querySelector(".topbar").wire, menu = wireTaps.at.menu.at - wire.x; return !document.querySelector(".nav-back-off") && (wire.brand.word.leg === menu || wire.brand.mark.foot.x === menu); });
      seen++;
      if (Object.keys(got.wrong).length) wrong.push(["with the way back", got.wrong]);
      check(stands, id + ": beside the way back the name stands on the branch of the menu", stands);
    }
    var all = states(how);
    for (var name of Object.keys(all)) {
      for (var step of all[name]) { await page.evaluate(step); await opened(page, step); await page.waitForTimeout(260); }
      var one = await look();
      if (one.counts.lit > 1000 || one.declared.scrolled) seen++; else bare.push([name, one.counts.lit]);
      if (Object.keys(one.wrong).length) wrong.push([name, one.wrong]);
      rings.push(await page.evaluate("document.querySelector('.topbar').wire.last")); if (one.counts.chosen > 100) grounds++; if (one.counts.clock > 100) clocks++;
      if (how.role !== "viewer" && /^(yaml|actions)$/.test(name)) columns.push(await page.evaluate(function () { var wire = Array.prototype.filter.call(document.querySelectorAll("#stages, #does-yaml"), function (one) { return one.offsetHeight; })[0].wire; return wire.way[2][0] + wire.x; }));
      if (how.width > 820 && /^(open|wiki|backups)$/.test(name)) pushed.push.apply(pushed, await page.evaluate(pushedUp));
      if (pictures) await page.screenshot({ path: path.join(pictures, "pixels-" + how.scale + "-" + how.width + (how.role ? "-" + how.role : "") + "-" + name.replace(/\W/g, "-") + ".png"), scale: "device" });
    }
    check(real === how.scale && seen >= Object.keys(all).length - 1, id + ": the page was drawn at the scale of the display, with its line on it", [real, seen, bare]);
    var side = await page.evaluate("wirePx.side / devicePixelRatio"); // Safari lays out in pixels of the page: a sheet that is not a whole number of them is drawn a little too small there
    check(Math.abs(side - Math.round(side)) < .001, id + ": a sheet of the line is whole in the pixels of the page as well", side);
    check(!wrong.length, id + ": no pixel of the line is missing, stray, covered or of a wrong colour, all that is lit hangs together, and there is no gap between it and the ground of the clock and of the view that is chosen, which fades towards the open side", wrong);
    check(new Set(rings).size === 1 && (grounds > 3 || how.role === "viewer") && clocks > 3, id + ": the ring at the account stands in one place all the time", [rings, grounds, clocks]);
    if (how.role !== "viewer") check(columns.length === 2 && columns[0] === columns[1], id + ": beside the form of a definition and beside its YAML the line stands in the same column", columns);
    if (how.width > 820) check(!pushed.length, id + ": at the very end of a page the columns beside it stand where they stood", pushed);
    check(!page.wrong.length, id + ": no script errors", page.wrong);
  } finally { await browser.close(); }
}
var RUNS = [
  { scale: 1.5, width: 1280, height: 640, level: "warn", steps: ["navShowDefinitions('triggers', 'after-welcome')"] }, { scale: 1.25, width: 1536, height: 760, level: "critical", steps: ["navShowDefinitions('triggers', 'after-welcome')", press(LIST_SEARCH)] },
  { scale: 2, width: 390, height: 780, level: "warn", steps: ["navShowDefinitions('triggers', 'after-welcome')", "showDoesView(true, true)"] }, { scale: 1.5, width: 1000, height: 640, level: "warn", steps: ["navShowDefinitions('triggers', 'after-welcome')", "window.scrollTo(0, 300)"] },
  { scale: 1.75, width: 1097, height: 611, level: "critical", steps: ["showHelp()", WIKI_SEARCH] },
  { scale: 3, width: 360, height: 780, level: "warn", steps: ["navShowDefinitions('triggers', 'welcome-kit')"] } // one that is off: the line ends at its switch, and not in it
];
async function runningAt(how) {
  var id = "a new colour at " + how.scale * 100 + " %, " + how.width, browser = await display(how);
  try {
    var page = await openPage(browser, Object.assign({ moves: true, theme: "dark" }, how)), empty = await (await browser.newContext()).newPage();
    await go(page, how.steps);
    var got = await pixels.running(page, empty, how.level, [0, 80, 150, 260, 420, 600, 820, 1100, 1500, 1900, 2400]);
    check(got.ran > 15 && got.worst.count < 60, id + ": while it runs the line covers what it covers at rest, no more and no less", got);
    check(!page.wrong.length, id + ": no script errors", page.wrong);
  } finally { await browser.close(); }
}

// The current from the switch is held at some places of its way: there the line covers what it covers at rest, lit before it and plain
// after it, or the other way round, with its rings and the ground of the view that is chosen.
async function turningAt(how) {
  var id = "the switch at " + how.scale * 100 + " %, " + how.width, browser = await display(how), wrong = [], fronts = 0;
  try {
    var page = await openPage(browser, Object.assign({ moves: true, theme: "dark" }, how)), empty = await (await browser.newContext()).newPage();
    for (var step of ["navShowDefinitions('triggers', 'after-welcome')"].concat(how.steps || [])) { await page.evaluate(step); await page.waitForTimeout(700); }
    await page.waitForFunction(function () { var page = pageWire(); return !page.turns.length && !page.fresh; }, null, { timeout: 20000 }); // the current into the other view has come to its end
    for (var what of ["on", "off", "to and fro"]) for (var part of [.05, .3, .52, .7, .93]) {
      await page.evaluate(function (how) {
        var page = pageWire(), front = how.part * page.whole;
        page.on = how.what === "on";
        page.turns = how.what === "to and fro" ? [{ on: true, front: front }, { on: false, front: Math.max(0, front - 150 * wirePx.scale) }] : [{ on: page.on, front: front }];
        page.draw(); if (page.does) page.does(); drawBackWire();
        Array.from(document.querySelectorAll(".wire")).forEach(function (svg) { var sheet = svg.parentNode.wire; if (sheet && sheet.head) sheet.head.style.display = "none"; }); // the light at its head is more than the line
      }, { what: what, part: part });
      await rest(page);
      var got = await pixels.look(page, empty, { colours: false });
      if (what !== "on") delete got.wrong.loose; // what is still lit hangs on nothing
      if (got.counts.lit > 500 && got.counts.plain > 100) fronts++;
      if (Object.keys(got.wrong).length) wrong.push([what, part, got.wrong]);
    }
    check(fronts > 12, id + ": the current was held at " + fronts + " places");
    check(!wrong.length, id + ": while it runs no pixel of the line is missing, stray or of the other kind", wrong);
    check(!page.wrong.length, id + ": no script errors", page.wrong);
  } finally { await browser.close(); }
}

// ---- the clock: its colour runs along the line ----
async function clock(browser, how) {
  var page = await openPage(browser, { width: how.width || 1280, height: 700, moves: !how.calm }), id = "clock, " + how.name;
  if (how.steps) await go(page, how.steps);
  await page.evaluate(function () { noteSessionRenewed = function () {}; }); // on a slow machine a late answer would give the clock its time back
  function left(ms) { return page.evaluate(function (ms) { sessionClock.sessionEnd = nowMs() + ms; sessionClock.idleEnd = nowMs() + 9e5; paintSessionClock(); }, ms); }
  function look() {
    return page.evaluate(function () {
      var probe = document.createElement("i"), colours = {};
      document.body.appendChild(probe);
      ["--wire-a", "--warn-a", "--out-a", "--wire"].forEach(function (name) { probe.style.color = "var(" + name + ")"; colours[name] = getComputedStyle(probe).color; });
      probe.remove();
      function inks(what, but) { // of what is seen: of the rest Safari may still give the colour from before
        return Array.from(document.querySelectorAll(".wire " + what)).filter(function (one) { return !one.closest(but) && one.closest("svg").parentNode.getClientRects().length; }).map(function (one) { return getComputedStyle(one).stopColor; });
      }
      var stops = inks(".wire-from", ".current"), grounds = inks(".ground-from", ".current, .is-plain");
      return { grounds: Array.from(new Set(grounds)), power: document.documentElement.dataset.power || "ok", drawn: document.querySelectorAll(".current").length, hidden: document.querySelectorAll(".wire [style*='hidden']").length, runs: !!current, line: Array.from(new Set(stops)), colours: colours };
    });
  }
  async function ends(power) { await page.waitForFunction(function (power) { return !current && !document.querySelector(".current") && (document.documentElement.dataset.power || "ok") === power; }, power, { timeout: 20000 }).catch(function () {}); return look(); }
  function all(got, name) { return got.line.length === 1 && got.line[0] === got.colours[name] && got.grounds.length === 1 && got.grounds[0] === got.colours["--wire"] && !got.drawn && !got.hidden; } // every sheet has the colour, the ground of what the line goes around too, and nothing of the run is left
  var got = await look(), was = got.colours["--wire"];
  check(got.power === "ok" && !got.drawn && !got.runs, id + ": nothing runs at first", got);
  // everything inherits from the root, so writing the same there again after every answer made a long list slow
  var written = await page.evaluate(async function () {
    var seen = 0, watch = new MutationObserver(function (all) { seen += all.length; });
    syncBannerOffset(); watch.observe(document.documentElement, { attributes: true }); watch.observe(document.getElementById("session-banner"), { attributes: true, childList: true });
    for (var i = 0; i < 5; i++) { scheduleSessionWarning(); syncBannerOffset(); }
    await new Promise(function (done) { setTimeout(done, 0); }); watch.disconnect();
    return seen;
  });
  check(written === 0, id + ": an answer of the server that changes nothing writes nothing on the root of the page", written);
  await left(100000);
  if (how.calm) {
    got = await look(); check(got.power === "warn" && all(got, "--warn-a"), id + ": the colour is there at once", got);
    for (var state of ["warn", "critical"]) {
      if (state === "critical") await left(20000);
      await page.hover("#session-clock-add"); await page.waitForTimeout(250);
      got = await page.evaluate(function () {
        var add = getComputedStyle(document.getElementById("session-clock-add")), time = getComputedStyle(document.getElementById("session-clock-time"));
        return { power: document.documentElement.dataset.power, sign: add.color, time: time.color, text: getComputedStyle(document.body).color, behind: add.backgroundColor };
      });
      check(got.power === state && got.sign === got.time && got.time !== got.text && got.behind === "rgba(0, 0, 0, 0)", id + ": pointed at, the clock keeps the colour of its state, " + state + ", and gets nothing behind it", got);
    }
  }
  else {
    got = await look();
    glimpse(got.runs && got.drawn > 0 && got.hidden > 0 && got.power === "ok", id + ": two minutes before the end it runs, and the line keeps its colour until then", got);
    if (how.press) {
      var head = page.locator("#stages .stage-head").first(), folded = await head.getAttribute("aria-expanded"); // asks the plugin nothing, which would give the clock more time
      await head.click();
      await page.waitForTimeout(400); // it goes on for longer than that when nobody presses
      got = await look();
      glimpse(!got.runs && got.power === "warn" && all(got, "--warn-a") && await head.getAttribute("aria-expanded") !== folded, id + ": a press ends it and does what it is for", got);
    } else {
      got = await ends("warn");
      check(got.power === "warn" && all(got, "--warn-a") && got.colours["--wire"] !== was, id + ": then all of it is amber, and nothing is left behind", got);
      if (how.full) {
        await left(20000); got = await ends("critical");
        check(got.power === "critical" && all(got, "--out-a"), id + ": in the last half minute red", got);
        await left(590000); got = await ends("ok");
        check(got.power === "ok" && all(got, "--wire-a") && got.colours["--wire"] === was, id + ": with more time its own colour again", got);
      }
    }
  }
  check(!page.wrong.length, id + ": no script errors", page.wrong);
  await page.context().close();
}

// ---- after signing in the page grows out of the name ----
var GROWS = [
  { name: "the Overview", scale: 1.5, width: 1280, height: 640 }, { name: "a trigger", scale: 1.5, width: 1280, height: 640, theme: "dark", before: "navShowDefinitions('triggers', 'after-welcome')", bars: true, same: true }, { name: "one that is off", scale: 1.25, width: 1000, height: 700, before: "navShowDefinitions('commands', 'welcomedemo')", bars: true, same: true }, // the page gets its scrollbar on the way
  { name: "a phone", scale: 2, width: 390, height: 780, theme: "dark" }, { name: "a trigger on a phone", scale: 2, width: 390, height: 780, before: "navShowDefinitions('triggers', 'after-welcome')", same: true }, { name: "the list on a phone", scale: 3, width: 360, height: 780, before: "navShowDefinitions('commands')", same: true },
  { name: "Configs", scale: 1, width: 1920, height: 900, before: "showConfigs()", same: true }, { name: "the Wiki", scale: 1.5, width: 1280, height: 640, before: "showHelp()", same: true }, { name: "Backups", scale: 1.75, width: 1097, height: 600, theme: "dark", before: "openBackups({})" }, { name: "a reader", scale: 1.5, width: 1280, height: 640, role: "viewer", before: "navShowDefinitions('triggers', 'after-welcome')", same: true },
  // scrolled down when the session ended: what is seen of them grows, and nobody waits for what lies above
  { name: "a trigger that is scrolled", scale: 1.5, width: 1280, height: 640, before: "navShowDefinitions('triggers', 'on-join')", down: 300, same: true }, { name: "a trigger that is scrolled, on a tablet", scale: 2, width: 768, height: 700, theme: "dark", before: "navShowDefinitions('triggers', 'on-join')", down: 300, same: true },
  { name: "a trigger that is scrolled, on a phone", scale: 3, width: 360, height: 780, before: "navShowDefinitions('triggers', 'on-join')", down: 300, same: true }, { name: "the end of the list on a phone", scale: 2, width: 390, height: 600, before: "navShowDefinitions('triggers')", down: 9999, same: true },
  { name: "the Wiki far down", scale: 1.5, width: 1280, height: 640, before: "showHelp()", down: 2500, same: true }, { name: "the Wiki far down, on a phone", scale: 2, width: 390, height: 780, theme: "dark", before: "showHelp()", down: 4000, same: true },
  { name: "with a change that is not saved", scale: 1.5, width: 1280, height: 640, draft: true, before: "navShowDefinitions('commands', 'welcome'); rawApi('/api/commands/welcome/actions', { method: 'POST', body: { op: 'add', type: 'message', fields: { message: 'hi' } } })", same: true }
];
// signs in with a link, in a tab where another page may have been open before. hold: the growth is held where it is told to be. calm: nothing grows
async function signIn(browser, how, hold, calm) {
  var context = await browser.newContext(Object.assign({ reducedMotion: how.calm ? "reduce" : "no-preference" }, how.scale ? { viewport: null } : { viewport: { width: how.width, height: how.height || 700 } }));
  await context.addInitScript(function (set) { if (location.protocol !== "http:") return; localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale || "vi", how.theme || "light"]);
  var page = await context.newPage();
  page.wrong = []; page.asked = [];
  page.setDefaultTimeout(30000);
  page.on("pageerror", function (e) { page.wrong.push(String(e)); });
  if (how.before) {
    await page.goto(base + "/dev-login" + (how.role ? "?role=" + how.role : "")); await page.waitForSelector("#ov-players");
    await page.evaluate(how.before); await page.waitForLoadState("networkidle"); await page.waitForTimeout(200);
    if (how.down) { await page.evaluate("scrollTo(0, " + how.down + ")"); await page.waitForTimeout(500); how.kept = await page.evaluate("scrollY"); }
  }
  await page.addInitScript(function (hold) {
    addEventListener("DOMContentLoaded", function () {
      if (typeof growEnd !== "function") return; // the blank page before it
      var ends = growEnd, begins = growPage;
      window.grown = { pages: 0, seen: [], began: 0, lasted: 0 };
      window.growPage = function () { grown.pages++; grown.began = performance.now(); begins(); };
      window.growEnd = function () { if (hold && !grown.free && growing && growing.speed) return; if (growing && growing.speed) grown.lasted = performance.now() - grown.began; ends(); };
      new MutationObserver(function () { grown.seen.push(document.documentElement.dataset.grow || ""); }).observe(document.documentElement, { attributes: true, attributeFilter: ["data-grow"] });
    });
  }, !!hold);
  if (calm) await page.addInitScript(function () { addEventListener("DOMContentLoaded", function () { window.growSeed = window.growPage = function () {}; }); });
  page.on("request", function (one) { if (/\/api\//.test(one.url())) page.asked.push(one.method() + " " + one.url().replace(base, "")); });
  if (how.slow) await page.route(how.slow[0], function (route) { setTimeout(function () { route.continue().catch(function () {}); }, how.slow[1]); });
  await page.goto("about:blank");
  if (!how.stay) await page.goto(base + "/#pair=" + (how.pair || "dev"));
  return page;
}
async function until(page, what, time) { // asked from here: the page itself runs nothing that is given as text
  for (var ends = Date.now() + (time || 8000); Date.now() < ends;) { if (await page.evaluate(what).catch(function () { return false; })) return true; await page.waitForTimeout(20); }
  return false;
}
function grownParts() { // every piece of the line begins where, and when, one of those before it has come. In pixels of the screen
  var it = growing, wrong = [], bar = document.querySelector(".topbar"), gone = bar.getBoundingClientRect().bottom <= 0;
  function under(node) { // what has been scrolled up lies above the window, or under a bar: the lower edge of that
    var holder = node.closest("svg").parentNode, over = holder.closest(".topbar, .nav-rail, .list-head, #detail-back, .grow-over") ? null : holder.closest("#list") ? document.getElementById("list-head") : innerWidth > 820 || !holder.closest("#detail") ? bar : document.getElementById("detail-back");
    return over ? Math.max(0, over.getBoundingClientRect().bottom) * devicePixelRatio : 0;
  }
  var pieces = it.run.pieces.map(function (one) {
    var node = one.line || one.ring, at = node.getScreenCTM(), scale = devicePixelRatio, low = under(node);
    if (one.line) {
      var made = { at: one.at, hair: node.matches(".wire-hair"), of: node.closest("svg").parentNode, way: wireWays(node.getAttribute("d"))[0].map(function (p) { return [(p[0] * at.a + at.e) * scale, (p[1] * at.d + at.f) * scale]; }) }, x = made.way[0][1] < low - 2 ? wireAt(made.way, low) : null;
      if (x !== null) { made.at += wireFar(made.way, [x, low]); made.way = [[x, low]].concat(made.way.filter(function (p) { return p[1] > low; })); made.cut = true; } // it comes out there
      return made.way.some(function (p) { return p[1] >= low - 2; }) ? made : null;
    }
    var box = node.getBBox(), ring = { at: one.at, ring: [((box.x + box.width / 2) * at.a + at.e) * scale, ((box.y + box.height / 2) * at.d + at.f) * scale], r: box.height / 2 };
    return ring.ring[1] >= low ? ring : null;
  }).filter(Boolean), first = Math.min.apply(null, pieces.map(function (one) { return one.at; }));
  // It never begins before the other one is there. It may be late: then what it leads to was not there yet
  function since(one, other, from) { // how long after the other one is at that place it begins, each time that one is there
    if (other.ring) return !one.ring && Math.hypot(other.ring[0] - from[0], other.ring[1] - from[1]) < other.r + 2 ? [one.at - other.at] : [];
    if (one.hair) return other.way.map(function (to, i) {
      var past = i && other.way[i - 1], long = i && Math.hypot(to[0] - past[0], to[1] - past[1]);
      if (!i || Math.min(past[1], to[1]) > from[1] + 3 || Math.max(past[1], to[1]) < from[1] - 3 || Math.abs(from[0] - to[0]) > 20 * devicePixelRatio && Math.abs(to[1] - past[1]) > 3) return NaN;
      return one.at - other.at - wireLong(other.way.slice(0, i)) - (to[1] === past[1] ? Math.abs(from[0] - past[0]) : long * (from[1] - past[1]) / (to[1] - past[1]));
    }).filter(isFinite);
    var far = wireFar(other.way, from), end = other.way[other.way.length - 1];
    if (far === null && one.ring && Math.hypot(end[0] - from[0], end[1] - from[1]) < one.r + 2) far = wireLong(other.way);
    return far === null ? [] : [one.at - other.at - far];
  }
  var late = false;
  pieces.forEach(function (one, place) {
    if (!gone && !place || gone && one.cut && one.at - first < 4) return; // the foot of the V, or, where the top bar has gone, what comes into the window
    var from = one.ring || one.way[0], slack = one.ring ? 2 * one.r + GROW_TWIG * it.speed + 4 : 8 * devicePixelRatio; // a ring comes when the line is at its edge
    var after = [].concat.apply([], pieces.map(function (other) { return other === one ? [] : since(one, other, from); })).filter(function (far) { return far >= -slack; });
    if (!after.length) wrong.push([one.ring ? "ring" : one.hair ? "hair" : "line", one.of && (one.of.id || one.of.className), from.map(Math.round), Math.round(one.at)]);
    else if (Math.min.apply(null, after) > 40 * devicePixelRatio) late = true;
  });
  var parts = Array.from(it.parts.values()).map(function (one) { return one.run.effect.getComputedTiming().endTime; }), from = Math.max(0, it.roots.page ? it.roots.page.at / it.speed : 0);
  return { wrong: wrong, late: late, pieces: pieces.length, parts: it.parts.size, ends: it.run.longest / it.speed, begins: from, all: Math.max.apply(null, parts) - from, at: scrollY };
}
function heldAt(ms) { // all of it as it is so long after it has begun, and how low the line has come: at the menu and the list, and on the page
  window.held = window.held || new Set(); // the browser counts in seconds: what it gives back may differ in the last place
  document.getAnimations().forEach(function (one) { if (Math.abs(one.startTime - growing.began) < .01) held.add(one); if (held.has(one)) { one.pause(); one.currentTime = ms; } });
  growing.parts.forEach(function (one) { one.run.pause(); one.run.currentTime = ms; });
  var gone = ms * growing.speed, scale = devicePixelRatio, open = document.querySelector(".columns"), page = open.offsetHeight && open.wire && open.wire.stop && innerWidth > 820 ? document.getElementById("detail").getBoundingClientRect().left : 0, tips = [0, 0], draft = document.getElementById("draft-panel");
  growing.run.pieces.forEach(function (one) {
    if (!one.line || one.line.matches(".wire-hair") || gone < one.at) return;
    var way = wireWays(one.line.getAttribute("d"))[0], end = wireFrom(way, Math.max(0, wireLong(way) - Math.max(0, one.long - (gone - one.at)))), at = one.line.getScreenCTM(), far = Math.min(one.long, gone - one.at), tip = far >= one.long ? way[way.length - 1] : wireFrom(way, far)[0], x = tip[0] * at.a + at.e, y = tip[1] * at.d + at.f, side = page && x >= page - 3 ? 1 : 0;
    tips[side] = Math.max(tips[side], Math.min(innerHeight, y));
  });
  return new Promise(function (done) { requestAnimationFrame(function () { requestAnimationFrame(function () { done({ tips: tips, page: page * scale, low: document.querySelector(".topbar").getBoundingClientRect().bottom * scale + 1, lane: innerWidth > document.documentElement.clientWidth ? Math.floor(document.documentElement.clientWidth * scale) : 0, bar: draft.offsetHeight ? draft.getBoundingClientRect().top * scale - 1 : 0, scale: scale }); }); }); });
}
async function lowest(empty, picture, at) { // how low something else than the ground is seen, at the left of the page and on it, in CSS pixels. The bar with what is not saved goes over both, and comes with the left. lane: where the window's scrollbar begins
  return empty.evaluate(async function (how) {
    var image = await createImageBitmap(await (await fetch("data:image/png;base64," + how[0])).blob()), canvas = new OffscreenCanvas(image.width, image.height), pen = canvas.getContext("2d", { willReadFrequently: true });
    pen.drawImage(image, 0, 0);
    var data = pen.getImageData(0, 0, image.width, image.height).data, at = how[1], from = Math.ceil(at.low), wide = at.lane || image.width, ground = at.ground || [0, 1, 2].map(function (c) { return data[((image.height - 2) * image.width + Math.round(image.width / 2)) * 4 + c]; });
    function low(left, right, end) { for (var y = (end || image.height) - 1; y >= from; y--) for (var x = left; x < right; x++) { var i = (y * image.width + x) * 4; if (Math.abs(data[i] - ground[0]) + Math.abs(data[i + 1] - ground[1]) + Math.abs(data[i + 2] - ground[2]) > 24) return y / at.scale; } return 0; }
    return { ground: ground, seen: at.page ? [low(0, Math.round(at.page) - 2), low(Math.round(at.page) + 2, wide, Math.floor(at.bar))] : [low(0, wide), 0] };
  }, [picture.toString("base64"), at]);
}
async function steady(page) { // the icons are at rest, and two pictures in a row are the same
  await until(page, function () { return document.getAnimations().every(function (one) { return one.playState !== "running" || one.effect.getComputedTiming().iterations === Infinity; }); });
  for (var i = 0, last = null; i < 6; i++) { var next = await page.screenshot({ scale: "device" }); if (last && next.equals(last)) break; last = next; }
  return next;
}
async function growsAt(how) {
  var id = "signed in, " + how.name + " at " + how.scale * 100 + " %, " + how.width, browser = await display(how);
  try {
    var page = await signIn(browser, how, true), empty = await (await browser.newContext()).newPage(), early = [], looks = 0, ground = null;
    await page.waitForFunction(function () { return window.growing && growing.speed && growing.roots.page && growing.roots.page.ready; }).catch(function () {});
    await page.waitForLoadState("networkidle"); await page.waitForTimeout(300); // all is there, and has its place
    var got = await page.evaluate(grownParts);
    glimpse(got.pieces > (how.down ? 0 : 5) && got.parts > 8 && !got.wrong.length, id + ": each piece of the line begins where another has come to, and not before", got);
    if (how.down) check(Math.abs(got.at - how.kept) < 2 && got.at > 5, id + ": it is where it was", [got.at, how.kept]);
    soon((how.down ? got.all : got.ends) < 4500, id + ": it is everywhere soon", got);
    if (process.env.VC_LINE_TIMES) console.log(id, JSON.stringify(got));
    for (var ms of [120, 400, 520, 640, 760, 880, 1040, 1200, 1400, 1600, 1800, 2000]) { // of the time config.yaml brings
      var at = await page.evaluate(heldAt, ms), low = await lowest(empty, await page.screenshot({ scale: "device" }), Object.assign(at, { ground: ground }));
      ground = low.ground; // that of the first one, where only the name is seen
      low.seen.forEach(function (y, side) { looks++; if (y > Math.max(at.tips[side], at.low / at.scale) + (ms < 360 ? 2 : 130)) early.push([ms, side ? "the page" : "the rest", "seen down to " + Math.round(y), "the line is at " + Math.round(at.tips[side])]); });
      if (pictures) await page.screenshot({ path: path.join(pictures, "grow-" + how.name.replace(/\W/g, "-") + "-" + String(ms).padStart(4, "0") + ".png"), scale: "device" });
    }
    glimpse(got.late || early.length * 10 <= looks, id + ": nothing is seen before the line has come to it", early); // what came late had another plan before: it cannot be turned back
    // the end of it is the page as it is
    await page.evaluate(function () { grown.free = true; growEnd(); document.getElementById("session-clock-time").style.visibility = "hidden"; });
    await page.waitForTimeout(500);
    var left = await page.evaluate(function () { return { grow: document.documentElement.dataset.grow, drawn: document.querySelectorAll(".current, .grow-over").length, hidden: document.querySelectorAll(".wire [style*='hidden']").length, runs: document.getAnimations().filter(function (one) { return held.has(one); }).length, growing: !!growing }; });
    check(left.grow === undefined && !left.drawn && !left.hidden && !left.runs && !left.growing, id + ": nothing of it is left", left);
    var after = await steady(page);
    await page.evaluate("drawWires()"); await rest(page);
    var drawn = await steady(page), other = null, high = [await page.evaluate("document.documentElement.scrollHeight")];
    if (how.same) { // what does not tell the time looks the same as without all that, in a browser that has gone the same way: on Linux the next page of the same browser can have letters of other heights
      var second = await display(how);
      try {
        var still = await signIn(second, how.draft ? Object.assign({}, how, { before: how.before.split(";")[0] }) : how, false, true); // the change is there already
        await still.waitForSelector("#workspace:not(.hidden)"); await still.waitForLoadState("networkidle"); await still.waitForTimeout(700);
        await still.evaluate(function () { document.getElementById("session-clock-time").style.visibility = "hidden"; }); await rest(still);
        other = await steady(still); high.push(await still.evaluate("document.documentElement.scrollHeight"));
      } finally { await second.close(); }
    }
    var differ = [await pixels.differ(empty, after, drawn), other ? await pixels.differ(empty, after, other, true) : 0];
    if (pictures) [["after", after], ["drawn", drawn], ["other", other]].forEach(function (one) { if (one[1]) fs.writeFileSync(path.join(pictures, "grow-" + how.name.replace(/\W/g, "-") + "-" + one[0] + ".png"), one[1]); });
    glimpse(differ.every(function (one) { return !one || one.count < 200; }), id + ": and the page is the same as without it", differ.concat({ high: high }));
    check(!page.wrong.length, id + ": no script errors", page.wrong);
  } finally { await browser.close(); }
}
function calmPage() { // all of it is there, and nothing hides it
  var hidden = [];
  document.querySelectorAll("#workspace :is(section, header, button, li, h1, h2, h3, p, ul), .topbar *, .foot").forEach(function (one) { if (one.getClientRects().length && getComputedStyle(one).opacity === "0" && !one.closest(".list-ends, .search-field, .row-preset, .list-hide, .locale-select, .nav-back, .brand, .offscreen, svg") && hidden.length < 5) hidden.push(one.id || one.className || one.tagName); });
  return { grow: document.documentElement.dataset.grow, growing: !!growing, pages: grown.pages, seen: grown.seen, drawn: document.querySelectorAll(".current, .grow-over").length, hidden: hidden };
}
async function growWhen(browser) { // when it is played, what ends it, and that nobody waits for it
  var page = await signIn(browser, { width: 1280 }), got;
  await until(page, "grown.lasted > 0");
  got = await page.evaluate(calmPage); got.lasted = await page.evaluate("grown.lasted");
  check(got.pages === 1 && got.lasted < 6000 && !got.growing && !got.grow && !got.drawn && !got.hidden.length, "signed in: the page has grown, and is at rest by itself", got);
  var asked = page.asked.slice().sort(), calm = await signIn(browser, { width: 1280, calm: true });
  await calm.waitForSelector("#ov-players"); await calm.waitForLoadState("networkidle");
  got = await calm.evaluate(calmPage);
  check(!got.seen.join("") && !got.growing && !got.hidden.length, "signed in, without motion: the page is there at once", got);
  await page.waitForTimeout(300);
  check(JSON.stringify(asked) === JSON.stringify(calm.asked.slice().sort()), "signed in: it asks the plugin for the same as without it", [asked, calm.asked]);
  await calm.context().close();
  await page.reload(); await page.waitForSelector("#ov-players"); await page.waitForTimeout(150);
  got = await page.evaluate(calmPage);
  check(!got.pages && !got.seen.join("") && !got.hidden.length, "signed in: a page that is loaded again is there at once", got);
  check(!page.wrong.length, "signed in: no script errors", page.wrong);
  await page.context().close();
  for (var act of [["a press", async function () { await page.mouse.click(60, 160); }, "state.kind === 'triggers' && !state.overviewOpen"], ["a key", async function () { await page.keyboard.press("Tab"); }, "document.activeElement !== document.body"], ["the wheel", async function () { await until(page, "document.documentElement.scrollHeight > innerHeight + 40", 2000); await page.mouse.wheel(0, 240); }, "scrollY > 0"], ["another size of the window", async function () { await page.setViewportSize({ width: 1100, height: 620 }); }, "innerWidth === 1100"]]) {
    page = await signIn(browser, { width: 1280, height: 620 });
    await until(page, "grown.began > 0 && performance.now() - grown.began > 120 && !!growing");
    await act[1]();
    await until(page, "!growing", 3000);
    var lasted = await page.evaluate("grown.lasted"), does = await until(page, act[2], 2000);
    await page.waitForTimeout(350);
    got = await page.evaluate(calmPage);
    check(lasted > 0 && does && !got.growing && !got.grow && !got.drawn && !got.hidden.length, "signed in: " + act[0] + " does what it is for, and nothing of the growth is left", [lasted, does, got]);
    soon(lasted < 1100, "signed in: " + act[0] + " ends it", lasted);
    await page.context().close();
  }
}
async function firstPaint(browser) { // before the scripts run, and until it is known what the page shows, only the name is seen
  function seen() { // the words that are seen, whatever the scripts have done
    var words = [], walk = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
    while (walk.nextNode()) {
      var one = walk.currentNode.parentElement, box = one.getBoundingClientRect(), clear = 1;
      if (!walk.currentNode.data.trim() || !one.checkVisibility() || box.width < 2 || one.closest("script, option, .offscreen, .brand-word")) continue;
      for (var at = one; at; at = at.parentElement) clear *= getComputedStyle(at).opacity;
      if (clear > 0) words.push(walk.currentNode.data.trim().slice(0, 40));
    }
    return { words: words, tools: +getComputedStyle(document.querySelector(".topbar-tools")).opacity, edge: getComputedStyle(document.querySelector(".topbar")).borderBottomColor };
  }
  var page = await (await browser.newContext({ viewport: { width: 1280, height: 700 } })).newPage();
  await page.route(/\/js\//, function (route) { route.abort(); });
  await page.goto(base + "/");
  var got = await page.evaluate(seen);
  check(!got.words.length && got.tools === 0 && got.edge === "rgba(0, 0, 0, 0)", "the first paint: nothing is seen that changes again when the scripts run", got);
  await page.context().close();
  page = await signIn(browser, { width: 1280, before: "showConfigs()", slow: [/\/api\/session$/, 3000], stay: true });
  await page.goto(base + "/");
  var first = await page.evaluate(seen), came = await until(page, function () { return getComputedStyle(document.querySelector(".topbar-tools")).opacity === "1"; }), then = await page.evaluate("document.getElementById('workspace').classList.contains('hidden')");
  await page.waitForSelector("#configs-host h2, #configs-host h3"); got = await page.evaluate(seen);
  glimpse(!first.words.length && !first.tools && came && then && got.tools === 1 && got.words.length > 20, "loaded again, a slow answer: the name, soon the tools, and then all of it", [first, came, then, got.words.length]);
  await page.context().close();
}
async function latePlace(browser) { // a page that was scrolled is back there when what it shows arrives after a long time, but not when somebody has done something meanwhile
  for (var key of [null, "Shift"]) {
    var page = await signIn(browser, { width: 1280, before: "navShowWiki('editor')", down: 2400, slow: [/\/wiki\/\w+\/editor\.md/, 4000] });
    await until(page, "typeof nav === 'object' && nav.restoring"); await page.waitForTimeout(2300);
    var early = await page.evaluate("[scrollY, document.documentElement.scrollHeight < 2400]");
    if (key) await page.keyboard.press(key);
    await page.waitForSelector("#wiki-article h2"); await page.waitForTimeout(400);
    var got = await page.evaluate("scrollY");
    glimpse(early[0] < 5 && early[1] && Math.abs(got - (key ? 0 : 2400)) < 5, "a scrolled page that comes late: " + (key ? "it stays where it is when a key was pressed" : "it is back at its place"), [early, got]);
    await page.context().close();
  }
}
async function samePlace(how) { // and soon, each time it is loaded: at the very end of a page too, which lies between two pixels
  var browser = await display(how), places = [], waits = [];
  try {
    var page = await signIn(browser, how);
    await page.addInitScript(function () {
      addEventListener("DOMContentLoaded", function () {
        if (typeof navRestoreScroll !== "function") return;
        var goes = navRestoreScroll; window.back = {};
        window.navRestoreScroll = function (y, done) { if (!back.from) back.from = performance.now(); goes(y, done); };
        requestAnimationFrame(function look() { if (scrollY > 5) back.came = performance.now(); else requestAnimationFrame(look); });
      });
    });
    for (var i = 0; i < 3; i++) {
      if (i) { await page.reload(); await until(page, "typeof back === 'object' && !!back.came", 4000); waits.push(await page.evaluate("Math.round(back.came - back.from)")); }
      await page.waitForLoadState("networkidle"); await page.waitForTimeout(700);
      places.push(await page.evaluate("scrollY"));
    }
    check(how.kept > 5 && places.every(function (y) { return Math.abs(y - how.kept) < 2; }), "loaded again, " + how.name + " at " + how.scale * 100 + " %: it is at its place", [how.kept, places]);
    soon(waits.every(function (ms) { return ms < 1700; }), "loaded again, " + how.name + " at " + how.scale * 100 + " %: and it is there soon", waits);
    check(!page.wrong.length, "loaded again, " + how.name + ": no script errors", page.wrong);
  } finally { await browser.close(); }
}
async function growElse(browser) { // the other ways in, answers that take long, and a long list
  var page = await signIn(browser, { width: 1280, pair: "wrong" }), got;
  await page.waitForSelector("#gate:not(.hidden)"); await page.waitForTimeout(150);
  got = await page.evaluate(calmPage);
  check(!got.pages && !got.growing && !got.grow && !got.drawn && !got.hidden.length, "a link that is not valid: the page for signing in is there, all of it", got);
  await page.fill("#gate input", base + "/#pair=dev-pairing-token"); await page.keyboard.press("Enter");
  await until(page, "grown.lasted > 0");
  got = await page.evaluate(calmPage);
  check(got.pages === 1 && !got.growing && !got.drawn && !got.hidden.length, "signed in through that page: it grows as well", got);
  check(!page.wrong.length, "signed in through that page: no script errors", page.wrong);
  await page.context().close();
  // an answer that takes long: after a moment it says that it is loading, then the page grows, and that is all the longer it takes
  page = await signIn(browser, { width: 1280, slow: [/\/api\/overview/, 5000] });
  await until(page, "grown.began > 0"); await page.waitForTimeout(200);
  var first = await page.evaluate(function () { return getComputedStyle(document.querySelector("#overview-host")).opacity; });
  await until(page, "performance.now() - grown.began > 3400");
  var then = await page.evaluate(function () { var one = document.querySelector("#overview-host [role=status]"); return { opacity: getComputedStyle(one.closest("section")).opacity * getComputedStyle(one).opacity, words: one.textContent }; });
  await page.waitForSelector("#ov-players"); var came = await page.evaluate("performance.now() - grown.began");
  await until(page, "grown.lasted > 0"); got = await page.evaluate(calmPage); got.after = await page.evaluate("grown.lasted") - came;
  glimpse(first === "0" && then.opacity > .9 && then.words && got.after < 4000 && !got.hidden.length && !got.grow, "signed in, a slow answer: it says that it is loading, and grows when it is there", [first, then, got]);
  await page.context().close();
  page = await signIn(browser, { width: 1280, slow: [/\/api\/overview/, 20000] });
  await page.evaluate("GROW_END = 1800"); await until(page, "grown.lasted > 0", 5000);
  got = await page.evaluate(calmPage);
  check(got.pages === 1 && !got.growing && !got.grow && !got.hidden.length, "signed in, no answer: all that is there is seen after a while", got);
  await page.context().close();
  // with 2,000 definitions, and one of the last ones open
  page = await signIn(browser, { width: 1280, before: "navShowDefinitions('commands', 'showcase')" });
  await until(page, "grown.lasted > 0"); await page.waitForLoadState("networkidle");
  var ms = await page.evaluate(function () {
    var one = state.items[0], times = [];
    state.items = Array.from({ length: 2000 }, function (_, i) { return Object.assign({}, one, { name: "c" + i, file: "commands/f" + Math.floor(i / 5) + ".yml" }); });
    var list = [];
    function timed(times, run) { var began = performance.now(); run(); document.body.offsetWidth; times.push(Math.round(performance.now() - began)); }
    for (var i = 0; i < 7; i++) {
      timed(list, function () { lastListSignature = null; renderList({ items: state.items, total: 2000 }); });
      timed(times, growPage);
      growEnd();
    }
    return { list: list, grows: times };
  });
  soon(Math.min.apply(null, ms.grows) < Math.min.apply(null, ms.list), "signed in, 2,000 definitions: it takes less than the list itself", ms);
  check(!page.wrong.length, "signed in, 2,000 definitions: no script errors", page.wrong);
  await page.context().close();
}

// ---- the list of the Wiki's pages ----
// The line goes down its edge to the open page. That is in view, however it was opened, and the edge stands still while the pages scroll.
async function wikiList(browser, how) {
  var page = await openPage(browser, how), id = how.width + " Wiki's list", wide = how.width > 820, wrong = [];
  function look() {
    return page.evaluate(function () {
      var nav = document.querySelector("#help-host .wiki-nav"), pages = nav.querySelector(".wiki-pages"), open = pages.querySelector(".active"), row = open && open.getBoundingClientRect(), view = pages.getBoundingClientRect(), box = nav.getBoundingClientRect(), field = nav.querySelector(".search-field"), glass = getComputedStyle(field, "::before");
      var wire = nav.wire, find = nav.querySelector(".wiki-search").wire, scale = devicePixelRatio, ring = wire.stops[0], under = find.stops[0];
      [wire, find].forEach(function (one) { placeWire(one, one.high); });
      return { open: open && open.dataset.wikiPage, seen: !!row && row.top >= view.top - 1 && row.bottom <= view.bottom + 1, ring: ring ? [(ring.x + wire.x) / scale - box.right, (ring.y + wire.y) / scale - (row.top + row.bottom) / 2] : null, lit: wire.lits.length, scrolled: pages.scrollTop, page: scrollY,
        find: under ? (under.x + find.x) / scale - field.getBoundingClientRect().left - parseFloat(glass.left) - parseFloat(glass.width) / 2 : null, edge: [box.top - document.querySelector(".topbar").getBoundingClientRect().bottom, innerHeight - box.bottom], hangs: !!wireTaps.at.wiki };
    });
  }
  function near(at, by) { return at !== null && Math.abs(at) <= by; }
  async function open(name, how, steps) {
    await go(page, steps);
    var got = await look();
    if (got.open !== name || (wide ? !got.seen || !got.ring || !near(got.ring[0], 1.5) || !near(got.ring[1], 1) || !near(got.edge[0], .1) || !near(got.edge[1], 1) : got.ring || got.lit || got.hangs)) wrong.push([how, got]);
    return got;
  }
  await open("overview", "the tab", tab("help-tab"));
  await open("backups", "the list", (wide ? "" : "document.getElementById('wiki-pages-toggle').click(); ") + "document.querySelector('.wiki-nav-item[data-wiki-page=backups]').click()");
  var far = await open("chains", "a link, far down in the list", "openWikiPage('chains')");
  if (wide && !far.scrolled) wrong.push(["the list was not scrolled", far]);
  await open("chains", "the page scrolled to its end", "scrollTo(0, 1e6)");
  await open("overview", "a link, back to the top", "openWikiPage('overview')");
  await open("examples", "the last one, in the other language", ["openWikiPage('examples')", "setLocale('" + (how.locale === "en" ? "vi" : "en") + "')"]);
  check(!wrong.length, id + ": the line goes down its edge to the open page, which is in view however it was opened; folded there is none", wrong);
  if (wide) {
    await go(page, "document.querySelector('.wiki-pages').scrollTop = 0");
    var away = await look();
    check(!away.seen && !away.ring && away.lit === 1, id + ": a page that has been scrolled out of it has no ring, and the line goes on to there", away);
    await go(page, "openWikiPage('overview')");
  }
  // the search over it: a branch of that line, or on a narrow page of the one in the top bar
  await go(page, WIKI_SEARCH);
  var used = await look();
  await page.keyboard.type("relay"); await until(page, "!document.querySelector('#help-host .wiki-nav-item.active')"); await rest(page);
  var found = await look();
  await page.keyboard.press("Escape"); await page.keyboard.press("Escape"); await rest(page); // the first one takes the words away
  var left = await look();
  check(used.find !== null && (!wide || near(used.find, 1) && used.ring) && used.hangs && found.find !== null && !found.ring && left.find === null && !!left.ring === wide && left.hangs === wide, id + ": the search over it is on the line for as long as it is used", [used, found, left]);
  if (wide) { // a window that is pulled narrow and wide again
    await page.setViewportSize({ width: 700, height: 700 }); await go(page, "void 0");
    var narrow = await look();
    await page.setViewportSize({ width: how.width, height: how.height || 800 }); await go(page, "void 0");
    var again = await look();
    check(!narrow.lit && !narrow.ring && !narrow.hangs && again.ring && near(again.ring[0], 1.5) && near(again.ring[1], 1), id + ": where it is folded nothing of the line is left, and then it is there again", [narrow, again]);
  }
  check(!page.wrong.length, id + ": no script errors", page.wrong);
  await page.context().close();
}

// ---- the contents of a Wiki page ----
function lastLit(host) { // what is on the screen is lit; what is read is the first of it
  var all = Array.from(document.querySelectorAll(host + " .wiki-outline-link")), on = all.indexOf(document.querySelector(host + " .wiki-outline-link[aria-current]"));
  return { all: all.length, on: on, seen: all[all.length - 1].parentNode.classList.contains("is-seen"), near: on >= all.length - 4 };
}
async function outline(browser, how) {
  var page = await openPage(browser, how), id = how.width + " Wiki", host = "#wiki-article";
  await go(page, [tab("help-tab"), "openWikiPage('editor')"]);
  await page.waitForSelector(host + " .wiki-outline-link", { state: "attached" });
  function now() { return page.evaluate(function (host) { var link = document.querySelector(host + " .wiki-outline-link[aria-current]"); return link ? link.textContent.trim() : ""; }, host); }
  var list = await page.evaluate(function (host) { return { heads: Array.from(document.querySelectorAll(host + " .wiki-heading")).filter(function (h) { return /^H[34]$/.test(h.tagName); }).length, links: document.querySelectorAll(host + " .wiki-outline-link").length, inner: document.querySelectorAll(host + " .is-inner").length, folded: !!document.querySelector(host + " .wiki-outline-bar").getClientRects().length }; }, host);
  check(list.links >= 20 && list.links === list.heads && list.inner > 5, id + ": the contents list every heading, the inner ones too", list);
  check(list.folded === (how.width < 1200), id + ": beside the page where there is room, else folded into a line over it", list);
  var wrong = await page.evaluate(async function (how) {
    var host = how[0], folded = how[1], bad = [], heads = Array.from(document.querySelectorAll(host + " .wiki-heading")).filter(function (h) { return /^H[34]$/.test(h.tagName); }), links = Array.from(document.querySelectorAll(host + " .wiki-outline-link"));
    function look(i) {
      var on = links.indexOf(document.querySelector(host + " .wiki-outline-link[aria-current]")), ends = scrollY + innerHeight >= document.documentElement.scrollHeight - 2;
      if (on !== i && !ends) return [i, on];
      if (folded) return null;
      var ring = document.querySelector(host + " .wiki-outline-ring").getBoundingClientRect(), row = links[on].parentNode.getBoundingClientRect();
      return ring.top < row.top - 1 || ring.bottom > row.top + 28 || ring.right > links[on].getBoundingClientRect().left + parseFloat(getComputedStyle(links[on]).paddingLeft) ? ["the ring is not at it", on, ring.top - row.top, ring.right] : null;
    }
    for (var i = 0; i < heads.length; i += 3) {
      heads[i].scrollIntoView();
      for (var left = 15, found; left && (left === 15 || found); left--) { await new Promise(function (done) { setTimeout(done, 90); }); found = look(i); } // beside the page its ring has a way to go
      if (found) bad.push(found);
    }
    return bad;
  }, [host, list.folded]);
  check(!wrong.length, id + ": it follows what is read", wrong);
  await page.evaluate("scrollTo(0, document.documentElement.scrollHeight)");
  await page.waitForTimeout(200);
  var end = await page.evaluate(lastLit, host);
  check(end.seen && end.near, id + ": at the end of the page the last heading is lit", end);
  await page.evaluate("scrollTo(0, 0)");
  if (list.folded) await page.click(host + " .wiki-outline-bar");
  var chosen = page.locator(host + " .wiki-outline-link").nth(9), name = (await chosen.textContent()).trim();
  await chosen.click();
  await page.waitForTimeout(700);
  var seat = await page.evaluate(function (host) {
    var head = Array.from(document.querySelectorAll(host + " .wiki-heading")).filter(function (h) { return /^H[34]$/.test(h.tagName); })[9].getBoundingClientRect(), bar = document.querySelector(".topbar").getBoundingClientRect().bottom, line = document.querySelector(host + " .wiki-outline-bar").getBoundingClientRect();
    return { top: head.top, under: Math.max(0, bar, line.height ? line.bottom : 0), open: !!document.querySelector(host + " .wiki-outline.open") };
  }, host);
  check(await now() === name && seat.top >= seat.under - 1 && seat.top < 200 && !seat.open, id + ": a press goes there, and the heading is under nothing", [await now(), name, seat]);
  await go(page, "openWikiPage('overview')");
  await page.waitForSelector(host + " .wiki-heading > .wiki-step");
  var steps = await page.evaluate(function (host) { return { numbers: Array.from(document.querySelectorAll(host + " .wiki-heading > .wiki-step")).map(function (one) { return one.textContent; }).join(), ids: Array.from(document.querySelectorAll(host + " .wiki-heading")).map(function (one) { return one.id; }).filter(function (one) { return /^\d|-\d-/.test(one); }) }; }, host);
  check(steps.numbers === "1,2" && !steps.ids.length, id + ": what is done in steps has its numbers, and its links are without them", steps);
  if (how.width > 820) {
    await go(page, ["navShowDefinitions('commands', 'showcase')", "openWikiFloat('editor', null, true)"]);
    await page.waitForSelector(".wiki-float .wiki-outline-link", { state: "attached" });
    await page.evaluate(function () { var box = document.querySelector(".wiki-float .wiki-article"); while (box && box.scrollHeight <= box.clientHeight + 1) box = box.parentElement; box.scrollTop = box.scrollHeight; });
    await page.waitForTimeout(200);
    var floating = await page.evaluate(lastLit, ".wiki-float");
    check(floating.all === list.links && floating.seen && floating.near, id + ": it follows in the floating Wiki too", floating);
  }
  check(!page.wrong.length, id + ": no script errors", page.wrong);
  await page.context().close();
}

// How Weditor looks is for config.yaml to say (editor.look): the mock server writes on the page what the plugin would
async function looksAs(how) {
  function set(look) { return new Promise(function (done, wrong) { http.get(base + "/__mock/look?" + new URLSearchParams(look), function (res) { res.resume(); res.on("end", done); }).on("error", wrong); }); }
  var browser = await playwright.chromium.launch(), page, got;
  function contrast(all) { // of what the page has made of the colours, against the page. Runs in the page
    var style = getComputedStyle(document.documentElement), ground = style.getPropertyValue("--panel").trim();
    return all.map(function (name) { var tone = style.getPropertyValue(name).trim(); return [name, tone, lookContrast(tone, ground)]; });
  }
  async function shown(name) { await page.waitForSelector(name); await page.waitForLoadState("networkidle"); await rest(page); }
  try {
    // ---- colours ----
    await set({ normal: "#8b5cf6 #ec4899", warning: "#ffff00", critical: "#0a0a40 #ff0000" });
    for (var theme of ["dark", "light"]) {
      page = await openPage(browser, { width: 1280, theme: theme });
      got = await page.evaluate(contrast, ["--ok-a", "--ok-on", "--ok-b", "--warn-a", "--warn-on", "--warn-b", "--out-a", "--out-on", "--out-b", "--warn-ink", "--out-ink"]);
      check(got.every(function (one) { return one[2] >= (/ink/.test(one[0]) ? 4.5 : 2.99); }), "its look, " + theme + ": colours of one's own are seen on the page, however pale or dark they are", got);
      check(got[0][1] === "#8b5cf6" && got[2][1] === "#ec4899", "its look, " + theme + ": and one that can be seen stays as it is", got);
      got = await page.evaluate(function () { return ["ok", "warn", "critical"].map(function (level) { document.documentElement.dataset.power = level; return getComputedStyle(document.querySelector(".wire-from")).stopColor; }); });
      check(new Set(got).size === 3 && got[0] === "rgb(139, 92, 246)", "its look, " + theme + ": the line has them, a state each", got);
      check(!page.wrong.length, "its look, " + theme + ": no script errors", page.wrong);
      await page.context().close();
    }
    await set({ normal: "auto", warning: "auto", critical: "auto" });
    page = await openPage(browser, { width: 1280, theme: "dark" });
    got = await page.evaluate(function () { return [getComputedStyle(document.querySelector(".wire-from")).stopColor, getComputedStyle(document.documentElement).getPropertyValue("--accent").trim(), LOOK.colors.normal]; });
    check(got[0] === "rgb(44, 202, 242)" && got[2] === "auto", "its look: auto is Weditor's own", got);
    // what is written in the tab, and what is made of it
    got = await page.evaluate(function () {
      return [["auto", 0], ["#2fb5ea", 1], ["#FFF", 1], [" #2fb5ea  #3ddc84 ", 2], ["#2fb5ea,#3ddc84", 2], ["red", null], ["", null], ["#12345", null], ["#111 #222 #333", null], ["auto #111", null]].filter(function (one) { var is = lookColours(one[0]); return (is && is.length) !== one[1]; })
        .concat([["0", 0], ["0s", 0], ["2.5s", 2500], ["800ms", 800], ["10s", 10000], ["11s", null], ["3", null], ["soon", null], ["", null]].filter(function (one) { return lookTime(one[0]) !== one[1]; }));
    });
    check(!got.length, "its look: a colour and a time are read as the plugin reads them", got);
    await page.evaluate("showConfigs()"); await shown(".look-line");
    got = await page.evaluate(function () {
      function pick(at, colour) { var one = document.querySelectorAll(".look-swatch")[at]; one.value = colour; one.dispatchEvent(new Event("input", { bubbles: true })); return document.getElementById("config-editor-look-colors-normal").value; }
      var line = document.querySelector(".look-line"), before = getComputedStyle(line.querySelector(".wire-from")).stopColor, words = [pick(0, "#8b5cf6"), pick(1, "#ec4899"), pick(0, "#00ffff")];
      return { words: words, before: before, after: getComputedStyle(line.querySelector(".wire-from")).stopColor, page: getComputedStyle(document.querySelector(".topbar .wire-from")).stopColor, lines: document.querySelectorAll(".look-line .wire-end, .look-line .is-end").length, edited: configEditedKeys() };
    });
    check(got.words.join("|") === "#8b5cf6|#8b5cf6 #ec4899|#00ffff #ec4899" && got.edited.join() === "editor.look.colors.normal", "its look: a colour that is picked is written, the first for all of the line until the other end has its own", got);
    check(got.before === "rgb(44, 202, 242)" && got.after === "rgb(0, 255, 255)" && got.page === got.before && got.lines === 3, "its look: the piece of the line over it shows it, and the page itself does not before it is applied", got);
    // ---- the time in which the page grows ----
    await page.context().close();
    async function grows(look) { // how long, or -1 when it did not
      await set(look);
      var one = await signIn(browser, { width: 1280 });
      await one.waitForSelector("#ov-players"); await until(one, "!growing", 9000); await one.waitForTimeout(150);
      var all = await one.evaluate("grown.pages && grown.lasted ? grown.lasted : -1"), left = await one.evaluate(calmPage);
      if (left.grow || left.drawn || left.hidden.length || one.wrong.length) all = [all, left, one.wrong];
      await one.context().close();
      return all;
    }
    var times = [await grows({ grow: 0 }), await grows({ grow: 700 }), await grows({ grow: 3500 })];
    check(times[0] === -1 && times[1] > 0 && times[2] > times[1] + 1500, "its look: the page grows as long as it is told, and not at all for 0", times);
    glimpse(Math.abs(times[1] - 700) < 500 && Math.abs(times[2] - 3500) < 900, "its look: and that is about the time", times);
    // ---- nothing moves, or only does not slide ----
    async function moves(look, act) { // how many places the ring of the menu is seen at, whether a light runs, and how long a button takes to change its colour
      await set(look);
      var one = await openPage(browser, { width: 1280, moves: true });
      var all = await one.evaluate(async function () {
        var at = new Set(), light = false;
        document.getElementById("configs-tab").click();
        for (var i = 0; i < 40; i++) { await new Promise(requestAnimationFrame); at.add(JSON.stringify(document.querySelector(".nav-rail").wire.stops)); }
        surgeLine();
        for (i = 0; i < 10; i++) { await new Promise(requestAnimationFrame); light = light || !!surge; }
        return { places: at.size, light: light, fades: getComputedStyle(document.querySelector(".tab")).transitionDuration, game: systemReducesMotion(), still: prefersReducedMotion() };
      });
      all.wrong = one.wrong;
      await one.context().close();
      return all;
    }
    got = [await moves({ grow: 2500 }), await moves({ sliding: "false" }), await moves({ sliding: "true", animations: "false" })];
    check(got[1].places <= 2 && got[1].light && got[2].places <= 2 && !got[2].light && got[2].still && /^0s(, 0s)*$/.test(got[2].fades), "its look: without sliding the line is there at once, and without animations nothing moves at all", got);
    check(!got[2].game && !/^0s(, 0s)*$/.test(got[1].fades), "its look: what is shown of the game still moves then, and without sliding a colour still fades", got);
    glimpse(got[0].places > 3 && got[0].light, "its look: as it comes the line slides, and a light runs", got);
    check(got.every(function (one) { return !one.wrong.length; }), "its look: no script errors", got);
  } finally { await set({ grow: 2500, animations: "true", sliding: "true", normal: "auto", warning: "auto", critical: "auto" }); await browser.close(); }
}

(async function () {
  var browser;
  try { browser = await playwright.chromium.launch(); } catch (e) { skip("no Chromium for playwright (" + String(e.message).split("\n")[0] + ")"); }
  var server = await startServer(), jobs = [], displays = [], last = []; // displays: these have a browser each. last: this one changes what the others would see
  function add(part, name, run, where) { if (wanted.indexOf(part) >= 0 && name.indexOf(process.env.VC_LINE_ONLY || "") >= 0) (where || jobs).push([name, run]); }
  SIZES.forEach(function (how) { add("pages", how.width + " px", function () { return pagesAt(browser, how); }); });
  [{ width: 1280 }, { width: 390, locale: "en" }, { width: 320, locale: "vi" }].forEach(function (how) { add("bar", "top bar at " + how.width, function () { return topBar(browser, how); }); });
  [1280, 390].forEach(function (width) { add("list", "list at " + width, function () { return listLine(browser, width); }); });
  [{ width: 1280 }, { width: 900 }, { width: 390 }, { width: 1280, role: "viewer" }].forEach(function (how) { add("way", "the way at " + how.width, function () { return wayThroughThePage(browser, how); }); });
  [{ width: 1280 }, { width: 390 }, { width: 1280, height: 680, bars: true }].forEach(function (how) { add("way", "from tab to tab at " + how.width + (how.bars ? ", with a scrollbar" : ""), function () { return slides(browser, how, slidesIn); }); });
  [{ width: 1280, height: 800 }, { width: 1000, height: 480, bars: true }].forEach(function (how) { add("list", "the light in the list at " + how.width, function () { return slides(browser, how, slidesInList); }); });
  [{ width: 1280, height: 420 }, { width: 700, height: 480 }, { width: 390, height: 600 }].forEach(function (how) { add("way", "scrolled while it slides, at " + how.width, function () { return scrolledIn(browser, how); }); });
  [1.5, 1.25, 1].forEach(function (scale) { add("way", "the bar beside the list, " + scale * 100 + " %", function () { return dragged({ scale: scale, width: 1280, height: 640 }); }, displays); });
  [1280, 390].forEach(function (width) { add("list", "an answer that is waited for, at " + width, function () { return waitsForAnswers(browser, { width: width }); }); });
  [{ width: 1280 }, { width: 390 }, { width: 1280, calm: true }].forEach(function (how) { add("way", "turned on and off at " + how.width + (how.calm ? ", without motion" : ""), function () { return turnedIn(browser, how); }); });
  [{ width: 1280, theme: "dark" }, { width: 390 }, { width: 1280, calm: true }].forEach(function (how) { add("clock", "the plus at " + how.width + (how.calm ? ", without motion" : ""), function () { return plusPressed(browser, how); }); });
  add("look", "its look", function () { return looksAs(); }, last); // it changes what the others get
  add("way", "a press on the switch", function () { return turnedIn(browser, { width: 1100, press: true }); }, last);
  [1280, 390].forEach(function (width) { add("bar", "messages at " + width, function () { return messages(browser, { width: width }); }, last); });
  SCALES.forEach(function (how) { add("pixels", how.scale * 100 + " %, " + how.width, function () { return pixelsAt(how); }, displays); });
  [{ scale: 1.5, width: 1280, height: 640 }, { scale: 1.25, width: 1536, height: 730, steps: ["showDoesView(true, true)"] }, { scale: 2, width: 390, height: 780, steps: ["window.scrollTo(0, 60)"] }].forEach(function (how) { add("pixels", "the switch at " + how.scale * 100 + " %, " + how.width, function () { return turningAt(how); }, displays); });
  RUNS.forEach(function (how) { add("pixels", "a new colour at " + how.scale * 100 + " %, " + how.width, function () { return runningAt(how); }, displays); });
  [{ name: "a trigger", steps: "navShowDefinitions('triggers', 'event-tonight')", full: true }, { name: "a press", steps: "navShowDefinitions('triggers', 'event-tonight')", press: true }, { name: "no motion", calm: true }, { name: "Overview" }, { name: "Backups", steps: tab("backups-tab") },
    { name: "a phone", width: 390, steps: "navShowDefinitions('triggers', 'event-tonight')" }, { name: "a phone's list", width: 390, steps: "navShowDefinitions('commands')" }].forEach(function (how) { add("clock", "clock, " + how.name, function () { return clock(browser, how); }); });
  add("grow", "when it is played", function () { return growWhen(browser); }); add("grow", "signed in otherwise", function () { return growElse(browser); }); add("grow", "the first paint", function () { return firstPaint(browser); }); add("grow", "a scrolled page that comes late", function () { return latePlace(browser); });
  [{ name: "the end of a page", scale: 1.25, width: 1536, height: 730, before: "navShowDefinitions('triggers', 'on-join')", down: 99999 }].forEach(function (how) { add("grow", "loaded again, " + how.name, function () { return samePlace(how); }, displays); });
  GROWS.forEach(function (how) { add("grow", "signed in, " + how.name, function () { return growsAt(how); }, how.draft ? last : displays); });
  [{ width: 1280, height: 640 }, { width: 900, locale: "en", theme: "dark" }, { width: 390 }].forEach(function (how) { add("wiki", "the Wiki's list at " + how.width, function () { return wikiList(browser, how); }); });
  [{ width: 1440, moves: true }, { width: 390, theme: "dark" }].forEach(function (how) { add("wiki", "Wiki at " + how.width, function () { return outline(browser, how); }); });
  async function worker(jobs) {
    while (jobs.length) { var job = jobs.shift(); try { await glimpse.job(job[1]); } catch (e) { check(false, job[0] + ": the run reached its end", String(e && e.stack).split("\n").slice(0, 5).join(" ")); } }
  }
  await Promise.all([worker(jobs), worker(jobs), worker(jobs), worker(jobs)]);
  await Promise.all([worker(displays), worker(displays), worker(displays)]); // they compare pictures: not beside what is timed
  await worker(last);
  await browser.close();
  server.kill();
  soon.end(check);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nLine browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
