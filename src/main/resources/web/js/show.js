"use strict";

// ---- Show me --------------------------------------------------------------------------------------------------------------
// Plays what can be seen of a definition: on a game screen that is drawn here, whoever is online or not, and in the game for
// one player (POST /api/<kind>/<name>/show). The server decides what is played and what is left out; the page draws its steps.
var showPanel = null, showAsked = false, showReady = 0; // showReady: when the server takes the next one (ShowMe.PAUSE)
var SHOW_LONGEST = 60000; // a preview ends an animation after a minute (ShowPlan.MAX_PLAYED)
var SHOW_MARKS = 40; // of more steps than this none has a mark of its own on the bar

// One list for a few people and for thousands: the first ones, how many more there are, and a field to type in. It draws a
// handful of rows whatever the number and keeps its height, so nothing moves under the pointer while someone types.
function showPeople(anchor, people, then) {
  if (popover && popover.anchor === anchor) { popover.close(true); return; }
  var narrow = !window.matchMedia("(min-width: 821px)").matches;
  var box = anchor.getBoundingClientRect(), row = narrow ? 42 : 34;
  var room = Math.max(window.innerHeight - box.bottom, box.top) - 200; // the panel's other lines and its margins
  var few = Math.max(3, Math.min(narrow ? 5 : 8, Math.floor(room / row))), long = people.length > few;
  var find = el("input", { type: "search", id: "show-find", placeholder: t("ui.show.find"), "aria-label": t("ui.show.find"), autocomplete: "off", maxlength: "40" });
  var list = el("div", { class: "show-people" + (long ? " is-long" : "") }), rest = el("p", { class: "show-rest", role: "status" });
  var last = state.showTo;
  function draw() {
    var typed = foldText(find.value.trim()), first = [], starts = [], holds = [];
    people.forEach(function (one) {
      if (!typed && one.name === last) { first.push(one); return; }
      var at = foldText(one.name).indexOf(typed);
      if (at === 0) starts.push(one); else if (at > 0) holds.push(one);
    });
    var found = first.concat(starts, holds);
    list.textContent = "";
    found.slice(0, few).forEach(function (one) {
      list.appendChild(el("button", { type: "button", class: "show-person" + (one.name === last ? " is-on" : ""), title: one.name, onclick: function () { popover.close(true); then(one.name); } },
        [el("span", { text: one.name }), one.server ? el("span", { class: "show-side", text: one.server }) : null]));
    });
    rest.textContent = !found.length ? t("ui.show.noneFound") : found.length > few ? t("ui.show.more", { count: formatNumber(found.length - few) }) : "";
  }
  function step(event) {
    var stops = Array.prototype.slice.call(list.children), at = stops.indexOf(document.activeElement);
    if (event.key === "Enter" && event.target === find) { event.preventDefault(); if (stops[0]) stops[0].click(); return; }
    if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
    event.preventDefault();
    var to = at + (event.key === "ArrowDown" ? 1 : -1);
    (to < 0 ? (long ? find : stops[0]) : stops[Math.min(to, stops.length - 1)] || find).focus({ preventScroll: true });
  }
  find.addEventListener("input", draw);
  find.addEventListener("keydown", step);
  list.addEventListener("keydown", step);
  list.style.setProperty("--show-few", few);
  draw();
  openPopover(anchor, t("ui.show.who"), [el("strong", { text: t("ui.show.who") }), el("p", { text: t("ui.show.whoHint") }), long ? find : null, list, long ? rest : null]);
  // on a phone the keyboard would cover the list: it opens when the field is touched
  (long && !narrow ? find : list.children[0]).focus({ preventScroll: true });
}

// What runs for the server list alone has nothing that a player in the game could see.
function hasShow(events) { return !events || !events.length || events.some(function (event) { return event !== "server_list"; }); }
function showButton(id, look, press) {
  return withIcon(el("button", { type: "button", id: id, class: look, title: t("ui.show.title"), "aria-label": t("ui.show.button"), text: t("ui.show.button"), onclick: press }), "play");
}

