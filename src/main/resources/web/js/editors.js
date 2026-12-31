"use strict";

// Editors: the console steps of a command, the lists a trigger has, the command form, and the fields of an action. The lists of
// actions themselves are drawn by ways.js, what stands below a command by parts.js.

// An "Add …" form behind one button. M36e: while it is open the form takes the button's place (style.css), and Cancel
// or a sent form brings the button back. The open state survives redraws, and the form opens by itself when it holds
// text the user typed but has not saved.
function addFold(id, label, form) {
  var summary = withIcon(el("summary", { class: "add-fold-summary", text: label }), "plus");
  var fold = el("details", { id: id, class: "add-fold" }, [summary, form]);
  if (state.openFolds && state.openFolds[id]) fold.open = true;
  var byHand = false;
  summary.addEventListener("click", function () { byHand = true; });
  fold.addEventListener("toggle", function () {
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds[id] = fold.open;
    // The button that had the focus is hidden now: the form's first control takes it.
    if (byHand && fold.open) {
      var first = form.querySelector("input:not([disabled]), textarea, .select-trigger");
      if (first) first.focus();
    }
    byHand = false;
  });
  return fold;
}

// The next drawing of the page shows the button of this fold again, not its form.
function foldAway(id) {
  state.openFolds = state.openFolds || Object.create(null);
  state.openFolds[id] = false;
}

function focusAddFold(id) {
  var summary = document.querySelector("#" + id + ":not([hidden]) > summary");
  if (summary) summary.focus({ preventScroll: true });
}

// Keys this kind of action, step or subcommand does not know: they stay in the file untouched. Said once, on hover, not
// as a line of its own. The flag is inside the button that opens the row, whose name is its label, so the button gets the
// sentence as its description.
function otherKeysWords(keys) { return keys && keys.length ? t("ui.actionEditor.kept", { foreignFields: keys.join(", ") }) : null; }
function otherKeysFlag(keys) {
  var words = otherKeysWords(keys);
  return words ? el("span", { class: "block-flag", title: words, text: t("ui.actionEditor.keptShort") }) : null;
}

// The tools at the end of a row: a button each on a wide page, one menu on a narrow one, so the row keeps its width for
// what it says (style.css shows one or the other). Each tool is { icon, label, off, run }: "up", "down", "copy" or
// "trash"; one that cannot apply here is a grey button and is left out of the menu.
function rowTools(menuId, label, tools) {
  var words = { up: t("ui.actionEditor.menuMoveUp"), down: t("ui.actionEditor.menuMoveDown"), copy: t("ui.actionEditor.menuCopy"), trash: t("ui.actionEditor.menuRemove") };
  return [
    el("div", { class: "block-controls", role: "toolbar", "aria-label": label }, tools.map(function (tool) {
      return iconButton(tool.icon, tool.label, !!tool.off, tool.run, tool.icon === "trash");
    })),
    el("div", { class: "block-menu" }, [actionMenu(menuId, label, tools.map(function (tool) {
      return tool.off ? null : { icon: tool.icon, label: tool.short || words[tool.icon], danger: tool.icon === "trash", onSelect: tool.run };
    }))])
  ];
}

// The tools are most of what a row is made of. A list can hold a thousand actions (an animation, frame by frame), and all
// their tools together would make the page slow to draw and to type in: in a long list a row gets its own when it comes on
// the screen, or when the keyboard reaches it.
var LONG_LIST = 150;
var rowsOnScreen = typeof IntersectionObserver === "function" ? new IntersectionObserver(function (entries) {
  entries.forEach(function (entry) { if (entry.isIntersecting) rowReady(entry.target); });
}, { rootMargin: "300px 0px", scrollMargin: "300px 0px" }) : null;

// make: gives the nodes that go to the end of the row's line.
function addRowTools(row, count, make) {
  var add = function () { make().forEach(function (node) { row.querySelector(".card-head").appendChild(node); }); };
  if (count <= LONG_LIST || !rowsOnScreen) { add(); return; }
  row._addTools = add;
  row.addEventListener("focusin", function () { rowReady(row); });
  rowsOnScreen.observe(row);
}
function rowReady(row) {
  if (!row || !row._addTools) return row;
  var add = row._addTools;
  row._addTools = null;
  rowsOnScreen.unobserve(row);
  add();
  return row;
}

// Asks before something leaves the draft. title: what is removed, as a question.
function confirmDraftRemoval(title, onConfirm) {
  showConfirmDialog({
    title: title, message: t("ui.stepEditor.removedFromDraftOnly"),
    confirmLabel: t("ui.stepEditor.remove"), danger: true, onConfirm: onConfirm
  });
}

