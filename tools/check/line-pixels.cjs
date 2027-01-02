"use strict";

// The line of the page, pixel by pixel (used by web-line-acceptance.cjs and wiki-site-acceptance.cjs). Borders, masks and strokes round in their own ways on a
// display scaled to 125 or 150 %, and Playwright's deviceScaleFactor does not show it: the browser has to run at the real scale
// (--force-device-scale-factor, and a page without a viewport of its own).
//
// A picture is taken of the line alone, in colours made for looking: lit red, plain blue, the thin rest green, all else black.
// What the page says it draws (the ways and rings of every sheet, js/shell-wire.js) is laid over that:
//   missing   a pixel that lies wholly inside a stroke and is not full
//   stray     a pixel that is not near any stroke and is not empty; the window's own scrollbar is none
//   gap       a pixel of the view that is chosen, or of the clock, or between them and the line around them, and has neither the
//             line nor their ground
//   uneven    what slides in the switch is not as far from its frame on three sides
//   loose     a lit pixel that one does not get to from the clock, or on the public Wiki from the name
//   crooked   a stretch that is neither level, upright nor at 45°
// A second picture, with the page's own colours, is compared with the page as it is: nothing lies over the line (covered),
// it does not jump from one colour into another (jump), and no pixel of something else is between it and
// what is beside it (slit). In it the ground of the two goes away little by little towards the side that is open (hard).

// The same page with only the line on it. What is typed in stays there unseen: hidden it would lose the keyboard, and an open
// search its line.
var ALONE = "body * { transition: none !important; } body *:not(input, textarea) { visibility: hidden !important; } input, textarea { visibility: visible !important; opacity: 0 !important; } .wire, .wire * { visibility: visible !important; } .wire [style*='hidden'], .wire [style*='hidden'] *, .look-line .wire, .look-line .wire * { visibility: hidden !important; } " + // the samples in Configs are no part of the line
  ".topbar, .list-head, #detail-back, .net-banner, .session-banner { visibility: visible !important; border-color: transparent !important; }"; // what stays while the page is scrolled under it
var TRYOUT = " html, body, .topbar, .list-head, #detail-back, .net-banner, .session-banner { background: #000 !important; color: #000 !important; } " +
  ":root, .current { --panel: #000 !important; --wire-a: #f00 !important; --wire-b: #f00 !important; --wire: #f00 !important; --warn: #f00 !important; --err: #f00 !important; --pin: #f00 !important; --flow: #f00 !important; --wire-plain: #00f !important; --muted: #00f !important; --off: #00f !important; --line: #0f0 !important; } .wire-ground { fill: #0f0 !important; }";

function wear(page, css) {
  return page.evaluate(function (css) {
    var sheet = new CSSStyleSheet();
    sheet.replaceSync(css);
    document.adoptedStyleSheets = css ? [sheet] : [];
    return new Promise(function (done) { requestAnimationFrame(function () { requestAnimationFrame(done); }); });
  }, css || "");
}
async function shoot(page) { return (await page.screenshot({ scale: "device" })).toString("base64"); }

