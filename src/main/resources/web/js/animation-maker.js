"use strict";

// The creator of animations. On the left the game's screen with the time under it: a row for each place that says
// something, a block for each part (comes, stays, goes) whose edge can be pulled. On the right what the chosen block is made
// of. A kind that the mouse rests on is played on the screen, with one's own words, before it is chosen.
var ANIM_LONGEST = 7 * 86400000; // the longest time the plugin takes
var ANIM_BLENDS = [["rainbow", []], ["gold", ["#fff3b0", "#ffc83d", "#c8860a"]], ["fire", ["#ffe259", "#ff7a18", "#e0243a"]], ["sunset", ["#ffd36e", "#ff7eb3", "#7b5cff"]],
  ["candy", ["#ff9ff3", "#f368e0", "#7d5fff"]], ["sea", ["#7cf5ff", "#00b7ff", "#3a6bff"]], ["forest", ["#d4fc79", "#57d67a", "#0f9b6c"]], ["ice", ["#ffffff", "#9be7ff", "#5aa9ff"]]];
function animSoundNames() {
  return [["", t("ui.animation.none")], ["block.note_block.hat", t("ui.animation.sound.hat")], ["ui.button.click", t("ui.animation.sound.click")], ["block.note_block.bit", t("ui.animation.sound.bit")],
    ["block.note_block.pling", t("ui.animation.sound.pling")], ["block.note_block.bass", t("ui.animation.sound.bass")], ["block.note_block.bell", t("ui.animation.sound.bell")], ["entity.experience_orb.pickup", t("ui.animation.sound.orb")]];
}
// Ways to come, to be and to go that suit each other, for the button that surprises.
var ANIM_MIXES = [["sweep", "shine", "sweep"], ["typewriter", "none", "fade", "", "_"], ["gather", "sparkle", "gather"], ["unfold", "colors", "unfold", "#fff3b0, #ffc83d, #c8860a"], ["words", "wave", "words"], ["decode", "glitch", "decode"],
  ["fade", "colors", "fade", ""], ["scatter", "sparkle", "scatter"], ["slide", "shine", "slide"], ["sweep", "wave", "fade"], ["none", "lights", "none"], ["typewriter", "colors", "typewriter", "#7cf5ff, #00b7ff, #3a6bff", "▌"], ["gather", "pulse", "fade"],
  ["scatter", "colors", "scatter", "#ffe259, #ff7a18, #e0243a"], ["unfold", "shine", "sweep"], ["words", "colors", "fade", "#ffd36e, #ff7eb3, #7b5cff"], ["decode", "shine", "scatter"], ["slide", "colors", "slide", "#d4fc79, #57d67a, #0f9b6c"], ["fade", "fill", "sweep"], ["gather", "colors", "gather", "#ff9ff3, #f368e0, #7d5fff"]];

// The creator. stored: what to begin with, as [{ fields, was: its place in the list of actions }], or null for a new one. how:
// { editing: it takes the place of an action, made: out of one that did not move, was: the place of that when none of it comes
// along, at: the line that was pressed, tab: where it begins, done(list, asker): what to keep, in the shape of `stored`; the asker
// hears whether it was kept }
var animMaker = null; // the one that is open: { changed(): whether closing it would lose something }

