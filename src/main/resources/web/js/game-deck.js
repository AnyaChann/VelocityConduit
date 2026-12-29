"use strict";

// The game's screen with its controls: play and pause, the moment on screen, what stands behind it and whether it makes a
// sound. The animation creator (animation-maker.js) and Show me (show.js) are both built around one.

// Sounds that stand in for the game's: made here, note by note, so nothing of the game is in the page. Silent until somebody
// asks for them.
var GameSound = (function () {
  var box = null, on = false;
  // [wave, Hz, seconds, how loud] one after another; "noise" is a tick
  var NOTES = {
    "block.note_block.hat": [["noise", 6000, .03, .5]], "ui.button.click": [["noise", 1800, .04, .8]], "block.note_block.pling": [["triangle", 740, .5, .5]],
    "block.note_block.bell": [["sine", 1480, .8, .4], ["sine", 2960, .4, .12]], "block.note_block.bass": [["triangle", 92, .35, .9]], "block.note_block.harp": [["triangle", 370, .45, .5]],
    "block.note_block.bit": [["square", 370, .18, .16]], "entity.experience_orb.pickup": [["sine", 1244, .07, .35], ["sine", 1865, .12, .3, .05]],
    "entity.player.levelup": [["triangle", 523, .16, .4], ["triangle", 659, .16, .4, .1], ["triangle", 784, .16, .4, .2], ["triangle", 1047, .5, .4, .3]],
    "ui.toast.challenge_complete": [["triangle", 392, .22, .4], ["triangle", 523, .22, .4, .16], ["triangle", 659, .22, .4, .32], ["triangle", 784, .9, .45, .48], ["sine", 1568, .9, .12, .48]],
    "entity.player.attack.sweep": [["noise", 1300, .18, .9]], "entity.firework_rocket.launch": [["noise", 900, .5, .5], ["sine", 1100, .35, .1, .05]],
    "entity.creeper.primed": [["noise", 4200, 1.2, .5]], "entity.generic.explode": [["noise", 110, 1.1, 2.4], ["sine", 46, .7, 1]],
    "entity.lightning_bolt.thunder": [["noise", 150, 2.2, 2.2], ["sine", 40, 1.4, .8, .1]], "entity.ender_dragon.growl": [["sawtooth", 58, 1.3, .5], ["sawtooth", 61, 1.3, .4], ["noise", 260, 1.2, .8]]
  };
  function sound(id, pitch, volume) {
    var Audio = window.AudioContext || window.webkitAudioContext;
    if (!on || !Audio) return;
    box = box || new Audio();
    if (box.state === "suspended") box.resume();
    (NOTES[String(id).replace(/^minecraft:/, "")] || [["triangle", 520, .12, .4]]).forEach(function (note) {
      var begin = box.currentTime + (note[4] || 0), loud = box.createGain(), source;
      if (note[0] === "noise") {
        var length = Math.ceil(box.sampleRate * note[2]), buffer = box.createBuffer(1, length, box.sampleRate), wave = buffer.getChannelData(0), filter = box.createBiquadFilter();
        for (var at = 0; at < length; at++) wave[at] = (Math.random() * 2 - 1) * (1 - at / length);
        source = box.createBufferSource(); source.buffer = buffer;
        filter.type = "bandpass"; filter.frequency.value = note[1] * (pitch || 1);
        source.connect(filter); filter.connect(loud);
      } else {
        source = box.createOscillator(); source.type = note[0]; source.frequency.value = note[1] * (pitch || 1);
        source.connect(loud);
      }
      loud.gain.setValueAtTime(.35 * note[3] * Math.min(1, volume === undefined ? 1 : volume), begin);
      loud.gain.exponentialRampToValueAtTime(.0001, begin + note[2]);
      loud.connect(box.destination);
      source.start(begin); source.stop(begin + note[2]);
    });
  }
  return { play: sound, on: function (set) { if (set !== undefined) on = set; return on; } };
})();

