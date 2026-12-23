"use strict";

// Editors: steps and subcommands, action lists and slots, the command form and the action form.

// An "Add …" form folded behind one button. Its open state survives redraws, and it opens by itself when it holds
// text the user typed but has not saved.
function addFold(id, label, form) {
  var fold = el("details", { id: id, class: "add-fold" }, [el("summary", { class: "add-fold-summary", text: "+ " + label }), form]);
  if (state.openFolds && state.openFolds[id]) fold.open = true;
  fold.addEventListener("toggle", function () {
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds[id] = fold.open;
  });
  return fold;
}

// Settings save to the draft as soon as a value is committed (Enter, leaving the field, a click), so the page needs no
// Save button per field. A redraw after the save must not steal the caret from the field the user moved on to.
function rememberFocus() {
  var active = document.activeElement;
  if (!active || !active.id || !document.getElementById("detail") || !document.getElementById("detail").contains(active)) return function () {};
  var id = active.id;
  var start = null, end = null;
  try { start = active.selectionStart; end = active.selectionEnd; } catch (e) { /* not a text control */ }
  return function () {
    var next = document.getElementById(id);
    if (!next || next === document.activeElement || typeof next.focus !== "function") return;
    next.focus({ preventScroll: true });
    try { if (start !== null && typeof next.setSelectionRange === "function") next.setSelectionRange(start, end); } catch (e) { /* ignore */ }
  };
}

function renderNested(which, data, name) {
  var host = document.getElementById("nested-" + which);
  if (!host || !data) return;
  var flowData = flowStore();
  if (which === "steps") {
    flowData.steps = (data.steps || []).map(function (step) { return { label: String((step.fields && step.fields.command) || step.key || "step") }; });
  } else {
    flowData.subs = (data.children || []).map(function (child) { return String(child.name || ""); }).filter(Boolean);
  }
  renderFlow();
  if (which === "subcommands") {
    var fold = document.getElementById("sub-fold");
    var count = (data.children || []).length;
    if (fold && (count || nestedState.subEdit) && fold.classList.contains("is-collapsed")) stageSetOpen(fold, true);
  }
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "nested-" + which);
  host.textContent = "";
  host.appendChild(which === "steps" ? stepEditor(data, name) : subcommandEditor(data, name));
  Array.prototype.forEach.call(host.querySelectorAll("select"), decorateSelect);
  reportRestoredInputs(restoreUnsavedInputs(host, carried));
  consumeCarriedInputs("nested-" + which);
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
        if (body.op === "add" || body.op === "edit" || body.op === "rename") discardUnsavedInputs(document.getElementById("nested-" + which));
        renderNested(which, resp[which], name);
        showValidation(resp.validation, { definition: name, area: which === "steps" ? "Steps" : "Subcommands", validationHostId: "nested-" + which + "-validation" });
      }
      renderDraftPanel();
      hideReview();
    })
    .catch(function (error) {
      var current = detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name;
      if (current) formError(error, { definition: name, area: which === "steps" ? "Steps" : "Subcommands" });
      else if (error && error.status === 401) fail(error);
    })
    .then(function () { state.busy = false; setBusy(false); });
}

function nestedSelect(id, options, value) {
  var select = el("select", { id: id });
  options.forEach(function (option) { select.appendChild(el("option", { value: option, text: option })); });
  if (value) select.value = value;
  // The shown option is the committed baseline: without it a pristine select reads as an unsaved edit.
  if (select.selectedIndex >= 0) select.options[select.selectedIndex].defaultSelected = true;
  return select;
}

// A labelled control in the editor grid the command form uses, so the nested forms line up with it.
// M36: the label is the key in words ("runs-on" reads "Runs on"); the stored key stays in the tooltip, and a required
// field is marked by the label's class, not by a star in the text.
function nestedField(key, forId, control, required, words) {
  return [el("label", { text: words || fieldWords(key), for: forId, title: key, class: required ? "required" : null }), el("div", { class: "field-control" }, [control])];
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
        title: t("ui.stepEditor.rowHover", { executes: who, runs: where }),
        onclick: data.canEdit ? function () { nestedState.stepEdit = editingThis ? null : step.key; renderNested("steps", data, name); } : null,
      }, [
        el("span", { class: "block-icon who-" + cls(who), "aria-hidden": "true" }),
        el("span", { class: "block-type", text: whoWords[who] || who }),
        el("span", { class: "preview mono", text: f.command || "" }),
        el("span", { class: "block-meta", text: whereWords[where] || where })
      ])
    ]);
    var row = el("li", { id: "step-row-" + step.key, class: "block card" + (editingThis ? " editing" : ""), tabindex: "-1" }, [head]);
    if (editingThis) editingRow = row;
    if (step.foreign && step.foreign.length) row.appendChild(el("p", { class: "block-note", text: t("ui.stepEditor.kept", { foreign: step.foreign.join(", ") }) }));
    if (data.canEdit) {
      head.appendChild(el("div", { class: "block-controls", role: "toolbar", "aria-label": t("ui.stepEditor.stepTools", { key: step.key }) }, [
        iconButton("up", t("ui.stepEditor.moveStepUp", { key: step.key }), i === 0, function () { nestedMutate("steps", { op: "move", key: step.key, delta: -1 }); }),
        iconButton("down", t("ui.stepEditor.moveStepDown", { key: step.key }), i === steps.length - 1, function () { nestedMutate("steps", { op: "move", key: step.key, delta: 1 }); }),
        iconButton("copy", t("ui.stepEditor.copyStep", { key: step.key }), stepsFull, function () { nestedMutate("steps", { op: "copy", key: step.key }); }),
        iconButton("trash", t("ui.stepEditor.removeStep2", { key: step.key }), false, function () {
          showConfirmDialog({
            title: t("ui.stepEditor.removeStep", { key: step.key }),
            message: t("ui.stepEditor.removedFromDraftOnly"),
            confirmLabel: t("ui.stepEditor.remove"), danger: true,
            onConfirm: function () { nestedMutate("steps", { op: "remove", key: step.key }); }
          });
        }, true)
      ]));
    }
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!steps.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.stepEditor.noStepsYet") }));
  if (!data.canEdit) return wrap;

  var editing = steps.filter(function (s) { return s.key === nestedState.stepEdit; })[0] || null;
  if (!editing) nestedState.stepEdit = null;
  var cur = (editing && editing.fields) || {};
  var executes = nestedSelect("step-executes-on", data.executesOn || [], cur["executes-on"] || (data.executesOn || [])[0]);
  var runs = nestedSelect("step-runs-on", data.runsOn || [], cur["runs-on"] || (data.runsOn || [])[0]);
  var command = el("input", { id: "step-command", type: "text", placeholder: t("ui.stepEditor.commandRequired") });
  command.value = cur.command || "";
  command.defaultValue = command.value;
  var form = el("div", { class: "action-form" + (editing ? " add-form" : "") }, [
    el("div", { class: "field-inputs" },
      nestedField("executes-on", "step-executes-on", executes, false, t("ui.stepEditor.field.executesOn"))
        .concat(nestedField("runs-on", "step-runs-on", runs, false, t("ui.stepEditor.field.runsOn")))
        .concat(nestedField("command", "step-command", command, true, t("ui.stepEditor.field.command"))))
  ]);
  var save = withIcon(el("button", { type: "button", class: "primary", text: (editing ? t("ui.stepEditor.saveStep") : t("ui.stepEditor.addStep")) }), editing ? "check" : "plus");
  save.addEventListener("click", function () {
    var fields = { "executes-on": executes.value, "runs-on": runs.value, command: command.value };
    var body = editing ? { op: "edit", key: editing.key, fields: fields } : { op: "add", fields: fields };
    nestedMutate("steps", body, function () { nestedState.stepEdit = null; });
  });
  var actions = el("div", { class: "form-actions" }, [save]);
  if (editing) actions.appendChild(button(t("ui.showFileNameDialog.cancel"), false, function () { nestedState.stepEdit = null; renderNested("steps", data, name); }));
  form.appendChild(actions);
  if (!editing && stepsFull) wrap.appendChild(el("p", { class: "muted", role: "status", text: t("ui.stepEditor.limitReached", { count: steps.length, max: maxSteps }) }));
  else if (editing && editingRow) editingRow.appendChild(form);
  else wrap.appendChild(addFold("step-add-fold", t("ui.stepEditor.addStep"), form));
  return wrap;
}

