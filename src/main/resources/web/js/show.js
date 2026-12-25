"use strict";

// ---- M40b: Show me ------------------------------------------------------------------------------------------------------
// Plays the part of a definition that can be seen, in the game, for one player (POST /api/<kind>/<name>/show). The server
// decides what is played and what is left out; the page asks who sees it when that is not clear, and follows the steps.
var showPop = null, showPanel = null, showAsked = null, showDrawn = null, showReady = 0; // showReady: when the server takes the next one (ShowMe.PAUSE)

// A small panel under the button that opened it: closed by Escape, a press elsewhere or a second press on the button.
function openShowPop(anchor, label, content) {
  var panel = el("div", { class: "show-pop", role: "dialog", "aria-label": label }, content);
  (anchor.closest(".confirm-overlay") || document.body).appendChild(panel); // what lies behind a dialog takes no focus
  var me = { anchor: anchor, close: close, place: place };
  function place() {
    if (!anchor.isConnected) { close(); return; }
    var box = anchor.getBoundingClientRect(), height = panel.offsetHeight, below = window.innerHeight - box.bottom - 12;
    var up = below < height && box.top > below;
    panel.style.top = Math.max(8, up ? box.top - height - 6 : Math.min(box.bottom + 6, window.innerHeight - height - 8)) + "px";
    panel.style.left = Math.max(8, Math.min(box.left, document.body.clientWidth - panel.offsetWidth - 8)) + "px";
  }
  function outside(event) { if (!panel.contains(event.target) && !anchor.contains(event.target)) close(); }
  function key(event) {
    if (event.key === "Escape") { event.preventDefault(); event.stopImmediatePropagation(); close(true); return; }
    if (event.key === "Tab" && panel.contains(document.activeElement)) { event.stopImmediatePropagation(); keepTabInside(panel, event); }
  }
  function close(back) {
    if (showPop !== me) return;
    showPop = null;
    document.removeEventListener("mousedown", outside, true);
    document.removeEventListener("keydown", key, true);
    window.removeEventListener("resize", place);
    window.removeEventListener("scroll", place, true);
    anchor.setAttribute("aria-expanded", "false");
    panel.remove();
    if (back && anchor.isConnected) anchor.focus({ preventScroll: true });
  }
  if (showPop) showPop.close();
  showPop = me;
  anchor.setAttribute("aria-expanded", "true");
  document.addEventListener("mousedown", outside, true);
  document.addEventListener("keydown", key, true);
  window.addEventListener("resize", place);
  window.addEventListener("scroll", place, true);
  place();
  return me;
}

