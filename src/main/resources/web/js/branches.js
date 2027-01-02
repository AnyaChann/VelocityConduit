"use strict";

// M43d: an action can hold lists of its own: its branches, or what it does in every turn. Each hangs beside
// the line under a head that says when it runs. And what every action can have: who it is for, and conditions of its own. Both are two
// quiet words in its form, a row once they say something, and a word at the end of its row.
// A list inside an action has a place like any other: its slot names the way to it, counted from 1 ("actions.2.branches.1.actions").

var SLOT_TURN = /\.(\d+)\.((?:(?:branches|items|parts)\.\d+\.)?[a-z_-]+)/g; // items of a menu and parts of a dialog can have actions, too
function slotOuter(slot) { return slot.split(".")[0]; }
function slotTurns(slot) { // the way down: [{ index, path }]
  var turns = [], match;
  SLOT_TURN.lastIndex = 0;
  while ((match = SLOT_TURN.exec(slot))) turns.push({ index: Number(match[1]) - 1, path: match[2] });
  return turns;
}
function partOf(item, path) { return ((item && item.parts) || []).filter(function (one) { return one.path === path; })[0] || null; }
function innerPlace(place, index, path) { return { part: place.part, slot: place.slot + "." + (index + 1) + "." + path }; }
function innerItems(items, slot) { return slotTurns(slot).reduce(function (list, turn) { var part = partOf(list[turn.index], turn.path); return (part && part.items) || []; }, items); }
function branchId(place, index, path) { return placeId(innerPlace(place, index, path), 0).replace(/-1$/, "-way"); }

// Whether what stands there runs for no player. Below "for_each" there always is one
function placeAlone(place) {
  if (place.player || tree.local || !animAlone()) return false;
  var list = itemsAt({ part: place.part, slot: slotOuter(place.slot) });
  return !slotTurns(place.slot).some(function (turn) {
    var item = list[turn.index], part = partOf(item, turn.path);
    list = (part && part.items) || [];
    return item && item.type === "for_each";
  });
}
function placeTypes(place) { var list = listAt(place); return (animAlone() && !placeAlone(place) && list.typesInside) || list.types || []; }

// ---- conditions in words
var offeredConditions = null; // what a preset came with: it is read while no definition is open
function placeConditions(place) {
  var open = state.detail || {}, form = (state.kind === "commands" ? open.form : open.trigger) || {}, all = form.conditionSchema || offeredConditions || {};
  return all[placeAlone(place) ? "proxy" : "player"] || { leaves: [], groups: [], maxDepth: 8 };
}
function conditionSays(raw, place, who) { // who: with the one it is about in front, as in a sentence
  var schema = placeConditions(place), list = Array.isArray(raw) && raw.length ? normaliseTriggerConditionTree(raw, schema) : null;
  return list && list.length ? conditionReader(who ? schema : Object.assign({}, schema, { subject: "" })).words(list) : "";
}
// The conditions of an action or a branch, edited as those of a trigger are. changed(tree, whole): whole is false while a value is
// being typed or still missing, so that the words follow and the draft waits
function conditionEditor(key, raw, place, changed) {
  var values = {};
  values[key] = JSON.parse(JSON.stringify(raw || []));
  var editor = createTriggerConditionEditor({ values: values, conditionSchema: { player: placeConditions(place) }, fieldSpecs: [] }, key);
  if (!editor) return null; // written by hand in a shape that only the YAML shows
  editor._unsaved = function () { return null; };
  editor.classList.add("is-inner");
  function now() { return JSON.parse(JSON.stringify(editor._conditionValue || [])); }
  editor._onCommit = function () { changed(now(), true); };
  editor.addEventListener("input", function () { changed(now(), false); });
  return editor;
}
function firstCondition(editor) { // the way to the first one stands open at once
  var add = editor.querySelector(".trigger-condition-actions > .way-add");
  if (add && !editor._conditionValue.length) add.click();
}