// Runs in the page: every sheet with what it says it draws, in pixels of the screen
function declared() {
  var scale = devicePixelRatio, wide = Math.round(innerWidth * scale), high = Math.round(innerHeight * scale), sheets = [], covers = [];
  function box(node) { var b = wireBox(node); return [b.left, b.top, b.right, b.bottom]; }
  function shown(node) { return !!node && node.getClientRects().length > 0; }
  function ways(path) {
    return String(path || "").split("M").filter(Boolean).map(function (one) { return one.replace("Z", "").split("L").map(function (at) { return at.trim().split(/[ ,]+/).map(Number); }); }).filter(function (one) { return one.length > 1; });
  }
  var small = innerWidth <= 820, bar = document.querySelector(".topbar"), back = document.getElementById("detail-back"), head = document.getElementById("list-head");
  var over = small && shown(back) ? box(back)[3] : Math.max(0, box(bar)[3]);
  function add(name, holder, clip, lanes) {
    var sheet = holder && (lanes ? holder.lanes : holder.wire);
    if (!sheet || !sheet.svg || !shown(holder) || !shown(sheet.svg)) return;
    placeWire(sheet, sheet.high);
    var plain = ways(sheet.plain && sheet.plain.getAttribute("d")), tree = [];
    if (sheet.group) Array.from(sheet.group.querySelectorAll("path")).forEach(function (path) { tree = tree.concat(ways(path.getAttribute("d"))); });
    sheets.push({ name: name, x: sheet.x, y: sheet.y, clip: clip || [0, 0, wide, high], lit: sheet.lits || [], plain: plain.concat(tree), hair: ways(sheet.hair && sheet.hair.getAttribute("d")), ground: ways(sheet.ground && sheet.ground.getAttribute("d")),
      stops: (sheet.stops || []).map(function (stop) { return stop.box ? Object.assign({ round: wireLen(6) - wirePx.half }, stop) : stop; }) });
  }
  add("top", bar, [0, 0, wide, high]);
  add("menu", document.querySelector(".nav-rail"));
  var under = Math.max(0, box(bar)[3] - wirePx.thick); // the top bar lies over what goes on behind it
  add("list head", head, [0, small ? under : 0, wide, high]);
  var list = document.getElementById("list");
  if (shown(list)) { var own = box(list), top = shown(head) ? box(head)[3] : own[1]; add("list", list, [own[0], Math.max(own[1], top), own[2], Math.min(high, own[3])]); }
  add("kinds", document.querySelector(".backups-columns .list-head"));
  var files = document.getElementById("backups-groups");
  if (shown(files)) { var seat = box(files); add("files", files, [seat[0], Math.max(seat[1], small ? under : 0), seat[2], Math.min(high, seat[3])]); }
  add("wiki", document.querySelector("#help-host .wiki-search"));
  add("pages", document.querySelector("#help-host .wiki-nav"));
  add("page", document.querySelector(".columns"), [0, over, wide, high]);
  add("back", back, [0, under, wide, high]);
  add("parts", document.getElementById("stages"), [0, over, wide, high]);
  add("yaml", document.getElementById("does-yaml"), [0, over, wide, high]);
  document.querySelectorAll(".overview, .about, #backups-body, #configs-host, .config-outline, .ln-tab").forEach(function (host) { add("lanes", host, [0, over, wide, high], true); }); // js/lanes.js
  var wire = bar.wire, brand = wire.brand, name = [], stands = [], mark = document.getElementById("about-mark"), source = !wire.ways && (wire.lits || [])[0];
  if (shown(mark)) name.push(box(mark).map(function (at, side) { return at + (side < 2 ? -2 : 2); }));
  if (brand.mark) { name.push([wire.x + brand.mark.shade[0] - 9, wire.y + brand.mark.shade[1] - 9, wire.x + brand.mark.right + 3, box(bar)[3]]); if (brand.stand && brand.stand.isConnected) stands = stands.concat(ways(brand.stand.getAttribute("d"))); }
  if (brand.word) { name.push([wire.x + brand.word.left - 3, wire.y, wire.x + brand.word.right + 3, box(bar)[3]]); if (bar.classList.contains("is-lined")) stands = stands.concat(ways(brand.wordInk.lastChild.getAttribute("d"))); }
  sheets.push({ name: "name", x: wire.x, y: wire.y, clip: [0, 0, wide, high], lit: stands, plain: [], hair: [], stops: [] });
  var outline = document.querySelector("#help-host .wiki-outline-body"); // the contents of a Wiki page: a small line of its own
  if (shown(outline)) {
    var parts = outline.querySelectorAll(".wire"), all = box(outline), corner = wireBox(parts[0]), lit = getComputedStyle(parts[1]).clipPath.match(/[\d.]+(?=px)/g) || [0, 0], ring = parts[2].firstChild, at = new DOMMatrix(getComputedStyle(ring).transform);
    var way = ways(parts[0].firstChild.getAttribute("d")), top = Math.round(lit[0] * scale) + corner.top, low = corner.bottom - Math.round((lit[2] === undefined ? lit[0] : lit[2]) * scale);
    all[1] = Math.max(all[1], over);
    sheets.push({ name: "outline", own: true, x: corner.left, y: corner.top, clip: all, lit: [], plain: way, hair: [], stops: [] });
    if (low > top) sheets.push({ name: "outline", own: true, x: corner.left, y: corner.top, clip: [all[0], Math.max(all[1], top), all[2], Math.min(all[3], low)], lit: way, plain: [], hair: [], stops: [] });
    sheets.push({ name: "outline", own: true, x: corner.left, y: corner.top, clip: all, lit: [], plain: [], hair: [], stops: [{ x: at.e, y: at.f, size: 2 * ring.getAttribute("r") + wirePx.thick, class: "is-end" }] });
  }
  // the line goes around three sides of these, and the ground goes on at the fourth one: down to the edge under the tabs, or where a view stands over them to where the line comes from
  var around = wire.ways && wire.ways.around, chosen = document.querySelector(".does-views [aria-pressed=true]"), views = [];
  if (shown(chosen)) {
    var row = box(document.querySelector(".detail-tabs-row")), page = document.querySelector(".columns").wire, above = box(chosen)[3] < row[1] + 1;
    views.push({ name: "chosen", box: box(chosen), side: above ? [1, 0] : [0, 1], end: above ? page.stops[1].x + page.x + wirePx.half : row[3] });
  }
  if (around && around.length) {
    var clock = Array.from(document.querySelectorAll(".session-clock-icon, .session-clock-time, .session-clock-add svg")).filter(shown).map(box);
    views.push({ name: "clock", box: [0, 1, 2, 3].map(function (side) { return Math[side < 2 ? "min" : "max"].apply(null, clock.map(function (one) { return one[side]; })); }), side: [0, 1], end: box(bar)[3] });
  }
  Array.from(document.querySelectorAll(".list-foot, .back-to-top.is-visible, .draft-panel:not(.hidden), .configs-dock:not(.is-idle)")).filter(shown).forEach(function (node) { covers.push(box(node)); });
  if (small && shown(document.querySelector(".nav-rail"))) covers.push(box(document.querySelector(".nav-rail"))); // lies over the end of the page
  return { scale: scale, wide: wide, high: high, lane: innerWidth - document.documentElement.clientWidth >= 1 ? Math.floor(document.documentElement.clientWidth * scale) : wide, scrolled: scrollY > 0, thick: wirePx.thick, hair: wireHair(), sheets: sheets, covers: covers, name: name, views: views,
    over: over, start: around && around.length ? [Math.round((around[3][0] + around[4][0]) / 2) + wire.x, Math.floor(around[3][1]) + wire.y] : source ? [Math.floor(source[0][0]) + wire.x, Math.ceil(source[0][1]) + 1 + wire.y] : null,
    line: wire.ways ? { y: wire.y + wire.ways.west[0][1], from: wire.x + Math.min.apply(null, wire.ways.west.concat(wire.ways.east).map(function (one) { return one[0]; })), to: wire.x + Math.max.apply(null, wire.ways.east.concat(wire.ways.west).map(function (one) { return one[0]; })) } : null };
}

