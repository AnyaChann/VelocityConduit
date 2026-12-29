"use strict";

// Staying signed in: the activity heartbeat, automatic retry when the server is unreachable, the session countdown, expiry warnings and the reconnect / sign-in forms.

// Keep the session and the server's listener alive while a signed-in person is actively using the SPA, including local form
// edits that have not generated an API mutation yet. The server still owns the deadline and independently closes the socket.
// It takes something that a person does: that sends one request, right then, unless one was sent shortly before. Nothing is
// sent later or by a timer, so the clock never goes back up while nobody does anything.
var HEARTBEAT_MS = 25_000;
var lastHumanActivityAt = 0;
var lastActivityPingAt = 0;
var activityTimer = null;
var pointerFrom = { x: 0, y: 0, at: 0 };

// A hand that rests on the mouse moves it by a pixel now and then: that is nobody who does something. The pointer has to go some
// way within a second.
function pointerWentFar(event) {
  var now = Date.now(), late = now - pointerFrom.at > 1000, far = Math.abs(event.clientX - pointerFrom.x) + Math.abs(event.clientY - pointerFrom.y) >= 8;
  if (late || far) pointerFrom = { x: event.clientX, y: event.clientY, at: now };
  return far && !late;
}

function noteHumanActivity(event) {
  if (event && (!event.isTrusted || event.type === "pointermove" && !pointerWentFar(event))) return;
  lastHumanActivityAt = Date.now();
  activityHeartbeat();
}

// What became of a code that waits for the console is always asked by that code. A draft that is gone says nothing: it may
// have run out, been discarded in another tab, or belong to the kind that is not on screen. Resolves to the code's status,
// or null when none waits (any more). saving: a new save follows at once, so an open draft needs no message.
function askConsoleCode(kind, saving) {
  var wait = state.consoleWaits[kind];
  if (!wait) return Promise.resolve(null);
  return api("/api/draft/apply-code/" + encodeURIComponent(wait.code)).then(function (answer) {
    if (state.consoleWaits[kind] !== wait) return null;
    settleConsoleCode(kind, answer, saving);
    return str(answer && answer.status, "waiting");
  });
}

function settleConsoleCode(kind, answer, saving) {
  var wait = state.consoleWaits[kind];
  var status = answer && answer.status;
  if (!wait || ["applied", "failed", "expired", "changed", "closed"].indexOf(status) < 0) return false;
  var held = state.draftsByKind[kind];
  var open = answer.drafts && answer.drafts[kind] || null;
  state.consoleWaits[kind] = null;
  // Only what was really saved needs no copy of the typed text any more.
  if (status === "applied" && held && held.name) clearRecoveryScope(definitionScope(kind, held.name));
  // an edit answered in the meantime is newer than this answer
  if (!open || !held || held.name !== open.name || held.revision < open.revision) state.draftsByKind[kind] = open;
  if (!open) state.enabledOverrides = Object.create(null);
  markDraftTabs();
  if (kind === state.kind && !open || state.consoleConfirmBody && state.consoleConfirmBody.code === wait.code) hideReview();
  if (kind === state.kind) {
    renderDraftPanel();
    if (!open || status === "applied") { loadList(); refreshDetail(); }
  }
  if (status === "applied") toast(t("ui.activityHeartbeat.consoleConfirmationSucceededYour"), "success");
  else if (!open && status !== "failed") toast(t("ui.consoleCode.closed"), "error");
  else if (saving && open) return true;
  else if (status === "failed") toast(t("ui.consoleCode.failed", { reason: serverMessage(answer, t("ui.apply.failed")) }), "error");
  else toast(t(status === "changed" ? "ui.consoleCode.changed" : "ui.consoleCode.expired"), "warn");
  return true;
}

