"use strict";

// Text tools browser acceptance (optional tool, like web-show-acceptance.cjs): drives the real Weditor page in a real Chromium
// against the dev mock server. Covers M40c: the tools above every field that holds a text players see, in the form of a
// command, of a subcommand, of an action and of a preset's questions; for the chosen words and for the whole text; the
// browser's own Undo, the keyboard, links and what is refused in them, what can be inserted where, a text with & codes,
// that a field is saved once, and somebody who may only look. At a laptop's 150% scale, on a wide screen, on a phone and on
// a very small one with a wide font, in both languages and themes.
//
// That what the tools write means what was asked is for text-tools-runtime.cjs and M40TextCheck.
//
// Needs `playwright` (with a Chromium); `axe-core` is used when present. Found through NODE_PATH or node_modules. When
// playwright is missing it prints SKIP and exits 0, so the Java-only path never fails.
// VC_TEXT_RUNS=laptop,phone runs only those; VC_ACCEPTANCE_DIR keeps a picture of every screen.

var path = require("path");
var fs = require("fs");
var cp = require("child_process");
var http = require("http");

function skip(reason) { console.log("SKIP Text tools browser acceptance: " + reason); process.exit(0); }

var playwright;
try { playwright = require("playwright"); } catch (e) { skip("playwright is not installed (set NODE_PATH to a folder that has it)"); }
var axeSource = null;
try { axeSource = fs.readFileSync(require.resolve("axe-core/axe.min.js"), "utf8"); } catch (e) { /* axe checks are skipped */ }

var root = path.resolve(__dirname, "..", "..");
var pictures = process.env.VC_ACCEPTANCE_DIR || null;
if (pictures) fs.mkdirSync(pictures, { recursive: true });