// What was typed a moment ago is part of the draft before the draft is shown (as Save does it).
function showSettled() {
  flushDraftWrites();
  return new Promise(function (resolve) { setTimeout(resolve, 0); }).then(function () { return guardedQueue; });
}

function closeShow() { if (showPanel) showPanel.close(); }

// ---- what stands on the screen at each moment ------------------------------------------------------------------------------
// Worked out from the steps alone, so any moment can be asked for and the bar under the screen can be pulled. Whose place is
// whose is as in the plugin (animation/Animations.java): a title and its subtitle are one place, and what comes later has it.
function screenPlay(steps) {
  var now = 0, last = 0, seen = [], sounds = [], begins = [], looks = [], longer = [], together = [], still = null;
  // draw(scene, time since it began, whether it is still there)
  function add(lasts, draw) { seen.push({ from: now, lasts: lasts, draw: draw }); last = Math.max(last, now + lasts); }
  function row(text) { var letters = animCells(text); return { letters: letters, width: GameScreen.length(letters), plain: true }; }
  function number(value, usual) { return value === undefined || value === "" ? usual : Number(value); }
  function chat(f) {
    var lines = [].concat.apply([], mcParseLines(animFill(f.message)).map(function (parts) { // the game moves the rest of a long line in by a space
      return GameScreen.wrap(animLetters(parts), 320).map(function (line, at) { return at ? GameScreen.put(line, 4) : line; });
    }));
    add(4000, function (scene, time) { // it can be read for ten seconds, but nobody waits here until it is gone
      var fresh = Math.min(1, (10000 - time) / 1000);
      if (fresh > 0) lines.forEach(function (line) { scene.chat.unshift({ letters: line, alpha: fresh * fresh }); });
    });
  }
  function open(f, step) { // a window: one takes the place of the other. In the game it stays until somebody closes it
    var draw = step.type === "menu" ? gwMenu(screenFrom("menu", step)) : step.type === "dialog" ? gwOpenDialog(screenFrom("dialog", step)) : gwBook(screenText(f.text));
    add(Math.max(4000, step.shown), function (scene) { scene.over = draw; });
  }
  var does = {
    delay: function (f, step) { now += step.wait; last = Math.max(last, now); },
    message: chat,
    broadcast: chat,
    actionbar: function (f, step) {
      var bar = row(f.message);
      add(step.shown, function (scene, time, there) { scene.actionbar = there ? Object.assign({ alpha: Math.min(1, (step.shown - time) / 1000) }, bar) : null; });
    },
    title: function (f, step, at) {
      var rise = number(f["fade-in"], 10) * ANIM_TICK, fade = number(f["fade-out"], 20) * ANIM_TICK, big = row(f.title), small = row(f.subtitle);
      looks[at] += rise;
      add(step.shown, function (scene, time, there) {
        var alpha = time < rise ? time / rise : Math.min(1, (step.shown - time) / fade);
        scene.title = there ? Object.assign({ alpha: alpha }, big) : null;
        scene.subtitle = there ? Object.assign({ alpha: alpha }, small) : null;
      });
    },
    clear_title: function () { add(0, function (scene) { scene.title = scene.subtitle = null; }); },
    clear_chat: function () { add(0, function (scene) { scene.chat = []; }); },
    clear_bossbar: function () { add(0, function (scene) { scene.bars = []; }); },
    sound: function (f) { sounds.push([now, f.sound, number(f.pitch, 1), number(f.volume, 1)]); },
    bossbar: function (f, step) {
      var bar = Object.assign({ color: animWord(f.color) || "white", overlay: animWord(f.overlay), progress: number(f.progress, 1) }, row(f.message));
      add(step.shown, function (scene, time, there) { if (there) scene.bars.push(bar); });
    },
    menu: open, dialog: open, book: open,
    close_menu: function () { add(0, function (scene) { scene.over = null; }); },
    sidebar: function (f, step) { // it stays until something takes it away, or its time is over
      var bar = screenFrom("sidebar", step), least = Math.max(4000, step.shown);
      add(least, function (scene, time, there) { scene.side = there || !step.shown ? function (pen) { gwSidebar(pen, bar); } : null; });
    },
    clear_sidebar: function () { add(0, function (scene) { scene.side = null; }); },
    animation: function (f, step, at) {
      together.push(at);
      if (step.joins) return; // the last one of those that play together starts them all
      var group = together.splice(0), play = animScene(group.map(function (one) { return steps[one].fields; })), lasts = Math.min(SHOW_LONGEST, play.lasts);
      play.lines.forEach(function (line, place) {
        begins[group[place]] = now + line.from;
        looks[group[place]] = now + Math.min(lasts, line.from + (line.own || !line.parts.length ? 0 : line.parts[0].ends[0]));
        if (line.from + line.lasts > SHOW_LONGEST) longer[group[place]] = line.lasts;
      });
      if (!play.lines.some(function (line) { return !line.empty; })) return; // the plugin does not begin one without a text
      if (still === null) still = now + Math.min(lasts, animWhole(play));
      function comes(big) { // when the first line of these places begins
        return play.lines.reduce(function (first, line) { return line.s.show !== "bossbar" && ANIM_PLACES[line.s.show] > 1 === big ? Math.min(first, line.from) : first; }, Infinity);
      }
      var from = { title: comes(true), subtitle: comes(true), actionbar: comes(false) };
      add(lasts, function (scene, time, there) {
        var shown = there ? play.at(time) : { bars: [] };
        scene.bars = scene.bars.concat(shown.bars);
        ANIM_ONE.forEach(function (place) { // an animation that was there is gone at once, a plain text once the first line begins
          if (from[place] < Infinity && (time >= from[place] || !(scene[place] || {}).plain)) scene[place] = shown[place] || null;
        });
      });
      play.sounds().forEach(function (one) { if (one[0] < lasts) sounds.push([one[0] + now, one[1], one[2]]); });
      if (String(f.wait).toLowerCase() !== "false") now += lasts;
    }
  };
  steps.forEach(function (step, at) {
    begins[at] = looks[at] = now; longer[at] = step.really || 0;
    if (does[step.type]) does[step.type](step.fields || {}, step, at);
    if (still === null && seen.length) still = looks[at];
  });
  return {
    lasts: Math.max(last, 1000), sounds: sounds, still: still || 0, // still: where a screen that must not move stands, with the first thing that can be seen
    begins: begins, looks: looks, longer: longer, // of each step: when it begins, when it is best looked at, and how long it really is when that is cut here
    at: function (time) {
      var scene = { chat: [], bars: [] };
      seen.forEach(function (it) { if (time >= it.from) it.draw(scene, time - it.from, time < it.from + it.lasts); });
      return scene;
    }
  };
}

