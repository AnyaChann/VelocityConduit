"use strict";

// M44d: the line of the page goes on through what the pages and the tabs of a definition hold: Overview, Try it, Recent runs,
// Links, Backups, Configs and About. Whoever builds one of them says so in the page itself: a .ln-lane holds .ln-stop, and the
// head of each of those begins with a .ln-knot, a place as large as the ring that is drawn there.
//   data-run="through"  its stops lie on the line, one under the other
//   data-run="off"      the line goes down beside them and turns off to each
//   data-run="row"      the line turns off once and goes on to the right through all of them; under each other on a phone, as off
//   data-run="join"     each of them comes to the line, which goes on below them
// A stop can hold lanes too: those hang from its ring. data-dark: no light goes to it. data-open on a lane: it goes on a little.
function knot(kind, size, inside) {
  return el("span", { class: "ln-knot is-" + (size || "m"), "data-kind": kind || "plain", "aria-hidden": "true" }, inside ? [inside] : null);
}
function knotIcon(name) { return el("i", { class: "ln-ic is-" + name }); }
function lane(run, stops, extra) { return el("div", Object.assign({ "data-run": run }, extra || {}, { class: "ln-lane" + (extra && extra.class ? " " + extra.class : "") }), stops); }
function laneStop(ring, head, inside, extra) {
  var more = Object.assign({}, extra || {});
  more.class = "ln-stop" + (more.class ? " " + more.class : "");
  return el("div", more, [el("div", { class: "ln-head" }, [ring].concat(head))].concat(inside || []));
}
// A small button that is only its icon
function laneTool(icon, label, onclick, extra) {
  return withIcon(el("button", Object.assign({ type: "button", class: "link page-tool is-icon", "aria-label": label, title: label, text: label, onclick: onclick }, extra || {})), icon);
}
// A name that leads to something, or only a name
function laneName(words, onclick, extra) {
  return onclick ? el("button", Object.assign({ type: "button", class: "ln-name is-way", title: words, text: words, onclick: onclick }, extra || {})) : el("span", Object.assign({ class: "ln-name", title: words, text: words }, extra || {}));
}

var KNOT_RINGS = { s: 8, m: 10, l: 24, xl: 32 }; // as in css/lanes.css
function shownLane(host) { return Array.prototype.filter.call(host.querySelectorAll(".ln-lane"), function (one) { return one.offsetHeight > 0; })[0] || null; }

