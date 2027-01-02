"use strict";

// Recent runs beside a trigger (M20b).

// ---- M20b: Recent runs ----
// What the trigger runtime decided about one trigger lately (GET /api/history): ran, skipped and why, an action failed,
// its chain stopped. Fetched when the section is opened and by Refresh, never on a timer and never while it is closed.
// M30: a player's name opens that player's runs across every trigger (GET /api/history?player=, the twin of
// /velocityconduit history player), and with the edit permission their counters of this trigger can be cleared
// (POST /api/triggers/{name}/reset, the twin of /velocityconduit state reset).
var historySeq = 0;

var historyOnly = { of: null, outcome: "" }; // the one outcome that is chosen, and of whom
var HISTORY_RINGS = { ran: "ok", skipped: "warn", failed: "fail", stopped: "fail" };
var HISTORY_PART = 50, HISTORY_MOST = 1000; // as in HistoryRoutes

function historyFold(name) {
  var body = el("div", { id: "history-body", class: "history-body ln-tab", "aria-live": "polite" });
  var fold = el("details", { id: "history-fold", class: "stage-details history-fold" }, [
    el("summary", { text: t("ui.history.title") }),
    body
  ]);
  fold.open = !!(state.openFolds && state.openFolds["history-fold"]);
  fold.addEventListener("toggle", function () {
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds["history-fold"] = fold.open;
    if (fold.open) loadHistory(name, body);
  });
  if (fold.open) loadHistory(name, body);
  return fold;
}

function loadHistory(name, body, limit) {
  askHistory("trigger", name, body, limit, function (resp) { renderHistory(name, body, resp); }, null);
}

// ---- M30: one player's runs across every trigger ----
function loadPlayerHistory(name, body, player, limit) {
  askHistory("player", player, body, limit, function (resp) { renderPlayerHistory(name, body, player, resp); }, historyBackButton(name, body));
}

// of: "trigger" or "player"; the answer is for the time that is chosen on every page (plenty.js), and for one outcome if one is
function askHistory(of, who, body, limit, draw, back) {
  var key = of + " " + who, url, seq;
  if (historyOnly.of !== key) historyOnly = { of: key, outcome: "" };
  url = "/api/history?" + of + "=" + encodeURIComponent(who) + "&span=" + spanNow + (historyOnly.outcome ? "&outcome=" + historyOnly.outcome : "") + (limit ? "&limit=" + limit : "");
  // not twice at once: opening the section and its own toggle event both ask
  if (body.getAttribute("data-loading") === url) return;
  seq = ++historySeq;
  body.setAttribute("data-loading", url);
  if (!body.firstChild) body.appendChild(el("p", { class: "muted small", text: t("ui.history.loading") }));
  api(url).then(function (resp) {
    if (seq !== historySeq || !body.isConnected) return;
    var focus = body.contains(document.activeElement) && document.activeElement.id, page = window.scrollY;
    body.textContent = "";
    draw(resp || {});
    if (limit) window.scrollTo(0, page);
    focus = focus && document.getElementById(focus);
    if (focus) focus.focus({ preventScroll: true });
    drawTabLanes();
  }, function () {
    if (seq !== historySeq || !body.isConnected) return;
    body.textContent = "";
    body.appendChild(el("p", { class: "error small", text: t("ui.history.couldNotLoad") }));
    body.appendChild(back || laneTool("refresh", t("ui.history.refresh"), function () { loadHistory(who, body); }, { id: "history-refresh" }));
  }).then(function () { if (seq === historySeq) body.removeAttribute("data-loading"); });
}

