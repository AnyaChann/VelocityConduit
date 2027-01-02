"use strict";

// M30: a dry run beside a trigger (POST /api/triggers/{name}/dryrun), the twin of /velocityconduit editor dryrun. The
// facts are assumed (an event, a player, a server, permissions, a login method, how many are online, a first join);
// the trace says which checks pass and which actions would run. Your open draft of this trigger when there is one,
// else the trigger as saved. Nothing runs, nothing is sent, nothing is opened or written.
// M31: beside a command too (POST /api/commands/{name}/dryrun): the line a player types, read as the proxy reads it.
var dryRunSeq = 0;

function dryRunFold(d) {
  // data-scratch: what is typed here is assumed facts, not draft input (no unsaved-input prompt, no recovery)
  var body = el("div", { id: "dryrun-body", class: "dryrun-body ln-tab", "data-scratch": "true" });
  var fold = el("details", { id: "dryrun-fold", class: "stage-details dryrun-fold" }, [
    el("summary", { text: t("ui.dryRun.title") }),
    body
  ]);
  var built = false;
  var kind = state.kind === "commands" ? "commands" : "triggers";
  function build() {
    if (built) return;
    built = true;
    if (kind === "commands") renderCommandDryRunForm(d, body);
    else renderDryRunForm(d, body);
    drawTabLanes(); // it is built a moment after the tab was opened: what was drawn then found nothing
  }
  fold.open = !!(state.openFolds && state.openFolds["dryrun-fold"]);
  fold.addEventListener("toggle", function () {
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds["dryrun-fold"] = fold.open;
    if (fold.open) build();
  });
  if (fold.open) build();
  return fold;
}

// The trigger's own events first (from its settings, or the list's type column when it is read-only).
function dryRunEvents(d) {
  var own = d && d.trigger && Array.isArray(d.trigger.events) ? d.trigger.events.map(String)
    : String((d && d.type) || "").split(/[\s,]+/).filter(Boolean);
  return own.filter(function (event, index) { return own.indexOf(event) === index; });
}

function dryRunField(label, control, hint) {
  return el("div", { class: "dryrun-field" }, [
    el("label", { for: control.id, text: label }),
    control,
    hint ? el("p", { class: "muted small", text: hint }) : null
  ]);
}

// M44d: what is assumed are the first stops of the line, each a question with its fields; then the button, a ring on it as well,
// and below that the answer (renderDryRunResult).
function dryRunAsks(words, fields, inside, extra) {
  return laneStop(knot("end"), [el("span", { class: "dryrun-ask", text: words }), el("div", { class: "dryrun-answers" }, fields)], inside, Object.assign({ class: "dryrun-question" }, extra || {}));
}
function dryRunButton(intro) {
  var run = el("button", { type: "button", id: "dryrun-run", class: "ln-run" }, [knot("end", "xl", knotIcon("play")), el("strong", { text: t("ui.dryRun.run") })]);
  return { run: run, stop: function (inside) { return laneStop(run, [el("p", { class: "ln-side", text: intro })], inside, { class: "dryrun-go" }); } };
}

