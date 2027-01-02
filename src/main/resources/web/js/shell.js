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
    bringOutPartOf(target); // an error is never out of sight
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
  if (window.syncDockLift) syncDockLift(); // above every button at the bottom edge (the public Wiki has none)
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
  if (context.area) parts.push(areaLabel(context.area));
  if (context.field) parts.push(fieldLabel(context.field));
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
  setTimeout(function () { if (!growing) growEnd(); }, GROW_PATIENCE); // only the name is seen until the session is known, but not for longer than that
  if (!match) { loadSession(); return; }
  var token;
  try { token = decodeURIComponent(match[1]); }
  catch (e) { gateT("gate.malformed"); return; }
  growSeed();
  redeem(token);
}

// POSTs a pairing token and keeps the CSRF token; the caller decides what to do next and how to show a failure.
function redeemToken(token, kind) {
  var payload = kind === "code" ? { shortCode: token } : { pairingToken: token };
  return api("/api/session/redeem", { method: "POST", body: payload }).then(function (body) {
    state.csrf = body.csrfToken;
    state.signedInNow = true;
    var place = /(?:^|[#&])(vc-workspace=[^&]+)/.exec(location.hash || ""); // a link may say what to open
    if (history.replaceState) history.replaceState(null, "", location.pathname + (place ? "#" + place[1] : ""));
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
    // somebody else signed in here: the dialogs that were put away are not theirs
    if (state.actor && body.actor && state.actor.id !== body.actor.id) cancelAllDialogs();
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
    lastActivityPingAt = Date.now(); // the session has just been renewed
    state.consoleWaits = { commands: null, triggers: null };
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
      (saved.openFiles || []).forEach(function (key) { state.collapsedFiles[key] = false; });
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
        cancelAllDialogs(); // this view opens its saved version again itself
        openBackups({
          kind: b.kind, targetName: b.group ? b.group.targetName : null, targetPath: b.group ? b.group.targetPath : null,
          groupsPage: b.groupsPage, listPage: b.listPage, selected: b.selected
        });
      } else if (saved && saved.aboutOpen) {
        showAbout();
      } else if (!saved || saved.overviewOpen) {
        // the first screen, unless a link or the last visit in this tab names another
        showOverview();
      } else if (saved && saved.configsOpen) {
        // Configs reopens too; its saved draft lives on the server, so the page reads it back from there.
        showConfigs();
      }
    }
    restoreReviewOrPendingApply();
    // M29: the floating Wiki comes back where this tab left it
    restoreWikiFloat();
    bringDialogsBack();
    saveWorkspace();
    pollRestoreEdit(0);
    if (state.signedInNow) growPage(); else growEnd();
    state.signedInNow = false;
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
    waitForConsoleCode(body);
    if (wantsReview) {
      state.reviewOpen = true;
      body.restored = true;
      renderConsoleConfirm(body);
      saveWorkspace();
    }
  }).catch(function () { if (wantsReview && state.draft === draftAtStart) review(); });
}

