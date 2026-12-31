"use strict";

// M43f: what a menu, a dialog or a sidebar is made of, between the fields of its action and its creator (screen-maker.js). What was
// written and is not changed is written again as it was; what the page does not know of stays with what it stood in.
var SCREEN_TYPES = { menu: 1, dialog: 1, sidebar: 1 }; // ids: looks only. Each is made on the game's screen
function isScreen(type) { return !!SCREEN_TYPES[type]; }

function screenText(value) { return value === undefined || value === null ? "" : Array.isArray(value) ? value.map(function (one) { return one === null ? "" : String(one); }).join("\n") : String(value); }
function screenLines(text) { return text.indexOf("\n") < 0 ? text : text.split("\n"); } // several are a list in the file
function screenNumber(text) { return /^-?\d+(\.\d+)?$/.test(String(text).trim()) ? Number(text) : text; }
function screenTrue(value) { return String(value).trim().toLowerCase() === "true"; }
function screenRest(raw, known) { var rest = {}; Object.keys(raw).forEach(function (key) { if (known.indexOf(key) < 0) rest[key] = raw[key]; }); return rest; }
function screenCopy(value) { return JSON.parse(JSON.stringify(value)); }

// ---- a menu: { title, rows, refresh, busy, wait, items: { slot: [item, …] }, odd: [entries that cannot be placed] }. Of the items in one
// slot the first whose conditions hold is shown.
var ITEM_KEYS = ["slot", "item", "amount", "name", "lines", "glint", "head", "model", "if", "click", "close", "actions"];
function menuItem(item, more) { return Object.assign({ item: item, amount: "1", name: "", lines: "", glint: false, head: "", model: "", only: null, click: "", close: true, actions: [], rest: {} }, more); }
function menuItemOf(raw) {
  return menuItem(Array.isArray(raw.item) ? raw.item.join(", ") : screenText(raw.item), {
    amount: raw.amount === undefined ? "1" : screenText(raw.amount), name: screenText(raw.name), lines: screenText(raw.lines), glint: screenTrue(raw.glint), head: screenText(raw.head), model: screenText(raw.model),
    only: raw["if"] === undefined ? null : raw["if"], click: raw.click === undefined || raw.click === "any" ? "" : String(raw.click), close: raw.close === undefined || raw.close === null || screenTrue(raw.close), actions: Array.isArray(raw.actions) ? raw.actions : [], rest: screenRest(raw, ITEM_KEYS)
  });
}
function menuEdge(slot, rows) { var r = Math.floor(slot / 9), c = slot % 9; return r === 0 || r === rows - 1 || c === 0 || c === 8; }
// The slots an entry names, counted from 0: { slots, fills: whether it only lies where nothing else does }, or null
function menuSlots(written, rows) {
  var slots = [], fills = false, all = Array.isArray(written) ? written : String(written === undefined || written === null ? "" : written).split(",");
  for (var i = 0; i < all.length; i++) {
    var word = String(all[i]).trim().toLowerCase(), span = /^(\d{1,3})(?:\s*(?:-|\.\.)\s*(\d{1,3}))?$/.exec(word), slot;
    if (word === "border" || word === "rest") {
      fills = true;
      for (slot = 0; slot < rows * 9; slot++) if (word === "rest" || menuEdge(slot, rows)) slots.push(slot);
    } else if (span && Number(span[1]) > 0 && Number(span[2] || span[1]) >= Number(span[1])) for (slot = Number(span[1]); slot <= Number(span[2] || span[1]); slot++) slots.push(slot - 1);
    else return null;
  }
  return { slots: slots.filter(function (one, at) { return slots.indexOf(one) === at; }), fills: fills };
}
function menuFrom(fields, pieces) {
  var rows = Math.max(1, Math.min(6, parseInt(fields.rows, 10) || 3)), menu = { title: screenText(fields.title), rows: rows, refresh: fields.refresh || "", busy: fields["if-busy"] === "skip" ? "skip" : "", wait: screenTrue(fields.wait), items: {}, odd: [] };
  var placed = (Array.isArray(pieces) ? pieces : []).map(function (raw) {
    var where = raw && typeof raw === "object" ? menuSlots(raw.slot, rows) : null;
    if (!where || !where.slots.length) menu.odd.push(raw);
    return where && Object.assign(where, { item: menuItemOf(raw) });
  }).filter(Boolean);
  [false, true].forEach(function (fills) {
    placed.forEach(function (one) {
      if (one.fills !== fills) return;
      one.slots.forEach(function (slot) {
        var there = menu.items[slot] = menu.items[slot] || [];
        if (!fills || !there.some(function (some) { return !some.only; })) there.push(screenCopy(one.item));
      });
    });
  });
  return menu;
}
// Numbers as somebody would write them: "1, 3, 10-17"; one alone is a number
function menuSpans(slots) {
  var parts = [];
  slots.slice().sort(function (a, b) { return a - b; }).forEach(function (slot) {
    var last = parts[parts.length - 1];
    if (last && last[1] === slot - 1) last[1] = slot; else parts.push([slot, slot]);
  });
  var words = parts.map(function (one) { return one[0] === one[1] ? String(one[0] + 1) : one[1] - one[0] === 1 ? (one[0] + 1) + ", " + (one[1] + 1) : (one[0] + 1) + "-" + (one[1] + 1); });
  return slots.length === 1 ? slots[0] + 1 : words.join(", ");
}
function menuItemRaw(slot, one) {
  var out = { slot: slot, item: one.item };
  if (one.amount && one.amount !== "1") out.amount = screenNumber(one.amount);
  if (one.name) out.name = one.name;
  if (one.lines) out.lines = screenLines(one.lines);
  if (one.glint) out.glint = true;
  if (one.head) out.head = one.head;
  if (one.model) out.model = screenNumber(one.model);
  if (one.only) out["if"] = one.only;
  if (one.click) out.click = one.click;
  if (!one.close) out.close = false;
  if (one.actions.length) out.actions = one.actions;
  return Object.assign(out, one.rest);
}
// Equal ones become one entry. The words "border" and "rest" are written where they say exactly that: they only fill what is free, so
// every other slot of theirs has to have something that is always there.
function menuItems(menu) {
  var most = menu.rows * 9, groups = [], byKey = {}, slots = Object.keys(menu.items).map(Number).filter(function (slot) { return menu.items[slot].length; }).sort(function (a, b) { return a - b; }), deepest = 0;
  slots.forEach(function (slot) { deepest = Math.max(deepest, menu.items[slot].length); });
  for (var level = 0; level < deepest; level++) slots.forEach(function (slot) {
    var one = menu.items[slot][level];
    if (!one) return;
    var key = JSON.stringify(one), last = !one.only && level === menu.items[slot].length - 1, at = (last ? "last" : level) + key;
    if (!byKey[at]) groups.push(byKey[at] = { one: one, slots: [], last: last, levels: {} });
    byKey[at].slots.push(slot); byKey[at].levels[slot] = level;
  });
  function always(slot, not) { return (menu.items[slot] || []).some(function (some, level) { return !some.only && not.every(function (group) { return group.levels[slot] !== level; }); }); }
  function fits(group, inside, not) {
    if (!group.last || group.slots.length < 4 || group.one.actions.length || group.slots.some(function (slot) { return slot >= most || !inside(slot); })) return false;
    for (var slot = 0; slot < most; slot++) if (inside(slot) && group.levels[slot] === undefined && !always(slot, not)) return false;
    return true;
  }
  var edge = groups.filter(function (group) { return fits(group, function (slot) { return menuEdge(slot, menu.rows); }, [group]); })[0];
  var rest = groups.filter(function (group) { return group !== edge && fits(group, function () { return true; }, [group]) && !(edge && group.slots.some(function (slot) { return menuEdge(slot, menu.rows); })); })[0];
  var out = [];
  groups.forEach(function (group) {
    if (group === edge || group === rest) return;
    if (!group.last || Object.keys(group.levels).every(function (slot) { return group.levels[slot] === 0; })) out.push(menuItemRaw(menuSpans(group.slots), group.one));
  });
  groups.forEach(function (group) { // what lies under others comes after them
    if (group !== edge && group !== rest && group.last && Object.keys(group.levels).some(function (slot) { return group.levels[slot] > 0; })) out.push(menuItemRaw(menuSpans(group.slots), group.one));
  });
  if (edge) out.push(menuItemRaw("border", edge.one));
  if (rest) out.push(menuItemRaw("rest", rest.one));
  return out.concat(menu.odd);
}

