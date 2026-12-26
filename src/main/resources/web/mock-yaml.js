"use strict";
// M40d: a definition of the local mock (mock-server.js) as YAML, for the YAML tab, in the shape of
// DefinitionRoutes.handleSource, and what is typed there, in the shape of handleSourceEdit. Typed text is read with
// tools/check/example-yaml.cjs, which knows less of YAML than the plugin does, and only the commonest slips are told apart.
// Development only: the build leaves this file out of the JAR.

var LISTS = ["aliases"];
var TRIGGER_KEYS = ["from", "to", "every", "start", "scope", "at", "days", "timezone", "commands", "cancel", "arguments", "pack_status", "external",
  "cooldown", "once", "max_times", "conditions", "proxy_conditions"];

function filled(value) { return !(value === undefined || value === null || value === "" || value === false || (Array.isArray(value) && !value.length)); }
function rawAction(action) { return action.type === "delay" ? { delay: action.fields.delay } : fieldsOf({ type: action.type }, action.fields); }
function fieldsOf(raw, fields) {
  Object.keys(fields || {}).forEach(function (key) {
    if (filled(fields[key])) raw[key] = LISTS.indexOf(key) >= 0 ? String(fields[key]).split(/\s*,\s*/).filter(Boolean)
      : key === "server" && /,/.test(fields[key]) ? String(fields[key]).split(/\s*,\s*/).filter(Boolean) : fields[key];
  });
  return raw;
}

function rawOf(kind, entry) {
  var raw = {};
  if (kind === "commands") fieldsOf(raw, Object.assign({ type: entry.type }, entry.form));
  else {
    raw.on = entry.on.length === 1 ? entry.on[0] : entry.on.slice();
    TRIGGER_KEYS.forEach(function (key) { if (filled(entry[key])) raw[key] = entry[key]; });
  }
  if (entry.actions) raw.actions = entry.actions.map(rawAction);
  Object.keys(entry.handlers || {}).forEach(function (slot) { if (entry.handlers[slot].length) raw[slot] = entry.handlers[slot].map(rawAction); });
  if (filled(entry.then)) raw.then = entry.then;
  if (entry.type === "console_command") {
    raw["to-run"] = {};
    (entry.steps || []).forEach(function (step) { raw["to-run"][step.key] = fieldsOf({}, step.fields); });
  }
  if (filled(entry.children)) {
    raw.subcommands = {};
    entry.children.forEach(function (child) { raw.subcommands[child.name] = fieldsOf({ type: child.type }, child.fields); });
  }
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
    return pad + "- " + (item && typeof item === "object" ? dump(item, pad + "  ").slice(pad.length + 2) : scalar(item) + "\n");
  }).join("");
  return Object.keys(value).map(function (key) {
    var at = value[key];
    if (at && typeof at === "object") return pad + key + ":" + (Object.keys(at).length ? "\n" + dump(at, pad + "  ") : Array.isArray(at) ? " []\n" : " {}\n");
    if (typeof at === "string" && at.indexOf("\n") >= 0) return pad + key + ": |\n" + at.replace(/\n$/, "").split("\n").map(function (line) { return pad + "  " + line + "\n"; }).join("");
    return pad + key + ": " + scalar(at) + "\n";
  }).join("");
}

exports.show = function (kind, name, entry, fromDraft, editor) {
  var one = {}, all = {}, now = "";
  one[name] = rawOf(kind, entry);
  all[kind] = one;
  now = dump(all, "");
  // typed text stays as it was typed until something else changes the definition
  var typed = entry.typed && entry.typed.means === now ? entry.typed.text : null;
  var yaml = typed === null ? now : typed;
  return { file: entry.file, yaml: yaml, comments: true, fromDraft: fromDraft, editable: editor, stamp: require("crypto").createHash("sha256").update(yaml).digest("hex").slice(0, 16) };
};

// {value} or {line, key, params} of the refusal
exports.read = function (kind, name, text) {
  var lines = String(text).replace(/\r\n?/g, "\n").split("\n"), block = -1;
  function no(line, key, params) { return { line: line, key: "diag.yamlEdit." + key, params: params || {} }; }
  for (var i = 0; i < lines.length; i++) {
    var indent = /^ */.exec(lines[i])[0].length;
    if (block >= 0 && (indent > block || !lines[i].trim())) continue;
    block = -1;
    if (/^ *\t/.test(lines[i])) return no(i + 1, "tab");
    if (/^\s*(#|$)/.test(lines[i])) continue;
    if (/: +[^\s"'#\[{][^#]*: /.test(lines[i])) return no(i + 1, "colon");
    if (/: +[@%`]/.test(lines[i])) return no(i + 1, "sign");
    if (/[|>][+-]?\s*$/.test(lines[i])) block = indent;
  }
  var first = lines.findIndex(function (line) { return !/^\s*(#|$)/.test(line); });
  if (first < 0 || lines[first].trim() !== kind + ":") return no(first < 0 ? 1 : first + 1, "firstLine", { wrapper: kind, name: name });
  var read;
  try { read = require("path").join(__dirname, "..", "..", "..", "..", "tools", "check", "example-yaml.cjs"); read = require(read).parseExampleYaml(lines.join("\n")); }
  catch (error) {
    var at = /(\d+)/.exec(error.message);
    return /quote/.test(error.message) ? no(at ? Number(at[1]) : 0, "quote") : /indentation|key: value/.test(error.message) ? no(at ? Number(at[1]) : 0, "indent") : no(at ? Number(at[1]) : 0, "unreadable", { detail: error.message });
  }
  var names = Object.keys(read[kind] || {}), other = names.filter(function (key) { return key !== name; })[0];
  var where = other === undefined ? first + 2 : lines.findIndex(function (line) { return line.trim().indexOf(other + ":") === 0; }) + 1;
  if (names.indexOf(name) < 0) return no(where, "sameName", { name: name });
  if (names.length > 1 || Object.keys(read).length > 1) return no(where, "onlyThis", { name: name, wrapper: kind });
  if (!read[kind][name] || typeof read[kind][name] !== "object") return no(first + 2, "noFields", { name: name });
  return { value: read[kind][name] };
};
