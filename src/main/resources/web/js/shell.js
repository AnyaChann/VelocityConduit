"use strict";

// The app shell: toasts and errors, validation marks, sign-in and session loading, the gate, the top bar session and loading the definition list.

function restorePageScroll() {
  if (state.restorePageScrollY === null || typeof state.restorePageScrollY !== "number") return;
  var y = state.restorePageScrollY;
  state.restorePageScrollY = null;
  // A definition draws its parts one after another: scrolling at once stopped short of a far position (700 came back
  // as 126 on a desktop), so wait until the page is tall enough (navigation.js).
  navRestoreScroll(y, saveWorkspace);
}

function clearToasts(group) {
  var host = document.getElementById("toasts");
  if (!host) return;
  Array.prototype.slice.call(host.children).forEach(function (node) {
    if (!group || (node.dataset && node.dataset.toastGroup === group)) {
      if (node.parentNode) node.parentNode.removeChild(node);
    }
  });
}

function clearToastsForTarget(targetId) {
  if (!targetId) return;
  var host = document.getElementById("toasts");
  if (!host) return;
  Array.prototype.slice.call(host.children).forEach(function (node) {
    if (node.dataset && node.dataset.toastTargetId === targetId && node.parentNode) node.parentNode.removeChild(node);
  });
}

function clearValidationMark(target) {
  if (!target) return;
  target.removeAttribute("aria-invalid");
  target.classList.remove("validation-error-target", "validation-warning-target", "validation-target");
  if (target.dataset) { delete target.dataset.validationState; delete target.dataset.validationKey; }
}

function markValidationTarget(target, level, key) {
  if (!target) return;
  if (key && target.dataset) target.dataset.validationKey = key;
  var kind = String(level || "ERROR").toUpperCase();
  target.dataset.validationState = kind;
  if (kind === "ERROR") {
    target.setAttribute("aria-invalid", "true");
    target.classList.add("validation-error-target");
    target.classList.remove("validation-warning-target");
  } else {
    target.removeAttribute("aria-invalid");
    target.classList.add("validation-warning-target");
    target.classList.remove("validation-error-target");
  }
}

// M11-T3: per-field validation state is keyed by the editor context plus the field path the server sent. The key
// lets one field be cleared on input without touching any other still-invalid field, and lets a re-render drop only
// the marks that belong to the pane being redrawn.
var validationFieldState = {};

function validationStateKey(context, fieldPath) {
  var area = context && context.area ? String(context.area) : "";
  return area + "|" + String(fieldPath || "");
}

function clearValidationKey(key) {
  if (!key) return;
  delete validationFieldState[key];
  var root = document.getElementById("detail") || document;
  var nodes = root.querySelectorAll("[data-validation-key]");
  Array.prototype.forEach.call(nodes, function (node) {
    if (node.dataset && node.dataset.validationKey === key) clearValidationMark(node);
  });
}

function clearValidationMarks(context) {
  context = context || {};
  var area = context.area ? String(context.area) : "";
  Object.keys(validationFieldState).forEach(function (key) {
    if (!area || key.indexOf(area + "|") === 0) delete validationFieldState[key];
  });
  var root = null;
  if (context.area === "Command fields") root = document.getElementById("form-fields");
  else if (context.area === "Action form") root = document.getElementById("action-editor") || document.getElementById("action-fields");
  else if (context.area === "Trigger settings") root = document.getElementById("trigger-settings");
  else root = document.getElementById("detail");
  if (!root) return;
  var nodes = [];
  if (root.matches && root.matches("[data-validation-state]")) nodes.push(root);
  Array.prototype.forEach.call(root.querySelectorAll("[data-validation-state]"), function (target) { nodes.push(target); });
  nodes.forEach(clearValidationMark);
}

function clearValidationForInput(target) {
  if (!target) return;
  if (target.hasAttribute && target.getAttribute("aria-required") === "true" && !String(target.value || "").trim()) return;
  if (target.id === "trigger-events" && typeof checkedEvents === "function" && !checkedEvents(target).length) return;
  // Clear only this field, identified by the same key it was marked with. Other still-invalid fields keep their marks.
  var key = target.dataset ? target.dataset.validationKey : null;
  clearValidationMark(target);
  if (key) clearValidationKey(key);
  clearToastsForTarget(target.id);
}