function renderDryRunForm(d, body) {
  body.textContent = "";
  var callers = el("div", { id: "dryrun-callers", class: "dryrun-callers", hidden: true });
  var events = dryRunEvents(d);
  var event = el("select", { id: "dryrun-event" });
  events.forEach(function (id) { event.appendChild(el("option", { value: id, text: typeLabel(id, "triggers") })); });
  event.appendChild(el("option", { value: "", text: t("ui.dryRun.noEvent") }));
  // An event a dry run can assume comes first; "only when another trigger starts it" starts nothing by itself.
  var capabilities = (d.trigger && d.trigger.eventCapabilities) || {};
  var starting = events.filter(function (id) { return !capabilities[id] || capabilities[id].indexOf("event_source") >= 0; });
  if (starting.length) event.value = starting[0];
  var player = el("input", { id: "dryrun-player", type: "text", maxlength: "32", autocomplete: "off", list: "dryrun-players", placeholder: t("ui.dryRun.playerPlaceholder") });
  var players = el("datalist", { id: "dryrun-players" });
  var server = el("input", { id: "dryrun-server", type: "text", maxlength: "64", autocomplete: "off", list: "dryrun-servers", placeholder: t("ui.dryRun.serverPlaceholder") });
  var servers = el("datalist", { id: "dryrun-servers" });
  // M31: the permissions are a choice, an ordinary player (none) first, so a permission condition has an answer
  var permissions = dryRunPermissionChoice(["none", "all", "some"]);
  var auth = el("input", { id: "dryrun-auth", type: "text", maxlength: "32", autocomplete: "off", placeholder: t("ui.dryRun.authPlaceholder") });
  var online = el("input", { id: "dryrun-online", type: "number", min: "0", max: "100000", step: "1" });
  var firstJoin = el("input", { id: "dryrun-firstjoin", type: "checkbox" });
  var firstJoinHint = el("p", { class: "muted small", text: t("ui.dryRun.firstJoinFromEvent") });
  loadLiveFacts().then(function (facts) {
    (facts && Array.isArray(facts.players) ? facts.players : []).forEach(function (name) { players.appendChild(el("option", { value: String(name) })); });
    (facts && Array.isArray(facts.servers) ? facts.servers : []).forEach(function (name) { servers.appendChild(el("option", { value: String(name) })); });
    if (facts && facts.available && !online.value) online.value = String(Number(facts.onlinePlayers) || 0);
  });
  // a first_join event is a first visit: the box follows the event instead of asking twice
  function syncFirstJoin() {
    var implied = event.value === "first_join";
    firstJoin.disabled = implied;
    if (implied) firstJoin.checked = true;
    firstJoinHint.hidden = !implied;
  }
  event.addEventListener("change", syncFirstJoin);
  syncFirstJoin();
  // nobody is there when something happens to the whole proxy
  function syncWho() {
    var nobody = !!event.value && triggerExecutionContext([event.value], d.trigger && d.trigger.scope, d.trigger && d.trigger.eventContexts) === "proxy";
    [player, auth, firstJoin, permissions.mode].forEach(function (control) { control.closest(".dryrun-field, .dryrun-tick").hidden = nobody; });
    asks[1].hidden = nobody;
    if (nobody) { player.value = auth.value = ""; firstJoin.checked = false; permissions.mode.value = "none"; permissions.mode.dispatchEvent(new Event("change")); }
  }
  event.addEventListener("change", syncWho);

  var asks = [dryRunAsks(t("ui.dryRun.when"), [dryRunField(t("ui.dryRun.event"), event)], [callers]),
    dryRunAsks(t("ui.dryRun.whom"), [dryRunField(t("ui.dryRun.player"), player), dryRunField(t("ui.dryRun.permissionMode"), permissions.mode), permissions.field]),
    dryRunAsks(t("ui.dryRun.where"), [dryRunField(t("ui.dryRun.server"), server)])];
  // the facts few triggers read, folded away
  var more = el("details", { id: "dryrun-more", class: "dryrun-more" }, [
    el("summary", { text: t("ui.dryRun.moreFacts") }),
    el("div", { class: "dryrun-grid" }, [
      dryRunField(t("ui.dryRun.auth"), auth),
      dryRunField(t("ui.dryRun.online"), online)
    ]),
    el("label", { class: "dryrun-tick", for: "dryrun-firstjoin" }, [firstJoin, el("span", { text: t("ui.dryRun.firstJoin") })]),
    firstJoinHint
  ]);
  syncWho();
  var go = dryRunButton(t("ui.dryRun.intro")), run = go.run;
  var result = el("div", { id: "dryrun-result", class: "dryrun-result", "aria-live": "polite" });
  var supposed = dryRunSupposing(result, ask);
  function ask() {
    var request = supposed({});
    if (event.value) request.event = event.value;
    if (player.value.trim()) request.player = player.value.trim();
    if (server.value.trim()) request.server = server.value.trim();
    if (auth.value.trim()) request.auth = auth.value.trim();
    if (online.value !== "" && isFinite(Number(online.value))) request.online = Math.max(0, Math.floor(Number(online.value)));
    if (firstJoin.checked) request.firstJoin = "true";
    var nodes = permissions.value();
    if (nodes) request.permissions = nodes;
    var seq = ++dryRunSeq;
    run.disabled = true;
    dryRunWaits(result);
    api("/api/triggers/" + encodeURIComponent(d.name) + "/dryrun", { method: "POST", body: request }).then(function (resp) {
      if (seq === dryRunSeq && result.isConnected) renderDryRunResult(result, resp || {});
    }, function (error) {
      if (seq !== dryRunSeq || !result.isConnected) return;
      delete result._answered;
      result.textContent = "";
      result.appendChild(el("p", { class: "error small", text: t("ui.dryRun.failed", { message: str(error && error.message) }) }));
    }).then(function () { run.disabled = false; });
  }
  run.addEventListener("click", ask);
  body.appendChild(lane("through", asks.concat([laneStop(knot("plain", "s"), [more], null, { class: "dryrun-question is-more", "data-goes": "" }), go.stop(), result])));
  body.appendChild(players);
  body.appendChild(servers);
  renderDryRunCallers(d, callers);
}

// M36e: a trigger that only another one starts says so above the form, with a way to each trigger that starts it: the dry
// run of that one shows the whole chain. Who they are is known once the links are loaded, and links.js calls this again.
function renderDryRunCallers(d, place) {
  var host = place || document.getElementById("dryrun-callers");
  if (!host || !d) return;
  var capabilities = (d.trigger && d.trigger.eventCapabilities) || {};
  var events = dryRunEvents(d);
  var callers = linkCallers(d.name);
  host.textContent = "";
  host.hidden = !events.length || !callers.length
    || events.some(function (id) { return !capabilities[id] || capabilities[id].indexOf("event_source") >= 0; });
  if (host.hidden) return;
  host.appendChild(el("p", { text: t("ui.dryRun.startedBy") }));
  host.appendChild(el("ul", { class: "flow-links" }, callers.slice(0, fewOf(callers)).map(function (one) {
    return el("li", {}, [el("button", { type: "button", class: "flow-chip flow-link", title: t("ui.flowTriggerStages.open", { from: linkName(one.node) }), text: linkName(one.node),
      onclick: function () { navigateToDefinition(one.node.kind, one.node.name); } })]);
  })));
}

// M44d: a condition that cannot be worked out here (a variable, the time, another plugin) has its question in the answer: suppose it
// is true, or false. The trace is then asked for again, with every answer given so far. Returns what adds them to a request.
function dryRunSupposing(result, again) {
  var answers = Object.create(null);
  result._suppose = function (key, holds) {
    if (answers[key] === holds) delete answers[key]; // pressed once more: not supposed any longer
    else answers[key] = holds;
    result._answered = key;
    again();
  };
  return function (request) {
    if (Object.keys(answers).length) request.suppose = answers;
    return request;
  };
}
// The answer stays where it is while a condition of it is answered; otherwise a new one is on its way
function dryRunWaits(result) {
  if (result._answered !== undefined) return;
  result.textContent = "";
  result.appendChild(el("p", { class: "muted small", text: t("ui.dryRun.running") }));
}
var dryRunAnswer = null; // of the answer being drawn
function dryRunQuestions(line) {
  var asks = Array.isArray(line.asks) ? line.asks : [];
  return !dryRunAnswer || !asks.length ? null : el("div", { class: "dryrun-supposes" }, asks.map(function (ask) {
    var whole = JSON.stringify(ask.conditions) === JSON.stringify(line.conditions);
    var what = dryRunSays(ask) || ask.key, answer = dryRunAnswer;
    return el("div", { class: "dryrun-suppose", role: "group", "aria-label": t("ui.dryRun.suppose.that", { conditions: what }) }, [
      el("span", { text: whole ? t("ui.dryRun.suppose.this") : t("ui.dryRun.suppose.that", { conditions: what }) }),
      el("span", { class: "dryrun-answer" }, [true, false].map(function (holds) {
      return el("button", { type: "button", class: "ln-pick", "data-ask": ask.key, "aria-pressed": String(ask.holds === holds), text: holds ? t("ui.dryRun.suppose.holds") : t("ui.dryRun.suppose.fails"),
        onclick: function () { answer(ask.key, holds); } });
      }))]);
  }));
}

