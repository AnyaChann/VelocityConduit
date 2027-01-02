"use strict";

// M44d: how the list stands and what it shows, for a network of a thousand commands and a thousand triggers. It can stand by file, by
// what starts a trigger (the type of a command), or by the first word of the names, and show only what somebody has to look at. With
// many definitions one group is open at a time, so the list stays as long as the window. Ctrl+K goes straight to one (jump.js).
var ARRANGE_KEY = "velocityconduit:list-by", LIST_MANY = 200, LIST_FOUND = 100, ARRANGE_FACTS_MS = 60000;
var ARRANGE_WAYS = ["file", "kind", "word"];
// folds: what is open among what was found, which is not remembered. shown: how many they are; of too many only one group, lone, is open at first. facts: of the whole proxy
var arrange = { by: "file", only: "all", folds: Object.create(null), sifted: "", lone: null, shown: 0, words: Object.create(null), facts: null, at: 0, asking: null };
try { if (ARRANGE_WAYS.indexOf(localStorage.getItem(ARRANGE_KEY)) >= 0) arrange.by = localStorage.getItem(ARRANGE_KEY); } catch (notAllowed) { /* then by file */ }

// ---- which groups are open -----------------------------------------------------------------------------------------------
function listIsSifted() { return !!state.query || arrange.only !== "all"; }
function listIsLong() { return state.items.length > LIST_MANY; }
function listFolds() { return listIsSifted() ? arrange.folds : state.collapsedFiles; }
// What nobody has opened or closed: open, and in a long list closed
function listShutAtFirst(key) { return listIsSifted() ? arrange.shown > LIST_FOUND && key !== arrange.lone && key.indexOf(":folder:") < 0 : listIsLong() && (key.indexOf(":folder:") < 0 || state.files.length > LIST_MANY); }
function listIsShut(key) { var own = listFolds()[key]; return typeof own === "boolean" ? own : listShutAtFirst(key); }
function listShut(key, shut) { if (shut === listShutAtFirst(key)) delete listFolds()[key]; else listFolds()[key] = shut; }
// In a long list the one that is opened takes the place of the one that was open. A folder around it stays.
function listOpenAlone(key) {
  if (!listIsLong() || listIsSifted()) return;
  var folds = state.collapsedFiles, path = key.replace(/^[^:]*:[^:]*:/, "");
  Object.keys(folds).forEach(function (one) {
    if (folds[one] !== false || one.indexOf(state.kind + ":") !== 0) return;
    if (one.indexOf(":folder:") < 0 || path.indexOf(one.slice(one.indexOf(":folder:") + 8) + "/") !== 0) delete folds[one];
  });
}

// ---- in which group one stands -------------------------------------------------------------------------------------------
function arrangeWord(name) { return String(name).split(/[-_.:]/)[0].toLowerCase(); }
function arrangeGroup(item) {
  if (arrange.by === "kind") { var ids = typeIds(item.type); return ids.length ? typeShortName(ids[0]) : t(state.kind === "triggers" ? "ui.arrange.noEvent" : "ui.listItem.noType"); }
  var word = arrangeWord(item.name);
  return arrange.words[word] > 1 ? word : t("ui.arrange.otherNames");
}
function arrangeKey(group) { return state.kind + ":by-" + arrange.by + ":" + group; }
function arrangeGroups(items) { // [{ name, items }], what belongs to none of them at the end
  var groups = Object.create(null), last = [t("ui.arrange.otherNames"), t("ui.arrange.noEvent")];
  if (arrange.by === "word") {
    arrange.words = Object.create(null);
    state.items.forEach(function (item) { var word = arrangeWord(item.name); arrange.words[word] = (arrange.words[word] || 0) + 1; });
  }
  items.forEach(function (item) { var name = arrangeGroup(item); (groups[name] = groups[name] || []).push(item); });
  function byWord(a, b) { return a.localeCompare(b, I18N.locale, { numeric: true }); }
  return Object.keys(groups).sort(function (a, b) { return last.indexOf(a) - last.indexOf(b) || byWord(a, b); }).map(function (name) {
    return { name: name, items: groups[name].sort(function (a, b) { return byWord(a.name, b.name); }) };
  });
}

