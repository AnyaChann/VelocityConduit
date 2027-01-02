"use strict";

// Drafts: the draft bar, the Review changes panel, line diffs, confirmation and unsaved-input guards.

// M10d: the pending-changes banner. It is shown whenever the server reports an open detached draft, so the operator can
// always review and apply it. The browser never writes a file; Review and Confirm invoke the server-side shared apply pipeline.
// The bar is drawn again after every change; a button of it that was just pressed keeps the focus
function holdDraftFocus(panel) { if (document.activeElement && document.activeElement.id && panel.contains(document.activeElement)) panel._held = document.activeElement.id; }
function renderDraftPanel() {
  var panel = document.getElementById("draft-panel");
  if (!panel) return;
  holdDraftFocus(panel);
  panel.textContent = "";
  syncYaml();
  syncConfigsDraftLock();
  markDrafted();
  if (!state.draft) {
    panel.classList.add("hidden");
    syncBannerOffset();
    // M19c: the draft diff panel has nothing left to show; close it directly rather than looping back through
    // renderDraftPanel (this branch) via closeDraftDiffPanel.
    if (state.draftDiffOpen) {
      state.draftDiffOpen = false;
      state.draftDiffSeq++;
      var diffPanel = document.getElementById("draft-diff-panel");
      if (diffPanel) diffPanel.classList.remove("open");
    }
    return;
  }
  panel.classList.remove("hidden");
  drawDraftBar(panel);
  syncBannerOffset();
  // M19c: the panel's own diff is refreshed from the same draft mutation this bar already redraws for — on open and
  // on every subsequent save while it stays open, never while collapsed and never on a timer (decision 2).
  refreshDraftDiffPanel();
}

// M36c: what the page last learned about the open draft from a review it fetched anyway (the field marks, Review, a
// save). It is only trusted for the revision it was read at; any later edit makes it unknown again, and the bar then
// simply offers Save. The bar never fetches a review of its own (M19c decision 2: no review while the panel is closed).
function noteDraftReview(body) {
  if (!body || !body.name || !body.validation || !state.draft) return;
  var feedback = body.validation.feedback || [];
  var errors = feedback.filter(function (row) { return String(row && row.level || "").toUpperCase() === "ERROR"; }).length;
  if (!body.validation.ok && !errors) errors = 1;
  var diff = body.diff || {};
  var changes = Array.isArray(diff.changes) ? diff.changes.length : Number(diff.added || 0) + Number(diff.removed || 0) + Number(diff.changed || 0);
  // M36: kept per kind, so coming back to a tab shows its draft's counts again
  state.draftStatusByKind = state.draftStatusByKind || {};
  state.draftStatusByKind[draftKindKey(body.kind)] = { name: body.name, kind: String(body.kind || ""), revision: body.revision, errors: errors, console: !!body.needsConfirmation, changes: changes };
  var panel = document.getElementById("draft-panel");
  if (panel && !panel.classList.contains("hidden")) { drawDraftBar(panel); syncBannerOffset(); }
}

function currentDraftStatus() {
  var status = state.draft ? (state.draftStatusByKind || {})[draftKindKey(state.draft.kind)] : null;
  // A new draft starts again at revision 1, so the definition must match too, not only the revision.
  return status && state.draft && status.revision === state.draft.revision && status.name === state.draft.name
    && String(state.draft.kind || "").indexOf(status.kind) === 0 ? status : null;
}

// The draft bar: what is waiting, then one primary button that says what it will do. Save when the change can be
// written from here; Get the console code when the plugin will ask for a code in the console; disabled, with the
// reason beside it, while the draft has errors. Review changes opens and closes the panel with the diff; this bar stays below
// it and is the one place with buttons for the draft.
function drawDraftBar(panel) {
  holdDraftFocus(panel);
  panel.textContent = "";
  var status = currentDraftStatus();
  var none = state.draft.changed === false; // all of it was taken back, and can be put back
  var title = none ? t("ui.draftBar.none") : status && status.changes > 0 ? tn("ui.draftBar.changes", status.changes) : t("ui.draftBar.unsaved");
  panel.appendChild(el("div", { class: "draft-info" }, [
    el("span", { class: "draft-dot", "aria-hidden": "true" }),
    el("span", { class: "draft-title", text: title }),
    el("span", { class: "mono draft-file", text: state.draft.file, title: state.draft.file })
  ]));
  var discardButton = compactIconButton("trash", t("ui.renderDraftPanel.discard"), discard, "danger");
  discardButton.classList.add("draft-discard");
  var reviewToggle = el("button", {
    type: "button",
    class: "link btn-sm draft-review-toggle",
    title: t("ui.renderDraftPanel.reviewChanges"),
    "aria-label": t("ui.renderDraftPanel.reviewChanges"),
    "aria-expanded": String(!!state.draftDiffOpen),
    "aria-controls": "draft-diff-panel",
    onclick: toggleDraftDiffPanel
  }, [explorerActionIcon("review"), el("span", { class: "draft-review-label", text: t("ui.renderDraftPanel.reviewChanges") })]);
  var blocked = !none && !!(status && status.errors > 0);
  var viaConsole = !none && !blocked && !!(status && status.console);
  var note = null;
  if (blocked) {
    note = el("button", { type: "button", class: "link draft-note warn", "aria-controls": "draft-diff-panel", text: tn("ui.draftBar.errors", status.errors), onclick: openDraftDiffPanel });
  } else if (viaConsole) {
    note = el("span", { id: "draft-note", class: "draft-note", text: t("ui.draftBar.consoleNote") });
  }
  var saveButton = el("button", {
    type: "button",
    class: "primary btn-sm draft-save" + (viaConsole ? " via-console" : ""),
    title: blocked ? t("ui.draftBar.blockedHint") : viaConsole ? t("ui.draftBar.consoleHint") : t("ui.quickSave.hint"),
    "aria-keyshortcuts": "Control+S Meta+S",
    "aria-describedby": viaConsole ? "draft-note" : null,
    disabled: blocked,
    onclick: function () { quickSave(); }
  }, [explorerActionIcon(viaConsole ? "command" : "check"), el("span", { text: viaConsole ? t("ui.draftBar.getCode") : t("ui.quickSave.save") })]);
  var steps = state.canEdit && (state.draft.undo || state.draft.redo) ? [["undo", true], ["redo", false]].map(function (one) {
    var button = compactIconButton(one[0], t("ui.animation." + one[0]), function () { stepDraft(one[1]); });
    button.classList.add("draft-step");
    button.id = "draft-" + one[0];
    button.disabled = !state.draft[one[0]];
    return button;
  }) : [];
  panel.classList.toggle("is-none", none);
  panel.appendChild(el("div", { class: "draft-actions" }, [note].concat(steps, discardButton, none ? null : [reviewToggle, saveButton]).filter(Boolean)));
  var held = panel._held && document.getElementById(panel._held);
  panel._held = null;
  if (held && held.disabled) held = document.getElementById(held.id === "draft-undo" ? "draft-redo" : "draft-undo");
  if (held && !held.disabled) held.focus({ preventScroll: true });
}

