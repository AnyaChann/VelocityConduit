"use strict";

// Recent runs beside a trigger (M20b).

// ---- M20b: Recent runs ----
// What the trigger runtime decided about one trigger lately (GET /api/history): ran, skipped and why, an action failed,
// its chain stopped. Fetched when the section is opened and by Refresh, never on a timer and never while it is closed.
var historySeq = 0;

function historyFold(name) {
  var body = el("div", { id: "history-body", class: "history-body", "aria-live": "polite" });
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

function loadHistory(name, body) {
  // one request at a time: opening the section and its own toggle event must not fetch twice
  if (body.getAttribute("data-loading") === "true") return;
  body.setAttribute("data-loading", "true");
  var seq = ++historySeq;
  if (!body.firstChild) body.appendChild(el("p", { class: "muted small", text: t("ui.history.loading") }));
  api("/api/history?trigger=" + encodeURIComponent(name)).then(function (resp) {
    if (seq === historySeq && body.isConnected) renderHistory(name, body, resp || {});
  }, function () {
    if (seq !== historySeq || !body.isConnected) return;
    body.textContent = "";
    body.appendChild(el("p", { class: "error small", text: t("ui.history.couldNotLoad") }));
    body.appendChild(historyRefreshButton(name, body));
  }).then(function () { body.removeAttribute("data-loading"); });
}

function historyRefreshButton(name, body) {
  return withIcon(el("button", { type: "button", id: "history-refresh", class: "link small history-refresh", text: t("ui.history.refresh"),
    onclick: function () { loadHistory(name, body); } }), "refresh");
}

function renderHistory(name, body, resp) {
  body.textContent = "";
  body.appendChild(el("div", { class: "history-head" }, [
    el("p", { class: "muted small", text: t("ui.history.hint", { capacity: Number(resp.capacity) || 0 }) }),
    historyRefreshButton(name, body)
  ]));
  if (resp.available === false) {
    body.appendChild(el("p", { class: "muted", text: t("ui.history.unavailable") }));
    return;
  }
  var entries = Array.isArray(resp.entries) ? resp.entries : [];
  if (!entries.length) {
    body.appendChild(el("p", { class: "history-empty", text: t("ui.history.empty", { since: historyTime(resp.since) }) }));
    body.appendChild(el("p", { class: "muted small", text: resp.loaded
      ? t("ui.history.listens", { events: (Array.isArray(resp.events) ? resp.events : []).join(", ") })
      : t("ui.history.notLoaded") }));
    return;
  }
  var list = el("ol", { class: "history-list" });
  entries.forEach(function (entry) { list.appendChild(historyRow(entry)); });
  body.appendChild(list);
  if (Number(resp.total) > entries.length) body.appendChild(el("p", { class: "muted small", text: t("ui.history.shown", { shown: entries.length, total: Number(resp.total) }) }));
}

// Named in full, one key per outcome, so the language check can see that each is used.
function historyOutcomeWord(outcome) {
  if (outcome === "ran") return t("ui.history.outcome.ran");
  if (outcome === "skipped") return t("ui.history.outcome.skipped");
  if (outcome === "failed") return t("ui.history.outcome.failed");
  if (outcome === "stopped") return t("ui.history.outcome.stopped");
  return str(outcome, "");
}

var HISTORY_BADGE = { ran: "ok", skipped: "warn", failed: "err", stopped: "err" };

function historyRow(entry) {
  var count = Math.max(1, Number(entry.count) || 1);
  var last = Number(entry.last) || 0;
  var parts = [
    el("time", { class: "history-time mono", datetime: last ? new Date(last).toISOString() : "", text: historyTime(last),
      title: t("ui.history.times", { count: count, first: formatStamp(entry.first), last: formatStamp(last) }) }),
    el("span", { class: "badge history-outcome " + (HISTORY_BADGE[entry.outcome] || "off"), text: historyOutcomeWord(entry.outcome) }),
    el("span", { class: "history-player" + (entry.player ? "" : " muted"), text: entry.player ? String(entry.player) : t("ui.history.proxy") }),
    el("span", { class: "history-event mono muted", text: str(entry.event, "") })
  ];
  if (count > 1) parts.push(el("span", { class: "history-count", text: t("ui.history.repeated", { count: count }) }));
  var row = el("li", { class: "history-row history-" + cls(entry.outcome) }, [el("div", { class: "history-line" }, parts)]);
  var english = entry.message === null || entry.message === undefined ? "" : String(entry.message);
  var detail = entry.text ? diagText(entry.text, english) : english;
  if (detail) row.appendChild(el("p", { class: "history-detail", text: detail }));
  return row;
}

// A time of today as its clock time, an older one with its date.
function historyTime(ms) {
  var value = Number(ms);
  if (!isFinite(value) || value <= 0) return t("ui.formatStamp.unknownTime");
  var d = new Date(value);
  return d.toDateString() === new Date().toDateString() ? formatClock(value) : formatStamp(value);
}
