// M42: the name as the line writes it. The mark is the drawing of docs/images/logo.svg without its ground. The lettering is made
// for it: strokes as thick as the line, and corners cut at 45° like those of its C. Where the top bar has its line, the V stands
// on it with its lower node and the y with its leg, so what runs along the line lights the name too (shell-wire.js).

// high: from the rim of the upper nodes to that of the lowest, in pixels of the screen. The numbers are those of the logo.
function brandMark(left, top, high) {
  var unit = high / 512, thick = Math.max(1, Math.round(38 * unit));
  if ((thick - wirePx.thick) % 2) thick += thick < 38 * unit || thick < 2 ? 1 : -1; // odd or even as the line is: it stands on it, middle on middle
  var half = thick / 2, fine = Math.max(1, Math.round(21 * unit)), rim = Math.max(1, Math.round(27 * unit));
  function x(at) { return left + (at - 116) * unit; }
  function y(at) { return top + (at - 256) * unit; }
  function on(at, half) { return Math.round(at - half) + half; }
  function node(cx, cy, wide) {
    var whole = Math.round(wide * unit);
    if ((whole - thick) % 2) whole++;
    return { x: on(cx, half), y: on(cy, half), r: (whole - rim) / 2, out: whole / 2 };
  }
  function edge(from, to) { // where a stroke that goes to another place leaves the rim of a node
    var dx = to.x - from.x, dy = to.y - from.y, far = Math.sqrt(dx * dx + dy * dy);
    return [+(from.x + dx / far * from.r).toFixed(2), +(from.y + dy / far * from.r).toFixed(2)];
  }
  var west = on(x(585), half), east = on(x(860), half), north = on(y(275), half), south = on(y(750), half), cut = Math.round(50 * unit);
  var inWest = on(x(645), fine / 2), inNorth = on(y(335.5), fine / 2), inSouth = on(y(687.5), fine / 2), inCut = Math.max(1, Math.round(24 * unit)), inEast = Math.round(x(797));
  var one = node(x(165), y(302), 98), two = node(x(470), y(302), 98), low = node(x(318), y(718), 98), mid = node(west, y(402), 76), upper = node(east, y(410), 98), lower = node(east, y(613), 98);
  var bend = { x: +x(459).toFixed(2), y: +y(454).toFixed(2) }, tip = { x: +x(320).toFixed(2), y: +y(596).toFixed(2) };
  return {
    ways: [
      [edge(low, one), edge(one, low)],
      [edge(low, bend), [bend.x, bend.y], edge(mid, bend)],
      [edge(two, tip), [tip.x, tip.y]],
      [[west, mid.y - mid.r], [west, north + cut], [west + cut, north], [east - cut, north], [east, north + cut], [east, upper.y - upper.r]],
      [[west, Math.round(mid.y + mid.out + 25 * unit)], [west, south - cut], [west + cut, south], [east - cut, south], [east, south - cut], [east, lower.y + lower.r]]
    ],
    fine: [[inEast, inNorth], [inWest + inCut, inNorth], [inWest, inNorth + inCut], [inWest, inSouth - inCut], [inWest + inCut, inSouth], [inEast, inSouth]],
    nodes: [low, one, two, mid, upper, lower], thick: thick, fineThick: fine, rim: rim, foot: { x: low.x, y: low.y + low.r },
    shade: [x(150), y(260), x(900), y(780)], right: Math.round(east + upper.out),
    share: ((low.x - x(150)) * 750 + (low.y + low.r - y(260)) * 520) / (750 * 750 + 520 * 520) / unit // the colour where it stands on the line
  };
}

