"use strict";

// Back and forward between Weditor's screens. Each screen (Commands or Triggers with the open definition, Configs,
// Backups with the open file, a Wiki page) is an entry in the browser's history, so the browser's Back and Forward
// buttons, a phone's back gesture and a mouse's back button move between screens instead of leaving Weditor. The top
// bar's Back button does the same and says where it goes.
//
// A new entry is added only for a screen the user chose: a click or Enter being handled when the screen changes. What
// the page changes by itself (a reload restoring the last screen, a list arriving, a deleted definition closing) updates
// the current entry instead, so Back never stops on a screen nobody opened. Several changes made by one click (closing
// Backups, then switching to Triggers) become one entry, because the entry is written once that click has been handled.
//
// The entry's state holds the screen (its route), how many Weditor screens lie behind it (depth), the screen before it
// (prev, for the Back button's label) and where the page was scrolled. The URL keeps the #vc-workspace route that a
// reload reads.

var nav = {
  gesture: false,      // a click or Enter is being handled
  gestureScrollY: 0,   // where the page was scrolled when it started
  push: false,         // the scheduled write adds an entry
  pending: false,      // a write is scheduled
  depth: 0,            // depth of the entry the page shows
  applying: null,      // the route being restored from history; changes on the way there update the entry
  ignorePops: 0,       // popstate events caused by putting the history back after a refused Back
  skipGuard: false,    // the user already agreed to discard typed text for this Back
  scrollSeq: 0,
  scrollTimer: null,
  restoring: false     // Back or Forward is putting the page's scroll back
};

function navText(value) { return typeof value === "string" && value.length > 0 && value.length <= 256 ? value : null; }

// The screen the page shows now.
function navRoute() {
  if (state.helpOpen) return { section: "wiki", page: sanitizeWikiPageId(wiki.page) || WIKI_DEFAULT_PAGE };
  if (state.backupsOpen) {
    var group = state.backupsFirst ? null : state.backupsGroup;
    return { section: "backups", kind: state.backupsKind === "triggers" ? "triggers" : "commands",
      file: group ? navText(group.targetName) : null, path: group ? navText(group.targetPath) : null };
  }
  if (state.configsOpen) return { section: "configs" };
  if (state.aboutOpen) return { section: "about" };
  if (state.overviewOpen) return { section: "overview" };
  return { section: state.kind === "triggers" ? "triggers" : "commands", name: navText(state.selected) };
}

// A route read back from history is data from an earlier page; only the known shapes are kept.
function navSanitizeRoute(raw) {
  if (!raw || typeof raw !== "object") return null;
  if (raw.section === "commands" || raw.section === "triggers") return { section: raw.section, name: navText(raw.name) };
  if (raw.section === "configs") return { section: "configs" };
  if (raw.section === "about") return { section: "about" };
  if (raw.section === "overview" || raw.section === "checkup") return { section: "overview" }; // up to 1.10: Check-up
  if (raw.section === "wiki") return { section: "wiki", page: sanitizeWikiPageId(raw.page) || WIKI_DEFAULT_PAGE };
  if (raw.section === "backups") {
    return { section: "backups", kind: raw.kind === "triggers" ? "triggers" : "commands", file: navText(raw.file), path: navText(raw.path) };
  }
  return null;
}

function navSame(a, b) {
  if (!a || !b || a.section !== b.section) return false;
  if (a.section === "wiki") return a.page === b.page;
  if (a.section === "backups") return a.kind === b.kind && a.file === b.file;
  if (a.section === "configs" || a.section === "about" || a.section === "overview") return true;
  return a.name === b.name;
}

// The Weditor part of a history entry's state, or null for an entry this page did not write.
function navEntry(raw) {
  var data = raw && typeof raw === "object" ? raw.vcNav : null;
  var route = data ? navSanitizeRoute(data.route) : null;
  if (!route) return null;
  var depth = typeof data.depth === "number" && isFinite(data.depth) && data.depth >= 0 ? Math.min(Math.floor(data.depth), 100000) : 0;
  var scrollY = typeof data.scrollY === "number" && isFinite(data.scrollY) && data.scrollY >= 0 ? data.scrollY : 0;
  return { route: route, depth: depth, prev: depth > 0 ? navSanitizeRoute(data.prev) : null, scrollY: scrollY };
}

function navEntryState(entry) {
  return { vcNav: { route: entry.route, depth: entry.depth, prev: entry.prev, scrollY: entry.scrollY } };
}

