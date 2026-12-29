// M42: what runs along the line while its colour stays. With each press of the + at the session's clock a light leaves the clock
// and goes both ways along everything that is lit, into the name and to the last ring; pressed again and again there are as many,
// one after the other. And when a definition is turned on the current comes out of its switch, or when it is turned off what is on
// the way runs out of the line. (A new colour: current.js. The page after signing in: grow.js.)
//
// Of both only the fronts are kept: how far each of them has got. What of the line is drawn anew meanwhile is asked again where it
// goes, so nothing that is opened or turned on the way cuts them off.
var SURGE_APART = 26;  // CSS pixels between two of them at the least: nearer than that they cannot be told apart
var SURGE_FADE = 190;  // CSS pixels that a light goes on while a ring it has passed goes out again
var SURGE_LIGHT = [    // what a light is made of: how long, how strong, and how many times as thick as the line. First what shines around it
  { long: 40, light: .1, thick: 6, glow: true }, { long: 32, light: .14, thick: 4.2, glow: true }, { long: 24, light: .22, thick: 2.6, glow: true },
  { long: 112, light: .2, thick: 1 }, { long: 72, light: .3, thick: 1 }, { long: 42, light: .45, thick: 1 }, { long: 18, light: .9, thick: 1 }
];
var surge = null; // while something runs: { fronts, from the first one on; map: where they go; stale: that is to be asked again }

function surgeLine() {
  if (document.hidden || prefersReducedMotion() || growing || !surgeSource()) return;
  if (!surge) { surge = { fronts: [], map: null, stale: true, last: null, frame: 0 }; surge.frame = requestAnimationFrame(surgeStep); }
  if (!surge.fronts.length || surge.fronts[surge.fronts.length - 1] >= SURGE_APART * wirePx.scale) surge.fronts.push(0);
}
function surgeSource() { // the top bar, when the line goes around the clock in it
  var bar = document.querySelector(".topbar.is-lined"), top = bar && bar.wire;
  return top && top.ways && top.ways.around.length ? bar : null;
}
function surgeEnd() {
  if (!surge) return;
  cancelAnimationFrame(surge.frame);
  surgeClear();
  surge = null;
}
function surgeClear() {
  if (surge.map) surge.map.inks.forEach(function (ink) { ink.svg.remove(); });
  surge.map = null;
}

function surgeStep(now) {
  var gone = surge.last === null ? 0 : Math.min(RUN_FRAME, now - surge.last), scale = wirePx.scale, map;
  surge.last = now;
  if (surge.stale) {
    surgeClear();
    if (!surgeSource()) { surgeEnd(); return; }
    surge.map = surgeMap(); surge.stale = false;
  }
  map = surge.map;
  gone *= Math.max(CURRENT_SPEED * scale, map.longest / CURRENT_LONGEST); // as fast as a new colour
  surge.fronts = surge.fronts.map(function (front) { return front + gone; }).filter(function (front) { return front < map.longest + SURGE_FADE * scale; });
  if (!surge.fronts.length) { surgeEnd(); return; }
  map.inks.forEach(function (ink) { surgeDraw(ink, surge.fronts); });
  surge.frame = requestAnimationFrame(surgeStep);
}