// M31: whose permissions to assume, as a choice: none (an ordinary player), every one ("*", like an admin), or a
// list typed in a field shown only then. value() is the list to send, or null when nothing is assumed.
function dryRunPermissionChoice(order) {
  var labels = { none: t("ui.dryRun.permissionNone"), all: t("ui.dryRun.permissionAll"), some: t("ui.dryRun.permissionSome") };
  var mode = el("select", { id: "dryrun-permission-mode" }, order.map(function (value) { return el("option", { value: value, text: labels[value] }); }));
  var input = el("input", { id: "dryrun-permissions", type: "text", maxlength: "512", autocomplete: "off", placeholder: t("ui.dryRun.permissionsPlaceholder") });
  var field = dryRunField(t("ui.dryRun.permissions"), input, t("ui.dryRun.permissionSomeHint"));
  field.hidden = true;
  mode.addEventListener("change", function () {
    field.hidden = mode.value !== "some";
    if (!field.hidden) input.focus();
  });
  return {
    mode: mode,
    field: field,
    value: function () {
      if (mode.value === "all") return ["*"];
      if (mode.value === "none") return [];
      var nodes = input.value.split(/[\s,]+/).map(function (node) { return node.trim(); }).filter(Boolean);
      return nodes.length ? nodes : null;
    }
  };
}

// ---- M31: a command ----
// The command's own line as written ("/warp [target:word]"), shown as what the line may hold.
function dryRunCommandUsage(d) {
  var fields = d && d.form && Array.isArray(d.form.fields) ? d.form.fields : [];
  for (var i = 0; i < fields.length; i++) {
    if (fields[i] && fields[i].key === "command" && fields[i].value) return String(fields[i].value);
  }
  return "";
}

function renderCommandDryRunForm(d, body) {
  body.textContent = "";
  var usage = dryRunCommandUsage(d);
  var line = el("input", { id: "dryrun-line", type: "text", maxlength: "256", autocomplete: "off", spellcheck: "false", class: "mono",
    placeholder: t("ui.dryRun.linePlaceholder", { line: "/" + d.name }) });
  line.value = "/" + d.name + " ";
  // who types the line, and where: not the line's own arguments (a player argument is typed in the line)
  var player = el("input", { id: "dryrun-player", type: "text", maxlength: "32", autocomplete: "off", list: "dryrun-players", placeholder: t("ui.dryRun.typerPlaceholder") });
  var players = el("datalist", { id: "dryrun-players" });
  var server = el("input", { id: "dryrun-server", type: "text", maxlength: "64", autocomplete: "off", list: "dryrun-servers", placeholder: t("ui.dryRun.serverPlaceholder") });
  var servers = el("datalist", { id: "dryrun-servers" });
  // their permissions: every one by default (what the command does), none, or a list
  var permissions = dryRunPermissionChoice(["all", "none", "some"]);
  loadLiveFacts().then(function (facts) {
    (facts && Array.isArray(facts.players) ? facts.players : []).forEach(function (name) { players.appendChild(el("option", { value: String(name) })); });
    (facts && Array.isArray(facts.servers) ? facts.servers : []).forEach(function (name) { servers.appendChild(el("option", { value: String(name) })); });
  });

  var lineField = dryRunField(t("ui.dryRun.line"), line, usage ? t("ui.dryRun.lineHint", { usage: usage }) : t("ui.dryRun.lineHintPlain"));
  lineField.classList.add("dryrun-field-wide");
  var go = dryRunButton(t("ui.dryRun.commandIntro")), run = go.run;
  var result = el("div", { id: "dryrun-result", class: "dryrun-result", "aria-live": "polite" });
  // M43c: with several ways to type it, which one takes the line, told while it is typed
  var ways = el("div", { class: "try-host", role: "status" }), asked = 0, asking = null;
  function askWays() {
    var turn = ++asked, request = asRequest();
    api("/api/commands/" + encodeURIComponent(d.name) + "/dryrun", { method: "POST", body: request }).then(function (resp) {
      if (turn === asked && ways.isConnected) drawWays(ways, resp && resp.ways, request.permissions);
    }).catch(function () { /* the button says what is wrong */ });
  }
  function askSoon() { clearTimeout(asking); asking = setTimeout(askWays, 250); }
  line.addEventListener("input", askSoon);
  body.addEventListener("change", askSoon);
  function asRequest() {
    var request = {};
    if (line.value.trim()) request.line = line.value.trim();
    if (player.value.trim()) request.player = player.value.trim();
    if (server.value.trim()) request.server = server.value.trim();
    var nodes = permissions.value();
    if (nodes) request.permissions = nodes;
    return request;
  }
  var supposed = dryRunSupposing(result, submit);
  function submit() {
    var request = supposed(asRequest());
    clearTimeout(asking);
    var seq = ++dryRunSeq, turn = ++asked;
    run.disabled = true;
    dryRunWaits(result);
    api("/api/commands/" + encodeURIComponent(d.name) + "/dryrun", { method: "POST", body: request }).then(function (resp) {
      if (turn === asked && ways.isConnected) drawWays(ways, resp && resp.ways, request.permissions);
      if (seq === dryRunSeq && result.isConnected) renderDryRunResult(result, resp || {}, true);
    }, function (error) {
      if (seq !== dryRunSeq || !result.isConnected) return;
      delete result._answered;
      result.textContent = "";
      result.appendChild(el("p", { class: "error small", text: t("ui.dryRun.failed", { message: str(error && error.message) }) }));
    }).then(function () { run.disabled = false; });
  }
  run.addEventListener("click", submit);
  // Enter in the line runs it, as typing the command would
  line.addEventListener("keydown", function (event) {
    if (event.key === "Enter" && !event.isComposing) { event.preventDefault(); submit(); }
  });
  body.appendChild(lane("through", [
    dryRunAsks(t("ui.dryRun.typed"), [lineField], [ways]),
    dryRunAsks(t("ui.dryRun.byWhom"), [dryRunField(t("ui.dryRun.typer"), player), dryRunField(t("ui.dryRun.permissionMode"), permissions.mode), permissions.field]),
    dryRunAsks(t("ui.dryRun.where"), [dryRunField(t("ui.dryRun.typerServer"), server)]),
    go.stop(), result
  ]));
  body.appendChild(players);
  body.appendChild(servers);
  if (waysCount() > 1) askWays();
}

