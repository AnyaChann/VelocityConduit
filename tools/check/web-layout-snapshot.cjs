"use strict";

// M17a: layout snapshots of Weditor, to prove that a stylesheet change moves nothing it did not mean to move.
// Optional tool, not part of run.sh. It drives the real page (src/main/resources/web) in Chromium against the dev mock
// server, opens every main screen at 390, 820, 1440 and 1920 px as an editor and as a viewer (Commands, Triggers, a
// draft, Review, Configs, Backups, Wiki, and Vietnamese variants), and saves for each screen a full-page screenshot and
// the computed layout of every element (box, spacing, borders, colours, grid, position...).
//
//   node tools/check/web-layout-snapshot.cjs capture <dir>      take a snapshot of the current stylesheet
//   node tools/check/web-layout-snapshot.cjs compare <a> <b>    list every element whose layout differs, per screen
//
// Typical use: capture on main, change the CSS, capture again, compare. The countdown in the top bar changes every
// second, so it is excluded from the layout data and masked in the screenshots. Needs `playwright` with a Chromium,
// found through NODE_PATH or node_modules; prints SKIP and exits 0 without it.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

var playwright;
try { playwright = require("playwright"); } catch (e) { console.log("SKIP layout snapshot: playwright is not installed"); process.exit(0); }

var root = path.resolve(__dirname, "..", "..");
var mode = process.argv[2];
if (mode !== "capture" && mode !== "compare") {
  console.error("usage: web-layout-snapshot.cjs capture <dir> | compare <dirA> <dirB> [--verbose]");
  process.exit(2);
}

var PROPS = ["display", "position", "top", "left", "right", "bottom", "width", "height", "min-height", "max-height", "max-width",
  "margin-top", "margin-right", "margin-bottom", "margin-left", "padding-top", "padding-right", "padding-bottom", "padding-left",
  "border-top-width", "border-right-width", "border-bottom-width", "border-left-width", "border-top-color", "border-right-color",
  "border-bottom-color", "border-left-color", "border-top-style", "border-right-style", "border-bottom-style", "border-left-style",
  "border-top-left-radius", "border-top-right-radius", "border-bottom-left-radius", "border-bottom-right-radius",
  "background-color", "background-image", "box-shadow", "color", "font-size", "font-weight", "line-height",
  "grid-template-columns", "row-gap", "column-gap", "overflow-x", "overflow-y", "z-index", "transform", "opacity",
  "align-items", "justify-content", "flex-grow", "flex-shrink", "flex-basis", "visibility"];
var VIEWPORTS = [[390, 844], [820, 1000], [1440, 900], [1920, 1080]];

function wait(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }

// Runs in the page: one row per element, keyed by tag, id and sorted classes plus an occurrence counter.
function dumpLayout(props) {
  var rows = [];
  var counts = Object.create(null);
  document.querySelectorAll("body *").forEach(function (node) {
    if (node.closest("#session-clock-host") || node.closest("#toasts")) return;
    var cls = typeof node.className === "string" && node.className.trim() ? "." + node.className.trim().split(/\s+/).sort().join(".") : "";
    var key = node.tagName.toLowerCase() + (node.id ? "#" + node.id : "") + cls;
    counts[key] = (counts[key] || 0) + 1;
    var cs = getComputedStyle(node);
    var r = node.getBoundingClientRect();
    var row = { key: key + "[" + counts[key] + "]", rect: [r.x, r.y + window.scrollY, r.width, r.height].map(function (v) { return Math.round(v * 2) / 2; }) };
    props.forEach(function (p) { row[p] = cs.getPropertyValue(p); });
    rows.push(row);
  });
  return { scrollWidth: document.documentElement.scrollWidth, scrollHeight: document.documentElement.scrollHeight, rows: rows };
}

