// M42: after signing in the page grows out of the name. Light runs through the letters of the mark, the line leaves the foot of the
// V, goes along the top bar, around the clock and to the account, and down every branch; what it comes to is there from then on.
// Where the page has no line of its own a branch grows for that moment: down the edge of the menu, with a twig at 45° to each entry
// and to each part of the page, or down the side of the page on a phone. When all is there it goes again, and what stays is the
// line to what is open (shell-wire.js).
//
// Nobody waits for it. Everything is asked for at once, as it always was, and a press, a key or the wheel ends it. An answer that
// takes longer than the line has its branch grow when it is there; after a moment what says that it is on its way is shown until then.
// Everything has its place in time by how far the line goes to it, so what is drawn anew on the way gets the same place again.
// How long that takes is for config.yaml to say (editor.look.grow-time). These are the parts of a page that is there after GROW_TIME:
var GROW_TIME = 1250;
var GROW_SPEED = 1.9;    // CSS pixels in a ms, and faster where the top bar is long:
var GROW_BAR = 620;      // ms from the name to the account at the most,
var GROW_OPEN = 430;     // or this when the line goes on from there, down an open definition
var GROW_FIRST = 180;    // ms in which light runs through the mark before the line leaves it
var GROW_TWIG = 130;     // ms in which a twig comes out of a branch
var GROW_LEAF = 280;     // ms in which a part comes out of its branch
var GROW_PATIENCE = 700; // ms after which a part is shown as it is, with what says that it is being loaded
var GROW_END = 6000;     // ms after that: whatever happens, all is there
var GROW_ROUND = 99;     // CSS pixels: how far something may be drawn outside of what holds it
var GROW_STOPS = ["pointerdown", "keydown", "wheel", "touchmove", "resize"];
var growing = null; // while the name lights up: { seed }. While the page grows: see growPage

// Signing in by a link has begun: the name stands there alone (index.html), and light runs through it until there is an answer
function growSeed() {
  if (document.hidden || !LOOK.grow || prefersReducedMotion() || !document.documentElement.animate || !window.MutationObserver) return;
  growing = { seed: growMark(document.querySelector(".topbar").wire, true) };
}

// Light in the mark, from the ends of its lines to its foot, where all of it arrives together. again: until it is taken away
function growMark(sheet, again, slow) {
  var mark = sheet && sheet.brand && sheet.brand.mark;
  if (!mark) return null;
  var svg = sheet.svg.cloneNode(false), spark = 11 * wirePx.scale, back = mark.ways.map(function (way) { return way.slice().reverse(); });
  var ways = [back[3].concat(back[1]), back[4].concat(back[1]), back[0], mark.ways[2]], longest = Math.max.apply(null, ways.map(wireLong)) + spark;
  var time = again ? 900 : GROW_FIRST * slow * longest / (longest - spark), from = again ? .1 : 0, part = again ? .5 : 1; // of that time
  svg.classList.add("current");
  sheet.svg.parentNode.insertBefore(svg, sheet.svg.nextSibling);
  ways.forEach(function (way) {
    var long = wireLong(way), path = wirePart("path", { class: "current-head", d: wireWay(way), "stroke-width": mark.thick }, svg);
    path.style.strokeDasharray = spark + " " + 2 * (long + spark);
    path.animate([{ offset: 0, strokeDashoffset: spark }, { offset: from + part * (1 - (long + spark) / longest), strokeDashoffset: spark }, { offset: from + part, strokeDashoffset: -long }, { offset: 1, strokeDashoffset: -long }],
      { duration: time, iterations: again ? Infinity : 1, fill: "both" });
  });
  return svg;
}

