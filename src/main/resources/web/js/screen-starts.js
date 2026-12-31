"use strict";

// M43f: what a menu, a dialog or a sidebar can begin with, written as it would stand in the file. The first one that leads somewhere
// uses the servers of this network.
function screenServerItem(name, at) { // an item that goes with the name of a server
  var known = [["survival|smp|sinhton", "diamond_sword"], ["sky|island|acid", "grass_block"], ["bed", "red_bed"], ["creative|build|plot|sangtao", "oak_planks"], ["hub|lobby|sanh", "nether_star"], ["pvp|practice|duel", "iron_sword"], ["prison|mine", "iron_pickaxe"], ["anarchy", "tnt"], ["event|game|arcade", "bow"], ["limbo|afk", "clock"]];
  var low = foldText(name).replace(/[^a-z]/g, ""), hit = known.filter(function (one) { return new RegExp(one[0]).test(low); })[0];
  return hit ? hit[1] : ["emerald", "ender_eye", "compass", "gold_ingot", "lapis_lazuli", "redstone", "book", "apple"][at % 8];
}
var SCREEN_COLOURS = ["aqua", "green", "red", "gold", "light_purple", "yellow"];
function screenServers(servers) {
  if (!servers.length) servers = ["survival", "skyblock", "bedwars"];
  return servers.slice(0, 28).map(function (name, at) {
    var words = name.charAt(0).toUpperCase() + name.slice(1);
    return { name: name, words: words, item: screenServerItem(name, at), label: "<" + SCREEN_COLOURS[at % 6] + ">" + words };
  });
}
// Where things stand evenly: up to four with gaps, then side by side, seven in a row
function screenPlaces(count) {
  var places = [];
  for (var row = 0; row * 7 < count; row++) {
    var here = Math.min(7, count - row * 7), gap = here < 5 && count < 5 ? [0, 0, 4, 3, 2][here] : 1, begin = Math.floor((9 - gap * (here - 1)) / 2);
    for (var n = 0; n < here; n++) places.push((row + 1) * 9 + begin + n * gap + 1);
  }
  return places;
}

