"use strict";

// Help, file create / rename / delete and the Add dialog.

// The server's help text is the English catalog's help.api.* messages; show the reader's language by looking it up.
var HELP_INDEX = { bundle: null, map: {} };
function helpT(text) {
  var source = text === null || text === undefined ? "" : String(text);
  var english = I18N.bundles[DEFAULT_LOCALE];
  if (!english || I18N.locale === DEFAULT_LOCALE) return source;
  if (HELP_INDEX.bundle !== english) {
    var map = {};
    Object.keys(english).forEach(function (key) {
      if (key.indexOf("help.api.") === 0 && typeof english[key] === "string") map[english[key]] = key;
    });
    HELP_INDEX.bundle = english;
    HELP_INDEX.map = map;
  }
  var key = HELP_INDEX.map[source];
  var active = I18N.bundles[I18N.locale];
  return key && active && typeof active[key] === "string" ? active[key] : source;
}

function helpPanel(help) {
  var wrap = el("div", { class: "help-panel" });
  wrap.appendChild(el("h3", { text: t("help.quickStart") }));
  var steps = el("ol", { class: "help-steps" });
  (help.quickStart || []).forEach(function (step) { steps.appendChild(el("li", { text: helpT(step) })); });
  wrap.appendChild(steps);

  if ((help.workflows || []).length) wrap.appendChild(el("h3", { text: t("help.howTo") }));
  var workflows = el("div", { class: "help-workflows" });
  (help.workflows || []).forEach(function (workflow) {
    var card = el("section", { class: "help-card" });
    card.appendChild(el("h4", { text: workflow.title ? helpT(workflow.title) : t("help.workflow") }));
    if (workflow.description) card.appendChild(el("p", { class: "muted", text: helpT(workflow.description) }));
    var list = el("ol", { class: "help-workflow-steps" });
    (workflow.steps || []).forEach(function (step) { list.appendChild(el("li", { text: helpT(step) })); });
    card.appendChild(list);
    workflows.appendChild(card);
  });
  wrap.appendChild(workflows);

  function legendBlock(title, rows) {
    if (!rows || !rows.length) return;
    wrap.appendChild(el("h3", { text: title }));
    var list = el("ul", { class: "help-legend" });
    (rows || []).forEach(function (row) {
      list.appendChild(el("li", null, [
        el("span", { class: "badge", text: helpT(row.label) }),
        el("span", { text: helpT(row.text) })
      ]));
    });
    wrap.appendChild(list);
  }

  legendBlock(t("help.commonIssues"), help.troubleshooting);
  legendBlock(t("help.sources"), help.sourceLegend);
  legendBlock(t("help.previewResults"), help.previewLegend);

  if ((help.safety || []).length) {
    wrap.appendChild(el("h3", { text: t("help.safety") }));
    var notes = el("ul", { class: "help-notes" });
    help.safety.forEach(function (note) { notes.appendChild(el("li", { class: "muted", text: helpT(note) })); });
    wrap.appendChild(notes);
  }
  return wrap;
}

function showFileNameDialog(opts) {
  var input = el("input", {
    type: "text",
    id: "yaml-file-name",
    maxlength: "69",
    autocomplete: "off",
    placeholder: t("ui.showFileNameDialog.sharedYml"),
    "aria-label": t("ui.showFileNameDialog.yamlFilename")
  });
  input.value = opts.initialValue || "";
  var content = el("div", { class: "file-name-dialog-field" }, [
    el("label", { text: t("ui.showFileNameDialog.filename"), for: "yaml-file-name" }),
    input,
    el("p", { class: "muted small", text: t("ui.showFileNameDialog.useLettersDigitsYml") })
  ]);
  showConfirmDialog({
    title: opts.title,
    message: opts.message,
    confirmLabel: opts.confirmLabel || t("ui.common.save"),
    cancelLabel: t("ui.showFileNameDialog.cancel"),
    content: content,
    initialFocus: input,
    onConfirm: function () {
      var name = input.value.trim();
      if (name && !/\.(?:yml|yaml)$/i.test(name)) name += ".yml";
      opts.onSubmit(name);
    }
  });
  input.addEventListener("keydown", function (event) {
    if (event.key === "Enter") {
      event.preventDefault();
      var button = document.querySelector("#confirm-overlay-host .confirm-dialog .primary");
      if (button) button.click();
    }
  });
}

