"use strict";

// The `animation` action: what its text looks like at any moment. The creator (animation-maker.js), the list of actions
// (animation-list.js) and Show me (show.js) draw it. The plugin works out the same, sum by sum, for the players
// (animation/Sentence.java); fixtures/animation.json holds both to it, so a change here is a change there.
//
// An animation says how its text comes (`in`), what it does while it stays (`while`) and how it goes (`out`). Nothing is kept
// frame by frame: every moment is worked out from the time alone, so lines that play together stay together, and a full
// network can be sent fewer moments of the same animation. Only `frames` keeps frames.
var ANIM_TICK = 50; // a tick of the game: nothing changes faster than that
var ANIM_PLACES = { title: 4, subtitle: 2, actionbar: 1, bossbar: 1 }; // how much the game enlarges the text there
var ANIM_ONE = Object.keys(ANIM_PLACES).slice(0, 3); // a place that shows one text at a time; bars stand under each other
var ANIM_WAYS = ["none", "typewriter", "words", "sweep", "scatter", "decode", "unfold", "gather", "slide", "fade"]; // to come and to go
var ANIM_LOOKS = ["none", "shine", "colors", "wave", "sparkle", "pulse", "blink", "lights", "fill", "glitch"]; // while it stays
var ANIM_PACE = { typewriter: [60, 30], words: [250, 120], sweep: [45, 35], scatter: [45, 25], decode: [55, 35], unfold: [55, 40], gather: [110, 90] }; // ms a step, coming and going
var ANIM_ONCE = { sweep: 1, gather: 1, slide: 1, fade: 1 }; // these make one sound, the others one for each letter or word
var ANIM_GAPS = [17, 16, 14, 13, 12, 10, 9, 8, 5, 4]; // pixels that spaces can put between letters or words: a space is 4 wide, a bold one 5
var ANIM_KEYS = "show to view_permission if-busy text in in-time in-sound from cursor track while cycle colors stay end count-sound out out-time frames speed still times color overlay progress after wait".split(" "); // as they are written in a file
var ANIM_TIMES = "in-time cycle stay out-time speed after".split(" ");
var ANIM_BAR = 20; // signs in <bar>
var ANIM_TAIL = 2000; // what is shown when a countdown is over stays that long

var ANIM_SAMPLES = { player_name: "Steve", server_name: "lobby" }; // others come with the reference, see animFill
var ANIM_RUN = {}; // what the run puts into its texts, by name, while something is simulated: null is the name of whoever sees it

// ---- values -------------------------------------------------------------------------------------------------------------
function animTicks(ms) { return Math.max(0, Math.round(ms / ANIM_TICK) * ANIM_TICK); }
function animMillis(text, instead) { // "3s", "800ms", "1:30" and "5m"; a bare number is seconds
  var clock = /^\s*(\d+):(\d\d)\s*$/.exec(String(text || "")), found = /^\s*(\d+(?:[.,]\d+)?)\s*(ms|s|m|h|d)?\s*$/i.exec(String(text || ""));
  if (clock) return (Number(clock[1]) * 60 + Number(clock[2])) * 1000;
  return found ? Math.round(Number(found[1].replace(",", ".")) * ({ ms: 1, m: 60000, h: 3600000, d: 86400000 }[(found[2] || "s").toLowerCase()] || 1000)) : instead;
}
function animSpan(ms) { return ms % 1000 ? ms + "ms" : ms && ms % 3600000 === 0 ? ms / 3600000 + "h" : ms >= 120000 && ms % 60000 === 0 ? ms / 60000 + "m" : ms / 1000 + "s"; }
function animWritten(text) { // a time as the plugin reads it: with a unit; "" for what is none
  var ms = animMillis(text);
  return ms === undefined ? "" : /^\s*\d+(?:\.\d+)?\s*(?:ms|s|m|h|d)\s*$/i.test(text) ? String(text) : animSpan(ms);
}
function animColours(text) { return String(text || "").split(/[\s,]+/).map(mcColourOf).filter(Boolean); }
function animClock(seconds, from) { // as long as it was at the start: 5, 1:05, 1:01:05
  function two(n) { return (n < 10 ? "0" : "") + n; }
  if (from >= 3600) return Math.floor(seconds / 3600) + ":" + two(Math.floor(seconds / 60) % 60) + ":" + two(seconds % 60);
  return from >= 60 ? Math.floor(seconds / 60) + ":" + two(seconds % 60) : String(seconds);
}
// The same number for the same two numbers, here and in the plugin: whole numbers of 32 bits, nothing by chance.
function animChance(a, b) {
  var h = (Math.imul(a + 1, 374761393) + Math.imul(b + 1, 668265263)) | 0;
  h = Math.imul(h ^ (h >>> 13), 1274126177);
  return (h ^ (h >>> 16)) >>> 0;
}
function animWord(value) { return value === undefined || value === null ? "" : String(value).trim().toLowerCase().replace(/[- ]/g, "_"); } // one of the words the plugin knows, however it was written
function animSettings(v) {
  function one(value, all, usual) { value = animWord(value); return all.indexOf(value) >= 0 ? value : usual; }
  return {
    show: one(v.show, Object.keys(ANIM_PLACES), "actionbar"), comes: one(v["in"], ANIM_WAYS, "typewriter"), does: one(v["while"], ANIM_LOOKS, "none"), goes: one(v.out, ANIM_WAYS, "fade"),
    inTime: animMillis(v["in-time"], 0), cycle: animMillis(v.cycle, 0), stay: animMillis(v.stay, 3000), outTime: animMillis(v["out-time"], 0),
    colours: animColours(v.colors), cursor: v.cursor ? String(v.cursor) : "", fromLeft: one(v.from, ["left"], "") !== "", track: one(v.track, ["dots"], "") !== "",
    end: v.end || "", times: Math.max(1, Math.min(999999, Math.round(Number(v.times) || 1))), progress: animWord(v.progress), still: animWord(v.still) !== "false",
    color: animWord(v.color) || "yellow", overlay: animWord(v.overlay)
  };
}

