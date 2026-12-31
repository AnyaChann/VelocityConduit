"use strict";

// The flow rail (stages of a command or trigger) and the chain map.

// ───────── Flow: where a run starts, what it passes, what it does and what follows ─────────
// A read-only map of the open definition, drawn from the same data the editors use (field specs, values, action slots,
// the action list), never from lists of ids kept in this file. A trigger or command reads as a path instead of a stack
// of inputs, and every step jumps to the editor that owns it. It redraws with each render, so it cannot drift.
function flowStore() {
  var key = state.kind + ":" + (state.detail ? state.detail.name : "");
  if (!state.flow || state.flow.key !== key) state.flow = { key: key, actions: Object.create(null), steps: null, subs: null };
  return state.flow;
}

// Opens the fold around a target, scrolls it to the middle of the view and flashes it once. A slot key first switches
// the action list tab, so a branch step lands on the list it describes.
function flowJump(selector, slotKey) {
  if (slotKey) {
    var tab = document.getElementById("action-slot-tab-" + slotKey);
    if (tab && !tab.classList.contains("active")) tab.click();
  }
  var target = document.querySelector(selector);
  if (!target) return;
  revealDetailNode(target);
  var fold = target.closest ? target.closest("details") : null;
  if (target.tagName === "DETAILS") target.open = true;
  else if (fold) fold.open = true;
  var holder = target.closest ? target.closest(".stage") : null;
  if (holder && holder.classList.contains("is-collapsed")) stageSetOpen(holder, true);
  target.scrollIntoView({ behavior: scrollBehavior(), block: "center" });
  flash(target);
}

function flowShort(text, max) {
  var value = String(text === undefined || text === null ? "" : text).replace(/\s+/g, " ").trim();
  return value.length > max ? value.slice(0, max - 1) + "…" : value;
}

// A stage is one part of the path: an icon on the rail, a header that says in one line what this part is set to (kept
// live by renderFlow), and a body that holds the editor for it. Stages are joined by one rail, so the page reads as a single
// path from where a run starts to what follows it, not as separate boxes. A header folds its body; the choice is remembered.
var STAGE_KINDS = {
  started: { icon: "link", kicker: "ui.flow.kicker.started" },
  when: { icon: "bolt", kicker: "ui.flow.kicker.when" },
  command: { icon: "user", kicker: "ui.flow.kicker.command" },
  run: { icon: "play", kicker: "ui.flow.kicker.run" },
  after: { icon: "flag", kicker: "ui.flow.kicker.after" },
  subs: { icon: "branch", kicker: "ui.flow.kicker.subs" },
  more: { icon: "plus", kicker: "ui.more.title" }
};

// The parts of a stage by position (icon, then a card of header, extras and body), so no selector engine is needed.
function stageParts(root) {
  var card = root && root.children[1];
  var head = card && card.children[0];
  return {
    icon: root && root.children[0], head: head, extras: card && card.children[1], body: card && card.children[2],
    title: head && head.children[1], detail: head && head.children[2]
  };
}

function stageIsOpen(key, fallback) {
  var saved = state.openFolds && ("stage-" + key) in state.openFolds ? state.openFolds["stage-" + key] : undefined;
  return saved === undefined ? fallback : !!saved;
}

function stageShow(root, open) {
  var parts = stageParts(root);
  root.classList.toggle("is-collapsed", !open);
  if (parts.body) parts.body.hidden = !open;
  if (parts.head) parts.head.setAttribute("aria-expanded", String(!!open));
}
// The same as somebody's choice: it is remembered.
function stageSetOpen(root, open) {
  if (!root) return;
  stageShow(root, open);
  state.openFolds = state.openFolds || Object.create(null);
  state.openFolds["stage-" + root.getAttribute("data-stage")] = !!open;
}

// options.open: whether the body starts open (a remembered choice wins); options.noBody: a header that only jumps.
function stageEl(key, options) {
  options = options || {};
  var kind = STAGE_KINDS[key];
  var icon = el("span", { class: "flow-icon", "aria-hidden": "true" });
  icon.setAttribute("data-icon", kind.icon);
  var head = el("button", { type: "button", class: "stage-head", "aria-controls": "stage-body-" + key }, [
    el("span", { class: "stage-kicker", text: t(kind.kicker) }),
    el("span", { class: "stage-title", text: options.title || "" }),
    el("span", { class: "stage-detail", text: "" }),
    options.noBody ? null : el("span", { class: "stage-chevron", "aria-hidden": "true" })
  ]);
  var body = el("div", { class: "stage-body", id: "stage-body-" + key });
  var card = el("div", { class: "stage-card" }, [head, el("div", { class: "stage-extras" }), body]);
  var root = el("section", { class: "stage stage-" + key + (options.noBody ? " is-static" : ""), id: options.id || null, "data-stage": key }, [icon, card]);
  if (options.noBody) {
    body.hidden = true;
    head.removeAttribute("aria-controls");
    if (options.jump) head.addEventListener("click", function () { flowJump(options.jump); });
  } else {
    stageShow(root, stageIsOpen(key, options.open !== false));
    head.addEventListener("click", function () { stageSetOpen(root, body.hidden); });
  }
  return { root: root, body: body, head: head };
}