// Runs in an empty page: the pictures against what was declared
async function compare(input) {
  var it = input.declared, wide = it.wide, high = it.high, size = wide * high;
  async function load(data) {
    var image = new Image();
    image.src = "data:image/png;base64," + data;
    await image.decode();
    if (image.width !== wide || image.height !== high) throw new Error("the picture is " + image.width + " x " + image.height + " and the page " + wide + " x " + high);
    var canvas = document.createElement("canvas"); canvas.width = wide; canvas.height = high;
    var ink = canvas.getContext("2d", { willReadFrequently: true }); ink.drawImage(image, 0, 0);
    return ink.getImageData(0, 0, wide, high).data;
  }
  var KINDS = [["lit", 0], ["plain", 2], ["hair", 1]], wrong = {}, maps = {}, SLANT = Math.SQRT1_2;
  function say(what, x, y, more) { var one = wrong[what] || (wrong[what] = { count: 0, at: [] }); one.count++; if (one.at.length < 5) one.at.push([x, y].concat(more === undefined ? [] : more)); }
  KINDS.forEach(function (kind) { maps[kind[0]] = { need: new Uint8Array(size), may: new Uint8Array(size) }; });

  function each(clip, left, top, right, bottom, call) {
    left = Math.max(0, clip[0], Math.floor(left)); top = Math.max(0, clip[1], Math.floor(top)); right = Math.min(wide, clip[2], Math.ceil(right)); bottom = Math.min(high, clip[3], Math.ceil(bottom));
    for (var y = top; y < bottom; y++) for (var x = left; x < right; x++) call(x, y, y * wide + x);
  }
  function stroke(map, sheet, way, thick) {
    var half = thick / 2;
    way.forEach(function (to, at) {
      if (!at) return;
      var ax = way[at - 1][0] + sheet.x, ay = way[at - 1][1] + sheet.y, bx = to[0] + sheet.x, by = to[1] + sheet.y, dx = bx - ax, dy = by - ay, long = Math.hypot(dx, dy);
      if (!long) return;
      var straight = Math.abs(dx) < .01 || Math.abs(dy) < .01, edge = straight ? .5 : SLANT;
      if (!straight && Math.abs(Math.abs(dx) - Math.abs(dy)) > .02 && sheet.name !== "name") say("crooked", ax, ay, [sheet.name, dx, dy]);
      each(sheet.clip, Math.min(ax, bx) - half - 2, Math.min(ay, by) - half - 2, Math.max(ax, bx) + half + 2, Math.max(ay, by) + half + 2, function (x, y, i) {
        var px = x + .5 - ax, py = y + .5 - ay, along = (px * dx + py * dy) / long, off = Math.abs(px * dy - py * dx) / long;
        if (along >= edge - .01 && along <= long - edge + .01 && off <= half - edge + .01) map.need[i] = 1;
        if (along > -edge && along < long + edge && off < half + edge - .01) map.may[i] = 1;
      });
      if (at < way.length - 1) each(sheet.clip, bx - half - 2, by - half - 2, bx + half + 2, by + half + 2, function (x, y, i) { if (Math.hypot(x + .5 - bx, y + .5 - by) < half * 1.42 + SLANT) map.may[i] = 1; }); // the corner of a bend
    });
  }
  function fromBox(box, r, x, y) { // how far it is from the edge of a rectangle with round corners, less than 0 inside of it, and how far a pixel there reaches
    var side = Math.abs(x - (box[0] + box[2]) / 2) - (box[2] - box[0]) / 2 + r, high = Math.abs(y - (box[1] + box[3]) / 2) - (box[3] - box[1]) / 2 + r, bend = side > 0 && high > 0;
    return { far: (bend ? Math.hypot(side, high) : Math.max(side, high)) - r, edge: bend ? SLANT : .5, less: bend ? .1 : -.01 };
  }
  var knobs = new Uint8Array(size), across = new Uint8Array(size), pins = new Uint8Array(size), says = new Uint8Array(size); // says: a ring whose colour says something, that a run failed or a version is kept
  // The bars that stay lie over the page, and in each of the three the rings over the strokes, of which they hide what is inside of them
  [function (name) { return !/^(back|top|name)$/.test(name); }, function (name) { return name === "back"; }, function (name) { return /^(top|name)$/.test(name); }].forEach(function (its) {
    var layer = it.sheets.filter(function (sheet) { return its(sheet.name); });
    layer.forEach(function (sheet) {
      sheet.lit.forEach(function (way) { stroke(maps.lit, sheet, way, it.thick); });
      sheet.plain.forEach(function (way) { stroke(maps.plain, sheet, way, it.thick); });
      sheet.hair.forEach(function (way) { stroke(maps.hair, sheet, way, it.hair); });
    });
    layer.forEach(rings);
  });
  function rings(sheet) {
    sheet.stops.forEach(function (stop) {
      if (stop.box) { // the switch: its frame, and what slides in it
        var room = [0, 1, 2, 3].map(function (side) { return Math.abs(stop.knob[side] - stop.box[side]); }), near = Math.min(room[0], room[2]);
        if (Math.abs(near - room[1]) > .01 || Math.abs(near - room[3]) > .01 || stop.knob.some(function (at, side) { var place = at + (side % 2 ? sheet.y : sheet.x); return Math.abs(place - Math.round(place)) > .01; })) say("uneven", stop.x + sheet.x, stop.y + sheet.y, room);
        var map = maps[stop.class === "is-plain" ? "plain" : "lit"], thin = it.thick / 2;
        each(sheet.clip, stop.box[0] + sheet.x - thin - 2, stop.box[1] + sheet.y - thin - 2, stop.box[2] + sheet.x + thin + 2, stop.box[3] + sheet.y + thin + 2, function (x, y, i) {
          var to = fromBox(stop.box, stop.round, x + .5 - sheet.x, y + .5 - sheet.y), knob = fromBox(stop.knob, stop.corner, x + .5 - sheet.x, y + .5 - sheet.y);
          if (to.far < thin + to.edge - .01) KINDS.forEach(function (kind) { maps[kind[0]].need[i] = 0; if (to.far < -thin - to.edge) maps[kind[0]].may[i] = 0; });
          if (Math.abs(to.far) <= thin - to.edge - to.less || knob.far <= -knob.edge - knob.less) map.need[i] = 1;
          if (Math.abs(to.far) < thin + to.edge - .01 || knob.far < knob.edge - .01) map.may[i] = 1;
          if (knob.far < knob.edge) knobs[i] = 1;
        });
        return;
      }
      var r = (stop.size - it.thick) / 2, half = it.thick / 2, cx = stop.x + sheet.x, cy = stop.y + sheet.y, end = Math.max(cx, stop.right ? stop.right + sheet.x - stop.size / 2 : cx), own = stop.class === "is-plain" ? "plain" : "lit";
      each(sheet.clip, cx - r - half - 2, cy - r - half - 2, end + r + half + 2, cy + r + half + 2, function (x, y, i) {
        var px = x + .5, py = y + .5, far = Math.hypot(px < cx ? px - cx : px > end ? px - end : 0, py - cy);
        if (far < r + half + (own === "plain" ? SLANT : .01 - SLANT) && stop.class !== "is-open") KINDS.forEach(function (kind) { maps[kind[0]].need[i] = 0; if (far < r - half - SLANT) maps[kind[0]].may[i] = 0; });
        if (stop.class === "is-pin" && far < r + half + SLANT) pins[i] = 1; // a version that is kept has its colour, whether there is light on the line or not
        if (own === "plain" && sheet.name === "lanes" && far < r + half + SLANT) across[i] = 1; // the light goes on through one that is only passed
        if (Math.abs(far - r) <= half - SLANT - .1) maps[own].need[i] = 1;
        if (Math.abs(far - r) < half + SLANT) { maps[own].may[i] = 1; if (/is-(fail|warn|pin)/.test(stop.class)) says[i] = 1; }
      });
    });
  }
  it.sheets.forEach(function (sheet) { // where the ground of the view that is chosen may be
    (sheet.ground || []).forEach(function (way) {
      var across = way.map(function (at) { return at[0] + sheet.x; }), down = way.map(function (at) { return at[1] + sheet.y; });
      each(sheet.clip, Math.min.apply(null, across), Math.min.apply(null, down), Math.max.apply(null, across), Math.max.apply(null, down), function (x, y, i) { maps.hair.may[i] = 1; });
    });
  });
  function named(x, y) { return it.name.some(function (box) { return x >= box[0] && x < box[2] && y >= box[1] && y < box[3]; }); }
  function covered(x, y) { return it.covers.some(function (box) { return x >= box[0] - 1 && x < box[2] + 1 && y >= box[1] - 1 && y < box[3] + 1; }); }

  var tryout = await load(input.tryout), counts = {};
  KINDS.forEach(function (kind, place) {
    var map = maps[kind[0]], channel = kind[1], over = KINDS.slice(0, place).map(function (one) { return maps[one[0]].may; }), seen = 0;
    for (var i = 0; i < size; i++) {
      var ink = tryout[4 * i + channel], x = i % wide, y = (i - x) / wide;
      if (map.need[i] && !over.some(function (may) { return may[i]; })) { seen++; if (ink < 250) say("missing", x, y, [kind[0], ink]); }
      if (ink > 12 && !map.may[i] && x < it.lane && !(channel === 0 && named(x, y))) say("stray", x, y, [kind[0], ink]);
    }
    counts[kind[0]] = seen;
  });
  it.views.forEach(function (one) { // from its middle to each side until the line comes, on every row and every column of it
    var view = one.box, mid = [Math.round((view[0] + view[2]) / 2), Math.round((view[1] + view[3]) / 2)], ends = [], from = one.name === "clock" ? 0 : it.over;
    for (var y = view[1]; y < view[3]; y++) ends.push([mid[0], y, -1, 0], [mid[0], y, 1, 0]);
    for (var x = view[0]; x < view[2]; x++) ends.push([x, mid[1], 0, -1], [x, mid[1], 0, 1]);
    counts[one.name] = 0;
    ends.forEach(function (way) {
      var open = way[2] === one.side[0] && way[3] === one.side[1];
      for (var x = way[0], y = way[1], bare = []; x >= 0 && x < wide && y >= from && y < high; x += way[2], y += way[3]) {
        var i = 4 * (y * wide + x), line = tryout[i] + tryout[i + 2], far = Math.max(view[0] - x, x - view[2], view[1] - y, y - view[3]);
        if (open ? (way[2] ? x : y) >= one.end : line > 250) { bare.forEach(function (at) { say("gap", at[0], at[1], [one.name, at[2]]); }); return; }
        if (far > 40 * it.scale) { say("gap", x, y, [one.name, "no line at this side"]); return; }
        counts[one.name]++;
        if (line + tryout[i + 1] < 250) bare.push([x, y, line + tryout[i + 1]]);
      }
    });
  });

  if (it.start) { // from the clock along everything that is lit
    var reached = new Uint8Array(size), stack = [it.start[1] * wide + it.start[0]];
    if (it.scrolled) for (var x = 0; x < wide; x++) stack.push(it.over * wide + x); // what comes out from under the bar that stays is joined there
    if (it.start[1] < 0) { stack.shift(); for (var x = 0; x < wide; x++) stack.push(x); } // the bar has gone away with the page: from the edge of the window
    while (stack.length) {
      var at = stack.pop();
      if (at < 0 || at >= size || reached[at] || tryout[4 * at] < 128 && !across[at]) continue;
      reached[at] = 1;
      var column = at % wide;
      for (var down = -1; down <= 1; down++) for (var side = -1; side <= 1; side++) if (column + side >= 0 && column + side < wide) stack.push(at + down * wide + side);
    }
    var own = it.sheets.filter(function (sheet) { return sheet.own; }).map(function (sheet) { return sheet.clip; });
    for (var i = 0; i < size; i++) if (maps.lit.need[i] && !reached[i] && !knobs[i] && !pins[i] && !own.some(function (box) { var x = i % wide, y = (i - x) / wide; return x >= box[0] && x < box[2] && y >= box[1] && y < box[3]; })) say("loose", i % wide, Math.floor(i / wide));
  }

  if (input.alone && input.page) {
    var alone = await load(input.alone), page = await load(input.page), need = maps.lit.need;
    function apart(a, i, b, j) { return Math.max(Math.abs(a[4 * i] - b[4 * j]), Math.abs(a[4 * i + 1] - b[4 * j + 1]), Math.abs(a[4 * i + 2] - b[4 * j + 2])); }
    var step = 0;
    for (var i = 0; i < size; i++) {
      if (!need[i]) continue;
      var x = i % wide, y = (i - x) / wide;
      if (!covered(x, y) && apart(alone, i, page, i) > 9) say("covered", x, y, [apart(alone, i, page, i)]);
      if (x + 1 < wide && need[i + 1] && !says[i] && !says[i + 1]) { step = Math.max(step, apart(alone, i, alone, i + 1)); if (apart(alone, i, alone, i + 1) > 26) say("jump", x, y, [apart(alone, i, alone, i + 1)]); }
      if (y + 1 < high && need[i + wide] && !says[i] && !says[i + wide]) { step = Math.max(step, apart(alone, i, alone, i + wide)); if (apart(alone, i, alone, i + wide) > 26) say("jump", x, y, [apart(alone, i, alone, i + wide)]); }
    }
    counts.step = step;
    it.views.forEach(function (one) { // in the middle of it, from the closed side to the open one: how far the ground is from the colour of the page, which is beyond the line
      var level = one.side[0] === 1, begins = level ? one.box[0] : one.box[1], other = Math.round(level ? (one.box[1] + one.box[3]) / 2 : (one.box[0] + one.box[2]) / 2), seen = [], out = begins;
      function on(at) { return level ? other * wide + at : at * wide + other; }
      function line(at) { return tryout[4 * on(at)] + tryout[4 * on(at) + 2] > 12; }
      while (out > 0 && !line(out)) out--;
      while (out > 0 && line(out)) out--;
      if ((level ? other : out) < (one.name === "clock" ? 1 : it.over + 1) || (level ? other : one.end) > high) return; // it has gone away with the page
      for (var at = begins; at < one.end; at++) seen.push(apart(alone, on(at), alone, on(out - 1)));
      if (seen[0] < 20 || seen[seen.length - 1] > 4 || seen.some(function (value, place) { return place && (value > seen[place - 1] + 2 || value < seen[place - 1] - 6); })) say("hard", level ? one.box[0] : other, level ? other : one.box[1], [one.name].concat(seen.filter(function (value, place) { return place % 6 === 0; })));
    });
    if (it.line && it.line.y > 0 && !it.scrolled) { // along the top bar: over and under the line is the ground, or something that belongs to it
      var ground = Math.floor(it.line.y - it.thick / 2 - 4 * it.scale) * wide + Math.floor(it.line.to - 14 * it.scale);
      [Math.round(it.line.y - it.thick / 2) - 1, Math.round(it.line.y + it.thick / 2)].forEach(function (y) {
        for (var x = Math.ceil(it.line.from), many = 0; x < Math.floor(it.line.to); x++) {
          var i = y * wide + x, free = maps.lit.may[i] || maps.plain.may[i] || maps.hair.may[i] || named(x, y) || covered(x, y);
          many = free || apart(page, i, page, ground) <= 3 ? 0 : many + 1;
          if (many > it.hair) say("slit", x, y, [apart(page, i, page, ground)]); // the thin lines between the columns end at it
        }
      });
    }
    if (wrong.covered && wrong.covered.count < 3) delete wrong.covered; // where a bend begins the browser may round one pixel in two ways
  }
  return { wrong: wrong, counts: counts };
}

