"use strict";
// M43c: what stands below a command of the local mock (mock-server.js), as editor/CommandParts names it: "home" a subcommand, "#2" the
// second of its usages, "home/set#1" one of a subcommand. A part is kept like a command: { type, form, actions, handlers, conditions,
// usages, children }. Development only: the build leaves this file out of the JAR.
// made(helpers): the mock's own functions. Every refusal is a thrown { status, message }.
var HANDLERS = ["on_failure", "on_error"];
var SHAPE = /\[([^\[\]:?]+)(\?)?:([a-z_]+)(?:\(([^()]*)\))?(\?)?(?:=([^\[\]]*))?\]/g;

function refuse(message) { throw { status: 400, message: message }; }
function argsOf(text) {
  var args = [], one;
  SHAPE.lastIndex = 0;
  while ((one = SHAPE.exec(text || ""))) args.push({ name: one[1], type: one[3], more: one[4] || "", optional: !!(one[2] || one[5] || one[6] !== undefined), value: one[6] || "" });
  return args;
}
function formOf(node) { return node.form || (node.form = node.fields || {}); }

exports.made = function (mock) {
  function find(command, part) {
    var hash = part.indexOf("#"), path = hash < 0 ? part : part.slice(0, hash), node = command;
    path.split("/").filter(Boolean).forEach(function (name) { node = node && (node.children || []).filter(function (one) { return one.name === name; })[0]; });
    return hash < 0 || !node ? node : (node.usages || [])[Number(part.slice(hash + 1)) - 1];
  }
  function need(command, part) { return find(command, part) || refuse("there is no part '" + part + "' any more"); }
  function above(part) { return part.indexOf("#") >= 0 ? part.slice(0, part.indexOf("#")) : part.indexOf("/") >= 0 ? part.slice(0, part.lastIndexOf("/")) : ""; }
  function all(node, part) {
    return (node.usages || []).map(function (one, i) { return part + "#" + (i + 1); }).concat.apply((node.usages || []).map(function (one, i) { return part + "#" + (i + 1); }),
      (node.children || []).map(function (child) { var path = (part ? part + "/" : "") + child.name; return [path].concat(all(child, path)); }));
  }
  function row(name, command, part) {
    var node = find(command, part), usage = part.indexOf("#") >= 0, names = part.split("#")[0].split("/").filter(Boolean), form = formOf(node), text = String((usage ? form.arguments : form.command) || ""), args = argsOf(text);
    var list = node.type === "sequence" || !node.type, handlers = {};
    HANDLERS.forEach(function (slot) { if (node.handlers && node.handlers[slot] && node.handlers[slot].length) handlers[slot] = mock.alist(node, slot).items; });
    return { part: part, name: names.length ? names[names.length - 1] : name, line: "/" + [name].concat(names, args.map(function (one) { return one.optional ? "[" + one.name + "]" : "<" + one.name + ">"; })).join(" "),
      arguments: args.map(function (one) { return { name: one.name, type: one.type, optional: one.optional }; }), written: usage ? text : text.indexOf("[") < 0 ? "" : text.slice(text.indexOf("[")),
      type: node.type || "sequence", permission: form.permission || "", aliases: String(form.aliases || "").split(/\s*,\s*/).filter(Boolean), enabled: node.enabled !== false, list: list,
      acts: !list || !!(node.actions || []).length, conditions: !!(node.conditions || []).length, items: list ? mock.alist(node).items : [], handlers: handlers, foreign: node.foreign || [] };
  }
  function view(name, command, canEdit) {
    var own = row(name, command, "");
    return { line: own.line, acts: own.acts, canEdit: canEdit, malformed: [], argumentTypes: ["string", "greedy_string", "word", "player", "known_player", "server", "number", "decimal", "duration", "yes_no", "choice"],
      ways: command.type !== "block", own: own, parts: all(command, "").map(function (part) { return row(name, command, part); }) };
  }

  // One change to the ways to type it
  function usages(command, body) {
    var part = body.part || "", owner = need(command, body.op === "add" ? part : above(part)), list = owner.usages = owner.usages || [], at = Number(part.split("#")[1]) - 1;
    if (body.op === "add") { list.push({ type: "sequence", form: { arguments: body.arguments || "" }, actions: [], foreign: [] }); return; }
    if (!list[at]) refuse("there is no part '" + part + "' any more");
    if (body.op === "remove") list.splice(at, 1);
    else if (body.op === "copy") list.splice(at + 1, 0, JSON.parse(JSON.stringify(list[at])));
    else if (body.op === "move" && list[at + body.delta]) list.splice(at + body.delta, 0, list.splice(at, 1)[0]);
    else refuse("unknown op '" + body.op + "'");
  }
  function subcommands(command, body) {
    var owner = need(command, body.part || ""), list = owner.children = owner.children || [], at = list.findIndex(function (one) { return one.name === body.child; });
    function named(name, except) {
      if (!/^[A-Za-z0-9_-]+$/.test(name || "")) refuse("invalid subcommand name '" + name + "' (use letters, digits, '_' or '-')");
      if (list.some(function (one) { return one !== except && one.name.toLowerCase() === String(name).toLowerCase(); })) refuse("a subcommand named '" + name + "' already exists (names are not case sensitive)");
    }
    if (body.op === "add") {
      named(body.child);
      list.push({ name: body.child, type: body.type, form: mock.applyFields({}, mock.commandFields(body.type), body.fields), actions: [], foreign: [] });
    } else if (at < 0) refuse("no subcommand '" + body.child + "'");
    else if (body.op === "edit") { list[at].type = body.type || list[at].type; mock.applyFields(formOf(list[at]), mock.commandFields(list[at].type), body.fields); }
    else if (body.op === "rename") {
      named(body.to, list[at]);
      formOf(list[at]).command = String(formOf(list[at]).command || "").replace(list[at].name, body.to);
      list[at].name = body.to;
    } else if (body.op === "remove") list.splice(at, 1);
    else if (body.op === "move" && list[at + body.delta]) list.splice(at + body.delta, 0, list.splice(at, 1)[0]);
    else refuse("unknown op '" + body.op + "'");
  }

  // commands.<name>, a subcommand or a usage as it is written, read into a part, and back
  function read(raw, keys) {
    var node = { type: raw.type ? String(raw.type) : "sequence", form: {}, foreign: [] };
    if (raw.enabled === false) node.enabled = false;
    keys.concat("arguments").forEach(function (key) { if (raw[key] != null && key !== "conditions") node.form[key] = Array.isArray(raw[key]) ? raw[key].join(key === "aliases" || key === "server" ? ", " : "\n") : mock.exampleText(raw[key]); });
    if (raw.actions || node.type === "sequence") node.actions = (raw.actions || []).map(mock.exampleAction);
    below(node, raw, keys);
    return node;
  }
  function below(node, raw, keys) {
    if (raw.conditions) node.conditions = raw.conditions;
    HANDLERS.forEach(function (slot) { if (Array.isArray(raw[slot])) { node.handlers = node.handlers || {}; node.handlers[slot] = raw[slot].map(mock.exampleAction); } });
    if (raw.usages) node.usages = raw.usages.map(function (one) { return read(one, keys); });
    if (raw.subcommands) node.children = Object.keys(raw.subcommands).map(function (name) { return Object.assign(read(raw.subcommands[name] || {}, keys), { name: name }); });
  }

  // Which way takes the line, as editor/CommandDryRun tells it
  function ways(name, command, line, permissions, players) {
    var rows = view(name, command, true), words = String(line || "").trim().replace(/^\/+/, "").split(/\s+/).filter(Boolean).slice(1), taken = null;
    var list = (rows.own.acts ? [rows.own] : []).concat(rows.parts.filter(function (one) { return one.acts; })).map(function (one) {
      var node = find(command, one.part), form = formOf(node), args = argsOf(one.part.indexOf("#") >= 0 ? form.arguments : form.command), path = one.part.split("#")[0].split("/").filter(Boolean), rest = words.slice(path.length);
      var said = path.some(function (word, i) { return words[i] !== word; }) ? { key: "other", params: {} } : fits(args, rest);
      return { part: one.part, line: one.line, permission: one.permission, takes: false, values: said.values || {}, why: said.key && said.key !== "other" ? { key: "preview.dry.way." + said.key, params: said.params } : null };
    });
    function fits(args, rest) {
      var values = {}, at = 0;
      for (var i = 0; i < args.length; i++) {
        var arg = args[i], word = arg.type === "greedy_string" ? rest.slice(at).join(" ") : rest[at], range = /^(-?[\d.]+)\s*-\s*(-?[\d.]+)$/.exec(arg.more), right = true;
        if (!word) { if (arg.optional) { if (arg.value) values[arg.name] = arg.value; continue; } return { key: "missing", params: { name: arg.name } }; }
        if (arg.type === "choice") right = arg.more.split(",").some(function (one) { return one.trim().toLowerCase() === word.toLowerCase(); });
        else if (arg.type === "number" || arg.type === "decimal") right = /^-?\d+(\.\d+)?$/.test(word) && (!range || Number(word) >= Number(range[1]) && Number(word) <= Number(range[2]));
        else if (arg.type === "duration") right = /^(\d+[smhd])+$/.test(word);
        else if (arg.type === "yes_no") right = /^(yes|no|true|false|on|off)$/i.test(word);
        else if (arg.type === "player") right = !players || players.some(function (one) { return one.toLowerCase() === word.toLowerCase(); });
        if (!right) return { key: "wrong", params: { typed: word, name: arg.name, type: arg.type + (arg.more ? "(" + arg.more + ")" : "") } };
        values[arg.name] = word;
        at = arg.type === "greedy_string" ? rest.length : at + 1;
      }
      return at < rest.length ? { key: "extra", params: { extra: rest.slice(at).join(" ") } } : { values: values };
    }
    function about(part) { return part.split("#")[0].split("/").filter(Boolean).every(function (word, i) { return words[i] === word; }); }
    function held(one) { return !one.permission || permissions === undefined || permissions.indexOf("*") >= 0 || permissions.indexOf(one.permission) >= 0; }
    list.forEach(function (one) { if (!one.why && about(one.part) && !taken && held(one)) { taken = one; one.takes = true; } else if (!one.why && find(command, one.part) && about(one.part)) one.why = { key: "preview.dry.way.other", params: {} }; });
    return { ways: list.length > 1 ? list : [], taken: taken };
  }
  return { find: find, need: need, view: view, usages: usages, subcommands: subcommands, read: read, below: below, ways: ways, formOf: formOf, args: argsOf };
};
