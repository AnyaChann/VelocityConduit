"use strict";
// M40b: Show me of the local mock (mock-server.js), in the shapes of web/ShowRoutes.java. There is no game behind it, so it
// only answers with the steps. Development only: the build leaves this file out of the JAR.
//
//   /__mock/show/<game|console|away|nobody>   signed in from the game (the default), from the console, from the console with
//                                             nobody online ("away" and "nobody" are the same)
//   /__mock/show/calls                        what was asked for since the last question

var fs = require("fs");
var path = require("path");
var vm = require("vm");

// Which animations play together is worked out as on the page.
var page = vm.createContext({ mcColourOf: function () { return ""; } });
vm.runInContext(fs.readFileSync(path.join(__dirname, "js", "animation.js"), "utf8"), page);

var VISIBLE = ["title", "message", "broadcast", "actionbar", "bossbar", "sound", "clear_title", "clear_chat", "clear_bossbar", "stop_sound", "animation", "menu", "close_menu", "dialog", "book", "sidebar", "clear_sidebar"];
var UNITS = { ms: 1, s: 1000, m: 60000, h: 3600000, d: 86400000 };
var MAX_WAIT = 5000, MAX_SHOWN = 10000; // ShowPlan.java

function millis(text) {
  var total = 0;
  String(text || "").replace(/([\d.]+)\s*(ms|s|m|h|d)/g, function (all, n, unit) { total += Number(n) * UNITS[unit]; });
  return total;
}
// How long it stays on the screen; 0 when only its text says it, or when it is over at once.
function shown(type, fields) {
  function ticks(key, usual) { return (fields[key] === undefined || fields[key] === "" ? usual : Number(fields[key])) * 50; }
  return type === "title" ? ticks("fade-in", 10) + ticks("stay", 70) + ticks("fade-out", 20) : type === "actionbar" ? 3000 : type === "bossbar" ? millis(fields.duration) || 5000 : 0;
}

