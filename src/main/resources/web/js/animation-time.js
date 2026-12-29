"use strict";

// The time of an animation, under the screen of its creator (animation-maker.js): a row for each text and a block for each part
// of it, whose edge can be pulled, moved with the arrow keys, and drawn larger.
function animationTime(m) {
  m.scale = 0; m.px = 0; // px: how wide a millisecond is, 0 while all of it is seen
  m.deck.time.appendChild(el("div", { class: "anim-zoom" }, [zoomTool("out", "minimize", t("ui.animation.zoom.out"), function () { zoomBy(1 / 1.6); }),
    el("button", { type: "button", id: "anim-zoom-fit", class: "link anim-quiet", text: t("ui.animation.zoom.fit"), title: t("ui.animation.zoom.fitTitle"), onclick: function () { m.px = 0; drawLines(); m.deck.time.scrollLeft = 0; } }),
    zoomTool("in", "plus", t("ui.animation.zoom.in"), function () { zoomBy(1.6); })]));
  function zoomTool(name, icon, words, act) { return el("button", { type: "button", id: "anim-zoom-" + name, class: "link icon-btn", "aria-label": words, title: words, onclick: act }, [explorerActionIcon(icon)]); }
  var ticks = el("div", { class: "anim-ticks", "aria-hidden": "true" });
  m.deck.ruler.insertBefore(ticks, m.deck.ruler.firstChild);

  // How much of the time is seen. Drawn larger it goes to the side in its own strip, and the names stay where they are.
  function most() { return Math.min(.6, 12000 / Math.max(1, m.scene.lasts)); }
  function fullScale() { return Math.max(60, m.deck.time.clientWidth - m.deck.time.children[0].offsetWidth - m.deck.time.children[2].offsetWidth - 12) / Math.max(1, m.scene.lasts); } // all of it
  function zoomBy(by, x) { // x: what stays under the pointer; without one it is the moment on screen
    var now = m.px || fullScale(), next = Math.min(most(), now * by), box = m.deck.ruler.getBoundingClientRect(), when = x === undefined ? m.deck.clock() : (x - box.left - 6) / now, stays = x === undefined ? m.deck.time.clientWidth / 2 : x - m.deck.time.getBoundingClientRect().left;
    m.px = next <= fullScale() * 1.02 ? 0 : next;
    drawLines();
    m.deck.time.scrollLeft = m.px ? Math.max(0, m.deck.time.children[0].offsetWidth + 6 + when * m.px - stays) : 0;
  }
  function along(time) { // what is played stays in sight
    if (!m.px || !m.deck.playing() || m.ui.dialog.classList.contains("is-pulling")) return;
    var room = m.deck.time.clientWidth - m.deck.time.children[0].offsetWidth - m.deck.time.children[2].offsetWidth, x = time * m.px;
    if (x < m.deck.time.scrollLeft || x > m.deck.time.scrollLeft + room - 24) m.deck.time.scrollLeft = Math.max(0, x - 40);
  }
  m.deck.time.addEventListener("wheel", function (event) {
    if (event.ctrlKey || event.metaKey) { event.preventDefault(); zoomBy(event.deltaY < 0 ? 1.25 : .8, event.clientX); return; }
    if (m.px && !event.deltaX && !event.shiftKey) { event.preventDefault(); m.deck.time.scrollLeft += event.deltaY; }
  }, { passive: false });
  // The keys on a block or on a line's name: how long it lasts, when it begins, which line; the space bar plays.
  m.deck.time.addEventListener("keydown", function (event) {
    var key = event.key, node = event.target.closest(".anim-block, .anim-line-name[data-name]");
    if (!node || event.ctrlKey || event.metaKey || event.altKey) return;
    var row_ = Number((/^\D*(\d+)/.exec(node.dataset.key) || [])[1]), v = m.lines[row_], part = (/^\d+(in|while|out)/.exec(node.dataset.key) || [])[1];
    if (key === " ") { event.preventDefault(); m.deck.toggle(); return; }
    if (key === "ArrowUp" || key === "ArrowDown") {
      var next = row_ + (key === "ArrowDown" ? 1 : -1);
      if (!m.lines[next]) return;
      event.preventDefault();
      var like = node.classList.contains("anim-block") ? m.deck.time.querySelectorAll(".anim-track")[next].querySelector(part ? ".is-" + part : ".anim-block") || m.deck.time.querySelectorAll(".anim-line-name")[next] : m.deck.time.querySelectorAll(".anim-line-name")[next];
      like.focus({ preventScroll: true }); return;
    }
    if (key === "Delete" && m.lines.length > 1) { event.preventDefault(); m.cur = row_; m.dropLine(); return; }
    if ((key !== "ArrowLeft" && key !== "ArrowRight") || (!part && m.lines.length < 2)) return;
    event.preventDefault();
    var by = (key === "ArrowRight" ? 1 : -1) * (event.shiftKey ? 500 : ANIM_TICK), one = m.scene.lines[row_], phase = part && one.phases.filter(function (some) { return some.name === part; })[0];
    if (!part) v.after = animSpan(Math.max(0, animMillis(v.after, 0) + by));
    else if (part === "while") v.stay = animSpan(Math.max(one.counts ? 1000 : 0, one.counts ? phase.to - phase.from + (by > 0 ? 1000 : -1000) : phase.to - phase.from + by));
    else v[part + "-time"] = animSpan(Math.max(ANIM_TICK, phase.to - phase.from + by));
    if (row_ !== m.cur || (part && m.tab !== part)) { m.cur = row_; if (part) m.tab = part; }
    m.drawSide(); m.changed("key" + node.dataset.key);
    tell(row_, part, animSeconds(part ? animMillis(v[part === "while" ? "stay" : part + "-time"], 0) : animMillis(v.after, 0)));
  });
  m.deck.time.addEventListener("keyup", function (event) { if (event.key === " " && event.target.closest(".anim-block, .anim-line-name[data-name]")) event.preventDefault(); });
  function tell(row_, part, words) { // how long it is now, over the edge that moves
    var track = m.deck.time.querySelectorAll(".anim-track")[row_], node = track && track.querySelector(part ? ".is-" + part : ".anim-block"), old = m.deck.time.querySelector(".anim-says");
    if (old) old.remove();
    if (!node) return;
    var tip = el("span", { class: "anim-says", "aria-live": "polite", text: words });
    tip.style.left = (parseFloat(node.style.left) + (part ? parseFloat(node.style.width) : 0)) + "%";
    track.appendChild(tip);
    clearTimeout(tell.timer); tell.timer = setTimeout(function () { if (!m.ui.dialog.classList.contains("is-pulling")) tip.remove(); }, 1200);
  }
  function drawTicks(total) {
    var wide = deckWide(), by = wide / total, steps = [100, 250, 500, 1000, 2000, 5000, 10000, 15000, 30000, 60000, 120000, 300000, 600000, 1800000, 3600000, 7200000, 21600000, 86400000];
    var step_ = steps.filter(function (ms) { return ms * by >= 48; })[0] || steps[steps.length - 1];
    ticks.textContent = "";
    ticks.style.setProperty("--minor", (step_ / (step_ === 250 ? 5 : step_ === 2000 ? 4 : 5) * by) + "px"); ticks.style.setProperty("--major", step_ * by + "px");
    for (var ms = 0; ms <= total && ticks.children.length < 400; ms += step_) {
      var mark_ = el("span", { text: total >= 60000 ? animClock(ms / 1000, total / 1000) : formatNumber(ms / 1000) + "s" });
      mark_.style.left = ms / total * 100 + "%";
      if (ms * by + 26 <= wide || !ms) ticks.appendChild(mark_);
    }
  }
  function drawLines() {
    var old = m.deck.time.querySelectorAll(".anim-line-name, .anim-track, .anim-more"), total = m.scale || m.scene.lasts || 1, held = m.deck.time.contains(document.activeElement) && document.activeElement.dataset.key;
    Array.prototype.forEach.call(old, function (node) { node.remove(); });
    m.ui.dialog.style.setProperty("--rows", String(Math.min(4, m.lines.length + 1)));
    if (m.px && m.px <= fullScale() * 1.02) m.px = 0;
    m.deck.time.style.setProperty("--wide", m.px ? Math.round(total * m.px) + 12 + "px" : "minmax(0, 1fr)");
    m.deck.time.classList.toggle("is-zoomed", !!m.px);
    document.getElementById("anim-zoom-out").disabled = !m.px; document.getElementById("anim-zoom-fit").disabled = !m.px; document.getElementById("anim-zoom-in").disabled = m.px >= most();
    drawTicks(total);
    m.lines.forEach(function (v, at) {
      var one = m.scene.lines[at], track = el("div", { class: "anim-track" + (at === m.cur ? " is-on" : "") });
      m.deck.time.appendChild(el("button", { type: "button", class: "anim-line-name", "data-key": "line" + at, "data-name": animPlaceName(one.s.show), "aria-pressed": String(at === m.cur), title: t("ui.animation.editLine", { place: animPlaceName(one.s.show) }), onclick: function () { m.choose(at, m.tab === "starts" ? "text" : m.tab); m.shown(at); } },
        [m.placeIcon(one.s.show), el("span", { class: "anim-line-place", text: animPlaceName(one.s.show) }), el("span", { class: "anim-line-words", text: m.wordsOf(v) }), explorerActionIcon("pencil")]));
      m.point(m.deck.time.lastChild, one.s.show); m.point(track, one.s.show);
      track.addEventListener("click", function (event) { if (event.target === track) { m.choose(at, m.tab === "starts" ? "text" : m.tab); m.shown(at); } });
      if (one.own && deckWide() * one.round / total / one.phases.length < 9) { // too many frames for a block each
        track.appendChild(put(el("button", { type: "button", class: "anim-block is-frame" + (at === m.cur ? " is-on" : ""), title: animMoves(v), "data-key": "frames" + at, text: fits(animMoves(v), one.lasts, total) ? animMoves(v) : "", onclick: function (event) {
          var box = event.currentTarget.getBoundingClientRect(), when = (event.clientX - box.left) / box.width * one.round;
          m.picked = Math.max(0, one.phases.filter(function (phase) { return phase.from <= when; }).length - 1); m.choose(at, "text"); m.deck.seek(m.frameAt(m.picked));
        } }), one.from, one.lasts, total));
        m.deck.time.appendChild(track); m.deck.time.appendChild(lineEnd(at));
        return;
      }
      var rounds = Math.min(one.s.times, Math.max(1, Math.floor(60 / Math.max(1, one.phases.length))));
      for (var round = 0; round < rounds; round++) one.phases.forEach(function (phase, place) { track.appendChild(block(v, at, one, phase, round, place, total)); });
      if (rounds < one.s.times) track.appendChild(rest(one, rounds, total));
      m.deck.time.appendChild(track);
      m.deck.time.appendChild(lineEnd(at));
    });
    if (m.lines.length < 4) m.deck.time.appendChild(m.more());
    held = held && m.deck.time.querySelector("[data-key=\"" + held + "\"]");
    if (held) held.focus({ preventScroll: true });
  }
  function lineEnd(at) { // the chosen line can be left out, where there is another
    return el("span", { class: "anim-more" }, [at === m.cur && m.lines.length > 1 ? el("button", { type: "button", id: "anim-remove", class: "link icon-btn", "data-key": "remove", "aria-label": t("ui.animation.remove"), title: t("ui.animation.remove"), onclick: m.dropLine }, [explorerActionIcon("trash")]) : null]);
  }
  function put(node, from, lasts, total) { node.style.left = from / total * 100 + "%"; node.style.width = lasts / total * 100 + "%"; return node; }
  function deckWide() { return Math.max(60, m.deck.ruler.clientWidth - 12); }
  var ruler = document.createElement("canvas").getContext("2d");
  function fits(words, lasts, total) { // half a word says nothing: a block that is too narrow stays empty, and its title says it
    ruler.font = "600 12px " + getComputedStyle(m.ui.dialog).fontFamily; // as bold as it gets when it is chosen (css/animation.css)
    return ruler.measureText(words).width + 11 <= deckWide() * lasts / total;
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
    var on = at === m.cur && (frame ? m.tab === "text" && phase.part === m.picked : phase.name === m.tab || (phase.name === "end" && m.tab === "while"));
    var node = el("button", { type: "button", class: "anim-block is-" + phase.name + (on ? " is-on" : ""), title: words + ", " + animSeconds(lasts), "data-key": at + phase.name + phase.part + "-" + round, tabindex: round || phase.part > 0 ? "-1" : "0", onclick: function (event) {
      if (node.dataset.moved) { delete node.dataset.moved; event.preventDefault(); return; }
      if (frame) { m.picked = phase.part; m.choose(at, "text"); m.deck.seek(from); return; }
      m.choose(at, phase.name === "end" ? "while" : phase.name); m.watch(phase.name === "end" ? "while" : phase.name);
    } }, [el("span", { text: fits(words, lasts, total) ? words : "" })]);
    put(node, from, lasts, total);
    if (m.lines.length > 1) node.addEventListener("pointerdown", function (event) { pull(event, node, at, null, 0); });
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
    var track = node.parentNode, wide = track.clientWidth, total = m.scene.lasts, began = event.clientX, was = animMillis(m.lines[at].after, 0), moved = false, v = m.lines[at];
    var stops = [0, total]; // edges of the other lines, which the hand finds by itself
    m.scene.lines.forEach(function (one, place) { if (place !== at) one.phases.slice(0, 40).forEach(function (phase) { stops.push(one.from + phase.from, one.from + phase.to); }); });
    var edge = m.scene.lines[at].from + (name ? m.scene.lines[at].phases.filter(function (phase) { return phase.name === name; })[0].to : 0), whole = m.scene.lines[at].lasts;
    if (name) event.preventDefault();
    node.setPointerCapture(event.pointerId);
    function near(time) { var best = null; stops.forEach(function (stop) { if (Math.abs(stop - time) * wide / total < 6 && (best === null || Math.abs(stop - time) < Math.abs(best - time))) best = stop; }); return best; }
    function move(next) {
      var by = (next.clientX - began) * total / wide;
      if (!moved && Math.abs(next.clientX - began) < 4) return;
      if (!moved) { moved = true; m.ui.dialog.classList.add("is-pulling"); if (at !== m.cur || (name && m.tab !== name)) { m.cur = at; if (name) m.tab = name; m.drawSide(); } m.deck.pause(); }
      if (name) {
        var found = near(edge + by), ms = animTicks(lasted + (found === null ? by : found - edge));
        if (name === "while" && m.scene.lines[at].counts) ms = Math.max(1000, Math.round(ms / 1000) * 1000);
        ms = Math.max(name === "while" ? 0 : ANIM_TICK, ms);
        v[name === "while" ? "stay" : name + "-time"] = animSpan(ms);
      } else {
        var start = Math.max(0, was + by), at1 = near(start), at2 = near(start + whole);
        start = at1 !== null ? at1 : at2 !== null ? at2 - whole : start;
        v.after = animSpan(Math.max(0, animTicks(start)));
      }
      m.scene = animScene(m.lines); m.scale = total; drawLines(); m.deck.refresh();
      var says = m.deck.time.querySelectorAll(".anim-track")[at], now = says && (name ? says.querySelector(".is-" + name + " > span") : says.querySelector(".anim-block > span"));
      tell(at, name, animSeconds(name ? animMillis(v[name === "while" ? "stay" : name + "-time"], 0) : animMillis(v.after, 0)));
      if (now) now.textContent = now.textContent && animSeconds(name ? animMillis(v[name === "while" ? "stay" : name + "-time"], 0) : animMillis(v.after, 0));
      m.deck.seek(Math.min(m.scene.lasts, name ? edge - lasted / 2 : m.scene.lines[at].from));
    }
    function up() {
      document.removeEventListener("pointermove", move); document.removeEventListener("pointerup", up); document.removeEventListener("pointercancel", up);
      m.ui.dialog.classList.remove("is-pulling");
      var tip = m.deck.time.querySelector(".anim-says"); if (tip) tip.remove();
      if (!moved) return;
      node.dataset.moved = "1";
      var least = m.lines.reduce(function (all, one) { return Math.min(all, animMillis(one.after, 0)); }, Infinity);
      if (least) m.lines.forEach(function (one) { one.after = animSpan(animMillis(one.after, 0) - least); }); // one of them begins at once
      m.drawSide(); m.changed("", name || "all");
      if (!m.ui.dialog.contains(document.activeElement)) m.panel.focus({ preventScroll: true });
    }
    document.addEventListener("pointermove", move); document.addEventListener("pointerup", up); document.addEventListener("pointercancel", up);
  }

  Object.assign(m, {
    along: along, drawLines: drawLines
  });
}
