"use strict";

// Server validation shown on the page: field marks, locations and toasts.

// Field marks come from server responses, so any redraw (switching definitions, re-rendering a form) used to drop them
// until the next review. Re-apply them silently from the draft's current validation: no toasts, no scrolling,
// and only for the definition that owns the draft.
function restoreValidationMarks() {
  if (!state.draft || !state.detail || !state.canEdit) return;
  var name = state.detail.name;
  var kind = state.kind;
  var detailSeq = state.detailSeq;
  var seq = state.markSeq = (state.markSeq || 0) + 1;
  api("/api/draft/review").then(function (body) {
    if (seq !== state.markSeq || detailSeq !== state.detailSeq || kind !== state.kind) return;
    if (!body || body.name !== name || !body.validation) return;
    noteDraftReview(body);
    var contexts = kind === "triggers"
      ? [{ definition: name, area: "Trigger settings" }, { definition: name, area: "Review validation" }]
      : [{ definition: name, area: "Review validation" }];
    (body.validation.feedback || []).forEach(function (row) {
      var level = validationLevel(row);
      if (level !== "ERROR" && level !== "WARN") return;
      var target = null;
      var used = null;
      for (var i = 0; i < contexts.length && !target; i++) {
        used = contexts[i];
        target = findValidationTarget(row, used);
      }
      if (!target) return;
      var key = validationStateKey(used, structuredFieldPath(row) || validationFieldKey(row));
      markValidationTarget(target, level, key);
      validationFieldState[key] = { level: level, targetId: target.id };
    });
  }).catch(function () { /* marks are a convenience; the Review step still reports everything */ });
}

// The editor areas are identifiers in the code ("Command fields", "Action form"...); this is their shown name.
var AREA_KEYS = {
  "Command fields": "ui.area.commandFields", "Sequence invocation fields": "ui.area.invocationFields", "Action form": "ui.area.actionForm",
  "Trigger settings": "ui.area.triggerSettings", "Review validation": "ui.area.review", "Steps": "ui.area.steps", "Subcommands": "ui.area.subcommands"
};
function areaLabel(area) {
  return AREA_KEYS[area] ? t(AREA_KEYS[area]) : String(area);
}

// The place of a problem inside its definition, as the parser writes it ("subcommand stop > action 3"), in the reader's
// words: what it numbers or names, a list of actions, or a field.
var PLACE_KEYS = {
  "subcommand": "ui.place.subcommand", "action": "ui.place.action", "to-run step": "ui.place.step",
  "condition": "ui.place.condition", "proxy condition": "ui.place.proxyCondition"
};
function placeWords(where) {
  return String(where || "").split(" > ").filter(Boolean).map(function (part) {
    var numbered = /^(subcommand|action|to-run step|condition|proxy condition) (.+)$/.exec(part);
    if (numbered) return t(PLACE_KEYS[numbered[1]], { name: numbered[2] });
    return i18nLookup("registry.slot.trigger_" + part + ".label") === null ? fieldLabel(part) : slotWords(part);
  }).join(" › ");
}

function validationLocation(row, context) {
  var parts = [];
  var definition = row && row.definition || context && context.definition || state.detail && state.detail.name || state.selected;
  var where = placeWords(row && (row.where || row.route));
  if (definition) parts.push(String(definition));
  if (where) parts.push(where);
  if (context && context.area && !where) parts.push(areaLabel(context.area));
  var file = row && row.file || context && context.file;
  if (file) parts.push(String(file));
  return parts.join(" · ");
}

// "ERROR", "WARN" or whatever else the server names.
function validationLevel(row) {
  var level = String(row && row.level || "ERROR").toUpperCase();
  return level === "WARNING" ? "WARN" : level;
}

function validationLevelWord(level) {
  return level === "ERROR" ? t("ui.validation.level.error") : level === "WARN" ? t("ui.validation.level.warn") : t("ui.validation.level.note");
}