// M19c: a persistent, collapsible right-hand panel showing the pending draft's diff beside the still-interactive
// Explorer/Detail columns (docs/M19_WEDITOR_GITHUB_UI_SCOPE.md).
function toggleDraftDiffPanel() {
  if (state.draftDiffOpen) closeDraftDiffPanel();
  else openDraftDiffPanel();
}

function openDraftDiffPanel() {
  if (!state.draft) return;
  showReviewPanel();
  review();
  var panel = document.getElementById("draft-diff-panel");
  var closeButton = panel && panel.querySelector(".draft-diff-panel-close");
  if (closeButton) closeButton.focus();
}

function closeDraftDiffPanel() {
  hideReview();
}

// The review lives in the right-hand panel (#review-host is inside it): opening it never moves or hides the
// Explorer/Detail panes, so an edit in progress there is never disturbed.
function showReviewPanel() {
  state.draftDiffOpen = true;
  var panel = document.getElementById("draft-diff-panel");
  if (panel) panel.classList.add("open");
  syncReviewToggle();
}

function syncReviewToggle() {
  var toggle = document.querySelector("#draft-panel .draft-review-toggle");
  if (toggle) toggle.setAttribute("aria-expanded", String(!!state.draftDiffOpen));
}

// Called after every full renderDraftPanel redraw (so after every draft mutation, and on open/close); a no-op
// while the panel is collapsed or there is no draft, which is what keeps this off a timer and off every keystroke.
var draftDiffRefreshQueued = false;
function refreshDraftDiffPanel() {
  // the one-time console code view stays put until it is closed; only the review itself follows the draft
  if (!state.draftDiffOpen || !state.draft || state.reviewMode !== "review") return;
  // one draft save can redraw the draft bar more than once in a row; those redraws share one refetch
  if (draftDiffRefreshQueued) return;
  draftDiffRefreshQueued = true;
  setTimeout(function () {
    draftDiffRefreshQueued = false;
    if (state.draftDiffOpen && state.draft && state.reviewMode === "review") review(true);
  }, 0);
}

function discard() {
  showConfirmDialog({
    title: t("ui.discard.discardPendingDraft"),
    message: t("ui.discard.allEditsHaveNot"),
    confirmLabel: t("ui.discard.discardDraft"),
    cancelLabel: t("ui.discard.keepDraft"),
    danger: true,
    onConfirm: discardDraft
  });
}

function discardDraft() {
  cancelDraftWrite("action");
  api("/api/draft/discard", { method: "POST", body: {} }).then(function () {
    state.consoleWaits[draftKindKey(state.kind)] = null;
    if (state.draft && state.draft.name) clearRecoveryScope(definitionScope(state.draft.kind || "", state.draft.name));
    state.draft = null;
    state.enabledOverrides = Object.create(null);
    renderDraftPanel();
    hideReview();
    loadList();
    refreshDetail();
  }).catch(fail);
}

/**
 * The review of the pending draft sits above the editor; a Wiki, Backups or Configs page open at the same time would
 * share the screen with it (and the Explorer stays hidden behind them), so they close first. The draft diff panel
 * (M19c) shows a subset of the same information, so the full page closes it too rather than showing both at once.
 */
function leavePanelsForReview() {
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
  if (state.configsOpen) hideConfigs();
  if (state.aboutOpen) hideAbout();
  if (state.overviewOpen) hideOverview();
}

function hideReview() {
  state.consoleConfirmBody = null;
  state.reviewSeq++;
  state.reviewOpen = false;
  state.reviewMode = null;
  state.draftDiffOpen = false;
  var panel = document.getElementById("draft-diff-panel");
  if (panel) panel.classList.remove("open");
  syncReviewToggle();
  saveWorkspace();
  var host = document.getElementById("review-host");
  if (!host) return;
  host.classList.add("hidden");
  host.textContent = "";
}

// quiet: a refresh after a draft save while the panel is open — no validation toasts, and a failed load says so in
// the panel instead of failing the page.
function review(quiet) {
  var requestSeq = ++state.reviewSeq;
  var scroller = document.getElementById("draft-diff-panel-body");
  if (scroller && state.draftDiffOpen) scroller.setAttribute("aria-busy", "true");
  api("/api/draft/review").then(function (result) {
    if (requestSeq !== state.reviewSeq) return;
    if (scroller) scroller.removeAttribute("aria-busy");
    if (result.message && !result.name) { hideReview(); toast(serverMessage(result), "error"); return; }
    noteDraftReview(result);
    renderReview(result, quiet === true);
  }).catch(function (error) {
    if (requestSeq !== state.reviewSeq) return;
    if (scroller) scroller.removeAttribute("aria-busy");
    if (quiet === true && !(error && error.status === 401)) {
      var host = document.getElementById("review-host");
      if (host) { host.classList.remove("hidden"); host.textContent = ""; host.appendChild(el("p", { class: "muted", text: t("ui.draftDiffPanel.couldNotLoad") })); }
      return;
    }
    fail(error);
  });
}