// ---- letters ------------------------------------------------------------------------------------------------------------
// The placeholders of a text with the values of the run, and then with the examples the page knows. A value is put in as it is:
// no sign in it is read as a tag or a colour, as in the game.
function animFill(text) {
  return String(text || "").replace(/%([a-z0-9_]+)(:[a-z0-9_.-]{1,64})?%/gi, function (all, id, argument) {
    var value = argument ? "" : ANIM_RUN[id] === undefined ? ANIM_SAMPLES[id] : ANIM_RUN[id] === null ? ANIM_SAMPLES.player_name : ANIM_RUN[id];
    if (!value && ANIM_RUN[id] !== "") {
      var known = ((typeof wiki !== "undefined" && wiki.reference && wiki.reference.placeholders) || []).filter(function (one) { return one.id === id; })[0];
      if (!known || !known.sample) return all;
      value = known.sample;
    }
    return value.replace(/[<&\u00a7]/g, "\\$&");
  });
}
function animLetters(parts) { // one line of mcParseLines, letter by letter
  var cells = [];
  parts.forEach(function (part) {
    Array.from(part.t).forEach(function (c) { cells.push({ c: c, color: (part.color || "#ffffff").toLowerCase(), bold: part.bold, italic: part.italic, underline: part.underline, strike: part.strike, obf: part.obf }); });
  });
  return cells;
}
function animCells(text) { return GameScreen.put(animLetters(animRow(animFill(text)))); }
function animRow(text) { // everything in one row, for there is only one: a line break in it is a space
  var row = "", at = 0;
  readText(text).tokens.forEach(function (token) {
    if (token.k === "nl" || token.name === "newline" || token.name === "br") { row += text.slice(at, token.from) + " "; at = token.to; }
  });
  return mcParseLines(row + text.slice(at))[0];
}
function animSay(text) { return animLetters([].concat.apply([], mcParseLines(text || ""))).map(function (cell) { return cell.c; }).join(""); }
function animMix(a, b, part) {
  var x = mcHexToRgb(a), y = mcHexToRgb(b);
  return mcRgbToHex([0, 1, 2].map(function (at) { return Math.round(x[at] + (y[at] - x[at]) * part); }));
}
function animLike(a, b) { var x = mcHexToRgb(a), y = mcHexToRgb(b); return Math.max(Math.abs(x[0] - y[0]), Math.abs(x[1] - y[1]), Math.abs(x[2] - y[2])) < 90; }
function animEach(cells, how) { return cells.map(function (cell, at) { var to = how(cell, at); return to ? Object.assign({}, cell, to) : cell; }); }
// Only spaces can hold a place free, 4 pixels each or 5 in bold: 1, 2, 3, 6, 7 and 11 pixels cannot be made. So letters stand a
// pixel beside their place for a moment while others are missing, in the game as well as here.
function animGap(px) { px = Math.floor(px); return px < 3 ? 0 : px === 3 ? 4 : px === 6 ? 5 : px === 7 ? 8 : px === 11 ? 10 : px; }
function animReal(frame) {
  var low = frame.cells.length ? Math.min(0, frame.cells[0].x) : 0, at = low;
  var cells = frame.cells.map(function (cell) {
    var x = at + animGap(cell.x - at);
    at = x + GameScreen.wide(cell.c, cell.bold);
    return Object.assign({}, cell, { x: x - low });
  });
  frame.cells = cells;
  frame.width = Math.ceil(at - low + animGap(Math.max(at, frame.width - low) - at));
  return frame;
}
function animMoved(cells, by) { return by ? animEach(cells, function (cell) { return { x: cell.x + by }; }) : cells; }