// Every way to type it, the one that takes the line marked, and why each other one does not
function drawWays(host, ways, permissions) {
  host.textContent = "";
  if (!Array.isArray(ways) || ways.length < 2) return;
  host.appendChild(el("ol", { class: "try-ways" }, ways.map(function (way) {
    var denied = !way.takes && way.permission && Array.isArray(permissions) && permissions.indexOf(way.permission) < 0 && permissions.indexOf("*") < 0 && way.why && way.why.key === "preview.dry.way.other";
    var values = way.values || {};
    return el("li", { class: "try-way" + (way.takes ? " is-taken" : "") }, [el("span", { class: "try-dot", "aria-hidden": "true" }), typedLine(way), el("span", { class: "try-words" }, way.takes
      ? [el("span", { class: "try-takes", text: t("ui.try.takes") })].concat(Object.keys(values).map(function (name) { return el("span", { class: "try-value" }, [el("span", { text: name + " = " }), el("b", { text: values[name] })]); }))
      : [el("span", { class: "try-why", text: denied ? t("ui.try.denied", { permission: way.permission }) : way.why ? renderServerText(way.why) || "" : "" })])]);
  })));
  if (!ways.some(function (way) { return way.takes; })) host.appendChild(el("p", { class: "try-said muted small", text: t("ui.try.nobody") }));
}

// ---- the result ----
// M36e: at the top the verdict; under it the checks, each with a mark; then what it would do, in rows that read like the editor's
// own (a trigger it starts is indented under its row), and the notes. M44d: all of it stops on the line of the page (lanes.js):
// the verdict, each check and each action is a ring, and what is inside an action hangs from that one's. The words are the page's own,
// chosen by the key of each line; a line whose key is not known here is shown in the server's words.
function dryRunParam(line, name) {
  var params = line.text && line.text.params;
  var value = params ? params[name] : null;
  if (value === null || value === undefined) return "";
  return typeof value === "object" ? renderServerText(value) || "" : String(value);
}

// The server's traces are written for one line of chat: a sentence here starts with a capital and ends with a full stop.
function dryRunSentence(text) {
  var words = String(text || "").trim();
  return words ? capitalFirst(words) + (/[.!?…:]$/.test(words) ? "" : ".") : "";
}

function dryRunServerWords(line) {
  var english = line.message === null || line.message === undefined ? "" : String(line.message);
  return dryRunSentence(line.text ? diagText(line.text, english) : english);
}

function dryRunEventWords(ids) {
  return String(ids || "").split(/[\s,]+/).filter(Boolean).map(function (id) { return typeLabel(id, "triggers"); }).join(", ");
}

// Lines and notes the card says another way: the verdict, the rows themselves, or the check they repeat.
var DRY_RUN_SILENT = {
  "preview.flow.triggerHeader": 1, "preview.flow.events": 1, "preview.flow.scope": 1, "preview.dry.eventsChain": 1, "preview.dry.limits": 1, "preview.dry.cmd.cooldown": 1,
  "preview.dry.actions": 1, "preview.dry.actionsEventMismatch": 1, "preview.dry.actionsUndetermined": 1, "preview.dry.actionsChainRoot": 1,
  "preview.dry.actionsConditionsFail": 1, "preview.dry.actionsConditionsUnknown": 1, "preview.dry.actionsServerSwitch": 1,
  "preview.dry.cmd.header": 1, "preview.dry.cmd.aliases": 1, "preview.dry.cmd.line": 1, "preview.dry.cmd.lineAlone": 1, "preview.dry.cmd.syntaxRuns": 1,
  "preview.dry.cmd.actionsPermissionUnknown": 1, "preview.dry.cmd.actionsPermissionMissing": 1,
  "preview.dry.noteConditions": 1, "preview.dry.noteServerSwitch": 1, "preview.dry.noteEventMissing": 1, "preview.dry.noteEventUnknown": 1,
  "preview.dry.noteEventChain": 1, "preview.dry.noteEventNoMatch": 1, "preview.dry.noteUnresolved": 1, "preview.dry.noteDepth": 1,
  "preview.dry.noteCycle": 1, "preview.chain.warnRuns": 1, "preview.dry.cmd.noteLineMissing": 1, "preview.dry.cmd.noteOtherCommand": 1,
  "preview.dry.cmd.notePermission": 1, "preview.chain.warnNotFollowed": 1
};

