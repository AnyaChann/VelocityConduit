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
  state.detailLoading = seq; // until it is drawn; a newer load takes it over
  waitingRedraws = Object.create(null); // the whole definition is drawn from what the server has now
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
      wanted.push(actionsUrl, base + "/parts");
      // What a type owns is learned from an earlier open of that type; the first open of a type asks for it afterwards.
      var learned = { form: { capabilities: capabilitiesByType[type] } };
      if (commandHas(learned, "step_list")) wanted.push(base + "/steps");
    }
  }
  prefetched = Object.create(null);
  var companions = wanted.map(function (url) { return prefetchGet(url).then(null, function () { return null; }); });
  return api(base).then(function (body) {
    if (seq !== state.detailSeq) return null;
    // Wait briefly for the companions so everything appears together; a slow one is picked up by its own editor.
    var grace = new Promise(function (resolve) { setTimeout(resolve, 1500); });
    return Promise.race([Promise.all(companions), grace]).then(function () { return body; });
  }).then(function (body) {
    if (!body || seq !== state.detailSeq) return;
    if (!body.name) { renderDetailMessage(serverMessage(body, t("ui.detail.incomplete"))); return; }
    if (inPlace && holdsRedraw()) {
      prefetched = Object.create(null);
      drawAgain("detail", function () { loadDetail(item); }); // asked for once more by then
      return;
    }
    state.animateDetail = !inPlace;
    renderDetail(body);
    prefetched = Object.create(null);
  }).catch(function (error) {
    prefetched = Object.create(null);
    if (seq !== state.detailSeq) return;
    if (error.status === 404) {
      recoveryDefinitionGone(state.kind, item.name);
      state.selected = null;
      renderDetailMessage();
      toast(t("ui.loadDetail.definitionNoLongerExists"), "error");
      loadList();
      return;
    }
    handle(error, function () { loadDetail(item); });
  }).then(function () { if (state.detailLoading === seq) state.detailLoading = 0; });
}

// message: why nothing can be shown. Without one nothing is open, and the start page takes the place (start.js).
function renderDetailMessage(message) {
  var detail = document.getElementById("detail");
  detail.textContent = "";
  if (message) detail.appendChild(el("p", { class: "muted", text: message })); else startSync();
  state.pendingDetailScroll = false;
  syncDetailScreen();
  restorePageScroll();
}

// What a command's type owns in the editor (its own action list, its numbered step list) comes from the server's command
// type registry through the form; the page keeps no list of type ids.
function commandHas(detail, capability) {
  var caps = detail && detail.form && detail.form.capabilities;
  return !!caps && caps.indexOf(capability) >= 0;
}

