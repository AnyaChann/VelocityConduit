"use strict";

// M40d: More options. The form of a definition shows what the definition uses. A part that is optional and empty waits under
// one last stage, "More options", with a line that says when someone would want it; a press brings it out. Which parts are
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
  var lists = (Array.isArray(trigger.actionSlots) ? trigger.actionSlots : []).slice(1).filter(function (slot) { return !slot.required; }).map(function (slot) {
    var tab = document.getElementById("action-slot-tab-" + slot.key);
    var drawn = flowStore().actions[slot.key];
    return tab && {
      id: slot.key, name: tx(slot.label), why: partWhy(slot.key, slot.help), nodes: [tab],
      used: (drawn ? drawn.length > 0 : holdsValue(triggerFieldValue(trigger, slot.key))) || currentActionSlot() === slot.key,
      open: function () { tab.click(); }
    };
  }).filter(Boolean);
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

function optionalCommandParts(form) {
  var parts = [];
  (form.fields || []).forEach(function (spec) {
    var control = spec.required ? null : document.getElementById((spec.kind === "CONDITION_TREE" ? "trigger-field-" : "field-") + spec.key);
    var box = control && control.closest(".field-control");
    if (!box || spec.several) return; // which one first: it comes and goes with the list it is about (watchSeveral)
    parts.push({ id: spec.key, name: fieldLabel(spec), why: partWhy(spec.key, spec.help), nodes: [box, box.previousElementSibling], used: holdsValue(spec.value) || !!control.value,
      open: function () { var add = spec.kind === "CONDITION_TREE" && !holdsValue(spec.tree) && box.querySelector(".trigger-condition-actions .add-link"); if (add) add.click(); } });
  });
  var here = treeHere() && tree.parts, slots = commandSlots().filter(function (slot) { return readsSlot(state.detail.form, slot); });
  if (!here || here.ways) parts.push({ id: "usages", name: t("ui.way.others"), why: partWhy("usages", ""), nodes: [], waiting: !here, used: !!here && partHasUsages(""), open: function () { addUsage(""); } });
  slots.forEach(function (slot) {
    var node = document.getElementById("way-" + slot.key.replace(/_/g, "-"));
    parts.push({ id: slot.key, name: tx(slot.label), why: partWhy(slot.key, slot.help), nodes: node ? [node] : [], waiting: !here, used: !!node, open: function () { showHandler("", slot.key); } });
  });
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
  var tabs = document.getElementById("action-slot-tabs");
  if (tabs) {
    // One list of actions needs no tab to choose it by.
    var alone = tabs.querySelectorAll(".slot-tab:not(.in-more)").length < 2;
    tabs.classList.toggle("in-more", alone);
    document.getElementById("action-slot-help").classList.toggle("in-more", alone);
  }
  drawMoreStage(rail, away, shown.all);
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
    made.head.addEventListener("click", function () { storeChoice(MORE_OPEN_STORE, !stage.classList.contains("is-collapsed")); });
    rail.appendChild(stage);
  }
  if (stage.getAttribute("data-parts") === signature) return;
  stage.setAttribute("data-parts", signature);
  stageFill(stage, { detail: all ? t("ui.more.allShown") : away.map(function (part) { return part.name; }).join(" · ") });
  var body = stageParts(stage).body, held = body.contains(document.activeElement) ? document.activeElement.id : "";
  body.textContent = "";
  if (away.length) body.appendChild(el("ul", { class: "more-parts" }, away.map(function (part) {
    return el("li", null, [el("button", { type: "button", class: "more-part", id: "more-part-" + part.id, onclick: function () { bringOut(part.id); } }, [
      el("span", { class: "more-part-text" }, [el("span", { class: "more-part-name", text: part.name }), el("span", { class: "more-part-why", text: part.why })]),
      el("span", { class: "more-part-add" }, [explorerActionIcon("plus"), el("span", { text: t("ui.more.add") })])
    ])]);
  })));
  body.appendChild(el("div", { class: "more-all" }, [el("button", {
    type: "button", role: "switch", id: "more-all", class: "switch" + (all ? " on" : ""), "aria-checked": String(all), onclick: function () {
      storeChoice(ALL_PARTS_STORE, !all);
      shownParts().all = !all;
      renderFlow();
    }
  }, [el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })]), el("span", { class: "switch-label", text: t("ui.more.all") })])]));
  var again = held && document.getElementById(held);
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
  // a list of actions is brought out by its tab, which is what says where the page is now
  var control = place.matches("button") ? place : Array.prototype.filter.call(place.querySelectorAll("input, textarea, button:not(.stage-head), summary"), function (one) {
    return !one.disabled && !(one.matches("summary") && one.parentNode === place) && one.getClientRects().length > 0;
  })[0];
  place.scrollIntoView({ behavior: scrollBehavior(), block: "center" });
  if (control) control.focus({ preventScroll: true });
  flash(place);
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

function partIsAway(slotKey) {
  var tab = document.getElementById("action-slot-tab-" + slotKey);
  return !!tab && tab.classList.contains("in-more");
}