// Signed in, and the page is there: nothing of it is seen before its branch comes to it
// time: another one than config.yaml has, to try it (look-fields.js)
function growPage(time) {
  if (time === undefined) time = LOOK.grow;
  var slow = time / GROW_TIME;
  var root = document.documentElement, bar = document.querySelector(".topbar.is-lined"), top = bar && bar.wire;
  growEnd();
  if (!top || !top.lits || !top.lits.length || document.hidden || !slow || prefersReducedMotion() || !root.animate || !window.MutationObserver || dialogIsOpen()) return;
  var opens = document.querySelector(".columns").offsetHeight > 0 && (state.selected || state.restoreSelection);
  growing = {
    began: growClock(), // on the clock of the page's animations
    slow: slow, last: GROW_END + time, // how many times as long as that, and after how long it ends whatever happens
    speed: Math.max(GROW_SPEED * wirePx.scale, wireLong(top.lits[0]) / (opens ? GROW_OPEN : GROW_BAR)) / slow, // pixels of the screen in a ms
    roots: {}, // the list and the page: how far the line has gone when that part begins
    scroll: window.scrollY, mark: null, // where the page is scrolled, and something of it that is seen: { node, top }
    parts: new Map(), // what comes out of its branch: { at, run }, how far the line goes before that and the animation
    seed: growMark(top, false, slow), run: null, over: null, // the drawings: of the mark, of the line, and of what is there only for this moment
    watch: new MutationObserver(growSoon), timer: null, asked: false
  };
  root.dataset.grow = "list page";
  growing.watch.observe(document.querySelector("main"), { childList: true, subtree: true });
  GROW_STOPS.forEach(function (type) { window.addEventListener(type, growEnd, { capture: true, passive: true }); });
  document.addEventListener("visibilitychange", growEnd);
  window.addEventListener("scroll", growSoon, { passive: true }); // back to where it was when the session ended (navigation.js)
  growDraw();
}
function growClock() { var now = document.timeline.currentTime; return now === null ? performance.now() : +now; }

// Something on the way has been drawn anew: all of it is put in its place again before that is seen
function growSoon() {
  if (!growing || !growing.speed || growing.asked) return;
  growing.asked = true;
  Promise.resolve().then(function () { if (growing && growing.speed) growDraw(); });
}

function growEnd() {
  var it = growing;
  delete document.documentElement.dataset.grow;
  if (!it) return;
  growing = null;
  if (it.seed) it.seed.remove();
  if (!it.speed) return;
  clearTimeout(it.timer);
  it.watch.disconnect();
  if (it.run) it.run.clear();
  if (it.over) it.over.remove();
  it.parts.forEach(function (one) { one.run.cancel(); });
  GROW_STOPS.forEach(function (type) { window.removeEventListener(type, growEnd, { capture: true }); });
  document.removeEventListener("visibilitychange", growEnd);
  window.removeEventListener("scroll", growSoon);
}

