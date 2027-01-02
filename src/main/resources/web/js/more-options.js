"use strict";

// M40d: More options. The form of a definition shows what the definition uses. A part that is optional and empty waits under
// one last stage, "More options": the same search as for an action, where each stands with a line that says when someone would want it; a press brings it out. Which parts are
// optional comes from the server's field specs and action lists, never from a list in this file.
//
// A part is never put away while it holds something: a value in the draft, text that was typed and not saved, an error or
// the focus. One that was brought out, or emptied by hand, stays until another definition is opened.
var ALL_PARTS_STORE = "vc-weditor-all-parts", MORE_OPEN_STORE = "vc-weditor-more-open";

function readChoice(key) { try { return localStorage.getItem(key) === "1"; } catch (e) { return false; } }
function storeChoice(key, on) { try { localStorage.setItem(key, on ? "1" : "0"); } catch (e) { /* kept for this page only */ } }

// The parts that have to stay for this visit, by id.
function shownParts() {
  var key = state.kind + ":" + (state.detail ? state.detail.name : "");
  if (!state.shownParts || state.shownParts.key !== key) state.shownParts = { key: key, ids: Object.create(null), all: readChoice(ALL_PARTS_STORE) };
  return state.shownParts;
}

function holdsValue(value) {
  return Array.isArray(value) ? value.length > 0 : !(value === undefined || value === null || value === false || value === "");
}

// When someone would want a part: its own sentence, else what the server says it is for (a type another plugin added).
function partWhy(key, help) {
  var type = state.kind === "commands" && state.detail && state.detail.form && state.detail.form.type;
  return (type && i18nLookup("ui.optionWhy." + type + "_" + String(key).replace(/-/g, "_"))) || i18nLookup("ui.optionWhy." + String(key).replace(/-/g, "_")) || capitalFirst(tx(String(help || "")).replace(/^optional:\s*/i, ""));
}

// The optional parts of the open definition: { id, name, why, nodes, used, open }. "open" makes a part ready to be filled in;
// "waiting" is one whose content is still on its way.
function optionalParts(d) {
  return state.kind === "triggers" ? (d.trigger ? optionalTriggerParts(d.trigger) : []) : (d.form ? optionalCommandParts(d.form) : []);
}

function optionalTriggerParts(trigger) {
  var specs = Array.isArray(trigger.fieldSpecs) ? trigger.fieldSpecs : [];
  var settings = [], after = null;
  function stored(own) { return own.some(function (spec) { return holdsValue(triggerFieldValue(trigger, spec.key)); }); }
  function applies(own) {
    return own.filter(function (spec) {
      var row = document.getElementById("trigger-field-" + spec.key);
      row = row && row.closest(".trigger-setting-field");
      return !!row && !row.classList.contains("hidden");
    });
  }
  Array.prototype.forEach.call(document.querySelectorAll("#trigger-settings .trigger-settings-advanced"), function (fold) {
    var own = specs.filter(function (spec) { return spec.advanced && spec.group === fold.getAttribute("data-flow-group"); });
    var here = applies(own)[0];
    if (!here || own.some(function (spec) { return spec.required; })) return;
    var part = {
      id: here.key, name: tx(here.group), why: partWhy(here.key, here.groupHelp), nodes: [fold], used: stored(own),
      open: function () { fold.open = true; }
    };
    // what limits a run comes first, then how often it may happen
    if (here.kind === "condition-tree") settings.unshift(part); else settings.push(part);
  });
  var lists = handlerParts();
  var stage = document.getElementById("stage-after");
  if (stage) {
    var following = specs.filter(function (spec) { return spec.placement === "after-actions"; });
    var first = applies(following)[0];
    after = {
      id: first ? first.key : "", name: t(STAGE_KINDS.after.kicker), why: first ? partWhy(first.key, first.help) : "", nodes: [stage],
      used: stored(following), open: function () { stageSetOpen(stage, true); }
    };
  }
  return settings.concat(lists, after || []);
}