// Writes what a stage is currently set to into its header: a title, one line of detail, a state and optional extras.
function stageFill(root, info) {
  if (!root || !info) return;
  var parts = stageParts(root);
  var title = parts.title, detail = parts.detail, extras = parts.extras, icon = parts.icon;
  if (title) title.textContent = info.title || "";
  if (detail) detail.textContent = info.detail || "";
  root.classList.remove("is-set", "is-unset", "is-warn");
  if (info.state) root.classList.add("is-" + info.state);
  if (icon) {
    if (info.event) icon.setAttribute("data-event", info.event); else icon.removeAttribute("data-event");
  }
  if (extras) {
    extras.textContent = "";
    if (info.extras) extras.appendChild(info.extras);
  }
}

// The ordered actions of a list as small numbered chips joined by arrows; more than six fold into a "+n more" chip.
function flowActionChips(items, slotKey) {
  var list = el("ol", { class: "flow-chips", "aria-label": t("ui.flowActionChips.actionsOrder") });
  var shown = items.slice(0, 6);
  shown.forEach(function (item, i) {
    var index = typeof item.index === "number" ? item.index : i;
    var chip = el("button", { type: "button", class: "flow-chip effect-" + cls(item.effect || "other"), "data-action-type": item.type, title: actionHover(item) }, [
      el("span", { class: "flow-chip-n", "aria-hidden": "true", text: String(index + 1) }),
      el("span", { class: "flow-chip-icon is-drawn", "aria-hidden": "true" }, [actIcon(actTypeIcon(item.type))]),
      el("span", { class: "flow-chip-text", text: flowShort((item.type === "animation" ? animText(item.fields) : (item.parts || []).length ? "" : item.line) || actionTypeWords(item.type), 26) })
    ]);
    chip.addEventListener("click", function () { flowJump("#action-block-" + (index + 1), slotKey); });
    list.appendChild(el("li", {}, [chip]));
  });
  if (items.length > shown.length) {
    var more = el("button", { type: "button", class: "flow-chip flow-more", text: t("ui.flowActionChips.more", { shown: (items.length - shown.length) }) });
    more.addEventListener("click", function () { flowJump("#action-editor", slotKey); });
    list.appendChild(el("li", {}, [more]));
  }
  return list;
}

// A value the way the settings summary shows it, or "" when the field holds nothing worth drawing.
function flowFieldText(spec, value) {
  var words = triggerSettingWords(spec, value);
  // M36: "only if its 2 conditions are met", not "Player conditions: 2 rules"
  return words && spec.kind === "condition-tree" ? t("ui.flow.onlyIf", { checks: tn("ui.flow.conditionsMet", Array.isArray(value) ? value.length : 1) }) : words;
}

// The editable list of the primary action slot, with the handler lists below it as branches.
function flowRunStep(d, slots) {
  var store = flowStore();
  var primary = slots[0] || { key: "actions", label: t("ui.flowRunStep.actions") };
  var items = store.actions[primary.key];
  var step = {}, ways = state.kind === "commands" ? waysCount() : 0;
  if (ways > 1) {
    step.title = tn("ui.way.title", ways);
    step.state = "set";
  } else if (items && !items.length && state.kind === "commands" && store.subs && store.subs.length) { // typed alone it says how it is used
    step.title = t("ui.way.onlySubs");
    step.state = "unset";
  } else if (!items) {
    step.title = t("ui.flowRunStep.loadingActions");
  } else if (!items.length) {
    step.title = t("ui.flowRunStep.noActionsYet");
    step.detail = t("ui.flowRunStep.nothingHappensWhenRuns");
    step.state = "warn";
  } else {
    step.title = t("ui.flow.inOrder", { count: tn("ui.count.action", items.length) });
    step.extras = flowActionChips(items, primary.key);
    step.state = "set";
  }
  var branches = slots.slice(1).filter(function (slot) { return !partIsAway(slot.key); });
  if (branches.length) {
    var list = el("ul", { class: "flow-branches" });
    branches.forEach(function (slot) {
      var own = store.actions[slot.key];
      var count = own ? own.length : (Array.isArray(triggerFieldValue(d.trigger, slot.key)) ? triggerFieldValue(d.trigger, slot.key).length : 0);
      var help = tx(String(slot.help || "")).replace(/^optional:\s*/i, "");
      var button = el("button", {
        type: "button", class: "flow-branch" + (count ? " is-set" : ""), title: help,
        "aria-label": t(help ? "ui.flow.branchAriaHelp" : "ui.flow.branchAria", { label: tx(slot.label), count: count ? tn("ui.count.action", count) : t("ui.flow.noneLower"), help: help })
      }, [
        el("span", { class: "flow-branch-icon", "aria-hidden": "true" }),
        el("span", { class: "flow-branch-label", text: tx(slot.label) }),
        el("span", { class: "flow-branch-count", text: (count ? tn("ui.count.action", count) : t("ui.flowRunStep.none")) }),
        help ? el("span", { class: "flow-branch-help", text: capitalFirst(help) }) : null
      ]);
      button.addEventListener("click", function () { flowJump("#action-editor", slot.key); });
      list.appendChild(el("li", {}, [button]));
    });
    step.extras = step.extras ? el("div", {}, [step.extras, list]) : list;
  }
  return step;
}

