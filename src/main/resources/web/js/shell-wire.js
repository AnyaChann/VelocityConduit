// M42: the line of the logo. It is one line, and its source is the session's clock: it goes around that and along the top bar to
// both sides. At the left it ends at the name, and its branches leave it straight down: along the edge of the menu to the open
// page, and into the list to the open definition. At the right it comes to the account and goes on down the page of that
// definition: through the switch that turns it on, around the one of its two views that is chosen, under the tabs to the open one,
// and at a small ring where their row begins down into what that holds: the parts and the actions, because those run one after the
// other, or the YAML. While the definition is off nothing goes on from its switch. A search that is opened is a branch too. It
// turns, at 45°, only where it goes to something. Nothing else has a line or a ring: a page is one place. How a new colour runs
// through it is in current.js, and what else runs along it in surge.js.
//
// Of its two colours it has the first at the left of the clock and the second at the right of it, and goes over into the other
// one on the last stretch to an end: so no two pieces of it meet in different colours. Where it lies the plain line is not
// drawn: under a slanted stroke that would show at the edge.

var wireTaps = { at: {}, first: null }; // the branches that hang from the top bar, and which of them is the last one at the left

// Says where a branch hangs from the top bar (on the screen) and whether it is lit, or that it is gone (null)
function tapWire(name, at, lit) {
  var was = wireTaps.at[name];
  if (at === null ? !was : was && was.at === at && was.lit === lit) return;
  wireTaps.at[name] = at === null ? null : { at: at, lit: lit };
  drawTopWire();
}

// How a branch begins under the bar, whose lower edge is at low. The last one at the left is where the line itself turns down;
// the menu cuts off what reaches over its side, so there the bar draws all of that turn. When the bar has gone away with the
// page the branch comes straight from the edge of the window.
function branchWay(name, x, low, gone) {
  if (gone) return [[x, low]];
  if (wireTaps.first !== name) return [[x, low - wirePx.thick]];
  var turned = low + wirePx.cut - wirePx.half;
  return name === "menu" ? [[x, turned]] : [[x + wirePx.cut, low - wirePx.half], [x, turned]];
}
function barGone(node) { return wireBox(document.querySelector(".topbar")).bottom < wireBox(node).top; }

// Where a part of the page is on a sheet. What a run goes on with is kept so: the page may be scrolled before it is there
function wireBoxOn(sheet, node) {
  var box = wireBox(node);
  return { left: box.left - sheet.x, top: box.top - sheet.y, right: box.right - sheet.x, bottom: box.bottom - sheet.y };
}

// Draws again when a part of the page gets another size, or comes into view
function watchWire(node, draw) {
  if (!node || node.wireWatched || !window.ResizeObserver) return;
  node.wireWatched = true;
  new ResizeObserver(function () { draw(); }).observe(node);
}

// What a sheet of the line holds: a thin plain rest, the plain line, the lit one, and the rings. around: it goes around something
// there, which has a ground of its own under all that
function lineSheet(holder, id, around) {
  var sheet = wireSheet(holder);
  sheet.shade = wireShade(sheet, id, "wire-from", "wire-to");
  if (around) {
    sheet.glow = wireShade(sheet, id + "-ground", "ground-from", "ground-to");
    sheet.ground = wirePart("path", { class: "wire-ground", fill: sheet.glow.paint, d: "M0 0" }, sheet.svg);
  }
  sheet.hair = wirePart("path", { class: "wire-hair" }, sheet.svg);
  sheet.plain = wirePart("path", { class: "wire-plain" }, sheet.svg);
  sheet.lit = wirePart("path", { class: "wire-lit", stroke: sheet.shade.paint }, sheet.svg);
  sheet.rings = wirePart("g", { class: "wire-rings" }, sheet.svg);
  return sheet;
}

// Writes what has changed. ways: { hair, plain } as paths, and lit: the ways of the lit line, the first one that which the others
// leave, and head: those at whose end a current is that has just come. stops: the rings, { x, y, size, class } with right for a wide one; a lit one has the colour of the line where that
// comes to it. Those of a class are one path, however many they are.
function paintWire(sheet, ways, stops) {
  var now = JSON.stringify([wirePx.scale, ways, stops]), rings = {};
  if (sheet.now === now) return;
  sheet.now = now;
  if (current) current.finish(); // it is drawn over what was here
  if (surge) surge.stale = true;
  growSoon();
  sheet.lits = ways.lit || []; sheet.stops = stops || [];
  sheet.hair.setAttribute("d", ways.hair || "M0 0"); sheet.hair.setAttribute("stroke-width", wireHair());
  sheet.plain.setAttribute("d", ways.plain || "M0 0");
  sheet.lit.setAttribute("d", sheet.lits.map(wireWay).join("") || "M0 0");
  if (sheet.head || ways.head && ways.head.length) surgeHead(sheet, ways.head || []);
  sheet.stops.forEach(function (one) { if (!one.box) rings[one.class] = (rings[one.class] || "") + ringWay(one); });
  sheet.rings.textContent = "";
  Object.keys(rings).forEach(function (kind) { wirePart("path", { class: "wire-ring " + kind, d: rings[kind], stroke: sheet.shade.paint }, sheet.rings); });
  sheet.stops.forEach(function (one) { if (one.box) wireStop(one, sheet.shade.paint, sheet.rings); });
}

// The ground of what the line goes around. It has the colour of that, begins right at it, and goes away towards the side that is
// open. way: the line there; open: the two corners at that side; fade: from where to where it goes away; plain: the line is not lit.
// null: there is none
function paintGround(sheet, within) {
  sheet.within = within;
  sheet.ground.setAttribute("d", within ? wireWay(within.way.concat(within.open)) + "Z" : "M0 0");
  if (!within) return;
  sheet.glow.along.apply(null, within.fade);
  sheet.glow.node.classList.toggle("is-plain", !!within.plain);
}

// The drawing of one ring; or of the switch of a page, which is a stop on the line as they are: its frame, and what slides in it
function wireStop(stop, paint, parent) {
  var ring = { class: "wire-ring " + stop.class, d: ringWay(stop), stroke: paint }, both;
  if (!stop.box) return wirePart("path", ring, parent);
  both = wirePart("g", {}, parent);
  wirePart("path", ring, both); wirePart("path", { class: "wire-knob " + stop.class, d: boxWay(stop.knob, stop.corner), fill: paint }, both);
  return both;
}

var RUN_LONGEST = 400; // ms
var RUN_FRAME = 34;    // ms: a frame that took longer, because the page had more to do, does not count for more, so what runs never leaps

// A line that runs on to what was opened, or back from what was closed. to: how long it is then, or where its ring is, or how much
// is still to go, or null for none; from: the same where it begins, and before it is gone, or null when it is there at once. paint(now) draws it so, and none
// for null. moving: whether it runs. Who only draws again does not say, and a run goes on then, to where its end is now. seen: what
// lies further than that is out of sight, and nothing waits for it.
function runWire(sheet, to, from, moving, paint, seen) {
  var run = sheet.run, now = run ? run.now : sheet.long;
  if (run && moving !== false && (run.to === to || (!moving && to !== null && run.to !== null))) { sheet.long = run.to = to; run.seen = seen; run.paint = paint; paint(run.now); return; }
  if (run) cancelAnimationFrame(run.frame);
  sheet.run = null; sheet.long = to;
  if (now === null || now === undefined) now = from;
  run = { to: to, now: now, seen: seen, paint: paint };
  function end() { return Math.min(run.to === null ? from : run.to, run.seen === undefined ? Infinity : Math.max(run.seen, now)); }
  if (!moving || now === null || end() === now || document.hidden || prefersReducedMotion() || document.documentElement.hasAttribute("data-no-slide")) { paint(to); return; }
  sheet.run = run;
  var time = Math.min(RUN_LONGEST, 200 + .7 * Math.abs(end() - now) / wirePx.scale), gone = 0, last = null;
  paint(now);
  run.frame = requestAnimationFrame(function step(at) {
    gone += last === null ? 0 : Math.min(RUN_FRAME, at - last); last = at;
    var part = Math.min(1, gone / time);
    run.now = part < 1 ? now + (end() - now) * (1 - Math.pow(1 - part, 3)) : run.to;
    if (part === 1) sheet.run = null; else run.frame = requestAnimationFrame(step);
    run.paint(run.now);
  });
}