// Slide the toast out before removing it (falls back to instant removal when motion is reduced).
function dismissToast(node) {
  if (!node || !node.parentNode || node.classList.contains("leaving")) return;
  node.classList.add("leaving");
  setTimeout(function () { if (node.parentNode) node.parentNode.removeChild(node); }, 200);
}

function toast(message, level, onLocate, group, targetId) {
  var host = document.getElementById("toasts");
  if (!host) return;
  var kind = ["error", "warn", "success", "info"].indexOf(level) >= 0 ? level : "info";
  var node = el("div", {
    class: "toast " + kind,
    role: kind === "error" ? "alert" : "status",
    title: (onLocate ? t("ui.toast.useLocateJumpRelevant") : t("ui.toast.clickDismiss"))
  });
  if (group) node.dataset.toastGroup = group;
  if (targetId) node.dataset.toastTargetId = targetId;
  node.appendChild(el("span", { class: "toast-message", text: message }));
  if (typeof onLocate === "function") {
    var locate = el("button", { type: "button", class: "toast-locate", text: t("ui.toast.locate") });
    locate.addEventListener("click", function (event) {
      event.stopPropagation();
      onLocate();
      dismissToast(node);
    });
    node.appendChild(locate);
  }
  node.addEventListener("click", function () { dismissToast(node); });
  host.appendChild(node);
  while (host.children.length > 5) host.removeChild(host.firstElementChild);
  var ms = Math.max(kind === "error" ? 7000 : 3500, Math.min(kind === "error" ? 10000 : 7000, String(message).length * 45));
  setTimeout(function () { dismissToast(node); }, ms);
}

function errorBox(message, retry) {
  return el("div", { class: "state-box error", role: "alert" }, [
    el("p", { text: message }),
    retry ? el("button", { type: "button", class: "primary", text: t("ui.errorBox.retry"), onclick: retry }) : null
  ]);
}

// Search boxes are capped, and a query is clipped before it is echoed back in a message, so a pasted wall of text can never
// stretch a panel. The CSS also lets long unbroken words wrap as a second line of defence.
var SEARCH_MAX_LENGTH = 80;
var SEARCH_ECHO_LENGTH = 40;
function clipQuery(value) {
  var text = String(value == null ? "" : value);
  return text.length > SEARCH_ECHO_LENGTH ? text.slice(0, SEARCH_ECHO_LENGTH) + "…" : text;
}

function emptyBox(title, hint, action, label) {
  return el("div", { class: "state-box" }, [
    el("p", { class: "state-title", text: title }),
    hint ? el("p", { class: "muted small", text: hint }) : null,
    action ? el("button", { type: "button", class: "link", text: label, onclick: action }) : null
  ]);
}

function fail(error) {
  if (error && error.status === 401) gateT("gate.expired");
  else toast(str(error && error.message, t("ui.error.unexpected")), "error");
}

function formError(error, context) {
  if (error && error.status === 401) { fail(error); return; }
  var detail = str(error && error.message, t("ui.error.unexpected"));
  context = context || {};
  var parts = [];
  if (context.definition || (state.detail && state.detail.name)) parts.push(context.definition || state.detail.name);
  if (context.area) parts.push(context.area);
  if (context.field) parts.push("field " + context.field);
  var message = (parts.length ? parts.join(" · ") + ": " : "") + detail;
  var target = findValidationTarget({ detail: detail, field: context.field }, context);
  if (target) {
    markValidationTarget(target, "ERROR");
    clearToastsForTarget(target.id);
  }
  toast(message, "error", target ? function () { focusValidationTarget(target, context); } : null,
    "validation", target ? target.id : null);
}

function setBusy(on) { var d = document.getElementById("detail"); if (d) d.classList.toggle("busy", on); }
function refreshDetail() { if (state.selected) loadDetail({ name: state.selected }); }
function clearSearch() {
  var q = document.getElementById("query");
  if (q) q.value = "";
  state.query = "";
  saveWorkspace();
  loadList();
}

