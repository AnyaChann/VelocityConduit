"use strict";

// Previews: action timelines and cards, the dependency tree and Minecraft text rendering.

// The preview of an editable list reads as what the player gets, step by step: chat lines, titles, sounds and waits are
// drawn the way they appear (supported formats only, approximately); a command or a trigger is only described, never run.
// "Rendered / Raw" switches every text between the drawn form and the exact configured text.
function actionPreviewFromList(alist) {
  var items = ((alist && alist.items) || []).map(function (item, i) {
    return {
      index: typeof item.index === "number" ? item.index : i,
      type: item.type || "delay",
      effect: item.effect || "other",
      // The preview classification comes from the action type's registered preview; without it the row is only described.
      result: item.result || "NOT_SIMULATED",
      previewMode: item.previewMode || "raw",
      fields: item.fields || {},
      textFormats: item.textFormats || {}
    };
  });
  var wrap = el("div", { class: "preview-sim" + (state.previewRaw ? " show-raw" : "") });
  wrap.appendChild(el("h3", { text: t("ui.actionPreviewFromList.previewDraft") }));
  if (!items.length) {
    wrap.appendChild(el("p", { class: "muted", text: t("ui.actionPreviewFromList.noActionsPreview") }));
    return wrap;
  }

  var described = items.filter(function (item) { return item.result !== "STATIC"; }).length;
  var anyRendered = items.some(function (item) { return item.previewMode === "rendered" && item.result === "STATIC"; });
  var summary = described
    ? tn("ui.preview.described", described)
    : t("ui.preview.approximate");
  var bar = el("div", { class: "preview-sim-bar" }, [el("span", { class: "preview-sim-summary muted", text: summary })]);
  if (anyRendered) {
    var group = el("div", { class: "preview-sim-toggle", role: "group", "aria-label": t("ui.actionPreviewFromList.textDisplay") });
    [[t("ui.preview.rendered"), false], [t("ui.preview.raw"), true]].forEach(function (option) {
      var button = el("button", {
        type: "button", class: "link", text: option[0],
        "aria-pressed": String(!!state.previewRaw === option[1])
      });
      button.addEventListener("click", function () {
        state.previewRaw = option[1];
        wrap.classList.toggle("show-raw", option[1]);
        Array.prototype.forEach.call(group.querySelectorAll("button"), function (other) {
          other.setAttribute("aria-pressed", String(other === button));
        });
      });
      group.appendChild(button);
    });
    bar.appendChild(group);
  }
  wrap.appendChild(bar);

  function text(value, rendered) {
    var both = el("span", { class: "sim-text" });
    if (rendered) {
      both.appendChild(el("span", { class: "sim-rendered" }, [renderMinecraftText(value)]));
      both.appendChild(el("span", { class: "sim-raw mono", text: value }));
    } else {
      both.appendChild(el("span", { class: "mono", text: value }));
    }
    return both;
  }

  var steps = el("ol", { class: "preview-sim-steps" });
  items.forEach(function (item) {
    var effect = item.effect;
    var fields = item.fields;
    var isStatic = item.result === "STATIC";
    var rendered = isStatic && item.previewMode === "rendered";
    var step = el("li", { class: "sim-step sim-fx-" + cls(effect) + (isStatic ? "" : " sim-described") });
    step.appendChild(stepBadge(item.index + 1, { "aria-hidden": "true" }));
    var content = el("div", { class: "sim-body" });

    if (!isStatic) {
      content.appendChild(el("span", { class: "sim-note", text: notSimulatedText({ effect: effect, fields: fields }) }));
    } else if (effect === "delay") {
      content.appendChild(el("span", { class: "sim-note", text: t("ui.actionPreviewFromList.wait", { delay: (fields.delay || "?") }) }));
    } else if (effect === "sound") {
      content.appendChild(el("span", { class: "sim-note" }, [
        "♪ ", el("span", { class: "mono", text: fields.sound || "?" }),
        el("span", { class: "muted", text: (fields.volume ? "  " + t("ui.preview.volume", { value: fields.volume }) : "") + (fields.pitch ? "  " + t("ui.preview.pitch", { value: fields.pitch }) : "") })
      ]));
    } else if (effect === "title") {
      var title = el("div", { class: "sim-title" });
      title.appendChild(text(fields.title || t("ui.preview.noTitle"), rendered));
      if (fields.subtitle) title.appendChild(el("div", { class: "sim-subtitle" }, [text(fields.subtitle, rendered)]));
      content.appendChild(title);
    } else {
      content.appendChild(el("div", { class: "sim-chat" }, [text(fields.message || t("ui.preview.noText"), rendered)]));
    }

    // The type is named only when the picture does not already say it (a broadcast looks like any chat line).
    var tags = item.type !== effect ? [item.type] : [];
    var formats = item.textFormats;
    var mixed = null;
    Object.keys(formats).forEach(function (key) {
      var info = formats[key] || {};
      var format = typeof info === "string" ? info : info.format;
      if (!format) return;
      if (format === "MIXED") mixed = diagText(info.text, info.message) || t("ui.preview.mixed");
      else if (isStatic && rendered && tags.indexOf(String(format).toLowerCase()) < 0) tags.push(String(format).toLowerCase());
    });
    if (tags.length || mixed) {
      var meta = el("span", { class: "sim-meta muted" }, [tags.join(" · ")]);
      if (mixed) meta.appendChild(el("span", { class: "badge warn", title: mixed, text: t("ui.actionPreviewFromList.mixedFormats") }));
      content.appendChild(meta);
    }
    step.appendChild(content);
    steps.appendChild(step);
  });
  wrap.appendChild(steps);
  return wrap;
}