// The review step: the semantic diff, the exact text diff and the validation, each parser message linked to the
// definition/field it came from. It has no buttons: Save in the draft bar below it saves what is shown here (saveDraftNow).
function renderReviewHead(review) {
  return el("div", { class: "detail-head" }, [
    el("h2", { text: t("ui.renderReview.review", { name: review.name }) }),
    el("span", { class: "detail-origin src-" + originWords(review.origin).id, text: originWords(review.origin).full })
  ]);
}

// One problem in words, "error" or "warn" as a badge before it, and where it is after it.
function problemRow(row, places) {
  var level = validationLevel(row), where = places.filter(Boolean).join(" · ");
  return el("div", { class: "review-problem" }, [
    el("span", { class: "badge " + (level === "ERROR" ? "err" : level === "WARN" ? "warn" : "off"), text: validationLevelWord(level) }),
    el("span", { class: "review-problem-text", text: problemText(row) }),
    where ? el("span", { class: "review-problem-where muted small", text: where }) : null
  ]);
}

// What the parser says about the draft; the place of a problem is left out where the head of the review already says it.
function renderReviewProblems(review, validation) {
  var rows = validation.feedback || [];
  var host = el("div", { class: "validation " + (validation.ok ? "ok" : "error") });
  if (!rows.length) host.appendChild(el("p", { text: validation.ok ? t("ui.renderReview.noProblems") : t("ui.validation.failed") }));
  rows.forEach(function (row) {
    host.appendChild(problemRow(row, [row.definition !== review.name && row.definition, placeWords(row.where || row.route), row.file !== review.file && row.file]));
  });
  return host;
}

// "1 added, 2 changed", counted from the changes themselves.
function reviewCounts(changes) {
  return [["ADDED", "ui.renderReview.count.added"], ["REMOVED", "ui.renderReview.count.removed"], ["CHANGED", "ui.renderReview.count.changed"]].map(function (kind) {
    var count = changes.filter(function (change) { return String(change.kind || "CHANGED").toUpperCase() === kind[0]; }).length;
    return count ? t(kind[1], { count: count }) : "";
  }).filter(Boolean).join(", ");
}

// "old → new"; what was added or removed has one side only, so it is that value alone.
function changeValues(change) {
  var before = diagText(change.beforeText, change.before), after = diagText(change.afterText, change.after);
  var kind = String(change.kind || "").toUpperCase();
  if (kind === "ADDED" && after && !before) return after;
  if (kind === "REMOVED" && before && !after) return before;
  return (before || "—") + " → " + (after || "—");
}

function renderReviewDiff(review) {
  var frag = document.createDocumentFragment();
  var diff = review.diff || { changes: [], lines: [] };
  var counts = reviewCounts(diff.changes || []);
  frag.appendChild(el("h3", { text: counts ? t("ui.renderReview.changes", { counts: counts }) : t("ui.renderReview.changesTitle") }));
  var changes = el("ul", { class: "changes" });
  (diff.changes || []).forEach(function (change) {
    changes.appendChild(el("li", { class: "change-" + cls(str(change.kind, "changed")).toLowerCase() }, [
      el("span", { class: "badge", text: reviewChangeKind(change.kind) }),
      el("span", { class: "mono", text: change.path }),
      el("span", { class: "muted mono small", text: changeValues(change) })
    ]));
  });
  if (!(diff.changes || []).length) changes.appendChild(el("li", { class: "muted", text: t("ui.renderReview.noSemanticChanges") }));
  frag.appendChild(changes);

  if ((diff.changes || []).length) {
    // The same diff box as a Backups snapshot: a heading with the +added/−removed line count, then tinted "op text" rows.
    var lineDiff = renderLineDiff(diff.changes);
    var diffHead = el("div", { class: "backup-changes-head" }, [el("h3", { text: t("ui.renderReview.exactDiff") })]);
    if (lineDiff.added || lineDiff.removed) {
      diffHead.appendChild(diffStat(lineDiff.added, lineDiff.removed));
    }
    frag.appendChild(diffHead);
    frag.appendChild(lineDiff.box);
  } else if ((diff.lines || []).length) {
    frag.appendChild(el("h3", { text: t("ui.renderReview.exactDiff") }));
    var diffBox = el("pre", { class: "diff mono" });
    diff.lines.forEach(function (line, index) {
      var mark = String(line).charAt(0);
      var kind = mark === "+" ? " diff-add" : (mark === "-" ? " diff-del" : (mark === "@" ? " diff-hunk" : ""));
      var shown = diagText((diff.lineTexts || [])[index], String(line));
      diffBox.appendChild(el("span", { class: "diff-line" + kind, text: shown || " " }));
    });
    frag.appendChild(diffBox);
  }
  return frag;
}

// A line diff of each change, drawn like the Backups snapshot diff: removed lines "- " in red, added lines "+ " in green,
// unchanged lines of a multi-line value (a MiniMessage message, say) as context, one "@@ path @@" row per change. The
// server's summary lines put a whole multi-line value on one "~ path: before -> after" line, which hides what changed.
function diffValueLines(text, value) {
  var shown = diagText(text, value);
  if (shown === null || shown === undefined) shown = value === null || value === undefined ? "" : String(value);
  return String(shown).replace(/\r\n?/g, "\n").split("\n");
}