function activityHeartbeat() {
  if (!state.session || !state.actor || document.visibilityState === "hidden") return;
  var now = Date.now();
  if (now - lastHumanActivityAt > 1000 || now - lastActivityPingAt < Math.min(HEARTBEAT_MS, sessionClock ? sessionClock.ttl / 4 : HEARTBEAT_MS)) return;
  lastActivityPingAt = now;
  // M15c.4: with a draft open, the same ping also keeps that draft alive. An idle or hidden tab never gets here.
  var ping = (state.draftsByKind.commands || state.draftsByKind.triggers) ? api("/api/draft/touch", { method: "POST", body: {} }) : api("/api/session");
  ping.then(function (body) {
    if (body.csrfToken) state.csrf = body.csrfToken;
    // Someone who returns from the console finds the page up to date: each waiting code is asked about.
    return Promise.all([askConsoleCode("commands"), askConsoleCode("triggers")]);
  }).catch(function (error) {
    if (error && error.status === 401) gateT("gate.expired");
    else if (error && error.kind === "network" && navigator.onLine !== false) gateT("gate.unreachable", loadSession);
  });
}

// While a code waits for the console somebody is at work there: the page asks what became of it, and the session goes on.
// That ends with the code, which runs out by itself. An answer that is lost is asked for again.
function askWaitingCodes() {
  if (!state.session || !(state.consoleWaits.commands || state.consoleWaits.triggers)) return;
  Promise.all([askConsoleCode("commands"), askConsoleCode("triggers")]).catch(function (error) {
    if (error && error.status === 401) gateT("gate.expired");
  });
}

function startActivityHeartbeat() {
  if (activityTimer === null) activityTimer = setInterval(askWaitingCodes, 3000);
}

function stopActivityHeartbeat() {
  if (activityTimer !== null) {
    clearInterval(activityTimer);
    activityTimer = null;
  }
}

function installActivityHeartbeat() {
  ["pointerdown", "pointermove", "click", "keydown", "input", "wheel", "touchstart"].forEach(function (eventName) {
    document.addEventListener(eventName, noteHumanActivity, { passive: true });
  });
  document.addEventListener("visibilitychange", function () {
    if (document.visibilityState === "hidden") {
      stopActivityHeartbeat();
    } else {
      // Whoever comes back does something, too: an immediate session/draft refresh when returning from the console.
      lastActivityPingAt = 0;
      startActivityHeartbeat();
      noteHumanActivity();
      resumeIfSignedInElsewhere();
    }
  });
  if (document.visibilityState !== "hidden") startActivityHeartbeat();
}

// ---- M15d.7: automatic retry when the server cannot be reached ---------------------------------------
// The gate for "unreachable" retries by itself with a growing pause, then gives up and offers the reconnect form (a restarted
// listener needs a new link). An attempt is the existing retry (loadSession): it resumes silently into the saved workspace,
// or answers 401 when the listener came back without its sessions, which opens the reconnect form.
var GATE_RETRY_DELAYS = [2000, 4000, 8000, 15000, 30000];
var GATE_RETRY_MAX = 12;
var gateRetryTimer = null;
var gateRetryTick = null;
var gateRetryAttempt = 0;

function gateRetryDelay(attempt) { return GATE_RETRY_DELAYS[Math.max(0, Math.min(attempt, GATE_RETRY_DELAYS.length - 1))]; }

function cancelGateRetry() {
  if (gateRetryTimer !== null) { clearTimeout(gateRetryTimer); gateRetryTimer = null; }
  if (gateRetryTick !== null) { clearInterval(gateRetryTick); gateRetryTick = null; }
  var note = document.getElementById("gate-retry-note");
  if (note) note.textContent = "";
}

