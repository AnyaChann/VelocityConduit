"use strict";

// M40a: the Overview page, the first one after signing in: what a new server wants to do, whether anything needs attention,
// the numbers of the moment, who is on which server, what the clock starts next, what ran lately, and what kept the plugin busy.
//
// GET /api/overview is the whole page, the check-up included (its chat twin is /velocityconduit check). It is asked for when
// the page opens and by Check again. As long as the page is open and seen, GET /api/overview/live then brings the numbers up
// to date in place, so that no row moves while someone reads; when the definitions were loaded anew, it answers with the
// whole page again. That request keeps nobody signed in.

var OVERVIEW_FEW = 5;             // servers, triggers started by the clock and definitions to look at, before "Show all"
var OVERVIEW_FEW_RAN = 8;         // triggers that ran, before "Show all"
var OVERVIEW_EVERY = 5000;        // how often the numbers are asked for
var OVERVIEW_EVERY_RELAY = 15000; // the same through a relay, which others share

// facts: the last answer, with the numbers of the moment; at: when they came (nowMs); nodes: what changes in place;
// all: which lists are shown in full; lost: how many answers in a row did not come
var overview = { facts: null, at: 0, nodes: {}, all: {}, seq: 0, timer: null, lost: 0 };

function showOverview() {
  if (!state.session) return;
  state.navigationSeq++;
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
  if (state.configsOpen) hideConfigs();
  if (state.aboutOpen) hideAbout();
  hideReview();
  state.overviewOpen = true;
  syncWorkspaceTabs();
  updateAddButton();
  saveWorkspace();
  var host = document.getElementById("overview-host");
  if (!host) return;
  host.classList.remove("hidden");
  hideColumns(true);
  renderOverview(); // what it showed last, until the answer is there
  loadOverview();
}

function hideOverview() {
  state.overviewOpen = false;
  overview.seq++;
  clearTimeout(overview.timer);
  syncWorkspaceTabs();
  updateAddButton();
  var host = document.getElementById("overview-host");
  if (host) { host.classList.add("hidden"); host.textContent = ""; }
  hideColumns(false);
  saveWorkspace();
}

// ---- asking -------------------------------------------------------------------------------------------------------------
function loadOverview(again) {
  var seq = ++overview.seq;
  clearTimeout(overview.timer);
  var button = again && document.getElementById("overview-again");
  if (button) { button.disabled = true; button.setAttribute("aria-busy", "true"); }
  api("/api/overview").then(function (facts) {
    if (seq !== overview.seq || !state.overviewOpen) return;
    overviewWhole(facts);
    if (again) { var next = document.getElementById("overview-again"); if (next) next.focus({ preventScroll: true }); }
    overviewLater();
  }).catch(function (error) {
    if (seq !== overview.seq || !state.overviewOpen) return;
    if (error && error.status === 401) { gateT("gate.expired"); return; }
    overview.facts = null;
    renderOverview(t("ui.overview.failed") + (error && error.message ? " " + error.message : ""));
  });
}

// The whole page has come: the servers with the most players first.
function overviewWhole(facts) {
  facts.servers.sort(function (a, b) { return b.players - a.players || (a.name < b.name ? -1 : 1); });
  overview.facts = facts;
  overview.at = nowMs();
  overview.lost = 0;
  state.fresh = facts.fresh;
  renderOverview();
}

function overviewLater() {
  clearTimeout(overview.timer);
  var connection = state.session && state.session.connection;
  overview.timer = setTimeout(overviewPass, connection && connection.via === "relay" ? OVERVIEW_EVERY_RELAY : OVERVIEW_EVERY);
}

function overviewPass() {
  // a page nobody sees asks for nothing, until it is seen again
  if (!state.overviewOpen || !state.session || !overview.facts || document.visibilityState === "hidden") return;
  clearTimeout(overview.timer);
  var seq = ++overview.seq;
  api("/api/overview/live?since=" + overview.facts.now + "&state=" + encodeURIComponent(overview.facts.state)).then(function (live) {
    if (seq !== overview.seq || !state.overviewOpen) return;
    if (live.findings) overviewWhole(live); else overviewTake(live);
    overviewLater();
  }).catch(function (error) {
    if (seq !== overview.seq || !state.overviewOpen) return;
    if (error && error.status === 401) { gateT("gate.expired"); return; }
    // one answer may get lost; when several in a row do, the page says so as it does for its other requests
    if (++overview.lost >= 3 && error && error.kind === "network" && navigator.onLine !== false) { gateT("gate.unreachable", loadSession); return; }
    overviewLater();
  });
}

