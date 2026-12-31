"use strict";

// What the settings of an animation are made of, for its creator (animation-maker.js): sliders and times, choices in a row,
// colours, sounds, and the ways to move, whose names show what they do.
// The name of a kind, written in the game's letters the way that kind looks: it says what it does without moving.
function animSign(kind, id, name) {
  var cells = animLetters([{ t: name, color: "#cbd3de" }]), n = cells.length, half = name.indexOf(" ") > 0 ? name.indexOf(" ") : n >> 1, seen = 0;
  function tint(how) { cells.forEach(function (cell, at) { if (cell.c !== " ") cell.color = how(at, seen++) || cell.color; }); }
  function dim(part) { return animMix("#0a0d12", "#cbd3de", part); }
  if (kind === "while") {
    if (id === "shine") tint(function (at) { var near = 1 - Math.abs(at - n / 2 + .5) / 3; return animMix("#8b93a1", "#ffffff", Math.max(0, near)); });
    if (id === "colors") tint(function (at) { return mcRainbowAt(at / n); });
    if (id === "wave") tint(function (at) { return dim(.4 + .6 * Math.abs(Math.cos(at / n * Math.PI * 2))); });
    if (id === "fill") tint(function (at) { return at < Math.ceil(n / 2) ? "#55ff55" : ""; });
    if (id === "sparkle") tint(function (at, nth) { return nth % 4 === 1 ? "#ffffff" : nth % 4 === 2 ? "#ffe9a8" : "#d9a520"; });
    if (id === "pulse") tint(function (at) { return dim(.38 + .62 * Math.abs(Math.cos(at / (n - 1) * Math.PI))); });
    if (id === "blink") tint(function (at) { return at < half ? "" : dim(.34); });
    if (id === "lights") tint(function (at, nth) { return nth % 2 ? "#ffb938" : "#ffffff"; });
    if (id === "glitch") tint(function (at, nth) { return nth % 5 === 1 ? "#22d3ee" : nth % 5 === 3 ? "#f05252" : ""; });
  } else {
    var going = kind === "out";
    if (id === "typewriter") { if (going) tint(function (at) { return at > n - 4 ? dim(.34) : ""; }); else cells.push({ c: "_", color: "#ffffff" }); }
    if (id === "words") tint(function (at) { return at < half ? "#ffffff" : dim(.42); });
    if (id === "sweep") tint(function (at) { var past = half + 1 - at; if (going) past = -past; return past < 0 ? dim(going && past > -2 ? .5 : .3) : animMix("#ffffff", "#aab3c0", Math.min(1, past / 3)); });
    if (id === "gather") tint(function (at) { return dim(.45 + .55 * (1 - Math.abs(at - (n - 1) / 2) / (n / 2))); });
    if (id === "scatter") tint(function (at, nth) { return nth % 3 === 1 ? dim(.34) : ""; });
    if (id === "decode") cells = cells.concat(animLetters([{ t: " " + (going ? "?#%" : "%#?"), color: "#4ade80" }]).map(function (cell, at) { cell.color = [cell.color, "#4ade80", animMix("#0a0d12", "#4ade80", .7), animMix("#0a0d12", "#4ade80", .45)][at]; return cell; }));
    if (id === "unfold") tint(function (at) { return dim(1 - .72 * Math.abs(at - (n - 1) / 2) / (n / 2)); });
    if (id === "slide") { var arrows = animLetters([{ t: going ? "<<<" : "<<<" }]); arrows.forEach(function (cell, at) { cell.color = dim([.8, .55, .32][at]); }); cells = going ? arrows.reverse().concat({ c: " ", color: "#ffffff" }, cells) : cells.concat({ c: " ", color: "#ffffff" }, arrows); }
    if (id === "fade") tint(function (at) { var part = at / (n - 1); return dim(.3 + .7 * (going ? 1 - part : part)); });
  }
  GameScreen.put(cells);
  if (kind !== "while" && id === "gather") cells.forEach(function (cell, at) { cell.x += 4 * at; });
  var paper = animPaper(GameScreen.length(cells) + 1, 16);
  GameScreen.write(paper.pen, cells, 0, 5, 1);
  return paper.canvas;
}