function scheduleGateRetry(retry) {
  cancelGateRetry();
  if (gateRetryAttempt >= GATE_RETRY_MAX) {
    gateT("gate.retryGaveUp", function () { gateRetryAttempt = 0; retry(); });
    return;
  }
  var delay = gateRetryDelay(gateRetryAttempt);
  var due = nowMs() + delay;
  var note = document.getElementById("gate-retry-note");
  function paint() {
    if (!note) return;
    note.textContent = t("gate.retrying", { seconds: Math.max(0, Math.ceil((due - nowMs()) / 1000)), attempt: gateRetryAttempt + 1, max: GATE_RETRY_MAX });
  }
  function fire() {
    // Nothing is attempted while the tab is hidden; the next check comes a second later.
    if (document.visibilityState === "hidden") { gateRetryTimer = setTimeout(fire, 1000); return; }
    cancelGateRetry();
    gateRetryAttempt++;
    retry();
  }
  paint();
  gateRetryTick = setInterval(paint, 1000);
  gateRetryTimer = setTimeout(fire, delay);
}

// ---- M15d: expiry warning and reconnect form -----------------------------------------------------
// The server reports relative durations on GET /api/session (timing). Every authenticated API call renews both the
// browser session and the listener's idle clock, so the page derives the deadline from the time each request STARTED
// (never later than the server's renewal, so it can only warn early) and resynchronises on every /api/session answer.
// Nothing here changes a lifetime: a background tab still does not keep anything alive.
var SESSION_WARN_MS = 120000;
// Message keys are named as whole strings (not built from parts) so the key-coverage check can see every one.
var EXPIRY_KEYS = { session: "ui.expiry.session", listener: "ui.expiry.listener", limit: "ui.expiry.limit" };
var EXPIRY_LIVE_KEYS = { 120: "ui.expiry.live120", 60: "ui.expiry.live60", 30: "ui.expiry.live30" };
var sessionClock = null; // { ttl, idle, hardAt, sessionEnd, idleEnd } in nowMs() units
var sessionWarnTimer = null;
var sessionTickTimer = null;
var sessionAnnounced = 0;
var RECONNECT_GATES = { "gate.retryGaveUp": true, "gate.expired": true, "gate.signedOut": true, "gate.signedOutNew": true, "gate.invalidLink": true, "gate.malformed": true, "gate.tooMany": true, "gate.hint": true };

function nowMs() { return window.performance && typeof performance.now === "function" ? performance.now() : Date.now(); }

function timingNumber(value) { return typeof value === "number" && isFinite(value) && value >= 0 ? value : null; }

// M15c.4: how long the draft survives without activity, as the server last said (read-only; the server owns the deadline).
var draftClock = null; // { ms, at } in nowMs() units

function noteDraftRemaining(ms, startedAt) {
  var left = timingNumber(ms);
  draftClock = left === null ? null : { ms: left, at: startedAt };
}

// Whole minutes left (at least 1), or null when the server did not say. Rounded up so it never promises less than it says.
function draftMinutesLeft() {
  if (!draftClock || !state.draft) return null;
  var left = draftClock.ms - (nowMs() - draftClock.at);
  return left <= 0 ? null : Math.max(1, Math.ceil(left / 60000));
}

function noteSessionTiming(timing, startedAt) {
  noteDraftRemaining(timing && typeof timing === "object" ? timing.draftRemainingMs : null, startedAt);
  var ttl = timing && typeof timing === "object" ? timingNumber(timing.sessionTtlMs) : null;
  var idle = timing && typeof timing === "object" ? timingNumber(timing.idleTimeoutMs) : null;
  var hard = timing && typeof timing === "object" ? timingNumber(timing.hardRemainingMs) : null;
  // An older server sends no timing: the feature switches itself off and today's behaviour remains.
  if (ttl === null || idle === null || hard === null || ttl <= 0 || idle <= 0) { clearSessionClock(); return; }
  // The server says how long each deadline has left (that includes time added with "+"); an older server that does not is
  // taken to have just renewed both for their full window.
  var sessionLeft = timingNumber(timing.sessionRemainingMs);
  var idleLeft = timingNumber(timing.idleRemainingMs);
  sessionClock = {
    ttl: ttl, idle: idle, hardAt: startedAt + hard,
    sessionEnd: startedAt + (sessionLeft === null ? ttl : sessionLeft), idleEnd: startedAt + (idleLeft === null ? idle : idleLeft)
  };
  scheduleSessionWarning();
}

