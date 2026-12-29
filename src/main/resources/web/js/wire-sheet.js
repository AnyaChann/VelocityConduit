// M42: drawing in pixels of the screen. Borders, masks, clips and strokes that are given in CSS pixels are each rounded in
// their own way at 125 or 150 %: where two of them met there was a step, a gap or a blurred edge. On a sheet one unit is one
// pixel of the screen, whatever the display is scaled to, and it begins on a whole one, so what should meet does.
// The line of the page (shell-wire.js, current.js), the name in the top bar (brand.js) and the Wiki's outline are drawn on one.

// the pixels of the screen in a CSS pixel, and how many of them a line is thick, a bend is wide and a sheet is at least
var wirePx = { scale: 0, thick: 2, half: 1, cut: 7, side: 64 };

// Asked before every drawing: the page may have been zoomed, or moved to another screen. What stands on the line has its middle
// where the line has it, so it is an odd number of pixels wide when the line is, and an even one when not (css/tokens.css).
function fitWire() {
  var scale = window.devicePixelRatio || 1;
  if (scale === wirePx.scale) return;
  var thick = Math.max(1, Math.round(2 * scale)), root = document.documentElement.style;
  wirePx = { scale: scale, thick: thick, half: thick / 2, cut: Math.round(7 * scale), side: wireSide(scale) };
  root.setProperty("--wire-w", wireCss(thick));
  [["--track", 36], ["--ring", 24], ["--stop", 16], ["--plus", 10], ["--dot", 8]].forEach(function (one) { root.setProperty(one[0], wireCss(wireRing(one[1]))); });
}

// A sheet is whole in pixels of the screen and in CSS pixels too. Chrome lays the page out in the first and Safari in the second,
// and what is not whole there is cut off: the drawing would come out a little smaller, and far from its corner beside its pixels.
function wireSide(scale) {
  for (var css = 20; css <= 64; css++) if (Math.abs(css * scale - Math.round(css * scale)) < .001) return Math.round(css * scale);
  return 64;
}

function wireLen(size) { return Math.round(size * wirePx.scale); } // a length in CSS pixels, in whole pixels of the screen
function wireRing(size) { var whole = wireLen(size); return (whole - wirePx.thick) % 2 ? whole + 1 : whole; }
function wireCss(pixels) { return (pixels + .004) / wirePx.scale + "px"; } // and back. The rest is lost in rounding, and keeps it from falling below
function wireWhole(at) { return Math.floor(at + .51); } // where the browser puts an edge that lies at this place
function wireOn(at) { return Math.round(at - wirePx.half) + wirePx.half; } // the middle of a line that is sharp, nearest to this place

// Where a box is painted, in pixels of the screen
function wireBox(node) {
  var box = node.getBoundingClientRect(), scale = wirePx.scale;
  return { left: wireWhole(box.left * scale), top: wireWhole(box.top * scale), right: wireWhole(box.right * scale), bottom: wireWhole(box.bottom * scale) };
}

function wirePart(name, attributes, parent) {
  var node = document.createElementNS("http://www.w3.org/2000/svg", name);
  Object.keys(attributes).forEach(function (key) { node.setAttribute(key, attributes[key]); });
  if (parent) parent.appendChild(node);
  return node;
}

function wireSheet(holder) {
  var svg = wirePart("svg", { class: "wire", "aria-hidden": "true", preserveAspectRatio: "none" }, holder);
  return { svg: svg, x: 0, y: 0, left: 0, top: 0, high: 0, scale: 0 };
}

// Puts the corner of a sheet on a whole pixel, wherever its holder begins, and says where that is (x and y, on the screen).
// Only its corner matters, since what is drawn may reach out of it; high is for a drawing of many thousand pixels.
function placeWire(sheet, high) {
  fitWire();
  var scale = wirePx.scale, style = sheet.svg.style;
  high = Math.max(wirePx.side, high || 0);
  if (sheet.scale !== scale || sheet.high !== high) {
    sheet.scale = scale; sheet.high = high;
    style.width = wireCss(wirePx.side); style.height = wireCss(high);
    sheet.svg.setAttribute("viewBox", "0 0 " + wirePx.side + " " + high); sheet.svg.setAttribute("stroke-width", wirePx.thick);
  }
  var box = sheet.svg.getBoundingClientRect(), x = box.left * scale, y = box.top * scale, right = wireWhole(x) - x, down = wireWhole(y) - y;
  var near = scale / 60 + .005; // a browser keeps a place in 60ths or 64ths of a CSS pixel, so no nearer than that
  if (Math.abs(right) > near || Math.abs(down) > near) {
    var over = far(sheet.left + right), under = far(sheet.top + down);
    sheet.left += right - over; sheet.top += down - under; x -= over; y -= under;
    style.left = Math.round(sheet.left / scale * 64) / 64 + "px"; style.top = Math.round(sheet.top / scale * 64) / 64 + "px";
  }
  sheet.x = wireWhole(x); sheet.y = wireWhole(y);
  // Whole pixels, that a holder which is moved by parts of one, many times, does not leave its sheet behind. Not at half a one:
  // there it would go to and fro, and what is drawn on it with it
  function far(at) { return Math.abs(at) > .75 ? Math.round(at) : 0; }
}

function wireWay(points) { return "M" + points.map(function (one) { return one[0] + " " + one[1]; }).join("L"); }
function wireWays(d) { // and back: the ways of a path that wireWay has written
  return String(d || "").split("M").filter(Boolean).map(function (way) { return way.split("L").map(function (at) { return at.trim().split(" ").map(Number); }); }).filter(function (way) { return way.length > 1; });
}

// The colour of a line: from one of its two to the other, along a stretch of the sheet. copy puts the same into another drawing
// of it, where the two are others (current.js).
function wireShade(sheet, id, from, to) {
  var shade = wirePart("linearGradient", { id: id, gradientUnits: "userSpaceOnUse", x1: 0, y1: 0, x2: 0, y2: 0 }, sheet.svg);
  wirePart("stop", { offset: 0, class: from }, shade); wirePart("stop", { offset: 1, class: to }, shade);
  return { node: shade, paint: "url(#" + id + ")", along: function (x1, y1, x2, y2) {
    shade.setAttribute("x1", x1); shade.setAttribute("y1", y1); shade.setAttribute("x2", x2); shade.setAttribute("y2", y2);
  }, copy: function (svg) {
    svg.appendChild(shade.cloneNode(true)).id = id + "-new";
    return "url(#" + id + "-new)";
  } };
}

fitWire(); // before the page is laid out for the first time
