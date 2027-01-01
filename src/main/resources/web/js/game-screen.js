"use strict";

// The game's screen, drawn: what a player sees, without Minecraft. It is the window the game opens with, 854 x 480 at the GUI
// scale it then chooses (2), so 427 x 240 pixels of its interface. Where each text stands, how wide each letter is and how
// long it takes to fade were measured in the client of Minecraft 26.4.1. Every picture on it is drawn here.
var GameScreen = (function () {
  // ---- letters: rows from the top of the line, # is a pixel; "2:" starts at the third row
  var LETTERS = {
    A: ".###./#...#/#####/#...#/#...#/#...#/#...#", B: "####./#...#/####./#...#/#...#/#...#/####.", C: ".###./#...#/#..../#..../#..../#...#/.###.",
    D: "####./#...#/#...#/#...#/#...#/#...#/####.", E: "#####/#..../###../#..../#..../#..../#####", F: "#####/#..../###../#..../#..../#..../#....",
    G: ".####/#..../#..##/#...#/#...#/#...#/.###.", H: "#...#/#...#/#####/#...#/#...#/#...#/#...#", I: "###/.#./.#./.#./.#./.#./###",
    J: "....#/....#/....#/....#/....#/#...#/.###.", K: "#...#/#..#./###../#..#./#...#/#...#/#...#", L: "#..../#..../#..../#..../#..../#..../#####",
    M: "#...#/##.##/#.#.#/#...#/#...#/#...#/#...#", N: "#...#/##..#/#.#.#/#..##/#...#/#...#/#...#", O: ".###./#...#/#...#/#...#/#...#/#...#/.###.",
    P: "####./#...#/####./#..../#..../#..../#....", Q: ".###./#...#/#...#/#...#/#...#/#..#./.##.#", R: "####./#...#/####./#...#/#...#/#...#/#...#",
    S: ".####/#..../.###./....#/....#/#...#/.###.", T: "#####/..#../..#../..#../..#../..#../..#..", U: "#...#/#...#/#...#/#...#/#...#/#...#/.###.",
    V: "#...#/#...#/#...#/#...#/.#.#./.#.#./..#..", W: "#...#/#...#/#...#/#...#/#.#.#/##.##/#...#", X: "#...#/.#.#./..#../.#.#./#...#/#...#/#...#",
    Y: "#...#/.#.#./..#../..#../..#../..#../..#..", Z: "#####/....#/...#./..#../.#.../#..../#####",
    a: "2:.###./....#/.####/#...#/.####", b: "#..../#..../#.##./##..#/#...#/#...#/####.", c: "2:.###./#...#/#..../#...#/.###.", d: "....#/....#/.##.#/#..##/#...#/#...#/.####",
    e: "2:.###./#...#/#####/#..../.####", f: "..##/.#../####/.#../.#../.#../.#..", g: "2:.####/#...#/#...#/.####/....#/####.", h: "#..../#..../#.##./##..#/#...#/#...#/#...#",
    i: "#/./#/#/#/#/#", j: "....#/...../....#/....#/....#/#...#/#...#/.###.", k: "#.../#.../#..#/#.#./##../#.#./#..#", l: "#./#./#./#./#./#./.#",
    m: "2:##.#./#.#.#/#.#.#/#...#/#...#", n: "2:####./#...#/#...#/#...#/#...#", o: "2:.###./#...#/#...#/#...#/.###.", p: "2:#.##./##..#/#...#/####./#..../#....",
    q: "2:.##.#/#..##/#...#/.####/....#/....#", r: "2:#.##./##..#/#..../#..../#....", s: "2:.####/#..../.###./....#/####.", t: ".#./.#./###/.#./.#./.#./..#",
    u: "2:#...#/#...#/#...#/#...#/.####", v: "2:#...#/#...#/#...#/.#.#./..#..", w: "2:#...#/#...#/#.#.#/#.#.#/.####", x: "2:#...#/.#.#./..#../.#.#./#...#",
    y: "2:#...#/#...#/#...#/.####/....#/####.", z: "2:#####/...#./..#../.#.../#####",
    "đ": "....#./..####/....#./.##.#./#..##./#...#./.####.", "Đ": ".####./.#...#/####.#/.#...#/.#...#/.#...#/.####.",
    0: ".###./#...#/#..##/#.#.#/##..#/#...#/.###.", 1: "..#../.##../..#../..#../..#../..#../#####", 2: ".###./#...#/....#/..##./.#.../#...#/#####",
    3: ".###./#...#/....#/..##./....#/#...#/.###.", 4: "...##/..#.#/.#..#/#...#/#####/....#/....#", 5: "#####/#..../####./....#/....#/#...#/.###.",
    6: "..##./.#.../#..../####./#...#/#...#/.###.", 7: "#####/#...#/....#/...#./..#../..#../..#..", 8: ".###./#...#/#...#/.###./#...#/#...#/.###.", 9: ".###./#...#/#...#/.####/....#/...#./.##..",
    ".": "6:#", ",": "6:#/#", ":": "2:#/./././#", ";": "2:#/./././#/#", "!": "#/#/#/#/#/./#", "?": ".###./#...#/....#/...#./..#../...../..#..", "'": "#/#", "\"": "#.#/#.#",
    "(": "..#/.#./#../#../#../.#./..#", ")": "#../.#./..#/..#/..#/.#./#..", "[": "###/#../#../#../#../#../###", "]": "###/..#/..#/..#/..#/..#/###", "{": "..#/.#./.#./#../.#./.#./..#", "}": "#../.#./.#./..#/.#./.#./#..",
    "<": "...#/..#./.#../#.../.#../..#./...#", ">": "#.../.#../..#./...#/..#./.#../#...", "/": "....#/...#./...#./..#../.#.../.#.../#....", "\\": "#..../.#.../.#.../..#../...#./...#./....#", "|": "#/#/#/#/#/#/#",
    "+": "1:..#../..#../#####/..#../..#..", "-": "3:#####", "=": "2:#####/...../...../#####", "_": "7:#####", "*": "#.#/.#./#.#", "#": ".#.#./.#.#./#####/.#.#./#####/.#.#./.#.#.",
    "%": "#...#/#..#./...#./..#../.#.../.#..#/#...#", "&": "..#../.#.#./..#../.##.#/#.##./#..#./.##.#", "@": "1:.####./#....#/#.##.#/#.#..#/#.####/#...../.####.", "$": "..#../.####/#..../.###./....#/####./..#..", "^": "..#../.#.#./#...#", "~": ".##..#/#..##.", "`": "#./.#",
    "█": "########/########/########/########/########/########/########/########", "▄": "4:########/########/########/########", "▀": "########/########/########/########",
    "▌": "####/####/####/####/####/####/####/####", "▐": "....####/....####/....####/....####/....####/....####/....####/....####",
    "■": "2:#####/#####/#####/#####/#####", "►": "1:#..../###../#####/###../#....", "→": "1:...#../....#./######/....#./...#..", "←": "1:..#.../.#..../######/.#..../..#...", "•": "3:##/##", "·": "3:#",
    // signs, as wide as the ones of the game and drawn for this page
    "★": "...#.../...#.../#######/.#####./..###../.##.##./.#...#.", "☆": "...#.../..#.#../###.###/#.....#/.#...#./.#.#.#./.##.##.", "✔": ".....#/....##/...##./#.##../####../.##.../......",
    "✘": "#...##/##..#./.####./..##../.####./##..#./#...##", "❤": ".##.##./#######/#######/#######/.#####./..###../...#...", "♦": "..#../.###./.###./#####/.###./.###./..#..",
    "●": "2:.##./####/####/.##.", "⚔": "#.....#/.#...#./..#.#../...#.../#.#.#.#/.#...#./#.#.#.#", "☠": ".#####./#######/#..#..#/#..#..#/###.###/.#####./.#.#.#.",
    "⛏": ".#####../...####./....###./...##.##/..##..##/.##....#/##.....#", "⚡": "...#./..##./.##../#####/..##./.##../.#...", "☀": "#..##..#/......../..####../#.####.#/#.####.#/..####../......../#..##..#",
    "☽": "..####../....###./.....###/.....###/.....###/.....###/....###./..####..", "❄": "...#.../.#.#.#./..###../#######/..###../.#.#.#./...#...", "⚑": "#####../#######/######./#######/#####../#....../#......",
    "⌛": "#######/.#####./..###../...#.../..#.#../.#.#.#./#######", "♪": "..#../..##./..#.#/..#.#/###../###..", "✉": "1:#######/##...##/#.#.#.#/#..#..#/#.....#/#######",
    "⚠": "....#..../...###.../..##.##../..##.##../.###.###./.#######./####.####/#########", "»": "1:#..#../.#..#./..#..#/.#..#./#..#..", "«": "1:..#..#/.#..#./#..#../.#..#./..#..#",
    "▶": "#...../###.../#####./######/#####./###.../#.....", "◀": ".....#/...###/.#####/######/.#####/...###/.....#",
    "░": "#...#../..#...#/#...#../..#...#/#...#../..#...#/#...#../..#...#", "▒": "#.#.#.#./.#.#.#.#/#.#.#.#./.#.#.#.#/#.#.#.#./.#.#.#.#/#.#.#.#./.#.#.#.#", "▓": "###.###./#.###.##/###.###./#.###.##/###.###./#.###.##/###.###./#.###.##",
    "▁": "7:####", "▂": "6:####/####", "▃": "5:####/####/####", "▅": "3:####/####/####/####/####", "▆": "2:####/####/####/####/####/####", "▇": "1:####/####/####/####/####/####/####",
    "□": "2:#####/#...#/#...#/#...#/#####", "✦": "...#.../...#.../..###../#######/..###../...#.../...#...", "│": "..#../..#../..#../..#../..#../..#../..#../..#..", "➜": "1:...#.../....##./######./#######/######./....##./...#...", "☁": "1:...##.../..####../.######./.#######/########/.######.", "✿": "..#.#../.#####./####.##/.##.##./##.####/.#####./..#.#..", "✈": "..#..../..##.../#..##../#######/#..##../..##.../..#....",
    "…": "6:#..#..#", "°": ".##./#..#/#..#/.##."
  };
  // Marks over a letter: columns from its middle, rows counted up from it (1 leaves a row free). Two marks stand beside each
  // other, and a capital letter is made lower for them, as in the game's font.
  var GRAVE = "\u0300", ACUTE = "\u0301", ROOF = "\u0302", TILDE = "\u0303", BREVE = "\u0306", HOOK = "\u0309", HORN = "\u031b", DOT = "\u0323";
  var MARKS = {};
  MARKS[GRAVE] = [[0, 1], [-1, 2]]; MARKS[ACUTE] = [[0, 1], [1, 2]]; MARKS[ROOF] = [[-1, 1], [1, 1], [0, 2]]; MARKS[TILDE] = [[-1, 1], [1, 1], [0, 2], [2, 2]];
  MARKS[BREVE] = [[0, 1], [1, 1], [-1, 2], [2, 2]]; MARKS[HOOK] = [[0, 1], [1, 2], [-1, 3], [0, 3]];
  function moved(dots, x, y) { return dots.map(function (at) { return [at[0] + x, at[1] + y]; }); }
  var BOWL = [[-1, 1], [0, 1], [1, 1], [-2, 2], [2, 2]];
  MARKS[ROOF + ACUTE] = moved(MARKS[ROOF], -1, 0).concat(moved(MARKS[ACUTE], 1, 2)); MARKS[ROOF + GRAVE] = moved(MARKS[ROOF], 1, 0).concat(moved(MARKS[GRAVE], -1, 2));
  MARKS[ROOF + HOOK] = moved(MARKS[ROOF], -1, 0).concat(moved(MARKS[HOOK], 1, 1)); MARKS[ROOF + TILDE] = moved(MARKS[ROOF], 0, -1).concat(moved(MARKS[TILDE], 0, 2));
  MARKS[BREVE + ACUTE] = BOWL.concat(moved(MARKS[ACUTE], 0, 2)); MARKS[BREVE + GRAVE] = BOWL.concat(moved(MARKS[GRAVE], 0, 2));
  MARKS[BREVE + TILDE] = BOWL.concat(moved(MARKS[TILDE], 0, 2)); MARKS[BREVE + HOOK] = moved(BOWL, 0, -1).concat(moved(MARKS[HOOK], 0, 1));
  // Signs that the list has no picture of still take the room they take in the game.
  var ROOM = { "\u2192": 8, "\u2190": 8, "\u2605": 8, "\u2606": 8, "\u00bb": 7, "\u00ab": 7, "\u25cb": 6, "\u2500": 9, "\u2502": 6, "\u2013": 7, "\u2014": 9, "\u00b0": 5, "\u20ac": 7, "\u00a3": 6, "\u00a9": 8 };
  var known = Object.create(null);

  function lower(rows, by) { // takes away rows that are like the one above them, from the bottom up
    rows = rows.slice();
    for (var y = rows.length - 1; y > 0 && by > 0; y--) if (rows[y] === rows[y - 1]) { rows.splice(y, 1); by--; }
    return rows;
  }
  function glyph(c) {
    if (known[c]) return known[c];
    var parts = LETTERS[c] ? [c] : c.normalize("NFD").split(""), rows = LETTERS[parts[0]], dots = [], wide = 0;
    if (!rows || parts.slice(1).some(function (mark) { return mark !== HORN && mark !== DOT && !MARKS[mark]; })) return known[c] = strange(c);
    var top = /^\d:/.test(rows) ? Number(rows[0]) : 0, over = parts.slice(1).filter(function (mark) { return MARKS[mark]; }).join("");
    if (over && parts[0] === "i") rows = "2:#/#/#/#/#", top = 2; // the marks take the place of its dot
    rows = rows.replace(/^\d:/, "").split("/");
    var from = top;
    if (top === 0 && over) { from = over.length > 1 ? 2 : over === HOOK ? 1 : 0; top = parts[0] === "O" && from ? 1 : from; rows = lower(rows, top); from = Math.max(from, top); }
    if (parts[0] === "y" && parts.indexOf(DOT) > 0) rows = lower(rows, 1);
    rows.forEach(function (row, y) {
      wide = Math.max(wide, row.length);
      for (var x = 0; x < row.length; x++) if (row[x] === "#") dots.push([x, top + y]);
    });
    var middle = (wide - 1) >> 1, letter = wide;
    (c === "\u1ed6" ? MARKS[ROOF].concat(moved(MARKS[TILDE], 0, 2)) : MARKS[over] || []).forEach(function (at) { dots.push([middle + at[0], from - 1 - at[1]]); });
    if (parts.indexOf(HORN) > 0) dots.push([letter + 1, top], [letter + 1, top + 1], [letter, top + 2]);
    if (parts.indexOf(DOT) > 0) dots.push([middle, 8]);
    var left = Math.min.apply(null, dots.map(function (dot) { return dot[0]; }).concat(0)), right = Math.max.apply(null, dots.map(function (dot) { return dot[0]; }).concat(wide - 1));
    dots = dots.map(function (dot) { return [dot[0] - left, dot[1]]; });
    return known[c] = { dots: dots, wide: ROOM[c] || right - left + 2 };
  }
  // A letter that is not in the list: drawn small with the browser's font and read back as pixels.
  function strange(c) {
    var paper = document.createElement("canvas"), pen = paper.getContext("2d", { willReadFrequently: true }), dots = [], wide = 0;
    paper.width = paper.height = 16;
    pen.font = "8px sans-serif";
    pen.textBaseline = "alphabetic";
    pen.fillText(c, 1, 10);
    var seen = pen.getImageData(0, 0, 16, 16).data;
    for (var y = 0; y < 16; y++) for (var x = 0; x < 16; x++) if (seen[(y * 16 + x) * 4 + 3] > 110) { dots.push([x - 1, y - 3]); wide = Math.max(wide, x); }
    return { dots: dots, wide: ROOM[c] || (wide || 4) + 1 };
  }

  // ---- the world behind it: hills of blocks, by day, in the evening and at night
  var LIGHT = {
    day: { sky: ["#5d9bef", "#669ff0", "#70a6f1", "#7aadf2", "#84b4f3", "#8fbbf4", "#9ac2f5", "#a5c9f6", "#b0d0f7", "#bbd7f8", "#c6def9", "#d2e6fa"], stars: 0, disc: [.2, 16, "#fff9df", "#ffffff", "255,250,214"], cloud: ["rgba(255,255,255,.88)", "rgba(178,198,224,.8)"],
      far: ["#88aba6", "#9cbcb5"], near: ["#6b9a72", "#80ad83"], tree: ["#6b4a33", "#3d7434", "#579549"], ground: ["#7c5c45", "#8c6b52", "#6b4c38"], grass: ["#5d9a40", "#7bbb59"], dusk: .22 },
    evening: { sky: ["#131a36", "#19224a", "#232c5d", "#333a70", "#4a467f", "#675286", "#885f88", "#aa6d83", "#c97f7a", "#e2966f", "#f2b26d", "#f9cd80"], stars: 1, disc: [.71, -34, "#ffe9b0", "#fff6d9", "255,226,150"], cloud: ["rgba(255,214,196,.30)", "rgba(120,90,130,.30)"],
      far: ["#6a5480", "#8a6a90"], near: ["#453f68", "#5d5180"], tree: ["#3a2a26", "#26402f", "#2e4d37"], ground: ["#4a372e", "#57423a", "#3d2d26"], grass: ["#466b3c", "#5f8c4e"], dusk: .62 },
    night: { sky: ["#05070f", "#070a14", "#090d19", "#0b101f", "#0d1325", "#0f172b", "#121b31", "#151f38", "#18243f", "#1b2847", "#1f2d4f", "#233257"], stars: 2.4, disc: [.76, 22, "#cfd8e8", "#eef3fb", "190,208,240"], cloud: ["rgba(92,108,146,.34)", "rgba(40,50,80,.34)"],
      far: ["#1a2138", "#242d4a"], near: ["#121829", "#1b233b"], tree: ["#15131a", "#101d20", "#172a2c"], ground: ["#1b1a21", "#24222b", "#141319"], grass: ["#1a2c27", "#254038"], dusk: .4 }
  };
  function chance(seed) { var x = Math.sin(seed * 127.1 + 11.7) * 43758.5453; return x - Math.floor(x); }
  function world(w, h, name) {
    var paper = document.createElement("canvas"), pen = paper.getContext("2d"), look = LIGHT[name], x, y, i;
    paper.width = w; paper.height = h;
    function box(colour, bx, by, bw, bh) { pen.fillStyle = colour; pen.fillRect(Math.round(bx), Math.round(by), Math.round(bw), Math.round(bh)); }
    var far = h - 92, sky = look.sky;
    for (i = 0; i < sky.length; i++) {
      var from = Math.round(far * i / sky.length), to = Math.round(far * (i + 1) / sky.length);
      box(sky[i], 0, from, w, i === sky.length - 1 ? h - from : to - from);
      if (i) for (x = 0; x < w; x++) { if (x % 2) box(sky[i], x, from - 1, 1, 1); if (x % 4 === 0) box(sky[i], x, from - 2, 1, 1); }
    }
    for (i = 0; i < w / 7 * look.stars; i++) box("rgba(255,255,255," + (0.25 + chance(i) * 0.5).toFixed(2) + ")", chance(i + 50) * w, chance(i + 90) * far * (look.stars > 1 ? .8 : .42), 1, 1);
    var sun = Math.round(w * look.disc[0]), low = look.disc[1] < 0 ? far + look.disc[1] : look.disc[1] + 18, glow = "rgba(" + look.disc[4] + ",";
    box(glow + ".10)", sun - 16, low - 16, 60, 60); box(glow + ".16)", sun - 8, low - 8, 44, 44); box(look.disc[2], sun, low, 28, 28); box(look.disc[3], sun + 3, low + 3, 22, 22);
    if (name === "night") [[6, 7, 5, 4], [15, 5, 4, 3], [13, 15, 6, 5], [6, 18, 3, 3]].forEach(function (spot) { box(look.disc[2], sun + spot[0], low + spot[1], spot[2], spot[3]); });
    [[0.08, 0.30, 58], [0.34, 0.17, 44], [0.55, 0.40, 70], [0.86, 0.24, 52]].forEach(function (cloud) {
      var cx = Math.round(w * cloud[0]), cy = Math.round(far * cloud[1]);
      box(look.cloud[0], cx, cy, cloud[2], 5); box(look.cloud[0], cx + 10, cy - 4, cloud[2] - 28, 4); box(look.cloud[1], cx + 6, cy + 5, cloud[2] - 14, 2);
    });
    function hills(some, base, high, block, seed) {
      for (x = 0, i = 0; x < w; x += block, i++) {
        var up = Math.sin(i * block / 46 + seed) * 0.5 + Math.sin(i * block / 19 + seed * 2.3) * 0.3 + 0.8;
        y = base - Math.round(high * up / 1.6 / (block / 2)) * (block / 2);
        box(some[0], x, y, block, h - y); box(some[1], x, y, block, 1);
      }
    }
    hills(look.far, far + 4, 46, 6, 0.6);
    hills(look.near, far + 10, 34, 8, 2.9);
    // trees on the last hill, then the ground
    var ground = [];
    for (x = 0, i = 0; x < w; x += 12, i++) ground.push(far + 14 - Math.round((Math.sin(i / 3.7 + 1) + Math.sin(i / 1.9)) * 1.1) * 6);
    [2, 7, 9, 15, 24, 29, 33].forEach(function (at) {
      if (ground[at] === undefined) return;
      var tx = at * 12, ty = ground[at];
      box(look.tree[0], tx + 4, ty - 16, 4, 16); box(look.tree[1], tx - 6, ty - 28, 24, 12); box(look.tree[2], tx - 6, ty - 28, 24, 2); box(look.tree[1], tx, ty - 34, 12, 6); box(look.tree[2], tx, ty - 34, 12, 2);
    });
    ground.forEach(function (top, at) {
      var gx = at * 12;
      box(look.ground[0], gx, top, 12, h - top); box(look.grass[0], gx, top, 12, 4); box(look.grass[1], gx, top, 12, 1);
      for (i = 0; i < 12; i += 2) if (chance(at * 13 + i) > 0.5) box(look.grass[0], gx + i, top + 4, 2, 1 + Math.round(chance(at + i * 7)));
      for (i = 0; i < 14; i++) box(chance(at * 3 + i) > 0.5 ? look.ground[1] : look.ground[2], gx + Math.floor(chance(at * 31 + i) * 11), top + 7 + Math.floor(chance(at * 17 + i * 5) * (h - top)), 2, 1);
    });
    for (y = far; y < h; y++) box("rgba(10,12,20," + (Math.min(1, (y - far) / 60) * look.dusk).toFixed(3) + ")", 0, y, w, 1);
    hud(pen, box, w, h);
    return paper;
  }

  // ---- what lies over the world: its places are those of the game, the pictures are drawn for this page, . is empty
  var INKS = {
    heart: { "#": "#08080a", r: "#f51c1c", w: "#ffd0cc", q: "#b41515" }, food: { "#": "#08080a", l: "#d8a878", b: "#a87646", d: "#6c4522", r: "#c5372b", e: "#f6e9c6" },
    gem: { o: "#0f4a44", d: "#1b8f80", t: "#2cc4ad", c: "#44ead2", p: "#c4fff6", n: "#4b3616", m: "#80602a", u: "#2a1f0c" }, bread: { x: "#5e4517", y: "#8d681f", z: "#b3822a", w: "#cf9f3e", v: "#3b2b0e" },
    iron: { o: "#3a3a3d", w: "#fafafa", l: "#cdcdd1", g: "#929297", d: "#6d6d73", m: "#80602a", n: "#5f461b", u: "#2a1f0c", a: "#2547b8", b: "#3a63e0", c: "#6b90f5", y: "#ffd21f", r: "#ff9417", h: "#fff7b0" },
    armour: { "#": "#08080a", w: "#e9eaf3", l: "#bbbcc6", d: "#6e6f75", e: "#3a3a3c" }
  };
  var HEART = ["..##.##..", ".#rr#rr#.", "#rwrrrrr#", "#rrrrrrr#", "#rrrrrrr#", ".#qrrrq#.", "..#qrq#..", "...#q#...", "....#...."];
  var FOOD = ["..##.....", ".#rr#....", "#rrlb#...", "#rlbbb#..", ".#bbbd#..", "..#bdd#..", "...###e#.", "......#e#", ".......#."];
  var ARMOUR = [".##...##.", "#wl#.#wl#", "#wllwlll#", "#dllllld#", ".#wllll#.", ".#wllll#.", ".#lllld#.", ".#ddddd#.", "..#####.."];
  var SWORD = [".............ooo", "............opco", "...........opcto", "..........opcto.", ".........opcto..", "........opcto...", ".oo....opcto....", ".odo..opcto.....", "..odoopcto......", "..odddcto.......", "...odddo........", "...nodddo.......", "..nmuoodo.......", "oomu...oo.......", "odo.............", "ooo............."];
  var PICKAXE = ["................", "......oooooo....", ".....optccctonn.", "......ooodttmmn.", "..........mdtco.", ".........nmudto.", "........nmu.otco", ".......nmu..odco", "......nmu...odco", ".....nmu....odto", "....nmu......oo.", "...nmu..........", "..nmu...........", ".nmu............", ".uu.............", "................"];
  var DIAMOND = ["................", "................", "......oooo......", "....oopppcoo....", "...oppcccttco...", "..oppctppctcdo..", "..opctpppctcdo..", "..opctppcctcdo..", "..octtpcccttdo..", "..occttcctttdo..", "..odcctttttddo..", "...oddtttdddo...", "...ooddccddoo...", ".....oooooo.....", "................", "................"];
  var BREAD = ["................", ".........xxxx...", ".......xxyzzyx..", "......xzwwwzzyv.", ".....xzyywwwzyv.", "....xzwwwyzzyyv.", "...xzwwwwzyzyxv.", "..xzyywwwzzyyxv.", "..xwwwyywzzyxv..", ".xzwwwwzyzyxv...", ".xzzwwwzzyxv....", ".xyzzzzzyxv.....", ".xyyzzyyxv......", ".vxyyyyxv.......", "..vvxxvv........", "....vv.........."];
  var AXE = ["................", "........ooo.....", ".......owwlo....", "......owlllgo...", "......owlllggo..", ".......ogglllgo.", "........mugllgo.", ".......nmu.oggo.", "......nmu...oo..", ".....nmu........", "....nmu.........", "...nmu..........", "..nmu...........", "..uu............", "................", "................"];
  var BUCKET = ["................", "................", ".....oooooo.....", "...oollllllgo...", "..olabbccbbago..", "..ogabcbbbbago..", "..olooabbaoogo..", "..owlloooolggo..", "..olwlllllggdo..", "..olwllllgggdo..", "...owlllllgdo...", "...olwlllggdo...", "....owlllgdo....", "....oolllgoo....", ".....oooooo.....", "................"];
  var TORCH = ["................", "................", "................", "................", "................", "................", ".......yr.......", ".......hh.......", ".......mn.......", ".......mu.......", ".......mn.......", ".......mu.......", ".......mn.......", ".......nu.......", ".......mu.......", ".......nu......."];
  function picture(box, rows, inks, px, py) { rows.forEach(function (row, dy) { for (var dx = 0; dx < row.length; dx++) if (inks[row[dx]]) box(inks[row[dx]], px + dx, py + dy, 1, 1); }); }
  // A block as it lies in a slot: its top, its left side and its darker right side. `grain(x, row, y)` is how bright a dot is; row
  // counts from the edge of the top, above it it is below 0
  function block(box, px, py, tint, grain) {
    for (var x = 0; x < 14; x++) {
      var step = Math.floor(((x < 7 ? x : 13 - x) + 1) / 2), y; // where the top begins and ends in this column
      for (y = 4 - step; y < 12 + step; y++) {
        var row = y - 4 - step, light = grain(x, row, y) * (row < 0 ? 1.08 : x < 7 ? .84 : .62);
        box("rgb(" + tint.map(function (one) { return Math.round(one * light); }).join(",") + ")", px + 1 + x, py + y, 1, 1);
      }
    }
  }
  // Three boards on each side, for the four of the game would be a pattern of dots at this size
  function planks(box, px, py) {
    block(box, px, py, [190, 152, 96], function (x, row, y) {
      if (row < 0) return (x + 2 * y) % 6 === (x % 2 ? 1 : 0) ? .86 : 1;
      return row === 2 || row === 5 ? .76 : (x + row * 5) % 7 === 3 && row % 3 === 0 ? .88 : 1;
    });
  }
  function dirt(box, px, py) { block(box, px, py, [140, 100, 70], function (x, row, y) { return [1, .8, 1.16, 1, .64, 1, .86, 1.2, 1, .8, .94][(x * 7 + y * 4 + x * y * 3) % 11]; }); }
  // The bar of somebody who plays: weapon and tools at the left, blocks and torches beside them, water, what was found and the food
  var CARRIED = [[SWORD, "gem", 1, .86], [PICKAXE, "gem", 1, .55], [AXE, "iron", 1, .27], [planks, 64], [dirt, 37], [TORCH, "iron", 48], [BUCKET, "iron"], [DIAMOND, "gem", 7], [BREAD, "bread", 12]];
  function hud(pen, box, w, h) {
    var mid = Math.floor(w / 2), left = mid - 91, top = h - 22, aim = Math.floor((h - 15) / 2) + 7, i;
    function frame(colour, x, y, wide, high) { box(colour, x, y, wide, 1); box(colour, x, y + high - 1, wide, 1); box(colour, x, y + 1, 1, high - 2); box(colour, x + wide - 1, y + 1, 1, high - 2); }
    function text(words, x, y, colour) { write(pen, put(words.split("").map(function (c) { return { c: c, color: colour }; })), x, y, 1); }
    box("rgba(255,255,255,.78)", mid - 4, aim, 9, 1); box("rgba(255,255,255,.78)", mid, aim - 4, 1, 4); box("rgba(255,255,255,.78)", mid, aim + 1, 1, 4);
    frame("#000000", left, top, 182, 22);
    box("#949494", left + 1, top + 1, 180, 1); box("#949494", left + 1, top + 2, 1, 19); box("#5e5e5e", left + 2, top + 20, 179, 1); box("#5e5e5e", left + 180, top + 2, 1, 18);
    for (i = 0; i < 9; i++) { // each one 16 wide, with an edge around it that is lit from the lower right
      var sx = left + 3 + i * 20;
      frame("#5e5e5e", sx - 1, top + 2, 18, 18); box("#7e7e7e", sx, top + 19, 17, 1); box("#7e7e7e", sx + 16, top + 3, 1, 17); if (i) { box("#7e7e7e", sx - 2, top + 2, 1, 18); box("#5e5e5e", sx - 3, top + 2, 1, 18); }
      box("rgba(30,28,6,.73)", sx, top + 3, 16, 16); box("rgba(0,0,0,.3)", sx, top + 3, 16, 1); box("rgba(0,0,0,.3)", sx, top + 4, 1, 15);
    }
    frame("rgba(4,4,4,.7)", left - 1, top - 1, 24, 24); box("#000000", left - 1, top - 1, 24, 1);
    [["#dcefd7", 0], ["#a0b19c", 1], ["#5f6d5c", 2]].forEach(function (edge) { // the chosen one: light, middle and dark, on all four sides the same way round
      box(edge[0], left + edge[1], top + edge[1], 22 - edge[1], 1); box(edge[0], left + edge[1], top + edge[1], 1, 22 - edge[1]);
      box(edge[0], left + 19 + edge[1], top + 3, 1, 19); box(edge[0], left + 3, top + 19 + edge[1], 19, 1);
    });
    box("#0a110d", left + 1, h - 29, 180, 5); box("#0a110d", left, h - 28, 182, 3); box("#2b3730", left + 1, h - 28, 180, 1); box("#1d2822", left + 1, h - 27, 180, 1); box("#2b3730", left + 1, h - 26, 180, 1);
    box("#1f3c1f", left + 1, h - 29, 117, 5); box("#7fbb51", left + 1, h - 28, 117, 1); box("#a3de76", left + 1, h - 27, 117, 1); box("#669640", left + 1, h - 26, 117, 1);
    for (i = 1; i < 18; i++) { box("rgba(8,24,14,.5)", left + i * 10, h - 28, 1, 3); box("rgba(8,24,14,.26)", left + i * 10 - 1, h - 28, 3, 3); }
    for (i = 0; i < 10; i++) { picture(box, HEART, INKS.heart, left + i * 8, h - 39); picture(box, FOOD, INKS.food, mid + 82 - i * 8, h - 39); }
    // a full set of iron: 15 of 20, seven and a half
    for (i = 0; i < 10; i++) picture(box, ARMOUR.map(function (row) { return row.replace(/[a-z]/g, function (c, at) { return at < (i < 7 ? 9 : i > 7 ? 0 : 5) ? c : "e"; }); }), INKS.armour, left + i * 8, h - 49);
    CARRIED.forEach(function (one, slot) {
      var x = left + 3 + slot * 20, y = top + 3, many = typeof one[0] === "function" ? one[1] : one[2], whole = one[3];
      if (typeof one[0] === "function") one[0](box, x, y); else picture(box, one[0], INKS[one[1]], x, y);
      if (many > 1) text(String(many), x + 17 - 6 * String(many).length, y + 9, "#ffffff");
      if (whole) { box("#000000", x + 2, y + 13, 13, 2); box("hsl(" + Math.round(whole * 120) + ",100%,50%)", x + 2, y + 13, Math.round(whole * 13), 1); } // worn: from green to red
    });
    // the level stands over the middle of its bar, with a black edge all around
    var level = "30", from = mid - 6;
    [[1, 0], [-1, 0], [0, 1], [0, -1]].forEach(function (off) { outlined(pen, level, from + off[0], h - 35 + off[1], "#000000"); });
    outlined(pen, level, from, h - 35, "#80ff20");
  }
  function outlined(pen, words, x, y, colour) { // without the shadow that other texts have
    pen.fillStyle = colour;
    words.split("").forEach(function (c, at) { glyph(c).dots.forEach(function (dot) { pen.fillRect(x + at * 6 + dot[0], y + dot[1], 1, 1); }); });
  }

  function shade(colour) { // the shadow is a quarter as bright
    var n = parseInt(colour.slice(1), 16);
    return "rgb(" + ((n >> 16 & 255) >> 2) + "," + ((n >> 8 & 255) >> 2) + "," + ((n & 255) >> 2) + ")";
  }
  // A letter that nobody can read: another one that is as wide, a new one each time it is drawn, as the game does it.
  var asWide = null;
  function hidden(c) {
    if (!asWide) { asWide = Object.create(null); Object.keys(LETTERS).forEach(function (one) { if (/[!-~]/.test(one)) (asWide[glyph(one).wide] = asWide[glyph(one).wide] || []).push(one); }); }
    var some = asWide[glyph(c).wide] || asWide[6];
    return glyph(some[Math.floor(Math.random() * some.length)]);
  }
  // letters: [{c, x, color, bold, italic, underline, strike, obf}], x and y in pixels of the game, `size` as the game enlarges titles
  function write(pen, letters, x, y, size, flat) { // flat: without the shadow, as in windows and the sidebar
    var shapes = letters.map(function (one) { return one.c === " " ? { dots: [], wide: 4 } : one.obf ? hidden(one.c) : glyph(one.c); });
    (flat ? [0] : [size, 0]).forEach(function (off) {
      letters.forEach(function (one, at) {
        var colour = one.color || "#ffffff", shape = shapes[at], wide = shape.wide + (one.bold ? 1 : 0), left = x + one.x * size + off;
        pen.fillStyle = off ? shade(colour) : colour;
        shape.dots.forEach(function (dot) { pen.fillRect(left + (dot[0] + (one.italic ? Math.round((6 - dot[1]) / 4) : 0)) * size, y + dot[1] * size + off, (one.bold ? 2 : 1) * size, size); });
        if (one.underline) pen.fillRect(left, y + 8 * size + off, wide * size, size);
        if (one.strike) pen.fillRect(left, y + 3 * size + off, wide * size, size);
      });
    });
  }
  // The table of LETTER_WIDTHS, unfolded: capitals are letters of the game's own pictures.
  var widths = null;
  function measured(code) {
    if (!widths) {
      widths = LETTER_WIDTHS.split("/").map(function (runs) { return runs.replace(/([A-Ka-k])(\d*)/g, function (all, sign, count) { return sign.repeat(Number(count) || 1); }); });
    }
    return (code < 0x10000 ? widths[0].charCodeAt(code - 0x20) : widths[1].charCodeAt(code - 0x1f000)) || 106;
  }
  function wide(c, bold) { // a bold letter of the Unicode font ends on half a pixel
    var sign = measured(c.codePointAt(0)), picture = sign < 97, w = sign - (picture ? 65 : 97);
    return bold && w ? w + (picture ? 1 : .5) : w;
  }
  function drawBar(pen, bar, x, y, long) {
    long = long || 182;
    var tint = parseInt((BARS[bar.color] || BARS.white).slice(1), 16);
    function tone(part) { return "rgb(" + [16, 8, 0].map(function (by) { return Math.round((tint >> by & 255) * part); }).join(",") + ")"; }
    function strip(wide, rows) { rows.forEach(function (part, row) { pen.fillStyle = tone(part); pen.fillRect(x + (row % 4 ? 0 : 1), y + row, Math.max(0, wide - (row % 4 ? 0 : 2)), 1); }); }
    strip(long, [.16, .31, .24, .31, .16]);
    strip(Math.round(long * Math.max(0, Math.min(1, bar.progress))), [.31, 1, .78, .59, .31]);
    var parts = Number((/^notched_(\d+)$/.exec(bar.overlay || "") || [])[1]) || 0;
    pen.fillStyle = "rgba(0,0,0,.6)";
    for (var n = 1; n < parts; n++) pen.fillRect(x + Math.round(long * n / parts) - 1, y + 1, 1, 3);
  }
  var BARS = { pink: "#ec00b8", blue: "#00b7ec", red: "#ec3500", green: "#1dec00", yellow: "#e9ec00", purple: "#7b00ec", white: "#ececec" };

  // Letters on their places, and how far the pen has moved then.
  function put(letters, from) { var at = from || 0; letters.forEach(function (one) { one.x = at; at += wide(one.c, one.bold); }); return letters; }
  function length(letters) { var last = letters[letters.length - 1]; return last ? last.x + wide(last.c, last.bold) : 0; }
  // A chat line is broken at a space once it is wider than the chat.
  function wrap(letters, room) {
    var lines = [], line = [], at = 0, space = -1;
    letters.forEach(function (one) {
      var w = wide(one.c, one.bold);
      if (at + w > room && line.length) {
        var rest = space >= 0 ? line.splice(space).slice(1) : [];
        lines.push(line); line = rest; space = -1;
        at = line.reduce(function (all, it) { return all + wide(it.c, it.bold); }, 0);
      }
      if (one.c === " ") space = line.length;
      line.push(one); at += w;
    });
    lines.push(line);
    return lines.map(function (some) { return put(some); });
  }

  var W = 427, H = 240, behind = Object.create(null), now = "evening";
  // scene: { chat: [{ letters, alpha }] with the newest first, bars: [{ letters, width, color, overlay, progress }], and
  // actionbar, title, subtitle: { letters, width, alpha } }. width: of the strip the letters stand in, which is centred.
  function paint(pen, scene) {
    behind[now] = behind[now] || world(W, H, now);
    pen.globalAlpha = 1;
    pen.drawImage(behind[now], 0, 0);
    var y = 12;
    (scene.bars || []).forEach(function (bar) {
      if (y >= H / 3) return;
      drawBar(pen, bar, Math.floor(W / 2) - 91, y);
      write(pen, bar.letters, Math.floor(W / 2) - Math.floor(bar.width / 2), y - 9, 1);
      y += 19;
    });
    function middle(one, top, size) {
      if (!one || one.alpha <= 8 / 255) return;
      pen.globalAlpha = Math.min(1, one.alpha);
      write(pen, one.letters, Math.floor(W / 2) - Math.floor(one.width / 2) * size, top, size);
      pen.globalAlpha = 1;
    }
    if (scene.side) scene.side(pen); // the lines at the right side lie under everything else
    if (scene.over) { scene.over(pen); return; } // a window lies over the world (game-windows.js)
    var under = scene.under || {}; // the frame before, faintly, for whoever draws the next one
    function faint(one) { return one ? Object.assign({}, one, { alpha: .3 }) : null; }
    middle(faint(under.actionbar), H - 72, 1); middle(faint(under.title), Math.floor(H / 2) - 40, 4); middle(faint(under.subtitle), Math.floor(H / 2) + 10, 2);
    (under.bars || []).forEach(function (bar, row) { pen.globalAlpha = .3; write(pen, bar.letters, Math.floor(W / 2) - Math.floor(bar.width / 2), 3 + row * 19, 1); pen.globalAlpha = 1; });
    middle(scene.actionbar, H - 72, 1);
    middle(scene.title, Math.floor(H / 2) - 40, 4);
    middle(scene.subtitle, Math.floor(H / 2) + 10, 2);
    (scene.chat || []).slice(0, 10).forEach(function (line, up) {
      var bottom = H - 40 - up * 9;
      if (line.alpha <= 0) return;
      pen.globalAlpha = line.alpha * .5; pen.fillStyle = "#000"; pen.fillRect(2, bottom - 9, 330, 9);
      pen.globalAlpha = line.alpha; pen.fillStyle = "#d0d0d0"; pen.fillRect(0, bottom - 9, 2, 9);
      write(pen, line.letters, 4, bottom - 8, 1);
    });
    pen.globalAlpha = 1;
  }

  // Whose text stands there: a place's name, or null. x and y in pixels of the game.
  function at(scene, x, y) {
    var off = Math.abs(x - W / 2), found = null;
    function near(one, top, size) { return one && one.letters.length && y >= top - 3 && y <= top + 9 * size + 2 && off <= Math.max(one.width * size / 2, size === 1 ? 40 : 60) + 6; }
    (scene.bars || []).forEach(function (bar, row) { if (y >= row * 19 && y < row * 19 + 19 && off < Math.max(91, bar.width / 2) + 4) found = "bossbar"; });
    if (near(scene.title, H / 2 - 40, 4)) found = "title";
    if (near(scene.subtitle, H / 2 + 10, 2)) found = "subtitle";
    if (near(scene.actionbar, H - 72, 1)) found = "actionbar";
    return found;
  }

  // Where the text of a place stands: [left, top, width, height] in pixels of the game, or null.
  function box(scene, place) {
    var one = place === "bossbar" ? (scene.bars || [])[0] : scene[place], size = 1;
    if (place === "title") size = 4;
    else if (place === "subtitle") size = 2;
    if (!one || (!one.letters.length && place !== "bossbar")) return null;
    var wide_ = Math.min(W - 4, Math.max(place === "bossbar" ? 182 : 24, one.width * size) + 10), top = place === "title" ? H / 2 - 40 : place === "subtitle" ? H / 2 + 10 : place === "bossbar" ? 4 : H - 72;
    return [(W - wide_) / 2, top - 4, wide_, (place === "bossbar" ? 13 : 8 * size) + 7];
  }

  // A screen in the page, as wide as its holder. It is drawn in halves of a game pixel, for blocks have dots that small, and then enlarged; where the
  // holder is no whole number of game pixels wide, the browser makes that a little smaller, evenly.
  function mount(holder, label) {
    var small = document.createElement("canvas"), pen = small.getContext("2d"), canvas = document.createElement("canvas"), big = canvas.getContext("2d"), last = {};
    small.width = W * 2; small.height = H * 2; pen.setTransform(2, 0, 0, 2, 0, 0); pen.imageSmoothingEnabled = false;
    canvas.className = "game-canvas"; canvas.setAttribute("role", "img"); canvas.setAttribute("aria-label", label);
    holder.classList.add("game-screen");
    holder.appendChild(canvas);
    function draw(scene) { last = scene; paint(pen, scene); big.imageSmoothingEnabled = false; big.drawImage(small, 0, 0, canvas.width, canvas.height); }
    function fit() {
      var dots = holder.clientWidth * (window.devicePixelRatio || 1), by = Math.max(1, Math.ceil(dots / W - .02));
      if (!dots) return;
      canvas.width = W * by; canvas.height = H * by;
      canvas.classList.toggle("is-whole", Math.abs(dots - W * by) < 2);
      draw(last);
    }
    var watch = new ResizeObserver(fit);
    watch.observe(holder);
    fit();
    function again() { draw(last); } // other pictures of the items
    document.addEventListener("vc-pictures", again);
    return { draw: draw, canvas: canvas, stop: function () { watch.disconnect(); document.removeEventListener("vc-pictures", again); } };
  }
  return { write: write, bar: drawBar, BARS: BARS, wide: wide, put: put, length: length, wrap: wrap, mount: mount, paint: paint, at: at, box: box, light: function (name) { if (LIGHT[name]) now = name; return now; }, W: W, H: H };
})();
