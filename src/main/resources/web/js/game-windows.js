"use strict";

// M43f: the windows of the game as it draws them: a chest with what lies in it, what stands beside the mouse, a dialog, and the
// lines at the right side. All in pixels of the game, 427 x 240, with a pen of game-screen.js. Values are filled in as examples.
function gwPen(pen) { return function (colour, x, y, w, h) { pen.fillStyle = colour; pen.fillRect(x, y, w, h); }; }
// Values as they could be: those the page knows by their example, a number of players for each server
function gwFill(text) {
  return animFill(String(text === undefined || text === null ? "" : text).replace(/%proxy_server_online:([^%]+)%/g, function (all, name) { var sum = 0; for (var i = 0; i < name.length; i++) sum = (sum * 7 + name.charCodeAt(i)) % 83; return String(sum + 5); }));
}
// colour: what the game writes it in where the text names none
function gwCells(text, colour) {
  var own = /<[a-z#]|&[0-9a-f#]|\u00a7/i.test(String(text)), cells = GameScreen.put(animLetters(animRow(gwFill(text))));
  if (colour) cells.forEach(function (one) { if (one.color === "#ffffff" && !(own && /<white|#fff|&f|\u00a7f/i.test(text))) one.color = colour; });
  return cells;
}
function gwPanel(box, x, y, w, h) {
  box("#c6c6c6", x + 1, y + 1, w - 2, h - 2);
  box("#000000", x + 2, y, w - 4, 1); box("#000000", x + 2, y + h - 1, w - 4, 1); box("#000000", x, y + 2, 1, h - 4); box("#000000", x + w - 1, y + 2, 1, h - 4);
  [[1, 1], [w - 2, 1], [1, h - 2], [w - 2, h - 2]].forEach(function (at) { box("#000000", x + at[0], y + at[1], 1, 1); });
  box("#ffffff", x + 2, y + 1, w - 5, 2); box("#ffffff", x + 1, y + 2, 2, h - 5); box("#ffffff", x + 3, y + 3, 1, 1);
  box("#555555", x + 3, y + h - 3, w - 5, 2); box("#555555", x + w - 3, y + 3, 2, h - 5); box("#555555", x + w - 4, y + h - 4, 1, 1);
}
function gwSlot(box, x, y) { box("#373737", x - 1, y - 1, 17, 1); box("#373737", x - 1, y, 1, 16); box("#ffffff", x, y + 16, 17, 1); box("#ffffff", x + 16, y, 1, 16); box("#8b8b8b", x, y, 16, 16); }
var gwSmall = null;
function gwFirst(names) { return String(names).split(",")[0].trim().toLowerCase().replace(/^minecraft:/, ""); } // the newest of several
function gwItem(pen, one, x, y) {
  if (one.glint) {
    gwSmall = gwSmall || document.createElement("canvas"); gwSmall.width = gwSmall.height = 32;
    var p = gwSmall.getContext("2d"), shine = p.createLinearGradient(0, 0, 32, 32);
    p.drawImage(GameItems.picture(gwFirst(one.item)), 0, 0);
    [[0, .15], [.3, .55], [.45, .2], [.7, .6], [1, .2]].forEach(function (at) { shine.addColorStop(at[0], "rgba(170,90,255," + at[1] + ")"); });
    p.globalCompositeOperation = "source-atop"; p.fillStyle = shine; p.fillRect(0, 0, 32, 32);
  }
  pen.imageSmoothingEnabled = false;
  pen.drawImage(one.glint ? gwSmall : GameItems.picture(gwFirst(one.item)), x, y, 16, 16);
  var count = Math.min(99, parseInt(gwFill(one.amount), 10) || 1);
  if (count > 1) GameScreen.write(pen, gwCells(String(count)), x + 17 - 6 * String(count).length, y + 9, 1);
}
function gwDim(pen) { var dark = pen.createLinearGradient(0, 0, 0, 240); dark.addColorStop(0, "rgba(16,16,16,.75)"); dark.addColorStop(1, "rgba(16,16,16,.82)"); pen.fillStyle = dark; pen.fillRect(0, 0, 427, 240); }
function gwTall(rows) { return 114 + rows * 18; }
function gwTop(rows) { return Math.floor((240 - gwTall(rows)) / 2); }
var GW_LEFT = 125;
function gwChest(pen, menu, x, y, bare) { // bare: without what the player carries, for a small picture
  var box = gwPen(pen), tall = bare ? 24 + menu.rows * 18 : gwTall(menu.rows), r, c;
  gwPanel(box, x, y, 176, tall);
  GameScreen.write(pen, gwCells(menu.title, "#404040"), x + 8, y + 6, 1, true);
  for (r = 0; r < menu.rows; r++) for (c = 0; c < 9; c++) {
    gwSlot(box, x + 8 + c * 18, y + 18 + r * 18);
    var one = (menu.items[r * 9 + c] || [])[0];
    if (one && gwFirst(one.item) !== "air") gwItem(pen, one, x + 8 + c * 18, y + 18 + r * 18);
  }
  if (bare) return;
  GameScreen.write(pen, gwCells(t("ui.menu.inventory"), "#404040"), x + 8, y + tall - 94, 1, true);
  for (r = 0; r < 4; r++) for (c = 0; c < 9; c++) gwSlot(box, x + 8 + c * 18, r < 3 ? y + tall - 82 + r * 18 : y + tall - 24);
  ["diamond_sword", "diamond_pickaxe", "iron_axe", "oak_planks", "dirt", "torch", "water_bucket", "diamond", "bread"].forEach(function (id, at) { gwItem(pen, { item: id, amount: { oak_planks: 64, dirt: 37, torch: 48, diamond: 7, bread: 12 }[id] }, x + 8 + at * 18, y + tall - 24); });
}
function gwTip(pen, lines, x, y) { // what the game shows beside the mouse
  var wide = Math.max.apply(null, lines.map(function (one) { return Math.ceil(GameScreen.length(one)); })), tall = lines.length === 1 ? 8 : 10 + (lines.length - 1) * 10, box = gwPen(pen);
  if (x + wide + 6 > 427) x = Math.max(6, x - wide - 40);
  y = Math.max(6, Math.min(y, 240 - tall - 6));
  box("rgba(16,0,16,.94)", x - 3, y - 4, wide + 6, tall + 8); box("rgba(16,0,16,.94)", x - 4, y - 3, 1, tall + 6); box("rgba(16,0,16,.94)", x + wide + 3, y - 3, 1, tall + 6);
  var edge = pen.createLinearGradient(0, y - 3, 0, y + tall + 3); edge.addColorStop(0, "rgba(80,0,255,.5)"); edge.addColorStop(1, "rgba(40,0,127,.5)");
  box(edge, x - 3, y - 3, wide + 6, 1); box(edge, x - 3, y + tall + 2, wide + 6, 1); box(edge, x - 3, y - 2, 1, tall + 4); box(edge, x + wide + 2, y - 2, 1, tall + 4);
  lines.forEach(function (one, at) { GameScreen.write(pen, one, x, y + (at ? at * 10 + 2 : 0), 1); });
}
function gwMiddle(pen, cells, mid, y, flat) { GameScreen.write(pen, cells, Math.floor(mid - GameScreen.length(cells) / 2), y, 1, flat); }
function gwButton(pen, x, y, w, words, on) {
  var box = gwPen(pen);
  box(on ? "#ffffff" : "#000000", x, y, w, 20); box("#6f6f6f", x + 1, y + 1, w - 2, 18); box("#a8a8a8", x + 1, y + 1, w - 2, 1); box("#8d8d8d", x + 1, y + 2, 1, 15); box("#5a5a5a", x + 1, y + 17, w - 2, 2);
  gwMiddle(pen, gwCells(words), x + w / 2, y + 6);
}
// A dialog, from the top down. It says where each part lies: [left, top, width, height]
function gwDialog(pen, dialog, up) { // up: how far it is scrolled, as the game does with a long one
  var y = 40 - (up || 0), places = [], row = [], mid = 213, box = gwPen(pen);
  function buttons() {
    row.forEach(function (at, nth) { var last = nth === row.length - 1 && row.length % 2, x = last ? mid - 75 : nth % 2 ? mid + 1 : mid - 151, top = y + Math.floor(nth / 2) * 22; gwButton(pen, x, top, 150, dialog.parts[at].label); places[at] = [x, top, 150, 20]; });
    if (row.length) y += Math.ceil(row.length / 2) * 22 + 8;
    row = [];
  }
  gwMiddle(pen, gwCells(dialog.title), mid, 13);
  pen.save(); pen.beginPath(); pen.rect(0, up === undefined ? 0 : 33, 427, up === undefined ? 999 : 200); pen.clip();
  dialog.parts.forEach(function (part, at) {
    if (part.kind === "button") { row.push(at); return; }
    buttons();
    var from = y;
    if (part.kind === "text") {
      String(part.text).split("\n").forEach(function (row_) {
        var lines = GameScreen.wrap(animLetters(animRow(gwFill(row_))), 200);
        if (!lines.length) y += 9;
        lines.forEach(function (line) { gwMiddle(pen, line, mid, y); y += 9; });
      });
    } else if (part.kind === "field") {
      GameScreen.write(pen, gwCells(gwLabel(part)), mid - 100, y, 1); y += 12;
      box("#a0a0a0", mid - 100, y, 200, 20); box("#000000", mid - 99, y + 1, 198, 18);
      GameScreen.write(pen, gwCells(part.start || "_", "#e0e0e0"), mid - 96, y + 6, 1); y += 20;
    } else if (part.kind === "switch") {
      box("#000000", mid - 100, y, 17, 17); box("#a0a0a0", mid - 99, y + 1, 15, 15); box("#3a3a3a", mid - 98, y + 2, 13, 13);
      if (part.on) [[3, 7], [4, 8], [5, 9], [6, 10], [7, 9], [8, 8], [9, 7], [10, 6], [11, 5], [12, 4]].forEach(function (d) { box("#ffffff", mid - 100 + d[0], y + d[1], 2, 2); });
      GameScreen.write(pen, gwCells(gwLabel(part)), mid - 79, y + 5, 1); y += 17;
    } else if (part.kind === "range") {
      box("#000000", mid - 100, y, 200, 20); box("#3b3b3b", mid - 99, y + 1, 198, 18);
      var knob = mid - 100 + Math.round(Math.max(0, Math.min(1, (gwNumber(part.start, gwNumber(part.from, 0)) - gwNumber(part.from, 0)) / ((gwNumber(part.to, 10) - gwNumber(part.from, 0)) || 1))) * 192);
      box("#000000", knob, y, 8, 20); box("#8d8d8d", knob + 1, y + 1, 6, 18); box("#c6c6c6", knob + 1, y + 1, 6, 1);
      gwMiddle(pen, gwCells(gwLabel(part) + ": " + gwNumber(part.start, gwNumber(part.from, 0))), mid, y + 6); y += 20;
    } else if (part.kind === "choice") { gwButton(pen, mid - 100, y, 200, gwLabel(part) + ": " + gwChosen(part)); y += 20; }
    places[at] = [mid - 100, from, 200, y - from];
    y += 10;
  });
  buttons();
  pen.restore(); places.tall = y + (up || 0);
  return places;
}
function gwLabel(part) { return part.label || part.name || ""; }
function gwNumber(text, instead) { var n = parseFloat(text); return isNaN(n) ? instead : n; }
function gwChosen(part) { // a line is what one reads, or "value = what one reads"
  var all = String(part.options).split("\n").filter(function (one) { return one.trim(); }), one = all.filter(function (some) { return part.start && (some.split(" = ")[0].trim() === part.start || animSay(some).trim() === part.start); })[0] || all[0] || "";
  return one.split(" = ").pop();
}
function gwSidebar(pen, bar) {
  var box = gwPen(pen), title = gwCells(bar.title), lines = bar.lines.split("\n").slice(0, 15).map(function (one) { return gwCells(one); });
  var wide = Math.max.apply(null, [title].concat(lines).map(function (one) { return Math.ceil(GameScreen.length(one)); })), n = lines.length, bottom = 120 + Math.floor(n * 9 / 3), left = 427 - wide - 3;
  box("rgba(0,0,0,.4)", left - 2, bottom - n * 9 - 10, wide + 4, 9); box("rgba(0,0,0,.3)", left - 2, bottom - n * 9 - 1, wide + 4, n * 9 + 1);
  GameScreen.write(pen, title, Math.floor(left + wide / 2 - GameScreen.length(title) / 2), bottom - n * 9 - 9, 1, true);
  lines.forEach(function (one, at) { GameScreen.write(pen, one, left, bottom - (n - at) * 9, 1, true); });
  return [left - 2, bottom - n * 9 - 10, wide + 4, n * 9 + 10];
}

// ---- as the picture of a moment: what draws it, for scene.over (game-screen.js)
function gwMenu(menu) { return function (pen) { gwDim(pen); gwChest(pen, menu, GW_LEFT, gwTop(menu.rows)); }; }
function gwBlur(pen) { pen.filter = "blur(" + 3 * pen.canvas.width / 427 + "px)"; pen.drawImage(pen.canvas, 0, 0, 427, 240); pen.filter = "none"; pen.fillStyle = "rgba(0,0,0,.45)"; pen.fillRect(0, 0, 427, 240); }
function gwOpenDialog(dialog) { return function (pen) { gwBlur(pen); gwDialog(pen, dialog); }; }
// The first page of a book; the game breaks its lines at 114 pixels and shows 14 of them
function gwBook(text) {
  var pages = String(text).split(/^---\s*$/m).map(function (page) { return page.replace(/^\n|\n$/g, ""); });
  return function (pen) {
    var box = gwPen(pen), x = 140, y = 2, count = t("ui.menu.page", { page: 1, pages: pages.length }), at = y + 30, words = gwCells(count, "#000000");
    gwDim(pen);
    box("#5c3a1e", x + 2, y, 142, 181); box("#5c3a1e", x, y + 2, 146, 177); box("#e3cfa2", x + 3, y + 3, 140, 175); box("#fbf3dd", x + 5, y + 4, 135, 172); box("#d9c18f", x + 140, y + 4, 1, 172);
    GameScreen.write(pen, words, Math.floor(x + 129 - GameScreen.length(words)), y + 14, 1, true);
    pages[0].split("\n").forEach(function (line) {
      var cells = gwCells(line, "#000000");
      (cells.length ? GameScreen.wrap(cells, 114) : [[]]).forEach(function (row) { if (at < y + 30 + 14 * 9) { GameScreen.write(pen, row, x + 15, at, 1, true); at += 9; } });
    });
    gwButton(pen, 113, y + 194, 200, t("ui.menu.bookDone"));
  };
}
