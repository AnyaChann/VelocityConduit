"use strict";

// M40a: the way in, and what comes after. A server with nothing of its own is asked what it wants to do, on the Overview
// and in the empty area beside the list; a server in use has the same page there, as the quick way to the next thing. A job
// opens the questions of one preset at once. When it is saved, a panel says what happens now, so that nobody waits for
// something that comes later or for somebody else.

// The jobs most networks begin with: the preset that does it, an icon, and what it is called here.
var START_JOBS = [
  { preset: "first-join", icon: "userplus", name: "ui.start.firstJoin", text: "ui.start.firstJoinText" },
  { preset: "server-shortcut", icon: "terminal", name: "ui.start.shortcut", text: "ui.start.shortcutText" },
  { preset: "link", icon: "link", name: "ui.start.link", text: "ui.start.linkText" },
  { preset: "announcement", icon: "megaphone", name: "ui.start.announce", text: "ui.start.announceText" },
  { preset: "restart", icon: "calendar", name: "ui.start.restart", text: "ui.start.restartText" },
  { preset: "staff-chat", icon: "chat", name: "ui.start.staffChat", text: "ui.start.staffChatText" }
];

// where: "overview", or the kind of the list beside it. Both can be in the document at once, so a button is named by
// data-start and not by an id.
function startPage(where) {
  var overview = where === "overview", title = "start-title-" + where;
  function other(id, words, open) {
    return el("button", { type: "button", "data-start": id, class: "link btn-sm", text: words, onclick: function () { guardUnsaved(open); } });
  }
  function blank(kind) {
    return other("blank-" + kind, t(kind === "triggers" ? "ui.presets.blankTrigger" : "ui.presets.blankCommand"), function () { openBlank(kind); });
  }
  return el("section", { class: "start" + (overview ? "" : " detail-empty"), "aria-labelledby": title }, [
    el(overview ? "h3" : "h2", { id: title, text: t(state.fresh ? "ui.start.title" : "ui.start.titleNext") }),
    el("p", { class: "start-hint", text: t(state.fresh ? "ui.start.hint" : "ui.start.hintNext") }),
    el("ul", { class: "start-jobs" }, START_JOBS.map(function (job) {
      return el("li", {}, [el("button", { type: "button", "data-start": job.preset, class: "start-job", onclick: function () { guardUnsaved(function () { openPresets(null, job); }); } }, [
        el("span", { class: "start-icon is-" + job.icon, "aria-hidden": "true" }),
        el("span", { class: "start-job-text" }, [el("span", { class: "start-job-name", text: t(job.name) }), el("span", { class: "start-job-desc", text: t(job.text) })])
      ])]);
    })),
    el("div", { class: "start-other" }, [other("all", t("ui.start.all"), function () { openPresets(null); })]
      .concat(overview ? [blank("commands"), blank("triggers")] : [blank(where)], [other("import", t("ui.import.open"), openImportDialog)]))
  ]);
}

// The area beside the list while nothing is open. A phone never shows it: there the list has the width to itself. Who may
// only read has nothing to start, so the plain sentence stays. It waits for the list, which says what kind of server it is.
function startArea() {
  if (!state.canEdit) return el("p", { class: "muted detail-empty", text: t("detail.empty") });
  return typeof state.fresh === "boolean" ? startPage(state.kind) : null;
}
function startSync() {
  var detail = document.getElementById("detail"), shown = detail.querySelector(":scope > .detail-empty");
  if (detail.firstElementChild && !shown) return; // something is open there
  var words = [I18N.locale, state.kind, state.fresh, state.canEdit].join(" ");
  if (shown && shown.startWords === words) return;
  var area = startArea();
  detail.textContent = "";
  if (!area) return;
  area.startWords = words;
  detail.appendChild(area);
}

// ---- after Save ---------------------------------------------------------------------------------------------------------
// What a definition does from now on. facts: the Overview's answer, which knows when the clock starts it next.
function savedWords(d, facts) {
  if (d.kind === "commands") return d.permission ? t("ui.saved.permission", { permission: d.permission }) : t("ui.saved.command");
  var clock = facts && facts.next.filter(function (one) { return one.name === d.name; })[0];
  if (clock && clock.at) return t("ui.saved.at", overviewNextTime(clock, facts.now));
  if (clock) return t("ui.saved.every", { every: overviewSpan(clock.every) });
  if (d.details.length) return t("ui.saved.timed"); // the clock's answer did not come in time
  if (d.events.indexOf("first_join") >= 0) return t("ui.saved.firstJoin");
  return t("ui.saved.event", { event: d.events.map(function (id) { return inSentence(typeLabel(id, "triggers")); }).join(t("ui.conditions.or")) });
}