// A way in two: as far as long, and what comes after that
function wireCut(way, long) {
  for (var i = 1; i < way.length; i++) {
    var from = way[i - 1], to = way[i], far = Math.sqrt(Math.pow(to[0] - from[0], 2) + Math.pow(to[1] - from[1], 2));
    if (far > long) {
      var at = [wireOn(from[0] + (to[0] - from[0]) * long / far), wireOn(from[1] + (to[1] - from[1]) * long / far)];
      return [way.slice(0, i).concat([at]), [at].concat(way.slice(i))];
    }
    long -= far;
  }
  return [way.slice(), way.slice(-1)];
}

// So much of a way that ends in a ring, on the level after its last bend: { way, ring }, where ring is null as long as it has not
// got there. The way goes on over the end that the ring is to have: one that comes back from further is seen on it, too.
function wireRun(way, long) {
  var part = wireCut(way, long)[0], end = way[way.length - 1], turned = way[way.length - 2], r = (wireRing(10) - wirePx.thick) / 2, tip = part[part.length - 1];
  var side = end[0] < turned[0] ? -1 : 1;
  if (tip[1] !== end[1] || (tip[0] - turned[0]) * side < r) return { way: part, ring: null };
  part[part.length - 1] = [tip[0] - side * r, tip[1]];
  return { way: part, ring: tip[0] };
}
function wireLong(way) {
  return way.reduce(function (long, to, at) { return at ? long + Math.sqrt(Math.pow(to[0] - way[at - 1][0], 2) + Math.pow(to[1] - way[at - 1][1], 2)) : 0; }, 0);
}

// How far along a way a place on it is, or null when it does not lie on it
function wireFar(way, place) {
  for (var i = 1, gone = 0; i < way.length; i++) {
    var from = way[i - 1], x = way[i][0] - from[0], y = way[i][1] - from[1], long = Math.sqrt(x * x + y * y), right = place[0] - from[0], down = place[1] - from[1];
    var along = long && (right * x + down * y) / long;
    if (long && Math.abs(right * y - down * x) / long <= wirePx.thick && along >= -1 && along <= long + 1) return gone + along;
    gone += long;
  }
  return null;
}

// A ring around a place on the line, or a long one around a wide number: right is where that ends. The switch has a frame there
function ringWay(stop) {
  if (stop.box) return boxWay(stop.box, wireLen(6) - wirePx.half);
  var x = stop.x, y = stop.y, r = (stop.size - wirePx.thick) / 2, end = stop.right === undefined ? x : Math.max(x, stop.right - stop.size / 2), arc = "A" + r + " " + r + " 0 0 1 ";
  return "M" + x + " " + (y - r) + "H" + end + arc + end + " " + (y + r) + "H" + x + arc + x + " " + (y - r) + "Z";
}
function boxWay(box, r) { // a rectangle with round corners: left, top, right, bottom
  var arc = "A" + r + " " + r + " 0 0 1 ";
  return "M" + (box[0] + r) + " " + box[1] + "H" + (box[2] - r) + arc + box[2] + " " + (box[1] + r) + "V" + (box[3] - r) + arc + (box[2] - r) + " " + box[3] +
    "H" + (box[0] + r) + arc + box[0] + " " + (box[3] - r) + "V" + (box[1] + r) + arc + (box[0] + r) + " " + box[1] + "Z";
}
function endStop(x, y) { return { x: x, y: y, size: wireRing(10), class: "is-end" }; }

function wireHair() { return Math.max(1, Math.floor(wirePx.scale)); } // as thick as the browser draws a border of 1px
function hairOn(at) { return Math.round(at - wireHair() / 2) + wireHair() / 2; }

// Where a way passes a height for the first time on its way down
function wireAt(way, y) {
  for (var i = 1; way && i < way.length; i++) {
    var from = way[i - 1], to = way[i];
    if (from[1] <= y && to[1] > y) return from[0] + (to[0] - from[0]) * (y - from[1]) / (to[1] - from[1]);
  }
  return null;
}

// How much of a way that goes down lies above the lower edge of the window: all of it, when it ends there
function wireSeen(sheet, way) {
  var low = window.innerHeight * wirePx.scale - sheet.y, x = wireAt(way, low);
  return x === null ? wireLong(way) : wireFar(way, [x, low]);
}

// The part of a way that lies above a height, or null when nothing of it goes on below
function wireAbove(way, y) {
  var x = wireAt(way, y);
  return x === null ? null : way.filter(function (one) { return one[1] < y; }).concat([[x, y]]);
}

// Down from one place to another. Where they do not stand under each other it goes over at 45°, half way between them.
function wireDown(from, to) {
  var far = to[0] - from[0], side = far < 0 ? -1 : 1, step = Math.min(wirePx.cut, Math.abs(far) / 2), y = wireOn((from[1] + to[1]) / 2);
  return far ? [from, [from[0], y - step], [from[0] + side * step, y], [to[0] - side * step, y], [to[0], y + step], to] : [from, to];
}

// In a bar that things scroll away under: from its line at the side to where one of them goes on below, at low
function wireOver(side, to, low) {
  var far = Math.abs(to - side), step = wirePx.cut, turn = to < side ? -step : step;
  if (!far) return [[side, low]];
  if (far < 3 * step + 2) return [[side, low - far], [to, low]];
  return [[side, low - 2 * step], [side + turn, low - step], [to - turn, low - step], [to, low]];
}

