"use strict";

// The Configs tab, "How Weditor looks" (editor.look). A colour is written, or picked in one of two swatches (the two ends of the
// line), and over that a piece of the line shows what becomes of it, on the theme that is on now. The time in which the page grows
// can be tried on this very page.

var LOOK_TIMES = { normal: "15:00", warning: "1:45", critical: "0:20" }; // what the clock may say then

// The time a page takes to grow, in ms, or null when the text is none (WebLook.growTime)
function lookTime(text) {
  var found = /^\s*(\d+(?:\.\d+)?)\s*(ms|s)?\s*$/i.exec(String(text === null || text === undefined ? "" : text));
  if (!found || !found[2] && +found[1] !== 0) return null;
  var ms = Math.round(+found[1] * ((found[2] || "s").toLowerCase() === "s" ? 1000 : 1));
  return ms > 10000 ? null : ms;
}
function lookProblem(field, value) {
  if (field.type === "colours") return lookColours(value) ? "" : t("configs.look.colourWrong");
  return lookTime(value) === null ? t("configs.look.timeWrong") : "";
}

// What a row of these has besides its text. put(text): somebody has chosen it here. Gives what is to be called when the text is another one
function lookExtras(field, inputRow, control, input, usable, put) {
  return field.type === "colours" ? lookColourExtras(field, inputRow, control, input, usable, put) : lookTimeExtras(inputRow, input);
}

function lookColourExtras(field, inputRow, control, input, usable, put) {
  var name = LOOK_STATES[field.state], line = lookLine(field.state), swatches = [t("configs.look.from"), t("configs.look.to")].map(function (words) {
    return el("input", { type: "color", class: "look-swatch", disabled: !usable, title: words, "aria-label": t(field.label) + ", " + words });
  });
  function both(text) { // the two ends, also of auto
    var colours = lookColours(text);
    return !colours ? null : colours.length ? [colours[0], colours[colours.length - 1]] : LOOK_OWN[field.state];
  }
  swatches.forEach(function (swatch, at) {
    swatch.addEventListener("input", function () {
      var written = lookColours(input.value) || [], ends = both(input.value) || LOOK_OWN[field.state];
      // the first one picked is the colour of all of it, until the other end gets its own
      put(at ? ends[0] + " " + swatch.value : written.length === 2 ? swatch.value + " " + ends[1] : swatch.value);
    });
  });
  inputRow.insertBefore(el("span", { class: "look-swatches" }, swatches), input);
  control.insertBefore(line, inputRow);
  return function (text) {
    var ends = both(text), colours = lookColours(text);
    if (!ends) return; // being written: it stays as it was
    swatches.forEach(function (swatch, at) { swatch.value = ends[at]; });
    var own = !colours.length && LOOK.colors[field.state] === "auto", dark = own ? null : lookTones(ends, "dark"), light = own ? null : lookTones(ends, "light");
    [["--wire-a", "a", name], ["--wire", "on", name], ["--wire-b", "b", name], ["--look-ink", "ink", name]].forEach(function (one) {
      line.style.setProperty(one[0], own ? "var(--" + (name === "ok" && one[1] === "ink" ? "muted" : name + "-" + one[1]) + ")"
        : one[1] === "ink" && name === "ok" ? "var(--muted)" : "light-dark(" + light[one[1]] + ", " + dark[one[1]] + ")");
    });
  };
}

function lookTimeExtras(inputRow, input) {
  var play = withIcon(el("button", { type: "button", class: "link look-play", text: t("configs.look.play"), title: t("configs.look.playTitle"), onclick: function () { growPage(lookTime(input.value)); } }), "play");
  inputRow.insertBefore(play, input.nextSibling);
  return function (text) { play.disabled = !lookTime(text) || prefersReducedMotion(); };
}

// A piece of the line: from the left, around the clock, to its last ring
function lookLine(state) {
  var host = el("div", { class: "look-line", "aria-hidden": "true" }, [el("span", { class: "look-clock", text: LOOK_TIMES[state] })]);
  host.look = lineSheet(host, "look-" + state, true);
  watchWire(host, function () { drawLookLine(host); });
  return host;
}
function drawLookLine(host) {
  var sheet = host.look;
  if (!host.offsetHeight) return;
  placeWire(sheet);
  var all = wireBoxOn(sheet, host), box = wireBoxOn(sheet, host.firstElementChild), cut = wirePx.cut, half = wirePx.half, ring = wireRing(10);
  var low = wireOn(all.bottom - ring / 2), left = wireOn(box.left), right = wireOn(box.right), top = wireOn(box.top), end = wireOn(all.right - ring / 2);
  var around = [[left, low - cut], [left, top + cut], [left + cut, top], [right - cut, top], [right, top + cut], [right, low - cut]];
  sheet.shade.along(all.left, 0, all.right, 0);
  paintGround(sheet, { way: around, open: [[right, low - half], [left, low - half]], fade: [0, top, 0, low - half] });
  paintWire(sheet, { lit: [[[all.left, low], [left - cut, low]].concat(around, [[right + cut, low], [end, low]])] }, [endStop(end, low)]);
}
