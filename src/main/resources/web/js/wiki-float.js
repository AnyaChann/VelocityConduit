"use strict";

// M29: the floating Wiki. The Wiki opens in a window over the editor, so a page can be read beside the command or trigger
// being edited: moved by its title bar (or its move button and the arrow keys), resized from its corner, minimized to
// its title bar, closed with Esc. "Learn more" links in the editors open here, F1 and the top bar's button too. The Wiki
// tab takes it over on the page it shows. Where it sits, its size and its page are kept for this browser tab only; on a
// phone it is a full-screen sheet.
//
// It uses the Wiki's own renderer (wiki.js): wiki.floating tells it to draw into #wiki-float-body instead of the tab.

var WIKI_FLOAT_STORE = "vc-weditor-wiki-float";
var WIKI_FLOAT_MIN_W = 320;
var WIKI_FLOAT_MIN_H = 240;
var WIKI_FLOAT_KEEP = 48; // pixels of the title bar that always stay on screen at the bottom edge
var wikiFloatState = { node: null, minimized: false, x: null, y: null, w: null, h: null, opener: null, saveTimer: null, resizeObserver: null };

function wikiFloatNarrow() {
  return window.matchMedia ? window.matchMedia("(max-width: 640px)").matches : window.innerWidth <= 640;
}

// The width there is to stand in: the page's own, without the scrollbar's lane (which the page keeps also while it is too
// short to scroll). The window's full width let the panel slide under the scrollbar.
function wikiFloatRoom() { return document.body.clientWidth || window.innerWidth; }

function readWikiFloatStore() {
  try {
    var raw = JSON.parse(window.sessionStorage.getItem(WIKI_FLOAT_STORE) || "null");
    return raw && typeof raw === "object" ? raw : null;
  } catch (ignored) { return null; }
}

function saveWikiFloat() {
  var s = wikiFloatState;
  var stored = {
    open: !!wiki.floating, minimized: !!s.minimized, page: sanitizeWikiPageId(wiki.page) || WIKI_DEFAULT_PAGE,
    x: s.x, y: s.y, w: s.w, h: s.h
  };
  try { window.sessionStorage.setItem(WIKI_FLOAT_STORE, JSON.stringify(stored)); } catch (ignored) { /* private mode */ }
}

function scheduleWikiFloatSave() {
  clearTimeout(wikiFloatState.saveTimer);
  wikiFloatState.saveTimer = setTimeout(saveWikiFloat, 250);
}

function wikiFloatButton(icon, label, onClick, extraClass) {
  var button = withIcon(el("button", { type: "button", class: "wiki-float-btn" + (extraClass ? " " + extraClass : ""), "aria-label": label, title: label }), icon);
  button.addEventListener("click", onClick);
  return button;
}

// The window, built once and kept (hidden) while closed.
function wikiFloatNode() {
  if (wikiFloatState.node) return wikiFloatState.node;
  var title = el("h2", { id: "wiki-float-title", class: "wiki-float-title", text: t("wiki.float.title") });
  var move = wikiFloatButton("move", t("wiki.float.move"), function () {}, "wiki-float-move");
  move.setAttribute("aria-keyshortcuts", "ArrowUp ArrowDown ArrowLeft ArrowRight");
  var dock = wikiFloatButton("maximize", t("wiki.float.dock"), function () { dockWikiFloat(); }, "wiki-float-dock");
  var minimize = wikiFloatButton("minimize", t("wiki.float.minimize"), function () { setWikiFloatMinimized(!wikiFloatState.minimized); }, "wiki-float-min");
  var close = wikiFloatButton("close", t("wiki.float.close"), function () { closeWikiFloat(); }, "wiki-float-close");
  close.setAttribute("aria-keyshortcuts", "Escape");
  var head = el("header", { class: "wiki-float-head" }, [move, title, el("div", { class: "wiki-float-actions" }, [dock, minimize, close])]);
  var body = el("div", { id: "wiki-float-body", class: "wiki-float-body help wiki-host", tabindex: "-1" });
  var node = el("section", { id: "wiki-float", class: "wiki-float hidden", role: "dialog", "aria-modal": "false", "aria-labelledby": "wiki-float-title" }, [head, body]);
  document.body.appendChild(node);
  wikiFloatState.node = node;

  // Dragging by the title bar (not its buttons); the move button drags too, and moves with the arrow keys.
  var drag = null;
  head.addEventListener("pointerdown", function (event) {
    if (event.button !== 0 || wikiFloatNarrow()) return;
    if (event.target.closest(".wiki-float-btn") && !event.target.closest(".wiki-float-move")) return;
    var box = node.getBoundingClientRect();
    drag = { id: event.pointerId, dx: event.clientX - box.left, dy: event.clientY - box.top };
    try { head.setPointerCapture(event.pointerId); } catch (ignored) {}
    node.classList.add("is-dragging");
    event.preventDefault();
  });
  head.addEventListener("pointermove", function (event) {
    if (!drag || event.pointerId !== drag.id) return;
    placeWikiFloat(event.clientX - drag.dx, event.clientY - drag.dy);
  });
  var endDrag = function (event) {
    if (!drag || event.pointerId !== drag.id) return;
    drag = null;
    node.classList.remove("is-dragging");
    saveWikiFloat();
  };
  head.addEventListener("pointerup", endDrag);
  head.addEventListener("pointercancel", endDrag);
  head.addEventListener("dblclick", function (event) {
    if (event.target.closest(".wiki-float-btn")) return;
    setWikiFloatMinimized(!wikiFloatState.minimized);
  });
  move.addEventListener("keydown", function (event) {
    var step = event.shiftKey ? 64 : 16;
    var d = { ArrowLeft: [-step, 0], ArrowRight: [step, 0], ArrowUp: [0, -step], ArrowDown: [0, step] }[event.key];
    if (!d || wikiFloatNarrow()) return;
    event.preventDefault();
    var box = node.getBoundingClientRect();
    placeWikiFloat(box.left + d[0], box.top + d[1]);
    scheduleWikiFloatSave();
  });

  // Esc closes it from inside (after the search box had its say: Esc there clears the query first).
  node.addEventListener("keydown", function (event) {
    if (event.key !== "Escape" || event.defaultPrevented) return;
    event.preventDefault();
    closeWikiFloat();
  });

  // The corner resize (CSS resize) is remembered.
  if (window.ResizeObserver) {
    wikiFloatState.resizeObserver = new ResizeObserver(function () {
      if (!wiki.floating || wikiFloatState.minimized || wikiFloatNarrow()) return;
      var box = node.getBoundingClientRect();
      if (box.width < 1 || box.height < 1) return;
      wikiFloatState.w = Math.round(box.width);
      wikiFloatState.h = Math.round(box.height);
      scheduleWikiFloatSave();
    });
    wikiFloatState.resizeObserver.observe(node);
  }
  window.addEventListener("resize", function () { if (wiki.floating) placeWikiFloat(wikiFloatState.x, wikiFloatState.y); });
  return node;
}

