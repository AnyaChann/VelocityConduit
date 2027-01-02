"use strict";

// M43f: every item a menu can show, from the plugin's own table (GET /api/game/items), and the search for one. What a game knows depends
// on its version: each item says since when it exists, and an older game sees the next one that is named, or paper.
var gameItems = { versions: [], items: [], by: Object.create(null), asked: null };
function loadGameItems() {
  return gameItems.asked = gameItems.asked || api("/api/game/items").then(function (body) {
    gameItems.versions = Object.keys(body.versions).map(Number).sort(function (a, b) { return a - b; }).map(function (number) { return { number: number, name: body.versions[number] }; });
    gameItems.items = body.items.map(function (text) {
      var cut = text.split("@"), span = (cut[1] || "").split("-");
      return gameItems.by[cut[0]] = { id: cut[0], since: Number(span[0]) || 0, until: Number(span[1]) || 0 };
    });
  }).catch(function (error) { gameItems.asked = null; throw error; });
}
function gameVersion(number) { return (gameItems.versions.filter(function (one) { return one.number === number; })[0] || {}).name || ""; }
function itemName(id) { return String(id).split("_").map(function (one) { return one.charAt(0).toUpperCase() + one.slice(1); }).join(" "); }
function itemNames(text) { return String(text).split(",").map(function (one) { return one.trim().toLowerCase().replace(/^minecraft:/, ""); }).filter(Boolean); }
// The oldest game that sees one of them, as a number of its version; 0: every game does
function itemsSince(names) { return names.reduce(function (least, id) { var one = gameItems.by[id]; return one && !one.until ? Math.min(least, one.since) : least; }, Infinity); }

// The words people look for that are in no item's name, in their language: "kính=glass"
function itemWords(typed) {
  var known = Object.create(null);
  t("ui.menu.itemWords").split(",").forEach(function (pair) { var cut = pair.split("="); if (cut[1]) known[foldText(cut[0].trim())] = cut[1].trim(); });
  var text = foldText(typed.trim()).replace(/_/g, " ");
  Object.keys(known).sort(function (a, b) { return b.length - a.length; }).forEach(function (word) { text = (" " + text + " ").split(" " + word + " ").join(" " + known[word].replace(/ /g, "_") + " ").trim(); });
  return text.split(/\s+/).filter(Boolean);
}
// That the game's own pictures can be shown, for whoever can switch them on, until it is put away. leave(go): out of here first
var PICTURES_KEY = "vc.menu.pictures-known";
function picturesHint(leave) {
  var known = false;
  try { known = !!localStorage.getItem(PICTURES_KEY); } catch (closed) { /* then it is said each time */ }
  if (known || gamePicturesWanted() || !state.canEdit) return null;
  var node = el("p", { class: "mm-pictures" }, [el("span", { text: t("ui.menu.pictures.drawn") }), " ",
    el("button", { type: "button", id: "mm-pictures", class: "ln-more", title: t("configs.field.lookPicturesHelp"), text: t("ui.menu.pictures.show"), onclick: function () { leave(function () { openConfigField("editor.look.game-pictures"); }); } }),
    el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.menu.pictures.known"), title: t("ui.menu.pictures.known"), onclick: function () {
      try { localStorage.setItem(PICTURES_KEY, "1"); } catch (closed) { /* then only for this time */ }
      node.remove();
    } }, [explorerActionIcon("close")])]);
  return node;
}
var OLDEST_KEY = "vc.menu.oldest"; // the oldest game a menu is made for, as it was chosen last in this browser
function oldestGame() { try { return Number(localStorage.getItem(OLDEST_KEY)) || 0; } catch (closed) { return 0; } }