// The top bar: the name at one end, the account at the other, and in between the clock, which the line goes around.
function drawTopWire() {
  var bar = document.querySelector(".topbar"), menu = document.querySelector(".nav-rail"), sheet = bar && bar.wire;
  if (!bar) return;
  var lined = !!menu && menu.offsetHeight > 0; // signed in
  bar.classList.toggle("is-lined", lined);
  if (!sheet) {
    sheet = bar.wire = lineSheet(bar, "wire-top", true);
    sheet.clip = wirePart("rect", {}, wirePart("clipPath", { id: "wire-top-clip" }));
    sheet.svg.insertBefore(sheet.clip.parentNode, sheet.svg.firstChild); // Safari goes through a drawing in its order, and leaves out what is cut by something that it has not come to yet
    sheet.focus = wirePart("path", { class: "wire-focus" }, sheet.svg);
    // what is under the bar's edge belongs to the branch, which may stay when the bar has gone away with the page
    [sheet.plain, sheet.lit].forEach(function (line) { line.setAttribute("clip-path", "url(#wire-top-clip)"); });
    [bar, bar.querySelector(".topbar-tools"), document.getElementById("nav-back"), document.getElementById("topbar-section")].forEach(function (node) { watchWire(node, drawTopWire); });
  }
  placeWire(sheet);
  var box = wireBox(bar), half = wirePx.half, cut = wirePx.cut, y = box.bottom - sheet.y - half, right = box.right - sheet.x, left = box.left - sheet.x;
  var hangs = Object.keys(wireTaps.at).filter(function (one) { return wireTaps.at[one]; }).map(function (one) { return wireTaps.at[one].at - sheet.x; });
  var brand = drawBrand(bar, sheet, lined ? y : 0, hangs), foot = brand.mark && brand.mark.foot;
  if (!lined) { sheet.ways = null; sheet.focus.setAttribute("d", "M0 0"); wireTaps.first = null; paintGround(sheet, null); paintWire(sheet, {}); return; }

  var host = document.getElementById("session-clock-host"), clock = host && host.offsetWidth ? wireBox(host) : null, around = [], within = null;
  watchWire(host, drawTopWire);
  if (clock) {
    var a = clock.left - sheet.x + half, b = clock.right - sheet.x - half, top = box.top - sheet.y + wireLen(9) + half;
    around = [[a - cut, y], [a, y - cut], [a, top + cut], [a + cut, top], [b - cut, top], [b, top + cut], [b, y - cut], [b + cut, y]];
    within = { way: around, open: [[b + cut, y + half], [a - cut, y + half]], fade: [0, top, 0, y + half] };
  }
  var account = document.getElementById("session-account"), mine = account && account.offsetWidth ? wireBox(account) : null, size = wireRing(10);
  var last = mine ? wireOn((mine.left + mine.right) / 2 - sheet.x) : right, moved = sheet.last !== last + sheet.x;
  sheet.last = last + sheet.x; // the account alone says where its ring is, so that stands in one place on every page

  // to the left it goes as far as something stands on it or hangs from it, and there it turns: up into the mark, or down into a
  // branch. Where one hangs right under the mark the two are one stroke, and it ends at that. One that is not lit goes on from there.
  var end = foot ? foot.x : brand.word ? brand.word.leg : left, name = null, rest = null;
  Object.keys(wireTaps.at).forEach(function (one) {
    var tap = wireTaps.at[one], x = tap ? tap.at - sheet.x : 0;
    if (tap && tap.lit && x < end) { end = x; name = one; }
  });
  Object.keys(wireTaps.at).forEach(function (one) {
    var tap = wireTaps.at[one], x = tap ? tap.at - sheet.x : 0;
    if (tap && !tap.lit && x < end && (!rest || x < rest.at)) rest = { at: x, name: one };
  });
  var up = !!foot && !name && hangs.indexOf(foot.x) < 0, first = rest ? rest.at : end, turned = up || !!name || !!rest;
  sheet.ways = {
    around: around,
    west: [around.length ? around[0] : [last, y]].concat(
      up ? [[end + cut, y], [end, y - cut], [end, foot.join]] : name ? [[end + cut, y], [end, y + cut], [end, y + cut + wirePx.thick]] : [[end - half, y]]),
    east: around.length ? [around[7], [mine ? last - (size - wirePx.thick) / 2 : last, y]] : []
  };
  if (foot) brand.stand.setAttribute("d", wireWay([[foot.x, foot.y], [foot.x, up ? foot.join : y]]));
  // the line has one colour on either side of the clock and goes over into the other around it, so all that joins it has the same
  sheet.shade.along(around.length ? around[0][0] : right * .7, 0, around.length ? around[7][0] : right, 0);
  sheet.focus.setAttribute("d", around.length ? wireWay(around) : "M0 0");
  var clip = { x: left, y: box.top - sheet.y, width: right - left, height: box.bottom - box.top + (name === "menu" ? cut + wirePx.thick : 0) };
  Object.keys(clip).forEach(function (key) { sheet.clip.setAttribute(key, clip[key]); });
  paintGround(sheet, within);
  paintWire(sheet, {
    hair: wireWay([[left, hairOn(y)], [first + (turned ? cut : 0), hairOn(y)]]) + (mine ? wireWay([[last, hairOn(y)], [right, hairOn(y)]]) : ""),
    plain: rest ? wireWay([[end + (up || name ? cut : 0), y], [rest.at + cut, y], [rest.at, y + cut]]) : "",
    lit: [sheet.ways.west.slice().reverse().concat(around.slice(1, 7), sheet.ways.east)]
  }, mine ? [endStop(last, y)] : []);

  var was = wireTaps.first;
  wireTaps.first = rest ? rest.name : name;
  if (was !== wireTaps.first) [was, wireTaps.first].forEach(function (one) {
    if (one) ({ menu: drawMenuWire, list: drawListHead, kinds: drawKindsWire, wiki: drawWikiWire })[one]();
  });
  if (moved) drawPageWire(); // its branch hangs from there
}

// The menu: the line goes down its edge and turns into the page that is open. To another one it goes along that edge.
function drawMenuWire() {
  var menu = document.querySelector(".nav-rail"), open = menu && menu.querySelector("button.active"), sheet = menu && menu.wire;
  if (!menu) return;
  var beside = !!open && menu.offsetHeight > 0 && getComputedStyle(menu).flexDirection === "column";
  watchWire(menu, drawMenuWire);
  menu.classList.toggle("is-wired", beside);
  if (!beside) { if (sheet) sheet.of = null; tapWire("menu", null); drawTopWire(); return; }
  if (!sheet) sheet = menu.wire = lineSheet(menu, "wire-menu");
  placeWire(sheet);
  var entry = wireBoxOn(sheet, open), x = wireBoxOn(sheet, menu).right - wirePx.half, size = wireRing(10), r = (size - wirePx.thick) / 2;
  tapWire("menu", x + sheet.x, true);
  var end = wireOn(entry.right - wireLen(menu.clientWidth < 100 ? 3 : 8)), moving = !sheet.of ? false : sheet.of !== open || undefined;
  sheet.of = open;
  runWire(sheet, wireOn((entry.top + entry.bottom) / 2), null, moving, function (now) {
    var y = wireOn(now), turn = y - (x - end), way = branchWay("menu", x, 0).concat([[x, turn], [+(end + r * .7071).toFixed(2), +(y - r * .7071).toFixed(2)]]);
    sheet.shade.along(0, 0, 0, y);
    paintWire(sheet, { hair: wireWay([[hairOn(x), turn], [hairOn(x), Math.ceil(menu.scrollHeight * wirePx.scale)]]), lit: [way] }, [{ x: end, y: y, size: size, class: "is-open" }]);
  });
  drawTopWire();
}

// The tree of the list: one line down its side turns off into every folder and file, and from an open one goes on to what that
// holds. The first half of an arrow lies on the line that comes to it, and at its tip the next one begins: the line is not cut
// for it. In a file all rows are as high, so only the first and the last are measured. The drawing stays behind the rows when
// those are built again (explorer.js), and what of it is still right is not touched: that is most of the work in a long list.
function drawListWire() {
  var list = document.getElementById("list"), sheet = list && list.wire;
  if (!list) return;
  if (!sheet) {
    sheet = list.wire = lineSheet(list, "wire-list");
    sheet.group = wirePart("g", {}); sheet.svg.insertBefore(sheet.group, sheet.lit);
    sheet.drawings = [];
    list.addEventListener("scroll", onceAFrame(function () { drawListHead(); }), { passive: true });
    window.addEventListener("scroll", onceAFrame(followPage), { passive: true });
    watchWire(list, fitListWire);
  }
  if (current) current.finish(); // the rows it runs through may be new
  if (sheet.svg.parentNode !== list) list.appendChild(sheet.svg);
  var shown = list.offsetHeight > 0 && !!list.querySelector("li[data-key]");
  var tall = shown ? sheet.svg.previousElementSibling.getBoundingClientRect().bottom - list.firstElementChild.getBoundingClientRect().top : 0;
  placeWire(sheet, Math.floor(tall * wirePx.scale));
  var scale = wirePx.scale, turn = wirePx.cut, arm = wireLen(3.5);
  sheet.side = wireOn((list.getBoundingClientRect().left + parseFloat(getComputedStyle(list).paddingLeft) - 2) * scale - sheet.x);

  function painted(top, bottom) { return (wireWhole(top * scale) + wireWhole(bottom * scale)) / 2 - sheet.y; }
  function rowsOf(holder, side) {
    var rows = [], x = 0;
    for (var li = holder.firstElementChild; li; li = li.nextElementSibling) {
      if (!li.dataset || !li.dataset.key) continue;
      var line = li.firstElementChild, inner = line.nextElementSibling, box = line.getBoundingClientRect();
      if (!x) {
        var arrow = line.firstElementChild.firstElementChild.getBoundingClientRect();
        x = wireOn((arrow.left + arrow.right) / 2 * scale - sheet.x);
      }
      var y = wireOn(painted(box.top, box.bottom) + .75 * scale), row = li.wireRow = { side: side, from: y - (x - side), x: x, y: y };
      row.arrow = [[x - arm, y - arm], [x, y], inner ? [x + arm, y - arm] : [x - arm, y + arm]];
      if (inner) row.rows = inner.classList.contains("explorer-definitions") ? leavesOf(inner, x) : rowsOf(inner, x);
      rows.push(row);
    }
    return rows;
  }
  function leavesOf(holder, side) {
    var rows = [], first = holder.firstElementChild, count = holder.childElementCount;
    if (!first) return rows;
    var dot = first.firstElementChild.lastElementChild.getBoundingClientRect(), last = holder.lastElementChild.firstElementChild.lastElementChild.getBoundingClientRect();
    var step = count > 1 ? (last.top - dot.top) / (count - 1) : 0, end = wireWhole(dot.left * scale) - sheet.x;
    for (var li = first, at = 0; li; li = li.nextElementSibling, at++) {
      var y = wireOn(painted(dot.top + at * step, dot.bottom + at * step));
      rows.push(li.wireRow = { side: side, from: y - turn, x: side + turn, y: y, end: end });
    }
    return rows;
  }
  sheet.tree = shown ? rowsOf(list, sheet.side) : []; sheet.live = [];
  sheet.seat = shown && listSeat(list, sheet);
  // each folder or file at the top has a drawing of its own: another definition being opened changes two of them, not all
  sheet.tree.forEach(function (row, at) {
    row.start = at ? sheet.tree[at - 1].from - wirePx.thick : 0;
    row.drawing = sheet.drawings[at] = sheet.drawings[at] || ["wire-tree", "wire-arrows"].map(function (name) { return wirePart("path", { class: name }, sheet.group); });
    drawBranch(row);
  });
  sheet.drawings.splice(sheet.tree.length).forEach(function (two) { two[0].remove(); two[1].remove(); });
  lightListWire();
}

