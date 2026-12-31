"use strict";

// M43: choosing an action is one search with groups. It opens where the action is going to stand; what was chosen most in this
// browser comes first. Every kind of action has a drawn icon here, which stands wherever the action does.

var ACT_ICONS = {
  chat: ["M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"], title: ["M4 7V4h16v3", "M12 4v16", "M9 20h6"], actionbar: ["M3 4h18v16H3z", "M7 15h10"], bossbar: ["M3 4h18v16H3z", "M7 9h10"],
  motion: ["M9 7V5h12v2", "M15 5v14", "M3 12h7", "M5 16h5", "M3 8h2"], sound: ["M11 5 6 9H3v6h3l5 4Z", "M15.5 8.5a5 5 0 0 1 0 7", "M18.5 5.5a9 9 0 0 1 0 13"],
  megaphone: ["M3 11v3l14 5V6z", "M17 9a4 4 0 0 1 0 7", "M7 15.5V19a2 2 0 0 0 4 0v-2"], list: ["M9 6h12", "M9 12h12", "M9 18h12", "M4 6h.01", "M4 12h.01", "M4 18h.01"],
  "package": ["M21 8 12 3 3 8v8l9 5 9-5z", "M3 8l9 5 9-5", "M12 13v8"], eraser: ["M7 21l-4.3-4.3a1 1 0 0 1 0-1.4l9.6-9.6a1 1 0 0 1 1.4 0l5.6 5.6a1 1 0 0 1 0 1.4L11 21", "M21 21H7", "M6 11l8 8"],
  shuffle: ["M16 3h5v5", "M4 20 21 3", "M21 16v5h-5", "M15 15l6 6", "M4 4l5 5"], logout: ["M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4", "M16 17l5-5-5-5", "M21 12H9"],
  outside: ["M15 3h6v6", "M10 14 21 3", "M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6"], clock: ["M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z", "M12 7v5l3 2"],
  variable: ["M8 4c-4 3-4 13 0 16", "M16 4c4 3 4 13 0 16", "M9.5 9.5l5 5", "M14.5 9.5l-5 5"], terminal: ["M4 17l6-5-6-5", "M12 19h8"],
  userchat: ["M10 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8Z", "M3 21v-2a4 4 0 0 1 4-4h4", "M15 14l3.5 3.5L15 21", "M20.5 21h.01"], bolt: ["M13 2 5 14h6l-1 8 9-12h-6z"],
  dice: ["M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Z", "M8 8h.01", "M16 8h.01", "M12 12h.01", "M8 16h.01", "M16 16h.01"],
  key: ["M8 21a5 5 0 1 0 0-10 5 5 0 0 0 0 10Z", "M11.5 12.5 21 3", "M17 7l3 3"], filter: ["M3 5h18l-7 8v6l-4-2v-4z"], tag: ["M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z"], names: ["M3 12V4a1 1 0 0 1 1-1h8l9 9-9 9z", "M7.5 7.5h.01"],
  mute: ["M11 5 6 9H3v6h3l5 4Z", "M22 9l-6 6", "M16 9l6 6"], link: ["M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71", "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"],
  wand: ["M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z", "M8 10h.01", "M12 10h.01", "M16 10h.01"],
  server: ["M4 3h16a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1Z", "M4 13h16a1 1 0 0 1 1 1v6a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-6a1 1 0 0 1 1-1Z", "M7 7h.01", "M7 17h.01"],
  serverplus: ["M4 3h16a1 1 0 0 1 1 1v6H3V4a1 1 0 0 1 1-1Z", "M3 10v10a1 1 0 0 0 1 1h7", "M7 6.5h.01", "M18 14v7", "M14.5 17.5h7"],
  serverminus: ["M4 3h16a1 1 0 0 1 1 1v6H3V4a1 1 0 0 1 1-1Z", "M3 10v10a1 1 0 0 0 1 1h7", "M7 6.5h.01", "M14.5 17.5h7"],
  branch: ["M6 3v12", "M18 9a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z", "M6 21a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z", "M18 9a9 9 0 0 1-9 9"], repeat: ["M17 2l4 4-4 4", "M3 11V9a3 3 0 0 1 3-3h15", "M7 22l-4-4 4-4", "M21 13v2a3 3 0 0 1-3 3H3"],
  users: ["M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2", "M9 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8Z", "M22 21v-2a4 4 0 0 0-3-3.87", "M16 3.13a4 4 0 0 1 0 7.75"],
  hourglass: ["M5 22h14", "M5 2h14", "M17 22v-4.2a2 2 0 0 0-.6-1.4L12 12l-4.4 4.4a2 2 0 0 0-.6 1.4V22", "M7 2v4.2a2 2 0 0 0 .6 1.4L12 12l4.4-4.4a2 2 0 0 0 .6-1.4V2"], stop: ["M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z", "M9 9h6v6H9z"],
  globe: ["M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z", "M3 12h18", "M12 3c5 5 5 13 0 18", "M12 3c-5 5-5 13 0 18"], cookie: ["M12 3a9 9 0 1 0 9 9 4 4 0 0 1-5-4 4 4 0 0 1-4-5", "M8.5 9.5h.01", "M8.5 15h.01", "M14 15.5h.01", "M12.5 11.5h.01"],
  filetext: ["M14 3H6a1 1 0 0 0-1 1v16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V8z", "M14 3v5h5", "M9 13h6", "M9 17h4"], plug: ["M12 22v-5", "M9 8V2", "M15 8V2", "M18 8v5a4 4 0 0 1-4 4h-4a4 4 0 0 1-4-4V8z"],
  person: ["M12 11a4 4 0 1 0 0-8 4 4 0 0 0 0 8Z", "M4 21v-2a4 4 0 0 1 4-4h8a4 4 0 0 1 4 4v2"],
  listing: ["M4 5h16a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1Z", "M6.5 9h3v3h-3z", "M13 9h5", "M13 12.5h5", "M6.5 15.5h11.5"], tick: ["M20 6 9 17l-5-5"], glass: ["M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14Z", "M20 20l-4-4"], close: ["M18 6 6 18", "M6 6l12 12"], plus: ["M12 5v14", "M5 12h14"]
};
function actIcon(name) {
  var svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  [["viewBox", "0 0 24 24"], ["width", 16], ["height", 16], ["fill", "none"], ["stroke", "currentColor"], ["stroke-width", 2], ["stroke-linecap", "round"], ["stroke-linejoin", "round"], ["aria-hidden", "true"], ["class", "act-i"]].forEach(function (one) { svg.setAttribute(one[0], one[1]); });
  (ACT_ICONS[name] || ACT_ICONS.tag).forEach(function (d) { var path = document.createElementNS("http://www.w3.org/2000/svg", "path"); path.setAttribute("d", d); svg.appendChild(path); });
  return svg;
}