// made: the definitions of the server's answer; schemas: what conditionWords needs to read their conditions
function openSaved(made, enabled, schemas, facts) {
  // the triggers of a chain follow the one that starts it, so only that one is worth a line
  var begins = made.filter(function (d) { return d.kind === "commands" || d.events.some(function (event) { return event !== "chain"; }); });
  if (!begins.length) begins = made.slice(0, 1);
  var first = begins[0], many = made.length > 1, overview = state.overviewOpen, opened = false;
  function named(d) { return d.kind === "commands" ? "/" + str(d.command).replace(/^\//, "").split(" ")[0] : d.name; }
  function onlyIf(d) {
    var player = conditionWords(schemas, "conditions", d.conditions);
    var proxy = conditionWords(schemas, "proxy_conditions", d.proxyConditions);
    var words = player && proxy ? player + t("ui.flow.and") + proxy : player || proxy;
    return words ? t("ui.createTriggerConditionEditor.runsOnlyIf", { conditions: words }) : "";
  }
  var ui = presetFrame("saved-overlay", function () {
    if (opened) return;
    // back to what was made: the button that led here may be gone with the start page
    var next = overview ? document.getElementById("overview-add") : flashInList(first.name);
    if (next) next.focus({ preventScroll: true });
  });
  if (many) {
    var commands = made.filter(function (d) { return d.kind === "commands"; }).length;
    ui.setTitle(t(enabled ? "ui.saved.manyOn" : "ui.saved.manyOff", { what: presetAmount({ commands: commands, triggers: made.length - commands }) }));
  } else ui.setTitle(t(enabled ? "ui.saved.on" : "ui.saved.off", { name: named(first) }));
  ui.dialog.querySelector(".ps-title").prepend(el("span", { class: "saved-mark" + (enabled ? "" : " is-off"), "aria-hidden": "true" }, [explorerActionIcon("check")]));
  ui.setBody("saved-body", !enabled ? [el("p", { text: t(many ? "ui.saved.whenManyOff" : "ui.saved.whenOff") })] : begins.map(function (d) {
    var words = [savedWords(d, facts), onlyIf(d)].filter(Boolean).join(" ");
    return el("p", {}, [many ? el("strong", { class: "mono", text: named(d) }) : null, el("span", { text: words })]);
  }));
  var showing = hasShow(first.events);
  if (showing) ui.body.appendChild(el("p", { class: "saved-see", text: t("ui.show.seeNow") }));
  var done = el("button", { type: "button", class: "link", id: "saved-done", text: t("ui.saved.done"), onclick: ui.close });
  var show = showing && showButton("saved-show", "primary", function (event) { showMe(first.kind, first.name, event.currentTarget, ui.close); });
  ui.setFoot([el("button", { type: "button", class: "link", id: "saved-more", text: t("ui.saved.more"), onclick: function () {
    opened = true;
    ui.close();
    navOpenedForUser();
    navShowDefinitions(first.kind, first.name);
    state.revealSelection = true;
    loadList();
  } }), done].concat(show || []));
  (show || done).focus();
}

// After Save from a preset: what lies behind shows the new definition, and the panel says what it does from now on.
// close: takes the questions away, once the panel can take their place.
function presetSaved(got, enabled, schemas, close) {
  var made = got.definitions, first = made[0], timed = enabled && made.some(function (d) { return d.kind === "triggers"; });
  // when the clock starts it is known to the server alone; without an answer the panel does without
  var asked = !timed ? Promise.resolve(null)
    : Promise.race([api("/api/overview"), new Promise(function (resolve) { setTimeout(resolve, 2000, null); })]).catch(function () { return null; });
  asked.then(function (facts) {
    close();
    if (state.overviewOpen) loadOverview();
    else {
      if (state.kind !== first.kind) { navOpenedForUser(); navShowDefinitions(first.kind); }
      state.revealName = first.name;
      clearSearch(); // a search could hide it; this loads the list
    }
    openSaved(made, enabled, schemas, facts);
  });
}