// ---- for whom
function whomKind(value) { var named = /^(server:|permission:|player:|%)/.exec(value); return named ? (named[1] === "%" ? "player:" : named[1]) : value; }
function whomWords(value) {
  var kind = whomKind(value || "player"), name = String(value || "").replace(/^(server|permission|player):/, "").trim();
  if (kind === "server:") return t("ui.whom.onServer", { name: name || "…" });
  if (kind === "permission:") return t("ui.whom.withPermission", { name: name || "…" });
  return kind === "player:" ? name || "…" : i18nLookup("ui.whom." + kind) || String(value);
}
// A choice, and the name that goes with some of them. The value stands in a field of its own, as it is written in the file
function whomControl(id, value, choices, named) {
  var input = el("input", { type: "hidden", id: id }), select = el("select", { id: id + "-who", "aria-label": t("ui.whom.title"), "data-no-recovery": "true" }), name = el("input", { type: "text", id: id + "-name", class: "mono", maxlength: "200", spellcheck: "false", autocomplete: "off", "data-no-recovery": "true" });
  var kinds = choices.concat(["server:", "permission:", "player:"]), kind = value ? whomKind(value) : choices[0];
  if (kinds.indexOf(kind) < 0) kinds.push(kind); // as it stands in the file
  kinds.forEach(function (one) { select.appendChild(el("option", { value: one, text: capitalFirst(i18nLookup("ui.whom." + one.replace(":", "Named")) || one) })); });
  select.value = kind;
  name.value = name.defaultValue = /:$/.test(kind) ? String(value).replace(/^(server|permission|player):\s*/, "") : "";
  var offers = valueChips(name, { live: "servers", id: function (part) { return id + "-" + part; } });
  function follow(event) {
    var asks = /:$/.test(select.value), what = name.value.trim();
    name.hidden = !asks;
    offers.hidden = select.value !== "server:";
    name.placeholder = asks ? t("ui.whom.name." + select.value.slice(0, -1)) : "";
    name.setAttribute("aria-label", name.placeholder);
    input.value = !asks ? select.value : !what ? "" : select.value === "player:" && what.charAt(0) === "%" ? what : select.value + what;
    if (event) { input.dispatchEvent(new Event("input", { bubbles: true })); drawBranches(); }
  }
  select.addEventListener("change", function (event) { follow(event); if (!name.hidden) name.focus(); });
  name.addEventListener("input", follow);
  follow();
  if (value) input.value = value; // as it was written, until it is changed
  input.defaultValue = input.value;
  return el("div", { class: "act-to" }, [select, name, input, named || null, offers]);
}

// ---- what a row says of an action that is not a text of its own
function rowSays(item, place) {
  if (isScreen(item.type)) return screenSays(item);
  var f = item.fields || {}, own = item.conditions || {}, words = [];
  if (item.type === "choose") return t("ui.branch.says.choose"); // ids: looks only
  if (item.type === "random") return t("ui.branch.says.random", { count: item.parts.length });
  if (item.type === "repeat") {
    if (f.times) words.push(/^\d+$/.test(f.times) ? tn("ui.branch.says.times", Number(f.times)) : t("ui.branch.says.timesOf", { times: f.times }));
    if (own["while"]) words.push(t("ui.branch.says.while", { conditions: conditionSays(own["while"], place, true) || "…" }));
    if (!words.length) words.push(t("ui.branch.says.forGood"));
    if (f.every) words.push(t("ui.branch.says.every", { every: f.every }));
  } else if (item.type === "for_each") {
    words.push(whomWords(f.players));
    if (own.matching) words.push(t("ui.branch.says.matching", { conditions: conditionSays(own.matching, { player: true }, false) || "…" }));
    if (f.every) words.push(t("ui.branch.says.apart", { every: f.every }));
  } else if (item.type === "wait_for") {
    words.push(conditionSays(own.until, place, true) || t("ui.branch.which"));
    if (f.within) words.push(t("ui.branch.says.within", { within: f.within }));
  }
  return words.join(", ");
}
// where a command runs, and what no other row has: said in front of its text
function rowWhere(item) { return item.type === "server_command" ? el("span", { class: "block-where", text: item.fields.server || t("ui.server.theirs") }) : null; }

