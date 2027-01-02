// The line changes colour with the session's clock. The new colour leaves the clock like a current: around it and along the top
// bar both ways, into the name, and down every branch when it comes to that one, on to the last ring. When it has got everywhere
// the colours of the page itself change (data-power on the root, css/tokens.css), and nothing of the picture changes with that.
var CURRENT_SPEED = .7; // CSS pixels in a ms
var CURRENT_LONGEST = 2800; // ms: on a large screen it runs faster and not longer
var current = null;

function setPower(level) {
  var root = document.documentElement, now = root.dataset.power || "ok", bar = document.querySelector(".topbar.is-lined"), top = bar && bar.wire;
  if (current ? current.to === level : now === level) return;
  if (current) current.finish();
  growEnd();
  if (!top || !top.ways || !top.ways.around.length || document.hidden || prefersReducedMotion() || !root.animate) { root.dataset.power = level; return; }
  current = runCurrent(level, bar, top);
}

// Something that goes along the line until it has been everywhere: a new colour, or the line itself when it grows (grow.js). Each
// piece knows how far the line goes before it gets there, so all of it moves as one. For that time a drawing stands over each
// part of the line (shell-wire.js), which comes out as far as the run has got; with to, the name of its colours, there is one more
// in the old ones, which goes away as that one comes. Nothing is written on the page before play: between two places that are asked
// for, that would have the browser lay it out anew, and in a long list that takes long.
function lineRun(to) {
  var scale = wirePx.scale, r = (wireRing(10) - wirePx.thick) / 2, copies = [], hidden = []; // copies: [the drawing, what it stands behind]
  var it = { pieces: [], longest: 0 };

  it.over = function (sheet, colours) { // one more drawing, right over that part: the new one is made first, so it is the upper one
    var svg = sheet.svg.cloneNode(false);
    svg.classList.add("current");
    if (colours) svg.setAttribute("data-to", colours);
    copies.push([svg, sheet.svg]);
    return svg;
  };
  it.hide = function (nodes) { hidden = hidden.concat(nodes); };
  it.clear = function () {
    hidden.forEach(function (one) { one.style.visibility = ""; });
    copies.forEach(function (one) { one[0].remove(); });
  };
  it.ink = function (sheet) {
    var ink = { now: it.over(sheet, to) };
    if (to) { ink.was = it.over(sheet); ink.old = sheet.shade.paint; }
    ink.paint = to ? sheet.shade.copy(ink.now) : sheet.shade.paint;
    it.hide([sheet.lit].concat(to ? Array.prototype.slice.call(sheet.rings.querySelectorAll(".is-end, .is-open")) : [sheet.plain, sheet.hair, sheet.rings]));
    return ink;
  };

  // A way that changes from its beginning on. at: how far the run has come when it gets there. seen: how much of it is on the screen
  // kind: the class of one that is not lit
  it.way = function (ink, way, at, seen, clip, kind) {
    var d = wireWay(way), one = { at: at, long: wireLong(way), line: wirePart("path", kind ? { class: kind, d: d } : { class: "wire-lit", d: d, stroke: ink.paint }, ink.now) };
    if (kind) ink.now.insertBefore(one.line, ink.now.firstChild); // under what is lit
    if (kind === "wire-hair") one.line.setAttribute("stroke-width", wireHair());
    if (!kind) one.head = wirePart("path", { class: "current-head", d: d }, ink.now);
    if (ink.old) one.was = wirePart("path", { class: "wire-lit", d: d, stroke: ink.old }, ink.was);
    if (clip) [one.line, one.head, one.was].forEach(function (path) { if (path) path.setAttribute("clip-path", clip); });
    it.pieces.push(one);
    it.longest = Math.max(it.longest, at + (seen === null ? one.long : seen)); // what cannot be seen does not make the rest wait
    return one;
  };
  it.light = function (ink, stop, at, keeps) { // over the lines, which go on inside of a ring unseen
    if (keeps) { if (at !== null) wireStop(stop, ink.paint, ink.now); return; } // it hides what is in it of the line that comes to it
    var rings = [ink.old, ink.paint].map(function (paint) { return paint && wireStop(stop, paint, ink.now); });
    it.pieces.push({ at: at, ring: rings[1], was: rings[0], wide: !!stop.box });
  };

  // The ground in what the line goes around: the new colour comes in it while the run goes by. It lies under the line, and so do these
  it.ground = function (sheet, at, long) {
    var two = [to, null].map(function (colours) {
      var one = wirePart("g", colours ? { class: "current", "data-to": colours } : { class: "current" }), paint = colours ? sheet.glow.copy(one) : sheet.glow.paint;
      one.appendChild(sheet.ground.cloneNode(false)).setAttribute("fill", paint);
      copies.push([one, sheet.ground]);
      return one;
    });
    it.hide([sheet.ground]);
    it.pieces.push({ at: at, long: long, ground: two[0], was: two[1] });
  };

  // All of a sheet. Its first way begins where the run is at, the others where they leave one of those before. A new colour is only for what is lit.
  // hangs: the place of a thin one that nothing goes over, from which it goes to both sides
  it.part = function (sheet, at, hangs) {
    if (!sheet || !sheet.lits || !sheet.svg.parentNode) return null;
    var ways = sheet.lits.map(function (way) { return { way: way }; });
    if (!to) ["plain", "hair"].forEach(function (kind) { wireWays(sheet[kind].getAttribute("d")).forEach(function (way) {
      var y = way[0][1], x = kind !== "hair" || y !== way[1][1] ? null : ways.length ? wireAt(ways[0].way, y - wirePx.half) : hangs; // a thin one that the line crosses, or turns into, goes to both sides from there
      (typeof x !== "number" ? [way] : [[[x, y], way[0]], [[x, y], way[1]]]).forEach(function (way) { ways.push({ way: way, kind: "wire-" + kind }); });
    }); });
    if (!ways.length) return null;
    placeWire(sheet, sheet.high);
    var ink = it.ink(sheet);
    function on(place) { // how far the run has come at a place of this sheet, or null where none of its ways goes
      for (var i = 0; i < ways.length && ways[i].at !== undefined; i++) { var far = wireFar(ways[i].way, place); if (far !== null) return ways[i].at + far; }
      return null;
    }
    ways.forEach(function (one, place) {
      var seen = place ? null : wireSeen(sheet, one.way), from = place ? on(one.way[0]) : at, end = from === null ? on(one.way[one.way.length - 1]) : null;
      if (end !== null) { one.way = one.way.slice().reverse(); from = end; } // it goes the other way
      one.at = from === null ? at + wireTo(ways[0].way, one.way[0][1] - wirePx.half, 1) : from;
      it.way(ink, one.way, one.at, seen, null, one.kind);
    });
    if (to && sheet.within && !sheet.within.plain) it.ground(sheet, on(sheet.within.way[0]) || at, wireLong(sheet.within.way));
    sheet.stops.forEach(function (stop) {
      var far = on([stop.x, stop.y]);
      if (to && (stop.class === "is-plain" || stop.class === "is-warn")) { it.light(ink, stop, far, true); return; } // it has a colour of its own, and keeps it
      var last = ways.filter(function (one) { // where nothing goes under it, one of them ends at it
        var end = one.way[one.way.length - 1];
        return Math.abs(end[0] - stop.x) < r + 1 && Math.abs(end[1] - stop.y) < r + 1;
      })[0] || ways[0];
      it.light(ink, stop, far === null ? last.at + wireLong(last.way) : far - (stop.box ? (stop.box[3] - stop.box[1]) / 2 : r));
    });
    return ways[0].way;
  };

  // The branch into the list, and in that to the open definition: it goes on there where one of the ways in its head comes to the edge
  it.list = function (at) {
    var head = wireOf("#list-head"), tree = wireOf("#list");
    it.part(head, at);
    if (!head || !head.goes || !tree || !tree.lits || !tree.lits.length) return at;
    var edge = [head.goes[0] + head.x - tree.x, head.goes[1] + head.y - tree.y];
    head.lits.forEach(function (way, place) {
      var far = wireFar(way, head.goes) || wireFar(way, [head.goes[0], head.goes[1] - wirePx.half]);
      if (far) at = (place ? at + (wireFar(head.lits[0], way[0]) || 0) : at) + far;
    });
    it.part(tree, at - (wireFar(tree.lits[0], edge) || 0));
    return at;
  };

  // The page of a definition from the account on, and what its open tab holds from the ring under that on. Where the page has been
  // scrolled that hangs from the bar over it, on a narrow screen from the way back. reach: how far the run has come at a place of the
  // top bar. Says which ways it took.
  it.page = function (at, reach) {
    var page = wireOf(".columns"), back = wireOf("#detail-back"), does = doesHolder();
    if (!page || !page.stop) return [];
    var rest = to || page.on ? [] : wireWays(page.plain.getAttribute("d")), main = page.lits[0].concat(rest.length ? rest[0].slice(1) : []), took = [{ sheet: page, way: main, at: at }];
    var wide = window.innerWidth > 820, first = null, hangs = null, from = at + wireLong(main) + 2 * r;
    does = does && does.wire;
    if (does && does.way && (!to || does.lits.length)) {
      placeWire(does);
      first = to ? does.lits[0] : does.way;
      var bar = document.querySelector(".topbar"), low = wireBox(wide || !back ? bar : back.svg.parentNode).bottom - does.y, cross = wireAt(first, low);
      if (first[0][1] <= low) { // where it ends above that, too, what is seen begins there
        from = (wide ? reach((cross === null ? first[first.length - 1][0] : cross) + does.x - bar.wire.x) : to && barAway() ? 0 : at) - (cross === null ? wireLong(first) : wireFar(first, [cross, low]));
        if (cross !== null && !wide) hangs = cross + does.x;
      }
    }
    it.part(page, at);
    if (back) { placeWire(back); it.part(back, at, hangs === null ? null : hangs - back.x); }
    if (!first) return took;
    it.part(does, from);
    return took.concat({ sheet: does, way: first, at: from });
  };

  // Backups: under the two kinds of files, and on down to the file that is open
  it.files = function (at) {
    var head = wireOf(".backups-columns .list-head"), list = wireOf("#backups-groups"), way = it.part(head, at);
    if (!way || !list || !list.svg.parentNode) return;
    placeWire(list, list.high);
    it.part(list, at + wireTo(way, wireBox(head.svg.parentNode).bottom - head.y - wirePx.cut, 1) + wirePx.cut);
  };

  // The Wiki: down the edge of its list, and from that branch the one under its search; on a narrow page there is only this one
  it.wiki = function (at) {
    var list = wireOf("#help-host .wiki-nav"), find = wireOf("#help-host .wiki-search"), way = it.part(list, at), hangs = null;
    if (!find) return;
    if (way) {
      placeWire(find);
      var low = find.svg.parentNode.getBoundingClientRect().bottom * wirePx.scale - find.y;
      hangs = way[0][0] + list.x - find.x;
      at += wireTo(way, (find.lits.length ? find.lits[0][0][1] : low) + find.y - list.y, 1);
    }
    it.part(find, at, hangs);
  };

  // Everything, from the middle of the line over the clock on. name(reach, y): what happens to the name; reach(x) is how far the run
  // has come at a place of the top bar, and y the middle of the line there
  it.all = function (bar, name) {
    var top = bar.wire, ways = top.ways, around = ways.around, start = [Math.round((around[3][0] + around[4][0]) / 2), around[3][1]], y = around[0][1], clip = "url(#wire-top-clip)";
    var west = [start, around[3], around[2], around[1]].concat(ways.west), east = [start, around[4], around[5], around[6]].concat(ways.east), ink = it.ink(top);
    function reach(x) { var far = wireFar(west, [x, y]); return far === null ? wireLong(west) : far; }
    it.way(ink, west, 0, null, clip); it.way(ink, east, 0, null, clip);
    it.ground(top, 0, wireLong(around) / 2);
    Array.prototype.forEach.call(bar.querySelectorAll('.theme-toggle[aria-pressed="true"], .select-trigger[aria-expanded="true"]'), function (tool) { // the line under one that is open
      var box = wireBox(tool), under = [[box.left - top.x + wireLen(10), y - wirePx.thick], [box.right - top.x - wireLen(10), y - wirePx.thick]];
      it.way(Object.assign({}, ink, { paint: "var(--wire-b)" }), under, wireFar(east, [under[0][0], y]) || 0, null);
    });
    top.stops.forEach(function (stop) { it.light(ink, stop, wireLong(east)); });
    name(reach, y);

    // the branches at the left, each when it gets to where that hangs, and the page from the account on
    function hung(name) { var tap = wireTaps.at[name]; return tap && tap.lit ? reach(tap.at - top.x) : null; }
    if (hung("menu") !== null) it.part(wireOf(".nav-rail"), hung("menu"));
    if (hung("kinds") !== null) it.files(hung("kinds"));
    if (hung("list") !== null) it.list(hung("list"));
    if (hung("wiki") !== null) it.wiki(hung("wiki"));
    if (hung("page") !== null) it.part((lanePage() || {}).lanes, hung("page"));
    it.page(wireLong(east) + (wireRing(10) - wirePx.thick) / 2, reach);
  };

  // began: the moment on the page's own clock at which all of it begins, when that is not now
  it.play = function (speed, began) {
    var spark = wireLen(18);
    hidden.forEach(function (one) { one.style.visibility = "hidden"; });
    copies.forEach(function (one) { if (one[1].parentNode) one[1].parentNode.insertBefore(one[0], one[1].nextSibling); });
    it.pieces.forEach(function (one) {
      var delay = one.at / speed;
      function run(node, frames, time, wait) {
        var it = node.animate(frames, { duration: time, delay: delay + (wait || 0), fill: "both" });
        if (began !== undefined) it.startTime = began;
      }
      function change(node, what, from, to, time, wait) { run(node, [from, to].map(function (value) { var frame = {}; frame[what] = value; return frame; }), time, wait); }
      // there at once, and at first a little too large: so nothing is open between it and the line. With visibility in it the browser does not move it by itself, frames ahead of the line
      if (one.ring && !to && one.wide) { run(one.ring, [{ opacity: 0 }, { opacity: 1 }], 160); return; }
      if (one.ring && !to) { run(one.ring, [{ transform: "scale(0)", visibility: "hidden" }, { offset: .01, transform: "scale(1.4)", visibility: "visible" }, { transform: "scale(1)", visibility: "visible" }], 220); return; }
      if (one.ring) { change(one.ring, "opacity", 0, 1, 120); change(one.was, "opacity", 1, 0, 1, 120); return; } // the old one goes when the new one is there
      if (one.ground) { change(one.ground, "opacity", 0, 1, one.long / speed); change(one.was, "opacity", 1, 0, one.long / speed); return; }
      if (one.ink) { [one.ink, one.was].forEach(function (svg, place) { change(svg, "clipPath", one.ways[place][0], one.ways[place][1], 260); }); return; }
      var long = one.long + 2; // more than all of it, however that is counted
      one.line.style.strokeDasharray = long + " " + 2 * long;
      change(one.line, "strokeDashoffset", long, 0, one.time || long / speed);
      if (one.was) { one.was.style.strokeDasharray = long + " " + 2 * long; change(one.was, "strokeDashoffset", 0, -long, long / speed); }
      if (!one.head) return;
      one.head.style.strokeDasharray = spark + " " + 2 * (long + spark);
      change(one.head, "strokeDashoffset", spark, -long, (long + spark) / speed);
    });
  };
  return it;
}
function wireOf(what) { var node = document.querySelector(what); return node && node.wire; }
function barAway() { return document.querySelector(".topbar").getBoundingClientRect().bottom <= 0; } // on a phone the top bar goes away with the page