// Settings save to the draft as soon as a value is committed (Enter, leaving the field, a click), so the page needs no
// Save button per field. A redraw after the save must not steal the caret from the field the user moved on to: it is found
// again by its id, a control without one by its place among those like it in the nearest part of the page that has an id (not
// among all controls: the page's own lists are put over the selects a moment later). The answer is false while that part is
// not drawn yet.
var CAN_FOCUS = "a[href], button, input, select, textarea, summary, [tabindex]";
function rememberFocus() {
  var detail = document.getElementById("detail"), active = document.activeElement;
  if (!detail || !active || active === detail || !detail.contains(active)) return function () { return true; };
  var id = active.id, looks = looksOf(active);
  function looksOf(node) { return [node.tagName, node.className, node.getAttribute("data-tool")].join(" "); }
  function alike(host) { return Array.prototype.filter.call(host.querySelectorAll(CAN_FOCUS), function (node) { return looksOf(node) === looks; }); }
  var part = active.parentNode.closest("[id]"), partId = part.id;
  var place = alike(part).indexOf(active);
  var start = null, end = null;
  try { start = active.selectionStart; end = active.selectionEnd; } catch (e) { /* not a text control */ }
  return function () {
    if (document.activeElement && document.activeElement !== document.body) return true; // someone has gone on meanwhile
    var next = id ? document.getElementById(id) : null;
    if (!next) {
      var again = document.getElementById(partId);
      next = again ? alike(again)[place] : null;
      if (!next) return false;
    }
    next.focus({ preventScroll: true });
    try { if (start !== null && typeof next.setSelectionRange === "function") next.setSelectionRange(start, end); } catch (e) { /* ignore */ }
    return true;
  };
}

// The lists of a definition are drawn a moment after the definition itself: focus that was in one of them comes back then.
function resumeFocus() {
  if (state.focusWaiting && state.focusWaiting()) state.focusWaiting = null;
}

function renderNested(which, data, name) {
  var host = document.getElementById("nested-" + which);
  if (!host || !data) return;
  flowStore().steps = (data.steps || []).map(function (step) { return { label: String((step.fields && step.fields.command) || step.key || "step") }; });
  renderFlow();
  var plainList = host.closest(".timeline");
  if (plainList) {
    var rows = data.steps || [];
    plainList.hidden = !rows.length;
    plainList.querySelector("h3").textContent = t("ui.actions.heading", { label: fieldLabel("to-run"), count: rows.length });
  }
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "nested-" + which);
  host.textContent = "";
  host.appendChild(stepEditor(data, name));
  decorateSelects(host.querySelectorAll("select"));
  reportRestoredInputs(restoreUnsavedInputs(host, carried));
  consumeCarriedInputs("nested-" + which);
  resumeFocus();
}

function nestedMutate(which, body, onDone) {
  if (!state.detail) { toast(t("ui.nestedMutate.selectDefinitionFirst"), "error"); return; }
  if (state.busy) return;
  state.busy = true;
  setBusy(true);
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  api("/api/" + kind + "/" + encodeURIComponent(name) + "/" + which, { method: "POST", body: body })
    .then(function (resp) {
      state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
      var current = detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name;
      if (current) {
        if (onDone) onDone();
        // A submitted form is committed: its typed text must not come back as "unsaved" after the redraw.
        if (body.op === "add" || body.op === "edit") discardUnsavedInputs(document.getElementById("nested-" + which));
        if (body.op === "add") foldAway("step-add-fold");
        renderNested(which, resp[which], name);
        if (body.op === "add") focusAddFold("step-add-fold");
        showValidation(resp.validation, { definition: name, area: "Steps", validationHostId: "nested-" + which + "-validation" });
      }
      renderDraftPanel();
      hideReview();
    })
    .catch(function (error) {
      var current = detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name;
      if (current) formError(error, { definition: name, area: "Steps" });
      else if (error && error.status === 401) fail(error);
    })
    .then(function () { state.busy = false; setBusy(false); });
}

// Cancel in the form of a step: the row closes, or the Add form empties and gives its button back.
function cancelNested(which, data, name, rowId) {
  nestedState.stepEdit = null;
  discardUnsavedInputs(document.getElementById("nested-" + which));
  if (!rowId) foldAway("step-add-fold");
  renderNested(which, data, name);
  var opener = rowId ? document.getElementById(rowId) : null;
  if (opener) opener.querySelector(".block-open").focus({ preventScroll: true });
  else focusAddFold("step-add-fold");
}

// words: what each option is called on the page; its value stays what the file holds.
function nestedSelect(id, options, value, words) {
  var select = el("select", { id: id });
  options.forEach(function (option) { select.appendChild(el("option", { value: option, text: (words && words[option]) || option })); });
  if (value) select.value = value;
  // The shown option is the committed baseline: without it a pristine select reads as an unsaved edit.
  if (select.selectedIndex >= 0) select.options[select.selectedIndex].defaultSelected = true;
  return select;
}

// A labelled control in the editor grid the command form uses, so the nested forms line up with it.
// M36: the label is the key in words ("runs-on" reads "Runs on"); the stored key stays in the tooltip, and a required
// field is marked by the label's class, not by a star in the text.
function nestedField(field, forId, control, required) {
  return [el("label", { text: fieldLabel(field), for: forId, title: field.key || field, class: required ? "required" : null }), el("div", { class: "field-control" }, [control, fieldOffers(field, control), fieldHint(field)])];
}