function animationFields(m) {
  // ---- the settings, a page for each part ------------------------------------------------------------------------------------
  function group(label, nodes) { return el("section", { class: "anim-group" }, [label ? el("h3", { text: label }) : null].concat(nodes)); }
  function hint(words) { return el("p", { class: "anim-hint", text: words }); }
  function segments(id, label, options, value, pick) {
    var box = el("div", { class: "anim-seg", role: "group", "aria-label": label });
    options.forEach(function (option) {
      box.appendChild(el("button", { type: "button", id: id + "-" + (option[2] || option[0] || "none"), text: option[1], "aria-pressed": String(option[0] === value), onclick: function (event) {
        Array.prototype.forEach.call(box.children, function (one) { one.setAttribute("aria-pressed", String(one === event.currentTarget)); });
        pick(option[0]);
      } }));
    });
    return box;
  }
  function row(label, forId, control) { return el("div", { class: "anim-row" }, [el("label", { for: forId, text: label }), control]); }
  function toggle(id, label, on, flip) {
    var button = el("button", { type: "button", id: id, class: "switch" + (on ? " on" : ""), role: "switch", "aria-checked": String(on), onclick: function () {
      on = !on; button.classList.toggle("on", on); button.setAttribute("aria-checked", String(on)); flip(on);
    } }, [el("span", { class: "switch-label", text: label }), el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })])]);
    return button;
  }
  // A time: pulled along the slider, or typed as it is meant ("2", "800ms", "5m"): the slider's end is no limit.
  function slider(id, label, low, high, step_, value, slide, after) {
    var input = el("input", { type: "range", id: id, class: "anim-range", min: String(low), max: String(high), step: String(step_), value: String(Math.min(high, value)) });
    var says = el("input", { type: "text", id: id + "-value", class: "anim-value", value: animSeconds(value), "aria-label": label, autocomplete: "off", spellcheck: "false" });
    function paint() { input.style.setProperty("--done", Math.max(0, Math.min(100, (input.value - low) / (high - low) * 100)) + "%"); }
    input.addEventListener("input", function () { value = Number(input.value); paint(); says.value = animSeconds(value); slide(value); });
    input.addEventListener("change", function () { after(); });
    says.addEventListener("focus", function () { says.select(); });
    says.addEventListener("keydown", function (event) { if (event.key === "Enter") { event.preventDefault(); says.blur(); } });
    says.addEventListener("change", function () {
      var ms = animMillis(typedTime(says.value));
      if (ms !== undefined) { value = Math.max(Math.min(low, ANIM_TICK), Math.min(ANIM_LONGEST, step_ >= 1000 ? Math.max(1000, Math.round(ms / 1000) * 1000) : animTicks(ms))); input.value = String(value); paint(); slide(value); after(); }
      says.value = animSeconds(value);
    });
    paint();
    return el("div", { class: "anim-slider" }, [el("div", { class: "anim-slider-head" }, [el("label", { for: id, text: label }), says]), input]);
  }
  function typedTime(text) { // the page's own words for seconds, minutes, hours and days, or the first letters of them
    var typed = text.trim().toLowerCase(), bare = typed.replace(/[^\d.,:]+$/, ""), rest = typed.slice(bare.length).trim();
    var unit = rest && rest !== "ms" ? [["s", t("ui.animation.seconds", { n: "" })]].concat([["s", "seconds"], ["m", "minutes"], ["h", "hours"], ["d", "days"]].map(function (one) {
      return [one[0], t("ui.overview.unit." + one[1], { count: 2 })];
    })).filter(function (one) { return one[1].replace(/\d/g, "").trim().toLowerCase().indexOf(rest) === 0; })[0] : null;
    return unit ? bare + unit[0] : text;
  }
  // How often: one more, one less, or typed.
  function stepper(id, label, low, high, value, words, set, free) { // free: a value such as %proxy_total_players% may stand there instead
    function here() { return typeof value === "number" ? value : low; }
    var says = el("input", { type: "text", id: id, class: "anim-value", value: words(value), inputmode: "numeric", "aria-label": label, autocomplete: "off", spellcheck: "false" });
    function to(next) { value = Math.max(low, Math.min(high, next)); says.value = words(value); less.disabled = value <= low; more_.disabled = value >= high; set(value); }
    var less = el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.less") + ": " + label, disabled: value <= low, onclick: function () { to(here() - 1); } }, [explorerActionIcon("minimize")]);
    var more_ = el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.animation.more") + ": " + label, disabled: value >= high, onclick: function () { to(here() + 1); } }, [explorerActionIcon("plus")]);
    says.addEventListener("focus", function () { says.select(); });
    says.addEventListener("keydown", function (event) {
      if (event.key === "Enter") { event.preventDefault(); says.blur(); }
      if (event.key === "ArrowUp" || event.key === "ArrowDown") { event.preventDefault(); to(here() + (event.key === "ArrowUp" ? 1 : -1)); }
    });
    says.addEventListener("change", function () { if (free && /%[^%\s]+%/.test(says.value)) { value = says.value.trim(); less.disabled = more_.disabled = false; set(value); return; } var typed = parseInt(says.value.replace(/\D+/g, ""), 10); if (typed) to(typed); else says.value = words(value); });
    return el("div", { class: "anim-row" }, [el("label", { for: id, text: label }), el("div", { class: "anim-stepper" }, [less, says, more_])]);
  }
  function swatch(colour, label, pick) {
    var input = el("input", { type: "color", class: "anim-swatch", value: colour, "aria-label": label, title: label });
    input.addEventListener("input", function () { pick(input.value); });
    return input;
  }
  function picker(id, label, options, value, pick) { // a select in a row
    var select = el("select", { id: id }, options.map(function (one) { return el("option", { value: one[0], text: one[1], selected: one[0] === value }); }));
    select.addEventListener("change", function () { pick(select.value); });
    return row(label, id, select);
  }
  function textBox(id, value, label, change) {
    var area = el("textarea", { id: id, class: "field-textarea", rows: "3", spellcheck: "false", "aria-label": label });
    area.value = value;
    area.addEventListener("input", function () { change(area.value); });
    return el("div", { class: "field-control" }, [textTools(area, function () { return textPlaceHere(tree.sendTo); }), area]);
  }
  function oneLine(id, value, change) { var input = el("input", { type: "text", id: id, value: value, autocomplete: "off", spellcheck: "false" }); input.addEventListener("input", function () { change(input.value); }); return input; }
  function soundRow(key, label, see_) {
    var names = animSoundNames(), now = m.line()[key] || "";
    if (now && !names.some(function (one) { return one[0] === now; })) names.push([now, now]);
    return picker("anim-" + key, label, names, now, function (id) {
      m.line()[key] = id;
      if (id) { GameSound.on(true); GameSound.play(id, 1); }
      m.changed("", see_);
    });
  }

  // The kinds of a part, by name. The name shows what it does; the mouse on it plays it on the screen.
  function kinds(part, all, now, name, label) {
    var box = el("div", { class: "anim-kinds", role: "group", "aria-label": label });
    all.forEach(function (id) {
      var change = {};
      change[part] = id;
      if (part !== "while") change[part + "-time"] = ""; else { change.cycle = ""; change.colors = ""; }
      var button = el("button", { type: "button", id: "anim-" + part + "-" + id, class: "anim-kind", "aria-pressed": String(id === now), "aria-label": name(id), title: name(id), onclick: function () {
        m.settle();
        Object.assign(m.line(), change);
        m.drawSide(); m.changed("", id === "none" && part === "out" ? "out" : part);
        var again = document.getElementById("anim-" + part + "-" + id);
        if (again) again.focus({ preventScroll: true });
      } }, [animSign(part, id, name(id))]);
      if (id !== now) m.tryOut(button, m.withChange(change), part);
      box.appendChild(button);
    });
    return box;
  }
  function quiet(id, icon, words, act, off) { return withIcon(el("button", { type: "button", id: id, class: "link anim-quiet", text: words, disabled: !!off, onclick: act }), icon); }

  Object.assign(m, {
    group: group, hint: hint, segments: segments, row: row, toggle: toggle, slider: slider, stepper: stepper,
    swatch: swatch, picker: picker, textBox: textBox, oneLine: oneLine, soundRow: soundRow, kinds: kinds, quiet: quiet
  });
}