// The URL keeps the Commands / Triggers route a reload reads (readRouteWorkspace). The Overview has none: it is what a
// plain address opens.
function navUrl() {
  if (state.overviewOpen) return location.pathname + location.search;
  var route = { kind: state.kind === "triggers" ? "triggers" : "commands" };
  if (typeof state.selected === "string" && state.selected.length <= 256) route.selected = state.selected;
  return location.pathname + location.search + "#vc-workspace=" + encodeURIComponent(JSON.stringify(route));
}

// A screen the page opens for the user once a request has finished (a definition just created in the Add dialog):
// its own entry, as if it had been clicked to, so Back returns to the screen the dialog was opened from.
function navOpenedForUser() {
  nav.push = true;
}

// Called by saveWorkspace whenever the screen may have changed.
function navNoteRoute() {
  if (nav.gesture && !nav.applying) nav.push = true;
  if (nav.pending) return;
  nav.pending = true;
  setTimeout(navFlush, 0);
}

function navFlush() {
  nav.pending = false;
  var push = nav.push;
  nav.push = false;
  if (!state.session || !window.history || !history.replaceState) return;
  var route = navRoute();
  if (nav.applying) {
    push = false;
    if (navSame(route, nav.applying)) nav.applying = null;
  }
  var current = navEntry(history.state);
  try {
    if (push && current && !navSame(route, current.route) && history.pushState) {
      // The screen being left keeps where it was scrolled, for coming back to it. (A scroll write still waiting reads
      // the position when it runs, so it lands in the new entry with the new screen's position.)
      history.replaceState(navEntryState({ route: current.route, depth: current.depth, prev: current.prev, scrollY: nav.gestureScrollY }), "", location.href);
      history.pushState(navEntryState({ route: route, depth: current.depth + 1, prev: current.route, scrollY: 0 }), "", navUrl());
      nav.depth = current.depth + 1;
    } else {
      var depth = current ? current.depth : 0;
      history.replaceState(navEntryState({ route: route, depth: depth, prev: current ? current.prev : null, scrollY: current ? current.scrollY : 0 }), "", navUrl());
      nav.depth = depth;
    }
  } catch (ignored) { /* a browser that refuses history writes keeps the page as it is */ }
  navRenderBack();
}

// The entry being shown remembers where the page is scrolled, so Forward can come back to the same place.
function navTrackScroll() {
  if (nav.scrollTimer) clearTimeout(nav.scrollTimer);
  nav.scrollTimer = setTimeout(function () {
    nav.scrollTimer = null;
    var current = navEntry(history.state);
    // While Back or Forward is still putting the scroll back, the position is the old screen's, not this entry's.
    if (!current || !state.session || nav.pending || nav.restoring) return;
    current.scrollY = Math.max(0, window.scrollY || 0);
    try { history.replaceState(navEntryState(current), "", location.href); } catch (ignored) {}
  }, 300);
}

// Typed text that is not in the draft yet is lost when the open definition is replaced or the workspace is left for
// Backups or Configs, as with the tabs. The Wiki lies over the workspace, and coming back to the definition that is
// still open loses nothing.
function navLosesInput(route) {
  if (route.section === "wiki" || route.section === "about" || route.section === "overview") return false;
  if ((route.section === "commands" || route.section === "triggers") && route.section === state.kind
      && route.name && route.name === state.selected && state.detail && state.detail.name === route.name) return false;
  return true;
}

function navOnPopState(event) {
  if (nav.ignorePops > 0) { nav.ignorePops--; return; }
  if (nav.scrollTimer) { clearTimeout(nav.scrollTimer); nav.scrollTimer = null; }
  nav.gesture = false;
  nav.push = false;
  var target = navEntry(event.state);
  var workspace = document.getElementById("workspace");
  if (!target || !state.session || !workspace || workspace.classList.contains("hidden")) { navRenderBack(); return; }
  // Back with a dialog open closes the dialog: the browser goes back to the screen it stands on.
  if (cancelTopDialog()) {
    if (target.depth !== nav.depth) { nav.ignorePops++; history.go(nav.depth - target.depth); }
    return;
  }
  if (navSame(target.route, navRoute())) { nav.depth = target.depth; navRenderBack(); return; }
  if (!nav.skipGuard && navLosesInput(target.route) && hasUnsavedInput()) {
    // The browser has already moved: put it back on the screen being edited, then ask, as a tab would.
    var steps = nav.depth - target.depth;
    if (steps !== 0) { nav.ignorePops++; history.go(steps); }
    guardUnsaved(function () {
      nav.skipGuard = true;
      if (steps !== 0) history.go(-steps);
      else navApply(target);
    });
    return;
  }
  navApply(target);
}