// One list for a few people and for thousands: the first ones, how many more there are, and a field to type in. It draws a
// handful of rows whatever the number and keeps its height, so nothing moves under the pointer while someone types.
function showPeople(anchor, people, then) {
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
      list.appendChild(el("button", { type: "button", class: "show-person" + (one.name === last ? " is-on" : ""), title: one.name, onclick: function () { showPop.close(true); then(one.name); } },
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
  openShowPop(anchor, t("ui.show.who"), [el("strong", { text: t("ui.show.who") }), el("p", { text: t("ui.show.whoHint") }), long ? find : null, list, long ? rest : null]);
  // on a phone the keyboard would cover the list: it opens when the field is touched
  (long && !narrow ? find : list.children[0]).focus({ preventScroll: true });
}

// kind, name: the definition; begun: called once it is clear who sees it, before it is played.
function showMe(kind, name, anchor, begun) {
  if (showPop && showPop.anchor === anchor) { showPop.close(true); return; }
  function go(player) {
    state.showTo = player;
    if (begun) begun();
    playShow(kind, name, player, "");
  }
  api("/api/show").then(function (who) {
    if (!anchor.isConnected) return;
    state.showSelf = who.you;
    if (who.you) go(who.you);
    else if (who.players.length) showPeople(anchor, who.players, go);
    else {
      openShowPop(anchor, t("ui.show.button"), [el("p", { role: "status", tabindex: "-1", text: t("ui.show.nobody") })]);
    }
  }).catch(fail);
}

function showButton(id, look, press) {
  return withIcon(el("button", { type: "button", id: id, class: look, title: t("ui.show.title"), "aria-label": t("ui.show.button"), text: t("ui.show.button"), onclick: press }), "play");
}

// What was typed a moment ago is part of the draft before the draft is shown (as Save does it).
function showSettled() {
  flushDraftWrites();
  return new Promise(function (resolve) { setTimeout(resolve, 0); }).then(function () { return guardedQueue; });
}

function closeShow() { if (showPanel) showPanel.close(); }

// The server lets a moment pass between two of them. The page waits for it by itself, also when it does not know of the one
// before (another tab, a page that was loaded again).
function playShow(kind, name, player, part, again) {
  var ask = showAsked = {}; // of two quick choices the last one is played
  showSettled().then(function () {
    return new Promise(function (resolve) { setTimeout(resolve, Math.max(0, showReady - nowMs())); });
  }).then(function () {
    return ask !== showAsked ? null : api("/api/" + kind + "/" + encodeURIComponent(name) + "/show", { method: "POST", body: { player: player, part: part } });
  }).then(function (got) {
    if (!got) return;
    if (got.steps.length) showReady = nowMs() + 1100;
    drawShow(kind, name, got);
  }).catch(function (error) {
    if (error && error.status === 429 && !again) {
      showReady = nowMs() + 1100;
      if (ask === showAsked) playShow(kind, name, player, part, true);
      return;
    }
    if (showDrawn && document.getElementById("show-part")) drawShow(showDrawn.kind, showDrawn.name, showDrawn.got, true); // the choice goes back to what was played
    fail(error);
  });
}

function showStepWords(step, got) {
  if (step.wait) return t("ui.show.wait", { time: overviewSpan(Math.max(1000, step.wait)) });
  if (!step.everyone) return actionTypeWords(step.type);
  return got.player === state.showSelf ? t("ui.show.broadcast") : t("ui.show.broadcastOther", { name: got.player });
}

// over: it was played already, only its panel is drawn again.
function drawShow(kind, name, got, over) {
  closeShow();
  showDrawn = { kind: kind, name: name, got: got };
  var self = got.player === state.showSelf, timer = null, at = over ? got.steps.length : 0, running = got.steps.length > 0;
  var status = el("strong", { role: "status" });
  var rows = got.steps.map(function (step) {
    return el("li", null, [el("span", { class: "show-dot", "aria-hidden": "true" }), el("span", { text: showStepWords(step, got) }),
      step.really ? el("span", { class: "show-side", text: t("ui.show.really", { time: overviewSpan(step.really) }) }) : null]);
  });
  var list = el("ol", { class: "show-steps" }, rows);
  var stop = el("button", { type: "button", id: "show-stop", class: "link btn-sm", text: t("ui.show.stop"), onclick: function () {
    if (!running) { playShow(kind, name, got.player, got.part); return; }
    end("stopped");
    api("/api/show/stop", { method: "POST", body: { player: got.player } }).catch(fail);
  } });
  var parts = null;
  if (got.parts.length) {
    parts = el("select", { id: "show-part" }, [""].concat(got.parts).map(function (part) {
      return el("option", { value: part, text: "/" + name + (part ? " " + part : ""), selected: part === got.part });
    }));
    parts.addEventListener("change", function () { playShow(kind, name, got.player, parts.value); });
  }
  var panel = el("section", { id: "show-panel", class: "show-panel", "aria-label": t("ui.show.button") }, [
    el("div", { class: "show-head" }, [
      el("div", { class: "show-title" }, [status, parts ? null : el("span", { class: "mono", text: kind === "commands" ? "/" + name : name })]),
      got.steps.length ? stop : null,
      el("button", { type: "button", id: "show-close", class: "link icon-btn", "aria-label": t("ui.show.close"), title: t("ui.show.close"), onclick: close }, [explorerActionIcon("close")])
    ]),
    parts ? el("div", { class: "show-parts" }, [el("label", { for: "show-part", text: t("ui.show.part") }), parts]) : null,
    rows.length ? list : null,
    got.leftOut.length ? el("div", { class: "show-left" }, [el("p", { text: t("ui.show.leftOut") }), el("ul", null, got.leftOut.map(function (one) {
      return el("li", null, [el("span", { text: actionTypeWords(one.type) }), one.line ? el("code", { text: one.line }) : null]);
    }))]) : null,
    got.examples.length ? el("p", { class: "show-note", text: t("ui.show.examples", { list: got.examples.map(function (one) { return "<" + one + ">"; }).join(", ") }) }) : null,
    got.fromDraft ? el("p", { class: "show-note", text: t("ui.show.drafted") }) : null
  ]);
  function say(key) {
    status.textContent = key === "nothing" ? t("ui.show.nothing") : key === "stopped" ? t("ui.show.stopped")
      : key === "playing" ? (self ? t("ui.show.playingYou") : t("ui.show.playing", { name: got.player })) : self ? t("ui.show.playedYou") : t("ui.show.played", { name: got.player });
  }
  function end(key) {
    running = false;
    clearTimeout(timer);
    rows.forEach(function (row) { row.classList.remove("is-now"); });
    say(key);
    stop.textContent = t("ui.show.again");
    stop.disabled = true; // the server takes the next one after a short pause
    setTimeout(function () { stop.disabled = false; }, Math.max(0, showReady - nowMs()));
  }
  function close() {
    clearTimeout(timer);
    var inside = panel.contains(document.activeElement), back = document.getElementById("definition-show");
    panel.remove();
    showPanel = null;
    if (inside && back) back.focus({ preventScroll: true });
  }
  panel.addEventListener("keydown", function (event) { if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); close(); } });
  showPanel = { close: close, kind: kind, name: name };
  document.body.appendChild(panel);
  if (!running) { say("nothing"); return; }
  if (over) rows.forEach(function (row) { row.classList.add("is-done"); });
  say("playing");
  (function next() {
    if (at > 0) { rows[at - 1].classList.remove("is-now"); rows[at - 1].classList.add("is-done"); }
    if (at >= rows.length) { end("played"); return; }
    var wait = got.steps[at].wait, row = rows[at++];
    list.scrollTop = Math.max(0, row.offsetTop - list.offsetTop - list.clientHeight / 2);
    if (!wait) { next(); return; }
    row.classList.add("is-now");
    timer = setTimeout(next, wait);
  })();
}
