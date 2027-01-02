"use strict";

// M43f: menus, dialogs and the sidebar are made on the game's screen. On the left the window as a player sees it: a press on a slot or a
// part opens its settings on the right; under it what can be laid there. One frame for the three, that of the animation creator. What a
// menu is made of and how it is written is in screen-model.js, how it is drawn in game-windows.js.
var screenMakers = []; // those that are open, one over the other: { changed(): whether closing it would lose something }
var MENU_SHELF = "gray_stained_glass_pane black_stained_glass_pane compass player_head book paper clock nether_star ender_pearl emerald diamond_sword grass_block red_bed chest oak_door name_tag filled_map bell experience_bottle golden_apple barrier arrow".split(" ");
var MENU_FILLER = "gray_stained_glass_pane";
function menuIsFiller(one) { return !!one && !one.name.trim() && !one.lines && !one.actions.length; }

// Opens the creator for the action at a place of the list, or for one more after the last (at: null). focus: the item or part, from 1
function screenOpen(type, items, at, place, focus) {
  var carried = captureActionFormForRedraw(); // what is being written elsewhere is there again afterwards
  if (tree.at) closeAct();
  place = place || mainPlace(); tree.sendTo = place;
  var stored = at === null || items[at].type !== type ? null : { fields: items[at].fields || {}, pieces: items[at].pieces || {} }, alone = placeAlone(place);
  loadLiveFacts().then(function (facts) {
    openScreen(type, stored, {
      editing: at !== null, focus: focus, alone: alone, servers: (facts.servers || []).map(function (one) { return typeof one === "string" ? one : one.name; }).filter(Boolean),
      closed: function () { restoreActionForm(carried); },
      done: function (fields, asker) { mutate({ op: at === null ? "add" : "edit", part: place.part, slot: place.slot, index: at === null ? undefined : at, type: type, fields: fields }, asker); }
    });
  });
}