// Any other authenticated answer means the server renewed both windows, but renewal only ever raises a deadline: time added
// with "+" is kept, not cut back to the ordinary window.
function noteSessionRenewed(startedAt) {
  if (!sessionClock) return;
  sessionClock.sessionEnd = Math.max(sessionClock.sessionEnd, startedAt + sessionClock.ttl);
  sessionClock.idleEnd = Math.max(sessionClock.idleEnd, startedAt + sessionClock.idle);
  scheduleSessionWarning();
}

function noteAuthenticatedResponse(path, startedAt, body) {
  var route = String(path).split("?")[0];
  if (route.indexOf("/api/") !== 0 || route === "/api/health" || route === "/api/help" || route === "/api/session/redeem" || route === "/api/session/logout") return;
  if (route === "/api/overview/live") return; // M40a: the open page asks this by itself, so the server renews nothing for it
  if (route === "/api/session" || route === "/api/session/extend") noteSessionTiming(body && body.timing, startedAt);
  else {
    noteSessionRenewed(startedAt);
    if (route === "/api/draft/touch") noteDraftRemaining(body && body.draftRemainingMs, startedAt);
  }
  tabsSend("here"); // the clocks of the other tabs go on together with this one
}

// Tabs that share a sign-in tell each other how long it still lasts (workspace.js): what is done in one renews it for all of
// them. They know it by the moment of its limit, which is the same in each.
function sessionForTabs() {
  var deadline = sessionDeadline();
  return deadline ? { left: Math.round(deadline.endsAt - nowMs()), limit: Math.round(Date.now() + sessionClock.hardAt - nowMs()) } : {};
}
function noteSessionElsewhere(message) {
  var clock = sessionClock, left = timingNumber(message.left), limit = timingNumber(message.limit);
  if (!clock || left === null || limit === null || Math.abs(Date.now() + clock.hardAt - nowMs() - limit) > 3000) return;
  var ends = Math.min(nowMs() + left, clock.hardAt);
  if (ends < Math.min(clock.sessionEnd, clock.idleEnd) + 1000) return;
  clock.sessionEnd = Math.max(clock.sessionEnd, ends);
  clock.idleEnd = Math.max(clock.idleEnd, ends);
  scheduleSessionWarning();
}

// Nobody did anything until the time was over: the page says so by itself. Another tab may have gone on with the session, so
// the one request that renews nothing asks first. No answer at all means that the listener has closed, too.
var sessionOverAskedAt = null;
function sessionOver() {
  if (sessionOverAskedAt !== null && nowMs() - sessionOverAskedAt < 10000) return;
  sessionOverAskedAt = nowMs();
  rawApi("/api/overview/live").catch(function (error) {
    if (state.session && error && (error.status === 401 || error.kind === "network")) gateT("gate.expired");
  });
}

// When the session would end if nothing else happens, and what would end it.
function sessionDeadline() {
  var clock = sessionClock;
  if (!clock) return null;
  var softEnd = Math.min(clock.sessionEnd, clock.idleEnd);
  var binding = clock.hardAt <= softEnd ? "limit" : (clock.idleEnd < clock.sessionEnd ? "listener" : "session");
  return { endsAt: Math.min(softEnd, clock.hardAt), binding: binding };
}

function clearSessionClock() {
  sessionClock = sessionFullAt = null;
  if (sessionWarnTimer !== null) { clearTimeout(sessionWarnTimer); sessionWarnTimer = null; }
  hideSessionBanner();
  hideSessionClock();
}