// In which order the letters come: letter n is there after before[n] of `of` steps. A space comes with what follows it.
function animOrder(way, cells) {
  var before = [], of = 0, rest = 0, n = cells.length;
  if (way === "typewriter") { // a breath after a comma, a longer one after a sentence, as somebody would type it
    cells.forEach(function (cell) {
      if (cell.c === " ") { before.push(of + rest); return; }
      of += rest; rest = 0;
      before.push(of++);
      if (/[,;:\u2014]/.test(cell.c)) rest = 3; else if (/[.!?\u2026]/.test(cell.c)) rest = 5;
    });
  } else if (way === "words") {
    cells.forEach(function (cell, at) {
      if (cell.c !== " " && (at === 0 || cells[at - 1].c === " ")) of++;
      before.push(cell.c === " " ? of : of - 1);
    });
  } else if (way === "scatter") {
    var order = cells.map(function (cell, at) { return at; }).filter(function (at) { return cells[at].c !== " "; }).sort(function (a, b) { return animChance(a, n) - animChance(b, n) || a - b; });
    cells.forEach(function () { before.push(0); });
    order.forEach(function (at, place) { before[at] = place; });
    of = order.length;
  } else if (way === "decode") {
    var lead = Math.max(2, n >> 2);
    cells.forEach(function (cell, at) { before.push(lead + at); });
    of = n ? n + lead : 0;
  } else if (way === "sweep") {
    cells.forEach(function (cell, at) { before.push(at); });
    of = n ? n + 4 : 0; // the light has to leave the last letter too
  } else if (way === "unfold") {
    cells.forEach(function (cell, at) { before.push(Math.abs(2 * at - (n - 1)) >> 1); });
    of = (n + 1) >> 1;
  }
  return { before: before, of: of };
}

// What the letters do while the text stays: only their colours, and with glitch their shapes. t: since the sentence began,
// u: since it is there whole (less than 0 before and after), over: it has stayed.
function animLook(s, cells, t, u, stay, over) {
  var n = cells.length, light = s.colours[0] || "#ffffff", turn = s.cycle, seen = 0;
  if (s.does === "colors") {
    var ring = s.colours.length ? s.colours.concat(s.colours.length > 1 ? s.colours[0] : ["#ffffff", s.colours[0]]) : null;
    turn = turn || 2000;
    return animEach(cells, function (cell, at) {
      var phase = (((at / Math.max(12, n) - t / turn) % 1) + 1) % 1;
      return { color: ring ? mcGradientAt(ring, phase) : mcRainbowAt(phase) };
    });
  }
  if (s.does === "lights") {
    var swap = Math.floor(t / ((turn || 800) / 2));
    return animEach(cells, function (cell) {
      if (cell.c === " ") return null;
      return { color: (seen++ + swap) % 2 ? cell.color : s.colours[0] || (animLike(cell.color, "#ffffff") ? "#7d8794" : "#ffffff") };
    });
  }
  if (s.does === "wave") { // waves of shade that walk through the letters, a triangle made round
    var long = Math.max(8, n * .7);
    return animEach(cells, function (cell, at) {
      var x = (((at / long - t / (turn || 1600)) % 1) + 1) % 1, high = x < .5 ? x * 2 : 2 - x * 2;
      return { color: animMix(cell.color, "#000000", .62 * high * high * (3 - 2 * high)) };
    });
  }
  if (s.does === "fill") { // from the first letter to the last, once while it stays unless it is told faster
    var ink = s.colours[0] || "#55ff55", done = over ? n : u < 0 ? 0 : (turn && turn < stay ? (u % turn) / turn : u / stay) * (n + .5);
    return animEach(cells, function (cell, at) { var part = Math.max(0, Math.min(1, done - at)); return part ? { color: animMix(cell.color, ink, part) } : null; });
  }
  // a light over letters of its own colour would not be seen: they are darker then
  if (s.does === "shine" || s.does === "sparkle") cells = animEach(cells, function (cell) { return animLike(cell.color, light) ? { color: animMix("#000000", cell.color, .6) } : null; });
  if (s.does === "shine" && u >= 0) {
    var sweep = Math.min((n + 6) * ANIM_TICK, turn ? turn * .75 : Infinity, stay), from = Math.floor(u / (turn || sweep + 900)) * (turn || sweep + 900);
    if (from + sweep > stay || u - from >= sweep) return cells;
    var middle = -3 + (n + 5) * (u - from) / sweep;
    return animEach(cells, function (cell, at) { var part = 1 - Math.abs(at - middle) / 3; return part > 0 ? { color: animMix(cell.color, light, part) } : null; });
  }
  if (s.does === "sparkle") {
    var slot = Math.floor(t / 100), rare = Math.max(3, Math.round((turn || 1200) / 100));
    return animEach(cells, function (cell, at) {
      for (var ago = 0; ago < 3; ago++) if (slot >= ago && animChance(at, slot - ago) % rare === 0) return { color: animMix(cell.color, light, [1, .66, .33][ago]) };
      return null;
    });
  }
  if (u < 0) return cells;
  if (s.does === "pulse") { // whole beats, so that it ends as bright as it began
    var beat = (u * Math.max(1, Math.round(stay / (turn || 1400))) / stay) % 1, dark = (beat < .5 ? beat : 1 - beat) * 2 * .62;
    return animEach(cells, function (cell) { return { color: animMix(cell.color, "#000000", dark) }; });
  }
  if (s.does === "blink" && u % (turn || 800) >= (turn || 800) / 2) return s.colours.length ? animEach(cells, function () { return { color: s.colours[0] }; }) : [];
  if (s.does === "glitch" && u % (turn || 1200) < 200) {
    return animEach(cells, function (cell, at) {
      var luck = animChance(at, Math.floor(u / ANIM_TICK)) % 12;
      return cell.c === " " || luck > 4 ? null : luck < 3 ? { obf: true } : { color: luck === 3 ? "#22d3ee" : "#ef4444" };
    });
  }
  return cells;
}

