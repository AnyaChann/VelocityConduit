"use strict";

// The engine of the `animation` action without a browser (optional tool, like text-tools-runtime.cjs): runs js/animation.js
// in Node. Every case of fixtures/animation.json, and every example of the creator in every language
// (fixtures/animation-examples.json), is played tick by tick; what stands where in which colour, how full a boss bar is and
// when a sound is heard goes into one number for each case, and that number must be the one in the file.
// M41AnimationCheck reads the same files with the plugin's own engine, so what Weditor draws is what the players get.
// The examples are also looked at one by one: their words, whether they fit on the game's screen, whether every sign has a
// picture, and that nothing flashes more than three times a second.
// Which entries of a list play together is found by the page and by the plugin (fixtures/animation-groups.json), and what
// stands on the screen of Show me while a whole list is played is looked at moment by moment.
//
// VC_UPDATE_FIXTURES=1 writes the numbers anew (also after a change to the words of an example). VC_ANIMATION_CASES=3000
// VC_ANIMATION_OUT=<file> writes that many made-up cases to a file, for M41AnimationCheck with VC_ANIMATION_FIXTURE=<file>.

var fs = require("fs");
var path = require("path");
var vm = require("vm");

var root = path.resolve(__dirname, "..", "..");
var scripts = path.join(root, "src", "main", "resources", "web", "js");
var fixture = path.join(__dirname, "fixtures", "animation.json"), examples = path.join(__dirname, "fixtures", "animation-examples.json"), together = path.join(__dirname, "fixtures", "animation-groups.json");
var texts = require("./lang-yaml.cjs").loadLanguages(path.join(root, "src", "main", "resources", "lang")).messages, asked = new Set(), strange = 0;
var page = vm.createContext({
  window: { addEventListener: function () {} }, DEFAULT_LOCALE: "en", I18N: { locale: "en", bundles: texts },
  t: function (key) { asked.add(key); return texts[page.I18N.locale][key] || key; },
  document: { createElement: function () { strange++; return { getContext: function () { return { fillText: function () {}, getImageData: function () { return { data: [] }; } }; } }; } } // only a letter without a picture asks for it
});
var preview = fs.readFileSync(path.join(scripts, "preview.js"), "utf8");
vm.runInContext(preview.slice(preview.indexOf("var MC_COLOURS"), preview.indexOf("function mcAppendSegments(")), page);
["text-format.js", "letter-widths.js", "game-screen.js", "animation.js", "animation-examples.js", "animation-fields.js", "animation-time.js", "animation-frames.js", "animation-gallery.js", "animation-maker.js", "text-tools.js", "show.js"].forEach(function (file) {
  vm.runInContext(fs.readFileSync(path.join(scripts, file), "utf8"), page, { filename: file });
});

var passed = 0, failed = 0;
function check(ok, name, extra) {
  if (ok) passed++; else failed++;
  if (!ok) console.log("  FAIL  " + name + (extra ? "  " + extra : ""));
}

// ---- one number for everything that is seen and heard ----------------------------------------------------------------------
var TICK = page.ANIM_TICK, LONGEST = 40000; // ms of a case that are looked at
function whole(part) { return Math.round(part * 1000000); }
function drawn(line, time) { // a line at one moment, as M41AnimationCheck writes it
  var frame = line.at(time - line.from);
  if (!frame) return "-";
  return [frame.width, whole(frame.alpha), whole(frame.progress)].join(",") + frame.cells.map(function (cell) {
    return ";" + [cell.c.codePointAt(0), cell.x * 2, parseInt(cell.color.slice(1), 16), (cell.bold ? 1 : 0) + (cell.italic ? 2 : 0) + (cell.underline ? 4 : 0) + (cell.strike ? 8 : 0) + (cell.obf ? 16 : 0)].join(",");
  }).join("");
}
function mix(hash, text) {
  for (var at = 0; at < text.length; at++) hash = Math.imul(hash ^ text.charCodeAt(at), 16777619);
  return hash;
}
function play(one, whole) { // whole: every moment written out, to see where two engines part
  var scene = page.animScene(one.lines), hash = 0x811c9dc5 | 0, moments = [];
  for (var time = 0; time <= Math.min(scene.lasts, LONGEST); time += TICK) {
    var row = time + ":" + scene.lines.map(function (line) { return drawn(line, time); }).join("|");
    if (whole) moments.push(row);
    hash = mix(hash, row + "\n");
  }
  var sounds = scene.sounds().filter(function (sound) { return sound[0] <= LONGEST; }).map(function (sound) { return sound.join(" "); }).join("\n");
  return { lasts: scene.lasts, hash: ((mix(hash, sounds) >>> 0) + 0x100000000).toString(16).slice(1), moments: moments, sounds: sounds };
}