function scheduleSessionWarning() {
  if (sessionWarnTimer !== null) { clearTimeout(sessionWarnTimer); sessionWarnTimer = null; }
  var deadline = sessionDeadline();
  if (!deadline || !state.session) { hideSessionBanner(); hideSessionClock(); return; }
  // The countdown beside the language picker is always there. Only the sign-in cap, which cannot be extended and needs the
  // sign-in form, still raises the banner (in the last two minutes).
  paintSessionClock();
  if (deadline.binding !== "limit") { hideSessionBanner(); return; }
  var remaining = deadline.endsAt - nowMs();
  if (remaining <= SESSION_WARN_MS) { showSessionBanner(); return; }
  hideSessionBanner();
  sessionWarnTimer = setTimeout(showSessionBanner, remaining - SESSION_WARN_MS);
}

// ---- M15d: the always-visible countdown -------------------------------------------------------------
// A small clock next to the language picker shows how long is left if nothing else happens (the earliest of the session,
// the listener and the sign-in cap). It turns amber in the last two minutes and red in the last half minute. Where staying
// signed in is possible it is a button that renews the session; at the sign-in cap it is only a display, and the banner
// above still offers to sign in again. Screen readers are told at 2 min, 1 min and 30 s, not every second.
var sessionClockTimer = null;

function hideSessionClock() {
  if (sessionClockTimer !== null) { clearInterval(sessionClockTimer); sessionClockTimer = null; }
  var host = document.getElementById("session-clock-host");
  if (!host) return;
  host.remove();
  setPower("ok"); drawTopWire(); // without its source the line has no other colour, and does not go around anything
}

function paintSessionClock() {
  var deadline = sessionDeadline();
  var tools = document.querySelector(".topbar-tools");
  if (!deadline || !state.session || !tools) { hideSessionClock(); return; }
  var host = document.getElementById("session-clock-host");
  var renewable = deadline.binding !== "limit";
  if (host && host.dataset.renewable !== String(renewable)) { host.remove(); host = null; }
  if (!host) {
    host = el("span", { id: "session-clock-host", class: "session-clock-host" });
    host.dataset.renewable = String(renewable);
    var face = el("span", { class: "session-clock-face" }, [el("span", { class: "session-clock-icon", "aria-hidden": "true" }), el("span", { class: "session-clock-time", id: "session-clock-time", "aria-hidden": "true" })]);
    face.firstChild.appendChild(explorerActionIcon("clock"));
    var control = el("span", { id: "session-clock", class: "session-clock", role: "img", "aria-label": renewable ? t("ui.expiry.clockLabel") : t("ui.expiry.clockLimit") }, [face]);
    host.appendChild(control);
    if (renewable) {
      // "+" renews the session: the same one authenticated request as before, now a button of its own beside the clock.
      var add = el("button", { type: "button", id: "session-clock-add", class: "session-clock-add", title: t("ui.expiry.clockAdd"), "aria-label": t("ui.expiry.clockStay"), onclick: staySignedIn });
      add.appendChild(explorerActionIcon("plus"));
      host.appendChild(add);
    }
    host.appendChild(el("span", { class: "offscreen", role: "status", "aria-live": "polite", id: "session-clock-live" }));
    var picker = tools.querySelector(".locale-picker");
    tools.insertBefore(host, picker || tools.firstChild); // the language stands beside the Wiki
    drawTopWire();
    sessionAnnounced = 0;
  }
  var remaining = deadline.endsAt - nowMs();
  var control2 = document.getElementById("session-clock");
  var face2 = document.getElementById("session-clock-time"), words = formatSessionTime(remaining);
  if (face2.textContent !== words) face2.textContent = words; // painted after every answer of the server, too
  var level = remaining <= 30000 ? "critical" : remaining <= SESSION_WARN_MS ? "warn" : "ok";
  control2.className = "session-clock " + level;
  control2.title = t(EXPIRY_KEYS[deadline.binding], { time: formatSessionTime(remaining) });
  // One pill: the clock and, where time can be added, the + inside it. The level colours the whole pill.
  host.className = "session-clock-host " + level;
  setPower(level); // the line of the page follows, from the clock on
  var addButton = document.getElementById("session-clock-add");
  if (addButton) addButton.className = "session-clock-add";
  if (remaining > SESSION_WARN_MS) {
    sessionAnnounced = 0;
  } else if (renewable) {
    var step = remaining <= 30000 ? 30 : remaining <= 60000 ? 60 : 120;
    if (step !== sessionAnnounced) {
      sessionAnnounced = step;
      document.getElementById("session-clock-live").textContent = t(EXPIRY_LIVE_KEYS[step]);
    }
  }
  if (sessionClockTimer === null) {
    sessionClockTimer = setInterval(function () { if (document.visibilityState !== "hidden") paintSessionClock(); }, 1000);
  }
  if (remaining < -1500) sessionOver(); // the clock is a little ahead of the server's
}