function openCreateFileDialog() {
  if (!state.canEdit || state.helpOpen) return;
  showFileNameDialog({
    title: t("ui.openCreateFileDialog.createYamlFile"),
    message: t("ui.openCreateFileDialog.createEmptySourceFile", { kind: state.kind }),
    confirmLabel: t("ui.openCreateFileDialog.createFile"),
    onSubmit: function (name) {
      api("/api/" + state.kind + "/files", { method: "POST", body: { name: name } }).then(function (body) {
        toast(serverMessage(body, t("ui.files.created")), "success");
        state.query = "";
        var query = document.getElementById("query");
        if (query) query.value = "";
        loadList();
      }).catch(function (error) {
        toast(t("ui.openCreateFileDialog.couldNotCreateYaml", { message: str(error && error.message) }), "error");
      });
    }
  });
}

// M34d: rename or delete one definition of a YAML file. Both stage a draft on the server, like every other edit:
// nothing is written until the draft is saved, which validates the whole result and backs the file up first.
function openRenameDefinitionDialog(detail) {
  if (!state.canEdit || state.helpOpen || !detail || !detail.name) return;
  var input = el("input", { type: "text", id: "rename-definition-name", maxlength: "64", autocomplete: "off", "aria-label": t("ui.definitionOps.renameLabel") });
  input.value = detail.name;
  var error = el("p", { id: "rename-definition-error", class: "validation error hidden", role: "alert" });
  var content = el("div", { class: "file-name-dialog-field" }, [
    el("label", { text: t("ui.definitionOps.renameLabel"), for: "rename-definition-name" }),
    input,
    el("p", { class: "muted small", text: t("ui.definitionOps.renameUse") }),
    error
  ]);
  function showError(message) { error.textContent = message; error.classList.remove("hidden"); }
  showConfirmDialog({
    title: t("ui.definitionOps.renameTitle", { name: detail.name }),
    message: t("ui.definitionOps.renameMessage", { name: detail.name, file: detail.file }),
    content: content,
    initialFocus: input,
    confirmLabel: t("ui.definitionOps.renameConfirm"),
    cancelLabel: t("ui.showFileNameDialog.cancel"),
    keepOpen: true,
    onConfirm: function (close, setBusy) {
      var to = input.value.trim();
      if (!to) { showError(t("ui.add.enterName")); return; }
      if (to === detail.name) { showError(t("ui.definitionOps.renameSame")); return; }
      setBusy(true);
      stageDefinitionChange(detail, "rename", { to: to }, close, function (message) { setBusy(false); showError(message); });
    }
  });
  input.addEventListener("keydown", function (event) {
    if (event.key !== "Enter") return;
    event.preventDefault();
    var button = document.querySelector("#confirm-overlay-host .confirm-dialog .primary");
    if (button) button.click();
  });
}

function confirmDeleteDefinition(detail) {
  if (!state.canEdit || state.helpOpen || !detail || !detail.name) return;
  showConfirmDialog({
    title: t("ui.definitionOps.deleteTitle", { name: detail.name }),
    message: t("ui.definitionOps.deleteMessage", { name: detail.name, file: detail.file }),
    confirmLabel: t("ui.definitionOps.deleteConfirm"),
    cancelLabel: t("ui.showFileNameDialog.cancel"),
    danger: true,
    onConfirm: function () {
      stageDefinitionChange(detail, "delete", {}, null, function (message) {
        toast(t("ui.definitionOps.failed", { message: message }), "error");
      });
    }
  });
}

// Asks the server to stage the change, then shows the draft: the detail pane says what is pending (the definition as
// it is now would only mislead, and editing it would fight the draft) and the review panel opens on the diff.
function stageDefinitionChange(detail, op, body, close, fail) {
  var name = detail.name;
  api("/api/" + state.kind + "/" + encodeURIComponent(name) + "/" + op, { method: "POST", body: body }).then(function (resp) {
    if (typeof close === "function") close();
    hideReview();
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    renderDraftPanel();
    state.selected = null;
    state.detail = null;
    state.detailSeq++;
    state.restoreSelection = null;
    renderDetailMessage(op === "rename"
      ? t("ui.definitionOps.pendingRename", { from: name, to: body.to })
      : t("ui.definitionOps.pendingDelete", { name: name }));
    saveWorkspace();
    loadList();
    openDraftDiffPanel();
    toast(t("ui.definitionOps.draftReady"), "info");
  }).catch(function (error) {
    fail(str(error && error.message, t("ui.add.failed")));
  });
}