// Keeps the window where asked, but its whole title bar (and so every button on it) stays on screen: the full width
// within the window's sides, and at least the title bar above the bottom edge.
function placeWikiFloat(x, y) {
  var node = wikiFloatState.node;
  if (!node || wikiFloatNarrow()) return;
  var top = (parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--topbar-h")) || 56)
    + (parseFloat(getComputedStyle(document.documentElement).getPropertyValue("--banner-h")) || 0);
  var width = node.offsetWidth || WIKI_FLOAT_MIN_W;
  if (x === null || x === undefined || !isFinite(x)) x = wikiFloatRoom() - width - 24;
  if (y === null || y === undefined || !isFinite(y)) y = top + 16;
  x = Math.max(0, Math.min(x, wikiFloatRoom() - width));
  y = Math.min(Math.max(y, top), window.innerHeight - WIKI_FLOAT_KEEP);
  wikiFloatState.x = Math.round(x);
  wikiFloatState.y = Math.round(y);
  node.style.left = wikiFloatState.x + "px";
  node.style.top = wikiFloatState.y + "px";
}

function sizeWikiFloat() {
  var node = wikiFloatState.node;
  if (!node) return;
  if (wikiFloatNarrow()) { node.style.width = ""; node.style.height = ""; return; }
  var w = wikiFloatState.w || Math.min(460, wikiFloatRoom() - 48);
  var h = wikiFloatState.h || Math.min(600, Math.round(window.innerHeight * 0.7));
  node.style.width = Math.max(WIKI_FLOAT_MIN_W, Math.min(w, wikiFloatRoom() - 16)) + "px";
  node.style.height = Math.max(WIKI_FLOAT_MIN_H, Math.min(h, window.innerHeight - 16)) + "px";
}

// The title bar in the current language: built once, it is labelled again on every open and language switch.
function labelWikiFloat() {
  var node = wikiFloatState.node;
  if (!node) return;
  var label = function (selector, text) {
    var button = node.querySelector(selector);
    if (!button) return;
    button.setAttribute("aria-label", text);
    button.title = text;
  };
  var title = document.getElementById("wiki-float-title");
  if (title) title.textContent = t("wiki.float.title");
  label(".wiki-float-move", t("wiki.float.move"));
  label(".wiki-float-dock", t("wiki.float.dock"));
  label(".wiki-float-min", wikiFloatState.minimized ? t("wiki.float.restore") : t("wiki.float.minimize"));
  label(".wiki-float-close", t("wiki.float.close"));
}

function setWikiFloatMinimized(minimized) {
  var node = wikiFloatNode();
  wikiFloatState.minimized = !!minimized;
  node.classList.toggle("is-minimized", wikiFloatState.minimized);
  var button = node.querySelector(".wiki-float-min");
  if (button) button.setAttribute("aria-expanded", String(!wikiFloatState.minimized));
  labelWikiFloat();
  var body = document.getElementById("wiki-float-body");
  if (body) body.hidden = wikiFloatState.minimized;
  saveWikiFloat();
}

// Opens the floating Wiki, on a page and an anchor when given (a "learn more" link), else where it was.
// focus: "search" (opened by hand) or "article" (a link: the entry it names).
function openWikiFloat(pageId, anchor, focus) {
  if (!state.session || state.helpOpen) return;
  var node = wikiFloatNode();
  var wasOpen = wiki.floating;
  if (!wasOpen) wikiFloatState.opener = document.activeElement && document.activeElement !== document.body ? document.activeElement : null;
  if (pageId) {
    wiki.page = sanitizeWikiPageId(pageId) || WIKI_DEFAULT_PAGE;
    wiki.anchor = anchor || null;
    wiki.query = "";
  }
  wiki.floating = true;
  node.classList.remove("hidden");
  sizeWikiFloat();
  placeWikiFloat(wikiFloatState.x, wikiFloatState.y);
  setWikiFloatMinimized(false);
  syncWikiFloatToggle();
  if (wasOpen && document.getElementById("wiki-article")) {
    setWikiNavOpen(false); // a "learn more" link into the open window folds its page list
    var query = document.getElementById("wiki-query");
    if (query) query.value = wiki.query;
    renderWikiArticle();
  } else {
    renderWikiView();
  }
  if (focus === "search") {
    // the shell is drawn once the index has loaded; focus the search box as soon as it is there
    var tries = 0;
    (function focusSearch() {
      var search = document.getElementById("wiki-query");
      if (search && node.contains(search)) { search.focus(); return; }
      if (++tries < 40) setTimeout(focusSearch, 50);
    })();
  } else if (focus === "article" && !wiki.anchor) {
    var body = document.getElementById("wiki-float-body");
    if (body) body.focus({ preventScroll: true });
  }
  saveWikiFloat();
}

// options.docking: the Wiki tab is taking it over (it keeps the page); options.quiet: the session ended, keep what is
// stored so the window comes back after signing in again.
function closeWikiFloat(options) {
  options = options || {};
  var node = wikiFloatState.node;
  if (!wiki.floating) return;
  wiki.floating = false;
  ++wiki.seq; // a page still loading for the window is dropped
  if (node) {
    node.classList.add("hidden");
    var body = document.getElementById("wiki-float-body");
    if (body) body.textContent = "";
  }
  syncWikiFloatToggle();
  if (!options.quiet) saveWikiFloat();
  if (!options.docking && !options.quiet) {
    var back = wikiFloatState.opener;
    wikiFloatState.opener = null;
    if (back && document.body.contains(back) && back.offsetParent !== null) back.focus();
    else {
      var toggle = document.getElementById("wiki-float-toggle");
      if (toggle && toggle.offsetParent !== null) toggle.focus();
    }
  }
}

// "Open in the Wiki tab": the tab shows the same page, full size.
function dockWikiFloat() {
  ++state.navigationSeq;
  Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (other) { other.classList.remove("active"); });
  showHelp();
}