function formatSessionTime(ms) {
  var seconds = Math.max(0, Math.ceil(ms / 1000));
  var minutes = Math.floor(seconds / 60);
  var rest = seconds % 60;
  return minutes + ":" + (rest < 10 ? "0" : "") + rest;
}

function hideSessionBanner() {
  if (sessionTickTimer !== null) { clearInterval(sessionTickTimer); sessionTickTimer = null; }
  sessionAnnounced = 0;
  var host = document.getElementById("session-banner");
  if (!host || host.classList.contains("hidden")) return; // asked after every answer of the server
  host.classList.add("hidden"); host.textContent = "";
  syncBannerOffset();
}

function showSessionBanner() {
  var host = document.getElementById("session-banner");
  var deadline = sessionDeadline();
  if (!host || !deadline || !state.session) return;
  host.textContent = "";
  host.classList.remove("hidden");
    var timeNode = el("span", { class: "session-banner-time", "aria-hidden": "true" });
  var textNode = el("span", { class: "session-banner-text" });
  var live = el("span", { class: "offscreen", role: "status", "aria-live": "polite", id: "session-banner-live" });
  var row = el("div", { class: "session-banner-row" }, [textNode, live]);
  var slot = el("div", { class: "session-banner-slot" });
  function paint() {
    var current = sessionDeadline();
    if (!current) { hideSessionBanner(); return; }
    var remaining = current.endsAt - nowMs();
    if (remaining > SESSION_WARN_MS) { scheduleSessionWarning(); return; }
    timeNode.textContent = formatSessionTime(remaining);
    textNode.textContent = t(EXPIRY_KEYS[current.binding], { time: formatSessionTime(remaining) });
    // The live region is updated only at 2 min, 1 min and 30 s so a screen reader is not read a number every second.
    var step = remaining <= 30000 ? 30 : remaining <= 60000 ? 60 : 120;
    if (step !== sessionAnnounced && (step === 120 || remaining <= step * 1000)) {
      sessionAnnounced = step;
      live.textContent = t(EXPIRY_LIVE_KEYS[step]);
    }
  }
  if (deadline.binding === "limit") {
    row.appendChild(el("button", { type: "button", text: t("ui.expiry.signInAgain"), onclick: function () {
      slot.textContent = "";
      slot.appendChild(buildReconnectForm());
      var input = slot.querySelector("input");
      if (input) input.focus();
    } }));
  }
  host.appendChild(row);
  host.appendChild(slot);
  paint();
  if (sessionTickTimer !== null) clearInterval(sessionTickTimer);
  sessionTickTimer = setInterval(function () { if (document.visibilityState !== "hidden") paint(); }, 1000);
  syncBannerOffset();
}

// "+": asks the server to add 15 minutes to the session and to the listener's idle shutdown (one hour ahead at most, never
// past the sign-in cap). The answer carries the new timing, so the countdown jumps up by what was really added. Each press sends
// a light along the line as well (surge.js), so it may be pressed as fast as one likes: one request goes at a time, what has been
// pressed meanwhile follows it, and when there is no more to add nothing is asked for a while. The server counts these requests
// together with those that save, and somebody who has played with this must still be able to do that.
var SESSION_FULL_MS = 20000;
var sessionAdding = null; // { more: how often it has been pressed since the last request, done }
var sessionFullAt = null; // when an answer said that there is no more to add