async function capture(out) {
  fs.mkdirSync(out, { recursive: true });
  var port = 18900 + Math.floor(Math.random() * 500);
  var base = "http://localhost:" + port;
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore" });
  process.on("exit", function () { try { server.kill(); } catch (e) { /* gone */ } });
  await new Promise(function (resolve, reject) {
    var left = 60;
    (function poll() { http.get(base + "/", function (res) { res.resume(); resolve(); }).on("error", function () { if (--left) setTimeout(poll, 150); else reject(new Error("the mock server did not start")); }); })();
  });
  var browser = await playwright.chromium.launch();
  for (var v = 0; v < VIEWPORTS.length; v++) {
    var w = VIEWPORTS[v][0], h = VIEWPORTS[v][1];
    for (var role of ["editor", "viewer"]) {
      var ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1, reducedMotion: "reduce", locale: "en-US", bypassCSP: true });
      var page = await ctx.newPage();
      await page.goto(base + "/dev-login" + (role === "viewer" ? "?role=viewer" : "") + "#vc-workspace=" + encodeURIComponent('{"kind":"commands"}'));
      await page.waitForSelector("#workspace:not(.hidden)");
      // The countdown's width changes with its digits; pin it so it cannot shift the rest of the top bar.
      await page.addStyleTag({ content: "*{caret-color:transparent!important} #toasts{display:none!important} .session-clock-host{width:120px!important;flex:none!important}" });
      await page.evaluate(function () { return Promise.all([api("/api/draft/discard", { method: "POST", body: {} }).catch(function () {}), api("/api/configs/discard", { method: "POST", body: {} }).catch(function () {})]); });
      await page.evaluate(function () { return loadSession(); });
      await wait(500);
      var snap = async function (name) {
        await wait(600);
        var tag = w + "-" + role + "-" + name;
        await page.screenshot({ path: path.join(out, tag + ".png"), fullPage: true, mask: [page.locator(".session-clock-host")] });
        fs.writeFileSync(path.join(out, tag + ".json"), JSON.stringify(await page.evaluate(dumpLayout, PROPS)));
        await page.evaluate(function () { window.scrollTo(0, 0); });
      };
      var tab = async function (selector) { await page.click(selector); await wait(300); };
      var pick = async function (name) { await page.locator(".list .row-name", { hasText: new RegExp("^" + name + "$") }).first().click(); };

      await snap("cmd-home");
      await pick("welcome"); await snap("cmd-detail");
      await tab(".tab[data-kind=triggers]"); await snap("trig-home");
      await pick("on-join"); await snap("trig-detail");
      if (role === "editor") {
        await tab(".tab[data-kind=commands]");
        await page.evaluate(function () { return api("/api/commands/broadcast/actions", { method: "POST", body: { op: "add", type: "delay", fields: { delay: "3s" } } }); });
        await page.evaluate(function () { return loadSession(); });
        await page.waitForSelector("#draft-panel:not(.hidden)");
        await pick("broadcast"); await snap("draft");
        await page.click("#draft-panel .draft-review-toggle");
        await page.waitForSelector("#review-host .apply-commit");
        await snap("review");
        await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).catch(function () {}); });
        await page.evaluate(function () { return loadSession(); });
        await wait(400);
      }
      await tab("#configs-tab"); await snap("configs");
      if (role === "editor") {
        var input = page.locator(".config-field input.field-input").first();
        if (await input.count()) { await input.fill("7d"); await input.press("Tab"); await wait(500); await snap("configs-edited"); }
      }
      await tab("#backups-tab"); await snap("backups");
      var file = page.locator(".backup-file").first();
      if (await file.count()) { await file.click(); await wait(500); await snap("backups-file"); }
      await tab("#help-tab"); await snap("wiki");
      if (role === "editor") {
        await page.selectOption("#locale-select", "vi"); await wait(800); await snap("wiki-vi");
        await tab("#configs-tab"); await snap("configs-vi");
        await tab(".tab[data-kind=commands]"); await pick("welcome"); await snap("cmd-detail-vi");
        await page.selectOption("#locale-select", "en"); await wait(500);
        await page.evaluate(function () { return api("/api/configs/discard", { method: "POST", body: {} }).catch(function () {}); });
      }
      await ctx.close();
      console.log("captured " + w + "px as " + role);
    }
  }
  await browser.close();
}

