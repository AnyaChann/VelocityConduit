#!/usr/bin/env node
"use strict";
// Weditor with contents as large as an owner may make them: a list of 3,000 actions (sent in parts, drawn as it comes into
// sight), its preview and its test run, the same as YAML, and an import of 1,000 definitions. In Chromium against the dev
// mock server, on a laptop (Vietnamese) and on a phone (English).
// Usage: node tools/check/web-long-acceptance.cjs   (exit 0 = all passed; screenshots with VC_LONG_SHOTS=<folder>)
var cp = require("child_process"), http = require("http"), path = require("path"), playwright = require("playwright");
var root = path.resolve(__dirname, "..", ".."), pictures = process.env.VC_LONG_SHOTS || "";
var RUNS = {
  laptop: { width: 1280, height: 720, locale: "vi", theme: "light" },
  phone: { width: 390, height: 844, locale: "en", theme: "dark", touch: true }
};
var ACTIONS = 3000, results = [];

function startServer(port) {
  var server = cp.spawn(process.execPath, [path.join(root, "src", "main", "resources", "web", "mock-server.js"), String(port)], { stdio: "ignore" });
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
  var how = RUNS[id], server = await startServer(port), browser = await playwright.chromium.launch();
  var context = await browser.newContext({ reducedMotion: "reduce", viewport: { width: how.width, height: how.height }, isMobile: !!how.touch, hasTouch: !!how.touch });
  await context.addInitScript(function (set) { localStorage.setItem("vc-weditor-locale", set[0]); localStorage.setItem("vc-weditor-theme", set[1]); }, [how.locale, how.theme]);
  var page = await context.newPage(), errors = [], sent = [], step = 0;
  page.setDefaultTimeout(15000);
  page.on("pageerror", function (e) { errors.push(String(e)); });
  page.on("console", function (m) { if (m.type() === "error") errors.push(m.text()); });
  page.on("request", function (r) { if (r.method() === "POST") sent.push({ path: r.url().replace(/^.*?\/api/, "/api"), bytes: (r.postDataBuffer() || "").length, upload: r.headers()["x-vc-upload"] }); });
  function say(ok, name, extra) {
    results.push(!!ok);
    console.log((ok ? "PASS " : "FAIL ") + id + ": " + name + (extra !== undefined && !ok ? "  -> " + JSON.stringify(extra).slice(0, 600) : ""));
  }
  async function picture(name) { if (pictures) await page.screenshot({ path: path.join(pictures, id + "-" + (++step) + "-" + name + ".png") }); }
  async function press(target) { var at = typeof target === "string" ? page.locator(target).first() : target; if (how.touch) await at.tap(); else await at.click(); }
  function inside(where) { return page.evaluate(function (where) { return document.documentElement.scrollWidth <= innerWidth + 1 && !!document.querySelector(where); }, where); }
  async function words(key, params) { return page.evaluate(function (ask) { return t(ask[0], ask[1]); }, [key, params || {}]); }
  async function open(kind, name) {
    await page.evaluate(function (go) { navShowDefinitions(go[0], go[1]); state.revealSelection = true; loadList(); }, [kind, name]);
    await page.waitForFunction(function (name) { var h = document.querySelector("#detail h2"); return h && h.textContent === name && document.getElementById("detail-tabs"); }, name);
  }
  try {
    await page.goto("http://localhost:" + port + "/dev-login");
    await page.waitForFunction(function () { return window.state && state.session; });

    // ---- sent in parts ----
    await open("triggers", "on-leave");
    sent = [];
    var letters = await page.evaluate(async function (count) {
      var got = await api("/api/triggers/on-leave/yaml"), head = got.yaml.replace(/\r/g, "").split(/\n    actions:/)[0], text = head + "\n    actions:\n";
      for (var i = 1; i <= count; i++) text += "      - type: message\n        message: \"Dòng " + i + " " + "rất dài ".repeat(20) + "\"\n";
      var resp = await api("/api/triggers/on-leave/yaml", { method: "POST", body: { yaml: text, stamp: got.stamp } });
      state.draft = resp.draft;
      return text.length;
    }, ACTIONS);
    var parts = sent.filter(function (one) { return /^\/api\/upload/.test(one.path); }), last = sent[sent.length - 1];
    say(parts.length > 1 && parts.every(function (one) { return one.bytes <= 512 * 1024; }), "a definition of " + letters + " letters goes in " + parts.length + " parts, none over 512 KB", parts);
    say(last && /\/yaml$/.test(last.path) && last.upload && !last.bytes, "and the request itself only names them", last);

    // ---- the list ----
    var before = Date.now();
    await page.evaluate(function () { return loadDetail({ name: "on-leave" }); });
    await page.waitForSelector("#action-block-" + ACTIONS, { state: "attached" });
    console.log("  " + id + ": " + ACTIONS + " actions drawn in " + (Date.now() - before) + " ms");
    var lastRow = page.locator("#action-block-" + ACTIONS);
    var buttons = await lastRow.locator("button, select").count();
    await lastRow.scrollIntoViewIfNeeded();
    await page.waitForFunction(function (ask) { return document.querySelectorAll("#action-block-" + ask[0] + " button, #action-block-" + ask[0] + " select").length > ask[1]; }, [ACTIONS, buttons]).catch(function () { });
    say(await lastRow.locator("button, select").count() > buttons, "a line gets its buttons when it comes into sight");
    await press("#action-block-" + ACTIONS + " .block-open");
    var field = page.locator("#action-block-" + ACTIONS + " #action-field-message");
    await field.waitFor();
    say(await inside("#action-block-" + ACTIONS), "the last of them opens, and nothing is beside the window");
    await picture("last-action");
    await field.fill("the very last");
    await press("#action-block-" + ACTIONS + " .action-submit");
    await page.waitForFunction(function (n) { return !state.busy && document.querySelector("#action-block-" + n + " .preview").textContent.indexOf("the very last") >= 0; }, ACTIONS);
    say(await page.locator("#action-editor .blocks > li").count() === ACTIONS, "it is changed, and there are still " + ACTIONS);

    // ---- preview and test run ----
    await page.evaluate(function () { return typeof selectDetailTab === "function" ? selectDetailTab("dryrun") : null; }).catch(function () { });
    var shown = await page.evaluate(function (count) {
      var host = document.createElement("div");
      document.querySelector("#detail").appendChild(host);
      host.appendChild(actionPreviewFromList({ items: Array.from({ length: count }, function (_, i) { return { index: i, type: "message", effect: "message", line: "l" + i }; }) }));
      var first = host.querySelectorAll(".sim-step").length, all = host.querySelector(".preview-sim-all"), label = all.textContent;
      all.click();
      var out = { first: first, label: label, then: host.querySelectorAll(".sim-step").length, button: !!host.querySelector(".preview-sim-all") };
      host.remove();
      return out;
    }, ACTIONS);
    say(shown.first === 100 && shown.then === ACTIONS && !shown.button && shown.label === await words("ui.preview.all", { count: ACTIONS }), "a preview shows its first 100 steps, and all on request", shown);
    var tested = await page.evaluate(function () {
      function line(depth, state, key, params, action) { return { depth: depth, state: state, text: { key: key, params: params || {} }, message: key, action: action || null }; }
      var lines = [line(0, "PASS", "preview.dry.eventMatches", { event: "join" }), line(0, "INFO", "preview.dry.actions")], host = document.createElement("div");
      for (var i = 0; i < 40; i++) {
        for (var n = 1; n <= 10; n++) lines.push(line(2 * i + 1, "WOULD_EXECUTE", "preview.flow.step", { number: n }, { type: "message", effect: "message", line: "level " + i }));
        lines.push(line(2 * i + 1, "WOULD_EXECUTE", "preview.flow.stepRunTrigger", { target: "t" + i, number: 11 }, { type: "run_trigger", effect: "trigger", line: "t" + i }));
        if (i < 39) lines.push(line(2 * i + 2, "INFO", "preview.flow.triggerHeader", { name: "t" + i }), line(2 * i + 2, "INFO", "preview.dry.actions"));
      }
      lines.push(line(80, "UNKNOWN", "preview.chain.notFollowed", { target: "zzz" }));
      document.querySelector("#detail").appendChild(host);
      renderDryRunResult(host, { match: "PASS", lines: lines, notes: [{ message: "n", text: { key: "preview.chain.warnNotFollowed", params: {} } }] }, false);
      var out = { first: host.querySelectorAll(".dryrun-step").length, label: host.querySelector(".dryrun-all") && host.querySelector(".dryrun-all").textContent, notes: host.querySelectorAll(".dryrun-notes").length };
      if (host.querySelector(".dryrun-all")) host.querySelector(".dryrun-all").click();
      out.then = host.querySelectorAll(".dryrun-step").length;
      out.end = host.textContent.indexOf("zzz") >= 0;
      out.wide = document.documentElement.scrollWidth <= innerWidth + 1 && Array.from(host.querySelectorAll(".dryrun-step")).every(function (row) { return row.getBoundingClientRect().width > 120; });
      out.keys = /\b(ui|preview)\.[a-z]+\.[A-Za-z.]+/.test(host.textContent);
      host.id = "long-test";
      return out;
    });
    say(tested.first >= 90 && tested.first <= 100 && tested.label && tested.then > 400, "a test run shows its first 100 steps, and all on request", tested);
    say(tested.wide && !tested.keys, "a chain of 40 triggers stays inside the window", tested);
    say(tested.end, "and says where it was not followed any further", tested);
    await page.locator("#long-test").scrollIntoViewIfNeeded();
    await picture("test-run");
    await page.evaluate(function () { document.getElementById("long-test").remove(); });

    // ---- as YAML ----
    await press("#detail-tab-does");
    await press("#does-view-yaml");
    await press("#yaml-edit");
    await page.waitForSelector("#yaml-text");
    var typed = await page.evaluate(function () {
      var area = document.getElementById("yaml-text"), paint = document.querySelector(".yaml-paint"), rows = Array.from(paint.children), middle = Math.floor(rows.length / 2);
      var at = area.value.split("\n").slice(0, middle).join("\n").length;
      area.setSelectionRange(at, at);
      document.execCommand("insertText", false, "x");
      var now = Array.from(paint.children), fresh = now.filter(function (row) { return rows.indexOf(row) < 0; }).length;
      // a block opened in the middle makes the lines after it plain text, up to the end of the block
      area.setRangeText("\n        note: |\n          key: not a key\n", at, at, "end");
      area.dispatchEvent(new Event("input", { bubbles: true }));
      var line = Array.from(paint.children).filter(function (row) { return row.textContent.indexOf("not a key") >= 0; })[0];
      return { rows: rows.length, fresh: fresh, block: line && !line.querySelector(".yaml-key"), same: paint.textContent === area.value + "\n" };
    });
    say(typed.rows > 2 * ACTIONS && typed.fresh === 1, "a letter typed in the middle of " + typed.rows + " lines draws one line", typed);
    say(typed.block && typed.same, "the colours stay right after a change of more lines", typed);
    await picture("yaml");
    await page.evaluate(function () { forgetYamlTyping(); });

    // ---- an import ----
    sent = [];
    await page.evaluate(function () { openImportDialog(); });
    await page.waitForSelector("#import-paste");
    await page.evaluate(function () {
      var text = "commands:\n";
      for (var i = 0; i < 1000; i++) text += "  d" + i + ":\n    type: sequence\n    command: d" + i + "\n    description: \"" + "x".repeat(600) + "\"\n";
      document.getElementById("import-paste").value = text;
    });
    await press("#import-read");
    await page.waitForSelector("#import-item-1000");
    say(sent.some(function (one) { return /^\/api\/upload/.test(one.path); }) && sent.some(function (one) { return /import\/plan/.test(one.path) && one.upload; }), "an upload goes in parts too", sent);
    var kept = await page.evaluate(async function () {
      var other = document.getElementById("import-item-500"), own = document.getElementById("import-item-3"), select = document.getElementById("import-action-3");
      select.value = "skip";
      select.dispatchEvent(new Event("change"));
      for (var i = 0; i < 400 && document.getElementById("import-item-3") === own; i++) await new Promise(function (r) { setTimeout(r, 20); });
      return { other: document.getElementById("import-item-500") === other, own: document.getElementById("import-item-3") !== own, value: document.getElementById("import-action-3").value, count: document.querySelectorAll(".import-item").length };
    });
    say(kept.other && kept.own && kept.value === "skip" && kept.count === 1000, "a choice for one of 1,000 definitions draws that one", kept);
    await picture("import");

    say(!errors.length, "no error in the page", errors);
  } catch (e) {
    say(false, "HARNESS " + String(e && e.message).slice(0, 500));
    await picture("harness");
  } finally {
    await browser.close();
    server.kill();
  }
}

(async function () {
  var port = 18800 + Math.floor(Math.random() * 900);
  await Promise.all(Object.keys(RUNS).map(function (id, i) { return run(id, port + i); }));
  var ok = results.filter(Boolean).length;
  console.log("\n" + ok + " passed, " + (results.length - ok) + " failed");
  process.exit(ok === results.length ? 0 : 1);
})();