// What each stage of a trigger says about itself, read from the same data its editors use.
function flowTriggerStages(d) {
  var t = d.trigger;
  if (!t) return {};
  var events = (t.events || []).slice();
  var info = t.eventInfo || {};
  var contexts = t.eventContexts || {};
  var context = triggerExecutionContext(events, t.scope || "", contexts);
  var capabilities = t.eventCapabilities || {};
  var specs = (Array.isArray(t.fieldSpecs) ? t.fieldSpecs : []).filter(function (spec) {
    return spec && spec.key && triggerRuleApplies(spec.when, events, context, capabilities);
  });

  var groups = [];
  var byName = Object.create(null);
  specs.forEach(function (spec) {
    var title = String(spec.group || i18nT("ui.trigger.settings"));
    if (!byName[title]) { byName[title] = { title: title, placement: spec.placement, parts: [], values: [] }; groups.push(byName[title]); }
    var value = triggerFieldValue(t, String(spec.key));
    var text = flowFieldText(spec, value);
    if (text) { byName[title].parts.push(text); byName[title].values.push(value); }
  });

  var out = {};
  var graph = state.chainGraph && state.chainGraph.name === d.name ? state.chainGraph : null;
  var callers = graph ? (graph.incoming[d.name] || []) : [];
  if (callers.length) {
    var callerNames = [];
    callers.forEach(function (entry) { if (callerNames.indexOf(entry.from) < 0) callerNames.push(entry.from); });
    var callerLinks = el("ul", { class: "flow-links", "aria-label": i18nT("ui.flowTriggerStages.triggersStartOne") });
    callers.forEach(function (entry) {
      var link = el("button", {
        type: "button", class: "flow-chip flow-link", title: i18nT("ui.flowTriggerStages.open", { from: entry.from }),
        text: entry.from + " · " + (entry.ref.relation === "then" ? i18nT("ui.flow.afterActions") : chainLinkWords(entry.ref))
      });
      link.addEventListener("click", function () { navigateToDefinition("triggers", entry.from); });
      callerLinks.appendChild(el("li", {}, [link]));
    });
    out.started = {
      title: callerNames.length === 1 ? callerNames[0] : tn("ui.count.trigger", callerNames.length),
      detail: tn("ui.flowTriggerStages.startsOneSeeWhere", callerNames.length), state: "set", extras: callerLinks
    };
  }

  var labels = events.map(function (event) { return tx((info[event] && info[event].label) || event); });
  // Who it runs for, what the event is limited to, the limits, and last the conditions as the "only if" they are.
  var parts = [context === "proxy" ? i18nT("ui.flow.oncePerProxy") : i18nT("ui.flow.perPlayer")];
  var limited = false;
  ["event", "settings"].forEach(function (placement) {
    groups.forEach(function (group) {
      if ((group.placement === "event" ? "event" : group.placement === "after-actions" ? null : "settings") !== placement) return;
      parts = parts.concat(group.parts);
      if (placement === "settings" && group.parts.length) limited = true;
    });
  });
  if (!limited) parts.push(i18nT("ui.flow.noLimits"));
  out.when = {
    title: !labels.length ? i18nT("ui.flowTriggerStages.noEventPickedYet")
      : labels.length > 2 ? i18nT("ui.flow.orOthers", { first: labels[0], count: labels.length - 1 }) : labels.join(i18nT("ui.conditions.or")),
    detail: parts.join(" · "), state: labels.length ? "set" : "warn"
  };

  out.run = flowRunStep(d, Array.isArray(t.actionSlots) ? t.actionSlots : []);

  groups.forEach(function (group) {
    if (group.placement !== "after-actions") return;
    var names = [];
    group.values.forEach(function (value) {
      (Array.isArray(value) ? value : [value]).forEach(function (name) { if (typeof name === "string" && name) names.push(name); });
    });
    var extras = null;
    if (names.length) {
      extras = el("ul", { class: "flow-links", "aria-label": tx(group.title) });
      names.forEach(function (name) {
        var link = el("button", { type: "button", class: "flow-chip flow-link", title: i18nT("ui.flowTriggerStages.open2", { name: name }), text: name });
        link.addEventListener("click", function () { navigateToDefinition(state.kind, name); });
        extras.appendChild(el("li", {}, [link]));
      });
    }
    out.after = {
      title: names.length ? i18nT("ui.flow.starts", { count: tn("ui.count.more_trigger", names.length) }) : i18nT("ui.flow.nothingFollows"),
      detail: (names.length ? "" : i18nT("ui.flowTriggerStages.runEndsAfterActions")),
      state: names.length ? "set" : "unset", extras: extras
    };
  });
  if (!out.after) out.after = { title: i18nT("ui.flowTriggerStages.nothingFollows"), detail: i18nT("ui.flowTriggerStages.runEndsAfterActions"), state: "unset" };
  return out;
}

// A command the way the game writes one: "warn <player> [reason]" for "/warn [player:player] [reason:greedy_string?]".
function commandUsage(command) {
  return String(command).replace(/^\/+/, "").replace(/\[([^\[\]:]+):[^\[\]]*?(\?)?\]/g, function (whole, name, optional) {
    return optional ? "[" + name + "]" : "<" + name + ">";
  });
}