// ---- a dialog: { title, esc, parts: [{ kind, … }] }
var PART_KINDS = ["text", "field", "switch", "range", "choice", "button"];
var PART_KEYS = { text: [], button: ["tip", "actions"], field: ["label", "start", "long", "lines"], "switch": ["label", "on"], range: ["label", "from", "to", "step", "start"], choice: ["label", "options", "start"] }; // ids: looks only
function dialogPart(raw) {
  var kind = raw && typeof raw === "object" ? PART_KINDS.filter(function (one) { return raw[one] !== undefined; })[0] : null;
  if (!kind) return { kind: "odd", raw: raw };
  var part = { kind: kind, rest: screenRest(raw, PART_KEYS[kind].concat(kind)) };
  if (kind === "text") part.text = screenText(raw.text);
  else if (kind === "button") { part.label = screenText(raw.button); part.tip = screenText(raw.tip); part.actions = Array.isArray(raw.actions) ? raw.actions : []; }
  else {
    part.name = screenText(raw[kind]); part.label = screenText(raw.label);
    PART_KEYS[kind].forEach(function (key) { if (key !== "label" && key !== "options" && key !== "on") part[key] = screenText(raw[key]); });
    if (kind === "switch") part.on = screenTrue(raw.on);
    if (kind === "choice") part.options = raw.options && typeof raw.options === "object" && !Array.isArray(raw.options) ? Object.keys(raw.options).map(function (id) { return id + " = " + raw.options[id]; }).join("\n") : screenText(raw.options);
  }
  return part;
}
function dialogPartRaw(part) {
  if (part.kind === "odd") return part.raw;
  var out = {};
  if (part.kind === "text") out.text = screenLines(part.text);
  else if (part.kind === "button") { out.button = part.label; if (part.tip) out.tip = screenLines(part.tip); if (part.actions.length) out.actions = part.actions; }
  else {
    out[part.kind] = part.name;
    if (part.label) out.label = part.label;
    ["from", "to", "step", "start", "long", "lines"].forEach(function (key) { if (part[key]) out[key] = part.kind === "choice" || part.kind === "field" && key === "start" ? part[key] : screenNumber(part[key]); }); // ids: looks only
    if (part.on) out.on = true;
    if (part.kind === "choice") {
      var all = part.options.split("\n").filter(function (one) { return one.trim(); }), named = all.length && all.every(function (one) { return one.indexOf(" = ") > 0; });
      out.options = named ? {} : all;
      if (named) all.forEach(function (one) { var at = one.indexOf(" = "); out.options[one.slice(0, at).trim()] = one.slice(at + 3).trim(); });
    }
  }
  return Object.assign(out, part.rest);
}
function dialogNames(parts) { return parts.map(function (part) { return part.name; }).filter(Boolean); }
function dialogFreeName(parts, wish) { var used = dialogNames(parts).map(function (one) { return one.toLowerCase(); }), name = wish; for (var n = 2; used.indexOf(name.toLowerCase()) >= 0; n++) name = wish + n; return name; }
// A value that is called otherwise is called so in the buttons too
function dialogRename(parts, from, to) {
  if (!from || !to || from === to) return;
  parts.forEach(function (part) { if (part.actions) part.actions = JSON.parse(JSON.stringify(part.actions).split("%" + from + "%").join("%" + to + "%")); });
}