// The groups of the search, in the order somebody looks for them. A kind another plugin added stands in a last group of its own.
var ACT_GROUPS = [
  ["show", { message: "chat", title: "title", actionbar: "actionbar", bossbar: "bossbar", sound: "sound", animation: "motion", broadcast: "megaphone", tablist: "list", resource_pack: "package", server_links: "link", suggestions: "wand", stop_sound: "mute", clear_title: "eraser", clear_bossbar: "eraser", clear_chat: "eraser", motd: "listing" }], // ids: looks only
  ["move", { connect: "shuffle", kick: "logout", transfer: "outside", add_server: "serverplus", remove_server: "serverminus" }],
  ["decide", { delay: "clock", choose: "branch", random: "dice", repeat: "repeat", for_each: "users", wait_for: "hourglass", stop: "stop" }], // ids: looks only
  ["remember", { set_var: "variable", set_global: "globe", set_cookie: "cookie", log: "filetext" }],
  ["tell", { server_command: "server", console_command: "terminal", player_command: "userchat", run_trigger: "bolt", run_random: "bolt", plugin_message: "plug" }]
];
function actTypeIcon(type) {
  for (var i = 0; i < ACT_GROUPS.length; i++) if (ACT_GROUPS[i][1][type]) return ACT_GROUPS[i][1][type];
  return "tag";
}
function actTypeAbout(type, info) { return type === "delay" ? t("ui.actionForm.waitHint") : info ? tx(info.description || "") : ""; }