function flowCommandStages(d) {
  if (!d.form) return {};
  var store = flowStore();
  var fieldValue = function (key) {
    // The form's own value first (it is the draft), then the read-only field list.
    var own = ((d.form && d.form.fields) || []).filter(function (spec) { return spec && spec.key === key && spec.value !== undefined && spec.value !== null && String(spec.value) !== ""; })[0];
    if (own) return String(own.value);
    var found = (Array.isArray(d.fields) ? d.fields : []).filter(function (field) { return field && field.key === key; })[0];
    return found && found.value !== undefined && found.value !== null && String(found.value) !== "" ? String(found.value) : "";
  };
  var invoked = fieldValue("command") || d.name;
  var out = {};
  var hasList = commandHas(d, "action_list");
  var hasSteps = commandHas(d, "step_list");
  // M36e: who may type it and its other names; the type has its picker in the body.
  var permission = fieldValue("permission");
  var aliases = fieldValue("aliases").split(",").map(function (alias) { return alias.trim().replace(/^\/+/, ""); }).filter(Boolean);
  var facts = [permission ? t("ui.flow.needsPermission", { permission: permission }) : t("ui.flow.anyone")];
  if (aliases.length) facts.push(t("ui.flow.alsoTyped", { aliases: aliases.map(function (alias) { return "/" + alias; }).join(", ") }));
  out.command = {
    title: t("ui.flowCommandStages.playersType", { invoked: commandUsage(invoked) }), detail: facts.join(" · "), state: "set"
  };

  if (hasList) {
    out.run = flowRunStep(d, [{ key: "actions", label: t("ui.flowRunStep.actions") }]);
  } else if (hasSteps) {
    var list = store.steps;
    var step = {};
    if (!list) {
      step.title = t("ui.renderDetail.loadingSteps");
    } else if (!list.length) {
      step.title = t("ui.flowCommandStages.noStepsYet");
      step.detail = t("ui.flowCommandStages.nothingHappensWhenRuns");
      step.state = "warn";
    } else {
      step.title = t("ui.flow.inOrder", { count: tn("ui.count.step", list.length) });
      var chips = el("ol", { class: "flow-chips", "aria-label": t("ui.flowCommandStages.stepsOrder") });
      list.slice(0, 6).forEach(function (item, i) {
        var chip = el("button", { type: "button", class: "flow-chip effect-command", title: item.label }, [
          el("span", { class: "flow-chip-n", "aria-hidden": "true", text: String(i + 1) }),
          el("span", { class: "flow-chip-icon", "aria-hidden": "true" }),
          el("span", { class: "flow-chip-text", text: flowShort(item.label, 26) })
        ]);
        chip.addEventListener("click", function () { flowJump("#nested-steps"); });
        chips.appendChild(el("li", {}, [chip]));
      });
      if (list.length > 6) chips.appendChild(el("li", {}, [el("span", { class: "flow-chip flow-more", text: t("ui.flowCommandStages.more", { list: (list.length - 6) }) })]));
      step.extras = chips;
      step.state = "set";
    }
    out.run = step;
  } else out.run = { title: tn("ui.way.title", waysCount()), state: "set" };

  if (d.canEditHere) {
    var subs = store.subs;
    var count = subs ? subs.length : 0;
    out.subs = {
      title: (subs ? (count ? tn("ui.count.subcommand", count) : t("ui.flow.none")) : t("ui.flowCommandStages.loading")),
      detail: (count ? subs.slice(0, 4).join(" · ") + (count > 4 ? " …" : "") : t("ui.flowCommandStages.playersUseCommandOwn")),
      state: count ? "set" : "unset"
    };
  }
  return out;
}

function stageFind(rail, key) {
  for (var i = 0; i < rail.children.length; i++) if (rail.children[i].getAttribute("data-stage") === key) return rail.children[i];
  return null;
}

// Keeps every header in step with the draft. The "started by" stage only exists while another trigger starts this one.
function renderFlow() {
  var rail = document.getElementById("stages");
  if (!rail || !state.detail) return;
  var d = state.detail;
  rail.setAttribute("data-drawn", "");
  arrangeParts();
  var infos = state.kind === "triggers" ? flowTriggerStages(d) : flowCommandStages(d);
  if (state.kind === "triggers") {
    var started = stageFind(rail, "started");
    if (infos.started && !started) {
      var made = stageEl("started", { noBody: true, jump: "#chain-map-host", id: "stage-started" });
      rail.insertBefore(made.root, rail.firstChild);
    } else if (!infos.started && started) {
      rail.removeChild(started);
    }
  }
  Object.keys(infos).forEach(function (key) {
    stageFill(stageFind(rail, key), infos[key]);
  });
  rail.classList.toggle("is-off", !d.enabled);
  drawStageWire(rail);
}

// ───────── Chain map: who starts this trigger, and what it starts ─────────
// The configured links between triggers (then, and run_trigger at an action step) drawn left to right: the triggers that
// start the open one on its left, the open one highlighted in the middle, what it starts on its right. It is built from
// the detail of every trigger (the same draft-aware route the editor uses), so it needs no server route of its own, and
// it never runs anything: it follows declared links only.
// Edits to the open trigger are read live from its own detail, so only a draft on some other definition (or an apply or
// discard) makes the other triggers' links worth fetching again.
function chainCacheKey(name) {
  var draft = state.draft;
  if (!draft) return "none";
  return draft.kind === "trigger" && String(draft.name).toLowerCase() === String(name).toLowerCase() ? "own" : [draft.kind, draft.name, draft.revision].join("|");
}

