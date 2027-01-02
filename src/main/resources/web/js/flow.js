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

// Opens the fold around a target, scrolls it to the middle of the view and flashes it once.
function flowJump(selector) {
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
    head.addEventListener("click", function () { slideBox(card, function () { stageSetOpen(root, body.hidden); }, { keep: function () { return [body]; } }); });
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
function flowActionChips(items) {
  var list = el("ol", { class: "flow-chips", "aria-label": t("ui.flowActionChips.actionsOrder") });
  var shown = items.slice(0, 6);
  shown.forEach(function (item, i) {
    var index = typeof item.index === "number" ? item.index : i;
    var chip = el("button", { type: "button", class: "flow-chip effect-" + cls(item.effect || "other"), "data-action-type": item.type, title: actionHover(item) }, [
      el("span", { class: "flow-chip-n", "aria-hidden": "true", text: String(index + 1) }),
      el("span", { class: "flow-chip-icon is-drawn", "aria-hidden": "true" }, [actIcon(actTypeIcon(item.type))]),
      el("span", { class: "flow-chip-text", text: flowShort((item.type === "animation" ? animText(item.fields) : (item.parts || []).length ? "" : item.line) || actionTypeWords(item.type), 26) })
    ]);
    chip.addEventListener("click", function () { flowJump("#action-block-" + (index + 1)); });
    list.appendChild(el("li", {}, [chip]));
  });
  if (items.length > shown.length) {
    var more = el("button", { type: "button", class: "flow-chip flow-more", text: t("ui.flowActionChips.more", { shown: (items.length - shown.length) }) });
    more.addEventListener("click", function () { flowJump("#action-editor"); });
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

// What it does, and how much follows when that fails.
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
    step.extras = flowActionChips(items);
    step.state = "set";
  }
  var after = slots.slice(1).filter(function (slot) { return (store.actions[slot.key] || []).length; }).map(function (slot) { return tx(slot.label) + ": " + tn("ui.count.action", store.actions[slot.key].length); });
  if (after.length) step.detail = [step.detail].concat(after).filter(Boolean).join(" · ");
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
  var callers = linkCallers(d.name);
  if (callers.length) {
    var callerLinks = el("ul", { class: "flow-links", "aria-label": i18nT("ui.flowTriggerStages.triggersStartOne") });
    var few = fewOf(callers); // the Links tab has them all
    callers.slice(0, few).forEach(function (one) {
      var link = el("button", {
        type: "button", class: "flow-chip flow-link", title: i18nT("ui.flowTriggerStages.open", { from: linkName(one.node) }),
        text: linkName(one.node) + " \u00B7 " + (one.edge.relation === "then" ? i18nT("ui.flow.afterActions") : chainLinkWords(one.edge))
      });
      link.addEventListener("click", function () { navigateToDefinition(one.node.kind, one.node.name); });
      callerLinks.appendChild(el("li", {}, [link]));
    });
    if (few < callers.length) callerLinks.appendChild(el("li", {}, [el("button", { type: "button", class: "flow-chip flow-link", text: i18nT("ui.plenty.all", { count: callers.length }), onclick: function () { showDetailTab("links", true); } })]));
    out.started = {
      title: callers.length === 1 ? linkName(callers[0].node) : i18nT("ui.flowTriggerStages.others", { count: callers.length }),
      detail: tn("ui.flowTriggerStages.startsOneSeeWhere", callers.length), state: "set", extras: callerLinks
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
      var made = stageEl("started", { noBody: true, jump: "#links-host", id: "stage-started" });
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
