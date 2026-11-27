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
function labelExplorerResizer() {}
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
  languageFromAddress();
  bindPublic();
  initI18n().then(startPublicWiki, startPublicWiki);
});
