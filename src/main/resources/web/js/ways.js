"use strict";

// M43: what a definition does, as a tree. A list of actions hangs on the line of the page; a command may have more of them: one for
// each way to type it, for each subcommand, and for when something fails (js/parts.js). Where an action stands is a place:
// { part, slot }: the part of a command as the server names it ("" is the definition itself, "home" a subcommand, "#2" its second
// usage) and which of its lists; one inside an action is named by the way to it (js/branches.js). One thing is open at a time: the search for a new action or the form of one. Every change goes to
// the draft, and the tree is drawn again from the answer; what stands open stays open, with what was typed in it.

var tree = freshTree("");
function freshTree(of) { return { of: of, alist: null, handlers: null, parts: null, at: null, panel: null, shown: Object.create(null), opening: null, sendTo: null, saving: Promise.resolve() }; }
function treeKey() { return state.detail ? state.kind + ":" + state.detail.name : ""; }
function treeHere() { return tree.of === treeKey() && !!tree.alist; } // whether what is open now has been drawn

function mainPlace() { return { part: "", slot: "actions" }; }
function samePlace(a, b) { return !!a && !!b && a.part === b.part && a.slot === b.slot; }
function partSlug(part) { return part.replace(/\//g, "--").replace("#", "-u"); }
function placeId(place, index) {
  var outer = slotOuter(place.slot), main = outer === "actions";
  var whose = place.part ? partSlug(place.part) + "-" : "";
  if (!main) whose += outer.replace(/_/g, "-") + "-";
  if (!place.part && main) whose = "";
  var inner = place.slot.replace(/^[^.]*\.?/, "").replace(/[._]/g, "-").replace(/(.)$/, "$1-");
  return (tree.local ? "loose" + looseDepth() + "-" : "") + "action-block-" + whose + inner + (index + 1); // a creator lies over the page, and both have rows
}
function treePart(part) {
  if (!tree.parts) return null;
  return part ? tree.parts.parts.filter(function (row) { return row.part === part; })[0] || null : tree.parts.own;
}
function itemsAt(place) {
  var outer = slotOuter(place.slot), first = !place.part && outer === "actions";
  if (outer !== place.slot) return innerItems(itemsAt({ part: place.part, slot: outer }), place.slot);
  if (first || state.kind !== "commands") return listAt(place).items || [];
  var row = treePart(place.part);
  return (row && (place.slot === "actions" ? row.items : row.handlers[place.slot])) || [];
}
// What the server says of a list of actions. A trigger has one for each way it can end; a command says in one what all of its lists may hold
function listAt(place) { return (tree.handlers && tree.handlers[slotOuter(place.slot)]) || tree.alist || {}; }
function actionSpecs(place) { return listAt(place).schemas || tree.alist.schemas || {}; }
function actionInfo(type) { return ((tree.alist && tree.alist.typeInfo) || {})[type]; }
function typeIcon(type) { return el("span", { class: "block-icon is-drawn", "aria-hidden": "true" }, [actIcon(actTypeIcon(type))]); }

// ---- the lists of actions
// What a row says of an action: a text as it reads, without its tags, and in code only what is typed as code
var ROW_CODES = { console_command: 1, player_command: 1, server_command: 1, sound: 1, stop_sound: 1, transfer: 1, set_var: 1, set_global: 1, set_cookie: 1, plugin_message: 1, resource_pack: 1, run_trigger: 1, run_random: 1, add_server: 1, remove_server: 1 };
function rowIsCode(type) { return !!ROW_CODES[type]; }
function rowWords(type, line) {
  if (rowIsCode(type) || line.indexOf("<") < 0 && line.indexOf("&") < 0 && line.indexOf("§") < 0) return line;
  return mcParseLines(line).map(function (one) { return one.map(function (part) { return part.t; }).join("").trim(); }).filter(Boolean).join(" / ") || line;
}

function actionEditor(alist) {
  var wrap = el("div", { class: "block-editor act-tree" }), items = alist.items || [];
  wrap.appendChild(el("h3", { text: t("ui.actions.heading", { label: t("ui.actions.title"), count: items.length }) }));
  wrap.appendChild(el("p", { id: "validation", class: "validation" }));
  (state.kind === "commands" ? commandWays() : actList(mainPlace()).concat(afterWays())).forEach(function (node) { if (node) wrap.appendChild(node); });
  return wrap;
}

// The actions of one place, and where the next one goes
function actList(place) {
  var items = itemsAt(place), lines = animListed(items), most = Number(listAt(place).maxActions) || 0, full = most > 0 && items.length >= most;
  var list = numberColumn(el("ol", { class: "blocks" }), items.length);
  items.forEach(function (item, i) { list.appendChild(actRow(items, i, place, lines[i], full)); });
  return [
    // the limit is mentioned only when it is near; far from it, it is noise
    most && !full && items.length >= Math.ceil(most * 0.8) ? el("p", { class: "muted small action-count", text: t("ui.actionEditor.count", { count: items.length, max: most }) }) : null,
    items.length ? list : null,
    full ? el("p", { class: "muted", role: "status", text: t("ui.actionEditor.limitReached", { count: items.length, max: most }) }) : null,
    actAdd(place, full)
  ];
}

// What moves, and what is a window of the game, is made in a creator of its own
function hasMaker(type) { return type === "animation" || isScreen(type); }
function openMaker(type, items, at, place, focus) { if (type === "animation") animOpen(items, at, null, place); else screenOpen(type, items, at, place, focus); }

function actRow(items, i, place, line, full) {
  var item = items[i], type = actionTypeWords(item.type, actionInfo(item.type)), moves = hasMaker(item.type);
  var says = rowSays(item, place), only = moves && (actionSpecs(place)[item.type] || []).some(function (spec) { return spec.key === "if"; });
  var row = el("li", { id: placeId(place, i), class: "block card effect-" + (item.effect || "other"), "data-action-type": item.type, tabindex: "-1" });
  function send(op, more) { mutate(Object.assign({ op: op, part: place.part, slot: place.slot, index: i }, more)); }
  row.appendChild(el("div", { class: "card-head" }, [stepBadge(i + 1, {}), el("button", {
    type: "button", class: "block-open", "aria-label": t("ui.actionEditor.editAction", { i: i + 1 }) + ": " + type, title: says ? type + ": " + says : actionHover(item, line),
    "aria-description": otherKeysWords(item.foreignFields), "aria-haspopup": moves ? "dialog" : null, "aria-expanded": moves ? null : "false",
    onclick: function () {
      if (moves) openMaker(item.type, items, i, place);
      else if (tree.at && samePlace(tree.at.place, place) && tree.at.index === i) closeAct(true);
      else openAction(place, i);
    }
  }, [typeIcon(item.type), el("span", { class: "block-type", text: type }), rowWhere(item), el("span", { class: "preview " + (!says && rowIsCode(item.type) ? "mono" : "is-words"), text: says || rowWords(item.type, line) }), otherKeysFlag(item.foreignFields)]),
    actChips(item, place, function (field) { openAction(place, i, false, field); })]));
  addRowTools(row, items.length, function () {
    return rowTools(placeId(place, i).replace("block", "menu"), t("ui.actionEditor.actionTools", { i: i + 1 }), [
      { icon: "up", label: t("ui.actionEditor.moveActionUp", { i: i + 1 }), off: i === 0, run: function () { send("move", { delta: -1 }); } },
      { icon: "down", label: t("ui.actionEditor.moveActionDown", { i: i + 1 }), off: i === items.length - 1, run: function () { send("move", { delta: 1 }); } },
      { icon: "copy", label: t("ui.actionEditor.copyAction", { i: i + 1 }), off: full, run: function () { send("copy"); } },
      { icon: "trash", label: t("ui.actionEditor.removeAction2", { i: i + 1 }), run: function () { confirmDraftRemoval(t("ui.actionEditor.removeAction", { i: i + 1 }), function () { send("remove"); }); } }
    ].concat(only && !(item.conditions || {})["if"] ? { icon: "filter", label: t("ui.branch.onlyIfTool"), short: t("ui.branch.onlyIf"), run: function () { openAction(place, i, false, "if"); } } : []));
  });
  var ways = actWays(item, i, place);
  if (ways) row.appendChild(ways);
  return row;
}

// ---- the branches: a head that says when, and under it what is done then
function wayFold(id) { return id.toLowerCase().replace(/[^a-z0-9-]/g, "-"); }
function wayIsOpen(id) { return !(state.openFolds && state.openFolds[wayFold(id)] === false); }
function waySetOpen(node, open) {
  state.openFolds = state.openFolds || Object.create(null);
  state.openFolds[wayFold(node.id)] = open;
  node.classList.toggle("is-folded", !open);
  var fold = node.querySelector(":scope > .way-head > .way-fold");
  fold.setAttribute("aria-expanded", String(open)); fold.title = t(open ? "ui.way.fold" : "ui.way.open"); fold.setAttribute("aria-label", fold.title);
}
// One: { id, part, words: [nodes], open(node): what a press on its words does, chips, tools, inside: the actions in it, body: [nodes] }
function wayNode(one) {
  var inside = one.inside || [], mini = inside.slice(0, 5).map(function (item) { return el("span", { class: "way-mini-icon", title: actionTypeWords(item.type, actionInfo(item.type)) }, [actIcon(actTypeIcon(item.type))]); });
  if (inside.length > 5) mini.push(el("span", { text: "+" + (inside.length - 5) }));
  var node = el("section", { class: "way", id: one.id, "data-part": one.part === undefined ? null : one.part });
  var fold = el("button", { type: "button", class: "way-fold", "aria-controls": one.id + "-body", onclick: function () {
    slideBox(node, function () { waySetOpen(node, node.classList.contains("is-folded")); }, { keep: function () { return [document.getElementById(one.id + "-body")]; } });
    drawBranches();
  } }, [explorerActionIcon("chevron")]);
  var words = el(one.open ? "button" : "span", { class: "way-open" + (one.open ? "" : " is-still"), type: one.open ? "button" : null, "aria-expanded": one.open ? "false" : null, "aria-label": one.label || null, onclick: one.open ? function () { one.open(node); } : null }, one.words);
  node.appendChild(el("div", { class: "way-head card-head" }, [el("span", { class: "way-dot", "aria-hidden": "true" }), words, fold,
    el("span", { class: "way-mini", "aria-hidden": "true" }, mini.length ? mini : [t("ui.way.nothing")]), one.chips || null].concat(one.tools || [])));
  node.appendChild(el("div", { class: "way-body", id: one.id + "-body" }, one.body.filter(Boolean)));
  waySetOpen(node, one.shut ? (state.openFolds || {})[wayFold(one.id)] === true : wayIsOpen(one.id));
  return node;
}
function wayAdd(words, run) { return withIcon(el("button", { type: "button", class: "link way-add", text: words, onclick: run }), "plus"); }

// ---- adding one: the search stands where the new one is going to be, and then its form does
function actAdd(place, full) {
  var plus = withIcon(el("button", { type: "button", class: "act-plus", "aria-expanded": "false", text: t("ui.actionForm.addAction") }), "plus");
  var host = el("div", { class: "act-add", id: placeId(place, 0).replace("block", "add").replace(/-1$/, ""), hidden: !!full }, [plus]);
  host._place = place;
  host._full = !!full;
  plus.addEventListener("click", function () { if (host.classList.contains("is-open")) closeAct(true); else openAdd(place); });
  return host;
}
function addHost(place) {
  return Array.prototype.filter.call(treeRoot().querySelectorAll(".act-add"), function (one) { return samePlace(one._place, place); })[0] || null;
}
function hostOf(at) { return at.branch !== undefined ? branchHost(at) : at.index === null ? addHost(at.place) : document.getElementById(placeId(at.place, at.index)); }

function openAdd(place) {
  var host = addHost(place);
  if (!host) return;
  closeAct();
  tree.at = { place: place, index: null };
  lodge(actionPick(place, function (type) {
    var specs = actionSpecs(place)[type] || [], next = itemsAt(place).length;
    if (hasMaker(type)) { closeAct(); openMaker(type, itemsAt(place), null, place); }
    else if (specs.some(function (spec) { return !isActionLists(spec) && (!spec.common || spec.key === "to" && placeAlone(place)); })) openForm(place, null, type);
    else { // there is nothing to fill in
      if (type === "choose") tree.opening = function () { openBranch(place, next, 0); };
      mutate({ op: "add", part: place.part, slot: place.slot, type: type, fields: {} });
    }
  }));
  tree.at.inner.start();
}
function actionPick(place, pick) {
  var all = actChoices(placeTypes(place), tree.alist.typeInfo || {});
  return pickSearch({ label: t("ui.pick.action"), groups: all.groups, items: all.items, often: pickOften("actions", all.items), drawn: drawBranches, close: function () { closeAct(true); }, pick: function (item) { pickNote("actions", item.id); pick(item.id); } });
}

// Puts what is open where it belongs: under the plus, or in the row of the action.
function lodge(inner) {
  var at = tree.at, host = at && hostOf(at), old = at && at.inner !== inner ? at.inner : null;
  if (!host) { if (old) old.remove(); tree.at = null; formState.select = null; return false; }
  if (!actInside(host)) slideBox(host, function () { lodgeIn(at, host, inner, old); });
  else { lodgeIn(at, host, inner, old); if (!old) slideIn(inner); }
  return true;
}
// Whether more of an action stands below what is open in it
function actInside(host) { return !!host.querySelector(":scope > .ways, :scope > .way-body"); }
function lodgeIn(at, host, inner, old) {
  if (old) old.remove();
  at.inner = inner;
  if (at.branch !== undefined) {
    host.classList.add("is-set-open");
    if (!wayIsOpen(host.id)) waySetOpen(host, true);
    host.querySelector(":scope > .way-head > .way-open").setAttribute("aria-expanded", "true");
    host.insertBefore(inner, host.querySelector(":scope > .way-body"));
    drawBranches();
    return;
  }
  var adding = at.index === null, form = inner.classList.contains("act-form"), opener = host.querySelector(adding ? ":scope > .act-plus" : ":scope > .card-head > .block-open");
  host.hidden = false;
  host.classList.toggle("is-open", adding && !form); host.classList.toggle("is-form", adding && form); host.classList.toggle("editing", !adding);
  if (!adding) host.setAttribute("aria-current", "true");
  opener.setAttribute("aria-expanded", "true");
  host.insertBefore(inner, host.querySelector(":scope > .ways"));
  drawBranches();
}
function closeAct(back) {
  if (pendingDraftWrites.action) { var write = pendingDraftWrites.action.run; cancelDraftWrite("action"); write(); }
  var at = tree.at, host = at && hostOf(at);
  tree.at = null; formState.select = null; formState.editIndex = null; formState.editType = null; formState.place = null; formState.more = null;
  if (!at) return;
  if (!host) { if (at.inner) at.inner.remove(); return; }
  if (!at.inner || actInside(host)) { if (at.inner) slideOut(at.inner); closeHost(at, host); }
  else slideBox(function () { return hostOf(at); }, function () { at.inner.remove(); closeHost(at, host); }, { gone: at.inner }); // what was sent closes in the row that is drawn with the answer
  if (back) host.querySelector(actOpener(at)).focus({ preventScroll: true });
  drawBranches();
}
function actOpener(at) { return at.branch !== undefined ? ":scope > .way-head > .way-open" : at.index === null ? ":scope > .act-plus" : ":scope > .card-head > .block-open"; }
function closeHost(at, host) {
  host.classList.remove("is-open", "is-form", "editing", "is-set-open"); host.removeAttribute("aria-current");
  if (host._full) host.hidden = true; // the list became full while this one was being written
  host.querySelector(actOpener(at)).setAttribute("aria-expanded", "false");
}

// ---- the form of one action, in its row or where it is added
// An action that is there already keeps what is changed in it, as every other field of a definition does (keepAction); a new one is
// put in with its button.
var formState = { editIndex: null, editType: null, select: null, currentSpecs: [], place: null, more: null, sent: null };

// quiet: a redraw or a restore opens it; it does not move the page or the focus. field: the one of its settings that is meant
function openAction(place, index, quiet, field) {
  var item = itemsAt(place)[index];
  if (!item || !document.getElementById(placeId(place, index))) return false;
  if (hasMaker(item.type) && !field) return false;
  closeAct();
  tree.at = { place: place, index: index };
  return openForm(place, index, item.type, item, null, quiet, field);
}

// stored: the action as it is now; typed: what was typed for another kind and goes over to this one
function openForm(place, index, type, stored, typed, quiet, field) {
  var schemas = actionSpecs(place), info = actionInfo(type), adding = index === null, words = actionTypeWords(type, info), specs = schemas[type], moves = hasMaker(type);
  if (!specs) {
    if (!quiet) toast(t("ui.fillForm.unknownActionTypeShowing", { type: type }), "error");
    specs = Object.keys((stored || {}).fields || {}).map(function (key) { return { key: key }; });
  }
  if (moves) specs = specs.filter(function (spec) { return spec.key === "if" || spec.key === "to" && isScreen(type); }); // the rest is set in the creator
  var submit = adding ? withIcon(el("button", { type: "button", class: "primary action-submit", text: t("ui.actionForm.addAction") }), "plus")
    : el("button", { type: "button", class: "link btn-sm action-submit", text: t("ui.way.done") });
  submit.addEventListener("click", function () {
    if (!adding) { if (keepAction(true)) closeAct(true); return; }
    if (!actionWhole(true)) return;
    clearToasts("validation");
    mutate({ op: "add", part: tree.at.place.part, slot: tree.at.place.slot, type: type, fields: Object.assign(collectFields(formState.currentSpecs, false), more.read(false)) });
  });
  var move = withIcon(el("button", { type: "button", id: "action-move", class: "link action-move", text: t("ui.animation.move"), title: t("ui.animation.moveTitle"), onclick: function () { // the way from a text that stands still to one that moves
    animOpen(itemsAt(place), adding ? null : tree.at.index, ANIM_FROM[type](collectFields(formState.currentSpecs, true)), place);
  } }), "motion");
  var select = el("input", { type: "hidden", id: "action-type", value: type }), more = actMore(specs, stored, place, actionChanged);
  var form = el("div", { class: "act-form" }, [
    adding ? el("div", { class: "act-head" }, [typeIcon(type), el("strong", { class: "form-title", text: words })]) : null, select,
    el("p", { class: "act-about" }, [el("span", { text: actTypeAbout(type, info) }), el("code", { class: "type-id", text: type }), info ? wikiReferenceLink("action-types", type) : null,
      moves ? null : el("button", { type: "button", class: "link act-again", text: t("ui.actionForm.another"), onclick: function () { pickAgain(tree.at.place); } })]),
    el("div", { id: "action-fields", class: "field-inputs" }), more.node, el("p", { id: "action-form-validation", class: "validation", role: "status" }),
    el("div", { class: "form-actions" }, [submit, adding ? button(t("ui.common.cancel"), false, function () { closeAct(true); }) : null, move])
  ]);
  if (!adding) { form.addEventListener("change", actionChanged); form.addEventListener("focusout", actionChanged); }
  if (!lodge(form)) return false;
  Object.assign(formState, { select: select, submit: submit, move: move, schemas: schemas, editIndex: index, editType: adding ? null : itemsAt(place)[index].type, items: itemsAt(place), place: place, stored: stored, more: more, sent: null });
  renderFieldInputs(specs, stored && stored.fields);
  if (!adding && !typed && stored) formState.sent = actionSays();
  if (typed) more.take(typed);
  if (type === "server_command") serverSays();
  typeIntoForm(typed && Object.keys(typed).reduce(function (values, key) { values[actionFieldId(key)] = typed[key]; return values; }, {}));
  drawBranches();
  if (typed && !adding) actionChanged(); // another kind of it: kept as soon as it is whole
  if (quiet) return true;
  if (field) { form.scrollIntoView({ block: "nearest", behavior: scrollBehavior() }); more.show(field); return true; }
  var first = form.querySelector("#action-fields input, #action-fields textarea, #action-fields .select-trigger");
  form.scrollIntoView({ block: "nearest", behavior: scrollBehavior() });
  if (first) first.focus({ preventScroll: true }); else more.begin();
  return true;
}

// ---- what is changed in an action goes into the draft, one change after another
function actionSays() { return JSON.stringify([formState.select.value, collectFields(formState.currentSpecs, true), formState.more.read(true)]); }
function actionEdited() { return !!(tree.at && tree.at.index !== null && tree.at.branch === undefined && formState.select); }
function actionChanged() { if (actionEdited()) deferDraftWrite("action", keepAction, 120); }
// Whether the form has all that the action needs; if not it says what is missing, and with `go` takes the person there
function actionWhole(go) {
  if (!updateActionFormValidity(formState.currentSpecs)) {
    var first = go && missingRequiredFields(formState.currentSpecs)[0], control = first && actionControl(first.key || first);
    if (control) control.focus({ preventScroll: true });
    return false;
  }
  var missing = formState.more.missing();
  if (!missing) return true;
  if (!go) return false; // somebody is still at it
  document.getElementById("action-form-validation").textContent = missing.words;
  if (missing.at) missing.at.focus({ preventScroll: true });
  return false;
}
// Answers whether the draft has, or is about to get, what the form says
function keepAction(go) {
  cancelDraftWrite("action");
  if (!actionEdited()) return true;
  var says = actionSays();
  if (says === formState.sent) return true;
  if (!actionWhole(go === true)) return false;
  formState.sent = says;
  saveAction(tree.at, formState.select.value, Object.assign(collectFields(formState.currentSpecs, true), formState.more.read(true)), says);
  return true;
}
function saveAction(at, type, fields, says) {
  var name = state.detail.name, kind = state.kind, detailSeq = state.detailSeq, mine = tree, place = at.place, form = at.inner, typed = [];
  Array.prototype.forEach.call(form.querySelectorAll("input, textarea, select"), function (control) { typed.push([control, control.value]); });
  function isCurrent() { return tree === mine && detailSeq === state.detailSeq && state.kind === kind && treeHere(); }
  function context() { return { definition: name, area: "Action form", place: place, actionIndex: at.index + 1 }; }
  clearToasts("validation");
  mine.saving = mine.saving.then(function () {
    return treePost(Object.assign({ op: "edit", slot: place.slot, index: at.index, type: type, fields: fields }, place.part ? { part: place.part } : {}));
  }).then(function (resp) {
    typed.forEach(function (one) { noteStored(one[0], one[1]); });
    if (mine.at === at && formState.select && formState.sent === says) formState.more.kept();
    if (mine.local) {
      if (tree === mine) { looseTake(resp); actionSaid(at, type); } else { mine.local.list = resp.list; mine.local.changed(resp.list); }
      return;
    }
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    if (isCurrent()) {
      takeLists(resp, place);
      actionSaid(at, type);
      drawActionPreview();
      if (state.detail && Array.isArray(tree.alist.items)) state.detail.actions = tree.alist.items;
      actionsCounted(tree.alist.items || []);
      renderLinks();
      showValidation(resp.validation, context());
    }
    renderDraftPanel();
    hideReview();
  }).catch(function (error) {
    if (mine.at === at && formState.select && formState.sent === says) formState.sent = null; // it is tried again with the next change, or with Done
    if (mine.local) {
      if (tree !== mine || !error) return;
      var words = document.getElementById("action-form-validation");
      if (error.status !== 401 && words && mine.local.host.contains(words)) { words.textContent = str(error.message, t("ui.error.unexpected")); return; }
    }
    if (isCurrent()) formError(error, context()); else if (error && error.status === 401) fail(error);
  });
  noteWrite(mine.saving);
  return mine.saving;
}
// What its row says, without touching the form in it. Another kind of action is another row
function actionSaid(at, type) {
  var row = document.getElementById(placeId(at.place, at.index)), items = itemsAt(at.place), item = items[at.index];
  if (!row || !item) return;
  if (row.getAttribute("data-action-type") !== item.type) { drawTree(); return; }
  var head = row.querySelector(":scope > .card-head"), held = head.contains(document.activeElement), open = head.querySelector(".block-open"), most = Number(listAt(at.place).maxActions) || 0;
  var next = rowReady(actRow(items, at.index, at.place, animListed(items)[at.index], most > 0 && items.length >= most)).querySelector(":scope > .card-head"), opener = next.querySelector(".block-open");
  ["aria-expanded", "aria-current"].forEach(function (name) { if (open.hasAttribute(name)) opener.setAttribute(name, open.getAttribute(name)); });
  ["class", "title", "aria-label", "aria-description"].forEach(function (name) { if (opener.hasAttribute(name)) open.setAttribute(name, opener.getAttribute(name)); else open.removeAttribute(name); });
  open.replaceChildren.apply(open, Array.from(opener.childNodes)); // the button itself stays: it may have the focus, or be pressed just now
  var chips = head.querySelector(":scope > .act-chips"), fresh = next.querySelector(":scope > .act-chips");
  if (chips && !(held && chips.contains(document.activeElement))) chips.remove();
  if (fresh && !head.querySelector(":scope > .act-chips")) open.parentNode.insertBefore(fresh, open.nextSibling);
  drawBranches();
}

// Another kind of action: what both kinds have keeps its text, so a line of the chat turned into an action bar is not typed again
function pickAgain(place) {
  var typed = Object.assign(collectFields(formState.currentSpecs, true), formState.more.read(true)), before = formState.select.value, index = tree.at.index;
  if (!lodge(actionPick(place, function (type) {
    if (type === "animation") {
      var from = ANIM_FROM[before] || (typed.message ? ANIM_FROM.actionbar : null); // what was typed already moves then
      closeAct();
      animOpen(itemsAt(place), index, from && Object.keys(typed).length ? from(typed) : null, place);
    } else if (isScreen(type)) { closeAct(); openMaker(type, itemsAt(place), index, place); }
    else openForm(place, index, type, index !== null && itemsAt(place)[index].type === type ? itemsAt(place)[index] : null, typed);
  }))) return;
  formState.select = null;
  tree.at.inner.start();
}

// Values by the id of their field, as somebody typed them
function typeIntoForm(values) {
  Object.keys(values || {}).forEach(function (id) {
    var input = document.getElementById(id);
    if (!input || input.value === values[id]) return;
    input.value = values[id];
    if (input._selectUiSync) input._selectUiSync();
    scheduleAutoGrow(input);
    syncUnsavedInputMarker(input);
  });
  updateActionFormValidity(formState.currentSpecs);
}

// The form as it is now, for a redraw of the whole definition. Null when none is open, or a new one has nothing in it yet.
function captureActionFormForRedraw() {
  if (!formState.select || !document.body.contains(formState.select) || !tree.at) return null;
  var values = {}, changed = false;
  Array.prototype.forEach.call(document.querySelectorAll(ACTION_FIELDS), function (input) { values[input.id] = input.value; if (input.getAttribute("data-unsaved-input") === "true") changed = true; });
  if (formState.more.changed()) changed = true;
  if (tree.at.index === null && !changed) return null;
  return { place: tree.at.place, index: tree.at.index, type: formState.select.value, values: values, more: formState.more.read(true) };
}
function restoreActionForm(carried) {
  if (!carried) return;
  var open = false;
  if (!carried.values) { if (itemsAt(carried.place)[carried.index]) openAction(carried.place, carried.index, true); return; } // only where it stood
  if (carried.index !== null) {
    open = openAction(carried.place, carried.index, true, hasMaker(carried.type) ? "if" : null);
    if (open && formState.select.value !== carried.type) openForm(carried.place, carried.index, carried.type, null, null, true);
  } else if (addHost(carried.place)) {
    tree.at = { place: carried.place, index: null };
    open = openForm(carried.place, null, carried.type, null, null, true);
  }
  if (open) { typeIntoForm(carried.values); formState.more.take(carried.more); }
}

// ---- loading and drawing
function loadActions() {
  if (!state.detail) return;
  if (tree.local) { for (var page = tree; page.local; page = page.local.outer) page.local.late = true; return; } // the page is drawn again when the creator is closed
  var kind = state.kind, name = state.detail.name, detailSeq = state.detailSeq, actionSeq = ++state.actionSeq;
  function isCurrentDetail() {
    return actionSeq === state.actionSeq && detailSeq === state.detailSeq && kind === state.kind && state.selected === name && state.detail && state.detail.name === name;
  }
  if (tree.of !== treeKey()) tree = freshTree(treeKey());
  var base = "/api/" + kind + "/" + encodeURIComponent(name), lists = kind !== "commands" || commandHas(state.detail, "action_list");
  Promise.all([apiOrPrefetched(base + "/actions"), kind === "commands" ? apiOrPrefetched(base + "/parts") : null]).then(function (both) {
    if (!isCurrentDetail()) return; // a tab or definition can change while it is on its way
    tree.alist = both[0].actions || { items: [] };
    tree.handlers = both[0].handlers || null;
    if (!lists) tree.alist.items = []; // it says only what may stand in the lists of its parts
    tree.parts = both[1] && both[1].parts;
    // A redraw of the same definition (a language switch, a reload) hands over what was typed in the action form.
    var carried = state.carriedActionForm || null;
    state.carriedActionForm = null;
    stillSlide(function () {
      if (tree.at) closeAct();
      drawTree();
      restoreActionForm(carried);
    });
    restoreValidationMarks();
    releaseDetailHeight();
    resumeFocus();
  }).catch(function (error) {
    if (!isCurrentDetail()) return;
    var host = document.getElementById("action-editor");
    if (host) host.inert = false;
    releaseDetailHeight();
    handle(error);
  });
}

// Draws every list again. What stands open is taken out before and put back after, so what was typed in it and the caret stay.
function drawTree() {
  var held = document.activeElement, inner = tree.at && tree.at.inner, panel = tree.panel && tree.panel.node, host = tree.local ? tree.local.host : document.getElementById("action-editor");
  function putBack() { if (inner) stillSlide(function () { lodge(inner); }); } // it was open before
  if (inner) inner.remove();
  if (panel) panel.remove();
  if (tree.local) {
    host.replaceChildren(el("div", { class: "act-tree" }, actList(mainPlace()).filter(Boolean)));
    putBack();
    if (held && held !== document.activeElement && inner && inner.contains(held)) held.focus({ preventScroll: true });
    var next = tree.opening;
    tree.opening = null;
    if (next) next();
    return;
  }
  if (host) { host.textContent = ""; host.appendChild(actionEditor(tree.alist)); host.inert = false; }
  if (state.kind === "commands") drawSubcommands();
  putBack();
  if (panel) lodgePanel();
  if (held && held !== document.activeElement && (inner && inner.contains(held) || panel && panel.contains(held))) held.focus({ preventScroll: true });
  drawActionPreview();
  if (state.detail && Array.isArray(tree.alist.items)) state.detail.actions = tree.alist.items;
  actionsCounted(tree.alist.items || []);
  var opening = tree.opening;
  tree.opening = null;
  if (opening) opening();
}
function drawActionPreview() {
  var host = document.getElementById("action-preview-content"); // the content only: #action-preview also holds the form of a command
  if (!host) return;
  host.textContent = "";
  host.appendChild(state.kind === "commands" ? commandPreview() : actionPreviewFromList(tree.alist));
}

// The headings above a list say how many there are.
function actionsCounted(items) {
  var fold = document.querySelector("#preview-fold > summary"), ways = state.kind === "commands" ? waysCount() : 0;
  if (fold) fold.textContent = ways > 1 ? t("ui.preview.title") + " · " + tn("ui.way.count", ways) : items.length ? t("ui.preview.titleSteps", { steps: tn("ui.count.step", items.length) }) : t("ui.preview.title");
  flowStore().actions = Object.keys(tree.handlers || {}).reduce(function (all, slot) { all[slot] = tree.handlers[slot].items; return all; }, { actions: items });
  renderFlow();
}

// The list is drawn again after every change, which drops keyboard focus; put it back where the person was working.
function focusAfterMutation(body, place) {
  var count = itemsAt(place).length, target = null, made = body.op === "add" ? itemsAt(place)[count - 1] : null;
  function row(i) { return rowReady(document.getElementById(placeId(place, i))); }
  function plus() { var host = addHost(place); return host && !host.hidden ? host.querySelector(".act-plus") : null; }
  if (body.op === "move") {
    var moved = row(body.index + body.delta), buttons = moved ? moved.querySelectorAll(".block-controls button") : [], at = body.delta < 0 ? 0 : 1;
    target = buttons[at] && !buttons[at].disabled ? buttons[at] : buttons[1 - at];
  } else if (body.op === "remove") target = count ? row(Math.min(body.index, count - 1)) : plus();
  else if (body.op === "copy") target = row(body.index + 1);
  else if (body.op === "add") { target = plus() || row(count - 1); var added = row(count - 1); if (added) flash(added.querySelector(".card-head"));
    var inside = made && (made.parts || []).length && addHost(innerPlace(place, count - 1, made.parts[0].path)); // now it is asked what it does
    if (inside) target = inside.querySelector(".act-plus");
  } else if (body.op === "branch") {
    var branch = body.change === "copy" ? body.branch + 1 : body.change === "move" ? body.branch + body.delta : body.branch, node = null;
    for (; body.change !== "drop" && branch >= 0 && !node; branch--) node = document.getElementById(branchId(place, body.index, "branches." + (branch + 1) + ".actions"));
    var tools = node && body.change === "move" ? node.querySelectorAll(":scope > .way-head > .block-controls button") : [], tool = body.delta < 0 ? 0 : 1;
    target = !node ? row(body.index) && row(body.index).querySelector(".block-open") : tools[tool] && !tools[tool].disabled ? tools[tool] : tools[1 - tool] || node.querySelector(":scope > .way-head > .way-open");
  }
  else if (typeof body.index === "number" && row(body.index)) target = row(body.index).querySelector(".block-open");
  if (target) target.focus({ preventScroll: body.op === "add" });
}

// One change to a list of actions: { op, part, slot, index, … }. asker: { kept(), failed(error) } for a dialog that asked for it
// and stays open until the draft has it
function mutate(body, asker) {
  if (tree.local) { looseMutate(body, asker); return; }
  if (!state.detail) { toast(t("ui.nestedMutate.selectDefinitionFirst"), "error"); return; }
  if (state.busy) { if (asker) asker.failed(null); return; }
  flushDraftWrites(); // conditions that were chosen a moment ago go first
  state.busy = true;
  state.actionSeq++;
  setBusy(true);
  var kind = state.kind, name = state.detail.name, detailSeq = state.detailSeq, place = { part: body.part || "", slot: body.slot || "actions" };
  if (!body.part) delete body.part;
  body.slot = place.slot;
  function isCurrent() { return detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name; }
  var context = { definition: name, area: "Action form", place: place, actionIndex: typeof body.index === "number" ? body.index + 1 : null };
  var mine = tree;
  mine.saving = mine.saving.then(function () { return api("/api/" + kind + "/" + encodeURIComponent(name) + "/actions", { method: "POST", body: body }); }).then(function (resp) {
    if (asker) asker.kept();
    // The change belongs to the definition it was made in, but its answer must not overwrite another one on the page.
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    if (isCurrent() && treeHere()) {
      takeLists(resp, place);
      settleOpen(body, place);
      var opens = !!tree.opening; // and has the focus then
      drawTree();
      if (!opens) focusAfterMutation(body, place);
      renderLinks();
      showValidation(resp.validation, context);
    }
    renderDraftPanel();
    hideReview();
  }).catch(function (error) {
    if (asker) { asker.failed(error); return; }
    if (isCurrent()) formError(error, context);
    else if (error && error.status === 401) fail(error);
  }).then(function () { state.busy = false; setBusy(false); });
}

// A form that was sent is done; one that is open for another action goes on in its row, wherever that is now.
function settleOpen(body, place) {
  var at = tree.at;
  if (at && at.branch === undefined && samePlace(at.place, place) && (body.op === "add" || body.op === "replace" || body.op === "edit")) closeAct();
  renumberTree(body, place);
  at = tree.at;
  if (!at || at.branch !== undefined) return;
  formState.editIndex = at.index;
  if (formState.select) formState.place = at.place;
}
