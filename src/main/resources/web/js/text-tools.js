"use strict";

// M40c: the text tools above every field that holds a text players see (the server says which: "formatted"). They write the
// tags for someone who does not know them: for the words that are selected, or for the whole text. What they change is in
// text-format.js; here is how they look, and what they ask.

var TEXT_COLOURS = ["white", "gray", "dark_gray", "black", "red", "dark_red", "gold", "yellow", "green", "dark_green", "aqua", "dark_aqua", "blue", "dark_blue", "light_purple", "dark_purple"];
var TEXT_BLENDS = ["#ffd54a:#ff7a18", "#55ffff:#0088ff", "#7ee787:#1ee07e", "#ff6ec7:#8a5bff"];
var TEXT_STYLE_TOOLS = [["bold", "B"], ["italic", "I"], ["underlined", "U"], ["strikethrough", "S"]]; // the tag and its letter

function textStyleName(style) {
  return { bold: t("ui.text.bold"), italic: t("ui.text.italic"), underlined: t("ui.text.underline"), strikethrough: t("ui.text.strike") }[style];
}

// Going to a panel leaves the field, which would save it and could draw the form anew underneath. The field is saved when
// the panel is closed without a change, or when it is left the next time.
var textHeld = null;
window.addEventListener("change", function (event) {
  if (!textHeld || event.target !== textHeld.field) return;
  event.stopImmediatePropagation();
  textHeld.missed = true;
}, true);

// A field that was left is drawn anew once it is saved, and the words that were chosen in it are still the ones that a tool
// is for.
var textLeft = null; // {field: which one, text, a, b}
function textFieldKey(field) { return state.kind + "/" + state.selected + "#" + field.id; }

// Puts a changed text into a field as if it had been typed, so that the browser's own Undo takes it back.
function textApply(field, got) {
  var old = field.value, text = got.text, from = 0, end = 0;
  if (field.maxLength > 0 && text.length > field.maxLength) { toast(t("ui.text.tooLong", { max: field.maxLength }), "warn"); return; }
  field.focus({ preventScroll: true });
  if (text !== old) {
    while (from < old.length && old.charAt(from) === text.charAt(from)) from++;
    while (end < old.length - from && end < text.length - from && old.charAt(old.length - 1 - end) === text.charAt(text.length - 1 - end)) end++;
    var what = text.slice(from, text.length - end);
    field.setSelectionRange(from, old.length - end);
    if (what) document.execCommand("insertText", false, what); else document.execCommand("delete");
    if (field.value !== text) {
      field.value = text;
      field.dispatchEvent(new Event("input", { bubbles: true }));
    }
    if (textHeld) textHeld.edited = true;
  }
  field.setSelectionRange(got.a, got.b);
}

// Signs that every player's game can show, drawn as the game shows them: what they are called stands under ui.text.signs.
var TEXT_SIGNS = [["★", "star"], ["☆", "hollowStar"], ["✔", "tick"], ["✘", "cross"], ["❤", "heart"], ["♦", "diamond"], ["●", "dot"], ["■", "square"],
  ["⚔", "swords"], ["☠", "skull"], ["⛏", "pickaxe"], ["⚡", "lightning"], ["☀", "sun"], ["☽", "moon"], ["❄", "snow"], ["⚑", "flag"],
  ["⌛", "hourglass"], ["♪", "note"], ["✉", "letter"], ["⚠", "warning"], ["✦", "sparkle"], ["✿", "flower"], ["✈", "plane"], ["▶", "play"],
  ["«", "leftQuote"], ["»", "rightQuote"], ["←", "leftArrow"], ["→", "rightArrow"], ["•", "smallDot"], ["│", "line"], ["➜", "heavyArrow"], ["☁", "cloud"]];
