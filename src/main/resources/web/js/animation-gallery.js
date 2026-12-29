"use strict";

// The examples of an animation, in its creator (animation-maker.js): pictures of themselves beside the screen that plays them,
// with a search and their groups. What somebody has written stays when they choose one.
// A canvas for letters of the game on the page: sharp where the screen can show whole pixels of it, never smaller than read.
function animGrain() { var dpr = window.devicePixelRatio || 1; return dpr < 1.4 ? 1.4 : Math.max(2, Math.round(1.4 * dpr)) / dpr; } // how large a pixel of the game is there
function animPaper(wide, high) {
  var dpr = window.devicePixelRatio || 1, unit = Math.max(2, Math.round(1.4 * dpr)), shown = animGrain(), canvas = el("canvas", { "aria-hidden": "true" }), pen = canvas.getContext("2d");
  canvas.width = wide * unit; canvas.height = high * unit;
  canvas.style.width = wide * shown + "px"; canvas.style.height = high * shown + "px";
  if (dpr < 1.4) canvas.style.imageRendering = "auto";
  pen.scale(unit, unit);
  return { canvas: canvas, pen: pen };
}
// What an example looks like at its moment, small: its texts under each other, without the enlargement of titles. A text that
// is wider than the picture goes on in the next line, as long as there is room for one.
function animPicture(pen, one, wide) {
  var scene = animScene(one.lines), when = one.seen, time = when, rows = [], high = 0;
  if (typeof when !== "number") {
    var line = scene.lines[when[0]], phase = when[1] === "frame" ? line.phases[when[2]] : line.phases.filter(function (some) { return some.name === when[1]; })[0];
    time = line.from + phase.from + (when[1] === "frame" ? 0 : Math.floor((phase.to - phase.from) * when[2]));
  }
  var shown = scene.at(time);
  if (when[3] !== undefined) shown.title = scene.at(scene.lines[when[3]].from + 1500).title; // a title that is over before the bar is
  function add(it, place) {
    var letters = it.letters.slice(), on = scene.lines.filter(function (some) { return some.s.show === place; })[0];
    while (letters.length && letters[0].c === " ") letters.shift();
    while (letters.length && letters[letters.length - 1].c === " ") letters.pop();
    if (!letters.length) return;
    var lines = [letters], room = wide, slides = on.s.track || (on.s.comes === "slide" && when[1] !== "while");
    if (GameScreen.length(letters) - letters[0].x > wide && !slides) { // a long text goes on in the next line, and the lines are about as long as each other
      for (var many = GameScreen.wrap(letters, room).length; GameScreen.wrap(letters, room - 4).length === many;) room -= 4;
      lines = GameScreen.wrap(letters, room);
    }
    lines.forEach(function (line, at) { rows.push([line, 12, at === lines.length - 1 && place === "bossbar" ? it : null]); });
    if (place === "bossbar") rows[rows.length - 1][1] = 19;
  }
  shown.bars.forEach(function (bar) { add(bar, "bossbar"); });
  ANIM_ONE.forEach(function (place) { if (shown[place]) add(shown[place], place); });
  rows = rows.filter(function (row) { high += row[1]; return high <= 38; });
  high = rows.reduce(function (all, row) { return all + row[1]; }, 0);
  var y = Math.floor((36 - high) / 2) + 4;
  rows.forEach(function (row) {
    var from = row[0][0].x, to = GameScreen.length(row[0]);
    GameScreen.write(pen, row[0], Math.floor((wide - (to - from)) / 2) - from, y, 1);
    if (row[2]) GameScreen.bar(pen, row[2], (wide - 100) >> 1, y + 9, 100);
    y += row[1];
  });
}