// What a check says; p(name) is a value of its line, block the trigger it belongs to.
var DRY_RUN_CHECKS = {
  "preview.dry.eventMatches": function (p) { return t("ui.dryRun.check.event", { event: dryRunEventWords(p("event")) }); },
  "preview.dry.eventNoMatch": function (p) { return t("ui.dryRun.check.otherEvent", { event: dryRunEventWords(p("event")), list: dryRunEventWords(p("list")) }); },
  "preview.dry.eventMissing": function () { return t("ui.dryRun.check.noEvent"); },
  "preview.dry.eventChain": function () { return t("ui.dryRun.check.chain"); },
  "preview.dry.conditions": function (p, line, block) {
    var words = conditionWords(state.detail && (state.detail.trigger || state.detail.form), block.proxy ? "proxy_conditions" : "conditions", line.conditions);
    if (!words && line.state === "PASS") return "";
    var values = { conditions: words || p("shape") };
    return line.state === "PASS" ? t("ui.dryRun.check.conditionsMet", values)
      : line.state === "FAIL" ? t("ui.dryRun.check.conditionsNotMet", values) : t("ui.dryRun.check.conditionsUnknown", values);
  },
  "preview.dry.serverSwitch": function () { return t("ui.dryRun.check.serverSwitch"); },
  "preview.dry.notValid": function () { return t("ui.dryRun.check.notValid"); },
  "preview.dry.triggerDisabled": function () { return t("ui.dryRun.check.off"); },
  "preview.dry.cmd.disabled": function () { return t("ui.dryRun.check.off"); },
  "preview.dry.cmd.lineMissing": function (p) { return t("ui.dryRun.check.lineMissing", { usage: p("usage") }); },
  "preview.dry.cmd.otherCommand": function (p) { return t("ui.dryRun.check.otherCommand", { label: p("label"), name: p("name") }); },
  "preview.dry.cmd.matches": function (p) { return t("ui.dryRun.check.line", { command: p("command") }); },
  "preview.dry.cmd.permissionNone": function () { return t("ui.dryRun.check.permissionNone"); },
  "preview.dry.cmd.permissionHeld": function (p) { return t("ui.dryRun.check.permissionHeld", { permission: p("permission") }); },
  "preview.dry.cmd.permissionHeldAll": function (p) { return t("ui.dryRun.check.permissionHeld", { permission: p("permission") }); },
  "preview.dry.cmd.permissionMissing": function (p) { return t("ui.dryRun.check.permissionMissing", { permission: p("permission") }); },
  "preview.dry.cmd.permissionUnknown": function (p) { return t("ui.dryRun.check.permissionUnknown", { permission: p("permission") }); }
};

// A line under a check that adds to it.
var DRY_RUN_DETAILS = {
  "preview.dry.missingFacts": function (p) { return t("ui.dryRun.check.alsoAssume", { list: p("list") }); },
  "preview.dry.unassumableFacts": function (p) { return t("ui.dryRun.check.cannotAssume", { list: p("list") }); },
  // what the event has to bring along
  "preview.dry.only.command": function (p, line) { return dryRunServerWords(line); },
  "preview.dry.only.command_done": function (p, line) { return dryRunServerWords(line); },
  "preview.dry.only.chat": function (p, line) { return dryRunServerWords(line); },
  "preview.dry.only.plugin_message": function (p, line) { return dryRunServerWords(line); },
  "preview.dry.only.cookie": function (p, line) { return dryRunServerWords(line); },
  "preview.dry.cmd.argument": function (p) { return p("name") + " = " + p("value"); },
  "preview.dry.cmd.argumentLeftOut": function (p) { return t("ui.dryRun.check.argumentEmpty", { name: p("name") }); }
};

// What becomes of a call or of the steps after it, under the row of the call.
var DRY_RUN_OUTCOMES = {
  "preview.chain.unresolved": function (p, line) {
    var reason = line.text.params && line.text.params.reason;
    return reason && reason.key === "preview.chain.noChainEvent"
      ? t("ui.dryRun.after.notChain", { name: p("target") }) : t("ui.dryRun.after.missing", { name: p("target") });
  },
  "preview.chain.beyondDepth": function (p) { return t("ui.dryRun.after.depth", { max: p("maxDepth") }); },
  "preview.chain.notFollowed": function (p) { return t("ui.dryRun.after.notFollowed", { name: p("target") }); },
  "preview.chain.stoppedRuns": function (p) { return t("ui.dryRun.after.runs", { max: p("maxRuns") }); },
  "preview.dry.cycle": function (p) { return t("ui.dryRun.after.loop", { name: p("target") }); },
  "preview.dry.again": function (p) { return t("ui.dryRun.after.again", { name: p("target") }); },
  "preview.dry.remainingStopped": function () { return t("ui.dryRun.after.stopped"); },
  "preview.dry.remainingUnknown": function () { return t("ui.dryRun.after.unknown"); },
  "preview.dry.remainingEnded": function () { return t("ui.dryRun.after.ended"); },
  "preview.dry.mayEnd": function () { return t("ui.dryRun.after.mayEnd"); },
  "preview.dry.forGood": function () { return t("ui.dryRun.after.forGood"); },
  "preview.dry.leftOut": function (p, line) { return t("ui.dryRun.after.leftOut", { conditions: dryRunSays(line) || p("shape") }); },
  "preview.dry.maybe": function (p, line) { return t("ui.dryRun.after.onlyIf", { conditions: dryRunSays(line) || p("shape") }); },
  "preview.dry.supposed": function (p, line) { return t("ui.dryRun.after.supposed", { conditions: dryRunSays(line) || p("shape") }); },
  "preview.dry.branch.waits": function (p, line) { return t("ui.dryRun.after.waits", { conditions: dryRunSays(line) || "\u2026" }); },
  "preview.dry.branch.already": function (p, line) { return t("ui.dryRun.after.already", { conditions: dryRunSays(line) || "\u2026" }); }
};

function dryRunSays(line) { return conditionSays(line.conditions, { player: true }, true); }