function textSigns(pick) {
  var box = el("div", { class: "text-signs", role: "group", "aria-label": t("ui.text.sign") });
  TEXT_SIGNS.forEach(function (one, at) {
    var dpr = window.devicePixelRatio || 1, unit = Math.max(1, Math.round(2 * dpr)), canvas = el("canvas", { "aria-hidden": "true" }), pen = canvas.getContext("2d"), words = t("ui.text.signs." + one[1]), wide = GameScreen.wide(one[0]) - 1;
    canvas.width = canvas.height = 10 * unit; canvas.style.width = canvas.style.height = 10 * unit / dpr + "px";
    pen.scale(unit, unit);
    GameScreen.write(pen, [{ c: one[0], x: 0, color: "#ffffff" }], (9 - wide) >> 1, 1, 1);
    box.appendChild(el("button", { type: "button", class: "text-sign", title: words, "aria-label": words, "data-sign": one[0], tabindex: at ? "-1" : "0", onclick: function () { pick(one[0]); } }, [canvas]));
  });
  box.addEventListener("keydown", function (event) {
    var by = { ArrowRight: 1, ArrowLeft: -1, ArrowDown: 8, ArrowUp: -8 }[event.key], all = Array.prototype.slice.call(box.children), to = all[all.indexOf(document.activeElement) + by];
    if (!by) return;
    event.preventDefault(); event.stopPropagation();
    if (!to) return;
    document.activeElement.tabIndex = -1; to.tabIndex = 0; to.focus();
  });
  return box;
}