// First all is asked for, then all is written: between the two the page is laid out once, and not again for each of its parts
function growDraw() {
  var it = growing, speed = it.speed, first = GROW_FIRST * it.slow, out = GROW_TWIG * it.slow, comes = GROW_LEAF * it.slow, now = growClock() - it.began, scale = wirePx.scale, high = window.innerHeight, waits = false, ends = 0;
  var bar = document.querySelector(".topbar"), top = bar.wire, r = (wireRing(10) - wirePx.thick) / 2, cut = wirePx.cut, narrow = window.innerWidth <= 820;
  // The page is back where it was scrolled to when the session ended: other things of it are seen now, and they come from there on.
  // A gone top bar is that of a phone: then nothing of the way along it is seen, and all begins at the upper end of the window.
  var jumped = it.scroll !== window.scrollY && !!it.mark && Math.abs(it.mark.node.getBoundingClientRect().top - it.mark.top) > 1, gone = barAway();
  it.asked = false; it.scroll = window.scrollY; it.mark = null;
  if (now > it.last || !top.lits.length) { growEnd(); return; }
  var columns = document.querySelector(".columns"), open = columns.offsetHeight > 0, host = open ? document.getElementById("detail") : all(".workspace-main > section")[0];
  var goes = narrow ? document.querySelector(".workspace-main") : host; // what is scrolled with the page
  var run = lineRun(), moves = [], root = document.documentElement, still = root.dataset.grow.split(" "); // still: what is not seen yet

  // ---- what comes out of a branch. at: how far the line goes before it gets there ----
  function move(node, frames, at, time, easing) { // one that has not begun yet may have got another place since: above it something has been put in
    var was = jumped && goes && goes.contains(node) ? null : it.parts.get(node);
    if (was && (was.at === at || now >= was.at / speed)) at = was.at;
    else moves.push({ node: node, frames: frames, at: at, time: time, easing: easing || "linear" });
    ends = Math.max(ends, at / speed + time);
  }
  function leaf(node, at) { move(node, [{ offset: 0, opacity: 0 }], at, comes, "cubic-bezier(.2, .7, .3, 1)"); } // it does not move: the line is drawn by where things stand
  // What holds several of them, with what is drawn around them: from above, as fast as the branch. It may still get higher. under: the
  // lower edge of the bar that a scrolled page goes away under. at is where the first of it is seen
  function wipe(node, at, under) {
    var box = node.getBoundingClientRect(), left = box.bottom > high ? box.bottom - high : -GROW_ROUND, past = under - box.top > 1 ? under - box.top : -GROW_ROUND;
    function above(rest) { return { clipPath: "inset(" + -GROW_ROUND + "px " + -GROW_ROUND + "px " + rest + ")" }; }
    move(node, [above("calc(100% + " + -past + "px)"), above(left + "px")], at + Math.min(0, past) * scale, Math.max(0, box.height - past - left) * scale / speed);
  }
  function lid(node, at) { move(node, [{ offset: 0, borderTopColor: "transparent" }], at, comes); } // a bar over the page, in its colour: what lies under it is not seen through it, so of itself only its edge comes
  function held(node, at) { Array.prototype.filter.call(node.children, seen).forEach(function (one) { leaf(one, at); }); }
  function seen(node) { var box = node && node.getClientRects().length ? node.getBoundingClientRect() : null; return box && box.width && box.bottom > 0 && box.top < high ? box : null; }
  function all(what, within) { return Array.prototype.filter.call((within || document).querySelectorAll(what), seen); }

  // ---- the top bar, from the foot of the V to both sides ----
  placeWire(top);
  var brand = top.brand, foot = brand.mark && brand.mark.foot, main = top.lits[0], y = wireBox(bar).bottom - top.y - wirePx.half, clip = "url(#wire-top-clip)", ink = run.ink(top);
  var stands = !!foot && main[0][0] === foot.x && main[0][1] < y, x0 = foot ? foot.x : brand.word ? brand.word.leg : main[0][0]; // the line begins at the foot, or passes under it
  var far = stands ? 0 : wireFar(main, [x0, y]) || 0, right = wireFrom(main, far), left = far ? wireFrom(main.slice().reverse(), wireLong(main) - far) : null;
  var onto = first * speed + (stands ? main[0][1] - foot.y : foot ? y - foot.y : 0);
  function reach(x) { return gone ? 0 : onto + (x < x0 ? x0 - x : wireTo(right, x, 0)); } // how far the line goes to a place of the top bar
  if (foot) run.way({ now: ink.now, paint: brand.stand.getAttribute("stroke") }, [[foot.x, foot.y], [foot.x, stands ? main[0][1] : y]], first * speed, null);
  run.way(ink, right, onto, null, clip);
  if (left) run.way(ink, left, onto, null, clip);
  wireWays(top.plain.getAttribute("d")).forEach(function (way) { run.way(ink, way, reach(way[0][0]), null, clip, "wire-plain"); });
  wireWays(top.hair.getAttribute("d")).forEach(function (way, place) { run.way(ink, place ? way : way.slice().reverse(), reach(way[place ? 0 : 1][0]), null, null, "wire-hair"); });
  top.stops.forEach(function (stop) { run.light(ink, stop, onto + wireLong(right)); });
  if (brand.word) { // the y has its leg all the time, and out of the line comes what joins the two
    var leg = brand.wordInk.lastChild, paint = leg.getAttribute("stroke"), up = [brand.word.leg, brand.word.base - wirePx.thick];
    run.way({ now: ink.now, paint: paint }, [[brand.word.leg, y], up], reach(brand.word.leg), null).head.remove();
    wirePart("path", { d: wireWay([up, [brand.word.leg, brand.word.tail]]), stroke: paint }, ink.now);
    run.hide([leg]);
  }
  if (brand.stand) run.hide([brand.stand]);
  all("#nav-back, #topbar-section, .topbar-tools > *", bar).forEach(function (tool) {
    var box = tool.getBoundingClientRect(), from = reach((box.left + box.right) / 2 * scale - top.x);
    leaf(tool, from);
    if (tool.id === "session-clock-host") leaf(top.ground, from);
  });

  // ---- for this moment: a branch beside the page, and what turns off from it ----
  var over = document.createElement("div"), low = gone ? 0 : wireBox(bar).bottom, last = 0, shades = {};
  over.className = "grow-over"; over.setAttribute("aria-hidden", "true");
  var sheet = wireSheet(over), twigs = wirePart("g", {}, sheet.svg), trunk = null, along; // trunk: where the branch stands beside the page. along(y): how far the line goes to that height of the screen
  placeWire(sheet); // in the corner of the window, where it will be
  function branch(way, at) { last = Math.max(last, at + run.way({ now: twigs, paint: "var(--wire-a)" }, way, at, null).long); }
  // from the place x of the branch at 45° to a ring beside a part. at(y): when the branch is there at that height. Gives when that part comes
  function twig(x, end, y, at) {
    var side = end < x ? -1 : 1, turn = y - Math.abs(end - x), slant = r * .7071, name = "grow-" + (side < 0 ? "left" : "right"), shade = shades[name] = shades[name] || wireShade(sheet, name, "wire-from", "wire-to");
    var one = run.way({ now: twigs, paint: shade.paint }, [[x, turn], [+(end - side * slant).toFixed(2), +(y - slant).toFixed(2)]], at(turn), null), there = one.at + out * speed;
    shade.along(x, 0, end, 0);
    one.head.remove(); one.time = out;
    run.light({ now: twigs, paint: "var(--wire-b)" }, { x: end, y: y, size: wireRing(10), class: "is-end" }, there);
    last = Math.max(last, there);
    return one.at + .7 * out * speed;
  }

  var menu = document.querySelector(".nav-rail"), tap = wireTaps.at.menu, draft = document.getElementById("draft-panel"), saves = seen(draft); // the bar with what is not saved, at the lower end of the window
  if (tap) growMenu(reach(tap.at - top.x)); else growSide();
  function growMenu(at) { // down its edge, to the lower end of the window or that bar
    trunk = tap.at - sheet.x;
    along = function (y) { return at + Math.max(0, y - low); };
    run.part(menu.wire, at);
    branch([[trunk, low - sheet.y], [trunk, Math.round((saves ? saves.top : high) * scale) - sheet.y]], at);
    all("button", menu).forEach(function (entry) {
      var box = wireBox(entry), y = wireOn((box.top + box.bottom) / 2 - sheet.y), end = wireOn(box.right - sheet.x - wireLen(menu.clientWidth < 100 ? 3 : 8));
      leaf(entry, entry.classList.contains("active") ? along(y + sheet.y) + .7 * out * speed : twig(trunk, end, y, function (turn) { return along(turn + sheet.y); })); // the open one has its line, and its turn
    });
  }
  function growSide() { // a phone: down the side of the page, and along the menu at its lower end
    var floor = seen(menu) ? wireBox(menu).top - sheet.y + wirePx.half : Math.round(high * scale) - sheet.y, lane = wireOn(5 * scale), under = y + top.y - sheet.y, starts = x0 + (stands ? cut : 0), begins = reach(starts);
    var way = [[starts + top.x - sheet.x, under], [lane + cut, under], [lane, under + cut], [lane, floor - cut], [lane + cut, floor], [Math.round(window.innerWidth * scale), floor]], down;
    if (gone) begins = begin("side", 0, true) - wireTo(way, -sheet.y, 1); // as it comes into the window
    down = begins + wireLong(way.slice(0, 5));
    along = function (y) { return begins + wireTo(way, y - sheet.y, 1); };
    branch(way, begins);
    if (!seen(menu)) return;
    lid(menu, down);
    all("button", menu).forEach(function (entry) { var box = entry.getBoundingClientRect(); leaf(entry, down + (box.left + box.right) / 2 * scale); });
  }

  // ---- what is loaded: it has its place from when it is there ----
  // How far the line has gone when this part begins, or null as long as it is not seen
  function begin(name, at, ready) {
    var was = it.roots[name];
    if (!ready) waits = true;
    if (!was && !ready && now < at / speed + GROW_PATIENCE) { ends = Math.max(ends, at / speed + GROW_PATIENCE); return null; }
    if (!was || now * speed < was.at || !was.ready && ready || jumped && (name !== "list" || narrow)) it.roots[name] = was = { at: Math.max(at, now * speed), ready: ready }; // or the way to it has become another one: the page has got its scrollbar
    still = still.filter(function (one) { return one !== name; });
    return was.at;
  }

  var list = document.getElementById("list"), head = document.getElementById("list-head"), listed = open && head.offsetHeight > 0, hung = wireTaps.at.list, at;
  if (listed) {
    at = begin("list", hung ? reach(hung.at - top.x) : along(low), !list.querySelector(".skeleton"));
    if (at !== null) growList(at);
  }
  function growList(at) {
    var pane = head.parentNode, begins = wireBox(pane), down = Math.max(run.list(at), at + wireBox(head).bottom - Math.max(begins.top, low)), under = head.getBoundingClientRect().bottom;
    wipe(pane, at, low / scale);
    all("button", head).forEach(function (tool) {
      var from = at + (tool.getBoundingClientRect().left * scale - begins.left) * .7;
      leaf(tool, from);
      if (tool.classList.contains("list-find")) leaf(head.querySelector(".search-field"), from); // the glass is painted there
    });
    var rows = list.querySelectorAll(".explorer-folder-row, .explorer-file-row, .explorer-definition, .skeleton, .explorer-empty");
    for (var i = 0; i < rows.length; i++) { // of a long list those that are seen
      var box = rows[i].getBoundingClientRect();
      if (box.top > high) break;
      if (!box.height || box.bottom <= under) continue;
      leaf(rows[i], down + Math.max(0, (box.top + box.bottom) / 2 - under) * scale);
      if (narrow) it.mark = it.mark || { node: rows[i], top: box.top };
    }
  }

  if (host && host.offsetHeight) growHost();
  function growHost() {
    var page = columns.wire, lined = open && page && page.stop, under = low, way; // way(y): how far the line goes until it is as low as that. under: what has been scrolled up lies under a bar that ends there
    at = begin("page", lined ? gone ? 0 : onto + wireLong(right) + r : along(low), !host.querySelector(".skeleton") && host.childElementCount > 0 && !(state.overviewOpen && !overview.facts && !host.querySelector(".state-box")));
    if (at === null) return;
    if (lined) {
      var took = run.page(at, function (x) { return begin("hung", reach(x), true); }), tabs = took[0], back = document.getElementById("detail-back"), turn = tabs.way[tabs.way.length - 1][1] + page.y; // turn: where the tabs have their ring
      if (seen(back)) { under = Math.max(low, wireBox(back).bottom); held(back, at); } // it lies over the page, in its colour: what goes away under it would be seen through it if all of it came
      way = function (y) {
        var one = took[1] && y > turn ? took[1] : tabs;
        return !took[1] && turn < under ? at + Math.max(0, y - under) : one.at + wireTo(one.way, y - one.sheet.y, 1);
      };
    } else way = function (y) { return at + Math.max(0, y - low); };
    var parts = growParts(host), gap = trunk === null || lined || listed ? [1, 0] : [trunk + wireLen(16), trunk + wireLen(60)]; // room for a twig
    var edges = parts.map(function (one) { return one.box.left * scale - sheet.x; }), side = Math.min.apply(null, edges);
    parts.forEach(function (one, place) {
      var box = one.box, left = edges[place], y = wireOn((box.top + Math.min(box.height / 2, 22)) * scale - sheet.y), beside = lined ? 0 : (left - side) * .5;
      if (!one.holds && box.top * scale > under && !it.mark) it.mark = { node: one.node, top: box.top };
      if (one.holds) wipe(one.node, way(Math.max(box.top * scale, under)) + beside, under / scale);
      else if (narrow && box.top * scale < low + 2 && one.node.classList.contains("wiki-outline")) held(one.node, way(low)); // as the way back
      else if (one.node.classList.contains("configs-dock")) { lid(one.node, way(box.top * scale)); held(one.node, way(box.top * scale)); }
      else if (lined && one.node.classList.contains("detail-tabs-row")) { // the line goes from the last one to the one that is open
        all(".does-views, .detail-tab", one.node).forEach(function (tab) {
          var box = tab.getBoundingClientRect(), x = (box.left + box.right) / 2 * scale - page.x;
          var views = tab.matches(".does-views"), from = views ? way(box.top * scale) : tabs.at + wireLong(tabs.way) - Math.max(0, x - page.stop[0]);
          leaf(tab, from);
          if (views) leaf(page.ground, from);
        });
      } else if (left > gap[0] && left < gap[1] && y + sheet.y - (left - trunk) > low) leaf(one.node, twig(trunk, wireOn(trunk + Math.min(wireLen(12), left - trunk - r - wireLen(4))), y, function (turn) { return way(turn + sheet.y); }));
      else leaf(one.node, way(Math.max(y + sheet.y, under)) + beside);
    });
  }
  ["kinds", "wiki", "page"].forEach(function (name) { // not before the page they are on
    var tap = wireTaps.at[name], from = tap && tap.lit && it.roots.page ? Math.max(reach(tap.at - top.x), it.roots.page.at) : null;
    if (from !== null) { if (name === "wiki") run.wiki(from); else if (name === "page") run.part((lanePage() || {}).lanes, from); else run.files(from); }
  });
  var float = document.getElementById("wiki-float"), book = seen(document.getElementById("wiki-float-toggle"));
  if (seen(float)) leaf(float, book ? reach((book.left + book.right) / 2 * scale - top.x) : onto); // the Wiki beside the editor hangs from its tool
  if (saves) { wipe(draft, along(saves.top * scale)); held(draft, along(saves.top * scale)); }

  // ---- now it is written ----
  if (it.run) it.run.clear();
  if (it.over) it.over.remove();
  it.run = run; it.over = over;
  document.body.appendChild(over);
  root.dataset.grow = still.join(" ");
  if (jumped && goes) it.parts.forEach(function (one, node) { if (goes.contains(node)) { one.run.cancel(); it.parts.delete(node); } }); // what is seen of it now is all in moves
  moves.forEach(function (one) {
    var was = it.parts.get(one.node), run = one.node.animate(one.frames, { duration: one.time, delay: one.at / speed, easing: one.easing, fill: "backwards" });
    run.startTime = it.began;
    if (was) was.run.cancel();
    it.parts.set(one.node, { at: one.at, run: run });
  });
  // when all is there, what grew for this moment goes again
  if (!waits) {
    twigs.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 340 * it.slow, delay: last / speed + 160 * it.slow, fill: "both" }).startTime = it.began;
    ends = Math.max(ends, last / speed + 500 * it.slow);
  }
  run.play(speed, it.began);
  ends = Math.max(ends, run.longest / speed + 160);
  it.watch.takeRecords(); // the drawings themselves are nothing new
  clearTimeout(it.timer);
  it.timer = waits ? setTimeout(growDraw, ends > now ? ends - now + 20 : it.last - now + 20) : setTimeout(growEnd, Math.max(20, ends - now + 40));
}

