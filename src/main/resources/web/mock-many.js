"use strict";
// M44d: a large network for the mock server (VC_MOCK_MANY=1): 1,000 commands and about 1,000 triggers, many of which ran, wait for
// the clock or need a look. To see that the pages stay quick and that somebody finds their way.
var AREAS = ["lobby", "survival", "skyblock", "bedwars", "skywars", "event", "shop", "quest", "vote", "rank", "party", "guild", "staff", "punish", "report", "season", "market", "mail", "pet", "arena"];
var DOES = ["open", "join", "leave", "start", "finish", "reward", "remind", "announce", "check", "reset"];
var EVENTS = ["join", "disconnect", "first_join", "server_switch", "chain", "chain", "command", "interval", "schedule", "chain"];
function say(text) { return { type: "message", fields: { message: "&a" + text }, foreign: [] }; }
function run(name) { return { type: "run_trigger", fields: { trigger: name }, foreign: [] }; }
function file(kind, number) { var part = Math.floor(number / 20) % 5; return kind + "/" + AREAS[number % 20] + (part ? "-" + DOES[part] : "") + ".yml"; }
function two(number) { return String(number).padStart(2, "0"); }

module.exports = function (store) {
  var commands = store.commands, triggers = store.triggers, made = [], i, name;
  for (i = 0; Object.keys(commands).length < 1000; i++) {
    name = AREAS[i % 20] + "-" + DOES[Math.floor(i / 20) % 10] + (i < 200 ? "" : "-" + Math.floor(i / 200));
    if (!commands[name]) {
      commands[name] = { type: "sequence", enabled: i % 17 !== 0, origin: i % 4 ? "manual" : "editor", file: file("commands", i % 20 + 20 * Math.floor(i / 200)), form: { command: "/" + name },
        actions: [say(name)].concat(i % 5 ? [] : [run("log-everything")]) };
    }
  }
  for (i = 0; Object.keys(triggers).length < 1000; i++) {
    var on = EVENTS[i % 10];
    name = AREAS[Math.floor(i / 10) % 20] + "-" + DOES[i % 10] + (i < 200 ? "" : "-" + Math.floor(i / 200));
    if (triggers[name]) continue;
    made.push(name);
    triggers[name] = { type: on, enabled: i % 13 !== 0, on: [on], origin: i % 4 ? "manual" : "editor", file: file("triggers", Math.floor(i / 10)), actions: [say(name)].concat(i % 3 ? [] : [run("log-everything")]) };
    if (on === "interval") triggers[name].every = (5 + i % 50) + "m";
    if (on === "schedule") triggers[name].at = [two(i % 24) + ":" + two(i * 7 % 60)];
  }
  triggers["log-everything"] = { type: "chain", enabled: true, on: ["chain"], origin: "editor", file: "triggers/log.yml", actions: [say("logged"), run("season-finish")] };
  triggers.nightly = { type: "schedule", enabled: true, on: ["schedule"], at: ["03:00"], origin: "editor", file: "triggers/log.yml",
    actions: [say("night")].concat(made.filter(function (one) { return triggers[one].on[0] === "chain"; }).slice(0, 120).map(run)) };

  return {
    // name, runs, failed, seconds since the last run
    used: made.map(function (name, at) { return at % 3 ? null : [name, 1 + at * 37 % 4000, at % 90 ? 0 : 1 + at % 7, 30 + at * at * 3]; }).filter(Boolean),
    findings: function (row) {
      var out = [];
      made.forEach(function (name, at) {
        if (at % 12 === 1) out.push(row("fault", "triggers", name, 0, "diag.triggerManager.needsIntegration.absent", { event: "libertybans_punished", integration: "LibertyBans", id: "libertybans" }, "listens to 'libertybans_punished', but LibertyBans is not installed, so it never runs"));
        if (at % 25 === 2) out.push(row("fault", "triggers", name, 0, "diag.checkUp.unknownServerNear", { server: "loby", near: "lobby" }, "names the server 'loby', which this proxy does not have; did you mean 'lobby'?"));
        if (at % 100 === 3) out.push(row("hint", "triggers", name, 0, "diag.checkUp.twoWelcomes", { other: "welcome" }, "greets a new player, and so does 'welcome': they get both"));
      });
      return out;
    }
  };
};