// The settings of a definition that cannot be changed here (a read-only session, or a file the editor may not write), in
// the words the editor uses; the keys and the stored ids are in the tooltips. Its state is in the head of the page, and
// its actions, steps and subcommands are lists of their own.
function readOnlyFields(d) {
  var list = el("dl", { class: "fields" });
  function add(key, label, value) {
    if (!value) return;
    list.appendChild(el("dt", { title: key, text: label }));
    list.appendChild(typeof value === "string" ? el("dd", { text: value }) : value);
  }
  var trigger = state.kind === "triggers" ? d.trigger : null;
  if (trigger) {
    var info = trigger.eventInfo || {}, events = trigger.events || [], capabilities = trigger.eventCapabilities || {};
    var context = triggerExecutionContext(events, trigger.scope, trigger.eventContexts || {});
    add("on", fieldLabel("on"), el("dd", { title: events.join(", "), text: events.map(function (event) { return tx((info[event] || {}).label || event); }).join("\n") || "—" }));
    if (triggerRuleApplies(trigger.scopeWhen, events, context, capabilities)) {
      add("scope", t("ui.renderTriggerSettings.runs"), context === "proxy" ? t("ui.renderTriggerSettings.onceWholeProxy") : t("ui.renderTriggerSettings.eachOnlinePlayer"));
    }
    (trigger.fieldSpecs || []).forEach(function (spec) {
      if (!triggerRuleApplies(spec.when, events, context, capabilities)) return;
      var value = triggerFieldValue(trigger, spec.key);
      var conditions = spec.kind === "condition-tree" ? conditionWords(trigger, spec.key, value) : "";
      add(spec.key, conditions && spec.group ? tx(spec.group) : tx(String(spec.label || spec.key)), conditions || triggerValueWords(spec, value));
    });
    (trigger.actionSlots || []).slice(1).forEach(function (slot) {
      var own = triggerFieldValue(trigger, slot.key);
      if (Array.isArray(own) && own.length) add(slot.key, tx(slot.label), tn("ui.count.action", own.length));
    });
  } else if (d.form) {
    add("type", fieldLabel("type"), el("dd", { title: d.form.type, text: typeLabel(d.form.type, "commands") }));
    (d.form.fields || []).forEach(function (spec) {
      if (spec.key === "type" || spec.key === "enabled" || isListSpec(spec) || !spec.value) return;
      if (spec.kind === "CONDITION_TREE") { add(spec.key, fieldLabel(spec), conditionWords(d.form, spec.key, spec.tree) || spec.value); return; }
      if (spec.key === "missing" && /^\s*true\s*$/i.test(spec.value)) { add(spec.key, fieldLabel(spec), t("ui.missing.usage")); return; }
      var value = el("dd", { class: "mono", text: isBooleanSpec(spec) ? t(spec.value === "true" ? "ui.field.yes" : "ui.field.no") : spec.value });
      if (isLongTextSpec(spec)) {
        var seen = linePreviewBox();
        fillLinePreview(seen, spec.value);
        value.appendChild(seen);
      }
      add(spec.key, fieldLabel(spec), value);
    });
  } else {
    (Array.isArray(d.fields) ? d.fields : []).forEach(function (field) { if (field && field.key !== undefined) add(field.key, fieldLabel(field.key), str(field.value, "—")); });
  }
  return list;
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
    ["command-form", "trigger-settings", "trigger-after", "nested-steps"].forEach(function (hostId) {
      var captured = captureUnsavedInputs(document.getElementById(hostId));
      if (Object.keys(captured).length) carriedInputs[hostId] = captured;
    });
  }
  state.carriedInputs = carriedInputs;
  state.carriedActionForm = sameDefinition ? captureActionFormForRedraw() : null;
  state.keptConditions = sameDefinition ? unsavedConditions() : null;
  state.focusWaiting = null;
  var restoreFocus = sameDefinition ? rememberFocus() : function () { return true; };
  state.detail = d;
  state.detailKind = state.kind;
  if (state.kind === "commands" && d.type && d.form && Array.isArray(d.form.capabilities)) capabilitiesByType[d.type] = d.form.capabilities;
  var detail = document.getElementById("detail");
  detail.textContent = "";
  // M36: the head says each thing once. The name; one line with the file and where it came from in words; the switch
  // (or, read-only, the state); and one menu with Rename, Export and Delete. The type is shown by the type picker below.
  var exportKind = state.kind === "triggers" ? "trigger" : "command";
  var origin = originWords(d.origin);
  var sub = el("p", { class: "detail-sub" }, [
    el("span", { class: "mono detail-file", text: d.file }),
    el("span", { class: "detail-origin src-" + origin.id, text: origin.full })
  ]);
  Object.keys(d.textFormats || {}).forEach(function (key) {
    var info = d.textFormats[key] || {};
    var format = typeof info === "string" ? info : info.format;
    if (!format) return;
    // Only a text that mixes two colour formats needs attention here; the others are named beside their field.
    if (format !== "MIXED") return;
    sub.appendChild(el("span", { class: "detail-format warn", title: diagText(info.text, info.message) || t("ui.preview.mixed"), text: t("ui.renderDetail.mixedFormats", { field: fieldLabel(key) }) }));
  });
  var headSide = el("div", { class: "detail-head-side" });
  if (showPanel && (showPanel.kind !== state.kind || showPanel.name !== d.name)) closeShow(); // it belongs to the one before
  if (state.canEdit && hasShow(d.trigger && d.trigger.events)) headSide.appendChild(showButton("definition-show", "link btn-sm page-tool", function (event) { showMe(state.kind, d.name, event.currentTarget); }));
  headSide.appendChild(actionMenu("definition-menu", t("ui.detail.menu", { name: d.name }), [
    // M34d: rename or delete this definition; both stage a draft, nothing is written until it is saved
    d.canEditHere ? { id: "definition-rename", icon: "pencil", label: t("ui.definitionOps.rename"), hint: t("ui.definitionOps.renameHint"), onSelect: function () { openRenameDefinitionDialog(d); } } : null,
    { id: "export-definition", icon: "download", label: t("ui.export.button"), hint: t("ui.export.buttonHint"), onSelect: function () { openExportDialog({ scope: "definition", kind: exportKind, name: d.name }); } },
    state.kind === "triggers" ? { id: "export-chain", icon: "chain", label: t("ui.export.withChain"), hint: t("ui.export.withChain"), onSelect: function () { openExportDialog({ scope: "chain", kind: "trigger", name: d.name, direction: "down" }); } } : null,
    state.canEdit && !state.helpOpen ? { id: "definition-save-preset", icon: "preset", label: t("ui.presets.saveAs"), hint: t("ui.presets.saveAsHint"), onSelect: function () { openSavePreset(state.kind, { name: d.name }); } } : null,
    d.canEditHere ? { id: "definition-delete", icon: "trash", label: t("ui.definitionOps.delete"), hint: t("ui.definitionOps.deleteHint"), danger: true, onSelect: function () { confirmDeleteDefinition(d); } } : null
  ]));
  // The switch is the last one: it stands on the line of the page, which goes on from it only while the definition is on.
  if (d.canEditHere) {
    if (d.enabledDraft) headSide.appendChild(el("span", { id: "detail-enabled-status", class: "detail-state-draft", text: t("ui.detail.draftNote") }));
    headSide.appendChild(el("button", {
      id: "enabled-toggle", type: "button", role: "switch",
      title: t("ui.renderDetail.hotEnableDisableSaves"),
      class: "switch" + (d.enabled ? " on" : ""),
      "aria-checked": String(!!d.enabled),
      onclick: function () { setDefinitionEnabled(!d.enabled); }
    }, [
      el("span", { class: "switch-label", text: t("ui.renderDetail.enabled") }),
      el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })])
    ]));
  } else {
    headSide.appendChild(el("span", { id: "detail-enabled-status", class: "detail-state " + (d.enabled ? "on" : "off") }, [
      el("span", { text: d.enabledDraft ? (d.enabled ? t("ui.detail.enabledDraft") : t("ui.detail.disabledDraft")) : stateWordFor(d.state) }),
      el("span", { class: "detail-state-dot", "aria-hidden": "true" })
    ]));
  }
  detail.appendChild(el("div", { class: "detail-head" }, [
    el("div", { class: "detail-title" }, [el("h2", { text: d.name }), sub]),
    headSide
  ]));
  var tabs = detailTabs(state.kind);
  detail.appendChild(el("div", { class: "detail-tabs-row" }, [el("div", { class: "detail-tabs-line" }, [el("div", { class: "detail-tabs-wire" }, [tabs.bar]), doesViews()])]));
  Object.keys(tabs.panels).forEach(function (key) { detail.appendChild(tabs.panels[key]); });
  var doesPanel = el("div", { id: "does-form" });
  tabs.panels.does.appendChild(doesPanel);
  tabs.panels.does.appendChild(el("div", { id: "does-yaml", "data-of": state.kind, hidden: true }));

  // Keep editable values in the same visual section as the definition preview instead of duplicating
  // them in a separate bordered editor card.
  var editableCommandForm = state.kind === "commands" && d.canEditHere && d.form;
  var sequenceInvocationOnly = !!(editableCommandForm && commandHas(d, "action_list"));
  var editableTriggerSettings = state.kind === "triggers" && d.canEditHere && d.trigger;
  // The words only help when nothing here is editable; an editor shows the same values as controls.
  var fields = editableCommandForm || editableTriggerSettings ? null : readOnlyFields(d);
  var hasSteps = state.kind === "commands" && commandHas(d, "step_list"), hasActions = state.kind === "triggers" || commandHas(d, "action_list");
  // A command of any kind can be typed in other ways, each with its own actions: where there are none its part of the page stays away.
  var hasEditableActions = d.canEditHere && (state.kind === "triggers" || !!d.form);
  // One rail carries every editable part: each part is a stage whose header says what it is set to.
  var railHost = null;
  if (d.canEditHere && (state.kind === "triggers" ? !!d.trigger : !!d.form)) {
    if (!d.enabled) doesPanel.appendChild(el("p", { class: "stage-off-note muted small", text: t("ui.renderDetail.disabledNoneRunsUntil") }));
    railHost = el("div", { id: "stages", class: "stages" });
    doesPanel.appendChild(railHost);
  }
  var stageParent = railHost || doesPanel;
  var afterStage = null;
  var runStage = null;
  var definitionPreviewHost = null;
  var commandFormHost = null;
  var triggerSettingsHost = null;
  var showFieldList = !!fields && fields.childNodes.length > 0;
  if (showFieldList || (editableCommandForm && !sequenceInvocationOnly) || editableTriggerSettings) {
    definitionPreviewHost = el("section", { class: "definition-preview" });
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
      doesPanel.appendChild(definitionPreviewHost);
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
    if (!hasActions && !hasSteps) runStage.root.classList.add("in-more");
    stageParent.appendChild(runStage.root);
    if (hasSteps) {
      runStage.body.appendChild(el("div", { id: "nested-steps", class: "editor" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingSteps") })]));
      nestedState.stepEdit = null;
      loadNested("steps");
    }
    var slotTabs = actionSlotTabs();
    if (slotTabs) {
      runStage.body.appendChild(slotTabs);
      runStage.body.appendChild(el("p", { id: "action-slot-help", class: "muted small slot-help", text: actionSlotHelp(currentActionSlot()) }));
    }
    runStage.body.appendChild(el("div", { id: "action-editor", class: "editor" }, hasActions ? [
      el("p", { class: "muted", text: t("ui.renderDetail.loadingActionBlocks") })
    ] : []));
    var previewDetails = el("details", { id: "preview-fold", class: "preview-fold" }, [
      el("summary", { text: t("ui.renderDetail.preview") }),
      el("div", { id: "action-preview-content" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingDraftPreview") })])
    ]);
    previewDetails.open = !!(state.openFolds && state.openFolds["preview-fold"]);
    previewDetails.addEventListener("toggle", function () {
      state.openFolds = state.openFolds || Object.create(null);
      state.openFolds["preview-fold"] = previewDetails.open;
    });
    previewDetails.hidden = !hasActions;
    runStage.body.appendChild(previewDetails);
    if (state.kind === "triggers") {
      afterStage = stageEl("after", { id: "stage-after" });
      afterStage.body.appendChild(el("div", { id: "trigger-after", class: "editor trigger-after" }));
      stageParent.appendChild(afterStage.root);
    }
    loadActions();
  } else if (d.actions && d.actions.length) {
    doesPanel.appendChild(actionTimeline(d.actions));
  }
  // Rendered after the action editor exists, so settings that belong below the action lists can be placed there.
  if (triggerSettingsHost) renderTriggerSettings(d.trigger, d.name);
  state.keptConditions = null;

  // M13F F4.3: the subcommands of a command, drawn with its actions (parts.js)
  if (state.kind === "commands" && hasEditableActions) {
    var subsStage = stageEl("subs", { id: "sub-fold", open: false });
    subsStage.body.appendChild(el("div", { id: "nested-subcommands", class: "editor" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingSubcommands") })]));
    stageParent.appendChild(subsStage.root);
  }
  // Where nothing can be changed they are plain lists; one is shown when there is something in it.
  if (state.kind === "commands" && !d.canEditHere) {
    if (hasSteps) {
      doesPanel.appendChild(el("section", { class: "timeline", hidden: true }, [el("h3"), el("div", { id: "nested-steps" })]));
      loadNested("steps");
    }
    var others = el("section", { class: "timeline", id: "still-parts" });
    doesPanel.appendChild(others);
    loadStillParts(others);
  }

  renderFlow();

  // M36: what this starts and what starts it have their own tab (the map first for a trigger, then the list)
  var dependencyHost = el("div", { id: "dependency-tree-host" });
  if (state.kind === "triggers") {
    tabs.panels.links.appendChild(el("div", { id: "chain-map-host", class: "chain-map-host" }));
    renderChainMap();
  }
  tabs.panels.links.appendChild(dependencyHost);
  renderDependencyTree(d, state.kind, dependencyHost);
  // M30/M31: a dry run beside the definition; M20b: what happened to a trigger lately. Each is built the first time its
  // tab is opened (the fold inside opens with it, so the fold's own lazy build runs unchanged).
  tabs.panels["try"].appendChild(dryRunFold(d));
  if (state.kind === "triggers") tabs.panels.runs.appendChild(historyFold(d.name));

  if (d.extraFields && d.extraFields.length) doesPanel.appendChild(extraFields(d.extraFields));
  var note = (d.canEditHere ? "" : t("ui.renderDetail.readOnlyPreviewRendered"));
  if (note) doesPanel.appendChild(el("p", { class: "muted small", text: note }));
  showDetailTab(state.detailTab || "does", false);
  restorePageScroll();
  if (!restoreFocus()) {
    state.focusWaiting = restoreFocus;
    setTimeout(function () { if (state.focusWaiting === restoreFocus) state.focusWaiting = null; }, 2000);
  }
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

// M36: the detail pane's tabs. "What it does" holds the editor, as a form or as YAML (doesViews); "Try it" the dry run; "Recent
// runs" (triggers only) the run history; "Links" what this starts and what starts it. A third entry is the tab's name where the
// tabs share the width of a phone. The chosen tab is kept while moving between definitions of the same kind. Arrow keys, Home
// and End move between tabs (one tab stop, as in the WAI-ARIA tabs pattern).
var DETAIL_TABS = {
  commands: [["does", "ui.detailTabs.does"], ["try", "ui.detailTabs.try"], ["links", "ui.detailTabs.links"]],
  triggers: [["does", "ui.detailTabs.does"], ["try", "ui.detailTabs.try"], ["runs", "ui.detailTabs.runs", "ui.detailTabs.runsShort"], ["links", "ui.detailTabs.links"]]
};

function detailTabs(kind) {
  var list = DETAIL_TABS[kind === "triggers" ? "triggers" : "commands"];
  var bar = el("div", { id: "detail-tabs", class: "detail-tabs", role: "tablist", "aria-label": t("ui.detailTabs.label") });
  var panels = {};
  list.forEach(function (entry) {
    var key = entry[0];
    var tab = el("button", {
      type: "button", role: "tab", id: "detail-tab-" + key, class: "detail-tab", "aria-controls": "detail-panel-" + key,
      "aria-selected": "false", tabindex: "-1", "data-tab": key, "aria-label": entry[2] ? t(entry[1]) : null
    }, entry[2] ? [el("span", { class: "tab-whole", text: t(entry[1]) }), el("span", { class: "tab-short", text: t(entry[2]) })] : [t(entry[1])]);
    tab.addEventListener("click", function () { showDetailTab(key, true); });
    bar.appendChild(tab);
    panels[key] = el("div", { id: "detail-panel-" + key, class: "detail-panel detail-panel-" + key, role: "tabpanel", "aria-labelledby": "detail-tab-" + key, hidden: true });
  });
  bar.addEventListener("keydown", function (event) {
    var tabs = Array.prototype.slice.call(bar.querySelectorAll("[role=tab]"));
    var at = tabs.indexOf(document.activeElement);
    if (at < 0) return;
    var next = null;
    if (event.key === "ArrowRight") next = tabs[(at + 1) % tabs.length];
    else if (event.key === "ArrowLeft") next = tabs[(at - 1 + tabs.length) % tabs.length];
    else if (event.key === "Home") next = tabs[0];
    else if (event.key === "End") next = tabs[tabs.length - 1];
    if (!next) return;
    event.preventDefault();
    showDetailTab(next.getAttribute("data-tab"), true);
    next.focus();
  });
  return { bar: bar, panels: panels };
}

function showDetailTab(key, chosen) {
  var bar = document.getElementById("detail-tabs");
  if (!bar) return;
  if (!document.getElementById("detail-panel-" + key)) key = "does";
  Array.prototype.forEach.call(bar.querySelectorAll("[role=tab]"), function (tab) {
    var on = tab.getAttribute("data-tab") === key;
    tab.setAttribute("aria-selected", String(on));
    tab.setAttribute("tabindex", on ? "0" : "-1");
    tab.classList.toggle("active", on);
    var panel = document.getElementById(tab.getAttribute("aria-controls"));
    if (panel) panel.hidden = !on;
  });
  if (chosen) state.detailTab = key;
  // A fold inside the tab (the dry run, the run history) opens with it, so its first build happens now.
  var panel = document.getElementById("detail-panel-" + key);
  var fold = panel && panel.querySelector(":scope > details");
  if (fold && !fold.open) fold.open = true;
  var views = document.getElementById("does-views");
  if (views) views.hidden = key !== "does";
  showDoesView(state.doesYaml, false);
  drawPageWire();
}

// M40d: What it does, as a form or as YAML (yaml-view.js): two views of one thing. The choice is kept from one definition to
// the next, as the tab is. The line of the page goes around the chosen one (shell-wire.js).
function doesViews() {
  function view(id, word, icon, yaml) {
    var button = withIcon(el("button", { type: "button", id: id, class: "link does-view", text: word, onclick: function () { showDoesView(yaml, true); } }), icon);
    button.lastChild.setAttribute("data-word", word); // keeps the room that it needs when it is chosen (css/detail.css)
    return button;
  }
  return el("div", { id: "does-views", class: "does-views", role: "group", "aria-label": t("ui.detailTabs.view") }, [
    view("does-view-form", t("ui.detailTabs.form"), "form", false), view("does-view-yaml", t("ui.detailTabs.yaml"), "code", true)
  ]);
}

function showDoesView(yaml, chosen) {
  var form = document.getElementById("does-form");
  if (!form) return;
  yaml = !!yaml;
  if (chosen) state.doesYaml = yaml;
  form.hidden = yaml;
  document.getElementById("does-yaml").hidden = !yaml;
  document.getElementById("does-view-form").setAttribute("aria-pressed", String(!yaml));
  document.getElementById("does-view-yaml").setAttribute("aria-pressed", String(yaml));
  syncYaml();
  if (chosen) drawPageWire();
}

// The tab, the view and the part that hold a node are shown before the page scrolls to it (a jump from the flow, a validation mark).
function revealDetailNode(node) {
  var panel = node && node.closest ? node.closest(".detail-panel") : null;
  if (panel && panel.hidden) showDetailTab(panel.id.replace("detail-panel-", ""), true);
  if (node && node.closest && node.closest("#does-form[hidden]")) showDoesView(false, true);
  bringOutPartOf(node);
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
var nestedState = { stepEdit: null };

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