// One trigger as the map needs it: its events, whether it is enabled, and the triggers it names.
function chainNodeOf(detail) {
  return {
    name: detail.name, file: str(detail.file, ""), enabled: !!detail.enabled,
    events: triggerEventInfo(detail).known ? triggerEventInfo(detail).values : [],
    out: linkedDefinitionRefs(detail, "triggers").filter(function (ref) { return ref.kind === "triggers" && ref.name; })
  };
}

function loadChainNodes(current) {
  return api("/api/triggers").then(function (first) { return fetchAllDefinitionPages("/api/triggers", first); }).then(function (all) {
    var names = (all.items || []).map(function (item) { return item.name; }).filter(function (name) { return name && name !== current.name; });
    var nodes = Object.create(null);
    nodes[current.name] = chainNodeOf(current);
    var next = 0;
    function worker() {
      if (next >= names.length) return Promise.resolve();
      var name = names[next++];
      return api("/api/triggers/" + encodeURIComponent(name)).then(function (detail) {
        if (detail && detail.name) nodes[detail.name] = chainNodeOf(detail);
      }, function () { /* a trigger that cannot be read is simply left off the map */ }).then(worker);
    }
    var pool = [];
    for (var i = 0; i < Math.min(6, names.length); i++) pool.push(worker());
    return Promise.all(pool).then(function () { return nodes; });
  });
}

// Levels count steps away from the open trigger: negative upstream (who starts it), positive downstream (what it starts).
function chainGraphFor(name, nodes) {
  var incoming = Object.create(null);
  Object.keys(nodes).forEach(function (from) {
    nodes[from].out.forEach(function (ref) {
      if (!nodes[ref.name]) return;
      (incoming[ref.name] = incoming[ref.name] || []).push({ from: from, ref: ref });
    });
  });
  var level = Object.create(null);
  level[name] = 0;
  var count = 1, truncated = false;
  function walk(step, limit, neighbours) {
    var frontier = [name];
    for (var depth = 1; depth <= limit && frontier.length; depth++) {
      var following = [];
      frontier.forEach(function (current) {
        neighbours(current).forEach(function (other) {
          if (other in level) return;
          if (count >= 30) { truncated = true; return; }
          level[other] = step * depth;
          count++;
          following.push(other);
        });
      });
      frontier = following;
    }
  }
  walk(1, 5, function (current) { return nodes[current].out.map(function (ref) { return ref.name; }).filter(function (other) { return !!nodes[other]; }); });
  walk(-1, 4, function (current) { return (incoming[current] || []).map(function (entry) { return entry.from; }); });

  var edges = [];
  var seen = Object.create(null);
  Object.keys(level).forEach(function (from) {
    nodes[from].out.forEach(function (ref) {
      if (!(ref.name in level)) return;
      var id = from + ">" + ref.name + ":" + ref.relation + ":" + (ref.slot || "") + ":" + (ref.actionIndex === null ? "" : ref.actionIndex);
      if (seen[id]) return;
      seen[id] = true;
      edges.push({ from: from, to: ref.name, relation: ref.relation, actionIndex: ref.actionIndex, slot: ref.slot });
    });
  });
  return { name: name, nodes: nodes, level: level, edges: edges, truncated: truncated, incoming: incoming };
}

// Why a link would not carry a run: the runtime starts a target only when it is enabled and listens to chain.
function chainBlockReason(node) {
  if (!node.enabled) return t("ui.chainBlockReason.disabled");
  if (node.events.indexOf("chain") < 0) return t("ui.chainBlockReason.notSetStartFrom");
  return "";
}

// The name of a trigger's failure or error list, from its key.
function slotWords(key) {
  var text = i18nLookup("registry.slot.trigger_" + key + ".label");
  return text === null ? fieldWords(key) : text;
}

// Where in the caller a link starts: one of its actions, or one in its failure or error list.
function chainLinkWords(link) {
  return link.slot ? t("ui.chain.inList", { index: link.actionIndex, list: slotWords(link.slot) }) : t("ui.flow.actionN", { index: link.actionIndex });
}

function chainEdgeLabel(edge) {
  if (edge.relation === "then") return t("ui.chain.then");
  return edge.slot ? slotWords(edge.slot) : chainLinkWords(edge);
}

// The whole story of a link, for its tooltip and for a screen reader.
function chainEdgeSentence(edge) {
  if (edge.relation === "then") return t("ui.chain.startsAfter", { from: edge.from });
  return t(edge.relation === "run_random" ? "ui.chain.startsAtRandom" : "ui.chain.startsAt", { step: chainLinkWords(edge), from: edge.from });
}