// The list has another size, or the window or the scale of the page. Its rows are as high whatever its width, so they are
// measured again only when the first or the last one stands elsewhere on the drawing than it did.
function fitListWire() {
  var list = document.getElementById("list"), sheet = list && list.wire;
  if (!sheet || !sheet.seat || sheet.svg.parentNode !== list || sheet.scale !== (window.devicePixelRatio || 1)) { drawListWire(); return; } // its rows may have made room for what says that they are on their way
  if (list.offsetHeight) {
    placeWire(sheet, sheet.high);
    if (listSeat(list, sheet).some(function (at, place) { return Math.abs(at - sheet.seat[place]) > .02; })) { drawListWire(); return; }
  }
  lightListWire();
}
function listSeat(list, sheet) {
  var first = list.querySelector("li[data-key]").firstElementChild, arrow = first.firstElementChild.firstElementChild, box = sheet.svg.previousElementSibling.getBoundingClientRect(), scale = wirePx.scale;
  return [arrow.getBoundingClientRect().left * scale - sheet.x, first.getBoundingClientRect().top * scale - sheet.y, box.top * scale - sheet.y, box.bottom * scale - sheet.y];
}

// One folder or file at the top of the list with what it holds. The way to the open definition is left out: that one is lit.
function drawBranch(top) {
  var ways = [], arrows = [];
  function draw(row, start) { // start: where the line comes from that it turns off from, when the two are drawn in one stroke
    var way = [[row.side, row.from], [row.x, row.y]];
    if (row.end) way.push([row.end, row.y]);
    if (!row.live) ways.push(wireWay(start < row.from ? [[row.side, start]].concat(way) : way));
    if (row.arrow && !row.live) arrows.push(wireWay(row.arrow));
    if (row.rows) row.rows.forEach(function (one, at) { draw(one, at === row.rows.length - 1 ? row.y : Infinity); });
  }
  draw(top, top.start);
  [ways, arrows].forEach(function (parts, place) {
    var way = parts.join("") || "M0 0", path = top.drawing[place];
    if (path.getAttribute("d") !== way) path.setAttribute("d", way);
  });
}

// The rows that the line goes through to one of the list, and its way there from the top. arms: the other halves of the arrows it
// passes; key: finds that row again when the list has been built anew.
function listWay(li) {
  var rows = [], way = [], arms = [], key = !li ? null : li.dataset.key ? 'li[data-key="' + CSS.escape(li.dataset.key) + '"]' : '.row[data-name="' + CSS.escape(li.firstElementChild.dataset.name) + '"]';
  for (; li && li.wireRow; li = li.parentElement.closest("li")) rows.unshift(li.wireRow);
  rows.forEach(function (row, depth) {
    if (!depth) way.push([row.side, 0]);
    way.push([row.side, row.from], [row.x, row.y]);
    if (row.end) way.push([row.end, row.y]);
    else if (depth < rows.length - 1) arms.push(row.arrow.slice(1));
    else way.push(row.arrow[2]);
  });
  return { rows: rows, way: way, arms: arms, key: key, y: rows.length ? rows[rows.length - 1].y : 0 };
}

// The line of the list is lit from its top to the open definition. Where that is folded away it ends at the file or the folder
// that holds it. When another one is opened the light goes there along the branches: out of the one that was open, back to where
// the ways to the two part, and into the new one. What of that is out of sight takes no time. Only the drawings that the old way
// and the new one go through are touched, however long the list is.
function lightListWire() {
  var list = document.getElementById("list"), sheet = list && list.wire;
  if (!sheet || !sheet.tree) return;
  var open = list.querySelector(".row.selected"), li = open && open.closest("li"), item = !open && sheet.tree.length && openDefinitionItem();
  if (item) {
    var keys = explorerKeysFor(item), at = {};
    Array.prototype.forEach.call(list.querySelectorAll("li[data-key]"), function (holder) { at[holder.dataset.key] = holder; });
    li = at[keys[0]] || keys.slice(1).reverse().map(function (key) { return at[key]; }).filter(Boolean)[0];
  }
  // it is there at once in a list that has just come, and wherever only the list has changed and not what is open
  var to = listWay(li), from = listWay(null), moving = sheet.kind !== state.kind || !to.rows.length ? false : sheet.of !== state.selected || undefined;
  sheet.kind = sheet.tree.length && list.offsetHeight && !state.restoreSelection ? state.kind : null; sheet.of = state.selected;
  if (moving) { // from where the light is now, which may still be on its way
    if (sheet.run) cancelAnimationFrame(sheet.run.frame);
    sheet.run = sheet.long = null; sheet.from = sheet.at;
  }
  if (moving !== false && (moving || sheet.run) && sheet.from) {
    var was = list.querySelector(sheet.from.key);
    from = listWay(was && was.closest("li"));
    if (!from.key) moving = false;
    else if (sheet.from.long < Infinity) { from = litOf(from, sheet.from.long); from.y = from.way[from.way.length - 1][1]; }
  }
  var same = 0, edge, low;
  while (from.rows[same] && from.rows[same] === to.rows[same]) same++;
  var parts = from.rows[same] && to.rows[same] ? Math.min(from.rows[same].from, to.rows[same].from) : same ? to.rows[same - 1].y : 0;

  function litOf(one, long) { // so much of a way
    return { rows: one.rows, key: one.key, way: wireCut(one.way, long)[0], arms: one.arms.filter(function (arm) { return wireFar(one.way, arm[0]) <= long; }) };
  }
  function look() { // what the window shows of the list
    placeWire(sheet, sheet.high);
    edge = Math.max(0, wireBox(document.getElementById("list-head")).bottom) - sheet.y;
    low = Math.min(window.innerHeight * wirePx.scale, wireBox(list).bottom) - sheet.y;
  }
  function seen(one) { return [edge, low].map(function (y) { return wireTo(one.way, Math.max(parts, y), 1); }); } // from where to where one sees what the two do not share
  function leave(rows) { // the plain line is not drawn where the lit one has all of a row
    var before = sheet.live, tops = [before[0], rows[0]];
    if (before.length === rows.length && before.every(function (row, depth) { return row === rows[depth]; })) return;
    before.forEach(function (row) { row.live = false; }); rows.forEach(function (row) { row.live = true; });
    sheet.live = rows;
    tops.forEach(function (row, place) { if (row && tops.indexOf(row) === place) drawBranch(row); });
  }
  if (moving) { look(); sheet.whole = [from, to].reduce(function (sum, one) { var part = seen(one); return sum + part[1] - part[0]; }, 0); }
  runWire(sheet, 0, moving ? sheet.whole : null, moving, function (now) { // now: how much of all that is still to go
    var one = to, long = Infinity;
    if (now) {
      look();
      var back = seen(from), on = seen(to), left = now / sheet.whole * (back[1] - back[0] + on[1] - on[0]) - (on[1] - on[0]);
      one = left > 0 ? from : to; long = left > 0 ? back[0] + left : on[0] - left;
    }
    var lit = litOf(one, long);
    leave(now ? to.rows.slice(0, same) : to.rows);
    sheet.light = one; sheet.tip = now ? lit.way[lit.way.length - 1][1] : to.y; sheet.at = one.key && { key: one.key, long: long };
    paintWire(sheet, { lit: lit.way.length ? [lit.way].concat(lit.arms) : [] });
    drawListHead();
  });
}