module.exports = function (mock) {
  var who = "game", last = 0, tries = [], calls = [];

  function people() {
    if (who !== "console") return [];
    return Object.keys(mock.players).sort(function (a, b) { return a.toLowerCase() < b.toLowerCase() ? -1 : 1; })
      .map(function (name) { return { name: name, server: mock.players[name].server }; });
  }
  function viewer(body) { return who === "away" ? null : who === "game" ? "Alex" : mock.players[body.player] ? body.player : null; }
  function nobody(res) { return mock.send(res, 409, { message: "Nobody with that name is online. Join your network first, then try again.", text: { key: "diag.show.nobody", params: {} } }); }
  function soon(res) { return mock.send(res, 429, { message: "Wait a moment, then press it again.", text: { key: "diag.show.soon", params: {} } }); }

  // What the run puts into the texts: what a player types for a command, what an event brings for a trigger.
  function values(kind, entry, form, texts) {
    var known = {}, out = {}, open = [];
    if (kind === "commands") {
      String(form.command || "").replace(/\[([^:\]\s]+):([a-z_]+)(\?)?\]/gi, function (all, id, type) { known[id] = type.toLowerCase() === "player" || id === "otherPlayer" ? null : "<" + id + ">"; return all; });
    } else {
      var on = [].concat(entry.on || []);
      mock.catalogue.values.forEach(function (one) { if (one.group === "trigger" && (one.withoutPlayer || !mock.proxyWide(entry))) known[one.id] = "<" + one.id + ">"; });
      mock.catalogue.events.forEach(function (event) { if (on.indexOf(event.id) >= 0) event.provides.forEach(function (id) { known[id] = "<" + id + ">"; }); });
      known.trigger = on[0] || "";
      if (known.first_join !== undefined) known.first_join = String(on.indexOf("first_join") >= 0);
      if ((entry.commands || []).length) known.command = entry.commands[0];
    }
    Object.keys(known).sort().forEach(function (id) {
      if (texts.indexOf("%" + id + "%") < 0) return;
      out[id] = known[id];
      if (known[id] === "<" + id + ">") open.push(id);
    });
    return { values: out, examples: open };
  }

  function answer(kind, name, entry, part, player, fromDraft, taken) {
    var steps = [], left = [], choices = [], texts = "";
    var children = entry.children || [], child = children.filter(function (one) { return one.name === part; })[0];
    var played = child ? Object.assign({ type: child.type }, child.fields) : entry;
    var form = Object.assign({}, played, played.form || {});
    var actions = played.actions || (kind === "commands" && form.message !== undefined
      ? [{ type: played.type === "broadcast" ? "broadcast" : "message", fields: { message: form.message } }] : []);
    if (played.type === "server") left.push({ type: "connect", line: form.server || "" });
    (played.steps || []).forEach(function (step) { left.push({ type: (step.fields["executes-on"] || "console") === "console" ? "console_command" : "player_command", line: step.fields.command || "" }); });
    (function list(actions, before, known) { var groups = page.animGroups(actions, kind === "triggers" && mock.proxyWide(entry)); actions.forEach(function (action, at) {
      var place = before + (at + 1), branches = (action.branches || []).map(function (one) { return Object.assign({ key: "branches" }, one["if"] ? { conditions: one["if"] } : { weight: String(one.weight) }); });
      var fields = action.fields || {}, moves = action.type === "animation", takes;
      if (action.type === "delay") {
        takes = millis(fields.delay);
        steps.push({ type: "delay", everyone: false, wait: Math.min(takes, MAX_WAIT), shown: 0, joins: false, really: takes > MAX_WAIT ? takes : null, fields: {} });
      } else if (branches.length) { // the first branch of a choice, the likeliest of a draw, or the one that is asked for
        if ((action.lists || {})["else"]) branches.push({ key: "else" });
        takes = taken[place] !== undefined && branches[taken[place]] ? taken[place] : branches.reduce(function (most, one, k) { return Number(one.weight || 0) > Number(branches[most].weight || 0) ? k : most; }, 0);
        if (branches.length > 1 && !choices.some(function (one) { return one.at === place; })) { choices.push({ at: place, type: action.type, taken: takes, branches: branches }); left.push({ type: action.type, line: "", branches: branches.length - 1 }); }
        if (branches[takes].key === "else") list(action.lists["else"], place + ".else.", known); else list(action.branches[takes].actions, place + ".branches." + (takes + 1) + ".actions.", known);
      } else if (action.type === "repeat") {
        for (takes = 1; takes <= Math.min(10, Number(fields.times) || 3); takes++) {
          if (takes > 1 && fields.every) steps.push({ type: "delay", everyone: false, wait: Math.min(millis(fields.every), MAX_WAIT), shown: 0, joins: false, really: null, fields: {} });
          list(action.lists.actions || [], place + ".actions.", { turn: String(takes), turns_left: fields.times ? String(fields.times - takes) : "" });
        }
      } else if (action.type === "for_each") list(action.lists.actions || [], place + ".actions.", known);
      else if (VISIBLE.indexOf(action.type) >= 0) {
        texts += JSON.stringify(fields);
        takes = shown(action.type, fields);
        steps.push({ type: action.type, everyone: action.type === "broadcast" || (moves && (page.animWord(fields.to) || (mock.proxyWide(entry) ? "everyone" : "player")) !== "player"),
          wait: 0, shown: Math.min(takes, MAX_SHOWN), joins: moves && groups[at + 1] === groups[at], really: takes > MAX_SHOWN ? takes : null, fields: fields });
        if (known) steps[steps.length - 1].values = known;
        if (action.pieces) steps[steps.length - 1].pieces = mock.pieces(action);
        Object.keys(action.pieces || {}).forEach(function (key) { var pressed = action.pieces[key].filter(function (one) { return one && one.actions; }).length; if (pressed) left.push({ type: action.type, line: "", branches: pressed, pressed: true }); });
      } else left.push({ type: action.type, line: mock.line(action) });
    }); })(actions, "", null);
    (played.then || []).forEach(function (target) { left.push({ type: "run_trigger", line: target }); });
    while (steps.length && steps[steps.length - 1].type === "delay") steps.pop();
    return Object.assign({ player: player, fromDraft: fromDraft, part: part, parts: children.map(function (one) { return one.name; }), steps: steps, leftOut: left, choices: choices }, values(kind, entry, form, texts));
  }

  return {
    // a test hook: who is signed in; what was asked for since the last question
    hook: function (words) {
      if (words[0] === "calls") { var got = calls; calls = []; return { calls: got }; }
      who = words[0] === "nobody" ? "away" : words[0] || "game";
      last = 0; tries = [];
      return { who: who };
    },
    who: function (res) { return mock.send(res, 200, { you: who === "game" ? "Alex" : null, players: people() }); },
    // an animation while it is made, that is in no definition yet
    tryOut: function (res, body) {
      var player = viewer(body), list = body.actions || [], texts = JSON.stringify(list), now = Date.now();
      if (!player) return nobody(res);
      tries = tries.filter(function (one) { return now - one < 5000; });
      if (tries.length >= 20) return soon(res);
      tries.push(now);
      var silent = list.filter(function (one) { return one.type === "animation" && !String(one.fields.text || "").trim() && !one.fields.frames; }).length;
      if (!list.length || silent) return mock.send(res, 422, { message: "an animation needs a 'text' that moves, or 'frames' drawn by hand", text: { key: "diag.animation.needsText", params: {} } });
      calls.push("try " + list.length + " for " + player);
      var run = mock.catalogue.values.map(function (one) { return one.id; }).filter(function (id) { return texts.indexOf("%" + id + "%") >= 0; });
      return mock.send(res, 200, { player: player, examples: run });
    },
    stop: function (res, body) { calls.push("stop " + (viewer(body) || "")); return mock.send(res, 200, { stopped: true }); },
    show: function (res, kind, name, entry, body, fromDraft) {
      if (body.simulate) return mock.send(res, 200, answer(kind, name, entry, body.part || "", null, fromDraft, body.choices || {})); // the page plays it by itself
      var player = viewer(body);
      if (!player) return nobody(res);
      var got = answer(kind, name, entry, body.part || "", player, fromDraft, body.choices || {});
      if (got.steps.length) {
        if (Date.now() - last < 1000) return soon(res);
        last = Date.now();
      }
      calls.push("show " + kind + "/" + name + (got.part ? " " + got.part : "") + " to " + player);
      return mock.send(res, 200, got);
    }
  };
};