function diffLineOps(before, after) {
  var n = before.length, m = after.length, ops = [];
  if (n * m > 250000) { // too large to align: show it all as removed, then added
    before.forEach(function (line) { ops.push(["-", line]); });
    after.forEach(function (line) { ops.push(["+", line]); });
    return ops;
  }
  var lcs = [], i, j;
  for (i = 0; i <= n; i++) { lcs.push(new Array(m + 1).fill(0)); }
  for (i = n - 1; i >= 0; i--) {
    for (j = m - 1; j >= 0; j--) {
      lcs[i][j] = before[i] === after[j] ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
    }
  }
  i = 0; j = 0;
  while (i < n && j < m) {
    if (before[i] === after[j]) { ops.push([" ", before[i]]); i++; j++; }
    else if (lcs[i + 1][j] >= lcs[i][j + 1]) { ops.push(["-", before[i]]); i++; }
    else { ops.push(["+", after[j]]); j++; }
  }
  for (; i < n; i++) ops.push(["-", before[i]]);
  for (; j < m; j++) ops.push(["+", after[j]]);
  return ops;
}

// The "+added −removed" line count beside a diff heading (Review and Backups). A plain span cannot carry an
// aria-label, so screen readers get the sentence as offscreen text and skip the terse visible numbers.
function diffStat(added, removed) {
  return el("span", { class: "backup-diff-stat mono" }, [
    el("span", { class: "add", "aria-hidden": "true", text: "+" + added }),
    el("span", { class: "del", "aria-hidden": "true", text: "−" + removed }),
    el("span", { class: "offscreen", text: t("ui.renderBackupPreview.linesAddedLinesRemoved", { added: added, removed: removed }) })
  ]);
}

function renderLineDiff(changes) {
  var box = el("pre", { class: "diff mono" });
  var added = 0, removed = 0;
  function row(kind, text) { box.appendChild(el("span", { class: "diff-line" + kind, text: text })); }
  changes.forEach(function (change) {
    var kind = String(change.kind || "CHANGED").toUpperCase();
    var before = kind === "ADDED" ? [] : diffValueLines(change.beforeText, change.before);
    var after = kind === "REMOVED" ? [] : diffValueLines(change.afterText, change.after);
    row(" diff-hunk", "@@ " + change.path + " @@");
    var ops = diffLineOps(before, after);
    // Keep three unchanged lines around each change and fold longer unchanged runs into one row.
    var keep = ops.map(function (op, index) {
      if (op[0] !== " ") return true;
      for (var k = Math.max(0, index - 3); k <= Math.min(ops.length - 1, index + 3); k++) { if (ops[k][0] !== " ") return true; }
      return false;
    });
    var folded = 0;
    function flushFold() {
      if (folded) row(" diff-fold", "⋯ " + tn("ui.renderReview.unchangedLines", folded));
      folded = 0;
    }
    ops.forEach(function (op, index) {
      if (!keep[index]) { folded++; return; }
      flushFold();
      if (op[0] === "+") added++; else if (op[0] === "-") removed++;
      row(op[0] === "+" ? " diff-add" : (op[0] === "-" ? " diff-del" : ""), op[0] + " " + op[1]);
    });
    flushFold();
  });
  return { box: box, added: added, removed: removed };
}

function renderReview(review, quiet) {
  if (!quiet) leavePanelsForReview();
  state.reviewOpen = true;
  state.reviewMode = "review";
  state.reviewed = { name: review.name, revision: review.revision };
  showReviewPanel();
  saveWorkspace();
  var host = document.getElementById("review-host");
  var scroller = document.getElementById("draft-diff-panel-body");
  var keepScroll = quiet && scroller ? scroller.scrollTop : 0;
  host.textContent = "";
  host.classList.remove("hidden");
  host.appendChild(renderReviewHead(review));
  host.appendChild(el("p", { class: "muted mono", text: review.file }));
  if (review.needsConfirmation) {
    host.appendChild(el("p", { class: "warning", text: t("ui.renderReview.draftContainsPrivilegedConsole", { command: "/velocityconduit weditor apply <code> confirm" }) }));
  }

  var validation = review.validation || { ok: false, feedback: [] };
  host.appendChild(el("h3", { text: t("ui.renderReview.validation") }));
  host.appendChild(renderReviewProblems(review, validation));
  if (!quiet) showValidationToasts(validation, { definition: review.name, file: review.file, area: "Review validation", marksOnly: true });

  host.appendChild(renderReviewDiff(review));

  var hasEffectiveChanges = reviewHasEffectiveChanges(review);
  if (!hasEffectiveChanges) {
    host.appendChild(el("p", {
      class: "no-changes-notice",
      role: "status",
      text: t("ui.renderReview.noChangesDetectedConfirm")
    }));
  }
  host.appendChild(el("p", { class: "muted small", text: t("ui.renderReview.confirmApplyWritesEdits") }));
  if (scroller) scroller.scrollTop = keepScroll;
}