// For whom, and only if: two quiet words at the end of a row, there only when they are set
function actChips(item, place, open) {
  var chips = [], only = (item.conditions || {})["if"], to = item.type !== "animation" && (item.fields || {}).to; // that one says it itself
  function chip(icon, words, name, field) {
    chips.push(el(open ? "button" : "span", { type: open ? "button" : null, class: "act-chip", title: name + ": " + words, "aria-label": open ? name + ": " + words : null, onclick: open ? function () { open(field); } : null }, [actIcon(icon), el("span", { text: words })]));
  }
  if (to) chip(whomKind(to) === "player:" ? "person" : "users", whomWords(to), t("ui.whom.title"), "to");
  if (only) chip("filter", conditionSays(only, place, false) || t("ui.way.conditions"), t("ui.branch.onlyIf"), "if");
  return chips.length ? el("span", { class: "act-chips" }, chips) : null;
}

// ---- the branches of an action
function isPiece(one) { return one.number > 0 && one.key !== "branches"; } // an item of a menu, or a button of a dialog
function branchKind(one) { return isPiece(one) ? "piece" : one.number ? (one.conditions === undefined ? "weight" : "if") : one.key; }
function branchShare(item, one) {
  function weight(part) { return part.number ? Math.max(0, Number(part.weight || 1)) || 0 : 0; }
  var all = item.parts.reduce(function (sum, part) { return sum + weight(part); }, 0);
  return all ? weight(one) / all : 0;
}
function shareWords(share) { var part = 100 * share; return new Intl.NumberFormat(I18N.locale, { maximumFractionDigits: part && part < 10 ? 1 : 0 }).format(part) + "%"; }
// The head of one: { key: its first word, says: what follows it }
function branchHead(item, one, place) {
  var kind = branchKind(one);
  if (kind === "if") return { key: t("ui.branch.if"), says: conditionSays(one.conditions, place, true), empty: Array.isArray(one.conditions) && one.conditions.length ? t("ui.way.conditions") : t("ui.branch.which") };
  if (kind === "weight") return { says: shareWords(branchShare(item, one)) };
  if (kind === "piece") return { key: t("ui.menu.clicked"), says: screenPieceName(item, one) };
  return { key: t(kind === "on_close" ? "ui.menu.closed" : kind === "else" ? "ui.branch.else" : kind === "otherwise" ? "ui.branch.late" : item.type === "for_each" ? "ui.branch.eachPlayer" : "ui.branch.each") };
}
function branchWords(item, one, place) {
  var head = branchHead(item, one, place), nodes = [];
  if (head.key) nodes.push(el("span", { class: "way-key", text: head.key }));
  if (head.says !== undefined) nodes.push(el("strong", { class: !head.says ? "is-empty" : branchKind(one) === "weight" ? "way-percent" : null, text: head.says || head.empty }));
  if (branchKind(one) === "weight") {
    var bar = el("span", {});
    bar.style.width = Math.round(100 * branchShare(item, one)) + "%";
    nodes.push(el("span", { class: "way-share", "aria-hidden": "true" }, [bar]));
  }
  return nodes;
}
function shownInside(place, index, path) { return !!tree.shown[place.part + "|" + place.slot + "." + (index + 1) + "." + path]; }

