"use strict";

// Overview browser acceptance (optional tool, like web-m40-acceptance.cjs): drives the real Weditor page in a real Chromium
// against the dev mock server. Covers M40a's Overview: the first page after signing in; what needs attention, the numbers,
// the servers, what comes next and what ran, each against the server's own answer; the numbers that change in place while
// the page is open; the ways out of it and back; a server that is new, and one with 1,240 players on 40 servers and a
// hundred triggers. At a laptop's 150% scale, on a wide screen, on a phone and on a very small one with a wide font, in
// both languages and themes.
//
// It is NOT a substitute for a run against the real plugin on a real Velocity proxy.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_OVERVIEW_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Overview browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true, all: true },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark" },
  phone: { width: 390, height: 844, locale: "vi", theme: "dark", touch: true, all: true },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana" },
  fresh: { width: 1280, height: 720, locale: "en", theme: "light", env: { VC_MOCK_FRESH: "1" } },
  busy: { width: 1280, height: 720, locale: "vi", theme: "dark", scaled: true, env: { VC_MOCK_BUSY: "1" } },
  crowd: { width: 390, height: 844, locale: "en", theme: "light", touch: true, font: "Verdana", env: { VC_MOCK_BUSY: "1" } }
};
var wanted = (process.env.VC_OVERVIEW_RUNS || Object.keys(RUNS).join(",")).split(",");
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
  var how = RUNS[id], base = "http://localhost:" + port, vi = how.locale === "vi", busy = !!(how.env && how.env.VC_MOCK_BUSY), fresh = !!(how.env && how.env.VC_MOCK_FRESH);
  var server = await startServer(port, how.env);
  // a real scaled display, not only a larger device pixel ratio
  var browser = await playwright.chromium.launch({ args: how.scaled ? ["--force-device-scale-factor=1.5", "--window-size=" + (how.width + 16) + "," + (how.height + 140)] : [] });
  var context = await browser.newContext(Object.assign({ reducedMotion: "reduce" }, how.scaled ? { viewport: null } : { viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch }));
  await context.addInitScript(function (set) {
    localStorage.setItem("vc-weditor-locale", set[0]);
    localStorage.setItem("vc-weditor-theme", set[1]);
    if (set[2]) addEventListener("DOMContentLoaded", function () { document.styleSheets[0].insertRule("* { font-family: " + set[2] + " !important; }", 0); });
  }, [how.locale, how.theme, how.font || ""]);
  var page = await context.newPage(), errors = [], asked = [], step = 0;
  page.setDefaultTimeout(8000);
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error" && !/status of [45]\d\d|ERR_FAILED/.test(m.text())) errors.push(m.text()); });
  page.on("request", function (r) { if (/\/api\/overview/.test(r.url())) asked.push(/live/.test(r.url()) ? "live" : "page"); });
  function say(ok, name, extra) { check(ok, id + ": " + name, extra === undefined ? "" : typeof extra === "string" ? extra : JSON.stringify(extra).slice(0, 900)); }
  async function picture(name) { if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + String(++step).padStart(2, "0") + "-" + name + ".png"), fullPage: true }); }
  async function press(selector) { if (how.touch) await page.tap(selector); else await page.click(selector); }
  function happens(what) { return new Promise(function (resolve, reject) { http.get(base + "/__mock/" + what, function (res) { res.resume(); res.on("end", resolve); }).on("error", reject); }); }
  async function drawn() { await page.waitForSelector("#overview-host .ov-tiles"); }
  // asks for the numbers now instead of in five seconds, and waits until they are on the page
  async function pass() {
    await page.evaluate(function () { var before = overview.at; overviewPass(); return new Promise(function (resolve) { (function look() { if (overview.at !== before) resolve(); else setTimeout(look, 10); })(); }); });
  }

  // what somebody reads on the page
  function shown() {
    return page.evaluate(function () {
      function text(node) { return node ? node.textContent.replace(/\s+/g, " ").trim() : null; }
      function all(selector, take) { return Array.from(document.querySelectorAll("#overview-host " + selector)).map(take); }
      var tiles = {};
      all(".ov-tile", function (tile) { tiles[tile.id.slice(8)] = { value: text(tile.querySelector(".ov-tile-value")), side: text(tile.querySelector(".ov-tile-side")), way: tile.tagName === "BUTTON" }; });
      return {
        facts: text(document.querySelector("#overview-host .configs-head p")), add: !!document.getElementById("overview-add"),
        mark: document.querySelector(".ov-status-head > .dryrun-mark").className.replace("dryrun-mark is-", ""), heading: text(document.querySelector(".ov-status-text h3")), looked: text(document.querySelector(".ov-status-text p")),
        again: text(document.getElementById("overview-again")), draft: text(document.querySelector(".ov-draft")),
        needs: all(".ov-need", function (need) { return { name: text(need.querySelector("strong")), kind: need.querySelector(".ov-kind").className.replace("ov-kind is-", ""),
          marks: Array.from(need.querySelectorAll(".dryrun-mark")).map(function (m) { return m.className.replace("dryrun-mark is-", ""); }), says: Array.from(need.querySelectorAll("p")).map(text) }; }),
        tiles: tiles,
        servers: all(".ov-server", function (row) { return [text(row.querySelector(".ov-server-name")), text(row.querySelector(".ov-num")), Math.round(row.querySelector(".ov-bar").getBoundingClientRect().width / row.querySelector(".ov-track").getBoundingClientRect().width * 1000) / 10]; }),
        rest: text(document.querySelector(".ov-rest")), next: all(".ov-next li", function (row) { return [text(row.querySelector(".ov-name")), text(row.querySelector(".ov-when")), row.querySelector(".ov-when").title, row.querySelector(".ov-clock").className.replace("ov-clock is-", "")]; }),
        ran: all("#ov-ran tbody tr", function (row) { var cells = row.querySelectorAll("td"), badge = row.querySelector(".badge"); return [text(row.querySelector(".ov-name")), text(cells[1]), text(cells[2]), badge.offsetWidth ? text(badge) : ""]; }),
        load: { title: text(document.querySelector("#ov-load h3")), says: text(document.querySelector("#ov-load .ov-none")), held: (function (e) { return e && e.offsetWidth ? text(e) : ""; })(document.querySelector("#ov-load .ov-held")),
          rows: all("#ov-load tbody tr", function (row) { var kind = row.querySelector(".ov-kind"), marks = Array.from(row.querySelectorAll(".badge")).filter(function (e) { return e.offsetWidth; }).map(text);
            return [kind ? kind.className.replace("ov-kind is-", "") : "", text(row.querySelector(".ov-name, .ov-gone")), row.querySelector(".ov-name") ? "opens" : ""].concat(Array.from(row.querySelectorAll("td.ov-num")).map(text), marks); }) },
        more: all(".ov-more", function (button) { return button.id.slice(8) + ": " + text(button); })
      };
    });
  }
  // the same from the server's answer, in the words and numbers of the page's language
  function expected() {
    return page.evaluate(async function () {
      var facts = await api("/api/overview"), few = 5;
      facts.servers.sort(function (a, b) { return b.players - a.players || (a.name < b.name ? -1 : 1); });
      return { facts: facts, tiles: [facts.players, facts.commands.on, facts.triggers.on, facts.runs.total].map(formatNumber),
        servers: facts.servers.slice(0, few).map(function (one) { return [one.name, formatNumber(one.players), Math.round(one.players / Math.max(1, facts.servers[0].players) * 1000) / 10]; }),
        ran: facts.runs.triggers.slice(0, 8).map(function (one) {
          var last = new Date(one.last), today = last.toDateString() === new Date().toDateString(); // shortly after midnight some of them ran yesterday
          return [one.name, formatNumber(one.runs), today ? last.toLocaleTimeString(dateLocale(), { hour: "numeric", minute: "2-digit" }) : last.toLocaleDateString(dateLocale(), { day: "numeric", month: "numeric" })];
        }) };
    });
  }
  // what a person would see as broken, and what the accessibility rules find
  async function faults(scan) {
    var found = await page.evaluate(function () {
      var out = [], host = document.getElementById("overview-host"), box = host.getBoundingClientRect(), rail = document.querySelector(".nav-rail");
      if (document.documentElement.scrollWidth > innerWidth + 1) out.push("the page scrolls sideways");
      if (/\b(ui|diag|nav|runtime)\.[a-z]+\.?[A-Za-z.]+|\{[a-z]+[:}]/.test(host.textContent)) out.push("a text key or a placeholder is shown");
      host.querySelectorAll("*").forEach(function (e) {
        var r = e.getBoundingClientRect(), style = getComputedStyle(e);
        if (!r.width || style.clipPath !== "none") return;
        if (r.right > box.right + 1 || r.left < box.left - 1) out.push("outside: " + (e.className || e.tagName));
        if (!e.children.length && e.textContent && style.display !== "inline" && e.clientWidth && e.scrollWidth > e.clientWidth + 1 && !(style.textOverflow === "ellipsis" && (e.title || e.closest("[title]")))) out.push("cut: " + e.textContent.slice(0, 40));
      });
      rail.querySelectorAll(".tab-label").forEach(function (e) { if (e.offsetWidth > 1 && e.scrollWidth > e.clientWidth + 1) out.push("cut in the menu: " + e.textContent); });
      return Array.from(new Set(out)).slice(0, 6);
    });
    if (scan && axeSource) {
      await page.evaluate(function (source) { if (!window.axe) (0, eval)(source); }, axeSource);
      found = found.concat(await page.evaluate(async function () {
        var rules = await axe.run(document, { runOnly: ["wcag2a", "wcag2aa", "wcag21aa"] });
        return rules.violations.map(function (v) { return "axe " + v.id + ": " + v.nodes.slice(0, 2).map(function (n) { return n.target.join(" "); }).join(", "); });
      }));
    }
    return found;
  }
  // where every part of the page is
  function places() {
    return page.evaluate(function () {
      return JSON.stringify(Array.from(document.querySelectorAll("#overview-host :is(.ov-status, .ov-tile, .ov-panel, .ov-server, .ov-need, tr, li, button)")).map(function (e) {
        var r = e.getBoundingClientRect(); return [r.left, r.top + scrollY, r.width, r.height].map(function (n) { return Math.round(n * 2); });
      }));
    });
  }
  // gives up the open drafts of both kinds
  async function noDrafts() {
    await page.evaluate(async function () {
      var open = state.kind, asked = ["commands", "triggers"].map(function (kind) { state.kind = kind; return api("/api/draft/discard", { method: "POST", body: {} }); }); // the request names the open kind
      state.kind = open;
      await Promise.all(asked);
      loadSession();
    });
    await page.waitForSelector(".ov-draft", { state: "detached" });
  }
  // the lower edges of the two columns
  function columnsEven() {
    return page.evaluate(function () {
      var ends = Array.from(document.querySelector(".ov-columns").children).map(function (e) { return e.getBoundingClientRect(); });
      return ends[0].left === ends[1].left || Math.abs(ends[0].bottom - ends[1].bottom) < .75;
    });
  }

  try {
    await page.goto(base + "/dev-login");
    await drawn();
    // ---- the first page ----
    var first = await page.evaluate(function () {
      var rail = Array.from(document.querySelectorAll(".nav-rail button")).filter(function (b) { return b.offsetWidth; });
      rail.sort(function (a, b) { var x = a.getBoundingClientRect(), y = b.getBoundingClientRect(); return x.top - y.top > 20 ? 1 : y.top - x.top > 20 ? -1 : x.left - y.left; });
      return { first: rail[0].id, current: document.getElementById("overview-tab").getAttribute("aria-current"), marked: document.querySelectorAll(".nav-rail .active").length, list: document.getElementById("list").offsetWidth,
        title: document.getElementById("topbar-section") ? document.getElementById("topbar-section").textContent : "", hash: location.hash, tabs: rail.length };
    });
    say(first.first === "overview-tab" && first.current === "page" && first.marked === 1 && first.list === 0 && first.hash === "", "the Overview is the first page, and first in the menu", first);
    var bad = await faults(true);
    await picture("first");
    say(!bad.length && await columnsEven(), "nothing is cut or sticks out, and the columns end together", bad);

    var seen = await shown(), wants = await expected(), facts = wants.facts;
    say([seen.tiles.players.value, seen.tiles.commands.value, seen.tiles.triggers.value, seen.tiles.runs.value].join() === wants.tiles.join(), "the four numbers are the server's", [seen.tiles, wants.tiles]);
    say(JSON.stringify(seen.servers) === JSON.stringify(wants.servers), "the servers, the fullest first, with bars in proportion", [seen.servers, wants.servers]);
    say(JSON.stringify(seen.ran.map(function (row) { return row.slice(0, 3); })) === JSON.stringify(wants.ran), "what ran, the last one first", [seen.ran, wants.ran]);
    say(seen.facts.indexOf(facts.version) > 0 && /Velocity 3\.4\.0[, ]/.test(seen.facts) && !/SNAPSHOT/.test(seen.facts), "the version, the proxy and since when", seen.facts);
    // a new server has the examples of the default files: twelve commands are on, the two that reach others and all triggers are off
    var off = fresh ? "2 are off" : facts.commands.off + (vi ? " cái đang tắt" : " are off");
    say(seen.tiles.commands.side === off && (!fresh || seen.tiles.triggers.side === "15 are off") && seen.add, "how many are off, and the way to add something", [seen.tiles.commands, seen.tiles.triggers]);

    // M43b: what kept the plugin busy
    if (fresh) say(seen.load.title === null, "nothing ran, so there is no word about load");
    else if (busy) say(seen.load.rows.map(function (row) { return row.join(" "); }).join() === (vi ? "triggers lobby-hello opens 3.861 14 ms 1,9 s 212 đang chờ,commands /welcome opens 5.210 6,1 ms 803 ms,triggers news opens 9.920 0,9 ms 512 ms,triggers rank-up opens 1.210 0,6 ms 208 ms 1 đang chờ bị làm chậm,triggers vote-reward opens 412 8,8 ms 96 ms 36 đang chờ, Xem mọi người chơi   3,9 ms 402 ms"
      : "triggers lobby-hello opens 3,861 14 ms 1.9 s 212 waiting,commands /welcome opens 5,210 6.1 ms 803 ms,triggers news opens 9,920 0.9 ms 512 ms,triggers rank-up opens 1,210 0.6 ms 208 ms 1 waiting slowed down,triggers vote-reward opens 412 8.8 ms 96 ms 36 waiting, Look at all players   3.9 ms 402 ms")
      && seen.load.says === (vi ? "Đã làm việc 4 s trong 58 phút vừa qua, tức 0,11 % sức của một nhân CPU. 249 lần chạy đang chờ." : "At work for 4 s in the last 58 minutes, that is 0.11 % of one processor core. 249 runs wait at a pause.") && !seen.load.held, "what kept the plugin busy, the most first", seen.load);
    else say(seen.load.rows.length === 5 && seen.load.rows[3].slice(0, 3).join(" ").trim() === "triggers deleted-since" && !seen.load.held, "what was deleted since is named, and leads nowhere", seen.load);

    if (fresh) {
      // ---- a new server ----
      say(seen.mark === "pass" && seen.heading === "Nothing needs attention" && seen.looked === "12 commands and 0 triggers checked" && !seen.needs.length, "a new server has nothing to report", [seen.mark, seen.heading, seen.looked]);
      say(seen.tiles.runs.value === "0" && !seen.tiles.runs.way && !seen.ran.length && !seen.next.length && await page.locator(".ov-none").count() === 1, "nothing has run and nothing is planned", seen.tiles.runs);
      // the first run ever, while somebody looks
      await happens("overview/run/welcome");
      await pass();
      say((await shown()).tiles.runs.value === "1" && !(await shown()).ran.length, "a trigger that is off is counted, not listed");
      say(!(await faults()).length && await columnsEven(), "and everything stays in its place");
    } else if (busy) {
      // ---- 1,240 players, 40 servers, a hundred triggers ----
      say(seen.tiles.players.value === (vi ? "1.240" : "1,240") && facts.servers.length === 40 && facts.triggers.on + facts.triggers.off === 100, "1,240 players on 40 servers, a hundred triggers");
      say(seen.servers.length === 5 && seen.ran.length === 8 && seen.next.length === 5 && seen.more.join() === (vi ? "servers: Xem cả 40,next: Xem cả 7,ran: Xem cả 12,load: Xem cả 7" : "servers: Show all 40,next: Show all 7,ran: Show all 12,load: Show all 7"), "the first of each list, and a way to the rest", seen.more);
      var left = facts.servers.slice(5).reduce(function (sum, one) { return sum + one.players; }, 0);
      say(seen.rest.indexOf(vi ? "35 server khác" : "35 more servers") >= 0 && seen.rest.replace(/[.,]/g, "").endsWith(String(left)), "the others are added up", [seen.rest, left]);
      say(seen.next.map(function (row) { return row[3]; }).join() === "time,time,time,time,repeat" && seen.next[4][1] === (vi ? "mỗi 45 giây" : "every 45 seconds"), "schedules by their time, then intervals", seen.next);
      var york = seen.next.filter(function (row) { return row[0] === "new-york-morning"; })[0], here = await page.evaluate(function () { return Intl.DateTimeFormat().resolvedOptions().timeZone; });
      say(!york || (here === "America/New_York" ? york[2] === "" : / America\/New_York$/.test(york[2])), "a time of another time zone says so", york);
      for (var list of ["servers", "next", "load", "ran"]) await press("#ov-more-" + list);
      var everything = await shown();
      bad = await faults(true);
      await picture("all");
      say(everything.servers.length === 40 && everything.next.length === 7 && everything.ran.length === 12 && !bad.length, "all of them on request, in their place", bad);
      say(everything.load.rows.length === 9 && everything.load.rows[7][1] === (vi ? "31 mục khác" : "31 others"), "what was little work is one row", everything.load.rows[7]);
      say(await page.evaluate(function () { return document.activeElement.id; }) === "ov-more-ran", "the focus stays on the button");
      var scroll = await page.evaluate(function () { var list = document.querySelector(".ov-servers"); list.scrollTop = 200; return [list.scrollHeight > list.clientHeight + 100, list.tabIndex, list.scrollTop]; });
      say(scroll[0] && scroll[1] === 0 && scroll[2] === 200, "forty servers have their own scroll bar, also for the keyboard", scroll);
      var where = await places();
      await happens("overview/run/lobby-hello"); await happens("overview/join/creative"); await happens("overview/join/duels-1");
      await pass();
      var later = await shown();
      say(later.tiles.players.value === (vi ? "1.242" : "1,242") && later.ran[0][1] === (vi ? "3.862" : "3,862") && await places() === where && await page.evaluate(function () { return document.querySelector(".ov-servers").scrollTop; }) === 200, "new numbers move nothing, not even the list somebody scrolls", later.tiles.players);
      for (list of ["ran", "load", "next", "servers"]) await press("#ov-more-" + list);
      say((await shown()).more.join() === seen.more.join() && await columnsEven(), "and back to the short lists");
      // a page with everything on it is drawn at once
      var took = await page.evaluate(function () { overview.all = { servers: true, next: true, ran: true, load: true }; var times = []; for (var i = 0; i < 9; i++) { var before = performance.now(); renderOverview(); document.body.offsetHeight; times.push(performance.now() - before); } overview.all = {}; renderOverview(); return times.sort(function (a, b) { return a - b; })[4]; });
      say(took < 600, "with everything on it, it is drawn in " + Math.round(took) + " ms");
    } else {
      // ---- what needs attention ----
      say(seen.mark === "fail" && seen.heading === (vi ? "Có 5 chỗ cần xử lý" : "5 things need attention") && seen.looked === (vi ? "Đã kiểm tra 7 lệnh và 4 trigger" : "7 commands and 4 triggers checked"), "the heading counts them", [seen.mark, seen.heading, seen.looked]);
      say(seen.needs.map(function (need) { return need.kind + " " + need.name + " " + need.marks.join("+"); }).join() === "triggers on-join fail,commands welcome fail,triggers on-first-join fail+fail,triggers after-welcome unsure", "one entry for each definition, what failed first", seen.needs);
      say(seen.needs.every(function (need) { return need.says.every(function (one) { return /^[\p{Lu}\d].*[.?]$/u.test(one); }); }) && /^(1\/128 lần chạy bị lỗi\. Lần gần nhất \(\d+:\d\d\): |1 of 128 runs failed\. The last one \(\d+:\d\d [AP]M\): )/.test(seen.needs[0].says[0]), "each a sentence in the page's language, with the reader's time", seen.needs[0]);
      say(seen.ran[0][3] === (vi ? "1 lần lỗi" : "1 failed") && seen.ran[1][3] === "", "a trigger that failed is marked in the list too", seen.ran);
      say(!seen.more.length && !seen.draft && !seen.next.length, "short lists have no button", seen.more);

      // ---- asking again ----
      asked.length = 0;
      await page.focus("#overview-again");
      await press("#overview-again");
      await page.waitForFunction(function () { var b = document.getElementById("overview-again"); return b && !b.disabled && document.activeElement === b; });
      say(asked.filter(function (one) { return one === "page"; }).length === 1, "Check again asks once and keeps the focus", asked);
      await page.route("**/api/overview", function (route) { route.fulfill({ status: 500, contentType: "application/json", body: "{\"message\":\"boom\"}" }); });
      await press("#overview-again");
      await page.waitForSelector("#overview-host .state-box.error");
      bad = await faults();
      await picture("failed");
      await page.unroute("**/api/overview");
      await press("#overview-host .state-box.error button");
      await drawn();
      say(!bad.length, "a failure says so, and Try again brings the page back", bad);

      // ---- the numbers while the page is open ----
      await page.evaluate(function () { window.nodes = Array.from(document.querySelectorAll("#overview-host *")); });
      where = await places();
      await happens("overview/join/lobby"); await happens("overview/run/on-command"); await happens("overview/work/welcome");
      await page.waitForFunction(function () { return document.querySelector("#ov-tile-players .ov-tile-value").textContent === "3"; }, null, { timeout: 9000 });
      later = await shown();
      say(later.servers.map(function (row) { return row.join(" "); }).join() === "lobby 2 100,survival 1 50,minigames 0 0" && later.tiles.runs.value === "297" && later.ran[3][1] === "32", "they come by themselves, a few seconds later", [later.servers, later.ran]);
      say(await places() === where && await page.evaluate(function () { return window.nodes.every(function (node) { return node.isConnected; }); }), "in their place: nothing moves and nothing is drawn again");
      say(later.load.rows[1].slice(3).join() === (vi ? "213,5 ms,23 ms" : "213,5 ms,23 ms"), "the work of a command too", later.load.rows);
      await happens("overview/work/on-command"); await happens("overview/slow/14");
      await pass();
      later = await shown();
      bad = await faults();
      say(later.load.rows.length === 6 && later.load.rows[4][1] === "on-command" && later.load.held.indexOf(vi ? "14 việc đang xếp hàng sau 9 việc chậm" : "14 tasks stand in line behind 9 slow ones") === 0 && !bad.length, "a new one comes after the others, and what is held up is said", [later.load, bad]);
      await happens("overview/slow/0"); await pass();
      say(!(await shown()).load.held, "and no more once it is over");
      await happens("overview/fail/after-welcome");
      await pass();
      later = await shown();
      say(later.heading === (vi ? "Có 6 chỗ cần xử lý" : "6 things need attention") && later.again === (vi ? "Xem" : "Show") && later.needs.length === 4 && later.ran[1][3] === (vi ? "1 lần lỗi" : "1 failed"), "a trigger that starts to fail is counted at once, and shown when somebody asks", [later.heading, later.again, later.ran]);
      await press("#overview-again");
      await page.waitForFunction(function () { return document.querySelector(".ov-need strong").textContent === "after-welcome"; });
      later = await shown();
      say(later.needs.length === 4 && later.needs[0].marks.join() === "fail,unsure" && later.again === (vi ? "Kiểm tra lại" : "Check again"), "then it stands first", later.needs);
      await happens("overview/load");
      await pass();
      later = await shown();
      say(later.heading === (vi ? "Có 4 chỗ cần xử lý" : "4 things need attention") && later.needs[0].name === "welcome", "after somebody's change the page is brought up to date by itself", later.heading);
      await happens("overview/clear");
      await pass();
      later = await shown();
      say(!later.ran.length && later.tiles.runs.value === "0" && !later.tiles.runs.way && await columnsEven(), "an emptied history leaves no empty table", later.tiles.runs);
      await happens("overview/run/on-join"); await pass();
      await happens("overview/run/on-command"); await pass();
      later = await shown();
      say(later.ran.map(function (row) { return row[0] + " " + row[1]; }).join() === "on-join 1,on-command 1" && later.tiles.runs.way && !(await faults()).length, "a trigger that runs for the first time comes last, so the others stay", later.ran);

      // ---- a page nobody sees ----
      await page.evaluate(function () { Object.defineProperty(document, "visibilityState", { value: "hidden", configurable: true }); document.dispatchEvent(new Event("visibilitychange")); });
      asked.length = 0;
      await page.waitForTimeout(5600);
      say(!asked.length, "a page nobody sees asks for nothing", asked);
      await happens("overview/run/on-command");
      await page.evaluate(function () { delete document.visibilityState; document.dispatchEvent(new Event("visibilitychange")); });
      await page.waitForFunction(function () { return document.querySelector("#ov-ran tbody .ov-name").textContent === "on-command"; });
      say(asked[0] === "page", "seen again, it is up to date and in order", asked);

      // ---- the ways out, and back ----
      await press('.ov-need:nth-child(2) .link');
      await page.waitForSelector('#detail h2:has-text("on-first-join")');
      say(await page.locator("#overview-host").isHidden() && await page.evaluate(function () { return state.kind; }) === "triggers", "Open goes to the definition");
      await page.goBack();
      await drawn();
      say(await page.evaluate(function () { return state.overviewOpen && location.hash === ""; }), "and Back returns to the Overview");
      await press("#ov-ran tbody tr:nth-child(1) .ov-name");
      await page.waitForSelector('#detail h2:has-text("on-command")');
      await page.waitForSelector("#detail-panel-runs:not([hidden])");
      say(true, "a trigger that ran opens at its recent runs");
      await press("#overview-tab");
      await drawn();
      await press("#ov-tile-commands");
      await page.waitForFunction(function () { return state.kind === "commands" && !state.overviewOpen && document.getElementById("list").offsetWidth > 0; });
      say(true, "the number of commands leads to the commands");
      await press("#overview-tab");
      await drawn();
      await press("#ov-tile-runs");
      say(await page.evaluate(function () { var r = document.getElementById("ov-ran").getBoundingClientRect(); return document.activeElement.id === "ov-ran" && r.top >= 0 && (r.bottom <= innerHeight || r.top < innerHeight / 2); }), "the number of runs leads to what ran");
      await page.evaluate(function () { scrollTo(0, 400); });
      await press("#overview-tab");
      say(await page.evaluate(function () { return state.overviewOpen && scrollY; }) === 0, "a click on the open page goes back to its top");
      await page.reload();
      await drawn();
      say(true, "a reload stays there");
      for (var other of ["about", "configs", "backups", "help"]) {
        if (other === "about" && !await page.locator("#about-tab").isVisible()) { await press("#session-account"); await press("#session-about"); }
        else await press("#" + other + "-tab");
        await page.waitForSelector("#" + other + "-host:not(.hidden)");
        var both = await page.locator("#overview-host").isVisible();
        await press("#overview-tab");
        await drawn();
        if (both || await page.locator("#" + other + "-host").isVisible()) { say(false, "it shares the screen with " + other); break; }
      }
      await press('.tab[data-kind="triggers"]');
      // on a phone the definition that was open there takes the place of the list
      say(await page.locator("#overview-host").isHidden(), "each page replaces the other");
      await page.waitForFunction(function () { return ["#list", "#detail h2"].some(function (part) { var node = document.querySelector(part); return node && node.offsetWidth > 0; }); });
      await press("#overview-tab");
      await drawn();

      // ---- the other language, in place ----
      await page.evaluate(function (other) { return setLocale(other); }, vi ? "en" : "vi");
      await page.waitForFunction(function (title) { return document.querySelector("#overview-host h2").textContent === title; }, vi ? "Overview" : "Tổng quan");
      bad = await faults();
      say(!bad.length && /^\d+ things need attention$|^Có \d+ chỗ cần xử lý$/.test((await shown()).heading), "the other language fits as well", bad);
      await page.evaluate(function (own) { return setLocale(own); }, how.locale);

      if (how.all) {
        // ---- the keyboard ----
        if (!how.touch) {
          await page.focus("#overview-add");
          var stops = [], none = [];
          for (var i = 0; i < 40; i++) {
            var stop = await page.evaluate(function () {
              var e = document.activeElement, style = getComputedStyle(e);
              return e.closest("#overview-host") ? { name: e.id || e.textContent, ring: style.outlineStyle !== "none" && parseFloat(style.outlineWidth) > 0 || style.boxShadow !== "none" } : null;
            });
            if (!stop) break;
            stops.push(stop.name);
            if (!stop.ring) none.push(stop.name);
            await page.keyboard.press("Tab");
          }
          var buttons = await page.evaluate(function () { return document.querySelectorAll("#overview-host button").length; });
          say(stops.length === buttons && !none.length, "Tab reaches every control, and each shows that it has the focus", [stops.length, buttons, none]);
        }
        // ---- something is made from here ----
        await press("#overview-add");
        await page.waitForSelector("#preset-announcement");
        say(await page.locator(".ps-blank .ps-row").count() === 2, "Add offers a blank command and a blank trigger, and every preset");
        await picture("add");
        await page.keyboard.press("Escape");
        await page.waitForSelector("#preset-overlay", { state: "detached" });
        say(await page.evaluate(function () { return state.overviewOpen; }), "closing them stays on the page");
        for (var made of [["commands", "made-here"], ["triggers", "made-here-too"]]) {
          var before = await page.evaluate(function () { return state.kind; });
          await press("#overview-add");
          await press("#preset-blank-" + made[0]);
          await page.fill("#add-name", made[1]);
          await picture("blank-" + made[0]);
          await press("#confirm-overlay-host .add-dialog .apply-actions .primary");
          await page.waitForSelector('#detail h2:has-text("' + made[1] + '")');
          var landed = await page.evaluate(function () { return { kind: state.kind, overview: state.overviewOpen || document.getElementById("overview-host").offsetWidth, draft: state.draft && state.draft.name, tab: document.querySelector(".nav-rail .active").dataset.kind }; });
          say(landed.kind === made[0] && !landed.overview && landed.draft === made[1] && landed.tab === made[0], "a blank one of the " + made[0] + " made here opens on its own page (last open: " + before + ")", landed);
          await page.goBack();
          await drawn();
        }
        say(await page.locator(".ov-draft").count() === 1, "and Back returns here, with a word about the open draft");
        await noDrafts();
        // ---- a draft that waits ----
        await page.evaluate(function () { return api("/api/commands/spawn/field", { method: "POST", body: { field: "server", value: "survival" } }).then(loadSession); });
        await page.waitForSelector(".ov-draft");
        say((await shown()).draft.length > 20, "an open draft is said not to be part of it");
        await noDrafts();
        // ---- the server goes away, the session ends ----
        await page.route("**/api/overview/live*", function (route) { route.abort(); });
        await page.evaluate(function () { return Promise.resolve(overviewPass()); });
        await page.waitForFunction(function () { return overview.lost === 1; });
        say(await page.locator("#gate").isHidden(), "one lost answer is no reason to stop");
        for (i = 2; i <= 3; i++) { await page.evaluate(function () { overviewPass(); }); await page.waitForTimeout(150); }
        await page.waitForSelector("#gate:not(.hidden)");
        await page.unroute("**/api/overview/live*");
        await page.waitForSelector("#gate", { state: "hidden", timeout: 12000 });
        await drawn();
        say(true, "after three the page says that the server is gone, and comes back with it");
        await happens("mode/expire");
        await page.evaluate(function () { overviewPass(); });
        await page.waitForSelector("#gate:not(.hidden)");
        say(await page.evaluate(function () { return state.gateKey; }) === "gate.expired", "a session that has ended says so");
        await happens("mode/ok");
        // ---- what an address or an older version left behind ----
        await page.goto(base + "/dev-login#vc-workspace=" + encodeURIComponent('{"kind":"triggers","selected":"on-join"}'));
        await page.waitForSelector('#detail h2:has-text("on-join")');
        say(await page.locator("#overview-host").isHidden(), "a link to a definition opens it, also in a tab that had the Overview open");
        await page.evaluate(function () { var key = "velocityconduit:m10-workspace:v1", saved = JSON.parse(sessionStorage.getItem(key)); delete saved.overviewOpen; saved.checkupOpen = true; window.addEventListener("pagehide", function () { sessionStorage.setItem(key, JSON.stringify(saved)); }); history.replaceState(null, "", location.href); });
        await page.reload();
        await drawn();
        say(true, "a tab that had the old Check-up open shows the Overview");
        var viewer = await context.newPage();
        await viewer.goto(base + "/dev-login?role=viewer");
        await viewer.waitForSelector("#overview-host .ov-tiles");
        say(await viewer.locator("#overview-add").count() === 0 && await viewer.locator(".ov-need").count() > 0, "someone who may only look sees it too, without Add");
        await viewer.close();
      }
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
  var port = 21200 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nOverview browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