function subcommandEditor(data, name) {
  var wrap = el("div", { class: "block-editor" });
  var children = data.children || [];
  wrap.appendChild(el("p", { id: "nested-subcommands-validation", class: "validation" }));
  if (data.malformed) {
    wrap.appendChild(el("p", { class: "muted", text: t("ui.subcommandEditor.subcommandsFileNotMapping") }));
    return wrap;
  }
  var list = el("ol", { class: "blocks nested-blocks" });
  var editingRow = null;
  children.forEach(function (child, i) {
    var editingThis = nestedState.subEdit === child.name;
    var head = el("div", { class: "card-head" }, [
      stepBadge(i + 1, {}),
      el(data.canEdit ? "button" : "div", {
        type: data.canEdit ? "button" : null, class: "block-open" + (data.canEdit ? "" : " is-static"), "aria-expanded": data.canEdit ? String(editingThis) : null, "aria-label": data.canEdit ? t("ui.subcommandEditor.edit", { name: child.name }) : null,
        title: t("ui.subcommandEditor.subcommandName") + ": " + child.name,
        onclick: data.canEdit ? function () { nestedState.subEdit = editingThis ? null : child.name; renderNested("subcommands", data, name); } : null,
      }, [
        el("span", { class: "block-icon", "aria-hidden": "true" }),
        el("span", { class: "block-type mono", text: child.name }),
        el("span", { class: "preview mono", text: (child.fields && child.fields.command) || "" }),
        el("span", { class: "block-meta mono", text: child.type || "?" })
      ])
    ]);
    var row = el("li", { id: "sub-row-" + child.name, class: "block card" + (editingThis ? " editing" : ""), tabindex: "-1", "data-command-type": child.type || "" }, [head]);
    if (editingThis) editingRow = row;
    if (child.inactive && child.inactive.length) {
      row.appendChild(el("p", { class: "block-note", text: t("ui.subcommandEditor.inactiveKeptParserIgnores", { inactive: child.inactive.join(", ") }) }));
    }
    if (child.foreign && child.foreign.length) row.appendChild(el("p", { class: "block-note", text: t("ui.stepEditor.kept", { foreign: child.foreign.join(", ") }) }));
    if (data.canEdit) {
      head.appendChild(el("div", { class: "block-controls", role: "toolbar", "aria-label": t("ui.subcommandEditor.subcommandTools", { name: child.name }) }, [
        iconButton("up", t("ui.subcommandEditor.moveUp", { name: child.name }), i === 0, function () { nestedMutate("subcommands", { op: "move", child: child.name, delta: -1 }); }),
        iconButton("down", t("ui.subcommandEditor.moveDown", { name: child.name }), i === children.length - 1, function () { nestedMutate("subcommands", { op: "move", child: child.name, delta: 1 }); }),
        iconButton("trash", t("ui.subcommandEditor.remove", { name: child.name }), false, function () {
          showConfirmDialog({
            title: t("ui.subcommandEditor.removeSubcommand", { name: child.name }),
            message: t("ui.stepEditor.removedFromDraftOnly"),
            confirmLabel: t("ui.stepEditor.remove"), danger: true,
            onConfirm: function () { nestedMutate("subcommands", { op: "remove", child: child.name }); }
          });
        }, true)
      ]));
    }
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!children.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.subcommandEditor.noSubcommands") }));
  if (!data.canEdit) return wrap;

  var editing = children.filter(function (c) { return c.name === nestedState.subEdit; })[0] || null;
  if (!editing) nestedState.subEdit = null;
  var nameInput = el("input", { id: "sub-name", type: "text", placeholder: t("ui.subcommandEditor.nameLettersDigits") });
  nameInput.value = editing ? editing.name : "";
  nameInput.defaultValue = nameInput.value;
  if (editing) nameInput.disabled = true;
  var typeSelect = nestedSelect("sub-type", data.types || [], editing ? editing.type : (data.types || [])[0]);
  var fieldHost = el("div", { id: "sub-fields", class: "field-inputs" });
  function drawFields() {
    fieldHost.textContent = "";
    var specs = (data.schemas && data.schemas[typeSelect.value]) || [];
    specs.forEach(function (spec) {
      if (spec.structured) {
        fieldHost.appendChild(el("p", { class: "muted small", text: t("ui.subcommandEditor.keptAsStoredNot", { key: spec.key }) }));
        return;
      }
      var input = el("input", { id: "sub-field-" + spec.key, type: "text", placeholder: tx(spec.help) || spec.key, title: tx(spec.help) || "" });
      var existing = editing && editing.type === typeSelect.value && editing.fields ? editing.fields[spec.key] : "";
      input.value = existing || "";
      input.defaultValue = input.value;
      nestedField(spec.key, "sub-field-" + spec.key, input, spec.required, tx(spec.label)).forEach(function (node) { fieldHost.appendChild(node); });
    });
  }
  typeSelect.addEventListener("change", drawFields);
  drawFields();
  var form = el("div", { class: "action-form" + (editing ? " add-form" : "") }, [
    el("div", { class: "field-inputs" }, nestedField("name", "sub-name", nameInput, true, t("ui.subcommandEditor.field.name")).concat(nestedField("type", "sub-type", typeSelect, false, t("ui.subcommandEditor.field.type")))),
    fieldHost
  ]);
  if (editing) {
    // Renaming is its own operation: the child keeps its place and every key, only the name changes.
    var renameInput = el("input", { id: "sub-rename", type: "text", placeholder: t("ui.subcommandEditor.newName") });
    renameInput.value = editing.name;
    renameInput.defaultValue = renameInput.value;
    var renameButton = button(t("ui.subcommandEditor.rename"), false, function () {
      nestedMutate("subcommands", { op: "rename", child: editing.name, to: renameInput.value.trim() }, function () { nestedState.subEdit = renameInput.value.trim(); });
    });
    form.appendChild(el("div", { class: "field-inputs" }, nestedField("rename-to", "sub-rename", renameInput, false, t("ui.subcommandEditor.field.renameTo"))));
    form.appendChild(el("div", { class: "form-actions" }, [renameButton]));
  }
  var save = withIcon(el("button", { type: "button", class: "primary", text: (editing ? t("ui.subcommandEditor.saveSubcommand") : t("ui.subcommandEditor.addSubcommand")) }), editing ? "check" : "plus");
  save.addEventListener("click", function () {
    var fields = {};
    Array.prototype.forEach.call(fieldHost.querySelectorAll("input"), function (input) {
      if (input.value !== "") fields[input.id.slice("sub-field-".length)] = input.value;
    });
    var body = editing
      ? { op: "edit", child: editing.name, type: typeSelect.value, fields: fields }
      : { op: "add", child: nameInput.value.trim(), type: typeSelect.value, fields: fields };
    nestedMutate("subcommands", body, function () { nestedState.subEdit = null; });
  });
  var actions = el("div", { class: "form-actions" }, [save]);
  if (editing) actions.appendChild(button(t("ui.showFileNameDialog.cancel"), false, function () { nestedState.subEdit = null; renderNested("subcommands", data, name); }));
  form.appendChild(actions);
  if (editing && editingRow) editingRow.appendChild(form);
  else wrap.appendChild(addFold("sub-add-fold", t("ui.subcommandEditor.addSubcommand"), form));
  return wrap;
}

// The M10c block editor: add, copy, remove, reorder and edit action blocks in the detached draft. Buttons post to the
// shared core operations and re-render from the server's response, so the view can never drift from the draft.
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
  return t("ui.slot.helpLine", { help: help.charAt(0).toUpperCase() + help.slice(1) });
}

function actionSlotTabs() {
  var slots = (state.detail && state.detail.trigger && state.detail.trigger.actionSlots) || [];
  if (state.kind !== "triggers" || slots.length < 2) return null;
  var active = currentActionSlot();
  var bar = el("div", { id: "action-slot-tabs", class: "slot-tabs", role: "group", "aria-label": t("ui.actionSlotTabs.actionLists") });
  slots.forEach(function (slot) {
    var tab = el("button", {
      id: "action-slot-tab-" + slot.key, type: "button", class: "link slot-tab" + (slot.key === active ? " active" : ""), text: slot.required ? tx(slot.label) : t("ui.common.optionalLabel", { label: tx(slot.label) }),
      title: tx(slot.help) || "", "aria-pressed": String(slot.key === active)
    });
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
      loadActions();
    });
    bar.appendChild(tab);
  });
  return bar;
}

