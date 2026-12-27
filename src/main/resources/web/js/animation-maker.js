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

// A canvas for letters of the game on the page: sharp where the screen can show whole pixels of it, never smaller than read.
function animGrain() { var dpr = window.devicePixelRatio || 1; return dpr < 1.4 ? 1.4 : Math.max(2, Math.round(1.4 * dpr)) / dpr; } // how large a pixel of the game is there
function animPaper(wide, high) {
  var dpr = window.devicePixelRatio || 1, unit = Math.max(2, Math.round(1.4 * dpr)), shown = animGrain(), canvas = el("canvas", { "aria-hidden": "true" }), pen = canvas.getContext("2d");
  canvas.width = wide * unit; canvas.height = high * unit;
  canvas.style.width = wide * shown + "px"; canvas.style.height = high * shown + "px";
  if (dpr < 1.4) canvas.style.imageRendering = "auto";
  pen.scale(unit, unit);
  return { canvas: canvas, pen: pen };
}
// What an example looks like at its moment, small: its texts under each other, without the enlargement of titles. A text that
// is wider than the picture goes on in the next line, as long as there is room for one.
function animPicture(pen, one, wide) {
  var scene = animScene(one.lines), when = one.seen, time = when, rows = [], high = 0;
  if (typeof when !== "number") {
    var line = scene.lines[when[0]], phase = when[1] === "frame" ? line.phases[when[2]] : line.phases.filter(function (some) { return some.name === when[1]; })[0];
    time = line.from + phase.from + (when[1] === "frame" ? 0 : Math.floor((phase.to - phase.from) * when[2]));
  }
  var shown = scene.at(time);
  if (when[3] !== undefined) shown.title = scene.at(scene.lines[when[3]].from + 1500).title; // a title that is over before the bar is
  function add(it, place) {
    var letters = it.letters.slice(), on = scene.lines.filter(function (some) { return some.s.show === place; })[0];
    while (letters.length && letters[0].c === " ") letters.shift();
    while (letters.length && letters[letters.length - 1].c === " ") letters.pop();
    if (!letters.length) return;
    var lines = [letters], room = wide, slides = on.s.track || (on.s.comes === "slide" && when[1] !== "while");
    if (GameScreen.length(letters) - letters[0].x > wide && !slides) { // a long text goes on in the next line, and the lines are about as long as each other
      for (var many = GameScreen.wrap(letters, room).length; GameScreen.wrap(letters, room - 4).length === many;) room -= 4;
      lines = GameScreen.wrap(letters, room);
    }
    lines.forEach(function (line, at) { rows.push([line, 12, at === lines.length - 1 && place === "bossbar" ? it : null]); });
    if (place === "bossbar") rows[rows.length - 1][1] = 19;
  }
  shown.bars.forEach(function (bar) { add(bar, "bossbar"); });
  ANIM_ONE.forEach(function (place) { if (shown[place]) add(shown[place], place); });
  rows = rows.filter(function (row) { high += row[1]; return high <= 38; });
  high = rows.reduce(function (all, row) { return all + row[1]; }, 0);
  var y = Math.floor((36 - high) / 2) + 4;
  rows.forEach(function (row) {
    var from = row[0][0].x, to = GameScreen.length(row[0]);
    GameScreen.write(pen, row[0], Math.floor((wide - (to - from)) / 2) - from, y, 1);
    if (row[2]) GameScreen.bar(pen, row[2], (wide - 100) >> 1, y + 9, 100);
    y += row[1];
  });
}