function boot() {
  var match = /(?:^|[#&])pair=([^&]+)/.exec(location.hash || "");
  if (!match) { loadSession(); return; }
  var token;
  try { token = decodeURIComponent(match[1]); }
  catch (e) { gateT("gate.malformed"); return; }
  redeem(token);
}

// POSTs a pairing token and keeps the CSRF token; the caller decides what to do next and how to show a failure.
function redeemToken(token, kind) {
  var payload = kind === "code" ? { shortCode: token } : { pairingToken: token };
  return api("/api/session/redeem", { method: "POST", body: payload }).then(function (body) {
    state.csrf = body.csrfToken;
    if (history.replaceState) history.replaceState(null, "", location.pathname);
    return body;
  });
}

function redeem(token) {
  redeemToken(token)
    .then(function () {
      return loadSession();
    })
    .catch(function (error) {
      if (error.kind === "network") {
        gate(error.message, function () { redeem(token); });
      } else if (error.status === 400 && error.message === "unexpected Host header") {
        gateT("gate.badHost");
      } else if (error.status === 429) {
        gateT("gate.tooMany");
      } else {
        gateT("gate.invalidLink");
      }
    });
}

function loadSession() {
  return api("/api/session").then(function (body) {
    // M15c.4: a sign-in again (the gate was showing) is the moment to say that the draft survived it.
    var cameBack = !!state.gateKey;
    state.gateKey = null;
    state.actor = body.actor || null;
    state.permissions = Array.isArray(body.permissions) ? body.permissions : [];
    state.canEdit = state.permissions.indexOf("velocityconduit.editor.edit") >= 0;
    // M10 add: the static trigger event vocabulary the Add Trigger form offers; never a client-supplied list.
    state.triggerEvents = Array.isArray(body.triggerEvents) ? body.triggerEvents : [];
    // A page reload (F5) loses the in-memory CSRF token; the session view restores it so POSTs keep working.
    if (body.csrfToken) state.csrf = body.csrfToken;
    state.session = body;
    state.sessionReceivedAt = Date.now();
    gateRetryAttempt = 0;
    cancelGateRetry();
    scheduleSessionWarning();
    lastHumanActivityAt = Date.now();
    state.awaitingConsoleApply = false;
    // M36: both drafts first, then the one of the kind on screen as the session reports it
    if (body.drafts && typeof body.drafts === "object") {
      state.draftsByKind.commands = body.drafts.commands || null;
      state.draftsByKind.triggers = body.drafts.triggers || null;
    }
    state.draft = body.draft || null;

    // A sign-in again in this tab (the gate round trip) leaves the old definition and its typed text on screen. That text
    // is already in the recovery record: clear the page's dirty state so re-selecting the definition does not ask to
    // discard it, and offer it back once the definition is drawn. If storage refused the record, leave the page alone.
    if (state.recoveryReady && captureRecoveryNow()) discardUnsavedInputs(document.getElementById("detail"));
    state.recoveryReady = false;
    state.recoveryOffer = null;

    var saved = navAdjustSnapshot(readWorkspaceSnapshot());
    state.restoringWorkspace = true;
    state.kind = saved ? saved.kind : "commands";
    state.query = saved ? saved.query : "";
    state.selected = null;
    state.restoreSelection = saved ? saved.selected : null;
    state.selectedByKind = saved && saved.selectedByKind ? saved.selectedByKind : {};
    if (saved && saved.collapsedFiles) {
      state.collapsedFiles = Object.create(null);
      saved.collapsedFiles.forEach(function (key) { state.collapsedFiles[key] = true; });
    }
    applySavedDetailRoute(saved);
    state.restoreListScrollTop = saved ? saved.listScrollTop : null;
    state.restorePageScrollY = saved ? saved.pageScrollY : null;
    state.helpOpen = saved ? saved.helpOpen : false;
    if (saved && saved.wikiPage) wiki.page = saved.wikiPage;
    state.reviewOpen = saved ? saved.reviewOpen : false;
    // A saved Review is only restored when it belongs to the active Commands/Triggers workspace.
    if (state.reviewOpen && state.draft && state.draft.kind) {
      var expectedReviewKind = state.kind === "triggers" ? "trigger" : "command";
      if (state.draft.kind !== expectedReviewKind) state.reviewOpen = false;
    }

    // Rebuild draft-only enabled status from the server response instead of relying on this page's old JS memory.
    state.enabledOverrides = Object.create(null);
    if (state.draft && state.draft.enabledChanged === true && typeof state.draft.enabled === "boolean") {
      state.enabledOverrides[definitionKey(state.draft.kind, state.draft.name)] = state.draft.enabled;
    }

    var queryInput = document.getElementById("query");
    if (queryInput) queryInput.value = state.query;
    syncWorkspaceTabs();
    if (state.reviewOpen && !state.draft) {
      state.reviewOpen = false;
      toast(t("ui.loadSession.previousReviewNoLonger"), "info");
    }

    hide("gate");
    show("workspace");
    renderSession();
    updateAddButton();
    renderDraftPanel();
    if (state.draft && state.draft.restored === true) announceDraftRestored();
    else if (cameBack && state.draft) announceDraftSurvived();
    tabsStart();
    loadList();
    if (state.helpOpen) showHelp();
    else {
      hideHelp();
      // Reopen the Backups view (file, page and open snapshot) exactly where the reload left it.
      if (saved && saved.backups) {
        var b = saved.backups;
        openBackups({
          kind: b.kind, targetName: b.group ? b.group.targetName : null, targetPath: b.group ? b.group.targetPath : null,
          groupsPage: b.groupsPage, listPage: b.listPage, selected: b.selected
        });
      } else if (saved && saved.aboutOpen) {
        showAbout();
      } else if (saved && saved.configsOpen) {
        // Configs reopens too; its saved draft lives on the server, so the page reads it back from there.
        showConfigs();
      }
    }
    restoreReviewOrPendingApply();
    // M29: the floating Wiki comes back where this tab left it
    restoreWikiFloat();
    saveWorkspace();
    pollRestoreEdit(0);
  }).catch(function (error) {
    if (error && error.status === 401) gateT("gate.expired");
    else if (error && error.kind === "network") gateT("gate.unreachable", loadSession);
    else if (error && error.kind) gate(error.message, loadSession);
    else { console.error(error); gateT("gate.unreadable", loadSession); }
  });
}

// M15c.5: the draft came back from the journal after a proxy restart. It is an ordinary pending draft; say so, and that it
// still has to be reviewed. The server stops flagging it as soon as it is edited, so a reload later does not repeat this.
function announceDraftRestored() {
  var minutes = draftMinutesLeft();
  var name = str(state.draft && state.draft.name, "?");
  toast(minutes === null ? t("ui.draft.restoredNoTime", { name: name }) : t("ui.draft.restored", { name: name, minutes: minutes }), "warn");
}

function announceDraftSurvived() {
  var minutes = draftMinutesLeft();
  var name = str(state.draft && state.draft.name, "?");
  toast(minutes === null ? t("ui.draft.survivedNoTime", { name: name }) : t("ui.draft.survived", { name: name, minutes: minutes }), "info");
}

// M15c.7: after a reload the page rebuilds "waiting for the console" from the server instead of showing a stale Review. If
// this very session was already given a code for the open draft, the code is read back (never minted again): the page
// returns to waiting, and a console-confirmed apply is noticed by the heartbeat. Otherwise the saved Review reopens as before.
function restoreReviewOrPendingApply() {
  // the review panel already on screen follows the draft by itself (refreshDraftDiffPanel); only a closed or
  // freshly loaded page needs it reopened here
  var wantsReview = !!state.reviewOpen && !(state.draftDiffOpen && state.reviewMode === "review");
  if (!state.draft || !state.canEdit) { if (wantsReview && state.draft) review(); return; }
  var draftAtStart = state.draft;
  api("/api/draft/pending-apply").then(function (body) {
    if (state.draft !== draftAtStart || !state.session) return;
    if (!body || body.pending !== true || typeof body.code !== "string" || !/^[A-Za-z0-9]{4,64}$/.test(body.code)) {
      if (wantsReview) review();
      return;
    }
    state.awaitingConsoleApply = true;
    if (wantsReview) {
      state.reviewOpen = true;
      body.restored = true;
      renderConsoleConfirm(body);
      saveWorkspace();
    }
  }).catch(function () { if (wantsReview && state.draft === draftAtStart) review(); });
}

function gate(message, retry, title, key) {
  // Text typed a moment ago may not have been written yet; the gate must never be the reason it is lost.
  captureRecoveryNow();
  tabsStop();
  hideSessionClock();
  // M29: the floating Wiki needs a session; it is kept (stored) and comes back after signing in again
  closeWikiFloat({ quiet: true });
  syncWikiFloatToggle();
  hide("workspace");
  show("gate");
  navRenderBack();
  clearSessionClock();
  // M19d: the top bar's section breadcrumb (updateTopbarBreadcrumb) only makes sense while the workspace is shown.
  var topbarSection = document.getElementById("topbar-section");
  if (topbarSection) topbarSection.textContent = t("shell.brandSuffix");
  state.gateKey = key || null;
  state.gateMessage = message;
  state.gateRetry = retry || null;
  var heading = document.querySelector("#gate h1");
  if (heading) heading.textContent = title || t("gate.title");
  document.getElementById("gate-message").textContent = message;
  var actions = document.getElementById("gate-actions");
  if (actions) {
    actions.textContent = "";
    if (retry) actions.appendChild(el("button", { type: "button", class: "primary", text: t("gate.retry"), onclick: retry }));
  }
  mountReconnectForm(key);
  if (key === "gate.unreachable" && retry) scheduleGateRetry(retry);
  else cancelGateRetry();
  if (key !== "gate.unreachable" && key !== "gate.retryGaveUp") gateRetryAttempt = 0;
}

// A gate whose message is one of the shell's own texts, so a language switch can show it again in the new language.
function gateT(key, retry) {
  gate(t(key), retry, undefined, key);
}

// A small "leave" glyph (door with an arrow), drawn inline so it follows the text colour and needs no asset.
function signOutIcon() {
  var ns = "http://www.w3.org/2000/svg";
  var svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 16 16");
  svg.setAttribute("width", "16");
  svg.setAttribute("height", "16");
  svg.setAttribute("aria-hidden", "true");
  svg.setAttribute("class", "session-signout-icon");
  ["M6 2.5H3.5a1 1 0 0 0-1 1v9a1 1 0 0 0 1 1H6", "M10 5l3 3-3 3", "M13 8H6.5"].forEach(function (d) {
    var path = document.createElementNS(ns, "path");
    path.setAttribute("d", d);
    path.setAttribute("fill", "none");
    path.setAttribute("stroke", "currentColor");
    path.setAttribute("stroke-width", "1.5");
    path.setAttribute("stroke-linecap", "round");
    path.setAttribute("stroke-linejoin", "round");
    svg.appendChild(path);
  });
  return svg;
}

function renderSession() {
  var box = document.getElementById("session");
  box.textContent = "";
  var actor = state.actor || {};
  var label = actor.console ? t("session.console") : t("session.player", { id: String(actor.id || "").slice(0, 8) || "?" });
  // On a phone the text is hidden to save room; the title keeps it one touch away.
  var who = t("session.signedInAs", { who: label });
  box.setAttribute("title", who);
  box.setAttribute("role", "group");
  box.setAttribute("aria-label", who);
  var canEdit = state.permissions.indexOf("velocityconduit.editor.edit") >= 0;
  var initial = (label.replace(/^[^\p{L}\p{N}]+/u, "").charAt(0) || "?").toUpperCase();
  box.appendChild(el("span", { class: "session-avatar", "aria-hidden": "true", text: initial }));
  box.appendChild(el("span", { class: "session-identity" }, [
    el("span", { class: "session-name", text: label }),
    el("span", { class: "session-role " + (canEdit ? "ok" : "muted"), text: canEdit ? t("session.editor") : t("session.readOnly") })
  ]));
  var signOut = el("button", { type: "button", class: "link session-signout", title: t("session.signOut"), "aria-label": t("session.signOut"), onclick: logout });
  signOut.appendChild(signOutIcon());
  signOut.appendChild(el("span", { text: t("session.signOut") }));
  box.appendChild(signOut);
}

// Explorer actions are rendered in context beside the active folder and each YAML file.
function updateAddButton() {
  if (state.listBody) renderList(state.listBody);
}

function logout() {
  api("/api/session/logout", { method: "POST", body: {} }).then(function () {
    state.csrf = null;
    state.draftsByKind = { commands: null, triggers: null }; state.draft = null;
    state.session = null;
    state.enabledOverrides = Object.create(null);
    clearWorkspaceSnapshot();
    gateT("gate.signedOutNew");
  }).catch(function (error) {
    if (error && error.status === 401) {
      state.csrf = null;
      state.draftsByKind = { commands: null, triggers: null }; state.draft = null;
      state.session = null;
      clearWorkspaceSnapshot();
      gateT("gate.signedOut");
    }
    else toast(t("ui.logout.signOutFailed", { message: str(error && error.message) }), "error");
  });
}

// The Explorer is a tree of all YAML files, not a single paginated list. Load every definitions page
// before grouping entries by source file; otherwise anything beyond the first API page appears to have zero children.
function fetchAllDefinitionPages(path, firstBody) {
  var pageCount = Number(firstBody && firstBody.pages) || 1;
  var pageSize = Number(firstBody && firstBody.pageSize) || 0;
  if (pageCount <= 1 || pageSize <= 0 || !Array.isArray(firstBody.items)) return Promise.resolve(firstBody);

  var separator = path.indexOf("?") >= 0 ? "&" : "?";
  var requests = [];
  for (var page = 2; page <= pageCount; page++) {
    requests.push(api(path + separator + "page=" + page + "&pageSize=" + pageSize));
  }
  return Promise.all(requests).then(function (pages) {
    var complete = Object.assign({}, firstBody);
    var items = firstBody.items.slice();
    pages.forEach(function (body) {
      if (Array.isArray(body.items)) items = items.concat(body.items);
    });
    complete.items = items;
    complete.page = 1;
    complete.pageSize = items.length;
    complete.pages = 1;
    return complete;
  });
}

// Out-of-order guard: only the latest list/detail request may touch the DOM (fast typing, tab switches, double clicks).
function loadList() {
  var seq = ++state.listSeq;
  var list = document.getElementById("list");
  var query = state.query ? "?query=" + encodeURIComponent(state.query) : "";
  var listPath = "/api/" + state.kind + query;
  // Use a larger first page for ordinary servers and transparently fetch any remaining pages for large catalogs.
  var listRequest = listPath + (query ? "&" : "?") + "pageSize=200";
  if (!state.items.length && !state.files.length) {
    list.textContent = "";
    for (var i = 0; i < 5; i++) list.appendChild(el("li", { class: "skeleton row-skeleton", "aria-hidden": "true" }));
  }
  api(listRequest).then(function (body) {
    if (seq !== state.listSeq) return null;
    return fetchAllDefinitionPages(listPath, body);
  }).then(function (body) {
    if (seq !== state.listSeq || !body) return;
    var raw = Array.isArray(body.items) ? body.items : [];
    state.items = raw.filter(function (i) { return i && typeof i.name === "string" && i.name !== ""; });
    state.files = Array.isArray(body.files) ? body.files.filter(function (file) { return file && typeof file.name === "string" && typeof file.path === "string"; }) : [];
    state.skipped = raw.length - state.items.length;
    renderList(body);
    if (typeof state.restoreListScrollTop === "number") {
      list.scrollTop = state.restoreListScrollTop;
      state.restoreListScrollTop = null;
    }
    var restoringSelection = state.restoreSelection;
    if (restoringSelection) {
      state.restoreSelection = null;
      var resumeItem = null;
      for (var index = 0; index < state.items.length; index++) {
        if (state.items[index].name === restoringSelection) { resumeItem = state.items[index]; break; }
      }
      if (resumeItem) {
        select(resumeItem);
      } else {
        // Keep the open detail even when the currently filtered list does not include it.
        state.selected = restoringSelection;
        markSelected();
        saveWorkspace();
        loadDetail({ name: restoringSelection });
      }
    }
    if (state.revealSelection) { state.revealSelection = false; revealSelectedInList(); }
    if (!restoringSelection || !state.selected) restorePageScroll();
    if (state.restoringWorkspace) {
      state.restoringWorkspace = false;
      saveWorkspace();
    }
  }).catch(function (error) {
    if (seq !== state.listSeq) return;
    if (error.status === 401) { fail(error); return; }
    state.items = [];
    state.files = [];
    list.textContent = "";
    document.getElementById("count").textContent = "";
    if (!error.kind) console.error(error);
    list.appendChild(el("li", null, [errorBox((error.kind ? error.message : t("ui.loadList.listDataCouldNot")), loadList)]));
  });
}