// The lines of the list that pass its upper edge, given in the drawing of the list: the open one, and the others
function listCrossings(sheet, edge) {
  var lit = sheet.light.y > edge ? wireAt(sheet.light.way, edge) : null, plain = [];
  (function look(rows) {
    var last = rows[rows.length - 1], low = 0, high = rows.length;
    if (last.from > edge) plain.push(last.side);
    while (low < high) { var middle = (low + high) >> 1; if (rows[middle].from <= edge) low = middle + 1; else high = middle; }
    var row = rows[low - 1]; // the last one that has turned off above the edge
    if (!row) return;
    if (row.y > edge) { if (row === last || !row.end) plain.push(row.side + edge - row.from); }
    else if (row.rows && row.rows.length) look(row.rows);
  })(sheet.tree);
  return { lit: lit, plain: plain.filter(function (x) { return x !== lit; }) };
}

// Over the list, in the row with its tools: the branch from the top bar. Scrolled, a folder or a file may have gone away under
// that row while what it holds is still seen, so whatever line passes the edge is brought back to the branch here. An open
// search is a stop on it as well: the branch goes into the line under the words, to a ring under the cross that closes it, and
// what goes on below hangs from there.
function drawListHead(moving) {
  var head = document.getElementById("list-head"), list = document.getElementById("list"), tree = list && list.wire, sheet = head && head.wire;
  if (!head || !tree || !tree.tree) return;
  if (!head.offsetWidth) { if (sheet) paintWire(sheet, {}); tapWire("list", null); return; }
  if (!sheet) { sheet = head.wire = lineSheet(head, "wire-list-head"); watchWire(head, drawListHead); }
  placeWire(tree, tree.high); placeWire(sheet);
  var box = wireBoxOn(sheet, head), cut = wirePx.cut, low = box.bottom, y = low - wirePx.half, left = box.left, right = box.right;
  var move = tree.x - sheet.x, side = tree.side + move, hangs = tree.side + tree.x, edge = low + sheet.y - tree.y;
  var over = tree.tree.length ? listCrossings(tree, edge) : { lit: null, plain: [] }, open = over.lit !== null, end = searchEnd(head, sheet);
  var crossed = over.plain.concat(open ? over.lit : []).map(function (x) { return x + move; }), goes = crossed.indexOf(side) >= 0;
  function way(to) { return branchWay("list", side, box.top, barGone(head)).concat(to); }
  function search(to) { return [[side, y - cut], [side + cut, y], [to, y]]; }
  function above() { return wireLong(way([[side, y - cut]])); } // from the top bar to where it turns. How it leaves that bar may change as soon as it is lit, so the run is counted from the bend
  // the lit line begins to change its colour where it comes into view, so it is of one colour with what it comes from
  if (tree.light.key) tree.shade.along(0, Math.max(0, Math.min(edge, tree.tip - 1)), 0, tree.tip);

  runWire(sheet, end === null ? null : wireLong(search(end)), open ? 0 : -above(), moving, function (long) {
    var finds = long !== null, from = Math.max.apply(null, [side + cut].concat(crossed));
    tapWire("list", tree.tree.length || finds ? hangs : null, open || finds);
    var run = finds ? wireRun(way(search(right)), above() + long) : { way: open ? way(wireOver(side, over.lit + move, low)) : null, ring: null }, on = [[side, y - cut], [side, low]];
    sheet.goes = open ? [over.lit + move, low] : null; // where the lit line of the list goes on below
    if (run.ring === null) sheet.shade.along(1e6, 0, 1e6 + 1, 0); else sheet.shade.along(from, 0, Math.max(from + 1, run.ring), 0);
    paintWire(sheet, {
      hair: finds ? wireWay([[left, hairOn(y)], [goes ? side : side + cut, hairOn(y)]]) + wireWay([[side + cut, hairOn(y)], [right, hairOn(y)]]) : wireWay([[left, hairOn(y)], [right, hairOn(y)]]),
      plain: crossed.map(function (x, at) { return at === over.plain.length ? "" : !finds ? wireWay(way(wireOver(side, x, low))) : x === side ? wireWay(on) : ""; }).join(""),
      lit: (run.way ? [run.way] : []).concat(finds && open && over.lit + move === side ? [on] : [])
    }, run.ring === null ? [] : [endStop(run.ring, y)]);
  });
}

// Where the line under an open search ends: under the cross that closes it. null while the search is closed
function searchEnd(head, sheet) {
  var cross = head.hasAttribute("data-finding") ? head.querySelector(".list-end") : null, box = cross && cross.getBoundingClientRect();
  return box && box.width ? wireOn((box.left + box.right) / 2 * wirePx.scale) - sheet.x : null;
}

// The page of a definition: from the account down its right side, through the switch that turns the definition on, around the one
// of its two views that is chosen, as it goes around the clock, and to the left under the tabs, to a ring at the open one. When
// another tab or the other view is opened the line goes there, whichever way that is, and the light goes on into what the tab holds;
// when the definition is turned on or off the current runs from the switch on, and into the other view out of that (surge.js).
function drawPageWire() {
  var columns = document.querySelector(".columns"), detail = document.getElementById("detail"), bar = document.getElementById("detail-tabs"), sheet = columns && columns.wire, top = document.querySelector(".topbar");
  if (!columns || !detail) return;
  var open = bar && bar.offsetWidth ? bar.querySelector(".detail-tab.active") : null, gate = open && detail.querySelector(".detail-head :is(.switch-track, .detail-state-dot)");
  if (!gate) {
    if (sheet) {
      sheet.way = sheet.stop = sheet.of = null; sheet.waits = sheet.fresh = false; sheet.turns = [];
      Object.keys(sheet.parts).forEach(function (name) { runWire(sheet.parts[name], null, null, false, function () {}); });
      runWire(sheet, null, null, false, function () { paintGround(sheet, null); paintWire(sheet, {}); });
    }
    drawBackWire();
    return;
  }
  if (!sheet) { sheet = columns.wire = lineSheet(columns, "wire-page", true); sheet.parts = { knob: {}, view: {}, seen: {} }; sheet.turns = []; }
  [detail, columns].forEach(function (node) { watchWire(node, drawPageWire); });
  if (!bar.wireWatched) bar.addEventListener("scroll", function () { drawPageWire(); }, { passive: true });
  watchWire(bar, drawPageWire);
  if (!top.wire || !top.wire.ways) drawTopWire();
  placeWire(sheet);
  var stop = wireBoxOn(sheet, gate), tabs = bar.getBoundingClientRect(), tab = open.getBoundingClientRect(), scale = wirePx.scale, cut = wirePx.cut, on = gate.parentNode.classList.contains("on");
  var x = wireOn((stop.left + stop.right) / 2), middle = (stop.top + stop.bottom) / 2, y = wireBoxOn(sheet, bar.parentNode).bottom - wirePx.half, last = top.wire.last - sheet.x;
  if (Math.abs(last - x) < wireLen(4)) x = last; // straight down from the ring at the account: the switch is wide enough for that
  // under the middle of the tab; when they are too many for the screen and that one is out of sight, at that end, clear of the bends
  var end = wireOn(Math.max(tabs.left + 20, Math.min(tabs.right - 8, (tab.left + tab.right) / 2)) * scale - sheet.x);
  var above = wireDown([last, wireBoxOn(sheet, columns).top], [x, middle]), views = document.getElementById("does-views"), seen = views.offsetWidth > 0;
  if (seen) sheet.views = viewPlaces(views, sheet, tabs.top);
  var yaml = +(views.lastChild.getAttribute("aria-pressed") === "true");
  sheet.way = above.concat(viewWay(x, y, sheet.views, yaml, +seen).way); sheet.gate = wireLong(above); sheet.stop = [end, y];
  var r = (wireRing(10) - wirePx.thick) / 2, goes = doesHolder(), node = nodeStop(wireLane(sheet, bar.closest(".detail-tabs-row")), y);

  // What has been changed in the same definition runs there, whoever draws first after that. at: where each of them is now
  var of = state.kind + "/" + (state.detail && state.detail.name), key = open.getAttribute("data-tab"), same = sheet.of === of, at = {};
  function part(name, to, was) {
    runWire(sheet.parts[name], to, null, same ? was !== to || undefined : false, function (now) { at[name] = now; if (at.tip !== undefined) draw(); });
  }
  part("knob", +on, +sheet.on); part("view", yaml, sheet.yaml); part("seen", +seen, sheet.seen);
  var moving = same ? sheet.tab !== key || undefined : false, turned = same && sheet.on !== on, viewed = same && sheet.yaml !== yaml && seen;
  if (!same) { sheet.turns = []; sheet.fresh = false; }
  sheet.of = of; sheet.tab = key; sheet.on = on; sheet.yaml = yaml; sheet.seen = +seen;
  if (turned) turnLine(sheet);
  if (viewed) turnView(sheet);
  sheet.draw = draw;
  runWire(sheet, end, null, moving, function (now) { at.tip = now; draw(); });
  function draw() {
    var waits = !!sheet.run && Math.abs(at.tip - end) > wireLen(2), comes = sheet.waits && !waits, tip = waits ? wireOn(at.tip) : end, kind = on ? "is-end" : "is-plain";
    var view = viewWay(x, y, sheet.views, at.view, at.seen), way = [[x, middle]].concat(view.way, [[tip + r, y]]), long = wireLong(way), parts;
    sheet.far = long + 2 * r; // from the switch to the other side of the ring at the tab
    sheet.out = view.within ? wireFar(way, view.within.way[7]) : 0; // to where the line leaves the chosen view
    parts = lineParts(sheet, way, 0);
    // under the tabs that lie behind the open one it goes on without light, from the ring to where what a tab holds hangs from it
    var rest = goes && tip === end ? [] : [[[goes ? end - r : node.x, y], [tip + r, y]]], first = parts.lit[0] && parts.lit[0][0] === way[0] ? above.concat(parts.lit.shift().slice(1)) : above;
    sheet.shade.along(tip, 0, x - cut, 0);
    paintGround(sheet, view.within && Object.assign(view.within, { plain: !lineLit(sheet, wireFar(way, view.within.way[4])) }));
    paintWire(sheet, { plain: parts.plain.concat(rest).map(wireWay).join(""), lit: [first].concat(parts.lit), head: parts.head },
      [{ x: tip, y: y, size: wireRing(10), class: lineLit(sheet, long + r) ? "is-end" : "is-plain" }, gate.classList.contains("switch-track") ? switchStop(stop, x, at.knob, kind) : { x: x, y: middle, size: wireRing(10), class: kind }].concat(goes ? [] : node));
    sheet.waits = waits;
    if (comes) drawDoesWire(true);
  }
  drawDoesWire();
  drawBackWire();
}