// Looks at the page as it is now. empty: a blank page of the same browser, where the pictures are taken apart.
exports.look = async function (page, empty, how) {
  how = how || {};
  var shot = how.colours === false ? null : await shoot(page);
  await wear(page, ALONE);
  var alone = shot ? await shoot(page) : null;
  await wear(page, ALONE + TRYOUT);
  var tryout = await shoot(page), it = await page.evaluate(declared);
  await wear(page, "");
  var got = await empty.evaluate(compare, { declared: it, tryout: tryout, alone: alone, page: shot });
  got.declared = it;
  return got;
};

// How many pixels of two pictures are not the same, by how much at the most (red, green and blue together), and where the first ones are. 0 when all are.
// soft: a pixel away is the same. On Linux the letters of what has been moved or faded stand a part of a pixel beside where they were, and what lies in the middle between two
// pixels is rounded to the one or the other. So the mean around each pixel is compared with those of its neighbours, and the paler edge of a letter (up to 60 of 765) is let pass,
// for a page full of text has thousands of them. What is missing, or further away, still counts
exports.differ = async function (empty, one, other, soft) {
  var got = await empty.evaluate(async function (two) {
    async function load(data) { var image = await createImageBitmap(await (await fetch("data:image/png;base64," + data)).blob()), canvas = new OffscreenCanvas(image.width, image.height), ink = canvas.getContext("2d"); ink.drawImage(image, 0, 0); return ink.getImageData(0, 0, image.width, image.height); }
    var a = await load(two[0]), b = await load(two[1]), count = 0, most = 0, at = [];
    if (a.width !== b.width || a.height !== b.height) return { count: a.data.length, most: 765, at: [a.width, a.height, b.width, b.height] };
    if (two[2]) return softly(a, b);
    function means(image) { // of the 5 x 5 pixels around each one, times 25
      var wide = image.width, high = image.height, all = [];
      for (var c = 0; c < 3; c++) {
        var sum = new Int32Array((wide + 1) * (high + 1)), mean = new Int32Array(wide * high);
        for (var y = 0; y < high; y++) for (var x = 0, row = 0; x < wide; x++) { row += image.data[(y * wide + x) * 4 + c]; sum[(y + 1) * (wide + 1) + x + 1] = sum[y * (wide + 1) + x + 1] + row; }
        for (y = 2; y < high - 2; y++) for (x = 2; x < wide - 2; x++) mean[y * wide + x] = sum[(y + 3) * (wide + 1) + x + 3] - sum[(y - 2) * (wide + 1) + x + 3] - sum[(y + 3) * (wide + 1) + x - 2] + sum[(y - 2) * (wide + 1) + x - 2];
        all.push(mean);
      }
      return all;
    }
    function softly(a, b) {
      var wide = a.width, high = a.height, one = means(a), other = means(b);
      for (var y = 3; y < high - 3; y++) for (var x = 3; x < wide - 3; x++) {
        var i = y * wide + x, least = Infinity;
        for (var near of [0, -1, 1, -wide, wide, -wide - 1, -wide + 1, wide - 1, wide + 1]) {
          least = Math.min(least, (Math.abs(one[0][i] - other[0][i + near]) + Math.abs(one[1][i] - other[1][i + near]) + Math.abs(one[2][i] - other[2][i + near])) / 25);
          if (least <= 60) break;
        }
        if (least > 60) { count++; most = Math.max(most, Math.round(least)); if (at.length < 6) at.push([x, y]); }
      }
      return { count: count, most: most, at: at };
    }
    for (var i = 0; i < a.data.length; i += 4) {
      var far = Math.abs(a.data[i] - b.data[i]) + Math.abs(a.data[i + 1] - b.data[i + 1]) + Math.abs(a.data[i + 2] - b.data[i + 2]);
      if (far > 6) { count++; most = Math.max(most, far); if (at.length < 6) at.push([(i / 4) % a.width, Math.floor(i / 4 / a.width)]); }
    }
    return { count: count, most: most, at: at };
  }, [one.toString("base64"), other.toString("base64"), !!soft]);
  return got.count ? got : 0;
};