// ---- a sentence, a line, a scene -----------------------------------------------------------------------------------------
// One sentence of a line. Its times: until it is there, until it has stayed, until the end of a countdown was shown, and
// until it is gone.
function animSentence(text, s) {
  var size = ANIM_PLACES[s.show], counts = /<count>|<bar>/.test(text), kept = Object.create(null);
  var stay = counts ? Math.max(1000, Math.round(s.stay / 1000) * 1000) : animTicks(s.stay);
  function cellsAt(left) { // left: what is left of the countdown
    var seconds = Math.ceil(left / 1000), full = Math.ceil(left / stay * ANIM_BAR), key = counts ? seconds + "/" + full : "";
    if (kept[key]) return kept[key];
    if (!counts) return kept[key] = animCells(text);
    var letters = animLetters(animRow(animFill(text.replace(/<count>/g, animClock(seconds, stay / 1000)).replace(/<bar>/g, "\ue000".repeat(ANIM_BAR))))), at = 0;
    letters.forEach(function (one) { if (one.c === "\ue000") { one.c = "|"; if (at++ >= full) one.color = "#555555"; } });
    return kept[key] = GameScreen.put(letters);
  }
  var first = cellsAt(stay), tail = counts && s.end ? animCells(s.end) : null, last = tail || cellsAt(0);
  var cursor = s.cursor && (s.comes === "typewriter" || s.goes === "typewriter") ? s.cursor : "", signs = cursor ? GameScreen.put(animLetters([{ t: cursor }])) : [];
  // counted: as wide as the text gets while it counts; what is shown after that stands in the middle by itself
  var counted = Math.max(GameScreen.length(first), GameScreen.length(tail ? cellsAt(0) : last)) + GameScreen.length(signs), natural = Math.max(counted, GameScreen.length(last)), slides = s.comes === "slide" || s.goes === "slide";
  var through = !stay && s.comes === "slide" && s.goes === "slide", strip = Math.floor((size === 1 ? 182 : 380) / size); // through: it never stands still, so it may be longer than its strip
  var width = through ? strip : slides || s.track ? Math.max(natural, strip) : natural, base = Math.floor((width - counted) / 2);
  var orders = [animOrder(s.comes, first), animOrder(s.goes, last)];
  function apart(cells) { // how far apart the letters begin, as the window lets them; in a long text only its words
    var room = GameScreen.W / size - 4 - GameScreen.length(cells), words = cells.filter(function (cell) { return cell.c === " "; }).length, far = ANIM_GAPS.slice(5).filter(function (gap) { return gap * (cells.length - 1) <= room; });
    return far.length > 1 || !words ? { gaps: far, words: false } : { gaps: ANIM_GAPS.filter(function (gap) { return gap * words <= room; }).slice(-8), words: true };
  }
  if (s.comes === "gather") orders[0].of = first.length ? apart(first).gaps.length + 1 : 0;
  if (s.goes === "gather") orders[1].of = last.length ? apart(last).gaps.length + 1 : 0;
  function takes(way, own, going) { // how long it comes or goes; a short word would be over before anybody sees it
    if (way === "none" || !first.length) return 0;
    var usual = ANIM_PACE[way] ? Math.max(going ? 200 : 300, ANIM_PACE[way][going] * orders[going].of) : way === "fade" ? (going ? 1000 : 500) : through ? (width + natural) * 5 : going ? 700 : 900;
    return Math.max(ANIM_TICK, animTicks(own || usual));
  }
  var ends = [takes(s.comes, s.inTime, 0)];
  ends.push(ends[0] + stay); ends.push(ends[1] + (tail ? ANIM_TAIL : 0)); ends.push(ends[2] + takes(s.goes, s.outTime, 1));

  function dots(cells) { // the track a train runs on
    var a = cells.length ? cells[0].x : width, b = cells.length ? GameScreen.length(cells) : width, some = [];
    for (var x = 0; x + 2 <= width; x += 2) if (x + 2 <= a || x >= b) some.push({ c: ".", x: x, color: "#6b7280" });
    return some.concat(cells).sort(function (one, two) { return one.x - two.x; });
  }
  return {
    ends: ends, lasts: ends[3], width: width, counts: counts, empty: !first.length, orders: orders, letters: first, stay: stay, auto: [takes(s.comes, 0, 0), takes(s.goes, 0, 1)],
    // soft: a fade that the game itself does, smoother than colours can
    at: function (time, softIn, softOut) {
      var t = Math.floor(time / ANIM_TICK) * ANIM_TICK, phase = t < ends[0] ? 0 : t < ends[1] ? 1 : t < ends[2] ? 2 : 3, u = t - ends[0], alpha = 1, left = phase === 0 ? stay : phase === 1 ? stay - u : 0;
      var cells = animLook(s, phase > 1 ? last : cellsAt(left), t, phase === 1 ? u : -1, stay, phase > 1), going = phase === 3 ? 1 : 0, way = phase === 0 ? s.comes : phase === 3 ? s.goes : "", shift = tail && phase > 1 ? Math.floor((width - GameScreen.length(last)) / 2) : base;
      if (way) {
        var all = going ? ends[3] - ends[2] : ends[0], gone = going ? t - ends[2] : t, order = orders[going];
        if (way === "slide") {
          var part = gone / all, rest = shift, out = going ? (s.fromLeft ? width : -natural) : (s.fromLeft ? -natural : width);
          if (!through) part = going ? part * part : 1 - (1 - part) * (1 - part); // it brakes, and it starts slowly
          shift = Math.round(going ? rest + (out - rest) * part : out + (rest - out) * part);
        } else if (way === "gather") {
          var far = apart(cells), n = far.gaps.length, step = Math.min(n, Math.floor(gone * (n + 1) / all)), gap = (going ? far.gaps[n - step] : far.gaps[step]) || 0, lit = going ? (all - gone) / all : (gone + ANIM_TICK) / all, before = 0;
          cells = animEach(cells, function (cell) {
            var x = cell.x + gap * before;
            if (!far.words || cell.c === " ") before++;
            return { x: x, color: animMix("#000000", cell.color, Math.min(1, .15 + .85 * lit)) };
          });
          shift -= Math.floor(gap * (far.words ? before : before - 1) / 2);
        } else if (way === "sweep") { // a letter comes as light and cools down, or it is heated until it is gone
          var edge = gone * order.of / all;
          cells = animEach(cells, function (cell, at) { var hot = going ? (edge - at) / 4 : 1 - (edge - at) / 4; return hot > 0 ? { color: animMix(cell.color, animLike(cell.color, "#ffffff") ? "#67dcff" : "#ffffff", Math.min(1, hot)) } : null; })
            .filter(function (cell, at) { return going ? edge - at < 4 : edge >= at; });
        } else if (way === "fade") {
          if (going ? softOut : softIn) alpha = going ? (ends[3] - time) / all : time / all;
          else { var level = (going ? all - gone : gone + ANIM_TICK) / (all + ANIM_TICK); cells = animEach(cells, function (cell) { return { color: animMix("#000000", cell.color, level) }; }); }
        } else {
          var there = function (at) { return going ? order.before[at] * all < (all - gone) * order.of : order.before[at] * all <= gone * order.of; };
          cells = way === "decode" ? animEach(cells, function (cell, at) { return there(at) || cell.c === " " ? null : { obf: true }; }) : cells.filter(function (cell, at) { return there(at); });
        }
      }
      var typing = way === "typewriter";
      if (cursor && (typing || (phase === 1 && Math.floor(u / 500) % 2 === 0))) {
        var end = GameScreen.length(cells), like = cells.length ? cells[cells.length - 1].color : "#ffffff";
        cells = cells.concat(signs.map(function (sign) { return { c: sign.c, x: end + sign.x, color: like }; }));
      }
      cells = animMoved(cells, shift);
      if (way === "slide") cells = cells.filter(function (cell) { return cell.x >= 0 && cell.x + GameScreen.wide(cell.c, cell.bold) <= width; });
      if (s.track) cells = dots(cells);
      return { cells: cells, width: width, alpha: Math.max(0, Math.min(1, alpha)), left: phase === 0 ? 1 : phase === 1 ? (stay - u) / stay : 0 };
    }
  };
}