function openRenameFileDialog(file) {
  if (!state.canEdit || state.helpOpen || !file || !file.name) return;
  var sensitive = file.origin === "default" || file.origin === "manual";
  showFileNameDialog({
    title: t("ui.openRenameFileDialog.renameYamlFile"),
    message: (sensitive ? t("ui.files.renameSensitive", { origin: file.origin }) + " " : "")
      + t("ui.files.renameConfirm", { file: file.name }),
    initialValue: file.name,
    confirmLabel: t("ui.openRenameFileDialog.renameFile"),
    onSubmit: function (name) {
      if (name === file.name) {
        toast(t("ui.openRenameFileDialog.filenameUnchanged"), "info");
        return;
      }
      api("/api/" + state.kind + "/files/" + encodeURIComponent(file.name), {
        method: "PATCH",
        body: { name: name, fingerprint: file.fingerprint, confirmed: true }
      }).then(function (body) {
        toast(serverMessage(body, t("ui.files.renamed")) + (body.backup ? " " + t("ui.files.backup", { backup: body.backup }) : ""), "success");
        if (state.targetFileName === file.name) state.targetFileName = str(body.path, "").split("/").pop() || state.targetFileName;
        refreshAfterFileMutation(file.path, false);
      }).catch(function (error) {
        toast(t("ui.openRenameFileDialog.couldNotRenameYaml", { message: str(error && error.message) }), "error");
        if (error && error.status === 409) loadList();
      });
    }
  });
}

function confirmDeleteFile(file) {
  if (!state.canEdit || state.helpOpen || !file || !file.name) return;
  var sensitive = file.origin === "default" || file.origin === "manual";
  showConfirmDialog({
    title: t("ui.confirmDeleteFile.deleteYamlFile"),
    message: (sensitive ? t("ui.files.deleteSensitive", { origin: file.origin }) + " " : "")
      + t("ui.files.deleteConfirm", { file: file.path, count: Number(file.definitions || 0) }),
    confirmLabel: t("ui.confirmDeleteFile.deleteFile"),
    danger: true,
    onConfirm: function () {
      api("/api/" + state.kind + "/files/" + encodeURIComponent(file.name), {
        method: "DELETE",
        body: { fingerprint: file.fingerprint, confirmed: true }
      }).then(function (body) {
        var message = serverMessage(body, t("ui.files.deleted"));
        if (body.backup) message += t("ui.setDefinitionEnabled.backup", { backup: body.backup });
        toast(message, body.defaultRecreated ? "info" : "success");
        refreshAfterFileMutation(file.path, true);
      }).catch(function (error) {
        if (error && error.body && error.body.needsConsoleConfirmation) {
          renderConsoleConfirm(error.body);
          return;
        }
        toast(t("ui.confirmDeleteFile.couldNotDeleteYaml", { message: str(error && error.message) }), "error");
        if (error && error.status === 409) loadList();
      });
    }
  });
}

function refreshAfterFileMutation(path, deleted) {
  state.chainCache = null;
  var selectedFile = state.detail && state.detail.file;
  if (deleted && selectedFile === path) {
    state.selected = null;
    state.detail = null;
    state.detailSeq++;
    state.restoreSelection = null;
    renderDetailMessage(PLACEHOLDER);
    saveWorkspace();
  } else if (state.selected) {
    state.restoreSelection = state.selected;
  }
  loadList();
}

// M10 add: the Add Command / Add Trigger form. It collects only the minimum (a name and, for a trigger, the starting
// event) and posts to the shared create route; every field is validated server-side. Nothing is
// written: the server puts the new definition in the detached draft, which the detail pane then opens in its editor.
function openAddDialog() {
  if (!state.canEdit) return;
  guardUnsaved(buildAddDialog);
}