// The lists inside an action: the first word of each, and what follows it.
var DRY_RUN_BRANCHES = {
  "preview.dry.branch.if": function (p, line) { return [t("ui.branch.if"), dryRunSays(line) || p("shape")]; },
  "preview.dry.branch.chance": function (p) { return ["", shareWords(Number(p("percent")) / 100)]; },
  "preview.dry.branch.else": function () { return [t("ui.branch.else")]; },
  "preview.dry.branch.otherwise": function (p) { return [t("ui.branch.late"), p("within")]; },
  "preview.dry.branch.item": function (p) { return [t("ui.menu.clicked"), p("name") || p("number")]; },
  "preview.dry.branch.button": function (p) { return [t("ui.menu.clicked"), p("name") || p("number")]; },
  "preview.dry.branch.closed": function () { return [t("ui.menu.closed")]; },
  "preview.dry.branch.times": function (p) { return ["", /^\d+$/.test(p("times")) ? tn("ui.branch.says.times", Number(p("times"))) : t("ui.branch.says.timesOf", { times: p("times") })]; },
  "preview.dry.branch.while": function (p, line) { return ["", t("ui.branch.says.while", { conditions: dryRunSays(line) || "\u2026" })]; },
  "preview.dry.branch.forGood": function () { return ["", t("ui.branch.says.forGood")]; },
  "preview.dry.branch.every": function (p, line) {
    var what = line.text.params.what, inner = { conditions: line.conditions, text: what }, say = what && DRY_RUN_BRANCHES[what.key];
    var words = say ? say(function (name) { return dryRunParam(inner, name); }, inner) : [];
    return ["", [words[1], t("ui.branch.says.every", { every: p("every") })].filter(Boolean).join(", ")];
  },
  "preview.dry.branch.each": function (p, line) { return [t("ui.branch.eachPlayer"), whomWords(p("who")) + (line.conditions ? ", " + t("ui.branch.says.matching", { conditions: conditionSays(line.conditions, { player: true }, false) || "\u2026" }) : "")]; }
};

// The rows of a command that is not a list of actions: the icon (an action's effect or type, or who runs it), the words
// and what is shown after them.
var DRY_RUN_EFFECTS = {
  "preview.dry.cmd.messageSelf": function (p) { return { effect: "message", words: t("ui.dryRun.step.messageTo", { who: p("player") }), line: p("text") }; },
  "preview.dry.cmd.messageOther": function (p) { return { effect: "message", words: t("ui.dryRun.step.messageTo", { who: p("target") }), line: p("text") }; },
  "preview.dry.cmd.broadcast": function (p) { return { effect: "broadcast", words: t("ui.dryRun.step.broadcastAll"), line: p("text") }; },
  "preview.dry.cmd.broadcastPermission": function (p) { return { effect: "broadcast", words: t("ui.dryRun.step.broadcastSome", { permission: p("permission") }), line: p("text") }; },
  "preview.dry.cmd.server": function (p) { return { type: "connect", words: t("ui.dryRun.step.send", { who: p("player"), server: p("server") }) }; },
  "preview.dry.cmd.serverAlready": function (p) { return { type: "connect", words: dryRunSentence(t("ui.dryRun.step.alreadyThere", { who: p("player"), server: p("server") })) }; },
  "preview.dry.cmd.serverMessage": function (p) { return { effect: "message", words: t("ui.dryRun.step.messageLater"), line: p("text") }; },
  "preview.dry.cmd.alias": function (p) { return { who: "player", words: t("ui.stepEditor.who.player"), line: p("line") }; },
  "preview.dry.cmd.stepConsole": function (p) { return { who: "console", words: t("ui.stepEditor.who.console"), line: p("line"), where: t("ui.stepEditor.where.velocity") }; },
  "preview.dry.cmd.stepPlayerProxy": function (p) { return { who: "player", words: t("ui.stepEditor.who.player"), line: p("line"), where: t("ui.stepEditor.where.velocity") }; },
  "preview.dry.cmd.stepPlayerBackend": function (p) { return { who: "player", words: t("ui.stepEditor.who.player"), line: p("line"), where: t("ui.stepEditor.where.backend") }; },
  "preview.dry.cmd.stepRefused": function (p) { return { words: t("ui.dryRun.step.refused", { token: p("token") }) }; },
  "preview.dry.cmd.stepConsoleBackend": function () { return { words: t("ui.dryRun.step.consoleBackend") }; },
  "preview.dry.cmd.sound": function (p) { return { effect: "sound", words: actionTypeWords("sound"), line: p("sound") }; },
  "preview.dry.cmd.other": function (p) { return { words: typeLabel(p("type"), "commands") }; }
};

// The flat trace as blocks: one for the definition, and one inside the row of each trigger it calls. In a block the
// checks sit at its depth, what adds to a check one deeper, and once the actions begin the rows are one deeper.
// M43d: a list inside an action is a block as well, whose rows are one deeper than the line that names it.
function dryRunBlocks(lines) {
  function block(depth) { return { depth: depth, proxy: false, acting: false, checks: [], steps: [], limits: false }; }
  var root = block(0), open = [root];
  (Array.isArray(lines) ? lines : []).forEach(function (line) {
    var key = line.text && line.text.key ? String(line.text.key) : "";
    var depth = Math.max(0, Number(line.depth) || 0);
    while (open.length > 1 && (open[open.length - 1].branch ? depth <= open[open.length - 1].depth : depth < open[open.length - 1].depth)) open.pop();
    var here = open[open.length - 1], step = here.steps[here.steps.length - 1], check = here.checks[here.checks.length - 1];
    if (step && depth > here.depth + 1) {
      if (key === "preview.flow.triggerHeader") { step.called = block(depth); open.push(step.called); }
      else if (DRY_RUN_BRANCHES[key]) {
        var branch = Object.assign(block(depth), { branch: { line: line, key: key }, acting: true, proxy: here.proxy });
        step.branches.push(branch); open.push(branch);
      } else if (key === "preview.dry.to") step.to = dryRunParam(line, "who");
      else step.after.push({ line: line, key: key, late: step.branches.length > 0 });
      return;
    }
    if (key === "preview.dry.actions") here.acting = true;
    if (key === "preview.flow.scope") here.proxy = !!(line.text.params && line.text.params.scope && line.text.params.scope.key === "preview.scope.proxy");
    if (key === "preview.dry.limits" && /cooldown|max_times/.test(String(line.message))) root.limits = true;
    if (key === "preview.dry.cmd.cooldown") root.cooldown = dryRunParam(line, "cooldown");
    if (DRY_RUN_SILENT[key]) return;
    if (here.acting && depth > here.depth) {
      if (key !== "preview.none") here.steps.push({ line: line, key: key, called: null, branches: [], after: [] });
    } else if (check && (depth > here.depth || DRY_RUN_DETAILS[key])) check.details.push({ line: line, key: key });
    else here.checks.push({ line: line, key: key, details: [] });
  });
  return root;
}

