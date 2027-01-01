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
  // A sentence of the guide is drawn like the Wiki's other pages: **a name on the page**, `a command`.
  function sentence(tag, text, attrs) { return renderWikiInline(helpT(text), el(tag, attrs || null)); }
  wrap.appendChild(el("h3", { text: t("help.quickStart") }));
  var steps = el("ol", { class: "help-steps" });
  (help.quickStart || []).forEach(function (step) { steps.appendChild(sentence("li", step)); });
  wrap.appendChild(steps);

  if ((help.workflows || []).length) wrap.appendChild(el("h3", { text: t("help.howTo") }));
  var workflows = el("div", { class: "help-workflows" });
  (help.workflows || []).forEach(function (workflow) {
    var card = el("section", { class: "help-card" });
    card.appendChild(el("h4", { text: workflow.title ? helpT(workflow.title) : t("help.workflow") }));
    if (workflow.description) card.appendChild(sentence("p", workflow.description, { class: "muted" }));
    var list = el("ol", { class: "help-workflow-steps" });
    (workflow.steps || []).forEach(function (step) { list.appendChild(sentence("li", step)); });
    card.appendChild(list);
    workflows.appendChild(card);
  });
  wrap.appendChild(workflows);

  if ((help.troubleshooting || []).length) {
    wrap.appendChild(el("h3", { text: t("help.commonIssues") }));
    var issues = el("dl", { class: "help-issues" });
    help.troubleshooting.forEach(function (row) {
      issues.appendChild(el("div", null, [el("dt", { text: helpT(row.label) }), sentence("dd", row.text)]));
    });
    wrap.appendChild(issues);
  }

  // the tags of a file or of the preview, all in one column beside what they mean
  function legendBlock(title, rows) {
    if (!rows || !rows.length) return;
    wrap.appendChild(el("h3", { text: title }));
    var list = el("dl", { class: "help-legend" });
    rows.forEach(function (row) {
      list.appendChild(el("dt", null, [el("span", { class: "badge", text: helpT(row.label) })]));
      list.appendChild(sentence("dd", row.text));
    });
    wrap.appendChild(list);
  }

  legendBlock(t("help.sources"), help.sourceLegend);
  legendBlock(t("help.previewResults"), help.previewLegend);

  if ((help.safety || []).length) {
    wrap.appendChild(el("h3", { text: t("help.safety") }));
    var notes = el("ul", { class: "help-notes" });
    help.safety.forEach(function (note) { notes.appendChild(sentence("li", note)); });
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
    placeholder: t("ui.showFileNameDialog.sharedYml")
  });
  input.value = opts.initialValue || "";
  var content = el("div", { class: "dialog-field" }, [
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

function openCreateFileDialog(asked) {
  if (!state.canEdit || state.helpOpen) return;
  var kind = typeof asked === "string" ? asked : state.kind;
  showFileNameDialog({
    title: t("ui.openCreateFileDialog.createYamlFile"),
    message: t("ui.openCreateFileDialog.createEmptySourceFile", { folder: kind }),
    confirmLabel: t("ui.openCreateFileDialog.createFile"),
    onSubmit: function (name) {
      api("/api/" + kind + "/files", { method: "POST", body: { name: name } }).then(function (body) {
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
  var content = el("div", { class: "dialog-field" }, [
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
      stageDefinitionChange(detail, "rename", { to: to }, close, function (message) { setBusy(false); if (message) showError(message); });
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
        if (message) toast(t("ui.definitionOps.failed", { message: message }), "error");
      });
    }
  });
}

// Asks the server to stage the change, then shows the draft: the detail pane says what is pending (the definition as
// it is now would only mislead, and editing it would fight the draft) and the review panel opens on the diff.
// refused(message) hears why it did not work; without a message the session has ended and the sign-in screen says so.
function stageDefinitionChange(detail, op, body, close, refused) {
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
    var ended = !!error && error.status === 401;
    refused(ended ? null : str(error && error.message, t("ui.add.failed")));
    if (ended) fail(error);
  });
}

function openRenameFileDialog(file) {
  if (!state.canEdit || state.helpOpen || !file || !file.name) return;
  showFileNameDialog({
    title: t("ui.openRenameFileDialog.renameYamlFile", { file: file.name }),
    // the plugin knows its own file by its name alone, so the renamed one counts as written by hand
    message: t("ui.files.renameConfirm") + (file.origin === "default" ? " " + t("ui.files.renameDefault") : ""),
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
  var count = Number(file.definitions || 0);
  showConfirmDialog({
    title: t("ui.confirmDeleteFile.deleteYamlFile", { file: file.name }),
    points: [
      count ? tn("ui.files.deleteConfirm", count) : t("ui.files.deleteEmpty"),
      t("ui.files.deleteBackup"),
      state.files.length === 1 ? t("ui.files.deleteLast") : "",
      file.origin === "editor" ? "" : t("ui.files.deleteSensitive")
    ].filter(Boolean),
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
    renderDetailMessage();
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
  guardUnsaved(function () { buildAddDialog(state.kind, state.files); });
}

// A blank definition from the presets. Without a file there is nothing to add it to yet: the first file comes first. The
// Overview may ask for the kind whose list is not loaded.
function openBlank(kind) {
  function ask(files) { if (files.length) buildAddDialog(kind, files); else openCreateFileDialog(kind); }
  if (kind === state.kind && state.files.length) ask(state.files);
  else api("/api/" + kind + "?pageSize=1").then(function (body) { ask(Array.isArray(body.files) ? body.files : []); }).catch(fail);
}

// A floating dialog like the others (create a file, confirm, export): it used to replace the open definition in the
// detail pane. The definition stays where it is until the new one is created; a refused name keeps the dialog open.
function buildAddDialog(kind, files) {
  var listed = kind === state.kind; // the list behind it is of that kind, so it knows the file to begin with
  var isTrigger = kind === "triggers";
  var form = el("div", { class: "add-dialog-fields" });

  var nameInput = el("input", { id: "add-name", type: "text", placeholder: t("ui.definitionOps.renameUse"), autocomplete: "off", maxlength: "64" });
  form.appendChild(el("label", { text: t("ui.buildAddDialog.name"), for: "add-name" }));
  form.appendChild(nameInput);

  var targetFileSelect = el("select", { id: "add-target-file", "aria-label": t("ui.buildAddDialog.targetYamlFile") });
  var preferredFile = listed ? state.targetFileName : null;
  if (listed && !preferredFile && state.detail && typeof state.detail.file === "string") {
    var detailParts = state.detail.file.replace(/\\/g, "/").split("/");
    preferredFile = detailParts[detailParts.length - 1];
  }
  if (listed && !preferredFile && state.items.length) {
    var selectedItem = state.items.filter(function (item) { return item.name === state.selected; })[0];
    if (selectedItem && selectedItem.file) preferredFile = selectedItem.file.split("/").pop();
  }
  if (!preferredFile) {
    var managed = files.filter(function (file) { return file.origin === "editor"; })[0];
    var defaultFile = files.filter(function (file) { return file.origin === "default"; })[0];
    preferredFile = managed ? managed.name : (defaultFile ? defaultFile.name : (files[0] && files[0].name));
  }
  files.forEach(function (file) {
    targetFileSelect.appendChild(el("option", {
      value: file.name,
      text: file.name + " · " + originWords(file.origin).brief
    }));
  });
  if (files.length) {
    targetFileSelect.value = files.some(function (file) { return file.name === preferredFile; })
      ? preferredFile : files[0].name;
    if (listed) state.targetFileName = targetFileSelect.value;
  } else {
    targetFileSelect.appendChild(el("option", { value: "", text: t("ui.buildAddDialog.noYamlFilesAvailable") }));
    targetFileSelect.disabled = true;
  }
  form.appendChild(el("label", { text: t("ui.buildAddDialog.yamlFile"), for: "add-target-file" }));
  form.appendChild(targetFileSelect);
  targetFileSelect.addEventListener("change", function () {
    if (!listed) return;
    state.targetFileName = targetFileSelect.value || null;
    renderList(state.listBody);
  });
  decorateSelect(targetFileSelect);

  var eventSelect = null;
  if (isTrigger) {
    eventSelect = el("select", { id: "add-event" });
    (state.triggerEvents || []).forEach(function (event) { eventSelect.appendChild(el("option", { value: event, text: typeLabel(event, "triggers") })); });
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
    eventByPick(eventSelect);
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

// The event of a new trigger, with the search of pick.js, once the reference has said what each of them is
function eventByPick(select) {
  loadReference().then(function (reference) {
    var list = (reference.events || []).filter(function (one) { return one && select.querySelector('option[value="' + CSS.escape(one.id) + '"]'); }), open = null;
    if (!list.length) return;
    function end(trigger) { if (open) slideOut(open); open = null; trigger.setAttribute("aria-expanded", "false"); trigger.focus(); }
    select._opens = function (trigger) {
      if (open) { end(trigger); return; }
      var all = eventChoices(list, { chosen: [select.value] });
      open = pickSearch({ label: t("ui.events.find"), groups: all.groups, items: all.items, often: pickOften("events", all.items), now: select.value, close: function () { end(trigger); }, pick: function (item) {
        pickNote("events", item.id);
        select.value = item.id;
        select.dispatchEvent(new Event("change", { bubbles: true }));
        end(trigger);
      } });
      trigger.setAttribute("aria-expanded", "true");
      trigger.closest(".select-control").insertAdjacentElement("afterend", open);
      open.start();
      slideIn(open);
    };
  }).catch(function () { /* the plain list does */ });
}

function showAddError(message, targetId) {
  var err = document.getElementById("add-error");
  if (err) { err.textContent = ""; err.classList.add("hidden"); }
  var target = document.getElementById(targetId || "add-name");
  if (target) markValidationTarget(target, "ERROR");
  toast(message, "error", target ? function () {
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
    changeOpenKind(kind);
    if (state.overviewOpen) hideOverview(); // it was asked for there, and is built on the page of its kind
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
    done();
    if (error && error.status === 401) fail(error);
    else showAddError(error.message || t("ui.add.failed"), "add-name");
  });
}

// M36: a short menu of actions behind one button (the "more" button beside a definition's switch). The button says
// whether the menu is open; the arrow keys, Home and End move between items, Esc closes it and gives focus back, and a
// click outside closes it. Each item is { id, icon, label, hint, keys, danger, onSelect }; a null item is skipped, and
// "line" divides what stands before it from what follows. items can be a function: it is asked each time the menu opens.
// floating: the list is drawn over the page, at the button's place. A button in a box that scrolls (a file's row in the
// list pane) needs it, as the box would cut a list inside it off.
var openFloatingMenu = null; // closes the one that is open; the box can be rebuilt while its menu shows

// An item can say more (help), or be one of several that is chosen now (checked).
// face: what the button shows in place of the three dots.
function actionMenu(id, label, items, floating, face) {
  var wrap = el("div", { class: "action-menu" });
  var trigger = el("button", {
    type: "button", id: id, class: face ? "action-menu-face" : "link icon-btn action-menu-button", title: label, "aria-label": label,
    "aria-haspopup": "menu", "aria-expanded": "false", "aria-controls": id + "-list"
  }, face || [explorerActionIcon("more")]);
  var menu = el("div", { id: id + "-list", class: "action-menu-list", role: "menu", "aria-label": label, hidden: true });
  function fill() {
    var divided = false;
    menu.textContent = "";
    (typeof items === "function" ? items() : items).forEach(function (item) {
      if (item === "line") { divided = !!menu.firstChild; return; }
      if (!item) return;
      if (divided) menu.appendChild(el("div", { class: "action-menu-line", role: "separator" }));
      divided = false;
      var entry = el("button", {
        type: "button", role: item.checked === undefined ? "menuitem" : "menuitemradio", "aria-checked": item.checked === undefined ? null : String(item.checked), id: item.id || null, tabindex: "-1", title: item.hint || null,
        "aria-keyshortcuts": item.keys ? item.keys.replace("Ctrl", "Control") : null,
        class: "action-menu-item" + (item.danger ? " danger" : "")
      }, [explorerActionIcon(item.icon), el("span", { text: item.label }, item.help ? [el("small", { text: item.help })] : null), item.checked ? explorerActionIcon("check") : null, item.keys ? el("kbd", { "aria-hidden": "true", text: item.keys }) : null]);
      // focus goes back to the menu button first, so a dialog the item opens returns focus there when it closes
      entry.addEventListener("click", function () { close(true); item.onSelect(); });
      menu.appendChild(entry);
    });
  }
  fill();
  function entries() { return Array.prototype.slice.call(menu.querySelectorAll('[role^="menuitem"]:not(:disabled)')); }
  function outside(event) { if (!wrap.contains(event.target) && !menu.contains(event.target)) close(false); }
  // It goes when its button moves away from under it. A page that comes to rest just as it is pressed still tells of its last scrolling
  var opened = null;
  function dismiss() { close(true); }
  function scrolled() { var box = trigger.getBoundingClientRect(); if (Math.abs(box.top - opened.top) + Math.abs(box.left - opened.left) > 2) dismiss(); }
  function place() {
    var box = trigger.getBoundingClientRect();
    var height = menu.offsetHeight, below = window.innerHeight - box.bottom;
    var above = below < height + 12 && box.top > below;
    menu.style.top = Math.max(8, above ? box.top - height - 4 : box.bottom + 4) + "px";
    menu.style.left = Math.max(8, Math.min(box.right, document.body.clientWidth - 8) - menu.offsetWidth) + "px";
  }
  function open(focusIndex) {
    if (typeof items === "function") fill();
    if (floating) {
      if (openFloatingMenu) openFloatingMenu();
      document.body.appendChild(menu);
    }
    menu.hidden = false;
    if (floating) {
      opened = trigger.getBoundingClientRect();
      place();
      openFloatingMenu = function () { close(false); };
      window.addEventListener("scroll", scrolled, true);
      window.addEventListener("resize", dismiss);
    }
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
    drawWaiting();
    document.removeEventListener("mousedown", outside, true);
    if (floating) {
      openFloatingMenu = null;
      window.removeEventListener("scroll", scrolled, true);
      window.removeEventListener("resize", dismiss);
    }
    if (refocus && trigger.isConnected) trigger.focus({ preventScroll: true });
    if (floating && menu.parentNode) menu.parentNode.removeChild(menu);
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
  if (floating) menu.classList.add("floating"); else wrap.appendChild(menu);
  return wrap;
}

// A small panel under the button that opened it: closed by Escape, a press elsewhere or a second press on the button.
// closed(): called once it is gone. beside: what it is about, below the button; it opens above both where there is room, or else below both.
var popover = null; // the one that is open
function openPopover(anchor, label, content, closed, beside) {
  var panel = el("div", { class: "popover", role: "dialog", "aria-label": label }, content);
  (anchor.closest(".confirm-overlay") || document.body).appendChild(panel); // what lies behind a dialog takes no focus
  var me = { anchor: anchor, close: close, place: place };
  function place() {
    if (!anchor.isConnected) { close(); return; }
    var box = anchor.getBoundingClientRect(), height = panel.offsetHeight, below = window.innerHeight - box.bottom - 12;
    var up = beside && box.top > height + 14 || below < height && box.top > below, from = box.bottom;
    // where there is no room above, it stands below what it is about, not over it
    if (!up && beside && window.innerHeight - beside.getBoundingClientRect().bottom - 14 > height) from = beside.getBoundingClientRect().bottom;
    panel.style.top = Math.max(8, up ? box.top - height - 6 : Math.min(from + 6, window.innerHeight - height - 8)) + "px";
    panel.style.left = Math.max(8, Math.min(box.left, document.body.clientWidth - panel.offsetWidth - 8)) + "px";
  }
  function outside(event) { if (!panel.contains(event.target) && !anchor.contains(event.target)) close(); }
  function key(event) {
    if (event.key === "Escape") { event.preventDefault(); event.stopImmediatePropagation(); close(true); return; }
    if (event.key === "Tab" && panel.contains(document.activeElement)) { event.stopImmediatePropagation(); keepTabInside(panel, event); }
  }
  function close(back) {
    if (popover !== me) return;
    popover = null;
    document.removeEventListener("mousedown", outside, true);
    document.removeEventListener("keydown", key, true);
    window.removeEventListener("resize", place);
    window.removeEventListener("scroll", place, true);
    anchor.setAttribute("aria-expanded", "false");
    panel.remove();
    if (back && anchor.isConnected) anchor.focus({ preventScroll: true });
    if (closed) closed();
    drawWaiting();
  }
  if (popover) popover.close();
  popover = me;
  anchor.setAttribute("aria-expanded", "true");
  document.addEventListener("mousedown", outside, true);
  document.addEventListener("keydown", key, true);
  window.addEventListener("resize", place);
  window.addEventListener("scroll", place, true);
  place();
  if (beside) {
    // on a small screen there is room for both once the page is scrolled a little
    var over = panel.getBoundingClientRect(), under = beside.getBoundingClientRect(), by = under.bottom + over.height + 15 - window.innerHeight;
    if (over.top < under.bottom && over.bottom > anchor.getBoundingClientRect().top && by > 0) {
      var part = beside.parentElement;
      while (part && !(part.scrollHeight > part.clientHeight + 1 && /auto|scroll/.test(getComputedStyle(part).overflowY))) part = part.parentElement;
      (part || window).scrollBy({ top: by, behavior: "instant" });
      place();
    }
  }
  return me;
}