function toggleWikiFloat() {
  if (wiki.floating) closeWikiFloat();
  else openWikiFloat(null, null, "search");
}

// The top bar's button: shown while signed in and not on the Wiki tab (where the Wiki is already full size).
function syncWikiFloatToggle() {
  labelWikiFloat(); // called on every view change and language switch (syncWorkspaceTabs)
  var toggle = document.getElementById("wiki-float-toggle");
  if (!toggle) return;
  toggle.classList.toggle("hidden", !state.session || !!state.helpOpen);
  toggle.setAttribute("aria-pressed", String(!!wiki.floating));
  var label = wiki.floating ? t("wiki.float.hide") : t("wiki.float.open");
  toggle.setAttribute("aria-label", label);
  toggle.title = label;
}

// After signing in (or a reload): the window comes back where the tab left it.
function restoreWikiFloat() {
  syncWikiFloatToggle();
  var stored = readWikiFloatStore();
  if (!stored) return;
  var number = function (value) { return typeof value === "number" && isFinite(value) ? value : null; };
  wikiFloatState.x = number(stored.x);
  wikiFloatState.y = number(stored.y);
  wikiFloatState.w = number(stored.w);
  wikiFloatState.h = number(stored.h);
  if (!stored.open || wiki.floating || state.helpOpen || !state.session) return;
  openWikiFloat(sanitizeWikiPageId(stored.page) || WIKI_DEFAULT_PAGE, null, null);
  if (stored.minimized) setWikiFloatMinimized(true);
}

// Wired by main.js's bind(), once, like the rest of the page.
function bindWikiFloat() {
  var toggle = document.getElementById("wiki-float-toggle");
  if (toggle) toggle.addEventListener("click", toggleWikiFloat);
  // F1 opens (or closes) it, instead of the browser's own help
  document.addEventListener("keydown", function (event) {
    if (event.key !== "F1" || event.ctrlKey || event.metaKey || event.altKey || event.shiftKey) return;
    if (!state.session) return;
    event.preventDefault();
    if (dialogIsOpen()) return; // it would open behind the dialog
    if (state.helpOpen) {
      var search = document.getElementById("wiki-query");
      if (search) search.focus();
      return;
    }
    toggleWikiFloat();
  });
}