// ---- the cases -------------------------------------------------------------------------------------------------------------
var WAYS = page.ANIM_WAYS, LOOKS = page.ANIM_LOOKS, PLACES = Object.keys(page.ANIM_PLACES);
var TEXTS = [
  "<gold><b>GI\u1ea2I \u0110\u1ea4U</b></gold>", "<gold>Ch\u00e0o m\u1eebng</gold> <yellow>%player_name%</yellow><b>!</b> <i>quay l\u1ea1i</i>", "Hello, world. Fine: really\u2026 good!", "<red>A<b>B<white>C</white></b>D</red>",
  "\u2605 \u4f60\u597d <b>\u4e16\u754c</b> \u2764 \ud83d\ude80 ok", "&aHi &lthere &#ff8800hex", "<u>Under</u> <st>gone</st> <obf>hid</obf>", "one\ntwo three\n<red>b\u1ed1n</red>", "x", "<#38bdf8>a<newline>b</#38bdf8>  c", "\\<red> 5 < 6 > 4",
  "<aqua>New update:</aqua> <white>a map twice as large and daily quests. Type</white> <yellow>/news</yellow> <white>to read more.</white>", "<gray>[<bar>]</gray> <b><count></b>s", "<count>", "<yellow>Starts in <b><count></b></yellow>",
  "<b><gradient:#fff3b0:#ffc83d:#c8860a>TOURNAMENT</gradient></b> now", "<rainbow:!3>Every hue \ud83c\udf82 of it</rainbow> <gradient:red:blue>\ud83d\ude80 go</gradient>"
];
var COLOURS = ["", "gold", "#ff9ff3, #f368e0, #7d5fff", "#ffffff red", "grey,DARK_AQUA"];
function made(at) { // every way with every look, at every place, with all the texts in turn
  var way = at % WAYS.length, look = Math.floor(at / WAYS.length) % LOOKS.length, line = { show: PLACES[(way + 2 * look + Math.floor(at / 100)) % 4], text: TEXTS[(3 * way + 5 * look + 7 * Math.floor(at / 100)) % TEXTS.length], "in": WAYS[way], "while": LOOKS[look], out: WAYS[(way + look) % WAYS.length], stay: ["1500ms", "2s", "3s", "800ms"][at % 4] };
  if (COLOURS[at % 5]) line.colors = COLOURS[at % 5];
  if (at % 7 === 3) line.cycle = "700ms";
  if (at % 6 === 1) line["in-time"] = "1200ms";
  if (at % 9 === 4) line["out-time"] = "350ms";
  if (at % 3 === 0) line.cursor = at % 2 ? "_" : "\u2588";
  if (at % 5 === 2) line["in-sound"] = "block.note_block.hat";
  if (at % 8 === 5) line.from = "left";
  if (at % 11 === 6) line.track = "dots";
  if (at % 13 === 1) line.times = "2";
  if (/<count>|<bar>/.test(line.text)) { line["count-sound"] = "block.note_block.pling"; if (at % 2) line.end = "<green><b>Go!</b></green>"; }
  if (line.show === "bossbar" && at % 3) line.progress = at % 3 === 1 ? "fill" : "0.4";
  return [line];
}
var TOGETHER = [
  ["a title and a subtitle that fade together", [{ show: "title", text: "One", "in": "fade", stay: "2s" }, { show: "subtitle", text: "two", "in": "fade", stay: "2s" }]],
  ["a title and a subtitle that do not", [{ show: "title", text: "One", "in": "fade", stay: "2s" }, { show: "subtitle", text: "two", "in": "words", after: "800ms", stay: "2s" }]],
  ["a title whose subtitle shines in colours", [{ show: "title", text: "One", "in": "fade", stay: "2s" }, { show: "subtitle", text: "two", "in": "fade", "while": "colors", stay: "2s" }]],
  ["three places", [{ show: "title", text: "<red><b>RESTART</b></red>", "in": "fade", "while": "pulse", stay: "3s" }, { show: "subtitle", text: "<gray>soon</gray>", "in": "fade", stay: "3s" }, { show: "bossbar", color: "red", text: "<count>", "in": "none", stay: "5s", out: "none", "count-sound": "ui.button.click", progress: "fill" }]],
  ["a bar that empties and a line behind it", [{ show: "bossbar", text: "x y z", "in": "sweep", stay: "4s", progress: "drain" }, { show: "actionbar", text: "later", after: "1s", stay: "2s" }]],
  ["hand-drawn frames of different width", [{ show: "actionbar", frames: "a\n300ms | <red>bb</red> b\n\n1s | <b>cccc</b>\n5s", speed: "200ms", times: "3" }]],
  ["hand-drawn frames, each in the middle", [{ show: "title", frames: "a\n<gold>bbb</gold>\n<b>ccccc</b>", still: "false", times: "4" }]],
  ["a text that never stops", [{ show: "actionbar", text: TEXTS[11], "in": "slide", stay: "0", out: "slide" }]],
  ["a text that goes at once", [{ show: "subtitle", text: "Quick", "in": "none", stay: "0", out: "sweep" }]],
  ["the longest wait", [{ show: "title", text: "<count>", "in": "none", stay: "1h", out: "none" }]],
  ["a minute", [{ show: "actionbar", text: "<count>", "in": "decode", stay: "1m", out: "decode" }]],
  ["a cursor of three signs", [{ show: "actionbar", text: "Typing", cursor: "<<<", stay: "2s", out: "typewriter" }]],
  ["nothing but spaces before it", [{ show: "actionbar", text: "   in the middle   ", stay: "1s" }]]
];
function builtIn() {
  var cases = [];
  for (var at = 0; at < 200; at++) {
    var lines = made(at);
    cases.push({ name: at + ": " + [lines[0].show, lines[0]["in"], lines[0]["while"], lines[0].out].join(" "), lines: lines });
  }
  return cases.concat(TOGETHER.map(function (one) { return { name: one[0], lines: one[1] }; }));
}
function chance(count) { // made-up ones: any value of any field
  var seed = 20261227, cases = [];
  function dice(n) { seed = (Math.imul(seed, 1103515245) + 12345) & 0x7fffffff; return (seed >> 8) % n; }
  function pick(list) { return list[dice(list.length)]; }
  for (var at = 0; at < count; at++) {
    var lines = [], places = PLACES.slice();
    do {
      var line = { show: places.splice(dice(places.length), 1)[0], text: pick(TEXTS), "in": pick(WAYS), "while": pick(LOOKS), out: pick(WAYS), stay: pick(["0", "50ms", "400ms", "1s", "1730ms", "2s", "4s"]) };
      if (dice(3) === 0) line["in-time"] = pick(["50ms", "300ms", "990ms", "2s"]);
      if (dice(3) === 0) line["out-time"] = pick(["50ms", "300ms", "990ms", "1s"]);
      if (dice(3) === 0) line.cycle = pick(["100ms", "450ms", "1s", "1777ms", "9s"]);
      if (dice(2) === 0) line.colors = pick(COLOURS) || "white";
      if (dice(3) === 0) line.cursor = pick(["_", "\u2588", "<", "ab"]);
      if (dice(3) === 0) line["in-sound"] = "ui.button.click";
      if (dice(3) === 0) line["count-sound"] = "block.note_block.pling";
      if (dice(3) === 0) line.end = pick(["<green>Go</green>", "x", "<b>It has begun, all of you</b>"]);
      if (dice(3) === 0) line.from = pick(["left", "right"]);
      if (dice(5) === 0) line.track = "dots";
      if (dice(4) === 0) line.times = pick(["2", "3", "7"]);
      if (dice(3) === 0) line.after = pick(["50ms", "700ms", "2s"]);
      if (dice(3) === 0) line.progress = pick(["drain", "fill", "0.25", "1"]);
      if (dice(9) === 0) { line.frames = pick(["a\n200ms | <b>bb</b>\nccc", "<red>1</red>\n<red>22</red>", TEXTS[1] + "\n" + TEXTS[4]]); if (dice(2)) line.still = "false"; }
      lines.push(line);
    } while (places.length && dice(3) === 0);
    cases.push({ name: "made up " + at, lines: lines });
  }
  return cases;
}
function lists(count) { // made-up lists of actions; the first of a group is the number that every entry of it has
  var seed = 20261228, cases = [];
  function dice(n) { seed = (Math.imul(seed, 1103515245) + 12345) & 0x7fffffff; return (seed >> 8) % n; }
  function pick(list) { return list[dice(list.length)]; }
  for (var at = 0; at < count; at++) {
    var list = [], everyone = dice(3) === 0, same = dice(2) === 0; // half of them are for the same people throughout, or hardly any would play together
    for (var n = 2 + dice(5); n; n--) {
      if (dice(9) === 0 && n > 1) { list.push(pick([{ type: "broadcast", message: "x" }, { type: "delay", delay: "1s" }])); continue; }
      var one = { type: "animation", text: "x" };
      if (dice(5)) one.show = pick(["title", "subtitle", "actionbar", "bossbar", "ActionBar", "TITLE", "Bossbar"]);
      if (dice(6)) one.wait = pick(["false", "false", "false", "False", "true"]);
      if (!same && dice(2)) one.to = pick(everyone ? ["everyone", "Everyone"] : ["player", "server", "everyone", "Everyone"]); // without a player there is only everyone
      if (!same && dice(3) === 0) one["if-busy"] = pick(["replace", "skip", "wait", "Wait"]);
      if (!same && dice(4) === 0) one.view_permission = pick(["a.b", "a.B"]);
      list.push(one);
    }
    cases.push({ everyone: everyone, list: list });
  }
  return cases;
}
function grouped(cases) {
  return cases.map(function (one) { return { everyone: one.everyone, groups: page.animGroups(one.list.map(function (it) { return { type: it.type, fields: it }; }), one.everyone).join(" "), list: one.list }; });
}
function text(cases) { return "[\n" + cases.map(function (one) { return JSON.stringify(one); }).join(",\n") + "\n]\n"; }
function worked(cases) { return cases.map(function (one) { var out = play(one); return { name: one.name, lasts: out.lasts, hash: out.hash, lines: one.lines }; }); }