// What hangs below an action that has lists of its own, or null
function actWays(item, index, place) {
  if (!(item.parts || []).length) return null;
  var many = item.parts.filter(function (one) { return one.number && !isPiece(one); }).length, late = item.type === "wait_for" && !!(item.fields || {}).within; // ids: looks only
  var nodes = item.parts.map(function (one) {
    return one.there || one.number || one.key === "actions" || shownInside(place, index, one.path) ? actWay(item, index, place, one, many) : null;
  }).filter(Boolean), links = [];
  if (many) links.push(wayAdd(t("ui.branch.add"), function () {
    if (item.parts[0].conditions !== undefined) tree.opening = function () { openBranch(place, index, many); };
    mutate({ op: "branch", part: place.part, slot: place.slot, index: index, change: "add" });
  }));
  item.parts.forEach(function (one) {
    if (one.there || one.number || one.key === "actions" || shownInside(place, index, one.path) || one.key === "otherwise" && !late) return;
    links.push(wayAdd(t(one.key === "on_close" ? "ui.menu.closed" : one.key === "else" ? "ui.branch.else" : "ui.branch.late"), function () {
      var inner = innerPlace(place, index, one.path);
      tree.shown[inner.part + "|" + inner.slot] = true;
      tree.opening = function () { openAdd(inner); };
      drawTree();
    }));
  });
  if (links.length) nodes.push(el("div", { class: "ways-foot" }, links));
  return nodes.length ? el("div", { class: "ways", "data-kind": item.type }, nodes) : null;
}

function actWay(item, index, place, one, many) {
  var inner = innerPlace(place, index, one.path), items = one.items || [], head = branchHead(item, one, place), name = [head.key, head.says || head.empty].filter(Boolean).join(" "), at = one.number - 1;
  if (isPiece(one)) return wayNode({ // it is made with the rest of the window; what it does can be changed here, too
    id: branchId(place, index, one.path), words: branchWords(item, one, place), label: t("ui.way.edit", { line: name }), inside: items, body: actList(inner), shut: true,
    open: function () { openMaker(item.type, itemsAt(place), index, place, one.number); }
  });
  function run(change, delta) { mutate({ op: "branch", part: place.part, slot: place.slot, index: index, change: change, branch: at, delta: delta }); }
  function away() {
    if (one.number) run("remove");
    else if (one.there) mutate({ op: "branch", part: place.part, slot: place.slot, index: index, change: "drop", values: { list: one.key } });
    else { delete tree.shown[inner.part + "|" + inner.slot]; closeAct(); drawTree(); }
  }
  var remove = { icon: "trash", label: t("ui.way.remove", { line: name }), off: one.number > 0 && many < 2, run: function () {
    if (items.length) confirmDraftRemoval(t("ui.way.removeTitle", { line: name }), away); else away();
  } };
  return wayNode({
    id: branchId(place, index, one.path), words: branchWords(item, one, place), label: one.number ? t("ui.way.edit", { line: name }) : null, inside: items, body: actList(inner),
    open: one.number ? function () { var open = tree.at; if (open && open.branch === at && open.index === index && samePlace(open.place, place)) closeAct(true); else openBranch(place, index, at); } : null,
    tools: one.key === "actions" && !one.number ? [] : rowTools(branchId(place, index, one.path) + "-tools", t("ui.way.tools", { line: name }), (one.number ? [
      { icon: "up", label: t("ui.way.up", { line: name }), off: at === 0, run: function () { run("move", -1); } },
      { icon: "down", label: t("ui.way.down", { line: name }), off: at === many - 1, run: function () { run("move", 1); } },
      { icon: "copy", label: t("ui.way.copy", { line: name }), run: function () { run("copy"); } }
    ] : []).concat(remove))
  });
}