// One in-page confirmation used everywhere instead of the browser-native confirm(): focus is trapped, Escape and a
// click on the backdrop cancel, and the safe choice (Cancel) has the initial focus.
function showConfirmDialog(opts) {
  if (document.getElementById("confirm-overlay-host")) return false;

  var previousFocus = document.activeElement;
  var overlay = null;
  var dialog = null;

  // restoreFocus is also "this was a cancel" (Escape, the backdrop, the cancel button): opts.onCancel hears about it.
  function close(restoreFocus) {
    document.removeEventListener("keydown", handleKeydown);
    dropDialog(overlay);
    if (restoreFocus !== false && previousFocus && document.body.contains(previousFocus)
        && typeof previousFocus.focus === "function") previousFocus.focus();
    if (restoreFocus !== false && typeof opts.onCancel === "function") opts.onCancel();
  }

  function handleKeydown(event) {
    if (!dialogHasKeys(overlay)) return;
    if (event.key === "Escape") {
      event.preventDefault();
      close(true);
      return;
    }
    keepTabInside(dialog, event);
  }

  var cancelButton = el("button", {
    type: "button", class: "link", text: opts.cancelLabel || t("ui.common.cancel"),
    onclick: function () { close(true); }
  });
  // keepOpen: a form whose submit can fail on the server (Add command / trigger) stays open with its error showing.
  // onConfirm then gets close() for when it succeeds and setBusy(on) while the request runs.
  var continueButton = el("button", {
    type: "button", class: "primary" + (opts.danger ? " danger" : ""), text: opts.confirmLabel || t("ui.common.continue"),
    onclick: function () {
      if (opts.keepOpen) {
        if (continueButton.disabled) return;
        if (typeof opts.onConfirm === "function") {
          opts.onConfirm(function () { close(false); }, function (busy) {
            continueButton.disabled = !!busy;
            continueButton.setAttribute("aria-busy", busy ? "true" : "false");
          });
        }
        return;
      }
      close(false);
      if (typeof opts.onConfirm === "function") opts.onConfirm();
    }
  });

  // points: what will happen, one line each, where a single paragraph would be too much to take in.
  var dialogChildren = [
    el("h2", { id: "confirm-dialog-title", text: opts.title || t("ui.common.confirm") }),
    el("div", { id: "confirm-dialog-message" }, [
      opts.message ? el("p", { text: opts.message }) : null,
      opts.points ? el("ul", { class: "confirm-points" }, opts.points.map(function (point) { return el("li", { text: point }); })) : null
    ])
  ];
  if (opts.content) dialogChildren.push(opts.content);
  // extra: a third choice between Cancel and Continue (the draft switch's Discard).
  var extraButton = opts.extra ? el("button", {
    type: "button", class: opts.extra.className || "link", text: opts.extra.label,
    onclick: function () { close(false); opts.extra.onClick(); }
  }) : null;
  dialogChildren.push(el("div", { class: "apply-actions" }, extraButton ? [cancelButton, extraButton, continueButton] : [cancelButton, continueButton]));
  dialog = el("div", {
    class: "confirm-dialog" + (opts.className ? " " + opts.className : ""),
    role: "dialog",
    "aria-modal": "true",
    "aria-labelledby": "confirm-dialog-title",
    "aria-describedby": "confirm-dialog-message"
  }, dialogChildren);

  overlay = el("div", { id: "confirm-overlay-host", class: "confirm-overlay" }, [dialog]);
  overlay.addEventListener("click", function (event) {
    if (event.target === overlay) close(true);
  });
  dialog.addEventListener("click", function (event) { event.stopPropagation(); });
  pushDialog(overlay, function () { close(true); }, opts.onResume);
  document.addEventListener("keydown", handleKeydown);
  if (opts.initialFocus && typeof opts.initialFocus.focus === "function") opts.initialFocus.focus();
  else cancelButton.focus();
  return true;
}

function showApplyConfirmation(onContinue, onCancel) {
  return showConfirmDialog({
    title: t("ui.showApplyConfirmation.confirmChange"),
    message: t("ui.showApplyConfirmation.appliesReviewedYamlChanges"),
    confirmLabel: t("ui.showApplyConfirmation.continue"),
    onConfirm: onContinue,
    onCancel: onCancel
  });
}

// Dirty state is marked only after a real input/change event. This avoids false discard prompts from autofill,
// browser-controlled form values or newly rendered controls whose DOM default value is not a user edit.
function syncUnsavedInputMarker(input) {
  if (!input || !input.matches || !input.matches("input, select, textarea")) return;
  var changed = false;
  if (input.type === "checkbox" || input.type === "radio") {
    changed = input.checked !== input.defaultChecked;
  } else if (input.tagName === "SELECT") {
    for (var i = 0; i < input.options.length; i++) {
      if (input.options[i].selected !== input.options[i].defaultSelected) { changed = true; break; }
    }
  } else {
    changed = input.value !== input.defaultValue;
  }
  if (changed) input.setAttribute("data-unsaved-input", "true");
  else input.removeAttribute("data-unsaved-input");
}

// The draft has what was typed, so it is saved, also where it is written another way by now: without the space that a phone's
// keyboard adds at the end, or with a list's commas in order. What was typed on since it was sent stays marked.
function noteStored(control, sent) {
  if (!control || control.value !== sent) return;
  if (control.tagName === "SELECT") setControlBaseline(control, sent);
  else if (control.defaultValue !== undefined) control.defaultValue = sent;
  else return;
  syncUnsavedInputMarker(control);
}

// M13F F8: dirty input preservation. A re-render (a saved field, a type change, a conflict reload) rebuilds a form
// from the server's committed Draft; text the person typed and has not saved must not vanish with it. Before a form is
// rebuilt its unsaved controls are captured by id, and after it is rebuilt they are put back and marked, so the page
// always shows two different things: the committed Draft (the control's own baseline) and the local, unsaved text.
function captureUnsavedInputs(root) {
  var saved = {};
  if (!root || !root.querySelectorAll) return saved;
  Array.prototype.forEach.call(root.querySelectorAll("[data-unsaved-input='true']"), function (control) {
    syncUnsavedInputMarker(control);
    if (control.getAttribute("data-unsaved-input") !== "true" || !control.id || control.hasAttribute("data-no-recovery")) return;
    saved[control.id] = (control.type === "checkbox" || control.type === "radio") ? control.checked : control.value;
  });
  return saved;
}

// Puts captured text back into the controls that exist again and removes what it restored from `saved`, so a later
// asynchronous panel can restore the rest. A control whose committed value now equals the typed text is not dirty.
function restoreUnsavedInputs(root, saved) {
  var restored = 0;
  if (!root || !root.querySelectorAll || !saved) return restored;
  Array.prototype.forEach.call(root.querySelectorAll("input[id], textarea[id], select[id]"), function (control) {
    if (!Object.prototype.hasOwnProperty.call(saved, control.id) || control.disabled) return;
    var value = saved[control.id];
    delete saved[control.id];
    if (control.type === "checkbox" || control.type === "radio") control.checked = !!value;
    else control.value = value;
    syncUnsavedInputMarker(control);
    if (control.getAttribute("data-unsaved-input") === "true") {
      var holder = control.closest ? control.closest("details") : null;
      if (holder) holder.open = true;
      bringOutPartOf(control);
      control.classList.add("unsaved-input");
      control.title = t("ui.restoreUnsavedInputs.typedHereNotDraft");
      if (typeof scheduleAutoGrow === "function" && control.tagName === "TEXTAREA") scheduleAutoGrow(control);
      if (control.hasAttribute("data-recover-commit")) control.dispatchEvent(new Event("change", { bubbles: true }));
      restored++;
    }
  });
  return restored;
}

