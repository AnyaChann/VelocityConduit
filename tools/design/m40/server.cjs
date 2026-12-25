"use strict";

// M40 mockup, server side: the real Weditor page with the mockup's script and stylesheet added, signed in at once. Used by
// the dev mock server only (src/main/resources/web/mock-server.js); the plugin serves no such path.
//
//   /design/m40/       the page
//   /design/m40/yaml   a definition as YAML, for the YAML tab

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
      if (entry[key] != null && entry[key] !== false && entry[key] !== "") raw[key] = entry[key];
    });
  }
  ["actions", "on_failure", "on_error"].forEach(function (slot) { if (entry[slot] && entry[slot].length) raw[slot] = entry[slot].map(rawAction); });
  if (entry.then && entry.then.length) raw.then = entry.then.slice();
  raw.enabled = entry.enabled !== false;
  return raw;
}

function scalar(value) {
  if (typeof value !== "string") return String(value);
  if (value === "" || /^[\s\-?:,\[\]{}#&*!|>'"%@`]|: |\s#|\s$|:$/.test(value) || /^(true|false|yes|no|on|off|null|~|[\d.:]+)$/i.test(value)) return JSON.stringify(value);
  return value;
}
function dump(value, pad) {
  if (Array.isArray(value)) return value.map(function (item) {
    if (item && typeof item === "object") return pad + "- " + dump(item, pad + "  ").slice(pad.length + 2);
    return pad + "- " + scalar(item) + "\n";
  }).join("");
  return Object.keys(value).map(function (key) {
    var at = value[key];
    if (at && typeof at === "object") return pad + key + ":\n" + dump(at, pad + "  ");
    if (typeof at === "string" && at.indexOf("\n") >= 0) return pad + key + ": |\n" + at.replace(/\n$/, "").split("\n").map(function (line) { return pad + "  " + line + "\n"; }).join("");
    return pad + key + ": " + scalar(at) + "\n";
  }).join("");
}

module.exports = function (mock) {
  return function (req, res, p, url) {
    if (p === "/design/m40/") {
      var html = fs.readFileSync(path.join(mock.web, "index.html"), "utf8")
        .replace("<link rel=\"stylesheet\" href=\"/style.css\">", "<link rel=\"stylesheet\" href=\"/style.css\">\n<link rel=\"stylesheet\" href=\"/design/m40/m40.css\">\n<link rel=\"stylesheet\" href=\"/design/m40/overview.css\">")
        .replace("<script src=\"/js/main.js\"></script>", "<script src=\"/design/m40/words.js\"></script>\n<script src=\"/design/m40/m40.js\"></script>\n<script src=\"/design/m40/overview.js\"></script>\n<script src=\"/js/main.js\"></script>");
      res.writeHead(200, Object.assign({ "Content-Type": "text/html; charset=utf-8", "Cache-Control": "no-store" }, mock.signedIn(req) ? {} : mock.newSession().headers));
      return res.end(html);
    }
    if (/^\/design\/m40\/(m40\.css|m40\.js|words\.js|overview\.css|overview\.js)$/.test(p)) {
      res.writeHead(200, { "Content-Type": /css$/.test(p) ? "text/css" : "text/javascript; charset=utf-8", "Cache-Control": "no-cache" });
      return res.end(fs.readFileSync(path.join(__dirname, path.basename(p))));
    }
    if (p === "/design/m40/yaml") {
      var kind = url.searchParams.get("kind"), name = url.searchParams.get("name");
      var entry = mock.store[kind] && mock.store[kind][name];
      if (!entry) return mock.send(res, 404, { message: "not found" });
      var one = {};
      one[name] = rawOf(kind, entry);
      var all = {};
      all[kind] = one;
      return mock.send(res, 200, { yaml: dump(all, "") });
    }
    return mock.send(res, 404, "not found");
  };
};
