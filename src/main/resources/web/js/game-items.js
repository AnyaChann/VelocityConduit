"use strict";

// Things of the game as they lie in a slot, 16 x 16 dots each. None of it is the game's own picture: all of them are drawn here,
// some from a few rows of letters, most by the words in their name: a shape by how it ends, a colour by what it is made of. So the
// items of a game that is not out yet have a drawing too.
var GameItems = (function () {
  // ---- colours
  var DYES = { white: [233, 236, 236], light_gray: [142, 142, 134], gray: [62, 68, 71], black: [25, 26, 31], brown: [114, 71, 40], red: [160, 39, 34], orange: [240, 118, 19], yellow: [248, 197, 39],
    lime: [112, 185, 25], green: [84, 109, 27], cyan: [21, 137, 145], light_blue: [58, 175, 217], blue: [53, 57, 157], purple: [121, 42, 172], magenta: [189, 68, 179], pink: [237, 141, 172] };
  var STUFF = { // o edge, p shine, c light, t middle, d dark; n m u: the handle
    diamond: { o: "#0f4a44", p: "#c4fff6", c: "#44ead2", t: "#2cc4ad", d: "#1b8f80" }, golden: { o: "#5a3c06", p: "#fffbc0", c: "#ffe552", t: "#eeb42a", d: "#b87a10" },
    iron: { o: "#3a3a3d", p: "#ffffff", c: "#dcdce0", t: "#b4b4ba", d: "#7b7b82" }, stone: { o: "#2c2c2e", p: "#b9b9b9", c: "#9a9a9a", t: "#7f7f7f", d: "#5b5b5b" },
    wooden: { o: "#3a2a10", p: "#c9a465", c: "#a8834a", t: "#8a6a38", d: "#664c25" }, netherite: { o: "#141113", p: "#8b7f86", c: "#5d5158", t: "#463c42", d: "#2e272b" },
    emerald: { o: "#0a3d1c", p: "#d2ffe0", c: "#41e37a", t: "#17b04c", d: "#0b7a33" }, copper: { o: "#54220f", p: "#ffd2ae", c: "#e8895c", t: "#c1613b", d: "#8c3f22" }
  };
  Object.keys(STUFF).forEach(function (id) { Object.assign(STUFF[id], { n: "#4b3616", m: "#80602a", u: "#2a1f0c" }); });
  function inks(more) { return Object.assign({ o: "#1c1c20", w: "#ffffff" }, more); }

  // ---- drawn row by row, a dot is empty
  var ROWS = {
    sword: [".............ooo", "............opco", "...........opcto", "..........opcto.", ".........opcto..", "........opcto...", ".oo....opcto....", ".odo..opcto.....", "..odoopcto......", "..odddcto.......", "...odddo........", "...nodddo.......", "..nmuoodo.......", "oomu...oo.......", "odo.............", "ooo............."],
    pickaxe: ["................", "......oooooo....", ".....optccctonn.", "......ooodttmmn.", "..........mdtco.", ".........nmudto.", "........nmu.otco", ".......nmu..odco", "......nmu...odco", ".....nmu....odto", "....nmu......oo.", "...nmu..........", "..nmu...........", ".nmu............", ".uu.............", "................"],
    axe: ["................", "........ooo.....", ".......oppco....", "......opccto....", "......opcctto...", ".......odtccto..", "........mudcto..", ".......nmu.oto..", "......nmu...o...", ".....nmu........", "....nmu.........", "...nmu..........", "..nmu...........", "..uu............", "................", "................"],
    shovel: ["................", "...........ooo..", "..........opcco.", ".........opccto.", ".........occtto.", ".........mttto..", "........nmuoo...", ".......nmu......", "......nmu.......", ".....nmu........", "....nmu.........", "...nmu..........", "..nmu...........", "..uu............", "................", "................"],
    ingot: ["................", "................", "................", "................", ".........ooooo..", "......ooopppco..", "...ooopppcccto..", "..oppcccccttdo..", ".opccccctttddo..", ".octttttddddo...", ".otttdddddoo....", ".odddddooo......", "..ooooo.........", "................", "................", "................"],
    gem: ["................", "......oooo......", ".....opccto.....", "....opccctto....", "...opctppctdo...", "...occpcctddo...", "...occpcctddo...", "...occpcctddo...", "...occpcctddo...", "...occpcctddo...", "...octcccttdo...", "....otttttdo....", ".....otttdo.....", "......oooo......", "................", "................"],
    diamond: ["................", "................", "......oooo......", "....oopppcoo....", "...oppcccttco...", "..oppctppctcdo..", "..opctpppctcdo..", "..opctppcctcdo..", "..octtpcccttdo..", "..occttcctttdo..", "..odcctttttddo..", "...oddtttdddo...", "...ooddccddoo...", ".....oooooo.....", "................", "................"],
    book: ["................", "..ooooooooooo...", ".orcccccccccwo..", ".odcccccccccwo..", ".odcyyyyyyccwo..", ".odcyccccyccwo..", ".odcyccccyccwo..", ".odcyyyyyyccwo..", ".odcccccccccwo..", ".odcccccccccwo..", ".odcccccccccwo..", ".odcccccccccwo..", ".orwwwwwwwwwwo..", ".oddddddddddoo..", "..ooooooooooo...", "................"],
    paper: ["................", "...oooooooooo...", "...owwwwwwwlo...", "...owggggwwlo...", "...owwwwwwwlo...", "...owgggggwlo...", "...owwwwwwwlo...", "...owggggwwlo...", "...owwwwwwwlo...", "...owgggwwwlo...", "...owwwwwwwlo...", "...owwwwwwooo...", "...owwwwwolo....", "...ollllloo.....", "...oooooo.......", "................"],
    map: ["................", "..ooooooooooooo.", ".owwyyyyyyyyyyo.", ".owybbyyyyggyyo.", ".oybbbbyyggggyo.", ".oyybbbyygggyyo.", ".oyyybyyyyggyyo.", ".oyyyyyrryyyyyo.", ".oyyyyyrryybyyo.", ".oyggyyyyybbyyo.", ".ogggyyyyybbbyo.", ".oyggyyyyyybyyo.", ".oyyyyyyyyyyyyo.", ".oddyyyyyyyyddo.", "..oooooooooooo..", "................"],
    dial: ["................", "......oooo......", "....oolllloo....", "...olwddddwlo...", "..olddddrdddlo..", "..owddddrdddwo..", ".oldddddrddddlo.", ".olddddrrddddlo.", ".olddddhhddddlo.", ".oldddddhddddlo.", "..owddddhdddwo..", "..olddddhdddlo..", "...olwddddwlo...", "....oolllloo....", "......oooo......", "................"],
    pearl: ["................", "................", ".....oooooo.....", "...oodttttdoo...", "..odttcccttddo..", "..otccppcctddo..", ".odtcppcctttddo.", ".odtccctttdtddo.", ".oddtttddddtddo.", ".oddttddooddddo.", "..oddtddoodddo..", "..odddttdddddo..", "...ooddddddoo...", ".....oooooo.....", "................", "................"],
    star: ["................", ".......oo.......", ".......oo.......", "......owwo......", "......owwo......", ".....ollwwo.....", "..ooollyywwooo..", ".owwwlyppywwwlo.", ".olllwyppylwwwo.", "..ooowwyyllooo..", ".....owwllo.....", "......owwo......", "......owwo......", ".......oo.......", ".......oo.......", "................"],
    apple: ["................", ".........nn.....", "........nn......", "....ooo.n.ooo...", "...occcoooccto..", "..ocppcccccctto.", "..ocpccccccctto.", "..ocpccccccctto.", "..occccccccttto.", "..occccccccttto.", "..otccccccctddo.", "...otccccttddo..", "...ottccctttdo..", "....ottttddoo...", ".....ooooo......", "................"],
    arrow: ["................", "............ooo.", "..........ooowo.", "...........owwo.", "..........nowoo.", ".........nm.o...", "........nm......", ".......nm.......", "......nm........", ".....nm.........", "..o.nm..........", ".owonm..........", "owwwo...........", ".owwwo..........", "..owo...........", "...o............"],
    potion: ["................", "......oooo......", "......onno......", "......owwo......", "......owwo......", ".....owwwwo.....", "....owccccwo....", "...owccccccwo...", "..owcppcccctwo..", "..owcpccccctwo..", "..owccccccttwo..", "..owccccctttwo..", "...owctttttwo...", "....owwwwwwo....", ".....oooooo.....", "................"],
    bread: ["................", ".........xxxx...", ".......xxyzzyx..", "......xzwwwzzyv.", ".....xzyywwwzyv.", "....xzwwwyzzyyv.", "...xzwwwwzyzyxv.", "..xzyywwwzzyyxv.", "..xwwwyywzzyxv..", ".xzwwwwzyzyxv...", ".xzzwwwzzyxv....", ".xyzzzzzyxv.....", ".xyyzzyyxv......", ".vxyyyyxv.......", "..vvxxvv........", "....vv.........."],
    bucket: ["................", "................", ".....oooooo.....", "...oollllllgo...", "..olabbccbbago..", "..ogabcbbbbago..", "..olooabbaoogo..", "..owlloooolggo..", "..olwlllllggdo..", "..olwllllgggdo..", "...owlllllgdo...", "...olwlllggdo...", "....owlllgdo....", "....oolllgoo....", ".....oooooo.....", "................"],
    torch: ["................", "................", ".......yr.......", ".......hh.......", ".......mn.......", ".......mu.......", ".......mn.......", ".......mu.......", ".......mn.......", ".......mu.......", ".......mn.......", ".......mu.......", ".......mn.......", ".......mu.......", "................", "................"],
    feather: ["................", "............ooo.", "..........oowwo.", ".........owwlo..", "........owwllo..", ".......owwllo...", "......owwllo....", ".....owwlllo....", ".....owlllo.....", "....owllloo.....", "....owlloo......", "....ollo........", "....nnoo........", "...nn...........", "..nn............", "................"],
    tag: ["................", "...........ss...", "..........s..s..", "........ooos.s..", ".......owwwos...", "......owwowwo...", ".....owwwwwwo...", "....owwggwwlo...", "...owwggwwlo....", "..owwggwwlo.....", "..owggwwlo......", "...owwwlo.......", "....owlo........", ".....oo.........", "................", "................"],
    door: ["....oooooooo....", "....opccccto....", "....ocddddto....", "....ocd..dto....", "....ocd..dto....", "....ocddddto....", "....occcccto....", "....ocddddto....", "....ocdttdno....", "....ocdttdto....", "....ocdttdto....", "....ocddddto....", "....occcccto....", "....ocddddto....", "....otttttdo....", "....oooooooo...."],
    bed: ["................", "................", "................", "................", "...........ooo..", ".......oooowwwo.", "...ooooccccwwwo.", ".oocccccccccwwo.", ".opccccccccctto.", ".ottcccccctttto.", ".onttttttttnnmo.", ".omnnttttnnmmno.", ".om.onnnnmmo.no.", ".oo..ommo.o..oo.", "......oo........", "................"],
    bell: ["................", "......nmmn......", ".......oo.......", "......opto......", ".....opccto.....", ".....opccto.....", "....opccctto....", "....opccctto....", "....opccctdo....", "....opccctdo....", "...opccccctto...", "..opccccccttto..", "..oooooooooooo..", "......odto......", ".......oo.......", "................"],
    crown: ["................", "................", "................", ".oo...oooo...oo.", ".opo..opco..opo.", ".occo.octo.opco.", ".opctoopctoocto.", ".opccccccccccto.", ".oprccctbcctrto.", ".opccccccccctto.", ".otttttttttttdo.", ".oddddddddddddo.", "..oooooooooooo..", "................", "................", "................"]
  };
  var LEATHER = { o: "#2c1608", r: "#a5673a", c: "#8a4f27", d: "#643515", y: "#e2b04a", w: "#f3ecd9" };
  function rows(box, some, ink, px, py) { some.forEach(function (row, dy) { for (var dx = 0; dx < row.length; dx++) if (ink[row[dx]]) box(ink[row[dx]], px + dx, py + dy, 1, 1); }); }

  // ---- blocks: a top and two sides. of(x, row, y) says the colour of a dot; row counts from the edge of the top, above it is < 0
  function rgb(tint, light) { return "rgb(" + tint.map(function (one) { return Math.max(0, Math.min(255, Math.round(one * light))); }).join(",") + ")"; }
  function cube(of, low) { // low: how many rows of the side are missing at the top, for a slab or a chest
    return function (box, px, py) {
      for (var x = 0; x < 14; x++) {
        var step = Math.floor(((x < 7 ? x : 13 - x) + 1) / 2);
        for (var y = 4 - step; y < 12 + step; y++) {
          var row = y - 4 - step, tint = of(x, row, y);
          if (tint) box(rgb(tint, row < 0 ? 1.06 : x < 7 ? .82 : .62), px + 1 + x, py + y, 1, 1);
        }
      }
    };
  }
  function grain(x, y) { return [1, .9, 1.07, .96, .86, 1.03, .92, 1.1, .98, .88, 1.05][(x * 7 + y * 4 + x * y * 3) % 11]; }
  function by(tint, part) { return tint.map(function (one) { return one * part; }); }
  var WOOD = [190, 152, 96], SOIL = [140, 100, 70], ROCK = [128, 128, 128];
  function board(x, row, y) { return row < 0 ? by(WOOD, (x + 2 * y) % 6 === (x % 2 ? 1 : 0) ? .86 : 1) : by(WOOD, row === 2 || row === 5 ? .76 : (x + row * 5) % 7 === 3 && row % 3 === 0 ? .88 : 1); }
  function boxOf(wood, dark, latch) { // a chest: a lid, a gap and a lock
    return function (x, row) {
      var edge = x === 0 || x === 13 || x === 6 || x === 7;
      if (row < 0) return by(wood, 1.02);
      if (x < 7 && (x === 3 || x === 4) && (row === 2 || row === 3)) return latch;
      return row === 2 ? dark : row === 7 || row === 0 || edge ? by(wood, .7) : wood;
    };
  }
  var BLOCKS = {
    grass_block: function (x, row, y) { return row < 0 ? by([112, 176, 70], grain(x, y)) : row === 0 || (row === 1 && (x * 5) % 3) ? by([104, 164, 64], grain(x, y)) : by(SOIL, grain(x, y)); },
    dirt: function (x, row, y) { return by(SOIL, grain(x, y)); }, stone: function (x, row, y) { return by(ROCK, .97 + (grain(x, y) - .97) * .5); },
    cobblestone: function (x, row, y) { return by(ROCK, (x * 3 + y * 5) % 7 < 2 ? .66 : grain(x, y) * 1.05); }, oak_planks: board,
    oak_log: function (x, row, y) { return row < 0 ? by([178, 143, 88], (Math.abs(x - 6.5) + Math.abs(y - 4) * 2) % 4 < 1.6 ? .8 : 1) : by([104, 82, 50], x % 2 ? .82 : 1.05); },
    sand: function (x, row, y) { return by([220, 208, 160], .98 + (grain(x, y) - .97) * .4); }, netherrack: function (x, row, y) { return by([112, 44, 42], grain(x, y)); },
    end_stone: function (x, row, y) { return by([220, 222, 162], grain(x, y)); }, obsidian: function (x, row, y) { return by([24, 16, 38], (x * 5 + y * 3) % 9 === 0 ? 2.4 : grain(x, y)); },
    bedrock: function (x, row, y) { return by([86, 86, 86], (x * 3 + y * 5) % 7 < 3 ? .5 : grain(x, y) * 1.2); }, ice: function (x, row, y) { return by([146, 184, 252], (x + y) % 6 === 0 ? 1.12 : 1); },
    bookshelf: function (x, row, y) { return row < 0 || row === 0 || row === 4 || row === 7 ? board(x, row, y) : [[150, 50, 44], [60, 92, 150], [190, 170, 120], [64, 120, 66], [120, 66, 140], [150, 50, 44], [70, 60, 52]][(x + (row > 4 ? 3 : 0)) % 7]; },
    crafting_table: function (x, row, y) { return row < 0 ? by([176, 122, 72], (x + 2 * y) % 4 === 0 ? .55 : 1) : row === 0 ? [94, 62, 34] : row > 2 && row < 6 && x % 7 > 1 && x % 7 < 5 ? [150, 150, 154] : board(x, row, y); },
    tnt: function (x, row) { return row < 0 ? by([206, 190, 178], x % 3 ? 1 : .8) : row === 3 || row === 4 ? (x % 3 === 1 ? [50, 44, 44] : [232, 230, 226]) : by([206, 62, 44], x % 2 ? .88 : 1.05); },
    beacon: function (x, row, y) { return row < 0 ? by([170, 224, 226], x > 4 && x < 9 && y > 2 && y < 6 ? 1.12 : .86) : row > 1 && row < 6 && x % 7 > 1 && x % 7 < 6 ? [120, 240, 236] : row === 7 ? [40, 30, 60] : [176, 226, 230]; },
    furnace: function (x, row, y) { return x < 7 && row > 3 && row < 7 && x > 1 && x < 6 ? (row === 4 ? [30, 30, 30] : [255, 150, 40]) : by(ROCK, row === 0 ? .7 : grain(x, y)); },
    jukebox: function (x, row, y) { return row < 0 ? by([120, 78, 52], x > 3 && x < 10 && y === 4 ? .3 : 1) : by([122, 80, 54], (x + row) % 3 ? 1 : .8); },
    chest: boxOf([176, 122, 50], [52, 34, 12], [206, 206, 206]), ender_chest: boxOf([38, 58, 62], [10, 16, 18], [80, 232, 178]),
    player_head: function (x, row) { // Somebody's head: hair, a face at the left and an ear at the right
      var skin = [198, 150, 122], hair = [58, 38, 22];
      if (row < 0 || row === 0) return hair;
      if (x < 7) return row === 1 ? (x > 0 && x < 6 ? skin : hair) : row === 3 && (x === 1 || x === 5) ? [255, 255, 255] : row === 3 && (x === 2 || x === 4) ? [70, 60, 160] : row === 4 && x === 3 ? [150, 100, 78] : row > 4 && (x === 2 || x === 4) || row === 6 && x === 3 ? [110, 72, 52] : skin;
      return row < 3 || x > 10 && row < 5 ? hair : skin;
    }
  };
  function wool(tint) { return cube(function (x, row, y) { return by(tint, .97 + (grain(x, y) - .97) * .7); }); }
  function plain(tint) { return cube(function () { return tint; }); }
  function pane(tint) {
    return function (box, px, py) {
      function tone(part, alpha) { return rgb(tint, part).replace("rgb", "rgba").replace(")", "," + alpha + ")"); }
      box(tone(1, .55), px + 1, py + 1, 14, 14);
      box(tone(1.12, .95), px, py, 16, 1); box(tone(.8, .95), px, py + 15, 16, 1); box(tone(1.12, .95), px, py + 1, 1, 14); box(tone(.8, .95), px + 15, py + 1, 1, 14);
      [[3, 5], [4, 4], [5, 3], [10, 12], [11, 11], [12, 10], [4, 6], [5, 5], [6, 4]].forEach(function (at) { box("rgba(255,255,255,.26)", px + at[0], py + at[1], 1, 1); });
    };
  }
  function round(of) { return function (box, px, py) { for (var x = 0; x < 16; x++) for (var y = 0; y < 16; y++) { var c = of(x - 7.5, y - 7.5); if (c) box(c, px + x, py + y, 1, 1); } }; }
  function dust(tint) { return round(function (x, y) { var far = Math.sqrt(x * x + y * y * 2.2); return y > -3 && far < 6 && (x * 7 + y * 13 + 200) % 5 > 1 ? rgb(tint, far < 3 ? 1.15 : .8) : null; }); }
  function drawn(shape, ink) { return function (box, x, y) { rows(box, ROWS[shape], ink, x, y); }; }

  var ONES = {
    compass: drawn("dial", { o: "#2d2d30", l: "#a9a9ad", w: "#e6e6ea", d: "#33383f", r: "#ef4035", h: "#dfe3ea" }), clock: drawn("dial", { o: "#5a3c06", l: "#eeb42a", w: "#ffe98a", d: "#2f55c8", r: "#ffe14d", h: "#18224e" }),
    ender_pearl: drawn("pearl", { o: "#06221f", d: "#0f4f47", t: "#1c7d6e", c: "#3fbfa5", p: "#b8ffe6" }), ender_eye: drawn("pearl", { o: "#123016", d: "#3b7a3a", t: "#6fb85a", c: "#b6e889", p: "#f2ffd8" }),
    nether_star: drawn("star", { o: "#6a7f8c", w: "#ffffff", l: "#c9dbe4", y: "#fff3a8", p: "#ffffff" }), emerald: drawn("gem", STUFF.emerald), diamond: drawn("diamond", STUFF.diamond), amethyst_shard: drawn("gem", { o: "#3a1d63", p: "#f6e6ff", c: "#c99bf5", t: "#9a62d6", d: "#6b3ba3" }),
    book: drawn("book", LEATHER), enchanted_book: drawn("book", { o: "#3a1236", r: "#c65ac0", c: "#a13a9b", d: "#6e2169", y: "#ffe27a", w: "#f7efff" }), writable_book: drawn("book", LEATHER), written_book: drawn("book", { o: "#1f1206", r: "#7e4a28", c: "#66391c", d: "#45230e", y: "#f0c65a", w: "#efe3c6" }), knowledge_book: drawn("book", { o: "#0d2f16", r: "#47a660", c: "#2f8747", d: "#1d5e30", y: "#ffe27a", w: "#f3ecd9" }),
    paper: drawn("paper", { o: "#77797c", w: "#fbfbf6", l: "#d5d6cf", g: "#b0b2ac" }), filled_map: drawn("map", { o: "#5d4a28", w: "#f7eccb", y: "#e6d5a4", b: "#6fa3cf", g: "#83ac61", r: "#dc3b30", d: "#c7b27c" }),
    apple: drawn("apple", { o: "#4a0808", c: "#e0281f", p: "#ff9b8a", t: "#b3160f", d: "#7d0c08", n: "#5a3a12" }), golden_apple: drawn("apple", { o: "#5a3c06", c: "#ffe552", p: "#fffbc0", t: "#eeb42a", d: "#b87a10", n: "#5a3a12" }),
    arrow: drawn("arrow", { o: "#3a3a3d", w: "#e8e8ec", n: "#80602a", m: "#4b3616" }), potion: drawn("potion", { o: "#3c4550", w: "#dfe9f2", n: "#8a5a2b", c: "#4c7bf0", p: "#a9c4ff", t: "#3359c4" }), experience_bottle: drawn("potion", { o: "#3c4550", w: "#dfe9f2", n: "#8a5a2b", c: "#a6e34a", p: "#f0ffb8", t: "#6cb02a" }),
    bread: drawn("bread", { x: "#5e4517", y: "#8d681f", z: "#b3822a", w: "#cf9f3e", v: "#3b2b0e" }), water_bucket: drawn("bucket", { o: "#3a3a3d", w: "#fafafa", l: "#cdcdd1", g: "#929297", d: "#6d6d73", a: "#2547b8", b: "#3a63e0", c: "#6b90f5" }),
    lava_bucket: drawn("bucket", { o: "#3a3a3d", w: "#fafafa", l: "#cdcdd1", g: "#929297", d: "#6d6d73", a: "#b8380c", b: "#f07a1c", c: "#ffc64a" }), torch: drawn("torch", { m: "#80602a", n: "#5f461b", u: "#2a1f0c", y: "#ffd21f", r: "#ff9417", h: "#fff7b0" }),
    feather: drawn("feather", { o: "#4b4b50", w: "#ffffff", l: "#cfcfd4", n: "#8d8d92" }), name_tag: drawn("tag", { o: "#5b4626", w: "#f0e2bf", l: "#cdb98c", g: "#8d7a52", s: "#a8834a" }), oak_door: drawn("door", { o: "#3a2a10", p: "#d8b87a", c: "#b99455", t: "#9a7842", d: "#7a5c2e", n: "#e6e6ea" }), iron_door: drawn("door", { o: "#4b4b50", p: "#ffffff", c: "#dcdce0", t: "#bcbcc2", d: "#9a9aa1", n: "#3a3a3d" }),
    bell: drawn("bell", Object.assign({}, STUFF.golden, { n: "#4b3616", m: "#80602a" })), golden_helmet: drawn("crown", Object.assign({}, STUFF.golden, { r: "#e0281f", b: "#3a8bf0" })),
    barrier: round(function (x, y) { var far = Math.sqrt(x * x + y * y); return far < 7.4 && (far > 5.2 || Math.abs(x - y) < 1.6) ? (far > 6.9 ? "#8c1010" : "#ee2222") : null; }),
    slime_ball: drawn("pearl", { o: "#274a1e", d: "#4f8f42", t: "#6fbb5d", c: "#93dd80", p: "#d6ffc9" }), redstone: dust([220, 20, 10]), glowstone_dust: dust([250, 210, 110]), gunpowder: dust([130, 130, 130]), snowball: drawn("pearl", { o: "#7d9296", d: "#cfe2e4", t: "#e6f3f4", c: "#f7fdfd", p: "#ffffff" })
  };
  // What stands for a name: found by its ending where many things are alike.
  // ---- families: a shape by the end of a name, a colour by the words in it. A new game brings new names, and most of them are of a family
  // Shapes without an edge: it is drawn around them. "left,top|row/row": a, b, c the colours, a dot is empty
  var MASKS = {
    helmet: "3,4|.aaaaaaaa/aaaaaaaaaa/aaaaaaaaaa/aaaaaaaaaa/aaa....aaa/aa......aa/aa......aa",
    chestplate: "2,2|aaa......aaa/aaaa....aaaa/aaaaaaaaaaaa/aaaaaaaaaaaa/aa.aaaaaa.aa/...aaaaaa/...aaaaaa/...aaaaaa/...aaaaaa/...aaaaaa/...aaaaaa",
    leggings: "3,2|aaaaaaaaaa/aaaaaaaaaa/aaaaaaaaaa/aaaa..aaaa/aaaa..aaaa/aaa....aaa/aaa....aaa/aaa....aaa/aaa....aaa/aaa....aaa/aaa....aaa/aaa....aaa",
    boots: "2,5|.aaa....aaa/.aaa....aaa/.aaa....aaa/.aaa....aaa/aaaa....aaaa/aaaa....aaaa/aaaa....aaaa",
    hoe: "1,1|......aaaaaa/.....aaaaaaa/..........bb/.........bb/........bb/.......bb/......bb/.....bb/....bb/...bb/..bb/.bb/bb",
    spear: "1,1|..........aaaa/.........aaaaa/.........aaaa/.........aaa/........bba/.......bb/......bb/.....bb/....bb/...bb/..bb/.bb/bb",
    horse_armor: "1,3|.........aa/........aaaa/..aaaaaaaaaaa/.aaaaaaaaa.aa/aaaaaaaaaa/aaaaaaaaa/aaaaaaaaa/aa.....aa/aa.....aa/a......aa",
    disc: "2,3|...aaaaaa/.aaaaaaaaaa/aaaaaaaaaaaa/aaaabbbbaaaa/aaabb..bbaaa/aaabb..bbaaa/aaaabbbbaaaa/aaaaaaaaaaaa/.aaaaaaaaaa/...aaaaaa",
    sherd: "3,3|aaaaaaa/aaaabaaaa/aaabbbaaaa/aabbabbaaa/aaabbbaaa/.aaabaaaa/.aaaaaaa/..aaaaa/...aaa",
    template: "3,1|aaaaaaaaaa/abbbbbbbba/abaaaaaaba/abaabbaaba/ababbbbaba/ababbbbaba/abaabbaaba/abaabbaaba/abaaaaaaba/abbbbbbbba/aaaaaaaaaa/.aaaaaaaa/..aaaaaa",
    sapling: "3,1|...aaaa/..aabaaa/.aabaaaaa/.aaaaabaa/..aabaaa/...aaaa/.a..cc..a/.aa.cc.aa/..aacaaa/....cc/....cc/....cc",
    flower: "4,1|..aaaa/.aaaaaa/aaabbaaa/aaabbaaa/.aaaaaa/..aaaa/...cc/...cc.cc/cc.cccc/.cccc/...cc/...cc",
    tulip: "4,1|.a.aa.a/.aaaaaa/.aaaaaa/.aaaaaa/..aaaa/...cc/...cc/cc.cc.cc/.cccccc/..cccc/...cc/...cc",
    mushroom: "3,3|...aaaa/.aaaaaaaa/aaacaaaaaa/aaaaaacaaa/aaaaaaaaaa/....bb/....bb/...bbbb/...bbbb",
    grass: "2,3|.a....a...a/.aa..aa..aa/..a..a..aa/a.aa.a.aa..a/aa.a.aaa..aa/.aaa.aa.aaa/..aaaaaaaa/...aaaaaa/...aaaaaa",
    roots: "2,2|a...a..a...a/aa.aa..aa.aa/.aaa.aa.aaa/..aaaaaaaa/...aaaaaa/....aaaa/...aa.aa/..aa...aa/..a.....a",
    vines: "3,1|a..a..a..a/aa.aa.aa.a/.a..a..a.aa/aa.aa.aa.a/a..a..a..a/aa.aa....aa/.a..a....a/aa.aa....a/a...a/aa..a/.a",
    cane: "3,1|..a....a/.aa...aa/.a.a.a.a/.a..aa..a/.a..a...a/.aa.a..aa/.a..aa..a/.a..a...a/.aa.a..aa/.a..a...a/.a..a...a/.a..a...a",
    sign: "2,2|aaaaaaaaaaaa/abbbbbbbbaaa/aaaaaaaaaaaa/aabbbbbbbbaa/aaaaaaaaaaaa/aaaaaaaaaaaa/.....cc/.....cc/.....cc/.....cc",
    hanging_sign: "2,1|cccccccccccc/..c......c/..c......c/..c......c/aaaaaaaaaaaa/abbbbbbbbbba/aaaaaaaaaaaa/aabbbbbbbaaa/aaaaaaaaaaaa/aaaaaaaaaaaa",
    boat: "1,6|aa..........aa/aaaa......aaaa/aabbbbbbbbbbaa/.aaaaaaaaaaaa/..aaaaaaaaaa/...aaaaaaaa",
    chest_boat: "1,3|.....cccc/....cccccc/....ccddcc/aa..cccccc..aa/aaaa......aaaa/aabbbbbbbbbbaa/.aaaaaaaaaaaa/..aaaaaaaaaa/...aaaaaaaa",
    banner: "3,1|cccccccccc/.aaaaaaaa/.aaaaaaaa/.aaaaaaaa/.aaaaaaaa/.aaaaaaaa/.aaaaaaaa/.aaaaaaaa/.aaaaaaaa/.aaaaaaaa/.aaa..aaa/.aa....aa",
    candle: "6,2|.b/.b/.c/aaa/aaa/aaa/aaa/aaa/aaa/aaa/aaa",
    bars: "2,2|a..a..a..a.a/a..a..a..a.a/aaaaaaaaaaaa/a..a..a..a.a/a..a..a..a.a/a..a..a..a.a/a..a..a..a.a/a..a..a..a.a/aaaaaaaaaaaa/a..a..a..a.a/a..a..a..a.a",
    chain: "6,1|.aa/a..a/a..a/.aa/.aa/a..a/a..a/.aa/.aa/a..a/a..a/.aa/.aa",
    lantern: "4,1|...aa/..a..a/...aa/..aaaa/.aaaaaa/.abbbba/.abccba/.abccba/.abbbba/.aaaaaa/.aaaaaa",
    coral: "3,2|a...a...a/aa..a..aa/.aa.a.aa.a/a.aaa.aaaa/aa.aa.aa/.aaaaaa.a/...aaa.aa/a..aaaaa/aaaaaa/...aa/...aa",
    minecart: "1,4|..cccccccccc/..cccccccccc/a.cccccccccc.a/aaaaaaaaaaaaaa/aabbbbbbbbbbaa/.aaaaaaaaaaaa/.aaaaaaaaaaaa/..bb......bb",
    rail: "2,1|.a.......a/bbbbbbbbbbbb/.a.......a/.a.......a/bbbbbbbbbbbb/.a.......a/.a.......a/bbbbbbbbbbbb/.a.......a/.a.......a/bbbbbbbbbbbb/.a.......a",
    rod: "2,2|..........aa/.........aaa/........aaa/.......aaa/......aaa/.....aaa/....aaa/...aaa/..aaa/.aaa/aaa/aa",
    meat: "2,3|....aaaaa/..aaaaaaaa/.aaabbaaaaa/aaabbbbaaaa/aaaabbaaaaa/aaaaaaaaaa/.aaaaaaaa/cc.aaaaa/ccc/.cc",
    fish: "1,4|......aaaa/....aaaaaaa..a/..aaaaaaaaaaaa/.a.aaaaaaaaaaa/aaaabbbbbbbaaa/..bbbbbbbb..aa/....bbbb.....a",
    potato: "3,3|...aaaaa/.aaaaaaaa/aaabaaaaaa/aaaaaaabaa/aaaaaaaaaa/aabaaaaaa/aaaaabaaa/.aaaaaaa/..aaaa",
    carrot: "2,2|........b.b/.......bbbb/......aabbb/.....aaaab/....aaaaa/...aaaaaa/..aaaaaa/..aaaaa/.aaaaa/.aaa/aaa/aa",
    seeds: "3,3|..a....a/.aa...aa/....a/...aa..a/a.....aa/aa..a/...aa...a/.a.....aa/aa...a/....aa",
    string: "2,2|.........aaa/.......aaa.a/......aa..aa/.....aa..aa/....aa/...aa..aa/..aa..aa/.aa..aa/.a..aa/aa.aa/a..a",
    shell: "2,3|....aaaaa/..aaaaaaaa/.aabaabaabaa/aaabaabaabaaa/aabaabaabaaaa/aabaabaabaaaa/.aaaaaaaaaaa/..aaaaaaaaa/....aaaaa",
    bowl: "2,6|.aaaaaaaaaa/aaaaaaaaaaaa/bbbbbbbbbbbb/.bbbbbbbbbb/..bbbbbbbb/....bbbb",
    key: "3,2|..aaaa/.aa..aa/.a....a/.a.bb.a/.aa..aa/..aaaa/...aa/...aa/...aaaa/...aa/...aaaa/...aa",
    shears: "2,2|aa......aa/.aa....aa/..aa..aa/...aaaa/....aa/...aaaa/..bb..bb/.b..b.b..b/.b..b.b..b/..bb...bb",
    bow: "2,1|.....aaaaa/...aaa...cc/..aa.....c/.aa.....c/.a.....c/aa....c/a....c/a...c/a..c/a.c/ac/c",
    crossbow: "1,1|...aaaaaaaa/..aa....c.aa/.aa....c...a/.a....c..../aa...cbb/a...c.bbb/a..c...bbb/a.c.....bbb/ac.......bbb/a.........bb",
    trident: "1,1|.....a...a..a/......a..a.a/.......aaaaa/......aaaaaa/........aaa/.......bba/......bb/.....bb/....bb/...bb/..bb/.bb/bb",
    shield: "3,1|aaaaaaaaaa/abbbbbbbba/abbbbbbbba/abbbccbbba/abbbccbbba/abbbbbbbba/abbbbbbbba/abbbbbbbba/.abbbbbba/..abbbba/...abba/....aa",
    elytra: "2,2|.aaaa..aaaa/aaaaaaaaaaaa/aabaaaaaabaa/aabaaaaaabaa/aabaa..aabaa/aabaa..aabaa/aabaa..aabaa/.abaa..aaba/.aaa....aaa/..aa....aa",
    saddle: "2,4|..aaaaaaaa/.aaaaaaaaaa/aaaabbbbaaaa/aaaabbbbaaaa/.aaaaaaaaaa/..a......a/..a......a/..b......b",
    totem: "4,1|..aaaa/.aaaaaa/.abaaba/.aaaaaa/..aaaa/aaaccaaa/aaaccaaa/a.acca.a/..aaaa/..aaaa/...aa/...aa",
    glass_tool: "2,2|........aaaa/........aaaa/......bbaaaa/.....bbbaa/....bbbb/...bbbb/..aabb/.aaaa/aaaa/.aa",
    horn: "2,3|........aaa/.......aaaaa/......aaaaaa/....aaaaabb/..aaaaaabb/.aaaaaaa/aaaaaa/aaaa/aa/a",
    brush: "2,2|..........bb/.........bbb/........bbb/.......bbb/......bbb/.....ccb/....ccc/...aacc/..aaaa/.aaaaa/.aaaa/aaa",
    mace: "2,1|......aaaaa/.....aaabaaa/.....aabbbaa/.....aaabaaa/......aaaaa/.....bbaaa/....bb/...bb/..bb/.bb/bb",
    fishing: "1,1|............aa/..........aaac/.........aa..c/.......aa....c/......aa.....c/.....aa......c/....aa.......c/...aa.......bc/..aa/.aa/aa",
    bottle: "4,1|...bb/...aa/...aa/..a..a/.a....a/a......a/a......a/acccccca/acccccca/.accccaa/..aaaa",
    flint: "2,3|..aaaa/.aaaaaa/aaa..aa/aa.....bbb/aa....bbbbb/aaa...bbbbb/.aaa..bbbb/..aa...bb",
    rocket: "5,1|..a/.aaa/aaaaa/bbbbb/abbba/abbba/abbba/bbbbb/abbba/.bbb/..c/..c/..c",
    cookie: "3,4|..aaaaa/.aabaaaa/aaaaaabaa/aabaaaaaa/aaaaabaaa/aaaaaaaba/.abaaaaa/..aaaaa",
    cake: "1,5|bbbbbbbbbbbbbb/bcbbbbcbbbbcbb/bbbbbbbbbbbbbb/abbabbbabbbbab/aaaaaaaaaaaaaa/aaaaaaaaaaaaaa/aaaaaaaaaaaaaa",
    pie: "2,4|...aaaaaa/.aabbbbbbaa/aabbbbbbbbaa/abbbbabbbbba/aabbbbbbbbaa/aaaaaaaaaaaa/.aaaaaaaaaa/..aaaaaaaa",
    slice: "2,3|aaaaaaaaaaaa/caaabaaabaac/caaaaaaaaaac/.caabaabaac/..caaaaaac/...caabac/....cccc",
    berries: "3,2|....bb/..b.b.b/.bb.b.bb/..aa.b.aa/.aaaa.aaaa/.aaca.aaca/..aa.aa.aa/....aaaa/....aaca/.....aa",
    scute: "3,3|...aaaa/.aaaaaaaa/aaabbbbaaa/aabbaabbaa/aabaaaabaa/aabbaabbaa/aaabbbbaaa/.aaaaaaaa/...aaaa",
    leather: "2,2|..aa....aa/.aaaa..aaaa/.aaaaaaaaaa/..aaaaaaaa/..aaaaaaaa/.aaaaaaaaaa/aaaaaaaaaaaa/aaaaaaaaaaaa/.aaaaaaaaaa/.aa..aa..aa/.a........a",
    bundle: "3,2|..a....a/...aaaa/..bbbbbb/...aaaa/..aaaaaa/.aaaaaaaa/aaaaaaaaaa/aaaaaaaaaa/aaaaaaaaaa/aaaaaaaaaa/.aaaaaaaa",
    picture: "1,2|aaaaaaaaaaaaaa/abbbbbbbbbbbba/abbbbbbccbbbba/abbbbbccccbbba/abccbbbccbbbba/abcccbbbbbccba/abccccbbbcccca/abccccccccccca/abccccccccccca/aaaaaaaaaaaaaa",
    frame: "2,2|aaaaaaaaaaaa/abbbbbbbbbba/abbbbbbbbbba/abbbbbbbbbba/abbbbbbbbbba/abbbbbbbbbba/abbbbbbbbbba/abbbbbbbbbba/abbbbbbbbbba/aaaaaaaaaaaa",
    stand: "4,1|...aa/...aa/aaaaaaaa/a..aa..a/...aa/...aa/..aaaa/..a..a/..a..a/..a..a/bbbbbbbb/bbbbbbbb",
    lever: "4,2|......b/.....bb/....bb/...bb/..bb/..bb/.aaaaaa/aaaaaaaa/aaaaaaaa",
    plate: "1,6|...aaaaaaaa/.aabaaaaabaa/aaabaaaaabaaa/aaaaaaaaaaaaaa/cccccccccccccc/.cccccccccccc",
    anvil: "2,3|aaaaaaaaaaaa/aaaaaaaaaaaa/.aaaaaaaaa/....aaaa/....aaaa/...aaaaaa/..aaaaaaaa/.aaaaaaaaaa/.aaaaaaaaaa",
    hopper: "2,3|aaaaaaaaaaaa/abbbbbbbbbba/aaaaaaaaaaaa/.aaaaaaaaaa/..aaaaaaaa/...aaaaaa/....aaaa/.....aa/.....aa",
    cauldron: "2,3|aa........aa/abbbbbbbbbba/aaaaaaaaaaaa/aaaaaaaaaaaa/aaaaaaaaaaaa/aaaaaaaaaaaa/.aaaaaaaaaa/.aa......aa/.aa......aa",
    brewing: "2,1|.....cc/.....cc/.b...cc...b/bbb..cc..bbb/b.b..cc..b.b/bbb..cc..bbb/.b...cc...b/.....cc/..aaaaaaaa/.aaaaaaaaaa/.aaaa..aaaa",
    bone: "2,2|........aa/........aaaa/.........aaa/........aaa/.......aaa/......aaa/.....aaa/....aaa/..aaaa/.aaaa/..aaa/...a",
    drop: "4,2|...aa/...aa/..aaaa/..abaa/.aabaaa/.abaaaa/aabaaaaa/aabaaaaa/aaaaaaaa/.aaaaaa/..aaaa",
    wart: "3,4|..aa..aa/.aaaaaaaa/aabaaabaaa/aaaaaaaaaa/.aabaaaba/aaaaaaaaaa/.aaabaaaa/..aaaaaa",
    lump: "3,4|...aaaa/..aabaaa/.aaaaaaaaa/aabaaaaaaa/aaaaaabaaa/aaaaaaaaab/.aabaaaaa/..aaaaaa",
    eye: "2,4|...aaaaaa/.aaabbaaaaa/aaabccbaaaaa/aabcbccbaaaa/aaabccbaaaaa/.aaabbaaaaa/...aaaaaa",
    crystal: "3,1|....a/...aa..a/...aba.aa/.a.aba.aba/.aaaba.aba/.abaabaaba/.abaabaaba/.abaabaaba/..aaabaaa/..aaaaaaa/...aaaaa",
    lily: "2,5|...aaaaaa/.aaaaa.aaaa/aaaaaa..aaaa/aaaaaaaaaaaa/.aaaaaaaaaa/...aaaaaa",
    ladder: "3,1|a........a/aaaaaaaaaa/a........a/a........a/aaaaaaaaaa/a........a/a........a/aaaaaaaaaa/a........a/a........a/aaaaaaaaaa/a........a",
    web: "2,2|a....a....a/.a...a...a/..aaaaaaa/..aa.a.aa/..a.aaa.a/aaaaaaaaaaa/..a.aaa.a/..aa.a.aa/..aaaaaaa/.a...a...a/a....a....a",
    pickle: "4,4|.b...b/.aa..aa/.aa.baa/.aa.aaa/.aaaaaa/..aaaaa/..aaaa",
    pot: "3,3|.aaaaaaaa/.bbbbbbbb/.aaaaaaaa/.aaaaaaaa/..aaaaaa/..aaaaaa/..aaaaaa",
    cone: "3,3|aaaaaaaaaa/aaabaaabaa/.aabaaaba/.aaabaab/..aabaab/..aaaaa/...aaa/...aab/....a/....a",
    fence: "2,2|.aa......aa/.aa......aa/aaaaaaaaaaaa/.aa......aa/.aa......aa/.aa......aa/aaaaaaaaaaaa/.aa......aa/.aa......aa/.aa......aa/.aa......aa",
    gate: "1,3|aa..........aa/aaaaaaaaaaaaaa/aa....aa....aa/aa....aa....aa/aaaaaaaaaaaaaa/aa....aa....aa/aa..........aa/aa..........aa",
    trapdoor: "2,2|aaaaaaaaaaaa/ab..bbbb..ba/a..........a/ab..bbbb..ba/aaaaaaaaaaaa/aaaaaaaaaaaa/ab..bbbb..ba/a..........a/ab..bbbb..ba/aaaaaaaaaaaa",
    figure: "4,1|..aaaa/.aaaaaa/.abaaba/.aaaaaa/..aaaa/aaaaaaaa/a.aaaa.a/a.aaaa.a/..aaaa/..a..a/..a..a/.bbbbbb",
    harness: "2,2|...aaaaaa/.aaabbbbaaa/aaabbccbbaaa/aabbccccbbaa/aaa.aaaa.aaa/aa........aa/aa........aa/.aa......aa",
    cushion: "2,5|..aaaaaaaa/.aaaaaaaaaa/aaabaaaabaaa/aaaaaaaaaaaa/.aaaaaaaaaa/..aaaaaaaa",
    pattern: "3,1|aaaaaaaaaa/abaaaaaaba/aaaabbaaaa/aaabbbbaaa/aabbaabbaa/aabbaabbaa/aaabbbbaaa/aaaabbaaaa/abaaaaaaba/aaaaaaaaaa/aaaaaaaaaa",
    egg: "4,2|...aa/..aaaa/.aabaaa/.aaaaba/aaaaaaaa/abaaaaaa/aabaabaa/aaaaaaba/aaaaaaaa/.aabaaa/..aaaa",
    campfire: "2,3|.....b/....bb..b/...bbcbbb/...bccccb/...bbccbb/.aa.bbbb.aa/aaaaaaaaaaaa/aa.aaaaaa.aa/.aaaaaaaaaa",
    rail_hook: "5,2|.aaa/.aaa/..b/..bbb/....b/....b/..bbb"
  };
  function shade(ink, part) { var c = typeof ink === "string" ? mcHexToRgb(ink) : ink; return rgb(c, part); }
  // Puts a shape there: lighter at the top left, darker at the bottom right, and an edge around it
  function stamp(id, a, b, c, d) {
    var made = MASKS[id].split("|"), at = made[0].split(","), some = made[1].split("/"), ink = { a: a, b: b || by3(a, .72), c: c || by3(a, 1.25), d: d || [40, 34, 28] };
    function on(x, y) { var row = some[y]; return !!(row && ink[row[x]]); }
    return function (box, px, py) {
      var edge = shade(by3(a, .3), 1), x, y;
      for (y = -1; y <= some.length; y++) for (x = -1; x < 16; x++) {
        var sx = px + x + Number(at[0]), sy = py + y + Number(at[1]);
        if (sx < px || sy < py || sx > px + 15 || sy > py + 15) continue;
        if (on(x, y)) box(shade(ink[some[y][x]], !on(x - 1, y) || !on(x, y - 1) ? 1.18 : !on(x + 1, y) || !on(x, y + 1) ? .8 : 1), sx, sy, 1, 1);
        else if (on(x - 1, y) || on(x + 1, y) || on(x, y - 1) || on(x, y + 1)) box(edge, sx, sy, 1, 1);
      }
    };
  }
  function by3(ink, part) { return (typeof ink === "string" ? mcHexToRgb(ink) : ink).map(function (one) { return Math.min(255, one * part + (part > 1 ? 18 : 0)); }); }

  // The colour of what something is made of, by a word in its name; the longest that is found counts
  var MADE_OF = { oak: WOOD, spruce: [115, 85, 49], birch: [200, 183, 122], jungle: [160, 115, 80], acacia: [173, 93, 50], dark_oak: [67, 43, 20], mangrove: [118, 54, 49], cherry: [226, 178, 172], bamboo: [194, 173, 80], crimson: [101, 48, 70],
    warped: [43, 104, 99], pale_oak: [228, 218, 216], poplar: [214, 196, 140], stone: ROCK, cobblestone: [122, 122, 122], mossy: [110, 122, 92], granite: [149, 103, 85], diorite: [188, 188, 188], andesite: [136, 136, 136], deepslate: [80, 80, 84], tuff: [108, 109, 102],
    calcite: [223, 224, 220], sulfur: [214, 200, 84], cinnabar: [176, 60, 48], sandstone: [216, 203, 155], dripstone: [134, 107, 92], light: [255, 236, 150], lightning: [192, 107, 79], frostbite: [170, 200, 230], parched: [200, 180, 140], sand: [220, 208, 160], soul_sand: [81, 62, 50], suspicious_sand: [220, 208, 160], suspicious_gravel: [131, 127, 126], snow_brick: [236, 244, 248], tuff_brick: [98, 102, 96], resin_brick: [212, 92, 24], stone_brick: [122, 122, 122], quartz_brick: [236, 230, 223], prismarine_brick: [99, 172, 158], end_stone_brick: [220, 222, 162], polished_blackstone: [54, 49, 57], red_sand: [190, 102, 33], red_sandstone: [186, 99, 29], gravel: [131, 127, 126], dirt: SOIL, mud: [60, 57, 60], packed_mud: [142, 106, 79],
    mud_brick: [137, 103, 79], podzol: [122, 86, 48], mycelium: [111, 98, 101], brick: [150, 97, 83], nether_brick: [48, 24, 28], red_nether_brick: [70, 7, 9], blackstone: [42, 36, 41], gilded_blackstone: [92, 70, 38], basalt: [80, 81, 86], netherrack: [112, 44, 42],
    soul: [81, 62, 50], quartz: [236, 230, 223], purpur: [170, 126, 170], prismarine: [99, 156, 151], dark_prismarine: [51, 91, 75], end_stone: [220, 222, 162], obsidian: [24, 16, 38], crying_obsidian: [70, 20, 120], copper: [192, 107, 79], exposed: [161, 125, 103],
    weathered: [108, 153, 110], oxidized: [82, 162, 132], iron: [216, 216, 220], golden: [246, 208, 61], gold: [246, 208, 61], diamond: [98, 237, 228], emerald: [42, 203, 87], lapis: [38, 67, 160], redstone: [200, 30, 14], coal: [40, 40, 42], netherite: [77, 70, 74],
    amethyst: [150, 108, 204], resin: [244, 120, 24], ice: [146, 184, 252], packed_ice: [141, 180, 250], blue_ice: [116, 168, 253], snow: [249, 254, 254], clay: [160, 166, 179], sponge: [196, 192, 75], hay: [180, 150, 20], honey: [250, 188, 48], honeycomb: [229, 148, 30],
    slime: [111, 192, 91], bone: [229, 225, 207], melon: [114, 146, 30], pumpkin: [198, 118, 24], moss: [89, 109, 45], pale_moss: [150, 158, 146], sculk: [13, 40, 50], shroomlight: [240, 146, 70], glowstone: [230, 190, 110], magma: [142, 63, 32], nylium: [130, 31, 31],
    wart: [114, 2, 2], warped_wart: [22, 119, 121], mushroom: [150, 116, 88], red_mushroom: [200, 46, 45], cactus: [85, 127, 43], kelp: [80, 116, 46], leather: [160, 92, 52], chainmail: [150, 150, 156], wooden: [140, 106, 58], turtle: [71, 191, 74], armadillo: [173, 113, 109],
    wolf: [173, 113, 109], ancient_debris: [98, 72, 62], bedrock: [86, 86, 86], froglight: [245, 233, 181], verdant: [210, 240, 200], pearlescent: [240, 220, 240], tube: [48, 86, 206], brain: [207, 91, 160], bubble: [165, 26, 162], fire: [163, 35, 46], horn: [216, 199, 66],
    dead: [130, 124, 120], azalea: [101, 125, 48], glass: [200, 226, 236], tinted: [44, 38, 46], terracotta: [152, 94, 67], concrete: ROCK, shulker: [150, 103, 150], reinforced: [102, 110, 100], smooth_stone: [158, 158, 158], tnt: [206, 62, 44], furnace: [110, 110, 110],
    chest: [176, 122, 50], hopper: [80, 80, 84], command: [180, 130, 90], poisonous: [170, 180, 80], raw_iron: [216, 175, 147], raw_gold: [240, 180, 60], raw_copper: [200, 110, 80], waxed: [192, 107, 79], heavy: [82, 86, 94], coarse: [119, 85, 59], rooted: [144, 103, 76],
    // creatures, for what is theirs
    zombie: [80, 130, 70], skeleton: [200, 200, 200], creeper: [90, 180, 80], spider: [60, 50, 46], cave_spider: [18, 70, 84], enderman: [28, 28, 30], blaze: [240, 178, 40], ghast: [245, 245, 245], pig: [240, 165, 162], cow: [90, 66, 50], sheep: [231, 231, 231], chicken: [230, 230, 230],
    squid: [34, 59, 77], glow_squid: [9, 86, 86], wither: [40, 40, 40], ender: [30, 80, 70], piglin: [220, 150, 110], villager: [130, 90, 66], witch: [52, 0, 0], guardian: [90, 130, 114], fox: [213, 183, 159], cat: [239, 200, 142], parrot: [13, 165, 10], horse: [192, 158, 125],
    donkey: [83, 69, 57], llama: [192, 158, 125], bee: [237, 194, 72], axolotl: [251, 193, 227], goat: [165, 148, 124], frog: [208, 116, 68], allay: [0, 218, 255], warden: [15, 70, 73], camel: [252, 195, 105], sniffer: [135, 30, 9], breeze: [175, 148, 223], bogged: [138, 156, 114],
    creaking: [95, 87, 80], dolphin: [34, 59, 77], drowned: [143, 241, 215], elder: [206, 204, 186], evoker: [149, 155, 155], husk: [121, 112, 97], phantom: [67, 81, 138], pillager: [83, 47, 54], polar: [238, 238, 222], pufferfish: [246, 178, 1], rabbit: [153, 95, 64],
    ravager: [117, 117, 116], salmon: [160, 15, 16], cod: [193, 164, 120], silverfish: [110, 110, 110], stray: [97, 118, 119], strider: [156, 52, 54], tadpole: [109, 83, 61], tropical: [239, 105, 21], vex: [122, 144, 164], vindicator: [149, 155, 155], wandering: [69, 98, 150],
    zoglin: [198, 110, 110], hoglin: [198, 110, 110], bat: [76, 62, 48], mooshroom: [160, 15, 16], mule: [27, 2, 0], ocelot: [239, 222, 125], panda: [231, 231, 231], nautilus: [220, 190, 170], happy: [245, 245, 245], dragon: [28, 28, 30], armor_stand: WOOD,
    // plants
    dandelion: [255, 236, 79], golden_dandelion: [255, 200, 40], poppy: [237, 48, 44], orchid: [47, 162, 248], allium: [184, 120, 237], bluet: [247, 247, 247], daisy: [240, 240, 240], cornflower: [70, 106, 235], valley: [250, 250, 250], rose: [200, 30, 40], torchflower: [250, 140, 40],
    lilac: [200, 150, 200], peony: [230, 180, 230], sunflower: [250, 210, 40], eyeblossom: [240, 130, 40], closed: [160, 160, 170], pitcher: [120, 150, 220], spore: [220, 110, 190], petals: [246, 180, 214], wildflowers: [246, 220, 110], chorus: [140, 100, 140], fungus: [160, 40, 40],
    // food and small things
    beef: [190, 60, 50], cooked: [150, 96, 54], porkchop: [240, 150, 140], mutton: [210, 80, 70], rotten: [160, 80, 50], potato: [215, 175, 80], baked: [225, 170, 80], carrot: [255, 142, 30], beetroot: [160, 40, 50], berries: [200, 30, 40], glow: [250, 170, 60], echo: [10, 90, 110],
    trial: [210, 140, 90], ominous: [50, 110, 130], string: [235, 235, 235], ink: [40, 40, 56], sugar: [250, 250, 250], meal: [240, 240, 236], blade: [90, 90, 90], egg: [226, 210, 160], blue_egg: [120, 190, 190], brown_egg: [170, 110, 80], end: [230, 220, 230], breath: [230, 120, 200],
    void: [180, 120, 220], recovery: [40, 120, 130], lead: [170, 120, 80], prismarine_crystals: [190, 230, 215], shard: [130, 190, 180], spectral: [246, 220, 80], tipped: [90, 130, 246], wind: [190, 210, 250], ball: [220, 236, 246], cocoa: [130, 80, 44], quartz_ore: [236, 230, 223]
  };
  Object.keys(DYES).forEach(function (one) { MADE_OF[one] = DYES[one]; });
  function tintOf(name, other) {
    var best = "";
    if (/^waxed_/.test(name)) return tintOf(name.slice(6), other);
    var dyed = /^(light_blue|light_gray|[a-z]+)_(concrete|shulker|glazed|terracotta|stained|wool|carpet|harness|bundle|cushion|banner|candle|tulip)/.exec(name);
    if (dyed && DYES[dyed[1]]) return DYES[dyed[1]];
    if (/^dead_.*coral/.test(name)) return MADE_OF.dead;
    if (/copper/.test(name) && /exposed|weathered|oxidized/.test(name)) return MADE_OF[/exposed|weathered|oxidized/.exec(name)[0]];
    Object.keys(MADE_OF).forEach(function (word) { if (word.length > best.length && ("_" + name + "_").indexOf("_" + word + "_") >= 0 || word.length > best.length && ("_" + name + "_").indexOf("_" + word + "s_") >= 0) best = word; });
    if (best) return MADE_OF[best];
    if (other) return other;
    var sum = 0; for (var i = 0; i < name.length; i++) sum = (sum * 31 + name.charCodeAt(i)) % 997; // nothing is known of it: still not like the one beside it
    return [90 + sum % 110, 90 + sum * 7 % 110, 90 + sum * 13 % 110];
  }
  // What a block looks like, by the words in its name: what is drawn on its sides
  function sides(name, tint) {
    if (/command_block/.test(name)) tint = /repeating/.test(name) ? [120, 90, 180] : /chain/.test(name) ? [120, 170, 150] : tint;
    if (/mosaic/.test(name)) return function (x, row, y) { return by(tint, (Math.floor(x / 3) + Math.floor((row < 0 ? y : row) / 3)) % 2 ? .82 : 1.04); };
    if (/infested_/.test(name)) return sides(name.replace("infested_", ""), tint);
    if (/mossy/.test(name)) { var clean = sides(name.replace("mossy_", ""), tintOf(name.replace("mossy_", ""), ROCK)); return function (x, row, y) { return (x * 5 + y * 7 + x * y) % 9 < 4 ? by([98, 122, 54], grain(x, y)) : clean(x, row, y); }; }
    if (/glazed/.test(name)) return function (x, row, y) { var w = x % 7; return Math.abs(w - 3) + Math.abs(row < 0 ? y % 6 - 3 : row - 4) < 3 ? by(tint, 1.5) : (w + y) % 4 === 0 ? by(tint, .6) : tint; };
    if (/cobbled|cobblestone/.test(name)) return function (x, row, y) { return by(tint, (x * 3 + y * 5) % 7 < 2 ? .7 : grain(x, y) * 1.04); };
    if (/^soul_|suspicious/.test(name)) return function (x, row, y) { return (x * 5 + y * 7) % 13 < 3 ? by(tint, .6) : by(tint, grain(x, y)); };
    if (/wet_sponge/.test(name)) return function (x, row, y) { return (x * 3 + y * 5) % 8 === 0 ? [90, 100, 40] : by([170, 180, 70], grain(x, y)); };
    if (/sponge/.test(name)) return function (x, row, y) { return (x * 3 + y * 5) % 8 === 0 ? by(tint, .6) : by(tint, grain(x, y)); };
    if (/poplar_leaves/.test(name) && /^(red|orange|yellow)/.test(name)) { tint = MADE_OF[/^[a-z]+/.exec(name)[0]]; return function (x, row, y) { return (x * 3 + y * 7) % 8 === 0 ? by(tint, .4) : by(tint, grain(x, y)); }; }
    if (/quartz_block|quartz_bricks|chiseled_quartz/.test(name) && !/bricks/.test(name)) return function (x, row, y) { return by(tint, row === 0 || row === 7 || x % 7 === 0 ? .82 : 1); };
    if (/ore$/.test(name)) { var lump = tintOf(name.replace(/deepslate_|nether_|_ore/g, ""), WOOD), rock = /deepslate/.test(name) ? MADE_OF.deepslate : /nether/.test(name) ? MADE_OF.netherrack : ROCK; return function (x, row, y) { return (x * 5 + y * 3) % 11 < 3 && row > -4 ? by(lump, grain(x, y)) : by(rock, grain(x, y)); }; }
    if (/planks|mosaic/.test(name)) return function (x, row, y) { return by(tint, board(x, row, y)[0] / WOOD[0]); };
    if (/log|stem|wood|hyphae|bamboo_block/.test(name)) { var bark = /stripped/.test(name) || /bamboo/.test(name) ? by(tint, 1.02) : /birch/.test(name) ? [216, 215, 210] : by(tint, .58); return function (x, row, y) { return row < 0 && !/wood|hyphae/.test(name) ? by(tint, (Math.abs(x - 6.5) + Math.abs(y - 4) * 2) % 4 < 1.6 ? .8 : 1) : by(bark, /birch/.test(name) && (x * 3 + y * 5) % 11 === 0 ? .25 : x % 2 ? .84 : 1.05); }; }
    if (/leaves|azalea$/.test(name)) { var leaf = /cherry/.test(name) ? [229, 172, 194] : /pale/.test(name) ? [116, 122, 112] : /azalea/.test(name) ? [101, 125, 48] : /spruce/.test(name) ? [62, 98, 62] : /birch/.test(name) ? [112, 142, 78] : /jungle/.test(name) ? [48, 146, 26] : /acacia/.test(name) ? [110, 128, 30] : /dark_oak/.test(name) ? [48, 88, 26] : /mangrove/.test(name) ? [92, 134, 44] : /poplar/.test(name) ? [140, 160, 50] : [72, 118, 36]; return function (x, row, y) { return (x * 3 + y * 7) % 8 === 0 ? by(leaf, .4) : /flowering/.test(name) && (x * 5 + y * 3) % 9 === 0 ? [210, 100, 200] : by(leaf, grain(x, y)); }; }
    if (/bricks?$|_brick_|tiles/.test(name) && !/chiseled/.test(name)) { var high = /tiles/.test(name) ? 2 : 3; return function (x, row, y) { var cracked = /cracked/.test(name) && (x * 7 + y * 3) % 10 === 0; return row < 0 ? by(tint, (x + 2 * y) % 6 === (x % 2 ? 1 : 0) || cracked ? .72 : 1) : by(tint, row % high === high - 1 || (x + (Math.floor(row / high) % 2) * 2) % 4 === 3 || cracked ? .7 : 1.02); }; }
    if (/chiseled|heavy|lodestone|vault|spawner|creaking_heart|bulb|bookshelf|catalyst|crafter|jigsaw|command/.test(name)) return function (x, row, y) { var w = x % 7; return row < 0 ? by(tint, (x + 2 * y) % 5 ? 1.02 : .8) : row === 0 || row === 7 || w === 0 || w === 6 ? by(tint, .72) : row > 2 && row < 5 && w > 1 && w < 5 ? by(tint, /bulb|vault|spawner/.test(name) ? 1.5 : .55) : by(tint, 1.02); };
    if (/grate|spawner/.test(name)) return function (x, row, y) { return (x + y) % 3 ? by(tint, .5) : by(tint, 1.08); };
    if (/polished|smooth|cut|pillar|_block$|froglight/.test(name)) return function (x, row, y) { return by(tint, /pillar/.test(name) && row >= 0 && x % 3 === 1 ? .8 : /cut/.test(name) && (row === 3 || x % 7 === 3 && row > 3) ? .8 : row === 0 || row === 7 || x === 0 || x === 13 ? .88 : .98 + (grain(x, y) - .97) * .25); };
    return function (x, row, y) { return by(tint, .97 + (grain(x, y) - .97) * .9); };
  }
  function cut(of, keep) { return cube(function (x, row, y) { return keep(x, row, y) ? of(x, row, y) : null; }); }
  function slabOf(of) { return function (box, px, py) { cube(function (x, row, y) { return row < 4 ? of(x, row < 0 ? row : row * 2, y) : null; })(box, px, py + 2); }; }
  function stairsOf(of) { // the upper step at the right, the lower one before it at the left
    return function (box, px, py) {
      slabOf(of)(box, px, py + 2);
      for (var x = 5; x < 14; x++) { var step = Math.floor(((x < 9 ? x - 4 : 13 - x) + 1) / 2); for (var y = 3 - step; y < 7 + step - (x < 9 ? 0 : 0); y++) { var row = y - 3 - step + 2, tint = of(x, row < 0 ? row : row, y); if (tint) box(rgb(tint, row < 0 ? 1.06 : x < 9 ? .82 : .62), px + 1 + x, py + y + 1, 1, 1); } }
    };
  }
  function flat(of, high) { return function (box, px, py) { cube(function (x, row, y) { return row < high ? of(x, row, y) : null; })(box, px, py + 4); }; }
  function small(of, wide, low) { return function (box, px, py) { for (var x = 7 - wide; x < 7 + wide; x++) for (var y = low; y < 15; y++) { var row = y - low - 1, tint = of(x, row, y); box(rgb(tint, row < 0 ? 1.1 : x < 7 ? .84 : .62), px + 1 + x, py + y, 1, 1); } }; }

  var GREEN = [84, 140, 50], STICK = [128, 96, 42], METAL = [176, 176, 182], LEAF = "#4f8f34";
  var ALIKE = [ // the end of a name, and what is drawn for it
    [/spawn_egg$/, function (n, c) { return stamp("egg", c, by3(c, sumOf(n) % 2 ? .45 : 1.6)); }], [/_ore$|raw_.*_block/, null],
    [/_helmet$|turtle_helmet/, function (n, c) { return stamp("helmet", c); }], [/_chestplate$/, function (n, c) { return stamp("chestplate", c); }], [/_leggings$/, function (n, c) { return stamp("leggings", c); }], [/_boots$/, function (n, c) { return stamp("boots", c); }],
    [/_hoe$/, function (n, c) { return stamp("hoe", /stone/.test(n) ? ROCK : c, STICK); }], [/_spear$/, function (n, c) { return stamp("spear", /stone/.test(n) ? ROCK : c, STICK); }], [/_(horse|nautilus|wolf)_armor$|^wolf_armor$/, function (n, c) { return stamp("horse_armor", c); }],
    [/^music_disc|^disc_fragment/, function (n) { return stamp("disc", [48, 48, 54], tintOf(n.replace("music_disc_", "~"))); }], [/_sherd$|pottery_shard/, function (n) { return stamp("sherd", [156, 92, 66], by3(tintOf("~" + n), .8)); }],
    [/smithing_template$/, function (n) { return stamp("template", [92, 96, 108], tintOf("~" + n)); }], [/banner_pattern$/, function (n) { return stamp("pattern", [226, 220, 200], tintOf("~" + n)); }],
    [/_sapling$|propagule$/, function (n) { return stamp("sapling", /cherry/.test(n) ? [229, 172, 194] : /pale/.test(n) ? [150, 156, 146] : /spruce/.test(n) ? [62, 98, 62] : /birch/.test(n) ? [128, 168, 85] : /jungle/.test(n) ? [48, 146, 26] : /acacia/.test(n) ? [130, 148, 30] : /dark_oak/.test(n) ? [48, 88, 26] : /propagule/.test(n) ? [150, 180, 90] : /poplar/.test(n) ? [170, 180, 60] : GREEN, null, STICK); }], [/_tulip$/, function (n, c) { return stamp("tulip", c, null, LEAF); }],
    [/dandelion|poppy|orchid|allium|bluet|daisy|cornflower|valley|_rose|rose_bush|torchflower$|lilac|peony|sunflower|eyeblossom|pitcher_plant|spore_blossom|petals|wildflowers|chorus_flower|cactus_flower|flowering/, function (n, c) { return /azalea|leaves/.test(n) ? null : stamp("flower", c, /daisy|bluet|sunflower/.test(n) ? [240, 200, 50] : by3(c, .6), LEAF); }],
    [/mushroom$|fungus$/, function (n, c) { return stamp("mushroom", /warped/.test(n) ? [22, 150, 140] : /brown/.test(n) ? [150, 116, 88] : c, [220, 210, 196], /brown/.test(n) ? [130, 96, 70] : [240, 230, 220]); }],
    [/^wheat$/, function () { return stamp("grass", [214, 180, 70]); }], [/^enchanted_golden_apple$/, function () { return function (box, x, y) { find("golden_apple")(box, x, y); stamp("cookie", [230, 120, 255])(function (c, a, b, w, h) { if ((a + b - x - y) % 7 === 0 && a > x + 3 && a < x + 12 && b > y + 6 && b < y + 14) box("rgba(226,150,255,.75)", a, b, w, h); }, x, y); }; }],
    [/(short_|tall_|dry_|sea)?grass$|fern$|^bush$|firefly_bush|shrub|nether_sprouts|dead_bush|leaf_litter/, function (n) { return stamp("grass", /seagrass/.test(n) ? [40, 130, 80] : /fern/.test(n) ? [80, 140, 44] : /firefly/.test(n) ? [70, 120, 50] : /^bush/.test(n) ? [90, 130, 70] : /litter/.test(n) ? [180, 110, 50] : /dead/.test(n) ? [120, 84, 40] : /dry|dead|litter/.test(n) ? [170, 140, 80] : /red/.test(n) ? [170, 60, 40] : /sprouts/.test(n) ? [22, 150, 140] : [100, 156, 60]); }],
    [/roots$/, function (n, c) { return /mangrove/.test(n) ? null : stamp("roots", c); }], [/vines?$|lichen|hanging_moss|kelp$|_vein$/, function (n, c) { return stamp("vines", /weeping/.test(n) ? [150, 20, 20] : /twisting/.test(n) ? [22, 150, 140] : /^vine/.test(n) ? GREEN : /dried/.test(n) ? [60, 70, 40] : c); }],
    [/dripleaf/, function (n) { return stamp("lily", /big/.test(n) ? [110, 160, 50] : [90, 140, 60]); }], [/sugar_cane|^bamboo$/, function (n) { return stamp("cane", n === "bamboo" ? [90, 140, 30] : [150, 200, 110]); }], [/_hanging_sign$/, function (n, c) { return stamp("hanging_sign", c, by3(c, .5), [90, 90, 96]); }], [/_sign$/, function (n, c) { return stamp("sign", c, by3(c, .5), by3(c, .7)); }],
    [/chest_(boat|raft)$/, function (n, c) { return stamp("chest_boat", c, by3(c, .7), [176, 122, 50], [206, 206, 206]); }], [/_(boat|raft)$/, function (n, c) { return stamp("boat", c, by3(c, .7)); }], [/_banner$/, function (n, c) { return stamp("banner", c, null, STICK); }],
    [/candle$/, function (n, c) { return stamp("candle", n === "candle" ? [236, 208, 150] : c, [255, 200, 60], [40, 34, 30]); }], [/_bars$/, function (n, c) { return stamp("bars", /iron/.test(n) ? METAL : c); }], [/chain$/, function (n, c) { return stamp("chain", /copper/.test(n) ? c : [80, 86, 100]); }],
    [/lantern$/, function (n, c) { return /sea|jack/.test(n) ? null : stamp("lantern", /copper/.test(n) ? c : [74, 80, 94], /soul/.test(n) ? [60, 190, 200] : /copper/.test(n) ? [120, 220, 110] : [250, 170, 60], [255, 240, 190]); }], [/coral_fan$/, function (n, c) { return stamp("shell", c); }], [/coral$/, function (n, c) { return stamp("coral", c); }],
    [/minecart$/, function (n) { return stamp("minecart", [120, 120, 128], [70, 70, 76], n === "minecart" ? [60, 60, 66] : tintOf(n.replace("_minecart", ""))); }], [/rail$/, function (n) { return stamp("rail", /powered/.test(n) ? [240, 200, 60] : /activator/.test(n) ? [170, 60, 50] : /detector/.test(n) ? [110, 110, 116] : [150, 146, 140], [130, 96, 56]); }],
    [/_rod$|^stick$|_stick$/, function (n) { return /fishing|_on_a_/.test(n) ? stamp("fishing", STICK, /carrot/.test(n) ? [255, 142, 30] : /warped/.test(n) ? [22, 150, 140] : [200, 60, 50], [220, 220, 220]) : stamp("rod", /lightning/.test(n) ? tintOf(n) : /blaze/.test(n) ? [250, 180, 40] : /breeze/.test(n) ? [150, 160, 230] : /end/.test(n) ? [240, 232, 220] : STICK); }],
    [/_on_a_stick$/, function (n) { return stamp("fishing", STICK, /carrot/.test(n) ? [255, 142, 30] : [22, 150, 140], [220, 220, 220]); }],
    [/beef$|porkchop$|mutton$|chicken$|^(cooked_)?rabbit$|rotten_flesh/, function (n, c) { return stamp("meat", /cooked/.test(n) ? [164, 100, 56] : /chicken/.test(n) ? [240, 196, 170] : /^rabbit/.test(n) ? [226, 160, 140] : c, null, [240, 236, 220]); }],
    [/(cod|salmon|_fish|pufferfish)$/, function (n, c) { return stamp("fish", /cooked/.test(n) ? [180, 130, 80] : c, [230, 214, 190]); }], [/potato$/, function (n, c) { return stamp("potato", c); }], [/carrot$/, function (n) { return stamp("carrot", /golden/.test(n) ? [246, 208, 61] : [255, 142, 30], LEAF); }],
    [/seeds$|cocoa_beans|pitcher_pod|sweet_berries_/, function (n, c) { return stamp("seeds", /wheat/.test(n) ? [110, 170, 60] : /melon/.test(n) ? [90, 70, 50] : /pumpkin/.test(n) ? [230, 220, 180] : c); }], [/^string$|^lead$|cobweb_/, function (n, c) { return stamp("string", c); }], [/shell$/, function (n, c) { return stamp("shell", c); }],
    [/bowl$|stew$|soup$/, function (n) { return stamp("bowl", n === "bowl" ? [100, 72, 34] : /beetroot/.test(n) ? [170, 30, 30] : /rabbit/.test(n) ? [200, 140, 80] : [200, 150, 110], [130, 96, 50]); }], [/_key$/, function (n, c) { return stamp("key", c); }], [/^shears$/, function () { return stamp("shears", METAL, [110, 80, 40]); }],
    [/^bow$/, function () { return stamp("bow", STICK, null, [225, 225, 225]); }], [/^crossbow$/, function () { return stamp("crossbow", [120, 90, 50], METAL, [225, 225, 225]); }], [/^trident$/, function () { return stamp("trident", [90, 190, 170], [50, 120, 110]); }],
    [/^shield$/, function () { return stamp("shield", METAL, [120, 90, 50], [80, 80, 86]); }], [/^elytra$/, function () { return stamp("elytra", [140, 140, 170]); }], [/^saddle$/, function () { return stamp("saddle", [180, 90, 40], [120, 56, 24]); }], [/totem/, function () { return stamp("totem", [240, 210, 90], [40, 120, 60], [60, 180, 90]); }],
    [/^spyglass$/, function () { return stamp("glass_tool", [210, 140, 60], [150, 90, 190]); }], [/goat_horn/, function () { return stamp("horn", [226, 210, 180], [100, 84, 66]); }], [/^brush$/, function () { return stamp("brush", [225, 200, 160], STICK, [200, 110, 80]); }], [/^mace$/, function () { return stamp("mace", [84, 90, 100], [60, 80, 130]); }],
    [/_bottle$|dragon_breath$|(splash|lingering)_potion$/, function (n, c) { return stamp("bottle", [200, 216, 228], [150, 110, 70], /^glass/.test(n) ? [230, 240, 246] : /honey/.test(n) ? [250, 170, 40] : /splash/.test(n) ? [70, 120, 240] : /lingering/.test(n) ? [170, 80, 200] : c); }],
    [/flint_and_steel/, function () { return stamp("flint", METAL, [60, 60, 66]); }], [/firework_rocket/, function () { return stamp("rocket", [230, 60, 50], [240, 240, 240], STICK); }], [/^cookie$/, function () { return stamp("cookie", [210, 140, 70], [90, 54, 30]); }], [/^cake$/, function () { return stamp("cake", [180, 100, 50], [250, 250, 250], [220, 40, 40]); }],
    [/pie$/, function () { return stamp("pie", [220, 160, 80], [230, 130, 40]); }], [/melon_slice$/, function (n) { return stamp("slice", /glistering/.test(n) ? [246, 190, 60] : [220, 60, 50], [40, 30, 26], [90, 140, 50]); }], [/berries$/, function (n, c) { return stamp("berries", c, LEAF, [255, 240, 230]); }],
    [/scute$/, function (n, c) { return stamp("scute", c); }], [/^leather$|_hide$|membrane$/, function (n) { return stamp("leather", /phantom/.test(n) ? [214, 210, 190] : /hide/.test(n) ? [200, 160, 110] : [198, 92, 53]); }], [/bundle$/, function (n, c) { return stamp("bundle", n === "bundle" ? [180, 110, 60] : c, [120, 70, 34]); }],
    [/^painting$/, function () { return stamp("picture", [140, 100, 54], [140, 190, 230], [90, 150, 70]); }], [/item_frame$/, function (n) { return stamp("frame", [150, 108, 60], /glow/.test(n) ? [90, 220, 190] : [196, 146, 92]); }], [/^armor_stand$/, function () { return stamp("stand", [176, 140, 84], [150, 150, 150]); }],
    [/^lever$/, function () { return stamp("lever", [120, 120, 120], STICK); }], [/^(repeater|comparator)$|daylight_detector/, function (n) { return stamp("plate", n === "comparator" ? [206, 200, 192] : [176, 176, 176], n === "daylight_detector" ? [90, 110, 170] : [220, 40, 30], [130, 130, 130]); }], [/anvil$/, function (n) { return stamp("anvil", /damaged/.test(n) ? [112, 104, 98] : /chipped/.test(n) ? [98, 96, 96] : [84, 84, 88]); }],
    [/^hopper$/, function () { return stamp("hopper", [82, 82, 88], [40, 40, 44]); }], [/^cauldron$/, function () { return stamp("cauldron", [76, 76, 82], [44, 44, 48]); }], [/^brewing_stand$/, function () { return stamp("brewing", [120, 120, 120], [230, 200, 200], [240, 190, 60]); }], [/^bone$/, function () { return stamp("bone", [236, 232, 212]); }],
    [/ghast_tear/, function () { return stamp("drop", [220, 236, 236], [250, 255, 255]); }], [/wart$/, function () { return stamp("wart", [150, 24, 30]); }], [/^(raw_iron|raw_gold|raw_copper|coal|charcoal|flint|clay_ball|netherite_scrap|resin_clump|magma_cream|popped_chorus_fruit|chorus_fruit|honeycomb|fire_charge|wind_charge|firework_star|heart_of_the_sea|ink_sac|glow_ink_sac|turtle_egg|sniffer_egg|frogspawn|rabbit_foot|beetroot|nautilus_shell)$/, function (n) { return stamp("lump", /charcoal/.test(n) ? [70, 58, 46] : /fire_charge|magma/.test(n) ? [226, 140, 40] : /flint/.test(n) ? [74, 74, 78] : /chorus/.test(n) ? [150, 110, 150] : /heart/.test(n) ? [40, 130, 200] : /glow_ink/.test(n) ? [50, 190, 170] : /star/.test(n) ? [130, 130, 140] : /honeycomb/.test(n) ? [240, 170, 50] : /foot/.test(n) ? [200, 160, 110] : /sniffer/.test(n) ? [180, 70, 50] : /turtle/.test(n) ? [226, 220, 190] : tintOf(n)); }],
    [/spider_eye$/, function (n) { return stamp("eye", /fermented/.test(n) ? [180, 100, 110] : [170, 30, 50], [240, 200, 200], [40, 10, 14]); }], [/_bud$|_cluster$|end_crystal|ice_crystal|crystals$|_shard$|^quartz$/, function (n, c) { return stamp("crystal", c, by3(c, 1.35)); }], [/lily_pad/, function () { return stamp("lily", [60, 130, 46]); }],
    [/scaffolding/, function () { return cube(function (x, row, y) { return row < 0 ? ((x + 2 * y) % 5 ? [214, 180, 100] : [170, 136, 70]) : x % 7 === 0 || x % 7 === 6 || row === 0 || row === 6 ? [200, 164, 88] : null; }); }], [/^ladder$/, function () { return stamp("ladder", [170, 130, 76]); }], [/^cobweb$/, function () { return stamp("web", [236, 238, 240]); }], [/sea_pickle/, function () { return stamp("pickle", [100, 116, 50], [190, 210, 110]); }], [/flower_pot/, function () { return stamp("pot", [150, 84, 62], [120, 60, 44]); }], [/decorated_pot/, function () { return small(function (x, row) { return row < 2 ? [120, 60, 44] : row === 6 && x % 3 === 0 ? [230, 200, 160] : [160, 92, 66]; }, 5, 2); }],
    [/icicle|dripstone$|_spike$/, function (n) { return n === "dripstone_block" ? null : stamp("cone", /icicle/.test(n) ? [170, 210, 250] : /sulfur/.test(n) ? [214, 200, 84] : [134, 107, 92]); }], [/_fence$/, function (n, c) { return stamp("fence", c); }], [/_fence_gate$/, function (n, c) { return stamp("gate", c); }], [/trapdoor$/, function (n, c) { return stamp("trapdoor", c); }],
    [/_door$/, function (n, c) { return stampDoor(c); }], [/golem_statue$/, function (n, c) { return stamp("figure", c, by3(c, .5)); }], [/_harness$/, function (n, c) { return stamp("harness", c, METAL, [200, 230, 240]); }], [/_cushion$/, function (n, c) { return stamp("cushion", c); }], [/^(blue_|brown_)?egg$/, function (n, c) { return stamp("egg", n === "egg" ? [232, 220, 180] : c, null); }],
    [/campfire$/, function (n) { return stamp("campfire", [110, 80, 46], /soul/.test(n) ? [60, 190, 200] : [250, 140, 40], /soul/.test(n) ? [200, 255, 255] : [255, 230, 120]); }], [/tripwire_hook/, function () { return stamp("rail_hook", [170, 130, 76], METAL); }], [/_map$|^map$/, function (n) { return n === "map" ? stamp("pattern", [230, 214, 164], [230, 214, 164]) : drawn("map", { o: "#5d4a28", w: "#f7eccb", y: "#e6d5a4", b: "#6fa3cf", g: "#83ac61", r: "#dc3b30", d: "#c7b27c" }); }],
    [/torch$/, function (n) { var soul = /soul/.test(n), red = /redstone/.test(n), copper = /copper/.test(n); return drawn("torch", { m: "#80602a", n: "#5f461b", u: "#2a1f0c", y: red ? "#ff3020" : soul ? "#58e0e8" : copper ? "#8ef07a" : "#ffd21f", r: red ? "#a01408" : soul ? "#1f9aa8" : copper ? "#2f9a3e" : "#ff9417", h: red ? "#ffb0a0" : soul ? "#e0ffff" : "#fff7b0" }); }],
    [/bucket$/, function (n) { var of = { milk: ["#e8e8e8", "#ffffff", "#f6f6f6"], powder_snow: ["#d8e6ee", "#ffffff", "#f0f8fb"] }[n.replace("_bucket", "")] || (n === "bucket" ? ["#55555a", "#77777d", "#66666b"] : ["#2547b8", shade(tintOf(n.replace("_bucket", "")), 1), "#6b90f5"]); return drawn("bucket", { o: "#3a3a3d", w: "#fafafa", l: "#cdcdd1", g: "#929297", d: "#6d6d73", a: of[0], b: of[1], c: of[2] }); }],
    [/_(ball|charge)$/, function (n, c) { return drawn("pearl", { o: shade(c, .3), d: shade(c, .6), t: shade(c, .8), c: shade(c, 1), p: shade(c, 1.3) }); }], [/^snowball$|slime_ball/, null], [/_arrow$/, function (n, c) { return drawn("arrow", { o: shade(c, .35), w: shade(c, 1.1), n: "#80602a", m: "#4b3616" }); }],
    [/^(sugar|bone_meal|blaze_powder|prismarine_crystals)$/, function (n, c) { return dust(n === "blaze_powder" ? [250, 170, 40] : c); }], [/^(brick|nether_brick|resin_brick|lapis_lazuli)$/, function (n, c) { return drawn("ingot", { o: shade(c, .3), p: shade(c, 1.4), c: shade(c, 1.15), t: shade(c, 1), d: shade(c, .75) }); }],
    [/^(knowledge_book|debug_stick)$/, function () { return drawn("book", { o: "#10301a", r: "#5abf6e", c: "#3a9a4e", d: "#236b34", y: "#ffe27a", w: "#f3ecd9" }); }], [/recovery_compass/, function () { return drawn("dial", { o: "#0c2a30", l: "#3f8f9a", w: "#8fe6ee", d: "#123038", r: "#5ef0ff", h: "#dfe3ea" }); }],
    [/_(head|skull)$/, function (n, c) { return cube(function (x, row, y) { return x < 7 && row > 2 && row < 5 && (x === 1 || x === 2 || x === 4 || x === 5) ? [24, 20, 20] : x < 7 && row === 6 && x > 1 && x < 5 ? by(c, .4) : by(c, .96 + (grain(x, y) - .97) * .4); }); }],
    // blocks that are not whole
    [/_slab$/, function (n, c) { return slabOf(sides(bare(n), c)); }], [/_stairs$/, function (n, c) { return stairsOf(sides(bare(n), c)); }], [/_wall$/, function (n, c) { return small(sides(bare(n), c), 4, 2); }], [/_button$/, function (n, c) { return small(sides("", c), 3, 9); }], [/_pressure_plate$/, function (n, c) { return flat(sides("", c), 1); }],
    [/carpet$/, function (n, c) { return flat(sides("", c), 1); }], [/^snow$/, function (n, c) { return flat(sides("", c), 2); }], [/shulker_box$/, function (n, c) { return cube(function (x, row, y) { return by(c, row === 3 || (row === 4 && x % 5 < 2) ? .62 : row < 0 && x > 3 && x < 10 && y > 2 && y < 6 ? .84 : 1); }); }],
    [/glass$/, function (n, c) { return cube(function (x, row, y) { return row === 0 || row === 7 || x === 0 || x === 6 || x === 7 || x === 13 ? by(c, 1.05) : (x + y) % 7 === 0 ? [255, 255, 255] : row < 0 ? by(c, 1.1) : by(c, .82); }); }],
    [/copper_chest$|trapped_chest/, function (n, c) { return cube(boxOf(/trapped/.test(n) ? [176, 122, 50] : c, by(c, .3), /trapped/.test(n) ? [220, 60, 40] : [226, 226, 226])); }], [/_shelf$/, function (n, c) { return cube(function (x, row, y) { return row === 3 || row === 4 ? by(c, .45) : by(c, board(x, row, y)[0] / WOOD[0]); }); }],
    [/pumpkin$|jack_o_lantern/, function (n, c) { if (/jack/.test(n)) c = MADE_OF.pumpkin; return cube(function (x, row, y) { return /jack/.test(n) && x < 7 && (row === 2 && (x === 1 || x === 5) || row === 5 && x > 0 && x < 6) ? [255, 230, 110] : /carved/.test(n) && x < 7 && (row === 2 && (x === 1 || x === 5) || row === 5 && x > 0 && x < 6) ? [60, 34, 12] : by(c, x % 3 === 1 ? .84 : 1.04); }); }], [/^melon$/, function (n, c) { return cube(function (x, row, y) { return by(c, x % 3 ? 1.05 : .72); }); }],
    [/(dispenser|dropper|observer|smoker|blast_furnace|barrel|loom|_table|composter|stonecutter|grindstone|lectern|beehive|bee_nest|crafter|enchanting_table|piston|conduit|redstone_lamp|target|end_portal_frame|sensor|shrieker|respawn_anchor)$/, function (n) {
      var base = /barrel|loom|_table|composter|lectern|beehive|nest|piston/.test(n) && !/enchanting/.test(n) ? WOOD : /enchanting|anchor/.test(n) ? [40, 30, 60] : /end_portal/.test(n) ? [90, 130, 110] : /sensor|shrieker/.test(n) ? [20, 60, 74] : /lamp/.test(n) ? [140, 90, 50] : /target/.test(n) ? [230, 220, 210] : [122, 122, 122], light = tintOf("~" + n);
      return cube(function (x, row, y) { var w = x % 7; return row < 0 ? by(base, (x + 2 * y) % 5 ? 1.08 : .8) : row === 0 || row === 7 ? by(base, .7) : row > 2 && row < 6 && w > 1 && w < 5 ? by(light, w === 3 && row === 4 ? 1.3 : .8) : by(base, grain(x, y)); });
    }]
  ];
  function sumOf(name) { var sum = 0; for (var i = 0; i < name.length; i++) sum += name.charCodeAt(i); return sum; }
  function bare(name) { return name.replace(/_(slab|stairs|wall)$/, "").replace(/brick$/, "bricks").replace(/tile$/, "tiles"); }
  function stampDoor(c) { return drawn("door", { o: shade(c, .3), p: shade(c, 1.25), c: shade(c, 1), t: shade(c, .82), d: shade(c, .68), n: "#3a3a3d", w: "#ffffff" }); }
  function family(name) {
    for (var i = 0; i < ALIKE.length; i++) if (ALIKE[i][0].test(name)) { var made = ALIKE[i][1] && ALIKE[i][1](name, tintOf(name, /_(slab|stairs|wall|fence|gate|door|trapdoor|button|plate|sign|boat)$/.test(name) ? WOOD : null)); if (made) return made; }
    return cube(sides(name, tintOf(name)));
  }
  function find(name) {
    var got, part;
    if (ONES[name]) return ONES[name];
    if (BLOCKS[name]) return (ONES[name] = cube(BLOCKS[name]));
    part = /^(.+?)_(sword|pickaxe|axe|shovel|ingot|nugget)$/.exec(name);
    if (part) { var of = STUFF[{ gold: "golden" }[part[1]] || part[1]]; if (of) got = drawn(part[2] === "nugget" ? "ingot" : part[2], of); }
    part = /^(white|light_gray|gray|black|brown|red|orange|yellow|lime|green|cyan|light_blue|blue|purple|magenta|pink)_(wool|terracotta|concrete|concrete_powder|stained_glass_pane|dye|bed)$/.exec(name);
    if (!got && part) {
      var tint = DYES[part[1]];
      got = /pane|glass$/.test(part[2]) ? pane(tint) : part[2] === "dye" ? dust(tint) : part[2] === "bed" ? drawn("bed", { o: "#1c1c20", c: rgb(tint, 1), p: rgb(tint, 1.25), t: rgb(tint, .75), w: "#f2f2f2", n: "#8a6a38", m: "#664c25" })
        : part[2] === "terracotta" ? plain(tint.map(function (one) { return one * .6 + 50; })) : part[2] === "concrete" ? plain(tint) : /powder/.test(part[2]) ? cube(function (x, row, y) { return by(tint, (x * 5 + y * 3 + x * y) % 7 < 2 ? .84 : 1.06); }) : wool(tint);
    }
    if (!got && name === "glass_pane") got = pane([220, 236, 240]);
    part = /^(diamond|iron|gold|emerald|copper|netherite)_block$/.exec(name);
    if (!got && part) { var metal = STUFF[{ gold: "golden" }[part[1]] || part[1]], shine = mcHexToRgb(metal.c); got = cube(function (x, row) { return by(shine, row === 0 || x === 0 || x === 6 || x === 7 || x === 13 ? .84 : 1); }); }
    return (ONES[name] = got || family(name));
  }
  function known(name) { find(name); return ONES[name]; }
  return {
    draw: function (box, name, x, y) { known(String(name || "").replace(/^minecraft:/, "")).call({}, box, x, y); },
    // the same as a picture of its own, for lists; by: how many dots of the screen one of its dots is
    icon: function (name, by) {
      var canvas = document.createElement("canvas"), pen = canvas.getContext("2d");
      by = by || 2; canvas.width = canvas.height = 16 * by; canvas.className = "mm-pic"; canvas.setAttribute("aria-hidden", "true");
      known(name).call({}, function (colour, x, y, w, h) { pen.fillStyle = colour; pen.fillRect(x * by, y * by, w * by, h * by); }, 0, 0);
      return canvas;
    },
    DYES: Object.keys(DYES)
  };
})();