var DRY_RUN_RINGS = { pass: "ok", fail: "fail", unsure: "warn" };
function dryRunMark(stateName) {
  var look = stateName === "PASS" ? "pass" : stateName === "FAIL" ? "fail" : "unsure";
  if (stateName === "INFO") return el("span", { class: "dryrun-mark is-plain ln-knot is-m", "data-kind": "plain", "aria-hidden": "true" }); // there is nothing to pass or fail
  var words = look === "pass" ? t("ui.dryRun.state.pass") : look === "fail" ? t("ui.dryRun.state.fail") : t("ui.dryRun.state.unknown");
  return el("span", { class: "dryrun-mark is-" + look + " ln-knot is-m", "data-kind": DRY_RUN_RINGS[look], role: "img", "aria-label": words, title: words });
}

function dryRunWords(table, entry, block) {
  var say = table[entry.key];
  return say ? say(function (name) { return dryRunParam(entry.line, name); }, entry.line, block) : dryRunServerWords(entry.line);
}

function dryRunCheckRow(stateName, text, details) {
  return el("li", { class: "dryrun-check ln-stop" }, [el("div", { class: "ln-head" }, [
    dryRunMark(stateName),
    el("div", { class: "dryrun-check-words" }, [el("p", { class: "dryrun-text", text: text })].concat(details || []))
  ])]);
}
function dryRunList(rows) { return rows.length ? el("ul", { class: "dryrun-checks ln-lane", "data-run": "off" }, rows) : null; }

function dryRunChecks(block) {
  var rows = [];
  block.checks.forEach(function (check) {
    var text = dryRunWords(DRY_RUN_CHECKS, check, block);
    if (!text) return;
    // the values the typed line fills in are one line, whatever their number
    var values = [], details = [];
    check.details.forEach(function (detail) {
      var words = dryRunWords(DRY_RUN_DETAILS, detail, block);
      if (detail.key === "preview.dry.unassumableFacts" && check.line.asks) return; // it is asked instead
      if (/\.cmd\.argument/.test(detail.key)) values.push(words);
      else details.push(el("p", { class: "dryrun-detail", text: words }));
    });
    if (values.length) details.unshift(el("p", { class: "dryrun-detail", text: t("ui.dryRun.check.arguments", { list: values.join(", ") }) }));
    rows.push(dryRunCheckRow(check.line.state, text, details.concat(dryRunQuestions(check.line) || [])));
  });
  return dryRunList(rows);
}

// How many steps of all lists together are still drawn: a long run is shown from its start until the rest is asked for.
var DRY_RUN_FIRST = 100, dryRunRoom = 0;
// Lists inside one another are set in further only this deep, or a long chain would run out of the window.
var DRY_RUN_INDENTS = 6;

// A list inside an action: what it is, and what would run in it. One that is not reached has no rows
function dryRunBranch(block, level) {
  var line = block.branch.line, words = DRY_RUN_BRANCHES[block.branch.key](function (name) { return dryRunParam(line, name); }, line);
  var row = el("div", { class: "dryrun-check dryrun-branch" + (line.state === "FAIL" ? " is-off" : "") }, [dryRunMark(line.state),
    el("p", { class: "dryrun-text" }, [words[0] ? el("span", { class: "way-key", text: words[0] }) : null, words[0] && words[1] ? " " : null, words[1] ? el("strong", { text: words[0] ? words[1] : capitalFirst(words[1]) }) : null]), dryRunQuestions(line)]);
  return el("li", { class: "ln-stop" }, [row, line.state === "FAIL" ? null : el("div", { class: "dryrun-called" }, [dryRunSteps(block, level + 1)])]);
}

function dryRunSteps(block, level) {
  level = level || 0;
  if (!block.acting) return null;
  if (!block.steps.length) return el("p", { class: "dryrun-empty", text: t("ui.dryRun.doesNothing") });
  return el("ol", { class: "dryrun-steps" + (level || block.branch ? " ln-lane" : ""), "data-run": level || block.branch ? "through" : null }, block.steps.map(function (step, index) {
    if (dryRunRoom-- <= 0) return null;
    if (DRY_RUN_OUTCOMES[step.key]) return dryRunCheckRow(step.line.state, dryRunWords(DRY_RUN_OUTCOMES, step, block));
    var action = step.line.action;
    var target = step.key === "preview.flow.stepRunTrigger" ? dryRunParam(step.line, "target") : "";
    var shown = action ? { type: action.type, effect: action.effect, words: actionTypeWords(action.type, action), line: str(action.line) || target }
      // a trigger named in "after its actions" is a call without an entry of its own in the list
      : target ? { type: "run_trigger", effect: "trigger", words: actionTypeWords("run_trigger"), line: target, where: t("ui.flow.afterActions") }
      : DRY_RUN_EFFECTS[step.key] ? dryRunWords(DRY_RUN_EFFECTS, step, block) : { words: dryRunServerWords(step.line) };
    var refused = step.line.state === "FAIL";
    var row = el("div", { class: "dryrun-step" + (shown.effect ? " effect-" + cls(shown.effect) : ""), "data-action-type": shown.type || null }, [
      block.branch ? knot(refused ? "plain" : "end") : knot(refused ? "plain" : "end", "l", el("b", { class: "dryrun-no", text: String(dryRunParam(step.line, "number") || index + 1) })),
      refused ? el("span", { class: "dryrun-refused", role: "img", "aria-label": t("ui.dryRun.state.fail"), title: t("ui.dryRun.state.fail") }, [knotIcon("cross")]) : shown.type ? typeIcon(shown.type) : el("span", { class: "block-icon" + (shown.who ? " who-" + cls(shown.who) : ""), "aria-hidden": "true" }),
      el("span", { class: "dryrun-step-words" + (shown.line ? "" : " is-alone"), text: shown.words }),
      shown.line ? el("span", { class: "dryrun-step-line mono", title: shown.line, text: shown.line }) : null,
      shown.where ? el("span", { class: "dryrun-step-tag", text: shown.where }) : null,
      step.to ? el("span", { class: "dryrun-step-tag", title: t("ui.whom.title"), text: whomWords(step.to) }) : null,
      step.line.state === "NOT_SIMULATED" ? el("span", { class: "dryrun-step-tag", title: t("ui.dryRun.notSimulatedHint"), text: t("ui.dryRun.state.notSimulated") }) : null
    ]);
    var said = [false, true].map(function (late) { // before its branches, and after them
      var rows = step.after.filter(function (outcome) { return outcome.late === late; }).map(function (outcome) {
        var words = dryRunWords(DRY_RUN_OUTCOMES, outcome, block);
        // the row above it has the cross already
        var questions = dryRunQuestions(outcome.line);
        return outcome.key === "preview.dry.leftOut" ? el("li", { class: "dryrun-why" }, [words, questions]) : dryRunCheckRow(outcome.line.state, words, questions);
      });
      return dryRunList(rows);
    });
    var called = [said[0]].concat(step.called ? [dryRunChecks(step.called), dryRunSteps(step.called, level + 1)] : [],
      step.branches.length ? [el("ul", { class: "dryrun-branches ln-lane", "data-run": "off" }, step.branches.map(function (one) { return dryRunBranch(one, level); }))] : [], [said[1]]).filter(Boolean);
    return el("li", { class: "ln-stop" }, [row, called.length ? el("div", { class: "dryrun-called" + (level >= (isCompactLayout() ? 3 : DRY_RUN_INDENTS) ? " is-deep" : "") }, called) : null]);
  }).filter(Boolean));
}