// The kinds a list may hold: { groups, items } for the search
function actChoices(types, typeInfo) {
  var groups = [], items = [], known = Object.create(null);
  function add(type, group) {
    var info = typeInfo[type], about = actTypeAbout(type, info);
    known[type] = true;
    items.push({ id: type, group: group, icon: actTypeIcon(type), name: actionTypeWords(type, info), say: firstSentence(about).replace(/\.$/, ""), find: about + " " + (i18nLookup("ui.pick.find." + type) || "") });
  }
  ACT_GROUPS.forEach(function (group) {
    var own = Object.keys(group[1]).filter(function (type) { return types.indexOf(type) >= 0; });
    own.forEach(function (type) { add(type, group[0]); });
    if (own.length) groups.push([group[0], t("ui.pick.group." + group[0])]);
  });
  var others = types.filter(function (type) { return !known[type]; });
  others.forEach(function (type) { add(type, "other"); });
  if (others.length) groups.push(["other", t("ui.pick.group.other")]);
  return { groups: groups, items: items };
}

// What was chosen most in this browser stands first; before there is anything, what most begin with
var ACT_FIRST = ["message", "title", "sound", "delay", "connect", "actionbar"], ACT_CHOSEN = "vc-weditor-chosen-actions"; // ids: looks only
function actChosen() { try { return JSON.parse(localStorage.getItem(ACT_CHOSEN)) || {}; } catch (e) { return {}; } }
function actNoteChosen(type) {
  var chosen = actChosen();
  chosen[type] = Math.min(1e6, (Number(chosen[type]) || 0) + 1);
  try { localStorage.setItem(ACT_CHOSEN, JSON.stringify(chosen)); } catch (e) { /* kept nowhere then */ }
}
function actOften(items) {
  var chosen = actChosen(), ids = items.map(function (item) { return item.id; });
  var first = ids.filter(function (id) { return Number(chosen[id]) > 0; }).sort(function (a, b) { return chosen[b] - chosen[a]; });
  return first.concat(ACT_FIRST.filter(function (id) { return ids.indexOf(id) >= 0 && first.indexOf(id) < 0; })).slice(0, 6);
}