var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light", scaled: true },
  desk: { width: 1920, height: 1000, locale: "en", theme: "dark" },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true },
  small: { width: 320, height: 640, locale: "vi", theme: "light", touch: true, font: "Verdana" }
};
var wanted = (process.env.VC_TEXT_RUNS || Object.keys(RUNS).join(",")).split(",");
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
    localStorage.setItem("vc-weditor-all-parts", "1"); // nothing waits under More options here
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
        if (!r.width || style.visibility === "hidden" || e.closest("svg, .offscreen")) return;
        if (r.right > box.right + 1 || r.left < box.left - 9) /* the first tool's sign, not its frame, is in line with the field */ out.push("outside: " + (e.className || e.tagName));
        if (!e.children.length && e.textContent && style.display !== "inline" && e.clientWidth && e.scrollWidth > e.clientWidth + 1 && !e.classList.contains("text-side")) out.push("cut: " + e.textContent.slice(0, 40));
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
  function words(key, params) { return page.evaluate(function (ask) { return t(ask[0], ask[1]); }, [key, params || {}]); }
  async function open(kind, name) {
    await page.evaluate(function (go) { navShowDefinitions(go[0], go[1]); state.revealSelection = true; loadList(); }, [kind, name]);
    await page.waitForFunction(function (name) { var h = document.querySelector("#detail h2"); return h && h.textContent === name && document.getElementById("definition-show"); }, name);
    await page.waitForTimeout(150);
  }
  async function discard() { // what is typed and not saved yet would come back
    await page.evaluate(function () { document.activeElement.blur(); });
    await page.waitForTimeout(500);
    await page.evaluate(function () { return api("/api/draft/discard", { method: "POST", body: {} }).catch(function () { return null; }); });
    await page.reload();
    await page.waitForSelector("#definition-show, #overview-host .ov-tiles");
  }
  var field = "#field-message";
  // chooses some words of the field, or none of them
  async function mark(what) {
    await page.locator(field).evaluate(function (node, what) { node.focus(); var at = what ? node.value.indexOf(what) : node.value.length; node.setSelectionRange(at, at + what.length); node.dispatchEvent(new Event("select", { bubbles: true })); }, what || "");
  }
  function value() { return page.locator(field).inputValue(); }
  function chosen() { return page.locator(field).evaluate(function (node) { return document.activeElement === node && node.value.slice(node.selectionStart, node.selectionEnd); }); }
  function bar(rest) { return ".text-bar:has(~ " + field + ", ~ * " + field + ") " + (rest || ""); } // it is found again after the form was drawn anew
  function tool(id) { return bar('[data-tool="' + id + '"]'); }
  async function panelOf(id) { await press(tool(id)); await page.waitForSelector(".popover"); await page.waitForTimeout(60); }
  async function style(id, at) { // a phone has them in a panel
    if (await page.locator(tool(id)).isVisible()) return press(tool(id));
    await panelOf("style");
    await press(".text-choices button:nth-child(" + at + ")");
  }
  // the panel does not cover the words it is about, and is on the screen
  function place() {
    return page.evaluate(function (field) {
      var p = document.querySelector(".popover").getBoundingClientRect(), f = document.querySelector(field).getBoundingClientRect();
      return { on: p.left >= 0 && p.top >= 0 && p.right <= document.body.clientWidth + 1 && p.bottom <= innerHeight + 1, clear: p.bottom <= f.top + 1 || p.top >= f.bottom - 1, p: [p.top, p.bottom], f: [f.top, f.bottom] };
    }, field);
  }
  function groups() {
    return page.evaluate(function () {
      var out = {}, name = null;
      Array.prototype.forEach.call(document.querySelectorAll(".text-values > *"), function (node) { if (node.tagName === "STRONG") out[name = node.textContent] = []; else if (node.dataset.value) out[name].push(node.dataset.value); });
      return out;
    });
  }
  async function inserts() { await panelOf("insert"); await page.waitForSelector(".text-values button"); return groups(); }
  var saves = [];
  page.on("request", function (request) { if (request.method() !== "GET" && /\/api\/(commands|triggers)\//.test(request.url())) saves.push(request.url().replace(base, "") + " " + request.postData()); });

  try {
    await page.goto(base + "/dev-login");
    await page.waitForSelector("#overview-host .ov-tiles");
    var own = await words("ui.text.groupOwn"), about = await words("ui.text.groupPlayer"), network = await words("ui.text.groupNetwork"), started = await words("ui.text.groupRun"), bad, seen;

    // ---- a command's message: the bar ----
    await open("commands", "info");
    await page.locator(field).fill("Join our Discord server");
    await page.locator(field).scrollIntoViewIfNeeded();
    var look = await page.evaluate(function (ask) {
      var tools = Array.from(document.querySelectorAll(ask + " .text-tool")).filter(function (b) { return b.offsetParent; }), first = tools[0].getBoundingClientRect(), field = document.querySelector("#field-message").getBoundingClientRect();
      return { line: tools.every(function (b) { return Math.abs(b.getBoundingClientRect().top - first.top) < 1 && b.scrollHeight <= b.clientHeight + 1; }), tall: Math.min.apply(null, tools.map(function (b) { return b.offsetHeight; })), names: tools.map(function (b) { return b.getAttribute("aria-label"); }), stops: tools.filter(function (b) { return b.tabIndex === 0; }).length, above: first.bottom <= field.top + 1, left: Math.abs(document.querySelector(ask).getBoundingClientRect().left - field.left) };
    }, bar().trim());
    say(look.line && look.above && look.left < 1 && look.stops === 1 && look.names.every(Boolean) && look.tall >= (how.touch ? 40 : 28), "the tools stand in one line above the field, one stop for Tab", look);
    bad = await faults(bar().trim(), true);
    say(!bad.length, "and are whole", bad);
    await picture("bar");

    // ---- colour ----
    await mark("Discord");
    saves.length = 0;
    await panelOf("colour");
    seen = await place();
    bad = await faults(".popover", true);
    say(!bad.length && seen.on && seen.clear, "the colours are whole, and beside the words they are for", [bad, seen]);
    say(await page.locator(".text-aim").innerText() === await words("ui.text.forPart", { text: "Discord" }), "and say which words those are", await page.locator(".text-aim").innerText());
    await picture("colour");
    await page.waitForTimeout(500);
    say(!saves.length, "opening them saves nothing yet", saves);
    await press('.text-swatch[data-colour="gold"]');
    say(await value() === "Join our <gold>Discord</gold> server" && await chosen() === "Discord" && !await page.locator(".popover").count(), "a colour is for the chosen words, which stay chosen", [await value(), await chosen()]);
    await panelOf("colour");
    say(await page.locator('.text-swatch[aria-pressed="true"]').getAttribute("data-colour") === "gold", "the one they have is marked");
    await press('.text-swatch[data-colour="aqua"]');
    say(await value() === "Join our <aqua>Discord</aqua> server", "another one takes its place", await value());
    await page.keyboard.press("Control+z");
    say(await value() === "Join our <gold>Discord</gold> server", "Undo takes back the last change alone", await value());
    await page.keyboard.press("Control+z");
    say(await value() === "Join our Discord server", "and then the one before", await value());
    await page.keyboard.press("Control+y");
    say(await value() === "Join our <gold>Discord</gold> server", "Redo brings it back", await value());
    await mark("");
    await panelOf("colour");
    say(await page.locator(".text-aim").innerText() === await words("ui.text.forWhole"), "or that it is the whole text");
    await press(".text-blends button:nth-child(2)");
    say(/^<gradient:#[0-9a-f]{6}:#[0-9a-f]{6}>Join our Discord server<\/gradient>$/.test(await value()), "with nothing chosen it is for the whole text", await value());
    await panelOf("colour");
    await page.locator("#text-own-colour").evaluate(function (node) { node.value = "#12ab34"; });
    await press(".popover .text-row button:nth-of-type(1)");
    say(await value() === "<#12ab34>Join our Discord server</#12ab34>", "a colour of one's own", await value());
    await panelOf("colour");
    await press(".popover .text-row button:nth-of-type(2)");
    say(await value() === "Join our Discord server", "and none again", await value());

    // ---- bold and the others ----
    await mark("Discord");
    await style("bold", 1);
    await style("italic", 2);
    say(await value() === "Join our <bold><italic>Discord</italic></bold> server" || await value() === "Join our <italic><bold>Discord</bold></italic> server", "bold and italic", await value());
    say(await page.locator(tool("bold")).getAttribute("aria-pressed") === "true" && await page.locator(tool("underlined")).getAttribute("aria-pressed") === "false", "the tools show what the chosen words are");
    await page.keyboard.press("Control+b");
    await page.keyboard.press("Control+i");
    say(await value() === "Join our Discord server", "Ctrl+B and Ctrl+I take them away", await value());
    await page.keyboard.press("Control+u");
    say(await value() === "Join our <underlined>Discord</underlined> server", "Ctrl+U underlines", await value());
    await page.keyboard.press("Control+u");
    if (!how.touch) {
      // the field is saved when it is left for a tool: the form is drawn anew, and the keyboard is still on that tool
      var saved = page.waitForResponse(function (r) { return r.request().method() === "POST" && /\/api\/commands\/info\/form$/.test(r.url()); });
      await page.locator(field).evaluate(function (node) { window.vcOld = node; node.value += "!"; node.dispatchEvent(new Event("input", { bubbles: true })); node.dispatchEvent(new Event("change", { bubbles: true })); });
      await page.locator(tool("insert")).focus();
      await saved;
      await page.waitForFunction(function () { return !window.vcOld.isConnected; });
      say(await page.evaluate(function () { return document.activeElement.dataset.tool; }) === "insert", "a save that draws the form anew leaves the keyboard on its tool", await focus());
      await page.locator(field).evaluate(function (node) { node.value = node.value.slice(0, -1); node.dispatchEvent(new Event("input", { bubbles: true })); });
      await page.locator(tool("colour")).focus();
      await page.keyboard.press("ArrowRight");
      say(await page.evaluate(function () { return document.activeElement.dataset.tool; }) === "bold", "the arrows go from tool to tool");
      await page.keyboard.press("ArrowLeft");
      await page.keyboard.press("ArrowLeft");
      await page.keyboard.press("Enter");
      await page.waitForSelector(".popover");
      await page.keyboard.press("Escape");
      say(await page.evaluate(function () { return document.activeElement.dataset.tool; }) === "insert" && !await page.locator(".popover").count(), "Enter opens a panel, Escape closes it and goes back");
      // a save that comes back while the panel is open is drawn once it is closed, and the button is another one then
      await page.keyboard.press("Enter");
      await page.waitForSelector(".popover");
      await page.evaluate(function () {
        window.vcTool = document.activeElement.closest(".popover") ? popover.anchor : document.activeElement;
        drawAgain("command-form", function () { var back = rememberFocus(), host = document.getElementById("form-fields"), copy = window.vcTool.cloneNode(true); window.vcTool.replaceWith(copy); copy.removeAttribute("data-pressed"); window.vcBack = back() && host.contains(document.activeElement); });
      });
      await page.keyboard.press("Escape");
      await page.waitForFunction(function () { return "vcBack" in window; });
      say(await page.evaluate(function () { return window.vcBack && !window.vcTool.isConnected && document.activeElement.dataset.tool; }) === "insert", "and stays there when a save that waited behind it is drawn");
      await page.evaluate(function () { document.activeElement.replaceWith(window.vcTool); }); // the copy does nothing
    }

    // ---- links ----
    await mark("Discord");
    await panelOf("link");
    seen = await place();
    bad = await faults(".popover", true);
    say(!bad.length && seen.on && seen.clear && await focus() === "text-link-value" && !await page.locator("#text-link-remove").isVisible(), "the link's panel is whole, and asks for the address", [bad, seen, await focus()]);
    await page.fill("#text-link-value", "not an address");
    await press("#text-link-add");
    say(await page.locator("#text-link-problem").innerText() === await words("ui.text.badUrl") && await focus() === "text-link-value", "what is no address is said", await page.locator("#text-link-problem").innerText());
    await page.fill("#text-link-value", "https://example.com/%player_name%");
    await press("#text-link-add");
    say(await page.locator("#text-link-problem").innerText() === await words("ui.text.noValues", { value: "%player_name%" }), "so is a placeholder in one");
    await picture("link");
    await page.fill("#text-link-value", "example.com/?a=1&b=2");
    await page.keyboard.press("Enter");
    say(await value() === "Join our <click:open_url:'https://example.com/?a=1&b=2'>Discord</click> server" && !/has-codes/.test(await page.locator(bar().trim()).getAttribute("class")), "an address gets its https://, and its & is no colour code", await value());
    await mark("scor");
    await panelOf("link");
    say(await page.inputValue("#text-link-value") === "https://example.com/?a=1&b=2" && await page.locator("#text-link-add").innerText() === await words("ui.text.changeLink") && await page.locator("#text-link-remove").isVisible(), "a part of a link shows the link");
    say(await page.locator(".text-aim").innerText() === await words("ui.text.forPart", { text: "Discord" }), "which is changed as a whole", await page.locator(".text-aim").innerText());
    await press('.text-choice[data-kind="show_text"]');
    await page.fill("#text-link-value", "It's &afree");
    await press("#text-link-add");
    seen = await value();
    say(/<hover:show_text:/.test(seen) && /<green>free/.test(seen) && !/&a/.test(seen) && /<click:open_url/.test(seen), "a text on hover beside it, with tags", seen);
    await mark("scor");
    await panelOf("link");
    await press("#text-link-remove");
    seen = await value();
    say(!/<click/.test(seen) && /<hover/.test(seen), "Remove takes the link away whole and leaves the other", seen);
    await page.locator(field).fill("Read the rules");
    await mark("rules");
    await panelOf("link");
    await press('.text-choice[data-kind="run_command"]');
    await page.fill("#text-link-value", "rules 2");
    await press("#text-link-add");
    say(await value() === "Read the <click:run_command:'/rules 2'>rules</click>", "a command gets its /", await value());

    // ---- what can be inserted ----
    await page.locator(field).fill("Ping: ");
    await mark("");
    var offered = await inserts();
    seen = await place();
    bad = await faults(".popover", true);
    say(!bad.length && seen.on && seen.clear, "what can be inserted is whole, and beside the field", [bad, seen]);
    await picture("insert");
    say(!offered[own] && offered[about].indexOf("player_name") === 0 && offered[network].length > 1 && !offered[started] && await page.locator(".text-values .text-side").count() > 5, "it is named by what it means, the player first, with an example", offered);
    await page.fill("#text-insert-find", "PING");
    offered = await groups();
    say(Object.keys(offered).length === 1 && offered[about].indexOf("player_ping") >= 0, "a word finds it", offered);
    await page.fill("#text-insert-find", "zzzz");
    say(await page.locator(".text-values").innerText() === await words("ui.text.none"), "or says that there is none");
    await page.fill("#text-insert-find", "player_ping");
    await page.locator("#text-insert-find").press("Enter");
    say(await value() === "Ping: %player_ping%", "Enter takes the first", await value());
    await mark("");
    offered = await inserts();
    await press('.text-values [data-value="random"]');
    say(/^Ping: %player_ping%%random:[^%]+%$/.test(await value()) && /^\d/.test(await chosen() || ""), "what stands after its colon is chosen, to be typed over", [await value(), await chosen()]);

    // ---- saved once ----
    await page.locator(field).fill("one two");
    await mark("two");
    saves.length = 0;
    await panelOf("colour");
    await page.keyboard.press("Escape");
    await page.waitForTimeout(500);
    say(saves.filter(function (one) { return /one two/.test(one); }).length === 1, "closed without a choice, what was typed is saved, once", saves);
    // the field was drawn anew by that, and the words are still the ones a tool is for
    await panelOf("colour");
    await press('.text-swatch[data-colour="green"]');
    say(await value() === "one <green>two</green>", "after that save the chosen words are still chosen", await value());
    await page.keyboard.press("Control+z");
    await mark("two");
    saves.length = 0;
    await panelOf("colour");
    await press('.text-swatch[data-colour="red"]');
    await page.waitForTimeout(500);
    var early = saves.length;
    await page.locator(field).press("Tab");
    await page.waitForTimeout(700);
    say(!early && saves.length === 1 && /one <red>two<\/red>/.test(saves[0].replace(/\\u003c/g, "<")), "after a choice it is saved when the field is left, once", [early, saves]);

    // ---- & codes ----
    await page.locator(field).fill("&aHi &lyou&r!");
    await page.locator(field).evaluate(function (node) { node.scrollIntoView({ block: "center" }); });
    seen = await page.evaluate(function (ask) { var b = document.querySelector(ask); return { tools: b.querySelector(".text-tools").offsetHeight, note: b.querySelector(".text-codes").innerText }; }, bar().trim());
    say(!seen.tools && seen.note.indexOf(await words("ui.text.codes")) >= 0, "a text with & codes says what the tools need", seen);
    bad = await faults(bar().trim(), true);
    say(!bad.length, "whole too", bad);
    await picture("codes");
    var before = await page.locator("#detail .mc-preview, #detail .message-preview").first().innerHTML().catch(function () { return null; });
    await press(bar(".text-codes button"));
    say(await value() === "<green>Hi <bold>you</bold></green>!" && await page.locator(tool("colour")).isVisible(), "one press changes them to tags, and the tools are there", await value());
    await page.waitForTimeout(500); // long enough for a field that was left to be saved and drawn anew
    say(!before || before.replace(/<[^>]*>/g, "") === (await page.locator("#detail .mc-preview, #detail .message-preview").first().innerHTML()).replace(/<[^>]*>/g, ""), "the preview shows the same words");
    await page.keyboard.press("Control+z");
    say(await value() === "&aHi &lyou&r!", "Undo brings the codes back", await value());
    await page.locator(field).fill("Join us");
    await discard();
    await open("commands", "info");

    // ---- what someone types after the command ----
    await page.fill("#field-command", "/info [who:player] [why:text]");
    offered = await inserts();
    say(offered[own] && offered[own].join() === "who,why", "a command's own parameters come first, as they stand in the field right now", offered);
    await press('.text-values [data-value="why"]');
    say(/%why%$/.test(await value()), "and are inserted by name", await value());
    await discard();

    // ---- a subcommand ----
    await open("commands", "reload_all");
    await press("#nested-subcommands .way > .way-head > .way-open");
    field = "#part-field-message";
    await page.waitForSelector(field);
    await mark("quick");
    await style("bold", 1);
    say(await value() === "<bold>quick</bold> reload", "a subcommand's message has the tools too", await value());
    bad = await faults(bar().trim(), false);
    var lines = await page.evaluate(function (ask) { return Array.from(document.querySelectorAll(ask + " .text-tool-name")).filter(function (n) { return n.offsetHeight; }).map(function (n) { return n.offsetHeight + "@" + Math.round(n.getBoundingClientRect().top); }); }, bar().trim());
    say(!bad.length && new Set(lines).size === 1 && parseInt(lines[0], 10) < 24, "whole in there, in one line", [bad, lines]);
    await picture("subcommand");
    await discard();

    // ---- a field that holds no text for players: a command, with only its placeholders ----
    await open("commands", "reload_all");
    await press("#nested-steps .block-open");
    field = "#step-command";
    await page.waitForSelector(field);
    await page.locator(field).fill("give  " + "diamond ".repeat(20));
    await page.evaluate(function (ask) { var input = document.querySelector(ask); input.focus(); input.setSelectionRange(5, 5); }, field);
    seen = await page.evaluate(function (ask) {
      var input = document.querySelector(ask), button = input.nextElementSibling, a = input.getBoundingClientRect(), b = button.getBoundingClientRect(), style = getComputedStyle(input);
      return { tools: document.querySelectorAll("#nested-steps .text-tool").length, room: b.left - (a.right - parseFloat(style.paddingRight)), inside: b.right <= a.right + 1 && b.top >= a.top - 1 && b.bottom <= a.bottom, tab: button.tabIndex, tall: b.height };
    }, field);
    say(seen.tools === 1 && seen.room >= 0 && seen.inside && seen.tab === 0 && seen.tall >= 28, "a command has Insert at the end of its line, and the text keeps clear of it", seen);
    await press(field + " + .text-tool");
    await page.waitForSelector(".text-values button");
    offered = await groups();
    bad = await faults(".popover", true);
    say(!bad.length && offered[about].indexOf("player_name") === 0 && !await page.locator(".text-signs").count(), "it offers the values and no signs of the game", [bad, offered]);
    await picture("command");
    await press('.text-values [data-value="player_name"]');
    say(/^give %player_name% diamond /.test(await value()) && await page.evaluate(function (ask) { return document.activeElement === document.querySelector(ask); }, field), "what is chosen stands where the cursor was", await value());
    await discard();

    // ---- an action of a trigger, and what it can say ----
    field = "#action-field-message";
    async function action(name, slot) {
      await open("triggers", name);
      await page.waitForFunction(function () { var list = document.getElementById("action-editor"); return list && !list.inert && document.querySelector("#action-add > .act-plus"); });
      await page.evaluate(function (slot) {
        if (slot) showHandler("", slot); else document.querySelector("#action-add > .act-plus").click();
        var host = document.getElementById("action-add" + (slot ? "-" + slot.replace("_", "-") : "")), find = host.querySelector(".pick-input");
        find.value = "message"; find.dispatchEvent(new Event("input", { bubbles: true })); host.querySelector(".pick-item[data-id='message']").click();
      }, slot);
      await page.waitForSelector(field);
      await page.locator(field).fill("Hi ");
      await mark("");
      var got = await inserts();
      return got;
    }
    offered = await action("on-command");
    bad = await faults(".popover", false);
    say(!bad.length && offered[own].indexOf("command") >= 0 && offered[about] && offered[started], "a trigger's action: what its event brings comes first", [bad, offered]);
    await picture("action");
    await press('.text-values [data-value="command"]');
    say(await value() === "Hi %command%", "and is inserted", await value());
    offered = await action("on-command", "on_failure");
    say(offered[own].indexOf("failure_reason") >= 0, "where a failure is handled, what went wrong", offered[own]);
    await page.keyboard.press("Escape");
    offered = await action("on-schedule");
    say(!offered[about] && offered[network].length > 1, "a trigger that runs for the whole proxy has nothing about a player", offered);
    await page.keyboard.press("Escape");
    offered = await action("on-first-join");
    say(offered[about] && (!offered[own] || offered[own].indexOf("chain_source") < 0), "of several events only what all of them bring", offered[own]);
    await page.keyboard.press("Escape");
    await discard();

    // ---- a preset's questions ----
    await page.evaluate(function () { openPresets(); });
    await page.waitForSelector("#preset-search");
    await page.fill("#preset-search", "");
    await press("#preset-announcement");
    if (!await page.locator("#preset-in-name").count()) await press("#preset-use, .ps-dialog .primary");
    field = "#preset-in-message";
    await page.waitForSelector(field);
    await page.locator(field).fill("Vote for us today");
    await page.locator(field).evaluate(function (node) { node.scrollIntoView({ block: "center" }); });
    await mark("Vote");
    await panelOf("colour");
    seen = await place();
    bad = await faults(".popover", true);
    say(!bad.length && seen.on, "in a preset's dialog the panel lies above it, whole", [bad, seen]);
    await picture("preset");
    await press('.text-swatch[data-colour="yellow"]');
    say(await value() === "<yellow>Vote</yellow> for us today", "an answer players read has the tools", await value());
    offered = await (async function () { await mark(""); return inserts(); })();
    say(!offered[about] && offered[network], "and offers what makes sense there", offered);
    await page.keyboard.press("Escape");
    say(await page.locator("#preset-overlay").count() === 1 && !await page.locator(".popover").count(), "Escape closes the panel, not the dialog");
    await page.evaluate(function () { return null; });
    say(!await page.locator("#preset-in-every").evaluate(function (node) { return !!node.closest(".field-control, .ps-field, .field").querySelector(".text-bar"); }), "an answer that is no text has none");

    // ---- somebody who may only look ----
    var viewer = await context.newPage();
    await viewer.goto(base + "/dev-login?role=viewer");
    await viewer.waitForSelector("#overview-host .ov-tiles");
    await viewer.evaluate(function () { navShowDefinitions("commands", "info"); loadList(); });
    await viewer.waitForSelector("#detail .detail-head");
    await viewer.waitForTimeout(300);
    say(await viewer.locator(".text-bar").count() === 0, "somebody who may only look has no tools");
    await viewer.close();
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
  var port = 22800 + Math.floor(Math.random() * 400), queue = wanted.filter(function (id) { return RUNS[id]; });
  async function worker() { while (queue.length) await run(queue.shift(), port++); }
  await Promise.all([worker(), worker(), worker()]);
  var failed = results.filter(function (ok) { return !ok; }).length;
  console.log("\nText tools browser acceptance: " + (results.length - failed) + " passed, " + failed + " failed");
  process.exit(failed ? 1 : 0);
})().catch(function (e) { console.error(e); process.exit(1); });