// Where the row of the tabs begins there is a small ring, whichever of them is open: from it what one holds hangs, and a line that
// only stopped there would look broken off
function nodeStop(x, y) { return { x: x, y: y, size: wireRing(8), class: "is-plain" }; }
function wireLane(sheet, node) { return wireOn(wireBox(node).left + 7 * wirePx.scale - sheet.x); } // the line down the left side of what a tab holds

// The switch, where the page has it. on: how far what slides in it has got to the right
function switchStop(box, x, on, kind) {
  var half = wirePx.half, thick = wirePx.thick, high = box.bottom - box.top, room = thick + Math.max(1, Math.round((high - 2 * thick - wireLen(12)) / 2)), size = high - 2 * room;
  var left = Math.round(box.left + room + on * (box.right - box.left - 2 * room - size)), top = box.top + room;
  return { x: x, y: (box.top + box.bottom) / 2, class: kind, corner: Math.max(wireLen(2), wireLen(6) - room), knob: [left, top, left + size, top + size],
    box: [box.left + half, box.top + half, box.right - half, box.bottom - half] };
}

// Where the line goes around each of the two views, a little away from them. over: they stand over the tabs, on a narrow page
function viewPlaces(views, sheet, low) {
  var away = wireLen(3) + wirePx.half, places = Array.prototype.map.call(views.children, function (view) {
    var box = wireBoxOn(sheet, view);
    return { left: box.left - away, top: box.top - away, right: box.right + away, bottom: box.bottom + away };
  });
  places.over = views.getBoundingClientRect().bottom <= low;
  return places;
}

// From the switch down to the line under the tabs, and on the way around the view that is chosen: up from that line and down
// again, or where the two stand over the tabs, under each other, out of the line to the side. at: from the first one to the
// second, and seen: how much of it there is. Both are 0 or 1, or on the way between. within: for its ground (paintGround)
function viewWay(x, y, places, at, seen) {
  var cut = wirePx.cut, half = wirePx.half, turn = [[x, y - cut], [x - cut, y]], around, bend;
  if (!places || !seen) return { way: turn, within: null };
  function place(side) { return wireOn(places[0][side] + (places[1][side] - places[0][side]) * at); }
  var left = place("left"), top = place("top"), right = place("right"), bottom = place("bottom");
  if (places.over) {
    left = wireOn(x - seen * (x - left)); bend = Math.min(cut, (x - left) / 2);
    around = [[x, top - bend], [x - bend, top], [left + bend, top], [left, top + bend], [left, bottom - bend], [left + bend, bottom], [x - bend, bottom], [x, bottom + bend]];
    return { way: around.concat(turn), within: { way: around, open: [[x + half, bottom + bend], [x + half, top - bend]], fade: [left, 0, x + half, 0] } };
  }
  top = wireOn(y - seen * (y - top)); bend = Math.min(cut, (y - top) / 2);
  around = [[right + bend, y], [right, y - bend], [right, top + bend], [right - bend, top], [left + bend, top], [left, top + bend], [left, y - bend], [left - bend, y]];
  return { way: turn.concat(around), within: { way: around, open: [[left - bend, y + half], [right + bend, y + half]], fade: [0, top, 0, y + half] } };
}

// What the open tab holds and the line goes on into, from the ring there and down its left side: the parts of the definition, or
// its YAML when that has come.
function doesHolder() {
  var rail = document.getElementById("stages"), yaml = document.getElementById("does-yaml");
  if (rail && rail.offsetHeight) return rail;
  return yaml && yaml.offsetHeight && yaml.querySelector(":scope > :is(.yaml-view, .yaml-editor)") ? yaml : null;
}
function drawDoesWire(moving) {
  var holder = doesHolder(), page = pageWire();
  page.does = null; page.whole = page.far;
  if (holder) (holder.id === "stages" ? drawStageWire : drawYamlWire)(holder, moving);
}

// Nothing of that is lit before the ring has got to its tab, and then the light comes out of it and goes down (moving). way: all of
// it, and lit: how many places of it are lit in the end while the definition is on; rings: those on it as they are then, and at: how
// far on it each one is. The page draws it again while the current runs from its switch (does), as far as that is seen (whole)
function lightDoes(sheet, way, lit, rings, moving) {
  var all = way.slice(0, lit), whole = lit > 1 ? wireLong(all) : 0, page = pageWire(), waits = page.waits, seen = wireSeen(sheet, all.length ? all : way), long = 0;
  function paint(now) {
    var two = now === whole ? [all, way.slice(Math.max(0, lit - 1))] : now ? wireCut(way, now) : [[], way], parts = lineParts(page, two[0], page.far);
    long = now;
    paintWire(sheet, { plain: parts.plain.concat(two[1].length > 1 ? [two[1]] : []).map(wireWay).join(""), lit: parts.lit, head: parts.head },
      rings.map(function (one) { return one.at - one.size / 2 <= now && lineLit(page, page.far + one.at) ? one : { x: one.x, y: one.y, size: one.size, right: one.right, class: "is-plain" }; }));
  }
  page.does = function () { paint(long); }; page.whole = page.far + Math.min(whole, seen);
  runWire(sheet, waits ? 0 : whole, 0, waits ? false : moving, paint, seen);
}
function pageWire() { return document.querySelector(".columns").wire || {}; }
function wireInto(sheet, x) { // from the ring at the tab to the small one where the row begins
  var page = pageWire();
  if (!page.stop) return [];
  placeWire(page);
  var y = page.stop[1] + page.y - sheet.y;
  return [[page.stop[0] + page.x - sheet.x - (wireRing(10) - wirePx.thick) / 2, y], [x, y]];
}