// how: { id: in front of its controls' ids, name: of the file it is saved as, lasts(): how long it is, at(time): the scene, sounds(): [[when, which, how high, how loud]],
//        pressed(place): somebody pressed a text on the screen (true when that was all they wanted), moved(time): it shows
//        another moment, again: it begins anew after its end }
function gameDeck(how) {
  var LIGHTS = ["evening", "day", "night"], REST = 900; // between two times
  var game = null, clock = 0, last = 0, playing = false, drawing = 0, waiting = 0, begin = 0, still = null, scene = {}, sounds = [];
  var screen = el("div", { class: "anim-screen" });
  var play = el("button", { type: "button", id: how.id + "-play", class: "link icon-btn", onclick: function () { if (playing) pause(); else go(clock >= how.lasts() ? 0 : clock); } });
  var where = el("span"), unit = el("span", { class: "anim-unit", text: " " + t("ui.animation.seconds", { n: "" }).trim() }), clocked = el("span", { class: "anim-where" }, [where, unit]);
  var bar = el("input", { type: "range", id: how.id + "-at", class: "anim-range", min: "0", step: String(ANIM_TICK), "aria-label": t("ui.screen.at") });
  var light = el("button", { type: "button", id: how.id + "-light", class: "link icon-btn", onclick: function () { GameScreen.light(LIGHTS[(LIGHTS.indexOf(GameScreen.light()) + 1) % 3]); tools(); draw(); } });
  var loud = el("button", { type: "button", id: how.id + "-sound", class: "link icon-btn", onclick: function () { GameSound.on(!GameSound.on()); tools(); } });
  var keep = el("button", { type: "button", id: how.id + "-gif", class: "link icon-btn", onclick: save }), saving = false;
  var time = el("div", { class: "anim-time" }, [el("div", { class: "anim-time-head" }, [play, clocked]), el("div", { class: "anim-ruler" }, [bar])]), tools_ = el("div", { class: "anim-time-tools" }, [loud, light, keep]);
  if (!how.corner) time.appendChild(tools_);
  bar.addEventListener("input", function () { pause(); clock = Number(bar.value); draw(); });
  bar.addEventListener("keydown", function (event) { if (event.key === " ") { event.preventDefault(); play.click(); } });
  screen.addEventListener("click", function (event) {
    var box = game.canvas.getBoundingClientRect(), place = GameScreen.at(scene, (event.clientX - box.left) / box.width * GameScreen.W, (event.clientY - box.top) / box.height * GameScreen.H);
    if (place && how.pressed && how.pressed(place)) return;
    play.click(); play.focus({ preventScroll: true }); // so that the space bar goes on with it
  });
  screen.addEventListener("pointermove", function (event) {
    if (!how.pressed || event.pointerType !== "mouse") return;
    var box = game.canvas.getBoundingClientRect();
    screen.classList.toggle("on-text", !!GameScreen.at(scene, (event.clientX - box.left) / box.width * GameScreen.W, (event.clientY - box.top) / box.height * GameScreen.H));
  });

  // A frame around the text that is edited, with its name: while the time stands still, and around the one under the mouse.
  var frame = how.framed ? el("div", { class: "anim-frame-box", "aria-hidden": "true" }, [el("span")]) : null, hot = null, flash = 0;
  if (frame) {
    screen.addEventListener("pointermove", function (event) { var box = game.canvas.getBoundingClientRect(), place = event.pointerType === "mouse" ? GameScreen.at(scene, (event.clientX - box.left) / box.width * GameScreen.W, (event.clientY - box.top) / box.height * GameScreen.H) : null; if (place !== hot) { hot = place; around(); } });
    screen.addEventListener("pointerleave", function () { hot = null; around(); });
  }
  function around() {
    if (!frame) return;
    var mine = how.framed(), place = mine && !still ? hot || (!playing || flash ? mine : null) : null, at = place && GameScreen.box(scene, place);
    frame.hidden = !at;
    if (!at) return;
    [["left", at[0] / GameScreen.W], ["top", at[1] / GameScreen.H], ["width", at[2] / GameScreen.W], ["height", at[3] / GameScreen.H]].forEach(function (one) { frame.style[one[0]] = one[1] * 100 + "%"; });
    frame.classList.toggle("is-other", place !== mine);
    frame.firstChild.textContent = animPlaceName(place);
  }

  function label(button, icon, words, on) {
    button.textContent = ""; button.appendChild(explorerActionIcon(icon));
    button.title = words; button.setAttribute("aria-label", words);
    if (on !== undefined) button.setAttribute("aria-pressed", String(on));
  }
  function tools() {
    var now = GameScreen.light();
    label(light, now, t("ui.screen.light." + now));
    label(loud, GameSound.on() ? "sound" : "silent", t("ui.screen.sound"), GameSound.on());
    loud.hidden = !how.sounds().length;
  }
  function save() { // pressed again while it works: it stops
    if (saving) { saving = false; return; }
    var all = how.lasts();
    saving = true;
    keep.setAttribute("aria-busy", "true");
    gameGif(all, how.at, function (part) { if (saving) { keep.textContent = Math.round(part * 100) + "%"; keep.title = t("ui.screen.gifBusy"); } return saving && screen.isConnected; }).then(function (file) {
      if (!file) return;
      var url = URL.createObjectURL(file), link = el("a", { href: url, download: how.name + ".gif" });
      document.body.appendChild(link); link.click(); link.remove();
      setTimeout(function () { URL.revokeObjectURL(url); }, 10000);
      if (all > GIF_LONGEST) toast(t("ui.screen.gifLong"), "info");
    }).catch(fail).then(function () { saving = false; keep.removeAttribute("aria-busy"); label(keep, "picture", t("ui.screen.gif")); });
  }
  function draw() {
    var all = how.lasts();
    scene = how.at(clock);
    if (how.under && !playing && !still) scene.under = how.under(clock);
    game.draw(scene);
    around();
    if (still) return; // something else is tried out: the time stays where it was
    bar.value = String(Math.min(clock, all));
    var share = all ? Math.min(100, clock / all * 100) : 0;
    bar.style.setProperty("--done", share + "%");
    time.style.setProperty("--at", share.toFixed(2));
    unit.hidden = all >= 60000; // 0:04 / 1:30
    where.textContent = [Math.floor(Math.min(clock, all) / 100) * 100, Math.round(all / 100) * 100].map(function (ms) { return all >= 60000 ? animClock(Math.floor(ms / 1000), all / 1000) : formatNumber(ms / 1000); }).join(" / ");
    if (how.moved) how.moved(clock);
  }
  function hear(from, to) { sounds.forEach(function (one) { if (one[0] >= from && one[0] < to) GameSound.play(one[1], one[2], one[3]); }); }
  function tick(now) {
    if (!playing) return;
    var before = clock;
    if (last) clock += Math.min(100, now - last);
    else hear(clock, clock + 1);
    last = now;
    hear(before + (before === clock ? 1 : 0), clock);
    if (clock > how.lasts() + (how.again ? REST : 0)) {
      if (!how.again) { clock = how.lasts(); pause(); draw(); return; }
      clock = begin; last = 0;
    }
    draw();
    drawing = requestAnimationFrame(tick);
  }
  function show() { label(play, playing ? "pause" : "play", playing ? t("ui.screen.pause") : t("ui.screen.play")); }
  function pause() { clearTimeout(waiting); cancelAnimationFrame(drawing); playing = false; show(); around(); }
  function go(from) {
    clearTimeout(waiting); cancelAnimationFrame(drawing);
    clock = from; last = 0; playing = true;
    show(); draw();
    drawing = requestAnimationFrame(tick);
  }
  return {
    node: el("div", { class: "anim-stage" }, how.corner ? [screen, tools_] : [screen, time]), time: time, ruler: time.children[1], toggle: function () { play.click(); },
    start: function (words) { game = GameScreen.mount(screen, words); if (frame) screen.appendChild(frame); label(keep, "picture", t("ui.screen.gif")); tools(); show(); draw(); },
    stop: function () { saving = false; pause(); game.stop(); },
    play: go, pause: pause, playing: function () { return playing; }, clock: function () { return clock; },
    frame: function (place) { hot = place; around(); },
    flash: function () { clearTimeout(flash); flash = setTimeout(function () { flash = 0; around(); }, 1400); around(); },
    seek: function (to) { pause(); clock = to; draw(); },
    // Stands still at a moment while somebody types, and plays again once they stop.
    hold: function (at) { var was = playing || waiting; pause(); clock = at; draw(); waiting = was ? setTimeout(function () { waiting = 0; go(0); }, 1100) : 0; },
    // What is shown has changed.
    refresh: function () { sounds = how.sounds(); bar.max = String(how.lasts()); clock = Math.min(clock, how.lasts()); tools(); draw(); },
    // Tries something out from a moment of it, and goes back to what was there.
    peek: function (from) {
      if (!still) still = { clock: clock, playing: playing || !!waiting };
      begin = from; sounds = []; go(from);
    },
    unpeek: function (from) {
      if (!still) return;
      var was = still;
      still = null; begin = 0; sounds = how.sounds();
      if (from === undefined && !was.playing) { pause(); clock = was.clock; draw(); } else go(from === undefined ? was.clock : from);
    }
  };
}