// The lines of `frames`: a text each, or "300ms | text" where one lasts longer than the others.
function animFrameLines(text) {
  return String(text || "").split("\n").map(function (line) {
    var found = /^(\d+(?:\.\d+)?(?:ms|s)) \| ?(.*)$/.exec(line);
    return found ? { text: found[2], ms: animMillis(found[1], 0) } : { text: line, ms: 0 };
  });
}
function animFrameText(list) { return list.map(function (one) { return (one.ms ? (one.ms % 1000 ? one.ms + "ms" : one.ms / 1000 + "s") + " | " : "") + one.text; }).join("\n"); }
var ANIM_FRAME = 150; // how long a frame of one's own is seen
function animSpeed(v) { return Math.max(ANIM_TICK, animMillis(v.speed, ANIM_FRAME)); }

// One line at one place: its sentences one after another, or the frames somebody drew.
function animLine(v) {
  var s = animSettings(v), parts = [], phases = [], round = 0, me = { v: v, s: s, size: ANIM_PLACES[s.show], own: v.frames !== undefined && v.frames !== "", softIn: false, softOut: false };
  if (me.own) {
    parts = animFrameLines(v.frames).map(function (one) { var cells = animCells(one.text); return { cells: cells, wide: GameScreen.length(cells), lasts: Math.max(ANIM_TICK, animTicks(one.ms || animSpeed(v))) }; });
    me.width = parts.reduce(function (all, one) { return Math.max(all, one.wide); }, 0);
    parts.forEach(function (one, at) { phases.push({ name: "frame", from: round, to: round += one.lasts, part: at }); });
    me.empty = !me.width;
  } else {
    parts = String(v.text || "").split("\n").filter(function (one) { return one.trim(); }).map(function (one) { return animSentence(one, s); });
    me.width = parts.reduce(function (all, one) { return Math.max(all, one.width); }, 0);
    me.empty = !parts.some(function (one) { return !one.empty; });
    parts.forEach(function (one, at) {
      ["in", "while", "end", "out"].forEach(function (name, place) {
        var from = place ? one.ends[place - 1] : 0;
        if (one.ends[place] > from) phases.push({ name: name, from: round + from, to: round + one.ends[place], part: at });
      });
      round += one.lasts;
    });
  }
  me.parts = parts; me.round = round; me.lasts = round * s.times;
  me.phases = phases;
  me.counts = parts.some(function (one) { return one.counts; });
  function find(time) { // the sentence or the frame at that moment, and how long it has been there
    for (var at = 0, from = 0; at < parts.length; at++) { if (time < from + parts[at].lasts) return [at, time - from]; from += parts[at].lasts; }
    return null;
  }
  me.at = function (time) {
    if (time < 0 || time >= me.lasts || !round) return null;
    var turn = Math.floor(time / round), found = find(time - turn * round), one = parts[found[0]], frame;
    if (me.own) frame = { cells: one.cells, width: s.still ? me.width : one.wide, alpha: 1, left: 1 };
    else frame = one.at(found[1], me.softIn && turn === 0 && found[0] === 0, me.softOut && turn === s.times - 1 && found[0] === parts.length - 1);
    frame = animReal(frame);
    frame.part = found[0];
    var left = me.counts ? frame.left : 1 - time / me.lasts;
    frame.progress = s.progress === "drain" || (!s.progress && me.counts) ? left : s.progress === "fill" ? 1 - left : s.progress === "" ? 1 : Math.max(0, Math.min(1, Number(s.progress) || 0));
    return frame;
  };
  me.sounds = function () { // [when, which, how high]
    var list = [], begin = 0, line = s;
    for (var turn = 0; turn < Math.min(s.times, 50) && !me.own; turn++) parts.forEach(function (one) {
      if (v["in-sound"] && one.ends[0]) {
        var last = -1;
        (one.orders[0].of && !ANIM_ONCE[line.comes] ? one.orders[0].before.filter(function (step, at) { return one.letters[at].c !== " "; }).sort(function (a, b) { return a - b; }) : [0]).forEach(function (step) {
          var when = Math.floor((one.orders[0].of && !ANIM_ONCE[line.comes] ? step * one.ends[0] / one.orders[0].of : 0) / ANIM_TICK) * ANIM_TICK;
          if (when > last) list.push([begin + when, v["in-sound"], 1]);
          last = when;
        });
      }
      if (v["count-sound"] && one.counts) for (var second = 0; second <= one.stay; second += 1000) list.push([begin + one.ends[0] + second, v["count-sound"], second === one.stay ? 2 : 1]);
      begin += one.lasts;
    });
    return list;
  };
  return me;
}