function showTurn(step) {
  if (!step.values) return step;
  var fields = {};
  Object.keys(step.fields).forEach(function (key) {
    fields[key] = String(step.fields[key]).replace(/%([a-z0-9_]+)%/gi, function (all, id) { return step.values[id] === undefined ? all : step.values[id]; });
  });
  return Object.assign({}, step, { fields: fields }); // what stands in a window of the repeat is filled in as an example
}

// ---- the dialog ------------------------------------------------------------------------------------------------------------
function showPath(kind, name) { return "/api/" + kind + "/" + encodeURIComponent(name) + "/show"; }

// kind, name: the definition; anchor: the button that was pressed; begun: called before the screen opens.
function showMe(kind, name, anchor, begun) {
  if (showAsked) return;
  showAsked = true;
  closeOpenList();
  showSettled().then(function () {
    return Promise.all([api("/api/show"), api(showPath(kind, name), { method: "POST", body: { part: "", simulate: true } }), loadReference().catch(function () { return null; })]);
  }).then(function (got) {
    if (!anchor.isConnected && (state.kind !== kind || state.selected !== name)) return; // something else was opened meanwhile
    if (begun) begun();
    openShow(kind, name, got[0], got[1]);
  }).catch(fail).then(function () { showAsked = false; });
}

// In the game, for one player. The server lets a moment pass between two of them; the page waits for it by itself, also when
// it does not know of the one before (another tab, a page that was loaded again). wanted(): false once nobody needs it.
function showInGame(kind, name, body, wanted, again) {
  return new Promise(function (resolve) { setTimeout(resolve, Math.max(0, showReady - nowMs())); }).then(function () {
    return wanted() ? api(showPath(kind, name), { method: "POST", body: body }) : null;
  }).then(function (got) {
    if (got && got.steps.length) showReady = nowMs() + 1100;
    return got;
  }, function (error) {
    if (!error || error.status !== 429 || again) throw error;
    showReady = nowMs() + 1100;
    return showInGame(kind, name, body, wanted, true);
  });
}