async function compare(a, b, verbose) {
  var names = fs.readdirSync(a).filter(function (f) { return f.endsWith(".json"); }).sort();
  var browser = await playwright.chromium.launch();
  var page = await browser.newPage();
  var clean = 0;
  for (var name of names) {
    var tag = name.replace(/\.json$/, "");
    if (!fs.existsSync(path.join(b, name))) { console.log(tag + ": missing in " + b); continue; }
    var A = JSON.parse(fs.readFileSync(path.join(a, name)));
    var B = JSON.parse(fs.readFileSync(path.join(b, name)));
    var diffs = [];
    if (A.scrollWidth !== B.scrollWidth) diffs.push("page width " + A.scrollWidth + " -> " + B.scrollWidth);
    if (A.scrollHeight !== B.scrollHeight) diffs.push("page height " + A.scrollHeight + " -> " + B.scrollHeight);
    var inB = new Map(B.rows.map(function (r) { return [r.key, r]; }));
    var inA = new Map(A.rows.map(function (r) { return [r.key, r]; }));
    A.rows.forEach(function (ra) {
      var rb = inB.get(ra.key);
      if (!rb) { diffs.push("- " + ra.key); return; }
      Object.keys(ra).forEach(function (k) {
        var va = JSON.stringify(ra[k]), vb = JSON.stringify(rb[k]);
        if (va !== vb) diffs.push(ra.key + " " + k + ": " + va + " -> " + vb);
      });
    });
    B.rows.forEach(function (rb) { if (!inA.has(rb.key)) diffs.push("+ " + rb.key); });
    var pa = fs.readFileSync(path.join(a, tag + ".png"));
    var pb = fs.readFileSync(path.join(b, tag + ".png"));
    var pixels = 0;
    if (!pa.equals(pb)) {
      pixels = await page.evaluate(async function (pair) {
        function load(src) { return new Promise(function (r) { var i = new Image(); i.onload = function () { r(i); }; i.src = "data:image/png;base64," + src; }); }
        var ia = await load(pair[0]), ib = await load(pair[1]);
        if (ia.width !== ib.width || ia.height !== ib.height) return -1;
        var c = document.createElement("canvas"); c.width = ia.width; c.height = ia.height;
        var g = c.getContext("2d");
        g.drawImage(ia, 0, 0); var da = g.getImageData(0, 0, c.width, c.height).data;
        g.clearRect(0, 0, c.width, c.height); g.drawImage(ib, 0, 0); var db = g.getImageData(0, 0, c.width, c.height).data;
        var n = 0;
        for (var i = 0; i < da.length; i += 4) if (da[i] !== db[i] || da[i + 1] !== db[i + 1] || da[i + 2] !== db[i + 2]) n++;
        return n;
      }, [pa.toString("base64"), pb.toString("base64")]);
    }
    // A few hundred pixels of anti-aliasing noise around the masked countdown are normal between two runs.
    if (!diffs.length) { clean++; if (pixels) console.log(tag + ": same layout, " + (pixels === -1 ? "image size differs" : pixels + " px differ")); continue; }
    console.log(tag + ": " + diffs.length + " layout differences, " + (pixels === -1 ? "image size differs" : pixels + " px differ"));
    diffs.slice(0, verbose ? diffs.length : 12).forEach(function (d) { console.log("   " + d); });
  }
  console.log(clean + "/" + names.length + " screens have the same layout");
  await browser.close();
}

(mode === "capture" ? capture(path.resolve(process.argv[3] || "layout-snapshot")) : compare(path.resolve(process.argv[3]), path.resolve(process.argv[4]), process.argv.includes("--verbose")))
  .then(function () { process.exit(0); }, function (e) { console.error(e); process.exit(1); });
