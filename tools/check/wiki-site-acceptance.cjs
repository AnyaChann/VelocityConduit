"use strict";

// M28 public Wiki acceptance (optional tool, like web-relay-acceptance.cjs). See docs/M28_PUBLIC_WIKI_SCOPE.md.
//
// 1. Builds wiki-site/ into a temporary folder and checks what it wrote.
// 2. Serves it with the headers of its own _headers file (so its CSP is enforced) and opens it in a real Chromium:
//    pages, languages, the reference and help pages, search, the address, the theme; nothing outside the site is asked
//    for, no /api/ request, no script error. axe-core is used when present.
// 3. Looks at its line at the scales that displays have, pixel by pixel (line-pixels.cjs): from the name along the bar and
//    down the edge of the list to the open page, with the search as a branch of it, and none on a phone.
// 4. Starts the local relay (relay/test/local-relay.mjs) pointed at it: /wiki redirects as M28a says, refuses what it
//    must, and the relay's own page links to the Wiki.
//
// Needs `playwright` (with a Chromium) and `ws`, found through NODE_PATH. When one is missing it prints SKIP and exits 0.
// VC_WIKI_LINE=1 looks at the line only.

var path = require("path");
var fs = require("fs");
var os = require("os");
var cp = require("child_process");
var http = require("http");
var url = require("url");
var vm = require("vm");
var pixels = require("./line-pixels.cjs");

