"use strict";

// What the simulated screen shows, as a GIF: to show the others on the team, or to post it. It is made here in the page and
// sent nowhere. A GIF counts time in hundredths of a second, so a tick of the game (5 of them) is exact; each picture only
// holds what has changed since the one before.
var GIF_LONGEST = 60000; // a minute: longer ones grow past what chats take

function gifWriter(wide, high) {
  var out = new Uint8Array(1 << 18), at = 0, tree = new Uint16Array(1 << 20);
  function room(n) { if (at + n > out.length) { var more = new Uint8Array(Math.max(out.length * 2, at + n)); more.set(out); out = more; } }
  function put() { room(arguments.length); for (var n = 0; n < arguments.length; n++) out[at++] = arguments[n]; }
  function word(n) { put(n & 255, n >> 8 & 255); }
  function text(s) { for (var n = 0; n < s.length; n++) put(s.charCodeAt(n)); }
  text("GIF89a"); word(wide); word(high); put(0x70, 0, 0);
  put(0x21, 0xff, 11); text("NETSCAPE2.0"); put(3, 1, 0, 0, 0); // over and over
  // LZW: rows of places in the palette, each pixel `by` times as wide and as high
  function pack(dots, w, h, by, bits) {
    var clear = 1 << bits, end = clear + 1, size = bits + 1, next = end + 1, hold = 0, held = 0, block = new Uint8Array(255), full = 0, now = -1;
    function flush() { room(full + 1); out[at++] = full; out.set(block.subarray(0, full), at); at += full; full = 0; }
    function emit(code) {
      hold |= code << held; held += size;
      while (held >= 8) { block[full++] = hold & 255; hold >>>= 8; held -= 8; if (full === 255) flush(); }
    }
    put(bits);
    tree.fill(0); emit(clear);
    for (var y = 0; y < h; y++) for (var again = 0; again < by; again++) for (var x = 0; x < w; x++) {
      var dot = dots[y * w + x];
      for (var side = 0; side < by; side++) {
        if (now < 0) { now = dot; continue; }
        var key = now << 8 | dot, known = tree[key];
        if (known) { now = known; continue; }
        emit(now);
        if (next < 4096) { if (next === 1 << size) size++; tree[key] = next++; }
        else { emit(clear); tree.fill(0); size = bits + 1; next = end + 1; }
        now = dot;
      }
    }
    emit(now); emit(end);
    if (held > 0) { block[full++] = hold & 255; if (full === 255) flush(); }
    if (full) flush();
    put(0);
  }
  return {
    // picture: { x, y, w, h, dots, colours: [0xBBGGRR] from the second place on; the first is "as before" }, for so many hundredths
    add: function (picture, by, hundredths) {
      var bits = 2;
      while (1 << bits < picture.colours.length + 1) bits++;
      put(0x21, 0xf9, 4, 1 << 2 | 1); word(hundredths); put(0, 0);
      put(0x2c); word(picture.x * by); word(picture.y * by); word(picture.w * by); word(picture.h * by); put(0x80 | bits - 1);
      for (var n = 0; n < 1 << bits; n++) { var colour = n ? picture.colours[n - 1] || 0 : 0; put(colour & 255, colour >> 8 & 255, colour >> 16 & 255); }
      pack(picture.dots, picture.w, picture.h, by, bits);
    },
    end: function () { put(0x3b); return new Blob([out.subarray(0, at)], { type: "image/gif" }); }
  };
}

// What differs between two screens, with at most 255 colours: the rarest ones take the nearest of the others.
function gifPicture(now, before, w, h) {
  var left = w, right = -1, top = h, bottom = -1, x, y, at, count = new Map();
  for (y = 0; y < h; y++) for (x = 0; x < w; x++) {
    at = y * w + x;
    if (before && now[at] === before[at]) continue;
    if (x < left) left = x; if (x > right) right = x; if (y < top) top = y; if (y > bottom) bottom = y;
    count.set(now[at], (count.get(now[at]) || 0) + 1);
  }
  if (right < 0) return null;
  var colours = Array.from(count.keys()), place = new Map(), wide = right - left + 1, high = bottom - top + 1, dots = new Uint8Array(wide * high);
  if (colours.length > 255) colours.sort(function (a, b) { return count.get(b) - count.get(a); });
  colours.forEach(function (colour, n) {
    if (n < 255) { place.set(colour, n + 1); return; }
    var best = 0, least = Infinity;
    for (var k = 0; k < 255; k++) {
      var r = (colour & 255) - (colours[k] & 255), g = (colour >> 8 & 255) - (colours[k] >> 8 & 255), b = (colour >> 16 & 255) - (colours[k] >> 16 & 255), far = r * r + g * g + b * b;
      if (far < least) { least = far; best = k; }
    }
    place.set(colour, best + 1);
  });
  for (y = 0; y < high; y++) for (x = 0; x < wide; x++) {
    at = (y + top) * w + x + left;
    dots[y * wide + x] = before && now[at] === before[at] ? 0 : place.get(now[at]);
  }
  return { x: left, y: top, w: wide, h: high, dots: dots, colours: colours.slice(0, 255) };
}

// lasts and at(time) as the deck has them; step(part): how much of it is done. Resolves with the file, or null when stopped.
function gameGif(lasts, at, step) {
  var W = GameScreen.W, H = GameScreen.H, paper = document.createElement("canvas"), pen = paper.getContext("2d", { willReadFrequently: true });
  var all = Math.min(lasts, GIF_LONGEST), gif = gifWriter(W * 2, H * 2), time = 0, before = null, held = null, long = 0;
  paper.width = W; paper.height = H;
  return new Promise(function (done, failed) {
    function some() {
      try {
        for (var until = performance.now() + 24; time < all && performance.now() < until; time += ANIM_TICK) { // the page stays usable meanwhile
          GameScreen.paint(pen, at(time));
          var now = new Uint32Array(pen.getImageData(0, 0, W, H).data.buffer), picture = gifPicture(now, before, W, H);
          if (picture) { if (held) gif.add(held, 2, long); held = picture; long = 0; before = now; }
          long += ANIM_TICK / 10;
        }
        if (step(time / all) === false) { done(null); return; }
        if (time < all) { setTimeout(some, 0); return; }
        if (held) gif.add(held, 2, long + 90); // it rests before it begins again, as on the page
        done(gif.end());
      } catch (error) { failed(error); }
    }
    some();
  });
}