// ---- all three
function screenFrom(type, stored) { // stored: { fields, pieces }, as the page has the action
  var f = stored.fields || {}, pieces = stored.pieces || {};
  if (type === "menu") return menuFrom(f, pieces.items);
  if (type === "dialog") return { title: screenText(f.title), esc: f.esc === undefined || f.esc === "" || screenTrue(f.esc), parts: (Array.isArray(pieces.parts) ? pieces.parts : []).map(dialogPart) };
  return { title: screenText(f.title), lines: screenText(f.lines), refresh: f.refresh || "", duration: f.duration || "", busy: f["if-busy"] === "skip" ? "skip" : "", to: f.to || "" };
}
// The fields as they are sent. was: the action before, which keeps what was written there where that says the same
function screenFields(type, now, was) {
  var old = (was && was.fields) || {}, before = was ? screenFrom(type, was) : null, out = { title: now.title };
  function set(key, text, usual) { out[key] = before && old[key] !== undefined && String(old[key]).trim().toLowerCase() === (text || usual) ? old[key] : text; } // the usual one stays written where it was
  if (type === "menu") {
    set("rows", now.rows === 3 ? "" : String(now.rows), "3"); set("refresh", now.refresh, "1s"); set("if-busy", now.busy, "replace"); set("wait", now.wait ? "true" : "", "false");
    out.items = before && before.rows === now.rows && JSON.stringify([before.items, before.odd]) === JSON.stringify([now.items, now.odd]) ? was.pieces.items : menuItems(now);
  } else if (type === "dialog") {
    set("esc", now.esc ? "" : "false", "true");
    out.parts = now.parts.map(function (part, at) { var same = before && before.parts.findIndex(function (one) { return JSON.stringify(one) === JSON.stringify(part); }); return before && same >= 0 ? was.pieces.parts[same] : dialogPartRaw(part); });
  } else {
    out.lines = now.lines;
    set("refresh", now.refresh, "1s"); set("duration", now.duration, ""); set("if-busy", now.busy, "replace");
    if (now.to || old.to) out.to = now.to;
  }
  if (!was) Object.keys(out).forEach(function (key) { if (out[key] === "") delete out[key]; });
  return out;
}