// Drops the unsaved marker (and the typed text) of the controls in a host, back to their committed baseline.
function discardUnsavedInputs(root) {
  if (!root || !root.querySelectorAll) return;
  Array.prototype.forEach.call(root.querySelectorAll("[data-unsaved-input='true']"), function (control) {
    if (control.type === "checkbox" || control.type === "radio") control.checked = control.defaultChecked;
    else control.value = control.defaultValue;
    control.removeAttribute("data-unsaved-input");
    control.classList.remove("unsaved-input");
  });
}

// Text carried over from a rebuilt detail waits per editor host until that host is drawn again.
function mergeCarriedInputs(carried, hostId) {
  var waiting = state.carriedInputs && state.carriedInputs[hostId];
  if (waiting) Object.keys(waiting).forEach(function (id) { if (!(id in carried)) carried[id] = waiting[id]; });
  return carried;
}

function consumeCarriedInputs(hostId) {
  if (state.carriedInputs) delete state.carriedInputs[hostId];
}

function reportRestoredInputs(count) {
  if (count > 0) toast(tn("ui.unsaved.kept", count), "info", null, "unsaved");
}

// Text typed into a form but not yet saved to the draft lives only in the page.
function hasUnsavedInput() {
  var detail = document.getElementById("detail");
  if (!detail || !state.session) return false;

  // Re-check marked controls against their current baseline before prompting. A stale marker can survive a
  // programmatic value reset in a reused form, and must not make an untouched definition look dirty.
  var marked = detail.querySelectorAll("[data-unsaved-input='true']");
  for (var i = 0; i < marked.length; i++) {
    syncUnsavedInputMarker(marked[i]);
    if (marked[i].getAttribute("data-unsaved-input") === "true") return true;
  }
  return false;
}

// Before leaving a definition. What was just typed is often on its way into the draft: that is waited for, and only what
// stays unsaved (nothing was sent, or it was refused) is asked about. The newest choice counts.
var leavingSeq = 0;
function guardUnsaved(proceed) {
  var seq = ++leavingSeq, navigation = state.navigationSeq, limit = Date.now() + 3000;
  function goOn() {
    if (recoveryTimer !== null) captureRecoveryNow(); // what was kept of this definition a moment ago is saved by now
    proceed();
  }
  flushDraftWrites();
  if (!hasUnsavedInput()) { goOn(); return; }
  setTimeout(function look() {
    if (seq !== leavingSeq || navigation !== state.navigationSeq) return;
    if (!hasUnsavedInput()) goOn();
    else if ((writesUnderway || state.detailLoading) && Date.now() < limit) setTimeout(look, 30);
    else askUnsaved(proceed);
  }, 0);
}

function askUnsaved(proceed) {
  showConfirmDialog({
    title: t("ui.guardUnsaved.discardUnsavedInput"),
    message: t("ui.guardUnsaved.youHaveTypedValues"),
    confirmLabel: t("ui.guardUnsaved.discardContinue"),
    cancelLabel: t("ui.guardUnsaved.keepEditing"),
    danger: true,
    onConfirm: function () { clearRecoveryScope(recoveryScopeKey()); forgetYamlTyping(); proceed(); }
  });
}

function reviewHasEffectiveChanges(reviewData) {
  var diff = reviewData && reviewData.diff;
  if (!diff) return false;
  if (Array.isArray(diff.changes)) return diff.changes.length > 0;
  return Number(diff.added || 0) + Number(diff.removed || 0) + Number(diff.changed || 0) > 0;
}

// Resolves to "applied", "console" (a one-time code is shown) or "failed", so a caller can go on after a save.
function submitApplyRequest(reviewData) {
  if (!reviewHasEffectiveChanges(reviewData)) {
    toast(t("ui.confirmApply.thereNoConfigurationChanges"), "info");
    return Promise.resolve("failed");
  }
  return api("/api/draft/apply", {
    method: "POST",
    body: {
      confirmed: true,
      revision: reviewData.revision,
      kind: reviewData.kind,
      name: reviewData.name,
      target: reviewData.file
    }
  }).then(function (body) {
    if (!body.applied) {
      toast(serverMessage(body, t("ui.apply.failed")), "error");
      return "failed";
    }

    var warnings = validationWarnings(reviewData.validation);
    var message = t("ui.apply.saved", { target: str(body.target, t("ui.apply.configuration")) });
    if (warnings.length) message += " " + tn("ui.apply.savedWarnings", warnings.length, { first: [placeWords(warnings[0].where), problemText(warnings[0])].filter(Boolean).join(": ") });
    state.consoleWaits[draftKindKey(reviewData.kind || state.kind)] = null;
    clearRecoveryScope(definitionScope(reviewData.kind || "", reviewData.name || ""));
    state.draft = null;
    state.enabledOverrides = Object.create(null);
    hideReview();
    renderDraftPanel();
    loadList();
    // Only the saved definition's page needs redrawing; another one being edited (Save and continue) keeps its fields.
    var shown = state.detail;
    if (!shown || (shown.name === reviewData.name && String(state.kind || "").indexOf(String(reviewData.kind || "")) === 0)) refreshDetail();
    toast(message, warnings.length ? "warn" : "success");
    return "applied";
  }).catch(function (error) {
    var body = error && error.body;
    if (error && error.status === 409 && body && body.needsConfirmation) {
      renderConsoleConfirm(body);
      return "console";
    }
    if (error && error.status === 409) {
      toast(t("ui.submitApplyRequest.draftChangedSinceReview"), "error");
      review();
    } else {
      fail(error);
    }
    return "failed";
  });
}