// On a narrow screen a bar with the way back lies over the page and stays while that is scrolled. The branch goes on over it, as
// long as something of it comes out below, and to where that does.
function drawBackWire() {
  var back = document.getElementById("detail-back"), sheet = back && back.wire, columns = document.querySelector(".columns"), page = columns && columns.wire;
  if (!back || !back.offsetHeight) { if (sheet) paintWire(sheet, {}); return; }
  if (!sheet) { sheet = back.wire = lineSheet(back, "wire-back"); sheet.shade.along(-1e6 - 1, 0, -1e6, 0); watchWire(back, drawBackWire); }
  placeWire(sheet); if (page) placeWire(page);
  var box = wireBox(back), y = box.bottom - sheet.y - wirePx.half, low = page ? box.bottom - page.y : 0, move = page ? page.x - sheet.x : 0;
  var out = page && page.way ? wireAt(page.way, low + 1) : null, gate = out === null ? null : page.stops[1];
  // a pixel further than the bar, because what stays while the page is scrolled is rounded in its own way; but not into the switch
  var more = gate && Math.abs(low - gate.y) < (gate.box ? gate.box[3] - gate.box[1] : gate.size) / 2 ? 0 : 1;
  var way = out === null ? null : [[page.way[0][0] + move, box.top - sheet.y]].concat(wireOver(page.way[0][0] + move, out + move, box.bottom - sheet.y + more));
  var lit = way && lineLit(page, wireFar(page.way, [out, low + 1]) - page.gate);
  paintWire(sheet, { hair: wireWay([[box.left - sheet.x, hairOn(y)], [box.right - sheet.x, hairOn(y)]]), plain: way && !lit ? wireWay(way) : "", lit: lit ? [way] : [] });
}

// The line goes on from the tabs through the parts of a definition, from ring to ring. Where a list of actions is open it bends
// in at 45° and runs through their numbers, which are rings on it too, to the one with the plus, and back. It is lit as far as
// something is set. Measured from the page, so it follows folding, long titles and an action being edited; one drawing however
// long the list.
function drawStageWire(rail, moving) {
  var sheet = rail.wire;
  if (!sheet) { sheet = rail.wire = lineSheet(rail, "wire-stages"); watchWire(rail, function () { drawStageWire(rail); }); }
  if (!rail.offsetHeight) return;
  placeWire(sheet);
  var x = wireLane(sheet, rail), away = wireLen(13), round = wireRing(24);
  function middle(node) { var own = wireBox(node); return wireOn((own.top + own.bottom) / 2 - sheet.y); }
  function shown(nodes) { return Array.prototype.filter.call(nodes, function (node) { return node.offsetHeight; }); }
  var way = [], lit = 0, rings = [], lastSet = -1, long = 0;
  function ring(kind, x, y, size, right) { rings.push({ x: x, y: y, size: size, right: right, class: kind, at: long + y - way[way.length - 1][1] }); }
  function go(x, y) {
    var end = way[way.length - 1];
    if (end && end[0] === x && end[1] === y) return;
    if (end) long += wireLong([end, [x, y]]);
    way.push([x, y]);
  }

  var into = wireInto(sheet, x);
  into.forEach(function (one) { go(one[0], one[1]); });
  if (into.length) ring("is-end", x, into[1][1], nodeStop(x, 0).size);
  var stages = shown(rail.children).filter(function (node) { return node.classList.contains("stage"); });
  stages.forEach(function (stage, at) { if (stage.classList.contains("is-set") || stage.classList.contains("is-warn")) lastSet = at; });
  stages.forEach(function (stage, at) {
    var y = middle(stage.querySelector(".stage-kicker")), set = stage.classList.contains("is-set"), wrong = stage.classList.contains("is-warn");
    go(x, y);
    ring(wrong ? "is-warn" : set ? "is-end" : "is-plain", x, y, wireRing(set || wrong ? 12 : 10));
    if (at === lastSet) lit = way.length;
    var list = shown(stage.querySelectorAll("#action-editor .blocks, #nested-steps .blocks")).filter(function (one) { return one.children.length; })[0];
    var numbers = list ? Array.prototype.map.call(list.children, function (row) { return row.querySelector(".card-head > .step"); }).filter(Boolean).map(wireBox) : [];
    var add = shown(stage.querySelectorAll(":is(#action-editor, #nested-steps) .add-fold :is(.add-fold-summary > .btn-icon, .add-form > .form-title)"))[0]; // where the next one goes
    if (add) { add = wireBox(add); add.right = add.left + round; }
    var stops = numbers.concat(add || []);
    if (!stops.length) return;
    var inner = stops[0].left - sheet.x + round / 2, bend = inner - x;
    var places = stops.map(function (one) { return wireOn((one.top + one.bottom) / 2 - sheet.y); }), last = places[places.length - 1], down = Math.max(y, places[0] - away - bend);
    go(x, down); go(inner, down + bend);
    numbers.forEach(function (one, place) { ring(at <= lastSet ? "is-end" : "is-plain", inner, places[place], round, one.right - sheet.x); });
    if (numbers.length) { go(inner, places[numbers.length - 1]); if (at === lastSet) lit = way.length; }
    if (add) ring(at < lastSet ? "is-end" : "is-plain", inner, last, round); // the current goes through it when something comes after
    go(inner, last);
    if (at < stages.length - 1) { go(inner, last + away); go(x, last + away + bend); }
  });
  sheet.way = way; sheet.last = lit ? way[lit - 1][1] : -Infinity;
  shadeDoes();
  lightDoes(sheet, way, lit, rings, moving);
}

// The YAML of it: the line is the left side of its frame, down to a ring at the end. It stands where that of the parts does
function drawYamlWire(host, moving) {
  var frame = host.querySelector(":scope > :is(.yaml-view, .yaml-editor)"), sheet = host.wire;
  watchWire(host, drawPageWire);
  if (!sheet) sheet = host.wire = lineSheet(host, "wire-yaml");
  if (sheet.svg.parentNode !== host) host.appendChild(sheet.svg); // the text has been written anew
  placeWire(sheet);
  var x = wireLane(sheet, host), end = wireOn(wireBox(frame).bottom - sheet.y - wireHair() / 2), into = wireInto(sheet, x), way = into.concat([[x, end]]);
  var rings = [{ x: x, y: end, size: wireRing(10), class: "is-end", at: wireLong(way) }];
  if (into.length) rings.unshift(Object.assign(nodeStop(x, into[1][1]), { class: "is-end", at: wireLong(into) }));
  sheet.way = way; sheet.last = end;
  shadeDoes();
  lightDoes(sheet, way, way.length, rings, moving);
}

// Where the page has been scrolled the line comes from under the bar over it, and begins to change its colour only there
function shadeDoes() {
  var holder = doesHolder(), sheet = holder && holder.wire, bar = document.querySelector(window.innerWidth > 820 ? ".topbar" : "#detail-back");
  if (!sheet || !sheet.way || sheet.last === -Infinity) return;
  placeWire(sheet);
  sheet.shade.along(0, Math.max(sheet.way[0][1], Math.min(wireBox(bar).bottom - sheet.y, sheet.last - 1)), 0, sheet.last);
}
function followPage() {
  shadeDoes();
  if (window.innerWidth <= 820) { drawListHead(); drawBackWire(); } // there the page moves, not the list in it
}
// Another page of Weditor: what hangs from the top bar goes with the one before. A page may be there for a moment and be gone
// again in the same frame, which nothing that watches its size gets to know; so all are asked when it is settled.
var drawBranches = onceAFrame(function () { drawListHead(); drawPageWire(); drawKindsWire(); drawWikiWire(); });

function onceAFrame(call) {
  var waiting = false;
  return function () {
    if (waiting) return;
    waiting = true;
    requestAnimationFrame(function () { waiting = false; call(); });
  };
}

// Backups: the branch goes into the line under the two kinds of files, as it does under the tabs of a definition, and when their
// search is opened on to its end. While that is open the kinds are away, smaller and further to the left (css/backups.css), and as
// it closes they come back: meant is where the open one stands when that is over.
function kindMiddle(kind) {
  var kinds = kind.parentNode, all = kinds.getBoundingClientRect(), own = kind.getBoundingClientRect(), moved = new DOMMatrix(getComputedStyle(kinds).transform);
  var middle = (all.left + all.right) / 2, at = middle - moved.e + ((own.left + own.right) / 2 - middle) / moved.a;
  return Math.round(at * 128) / 128; // as exact as the browser keeps a place, so that it is the same one however far they are
}
function drawKindsWire(moving) {
  var columns = document.querySelector(".backups-columns"), head = columns && columns.querySelector(".list-head"), kind = head && head.querySelector(".backups-kind.active"), sheet = head && head.wire;
  if (!kind || !head.offsetWidth) { tapWire("kinds", null); return; }
  if (!sheet) sheet = head.wire = lineSheet(head, "wire-kinds");
  watchWire(head, drawKindsWire);
  placeWire(sheet);
  var box = wireBoxOn(sheet, head), cut = wirePx.cut, x = wireOn(box.left + (window.innerWidth <= 820 ? 6 : 12) * wirePx.scale), y = box.bottom - wirePx.half;
  var end = searchEnd(head, sheet);
  if (end === null) end = wireOn(kindMiddle(kind) * wirePx.scale - sheet.x);
  tapWire("kinds", x + sheet.x, true);
  function way(to) { return branchWay("kinds", x, box.top, barGone(head)).concat([[x, y - cut], [x + cut, y], [to, y]]); }
  runWire(sheet, wireLong(way(end)), null, moving, function (long) { paintUnder(sheet, box, way(box.right), long); });
}