// left and base: where the V begins and the letters stand
function brandWord(left, base) {
  var thick = wirePx.thick, h = wirePx.half, cut = Math.max(1, wireLen(2)), gap = wireLen(2.6), wide = wireLen(9), cap = base - wireLen(13.5), high = wireLen(10);
  if ((high - thick) % 2) high++; // the bar of the e stands in the middle
  var low = base - high, t = low + h, b = base - h, r = wide - h, letters = [], x = left, leg = null;
  var draw = {
    V: function () {
      var w = wireLen(11.5), middle, run, top, inner;
      if ((w - thick) % 2) w++;
      middle = w / 2; run = (middle - h) / (base - cap); top = thick * Math.sqrt(1 + run * run); inner = cap + (middle - top) / run;
      return { wide: w, solid: [[0, cap], [top, cap], [middle, inner], [w - top, cap], [w, cap], [middle + h, base], [middle - h, base]] };
    },
    e: function () { return { wide: wide, ways: [[[h, low + high / 2], [r, low + high / 2], [r, t + cut], [r - cut, t], [h + cut, t], [h, t + cut], [h, b - cut], [h + cut, b], [wide - wireLen(.8), b]]] }; },
    l: function () { var foot = Math.ceil(h + cut + wireLen(1.2)); return { wide: foot, ways: [[[h, cap], [h, b - cut], [h + cut, b], [foot, b]]] }; },
    o: function () { return { wide: wide, ways: [[[h + cut, t], [r - cut, t], [r, t + cut], [r, b - cut], [r - cut, b], [h + cut, b], [h, b - cut], [h, t + cut]]], shut: true }; },
    c: function () { var w = wide - wireLen(.6); return { wide: w, ways: [[[w, t], [h + cut, t], [h, t + cut], [h, b - cut], [h + cut, b], [w, b]]] }; },
    i: function () { return { wide: thick, ways: [[[h, low], [h, base]], [[h, cap], [h, cap + thick]]] }; },
    t: function () { var stem = wireLen(1.7) + h, foot = Math.ceil(stem + cut + wireLen(1.4)); return { wide: foot, ways: [[[stem, low - wireLen(2.6)], [stem, b - cut], [stem + cut, b], [foot, b]], [[0, t], [foot, t]]] }; },
    y: function () { leg = x + r; return { wide: wide, ways: [[[h, low], [h, b - cut], [h + cut, b], [r, b]], [[r, low], [r, base]]] }; },
    C: function () {
      var w = wireLen(10.4), far = w - h, corner = wireLen(2.7), top = cap + h, lip = wireLen(1);
      return { wide: w, ways: [[[far, top + corner + lip], [far, top + corner], [far - corner, top], [h + corner, top], [h, top + corner], [h, b - corner], [h + corner, b], [far - corner, b], [far, b - corner], [far, b - corner - lip]]] };
    },
    n: function () { return { wide: wide, ways: [[[h, low], [h, base]], [[h, t], [r - cut, t], [r, t + cut], [r, base]]] }; },
    d: function () { return { wide: wide, ways: [[[r, b], [h + cut, b], [h, b - cut], [h, t + cut], [h + cut, t], [r, t]], [[r, cap], [r, base]]] }; },
    u: function () { return { wide: wide, ways: [[[h, low], [h, b - cut], [h + cut, b], [r, b]], [[r, low], [r, base]]] }; }
  };
  function moved(points) { return wireWay(points.map(function (one) { return [+(one[0] + x).toFixed(2), +one[1].toFixed(2)]; })); }
  "VelocityConduit".split("").forEach(function (name) {
    var one = draw[name]();
    letters.push(one.solid ? { solid: moved(one.solid) + "Z", x: x + one.wide / 2 } : { d: one.ways.map(moved).join("") + (one.shut ? "Z" : ""), x: x + one.wide / 2 });
    x += one.wide + gap + (name === "V" ? -wireLen(1.2) : name === "y" ? wireLen(1.6) : 0);
  });
  return { letters: letters, left: left, right: x - gap, base: base, leg: leg, tail: base + wireLen(4) }; // tail: how far the leg of the y goes by itself
}