// Where it goes: over each part of the line that is lit one drawing, with the ways in it (at: how far the light goes before it
// gets there; holes: the rings on it, inside of which it is not seen) and what it lights up as it goes by
function surgeMap() {
  var run = lineRun(true), inks = [], high = window.innerHeight * wirePx.scale;
  run.ink = function (sheet, thick) {
    var svg = sheet.svg.cloneNode(false), last = sheet.svg, ink = { svg: svg, sheet: sheet, ways: [], lit: [], drawn: [] };
    svg.classList.add("surge");
    if (current) svg.setAttribute("data-to", current.to); // it brings the new colour
    ink.under = wirePart("g", {}, svg);
    ink.paths = surgePaths(svg, thick || wirePx.thick);
    while (last.nextElementSibling && last.nextElementSibling.classList.contains("current")) last = last.nextElementSibling; // over a new colour that is on its way
    ink.after = last;
    inks.push(ink);
    return ink;
  };
  run.way = function (ink, way, at, seen, clip) {
    var marks = [0];
    for (var i = 1; i < way.length; i++) marks.push(marks[i - 1] + wireLong([way[i - 1], way[i]]));
    ink.ways.push({ way: way, at: at, marks: marks, long: marks[marks.length - 1], holes: [] });
    if (clip) ink.paths.forEach(function (path, place) { if (!SURGE_LIGHT[place].glow) path.setAttribute("clip-path", clip); });
    run.longest = Math.max(run.longest, at + (seen === null ? marks[marks.length - 1] : seen));
  };
  run.light = function (ink, stop, at) {
    var half = (stop.box ? stop.box[3] - stop.box[1] + wirePx.thick : stop.size) / 2, y = stop.y + ink.sheet.y;
    if (y < -high || y > 2 * high) return; // of a long list those that are seen, or may be while it runs
    ink.ways.forEach(function (one) {
      var far = wireFar(one.way, [stop.x, stop.y]);
      if (far !== null) one.holes.push([far - half, far + half]);
    });
    if (at !== null) ink.lit.push({ at: at, light: 0, node: wirePart("path", { class: "current-head", d: ringWay(stop), "stroke-width": wirePx.thick, opacity: 0 }, ink.svg) });
  };
  run.ground = function (sheet, at, long) {
    var ink = inks[inks.length - 1], node = ink.under.appendChild(sheet.ground.cloneNode(false));
    node.setAttribute("opacity", 0);
    ink.lit.push({ at: at, light: 0, node: node, wait: long });
  };
  // the name: up from the foot of the V to every node of the mark, and through the letters from the leg of the y to both sides
  run.all(surgeSource(), function (reach) {
    var sheet = inks[0].sheet, brand = sheet.brand, mark = brand.mark, word = brand.word;
    if (mark) (function () {
      var ink = run.ink(sheet, mark.thick), stand = wireWays(brand.stand.getAttribute("d"))[0].reverse(), at = reach(mark.foot.x), up = at + wireLong(stand), low = mark.nodes[0], tip = mark.ways[2][1];
      var onto = up + 2 * low.r + wireLong(mark.ways[1]), far = [up, up + wireLong(mark.ways[0]), 0, onto, onto + wireLong(mark.ways[3]), onto + wireLong(mark.ways[4])], beside = up + low.y - tip[1];
      far[2] = beside + wireLong(mark.ways[2]);
      [[stand, at], [mark.ways[0], up], [mark.ways[1], up], [mark.ways[2].slice().reverse(), beside], [mark.ways[3], onto], [mark.ways[4], onto]].forEach(function (one) { run.way(ink, one[0], one[1], null); });
      mark.nodes.forEach(function (node, place) {
        ink.lit.push({ at: far[place], light: 0, node: wirePart("circle", { class: "current-head", cx: node.x, cy: node.y, r: node.r, "stroke-width": mark.rim, opacity: 0 }, ink.svg) });
      });
    })();
    if (word) {
      var ink = run.ink(sheet);
      ink.sweeps = [[46, .4], [20, .8]].map(function (one, place) {
        var clip = wirePart("clipPath", { id: "surge-word-" + place }, ink.svg), letters = ink.svg.appendChild(brand.wordInk.cloneNode(true));
        letters.setAttribute("clip-path", "url(#surge-word-" + place + ")"); letters.setAttribute("opacity", one[1]);
        Array.prototype.forEach.call(letters.children, function (letter) { ["stroke", "fill"].forEach(function (what) { if (letter.hasAttribute(what)) letter.setAttribute(what, "var(--spark)"); }); });
        return { at: reach(word.leg), long: one[0], x: word.leg, clip: wirePart("path", { d: "M0 0" }, clip), high: sheet.y + 2 * word.base };
      });
    }
  });
  // the end of the line in the list is the dot of the open definition, which is none of the rings
  inks.forEach(function (ink) {
    var rows = ink.sheet.light && ink.sheet.light.rows, row = rows && rows[rows.length - 1], way = ink.ways[0], size = wireRing(8);
    if (row && row.end && way) run.light(ink, { x: row.end + size / 2, y: row.y, size: size + 2 * wirePx.thick }, way.at + way.long);
  });
  inks.forEach(function (ink) {
    ink.ways.forEach(function (one) { one.holes.sort(function (a, b) { return a[0] - b[0]; }); });
    ink.after.parentNode.insertBefore(ink.svg, ink.after.nextSibling); // not before all has been asked: the page would be laid out anew each time
  });
  return { inks: inks, longest: run.longest };
}

