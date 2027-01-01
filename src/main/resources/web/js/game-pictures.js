"use strict";

// The game's own pictures of its items, where config.yaml wants them (editor.look.game-pictures): the proxy has made them on one sheet
// (GET /api/game/pictures says how far it is, .png is the sheet). They are asked for when the first item is shown, and take the place of
// the drawings in game-items.js as soon as they are here. What is not on the sheet keeps its drawing.
var gamePictures = { status: null, at: null, sheet: null, id: "", asking: false, unread: false, timer: 0 };

function gamePicturesWanted() { return !!(LOOK && LOOK.pictures); }

function askGamePictures() {
  if (gamePictures.asking || gamePictures.sheet || !gamePicturesWanted()) return;
  gamePictures.asking = true;
  api("/api/game/pictures").then(heardGamePictures).catch(function () { laterGamePictures(5000); }); // an item that is shown later asks again
}
function laterGamePictures(wait) {
  clearTimeout(gamePictures.timer);
  gamePictures.timer = setTimeout(function () { gamePictures.asking = false; }, wait);
}
function heardGamePictures(status) {
  gamePictures.status = status;
  if (status.state === "loading") { clearTimeout(gamePictures.timer); gamePictures.timer = setTimeout(function () { gamePictures.asking = false; askGamePictures(); }, 1200); }
  if (status.state !== "ready" || status.id === gamePictures.id) { tellGamePictures(); return; }
  return fetch("/api/game/pictures.png", { credentials: "same-origin" }).then(function (response) {
    if (!response.ok) throw new Error(String(response.status));
    return response.blob();
  }).then(function (blob) { return createImageBitmap(blob); }).then(function (sheet) {
    gamePictures.asking = false;
    if (!gamePicturesWanted()) return;
    gamePictures.at = Object.create(null);
    status.names.forEach(function (name, at) { gamePictures.at[name] = at; });
    gamePictures.sheet = sheet; gamePictures.id = status.id; gamePictures.unread = false;
    tellGamePictures();
  }).catch(function () { gamePictures.unread = true; laterGamePictures(30000); tellGamePictures(); }); // the drawings stay
}
function tellGamePictures() { document.dispatchEvent(new CustomEvent("vc-pictures")); }

// Once more after a failure; what the proxy answers is how far it is now
function againGamePictures() {
  return api("/api/game/pictures", { method: "POST", body: {} }).then(heardGamePictures).catch(function (error) { toast(error && error.message, "error"); });
}

// The setting has changed, in this page or before it was opened
function gamePicturesLook() {
  if (!gamePictures) return; // the page's look is there before this file has run
  if (gamePicturesWanted()) { if (!gamePictures.sheet) { clearTimeout(gamePictures.timer); gamePictures.asking = false; } return; }
  if (!gamePictures.status && !gamePictures.sheet) return;
  clearTimeout(gamePictures.timer);
  gamePictures = { status: null, at: null, sheet: null, id: "", asking: false, unread: false, timer: 0 };
  tellGamePictures();
}

// Draws it on a canvas of 32 x 32; false when there is none
function drawGamePicture(pen, name) {
  askGamePictures();
  var at = gamePictures.sheet ? gamePictures.at[name] : undefined, size = at === undefined ? 0 : gamePictures.status.size, across = size && gamePictures.sheet.width / size;
  if (!size || (Math.floor(at / across) + 1) * size > gamePictures.sheet.height) return false;
  pen.imageSmoothingEnabled = false;
  pen.drawImage(gamePictures.sheet, at % across * size, Math.floor(at / across) * size, size, size, 0, 0, 32, 32);
  return true;
}

// Below the switch in Configs: how far the proxy is
function gamePicturesRow(usable) {
  var words = el("span"), bar = el("span", { class: "pictures-bar hidden" }, [el("span")]);
  var again = withIcon(el("button", { type: "button", class: "config-inline-btn hidden", text: t("configs.pictures.again"), onclick: function () { againGamePictures(); } }), "refresh");
  var node = el("div", { class: "pictures-state", role: "status" }, [words, again, bar]);
  function show() {
    if (!node.isConnected && node.dataset.seen) { document.removeEventListener("vc-pictures", show); return; }
    if (node.isConnected) node.dataset.seen = "1";
    var now = gamePictures.status, unread = now && now.state === "ready" && gamePictures.unread, failed = now && now.state === "failed", loading = now && now.state === "loading", mega = function (bytes) { return (bytes / 1048576).toFixed(0); };
    words.textContent = !now || now.state === "off" ? "" : unread ? t("configs.pictures.unread") : now.state === "ready" ? t("configs.pictures.ready", { version: now.game })
      : failed ? t("configs.pictures.failed", { error: now.error ? renderServerText(now.error) || "" : "" }) : now.painting ? t("configs.pictures.painting")
      : now.size ? t("configs.pictures.loading", { have: mega(now.have), size: mega(now.size) }) : t("configs.pictures.asking");
    again.classList.toggle("hidden", !unread && (!failed || !usable));
    bar.classList.toggle("hidden", !loading);
    bar.firstChild.style.width = loading ? (now.painting ? 100 : now.size ? now.have * 100 / now.size : 0) + "%" : "0";
  }
  document.addEventListener("vc-pictures", show);
  askGamePictures();
  show();
  return node;
}