if (process.env.VC_ANIMATION_CASES) {
  fs.writeFileSync(process.env.VC_ANIMATION_OUT, text(worked(chance(Number(process.env.VC_ANIMATION_CASES)))));
  console.log("animation-runtime: wrote " + process.env.VC_ANIMATION_CASES + " made-up cases");
  process.exit(0);
}
if (process.env.VC_ANIMATION_SHOW) { // every moment of the cases whose name begins so
  JSON.parse(fs.readFileSync(process.env.VC_ANIMATION_FIXTURE || fixture, "utf8")).forEach(function (one) {
    if (one.name.indexOf(process.env.VC_ANIMATION_SHOW) === 0) { var out = play(one, true); console.log(out.moments.join("\n") + "\n" + out.sounds); }
  });
  process.exit(0);
}

function said(locale) { page.I18N.locale = locale; return page.animExamples(); }
var LOCALES = Object.keys(texts), shown = [];
LOCALES.forEach(function (locale) { said(locale).forEach(function (one) { shown.push({ name: locale + " " + one.id, lines: one.lines }); }); });

[[fixture, builtIn()], [examples, shown]].forEach(function (pair) {
  if (process.env.VC_UPDATE_FIXTURES === "1") fs.writeFileSync(pair[0], text(worked(pair[1])));
  var written = JSON.parse(fs.readFileSync(pair[0], "utf8"));
  check(text(written.map(function (one) { return { name: one.name, lines: one.lines }; })) === text(pair[1]), "the cases of " + path.basename(pair[0]) + " are the ones this tool makes", "(VC_UPDATE_FIXTURES=1 writes them)");
  written.forEach(function (one) {
    var out = play(one);
    check(out.lasts === one.lasts && out.hash === one.hash, one.name, "lasts " + out.lasts + " " + out.hash + " instead of " + one.lasts + " " + one.hash);
  });
});