// place(): what the text can say about the run it belongs to: {player: whether there is one, own: [{id, typed}] in the order
// they are shown, run: whether a trigger's own values belong here}.
// plain: the field holds no text players see (a command, a value to store): only its placeholders are offered.
function textTools(field, place, plain) {
  if (field.disabled || field.readOnly) return null;
  var range = [0, 0], buttons = Object.create(null), untouched = true;
  function resume() {
    if (untouched && textLeft && textLeft.field === textFieldKey(field) && textLeft.text === field.value) field.setSelectionRange(textLeft.a, textLeft.b);
    untouched = false;
  }
  function remember() { range = [field.selectionStart, field.selectionEnd]; }
  function change(how) { textApply(field, how(field.value, range[0], range[1])); remember(); sync(); }
  function panel(button, label, content, focus) {
    if (popover && popover.anchor === button) { popover.close(true); return; }
    remember();
    var held = { field: field, missed: false, edited: false };
    openPopover(button, label, content, function () {
      if (textHeld === held) textHeld = null;
      if (held.missed && !held.edited && field.isConnected) field.dispatchEvent(new Event("change", { bubbles: true }));
    }, field);
    textHeld = held;
    if (focus) focus.focus({ preventScroll: true });
  }
  // a field that is left no longer shows what is chosen in it, so its panel says it
  function meant(a, b, family) {
    var words = textMeant(field.value, a, b, family), signs = Array.from(words);
    return words ? t("ui.text.forPart", { text: signs.length > 40 ? signs.slice(0, 39).join("").trim() + "\u2026" : words }) : t("ui.text.forWhole");
  }
  function aim() { return el("p", { class: "text-aim", text: meant(field.selectionStart, field.selectionEnd) }); }
  // what a panel chose: the change is made while the panel still holds the field, so the field is saved once
  function choose(how) { change(how); if (popover) popover.close(); }

  function tool(id, label, icon, press, menu, keys) {
    var hint = keys ? label + " (" + (/Mac|iPhone|iPad/.test(navigator.platform) ? "\u2318" : "Ctrl+") + keys + ")" : label;
    var button = el("button", {
      type: "button", class: "text-tool", "data-tool": id, title: menu ? null : hint, "aria-label": label, tabindex: "-1",
      "aria-haspopup": menu ? "dialog" : null, "aria-expanded": menu ? "false" : null, "aria-pressed": menu ? null : "false"
    }, [icon, menu ? el("span", { class: "text-tool-name", text: label }) : null]);
    button.addEventListener("mousedown", function (event) { event.preventDefault(); }); // the words stay selected
    button.addEventListener("click", function () { resume(); press(button); });
    buttons[id] = button;
    return button;
  }
  function letter(style, sign) { return el("span", { class: "text-letter is-" + style, "aria-hidden": "true", text: sign }); }
  function toggle(style) { change(function (text, a, b) { return textToggleStyle(text, a, b, style); }); }

  function colours(button) {
    var now = textColourOf(field.value, field.selectionStart, field.selectionEnd);
    function swatch(tag, name, wide) {
      var one = el("button", { type: "button", class: "text-swatch" + (wide ? " is-wide" : ""), title: name, "aria-label": name, "aria-pressed": String(now === tag), "data-colour": tag, onclick: function () { pick(tag); } });
      one.style.background = wide ? "linear-gradient(90deg, " + tag.split(":").slice(1).join(", ") + ")" : mcColourOf(tag);
      return one;
    }
    function pick(tag) { choose(function (text, a, b) { return textSetColour(text, a, b, tag); }); }
    var own = el("input", { type: "color", id: "text-own-colour", value: /^#/.test(now || "") ? now : "#2ccaf2" });
    var names = TEXT_COLOURS.map(function (id) { return swatch(id, i18nLookup("ui.text.colours." + id)); });
    panel(button, t("ui.text.colour"), [
      aim(),
      el("div", { class: "text-swatches", role: "group", "aria-label": t("ui.text.colour") }, names),
      el("strong", { id: "text-blends", text: t("ui.text.blends") }),
      el("div", { class: "text-blends", role: "group", "aria-labelledby": "text-blends" }, TEXT_BLENDS.map(function (blend, at) { return swatch("gradient:" + blend, t("ui.text.blend", { number: at + 1 }), true); })),
      el("div", { class: "text-row" }, [
        el("label", { for: "text-own-colour", text: t("ui.text.own") }), own,
        el("button", { type: "button", class: "link btn-sm", text: t("ui.text.use"), onclick: function () { pick(own.value); } }),
        el("button", { type: "button", class: "link btn-sm", text: t("ui.text.noColour"), onclick: function () { pick(null); } })
      ])
    ], names.filter(function (one) { return one.getAttribute("aria-pressed") === "true"; })[0] || names[0]);
  }

  function styles(button) {
    var now = textStylesOf(field.value, field.selectionStart, field.selectionEnd);
    var rows = TEXT_STYLE_TOOLS.map(function (style) {
      return el("button", { type: "button", class: "text-choice is-start", "aria-pressed": String(now[style[0]]), onclick: function () { choose(function (text, a, b) { return textToggleStyle(text, a, b, style[0]); }); } },
        [letter(style[0], style[1]), el("span", { text: textStyleName(style[0]) })]);
    });
    panel(button, t("ui.text.style"), [aim(), el("div", { class: "text-choices" }, rows)], rows[0]);
  }

  function links(button) {
    // [what the tag calls it, what a person reads, an example, what else there is to know]
    var kinds = [
      ["open_url", t("ui.text.openUrl"), "https://discord.gg/example", ""],
      ["run_command", t("ui.text.runCommand"), "/rules", t("ui.text.runCommandHint")],
      ["suggest_command", t("ui.text.suggestCommand"), "/msg ", t("ui.text.suggestCommandHint")],
      ["show_text", t("ui.text.showText"), t("ui.text.showTextExample"), t("ui.text.showTextHint")]
    ];
    var a = field.selectionStart, b = field.selectionEnd, stored = Object.create(null), typed = Object.create(null);
    ["click", "hover"].forEach(function (family) {
      var link = textLinkAt(field.value, a, b, family);
      if (link) stored[link.action] = link.value;
    });
    var kind = kinds.filter(function (one) { return stored[one[0]] !== undefined; })[0] || kinds[0];
    var value = el("input", { type: "text", id: "text-link-value", autocomplete: "off", spellcheck: "false", maxlength: "1000", "aria-describedby": "text-link-hint text-link-problem" });
    var what = aim(), hint = el("p", { id: "text-link-hint" }), problem = el("p", { id: "text-link-problem", class: "text-problem", role: "alert" });
    var add = el("button", { type: "button", class: "primary btn-sm", id: "text-link-add", onclick: take });
    var remove = el("button", { type: "button", class: "link btn-sm", id: "text-link-remove", text: t("ui.text.removeLink"), onclick: function () {
      choose(function (text) { return textSetLink(text, a, b, kind[0], ""); });
    } });
    var rows = kinds.map(function (one) {
      return el("button", { type: "button", role: "radio", class: "text-choice", "data-kind": one[0], text: one[1], onclick: function () { typed[kind[0]] = value.value; kind = one; show(); value.focus({ preventScroll: true }); } });
    });
    function show() {
      rows.forEach(function (row, at) { var on = kinds[at] === kind; row.setAttribute("aria-checked", String(on)); row.tabIndex = on ? 0 : -1; });
      var had = stored[kind[0]] !== undefined;
      value.value = typed[kind[0]] !== undefined ? typed[kind[0]] : had ? stored[kind[0]] : "";
      value.placeholder = kind[2];
      value.setAttribute("aria-label", kind[1]);
      what.textContent = meant(a, b, kind === kinds[3] ? "hover" : "click");
      hint.textContent = kind[3];
      problem.textContent = "";
      add.textContent = had ? t("ui.text.changeLink") : t("ui.text.addLink");
      remove.hidden = !had;
      if (popover) popover.place();
    }
    function wrong(words) { problem.textContent = words; value.focus({ preventScroll: true }); popover.place(); }
    function take() {
      var target = value.value.trim();
      if (!target) { value.focus({ preventScroll: true }); return; }
      if (kind === kinds[0]) {
        if (/^[a-z0-9-]+(\.[a-z0-9-]+)+([/?#:]|$)/i.test(target)) target = "https://" + target;
        if (!/^https?:\/\/[^\s/]+\S*$/i.test(target)) { wrong(t("ui.text.badUrl")); return; }
      }
      if (kind === kinds[1] && target.charAt(0) !== "/") target = "/" + target;
      if (kind === kinds[2]) target = value.value.trimStart(); // the space at its end is where they go on typing
      if (kind === kinds[3]) target = textCodesToTags(target);
      else {
        var filled = textKnownValue(target, place);
        if (filled) { wrong(t("ui.text.noValues", { value: filled })); return; }
      }
      choose(function (text) { return textSetLink(text, a, b, kind[0], target); });
    }
    value.addEventListener("keydown", function (event) { if (event.key === "Enter" && !event.isComposing) { event.preventDefault(); event.stopPropagation(); take(); } });
    var list = el("div", { class: "text-choices", role: "radiogroup", "aria-label": t("ui.text.linkWhat") }, rows);
    list.addEventListener("keydown", function (event) {
      var by = event.key === "ArrowDown" || event.key === "ArrowRight" ? 1 : event.key === "ArrowUp" || event.key === "ArrowLeft" ? -1 : 0;
      if (!by) return;
      event.preventDefault();
      var next = rows[(kinds.indexOf(kind) + by + rows.length) % rows.length];
      next.click();
      next.focus({ preventScroll: true });
    });
    loadReference().catch(function () { /* then a placeholder in an address is not noticed */ });
    show();
    panel(button, t("ui.text.link"), [what, list, value, hint, problem, el("div", { class: "text-row is-end" }, [remove, add])], value);
  }

  function inserts(button) {
    var find = el("input", { type: "search", id: "text-insert-find", placeholder: t("ui.text.find"), "aria-label": t("ui.text.find"), autocomplete: "off", maxlength: "40" });
    var list = el("div", { class: "text-values" }), groups = null;
    function rows() { return Array.prototype.slice.call(list.querySelectorAll(".text-choice")); }
    function draw() {
      var typed = foldText(find.value.trim());
      list.textContent = "";
      if (!typed && !plain) { list.appendChild(el("strong", { text: t("ui.text.sign") })); list.appendChild(textSigns(function (sign) { choose(function (text, a, b) { return textInsert(text, a, b, sign); }); })); }
      groups.forEach(function (group) {
        var found = group.values.filter(function (one) { return foldText(one.label + " " + one.token).indexOf(typed) >= 0; });
        if (!found.length) return;
        list.appendChild(el("strong", { text: group.name }));
        found.forEach(function (one) {
          list.appendChild(el("button", { type: "button", class: "text-choice", title: one.description, "data-value": one.id, onclick: function () { choose(function (text, a, b) { return textInsert(text, a, b, one.token); }); } }, [
            el("span", { class: "text-value" }, [el("span", { text: one.label }), el("code", { text: one.token })]), one.sample ? el("span", { class: "text-side", text: one.sample }) : null
          ]));
        });
      });
      if (!list.children.length) list.appendChild(el("p", { role: "status", text: t("ui.text.none") }));
    }
    function step(event) {
      var all = rows(), at = all.indexOf(document.activeElement);
      if (event.key === "Enter" && event.target === find) { event.preventDefault(); if (all[0]) all[0].click(); return; }
      if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
      event.preventDefault();
      var to = at + (event.key === "ArrowDown" ? 1 : -1);
      (to < 0 ? find : all[Math.min(to, all.length - 1)] || find).focus();
    }
    find.addEventListener("input", function () { if (groups) draw(); });
    find.addEventListener("keydown", step);
    list.addEventListener("keydown", step);
    loadReference().then(function (reference) {
      groups = textValues(reference, place());
      draw();
      if (popover) popover.place();
      if (window.matchMedia("(pointer: coarse)").matches && popover && popover.anchor === button && rows()[0]) rows()[0].focus({ preventScroll: true }); // a phone's keyboard would cover the list
    }).catch(function (error) { if (popover && popover.anchor === button) popover.close(); fail(error); });
    panel(button, t("ui.text.insert"), [find, list], find);
  }

  field.addEventListener("focus", function () { untouched = false; });
  field.addEventListener("blur", function () { textLeft = { field: textFieldKey(field), text: field.value, a: field.selectionStart, b: field.selectionEnd }; });
  if (plain) {
    var only = tool("insert", t("ui.text.insert"), explorerActionIcon("plus"), inserts, true);
    only.tabIndex = 0;
    return only;
  }

  var tools = el("div", { class: "text-tools", role: "toolbar", "aria-label": t("ui.text.bar") }, [
    tool("colour", t("ui.text.colour"), el("span", { class: "text-drop", "aria-hidden": "true" }), colours, true),
    tool("style", t("ui.text.style"), letter("bold", "B"), styles, true) // a phone has the four of them in one panel
  ].concat(TEXT_STYLE_TOOLS.map(function (style) {
    return tool(style[0], textStyleName(style[0]), letter(style[0], style[1]), function () { remember(); toggle(style[0]); }, false, style[0] === "strikethrough" ? null : style[1]);
  }), [
    tool("link", t("ui.text.link"), explorerActionIcon("chain"), links, true),
    tool("insert", t("ui.text.insert"), explorerActionIcon("plus"), inserts, true)
  ]));
  // one stop for Tab, the arrows go from tool to tool
  buttons.colour.tabIndex = 0;
  tools.addEventListener("focusin", function (event) {
    resume();
    sync(); Object.keys(buttons).forEach(function (id) { buttons[id].tabIndex = buttons[id] === event.target ? 0 : -1; }); });
  tools.addEventListener("keydown", function (event) {
    if (event.key !== "ArrowRight" && event.key !== "ArrowLeft") return;
    event.preventDefault();
    var seen = Object.keys(buttons).map(function (id) { return buttons[id]; }).filter(function (button) { return button.offsetParent; });
    seen[(seen.indexOf(event.target) + (event.key === "ArrowRight" ? 1 : -1) + seen.length) % seen.length].focus();
  });

  var note = el("div", { class: "text-codes" }, [
    el("span", { text: t("ui.text.codes") }),
    el("button", { type: "button", class: "link btn-sm", text: t("ui.text.convert"), onclick: function () {
      var text = textCodesToTags(field.value);
      textApply(field, { text: text, a: text.length, b: text.length });
      sync();
    } })
  ]);
  note.lastChild.addEventListener("mousedown", function (event) { event.preventDefault(); }); // or the field is saved, drawn anew, and has nothing to undo
  var root = el("div", { class: "text-bar" }, [tools, note]);
  function sync() {
    if (plain) return;
    var codes = textUsesCodes(field.value), now = codes ? {} : textStylesOf(field.value, field.selectionStart, field.selectionEnd);
    root.classList.toggle("has-codes", codes);
    TEXT_STYLE_TOOLS.forEach(function (style) { buttons[style[0]].setAttribute("aria-pressed", String(!!now[style[0]])); });
  }
  ["input", "select", "keyup", "mouseup", "focus"].forEach(function (name) { field.addEventListener(name, sync); });
  field.addEventListener("keydown", function (event) {
    if (!(event.ctrlKey || event.metaKey) || event.altKey || event.shiftKey || root.classList.contains("has-codes")) return;
    var style = TEXT_STYLE_TOOLS.filter(function (one) { return one[0] !== "strikethrough" && one[1].toLowerCase() === String(event.key).toLowerCase(); })[0];
    if (!style) return;
    event.preventDefault();
    remember();
    toggle(style[0]);
  });
  sync();
  return root;
}

// A field with what helps to fill it: the text tools above a text players see, "Insert" at the end of the line of any other
// whose placeholders are filled when it runs (the server says which is which).
function withTextTools(spec, field, place) {
  if (spec.formatted) return [textTools(field, place), field];
  return [spec.placeholders ? fillable(field, place) : field];
}
function fillable(field, place) {
  var insert = field.tagName === "SELECT" ? null : textTools(field, place, true);
  return insert ? el("div", { class: "fillable" }, [field, insert]) : field;
}

// ---- what can be inserted ------------------------------------------------------------------------------------------------

// The names of a command's parameters, as they stand in the command field right now.
function textTyped(id) {
  var line = document.getElementById(id), names = [];
  String(line ? line.value : "").replace(/\[([A-Za-z0-9_]+):[^\]]*\]/g, function (all, name) { names.push(name); return all; });
  return names.map(function (name) { return { id: name, typed: true }; });
}

// For the texts of a command's own form and of its actions, and for those of a trigger's action list.
function textPlaceHere(place) {
  if (tree.local && tree.local.values) { // inside an item of a menu or a button of a dialog: what the click or the fields give stands first
    var mine = tree, inside; tree = mine.local.outer;
    try { inside = textPlaceHere(tree.sendTo); } finally { tree = mine; }
    inside.own = mine.local.values.map(function (one) { return { id: one.id, typed: true, label: one.id === "click" ? t("ui.text.clicked") : "" }; }).concat(inside.own);
    return inside;
  }
  var slot = place && place.slot && slotOuter(place.slot), failed = slot && slot !== "actions" ? (((wiki.reference || {}).values) || []).filter(function (value) { return value.group === "failure"; }).map(function (value) { return { id: value.id }; }) : [];
  if (state.kind === "commands") {
    var row = place && place.part && treePart(place.part);
    return { player: true, own: failed.concat(row ? row.arguments.map(function (one) { return { id: one.name, typed: true }; }) : textTyped("field-command")) };
  }
  var trigger = (state.detail && state.detail.trigger) || {}, values = trigger.values || {}, reference = wiki.reference || {};
  var events = (trigger.events || referenceNameList(values.on)).map(function (id) { return (reference.events || []).filter(function (one) { return one.id === id; })[0]; }).filter(Boolean);
  var contexts = Object.create(null);
  events.forEach(function (event) { contexts[event.id] = event.context; });
  // what only one of several events fills (`some`) is empty when another one starts the trigger
  var some = [].concat.apply([], events.map(function (event) { return event.provides || []; }));
  var own = events.length ? (events[0].provides || []).filter(function (id) { return events.every(function (event) { return (event.provides || []).indexOf(id) >= 0; }); }) : [];
  if (slot && slot !== "actions") own = (reference.values || []).filter(function (value) { return value.group === "failure"; }).map(function (value) { return value.id; }).concat(own);
  return { player: triggerExecutionContext(Object.keys(contexts), trigger.scope || values.scope || "", contexts) === "player", own: own.map(function (id) { return { id: id }; }), some: some, run: true };
}

function textValues(reference, place) {
  var known = Object.create(null), groups = { own: [], player: [], network: [], more: [], run: [] };
  function entry(one, token) { return { id: one.id, token: token || "%" + one.id + "%", label: tx(one.label) || firstSentence(tx(one.description)) || one.id, sample: one.sample || "", description: tx(one.description) || "" }; }
  (reference.values || []).forEach(function (value) { known[value.id] = value; });
  place.own.forEach(function (own) {
    groups.own.push(own.typed ? { id: own.id, token: "%" + own.id + "%", label: own.label || t("ui.text.typed", { name: own.id }), sample: "", description: "" } : entry(known[own.id] || { id: own.id }));
  });
  var names = place.own.map(function (own) { return own.id; });
  (reference.placeholders || []).forEach(function (one) {
    // without its plugin a placeholder is empty; one about the player has nothing to say where there is none
    if (one.needsState || names.indexOf(one.id) >= 0 || (one.scope === "player" && !place.player)) return;
    var written = one.parameterised ? new RegExp("%" + one.id + ":[^%]+%").exec(one.example || "") : null;
    (groups[one.topic] || groups.more).push(entry(one, written ? written[0] : one.parameterised ? "%" + one.id + ":%" : null));
  });
  if (place.run) (reference.values || []).forEach(function (value) {
    if (value.group === "trigger" && names.indexOf(value.id) < 0 && (place.player || value.withoutPlayer)) groups.run.push(entry(value));
  });
  return [[t("ui.text.groupOwn"), groups.own], [t("ui.text.groupPlayer"), groups.player], [t("ui.text.groupNetwork"), groups.network], [t("ui.text.groupMore"), groups.more], [t("ui.text.groupRun"), groups.run]]
    .map(function (group) { return { name: group[0], values: group[1] }; });
}

// The first placeholder in a text that the server knows; %20 in an address is none.
function textKnownValue(text, place) {
  var reference = wiki.reference || {}, names = Object.create(null), found = null;
  place().own.concat(reference.placeholders || [], reference.values || []).forEach(function (one) { names[one.id] = true; });
  String(text).replace(/%([A-Za-z0-9_]+)(?::[A-Za-z0-9_.-]+)?(?=%)/g, function (all, name) { if (!found && names[name]) found = all + "%"; return all; });
  return found;
}