// A floating dialog like the others (create a file, confirm, export): it used to replace the open definition in the
// detail pane. The definition stays where it is until the new one is created; a refused name keeps the dialog open.
function buildAddDialog() {
  var kind = state.kind;
  var isTrigger = kind === "triggers";
  var form = el("div", { class: "add-dialog-fields" });

  var nameInput = el("input", { id: "add-name", type: "text", placeholder: t("ui.subcommandEditor.nameLettersDigits"), autocomplete: "off", maxlength: "64" });
  form.appendChild(el("label", { text: t("ui.buildAddDialog.name"), for: "add-name" }));
  form.appendChild(nameInput);

  var targetFileSelect = el("select", { id: "add-target-file", "aria-label": t("ui.buildAddDialog.targetYamlFile") });
  var preferredFile = state.targetFileName;
  if (!preferredFile && state.detail && typeof state.detail.file === "string") {
    var detailParts = state.detail.file.replace(/\\/g, "/").split("/");
    preferredFile = detailParts[detailParts.length - 1];
  }
  if (!preferredFile && state.items.length) {
    var selectedItem = state.items.filter(function (item) { return item.name === state.selected; })[0];
    if (selectedItem && selectedItem.file) preferredFile = selectedItem.file.split("/").pop();
  }
  if (!preferredFile) {
    var managed = state.files.filter(function (file) { return file.origin === "editor"; })[0];
    var defaultFile = state.files.filter(function (file) { return file.origin === "default"; })[0];
    preferredFile = managed ? managed.name : (defaultFile ? defaultFile.name : (state.files[0] && state.files[0].name));
  }
  (state.files || []).forEach(function (file) {
    targetFileSelect.appendChild(el("option", {
      value: file.name,
      text: file.name + " · " + str(file.origin, "source")
    }));
  });
  if (state.files.length) {
    targetFileSelect.value = state.files.some(function (file) { return file.name === preferredFile; })
      ? preferredFile : state.files[0].name;
    state.targetFileName = targetFileSelect.value;
  } else {
    targetFileSelect.appendChild(el("option", { value: "", text: t("ui.buildAddDialog.noYamlFilesAvailable") }));
    targetFileSelect.disabled = true;
  }
  form.appendChild(el("label", { text: t("ui.buildAddDialog.yamlFile"), for: "add-target-file" }));
  form.appendChild(targetFileSelect);
  form.appendChild(el("p", { class: "muted small", text: t("ui.buildAddDialog.newDefinitionWillAdded") }));
  targetFileSelect.addEventListener("change", function () {
    state.targetFileName = targetFileSelect.value || null;
    renderList(state.listBody);
  });
  decorateSelect(targetFileSelect);

  var eventSelect = null;
  if (isTrigger) {
    eventSelect = el("select", { id: "add-event" });
    (state.triggerEvents || []).forEach(function (event) { eventSelect.appendChild(el("option", { value: event, text: event })); });
    form.appendChild(el("label", { text: t("ui.buildAddDialog.startingEvent"), for: "add-event" }));
    form.appendChild(eventSelect);
    form.appendChild(el("p", { class: "muted small", text: t("ui.buildAddDialog.scopeConditionsHandlersEdited") }));
  } else {
    form.appendChild(el("p", { class: "muted small", text: t("ui.buildAddDialog.chooseCommandTypeFields") }));
  }

  form.appendChild(el("p", { id: "add-error", class: "validation error hidden" }));
  nameInput.addEventListener("input", function () { clearValidationForInput(nameInput); });
  if (eventSelect) {
    eventSelect.addEventListener("change", function () { clearValidationForInput(eventSelect); });
    decorateSelect(eventSelect);
  }
  showConfirmDialog({
    title: isTrigger ? t("ui.buildAddDialog.addTrigger") : t("ui.buildAddDialog.addCommand"),
    message: t("ui.buildAddDialog.createdYourDetachedDraft"),
    content: form,
    className: "add-dialog",
    initialFocus: nameInput,
    confirmLabel: isTrigger ? t("ui.buildAddDialog.createTrigger") : t("ui.buildAddDialog.createCommand"),
    cancelLabel: t("ui.showFileNameDialog.cancel"),
    keepOpen: true,
    onConfirm: function (close, setBusy) {
      setBusy(true);
      submitAdd(kind, nameInput, eventSelect, targetFileSelect, function () { setBusy(false); }, close);
    }
  });
  nameInput.addEventListener("keydown", function (e) {
    if (e.key !== "Enter") return;
    e.preventDefault();
    var create = document.querySelector("#confirm-overlay-host .add-dialog .apply-actions .primary");
    if (create) create.click();
  });
}

function showAddError(message, targetId) {
  var err = document.getElementById("add-error");
  if (err) { err.textContent = ""; err.classList.add("hidden"); }
  var target = document.getElementById(targetId || "add-name");
  if (target) markValidationTarget(target, "ERROR");
  toast(t("ui.showAddError.createDefinition", { message: message }), "error", target ? function () {
    focusValidationTarget(target, { targetId: targetId || "add-name" });
  } : null, "validation", target ? target.id : null);
}