// ---- which entries of a list play together ----------------------------------------------------------------------------------
if (process.env.VC_UPDATE_FIXTURES === "1") fs.writeFileSync(together, text(grouped(lists(300))));
var written = JSON.parse(fs.readFileSync(together, "utf8")), grouping = grouped(written);
check(text(written.map(function (one) { return { everyone: one.everyone, list: one.list }; })) === text(lists(300)), "the lists of " + path.basename(together) + " are the ones this tool makes", "(VC_UPDATE_FIXTURES=1 writes them)");
written.forEach(function (one, at) { check(grouping[at].groups === one.groups, "list " + at + " plays together as it is written", grouping[at].groups + " instead of " + one.groups); });
check(written.filter(function (one) { return /(\d+) \1/.test(one.groups); }).length > 80 && written.some(function (one) { return /(\d+) \1 \1 \1/.test(one.groups); }), "many of them have two and more that do");

// ---- what stands on the screen of Show me ----------------------------------------------------------------------------------
function step(type, fields, shown, more) { return Object.assign({ type: type, fields: fields, shown: shown || 0, wait: 0, joins: false, really: 0 }, more); }
function moves(show, words, more) { return step("animation", Object.assign({ show: show, text: words, "in": "none", stay: "1s", out: "none" }, more)); }
function letters(place) { return place ? place.letters.map(function (cell) { return cell.c; }).join("") : ""; }
function stands(play, time) { // "title/subtitle/action bar/boss bars/chat"
  var scene = play.at(time);
  return [letters(scene.title), letters(scene.subtitle), letters(scene.actionbar), scene.bars.map(letters).join("+"), scene.chat.map(function (line) { return letters(line); }).join("+")].join("/");
}
function shows(name, steps, moments, lasts) { // moments: [ms, what stands there]
  var play = page.screenPlay(steps), wrong = moments.filter(function (one) { return stands(play, one[0]) !== one[1]; }).map(function (one) { return one[0] + " ms: " + stands(play, one[0]) + " instead of " + one[1]; });
  if (lasts !== undefined && play.lasts !== lasts) wrong.push("it lasts " + play.lasts + " instead of " + lasts);
  check(!wrong.length, "Show me: " + name, wrong.join("; "));
  return play;
}
var plain = step("title", { title: "Big", subtitle: "small", "fade-in": "10", stay: "20", "fade-out": "10" }, 2000), play;
play = shows("a title comes and goes with its subtitle", [plain], [[0, "Big/small///"], [1950, "Big/small///"], [2000, "////"]], 2000);
check([0, 250, 1000, 1750].map(function (time) { return play.at(time).title.alpha; }).join() === "0,0.5,1,0.5", "Show me: it fades as the game fades it", [0, 250, 1000, 1750].map(function (time) { return play.at(time).title.alpha; }).join());
play = shows("what follows a pause comes after it", [step("delay", {}, 0, { wait: 1000 }), step("actionbar", { message: "<red>bar" }, 3000), step("bossbar", { message: "one" }, 2000), step("bossbar", { message: "two" }, 3000)],
  [[950, "////"], [1000, "//bar/one+two/"], [3000, "//bar/two/"], [4000, "////"]], 4000);
