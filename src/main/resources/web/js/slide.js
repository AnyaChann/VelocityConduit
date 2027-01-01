"use strict";

// What opens and closes on the page does so in one movement: its height runs from what it was to what it is now, and what comes or goes
// with it fades. Whatever asks the page sees the new state at once; only what is seen takes a moment. A drawing of the page again does not
// move (stillSlide), nor does anything where the person or the owner wants no such movement. The line follows (tree-wire.js, shell-wire.js).
var SLIDE = { least: 150, most: 260, ease: "cubic-bezier(.2, .6, .2, 1)" }; // ms
var SLIDE_EDGES = ["marginTop", "marginBottom", "paddingTop", "paddingBottom", "borderTopWidth", "borderBottomWidth"];
var slides = { on: [], still: 0 };

function slidesNow() {
  var root = document.documentElement;
  return !slides.still && !document.hidden && !prefersReducedMotion() && !root.hasAttribute("data-no-slide") && !!root.animate;
}
// Nothing that run opens or closes moves
function stillSlide(run) { slides.still++; try { return run(); } finally { slides.still--; } }
function slideSeen(node) { return !!node && node.isConnected && node.getClientRects().length > 0; }

function slideShape(node) {
  var style = getComputedStyle(node), shape = { height: parseFloat(style.height) || 0 };
  SLIDE_EDGES.forEach(function (edge) { shape[edge] = parseFloat(style[edge]) || 0; });
  return shape;
}
function slideFrame(shape) { return Object.keys(shape).reduce(function (frame, key) { frame[key] = shape[key] + "px"; return frame; }, {}); }

// How far everything around it is scrolled: measuring a shorter page must not move it
function slideScrolls(node) {
  var held = [];
  for (var one = node; one; one = one.parentElement) if (one.scrollTop) held.push([one, one.scrollTop]);
  return function () { held.forEach(function (two) { if (Math.abs(two[0].scrollTop - two[1]) > 1) two[0].scrollTo({ top: two[1], behavior: "instant" }); }); };
}

// how: { shut, parts: what fades, end: called once it is over }
function runSlide(node, from, to, how) {
  var room = Math.max(0, window.innerHeight - node.getBoundingClientRect().top + 120), high = Math.max(from.height, to.height), low = Math.min(from.height, to.height);
  if (room <= low || Math.abs(from.height - to.height) < 2) { how.end(); return; } // nobody would see it
  if (high > room) { high = room; if (how.shut) from = Object.assign({}, from, { height: high }); else to = Object.assign({}, to, { height: high }); } // what is below the window takes no time
  var time = Math.min(SLIDE.most, SLIDE.least + (high - low) * .25), timing = { duration: time, easing: SLIDE.ease, fill: "both" };
  node.classList.add("is-sliding");
  node.classList.toggle("is-shutting", !!how.shut);
  var moves = [node.animate([slideFrame(from), slideFrame(to)], timing)].concat(how.parts.map(function (part) {
    return part.animate([{ opacity: how.shut ? 1 : 0 }, { opacity: how.shut ? 0 : 1 }], timing);
  }));
  var slide = node.slides = { end: function () {
    if (node.slides !== slide) return;
    node.slides = null;
    slides.on.splice(slides.on.indexOf(node), 1);
    node.classList.remove("is-sliding", "is-shutting");
    how.end();
    moves.forEach(function (move) { move.cancel(); });
    if (node.closest("#list")) drawListWire(); else drawBranches();
  } };
  slides.on.push(node);
  moves[0].onfinish = slide.end;
  followSlides();
}
// The line of the list knows nothing of the height of a row, so it is told
function followSlides() {
  if (slides.frame) return;
  slides.frame = requestAnimationFrame(function () {
    slides.frame = null;
    if (slides.on.some(function (node) { return !!node.closest("#list"); })) drawListWire();
    if (slides.on.length) followSlides();
  });
}

// A picture of what was taken away, to fade where it stood. In the flow of the page, or over it (flat)
function slideGhost(node) {
  var ghost = node.cloneNode(true), was = node.querySelectorAll("input, textarea, select"), now = ghost.querySelectorAll("input, textarea, select");
  Array.prototype.forEach.call(was, function (input, at) { now[at].value = input.value; });
  [ghost].concat(Array.prototype.slice.call(ghost.querySelectorAll("*"))).forEach(function (one) { ["id", "name", "for", "data-unsaved-input", "aria-live", "role"].forEach(function (name) { one.removeAttribute(name); }); });
  ghost.inert = true;
  ghost.setAttribute("aria-hidden", "true");
  ghost.classList.add("is-leaving");
  return ghost;
}

