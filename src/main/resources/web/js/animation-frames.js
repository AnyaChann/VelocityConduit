"use strict";

// Frames by hand, in the creator of animations (animation-maker.js): a line each, as in a flip book, several at once, and the
// one that is edited below them.
function animationFrames(m) {
  // ---- frames by hand: a line each, as in a flip book, and the one that is edited below them
  function apart() {
    var v = m.line(), now = animLine(v), list = animFrames(now, 300), often = {}, usual = 0;
    list.forEach(function (one) { often[one.ms] = (often[one.ms] || 0) + 1; if (!usual || often[one.ms] > often[usual]) usual = one.ms; });
    if (now.counts && !v.progress) v.progress = "drain"; // the bar goes on running out
    v.frames = animFrameText(list.map(function (one) { return { text: one.text, ms: one.ms === usual ? 0 : one.ms }; }));
    v.speed = animSpan(usual); m.picked = 0; m.chosen = []; m.asLines = false; m.tab = "text";
    m.drawSide(); m.changed("", "all");
    document.getElementById("anim-frames").focus({ preventScroll: true });
  }
  function setByHand(on) { // back to the ready kinds, with the words that the longest frame says
    var v = m.line();
    if (on || !m.byHand()) return;
    var drawn = animDrawnFrom(v.frames);
    if (!v.text) v.text = drawn && drawn.words ? drawn.words : animSay(animFrameLines(v.frames).map(function (some) { return some.text; }).sort(function (a, b) { return animSay(b).trim().length - animSay(a).trim().length; })[0]).trim();
    v.frames = ""; v.speed = ""; v.still = ""; m.tab = "text";
  }
  function frameTool(name, icon, words, act, off) { return el("button", { type: "button", id: "anim-frame-" + name, class: "link icon-btn", "aria-label": words, title: words, disabled: !!off, onclick: act }, [explorerActionIcon(icon)]); }
  function frameAt(place) { var one = m.scene.lines[m.cur], phase = one.phases[place]; return one.from + (phase ? phase.from : 0); }
  // The chosen frames: picked is the one that is seen and typed in, chosen are all that a tool is for.
  function those() { return m.chosen.length > 1 && m.chosen.indexOf(m.picked) >= 0 ? m.chosen.slice().sort(function (a, b) { return a - b; }) : [m.picked]; }
  function shiftFrames(list, some_, to) { // some_ go before the frame `to` stands at now; what comes of it is chosen
    var taken_ = some_.map(function (at) { return list[at]; }), seat = to - some_.filter(function (at) { return at < to; }).length, lead = some_.indexOf(m.picked);
    var rest_ = list.filter(function (one, at) { return some_.indexOf(at) < 0; });
    Array.prototype.splice.apply(list, [0, list.length].concat(rest_.slice(0, seat), taken_, rest_.slice(seat)));
    m.chosen = taken_.length > 1 ? taken_.map(function (one, at) { return seat + at; }) : []; m.picked = seat + Math.max(0, lead);
  }
  function framesPage(v) {
    var list = animFrameLines(v.frames), nodes = [], some_;
    m.picked = Math.min(m.picked, list.length - 1);
    m.chosen = m.chosen.filter(function (at) { return at < list.length; });
    some_ = those();
    function store(focus) { v.frames = animFrameText(list); m.drawSide(); m.changed(""); m.deck.seek(frameAt(m.picked)); var node = document.getElementById(focus); if (node && !node.disabled) node.focus({ preventScroll: true }); }
    framesPage.move = function (to) { shiftFrames(list, some_, to); store(""); };
    var first = some_[0], last = some_[some_.length - 1], tools = el("div", { class: "anim-frame-tools" }, m.asLines ? [] : [
      frameTool("add", "plus", t("ui.animation.frame.add"), function () { list.splice(last + 1, 0, { text: " ", ms: 0 }); m.picked = last + 1; m.chosen = []; store("anim-frame-text"); }),
      frameTool("copy", "copy", t("ui.animation.frame.copy"), function () {
        var copies = some_.map(function (at) { return Object.assign({}, list[at]); });
        Array.prototype.splice.apply(list, [last + 1, 0].concat(copies));
        m.chosen = copies.length > 1 ? copies.map(function (one, at) { return last + 1 + at; }) : []; m.picked = last + 1; store("anim-frame-copy");
      }),
      frameTool("up", "up", t("ui.animation.frame.up"), function () { shiftFrames(list, some_, first - 1); store("anim-frame-up"); }, first === 0),
      frameTool("down", "down", t("ui.animation.frame.down"), function () { shiftFrames(list, some_, last + 2); store("anim-frame-down"); }, last === list.length - 1),
      frameTool("remove", "trash", t("ui.animation.frame.remove"), function () { list = list.filter(function (one, at) { return some_.indexOf(at) < 0; }); m.picked = Math.max(0, first - 1); m.chosen = []; store("anim-frame-remove"); }, some_.length >= list.length),
      el("span", { class: "anim-frame-gap" }),
      frameSwitch("onion", "onion", t("ui.animation.frame.before"), m.onion, function (on) { m.onion = on; m.build(); }),
      window.matchMedia("(pointer: coarse)").matches ? frameSwitch("many", "many", t("ui.animation.frame.many"), m.many, function (on) { m.many = on; if (!on) m.chosen = []; m.drawSide(); m.build(); document.getElementById("anim-frame-many").focus({ preventScroll: true }); }) : null
    ]);
    tools.appendChild(withIcon(el("button", { type: "button", id: "anim-lines", class: "link anim-quiet", "aria-label": t("ui.animation.frame.asText"), title: t("ui.animation.frame.asText"), "aria-pressed": String(m.asLines), text: t("ui.animation.frame.asText"), onclick: function () { m.asLines = !m.asLines; m.drawSide(); m.build(); document.getElementById("anim-lines").focus({ preventScroll: true }); } }), "code"));
    nodes.push(tools);
    if (m.asLines) {
      var area = el("textarea", { id: "anim-lines-text", class: "field-textarea anim-lines-text", rows: "10", spellcheck: "false", wrap: "off", "aria-label": t("ui.animation.frame.lines") });
      area.value = v.frames;
      area.addEventListener("input", function () { v.frames = area.value || " "; m.changed("lines"); });
      nodes.push(area, m.hint(t("ui.animation.frame.linesHint")));
    } else {
      nodes.push(el("ol", { id: "anim-frames", class: "anim-frames", tabindex: "-1", "aria-label": t("ui.animation.frame.list") }));
      var one = list[m.picked], lasts = m.slider("anim-frame-ms", some_.length > 1 ? tn("ui.animation.frame.timeMany", some_.length) : t("ui.animation.frame.time"), 50, 2000, 50, one.ms || animSpeed(v), function (n) { some_.forEach(function (at) { list[at].ms = n === animSpeed(v) ? 0 : n; }); v.frames = animFrameText(list); m.changed("frame-ms"); }, function () { m.deck.seek(frameAt(m.picked)); });
      if (some_.length < 2) nodes.push(m.textBox("anim-frame-text", one.text, t("ui.animation.frame.text"), function (text) { one.text = text.replace(/\n/g, " "); v.frames = animFrameText(list); m.changed("frame"); m.deck.seek(frameAt(m.picked)); }));
      nodes.push(lasts);
    }
    return [m.group("", nodes)];
  }
  function frameSwitch(name, icon, words, on, act) {
    var button = frameTool(name, icon, words, function () { on = !on; button.setAttribute("aria-pressed", String(on)); act(on); });
    button.setAttribute("aria-pressed", String(on));
    return button;
  }
  function wholePage(v, s) {
    var drawn = animDrawnFrom(v.frames);
    return [drawn && drawn.made.draw ? m.group("", [m.textBox("anim-text", drawn.words, t("ui.animation.tab.text"), function (text) { v.frames = drawn.made.draw(text.replace(/\n/g, " ")); m.changed("text", "all"); })]) : null, // its words, drawn anew
      m.group("", [
        m.slider("anim-speed", t("ui.animation.frame.speed"), 50, 1000, 50, animSpeed(v), function (n) { v.speed = animSpan(n); m.changed("speed"); }, function () { m.watch("all"); }),
        m.toggle("anim-still", t("ui.animation.frame.still"), v.still !== "false", function (on) { v.still = on ? "" : "false"; m.changed(""); })
      ]), m.placeGroup(v, s), m.lineGroup(v, s), el("div", { class: "anim-links" }, [m.quiet("anim-ready", "back", t("ui.animation.frame.ready"), function () { setByHand(false); m.drawSide(); m.changed("", "all"); m.panel.focus({ preventScroll: true }); })])];
  }
  function drawRows() {
    var host = document.getElementById("anim-frames"), v = m.line(), HIGH = 26;
    if (!host) return;
    var one = m.scene.lines[m.cur], n = one.parts.length, top = host.scrollTop, wide = host.clientWidth - 46 - 12, list = animFrameLines(v.frames), some_ = those();
    if (host.children.length !== n) {
      host.textContent = "";
      one.parts.forEach(function (part, place) {
        host.appendChild(el("li", { class: "anim-frame" }, [el("button", { type: "button", "aria-label": t("ui.animation.frame.no", { n: place + 1 }), onclick: function (event) { if (!host.dataset.moved) pick(place, event); } }, [el("span", { class: "anim-frame-no", text: String(place + 1) }), el("canvas", { width: "1", height: "17" })])])); // 300 wide by itself, until it is drawn
      });
      host.onkeydown = function (event) {
        if ((event.ctrlKey || event.metaKey) && event.key.toLowerCase() === "a") { event.preventDefault(); m.chosen = one.parts.map(function (part, at) { return at; }); show(m.picked); return; }
        if (event.key === "Delete") { event.preventDefault(); var bin = document.getElementById("anim-frame-remove"); if (!bin.disabled) { bin.click(); show(m.picked); } return; }
        var by = event.key === "ArrowDown" ? 1 : event.key === "ArrowUp" ? -1 : 0, to = m.picked + by;
        if (!by) return;
        event.preventDefault();
        if (event.altKey) { document.getElementById(by > 0 ? "anim-frame-down" : "anim-frame-up").click(); show(m.picked); return; }
        if (to >= 0 && to < n) pick(to, event);
      };
      host.onpointerdown = function (event) { if (event.button === 0 && event.pointerType !== "touch") carry(event); };
      top = Math.max(0, m.picked * HIGH - 65);
    }
    // Pressed with Shift: from the last one to this; with Ctrl (or while many are chosen by touch): this one too, or no longer.
    function pick(place, how_) {
      var with_ = how_ && (how_.ctrlKey || how_.metaKey || (m.many && how_.type === "click"));
      if (how_ && how_.shiftKey) { var from = pick.from === undefined ? m.picked : pick.from; pick.from = from; m.chosen = []; for (var at = Math.min(from, place); at <= Math.max(from, place); at++) m.chosen.push(at); }
      else if (with_) {
        pick.from = place;
        var had = those(), in_ = had.indexOf(place);
        if (in_ >= 0 && had.length > 1) { had.splice(in_, 1); m.chosen = had; place = had[Math.min(in_, had.length - 1)]; } else if (in_ < 0) m.chosen = had.concat(place);
      } else { m.chosen = []; pick.from = place; }
      show(place);
    }
    function show(place) { m.picked = place; m.drawSide(); m.build(); m.deck.seek(frameAt(place)); var node = document.getElementById("anim-frames").children[place]; if (node) node.firstChild.focus({ preventScroll: true }); keepSeen(place); }
    function keepSeen(place) { var box = document.getElementById("anim-frames"); if (place * HIGH < box.scrollTop) box.scrollTop = place * HIGH; else if ((place + 1) * HIGH > box.scrollTop + box.clientHeight) box.scrollTop = (place + 1) * HIGH - box.clientHeight; }
    // Carried to another place with the mouse; a line shows where it would go. All that are chosen go along.
    function carry(event) {
      var item = event.target.closest(".anim-frame"), y = event.clientY, place = Array.prototype.indexOf.call(host.children, item), mark_ = null, to = -1, rolls = 0;
      if (!item || event.shiftKey || event.ctrlKey || event.metaKey) return;
      delete host.dataset.moved;
      function move(next) {
        if (!mark_ && Math.abs(next.clientY - y) < 6) return;
        if (!mark_) { if (those().indexOf(place) < 0) { m.chosen = []; show(place); host = document.getElementById("anim-frames"); } mark_ = el("li", { class: "anim-frame-mark", "aria-hidden": "true" }); host.classList.add("is-carrying"); host.appendChild(mark_); host.dataset.moved = "1"; }
        y = next.clientY; seat(); clearInterval(rolls);
        var box = host.getBoundingClientRect(), by = y < box.top + 18 ? -8 : y > box.bottom - 18 ? 8 : 0;
        if (by) rolls = setInterval(function () { host.scrollTop += by; seat(); }, 16);
      }
      function seat() { to = Math.max(0, Math.min(n, Math.round((y - host.getBoundingClientRect().top + host.scrollTop) / HIGH))); mark_.style.top = to * HIGH - 1 + "px"; }
      function up(last) {
        clearInterval(rolls);
        document.removeEventListener("pointermove", move); document.removeEventListener("pointerup", up); document.removeEventListener("pointercancel", up);
        if (!mark_) return;
        mark_.remove(); host.classList.remove("is-carrying");
        setTimeout(function () { delete host.dataset.moved; }, 0);
        if (last.type === "pointerup") { framesPage.move(to); show(m.picked); }
      }
      document.addEventListener("pointermove", move); document.addEventListener("pointerup", up); document.addEventListener("pointercancel", up);
    }
    Array.prototype.forEach.call(host.children, function (item, place) {
      item.firstChild.setAttribute("aria-pressed", String(some_.indexOf(place) >= 0));
      item.firstChild.tabIndex = place === m.picked ? 0 : -1;
      item.classList.toggle("is-picked", place === m.picked);
      item.classList.toggle("has-time", !!(list[place] || {}).ms);
      item.dataset.old = "";
    });
    host.scrollTop = top;
    function seen_() { // only the rows on screen are drawn, so hundreds of frames cost no more than ten
      for (var place = Math.floor(host.scrollTop / HIGH); place < Math.min(n, Math.ceil((host.scrollTop + host.clientHeight) / HIGH) + 1); place++) {
        if (host.children[place].dataset.old === undefined) continue;
        delete host.children[place].dataset.old;
        animStrip(host.children[place].querySelector("canvas"), one, place, wide);
      }
    }
    host.onscroll = seen_;
    seen_();
  }
  function animStrip(canvas, one, place, wide) { // one frame as a line
    var dpr = window.devicePixelRatio || 1, room = Math.floor(wide * dpr), unit = Math.max(1, Math.floor(Math.min(room / Math.max(60, one.width + 8), 2 * dpr))), pen = canvas.getContext("2d");
    canvas.width = Math.floor(room / unit); canvas.height = 17; // room for two marks over a letter
    canvas.style.width = canvas.width * unit / dpr + "px"; canvas.style.height = 17 * unit / dpr + "px";
    var frame = one.at(one.phases[place].from);
    GameScreen.write(pen, frame.cells, Math.max(2, Math.floor((canvas.width - one.width) / 2)), 6, 1);
  }

  Object.assign(m, {
    apart: apart, setByHand: setByHand, frameAt: frameAt, framesPage: framesPage, wholePage: wholePage, drawRows: drawRows
  });
}