check(play.at(3500).actionbar.alpha === .5 && play.begins.join() === "0,1000,1000,1000", "Show me: an action bar fades in its last second", play.at(3500).actionbar && play.at(3500).actionbar.alpha);
play = shows("a new line of the chat stands under the one before, and is gone after ten seconds", [step("message", { message: "one\ntwo" }), step("delay", {}, 0, { wait: 5000 }), step("broadcast", { message: "three" })],
  [[0, "////two+one"], [5000, "////three+two+one"], [10000, "////three"], [15000, "////"]], 9000);
play = page.screenPlay([step("message", { message: "word ".repeat(40).trim() })]);
var chat = play.at(0).chat;
check(chat.length === 4 && chat.every(function (line) { return page.GameScreen.length(line.letters) <= 324; }) && chat[3].letters[0].x === 0 && chat[0].letters[0].x === 4, "Show me: a long line of the chat goes on in the next one, a little further in", chat.map(function (line) { return page.GameScreen.length(line.letters); }).join());
shows("the next one waits for an animation", [moves("title", "A"), step("actionbar", { message: "then" }, 3000)], [[0, "A////"], [950, "A////"], [1000, "//then//"]], 4000);
shows("or comes with it", [moves("title", "A", { wait: "false" }), step("actionbar", { message: "then" }, 3000)], [[0, "A//then//"], [1000, "//then//"]], 3000);
play = shows("those that play together do", [step("animation", { show: "title", text: "A", "in": "none", stay: "1s", out: "none", wait: "false" }, 0, { joins: true }), moves("subtitle", "b", { after: "500ms" }), step("message", { message: "end" })],
  [[0, "A////"], [500, "A/b///"], [1000, "/b///"], [1500, "////end"]], 5500);
