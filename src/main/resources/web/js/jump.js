"use strict";

// M44d: Ctrl+K, or the glass in the top bar: to any command, trigger, page, setting or article of the Wiki by a few letters of it.
var JUMP_SHOWN = 50, JUMP_LATELY = 6, JUMP_KEY = "velocityconduit:lately";
var jump = { at: 0, all: [], lately: [] };
try { jump.lately = JSON.parse(sessionStorage.getItem(JUMP_KEY) || "[]").filter(function (one) { return typeof one === "string"; }).slice(0, JUMP_LATELY); } catch (notAllowed) { /* then from now on */ }

function jumpKey(kind, name) { return kind + "/" + name; }
// What was opened last stands first
function jumpOpened(kind, name) {
  var key = jumpKey(kind, name);
  if (jump.lately[0] === key) return;
  jump.lately = [key].concat(jump.lately.filter(function (one) { return one !== key; })).slice(0, JUMP_LATELY);
  try { sessionStorage.setItem(JUMP_KEY, JSON.stringify(jump.lately)); } catch (notAllowed) { /* for this visit */ }
}

// ---- where one can go ----------------------------------------------------------------------------------------------------
function jumpDefinition(kind, one) {
  return { of: kind, name: one.name, fold: wikiFold(one.name), icon: kind === "triggers" ? "trigger" : "command", off: !one.enabled, side: typeIds(one.type).slice(0, 1).map(typeShortName).join(""),
    file: str(one.file, "").split(/[\\/]/).pop(), go: function () { jumpToDefinition(kind, one.name); } };
}
function jumpToDefinition(kind, name) { // from any page
  guardUnsaved(function () {
    if (state.backupsOpen) hideBackups();
    if (state.configsOpen) hideConfigs();
    if (state.aboutOpen) hideAbout();
    navigateToDefinition(kind, name);
  });
}
function jumpPages() {
  return Array.prototype.map.call(document.querySelectorAll(".nav-rail button"), function (button) {
    var name = button.textContent.trim();
    return { of: "page", name: name, fold: wikiFold(name), icon: button.querySelector("svg"), side: t("ui.jump.page"), go: function () { button.click(); } };
  });
}
function jumpSettings() {
  return CONFIG_FIELD_DEFS.map(function (field) {
    var name = t(field.label);
    return { of: "setting", name: name, fold: wikiFold(name + " " + field.key), icon: "form", side: t("nav.configs"), file: field.key, go: function () { openConfigField(field.key); } };
  });
}
function jumpArticles() {
  return (wiki.index ? wiki.index.pages : []).map(function (page) {
    var name = wikiPageTitle(page);
    return { of: "article", name: name, fold: wikiFold(name), icon: "book", side: t("nav.wiki"), go: function () { if (!state.helpOpen) showHelp(); openWikiPage(page.id); } };
  });
}
function jumpLoad() { // both kinds, asked for once a minute at the most, and the contents of the Wiki
  if (Date.now() - jump.at < 60000) return Promise.resolve();
  return Promise.all(["commands", "triggers"].map(function (kind) {
    return api("/api/" + kind + "?pageSize=200").then(function (first) { return fetchAllDefinitionPages("/api/" + kind, first); }).then(function (all) {
      return (all.items || []).filter(function (one) { return one && one.name; }).map(function (one) { return jumpDefinition(kind, one); });
    });
  }).concat(loadWikiIndex().catch(function () { return null; }))).then(function (got) { jump.all = got[0].concat(got[1]); jump.at = Date.now(); });
}

// How well it fits: each word has to be in it. The start of the name is best, then the start of a word of it; letters that are only in
// their order ("bwjo" for bedwars-join) come last. Of two that fit as well the shorter one is first.
function jumpFits(one, words) {
  var sum = 0, parts = one.fold.split(/[-_. ]/);
  for (var i = 0; i < words.length; i++) {
    var word = words[i], at = one.fold.indexOf(word), best = at === 0 ? 100 : at > 0 ? parts.some(function (part) { return part.indexOf(word) === 0; }) ? 70 : 40 : 0;
    if (!best && word.length > 1 && one.fold[0] === word[0]) {
      for (var c = 0, k = 0; c < one.fold.length && k < word.length; c++) if (one.fold[c] === word[k]) k++;
      if (k === word.length) best = 15;
    }
    if (!best) return 0;
    sum += best;
  }
  return sum - (one.of === "commands" || one.of === "triggers" ? 0 : 5) - Math.min(one.fold.length, 90) / 10;
}
// Its name, with what was typed in it
function jumpName(one, words) {
  var mark = [], out = el("span", { class: "jump-name" }), whole = one.name.length <= one.fold.length && wikiFold(one.name).length === one.name.length;
  if (whole) words.forEach(function (word) { var at = one.fold.indexOf(word); for (var i = 0; at >= 0 && i < word.length; i++) mark[at + i] = true; });
  for (var from = 0, i = 1; i <= one.name.length; i++) {
    if (i < one.name.length && !!mark[i] === !!mark[from]) continue;
    var run = one.name.slice(from, i);
    out.appendChild(mark[from] ? el("b", { text: run }) : document.createTextNode(run));
    from = i;
  }
  return out;
}