// ---- what it shows -------------------------------------------------------------------------------------------------------
function arrangeSet(list, what) { var out = Object.create(null); list.forEach(function (one) { if (!what || what(one)) out[one.name] = true; }); return out; }
// What the Overview says of all that is loaded: whom to look at, and what has run as far back as is known
function arrangeAsk(age) {
  if (arrange.facts && Date.now() - arrange.at < age) return Promise.resolve();
  return arrange.asking = arrange.asking || api("/api/overview?span=30d").then(function (facts) {
    arrange.facts = { since: facts.runs.since, now: facts.now, ran: arrangeSet(facts.runs.triggers), look: {
      commands: arrangeSet(facts.findings, function (one) { return one.kind === "commands"; }), triggers: arrangeSet(facts.findings, function (one) { return one.kind === "triggers"; })
    } };
    arrange.at = Date.now();
  }).finally(function () { arrange.asking = null; });
}
function arrangeHas(item, only) {
  var facts = arrange.facts;
  if (only === "off") return !item.enabled;
  if (only === "look") return !!facts && !!facts.look[state.kind][item.name];
  if (only === "quiet") return !!facts && state.kind === "triggers" && !!item.enabled && !facts.ran[item.name];
  return true;
}
function arrangeCount(only) { return (only === "look" || only === "quiet") && !arrange.facts ? null : state.items.filter(function (item) { return arrangeHas(item, only); }).length; }
// For renderList: the definitions that are shown. Whoever searches or sifts sees what was found, open as far as that is not too much.
function arrangeSift(items) {
  var sifted = [state.kind, state.query, arrange.only, arrange.by].join("\n");
  if (sifted !== arrange.sifted) { arrange.sifted = sifted; arrange.folds = Object.create(null); }
  arrange.lone = null;
  if (arrange.only !== "all") items = items.filter(function (item) { return arrangeHas(item, arrange.only); });
  arrange.shown = items.length;
  return items;
}

function arrangeOnly(only) {
  function show() {
    arrange.only = only;
    renderList(state.listBody);
    if (only === "all") revealSelectedInList(); else document.getElementById("list").scrollTop = 0;
    drawListTools();
  }
  if (only === "look" || only === "quiet") arrangeAsk(0).then(show, function (error) { toast(error && error.message ? error.message : t("ui.overview.failed"), "error"); });
  else show();
}
function arrangeBy(by) {
  arrange.by = by;
  try { localStorage.setItem(ARRANGE_KEY, by); } catch (notAllowed) { /* for this visit */ }
  renderList(state.listBody);
  if (state.selected) revealSelectedInList(); else document.getElementById("list").scrollTop = 0;
  drawListTools();
}
// Another kind has its own list, and nothing that runs by itself
function arrangeKind() { if (arrange.only !== "all") { arrange.only = "all"; drawListTools(); } }

// ---- its menu, beside the search -----------------------------------------------------------------------------------------
function arrangeItems() {
  var triggers = state.kind === "triggers", facts = arrange.facts;
  function by(id, icon, label) { return { icon: icon, label: t(label), checked: arrange.by === id, onSelect: function () { arrangeBy(id); } }; }
  function only(id, icon, label, help) {
    var count = arrangeCount(id);
    return { id: "list-only-" + id, icon: icon, label: t(label) + (count === null ? "" : " (" + formatNumber(count) + ")"), help: help, checked: arrange.only === id, onSelect: function () { arrangeOnly(id); } };
  }
  return [by("file", "file", "ui.arrange.byFile"), by("kind", triggers ? "trigger" : "command", triggers ? "ui.arrange.byEvent" : "ui.arrange.byType"), by("word", "copy", "ui.arrange.byWord"), "line",
    only("all", "grid", "ui.arrange.all"), only("look", "eye", "ui.arrange.look"), only("off", "pause", "ui.arrange.off"),
    triggers ? only("quiet", "clock", "ui.arrange.quiet", facts && facts.since ? t("ui.overview.since", { time: overviewWhen(Math.max(facts.since, facts.now - SPANS["30d"])) }) : null) : null];
}
function arrangeMenu() {
  var label = t("ui.arrange.menu"), face = [explorerActionIcon("filter")], menu = actionMenu("list-view", label, arrangeItems, true, face), button = menu.querySelector("button");
  button.className = "link list-tool is-sign list-view" + (arrange.by !== "file" || arrange.only !== "all" ? " is-on" : "");
  menu.classList.add("list-view-menu");
  // the numbers of what the proxy knows come a moment later, and are put into the open menu
  button.addEventListener("click", function () {
    arrangeAsk(ARRANGE_FACTS_MS).then(function () {
      arrangeItems().forEach(function (item) {
        var entry = item && item.id && document.getElementById(item.id), word = entry && entry.querySelector("span");
        if (word && word.firstChild) { word.firstChild.data = item.label; if (item.help && !word.querySelector("small")) word.appendChild(el("small", { text: item.help })); }
      });
    }, function () { /* then without them */ });
  });
  return menu;
}
// What is left out is said under the list, with the way back to all of it
function arrangeFoot(count, shown) {
  var words = { look: "ui.arrange.someLook", off: "ui.arrange.someOff", quiet: "ui.arrange.someQuiet" }[arrange.only];
  if (!words) return false;
  count.textContent = "";
  count.title = "";
  count.appendChild(el("button", { type: "button", id: "list-only-end", class: "list-only-end", title: t("ui.arrange.all"), onclick: function () { arrangeOnly("all"); } }, [el("span", { text: t(words, { count: shown }) }), explorerActionIcon("close")]));
  return true;
}