document.addEventListener("visibilitychange", function () {
  // someone is back: the whole page, everything in its order again
  if (document.visibilityState !== "hidden" && state.overviewOpen && overview.facts) loadOverview();
});

// Takes the numbers of the moment: each into its place, and a trigger that runs for the first time to the end of its list.
function overviewTake(live) {
  var facts = overview.facts, runs = facts.runs, rows = runs.triggers.length;
  function update(list, news, add) {
    var known = Object.create(null);
    list.forEach(function (one) { known[one.name] = one; });
    news.forEach(function (one) { if (known[one.name]) Object.assign(known[one.name], one); else if (add) list.push(one); });
  }
  update(facts.servers, live.servers);
  update(facts.next, live.next);
  update(runs.triggers, live.runs.triggers, true);
  runs.total = live.runs.total;
  runs.failed = live.runs.failed;
  runs.needsLook = live.runs.needsLook;
  facts.players = live.players;
  facts.commands = live.commands;
  facts.triggers = live.triggers;
  var load = overviewLoadTake(live.load);
  facts.now = live.now;
  overview.at = nowMs();
  overview.lost = 0;
  if (runs.triggers.length > rows || load) renderOverview(); else overviewNumbers();
}

// ---- words --------------------------------------------------------------------------------------------------------------
function overviewClock(ms, zone) {
  return new Date(ms).toLocaleTimeString(dateLocale(), Object.assign({ hour: "numeric", minute: "2-digit" }, zone ? { timeZone: zone } : {}));
}
// the time, or the day when that was not today
function overviewWhen(ms) {
  var at = new Date(ms);
  return at.toDateString() === new Date().toDateString() ? overviewClock(ms) : at.toLocaleDateString(dateLocale(), { day: "numeric", month: "numeric" });
}
var OVERVIEW_UNITS = [[86400, "ui.overview.unit.days"], [3600, "ui.overview.unit.hours"], [60, "ui.overview.unit.minutes"], [1, "ui.overview.unit.seconds"]];
// "1 hour 30 minutes"
function overviewSpan(ms) {
  var left = Math.round(ms / 1000), out = [];
  OVERVIEW_UNITS.forEach(function (unit) {
    var count = Math.floor(left / unit[0]);
    left -= count * unit[0];
    if (count) out.push(t(unit[1], { count: count }));
  });
  return out.join(" ");
}
// "3 hours": one unit, and never less than a minute
function overviewAway(ms) {
  var minutes = Math.max(1, Math.round(ms / 60000));
  return overviewSpan(minutes < 60 ? minutes * 60000 : minutes < 1440 ? Math.round(minutes / 60) * 3600000 : Math.round(minutes / 1440) * 86400000);
}
// When the clock starts a trigger next: the time, with its day when that is not today, and how far away it is.
function overviewNextTime(one, now) {
  var today = new Date(one.at).toDateString() === new Date().toDateString();
  return { time: (today ? "" : new Date(one.at).toLocaleDateString(dateLocale(), { weekday: "short" }) + " ") + overviewClock(one.at), left: overviewAway(one.at - now) };
}
function overviewNextWords(one) {
  return one.at ? t("ui.overview.at", overviewNextTime(one, overview.facts.now + nowMs() - overview.at)) : t("ui.overview.every", { every: overviewSpan(one.every) });
}
// A schedule may be written in another time zone than the reader's: its own time, when it reads differently.
function overviewOwnTime(one) {
  if (!one.zone) return null;
  try {
    var own = overviewClock(one.at, one.zone);
    return own === overviewClock(one.at) ? null : own + " " + one.zone;
  } catch (unknownZone) { return null; }
}
function overviewFindingWords(finding) {
  if (!finding.at || !finding.text) return dryRunServerWords(finding);
  // when it happened, by the reader's clock instead of the proxy's
  var text = { key: finding.text.key, params: Object.assign({}, finding.text.params, { time: overviewWhen(finding.at) }) };
  return dryRunSentence(renderServerText(text) || finding.message);
}