function staySignedIn() {
  surgeLine();
  if (sessionAdding) { sessionAdding.more++; return sessionAdding.done; }
  if (sessionFullAt !== null && nowMs() - sessionFullAt < SESSION_FULL_MS) { saySessionAdded(0); return Promise.resolve(); }
  var adding = sessionAdding = { more: 0, done: null };
  function ask() {
    return api("/api/session/extend", { method: "POST", body: {} }).then(function (body) {
      var added = typeof body.addedMs === "number" ? body.addedMs : 0;
      if (body.csrfToken) state.csrf = body.csrfToken;
      sessionFullAt = added < 14.5 * 60000 ? nowMs() : null;
      scheduleSessionWarning();
      saySessionAdded(added);
      if (adding.more && sessionFullAt === null) { adding.more--; return ask(); }
    });
  }
  adding.done = ask().then(function () {
    if (state.draft) api("/api/draft/touch", { method: "POST", body: {} }).catch(function () {});
  }, function (error) {
    if (error && error.status === 401) { gateT("gate.expired"); return; }
    clearToasts("session-added");
    toast(error && error.status === 429 ? t("ui.expiry.tooFast") : t("ui.expiry.unreachable"), "error", null, "session-added");
  }).then(function () { sessionAdding = null; });
  return adding.done;
}

// One message at a time, however often it is pressed. A few seconds that were still missing to the limit are nothing added.
function saySessionAdded(added) {
  var deadline = sessionDeadline(), minutes = Math.round(added / 60000), time = deadline ? formatSessionTime(deadline.endsAt - nowMs()) : "";
  if (minutes <= 0 && document.querySelector('#toasts [data-toast-group="session-full"]:not(.leaving)')) return;
  clearToasts("session-full"); clearToasts("session-added");
  toast(minutes > 0 ? t("ui.expiry.added", { minutes: minutes, time: time }) : t("ui.expiry.atMaximum", { time: time }), "info", null, minutes > 0 ? "session-added" : "session-full");
}