// What is missing before it can be kept: a text's key and where to look, or null
function screenMissing(type, now) {
  if (!now.title.trim()) return ["ui.menu.missing.title", "whole"];
  if (type === "menu" && !Object.keys(now.items).some(function (slot) { return now.items[slot].length; }) && !now.odd.length) return ["ui.menu.missing.items", "item"];
  if (type === "dialog" && !now.parts.length) return ["ui.menu.missing.parts", "part"];
  for (var at = 0; type === "dialog" && at < now.parts.length; at++) if (now.parts[at].kind === "choice" && !now.parts[at].options.trim()) return ["ui.menu.missing.options", at];
  return null;
}
// In words, for its row in the list of actions
function screenSays(item) {
  var f = item.fields || {}, pieces = item.pieces || {}, title = animSay(screenText(f.title).split("\n")[0]).trim();
  var count = item.type === "menu" ? tn("ui.menu.count.items", (pieces.items || []).filter(function (one) { return one && one.actions; }).length) : item.type === "dialog" ? tn("ui.menu.count.buttons", (pieces.parts || []).filter(function (one) { return one && one.button !== undefined; }).length) : tn("ui.menu.count.lines", screenText(f.lines).split("\n").length); // ids: looks only
  return (title || "\u2026") + " (" + count + ")";
}
// The name of the item or button that an action's branch belongs to; one: { key, number }, as the row has it
function screenPieceName(item, one) {
  var piece = ((item.pieces || {})[one.key] || [])[one.number - 1] || {}, said = animSay(gwFill(screenText(piece.button !== undefined ? piece.button : piece.name))).trim();
  return said || (piece.item ? itemName(gwFirst(piece.item)) : String(one.number));
}