// The line while a colour runs through it is the same line: nothing of it is missing or added on the way. times: the moments, in ms
exports.running = async function (page, empty, level, times) {
  await wear(page, ALONE + TRYOUT);
  var rest = await shoot(page), worst = { count: 0 };
  for (var tries = 0; tries < 20; tries++) { // at rest: on a slow computer the steps before may still be on their way
    await page.waitForTimeout(300);
    var again = await shoot(page), same = again === rest;
    rest = again;
    if (same) break;
  }
  await page.evaluate(function (level) {
    var own = setPower;
    window.setPower = function () {};
    own(level);
    window.held = document.getAnimations().filter(function (one) { return one.effect.target.closest(".wire"); });
    held.forEach(function (one) { one.pause(); });
    window.powerOf = own;
  }, level);
  for (var time of times) {
    await page.evaluate(function (time) { held.forEach(function (one) { one.currentTime = time; }); }, time);
    var got = await against(50);
    if (got.count >= 60) got = await against(300); // a slow computer may not have painted it yet: what is really wrong is so the second time as well
    if (got.count > worst.count) { worst = got; worst.time = time; }
  }
  async function against(wait) {
    await page.waitForTimeout(wait);
    return empty.evaluate(async function (two) {
      async function load(data) { var image = new Image(); image.src = "data:image/png;base64," + data; await image.decode(); var canvas = document.createElement("canvas"); canvas.width = image.width; canvas.height = image.height; var ink = canvas.getContext("2d"); ink.drawImage(image, 0, 0); return ink.getImageData(0, 0, image.width, image.height); }
      var a = await load(two[0]), b = await load(two[1]), count = 0, most = 0, at = [];
      for (var i = 0; i < a.data.length; i += 4) { var far = Math.abs(a.data[i] - b.data[i]); if (far > most) most = far; if (far > 60) { count++; if (at.length < 6) at.push([(i / 4) % a.width, Math.floor(i / 4 / a.width), a.data[i], b.data[i]]); } }
      return { count: count, most: most, at: at };
    }, [rest, await shoot(page)]);
  }
  var ran = await page.evaluate(function () { var many = held.length; if (current) current.finish(); window.setPower = powerOf; return many; });
  await wear(page, "");
  return { ran: ran, worst: worst };
};