function navApply(target) {
  var route = target.route;
  nav.skipGuard = false;
  nav.applying = route;
  nav.depth = target.depth;
  // A screen chosen from history wins over a tab click still waiting on a confirmation.
  state.navigationSeq++;
  if (route.section === "wiki") navShowWiki(route.page);
  else if (route.section === "configs") { if (!state.configsOpen) showConfigs(); }
  else if (route.section === "about") { if (!state.aboutOpen) showAbout(); }
  else if (route.section === "overview") { if (!state.overviewOpen) showOverview(); }
  else if (route.section === "backups") openBackups({ kind: route.kind, targetName: route.file, targetPath: route.path || route.file });
  else navShowDefinitions(route.section, route.name);
  navRestoreScroll(target.scrollY);
  navRenderBack();
}

function navShowWiki(page) {
  var id = sanitizeWikiPageId(page) || WIKI_DEFAULT_PAGE;
  if (state.helpOpen) { openWikiPage(id); return; }
  wiki.page = id;
  wiki.anchor = null;
  wiki.query = "";
  showHelp();
}

// Commands or Triggers, with that definition open or none. Like a tab, it closes what lies over the workspace; like a
// link to a definition (navigateToDefinition), it opens the definition even where a search hides it from the list.
function navShowDefinitions(kind, name) {
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
  if (state.configsOpen) hideConfigs();
  if (state.aboutOpen) hideAbout();
  if (state.overviewOpen) hideOverview();
  hideReview();
  var kindChanged = changeOpenKind(kind);
  state.restoreSelection = null;
  state.pendingDetailScroll = false;
  if (name && !kindChanged && state.selected === name && state.detail && state.detail.name === name) {
    syncWorkspaceTabs();
    updateAddButton();
    saveWorkspace();
    return;
  }
  syncWorkspaceTabs();
  updateAddButton();
  if (name) {
    state.selected = name;
    state.revealSelection = kindChanged;
    saveWorkspace();
    if (kindChanged) loadList(); else markSelected();
    loadDetail({ name: name });
  } else {
    state.selected = null;
    state.detail = null;
    state.detailSeq++;
    renderDetailMessage();
    saveWorkspace();
    if (kindChanged) loadList(); else markSelected();
  }
}

// Back where the page was scrolled on that screen, once the screen is tall enough again (a definition draws its parts
// one after another). After two seconds it goes as far as the page does, and the rest of the way when what was still
// on its way over a slow connection is there. Scrolling, a key or a tap by the user stops it. Also used after a reload
// (restorePageScroll).
function navRestoreScroll(y, done) {
  var seq = ++nav.scrollSeq;
  var target = typeof y === "number" && y > 0 ? y : 0;
  var started = Date.now(), last = -1, since = started, near = null; // near: the place where it waits for the rest
  var raf = window.requestAnimationFrame || function (fn) { return setTimeout(fn, 16); };
  nav.restoring = true;
  var step = function () {
    if (seq !== nav.scrollSeq) return;
    var root = document.scrollingElement || document.documentElement, now = Date.now();
    var max = Math.max(0, root.scrollHeight - window.innerHeight);
    var there = max >= target, close = max + 1 >= target; // on a scaled display the end of a page lies between two pixels, and its height is rounded
    var moved = near !== null && Math.abs(window.scrollY - near) > 1; // by the user, or the page got shorter
    if (max !== last) { last = max; since = now; }
    // What starts a trigger comes a moment later (links.js), and stands above all else of it: nothing would be where it was
    if (near === null && state.linksLoading && !state.linkCache && state.kind === "triggers" && now - started < 1000) { raf(step); return; }
    if (!moved && (there || near === null && (close || now - started > 2000))) {
      window.scrollTo(0, Math.min(target, max + 1));
      near = window.scrollY;
      growSoon(); // before that is seen (grow.js)
    }
    if (there || moved || close && now - since > 500 || now - started > 20000) {
      nav.restoring = false;
      if (typeof done === "function") done();
      return;
    }
    raf(step);
  };
  raf(step);
}