// ---- the parts ----------------------------------------------------------------------------------------------------------
function overviewHead(facts) {
  var proxy = facts && facts.proxy ? facts.proxy : {};
  return el("header", { class: "configs-head" }, [
    el("div", {}, [
      el("h2", { text: t("nav.overview") }),
      facts ? el("p", { text: t("ui.overview.facts", { version: facts.version, proxy: (str(proxy.name) + " " + str(proxy.version).split(/[\s-]/)[0]).trim(), time: overviewWhen(facts.started) }) }) : null
    ]),
    state.canEdit ? withIcon(el("button", { type: "button", id: "overview-add", class: "primary", text: t("ui.presets.add"),
      onclick: function () { guardUnsaved(function () { openPresets(null); }); } }), "plus") : null
  ]);
}

// One entry for each definition, with everything found in it; the server lists problems first, and so do these.
function overviewNeeds(findings) {
  var needs = [], byKey = Object.create(null);
  findings.forEach(function (finding) {
    var key = [finding.kind || "", finding.file || "", finding.name || ""].join("\n");
    if (!byKey[key]) { byKey[key] = { kind: finding.kind, name: str(finding.name), file: str(finding.file), findings: [] }; needs.push(byKey[key]); }
    byKey[key].findings.push(finding);
  });
  return needs;
}

function overviewOpen(kind, name, runs) {
  if (runs) state.detailTab = "runs";
  navigateToDefinition(kind, name);
}

function overviewNeed(need) {
  var runs = need.findings.some(function (finding) { return !!finding.at; });
  var opens = (need.kind === "commands" || need.kind === "triggers") && need.name; // a file that cannot be read has nothing to open
  return el("li", { class: "ov-need" }, [
    el("div", { class: "ov-need-text" }, [
      el("strong", {}, [
        opens ? el("span", { class: "ov-kind is-" + need.kind, role: "img", "aria-label": t("nav." + need.kind), title: t("nav." + need.kind) }) : null,
        el("span", { text: need.name || need.file })
      ])
    ].concat(need.findings.map(function (finding) {
      var fault = finding.level === "fault", words = fault ? t("ui.overview.fault") : t("ui.overview.hint");
      return el("p", {}, [el("span", { class: "dryrun-mark is-" + (fault ? "fail" : "unsure"), role: "img", "aria-label": words, title: words }), el("span", { text: overviewFindingWords(finding) })]);
    }))),
    opens ? el("button", { type: "button", class: "link btn-sm", text: t("ui.overview.open"), "aria-label": t("ui.overview.openName", { name: need.name }),
      onclick: function () { overviewOpen(need.kind, need.name, runs); } }) : null
  ]);
}

function overviewStatus(facts) {
  var nodes = overview.nodes, needs = overviewNeeds(facts.findings);
  nodes.mark = el("span", { "aria-hidden": "true" });
  nodes.needs = el("h3", { id: "ov-status-title" });
  nodes.looked = el("p", {});
  nodes.again = withIcon(el("button", { type: "button", id: "overview-again", class: "link btn-sm", text: t("ui.overview.again"), onclick: function () { loadOverview(true); } }), "refresh");
  return el("section", { class: "ov-status", "aria-labelledby": "ov-status-title" }, [
    el("div", { class: "ov-status-head" }, [nodes.mark, el("div", { class: "ov-status-text", role: "status" }, [nodes.needs, nodes.looked]), nodes.again]),
    needs.length ? el("ul", { class: "ov-needs" }, (overview.all.needs ? needs : needs.slice(0, OVERVIEW_FEW)).map(overviewNeed)) : null,
    overviewMore("needs", needs.length, OVERVIEW_FEW),
    state.draftsByKind.commands || state.draftsByKind.triggers ? el("p", { class: "ov-draft", text: t("ui.overview.draft") }) : null
  ]);
}

// "Show all 40", and back; nothing when the list is short.
function overviewMore(what, count, few) {
  if (count <= few) return null;
  var all = !!overview.all[what];
  return el("button", { type: "button", id: "ov-more-" + what, class: "link btn-sm ov-more", "aria-expanded": String(all),
    text: all ? t("ui.overview.fewer") : t("ui.overview.all", { count: count }), onclick: function () {
      slideBox(function () { var more = document.getElementById("ov-more-" + what); return more && more.parentElement; }, function () { overview.all[what] = !all; renderOverview(); });
    } });
}