// { title, rows, total }: for what is typed, or what was opened lately and the pages
function jumpFind(typed) {
  var words = wikiFold(typed).split(/\s+/).filter(Boolean), commands = words.length && words[0][0] === "/"; // as it is typed in the game
  if (commands) { words[0] = words[0].slice(1); words = words.filter(Boolean); }
  if (!words.length && !commands) {
    var known = Object.create(null);
    jump.all.forEach(function (one) { known[jumpKey(one.of, one.name)] = one; });
    return { words: words, lately: jump.lately.map(function (key) { return known[key]; }).filter(Boolean), rest: jumpPages() };
  }
  var all = commands ? jump.all.filter(function (one) { return one.of === "commands"; }) : jump.all.concat(jumpPages(), jumpSettings(), jumpArticles());
  var found = all.map(function (one) { return { one: one, fit: words.length ? jumpFits(one, words) : 1 }; }).filter(function (got) { return got.fit > 0; });
  found.sort(function (a, b) { return b.fit - a.fit || byName(a.one, b.one); });
  return { words: words, lately: [], rest: found.slice(0, JUMP_SHOWN).map(function (got) { return got.one; }), total: found.length };
}

function openJump() {
  if (dialogIsOpen() || !state.session) return;
  closeOpenList();
  var before = document.activeElement, rows = [], at = 0, loading = true;
  var input = el("input", { type: "text", id: "jump-input", class: "jump-input", role: "combobox", "aria-expanded": "true", "aria-controls": "jump-list", "aria-autocomplete": "list", autocomplete: "off", autocapitalize: "off", spellcheck: "false", maxlength: "80", placeholder: t("ui.jump.placeholder"), "aria-label": t("ui.jump.title") });
  var list = el("ul", { id: "jump-list", class: "jump-list", role: "listbox", "aria-label": t("ui.jump.title") }), foot = el("p", { class: "jump-foot", role: "status" });
  var overlay = el("div", { class: "confirm-overlay jump-over" }, [el("div", { class: "jump", role: "dialog", "aria-modal": "true", "aria-label": t("ui.jump.title") }, [el("div", { class: "jump-head" }, [explorerActionIcon("search"), input]), list, foot])]);

  function close(back) {
    document.removeEventListener("keydown", keys, true);
    dropDialog(overlay);
    if (back && before && before.isConnected) before.focus({ preventScroll: true });
  }
  function go(one) { close(true); one.go(); }
  function pick(to) {
    at = to;
    Array.prototype.forEach.call(list.querySelectorAll("[role=option]"), function (row, place) {
      row.setAttribute("aria-selected", String(place === at));
      if (place === at) { row.scrollIntoView({ block: "nearest" }); input.setAttribute("aria-activedescendant", row.id); }
    });
    if (!rows.length) input.removeAttribute("aria-activedescendant");
  }
  function row(one, words) {
    var icon = typeof one.icon === "string" ? explorerActionIcon(one.icon) : one.icon.cloneNode(true), place = rows.push(one) - 1;
    return el("li", { id: "jump-" + place, role: "option", "aria-selected": "false", class: "jump-row" + (one.off ? " is-off" : ""), onclick: function () { go(one); } }, [icon, jumpName(one, words),
      el("span", { class: "jump-side", text: one.side + (one.off ? " · " + t("ui.listItem.off") : "") }), el("span", { class: "jump-side jump-file mono", text: one.file || "" })]);
  }
  function caption(words) { return el("li", { class: "jump-caption", role: "presentation", text: words }); }
  function fill() {
    var got = jumpFind(input.value);
    rows = [];
    list.textContent = "";
    if (got.lately.length) { list.appendChild(caption(t("ui.jump.lately"))); got.lately.forEach(function (one) { list.appendChild(row(one, got.words)); }); list.appendChild(caption(t("ui.jump.pages"))); }
    got.rest.forEach(function (one) { list.appendChild(row(one, got.words)); });
    if (!rows.length) list.appendChild(el("li", { class: "jump-caption", role: "presentation", text: t(loading ? "ui.jump.loading" : "ui.jump.nothing") }));
    foot.classList.toggle("is-hint", got.total === undefined);
    foot.textContent = got.total > JUMP_SHOWN ? t("ui.jump.first", { shown: JUMP_SHOWN, count: got.total }) : got.total === undefined ? t("ui.jump.hint") : t("ui.jump.found", { count: got.total });
    pick(0);
  }
  function keys(event) {
    if (!dialogHasKeys(overlay)) return;
    var step = { ArrowDown: 1, ArrowUp: -1, PageDown: 8, PageUp: -8 }[event.key];
    if (step && rows.length) { event.preventDefault(); pick(Math.abs(step) > 1 ? Math.max(0, Math.min(rows.length - 1, at + step)) : (at + step + rows.length) % rows.length); }
    else if (event.key === "Enter" && !event.isComposing) { event.preventDefault(); event.stopPropagation(); if (rows[at]) go(rows[at]); }
    else if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); close(true); }
    else if (event.key === "Tab") event.preventDefault(); // the field is all there is to stand in
  }
  input.addEventListener("input", fill);
  list.addEventListener("mousedown", function (event) { event.preventDefault(); }); // the field keeps the keyboard
  overlay.addEventListener("mousedown", function (event) { if (event.target === overlay) { event.preventDefault(); close(true); } });
  document.addEventListener("keydown", keys, true);
  pushDialog(overlay, function () { close(true); });
  fill();
  input.focus();
  jumpLoad().catch(function () { /* the pages are there all the same */ }).then(function () { loading = false; if (overlay.isConnected) fill(); });
}

document.addEventListener("keydown", function (event) {
  if (!(event.ctrlKey || event.metaKey) || event.shiftKey || event.altKey || String(event.key).toLowerCase() !== "k" || !state.session) return;
  event.preventDefault();
  openJump();
});
