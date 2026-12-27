"use strict";

// Editors: steps and subcommands, action lists and slots, the command form and the action form.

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

// Opens it, also one that a full list keeps away: text somebody typed in it is not lost out of sight.
function openAddFold(id) {
  var fold = document.getElementById(id);
  if (!fold) return;
  fold.hidden = false;
  fold.open = true;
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
      return tool.off ? null : { icon: tool.icon, label: words[tool.icon], danger: tool.icon === "trash", onSelect: tool.run };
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
// again by its id, a control without one by its place in the nearest part of the page that has one. The answer is false
// while that part is not drawn yet.
var CAN_FOCUS = "a[href], button, input, select, textarea, summary, [tabindex]";
function rememberFocus() {
  var detail = document.getElementById("detail"), active = document.activeElement;
  if (!detail || !active || active === detail || !detail.contains(active)) return function () { return true; };
  var id = active.id, looks = active.tagName + " " + active.className;
  var part = active.parentNode.closest("[id]"), partId = part.id;
  var place = Array.prototype.indexOf.call(part.querySelectorAll(CAN_FOCUS), active);
  var start = null, end = null;
  try { start = active.selectionStart; end = active.selectionEnd; } catch (e) { /* not a text control */ }
  return function () {
    if (document.activeElement && document.activeElement !== document.body) return true; // someone has gone on meanwhile
    var next = id ? document.getElementById(id) : null;
    if (!next) {
      var again = document.getElementById(partId);
      next = again ? again.querySelectorAll(CAN_FOCUS)[place] : null;
      if (!next || next.tagName + " " + next.className !== looks) return false;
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
  var flowData = flowStore();
  if (which === "steps") {
    flowData.steps = (data.steps || []).map(function (step) { return { label: String((step.fields && step.fields.command) || step.key || "step") }; });
  } else {
    flowData.subs = (data.children || []).map(function (child) { return String(child.name || ""); }).filter(Boolean);
    flowData.subsOdd = !!data.malformed;
  }
  renderFlow();
  if (which === "subcommands") {
    var fold = document.getElementById("sub-fold");
    var count = (data.children || []).length;
    if (fold && (count || nestedState.subEdit) && fold.classList.contains("is-collapsed")) stageSetOpen(fold, true);
  }
  var plainList = host.closest(".timeline");
  if (plainList) {
    var rows = (which === "steps" ? data.steps : data.children) || [];
    plainList.hidden = !rows.length && !data.malformed;
    plainList.querySelector("h3").textContent = t("ui.actions.heading", { label: fieldLabel(which === "steps" ? "to-run" : "subcommands"), count: rows.length });
  }
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "nested-" + which);
  host.textContent = "";
  host.appendChild(which === "steps" ? stepEditor(data, name) : subcommandEditor(data, name));
  decorateSelects(host.querySelectorAll("select"));
  reportRestoredInputs(restoreUnsavedInputs(host, carried));
  consumeCarriedInputs("nested-" + which);
  resumeFocus();
}

// first: an operation that goes before this one (a new name before the new fields); the page is drawn again after both.
function nestedMutate(which, body, onDone, first) {
  if (!state.detail) { toast(t("ui.nestedMutate.selectDefinitionFirst"), "error"); return; }
  if (state.busy) return;
  state.busy = true;
  setBusy(true);
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  function send(operation) {
    return api("/api/" + kind + "/" + encodeURIComponent(name) + "/" + which, { method: "POST", body: operation }).then(function (resp) {
      state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
      return resp;
    });
  }
  var firstDone = false;
  (first ? send(first).then(function () { firstDone = true; return send(body); }) : send(body))
    .then(function (resp) {
      var current = detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name;
      if (current) {
        if (onDone) onDone();
        // A submitted form is committed: its typed text must not come back as "unsaved" after the redraw.
        if (body.op === "add" || body.op === "edit" || body.op === "rename") discardUnsavedInputs(document.getElementById("nested-" + which));
        if (body.op === "add") foldAway(nestedFold(which));
        renderNested(which, resp[which], name);
        if (body.op === "add") focusAddFold(nestedFold(which));
        showValidation(resp.validation, { definition: name, area: which === "steps" ? "Steps" : "Subcommands", validationHostId: "nested-" + which + "-validation" });
      }
      renderDraftPanel();
      hideReview();
    })
    .catch(function (error) {
      var current = detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name;
      if (current) formError(error, { definition: name, area: which === "steps" ? "Steps" : "Subcommands" });
      else if (error && error.status === 401) fail(error);
      // The new name is in the draft, the new fields are not: read the list again under that name, with the typed text kept.
      if (current && firstDone) { nestedState.subEdit = first.to; loadNested(which); }
    })
    .then(function () { state.busy = false; setBusy(false); });
}

function nestedFold(which) { return which === "steps" ? "step-add-fold" : "sub-add-fold"; }

// Cancel in the form of a step or a subcommand: the row closes, or the Add form empties and gives its button back.
function cancelNested(which, data, name, rowId) {
  nestedState[which === "steps" ? "stepEdit" : "subEdit"] = null;
  discardUnsavedInputs(document.getElementById("nested-" + which));
  if (!rowId) foldAway(nestedFold(which));
  renderNested(which, data, name);
  var opener = rowId ? document.getElementById(rowId) : null;
  if (opener) opener.querySelector(".block-open").focus({ preventScroll: true });
  else focusAddFold(nestedFold(which));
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
  return [el("label", { text: fieldLabel(field), for: forId, title: field.key || field, class: required ? "required" : null }), el("div", { class: "field-control" }, [field.formatted ? textTools(control, function () { return { player: true, own: textTyped("sub-field-command") }; }) : null, control, fieldOffers(field, control), fieldHint(field)])];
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

// The fields of the subcommand form (a drop-down's own search or button is not one).
var SUB_FIELDS = "input[id^='sub-field-'], textarea[id^='sub-field-'], select[id^='sub-field-']";

function subcommandEditor(data, name) {
  var wrap = el("div", { class: "block-editor" });
  var children = data.children || [];
  wrap.appendChild(el("p", { id: "nested-subcommands-validation", class: "validation" }));
  if (data.malformed) {
    wrap.appendChild(el("p", { class: "muted", text: t("ui.subcommandEditor.subcommandsFileNotMapping") }));
    return wrap;
  }
  var list = numberColumn(el("ol", { class: "blocks nested-blocks" }), children.length);
  var editingRow = null;
  children.forEach(function (child, i) {
    var editingThis = nestedState.subEdit === child.name;
    var head = el("div", { class: "card-head" }, [
      stepBadge(i + 1, {}),
      el(data.canEdit ? "button" : "div", {
        type: data.canEdit ? "button" : null, class: "block-open" + (data.canEdit ? "" : " is-static"), "aria-expanded": data.canEdit ? String(editingThis) : null, "aria-label": data.canEdit ? t("ui.subcommandEditor.edit", { name: child.name }) : null,
        title: child.name + (child.type ? ": " + typeFullName(child.type, "commands") : ""), "aria-description": data.canEdit ? otherKeysWords(child.foreign) : null,
        onclick: data.canEdit ? function () { nestedState.subEdit = editingThis ? null : child.name; renderNested("subcommands", data, name); } : null,
      }, [
        el("span", { class: "block-icon", "aria-hidden": "true" }),
        el("span", { class: "block-type mono", text: child.name }),
        el("span", { class: "preview mono", text: (child.fields && child.fields.command) || "" }),
        otherKeysFlag(child.foreign),
        el("span", { class: "block-meta", text: child.type ? typeShortName(child.type) : t("ui.listItem.noType") })
      ])
    ]);
    var row = el("li", { id: "sub-row-" + child.name, class: "block card" + (editingThis ? " editing" : ""), tabindex: "-1", "data-command-type": child.type || "" }, [head]);
    if (editingThis) editingRow = row;
    if (child.inactive && child.inactive.length) {
      row.appendChild(el("p", { class: "block-note", title: child.inactive.join(", "), text: t("ui.subcommandEditor.inactiveKeptParserIgnores", { inactive: child.inactive.map(fieldLabel).join(", ") }) }));
    }
    if (data.canEdit) addRowTools(row, children.length, function () {
      return rowTools("sub-menu-" + (i + 1), t("ui.subcommandEditor.subcommandTools", { name: child.name }), [
        { icon: "up", label: t("ui.subcommandEditor.moveUp", { name: child.name }), off: i === 0, run: function () { nestedMutate("subcommands", { op: "move", child: child.name, delta: -1 }); } },
        { icon: "down", label: t("ui.subcommandEditor.moveDown", { name: child.name }), off: i === children.length - 1, run: function () { nestedMutate("subcommands", { op: "move", child: child.name, delta: 1 }); } },
        { icon: "trash", label: t("ui.subcommandEditor.remove", { name: child.name }), run: function () {
          confirmDraftRemoval(t("ui.subcommandEditor.removeSubcommand", { name: child.name }), function () { nestedMutate("subcommands", { op: "remove", child: child.name }); });
        } }
      ]);
    });
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!children.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.subcommandEditor.noSubcommands") }));
  if (!data.canEdit) return wrap;

  var editing = children.filter(function (c) { return c.name === nestedState.subEdit; })[0] || null;
  if (!editing) nestedState.subEdit = null;
  var nameInput = el("input", { id: "sub-name", type: "text", placeholder: t("ui.definitionOps.renameUse") });
  nameInput.value = editing ? editing.name : "";
  nameInput.defaultValue = nameInput.value;
  var typeWords = Object.create(null);
  (data.types || []).forEach(function (type) { typeWords[type] = typeLabel(type, "commands"); });
  var typeSelect = nestedSelect("sub-type", data.types || [], editing ? editing.type : (data.types || [])[0], typeWords);
  var fieldHost = el("div", { id: "sub-fields", class: "field-inputs" });
  var typed = Object.create(null);
  function drawFields() {
    // A field both types have keeps its text when the type changes.
    Array.prototype.forEach.call(fieldHost.querySelectorAll(SUB_FIELDS), function (input) { typed[input.id.slice("sub-field-".length)] = input.value; });
    fieldHost.textContent = "";
    var specs = (data.schemas && data.schemas[typeSelect.value]) || [];
    // What the subcommand does comes first; whether it is on is the last question.
    specs.filter(function (spec) { return spec.key !== "enabled"; }).concat(specs.filter(function (spec) { return spec.key === "enabled"; })).forEach(function (spec) {
      if (spec.structured) {
        fieldHost.appendChild(el("p", { class: "muted small", title: spec.key, text: t("ui.subcommandEditor.keptAsStoredNot", { key: fieldLabel(spec) }) }));
        return;
      }
      var input = createFieldControl(spec, { id: "sub-field-" + spec.key, type: "text", placeholder: fieldPlaceholder(spec), title: tx(spec.help) || "" },
        str(editing && editing.fields && editing.fields[spec.key]));
      if (typed[spec.key] !== undefined) input.value = typed[spec.key];
      nestedField(spec, "sub-field-" + spec.key, input, spec.required).forEach(function (node) { fieldHost.appendChild(node); });
      scheduleAutoGrow(input);
    });
    watchSeveral(specs, "sub-field-");
  }
  typeSelect.addEventListener("change", drawFields);
  drawFields();
  var form = el("div", { class: "add-form" }, [
    el("h4", { class: "form-title", text: t("ui.subcommandEditor.addSubcommand") }),
    el("div", { class: "field-inputs" }, nestedField("name", "sub-name", nameInput, true).concat(nestedField("type", "sub-type", typeSelect))),
    fieldHost
  ]);
  var save = withIcon(el("button", { type: "button", class: "primary", text: (editing ? t("ui.subcommandEditor.saveSubcommand") : t("ui.subcommandEditor.addSubcommand")) }), editing ? "check" : "plus");
  save.addEventListener("click", function () {
    var fields = {};
    var changed = !!editing && typeSelect.value !== editing.type;
    // An edit also sends its empty fields, so one that was emptied leaves the subcommand.
    Array.prototype.forEach.call(fieldHost.querySelectorAll(SUB_FIELDS), function (input) {
      if (editing || input.value !== "") fields[input.id.slice("sub-field-".length)] = input.value;
      if (input.value !== controlBaseline(input)) changed = true;
    });
    var wanted = nameInput.value.trim();
    var close = function () { nestedState.subEdit = null; };
    if (!editing) { nestedMutate("subcommands", { op: "add", child: wanted, type: typeSelect.value, fields: fields }, close); return; }
    // A new name is its own operation on the server: the subcommand keeps its place and every key.
    var rename = wanted === editing.name ? null : { op: "rename", child: editing.name, to: wanted };
    if (rename && !changed) nestedMutate("subcommands", rename, close);
    else nestedMutate("subcommands", { op: "edit", child: wanted, type: typeSelect.value, fields: fields }, close, rename);
  });
  form.appendChild(el("div", { class: "form-actions" }, [
    save, button(t("ui.common.cancel"), false, function () { cancelNested("subcommands", data, name, editing ? "sub-row-" + editing.name : null); })
  ]));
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
      actionsCounted(slotKey, (body.actions && body.actions.items) || []);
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
      resumeFocus();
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
  wrap.appendChild(typeRow);

  // M36: no "Fields for <type>" heading: the picker right above already names the type
  var fieldHost = el("div", { id: "form-fields", class: "field-inputs" });
  (form.fields || []).forEach(function (spec) {
    // The picker above names the type; the switch in the head of the page turns the command on and off; its actions and
    // its steps have their own lists, they are never text in this form.
    if (spec.key === "type" || spec.key === "enabled" || isListSpec(spec)) return;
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
    fieldHost.appendChild(el("div", { class: "field-control" }, [spec.formatted ? textTools(input, textPlaceHere) : null, input, fieldOffers(spec, input), spec.key === "command" ? parameterList(form.parameters) : null]));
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

// M13F F4.4: what the parser reads from the command text, under the field it is written in: each [name:type] and what
// the player gives for it.
function parameterList(parameters) {
  if (!parameters || !parameters.length) return null;
  return el("ul", { class: "param-list", "aria-label": t("ui.renderCommandForm.parametersReadFromCommand") }, parameters.map(function (p) {
    var takes = i18nLookup("ui.paramType." + p.type) || p.type;
    return el("li", { title: "[" + p.name + ":" + p.type + (p.optional ? "?" : "") + "]" }, [
      el("code", { text: p.name }), el("span", { text: p.optional ? t("ui.paramType.optional", { type: takes }) : takes })
    ]);
  }));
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
  var common = ["command", "aliases", "permission", "cooldown", "sound"];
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

// The M10c block editor: add, copy, remove, reorder and edit action blocks in the detached draft. Buttons post to the
// shared core operations and re-render from the server's response, so the view can never drift from the draft.
function actionEditor(alist, name) {
  var wrap = el("div", { class: "block-editor" });
  var items = (alist && alist.items) || [], lines = animListed(items);
  var slotInfo = actionSlotInfo(currentActionSlot());
  wrap.appendChild(el("h3", { text: t("ui.actions.heading", { label: slotInfo ? tx(slotInfo.label) : t("ui.actions.title"), count: items.length }) }));
  wrap.appendChild(el("p", { id: "validation", class: "validation" }));

  var maxActions = Number(alist && alist.maxActions) || 0;
  var actionsFull = maxActions > 0 && items.length >= maxActions;
  // M36: the limit is mentioned only when it is near (80 % of it); far from it, it is noise
  if (maxActions && items.length >= Math.ceil(maxActions * 0.8)) wrap.appendChild(el("p", { class: "muted small action-count", text: t("ui.actionEditor.count", { count: items.length, max: maxActions }) }));
  var typeInfo = (alist && alist.typeInfo) || {};
  var list = numberColumn(el("ol", { class: "blocks" }), items.length);
  items.forEach(function (item, i) {
    // M36: one line per action: its number, its kind in words and what it is set to. The line itself opens the action
    // for editing (in place); move, copy and remove sit at its end.
    var row = el("li", { id: "action-block-" + (i + 1), class: "block card effect-" + (item.effect || "other"), "data-action-type": item.type, tabindex: "-1" });
    var typeWords = actionTypeWords(item.type, typeInfo[item.type]), moves = item.type === "animation"; // it is made in a creator of its own
    var open = el("button", {
      type: "button", class: "block-open", "aria-label": t("ui.actionEditor.editAction", { i: (i + 1) }) + ": " + typeWords,
      title: actionHover(item, lines[i]), "aria-description": otherKeysWords(item.foreignFields), "aria-haspopup": moves ? "dialog" : null,
      onclick: function () { if (moves) animOpen(items, i); else if (formState.editIndex === item.index) cancelActionForm(); else fillForm(item); }
    }, [
      el("span", { class: "block-icon", "aria-hidden": "true" }),
      el("span", { class: "block-type", text: typeWords }),
      el("span", { class: "preview mono", text: lines[i] }),
      otherKeysFlag(item.foreignFields)
    ]);
    row.appendChild(el("div", { class: "card-head" }, [stepBadge(i + 1, {}), open]));
    addRowTools(row, items.length, function () {
      return rowTools("action-menu-" + (i + 1), t("ui.actionEditor.actionTools", { i: (i + 1) }), [
        { icon: "up", label: t("ui.actionEditor.moveActionUp", { i: (i + 1) }), off: i === 0, run: function () { mutate({ op: "move", index: i, delta: -1 }); } },
        { icon: "down", label: t("ui.actionEditor.moveActionDown", { i: (i + 1) }), off: i === items.length - 1, run: function () { mutate({ op: "move", index: i, delta: 1 }); } },
        { icon: "copy", label: t("ui.actionEditor.copyAction", { i: (i + 1) }), off: actionsFull, run: function () { mutate({ op: "copy", index: i }); } },
        { icon: "trash", label: t("ui.actionEditor.removeAction2", { i: (i + 1) }), run: function () {
          confirmDraftRemoval(t("ui.actionEditor.removeAction", { i: (i + 1) }), function () { mutate({ op: "remove", index: i }); });
        } }
      ]);
    });
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!items.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.actionEditor.noActionsYetAdd") }));
  if (actionsFull) wrap.appendChild(el("p", { class: "muted", role: "status", text: t("ui.actionEditor.limitReached", { count: items.length, max: maxActions }) }));
  // An action is edited in this form too, so a full list has it as well; only "Add action" waits until there is room.
  var add = addFold("action-add-fold", t("ui.actionForm.addAction"), actionForm(alist, name));
  if (actionsFull) { add.classList.add("is-full"); add.open = false; add.hidden = true; }
  wrap.appendChild(add);
  return wrap;
}

function button(label, disabled, onclick, extra, ariaLabel) {
  var node = el("button", { type: "button", class: "link" + (extra ? " " + extra : ""), text: label, onclick: onclick });
  if (ariaLabel) { node.setAttribute("aria-label", ariaLabel); node.title = ariaLabel; }
  if (disabled) node.disabled = true;
  return node;
}

var formState = { editIndex: null, currentSpecs: [] };
// The fields of the action form, whatever control each one is. Their ids are their own: the command form on the same page
// can have a field of the same name (a sequence command has its "command" and "sound", and so do two kinds of action).
var ACTION_FIELDS = "#action-fields input[id^='action-field-'], #action-fields textarea[id^='action-field-'], #action-fields select[id^='action-field-']";
function actionFieldId(key) { return "action-field-" + key; }
function actionControl(key) { return document.getElementById(actionFieldId(key)); }

// A schema-driven add/edit form: the valid fields for the selected action type come from the shared ActionSchema.
function actionForm(alist, name) {
  var types = (alist && alist.types) || [];
  var schemas = (alist && alist.schemas) || {};
  // A new form never inherits the previous definition's "editing action N" state (that made Add act as an Edit).
  formState.editIndex = null;
  formState.editType = null;
  formState.title = null;
  formState.items = (alist && alist.items) || [];
  if (!types.length) {
    formState.select = null;
    formState.submit = null;
    return el("p", { class: "muted", text: t("ui.actionForm.serverOfferedNoAction") });
  }
  var form = el("div", { class: "add-form" });
  var select = el("select", { id: "action-type" });
  var typeInfo = (alist && alist.typeInfo) || {};
  // M36: the kind in words, as on the action's own line; the id stays the value
  types.forEach(function (type) { select.appendChild(el("option", { value: type, text: actionTypeWords(type, typeInfo[type]) })); });
  select.addEventListener("change", function () {
    clearToasts("validation");
    clearValidationMarks({ area: "Action form" });
    var typed = collectFields(formState.currentSpecs), before = formState.type;
    formState.currentSpecs = schemas[select.value] || [];
    renderFieldInputs(formState.currentSpecs);
    // A field both types have keeps its text: a chat message turned into an action bar is not typed again.
    formState.currentSpecs.forEach(function (spec) {
      var input = typed[spec.key] ? actionControl(spec.key) : null;
      if (!input) return;
      input.value = typed[spec.key];
      if (input._selectUiSync) input._selectUiSync();
      scheduleAutoGrow(input);
      syncUnsavedInputMarker(input);
    });
    updateActionFormValidity(formState.currentSpecs);
    if (select.value === "animation") {
      var from = ANIM_FROM[before] || (typed.message ? ANIM_FROM.actionbar : null); // what was typed already moves then
      animOpen(formState.items, formState.editIndex, from && Object.keys(typed).length ? from(typed) : null);
    }
  });
  var formTitle = el("h4", { class: "form-title", text: t("ui.actionForm.addAction") });
  form.appendChild(formTitle);
  var typeRow = el("div", { class: "type-panel" });
  var typeCaption = el("label", { text: t("ui.renderCommandForm.type"), for: "action-type" });
  typeRow.appendChild(typeCaption);
  typeRow.appendChild(el("div", { class: "type-control" }, [select]));
  var typeHint = el("p", { class: "type-hint" });
  typeRow.appendChild(typeHint);
  form.appendChild(typeRow);
  // M17c: what the chosen type does (the same registry text as the Wiki), its id and a link to its Wiki entry.
  var describeType = function () {
    var info = typeInfo[select.value];
    var sentence = info ? tx(info.description || "") : select.value === "delay" ? t("ui.actionForm.waitHint") : "";
    typeHint.textContent = sentence;
    typeHint.appendChild(el("span", { class: "type-links" }, [
      el("code", { class: "type-id", text: select.value }), info ? wikiReferenceLink("action-types", select.value) : null
    ]));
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
        var input = actionControl(spec.key);
        if (!input) return;
        markValidationTarget(input, "ERROR");
        toast(t("ui.actionForm.actionRequiredField", { type: actionTypeWords(select.value, typeInfo[select.value]), field: fieldLabel(spec) }), "error", function () {
          focusValidationTarget(input, { area: "Action form" });
        }, "validation", input.id);
      });
      return;
    }
    clearToasts("validation");
    var editing = formState.editIndex !== null;
    var fields = collectFields(specs, editing);
    if (!editing) mutate({ op: "add", type: select.value, fields: fields });
    else mutate({ op: "edit", index: formState.editIndex, type: select.value, fields: fields });
  });
  // the way from a text that stands still to one that moves
  formState.move = withIcon(el("button", { type: "button", id: "action-move", class: "link action-move", text: t("ui.animation.move"), title: t("ui.animation.moveTitle"), onclick: function () {
    animOpen(formState.items, formState.editIndex, ANIM_FROM[select.value](collectFields(formState.currentSpecs, true)));
  } }), "motion");
  form.appendChild(el("div", { class: "form-actions" }, [submit, button(t("ui.common.cancel"), false, cancelActionForm), formState.move]));

  formState.select = select;
  formState.schemas = schemas;
  formState.submit = submit;
  formState.title = formTitle;
  formState.currentSpecs = schemas[types[0]] || [];
  decorateSelect(select);
  typeCaption.setAttribute("for", "action-type-control");
  // The field inputs are rendered by mountActionForm() once this form is attached to the page; rendering here found no
  // #action-fields yet, so the default type showed no inputs at all.
  return form;
}

// stored: the values of the action being edited; without them the form is an empty one.
function renderFieldInputs(specs, stored) {
  var host = document.getElementById("action-fields");
  if (!host) return;
  host.textContent = "";
  // an animation has no fields here: its creator opens instead, and again from this button
  var type = formState.type = formState.select ? formState.select.value : "", moves = type === "animation";
  formState.currentSpecs = moves ? [] : specs || [];
  if (formState.submit) formState.submit.classList.toggle("hidden", moves);
  if (formState.move) formState.move.hidden = !ANIM_FROM[type] || !(formState.schemas || {}).animation;
  if (moves) host.appendChild(el("div", { class: "action-creator" }, [withIcon(el("button", { type: "button", id: "action-creator", class: "primary", text: t("ui.animation.open"), onclick: function () { animOpen(formState.items, formState.editIndex); } }), "motion")]));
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
    host.appendChild(el("div", { class: "field-control" }, [spec.formatted ? textTools(input, function () { return textPlaceHere(currentActionSlot()); }) : null, input, fieldOffers(spec, input), fieldHint(spec)]));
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

// quiet: a redraw restores the form; it does not move the page or the focus.
function fillForm(item, quiet) {
  formState.editIndex = item.index;
  formState.editType = item.type;
  if (!formState.select) return;
  formState.select.value = item.type;
  if (formState.select._selectUiSync) formState.select._selectUiSync();
  var specs = (formState.schemas || {})[item.type];
  if (!specs) {
    toast(t("ui.fillForm.unknownActionTypeShowing", { type: item.type }), "error");
    specs = Object.keys(item.fields || {}).map(function (k) { return { key: k }; });
  }
  renderFieldInputs(specs, item.fields);
  if (formState.describeType) formState.describeType();
  var label = formState.submit;
  setButtonLabel(label, t("ui.fillForm.saveAction", { index: (item.index + 1) }));
  withIcon(label, "check");
  if (formState.title) formState.title.textContent = t("ui.fillForm.editAction", { index: (item.index + 1) });
  markEditingBlock(item.index);
  updateActionFormValidity(formState.currentSpecs);
  if (quiet) return;
  var firstInput = document.querySelector("#action-fields input, #action-fields textarea, #action-fields .select-trigger");
  if (firstInput) {
    if (firstInput.scrollIntoView) firstInput.scrollIntoView({ block: "center", behavior: scrollBehavior() });
    firstInput.focus({ preventScroll: true });
  }
}

function resetForm() {
  formState.editIndex = null;
  formState.editType = null;
  Array.prototype.forEach.call(document.querySelectorAll(ACTION_FIELDS), function (input) { setControlBaseline(input, ""); scheduleAutoGrow(input); });
  if (formState.submit) { setButtonLabel(formState.submit, t("ui.actionForm.addAction")); withIcon(formState.submit, "plus"); }
  if (formState.title) formState.title.textContent = t("ui.actionForm.addAction");
  markEditingBlock(null);
  updateActionFormValidity(formState.currentSpecs);
}

// Cancel: the action being edited closes in its line; the Add form empties and gives its button back.
function cancelActionForm() {
  var index = formState.editIndex;
  resetForm();
  var fold = document.getElementById("action-add-fold");
  if (fold) { fold.open = false; fold.hidden = fold.classList.contains("is-full"); }
  var opener = index === null ? null : document.querySelector("#action-block-" + (index + 1) + " .block-open");
  if (opener) opener.focus({ preventScroll: true });
  else focusAddFold("action-add-fold");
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
    if (fold) { fold.classList.add("is-lent"); fold.open = false; }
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
  Array.prototype.forEach.call(document.querySelectorAll(ACTION_FIELDS), function (input) { values[input.id] = input.value; });
  return { type: formState.select.value, values: values };
}

// The action form as it is now, for a redraw of the whole definition: the Add form's typed values, or the action being
// edited (its index) with every value in its fields. Null when the form is closed or untouched.
function captureActionFormForRedraw() {
  if (!formState.select || !document.body.contains(formState.select)) return null;
  if (formState.editIndex === null || formState.editIndex === undefined) return captureActionFormDraft();
  var values = {};
  Array.prototype.forEach.call(document.querySelectorAll(ACTION_FIELDS), function (input) { values[input.id] = input.value; });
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
    if (input._selectUiSync) input._selectUiSync();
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
  if (carry && carry.values && Object.keys(carry.values).length) openAddFold("action-add-fold");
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
    var block = rowReady(document.getElementById("action-block-" + (body.index + body.delta + 1)));
    var buttons = block ? block.querySelectorAll(".block-controls button") : [];
    var preferred = buttons[body.delta < 0 ? 0 : 1];
    var other = buttons[body.delta < 0 ? 1 : 0];
    target = preferred && !preferred.disabled ? preferred : other;
  } else if (body.op === "remove" && count > 0 && typeof body.index === "number") {
    target = document.getElementById("action-block-" + Math.min(body.index + 1, count));
  } else if (body.op === "add") {
    target = document.querySelector("#action-add-fold:not([hidden]) > summary") || document.getElementById("action-block-" + count);
  } else if ((body.op === "edit" || body.op === "replace") && typeof body.index === "number") {
    target = document.querySelector("#action-block-" + (body.index + 1) + " .block-open");
  }
  if (target && typeof target.focus === "function") target.focus();
}

// The headings above a list say how many there are.
function actionsCounted(slot, items) {
  var fold = document.querySelector("#preview-fold > summary");
  if (fold) fold.textContent = items.length ? t("ui.preview.titleSteps", { steps: tn("ui.count.step", items.length) }) : t("ui.preview.title");
  flowStore().actions[slot] = items;
  renderFlow();
}

// asker: { kept(), failed(error) } for a dialog that asked for it and stays open until the draft has it
function mutate(body, asker) {
  if (!state.detail) { toast(t("ui.nestedMutate.selectDefinitionFirst"), "error"); return; }
  if (state.busy) { if (asker) asker.failed(null); return; }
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
      if (asker) asker.kept();
      // The server mutation belongs to the captured definition, but its response must not overwrite another tab's DOM.
      state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
      var isCurrentDetail = detailSeq === state.detailSeq && state.kind === kind
        && state.selected === name && state.detail && state.detail.name === name;
      if (isCurrentDetail) {
        // Keep the user's half-typed "Add action" input through move/copy/remove; after add/edit keep only the chosen type.
        var carry = null;
        if ((body.op === "add" || (body.op === "replace" && !body.count)) && formState.select && document.body.contains(formState.select)) carry = { type: formState.select.value, values: {} };
        else if (body.op !== "edit" && body.op !== "replace") carry = captureActionFormDraft();
        if (body.op === "add" || body.op === "edit" || body.op === "replace") foldAway("action-add-fold");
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
        actionsCounted(mutateSlot, (resp.actions && resp.actions.items) || []);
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
      if (asker) { asker.failed(error); return; }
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
