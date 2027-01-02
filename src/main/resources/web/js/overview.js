"use strict";

// M40a: the Overview page, the first one after signing in: what a new server wants to do, whether anything needs attention,
// the numbers of the moment, who is on which server, what the clock starts next, what ran lately, and what kept the plugin busy.
// M44d: all of it hangs on the line of the page (lanes.js), and the runs are those of the time that is chosen (plenty.js).
//
// GET /api/overview is the whole page, the check-up included (its chat twin is /velocityconduit check). It is asked for when
// the page opens and by Check again. As long as the page is open and seen, GET /api/overview/live then brings the numbers up
// to date in place, so that no row moves while someone reads; when the definitions were loaded anew, it answers with the
// whole page again. That request keeps nobody signed in.

var OVERVIEW_EVERY = 5000;        // how often the numbers are asked for
var OVERVIEW_EVERY_RELAY = 15000; // the same through a relay, which others share

// facts: the last answer, with the numbers of the moment; at: when they came (nowMs); nodes: what changes in place;
// all: which lists are shown in full in their place; whole: which one is under the stations; lost: how many answers in a row did
// not come
var overview = { facts: null, at: 0, nodes: {}, all: {}, whole: null, same: 0, seq: 0, timer: null, lost: 0 };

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
  overview.whole = null;
  hideColumns(false);
  saveWorkspace();
}