// A number, and a way to what is behind it when there is something.
function overviewTile(id, label, side, onclick) {
  var value = overview.nodes[id] = el("span", { class: "ov-tile-value" });
  var words = [el("span", { class: "ov-tile-label", text: label }), value, el("span", { class: "ov-tile-side" }, side)];
  return el("li", {}, [onclick ? el("button", { type: "button", id: "ov-tile-" + id, class: "ov-tile", onclick: onclick }, words) : el("div", { id: "ov-tile-" + id, class: "ov-tile" }, words)]);
}

function overviewTiles(facts) {
  var nodes = overview.nodes;
  function side(name, className) { nodes[name] = el("span", { class: className }); return nodes[name]; }
  function kind(name, label) {
    return overviewTile(name, label, [side(name + "Off")], function () { document.querySelector('.tab[data-kind="' + name + '"]').click(); });
  }
  return el("ul", { class: "ov-tiles" }, [
    overviewTile("players", t("ui.overview.players"), [side("where")], function () { overviewShow("servers"); }),
    kind("commands", t("ui.overview.commands")), kind("triggers", t("ui.overview.triggers")),
    overviewTile("runs", t("ui.overview.runs"), [side("since"), side("failed", "ov-failed")], facts.runs.triggers.length ? function () { overviewShow("ran"); } : null)
  ]);
}

// Leads to a part of the page, with the page's own short ring for when it was in view already.
function overviewShow(id) {
  var part = document.getElementById("ov-" + id);
  part.scrollIntoView({ block: "nearest", behavior: scrollBehavior() });
  part.focus({ preventScroll: true });
  flash(part);
}

function overviewPanel(id, title, content) {
  return el("section", { id: "ov-" + id, class: "ov-panel", "aria-labelledby": "ov-" + id + "-title", tabindex: "-1" }, [el("h3", { id: "ov-" + id + "-title", text: title })].concat(content));
}

function overviewName(name, runs) {
  return el("button", { type: "button", class: "ov-name", title: name, text: name, onclick: function () { overviewOpen("triggers", name, runs); } });
}

function overviewServers(facts) {
  var all = !!overview.all.servers, shown = all ? facts.servers : facts.servers.slice(0, OVERVIEW_FEW), rest = facts.servers.length - shown.length;
  if (!facts.servers.length) return overviewPanel("servers", t("ui.overview.servers"), [el("p", { class: "ov-none", text: t("ui.overview.noServers") })]);
  var list = el("ul", { class: "ov-servers" + (all ? " is-all" : ""), tabindex: all && facts.servers.length > OVERVIEW_FEW ? "0" : null, "aria-labelledby": "ov-servers-title" }, shown.map(function (one) {
    var bar = el("span", { class: "ov-bar" }), value = el("span", { class: "ov-num" });
    var row = el("li", { class: "ov-server" }, [el("span", { class: "ov-server-name", title: one.name, text: one.name }), el("span", { class: "ov-track", "aria-hidden": "true" }, [bar]), value]);
    overview.nodes.servers[one.name] = { bar: bar, value: value, row: row };
    return row;
  }));
  // as wide as the longest name of them all, so that the bars start at the same place with five rows and with forty
  list.style.setProperty("--ov-name", facts.servers.reduce(function (most, one) { return Math.max(most, one.name.length); }, 5) + "ch");
  overview.nodes.rest = rest ? el("span", { class: "ov-num" }) : null;
  return overviewPanel("servers", t("ui.overview.servers"), [list, facts.servers.length > OVERVIEW_FEW ? el("div", { class: "ov-rest" }, [
    overviewMore("servers", facts.servers.length, OVERVIEW_FEW), rest ? el("span", { class: "ov-rest-name", text: t("ui.overview.moreServers", { count: rest }) }) : null, overview.nodes.rest
  ]) : null]);
}

function overviewComing(facts) {
  if (!facts.next.length) return overviewPanel("next", t("ui.overview.next"), [el("p", { class: "ov-none", text: t("ui.overview.nextNone") })]);
  return overviewPanel("next", t("ui.overview.next"), [
    el("ul", { class: "ov-next" }, (overview.all.next ? facts.next : facts.next.slice(0, OVERVIEW_FEW)).map(function (one) {
      var when = overview.nodes.next[one.name] = el("span", { class: "ov-when", title: overviewOwnTime(one) });
      return el("li", {}, [el("span", { class: "ov-clock is-" + (one.at ? "time" : "repeat"), "aria-hidden": "true" }), overviewName(one.name), when]);
    })),
    overviewMore("next", facts.next.length, OVERVIEW_FEW)
  ]);
}