function runCurrent(level, bar, top) {
  var run = lineRun(level), scale = wirePx.scale, timer = null, speed;

  // the name comes out of the line: the mark from its foot up, the letters from the leg of the y to both sides
  function write(group, names, at, from, to) { // from and to: what of it has changed at first and at last, as left, top, right and bottom
    var now = run.over(top, level), was = run.over(top), copy = now.appendChild(group.cloneNode(true)), far = 9999;
    was.appendChild(group.cloneNode(true)); run.hide([group]);
    names.forEach(function (name) { top.brand.shades[name].copy(now); });
    Array.prototype.forEach.call(copy.children, function (one) {
      ["stroke", "fill"].forEach(function (key) { var value = one.getAttribute(key); if (value) one.setAttribute(key, value.replace(")", "-new)")); });
    });
    function shape(area, hole) { // the area itself, or all but that
      var points = [[area[0], area[1]], [area[2], area[1]], [area[2], area[3]], [area[0], area[3]]].map(function (one) { return [one[0] / scale, one[1] / scale]; });
      if (hole) points = [[-far, -far], [far, -far], [far, far], [-far, far], [-far, -far]].concat(points, [points[0]]);
      return "polygon(evenodd, " + points.map(function (one) { return one[0] + "px " + one[1] + "px"; }).join(", ") + ")";
    }
    run.pieces.push({ at: at, ink: now, was: was, ways: [[shape(from), shape(to)], [shape(from, true), shape(to, true)]] });
  }
  run.all(bar, function (reach, y) {
    var brand = top.brand, mark = brand.mark, word = brand.word, bottom = y + wirePx.half, room = wireLen(3);
    if (mark) write(brand.markInk, ["mark", "foot"], reach(mark.foot.x), [mark.shade[0] - 2 * room, bottom, mark.right + room, bottom], [mark.shade[0] - 2 * room, 0, mark.right + room, bottom]);
    if (word) write(brand.wordInk, ["word", "leg"], reach(word.leg), [word.leg, 0, word.leg, bottom], [word.left - room, 0, word.right + room, bottom]);
  });

  speed = Math.max(CURRENT_SPEED * scale, run.longest / CURRENT_LONGEST);
  run.play(speed);
  if (surge) surge.stale = true; // what runs along it is over the new drawings, and in the new colour

  function finish() {
    if (!current || current.finish !== finish) return;
    current = null;
    clearTimeout(timer);
    document.documentElement.dataset.power = level;
    run.clear();
  }
  timer = setTimeout(finish, run.longest / speed + 300);
  return { to: level, finish: finish };
}