function openAnimation(stored, how) {
  var SHARED = { to: 1, view_permission: 1, "if-busy": 1, wait: 1 }; // what holds for all the lines together
  var alone = animAlone(), first = stored ? stored[0].fields : {}, end = stored ? stored[stored.length - 1].fields : {};
  function starts() { return animExamples().filter(function (one) { return !alone || !/%(?:player|server)_/.test(JSON.stringify(one.lines)); }); }
  function taken(fields, was) {
    var v = {}, s = animSettings(fields);
    ANIM_KEYS.forEach(function (key) { if (!SHARED[key] && fields[key] !== undefined && fields[key] !== "") v[key] = String(fields[key]); });
    v.show = s.show;
    if (v.color) v.color = s.color;
    if (v.overlay) v.overlay = s.overlay;
    if (v.progress) v.progress = s.progress;
    if (was !== undefined) v.was = was;
    return v;
  }
  // What was written there, by its place in the list. An action that did not move was written for another type.
  var before = {};
  if (stored && !how.made) stored.forEach(function (one) { if (one.was !== undefined) before[one.was] = { as: one.fields, now: taken(one.fields) }; });
  var seen = { to: ["server", "everyone"].indexOf(animWord(first.to)) >= 0 ? animWord(first.to) : "", only: first.view_permission || "", busy: animWord(first["if-busy"]).replace("replace", "") };
  // What the parts of the creator share: the texts and which one is edited, and the functions that one part has for the others.
  var m = {};
  Object.assign(m, {
    starts: starts, line: line, byHand: byHand, tidy: tidy, build: build, changed: changed, watch: watch, tryOut: tryOut,
    settle: settle, withChange: withChange, choose: choose, edit: edit, dropLine: dropLine, more: more, fresh: fresh,
    placeIcon: placeIcon, wordsOf: wordsOf, point: point, shown: shown, drawSide: drawSide, placeGroup: placeGroup,
    lineGroup: lineGroup
  });
  animationFields(m); animationFrames(m); animationGallery(m);
  m.lines = stored ? stored.map(function (one) { return taken(one.fields, one.was); }) : starts()[0].lines.map(function (v, at) { return taken(v, at ? undefined : how.was); });
  var waits = !how.made && animWord(end.wait) !== "false"; // what did not move did not hold up the next action either
  m.cur = how.at || 0; m.tab = how.tab || (stored ? "text" : "starts"); m.picked = 0; m.asLines = false;
  var mixes = [];
  m.scene = null;
  var tried = null, saved = false, past = [], future = [], mark = "", marked = "", began = "", people = null, viewer = "", live = false, liveSays = "", liveTimer = 0;
  m.onion = false; m.chosen = []; m.many = false;
  m.ui = presetFrame("anim-overlay", function () {
    if (live) stopLive();
    clearTimeout(trying); document.removeEventListener("keydown", keys); m.deck.stop();
    ANIM_RUN = {}; animMaker = null;
  }, function () { // nothing that was made is lost by a key pressed too soon
    if (!animMaker.changed()) return false;
    showConfirmDialog({ title: how.editing ? t("ui.animation.discard.edited") : t("ui.animation.discard.new"), message: t("ui.animation.discard.message"), confirmLabel: t("ui.animation.discard.yes"), cancelLabel: t("ui.animation.discard.no"), danger: true, onConfirm: function () { m.ui.close(); } });
    return true;
  });
  animMaker = { changed: function () { return !saved && mark !== began; } };
  m.ui.dialog.classList.add("anim-dialog", "anim-maker");
  function line() { return m.lines[m.cur]; }
  function byHand() { return !!line().frames; }

  // ---- the head: another look by chance, undo and redo
  var dice = el("button", { type: "button", id: "anim-dice", class: "link anim-quiet", title: t("ui.animation.surpriseTitle"), onclick: function () { surprise(); } }, [explorerActionIcon("dice"), el("span", { text: t("ui.animation.surprise") })]);
  dice.setAttribute("aria-label", dice.textContent);
  var undo = tool("undo", t("ui.animation.undo"), function () { step(past, future); }), redo = tool("redo", t("ui.animation.redo"), function () { step(future, past); });
  function tool(name, words, act) { return el("button", { type: "button", id: "anim-" + name, class: "link icon-btn", "aria-label": words, title: words, onclick: act }, [explorerActionIcon(name)]); }
  var samples = el("button", { type: "button", id: "anim-examples", class: "link anim-quiet", "aria-pressed": "false", onclick: function () { if (m.tab === "starts") edit(); else gallery(); } }, [explorerActionIcon("grid"), el("span", { text: t("ui.animation.tab.examples") })]);
  var whole = el("button", { type: "button", id: "anim-whole", class: "link anim-quiet", title: t("ui.animation.wholeTitle"), "aria-haspopup": "dialog", "aria-expanded": "false", onclick: function () { wholeBox(); } });

  // ---- the screen and the time under it
  m.deck = gameDeck({
    id: "anim", again: true, name: "animation", corner: true, framed: function () { return m.tab === "starts" ? null : line().show || "actionbar"; }, moved: function (time) { m.along(time); },
    under: function (time) { // the frame before the one that is drawn
      if (!m.onion || !byHand() || m.tab !== "text" || !m.scene) return null;
      var one = m.scene.lines[m.cur], before_ = one.phases[m.picked - 1];
      return before_ ? animScene([m.lines[m.cur]]).at(one.from + before_.from) : null;
    },
    lasts: function () { return (tried || m.scene).lasts; }, at: function (time) { return (tried || m.scene).at(time); }, sounds: function () { return (tried || m.scene).sounds(); },
    pressed: function (place) {
      var at = m.lines.map(function (v) { return v.show || "actionbar"; }).indexOf(place);
      if (at < 0) return false;
      choose(at, byHand() && at === m.cur ? m.tab : "text"); shown(at);
      var area = document.getElementById("anim-text");
      if (area && window.matchMedia("(pointer: fine)").matches) area.focus({ preventScroll: true });
      return true;
    }
  });
  m.tabs = el("div", { class: "detail-tabs anim-tabs", role: "tablist", "aria-label": t("ui.animation.tabs") }); m.panel = el("div", { class: "anim-panel", role: "tabpanel" });
  var head = el("div", { class: "anim-side-head" }), note = el("p", { class: "anim-note", role: "status" });
  var side = el("div", { class: "anim-side" }, [head, m.tabs, m.panel, note]);
  animationTime(m);
  m.ui.setBody("anim-body", [m.deck.node, side, m.deck.time]);
  var see = withIcon(el("button", { type: "button", id: "anim-live", class: "link anim-quiet", "aria-pressed": "false", "aria-label": t("ui.show.button"), text: t("ui.show.button"), hidden: true, onclick: function () { showLive(); } }), "play");
  var done = withIcon(el("button", { type: "button", id: "anim-done", class: "primary", text: how.editing ? t("ui.animation.saveShort") : t("ui.animation.addShort"), title: how.editing ? t("ui.animation.save") : t("ui.animation.add"), onclick: finish }), how.editing ? "check" : "plus");
  // On a wide screen everything is in the head; on a phone what ends the work is under the thumb.
  var begins = el("div", { class: "anim-head-tools" }, [samples, dice, undo, redo]), ends = el("div", { class: "anim-head-ends" }, [whole, see, el("button", { type: "button", id: "anim-cancel", class: "link", text: t("ui.common.cancel"), onclick: m.ui.leave }), done]);
  var phone = window.matchMedia("(max-width: 820px)"), headBar = m.ui.dialog.querySelector(".ps-head");
  function seats() { if (!m.ui.isOpen()) { phone.removeEventListener("change", seats); return; } m.ui.setTitle(t(phone.matches ? "ui.animation.titleShort" : stored && !how.made ? "ui.animation.editTitle" : "ui.animation.newTitle")); m.ui.setFoot(phone.matches ? [ends] : []); if (!phone.matches) headBar.insertBefore(ends, headBar.querySelector(".ps-close")); }
  headBar.insertBefore(begins, headBar.querySelector(".ps-close")); seats(); phone.addEventListener("change", seats);

  // ---- what is kept: only what differs from the usual, and what was written there and is not changed
  function tidy(v) {
    var out = {}, s = animSettings(v), counts = /<count>|<bar>/.test(v.text || ""), old = before[v.was] || { as: {}, now: {} };
    function written(key) { return old.as[key] !== undefined && old.now[key] === v[key]; }
    ANIM_KEYS.forEach(function (key) {
      var text = v[key] === undefined ? "" : ANIM_TIMES.indexOf(key) >= 0 ? animWritten(v[key]) : String(v[key]);
      if (text) out[key] = text;
    });
    out.show = s.show;
    if (v.frames) ["text", "in", "in-time", "in-sound", "from", "cursor", "track", "while", "cycle", "colors", "stay", "end", "count-sound", "out", "out-time"].forEach(function (key) { delete out[key]; });
    else {
      delete out.frames; delete out.speed; delete out.still;
      if (s.comes !== "slide" && s.goes !== "slide") { delete out.from; delete out.track; }
      if (s.comes !== "typewriter" && s.goes !== "typewriter") delete out.cursor;
      if (s.comes === "none") { delete out["in-time"]; delete out["in-sound"]; }
      if (s.goes === "none") delete out["out-time"];
      if (s.does === "none") { delete out["while"]; delete out.cycle; delete out.colors; }
      if (!counts) { delete out.end; delete out["count-sound"]; }
      if (s.goes === "fade" && !written("out")) delete out.out;
      if (s.stay === 3000 && !written("stay")) delete out.stay;
      out["in"] = s.comes;
    }
    if (s.show !== "bossbar") { delete out.color; delete out.overlay; delete out.progress; }
    if (!animMillis(v.after, 0) && !written("after")) delete out.after;
    if (s.times === 1 && !written("times")) delete out.times;
    Object.keys(out).forEach(function (key) {
      if (written(key)) out[key] = String(old.as[key]);
      else if (before[v.was] && old.as[key] === undefined && ((key === "in" && !v["in"]) || (key === "show" && old.now.show === v.show))) delete out[key]; // nor was it written
    });
    return out;
  }
  // They become actions one after another. What the last one says about waiting holds for all of them.
  function result() {
    return m.lines.map(function (v, at) {
      var fields = tidy(v), out = { show: fields.show }, old = (before[v.was] || { as: {} }).as;
      function shared(key, now, common) { // now: "" for what the plugin does anyway
        var text = old[key] !== undefined && animWord(old[key]) === (now || common) ? String(old[key]) : now;
        if (text) out[key] = text;
      }
      shared("to", seen.to, "player");
      if (seen.only) out.view_permission = seen.only;
      shared("if-busy", seen.busy, "replace");
      Object.assign(out, fields);
      shared("wait", at < m.lines.length - 1 || !waits ? "false" : "", "true");
      return { was: v.was, fields: out };
    });
  }
  function finish() { // it stays open until the draft has it, so that nothing is lost when that does not work
    if (done.disabled) return;
    done.disabled = true; m.ui.say(null);
    how.done(result(), { kept: function () { saved = true; m.ui.close(); }, failed: function (error) { done.disabled = false; if (m.ui.isOpen()) m.ui.say(error); } });
  }

  // ---- undo and redo: the whole state, a step for each thing that was changed
  function snapshot() { return JSON.stringify({ lines: m.lines, waits: waits, seen: seen }); }
  function remember(what) {
    var now = snapshot();
    if (now === mark) return;
    if (!mark) { mark = now; return; }
    if (!what || what !== marked) past.push([mark, m.cur, m.tab]);
    if (past.length > 200) past.shift();
    marked = what || ""; mark = now; future = [];
    clearTimeout(remember.timer); remember.timer = setTimeout(function () { marked = ""; }, 900); // a slider that is pulled is one step
    buttons();
  }
  function step(from, to) {
    var go = from.pop(), focus = document.activeElement && document.activeElement.id;
    if (!go) return;
    to.push([mark, go[1], go[2]]); // both ways lead to where it was changed
    mark = go[0]; marked = "";
    var got = JSON.parse(mark);
    m.lines = got.lines; waits = got.waits; seen = got.seen; m.cur = Math.min(go[1], m.lines.length - 1); m.tab = go[2];
    drawSide(); build(); buttons(); m.deck.play(0); send(); // the frames are drawn into the page that is there
    if (/^anim-tab-/.test(focus)) focus = "anim-tab-" + m.tab;
    if (focus && document.getElementById(focus)) document.getElementById(focus).focus({ preventScroll: true }); else m.panel.focus({ preventScroll: true });
  }
  function buttons() { undo.disabled = !past.length; redo.disabled = !future.length; }
  function keys(event) {
    var key = String(event.key).toLowerCase(); // a field that is filled in by the browser sends one without a key
    if (key === " " && dialogHasKeys(m.ui.dialog.parentNode) && !popover && !/^(INPUT|TEXTAREA|SELECT|BUTTON)$/.test(event.target.tagName) && !(event.target.closest && event.target.closest("[role=option], .select-control"))) { event.preventDefault(); m.deck.toggle(); return; }
    if (!dialogHasKeys(m.ui.dialog.parentNode) || !(event.ctrlKey || event.metaKey) || event.altKey || (key !== "z" && key !== "y")) return;
    event.preventDefault();
    if (key === "y" || event.shiftKey) step(future, past); else step(past, future);
  }
  document.addEventListener("keydown", keys);

  // ---- after every change
  function build() {
    m.scene = animScene(m.lines);
    m.scale = 0;
    m.drawLines();
    m.deck.refresh();
    Array.prototype.forEach.call(head.querySelectorAll(".anim-line-words"), function (node, at) { if (m.lines[at]) node.textContent = wordsOf(m.lines[at]); });
    whole.textContent = ""; whole.appendChild(explorerActionIcon("user")); whole.appendChild(el("span", { text: seenBy() })); whole.appendChild(explorerActionIcon("chevron"));
    var one = m.scene.lines[m.cur], empty = !m.scene.lines.some(function (some) { return !some.empty; }), over = one.width * one.size > GameScreen.W, long = false;
    if (!over && /%player_name%/.test(line().text || "")) { // the longest name a player can have
      var name = ANIM_SAMPLES.player_name;
      ANIM_SAMPLES.player_name = "Wwwwwwwwwwwwwwww";
      long = animLine(line()).width * one.size > GameScreen.W;
      ANIM_SAMPLES.player_name = name;
    }
    var words = empty ? t("ui.animation.note.empty") : liveSays ? liveSays : over ? t("ui.animation.note.wide")
      : long ? t("ui.animation.note.longName") : live && m.scene.lasts > SHOW_LONGEST ? t("ui.show.minute") : "", help = over && !empty && !liveSays ? remedy(one) : null;
    if (note.textContent !== words + (help ? help[0] : "")) {
      note.textContent = words;
      if (help) note.appendChild(el("button", { type: "button", id: "anim-remedy", class: "link", text: help[0], onclick: function () { help[1](); drawSide(); changed("", "all"); m.panel.focus({ preventScroll: true }); } }));
    }
    note.classList.toggle("is-warn", !empty && (over || !!liveSays));
    done.disabled = empty;
    if (byHand()) m.drawRows();
  }
  // What helps a text that is too long: a place that enlarges it less, or letting it pass by.
  function remedy(one) {
    var v = line(), used = m.lines.map(function (some) { return some.show || "actionbar"; });
    var place = ANIM_ONE.filter(function (id) { return used.indexOf(id) < 0 && one.width * ANIM_PLACES[id] <= GameScreen.W && ANIM_PLACES[id] < one.size; })[0];
    if (place) return [t("ui.animation.note.move", { place: animPlaceName(place).toLowerCase() }), function () { v.show = place; }];
    return byHand() ? null : [t("ui.animation.note.pass"), function () { v["in"] = v.out = "slide"; v.stay = "0s"; v["in-time"] = v["out-time"] = ""; v["while"] = ""; }];
  }
  // Another look for the chosen text, none twice until all were seen.
  function surprise() {
    if (byHand()) { m.setByHand(false); }
    if (!mixes.length) mixes = ANIM_MIXES.slice().sort(function () { return Math.random() - .5; });
    var one = mixes.pop(), v = line();
    ["in-time", "cycle", "out-time", "from", "track"].forEach(function (key) { v[key] = ""; });
    v["in"] = one[0]; v["while"] = one[1]; v.out = one[2]; v.colors = one[3] || ""; v.cursor = one[4] || "";
    if (animSettings(v).stay < 2000) v.stay = "3s";
    drawSide(); changed("", "all");
  }
  // what: a slider or a field whose moves are one step of Undo; see_: the part to be seen ("in", "while", "out", "hold")
  function changed(what, see_) { m.ui.say(null); build(); remember(what); if (see_) watch(see_); send(); }
  function begin(name) { // when a part of the chosen line begins
    var one = m.scene.lines[m.cur], found = one.phases.filter(function (phase) { return phase.name === name; })[0];
    return one.from + (found ? found.from : 0);
  }
  function watch(name) {
    if (name === "hold") { m.deck.hold(Math.min(begin("while") + 50, m.scene.lasts)); return; }
    var from = Math.max(0, begin(name) - (name === "out" ? 400 : name === "while" ? 100 : 0));
    if (systemReducesMotion()) m.deck.seek(from + 400); else m.deck.play(name === "all" ? 0 : from);
  }

  // Something else is tried on the screen while the mouse rests on it.
  var trying = 0;
  function tryOut(node, make, name) {
    var on = false;
    node.addEventListener("pointermove", function (event) { // not what comes to stand under a mouse that rests, as when the dialog opens
      if (on || event.pointerType !== "mouse" || systemReducesMotion()) return;
      on = true;
      clearTimeout(trying);
      trying = setTimeout(function () {
        tried = animScene(make());
        var one = tried.lines[Math.min(m.cur, tried.lines.length - 1)], phase = one.phases.filter(function (some) { return some.name === name; })[0];
        m.deck.peek(name && phase ? Math.max(0, one.from + phase.from - (name === "out" ? 400 : name === "while" ? 100 : 0)) : 0);
      }, 110);
    });
    node.addEventListener("pointerleave", function () { on = false; clearTimeout(trying); if (tried) { tried = null; m.deck.unpeek(); } });
  }
  function settle() { clearTimeout(trying); tried = null; m.deck.unpeek(0); }
  function withChange(change) { return function () { return m.lines.map(function (v, at) { return at === m.cur ? Object.assign({}, v, change) : v; }); }; }

  // ---- the time: a row for each line, a block for each part
  function choose(at, to) {
    if (at !== m.cur) { m.cur = at; m.picked = 0; m.chosen = []; }
    m.tab = to; drawSide(); build();
  }
  function gallery() { m.tab = "starts"; drawSide(); build(); var box = document.getElementById("anim-search"); if (box && !phone.matches) box.focus({ preventScroll: true }); }
  function drawnWords() { var v = line(), drawn = byHand() ? animDrawnFrom(v.frames) : null; return !!(drawn && drawn.made.draw); }
  function edit() { choose(m.cur, drawnWords() ? "whole" : "text"); if (!stored) focusWords(); else document.getElementById("anim-tab-" + m.tab).focus({ preventScroll: true }); }
  function dropLine() { m.lines.splice(m.cur, 1); m.cur = Math.max(0, m.cur - 1); m.chosen = []; if (m.tab !== "starts") m.tab = "text"; drawSide(); changed("", "all"); m.deck.time.querySelectorAll(".anim-line-name")[m.cur].focus({ preventScroll: true }); }
  function more(small) { // small: only the plus, beside the texts
    var words = t("ui.animation.another");
    var button = el("button", { type: "button", id: small ? "anim-more-side" : "anim-more", class: small ? "link icon-btn anim-line-more" : "anim-line-name is-add", title: small ? words : null, "aria-label": small ? words : null, "data-key": "more", "aria-haspopup": "dialog", onclick: function () {
      if (popover && popover.anchor === button) { popover.close(true); return; }
      var used = m.lines.map(function (v) { return v.show || "actionbar"; });
      openPopover(button, words, [el("strong", { text: t("ui.animation.anotherWhere") }), el("div", { class: "text-choices" }, Object.keys(ANIM_PLACES).filter(function (id) { return used.indexOf(id) < 0; }).map(function (id) {
        return el("button", { type: "button", class: "text-choice", "data-place": id, text: animPlaceName(id), onclick: function () { popover.close(); add(id); } });
      }))]);
      popover && m.ui.dialog.parentNode.querySelector(".popover .text-choice").focus({ preventScroll: true });
    } }, [explorerActionIcon("plus"), small ? null : el("span", { text: words })]);
    return button;
  }
  function fresh() { // what a new text says until somebody writes there
    return { title: t("animation.fresh.title"), subtitle: t("animation.fresh.subtitle"),
      actionbar: t("animation.fresh.actionbar"), bossbar: t("animation.fresh.bossbar") };
  }
  function add(id) {
    var v = { show: id, text: fresh()[id], "in": id === "bossbar" ? "none" : "fade" };
    if (id === "bossbar") v.out = "none"; // a bar comes and goes at once in the game
    m.lines.push(v); m.cur = m.lines.length - 1; m.tab = "text";
    drawSide(); changed("", "all"); focusWords();
  }
  function focusWords() { var area = document.getElementById("anim-text"); if (area && window.matchMedia("(pointer: fine)").matches) { area.focus({ preventScroll: true }); area.select(); } }

  // ---- in the real game, while it is made: played for one player, and again after every change
  function send() {
    if (!live) return;
    clearTimeout(liveTimer);
    liveTimer = setTimeout(function () {
      if (done.disabled && !saved) return; // there is nothing in it
      api("/api/show/try", { method: "POST", body: { player: viewer, actions: result().map(function (one) { return { type: "animation", fields: one.fields }; }) } }).then(function () { liveNote(""); }, function (error) {
        if (!live || !m.ui.isOpen()) return;
        if (error && error.status === 429) { send(); return; } // too many at once: this one a moment later
        if (error && error.status === 422) { liveNote(str(error.message)); return; } // a mistake in it, until it is corrected
        stopLive(); m.ui.say(error);
      });
    }, 500);
  }
  function liveNote(words) { if (liveSays !== words) { liveSays = words; build(); } }
  function stopLive() { // in the game too: a countdown of an hour does not go on there
    api("/api/show/stop", { method: "POST", body: { player: viewer } }).catch(function () { /* it ends by itself */ });
    clearTimeout(liveTimer); live = false; liveSays = ""; see.setAttribute("aria-pressed", "false"); nameLive(t("ui.show.button")); withIcon(see, "play"); see.title = "";
  }
  function nameLive(words) { setButtonLabel(see, words); see.setAttribute("aria-label", words); } // on a phone it is only an icon
  function showLive() {
    if (live) { stopLive(); return; }
    function begin_(name) {
      viewer = name; live = true;
      see.setAttribute("aria-pressed", "true");
      nameLive(name === people.you ? t("ui.show.playingYou") : t("ui.show.playing", { name: name })); withIcon(see, "play");
      see.title = t("ui.animation.liveTitle");
      send(); m.deck.play(0);
    }
    if (people.you) begin_(people.you); else showPeople(see, people.players, begin_);
  }
  api("/api/show").then(function (who) {
    if (!m.ui.isOpen()) return;
    people = who;
    if (who.you && who.you !== ANIM_SAMPLES.player_name) { ANIM_SAMPLES.player_name = who.you; build(); }
    see.hidden = !who.you && !who.players.length;
  }).catch(function () { /* then there is only the simulation */ });
  // What only a real run knows stands there by its name, as in the game while it is made.
  function runValues() {
    var place = textPlaceHere(currentActionSlot()), values = ((wiki.reference || {}).values || []).filter(function (one) { return place.run && one.group === "trigger"; });
    ANIM_RUN = {};
    place.own.concat(values).map(function (one) { return one.id; }).concat(place.some || []).forEach(function (id) { ANIM_RUN[id] = "<" + id + ">"; });
  }
  if (!wiki.reference) loadReference().then(function () { if (m.ui.isOpen()) { runValues(); build(); if (m.tab === "starts") drawSide(); } }).catch(function () { /* values without an example stay as they are written */ });

  function pages() {
    return byHand() ? [["text", t("ui.animation.tab.frames")], ["whole", t("ui.animation.tab.whole")]]
      : [["text", t("ui.animation.tab.text")], ["in", t("ui.animation.tab.in")], ["while", t("ui.animation.tab.while")], ["out", t("ui.animation.tab.out")]];
  }
  function placeIcon(place) { return explorerActionIcon({ title: "placeTitle", subtitle: "placeSubtitle", bossbar: "placeBar" }[place] || "placeAction"); }
  function wordsOf(v) { // what a text says, without its codes
    var drawn = v.frames ? animDrawnFrom(v.frames) : null, all = drawn && drawn.words ? [drawn.words] : v.frames ? animFrameLines(v.frames).map(function (one) { return one.text; }) : [String(v.text || "").split("\n")[0]];
    return all.map(function (one) { return animSay(one).trim(); }).sort(function (a, b) { return b.length - a.length; })[0] || "";
  }
  // The mouse on a line, wherever it is named, frames its text on the screen.
  function point(node, place) {
    node.addEventListener("pointerenter", function (event) { if (event.pointerType === "mouse") m.deck.frame(place); });
    node.addEventListener("pointerleave", function () { m.deck.frame(null); });
  }
  function shown(at) { // a line that was chosen is to be seen, also where the time stands still at another moment
    var one = m.scene.lines[at];
    if (!m.deck.playing()) m.deck.seek(byHand() ? m.frameAt(m.picked) : Math.max(one.from, Math.min(begin("while") + 50, m.scene.lasts)));
    m.deck.flash();
  }
  function drawHead(s) {
    var had = document.activeElement && head.contains(document.activeElement) && document.activeElement.id;
    head.textContent = "";
    if (m.tab === "starts") { head.appendChild(m.searchBox()); head.appendChild(m.quiet("anim-edit", "pencil", t("ui.animation.examples.edit"), edit)); }
    else {
      head.appendChild(el("div", { class: "anim-lines", role: "group", "aria-label": t("ui.animation.lines") }, m.lines.map(function (v, at) {
        var place = v.show || "actionbar", button = el("button", { type: "button", id: "anim-line-" + at, class: "anim-line", "aria-pressed": String(at === m.cur), title: t("ui.animation.editLine", { place: animPlaceName(place) }), onclick: function () { choose(at, m.tab); shown(at); } },
          [placeIcon(place), el("span", { class: "anim-line-text" }, [el("span", { class: "anim-line-place", text: animPlaceName(place) }), el("span", { class: "anim-line-words", text: wordsOf(v) })])]);
        point(button, place);
        return button;
      })));
      if (m.lines.length < 4) head.appendChild(more(true));
    }
    if (had && document.getElementById(had)) document.getElementById(had).focus({ preventScroll: true });
  }
  function drawSide() {
    var all = pages(), v = line(), s = animSettings(v), first = animLine(v).parts[0], top = m.panel.scrollTop, starts_ = m.tab === "starts";
    if (!starts_ && !all.some(function (page) { return page[0] === m.tab; })) m.tab = "text";
    var mine = m.panel.dataset.of === (starts_ ? "starts" : m.cur + m.tab + byHand());
    clearTimeout(trying); if (tried) { tried = null; m.deck.unpeek(); }
    m.ui.dialog.classList.toggle("is-gallery", starts_);
    samples.setAttribute("aria-pressed", String(starts_));
    drawHead(s);
    m.tabs.textContent = ""; m.panel.textContent = "";
    m.tabs.setAttribute("role", starts_ ? "group" : "tablist"); m.tabs.setAttribute("aria-label", starts_ ? t("ui.animation.examples.group") : t("ui.animation.tabs"));
    if (starts_) m.groupChips(); else all.forEach(function (one_) {
      m.tabs.appendChild(el("button", { type: "button", role: "tab", id: "anim-tab-" + one_[0], class: "detail-tab" + (m.tab === one_[0] ? " active" : ""), "aria-selected": String(m.tab === one_[0]), tabindex: m.tab === one_[0] ? "0" : "-1", text: one_[1], onclick: function () { var id = one_[0]; choose(m.cur, id); document.getElementById("anim-tab-" + id).focus({ preventScroll: true }); if (id === "in" || id === "while" || id === "out") watch(id); } }));
    });
    m.panel.classList.toggle("is-frames", !starts_ && byHand() && m.tab === "text");
    (starts_ ? m.startsPage() : m.tab === "whole" ? m.wholePage(v, s) : byHand() ? m.framesPage(v) : m.tab === "in" ? comesPage(v, s, first) : m.tab === "while" ? staysPage(v, s, first) : m.tab === "out" ? goesPage(v, s, first) : textPage(v, s)).forEach(function (node) { if (node) m.panel.appendChild(node); });
    decorateSelects(m.panel.querySelectorAll("select"));
    m.panel.dataset.of = starts_ ? "starts" : m.cur + m.tab + byHand();
    m.panel.scrollTop = mine ? top : 0;
  }
  m.tabs.addEventListener("keydown", function (event) {
    var all = Array.prototype.slice.call(m.tabs.children), to = all.indexOf(document.activeElement) + (event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0);
    if ((event.key !== "ArrowRight" && event.key !== "ArrowLeft") || !all[to]) return;
    event.preventDefault(); all[to].click();
  });

  function placeGroup(v, s) {
    var nodes = [m.picker("anim-show", t("ui.animation.place"), Object.keys(ANIM_PLACES).map(function (id) {
      return [id, id !== s.show && m.lines.some(function (one) { return (one.show || "actionbar") === id; }) ? t("ui.animation.swap", { place: animPlaceName(id) }) : animPlaceName(id)];
    }), s.show, function (id) {
      var other = m.lines.filter(function (one) { return one !== v && (one.show || "actionbar") === id; })[0];
      if (other) other.show = s.show; // two of them change places
      v.show = id;
      drawSide(); changed("", "hold");
      var again = m.panel.querySelector(".select-control button"); if (again) again.focus({ preventScroll: true });
    })];
    if (s.show === "bossbar") {
      var bars = el("div", { class: "anim-bars", role: "group", "aria-label": t("ui.animation.bar.colour") }), counts = animLine(v).counts;
      ["yellow", "green", "blue", "red", "purple", "pink", "white"].forEach(function (colour) {
        var tile = el("button", { type: "button", id: "anim-bar-" + colour, class: "anim-blend", title: t("ui.animation.barColour." + colour), "aria-label": t("ui.animation.barColour." + colour), "aria-pressed": String((v.color || "yellow") === colour), onclick: function () {
          Array.prototype.forEach.call(bars.children, function (some) { some.setAttribute("aria-pressed", String(some === tile)); });
          v.color = colour; changed("");
        } });
        tile.style.background = GameScreen.BARS[colour];
        bars.appendChild(tile);
      });
      nodes.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.bar.colour") }), bars]));
      nodes.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.bar.notches") }), m.segments("anim-notches", t("ui.animation.bar.notches"), [["", t("ui.animation.none"), "none"]].concat([6, 10, 12, 20].map(function (n) { return ["notched_" + n, String(n)]; })), v.overlay || "", function (id) { v.overlay = id; changed(""); })]));
      nodes.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.bar.length") }), m.segments("anim-progress", t("ui.animation.bar.length"), [["", counts ? t("ui.animation.bar.counts") : t("ui.animation.bar.full"), "usual"]].concat(counts ? [] : [["drain", t("ui.animation.bar.drain")]], [["fill", t("ui.animation.bar.fill")]]), v.progress === "1" || (counts && v.progress === "drain") ? "" : v.progress || "", function (id) { v.progress = id; changed("", "all"); })]));
    }
    return m.group("", nodes);
  }
  function seenBy() { return alone || seen.to === "everyone" ? t("ui.animation.seen.everyone") : seen.to === "server" ? t("ui.animation.seen.server") : state.kind === "commands" ? t("ui.animation.seen.typed") : t("ui.animation.seen.player"); }
  // For all the lines together: who sees them, and how they go with what else happens. They are one thing to whoever sees them.
  function wholeBox() {
    if (popover && popover.anchor === whole) { popover.close(true); return; }
    var box = el("div", { class: "anim-whole-box" });
    function fill(focus) {
      box.textContent = "";
      box.appendChild(seenGroup(fill));
      box.appendChild(m.group("", [m.toggle("anim-wait", t("ui.animation.waits"), waits, function (on) { waits = on; remember(""); }),
        el("div", { class: "anim-under" }, [el("span", { text: t("ui.animation.busy") }), m.segments("anim-busy", t("ui.animation.busy"), [["", t("registry.option.if-busy.replace"), "replace"], ["wait", t("registry.option.if-busy.wait")], ["skip", t("registry.option.if-busy.skip")]], seen.busy, function (id) { seen.busy = id; remember(""); })])]));
      if (focus) document.getElementById(focus).focus({ preventScroll: true });
    }
    openPopover(whole, t("ui.animation.wholeTitle"), [box]);
    fill();
    popover.place();
    var first = box.querySelector("[aria-pressed=true], input");
    if (first) first.focus({ preventScroll: true });
  }
  function seenGroup(again) {
    var nodes = [];
    if (alone) nodes.push(m.hint(t("ui.animation.seen.alone")));
    else nodes.push(m.segments("anim-to", t("ui.animation.seen.label"), [["", state.kind === "commands" ? t("ui.animation.seen.typed") : t("ui.animation.seen.player"), "player"], ["server", t("ui.animation.seen.server")], ["everyone", t("ui.animation.seen.everyone")]], seen.to, function (id) {
      seen.to = id; changed(""); again("anim-to-" + (id || "player"));
    }));
    if (seen.to || alone || seen.only) {
      var only = m.oneLine("anim-only", seen.only, function (text) { seen.only = text.trim(); changed("only"); });
      only.placeholder = t("ui.animation.seen.anybody");
      nodes.push(m.row(t("ui.animation.seen.only"), "anim-only", only));
    }
    return m.group(t("ui.animation.seen.label"), nodes);
  }
  function lineGroup(v, s) { // when this line begins, and how often
    var nodes = [];
    if (m.lines.length > 1) nodes.push(m.slider("anim-after", t("ui.animation.after"), 0, 10000, 50, animMillis(v.after, 0), function (ms) { v.after = animSpan(ms); changed("after"); }, function () { watch("all"); }));
    nodes.push(m.stepper("anim-times", t("ui.animation.plays"), 1, 999999, s.times, function (n) { return tn("ui.animation.times", n); }, function (n) { v.times = n > 1 ? String(n) : ""; changed("times"); }));
    return m.group("", nodes);
  }
  function textPage(v, s) {
    var words = [m.textBox("anim-text", v.text || "", t("ui.animation.tab.text"), function (text) { v.text = text; changed("text", "hold"); }), m.hint(t("ui.animation.linesHint"))];
    if (/<count>|<bar>/.test(v.text || "")) words.push(tokens());
    var endless = /<count>|<bar>/.test(v.text || "") && s.stay > 300000;
    return [m.group("", words), placeGroup(v, s), lineGroup(v, s), el("div", { class: "anim-links" }, [m.quiet("anim-apart", "pencil", t("ui.animation.frame.draw"), m.apart, endless)]), endless ? m.hint(t("ui.animation.frame.tooLong")) : null];
  }
  function tokens() { // what a countdown can put into its text
    function put(token) {
      return el("button", { type: "button", class: "anim-token", text: token, onclick: function () { var area = document.getElementById("anim-text"); textApply(area, textInsert(area.value, area.selectionStart, area.selectionEnd, token)); } });
    }
    return el("p", { class: "anim-hint anim-tokens" }, [put("<count>"), el("span", { text: t("ui.animation.token.count") }), put("<bar>"), el("span", { text: t("ui.animation.token.bar") })]);
  }

  function comesPage(v, s, first) {
    var nodes = [], ms = first ? first.ends[0] : 0;
    if (s.comes !== "none") {
      nodes.push(m.slider("anim-in-time", t("ui.animation.in.time"), 100, 5000, 50, ms, function (n) { v["in-time"] = animSpan(n); changed("in-time"); }, function () { watch("in"); }));
      if (s.comes === "typewriter") nodes.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.in.cursor") }), m.segments("anim-cursor", t("ui.animation.in.cursor"), [["", t("ui.animation.none"), "none"], ["_", "_", "line"], ["▌", "▌", "block"], ["|", "|", "bar"]], s.cursor, function (sign) { v.cursor = sign; changed("", "in"); })]));
      if (s.comes === "slide") nodes.push(sideRow(v, s, "in"), trackRow(v));
      nodes.push(m.soundRow("in-sound", s.comes === "words" ? t("ui.animation.in.soundWord") : s.comes === "slide" || s.comes === "fade" ? t("ui.animation.in.sound") : t("ui.animation.in.soundLetter"), "in"));
    }
    return [m.group("", [m.kinds("in", ANIM_WAYS, s.comes, function (id) { return animWayName(id); }, t("ui.animation.in.label"))]), nodes.length ? m.group("", nodes) : null];
  }
  function sideRow(v, s, part) {
    var words = part === "in" ? t("ui.animation.in.from") : t("ui.animation.out.to"), left = part === "in" ? s.fromLeft : !s.fromLeft;
    return el("div", { class: "anim-row" }, [el("span", { text: words }), m.segments("anim-from", words, [["left", t("ui.animation.left")], ["right", t("ui.animation.right")]], left ? "left" : "right", function (id) { v.from = (id === "left") === (part === "in") ? "left" : ""; changed("", part); })]);
  }
  function trackRow(v) { return m.toggle("anim-track", t("ui.animation.track"), v.track === "dots", function (on) { v.track = on ? "dots" : ""; changed("", "in"); }); }

  function staysPage(v, s, first) {
    var counts = /<count>|<bar>/.test(v.text || ""), look = [], stay = [], colours = s.colours;
    if (s.does === "colors") {
      var ready = ANIM_BLENDS.filter(function (one) { return one[1].join() === colours.join(); })[0], blends = el("div", { class: "anim-blends", role: "group", "aria-label": t("ui.animation.colours") });
      ANIM_BLENDS.forEach(function (one) {
        var words = t("ui.animation.blend." + one[0]), swatch_ = el("button", { type: "button", id: "anim-blend-" + one[0], class: "anim-blend", title: words, "aria-label": words, "aria-pressed": String(ready === one), onclick: function () { settle(); v.colors = one[1].join(", "); drawSide(); changed("", "while"); document.getElementById("anim-blend-" + one[0]).focus({ preventScroll: true }); } });
        swatch_.style.background = "linear-gradient(90deg, " + (one[1].length ? one[1] : [0, 1, 2, 3, 4, 5, 6].map(function (at) { return mcRainbowAt(at / 6); })).join(", ") + ")";
        if (ready !== one) tryOut(swatch_, withChange({ colors: one[1].join(", ") }), "while");
        blends.appendChild(swatch_);
      });
      look.push(blends, ownColours(v, colours.length ? colours.slice() : ["#22d3ee", "#a78bfa", "#f472b6"], !ready));
    }
    if (s.does === "shine" || s.does === "sparkle") look.push(colourRow(v, t("ui.animation.look.light"), colours[0] || "#ffffff"));
    if (s.does === "lights") look.push(colourRow(v, t("ui.animation.look.second"), colours[0] || "#ffffff"));
    if (s.does === "blink") {
      look.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.look.alternates") }), m.segments("anim-blink", t("ui.animation.look.alternates"), [["off", t("ui.animation.look.hidden")], ["colour", t("ui.animation.look.colour")]], colours.length ? "colour" : "off", function (id) { v.colors = id === "colour" ? "#ffffff" : ""; drawSide(); changed("", "while"); })]));
      if (colours.length) look.push(colourRow(v, t("ui.animation.look.second"), colours[0]));
    }
    if (s.does !== "none") {
      var usual = { shine: 0, colors: 2000, sparkle: 1200, pulse: 1400, blink: 800, lights: 800, glitch: 1200 }[s.does] || (first ? Math.min((first.letters.length + 6) * ANIM_TICK, first.stay) + 900 : 2000);
      var label = { shine: t("ui.animation.cycle.shine"), colors: t("ui.animation.cycle.colors"), sparkle: t("ui.animation.cycle.sparkle"), pulse: t("ui.animation.cycle.pulse"), blink: t("ui.animation.cycle.blink"), lights: t("ui.animation.cycle.lights"), glitch: t("ui.animation.cycle.glitch") }[s.does];
      look.push(m.slider("anim-cycle", label, 200, 6000, 50, s.cycle || usual, function (n) { v.cycle = animSpan(n); changed("cycle"); if (!m.deck.playing()) m.deck.play(begin("while")); }, function () { /* it is seen while it is pulled */ }));
      if (s.does === "blink" && (s.cycle || usual) < 350) look.push(m.hint(t("ui.animation.look.flashes")));
    }
    stay.push(m.slider("anim-stay", counts ? t("ui.animation.stay.counts") : t("ui.animation.stay.time"), counts ? 1000 : 0, counts ? 60000 : 10000, counts ? 1000 : 50, first ? first.stay : s.stay, function (n) { v.stay = animSpan(n); changed("stay"); }, function () { watch("while"); }));
    stay.push(m.toggle("anim-count", t("ui.animation.stay.countDown"), counts, function (on) {
      if (on) { v.text = (v.text || "").split("\n").map(function (one) { return one + " <count>"; }).join("\n"); v.stay = animSpan(Math.max(5000, Math.round(s.stay / 1000) * 1000)); }
      else { v.text = v.text.replace(/ ?<b>(?:<count>|<bar>)<\/b>| ?<count>| ?<bar>/g, ""); v.end = ""; v["count-sound"] = ""; }
      drawSide(); changed("", "while"); document.getElementById("anim-count").focus({ preventScroll: true });
    }));
    if (counts) {
      stay.push(m.row(t("ui.animation.stay.end"), "anim-end", m.oneLine("anim-end", v.end || "", function (text) { v.end = text; changed("end"); m.deck.seek(Math.min(m.scene.lasts, begin(text ? "end" : "out") + 50)); })));
      stay.push(m.soundRow("count-sound", t("ui.animation.stay.sound"), "while"));
    }
    return [m.group("", [m.kinds("while", ANIM_LOOKS, s.does, animLookName, t("ui.animation.look.label"))]), look.length ? m.group("", look) : null, m.group("", stay)];
  }
  function colourRow(v, label, now) { return el("div", { class: "anim-row" }, [el("span", { text: label }), m.swatch(now, label, function (c) { v.colors = c; changed("colour"); if (!m.deck.playing()) m.deck.play(begin("while")); })]); }
  function ownColours(v, own_, on) {
    var box = el("div", { class: "anim-swatches" });
    function keep(again) { v.colors = own_.join(", "); if (again) drawSide(); changed(again ? "" : "colour", again ? "while" : ""); }
    own_.forEach(function (colour, place) { box.appendChild(m.swatch(colour, t("ui.animation.colourNo", { n: place + 1 }), function (c) { own_[place] = c; keep(false); })); });
    if (on && own_.length > 2) box.appendChild(el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.colourLess"), title: t("ui.animation.colourLess"), onclick: function () { own_.pop(); keep(true); } }, [explorerActionIcon("minimize")]));
    if (own_.length < 6) box.appendChild(el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.colourMore"), title: t("ui.animation.colourMore"), onclick: function () { own_.push("#fde047"); keep(true); } }, [explorerActionIcon("plus")]));
    return el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.coloursOwn") }), box]);
  }

  function goesPage(v, s, first) {
    var nodes = [];
    if (s.goes !== "none") nodes.push(m.slider("anim-out-time", t("ui.animation.out.time"), 100, 5000, 50, first ? first.ends[3] - first.ends[2] : 0, function (n) { v["out-time"] = animSpan(n); changed("out-time"); }, function () { watch("out"); }));
    if (s.goes === "slide") nodes.push(sideRow(v, s, "out"), trackRow(v));
    return [m.group("", [m.kinds("out", ANIM_WAYS, s.goes, function (id) { return animWayName(id, true); }, t("ui.animation.out.label"))]), nodes.length ? m.group("", nodes) : null];
  }

  runValues();
  m.panel.tabIndex = -1;
  m.scene = animScene(m.lines);
  drawSide();
  m.deck.start(t("ui.screen.label"));
  build(); remember(""); buttons(); began = mark;
  if (systemReducesMotion()) m.deck.seek(animWhole(m.scene)); else m.deck.play(0); // standing still it shows the whole text, not the empty beginning
  (document.getElementById(m.tab === "starts" ? "anim-search" : "anim-tab-" + m.tab) || m.panel).focus({ preventScroll: true });
}
