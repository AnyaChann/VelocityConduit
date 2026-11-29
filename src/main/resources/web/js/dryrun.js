"use strict";

// M30: a dry run beside a trigger (POST /api/triggers/{name}/dryrun), the twin of /velocityconduit editor dryrun. The
// facts are assumed (an event, a player, a server, permissions, a login method, how many are online, a first join);
// the trace says which checks pass and which actions would run. Your open draft of this trigger when there is one,
// else the trigger as saved. Nothing runs, nothing is sent, nothing is opened or written.
// M31: beside a command too (POST /api/commands/{name}/dryrun): the line a player types, read as the proxy reads it.
var dryRunSeq = 0;

function dryRunFold(d) {
  // data-scratch: what is typed here is assumed facts, not draft input (no unsaved-input prompt, no recovery)
  var body = el("div", { id: "dryrun-body", class: "dryrun-body", "data-scratch": "true" });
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

function renderDryRunForm(d, body) {
  body.textContent = "";
  body.appendChild(el("p", { class: "muted small", text: t("ui.dryRun.intro") }));
  var events = dryRunEvents(d);
  var event = el("select", { id: "dryrun-event" });
  events.forEach(function (id) { event.appendChild(el("option", { value: id, text: id })); });
  event.appendChild(el("option", { value: "", text: t("ui.dryRun.noEvent") }));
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

  var grid = el("div", { class: "dryrun-grid" }, [
    dryRunField(t("ui.dryRun.event"), event),
    dryRunField(t("ui.dryRun.player"), player),
    dryRunField(t("ui.dryRun.server"), server),
    dryRunField(t("ui.dryRun.permissionMode"), permissions.mode),
    permissions.field
  ]);
  // the facts few triggers read, folded away
  var more = el("details", { id: "dryrun-more", class: "dryrun-more" }, [
    el("summary", { text: t("ui.dryRun.moreFacts") }),
    el("div", { class: "dryrun-grid" }, [
      dryRunField(t("ui.dryRun.auth"), auth),
      dryRunField(t("ui.dryRun.online"), online)
    ]),
    el("label", { class: "dryrun-check", for: "dryrun-firstjoin" }, [firstJoin, el("span", { text: t("ui.dryRun.firstJoin") })]),
    firstJoinHint
  ]);
  var run = withIcon(el("button", { type: "button", id: "dryrun-run", class: "primary btn-sm", text: t("ui.dryRun.run") }), "play");
  var result = el("div", { id: "dryrun-result", class: "dryrun-result", "aria-live": "polite" });
  run.addEventListener("click", function () {
    var request = {};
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
    result.textContent = "";
    result.appendChild(el("p", { class: "muted small", text: t("ui.dryRun.running") }));
    api("/api/triggers/" + encodeURIComponent(d.name) + "/dryrun", { method: "POST", body: request }).then(function (resp) {
      if (seq === dryRunSeq && result.isConnected) renderDryRunResult(result, resp || {});
    }, function (error) {
      if (seq !== dryRunSeq || !result.isConnected) return;
      result.textContent = "";
      result.appendChild(el("p", { class: "error small", text: t("ui.dryRun.failed", { message: str(error && error.message) }) }));
    }).then(function () { run.disabled = false; });
  });
  body.appendChild(grid);
  body.appendChild(more);
  body.appendChild(players);
  body.appendChild(servers);
  body.appendChild(el("div", { class: "dryrun-actions" }, [run]));
  body.appendChild(result);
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
  body.appendChild(el("p", { class: "muted small", text: t("ui.dryRun.commandIntro") }));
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
  var grid = el("div", { class: "dryrun-grid" }, [
    lineField,
    dryRunField(t("ui.dryRun.typer"), player, t("ui.dryRun.typerHint")),
    dryRunField(t("ui.dryRun.typerServer"), server),
    dryRunField(t("ui.dryRun.permissionMode"), permissions.mode),
    permissions.field
  ]);
  var run = withIcon(el("button", { type: "button", id: "dryrun-run", class: "primary btn-sm", text: t("ui.dryRun.run") }), "play");
  var result = el("div", { id: "dryrun-result", class: "dryrun-result", "aria-live": "polite" });
  function submit() {
    var request = {};
    if (line.value.trim()) request.line = line.value.trim();
    if (player.value.trim()) request.player = player.value.trim();
    if (server.value.trim()) request.server = server.value.trim();
    var nodes = permissions.value();
    if (nodes) request.permissions = nodes;
    var seq = ++dryRunSeq;
    run.disabled = true;
    result.textContent = "";
    result.appendChild(el("p", { class: "muted small", text: t("ui.dryRun.running") }));
    api("/api/commands/" + encodeURIComponent(d.name) + "/dryrun", { method: "POST", body: request }).then(function (resp) {
      if (seq === dryRunSeq && result.isConnected) renderDryRunResult(result, resp || {}, true);
    }, function (error) {
      if (seq !== dryRunSeq || !result.isConnected) return;
      result.textContent = "";
      result.appendChild(el("p", { class: "error small", text: t("ui.dryRun.failed", { message: str(error && error.message) }) }));
    }).then(function () { run.disabled = false; });
  }
  run.addEventListener("click", submit);
  // Enter in the line runs it, as typing the command would
  line.addEventListener("keydown", function (event) {
    if (event.key === "Enter" && !event.isComposing) { event.preventDefault(); submit(); }
  });
  body.appendChild(grid);
  body.appendChild(players);
  body.appendChild(servers);
  body.appendChild(el("div", { class: "dryrun-actions" }, [run]));
  body.appendChild(result);
}

// Named in full so the language check can see each key is used.
function dryRunStateWord(stateName) {
  if (stateName === "PASS") return t("ui.dryRun.state.pass");
  if (stateName === "FAIL") return t("ui.dryRun.state.fail");
  if (stateName === "UNKNOWN") return t("ui.dryRun.state.unknown");
  if (stateName === "NOT_SIMULATED") return t("ui.dryRun.state.notSimulated");
  if (stateName === "UNDETERMINED") return t("ui.dryRun.state.undetermined");
  if (stateName === "WOULD_EXECUTE") return t("ui.dryRun.state.wouldRun");
  return "";
}

var DRY_RUN_BADGE = { PASS: "ok", FAIL: "err", UNKNOWN: "warn", NOT_SIMULATED: "warn", UNDETERMINED: "warn", WOULD_EXECUTE: "ok" };

// isCommand: the source line names a command instead of a trigger (M31).
function renderDryRunResult(result, resp, isCommand) {
  result.textContent = "";
  var match = String(resp.match || "");
  var verdict = match === "PASS" ? t("ui.dryRun.verdict.runs")
    : match === "FAIL" ? t("ui.dryRun.verdict.notRun")
    : t("ui.dryRun.verdict.cannotTell");
  result.appendChild(el("div", { class: "dryrun-verdict" }, [
    el("span", { class: "badge " + (match === "PASS" ? "ok" : match === "FAIL" ? "err" : "warn"), text: verdict }),
    el("span", { class: "muted small", text: isCommand
      ? (resp.fromDraft ? t("ui.dryRun.fromDraftCommand") : t("ui.dryRun.fromSavedCommand"))
      : (resp.fromDraft ? t("ui.dryRun.fromDraft") : t("ui.dryRun.fromSaved")) })
  ]));
  var list = el("ol", { class: "dryrun-trace" });
  (Array.isArray(resp.lines) ? resp.lines : []).forEach(function (line) {
    var english = line.message === null || line.message === undefined ? "" : String(line.message);
    var text = line.text ? diagText(line.text, english) : english;
    var word = dryRunStateWord(String(line.state || ""));
    var item = el("li", { class: "dryrun-line dryrun-" + cls(String(line.state || "info").toLowerCase()) }, [
      word ? el("span", { class: "badge " + (DRY_RUN_BADGE[line.state] || "off"), text: word }) : null,
      el("span", { class: "dryrun-text", text: text })
    ]);
    item.style.marginLeft = Math.min(8, Math.max(0, Number(line.depth) || 0)) * 16 + "px";
    list.appendChild(item);
  });
  result.appendChild(list);
  var notes = Array.isArray(resp.notes) ? resp.notes : [];
  if (notes.length) {
    result.appendChild(el("p", { class: "dryrun-notes-title", text: t("ui.dryRun.notes") }));
    var noteList = el("ul", { class: "dryrun-notes" });
    notes.forEach(function (note) {
      var english = note.message === null || note.message === undefined ? "" : String(note.message);
      noteList.appendChild(el("li", { class: "muted small", text: note.text ? diagText(note.text, english) : english }));
    });
    result.appendChild(noteList);
  }
  result.appendChild(el("p", { class: "muted small", text: t("ui.dryRun.nothingRan") }));
}