function submitAdd(kind, nameInput, eventSelect, targetFileSelect, done, close) {
  done = typeof done === "function" ? done : function () {};
  var name = (nameInput.value || "").trim();
  if (!name) { showAddError(t("ui.add.enterName"), "add-name"); done(); return; }
  var targetFile = targetFileSelect && targetFileSelect.value;
  if (!targetFile) { showAddError(t("ui.add.chooseFile"), "add-target-file"); done(); return; }
  var body = { name: name, targetFile: targetFile };
  if (kind === "triggers") {
    body.event = eventSelect ? eventSelect.value : "";
  }
  api("/api/" + kind, { method: "POST", body: body }).then(function (resp) {
    if (typeof close === "function") close();
    hideReview();
    state.targetFileName = targetFile;
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    renderDraftPanel();
    state.selected = resp.name || name;
    state.restoreSelection = null;
    state.revealSelection = true;
    navOpenedForUser();
    saveWorkspace();
    loadList();
    loadDetail({ name: state.selected });
    toast(t("ui.submitAdd.createdDraftFinishThen"), "info");
  }).catch(function (error) {
    showAddError(error.message || t("ui.add.failed"), "add-name");
    done();
  });
}

// M36: a short menu of actions behind one button (the "more" button beside a definition's switch). The button says
// whether the menu is open; the arrow keys, Home and End move between items, Esc closes it and gives focus back, and a
// click outside closes it. Each item is { id, icon, label, hint, danger, onSelect }; a null item is skipped.
function actionMenu(id, label, items) {
  var wrap = el("div", { class: "action-menu" });
  var trigger = el("button", {
    type: "button", id: id, class: "link icon-btn action-menu-button", title: label, "aria-label": label,
    "aria-haspopup": "menu", "aria-expanded": "false", "aria-controls": id + "-list"
  }, [explorerActionIcon("more")]);
  var menu = el("div", { id: id + "-list", class: "action-menu-list", role: "menu", "aria-label": label, hidden: true });
  items.forEach(function (item) {
    if (!item) return;
    var entry = el("button", {
      type: "button", role: "menuitem", id: item.id || null, tabindex: "-1", title: item.hint || null,
      class: "action-menu-item" + (item.danger ? " danger" : "")
    }, [explorerActionIcon(item.icon), el("span", { text: item.label })]);
    // focus goes back to the menu button first, so a dialog the item opens returns focus there when it closes
    entry.addEventListener("click", function () { close(true); item.onSelect(); });
    menu.appendChild(entry);
  });
  function entries() { return Array.prototype.slice.call(menu.querySelectorAll("[role=menuitem]:not(:disabled)")); }
  function outside(event) { if (!wrap.contains(event.target)) close(false); }
  function open(focusIndex) {
    menu.hidden = false;
    trigger.setAttribute("aria-expanded", "true");
    wrap.classList.add("open");
    document.addEventListener("mousedown", outside, true);
    var list = entries();
    if (list.length) list[focusIndex < 0 ? list.length - 1 : 0].focus();
  }
  function close(refocus) {
    if (menu.hidden) return;
    menu.hidden = true;
    trigger.setAttribute("aria-expanded", "false");
    wrap.classList.remove("open");
    document.removeEventListener("mousedown", outside, true);
    if (refocus) trigger.focus();
  }
  trigger.addEventListener("click", function () { if (menu.hidden) open(0); else close(true); });
  trigger.addEventListener("keydown", function (event) {
    if (event.key === "ArrowDown") { event.preventDefault(); open(0); }
    else if (event.key === "ArrowUp") { event.preventDefault(); open(-1); }
  });
  menu.addEventListener("keydown", function (event) {
    var list = entries();
    var at = list.indexOf(document.activeElement);
    if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); close(true); }
    else if (event.key === "ArrowDown") { event.preventDefault(); list[(at + 1) % list.length].focus(); }
    else if (event.key === "ArrowUp") { event.preventDefault(); list[(at - 1 + list.length) % list.length].focus(); }
    else if (event.key === "Home") { event.preventDefault(); list[0].focus(); }
    else if (event.key === "End") { event.preventDefault(); list[list.length - 1].focus(); }
    else if (event.key === "Tab") close(false);
  });
  wrap.appendChild(trigger);
  wrap.appendChild(menu);
  return wrap;
}