// The problem itself, without the place it starts with (that is shown beside it).
function problemText(row) {
  var detail = String(row && row.detail ? feedbackDetail(row) : t("ui.validation.failed"));
  var where = row && (row.where || row.route);
  return where && detail.indexOf(String(where) + ": ") === 0 ? detail.slice(String(where).length + 2) : detail;
}

function validationMessage(row, context) {
  var location = validationLocation(row, context);
  return (location ? location + ": " : "") + problemText(row);
}

// M11-T3: the structured field path the parser attached to a problem (for example "command", "on" or
// "actions.2.message"). It is null when the producer could not map the problem to a field.
function structuredFieldPath(row) {
  if (row && typeof row.field === "string" && row.field.trim()) return row.field.trim();
  return null;
}

// M11-T3: the one-based action position the server sent for a per-action diagnostic, when it knew it.
function structuredActionIndex(row) {
  if (row && typeof row.actionIndex === "number" && row.actionIndex > 0) return row.actionIndex;
  return null;
}

// The leaf key of a dotted field path ("actions.2.message" -> "message"); a bare key is returned unchanged.
function fieldLeafKey(fieldPath) {
  if (fieldPath === undefined || fieldPath === null) return null;
  var parts = String(fieldPath).split(".");
  return parts[parts.length - 1].replace(/^field-/, "").toLowerCase();
}