// ---- what a branch needs, or how often it is drawn, under its head
function branchHost(at) { return document.getElementById(branchId(at.place, at.index, "branches." + (at.branch + 1) + ".actions")); }
function openBranch(place, index, branch) {
  var item = itemsAt(place)[index], one = item && partOf(item, "branches." + (branch + 1) + ".actions"), inner;
  if (!one || !branchHost({ place: place, index: index, branch: branch })) return;
  closeAct();
  var at = tree.at = { place: place, index: index, branch: branch };
  if (branchKind(one) === "if") {
    inner = conditionEditor("branch-if", one.conditions, place, function (conditions, whole) {
      var node = whole ? null : branchHost(at), strong = node && node.querySelector(":scope > .way-head strong"), said = conditionSays(conditions, place, true);
      if (whole) saveBranch(at, { "if": conditions });
      else if (strong) { strong.textContent = said || t("ui.branch.which"); strong.classList.toggle("is-empty", !said); }
    });
  } else {
    var input = el("input", { type: "number", id: "branch-weight", min: "1", step: "1", "data-no-recovery": "true", "aria-describedby": "branch-weight-hint" });
    input.value = input.defaultValue = one.weight || "1";
    onCommit(input, function () { if (input.value.trim() && input.value !== input.defaultValue) { input.defaultValue = input.value; saveBranch(at, { weight: input.value.trim() }); } });
    inner = el("div", { class: "way-weight" }, [el("label", { for: "branch-weight", text: t("ui.fieldName.weight") }), input, el("span", { id: "branch-weight-hint", class: "muted small", text: t("ui.branch.weightHint") })]);
  }
  if (!lodge(el("div", { class: "way-set" }, [inner || el("p", { class: "muted small", text: t("ui.subcommandEditor.keptAsStoredNot", { key: fieldLabel("if") }) }),
    el("div", { class: "form-actions" }, [el("button", { type: "button", class: "link btn-sm way-done", text: t("ui.way.done"), onclick: function () { closeAct(true); } })])]))) return;
  decorateSelects(tree.at.inner.querySelectorAll("select"));
  if (branchKind(one) === "if") { if (inner) firstCondition(inner); }
  else { inner.querySelector("input").focus({ preventScroll: true }); inner.querySelector("input").select(); }
}
// It is saved as it is chosen, one after another. Only the words change: what stands open stays as it is
function saveBranch(at, values) {
  var name = state.detail.name, kind = state.kind, detailSeq = state.detailSeq, mine = tree, place = at.place;
  function isCurrent() { return tree === mine && detailSeq === state.detailSeq && treeHere(); }
  mine.saving = mine.saving.then(function () {
    return treePost(Object.assign({ op: "branch", slot: at.place.slot, index: at.index, change: "set", branch: at.branch, values: values }, at.place.part ? { part: at.place.part } : {}));
  }).then(function (resp) {
    if (mine.local) {
      if (tree === mine) { looseTake(resp); branchSaid(at); } else { mine.local.list = resp.list; mine.local.changed(resp.list); }
      return;
    }
    state.draft = resp.draft;
    if (isCurrent()) {
      takeLists(resp, at.place);
      branchSaid(at);
      drawBranches();
      drawActionPreview();
      renderFlow();
      showValidation(resp.validation, { definition: name, area: "Action form", place: place, actionIndex: at.index + 1 });
    }
    renderDraftPanel();
    hideReview();
  }).catch(function (error) { if (isCurrent()) formError(error, { definition: name, area: "Action form", place: place, actionIndex: at.index + 1 }); else if (error && error.status === 401) fail(error); });
  return mine.saving;
}
function branchSaid(at) {
  var item = itemsAt(at.place)[at.index];
  (item ? item.parts : []).forEach(function (one) {
    var node = one.number && document.getElementById(branchId(at.place, at.index, one.path)), words = node && node.querySelector(":scope > .way-head > .way-open");
    if (words) words.replaceChildren.apply(words, branchWords(item, one, at.place));
  });
}
// The lists of the definition as a change left them
function takeLists(resp, place) {
  if (resp.parts) tree.parts = resp.parts;
  var outer = slotOuter(place.slot);
  if (!resp.actions || place.part) return;
  if (outer === "actions") tree.alist = resp.actions;
  else if (tree.handlers) tree.handlers[outer] = resp.actions;
}

