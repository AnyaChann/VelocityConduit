"use strict";

// M43c: the parts of a command: the other ways to type it and its subcommands, at any depth, each a branch of the line with its own
// actions. A press on what is typed opens what the part takes, who may use it and its limits; each value is saved as it is chosen.

function partHasUsages(part) { return partUsages(part).length > 0; }
function partUsages(part) { return tree.parts.parts.filter(function (row) { return row.part.indexOf(part + "#") === 0 && row.part.indexOf("/", part.length) < 0; }); }
function partChildren(part) {
  var from = part ? part + "/" : "";
  return tree.parts.parts.filter(function (row) { return row.part.indexOf(from) === 0 && !/[\/#]/.test(row.part.slice(from.length)); });
}
function partAbove(part) { return part.indexOf("#") >= 0 ? part.slice(0, part.indexOf("#")) : part.indexOf("/") >= 0 ? part.slice(0, part.lastIndexOf("/")) : ""; }
function partNode(part) { return document.getElementById(partId(part)); }
function partId(part) { return part && !/[\/#]/.test(part) ? "sub-row-" + part : "way-" + (part ? partSlug(part) : "own"); }
function commandSlots() { return ((state.detail && state.detail.form && state.detail.form.actionSlots) || []).filter(function (slot) { return !slot.required; }); }
// The lists that follow a failure: of a trigger, or of a part of a command that can fail
function handlerSlots() { return state.kind === "commands" ? commandSlots() : ((state.detail && state.detail.trigger && state.detail.trigger.actionSlots) || []).filter(function (slot) { return !slot.required; }); }
function handlerHeld(part, slot) {
  if (state.kind !== "commands") return itemsAt({ part: "", slot: slot }).length > 0;
  var row = treePart(part);
  return !!row && !!row.handlers[slot];
}
function handlerId(part, slot) { return (part ? partId(part) : "way") + "-" + slot.replace(/_/g, "-"); }
function ownWay() { return !!(tree.parts && tree.parts.own && tree.parts.own.list); }
// Not every kind of command has something to do when its actions fail
function readsSlot(form, slot) { return form.fields.some(function (spec) { return spec.key === slot.key; }); }
// In how many ways it is typed that have actions of their own; 0 when there is nothing to tell apart
function waysCount() { var others = tree.of === treeKey() && tree.parts ? partUsages("").length : 0; return others && others + (ownWay() ? 1 : 0); }

// ---- the words of a head
// The line as a player types it, with what it takes in colour: /warp <place> [who]
function typedLine(row) {
  var line = String(row.line || ""), at = line.search(/ [<\[]/), args = row.arguments || lineArgs(line);
  return el("span", { class: "typed mono" }, [el("b", { text: at < 0 ? line : line.slice(0, at) })].concat(args.map(function (one) {
    return el("span", { class: "typed-arg", title: one.type ? one.name + ": " + argWords(one.type) : null, text: " " + (one.optional ? "[" : "<") + one.name + (one.optional ? "]" : ">") });
  })));
}
// what is known of them when only the line is: their names, and which may be left out
function lineArgs(line) { return (line.match(/<[^>]+>|\[[^\]]+\]/g) || []).map(function (one) { return { name: one.slice(1, -1), optional: one.charAt(0) === "[" }; }); }
function argWords(type) { return i18nLookup("ui.paramType." + type) || type; }
function partWords(row, alone) {
  return [typedLine(row), alone && !(row.arguments || []).length ? el("span", { class: "way-word", text: t("ui.way.alone") }) : null,
    row.type && !row.list ? el("span", { class: "way-word", title: typeFullName(row.type, "commands"), text: typeLabel(row.type, "commands") }) : null,
    row.enabled ? null : el("span", { class: "way-word is-off", text: t("ui.way.disabled") })].filter(Boolean);
}
function partChips(row, open) {
  var chips = [];
  function chip(icon, name, words, key) {
    chips.push(el(open ? "button" : "span", { type: open ? "button" : null, class: "act-chip" + (key === "permission" ? " is-key" : ""), title: name + (words === name ? "" : ": " + words), "aria-label": open ? name + ": " + words : null, onclick: open ? function () { open(key); } : null }, [actIcon(icon), el("span", { text: words })]));
  }
  if (row.permission) chip("key", fieldLabel("permission"), row.permission, "permission");
  if (row.conditions) chip("filter", fieldLabel("conditions"), t("ui.way.conditions"), "conditions");
  if ((row.aliases || []).length) chip("names", fieldLabel("aliases"), row.aliases.join(", "), "aliases");
  return chips.length ? el("span", { class: "act-chips" }, chips) : null;
}

// ---- the branches
function commandWays() {
  var row = tree.parts && tree.parts.own, usages = tree.parts ? partUsages("") : [], own = ownWay(), handlers = tree.parts ? partHandlers("") : [], place = { part: "", slot: "actions" };
  if (!usages.length) return (own ? actList(place) : []).concat(afterWays());
  var ways = own ? [wayNode({ id: partId(""), words: partWords(row, true), inside: itemsAt(place), body: actList(place) })] : [];
  return [el("div", { class: "ways is-main" }, ways.concat(usages.map(partWay), usageFoot(""), handlers, handlerFoot()))];
}
// What follows a failure of the whole, under its actions
function afterWays() {
  var ways = state.kind === "commands" && !tree.parts ? [] : partHandlers("").concat(handlerFoot() || []);
  return ways.length ? [el("div", { class: "ways is-main" }, ways)] : [];
}
// Where somebody wants to see every part, those that are not there yet stand in one line, each a word to press
function handlerFoot() {
  var slots = !shownParts().all ? [] : handlerSlots().filter(function (slot) { return (state.kind !== "commands" || readsSlot(state.detail.form, slot)) && !handlerHeld("", slot.key) && !tree.shown["|" + slot.key]; });
  return slots.length ? el("div", { class: "ways-foot" }, slots.map(function (slot) {
    var add = wayAdd(tx(slot.label), function () { showHandler("", slot.key); });
    add.title = partWhy(slot.key, slot.help);
    return add;
  })) : null;
}
function usageFoot(part) { return el("div", { class: "ways-foot" }, [wayAdd(t("ui.way.addUsage"), function () { addUsage(part); })]); }

function drawSubcommands() {
  var host = document.getElementById("nested-subcommands"), data = tree.parts, flow = flowStore();
  if (!host || !data) return;
  var odd = data.malformed.indexOf("") >= 0, rows = partChildren(""), stage = document.getElementById("sub-fold");
  flow.subs = rows.map(function (row) { return row.name; });
  flow.subsOdd = odd;
  host.textContent = "";
  host.appendChild(el("div", { class: "block-editor act-tree" }, [
    el("p", { id: "nested-subcommands-validation", class: "validation" }),
    odd ? el("p", { class: "muted", text: t("ui.subcommandEditor.subcommandsFileNotMapping") }) : el("div", { class: "ways is-main" }, rows.map(partWay).concat(subFoot("")))
  ]));
  if (stage && rows.length && stage.classList.contains("is-collapsed") && !(state.openFolds && "stage-subs" in state.openFolds)) stageShow(stage, true);
  var run = document.getElementById("stage-run"); // a command that does its own thing has nothing here until it can be typed in other ways, too
  if (run) run.classList.toggle("in-more", !commandHas(state.detail, "action_list") && !commandHas(state.detail, "step_list") && !partHasUsages("") && !partHandlers("").length);
  var fold = document.getElementById("preview-fold");
  if (fold) fold.hidden = !ownWay() && !data.parts.some(function (row) { return row.items.length > 0; });
}
function subFoot(part) {
  var host = el("div", { class: "ways-foot" });
  function start() {
    var input = el("input", { type: "text", id: "sub-name", class: "mono", maxlength: "64", autocomplete: "off", spellcheck: "false", placeholder: t("ui.way.subName"), "aria-label": t("ui.way.subName"), "data-no-recovery": "true" });
    function away() { host.textContent = ""; host.appendChild(add); add.focus({ preventScroll: true }); }
    function send() { var name = input.value.trim(); if (name) addSubcommand(part, name); else away(); }
    host.textContent = "";
    host.appendChild(el("div", { class: "way-new" }, [input, withIcon(button(t("ui.subcommandEditor.addSubcommand"), false, send, "primary btn-sm"), "plus"), button(t("ui.common.cancel"), false, away)]));
    input.addEventListener("input", function () { input.defaultValue = input.value; clearValidationForInput(input); });
    input.addEventListener("keydown", function (event) {
      if (event.isComposing) return;
      if (event.key === "Enter") { event.preventDefault(); send(); } else if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); away(); }
    });
    input.focus({ preventScroll: true });
  }
  var add = wayAdd(t("ui.subcommandEditor.addSubcommand"), start);
  host.appendChild(add);
  host._start = start;
  return host;
}

// What a part does: its own actions, what follows when they fail, its other ways to be typed and what stands below it
function partWay(row) {
  var part = row.part, usage = part.indexOf("#") >= 0, children = usage ? [] : partChildren(part), usages = usage ? [] : partUsages(part), place = { part: part, slot: "actions" };
  var odd = tree.parts.malformed.indexOf(part) >= 0, siblings = usage ? partUsages(partAbove(part)) : partChildren(partAbove(part)), at = siblings.indexOf(row);
  var ways = usages.map(partWay).concat(usages.length ? usageFoot(part) : [], children.map(partWay), children.length ? subFoot(part) : [], partHandlers(part));
  function send(op, delta) {
    if (usage) partChange("usages", { op: op, part: part, delta: delta }, usageMoved(part, op, delta));
    else partChange("subcommands", { op: op, part: partAbove(part), child: row.name, delta: delta }, op === "move" ? function () { focusWayTool(part, delta); } : null);
  }
  var node = wayNode({
    id: partId(part), part: part, words: partWords(row), label: t("ui.way.edit", { line: row.line }), inside: row.items, open: function () { togglePart(part); }, chips: partChips(row, function (key) { openPart(part, key); }),
    tools: rowTools(partId(part) + "-tools", t("ui.way.tools", { line: row.line }), [
      { icon: "up", label: t("ui.way.up", { line: row.line }), off: at === 0, run: function () { send("move", -1); } },
      { icon: "down", label: t("ui.way.down", { line: row.line }), off: at === siblings.length - 1, run: function () { send("move", 1); } },
      usage ? { icon: "copy", label: t("ui.way.copy", { line: row.line }), run: function () { send("copy"); } } : null,
      { icon: "trash", label: t("ui.way.remove", { line: row.line }), run: function () {
        if (!row.items.length && !ways.length) send("remove"); else confirmDraftRemoval(t("ui.way.removeTitle", { line: row.line }), function () { send("remove"); });
      } }
    ].filter(Boolean)),
    body: (row.list ? actList(place) : []).concat(odd ? el("p", { class: "muted", text: t("ui.subcommandEditor.subcommandsFileNotMapping") }) : null, ways.length ? el("div", { class: "ways" }, ways) : null)
  });
  if (row.type) node.setAttribute("data-command-type", row.type);
  if (row.foreign.length) node.querySelector(".way-open").appendChild(otherKeysFlag(row.foreign));
  if (!row.list && !ways.length) node.classList.add("is-plain"); // nothing hangs below it
  return node;
}

// "If it fails", "If it breaks": there when they hold something, or were asked for
function partHandlers(part) {
  return handlerSlots().filter(function (slot) { return handlerHeld(part, slot.key) || tree.shown[part + "|" + slot.key]; }).map(function (slot) {
    var place = { part: part, slot: slot.key }, items = itemsAt(place);
    return wayNode({
      id: handlerId(part, slot.key), words: [el("span", { class: "way-key", title: tx(slot.help) || "", text: tx(slot.label) })], inside: items, body: actList(place),
      tools: rowTools("way-tools-" + partSlug(part) + slot.key, tx(slot.label), [{ icon: "trash", label: t("ui.way.remove", { line: tx(slot.label) }), run: function () {
        delete tree.shown[part + "|" + slot.key];
        delete shownParts().ids[slot.key];
        if (!handlerHeld(part, slot.key)) { drawTree(); return; }
        confirmDraftRemoval(t("ui.way.removeTitle", { line: tx(slot.label) }), function () {
          if (tree.at && tree.at.place.part === part && slotOuter(tree.at.place.slot) === slot.key) closeAct();
          if (state.kind === "commands") savePart(part, slot.key, null, null, drawTree); else mutate({ op: "clear", slot: slot.key });
        });
      } }])
    });
  });
}
function showHandler(part, slot) {
  tree.shown[part + "|" + slot] = true;
  tree.opening = function () { var host = addHost({ part: part, slot: slot }); if (host) host.querySelector(".act-plus").click(); };
  drawTree();
}

// ---- changes to the parts themselves
// path: "usages" or "subcommands"; then: what happens on the page when it is done
function partChange(path, body, then) {
  if (!state.detail || state.busy) return;
  state.busy = true;
  setBusy(true);
  var name = state.detail.name, detailSeq = state.detailSeq, context = { definition: name, area: "Subcommands", validationHostId: "nested-subcommands-validation" };
  function isCurrent() { return detailSeq === state.detailSeq && state.kind === "commands" && state.selected === name && treeHere(); }
  if (!body.part) delete body.part;
  api("/api/commands/" + encodeURIComponent(name) + "/" + path, { method: "POST", body: body }).then(function (resp) {
    state.draft = resp.draft;
    if (isCurrent()) {
      var gone = body.op === "remove" ? (path === "usages" ? body.part : (body.part ? body.part + "/" : "") + body.child) : null;
      // the ways to type a command are counted: what is open in one of them would stand in another
      if (path === "usages" && body.op !== "add") { var of = partAbove(body.part) + "#"; closeWithin(function (part) { return part.indexOf(of) === 0; }); }
      else if (gone || body.op === "rename") { gone = gone || (body.part ? body.part + "/" : "") + body.child; closeWithin(function (part) { return part === gone || part.indexOf(gone + "/") === 0 || part.indexOf(gone + "#") === 0; }); }
      tree.parts = resp.parts;
      tree.opening = then || null;
      drawTree();
      showValidation(resp.validation, context);
    }
    renderDraftPanel();
    hideReview();
  }).catch(function (error) {
    if (isCurrent()) formError(error, context); else if (error && error.status === 401) fail(error);
  }).then(function () { state.busy = false; setBusy(false); });
}
function closeWithin(gone) {
  if (tree.at && gone(tree.at.place.part)) closeAct();
  if (tree.panel && gone(tree.panel.part)) closePart();
}
function focusWayTool(part, delta) {
  var node = partNode(part), buttons = node ? node.querySelectorAll(":scope > .way-head > .block-controls button") : [], at = delta < 0 ? 0 : 1;
  var target = buttons[at] && !buttons[at].disabled ? buttons[at] : buttons[1 - at];
  if (target) target.focus({ preventScroll: true });
}
function usageMoved(part, op, delta) {
  var at = Number(part.slice(part.indexOf("#") + 1)), of = partAbove(part);
  if (op === "move") return function () { focusWayTool(of + "#" + (at + delta), delta); };
  return op === "copy" ? function () { openPart(of + "#" + (at + 1)); } : null;
}
function addUsage(part) {
  var next = part + "#" + (partUsages(part).length + 1);
  if (part && !wayIsOpen(partId(part))) waySetOpen(partNode(part), true);
  partChange("usages", { op: "add", part: part, arguments: "" }, function () { openPart(next, "arguments"); });
}
function addSubcommand(part, name) {
  var made = (part ? part + "/" : "") + name.toLowerCase();
  partChange("subcommands", { op: "add", part: part, child: name, type: "sequence", fields: { command: name } }, function () {
    var node = partNode(made) || partNode((part ? part + "/" : "") + name), plus = node && node.querySelector(".act-plus");
    if (plus) { plus.focus({ preventScroll: true }); flash(node.querySelector(".way-head")); node.scrollIntoView({ block: "nearest", behavior: scrollBehavior() }); }
  });
}

// ---- what a part is set to, under its head
function togglePart(part) { if (tree.panel && tree.panel.part === part) closePart(true); else openPart(part); }
function closePart(back) {
  var panel = tree.panel, node = panel && partNode(panel.part);
  tree.panel = null;
  if (!panel) return;
  if (panel.node) slideOut(panel.node);
  if (!node) return;
  var head = node.querySelector(":scope > .way-head > .way-open");
  node.classList.remove("is-set-open");
  head.setAttribute("aria-expanded", "false");
  if (back) head.focus({ preventScroll: true });
  drawBranches();
}
function lodgePanel() {
  var node = partNode(tree.panel.part);
  if (!node) { tree.panel = null; return; }
  node.classList.add("is-set-open");
  node.querySelector(":scope > .way-head > .way-open").setAttribute("aria-expanded", "true");
  node.insertBefore(tree.panel.node, node.querySelector(":scope > .way-body"));
  drawBranches();
}
function openPart(part, key) {
  if (tree.panel && tree.panel.part === part && tree.panel.node) { if (key) tree.panel.show(key); return; }
  closePart();
  var panel = tree.panel = { part: part, node: null, form: null, shown: Object.create(null), more: false };
  api("/api/commands/" + encodeURIComponent(state.detail.name) + "/form?part=" + encodeURIComponent(part)).then(function (body) {
    if (tree.panel !== panel) return; // another one was opened meanwhile
    panel.form = body.form;
    drawPanel(panel);
    slideIn(panel.node);
    var node = partNode(part), first = panel.node.querySelector("input:not([type='checkbox']), textarea, .select-trigger");
    if (key) panel.show(key); else if (first) first.focus({ preventScroll: true });
    if (node) node.scrollIntoView({ block: "nearest", behavior: scrollBehavior() });
  }).catch(function (error) { if (tree.panel === panel) tree.panel = null; handle(error); });
}

// The first few are what most people want for a part; the rest is one step further
var PART_FIRST = ["permission", "conditions", "cooldown"]; // ids: looks only
function drawPanel(panel) {
  var part = panel.part, usage = part.indexOf("#") >= 0, form = panel.form, row = treePart(part), rows = el("div", { class: "field-inputs" }), links = el("div", { class: "act-more-links" }), waiting = [], controls = Object.create(null);
  var args = usage ? "arguments" : "command";
  function add(key, label, nodes, control, title, required) {
    rows.appendChild(el("label", { class: required ? "required" : null, for: control && control.id || null, title: title || key, text: label }));
    rows.appendChild(el("div", { class: "field-control" }, nodes));
    controls[key] = control;
  }
  if (!usage) {
    var name = el("input", { type: "text", id: "part-name", class: "mono", maxlength: "64", spellcheck: "false", autocomplete: "off", "data-no-recovery": "true" });
    name.value = name.defaultValue = row.name;
    name.addEventListener("input", function () { clearValidationForInput(name); });
    onCommit(name, function () { renamePart(part, name); });
    add("name", fieldLabel("name"), [name], name, null, true);
  }
  if (!usage || form.type && !commandHas({ form: form }, "action_list")) {
    var words = Object.create(null);
    (form.types || []).forEach(function (type) { words[type] = typeLabel(type, "commands"); });
    var type = nestedSelect("part-type", form.types || [], form.type, words);
    type.setAttribute("data-no-recovery", "true");
    type.addEventListener("change", function () { savePartType(part, type.value); });
    add("type", fieldLabel("type"), [type], type);
  }
  form.fields.forEach(function (spec) {
    if (spec.key === "type" || isListSpec(spec)) return;
    if (spec.key === args) { add(spec.key, t("ui.way.takes"), [argumentRows(part, spec, usage ? "" : row.name)], null, spec.key); return; }
    var tall = spec.kind === "CONDITION_TREE";
    var set = tall ? holdsValue(spec.tree) : holdsValue(spec.value) && !(spec.key === "enabled" && spec.value === "true"); // it is on unless it says otherwise
    if (!spec.required && !set && !panel.shown[spec.key]) { waiting.push(spec); return; }
    if (tall) { add(spec.key, fieldLabel(spec), [partConditions(part, form, spec)], null, spec.key); return; }
    var input = createFieldControl(spec, { id: "part-field-" + spec.key, type: "text", placeholder: fieldPlaceholder(spec), title: tx(spec.help) || "" }, spec.value || "");
    input.setAttribute("data-no-recovery", "true");
    input.addEventListener("input", function () { clearValidationForInput(input); });
    onCommit(input, function () { savePart(part, spec.key, input.value, input); });
    add(spec.key, fieldLabel(spec), orOwnWords(spec, input, withTextTools(spec, input, function () { return textPlaceHere({ part: part, slot: "actions" }); }).concat(fieldOffers(spec, input), fieldHint(spec))), input, null, spec.required);
    scheduleAutoGrow(input);
  });
  (form.inactiveFields || []).forEach(function (field) { // it stays in the file; this kind of command does not read it
    rows.appendChild(el("span", { class: "part-idle-name", title: field.key, text: fieldLabel(field.key) }));
    rows.appendChild(el("div", { class: "field-control part-idle" }, [el("span", { class: "mono", text: field.value || "" }), el("span", { class: "muted small", text: t("ui.way.idle") }), button(t("ui.stepEditor.remove"), false, function () {
      confirmDraftRemoval(t("ui.renderCommandForm.remove", { key: fieldLabel(field.key) }), function () { savePart(part, field.key, null, null, function () { openPartAgain(part); }); });
    }, "btn-sm")]));
  });

  function link(id, icon, text, title, run) { links.appendChild(el("button", { type: "button", class: "link act-more-link", "data-part-link": id, title: title || null, onclick: run }, [actIcon(icon), el("span", { text: text })])); }
  var first = waiting.filter(function (spec) { return PART_FIRST.indexOf(spec.key) >= 0 || !spec.common && spec.kind === "MULTILINE_TEXT"; }), rest = waiting.filter(function (spec) { return first.indexOf(spec) < 0; });
  function show(spec) { return function () { panel.show(spec.key); }; }
  var others = rest.map(function (spec) { return function () { link(spec.key, "plus", fieldLabel(spec), partWhy(spec.key, spec.help), show(spec)); }; })
    .concat(commandSlots().filter(function (slot) { return readsSlot(form, slot) && !row.handlers[slot.key] && !tree.shown[part + "|" + slot.key]; }).map(function (slot) { return function () { link(slot.key, "plus", tx(slot.label), tx(slot.help), function () { showHandler(part, slot.key); }); }; }));
  first.forEach(function (spec) { link(spec.key, "plus", fieldLabel(spec), partWhy(spec.key, spec.help), show(spec)); });
  if (commandHas({ form: form }, "full_form")) link("full", "list", t("ui.fullForm.offer"), t("ui.fullForm.why"), function () { offerFullForm(part); });
  if (!usage && !partHasUsages(part)) link("usages", "plus", t("ui.way.addUsage"), t("ui.optionWhy.usages"), function () { addUsage(part); });
  if (!usage && !partChildren(part).length) link("subcommand", "plus", t("ui.subcommandEditor.addSubcommand"), partWhy("subcommands", ""), function () { firstSubcommand(part); });
  if (panel.more) others.forEach(function (one) { one(); });
  else if (others.length) links.appendChild(el("button", { type: "button", class: "link act-more-link", "data-part-link": "more", onclick: function () { panel.more = true; drawPanel(panel); var next = panel.node.querySelectorAll(".act-more-link")[first.length]; if (next) next.focus({ preventScroll: true }); } }, [el("span", { text: t("ui.way.more", { count: others.length }) })]));

  var node = el("div", { class: "way-set", "data-part": part }, [rows, links, el("div", { class: "form-actions" }, [el("button", { type: "button", class: "link btn-sm way-done", text: t("ui.way.done"), onclick: function () { closePart(true); } })])]);
  if (panel.node) panel.node.remove();
  panel.node = node;
  panel.controls = controls;
  panel.show = function (key) { // a value that is not set comes out, ready to be filled in
    if (!form.fields.some(function (spec) { return spec.key === key; }) && !controls[key]) return;
    if (!(key in controls)) { panel.shown[key] = true; slideBox(function () { return panel.node.querySelector(".field-inputs"); }, function () { drawPanel(panel); }); }
    var place = key === args ? panel.node.querySelector(".use-args input, .use-args ~ .way-add, .use-plain") : key === "conditions" ? panel.node.querySelector(".trigger-condition-editor .select-trigger, .trigger-condition-editor input, .trigger-condition-actions .add-link") : panel.controls[key];
    if (key === args && !panel.node.querySelector(".use-arg, .use-plain")) panel.node.querySelector(".use-args ~ .way-add").click();
    else if (key === "conditions" && place && place.classList.contains("add-link")) place.click();
    else if (place) (document.getElementById(place.id + "-control") || place).focus({ preventScroll: true }); // a drop-down has a button of its own
  };
  lodgePanel();
  decorateSelects(node.querySelectorAll("select"));
}
function openPartAgain(part) { closePart(); openPart(part); }

// Enter in a line, or leaving the field, says that it is meant
function onCommit(control, save) {
  control.addEventListener("change", function () { save(); });
  if (control.tagName === "INPUT") control.addEventListener("keydown", function (event) {
    if (event.key !== "Enter" || event.isComposing || control.value === control.defaultValue) return;
    event.preventDefault();
    save();
  });
}
function firstSubcommand(part) {
  var node = partNode(part), body = node.querySelector(":scope > .way-body"), ways = body.querySelector(":scope > .ways");
  if (!ways) { ways = el("div", { class: "ways" }); body.appendChild(ways); }
  node.classList.remove("is-plain");
  waySetOpen(node, true);
  var foot = subFoot(part);
  ways.appendChild(foot);
  foot._start();
  drawBranches();
}

// The conditions of a part, edited as those of a trigger are
function partConditions(part, form, spec) {
  var key = "conditions-" + partSlug(part), values = {};
  values[key] = spec.tree || [];
  var editor = createTriggerConditionEditor({ values: values, conditionSchema: form.conditionSchema, fieldSpecs: [] }, key);
  if (!editor) return el("p", { class: "muted small", text: t("ui.subcommandEditor.keptAsStoredNot", { key: fieldLabel(spec) }) });
  editor._unsaved = function () { return null; };
  editor.classList.add("is-inner");
  editor._onCommit = function () { savePart(part, spec.key, editor._conditionValue || [], null, function () { if (editor._isStored) editor._isStored(editor._conditionValue || []); }); };
  return editor;
}

// ---- saving: one after another, so the last thing chosen is the last one written. value null: the field goes
function savePart(part, field, value, control, then) {
  if (control && control.value === controlBaseline(control)) return;
  partPost(part, "field", value === null ? { field: field, clear: true } : { field: field, value: value }, field, function () { if (control) noteStored(control, value); if (then) then(); });
}
function savePartType(part, type) {
  var fields = {};
  tree.panel.form.fields.forEach(function (spec) { if (spec.common && holdsValue(spec.value) && !isListSpec(spec) && spec.kind !== "CONDITION_TREE") fields[spec.key] = spec.value; });
  partPost(part, "form", { type: type, fields: fields }, "type", function (resp) { // other fields, and another way to do something
    if (tree.panel && tree.panel.part === part) { tree.panel.form = resp.form; drawTree(); drawPanel(tree.panel); }
    var select = document.querySelector("#part-type-control") || document.getElementById("part-type");
    if (select) select.focus({ preventScroll: true });
  });
}
function partPost(part, path, body, field, then) {
  var name = state.detail.name, detailSeq = state.detailSeq, mine = tree, context = { definition: name, area: "Subcommands", part: part, field: field };
  function isCurrent() { return tree === mine && detailSeq === state.detailSeq && treeHere(); }
  mine.saving = mine.saving.then(function () {
    return api("/api/commands/" + encodeURIComponent(name) + "/" + path, { method: "POST", body: Object.assign({ part: part }, body) });
  }).then(function (resp) {
    state.draft = resp.draft;
    if (isCurrent()) {
      tree.parts = resp.parts;
      if (tree.panel && tree.panel.part === part && resp.form) tree.panel.form = resp.form;
      drawHeads();
      if (then) then(resp);
      drawActionPreview();
      renderFlow();
      showValidation(resp.validation, context);
    }
    renderDraftPanel();
    hideReview();
  }).catch(function (error) { if (isCurrent()) formError(error, context); else if (error && error.status === 401) fail(error); });
  return mine.saving;
}
// What the heads say, without drawing what hangs below them again
function drawHeads() {
  Array.prototype.forEach.call(document.querySelectorAll("#stages .way[data-part]"), function (node) {
    var row = treePart(node.getAttribute("data-part")), head = node.querySelector(":scope > .way-head"), open = head.querySelector(":scope > .way-open"), chips = head.querySelector(":scope > .act-chips");
    if (!row) return;
    var next = partChips(row, function (key) { openPart(row.part, key); });
    open.textContent = "";
    partWords(row).concat(row.foreign.length ? otherKeysFlag(row.foreign) : []).forEach(function (word) { open.appendChild(word); });
    if (chips) chips.remove();
    if (next) head.insertBefore(next, head.querySelector(":scope > .way-mini").nextSibling);
  });
  drawBranches();
}
function renamePart(part, control) {
  var to = control.value.trim(), above = partAbove(part), from = part.slice(above ? above.length + 1 : 0);
  if (!to || to === from) { control.value = control.defaultValue; syncUnsavedInputMarker(control); return; }
  tree.saving.then(function () {
    partChange("subcommands", { op: "rename", part: above, child: from, to: to }, function () { openPart((above ? above + "/" : "") + to); });
  });
}

// What a player reads when something is missing: nothing of its own, how the command is typed, or words. A choice stands above the text.
function orOwnWords(spec, input, nodes) {
  if (spec.key !== "missing") return nodes;
  var shows = /^\s*true\s*$/i, box = el("div", { class: "own-words" }, nodes), how = shows.test(input.value) ? "usage" : input.value.trim() && !/^\s*false\s*$/i.test(input.value) ? "words" : "game";
  var words = { game: t("ui.missing.game"), usage: t("ui.missing.usage"), words: t("ui.missing.words") }, select = nestedSelect("how-" + input.id, ["game", "usage", "words"], how, words);
  select.setAttribute("data-no-recovery", "true");
  select.setAttribute("aria-label", fieldLabel(spec));
  box.hidden = how !== "words";
  select.addEventListener("change", function () {
    box.hidden = select.value !== "words";
    input.value = select.value === "usage" ? "true" : "";
    setControlBaseline(select, select.value);
    input.dispatchEvent(new Event("input", { bubbles: true }));
    if (box.hidden) input.dispatchEvent(new Event("change", { bubbles: true })); else input.focus({ preventScroll: true });
  });
  return [select, box];
}

// ---- what is typed after the name: one row for each argument
var ARG_SHAPE = /\[([^\[\]:?]+)(\?)?:([a-z_]+)(?:\(([^()]*)\))?(\?)?(?:=([^\[\]]*))?\]/g;
function argsOf(text) {
  var args = [], left = String(text || "").replace(ARG_SHAPE, function (whole, name, early, type, more, free, value) {
    args.push({ name: name.trim(), type: type, more: more || "", free: !!(early || free || value), value: value || "" });
    return "";
  });
  return left.trim() ? null : args; // something else stands there: that is edited as it is written
}
function argsText(args) {
  return args.filter(function (one) { return one.name && !(one.type === "choice" && !one.more.trim()); }).map(function (one) {
    var more = argTakes(one.type) && one.more.trim() ? "(" + one.more.trim().replace(/\s*,\s*/g, ",").replace(/,$/, "") + ")" : "", value = one.free && one.value.trim();
    return "[" + one.name + ":" + one.type + more + (value ? "=" + value : one.free ? "?" : "") + "]";
  }).join(" ");
}
var ARG_TYPES = ["string", "greedy_string", "word", "player", "known_player", "server", "number", "decimal", "duration", "yes_no", "choice"];
function argTypes(now) {
  var types = tree.parts && tree.parts.argumentTypes || ARG_TYPES;
  return types.indexOf(now) < 0 ? [now].concat(types) : types;
}
function argTakes(type) { return type === "choice" ? "values" : type === "number" || type === "decimal" ? "range" : null; }
function argName(text) { return foldText(text).trim().replace(/[\s-]+/g, "_").replace(/[^a-z0-9_]/g, ""); }

// before: the name that stands in front of them in the file (a subcommand's own); empty for a usage
// save(text): what is done with it then; by itself it goes into the draft
function argumentRows(part, spec, before, saved) {
  var written = String(spec.value || ""), from = before && written.indexOf("[") >= 0 ? written.indexOf("[") : before ? written.length : 0, head = written.slice(0, from).trim() || before, args = argsOf(written.slice(from));
  function save(text) { text = before ? (head + " " + text).trim() : text; if (saved) saved(text); else savePart(part, spec.key, text); }
  if (!args && saved) return null; // the text itself stands above it
  if (!args) {
    var plain = el("input", { type: "text", id: "part-field-" + spec.key, class: "mono use-plain", spellcheck: "false", autocomplete: "off", "data-no-recovery": "true" });
    plain.value = plain.defaultValue = written;
    onCommit(plain, function () { savePart(part, spec.key, plain.value, plain); });
    return plain;
  }
  var rows = el("div", { class: "use-args" }), stored = argsText(args);
  function keep() { var now = argsText(args); if (now !== stored) { stored = now; save(now); } }
  function input(arg, key, label, look, clean) {
    var field = el("input", { type: "text", class: look, "aria-label": label, placeholder: label, maxlength: "300", spellcheck: "false", autocomplete: "off", "data-no-recovery": "true" });
    field.value = field.defaultValue = arg[key];
    field.addEventListener("input", function () { arg[key] = clean ? clean(field.value) : field.value; });
    onCommit(field, function () { if (clean) field.value = arg[key]; field.defaultValue = field.value; syncUnsavedInputMarker(field); keep(); });
    return field;
  }
  function draw(at) {
    rows.textContent = "";
    args.forEach(function (arg, i) {
      var types = argTypes(arg.type), select = el("select", { id: (saved ? "command-type-" : "use-type-") + i, "aria-label": t("ui.way.argType"), "data-no-recovery": "true" }, types.map(function (type) { return el("option", { value: type, text: capitalFirst(argWords(type)) }); })), takes = argTakes(arg.type);
      setControlBaseline(select, arg.type);
      select.addEventListener("change", function () { arg.type = select.value; arg.more = ""; draw(i); keep(); if (argTakes(arg.type)) rows.children[i].querySelector(".use-more").focus({ preventScroll: true }); });
      var free = el("input", { type: "checkbox", "data-no-recovery": "true" });
      free.checked = free.defaultChecked = arg.free;
      free.addEventListener("change", function () { arg.free = free.checked; free.defaultChecked = arg.free; draw(); keep(); rows.children[i].querySelector("input[type='checkbox']").focus({ preventScroll: true }); });
      rows.appendChild(el("div", { class: "use-arg" + (takes ? " has-more" : "") + (arg.free ? " has-value" : "") }, [
        input(arg, "name", t("ui.way.argName"), "use-name mono", argName), el("span", { class: "use-type" }, [select]),
        takes ? input(arg, "more", t(takes === "values" ? "ui.way.argValues" : "ui.way.argRange"), "use-more mono") : null,
        el("label", { class: "use-free" }, [free, el("span", { text: t("ui.way.argOptional") })]),
        arg.free ? input(arg, "value", t("ui.way.argDefault"), "use-value mono") : null,
        el("button", { type: "button", class: "icon-btn link act-off", title: t("ui.way.argRemove"), "aria-label": t("ui.way.argRemove"), onclick: function () { args.splice(i, 1); draw(); keep(); add.focus({ preventScroll: true }); } }, [actIcon("close")])
      ]));
    });
    decorateSelects(rows.querySelectorAll("select"));
    if (at !== undefined && rows.children[at]) rows.children[at].querySelector("input").focus({ preventScroll: true });
    if (!saved) drawBranches();
  }
  var add = wayAdd(t("ui.way.argAdd"), function () { args.push({ name: "", type: "word", more: "", free: false, value: "" }); draw(args.length - 1); });
  draw();
  return el("div", { class: "use-set" }, [rows, add]);
}

// ---- the same where the page only tells of it: the preview, and a definition that cannot be changed here
function commandPreview() {
  var rows = [], own = tree.parts && tree.parts.own, info = tree.alist && tree.alist.typeInfo;
  if (ownWay()) rows.push({ row: own, items: tree.alist.items || [] });
  (tree.parts ? tree.parts.parts : []).forEach(function (row) { if (row.items.length) rows.push({ row: row, items: row.items }); });
  if (rows.length < 2) return actionPreviewFromList(rows.length ? { items: rows[0].items, typeInfo: info } : tree.alist);
  // what stands above the steps speaks of all of them
  var wrap = actionPreviewFromList({ items: rows.reduce(function (all, one) { return all.concat(one.items); }, []), typeInfo: info });
  Array.prototype.forEach.call(wrap.querySelectorAll(":scope > .preview-sim-steps, :scope > .preview-sim-all"), function (node) { node.remove(); });
  rows.forEach(function (one) {
    var steps = one.items.length ? actionPreviewFromList({ items: one.items, typeInfo: info }) : null;
    wrap.appendChild(el("div", { class: "sim-way" }, [el("p", { class: "sim-way-words" }, [typedLine(one.row)])].concat(steps ? Array.prototype.slice.call(steps.querySelectorAll(":scope > .preview-sim-steps, :scope > .preview-sim-all")) : el("p", { class: "muted small", text: t("ui.way.nothing") }))));
  });
  return wrap;
}

function loadStillParts(host) {
  var name = state.detail.name, detailSeq = state.detailSeq;
  apiOrPrefetched("/api/commands/" + encodeURIComponent(name) + "/parts").then(function (body) {
    if (detailSeq !== state.detailSeq || state.selected !== name || !body.parts) return;
    tree = freshTree(treeKey());
    tree.parts = body.parts;
    var rows = body.parts.parts;
    host.textContent = "";
    function follows(row) {
      return commandSlots().filter(function (slot) { return (row.handlers[slot.key] || []).length; }).map(function (slot) { return [el("p", { class: "read-way-words" }, [el("span", { class: "way-key", text: tx(slot.label) })]), actionRowsStill(row.handlers[slot.key])]; });
    }
    if (body.parts.own) follows(body.parts.own).forEach(function (lists) { host.appendChild(el("div", { class: "read-way" }, lists)); });
    if (!rows.length) return;
    host.appendChild(el("h3", { text: t("ui.actions.heading", { label: t("ui.way.others"), count: rows.length }) }));
    rows.forEach(function (row) {
      var lists = [el("p", { class: "read-way-words" }, partWords(row).concat(partChips(row) || []))];
      if (row.items.length) lists.push(actionRowsStill(row.items));
      follows(row).forEach(function (more) { lists = lists.concat(more); });
      host.appendChild(el("div", { class: "read-way" }, lists));
    });
  }).catch(function (error) { if (detailSeq === state.detailSeq) handle(error); });
}