function validationWarnings(validation) {
  return ((validation && validation.feedback) || []).filter(function (row) {
    var level = String(row && row.level || "").toUpperCase();
    return level === "WARN" || level === "WARNING";
  });
}

// Save: write the draft without opening the review. Pending edits are sent first. A draft with errors opens the
// review instead (the errors are listed there); console or backend actions still go through the one-time code.
// Warnings do not stop a save, the message names them.
var quickSaveBusy = false;
// What is being typed goes into the draft, with all that is on its way there. Whoever asked goes on where they were.
function draftSettled() {
  var active = document.activeElement;
  // A field commits on change, which a blur fires; then the debounced writes go out, then everything queued lands.
  var typed = active && active.closest && active.closest("#detail") && typeof active.blur === "function";
  if (typed) active.blur();
  flushDraftWrites();
  if (typed && active.isConnected) active.focus({ preventScroll: true });
  return new Promise(function (resolve) { setTimeout(resolve, 0); })
    .then(function () { return tree.saving; })
    .then(function () { return guardedQueue; });
}

// M44d: takes the last change of the draft back, or puts it back. The page is read again and stands where it stood.
var draftStepping = false;
function stepDraft(back) {
  if (draftStepping || !state.canEdit || !state.draft) return Promise.resolve(false);
  draftStepping = true;
  return draftSettled().then(function () {
    if (!state.draft || (back ? state.draft.undo : state.draft.redo) !== true) return false;
    return api("/api/draft/" + (back ? "undo" : "redo"), { method: "POST", body: {} }).then(function (resp) {
      var at = tree.at, place = at && at.index !== null && at.branch === undefined ? { place: at.place, index: at.index } : null;
      cancelDraftWrite("action");
      formState.select = null; // what stands in the form is not the action any more
      state.stepBackTo = place;
      state.draft = resp.draft;
      state.enabledOverrides = Object.create(null);
      if (state.draft && state.draft.enabledChanged === true) state.enabledOverrides[definitionKey(state.draft.kind, state.draft.name)] = state.draft.enabled;
      renderDraftPanel();
      hideReview();
      loadList();
      refreshDetail();
      return true;
    });
  }).catch(function (error) { fail(error); return false; }).then(function (done) { draftStepping = false; return done; });
}

function quickSave() {
  if (quickSaveBusy) return Promise.resolve("failed");
  quickSaveBusy = true;
  return draftSettled()
    .then(function () { return state.draft && state.draft.changed !== false ? askConsoleCode(draftKindKey(state.kind), true) : "nothing"; })
    .then(function (status) {
      if (status === "nothing") { toast(t("ui.quickSave.nothing"), "info"); return "failed"; }
      if (status === "waiting") {
        toast(t("ui.quickSave.waitingConsole"), "info");
        // its command comes back when the panel was closed in the meantime
        var wait = state.consoleWaits[draftKindKey(state.kind)];
        if (wait && !(state.draftDiffOpen && state.reviewMode === "console")) renderConsoleConfirm(wait.body);
        return "console";
      }
      if (status === "applied") return "applied";
      return state.draft ? saveDraftNow() : "failed";
    })
    .catch(function (error) { fail(error); return "failed"; })
    .then(function (outcome) { quickSaveBusy = false; return outcome; });
}

// The save itself, without waiting for queued writes (the switch dialog runs while one is held in the queue).
function saveDraftNow() {
  if (!state.draft) return Promise.resolve("applied");
  return api("/api/draft/review").then(function (reviewData) {
    if (reviewData.message && !reviewData.name) { toast(serverMessage(reviewData), "error"); return "failed"; }
    noteDraftReview(reviewData);
    // With the review open, what is shown is what is saved: a change made elsewhere since (in another tab) is shown first.
    var seen = state.reviewOpen && state.reviewMode === "review" ? state.reviewed : null;
    if (seen && (seen.name !== reviewData.name || seen.revision !== reviewData.revision)
        && (state.draft.name !== reviewData.name || state.draft.revision !== reviewData.revision)) {
      renderReview(reviewData, true);
      toast(t("ui.submitApplyRequest.draftChangedSinceReview"), "error");
      return "failed";
    }
    if (!reviewData.validation || !reviewData.validation.ok) {
      renderReview(reviewData, true);
      toast(t("ui.quickSave.fixErrors"), "error");
      return "failed";
    }
    if (!reviewHasEffectiveChanges(reviewData)) {
      toast(t("ui.confirmApply.thereNoConfigurationChanges"), "info");
      return "failed";
    }
    if (reviewData.needsConfirmation) {
      return new Promise(function (resolve) {
        var shown = showApplyConfirmation(function () { submitApplyRequest(reviewData).then(resolve); }, function () { resolve("failed"); });
        if (!shown) resolve("failed");
      });
    }
    return submitApplyRequest(reviewData);
  });
}