function gate(message, retry, title, key) {
  growEnd();
  // Text typed a moment ago may not have been written yet; the gate must never be the reason it is lost.
  captureRecoveryNow();
  // From here on nobody is signed in on this page: it sends no more pings (their answer would clear a link being typed),
  // the top bar names nobody, and an open dialog makes room for the sign-in form.
  state.csrf = null;
  state.session = null;
  closeSessionPanel(false);
  document.getElementById("session").textContent = "";
  closeOpenList();
  putDialogsAway();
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

// ---- The account button (M36e) ------------------------------------------------------------------------------
// The name at the top right opens a panel with who is signed in, what they may do, how this page reaches the proxy, how
// long the session lasts, and Sign out. It only shows GET /api/session and the session clock: nothing in it is a setting,
// which is why it left the Configs tab.
var sessionPanelTimer = null;

function sessionIdentity() {
  var actor = state.actor || {};
  var name = actor.console ? t("session.console") : t("session.player", { id: String(actor.id || "").slice(0, 8) || "?" });
  var canEdit = state.permissions.indexOf("velocityconduit.editor.edit") >= 0;
  return {
    console: !!actor.console, id: String(actor.id || "?"), name: name, canEdit: canEdit,
    role: canEdit ? t("session.editor") : t("session.readOnly"),
    initial: (name.replace(/^[^\p{L}\p{N}]+/u, "").charAt(0) || "?").toUpperCase()
  };
}

// "7 hours 45 minutes"
function sessionSpan(ms) {
  var minutes = Math.max(0, Math.round(ms / 60000)), hours = Math.floor(minutes / 60);
  var parts = [];
  if (hours) parts.push(tn("ui.count.hour", hours));
  if (minutes % 60 || !hours) parts.push(tn("ui.count.minute", minutes % 60));
  return parts.join(" ");
}

// [label, value] for each line of the panel; a server that does not send a fact has no line for it.
function sessionFacts() {
  var facts = [];
  var body = state.session || {};
  var names = { "velocityconduit.editor": t("session.panel.perm.browse"), "velocityconduit.editor.edit": t("session.panel.perm.edit"),
    "velocityconduit.editor.privileged": t("session.panel.perm.privileged") };
  // The server sends a set, in any order: the known ones come in this one, then what this page has no word for.
  var held = Object.keys(names).filter(function (node) { return state.permissions.indexOf(node) >= 0; }).map(function (node) { return names[node]; })
    .concat(state.permissions.filter(function (node) { return !names[node]; }));
  facts.push([t("session.panel.permissions"), held.length ? held.join(", ") : t("configs.none")]);
  var connection = body.connection || {};
  if (connection.via) {
    var address = { address: connection.address || "" };
    facts.push([t("session.panel.connection"), connection.via === "relay" ? t("session.panel.viaRelay", address) : t("session.panel.viaLocal", address)]);
  }
  var timing = body.timing || {};
  // Wall-clock times (Date.now) here; the session clock's deadline below is on nowMs(), and the two never mix.
  var received = state.sessionReceivedAt || Date.now();
  if (typeof timing.signedInAgoMs === "number") {
    var at = received - timing.signedInAgoMs;
    var clock;
    try { clock = new Date(at).toLocaleTimeString(dateLocale(), { hour: "numeric", minute: "2-digit" }); } catch (e) { clock = ""; }
    var ago = Date.now() - at;
    facts.push([t("session.panel.signedIn"), ago < 60000 ? t("session.panel.signedInNow", { time: clock }) : t("session.panel.signedInAt", { time: clock, ago: sessionSpan(ago) })]);
  }
  var deadline = sessionDeadline();
  if (deadline) facts.push([t("session.panel.ends"), t("session.panel.endsValue", { time: sessionSpan(deadline.endsAt - nowMs()) })]);
  if (typeof timing.maxLifetimeMs === "number" && typeof timing.hardRemainingMs === "number") {
    var hardLeft = timing.hardRemainingMs - (Date.now() - received);
    facts.push([t("session.panel.limit"), t("session.panel.limitValue", { hours: Math.round(timing.maxLifetimeMs / 3600000), time: sessionSpan(hardLeft) })]);
  }
  return facts;
}

// The times go on while the panel is open. Only a value that changed is written, so text being selected in it stays.
function renderSessionFacts() {
  var list = document.getElementById("session-panel-facts");
  if (!list) return;
  var facts = sessionFacts();
  var values = list.querySelectorAll("dd");
  if (values.length !== facts.length) {
    list.textContent = "";
    facts.forEach(function (fact) {
      list.appendChild(el("dt", { text: fact[0] }));
      list.appendChild(el("dd", { text: fact[1] }));
    });
    return;
  }
  facts.forEach(function (fact, index) { if (values[index].textContent !== fact[1]) values[index].textContent = fact[1]; });
}

function sessionPanelOutside(event) {
  if (!document.getElementById("session").contains(event.target)) closeSessionPanel(false);
}

function openSessionPanel() {
  var panel = document.getElementById("session-panel");
  if (!panel || !panel.hidden) return;
  renderSessionFacts();
  var about = document.getElementById("session-about");
  if (about) { if (state.aboutOpen) about.setAttribute("aria-current", "page"); else about.removeAttribute("aria-current"); }
  panel.hidden = false;
  document.getElementById("session-account").setAttribute("aria-expanded", "true");
  document.addEventListener("mousedown", sessionPanelOutside, true);
  sessionPanelTimer = setInterval(renderSessionFacts, 5000);
  panel.focus({ preventScroll: true });
}

function closeSessionPanel(refocus) {
  if (sessionPanelTimer !== null) { clearInterval(sessionPanelTimer); sessionPanelTimer = null; }
  document.removeEventListener("mousedown", sessionPanelOutside, true);
  var panel = document.getElementById("session-panel");
  if (!panel || panel.hidden) return;
  panel.hidden = true;
  var button = document.getElementById("session-account");
  button.setAttribute("aria-expanded", "false");
  if (refocus) button.focus();
}

function sessionPanel(who) {
  var extend = withIcon(el("button", { type: "button", id: "session-extend", class: "link btn-sm", text: t("session.panel.extend"), onclick: function () {
    staySignedIn().then(renderSessionFacts);
  } }), "clock");
  // at the sign-in cap there is nothing to extend: the clock has no + then, and neither has the panel
  var deadline = sessionDeadline();
  extend.hidden = !deadline || deadline.binding === "limit";
  var signOut = withIcon(el("button", { type: "button", id: "session-signout", class: "link btn-sm", text: t("session.signOut"), onclick: logout }), "signOut");
  // on a phone the bottom bar has no room for About, so it is here (style.css shows it only there)
  var about = withIcon(el("button", { type: "button", id: "session-about", class: "link", text: t("nav.about"), onclick: function () {
    closeSessionPanel(false);
    ++state.navigationSeq;
    showAbout();
  } }), "info");
  return el("div", { id: "session-panel", class: "session-panel", role: "dialog", "aria-label": t("session.panel.title"), tabindex: "-1", hidden: true }, [
    el("div", { class: "session-panel-head" }, [
      el("span", { class: "session-avatar", "aria-hidden": "true", text: who.initial }),
      el("div", { class: "session-panel-who" }, [
        el("strong", { text: who.console ? t("session.panel.console") : t("session.panel.player") }),
        el("span", { class: "session-panel-id" + (who.console ? "" : " mono"), text: who.console ? t("session.panel.consoleHint") : who.id })
      ])
    ]),
    el("dl", { id: "session-panel-facts", class: "session-panel-facts" }),
    el("div", { class: "session-panel-nav" }, [about]),
    el("div", { class: "session-panel-actions" }, [extend, signOut])
  ]);
}

function renderSession() {
  var box = document.getElementById("session");
  var open = document.getElementById("session-panel");
  var wasOpen = !!open && !open.hidden;
  var focused = box.contains(document.activeElement) ? document.activeElement.id : null;
  closeSessionPanel(false);
  box.textContent = "";
  var who = sessionIdentity();
  // On a phone the name is hidden to save room; the label still says who is signed in.
  var label = t("session.signedInAs", { who: who.name, role: who.role });
  var chevron = el("span", { class: "session-chevron", "aria-hidden": "true" }, [explorerActionIcon("chevron")]);
  var button = el("button", {
    type: "button", id: "session-account", class: "session-account", title: label, "aria-label": label,
    "aria-haspopup": "dialog", "aria-expanded": "false", "aria-controls": "session-panel",
    onclick: function () { if (document.getElementById("session-panel").hidden) openSessionPanel(); else closeSessionPanel(true); }
  }, [
    el("span", { class: "session-avatar", "aria-hidden": "true", text: who.initial }),
    el("span", { class: "session-identity" }, [
      el("span", { class: "session-name", text: who.name }),
      el("span", { class: "session-role " + (who.canEdit ? "ok" : "muted"), text: who.role })
    ]),
    chevron
  ]);
  var panel = sessionPanel(who);
  [button, panel].forEach(function (node) {
    node.addEventListener("keydown", function (event) {
      if (event.key !== "Escape" || panel.hidden) return;
      event.preventDefault();
      event.stopPropagation();
      closeSessionPanel(true);
    });
    // Tab past the last button leaves the panel, so it closes behind the focus
    node.addEventListener("focusout", function (event) { if (event.relatedTarget && !box.contains(event.relatedTarget)) closeSessionPanel(false); });
  });
  box.appendChild(button);
  box.appendChild(panel);
  if (wasOpen) openSessionPanel();
  var again = focused ? document.getElementById(focused) : null;
  if (again) again.focus({ preventScroll: true });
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
  var types = state.query ? typeIdsMatching(state.query) : [];
  var query = state.query
    ? "?query=" + encodeURIComponent(state.query) + (types.length ? "&types=" + encodeURIComponent(types.join(",")) : "")
    : "";
  var listPath = "/api/" + state.kind + query;
  // Use a larger first page for ordinary servers and transparently fetch any remaining pages for large catalogs.
  var listRequest = listPath + (query ? "&" : "?") + "pageSize=200";
  if (!state.items.length && !state.files.length) {
    var line = clearList(list);
    for (var i = 0; i < 5; i++) list.insertBefore(el("li", { class: "skeleton row-skeleton", "aria-hidden": "true" }), line);
    drawListWire(); // nothing hangs from the line until the rows have come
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
    state.fresh = body.fresh === true;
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
        if (listIsLong()) revealSelectedInList(); // its file is closed in such a list
      } else {
        // Keep the open detail even when the currently filtered list does not include it.
        state.selected = restoringSelection;
        markSelected();
        saveWorkspace();
        loadDetail({ name: restoringSelection });
      }
    }
    if (state.revealSelection) { state.revealSelection = false; revealSelectedInList(); }
    if (state.revealName) { revealInList(state.revealName); state.revealName = null; }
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
    var line = clearList(list);
    document.getElementById("count").textContent = "";
    if (!error.kind) console.error(error);
    list.insertBefore(el("li", null, [errorBox((error.kind ? error.message : t("ui.loadList.listDataCouldNot")), loadList)]), line);
    drawListWire();
  });
}