// ---- after a change the numbers are others: where what is open stands now. An address is the slot of a list, with the number of a
// row or a branch after it; null: it is gone
function renumbered(address, body, place) {
  var branches = body.op === "branch", what = branches ? body.change : body.op, from = (branches ? body.branch : body.index) + 1, base = place.slot + "." + (branches ? (body.index + 1) + ".branches." : "");
  if (["remove", "copy", "move"].indexOf(what) < 0 || address.indexOf(base) !== 0) return address;
  var rest = address.slice(base.length), digits = /^\d+/.exec(rest), number = digits ? Number(digits[0]) : 0, to = number;
  if (!number) return address;
  if (what === "remove") { if (number === from) return null; if (number > from) to--; }
  else if (what === "copy") { if (number > from) to++; }
  else {
    var goal = from + body.delta;
    if (number === from) to = goal; else if (number > from && number <= goal) to--; else if (number < from && number >= goal) to++;
  }
  return base + to + rest.slice(digits[0].length);
}
function renumberTree(body, place) {
  var at = tree.at, shown = Object.create(null);
  Object.keys(tree.shown).forEach(function (key) {
    var bar = key.indexOf("|"), part = key.slice(0, bar), now = part === place.part ? renumbered(key.slice(bar + 1), body, place) : key.slice(bar + 1);
    if (now !== null) shown[part + "|" + now] = true;
  });
  tree.shown = shown;
  if (!at || at.place.part !== place.part) return;
  var row = at.index === null ? "" : "." + (at.index + 1), now = renumbered(at.place.slot + row + (at.branch === undefined ? "" : ".branches." + (at.branch + 1)), body, place);
  if (now === null) { closeAct(); return; }
  if (at.branch !== undefined) { at.branch = Number(now.slice(now.lastIndexOf(".") + 1)) - 1; now = now.replace(/\.branches\.\d+$/, ""); }
  if (at.index !== null) { at.index = Number(now.slice(now.lastIndexOf(".") + 1)) - 1; now = now.slice(0, now.lastIndexOf(".")); }
  at.place = { part: at.place.part, slot: now };
}

// ---- in the form of an action: what it is set to besides its texts. Conditions, for whom, whether the next one waits
function isMoreSpec(spec) { return !!spec.common || spec.kind === "CONDITION_TREE" || isActionLists(spec); }
function isActionLists(spec) { return spec.kind === "ACTIONS" || spec.kind === "BRANCHES" || spec.kind === "PIECES"; }
var MORE_LOOKS = { to: ["users", "ui.whom.title"], "if": ["filter", "ui.branch.onlyIf"], wait: ["clock", "ui.fieldName.wait"], "while": ["filter", "ui.branch.while"] }; // ids: looks only
function moreLabel(spec) { return MORE_LOOKS[spec.key] ? t(MORE_LOOKS[spec.key][1]) : fieldLabel(spec); }