// One row for each trigger, not for each run: a trigger on every join runs thousands of times an hour.
function overviewRan(facts) {
  var list = facts.runs.triggers;
  return overviewPanel("ran", t("ui.overview.lately"), [
    el("table", { class: "ov-table" }, [
      el("thead", {}, [el("tr", {}, [el("th", { scope: "col", text: t("ui.overview.trigger") }), el("th", { scope: "col", class: "ov-num", text: t("ui.overview.count") }), el("th", { scope: "col", class: "ov-num", text: t("ui.overview.last") })])]),
      el("tbody", {}, (overview.all.ran ? list : list.slice(0, OVERVIEW_FEW_RAN)).map(function (one) {
        var nodes = overview.nodes.ran[one.name] = { runs: el("td", { class: "ov-num" }), last: el("td", { class: "ov-num" }), failed: el("span", { class: "badge err hidden" }) };
        return el("tr", {}, [el("td", {}, [el("div", { class: "ov-ran" }, [overviewName(one.name, true), nodes.failed])]), nodes.runs, nodes.last]);
      }))
    ]),
    overviewMore("ran", list.length, OVERVIEW_FEW_RAN)
  ]);
}

// M43b: what kept the plugin busy in the last hour; its chat twin is /velocityconduit load. Times are microseconds.
function overviewLoadKey(one) { return one.kind + "/" + one.name; }

// Takes the new numbers. The rows keep their places, new ones go to the end; true when there are others than before.
function overviewLoadTake(news) {
  var old = overview.facts.load, places = Object.create(null), shape = function (load) { return load.rows.map(overviewLoadKey).join("\n") + (load.look ? "\nlook" : "") + (load.rest.count ? "\nrest" : ""); };
  old.rows.forEach(function (one, at) { places[overviewLoadKey(one)] = at; });
  function place(one) { var at = places[overviewLoadKey(one)]; return at === undefined ? old.rows.length : at; }
  news.rows = news.rows.map(function (one, at) { return { one: one, at: at }; }).sort(function (a, b) { return place(a.one) - place(b.one) || a.at - b.at; }).map(function (row) { return row.one; });
  overview.facts.load = news;
  return shape(old) !== shape(news);
}

// "0.04 ms", "12 ms", "3.1 s", "2 minutes 5 seconds"
function overviewTook(micros) {
  function digits(value, count) { var by = Math.pow(10, count); return formatNumber(Math.round(value * by) / by); }
  var ms = micros / 1000;
  if (ms >= 59950) return overviewSpan(ms);
  return ms >= 999.5 ? digits(ms / 1000, 1) + " s" : digits(ms, ms >= 9.95 ? 0 : ms >= 0.095 ? 1 : 2) + " ms";
}
function overviewShare(load) {
  var percent = load.busy / 10 / Math.max(1, load.covered);
  if (percent < 0.01) return t("ui.overview.loadLess", { share: formatNumber(0.01) + " %" });
  var by = percent >= 9.95 ? 1 : percent >= 0.95 ? 10 : 100;
  return formatNumber(Math.round(percent * by) / by) + " %";
}

