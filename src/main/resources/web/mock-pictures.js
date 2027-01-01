"use strict";

// For mock-server.js: GET/POST /api/game/pictures and the sheet. With a folder (VC_MOCK_PICTURES) what the plugin made there is shown;
// without one every item is a plain square in a colour of its own, rgb(at % 256, at / 256, 200), so a check can tell them apart.
// /__mock/look?pictures-state=loading|failed|unread|ready sets how far it is.
var fs = require("fs"), path = require("path"), zlib = require("zlib");
var ACROSS = 42, SIZE = 32;

function part(name, data) {
  var body = Buffer.concat([Buffer.from(name, "latin1"), data]), out = Buffer.alloc(body.length + 8);
  out.writeUInt32BE(data.length, 0); body.copy(out, 4); out.writeUInt32BE(zlib.crc32 ? zlib.crc32(body) : crc(body), body.length + 4);
  return out;
}
function crc(bytes) {
  var c = -1;
  for (var i = 0; i < bytes.length; i++) { c ^= bytes[i]; for (var k = 0; k < 8; k++) c = c & 1 ? (c >>> 1) ^ 0xedb88320 : c >>> 1; }
  return (c ^ -1) >>> 0;
}
function squares(many) {
  var wide = ACROSS * SIZE, high = Math.ceil(many / ACROSS) * SIZE, raw = Buffer.alloc((wide * 4 + 1) * high), head = Buffer.alloc(13);
  for (var y = 0; y < high; y++) for (var x = 0; x < wide; x++) {
    var at = Math.floor(y / SIZE) * ACROSS + Math.floor(x / SIZE), to = y * (wide * 4 + 1) + 1 + x * 4;
    if (at < many) { raw[to] = at & 255; raw[to + 1] = at >> 8; raw[to + 2] = 200; raw[to + 3] = 255; }
  }
  head.writeUInt32BE(wide, 0); head.writeUInt32BE(high, 4); head[8] = 8; head[9] = 6;
  return Buffer.concat([Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]), part("IHDR", head), part("IDAT", zlib.deflateSync(raw)), part("IEND", Buffer.alloc(0))]);
}

module.exports = function (folder, fixtures) {
  var state = "ready", asked = 0, sheet = null, about = null;
  function load() {
    if (about) return;
    if (folder) { about = JSON.parse(fs.readFileSync(path.join(folder, "items.json"), "utf8")); sheet = fs.readFileSync(path.join(folder, "items.png")); return; }
    // the last item is missing, as one that a later game took out
    var names = JSON.parse(fs.readFileSync(path.join(fixtures, "game-items.json"), "utf8")).items.map(function (one) { return one.split("@")[0]; }).slice(0, -1);
    about = { game: "26.4.1", id: "mock", items: names }; sheet = squares(names.length);
  }
  return {
    set: function (to) { state = to; asked = 0; },
    png: function () { load(); return state === "unread" ? Buffer.from("no picture") : sheet; },
    status: function (wanted, again) {
      if (!wanted) return { state: "off" };
      if (again && state === "failed") { state = "loading"; asked = 0; }
      if (state === "failed") return { state: "failed", error: { key: "diag.pictures.unreachable", params: { host: "piston-meta.mojang.com", error: "UnknownHostException" } } };
      if (state === "loading" && ++asked < 4) return asked === 1 ? { state: "loading", have: 0, size: 0, painting: false } : { state: "loading", have: asked === 2 ? 19000000 : 42629497, size: 42629497, painting: asked === 3 };
      if (state !== "unread") state = "ready";
      load();
      return { state: "ready", game: about.game, id: about.id, size: SIZE, names: about.items };
    }
  };
};