// A search. what: { label, groups: [[id, name]], items: [{ id, group, icon, name, say, find }], often: [ids], pick(item), close(), drawn() }
var pickCount = 0;
function pickSearch(what) {
  var id = "pick-" + (++pickCount), group = what.often && what.often.length ? "often" : what.groups[0][0], shown = [], at = 0;
  var input = el("input", { type: "text", class: "pick-input", placeholder: what.label, "aria-label": what.label, role: "combobox", "aria-expanded": "true", "aria-controls": id, "aria-autocomplete": "list", autocomplete: "off", spellcheck: "false", maxlength: "40", "data-no-recovery": "true" });
  var close = el("button", { type: "button", class: "pick-close", "aria-label": t("ui.pick.close"), title: t("ui.pick.close"), onclick: function () { what.close(); } }, [actIcon("close")]);
  var tabs = el("div", { class: "pick-groups", role: "group", "aria-label": what.label });
  var list = el("div", { class: "pick-items", id: id, role: "listbox", "aria-label": what.label });
  var none = el("p", { class: "pick-none", role: "status" });
  var node = el("div", { class: "pick" }, [el("div", { class: "pick-head" }, [el("span", { class: "pick-glass", "aria-hidden": "true" }, [actIcon("glass")]), input, close]), tabs, list, none]);

  (what.often && what.often.length ? [["often", t("ui.pick.often")]] : []).concat(what.groups).forEach(function (one) {
    tabs.appendChild(el("button", { type: "button", class: "pick-group", "data-group": one[0], text: one[1], onclick: function () { group = one[0]; empty(); draw(); if (!isCompactLayout()) input.focus({ preventScroll: true }); } }));
  });

  function empty() { input.value = ""; input.defaultValue = ""; at = 0; }
  function points(item, words) { // the lower the better; null: it is not what is meant
    var name = foldText(item.name), type = foldText(item.id), other = foldText(item.find + " " + item.say), sum = 0;
    for (var i = 0; i < words.length; i++) {
      var word = words[i], one = name.indexOf(word) === 0 ? 0 : (" " + name).indexOf(" " + word) >= 0 ? 1 : type.indexOf(word) >= 0 ? 2 : (" " + other).indexOf(" " + word) >= 0 ? 3 : name.indexOf(word) >= 0 ? 4 : null;
      if (one === null) return null;
      sum += one;
    }
    return words.join(" ") === name || words.join("_") === type ? -1 : sum; // its whole name: nothing is nearer
  }
  function draw() {
    var words = foldText(input.value).split(/\s+/).filter(Boolean);
    if (words.length) {
      shown = what.items.map(function (item, place) { return { item: item, place: place, points: points(item, words) }; }).filter(function (one) { return one.points !== null; })
        .sort(function (a, b) { return a.points - b.points || a.place - b.place; }).map(function (one) { return one.item; });
    } else if (group === "often") shown = what.often.map(function (one) { return what.items.filter(function (item) { return item.id === one; })[0]; }).filter(Boolean);
    else shown = what.items.filter(function (item) { return item.group === group; });
    at = Math.min(at, Math.max(0, shown.length - 1));
    Array.prototype.forEach.call(tabs.children, function (tab) {
      var on = !words.length && tab.getAttribute("data-group") === group;
      tab.classList.toggle("active", on); tab.setAttribute("aria-pressed", String(on));
    });
    list.textContent = "";
    shown.forEach(function (item, place) {
      list.appendChild(el("button", { type: "button", tabindex: "-1", role: "option", id: id + "-" + place, class: "pick-item", "aria-selected": "false", "data-id": item.id, onclick: function () { what.pick(item); } }, [
        el("span", { class: "pick-icon", "aria-hidden": "true" }, [actIcon(item.icon)]),
        el("span", { class: "pick-words" }, [el("span", { class: "pick-name", text: item.name }), item.say ? el("span", { class: "pick-say", title: item.say, text: item.say }) : null])
      ]));
    });
    none.textContent = shown.length ? "" : t("ui.pick.none");
    mark(at, true);
    if (what.drawn) what.drawn();
  }
  function mark(place, still) {
    at = place;
    Array.prototype.forEach.call(list.children, function (row, i) { row.classList.toggle("is-at", i === at); row.setAttribute("aria-selected", String(i === at)); });
    if (list.children[at]) { input.setAttribute("aria-activedescendant", id + "-" + at); if (!still) list.children[at].scrollIntoView({ block: "nearest" }); } else input.removeAttribute("aria-activedescendant");
  }
  function across() { var first = list.children[0], n = 1; while (first && list.children[n] && list.children[n].offsetTop === first.offsetTop) n++; return n; }

  list.addEventListener("pointermove", function (event) { var row = event.target.closest(".pick-item"), place = row ? Array.prototype.indexOf.call(list.children, row) : -1; if (place >= 0 && place !== at) mark(place, true); });
  input.addEventListener("input", function () { input.defaultValue = input.value; at = 0; draw(); });
  input.addEventListener("keydown", function (event) {
    if (event.isComposing) return;
    var step = { ArrowDown: across(), ArrowUp: -across(), ArrowRight: input.value ? 0 : 1, ArrowLeft: input.value ? 0 : -1 }[event.key];
    if (step) { event.preventDefault(); if (shown.length) mark(Math.max(0, Math.min(shown.length - 1, at + step))); }
    else if (event.key === "Enter") { event.preventDefault(); if (shown[at]) what.pick(shown[at]); }
    else if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); if (input.value) { empty(); draw(); } else what.close(); }
  });
  ["input", "change"].forEach(function (type) { node.addEventListener(type, function (event) { event.stopPropagation(); }); }); // nothing of it is kept
  draw();
  node.start = function () { input.focus({ preventScroll: true }); };
  return node;
}
