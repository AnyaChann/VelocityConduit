"use strict";
// M28b: the public Wiki's shell (docs/M28_PUBLIC_WIKI_SCOPE.md). Weditor's own Wiki renderer (wiki.js) runs here
// unchanged; this file stands in for the editor around it: no session, no definitions, no server. It loads last, so
// its api() replaces core.js's.
//
// Address: #<page> or #<page>/<anchor>, and ?lang=<code> to open in a language (the relay's /wiki/<lang>/<page>).

// ---- the editor shell the Wiki expects, which a public page does not have ----

function hideAbout() {}
function hideBackups() {}
function hideConfigs() {}
function hideReview() {}
function hideColumns() {}
function syncWorkspaceTabs() {}
function updateAddButton() {}
function labelListPane() {}
function gateT() {}
function fail(error) { console.warn(error); }
function saveWorkspace() { writeAddress(); }

// ---- data: the server's answers are files ----

var PUBLIC_DATA = { "/api/reference": "/data/reference.json", "/api/help": "/data/help.json" };

function api(path) {
  var file = Object.prototype.hasOwnProperty.call(PUBLIC_DATA, path) ? PUBLIC_DATA[path] : null;
  if (!file) return Promise.reject(apiError("Not available in the public Wiki", 404));
  return fetch(file, { credentials: "same-origin", headers: { Accept: "application/json" } }).then(function (response) {
    if (!response.ok) throw apiError(statusText(response.status), response.status);
    return response.json();
  });
}

// ---- the line ----

// In Weditor the line comes from the clock of a session. Here there is none, so it begins at the name: from the foot of the V along
// the top bar and down the edge of the list of pages to the one that is open. That edge and the search over the list are drawn as
// in Weditor (drawWikiWire, shell-wire.js). On a narrow page the list is folded over the text; there is nothing the line could lead
// to, and the name stands alone.
var current = null, surge = null; // no new colour and no light runs through it
function growSoon() {}

function besideText() { return window.innerWidth > 820; } // the list of pages (css/wiki.css)
function branchWay(name, x, low) { return [[x, low + wirePx.cut - wirePx.half]]; } // the bar draws the turn into it, and ends there
function drawFindWire(field) {
  runWire(field.wire, null, null, false, function () { paintWire(field.wire, {}); });
  field.classList.remove("is-wired"); // it has the plain edge of a search, as in the floating window
  tapWire("wiki", null);
}

// watchScale() calls this again when the window or its scale has changed
function drawWires() { drawTopWire(); drawWikiWire(); }

function drawTopWire() {
  var bar = document.querySelector(".topbar"), sheet = bar.wire, tap = wireTaps.at.wiki, lined = besideText();
  bar.classList.toggle("is-lined", lined); // before the list is there, too: nothing moves when it comes
  if (!sheet) { sheet = bar.wire = lineSheet(bar, "wire-top"); watchWire(bar, drawTopWire); }
  placeWire(sheet);
  var box = wireBoxOn(sheet, bar), cut = wirePx.cut, y = box.bottom - wirePx.half, x = lined && tap ? tap.at - sheet.x : null;
  var brand = drawBrand(bar, sheet, x === null ? 0 : y, x === null ? [] : [x]), foot = x === null ? null : brand.mark.foot;
  function hair(from, to) { return wireWay([[from, hairOn(y)], [to, hairOn(y)]]); }
  if (!foot) { paintWire(sheet, lined ? { hair: hair(box.left, box.right) } : {}); return; }
  brand.stand.setAttribute("d", wireWay([[foot.x, foot.y], [foot.x, foot.join]]));
  sheet.shade.along(1e6, 0, 1e6 + 1, 0); // here it has its first colour, and goes over into the other one on the way to its end
  paintWire(sheet, {
    hair: hair(box.left, foot.x + cut) + hair(x - cut, box.right),
    lit: [[[foot.x, foot.join], [foot.x, y - cut], [foot.x + cut, y], [x - cut, y], [x, y + cut], [x, y + cut + wirePx.thick]]]
  });
}

// ---- the address ----

var ANCHOR = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

function readAddress() {
  var raw = (location.hash || "").replace(/^#/, "");
  var slash = raw.indexOf("/");
  var page = sanitizeWikiPageId(slash < 0 ? raw : raw.slice(0, slash));
  var anchor = slash < 0 ? "" : raw.slice(slash + 1);
  wiki.page = page || WIKI_DEFAULT_PAGE;
  wiki.anchor = page && ANCHOR.test(anchor) && anchor.length <= 96 ? anchor : null;
}

function addressFor(page, anchor) {
  return location.pathname + location.search + "#" + page + (anchor ? "/" + anchor : "");
}

function writeAddress() {
  if (!window.history || !history.replaceState) return;
  var target = addressFor(wiki.page, wiki.anchor);
  if (target === location.pathname + location.search + location.hash) return;
  var current = (location.hash || "").replace(/^#/, "").split("/")[0];
  if (current && current !== wiki.page && history.pushState) history.pushState(null, "", target);
  else history.replaceState(null, "", target);
}

function followAddress() {
  readAddress();
  wiki.query = "";
  var query = document.getElementById("wiki-query");
  if (query) query.value = "";
  if (document.getElementById("wiki-article")) renderWikiArticle();
  else renderWikiView();
}

// ---- language and theme ----

function retitle() {
  document.title = t("nav.wiki") + " · VelocityConduit";
}

function languageFromAddress() {
  var lang = null;
  try { lang = new URLSearchParams(location.search).get("lang"); } catch (ignored) { lang = null; }
  // The language list is not loaded yet: keep any well-formed code, and preferredLocale() checks it against the list.
  var code = String(lang || "").trim().toLowerCase().replace(/_/g, "-");
  if (LOCALE_CODE.test(code)) storeLocale(code);
}

function bindPublic() {
  var select = document.getElementById("locale-select");
  if (select) {
    select.addEventListener("change", function () {
      setLocale(select.value).then(retitle, retitle);
    });
  }
  var themeToggle = document.getElementById("theme-toggle");
  if (themeToggle) {
    themeToggle.addEventListener("click", function () { setTheme(nextTheme(storedTheme()), themeToggle); });
    renderThemeToggle();
  }
  window.addEventListener("popstate", followAddress);
  window.addEventListener("hashchange", followAddress);
  // "/" focuses the Wiki search, as in Weditor.
  document.addEventListener("keydown", function (event) {
    if (event.key !== "/" || event.ctrlKey || event.metaKey || event.altKey) return;
    var target = event.target;
    if (target && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName))) return;
    var search = document.getElementById("wiki-query");
    if (!search) return;
    event.preventDefault();
    search.focus();
  });
}

function startPublicWiki() {
  retitle();
  readAddress();
  // The address names the open page from the start, so the first page opened after it gets its own Back entry.
  if (window.history && history.replaceState) history.replaceState(null, "", addressFor(wiki.page, wiki.anchor));
  state.helpOpen = true;
  renderWikiView();
}

document.addEventListener("DOMContentLoaded", function () {
  drawWires();
  watchScale();
  languageFromAddress();
  bindPublic();
  initI18n().then(startPublicWiki, startPublicWiki);
});
