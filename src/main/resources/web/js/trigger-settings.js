"use strict";

// The trigger settings editor: events, conditions, limits and the event picker.

// Trigger event and scope are one settings transaction. Keep Scope available as soon as interval is selected,
// rather than freezing its visibility to the event set that happened to be loaded when this form was opened.
function triggerFieldValue(trigger, key) {
  return trigger && trigger.values && Object.prototype.hasOwnProperty.call(trigger.values, key)
    ? trigger.values[key] : undefined;
}

function triggerFieldText(value) {
  if (value === undefined || value === null) return "";
  return Array.isArray(value) ? value.join(", ") : String(value);
}

function triggerFieldJson(value) {
  return JSON.stringify(value === undefined || value === null ? [] : value, null, 2);
}

// M13F F6: the condition vocabulary (leaves, their value shape, groups, depth limit) comes from the server's condition
// registry through the trigger settings, never from lists in this file. A leaf is edited by its value kind.
function triggerConditionSchema(trigger, key) {
  var all = (trigger && trigger.conditionSchema) || {};
  return all[key === "proxy_conditions" ? "proxy" : "player"] || { leaves: [], groups: [], maxDepth: 8 };
}

// M16: "Needs VeloAuth: Not installed" for an event or condition whose integration is not active. The server only sends
// needsName / needsState for those, so an active integration (or none) adds nothing.
function integrationNeedsText(item) {
  if (!item || !item.needsState) return "";
  var states = {
    absent: t("configs.integrationState.absent"),
    incompatible: t("configs.integrationState.incompatible"),
    failed: t("configs.integrationState.failed"),
    disabled: t("configs.integrationState.disabled")
  };
  return t("ui.integrationNeeds", { name: String(item.needsName || ""), state: states[item.needsState] || String(item.needsState) });
}

function triggerConditionLeaf(schema, type) {
  var leaves = schema.leaves || [];
  for (var i = 0; i < leaves.length; i++) if (leaves[i].id === type) return leaves[i];
  return null;
}

function triggerConditionNames(schema) {
  return (schema.leaves || []).map(function (leaf) { return leaf.id; }).concat(schema.groups || []);
}

function isWholeNonNegative(value) {
  return typeof value !== "object" && /^(?:0|[1-9]\d*)$/.test(String(value));
}

// A value is representable when its shape fits the leaf's kind; the server parser still decides whether it is valid.
function triggerConditionValueFits(kind, value) {
  if (kind === "boolean") return value === true || value === false || /^(true|false)$/i.test(String(value));
  if (kind === "count_or_range") {
    if (value && typeof value === "object") {
      if (Array.isArray(value)) return false;
      var bounds = Object.keys(value);
      return bounds.every(function (field) { return (field === "min" || field === "max") && isWholeNonNegative(value[field]); });
    }
    return isWholeNonNegative(value);
  }
  if (kind === "text_or_list") {
    var values = Array.isArray(value) ? value : [value];
    return values.length > 0 && values.every(function (item) { return item !== null && item !== undefined && typeof item !== "object"; });
  }
  return value !== null && value !== undefined && typeof value !== "object";
}

function normaliseTriggerConditionTree(raw, schema) {
  if (!Array.isArray(raw)) return null;
  var groups = schema.groups || [];
  function cloneNode(node) {
    if (!node || typeof node !== "object" || Array.isArray(node)) return null;
    var keys = Object.keys(node);
    if (keys.length !== 1) return null;
    var type = keys[0];
    var value = node[type];
    if (groups.indexOf(type) >= 0) {
      var children = Array.isArray(value) ? value : (value && typeof value === "object" ? [value] : null);
      if (!children) return null;
      var cloned = [];
      for (var i = 0; i < children.length; i++) {
        var child = cloneNode(children[i]);
        if (!child) return null;
        cloned.push(child);
      }
      var group = {};
      group[type] = cloned;
      return group;
    }
    var leafDef = triggerConditionLeaf(schema, type);
    if (!leafDef || !triggerConditionValueFits(leafDef.kind, value)) return null;
    var leaf = {};
    try { leaf[type] = value === undefined ? null : JSON.parse(JSON.stringify(value)); }
    catch (error) { return null; }
    return leaf;
  }
  var result = [];
  for (var i = 0; i < raw.length; i++) {
    var node = cloneNode(raw[i]);
    if (!node) return null;
    result.push(node);
  }
  return result;
}

function defaultTriggerConditionNode(type, schema) {
  var groups = schema.groups || [];
  var first = (schema.leaves || [])[0];
  if (groups.indexOf(type) >= 0) {
    var child = {};
    if (first) child[first.id] = JSON.parse(JSON.stringify(first.default === undefined ? "" : first.default));
    var group = {};
    group[type] = first ? [child] : [];
    return group;
  }
  var leaf = triggerConditionLeaf(schema, type);
  var node = {};
  node[type] = leaf ? JSON.parse(JSON.stringify(leaf.default === undefined ? "" : leaf.default)) : "";
  return node;
}

// Registered servers and online players from the proxy, for value suggestions and condition tests. Cached briefly so
// several editors on one page share a request; a failure just means no suggestions.
var liveFactsCache = null;
function loadLiveFacts() {
  var now = Date.now();
  if (liveFactsCache && now - liveFactsCache.at < 20000) return liveFactsCache.promise;
  var promise = api("/api/live").catch(function () { return { available: false, servers: [], players: [], onlinePlayers: 0 }; });
  liveFactsCache = { at: now, promise: promise };
  return promise;
}

