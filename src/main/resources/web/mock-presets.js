"use strict";
// M38b: the /api/presets routes of the local mock (mock-server.js), in the shapes of web/PresetRoutes.java. The bundled
// presets are the plugin's own files (../presets/*.yml) in the words of its language files; the rules that fill, check and
// make a preset follow PresetFile, PresetService and PresetMaker. Your own presets live in memory until the mock stops.
// Development only: the build leaves this file out of the JAR.
//
//   /__mock/presets/own      adds a working preset of your own
//   /__mock/presets/broken   adds one whose file cannot be read
//   /__mock/presets/reset    forgets every own preset and held upload
//   /__mock/mode/noprivilege the person may not confirm console actions
//   LibertyBans and Maintenance are not on this proxy; LuckPerms and Geyser are.

var crypto = require("crypto");
var fs = require("fs");
var path = require("path");

var TOOLS = path.join(__dirname, "..", "..", "..", "..", "tools", "check");
var parseYaml = require(path.join(TOOLS, "example-yaml.cjs")).parseExampleYaml;
var langYaml = require(path.join(TOOLS, "lang-yaml.cjs"));
var PRESETS = path.join(__dirname, "..", "presets");
var KINDS = ["commands", "triggers"];
var MAX = { inputs: 12, definitions: 50, bytes: 256 * 1024, name: 60, description: 200, label: 80, answer: 1000, options: 50, own: 100, definitionName: 64 };
var EDIT = "velocityconduit.editor.edit", PRIVILEGED = "velocityconduit.editor.privileged";
var INTEGRATIONS = {
  luckperms: { label: "LuckPerms", present: true }, bedrock: { label: "Bedrock (Floodgate or Geyser)", present: true }, proxy: { label: "Velocity", present: true },
  maintenance: { label: "Maintenance", present: false }, libertybans: { label: "LibertyBans", present: false }, nuvotifier: { label: "NuVotifier", present: false }, veloauth: { label: "VeloAuth", present: false }
};
var NAME = /^[A-Za-z0-9_-]+$/, INPUT_ID = /^[a-z][a-z0-9_]{0,31}$/, MARK = /\$\{([a-z][a-z0-9_]{0,31})\}/g, WHOLE_MARK = /^\$\{([a-z][a-z0-9_]{0,31})\}$/;
var TYPES = ["text", "number", "duration", "time", "server", "servers", "permission", "choice"];

function isMap(value) { return !!value && typeof value === "object" && !Array.isArray(value); }
function has(object, key) { return Object.prototype.hasOwnProperty.call(object, key); }
function asList(value) { return Array.isArray(value) ? value : value === null || value === undefined ? [] : [value]; }
function normalise(value) { return value === null || value === undefined ? "" : String(value).trim().toLowerCase().replace(/[- ]/g, "_"); }
function hasMark(text) { return text.search(MARK) >= 0; }
function Refusal(key, params, status) { this.key = key; this.params = params || {}; this.status = status || 400; }
function refuse(key, params, status) { return new Refusal(key, params, status); }

