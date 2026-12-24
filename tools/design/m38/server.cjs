"use strict";

// M38 mockup, server side: the real Weditor page with the mockup's script and stylesheet added, signed in at once. Used
// by the dev mock server only (src/main/resources/web/mock-server.js); the plugin serves no such path.
//
//   /design/m38/          the page
//   /design/m38/names     every name in use, for the "already exists" message
//   /design/m38/raw       a definition, or all of a file, and the triggers they start, for Save as preset
//   /design/m38/save      puts the definitions of a preset in the mock's memory, so they appear in the list

var fs = require("fs");
var path = require("path");

function rawAction(action) {
  if (action.type === "delay") return { delay: action.fields.delay };
  return Object.assign({ type: action.type }, action.fields);
}
function rawOf(kind, entry) {
  var raw = {};
  if (kind === "commands") {
    raw.type = entry.type;
    Object.keys(entry.form || {}).forEach(function (key) { if (entry.form[key] !== "") raw[key] = entry.form[key]; });
  } else {
    raw.on = entry.on.length === 1 ? entry.on[0] : entry.on.slice();
    ["from", "to", "every", "scope", "at", "days", "timezone", "cooldown", "once", "max_times", "conditions", "proxy_conditions"].forEach(function (key) {
      if (entry[key] != null && entry[key] !== false) raw[key] = Array.isArray(entry[key]) && entry[key].length === 1 && typeof entry[key][0] === "string" ? entry[key][0] : entry[key];
    });
  }
  if (entry.actions) raw.actions = entry.actions.map(rawAction);
  if (entry.steps) {
    raw["to-run"] = {};
    entry.steps.forEach(function (step) { raw["to-run"][step.key] = Object.assign({}, step.fields); });
  }
  if (entry.children && entry.children.length) {
    raw.subcommands = {};
    entry.children.forEach(function (child) { raw.subcommands[child.name] = Object.assign({ type: child.type }, child.fields); });
  }
  if (entry.then && entry.then.length) raw.then = entry.then.slice();
  return raw;
}

// Every name that is in use, in small letters as the plugin compares them: definitions, the other names of a command, the
// word that players type for it, and the files.
function namesInUse(mock) {
  var used = { commands: {}, triggers: {}, files: [] };
  ["commands", "triggers"].forEach(function (kind) {
    Object.keys(mock.store[kind]).forEach(function (name) { used[kind][name.toLowerCase()] = { is: "definition", name: name, file: mock.store[kind][name].file }; });
    Object.keys(mock.files[kind]).forEach(function (file) { used.files.push((kind + "/" + file).toLowerCase()); });
  });
  Object.keys(mock.store.commands).forEach(function (name) {
    var form = mock.store.commands[name].form || {};
    String(form.aliases || "").split(/[\s,]+/).filter(Boolean).forEach(function (alias) {
      used.commands[alias.toLowerCase()] = used.commands[alias.toLowerCase()] || { is: "alias", name: alias, owner: name };
    });
    var word = String(form.command || "").replace(/^\//, "").split(" ")[0];
    if (word) used.commands[word.toLowerCase()] = used.commands[word.toLowerCase()] || { is: "word", name: word, owner: name };
  });
  return used;
}

module.exports = function (mock) {
  var send = mock.send;
  return function (req, res, p, url) {
    if (p === "/design/m38/") {
      var html = fs.readFileSync(path.join(mock.web, "index.html"), "utf8")
        .replace("<link rel=\"stylesheet\" href=\"/style.css\">", "<link rel=\"stylesheet\" href=\"/style.css\">\n<link rel=\"stylesheet\" href=\"/design/m38/m38.css\">")
        .replace("<script src=\"/js/main.js\"></script>", "<script src=\"/design/m38/presets.js\"></script>\n<script src=\"/design/m38/m38.js\"></script>\n<script src=\"/js/main.js\"></script>");
      var signedIn = mock.signedIn(req);
      res.writeHead(200, Object.assign({ "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" }, signedIn ? {} : mock.newSession().headers));
      return res.end(html);
    }
    if (/^\/design\/m38\/(m38\.css|m38\.js|presets\.js)$/.test(p)) {
      res.writeHead(200, { "Content-Type": /css$/.test(p) ? "text/css" : "text/javascript; charset=utf-8", "Cache-Control": "no-cache" });
      return res.end(fs.readFileSync(path.join(__dirname, path.basename(p))));
    }
    if (p === "/design/m38/names") return send(res, 200, namesInUse(mock));
    if (p === "/design/m38/raw") {
      var kind = url.searchParams.get("kind"), found = [];
      function take(at, name) {
        var entry = mock.store[at] && mock.store[at][name];
        if (!entry || found.some(function (f) { return f.kind === at && f.name === name; }) || found.length > 60) return;
        found.push({ kind: at, name: name, raw: rawOf(at, entry) });
        startedBy(entry);
      }
      function startedBy(entry) {
        (entry.actions || []).forEach(function (action) { if (action.type === "run_trigger") take("triggers", action.fields.trigger); });
        (entry.then || []).forEach(function (next) { take("triggers", next); });
      }
      var file = url.searchParams.get("file"), inFile = Object.keys(mock.store[kind] || {}).filter(function (name) { return mock.store[kind][name].file === file; });
      inFile.forEach(function (name) { found.push({ kind: kind, name: name, raw: rawOf(kind, mock.store[kind][name]) }); }); // the file first, in its own order
      inFile.forEach(function (name) { startedBy(mock.store[kind][name]); });
      if (!file) take(kind, url.searchParams.get("name"));
      return found.length ? send(res, 200, { definitions: found }) : send(res, 404, { message: "not found" });
    }
    if (p === "/design/m38/save" && req.method === "POST") {
      var body = "";
      req.on("data", function (part) { body += part; });
      req.on("end", function () {
        JSON.parse(body).definitions.forEach(function (d) {
          var entry = (d.kind === "commands" ? mock.exampleCommand : mock.exampleTrigger)(d.raw);
          entry.file = d.file;
          entry.origin = "editor";
          mock.store[d.kind][d.name] = entry;
          mock.files[d.kind][path.basename(d.file)] = { origin: "editor" };
        });
        send(res, 200, { ok: true });
      });
      return;
    }
    return send(res, 404, "not found");
  };
};