// The Wiki: the branch goes down the edge of its list to a ring beside the page that is open. The search over that list is always
// there; while it has the keyboard or a text it is a branch of that one, with its ring under the glass. On a narrow page the list
// is folded, and there the search is all that something could lead to. The public Wiki has this as well (wiki-site/).
function drawWikiWire(moving) {
  var nav = document.querySelector("#help-host .wiki-nav"), field = nav && nav.querySelector(".wiki-search"), beside = window.innerWidth > 820;
  if (!nav || !nav.offsetWidth) { tapWire("wiki", null); return; }
  var input = field.querySelector("input"), pages = nav.querySelector(".wiki-pages"), sheet = nav.wire, under = field.wire;
  if (!sheet) {
    sheet = nav.wire = lineSheet(nav, "wire-pages"); under = field.wire = lineSheet(field, "wire-wiki");
    ["focus", "blur", "input"].forEach(function (type) { input.addEventListener(type, function () { drawWikiWire(true); }); });
    pages.addEventListener("scroll", onceAFrame(function () { drawWikiWire(); }), { passive: true });
    [nav, field, pages].forEach(function (node) { watchWire(node, drawWikiWire); });
  }
  field.classList.add("is-wired"); nav.classList.toggle("is-wired", beside);
  placeWire(sheet); placeWire(under);
  var used = document.activeElement === input || !!input.value;
  if (!beside) {
    runWire(sheet, null, null, false, function () { paintWire(sheet, {}); });
    sheet.of = undefined;
    drawFindWire(field, used, moving);
    return;
  }
  var box = wireBoxOn(sheet, nav), view = wireBoxOn(sheet, pages), x = box.right - wirePx.half, cut = wirePx.cut, size = wireRing(10);
  tapWire("wiki", x + sheet.x, true);

  // down to the open page; when that has been scrolled out of the list as far as it is seen, and with none, while something is
  // looked for, to where the search turns off
  var open = pages.querySelector(".active"), row = open && wireBoxOn(sheet, open), y = row ? wireOn((row.top + row.bottom) / 2) : null;
  var seen = row && y - size / 2 >= view.top && y + size / 2 <= view.bottom, low = view.top - wirePx.half;
  var slides = sheet.of === undefined ? false : moving && sheet.of !== open || undefined; // with the page it is simply there
  sheet.of = open;
  runWire(sheet, seen ? y : row && y > view.top ? box.bottom : row || !used ? view.top : low - cut, null, slides, function (now) {
    var end = wireOn(now);
    sheet.shade.along(0, low, 0, Math.max(low + wireLen(24), end));
    paintWire(sheet, { hair: end < box.bottom ? wireWay([[hairOn(x), Math.max(low, end)], [hairOn(x), box.bottom]]) : "", lit: [branchWay("wiki", x, box.top).concat([[x, Math.min(end, box.bottom)]])] },
      seen ? [endStop(x, end)] : []);
  });

  // the search leaves it over the lower edge of the field
  var edge = wireBoxOn(under, field), side = x + sheet.x - under.x, base = edge.bottom - wirePx.half;
  var way = [[side, base - cut - wirePx.thick], [side, base - cut], [side - cut, base], [wireOn(edge.left + 26 * wirePx.scale), base]];
  runWire(under, used ? wireLong(way) : null, 0, moving, function (long) {
    if (long === null) paintWire(under, { hair: wireWay([[edge.left, hairOn(base)], [edge.right, hairOn(base)]]) });
    else paintUnder(under, edge, way, long);
  });
}

// The search of the Wiki on a narrow page: the branch comes down for it from the top bar, and goes again
function drawFindWire(field, used, moving) {
  var sheet = field.wire, box = wireBoxOn(sheet, field), scale = wirePx.scale, cut = wirePx.cut, x = wireOn(box.left + 6 * scale), hangs = x + sheet.x, y = box.bottom - wirePx.half;
  var under = [[x, y - cut], [x + cut, y], [wireOn(box.right - 18 * scale), y]];
  function way(to) { return branchWay("wiki", x, box.top, barGone(field)).concat(to); }
  function above() { return wireLong(way([under[0]])); } // as over the list (drawListHead)
  runWire(sheet, used ? wireLong(under) : null, -above(), moving, function (long) {
    tapWire("wiki", long === null ? null : hangs, true);
    if (long !== null) { paintUnder(sheet, box, way(under), above() + long); return; }
    paintWire(sheet, { hair: wireWay([[box.left, hairOn(y)], [box.right, hairOn(y)]]) });
  });
}

// A row whose lower edge the line runs along, to a ring under what is open in it
function paintUnder(sheet, box, way, long) {
  var run = wireRun(way, long), turned = way[way.length - 2], y = turned[1], side = way[way.length - 1][0] < turned[0] ? -1 : 1;
  sheet.shade.along(turned[0], 0, run.ring === null ? turned[0] + side : run.ring, 0);
  paintWire(sheet, { hair: wireWay([[box.left, hairOn(y)], [box.right, hairOn(y)]]), lit: [run.way] }, run.ring === null ? [] : [endStop(run.ring, y)]);
}

// A dry run is one line as well: through the numbers of what it would do, and at 45° into what a trigger among them starts. It
// is not lit, and does not come from the clock: nothing runs.
function drawRunWire(host) {
  var top = host && host.querySelector(":scope > .dryrun-steps"), sheet = host && host.wire;
  if (!top || !host.offsetHeight) return;
  if (!sheet) { sheet = host.wire = lineSheet(host, "wire-run"); watchWire(host, function () { drawRunWire(host); }); }
  placeWire(sheet);
  var round = wireRing(24), ways = [], stops = [];
  (function follow(list, from) { // from: the ring that this list hangs on
    var x = null, way = [];
    Array.prototype.forEach.call(list.children, function (item) {
      var number = item.querySelector(":scope > .dryrun-step > .step"), inner = item.querySelector(":scope > .dryrun-called > .dryrun-steps");
      if (!number) return;
      var box = wireBox(number), y = wireOn((box.top + box.bottom) / 2 - sheet.y);
      if (x === null) {
        x = box.left - sheet.x + round / 2;
        if (from) way.push([from.x, from.y]);
        if (from && x !== from.x) way.push([from.x, Math.max(from.y, y - (x - from.x))]);
      }
      way.push([x, y]); stops.push({ x: x, y: y, size: round, right: box.right - sheet.x, class: "is-plain" });
      if (inner) follow(inner, { x: x, y: y });
    });
    if (way.length > 1) ways.push(wireWay(way));
  })(top, null);
  paintWire(sheet, { plain: ways.join("") }, stops);
}

// Everything again: the window has another size, or the page another scale
function drawWires() {
  var mark = document.getElementById("about-mark");
  drawTopWire(); drawMenuWire(); fitListWire(); drawPageWire(); drawKindsWire(); drawWikiWire();
  if (mark) drawMark(mark);
  Array.prototype.forEach.call(document.querySelectorAll(".dryrun-body-lines"), drawRunWire);
  Array.prototype.forEach.call(document.querySelectorAll(".look-line"), drawLookLine);
}

function watchScale() {
  window.addEventListener("resize", function () { drawWires(); });
  (function next() { // to a screen with another scale: the size of the window may stay what it was
    if (window.matchMedia) window.matchMedia("(resolution: " + (window.devicePixelRatio || 1) + "dppx)").addEventListener("change", function () { drawWires(); next(); }, { once: true });
  })();
}