// An edit to another definition while this one has unsaved edits: Save and continue, Discard and continue, or Stay.
// Several queued writes share one question; after Stay, writes in the next moment are refused without asking again.
var draftSwitchPrompt = null;
var draftSwitchStayUntil = 0;
function resolveDraftSwitch(error) {
  if (draftSwitchPrompt) return draftSwitchPrompt;
  if (Date.now() < draftSwitchStayUntil) return Promise.resolve(false);
  var held = (error && error.body && error.body.current) || {};
  var wanted = (error && error.body && error.body.requested) || {};
  var names = {
    heldKind: held.kind ? kindWordFor(held.kind) : t("ui.conflict.aDefinition"), heldName: str(held.name, "?"),
    wantedKind: wanted.kind ? kindWordFor(wanted.kind) : t("ui.conflict.anotherDefinition"), wantedName: str(wanted.name, "?")
  };
  draftSwitchPrompt = new Promise(function (resolve) {
    var settled = false;
    function finish(value) {
      if (settled) return;
      settled = true;
      if (!value) draftSwitchStayUntil = Date.now() + 1500;
      resolve(value);
    }
    var shown = showConfirmDialog({
      title: t("ui.draftSwitch.title", names),
      message: t("ui.draftSwitch.message", names),
      confirmLabel: t("ui.draftSwitch.save"),
      cancelLabel: t("ui.draftSwitch.stay"),
      className: "draft-switch-dialog",
      extra: {
        label: t("ui.draftSwitch.discard"), className: "link danger",
        onClick: function () {
          api("/api/draft/discard", { method: "POST", body: {} }).then(function () {
            state.consoleWaits[draftKindKey(state.kind)] = null;
            if (state.draft && state.draft.name) clearRecoveryScope(definitionScope(state.draft.kind || "", state.draft.name));
            state.draft = null;
            state.enabledOverrides = Object.create(null);
            renderDraftPanel();
            hideReview();
            loadList();
            finish(true);
          }, function (discardError) { fail(discardError); finish(false); });
        }
      },
      onCancel: function () { finish(false); },
      onConfirm: function () { saveDraftNow().then(function (outcome) { finish(outcome === "applied"); }, function () { finish(false); }); }
    });
    if (!shown) finish(false);
  }).then(function (value) { draftSwitchPrompt = null; return value; });
  return draftSwitchPrompt;
}

// The code belongs to the kind of its file, whichever kind is on screen when its answer arrives.
function waitForConsoleCode(body) {
  if (body && body.code) state.consoleWaits[draftKindKey(body.target || state.kind)] = { code: String(body.code), body: body };
}

// A draft with privileged console/backend actions is never applied from the browser. The server returns a one-time apply code; the
// operator runs the confirm form in the console or chat. Shown in place of the Review panel with a copy shortcut.
function renderConsoleConfirm(body) {
  // Kept so a language switch can draw the same code again in the new language.
  state.consoleConfirmBody = body;
  leavePanelsForReview();
  state.reviewMode = "console";
  showReviewPanel();
  var deletingFile = body && body.needsConsoleConfirmation === true;
  if (!deletingFile) waitForConsoleCode(body);
  var host = document.getElementById("review-host");
  host.textContent = "";
  host.classList.remove("hidden");
  host.appendChild(el("h2", { text: t("ui.renderConsoleConfirm.consoleConfirmationRequired") }));
  host.appendChild(el("p", { class: "muted", text: serverMessage(body, t("ui.apply.needsConsole")) }));
  var command = str(body.command, "/velocityconduit weditor apply " + str(body.code, "") + " confirm");
  host.appendChild(consoleCommandBox(command));
  if (body && body.restored === true) host.appendChild(el("p", { class: "muted small", text: t("ui.renderConsoleConfirm.restored") }));
  host.appendChild(el("p", { class: "muted small", text: (deletingFile ? t("ui.renderConsoleConfirm.fileRemainsUnchangedUntil") : t("ui.renderConsoleConfirm.draftStaysOpenUntil")) }));
  if (deletingFile) {
    host.appendChild(el("div", { class: "apply-actions" }, [
      withIcon(el("button", { type: "button", class: "link", text: t("ui.renderConsoleConfirm.refreshFileList"), onclick: function () { hideReview(); loadList(); } }), "refresh")
    ]));
  }
  var consoleScroller = document.getElementById("draft-diff-panel-body");
  if (consoleScroller) consoleScroller.scrollTop = 0;
}

// A console command handed to the operator gets a second copy button without the leading "/": some consoles (a hosting
// panel's, for one) do not accept the slash. buttonClass styles that second button; the first is the caller's.
function copyWithoutSlashButton(command, buttonClass) {
  var bare = String(command || "").replace(/^\s*\//, "");
  return withIcon(el("button", {
    type: "button", class: buttonClass || "link", text: t("ui.consoleCopy.withoutSlash"),
    title: bare, onclick: function () { copyText(bare); }
  }), "command");
}

// A command to run in the proxy console or in chat: all of it in view, then its two copy buttons.
function consoleCommandBox(command, id) {
  return el("div", { class: "console-command" }, [
    el("pre", { class: "mono", id: id, text: command }),
    withIcon(el("button", { type: "button", class: "primary btn-sm", text: t("ui.renderConsoleConfirm.copyCommand"), onclick: function () { copyText(command); } }), "copy"),
    copyWithoutSlashButton(command, "link btn-sm")
  ]);
}

// navigator.clipboard only exists in secure contexts, so plain-http LAN access needs the textarea fallback.
// copiedMessage / failedMessage replace the default toasts (the Wiki says that nothing was run).
function copyText(text, copiedMessage, failedMessage) {
  var copied = copiedMessage || t("ui.copyText.copied");
  function legacy() {
    var area = el("textarea", { class: "offscreen", "aria-hidden": "true" });
    area.value = text;
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try { ok = document.execCommand("copy"); } catch (e) { ok = false; }
    document.body.removeChild(area);
    toast((ok ? copied : failedMessage || t("ui.copyText.copyFailedSelectCommand")), ok ? "info" : "error");
  }
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text).then(function () { toast(copied, "info"); }, legacy);
  } else {
    legacy();
  }
}

// Central error view for the detail pane. 401 returns to the gate; an error without a kind is a render or data bug here,
// so it is logged and shown generically rather than leaking a raw JS exception message.
function handle(error, retry) {
  if (error && error.status === 401) { gateT("gate.expired"); return; }
  var message = (error && error.kind ? error.message : t("ui.handle.serverSentDataPage"));
  if (!error || !error.kind) console.error(error);
  var detail = document.getElementById("detail");
  state.pendingDetailScroll = false;
  detail.textContent = "";
  detail.appendChild(errorBox(message, retry));
}