function createTriggerConditionEditor(trigger, key) {
  var raw = triggerFieldValue(trigger, key);
  if (raw === undefined || raw === null) raw = [];
  var schema = triggerConditionSchema(trigger, key);
  var tree = normaliseTriggerConditionTree(raw, schema);
  if (!tree) return null;

  var proxy = key === "proxy_conditions";
  var groups = schema.groups || [];
  var firstLeaf = (schema.leaves || [])[0];
  var firstLeafId = firstLeaf ? firstLeaf.id : "";
  // Safe limits come from the server's parsers (ConditionLimits); 0 means the server sent none, so none is enforced here.
  var limits = schema.limits || {};
  var maxNodes = Number(limits.maxNodes) || 0;
  var maxValues = Number(limits.maxValues) || 0;
  var maxTextLength = Number(limits.maxTextLength) || 0;
  function countNodes(list) {
    var total = 0;
    (Array.isArray(list) ? list : []).forEach(function (node) {
      total += 1;
      var type = node && typeof node === "object" ? Object.keys(node)[0] : null;
      if (type && (schema.groups || []).indexOf(type) >= 0 && Array.isArray(node[type])) total += countNodes(node[type]);
    });
    return total;
  }
  // Whether `extra` more conditions or groups still fit; a new group counts its first condition too.
  function hasRoom(extra) { return !maxNodes || countNodes(root._conditionValue || tree) + extra <= maxNodes; }
  function limitText() { return t("ui.createTriggerConditionEditor.limitReached", { max: maxNodes }); }
  function limitAdd(button, extra) {
    if (!hasRoom(extra)) { button.disabled = true; button.title = limitText(); }
    return button;
  }
  var root = el("div", {
    id: "trigger-field-" + key,
    class: "trigger-condition-editor",
    tabindex: "-1",
    "aria-label": (proxy ? t("ui.createTriggerConditionEditor.proxyConditionBuilder") : t("ui.createTriggerConditionEditor.playerConditionBuilder"))
  });
  root._conditionValue = tree;
  var groupInfo = schema.groupInfo || {};
  var subject = tx(schema.subject || "");

  // ---- reading a condition as words ----
  function leafPhrase(id, negated) {
    var leaf = triggerConditionLeaf(schema, id);
    if (leaf && leaf.label) return negated ? (leaf.negLabel ? tx(leaf.negLabel) : "not " + tx(leaf.label)) : tx(leaf.label);
    var plain = String(id).replace(/_/g, " ");
    return negated ? "not " + plain : plain;
  }
  function isGroupNode(node) { return groups.indexOf(Object.keys(node)[0]) >= 0; }
  function valueWords(id, value) {
    var leaf = triggerConditionLeaf(schema, id);
    if (leaf && leaf.kind === "boolean") return "";
    if (Array.isArray(value)) return value.length ? value.join(" or ") : "…";
    if (value && typeof value === "object") {
      var hasMin = value.min !== undefined && value.min !== null && value.min !== "";
      var hasMax = value.max !== undefined && value.max !== null && value.max !== "";
      if (hasMin && hasMax) return t("ui.createTriggerConditionEditor.between", { value: value.min, value2: value.max });
      if (hasMin) return t("ui.createTriggerConditionEditor.atLeast", { value: value.min });
      if (hasMax) return t("ui.createTriggerConditionEditor.atMost", { value: value.max });
      return "…";
    }
    return value === "" || value === null || value === undefined ? "…" : String(value);
  }
  // A leaf, or a 'not' around one leaf, is one row: what is checked, whether it must hold, and the value.
  function asRow(node) {
    var id = Object.keys(node)[0];
    var value = node[id];
    if (id === "not" && groups.indexOf("not") >= 0 && Array.isArray(value) && value.length === 1 && !isGroupNode(value[0])) {
      var inner = Object.keys(value[0])[0];
      return { id: inner, negated: true, value: value[0][inner] };
    }
    if (isGroupNode(node)) return null;
    var leaf = triggerConditionLeaf(schema, id);
    if (leaf && leaf.kind === "boolean") {
      return { id: id, negated: value === false || String(value).toLowerCase() === "false", value: true };
    }
    return { id: id, negated: false, value: value };
  }
  function rowNode(row) {
    var leaf = triggerConditionLeaf(schema, row.id);
    var node = {};
    if (leaf && leaf.kind === "boolean") { node[row.id] = !row.negated; return node; }
    node[row.id] = row.value;
    if (!row.negated) return node;
    return { not: [node] };
  }
  function sentence(list, joiner) {
    return list.map(function (node) {
      var row = asRow(node);
      if (row) {
        var words = valueWords(row.id, row.value);
        return leafPhrase(row.id, row.negated) + (words ? " " + words : "");
      }
      var type = Object.keys(node)[0];
      var children = Array.isArray(node[type]) ? node[type] : [];
      if (type === "any") return "(" + sentence(children, t("ui.conditions.or")) + ")";
      if (type === "not") return t("ui.conditions.notGroup", { inner: sentence(children, t("ui.flow.and")) });
      return "(" + sentence(children, t("ui.flow.and")) + ")";
    }).join(joiner);
  }
  function summaryText() {
    if (!tree.length) return t("ui.createTriggerConditionEditor.noConditionsActionsRun");
    var simple = simpleShape();
    var body = simple ? sentence(simple.rows.map(rowNode), simple.mode === "any" ? " or " : " and ") : sentence(tree, " and ");
    return t("ui.createTriggerConditionEditor.runsOnlyIf", { subject: (subject ? subject + " " : ""), body: body });
  }
  function updateSummary() {
    var node = root.querySelector(".trigger-condition-summary");
    if (node) node.textContent = summaryText();
    if (lastTest) { lastTest = null; markRows(); }
  }

  // ---- simple list: Match all / any over rows; anything else needs the group builder ----
  function simpleShape() {
    var mode = "all";
    var list = tree;
    if (tree.length === 1 && Object.keys(tree[0])[0] === "any" && Array.isArray(tree[0].any)) {
      mode = "any";
      list = tree[0].any;
    }
    var rows = [];
    for (var i = 0; i < list.length; i++) {
      var row = asRow(list[i]);
      if (!row) return null;
      rows.push(row);
    }
    return { mode: mode, rows: rows };
  }
  function writeSimple(shape) {
    var nodes = shape.rows.map(rowNode);
    tree = shape.mode === "any" && nodes.length > 0 ? [{ any: nodes }] : nodes;
    root._conditionValue = tree;
  }
  // The group builder stays chosen across redraws of this trigger; a tree the simple list cannot show always needs it.
  var modeKey = (trigger && trigger.name ? trigger.name : "") + ":" + key;
  state.conditionAdvanced = state.conditionAdvanced || Object.create(null);
  var advanced = !simpleShape() || state.conditionAdvanced[modeKey] === true;
  function setAdvanced(on) {
    advanced = on;
    state.conditionAdvanced[modeKey] = on;
    repaint(true);
  }

  function listAtPath(path) {
    var list = tree;
    (path || []).forEach(function (index) {
      var node = list[index];
      if (!node || typeof node !== "object") { list = []; return; }
      var type = Object.keys(node)[0];
      list = groups.indexOf(type) >= 0 && Array.isArray(node[type]) ? node[type] : [];
    });
    return list;
  }

  function appendValueEditor(host, type, value, onValue) {
    var leafDef = triggerConditionLeaf(schema, type);
    var kind = leafDef ? leafDef.kind : "text";
    if (kind === "boolean") {
      var bool = el("select", { class: "trigger-condition-value", "aria-label": t("ui.createTriggerConditionEditor.value", { g: type.replace(/_/g, " ") }) });
      [["true", leafPhrase(type, false)], ["false", leafPhrase(type, true)]].forEach(function (option) {
        bool.appendChild(el("option", { value: option[0], text: option[1] }));
      });
      bool.value = value === false || String(value).toLowerCase() === "false" ? "false" : "true";
      bool.addEventListener("change", function () { onValue(bool.value === "true"); });
      host.appendChild(bool);
      return;
    }

    if (kind === "count_or_range") {
      var range = value && typeof value === "object" && !Array.isArray(value);
      var mode = el("select", { class: "trigger-condition-mode", "aria-label": t("ui.createTriggerConditionEditor.onlinePlayerMatchingMode") });
      mode.appendChild(el("option", { value: "exact", text: t("ui.createTriggerConditionEditor.exactly") }));
      mode.appendChild(el("option", { value: "range", text: t("ui.createTriggerConditionEditor.betweenMinMax") }));
      mode.value = range ? "range" : "exact";
      host.appendChild(mode);
      var exact = el("input", { type: "number", min: "0", step: "1", class: "trigger-condition-value", placeholder: t("ui.createTriggerConditionEditor.playerCount"), "aria-label": t("ui.createTriggerConditionEditor.exactOnlinePlayerCount") });
      var min = el("input", { type: "number", min: "0", step: "1", class: "trigger-condition-value", placeholder: t("ui.createTriggerConditionEditor.noMinimum"), "aria-label": t("ui.createTriggerConditionEditor.minimumOnlinePlayers") });
      var max = el("input", { type: "number", min: "0", step: "1", class: "trigger-condition-value", placeholder: t("ui.createTriggerConditionEditor.noMaximum"), "aria-label": t("ui.createTriggerConditionEditor.maximumOnlinePlayers") });
      exact.value = range ? "" : (value === undefined || value === null ? "" : String(value));
      min.value = range && value.min !== undefined && value.min !== null ? String(value.min) : "";
      max.value = range && value.max !== undefined && value.max !== null ? String(value.max) : "";
      function syncOnlinePlayers() {
        if (mode.value === "range") {
          var limits = {};
          if (min.value.trim() !== "") limits.min = Number(min.value);
          if (max.value.trim() !== "") limits.max = Number(max.value);
          onValue(limits);
        } else {
          onValue(exact.value.trim() === "" ? "" : Number(exact.value));
        }
      }
      function showOnlineMode(updateValue) {
        exact.classList.toggle("hidden", mode.value === "range");
        min.classList.toggle("hidden", mode.value !== "range");
        max.classList.toggle("hidden", mode.value !== "range");
        if (updateValue) syncOnlinePlayers();
      }
      mode.addEventListener("change", function () { showOnlineMode(true); });
      exact.addEventListener("input", syncOnlinePlayers);
      min.addEventListener("input", syncOnlinePlayers);
      max.addEventListener("input", syncOnlinePlayers);
      host.appendChild(exact);
      host.appendChild(min);
      host.appendChild(max);
      // Merely opening the editor must not coerce an existing numeric/string YAML scalar.
      showOnlineMode(false);
      return;
    }

    var listLike = kind === "text_or_list";
    var wasList = Array.isArray(value);
    var input = el("input", {
      type: "text",
      class: "trigger-condition-value",
      placeholder: (listLike ? t("ui.createTriggerConditionEditor.oneValueSeparateMultiple") : ((leafDef && tx(leafDef.help)) || "Enter a value")),
      "aria-label": t("ui.createTriggerConditionEditor.conditionValue", { g: type.replace(/_/g, " ") })
    });
    // A typed list is one input holding several values, so only a single value is capped here; each value's length and
    // the number of values are flagged as they are typed, and the server refuses a tree that is over a limit.
    if (maxTextLength && !listLike) input.maxLength = maxTextLength;
    input.value = Array.isArray(value) ? value.join(", ") : (value === undefined || value === null ? "" : String(value));
    input.addEventListener("input", function () {
      var parts = input.value.split(",").map(function (part) { return part.trim(); }).filter(Boolean);
      var next;
      if (!listLike) next = input.value;
      else if (wasList || parts.length > 1) next = parts;
      else next = input.value;
      var tooMany = listLike && maxValues && parts.length > maxValues;
      var tooLong = maxTextLength && parts.some(function (part) { return part.length > maxTextLength; });
      input.setAttribute("aria-invalid", tooMany || tooLong ? "true" : "false");
      input.title = tooMany ? t("ui.createTriggerConditionEditor.tooManyValues", { max: maxValues }) : tooLong ? t("ui.createTriggerConditionEditor.valueTooLong", { max: maxTextLength }) : "";
      onValue(next);
      if (refreshSuggestions) refreshSuggestions();
    });
    host.appendChild(input);

    // Values the proxy knows (registered servers) or the condition declares (VeloAuth methods), one click to add.
    var suggestions = null;
    var refreshSuggestions = null;
    var fixedOptions = leafDef && Array.isArray(leafDef.options) ? leafDef.options : [];
    var liveSource = leafDef && leafDef.suggest ? String(leafDef.suggest) : "";
    if (fixedOptions.length || liveSource) {
      var chips = el("div", { class: "trigger-condition-suggest", "aria-label": t("ui.createTriggerConditionEditor.suggestions") });
      host.appendChild(chips);
      refreshSuggestions = function () {
        if (!suggestions) return;
        var used = input.value.split(",").map(function (part) { return part.trim().toLowerCase(); }).filter(Boolean);
        chips.textContent = "";
        suggestions.filter(function (option) { return used.indexOf(String(option).toLowerCase()) < 0; }).slice(0, 12).forEach(function (option) {
          var chip = el("button", { type: "button", class: "suggest-chip", text: "+ " + option, title: t("ui.createTriggerConditionEditor.add", { option: option }) });
          chip.addEventListener("click", function () {
            var parts = input.value.split(",").map(function (part) { return part.trim(); }).filter(Boolean);
            if (listLike) parts.push(String(option)); else parts = [String(option)];
            input.value = parts.join(", ");
            input.dispatchEvent(new Event("input", { bubbles: true }));
            input.dispatchEvent(new Event("change", { bubbles: true }));
          });
          chips.appendChild(chip);
        });
      };
      if (fixedOptions.length) { suggestions = fixedOptions.slice(); refreshSuggestions(); }
      else loadLiveFacts().then(function (live) {
        suggestions = (live && Array.isArray(live[liveSource]) ? live[liveSource] : []);
        refreshSuggestions();
      });
    }
  }

  function renderList(list, path, depth) {
    var container = el("div", { class: "trigger-condition-list" + (path.length ? " nested" : "") });
    if (!list.length && path.length) {
      container.appendChild(el("p", { class: "muted small", text: t("ui.createTriggerConditionEditor.groupNeedsAtLeast") }));
    }
    list.forEach(function (node, index) {
      var type = Object.keys(node)[0];
      var isGroup = groups.indexOf(type) >= 0;
      var value = node[type];
      var item = el("div", { class: "trigger-condition-node" + (isGroup ? " is-group" : "") });
      var header = el("div", { class: "trigger-condition-node-head" });
      var select = el("select", { class: "trigger-condition-type", "aria-label": t("ui.createTriggerConditionEditor.conditionType") });
      var options = triggerConditionNames(schema);
      if (options.indexOf(type) < 0) options.unshift(type);
      var groupInfo = schema.groupInfo || {};
      options.forEach(function (option) {
        var label = groupInfo[option] && groupInfo[option].label ? tx(groupInfo[option].label) : leafPhrase(option, false);
        var needs = integrationNeedsText(triggerConditionLeaf(schema, option));
        select.appendChild(el("option", { value: option, text: needs ? label + " (" + needs + ")" : label }));
      });
      select.value = type;
      select.addEventListener("change", function () {
        list[index] = defaultTriggerConditionNode(select.value, schema);
        root._conditionValue = tree;
        repaint();
      });
      header.appendChild(select);
      var remove = iconButton("trash", (isGroup ? t("ui.createTriggerConditionEditor.removeGroup") : t("ui.createTriggerConditionEditor.removeCondition")), false, function () {
        list.splice(index, 1);
        root._conditionValue = tree;
        repaint();
      }, true);
      remove.classList.add("trigger-condition-remove");
      item.appendChild(header);

      if (isGroup) {
        var children = Array.isArray(value) ? value : [];
        item.appendChild(el("p", { class: "muted small trigger-condition-group-note", text: tx(((schema.groupInfo || {})[type] || {}).help || "") }));
        item.appendChild(renderList(children, path.concat(index), depth + 1));
        var childActions = [limitAdd(el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.condition") }), 1)];
        childActions[0].addEventListener("click", function () {
          children.push(defaultTriggerConditionNode(firstLeafId, schema));
          root._conditionValue = tree;
          repaint();
        });
        if (depth < (schema.maxDepth || 8) - 1) {
          var addGroup = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.group") });
          addGroup.addEventListener("click", function () {
            children.push(defaultTriggerConditionNode(groups[0], schema));
            root._conditionValue = tree;
            repaint();
          });
          childActions.push(limitAdd(addGroup, 2));
        }
        if (!hasRoom(1)) childActions.push(el("span", { class: "muted small", text: limitText() }));
        item.appendChild(el("div", { class: "trigger-condition-actions" }, childActions));
        header.appendChild(remove);
      } else {
        // A leaf reads as one line: what is checked, the value, and its remove button.
        var valueHost = el("div", { class: "trigger-condition-value-wrap" });
        appendValueEditor(valueHost, type, value, function (next) {
          node[type] = next;
          root._conditionValue = tree;
          updateSummary();
        });
        header.appendChild(valueHost);
        header.appendChild(remove);
      }
      container.appendChild(item);
    });
    return container;
  }

  // A complete tree saves itself shortly after a change; one with an empty value waits until it is filled in, so adding
  // a condition does not immediately report "value required".
  var painted = false;
  // One key per condition editor, so two editors on the page never cancel each other's pending write.
  var saveKey = "conditions:" + Math.random().toString(36).slice(2);
  function incomplete(list) {
    return list.some(function (node) {
      var type = Object.keys(node)[0];
      var value = node[type];
      if (groups.indexOf(type) >= 0) return !Array.isArray(value) || !value.length || incomplete(value);
      if (value === "" || value === null || value === undefined) return true;
      if (Array.isArray(value)) return !value.length;
      if (typeof value === "object") return !Object.keys(value).length;
      return false;
    });
  }
  function scheduleSave() {
    cancelDraftWrite(saveKey);
    var waiting = root.querySelector(".trigger-condition-waiting");
    if (waiting) waiting.classList.toggle("hidden", !incomplete(tree));
    if (incomplete(tree)) return;
    deferDraftWrite(saveKey, function () { if (typeof root._onCommit === "function") root._onCommit(); }, 400);
  }
  root.addEventListener("change", scheduleSave);

  function renderSimple() {
    var shape = simpleShape();
    if (shape.rows.length > 1 && groups.indexOf("any") >= 0) {
      var match = el("select", { class: "trigger-condition-match", "aria-label": t("ui.createTriggerConditionEditor.howConditionsCombine") });
      match.appendChild(el("option", { value: "all", text: t("ui.createTriggerConditionEditor.allTheseMustTrue") }));
      match.appendChild(el("option", { value: "any", text: t("ui.createTriggerConditionEditor.anyOneTheseEnough") }));
      match.value = shape.mode;
      match.addEventListener("change", function () { shape.mode = match.value; writeSimple(shape); repaint(); });
      root.appendChild(el("div", { class: "trigger-condition-match-row" }, [match]));
    }
    var list = el("div", { class: "trigger-condition-list" });
    shape.rows.forEach(function (row, index) {
      var line = el("div", { class: "trigger-condition-node" });
      var head = el("div", { class: "trigger-condition-node-head" });
      if (subject) head.appendChild(el("span", { class: "trigger-condition-subject", text: subject.charAt(0).toUpperCase() + subject.slice(1) }));
      // One select names the check and whether it must hold: "is on server" / "is not on server".
      var what = el("select", { class: "trigger-condition-type", "aria-label": t("ui.createTriggerConditionEditor.condition2") });
      (schema.leaves || []).forEach(function (leaf) {
        var needs = integrationNeedsText(leaf);
        what.appendChild(el("option", { value: leaf.id + ":yes", text: leafPhrase(leaf.id, false) + (needs ? " (" + needs + ")" : "") }));
        what.appendChild(el("option", { value: leaf.id + ":no", text: leafPhrase(leaf.id, true) + (needs ? " (" + needs + ")" : "") }));
      });
      what.value = row.id + (row.negated ? ":no" : ":yes");
      what.addEventListener("change", function () {
        var parts = what.value.split(":");
        var changedLeaf = parts[0] !== row.id;
        row.id = parts[0];
        row.negated = parts[1] === "no";
        if (changedLeaf) {
          var fresh = defaultTriggerConditionNode(row.id, schema);
          row.value = fresh[row.id];
        }
        writeSimple(shape);
        repaint();
      });
      head.appendChild(what);
      var leaf = triggerConditionLeaf(schema, row.id);
      if (!(leaf && leaf.kind === "boolean")) {
        var valueHost = el("div", { class: "trigger-condition-value-wrap" });
        appendValueEditor(valueHost, row.id, row.value, function (next) {
          row.value = next;
          writeSimple(shape);
          updateSummary();
        });
        head.appendChild(valueHost);
      }
      var remove = iconButton("trash", t("ui.createTriggerConditionEditor.removeCondition"), false, function () {
        shape.rows.splice(index, 1);
        writeSimple(shape);
        repaint();
      }, true);
      remove.classList.add("trigger-condition-remove");
      head.appendChild(remove);
      line.appendChild(head);
      list.appendChild(line);
    });
    root.appendChild(list);
    var add = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.condition") });
    add.addEventListener("click", function () {
      var fresh = defaultTriggerConditionNode(firstLeafId, schema);
      shape.rows.push(asRow(fresh));
      writeSimple(shape);
      repaint();
    });
    limitAdd(add, 1);
    var actions = [add];
    if (!hasRoom(1)) actions.push(el("span", { class: "muted small", text: limitText() }));
    if (groups.length) {
      var toAdvanced = el("button", { type: "button", class: "link add-link subtle", text: t("ui.createTriggerConditionEditor.useGroupsAdvanced") });
      toAdvanced.addEventListener("click", function () { setAdvanced(true); });
      actions.push(toAdvanced);
    }
    return actions;
  }

  function renderAdvanced() {
    root.appendChild(renderList(tree, [], 0));
    var add = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.condition") });
    add.addEventListener("click", function () {
      tree.push(defaultTriggerConditionNode(firstLeafId, schema));
      root._conditionValue = tree;
      repaint();
    });
    limitAdd(add, 1);
    var actions = [add];
    if (!hasRoom(1)) actions.push(el("span", { class: "muted small", text: limitText() }));
    if (groups.length) {
      var addGroup = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.group") });
      addGroup.addEventListener("click", function () {
        tree.push(defaultTriggerConditionNode(groups[0], schema));
        root._conditionValue = tree;
        repaint();
      });
      actions.push(limitAdd(addGroup, 2));
    }
    if (simpleShape()) {
      var toSimple = el("button", { type: "button", class: "link add-link subtle", text: t("ui.createTriggerConditionEditor.backSimpleList") });
      toSimple.addEventListener("click", function () { setAdvanced(false); });
      actions.push(toSimple);
    }
    return actions;
  }

  // ---- "Would this run for …?" against an online player (or the current player count) ----
  var lastTest = null;
  state.conditionTestPlayer = state.conditionTestPlayer || "";
  function treeUses(predicate) {
    var found = false;
    (function walk(list) {
      list.forEach(function (node) {
        var type = Object.keys(node)[0];
        if (groups.indexOf(type) >= 0) walk(Array.isArray(node[type]) ? node[type] : []);
        else if (predicate(triggerConditionLeaf(schema, type))) found = true;
      });
    })(tree);
    return found;
  }
  function markRows() {
    var rows = root.querySelectorAll(".trigger-condition-list:not(.nested) > .trigger-condition-node");
    Array.prototype.forEach.call(rows, function (row, index) {
      row.classList.remove("test-pass", "test-fail");
      var old = row.querySelector(".test-mark");
      if (old) old.remove();
      if (!lastTest || advanced || !Array.isArray(lastTest.rows) || index >= lastTest.rows.length) return;
      var ok = lastTest.rows[index] === true;
      row.classList.add(ok ? "test-pass" : "test-fail");
      var head = row.querySelector(".trigger-condition-node-head");
      if (head) head.insertBefore(el("span", { class: "test-mark", title: (ok ? t("ui.createTriggerConditionEditor.trueTest") : t("ui.createTriggerConditionEditor.falseTest")), text: ok ? "✓" : "✗" }), head.firstChild);
    });
  }
  function renderTest() {
    var box = el("div", { class: "trigger-condition-test" });
    var result = el("p", { class: "trigger-condition-test-result muted small", "aria-live": "polite" });
    var run = withIcon(el("button", { type: "button", class: "secondary condition-test-run", text: (proxy ? t("ui.createTriggerConditionEditor.testNow") : t("ui.createTriggerConditionEditor.test")) }), "play");
    var body = { field: key };
    var controls = [el("span", { class: "trigger-condition-test-title", text: (proxy ? t("ui.createTriggerConditionEditor.wouldRunNow") : t("ui.createTriggerConditionEditor.wouldRun")) })];
    var who = null, firstJoin = null, optionLeaf = null, optionSelect = null;
    if (!proxy) {
      who = el("select", { id: "condition-test-player-" + key, "aria-label": t("ui.createTriggerConditionEditor.onlinePlayerTest") });
      controls.push(who);
      if (treeUses(function (leaf) { return leaf && leaf.kind === "boolean"; })) {
        firstJoin = el("input", { type: "checkbox", id: "condition-test-first-" + key });
        controls.push(el("label", { class: "trigger-condition-test-check", for: "condition-test-first-" + key }, [firstJoin, el("span", { text: t("ui.createTriggerConditionEditor.asTheirFirstJoin") })]));
      }
      (schema.leaves || []).forEach(function (leaf) {
        if (optionLeaf || !Array.isArray(leaf.options) || !leaf.options.length) return;
        if (!treeUses(function (used) { return used && used.id === leaf.id; })) return;
        optionLeaf = leaf;
        optionSelect = el("select", { "aria-label": leafPhrase(leaf.id, false) });
        optionSelect.appendChild(el("option", { value: "", text: t("ui.conditions.anyOption", { phrase: leafPhrase(leaf.id, false) }) }));
        leaf.options.forEach(function (option) { optionSelect.appendChild(el("option", { value: option, text: leafPhrase(leaf.id, false) + " " + option })); });
        controls.push(optionSelect);
      });
      loadLiveFacts().then(function (live) {
        var players = live && Array.isArray(live.players) ? live.players : [];
        who.textContent = "";
        players.forEach(function (name) { who.appendChild(el("option", { value: name, text: name })); });
        if (players.indexOf(state.conditionTestPlayer) >= 0) who.value = state.conditionTestPlayer;
        if (who._selectUiSync) who._selectUiSync();
        if (!players.length) {
          run.disabled = true;
          result.textContent = t("ui.createTriggerConditionEditor.noPlayersOnlineTest");
        }
      });
      who.addEventListener("change", function (event) { event.stopPropagation(); state.conditionTestPlayer = who.value; });
    }
    controls.push(run);
    // The test's own controls never count as a change to the conditions.
    box.addEventListener("change", function (event) { event.stopPropagation(); });
    box.addEventListener("input", function (event) { event.stopPropagation(); });
    run.addEventListener("click", function () {
      if (incomplete(tree)) { result.textContent = t("ui.createTriggerConditionEditor.fillEveryValueTest"); return; }
      body.value = tree;
      if (who) body.player = who.value;
      if (firstJoin) body.firstJoin = firstJoin.checked;
      if (optionSelect) body.authMethod = optionSelect.value;
      run.disabled = true;
      api("/api/conditions/test", { method: "POST", body: body }).then(function (answer) {
        lastTest = answer;
        var where = answer.server ? t("ui.test.onServer", { server: answer.server }) : "";
        result.textContent = proxy
          ? t(answer.pass ? "ui.test.runsNow" : "ui.test.notNow", { online: answer.onlinePlayers })
          : t(answer.pass ? "ui.test.runsFor" : "ui.test.notFor", { player: answer.player, where: where });
        result.className = "trigger-condition-test-result small " + (answer.pass ? "test-pass" : "test-fail");
        markRows();
      }).catch(function (error) {
        lastTest = null;
        markRows();
        result.textContent = (error && error.message ? error.message : t("ui.createTriggerConditionEditor.testCouldNotRun"));
        result.className = "trigger-condition-test-result small test-fail";
      }).then(function () { run.disabled = false; });
    });
    box.appendChild(el("div", { class: "trigger-condition-test-row" }, controls));
    box.appendChild(result);
    return box;
  }

  // viewOnly: a change of presentation (simple list / groups), not of the conditions, so nothing is saved.
  function repaint(viewOnly) {
    root.textContent = "";
    root._conditionValue = tree;
    root.appendChild(el("p", { class: "trigger-condition-summary", "aria-live": "polite", text: summaryText() }));
    var actions = advanced ? renderAdvanced() : renderSimple();
    actions.push(el("span", { class: "muted small trigger-condition-waiting hidden", text: t("ui.createTriggerConditionEditor.fillEveryValueSave") }));
    root.appendChild(el("div", { class: "trigger-condition-actions" }, actions));
    if (maxNodes) root.appendChild(el("p", { class: "muted small trigger-condition-count", text: t("ui.createTriggerConditionEditor.count", { count: countNodes(tree), max: maxNodes }) }));
    if (!viewOnly) lastTest = null;
    root.appendChild(renderTest());
    Array.prototype.forEach.call(root.querySelectorAll("select"), decorateSelect);
    markRows();
    if (painted && !viewOnly) scheduleSave();
    painted = true;
  }

  repaint();
  return root;
}

function createTriggerFieldEditor(trigger, name, spec) {
  if (!spec || !spec.key) return null;
  var key = String(spec.key);
  var kind = String(spec.kind || "text");
  var labelText = tx(String(spec.label || key));
  var value = triggerFieldValue(trigger, key);
  var hasValue = value !== undefined && value !== null;
  var row = el("div", { class: "trigger-setting-field", dataset: { triggerRule: String(spec.when || "") } });
  var id = "trigger-field-" + key;
  var label = el("label", { text: labelText, for: id });
  if (kind !== "boolean") row.appendChild(label);
  var control;

  if (kind === "boolean") {
    control = el("input", { id: id, type: "checkbox", class: "trigger-setting-boolean" });
    control.checked = value === true || String(value).toLowerCase() === "true";
    control.defaultChecked = control.checked;
    row.appendChild(el("label", { class: "trigger-setting-check", for: id }, [control, el("span", { text: labelText })]));
  } else if (kind === "select") {
    control = el("select", { id: id, class: "trigger-setting-input" });
    (Array.isArray(spec.options) ? spec.options : []).forEach(function (option) {
      if (!option) return;
      control.appendChild(el("option", { value: String(option.value), text: tx(String(option.label)) }));
    });
    control.value = hasValue ? String(value) : "";
    control.defaultValue = control.value;
    row.appendChild(control);
    decorateSelect(control);
  } else if (kind === "condition-tree") {
    control = createTriggerConditionEditor(trigger, key);
    if (control) {
      row.appendChild(control);
    } else {
      // Keep malformed hand-written values editable without normalising or discarding their original structure.
      control = el("textarea", { id: id, class: "field-textarea trigger-setting-json", rows: "4", spellcheck: "false", placeholder: "[]" });
      control.value = triggerFieldJson(value);
      control.defaultValue = control.value;
      control.addEventListener("input", function () { scheduleAutoGrow(control); });
      row.appendChild(el("div", { class: "field-control" }, [control]));
      scheduleAutoGrow(control);
    }
  } else if (kind === "json") {
    control = el("textarea", { id: id, class: "field-textarea trigger-setting-json", rows: "4", spellcheck: "false", placeholder: spec.placeholder || "[]" });
    control.value = triggerFieldJson(value);
    control.defaultValue = control.value;
    control.addEventListener("input", function () { scheduleAutoGrow(control); });
    row.appendChild(el("div", { class: "field-control" }, [control]));
    scheduleAutoGrow(control);
  } else {
    // M17g: an example reads as one ("e.g. 3"), not as a value already set.
    control = el("input", {
      id: id, type: kind === "number" ? "number" : "text",
      class: "trigger-setting-input", placeholder: spec.placeholder ? i18nT("ui.field.example", { value: tx(String(spec.placeholder)) }) : ""
    });
    control.value = triggerFieldText(value);
    control.defaultValue = control.value;
    if (kind === "number") control.min = "1";
    row.appendChild(el("div", { class: "field-control" }, [control]));
  }

  if (spec.help) {
    row.title = tx(String(spec.help));
    if (control && control.setAttribute && !control.getAttribute("placeholder") && kind !== "boolean" && kind !== "select") control.setAttribute("placeholder", tx(String(spec.help)));
  }
  if (kind === "condition-tree" && control && control.classList && control.classList.contains("trigger-condition-editor")) {
    control._onCommit = function () { submitTriggerField(name, key, control, kind, false, spec.required === true, true); };
  } else if (kind === "condition-tree" || kind === "json") {
    // Hand-written values the builder cannot show stay raw text and are saved on purpose.
    var save = el("button", { type: "button", class: "secondary", text: t("ui.createTriggerFieldEditor.saveConditions") });
    save.addEventListener("click", function () { submitTriggerField(name, key, control, kind, false, spec.required === true); });
    row.appendChild(el("div", { class: "form-actions trigger-setting-actions" }, [save]));
  } else {
    // Committing a value (Enter, leaving the field, a click) saves it; an empty optional field removes the setting.
    control.addEventListener("change", function () { submitTriggerField(name, key, control, kind, false, spec.required === true, true); });
  }
  return row;
}

function submitTriggerField(name, key, control, kind, clear, required, quiet) {
  var value;
  if (!clear) {
    try {
      if (kind === "boolean") value = !!control.checked;
      else if (kind === "number") {
        if (!String(control.value || "").trim()) clear = true;
        else {
          value = Number(control.value);
          if (!Number.isInteger(value)) throw new Error(t("ui.field.wholeNumber"));
        }
      } else if (kind === "list") {
        value = String(control.value || "").split(",").map(function (part) { return part.trim(); }).filter(Boolean);
        if (!value.length) {
          if (required) throw new Error(t("ui.field.atLeastOne"));
          clear = true;
        }
      } else if (kind === "condition-tree") {
        value = control._conditionValue !== undefined ? control._conditionValue : JSON.parse(control.value || "[]");
      } else if (kind === "json") {
        value = JSON.parse(control.value || "[]");
      } else {
        value = String(control.value || "").trim();
        if (!value) {
          if (required) throw new Error(t("ui.field.required"));
          clear = true;
        }
      }
    } catch (error) {
      formError({ message: t(kind === "json" ? "ui.field.invalidJson" : "ui.field.invalid", { key: key, reason: str(error && error.message, t("ui.field.checkValue")) }) },
        { definition: name, area: "Trigger settings", field: key });
      return;
    }
  }

  api("/api/triggers/" + encodeURIComponent(name) + "/trigger", {
    method: "POST",
    body: clear ? { op: "field", field: key, clear: true } : { op: "field", field: key, value: value }
  }).then(function (resp) {
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    showValidationToasts(resp.validation, { definition: name, area: "Trigger settings", field: key });
    renderDraftPanel();
    hideReview();
    if (state.selected === name) refreshDetail();
    if (!quiet && resp.validation && resp.validation.ok && !(resp.validation.warnings > 0)) {
      toast(t("ui.submitTriggerField.savedDraft", { name: name, key: key }), "success");
    }
  }).catch(function (error) {
    formError(error, { definition: name, area: "Trigger settings", field: key });
  });
}

// The full trigger form is driven by TriggerSchema: only fields valid for the selected event/scope are shown.
// Trigger visibility is evaluated from server-provided predicates and event execution-context metadata.
// Adding an event does not require adding event-specific branches to this browser code.
function triggerExecutionContext(events, scope, eventContexts) {
  var proxyWide = (events || []).some(function (event) {
    var execution = eventContexts && eventContexts[event];
    return execution === "proxy" || (execution === "scope" && scope === "proxy");
  });
  return proxyWide ? "proxy" : "player";
}

function triggerRuleApplies(rule, events, context, eventCapabilities) {
  if (!rule) return true;
  return String(rule).split("&").every(function (condition) {
    if (!condition) return true;
    if (condition.indexOf("event:") === 0) {
      return (events || []).indexOf(condition.slice("event:".length)) >= 0;
    }
    if (condition.indexOf("capability:") === 0) {
      var capability = condition.slice("capability:".length);
      return (events || []).some(function (event) {
        return eventCapabilities && Array.isArray(eventCapabilities[event])
          && eventCapabilities[event].indexOf(capability) >= 0;
      });
    }
    if (condition === "context:player") return context === "player";
    if (condition === "context:proxy") return context === "proxy";
    return false;
  });
}

function triggerConfiguredValue(value) {
  if (Array.isArray(value)) return value.length + (value.length === 1 ? " item" : " items");
  if (value && typeof value === "object") return Object.keys(value).length + " fields";
  if (typeof value === "boolean") return value ? "enabled" : "disabled";
  return String(value);
}

// The event list floats under the chosen events; one page-wide listener closes whichever one is open.
var eventPickerDismiss = null;
document.addEventListener("pointerdown", function (event) { if (eventPickerDismiss) eventPickerDismiss(event); }, true);
document.addEventListener("keydown", function (event) { if (event.key === "Escape" && eventPickerDismiss) eventPickerDismiss(event); });

function renderTriggerSettings(t, name) {
  var host = document.getElementById("trigger-settings");
  if (!host) return;
  var afterHost = document.getElementById("trigger-after");
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "trigger-settings");
  if (afterHost) {
    var carriedAfter = mergeCarriedInputs(captureUnsavedInputs(afterHost), "trigger-after");
    Object.keys(carriedAfter).forEach(function (id) { carried[id] = carriedAfter[id]; });
    afterHost.textContent = "";
  }
  host.textContent = "";
  var wrap = el("div", { class: "block-editor inline-editor trigger-settings-editor" });
  wrap.appendChild(el("p", { id: "trigger-validation", class: "validation" }));

  // Events are listed by what happens, in the groups the server names, with the YAML id kept small for reference.
  // M17g: one short line per event in a searchable list, folded behind the chosen events once there are some.
  var info = t.eventInfo || {};
  var contexts = t.eventContexts || {};
  var eventCaps = t.eventCapabilities || {};
  var eventSelect = el("div", { id: "trigger-events", class: "event-group event-list", role: "group", "aria-label": i18nT("ui.renderTriggerSettings.startsWhen") });
  var current = {};
  (t.events || []).forEach(function (event) { current[event] = true; });
  // Two levels: who raises the event (the proxy, VeloAuth, another login plugin ...), then what kind of moment it is.
  // Each source keeps its own events, so a plugin that adds a similar one later never gets mixed into another's list.
  var groupHosts = Object.create(null);
  var sourceHosts = Object.create(null);
  (t.options || []).forEach(function (opt) {
    var meta = info[opt] || {};
    var groupName = meta.group || i18nT("ui.trigger.events");
    var sourceName = meta.source || "";
    var groupKey = sourceName + "\u0000" + groupName;
    if (!sourceHosts[sourceName]) {
      sourceHosts[sourceName] = el("div", { class: "event-source" }, sourceName ? [el("h5", { class: "event-source-title", text: tx(sourceName) })] : []);
      eventSelect.appendChild(sourceHosts[sourceName]);
    }
    if (!groupHosts[groupKey]) {
      groupHosts[groupKey] = el("div", { class: "event-cards" });
      sourceHosts[sourceName].appendChild(el("div", { class: "event-family" }, [el("p", { class: "event-family-title", text: tx(groupName) }), groupHosts[groupKey]]));
    }
    // a restored tick is sent on, like a click: the chips follow it and the choice is saved
    var box = el("input", { type: "checkbox", value: opt, id: "trigger-event-" + opt, "data-recover-commit": "true" });
    box.checked = !!current[opt];
    box.defaultChecked = box.checked;
    var fullText = tx(meta.description || "");
    groupHosts[groupKey].appendChild(el("label", { class: "event-choice event-card event-row", for: "trigger-event-" + opt, title: [fullText, tx(meta.note || "")].filter(Boolean).join(" "), dataset: { event: opt, search: (tx(meta.label || opt) + " " + opt + " " + fullText).toLowerCase() } }, [
      box,
      el("span", { class: "event-card-icon", "aria-hidden": "true" }), el("span", { class: "event-card-text" }, [
        el("span", { class: "event-card-label" }, [el("strong", { text: tx(meta.label || opt) }), el("code", { class: "event-card-id", text: opt })]),
        meta.needsState ? el("span", { class: "badge integration-needs " + (meta.needsState === "failed" || meta.needsState === "incompatible" ? "err" : "warn"), text: integrationNeedsText(meta) }) : null,
        fullText ? el("span", { class: "event-card-desc" }, codeChips(firstSentence(fullText))) : null,
        wikiReferenceLink("trigger-events", opt)
      ])
    ]));
  });

  var whenSection = el("section", { class: "trigger-settings-group trigger-when" });
  whenSection.appendChild(el("h4", { text: i18nT("ui.renderTriggerSettings.startsWhen") }));

  // A: the chosen events as chips. A chip opens the list to swap that event, "Add event" opens it to add one; the
  // list floats under the chips, so nothing below moves. While nothing is chosen it sits open in the page instead.
  var openKey = "trigger-events-" + name;
  var pickerOpen = !(t.events || []).length || !!(state.openFolds && state.openFolds[openKey]);
  var pickerInline = !(t.events || []).length;
  var replaceTarget = state.eventReplace && state.eventReplace.name === name && current[state.eventReplace.event] ? state.eventReplace.event : null;
  // the chip drawn as being picked by the last renderChosen (a redraw of the page restores it without a turn)
  var chipPickingShown = pickerOpen ? replaceTarget : null;
  var showLocked = false;
  var chips = el("ul", { id: "trigger-event-chips", class: "event-chips", "aria-label": i18nT("ui.events.chosen") });
  var toggle = el("button", { type: "button", id: "trigger-events-toggle", class: "event-toggle", "aria-controls": "trigger-event-picker", "aria-haspopup": "true" });
  var pickerTitle = el("p", { id: "trigger-event-picker-title", class: "event-picker-title" });
  var pickerDone = el("button", { type: "button", id: "trigger-events-done", class: "event-picker-done", text: i18nT("ui.events.done") });
  // a filter, not data: it is never kept as unsaved text nor offered for recovery
  var search = el("input", { type: "search", id: "trigger-event-search", class: "event-search", maxlength: "40", autocomplete: "off", spellcheck: "false", "data-no-recovery": "true",
    placeholder: i18nT("ui.events.find"), "aria-label": i18nT("ui.events.find") });
  var noMatch = el("p", { class: "muted small hidden", id: "trigger-events-nomatch", text: i18nT("ui.events.noMatch") });
  // Events the choice locks are hidden behind one bar. It sits under the search, outside the scrolling list, with a
  // real button: as a small "Show" link after the note at the end of the list it was easy to miss.
  var hiddenNote = el("span", { id: "trigger-events-hidden", class: "event-locked-note" });
  var lockedLabel = el("span");
  var lockedChevron = el("span", { class: "event-show-locked-chevron", "aria-hidden": "true" });
  lockedChevron.appendChild(explorerActionIcon("chevron"));
  var lockedToggle = el("button", { type: "button", class: "event-show-locked", "aria-controls": "trigger-events" }, [lockedLabel, lockedChevron]);
  var lockedIcon = el("span", { class: "event-locked-icon", "aria-hidden": "true" });
  lockedIcon.appendChild(explorerActionIcon("lock"));
  var hiddenRow = el("div", { class: "event-hidden-row", role: "group", "aria-labelledby": "trigger-events-hidden" }, [lockedIcon, hiddenNote, lockedToggle]);
  var pickerScroll = el("div", { class: "event-picker-scroll" }, [eventSelect, noMatch]);
  var picker = el("div", { id: "trigger-event-picker", class: "event-picker" }, [el("div", { class: "event-picker-head" }, [pickerTitle, pickerDone]), search, hiddenRow, pickerScroll]);
  var anyNote = el("p", { id: "trigger-events-any", class: "muted small event-any-note" });
  var momentNote = el("p", { id: "trigger-events-moment", class: "validation warn event-moment-note", role: "note" });
  var valuesRow = el("p", { id: "trigger-event-values", class: "event-values small" });
  var chosenWrap = el("div", { class: "event-chosen" }, [el("div", { class: "event-chosen-row" }, [chips, toggle]), picker]);
  whenSection.appendChild(chosenWrap);
  whenSection.appendChild(anyNote);
  whenSection.appendChild(momentNote);
  whenSection.appendChild(valuesRow);
  wrap.appendChild(whenSection);

  var selectedSummary = el("p", { id: "trigger-selected-events", class: "muted small", "aria-live": "polite" });
  whenSection.appendChild(selectedSummary);

  // target: the chosen event the list is opened to swap; without one, ticking adds to the choice.
  function setPickerOpen(open, target) {
    var chosen = checkedEvents(eventSelect);
    pickerOpen = open;
    replaceTarget = open && target && chosen.indexOf(target) >= 0 ? target : null;
    if (!open || chosen.length) pickerInline = !chosen.length && open;
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds[openKey] = open && !pickerInline;
    state.eventReplace = replaceTarget ? { name: name, event: replaceTarget } : null;
    picker.classList.toggle("hidden", !open);
    picker.classList.toggle("event-picker-inline", pickerInline);
    picker.classList.toggle("event-picker-replace", !!replaceTarget);
    pickerDone.classList.toggle("hidden", pickerInline);
    pickerTitle.textContent = replaceTarget
      ? i18nT("ui.events.replaceTitle", { event: tx((info[replaceTarget] || {}).label || replaceTarget) })
      : i18nT(pickerInline ? "ui.events.chooseTitle" : "ui.events.addTitle");
    updateSelectedSummary();
  }
  function closePicker(focusEvent) {
    setPickerOpen(false);
    var back = focusEvent ? chips.querySelector('.event-chip[data-event="' + focusEvent + '"] .event-chip-pick') : null;
    (back || toggle).focus();
  }
  // opened by hand: bring the whole list into view (it may reach below the window) and start in the search box
  function openPicker(target) {
    setPickerOpen(true, target);
    if (picker.scrollIntoView) picker.scrollIntoView({ block: "nearest" });
    search.focus({ preventScroll: true });
  }
  toggle.addEventListener("click", function () {
    if (pickerOpen && !replaceTarget) { setPickerOpen(false); return; }
    openPicker(null);
  });
  pickerDone.addEventListener("click", function () { closePicker(replaceTarget); });
  pickerScroll.addEventListener("scroll", function () { state.eventPickerScroll = pickerScroll.scrollTop; });
  eventPickerDismiss = function (event) {
    if (!pickerOpen || pickerInline || !document.body.contains(picker)) return;
    if (event.type === "keydown") { event.preventDefault(); closePicker(replaceTarget); }
    else if (!chosenWrap.contains(event.target)) setPickerOpen(false);
  };
  lockedToggle.addEventListener("click", function () {
    showLocked = !showLocked;
    applyEventVisibility();
    // The rows appear in their own groups, maybe out of sight in the list: bring the first one into view.
    var first = showLocked ? eventSelect.querySelector(".event-row:not(.hidden) input:disabled") : null;
    var row = first ? first.closest(".event-row") : null;
    if (row && row.scrollIntoView) row.scrollIntoView({ block: "nearest", behavior: scrollBehavior() });
  });
  search.addEventListener("input", function () {
    // the filter text is never "unsaved": it is not a setting and must not raise the recovery offer
    search.defaultValue = search.value;
    applyEventVisibility();
  });
  search.addEventListener("keydown", function (event) { if (event.key === "Escape" && search.value) { search.value = ""; applyEventVisibility(); event.stopPropagation(); } });

  // B/C: the search filters rows; events the choice locks stay out of sight behind one note.
  function applyEventVisibility() {
    var query = String(search.value || "").trim().toLowerCase();
    var lockedCount = 0;
    var shown = 0;
    Array.prototype.forEach.call(eventSelect.querySelectorAll(".event-row"), function (row) {
      var box = row.querySelector("input");
      var locked = !!(box && box.disabled);
      if (locked) lockedCount++;
      var matches = !query || String(row.dataset.search || "").indexOf(query) >= 0;
      var visible = matches && (!locked || showLocked);
      row.classList.toggle("hidden", !visible);
      if (visible) shown++;
    });
    Array.prototype.forEach.call(eventSelect.querySelectorAll(".event-family"), function (family) {
      family.classList.toggle("hidden", !family.querySelector(".event-row:not(.hidden)"));
    });
    Array.prototype.forEach.call(eventSelect.querySelectorAll(".event-source"), function (source) {
      source.classList.toggle("hidden", !source.querySelector(".event-row:not(.hidden)"));
    });
    noMatch.classList.toggle("hidden", shown > 0 || !query);
    hiddenRow.classList.toggle("hidden", lockedCount === 0);
    var chosen = checkedEvents(eventSelect).map(function (event) { return tx((info[event] || {}).label || event); });
    hiddenNote.textContent = lockedCount ? i18nT("ui.events.lockedNote", { count: lockedCount, events: chosen.join(", ") }) : "";
    lockedLabel.textContent = showLocked ? i18nT("ui.events.hideLocked") : i18nT("ui.events.showLocked", { count: lockedCount });
    lockedToggle.setAttribute("aria-expanded", showLocked ? "true" : "false");
  }

  // A/E/H: the chips, the "any of these" note, the same-moment warning and the values the chosen events fill.
  function renderChosen(selected) {
    chips.textContent = "";
    chips.classList.toggle("event-chips-many", selected.length > 1);
    // The chips are drawn again on every change, so a chip that starts or stops being picked is drawn as it was and then
    // switched: its caret turns like the command type picker's, instead of appearing already turned.
    var picking = pickerOpen ? replaceTarget : null;
    var switched = [];
    selected.forEach(function (event) {
      var meta = info[event] || {};
      var remove = el("button", { type: "button", class: "event-chip-remove", text: "\u00d7",
        "aria-label": i18nT("ui.events.remove", { event: tx(meta.label || event) }), title: i18nT("ui.events.remove", { event: tx(meta.label || event) }) });
      remove.hidden = selected.length < 2;
      remove.addEventListener("click", function () {
        var box = document.getElementById("trigger-event-" + event);
        if (!box) return;
        box.checked = false;
        box.dispatchEvent(new Event("change", { bubbles: true }));
      });
      // the chip is the control: it opens the list to put another event in this one's place
      var pick = el("button", { type: "button", class: "event-chip-pick", "aria-haspopup": "true", "aria-controls": "trigger-event-picker",
        "aria-expanded": pickerOpen && replaceTarget === event ? "true" : "false", title: i18nT("ui.events.changeOne", { event: tx(meta.label || event) }) }, [
        el("span", { class: "event-card-icon", "aria-hidden": "true" }),
        el("strong", { text: tx(meta.label || event) }), el("code", { class: "event-card-id", text: event }),
        el("span", { class: "event-chip-caret", "aria-hidden": "true" })
      ]);
      pick.addEventListener("click", function () {
        if (pickerOpen && replaceTarget === event) { closePicker(event); return; }
        openPicker(event);
      });
      var wasPicking = chipPickingShown === event;
      var chipItem = el("li", { class: "event-chip" + (wasPicking ? " is-picking" : ""), dataset: { event: event } }, [
        pick, wikiReferenceLink("trigger-events", event), remove
      ]);
      chips.appendChild(chipItem);
      if (wasPicking !== (picking === event)) switched.push(chipItem);
    });
    chipPickingShown = picking;
    if (switched.length) {
      // drawn in the old state first (one style pass), then switched, so the transition runs
      if (chips.isConnected) void chips.offsetWidth;
      switched.forEach(function (chipItem) { chipItem.classList.toggle("is-picking"); });
    }
    if (!selected.length) chips.appendChild(el("li", { class: "event-chip-empty muted", text: i18nT("ui.events.none") }));

    anyNote.textContent = selected.length > 1 ? i18nT("ui.events.anyOf") : "";
    anyNote.classList.toggle("hidden", selected.length < 2);
    var sameMoment = selected.filter(function (event) { return Array.isArray(eventCaps[event]) && eventCaps[event].indexOf("shared_join_moment") >= 0; });
    momentNote.textContent = sameMoment.length > 1 ? i18nT("ui.events.sameMoment", { events: sameMoment.map(function (event) { return tx((info[event] || {}).label || event); }).join(" + ") }) : "";
    momentNote.classList.toggle("hidden", sameMoment.length < 2);

    var values = [];
    selected.forEach(function (event) {
      String((info[event] || {}).provides || "").split(",").forEach(function (value) {
        if (value && values.indexOf(value) < 0) values.push(value);
      });
    });
    valuesRow.textContent = "";
    valuesRow.classList.toggle("hidden", !values.length);
    if (values.length) {
      valuesRow.appendChild(el("span", { class: "muted", text: i18nT("ui.events.values") + " " }));
      values.forEach(function (value) {
        var token = "%" + value + "%";
        var copy = el("button", { type: "button", class: "event-value", title: i18nT("ui.events.copyValue", { value: token }), "aria-label": i18nT("ui.events.copyValue", { value: token }) }, [el("code", { text: token })]);
        copy.addEventListener("click", function () {
          if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(token).then(function () { toast(i18nT("ui.events.copied", { value: token }), "success"); }, function () {});
          }
        });
        valuesRow.appendChild(copy);
        valuesRow.appendChild(document.createTextNode(" "));
      });
    }
  }

  // Scope reads as a plain choice; the select stays the value the save sends.
  var scopeSelect = el("select", { id: "trigger-scope", class: "visually-hidden", tabindex: "-1", "aria-hidden": "true" });
  [["", i18nT("ui.trigger.scopeDefault")], ["player", "player"], ["proxy", i18nT("ui.trigger.scopeProxy")]].forEach(function (opt) {
    var option = el("option", { value: opt[0], text: opt[1] });
    if ((t.scope || "") === opt[0]) { option.selected = true; option.defaultSelected = true; }
    scopeSelect.appendChild(option);
  });
  var perPlayer = el("input", { type: "radio", name: "trigger-scope-choice", id: "trigger-scope-player", value: "player" });
  var wholeProxy = el("input", { type: "radio", name: "trigger-scope-choice", id: "trigger-scope-proxy", value: "proxy" });
  perPlayer.checked = scopeSelect.value !== "proxy";
  wholeProxy.checked = scopeSelect.value === "proxy";
  perPlayer.defaultChecked = perPlayer.checked;
  wholeProxy.defaultChecked = wholeProxy.checked;
  function pickScope(value) {
    // Keep an unset scope unset when "each player" (the default) is chosen again.
    scopeSelect.value = value === "proxy" ? "proxy" : ((t.scope || "") === "player" ? "player" : "");
    scopeSelect.dispatchEvent(new Event("change", { bubbles: true }));
  }
  perPlayer.addEventListener("change", function () { if (perPlayer.checked) pickScope("player"); });
  wholeProxy.addEventListener("change", function () { if (wholeProxy.checked) pickScope("proxy"); });
  var scopeLabel = el("p", { class: "event-family-title", text: i18nT("ui.renderTriggerSettings.runs") });
  var scopeControl = el("div", { class: "scope-choice", role: "radiogroup", "aria-label": i18nT("ui.renderTriggerSettings.runs") }, [
    el("label", { class: "event-choice", for: "trigger-scope-player" }, [perPlayer, el("span", { text: i18nT("ui.renderTriggerSettings.eachOnlinePlayer") })]),
    el("label", { class: "event-choice", for: "trigger-scope-proxy" }, [wholeProxy, el("span", { text: i18nT("ui.renderTriggerSettings.onceWholeProxy") })]),
    scopeSelect
  ]);
  whenSection.appendChild(scopeLabel);
  whenSection.appendChild(scopeControl);

  var proxyNote = el("p", { class: "muted small", text: i18nT("ui.renderTriggerSettings.runsOnceWholeProxy") });
  whenSection.appendChild(proxyNote);

  // A trigger that runs for the whole proxy listens to exactly one event, so other choices are locked while it is picked.
  function lockIncompatibleEvents(selected, context) {
    Array.prototype.forEach.call(eventSelect.querySelectorAll("input[type=checkbox]"), function (box) {
      var locked = !box.checked && selected.length > 0 && (context === "proxy" || contexts[box.value] === "proxy");
      box.disabled = locked;
      var card = box.closest ? box.closest(".event-card") : null;
      if (card) {
        card.classList.toggle("locked", locked);
        if (locked) card.title = i18nT("ui.renderTriggerSettings.triggerRunsOnceWhole");
      }
    });
  }

  var settingRows = Object.create(null);
  var settingGroups = [];
  var groupByName = Object.create(null);
  var fieldSpecs = Array.isArray(t.fieldSpecs) ? t.fieldSpecs : [];

  function ensureGroup(spec) {
    var title = String(spec.group || i18nT("ui.trigger.settings"));
    if (groupByName[title]) return groupByName[title];
    var section;
    var body;
    if (spec.advanced) {
      section = el("details", { class: "trigger-settings-group trigger-settings-advanced" });
      // Only this group's own settings: a cooldown belongs to the limits, not to "Only when".
      var configured = fieldSpecs.filter(function (candidate) {
        var value = triggerFieldValue(t, String(candidate.key));
        return candidate.advanced && candidate.group === spec.group && value !== undefined && value !== null;
      });
      // An optional group stays folded until it is needed; one that already holds a value opens by itself.
      var optional = !fieldSpecs.some(function (candidate) { return candidate.advanced && candidate.group === spec.group && candidate.required; });
      var summary = el("summary", {
        text: (optional ? i18nT("ui.common.optionalLabel", { label: tx(title) }) : tx(title)) + (configured.length
          ? " · " + configured.map(function (candidate) {
              return candidate.kind === "condition-tree"
                ? i18nT("ui.trigger.fieldSet", { label: tx(String(candidate.label || candidate.key)) })
                : tx(String(candidate.label || candidate.key)) + ": " + triggerConfiguredValue(triggerFieldValue(t, String(candidate.key)));
            }).join(" · ")
          : "")
      });
      var foldId = "trigger-group-" + name + "-" + title;
      section.open = state.openFolds && foldId in state.openFolds ? !!state.openFolds[foldId] : configured.length > 0;
      section.addEventListener("toggle", function () {
        state.openFolds = state.openFolds || Object.create(null);
        state.openFolds[foldId] = section.open;
      });
      section.appendChild(summary);
      body = el("div", { class: "trigger-settings-advanced-body" });
      section.appendChild(body);
    } else {
      section = el("section", { class: "trigger-settings-group" });
      section.appendChild(el("h4", { text: tx(title) }));
      if (spec.groupHelp) section.querySelector("h4").title = tx(String(spec.groupHelp));
      body = section;
    }
    section.setAttribute("data-flow-group", title);
    var group = { section: section, body: body, fields: [] };
    groupByName[title] = group;
    settingGroups.push(group);
    // Settings that only exist for the chosen event sit right under the event picker.
    (spec.placement === "event" ? whenSection : wrap).appendChild(section);
    return group;
  }

  fieldSpecs.forEach(function (spec) {
    if (!spec || !spec.key) return;
    var field = createTriggerFieldEditor(t, name, spec);
    if (!field) return;
    var key = String(spec.key);
    if (spec.placement === "after-actions" && afterHost) {
      // Shown under the action lists: it describes what follows them, not a condition for running.
      if (!afterHost.firstChild) {
        afterHost.appendChild(el("h4", { text: (spec.group ? tx(spec.group) : i18nT("ui.renderTriggerSettings.afterActions")), title: tx(String(spec.groupHelp || "")) }));
      }
      settingRows[key] = { row: field, spec: spec };
      afterHost.appendChild(field);
      return;
    }
    var group = ensureGroup(spec);
    settingRows[key] = { row: field, spec: spec };
    group.fields.push(key);
    group.body.appendChild(field);
  });

  function updateSelectedSummary() {
    var selectedEvents = checkedEvents(eventSelect);
    selectedSummary.textContent = (selectedEvents.length ? "" : i18nT("ui.renderTriggerSettings.pickAtLeastOne"));
    var context = triggerExecutionContext(selectedEvents, scopeSelect.value, t.eventContexts || {});
    // while an event is being swapped it no longer counts: whatever could take its place can be picked
    var kept = replaceTarget ? selectedEvents.filter(function (event) { return event !== replaceTarget; }) : selectedEvents;
    lockIncompatibleEvents(kept, replaceTarget ? triggerExecutionContext(kept, scopeSelect.value, t.eventContexts || {}) : context);
    renderChosen(selectedEvents);
    applyEventVisibility();
    toggle.textContent = selectedEvents.length ? i18nT("ui.events.add") : i18nT("ui.events.choose");
    toggle.setAttribute("aria-expanded", pickerOpen && !replaceTarget ? "true" : "false");
    toggle.classList.toggle("hidden", pickerInline);
    scopeLabel.classList.toggle("hidden", !triggerRuleApplies(t.scopeWhen, selectedEvents, context, t.eventCapabilities || {}));
    scopeControl.classList.toggle("hidden", !triggerRuleApplies(t.scopeWhen, selectedEvents, context, t.eventCapabilities || {}));
    proxyNote.classList.toggle("hidden", context !== "proxy");

    Object.keys(settingRows).forEach(function (key) {
      var entry = settingRows[key];
      var visible = triggerRuleApplies(entry.spec.when, selectedEvents, context, t.eventCapabilities || {});
      entry.row.classList.toggle("hidden", !visible);
    });
    if (afterHost) afterHost.classList.toggle("hidden", !Object.keys(settingRows).some(function (key) {
      return afterHost.contains(settingRows[key].row) && !settingRows[key].row.classList.contains("hidden");
    }));
    settingGroups.forEach(function (group) {
      var hasVisibleField = group.fields.some(function (key) {
        return settingRows[key] && !settingRows[key].row.classList.contains("hidden");
      });
      group.section.classList.toggle("hidden", !hasVisibleField);
      // M17g: with several events, settings that only one of them reads say so, so From/To of a server switch is not
      // taken to filter a join as well.
      var readers = [];
      group.fields.forEach(function (key) {
        var entry = settingRows[key];
        if (!entry || entry.row.classList.contains("hidden") || !entry.spec.when) return;
        selectedEvents.forEach(function (event) {
          if (readers.indexOf(event) < 0 && triggerRuleApplies(entry.spec.when, [event], context, t.eventCapabilities || {})) readers.push(event);
        });
      });
      var partial = selectedEvents.length > 1 && readers.length > 0 && readers.length < selectedEvents.length;
      if (!group.scopeNote) {
        group.scopeNote = el("p", { class: "event-scope-note small", role: "note" });
        // under the group's heading (a plain group) or at the top of a folded group's body
        var heading = group.body === group.section ? group.section.querySelector("h4") : null;
        group.body.insertBefore(group.scopeNote, heading ? heading.nextSibling : group.body.firstChild);
      }
      group.scopeNote.classList.toggle("hidden", !partial);
      group.section.classList.toggle("event-scoped", partial);
      group.scopeNote.textContent = partial ? i18nT("ui.events.onlyFor", {
        events: readers.map(function (event) { return tx((info[event] || {}).label || event); }).join(", "),
        others: selectedEvents.filter(function (event) { return readers.indexOf(event) < 0; }).map(function (event) { return tx((info[event] || {}).label || event); }).join(", ")
      }) : "";
    });
  }

  eventSelect.addEventListener("change", function (change) {
    var box = change.target;
    if (box && box.type === "checkbox" && pickerOpen && (replaceTarget || pickerInline)) {
      // one pick and the list closes: the first event of a trigger, or the one that takes a chip's place
      var swapped = replaceTarget;
      if (swapped && box.checked && box.value !== swapped) {
        var old = document.getElementById("trigger-event-" + swapped);
        if (old) old.checked = false;
      } else if (swapped) box.checked = true; // an event that is already chosen stays chosen
      if (box.checked) {
        clearValidationForInput(eventSelect);
        closePicker(box.value);
        return;
      }
    }
    clearValidationForInput(eventSelect);
    updateSelectedSummary();
  });
  scopeSelect.addEventListener("change", function () {
    clearValidationForInput(scopeSelect);
    updateSelectedSummary();
  });
  setPickerOpen(pickerOpen, replaceTarget);

  // Events and scope save as soon as they change; a short pause lets several boxes be ticked before the page redraws.
  function saveSettingsSoon() {
    deferDraftWrite("trigger-settings", function () { submitTriggerSettings(name, eventSelect, scopeSelect, true); }, 500);
  }
  eventSelect.addEventListener("change", saveSettingsSoon);
  scopeSelect.addEventListener("change", saveSettingsSoon);
  host.appendChild(wrap);
  if (pickerOpen && !pickerInline && state.eventPickerScroll) pickerScroll.scrollTop = state.eventPickerScroll;
  var restoredCount = restoreUnsavedInputs(host, carried);
  if (afterHost) restoredCount += restoreUnsavedInputs(afterHost, carried);
  reportRestoredInputs(restoredCount);
  consumeCarriedInputs("trigger-settings");
  consumeCarriedInputs("trigger-after");
}