// box: what gets higher or lower at its foot, or a way to find it when change draws it anew. change: opens or closes something in it.
// what: { keep(box): [what stays to be seen while it closes, though it is hidden], gone: what change takes away }
function slideBox(box, change, what) {
  var find = typeof box === "function" ? box : function () { return box; }, old = find(), moves = slidesNow() && slideSeen(old), from = moves && slideShape(old), ghost = null, place = null, scrolls = moves && slideScrolls(old);
  what = what || {};
  if (moves && slideSeen(what.gone)) {
    ghost = slideGhost(what.gone);
    var own = old.getBoundingClientRect(), seen = what.gone.getBoundingClientRect(), style = getComputedStyle(what.gone);
    place = { left: seen.left - own.left, top: seen.top - own.top, width: seen.width, height: seen.height, padding: style.padding };
  }
  change();
  if (old && old.slides) old.slides.end();
  if (!moves) return;
  Promise.resolve().then(function () {
    var now = find();
    if (!slideSeen(now)) return;
    if (now.slides) now.slides.end();
    var to = slideShape(now), shut = to.height < from.height, parts = what.keep ? what.keep(now).filter(Boolean) : [];
    if (shut) parts.forEach(function (part) { part.classList.add("is-leaving"); });
    if (shut && ghost) {
      parts = [ghost];
      Object.assign(ghost.style, { position: "absolute", left: "0", top: "0", width: place.width + "px", height: place.height + "px", margin: "0", padding: place.padding });
      now.classList.add("is-sliding"); // it is what the picture is placed in
      now.appendChild(ghost);
      var own = now.getBoundingClientRect(), seen = ghost.getBoundingClientRect();
      ghost.style.left = place.left - (seen.left - own.left) + "px"; ghost.style.top = place.top - (seen.top - own.top) + "px";
      now.classList.remove("is-sliding");
    }
    runSlide(now, from, to, { shut: shut, parts: parts, end: function () {
      if (ghost) ghost.remove();
      parts.forEach(function (part) { part.classList.remove("is-leaving"); });
    } });
    if (shut) scrolls();
  });
}

// What a part takes of the page between others, with its margins and the gap beside it: the shape in which it takes nothing
function slideNothing(node, full) {
  var holder = node.parentElement;
  while (getComputedStyle(holder).display === "contents") holder = holder.parentElement;
  var back = slideScrolls(holder), before = holder.getBoundingClientRect().height, was = node.style.position;
  node.style.position = "absolute";
  var extra = before - holder.getBoundingClientRect().height - full.height;
  node.style.position = was;
  back();
  var flat = { height: 0 };
  SLIDE_EDGES.forEach(function (edge) { flat[edge] = 0; });
  flat.marginBottom = full.marginBottom - extra;
  flat.marginTop = full.marginTop;
  return flat;
}
// It was just put between others
function slideIn(node) {
  if (!slidesNow()) return;
  Promise.resolve().then(function () {
    if (!slideSeen(node) || node.slides) return;
    var full = slideShape(node);
    runSlide(node, slideNothing(node, full), full, { parts: [node], end: function () {} });
  });
}
// Takes it from between others
function slideOut(node) {
  if (!slidesNow() || !slideSeen(node)) { node.remove(); return; }
  var from = slideShape(node), back = slideScrolls(node.parentElement);
  if (node.slides) node.slides.end();
  var full = slideShape(node), to = slideNothing(node, full), ghost = slideGhost(node), style = getComputedStyle(node);
  Object.assign(ghost.style, { paddingLeft: style.paddingLeft, paddingRight: style.paddingRight });
  node.replaceWith(ghost);
  Promise.resolve().then(function () {
    if (!slideSeen(ghost)) { ghost.remove(); return; }
    runSlide(ghost, from, to, { shut: true, parts: [ghost], end: function () { ghost.remove(); } });
    back();
  });
}

// Every fold of the page. Its own click would open it before anyone could see how high it was
document.addEventListener("click", function (event) {
  var summary = event.target.closest && event.target.closest("summary"), fold = summary && summary.parentElement;
  if (!fold || fold.tagName !== "DETAILS" || fold.firstElementChild !== summary || event.defaultPrevented || !slidesNow()) return;
  var inner = event.target.closest("a, button, input, select, textarea, label");
  if (inner && summary.contains(inner)) return;
  event.preventDefault();
  slideBox(fold, function () { fold.open = !fold.open; }, { keep: function () { return Array.prototype.slice.call(fold.children, 1); } });
});

// Where what is opening or closing ends for now: what lies below that is not to be seen yet, or no more
function slideFloor(node) {
  var low = Infinity;
  if (slides.on.length) for (var one = node.closest(".is-sliding"); one; one = one.parentElement && one.parentElement.closest(".is-sliding")) low = Math.min(low, wireBox(one).bottom);
  return low;
}