// The parts of a page that come one after the other, as far as they are seen: what stands in it, and of what is high the parts of
// that, after that itself (holds)
function growParts(host) {
  var parts = [];
  (function look(node, depth) {
    Array.prototype.forEach.call(node.children, function (one) {
      var box = one.getBoundingClientRect(), words = Array.prototype.some.call(one.childNodes, function (text) { return text.nodeType === 3 && text.data.trim(); });
      if (!box.width || !box.height || box.bottom < 0 || box.top > window.innerHeight || one.classList.contains("wire")) return;
      var holds = box.height >= 120 && depth < 5 && !words && one.childElementCount > 0;
      parts.push({ node: one, box: box, holds: holds });
      if (holds) look(one, depth + 1);
    });
  })(host, 0);
  return parts;
}

// The rest of a way from so far on
function wireFrom(way, far) {
  for (var i = 1; i < way.length; i++) {
    var from = way[i - 1], to = way[i], long = wireLong([from, to]);
    if (far < long) return [[from[0] + (to[0] - from[0]) * far / long, from[1] + (to[1] - from[1]) * far / long]].concat(way.slice(i));
    far -= long;
  }
  return way.slice(-1);
}
// How far a way goes until it is as far to the right (axis 0) or as low (1) as this place
function wireTo(way, place, axis) {
  for (var i = 1, gone = 0; i < way.length; i++) {
    var from = way[i - 1][axis], to = way[i][axis], long = wireLong([way[i - 1], way[i]]);
    if (to >= place) return gone + (to > from ? long * Math.max(0, place - from) / (to - from) : 0);
    gone += long;
  }
  return gone;
}