// stored: { fields, conditions } of the action, or null for a new one
// changed(): told when something is chosen or taken away that no field of it says itself
function actMore(specs, stored, place, changed) {
  var rows = el("div", { class: "field-inputs" }), links = el("div", { class: "act-more-links" }), node = el("div", { class: "act-more" }, [rows, links]), alone = placeAlone(place);
  var values = Object.create(null), shown = Object.create(null), editors = Object.create(null), before;
  specs = specs.filter(function (spec) { return isMoreSpec(spec) && !isActionLists(spec); });
  function tall(spec) { return spec.kind === "CONDITION_TREE"; }
  function needs(spec) { return spec.required || spec.key === "to" && alone; } // where no player is in play it has to say for whom
  function set(from) {
    specs.forEach(function (spec) {
      var value = tall(spec) ? (from.conditions || {})[spec.key] : (from.fields || {})[spec.key];
      values[spec.key] = tall(spec) ? value || [] : str(value);
      shown[spec.key] = needs(spec) || !!values[spec.key].length;
    });
  }
  function takeAway(spec) {
    var button = iconButton("close", t("ui.branch.takeAway", { field: moreLabel(spec) }), false, function () { shown[spec.key] = false; values[spec.key] = tall(spec) ? [] : ""; slideBox(rows, draw); var link = links.querySelector("[data-more='" + spec.key + "']"); if (link) link.focus({ preventScroll: true }); changed(); });
    button.classList.add("act-off");
    return button;
  }
  function draw() {
    rows.textContent = ""; links.textContent = ""; editors = Object.create(null);
    specs.forEach(function (spec) {
      var id = actionFieldId(spec.key), look = MORE_LOOKS[spec.key] || ["filter"];
      if (!shown[spec.key]) {
        links.appendChild(el("button", { type: "button", class: "link act-more-link", "data-more": spec.key, title: capitalFirst(tx(spec.help) || ""), onclick: function () { show(spec.key); } }, [actIcon(look[0]), el("span", { text: moreLabel(spec) })]));
        return;
      }
      var control;
      if (tall(spec)) {
        // the players of a "for each" are asked one by one
        var editor = conditionEditor("act-" + spec.key, values[spec.key], spec.key === "matching" ? { player: true } : place, function (conditions, whole) { values[spec.key] = conditions; if (whole) changed(); });
        editors[spec.key] = editor;
        control = el("div", { class: "field-control act-if" }, [editor || el("p", { class: "muted small", text: t("ui.subcommandEditor.keptAsStoredNot", { key: moreLabel(spec) }) }), needs(spec) || !editor ? null : takeAway(spec)]);
      } else if (spec.suggest === "recipients") {
        control = el("div", { class: "field-control" }, [whomControl(id, values[spec.key], alone ? ["everyone"] : (spec.options || []).map(function (option) { return option.value; }), needs(spec) ? null : takeAway(spec))]);
      } else {
        control = el("div", { class: "field-control act-plain" }, withTextTools(spec, createFieldControl(spec, { id: id, type: "text", placeholder: fieldPlaceholder(spec) }, values[spec.key]), function () { return textPlaceHere(formState.place); }).concat(needs(spec) ? null : takeAway(spec), fieldHint(spec)));
      }
      rows.appendChild(el(tall(spec) ? "span" : "label", { class: (tall(spec) ? "act-if-label" : "") + (spec.required ? " required" : ""), for: tall(spec) ? null : spec.suggest === "recipients" ? id + "-who-control" : id, title: spec.key }, tall(spec) ? [el("span", { class: "way-dot", "aria-hidden": "true" }), el("span", { text: moreLabel(spec) })] : [document.createTextNode(moreLabel(spec))]));
      rows.appendChild(control);
      var input = tall(spec) ? null : control.querySelector("#" + id);
      if (input) { values[spec.key] = input.value; ["input", "change"].forEach(function (event) { input.addEventListener(event, function () { values[spec.key] = input.value; }); }); }
    });
    rows.hidden = !rows.children.length; links.hidden = !links.children.length;
    decorateSelects(rows.querySelectorAll("select"));
    drawBranches();
  }
  function show(key) {
    var spec = specs.filter(function (one) { return one.key === key; })[0], first;
    if (!spec) return;
    if (!shown[key]) { shown[key] = true; if (isBooleanSpec(spec)) { values[key] = "true"; changed(); } if (rows.hidden) { draw(); slideIn(rows); } else slideBox(rows, draw); }
    if (editors[key]) { if (values[key].length) first = editors[key].querySelector(".select-trigger, input"); else firstCondition(editors[key]); }
    else first = document.getElementById(actionFieldId(key) + "-who-control") || document.getElementById(actionFieldId(key) + "-control") || actionControl(key);
    if (first) first.focus({ preventScroll: true });
  }
  function read(blanks) { // as they are sent; blanks: what is empty leaves the action
    var out = {};
    specs.forEach(function (spec) {
      if (tall(spec) && shown[spec.key] && !editors[spec.key]) return; // only the YAML shows it, and there it stays
      var value = shown[spec.key] ? values[spec.key] : "";
      if (value.length) out[spec.key] = value; else if (blanks) out[spec.key] = tall(spec) ? [] : "";
    });
    return out;
  }
  set(stored || {});
  draw();
  before = JSON.stringify(read(true));
  return {
    node: node, show: show, read: read,
    begin: function () { var spec = specs.filter(needs)[0]; if (spec) show(spec.key); },
    changed: function () { return JSON.stringify(read(true)) !== before; },
    kept: function () { before = JSON.stringify(read(true)); },
    take: function (typed) { // what was typed for another kind, or before the page was drawn again
      specs.forEach(function (spec) { var value = (typed || {})[spec.key]; if (value !== undefined && Array.isArray(value) === tall(spec)) { values[spec.key] = value; shown[spec.key] = needs(spec) || value.length > 0; } });
      draw();
    },
    missing: function () { // the first that still needs a value: words, and where it is
      for (var i = 0; i < specs.length; i++) {
        var spec = specs[i], editor = editors[spec.key];
        if (tall(spec) && editor && (needs(spec) && !values[spec.key].length || !editor._isWhole())) {
          return { words: values[spec.key].length ? t("ui.branch.conditionMissing") : t("ui.updateActionFormValidity.required", { key: moreLabel(spec) }), at: Array.prototype.filter.call(editor.querySelectorAll("input"), function (input) { return !input.value.trim() && input.offsetHeight; })[0] || editor.querySelector(".select-trigger, .way-add") };
        }
        if (spec.suggest === "recipients" && shown[spec.key] && !values[spec.key]) return { words: t("ui.branch.nameMissing"), at: document.getElementById(actionFieldId(spec.key) + "-name") };
      }
      return null;
    }
  };
}