// The name of a kind, written in the game's letters the way that kind looks: it says what it does without moving.
function animSign(kind, id, name) {
  var cells = animLetters([{ t: name, color: "#cbd3de" }]), n = cells.length, half = name.indexOf(" ") > 0 ? name.indexOf(" ") : n >> 1, seen = 0;
  function tint(how) { cells.forEach(function (cell, at) { if (cell.c !== " ") cell.color = how(at, seen++) || cell.color; }); }
  function dim(part) { return animMix("#0a0d12", "#cbd3de", part); }
  if (kind === "while") {
    if (id === "shine") tint(function (at) { var near = 1 - Math.abs(at - n / 2 + .5) / 3; return animMix("#8b93a1", "#ffffff", Math.max(0, near)); });
    if (id === "colors") tint(function (at) { return mcRainbowAt(at / n); });
    if (id === "wave") tint(function (at) { return dim(.4 + .6 * Math.abs(Math.cos(at / n * Math.PI * 2))); });
    if (id === "fill") tint(function (at) { return at < Math.ceil(n / 2) ? "#55ff55" : ""; });
    if (id === "sparkle") tint(function (at, nth) { return nth % 4 === 1 ? "#ffffff" : nth % 4 === 2 ? "#ffe9a8" : "#d9a520"; });
    if (id === "pulse") tint(function (at) { return dim(.38 + .62 * Math.abs(Math.cos(at / (n - 1) * Math.PI))); });
    if (id === "blink") tint(function (at) { return at < half ? "" : dim(.34); });
    if (id === "lights") tint(function (at, nth) { return nth % 2 ? "#ffb938" : "#ffffff"; });
    if (id === "glitch") tint(function (at, nth) { return nth % 5 === 1 ? "#22d3ee" : nth % 5 === 3 ? "#f05252" : ""; });
  } else {
    var going = kind === "out";
    if (id === "typewriter") { if (going) tint(function (at) { return at > n - 4 ? dim(.34) : ""; }); else cells.push({ c: "_", color: "#ffffff" }); }
    if (id === "words") tint(function (at) { return at < half ? "#ffffff" : dim(.42); });
    if (id === "sweep") tint(function (at) { var past = half + 1 - at; if (going) past = -past; return past < 0 ? dim(going && past > -2 ? .5 : .3) : animMix("#ffffff", "#aab3c0", Math.min(1, past / 3)); });
    if (id === "gather") tint(function (at) { return dim(.45 + .55 * (1 - Math.abs(at - (n - 1) / 2) / (n / 2))); });
    if (id === "scatter") tint(function (at, nth) { return nth % 3 === 1 ? dim(.34) : ""; });
    if (id === "decode") cells = cells.concat(animLetters([{ t: " " + (going ? "?#%" : "%#?"), color: "#4ade80" }]).map(function (cell, at) { cell.color = [cell.color, "#4ade80", animMix("#0a0d12", "#4ade80", .7), animMix("#0a0d12", "#4ade80", .45)][at]; return cell; }));
    if (id === "unfold") tint(function (at) { return dim(1 - .72 * Math.abs(at - (n - 1) / 2) / (n / 2)); });
    if (id === "slide") { var arrows = animLetters([{ t: going ? "<<<" : "<<<" }]); arrows.forEach(function (cell, at) { cell.color = dim([.8, .55, .32][at]); }); cells = going ? arrows.reverse().concat({ c: " ", color: "#ffffff" }, cells) : cells.concat({ c: " ", color: "#ffffff" }, arrows); }
    if (id === "fade") tint(function (at) { var part = at / (n - 1); return dim(.3 + .7 * (going ? 1 - part : part)); });
  }
  GameScreen.put(cells);
  if (kind !== "while" && id === "gather") cells.forEach(function (cell, at) { cell.x += 4 * at; });
  var paper = animPaper(GameScreen.length(cells) + 1, 16);
  GameScreen.write(paper.pen, cells, 0, 5, 1);
  return paper.canvas;
}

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
  var lines = stored ? stored.map(function (one) { return taken(one.fields, one.was); }) : starts()[0].lines.map(function (v, at) { return taken(v, at ? undefined : how.was); });
  var waits = !how.made && animWord(end.wait) !== "false"; // what did not move did not hold up the next action either
  var cur = how.at || 0, tab = how.tab || (stored ? "text" : "starts"), picked = 0, asLines = false, mixes = [], some = ""; // some: the group of examples that is looked at
  var scene = null, tried = null, saved = false, past = [], future = [], mark = "", marked = "", began = "", people = null, viewer = "", live = false, liveSays = "", liveTimer = 0, scale = 0;
  var ui = presetFrame("anim-overlay", function () {
    if (live) stopLive();
    clearTimeout(trying); document.removeEventListener("keydown", keys); deck.stop();
    ANIM_RUN = {}; animMaker = null;
  }, function () { // nothing that was made is lost by a key pressed too soon
    if (!animMaker.changed()) return false;
    showConfirmDialog({ title: how.editing ? t("ui.animation.discard.edited") : t("ui.animation.discard.new"), message: t("ui.animation.discard.message"), confirmLabel: t("ui.animation.discard.yes"), cancelLabel: t("ui.animation.discard.no"), danger: true, onConfirm: function () { ui.close(); } });
    return true;
  });
  animMaker = { changed: function () { return !saved && mark !== began; } };
  ui.dialog.classList.add("anim-dialog");
  ui.setTitle(stored && !how.made ? t("ui.animation.editTitle") : t("ui.animation.newTitle"));
  function line() { return lines[cur]; }
  function own() { return !!line().frames; }

  // ---- the head: another look by chance, undo and redo
  var dice = el("button", { type: "button", id: "anim-dice", class: "link anim-quiet", title: t("ui.animation.surpriseTitle"), onclick: function () { surprise(); } }, [explorerActionIcon("dice"), el("span", { text: t("ui.animation.surprise") })]);
  dice.setAttribute("aria-label", dice.textContent);
  var undo = tool("undo", t("ui.animation.undo"), function () { step(past, future); }), redo = tool("redo", t("ui.animation.redo"), function () { step(future, past); });
  function tool(name, words, act) { return el("button", { type: "button", id: "anim-" + name, class: "link icon-btn", "aria-label": words, title: words, onclick: act }, [explorerActionIcon(name)]); }
  ui.dialog.querySelector(".ps-head").insertBefore(el("div", { class: "anim-head-tools" }, [dice, undo, redo]), ui.dialog.querySelector(".ps-close"));

  // ---- the screen and the time under it
  var deck = gameDeck({
    id: "anim", again: true, name: "animation",
    lasts: function () { return (tried || scene).lasts; }, at: function (time) { return (tried || scene).at(time); }, sounds: function () { return (tried || scene).sounds(); },
    pressed: function (place) {
      var at = lines.map(function (v) { return v.show || "actionbar"; }).indexOf(place);
      if (at < 0) return false;
      choose(at, "text");
      var area = document.getElementById("anim-text");
      if (area && window.matchMedia("(pointer: fine)").matches) area.focus({ preventScroll: true });
      return true;
    }
  });
  var tabs = el("div", { class: "detail-tabs anim-tabs", role: "tablist", "aria-label": t("ui.animation.tabs") }), panel = el("div", { class: "anim-panel", role: "tabpanel" });
  var side = el("div", { class: "anim-side" }, [tabs, panel]);
  ui.setBody("anim-body", [deck.node, side]);
  var note = el("p", { class: "anim-note", role: "status" });
  var see = withIcon(el("button", { type: "button", id: "anim-live", class: "link anim-quiet", "aria-pressed": "false", text: t("ui.show.button"), hidden: true, onclick: function () { showLive(); } }), "play");
  var done = withIcon(el("button", { type: "button", id: "anim-done", class: "primary", text: how.editing ? t("ui.animation.save") : t("ui.animation.add"), onclick: finish }), how.editing ? "check" : "plus");
  ui.setFoot([see, note, el("button", { type: "button", id: "anim-cancel", class: "link", text: t("ui.common.cancel"), onclick: ui.leave }), done]);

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
    return lines.map(function (v, at) {
      var fields = tidy(v), out = { show: fields.show }, old = (before[v.was] || { as: {} }).as;
      function shared(key, now, common) { // now: "" for what the plugin does anyway
        var text = old[key] !== undefined && animWord(old[key]) === (now || common) ? String(old[key]) : now;
        if (text) out[key] = text;
      }
      shared("to", seen.to, "player");
      if (seen.only) out.view_permission = seen.only;
      shared("if-busy", seen.busy, "replace");
      Object.assign(out, fields);
      shared("wait", at < lines.length - 1 || !waits ? "false" : "", "true");
      return { was: v.was, fields: out };
    });
  }
  function finish() { // it stays open until the draft has it, so that nothing is lost when that does not work
    if (done.disabled) return;
    done.disabled = true; ui.say(null);
    how.done(result(), { kept: function () { saved = true; ui.close(); }, failed: function (error) { done.disabled = false; if (ui.isOpen()) ui.say(error); } });
  }

  // ---- undo and redo: the whole state, a step for each thing that was changed
  function state_() { return JSON.stringify({ lines: lines, waits: waits, seen: seen }); }
  function remember(what) {
    var now = state_();
    if (now === mark) return;
    if (!mark) { mark = now; return; }
    if (!what || what !== marked) past.push([mark, cur, tab]);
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
    lines = got.lines; waits = got.waits; seen = got.seen; cur = Math.min(go[1], lines.length - 1); tab = go[2];
    build(); drawSide(); buttons(); deck.play(0); send();
    if (/^anim-tab-/.test(focus)) focus = "anim-tab-" + tab;
    if (focus && document.getElementById(focus)) document.getElementById(focus).focus({ preventScroll: true }); else panel.focus({ preventScroll: true });
  }
  function buttons() { undo.disabled = !past.length; redo.disabled = !future.length; }
  function keys(event) {
    var key = String(event.key).toLowerCase(); // a field that is filled in by the browser sends one without a key
    if (!dialogHasKeys(ui.dialog.parentNode) || !(event.ctrlKey || event.metaKey) || event.altKey || (key !== "z" && key !== "y")) return;
    event.preventDefault();
    if (key === "y" || event.shiftKey) step(future, past); else step(past, future);
  }
  document.addEventListener("keydown", keys);

  // ---- after every change
  function build() {
    scene = animScene(lines);
    scale = 0;
    drawLines();
    deck.refresh();
    var one = scene.lines[cur], empty = !scene.lines.some(function (some) { return !some.empty; }), over = one.width * one.size > GameScreen.W, long = false;
    if (!over && /%player_name%/.test(line().text || "")) { // the longest name a player can have
      var name = ANIM_SAMPLES.player_name;
      ANIM_SAMPLES.player_name = "Wwwwwwwwwwwwwwww";
      long = animLine(line()).width * one.size > GameScreen.W;
      ANIM_SAMPLES.player_name = name;
    }
    var words = empty ? t("ui.animation.note.empty") : liveSays ? liveSays : over ? t("ui.animation.note.wide")
      : long ? t("ui.animation.note.longName") : live && scene.lasts > SHOW_LONGEST ? t("ui.show.minute") : "", help = over && !empty && !liveSays ? remedy(one) : null;
    if (note.textContent !== words + (help ? help[0] : "")) {
      note.textContent = words;
      if (help) note.appendChild(el("button", { type: "button", id: "anim-remedy", class: "link", text: help[0], onclick: function () { help[1](); drawSide(); changed("", "all"); panel.focus({ preventScroll: true }); } }));
    }
    note.classList.toggle("is-warn", !empty && (over || !!liveSays));
    done.disabled = empty;
  }
  // What helps a text that is too long: a place that enlarges it less, or letting it pass by.
  function remedy(one) {
    var v = line(), used = lines.map(function (some) { return some.show || "actionbar"; });
    var place = ANIM_ONE.filter(function (id) { return used.indexOf(id) < 0 && one.width * ANIM_PLACES[id] <= GameScreen.W && ANIM_PLACES[id] < one.size; })[0];
    if (place) return [t("ui.animation.note.move", { place: animPlaceName(place).toLowerCase() }), function () { v.show = place; }];
    return own() ? null : [t("ui.animation.note.pass"), function () { v["in"] = v.out = "slide"; v.stay = "0s"; v["in-time"] = v["out-time"] = ""; v["while"] = ""; }];
  }
  // Another look for the chosen text, none twice until all were seen.
  function surprise() {
    if (own()) { frames_(false); }
    if (!mixes.length) mixes = ANIM_MIXES.slice().sort(function () { return Math.random() - .5; });
    var one = mixes.pop(), v = line();
    ["in-time", "cycle", "out-time", "from", "track"].forEach(function (key) { v[key] = ""; });
    v["in"] = one[0]; v["while"] = one[1]; v.out = one[2]; v.colors = one[3] || ""; v.cursor = one[4] || "";
    if (animSettings(v).stay < 2000) v.stay = "3s";
    drawSide(); changed("", "all");
  }
  // what: a slider or a field whose moves are one step of Undo; see_: the part to be seen ("in", "while", "out", "hold")
  function changed(what, see_) { ui.say(null); build(); remember(what); if (see_) watch(see_); send(); }
  function begin(name) { // when a part of the chosen line begins
    var one = scene.lines[cur], found = one.phases.filter(function (phase) { return phase.name === name; })[0];
    return one.from + (found ? found.from : 0);
  }
  function watch(name) {
    if (name === "hold") { deck.hold(Math.min(begin("while") + 50, scene.lasts)); return; }
    var from = Math.max(0, begin(name) - (name === "out" ? 400 : name === "while" ? 100 : 0));
    if (prefersReducedMotion()) deck.seek(from + 400); else deck.play(name === "all" ? 0 : from);
  }

  // Something else is tried on the screen while the mouse rests on it.
  var trying = 0;
  function tryOut(node, make, name) {
    var on = false;
    node.addEventListener("pointermove", function (event) { // not what comes to stand under a mouse that rests, as when the dialog opens
      if (on || event.pointerType !== "mouse" || prefersReducedMotion()) return;
      on = true;
      clearTimeout(trying);
      trying = setTimeout(function () {
        tried = animScene(make());
        var one = tried.lines[Math.min(cur, tried.lines.length - 1)], phase = one.phases.filter(function (some) { return some.name === name; })[0];
        deck.peek(name && phase ? Math.max(0, one.from + phase.from - (name === "out" ? 400 : name === "while" ? 100 : 0)) : 0);
      }, 110);
    });
    node.addEventListener("pointerleave", function () { on = false; clearTimeout(trying); if (tried) { tried = null; deck.unpeek(); } });
  }
  function settle() { clearTimeout(trying); tried = null; deck.unpeek(0); }
  function withChange(change) { return function () { return lines.map(function (v, at) { return at === cur ? Object.assign({}, v, change) : v; }); }; }

  // ---- the time: a row for each line, a block for each part
  function choose(at, to) {
    if (at !== cur) { cur = at; picked = 0; }
    tab = to; drawSide(); build();
  }
  function drawLines() {
    var old = deck.time.querySelectorAll(".anim-line-name, .anim-track, .anim-more"), total = scale || scene.lasts || 1, held = deck.time.contains(document.activeElement) && document.activeElement.dataset.key;
    Array.prototype.forEach.call(old, function (node) { node.remove(); });
    ui.dialog.style.setProperty("--rows", String(Math.min(4, lines.length + 1)));
    lines.forEach(function (v, at) {
      var one = scene.lines[at], track = el("div", { class: "anim-track" + (at === cur ? " is-on" : "") });
      deck.time.appendChild(el("button", { type: "button", class: "anim-line-name", "data-key": "line" + at, "data-name": animPlaceName(one.s.show), "aria-pressed": String(at === cur), text: animPlaceName(one.s.show), onclick: function () { choose(at, tab === "starts" ? "text" : tab); } }));
      if (one.own && deckWide() * one.round / total / one.phases.length < 9) { // too many frames for a block each
        track.appendChild(put(el("button", { type: "button", class: "anim-block is-frame" + (at === cur ? " is-on" : ""), title: animMoves(v), "data-key": "frames" + at, text: fits(animMoves(v), one.lasts, total) ? animMoves(v) : "", onclick: function (event) {
          var box = event.currentTarget.getBoundingClientRect(), when = (event.clientX - box.left) / box.width * one.round;
          picked = Math.max(0, one.phases.filter(function (phase) { return phase.from <= when; }).length - 1); choose(at, "text"); deck.seek(frameAt(picked));
        } }), one.from, one.lasts, total));
        deck.time.appendChild(track); deck.time.appendChild(el("span", { class: "anim-more" }));
        return;
      }
      var rounds = Math.min(one.s.times, Math.max(1, Math.floor(60 / Math.max(1, one.phases.length))));
      for (var round = 0; round < rounds; round++) one.phases.forEach(function (phase, place) { track.appendChild(block(v, at, one, phase, round, place, total)); });
      if (rounds < one.s.times) track.appendChild(rest(one, rounds, total));
      deck.time.appendChild(track);
      deck.time.appendChild(el("span", { class: "anim-more" }));
    });
    if (lines.length < 4) deck.time.appendChild(more());
    held = held && deck.time.querySelector("[data-key=\"" + held + "\"]");
    if (held) held.focus({ preventScroll: true });
  }
  function put(node, from, lasts, total) { node.style.left = from / total * 100 + "%"; node.style.width = lasts / total * 100 + "%"; return node; }
  function deckWide() { return Math.max(60, deck.ruler.clientWidth - 12); }
  var ruler = document.createElement("canvas").getContext("2d");
  function fits(words, lasts, total) { // half a word says nothing: a block that is too narrow stays empty, and its title says it
    ruler.font = "11.5px " + getComputedStyle(ui.dialog).fontFamily;
    return ruler.measureText(words).width + 8 <= deckWide() * lasts / total;
  }
  function rest(one, rounds, total) { return put(el("span", { class: "anim-block is-rest", text: "\u00d7" + one.s.times }), one.from + one.round * rounds, one.round * (one.s.times - rounds), total); }
  function blockWords(v, one, phase) {
    if (phase.name === "frame") return String(phase.part + 1);
    if (phase.name === "in") return animWayName(one.s.comes);
    if (phase.name === "out") return animWayName(one.s.goes, true);
    if (phase.name === "end") return t("ui.animation.timeUp");
    return one.parts[phase.part].counts ? (one.s.does === "none" ? t("ui.animation.countdown") : animLookName(one.s.does)) : animLookName(one.s.does);
  }
  function block(v, at, one, phase, round, place, total) {
    var from = one.from + one.round * round + phase.from, lasts = phase.to - phase.from, frame = phase.name === "frame", words = blockWords(v, one, phase);
    var on = at === cur && (frame ? tab === "text" && phase.part === picked : phase.name === tab || (phase.name === "end" && tab === "while"));
    var node = el("button", { type: "button", class: "anim-block is-" + phase.name + (on ? " is-on" : ""), title: words + ", " + animSeconds(lasts), "data-key": at + phase.name + phase.part + "-" + round, tabindex: round || phase.part > 0 ? "-1" : "0", onclick: function (event) {
      if (node.dataset.moved) { delete node.dataset.moved; event.preventDefault(); return; }
      if (frame) { picked = phase.part; choose(at, "text"); deck.seek(from); return; }
      choose(at, phase.name === "end" ? "while" : phase.name); watch(phase.name === "end" ? "while" : phase.name);
    } }, [el("span", { text: fits(words, lasts, total) ? words : "" })]);
    put(node, from, lasts, total);
    if (lines.length > 1) node.addEventListener("pointerdown", function (event) { pull(event, node, at, null, 0); });
    if (!frame && phase.name !== "end" && !round) {
      var grip = el("span", { class: "anim-grip", "aria-hidden": "true" });
      grip.addEventListener("pointerdown", function (event) { event.stopPropagation(); pull(event, node, at, phase.name, lasts); });
      grip.addEventListener("click", function (event) { event.stopPropagation(); });
      node.appendChild(grip);
    }
    return node;
  }
  // Pulls the edge of a block (how long that part takes) or, with several lines, the block itself (when the line begins). The
  // scale stands still meanwhile, or the block would run away under the hand.
  function pull(event, node, at, name, lasted) {
    if (event.button) return;
    var track = node.parentNode, wide = track.clientWidth, total = scene.lasts, began = event.clientX, was = animMillis(lines[at].after, 0), moved = false, v = lines[at];
    var stops = [0, total]; // edges of the other lines, which the hand finds by itself
    scene.lines.forEach(function (one, place) { if (place !== at) one.phases.slice(0, 40).forEach(function (phase) { stops.push(one.from + phase.from, one.from + phase.to); }); });
    var edge = scene.lines[at].from + (name ? scene.lines[at].phases.filter(function (phase) { return phase.name === name; })[0].to : 0), whole = scene.lines[at].lasts;
    if (name) event.preventDefault();
    node.setPointerCapture(event.pointerId);
    function near(time) { var best = null; stops.forEach(function (stop) { if (Math.abs(stop - time) * wide / total < 6 && (best === null || Math.abs(stop - time) < Math.abs(best - time))) best = stop; }); return best; }
    function move(next) {
      var by = (next.clientX - began) * total / wide;
      if (!moved && Math.abs(next.clientX - began) < 4) return;
      if (!moved) { moved = true; ui.dialog.classList.add("is-pulling"); if (at !== cur || (name && tab !== name)) { cur = at; if (name) tab = name; drawSide(); } deck.pause(); }
      if (name) {
        var found = near(edge + by), ms = animTicks(lasted + (found === null ? by : found - edge));
        if (name === "while" && scene.lines[at].counts) ms = Math.max(1000, Math.round(ms / 1000) * 1000);
        ms = Math.max(name === "while" ? 0 : ANIM_TICK, ms);
        v[name === "while" ? "stay" : name + "-time"] = animSpan(ms);
      } else {
        var start = Math.max(0, was + by), at1 = near(start), at2 = near(start + whole);
        start = at1 !== null ? at1 : at2 !== null ? at2 - whole : start;
        v.after = animSpan(Math.max(0, animTicks(start)));
      }
      scene = animScene(lines); scale = total; drawLines(); deck.refresh();
      var says = deck.time.querySelectorAll(".anim-track")[at], now = says && (name ? says.querySelector(".is-" + name + " > span") : says.querySelector(".anim-block > span"));
      if (now) now.textContent = animSeconds(name ? animMillis(v[name === "while" ? "stay" : name + "-time"], 0) : animMillis(v.after, 0));
      deck.seek(Math.min(scene.lasts, name ? edge - lasted / 2 : scene.lines[at].from));
    }
    function up() {
      document.removeEventListener("pointermove", move); document.removeEventListener("pointerup", up); document.removeEventListener("pointercancel", up);
      ui.dialog.classList.remove("is-pulling");
      if (!moved) return;
      node.dataset.moved = "1";
      var least = lines.reduce(function (all, one) { return Math.min(all, animMillis(one.after, 0)); }, Infinity);
      if (least) lines.forEach(function (one) { one.after = animSpan(animMillis(one.after, 0) - least); }); // one of them begins at once
      drawSide(); changed("", name || "all");
      if (!ui.dialog.contains(document.activeElement)) panel.focus({ preventScroll: true });
    }
    document.addEventListener("pointermove", move); document.addEventListener("pointerup", up); document.addEventListener("pointercancel", up);
  }
  function more() {
    var words = t("ui.animation.another");
    var button = el("button", { type: "button", id: "anim-more", class: "anim-line-name is-add", "data-key": "more", "aria-haspopup": "dialog", onclick: function () {
      if (popover && popover.anchor === button) { popover.close(true); return; }
      var used = lines.map(function (v) { return v.show || "actionbar"; });
      openPopover(button, words, [el("strong", { text: t("ui.animation.anotherWhere") }), el("div", { class: "text-choices" }, Object.keys(ANIM_PLACES).filter(function (id) { return used.indexOf(id) < 0; }).map(function (id) {
        return el("button", { type: "button", class: "text-choice", "data-place": id, text: animPlaceName(id), onclick: function () { popover.close(); add(id); } });
      }))]);
      popover && ui.dialog.parentNode.querySelector(".popover .text-choice").focus({ preventScroll: true });
    } }, [explorerActionIcon("plus"), el("span", { text: words })]);
    return button;
  }
  function fresh() { // what a new text says until somebody writes there
    return { title: t("animation.fresh.title"), subtitle: t("animation.fresh.subtitle"),
      actionbar: t("animation.fresh.actionbar"), bossbar: t("animation.fresh.bossbar") };
  }
  function add(id) {
    var v = { show: id, text: fresh()[id], "in": id === "bossbar" ? "none" : "fade" };
    if (id === "bossbar") v.out = "none"; // a bar comes and goes at once in the game
    lines.push(v); cur = lines.length - 1; tab = "text";
    drawSide(); changed("", "all"); words_();
  }
  function words_() { var area = document.getElementById("anim-text"); if (area && window.matchMedia("(pointer: fine)").matches) { area.focus({ preventScroll: true }); area.select(); } }

  // ---- in the real game, while it is made: played for one player, and again after every change
  function send() {
    if (!live) return;
    clearTimeout(liveTimer);
    liveTimer = setTimeout(function () {
      if (done.disabled && !saved) return; // there is nothing in it
      api("/api/show/try", { method: "POST", body: { player: viewer, actions: result().map(function (one) { return { type: "animation", fields: one.fields }; }) } }).then(function () { liveNote(""); }, function (error) {
        if (!live || !ui.isOpen()) return;
        if (error && error.status === 429) { send(); return; } // too many at once: this one a moment later
        if (error && error.status === 422) { liveNote(str(error.message)); return; } // a mistake in it, until it is corrected
        stopLive(); ui.say(error);
      });
    }, 500);
  }
  function liveNote(words) { if (liveSays !== words) { liveSays = words; build(); } }
  function stopLive() { // in the game too: a countdown of an hour does not go on there
    api("/api/show/stop", { method: "POST", body: { player: viewer } }).catch(function () { /* it ends by itself */ });
    clearTimeout(liveTimer); live = false; liveSays = ""; see.setAttribute("aria-pressed", "false"); setButtonLabel(see, t("ui.show.button")); withIcon(see, "play"); see.title = "";
  }
  function showLive() {
    if (live) { stopLive(); return; }
    function begin_(name) {
      viewer = name; live = true;
      see.setAttribute("aria-pressed", "true");
      setButtonLabel(see, name === people.you ? t("ui.show.playingYou") : t("ui.show.playing", { name: name })); withIcon(see, "play");
      see.title = t("ui.animation.liveTitle");
      send(); deck.play(0);
    }
    if (people.you) begin_(people.you); else showPeople(see, people.players, begin_);
  }
  api("/api/show").then(function (who) {
    if (!ui.isOpen()) return;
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
  if (!wiki.reference) loadReference().then(function () { if (ui.isOpen()) { runValues(); build(); if (tab === "starts") drawSide(); } }).catch(function () { /* values without an example stay as they are written */ });

  // ---- the settings, a page for each part ------------------------------------------------------------------------------------
  function group(label, nodes) { return el("section", { class: "anim-group" }, [label ? el("h3", { text: label }) : null].concat(nodes)); }
  function hint(words) { return el("p", { class: "anim-hint", text: words }); }
  function segments(id, label, options, value, pick) {
    var box = el("div", { class: "anim-seg", role: "group", "aria-label": label });
    options.forEach(function (option) {
      box.appendChild(el("button", { type: "button", id: id + "-" + (option[2] || option[0] || "none"), text: option[1], "aria-pressed": String(option[0] === value), onclick: function (event) {
        Array.prototype.forEach.call(box.children, function (one) { one.setAttribute("aria-pressed", String(one === event.currentTarget)); });
        pick(option[0]);
      } }));
    });
    return box;
  }
  function row(label, forId, control) { return el("div", { class: "anim-row" }, [el("label", { for: forId, text: label }), control]); }
  function toggle(id, label, on, flip) {
    var button = el("button", { type: "button", id: id, class: "switch" + (on ? " on" : ""), role: "switch", "aria-checked": String(on), onclick: function () {
      on = !on; button.classList.toggle("on", on); button.setAttribute("aria-checked", String(on)); flip(on);
    } }, [el("span", { class: "switch-label", text: label }), el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })])]);
    return button;
  }
  // A time: pulled along the slider, or typed as it is meant ("2", "800ms", "5m"): the slider's end is no limit.
  function slider(id, label, low, high, step_, value, slide, after) {
    var input = el("input", { type: "range", id: id, class: "anim-range", min: String(low), max: String(high), step: String(step_), value: String(Math.min(high, value)) });
    var says = el("input", { type: "text", id: id + "-value", class: "anim-value", value: animSeconds(value), "aria-label": label, autocomplete: "off", spellcheck: "false" });
    function paint() { input.style.setProperty("--done", Math.max(0, Math.min(100, (input.value - low) / (high - low) * 100)) + "%"); }
    input.addEventListener("input", function () { value = Number(input.value); paint(); says.value = animSeconds(value); slide(value); });
    input.addEventListener("change", function () { after(); });
    says.addEventListener("focus", function () { says.select(); });
    says.addEventListener("keydown", function (event) { if (event.key === "Enter") { event.preventDefault(); says.blur(); } });
    says.addEventListener("change", function () {
      var ms = animMillis(typedTime(says.value));
      if (ms !== undefined) { value = Math.max(Math.min(low, ANIM_TICK), Math.min(ANIM_LONGEST, step_ >= 1000 ? Math.max(1000, Math.round(ms / 1000) * 1000) : animTicks(ms))); input.value = String(value); paint(); slide(value); after(); }
      says.value = animSeconds(value);
    });
    paint();
    return el("div", { class: "anim-slider" }, [el("div", { class: "anim-slider-head" }, [el("label", { for: id, text: label }), says]), input]);
  }
  function typedTime(text) { // the page's own words for seconds, minutes, hours and days, or the first letters of them
    var typed = text.trim().toLowerCase(), bare = typed.replace(/[^\d.,:]+$/, ""), rest = typed.slice(bare.length).trim();
    var unit = rest && rest !== "ms" ? [["s", t("ui.animation.seconds", { n: "" })]].concat([["s", "seconds"], ["m", "minutes"], ["h", "hours"], ["d", "days"]].map(function (one) {
      return [one[0], t("ui.overview.unit." + one[1], { count: 2 })];
    })).filter(function (one) { return one[1].replace(/\d/g, "").trim().toLowerCase().indexOf(rest) === 0; })[0] : null;
    return unit ? bare + unit[0] : text;
  }
  // How often: one more, one less, or typed.
  function stepper(id, label, low, high, value, words, set) {
    var says = el("input", { type: "text", id: id, class: "anim-value", value: words(value), inputmode: "numeric", "aria-label": label, autocomplete: "off", spellcheck: "false" });
    function to(next) { value = Math.max(low, Math.min(high, next)); says.value = words(value); less.disabled = value <= low; more_.disabled = value >= high; set(value); }
    var less = el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.less") + ": " + label, disabled: value <= low, onclick: function () { to(value - 1); } }, [explorerActionIcon("minimize")]);
    var more_ = el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.more") + ": " + label, disabled: value >= high, onclick: function () { to(value + 1); } }, [explorerActionIcon("plus")]);
    says.addEventListener("focus", function () { says.select(); });
    says.addEventListener("keydown", function (event) {
      if (event.key === "Enter") { event.preventDefault(); says.blur(); }
      if (event.key === "ArrowUp" || event.key === "ArrowDown") { event.preventDefault(); to(value + (event.key === "ArrowUp" ? 1 : -1)); }
    });
    says.addEventListener("change", function () { var typed = parseInt(says.value.replace(/\D+/g, ""), 10); if (typed) to(typed); else says.value = words(value); });
    return el("div", { class: "anim-row" }, [el("label", { for: id, text: label }), el("div", { class: "anim-stepper" }, [less, says, more_])]);
  }
  function swatch(colour, label, pick) {
    var input = el("input", { type: "color", class: "anim-swatch", value: colour, "aria-label": label, title: label });
    input.addEventListener("input", function () { pick(input.value); });
    return input;
  }
  function picker(id, label, options, value, pick) { // a select in a row
    var select = el("select", { id: id }, options.map(function (one) { return el("option", { value: one[0], text: one[1], selected: one[0] === value }); }));
    select.addEventListener("change", function () { pick(select.value); });
    return row(label, id, select);
  }
  function textBox(id, value, label, change) {
    var area = el("textarea", { id: id, class: "field-textarea", rows: "3", spellcheck: "false", "aria-label": label });
    area.value = value;
    area.addEventListener("input", function () { change(area.value); });
    return el("div", { class: "field-control" }, [textTools(area, function () { return textPlaceHere(currentActionSlot()); }), area]);
  }
  function oneLine(id, value, change) { var input = el("input", { type: "text", id: id, value: value, autocomplete: "off", spellcheck: "false" }); input.addEventListener("input", function () { change(input.value); }); return input; }
  function soundRow(key, label, see_) {
    var names = animSoundNames(), now = line()[key] || "";
    if (now && !names.some(function (one) { return one[0] === now; })) names.push([now, now]);
    return picker("anim-" + key, label, names, now, function (id) {
      line()[key] = id;
      if (id) { GameSound.on(true); GameSound.play(id, 1); }
      changed("", see_);
    });
  }

  // The kinds of a part, by name. The name shows what it does; the mouse on it plays it on the screen.
  function kinds(part, all, now, name, label) {
    var box = el("div", { class: "anim-kinds", role: "group", "aria-label": label });
    all.forEach(function (id) {
      var change = {};
      change[part] = id;
      if (part !== "while") change[part + "-time"] = ""; else { change.cycle = ""; change.colors = ""; }
      var button = el("button", { type: "button", id: "anim-" + part + "-" + id, class: "anim-kind", "aria-pressed": String(id === now), "aria-label": name(id), title: name(id), onclick: function () {
        settle();
        Object.assign(line(), change);
        drawSide(); changed("", id === "none" && part === "out" ? "out" : part);
        var again = document.getElementById("anim-" + part + "-" + id);
        if (again) again.focus({ preventScroll: true });
      } }, [animSign(part, id, name(id))]);
      if (id !== now) tryOut(button, withChange(change), part);
      box.appendChild(button);
    });
    return box;
  }

  function pages() {
    var starts = ["starts", t("ui.animation.tab.examples")];
    return own() ? [starts, ["text", t("ui.animation.tab.frames")], ["whole", t("ui.animation.tab.whole")]]
      : [starts, ["text", t("ui.animation.tab.text")], ["in", t("ui.animation.tab.in")], ["while", t("ui.animation.tab.while")], ["out", t("ui.animation.tab.out")]];
  }
  function drawSide() {
    var all = pages(), v = line(), s = animSettings(v), first = animLine(v).parts[0], top = panel.scrollTop;
    if (!all.some(function (page) { return page[0] === tab; })) tab = "text";
    var mine = panel.dataset.of === cur + tab + own();
    clearTimeout(trying); if (tried) { tried = null; deck.unpeek(); }
    tabs.textContent = ""; panel.textContent = "";
    all.forEach(function (one_) {
      tabs.appendChild(el("button", { type: "button", role: "tab", id: "anim-tab-" + one_[0], class: "detail-tab" + (tab === one_[0] ? " active" : ""), "aria-selected": String(tab === one_[0]), tabindex: tab === one_[0] ? "0" : "-1", text: one_[1], onclick: function () { var id = one_[0]; choose(cur, id); document.getElementById("anim-tab-" + id).focus({ preventScroll: true }); if (id === "in" || id === "while" || id === "out") watch(id); } }));
    });
    (tab === "starts" ? startsPage() : tab === "whole" ? wholePage(v, s) : own() ? framesPage(v) : tab === "in" ? comesPage(v, s, first) : tab === "while" ? staysPage(v, s, first) : tab === "out" ? goesPage(v, s, first) : textPage(v, s)).forEach(function (node) { if (node) panel.appendChild(node); });
    decorateSelects(panel.querySelectorAll("select"));
    panel.dataset.of = cur + tab + own();
    panel.scrollTop = mine ? top : 0;
  }
  tabs.addEventListener("keydown", function (event) {
    var all = Array.prototype.slice.call(tabs.children), to = all.indexOf(document.activeElement) + (event.key === "ArrowRight" ? 1 : event.key === "ArrowLeft" ? -1 : 0);
    if ((event.key !== "ArrowRight" && event.key !== "ArrowLeft") || !all[to]) return;
    event.preventDefault(); all[to].click();
  });

  // Whoever has written something keeps it: an example gives its way to move, its place and its colours, not its words.
  var lent = Object.create(null), ready = null; // lent: words in the colours of an example, and as they were written
  function said(v) { var drawn = v.frames ? animDrawnFrom(v.frames) : null, words = drawn ? drawn.words : v.text || ""; return lent[words] === undefined ? words : lent[words]; }
  function written() {
    if (!ready) {
      ready = Object.create(null);
      var first = fresh();
      Object.keys(first).forEach(function (id) { ready[first[id]] = true; });
      animExamples().forEach(function (one) { one.lines.forEach(function (v) { if (v.text) ready[v.text] = true; }); });
    }
    return lines.filter(function (v) {
      var drawn = v.frames ? animDrawnFrom(v.frames) : null;
      return drawn ? drawn.words.trim() && drawn.words !== drawn.made.words : !v.frames && v.text && v.text.trim() && !ready[v.text];
    });
  }
  function dressed(example) {
    var left = written(), out = example.lines.map(function (v) { return Object.assign({}, v); }), given = [];
    function place(v) { return v.show || "actionbar"; }
    function suits(at, own_) { var made = example.made[at]; return !given[at] && (!made || (made.draw && !/<count>|<bar>/.test(said(own_)))); } // drawn ones cannot count
    function wear(at, own_) {
      var words = said(own_), made = example.made[at], v = out[at], text = animDress(made ? words.replace(/\n/g, " ") : words, made ? made.words : v.text);
      given[at] = true; left.splice(left.indexOf(own_), 1);
      if (own_.was !== undefined) v.was = own_.was;
      lent[text] = words; // the next example begins with what was written, not with what this one made of it
      if (made) { v.frames = made.draw(text); return; }
      v.text = text;
      if (/<count>|<bar>/.test(words)) { v.stay = own_.stay || "3s"; if (own_.end) v.end = own_.end; } // how long it counts was their word too
    }
    out.forEach(function (v, at) { var own_ = left.filter(function (one) { return place(one) === place(v) && suits(at, one); })[0]; if (own_) wear(at, own_); });
    out.forEach(function (v, at) { if (left.length && suits(at, left[0])) wear(at, left[0]); });
    left.forEach(function (one) { // more than the example has room for: they stay as they are
      var used = out.map(place), free = [place(one)].concat(Object.keys(ANIM_PLACES).slice(1), "title").filter(function (id) { return used.indexOf(id) < 0; })[0];
      if (free) out.push(one.frames ? Object.assign({ show: free, text: said(one), "in": "fade" }, one.was === undefined ? null : { was: one.was }) : Object.assign({}, one, { show: free }));
    });
    var spare = lines.map(function (v) { return v.was; }).filter(function (was) { return was !== undefined && !out.some(function (v) { return v.was === was; }); }); // what the others stood for
    out.forEach(function (v) { if (v.was === undefined && spare.length) v.was = spare.shift(); });
    return out;
  }
  // Ready-made ones in their groups, each as a picture of itself. The mouse on one plays it on the screen. They are one stop
  // of the Tab key; the arrows go from one to the next.
  function startsPage() {
    var wide = Math.min(136, Math.floor((panel.clientWidth - 48) / 2 / animGrain())) || 116; // as much of the game as a tile has room for
    var now = JSON.stringify(lines.map(tidy)), all = starts(), tiles = [], groups = Object.keys(ANIM_EXAMPLES), pick = picker("anim-group", t("ui.animation.examples.group"), [["", t("ui.animation.examples.all", { count: all.length })]].concat(groups.map(function (id) { return [id, t("animation.group." + id)]; })), some, function (id) {
      some = id; drawSide(); panel.scrollTop = 0;
      var again = document.getElementById("anim-group");
      if (again) again.focus({ preventScroll: true });
    });
    var draw = new IntersectionObserver(function (seen) { // the pictures that nobody has scrolled to are not drawn
      seen.forEach(function (it) { if (it.isIntersecting && it.target.isConnected) { draw.unobserve(it.target); animPicture(it.target.pen, it.target.example, wide); } });
    }, { root: panel, rootMargin: "120px" });
    var pages_ = groups.filter(function (id) { return !some || some === id; }).map(function (id) {
      var box = el("div", { class: "anim-starts", role: "group", "aria-label": t("animation.group." + id) });
      all.filter(function (one) { return one.group === id; }).forEach(function (one) {
        var paper = animPaper(wide, 36), on = JSON.stringify(dressed(one).map(tidy)) === now;
        var tile = el("button", { type: "button", id: "anim-start-" + one.id, class: "anim-start", "aria-pressed": String(on), tabindex: "-1", onclick: function () {
          settle();
          lines = dressed(one); cur = 0; picked = 0;
          drawSide(); changed("", "all"); document.getElementById("anim-start-" + one.id).focus({ preventScroll: true });
        } }, [paper.canvas, el("span", { text: one.name })]);
        paper.canvas.pen = paper.pen; paper.canvas.example = one;
        draw.observe(paper.canvas);
        if (!on) tryOut(tile, function () { return dressed(one); }, "");
        tiles.push(tile); box.appendChild(tile);
      });
      return box.children.length ? group(some ? "" : t("animation.group." + id), [box]) : null;
    });
    var first = tiles.filter(function (tile) { return tile.getAttribute("aria-pressed") === "true"; })[0] || tiles[0];
    if (first) first.tabIndex = 0;
    tiles.forEach(function (tile, at) {
      tile.addEventListener("keydown", function (event) {
        var to = tiles[{ ArrowRight: at + 1, ArrowLeft: at - 1, ArrowDown: at + 2, ArrowUp: at - 2, Home: 0, End: tiles.length - 1 }[event.key]];
        if (!to || event.ctrlKey || event.altKey || event.metaKey) return;
        event.preventDefault();
        tiles.forEach(function (one) { one.tabIndex = one === to ? 0 : -1; });
        to.focus();
      });
    });
    return [group("", [hint(t(written().length ? "ui.animation.examples.keep" : "ui.animation.examples.choose")), pick])].concat(pages_);
  }

  function placeGroup(v, s) {
    var nodes = [segments("anim-show", t("ui.animation.place"), Object.keys(ANIM_PLACES).map(function (id) { return [id, animPlaceName(id)]; }), s.show, function (id) {
      var other = lines.filter(function (one) { return one !== v && (one.show || "actionbar") === id; })[0];
      if (other) other.show = s.show; // two of them change places
      v.show = id;
      drawSide(); changed("", "hold"); document.getElementById("anim-show-" + id).focus({ preventScroll: true });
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
      nodes.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.bar.notches") }), segments("anim-notches", t("ui.animation.bar.notches"), [["", t("ui.animation.none"), "none"]].concat([6, 10, 12, 20].map(function (n) { return ["notched_" + n, String(n)]; })), v.overlay || "", function (id) { v.overlay = id; changed(""); })]));
      nodes.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.bar.length") }), segments("anim-progress", t("ui.animation.bar.length"), [["", counts ? t("ui.animation.bar.counts") : t("ui.animation.bar.full"), "usual"]].concat(counts ? [] : [["drain", t("ui.animation.bar.drain")]], [["fill", t("ui.animation.bar.fill")]]), v.progress === "1" || (counts && v.progress === "drain") ? "" : v.progress || "", function (id) { v.progress = id; changed("", "all"); })]));
    }
    return group(t("ui.animation.place"), nodes);
  }
  function seenGroup() { // for all the lines together: they are one thing to whoever sees them
    var nodes = [];
    if (alone) nodes.push(hint(t("ui.animation.seen.alone")));
    else nodes.push(segments("anim-to", t("ui.animation.seen.label"), [["", state.kind === "commands" ? t("ui.animation.seen.typed") : t("ui.animation.seen.player"), "player"], ["server", t("ui.animation.seen.server")], ["everyone", t("ui.animation.seen.everyone")]], seen.to, function (id) {
      var focus = "anim-to-" + (id || "player");
      seen.to = id; drawSide(); changed(""); document.getElementById(focus).focus({ preventScroll: true });
    }));
    if (seen.to || alone || seen.only) {
      var only = oneLine("anim-only", seen.only, function (text) { seen.only = text.trim(); changed("only"); });
      only.placeholder = t("ui.animation.seen.anybody");
      nodes.push(row(t("ui.animation.seen.only"), "anim-only", only));
    }
    return group(t("ui.animation.seen.label"), nodes);
  }
  function lineGroup(v, s) { // when it plays, how often, and what follows
    var nodes = [];
    if (lines.length > 1) nodes.push(slider("anim-after", t("ui.animation.after"), 0, 10000, 50, animMillis(v.after, 0), function (ms) { v.after = animSpan(ms); changed("after"); }, function () { watch("all"); }));
    nodes.push(stepper("anim-times", t("ui.animation.plays"), 1, 999999, s.times, function (n) { return tn("ui.animation.times", n); }, function (n) { v.times = n > 1 ? String(n) : ""; changed("times"); }));
    nodes.push(toggle("anim-wait", t("ui.animation.waits"), waits, function (on) { waits = on; remember(""); }));
    nodes.push(picker("anim-busy", t("ui.animation.busy"), [["", t("registry.option.if-busy.replace")], ["wait", t("registry.option.if-busy.wait")], ["skip", t("registry.option.if-busy.skip")]], seen.busy, function (id) { seen.busy = id; remember(""); }));
    return group("", nodes);
  }
  function foot(nodes) { return el("div", { class: "anim-links" }, nodes); }
  function removeLine() {
    return lines.length < 2 ? null : withIcon(el("button", { type: "button", id: "anim-remove", class: "link anim-quiet", text: t("ui.animation.remove"), onclick: function () { lines.splice(cur, 1); cur = Math.max(0, cur - 1); drawSide(); changed("", "all"); panel.focus({ preventScroll: true }); } }), "trash");
  }

  function textPage(v, s) {
    var words = [textBox("anim-text", v.text || "", t("ui.animation.tab.text"), function (text) { v.text = text; changed("text", "hold"); }), hint(t("ui.animation.linesHint"))];
    var counts = /<count>|<bar>/.test(v.text || ""), endless = counts && s.stay > 300000;
    if (counts) words.push(tokens());
    return [group("", words), placeGroup(v, s), seenGroup(), lineGroup(v, s), foot([
      withIcon(el("button", { type: "button", id: "anim-apart", class: "link anim-quiet", text: t("ui.animation.frame.draw"), disabled: endless, onclick: apart }), "pencil"), removeLine()]),
      endless ? hint(t("ui.animation.frame.tooLong")) : null];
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
      nodes.push(slider("anim-in-time", t("ui.animation.in.time"), 100, 5000, 50, ms, function (n) { v["in-time"] = animSpan(n); changed("in-time"); }, function () { watch("in"); }));
      if (s.comes === "typewriter") nodes.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.in.cursor") }), segments("anim-cursor", t("ui.animation.in.cursor"), [["", t("ui.animation.none"), "none"], ["_", "_", "line"], ["▌", "▌", "block"], ["|", "|", "bar"]], s.cursor, function (sign) { v.cursor = sign; changed("", "in"); })]));
      if (s.comes === "slide") nodes.push(sideRow(v, s, "in"), trackRow(v));
      nodes.push(soundRow("in-sound", s.comes === "words" ? t("ui.animation.in.soundWord") : s.comes === "slide" || s.comes === "fade" ? t("ui.animation.in.sound") : t("ui.animation.in.soundLetter"), "in"));
    }
    return [group("", [kinds("in", ANIM_WAYS, s.comes, function (id) { return animWayName(id); }, t("ui.animation.in.label"))]), nodes.length ? group("", nodes) : null];
  }
  function sideRow(v, s, part) {
    var words = part === "in" ? t("ui.animation.in.from") : t("ui.animation.out.to"), left = part === "in" ? s.fromLeft : !s.fromLeft;
    return el("div", { class: "anim-row" }, [el("span", { text: words }), segments("anim-from", words, [["left", t("ui.animation.left")], ["right", t("ui.animation.right")]], left ? "left" : "right", function (id) { v.from = (id === "left") === (part === "in") ? "left" : ""; changed("", part); })]);
  }
  function trackRow(v) { return toggle("anim-track", t("ui.animation.track"), v.track === "dots", function (on) { v.track = on ? "dots" : ""; changed("", "in"); }); }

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
      look.push(el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.look.alternates") }), segments("anim-blink", t("ui.animation.look.alternates"), [["off", t("ui.animation.look.hidden")], ["colour", t("ui.animation.look.colour")]], colours.length ? "colour" : "off", function (id) { v.colors = id === "colour" ? "#ffffff" : ""; drawSide(); changed("", "while"); })]));
      if (colours.length) look.push(colourRow(v, t("ui.animation.look.second"), colours[0]));
    }
    if (s.does !== "none") {
      var usual = { shine: 0, colors: 2000, sparkle: 1200, pulse: 1400, blink: 800, lights: 800, glitch: 1200 }[s.does] || (first ? Math.min((first.letters.length + 6) * ANIM_TICK, first.stay) + 900 : 2000);
      var label = { shine: t("ui.animation.cycle.shine"), colors: t("ui.animation.cycle.colors"), sparkle: t("ui.animation.cycle.sparkle"), pulse: t("ui.animation.cycle.pulse"), blink: t("ui.animation.cycle.blink"), lights: t("ui.animation.cycle.lights"), glitch: t("ui.animation.cycle.glitch") }[s.does];
      look.push(slider("anim-cycle", label, 200, 6000, 50, s.cycle || usual, function (n) { v.cycle = animSpan(n); changed("cycle"); if (!deck.playing()) deck.play(begin("while")); }, function () { /* it is seen while it is pulled */ }));
      if (s.does === "blink" && (s.cycle || usual) < 350) look.push(hint(t("ui.animation.look.flashes")));
    }
    stay.push(slider("anim-stay", counts ? t("ui.animation.stay.counts") : t("ui.animation.stay.time"), counts ? 1000 : 0, counts ? 60000 : 10000, counts ? 1000 : 50, first ? first.stay : s.stay, function (n) { v.stay = animSpan(n); changed("stay"); }, function () { watch("while"); }));
    stay.push(toggle("anim-count", t("ui.animation.stay.countDown"), counts, function (on) {
      if (on) { v.text = (v.text || "").split("\n").map(function (one) { return one + " <count>"; }).join("\n"); v.stay = animSpan(Math.max(5000, Math.round(s.stay / 1000) * 1000)); }
      else { v.text = v.text.replace(/ ?<b>(?:<count>|<bar>)<\/b>| ?<count>| ?<bar>/g, ""); v.end = ""; v["count-sound"] = ""; }
      drawSide(); changed("", "while"); document.getElementById("anim-count").focus({ preventScroll: true });
    }));
    if (counts) {
      stay.push(row(t("ui.animation.stay.end"), "anim-end", oneLine("anim-end", v.end || "", function (text) { v.end = text; changed("end"); deck.seek(Math.min(scene.lasts, begin(text ? "end" : "out") + 50)); })));
      stay.push(soundRow("count-sound", t("ui.animation.stay.sound"), "while"));
    }
    return [group("", [kinds("while", ANIM_LOOKS, s.does, animLookName, t("ui.animation.look.label"))]), look.length ? group("", look) : null, group("", stay)];
  }
  function colourRow(v, label, now) { return el("div", { class: "anim-row" }, [el("span", { text: label }), swatch(now, label, function (c) { v.colors = c; changed("colour"); if (!deck.playing()) deck.play(begin("while")); })]); }
  function ownColours(v, own_, on) {
    var box = el("div", { class: "anim-swatches" });
    function keep(again) { v.colors = own_.join(", "); if (again) drawSide(); changed(again ? "" : "colour", again ? "while" : ""); }
    own_.forEach(function (colour, place) { box.appendChild(swatch(colour, t("ui.animation.colourNo", { n: place + 1 }), function (c) { own_[place] = c; keep(false); })); });
    if (on && own_.length > 2) box.appendChild(el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.colourLess"), title: t("ui.animation.colourLess"), onclick: function () { own_.pop(); keep(true); } }, [explorerActionIcon("minimize")]));
    if (own_.length < 6) box.appendChild(el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.colourMore"), title: t("ui.animation.colourMore"), onclick: function () { own_.push("#fde047"); keep(true); } }, [explorerActionIcon("plus")]));
    return el("div", { class: "anim-row" }, [el("span", { text: t("ui.animation.coloursOwn") }), box]);
  }

  function goesPage(v, s, first) {
    var nodes = [];
    if (s.goes !== "none") nodes.push(slider("anim-out-time", t("ui.animation.out.time"), 100, 5000, 50, first ? first.ends[3] - first.ends[2] : 0, function (n) { v["out-time"] = animSpan(n); changed("out-time"); }, function () { watch("out"); }));
    if (s.goes === "slide") nodes.push(sideRow(v, s, "out"), trackRow(v));
    return [group("", [kinds("out", ANIM_WAYS, s.goes, function (id) { return animWayName(id, true); }, t("ui.animation.out.label"))]), nodes.length ? group("", nodes) : null];
  }

  // ---- frames by hand: a line each, as in a flip book, and the one that is edited below them
  function apart() {
    var v = line(), now = animLine(v), list = animFrames(now, 300), often = {}, usual = 0;
    list.forEach(function (one) { often[one.ms] = (often[one.ms] || 0) + 1; if (!usual || often[one.ms] > often[usual]) usual = one.ms; });
    if (now.counts && !v.progress) v.progress = "drain"; // the bar goes on running out
    v.frames = animFrameText(list.map(function (one) { return { text: one.text, ms: one.ms === usual ? 0 : one.ms }; }));
    v.speed = animSpan(usual); picked = 0; asLines = false; tab = "text";
    drawSide(); changed("", "all");
    document.getElementById("anim-frames").focus({ preventScroll: true });
  }
  function frames_(on) { // back to the ready kinds, with the words that the longest frame says
    var v = line();
    if (on || !own()) return;
    var drawn = animDrawnFrom(v.frames);
    if (!v.text) v.text = drawn && drawn.words ? drawn.words : animSay(animFrameLines(v.frames).map(function (some) { return some.text; }).sort(function (a, b) { return animSay(b).trim().length - animSay(a).trim().length; })[0]).trim();
    v.frames = ""; v.speed = ""; v.still = ""; tab = "text";
  }
  function frameTool(name, icon, words, act, off) { return el("button", { type: "button", id: "anim-frame-" + name, class: "link icon-btn", "aria-label": words, title: words, disabled: !!off, onclick: act }, [explorerActionIcon(icon)]); }
  function frameAt(place) { var one = scene.lines[cur], phase = one.phases[place]; return one.from + (phase ? phase.from : 0); }
  function framesPage(v) {
    var list = animFrameLines(v.frames), nodes = [];
    picked = Math.min(picked, list.length - 1);
    function store(focus) { v.frames = animFrameText(list); drawSide(); changed(""); deck.seek(frameAt(picked)); var node = document.getElementById(focus); if (node && !node.disabled) node.focus({ preventScroll: true }); }
    var tools = el("div", { class: "anim-frame-tools" }, asLines ? [] : [
      frameTool("add", "plus", t("ui.animation.frame.add"), function () { list.splice(picked + 1, 0, { text: " ", ms: 0 }); picked++; store("anim-frame-text"); }),
      frameTool("copy", "copy", t("ui.animation.frame.copy"), function () { list.splice(picked + 1, 0, Object.assign({}, list[picked])); picked++; store("anim-frame-copy"); }),
      frameTool("up", "up", t("ui.animation.frame.up"), function () { list.splice(picked - 1, 0, list.splice(picked, 1)[0]); picked--; store("anim-frame-up"); }, picked === 0),
      frameTool("down", "down", t("ui.animation.frame.down"), function () { list.splice(picked + 1, 0, list.splice(picked, 1)[0]); picked++; store("anim-frame-down"); }, picked === list.length - 1),
      frameTool("remove", "trash", t("ui.animation.frame.remove"), function () { list.splice(picked, 1); picked = Math.max(0, picked - 1); store("anim-frame-remove"); }, list.length < 2)
    ]);
    var drawn = asLines ? null : animDrawnFrom(v.frames), whole = drawn && drawn.made.draw ? group(t("ui.animation.tab.text"), [textBox("anim-text", drawn.words, t("ui.animation.tab.text"), function (text) { // its words, drawn anew
      v.frames = drawn.made.draw(text.replace(/\n/g, " ")); list = animFrameLines(v.frames);
      picked = Math.min(picked, list.length - 1); changed("text", "all");
      document.getElementById("anim-frame-text").value = list[picked].text;
    })]) : null;
    tools.appendChild(withIcon(el("button", { type: "button", id: "anim-lines", class: "link anim-quiet", "aria-pressed": String(asLines), text: t("ui.animation.frame.asText"), onclick: function () { asLines = !asLines; drawSide(); build(); document.getElementById("anim-lines").focus({ preventScroll: true }); } }), "code"));
    nodes.push(tools);
    if (asLines) {
      var area = el("textarea", { id: "anim-lines-text", class: "field-textarea anim-lines-text", rows: "10", spellcheck: "false", wrap: "off", "aria-label": t("ui.animation.frame.lines") });
      area.value = v.frames;
      area.addEventListener("input", function () { v.frames = area.value || " "; changed("lines"); });
      nodes.push(area, hint(t("ui.animation.frame.linesHint")));
    } else {
      nodes.push(el("ol", { id: "anim-frames", class: "anim-frames", tabindex: "-1", "aria-label": t("ui.animation.frame.list") }));
      var one = list[picked], lasts = slider("anim-frame-ms", t("ui.animation.frame.time"), 50, 2000, 50, one.ms || animSpeed(v), function (n) { one.ms = n === animSpeed(v) ? 0 : n; v.frames = animFrameText(list); changed("frame-ms"); }, function () { deck.seek(frameAt(picked)); });
      nodes.push(textBox("anim-frame-text", one.text, t("ui.animation.frame.text"), function (text) { one.text = text.replace(/\n/g, " "); v.frames = animFrameText(list); changed("frame"); deck.seek(frameAt(picked)); }));
      nodes.push(lasts);
    }
    return [whole, group(whole ? t("ui.animation.tab.frames") : "", nodes)];
  }
  function wholePage(v, s) {
    return [group("", [
      slider("anim-speed", t("ui.animation.frame.speed"), 50, 1000, 50, animSpeed(v), function (n) { v.speed = animSpan(n); changed("speed"); }, function () { watch("all"); }),
      toggle("anim-still", t("ui.animation.frame.still"), v.still !== "false", function (on) { v.still = on ? "" : "false"; changed(""); })
    ]), placeGroup(v, s), seenGroup(), lineGroup(v, s), foot([withIcon(el("button", { type: "button", id: "anim-ready", class: "link anim-quiet", text: t("ui.animation.frame.ready"), onclick: function () { frames_(false); drawSide(); changed("", "all"); panel.focus({ preventScroll: true }); } }), "back"), removeLine()])];
  }
  function drawRows() {
    var host = document.getElementById("anim-frames"), v = line();
    if (!host) return;
    var one = scene.lines[cur], n = one.parts.length, top = host.scrollTop, wide = host.clientWidth - 46 - 12, list = animFrameLines(v.frames);
    if (host.children.length !== n) {
      host.textContent = "";
      one.parts.forEach(function (some, place) {
        host.appendChild(el("li", { class: "anim-frame" }, [el("button", { type: "button", "aria-label": t("ui.animation.frame.no", { n: place + 1 }), onclick: function () { pick(place); } }, [el("span", { class: "anim-frame-no", text: String(place + 1) }), el("canvas", { width: "1", height: "17" })])])); // 300 wide by itself, until it is drawn
      });
      host.onkeydown = function (event) {
        var to = picked + (event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0);
        if (to === picked || to < 0 || to >= n) return;
        event.preventDefault(); pick(to);
      };
      top = Math.max(0, picked * 26 - 65);
    }
    function pick(place) { picked = place; drawSide(); build(); deck.seek(frameAt(place)); var node = document.getElementById("anim-frames").children[place]; if (node) node.firstChild.focus({ preventScroll: true }); }
    Array.prototype.forEach.call(host.children, function (item, place) {
      item.firstChild.setAttribute("aria-pressed", String(place === picked));
      item.classList.toggle("has-time", !!list[place].ms);
      item.dataset.old = "";
    });
    host.scrollTop = top;
    function seen() { // only the rows on screen are drawn, so hundreds of frames cost no more than ten
      for (var place = Math.floor(host.scrollTop / 26); place < Math.min(host.children.length, Math.ceil((host.scrollTop + host.clientHeight) / 26) + 1); place++) {
        if (host.children[place].dataset.old === undefined) continue;
        delete host.children[place].dataset.old;
        animStrip(host.children[place].querySelector("canvas"), one, place, wide);
      }
    }
    host.onscroll = seen;
    seen();
  }
  function animStrip(canvas, one, place, wide) { // one frame as a line
    var dpr = window.devicePixelRatio || 1, room = Math.floor(wide * dpr), unit = Math.max(1, Math.floor(Math.min(room / Math.max(60, one.width + 8), 2 * dpr))), pen = canvas.getContext("2d");
    canvas.width = Math.floor(room / unit); canvas.height = 17; // room for two marks over a letter
    canvas.style.width = canvas.width * unit / dpr + "px"; canvas.style.height = 17 * unit / dpr + "px";
    var frame = one.at(one.phases[place].from);
    GameScreen.write(pen, frame.cells, Math.max(2, Math.floor((canvas.width - one.width) / 2)), 6, 1);
  }

  runValues();
  panel.tabIndex = -1;
  var plain = build;
  build = function () { plain(); if (own()) drawRows(); };
  scene = animScene(lines);
  drawSide();
  deck.start(t("ui.screen.label"));
  build(); remember(""); buttons(); began = mark;
  if (prefersReducedMotion()) deck.seek(animWhole(scene)); else deck.play(0); // standing still it shows the whole text, not the empty beginning
  document.getElementById("anim-tab-" + tab).focus({ preventScroll: true });
}