function loadActions() {
  if (!state.detail) return;
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  var actionSeq = ++state.actionSeq;
  function isCurrentDetail() {
    return actionSeq === state.actionSeq && detailSeq === state.detailSeq && kind === state.kind
      && state.selected === name && state.detail && state.detail.name === name;
  }
  var slotKey = currentActionSlot();
  apiOrPrefetched("/api/" + kind + "/" + encodeURIComponent(name) + "/actions" + (slotKey === "actions" ? "" : "?slot=" + encodeURIComponent(slotKey)))
    .then(function (body) {
      // A tab or definition can change while this request is in flight. Never render stale actions into the new detail.
      if (!isCurrentDetail()) return;
      var foldSummary = document.querySelector("#preview-fold > summary");
      if (foldSummary) {
        var stepCount = body.actions && body.actions.items ? body.actions.items.length : 0;
        foldSummary.textContent = stepCount ? t("ui.preview.titleSteps", { steps: tn("ui.count.step", stepCount) }) : t("ui.preview.title");
      }
      flowStore().actions[slotKey] = body.actions && body.actions.items ? body.actions.items : [];
      renderFlow();
      var previewHost = document.getElementById("action-preview-content") || document.getElementById("action-preview");
      if (previewHost) {
        previewHost.textContent = "";
        previewHost.appendChild(actionPreviewFromList(body.actions));
      }
      var host = document.getElementById("action-editor");
      if (!host) return;
      // A redraw of the same definition (a language switch, a reload) hands over what was typed in the action form.
      var carriedForm = state.carriedActionForm || null;
      state.carriedActionForm = null;
      host.textContent = "";
      host.appendChild(actionEditor(body.actions, name));
      restoreActionForm(carriedForm, body.actions);
      restoreValidationMarks();
      releaseDetailHeight();
    })
    .catch(function (error) {
      if (!isCurrentDetail()) return;
      releaseDetailHeight();
      handle(error);
    });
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
  var typeLabel = el("label", { text: t("ui.renderCommandForm.type"), for: "form-type-toggle" });
  // Type remains available for sequences too. When the type changes, submit only common command fields;
  // stale fields from the previous type may not be valid in the newly selected schema.
  var typeControl = el("div", { class: "type-control" }, [select, commandTypePicker(select, function () { submitForm(name, true); })]);
  typeRow.appendChild(typeLabel);
  typeRow.appendChild(typeControl);
  typeRow.appendChild(el("p", { class: "type-hint", text: t("ui.renderCommandForm.changingTypeChangesFields") }));
  wrap.appendChild(typeRow);

  // M36: no "Fields for <type>" heading: the picker right above already names the type
  var fieldHost = el("div", { id: "form-fields", class: "field-inputs" });
  orderFieldSpecs(form.fields || []).forEach(function (spec) {
    if (spec.key === "type") return;
    if (sequenceInvocationOnly && (spec.key === "actions" || spec.key === "enabled")) return;
    // M13F F4.2: console_command steps are a mapping edited in the Steps panel, never as text in this form.
    if (spec.key === "to-run") return;
    var input = createFieldControl(spec, {
      id: "field-" + spec.key, type: "text",
      placeholder: tx(spec.help) || (spec.required ? t("ui.field.requiredPlaceholder", { key: spec.key }) : spec.key), title: tx(spec.help) || ""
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
      text: tx(spec.label) || fieldWords(spec.key), for: "field-" + spec.key, title: spec.key, class: spec.required ? "required" : null
    }));
    var control = el("div", { class: "field-control" });
    control.appendChild(input);

    fieldHost.appendChild(control);
  });
  wrap.appendChild(fieldHost);

  // M13F F4.4: the parameter DSL is written in the command text; chips only show what the parser reads from it.
  if (form.parameters && form.parameters.length) {
    var chips = el("div", { class: "param-chips", "aria-label": t("ui.renderCommandForm.parametersReadFromCommand") }, [el("span", { class: "muted small", text: t("ui.renderCommandForm.parameters") })]);
    form.parameters.forEach(function (p) {
      chips.appendChild(el("span", { class: "badge muted mono", text: p.name + ":" + p.type + (p.optional ? "?" : "") }));
    });
    wrap.appendChild(chips);
  }

  // M13F F4.4: known fields the current type does not use. They stay in the file; removing one is explicit.
  if (form.inactiveFields && form.inactiveFields.length && form.canEditHere) {
    var inactive = el("div", { class: "inactive-fields" }, [
      el("h4", { class: "fields-title", text: t("ui.renderCommandForm.inactiveFieldsKeptFile") })
    ]);
    form.inactiveFields.forEach(function (f) {
      inactive.appendChild(el("div", { class: "inactive-row" }, [
        el("span", { class: "mono", text: f.key + ": " + (f.value || "") }),
        button(t("ui.stepEditor.remove"), false, function () {
          showConfirmDialog({
            title: t("ui.renderCommandForm.remove", { key: f.key }),
            message: t("ui.stepEditor.removedFromDraftOnly"),
            confirmLabel: t("ui.stepEditor.remove"), danger: true,
            onConfirm: function () { clearField(name, f.key); }
          });
        }, "danger")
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
}
// M36: a YAML key read as words when the schema gives no label ("max-uses" -> "Max uses")
function fieldWords(key) {
  var words = String(key || "").replace(/[-_]+/g, " ").trim();
  return words ? words.charAt(0).toUpperCase() + words.slice(1) : String(key || "");
}

function currentFormType() {
  var select = document.getElementById("form-type");
  return select ? select.value : null;
}

function collectFormFields(commonOnly) {
  var fields = {};
  var common = ["command", "aliases", "permission", "sound"];
  Array.prototype.forEach.call(document.querySelectorAll("#form-fields input, #form-fields textarea"), function (input) {
    if (input.id.indexOf("field-") !== 0 || input.value === "") return;
    var key = input.id.slice("field-".length);
    if (commonOnly && common.indexOf(key) < 0) return;
    fields[key] = input.value;
  });
  return fields;
}

function applyFormResult(resp, name) {
  state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
  // M10 add: when a new command's type becomes a sequence, its fields are edited with the block editor instead of the
  // command form, so re-render the whole detail (which then loads the action blocks).
  var newType = resp.form ? resp.form.type : null;
  var wasSequence = !!(state.detail && commandHas(state.detail, "action_list"));
  var isSequence = !!(resp.form && commandHas({ form: resp.form }, "action_list"));
  // Entering or leaving sequence changes the detail layout: refresh so the action editor is added/removed.
  if (newType && isSequence !== wasSequence) {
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
    var typeBadge = document.querySelector("#detail .detail-head .badge");
    if (typeBadge) typeBadge.textContent = newType;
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

function submitForm(name, commonOnly, quiet) {
  api("/api/commands/" + encodeURIComponent(name) + "/form", {
    method: "POST", body: { type: currentFormType(), fields: collectFormFields(!!commonOnly) }
  }).then(function (resp) {
    var restoreFocus = rememberFocus();
    applyFormResult(resp, name);
    restoreFocus();
    if (!quiet && resp.validation && resp.validation.ok) toast(t("ui.submitForm.fieldsSavedDraft"), "info");
  }).catch(function (error) { formError(error, { definition: name, area: "Command fields" }); });
}

function clearField(name, field) {
  api("/api/commands/" + encodeURIComponent(name) + "/field", {
    method: "POST", body: { field: field, clear: true }
  }).then(function (resp) {
    applyFormResult(resp, name);
  }).catch(function (error) {
    formError(error, { definition: name, area: "Command fields", field: field });
  });
}

function submitField(name, field, value) {
  api("/api/commands/" + encodeURIComponent(name) + "/field", {
    method: "POST", body: { field: field, value: value }
  }).then(function (resp) {
    applyFormResult(resp, name);
  }).catch(function (error) {
    formError(error, { definition: name, area: "Command fields", field: field, targetId: "field-" + field });
  });
}

// The M10c block editor: add, copy, remove, reorder and edit action blocks in the detached draft. Buttons post to the
// shared core operations and re-render from the server's response, so the view can never drift from the draft.
function actionEditor(alist, name) {
  var wrap = el("div", { class: "block-editor" });
  var items = (alist && alist.items) || [];
  var slotInfo = actionSlotInfo(currentActionSlot());
  wrap.appendChild(el("h3", { text: t("ui.actions.heading", { label: slotInfo ? tx(slotInfo.label) : t("ui.actions.title"), count: items.length }) }));
  wrap.appendChild(el("p", { id: "validation", class: "validation" }));

  var maxActions = Number(alist && alist.maxActions) || 0;
  var actionsFull = maxActions > 0 && items.length >= maxActions;
  // M36: the limit is mentioned only when it is near (80 % of it); far from it, it is noise
  if (maxActions && items.length >= Math.ceil(maxActions * 0.8)) wrap.appendChild(el("p", { class: "muted small action-count", text: t("ui.actionEditor.count", { count: items.length, max: maxActions }) }));
  var typeInfo = (alist && alist.typeInfo) || {};
  var list = el("ol", { class: "blocks" });
  items.forEach(function (item, i) {
    // M36: one line per action: its number, its kind in words and what it is set to. The line itself opens the action
    // for editing (in place); move, copy and remove sit at its end.
    var row = el("li", { id: "action-block-" + (i + 1), class: "block card effect-" + (item.effect || "other"), tabindex: "-1" });
    var info = typeInfo[item.type] || {};
    var typeWords = info.label ? tx(info.label) : fieldWords(item.type || "delay");
    var open = el("button", {
      type: "button", class: "block-open", "aria-label": t("ui.actionEditor.editAction", { i: (i + 1) }) + ": " + typeWords,
      title: (item.type || "") + (item.summary ? ": " + item.summary : ""),
      onclick: function () { if (formState.editIndex === item.index) resetForm(); else fillForm(item); }
    }, [
      el("span", { class: "block-icon", "aria-hidden": "true" }),
      el("span", { class: "block-type", text: typeWords }),
      el("span", { class: "preview mono", text: item.summary || "" })
    ]);
    var head = el("div", { class: "card-head" }, [stepBadge(i + 1, {}), open]);
    if (item.foreignFields && item.foreignFields.length) {
      // Keys this action type does not use: they stay in the file untouched. Said once, on hover, not as a line of its own.
      head.appendChild(el("span", { class: "block-flag", title: t("ui.actionEditor.kept", { foreignFields: item.foreignFields.join(", ") }), text: t("ui.actionEditor.keptShort") }));
    }
    row.appendChild(head);

    var moveUp = function () { mutate({ op: "move", index: i, delta: -1 }); };
    var moveDown = function () { mutate({ op: "move", index: i, delta: 1 }); };
    var copy = function () { mutate({ op: "copy", index: i }); };
    var remove = function () {
      showConfirmDialog({
        title: t("ui.actionEditor.removeAction", { i: (i + 1) }),
        message: t("ui.stepEditor.removedFromDraftOnly"),
        confirmLabel: t("ui.stepEditor.remove"),
        danger: true,
        onConfirm: function () { mutate({ op: "remove", index: i }); }
      });
    };
    var controls = el("div", { class: "block-controls", role: "toolbar", "aria-label": t("ui.actionEditor.actionTools", { i: (i + 1) }) }, [
      iconButton("up", t("ui.actionEditor.moveActionUp", { i: (i + 1) }), i === 0, moveUp),
      iconButton("down", t("ui.actionEditor.moveActionDown", { i: (i + 1) }), i === items.length - 1, moveDown),
      iconButton("copy", t("ui.actionEditor.copyAction", { i: (i + 1) }), actionsFull, copy),
      iconButton("trash", t("ui.actionEditor.removeAction2", { i: (i + 1) }), false, remove, true)
    ]);
    head.appendChild(controls);
    // M36d: on a phone the four buttons fold into one menu, so the row keeps its width for the action itself
    // (style.css shows one or the other); an item that cannot apply here is left out
    head.appendChild(el("div", { class: "block-menu" }, [actionMenu("action-menu-" + (i + 1), t("ui.actionEditor.actionTools", { i: (i + 1) }), [
      i > 0 ? { icon: "up", label: t("ui.actionEditor.menuMoveUp"), onSelect: moveUp } : null,
      i < items.length - 1 ? { icon: "down", label: t("ui.actionEditor.menuMoveDown"), onSelect: moveDown } : null,
      actionsFull ? null : { icon: "copy", label: t("ui.actionEditor.menuCopy"), onSelect: copy },
      { icon: "trash", label: t("ui.actionEditor.menuRemove"), danger: true, onSelect: remove }
    ])]));
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!items.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.actionEditor.noActionsYetAdd") }));
  if (actionsFull) wrap.appendChild(el("p", { class: "muted", role: "status", text: t("ui.actionEditor.limitReached", { count: items.length, max: maxActions }) }));
  else wrap.appendChild(addFold("action-add-fold", t("ui.actionForm.addAction"), actionForm(alist, name)));
  return wrap;
}

function button(label, disabled, onclick, extra, ariaLabel) {
  var node = el("button", { type: "button", class: "link" + (extra ? " " + extra : ""), text: label, onclick: onclick });
  if (ariaLabel) { node.setAttribute("aria-label", ariaLabel); node.title = ariaLabel; }
  if (disabled) node.disabled = true;
  return node;
}

var formState = { editIndex: null, currentSpecs: [] };

// A schema-driven add/edit form: the valid fields for the selected action type come from the shared ActionSchema.
function actionForm(alist, name) {
  var types = (alist && alist.types) || [];
  var schemas = (alist && alist.schemas) || {};
  // A new form never inherits the previous definition's "editing action N" state (that made Add act as an Edit).
  formState.editIndex = null;
  formState.editType = null;
  formState.clearButton = null;
  formState.title = null;
  if (!types.length) {
    formState.select = null;
    formState.submit = null;
    return el("p", { class: "muted", text: t("ui.actionForm.serverOfferedNoAction") });
  }
  var form = el("div", { class: "add-form" });
  var select = el("select", { id: "action-type" });
  types.forEach(function (type) {
    // M36: the kind in words, as on the action's own line; the id stays the value
    var optionInfo = ((alist && alist.typeInfo) || {})[type] || {};
    select.appendChild(el("option", { value: type, text: optionInfo.label ? tx(optionInfo.label) : type }));
  });
  select.addEventListener("change", function () {
    clearToasts("validation");
    clearValidationMarks({ area: "Action form" });
    formState.currentSpecs = schemas[select.value] || [];
    renderFieldInputs(formState.currentSpecs);
  });
  var formTitle = el("h4", { class: "form-title", text: t("ui.actionForm.addAction") });
  form.appendChild(formTitle);
  var typeRow = el("div", { class: "type-panel" });
  var typeLabel = el("label", { text: t("ui.renderCommandForm.type"), for: "action-type" });
  typeRow.appendChild(typeLabel);
  typeRow.appendChild(el("div", { class: "type-control" }, [select]));
  var typeHint = el("p", { class: "type-hint" });
  typeRow.appendChild(typeHint);
  form.appendChild(typeRow);
  // M17c: the chosen type's name and sentence (the same registry text as the Wiki), and a link to its Wiki entry.
  var typeInfo = (alist && alist.typeInfo) || {};
  var describeType = function () {
    typeHint.textContent = "";
    var info = typeInfo[select.value];
    if (info && info.label) {
      typeHint.appendChild(el("strong", { text: tx(info.label) }));
      typeHint.appendChild(document.createTextNode(" — " + tx(info.description || "") + " "));
      typeHint.appendChild(wikiReferenceLink("action-types", select.value));
      typeHint.appendChild(el("br"));
    }
    typeHint.appendChild(document.createTextNode(t("ui.actionForm.fieldsBelowDependAction")));
  };
  select.addEventListener("change", describeType);
  describeType();
  // M36: editing an action sets the type without a change event; the sentence under the picker follows it too
  formState.describeType = describeType;
  // M36: no "Fields for <type>" heading: the type picker right above names the type
  var fieldHost = el("div", { id: "action-fields", class: "field-inputs" });
  form.appendChild(fieldHost);
  form.appendChild(el("p", { id: "action-form-validation", class: "validation", role: "status" }));

  var submit = withIcon(el("button", { type: "button", class: "primary action-submit", text: t("ui.actionForm.addAction") }), "plus");
  submit.addEventListener("click", function () {
    var specs = schemas[select.value] || [];
    if (!updateActionFormValidity(specs)) {
      var missing = missingRequiredFields(specs);
      clearValidationMarks({ area: "Action form" });
      missing.forEach(function (spec) {
        var input = document.getElementById("field-" + spec.key);
        if (!input) return;
        markValidationTarget(input, "ERROR");
        toast(t("ui.actionForm.actionRequiredField", { value: select.value, key: spec.key }), "error", function () {
          focusValidationTarget(input, { area: "Action form" });
        }, "validation", input.id);
      });
      return;
    }
    clearToasts("validation");
    var fields = collectFields(specs);
    if (formState.editIndex === null) mutate({ op: "add", type: select.value, fields: fields });
    else mutate({ op: "edit", index: formState.editIndex, type: select.value, fields: fields });
  });
  var clearButton = button(t("ui.syncActionClearButton.resetFields"), false, function () { resetForm(); });
  clearButton.hidden = true;
  form.appendChild(el("div", { class: "form-actions" }, [submit, clearButton]));

  formState.select = select;
  formState.schemas = schemas;
  formState.submit = submit;
  formState.clearButton = clearButton;
  formState.title = formTitle;
  formState.currentSpecs = schemas[types[0]] || [];
  decorateSelect(select);
  typeLabel.setAttribute("for", "action-type-control");
  // The field inputs are rendered by mountActionForm() once this form is attached to the page; rendering here found no
  // #action-fields yet, so the default type showed no inputs at all.
  return form;
}

function syncActionClearButton() {
  var clear = formState.clearButton;
  if (!clear) return;
  var editing = formState.editIndex !== null;
  var hasValue = Array.prototype.some.call(document.querySelectorAll("#action-fields input, #action-fields textarea"), function (input) {
    return String(input.value || "").length > 0;
  });
  clear.textContent = (editing ? t("ui.syncActionClearButton.cancelEdit") : t("ui.syncActionClearButton.resetFields"));
  clear.hidden = !editing && !hasValue;
}

function renderFieldInputs(specs) {
  var host = document.getElementById("action-fields");
  if (!host) return;
  host.textContent = "";
  var fieldsTitle = document.getElementById("action-fields-title");
  if (fieldsTitle) fieldsTitle.textContent = t("ui.form.fieldsFor", { type: (formState.select && formState.select.value) || t("ui.form.thisType") });
  formState.currentSpecs = specs || [];
  orderFieldSpecs(formState.currentSpecs).forEach(function (spec) {
    var props = {
      id: "field-" + spec.key, type: "text",
      placeholder: tx(spec.help) || (spec.required ? t("ui.field.requiredPlaceholder", { key: spec.key }) : spec.key),
      title: tx(spec.help) || ""
    };
    if (spec.required) {
      props.required = "required";
      props["aria-required"] = "true";
    }
    var input = createFieldControl(spec, props, "");
    input.addEventListener("input", function () {
      clearValidationForInput(input);
      updateActionFormValidity(formState.currentSpecs);
      syncActionClearButton();
    });
    host.appendChild(el("label", { text: tx(spec.label) || fieldWords(spec.key), for: "field-" + spec.key, title: spec.key, class: spec.required ? "required" : null }));
    var control = el("div", { class: "field-control" });
    control.appendChild(input);

    host.appendChild(control);
  });
  updateActionFormValidity(formState.currentSpecs);
  syncActionClearButton();
}

function missingRequiredFields(specs) {
  return (specs || []).filter(function (spec) {
    if (!spec.required) return false;
    var input = document.getElementById("field-" + spec.key);
    return !input || !String(input.value || "").trim();
  });
}

function updateActionFormValidity(specs) {
  var missing = missingRequiredFields(specs);
  var host = document.getElementById("action-form-validation");
  if (host) {
    host.textContent = (missing.length ? t("ui.updateActionFormValidity.required", { key: missing.map(function (spec) { return spec.key; }).join(", ") }) : "");
    host.className = missing.length ? "validation warn" : "validation";
  }
  if (formState.submit) formState.submit.disabled = missing.length > 0;
  return missing.length === 0;
}

function collectFields(specs) {
  var fields = {};
  specs.forEach(function (spec) {
    var input = document.getElementById("field-" + spec.key);
    if (input && input.value !== "") fields[spec.key] = input.value;
  });
  return fields;
}

// quiet: a redraw restores the form; it does not move the page or the focus.
function fillForm(item, quiet) {
  formState.editIndex = item.index;
  formState.editType = item.type;
  var addFoldNode = document.getElementById("action-add-fold");
  if (addFoldNode) addFoldNode.open = true;
  if (formState.select) {
    formState.select.value = item.type;
    if (formState.select._selectUiSync) formState.select._selectUiSync();
    var specs = (formState.schemas || {})[item.type];
    if (!specs) {
      toast(t("ui.fillForm.unknownActionTypeShowing", { type: item.type }), "error");
      specs = Object.keys(item.fields || {}).map(function (k) { return { key: k }; });
    }
    renderFieldInputs(specs);
    if (formState.describeType) formState.describeType();
  }
  Object.keys(item.fields || {}).forEach(function (key) {
    var input = document.getElementById("field-" + key);
    if (input) { input.value = item.fields[key]; input.defaultValue = input.value; scheduleAutoGrow(input); }
  });
  if (!formState.select) return;
  var label = formState.submit;
  setButtonLabel(label, t("ui.fillForm.saveAction", { index: (item.index + 1) }));
  withIcon(label, "check");
  if (formState.title) formState.title.textContent = t("ui.fillForm.editAction", { index: (item.index + 1) });
  if (formState.clearButton) { formState.clearButton.textContent = t("ui.syncActionClearButton.cancelEdit"); formState.clearButton.hidden = false; }
  markEditingBlock(item.index);
  updateActionFormValidity(formState.currentSpecs);
  if (quiet) return;
  var firstInput = document.querySelector("#action-fields input, #action-fields textarea");
  if (firstInput) {
    if (firstInput.scrollIntoView) firstInput.scrollIntoView({ block: "center", behavior: scrollBehavior() });
    firstInput.focus({ preventScroll: true });
  }
}

function resetForm() {
  formState.editIndex = null;
  formState.editType = null;
  Array.prototype.forEach.call(document.querySelectorAll("#action-fields input, #action-fields textarea"), function (input) { input.value = ""; input.defaultValue = ""; scheduleAutoGrow(input); });
  if (formState.submit) { setButtonLabel(formState.submit, t("ui.actionForm.addAction")); withIcon(formState.submit, "plus"); }
  if (formState.title) formState.title.textContent = t("ui.actionForm.addAction");
  if (formState.clearButton) formState.clearButton.textContent = t("ui.syncActionClearButton.resetFields");
  markEditingBlock(null);
  updateActionFormValidity(formState.currentSpecs);
  syncActionClearButton();
}

// Highlight the block that the form is currently editing (null clears it).
function markEditingBlock(index) {
  Array.prototype.forEach.call(document.querySelectorAll("#action-editor .block.editing"), function (node) {
    node.classList.remove("editing");
    node.removeAttribute("aria-current");
  });
  var form = document.querySelector("#action-editor .add-form");
  var fold = document.getElementById("action-add-fold");
  var block = typeof index === "number" ? document.getElementById("action-block-" + (index + 1)) : null;
  // M36: the action being edited opens in place: the one action form moves into its line, and back to "Add action"
  // when the edit ends. The form keeps its controls and their values; only its place changes.
  if (form && block) {
    if (form.parentNode !== block) block.appendChild(form);
    if (fold) fold.classList.add("is-lent");
  } else if (form && fold && form.parentNode !== fold) {
    fold.appendChild(form);
    fold.classList.remove("is-lent");
  }
  var opener = document.querySelectorAll("#action-editor .block-open");
  Array.prototype.forEach.call(opener, function (node) { node.setAttribute("aria-expanded", "false"); });
  if (!block) return;
  block.classList.add("editing");
  block.setAttribute("aria-current", "true");
  var own = block.querySelector(".block-open");
  if (own) own.setAttribute("aria-expanded", "true");
}

// What the user typed into the "Add action" form, so a move/copy/remove (which redraws the editor) does not wipe it.
function captureActionFormDraft() {
  if (!formState.select || !document.body.contains(formState.select) || formState.editIndex !== null) return null;

  // Only carry the Add-action form across a redraw if the operator actually changed a field/type. Capturing the
  // untouched schema defaults and restoring them into fresh controls used to mark those controls dirty and trigger
  // a false "Discard unsaved input?" prompt on the next definition selection.
  var dirtyFields = document.querySelectorAll("#action-fields [data-unsaved-input='true']");
  var selectDirty = formState.select.getAttribute("data-unsaved-input") === "true";
  if (!dirtyFields.length && !selectDirty) return null;

  var values = {};
  Array.prototype.forEach.call(document.querySelectorAll("#action-fields input, #action-fields textarea"), function (input) { values[input.id] = input.value; });
  return { type: formState.select.value, values: values };
}

// The action form as it is now, for a redraw of the whole definition: the Add form's typed values, or the action being
// edited (its index) with every value in its fields. Null when the form is closed or untouched.
function captureActionFormForRedraw() {
  if (!formState.select || !document.body.contains(formState.select)) return null;
  if (formState.editIndex === null || formState.editIndex === undefined) return captureActionFormDraft();
  var values = {};
  Array.prototype.forEach.call(document.querySelectorAll("#action-fields input, #action-fields textarea"), function (input) { values[input.id] = input.value; });
  return { editIndex: formState.editIndex, values: values };
}

function restoreActionForm(carried, actions) {
  if (!carried || carried.editIndex === null || carried.editIndex === undefined) { mountActionForm(carried); return; }
  mountActionForm(null);
  var items = (actions && actions.items) || [];
  var item = items.filter(function (candidate) { return candidate && candidate.index === carried.editIndex; })[0] || items[carried.editIndex];
  if (!item) return;
  fillForm(item, true);
  Object.keys(carried.values || {}).forEach(function (id) {
    var input = document.getElementById(id);
    if (!input || input.value === carried.values[id]) return;
    input.value = carried.values[id];
    scheduleAutoGrow(input);
    syncUnsavedInputMarker(input);
  });
  updateActionFormValidity(formState.currentSpecs);
}

// Render the field inputs of a freshly attached action form and optionally restore a captured draft into it.
function mountActionForm(carry) {
  if (!formState.select) return;
  if (carry && carry.type && formState.schemas && formState.schemas[carry.type]) {
    formState.select.value = carry.type;
    if (formState.select._selectUiSync) formState.select._selectUiSync();
    formState.currentSpecs = formState.schemas[carry.type];
  }
  renderFieldInputs(formState.currentSpecs);
  if (carry && carry.values && Object.keys(carry.values).length) {
    var carryFold = document.getElementById("action-add-fold");
    if (carryFold) carryFold.open = true;
  }
  if (carry && carry.values) {
    Object.keys(carry.values).forEach(function (id) {
      var input = document.getElementById(id);
      if (input) {
        input.value = carry.values[id];
        scheduleAutoGrow(input);
        syncUnsavedInputMarker(input);
      }
    });
    updateActionFormValidity(formState.currentSpecs);
  }
}

// The editor is redrawn after every mutation, which drops keyboard focus; put it back where the user was working.
function focusAfterMutation(body, count) {
  var target = null;
  if (body.op === "move" && typeof body.index === "number") {
    var block = document.getElementById("action-block-" + (body.index + body.delta + 1));
    var buttons = block ? block.querySelectorAll(".block-controls button") : [];
    var preferred = buttons[body.delta < 0 ? 0 : 1];
    var other = buttons[body.delta < 0 ? 1 : 0];
    target = preferred && !preferred.disabled ? preferred : other;
  } else if (body.op === "remove" && count > 0 && typeof body.index === "number") {
    target = document.getElementById("action-block-" + Math.min(body.index + 1, count));
  }
  if (target && typeof target.focus === "function") target.focus();
}

function mutate(body) {
  if (!state.detail) { toast(t("ui.nestedMutate.selectDefinitionFirst"), "error"); return; }
  if (state.busy) return;
  state.busy = true;
  state.actionSeq++;
  setBusy(true);
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  var mutateSlot = currentActionSlot();
  body.slot = mutateSlot;
  api("/api/" + kind + "/" + encodeURIComponent(name) + "/actions", { method: "POST", body: body })
    .then(function (resp) {
      // The server mutation belongs to the captured definition, but its response must not overwrite another tab's DOM.
      state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
      var isCurrentDetail = detailSeq === state.detailSeq && state.kind === kind
        && state.selected === name && state.detail && state.detail.name === name;
      if (isCurrentDetail) {
        // Keep the user's half-typed "Add action" input through move/copy/remove; after add/edit keep only the chosen type.
        var carry = null;
        if (body.op === "add" && formState.select && document.body.contains(formState.select)) carry = { type: formState.select.value, values: {} };
        else if (body.op !== "edit") carry = captureActionFormDraft();
        // Must target the content slot only: #action-preview also holds the sequence invocation form.
        var previewHost = document.getElementById("action-preview-content");
        if (previewHost) {
          previewHost.textContent = "";
          previewHost.appendChild(actionPreviewFromList(resp.actions));
        }
        var host = document.getElementById("action-editor");
        if (host) {
          host.textContent = "";
          host.appendChild(actionEditor(resp.actions, name));
          mountActionForm(carry);
          focusAfterMutation(body, ((resp.actions && resp.actions.items) || []).length);
        }
        if (state.detail && mutateSlot === "actions") state.detail.actions = Array.isArray(resp.actions && resp.actions.items) ? resp.actions.items : state.detail.actions;
        renderDependencyTree(state.detail, state.kind, document.getElementById("dependency-tree-host"));
        showValidation(resp.validation, {
          definition: name,
          area: "Action form",
          actionIndex: typeof body.index === "number" ? body.index + 1 : null
        });
      }
      renderDraftPanel();
      hideReview();
    })
    .catch(function (error) {
      var isCurrentDetail = detailSeq === state.detailSeq && state.kind === kind
        && state.selected === name && state.detail && state.detail.name === name;
      if (isCurrentDetail) formError(error, {
        definition: name,
        area: "Action form",
        actionIndex: typeof body.index === "number" ? body.index + 1 : null
      });
      else if (error && error.status === 401) fail(error);
    })
    .then(function () { state.busy = false; setBusy(false); });
}