// isCommand: the source line names a command instead of a trigger (M31).
function renderDryRunResult(result, resp, isCommand, whole) {
  var answered = result._answered, old = answered === undefined ? null : Array.prototype.indexOf.call(result.querySelectorAll(".dryrun-suppose button"), document.activeElement);
  delete result._answered;
  dryRunAnswer = result._suppose;
  result.textContent = "";
  var match = String(resp.match || "");
  var look = match === "PASS" ? "pass" : match === "FAIL" ? "fail" : "unsure";
  var verdict = look === "pass" ? t("ui.dryRun.verdict.runs") : look === "fail" ? t("ui.dryRun.verdict.notRun") : t("ui.dryRun.verdict.cannotTell");
  var root = dryRunBlocks(resp.lines);
  var body = [], rest = [];
  var count = 0;
  (function add(block) { block.steps.forEach(function (step) { count++; if (step.called) add(step.called); step.branches.forEach(add); }); })(root);
  dryRunRoom = whole || count <= DRY_RUN_FIRST * 1.5 ? count : DRY_RUN_FIRST;
  var steps = dryRunSteps(root);
  if (steps) body.push(laneStop(knot("end"), [el("h4", { text: t("ui.dryRun.does") })], null, { class: "dryrun-will" }), steps);
  if (steps && !whole && count > DRY_RUN_FIRST * 1.5) {
    body.push(laneStop(knot("plain", "s"), [el("button", { type: "button", class: "ln-more dryrun-all", text: t("ui.preview.all", { count: count }), onclick: function () {
      renderDryRunResult(result, resp, isCommand, true);
      var list = result.querySelector(".dryrun-steps");
      list.setAttribute("tabindex", "-1");
      list.focus({ preventScroll: true });
    } })]));
  }
  var notes = (Array.isArray(resp.notes) ? resp.notes : []).filter(function (note) { return !(note.text && DRY_RUN_SILENT[note.text.key]); }).map(dryRunServerWords);
  if (root.limits && look !== "fail") notes.push(t("ui.dryRun.limits"));
  if (root.cooldown && look !== "fail") notes.push(t("ui.dryRun.cooldown", { cooldown: root.cooldown }));
  if (notes.length) {
    rest.push(el("h4", { text: t("ui.dryRun.notes") }));
    rest.push(el("ul", { class: "dryrun-notes" }, notes.map(function (note) { return el("li", { text: note }); })));
  }
  body.push(laneStop(knot("plain", "s"), [el("p", { class: "dryrun-nothing ln-side", text: t("ui.dryRun.nothingRan") })], rest.length ? [el("div", { class: "dryrun-rest" }, rest)] : null, { class: "dryrun-last" }));
  result.appendChild(el("section", { class: "dryrun-card is-" + look }, [
    laneStop(knot(DRY_RUN_RINGS[look], "l", knotIcon({ pass: "tick", fail: "cross", unsure: "question" }[look])), [
      el("strong", { class: "dryrun-verdict-word", text: verdict }),
      el("span", { class: "dryrun-source", text: isCommand
        ? (resp.fromDraft ? t("ui.dryRun.fromDraftCommand") : t("ui.dryRun.fromSavedCommand"))
        : (resp.fromDraft ? t("ui.dryRun.fromDraft") : t("ui.dryRun.fromSaved")) })
    ], [dryRunChecks(root)], { class: "dryrun-verdict" })
  ].concat(body)));
  drawTabLanes();
  if (answered !== undefined) { // the hand stays on the question
    var buttons = result.querySelectorAll(".dryrun-suppose button"), at = buttons[old];
    if (!at || at.getAttribute("data-ask") !== answered) at = Array.prototype.filter.call(buttons, function (one) { return one.getAttribute("data-ask") === answered; })[0];
    if (at && old >= 0) at.focus({ preventScroll: true });
    return;
  }
  // the form is long enough to leave its answer below the window, on a phone nearly always
  if (!whole && result.scrollIntoView) result.scrollIntoView({ block: "nearest", behavior: scrollBehavior() });
}