module.exports = function (mock) {
  var own = {};      // id -> the YAML text of an own preset
  var uploads = {};  // session id -> the preset someone uploaded and has not decided about

  // ---- words ----------------------------------------------------------------------------------------------------------
  var words = null, wordsAt = "";
  function messages(language) {
    var stamp = ["en.yml", "vi.yml"].map(function (file) { return fs.statSync(path.join(mock.langSource, file)).mtimeMs; }).join();
    if (stamp !== wordsAt) { words = langYaml.loadLanguages(mock.langSource, mock.langServer).messages; wordsAt = stamp; }
    return words[language] || words.en;
  }
  function word(language, key, otherwise) {
    var chosen = messages(language), english = messages("en");
    return has(chosen, key) ? chosen[key] : has(english, key) ? english[key] : otherwise;
  }
  // WebViews.textRow and failure: the English sentence, and what the page needs to translate it
  function row(text) {
    if (!text) return null;
    return { message: word("en", text.key, text.key).replace(/\{(\w+)(?::([^|}]*)\|([^}]*))?\}/g, function (all, name, one, many) {
      return !has(text.params, name) ? all : many === undefined ? String(text.params[name]) : Number(text.params[name]) === 1 ? one : many; }),
      text: { key: text.key, params: Object.keys(text.params).reduce(function (out, name) { out[name] = String(text.params[name]); return out; }, {}) } };
  }
  function refused(res, error) {
    if (!(error instanceof Refusal)) throw error;
    return mock.send(res, error.status, row(error));
  }

  // ---- reading a preset (PresetFile) ------------------------------------------------------------------------------------
  function headerLine(raw, field, limit) {
    if (raw === null || raw === undefined) return "";
    if (typeof raw === "object") throw refuse("diag.preset.headerNotText", { field: field });
    var value = String(raw).trim();
    if (value.length > limit) throw refuse("diag.preset.headerTooLong", { field: field, limit: limit });
    if (/[\x00-\x1f\x7f]/.test(value)) throw refuse("diag.preset.headerNotText", { field: field });
    if (hasMark(value)) throw refuse("diag.preset.markInHeader", { field: field });
    return value;
  }
  function readInput(id, raw) {
    if (!INPUT_ID.test(id) || id === "name" || id === "enabled") throw refuse("diag.preset.badInputId", { id: id });
    if (!isMap(raw)) throw refuse("diag.preset.badInput", { id: id });
    var type = String(raw.type === undefined ? "text" : raw.type).trim().toLowerCase();
    if (TYPES.indexOf(type) < 0) throw refuse("diag.preset.badInputType", { id: id, type: String(raw.type) });
    var input = { id: id, type: type, label: headerLine(raw.label, id + ".label", MAX.label) || id, help: headerLine(raw.help, id + ".help", MAX.description),
      fallback: headerLine(raw.default, id + ".default", MAX.answer), options: [] };
    if (type === "choice") {
      if (isMap(raw.options)) Object.keys(raw.options).forEach(function (value) { input.options.push({ value: value, label: headerLine(raw.options[value], id + ".options", MAX.label) }); });
      else asList(raw.options).forEach(function (value) { value = headerLine(value, id + ".options", MAX.label); input.options.push({ value: value, label: value }); });
      if (!input.options.length || input.options.length > MAX.options) throw refuse("diag.preset.badOptions", { id: id, limit: MAX.options });
    }
    if (input.fallback && problem(input, input.fallback)) throw refuse("diag.preset.badDefault", { id: id });
    return input;
  }
  function checkMarks(value, key, known) {
    if (Array.isArray(value)) value.forEach(function (item) { checkMarks(item, key, known); });
    else if (isMap(value)) Object.keys(value).forEach(function (name) {
      if (hasMark(name)) throw refuse("diag.preset.markInKey", { key: name });
      checkMarks(value[name], name, known);
    });
    else if (typeof value === "string") value.replace(MARK, function (mark, id) {
      if (key === "type") throw refuse("diag.preset.markInType");
      if (known.indexOf(id) < 0) throw refuse("diag.preset.unknownMark", { mark: mark });
    });
  }
  function read(text, label) {
    if (Buffer.byteLength(text) > MAX.bytes) throw refuse("diag.preset.tooLarge", { limit: MAX.bytes / 1024 });
    if (!text.trim()) throw refuse("diag.import.empty");
    var root;
    try { root = parseYaml(text.replace(/^\ufeff/, "")); } catch (error) { throw refuse("diag.import.fileNotYaml", { file: label }); }
    if (!isMap(root) || !isMap(root.preset)) throw refuse("diag.preset.noHeader");
    var header = root.preset;
    if (typeof header.format !== "number" || header.format < 1) throw refuse("diag.preset.badFormat");
    if (header.format >= 2) throw refuse("diag.preset.newerFormat");
    Object.keys(root).forEach(function (key) { if (key !== "preset" && KINDS.indexOf(key) < 0) throw refuse("diag.preset.unknownKey", { key: key }); });
    var file = { name: headerLine(header.name, "name", MAX.name) };
    if (!file.name) throw refuse("diag.preset.noName");
    file.description = headerLine(header.description, "description", MAX.description);
    file.needs = asList(header.needs).map(function (need) {
      var id = String(need).trim().toLowerCase();
      if (!/^[a-z0-9_-]{1,40}$/.test(id)) throw refuse("diag.preset.badNeed", { need: id });
      return id;
    });
    if (header.inputs != null && !isMap(header.inputs)) throw refuse("diag.preset.badInputs");
    var ids = Object.keys(header.inputs || {});
    if (ids.length > MAX.inputs) throw refuse("diag.preset.tooManyInputs", { limit: MAX.inputs });
    file.inputs = ids.map(function (id) { return readInput(id, header.inputs[id]); });
    // the mark of a question that asks for a server is the only one that means something in the header
    var follows = file.inputs.some(function (input) { return input.type === "server" && header.base === "${" + input.id + "}"; });
    file.base = follows ? header.base : headerLine(header.base, "base", MAX.definitionName);
    if (file.base && !follows && !NAME.test(file.base)) throw refuse("diag.import.badName", { name: file.base });
    file.parts = [];
    KINDS.forEach(function (kind) {
      if (root[kind] == null) return;
      if (!isMap(root[kind])) throw refuse("diag.preset.notDefinitions", { kind: kind });
      var seen = {};
      Object.keys(root[kind]).forEach(function (name) {
        if (!NAME.test(name)) throw refuse("diag.import.badName", { name: name });
        if (seen[name.toLowerCase()]) throw refuse("diag.import.duplicateInUpload", { name: name });
        seen[name.toLowerCase()] = true;
        if (!isMap(root[kind][name])) throw refuse("diag.preset.notADefinition", { name: name });
        file.parts.push({ kind: kind, part: name, body: root[kind][name] });
      });
    });
    if (!file.parts.length) throw refuse("diag.import.noDefinitions");
    if (file.parts.length > MAX.definitions) throw refuse("diag.import.tooManyDefinitions", { limit: MAX.definitions });
    var known = ["name"].concat(ids);
    file.parts.forEach(function (part) { checkMarks(part.body, "", known); });
    return file;
  }
  function isPreset(raw) {
    if (!raw || raw.indexOf("preset") < 0 || raw.slice(0, 2) === "PK") return false;
    try { var root = parseYaml(raw.replace(/^\ufeff/, "")); return isMap(root) && isMap(root.preset) && has(root.preset, "format"); } catch (notYaml) { return false; }
  }

  // ---- answers ----------------------------------------------------------------------------------------------------------
  function duration(value) {
    var match = /^(\d+(?:\.\d+)?)\s*(ms|s|m|h|d)$/i.exec(value);
    return !!match && Number(match[1]) * { ms: 1, s: 1e3, m: 6e4, h: 36e5, d: 864e5 }[match[2].toLowerCase()] <= 1e12;
  }
  function problem(input, answer) {
    var value = String(answer == null ? "" : answer).trim(), key = "diag.preset.answer.";
    if (!value) return { key: key + "required", params: {} };
    if (value.length > MAX.answer || /[\x00-\x1f\x7f]/.test(value)) return { key: key + "tooLong", params: { limit: MAX.answer } };
    var ok = input.type === "text" || input.type === "number" && /^[1-9]\d{0,8}$/.test(value) || input.type === "duration" && duration(value)
      || input.type === "time" && /^([01]?\d|2[0-3]):[0-5]\d$/.test(value) || (input.type === "server" || input.type === "permission") && /^[^\s$]{1,200}$/.test(value)
      || input.type === "servers" && serversOf(value).length > 0 && serversOf(value).length <= 50 && serversOf(value).every(function (name) { return /^[^\s$]{1,200}$/.test(name); })
      || input.type === "choice" && input.options.some(function (option) { return option.value === value; });
    return ok ? null : { key: key + input.type, params: input.type === "servers" ? { max: 50 } : {} };
  }
  function serversOf(answer) { return answer.split(",").map(function (name) { return name.trim(); }).filter(function (name, at, all) { return name && all.indexOf(name) === at; }); }
  // several servers in one place are one question
  function togetherOf(key, list) {
    if (questionType(key) !== "server" || list.length < 2 || !list.every(function (item) { return typeof item === "string"; })) return null;
    var text = list.join(", ");
    return serversOf(text).length === list.length && !problem({ type: "servers", options: [] }, text) ? text : null;
  }
  function answersOf(file, given) {
    var out = {};
    file.inputs.forEach(function (input) { out[input.id] = has(given, input.id) ? given[input.id].trim() : input.fallback; });
    return out;
  }
  function nameOf(file, part, name) { return file.parts.length === 1 ? name : name + "-" + part.part; }

  // FlowMap.renameTargets: every trigger a definition names, passed through rename
  function renameTargets(value, definition, rename) {
    if (Array.isArray(value)) return value.map(function (item) { return renameTargets(item, false, rename); });
    if (!isMap(value)) return value;
    var type = normalise(value.type), out = {};
    function renamed(item) { return Array.isArray(item) ? item.map(renamed) : typeof item === "string" ? rename(item) : item; }
    Object.keys(value).forEach(function (key) {
      var target = definition && key === "then" || type === "run_trigger" && key === "trigger" || type === "run_random" && key === "triggers";
      out[key] = target ? renamed(value[key]) : renameTargets(value[key], false, rename);
    });
    return out;
  }
  function targets(body) {
    var found = [];
    renameTargets(body, true, function (name) { if (name.trim()) found.push(name.trim()); return name; });
    return found;
  }
  function renamer(names) { return function (target) { var key = target.trim().toLowerCase(); return has(names, key) ? names[key] : target; }; }

  function put(value, file, answers, name) {
    if (Array.isArray(value)) return value.map(function (item) { return put(item, file, answers, name); });
    if (isMap(value)) {
      var out = {};
      Object.keys(value).forEach(function (key) { out[key] = put(value[key], file, answers, name); });
      return out;
    }
    if (typeof value !== "string") return value;
    var whole = WHOLE_MARK.exec(value), input = whole && file.inputs.filter(function (one) { return one.id === whole[1]; })[0];
    if (input && input.type === "number" && /^\d{1,9}$/.test(answers[input.id])) return Number(answers[input.id]);
    if (input && input.type === "servers" && serversOf(answers[input.id]).length) return serversOf(answers[input.id]).length > 1 ? serversOf(answers[input.id]) : serversOf(answers[input.id])[0];
    return value.replace(MARK, function (mark, id) { return id === "name" ? name : has(answers, id) ? answers[id] : mark; });
  }
  function withoutParent(body, parent) {
    if (!isMap(body.subcommands)) return;
    Object.keys(body.subcommands).forEach(function (key) {
      var child = body.subcommands[key];
      if (!isMap(child)) return;
      if (typeof child.command === "string" && child.command.toLowerCase().indexOf(parent.toLowerCase() + " ") === 0) {
        var rest = child.command.slice(parent.length).trim();
        if (rest && "[<".indexOf(rest.charAt(0)) < 0) child.command = "/" + rest;
      }
      withoutParent(child, parent);
    });
  }
  function fill(file, answers, name) {
    var names = {};
    file.parts.forEach(function (part) { if (part.kind === "triggers") names[part.part.toLowerCase()] = nameOf(file, part, name); });
    return file.parts.map(function (part) {
      var target = nameOf(file, part, name);
      var body = put(renameTargets(part.body, true, renamer(names)), file, answers, name);
      if (part.kind === "commands" && typeof part.body.command === "string") {
        var typed = part.body.command.trim(), first = /^\/?[^\s\[<]*/.exec(typed)[0];
        body.command = (first.charAt(0) === "/" ? "/" : "") + target + put(typed.slice(first.length), file, answers, name);
        withoutParent(body, "/" + (first === "" || first === "/" ? part.part : first.replace(/^\//, "")));
      }
      return { kind: part.kind, name: target, part: part.part, body: body };
    });
  }

  // ---- writing YAML: block style, as the plugin's own writer does it ------------------------------------------------------
  function scalar(value) {
    if (value === null || value === undefined) return "null";
    if (typeof value !== "string") return String(value);
    if (/[\x00-\x08\x0a-\x1f\x7f]/.test(value)) return JSON.stringify(value);
    if (value === "" || /^[\s,\[\]{}#&*!|>'"%@`]|^[-?:](\s|$)|^(---|\.\.\.)|:(\s|$)|\s#|\s$/.test(value) || /^(true|false|null|~)$/i.test(value) || /^\$\{[^}]*\}$/.test(value)
      || /^[-+]?(\d+|0x[0-9a-f]+|0o[0-7]+|\.\d+|\d+(\.\d*)?)(e[-+]?\d+)?$/i.test(value) || value === "=" || value === "<<") return "'" + value.replace(/'/g, "''") + "'";
    return value;
  }
  function dump(value, indent) {
    var pad = new Array(indent + 1).join(" ");
    function under(item) { // what follows "key:" or "-"
      if (Array.isArray(item)) return item.length ? null : " []\n";
      if (isMap(item)) return Object.keys(item).length ? null : " {}\n";
      return " " + scalar(item) + "\n";
    }
    if (Array.isArray(value)) return value.map(function (item) { return pad + "-" + (under(item) || " " + dump(item, indent + 2).slice(indent + 2)); }).join("");
    return Object.keys(value).map(function (key) {
      return pad + scalar(key) + ":" + (under(value[key]) || "\n" + dump(value[key], Array.isArray(value[key]) ? indent : indent + 2));
    }).join("");
  }
  function yamlOf(kind, filled, enabled) {
    var group = {};
    filled.forEach(function (definition) {
      if (definition.kind === kind) group[definition.name] = Object.assign(enabled ? {} : { enabled: false }, definition.body, enabled ? null : { enabled: false });
    });
    if (!Object.keys(group).length) return "";
    var root = {}; root[kind] = group;
    return dump(root, 0);
  }
  function toYaml(file) {
    var header = { format: 1, name: file.name };
    if (file.description) header.description = file.description;
    if (file.base) header.base = file.base;
    if (file.needs.length) header.needs = file.needs;
    if (file.inputs.length) header.inputs = {};
    file.inputs.forEach(function (input) {
      var item = header.inputs[input.id] = { type: input.type, label: input.label };
      if (input.help) item.help = input.help;
      if (input.fallback) item.default = input.type === "number" ? Number(input.fallback) : input.fallback;
      if (input.options.length) { item.options = {}; input.options.forEach(function (option) { item.options[option.value] = option.label; }); }
    });
    var out = dump({ preset: header }, 0);
    KINDS.forEach(function (kind) {
      var group = {}, root = {};
      file.parts.forEach(function (part) { if (part.kind === kind) group[part.part] = part.body; });
      root[kind] = group;
      if (Object.keys(group).length) out += "\n" + dump(root, 0);
    });
    return out;
  }

  // ---- the lists (PresetService) ------------------------------------------------------------------------------------------
  function isPrivileged(value) {
    if (Array.isArray(value)) return value.some(isPrivileged);
    if (!isMap(value)) return false;
    var type = String(value.type == null ? "" : value.type).trim().toLowerCase();
    if (type === "console_command" || type === "kick" || type === "transfer") return true;
    if (type === "resource_pack" && value.required != null && String(value.required).trim().toLowerCase() !== "false") return true;
    if (type === "player_command" && (value["runs-on"] == null || String(value["runs-on"]).trim().toLowerCase() === "backend")) return true;
    return Object.keys(value).some(function (key) { return isPrivileged(value[key]); });
  }
  // the name offered for what these answers make (PresetFile.base)
  function baseOf(id, file, given) {
    var mark = WHOLE_MARK.exec(file.base), base = file.base;
    if (mark) base = String(answersOf(file, given)[mark[1]]).toLowerCase().replace(/[^a-z0-9_-]+/g, "-").replace(/^-+|-+$/g, "").slice(0, MAX.definitionName);
    return base || (file.parts.length === 1 ? file.parts[0].part : id);
  }
  function preset(id, isOwn, group, file) {
    var base = baseOf(id, file, {});
    return { id: id, own: isOwn, group: group, file: file, name: file.name, base: base, broken: null,
      needs: file.needs.map(function (need) { return { id: need, label: (INTEGRATIONS[need] || { label: need }).label, present: (INTEGRATIONS[need] || {}).present === true }; }),
      privileged: isPrivileged(fill(file, answersOf(file, {}), base).map(function (definition) { return definition.body; })) };
  }
  var bundledFiles = null;
  function bundled() {
    if (!bundledFiles) {
      var index = parseYaml(fs.readFileSync(path.join(PRESETS, "index.yml"), "utf8"));
      bundledFiles = [];
      Object.keys(index).forEach(function (group) {
        index[group].forEach(function (id) { bundledFiles.push({ id: id, group: group, file: read(fs.readFileSync(path.join(PRESETS, id + ".yml"), "utf8"), id + ".yml") }); });
      });
    }
    return bundledFiles;
  }
  function spoken(entry, language) {
    var key = "preset." + entry.id + ".", texts = {}, file = entry.file;
    for (var n = 1; ; n++) {
      var english = word("en", key + "t" + n, null);
      if (english === null) break;
      texts[english] = word(language, key + "t" + n, english);
    }
    function speak(value) {
      if (Array.isArray(value)) return value.map(speak);
      if (isMap(value)) { var out = {}; Object.keys(value).forEach(function (name) { out[name] = speak(value[name]); }); return out; }
      return typeof value === "string" && has(texts, value) ? texts[value] : value;
    }
    var made = preset(entry.id, false, entry.group, {
      name: word(language, key + "name", file.name), description: word(language, key + "description", file.description), base: file.base, needs: file.needs,
      inputs: file.inputs.map(function (input) {
        var at = key + input.id + ".";
        return { id: input.id, type: input.type, label: word(language, at + "label", input.label), help: word(language, at + "help", input.help), fallback: word(language, at + "default", input.fallback),
          options: input.options.map(function (option) { return { value: option.value, label: word(language, at + option.value, option.label) }; }) };
      }),
      parts: file.parts.map(function (part) { return { kind: part.kind, part: part.part, body: speak(part.body) }; })
    });
    return made;
  }
  function fold(name) {
    return String(name || "").normalize("NFD").replace(/\p{M}+/gu, "").replace(/đ/g, "d").replace(/Đ/g, "D").toLowerCase().replace(/[^\p{L}\p{N}]+/gu, "-").replace(/^-|-$/g, "");
  }
  function fileId(name) {
    var folded = fold(name), plain = folded.replace(/[^a-z0-9-]+/g, "").replace(/-{2,}/g, "-").replace(/^-|-$/g, "");
    if (plain !== folded || !plain) plain = (plain || "preset") + "-" + crypto.createHash("sha256").update(folded).digest("hex").slice(0, 8);
    return /^(con|prn|aux|nul|com\d|lpt\d)$/.test(plain) ? "preset-" + plain : plain;
  }
  function owned() {
    return Object.keys(own).map(function (id) {
      try { return preset(id, true, "", read(own[id], id + ".yml")); } catch (error) {
        if (!(error instanceof Refusal)) throw error;
        return { id: id, own: true, group: "", file: null, name: id, base: "", needs: [], privileged: false, broken: error };
      }
    }).sort(function (a, b) { var x = fold(a.name), y = fold(b.name); return x < y ? -1 : x > y ? 1 : a.id < b.id ? -1 : 1; });
  }
  function find(id, isOwn, language) {
    var wanted = String(id).toLowerCase();
    var found = isOwn ? owned().filter(function (one) { return one.id.toLowerCase() === wanted; })[0]
      : bundled().filter(function (one) { return one.id === wanted; }).map(function (one) { return spoken(one, language); })[0];
    if (!id || !found) throw refuse("diag.preset.unknown", { id: String(id) });
    return found;
  }
  function ownId(id) {
    var found = Object.keys(own).filter(function (one) { return one.toLowerCase() === String(id).toLowerCase(); })[0];
    if (!found) throw refuse("diag.preset.unknown", { id: String(id) });
    return found;
  }

  // ---- names ----------------------------------------------------------------------------------------------------------------
  function aliasesOf(body) {
    var out = [];
    asList(body.aliases).forEach(function (item) { String(item).split(/[\s,]+/).forEach(function (alias) { if (alias) out.push(alias.replace(/^\//, "")); }); });
    return out;
  }
  function usedNames() {
    var used = { commands: {}, triggers: {} };
    function add(kind, name, key, params) { if (!has(used[kind], name.toLowerCase())) used[kind][name.toLowerCase()] = { key: "diag.preset.clash." + key, params: params }; }
    KINDS.forEach(function (kind) { Object.keys(mock.store[kind]).forEach(function (name) { add(kind, name, "definition", { name: name, file: mock.store[kind][name].file }); }); });
    Object.keys(mock.store.commands).forEach(function (owner) {
      var form = mock.store.commands[owner].form || {}, typed = String(form.command || "").trim().replace(/^\//, "").replace(/[\s\[<][^]*$/, "");
      if (typed) add("commands", typed, "word", { name: typed, owner: owner });
      aliasesOf(form).forEach(function (alias) { add("commands", alias, "alias", { name: alias, owner: owner }); });
    });
    return used;
  }
  function fileTaken(kind, name) {
    var files = Object.keys(mock.files[kind]).concat(Object.keys(mock.store[kind]).map(function (one) { return path.basename(mock.store[kind][one].file); }));
    return files.some(function (file) { return [name + ".yml", name + ".yaml"].indexOf(file.toLowerCase()) >= 0; });
  }
  function clash(file, name, used) {
    if (!name) return { key: "diag.preset.answer.required", params: {} };
    if (!NAME.test(name)) return { key: "diag.preset.badName", params: {} };
    var found = null;
    file.parts.forEach(function (part) {
      if (found) return;
      var target = nameOf(file, part, name);
      if (target.length > MAX.definitionName) { found = { key: "diag.preset.nameTooLong", params: { name: target, limit: MAX.definitionName } }; return; }
      if (part.kind === "commands" && /^(vc|velocityconduit)$/i.test(target)) { found = { key: "diag.preset.clash.reserved", params: { name: target } }; return; }
      (part.kind === "commands" ? [target].concat(aliasesOf(part.body)) : [target]).forEach(function (one) {
        if (!found && has(used[part.kind], one.toLowerCase())) found = used[part.kind][one.toLowerCase()];
      });
    });
    KINDS.forEach(function (kind) {
      if (!found && file.parts.some(function (part) { return part.kind === kind; }) && fileTaken(kind, name.toLowerCase())) found = { key: "diag.preset.clash.file", params: { file: kind + "/" + name + ".yml" } };
    });
    return found;
  }
  function freeName(file, name, used) {
    if (!NAME.test(name)) return null;
    if (!clash(file, name, used)) return name;
    var stem = name.replace(/-\d+$/, "");
    for (var n = 2; n < 1000; n++) if (!clash(file, stem + "-" + n, used)) return stem + "-" + n;
    return null;
  }

  // ---- views (PresetRoutes) ---------------------------------------------------------------------------------------------------
  function count(file, kind) { return file ? file.parts.filter(function (part) { return part.kind === kind; }).length : 0; }
  // Java's List and Map as text: [a, b]
  function said(value) { return Array.isArray(value) ? "[" + value.map(said).join(", ") + "]" : String(value); }
  function view(one) {
    var file = one.file, search = [one.base];
    var read = file ? texts(file) : {};
    if (file) file.parts.forEach(function (part) {
      search.push(part.part);
      ["command", "on", "type"].forEach(function (key) { if (part.body[key] != null) search.push(said(part.body[key])); });
    });
    return { id: one.id, own: one.own, group: one.group, name: one.name, description: file ? file.description : "", broken: row(one.broken), commands: count(file, "commands"), triggers: count(file, "triggers"),
      privileged: one.privileged, needs: one.needs, inputs: file ? file.inputs.map(function (input) {
        var item = { id: input.id, type: input.type, label: input.label, help: input.help, default: input.fallback, options: input.options };
        return read[input.id] ? Object.assign(item, { formatted: true }, read[input.id]) : item;
      }) : [], words: search.join(" ") };
  }
  // PresetTexts: the questions whose answer players read, and what such a text can say about the run
  function insideTag(text, at) {
    var inside = false, quote = "";
    for (var i = 0; i < at; i++) {
      var c = text.charAt(i);
      if (c === "\\") i++;
      else if (!inside) inside = c === "<" && /[a-z\/#!?]/i.test(text.charAt(i + 1));
      else if (quote) { if (c === quote) quote = ""; }
      else if (c === "'" || c === "\"") quote = c;
      else if (c === ">") inside = false;
    }
    return inside;
  }
  function texts(file) {
    var places = {}, refused = {};
    function use(value, isText, place) {
      if (Array.isArray(value)) { value.forEach(function (one) { use(one, isText, place); }); return; }
      if (isMap(value)) { Object.keys(value).forEach(function (key) { use(value[key], false, place); }); return; }
      if (typeof value !== "string") return;
      value.replace(MARK, function (mark, id, at) {
        if (!isText || insideTag(value, at)) refused[id] = true;
        else if (!places[id]) places[id] = place;
        else places[id] = { player: places[id].player && place.player, values: places[id].values.filter(function (one) { return place.values.indexOf(one) >= 0; }) };
        return mark;
      });
    }
    function formatted(types, id) {
      var type = types.filter(function (one) { return one.id === String(id || ""); })[0];
      return (type ? type.fields : []).filter(function (field) { return field.formatted; }).map(function (field) { return field.key; });
    }
    function actions(list, place) {
      (Array.isArray(list) ? list : list == null ? [] : [list]).forEach(function (action) {
        if (!isMap(action)) { use(action, false, place); return; }
        var keys = formatted(mock.catalogue.actionTypes, action.type);
        Object.keys(action).forEach(function (key) { use(action[key], keys.indexOf(key) >= 0, place); });
      });
    }
    function command(body) {
      var keys = formatted(mock.catalogue.commandTypes, body.type), values = [];
      String(body.command || "").replace(/\[([A-Za-z0-9_]+):[^\]]*\]/g, function (all, name) { values.push(name); return all; });
      var place = { player: true, values: values };
      Object.keys(body).forEach(function (key) {
        if (key === "subcommands" && isMap(body[key])) Object.keys(body[key]).forEach(function (child) { if (isMap(body[key][child])) command(body[key][child]); });
        else if (key === "actions") actions(body[key], place);
        else use(body[key], keys.indexOf(key) >= 0, place);
      });
    }
    function trigger(body) {
      var events = (Array.isArray(body.on) ? body.on : [body.on]).map(function (id) { return mock.catalogue.events.filter(function (one) { return one.id === id; })[0]; }).filter(Boolean);
      var player = !events.some(function (event) { return event.context === "proxy" || (event.context === "scope" && body.scope === "proxy"); });
      var own = events.length ? events[0].provides.filter(function (id) { return events.every(function (event) { return event.provides.indexOf(id) >= 0; }); }) : [];
      var failure = mock.catalogue.values.filter(function (one) { return one.group === "failure"; }).map(function (one) { return one.id; });
      Object.keys(body).forEach(function (key) {
        if (key === "actions") actions(body[key], { player: player, values: own });
        else if (key === "on_failure" || key === "on_error") actions(body[key], { player: player, values: own.concat(failure) });
        else use(body[key], false, null);
      });
    }
    file.parts.forEach(function (part) { if (part.kind === "commands") command(part.body); else trigger(part.body); });
    file.inputs.forEach(function (input) { if (input.type !== "text") refused[input.id] = true; });
    Object.keys(refused).forEach(function (id) { delete places[id]; });
    return places;
  }
  function details(body) {
    return ["every", "at"].filter(function (key) { return body[key] != null; }).map(function (key) { return said(body[key]); });
  }
  // PresetService.rows: the action list, or the one thing a typed command does
  function rows(body) {
    var actions = [];
    if (Array.isArray(body.actions)) actions = body.actions.filter(isMap);
    else if (isMap(body["to-run"])) actions = Object.keys(body["to-run"]).map(function (key) { var step = body["to-run"][key]; return { type: "console_command", command: isMap(step) ? step.command : step }; });
    else {
      if (body.message != null) actions.push({ type: body.type === "broadcast" ? "broadcast" : "message", message: body.message });
      if (body.sound != null) actions.push({ type: "sound", sound: body.sound });
      if (body.server != null) actions.push({ type: "connect", server: body.server });
    }
    var items = mock.actionItems(actions.map(function (action) {
      var fields = {};
      Object.keys(action).forEach(function (key) { fields[key] = Array.isArray(action[key]) && action[key].some(isMap) ? action[key] : Array.isArray(action[key]) ? action[key].join(key === "message" ? "\n" : ", ") : isMap(action[key]) ? "" : action[key]; });
      return fields;
    }));
    // What a server's row has and the mock's own rows leave out: the type among the fields, the texts' formats, the
    // chat's short line, and a drawn preview for every text a player sees.
    items.forEach(function (item) {
      var type = mock.catalogue.actionTypes.filter(function (one) { return one.id === item.type; })[0];
      if (item.type !== "delay") item.fields = Object.assign({ type: item.type }, item.fields);
      item.textFormats = {};
      (type ? type.fields : []).forEach(function (field) { if (field.formatted && has(item.fields, field.key)) item.textFormats[field.key] = formatOf(item.fields[field.key]); });
      item.summary = item.type === "delay" ? "delay " + item.line : (item.type === "connect" || item.type === "run_trigger" ? "-> " : "") + item.line;
      if (["broadcast", "actionbar", "bossbar"].indexOf(item.effect) >= 0) { item.result = "STATIC"; item.previewMode = "rendered"; }
    });
    return items;
  }
  function formatOf(text) {
    var legacy = /[&\u00a7][0-9a-fk-or]/i.test(text), mini = /<\/?[a-z#!][^<>]*>/i.test(text);
    if (legacy && mini) return Object.assign({ format: "MIXED", valid: false }, row({ key: "diag.messageFormat.mixed", params: {} }));
    return { format: mini ? "MINIMESSAGE" : legacy ? "LEGACY" : "RAW", valid: true };
  }
  function canPrivileged() { return mock.mode() !== "noprivilege"; }

  // ImportService's plan for what a preset makes: all of it, or nothing
  function planOf(name, filled, id) {
    var privileged = filled.some(function (definition) { return isPrivileged(definition.body); }), used = usedNames();
    var items = filled.map(function (definition, index) {
      var console = isPrivileged(definition.body), blocked = console && !canPrivileged(), taken = has(mock.store[definition.kind], definition.name) || has(used[definition.kind], definition.name.toLowerCase());
      var reasons = blocked ? [row({ key: "diag.import.privilegedBlocked", params: { permission: PRIVILEGED } })] : taken ? [row({ key: "diag.import.nameTaken", params: { name: definition.name } })] : [];
      return { id: index + 1, kind: definition.kind.slice(0, -1), name: definition.name, source: definition.kind + "/" + name + ".yml", status: blocked ? "blocked" : taken ? "conflict" : "new", action: reasons.length ? "skip" : "import",
        targetName: definition.name, privileged: console, accepted: !reasons.length, type: definition.kind === "triggers" ? asList(definition.body.on).join(", ") : String(definition.body.type),
        command: definition.kind === "commands" ? definition.body.command || "/" + definition.name : null, actions: Array.isArray(definition.body.actions) ? definition.body.actions.length : null, reasons: reasons, errors: [], problems: [] };
    });
    var accepted = items.filter(function (item) { return item.accepted; }), whole = accepted.length === items.length;
    var files = KINDS.map(function (kind) {
      return { path: kind + "/" + name + ".yml", created: true, definitions: accepted.filter(function (item) { return item.kind + "s" === kind; }).length };
    }).filter(function (file) { return file.definitions; });
    return { planId: id, counts: { imported: accepted.length, replaced: 0, skipped: items.length - accepted.length, privileged: accepted.filter(function (item) { return item.privileged; }).length, warnings: 0, invalid: 0 },
      privileged: privileged && accepted.some(function (item) { return item.privileged; }), hasErrors: !whole, canReview: whole, block: null, files: files, notes: [], problems: [], items: items };
  }

  function result(body, session, held) {
    var chosen;
    if (body.upload === true) {
      var text = heldUpload(session), file = read(text, "upload");
      chosen = preset(fileId(file.name), true, "", file);
    } else chosen = find(textOf(body, "id"), body.own === true, textOf(body, "lang") || "en");
    if (!chosen.file) throw chosen.broken;
    var given = {};
    if (isMap(body.answers)) Object.keys(body.answers).forEach(function (id) { given[id] = body.answers[id] === null ? "" : String(body.answers[id]); });
    var used = usedNames(), base = baseOf(chosen.id, chosen.file, given), name = typeof body.name === "string" ? body.name.trim() : freeName(chosen.file, base, used) || "";
    var nameProblem = clash(chosen.file, name, used), answers = answersOf(chosen.file, given), wrong = {};
    chosen.file.inputs.forEach(function (input) { var bad = problem(input, answers[input.id]); if (bad) wrong[input.id] = row(bad); });
    var enabled = body.enabled !== false, fileName = NAME.test(name) ? name : base, filled = fill(chosen.file, answers, fileName);
    var plan = null;
    if (!nameProblem && !Object.keys(wrong).length) {
      if (held) {
        plan = mock.holdPlan({ label: chosen.name, plan: function (id) { return planOf(fileName, filled, id); }, definitions: filled.map(function (definition) {
          return { kind: definition.kind, name: definition.name, file: definition.kind + "/" + fileName + ".yml", raw: enabled ? definition.body : Object.assign({}, definition.body, { enabled: false }) };
        }) });
      } else {
        plan = planOf(fileName, filled);
        delete plan.planId;
      }
    }
    return { name: name, nameProblem: row(nameProblem), free: nameProblem ? freeName(chosen.file, name, used) : null, answers: wrong, definitions: filled.map(function (definition) {
      var items = rows(definition.body), info = {};
      items.forEach(function (item) { if (mock.typeInfo[item.type]) info[item.type] = mock.typeInfo[item.type]; });
      return { kind: definition.kind, name: definition.name, command: definition.kind === "commands" ? definition.body.command || "/" + definition.name : null, permission: definition.body.permission || null,
        events: definition.kind === "triggers" ? asList(definition.body.on).map(String) : [], details: details(definition.body), conditions: asList(definition.body.conditions), proxyConditions: asList(definition.body.proxy_conditions), items: items, typeInfo: info };
    }), yaml: KINDS.map(function (kind) { return yamlOf(kind, filled, enabled); }).filter(Boolean).join("\n"), files: KINDS.filter(function (kind) { return count(chosen.file, kind); }).map(function (kind) {
      return { path: kind + "/" + fileName + ".yml", created: true, definitions: count(chosen.file, kind) };
    }), plan: plan };
  }

  // ---- making one (PresetMaker) ---------------------------------------------------------------------------------------------------
  // The mock stores what a form shows, as text; a file would hold numbers and yes/no as such.
  function typed(value) { return value === "true" ? true : value === "false" ? false : /^-?\d{1,9}$/.test(value) ? Number(value) : value; }
  function serverOf(value) { return serversOf(value).length > 1 ? serversOf(value) : value; }
  function rawAction(action) {
    var out = action.type === "delay" ? {} : { type: action.type };
    Object.keys(action.fields).forEach(function (key) { if (action.fields[key] !== "") out[key] = ["message", "title", "subtitle", "value"].indexOf(key) >= 0 ? action.fields[key] : key === "server" ? serverOf(action.fields[key]) : typed(action.fields[key]); });
    return out;
  }
  function rawOf(kind, entry) {
    var raw = {};
    if (entry.enabled === false) raw.enabled = false;
    if (kind === "commands") {
      raw.type = entry.type;
      Object.keys(entry.form || {}).forEach(function (key) { if (entry.form[key] !== "") raw[key] = key === "server" ? serverOf(entry.form[key]) : entry.form[key]; });
      if (entry.steps) {
        raw["to-run"] = {};
        entry.steps.forEach(function (step) { raw["to-run"][step.key] = Object.assign({}, step.fields); });
      }
      if (entry.children && entry.children.length) {
        raw.subcommands = {};
        entry.children.forEach(function (child) { raw.subcommands[child.name] = Object.assign({ type: child.type }, child.fields); });
      }
    } else {
      raw.on = entry.on.length === 1 ? entry.on[0] : entry.on.slice();
      ["scope", "from", "to", "commands", "cancel", "arguments", "every", "start", "at", "days", "dates", "timezone", "words", "channel", "cookie", "cooldown", "once", "max_times", "while-running", "conditions", "proxy_conditions"].forEach(function (key) {
        var value = entry[key];
        if (value != null && value !== false && value !== "") raw[key] = Array.isArray(value) && value.length === 1 && typeof value[0] === "string" ? value[0] : value;
      });
    }
    if (entry.actions) raw.actions = entry.actions.map(rawAction);
    if (entry.then && entry.then.length) raw.then = entry.then.slice();
    ["on_failure", "on_error"].forEach(function (slot) { if (entry.handlers && entry.handlers[slot] && entry.handlers[slot].length) raw[slot] = entry.handlers[slot].map(rawAction); });
    return raw;
  }
  function stored(kind) {
    return Object.keys(mock.store[kind]).map(function (name) { return { kind: kind, name: name, key: kind + "/" + name, file: mock.store[kind][name].file, body: rawOf(kind, mock.store[kind][name]) }; });
  }
  function collect(kind, name, file) {
    var triggers = stored("triggers"), found = (kind === "triggers" ? triggers : stored(kind)).filter(function (one) {
      return file !== null ? one.file.toLowerCase() === file.toLowerCase() : one.name.toLowerCase() === String(name).toLowerCase();
    });
    if (!found.length) throw file !== null ? refuse("diag.preset.emptyFile", { file: file }) : refuse("diag.export.noDefinition", { kind: kind.slice(0, -1), name: String(name) });
    for (var i = 0; i < found.length; i++) targets(found[i].body).forEach(function (target) {
      triggers.forEach(function (trigger) { if (trigger.name.toLowerCase() === target.toLowerCase() && !found.some(function (one) { return one.key === trigger.key; })) found.push(trigger); });
    });
    if (found.length > MAX.definitions) throw refuse("diag.import.tooManyDefinitions", { limit: MAX.definitions });
    return found;
  }
  function questionType(key) {
    if (["server", "from", "to"].indexOf(key) >= 0) return "server";
    if (["delay", "every", "cooldown"].indexOf(key) >= 0) return "duration";
    if (key === "at") return "time";
    if (["message", "title", "subtitle"].indexOf(key) >= 0) return "text";
    return /permission$/.test(key) ? "permission" : null;
  }
  function walk(value, key, step, found) {
    if (Array.isArray(value) && togetherOf(key, value) !== null) found("servers", togetherOf(key, value), step);
    else if (Array.isArray(value)) {
      var actions = ["actions", "on_failure", "on_error"].indexOf(key) >= 0;
      value.forEach(function (item, index) { walk(item, key, actions ? index + 1 : step, found); });
    } else if (isMap(value)) Object.keys(value).forEach(function (name) { if (name !== "aliases") walk(value[name], name, step, found); });
    else if (value !== null && value !== undefined) {
      var type = questionType(key), text = String(value);
      if (type && text === text.trim() && !problem({ type: type, options: [] }, text)) found(type, text, step);
    }
  }
  function stemOf(file) { return file.slice(file.lastIndexOf("/") + 1).replace(/\.[^.]+$/, ""); }
  function source(kind, name, file) {
    var all = collect(kind, name, file), candidates = [];
    all.forEach(function (one) {
      walk(one.body, "", 0, function (type, value, step) {
        var known = candidates.filter(function (candidate) { return candidate.type === type && candidate.value === value; })[0];
        if (!known) candidates.push(known = { type: type, value: value, places: [] });
        known.places.push({ piece: one.key, step: step });
      });
    });
    return { name: file === null ? all[0].name : stemOf(file), file: file, pieces: all.map(function (one) {
      return { key: one.key, kind: one.kind, name: one.name, words: one.kind === "commands" ? one.body.command || "/" + one.name : asList(one.body.on).join(", "), aliases: one.kind === "commands" ? aliasesOf(one.body) : [] };
    }), candidates: candidates };
  }
  function sharedStart(kept) {
    var start = kept[0].name;
    kept.forEach(function (one) { while (one.name.indexOf(start) !== 0) start = start.slice(0, -1); });
    var prefix = start.replace(/[^-_]*$/, "");
    return !prefix.replace(/[-_]/g, "") || kept.some(function (one) { return one.name.length === prefix.length; }) ? "" : prefix;
  }
  function needsOf(kept) {
    var out = [];
    function add(entry) { if (entry && entry.requires && out.indexOf(entry.requires) < 0) out.push(entry.requires); }
    function byId(list, id) { return list.filter(function (entry) { return entry.id === id; }); }
    function look(value, key) {
      if (Array.isArray(value)) value.forEach(function (item) { look(item, key); });
      else if (isMap(value)) Object.keys(value).forEach(function (name) {
        if (["conditions", "proxy_conditions", "any", "xor", "one", "all", "not"].indexOf(key) >= 0) byId(mock.catalogue.conditions.leaves, normalise(name)).forEach(add);
        look(value[name], name);
      });
      else if (typeof value === "string") {
        if (key === "on") byId(mock.catalogue.events, value.trim().toLowerCase()).forEach(add);
        else if (key === "type") byId(mock.catalogue.actionTypes, value.trim().toLowerCase()).forEach(add);
        else if (value.indexOf("%") >= 0) mock.catalogue.placeholders.forEach(function (entry) { if (value.indexOf("%" + entry.id + (entry.parameterised ? ":" : "%")) >= 0) add(entry); });
      }
    }
    kept.forEach(function (one) { look(one.body, ""); });
    return out;
  }
  function clean(text) { return String(text == null ? "" : text).replace(/[\x00-\x1f\x7f-\x9f]+/g, " ").trim(); }
  function make(body) {
    var kind = kindOf(body), name = textOf(body, "name"), file = textOf(body, "file"), pieces = Array.isArray(body.pieces) ? body.pieces.map(String) : [];
    var asks = asList(body.asks).map(function (ask) {
      if (!isMap(ask) || TYPES.indexOf(String(ask.type).toLowerCase()) < 0) throw refuse("diag.preset.badRequest");
      return { type: String(ask.type).toLowerCase(), value: String(ask.value), label: ask.label == null ? "" : String(ask.label) };
    });
    var all = collect(kind, name, file), kept = all.filter(function (one) { return pieces.indexOf(one.key) >= 0; });
    if (!kept.length) throw refuse("diag.preset.nothingKept");
    var title = clean(textOf(body, "title")), description = clean(textOf(body, "description"));
    if (!title) throw refuse("diag.preset.noName");
    if (title.length > MAX.name) throw refuse("diag.preset.headerTooLong", { field: "name", limit: MAX.name });
    if (description.length > MAX.description) throw refuse("diag.preset.headerTooLong", { field: "description", limit: MAX.description });
    var inputs = [], marks = {}, numbers = {};
    asks.forEach(function (ask) {
      if (inputs.length === MAX.inputs) throw refuse("diag.preset.tooManyInputs", { limit: MAX.inputs });
      numbers[ask.type] = (numbers[ask.type] || 0) + 1;
      var id = ask.type + (numbers[ask.type] > 1 ? "_" + numbers[ask.type] : ""), label = clean(ask.label);
      if (label.length > MAX.label) throw refuse("diag.preset.headerTooLong", { field: "label", limit: MAX.label });
      if (has(marks, ask.type + ":" + ask.value)) return;
      marks[ask.type + ":" + ask.value] = "${" + id + "}";
      inputs.push({ id: id, type: ask.type, label: label || id, help: "", fallback: ask.value, options: [] });
    });
    var shared = kept.length > 1 ? sharedStart(kept) : "", parts = {}, renamed = {}, taken = {};
    kept.forEach(function (one) {
      var part = shared ? one.name.slice(shared.length) : kept.length > 1 && file === null && one === all[0] ? "main" : one.name;
      while (taken[one.kind + ":" + part.toLowerCase()]) part += "-2";
      taken[one.kind + ":" + part.toLowerCase()] = true;
      parts[one.key] = part;
      if (one.kind === "triggers") renamed[one.name.toLowerCase()] = part;
    });
    function mark(value, key) {
      if (Array.isArray(value)) return togetherOf(key, value) !== null && has(marks, "servers:" + togetherOf(key, value)) ? marks["servers:" + togetherOf(key, value)] : value.map(function (item) { return mark(item, key); });
      if (isMap(value)) { var out = {}; Object.keys(value).forEach(function (at) { if (at !== "enabled" && at !== "aliases") out[at] = mark(value[at], at); }); return out; }
      var at = questionType(key) + ":" + value;
      return value !== null && questionType(key) && has(marks, at) ? marks[at] : value;
    }
    function refuseMarks(value, owner) {
      if (typeof value === "string" && hasMark(value)) throw refuse("diag.preset.hasMark", { name: owner });
      if (value && typeof value === "object") Object.keys(value).forEach(function (key) { refuseMarks(value[key], owner); });
    }
    var made = kept.map(function (one) {
      refuseMarks(one.body, one.name);
      return { kind: one.kind, part: parts[one.key], body: mark(renameTargets(one.body, true, renamer(renamed)), "") };
    });
    var plainName = (file === null ? all[0].name : stemOf(file)).replace(/[^A-Za-z0-9_-]+/g, "-").replace(/^[-_]+|[-_]+$/g, "") || "preset";
    return { name: title, description: description, base: kept.length === 1 ? "" : shared ? shared.replace(/[-_]+$/, "") : plainName, inputs: inputs, needs: needsOf(kept), parts: made };
  }
  function store(file, replaces, language) {
    if (!fold(file.name)) throw refuse("diag.preset.nameNeedsLetter");
    var old = replaces === null ? null : ownId(replaces), wanted = fold(file.name), same = owned().filter(function (one) {
      return fold(one.name) === wanted || fold(one.id) === wanted || one.id.toLowerCase() === fileId(file.name);
    })[0] || bundled().map(function (one) { return { plain: one, spoken: spoken(one, language) }; }).filter(function (one) {
      return [one.plain.id, one.plain.file.name, one.spoken.name].some(function (name) { return fold(name) === wanted; });
    }).map(function (one) { return one.spoken; })[0];
    if (same && !(same.own && old !== null && same.id === old)) throw refuse(same.own ? "diag.preset.ownTaken" : "diag.preset.bundledTaken", { name: same.name });
    if (old === null && Object.keys(own).length >= MAX.own) throw refuse("diag.preset.tooMany", { limit: MAX.own });
    var id = old !== null ? old : fileId(file.name), text = toYaml(file), written = read(text, id + ".yml");
    own[id] = text;
    return preset(id, true, "", written);
  }

  // ---- requests -------------------------------------------------------------------------------------------------------------------------
  function textOf(body, key) { return typeof body[key] === "string" && body[key].trim() ? body[key].trim() : null; }
  function kindOf(body) {
    var kind = String(textOf(body, "kind") || "").toLowerCase().replace(/s$/, "");
    if (kind !== "command" && kind !== "trigger") throw refuse("diag.export.unknownKind", { kind: String(body.kind) });
    return kind + "s";
  }
  function heldUpload(session) {
    if (!has(uploads, session.sid)) throw refuse("diag.import.noPlan");
    return uploads[session.sid];
  }
  function requireEdit(session) { if (session.role !== "editor") throw refuse("diag.import.noPermission", { edit: EDIT }, 403); }

  function route(req, res, url, p, body, session) {
    requireEdit(session);
    function only(method) { if (req.method !== method) throw refuse("diag.web.methodAllowed", {}, 405); }
    function send(value) { return mock.send(res, 200, value); }
    if (p === "/api/presets") {
      only("GET");
      var language = url.searchParams.get("lang") || "en";
      return send({ presets: owned().concat(bundled().map(function (one) { return spoken(one, language); })).map(view), servers: mock.servers, canPrivileged: canPrivileged(), privilegedPermission: PRIVILEGED, maxQuestions: MAX.inputs, conditionSchema: mock.conditionSchema() });
    }
    if (p.indexOf("/api/presets/own/") === 0) {
      var id = decodeURIComponent(p.slice("/api/presets/own/".length));
      if (req.method === "DELETE") {
        id = ownId(id);
        delete own[id];
        return send({ backup: id + ".yml." + new Date().toISOString().replace(/[-:.Z]/g, "") + ".bak" });
      }
      only("GET");
      return mock.send(res, 200, own[ownId(id)], { "Content-Type": "application/x-yaml; charset=utf-8", "Content-Disposition": "attachment; filename=\"" + id.replace(/[^A-Za-z0-9_-]/g, "_") + ".yml\"", "Cache-Control": "no-store" });
    }
    if (p === "/api/presets/preview" || p === "/api/presets/plan") { only("POST"); return send(result(body, session, p === "/api/presets/plan")); }
    if (p === "/api/presets/source") { only("POST"); return send(source(kindOf(body), textOf(body, "name"), textOf(body, "file"))); }
    if (p === "/api/presets/save") { only("POST"); return send(view(store(make(body), textOf(body, "replaces"), textOf(body, "lang") || "en"))); }
    if (p === "/api/presets/keep") { only("POST"); return send(view(store(read(heldUpload(session), "upload"), textOf(body, "replaces"), textOf(body, "lang") || "en"))); }
    throw refuse("diag.web.unknownRoute", {}, 404);
  }

  var OWN_EXAMPLE = ["preset:", "  format: 1", "  name: Evening event", "  description: Calls everyone to the event server.", "  inputs:", "    server:", "      type: server", "      label: Which server?", "      default: minigames",
    "    at:", "      type: time", "      label: What time?", "      default: '20:00'", "", "triggers:", "  event:", "    on: schedule", "    at: '${at}'", "    actions:", "    - type: broadcast",
    "      message: <gold>The event starts now on <white>${server}</white>!", ""].join("\n");
  var BROKEN_EXAMPLE = ["preset:", "  format: 1", "  name: Old notes", "", "triggers:", "  notes:", "    on: join", "    actions:", "    - type: message", "      message: <gray>${text}", ""].join("\n");

  return {
    isPreset: isPreset,
    canPrivileged: canPrivileged,
    /** The import's answer to an uploaded preset: it is held, and the page asks what to do with it. */
    hold: function (res, session, raw) {
      try {
        requireEdit(session);
        var file = read(raw, "upload");
        uploads[session.sid] = raw;
        return mock.send(res, 200, { preset: view(preset(fileId(file.name), true, "", file)) });
      } catch (error) { return refused(res, error); }
    },
    handle: function (req, res, url, p, body, session) { try { return route(req, res, url, p, body, session); } catch (error) { return refused(res, error); } },
    /** An error in the server's words: { message, text }. */
    error: function (res, status, key, params) { return mock.send(res, status, row({ key: key, params: params || {} })); },
    words: function (key, params) { return row({ key: key, params: params || {} }); },
    hook: function (what) {
      if (what === "own") own["evening-event"] = OWN_EXAMPLE;
      else if (what === "broken") own["old-notes"] = BROKEN_EXAMPLE;
      else if (what === "reset") { own = {}; uploads = {}; } else return false;
      return true;
    }
  };
};
