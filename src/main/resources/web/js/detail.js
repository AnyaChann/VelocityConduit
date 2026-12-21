"use strict";

// The detail pane: loading a definition, renderDetail, the Enable switch and the state of the nested editors.

function select(item) {
  var nextTargetFile = null;
  if (item && typeof item.file === "string") {
    var selectedParts = item.file.replace(/\\/g, "/").split("/");
    nextTargetFile = selectedParts[selectedParts.length - 1] || null;
  }
  // The review panel shows the draft, whichever definition is open beside it, so choosing another one leaves it open;
  // with the panel closed, a review response still in flight is dropped.
  if (!state.reviewOpen) state.reviewSeq++;
  // Re-clicking the open definition must not reload it (that silently threw away anything typed in its forms).
  if (state.selected === item.name && state.detail && state.detail.name === item.name) {
    if (nextTargetFile && state.targetFileName !== nextTargetFile) {
      state.targetFileName = nextTargetFile;
      renderList(state.listBody);
    }
    scrollDetailIntoView();
    return;
  }
  guardUnsaved(function () {
    if (nextTargetFile) state.targetFileName = nextTargetFile;
    state.selected = item.name;
    state.restoreSelection = null;
    markSelected();
    saveWorkspace();
    loadDetail(item);
    scrollDetailIntoView(true);
  });
}

// Anti-jitter: while a definition is reloading (skeleton -> form -> async actions/preview), keep the pane at its previous
// height so the page does not collapse and re-grow. Released once the async parts have rendered.
function holdDetailHeight() {
  var d = document.getElementById("detail");
  if (d && d.offsetHeight > 0) d.style.minHeight = Math.min(d.offsetHeight, 1600) + "px";
}
function releaseDetailHeight() {
  var release = function () { var d = document.getElementById("detail"); if (d) d.style.minHeight = ""; };
  if (window.requestAnimationFrame) window.requestAnimationFrame(function () { window.requestAnimationFrame(release); });
  else release();
}

// The lists of one definition (actions, steps, subcommands) are requested together with the definition itself instead of
// after it, so opening one costs a single round trip and the page is drawn once. A request is used once, by the editor
// that asked for it, and only while it is fresh.
var prefetched = Object.create(null);
var capabilitiesByType = Object.create(null);
function prefetchGet(url) {
  var promise = api(url);
  promise.catch(function () { /* the consumer reports it; an unused request is simply dropped */ });
  prefetched[url] = { promise: promise, at: Date.now() };
  return promise;
}
function apiOrPrefetched(url) {
  var entry = prefetched[url];
  delete prefetched[url];
  return entry && Date.now() - entry.at < 10000 ? entry.promise : api(url);
}