check(play.begins.join() === "0,500,1500" && play.looks.join() === "0,500,1500", "Show me: each of them begins when it does", play.begins.join() + " " + play.looks.join());
check(play.still === 550, "Show me: without motion it stands where both are there", play.still);
check([[step("delay", {}, 0, { wait: 1000 }), step("actionbar", { message: "bar" }, 3000)], [step("delay", {}, 0, { wait: 1000 }), plain], [moves("title", "")], []].map(function (list) { return page.screenPlay(list).still; }).join() === "1000,1500,0,0",
  "Show me: or with the first thing that can be seen", [plain].map(function (one) { return page.screenPlay([one]).still; }).join());
function stood(list) { return page.animWhole(page.animScene(list)); }
var both = [{ show: "title", text: "OAK", "in": "unfold", "in-time": "600ms", stay: "4s" }, { show: "subtitle", text: "Hello", "in": "typewriter", "in-time": "900ms", after: "600ms", stay: "3s" }];
check([stood(both), stood(both.slice(0, 1)), stood([both[0], Object.assign({}, both[1], { after: "1m" })]), stood([{ show: "title", frames: "a\nb", speed: "1s" }]), stood([{ show: "title", text: "a\nb", "in": "none", stay: "1s" }, { show: "subtitle", text: "c", "in": "none", after: "2500ms" }]), stood([{ show: "title", text: "" }])].join()
  === "1550,650,650,50,2550,0", "a screen that must not move stands where the most lines are there whole", [stood(both), stood(both.slice(0, 1)), stood([both[0], Object.assign({}, both[1], { after: "1m" })])].join());