// The lists that follow a failure stand under the actions, as branches (parts.js)
function handlerParts() {
  var here = treeHere() && (state.kind !== "commands" || tree.parts);
  return handlerSlots().filter(function (slot) { return state.kind !== "commands" || readsSlot(state.detail.form, slot); }).map(function (slot) {
    var node = document.getElementById(handlerId("", slot.key));
    return { id: slot.key, name: tx(slot.label), why: partWhy(slot.key, slot.help), nodes: node ? [node] : [], waiting: !here, used: !!node, open: function () { showHandler("", slot.key); } };
  });
}

function optionalCommandParts(form) {
  var parts = [];
  (form.fields || []).forEach(function (spec) {
    var control = spec.required ? null : document.getElementById((spec.kind === "CONDITION_TREE" ? "trigger-field-" : "field-") + spec.key);
    var box = control && control.closest(".field-control");
    if (!box || spec.several) return; // which one first: it comes and goes with the list it is about (watchSeveral)
    parts.push({ id: spec.key, name: fieldLabel(spec), why: partWhy(spec.key, spec.help), nodes: [box, box.previousElementSibling], used: holdsValue(spec.value) || !!control.value,
      open: function () { var add = spec.kind === "CONDITION_TREE" && !holdsValue(spec.tree) && box.querySelector(".trigger-condition-actions > .way-add"); if (add) add.click(); } });
  });
  var here = treeHere() && tree.parts;
  if (!here || here.ways) parts.push({ id: "usages", name: t("ui.way.others"), why: partWhy("usages", ""), nodes: [], waiting: !here, used: !!here && partHasUsages(""), open: function () { addUsage(""); } });
  parts = parts.concat(handlerParts());
  var stage = document.getElementById("sub-fold");
  if (stage && here && !here.ways && !partChildren("").length) stage.hidden = true; // a command that only blocks another has nothing below it
  else if (stage) {
    var subs = flowStore().subs;
    parts.push({
      id: "subcommands", name: t(STAGE_KINDS.subs.kicker), why: partWhy("subcommands", ""), nodes: [stage], waiting: !subs,
      used: !!subs && (subs.length > 0 || flowStore().subsOdd), open: function () { stageSetOpen(stage, true); }
    });
  }
  return parts;
}

// Whether something in a part still needs the person who is editing.
function partIsBusy(part) {
  var needed = "[data-unsaved-input='true'], .validation-error-target";
  return part.nodes.some(function (node) { return node.contains(document.activeElement) || node.matches(needed) || !!node.querySelector(needed); });
}

// Puts the empty parts away and draws the stage that lists them. Called whenever a part of the form was drawn; it changes
// only what is different, so the focus stays where it is.
function arrangeParts() {
  var rail = document.getElementById("stages");
  if (!rail || !state.detail || !rail.hasAttribute("data-drawn")) return;
  var shown = shownParts(), away = [];
  optionalParts(state.detail).forEach(function (part) {
    if (part.waiting) return;
    if (part.used || partIsBusy(part)) shown.ids[part.id] = true;
    // A part without an id has nothing to fill in here (no trigger follows one that runs for the whole proxy).
    var hide = !shown.ids[part.id] && !(shown.all && part.id);
    part.nodes.forEach(function (node) { node.classList.toggle("in-more", hide); });
    if (hide && part.id) away.push(part);
  });
  drawPartAdds(shown.all);
  drawMoreStage(rail, away, shown.all);
}

// Where every part is to be seen, the groups of settings that hold nothing do not take a row each: they stand in one line, as words to press
function drawPartAdds(all) {
  var settings = document.querySelector("#trigger-settings > .trigger-settings-editor"), line = document.getElementById("part-adds"), empty = [];
  if (!settings) return;
  if (all) optionalParts(state.detail).forEach(function (part) {
    var fold = part.nodes[0];
    if (!fold || !fold.matches(".trigger-settings-advanced")) return;
    var quiet = !shownParts().ids[part.id];
    fold.classList.toggle("in-more", quiet);
    if (quiet) empty.push(part);
  });
  var signature = I18N.locale + empty.map(function (part) { return part.id; }).join("|");
  if (!empty.length) { if (line) line.remove(); return; }
  if (line && line.getAttribute("data-parts") === signature) return;
  var made = el("div", { id: "part-adds", class: "part-adds", "data-parts": signature }, empty.map(function (part) {
    var add = wayAdd(part.name, function () { bringOut(part.id); });
    add.id = "part-add-" + part.id;
    add.title = part.why;
    return add;
  }));
  if (line) line.replaceWith(made); else settings.appendChild(made);
}