// "Commands / welcome", "Backups / default.yaml", "Wiki / Conditions": where the Back button goes.
function navPlaceLabel(route) {
  if (!route) return "";
  if (route.section === "wiki") {
    var page = wikiPageEntry(route.page);
    return t("nav.wiki") + (page ? " / " + wikiPageTitle(page) : "");
  }
  if (route.section === "configs") return t("nav.configs");
  if (route.section === "about") return t("nav.about");
  if (route.section === "overview") return t("nav.overview");
  if (route.section === "backups") return t("nav.backups") + (route.file ? " / " + route.file : "");
  return t(route.section === "triggers" ? "nav.triggers" : "nav.commands") + (route.name ? " / " + route.name : "");
}

// The top bar's Back button shows only when an earlier Weditor screen lies behind this one.
function navRenderBack() {
  var button = document.getElementById("nav-back");
  if (!button) return;
  var workspace = document.getElementById("workspace");
  var current = navEntry(window.history ? history.state : null);
  var on = !!(state.session && workspace && !workspace.classList.contains("hidden") && current && current.depth > 0 && current.prev);
  // Folded, not display:none, so it can slide in (style.css); folded it is also hidden from screen readers and Tab.
  button.classList.toggle("nav-back-off", !on);
  if (!on) return;
  var label = t("shell.back", { place: navPlaceLabel(current.prev) });
  button.setAttribute("aria-label", label);
  button.title = label;
}

// A page loaded for a history entry (Back across a reload) shows that entry's screen, not the last one this tab saved.
function navAdjustSnapshot(saved) {
  var entry = navEntry(window.history ? history.state : null);
  if (!entry) return saved;
  var route = entry.route;
  var out = saved || { kind: "commands", query: "", selected: null, helpOpen: false, reviewOpen: false, listScrollTop: 0, pageScrollY: 0 };
  var shown;
  if (out.helpOpen) shown = { section: "wiki", page: sanitizeWikiPageId(out.wikiPage) || WIKI_DEFAULT_PAGE };
  else if (out.backups) shown = { section: "backups", kind: out.backups.kind, file: out.backups.group ? out.backups.group.targetName : null };
  else if (out.configsOpen) shown = { section: "configs" };
  else if (out.aboutOpen) shown = { section: "about" };
  else if (out.overviewOpen) shown = { section: "overview" };
  else shown = { section: out.kind === "triggers" ? "triggers" : "commands", name: out.selected || null };
  if (navSame(shown, route)) return out;
  out.helpOpen = route.section === "wiki";
  out.wikiPage = route.section === "wiki" ? route.page : null;
  out.configsOpen = route.section === "configs";
  out.aboutOpen = route.section === "about";
  out.overviewOpen = route.section === "overview";
  out.backups = route.section === "backups"
    ? { open: true, kind: route.kind, group: route.file ? { kind: route.kind, targetName: route.file, targetPath: route.path || route.file } : null, groupsPage: 1, listPage: 1, selected: null }
    : null;
  if (route.section === "commands" || route.section === "triggers") {
    out.kind = route.section;
    out.selected = route.name;
    out.detail = null;
  }
  out.reviewOpen = false;
  out.listScrollTop = 0;
  out.pageScrollY = entry.scrollY;
  return out;
}

function bindNavigation() {
  if (!window.history || !history.replaceState) return;
  // The page puts the scroll back itself, once the screen has been drawn again.
  try { if ("scrollRestoration" in history) history.scrollRestoration = "manual"; } catch (ignored) {}
  var loaded = navEntry(history.state);
  if (loaded) nav.depth = loaded.depth;
  var gesture = function (event) {
    if (event.isTrusted === false) return;
    if (event.type === "keydown" && event.key !== "Enter" && event.key !== " ") return;
    // A screen restored from history that never quite arrived (it failed to load) must not stop new entries.
    nav.applying = null;
    nav.gesture = true;
    nav.gestureScrollY = Math.max(0, window.scrollY || 0);
    setTimeout(function () { nav.gesture = false; }, 0);
  };
  document.addEventListener("click", gesture, true);
  document.addEventListener("keydown", gesture, true);
  var stopRestore = function () { nav.scrollSeq++; nav.restoring = false; };
  ["wheel", "touchstart", "keydown", "mousedown"].forEach(function (type) {
    window.addEventListener(type, stopRestore, { capture: true, passive: true });
  });
  window.addEventListener("scroll", navTrackScroll, { passive: true });
  window.addEventListener("popstate", navOnPopState);
  var back = document.getElementById("nav-back");
  if (back) {
    back.appendChild(explorerActionIcon("back"));
    back.addEventListener("click", function () { history.back(); });
  }
}