function skip(reason) { console.log("SKIP wiki site acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
try { require.resolve("ws"); } catch (e) { skip("ws is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var results = [];
function check(ok, name, extra) { results.push(!!ok); console.log((ok ? "PASS " : "FAIL ") + name + (extra && !ok ? "  -> " + extra : "")); }

// ---- 1. build ----

var out = fs.mkdtempSync(path.join(os.tmpdir(), "vc-wiki-site-"));
var build = cp.spawnSync(process.execPath, [path.join(root, "wiki-site", "build.mjs"), out], { cwd: root, encoding: "utf8" });
check(build.status === 0, "wiki-site/build.mjs builds the site", (build.stderr || "") + (build.stdout || ""));
if (build.status !== 0) { console.log("\nwiki site acceptance: build failed"); process.exit(1); }
console.log("  " + build.stdout.trim());

function exists(rel) { return fs.existsSync(path.join(out, rel)); }
var english = JSON.parse(fs.readFileSync(path.join(out, "i18n", "en.json"), "utf8"));
var languageIndex = JSON.parse(fs.readFileSync(path.join(out, "i18n", "index.json"), "utf8"));
check(["index.html", "style.css", "_headers", "js/core.js", "js/wire-sheet.js", "js/brand.js", "js/wiki.js", "js/borrowed.js", "js/public-wiki.js", "wiki/index.json",
  "data/reference.json", "data/help.json"].every(exists), "the site has its page, scripts, style, Wiki index and data");
check(languageIndex.languages.some(function (l) { return l.code === "vi"; }) && languageIndex.languages.every(function (l) { return exists("i18n/" + l.code + ".json"); }),
  "every bundled language is a file, Vietnamese included");
var sourcePages = fs.readdirSync(path.join(root, "docs", "wiki", "en")).filter(function (f) { return /\.md$/.test(f); });
check(sourcePages.every(function (f) { return exists("wiki/en/" + f) && exists("wiki/vi/" + f); }), "every Wiki page is there in English and Vietnamese");
check(english["nav.wiki"] === "Wiki" && Object.keys(english).some(function (k) { return k.indexOf("registry.") === 0; }), "the English bundle carries the registry text too");
var version = (/String VERSION = "([^"]+)"/.exec(fs.readFileSync(path.join(root, "src", "main", "java", "com", "bachcter", "velocityconduit", "VelocityConduit.java"), "utf8")) || [])[1];
check(fs.readFileSync(path.join(out, "index.html"), "utf8").indexOf("VelocityConduit " + version) >= 0, "the footer names the plugin version the pages describe", version);
check(fs.readFileSync(path.join(out, "data", "reference.json"), "utf8").indexOf("needsState") < 0, "the public catalogue has no proxy's integration states");
var borrowedOk = true;
try { new vm.Script(fs.readFileSync(path.join(out, "js", "borrowed.js"), "utf8")); } catch (e) { borrowedOk = e.message; }
check(borrowedOk === true, "the helpers borrowed from Weditor parse", borrowedOk);
check(["core.js", "wire-sheet.js", "brand.js", "wiki.js"].every(function (name) { return fs.readFileSync(path.join(out, "js", name), "utf8") === fs.readFileSync(path.join(root, "src", "main", "resources", "web", "js", name), "utf8"); }),
  "the scripts that draw the Wiki and its name are Weditor's, unchanged");

// _headers, as Cloudflare reads it: "/*" then indented "Name: value" lines.
var headers = {};
fs.readFileSync(path.join(out, "_headers"), "utf8").split(/\r?\n/).forEach(function (line) {
  var match = /^\s+([A-Za-z-]+):\s*(.+)$/.exec(line);
  if (match) headers[match[1]] = match[2].trim();
});
var csp = headers["Content-Security-Policy"] || "";
check(/script-src 'self'(;|$)/.test(csp) && /style-src 'self'(;|$)/.test(csp) && csp.indexOf("unsafe") < 0 && /frame-ancestors 'none'/.test(csp) && /default-src 'none'/.test(csp),
  "_headers sets a CSP with no inline script or style and no framing", csp);
check(headers["X-Content-Type-Options"] === "nosniff" && headers["Referrer-Policy"] === "no-referrer", "_headers sets nosniff and no-referrer");

// ---- 2. the site in a browser ----

var TYPES = { ".html": "text/html; charset=utf-8", ".js": "text/javascript; charset=utf-8", ".css": "text/css; charset=utf-8", ".json": "application/json; charset=utf-8", ".md": "text/markdown; charset=utf-8" };
var served = [];
var site = http.createServer(function (req, res) {
  var pathname = decodeURIComponent(new URL(req.url, "http://localhost").pathname);
  served.push(pathname);
  var rel = pathname === "/" ? "index.html" : pathname.replace(/^\/+/, "");
  var file = path.resolve(out, rel);
  if (file.indexOf(out + path.sep) !== 0 || rel === "_headers" || !fs.existsSync(file) || !fs.statSync(file).isFile()) {
    res.writeHead(404, Object.assign({ "Content-Type": "text/plain" }, headers));
    res.end("not found");
    return;
  }
  res.writeHead(200, Object.assign({ "Content-Type": TYPES[path.extname(file)] || "application/octet-stream" }, headers));
  res.end(fs.readFileSync(file));
});

var relay = null;
var browser = null;

function listen(server) {
  return new Promise(function (resolve) { server.listen(0, "127.0.0.1", function () { resolve("http://127.0.0.1:" + server.address().port); }); });
}

function rawGet(address) {
  return new Promise(function (resolve, reject) {
    http.get(address, function (res) {
      var body = "";
      res.on("data", function (c) { body += c; });
      res.on("end", function () { resolve({ status: res.statusCode, location: res.headers.location || null, body: body, headers: res.headers }); });
    }).on("error", reject);
  });
}

// ---- 3. the line of the page ----

// Where the page draws the end of its line, in pixels of the screen, and what is beside it
function linePlaces() {
  var nav = document.querySelector(".wiki-nav"), pages = nav.querySelector(".wiki-pages"), open = pages.querySelector(".active"), sheet = nav.wire, stop = sheet && (sheet.stops || [])[0], under = nav.querySelector(".wiki-search").wire, find = under && (under.stops || [])[0];
  var row = open && wireBox(open), field = nav.querySelector(".search-field"), glass = getComputedStyle(field, "::before");
  return { lined: document.querySelector(".topbar").classList.contains("is-lined"), ring: stop ? [stop.x + sheet.x, stop.y + sheet.y] : null, row: row ? (row.top + row.bottom) / 2 : null, edge: wireBox(nav).right - wirePx.half,
    find: find ? [find.x + under.x, find.y + under.y] : null, glass: (field.getBoundingClientRect().left + parseFloat(glass.left) + parseFloat(glass.width) / 2) * devicePixelRatio, list: wireBox(nav), bar: wireBox(document.querySelector(".topbar")).bottom, head: wireBox(document.querySelector("#wiki-article h2")).top, high: Math.round(innerHeight * devicePixelRatio) };
}

async function lineAt(base, how) {
  var id = "the line at " + how.scale * 100 + " %, " + how.width, wrong = [], errors = [], places = {};
  var own = await playwright.chromium.launch({ args: ["--force-device-scale-factor=" + how.scale, "--window-size=" + how.width + "," + how.height, "--disable-partial-raster"], ignoreDefaultArgs: ["--hide-scrollbars"] });
  try {
    var page = await (await own.newContext({ viewport: null, colorScheme: how.theme || "dark", reducedMotion: "reduce" })).newPage(), empty = await (await own.newContext()).newPage();
    page.on("pageerror", function (error) { errors.push(error.message); });
    await page.goto(base + "/" + (how.lang ? "?lang=" + how.lang : ""));
    await page.waitForSelector("#wiki-article h2", { timeout: 15000 });
    async function look(name) { // what is really wrong is so the second time as well
      await page.waitForLoadState("networkidle"); await page.waitForTimeout(200);
      var got = await pixels.look(page, empty);
      if (Object.keys(got.wrong).length) { await page.waitForTimeout(600); got = await pixels.look(page, empty); }
      if (Object.keys(got.wrong).length) wrong.push([name, got.wrong]);
      places[name] = Object.assign(await page.evaluate(linePlaces), { lit: got.counts.lit });
    }
    async function open(name) {
      await page.click('.wiki-nav-item[data-wiki-page="' + name + '"]');
      await page.waitForFunction(function (name) { return document.querySelector(".wiki-nav-item.active[data-wiki-page=" + name + "]") && document.querySelector("#wiki-article h3"); }, name, { timeout: 15000 });
    }
    await look("first");
    if (how.width > 820) {
      await page.keyboard.press("/"); await look("search");
      await page.keyboard.type("relay"); await page.waitForSelector("#wiki-article .wiki-search-result, #wiki-article li a", { timeout: 15000 }); await look("found");
      await page.evaluate(function () { window.scrollTo(0, 1e6); }); // another page begins at its top, wherever this one was
      await open("backups"); await look("other");
      await page.evaluate(function () { window.scrollTo(0, 1e6); }); await look("end");
      await open("overview"); await page.evaluate(function () { document.querySelector(".wiki-pages").scrollTop = 1e6; }); await look("list");
      await page.goto(base + "/?again#chains"); await page.waitForSelector("#wiki-article h3", { timeout: 15000 }); await look("far"); // far down in the list
      var tools = await page.context().newCDPSession(page), win = (await tools.send("Browser.getWindowForTarget")).windowId;
      for (var wide of [700, how.width]) { // a window that is pulled narrow and wide again, or a tablet that is turned
        await tools.send("Browser.setWindowBounds", { windowId: win, bounds: { width: wide, height: how.height } });
        await page.waitForFunction(function (narrow) { return innerWidth <= 820 === narrow && document.querySelector(".topbar").classList.contains("is-lined") !== narrow; }, wide <= 820, { timeout: 15000 }); await look(wide <= 820 ? "narrow" : "wide");
      }
      var other = places.other, near = function (at, there, by) { return at !== null && there !== null && Math.abs(at - there) <= by * how.scale; };
      check(["first", "other", "end", "far", "wide"].every(function (name) { var at = places[name]; return at.lined && at.ring && near(at.ring[0], at.edge, .01) && near(at.ring[1], at.row, 1); }), id + ": goes down the edge of the list to a ring beside the open page", JSON.stringify(places));
      check(places.search.find && near(places.search.find[0], places.search.glass, 1) && places.search.ring && places.found.find && !places.found.ring && !other.find, id + ": the search is a branch of it with its ring under the glass, for as long as it is used", JSON.stringify(places));
      check(places.list.ring === null && places.list.lit > 500, id + ": a page that has been scrolled out of the list has no ring", JSON.stringify(places.list));
      check(other.head > other.bar && ["first", "other", "end"].every(function (name) { return places[name].list.top === places[name].bar && places[name].list.bottom >= places[name].high; }), id + ": a page opens at its heading, and the list stands still to the end of it", JSON.stringify(places));
    } else places.narrow = places.first;
    check(!places.narrow.lined && places.narrow.lit === 0, id + ": where the list is folded there is none, nor is any left there", JSON.stringify(places.narrow));
    check(!wrong.length, id + ": no pixel of it is missing, stray, covered or of a wrong colour, and all that is lit hangs on the name", JSON.stringify(wrong).slice(0, 900));
    check(!errors.length, id + ": no script errors", errors.join(" | "));
  } finally { await own.close(); }
}

async function lines(base) { // two at a time: they are pictures of still pages
  var displays = [{ scale: 1, width: 1280, height: 800, theme: "light" }, { scale: 1.25, width: 1536, height: 760, lang: "vi" }, { scale: 1.5, width: 1280, height: 640 }, { scale: 2, width: 900, height: 700, theme: "light" }, { scale: 3, width: 390, height: 780 }];
  async function next() { while (displays.length) await lineAt(base, displays.shift()); }
  await Promise.all([next(), next()]);
}

function done() {
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nwiki site acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exitCode = failed ? 1 : 0;
}

(async function main() {
  var base = await listen(site);
  if (process.env.VC_WIKI_LINE) { await lines(base); return done(); }
  browser = await playwright.chromium.launch();
  var context = await browser.newContext({ locale: "en-US" });
  var page = await context.newPage();
  var problems = [];
  var foreign = [];
  var failedResponses = [];
  page.on("pageerror", function (error) { problems.push("pageerror: " + error.message); });
  page.on("console", function (message) { if (message.type() === "error") problems.push("console: " + message.text()); });
  page.on("request", function (request) { if (request.url().indexOf(base + "/") !== 0 && request.url().indexOf("data:") !== 0) foreign.push(request.url()); });
  page.on("response", function (response) { if (response.status() >= 400) failedResponses.push(response.status() + " " + response.url()); });

  function heading() { return page.locator("#wiki-article h2").first().innerText(); }
  async function waitHeading(pattern) {
    await page.waitForFunction(function (source) {
      var h = document.querySelector("#wiki-article h2");
      return h && new RegExp(source).test(h.textContent);
    }, pattern.source, { timeout: 15000 });
  }

  // English, the first page, the index
  await page.goto(base + "/");
  await waitHeading(/First steps/);
  check(await heading() === "First steps", "the site opens on its first page");
  check(await page.title() === "Wiki · VelocityConduit", "the page is titled as the Wiki", await page.title());
  check(await page.locator(".wiki-nav-item").count() >= 15, "the page list names every page");
  check(await page.evaluate(function () { var brand = document.querySelector(".topbar").wire.brand; return brand.markInk.childElementCount > 7 && brand.word.letters.length === 15; }), "its name is drawn as in Weditor");
  check(await page.locator("#locale-select option").count() >= 2, "the language picker offers the bundled languages");

  // a Markdown page with a table and an on-this-page list; the address follows
  await page.click('.wiki-nav-item[data-wiki-page="configs"]');
  await waitHeading(/Configs tab/);
  check(/#configs$/.test(page.url()), "opening a page puts it in the address", page.url());
  check(await page.locator("#wiki-article table.wiki-table").count() >= 1 && await page.locator("#wiki-article .wiki-outline a").count() >= 3 && await page.locator("#wiki-article .wiki-outline-ring").count() === 1, "a page renders its tables and its on-this-page list");
  await page.goBack();
  await waitHeading(/First steps/);
  check(true, "Back returns to the previous page");

  // the reference pages come from the real catalogue, and a link to an entry lands on it
  await page.goto(base + "/#action-types/run-trigger");
  await page.waitForSelector("#wiki-h-run-trigger", { timeout: 15000 });
  check(await page.locator("#wiki-h-run-trigger").count() === 1 && await page.locator("#wiki-article .wiki-ref-entry, #wiki-article [id^='wiki-h-']").count() > 10,
    "a reference page is drawn from the catalogue, and #<page>/<anchor> reaches its entry");
  await page.goto(base + "/#placeholders");
  await page.waitForFunction(function () { return /%proxy_server_count%/.test((document.getElementById("wiki-article") || {}).textContent || ""); }, null, { timeout: 15000 });
  check(true, "the Placeholders page lists the proxy's placeholders");
  check(!/Not installed|not installed/.test(await page.locator("#wiki-article").innerText()), "a reference entry says nothing about one proxy's integrations");

  // the step-by-step page comes from the plugin's help
  await page.goto(base + "/#workflows");
  await page.waitForSelector("#wiki-article .help-panel h3", { timeout: 15000 });
  check(await page.locator("#wiki-article .help-card").count() >= 3, "the step-by-step page shows the plugin's guides");

  // search across pages
  await page.goto(base + "/#how-do-i");
  await page.waitForFunction(function () { return /Lobby command/.test(document.getElementById("wiki-article").textContent); });
  check(await page.locator("#wiki-article strong", { hasText: "Lobby command" }).count() === 1 && !await page.locator(".wiki-preset").count(), "the names of presets are plain words: there is no Weditor here to open them in");
  await page.goto(base + "/#overview");
  await waitHeading(/First steps/);
  await page.keyboard.press("/");
  check(await page.evaluate(function () { return document.activeElement && document.activeElement.id; }) === "wiki-query", "/ focuses the Wiki search");
  await page.keyboard.type("relay");
  await page.waitForFunction(function () { return document.querySelectorAll("#wiki-article .wiki-search-result, #wiki-article li a").length > 0; }, null, { timeout: 15000 });
  check(/connecting|Connecting/i.test(await page.locator("#wiki-article").innerText()), "searching finds the page about the relay");

  // the theme
  var before = await page.evaluate(function () { return document.documentElement.getAttribute("data-theme"); });
  await page.click("#theme-toggle");
  // the switch runs inside a view transition, after the click returns
  await page.waitForFunction(function (old) { return document.documentElement.getAttribute("data-theme") !== old; }, before, { timeout: 5000 }).catch(function () {});
  var after = await page.evaluate(function () { return document.documentElement.getAttribute("data-theme"); });
  check(before !== after, "the theme button switches the theme", before + " -> " + after);

  // Vietnamese from the address, then from the picker
  await page.goto(base + "/?lang=vi#chains");
  await waitHeading(/Chuỗi trigger/);
  check(await page.evaluate(function () { return document.documentElement.lang; }) === "vi" && await page.locator('.wiki-nav-item[data-wiki-page="configs"]').innerText() !== "Configs tab",
    "?lang=vi opens the page in Vietnamese, with the page list in Vietnamese");
  await page.selectOption("#locale-select", "en");
  await waitHeading(/Trigger chains/);
  check(await page.evaluate(function () { return document.documentElement.lang; }) === "en", "the picker switches the language and redraws the page");

  check(foreign.length === 0, "nothing outside the site is requested", foreign.join(", "));
  check(served.every(function (p) { return p.indexOf("/api/") !== 0; }), "no /api/ request: the data are files", served.filter(function (p) { return p.indexOf("/api/") === 0; }).join(", "));
  check(failedResponses.length === 0, "every request succeeds", failedResponses.join(", "));
  check(problems.length === 0, "no script error, CSP violation or console error", problems.join(" | "));

  // axe-core is injected as an inline script, which the site's CSP refuses (as it should): scan in a context without it.
  if (axeSource) {
    var scanContext = await browser.newContext({ locale: "en-US", bypassCSP: true });
    var scan = await scanContext.newPage();
    var violations = [];
    for (var target of ["/#overview", "/#configs", "/#action-types", "/?lang=vi#chains"]) {
      await scan.goto(base + target);
      await scan.waitForSelector("#wiki-article h2", { timeout: 15000 });
      // the page fades in: until that is over its text is paler than it will be, and axe would measure that
      await scan.waitForFunction(function () { return document.getAnimations().every(function (one) { return one.playState !== "running"; }); }, null, { timeout: 15000 });
      await scan.addScriptTag({ content: axeSource });
      var found = await scan.evaluate(function () {
        return window.axe.run(document, { runOnly: { type: "tag", values: ["wcag2a", "wcag2aa"] } }).then(function (r) {
          return r.violations.map(function (v) { return v.id + " (" + v.nodes.length + ")"; });
        });
      });
      found.forEach(function (v) { violations.push(target + ": " + v); });
    }
    await scanContext.close();
    check(violations.length === 0, "no WCAG 2 A/AA violations (axe-core) on an article, a table page, a reference page and in Vietnamese", violations.join(", "));
  }

  await lines(base);

  // ---- 4. the relay leads here ----

  var relayModule = await import(url.pathToFileURL(path.join(root, "relay", "test", "local-relay.mjs")).href);
  var core = await import(url.pathToFileURL(path.join(root, "relay", "src", "channel-core.js")).href);
  relay = await relayModule.startLocalRelay(0, { wikiUrl: base + "/" });

  var r = await rawGet(relay.url + "/wiki");
  check(r.status === 302 && r.location === base + "/", "/wiki redirects to WIKI_URL", r.status + " " + r.location);
  r = await rawGet(relay.url + "/wiki/chains");
  check(r.status === 302 && r.location === base + "/#chains", "/wiki/<page> opens that page", r.location);
  r = await rawGet(relay.url + "/wiki/vi/chains");
  check(r.status === 302 && r.location === base + "/?lang=vi#chains", "/wiki/<lang>/<page> opens the page in that language", r.location);
  check(r.headers["referrer-policy"] === "no-referrer" && r.headers["cache-control"] === "no-store", "the redirect sends no referrer and is not cached");
  var refused = await Promise.all(["/wiki/a/b/c", "/wiki/Chains", "/wiki/x%2Fy", "/wiki/vi/a_b", "/wiki/vi/chains/x"].map(function (p) { return rawGet(relay.url + p); }));
  check(refused.every(function (x) { return x.status === 404 && !x.location; }), "any other address under /wiki is refused, never passed on",
    refused.map(function (x) { return x.status; }).join(","));
  // "/wiki/%2e%2e" is "/" once the URL is parsed (the Worker parses it the same way): the relay's page, no redirect
  r = await rawGet(relay.url + "/wiki/%2e%2e");
  check(!r.location && r.status !== 302, "a dot-segment under /wiki never becomes a redirect", r.status + " " + r.location);
  r = await rawGet(relay.url + "/");
  check(r.status === 200 && r.body.indexOf('href="/wiki"') >= 0, "the relay's own page carries a link to /wiki");

  check(core.wikiBase("https://wiki.example.org/") && core.wikiBase("http://127.0.0.1:9/") && core.wikiBase("http://localhost/"), "WIKI_URL may be https, or http on this machine");
  check(["", "  ", "http://wiki.example.org/", "javascript:alert(1)", "https://wiki.example.org/#x", "https://u:p@wiki.example.org/", "wiki.example.org", null, undefined]
    .every(function (v) { return core.wikiBase(v) === null; }), "a WIKI_URL that is not https (or local http), or has a fragment or credentials, is refused");
  var none = core.wikiRedirect("/wiki", "");
  check(none.status === 404 && /WIKI_URL/.test(none.text), "without WIKI_URL, /wiki says so instead of guessing");
  check(core.wikiRedirect("/wikipedia", base) === null && core.wikiRedirect("/", base) === null, "paths that are not /wiki are not the Wiki's");

  // the relay's page with no link offers the Wiki, and the link lands on it
  var stranger = await context.newPage();
  await stranger.goto(relay.url + "/");
  await stranger.waitForSelector("#vc-relay-wiki:not([hidden])", { timeout: 15000 });
  check(/Wiki/.test(await stranger.locator("#vc-relay-wiki-link").innerText()), "a relay page opened without a link offers the Wiki");
  check(await stranger.evaluate(function () { var logo = document.getElementById("vc-relay-logo"); return !!logo && logo.complete && logo.naturalWidth > 0 && logo.getBoundingClientRect().width === 56; }),
    "the relay's page shows the logo (allowed by its CSP)");
  await stranger.click("#vc-relay-wiki-link");
  await stranger.waitForFunction(function () { var h = document.querySelector("#wiki-article h2"); return h && /First steps/.test(h.textContent); }, null, { timeout: 15000 });
  check(stranger.url().indexOf(base + "/") === 0, "following it opens the public Wiki", stranger.url());
  done();
})().catch(function (error) {
  console.error(error && error.stack || error);
  process.exitCode = 1;
}).finally(async function () {
  if (browser) await browser.close().catch(function () {});
  if (relay) await relay.close().catch(function () {});
  site.close();
  try { fs.rmSync(out, { recursive: true, force: true }); } catch (e) { /* temp */ }
});