function overviewLoad(facts) {
  var load = facts.load, all = !!overview.all.load, nodes = overview.nodes;
  if (!load.rows.length && !load.look) return null;
  function row(key, name) {
    var cells = nodes.load[key] = { runs: el("td", { class: "ov-num" }), longest: el("td", { class: "ov-num" }), busy: el("td", { class: "ov-num" }) };
    return el("tr", {}, [el("td", {}, [el("div", { class: "ov-ran" }, name(cells))]), cells.runs, cells.longest, cells.busy]);
  }
  function number(key) { return el("th", { scope: "col", class: "ov-num", text: t(key) }); }
  var rows = (all ? load.rows : load.rows.slice(0, OVERVIEW_FEW)).map(function (one) {
    return row(overviewLoadKey(one), function (cells) {
      cells.waiting = el("span", { class: "badge hidden", title: t("ui.overview.loadIsWaitingWhy") });
      cells.slowed = el("span", { class: "badge warn hidden", text: t("ui.overview.loadSlowed") });
      var words = (one.kind === "commands" ? "/" : "") + one.name;
      return [el("span", { class: "ov-load-name" }, [
        el("span", { class: "ov-kind is-" + one.kind, role: "img", "aria-label": t("nav." + one.kind), title: t("nav." + one.kind) }),
        one.open ? el("button", { type: "button", class: "ov-name", title: words, text: words, onclick: function () { overviewOpen(one.kind, one.open); } }) : el("span", { class: "ov-gone", title: words, text: words })
      ]), cells.waiting, cells.slowed];
    });
  });
  if (load.rest.count && (all || load.rows.length <= OVERVIEW_FEW)) rows.push(row("rest", function (cells) { cells.others = el("span", { class: "ov-gone" }); return [cells.others]; }));
  if (load.look) rows.push(row("look", function () { return [el("span", { class: "ov-load-name", title: t("ui.overview.loadLookWhy") }, [el("span", { class: "ov-clock is-repeat", "aria-hidden": "true" }), el("span", { class: "ov-gone", text: t("ui.overview.loadLook") })])]; }));
  nodes.loadBusy = el("p", { class: "ov-none" });
  nodes.loadHeldUp = el("p", { class: "ov-held hidden" }, [el("span", { class: "dryrun-mark is-unsure", "aria-hidden": "true" }), el("span", {})]);
  return overviewPanel("load", t("ui.overview.load"), [nodes.loadBusy, nodes.loadHeldUp,
    el("table", { class: "ov-table" }, [
      el("thead", {}, [el("tr", {}, [el("th", { scope: "col", text: t("ui.overview.loadName") }), number("ui.overview.count"), number("ui.overview.loadLongest"), number("ui.overview.loadWork")])]),
      el("tbody", {}, rows)
    ]),
    overviewMore("load", load.rows.length, OVERVIEW_FEW)
  ]);
}

function overviewLoadNumbers() {
  var load = overview.facts.load, nodes = overview.nodes;
  if (!nodes.loadBusy) return;
  var time = overviewSpan(load.covered < 60000 ? load.covered : Math.round(load.covered / 60000) * 60000);
  overviewPut(nodes.loadBusy, t("ui.overview.loadBusy", { busy: overviewTook(load.busy), time: time, share: overviewShare(load) }) + (load.waiting ? " " + t("ui.overview.loadWaiting", { count: load.waiting }) : ""));
  nodes.loadHeldUp.classList.toggle("hidden", !load.behind);
  overviewPut(nodes.loadHeldUp.lastChild, load.behind ? t("ui.overview.loadHeldUp", { count: load.behind, slow: load.slow }) : "");
  function put(key, one, runs) {
    var cells = nodes.load[key];
    if (!cells || !one) return null;
    overviewPut(cells.runs, runs ? formatNumber(one.runs) : "");
    overviewPut(cells.longest, overviewTook(one.longest));
    overviewPut(cells.busy, overviewTook(one.busy));
    return cells;
  }
  load.rows.forEach(function (one) {
    var cells = put(overviewLoadKey(one), one, true);
    if (!cells) return;
    overviewPut(cells.waiting, one.waiting ? t("ui.overview.loadIsWaiting", { count: one.waiting }) : "");
    cells.waiting.classList.toggle("hidden", !one.waiting);
    cells.slowed.classList.toggle("hidden", !one.slowed);
    cells.slowed.title = one.slowed ? t("ui.overview.loadSlowedWhy", { count: one.slowed }) : "";
  });
  var rest = put("rest", load.rest, true);
  if (rest) overviewPut(rest.others, t("ui.overview.loadRest", { count: load.rest.count }));
  put("look", load.look, false);
}