// What a person may paste to sign in again: the whole printed link, "#pair=<token>", or the bare token. Only the token is
// used, and it is always sent to THIS origin, whatever host the pasted link names. The server decides validity.
function parsePairingInput(text) {
  if (typeof text !== "string") return null;
  var value = text.trim();
  if (!value || value.length > 2048) return null;
  var embedded = /(?:^|[#&?\s])pair=([A-Za-z0-9_-]{8,128})(?![A-Za-z0-9_-])/.exec(value);
  if (embedded) return embedded[1];
  var bare = value.replace(/^[\s"'<(\[]+|[\s"'>)\].,;]+$/g, "");
  return /^[A-Za-z0-9_-]{8,128}$/.test(bare) ? bare : null;
}

// M15d.6: the short sign-in code `weditor code` prints (XXXX-XXXX, 30 symbols, no 0 O 1 I L U). Spaces and hyphens are
// ignored and case does not matter. Returns the 8 normalised symbols, or null when the input is anything else.
var SHORT_CODE_SYMBOLS = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
function parseShortCode(text) {
  if (typeof text !== "string" || text.length > 40) return null;
  var value = text.replace(/[\s-]+/g, "").toUpperCase();
  if (value.length !== 8) return null;
  for (var i = 0; i < value.length; i++) if (SHORT_CODE_SYMBOLS.indexOf(value.charAt(i)) < 0) return null;
  return value;
}

// What the sign-in field accepted: a link or token (kind "token") or a short code (kind "code"), or null. A link is
// recognised first; a real token is 43 characters, so an 8-symbol input is never mistaken for one.
function parseSignIn(text) {
  var embedded = typeof text === "string" && /(?:^|[#&?\s])pair=/.test(text);
  if (!embedded) {
    var code = parseShortCode(text);
    if (code) return { kind: "code", value: code };
  }
  var token = parsePairingInput(text);
  return token ? { kind: "token", value: token } : null;
}

function reconnectErrorText(error) {
  if (error && error.kind === "network") return error.message;
  if (error && error.status === 400 && error.message === "unexpected Host header") return t("gate.badHost");
  if (error && error.status === 429) return t("gate.tooMany");
  return t("gate.invalidLink");
}

// The command to run, a Copy button and a field for the new link. Used by the gate and by the "limit" banner.
function buildReconnectForm() {
  var command = "/velocityconduit weditor";
  var input = el("input", { type: "text", id: "reconnect-input", autocomplete: "off", autocapitalize: "off", spellcheck: "false", inputmode: "url", "aria-describedby": "reconnect-error" });
  var submit = el("button", { type: "button", class: "primary", text: t("gate.reconnect.continue") });
  var error = el("p", { class: "reconnect-error", id: "reconnect-error", role: "alert" });
  var busy = false;
  function setBusy(on) {
    busy = on;
    input.disabled = on;
    submit.disabled = on;
  }
  function go() {
    if (busy) return;
    var entered = parseSignIn(input.value);
    error.textContent = "";
    if (!entered) { error.textContent = t("gate.reconnect.invalidInput"); input.focus(); return; }
    // The token or code is single-use and secret: take it out of the field before the request, not after.
    input.value = "";
    setBusy(true);
    error.textContent = t("gate.reconnect.working");
    redeemToken(entered.value, entered.kind).then(function () {
      toast(t("gate.reconnect.success"), "success");
      return loadSession();
    }).catch(function (failure) {
      setBusy(false);
      error.textContent = reconnectErrorText(failure);
      input.focus();
    });
  }
  submit.addEventListener("click", go);
  input.addEventListener("keydown", function (event) { if (event.key === "Enter") { event.preventDefault(); go(); } });
  input.addEventListener("paste", function () {
    // A paste that parses cleanly signs in at once; anything else waits for Continue so it can be corrected.
    setTimeout(function () { if (!busy && parseSignIn(input.value)) go(); }, 0);
  });
  return el("div", { class: "reconnect" }, [
    el("span", { class: "muted small", text: t("gate.reconnect.command") }),
    el("div", { class: "reconnect-command" }, [
      el("code", { text: command }),
      withIcon(el("button", { type: "button", text: t("gate.reconnect.copy"), onclick: function () { copyText(command); } }), "copy"),
      copyWithoutSlashButton(command, "copy-bare")
    ]),
    el("label", { for: "reconnect-input", text: t("gate.reconnect.pasteLabel") }),
    el("div", { class: "reconnect-paste" }, [input, submit]),
    error,
    el("p", { class: "reconnect-tip muted small", text: t("gate.reconnect.tip") })
  ]);
}

function mountReconnectForm(key) {
  var host = document.getElementById("gate-reconnect");
  if (!host) return;
  host.textContent = "";
  if (key && RECONNECT_GATES[key]) host.appendChild(buildReconnectForm());
}

// The shared cookie means a link opened in another tab signs this tab in too. While a reconnect gate is showing, one
// GET /api/session on focus tells whether that happened. No timer; a 401 changes nothing.
var resumeChecking = false;
function resumeIfSignedInElsewhere() {
  if (state.session || resumeChecking || !state.gateKey || !RECONNECT_GATES[state.gateKey]) return;
  var gateNode = document.getElementById("gate");
  if (!gateNode || gateNode.classList.contains("hidden")) return;
  resumeChecking = true;
  rawApi("/api/session").then(function () {
    resumeChecking = false;
    return loadSession();
  }, function () { resumeChecking = false; });
}
