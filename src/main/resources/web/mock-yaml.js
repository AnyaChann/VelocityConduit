"use strict";
// M40d: a definition of the local mock (mock-server.js) as YAML, in the shape of
// DefinitionRoutes.handleSource, and what is typed there, in the shape of handleSourceEdit. Typed text is read with
// tools/check/example-yaml.cjs, which knows less of YAML than the plugin does, and only the commonest slips are told apart.
// Development only: the build leaves this file out of the JAR.

var branches = require("./mock-branches.js");
var LISTS = ["aliases"];
var TRIGGER_KEYS = ["from", "to", "every", "start", "scope", "at", "days", "dates", "timezone", "words", "channel", "cookie", "commands", "cancel", "arguments", "pack_status", "external",
  "cooldown", "once", "max_times", "while-running", "conditions", "proxy_conditions"];

function filled(value) { return !(value === undefined || value === null || value === "" || value === false || (Array.isArray(value) && !value.length)); }
function rawAction(action) { return Object.assign(action.type === "delay" ? { delay: action.fields.delay } : fieldsOf({ type: action.type }, action.fields), branches.raw(action, rawAction)); }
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
  if (kind === "commands") below(raw, entry);
  raw.enabled = entry.enabled !== false;
  return raw;
}
function below(raw, node) {
  if (filled(node.conditions)) raw.conditions = node.conditions;
  if (filled(node.usages)) raw.usages = node.usages.map(function (one) { return part(one, true); });
  if (filled(node.children)) {
    raw.subcommands = {};
    node.children.forEach(function (child) { raw.subcommands[child.name] = part(child); });
  }
}
function part(node, usage) {
  var raw = fieldsOf(usage && node.type === "sequence" ? {} : { type: node.type }, node.form || node.fields);
  if (usage) raw = Object.assign({ arguments: "" }, raw);
  if (node.enabled === false) raw.enabled = false;
  if (node.actions && (node.actions.length || node.type === "sequence" && !filled(node.usages) && !filled(node.children))) raw.actions = node.actions.map(rawAction);
  Object.keys(node.handlers || {}).forEach(function (slot) { if (node.handlers[slot].length) raw[slot] = node.handlers[slot].map(rawAction); });
  below(raw, node);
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

exports.rawAction = rawAction;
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

// M43d: DefinitionRoutes.handleFullForm. The words are those of FullForm.java; what the proxy knows is made up.
var OWN = { message_self: ["message"], message_other_player: ["message", "sent"], broadcast: ["message", "view_permission"], console_command: ["to-run"],
  server: ["server", "pick", "message"], alias: ["runs"], toggle: ["variable", "message_on", "message_off", "starts_on"] };
exports.turns = function (type) { return !!OWN[type]; };
exports.turn = function (name, entry, part) {
  var shown = exports.show("commands", name, entry, false, true), lines = shown.yaml.split("\n"), at = 1, column = 2, node = entry, notes = [];
  function step(key) { var pad = " ".repeat(column); while (at < lines.length && lines[at] !== pad + key + ":") at++; at++; column += 2; }
  step(name);
  part.split("/").filter(Boolean).forEach(function (child) { step("subcommands"); step(child); node = (node.children || []).filter(function (one) { return one.name === child; })[0] || {}; });
  var own = OWN[node.type], f = node.form || node.fields || {}, said = { type: "message", message: f.message }, fields = {};
  if (!own) return null;
  function note(key, params) { notes.push({ key: "diag.fullForm." + key, params: params || {} }); }
  function set(on) { return [{ type: "set_var", name: f.variable, value: on ? "on" : "off" }, { type: "message", message: on ? f.message_on : f.message_off }]; }
  if (node.type === "message_self") fields.actions = [said];
  else if (node.type === "broadcast") fields.actions = [fieldsOf({ type: "broadcast" }, { message: f.message, view_permission: f.view_permission })];
  else if (node.type === "alias") { fields.actions = [{ type: "player_command", command: "/" + String(f.runs).replace(/^\//, ""), "runs-on": "backend" }]; note("runsOnServer", { command: "/" + String(f.runs).replace(/^\//, "").split(" ")[0] }); }
  else if (node.type === "console_command") {
    fields.actions = (node.steps || []).map(function (one) { return fieldsOf({ type: one.fields["executes-on"] === "console" ? "console_command" : "player_command" }, { command: one.fields.command, "runs-on": one.fields["runs-on"] === "backend" ? "backend" : "" }); });
    if (fields.actions.length > 1) note("oneAfterAnother");
  } else if (node.type === "toggle") {
    var on = String(f.starts_on) === "true";
    fields.actions = [{ type: "choose", branches: [{ "if": [{ "var": f.variable + (on ? " = off" : " = on") }], actions: set(on) }], "else": set(!on) }];
  } else {
    if (node.type === "server") {
      fields.actions = [fieldsOf({ type: "connect" }, { server: f.server, pick: f.pick })];
      if (f.message) fields.actions.push(Object.assign(said, { "if": [{ server: fields.actions[0].server }] }));
      note("alreadyThere");
    } else {
      fields.actions = [Object.assign(said, { to: "%otherPlayer%" })];
      if (f.sent) { fields.actions.push({ type: "message", message: f.sent }); note("sentAnyway"); }
      note("noReply");
    }
    fields.on_failure = [{ type: "message", message: "<red>%failure_reason%" }];
  }
  var out = [], pad = " ".repeat(column), put = false, here = false, begin = at;
  lines.forEach(function (line, i) {
    if (i < begin || put && here === "over") { out.push(" " + line); return; }
    var key = new RegExp("^" + pad + "([\\w-]+):").exec(line);
    if (key) here = key[1] === "type" ? "type" : own.indexOf(key[1]) >= 0 ? "own" : "";
    else if (line.slice(0, column).trim()) here = "over";
    out.push((here === "type" || here === "own" ? "-" : " ") + line);
    var next = lines[i + 1] || "", ends = here === "own" && !new RegExp("^" + pad + " ").test(next);
    if (ends && !put) { put = true; dump(fields, pad).replace(/\n$/, "").split("\n").forEach(function (fresh) { out.push("+" + fresh); }); }
  });
  return { yaml: out.filter(function (line) { return line.charAt(0) !== "-"; }).map(function (line) { return line.slice(1); }).join("\n"), stamp: shown.stamp, lines: out,
    notes: notes.map(function (one) { return one.key; }), noteTexts: notes };
};