// Which entries of a list of actions play together, found as the plugin finds them (AnimationAction.join): one that does not
// wait lets the next one begin with it, when the same people see that one and its place is still free. For every entry the
// first one of its group, -1 for what is no animation. everyone: nobody in particular is there to see one that says nothing.
function animGroups(list, everyone) {
  var taken = [], first = -1, before = null;
  return list.map(function (one, at) {
    if (one.type !== "animation") { before = null; return -1; }
    var v = one.fields || {}, show = animSettings(v).show, who = [v.to || (everyone ? "everyone" : "player"), v["if-busy"] || "replace"].join(" ").toLowerCase() + " " + (v.view_permission || "");
    if (!before || before.waits || before.who !== who || taken.indexOf(show) >= 0) { taken = []; first = at; }
    taken.push(show);
    before = { who: who, waits: String(v.wait).toLowerCase() !== "false" };
    return first;
  });
}

// Where a screen that must not move stands: the first moment at which as many lines as ever are there with all their letters.
function animWhole(scene) {
  var there = [], best = 0, most = 0;
  scene.lines.forEach(function (line) {
    if (line.own) { if (line.phases.length) there.push([line.from, line.from + line.lasts, line]); return; }
    line.phases.forEach(function (phase) { if (phase.name === "while") there.push([line.from + phase.from, line.from + phase.to, line]); });
  });
  there.forEach(function (one) {
    var with_ = new Set(there.filter(function (other) { return other[0] <= one[0] && one[0] < other[1]; }).map(function (other) { return other[2]; })).size;
    if (with_ > most || with_ === most && one[0] < best) { most = with_; best = one[0]; }
  });
  return Math.min(best + ANIM_TICK, scene.lasts);
}