shows("a title that stands still makes room when the first moving line begins", [plain, moves("title", "A", { after: "1s" })], [[950, "Big/small///"], [1000, "A////"], [2000, "////"]], 2000);
shows("and an animation at once", [moves("subtitle", "slow", { stay: "5s", wait: "false" }), moves("title", "A", { after: "1s" })], [[0, "////"], [1000, "A////"], [2000, "////"]], 5000);
shows("a title takes its place from an animation, subtitle and all", [moves("subtitle", "slow", { stay: "5s", wait: "false" }), step("title", { title: "Big" }, 2000)], [[0, "Big////"], [2000, "////"]], 5000);
shows("clearing the title leaves the rest", [plain, step("actionbar", { message: "bar" }, 3000), step("delay", {}, 0, { wait: 500 }), step("clear_title", {})], [[450, "Big/small/bar//"], [500, "//bar//"]], 3000);
shows("an animation without a word does not begin", [step("actionbar", { message: "bar" }, 3000), moves("actionbar", " "), step("title", { title: "Big" }, 1000)], [[0, "Big//bar//"]], 3000);
play = shows("one of ten minutes is left after a minute", [moves("title", "Long", { stay: "10m" }), step("actionbar", { message: "then" }, 3000)], [[59950, "Long////"], [60000, "//then//"]], 63000);
check(play.longer.join() === "600000,0", "Show me: and how long it really is stays known", play.longer.join());
play = page.screenPlay([step("delay", {}, 0, { wait: 1000 }), step("sound", { sound: "a.b", pitch: "2" }), moves("title", "abc", { "in": "typewriter", "in-time": "300ms", "in-sound": "c.d" })]);
check(play.sounds[0].join() === "1000,a.b,2,1" && play.sounds.length === 4 && play.sounds.slice(1).every(function (one) { return one[0] >= 1000 && one[0] <= 1300 && one[1] === "c.d"; }), "Show me: a sound is heard when it is its turn", JSON.stringify(play.sounds));