// Where the links run and where their labels sit. A link to the next column turns off once in the gap between them.
// Any other link would cross a card, so it goes around: between two cards of one column it bends out to their right, and
// one that returns to an earlier column or skips one runs in a lane of its own under the cards.
function chainRoutes(graph, pos, size) {
  var bottom = 0, right = 0, twins = Object.create(null), routes = [];
  var taken = Object.keys(pos).map(function (n) {
    bottom = Math.max(bottom, pos[n].y + size.H);
    right = Math.max(right, pos[n].x + size.W);
    return { left: pos[n].x, right: pos[n].x + size.W, top: pos[n].y, bottom: pos[n].y + size.H };
  });
  graph.edges.forEach(function (edge) {
    var pair = edge.from + ">" + edge.to;
    (twins[pair] = twins[pair] || []).push(edge);
  });
  // A way of level and upright stretches, its corners cut at 45° as in the logo.
  function cut(corners) {
    var way = [corners[0]];
    for (var i = 1; i < corners.length - 1; i++) {
      var before = corners[i - 1], here = corners[i], after = corners[i + 1], first = i === 1, last = i === corners.length - 2;
      var size = Math.min(12, chainLength(before, here) / (first ? 1 : 2), chainLength(here, after) / (last ? 1 : 2));
      way.push(towards(here, before, size), towards(here, after, size));
    }
    return way.concat([corners[corners.length - 1]]);
  }
  function chainLength(a, b) { return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]); }
  function towards(from, to, size) { var far = chainLength(from, to) || 1; return [0, 1].map(function (axis) { return from[axis] + (to[axis] - from[axis]) * size / far; }); }
  function along(way, k) {
    var long = way.slice(1).map(function (p, i) { return Math.hypot(p[0] - way[i][0], p[1] - way[i][1]); }), left = k * long.reduce(function (sum, one) { return sum + one; }, 0);
    for (var i = 0; i < long.length; i++) {
      if (left <= long[i] || i === long.length - 1) return [0, 1].map(function (axis) { return way[i][axis] + (way[i + 1][axis] - way[i][axis]) * (long[i] ? Math.min(1, left / long[i]) : 0); });
      left -= long[i];
    }
  }
  function draw(way) { return "M" + way.map(function (p) { return p.join(" "); }).join("L"); }
  // The cards of one column turn off at different places in the gap, so that two ways never run in one another.
  var turning = Object.create(null);
  graph.edges.forEach(function (edge) {
    if (graph.level[edge.to] - graph.level[edge.from] !== 1) return;
    var column = turning[graph.level[edge.from]] = turning[graph.level[edge.from]] || [];
    if (column.indexOf(edge.from) < 0) column.push(edge.from);
  });
  function turn(edge) { var column = turning[graph.level[edge.from]]; return column.length === 1 ? 24 : 20 + (size.GX - 44) * column.indexOf(edge.from) / (column.length - 1); }
  // The label sits halfway along its link, or on its last stretch, or a little before or after where another label or a card is in the way.
  function placeLabel(edge, pointAt, best) {
    var halfWidth = chainEdgeLabel(edge).length * 3.3 + 10, spot = null;
    [best].concat([0.5, 0.4, 0.6, 0.3, 0.7, 0.2, 0.8].map(pointAt)).filter(Boolean).some(function (at) {
      var box = { left: at[0] - halfWidth, right: at[0] + halfWidth, top: at[1] - 11, bottom: at[1] + 11 };
      var free = !taken.some(function (other) { return box.left < other.right && box.right > other.left && box.top < other.bottom && box.bottom > other.top; });
      if (free || !spot) spot = { x: at[0], y: at[1], box: box };
      return free;
    });
    taken.push(spot.box);
    right = Math.max(right, spot.box.right);
    return spot;
  }
  function add(edge, d, pointAt, best) { routes.push({ edge: edge, d: d, label: placeLabel(edge, pointAt, best) }); }
  function ends(edge) {
    var pair = twins[edge.from + ">" + edge.to];
    var shift = (pair.indexOf(edge) - (pair.length - 1) / 2) * 12; // two links between the same cards run side by side
    var own = edge.from === edge.to;
    return { x1: pos[edge.from].x + size.W, y1: pos[edge.from].y + size.H * (own ? 0.25 : 0.5) + shift, x2: pos[edge.to].x, y2: pos[edge.to].y + size.H * (own ? 0.75 : 0.5) + shift };
  }
  var lanes = [];
  graph.edges.forEach(function (edge) {
    var step = graph.level[edge.to] - graph.level[edge.from], at = ends(edge), c;
    if (step === 1) {
      c = [[at.x1, at.y1], [at.x1 + turn(edge), at.y1], [at.x1 + turn(edge), at.y2], [at.x2, at.y2]];
    } else if (step === 0) {
      var bend = 40 + 16 * Math.min(4, Math.round(Math.abs(at.y2 - at.y1) / (size.H + size.GY)));
      c = [[at.x1, at.y1], [at.x1 + bend, at.y1], [at.x1 + bend, at.y2], [at.x1, at.y2]];
      right = Math.max(right, at.x1 + bend);
    } else { lanes.push(edge); return; }
    c = cut(c);
    // to the next column: on the level stretch before the card, clear of the bend and of the ring
    add(edge, draw(c), function (k) { return along(c, k); }, step === 1 ? [(c[c.length - 2][0] + at.x2 - 10) / 2, at.y2] : null);
  });
  // The shortest way takes the lane nearest to the cards.
  function span(edge) { return Math.abs(pos[edge.from].x + size.W - pos[edge.to].x); }
  lanes.sort(function (a, b) { return span(a) - span(b); }).forEach(function (edge, index) {
    var at = ends(edge), low = bottom + 24 * (index + 1), out = at.x1 + 28, back = at.x2 - 28;
    add(edge, draw(cut([[at.x1, at.y1], [out, at.y1], [out, low], [back, low], [back, at.y2], [at.x2, at.y2]])),
      function (k) { return [at.x1 + (at.x2 - at.x1) * k, low]; });
  });
  return { list: routes, width: right, height: bottom + lanes.length * 24 };
}