// Lines that play at the same time, each at its own place.
function animScene(list) {
  var lines = list.map(function (v) { var line = animLine(v); line.from = animTicks(animMillis(v.after, 0)); return line; });
  function moves(line) { return ["colors", "wave", "sparkle", "lights"].indexOf(line.s.does) >= 0; } // also while it comes and goes
  function other(line) { return lines.filter(function (one) { return one !== line && (one.s.show === "title" || one.s.show === "subtitle"); })[0]; }
  lines.forEach(function (line) {
    var big = line.s.show === "title" || line.s.show === "subtitle", pair = big ? other(line) : null, last = line.parts[line.parts.length - 1];
    if (line.own || !line.parts.length || moves(line)) return;
    // The game fades a title and its subtitle together, so only what they do together is faded by it, and nothing about a
    // text can change meanwhile. An action bar fades by itself two seconds after it was last sent, so only one that stands
    // still can.
    if (big) {
      if (pair && moves(pair)) return;
      line.softIn = !pair || (pair.s.comes === "fade" && !pair.own && pair.from === line.from && !!pair.parts[0] && pair.parts[0].ends[0] === line.parts[0].ends[0]);
      line.softOut = !pair || (pair.s.goes === "fade" && !pair.own && pair.from + pair.lasts === line.from + line.lasts && !!pair.parts.length && last.ends[3] - last.ends[2] === pair.parts[pair.parts.length - 1].ends[3] - pair.parts[pair.parts.length - 1].ends[2]);
    } else if (line.s.show === "actionbar") line.softOut = line.s.does === "none" && !line.counts && line.s.stay >= 2000 && last.ends[3] - last.ends[2] === 1000 && !line.s.cursor;
  });
  return {
    lines: lines, lasts: lines.reduce(function (all, line) { return Math.max(all, line.from + line.lasts); }, 0),
    at: function (time) {
      var scene = { bars: [] };
      lines.forEach(function (line) {
        var frame = line.at(time - line.from);
        if (!frame) return;
        var one = { letters: frame.cells, width: frame.width, alpha: frame.alpha, color: line.s.color, overlay: line.s.overlay, progress: frame.progress };
        if (line.s.show === "bossbar") scene.bars.push(one); else scene[line.s.show] = one;
      });
      return scene;
    },
    sounds: function () { return [].concat.apply([], lines.map(function (line) { return line.sounds().map(function (one) { return [one[0] + line.from, one[1], one[2]]; }); })).sort(function (a, b) { return a[0] - b[0]; }); }
  };
}

// ---- frame by frame ------------------------------------------------------------------------------------------------------
// The moments of a line as frames, each as a text: what somebody edits after taking an animation apart.
function animFrames(line, most) {
  var wide = 0, time;
  for (time = 0; time < line.round; time += animTicks(line.round / 2000) || ANIM_TICK) wide = Math.max(wide, line.at(time).width);
  for (var step = ANIM_TICK; ; step = Math.max(step + ANIM_TICK, animTicks(step * 1.2))) { // longer steps until it is few enough
    var list = [], before = null;
    for (time = 0; time < line.round && list.length <= most; time += step) {
      var frame = line.at(time), text = animWrite(animMoved(frame.alpha < 1 ? animEach(frame.cells, function (cell) { return { color: animMix("#000000", cell.color, frame.alpha) }; }) : frame.cells, Math.floor(wide / 2) - Math.floor(frame.width / 2)));
      if (text === before) list[list.length - 1].ms += step; else list.push({ text: text, ms: step });
      before = text;
    }
    if (list.length <= most) return list;
  }
}
var ANIM_STYLES = [["bold", "b"], ["italic", "i"], ["underline", "u"], ["strike", "st"], ["obf", "obf"]];
// Letters as a text with tags. A style is opened once for all the letters that have it, and the colours stand inside it.
function animWrite(cells) {
  var out = "", colour = "#ffffff", outside = colour, open = "", at = 0;
  function style(to) { // closing a style also ends the colours that began in it
    if (to === open) return;
    if (open) { out += open.split(" ").reverse().map(function (tag) { return "</" + tag + ">"; }).join(""); colour = outside; }
    open = to;
    if (open) { outside = colour; out += open.split(" ").map(function (tag) { return "<" + tag + ">"; }).join(""); }
  }
  cells.forEach(function (cell) {
    var gap = animGap(cell.x - at), mine = ANIM_STYLES.filter(function (one) { return cell[one[0]]; }).map(function (one) { return one[1]; }).join(" ");
    if (gap > 0) { // a space is 4 pixels wide, a bold one 5
      var bold = 0, plain = 0;
      for (var b = 0; b < 4; b++) if (gap - 5 * b >= 0 && (gap - 5 * b) % 4 === 0) { bold = b; plain = (gap - 5 * b) / 4; break; }
      if (bold) { style("b"); out += " ".repeat(bold); }
      if (plain) { style(""); out += " ".repeat(plain); }
    }
    style(mine);
    if (cell.color !== colour && cell.c !== " ") { out += "<" + cell.color + ">"; colour = cell.color; }
    out += cell.c === "<" ? "\\<" : cell.c;
    at = cell.x + GameScreen.wide(cell.c, cell.bold);
  });
  style("");
  return out;
}