function loadDetail(item) {
  var seq = ++state.detailSeq;
  var detail = document.getElementById("detail");
  // Reloading the definition that is already open (after an edit, a toggle, a conflict) redraws it in place: no skeleton,
  // no entrance animation, and unsaved text in its forms is carried over.
  var inPlace = !!(state.detail && state.detail.name === item.name && state.detailKind === state.kind && state.selected === item.name);
  var type = item.type || (inPlace ? state.detail.type : "");
  if (!inPlace) {
    state.recoveryReady = false;
    state.detail = null;
    holdDetailHeight();
    detail.textContent = "";
    for (var i = 0; i < 4; i++) detail.appendChild(el("div", { class: "skeleton line-skeleton", "aria-hidden": "true" }));
  }
  var base = "/api/" + state.kind + "/" + encodeURIComponent(item.name);
  var wanted = [];
  if (state.canEdit) {
    var slot = inPlace ? currentActionSlot() : "actions";
    var actionsUrl = base + "/actions" + (slot === "actions" ? "" : "?slot=" + encodeURIComponent(slot));
    if (state.kind === "triggers") wanted.push(actionsUrl);
    else {
      wanted.push(base + "/subcommands");
      // What a type owns is learned from an earlier open of that type; the first open of a type asks for it afterwards.
      var learned = { form: { capabilities: capabilitiesByType[type] } };
      if (commandHas(learned, "action_list")) wanted.push(actionsUrl);
      if (commandHas(learned, "step_list")) wanted.push(base + "/steps");
    }
  }
  prefetched = Object.create(null);
  var companions = wanted.map(function (url) { return prefetchGet(url).then(null, function () { return null; }); });
  api(base).then(function (body) {
    if (seq !== state.detailSeq) return null;
    // Wait briefly for the companions so everything appears together; a slow one is picked up by its own editor.
    var grace = new Promise(function (resolve) { setTimeout(resolve, 1500); });
    return Promise.race([Promise.all(companions), grace]).then(function () { return body; });
  }).then(function (body) {
    if (!body || seq !== state.detailSeq) return;
    if (!body.name) { renderDetailMessage(serverMessage(body, t("ui.detail.incomplete"))); return; }
    state.animateDetail = !inPlace;
    renderDetail(body);
    prefetched = Object.create(null);
  }).catch(function (error) {
    prefetched = Object.create(null);
    if (seq !== state.detailSeq) return;
    if (error.status === 404) {
      recoveryDefinitionGone(state.kind, item.name);
      state.selected = null;
      renderDetailMessage(PLACEHOLDER);
      toast(t("ui.loadDetail.definitionNoLongerExists"), "error");
      loadList();
      return;
    }
    handle(error, function () { loadDetail(item); });
  });
}

function renderDetailMessage(message) {
  var detail = document.getElementById("detail");
  detail.textContent = "";
  detail.appendChild(el("p", { class: "muted", text: message === PLACEHOLDER ? t(PLACEHOLDER) : message }));
  state.pendingDetailScroll = false;
  restorePageScroll();
}

// What a command's type owns in the editor (its own action list, its numbered step list) comes from the server's command
// type registry through the form; the page keeps no list of type ids.
function commandHas(detail, capability) {
  var caps = detail && detail.form && detail.form.capabilities;
  return !!caps && caps.indexOf(capability) >= 0;
}