function drawChainMap(host, name, nodes) {
  var graph = chainGraphFor(name, nodes);
  state.chainGraph = graph;
  host.textContent = "";
  renderFlow();
  renderDryRunCallers(state.detail);
  var section = el("section", { class: "chain-map", "aria-label": t("ui.drawChainMap.chainMap") });
  section.appendChild(el("h3", { text: t("ui.drawChainMap.chainMap") }));
  var linked = graph.edges.length > 0;
  section.appendChild(el("p", { class: "muted small chain-lead", text: (linked ? t("ui.drawChainMap.readLeftRightTriggers") : t("ui.drawChainMap.triggerNotLinkedAny")) }));
  if (!linked) { host.appendChild(section); return; }

  var levels = Object.keys(graph.level).map(function (n) { return graph.level[n]; });
  var minLevel = Math.min.apply(null, levels), maxLevel = Math.max.apply(null, levels);
  var W = 196, H = 54, GX = 136, GY = 16, PAD = 28;
  var columns = [];
  for (var lv = minLevel; lv <= maxLevel; lv++) {
    columns.push(Object.keys(graph.level).filter(function (n) { return graph.level[n] === lv; }).sort());
  }
  var tallest = Math.max.apply(null, columns.map(function (c) { return c.length; }));
  var bodyH = tallest * H + (tallest - 1) * GY;
  var pos = Object.create(null);
  columns.forEach(function (column, ci) {
    var colH = column.length * H + (column.length - 1) * GY;
    column.forEach(function (n, ri) {
      pos[n] = { x: PAD + ci * (W + GX), y: PAD + (bodyH - colH) / 2 + ri * (H + GY) };
    });
  });
  var routes = chainRoutes(graph, pos, { W: W, H: H, GX: GX, GY: GY });
  var width = Math.ceil(routes.width + PAD), height = Math.ceil(routes.height + PAD);

  var scroll = el("div", { class: "chain-scroll" });
  // Sizes and positions go through the style object: the page's Content-Security-Policy (style-src 'self') refuses a
  // style attribute, but allows setting properties one by one.
  function place(node, box) {
    Object.keys(box).forEach(function (side) { node.style[side] = box[side] + "px"; });
    return node;
  }
  var canvas = place(el("div", { class: "chain-canvas" }), { width: width, height: height });
  var NS = "http://www.w3.org/2000/svg";
  var svg = document.createElementNS(NS, "svg");
  svg.setAttribute("class", "chain-edges");
  svg.setAttribute("width", String(width));
  svg.setAttribute("height", String(height));
  svg.setAttribute("aria-hidden", "true");
  var defs = document.createElementNS(NS, "defs");
  // M21: the colours are the theme's (CSS variables in a style, since SVG attributes cannot read var())
  [["plain", "var(--chain-plain)"], ["live", "var(--wire)"], ["warn", "var(--warn)"]].forEach(function (kind) {
    var marker = document.createElementNS(NS, "marker");
    marker.setAttribute("id", "chain-arrow-" + kind[0]);
    marker.setAttribute("viewBox", "0 0 10 10");
    marker.setAttribute("refX", "10"); marker.setAttribute("refY", "5");
    marker.setAttribute("markerUnits", "userSpaceOnUse");
    marker.setAttribute("markerWidth", "10"); marker.setAttribute("markerHeight", "10");
    marker.setAttribute("orient", "auto-start-reverse");
    var tip = wirePart("circle", { cx: "5", cy: "5", r: "4", "stroke-width": "2" }); // it ends in a ring at the card it starts
    tip.style.fill = "var(--panel)"; tip.style.stroke = kind[1];
    marker.appendChild(tip);
    defs.appendChild(marker);
  });
  svg.appendChild(defs);
  canvas.appendChild(svg);

  var labels = [];
  var summary = el("ul", { class: "visually-hidden", "aria-label": t("ui.drawChainMap.linksBetweenTriggers") });
  routes.list.forEach(function (route) {
    var edge = route.edge;
    var reason = chainBlockReason(nodes[edge.to]);
    var touches = edge.from === name || edge.to === name;
    var kind = reason ? "warn" : (touches ? "live" : "plain");
    var path = document.createElementNS(NS, "path");
    path.setAttribute("d", route.d);
    path.setAttribute("fill", "none");
    path.style.stroke = { plain: "var(--chain-plain)", live: "var(--wire)", warn: "var(--warn)" }[kind];
    path.setAttribute("stroke-width", "2"); path.setAttribute("stroke-linejoin", "round");
    if (edge.relation !== "then" || reason) path.setAttribute("stroke-dasharray", "6 4");
    path.setAttribute("marker-end", "url(#chain-arrow-" + kind + ")");
    svg.appendChild(path);
    labels.push(place(el("span", {
      class: "chain-edge-label" + (reason ? " is-warn" : "") + (touches ? " is-live" : ""),
      title: chainEdgeSentence(edge) + (reason ? " " + t("ui.chain.willNotRun", { to: edge.to, reason: reason }) : ""),
      text: chainEdgeLabel(edge)
    }), { left: route.label.x, top: route.label.y }));
    summary.appendChild(el("li", { text: reason
      ? t("ui.chain.linkBlocked", { from: edge.from, to: edge.to, link: chainEdgeLabel(edge), reason: reason })
      : t("ui.chain.link", { from: edge.from, to: edge.to, link: chainEdgeLabel(edge) }) }));
  });

  Object.keys(pos).forEach(function (n) {
    var node = nodes[n];
    var current = n === name;
    var isRoot = graph.level[n] === minLevel && !current && !(graph.incoming[n] || []).length;
    var blocked = !current ? chainBlockReason(node) : "";
    var started = (graph.incoming[n] || []).length > 0;
    var button = el("button", {
      type: "button", class: "chain-node" + (current ? " is-current" : "") + (node.enabled ? "" : " is-off"),
      title: (node.file || n) + (node.events.length ? "\n" + t("ui.listItem.startsOn", { list: typeFullNames(node.events, "triggers") }) : ""),
      "aria-label": t(current ? "ui.chain.nodeCurrent" : "ui.chain.node", { name: n, state: node.enabled ? t("ui.state.enabled") : t("ui.state.disabled") })
        + (node.events.length ? t("ui.chain.startsOn", { events: typeNames(node.events) }) : "") + (current ? "" : t("ui.chain.openIt")),
      "aria-current": current ? "true" : null
    }, [
      el("span", { class: "chain-node-name", text: n }),
      el("span", { class: "chain-node-meta" }, [
        el("span", { class: "chain-dot " + (node.enabled ? "ok" : "off"), "aria-hidden": "true" }),
        el("span", { text: (node.events.length ? typeNames(node.events, " · ") : t("ui.drawChainMap.noEvent")) })
      ]),
      current ? el("span", { class: "chain-tag", text: t("ui.drawChainMap.trigger") })
        : (blocked && started ? el("span", { class: "chain-tag is-warn", title: t("ui.drawChainMap.linkIntoTriggerWill", { blocked: blocked }), text: t("ui.drawChainMap.wonTRun") })
        : (isRoot ? el("span", { class: "chain-tag is-root", text: t("ui.drawChainMap.startsChain") }) : null))
    ]);
    place(button, { left: pos[n].x, top: pos[n].y, width: W, height: H });
    if (!current) button.addEventListener("click", function () { navigateToDefinition("triggers", n); });
    canvas.appendChild(button);
  });
  labels.forEach(function (label) { canvas.appendChild(label); });
  scroll.appendChild(canvas);
  section.appendChild(scroll);
  section.appendChild(summary);
  // The legend draws each kind of line beside what it means; only the kinds on this map are listed.
  var legend = el("ul", { class: "chain-legend small muted", "aria-hidden": "true" });
  [["is-solid", t("ui.chain.legend.solid"), graph.edges.some(function (edge) { return edge.relation === "then"; })],
    ["is-dashed", t("ui.chain.legend.dashed"), graph.edges.some(function (edge) { return edge.relation !== "then"; })],
    ["is-warn", t("ui.chain.legend.warn"), graph.edges.some(function (edge) { return !!chainBlockReason(nodes[edge.to]); })]
  ].forEach(function (row) {
    if (row[2]) legend.appendChild(el("li", {}, [el("span", { class: "chain-legend-line " + row[0] }), el("span", { text: row[1] })]));
  });
  section.appendChild(legend);
  if (graph.truncated) section.appendChild(el("p", { class: "muted small", text: t("ui.drawChainMap.onlyClosestTriggersShown") }));
  host.appendChild(section);
  // Keep the open trigger in view when the map is wider than the page.
  var focus = canvas.querySelector(".is-current");
  if (focus && scroll.scrollWidth > scroll.clientWidth) scroll.scrollLeft = Math.max(0, pos[name].x - (scroll.clientWidth - W) / 2);
}