// ---- somebody's own words in the colours of an example ---------------------------------------------------------------------
var ANIM_VALUES = /%[a-z0-9_]+%|<count>|<bar>/gi; // what stands in a text for a value
function animKnit(text) { // its letters without tags, a value as one letter: [{ c, own: the value, key: how it looks }], line by line
  var values = [];
  var lines = mcParseLines(String(text || "").replace(ANIM_VALUES, function (one) { values.push(one); return String.fromCharCode(0xe000 + values.length - 1); }));
  return lines.map(function (parts) {
    return animLetters(parts).map(function (cell) {
      var value = values[cell.c.charCodeAt(0) - 0xe000];
      return { c: cell.c, own: value || "", color: cell.color, bold: !!cell.bold, italic: cell.italic, underline: cell.underline, strike: cell.strike, obf: cell.obf, key: [cell.color, !!cell.bold, !!cell.italic, !!cell.underline, !!cell.strike, !!cell.obf].join() };
    });
  });
}
// `text` takes the colours of `like`: one look for its words, one for its values. A text with colours of its own keeps them.
function animDress(text, like) {
  var lines = animKnit(text), all = [].concat.apply([], lines).filter(function (one) { return one.c !== " "; }), from = [].concat.apply([], animKnit(like)), often = {}, kinds = {};
  all.forEach(function (one) { kinds[(one.own ? "value " : "word ") + one.key] = true; });
  var many = Object.keys(kinds), counts = /<count>/.test(like) && !/<count>|<bar>/.test(text);
  if (many.filter(function (kind) { return kind.charAt(0) === "w"; }).length > 1 || many.filter(function (kind) { return kind.charAt(0) === "v"; }).length > 1) return text + (counts ? " <count>" : "");
  from.forEach(function (one) { if (!one.own && /[\p{L}\p{N}]/u.test(one.c)) (often[one.key] = often[one.key] || { n: 0, like: one }).n++; });
  var looks = Object.keys(often).map(function (key) { return often[key]; }).sort(function (a, b) { return b.n - a.n; }), words = (looks[0] || { like: {} }).like, values = from.filter(function (one) { return one.own; })[0] || (looks[1] || looks[0] || { like: {} }).like;
  var alike = (words.color || "#ffffff") === (values.color || "#ffffff");
  function dress(string, tags) { var bare = string.trim(); return tags.length && bare ? string.replace(bare, function () { return "<" + tags.join("><") + ">" + bare + "</" + tags.slice().reverse().join("></") + ">"; }) : string; }
  function colour(look) { var hex = look.color || "#ffffff"; return hex === "#ffffff" ? [] : [TEXT_COLOURS.filter(function (name) { return mcColourOf(name).toLowerCase() === hex; })[0] || hex]; }
  function tags(own, look) { return (alike ? [] : colour(look)).concat(ANIM_STYLES.filter(function (style) { return style[0] === "bold" ? look.bold : own[style[0]]; }).map(function (style) { return style[1]; })); }
  return lines.map(function (cells) {
    var runs = [];
    function add(string, how) { // neighbours that look the same share their tags
      var last = runs[runs.length - 1];
      if (last && (!how || last.how.join() === how.join())) last.text += string; else runs.push({ text: string, how: how || [] });
    }
    cells.forEach(function (one) { if (one.own) add(one.own, tags(one, values)); else add(one.c === "<" ? "\\<" : one.c, one.c === " " ? null : tags(one, words)); });
    if (counts && runs.length) { add(" "); add("<count>", tags({}, values)); }
    return dress(runs.map(function (run) { return dress(run.text, run.how); }).join(""), alike ? colour(words) : []);
  }).join("\n");
}
