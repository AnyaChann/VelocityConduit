"use strict";

// Previews: action timelines and cards, the dependency tree and Minecraft text rendering.

// The preview of an editable list reads as what the player gets, step by step: chat lines, titles, sounds and waits are
// drawn the way they appear (supported formats only, approximately); a command or a trigger is only described, never run.
// "Rendered / Raw" switches every text between the drawn form and the exact configured text.
var PREVIEW_FIRST = 100;
function actionPreviewFromList(alist, place) {
  place = place || { part: "", slot: "actions" };
  var items = ((alist && alist.items) || []).map(function (item, i) {
    return {
      from: item,
      index: typeof item.index === "number" ? item.index : i,
      type: item.type || "delay",
      words: actionTypeWords(item.type, alist && alist.typeInfo && alist.typeInfo[item.type]),
      line: str(item.line),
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
  var groups = animGroups(items, animAlone());

  // what stands above the steps speaks of all of them, also of those inside an action
  var leaves = actLeaves(items.map(function (item) { return item.from; }));
  var described = leaves.filter(function (item) { return item.result !== "STATIC"; }).length;
  var anyRendered = leaves.some(function (item) { return item.previewMode === "rendered" && item.result === "STATIC"; });
  var summary = described
    ? tn("ui.preview.described", described)
    : t("ui.preview.approximate");
  var bar = el("div", { class: "preview-sim-bar" }, [el("span", { class: "preview-sim-summary muted", text: summary })]);
  if (anyRendered) {
    var group = el("div", { class: "preview-sim-toggle", role: "group", "aria-label": t("ui.actionPreviewFromList.textDisplay") });
    [[t("ui.preview.rendered"), false], [t("ui.preview.raw"), true]].forEach(function (option) {
      var button = withIcon(el("button", {
        type: "button", class: "link", text: option[0],
        "aria-pressed": String(!!state.previewRaw === option[1])
      }), option[1] ? "code" : "eye");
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

  var steps = el("ol", { class: "preview-sim-steps", tabindex: "-1" });
  function draw(item) {
    var effect = item.effect;
    var fields = item.fields;
    var isStatic = item.result === "STATIC";
    var rendered = isStatic && item.previewMode === "rendered";
    var step = el("li", { class: "sim-step sim-fx-" + cls(effect) + (isStatic ? "" : " sim-described") });
    step.appendChild(stepBadge(item.index + 1, { "aria-hidden": "true" }));
    var content = el("div", { class: "sim-body" });

    if (item.type === "animation") {
      content.appendChild(animStep(item.fields, text));
    } else if (!isStatic) {
      var says = rowSays(item.from, place);
      content.appendChild(el("span", { class: "sim-note" }, [el("span", { text: item.words }), says ? el("span", { class: "muted", text: says }) : item.line ? el("span", { class: "mono", text: item.line }) : null]));
    } else if (effect === "delay") {
      content.appendChild(el("span", { class: "sim-note", text: t("ui.actionPreviewFromList.wait", { delay: (fields.delay || "?") }) }));
    } else if (effect === "sound") {
      content.appendChild(el("span", { class: "sim-note" }, [
        el("span", { class: "sim-sound-icon", "aria-hidden": "true" }), el("span", { class: "mono", text: fields.sound || "?" }),
        fields.volume ? el("span", { text: t("ui.preview.volume", { value: fields.volume }) }) : null,
        fields.pitch ? el("span", { text: t("ui.preview.pitch", { value: fields.pitch }) }) : null
      ]));
    } else if (effect === "title") {
      var title = el("div", { class: "sim-title" });
      title.appendChild(text(fields.title || t("ui.preview.noTitle"), rendered));
      if (fields.subtitle) title.appendChild(el("div", { class: "sim-subtitle" }, [text(fields.subtitle, rendered)]));
      content.appendChild(title);
    } else if (effect === "motd") content.appendChild(listEntry(fields, text));
    else {
      content.appendChild(el("div", { class: "sim-chat" }, [text(fields.message || t("ui.preview.noText"), rendered)]));
    }

    // The kind is named only when the picture does not already say it (a broadcast looks like any chat line); a text
    // that mixes two colour formats is marked, because the game shows part of it as plain characters.
    var mixed = mixedFormatNote(item.textFormats);
    var kind = item.type === "animation" ? animStepWords(item.fields, groups[items.indexOf(item)] !== items.indexOf(item)) : isStatic && item.type !== effect ? item.words : "";
    if (kind || mixed) {
      content.appendChild(el("span", { class: "sim-meta muted" }, [
        kind ? el("span", { text: kind }) : null,
        mixed ? el("span", { class: "badge warn", title: mixed, text: t("ui.actionPreviewFromList.mixedFormats") }) : null
      ]));
    }
    var about = actChips(item.from, place);
    if (about) content.appendChild(about);
    toldParts(item.from).forEach(function (one) { // what it does then, in lists of their own
      var inner = one.items.length ? actionPreviewFromList({ items: one.items, typeInfo: alist.typeInfo }, innerPlace(place, item.index, one.path)) : null;
      content.appendChild(el("div", { class: "sim-way" }, [el("p", { class: "sim-way-words" }, branchTold(item.from, one, place))]
        .concat(inner ? Array.prototype.slice.call(inner.querySelectorAll(":scope > .preview-sim-steps, :scope > .preview-sim-all")) : el("p", { class: "muted small", text: t("ui.way.nothing") }))));
    });
    step.appendChild(content);
    steps.appendChild(step);
  }
  // The start of a long list says how it looks; the rest is drawn when it is asked for.
  var first = items.length > PREVIEW_FIRST * 1.5 ? PREVIEW_FIRST : items.length;
  items.slice(0, first).forEach(draw);
  wrap.appendChild(steps);
  if (first < items.length) {
    var all = el("button", { type: "button", class: "link preview-sim-all", text: t("ui.preview.all", { count: items.length }) });
    all.addEventListener("click", function () {
      items.slice(first).forEach(draw);
      wrap.removeChild(all);
      steps.focus({ preventScroll: true });
    });
    wrap.appendChild(all);
  }
  return wrap;
}

// M43e: the network as a game lists it. 12 of 100 players are there; what the action leaves out stays as the proxy has it.
function listEntry(fields, text) {
  var there = 12, given = str(fields.players).trim(), most = str(fields.max).trim(), dynamic = /%/;
  var shown = /^hidden$/i.test(given) ? null : /^\+\d+$/.test(given) ? there + Number(given) : given || there;
  var number = shown === null ? el("span", { class: "sim-list-count", text: "???" })
    : el("span", { class: "sim-list-count", text: shown + "/" + (/^\+\d+$/.test(most) ? dynamic.test(shown) ? shown + most : Number(shown) + Number(most) : most || 100) });
  var lines = str(fields.text).split("\n").slice(0, 2);
  return el("div", { class: "sim-list" }, [
    el("div", { class: "sim-list-entry" }, [
      el("span", { class: "sim-list-icon", "aria-hidden": "true" }, [actIcon("server")]),
      el("div", { class: "sim-list-words" }, [
        el("div", { class: "sim-list-head" }, [el("span", { class: "sim-list-name", text: t("ui.preview.list.name") }), fields.version ? el("span", { class: "sim-list-version" }, [text(fields.version, true)]) : number, el("span", { class: "sim-list-bars", "aria-hidden": "true" }, [1, 2, 3, 4, 5].map(function () { return el("i"); }))]),
        el("div", { class: "sim-list-lines" + (fields.text ? "" : " is-kept") }, fields.text ? lines.map(function (one) { return el("div", null, [text(one || " ", true)]); }) : [el("div", { text: t("ui.preview.list.kept") })])
      ])
    ]),
    fields.hover ? el("div", { class: "sim-list-hover" }, [el("span", { class: "muted small", text: t("ui.preview.list.hover") }), el("div", { class: "sim-list-tip" }, [text(fields.hover, true)])]) : null
  ]);
}

// What is wrong with a text that mixes legacy codes and MiniMessage tags, or "" when none does.
function mixedFormatNote(formats) {
  var note = "";
  Object.keys(formats || {}).forEach(function (key) {
    var info = formats[key] || {};
    if ((typeof info === "string" ? info : info.format) === "MIXED") note = diagText(info.text, info.message) || t("ui.preview.mixed");
  });
  return note;
}

// The actions of a definition that cannot be edited here: the same lines as in the editor, without its buttons, and the
// same preview under them.
function actionTimeline(actions) {
  var items = Array.isArray(actions) ? actions : [];
  return el("section", { class: "timeline" }, [
    el("h3", { text: t("ui.actions.heading", { label: t("ui.actions.title"), count: items.length }) }), actionRowsStill(items),
    el("details", { class: "preview-fold" }, [el("summary", { text: t("ui.preview.titleSteps", { steps: tn("ui.count.step", items.length) }) }), actionPreviewFromList({ items: items })])
  ]);
}
// The rows of a list where nothing can be changed
function actionRowsStill(items, place) {
  place = place || { part: "", slot: "actions" };
  var lines = animListed(items);
  return numberColumn(el("ol", { class: "blocks" }, items.map(function (item, i) {
    var says = rowSays(item, place);
    return el("li", { class: "block card effect-" + cls(item.effect || "other"), "data-action-type": item.type }, [
      el("div", { class: "card-head" }, [
        stepBadge((typeof item.index === "number" ? item.index : i) + 1, {}),
        el("div", { class: "block-open is-static", title: actionHover(item, lines[i]) }, [
          typeIcon(item.type),
          el("span", { class: "block-type", text: actionTypeWords(item.type) }),
          rowWhere(item),
          el("span", { class: "preview " + (!says && rowIsCode(item.type) ? "mono" : "is-words"), text: says || rowWords(item.type, lines[i]) })
        ]),
        actChips(item, place),
        otherKeysFlag(item.foreignFields)
      ])
    ].concat(toldParts(item).map(function (one) {
      return el("div", { class: "read-way" }, [el("p", { class: "read-way-words" }, branchTold(item, one, place)),
        one.items.length ? actionRowsStill(one.items, innerPlace(place, i, one.path)) : el("p", { class: "muted small", text: t("ui.way.nothing") })]);
    })));
  })), items.length);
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

function dependencyNodeKey(kind, name) {
  return String(kind || "") + ":" + String(name || "").toLowerCase();
}

// Resolve only explicit, schema-backed links. This does not parse arbitrary command text or execute anything.
// Links from actions keep the action order, then those of the failure and error lists; the triggers that follow come
// last, because they start after the caller's actions. An action that picks one of several links to each of them.
function linkedDefinitionRefs(definition, kind) {
  var refs = [];
  var seen = Object.create(null);
  function add(targetKind, relation, value, actionIndex, slot) {
    referenceNameList(value).forEach(function (name, index) {
      var key = dependencyNodeKey(targetKind, name) + ":" + relation + ":" + (slot || "") + ":" + (actionIndex === null ? "then" : actionIndex) + ":" + index;
      if (!seen[key] && name) {
        seen[key] = true;
        refs.push({
          kind: targetKind,
          name: name,
          relation: relation,
          actionIndex: actionIndex,
          slot: slot || null
        });
      }
    });
  }
  function addAction(type, effect, fields, index, slot) {
    if (type !== "run_trigger" && type !== "run_random" && effect !== "trigger") return;
    if (fields.triggers !== undefined) add("triggers", "run_random", fields.triggers, index + 1, slot);
    else add("triggers", "run_trigger", fields.trigger, index + 1, slot);
  }

  (Array.isArray(definition && definition.actions) ? definition.actions : []).forEach(function (action, index) {
    if (action) addAction(String(action.type || "").toLowerCase(), action.effect, action.fields || {}, index, null);
  });

  if (kind === "triggers") {
    var triggerDetails = definition && definition.trigger || {};
    var values = triggerDetails.values || {};
    // The lists beside the actions themselves (on failure, on error), as the server names them.
    (triggerDetails.actionSlots || []).forEach(function (slot) {
      (!slot.required && Array.isArray(values[slot.key]) ? values[slot.key] : []).forEach(function (action, index) {
        if (action && typeof action === "object") addAction(String(action.type || "").toLowerCase().replace(/[- ]/g, "_"), null, action, index, slot.key);
      });
    });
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

// How this one starts the trigger below it: "from action 2", "after its actions".
function dependencyRelationLabel(ref) {
  if (ref.relation === "then") return t("ui.flow.afterActions");
  return t(ref.relation === "run_random" ? "ui.deps.fromStepRandom" : "ui.deps.fromStep", { step: chainLinkWords(ref) });
}

function navigateToDefinition(kind, name) {
  if (kind !== "commands" && kind !== "triggers") return;
  guardUnsaved(function () {
    if (state.helpOpen) hideHelp();
    if (state.overviewOpen) hideOverview();
    hideReview();
    changeOpenKind(kind);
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
      function () { showDetailTab("does", true); showDoesView(false, true); var tab = document.getElementById("detail-tab-does"); if (tab) tab.focus(); }, t("ui.renderDependencyTree.noLinksAction"));
    empty.classList.add("dependency-empty");
    host.appendChild(empty);
    return;
  }

  var sequence = state.detailSeq;
  var section = el("section", { class: "dependency-tree" }, [
    el("h3", { text: (kind === "triggers" ? t("ui.renderDependencyTree.triggerChain") : t("ui.renderDependencyTree.linkedDefinitions")) }),
    el("p", {
      class: "muted small dependency-summary-text",
      text: t(kind === "triggers" ? "ui.renderDependencyTree.whatOneStartsListed" : "ui.renderDependencyTree.whatCommandStarts")
    }),
    el("div", { class: "dependency-root" }, [
      explorerDefinitionIcon(kind),
      el("strong", { class: "dependency-root-name", text: str(definition.name, t("ui.deps.currentDefinition")) }),
      el("span", { class: "dependency-root-status", text: kind === "triggers" ? rootEventWords(triggerEventInfo(definition)) : t("ui.renderDependencyTree.command") })
    ])
  ]);

  if (kind === "triggers") {
    section.appendChild(el("details", { class: "dependency-help" }, [
      el("summary", { text: t("ui.renderDependencyTree.howTriggerChainsWork") }),
      el("ul", { class: "dependency-help-body" }, [
        el("li", { text: t("ui.renderDependencyTree.fromAction") }),
        el("li", { text: t("ui.renderDependencyTree.afterActions") }),
        el("li", { text: t("ui.renderDependencyTree.targetRules") }),
        el("li", { text: t("ui.renderDependencyTree.loops") })
      ])
    ]));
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
  var budget = { count: 0, file: definition.file };
  var rootKey = dependencyNodeKey(kind, definition.name);
  refs.forEach(function (ref) {
    renderDependencyNode(ref, list, 1, [rootKey], budget, sequence, host);
  });
}

// What starts the trigger at the top of the tree.
function rootEventWords(info) {
  if (!info.known) return t("ui.deps.eventsUnavailable");
  if (!info.values.length) return t("ui.drawChainMap.noEvent");
  if (info.values.length === 1 && info.values[0].toLowerCase() === "chain") return t("ui.deps.chainRoot");
  return t("ui.listItem.startsOn", { list: typeNames(info.values) });
}

function renderDependencyNode(ref, parent, depth, ancestry, budget, sequence, treeHost) {
  var li = el("li", { class: "dependency-node" });
  var row = el("div", { class: "dependency-row" });
  var children = el("ul", { class: "dependency-children", hidden: true });
  // Until the target has loaded and has children this is only a placeholder; it must not claim to be an expanded control.
  var toggle = el("button", {
    type: "button",
    class: "dependency-toggle",
    disabled: true,
    "aria-hidden": "true",
    onclick: function () { slideBox(li, function () { setExpanded(toggle.getAttribute("aria-expanded") !== "true"); }, { keep: function () { return [children]; } }); }
  }, [explorerActionIcon("chevron")]);
  function setExpanded(expanded) {
    toggle.setAttribute("aria-expanded", expanded ? "true" : "false");
    toggle.setAttribute("aria-label", t(expanded ? "ui.deps.collapse" : "ui.deps.expand", { name: ref.name }));
    children.hidden = !expanded;
  }
  row.appendChild(toggle);
  row.appendChild(explorerDefinitionIcon(ref.kind));
  var target = el("button", {
    type: "button",
    class: "dependency-target",
    text: ref.name,
    onclick: function () { navigateToDefinition(ref.kind, ref.name); }
  });
  row.appendChild(target);
  row.appendChild(el("span", { class: "dependency-relation", text: dependencyRelationLabel(ref) }));
  var fileLabel = el("span", { class: "dependency-file mono small" });
  var status = el("span", { class: "dependency-status muted small", text: t("ui.renderDependencyNode.loading") });
  row.appendChild(status);
  row.appendChild(fileLabel);
  li.appendChild(row);
  parent.appendChild(li);

  function makeLeaf(message, className) {
    status.className = "dependency-status muted small" + (className ? " " + className : "");
    status.textContent = message;
    toggle.disabled = true;
    if (children.parentNode) children.parentNode.removeChild(children);
  }

  var key = dependencyNodeKey(ref.kind, ref.name);
  if (ancestry.indexOf(key) >= 0) {
    fileLabel.textContent = "";
    makeLeaf(t("ui.deps.cycle"), "");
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
    // The file is in the name's tooltip, and beside it only when it is not the open definition's own file.
    target.title = str(definition.file, t("ui.deps.fileUnknown"));
    fileLabel.textContent = definition.file && definition.file !== budget.file ? definition.file : "";

    var runtimeStopReason = null;
    var eventInfo = null;
    if (ref.kind === "triggers") {
      eventInfo = triggerEventInfo(definition);
      if (definition.enabled === false) {
        runtimeStopReason = t("ui.deps.stopsDisabled");
      } else if (eventInfo.known && !eventInfo.values.some(function (value) { return value.toLowerCase() === "chain"; })) {
        runtimeStopReason = t("ui.deps.stopsNoChain");
      } else {
        status.className = "dependency-status small" + (eventInfo.known ? " dependency-valid" : " muted");
        status.textContent = eventInfo.known ? t("ui.deps.ready") : t("ui.deps.eventsUnavailable");
        if (eventInfo.known) status.title = t("ui.deps.readyHint");
      }
    }

    // This is a configuration tree, not a prediction of the execution path. Keep showing known descendants even
    // below disabled/non-chain targets, while explicitly marking that runtime execution would stop at this node.
    var nestedRefs = linkedDefinitionRefs(definition, ref.kind);
    if (!nestedRefs.length) {
      if (runtimeStopReason) {
        makeLeaf(runtimeStopReason, "dependency-warning");
      } else {
        toggle.disabled = true;
      }
      return;
    }

    toggle.disabled = false;
    toggle.removeAttribute("aria-hidden");
    if (runtimeStopReason) {
      status.className = "dependency-status small dependency-warning";
      status.textContent = runtimeStopReason;
    }
    setExpanded(true);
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

var MC_NAME_ALIAS = { dark_grey: "dark_gray", grey: "gray" };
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

// Letter `done` of `all` in <rainbow>, <rainbow:!> or <rainbow:3>, to the last digit as MiniMessage works it out: with
// numbers of 32 bits, and what is over is cut off.
function mcRainbowTag(done, all, how) {
  var f = Math.fround, back = how.charAt(0) === "!", phase = parseInt(back ? how.slice(1) : how, 10) || 0;
  var h = f(f((f((back ? all - 1 - done : done) / Math.max(1, all)) + phase / 10) % 1) * 6), i = Math.floor(h) % 6, part = f(h - Math.floor(h)), q = f(1 - part), t = f(1 - q);
  return mcRgbToHex([[1, t, 0], [q, 1, 0], [0, 1, t], [0, q, 1], [t, 0, 1], [1, 0, q]][i].map(function (one) { return Math.floor(f(one * 255)); }));
}

// Split a message into display lines the way the server shows it. Real line breaks and <newline>/<br> start a new line;
// each line is a list of segments {t, color, bold, italic, underline, strike, obf}. Supports named/hex colours, <color:..>,
// <gradient:..>, <rainbow>, decorations, <reset> and legacy &/§ codes. Click, hover, font and other tags that are not seen
// are left out; placeholders such as %player_name% and tags the server does not know stay as they are written. It is
// presentation only and approximates the client. The tokens are the text tools' own (readText).
function mcParseLines(raw) {
  var text = String(raw == null ? "" : raw).replace(/\r\n?/g, "\n"), tokens = readText(text).tokens;
  var lines = [[]], legacy = { color: null }, letters = Object.create(null), passed = Object.create(null);
  // &#rrggbb is a code only beside another one; alone it stands in the text. &x&r&r&g&g&b&b is one always.
  var coded = tokens.some(function (token) { return token.k === "legacy" && (token.code || token.to - token.from > 8); });
  function moves(token) { return token.name === "gradient" || token.name === "rainbow" || token.name === "transition"; }
  // How many letters each gradient and rainbow is spread over.
  tokens.forEach(function (token) {
    if (token.k === "text") token.inside.forEach(function (at) { if (moves(tokens[at])) letters[at] = (letters[at] || 0) + Array.from(token.v).length; });
  });
  function colourOf(at) {
    var token = tokens[at], done = passed[at] || 0, all = letters[at] || 0;
    if (token.name === "rainbow") return mcRainbowTag(done, all, token.args[0] || "");
    if (!moves(token)) return mcColourOf(/^(?:c|colou?r)$/.test(token.name) ? token.args[0] : token.name);
    var stops = token.args.map(mcColourOf).filter(Boolean);
    return mcGradientAt(stops.length ? stops : ["#ffffff", "#000000"], token.name === "gradient" && all > 1 ? done / (all - 1) : 0);
  }
  function emit(string, inside) {
    var look = { color: legacy.color, bold: legacy.bold, italic: legacy.italic, underlined: legacy.underlined, strikethrough: legacy.strikethrough, obfuscated: legacy.obfuscated };
    var colour = null, spread = inside.filter(function (at) { return moves(tokens[at]); });
    inside.forEach(function (at) { // the innermost one counts
      if (tokens[at].family === "colour") colour = at;
      else if (TEXT_STYLES[tokens[at].family]) look[tokens[at].family] = !tokens[at].not;
    });
    (colour !== null && moves(tokens[colour]) ? Array.from(string) : [string]).forEach(function (part) {
      lines[lines.length - 1].push({
        t: part, color: colour === null ? look.color : colourOf(colour), bold: !!look.bold, italic: !!look.italic, underline: !!look.underlined, strike: !!look.strikethrough, obf: !!look.obfuscated
      });
      spread.forEach(function (at) { passed[at] = (passed[at] || 0) + Array.from(part).length; });
    });
  }
  tokens.forEach(function (token) {
    if (token.k === "text") emit(token.v, token.inside);
    else if (token.k === "nl" || token.name === "newline" || token.name === "br") lines.push([]);
    else if (token.name === "reset") legacy = { color: null };
    else if (token.k === "legacy") {
      if (!coded) { emit(text.slice(token.from, token.to), token.inside); return; }
      var name = token.code ? TEXT_LEGACY[token.code] : token.hex;
      if (TEXT_STYLES[name]) legacy[name] = true;
      else legacy = { color: mcColourOf(name) }; // a colour ends the styles before it, and &r is no colour
    }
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