function renderChainMap() {
  var host = document.getElementById("chain-map-host");
  if (!host || state.kind !== "triggers" || !state.detail) return;
  var detail = state.detail;
  var sequence = state.detailSeq;
  var key = chainCacheKey(detail.name);
  var cache = state.chainCache;
  if (cache) {
    // Draw what is known at once (the open trigger is always fresh), then refresh the others only when they may have changed.
    cache.nodes[detail.name] = chainNodeOf(detail);
    drawChainMap(host, detail.name, cache.nodes);
    if (cache.key === key) return;
  } else {
    host.appendChild(el("p", { class: "muted small chain-loading", text: t("ui.renderChainMap.mappingHowTriggersConnect") }));
  }
  if (state.chainLoading === key) return;
  state.chainLoading = key;
  // Another trigger may have been opened meanwhile; its map waited for this load, so it is drawn now.
  function current() {
    if (sequence === state.detailSeq && host.isConnected) return true;
    renderChainMap();
    return false;
  }
  loadChainNodes(detail).then(function (nodes) {
    state.chainLoading = null;
    state.chainCache = { key: key, nodes: nodes };
    if (current()) drawChainMap(host, detail.name, nodes);
  }).catch(function () {
    state.chainLoading = null;
    if (current() && !state.chainCache) host.textContent = "";
  });
}
