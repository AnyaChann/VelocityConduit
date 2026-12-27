"use strict";

// The examples of the animation creator, in groups. Each one: the moment of its picture ([which line, its part, how far in it],
// [which line, "frame", which one] or milliseconds) and its lines, as the fields of the action. What they say stands in the language files under
// animation.<id>: name, t1 for the first line, t2 for the second, end for what a countdown shows when it is over. A line that
// says the same in every language has its text here. A line with `drawn` is drawn frame by frame by one of the functions
// below; one that takes words gets its t1 or t2.
var ANIM_EXAMPLES = (function () {
  var TICK = "block.note_block.hat", HIGH = "block.note_block.pling", LOW = "block.note_block.bass", BELL = "block.note_block.bell", GOT = "entity.experience_orb.pickup", UP = "entity.player.levelup", BANG = "entity.generic.explode";
  function ink(colour, text) { return text ? "<" + colour + ">" + text + "</" + colour + ">" : ""; }
  function frames(n, draw) { for (var at = 0, all = []; at < n; at++) all.push(draw(at)); return all.join("\n"); }

  // ---- drawn frame by frame. Letters that change take signs that are equally wide in the game, so nothing beside them jumps.
  function reels() { // three wheels that stop one after another, on the same sign
    var signs = [["#8fe3ff", "\u2744"], ["#ff5c7a", "\u2764"], ["#c58bff", "\u273f"], ["#ffd83d", "\u2605"]];
    return frames(22, function (at) {
      var three = [6, 10, 14].map(function (stop, wheel) { var sign = signs[at >= stop ? 3 : (at + wheel) % 4]; return ink(at > 14 && at % 2 ? "white" : sign[0], sign[1]); });
      return (at > 13 ? "400ms | " : "") + ink("gray", "[ " + three.join(" | ") + " ]");
    });
  }
  function coins(words) { // a number that runs up and slows down
    return frames(14, function (at) { var part = 1 - at / 13; return (at === 13 ? "2s | " : at > 9 ? "200ms | " : "") + words + " " + ink(at === 13 ? "#fff3b0" : "gold", "+" + Math.round(500 * (1 - part * part))); });
  }
  function queue(words) { return frames(4, function (at) { return words + ink("gray", ".".repeat(at)); }); }
  function connecting(words) { return frames(4, function (at) { var lit = [0, 1, 2, 1][at]; return words + " " + ink("#4a5260", "\u25a0".repeat(lit)) + ink("#55ffff", "\u25a0") + ink("#4a5260", "\u25a0".repeat(2 - lit)); }); }
  function loading(words) {
    return frames(11, function (at) { return (at === 10 ? "1500ms | " : "") + words + " " + ink(at === 10 ? "#55ff55" : "#57c7ff", "\u25a0".repeat(at)) + ink("#4a5260", "\u25a0".repeat(10 - at)) + " " + ink("white", at * 10 + "%"); });
  }
  // Flakes that fall from the title past the subtitle to the action bar. A star and a space are both 4 pixels wide.
  function snow(row) {
    var flakes = [[20, 0], [68, 5], [116, 9], [148, 3], [196, 7], [228, 1], [260, 10], [308, 4], [340, 8], [388, 2], [44, 8], [164, 11], [284, 6], [372, 11], [92, 2], [324, 1], [8, 4], [132, 6], [212, 4], [244, 9], [292, 0], [356, 5], [180, 1], [404, 7]], cell = [16, 8, 4][row];
    return function () {
      return frames(12, function (at) {
        var seen = flakes.map(function (flake, n) { return { since: (at - flake[1] + 12) % 12 - row * 2, at: Math.floor((flake[0] + (n % 2 ? -6 : 6) * row) / cell), n: n }; }).filter(function (one) { return one.since === 0 || one.since === 1; }).sort(function (a, b) { return a.at - b.at; }), end = 0;
        return seen.map(function (one) { var gap = Math.max(0, one.at - end); end += gap + 1; return " ".repeat(gap) + ink(["white", "#cfe8ff", "#9fc8f2"][one.n % 3], "*"); }).join("") || " ";
      });
    };
  }
  function cat(words) { // comes along, sits down, blinks and says something
    function face(at, eyes) { return "  ".repeat(at) + ink("#ffb46b", "~=" + eyes + "="); }
    return frames(8, function (at) { return face(at, "^.^"); }) + "\n600ms | " + face(8, "^.^") + "\n150ms | " + face(8, "-.-") + "\n400ms | " + face(8, "^.^") + "\n1500ms | " + face(8, "^.^") + " " + words + "\n150ms | " + face(8, "-.-") + " " + words + "\n600ms | " + face(8, "^.^") + " " + words;
  }
  function swords() { // near: how close they are; at 7 they meet, and the spark is as wide as the two spaces it takes the place of
    var grip = ink("#a06a35", "="), left = "<gray>o" + grip + "[" + ink("white", "====>"), right = ink("white", "\\<====") + "]" + grip + "o</gray>";
    return [0, 1, 2, 4, 6, 7, 5, 4, 5, 7, 5, 4, 3, 5, 7, 6, 4, 3].map(function (near, at) { return (at === 17 ? "2s | " : near === 7 ? "150ms | " : "") + " ".repeat(near) + left + (near === 7 ? ink("#ffe259", "\u2726") : " ".repeat(16 - 2 * near)) + right; }).join("\n");
  }
  function music(words) { // bars that rise and fall, each at a pace of its own, and are where they began after eight frames
    return frames(8, function (at) {
      for (var bar = 0, all = ""; bar < 10; bar++) all += "\u2581\u2582\u2583\u2585\u2586\u2587"[Math.round((Math.sin(Math.PI * 2 * (at * (1 + bar % 3) / 8 + bar * .37)) + 1) * 2.5)];
      return words + " <gradient:#7cf5ff:#ff5fa2>" + all + "</gradient>";
    });
  }
  function heartbeat() {
    var line = "_______/\\_".repeat(3);
    return frames(10, function (at) { return ink(at > 5 && at < 9 ? "#ffd0d8" : "#ff3b5c", "\u2764") + " " + ink("#ff5c7a", line.slice(at, at + 17) + "_"); });
  }
  function fuse() {
    return frames(11, function (at) { return at === 10 ? "<white>[<b>TNT</b>]</white>" : "<red>[<white><b>TNT</b></white>]</red>" + "~".repeat(9 - at) + ink(at % 2 ? "#ffe259" : "#ff7a18", "*"); });
  }
  function fireworks() { // each frame stands in the middle by itself
    return [["#fff3b0", "#ffc83d", "#ff7a18"], ["#d6f6ff", "#57c7ff", "#7b5cff"], ["#ffe0ef", "#ff7eb3", "#e0243a"]].map(function (c) {
      return [ink(c[0], "\u00b7"), ink(c[0], "*"), ink(c[0], "\u2726"), ink(c[1], "*") + " " + ink(c[0], "\u2726") + " " + ink(c[1], "*"), ink(c[2], "\u2605") + " " + ink(c[1], "*") + "  " + ink(c[1], "*") + " " + ink(c[2], "\u2605"),
        ink(c[2], "\u2605") + "  " + ink(c[1], "\u00b7") + "      " + ink(c[1], "\u00b7") + "  " + ink(c[2], "\u2605"), ink(c[2], "*") + "              " + ink(c[2], "*"), "200ms | " + ink(c[2], "\u00b7") + "                  " + ink(c[2], "\u00b7")].join("\n");
    }).join("\n");
  }
  function snake() { // grows with each thing it finds
    var ground = function (n) { return ink("#3d4552", "-".repeat(n)); }, food = [5, 10, 15];
    return frames(20, function (at) {
      var head = Math.min(15, at + 1), long = 2 + food.filter(function (one) { return one <= head; }).length, next = food.filter(function (one) { return one > head; })[0], tail = Math.max(0, head - long + 1);
      var body = ink(at > 14 && at % 2 ? "#d4fc79" : "#3ddc84", "\u25a0".repeat(head - tail)) + ink("#d4fc79", "\u25a0");
      return (at > 14 ? "300ms | " : "") + ground(tail) + body + (next ? ground(next - head - 1) + ink("#ff5555", "\u2666") + ground(15 - next) : ground(15 - head));
    });
  }
  function miner(words) { // a plain space and a bold one are together as wide as a block, 9 pixels
    function pick(at) { return " ".repeat(at) + (at ? "<b>" + " ".repeat(at) + "</b>" : "") + ink("#d9b98a", "\u26cf"); }
    var gem = ink("#5decf5", "\u2666");
    return frames(15, function (at) { var block = Math.floor(at / 3); return pick(block) + ink("#8d929b", "\u2588\u2593\u2592"[at % 3] + "\u2588".repeat(4 - block)) + gem; }) + "\n300ms | " + pick(5) + gem + "\n300ms | " + pick(5) + ink("white", "\u2666") + "\n2s | " + pick(5) + gem + " " + words;
  }

  return {
    welcome: {
      back: [[0, "in", .55], { show: "actionbar", "in": "typewriter", cursor: "_", "in-sound": TICK }],
      newcomer: [[1, "while", .3], { show: "title", "in": "gather", "in-sound": UP, "while": "shine", stay: "4s" }, { show: "subtitle", "in": "words", after: "700ms", stay: "3s" }],
      network: [[1, "in", .6], { show: "title", "in": "decode", "in-time": "1s", "while": "colors", colors: "#7cf5ff, #00b7ff, #3a6bff", stay: "4s", out: "scatter" }, { show: "subtitle", "in": "typewriter", after: "1s", stay: "2s", cursor: "_" }],
      friend: [[0, "while", .4], { show: "actionbar", "in": "fade", "while": "wave", stay: "4s" }],
      vip: [[0, "while", .2], { show: "bossbar", color: "yellow", "in": "sweep", "in-sound": UP, "while": "sparkle", colors: "#ffffff", stay: "6s", out: "sweep" }],
      guide: [[0, "in", .6], { show: "actionbar", "in": "words", stay: "2500ms" }],
      discord: [[0, "while", .3], { show: "actionbar", "in": "slide", from: "left", "while": "shine", stay: "4s" }],
      rules: [[0, "while", .1], { show: "subtitle", "in": "unfold", stay: "4s", out: "unfold" }]
    },
    event: {
      tournament: [[1, "while", .01], { show: "title", "in": "unfold", "in-time": "300ms", "while": "shine", stay: "4s" }, { show: "subtitle", "in": "words", "in-time": "1s", after: "800ms", stay: "2500ms" }],
      boss: [[1, "while", .1], { show: "title", "in": "fade", "in-time": "800ms", "in-sound": "entity.ender_dragon.growl", "while": "glitch", stay: "4s", out: "scatter" }, { show: "subtitle", "in": "words", after: "1200ms", stay: "3s" }],
      bonus: [[0, "while", .06], { show: "bossbar", color: "green", "in": "sweep", "while": "shine", stay: "10s", out: "none" }],
      season: [[1, "in", .6], { show: "title", "in": "unfold", "while": "colors", colors: "#ffd36e, #ff7eb3, #7b5cff", stay: "4s", out: "unfold" }, { show: "subtitle", "in": "typewriter", after: "600ms", stay: "2500ms" }],
      treasure: [[0, "in", .6], { show: "subtitle", "in": "decode", stay: "4s" }, { show: "actionbar", "in": "typewriter", after: "2s", stay: "3s" }],
      party: [[1, "while", .1], { show: "title", "in": "scatter", "while": "lights", colors: "#5fd4ff", stay: "4s", out: "scatter" }, { show: "subtitle", text: "<#ffe259>\u266a  \u266a  \u266a</#ffe259>", "in": "fade", "while": "wave", after: "400ms", stay: "4s" }],
      market: [[0, "while", .1], { show: "bossbar", color: "purple", "in": "slide", stay: "3s", out: "slide" }],
      winner: [[1, "while", .1], { show: "title", "in": "unfold", "in-sound": BELL, "while": "lights", stay: "4s" }, { show: "subtitle", text: "<yellow>%player_name%</yellow>", "in": "gather", "in-sound": UP, after: "700ms", stay: "3s" }],
      begun: [[0, "while", .6], { show: "actionbar", "in": "gather", "in-sound": BELL, "while": "pulse", stay: "4s" }]
    },
    count: {
      start: [[0, "while", .35], { show: "bossbar", color: "yellow", overlay: "notched_10", "in": "none", stay: "10s", "count-sound": HIGH, out: "none" }],
      three: [[0, "while", .02], { show: "title", text: "<yellow><b><count></b></yellow>", "in": "none", "while": "pulse", cycle: "1s", stay: "3s", "count-sound": HIGH, out: "scatter" }],
      restart: [[2, "while", .3, 0], { show: "title", "in": "fade", "while": "pulse", stay: "5s" }, { show: "subtitle", "in": "fade", stay: "5s" },
        { show: "bossbar", color: "red", "in": "none", stay: "30s", "count-sound": LOW, out: "none" }],
      teleport: [[0, "while", .45], { show: "actionbar", "in": "none", stay: "5s", "count-sound": TICK, out: "none" }],
      open: [[0, "while", .6], { show: "bossbar", color: "green", overlay: "notched_10", progress: "fill", "in": "none", stay: "30s", out: "none" }],
      match: [[1, "while", .3], { show: "title", "in": "gather", stay: "9s" }, { show: "subtitle", "in": "fade", stay: "10s", "count-sound": TICK, out: "none" }],
      map: [[0, "while", .3], { show: "bossbar", color: "blue", overlay: "notched_6", "in": "none", "while": "shine", stay: "1m", out: "none" }],
      hour: [[0, "while", .25], { show: "bossbar", color: "purple", "in": "none", stay: "1h", out: "none" }],
      last: [[0, "while", .2], { show: "actionbar", text: "<gray>\u231b</gray> <white><count></white>", "in": "none", stay: "1m", out: "none" }]
    },
    news: {
      tips: [[0, "in", .5], { show: "actionbar", "in": "words", stay: "2500ms" }],
      ticker: [[0, "in", .9], { show: "bossbar", color: "blue", "in": "slide", stay: "0s", out: "slide" }],
      update: [[1, "in", .7], { show: "title", "in": "sweep", "while": "shine", stay: "4s", out: "sweep" }, { show: "subtitle", "in": "typewriter", after: "900ms", stay: "2500ms", cursor: "_", "in-sound": TICK }],
      online: [[0, "while", .3], { show: "actionbar", "in": "sweep", stay: "5s" }],
      fact: [[0, "while", .3], { show: "actionbar", "in": "scatter", stay: "2500ms", out: "scatter" }],
      vote: [[0, "while", .1], { show: "actionbar", "in": "sweep", "while": "shine", stay: "5s" }],
      video: [[0, "while", .1], { show: "actionbar", "in": "slide", "in-sound": BELL, stay: "4s" }],
      sale: [[0, "while", .1], { show: "bossbar", color: "pink", "in": "words", "while": "lights", colors: "#ffd36e", stay: "8s", out: "none" }],
      kind: [[0, "while", .4], { show: "actionbar", "in": "fade", "while": "wave", stay: "5s" }]
    },
    reward: {
      rank: [[1, "while", .3], { show: "title", "in": "gather", "in-sound": UP, "while": "sparkle", stay: "3500ms" }, { show: "subtitle", "in": "fade", after: "600ms", stay: "3s" }],
      thanks: [[0, "in", .5], { show: "actionbar", "in": "sweep", "in-sound": GOT, "while": "wave", stay: "4s", out: "sweep" }],
      level: [[0, "while", .55], { show: "actionbar", "in": "none", "while": "fill", colors: "#7dff6b", stay: "2500ms" }],
      jackpot: [[1, "while", .15], { show: "title", drawn: reels, speed: "100ms" }, { show: "subtitle", "in": "scatter", "in-sound": GOT, "while": "colors", colors: "#fff3b0, #ffc83d, #ff7a18", after: "1500ms", stay: "2s", out: "none" }],
      daily: [[1, "while", .1], { show: "title", "in": "unfold", "while": "sparkle", stay: "3500ms" }, { show: "subtitle", "in": "typewriter", "in-sound": GOT, after: "700ms", stay: "2500ms" }],
      coins: [[0, "frame", 13], { show: "actionbar", drawn: coins, speed: "100ms" }],
      badge: [[0, "while", .12], { show: "actionbar", "in": "sweep", "in-sound": "ui.toast.challenge_complete", "while": "shine", stay: "5s" }],
      key: [[0, "while", .3], { show: "actionbar", "in": "gather", "in-sound": BELL, "while": "colors", colors: "#ff9ff3, #f368e0, #7d5fff", stay: "4s" }],
      streak: [[0, "while", .3], { show: "actionbar", "in": "scatter", "while": "colors", colors: "#ffe259, #ff7a18, #e0243a", stay: "4s", out: "scatter" }]
    },
    warn: {
      password: [[1, "while", .1], { show: "title", "in": "none", "while": "blink", colors: "#ffffff", cycle: "1s", stay: "4s" }, { show: "subtitle", "in": "fade", stay: "3500ms" }],
      storm: [[1, "while", .1], { show: "title", "in": "fade", "in-time": "400ms", "in-sound": "entity.lightning_bolt.thunder", "while": "glitch", stay: "4s" }, { show: "subtitle", "in": "words", after: "800ms", stay: "3s" }],
      stopped: [[0, "while", .4], { show: "actionbar", "in": "fade", stay: "6s" }],
      maintenance: [[0, "while", .1], { show: "bossbar", color: "yellow", overlay: "notched_20", "in": "none", "while": "lights", colors: "#8a7420", stay: "15s", out: "none" }],
      idle: [[1, "while", .3], { show: "title", "in": "fade", "while": "pulse", stay: "9s" }, { show: "subtitle", "in": "fade", stay: "10s", "count-sound": LOW, out: "none" }],
      reminder: [[1, "while", .1], { show: "title", "in": "fade", "in-sound": LOW, "while": "pulse", cycle: "1s", stay: "4s" }, { show: "subtitle", "in": "fade", after: "600ms", stay: "3500ms" }],
      queue: [[0, "frame", 3], { show: "actionbar", drawn: queue, speed: "400ms", times: "5" }]
    },
    travel: {
      lobby: [[0, "while", .55], { show: "actionbar", "in": "fade", "while": "fill", stay: "5s" }],
      arrive: [[1, "while", .1], { show: "title", text: "<aqua><b>%server_name%</b></aqua>", "in": "unfold", stay: "3s" }, { show: "subtitle", "in": "fade", after: "400ms", stay: "2500ms" }],
      portal: [[1, "in", .6], { show: "title", "in": "decode", "in-time": "1200ms", "while": "glitch", stay: "3500ms", out: "decode", "out-time": "700ms" }, { show: "subtitle", "in": "typewriter", after: "1200ms", stay: "2s", cursor: "_", "in-sound": TICK }],
      connecting: [[0, "frame", 1], { show: "actionbar", drawn: connecting, speed: "200ms", times: "5" }],
      loading: [[0, "frame", 6], { show: "actionbar", drawn: loading, speed: "250ms" }],
      train: [[0, "in", .55], { show: "actionbar", "in": "slide", "in-time": "1500ms", stay: "2s", out: "slide", "out-time": "1500ms", track: "dots" }],
      plane: [[0, "in", .55], { show: "actionbar", "in": "slide", "in-time": "1500ms", from: "left", track: "dots", stay: "1500ms", out: "slide", "out-time": "1500ms" }],
      arrows: [[0, "while", .1], { show: "actionbar", "in": "unfold", "while": "lights", colors: "#1f7a3a", cycle: "600ms", stay: "4s" }]
    },
    holiday: {
      newyear: [[0, "end", .5], { show: "title", text: "<gold><b><count></b></gold>", "in": "none", "while": "colors", colors: "#fff3b0, #ffc83d, #ff7a18", stay: "10s", "count-sound": BELL, out: "scatter" }],
      tet: [[1, "while", .1], { show: "title", "in": "unfold", "while": "shine", colors: "#ffd83d", stay: "4s" }, { show: "subtitle", "in": "fade", "while": "sparkle", after: "700ms", stay: "3500ms" }],
      christmas: [[1, "while", .1], { show: "title", "in": "scatter", "in-sound": BELL, "while": "lights", colors: "#3ddc84", stay: "5s" }, { show: "subtitle", "in": "fade", "while": "wave", after: "600ms", stay: "4s" }],
      snow: [400, { show: "title", drawn: snow(0), speed: "250ms", times: "3" }, { show: "subtitle", drawn: snow(1), speed: "250ms", times: "3" },
        { show: "actionbar", drawn: snow(2), speed: "250ms", times: "3" }],
      halloween: [[1, "while", .1], { show: "title", "in": "scatter", "in-time": "1200ms", "while": "glitch", stay: "4s", out: "scatter" }, { show: "subtitle", "in": "decode", after: "1200ms", stay: "2500ms", out: "decode" }],
      valentine: [[0, "while", .02], { show: "subtitle", "in": "gather", "while": "pulse", cycle: "1s", stay: "5s" }],
      birthday: [[1, "while", .1], { show: "title", "in": "scatter", "in-sound": GOT, "while": "colors", stay: "5s", out: "scatter" }, { show: "subtitle", "in": "words", after: "900ms", stay: "4s" }],
      moon: [[0, "while", .4], { show: "subtitle", "in": "fade", "in-time": "1s", "while": "wave", cycle: "2500ms", stay: "5s" }]
    },
    fun: {
      creeper: [[0, "in", .95], { show: "subtitle", text: "<#4be04b>Ssssssss\u2026</#4be04b>", "in": "sweep", "in-time": "1500ms", "in-sound": "entity.creeper.primed", stay: "0s", out: "none" }, { show: "title", "in": "fade", "in-time": "50ms", "in-sound": BANG, "while": "glitch", after: "1500ms", stay: "1500ms", out: "scatter" }],
      tnt: [[0, "frame", 4], { show: "subtitle", drawn: fuse, speed: "150ms" }, { show: "title", "in": "fade", "in-time": "50ms", "in-sound": BANG, "while": "glitch", after: "1650ms", stay: "1500ms", out: "scatter" }],
      fireworks: [[1, "while", .28], { show: "title", drawn: fireworks, speed: "100ms", still: "false" }, { show: "subtitle", "in": "sweep", "in-sound": "entity.firework_rocket.launch", "while": "sparkle", colors: "#ffc83d", stay: "2s", out: "none" }],
      music: [[0, "frame", 2], { show: "actionbar", drawn: music, speed: "150ms", times: "4" }],
      heartbeat: [[0, "frame", 7], { show: "actionbar", drawn: heartbeat, speed: "100ms", times: "4" }],
      rainbow: [[0, "while", .2], { show: "actionbar", "in": "gather", "while": "colors", stay: "5s", out: "gather" }],
      hacker: [[1, "in", .8], { show: "title", "in": "decode", "in-time": "1500ms", "while": "glitch", stay: "3s", out: "decode" }, { show: "subtitle", "in": "typewriter", stay: "2500ms", cursor: "_", "in-sound": TICK }],
      cat: [[0, "frame", 11], { show: "actionbar", drawn: cat, speed: "150ms" }],
      fish: [[0, "in", .95], { show: "actionbar", text: "<#57c7ff>>\\<></#57c7ff>   <#ffb46b>>\\<(((\u00b0></#ffb46b>   <#ffe259>>\\<></#ffe259>  <#ff7eb3>>\\<></#ff7eb3>", "in": "slide", from: "left", stay: "0s", out: "slide" }],
      swords: [[0, "frame", 5], { show: "subtitle", drawn: swords, speed: "100ms" }, { show: "title", "in": "scatter", "in-time": "300ms", "in-sound": "entity.player.attack.sweep", "while": "shine", after: "1500ms", stay: "2s", out: "none" }],
      snake: [[0, "frame", 7], { show: "actionbar", drawn: snake, speed: "150ms" }],
      miner: [[0, "frame", 7], { show: "actionbar", drawn: miner, speed: "150ms" }]
    }
  };
})();