function surgePaths(parent, thick) { // a light is drawn with these
  return SURGE_LIGHT.map(function (one) { return wirePart("path", { class: one.glow ? "surge-glow" : "current-head", "stroke-width": one.thick * thick, "stroke-opacity": one.light }, parent); });
}

function surgeDraw(ink, fronts) {
  var scale = wirePx.scale;
  SURGE_LIGHT.forEach(function (one, place) {
    var d = ink.ways.map(function (way) {
      return fronts.map(function (front) { return surgeWay(way, front - way.at - one.long * scale, front - way.at); }).join("");
    }).join("");
    if (ink.drawn[place] === d) return;
    ink.drawn[place] = d;
    ink.paths[place].setAttribute("d", d || "M0 0");
  });
  (ink.sweeps || []).forEach(function (one) {
    one.clip.setAttribute("d", fronts.map(function (front) {
      var far = front - one.at, back = Math.max(0, far - one.long * scale);
      return far <= 0 ? "" : [[one.x + back, one.x + far], [one.x - far, one.x - back]].map(function (sides) { return "M" + sides[0] + " 0H" + sides[1] + "V" + one.high + "H" + sides[0] + "Z"; }).join("");
    }).join("") || "M0 0");
  });
  ink.lit.forEach(function (one) {
    var light = fronts.reduce(function (most, front) { return front < one.at ? most : Math.max(most, 1 - (front - one.at) / (SURGE_FADE * scale)); }, 0);
    if (light !== one.light) { one.light = light; one.node.setAttribute("opacity", light.toFixed(3)); }
  });
}

// So much of a way, from one place of it to another, without what lies inside of a ring
function surgeWay(one, from, to) {
  var d = "";
  function piece(from, to) {
    var points = [];
    if (to <= from) return;
    for (var i = 1; i < one.way.length && one.marks[i - 1] < to; i++) {
      if (one.marks[i] <= from) continue;
      if (!points.length) points.push(at(i, from));
      points.push(one.marks[i] <= to ? one.way[i] : at(i, to));
    }
    if (points.length > 1) d += wireWay(points);
  }
  function at(i, far) {
    var a = one.way[i - 1], b = one.way[i], part = (far - one.marks[i - 1]) / (one.marks[i] - one.marks[i - 1]);
    return [+(a[0] + (b[0] - a[0]) * part).toFixed(1), +(a[1] + (b[1] - a[1]) * part).toFixed(1)];
  }
  from = Math.max(0, from); to = Math.min(one.long, to);
  if (from >= to) return d;
  one.holes.forEach(function (hole) {
    if (hole[1] <= from || hole[0] >= to) return;
    piece(from, hole[0]);
    from = Math.max(from, hole[1]);
  });
  piece(from, to);
  return d;
}

// ---- a definition is turned on or off, or shown in its other view (shell-wire.js, drawPageWire) ----
// Each time is a front that leaves the switch, the newest one last in page.turns, and behind it the line is as that has made it. So
// what is on the way when it is turned off goes on to the end, and out of the line there. The two views are a switch, too: as the line
// goes over to the other one, what is behind that runs out, and then the current comes out of it and into what it shows. Such a front
// (view) begins where the line leaves the chosen view (page.out), and says nothing of what comes before that.
var TURN_SPEED = 1.2; // CSS pixels in a ms, and more in a large window: it is over in about a second
var TURN_KNOB = 100;  // ms until what slides in the switch has closed it
var TURN_VIEW = 170;  // ms until the line has gone over to the other view