function animationGallery(m) {
  var some = "", sought = ""; // the group that is looked at, and what is searched for

  // Whoever has written something keeps it: an example gives its way to move, its place and its colours, not its words.
  var lent = Object.create(null), ready = null; // lent: words in the colours of an example, and as they were written
  function said(v) { var drawn = v.frames ? animDrawnFrom(v.frames) : null, words = drawn ? drawn.words : v.text || ""; return lent[words] === undefined ? words : lent[words]; }
  function written() {
    if (!ready) {
      ready = Object.create(null);
      var first = m.fresh();
      Object.keys(first).forEach(function (id) { ready[first[id]] = true; });
      animExamples().forEach(function (one) { one.lines.forEach(function (v) { if (v.text) ready[v.text] = true; }); });
    }
    return m.lines.filter(function (v) {
      var drawn = v.frames ? animDrawnFrom(v.frames) : null;
      return drawn ? drawn.words.trim() && drawn.words !== drawn.made.words : !v.frames && v.text && v.text.trim() && !ready[v.text];
    });
  }
  function dressed(example) {
    var left = written(), out = example.lines.map(function (v) { return Object.assign({}, v); }), given = [];
    function place(v) { return v.show || "actionbar"; }
    function suits(at, own_) { var made = example.made[at]; return !given[at] && (!made || (made.draw && !/<count>|<bar>/.test(said(own_)))); } // drawn ones cannot count
    function wear(at, own_) {
      var words = said(own_), made = example.made[at], v = out[at], text = animDress(made ? words.replace(/\n/g, " ") : words, made ? made.words : v.text);
      given[at] = true; left.splice(left.indexOf(own_), 1);
      if (own_.was !== undefined) v.was = own_.was;
      lent[text] = words; // the next example begins with what was written, not with what this one made of it
      if (made) { v.frames = made.draw(text); return; }
      v.text = text;
      if (/<count>|<bar>/.test(words)) { v.stay = own_.stay || "3s"; if (own_.end) v.end = own_.end; } // how long it counts was their word too
    }
    out.forEach(function (v, at) { var own_ = left.filter(function (one) { return place(one) === place(v) && suits(at, one); })[0]; if (own_) wear(at, own_); });
    out.forEach(function (v, at) { if (left.length && suits(at, left[0])) wear(at, left[0]); });
    left.forEach(function (one) { // more than the example has room for: they stay as they are
      var used = out.map(place), free = [place(one)].concat(Object.keys(ANIM_PLACES).slice(1), "title").filter(function (id) { return used.indexOf(id) < 0; })[0];
      if (free) out.push(one.frames ? Object.assign({ show: free, text: said(one), "in": "fade" }, one.was === undefined ? null : { was: one.was }) : Object.assign({}, one, { show: free }));
    });
    var spare = m.lines.map(function (v) { return v.was; }).filter(function (was) { return was !== undefined && !out.some(function (v) { return v.was === was; }); }); // what the others stood for
    out.forEach(function (v) { if (v.was === undefined && spare.length) v.was = spare.shift(); });
    return out;
  }
  // Ready-made ones in their groups, each as a picture of itself, beside the screen that plays them. They are one stop of the
  // Tab key; the arrows go from one to the next. Pressed, one takes the place of what is there; pressed twice, it is edited.
  function searchBox() {
    var box = el("input", { type: "search", id: "anim-search", value: sought, placeholder: t("ui.animation.examples.search"), "aria-label": t("ui.animation.examples.search"), autocomplete: "off", spellcheck: "false" });
    box.addEventListener("input", function () { sought = box.value; some = ""; groupChips(); drawStarts(); });
    box.addEventListener("keydown", function (event) {
      if (event.key === "Escape" && sought) { event.preventDefault(); event.stopPropagation(); box.value = sought = ""; drawStarts(); }
      var first = m.panel.querySelector(".anim-start");
      if ((event.key === "ArrowDown" || event.key === "Enter") && first) { event.preventDefault(); first.focus(); if (event.key === "Enter") first.click(); }
    });
    return el("label", { class: "anim-search" }, [explorerActionIcon("search"), box]);
  }
  function groupChips() {
    m.tabs.textContent = "";
    [["", t("ui.animation.examples.every")]].concat(Object.keys(ANIM_EXAMPLES).map(function (id) { return [id, t("animation.group." + id)]; })).forEach(function (one) {
      m.tabs.appendChild(el("button", { type: "button", id: "anim-group-" + (one[0] || "all"), class: "anim-chip", "aria-pressed": String(some === one[0]), text: one[1], onclick: function () {
        some = one[0]; sought = ""; document.getElementById("anim-search").value = "";
        groupChips(); drawStarts(); m.panel.scrollTop = 0;
        document.getElementById("anim-group-" + (some || "all")).focus({ preventScroll: true });
      } }));
    });
  }
  function drawStarts() { m.panel.textContent = ""; startsPage().forEach(function (node) { m.panel.appendChild(node); }); }
  function startsPage() {
    var room = m.panel.clientWidth - 40, across = Math.max(2, Math.round(room / 176)), wide = Math.min(136, Math.floor((room / across - 6) / animGrain())) || 116; // as much of the game as a tile has room for
    var now = JSON.stringify(m.lines.map(m.tidy)), all = m.starts(), tiles = [], words = foldText(sought).split(/\s+/).filter(Boolean);
    function found(one) { // by its name, what it is for and what it says
      var text = foldText([one.name, t("animation.group." + one.group)].concat(one.lines.map(function (v) { return v.frames ? "" : animSay(v.text || ""); })).join(" "));
      return words.every(function (word) { return text.indexOf(word) >= 0; });
    }
    var draw = new IntersectionObserver(function (seen_) { // the pictures that nobody has scrolled to are not drawn
      seen_.forEach(function (it) { if (it.isIntersecting && it.target.isConnected) { draw.unobserve(it.target); animPicture(it.target.pen, it.target.example, wide); } });
    }, { root: m.panel, rootMargin: "120px" });
    var pages_ = Object.keys(ANIM_EXAMPLES).filter(function (id) { return !some || some === id; }).map(function (id) {
      var box = el("div", { class: "anim-starts", role: "group", "aria-label": t("animation.group." + id) });
      box.style.setProperty("--across", String(across));
      all.filter(function (one) { return one.group === id && found(one); }).forEach(function (one) {
        var paper = animPaper(wide, 36);
        var tile = el("button", { type: "button", id: "anim-start-" + one.id, class: "anim-start", "aria-pressed": String(JSON.stringify(dressed(one).map(m.tidy)) === now), tabindex: "-1", onclick: function (event) {
          if (event.detail === 2) { m.edit(); return; }
          m.settle();
          m.lines = dressed(one); m.cur = 0; m.picked = 0; m.chosen = []; m.px = 0;
          tiles.forEach(function (some_) { some_.setAttribute("aria-pressed", String(some_ === tile)); some_.tabIndex = some_ === tile ? 0 : -1; });
          m.changed("", "all");
        } }, [paper.canvas, el("span", { text: one.name })]);
        paper.canvas.pen = paper.pen; paper.canvas.example = one;
        draw.observe(paper.canvas);
        m.tryOut(tile, function () { return dressed(one); }, "");
        tiles.push(tile); box.appendChild(tile);
      });
      return box.children.length ? m.group(some || words.length ? "" : t("animation.group." + id), [box]) : null;
    }).filter(Boolean);
    var first = tiles.filter(function (tile) { return tile.getAttribute("aria-pressed") === "true"; })[0] || tiles[0];
    if (first) first.tabIndex = 0;
    tiles.forEach(function (tile, at) {
      tile.addEventListener("keydown", function (event) {
        if (event.key === " ") { event.preventDefault(); tile.click(); return; }
        var to = tiles[{ ArrowRight: at + 1, ArrowLeft: at - 1, Home: 0, End: tiles.length - 1 }[event.key]];
        if (event.key === "ArrowDown" || event.key === "ArrowUp") { // the nearest one in the row below or above
          var here = tile.getBoundingClientRect(), down = event.key === "ArrowDown", best = Infinity;
          tiles.forEach(function (one) { var box = one.getBoundingClientRect(), far = down ? box.top - here.top : here.top - box.top, off = far * 4 + Math.abs(box.left - here.left); if (far > 8 && off < best) { best = off; to = one; } });
          if (!to && !down) { event.preventDefault(); document.getElementById("anim-search").focus(); return; }
        }
        if (!to || event.ctrlKey || event.altKey || event.metaKey) return;
        event.preventDefault();
        tiles.forEach(function (one) { one.tabIndex = one === to ? 0 : -1; });
        to.focus();
      });
    });
    if (!pages_.length) return [el("p", { class: "anim-hint anim-nothing", text: t("ui.animation.examples.nothing") })];
    return [m.hint(t(written().length ? "ui.animation.examples.keep" : "ui.animation.examples.choose"))].concat(pages_);
  }

  Object.assign(m, {
    searchBox: searchBox, groupChips: groupChips, startsPage: startsPage
  });
}