function openScreen(kind, stored, how) {
  var isMenu = kind === "menu", isDialog = kind === "dialog", m = {}, past = [], future = [], mark = "", marked = "", began = "", saved = false; // ids: looks only
  var tab, chosen = null, level = 0, hover = null, brush = "", trying = false, asked = "", places = [], screen = null, loose = null, up = 0, rest = 0;
  animationFields(m);
  var starts = screenStarts(kind, how.servers), now = stored ? screenFrom(kind, stored) : screenCopy(starts[0][1]);
  if (!stored && how.alone && kind === "sidebar") now.to = "everyone"; // ids: looks only
  var first = isMenu ? "menu" : isDialog ? "whole" : "lines";
  tab = stored ? first : "starts";
  if (how.focus) {
    if (isDialog) { chosen = how.focus - 1; tab = "part"; }
    else { var where = menuSlots(((stored.pieces.items || [])[how.focus - 1] || {}).slot, now.rows); if (where && where.slots.length) { chosen = where.slots[0]; tab = "press"; level = Math.max(0, now.items[chosen].findIndex(function (one) { return JSON.stringify(one) === JSON.stringify(menuItemOf(stored.pieces.items[how.focus - 1])); })); } }
  } else if (stored && isDialog && now.parts.length) { chosen = 0; tab = "part"; }

  var ui = presetFrame("mm-overlay" + screenMakers.length, function () {
    leaveActs(); document.removeEventListener("keydown", keys); phone.removeEventListener("change", seats);
    if (screen) screen.stop();
    if (live) stopLive();
    screenMakers.splice(screenMakers.indexOf(me), 1);
    if (how.closed) how.closed();
    if (tree.late && !tree.local) { tree.late = false; loadActions(); }
  }, function () { return asksFirst(function () { ui.close(); }); });
  function asksFirst(go) { // whether there is something to lose, and it is asked about
    if (!me.changed()) return false;
    showConfirmDialog({ title: t(how.editing ? "ui.menu.discard.edited" : "ui.menu.discard.new"), message: t("ui.animation.discard.message"), confirmLabel: t("ui.animation.discard.yes"), cancelLabel: t("ui.animation.discard.no"), danger: true, onConfirm: go });
    return true;
  }
  function leave(go) { function out() { ui.close(); go(); } if (!asksFirst(out)) out(); }
  var me = { changed: function () { return !saved && mark !== began; } };
  screenMakers.push(me);
  ui.dialog.parentNode.classList.add("anim-frame");
  ui.dialog.classList.add("anim-dialog", "anim-maker", "mm-maker", "mm-" + kind);

  // ---- the head
  function tool(id, icon, words, act) { return el("button", { type: "button", id: "mm-" + id, class: "link icon-btn", "aria-label": words, title: words, onclick: act }, [SCREEN_SHAPES[icon] ? screenShape(icon) : explorerActionIcon(icon)]); }
  var undo = tool("undo", "undo", t("ui.animation.undo"), function () { step(past, future); }), redo = tool("redo", "redo", t("ui.animation.redo"), function () { step(future, past); });
  var samples = el("button", { type: "button", id: "mm-examples", class: "link anim-quiet", "aria-pressed": "false", onclick: function () { go(function () { tab = tab === "starts" ? first : "starts"; side(); }); } }, [explorerActionIcon("grid"), el("span", { text: t("ui.animation.tab.examples") })]);
  var see = withIcon(el("button", { type: "button", id: "mm-live", class: "link anim-quiet", "aria-pressed": "false", "aria-label": t("ui.show.button"), text: t("ui.show.button"), hidden: true, onclick: function () { showLive(); } }), "play");
  var done = withIcon(el("button", { type: "button", id: "mm-done", class: "primary", text: t(how.editing ? "ui.animation.saveShort" : "ui.animation.addShort"), onclick: finish }), how.editing ? "check" : "plus");
  var begins = el("div", { class: "anim-head-tools" }, [samples, undo, redo]), ends = el("div", { class: "anim-head-ends" }, [see, el("button", { type: "button", id: "mm-cancel", class: "link", text: t("ui.common.cancel"), onclick: ui.leave }), done]);
  ui.setTitle(t("ui.menu.title." + kind));
  var headBar = ui.dialog.querySelector(".ps-head"), phone = window.matchMedia("(max-width: 820px)");
  headBar.insertBefore(begins, headBar.querySelector(".ps-close"));
  function seats() { ui.setFoot(phone.matches ? [ends] : []); if (!phone.matches) headBar.insertBefore(ends, headBar.querySelector(".ps-close")); }
  phone.addEventListener("change", seats); seats();

  // ---- the screen, and over it a place to press for each slot or part
  var holder = el("div", { class: "anim-screen mm-screen" }), over = el("div", { class: "mm-over" }), said = el("p", { class: "mm-said", role: "status" });
  var light = tool("light", "evening", t("ui.screen.light.evening"), function () { var all = ["evening", "day", "night"]; GameScreen.light(all[(all.indexOf(GameScreen.light()) + 1) % 3]); withLight(); draw(); });
  function withLight() { light.textContent = ""; light.appendChild(explorerActionIcon(GameScreen.light())); light.title = t("ui.screen.light." + GameScreen.light()); light.setAttribute("aria-label", light.title); }
  var stage = el("div", { class: "anim-stage" }, [holder, said, el("div", { class: "anim-time-tools" }, [light])]);
  var tabs = el("div", { class: "detail-tabs anim-tabs", role: "tablist", "aria-label": t("ui.menu.title." + kind) }), panel = el("div", { class: "anim-panel", role: "tabpanel", tabindex: "-1" }), bar = el("div", { class: "mm-bar" });
  ui.setBody("anim-body", [stage, el("div", { class: "anim-side" }, [tabs, panel]), bar]);
  screen = GameScreen.mount(holder, t("ui.menu.screen")); holder.appendChild(over); withLight();
  function put(node, at) { [["left", at[0] / 427], ["top", at[1] / 240], ["width", at[2] / 427], ["height", at[3] / 240]].forEach(function (one) { node.style[one[0]] = one[1] * 100 + "%"; }); return node; }
  function slotAt(at) { return [GW_LEFT + 7 + at % 9 * 18, gwTop(now.rows) + 17 + Math.floor(at / 9) * 18, 18, 18]; }
  function stack(at) { return now.items[at] || []; }
  function seen(at) { return stack(at)[at === chosen ? Math.min(level, Math.max(0, stack(at).length - 1)) : 0]; }
  function current() { return isMenu && chosen !== null ? seen(chosen) || null : null; }
  function wordsOf(one) { return animSay(gwFill(one.name)).trim() || itemName(gwFirst(one.item)); }
  function tipOf(one) { return one && gwFirst(one.item) !== "air" && (one.name.trim() || one.lines || !one.name) ? [gwCells(one.name || itemName(gwFirst(one.item)))].concat(one.lines ? one.lines.split("\n").map(function (line) { return gwCells(line, "#aaaaaa"); }) : []) : null; }
  function reach() { // the chosen part comes into sight
    var at = isDialog && chosen !== null && places[chosen]; if (!at) return;
    var to = Math.min(rest, Math.max(0, at[1] < 36 ? up + at[1] - 36 : at[1] + at[3] > 230 ? up + at[1] + at[3] - 230 : up));
    if (to !== up) { up = to; draw(); }
  }
  over.addEventListener("wheel", function (event) { if (!isDialog || !rest) return; event.preventDefault(); up = Math.min(rest, Math.max(0, up + (event.deltaY > 0 ? 18 : -18))); draw(); cover(true); }, { passive: false });
  function draw() {
    screen.draw({ over: function (pen) {
      if (isMenu) drawMenu(pen); else if (isDialog) drawDialog(pen); else places = [gwSidebar(pen, now)];
    } });
  }
  function drawMenu(pen) {
    var shown = {}; Object.keys(now.items).forEach(function (at) { var one = seen(Number(at)); if (one) shown[at] = [one]; });
    gwDim(pen); gwChest(pen, { title: now.title, rows: now.rows, items: shown }, GW_LEFT, gwTop(now.rows));
    if (hover === null || hover >= now.rows * 9) return;
    var at = slotAt(hover), tip = tipOf(seen(hover));
    pen.fillStyle = "rgba(255,255,255,.4)"; pen.fillRect(at[0] + 1, at[1] + 1, 16, 16);
    if (tip && !drag) gwTip(pen, tip, at[0] + 24, at[1] - 2);
  }
  function drawDialog(pen) {
    gwBlur(pen);
    places = gwDialog(pen, now, up); rest = Math.max(0, places.tall - 233);
    if (!rest) return;
    var box = gwPen(pen), long = Math.max(16, Math.round(200 * 200 / (200 + rest))), top = 33 + Math.round((200 - long) * up / rest);
    box("#000000", 372, 33, 6, 200); box("#808080", 372, top, 6, long); box("#c0c0c0", 372, top, 5, long - 1);
  }
  function cover(stay) { // the places to press
    var held = document.activeElement && over.contains(document.activeElement) ? document.activeElement.dataset.slot : null;
    if (up > rest) { up = rest; draw(); }
    if (!stay) reach();
    over.textContent = "";
    if (isMenu) {
      for (var n = 0; n < now.rows * 9; n++) over.appendChild(slotPlace(n));
      over.appendChild(put(el("button", { type: "button", class: "mm-slot mm-title", "aria-label": t("ui.menu.title.words"), "aria-pressed": String(tab === "menu" && chosen === null), onclick: function () { if (!trying) go(function () { tab = "menu"; chosen = null; side(); cover(); focusFirst(); }); } }), [GW_LEFT + 5, gwTop(now.rows) + 3, 166, 13]));
      if (held !== null && over.querySelector('[data-slot="' + held + '"]')) over.querySelector('[data-slot="' + held + '"]').focus({ preventScroll: true });
    } else places.forEach(function (at, nth) {
      if (!at || isDialog && (at[1] + at[3] < 40 || at[1] > 226)) return;
      var pad = isDialog && now.parts[nth].kind === "button" ? 0 : 3;
      over.appendChild(put(el("button", { type: "button", class: "mm-slot mm-part", "data-part": String(nth), "aria-label": isDialog ? partName(now.parts[nth]) : t("ui.menu.title.sidebar"), "aria-pressed": String(isDialog && nth === chosen), onclick: function () { go(function () { if (isDialog) { pickPart(nth); } focusFirst(); }); } }), [at[0] - pad, at[1] - pad, Math.min(at[2] + 2 * pad, 427 - at[0] + pad), at[3] + 2 * pad]));
    });
  }
  function slotPlace(at) {
    var one = seen(at), more = stack(at).length > 1;
    var node = put(el("button", { type: "button", class: "mm-slot" + (more ? " has-more" : ""), "data-slot": String(at), tabindex: at === (chosen === null ? 0 : chosen) ? "0" : "-1", "aria-label": t("ui.menu.slot", { slot: at + 1, item: one ? wordsOf(one) : t("ui.menu.empty") }), "aria-pressed": String(at === chosen && !trying) }), slotAt(at));
    node.addEventListener("pointerenter", function (event) { if (event.pointerType === "mouse") { hover = at; if (painting) paintAt(at); draw(); } });
    node.addEventListener("pointerleave", function () { if (hover === at) { hover = null; draw(); } });
    node.addEventListener("pointerdown", function (event) { if (event.button) return; if (brush) { painting = true; paintAt(at); return; } if (!trying) lift(event, at); });
    node.addEventListener("click", function (event) { if (trying) press(at, event); else if (!brush && !dropped) pick(at); else if (brush && !event.detail) { paintAt(at); painting = false; changed(); } });
    node.addEventListener("contextmenu", function (event) { if (trying) { event.preventDefault(); press(at, event); } });
    return node;
  }
  function focusFirst() { var one = panel.querySelector("textarea, input[type=text]"); if (one && window.matchMedia("(pointer: fine)").matches) one.focus({ preventScroll: true }); }
  function pick(at) {
    go(function () {
      chosen = at; level = 0;
      if (["item", "press", "only"].indexOf(tab) < 0 || !stack(at).length) tab = "item";
      side(); cover(); draw();
      var slot = over.querySelector('[data-slot="' + at + '"]');
      if (slot && !(panel.contains(document.activeElement))) slot.focus({ preventScroll: true });
    });
  }
  function pickPart(nth) { chosen = nth; tab = "part"; side(); cover(); bars(); }

  // ---- by hand: an item is pulled to another slot, or the brush lays the same one wherever it goes
  var painting = false, drag = null, dropped = false;
  function letGo() { if (painting) { painting = false; changed("", true); } }
  document.addEventListener("pointerup", function end() { if (!ui.isOpen()) document.removeEventListener("pointerup", end); else letGo(); });
  function fresh(id) { return menuItem(id, /_pane$/.test(id) ? { name: " " } : /^player_head$/.test(id) ? { name: "<white>%player_name%", head: "%player_name%" } : { name: "<white>" + itemName(id) }); }
  function paintAt(at) { // what is there keeps what it does
    var there = stack(at)[0];
    if (there && gwFirst(there.item) === brush) return;
    now.items[at] = [there && there.actions.length ? Object.assign(there, { item: brush }) : fresh(brush)].concat(stack(at).slice(1));
    draw();
  }
  function lift(event, at, id) { // at: from this slot; id: a new one, from the shelf or the search
    var from = id ? [fresh(id)] : stack(at), x = event.clientX, y = event.clientY, target = event.currentTarget;
    dropped = false;
    if (!from.length) return;
    if (target.hasPointerCapture && target.hasPointerCapture(event.pointerId)) target.releasePointerCapture(event.pointerId);
    function move(event_) {
      if (!drag && Math.abs(event_.clientX - x) + Math.abs(event_.clientY - y) < 6) return;
      if (!drag) { drag = GameItems.icon(gwFirst(from[0].item)); drag.classList.add("mm-ghost"); drag.style.width = drag.style.height = over.clientWidth * 16 / 427 + "px"; document.body.appendChild(drag); ui.dialog.classList.add("is-pulling"); }
      drag.style.left = event_.clientX + "px"; drag.style.top = event_.clientY + "px";
      var under = document.elementFromPoint(event_.clientX, event_.clientY), slot = under && under.closest(".mm-over [data-slot]"), to = slot ? Number(slot.dataset.slot) : null;
      if (hover !== to) { hover = to; draw(); }
    }
    function end(event_) {
      document.removeEventListener("pointermove", move); document.removeEventListener("pointerup", end); document.removeEventListener("pointercancel", end);
      if (!drag) return;
      var to = hover;
      drag.remove(); drag = null; dropped = true; setTimeout(function () { dropped = false; }, 0); ui.dialog.classList.remove("is-pulling");
      if (to === null || to === at || event_.type === "pointercancel") { draw(); return; }
      go(function () {
        var there = now.items[to];
        now.items[to] = id || event_.ctrlKey ? screenCopy(from) : from;
        if (!id && !event_.ctrlKey) { if (there) now.items[at] = there; else delete now.items[at]; }
        chosen = to; level = 0; tab = "item"; changed("", true);
      });
    }
    document.addEventListener("pointermove", move); document.addEventListener("pointerup", end); document.addEventListener("pointercancel", end);
  }
  function press(at, event) { // tried out: what it would do
    var one = seen(at), button = event.shiftKey ? "shift" : event.type === "contextmenu" ? "right" : "left";
    if (!one || menuIsFiller(one)) { said.textContent = ""; return; }
    var acts = one.click && one.click !== button ? [] : one.actions.map(function (act) { return actionTypeWords(act.type || "delay", actionInfo(act.type)); });
    said.textContent = wordsOf(one) + ": " + (acts.length ? animWords(acts) + (one.close ? ", " + t("ui.menu.try.closes") : "") : t("ui.menu.try.nothing"));
    if (acts.length) GameSound.play("ui.button.click", 1);
  }

  // ---- after every change. what: a field whose letters are one step of Undo; all: the settings are drawn again
  function changed(what, all) {
    ui.say(null);
    remember(what); draw(); cover(); buttons(); send();
    if (all) { side(); bars(); }
  }
  function remember(what) {
    var next = JSON.stringify(now);
    if (next === mark) return;
    if (!what || what !== marked) past.push([mark, chosen, tab]);
    if (past.length > 200) past.shift();
    marked = what || ""; mark = next; future = [];
    clearTimeout(remember.timer); remember.timer = setTimeout(function () { marked = ""; }, 900);
  }
  function step(from, to) {
    var back = from.pop();
    if (!back) return;
    leaveActs();
    to.push([mark, back[1], back[2]]); mark = back[0]; marked = ""; now = JSON.parse(mark); chosen = back[1]; tab = back[2]; level = 0;
    if (isDialog && chosen !== null && chosen >= now.parts.length) chosen = now.parts.length ? now.parts.length - 1 : null;
    draw(); cover(); side(); bars(); buttons(); send();
  }
  function buttons() { undo.disabled = !past.length; redo.disabled = !future.length; }
  function keys(event) {
    if (!dialogHasKeys(ui.dialog.parentNode)) return;
    var key = String(event.key).toLowerCase(), slot = event.target.closest && event.target.closest(".mm-over [data-slot]");
    if ((event.ctrlKey || event.metaKey) && !event.altKey && (key === "z" || key === "y")) { event.preventDefault(); if (key === "y" || event.shiftKey) step(future, past); else step(past, future); return; }
    if (!slot || event.ctrlKey || event.metaKey || event.altKey) return;
    var at = Number(slot.dataset.slot), to = { arrowleft: at - 1, arrowright: at + 1, arrowup: at - 9, arrowdown: at + 9 }[key];
    if (to !== undefined) { event.preventDefault(); if (to >= 0 && to < now.rows * 9) { hover = null; if (brush || trying) { over.querySelector('[data-slot="' + to + '"]').focus({ preventScroll: true }); } else pick(to); } return; }
    if ((key === "delete" || key === "backspace") && stack(at).length) { event.preventDefault(); go(function () { delete now.items[at]; chosen = at; tab = "item"; changed("", true); var again = over.querySelector('[data-slot="' + at + '"]'); if (again) again.focus({ preventScroll: true }); }); }
  }
  document.addEventListener("keydown", keys);

  // ---- the side. go: first what is being written goes in
  function go(then) { if (loose) loose.leave(then); else then(); }
  function leaveActs() { if (loose) { loose.close(); loose = null; } }
  function side() {
    var one = current(), all = isMenu ? [["menu", t("ui.menu.tab.menu")], ["item", t("ui.menu.tab.item")], ["press", t("ui.menu.clicked")], ["only", t("ui.menu.tab.only")]]
      : isDialog ? [["whole", t("ui.menu.tab.dialog")], ["part", chosen !== null && now.parts[chosen] ? partName(now.parts[chosen]) : t("ui.menu.tab.part")]] : [["lines", t("ui.menu.tab.lines")], ["when", t("ui.menu.tab.when")]];
    leaveActs();
    if (isMenu && (tab === "press" || tab === "only") && !one) tab = "item";
    if (isMenu && tab === "item" && chosen === null) tab = "menu";
    if (isDialog && tab === "part" && !now.parts[chosen]) { tab = "whole"; }
    tabs.textContent = ""; tabs.hidden = tab === "starts";
    ui.dialog.classList.toggle("is-starts", tab === "starts");
    samples.setAttribute("aria-pressed", String(tab === "starts"));
    all.forEach(function (it) {
      var off = isMenu && (it[0] === "item" && chosen === null || (it[0] === "press" || it[0] === "only") && !one) || isDialog && it[0] === "part" && !now.parts[chosen];
      tabs.appendChild(el("button", { type: "button", id: "mm-tab-" + it[0], class: "detail-tab" + (it[0] === tab ? " active" : ""), role: "tab", "aria-selected": String(it[0] === tab), tabindex: it[0] === tab ? "0" : "-1", disabled: off, text: it[1], onclick: function () { go(function () { tab = it[0]; side(); document.getElementById("mm-tab-" + it[0]).focus({ preventScroll: true }); }); } }));
    });
    panel.textContent = ""; panel.scrollTop = 0;
    ({ menu: wholeMenu, item: itemSide, press: pressSide, only: onlySide, starts: startsSide, whole: wholeDialog, part: partSide, lines: linesSide, when: whenSide })[tab](one);
    decorateSelects(panel.querySelectorAll("select"));
  }
  tabs.addEventListener("keydown", function (event) {
    var all = Array.prototype.filter.call(tabs.children, function (one) { return !one.disabled; }), to = all.indexOf(document.activeElement) + (event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0);
    if ((event.key !== "ArrowRight" && event.key !== "ArrowLeft") || !all[to]) return;
    event.preventDefault(); all[to].click();
  });
  function add(nodes) { nodes.forEach(function (node) { if (node) panel.appendChild(node); }); }
  function box(id, value, label, set, rows) { var made = m.textBox("mm-" + id, value, label, function (text) { set(text); changed(id); }); made.querySelector("textarea").rows = rows || 2; made.classList.add("is-rows-" + (rows || 2)); return made; }
  function choice(id, label, options, value, set) { // what is written there and is none of them stays
    if (!options.some(function (one) { return one[0] === value; })) options = options.concat([[value, value]]);
    return m.picker("mm-" + id, label, options, value, function (v) { set(v); changed("", false); });
  }
  function acts(list, set, values) { // the actions of the chosen one, as everywhere else
    var host = el("div", { class: "loose-tree" });
    loose = looseTree(host, list, { values: values, changed: function (next) { set(next); changed(); bars(); } });
    return el("div", { class: "detail is-loose" }, [el("div", { class: "stages" }, [host])]);
  }
  function refreshRow() {
    return choice("refresh", t("ui.menu.refresh.label"), [["", t("ui.menu.refresh.second")], ["5s", t("ui.menu.refresh.some", { n: 5 })], ["30s", t("ui.menu.refresh.some", { n: 30 })], ["never", t("ui.menu.refresh.never")]], now.refresh, function (v) { now.refresh = v; });
  }

  // ---- a menu
  function wholeMenu() {
    var below = Object.keys(now.items).filter(function (at) { return Number(at) >= now.rows * 9 && now.items[at].length; }).length;
    add([m.group(t("ui.menu.title.words"), [box("title", now.title, t("ui.menu.title.words"), function (v) { now.title = v; })]),
      m.group("", [m.stepper("mm-rows", t("ui.fieldName.rows"), 1, 6, now.rows, function (n) { return tn("ui.menu.count.rows", n); }, function (n) {
        for (var at = n * 9; at < 54; at++) if (now.items[at] && now.items[at].every(menuIsFiller)) delete now.items[at];
        var had = now.rows; now.rows = n;
        // a border that went all the way round goes round the new size, too
        if (edge(had)) for (var i = 0; i < n * 9; i++) { var fills = stack(i).length && stack(i).every(menuIsFiller); if (menuEdge(i, n)) { if (!stack(i).length) now.items[i] = [edge(had)]; } else if (fills && menuEdge(i, had) && JSON.stringify(stack(i)[0]) === JSON.stringify(edge.was)) delete now.items[i]; }
        edge.was = null;
        if (chosen !== null && chosen >= n * 9) chosen = null;
        changed("rows", true); document.getElementById("mm-rows").focus({ preventScroll: true });
      }), refreshRow(),
      m.toggle("mm-wait", t("ui.menu.wait"), now.wait, function (on) { now.wait = on; changed(); }),
      choice("busy", t("ui.menu.busy.menu"), [["", t("registry.option.if-busy.replace")], ["skip", t("ui.menu.busy.server")]], now.busy, function (v) { now.busy = v; })]),
      below ? m.hint(tn("ui.menu.below", below)) : null, now.odd.length ? m.hint(tn("ui.menu.odd", now.odd.length)) : null]);
  }
  function edge(rows) { // the item that lies all around, or null
    if (edge.was) return screenCopy(edge.was);
    var found = null, whole = true;
    for (var at = 0; at < rows * 9; at++) if (menuEdge(at, rows) && at < now.rows * 9) { var one = stack(at)[0]; if (!one) whole = false; else if (menuIsFiller(one)) found = found || one; }
    edge.was = whole && found && rows > 1 ? screenCopy(found) : null;
    return edge.was && screenCopy(edge.was);
  }
  function versions() { // those that lie in the chosen slot, the first that holds is seen
    var all = stack(chosen);
    if (all.length < 2) return null;
    return el("div", { class: "mm-versions", role: "group", "aria-label": t("ui.menu.versions") }, all.map(function (one, at) {
      return el("button", { type: "button", class: "mm-chip", "aria-pressed": String(at === level), onclick: function () { go(function () { level = at; side(); draw(); }); } }, [GameItems.icon(gwFirst(one.item)), el("span", { text: one.only ? conditionSays(one.only, { player: true }, false) || t("ui.way.conditions") : t("ui.menu.others.short") })]);
    }));
  }
  var choosing = "";
  function itemSide(one) {
    if (!one || choosing) {
      var what = choosing, instead = what === "instead" ? itemsSince(itemNames(one.item)) : 0;
      choosing = "";
      var search = itemChooser({ below: instead, back: one ? side : null, leave: leave, lift: what ? null : function (event, id) { lift(event, null, id); }, take: function (id) {
        if (!one) { now.items[chosen] = [fresh(id)]; level = 0; }
        else if (what === "instead") one.item = one.item + ", " + id;
        else { if (one.name === fresh(gwFirst(one.item)).name) one.name = fresh(id).name; one.item = id; }
        changed("", true); focusFirst();
      } });
      if (instead) add([m.hint(t("ui.menu.instead.hint", { version: gameVersion(instead) }))]);
      add([search.node]); search.start();
      return;
    }
    var names = itemNames(one.item), head = names[0] === "player_head", next = chosen;
    var change = el("button", { type: "button", id: "mm-change", class: "mm-now", title: t("ui.menu.change"), onclick: function () { choosing = "item"; side(); } }, [GameItems.icon(gwFirst(one.item)), el("span", { class: "mm-now-name", text: itemName(names[0] || "") }), explorerActionIcon("chevron")]);
    for (next++; next < now.rows * 9 && stack(next).length; next++);
    var tools = el("div", { class: "mm-now-tools" }, [tool("copy", "copy", t("ui.menu.copy"), function () { now.items[next] = screenCopy(stack(chosen)); chosen = next; changed("", true); }), tool("drop", "trash", t("ui.menu.drop"), dropItem)]);
    tools.firstChild.disabled = next >= now.rows * 9;
    var since = el("div", { class: "mm-since" });
    loadGameItems().then(function () { sinceLine(since, one, names); }).catch(function () { /* the search says so */ });
    add([versions(), el("div", { class: "mm-item-head" }, [change, tools]), since,
      m.group(t("ui.fieldName.name"), [box("name", one.name, t("ui.fieldName.name"), function (v) { one.name = v; hover = chosen; })]),
      m.group(t("ui.menu.lines"), [box("lines", one.lines, t("ui.menu.lines"), function (v) { one.lines = v; hover = chosen; }, 4)]),
      m.group("", [m.stepper("mm-amount", t("ui.menu.amount"), 1, 99, /^\d+$/.test(one.amount) ? Number(one.amount) : one.amount, String, function (n) { one.amount = String(n); changed("amount"); }, true),
        m.toggle("mm-glint", t("ui.menu.glint"), one.glint, function (on) { one.glint = on; changed(); }),
        head ? m.row(t("ui.menu.head"), "mm-head", fillable(line("mm-head", one.head, "%player_name%", function (v) { one.head = v; changed("head"); }), function () { return textPlaceHere(tree.sendTo); })) : null,
        one.model ? m.row(t("ui.menu.model"), "mm-model", line("mm-model", one.model, "", function (v) { one.model = v.trim(); changed("model"); })) : null])]);
  }
  function dropItem() { var all = stack(chosen); all.splice(Math.min(level, all.length - 1), 1); if (!all.length) delete now.items[chosen]; else if (all.length === 1 && !all[0].only) level = 0; level = 0; changed("", true); }
  function line(id, value, hint, set) { var input = m.oneLine(id, value, set); input.placeholder = hint; return input; }
  // Since when the game has it, and what an older one sees instead
  function sinceLine(node, one, names) {
    if (!node.isConnected) return;
    var first_ = gameItems.by[names[0]], since = itemsSince(names);
    if (names.length === 1 && first_ && !first_.since && !first_.until) return;
    names.slice(1).forEach(function (id, at) {
      node.appendChild(el("span", { class: "mm-instead" }, [GameItems.icon(id), el("span", { text: itemName(id) }), el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.menu.instead.drop", { item: itemName(id) }), title: t("ui.menu.instead.drop", { item: itemName(id) }), onclick: function () { names.splice(at + 1, 1); one.item = names.join(", "); changed("", true); } }, [explorerActionIcon("close")])]));
    });
    var words = !first_ && names.length === 1 ? names[0] === "air" ? t("ui.menu.air") : t("ui.menu.unknown") : first_ && first_.until && names.length === 1 ? t("ui.menu.until", { version: gameVersion(first_.until) }) : since && since !== Infinity ? t(names.length > 1 ? "ui.menu.since.all" : "ui.menu.since.paper", { version: gameVersion(since) }) : "";
    if (words) node.appendChild(el("span", { class: "mm-since-words", text: words }));
    if (since && since !== Infinity) node.appendChild(el("button", { type: "button", id: "mm-instead", class: "link", text: t("ui.menu.instead.add"), onclick: function () { choosing = "instead"; side(); } }));
  }
  function pressSide(one) {
    add([versions(), m.group("", [acts(one.actions, function (next) { one.actions = next; }, [{ id: "click" }])]),
      m.group("", [m.toggle("mm-close", t("ui.menu.close"), one.close, function (on) { one.close = on; changed(); }),
        choice("how", t("ui.menu.how.label"), [["", t("ui.menu.how.any")], ["left", t("ui.menu.how.left")], ["right", t("ui.menu.how.right")], ["shift", t("ui.menu.how.shift")]], one.click, function (v) { one.click = v; hint.hidden = !v; })])]);
    var hint = m.hint(t("ui.menu.how.hint")); hint.hidden = !one.click; panel.lastChild.appendChild(hint);
  }
  function onlySide(one) {
    var all = stack(chosen), under = all[level + 1];
    var editor = one.only || all.length === 1 || level < all.length - 1 ? conditionEditor("mm-only", one.only || [], { player: true }, function (conditions) {
      if (!editor.isConnected || !editor._isWhole()) return; // one that is half written waits
      var had = !!one.only;
      one.only = conditions.length ? conditions : null; changed("only");
      if (had !== !!one.only) others();
    }) : null, rest_ = el("div");
    function others() {
      rest_.textContent = "";
      if (!one.only) return;
      rest_.appendChild(m.group(t("ui.menu.others.see"), [m.segments("mm-other", t("ui.menu.others.see"), [["none", t("ui.menu.others.none")], ["item", t("ui.menu.others.item")]], under ? "item" : "none", function (v) {
        if (v === "item" && !under) { all.push(menuItem("barrier", { name: "<gray>" + animSay(gwFill(one.name)).trim() })); level = all.length - 1; tab = "item"; changed("", true); }
        else if (v === "none" && under) { all.splice(level + 1); changed("", true); }
      }), under ? m.hint(t("ui.menu.others.hint")) : null]));
    }
    add([versions(), m.group(t("ui.branch.onlyIf"), [editor || m.hint(one.only ? t("ui.subcommandEditor.keptAsStoredNot", { key: fieldLabel("if") }) : t("ui.menu.others.last"))]), rest_]);
    others();
  }

  // ---- a dialog
  function partName(part) { return part.kind === "odd" ? t("ui.menu.tab.part") : t("ui.menu.part." + part.kind); }
  function wholeDialog() {
    add([m.group(t("ui.menu.title.words"), [box("title", now.title, t("ui.menu.title.words"), function (v) { now.title = v; })]),
      m.group("", [m.toggle("mm-esc", t("ui.menu.esc"), now.esc, function (on) { now.esc = on; changed(); })]), m.group("", [m.hint(t("ui.menu.olderDialog"))])]);
  }
  function number(id, label, value, instead, set) { return m.row(label, id, line(id, value, String(instead), function (v) { set(v.trim()); changed(id); })); }
  function partSide() {
    var part = now.parts[chosen], kind_ = part.kind;
    if (kind_ === "odd") { add([m.hint(t("ui.menu.odd.other", { count: 1 }))]); return; }
    add([kind_ === "text" ? m.group(t("ui.menu.part.text"), [box("text", part.text, t("ui.menu.part.text"), function (v) { part.text = v; bars(); }, 5)])
      : m.group(t(kind_ === "button" ? "ui.menu.onButton" : "ui.menu.label"), [box("label", part.label, t(kind_ === "button" ? "ui.menu.onButton" : "ui.menu.label"), function (v) { part.label = v; bars(); })])]);
    if (kind_ === "button") {
      add([m.group(t("ui.menu.clicked"), [acts(part.actions, function (next) { part.actions = next; }, dialogNames(now.parts).map(function (id) { return { id: id, typed: true }; }))]),
        m.group(t("ui.menu.tip"), [box("tip", part.tip, t("ui.menu.tip"), function (v) { part.tip = v; })])]);
    } else if (kind_ !== "text") {
      var own = [], name = m.oneLine("mm-value", part.name, function () { name.setAttribute("aria-invalid", String(!nameFits(name.value))); });
      name.addEventListener("change", function () {
        var to = name.value.trim();
        if (!nameFits(to)) { name.value = part.name; name.setAttribute("aria-invalid", "false"); return; }
        dialogRename(now.parts, part.name, to); part.name = to; changed("", true);
      });
      if (kind_ === "field") own.push(m.row(t("ui.menu.start"), "mm-start", fillable(line("mm-start", part.start, "", function (v) { part.start = v; changed("start"); }), function () { return textPlaceHere(tree.sendTo); })), number("mm-long", t("ui.menu.long"), part.long, 256, function (v) { part.long = v; }), number("mm-tall", t("ui.menu.tall"), part.lines, 1, function (v) { part.lines = v; }));
      if (kind_ === "range") [["from", 0], ["to", 10], ["step", 1], ["start", part.from || 0]].forEach(function (one) { own.push(number("mm-" + one[0], t("ui.menu.range." + one[0]), part[one[0]], one[1], function (v) { part[one[0]] = v; })); }); // ids: looks only
      if (kind_ === "switch") own.push(m.toggle("mm-on", t("ui.menu.checked"), part.on, function (on) { part.on = on; changed(); }));
      if (kind_ === "choice") add([m.group(t("ui.menu.options.label"), [box("options", part.options, t("ui.menu.options.label"), function (v) { part.options = v; }, 4), m.hint(t("ui.menu.options.hint"))])]);
      own.push(m.row(t("ui.menu.value.label"), "mm-value", el("span", { class: "mm-value" }, ["%", name, "%"])));
      add([m.group("", own.concat(m.hint(t("ui.menu.value.hint"))))]);
    }
    add([el("div", { class: "anim-links" }, [m.quiet("mm-drop-part", "trash", t("ui.menu.dropPart"), function () { go(function () { now.parts.splice(chosen, 1); chosen = now.parts.length ? Math.max(0, chosen - 1) : null; changed("", true); }); })])]);
  }
  function nameFits(text) { return /^[A-Za-z0-9_]{1,64}$/.test(text.trim()) && !now.parts.some(function (part, at) { return at !== chosen && part.name && part.name.toLowerCase() === text.trim().toLowerCase(); }); }

  // ---- the sidebar
  function linesSide() {
    add([m.group(t("ui.menu.title.words"), [box("title", now.title, t("ui.menu.title.words"), function (v) { now.title = v; })]), m.group(t("ui.menu.barLines"), [box("lines", now.lines, t("ui.menu.barLines"), function (v) { now.lines = v; bars(); }, 9), now.lines.split("\n").length > 15 ? m.hint(t("ui.menu.barTooMany")) : null])]);
  }
  function whenSide() {
    var ms = animMillis(now.duration, 0);
    var whom = whomControl("mm-to", now.to, how.alone ? ["everyone"] : ["player", "server", "everyone"], null), whoever = whom.querySelector("#mm-to");
    whoever.addEventListener("input", function () { now.to = whoever.value === "player" ? "" : whoever.value; changed("to"); });
    add([m.group(t("ui.menu.shown.label"), [m.segments("mm-stay", t("ui.menu.shown.label"), [["always", t("ui.menu.shown.always")], ["while", t("ui.menu.shown.while")]], now.duration ? "while" : "always", function (v) { now.duration = v === "while" ? "30s" : ""; changed("", true); }),
      now.duration ? m.slider("mm-for", t("ui.menu.shown.for"), 1000, 300000, 1000, ms, function (n) { now.duration = animSpan(n); changed("for"); }, function () { /* it is written while it is pulled */ }) : m.hint(t("ui.menu.shown.hint"))]),
      m.group(t("ui.whom.title"), [whom]),
      m.group("", [refreshRow(), choice("busy", t("ui.menu.busy.sidebar"), [["", t("registry.option.if-busy.replace")], ["skip", t("ui.menu.busy.server")]], now.busy, function (v) { now.busy = v; })])]);
  }

  // ---- what it can begin with
  function startsSide() {
    add([el("div", { class: "mm-starts is-" + kind }, starts.map(function (start) {
      return el("button", { type: "button", class: "mm-start", onclick: function () { now = Object.assign(screenCopy(start[1]), now.to ? { to: now.to } : {}); chosen = null; level = 0; tab = first; changed("", true); document.getElementById("mm-tab-" + first).focus({ preventScroll: true }); } }, [screenPicture(kind, start[1]), el("span", { text: start[0] })]);
    }))]);
  }

  // ---- the bar under the screen
  function bars() {
    bar.textContent = "";
    if (isMenu) menuBar(); else if (isDialog) dialogBar(); else sidebarBar();
  }
  function laying() { ui.dialog.classList.toggle("is-painting", !!brush); said.textContent = brush ? t("ui.menu.lay", { item: itemName(brush) }) : trying ? t("ui.menu.try.hint") : ""; }
  function menuBar() {
    var play = withIcon(el("button", { type: "button", id: "mm-try", class: "link anim-quiet", "aria-pressed": String(trying), text: t("ui.menu.try.button"), onclick: function () { go(function () { trying = !trying; brush = ""; laying(); if (trying) GameSound.on(true); cover(); bars(); document.getElementById("mm-try").focus({ preventScroll: true }); }); } }), trying ? "stop" : "play");
    function fill(id, icon, words, inside) { return m.quiet("mm-" + id, icon, words, function () { go(function () { for (var at = 0; at < now.rows * 9; at++) if (!stack(at).length && inside(at)) now.items[at] = [fresh(brush || MENU_FILLER)]; changed("", true); }); }); }
    var shelf = el("div", { class: "mm-shelf", role: "group", "aria-label": t("ui.menu.shelf") });
    MENU_SHELF.forEach(function (id) {
      var button = el("button", { type: "button", class: "mm-pick", "data-shelf": id, "aria-pressed": String(brush === id), "aria-label": itemName(id), title: itemName(id) }, [GameItems.icon(id)]);
      button.addEventListener("pointerdown", function (event) { if (!event.button) lift(event, null, id); });
      button.addEventListener("click", function () { if (dropped) return; go(function () { trying = false; brush = brush === id ? "" : id; laying(); cover(); bars(); var again = bar.querySelector('[data-shelf="' + id + '"]'); shelfAt(again); again.focus({ preventScroll: true }); }); });
      shelf.appendChild(button);
    });
    bar.appendChild(el("div", { class: "mm-bar-tools" }, [play, el("span", { class: "mm-gap" }), fill("edge", "outline", t("ui.menu.border"), function (at) { return menuEdge(at, now.rows); }), fill("rest", "grid", t("ui.menu.rest"), function () { return true; }), m.quiet("mm-centre", "move", t("ui.menu.spread"), function () { go(spread); })]));
    bar.appendChild(shelf);
    shelf.scrollLeft = shelfAt.left || 0;
    shelf.addEventListener("scroll", function () { shelfAt.left = shelf.scrollLeft; });
  }
  function shelfAt(button) { if (button) button.scrollIntoView({ block: "nearest", inline: "nearest" }); }
  function spread() { // the things of a row stand evenly in it; what only fills makes room
    for (var r = 0; r < now.rows; r++) {
      var real = [], filler = null, gone = [], c, at;
      for (c = 0; c < 9; c++) { at = r * 9 + c; if (!stack(at).length) continue; if (stack(at).every(menuIsFiller)) { filler = filler || stack(at)[0]; continue; } real.push(now.items[at]); gone.push(at); }
      if (!real.length || real.length === 9) continue;
      var gap = real.length > 1 ? Math.min(real.length === 4 ? 2 : 3, Math.floor(8 / (real.length - 1))) : 0, begin = Math.floor((8 - gap * (real.length - 1)) / 2);
      gone.forEach(function (slot) { delete now.items[slot]; if (filler && menuEdge(slot, now.rows)) now.items[slot] = [screenCopy(filler)]; });
      real.forEach(function (one, nth) { now.items[r * 9 + begin + nth * gap] = one; });
    }
    chosen = null; tab = "menu"; changed("", true);
  }
  function dialogBar() {
    var row = el("div", { class: "mm-parts", role: "group", "aria-label": t("ui.fieldName.parts") });
    now.parts.forEach(function (part, at) {
      row.appendChild(el("button", { type: "button", class: "mm-chip", "data-chip": String(at), "aria-pressed": String(at === chosen), onclick: function () { go(function () { pickPart(at); var again = bar.querySelector('[data-chip="' + at + '"]'); if (again) again.focus({ preventScroll: true }); }); } }, [screenShape(part.kind === "odd" ? "text" : part.kind), el("span", { text: animSay(gwFill(part.kind === "text" ? part.text.split("\n")[0] : gwLabel(part))).trim() || partName(part) })]));
    });
    var left = tool("left", "back", t("ui.menu.earlier"), function () { shift(-1); }), right = tool("right", "next", t("ui.menu.later"), function () { shift(1); });
    left.disabled = !chosen; right.disabled = chosen === null || chosen >= now.parts.length - 1;
    bar.appendChild(el("div", { class: "mm-bar-tools" }, [left, right, el("span", { class: "mm-gap" })].concat(PART_KINDS.map(function (id) {
      return el("button", { type: "button", id: "mm-add-" + id, class: "link anim-quiet", onclick: function () { go(function () { addPart(id); }); } }, [screenShape(id), el("span", { text: t("ui.menu.part." + id) })]);
    }))));
    bar.appendChild(row);
    var on = row.querySelector('[aria-pressed="true"]'); if (on) on.scrollIntoView({ block: "nearest", inline: "nearest" });
  }
  function addPart(id) { // before the buttons, which stand at the end
    var made = Object.assign({ rest: {} }, { text: { text: t("ui.menu.new.text") }, field: { label: t("ui.menu.new.field"), name: "name", start: "", long: "32", lines: "" }, "switch": { label: t("ui.menu.new.switch"), name: "agree", on: false }, range: { label: t("ui.menu.amount"), name: "amount", from: "1", to: "10", step: "", start: "5" }, choice: { label: t("ui.menu.new.choice"), name: "choice", options: t("ui.menu.new.options"), start: "" }, button: { label: t("ui.menu.new.button"), tip: "", actions: [] } }[id], { kind: id });
    if (made.name) made.name = dialogFreeName(now.parts, made.name);
    var buttons_ = now.parts.findIndex(function (part) { return part.kind === "button"; }), at = id === "button" || buttons_ < 0 ? now.parts.length : buttons_;
    now.parts.splice(at, 0, made); chosen = at; tab = "part"; changed("", true); focusFirst();
  }
  function shift(by) { go(function () { var to = chosen + by; if (chosen === null || to < 0 || to >= now.parts.length) return; now.parts.splice(to, 0, now.parts.splice(chosen, 1)[0]); chosen = to; changed("", true); }); }
  function sidebarBar() {
    var full = now.lines.split("\n").length >= 15;
    bar.appendChild(el("div", { class: "mm-bar-tools" }, [el("span", { class: "mm-bar-says", text: t("ui.menu.addLine") })]));
    bar.appendChild(el("div", { class: "mm-parts" }, screenBarLines().map(function (one) {
      return el("button", { type: "button", class: "mm-chip", "data-line": one[0], disabled: full, onclick: function () { now.lines += (now.lines ? "\n" : "") + one[2]; tab = "lines"; changed("", true); var again = bar.querySelector('[data-line="' + one[0] + '"]'); if (again) again.focus({ preventScroll: true }); } }, [one[2] ? explorerActionIcon("plus") : screenShape("blank"), el("span", { text: one[1] })]);
    })));
  }

  // ---- kept: it stays open until the draft has it
  function finish() {
    if (done.disabled) return;
    go(function () {
      var missing = screenMissing(kind, now);
      if (missing) {
        if (typeof missing[1] === "number") { chosen = missing[1]; tab = "part"; } else if (missing[1] === "item") { chosen = chosen === null ? 10 % (now.rows * 9) : chosen; tab = "item"; } else if (missing[1] === "whole") { tab = first; chosen = isMenu ? null : chosen; }
        side(); cover(); ui.say({ message: t(missing[0]) }); focusFirst();
        return;
      }
      leaveActs();
      done.disabled = true; ui.say(null);
      how.done(screenFields(kind, now, stored), { kept: function () { saved = true; ui.close(); }, failed: function (error) { done.disabled = false; if (ui.isOpen()) { ui.say(error); side(); } } });
    });
  }

  // ---- in the real game while it is made, and again after every change
  var live = false, liveTimer = 0, viewer = "", people = null;
  function send() {
    if (!live) return;
    clearTimeout(liveTimer);
    liveTimer = setTimeout(function () {
      if (screenMissing(kind, now)) return;
      var fields = screenFields(kind, now, null); delete fields.to;
      api("/api/show/try", { method: "POST", body: { player: viewer, actions: [{ type: kind, fields: fields }] } }).then(function () { said.textContent = ""; }, function (error) {
        if (!live || !ui.isOpen()) return;
        if (error && error.status === 429) { send(); return; }
        if (error && error.status === 422) { said.textContent = str(error.message); return; }
        stopLive(); ui.say(error);
      });
    }, 500);
  }
  function stopLive() {
    api("/api/show/stop", { method: "POST", body: { player: viewer } }).catch(function () { /* it ends by itself */ });
    clearTimeout(liveTimer); live = false; see.setAttribute("aria-pressed", "false"); nameLive(t("ui.show.button")); withIcon(see, "play");
  }
  function nameLive(words) { setButtonLabel(see, words); see.setAttribute("aria-label", words); }
  function showLive() {
    if (live) { stopLive(); return; }
    function begin(name) { viewer = name; live = true; see.setAttribute("aria-pressed", "true"); nameLive(name === people.you ? t("ui.show.playingYou") : t("ui.show.playing", { name: name })); withIcon(see, "play"); send(); }
    if (people.you) begin(people.you); else showPeople(see, people.players, begin);
  }
  api("/api/show").then(function (who) {
    if (!ui.isOpen()) return;
    people = who;
    if (who.you && who.you !== ANIM_SAMPLES.player_name) { ANIM_SAMPLES.player_name = who.you; draw(); }
    see.hidden = !who.you && !who.players.length;
  }).catch(function () { /* then there is only the simulation */ });
  if (!wiki.reference) loadReference().then(function () { if (ui.isOpen()) draw(); }).catch(function () { /* values stay as they are written */ });

  mark = began = JSON.stringify(now); draw(); cover(); side(); bars(); buttons();
  (tab === "starts" ? panel.querySelector(".mm-start") : document.getElementById("mm-tab-" + tab) || panel).focus({ preventScroll: true });
}

var SCREEN_SHAPES = { next: ["M5 12h14", "M12 5l7 7-7 7"], back: ["M19 12H5", "M12 19l-7-7 7-7"], text: ["M4 6h16", "M4 12h16", "M4 18h10"], field: ["M3 7h18v10H3z", "M7 10v4"], "switch": ["M4 4h16v16H4z", "m8 12 3 3 5-6"], range: ["M3 12h5", "M16 12h5", "M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8Z"],
  choice: ["M3 7h18v10H3z", "m13 11 2 2 2-2"], button: ["M3 7h18v10H3z", "M8 12h8"], blank: ["M4 5h16", "M4 19h16", "M9 12h6"] };
function screenShape(name) { var svg = explorerActionIcon("close"); svg.setAttribute("class", "i"); svg.textContent = ""; SCREEN_SHAPES[name].forEach(function (d) { var path = document.createElementNS("http://www.w3.org/2000/svg", "path"); path.setAttribute("d", d); svg.appendChild(path); }); return svg; }