function actionTimeline(actions) {
  var wrap = el("div", { class: "timeline" });
  wrap.appendChild(el("h3", { text: t("ui.actionTimeline.actions", { actionsCount: actions.length }) }));
  (Array.isArray(actions) ? actions : []).forEach(function (action, i) {
    wrap.appendChild(actionCard(action || {}, i));
  });
  return wrap;
}

function actionCard(action, pos) {
  var card = el("div", { class: "card effect-" + cls(action.effect || "other") });
  var head = el("div", { class: "card-head" }, [
    stepBadge((typeof action.index === "number" ? action.index : pos) + 1, {}),
    el("span", { class: "badge", text: action.type || "delay" }),
    el("span", { class: "badge " + (action.result === "STATIC" ? "ok" : "warn"), text: str(action.result, "UNKNOWN") })
  ]);
  (function () {
    var formats = action.textFormats || {};
    Object.keys(formats).forEach(function (key) {
      var info = formats[key] || {};
      var format = typeof info === "string" ? info : info.format;
      if (!format) return;
      var label = key + ": " + String(format).toLowerCase();
      var badgeClass = format === "MIXED" ? "badge warn" : (format === "MINIMESSAGE" || format === "LEGACY" ? "badge ok" : "badge muted");
      head.appendChild(el("span", { class: badgeClass, title: diagText(info.text, info.message) || "", text: label }));
    });
  })();
  card.appendChild(head);

  // M10 fix B / CTE-59: build the raw-vs-rendered badge from previewMode before the NOT_SIMULATED early return, so a
  // non-simulated (raw) card still gets its raw label instead of that branch being unreachable. Supported text effects
  // get an approximate client-side render (MiniMessage basic tags / legacy '&'/'§' codes); the exact raw text stays
  // available, and anything unsupported is shown raw.
  var rendered = action.previewMode === "rendered";
  var previewBadge = el("span", { class: "badge " + (rendered ? "ok" : "muted"), text: (rendered ? t("ui.actionCard.rendered") : t("ui.actionCard.raw")) });

  if (action.result === "NOT_SIMULATED") {
    card.appendChild(el("p", { class: "muted" }, [previewBadge, " " + notSimulatedText(action)]));
    return card;
  }

  var value = previewValue(action);
  if (value !== null) {
    var preview = el("p", { class: "preview" }, [previewBadge]);
    if (rendered) preview.appendChild(renderMinecraftText(value));
    else preview.appendChild(el("span", { class: "mono", text: value }));
    card.appendChild(preview);
    if (rendered) card.appendChild(el("p", { class: "muted small mono", text: t("ui.actionCard.raw2", { value: value }) }));
  }
  var extra = action.fields || {};
  Object.keys(extra).forEach(function (key) {
    if (key === previewKey(action)) return;
    card.appendChild(el("p", { class: "muted small", text: key + ": " + extra[key] }));
  });
  return card;
}

