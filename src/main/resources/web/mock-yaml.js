"use strict";
// M40d: a definition of the local mock (mock-server.js) as YAML, for the YAML tab, in the shape of
// DefinitionRoutes.handleSource. Development only: the build leaves this file out of the JAR.

var LISTS = ["aliases"];
var TRIGGER_KEYS = ["from", "to", "every", "start", "scope", "at", "days", "timezone", "commands", "cancel", "arguments", "pack_status", "external",
  "cooldown", "once", "max_times", "conditions", "proxy_conditions"];

function filled(value) { return !(value === undefined || value === null || value === "" || value === false || (Array.isArray(value) && !value.length)); }
function rawAction(action) { return action.type === "delay" ? { delay: action.fields.delay } : fieldsOf({ type: action.type }, action.fields); }
function fieldsOf(raw, fields) {
  Object.keys(fields || {}).forEach(function (key) {
    if (filled(fields[key])) raw[key] = LISTS.indexOf(key) >= 0 ? String(fields[key]).split(/\s*,\s*/).filter(Boolean) : fields[key];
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

module.exports = function (kind, name, entry, fromDraft) {
  var one = {}, all = {};
  one[name] = rawOf(kind, entry);
  all[kind] = one;
  return { file: entry.file, yaml: dump(all, ""), comments: true, fromDraft: fromDraft };
};