function stepEditor(data, name) {
  var wrap = el("div", { class: "block-editor" });
  var steps = data.steps || [];
  var maxSteps = Number(data.maxSteps) || 0;
  var stepsFull = maxSteps > 0 && steps.length >= maxSteps;
  // M36: the count shows only near the limit, and the stage head already names the list.
  if (maxSteps && steps.length >= maxSteps * 0.8) wrap.appendChild(el("p", { class: "muted small step-count", text: t("ui.stepEditor.count", { count: steps.length, max: maxSteps }) }));
  wrap.appendChild(el("p", { id: "nested-steps-validation", class: "validation" }));
  var list = el("ol", { class: "blocks nested-blocks" });
  // A step's key can be any word: the column of keys is as wide as the longest one, so what follows lines up.
  list.style.setProperty("--key-ch", Math.min(12, Math.max.apply(null, steps.map(function (step) { return String(step.key).length; }).concat(2))));
  var editingRow = null;
  var whoWords = { console: t("ui.stepEditor.who.console"), player: t("ui.stepEditor.who.player") };
  var whereWords = { velocity: t("ui.stepEditor.where.velocity"), backend: t("ui.stepEditor.where.backend") };
  steps.forEach(function (step, i) {
    var f = step.fields || {};
    var who = String(f["executes-on"] || "?"), where = String(f["runs-on"] || "?");
    var editingThis = nestedState.stepEdit === step.key;
    var head = el("div", { class: "card-head" }, [
      el("span", { class: "step step-key mono", text: step.key, title: t("ui.stepEditor.storedKey") }),
      el(data.canEdit ? "button" : "div", {
        type: data.canEdit ? "button" : null, class: "block-open" + (data.canEdit ? "" : " is-static"), "aria-expanded": data.canEdit ? String(editingThis) : null, "aria-label": data.canEdit ? t("ui.stepEditor.editStep", { key: step.key }) : null,
        title: t("ui.stepEditor.rowHover", { executes: who, runs: where }), "aria-description": data.canEdit ? otherKeysWords(step.foreign) : null,
        onclick: data.canEdit ? function () { nestedState.stepEdit = editingThis ? null : step.key; renderNested("steps", data, name); } : null,
      }, [
        el("span", { class: "block-icon who-" + cls(who), "aria-hidden": "true" }),
        el("span", { class: "block-type", text: whoWords[who] || who }),
        el("span", { class: "preview mono", text: f.command || "" }),
        otherKeysFlag(step.foreign),
        el("span", { class: "block-meta", text: whereWords[where] || where })
      ])
    ]);
    var row = el("li", { id: "step-row-" + step.key, class: "block card" + (editingThis ? " editing" : ""), tabindex: "-1" }, [head]);
    if (editingThis) editingRow = row;
    if (data.canEdit) addRowTools(row, steps.length, function () {
      return rowTools("step-menu-" + (i + 1), t("ui.stepEditor.stepTools", { key: step.key }), [
        { icon: "up", label: t("ui.stepEditor.moveStepUp", { key: step.key }), off: i === 0, run: function () { nestedMutate("steps", { op: "move", key: step.key, delta: -1 }); } },
        { icon: "down", label: t("ui.stepEditor.moveStepDown", { key: step.key }), off: i === steps.length - 1, run: function () { nestedMutate("steps", { op: "move", key: step.key, delta: 1 }); } },
        { icon: "copy", label: t("ui.stepEditor.copyStep", { key: step.key }), off: stepsFull, run: function () { nestedMutate("steps", { op: "copy", key: step.key }); } },
        { icon: "trash", label: t("ui.stepEditor.removeStep2", { key: step.key }), run: function () {
          confirmDraftRemoval(t("ui.stepEditor.removeStep", { key: step.key }), function () { nestedMutate("steps", { op: "remove", key: step.key }); });
        } }
      ]);
    });
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!steps.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.stepEditor.noStepsYet") }));
  if (!data.canEdit) return wrap;

  var editing = steps.filter(function (s) { return s.key === nestedState.stepEdit; })[0] || null;
  if (!editing) nestedState.stepEdit = null;
  var cur = (editing && editing.fields) || {};
  var executes = nestedSelect("step-executes-on", data.executesOn || [], cur["executes-on"] || (data.executesOn || [])[0], whoWords);
  var runs = nestedSelect("step-runs-on", data.runsOn || [], cur["runs-on"] || (data.runsOn || [])[0],
    { velocity: t("ui.stepEditor.server.velocity"), backend: t("ui.stepEditor.server.backend") });
  var command = createFieldControl({ key: "command" }, { id: "step-command", type: "text", placeholder: t("ui.stepEditor.commandHint") }, cur.command);
  var form = el("div", { class: "add-form" }, [
    el("h4", { class: "form-title", text: t("ui.stepEditor.addStep") }),
    el("div", { class: "field-inputs" },
      nestedField("executes-on", "step-executes-on", executes)
        .concat(nestedField("runs-on", "step-runs-on", runs))
        .concat(nestedField("command", "step-command", command, true)))
  ]);
  var save = withIcon(el("button", { type: "button", class: "primary", text: (editing ? t("ui.stepEditor.saveStep") : t("ui.stepEditor.addStep")) }), editing ? "check" : "plus");
  save.addEventListener("click", function () {
    var fields = { "executes-on": executes.value, "runs-on": runs.value, command: command.value };
    var body = editing ? { op: "edit", key: editing.key, fields: fields } : { op: "add", fields: fields };
    nestedMutate("steps", body, function () { nestedState.stepEdit = null; });
  });
  form.appendChild(el("div", { class: "form-actions" }, [
    save, button(t("ui.common.cancel"), false, function () { cancelNested("steps", data, name, editing ? "step-row-" + editing.key : null); })
  ]));
  if (!editing && stepsFull) wrap.appendChild(el("p", { class: "muted", role: "status", text: t("ui.stepEditor.limitReached", { count: steps.length, max: maxSteps }) }));
  else if (editing && editingRow) editingRow.appendChild(form);
  else wrap.appendChild(addFold("step-add-fold", t("ui.stepEditor.addStep"), form));
  return wrap;
}

// M13F F7: a definition can hold several action lists (Action List Slots): a trigger has actions, on_failure and
// on_error. They share one block editor; the slot decides which list it edits and the server decides what that list
// may contain, so the editor never offers an action the parser would refuse in that list.
function currentActionSlot() {
  var key = state.detail ? state.detail.name : "";
  if (state.actionSlotFor !== state.kind + ":" + key) {
    state.actionSlotFor = state.kind + ":" + key;
    state.actionSlot = "actions";
  }
  // A slot restored from the saved route must still exist on this definition (a trigger has all three, a command none).
  if (state.detail && state.detail.trigger && Array.isArray(state.detail.trigger.actionSlots) && state.actionSlot && !actionSlotInfo(state.actionSlot)) state.actionSlot = "actions";
  return state.actionSlot || "actions";
}

function actionSlotInfo(slotKey) {
  var slots = (state.detail && state.detail.trigger && state.detail.trigger.actionSlots) || [];
  for (var i = 0; i < slots.length; i++) if (slots[i].key === slotKey) return slots[i];
  return null;
}

// One plain sentence under the tabs: when the selected list runs, so the three lists read as a path, not as peers.
function actionSlotHelp(slotKey) {
  var slot = actionSlotInfo(slotKey);
  var help = tx(String((slot && slot.help) || "")).replace(/^optional:\s*/i, "").trim();
  if (!help) return "";
  return t("ui.slot.helpLine", { help: capitalFirst(help) });
}

// A list's name on its tab. "(optional)" is a part of its own, so a narrow page can take it out of sight and keep the
// tabs on one line; read aloud, the name stays whole.
function actionSlotName(slot) {
  if (slot.required) return [tx(slot.label)];
  var around = t("ui.common.optionalLabel", { label: "\n" }).split("\n");
  var note = function (text) { return text ? el("span", { class: "slot-tab-note", text: text }) : null; };
  return [note(around[0]), tx(slot.label), note(around[1])];
}

function actionSlotTabs() {
  var slots = (state.detail && state.detail.trigger && state.detail.trigger.actionSlots) || [];
  if (state.kind !== "triggers" || slots.length < 2) return null;
  var active = currentActionSlot();
  var bar = el("div", { id: "action-slot-tabs", class: "slot-tabs", role: "group", "aria-label": t("ui.actionSlotTabs.actionLists") });
  slots.forEach(function (slot) {
    var tab = el("button", {
      id: "action-slot-tab-" + slot.key, type: "button", class: "link slot-tab" + (slot.key === active ? " active" : ""),
      title: tx(slot.help) || "", "aria-pressed": String(slot.key === active)
    }, actionSlotName(slot));
    tab.addEventListener("click", function () {
      if (state.actionSlot === slot.key) return;
      state.actionSlot = slot.key;
      var slotHelp = document.getElementById("action-slot-help");
      if (slotHelp) slotHelp.textContent = actionSlotHelp(slot.key);
      Array.prototype.forEach.call(bar.querySelectorAll("button"), function (other) {
        var on = other === tab;
        other.classList.toggle("active", on);
        other.setAttribute("aria-pressed", String(on));
      });
      arrangeParts();
      var list = document.getElementById("action-editor");
      if (list) list.inert = true; // it is still the list of the tab before: what is opened in it would be lost
      loadActions();
    });
    bar.appendChild(tab);
  });
  return bar;
}

// The command's type, chosen the way a trigger's events are: a chip names the type (icon, name, id) and opens a
// floating list of every type with what it does and its Wiki entry, built with the event picker's own pieces. A command
// has exactly one type, so a pick closes the list and saves at once. Each card is a button: as radios, the arrow keys
// would have changed (and saved) the type on every press. The names and sentences come from GET /api/reference, as on
// the Wiki's command type page; until it answers the cards show the ids.
var commandTypeDismiss = null;
document.addEventListener("pointerdown", function (event) { if (commandTypeDismiss) commandTypeDismiss(event); }, true);
document.addEventListener("keydown", function (event) { if (event.key === "Escape" && commandTypeDismiss) commandTypeDismiss(event); });

function commandTypePicker(select, onPick) {
  var types = Array.prototype.map.call(select.options, function (option) { return option.value; });
  var info = Object.create(null);
  var nameOf = function (id) { return (info[id] && info[id].label) || id; };
  var chipName = el("strong");
  var chipId = el("code", { class: "event-card-id" });
  var chip = el("button", { type: "button", id: "form-type-toggle", class: "event-chip-pick", "aria-haspopup": "true", "aria-controls": "form-type-picker", "aria-expanded": "false" }, [
    el("span", { class: "event-card-icon", "aria-hidden": "true" }), chipName, chipId, el("span", { class: "event-chip-caret", "aria-hidden": "true" })
  ]);
  var chipWrap = el("div", { class: "event-chip type-chip" }, [chip]);
  var done = el("button", { type: "button", class: "event-picker-done", text: t("ui.events.done") });
  var cards = el("div", { class: "event-cards", role: "group", "aria-label": t("ui.commandType.list") });
  var panel = el("div", { id: "form-type-picker", class: "event-picker type-picker hidden" }, [
    el("div", { class: "event-picker-head" }, [el("p", { class: "event-picker-title", text: t("ui.commandType.choose") }), done]),
    el("div", { class: "event-picker-scroll" }, [el("div", { class: "event-list" }, [cards])])
  ]);
  var root = el("div", { class: "type-picker-wrap" }, [chipWrap, panel]);
  var open = false;

  function syncChip() {
    var id = select.value;
    chipWrap.dataset.commandType = id;
    chipName.textContent = nameOf(id);
    chipId.textContent = id;
    chip.title = t("ui.commandType.change", { type: nameOf(id) });
  }
  function drawCards() {
    cards.textContent = "";
    types.forEach(function (id) {
      var current = id === select.value;
      var description = info[id] && info[id].description;
      var pick = el("button", { type: "button", class: "type-card-pick", "aria-current": current ? "true" : null }, [
        el("span", { class: "event-card-icon", "aria-hidden": "true" }),
        el("span", { class: "event-card-text" }, [
          el("span", { class: "event-card-label" }, [el("strong", { text: nameOf(id) }), el("code", { class: "event-card-id", text: id })]),
          description ? el("span", { class: "event-card-desc" }, codeChips(firstSentence(description))) : null
        ])
      ]);
      pick.addEventListener("click", function () { choose(id); });
      cards.appendChild(el("div", { class: "event-card event-row type-card" + (current ? " is-current" : ""), title: description || "", dataset: { commandType: id } }, [
        pick, wikiReferenceLink("command-types", id)
      ]));
    });
  }
  function setOpen(next, focusChip) {
    open = next;
    panel.classList.toggle("hidden", !open);
    chip.setAttribute("aria-expanded", open ? "true" : "false");
    chipWrap.classList.toggle("is-picking", open);
    if (open) {
      commandTypeDismiss = dismiss;
      var current = cards.querySelector(".type-card-pick[aria-current='true']") || cards.querySelector(".type-card-pick");
      if (current) current.focus({ preventScroll: true });
    } else {
      if (commandTypeDismiss === dismiss) commandTypeDismiss = null;
      drawWaiting();
      if (focusChip) chip.focus();
    }
  }
  function dismiss(event) {
    if (!open || !document.body.contains(panel)) { commandTypeDismiss = null; return; }
    if (event.type === "keydown") { event.preventDefault(); setOpen(false, true); }
    else if (!root.contains(event.target)) setOpen(false, false);
  }
  function choose(id) {
    setOpen(false, true);
    if (select.value === id) return;
    select.value = id;
    syncChip();
    drawCards();
    onPick();
  }
  chip.addEventListener("click", function () { setOpen(!open, open); });
  done.addEventListener("click", function () { setOpen(false, true); });
  syncChip();
  drawCards();
  loadReference().then(function (reference) {
    (Array.isArray(reference.commandTypes) ? reference.commandTypes : []).forEach(function (type) {
      if (type && typeof type.id === "string") info[type.id] = { label: tx(type.label), description: tx(type.description) };
    });
    syncChip();
    drawCards();
    if (open) setOpen(true); // the cards were drawn again: focus goes back to the current one
  }).catch(function () { /* no reference: the ids stand in for the names */ });
  return root;
}

// M10 fix B: the guided form for a non-sequence command. The type choices and the valid fields for the current type
// come from the shared CommandSchema through the detail route; a whole-form edit posts to /form and a single field to
// /field. Both re-render from the server's response, so the view cannot drift from the draft.
function renderCommandForm(form, name, sequenceInvocationOnly) {
  var host = document.getElementById("command-form");
  if (!host) return;
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "command-form");
  host.textContent = "";
  var wrap = el("div", { class: "block-editor" });
  wrap.appendChild(el("h3", { text: (sequenceInvocationOnly ? t("ui.renderCommandForm.invocationFields") : t("ui.renderCommandForm.commandFields")) }));
  wrap.appendChild(el("p", { id: sequenceInvocationOnly ? "sequence-command-validation" : "validation", class: "validation" }));

  // The select stays the form's value (submitForm reads it), hidden; the type is picked in commandTypePicker.
  var select = el("select", { id: "form-type", class: "hidden", "aria-hidden": "true", tabindex: "-1" });
  (form.types || []).forEach(function (type) { select.appendChild(el("option", { value: type, text: type })); });
  if (form.type) select.value = form.type;
  // The type is not a field: it decides which fields exist below, so it gets its own panel and a heading for the fields.
  var typeRow = el("div", { class: "type-panel" });
  var typeCaption = el("label", { text: t("ui.renderCommandForm.type"), for: "form-type-toggle" });
  // Type remains available for sequences too. When the type changes, submit only common command fields;
  // stale fields from the previous type may not be valid in the newly selected schema.
  var typeControl = el("div", { class: "type-control" }, [select, commandTypePicker(select, function () { submitForm(name, true); })]);
  typeRow.appendChild(typeCaption);
  typeRow.appendChild(typeControl);
  typeRow.appendChild(el("p", { class: "type-hint", text: t("ui.renderCommandForm.changingTypeChangesFields") }));
  if (form.canEditHere && commandHas({ form: form }, "full_form")) typeRow.appendChild(el("p", { class: "type-turn" }, [fullFormLink("")]));
  wrap.appendChild(typeRow);

  // M36: no "Fields for <type>" heading: the picker right above already names the type
  var fieldHost = el("div", { id: "form-fields", class: "field-inputs" });
  (form.fields || []).forEach(function (spec) {
    // The picker above names the type; the switch in the head of the page turns the command on and off; its actions and
    // its steps have their own lists, they are never text in this form.
    if (spec.key === "type" || spec.key === "enabled" || isListSpec(spec)) return;
    if (spec.kind === "CONDITION_TREE") {
      fieldHost.appendChild(el("label", { text: fieldLabel(spec), title: spec.key, for: "trigger-field-" + spec.key }));
      fieldHost.appendChild(el("div", { class: "field-control" }, [commandConditions(form, spec, name)]));
      return;
    }
    var input = createFieldControl(spec, {
      id: "field-" + spec.key, type: "text",
      placeholder: fieldPlaceholder(spec), title: tx(spec.help) || ""
    }, spec.value || "");
    if (spec.required) {
      input.setAttribute("aria-required", "true");
      input.required = true;
    }
    // Editing one field clears only its stale highlight/toast; other invalid fields remain visibly marked.
    input.addEventListener("input", function () { clearValidationForInput(input); });
    input.addEventListener("keydown", function (e) {
      if (e.key !== "Enter" || e.isComposing) return;
      // A textarea needs Enter for new lines, so it saves on Ctrl/Cmd+Enter; single-line inputs keep plain Enter.
      if (input.tagName === "TEXTAREA" && !(e.ctrlKey || e.metaKey)) return;
      e.preventDefault();
      submitForm(name, false, true);
    });
    // M36: the field's name in words when the schema has one; the YAML key stays in the tooltip
    fieldHost.appendChild(el("label", {
      text: fieldLabel(spec), for: "field-" + spec.key, title: spec.key, class: spec.required ? "required" : null
    }));
    fieldHost.appendChild(el("div", { class: "field-control" }, orOwnWords(spec, input, [spec.formatted ? textTools(input, textPlaceHere) : null, input, fieldOffers(spec, input), spec.key === "command" && form.type !== "block" ? commandArguments(input, name) : null])));
  });
  wrap.appendChild(fieldHost);

  // M13F F4.4: known fields the current type does not use. They stay in the file; removing one is explicit.
  if (form.inactiveFields && form.inactiveFields.length && form.canEditHere) {
    var inactive = el("div", { class: "inactive-fields" }, [
      el("h4", { class: "fields-title", text: t("ui.renderCommandForm.inactiveFieldsKeptFile") })
    ]);
    form.inactiveFields.forEach(function (f) {
      inactive.appendChild(el("div", { class: "inactive-row" }, [
        el("span", { class: "inactive-name", title: f.key, text: fieldLabel(f.key) }),
        el("span", { class: "mono inactive-value", text: f.value || "" }),
        button(t("ui.stepEditor.remove"), false, function () {
          confirmDraftRemoval(t("ui.renderCommandForm.remove", { key: fieldLabel(f.key) }), function () { clearField(name, f.key); });
        }, "danger btn-sm")
      ]));
    });
    wrap.appendChild(inactive);
  }

  // Fields save to the draft when a value is committed; a multi-line message commits when the field is left.
  wrap.addEventListener("change", function (event) {
    var target = event.target;
    if (!target || !target.id || target.id.indexOf("field-") !== 0) return;
    submitForm(name, false, true);
  });
  host.appendChild(wrap);
  reportRestoredInputs(restoreUnsavedInputs(host, carried));
  consumeCarriedInputs("command-form");
  watchSeveral(form.fields, "field-");
  arrangeParts();
}

// M43c: what has to be true for the player, edited as the conditions of a trigger are
function commandConditions(form, spec, name) {
  var values = {};
  values[spec.key] = spec.tree || [];
  var editor = createTriggerConditionEditor({ values: values, conditionSchema: form.conditionSchema, fieldSpecs: [] }, spec.key);
  if (!editor) return el("p", { id: "trigger-field-" + spec.key, class: "muted small", text: t("ui.subcommandEditor.keptAsStoredNot", { key: fieldLabel(spec) }) }); // written by hand in a shape that only the YAML shows
  editor.classList.add("is-inner");
  editor._onCommit = function () {
    api("/api/commands/" + encodeURIComponent(name) + "/field", { method: "POST", body: { field: spec.key, value: editor._conditionValue || [] } })
      .then(function (resp) { showFormResult(resp, name); }).catch(function (error) { formError(error, { definition: name, area: "Command fields", field: spec.key }); });
  };
  return editor;
}

// M13F F4.4: what the parser reads from the command text, under the field it is written in: each [name:type] and what
// the player gives for it.
// What the command takes, a row for each: the rows and the text above them are the same thing, and either can be changed
function commandArguments(input, name) {
  var host = el("div", { class: "command-args" }), own = false;
  function draw() {
    host.textContent = "";
    var rows = argumentRows("", { key: "command", value: input.value }, "/" + name, function (text) {
      own = true;
      input.value = text;
      input.dispatchEvent(new Event("input", { bubbles: true }));
      own = false;
    });
    if (rows) host.appendChild(rows);
  }
  input.addEventListener("input", function () { if (!own) draw(); });
  draw();
  return host;
}

// What an empty field says: what goes in it, else its name.
function fieldPlaceholder(spec) {
  return tx(spec.help) || (spec.required ? t("ui.field.requiredPlaceholder", { key: fieldLabel(spec) }) : fieldLabel(spec));
}

function currentFormType() {
  var select = document.getElementById("form-type");
  return select ? select.value : null;
}

// A field that was emptied is sent as blank text, which takes it out of the definition; one that was empty already is
// left out.
function collectFormFields(commonOnly) {
  var fields = {};
  var common = ((state.detail && state.detail.form && state.detail.form.fields) || []).filter(function (spec) { return spec.common; }).map(function (spec) { return spec.key; });
  Array.prototype.forEach.call(document.querySelectorAll("#form-fields input, #form-fields textarea, #form-fields select"), function (input) {
    if (input.id.indexOf("field-") !== 0 || (input.value === "" && controlBaseline(input) === "")) return;
    var key = input.id.slice("field-".length);
    if (commonOnly && common.indexOf(key) < 0) return;
    fields[key] = input.value;
  });
  return fields;
}

function applyFormResult(resp, name) {
  state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
  var newType = resp.form ? resp.form.type : null;
  var wasSequence = !!(state.detail && commandHas(state.detail, "action_list"));
  var isSequence = !!(resp.form && commandHas({ form: resp.form }, "action_list"));
  function parts(detail, ways) { return [commandHas(detail, "action_list"), commandHas(detail, "step_list"), ways].join(); }
  var ways = treeHere() && tree.parts ? tree.parts.ways : true;
  if (resp.parts && treeHere()) { tree.parts = resp.parts; drawHeads(); }
  // Another type can have other parts on the page (a list of actions, numbered steps, nothing below it): then all of it is drawn anew.
  if (newType && parts(state.detail, ways) !== parts({ form: resp.form }, resp.parts ? resp.parts.ways : ways)) {
    renderDraftPanel();
    hideReview();
    refreshDetail();
    return;
  }
  var sequenceInvocationEdit = wasSequence && isSequence;
  if (resp.form) renderCommandForm(resp.form, name, sequenceInvocationEdit);
  if (newType && state.detail && state.detail.name === name) {
    state.detail.type = newType;
    state.detail.form = resp.form;
  }
  if (sequenceInvocationEdit && state.detail && Array.isArray(state.detail.fields)) {
    (resp.form.fields || []).forEach(function (spec) {
      var field = state.detail.fields.filter(function (item) { return item && item.key === spec.key; })[0];
      if (field) field.value = spec.value;
    });
  }
  showValidation(resp.validation, {
    area: sequenceInvocationEdit ? "Sequence invocation fields" : "Command fields",
    validationHostId: sequenceInvocationEdit ? "sequence-command-validation" : "validation"
  });
  renderDraftPanel();
  hideReview();
}

function showFormResult(resp, name) {
  if (state.kind !== "commands" || state.selected !== name) { // another definition is open by now
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    renderDraftPanel();
    return;
  }
  drawAgain("command-form", function () {
    var restoreFocus = rememberFocus();
    applyFormResult(resp, name);
    restoreFocus();
  });
}

function submitForm(name, commonOnly, quiet) {
  api("/api/commands/" + encodeURIComponent(name) + "/form", {
    method: "POST", body: { type: currentFormType(), fields: collectFormFields(!!commonOnly) }
  }).then(function (resp) {
    showFormResult(resp, name);
    if (!quiet && resp.validation && resp.validation.ok) toast(t("ui.submitForm.fieldsSavedDraft"), "info");
  }).catch(function (error) { formError(error, { definition: name, area: "Command fields" }); });
}

function clearField(name, field) {
  api("/api/commands/" + encodeURIComponent(name) + "/field", {
    method: "POST", body: { field: field, clear: true }
  }).then(function (resp) {
    showFormResult(resp, name);
  }).catch(function (error) {
    formError(error, { definition: name, area: "Command fields", field: field });
  });
}

// The tooltip of an action: its id in the file and its whole text, which its line may cut.
function actionHover(item, line) { return (item.type || "delay") + (line || item.line ? ": " + (line || item.line) : ""); }

function button(label, disabled, onclick, extra, ariaLabel) {
  var node = el("button", { type: "button", class: "link" + (extra ? " " + extra : ""), text: label, onclick: onclick });
  if (ariaLabel) { node.setAttribute("aria-label", ariaLabel); node.title = ariaLabel; }
  if (disabled) node.disabled = true;
  return node;
}

// The fields of the action form, whatever control each one is. Their ids are their own: the command form on the same page
// can have a field of the same name (a sequence command has its "command" and "sound", and so do two kinds of action).
var ACTION_FIELDS = "#action-fields input[id^='action-field-'], #action-fields textarea[id^='action-field-'], #action-fields select[id^='action-field-']";
function actionFieldId(key) { return "action-field-" + key; }
function actionControl(key) { return document.getElementById(actionFieldId(key)); }

// stored: the values of the action being edited; without them the form is an empty one.
function renderFieldInputs(specs, stored) {
  var host = document.getElementById("action-fields");
  if (!host) return;
  host.textContent = "";
  formState.currentSpecs = (specs || []).filter(function (spec) { return !isMoreSpec(spec); }); // those have rows of their own (branches.js)
  formState.move.hidden = !ANIM_FROM[formState.select.value] || !(formState.schemas || {}).animation;
  formState.currentSpecs.forEach(function (spec) {
    var props = {
      id: actionFieldId(spec.key), type: "text",
      placeholder: fieldPlaceholder(spec),
      title: tx(spec.help) || ""
    };
    if (spec.required) {
      props.required = "required";
      props["aria-required"] = "true";
    }
    var input = createFieldControl(spec, props, str(stored && stored[spec.key]));
    input.addEventListener(input.tagName === "SELECT" ? "change" : "input", function () {
      clearValidationForInput(input);
      updateActionFormValidity(formState.currentSpecs);
    });
    host.appendChild(el("label", { text: fieldLabel(spec), for: actionFieldId(spec.key), title: spec.key, class: spec.required ? "required" : null }));
    host.appendChild(el("div", { class: "field-control" }, [spec.formatted ? textTools(input, function () { return textPlaceHere(formState.place); }) : null, input, fieldOffers(spec, input), fieldHint(spec)]));
    scheduleAutoGrow(input);
  });
  watchSeveral(formState.currentSpecs, actionFieldId(""));
  updateActionFormValidity(formState.currentSpecs);
}

function missingRequiredFields(specs) {
  return (specs || []).filter(function (spec) {
    if (!spec.required) return false;
    var input = actionControl(spec.key);
    return !input || !String(input.value || "").trim();
  });
}

function updateActionFormValidity(specs) {
  var missing = missingRequiredFields(specs);
  var host = document.getElementById("action-form-validation");
  if (host) {
    host.textContent = (missing.length ? t("ui.updateActionFormValidity.required", { key: missing.map(fieldLabel).join(", ") }) : "");
    host.className = "validation muted";
  }
  if (formState.submit) formState.submit.disabled = missing.length > 0;
  return missing.length === 0;
}

// withBlanks: an edit also sends its empty fields, so one that was emptied leaves the action.
function collectFields(specs, withBlanks) {
  var fields = {};
  specs.forEach(function (spec) {
    var input = actionControl(spec.key);
    if (input && (withBlanks || input.value !== "")) fields[spec.key] = input.value;
  });
  return fields;
}