function previewKey(action) {
  if (action.effect === "sound") return "sound";
  if (action.effect === "title") return "title";
  if (action.effect === "delay") return "delay";
  return "message";
}

function previewValue(action) {
  var fields = action.fields || {};
  if (action.effect === "delay") return t("ui.previewValue.wait", { delay: (fields.delay || "?") });
  if (action.effect === "title") return (fields.title || t("ui.preview.noTitle")) + (fields.subtitle ? "  [" + fields.subtitle + "]" : "");
  if (action.effect === "sound") return "sound " + (fields.sound || "?") + (fields.volume ? " vol " + fields.volume : "") + (fields.pitch ? " pitch " + fields.pitch : "");
  if (fields.message) return fields.message;
  return t("ui.previewValue.noText");
}

function notSimulatedText(action) {
  var fields = action.fields || {};
  if (action.effect === "command") return t("ui.notSimulatedText.runsCommand", { command: (fields.command || "?") });
  if (action.effect === "trigger") return t("ui.notSimulatedText.startsTrigger", { trigger: (fields.trigger || "?") });
  return t("ui.notSimulatedText.notSimulated");
}

function referenceNameList(value) {
  if (Array.isArray(value)) {
    return value.reduce(function (all, entry) { return all.concat(referenceNameList(entry)); }, []);
  }
  if (value === null || value === undefined || typeof value === "object") return [];
  var text = String(value).trim();
  if (!text) return [];
  if (text.charAt(0) === "[" && text.charAt(text.length - 1) === "]") text = text.slice(1, -1);
  return text.split(",").map(function (part) {
    return part.trim().replace(/^["']|["']$/g, "");
  }).filter(function (part) { return !!part; });
}

// Resolve only explicit, schema-backed links. This does not parse arbitrary command text or execute anything.
function dependencyNodeKey(kind, name) {
  return String(kind || "") + ":" + String(name || "").toLowerCase();
}

// Resolve only explicit, schema-backed links. This does not parse arbitrary command text or execute anything.
// run_trigger edges are kept in action order; then edges follow them because then runs after the caller's actions.
function linkedDefinitionRefs(definition, kind) {
  var refs = [];
  var seen = Object.create(null);
  function add(targetKind, relation, value, actionIndex) {
    referenceNameList(value).forEach(function (name, index) {
      var key = dependencyNodeKey(targetKind, name) + ":" + relation + ":" + (actionIndex === null ? "then" : actionIndex) + ":" + index;
      if (!seen[key] && name) {
        seen[key] = true;
        refs.push({
          kind: targetKind,
          name: name,
          relation: relation,
          actionIndex: actionIndex,
          targetIndex: index + 1
        });
      }
    });
  }

  (Array.isArray(definition && definition.actions) ? definition.actions : []).forEach(function (action, index) {
    if (!action) return;
    var type = String(action.type || "").toLowerCase();
    var fields = action.fields || {};
    if (type === "run_trigger" || type === "trigger" || action.effect === "trigger") {
      add("triggers", "run_trigger", fields.trigger || fields.name || fields.target, index + 1);
    }
  });

  if (kind === "triggers") {
    var triggerDetails = definition && definition.trigger || {};
    var values = triggerDetails.values || {};
    var hasStructuredTargets = Array.isArray(triggerDetails.thenTargets);
    var thenValue = hasStructuredTargets ? triggerDetails.thenTargets : values.then;
    function isListCountSummary(value) {
      return typeof value === "string" && /^\d+\s+items?\(\)$/i.test(value.trim());
    }
    if (!hasStructuredTargets && (thenValue === undefined || thenValue === null || isListCountSummary(thenValue))) {
      thenValue = null;
      (Array.isArray(definition && definition.fields) ? definition.fields : []).some(function (field) {
        if (field && String(field.key).toLowerCase() === "then" && !isListCountSummary(field.value)) {
          thenValue = field.value;
          return true;
        }
        return false;
      });
    }
    add("triggers", "then", thenValue, null);
  }
  return refs;
}

function triggerEventInfo(definition) {
  var triggerDetails = definition && definition.trigger || {};
  var values = triggerDetails.values || {};
  var onValue = Array.isArray(triggerDetails.events) ? triggerDetails.events : values.on;
  if (onValue === undefined || onValue === null) {
    (Array.isArray(definition && definition.fields) ? definition.fields : []).some(function (field) {
      if (field && String(field.key).toLowerCase() === "on") {
        onValue = field.value;
        return true;
      }
      return false;
    });
  }
  return { known: onValue !== undefined && onValue !== null, values: referenceNameList(onValue) };
}

function dependencyRelationLabel(ref) {
  if (ref.relation === "run_trigger") return t("ui.dependencyRelationLabel.runTriggerAction", { actionIndex: ref.actionIndex });
  return t("ui.dependencyRelationLabel.thenAfterActionsTarget", { targetIndex: ref.targetIndex });
}

function navigateToDefinition(kind, name) {
  if (kind !== "commands" && kind !== "triggers") return;
  guardUnsaved(function () {
    if (state.helpOpen) hideHelp();
    hideReview();
    if (state.kind !== kind) state.items = [];
    state.kind = kind;
    state.query = "";
    state.selected = name;
    state.restoreSelection = null;
    state.revealSelection = true;
    var query = document.getElementById("query");
    if (query) query.value = "";
    syncWorkspaceTabs();
    updateAddButton();
    saveWorkspace();
    loadList();
    loadDetail({ name: name });
    scrollDetailIntoView(true);
  });
}

function renderDependencyTree(definition, kind, host) {
  if (!host) return;
  host.textContent = "";
  var refs = linkedDefinitionRefs(definition, kind);
  if (!refs.length && kind !== "triggers") {
    // M36: the Links tab is always there, so a command that starts nothing says so instead of showing an empty tab.
    var empty = emptyBox(t("ui.renderDependencyTree.noLinksTitle"), t("ui.renderDependencyTree.noLinksHint"),
      function () { showDetailTab("does", true); var tab = document.getElementById("detail-tab-does"); if (tab) tab.focus(); }, t("ui.renderDependencyTree.noLinksAction"));
    empty.classList.add("dependency-empty");
    host.appendChild(empty);
    return;
  }

  var sequence = state.detailSeq;
  var section = el("section", { class: "dependency-tree" }, [
    el("h3", { text: (kind === "triggers" ? t("ui.renderDependencyTree.triggerChain") : t("ui.renderDependencyTree.linkedDefinitions")) }),
    el("p", {
      class: "muted small dependency-summary-text",
      text: t("ui.renderDependencyTree.whatOneStartsListed")
    }),
    el("div", { class: "dependency-root" }, [
      el("span", { class: "dependency-icon dependency-root-icon", text: kind === "triggers" ? "T" : "C", "aria-hidden": "true" }),
      el("div", { class: "dependency-root-content" }, [
        el("strong", { class: "dependency-root-name", text: str(definition.name, t("ui.deps.currentDefinition")) }),
        el("span", { class: "dependency-file mono small", text: str(definition.file, t("ui.deps.fileUnknown")) })
      ]),
      el("span", { class: "dependency-root-kind", text: (kind === "triggers" ? t("ui.drawChainMap.trigger") : t("ui.renderDependencyTree.command")) })
    ])
  ]);

  if (kind === "triggers") {
    section.appendChild(el("details", { class: "dependency-help" }, [
      el("summary", { text: t("ui.renderDependencyTree.howTriggerChainsWork") }),
      el("div", { class: "dependency-help-body" }, [
        el("p", { text: t("ui.renderDependencyTree.runTriggerInvokesTarget") }),
        el("p", { text: t("ui.renderDependencyTree.thenInvokesTargetAfter") }),
        el("p", { text: t("ui.renderDependencyTree.cyclesAllowedButRuntime") }),
        el("p", { text: t("ui.renderDependencyTree.disabledNonChainTargets") })
      ])
    ]));
    var eventInfo = triggerEventInfo(definition);
    var rootEvents = eventInfo.known ? eventInfo.values : [];
    var rootStatusText = eventInfo.known
      ? "on: " + (rootEvents.length ? rootEvents.join(", ") : "(empty)")
      : t("ui.deps.eventsUnavailable");
    if (rootEvents.length === 1 && rootEvents[0].toLowerCase() === "chain") {
      rootStatusText = t("ui.deps.chainRoot");
    }
    section.querySelector(".dependency-root").appendChild(el("span", {
      class: "dependency-root-status",
      text: rootStatusText
    }));
  }

  if (!refs.length) {
    section.appendChild(el("p", {
      class: "dependency-empty muted small",
      text: t("ui.renderDependencyTree.noOutgoingLinksTrigger")
    }));
    host.appendChild(section);
    return;
  }

  var list = el("ul", { class: "dependency-list", "aria-label": t("ui.renderDependencyTree.triggerChainLinks") });
  section.appendChild(list);
  host.appendChild(section);
  var budget = { count: 0 };
  var rootKey = dependencyNodeKey(kind, definition.name);
  refs.forEach(function (ref) {
    renderDependencyNode(ref, list, 1, [rootKey], budget, sequence, host);
  });
}

function renderDependencyNode(ref, parent, depth, ancestry, budget, sequence, treeHost) {
  var li = el("li", { class: "dependency-node" });
  var row = el("div", { class: "dependency-row" });
  var children = el("ul", { class: "dependency-children", hidden: true });
  // Until the target has loaded and has children this is only a placeholder; it must not claim to be an expanded control.
  var toggle = el("button", {
    type: "button",
    class: "dependency-toggle",
    text: "·",
    disabled: true,
    "aria-hidden": "true",
    "aria-label": t("ui.renderDependencyNode.expand", { name: ref.name }),
    onclick: function () {
      var expanded = toggle.getAttribute("aria-expanded") !== "true";
      toggle.setAttribute("aria-expanded", expanded ? "true" : "false");
      toggle.textContent = expanded ? "⌄" : "›";
      toggle.setAttribute("aria-label", t(expanded ? "ui.deps.collapse" : "ui.deps.expand", { name: ref.name }));
      children.hidden = !expanded;
    }
  });
  row.appendChild(toggle);
  row.appendChild(el("span", {
    class: "dependency-icon",
    text: ref.kind === "triggers" ? "T" : "C",
    "aria-hidden": "true"
  }));
  row.appendChild(el("button", {
    type: "button",
    class: "dependency-target",
    text: ref.name,
    onclick: function () { navigateToDefinition(ref.kind, ref.name); }
  }));
  row.appendChild(el("span", { class: "dependency-relation", text: dependencyRelationLabel(ref) }));
  var fileLabel = el("span", { class: "dependency-file mono small", text: t("ui.renderDependencyNode.loadingDefinition") });
  var status = el("span", { class: "dependency-status muted small", text: t("ui.renderDependencyNode.loading") });
  row.appendChild(fileLabel);
  row.appendChild(status);
  li.appendChild(row);
  parent.appendChild(li);

  function makeLeaf(message, className) {
    status.className = "dependency-status muted small" + (className ? " " + className : "");
    status.textContent = message;
    toggle.hidden = true;
    toggle.disabled = true;
    if (children.parentNode) children.parentNode.removeChild(children);
  }

  var key = dependencyNodeKey(ref.kind, ref.name);
  if (ancestry.indexOf(key) >= 0) {
    fileLabel.textContent = "";
    makeLeaf("cycle detected", "dependency-warning");
    return;
  }
  if (depth >= 8) {
    fileLabel.textContent = "";
    makeLeaf(t("ui.deps.depthLimit"), "dependency-warning");
    return;
  }
  if (budget.count >= 24) {
    fileLabel.textContent = "";
    makeLeaf(t("ui.deps.nodeLimit"), "dependency-warning");
    return;
  }
  budget.count++;

  api("/api/" + ref.kind + "/" + encodeURIComponent(ref.name)).then(function (definition) {
    if (sequence !== state.detailSeq || !treeHost.isConnected) return;
    fileLabel.textContent = str(definition.file, t("ui.deps.fileUnknown"));

    var runtimeStopReason = null;
    var eventInfo = null;
    if (ref.kind === "triggers") {
      eventInfo = triggerEventInfo(definition);
      if (definition.enabled === false) {
        runtimeStopReason = t("ui.deps.stopsDisabled");
      } else if (eventInfo.known && !eventInfo.values.some(function (value) { return value.toLowerCase() === "chain"; })) {
        runtimeStopReason = t("ui.deps.stopsNoChain");
      } else {
        status.className = "dependency-status small dependency-valid";
        status.textContent = (eventInfo.known ? t("ui.renderDependencyNode.chain") : t("ui.renderDependencyNode.chainStatusUnknown"));
      }
    }

    // This is a configuration tree, not a prediction of the execution path. Keep showing known descendants even
    // below disabled/non-chain targets, while explicitly marking that runtime execution would stop at this node.
    var nestedRefs = linkedDefinitionRefs(definition, ref.kind);
    if (!nestedRefs.length) {
      if (runtimeStopReason) {
        makeLeaf(runtimeStopReason, "dependency-warning");
      } else {
        toggle.hidden = true;
        toggle.disabled = true;
        status.className += " dependency-leaf-status";
        if (status.textContent === "loading") status.textContent = t("ui.renderDependencyNode.leaf");
      }
      return;
    }

    toggle.disabled = false;
    toggle.removeAttribute("aria-hidden");
    toggle.textContent = "⌄";
    toggle.setAttribute("aria-expanded", "true");
    toggle.setAttribute("aria-label", t("ui.renderDependencyNode.collapse", { name: ref.name }));
    if (runtimeStopReason) {
      status.className = "dependency-status small dependency-warning";
      status.textContent = t("ui.renderDependencyNode.descendantsConfigurationOnly", { runtimeStopReason: runtimeStopReason });
    }
    children.hidden = false;
    li.appendChild(children);
    var nextAncestry = ancestry.concat([key]);
    nestedRefs.forEach(function (child) {
      renderDependencyNode(child, children, depth + 1, nextAncestry, budget, sequence, treeHost);
    });
  }).catch(function (error) {
    if (sequence !== state.detailSeq || !treeHost.isConnected) return;
    fileLabel.textContent = "";
    makeLeaf(error && error.status === 404 ? t("ui.deps.notFound") : t("ui.deps.unavailable"), "dependency-warning");
  });
}

// M10 fix B: a small, approximate renderer for the text formats the plugin supports, so a preview is labelled honestly
// as rendered or raw. It is presentation only: it never runs an action. MiniMessage basic colour/tag names and legacy
// '&'/'§' codes are mapped; anything it does not understand is left as plain text (the raw string stays available).
var MC_COLOURS = {
  black: "#000000", dark_blue: "#0000AA", dark_green: "#00AA00", dark_aqua: "#00AAAA",
  dark_red: "#AA0000", dark_purple: "#AA00AA", gold: "#FFAA00", gray: "#AAAAAA",
  dark_gray: "#555555", blue: "#5555FF", green: "#55FF55", aqua: "#55FFFF",
  red: "#FF5555", light_purple: "#FF55FF", yellow: "#FFFF55", white: "#FFFFFF"
};
var MC_LEGACY = {
  "0": "#000000", "1": "#0000AA", "2": "#00AA00", "3": "#00AAAA", "4": "#AA0000", "5": "#AA00AA",
  "6": "#FFAA00", "7": "#AAAAAA", "8": "#555555", "9": "#5555FF", "a": "#55FF55", "b": "#55FFFF",
  "c": "#FF5555", "d": "#FF55FF", "e": "#FFFF55", "f": "#FFFFFF"
};

var MC_NAME_ALIAS = { dark_grey: "dark_gray", grey: "gray" };
var MC_DECORATIONS = {
  bold: "bold", b: "bold", italic: "italic", i: "italic", em: "italic",
  underlined: "underline", u: "underline", strikethrough: "strike", st: "strike"
};

function mcColourOf(name) {
  name = String(name || "").trim().toLowerCase();
  if (MC_NAME_ALIAS[name]) name = MC_NAME_ALIAS[name];
  if (MC_COLOURS[name]) return MC_COLOURS[name];
  return /^#[0-9a-f]{6}$/.test(name) ? name : null;
}
function mcRgbToHex(rgb) {
  return "#" + rgb.map(function (v) {
    v = Math.max(0, Math.min(255, Math.round(v)));
    return (v < 16 ? "0" : "") + v.toString(16);
  }).join("");
}
function mcHexToRgb(hex) {
  return [parseInt(hex.substr(1, 2), 16), parseInt(hex.substr(3, 2), 16), parseInt(hex.substr(5, 2), 16)];
}
function mcGradientAt(stops, t) {
  if (stops.length === 1) return stops[0];
  t = Math.max(0, Math.min(1, t));
  var pos = t * (stops.length - 1);
  var i = Math.min(Math.floor(pos), stops.length - 2);
  var f = pos - i;
  var a = mcHexToRgb(stops[i]);
  var b = mcHexToRgb(stops[i + 1]);
  return mcRgbToHex([a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f]);
}
function mcRainbowAt(h) {
  h = ((h % 1) + 1) % 1;
  var x = h * 6;
  var i = Math.floor(x) % 6;
  var f = x - Math.floor(x);
  var q = 1 - f;
  var rgb = [[1, f, 0], [q, 1, 0], [0, 1, f], [0, q, 1], [f, 0, 1], [1, 0, q]][i];
  return mcRgbToHex([rgb[0] * 255, rgb[1] * 255, rgb[2] * 255]);
}

// Split a message into display lines the way the server shows it. Real line breaks and <newline>/<br> start a new line;
// each line is a list of segments {t, color, bold, italic, underline, strike}. Supports named/hex colours, <color:..>,
// <gradient:..>, <rainbow>, decorations, <reset> and legacy &/§ codes. Click/hover/font and other non-visual tags are
// dropped; placeholders such as %player_name% stay literal. It is presentation only and approximates the client.
function mcParseLines(raw) {
  var text = String(raw == null ? "" : raw).replace(/\r\n?/g, "\n");
  var tokens = [];
  var re = /(<\/?[a-zA-Z#!?_][^<>\n]*>)|((?:&|\u00a7)[0-9a-fk-orA-FK-OR])|(\n)/g;
  var last = 0;
  var m;
  while ((m = re.exec(text)) !== null) {
    if (m.index > last) tokens.push({ k: "text", v: text.slice(last, m.index) });
    last = re.lastIndex;
    if (m[1]) {
      var body = m[1].slice(1, -1).trim();
      var closing = body.charAt(0) === "/";
      if (closing) body = body.slice(1).trim();
      var selfClose = !closing && /\/$/.test(body);
      if (selfClose) body = body.slice(0, -1).trim();
      var parts = body.split(":");
      tokens.push({ k: "tag", name: parts[0].toLowerCase(), args: parts.slice(1), closing: closing });
    } else if (m[2]) tokens.push({ k: "legacy", v: m[2] });
    else tokens.push({ k: "nl" });
  }
  if (last < text.length) tokens.push({ k: "text", v: text.slice(last) });

  // Visible characters covered by the tag opened at tokens[from] (up to its matching close, or the end).
  function spanLength(from, name) {
    var depth = 1;
    var n = 0;
    for (var j = from + 1; j < tokens.length; j++) {
      var tk = tokens[j];
      if (tk.k === "text") n += tk.v.length;
      else if (tk.k === "tag" && tk.name === name) {
        depth += tk.closing ? -1 : 1;
        if (depth === 0) break;
      }
    }
    return n;
  }

  var lines = [[]];
  var stack = [];
  var legacy = null;
  var dec = { bold: false, italic: false, underline: false, strike: false };

  function resetAll() {
    stack = [];
    legacy = null;
    dec.bold = dec.italic = dec.underline = dec.strike = false;
  }
  function colourNow() {
    var top = stack[stack.length - 1];
    if (!top) return legacy;
    if (top.kind === "grad") return mcGradientAt(top.stops, top.total > 1 ? top.idx / (top.total - 1) : 0);
    if (top.kind === "rainbow") return mcRainbowAt((top.total > 0 ? top.idx / top.total : 0) * (top.reverse ? -1 : 1));
    return top.color;
  }
  function emit(str) {
    if (!str) return;
    var top = stack[stack.length - 1];
    var chunks = top && top.kind !== "solid" ? str.split("") : [str];
    chunks.forEach(function (chunk) {
      lines[lines.length - 1].push({
        t: chunk, color: colourNow(), bold: dec.bold, italic: dec.italic, underline: dec.underline, strike: dec.strike
      });
      stack.forEach(function (entry) { if (entry.kind !== "solid") entry.idx += chunk.length; });
    });
  }

  tokens.forEach(function (tok, index) {
    if (tok.k === "text") { emit(tok.v); return; }
    if (tok.k === "nl") { lines.push([]); return; }
    if (tok.k === "legacy") {
      var c = tok.v.slice(1).toLowerCase();
      if (MC_LEGACY[c]) { stack = []; legacy = MC_LEGACY[c]; dec.bold = dec.italic = dec.underline = dec.strike = false; }
      else if (c === "l") dec.bold = true;
      else if (c === "o") dec.italic = true;
      else if (c === "n") dec.underline = true;
      else if (c === "m") dec.strike = true;
      else if (c === "r") resetAll();
      return;
    }
    var name = tok.name;
    if (name === "newline" || name === "br") { if (!tok.closing) lines.push([]); return; }
    if (name === "reset") { if (!tok.closing) resetAll(); return; }
    if (name.charAt(0) === "!" && MC_DECORATIONS[name.slice(1)]) { dec[MC_DECORATIONS[name.slice(1)]] = false; return; }
    if (MC_DECORATIONS[name]) { dec[MC_DECORATIONS[name]] = !tok.closing; return; }
    if (tok.closing) {
      for (var i = stack.length - 1; i >= 0; i--) {
        if (stack[i].tag === name) { stack.splice(i, 1); break; }
      }
      return;
    }
    if (name === "gradient") {
      var stops = tok.args.map(mcColourOf).filter(Boolean);
      if (!stops.length) stops = ["#ffffff", "#000000"];
      stack.push({ kind: "grad", tag: name, stops: stops, total: spanLength(index, name), idx: 0 });
      return;
    }
    if (name === "rainbow") {
      stack.push({ kind: "rainbow", tag: name, reverse: tok.args.indexOf("!") >= 0, total: spanLength(index, name), idx: 0 });
      return;
    }
    var colour = (name === "color" || name === "colour" || name === "c") ? mcColourOf(tok.args[0]) : mcColourOf(name);
    if (colour) stack.push({ kind: "solid", tag: name, color: colour });
  });
  return lines;
}

function mcAppendSegments(host, segs) {
  segs.forEach(function (seg) {
    var span = el("span", { text: seg.t });
    if (seg.color) span.style.color = seg.color;
    if (seg.bold) span.style.fontWeight = "bold";
    if (seg.italic) span.style.fontStyle = "italic";
    var deco = [];
    if (seg.underline) deco.push("underline");
    if (seg.strike) deco.push("line-through");
    if (deco.length) span.style.textDecoration = deco.join(" ");
    host.appendChild(span);
  });
}

function renderMinecraftText(raw) {
  var wrap = el("span", { class: "mc-preview" });
  mcParseLines(raw).forEach(function (segs, i) {
    if (i) wrap.appendChild(document.createTextNode("\n"));
    mcAppendSegments(wrap, segs);
  });
  return wrap;
}

function extraFields(fields) {
  var wrap = el("div", { class: "extras" }, [el("h3", { text: t("ui.extraFields.otherFieldsKeptAs") })]);
  fields.forEach(function (field) {
    wrap.appendChild(el("p", { class: "muted mono small", text: field.key + ": " + field.value }));
  });
  return wrap;
}