// The first stop: now, how many of each outcome there were in that time (a press leaves only those), and how far back
function historyHead(ring, first, resp, again) {
  var counts = resp.counts || {};
  var kinds = Object.keys(HISTORY_RINGS).filter(function (kind) { return Number(counts[kind]) > 0 || historyOnly.outcome === kind; }).map(function (kind) {
    return el("button", { type: "button", id: "history-only-" + kind, class: "ln-pick history-pick is-" + HISTORY_RINGS[kind], "aria-pressed": String(historyOnly.outcome === kind), onclick: function () {
      historyOnly.outcome = historyOnly.outcome === kind ? "" : kind; again();
    } }, [el("i", { "aria-hidden": "true" }), el("span", { text: historyOutcomeWord(kind) }), el("b", { text: formatNumber(Number(counts[kind]) || 0) })]);
  });
  return laneStop(ring, [first, el("div", { class: "ln-picks", role: "group", "aria-label": t("ui.history.only") }, kinds), spanPick(again), laneTool("refresh", t("ui.history.refresh"), function () { again(); }, { id: "history-refresh" })],
    null, { class: "history-head" });
}

// Its runs, one stop each, the newest on top, and between two days the day
function historyStops(resp, onPlayer, withTrigger, more) {
  var entries = Array.isArray(resp.entries) ? resp.entries : [], day = new Date().toDateString(), stops = [], total = Number(resp.total) || 0;
  entries.forEach(function (entry) {
    var at = Number(entry.last) || 0, on = new Date(at).toDateString();
    if (on !== day) stops.push(laneStop(knot("plain", "s"), [el("span", { class: "history-day", text: formatDayLabel(at) })], null, { class: "history-dayrow", "data-goes": "" }));
    day = on;
    stops.push(historyRow(entry, onPlayer, withTrigger));
  });
  if (total > entries.length && entries.length < HISTORY_MOST) {
    stops.push(laneStop(knot("plain"), [el("button", { type: "button", id: "history-older", class: "ln-more", text: t("ui.history.older", { count: Math.min(HISTORY_PART, total - entries.length) }), onclick: function () { more(Math.min(HISTORY_MOST, entries.length + HISTORY_PART)); } }),
      el("span", { class: "ln-side", text: t("ui.history.shown", { shown: entries.length, total: total }) })]));
  }
  if (entries.length) stops.push(laneStop(knot("plain", "s"), [el("span", { class: "ln-side", text: t("ui.history.kept", { capacity: Number(resp.capacity) || 0 }) })], null, { class: "history-last" }));
  return stops;
}
function historyNothing(words, more) {
  return laneStop(knot("plain"), [el("div", {}, [el("p", { class: "history-empty", text: words }), more ? el("p", { class: "ln-side", text: more }) : null])]);
}

function renderHistory(name, body, resp) {
  var stops = [historyHead(knot("end"), el("span", { class: "history-now", text: t("ui.history.now") }), resp, function () { loadHistory(name, body); })];
  if (resp.available === false) stops.push(historyNothing(t("ui.history.unavailable")));
  else if (!resp.entries || !resp.entries.length) {
    stops.push(historyNothing(t("ui.history.empty", { since: historyTime(resp.since) }), resp.loaded
      ? t("ui.history.listens", { events: typeNames(Array.isArray(resp.events) ? resp.events : []) })
      : t("ui.history.notLoaded")));
  }
  body.appendChild(lane("through", stops.concat(historyStops(resp, function (player) { loadPlayerHistory(name, body, player); }, false, function (limit) { loadHistory(name, body, limit); }))));
}

function historyBackButton(name, body) {
  return withIcon(el("button", { type: "button", class: "link page-tool history-back", text: t("ui.history.player.back", { trigger: name }),
    onclick: function () { loadHistory(name, body); } }), "back");
}

function renderPlayerHistory(name, body, player, resp) {
  var stops = [historyHead(knot("end"), el("span", { class: "history-now history-player-title", text: t("ui.history.player.title", { player: player }) }), resp, function () { loadPlayerHistory(name, body, player); })];
  var tools = [historyBackButton(name, body)];
  if (state.canEdit) {
    tools.push(withIcon(el("button", { type: "button", class: "link page-tool history-reset", title: t("ui.history.player.resetHint"), text: t("ui.history.player.reset", { player: player, trigger: name }),
      onclick: function () { confirmCounterReset(name, player, body); } }), "undo"));
  }
  stops[0].appendChild(el("div", { class: "ln-buttons" }, tools));
  if (resp.available === false) stops.push(historyNothing(t("ui.history.unavailable")));
  else if (!resp.entries || !resp.entries.length) stops.push(historyNothing(t("ui.history.player.empty", { player: player, since: historyTime(resp.since) })));
  body.appendChild(lane("through", stops.concat(historyStops(resp, null, true, function (limit) { loadPlayerHistory(name, body, player, limit); }))));
}