// Both on a sheet of the bar that holds them. line: the middle of the line that they stand on, or 0 where there is none. hangs:
// where branches go down from that. Beside one of them the foot of the V and the leg of the y would look like a slip, so what
// comes near stands right over it, and the two are one stroke.
function drawBrand(bar, sheet, line, hangs) {
  var place = { mark: bar.querySelector(".brand-mark"), word: bar.querySelector(".brand-word") }, brand = sheet.brand;
  if (!brand) {
    brand = sheet.brand = { mark: null, word: null, shades: {} };
    [["mark", "wire-from", "wire-to"], ["foot", "brand-foot-from", "wire-from"], ["word", "wire-from", "wire-to"], ["leg", "brand-leg-from", "wire-from"]].forEach(function (one) {
      brand.shades[one[0]] = wireShade(sheet, "brand-" + one[0], one[1], one[2]);
    });
    brand.markInk = wirePart("g", {}, sheet.svg); brand.wordInk = wirePart("g", {}, sheet.svg);
  }
  var mark = place.mark && place.mark.offsetWidth ? wireBox(place.mark) : null, word = place.word && place.word.offsetWidth ? wireBox(place.word) : null;
  function onto(at) {
    var far = (hangs || []).map(function (x) { return x - at; }).sort(function (a, b) { return Math.abs(a) - Math.abs(b); })[0];
    return Math.abs(far) < wireLen(7) ? far : 0;
  }
  var shift = [mark ? onto(brandMark(mark.left - sheet.x, 0, mark.bottom - mark.top).foot.x) : 0, word ? onto(brandWord(word.left - sheet.x, 0).leg) : 0];
  var now = [wirePx.scale, mark && [mark.left - sheet.x, mark.top - sheet.y, mark.bottom - mark.top], word && [word.left - sheet.x, word.bottom - sheet.y], shift, line].join("|");
  if (brand.now === now) return brand;
  if (window.current) window.current.finish(); // it is drawn over what was here
  if (window.surge) window.surge.stale = true;
  brand.now = now; brand.markInk.textContent = brand.wordInk.textContent = "";
  brand.mark = mark && brandMark(mark.left - sheet.x + shift[0], mark.top - sheet.y, mark.bottom - mark.top);
  brand.word = word && brandWord(word.left - sheet.x + shift[1], word.bottom - sheet.y);
  // what goes down to the line begins in the colour that it has up there and ends in that of the line
  if (brand.mark) {
    var foot = brand.mark.foot;
    if (line) {
      foot.join = line - wirePx.cut - wirePx.half; // where the line comes to it with a bend; the bar draws it, down to there or to the line
      brand.shades.foot.along(0, foot.y, 0, foot.join);
      sheet.svg.style.setProperty("--foot", (100 * brand.mark.share).toFixed(1) + "%");
      brand.stand = wirePart("path", { d: "M0 0", stroke: brand.shades.foot.paint }, brand.markInk);
    }
    paintMark(brand.mark, brand.markInk, brand.shades.mark);
  }
  if (brand.word) {
    var letters = brand.word.letters, end = line ? line - wirePx.half : brand.word.tail, left = brand.word.left, long = brand.word.right - left;
    brand.shades.word.along(left, 0, brand.word.right, 0);
    wirePart("path", { d: letters.map(function (one) { return one.d || ""; }).join(""), stroke: brand.shades.word.paint }, brand.wordInk);
    wirePart("path", { d: letters.map(function (one) { return one.solid || ""; }).join(""), fill: brand.shades.word.paint }, brand.wordInk);
    brand.shades.leg.along(0, brand.word.base, 0, end);
    sheet.svg.style.setProperty("--leg", (100 * (brand.word.leg - left) / long).toFixed(1) + "%");
    wirePart("path", { d: wireWay([[brand.word.leg, brand.word.base - wirePx.thick], [brand.word.leg, end]]), stroke: brand.shades[line ? "leg" : "word"].paint }, brand.wordInk);
    place.word.style.width = wireCss(long);
  }
  return brand;
}

function paintMark(mark, group, shade) {
  shade.along.apply(null, mark.shade.map(function (at) { return +at.toFixed(1); }));
  wirePart("path", { d: mark.ways.map(wireWay).join(""), stroke: shade.paint, "stroke-width": mark.thick }, group);
  wirePart("path", { d: wireWay(mark.fine), stroke: shade.paint, "stroke-width": mark.fineThick }, group);
  mark.nodes.forEach(function (node) { wirePart("circle", { cx: node.x, cy: node.y, r: node.r, stroke: shade.paint, "stroke-width": mark.rim }, group); });
}

// The mark alone, as large as the place it is given (About)
function drawMark(holder) {
  var sheet = holder.wire || (holder.wire = wireSheet(holder));
  placeWire(sheet);
  if (sheet.group) sheet.group.remove();
  if (!sheet.shade) sheet.shade = wireShade(sheet, "about-mark-shade", "wire-from", "wire-to");
  sheet.group = wirePart("g", {}, sheet.svg);
  var box = wireBox(holder);
  if (box.bottom > box.top) paintMark(brandMark(box.left - sheet.x, box.top - sheet.y, box.bottom - box.top), sheet.group, sheet.shade);
}