// ---- asking -------------------------------------------------------------------------------------------------------------
function loadOverview(again) {
  var seq = ++overview.seq;
  clearTimeout(overview.timer);
  var button = again && document.getElementById("overview-again");
  if (button) { button.disabled = true; button.setAttribute("aria-busy", "true"); }
  api("/api/overview?span=" + spanNow).then(function (facts) {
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
  facts.servers.sort(function (a, b) { return b.players - a.players || byName(a, b); });
  facts.used.sort(function (a, b) { return b.runs - a.runs || byName(a, b); });
  overview.facts = facts;
  overview.at = nowMs();
  overview.lost = 0;
  state.fresh = facts.fresh;
  if (facts.runs.span !== overview.drawn) { overview.drawn = facts.runs.span; renderOverview(); } else overviewDraw();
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
  api("/api/overview/live?since=" + overview.facts.now + "&span=" + spanNow + "&state=" + encodeURIComponent(overview.facts.state)).then(function (live) {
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
  var facts = overview.facts, runs = facts.runs, rows = runs.triggers.length + facts.used.length;
  function update(list, news, add) {
    var known = Object.create(null);
    list.forEach(function (one) { known[one.name] = one; });
    news.forEach(function (one) { if (known[one.name]) Object.assign(known[one.name], one); else if (add) list.push(one); });
  }
  update(facts.servers, live.servers);
  update(facts.next, live.next);
  update(runs.triggers, live.runs.triggers, true);
  update(facts.used, live.used, true);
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
  if (runs.triggers.length + facts.used.length > rows || load) overviewDraw(); else overviewNumbers();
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
function overviewOpen(kind, name, runs) {
  if (runs) state.detailTab = "runs";
  navigateToDefinition(kind, name);
}
function overviewName(words, kind, open, runs) { return laneName(words, open ? function () { overviewOpen(kind, open, runs); } : null); }
function overviewKind(kind) { return el("span", { class: "ov-kind is-" + kind, role: "img", "aria-label": t("nav." + kind), title: t("nav." + kind) }); }
function overviewFace(id, face) { // one of the numbers that change in place
  return overview.nodes[id] = el("span", { class: face || null });
}
// "See all 40", in place; or for a list that may have thousands, under the stations
function overviewMore(what, count, few, whole) {
  if (fewOf({ length: count }, few) === count) return null;
  var open = whole ? overview.whole === what : !!overview.all[what], id = "ov-more-" + what;
  return allButton(id, count, open, function () {
    if (!whole) { slideBox(function () { var more = document.getElementById(id); return more && more.parentElement; }, function () { overview.all[what] = !open; renderOverview(); }); return; }
    overview.whole = open ? null : what;
    renderOverview();
    var list = document.getElementById("ov-whole");
    if (list) list.scrollIntoView({ block: "nearest", behavior: scrollBehavior() });
  });
}
function overviewFew(list, what, few) { return overview.all[what] ? list : list.slice(0, fewOf(list, few)); }

// What needs a look. The same words are said once, with how many they are about: a plugin that is missing is missing for all.
function overviewNeeds(findings) { // one entry for each definition; the server lists problems first, and so do these
  var needs = [], byKey = Object.create(null);
  findings.forEach(function (finding) {
    var key = [finding.kind || "", finding.file || "", finding.name || ""].join("\n");
    if (!byKey[key]) { byKey[key] = { kind: finding.kind, name: str(finding.name), file: str(finding.file), findings: [] }; needs.push(byKey[key]); }
    byKey[key].findings.push(finding);
  });
  return needs;
}
function overviewGroups(findings) {
  var groups = [], byWords = Object.create(null), alone = [];
  findings.forEach(function (finding) {
    var words = overviewFindingWords(finding), key = finding.level + words;
    if (!byWords[key]) groups.push(byWords[key] = { words: words, findings: [] });
    byWords[key].findings.push(finding);
  });
  groups = groups.filter(function (one) { if (one.findings.length > 2) return true; alone = alone.concat(one.findings); return false; });
  alone = findings.filter(function (one) { return alone.indexOf(one) >= 0; }); // as the server had them
  return groups.concat(overviewNeeds(alone)).map(function (one) { return Object.assign(one, { fault: one.findings.some(function (finding) { return finding.level === "fault"; }) }); })
    .sort(function (a, b) { return b.fault - a.fault; });
}
function overviewOpens(finding) { return (finding.kind === "commands" || finding.kind === "triggers") && finding.name ? str(finding.name) : null; } // a file that cannot be read has nothing to open
function overviewMark(fault) { return el("span", { class: "visually-hidden", text: t(fault ? "ui.overview.fault" : "ui.overview.hint") + ": " }); }
function overviewNeed(need) {
  var ring = knot(need.fault ? "fail" : "warn"), list = need.findings;
  if (need.words === undefined) {
    return laneStop(ring, [overviewKind(need.kind), overviewName(need.name || need.file, need.kind, overviewOpens(need), list.some(function (one) { return !!one.at; })),
      el("span", { class: "ln-words" }, list.map(function (one) { return el("span", {}, [overviewMark(one.level === "fault"), overviewFindingWords(one) + " "]); }))], null, { class: "ov-need" });
  }
  var key = "same " + need.words, open = !!overview.all[key], kinds = list.every(function (one) { return one.kind === list[0].kind; }) ? list[0].kind : "";
  var way = el("button", { type: "button", id: "ov-same-" + overview.same++, class: "ln-name is-way ln-many", "aria-expanded": String(open), onclick: function () {
    slideBox(function () { var now = document.getElementById(way.id); return now && now.closest(".ln-stop"); }, function () { overview.all[key] = !open; renderOverview(); });
  } }, [el("span", { text: t(kinds === "commands" ? "ui.overview.someCommands" : kinds === "triggers" ? "ui.overview.someTriggers" : "ui.overview.somePlaces", { count: list.length }) }), el("i", { class: "ln-down" })]);
  return laneStop(ring, [kinds ? overviewKind(kinds) : null, way, el("span", { class: "ln-words" }, [overviewMark(need.fault), need.words])], open ? [plenty(list, function (one) {
    return plentyItem("", overviewName((one.kind === "commands" ? "/" : "") + str(one.name || one.file), one.kind, overviewOpens(one), !!one.at), str(one.file).split("/").pop(), str(one.file));
  }, function (one) { return one.name + " " + one.file; })] : null, { class: "ov-need" });
}
// When there are very many of them, the rest of them can be looked through
function overviewRest(needs) {
  return laneStop(knot("plain"), [el("span", { class: "ln-caption", text: t("ui.overview.otherNeeds") })], [plenty(needs, function (need) {
    var words = need.words || need.findings.map(overviewFindingWords).join(" ");
    return plentyItem(need.fault ? "fail" : "warn", overviewName(need.name || need.file || t("ui.overview.somePlaces", { count: need.findings.length }), need.kind, overviewOpens(need)), words, words);
  }, function (need) { return [need.name, need.file, need.words || need.findings.map(overviewFindingWords).join(" ")].join(" "); })], { class: "ov-others" });
}

function overviewStatus(facts) {
  var nodes = overview.nodes, needs = overviewGroups(facts.findings), proxy = facts.proxy || {}, shown = overviewFew(needs, "needs"), many = shown.length > 40;
  nodes.ring = knot("plain", "l");
  nodes.needs = el("h2", {});
  nodes.again = withIcon(el("button", { type: "button", id: "overview-again", class: "link page-tool is-icon", text: t("ui.overview.again"), onclick: function () { loadOverview(true); } }), "refresh");
  var rows = (many ? shown.slice(0, PLENTY_FEW) : shown).map(overviewNeed);
  if (many) rows.push(overviewRest(shown.slice(PLENTY_FEW)));
  return laneStop(nodes.ring, [
    el("div", { class: "ln-title", role: "status" }, [nodes.needs, el("p", { text: t("ui.overview.facts", { version: facts.version, proxy: (str(proxy.name) + " " + str(proxy.version).split(/[\s-]/)[0]).trim(), time: overviewWhen(facts.started) }) })]),
    spanPick(function () { loadOverview(); }), nodes.again,
    state.canEdit ? withIcon(el("button", { type: "button", id: "overview-add", class: "link page-tool", text: t("ui.presets.add"), onclick: function () { guardUnsaved(function () { openPresets(null); }); } }), "plus") : null
  ], [
    needs.length ? lane("off", rows, { id: "ov-needs" }) : null, overviewMore("needs", needs.length),
    state.draftsByKind.commands || state.draftsByKind.triggers ? el("p", { class: "ln-side ov-draft", text: t("ui.overview.draft") }) : null,
    overviewStations(facts)
  ], { class: "ln-first" });
}

// Players, commands, triggers and runs: how many, and the first few of each
function overviewStations(facts) {
  var nodes = overview.nodes, runs = facts.runs, lately = spanWords(runs.since, facts.now);
  function station(id, side, caption, rows, more, none, onclick) {
    nodes[id] = el("span", { class: "ln-number" }); nodes[id + "Label"] = el("span", { class: "ln-label" });
    return laneStop(knot("end"), [], [
      el("h3", {}, [onclick ? el("button", { type: "button", id: "ov-way-" + id, class: "ln-station", onclick: onclick }, [nodes[id], nodes[id + "Label"]]) : el("span", { class: "ln-station" }, [nodes[id], nodes[id + "Label"]])]),
      el("p", { class: "ln-side" }, side), el("p", { class: "ln-caption", text: caption }),
      rows.length ? lane("off", rows) : el("p", { class: "ln-side", text: none }), more
    ], { class: "ln-col", id: "ov-" + id });
  }
  function kind(name) { return function () { document.querySelector('.tab[data-kind="' + name + '"]').click(); }; }
  function row(list, name, way, middle) {
    var cells = overview.nodes[list][name] = { ring: knot("plain", "s"), value: el("span", { class: "ln-value" }) };
    cells.row = laneStop(cells.ring, [way, middle ? middle(cells) : el("span", { class: "ln-fill" }), cells.value], null, { class: "ln-row" });
    return cells.row;
  }
  function part(list) { return list.slice(0, fewOf(list)); }
  return lane("row", [
    station("players", [overviewFace("where")], t("ui.overview.servers"), part(facts.servers).map(function (one) {
      return row("servers", one.name, laneName(one.name), function (cells) { cells.bar = el("i"); return el("span", { class: "ln-bar", "aria-hidden": "true" }, [cells.bar]); });
    }), overviewMore("servers", facts.servers.length, 0, true), t("ui.overview.noServers")),
    station("commands", [overviewFace("commandsOff")], t("ui.overview.mostUsed", { time: lately }), part(facts.used).map(function (one) { return row("used", one.name, overviewName("/" + one.name, "commands", one.open)); }),
      overviewMore("used", facts.used.length, 0, true), t("ui.overview.usedNone", { time: lately }), kind("commands")),
    station("triggers", [overviewFace("triggersOff")], t("ui.overview.next"), part(facts.next).map(function (one) { return row("next", one.name, overviewName(one.name, "triggers", one.name)); }),
      overviewMore("next", facts.next.length, 0, true), t("ui.overview.nextNone"), kind("triggers")),
    station("runs", [overviewFace("since"), overviewFace("failed", "ln-bad")], t("ui.overview.lately"), part(runs.triggers).map(function (one) {
      return row("ran", one.name, overviewName(one.name, "triggers", one.name, true), function (cells) { cells.failed = el("span", { class: "ln-bad" }); cells.runs = el("span"); return el("span", { class: "ln-fill ln-times" }, [cells.failed, cells.runs]); });
    }), overviewMore("ran", runs.triggers.length, 0, true), t("ui.overview.ranNone", { time: lately }))
  ], { class: "ln-stations" });
}

// One of these lists in full, as wide as the page, under the stations
function overviewFull(facts) {
  var named = [t("ui.plenty.byName"), byName], runs = facts.runs, lately = spanWords(runs.since, facts.now);
  var of = {
    servers: function () { return [t("ui.overview.servers"), facts.servers, function (one) { return plentyItem(one.players ? "" : "plain", laneName(one.name), formatNumber(one.players)); }, [[t("ui.overview.byPlayers")], named]]; },
    used: function () { return [t("ui.overview.mostUsed", { time: lately }), facts.used, function (one) { return plentyItem("", overviewName("/" + one.name, "commands", one.open), "×" + formatNumber(one.runs) + " · " + overviewWhen(one.last)); },
      [[t("ui.overview.byOften")], [t("ui.overview.byLatest"), function (a, b) { return b.last - a.last; }], named]]; },
    next: function () { return [t("ui.overview.next"), facts.next, function (one) { return plentyItem("", overviewName(one.name, "triggers", one.name), overviewShortNext(one), [overviewNextWords(one), overviewOwnTime(one)].filter(Boolean).join(" · ")); }, [[t("ui.overview.bySoonest")], named]]; },
    ran: function () { return [t("ui.overview.latelyIn", { time: lately }), runs.triggers, function (one) {
      return plentyItem(one.failed ? "fail" : "", overviewName(one.name, "triggers", one.name, true), (one.failed ? t("ui.overview.failedRuns", { count: one.failed }) + " · " : "") + "×" + formatNumber(one.runs) + " · " + overviewWhen(one.last));
    }, [[t("ui.overview.byLatest")], [t("ui.overview.byOften"), function (a, b) { return b.runs - a.runs; }], [t("ui.overview.byFailed"), function (a, b) { return b.failed - a.failed; }], named]]; }
  }[overview.whole];
  if (!of) return null;
  of = of();
  return laneStop(knot("end"), [el("h3", { text: of[0] }), el("span", { class: "ln-side", text: formatNumber(of[1].length) }), el("span", { class: "ln-fill" }), laneTool("close", t("ui.renderReview.close"), function () {
    var from = document.getElementById("ov-more-" + overview.whole);
    overview.whole = null; renderOverview();
    from = from && document.getElementById(from.id); if (from) from.focus({ preventScroll: true });
  }, { id: "ov-whole-close" })], [plenty(of[1], of[2], function (one) { return one.name; }, of[3])], { id: "ov-whole" });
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
  var load = facts.load, nodes = overview.nodes, few = fewOf(load.rows);
  if (!load.rows.length && !load.look) return null;
  function row(key, who) {
    var cells = nodes.load[key] = { ring: knot("end", "s"), bar: el("i"), busy: el("span", { class: "ln-value ov-busy" }), rest: el("span", { class: "ln-value ov-details" }) };
    return laneStop(cells.ring, who(cells).concat([el("span", { class: "ln-bar", "aria-hidden": "true" }, [cells.bar]), cells.busy, cells.rest]), null, { class: "ln-row ov-load" });
  }
  var rows = overviewFew(load.rows, "load").map(function (one) {
    return row(overviewLoadKey(one), function (cells) {
      cells.waiting = el("span", { class: "ln-note hidden", title: t("ui.overview.loadIsWaitingWhy") });
      cells.slowed = el("span", { class: "ln-note is-warn hidden", text: t("ui.overview.loadSlowed") });
      return [overviewKind(one.kind), el("span", { class: "ov-who" }, [overviewName((one.kind === "commands" ? "/" : "") + one.name, one.kind, one.open), cells.waiting, cells.slowed])];
    });
  });
  if (load.rest.count && (overview.all.load || few === load.rows.length)) rows.push(row("rest", function (cells) { cells.others = el("span", { class: "ov-who ln-side" }); return [el("span"), cells.others]; }));
  if (load.look) rows.push(row("look", function () { return [el("span", { class: "ov-kind is-look", "aria-hidden": "true" }), el("span", { class: "ov-who ln-side", title: t("ui.overview.loadLookWhy"), text: t("ui.overview.loadLook") })]; }));
  nodes.loadRing = knot("end");
  nodes.loadBusy = el("p", { class: "ln-side" });
  nodes.loadHeldUp = el("p", { class: "ln-side is-warn hidden" });
  return laneStop(nodes.loadRing, [el("h3", { text: t("ui.overview.load") }), nodes.loadBusy], [nodes.loadHeldUp, lane("off", rows), overviewMore("load", load.rows.length)], { id: "ov-load" });
}

function overviewLoadNumbers() {
  var load = overview.facts.load, nodes = overview.nodes, most = load.rows.concat(load.look || [], load.rest).reduce(function (sofar, one) { return Math.max(sofar, one.busy); }, 1);
  if (!nodes.loadBusy) return;
  var time = overviewSpan(load.covered < 60000 ? load.covered : Math.round(load.covered / 60000) * 60000);
  overviewPut(nodes.loadBusy, t("ui.overview.loadBusy", { busy: overviewTook(load.busy), time: time, share: overviewShare(load) }) + (load.waiting ? " " + t("ui.overview.loadWaiting", { count: load.waiting }) : ""));
  nodes.loadHeldUp.classList.toggle("hidden", !load.behind);
  overviewRing(nodes.loadRing, load.behind ? "warn" : "end");
  overviewPut(nodes.loadHeldUp, load.behind ? t("ui.overview.loadHeldUp", { count: load.behind, slow: load.slow }) : "");
  function put(key, one, runs) {
    var cells = nodes.load[key];
    if (!cells || !one) return null;
    overviewPut(cells.busy, overviewTook(one.busy));
    overviewPut(cells.rest, runs ? t("ui.overview.loadDetails", { runs: one.runs, longest: overviewTook(one.longest) }) : t("ui.overview.loadLongest", { longest: overviewTook(one.longest) }));
    overviewBar(cells.bar, one.busy / most);
    return cells;
  }
  load.rows.forEach(function (one) {
    var cells = put(overviewLoadKey(one), one, true);
    if (!cells) return;
    overviewPut(cells.waiting, one.waiting ? t("ui.overview.loadIsWaiting", { count: one.waiting }) : "");
    cells.waiting.classList.toggle("hidden", !one.waiting);
    cells.slowed.classList.toggle("hidden", !one.slowed);
    cells.slowed.title = one.slowed ? t("ui.overview.loadSlowedWhy", { count: one.slowed }) : "";
    overviewRing(cells.ring, one.slowed ? "warn" : "end");
  });
  var rest = put("rest", load.rest, true);
  if (rest) overviewPut(rest.others, t("ui.overview.loadRest", { count: load.rest.count }));
  put("look", load.look, false);
}

// ---- drawing ------------------------------------------------------------------------------------------------------------
function renderOverview(failure) {
  var host = document.getElementById("overview-host"), facts = overview.facts;
  if (!host || !state.overviewOpen) return;
  var focused = host.contains(document.activeElement) ? document.activeElement.id : ""; // drawn again, it keeps the focus
  host.textContent = "";
  overview.nodes = { servers: {}, used: {}, next: {}, ran: {}, load: {} };
  overview.same = 0;
  if (failure) { host.appendChild(errorBox(failure, function () { loadOverview(true); })); drawPageLanes(); return; }
  if (!facts) { host.appendChild(el("p", { class: "muted", role: "status", text: t("ui.overview.loading") })); drawPageLanes(); return; }
  // a server with nothing of its own is asked first what it wants to do (start.js)
  if (facts.fresh && state.canEdit) host.appendChild(startPage("overview"));
  host.appendChild(lane("through", [overviewStatus(facts), overviewFull(facts), overviewLoad(facts)].filter(Boolean), { class: "ln-page" }));
  overviewNumbers();
  if (focused && document.getElementById(focused)) document.getElementById(focused).focus({ preventScroll: true });
}
// While somebody looks through a long list nothing is drawn again under their hands: only the numbers outside of it change
function overviewDraw() { if (document.querySelector("#overview-host .ln-plenty")) overviewNumbers(); else renderOverview(); }

function overviewPut(node, text) { if (node && node.textContent !== text) node.textContent = text; }
function overviewRing(ring, kind) { if (ring.getAttribute("data-kind") !== kind) ring.setAttribute("data-kind", kind); }
function overviewBar(bar, part) { var wide = part ? Math.max(2, Math.round(part * 1000) / 10) + "%" : "0px"; if (bar.style.width !== wide) bar.style.width = wide; }
// "14:05" beside a name, with the day when that is not today; or "every 5 minutes"
function overviewShortNext(one) { return one.at ? overviewNextTime(one, overview.facts.now).time : t("ui.overview.every", { every: overviewSpan(one.every) }); }

function overviewNumbers() {
  var facts = overview.facts, nodes = overview.nodes, runs = facts.runs;
  if (!nodes.ring) return;
  // a trigger whose runs began to fail while the page is open is counted at once, and shown when somebody asks
  var known = Object.create(null), places = Object.create(null);
  facts.findings.forEach(function (finding) { places[[finding.kind, finding.file, finding.name].join("\n")] = true; if (finding.at) known[finding.name] = true; });
  var fresh = runs.needsLook.filter(function (name) { return !known[name]; }).length, count = Object.keys(places).length + fresh;
  var kind = fresh || facts.findings.some(function (finding) { return finding.level === "fault"; }) ? "fail" : count ? "warn" : "end";
  if (nodes.ring.getAttribute("data-kind") !== kind) {
    overviewRing(nodes.ring, kind);
    nodes.ring.textContent = "";
    nodes.ring.appendChild(kind === "end" ? knotIcon("tick") : el("b", { text: "!" }));
  }
  overviewPut(nodes.needs, count ? t("ui.overview.needs", { count: count }) : t("ui.overview.fine"));
  nodes.needs.title = t("ui.overview.looked", { commands: facts.commands.on, triggers: facts.triggers.on });
  overviewPut(nodes.again.querySelector(".btn-label"), fresh ? t("ui.overview.show") : t("ui.overview.again"));
  nodes.again.classList.toggle("is-icon", !fresh);
  nodes.again.title = fresh ? "" : t("ui.overview.again");

  var busy = facts.servers.filter(function (one) { return one.players; }).length;
  overviewPut(nodes.players, formatNumber(facts.players));
  overviewPut(nodes.playersLabel, t("ui.overview.players", { count: facts.players }));
  overviewPut(nodes.where, facts.players ? t("ui.overview.onServers", { count: busy, all: facts.servers.length }) : t("ui.overview.onNone"));
  ["commands", "triggers"].forEach(function (kind) {
    overviewPut(nodes[kind], formatNumber(facts[kind].on));
    overviewPut(nodes[kind + "Label"], t(kind === "commands" ? "ui.overview.commands" : "ui.overview.triggers", { count: facts[kind].on }));
    overviewPut(nodes[kind + "Off"], facts[kind].off ? t("ui.overview.off", { count: facts[kind].off }) : t(facts[kind].on ? "ui.overview.noneOff" : "ui.overview.noneYet"));
  });
  overviewPut(nodes.runs, formatNumber(runs.total));
  overviewPut(nodes.runsLabel, t("ui.overview.runs", { count: runs.total }));
  overviewPut(nodes.since, spanWords(runs.since, facts.now) + (runs.failed ? ", " : ""));
  overviewPut(nodes.failed, runs.failed ? t("ui.overview.failedRuns", { count: runs.failed }) : "");

  function rows(list, of, put) { list.forEach(function (one) { var cells = of[one.name]; if (cells) put(cells, one); }); }
  var most = facts.servers.reduce(function (sofar, one) { return Math.max(sofar, one.players); }, 1);
  rows(facts.servers, nodes.servers, function (cells, one) {
    overviewPut(cells.value, formatNumber(one.players));
    overviewBar(cells.bar, one.players / most);
    overviewRing(cells.ring, one.players ? "end" : "plain"); // the branch to a server is lit while somebody is on it
  });
  rows(facts.used, nodes.used, function (cells, one) { overviewRing(cells.ring, "end"); overviewPut(cells.value, formatNumber(one.runs)); });
  rows(facts.next, nodes.next, function (cells, one) {
    overviewRing(cells.ring, "end"); overviewPut(cells.value, overviewShortNext(one));
    cells.value.title = [overviewNextWords(one), overviewOwnTime(one)].filter(Boolean).join(" · ");
  });
  rows(runs.triggers, nodes.ran, function (cells, one) {
    overviewRing(cells.ring, one.failed ? "fail" : "end");
    overviewPut(cells.failed, one.failed ? t("ui.overview.failedRuns", { count: one.failed }) : "");
    overviewPut(cells.runs, one.failed ? "" : "×" + formatNumber(one.runs)); // the name needs the room
    cells.runs.parentNode.title = "×" + formatNumber(one.runs);
    overviewPut(cells.value, overviewWhen(one.last));
  });
  overviewLoadNumbers();
  drawPageLanes();
}