// Which example such frames are from, and the words in them: { made, words }, or null once somebody has drawn in them.
function animDrawnFrom(frames) {
  var found = null;
  animExamples().some(function (one) {
    return one.made.some(function (made) {
      var parts = made.draw ? made.draw("\ue000").split("\ue000") : [], from = parts.length && frames.indexOf(parts[0]) === 0 ? parts[0].length : -1, to = from < 0 ? -1 : frames.indexOf(parts[1], from), words = frames.slice(from, to);
      if (to < 0 || made.draw(words) !== frames) return false;
      found = { made: made, words: words };
      return true;
    });
  });
  return found;
}
// All of them in the language of the page: [{ id, group, name, seen, lines, made }]. made: for a line that was drawn around some
// words, what they are and how to draw it around others.
function animExamples() {
  if (animExamples.locale === I18N.locale) return animExamples.all;
  var all = [];
  Object.keys(ANIM_EXAMPLES).forEach(function (group) {
    Object.keys(ANIM_EXAMPLES[group]).forEach(function (id) {
      var one = { id: id, group: group, name: t("animation." + id + ".name"), seen: ANIM_EXAMPLES[group][id][0], made: [] };
      one.lines = ANIM_EXAMPLES[group][id].slice(1).map(function (line, at) {
        var v = Object.assign({}, line), words = line.text || (line.drawn && !line.drawn.length ? "" : t("animation." + id + ".t" + (at + 1)));
        delete v.drawn;
        if (line.drawn) { v.frames = line.drawn(words); one.made[at] = line.drawn.length ? { words: words, draw: line.drawn } : { words: "" }; } else v.text = words;
        if (/<count>|<bar>/.test(v.text || "") && I18N.bundles[DEFAULT_LOCALE]["animation." + id + ".end"]) v.end = t("animation." + id + ".end");
        return v;
      });
      all.push(one);
    });
  });
  animExamples.locale = I18N.locale; animExamples.all = all;
  return all;
}
