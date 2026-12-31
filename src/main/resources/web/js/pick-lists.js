"use strict";

// M43: what starts a trigger, the type of a command and a condition are chosen as an action is: with the search of pick.js. Here is what
// each of those lists holds: names, sentences and groups come from the server, the drawn icons from this page.

var EVENT_ICONS = {
  join: "userplus", first_join: "star", login: "key", first_server: "server", transferred: "outside", cookie: "cookie", // ids: looks only
  server_switch: "shuffle", server_connect: "shuffle", disconnect: "logout", kicked: "alert", server_stopped: "serverminus", // ids: looks only
  command: "terminal", command_done: "terminal", chat: "chat", resource_pack: "package", locale_change: "globe", brand_received: "names", // ids: looks only
  afk: "hourglass", back: "person", plugin_message: "plug", server_registered: "serverplus", server_unregistered: "serverminus", // ids: looks only
  server_started: "server", server_down: "alert", server_list: "listing", proxy_start: "bolt", proxy_reload: "repeat", proxy_shutdown: "stop", // ids: looks only
  interval: "repeat", schedule: "clock", conditions_met: "filter", chain: "link", online_mode_auth_success: "shield" // ids: looks only
};
var TYPE_ICONS = {
  broadcast: "megaphone", message_self: "chat", message_other_player: "userchat", sequence: "list", console_command: "terminal", server: "shuffle", // ids: looks only
  alias: "link", redirect: "link", list: "users", find: "glass", reply: "reply", toggle: "toggle", block: "shield" // ids: looks only
};
// The groups of the conditions, in the order somebody looks for them. One that a plugin brings stands in a last group
var CONDITION_GROUPS = [
  ["person", { server: "server", permission: "key", username: "person", first_join: "star", online_for: "clock", playtime: "hourglass", last_seen: "clock", run_count: "repeat", afk: "hourglass", auth_method: "shield", online_mode: "shield" }], // ids: looks only
  ["game", { world: "globe", game_mode: "bolt", health: "heart", client_version: "names", client_brand: "package", locale: "globe", ping: "bolt", hostname: "link" }], // ids: looks only
  ["network", { online_players: "users", server_online: "users", server_up: "server", online: "person", online_with: "key" }], // ids: looks only
  ["time", { time: "clock", date: "calendar", chance: "dice" }], // ids: looks only
  ["values", { "var": "variable", global: "globe", compare: "equals" }] // ids: looks only
];
// What a definition can also have (more-options.js)
var OPTION_ICONS = {
  conditions: "filter", proxy_conditions: "filter", once: "repeat", max_runs: "repeat", max_times: "repeat", cooldown: "clock", warmup: "hourglass", // ids: looks only
  while_running: "hourglass", on_failure: "alert", on_error: "alert", then: "link", aliases: "names", permission: "key", view_permission: "key", with_permission: "key", // ids: looks only
  confirm: "dialog", refused: "mute", missing: "keyboard", usages: "keyboard", subcommands: "branch", sound: "sound", message: "chat", server: "server", header: "title", empty: "chat" // ids: looks only
};
function optionIcon(id) { return OPTION_ICONS[String(id).replace(/-/g, "_")] || "tag"; }
function eventIcon(id) { return EVENT_ICONS[id] || (/_auth_success$/.test(id) ? "shield" : "bolt"); }
function commandIcon(id) { return TYPE_ICONS[id] || "terminal"; }
function pickSentence(text) { return firstSentence(tx(text || "")).replace(/\.$/, "").replace(/`/g, ""); }

// The events: { groups, items }. list: [{ id, label, description, group, source, needsState … }]; how.chosen: those a trigger has, how.locked(id):
// why one cannot be chosen beside them
function eventChoices(list, how) {
  var own = list.length ? list[0].source : "", many = Object.create(null), groups = [], loose = false, others = false; // the proxy's own come first
  list.forEach(function (one) { if (one.source === own) many[one.group] = (many[one.group] || 0) + 1; });
  var items = list.map(function (one) {
    var group = one.source !== own ? "plugins" : many[one.group] > 2 ? String(one.group) : "loose", needs = integrationNeedsText(one), say = pickSentence(one.description);
    if (group === "plugins") others = true; else if (group === "loose") loose = true;
    else if (!groups.some(function (known) { return known[0] === group; })) groups.push([group, tx(group)]);
    return { id: one.id, group: group, icon: eventIcon(one.id), name: tx(one.label || one.id), needs: needs, say: group === "plugins" && !needs ? tx(one.source) + " · " + say : say,
      find: [tx(one.description || ""), tx(one.group || ""), tx(one.source || ""), i18nLookup("ui.pick.findEvent." + one.id) || ""].join(" "),
      on: how.chosen.indexOf(one.id) >= 0, locked: how.locked ? how.locked(one.id) : "" };
  });
  if (loose) groups.push(["loose", t("ui.pick.group.loose")]);
  if (others) groups.push(["plugins", t("ui.pick.group.other")]);
  return { groups: groups, items: items };
}

// The types of a command are few enough to stand there all at once
function typeChoices(types, info, now) {
  return types.map(function (id) {
    var one = info[id] || {};
    return { id: id, icon: commandIcon(id), name: one.label || id, say: pickSentence(one.description), find: one.description || "", on: id === now };
  });
}

// The conditions. Each stands there once, as it is asked; what it says turned round is found by who searches for it. The id has that with it
function conditionChoices(schema, phrase, now) {
  var groups = [], items = [], known = Object.create(null);
  function add(leaf, group, icon) {
    var needs = integrationNeedsText(leaf), help = tx(leaf.help || ""), more = i18nLookup("ui.pick.findCondition." + leaf.id) || "";
    known[leaf.id] = true;
    [":yes", ":no"].forEach(function (side) {
      var words = phrase(leaf.id, side === ":no");
      items.push({ id: leaf.id + side, group: group, icon: icon, name: words.charAt(0).toUpperCase() + words.slice(1), needs: needs, say: help ? help.charAt(0).toUpperCase() + help.slice(1) : "",
        find: more + " " + leaf.id.replace(/_/g, " "), on: now === leaf.id + side, hidden: side === ":no" });
    });
  }
  var leaves = schema.leaves || [];
  CONDITION_GROUPS.forEach(function (group) {
    var own = leaves.filter(function (leaf) { return group[1][leaf.id]; });
    own.forEach(function (leaf) { add(leaf, group[0], group[1][leaf.id]); });
    if (own.length) groups.push([group[0], t("ui.pick.group." + group[0])]);
  });
  var others = leaves.filter(function (leaf) { return !known[leaf.id]; });
  others.forEach(function (leaf) { add(leaf, "plugins", "plug"); });
  if (others.length) groups.push(["plugins", t("ui.pick.group.other")]);
  return { groups: groups, items: items };
}