function confirmCounterReset(name, player, body) {
  showConfirmDialog({
    title: t("ui.history.player.resetTitle"),
    message: t("ui.history.player.resetConfirm", { player: player, trigger: name }),
    confirmLabel: t("ui.history.player.resetButton"),
    cancelLabel: t("ui.history.player.keep"),
    danger: true,
    onConfirm: function () {
      api("/api/triggers/" + encodeURIComponent(name) + "/reset", { method: "POST", body: { player: player } }).then(function (resp) {
        toast(resp && resp.changed
          ? t("ui.history.player.resetDone", { player: player, trigger: name })
          : t("ui.history.player.resetNothing", { player: player, trigger: name }), resp && resp.changed ? "success" : "info");
        if (body.isConnected) loadPlayerHistory(name, body, player);
      }).catch(function (error) {
        toast(t("ui.history.player.resetFailed", { message: str(error && error.message) }), "error");
      });
    }
  });
}

// Named in full, one key per outcome, so the language check can see that each is used.
function historyOutcomeWord(outcome) {
  if (outcome === "ran") return t("ui.history.outcome.ran");
  if (outcome === "skipped") return t("ui.history.outcome.skipped");
  if (outcome === "failed") return t("ui.history.outcome.failed");
  if (outcome === "stopped") return t("ui.history.outcome.stopped");
  return str(outcome, "");
}

// onPlayer: a player's name becomes a link to their runs (the trigger view); withTrigger: the row names its trigger
// (the player view, across every trigger).
function historyRow(entry, onPlayer, withTrigger) {
  var count = Math.max(1, Number(entry.count) || 1), last = Number(entry.last) || 0, ring = HISTORY_RINGS[entry.outcome] || "plain", who;
  if (withTrigger) who = laneName(str(entry.trigger, ""), function () { navigateToDefinition("triggers", entry.trigger); }, { class: "ln-name is-way history-trigger" });
  else if (entry.player) who = laneName(String(entry.player), function () { onPlayer(String(entry.player)); }, { class: "ln-name is-way history-player history-player-link", title: t("ui.history.player.open", { player: String(entry.player) }) });
  else who = el("span", { class: "ln-name history-player muted", text: t("ui.history.proxy") });
  var english = entry.message === null || entry.message === undefined ? "" : String(entry.message);
  var detail = entry.text ? diagText(entry.text, english) : english;
  var clock = last ? formatClock(last) : "";
  return laneStop(knot(ring), [
    el("time", { class: "history-time" + (clock.length > 8 ? " is-long" : ""), datetime: last ? new Date(last).toISOString() : "", text: clock, // 12:44:10 PM
      title: t("ui.history.times", { count: count, first: formatStamp(entry.first), last: formatStamp(last) }) }),
    el("div", { class: "history-what" }, [
      el("p", { class: "history-line" }, [who, entry.event ? el("span", { class: "history-event ln-side", title: typeFullName(entry.event, "triggers"), text: typeShortName(entry.event) }) : null,
        count > 1 ? el("span", { class: "history-count ln-side", text: t("ui.history.repeated", { count: count }) }) : null]),
      detail ? el("p", { class: "history-detail ln-side", text: detail }) : null
    ]),
    el("span", { class: "history-outcome is-" + ring, text: historyOutcomeWord(entry.outcome) })
  ], null, { class: "history-row history-" + cls(entry.outcome) });
}

// A time of today as its clock time, an older one with its date.
function historyTime(ms) {
  var value = Number(ms);
  if (!isFinite(value) || value <= 0) return t("ui.formatStamp.unknownTime");
  var d = new Date(value);
  return d.toDateString() === new Date().toDateString() ? formatClock(value) : formatStamp(value);
}