// ---- the examples of the creator, in every language ------------------------------------------------------------------------
var NAME = "Steve", LONG_NAME = "MMMMMMMMMMMMMMMM"; // a name has at most 16 letters, and none is wider than an M
function bright(colour) { // how bright a colour is to the eye, 0 to 1
  return [1, 3, 5].reduce(function (all, at, n) { var part = parseInt(colour.substr(at, 2), 16) / 255; return all + [.2126, .7152, .0722][n] * (part <= .04045 ? part / 12.92 : Math.pow((part + .055) / 1.055, 2.4)); }, 0);
}
function flashes(line, lasts) { // the most times within a second that the whole text goes bright and dark again, by a tenth or more
  var levels = [], widest = 1, turns = [], last = null, up = 0, most = 0;
  for (var time = 0; time <= lasts; time += TICK) {
    var frame = line.at(time), wide = 0, light = 0;
    if (frame) frame.cells.forEach(function (cell) { var w = page.GameScreen.wide(cell.c, cell.bold); wide += w; if (cell.c !== " ") light += w * bright(cell.color) * frame.alpha; });
    levels.push(light); widest = Math.max(widest, wide);
  }
  levels.forEach(function (light, at) {
    light /= widest;
    if (last === null) last = light;
    if (up >= 0 && light > last) { last = light; if (up === 0) up = 1; } else if (up <= 0 && light < last) { last = light; if (up === 0) up = -1; }
    else if (Math.abs(light - last) >= .1) { up = light > last ? 1 : -1; last = light; turns.push(at * TICK); }
  });
  turns.forEach(function (from, at) { most = Math.max(most, turns.slice(at).filter(function (to) { return to - from < 1000; }).length); });
  return most / 2;
}
LOCALES.forEach(function (locale) {
  asked.clear();
  page.animExamples.locale = "";
  var all = said(locale), own = Object.keys(texts[locale]).filter(function (key) { return /^animation\./.test(key) && !/^animation\.(group|fresh)\./.test(key); });
  var wiki = fs.readFileSync(path.join(root, "docs", "wiki", locale, "animations.md"), "utf8").match(/\b(\d+) \*\*/);
  check(wiki && Number(wiki[1]) === all.length, locale + ": the Wiki says how many examples there are", (wiki && wiki[1]) + " / " + all.length);
  if (locale === "en") ["README.md", "docs/modrinth/DESCRIPTION.md"].forEach(function (file) {
    var told = fs.readFileSync(path.join(root, file), "utf8").match(/\b(\d+) examples\b/);
    check(told && Number(told[1]) === all.length, "and so does " + file, (told && told[1]) + " / " + all.length);
  });
  var missing = [...asked].filter(function (key) { return !texts[locale][key]; }), idle = own.filter(function (key) { return !asked.has(key); });
  check(!missing.length, locale + ": every example has its words", missing.join(" "));
  check(!idle.length, locale + ": no words without an example", idle.join(" "));
  var names = all.map(function (one) { return one.name; });
  check(new Set(names).size === names.length, locale + ": no two examples have one name", names.filter(function (name, at) { return names.indexOf(name) !== at; }).join(", "));
  all.forEach(function (one) {
    var scene = page.animScene(one.lines), faults = [], seen = one.seen;
    if (typeof seen !== "number") {
      var line = scene.lines[seen[0]], part = line && (seen[1] === "frame" ? line.phases[seen[2]] : line.phases.filter(function (phase) { return phase.name === seen[1]; })[0]);
      if (!part) faults.push("its picture is of a moment it does not have");
    }
    scene.lines.forEach(function (line, at) {
      var room = Math.floor(page.GameScreen.W / line.size), lasts = Math.min(line.lasts, 20000), wide = 0;
      [NAME, LONG_NAME].forEach(function (name) {
        var fields = Object.assign({}, one.lines[at]);
        ["text", "frames", "end"].forEach(function (key) { if (fields[key]) fields[key] = fields[key].split("%player_name%").join(name); });
        if (name === LONG_NAME && JSON.stringify(fields) === JSON.stringify(one.lines[at])) return; // it names nobody
        var played = page.animScene([fields]).lines[0];
        for (var time = 0; time < lasts; time += TICK) {
          var frame = played.at(time), cells = frame ? frame.cells : [];
          if (cells.length) wide = Math.max(wide, page.GameScreen.length(cells) - cells[0].x);
        }
      });
      if (wide > room) faults.push(line.s.show + " is " + wide + " wide and " + room + " fit");
      for (var time = 0; time < lasts; time += TICK) {
        var frame = line.at(time);
        if (frame) frame.cells.forEach(function (cell) {
          var before = strange;
          page.GameScreen.write({ fillRect: function () {} }, [Object.assign({}, cell)], 0, 0, 1);
          if (strange > before) faults.push("no picture for " + cell.c);
        });
      }
      var often = flashes(line, lasts);
      if (often > 3) faults.push(line.s.show + " flashes " + often + " times in a second");
    });
    check(!faults.length, locale + " " + one.id, [...new Set(faults)].join("; "));
  });
  // the names that are put together from an id
  var families = {
    "animation.group.": Object.keys(page.ANIM_EXAMPLES), "ui.animation.blend.": page.ANIM_BLENDS.map(function (one) { return one[0]; }), "ui.animation.barColour.": Object.keys(page.GameScreen.BARS), "ui.animation.seenBy.": ["everyone", "server"], "ui.screen.light.": ["day", "evening", "night"], "ui.text.signs.": page.TEXT_SIGNS.map(function (one) { return one[1]; })
  };
  Object.keys(families).forEach(function (family) {
    var wanted = families[family].map(function (id) { return family + id; }).sort().join(" "), there = Object.keys(texts[locale]).filter(function (key) { return key.indexOf(family) === 0; }).sort().join(" ");
    check(wanted === there, locale + ": " + family + "* are the ones there are", "\n    wanted " + wanted + "\n    there  " + there);
  });
});

console.log("animation-runtime: " + passed + " passed, " + failed + " failed");
process.exit(failed ? 1 : 0);