// ---- server_command: whether the server that is named can take it, said while it is typed
function serverSays() {
  var input = actionControl("server"), asked = 0, note = el("p", { class: "act-server", role: "status" });
  function tell(kind, words) { note.className = "act-server " + kind; note.textContent = words; drawBranches(); }
  function say() {
    var name = input.value.trim(), mine = ++asked;
    if (!name || name.indexOf("%") >= 0) { tell("is-any", t(name ? "ui.server.anyNamed" : "ui.server.any")); return; }
    tell("is-any", t("ui.server.asking", { server: name }));
    setTimeout(function () { // not while it is still being typed
      if (mine !== asked || !note.isConnected) return;
      api("/api/live/server?name=" + encodeURIComponent(name)).then(function (body) {
        if (mine !== asked) return;
        tell(body.state === "RAN" ? "is-ready" : "is-absent", body.state === "NO_SERVER" ? t("ui.server.unknown", { server: name }) : capitalFirst(diagText(body.text, body.message)));
      }).catch(function () { if (mine === asked) tell("is-any", ""); });
    }, 400);
  }
  input.closest(".field-control").appendChild(note);
  input.addEventListener("input", say);
  say();
}

// ---- the same lists where the page only tells of them
// Every action that does something by itself, one after another
function actLeaves(items) {
  return (items || []).reduce(function (all, item) { return all.concat(item.parts && item.parts.length ? item.parts.reduce(function (inner, one) { return inner.concat(actLeaves(one.items)); }, []) : [item]); }, []);
}
function branchTold(item, one, place) { var head = branchHead(item, one, place); return [head.key ? el("span", { class: "way-key", text: head.key }) : null, head.says !== undefined ? el("strong", { text: head.says || "…" }) : null].filter(Boolean); }
function toldParts(item) { return ((item && item.parts) || []).filter(function (one) { return one.there && (one.number || one.items.length); }); }
