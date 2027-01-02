"use strict";

// Start-up: bind() wires the page, then everything starts on DOMContentLoaded.

// The icon of a pressed button answers once (style.css, data-pressed: a class would make it another button to rememberFocus). A button that is drawn anew by its own press, such as the
// one that folds the files, is found again by its id.
function pressedIcons() {
  document.addEventListener("click", function (event) {
    var control = event.target && event.target.closest && event.target.closest("button, summary, a");
    if (control && !control.isConnected) control = control.id ? document.getElementById(control.id) : null;
    if (!control || !control.querySelector(".i")) return;
    control.removeAttribute("data-pressed");
    void control.offsetWidth; // pressed again before it ended, it starts again
    control.setAttribute("data-pressed", "");
    clearTimeout(control.pressedTimer);
    control.pressedTimer = setTimeout(function () { control.removeAttribute("data-pressed"); }, 900);
  });
}

function bind() {
  pressedIcons();
  initScrollbarLane();
  initExplorerResizer();
  bindNavigation();
  // M36d: the bar over an open definition on a phone goes back to the list
  var detailBack = document.getElementById("detail-back");
  if (detailBack) detailBack.addEventListener("click", backToList);
  var detailRoot = document.getElementById("detail");
  if (detailRoot) {
    var markDirty = function (event) {
      // M31: a scratch form (the dry run's assumed facts) is not part of the draft: typing there changes nothing to
      // save, closes no review and asks nothing when you leave
      if (event.target && event.target.closest && event.target.closest("[data-scratch='true']")) return;
      if (state.reviewOpen) hideReview();
      else state.reviewSeq++;
      syncUnsavedInputMarker(event.target);
      scheduleRecoveryCapture();
    };
    detailRoot.addEventListener("input", markDirty);
    detailRoot.addEventListener("change", markDirty);
  }
  Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (tab) {
    tab.addEventListener("click", function () {
      // A later navigation intent wins over any earlier tab click waiting on the unsaved-input confirmation.
      var navigationSeq = ++state.navigationSeq;
      // Clicking the current kind while an overlay is open means "return to this workspace", not a no-op.
      if (tab.dataset.kind === state.kind) {
        hideReview();
        if (state.backupsOpen) hideBackups();
        if (state.helpOpen) hideHelp();
        if (state.configsOpen) hideConfigs();
        if (state.aboutOpen) hideAbout();
        if (state.overviewOpen) hideOverview();
        return;
      }
      guardUnsaved(function () {
        if (navigationSeq !== state.navigationSeq) return;
        // Update the selected kind before hideHelp() synchronizes the tab styles from state.
        if (state.backupsOpen) hideBackups();
        if (state.configsOpen) hideConfigs();
        if (state.aboutOpen) hideAbout();
        if (state.overviewOpen) hideOverview();
        hideReview();
        // M36: each kind remembers its own open definition, so Triggers and back returns to the same command
        // (all of the switch is in state before hideHelp(), which saves the workspace snapshot)
        rememberSelectionOfKind();
        state.kind = tab.dataset.kind;
        arrangeKind();
        state.targetFileName = null;
        state.selected = null;
        state.restoreSelection = (state.selectedByKind || {})[state.kind] || null;
        state.revealSelection = !!state.restoreSelection;
        hideHelp();
        // M36: the draft bar shows the draft of this kind; the other tab carries the dot
        markDraftTabs();
        renderDraftPanel();
        state.detail = null;
        state.detailSeq++;
        state.items = [];
        state.files = [];
        renderDetailMessage();
        saveWorkspace();
        loadList();
      });
    });
  });
  var localeSelect = document.getElementById("locale-select");
  if (localeSelect) {
    localeSelect.addEventListener("change", function () { setLocale(localeSelect.value); });
  }
  var jumpButton = document.getElementById("jump-open");
  if (jumpButton) jumpButton.addEventListener("click", openJump);
  var themeToggle = document.getElementById("theme-toggle");
  if (themeToggle) {
    themeToggle.addEventListener("click", function () { setTheme(nextTheme(storedTheme()), themeToggle); });
    renderThemeToggle();
  }
  bindWikiFloat(); // M29: the floating Wiki's top bar button and F1
  var helpTab = document.getElementById("help-tab");
  if (helpTab) {
    helpTab.addEventListener("click", function () {
      ++state.navigationSeq;
      Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (other) { other.classList.remove("active"); });
      showHelp();
    });
  }
  var backupsTab = document.getElementById("backups-tab");
  if (backupsTab) {
    backupsTab.addEventListener("click", function () {
      var navigationSeq = ++state.navigationSeq;
      if (state.backupsOpen) { hideBackups(); return; }
      guardUnsaved(function () {
        if (navigationSeq !== state.navigationSeq) return;
        openBackups(null);
      });
    });
  }
  var aboutTab = document.getElementById("about-tab");
  if (aboutTab) {
    aboutTab.addEventListener("click", function () {
      ++state.navigationSeq;
      if (state.aboutOpen) { hideAbout(); return; }
      showAbout();
    });
  }
  var overviewTab = document.getElementById("overview-tab");
  if (overviewTab) {
    overviewTab.addEventListener("click", function () {
      ++state.navigationSeq;
      // the first page stays open: a second click goes back to its top
      if (state.overviewOpen) window.scrollTo({ top: 0, behavior: scrollBehavior() });
      else showOverview();
    });
  }
  var configsTab = document.getElementById("configs-tab");
  if (configsTab) {
    configsTab.addEventListener("click", function () {
      var navigationSeq = ++state.navigationSeq;
      if (state.configsOpen) { hideConfigs(); return; }
      guardUnsaved(function () {
        if (navigationSeq !== state.navigationSeq) return;
        showConfigs();
      });
    });
  }

  // The review panel's static chrome (index.html): its close button.
  var draftDiffClose = document.getElementById("draft-diff-panel-close");
  if (draftDiffClose) {
    // M19d: drawn from the shared icon registry (app.js explorerActionIcon) instead of a one-off inline <svg> in
    // index.html, so the X glyph has one definition, not two copies that could drift.
    draftDiffClose.appendChild(explorerActionIcon("close"));
    draftDiffClose.addEventListener("click", closeDraftDiffPanel);
  }
  var draftDiffPanelEl = document.getElementById("draft-diff-panel");
  if (draftDiffPanelEl) {
    draftDiffPanelEl.addEventListener("keydown", function (event) {
      if (event.key === "Escape") { event.preventDefault(); closeDraftDiffPanel(); }
    });
  }

  var addButton = document.getElementById("preset-add");
  if (addButton) addButton.addEventListener("click", function () { if (state.canEdit) guardUnsaved(function () { openPresets(null); }); });

  var query = document.getElementById("query");
  query.maxLength = SEARCH_MAX_LENGTH;
  if (state.query && state.query.length > SEARCH_MAX_LENGTH) state.query = state.query.slice(0, SEARCH_MAX_LENGTH);
  var timer = null;
  query.addEventListener("input", function () {
    state.query = query.value.trim();
    saveWorkspace();
    clearTimeout(timer);
    timer = setTimeout(function () { loadList(); }, 150);
  });
  // Esc empties the search; an empty one gives the keyboard back to the page, as in Backups and the Wiki.
  query.addEventListener("keydown", function (e) {
    if (e.key !== "Escape") return;
    e.preventDefault();
    if (query.value) clearSearch(); else query.blur();
  });
  document.addEventListener("keydown", function (e) {
    var tag = (e.target && e.target.tagName) || "";
    var typing = tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || (e.target && e.target.isContentEditable);
    var searchVisible = query.offsetParent !== null;
    // Ctrl/Cmd+S saves the draft (the browser's own "save page" never helps here), even from inside a field.
    if ((e.ctrlKey || e.metaKey) && !e.shiftKey && !e.altKey && String(e.key).toLowerCase() === "s" && state.session) {
      e.preventDefault();
      if (dialogIsOpen()) return;
      quickSave();
      return;
    }
    // Ctrl/Cmd+Z and Ctrl+Y: the last change of the draft. In a field the browser's own comes first, as long as something typed is in it
    var step = (e.ctrlKey || e.metaKey) && !e.altKey && state.draft && { z: e.shiftKey ? "redo" : "undo", y: "redo" }[String(e.key).toLowerCase()];
    if (step && !dialogIsOpen() && !(typing && (!e.target.closest("#detail") || e.target.value !== e.target.defaultValue))) {
      e.preventDefault();
      stepDraft(step === "undo");
      return;
    }
    if (e.key === "/" && !typing && !e.ctrlKey && !e.metaKey && !e.altKey && !dialogIsOpen()) {
      var wikiSearch = document.getElementById("wiki-query");
      // the floating Wiki's search takes "/" only while the focus is in that window; elsewhere "/" stays the page's
      var floatWindow = document.getElementById("wiki-float");
      var wikiHere = !wiki.floating || (floatWindow && floatWindow.contains(document.activeElement));
      if (wikiSearch && wikiHere && wikiSearch.offsetParent !== null) {
        e.preventDefault();
        wikiSearch.focus();
        wikiSearch.select();
        return;
      }
      if (state.backupsOpen || state.configsOpen) {
        var own = document.getElementById(state.backupsOpen ? "backups-file-query" : "configs-find");
        if (own && own.offsetParent !== null) { e.preventDefault(); own.focus(); own.select(); }
        return;
      }
      if (searchVisible) { e.preventDefault(); query.focus(); query.select(); }
    }
  });
  function net(online) {
    var banner = document.getElementById("net-banner");
    if (banner) banner.classList.toggle("hidden", online);
    syncBannerOffset();
    if (online && state.session) { toast(t("shell.backOnline"), "info"); loadList(); }
    // The browser came back online while the gate is retrying: try now instead of waiting out the pause.
    if (online && !state.session && state.gateKey === "gate.unreachable" && state.gateRetry) { var again = state.gateRetry; cancelGateRetry(); again(); }
  }
  window.addEventListener("offline", function () { net(false); });
  window.addEventListener("online", function () { net(true); });
  window.addEventListener("pagehide", function () { captureRecoveryNow(); saveWorkspace(); });
  document.addEventListener("visibilitychange", function () { if (document.visibilityState === "hidden") captureRecoveryNow(); });
  window.addEventListener("focus", resumeIfSignedInElsewhere);
  window.addEventListener("resize", syncBannerOffset);
  var topbarNode = document.querySelector(".topbar");
  if (topbarNode && window.ResizeObserver) new ResizeObserver(function () { syncBannerOffset(); }).observe(topbarNode);
  setupBackToTop();
  watchScale();
  window.addEventListener("beforeunload", function (e) {
    if (hasUnsavedInput() || (animMaker && animMaker.changed()) || screenMakers.some(function (one) { return one.changed(); })) { e.preventDefault(); e.returnValue = ""; }
  });
  if (navigator.onLine === false) net(false);
}

// Plain http to another machine: the session cookie and every edit cross the network unencrypted. Loopback (this machine,
// or the end of an SSH/Docker port forward) is not, so it shows nothing.
function cleartextConnection(loc) {
  if (!loc || loc.protocol !== "http:") return false;
  var host = String(loc.hostname || "").toLowerCase().replace(/^\[|\]$/g, "");
  return !(host === "localhost" || host === "::1" || /^127\./.test(host));
}

function syncCleartextNote() {
  var note = document.getElementById("cleartext-note");
  if (note) note.classList.toggle("hidden", !cleartextConnection(window.location));
}

document.addEventListener("DOMContentLoaded", function () {
  syncCleartextNote();
  bind();
  watchSelects();
  installActivityHeartbeat();
  // The locale bundle is local and small; boot waits for it so the first screen is already in the chosen language.
  initI18n().then(boot, boot);
});
