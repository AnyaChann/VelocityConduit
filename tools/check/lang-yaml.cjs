"use strict";

// Development-only reader for the plugin's language files (src/main/resources/lang/<code>.yml and the server's
// lang/<code>.yml overrides), used by the dev mock server and the Node check harnesses. It understands the subset the
// language files use: comments, nested mappings by indentation, and scalar values (double-quoted, single-quoted or
// plain). The plugin itself reads these files with its real YAML parser (LanguageCatalog); this mirror only has to
// agree with it on that subset. Returns a flat { "dotted.key": "text" } map.

function scalar(raw) {
  var text = raw.trim();
  if (text.charAt(0) === '"') return JSON.parse(text);
  if (text.charAt(0) === "'") return text.slice(1, text.lastIndexOf("'")).replace(/''/g, "'");
  var hash = text.search(/\s#/);
  return (hash >= 0 ? text.slice(0, hash) : text).trim();
}

function parseLanguageYaml(source) {
  var out = {};
  var stack = [];
  String(source).replace(/\r\n?/g, "\n").split("\n").forEach(function (line, index) {
    if (!line.trim() || /^\s*#/.test(line)) return;
    var match = /^( *)([A-Za-z0-9_-]+):(?:\s+(.*))?$/.exec(line);
    if (!match) throw new Error("line " + (index + 1) + ": not a 'key: value' line");
    var indent = match[1].length;
    while (stack.length && stack[stack.length - 1].indent >= indent) stack.pop();
    var key = stack.map(function (s) { return s.key; }).concat(match[2]).join(".");
    if (match[3] === undefined || match[3].trim() === "") stack.push({ indent: indent, key: match[2] });
    else out[key] = scalar(match[3]);
  });
  return out;
}

function placeholders(text) {
  var found = [];
  String(text).replace(/\{([A-Za-z0-9_]+)\}/g, function (whole, name) { if (found.indexOf(name) < 0) found.push(name); return whole; });
  return found.sort().join(",");
}

// The same merge rules as LanguageCatalog.load: a file overrides only the keys it has, keys English does not know are
// dropped, and a message whose {placeholders} differ from English is dropped so English shows instead.
function loadLanguages(bundledDir, serverDir) {
  var fs = require("fs");
  var path = require("path");
  var languages = {};
  var codePattern = /^[a-z]{2,3}(?:-[a-z0-9]{2,8})?$/;
  function codesIn(dir) {
    try { return fs.readdirSync(dir).filter(function (f) { return /\.yml$/.test(f) && codePattern.test(f.slice(0, -4)); }).map(function (f) { return f.slice(0, -4); }); }
    catch (e) { return []; }
  }
  codesIn(bundledDir).forEach(function (code) { languages[code] = parseLanguageYaml(fs.readFileSync(path.join(bundledDir, code + ".yml"), "utf8")); });
  // The registries' English text (registry.* keys) is generated from the Java registrations by RegistryText; this
  // fixture mirrors it for the Node tools, and M13I18nWikiCheck fails when it is out of date.
  if (languages.en) {
    try {
      var registry = JSON.parse(fs.readFileSync(path.join(__dirname, "fixtures", "registry-en.json"), "utf8"));
      Object.keys(registry).forEach(function (key) { if (!(key in languages.en)) languages.en[key] = registry[key]; });
    } catch (e) { /* without the fixture, registry text simply stays English */ }
  }
  var english = languages.en || {};
  if (serverDir) {
    codesIn(serverDir).forEach(function (code) {
      var extra;
      try { extra = parseLanguageYaml(fs.readFileSync(path.join(serverDir, code + ".yml"), "utf8")); } catch (e) { return; }
      var target = languages[code] || (languages[code] = {});
      Object.keys(extra).forEach(function (key) {
        if (!Object.prototype.hasOwnProperty.call(english, key) && key.indexOf("meta.") !== 0) return;
        if (Object.prototype.hasOwnProperty.call(english, key) && placeholders(english[key]) !== placeholders(extra[key])) return;
        target[key] = extra[key];
      });
    });
  }
  var codes = Object.keys(languages).sort(function (a, b) { return a === "en" ? -1 : b === "en" ? 1 : a < b ? -1 : 1; });
  return {
    index: { default: "en", languages: codes.map(function (code) { return { code: code, name: languages[code]["meta.name"] || code }; }) },
    messages: languages
  };
}

module.exports = { parseLanguageYaml: parseLanguageYaml, loadLanguages: loadLanguages };