function turnLine(page) { turnRuns(page, [{ on: page.on, front: page.on ? -TURN_KNOB * turnSpeed() : 0 }]); }
function turnView(page) {
  var last = page.turns[page.turns.length - 1];
  if (last && last.wait > 0) last.wait = TURN_VIEW; // chosen again before the current has come out of it
  else if (page.out && lineLit(page, page.out - 1)) turnRuns(page, [{ on: false, view: true, front: page.out }, { on: true, view: true, front: page.out, wait: TURN_VIEW }]);
  else return; // the line is not lit there, or not yet: then what comes from the switch goes on through it
  page.fresh = page.turns.length > 0;
}
function turnSpeed() { return Math.max(TURN_SPEED, (window.innerWidth + window.innerHeight) / 1500) * wirePx.scale; }

function turnRuns(page, turns) {
  var last = null;
  if (document.hidden || prefersReducedMotion()) { page.turns = []; page.fresh = false; return; }
  page.turns = page.turns.concat(turns);
  if (page.turning) return;
  page.turning = requestAnimationFrame(function step(now) {
    var time = last === null ? 0 : Math.min(RUN_FRAME, now - last), gone = time * turnSpeed(), ends;
    last = now; page.turning = null;
    if (!page.turns.length) return; // another definition has been opened, or none
    page.turns = page.turns.filter(function (one) {
      if (!(one.wait > 0)) { one.front += gone; return true; }
      one.wait -= time; one.front = page.out;
      return one.wait > 0 || lineLit(page, page.out - 1); // turned off meanwhile
    });
    if (page.fresh && yamlComes()) page.turns.forEach(function (one) { if (one.on) one.front = Math.min(one.front, page.far); }); // at the ring of the tab it waits for what it goes into
    ends = page.turns.every(function (one) { return one.front > page.whole; });
    if (ends) { page.turns = []; page.fresh = false; }
    else page.turning = requestAnimationFrame(step);
    page.draw(); if (page.does) page.does();
    drawBackWire();
  });
}
function yamlComes() { var yaml = document.getElementById("does-yaml"); return !!yaml && yaml.offsetHeight > 0 && !!yaml.querySelector(":scope > .skeleton"); }

// Whether the line is lit so far from the switch: as the last one that has come by has made it. Where none has come yet it is as it was
// before the first, but what the other view shows (fresh) has never been lit
function lineLit(page, far) {
  var turns = (page.turns || []).filter(function (one) { return !one.view || far >= page.out; }), by = null;
  if (far <= 0) return true;
  turns.forEach(function (one) { if (one.front > far && (!by || one.front <= by.front)) by = one; });
  if (by) return by.on;
  return turns.length ? !turns[0].on && !(page.fresh && far > page.far) : !!page.on;
}

// The light at the head of a current that comes: at the end of each of these ways, over the lines of the sheet and under its rings
function surgeHead(sheet, ways) {
  if (!sheet.head) { sheet.head = wirePart("g", {}); sheet.svg.insertBefore(sheet.head, sheet.rings); sheet.heads = surgePaths(sheet.head, wirePx.thick); }
  SURGE_LIGHT.forEach(function (one, place) {
    sheet.heads[place].setAttribute("d", ways.map(function (way) { return wireWay(wireCut(way, Math.max(0, wireLong(way) - wireLen(one.long)))[1]); }).join("") || "M0 0");
  });
}

// What of a way is lit and what is not, and which of the first end at the head of what comes. far: how far from the switch it begins.
// What is not lit goes on for a pixel under what is: where the two only met, that one would be half of each and paler than both
function lineParts(page, way, far) {
  var parts = { lit: [], plain: [], head: [] }, long = wireLong(way), at = 0;
  if (way.length < 2) return parts;
  (page.turns || []).map(function (one) { return one.front - far; }).filter(function (front) { return front > 0 && front < long; })
    .sort(function (a, b) { return a - b; }).concat(long).forEach(function (edge) {
      if (edge <= at) return;
      var lit = lineLit(page, far + (at + edge) / 2), under = lit ? 0 : 1, part = edge + under < long ? wireCut(way, edge + under)[0] : way;
      if (at > under) part = wireCut(part, at - under)[1];
      if (part.length > 1) parts[lit ? "lit" : "plain"].push(part);
      if (lit && edge < long && !(page.turns || []).some(function (one) { return one.wait > 0 && one.front === far + edge; })) parts.head.push(part);
      at = edge;
    });
  return parts;
}