// who: GET /api/show; got: the steps, not yet played for anybody.
function openShow(kind, name, who, got) {
  var self = who.you, people = who.players, player = self || (people.some(function (one) { return one.name === state.showTo; }) ? state.showTo : "");
  var play = screenPlay([]), rows = [], order = [], list = null, reached = -1; // order: the steps by the time they begin; reached: how many of them have
  var taken = {}; // which branch to look at, by the place of its action
  var game = "", ask = 0, ends = 0, says = el("p", { class: "anim-hint", role: "status" }), keys = el("div", { class: "show-keys" }); // game: what is on for `player`
  closeShow();
  var ui = presetFrame("show-overlay", function () {
    ask++; clearTimeout(ends); window.removeEventListener("focus", look); deck.stop();
    ANIM_RUN = {};
    if (showPanel === mine) showPanel = null;
    var back = document.getElementById("definition-show"); // the page was drawn again behind it
    if (back && document.activeElement === document.body) back.focus({ preventScroll: true });
  });
  var mine = showPanel = { close: ui.close, kind: kind, name: name };
  ui.dialog.classList.add("anim-dialog", "show-dialog");
  ui.setTitle(t("ui.show.button"));
  ui.dialog.querySelector(".ps-title > div").appendChild(el("span", { class: "mono show-name", text: kind === "commands" ? "/" + name : name }));
  var deck = gameDeck({ id: "show", name: name, lasts: function () { return play.lasts; }, at: function (time) { return play.at(time); }, sounds: function () { return play.sounds; }, moved: moved });
  var side = el("div", { class: "anim-side anim-panel" });
  ui.setBody("anim-body", [deck.node, side]);
  ui.setFoot([]);

  function load(answer) {
    // what a repeat knows of its turn stands in the texts of that turn
    got = Object.assign({}, answer, { sent: answer.sent || answer.steps, steps: (answer.sent || answer.steps).map(showTurn) });
    ANIM_RUN = got.values;
    ANIM_SAMPLES.player_name = player || "Steve";
    play = screenPlay(got.steps);
    order = play.begins.map(function (begin, at) { return at; }).sort(function (a, b) { return play.begins[a] - play.begins[b] || a - b; });
    reached = -1;
    side.textContent = "";
    [partGroup(), branchGroup(), stepGroup(), leftGroup(), gameGroup(), noteGroup()].forEach(function (one) { if (one) side.appendChild(one); });
    decorateSelects(side.querySelectorAll("select"));
    marks();
    deck.refresh();
  }
  function go() { if (systemReducesMotion() || !order.length) deck.seek(play.still); else deck.play(0); }
  function moved(time) {
    var n = 0;
    while (n < order.length && play.begins[order[n]] <= time) n++;
    if (time >= play.lasts) n = order.length + 1; // all of them are over
    if (n === reached) return;
    reached = n;
    var since = n && n <= order.length ? play.begins[order[n - 1]] : Infinity; // those that began last, which can be several at once
    order.forEach(function (at) { rows[at].classList.toggle("is-done", play.begins[at] < since); rows[at].classList.toggle("is-now", play.begins[at] === since); });
    if (deck.playing() && rows[order[n - 1]]) list.scrollTop = rows[order[n - 1]].offsetTop - list.clientHeight / 2; // a long list follows
  }
  function marks() { // where each step begins, on the bar
    Array.prototype.forEach.call(deck.ruler.querySelectorAll(".anim-mark"), function (mark) { mark.remove(); });
    var all = play.begins.filter(function (at, place, list) { return at > 0 && at < play.lasts && list.indexOf(at) === place; });
    if (all.length > SHOW_MARKS) return;
    all.forEach(function (at) {
      var mark = el("span", { class: "anim-mark", "aria-hidden": "true" });
      mark.style.left = "calc(6px + (100% - 12px) * " + at / play.lasts + ")"; // under the middle of the knob
      deck.ruler.appendChild(mark);
    });
  }

  // ---- beside the screen
  function group(label, nodes) { return el("section", { class: "anim-group" }, [label ? el("h3", { text: label }) : null].concat(nodes)); }
  function hint(words) { return el("p", { class: "anim-hint", text: words }); }
  function partGroup() {
    if (!got.parts.length) return null;
    var part = el("select", { id: "show-part", "aria-label": t("ui.show.part") }, [""].concat(got.parts).map(function (one) { return el("option", { value: one, text: "/" + name + (one ? " " + one : ""), selected: one === got.part }); }));
    part.addEventListener("change", function () {
      other(part, part.value, {}, got.part);
    });
    return group(t("ui.show.part"), [part]);
  }
  function other(select, part, branches, was) { // something else of the same definition; was: what the field goes back to
    var mark = ++ask;
    api(showPath(kind, name), { method: "POST", body: { part: part, choices: branches, simulate: true } }).then(function (answer) {
      if (mark !== ask || !ui.isOpen()) return;
      if (game === "plays" && !self) stop();
      game = "";
      taken = branches;
      load(answer); begin();
      (document.getElementById(select.id + "-control") || document.getElementById("show-play")).focus({ preventScroll: true });
    }).catch(function (error) {
      if (!ui.isOpen()) return;
      select.value = was;
      if (select._selectUiSync) select._selectUiSync();
      ui.say(error);
    });
  }
  // One field for each action of which one branch is played. Those inside a branch are there while that branch is
  function branchGroup() {
    if (!(got.choices || []).length) return null;
    return group(t("ui.show.branch"), got.choices.map(function (choice, at) {
      var all = choice.branches.reduce(function (sum, one) { return sum + Number(one.weight || 0); }, 0);
      var pick = el("select", { id: "show-branch-" + at, "aria-label": t("ui.show.branchOf", { number: choice.at.split(".").filter(function (one) { return /^\d+$/.test(one); }).join("."), action: actionTypeWords(choice.type) }) }, choice.branches.map(function (one, number) {
        var words = one.weight ? shareWords(Number(one.weight) / all) : one.key === "else" ? t("ui.branch.else") : capitalFirst(conditionSays(one.conditions, { player: true }, true) || t("ui.dryRun.branch", { number: number + 1 }));
        return el("option", { value: String(number), text: words, selected: number === choice.taken });
      }));
      pick.addEventListener("change", function () {
        var next = {};
        got.choices.forEach(function (one) { if (one.at.indexOf(choice.at + ".") !== 0) next[one.at] = one.taken; });
        next[choice.at] = Number(pick.value);
        other(pick, got.part, next, String(choice.taken));
      });
      return pick;
    }));
  }
  function stepWords(step) {
    if (step.wait) return t("ui.show.wait", { time: overviewSpan(Math.max(1000, step.wait)) });
    return step.type === "animation" ? animWhere(step.fields) : actionTypeWords(step.type);
  }
  function stepGroup() {
    rows = got.steps.map(function (step, at) {
      return el("li", null, [el("button", { type: "button", title: step.type === "animation" ? animSummary(step.fields) : null, onclick: function () { deck.seek(play.looks[at]); } }, [
        el("span", { class: "show-dot", "aria-hidden": "true" }),
        el("span", null, [stepWords(step), play.longer[at] ? el("span", { class: "show-really", text: " " + t("ui.show.really", { time: overviewSpan(play.longer[at]) }) }) : null]),
        el("span", { class: "show-side", text: at && play.begins[at] === play.begins[at - 1] ? "" : animSeconds(Math.round(play.begins[at] / 100) * 100) })
      ])]);
    });
    list = el("ol", { class: "show-steps" }, rows);
    return group(t("ui.show.steps"), [rows.length ? list : hint(t("ui.show.nothing"))]);
  }
  function leftGroup() {
    var left = got.leftOut.filter(function (one) { return !one.branches || one.pressed || one.type === "wait_for"; }); // ids: looks only. The other branches are in the fields above
    return !left.length ? null : group(t("ui.show.leftOut"), [hint(t("ui.show.leftOutWhy")), el("ul", { class: "show-left-list" }, left.map(function (one) {
      return el("li", null, [el("span", { text: actionTypeWords(one.type) + (one.pressed ? ": " + t("ui.show.pressed") : one.branches ? ": " + t("ui.branch.late") : "") }), one.line ? el("code", { text: one.line }) : null]);
    }))]);
  }
  function noteGroup() {
    var notes = [];
    if (got.fromDraft) notes.push(t("ui.show.drafted"));
    if (got.examples.length) notes.push(t("ui.show.examples", { list: got.examples.map(function (one) { return "<" + one + ">"; }).join(", ") }));
    if (got.steps.some(function (step, at) { return step.type === "animation" && play.longer[at]; })) notes.push(t("ui.show.minute"));
    if (got.steps.length) notes.push(t("ui.show.window"));
    return notes.length ? group("", notes.map(hint)) : null;
  }

  // ---- in the game
  function gameGroup() {
    if (!got.steps.length) return null;
    drawGame();
    return group(t("ui.show.inGame"), [says, keys]);
  }
  function drawGame() {
    var inside = keys.contains(document.activeElement);
    says.textContent = {
      plays: self ? t("ui.show.playsYou") : t("ui.show.plays", { name: player }), over: self ? t("ui.show.playedYou") : t("ui.show.played", { name: player }), stopped: t("ui.show.stopped")
    }[game] || (self ? t("ui.show.youAreIn") : people.length ? t("ui.show.toOne") : t("ui.show.nobody"));
    keys.textContent = "";
    function key(id, words, icon, act) { keys.appendChild(withIcon(el("button", { type: "button", id: id, class: "link", text: words, onclick: act }), icon)); }
    if (game === "plays") key("show-live", t("ui.show.stop"), "stop", stop);
    else {
      if (player) key("show-live", game ? t("ui.show.again") : self ? t("ui.show.toMe") : t("ui.show.toThis", { name: player }), "play", function () { inGame(player); });
      if (!self && people.length) key("show-choose", player ? t("ui.show.chooseOther") : t("ui.show.choose"), "user", function (event) { showPeople(event.currentTarget, people, inGame); });
    }
    if (inside && keys.firstChild) keys.firstChild.focus({ preventScroll: true });
  }
  function inGame(to) { // there and on the screen here at the same time
    var mark = ++ask;
    clearTimeout(ends);
    ui.say(null);
    if (to !== player) { player = to; load(got); } // the name is in its texts
    if (!self) state.showTo = to;
    game = "plays";
    drawGame(); deck.seek(0);
    showInGame(kind, name, { player: to, part: got.part, choices: taken }, function () { return mark === ask; }).then(function (sent) {
      if (mark !== ask || !sent) return;
      if (JSON.stringify(sent.steps) !== JSON.stringify(got.sent)) load(sent); // somebody else has changed it meanwhile
      ends = setTimeout(function () { game = "over"; drawGame(); }, play.lasts);
      go();
    }).catch(function (error) {
      if (mark !== ask) return;
      game = "";
      drawGame(); ui.say(error); go();
    });
  }
  function stop() {
    ask++; clearTimeout(ends);
    game = "stopped";
    drawGame();
    api("/api/show/stop", { method: "POST", body: { player: player } }).catch(function (error) { if (ui.isOpen()) ui.say(error); });
  }
  function look() { // back from joining their network
    if (self || people.length || !got.steps.length) return;
    api("/api/show").then(function (now) {
      if (!ui.isOpen() || self || people.length) return;
      self = now.you; people = now.players; player = self || "";
      if (self || people.length) drawGame();
    }).catch(function () { /* it says that nobody is there, as before */ });
  }
  function begin() { if (self && got.steps.length) inGame(self); else go(); }

  window.addEventListener("focus", look);
  deck.start(t("ui.screen.label"));
  load(got);
  begin();
  document.getElementById("show-play").focus({ preventScroll: true });
}