function screenStarts(kind, servers) {
  var w = function (key, values) { return t("ui.menu.example." + key, values); };
  function say(text, to) { return Object.assign({ type: "message" }, to ? { to: to } : {}, { message: text }); }
  function go(name) { return { type: "connect", server: name }; }
  function thing(slot, item, name, lines, actions, more) { return Object.assign({ slot: slot, item: item, name: name }, lines ? { lines: lines } : {}, more, actions ? { actions: actions } : {}); }
  function edge(item) { return { slot: "border", item: item, name: " " }; }
  function menu(name, title, rows, items) { return [w(name), screenFrom("menu", { fields: { title: title, rows: String(rows) }, pieces: { items: items } })]; }
  function dialog(name, title, parts, stays) { return [w(name), screenFrom("dialog", { fields: Object.assign({ title: title }, stays ? { esc: "false" } : {}), pieces: { parts: parts } })]; }
  function bar(name, title, lines) { return [w(name), screenFrom("sidebar", { fields: { title: title, lines: lines.join("\n") } })]; }
  var all = screenServers(servers), at = screenPlaces(all.length);

  if (kind === "menu") return [
    menu("servers", w("whereTo"), 2 + Math.ceil(all.length / 7), all.map(function (one, nth) { return thing(at[nth], one.item, "<b>" + one.label, ["<gray>" + w("playing", { value: "%proxy_server_online:" + one.name + "%" }), "", "<yellow>" + w("click")], [go(one.name)]); }).concat([edge("gray_stained_glass_pane")])),
    menu("help", w("help"), 3, [thing(11, "book", "<gold>" + w("rules"), ["<gray>" + w("rulesTip")], [say("<gold>1. <white>" + w("rule1") + "\n<gold>2. <white>" + w("rule2") + "\n<gold>3. <white>" + w("rule3"))]),
      thing(13, "player_head", "<aqua>" + w("profile"), ["<gray>%player_name%", "<gray>Ping: %player_ping% ms"], null, { head: "%player_name%" }),
      thing(15, "paper", "<blue>Discord", ["<gray>" + w("discordTip")], [say("<blue>Discord: <white><click:open_url:'https://discord.gg/example'>discord.gg/example")]),
      thing(17, "bell, gold_ingot", "<yellow>" + w("staff"), ["<gray>" + w("staffTip")], [say("<gold>" + w("needsHelp"), "permission:network.staff"), say("<green>" + w("told"))])]),
    menu("sure", w("areYouSure"), 3, [thing(12, "lime_concrete, lime_wool", "<green><b>" + w("agreed"), null, [{ type: "player_command", command: "warp pvp" }]), thing(14, "paper", "<white>" + w("pvp"), ["<gray>" + w("pvpTip")]), thing(16, "red_concrete, red_wool", "<red><b>" + w("refused"), null, [say("<gray>" + w("stays"))])]),
    menu("ranks", w("ranks"), 4, [["iron_ingot", "white", "Member"], ["gold_ingot", "gold", "VIP"], ["diamond", "aqua", "MVP"], ["nether_star", "light_purple", "Legend"]].map(function (one, nth) {
      return thing(11 + nth * 2, one[0], "<" + one[1] + "><b>" + one[2], ["<gray>/hub", "<gray>/fly"].slice(0, nth + 1), [say("<" + one[1] + ">" + one[2] + " <gray>store.example.com")], nth === 3 ? { glint: true } : {});
    }).concat([edge("black_stained_glass_pane")])),
    menu("daily", w("daily"), 1, [thing(5, "chest", "<gold><b>" + w("take"), ["<gray>" + w("onceADay")], [{ type: "player_command", command: "daily" }], { glint: true })]),
    menu("empty", w("newMenu"), 3, [])
  ];
  if (kind === "dialog") return [
    dialog("report", "<gold><b>" + w("report"), [{ text: w("reportText") }, { field: "what", label: w("reportWhat"), long: 100 }, { range: "urgent", label: w("reportUrgent"), from: 1, to: 5, start: 3 }, { "switch": "tell", label: w("reportTell"), on: true },
      { button: "<green>" + w("send"), actions: [say("<gold>%player_name%<gray> (%server_name%, %urgent%/5): <white>%what%", "permission:network.staff"), say("<green>" + w("thanks"))] }, { button: w("cancel") }]),
    dialog("rules", "<gold><b>" + w("rules"), [{ text: w("rulesText") }, { text: "<yellow>1. <white>" + w("rule1") }, { text: "<yellow>2. <white>" + w("rule2") }, { text: "<yellow>3. <white>" + w("rule3") }, { button: "<green>" + w("agree"), actions: [say("<green>" + w("haveFun"))] }, { button: "<red>" + w("leave"), actions: [{ type: "kick", message: w("mustAgree") }] }], true),
    dialog("sure", "<b>" + w("areYouSure"), [{ text: w("pvpText") }, { button: "<green>" + w("enter"), actions: [{ type: "player_command", command: "warp pvp" }] }, { button: w("stay") }]),
    dialog("servers", "<green><b>" + w("whereTo"), [{ text: w("online", { value: "%proxy_total_players%" }) }].concat(all.map(function (one) { return { button: one.label, actions: [go(one.name)] }; }))),
    dialog("news", "<aqua><b>" + w("news"), [{ text: "<gold>" + w("newsHead") }, { text: w("newsText") }, { button: "<aqua>" + w("newsGo"), actions: [go(all[0].name)] }, { button: w("later") }]),
    dialog("empty", w("newDialog"), [{ text: t("ui.menu.new.text") }, { button: w("done") }])
  ];
  return [
    bar("facts", "<gradient:#ffd54a:#ff7a18><b>MY NETWORK", ["", "<gray>" + w("hi") + " <white>%player_name%", "", "<gray>" + w("youAreOn") + ": <green>%server_name%", "<gray>" + w("network") + ": <aqua>%proxy_total_players%", "<gray>Ping: <yellow>%player_ping% ms", "", "<gold>play.example.com"]),
    bar("serverList", "<aqua><b>SERVER", all.slice(0, 10).map(function (one) { return "<gray>" + one.words + " <white>%proxy_server_online:" + one.name + "%"; })),
    bar("event", "<gradient:#ff5f6d:#ffc371><b>" + w("eventTitle"), ["", "<white>" + w("eventWhat"), "<gray>" + w("eventAt") + " <yellow>21:00", "<gray>" + w("eventNow") + " <white>%time%", "", "<gold>play.example.com"]),
    bar("small", "<white><b>%server_name%", ["<gray>%proxy_total_players% online", "<gray>%player_ping% ms"])
  ];
}
function screenBarLines() { // lines that are often wanted: [id, words, what is written]
  var w = function (key) { return t("ui.menu.line." + key); };
  return [["empty", w("empty"), ""], ["name", w("name"), "<gray>" + w("name") + ": <white>%player_name%"], ["server", w("server"), "<gray>" + w("server") + ": <green>%server_name%"], ["network", w("network"), "<gray>" + w("network") + ": <aqua>%proxy_total_players%"], ["ping", "Ping", "<gray>Ping: <yellow>%player_ping% ms"], // ids: looks only
    ["time", w("time"), "<gray>%time%"], ["played", w("played"), "<gray>" + w("played") + ": <white>%playtime%"], ["address", w("address"), "<gold>play.example.com"]];
}

// A small picture of one, from the same drawing as the big one
function screenPicture(kind, model) {
  var canvas = el("canvas", { "aria-hidden": "true" }), pen = canvas.getContext("2d"), wide, high, from, bar;
  if (kind === "menu") { wide = 176; high = 24 + model.rows * 18; from = [0, 0]; }
  else if (kind === "dialog") { wide = 320; high = 150; from = [53, 5]; }
  else { bar = gwSidebar(canvas.cloneNode().getContext("2d"), model); wide = 150; high = 84; from = [427 - wide, Math.floor(bar[1] + bar[3] / 2 - high / 2)]; }
  canvas.width = wide * 2; canvas.height = high * 2;
  pen.imageSmoothingEnabled = false;
  pen.setTransform(2, 0, 0, 2, -from[0] * 2, -from[1] * 2);
  if (kind === "menu") gwChest(pen, model, 0, 0, true);
  else {
    pen.fillStyle = kind === "dialog" ? "#1a2029" : "#7f97b8"; pen.fillRect(0, -240, 427, 720);
    if (kind === "dialog") gwDialog(pen, model); else gwSidebar(pen, model);
  }
  return canvas;
}