function drawMoreStage(rail, away, all) {
  var stage = document.getElementById("stage-more");
  var signature = [I18N.locale, all].concat(away.map(function (part) { return part.id; })).join("|");
  if (stage && !away.length && !all) { stage.remove(); return; }
  if (!away.length && !all) return;
  if (!stage) {
    var made = stageEl("more", { id: "stage-more" });
    stage = made.root;
    stageSetOpen(stage, readChoice(MORE_OPEN_STORE));
    made.head.appendChild(el("span", { class: "more-plus", "aria-hidden": "true" }));
    made.head.addEventListener("click", function () {
      var open = !stage.classList.contains("is-collapsed"), search = made.body.querySelector(".pick");
      storeChoice(MORE_OPEN_STORE, open);
      if (open && search) search.start();
      drawBranches();
    });
    rail.appendChild(stage);
  }
  if (stage.getAttribute("data-parts") === signature) return;
  stage.setAttribute("data-parts", signature);
  stageFill(stage, { detail: all ? t("ui.more.allShown") : away.map(function (part) { return part.name; }).join(" · ") });
  var parts = stageParts(stage), body = parts.body, inSearch = body.contains(document.activeElement) && document.activeElement.classList.contains("pick-input"), held = body.contains(document.activeElement) ? document.activeElement.id : "";
  body.textContent = "";
  if (away.length) body.appendChild(pickSearch({
    label: t("ui.pick.option"), groups: [], drawn: drawBranches,
    items: away.map(function (part) { return { id: part.id, icon: optionIcon(part.id), name: part.name, say: part.why, find: part.id.replace(/[-_]/g, " ") }; }),
    pick: function (item) { bringOut(item.id); },
    close: function () { slideBox(stage.querySelector(".stage-card"), function () { stageSetOpen(stage, false); }, { keep: function () { return [body]; } }); storeChoice(MORE_OPEN_STORE, false); parts.head.focus({ preventScroll: true }); drawBranches(); }
  }));
  body.appendChild(el("div", { class: "more-all" }, [el("button", {
    type: "button", role: "switch", id: "more-all", class: "switch" + (all ? " on" : ""), "aria-checked": String(all), onclick: function () {
      storeChoice(ALL_PARTS_STORE, !all);
      shownParts().all = !all;
      if (tree.alist) drawTree(); // the words under the actions
      renderFlow();
    }
  }, [el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })]), el("span", { class: "switch-label", text: t("ui.more.all") })])]));
  var again = inSearch ? body.querySelector(".pick-input") : held && document.getElementById(held);
  if (again) again.focus({ preventScroll: true });
}

function findPart(id) { return optionalParts(state.detail).filter(function (part) { return part.id === id; })[0]; }

// Someone asked for a part: it takes its place on the page, open, with the focus in its first control.
function bringOut(id) {
  var part = findPart(id);
  if (!part) return;
  shownParts().ids[id] = true;
  part.open();
  renderFlow();
  var place = part.nodes[0];
  if (!place) return; // it is drawn by now, with the focus in it
  var control = Array.prototype.filter.call(place.querySelectorAll("input, textarea, button:not(.stage-head), summary"), function (one) {
    return !one.disabled && !(one.matches("summary") && one.parentNode === place) && one.getClientRects().length > 0;
  })[0];
  place.scrollIntoView({ behavior: scrollBehavior(), block: "center" });
  if (control) control.focus({ preventScroll: true });
  flash(place);
  slideIn(place);
}

// A jump, an error or recovered text leads to a node: the part it is in comes out first.
function bringOutPartOf(node) {
  var away = node && node.closest ? node.closest(".in-more") : null;
  if (!away || !state.detail) return;
  optionalParts(state.detail).forEach(function (part) {
    if (part.nodes.indexOf(away) >= 0) shownParts().ids[part.id] = true;
  });
  renderFlow();
}