// Draws the lanes of a host. options: from(sheet): the way on which the line comes, which goes on from the end of that; into(sheet):
// the way from the ring at the open tab to there; lit: whether there is light on it. Each way begins and ends in the middle of a
// ring, where it is not seen: so the current finds the way from one to the next (current.js)
function drawLanes(host, options) {
  var sheet = host.lanes, top = shownLane(host), plain = [], lit = [], rings = [], low = 0;
  if (!sheet) sheet = host.lanes = lineSheet(host, "lanes-" + (drawLanes.count = (drawLanes.count || 0) + 1));
  if (sheet.svg.parentNode !== host) host.appendChild(sheet.svg); // what it holds has been written anew
  placeWire(sheet, Math.floor(host.getBoundingClientRect().height * wirePx.scale));
  if (!top) { paintWire(sheet, {}); return; }
  watchWire(top, drawAllLanes);
  var cut = wirePx.cut, from = options.from ? options.from(sheet) : null, source = from && { way: from, x: from[from.length - 1][0], y: from[from.length - 1][1] };

  function spot(ring) {
    var box = wireBoxOn(sheet, ring), size = wireRing(KNOT_RINGS[(/is-(s|m|l|xl)\b/.exec(ring.className) || [])[1]] || 10);
    return { x: wireOn((box.left + box.right) / 2), y: wireOn((box.top + box.bottom) / 2), size: size, kind: ring.getAttribute("data-kind") };
  }
  function ringOf(stop) { return stop.querySelector(":scope > .ln-head > .ln-knot, :scope > .ln-head > .ln-run > .ln-knot, :scope > .dryrun-step > .ln-knot, :scope > .dryrun-branch > .ln-knot"); }
  function put(way, kind, dark) { (options.lit !== false && !dark && kind !== "plain" && kind !== "pin" ? lit : plain).push(way); }
  function ring(at) { low = Math.max(low, at.y); rings.push({ x: at.x, y: at.y, size: at.size, class: "is-" + (options.lit === false && at.kind === "end" ? "plain" : at.kind) }); }
  function on(at, way) { return (at.way || [[at.x, at.y]]).concat(way); }
  function down(at, to) { // straight, and only at the end over to it
    var far = Math.abs(to.x - at.x);
    return on(at, !far ? [[to.x, to.y]] : to.y - far > at.y ? [[at.x, to.y - far], [to.x, to.y]] : wireDown([at.x, at.y], [to.x, to.y]).slice(1));
  }

  function walk(one, at, dark) {
    var run = one.getAttribute("data-run"), open = one.getAttribute("data-open");
    var stops = Array.prototype.filter.call(one.querySelectorAll(".ln-stop"), function (stop) { return stop.parentNode.closest(".ln-lane") === one && stop.offsetHeight > 0 && ringOf(stop); });
    var spots = stops.map(function (stop) { return spot(ringOf(stop)); }), last = spots[spots.length - 1];
    if (!last) return;
    if (run === "row" && spots.length > 1 && spots[0].y !== spots[1].y) run = "off";
    if (run === "row" && at) put(on(at, [[at.x, last.y - cut], [at.x + cut, last.y], [last.x, last.y]]), "end", dark);
    spots.forEach(function (here, place) {
      var stop = stops[place], no = dark || stop.hasAttribute("data-dark");
      if (run === "through" && at && Math.abs(here.x - at.x) < 3 * wirePx.scale) here.x = at.x; // a ring of another size has its middle a part of a pixel further
      if (run === "join" && at) put([[here.x, here.y], [at.x + cut, here.y], [at.x, here.y + cut], [at.x, here.y + cut + wirePx.thick]], here.kind, no);
      if (run === "off" && at) put(on(at, [[at.x, here.y - cut], [at.x + cut, here.y], [here.x, here.y]]), here.kind, no);
      if (run === "through") {
        if (at) put(down(at, here), stop.hasAttribute("data-goes") ? "end" : here.kind, no);
        at = here;
      }
      ring(here);
      Array.prototype.forEach.call(stop.querySelectorAll(".ln-lane"), function (inner) { if (inner.parentNode.closest(".ln-stop") === stop) walk(inner, here, no); });
    });
    if (open !== null && at) put(on(at, [[at.x, at.y + wireLen(5 + (+open || 20))]]), "plain", true);
  }

  if (options.into) {
    var into = options.into(sheet);
    if (into.length > 1) { put(into, "end"); rings.push(Object.assign(nodeStop(into[1][0], into[1][1]), options.lit === false ? {} : { class: "is-end" })); }
  }
  walk(top, source, false);
  sheet.shade.along(0, source ? source.y : 0, 0, Math.max(low, 1));
  paintWire(sheet, { plain: plain.map(wireWay).join(""), lit: lit }, rings);
}

// ---- the pages that the line comes to from the top bar -----------------------------------------------------------------------
var LANE_PAGES = { overviewOpen: "overview-host", configsOpen: "configs-host", aboutOpen: "about-host", backupsOpen: "backups-body" };
function lanePage() {
  var open = state && state.session && Object.keys(LANE_PAGES).filter(function (key) { return state[key]; })[0], host = open && document.getElementById(LANE_PAGES[open]);
  // the outline of the settings stays where it is while they move, and so does its line
  if (open === "configsOpen") {
    var outline = document.querySelector(".config-outline"), wide = window.innerWidth > 820, other = wide ? host : outline;
    if (other && other.lanes) other.lanes.svg.remove(); // the window was of another width
    if (wide) host = outline;
  }
  return host && host.offsetHeight && shownLane(host) && shownLane(host).querySelector(".ln-knot") ? host : null;
}
function drawPageLanes() {
  var host = lanePage();
  if (!host) { tapWire("page", null); return; }
  drawLanes(host, { from: function (sheet) {
    var first = wireBoxOn(sheet, shownLane(host).querySelector(".ln-knot")), x = wireOn((first.left + first.right) / 2), top = wireBoxOn(sheet, host).top;
    // on a phone the files stand over their versions: there it is the line past those that goes on, down the edge of the page
    var files = window.innerWidth <= 820 && host.id === "backups-body" && document.querySelector(".backups-columns .list-head"), y = (first.top + first.bottom) / 2;
    if (files && y + sheet.y > wireBox(document.querySelector(".topbar")).bottom + wireLen(24)) {
      var head = wireBoxOn(sheet, files), side = wireOn(head.left + 6 * wirePx.scale);
      tapWire("page", null);
      return [[side, head.bottom - wirePx.half - wirePx.cut], [side, wireOn(y) - (x - side)], [x, wireOn(y)]];
    }
    tapWire("page", x + sheet.x, true);
    return branchWay("page", x, top, false);
  } });
}