// how: { take(id), lift(event, id): pulled to a slot, back(): keep the one there is, below: only what games before this one know }
function itemChooser(how) {
  var node = el("div", { class: "mm-chooser" }), grid = el("div", { class: "mm-items" }), says = el("p", { class: "anim-hint mm-item-says", text: "\u00a0" }), shown = 0, found = [];
  var find = el("input", { type: "text", id: "mm-find", placeholder: t("ui.menu.find"), "aria-label": t("ui.menu.find"), autocomplete: "off", spellcheck: "false" });
  var oldest = el("select", { id: "mm-oldest", "aria-label": t("ui.menu.oldest") }), PAGE = 240;
  function tell(one) { says.textContent = itemName(one.id) + (one.until ? " · " + t("ui.menu.until", { version: gameVersion(one.until) }) : one.since ? " · " + t("ui.menu.since.short", { version: gameVersion(one.since) }) : ""); }
  function more() { // a few hundred at a time: all of them at once are slow on a phone
    found.slice(shown, shown + PAGE).forEach(function (one) {
      var button = el("button", { type: "button", class: "mm-pick", "data-item": one.id, "aria-label": itemName(one.id), title: itemName(one.id), onclick: function () { how.take(one.id); } }, [GameItems.icon(one.id)]);
      button.addEventListener("pointerenter", function () { tell(one); });
      button.addEventListener("focus", function () { tell(one); });
      if (how.lift) button.addEventListener("pointerdown", function (event) { if (!event.button) how.lift(event, one.id); });
      grid.appendChild(button);
    });
    shown = Math.min(found.length, shown + PAGE);
  }
  function list() {
    var words = itemWords(find.value), most = how.below ? how.below - 1 : Number(oldest.value) || 0;
    grid.textContent = ""; shown = 0;
    found = gameItems.items.filter(function (one) { return (!most || one.since <= most && !one.until) && words.every(function (word) { return one.id.indexOf(word) >= 0; }); });
    if (words.length) found = found.map(function (one, at) { var whole = words.join("_"); return [one.id === whole ? 0 : one.id.indexOf(words[0]) === 0 ? 1 : (" " + one.id.replace(/_/g, " ")).indexOf(" " + words[0]) >= 0 ? 2 : 3, at, one]; }).sort(function (a, b) { return a[0] - b[0] || a[1] - b[1]; }).map(function (one) { return one[2]; });
    more();
    says.textContent = found.length ? tn("ui.menu.found", found.length) : "\u00a0";
    if (!found.length && gameItems.items.length) grid.appendChild(el("p", { class: "mm-none", text: t("ui.menu.notFound") }));
  }
  var ends = new IntersectionObserver(function (seen) { if (seen.some(function (one) { return one.isIntersecting; }) && shown < found.length) more(); }, { rootMargin: "300px" });
  var end = el("div", { class: "mm-items-end" });
  ends.observe(end);
  find.addEventListener("input", list);
  find.addEventListener("keydown", function (event) {
    if (event.key !== "Enter") return;
    event.preventDefault();
    if (found[0]) how.take(found[0].id); else if (/^[a-z0-9_ :]+$/i.test(find.value.trim())) how.take(find.value.trim().toLowerCase().replace(/^minecraft:/, "").replace(/ +/g, "_")); // a game newer than the table
  });
  oldest.addEventListener("change", function () { try { localStorage.setItem(OLDEST_KEY, oldest.value); } catch (closed) { /* then it holds for this time */ } list(); });
  var back = how.back ? el("button", { type: "button", id: "mm-back", class: "link icon-btn", "aria-label": t("ui.menu.keepItem"), title: t("ui.menu.keepItem"), onclick: how.back }, [explorerActionIcon("close")]) : null;
  var which = how.below ? null : el("div", { class: "anim-row mm-oldest" }, [el("label", { for: "mm-oldest", text: t("ui.menu.oldest") }), oldest]);
  [el("div", { class: "mm-find" }, [explorerActionIcon("search"), find, back]), which, how.leave ? picturesHint(how.leave) : null, grid, end, says].forEach(function (one) { if (one) node.appendChild(one); });
  loadGameItems().then(function () {
    var now = oldestGame();
    oldest.appendChild(el("option", { value: "0", text: t("ui.menu.anyGame") }));
    // one for each version of the game that brought items, the newest first
    gameItems.versions.filter(function (one, at) { return !at || gameItems.items.some(function (item) { return item.since === one.number; }); }).reverse().forEach(function (one) { oldest.appendChild(el("option", { value: String(one.number), text: one.name, selected: one.number === now })); });
    if (oldest._selectUiSync) oldest._selectUiSync(); // it was drawn before there was anything to choose
    list();
  }, function (error) { grid.appendChild(el("p", { class: "mm-none", text: str(error && error.message, t("ui.error.unexpected")) })); });
  return { node: node, start: function () { if (window.matchMedia("(pointer: fine)").matches) find.focus({ preventScroll: true }); } };
}
