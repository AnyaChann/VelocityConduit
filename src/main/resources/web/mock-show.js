"use strict";
// M40b: Show me of the local mock (mock-server.js), in the shapes of web/ShowRoutes.java. There is no game behind it, so it
// only answers with the steps. Development only: the build leaves this file out of the JAR.
//
//   /__mock/show/<game|console|away|nobody>   signed in from the game (the default), from the console, from the console with
//                                             nobody online ("away" and "nobody" are the same)

var VISIBLE = ["title", "message", "broadcast", "actionbar", "bossbar", "sound", "clear_title"];
var EXAMPLES = /%(previous_server|kicked_from|stopped_server|kick_reason|command_args|target_server|auth_method|punish_reason|vote_site|message|text|reason)%/g;
var UNITS = { ms: 1, s: 1000, m: 60000, h: 3600000 };

function millis(text) {
  var total = 0;
  String(text || "").replace(/([\d.]+)\s*(ms|s|m|h)/g, function (all, n, unit) { total += Number(n) * UNITS[unit]; });
  return total;
}

module.exports = function (mock) {
  var who = "game", last = 0, calls = [];

  function people() {
    if (who !== "console") return [];
    return Object.keys(mock.players).sort(function (a, b) { return a.toLowerCase() < b.toLowerCase() ? -1 : 1; })
      .map(function (name) { return { name: name, server: mock.players[name].server }; });
  }

  function answer(kind, name, entry, part, player, fromDraft) {
    var steps = [], left = [], text = "";
    var children = entry.children || [], child = children.filter(function (one) { return one.name === part; })[0];
    var shown = child ? Object.assign({ type: child.type }, child.fields) : entry;
    var form = Object.assign({}, shown, shown.form || {});
    var actions = shown.actions || (kind === "commands" && form.message !== undefined
      ? [{ type: shown.type === "broadcast" ? "broadcast" : "message", fields: { message: form.message } }] : []);
    if (shown.type === "server") left.push({ type: "connect", line: form.server || "" });
    (shown.steps || []).forEach(function (step) { left.push({ type: (step.fields["executes-on"] || "console") === "console" ? "console_command" : "player_command", line: step.fields.command || "" }); });
    actions.forEach(function (action) {
      var fields = action.fields || {};
      if (action.type === "delay") {
        var wait = millis(fields.delay);
        steps.push({ type: "delay", everyone: false, wait: Math.min(wait, 5000), really: wait > 5000 ? wait : null });
      } else if (VISIBLE.indexOf(action.type) >= 0) {
        text += JSON.stringify(fields);
        var stays = action.type === "bossbar" ? millis(fields.duration) : 0;
        steps.push({ type: action.type, everyone: action.type === "broadcast", wait: 0, really: stays > 10000 ? stays : null });
      } else left.push({ type: action.type, line: mock.line(action) });
    });
    (shown.then || []).forEach(function (target) { left.push({ type: "run_trigger", line: target }); });
    while (steps.length && steps[steps.length - 1].wait) steps.pop();
    var examples = (text.match(EXAMPLES) || []).map(function (token) { return token.slice(1, -1); });
    return { player: player, fromDraft: fromDraft, part: part, parts: children.map(function (one) { return one.name; }), steps: steps, leftOut: left,
      examples: examples.filter(function (one, at) { return examples.indexOf(one) === at; }).sort() };
  }

  return {
    // a test hook: who is signed in; what was asked for since the last question
    hook: function (words) {
      if (words[0] === "calls") { var got = calls; calls = []; return { calls: got }; }
      who = words[0] === "nobody" ? "away" : words[0] || "game";
      last = 0;
      return { who: who };
    },
    who: function (res) { return mock.send(res, 200, { you: who === "game" ? "Alex" : null, players: people() }); },
    stop: function (res, body) { calls.push("stop " + (body.player || "")); return mock.send(res, 200, { stopped: true }); },
    show: function (res, kind, name, entry, body, fromDraft) {
      var player = who === "game" ? "Alex" : mock.players[body.player] ? body.player : null;
      if (!player || who === "away") return mock.send(res, 409, { message: "Nobody with that name is online. Join your network first, then try again.", text: { key: "diag.show.nobody", params: {} } });
      var got = answer(kind, name, entry, body.part || "", player, fromDraft);
      if (got.steps.length) {
        if (Date.now() - last < 1000) return mock.send(res, 429, { message: "Wait a moment, then press it again.", text: { key: "diag.show.soon", params: {} } });
        last = Date.now();
      }
      calls.push("show " + kind + "/" + name + (got.part ? " " + got.part : "") + " to " + player);
      return mock.send(res, 200, got);
    }
  };
};