// ---- drawing ------------------------------------------------------------------------------------------------------------
function renderOverview(failure) {
  var host = document.getElementById("overview-host");
  if (!host || !state.overviewOpen) return;
  // drawn again, it keeps the focus and the place in the list of servers
  var focused = host.contains(document.activeElement) ? document.activeElement.id : "";
  var servers = host.querySelector(".ov-servers.is-all"), place = servers ? servers.scrollTop : 0;
  var facts = overview.facts;
  host.textContent = "";
  overview.nodes = { servers: {}, next: {}, ran: {}, load: {} };
  host.appendChild(overviewHead(facts));
  if (failure) { host.appendChild(errorBox(failure, function () { loadOverview(true); })); return; }
  if (!facts) { host.appendChild(el("p", { class: "muted", role: "status", text: t("ui.overview.loading") })); return; }
  // a server with nothing of its own is asked first what it wants to do (start.js)
  if (facts.fresh && state.canEdit) host.appendChild(startPage("overview"));
  host.appendChild(overviewStatus(facts));
  host.appendChild(overviewTiles(facts));
  // until a trigger has run, the two parts on the left stand beside each other
  var side = [overviewServers(facts), overviewComing(facts)];
  var long = overview.all.servers || overview.all.next || overview.all.ran;
  host.appendChild(el("div", { class: "ov-columns" + (long ? " is-long" : "") }, facts.runs.triggers.length ? [el("div", { class: "ov-side" }, side), overviewRan(facts)] : side));
  var load = overviewLoad(facts);
  if (load) host.appendChild(load);
  overviewNumbers();
  servers = host.querySelector(".ov-servers.is-all");
  if (servers) servers.scrollTop = place;
  if (focused && document.getElementById(focused)) document.getElementById(focused).focus({ preventScroll: true });
}

function overviewPut(node, text) { if (node && node.textContent !== text) node.textContent = text; }

function overviewNumbers() {
  var facts = overview.facts, nodes = overview.nodes, runs = facts.runs;
  // a trigger whose runs began to fail while the page is open is counted at once, and shown when somebody asks
  var known = facts.findings.filter(function (finding) { return finding.at; }).map(function (finding) { return finding.name; });
  var fresh = runs.needsLook.filter(function (name) { return known.indexOf(name) < 0; }).length, count = facts.findings.length + fresh;
  var fault = fresh || facts.findings.some(function (finding) { return finding.level === "fault"; });
  nodes.mark.className = "dryrun-mark is-" + (fault ? "fail" : count ? "unsure" : "pass");
  overviewPut(nodes.needs, count ? t("ui.overview.needs", { count: count }) : t("ui.overview.fine"));
  overviewPut(nodes.looked, t("ui.overview.looked", { commands: facts.commands.on, triggers: facts.triggers.on }));
  overviewPut(nodes.again.querySelector(".btn-label"), fresh ? t("ui.overview.show") : t("ui.overview.again"));

  var busy = facts.servers.filter(function (one) { return one.players; }).length;
  overviewPut(nodes.players, formatNumber(facts.players));
  overviewPut(nodes.where, facts.players ? t("ui.overview.onServers", { count: busy, all: facts.servers.length }) : t("ui.overview.onNone"));
  ["commands", "triggers"].forEach(function (kind) {
    overviewPut(nodes[kind], formatNumber(facts[kind].on));
    overviewPut(nodes[kind + "Off"], facts[kind].off ? t("ui.overview.off", { count: facts[kind].off }) : t(facts[kind].on ? "ui.overview.noneOff" : "ui.overview.noneYet"));
  });
  overviewPut(nodes.runs, formatNumber(runs.total));
  overviewPut(nodes.since, t("ui.overview.since", { time: overviewWhen(runs.since) }) + (runs.failed ? ", " : ""));
  overviewPut(nodes.failed, runs.failed ? t("ui.overview.failedRuns", { count: runs.failed }) : "");

  var most = facts.servers.reduce(function (sofar, one) { return Math.max(sofar, one.players); }, 1), rest = 0;
  facts.servers.forEach(function (one) {
    var row = nodes.servers[one.name];
    if (!row) { rest += one.players; return; }
    overviewPut(row.value, formatNumber(one.players));
    row.bar.style.width = one.players ? Math.max(2, Math.round(one.players / most * 1000) / 10) + "%" : "0";
  });
  // the branch to a server is lit while somebody is on it
  facts.servers.forEach(function (one) { if (nodes.servers[one.name]) nodes.servers[one.name].row.classList.toggle("is-live", one.players > 0); });
  overviewPut(nodes.rest, formatNumber(rest));
  facts.next.forEach(function (one) { overviewPut(nodes.next[one.name], overviewNextWords(one)); });
  runs.triggers.forEach(function (one) {
    var row = nodes.ran[one.name];
    if (!row) return;
    overviewPut(row.runs, formatNumber(one.runs));
    overviewPut(row.last, overviewWhen(one.last));
    overviewPut(row.failed, one.failed ? t("ui.overview.failedRuns", { count: one.failed }) : "");
    row.failed.classList.toggle("hidden", !one.failed);
  });
  overviewLoadNumbers();
}