function validationFieldKey(row) {
  // Prefer the structured identity the parser attached. Only fall back to the explicit "field 'name'" phrase for
  // legacy rows with no structured field. Do not infer from arbitrary prose tokens: "missing required field
  // 'command'" also contains the English word "message", causing the prior false match.
  var path = structuredFieldPath(row);
  if (path) return fieldLeafKey(path);
  var detail = String(row && row.detail || "");
  var match = /\bfield\s+['"\`]([a-z][a-z0-9_-]*)['"\`]/i.exec(detail);
  if (!match) match = /\bmissing\s+(?:required\s+)?field\s+([a-z][a-z0-9_-]*)\b/i.exec(detail);
  return match ? match[1].toLowerCase() : null;
}

// prefix: what an editor puts before a field's key to make the id of its control.
function findFieldWithin(root, key, prefix) {
  if (!root || !key) return null;
  var fields = root.querySelectorAll("input, select, textarea");
  for (var i = 0; i < fields.length; i++) {
    if (String(fields[i].id || "").toLowerCase() === prefix + key) return fields[i];
  }
  return null;
}

function findTriggerFieldWithin(root, key) {
  if (!root || !key) return null;
  var fields = root.querySelectorAll("input, select, textarea, .trigger-condition-editor");
  for (var i = 0; i < fields.length; i++) {
    if (String(fields[i].id || "").toLowerCase() === "trigger-field-" + key) {
      return fields[i].getClientRects().length ? fields[i] : null;
    }
  }
  return null;
}

// Deterministic target resolution (M11-T3): structured action index first, then the structured field path, then an
// explicit API target, then the request's own action index. It never guesses a control from prose (the removed
// P2/P3/P4 fallbacks); an unmappable diagnostic returns null and is shown verbatim with no target.
// A diagnostic about a console step ("to-run.5.command") or a subcommand ("subcommands.help.message") targets the field
// of the open edit form when that very step or child is being edited, otherwise its row. Null when the panel does not
// show it (not loaded yet, or the key is not a row).
function nestedValidationTarget(row) {
  var path = structuredFieldPath(row);
  var match = path ? /^to-run\.([^.]+)(?:\.(.+))?$/.exec(path) : null;
  if (!match) return state.kind === "commands" ? partValidationTarget(path) : null;
  var input = match[2] && nestedState.stepEdit === match[1] ? document.getElementById("step-" + fieldLeafKey(match[2])) : null;
  return input || document.getElementById("step-row-" + match[1]);
}

// M43d: what a problem in an action is about: the action it names, at any depth ("2.branches.1.actions.3.message"), its field when that
// is open, or the branch.
function actionTarget(place, rest) {
  var match, row, node = null;
  while ((match = /^(\d+)(?:\.(.+))?$/.exec(rest))) {
    row = document.getElementById(placeId(place, Number(match[1]) - 1));
    if (!row) return node;
    node = row;
    var index = Number(match[1]) - 1, inside = /^((?:branches\.\d+\.)?[a-z_-]+)\.(\d.*)$/.exec(match[2] || ""), branch = /^branches\.(\d+)(?:\.|$)/.exec(match[2] || "");
    if (inside && !/^branches$/.test(inside[1])) { place = innerPlace(place, index, inside[1]); rest = inside[2]; continue; }
    if (branch) return document.getElementById(branchId(place, index, "branches." + branch[1] + ".actions")) || row;
    var open = formState.select && samePlace(formState.place, place) && formState.editIndex === index;
    return open && match[2] && actionControl(fieldLeafKey(match[2])) || row;
  }
  return node;
}

// M43c: the same for what stands below a command ("subcommands.home.usages.2.actions.3.message"): the action it names, the field when
// the part it is in is open, or that part.
function partValidationTarget(path) {
  var part = "", rest = String(path || ""), match;
  while ((match = /^(subcommands|usages)\.([^.]+)(?:\.(.*))?$/.exec(rest))) { part += match[1] === "usages" ? "#" + match[2] : (part ? "/" : "") + match[2]; rest = match[3] || ""; }
  match = /^(actions|on_failure|on_error)\.(\d.*)$/.exec(rest);
  if (!part && !(match && match[1] !== "actions")) return null;
  if (match) {
    return actionTarget({ part: part, slot: match[1] }, match[2]) || partNode(part);
  }
  var leaf = rest ? fieldLeafKey(rest.split(".")[0]) : "", open = leaf && tree.panel && tree.panel.part === part && tree.panel.node;
  return open && (document.getElementById("part-field-" + leaf) || document.getElementById("part-" + leaf)) || partNode(part);
}

// The action list a diagnostic is about: the first segment of its field path when that is one of the trigger's list
// keys ("on_failure.2.message"), otherwise the primary list.
function diagnosticListKey(row) {
  var path = structuredFieldPath(row);
  var first = path ? String(path).split(".")[0] : "";
  return first && actionSlotInfo(first) ? first : "actions";
}

function findValidationTarget(row, context) {
  context = context || {};
  var rowActionIndex = structuredActionIndex(row);
  var key = validationFieldKey(row) || (context.field ? fieldLeafKey(context.field) : null);

  // 0. A problem inside a console step or a subcommand targets that step or child.
  var nestedTarget = nestedValidationTarget(row);
  if (nestedTarget) return nestedTarget;
  // A nested problem whose step or child is not showing has no target: it must never fall back to a block or field of
  // the top-level definition.
  var nestedPath = structuredFieldPath(row);
  if (nestedPath && /^(to-run|subcommands|usages)\./.test(nestedPath)) return null;

  // 1. A per-action diagnostic targets its action block directly, in the list it belongs to. When another action
  //    list is showing (a trigger's on_failure while the diagnostic is about actions), it targets that list's tab, so
  //    a block of the wrong list is never marked.
  if (rowActionIndex !== null) {
    var rowList = diagnosticListKey(row);
    if (rowList !== currentActionSlot()) {
      var listTab = document.getElementById("action-slot-tab-" + rowList);
      if (listTab) return listTab;
    }
    var inList = /^[a-z_]+\.(\d.*)$/.exec(structuredFieldPath(row) || "");
    var actionBlock = inList && inList[1].indexOf(".") > 0 && /\.\d/.test(inList[1]) ? actionTarget(mainPlace(), inList[1]) : document.getElementById(placeId(mainPlace(), rowActionIndex - 1));
    if (actionBlock) return actionBlock;
  }

  // 2. Trigger controls that are not plain inputs: the events group and the scope select.
  if (context.area === "Trigger settings") {
    if (key === "on" || key === "event" || key === "events") {
      var events = document.getElementById("trigger-events");
      if (events) return events;
    }
    if (key === "scope") {
      var scope = document.getElementById("trigger-scope");
      if (scope) return scope;
    }
    var triggerField = findTriggerFieldWithin(document.getElementById("trigger-settings"), key);
    if (triggerField) return triggerField;
  }

  // 3. The structured field key, resolved within the editor named by the validation context: the command form and the
  // action form can both have a field of that name, and a scan of the whole page could pick a hidden one.
  if (key) {
    if (context.area === "Command fields") {
      var commandField = findFieldWithin(document.getElementById("form-fields"), key, "field-");
      if (commandField) return commandField;
    } else if (context.area === "Action form") {
      var actionField = findFieldWithin(document.getElementById("action-fields"), key, "action-field-");
      if (actionField) return actionField;
    } else {
      var commandCandidate = findFieldWithin(document.getElementById("form-fields"), key, "field-");
      if (commandCandidate && commandCandidate.getClientRects().length) return commandCandidate;
      var actionCandidate = findFieldWithin(document.getElementById("action-fields"), key, "action-field-");
      if (actionCandidate && actionCandidate.getClientRects().length) return actionCandidate;
    }
  }

  if (context.part) return context.field && document.getElementById("part-field-" + context.field) || partNode(context.part);

  // 4. API errors with an explicit target are safe only after parser feedback's field mapping was attempted.
  if (context.targetId) {
    var explicit = document.getElementById(context.targetId);
    if (explicit) return explicit;
  }

  // 5. The request's own action index, for a mutation error with no parser row.
  if (context.actionIndex !== undefined && context.actionIndex !== null) {
    var explicitAction = document.getElementById(placeId(context.place || mainPlace(), context.actionIndex - 1));
    if (explicitAction) return explicitAction;
  }
  return null;
}

function focusValidationTarget(target, context) {
  if (!target) target = findValidationTarget(null, context);
  if (!target || !document.body.contains(target)) return;
  // A diagnostic about another action list opens that list first.
  if (target.classList && target.classList.contains("slot-tab") && target.getAttribute("aria-pressed") !== "true") target.click();
  if (typeof revealDetailNode === "function") revealDetailNode(target);
  if (target.scrollIntoView) target.scrollIntoView({ behavior: scrollBehavior(), block: "center" });
  target.classList.add("validation-target");
  setTimeout(function () { if (target && target.classList) target.classList.remove("validation-target"); }, 3000);
  if (typeof target.focus === "function") target.focus({ preventScroll: true });
}

function showValidationToasts(validation, context) {
  clearToasts("validation");
  clearValidationMarks(context || {});
  if (!validation) return;
  var rows = (validation.feedback || []).filter(function (row) {
    var level = String(row && row.level || "").toUpperCase();
    return level === "ERROR" || level === "WARN" || level === "WARNING";
  });
  if (!rows.length) {
    if (!validation.ok || Number(validation.errors) > 0) {
      toast(t("ui.showValidationToasts.validationFailedOpenReview"), "error", function () { review(); }, "validation");
    }
    return;
  }

  // Mark every invalid field (M11-T3): a draft with more than four invalid fields marks all of them, not just the
  // first four. Each mark is keyed by editor context + field path so a later fix clears only its own field.
  rows.forEach(function (row) {
    var level = String(row.level || "ERROR").toUpperCase();
    var target = findValidationTarget(row, context || {});
    var fieldPath = structuredFieldPath(row) || validationFieldKey(row);
    if (target) {
      var key = validationStateKey(context || {}, fieldPath);
      markValidationTarget(target, level, key);
      validationFieldState[key] = { level: level, targetId: target.id };
    }
    // Fewer pop-ups: a warning is marked on its field (and named when the draft is saved); only an error pops up.
    // marksOnly: the caller lists the rows itself (the Review panel), so nothing pops up.
    if ((context && context.marksOnly) || level !== "ERROR") return;
    toast(validationMessage(row, context || {}), "error",
      target ? function () { focusValidationTarget(target, context || {}); } : null,
      "validation", target ? target.id : null);
  });
}

function showValidation(validation, context) {
  var hostId = context && context.validationHostId ? context.validationHostId : "validation";
  var host = document.getElementById(hostId);
  if (host) {
    host.textContent = "";
    host.className = "validation";
  }
  showValidationToasts(validation, context);
}