// ---- what hangs under the tabs of a definition: Try it, Recent runs, Links -----------------------------------------------------
function laneTab() {
  var panel = document.querySelector("#detail .detail-panel:not([hidden]) .ln-tab");
  return panel && panel.offsetHeight ? panel : null;
}
function drawTabLanes() {
  var host = laneTab(), page = pageWire();
  if (!host || !page.stop) return;
  var row = document.getElementById("detail-tabs").closest(".detail-tabs-row");
  drawLanes(host, {
    lit: !!page.on && !page.waits,
    into: function (sheet) { return wireInto(sheet, wireLane(sheet, row)); },
    from: function (sheet) { placeWire(page); return [[wireLane(sheet, row), page.stop[1] + page.y - sheet.y]]; }
  });
}

// ---- the files that have saved versions: the branch of their list goes on from its head down past them, to the one that is open ------
// It is a part of the list, so scrolling that costs nothing. Says whether it is lit, or null where there is nothing to lead to.
function drawBackupFiles(moving, own) {
  var list = document.getElementById("backups-groups"), head = document.querySelector(".backups-columns .list-head"), knots = list ? Array.prototype.slice.call(list.querySelectorAll(".ln-knot")) : [];
  if (!list || !head || !list.offsetHeight) return null;
  var sheet = list.wire, open = null, cut = wirePx.cut, size = wireRing(KNOT_RINGS.s), rings = [], twigs = [];
  function leads(on) { if (head.leads !== on) { head.leads = on; if (!own && head.wire) drawKindsWire(); } return on; } // what comes to it from the head of the list
  if (!knots.length) { if (sheet) { sheet.svg.remove(); paintWire(sheet, {}); sheet.long = undefined; } return leads(null); }
  if (!sheet) { sheet = list.wire = lineSheet(list, "wire-files"); watchWire(list, function () { drawBackupFiles(); }); }
  if (sheet.svg.parentNode !== list) list.appendChild(sheet.svg);
  placeWire(sheet, Math.ceil(wireBox(knots[knots.length - 1]).bottom - wireBox(list).top + (list.scrollTop + 8) * wirePx.scale));
  var x = wireOn(wireBoxOn(sheet, head).left + (window.innerWidth <= 820 ? 6 : 12) * wirePx.scale), top = Math.round(wireBoxOn(sheet, list).top + list.scrollTop * wirePx.scale);
  knots.forEach(function (one) {
    var box = wireBoxOn(sheet, one), at = { x: wireOn((box.left + box.right) / 2), y: wireOn((box.top + box.bottom) / 2), size: size }, on = one.parentNode.querySelector(".target-selected");
    at.class = on ? "is-end" : "is-plain";
    if (on) open = at; else twigs.push([[x, at.y - cut], [x + cut, at.y], [at.x - (size - wirePx.thick) / 2, at.y]]);
    rings.push(at);
  });
  var low = rings[rings.length - 1].y - cut;
  sheet.shade.along(x, 0, x + wireLen(20), 0);
  runWire(sheet, open && open.y, null, moving, function (now) {
    var lit = [];
    if (open) lit.push(now < open.y - cut ? [[x, top], [x, now]] : [[x, top], [x, open.y - cut], [x + cut, open.y], [open.x - (size - wirePx.thick) / 2, open.y]]);
    if (open && now > open.y) lit.push([[x, open.y - cut], [x, now - cut]]); // it comes back from one further down
    paintWire(sheet, { plain: [[[x, top], [x, low]]].concat(twigs).map(wireWay).join(""), lit: lit }, rings);
  });
  return leads(!!open);
}
function drawAllLanes() { drawPageLanes(); drawTabLanes(); }