function renderDetail(d) {
  var enabledKey = definitionKey(state.kind, d.name);
  var hasEnabledOverride = Object.prototype.hasOwnProperty.call(state.enabledOverrides, enabledKey);
  if (hasEnabledOverride) {
    d.enabled = state.enabledOverrides[enabledKey];
    d.enabledDraft = true;
    d.state = d.enabled ? t("ui.detail.enabledDraft") : t("ui.detail.disabledDraft");
    (Array.isArray(d.fields) ? d.fields : []).forEach(function (field) {
      if (field && field.key === "enabled") field.value = String(d.enabled);
    });
  }
  // Unsaved text of the definition that is already open survives a rebuild of the same definition (a conflict reload, an
  // enable toggle, a type change); a different definition starts clean.
  var sameDefinition = !!(state.detail && state.detail.name === d.name);
  // Whether that definition is still drawn right now (a sign-in again also resets recoveryReady, see the gate code).
  var stillDrawn = sameDefinition && !!document.querySelector("#detail .detail-head");
  var carriedInputs = {};
  if (sameDefinition) {
    // Per editor host: two hosts can use the same control id (the command form and the action form both have field-message).
    ["command-form", "trigger-settings", "trigger-after", "nested-steps", "nested-subcommands"].forEach(function (hostId) {
      var captured = captureUnsavedInputs(document.getElementById(hostId));
      if (Object.keys(captured).length) carriedInputs[hostId] = captured;
    });
  }
  state.carriedInputs = carriedInputs;
  state.carriedActionForm = sameDefinition ? captureActionFormForRedraw() : null;
  var restoreFocus = sameDefinition ? rememberFocus() : function () {};
  state.detail = d;
  state.detailKind = state.kind;
  if (state.kind === "commands" && d.type && d.form && Array.isArray(d.form.capabilities)) capabilitiesByType[d.type] = d.form.capabilities;
  var detail = document.getElementById("detail");
  detail.textContent = "";
  var detailHead = el("div", { class: "detail-head" }, [
    el("h2", { text: d.name }),
    el("span", { class: "badge", text: d.type || (state.kind === "triggers" ? "trigger" : "?") }),
    el("span", { id: "detail-enabled-status", class: "badge " + (d.enabled ? "ok" : "off") + (d.enabledDraft ? " warn" : ""), text: d.enabledDraft ? (d.enabled ? t("ui.detail.enabledDraft") : t("ui.detail.disabledDraft")) : stateWordFor(d.state) }),
    el("span", { class: "badge src-" + cls(d.origin), text: t("ui.detail.source", { origin: str(d.origin, t("ui.common.unknown")) }) })
  ]);
  Object.keys(d.textFormats || {}).forEach(function (key) {
    var info = d.textFormats[key] || {};
    var format = typeof info === "string" ? info : info.format;
    if (!format) return;
    detailHead.appendChild(el("span", {
      class: "badge " + (format === "MIXED" ? "warn" : (format === "LEGACY" || format === "MINIMESSAGE" ? "ok" : "muted")),
      title: diagText(info.text, info.message) || "",
      text: key + ": " + String(format).toLowerCase()
    }));
  });
  var exportKind = state.kind === "triggers" ? "trigger" : "command";
  detailHead.appendChild(el("div", { class: "detail-export" }, [
    exportIconButton("export-definition", "download", t("ui.export.button"), t("ui.export.buttonHint"),
      function () { openExportDialog({ scope: "definition", kind: exportKind, name: d.name }); }),
    state.kind === "triggers" ? exportIconButton("export-chain", "chain", t("ui.export.withChain"), t("ui.export.withChain"),
      function () { openExportDialog({ scope: "chain", kind: "trigger", name: d.name, direction: "down" }); }) : null
  ]));
  detail.appendChild(detailHead);
  detail.appendChild(el("p", { class: "muted mono detail-file", text: d.file }));

  if (d.canEditHere) {
    var enabledButton = el("button", {
      id: "enabled-toggle", type: "button", role: "switch",
      title: t("ui.renderDetail.hotEnableDisableSaves"),
      class: "switch" + (d.enabled ? " on" : ""),
      "aria-checked": String(!!d.enabled),
      onclick: function () { setDefinitionEnabled(!d.enabled); }
    }, [
      el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })]),
      el("span", { class: "switch-label", text: t("ui.renderDetail.enabled") })
    ]);
    // M34d: rename or delete this definition; both stage a draft, nothing is written until it is saved
    var renameButton = el("button", {
      id: "definition-rename", type: "button", class: "link btn-sm", title: t("ui.definitionOps.renameHint"),
      onclick: function () { openRenameDefinitionDialog(d); }
    }, [explorerActionIcon("pencil"), el("span", { text: t("ui.definitionOps.rename") })]);
    var deleteButton = el("button", {
      id: "definition-delete", type: "button", class: "link btn-sm danger", title: t("ui.definitionOps.deleteHint"),
      onclick: function () { confirmDeleteDefinition(d); }
    }, [explorerActionIcon("trash"), el("span", { text: t("ui.definitionOps.delete") })]);
    detail.appendChild(el("div", { class: "definition-actions" }, [enabledButton, renameButton, deleteButton]));
  }


  // Keep editable values in the same visual section as the definition preview instead of duplicating
  // them in a separate bordered editor card.
  var editableCommandForm = state.kind === "commands" && d.canEditHere && d.form;
  var sequenceInvocationOnly = !!(editableCommandForm && commandHas(d, "action_list"));
  var editableTriggerSettings = state.kind === "triggers" && d.canEditHere && d.trigger;
  var editableKeys = Object.create(null);
  if (editableCommandForm) {
    (d.form.fields || []).forEach(function (spec) {
      if (spec && spec.key !== undefined) editableKeys[String(spec.key)] = true;
    });
  }
  if (editableTriggerSettings) {
    // Keys with their own control (events, scope, the enable switch, each action list) come from the server.
    (d.trigger.dedicatedFields || []).forEach(function (key) { editableKeys[String(key)] = true; });
    (d.trigger.shownFields || []).forEach(function (key) { editableKeys[String(key)] = true; });
  }

  var fields = document.createElement("dl");
  fields.className = "fields";
  (Array.isArray(d.fields) ? d.fields : []).forEach(function (field) {
    if (!field || field.key === undefined || editableKeys[String(field.key)]) return;
    fields.appendChild(el("dt", { text: String(field.key) }));
    fields.appendChild(el("dd", { class: "mono", text: str(field.value, "—") }));
  });

  var hasEditableActions = d.canEditHere &&
    ((state.kind === "commands" && commandHas(d, "action_list")) || state.kind === "triggers");
  // One rail carries every editable part: each part is a stage whose header says what it is set to.
  var railHost = null;
  if (d.canEditHere && (state.kind === "triggers" ? !!d.trigger : !!d.form)) {
    if (!d.enabled) detail.appendChild(el("p", { class: "stage-off-note muted small", text: t("ui.renderDetail.disabledNoneRunsUntil") }));
    railHost = el("div", { id: "stages", class: "stages" });
    detail.appendChild(railHost);
  }
  var stageParent = railHost || detail;
  var afterStage = null;
  var runStage = null;
  var definitionPreviewHost = null;
  var commandFormHost = null;
  var triggerSettingsHost = null;
  var showFieldList = fields.childNodes.length > 0 && !editableCommandForm && !editableTriggerSettings;
  if (showFieldList || (editableCommandForm && !sequenceInvocationOnly) || editableTriggerSettings) {
    definitionPreviewHost = el("section", { class: "definition-preview" });
    // The read-only key list only helps when nothing here is editable; an editor shows the same values as controls.
    if (showFieldList) definitionPreviewHost.appendChild(fields);
    if (editableCommandForm && !sequenceInvocationOnly) {
      commandFormHost = el("div", { id: "command-form", class: "editor" });
      definitionPreviewHost.appendChild(commandFormHost);
    }
    if (editableTriggerSettings) {
      triggerSettingsHost = el("div", { id: "trigger-settings", class: "editor" });
      definitionPreviewHost.appendChild(triggerSettingsHost);
    }
    if (railHost && (editableTriggerSettings || commandFormHost)) {
      var firstStage = stageEl(editableTriggerSettings ? "when" : "command", { id: editableTriggerSettings ? "stage-when" : "stage-command" });
      firstStage.body.appendChild(definitionPreviewHost);
      railHost.appendChild(firstStage.root);
    } else {
      detail.appendChild(definitionPreviewHost);
    }
    if (commandFormHost) renderCommandForm(d.form, d.name, false);
  }

  if (hasEditableActions) {
    // Order follows the work: invocation fields (sequence only), the action list tabs and block editor, then the
    // preview of the selected list, so the preview reads as the result of what was just edited.
    var sequenceCommandHost = null;
    if (sequenceInvocationOnly) {
      sequenceCommandHost = el("div", { id: "command-form", class: "editor" });
      var commandStage = stageEl("command", { id: "stage-command" });
      commandStage.body.appendChild(el("div", { id: "action-preview", class: "action-preview" }, [sequenceCommandHost]));
      stageParent.appendChild(commandStage.root);
      renderCommandForm(d.form, d.name, true);
    }
    runStage = stageEl("run", { id: "stage-run" });
    stageParent.appendChild(runStage.root);
    var slotTabs = actionSlotTabs();
    if (slotTabs) {
      runStage.body.appendChild(slotTabs);
      runStage.body.appendChild(el("p", { id: "action-slot-help", class: "muted small slot-help", text: actionSlotHelp(currentActionSlot()) }));
    }
    runStage.body.appendChild(el("div", { id: "action-editor", class: "editor" }, [
      el("p", { class: "muted", text: t("ui.renderDetail.loadingActionBlocks") })
    ]));
    var previewDetails = el("details", { id: "preview-fold", class: "preview-fold" }, [
      el("summary", { text: t("ui.renderDetail.preview") }),
      el("div", { id: "action-preview-content" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingDraftPreview") })])
    ]);
    previewDetails.open = !!(state.openFolds && state.openFolds["preview-fold"]);
    previewDetails.addEventListener("toggle", function () {
      state.openFolds = state.openFolds || Object.create(null);
      state.openFolds["preview-fold"] = previewDetails.open;
    });
    runStage.body.appendChild(previewDetails);
    if (state.kind === "triggers") {
      afterStage = stageEl("after", { id: "stage-after" });
      afterStage.body.appendChild(el("div", { id: "trigger-after", class: "editor trigger-after" }));
      stageParent.appendChild(afterStage.root);
    }
    loadActions();
  } else if (d.actions && d.actions.length) {
    detail.appendChild(actionTimeline(d.actions));
  }
  // Rendered after the action editor exists, so settings that belong below the action lists can be placed there.
  if (triggerSettingsHost) renderTriggerSettings(d.trigger, d.name);

  // M13F F4.2/F4.3: nested builders for a command. Steps only exist on a console_command; subcommands on any command.
  var hasNested = state.kind === "commands" && d.canEditHere;
  if (hasNested && commandHas(d, "step_list")) {
    runStage = stageEl("run", { id: "stage-run" });
    runStage.body.appendChild(el("div", { id: "nested-steps", class: "editor" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingSteps") })]));
    stageParent.appendChild(runStage.root);
    nestedState.stepEdit = null;
    loadNested("steps");
  }
  if (hasNested) {
    var subsStage = stageEl("subs", { id: "sub-fold", open: false });
    subsStage.body.appendChild(el("div", { id: "nested-subcommands", class: "editor" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingSubcommands") })]));
    stageParent.appendChild(subsStage.root);
    nestedState.subEdit = null;
    loadNested("subcommands");
  }

  renderFlow();

  var dependencyHost = el("div", { id: "dependency-tree-host" });
  if (state.kind === "triggers") {
    // The chain map and the list of what this trigger starts belong to the end of its path.
    var chainParent = afterStage ? afterStage.body : detail;
    chainParent.appendChild(el("div", { id: "chain-map-host", class: "chain-map-host" }));
    chainParent.appendChild(el("details", { class: "stage-details" }, [
      el("summary", { text: t("ui.renderDetail.whatTriggerStartsAs") }),
      dependencyHost
    ]));
    renderChainMap();
  } else {
    (runStage ? runStage.body : detail).appendChild(dependencyHost);
  }
  renderDependencyTree(d, state.kind, dependencyHost);
  // M20b: what happened to this trigger lately, fetched only while the section is open
  if (state.kind === "triggers") {
    detail.appendChild(dryRunFold(d)); // M30: a dry run beside the trigger, the twin of editor dryrun
    detail.appendChild(historyFold(d.name));
  } else {
    detail.appendChild(dryRunFold(d)); // M31: and beside a command, from the line a player types
  }

  if (d.extraFields && d.extraFields.length) detail.appendChild(extraFields(d.extraFields));
  var note = (d.canEditHere ? "" : t("ui.renderDetail.readOnlyPreviewRendered"));
  if (note) detail.appendChild(el("p", { class: "muted small", text: note }));
  restorePageScroll();
  restoreFocus();
  saveWorkspace();
  settleDetailScroll();
  restoreValidationMarks();
  // A rebuild of a definition that is still drawn (a saved event tick, a conflict reload) is not a reload: the page
  // still holds every unsaved value, and the stored copy was taken before the save made some of it the new baseline.
  // Offering that stale copy would show a recovery banner for text nobody lost, so only the stored copy is refreshed
  // (debounced, so panels that restore carried text asynchronously are included) unless an offer is already pending.
  if (stillDrawn && state.recoveryReady && !state.recoveryOffer) scheduleRecoveryCapture();
  else ensureRecoveryOffer();
  if (!hasEditableActions) releaseDetailHeight();
  // Entrance animation only when a definition was just opened, never on in-place redraws after an edit.
  if (state.animateDetail) {
    state.animateDetail = false;
    detail.classList.remove("enter");
    void detail.offsetWidth;
    detail.classList.add("enter");
    setTimeout(function () { detail.classList.remove("enter"); }, 500);
  }
}

function displayEnabledValidation(validation) {
  var host = document.getElementById("enabled-validation");
  if (!host) return;
  host.textContent = "";
  host.className = "validation";
  if (!validation) return;
  if (validation.ok && !(validation.warnings > 0)) {
    host.textContent = t("ui.displayEnabledValidation.draftValid");
    host.classList.add("ok");
    return;
  }
  host.classList.add(validation.ok ? "warn" : "error");
  (validation.feedback || []).forEach(function (row) {
    host.appendChild(el("div", { class: "mono small", text: "[" + row.level + "] " + feedbackDetail(row) }));
  });
  if (!(validation.feedback || []).length) host.textContent = (validation.ok ? t("ui.displayEnabledValidation.draftValidWarnings") : t("ui.displayEnabledValidation.draftHasErrors"));
}

function setDefinitionEnabled(enabled) {
  if (!state.detail || state.busy) return;
  var name = state.detail.name;
  var kind = state.kind;
  var key = definitionKey(kind, name);
  state.busy = true;
  setBusy(true);
  api("/api/" + kind + "/" + encodeURIComponent(name) + "/enabled", { method: "POST", body: { enabled: enabled } })
    .then(function (resp) {
      if (resp && resp.needsConfirmation) {
        // Console/backend actions, on or off: nothing was written. The change is now this person's draft and the
        // answer carries its one-time apply code, so the confirm command is shown straight away.
        state.draft = resp.draft && typeof resp.draft === "object" ? resp.draft : state.draft;
        renderDraftPanel();
        renderConsoleConfirm(resp);
        return;
      }
      // The endpoint applies this one-field operation immediately using backup/validation/reload/rollback.
      // It does not create or mutate a detached draft.
      delete state.enabledOverrides[key];
      // Re-fetch the detail from the live catalog after the successful server-side reload.
      loadList();
      refreshDetail();
      var message = serverMessage(resp, t(resp.enabled ? "ui.toggle.enabled" : "ui.toggle.disabled", { name: name }));
      if (resp.backup) message += t("ui.setDefinitionEnabled.backup", { backup: resp.backup });
      if (resp.warning) message += " " + diagText(resp.warningText, resp.warning);
      toast(message, resp.warning ? "error" : (resp.changed ? "success" : "info"));
    })
    .catch(function (error) {
      // A pending draft against the same YAML source is deliberately protected from becoming stale.
      if (error && error.status === 422 && error.body && error.body.draft === null) { state.draft = null; renderDraftPanel(); }
      fail(error);
    })
    .then(function () { state.busy = false; setBusy(false); });
}

// M13F F4.2 / F4.3: the console_command step list and the one-level subcommand builder. Both read and write through
// /steps and /subcommands, which go through the shared core operations, and re-render from the server's response.
// Steps are a mapping on disk: the keys shown are the stored keys and are never renamed by an edit or a move.
var nestedState = { stepEdit: null, subEdit: null };

function loadNested(which) {
  if (!state.detail) return;
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  apiOrPrefetched("/api/" + kind + "/" + encodeURIComponent(name) + "/" + which)
    .then(function (body) {
      if (detailSeq !== state.detailSeq || state.selected !== name) return;
      renderNested(which, body[which], name);
    })
    .catch(function (error) {
      if (detailSeq !== state.detailSeq) return;
      var host = document.getElementById("nested-" + which);
      if (host) { host.textContent = ""; host.appendChild(el("p", { class: "muted small", text: t("ui.loadNested.couldNotLoad", { which: which }) })); }
      handle(error);
    });
}