/** M17g: the first sentence of a description (the rest is in the row's tooltip and the Wiki). */
function firstSentence(text) {
  var value = String(text || "");
  var match = /^(.+?[.!?])(\s|$)/.exec(value);
  return match ? match[1] : value;
}

/** M17g: text with %placeholders% and 'yaml: keys' shown as code, never as markup. */
function codeChips(text) {
  var parts = [];
  var pattern = /(%[A-Za-z0-9_:.-]+%|'[^']{1,40}')/g;
  var last = 0;
  var value = String(text || "");
  var match;
  while ((match = pattern.exec(value))) {
    if (match.index > last) parts.push(document.createTextNode(value.slice(last, match.index)));
    var token = match[0].charAt(0) === "'" ? match[0].slice(1, -1) : match[0];
    parts.push(el("code", { class: "inline-code", text: token }));
    last = match.index + match[0].length;
  }
  if (last < value.length) parts.push(document.createTextNode(value.slice(last)));
  return parts;
}

function checkedEvents(group) {
  return Array.prototype.map.call(group.querySelectorAll("input[type=checkbox]:checked"), function (box) { return box.value; });
}

function submitTriggerSettings(name, eventSelect, scopeSelect, quiet) {
  var events = checkedEvents(eventSelect);
  var err = document.getElementById("trigger-validation");
  if (!events.length) {
    clearToasts("validation");
    clearValidationMarks({ area: "Trigger settings" });
    var eventsTarget = document.getElementById("trigger-events");
    markValidationTarget(eventsTarget, "ERROR");
    toast(t("ui.submitTriggerSettings.triggerSettingsEventsSelect", { name: name }), "error", function () {
      focusValidationTarget(eventsTarget, { area: "Trigger settings" });
    }, "validation", eventsTarget ? eventsTarget.id : null);
    if (err) { err.textContent = ""; err.className = "validation"; }
    return;
  }

  api("/api/triggers/" + encodeURIComponent(name) + "/trigger", {
    method: "POST", body: { op: "settings", events: events, scope: scopeSelect ? scopeSelect.value : "" }
  }).then(function (resp) {
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    var validationHost = document.getElementById("trigger-validation");
    if (validationHost) { validationHost.textContent = ""; validationHost.className = "validation"; }
    showValidationToasts(resp.validation, { definition: name, area: "Trigger settings" });
    if (!quiet && resp.validation && resp.validation.ok && !(resp.validation.warnings > 0)) {
      toast(t("ui.submitTriggerSettings.triggerSettingsSavedDraft", { name: name }), "success");
    }
    renderDraftPanel();
    hideReview();
    // Scope changes alter the action vocabulary, so reload the complete selected detail from the authoritative draft.
    if (state.selected === name) refreshDetail();
  }).catch(function (error) {
    formError(error, { definition: name, area: "Trigger settings", targetId: "trigger-events" });
    if (err) { err.textContent = ""; err.className = "validation"; }
  });
}
