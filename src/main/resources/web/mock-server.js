"use strict";
// Local mock for the VelocityConduit Web Editor. No dependencies: `node mock-server.js [port]`.
// Serves index.html, js/*.js and style.css from this folder and fakes the /api surface in memory, so nothing real is touched.
// Its commands/default.yaml and triggers/default.yaml are the plugin's shipped examples (../default-commands.yaml and
// ../default-triggers.yaml), so it shows what a new server shows; the other files are fixtures the checks drive.
//
//   Fake login : http://localhost:8080/dev-login          (or http://localhost:8080/#pair=dev)
//   Read-only  : http://localhost:8080/dev-login?role=viewer
//   Fault mode : http://localhost:8080/__mock/mode/<ok|slow|error|empty|bad|html|offline|expire|noauth|noprivilege>
//   Presets    : http://localhost:8080/__mock/presets/<own|broken|reset>   (see mock-presets.js)
//   Show me    : http://localhost:8080/__mock/show/<game|console|away>   (see mock-show.js)
//   Overview   : http://localhost:8080/__mock/overview/<run|fail|join|load|...>   (see mock-overview.js)

var http = require("http");
var fs = require("fs");
var path = require("path");
var crypto = require("crypto");

var PORT = Number(process.argv[2]) || 8080;
var MODE = "ok";
var MAX_ACTIONS = Number(process.env.VC_MOCK_MAX_ACTIONS) || 10000; // a check that fills a list sets a smaller one
var sessions = {}; // sid -> { csrf, role }
var draft = null;
// M36: one draft per kind, like DraftSessionManager; `draft` is the one of the request in hand (its path, else the
// page's X-VC-Kind header) and is written back when the answer goes out
var drafts = { commands: null, triggers: null };
var bases = { commands: null, triggers: null }; // the definition of a draft as it was before: what is thrown away is not kept
var draftKind = "commands";
var draftTouchedAt = 0;   // M15c.4: when the draft was last renewed (opened, edited or touched)
var applyCodes = {};      // M15c.7: every code handed out for the console, like ApplyCodes: { code, kind, name, revision, target, ended }
var applyCounter = 0;
var draftIds = 0;
var mockShort = null;        // M15d.6: the outstanding short sign-in code, if any
var mockShortFailures = 0;

// The plugin's own vocabulary, exported by M17ReferenceCheck: the types, their fields and their sentences are the ones a
// server sends (WebViews, ActionSchema, CommandSchema), so a form that looks right here looks right there.
var CATALOGUE = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "..", "..", "..", "tools", "check", "fixtures", "reference-catalog.json"), "utf8"));
var GUIDE = JSON.parse(fs.readFileSync(path.join(__dirname, "..", "..", "..", "..", "tools", "check", "fixtures", "help.json"), "utf8"));
function fieldSpec(field) { return { key: field.key, required: field.required === true, help: field.help || "", kind: String(field.kind || "string").toUpperCase(), formatted: field.formatted === true || undefined, suggest: field.suggest, options: field.options, several: field.several }; }
function isStructured(field) { return field.kind === "ordered_list" || field.kind === "keyed_step_map"; }
var EFFECT = { message: "message", title: "title", sound: "sound", delay: "delay", animation: "animation", actionbar: "actionbar", bossbar: "bossbar", broadcast: "broadcast",
  console_command: "command", player_command: "command", run_trigger: "trigger", run_random: "trigger" };
var PRIVILEGED_ACTIONS = ["console_command", "player_command", "run_trigger"];
var SCHEMAS = {};
function sharedSpec(key) { return Object.assign(fieldSpec(CATALOGUE.commonActionFields.filter(function (field) { return field.key === key; })[0]), { common: true }); }
CATALOGUE.actionTypes.forEach(function (type) { SCHEMAS[type.id] = type.fields.map(fieldSpec).concat(type.common.map(sharedSpec)); });
SCHEMAS.delay = [{ key: "delay", required: true, help: "a pause, e.g. 3s (units: ms, s, m, h)", kind: "STRING" }, sharedSpec("if")];
var branches = require(path.join(__dirname, "mock-branches.js"))({ schemas: SCHEMAS, act: act, isBlank: isBlank });
function actionTypes(scope) {
  return CATALOGUE.actionTypes.filter(function (type) { return type.scopes.indexOf(scope) >= 0; }).map(function (type) { return type.id; }).concat(["delay"]);
}
var TYPE_INFO = {};
CATALOGUE.actionTypes.forEach(function (type) { TYPE_INFO[type.id] = { label: type.label, description: type.description }; });

function act(type, fields, foreign) { return { type: type, fields: fields, foreign: foreign || [] }; }

var store = {
  commands: {
    welcome: { type: "sequence", enabled: true, origin: "editor", file: "commands/welcome.yml", actions: [
      act("message", { message: "<gold>Welcome to <bold>CTER Network</bold>!</gold>" }),
      act("title", { title: "&bWelcome", subtitle: "&7have fun" }, ["legacy-id"]),
      act("sound", { sound: "entity.player.levelup", volume: "1", pitch: "1.2" }),
      act("delay", { delay: "2s" }),
      act("console_command", { command: "server lobby" }),
      act("run_trigger", { trigger: "on-join" })
    ] },
    // A second definition in welcome.yml, so the Explorer has a multi-definition file (one-definition files are a single row).
    welcome_back: { type: "sequence", enabled: true, origin: "editor", file: "commands/welcome.yml", actions: [
      act("message", { message: "&aWelcome back" })
    ] },
    // In a hand-written file of its own: commands/default.yaml holds the shipped examples (loaded below).
    broadcast: { type: "sequence", enabled: true, origin: "manual", file: "commands/broadcast.yml", actions: [
      act("message", { message: "&c[Broadcast] &fRestart in 5 minutes" })
    ] },
    reload_all: { type: "console_command", enabled: true, origin: "editor", file: "commands/reload_all.yml", form: { command: "/reload_all" }, steps: [
      { key: "1", fields: { "executes-on": "console", "runs-on": "velocity", command: "say reloading" }, foreign: [] },
      { key: "first", fields: { "executes-on": "player", "runs-on": "velocity", command: "say hello" }, foreign: ["note"] }
    ], children: [
      { name: "quick", type: "message_self", fields: { command: "/reload_all quick", aliases: "q", message: "quick reload" }, inactive: [], foreign: [] }
    ] },
    empty_seq: { type: "sequence", enabled: true, origin: "manual", file: "commands/empty_seq.yml", actions: [] },
    spawn: { type: "server", enabled: true, origin: "editor", file: "commands/spawn.yml", form: { command: "/spawn", server: "lobby" } },
    // It was a broadcast once: a sequence does not use its message, which stays in the file.
    maintenance: { type: "sequence", enabled: false, origin: "manual", file: "commands/maintenance.yml", form: { command: "/maintenance", message: "&eMaintenance soon" }, actions: [
      act("message", { message: "&eServer is under <red>maintenance</red>" }),
      act("console_command", { command: "kickall maintenance" })
    ] }
  },
  triggers: {
    "on-join": { type: "join", enabled: true, on: ["join"], then: ["after-welcome"], origin: "editor", file: "triggers/on-join.yml", actions: [act("message", { message: "&aWelcome back" }), act("run_trigger", { trigger: "on-first-join" })] },
    "on-first-join": { type: "join", enabled: true, on: ["first_join", "chain"], origin: "manual", file: "triggers/on-first-join.yml", actions: [act("title", { title: "First time?" })] },
    "after-welcome": { type: "join", enabled: true, on: ["chain"], origin: "editor", file: "triggers/after-welcome.yml", actions: [act("message", { message: "&ePlease read the rules." })] },
    "on-leave": { type: "leave", enabled: false, on: ["disconnect"], origin: "manual", file: "triggers/on-leave.yml", actions: [act("message", { message: "&7bye" })] },
    "on-interval": { type: "interval", enabled: false, on: ["interval"], every: "10m", start: "after", once: false,
      conditions: [{ server: "lobby" }], origin: "editor", file: "triggers/on-interval.yml", actions: [act("message", { message: "&aInterval tick" })] },
    "on-schedule": { type: "schedule", enabled: false, on: ["schedule"], at: ["09:00", "18:30"], days: ["weekdays"],
      timezone: "Asia/Ho_Chi_Minh", proxy_conditions: [{ online_players: { min: 1 } }],
      origin: "editor", file: "triggers/on-schedule.yml", actions: [act("broadcast", { message: "&eScheduled broadcast" })] },
    "on-command": { type: "command", enabled: true, on: ["command"], commands: ["spawn"], cancel: true, origin: "editor", file: "triggers/on-command.yml",
      actions: [act("message", { message: "&c/%command% is disabled here" })] }
  }
};
// M41: animations to open, for whoever starts it with VC_MOCK_ANIMATION=1 (the other browser checks count the triggers above)
if (process.env.VC_MOCK_ANIMATION) store.triggers = Object.assign({
  "event-tonight": { type: "schedule", enabled: true, on: ["schedule"], at: ["19:45"], origin: "editor", file: "triggers/event-tonight.yml", actions: [
    act("animation", { show: "actionbar", to: "everyone", text: "<gold>The tournament starts</gold> <yellow>in a few minutes</yellow>", in: "typewriter", cursor: "_", "in-sound": "block.note_block.hat" }),
    act("animation", { show: "title", to: "everyone", text: "<gold><b>TOURNAMENT</b></gold>", in: "unfold", "in-time": "300ms", while: "shine", stay: "4s", wait: "false" }),
    act("animation", { show: "subtitle", to: "everyone", text: "<gray>Tonight at</gray> <white>20:00</white>", in: "words", "in-time": "1s", after: "800ms", stay: "2500ms" }),
    act("animation", { show: "bossbar", to: "everyone", text: "<b>Starts in <count></b>", in: "none", while: "colors", colors: "#ffe259, #ff7a18, #e0243a", stay: "10s", end: "<green><b>Go!</b></green>", "count-sound": "block.note_block.pling", out: "none", color: "red", overlay: "notched_10" })
  ] },
  "hello-again": { type: "join", enabled: true, on: ["join"], origin: "editor", file: "triggers/hello-again.yml", actions: [
    act("animation", { show: "actionbar", text: "<gold>Welcome back,</gold> <yellow>%player_name%</yellow><gold>!</gold>", in: "typewriter", cursor: "_", "in-sound": "block.note_block.hat" }),
    act("title", { title: "<aqua><b>LOBBY", subtitle: "<gray>Have fun, %player_name%" })
  ] }
}, store.triggers);
// commands/default.yaml and triggers/default.yaml, read here with tools/check/example-yaml.cjs. They are the longer
// example files a server from 1.9.1 or before has (tools/check/fixtures): they use more of the editor, and the checks
// open them by name. VC_MOCK_FRESH=1 shows a new server instead: the two files the plugin ships now, and nothing else.
var FRESH = process.env.VC_MOCK_FRESH === "1";
var FIXTURES = path.join(__dirname, "..", "..", "..", "..", "tools", "check", "fixtures");
var EXAMPLES = { commands: FRESH ? path.join(__dirname, "..", "default-commands.yaml") : path.join(FIXTURES, "example-commands.yaml"),
  triggers: FRESH ? path.join(__dirname, "..", "default-triggers.yaml") : path.join(FIXTURES, "example-triggers.yaml") };
if (FRESH) { store.commands = {}; store.triggers = {}; }
// Every field of a command that is plain text, whatever its type ("enabled" is the switch, not a field here).
var COMMAND_FIELD_KEYS = CATALOGUE.commonCommandFields.concat.apply(CATALOGUE.commonCommandFields, CATALOGUE.commandTypes.map(function (type) { return type.fields; }))
  .filter(function (field) { return !isStructured(field) && field.key !== "enabled"; }).map(function (field) { return field.key; })
  .filter(function (key, index, all) { return all.indexOf(key) === index; });
function exampleText(value) { return value === null || value === undefined ? "" : (typeof value === "object" ? JSON.stringify(value) : String(value)); }
function exampleAction(raw) {
  if (!raw || typeof raw !== "object") return act("message", { message: exampleText(raw) });
  var fields = {}, type = raw.type === undefined && raw.delay !== undefined ? "delay" : String(raw.type), inside = branches.read(type, raw, exampleAction);
  Object.keys(raw).forEach(function (key) { if (key !== "type" && !branches.isInside(type, key)) fields[key] = Array.isArray(raw[key]) && typeof raw[key][0] === "string" ? raw[key].join(", ") : exampleText(raw[key]); });
  return Object.assign(act(type, fields), inside);
}
var parted = require(path.join(__dirname, "mock-parts.js")).made({ alist: function (entry, slot) { return alist(entry, slot); }, applyFields: function (a, b, c) { return applyFields(a, b, c); },
  commandFields: function (type) { return commandFields(type).map(fieldSpec); }, exampleText: exampleText, exampleAction: exampleAction });
function exampleCommand(raw) {
  var entry = { type: String(raw.type || "sequence"), enabled: raw.enabled !== false, origin: "default", file: "commands/default.yaml", form: {} };
  COMMAND_FIELD_KEYS.forEach(function (key) { if (raw[key] != null) entry.form[key] = Array.isArray(raw[key]) ? raw[key].join(key === "aliases" || key === "server" ? ", " : "\n") : exampleText(raw[key]); });
  if (entry.type === "sequence") entry.actions = (raw.actions || []).map(exampleAction);
  else if (entry.type === "console_command") {
    entry.steps = Object.keys(raw["to-run"] || {}).map(function (key) {
      var step = raw["to-run"][key] || {};
      return { key: key, fields: { "executes-on": exampleText(step["executes-on"]), "runs-on": exampleText(step["runs-on"]), command: exampleText(step.command) }, foreign: [] };
    });
  }
  delete entry.form.conditions;
  parted.below(entry, raw, COMMAND_FIELD_KEYS);
  return entry;
}
function exampleTrigger(raw) {
  var events = (Array.isArray(raw.on) ? raw.on : [raw.on]).filter(function (event) { return event != null; }).map(String);
  // listed like the plugin lists it (DefinitionCatalog.triggerEvents): the events, joined
  var entry = { type: events.join(", "), enabled: raw.enabled !== false, on: events, origin: "default", file: "triggers/default.yaml", actions: (raw.actions || []).map(exampleAction) };
  var list = function (value) { return Array.isArray(value) ? value.map(String) : [String(value)]; };
  ["then", "from", "to", "at", "days"].forEach(function (key) { if (raw[key] != null) entry[key] = list(raw[key]); });
  ["every", "scope", "start", "timezone", "cooldown", "while-running"].forEach(function (key) { if (raw[key] != null) entry[key] = String(raw[key]); });
  if (raw.once != null) entry.once = raw.once === true;
  if (raw.max_times != null) entry.max_times = raw.max_times;
  if (raw.commands != null) entry.commands = list(raw.commands);
  if (raw.cancel === true) entry.cancel = true;
  if (raw.arguments != null) entry.arguments = String(raw.arguments);
  if (raw.conditions) entry.conditions = raw.conditions;
  if (raw.proxy_conditions) entry.proxy_conditions = raw.proxy_conditions;
  ["on_failure", "on_error"].forEach(function (slot) {
    if (Array.isArray(raw[slot])) { entry.handlers = entry.handlers || {}; entry.handlers[slot] = raw[slot].map(exampleAction); }
  });
  return entry;
}
(function loadShippedExamples() {
  try {
    var parseExampleYaml = require(path.join(__dirname, "..", "..", "..", "..", "tools", "check", "example-yaml.cjs")).parseExampleYaml;
    [["commands", EXAMPLES.commands, exampleCommand]].concat(process.env.VC_MOCK_PARTS === "1" ? [["commands", path.join(FIXTURES, "example-parts.yaml"), exampleCommand], ["commands", path.join(FIXTURES, "example-branches.yaml"), exampleCommand], ["triggers", path.join(FIXTURES, "example-branches.yaml"), exampleTrigger]] : [], [["triggers", EXAMPLES.triggers, exampleTrigger]]).forEach(function (source) {
      var kind = source[0];
      var parsed = parseExampleYaml(fs.readFileSync(source[1], "utf8")) || {};
      Object.keys(parsed[kind] || {}).forEach(function (name) {
        if (store[kind][name]) { console.warn("mock: the shipped example '" + name + "' has the name of a fixture; the fixture is kept"); return; }
        store[kind][name] = source[2](parsed[kind][name] || {});
      });
    });
  } catch (error) {
    console.warn("mock: the shipped examples could not be read, so default.yaml is missing: " + error.message);
  }
})();

// DefinitionCatalog.triggerEvents: a trigger is listed under its events, joined. Every command has a command line.
Object.keys(store.triggers).forEach(function (name) { store.triggers[name].type = store.triggers[name].on.join(", "); });
Object.keys(store.commands).forEach(function (name) {
  var entry = store.commands[name];
  entry.form = entry.form || {};
  if (!entry.form.command) entry.form.command = "/" + name;
});

var fileRegistry = { commands: Object.create(null), triggers: Object.create(null) };
Object.keys(store).forEach(function (kind) {
  Object.keys(store[kind]).forEach(function (name) {
    var entry = store[kind][name];
    var filename = path.basename(entry.file);
    fileRegistry[kind][filename] = { origin: entry.origin };
  });
});
if (FRESH) fileRegistry.triggers["default.yaml"] = { origin: "default" }; // it is there, and holds none yet
var TRIGGER_EVENTS = ["join", "first_join", "server_switch", "disconnect", "veloauth_auth_success", "online_mode_auth_success", "external_auth_success", "kicked", "server_stopped", "command", "resource_pack", "locale_change", "server_registered", "server_unregistered", "interval", "schedule", "conditions_met", "chain", "quests_plus_quest_done"];
// M32c: one plugin built on the API (QuestsPlus), switched off by the admin (integrations.quests_plus: off): its
// vocabulary stays declared, so the editors list it under its own name with a "Needs QuestsPlus" badge.
var MOCK_ADDON = { id: "quests_plus", name: "QuestsPlus", state: "disabled" };
function mockAddonNeeds(item) {
  return Object.assign(item, { requires: MOCK_ADDON.id, requiresName: MOCK_ADDON.name, needsName: MOCK_ADDON.name, needsState: MOCK_ADDON.state });
}
var FORM_TYPES = CATALOGUE.commandTypes.map(function (type) { return type.id; });
function commandFields(type) {
  var own = CATALOGUE.commandTypes.filter(function (candidate) { return candidate.id === type; })[0];
  return CATALOGUE.commonCommandFields.concat(own ? own.fields : []);
}
// EditorBrowser.commandFormView: the fields of the type with their text, the ones the type does not use, and what the
// parser reads from the command text ("[name:type]").
function commandForm(name, e, canEdit, usage) {
  var specs = commandFields(e.type), common = CATALOGUE.commonCommandFields.map(function (spec) { return spec.key; });
  if (usage) specs = [{ key: "arguments", required: true, help: "what is typed after the command's name", kind: "string" }].concat(specs.filter(function (spec) { return ["command", "aliases", "usages"].indexOf(spec.key) < 0; }));
  var used = specs.map(function (spec) { return spec.key; });
  var form = parted.formOf(e);
  var parameters = parted.args(form.command).map(function (one) { return { name: one.name, type: one.type, optional: one.optional }; });
  return {
    type: e.type, types: FORM_TYPES,
    capabilities: (e.type === "sequence" ? ["action_list"] : e.type === "console_command" ? ["step_list"] : []).concat(!usage && require("./mock-yaml.js").turns(e.type) ? ["full_form"] : []),
    fields: [{ key: "type", required: true, help: "one of: " + FORM_TYPES.join(", "), value: e.type }].concat(specs.map(function (spec) {
      var tall = spec.kind === "condition_tree";
      return Object.assign(fieldSpec(spec), { common: common.indexOf(spec.key) >= 0 || undefined, value: spec.key === "enabled" ? (e.enabled !== false ? "" : "false") : isStructured(spec) ? "" : tall ? (e.conditions ? JSON.stringify(e.conditions) : "") : form[spec.key] || "" }, tall ? { tree: e.conditions } : {});
    })),
    extraFields: [], conditionSchema: triggerForm("", exampleTrigger({ on: "join", actions: [] })).conditionSchema, actionSlots: ACTION_SLOTS.map(function (slot) { return Object.assign({}, slot, { id: slot.id.replace("trigger", "command") }); }),
    inactiveFields: Object.keys(form).filter(function (key) { return used.indexOf(key) < 0; }).map(function (key) { return { key: key, value: form[key] }; })
      .concat(e.type !== "sequence" && e.actions ? [{ key: "actions", value: e.actions.length + " item(s)" }] : []),
    parameters: parameters, canEditHere: canEdit
  };
}
// FieldCodec.empties: blank text for an optional field takes the field out; a required one keeps its empty value.
function applyFields(target, specs, provided) {
  Object.keys(provided || {}).forEach(function (key) {
    var spec = specs.filter(function (candidate) { return candidate.key === key; })[0];
    if (isBlank(provided[key]) && !(spec && spec.required)) delete target[key];
    else target[key] = String(provided[key]);
  });
  return target;
}

function summary(a) { return Object.keys(a.fields).map(function (k) { return a.fields[k]; }).join(" | "); }
// ActionLists.line: the values of the fields the registry puts in an action's summary, in field order.
var LINE_FIELDS = { animation: ["show", "text"], title: ["title", "subtitle"], sound: ["sound"], set_var: ["name", "value"], connect: ["server"], tablist: ["header", "footer"], clear_title: [],
  resource_pack: ["url"], transfer: ["host"], server_command: ["command", "server"], set_global: ["name", "value"], plugin_message: ["channel", "server"], add_server: ["name", "address"], remove_server: ["name"], console_command: ["command"], player_command: ["command"], run_trigger: ["trigger"], run_random: ["triggers"], delay: ["delay"] };
function line(a) {
  return (LINE_FIELDS[a.type] || ["message"]).map(function (key) { return a.fields[key]; })
    .filter(function (value) { return !isBlank(value); }).join(a.type === "set_var" ? " = " : " / ");
}
// The lines of a dry run as WebServer.handleDryRun sends them (editor/DryRun). Every condition passes here, and a called
// trigger is followed until it would call one that is already running.
function traceLine(depth, stateName, key, params, message) { return { depth: depth, state: stateName, message: message, text: { key: key, params: params || {} } }; }
function traceHead(lines, depth, name, entry) {
  var on = (entry.on || []).join(", "), proxy = entry.proxy_conditions || (entry.on || []).indexOf("schedule") >= 0;
  lines.push(traceLine(depth, "INFO", "preview.flow.triggerHeader", { name: name }, "trigger '" + name + "'"));
  lines.push(traceLine(depth, "INFO", "preview.flow.events", { list: on }, "events: " + on));
  lines.push(traceLine(depth, "INFO", "preview.flow.scope", { scope: { key: proxy ? "preview.scope.proxy" : "preview.scope.player", params: {} } }, "scope: " + (proxy ? "proxy (no player)" : "player")));
  if (entry.cooldown) lines.push(traceLine(depth, "INFO", "preview.dry.limits", { list: "cooldown " + entry.cooldown }, "limits: cooldown " + entry.cooldown + " (not evaluated: the dry run reads no state)"));
}
function traceBody(lines, depth, name, entry, started, path, facts) {
  var raw = entry.conditions || entry.proxy_conditions || [];
  var conditions = traceLine(depth, "PASS", "preview.dry.conditions", { shape: raw.length ? JSON.stringify(raw) : "(always)", result: "PASS" }, "conditions: PASS");
  conditions.conditions = raw;
  lines.push(conditions);
  if (!started) { lines.push(traceLine(depth, "UNDETERMINED", "preview.dry.actionsUndetermined", {}, "actions: not predicted (whether this trigger even fires is undetermined)")); return; }
  lines.push(traceLine(depth, "INFO", "preview.dry.actions", {}, "actions (would execute):"));
  traceSteps(lines, depth + 1, name, entry, path, facts);
}
function traceSteps(lines, depth, name, entry, path, facts) {
  facts = facts || {};
  var steps = (entry.actions || []).map(function (a) { return { action: a, target: a.type === "run_trigger" ? a.fields.trigger : null }; })
    .concat((entry.then || []).map(function (target) { return { action: null, target: target }; }));
  if (!steps.length) { lines.push(traceLine(depth, "INFO", "preview.none", {}, "(none)")); return; }
  steps.forEach(function (step, index) {
    var number = String(index + 1), type = step.action ? step.action.type : "run_trigger", effect = EFFECT[type] || "other";
    var row = type === "run_trigger" ? traceLine(depth, "INFO", "preview.flow.stepRunTrigger", { number: number, target: step.target }, number + ". run_trigger -> '" + step.target + "'")
      : type === "delay" ? traceLine(depth, "INFO", "preview.dry.stepDelay", { number: number, delay: step.action.fields.delay }, number + ". delay " + step.action.fields.delay)
      : traceLine(depth, effect === "command" ? "NOT_SIMULATED" : "WOULD_EXECUTE", "preview.flow.stepAction", { number: number, name: type }, number + ". " + type);
    if (step.action) row.action = { type: type, label: (TYPE_INFO[type] || {}).label || "", line: line(step.action), effect: effect };
    lines.push(row);
    if (step.action) {
      var only = (step.action.conditions || {})["if"], held = only ? branches.ask(only, facts) : "PASS";
      if (held === "FAIL") { row.state = "FAIL"; lines.push(Object.assign(traceLine(depth + 1, "FAIL", "preview.dry.leftOut", { shape: JSON.stringify(only) }, "left out"), { conditions: only })); return; }
      if (step.action.fields.to && type !== "animation") lines.push(traceLine(depth + 1, "INFO", "preview.dry.to", { who: step.action.fields.to }, "for: " + step.action.fields.to));
      if (held !== "PASS") lines.push(Object.assign(traceLine(depth + 1, held, "preview.dry.maybe", { shape: JSON.stringify(only) }, "only when its conditions hold"), { conditions: only }));
      branches.traced(step.action, facts).forEach(function (one) {
        lines.push(Object.assign(traceLine(depth + 1, one.state, one.key, one.params, one.key), one.conditions ? { conditions: one.conditions } : {}));
        if (one.actions && one.state !== "FAIL") traceSteps(lines, depth + 2, name, { actions: one.actions }, path, facts);
      });
    }
    if (type !== "run_trigger") return;
    var called = store.triggers[step.target];
    if (path.indexOf(step.target) >= 0) lines.push(traceLine(depth + 1, "UNKNOWN", "preview.dry.cycle", { target: step.target }, "-> '" + step.target + "' (real cycle)"));
    else if (!called || !called.enabled || called.on.indexOf("chain") < 0) {
      lines.push(traceLine(depth + 1, "FAIL", "preview.chain.unresolved", { target: step.target, reason: { key: called && called.enabled ? "preview.chain.noChainEvent" : "preview.chain.missing", params: {} } }, "-> '" + step.target + "' UNRESOLVED"));
    } else {
      traceHead(lines, depth + 1, step.target, called);
      traceBody(lines, depth + 1, step.target, called, true, path.concat([step.target]), facts);
    }
  });
}
var SLOT_KEYS = ["actions", "on_failure", "on_error"];
var ACTION_SLOTS = [
  { id: "trigger_actions", key: "actions", label: "Actions", help: "what the trigger does", required: true },
  { id: "trigger_on_failure", key: "on_failure", label: "On failure", help: "optional: runs when an action could not do its work, for example because a server is down; its texts can use the failure placeholders", required: false },
  { id: "trigger_on_error", key: "on_error", label: "On error", help: "optional: runs when an action breaks with an error; its texts can use the failure placeholders", required: false }
];
// The list a slot key names: the primary actions, or an optional handler list (absent until it has an action).
function listOf(entry, slot) {
  if (!slot || slot === "actions") return entry.actions || [];
  entry.handlers = entry.handlers || {};
  return entry.handlers[slot] || (entry.handlers[slot] = []);
}
function alist(entry, slot) {
  var list = listOf(entry, slot);
  var key = slot || "actions";
  return {
    slot: entry.actions && entry.on ? "trigger_" + (key === "actions" ? "actions" : key) : "command_actions",
    maxActions: MAX_ACTIONS, types: actionTypes(entry.on ? "trigger" : "command"), schemas: SCHEMAS, typeInfo: TYPE_INFO,
    typesInside: entry.on && proxyWide(entry) ? actionTypes("trigger") : undefined,
    items: list.map(itemView)
  };
}
function itemView(a, i) {
  var effect = EFFECT[a.type] || "other";
  var renderable = ["message", "title", "sound", "delay"].indexOf(effect) >= 0 || a.type === "animation";
  return Object.assign({ index: i, type: a.type, effect: effect, summary: summary(a), line: line(a), fields: a.fields, foreignFields: a.foreign,
    result: renderable ? "STATIC" : "NOT_SIMULATED", previewMode: renderable ? "rendered" : "raw" }, branches.view(a, itemView));
}
function preview(entry) {
  return entry.actions.map(function (a, i) {
    var eff = EFFECT[a.type] || "other";
    return Object.assign({ index: i, type: a.type, effect: eff, result: eff === "command" || eff === "trigger" || a.lists || a.branches ? "NOT_SIMULATED" : "STATIC",
      previewMode: eff === "message" || eff === "title" || a.type === "animation" ? "rendered" : "raw", line: line(a), fields: a.fields }, branches.view(a, itemView));
  });
}
function hasActions(entry) { return !!entry.on || entry.type === "sequence"; }
function isBlank(value) { return value == null || String(value).trim() === ""; }
function missingRequired(type, fields) {
  return branches.plain(SCHEMAS[type] || []).filter(function (spec) { return spec.required && isBlank(fields && fields[spec.key]); }).map(function (spec) { return spec.key; });
}
function validate(entry) {
  var feedback = [];
  if (!hasActions(entry)) {
    commandFields(entry.type).forEach(function (s) {
      if (s.required && !isStructured(s) && isBlank(entry.form && entry.form[s.key])) feedback.push({ level: "ERROR", detail: "missing required field '" + s.key + "'" });
    });
    return { ok: feedback.length === 0, warnings: 0, feedback: feedback };
  }
  entry.actions.forEach(function (a, i) {
    branches.plain(SCHEMAS[a.type] || []).forEach(function (s) {
      if (s.required && isBlank(a.fields[s.key])) feedback.push({ level: "ERROR", detail: "missing required field '" + s.key + "'", definition: a.type, where: "action " + (i + 1) });
    });
  });
  branches.problems(entry.actions, "actions", "action ").forEach(function (row) { feedback.push(row); });
  if (!entry.actions.length) feedback.push({ level: "WARN", detail: "sequence has no actions" });
  var errors = feedback.filter(function (f) { return f.level === "ERROR"; }).length;
  return { ok: errors === 0, warnings: feedback.length - errors, feedback: errors || feedback.length ? feedback : [] };
}
function touch(kind, name, previousEnabled) {
  var e = store[kind][name];
  var sameTarget = draft && draft.kind === kind && draft.name === name;
  var baseEnabled = sameTarget ? draft.baseEnabled : (typeof previousEnabled === "boolean" ? previousEnabled : e.enabled);
  draft = {
    file: e.file, revision: (draft ? draft.revision : 0) + 1, state: "modified",
    kind: kind, name: name, baseEnabled: baseEnabled, id: draft ? draft.id : ++draftIds
  };
  draftTouchedAt = Date.now();
}
// M15c.4: like DraftSessionManager.remainingMillis (10 minutes of idle time). Mode "draftshort" leaves 90 s.
function draftRemaining() {
  if (!draft) return undefined;
  var total = MODE === "draftshort" ? 90000 : 600000;
  return Math.max(0, total - (Date.now() - draftTouchedAt));
}
function pendingFor(d) {
  return Object.keys(applyCodes).map(function (code) { return applyCodes[code]; }).filter(function (given) {
    return d && !given.ended && given.revision === d.revision && given.draft === d.id;
  }).pop() || null;
}
function giveCode(d, target) {
  applyCounter++;
  var code = "MOCK" + applyCounter + "X";
  if (!d.id) d.id = ++draftIds; // a code belongs to one draft, not to the next one of the same file
  applyCodes[code] = { code: code, kind: d.kind, name: d.name, revision: d.revision, draft: d.id, target: target, ended: null };
  return code;
}
function pub(d) {
  if (!d) return null;
  var e = store[d.kind] && store[d.kind][d.name];
  return {
    file: d.file, revision: d.revision, state: d.state, kind: d.kind === "commands" ? "command" : "trigger", name: d.name,
    enabled: e ? e.enabled : d.baseEnabled === true,
    enabledChanged: !!e && e.enabled !== d.baseEnabled,
    restored: d.restored === true
  };
}

function item(name, e) { return { name: name, type: e.type, enabled: e.enabled, state: e.enabled ? "enabled" : "disabled", origin: e.origin, file: e.file }; }

function listFor(kind, query, types) {
  if (MODE === "empty") return { total: 0, items: [], message: "Mock mode: empty" };
  if (MODE === "bad") {
    return { items: [null, { name: "" }, { name: "no-origin" }, { name: "weird origin", type: 5, state: null, origin: "<x y>" }, item("welcome", store.commands.welcome)] };
  }
  var q = (query || "").toLowerCase();
  var typeIds = (types || "").toLowerCase().split(",").filter(Boolean);
  var items = Object.keys(store[kind]).filter(function (n) {
    var e = store[kind][n];
    return !q || [n, e.type, e.file].join(" ").toLowerCase().indexOf(q) >= 0
      || String(e.type).split(",").some(function (id) { return typeIds.indexOf(id.trim()) >= 0; });
  }).map(function (n) { return item(n, store[kind][n]); });
  return { total: items.length, items: items, files: fileRows(kind), fresh: isFresh() };
}
// EditorBrowser.fresh: every definition is in a default file, and none is switched on but the commands a new server has (DefinitionCatalog.EXAMPLES).
function isFresh() {
  return Object.keys(store).every(function (kind) {
    return Object.keys(store[kind]).every(function (name) {
      var e = store[kind][name];
      return e.origin === "default" && (e.enabled === false || (kind === "commands" && ["showcase", "train", "liftoff", "fortune", "network", "chest", "note", "online"].indexOf(name.toLowerCase()) >= 0));
    });
  });
}

function sourceForName(name) {
  if (/^default\.(?:yml|yaml)$/i.test(name)) return "default";
  // Editor ownership is stored in fileRegistry; a filename prefix alone never grants it.
  return "manual";
}

function fileRows(kind) {
  var rows = Object.create(null);
  Object.keys(fileRegistry[kind]).forEach(function (name) {
    rows[name] = { name: name, path: kind + "/" + name, origin: fileRegistry[kind][name].origin, definitions: 0 };
  });
  Object.keys(store[kind]).forEach(function (definitionName) {
    var entry = store[kind][definitionName];
    var name = path.basename(entry.file);
    if (!rows[name]) rows[name] = { name: name, path: kind + "/" + name, origin: entry.origin || sourceForName(name), definitions: 0 };
    rows[name].definitions++;
  });
  return Object.keys(rows).sort().map(function (name) {
    var row = rows[name];
    var definitions = Object.keys(store[kind]).filter(function (definitionName) {
      return path.basename(store[kind][definitionName].file) === name;
    }).map(function (definitionName) {
      return definitionName + ":" + JSON.stringify(store[kind][definitionName]);
    }).join("|");
    row.fingerprint = crypto.createHash("sha256").update(name + "|" + definitions).digest("hex");
    row.sizeBytes = definitions.length;
    return row;
  });
}

function validYamlFilename(name, reserveDefault) {
  return typeof name === "string" && /^[A-Za-z0-9_-]{1,64}\.(?:yml|yaml)$/i.test(name)
    && !(reserveDefault && /^default\.(?:yml|yaml)$/i.test(name));
}

function detail(kind, name, role) {
  var e = store[kind][name];
  if (!e) return null;
  if (MODE === "bad") return { name: name, fields: [null, { key: "x" }, { key: "y", value: null }, { key: 3, value: 4 }], actions: [null, {}] };
  var canEdit = role === "editor"; // YAML source origin never disables editing; sensitive writes use the apply-token flow.
  var d = Object.assign(item(name, e), {
    file: e.file, canEditHere: canEdit,
    fields: [kind === "triggers" ? { key: "on", value: e.on.length === 1 ? e.on[0] : e.on.length + " item(s)" } : { key: "type", value: e.type }]
      .concat(e.enabled ? [] : [{ key: "enabled", value: "false" }])
      .concat(Object.keys(e.form || {}).map(function (key) { return { key: key, value: e.form[key] }; }))
      .concat(e.actions ? [{ key: "actions", value: e.actions.length + " item(s)" }] : []),
    extraFields: e.origin === "manual" ? [{ key: "custom-note", value: "kept as-is" }] : []
  });
  if (hasActions(e)) d.actions = preview(e);
  if (kind === "triggers") d.trigger = triggerForm(name, e);
  if (kind === "commands") d.form = commandForm(name, e, canEdit);
  return d;
}

// It runs for no player in particular.
function proxyWide(e) { var on = [].concat(e.on || []); return on.indexOf("schedule") >= 0 || (on.indexOf("interval") >= 0 && e.scope === "proxy"); }
function triggerForm(name, e) {
  var events = (e.on || []).slice();
  var interval = events.indexOf("interval") >= 0;
  var schedule = events.indexOf("schedule") >= 0;
  var serverSwitch = events.indexOf("server_switch") >= 0;
  var forProxy = proxyWide(e);
  var shown = ["on_failure", "on_error", "while-running"];
  var hidden = ["scope", "every", "start", "at", "days", "timezone", "from", "to",
    "conditions", "proxy_conditions", "once", "max_times", "cooldown", "then"];
  if (interval) {
    shown.push("scope", "every");
    hidden = hidden.filter(function (f) { return f !== "scope" && f !== "every"; });
    if (!forProxy) shown.push("start", "conditions", "once", "max_times", "cooldown", "then");
    else shown.push("proxy_conditions");
  } else if (schedule) {
    shown.push("at", "days", "timezone", "proxy_conditions");
  } else if (serverSwitch) {
    shown.push("from", "to", "conditions", "once", "max_times", "cooldown", "then");
  } else if (!forProxy) {
    shown.push("conditions", "once", "max_times", "cooldown", "then");
  }
  if ((e.on || []).indexOf("command") >= 0 || e.on === "command") shown.push("commands", "cancel", "arguments");
  if (!forProxy && !interval && !serverSwitch && !schedule) {
    hidden = hidden.filter(function (f) { return f !== "conditions" && f !== "once" && f !== "max_times" && f !== "cooldown" && f !== "then"; });
  }
  var values = {};
  ["scope", "every", "start", "at", "days", "timezone", "from", "to", "conditions", "proxy_conditions",
    "once", "max_times", "cooldown", "while-running", "then", "on_failure", "on_error", "commands", "cancel", "arguments"].forEach(function (key) {
    if (Object.prototype.hasOwnProperty.call(e, key)) values[key] = e[key];
  });
  var SPEC = {
    from: ["From servers", "list", "The servers the player leaves. Empty: any server.", "Event details", "lobby, limbo"],
    commands: ["Commands", "list", "The commands this trigger reacts to, without '/'. A name matches the command with any arguments; * matches anything. Empty: every command.", "Event details", "spawn, warp *"],
    cancel: ["Stop it from happening", "boolean", "When the trigger runs, the command or the server move does not happen. Commands with signed arguments (such as /msg) cannot be stopped and still run.", "Event details"],
    arguments: ["Pass the arguments", "boolean", "The command's arguments reach the actions as %command_args% (plain text). Off: only the command's name is passed.", "Event details"],
    to: ["To servers", "list", "The servers the player enters. Empty: any server.", "Event details", "survival, minigames"],
    every: ["Run interval", "text", "How often it runs, from 1 second to 7 days, such as 30s, 10m or 1d.", "Timing", "10m"],
    start: ["First run", "select", "When the first run for a player comes.", "Timing"],
    at: ["Times of day", "list", "One or more times of day, such as 09:00, 18:30.", "Timing", "09:00, 18:30"],
    days: ["Days", "list", "The days it runs on: mon to sun, weekdays or weekend. Empty: every day.", "Timing", "mon, tue, wed"],
    timezone: ["Time zone", "text", "An IANA name such as Asia/Ho_Chi_Minh. Empty: the time zone of the proxy's machine.", "Timing", "Asia/Ho_Chi_Minh"],
    once: ["Run once per player", "boolean", "It runs a single time for each player and never again.", "Per-player limits"],
    max_times: ["Maximum runs per player", "number", "How many times it may run for each player. Empty: no limit.", "Per-player limits", "3"],
    cooldown: ["Cooldown", "text", "How long before it can run again for the same player, such as 30s, 10m or 2h. Empty: no wait.", "Per-player limits", "30m"],
    "while-running": ["When it starts again", "select", "What happens when it starts again before it is over. Each player counts on their own.", "If it is still running"],
    conditions: ["Player conditions", "condition-tree", "What must be true of the player for the actions to run.", "Only when"],
    proxy_conditions: ["Proxy conditions", "condition-tree", "What must be true of the network for the actions to run, such as how many players are online.", "Only when"],
    then: ["Triggers to start", "list", "The triggers to start once every action of this one has finished.", "After it runs", "after_login, give_reward"]
  };
  var OPTIONS = { start: [{ value: "", label: "Default: after one interval" }, { value: "after", label: "After one interval" }, { value: "join", label: "When the player joins" }],
    "while-running": [{ value: "", label: "Default: both run" }, { value: "together", label: "Both run" }, { value: "skip", label: "The new one is left out" }, { value: "restart", label: "It starts over" }, { value: "queue", label: "The new one waits its turn" }] };
  var GROUP_HELP = {
    "Event details": "What the chosen event is about: the servers, the commands or the answers it is limited to.",
    "Per-player limits": "Keep it from running too often for the same player.",
    "If it is still running": "What happens when it starts again before it is over.",
    "Timing": "How often it runs, or at which times.",
    "Only when": "Conditions that must be true for the actions to run. If they are not, nothing happens.",
    "After it runs": "Other triggers to start once this trigger's actions have finished."
  };
  // as the plugin's TriggerFieldRegistry says it, so the page decides what applies to which event
  var WHEN = { from: "capability:server_switch", to: "capability:server_switch", commands: "capability:command", cancel: "capability:command", arguments: "capability:command",
    every: "capability:interval", start: "capability:interval&context:player", at: "capability:schedule", days: "capability:schedule", timezone: "capability:schedule" };
  var ORDER = ["Event details", "Timing", "Per-player limits", "If it is still running", "Only when", "After it runs"];
  var fieldSpecs = Object.keys(SPEC).filter(function (k) { return shown.indexOf(k) >= 0; }).map(function (k) {
    var v = SPEC[k];
    return { key: k, label: v[0], kind: v[1], placeholder: v[4] || "", help: v[2], group: v[3], groupHelp: GROUP_HELP[v[3]],
      placement: v[3] === "After it runs" ? "after-actions" : (v[3] === "Timing" || v[3] === "Event details" ? "event" : "settings"), advanced: ["Only when", "Per-player limits", "If it is still running"].indexOf(v[3]) >= 0, required: k === "every" || k === "at" || (k === "conditions" && events.indexOf("conditions_met") >= 0), when: WHEN[k] || "", options: OPTIONS[k] || [] };
  }).sort(function (x, y) { return ORDER.indexOf(x.group) - ORDER.indexOf(y.group); });
  return {
    fieldSpecs: fieldSpecs,
    scopeWhen: "capability:scope",
    conditionSchema: {
      player: { groups: ["all", "any", "not"], groupInfo: { all: { label: "All of these", help: "Every condition inside must be true." }, any: { label: "Any of these", help: "At least one condition inside must be true." }, not: { label: "Not all of these", help: "True unless every condition inside is true. With one condition inside: that condition must be false." } }, maxDepth: 4, limits: { maxNodes: 1000, maxValues: 1000, maxTextLength: 1000 }, leaves: [
        { id: "first_join", kind: "boolean", default: true, help: "", label: "is joining for the first time", negLabel: "is not joining for the first time" },
        { id: "server", kind: "text_or_list", default: "", help: "Server name", label: "is on server", negLabel: "is not on server", suggest: "servers" },
        { id: "permission", kind: "text_or_list", default: "", help: "Permission node", label: "has permission", negLabel: "does not have permission" },
        { id: "auth_method", kind: "text_or_list", default: "", help: "how VeloAuth authenticated the player", label: "logged in with", negLabel: "did not log in with", requires: "veloauth", needsName: "VeloAuth", needsState: "absent" },
        { id: "online_players", kind: "count_or_range", default: 1, help: "", label: "online players are", negLabel: "online players are not" },
        { id: "username", kind: "text_or_list", default: "", help: "A pattern (regular expression) for the player's name", label: "name matches", negLabel: "name does not match" },
        mockAddonNeeds({ id: "quests_plus_has_quest", kind: "text_or_list", default: "", help: "a quest the player has started (one id or a list)", label: "has the quest", negLabel: "does not have the quest" })], subject: "the player" },
      proxy: { subject: "", groups: ["all", "any", "not"], groupInfo: { all: { label: "All of these", help: "Every condition inside must be true." }, any: { label: "Any of these", help: "At least one condition inside must be true." }, not: { label: "Not all of these", help: "True unless every condition inside is true. With one condition inside: that condition must be false." } }, maxDepth: 4, limits: { maxNodes: 1000, maxValues: 1000, maxTextLength: 1000 }, leaves: [{ id: "online_players", kind: "count_or_range", default: 1, help: "", label: "online players are", negLabel: "online players are not" }] }
    },
    eventCapabilities: { join: ["event_source", "shared_join_moment"], first_join: ["event_source", "shared_join_moment"], interval: ["scope", "interval"], server_switch: ["server_switch", "event_source"], schedule: ["schedule", "event_source"], conditions_met: ["standalone", "needs_conditions", "event_source"], server_stopped: ["event_source"], command: ["command", "event_source"], resource_pack: ["resource_pack", "event_source"], chain: ["chain_target"], quests_plus_quest_done: ["event_source"] },
    eventContexts: { join: "player", first_join: "player", server_switch: "player", disconnect: "player", veloauth_auth_success: "player", online_mode_auth_success: "player", external_auth_success: "player", kicked: "player", server_stopped: "player", command: "player", resource_pack: "player", locale_change: "player", server_registered: "proxy", server_unregistered: "proxy", interval: "scope", schedule: "proxy", conditions_met: "player", chain: "player", quests_plus_quest_done: "player" },
    eventInfo: {
      join: { source: "Velocity proxy", label: "A player joins", description: "Every time a player connects to the network.", group: "Joining and leaving" },
      first_join: { source: "Velocity proxy", label: "A player joins for the first time", description: "Only the first time a player ever connects.", group: "Joining and leaving" },
      server_switch: { source: "Velocity proxy", label: "A player changes server", description: "When a player moves to another backend server.", group: "While playing" },
      disconnect: { source: "Velocity proxy", label: "A player leaves", description: "When a player disconnects from the network.", group: "Joining and leaving" },
      veloauth_auth_success: { label: "A player logs in with VeloAuth", description: "After a successful VeloAuth login, once the player can play. Needs VeloAuth.", group: "Logins", source: "VeloAuth", note: "Needs VeloAuth.", requires: "veloauth", needsName: "VeloAuth", needsState: "absent" },
      online_mode_auth_success: { label: "A player is verified by Mojang", description: "When the proxy runs in online mode and Mojang has verified the player's account, as the player joins.", group: "Joining and leaving", source: "Velocity proxy" },
      external_auth_success: { label: "A login plugin reports a login", description: "When any other login plugin runs the console command /velocityconduit auth after a login.", group: "Logins", source: "Other login plugins" },
      kicked: { source: "Velocity proxy", label: "A server kicks a player", description: "When a backend server kicks a player or refuses them. Velocity may then send them to another server or disconnect them. %kicked_from% names the server, %kick_reason% is its message as plain text.", group: "While playing", provides: "kicked_from,kick_reason" },
      server_stopped: { source: "Velocity proxy", label: "A player's server stops", description: "When the server a player is on stops or crashes; not when it kicks them. The first 'connect' action says where they go instead of being disconnected, and the actions run once they are there. Without one, Velocity decides. %stopped_server% names the server that stopped; the 'server' condition still sees it.", group: "While playing", provides: "stopped_server" },
      command: { source: "Velocity proxy", label: "A player runs a command", description: "When a player types a command, before it runs. With 'cancel: true' the trigger can stop it.", group: "While playing", provides: "command,command_args" },
      resource_pack: { source: "Velocity proxy", label: "A player answers a resource pack", description: "When a player has loaded, declined or failed to load a resource pack, or it was discarded. %pack_status% says which; 'pack_status' picks the answers to react to.", group: "While playing", provides: "pack_status" },
      locale_change: { source: "Velocity proxy", label: "A player changes language", description: "When a player switches their client to another language while online. %player_locale% is the new one, %previous_locale% the old one.", group: "While playing", provides: "previous_locale" },
      server_registered: { source: "Velocity proxy", label: "A server is added", description: "When a backend server is added to the proxy while it runs (by a plugin or a reload). Runs once for the whole proxy; %server% names it.", group: "The network", provides: "server" },
      server_unregistered: { source: "Velocity proxy", label: "A server is removed", description: "When a backend server is removed from the proxy. Runs once for the whole proxy; %server% names it.", group: "The network", provides: "server" },
      interval: { source: "Velocity proxy", label: "Repeatedly", description: "Again and again after a fixed time, for each player or once for the whole proxy.", group: "On a timer" },
      schedule: { source: "Velocity proxy", label: "At set times", description: "At chosen times of day, optionally only on some days. Runs once for the whole proxy.", group: "On a timer" },
      conditions_met: { source: "Velocity proxy", label: "Its conditions become true", description: "Each time all its conditions become true for an online player, or when they join with them already true. A blank event: nothing else starts the trigger, so it needs 'conditions' and no other event can be listed with it. Looked at about once a second; it runs again only after a condition was false in between.", group: "No event of its own" },
      chain: { source: "Velocity proxy", label: "Only when another trigger starts it", description: "Never fires by itself; another trigger starts it.", group: "Started by another trigger" },
      quests_plus_quest_done: mockAddonNeeds({ source: "QuestsPlus", label: "A quest is finished", description: "When a player hands in a quest. %quests_plus_quest% is the quest's id.", group: "Other", provides: "quests_plus_quest,quests_plus_reward" })
    },
    name: name, events: events, scope: e.scope || null, proxyWide: forProxy, options: TRIGGER_EVENTS,
    shownFields: shown, hiddenFields: hidden, values: values, actionSlots: ACTION_SLOTS, dedicatedFields: ["on", "scope", "enabled", "actions", "on_failure", "on_error"]
  };
}

function send(res, status, body, headers) {
  drafts[draftKind] = draft;
  var json = typeof body !== "string";
  res.writeHead(status, Object.assign({ "Content-Type": json ? "application/json" : "text/plain; charset=utf-8" }, headers || {}));
  res.end(json ? JSON.stringify(body) : body);
}
// Live facts for value suggestions and the condition test (the plugin reads them from the proxy).
var LIVE_PLAYERS = { Alex: { server: "survival", permissions: [] }, Steve: { server: "lobby", permissions: ["vip.join"] } };
// VC_MOCK_BUSY=1 shows a busy network instead (M40f): 1,240 players on 40 servers.
var LIVE_SERVERS = ["lobby", "minigames", "survival"];
if (process.env.VC_MOCK_BUSY === "1") {
  LIVE_SERVERS = ["lobby", "lobby-2", "lobby-3", "lobby-4", "survival", "survival-hardcore-season-12", "minigames", "creative"];
  for (var world = 1; LIVE_SERVERS.length < 40; world++) LIVE_SERVERS.push(["bedwars", "skywars", "duels", "event"][world % 4] + "-" + Math.ceil(world / 4));
  LIVE_SERVERS.sort();
  // most of them in the lobbies and on survival, nobody on two servers
  var room = [];
  LIVE_SERVERS.forEach(function (name, place) {
    var share = /^lobby/.test(name) ? 14 : /^survival/.test(name) ? 11 : /^(creative|minigames)/.test(name) ? 5 : /^event-[78]$/.test(name) ? 0 : 1 + place % 4;
    for (var seat = 0; seat < share; seat++) room.push(name);
  });
  var NAMES = ["Alpha", "Bao", "Creeper", "Diamond", "Ender", "Fox", "Golem", "Hero", "Iron", "Jungle", "Kiwi", "Lava", "Minh", "Nether", "Ocelot", "Phantom", "Quartz", "Raven", "Shadow", "Tuan"];
  for (var number = 0; Object.keys(LIVE_PLAYERS).length < 1240; number++) {
    var made = NAMES[number * 7 % NAMES.length] + "_" + (number * 7919 % 100000);
    LIVE_PLAYERS[number % 90 === 0 ? ("." + made + "_Bedrock_Long").slice(0, 17) : made] = { server: room[number * 53 % room.length], permissions: number % 10 === 0 ? ["vip.join"] : [] };
  }
}
// The version is read from VelocityConduit.VERSION, so the mock never shows a stale one.
function pluginVersion() {
  var plugin = "";
  try { plugin = fs.readFileSync(path.join(__dirname, "..", "..", "java", "com", "bachcter", "velocityconduit", "VelocityConduit.java"), "utf8"); } catch (ignored) { /* no sources */ }
  return (/String VERSION = "([^"]+)"/.exec(plugin) || [null, "0.0.0-mock"])[1];
}
function mockTest(node, facts) {
  var type = Object.keys(node)[0], value = node[type];
  var list = Array.isArray(value) ? value : [value];
  if (type === "all") return list.every(function (n) { return mockTest(n, facts); });
  if (type === "any") return list.some(function (n) { return mockTest(n, facts); });
  if (type === "not") return !list.every(function (n) { return mockTest(n, facts); });
  if (type === "server") return list.map(String).map(function (v) { return v.toLowerCase(); }).indexOf(facts.server) >= 0;
  if (type === "permission") return list.some(function (v) { return facts.permissions.indexOf(String(v)) >= 0; });
  if (type === "first_join") return String(value) === String(!!facts.firstJoin);
  if (type === "auth_method") return list.map(String).indexOf(facts.authMethod || "") >= 0;
  if (type === "username") { try { return new RegExp("^(?:" + value + ")$").test(facts.username); } catch (e) { return false; } }
  if (type === "online_players") {
    if (value && typeof value === "object") return (value.min === undefined || facts.online >= value.min) && (value.max === undefined || facts.online <= value.max);
    return facts.online === Number(value);
  }
  return false;
}
function mockConditionTest(res, body) {
  var tree = Array.isArray(body.value) ? body.value : [];
  var rows = tree.length === 1 && tree[0].any && Array.isArray(tree[0].any) ? tree[0].any : tree;
  var facts;
  if (body.field === "proxy_conditions") facts = { online: Object.keys(LIVE_PLAYERS).length };
  else {
    var who = LIVE_PLAYERS[body.player];
    if (!who) return send(res, 404, { message: body.player ? "'" + body.player + "' is not online" : "choose an online player to test with" });
    facts = { username: body.player, server: who.server, permissions: who.permissions, firstJoin: body.firstJoin === true, authMethod: body.authMethod || "" };
  }
  var out = { pass: tree.every(function (n) { return mockTest(n, facts); }), rows: rows.map(function (n) { return mockTest(n, facts); }) };
  if (facts.online !== undefined) out.onlinePlayers = facts.online; else { out.player = body.player; out.server = facts.server; }
  return send(res, 200, out);
}

function readBody(req, cb) {
  var chunks = [];
  req.on("data", function (c) { chunks.push(c); });
  req.on("end", function () { readText(Buffer.concat(chunks), cb); });
}
function readText(bytes, cb) { var t = bytes.toString(), parsed = {}; try { parsed = t ? JSON.parse(t) : {}; } catch (e) { /* not JSON */ } cb(parsed, t, bytes); }
// A stand-in for Uploads.java: what is too large for one message comes in parts of 512 KB, and the request it belongs to names it.
var uploads = {}, uploadCount = 0;
function mockUpload(res, url, sid, part) {
  var id = url.searchParams.get("id"), size = Number(url.searchParams.get("size")), up = uploads[sid];
  if (part.length > 512 * 1024 || size > 12 * 1024 * 1024) return send(res, 413, presets.words("diag.web.requestBodyTooLarge"));
  if (!id) up = uploads[sid] = { id: "upload" + (++uploadCount), size: size, data: Buffer.alloc(0) };
  if (!up || id && (id !== up.id || Number(url.searchParams.get("at")) !== up.data.length)) return send(res, 409, presets.words("diag.web.uploadIncomplete"));
  up.data = Buffer.concat([up.data, part]);
  return send(res, 200, { id: up.id });
}
// M15d: relative lifetimes like WebServer.handleSessionView. Modes: "warn" (125 s window, so the banner appears after ~5 s),
// "limit" (the sign-in cap is 90 s away), "short" (20 s window), "notiming" (an older server that sends none).
function sessionTiming(session) {
  if (MODE === "notiming") return undefined;
  var ttl = MODE === "warn" ? 125000 : MODE === "short" ? 20000 : 600000;
  var hard = MODE === "limit" ? 90000 : 8 * 60 * 60 * 1000 - (Date.now() - (session.created || Date.now()));
  // "+" (M15d): time added to this session, at most an hour ahead in all, like WebSessions.extend.
  var extra = Math.min(session.extraMs || 0, 3600000 - ttl);
  var timing = { sessionTtlMs: ttl, idleTimeoutMs: 900000, sessionRemainingMs: Math.min(ttl + Math.max(0, extra), Math.max(0, hard)), idleRemainingMs: 900000 + Math.max(0, extra), hardRemainingMs: Math.max(0, hard),
    signedInAgoMs: Math.max(0, Date.now() - (session.created || Date.now())), maxLifetimeMs: 8 * 60 * 60 * 1000 };
  if (draft && MODE !== "nodrafttiming") timing.draftRemainingMs = draftRemaining();
  return timing;
}
// M15a: stand-ins for GET /api/export and /api/export/plan (the real ones are WebServer.handleExport).
function exportMember(kindKey, name, entry) {
  return { kind: kindKey === "triggers" ? "trigger" : "command", name: name, file: entry.file, enabled: entry.enabled !== false, privileged: entry.type === "console_command" };
}
function mockExport(res, url, plan) {
  var q = url.searchParams;
  var scope = q.get("scope");
  var kindRaw = String(q.get("kind") || "").replace(/s$/, "");
  var kindKey = kindRaw === "trigger" ? "triggers" : "commands";
  var members = [], dangling = [], filename = "export.yml", contentType = "application/x-yaml; charset=utf-8", body = "";
  function yamlOf(list) {
    return list.map(function (m) { var e = store[m.kind === "trigger" ? "triggers" : "commands"][m.name]; return "  " + m.name + ":\n    type: " + e.type + "\n"; }).join("");
  }
  if (scope === "definition") {
    var entry = store[kindKey][q.get("name")];
    if (!entry) return send(res, 404, { message: "There is no " + kindRaw + " named '" + q.get("name") + "'." });
    members = [exportMember(kindKey, q.get("name"), entry)];
    filename = kindRaw + "-" + q.get("name") + ".yml";
    body = "# Exported (mock)\n" + kindKey + ":\n" + yamlOf(members);
  } else if (scope === "file") {
    Object.keys(store[kindKey]).forEach(function (name) { if (path.basename(store[kindKey][name].file) === q.get("file")) members.push(exportMember(kindKey, name, store[kindKey][name])); });
    if (!members.length) return send(res, 404, { message: "There is no file '" + q.get("file") + "' in " + kindKey + "." });
    filename = q.get("file");
    body = kindKey + ":\n" + yamlOf(members);
  } else if (scope === "chain") {
    var start = q.get("name");
    if (!store.triggers[start]) return send(res, 404, { message: "There is no trigger named '" + start + "'." });
    var direction = q.get("direction") || "down";
    var order = [start], seen = {}; seen[start] = true;
    for (var i = 0; i < order.length; i++) {
      var e = store.triggers[order[i]];
      var next = [];
      if (direction !== "up") next = next.concat(e.then || [], e.actions.filter(function (a) { return a.type === "run_trigger"; }).map(function (a) { return a.fields.trigger; }));
      if (direction !== "down") Object.keys(store.triggers).forEach(function (other) {
        var o = store.triggers[other];
        if ((o.then || []).indexOf(order[i]) >= 0 || o.actions.some(function (a) { return a.type === "run_trigger" && a.fields.trigger === order[i]; })) next.push(other);
      });
      next.forEach(function (n) { if (store.triggers[n] && !seen[n]) { seen[n] = true; order.push(n); } });
    }
    var include = q.get("include") ? q.get("include").split(",") : null;
    var kept = order.filter(function (n) { return !include || include.indexOf(n) >= 0 || n === start; });
    members = kept.map(function (n) { return exportMember("triggers", n, store.triggers[n]); });
    kept.forEach(function (n) {
      (store.triggers[n].then || []).forEach(function (t) { if (kept.indexOf(t) < 0) dangling.push(n + " -> " + t); });
    });
    filename = "triggers-chain-" + start + ".yml";
    body = "triggers:\n" + yamlOf(members);
  } else if (scope === "all") {
    contentType = "application/zip";
    filename = "velocityconduit-export-both-mock.zip";
    Object.keys(store.commands).forEach(function (n) { members.push(exportMember("commands", n, store.commands[n])); });
    Object.keys(store.triggers).forEach(function (n) { members.push(exportMember("triggers", n, store.triggers[n])); });
    body = "PK-mock";
  } else {
    return send(res, 400, { message: "Unknown export scope '" + scope + "' (use definition, file, chain or all)." });
  }
  if (plan) {
    return send(res, 200, { scope: scope, filename: filename, contentType: contentType, size: body.length, definitions: members.length,
      privileged: members.filter(function (m) { return m.privileged; }).length, commentsKept: true, members: members, dangling: dangling,
      notes: MODE === "exportnote" ? [{ message: "The command 'x' was re-formatted and its comments were not kept." }] : [],
      draftOpen: !!(draft && members.some(function (m) { return draft.name === m.name; })) });
  }
  res.writeHead(200, { "Content-Type": contentType, "Content-Disposition": 'attachment; filename="' + filename + '"' });
  res.end(body);
}
// M15b: stand-ins for the /api/import/* routes (the real ones are WebServer.handleImport and ImportService).
var importPlan = null;
var importConfirmed = null;
var importCounter = 0;
// M38b: the preset routes. What a preset makes is held as an import plan (made), reviewed and applied by the routes below.
var presets = require(path.join(__dirname, "mock-presets.js"))({
  store: store, files: fileRegistry, send: send, catalogue: CATALOGUE, typeInfo: TYPE_INFO, servers: LIVE_SERVERS,
  langSource: path.join(__dirname, "..", "lang"), langServer: process.env.VC_MOCK_LANG_DIR || null,
  mode: function () { return MODE; },
  conditionSchema: function () { return triggerForm("", exampleTrigger({ on: "join", actions: [] })).conditionSchema; },
  actionItems: function (actions) { return alist({ actions: actions.map(exampleAction) }).items; },
  holdPlan: function (made) {
    importPlan = { id: "plan" + (++importCounter), made: made, token: null, items: [] };
    importPlan.privileged = importJson().privileged;
    return importJson();
  }
});
function importJson() {
  if (!importPlan) return null;
  if (importPlan.made) return importPlan.made.plan(importPlan.id);
  var items = importPlan.items;
  var accepted = items.filter(function (i) { return i.action !== "skip"; });
  var files = [];
  var created = accepted.filter(function (i) { return i.action === "import" || i.action === "rename"; }).length;
  var replaced = accepted.filter(function (i) { return i.action === "replace"; }).length;
  if (created) files.push({ path: "commands/_imported-mock.yml", created: true, definitions: created });
  if (replaced) files.push({ path: "commands/welcome.yml", created: false, definitions: replaced });
  return { planId: importPlan.id, counts: { imported: created, replaced: replaced, skipped: items.length - accepted.length, privileged: importPlan.privileged ? accepted.length : 0, warnings: 0, invalid: 0 },
    privileged: importPlan.privileged, hasErrors: false, canReview: accepted.length > 0, block: null, files: files, notes: [], problems: [], items: items.map(function (i) {
      return { id: i.id, kind: "command", name: i.name, source: "upload", status: i.status, action: i.action, targetName: i.target, privileged: importPlan.privileged, accepted: i.action !== "skip", type: "sequence", command: null, actions: 1, reasons: [], errors: [], problems: [] };
    }) };
}
function applyImportPlan() {
  var created = [], replaced = [];
  if (importPlan.made) importPlan.made.definitions.forEach(function (d) {
    var entry = (d.kind === "commands" ? exampleCommand : exampleTrigger)(d.raw);
    entry.file = d.file;
    entry.origin = "editor";
    if (d.kind === "commands" && !entry.form.command) entry.form.command = "/" + d.name;
    store[d.kind][d.name] = entry;
    fileRegistry[d.kind][path.basename(d.file)] = { origin: "editor" };
    if (created.indexOf(d.file) < 0) created.push(d.file);
  });
  importPlan.items.forEach(function (i) {
    if (i.action === "import" || i.action === "rename") {
      store.commands[i.target] = { type: "sequence", enabled: true, origin: "editor", file: "commands/_imported-mock.yml", actions: [act("message", { message: "imported" })] };
      if (created.indexOf("commands/_imported-mock.yml") < 0) created.push("commands/_imported-mock.yml");
      fileRegistry.commands["_imported-mock.yml"] = { origin: "editor" };
    } else if (i.action === "replace") {
      store.commands[i.name].actions = [act("message", { message: "replaced" })];
      if (replaced.indexOf("commands/welcome.yml") < 0) replaced.push("commands/welcome.yml");
    }
  });
  importPlan = null;
  return { created: created, replaced: replaced };
}
// The answers that differ for a plan a preset made: it is whole, and a name taken meanwhile stops it. True when answered.
function refuseMadePlan(res, p, body) {
  var error = function (status, key, params) { presets.error(res, status, key, params); return true; };
  if (["/api/import/resolve", "/api/import/review", "/api/import/apply", "/api/import/apply-code"].indexOf(p) < 0) return false;
  if (body.planId !== importPlan.id) return p === "/api/import/apply" ? error(409, "diag.import.noPending") : error(p === "/api/import/resolve" ? 400 : 404, "diag.import.noPlan");
  if (p === "/api/import/resolve") return error(400, "diag.preset.planIsWhole");
  var now = importJson();
  if (p === "/api/import/apply") {
    if (importPlan.privileged) { send(res, 409, Object.assign(presets.words("diag.import.needsConsole"), { code: "NEEDS_CONSOLE" })); return true; }
    if (body.token !== importPlan.token) return error(409, importPlan.token ? "diag.import.staleToken" : "diag.import.noPending");
    return now.canReview ? false : error(409, "diag.import.changedSinceReview");
  }
  if (!now.canReview || (p === "/api/import/apply-code" && !now.privileged)) return error(409, "diag.import.notReady");
  return false;
}
function mockImport(req, res, url, p, body, raw, session) {
  if (p === "/api/import/plan" && req.method === "GET") return send(res, 200, { plan: importJson() });
  if (p === "/api/import/plan" && req.method === "POST") {
    if (presets.isPreset(raw)) return presets.hold(res, session, raw);
    if (/HOSTILE/.test(raw)) return send(res, 400, { message: "The archive contains an entry name that is not allowed ('../x'), so none of it was read." });
    var names = [];
    String(raw).replace(/^(?:  )?([A-Za-z0-9_-]+):\s*$/gm, function (m, name) { if (["commands", "triggers", "actions", "then", "conditions"].indexOf(name) < 0 && names.indexOf(name) < 0) names.push(name); return m; });
    if (!names.length) return send(res, 400, { message: "No definitions were found in the upload." });
    importPlan = { id: "plan" + (++importCounter), privileged: /console_command/.test(raw), token: null, items: names.map(function (name, index) {
      var exists = !!store.commands[name];
      return { id: index + 1, name: name, status: exists ? "conflict" : "new", action: exists ? "skip" : "import", target: name };
    }) };
    return send(res, 200, importJson());
  }
  if (p.indexOf("/api/import/apply-code/") === 0) {
    if (importConfirmed) return send(res, 200, Object.assign({ status: "confirmed", applied: true, created: importConfirmed.created, replaced: importConfirmed.replaced, message: "Imported" }, importConfirmed.words));
    return send(res, 200, { status: "waiting" });
  }
  if (!importPlan) return send(res, 404, { message: "There is no import plan (it may have expired). Upload the file again." });
  if (importPlan.made && refuseMadePlan(res, p, body)) return;
  if (p === "/api/import/resolve") {
    var bad = null;
    (body.items || []).forEach(function (row) {
      var item = importPlan.items.filter(function (i) { return i.id === row.id; })[0];
      if (!item) { bad = "There is no item " + row.id + " in the plan."; return; }
      if (["skip", "import", "replace", "rename"].indexOf(row.action) < 0) { bad = "Item " + row.id + " needs a valid choice."; return; }
      if (row.action === "rename" && (!/^[A-Za-z0-9_-]{1,64}$/.test(row.name || "") || store.commands[row.name])) { bad = "'" + row.name + "' is not available as a name."; return; }
      item.action = row.action;
      item.target = row.action === "rename" ? row.name : item.name;
    });
    if (bad) return send(res, 400, { message: bad });
    return send(res, 200, importJson());
  }
  if (p === "/api/import/diff") return send(res, 200, { available: true, lines: [{ op: "-", text: "    message: old" }, { op: "+", text: "    message: new" }] });
  if (p === "/api/import/cancel") { importPlan = null; return send(res, 200, { cancelled: true }); }
  if (p === "/api/import/review") { importPlan.token = "review-" + (++importCounter); return send(res, 200, { token: importPlan.token, privileged: importPlan.privileged, expiresInMs: 120000 }); }
  if (p === "/api/import/apply") {
    if (importPlan.privileged) return send(res, 409, { message: "This plan contains console or backend actions. Confirm it from the proxy console or in chat with the one-time code.", code: "NEEDS_CONSOLE" });
    if (body.token !== importPlan.token) return send(res, 409, { message: "That confirmation is out of date. Review the plan again." });
    var made = importPlan.made, result = applyImportPlan();
    return send(res, 200, Object.assign({ applied: true, message: "Imported", created: result.created, replaced: result.replaced, backups: {} },
      made ? Object.assign(presets.words("diag.import.applied", { created: result.created.length, replaced: 0 }), { warning: null, warningText: null }) : null));
  }
  if (p === "/api/import/apply-code") {
    importConfirmed = null;
    return send(res, 200, { code: "MOCKIMPORTCODE00000000000000000000", command: "/velocityconduit weditor import MOCKIMPORTCODE00000000000000000000 confirm", expiresAt: Date.now() + 300000 });
  }
  return send(res, 404, { message: "Unknown route." });
}
function cookieSid(req) { var m = /(?:^|;\s*)vc_session=([a-f0-9]+)/.exec(req.headers.cookie || ""); return m ? m[1] : null; }
function newSession(res, role) {
  var sid = crypto.randomBytes(16).toString("hex");
  sessions[sid] = { sid: sid, csrf: crypto.randomBytes(12).toString("hex"), role: role, created: Date.now() };
  return { sid: sid, headers: { "Set-Cookie": "vc_session=" + sid + "; HttpOnly; Path=/; SameSite=Strict" } };
}

var STATIC = { "/": "index.html", "/index.html": "index.html", "/style.css": "style.css" };
var TYPES = { ".html": "text/html; charset=utf-8", ".js": "text/javascript", ".css": "text/css", ".json": "application/json; charset=utf-8", ".md": "text/markdown; charset=utf-8" };
// M13a/M13b: the same narrow shapes WebServer.localizedResource accepts. Locale bundles live next to this file; Wiki pages are
// authored in docs/wiki and copied into the JAR by Maven, so the mock reads them from the source folder.
var WIKI_SOURCE = path.join(__dirname, "..", "..", "..", "..", "docs", "wiki");
// Interface languages: the bundled src/main/resources/lang/*.yml plus, like the plugin's plugins/velocityconduit/lang/
// folder, an optional server folder given as VC_MOCK_LANG_DIR (files <code>.yml and wiki/<code>/<page>.md).
var LANG_SOURCE = path.join(__dirname, "..", "lang");
var LANG_SERVER = process.env.VC_MOCK_LANG_DIR || null;
var langYaml = require(path.join(__dirname, "..", "..", "..", "..", "tools", "check", "lang-yaml.cjs"));
var styleSheet = require(path.join(__dirname, "..", "..", "..", "..", "tools", "check", "web-style.cjs")).styleSheet;
function languagePayload(p) {
  if (p === "/i18n/index.json") return JSON.stringify(langYaml.loadLanguages(LANG_SOURCE, LANG_SERVER).index);
  var bundle = /^\/i18n\/([a-z]{2,3}(?:-[a-z0-9]{2,8})?)\.json$/.exec(p);
  if (bundle) {
    var messages = langYaml.loadLanguages(LANG_SOURCE, LANG_SERVER).messages[bundle[1]];
    return messages ? JSON.stringify(messages) : null;
  }
  return null;
}
function localizedFile(p) {
  if (p === "/wiki/index.json") return path.join(WIKI_SOURCE, "index.json");
  var page = /^\/wiki\/([a-z]{2,3}(?:-[a-z0-9]{2,8})?)\/([a-z0-9]+(?:-[a-z0-9]+){0,7})\.md$/.exec(p);
  if (page) {
    var own = LANG_SERVER ? path.join(LANG_SERVER, "wiki", page[1], page[2] + ".md") : null;
    return own && fs.existsSync(own) ? own : path.join(WIKI_SOURCE, page[1], page[2] + ".md");
  }
  return null;
}

function matchesIfNoneMatch(header, etag) {
  if (!header) return false;
  return header.split(",").some(function (candidate) {
    var tag = candidate.trim();
    if (tag === "*") return true;
    if (tag.indexOf("W/") === 0) tag = tag.slice(2).trim();
    return tag === etag;
  });
}

// M30: a stand-in for WebServer.handlePlayerHistory: one player's runs across every trigger, each row naming its trigger.
function mockPlayerHistory(res, player) {
  var now = Date.now();
  var lower = String(player).toLowerCase();
  var all = [
    { first: now - 20000, last: now - 20000, count: 1, outcome: "ran", trigger: "on-join", event: "join", player: "Alex", message: null, text: null },
    { first: now - 70000, last: now - 70000, count: 1, outcome: "ran", trigger: "on-first-join", event: "first_join", player: "Alex", message: null, text: null },
    { first: now - 90000, last: now - 90000, count: 1, outcome: "failed", trigger: "on-join", event: "join", player: "Alex", message: "action connect failed: the server 'lobby' is offline",
      text: { key: "runtime.history.failed.action", params: { action: "connect", reason: { key: "raw", params: { text: "the server 'lobby' is offline" } } } } },
    { first: now - 45000, last: now - 45000, count: 3, outcome: "skipped", trigger: "on-join", event: "join", player: "Bea", message: "condition not met: server: [survival]",
      text: { key: "runtime.history.skipped.conditions", params: { condition: "server: [survival]" } } }
  ];
  var entries = all.filter(function (row) { return String(row.player).toLowerCase() === lower; });
  return send(res, 200, { player: player, available: true, capacity: 5000, since: MOCK_STARTED, total: entries.length, entries: entries });
}

// M20b: a stand-in for WebServer.handleHistory. on-join has one entry of every outcome; a disabled trigger is not loaded;
// every other loaded trigger has nothing yet. Texts come as English plus { key, params }, as the plugin sends them.
var MOCK_STARTED = Date.now() - 3 * 3600 * 1000;
var overview = require(path.join(__dirname, "mock-overview.js"))({
  store: store, players: LIVE_PLAYERS, servers: LIVE_SERVERS, started: MOCK_STARTED, fresh: FRESH, isFresh: isFresh, busy: process.env.VC_MOCK_BUSY === "1", send: send, version: pluginVersion
});
var show = require(path.join(__dirname, "mock-show.js"))({ players: LIVE_PLAYERS, send: send, line: line, catalogue: CATALOGUE, proxyWide: proxyWide });
function mockHistory(res, name, player) {
  if (player) return mockPlayerHistory(res, player);
  if (!name) return send(res, 400, { message: "name one trigger: ?trigger= followed by its name (at most 128 characters)" });
  var entry = store.triggers[name];
  var loaded = !!entry && entry.enabled !== false;
  var now = Date.now();
  function row(ago, count, outcome, player, event, key, params, english) {
    return { first: now - ago - (count - 1) * 60000, last: now - ago, count: count, outcome: outcome, event: event, player: player,
      message: english, text: key ? { key: key, params: params } : null };
  }
  var entries = name !== "on-join" ? [] : [
    row(20000, 1, "ran", "Alex", "join", null, null, null),
    row(45000, 3, "skipped", "Bea", "join", "runtime.history.skipped.conditions", { condition: "server: [survival]" }, "condition not met: server: [survival]"),
    row(90000, 1, "failed", "Alex", "join", "runtime.history.failed.action", { action: "connect", reason: { key: "raw", params: { text: "the server 'lobby' is offline" } } }, "action connect failed: the server 'lobby' is offline"),
    row(120000, 2, "skipped", "Cy", "join", "runtime.history.skipped.cooldown", { cooldown: "10m" }, "on cooldown (10m between runs)"),
    row(300000, 1, "stopped", "Alex", "chain", "runtime.history.stopped.limit", { limit: { key: "log.trigger.limitRuns", params: { count: "100" } }, caller: "on-join" }, "chain.max-runs (100) reached (called by 'on-join'); the rest of this branch did not run"),
    row(600000, 1, "ran", "Bea", "join", null, null, null)
  ];
  return send(res, 200, { trigger: name, available: true, loaded: loaded, events: loaded ? (entry.on || []).slice().sort() : [], capacity: 5000,
    since: MOCK_STARTED, total: entries.length, entries: entries });
}

function api(req, res, url, session, body) {
  var parts = url.pathname.split("/").filter(Boolean).slice(1).map(decodeURIComponent); // drop "api"
  var method = req.method;
  var head = parts[0];

  if (head === "draft") {
    if (parts[1] === "discard" && method === "POST") {
      var before = draft && !draft.op && bases[draft.kind];
      if (before && before.name === draft.name) store[draft.kind][draft.name] = JSON.parse(before.json);
      draft = null;
      return send(res, 200, {});
    }
    if (parts[1] === "touch" && method === "POST") {
      // M15c.4: the activity heartbeat keeps the actor's own draft alive.
      if (draft) draftTouchedAt = Date.now();
      var touched = { draft: pub(draft) };
      if (draft) touched.draftRemainingMs = draftRemaining();
      return send(res, 200, touched);
    }
    if (parts[1] === "pending-apply" && method === "GET") {
      var waiting = pendingFor(draft);
      if (!waiting) return send(res, 200, { pending: false });
      return send(res, 200, { pending: true, applied: false, needsConfirmation: true, code: waiting.code, target: waiting.target, revision: waiting.revision,
        message: "This source requires a one-time console/chat apply token: /velocityconduit weditor apply " + waiting.code + " confirm" });
    }
    if (parts[1] === "apply-code" && parts[2] && method === "GET") {
      // like WebServer.handleApplyCodeStatus
      var given = applyCodes[parts[2]], of = given && drafts[given.kind];
      return send(res, 200, Object.assign({ drafts: { commands: pub(drafts.commands), triggers: pub(drafts.triggers) },
        status: !given ? "expired" : given.ended ? given.ended : !of ? "closed" : pendingFor(of) === given ? "waiting" : "changed" },
        given && given.ended === "failed" ? { message: "save failed", text: { key: "diag.webServer.saveFailed", params: {} } } : {}));
    }
    if (!draft) return send(res, 404, { message: "No pending draft." });
    var entry = store[draft.kind][draft.name];
    if (parts[1] === "review") {
      var v = validate(entry);
      return send(res, 200, { kind: draft.kind === "commands" ? "command" : "trigger", name: draft.name, origin: entry.origin, revision: draft.revision, file: draft.file,
        defaultTarget: entry.origin === "default",
        needsConfirmation: entry.origin === "default" || entry.origin === "manual" || (entry.actions || []).some(function (action) { return PRIVILEGED_ACTIONS.indexOf(action.type) >= 0; }),
        validation: v,
        diff: { summary: "(1 changed)", changes: [{ kind: "CHANGED", path: draft.name + ".actions", before: "…", after: entry.actions ? entry.actions.length + " actions" : JSON.stringify(entry.form) }], lines: ["--- " + draft.file, "+++ " + draft.file, "@@ mock @@", "-old line", "+new line"] } });
    }
    if (parts[1] === "apply" && method === "POST") {
      if (body.confirmed !== true) return send(res, 400, { message: "Explicit confirmation is required." });
      if (body.revision !== draft.revision || body.kind !== (draft.kind === "commands" ? "command" : "trigger") || body.name !== draft.name || body.target !== draft.file) {
        return send(res, 409, { message: "The draft changed since Review; review it again before applying." });
      }
      var validation = validate(entry);
      if (!validation.ok) return send(res, 400, { message: "Draft has validation errors.", validation: validation });
      var target = draft.file;
      var needsConsoleConfirmation = entry.origin === "default" || entry.origin === "manual"
        || (entry.actions || []).some(function (action) { return PRIVILEGED_ACTIONS.indexOf(action.type) >= 0; });
      if (needsConsoleConfirmation) {
        var token = giveCode(draft, target);
        return send(res, 409, {
          applied: false, needsConfirmation: true, code: token, target: target, revision: draft.revision,
          message: "This source requires a one-time console/chat apply token: /velocityconduit weditor apply " + token + " confirm"
        });
      }
      if (draft.op && draft.op.remove) delete store[draft.kind][draft.name];
      if (draft.op && draft.op.rename) { store[draft.kind][draft.op.rename] = store[draft.kind][draft.name]; delete store[draft.kind][draft.name]; }
      draft = null;
      // Match production: consume the draft/apply request but keep this browser login available for another edit.
      return send(res, 200, { applied: true, target: target, backup: "mock-backup/" + target, message: "applied" });
    }
    if (parts[1] === "apply-code" && method === "POST") {
      if (!validate(entry).ok) return send(res, 400, { message: "Draft has errors." });
      applyCounter++;
      return send(res, 200, { code: "MOCK" + applyCounter + "X", needsConfirmation: entry.origin === "default" || entry.origin === "manual" || (entry.actions || []).some(function (action) { return PRIVILEGED_ACTIONS.indexOf(action.type) >= 0; }), target: draft.file, revision: draft.revision });
    }
  }

  var kind = head === "commands" || head === "triggers" ? head : null;
  if (!kind) return send(res, 404, { message: "Unknown route." });

  if (parts[1] === "files") {
    if (parts.length === 2) {
      if (method === "GET") return send(res, 200, { kind: kind === "commands" ? "command" : "trigger", files: fileRows(kind) });
      if (method !== "POST") return send(res, 405, { message: "method not allowed" });
      if (session.role !== "editor") return send(res, 403, { message: "Read-only session." });
      var newFileName = body.name;
      if (!validYamlFilename(newFileName, true)) return send(res, 400, { message: "Invalid YAML filename; use a basename ending in .yml or .yaml." });
      if (fileRows(kind).some(function (file) { return file.name === newFileName; })) return send(res, 409, { message: "A YAML file with that name already exists." });
      // Match production's persistent provenance registry: keep the entered filename, but mark this source editor-owned.
      fileRegistry[kind][newFileName] = { origin: "editor" };
      return send(res, 201, { changed: true, path: kind + "/" + newFileName, origin: fileRegistry[kind][newFileName].origin, message: "Created YAML file." });
    }
    if (parts.length !== 3) return send(res, 400, { message: "Exactly one YAML filename is required." });
    var oldFileName = parts[2];
    var oldFile = fileRows(kind).filter(function (file) { return file.name === oldFileName; })[0];
    if (!oldFile) return send(res, 404, { message: "YAML file not found." });
    if (method === "GET") return send(res, 200, oldFile);
    if (session.role !== "editor") return send(res, 403, { message: "Read-only session." });
    if (method === "PATCH") {
      if (draft && draft.file === oldFile.path) return send(res, 409, { message: "this file has an open draft; save or discard it before renaming the file" });
      if ((oldFile.origin === "default" || oldFile.origin === "manual") && body.confirmed !== true) {
        return send(res, 409, { confirmationRequired: true, message: "Explicit confirmation is required to rename this source." });
      }
      if (body.fingerprint !== oldFile.fingerprint) return send(res, 409, { message: "The YAML file changed; refresh and try again." });
      var newName = body.name;
      if (!validYamlFilename(newName, true)) return send(res, 400, { message: "Invalid destination filename." });
      if (fileRows(kind).some(function (file) { return file.name === newName; })) return send(res, 409, { message: "A YAML file with that name already exists." });
      delete fileRegistry[kind][oldFileName];
      // Preserve editor ownership when renaming; other sources become manual unless they retain the default name.
      fileRegistry[kind][newName] = { origin: oldFile.origin === "editor" ? "editor" : sourceForName(newName) };
      Object.keys(store[kind]).forEach(function (definitionName) {
        var entry = store[kind][definitionName];
        if (path.basename(entry.file) === oldFileName) {
          entry.file = kind + "/" + newName;
          entry.origin = fileRegistry[kind][newName].origin;
        }
      });
      return send(res, 200, { changed: true, path: kind + "/" + newName, origin: fileRegistry[kind][newName].origin, backup: "mock-backup/" + kind + "/" + oldFileName, message: "Renamed YAML file." });
    }
    if (method === "DELETE") {
      if (draft && draft.file === oldFile.path) return send(res, 409, { message: "this file has an open draft; save or discard it before deleting the file" });
      if ((oldFile.origin === "default" || oldFile.origin === "manual") && body.confirmed !== true) {
        return send(res, 409, { confirmationRequired: true, message: "Explicit confirmation is required to delete this source." });
      }
      if (body.fingerprint !== oldFile.fingerprint) return send(res, 409, { message: "The YAML file changed; refresh and try again." });
      delete fileRegistry[kind][oldFileName];
      Object.keys(store[kind]).forEach(function (definitionName) {
        if (path.basename(store[kind][definitionName].file) === oldFileName) delete store[kind][definitionName];
      });
      return send(res, 200, {
        changed: true, path: oldFile.path, origin: oldFile.origin, backup: "mock-backup/" + oldFile.path,
        defaultRecreated: false,
        message: fileRows(kind).length === 0
          ? "Deleted YAML file. The directory is intentionally empty until another YAML source is created."
          : "Deleted YAML file."
      });
    }
    return send(res, 405, { message: "method not allowed" });
  }

  if (parts.length === 1) {
    if (method === "POST") {
      if (session.role !== "editor") return send(res, 403, { message: "Read-only session." });
      var newName = body.name;
      if (!newName || !/^[A-Za-z0-9_-]+$/.test(newName)) return send(res, 400, { message: "Invalid name (use letters, digits, '_' or '-')." });
      if (newName.length > 64) return send(res, 400, { message: "The name is too long (maximum 64 characters)." });
      if (store[kind][newName]) return send(res, 400, { message: "A definition named '" + newName + "' already exists." });
      if (kind === "triggers" && TRIGGER_EVENTS.indexOf(body.event) < 0) return send(res, 400, { message: "A trigger needs a known starting event." });
      var targetFileName = body.targetFile || "_editor.yml";
      var targetFile = fileRows(kind).filter(function (file) { return file.name === targetFileName; })[0];
      if (body.targetFile && !targetFile) return send(res, 400, { message: "The selected YAML file no longer exists." });
      var targetPath = kind + "/" + targetFileName;
      var targetOrigin = targetFile ? targetFile.origin : "editor";
      if (!targetFile) fileRegistry[kind][targetFileName] = { origin: targetOrigin };
      var created = kind === "triggers"
        ? { type: body.event, enabled: false, origin: targetOrigin, file: targetPath, on: [body.event], actions: [] }
        : { type: body.type || "sequence", enabled: false, origin: targetOrigin, file: targetPath, form: { command: "/" + newName }, actions: [] };
      store[kind][newName] = created;
      touch(kind, newName);
      return send(res, 200, { name: newName, kind: kind === "commands" ? "command" : "trigger", draft: pub(draft), validation: validate(created) });
    }
    return send(res, 200, listFor(kind, url.searchParams.get("query"), url.searchParams.get("types")));
  }

  var name = parts[1];
  var e = store[kind][name];
  if (!e) return send(res, 404, { message: "Definition '" + name + "' not found." });
  if (parts.length === 2) return send(res, 200, detail(kind, name, session.role));

  // M40b: play it for one player
  if (parts[2] === "show") {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    if (session.role !== "editor") return send(res, 403, { message: "Read-only session." });
    return show.show(res, kind, name, e, body, !!(draft && draft.kind === kind && draft.name === name));
  }

  // M30: a dry run (any signed-in session, nothing changes) and clearing one player's counters (the edit permission)
  if (parts[2] === "dryrun" && kind === "triggers") {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    var assumed = body.event ? String(body.event) : "";
    var on = (Array.isArray(e.on) ? e.on : [e.on]).filter(Boolean).map(String);
    var match = !e.enabled ? "FAIL" : !assumed ? "UNDETERMINED" : assumed === "chain" ? "NOT_SIMULATED" : on.indexOf(assumed) >= 0 ? "PASS" : "FAIL";
    var lines = [];
    if (!e.enabled) lines.push(traceLine(0, "FAIL", "preview.dry.triggerDisabled", { name: name }, "trigger '" + name + "' is disabled or not valid"));
    else {
      traceHead(lines, 0, name, e);
      if (match === "PASS") lines.push(traceLine(0, "PASS", "preview.dry.eventMatches", { event: assumed, list: on.join(", ") }, "event: '" + assumed + "' matches on: " + on.join(", ")));
      else if (match === "FAIL") lines.push(traceLine(0, "FAIL", "preview.dry.eventNoMatch", { event: assumed, list: on.join(", ") }, "event: '" + assumed + "' does not match on: " + on.join(", ")));
      else if (match === "UNDETERMINED") lines.push(traceLine(0, "UNDETERMINED", "preview.dry.eventMissing", {}, "event: (not supplied) -> whether this trigger fires is undetermined"));
      else lines.push(traceLine(0, "NOT_SIMULATED", "preview.dry.eventChain", {}, "event: 'chain' is not an event-start -> NOT_SIMULATED"));
      if (match !== "FAIL") traceBody(lines, 0, name, e, match === "PASS", [name], body);
    }
    return send(res, 200, { name: name, fromDraft: !!(draft && draft.kind === kind && draft.name === name), match: match, lines: lines,
      notes: match === "UNDETERMINED" ? [{ message: "no event was supplied, so the root event match is UNDETERMINED and no action is predicted", text: { key: "preview.dry.noteEventMissing", params: {} } }] : [] });
  }
  // M31: a command's dry run, from the line a player types (this mock reads only the command name)
  if (parts[2] === "dryrun" && kind === "commands") {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    var typed = String(body.line || "").trim().replace(/^\/+/, "");
    var label = (typed.split(/\s+/)[0] || name).toLowerCase();
    var who = body.player ? String(body.player) : { key: "preview.dry.cmd.thePlayer", params: {} };
    var whoWords = body.player ? String(body.player) : "the player";
    var cmdLines = [traceLine(0, "INFO", "preview.dry.cmd.header", { name: "/" + name, type: e.type }, "/" + name + " (" + e.type + ")"),
      typed ? traceLine(0, "INFO", "preview.dry.cmd.line", { line: "/" + typed }, "line: /" + typed)
        : traceLine(0, "INFO", "preview.dry.cmd.lineAlone", { line: "/" + name }, "line: (not supplied) -> /" + name + ", typed alone")];
    var own = parted.ways(name, e, typed, body.permissions, body.player ? null : null), aliases = String((e.form && e.form.aliases) || "").toLowerCase().split(/\s*,\s*/);
    if (label !== name.toLowerCase() && aliases.indexOf(label) < 0) {
      cmdLines.push(traceLine(0, "FAIL", "preview.dry.cmd.otherCommand", { label: "/" + label, name: "/" + name }, "/" + label + " is not /" + name + " or one of its aliases"));
      return send(res, 200, { name: name, fromDraft: false, match: "FAIL", lines: cmdLines,
        notes: [{ message: "/" + label + " is another command: dry-run that one instead", text: { key: "preview.dry.cmd.noteOtherCommand", params: { label: "/" + label } } }] });
    }
    cmdLines.push(traceLine(0, "PASS", "preview.dry.cmd.matches", { command: "/" + name }, "matches /" + name));
    cmdLines.push(traceLine(0, "PASS", "preview.dry.cmd.permissionNone", {}, "permission: none needed"));
    if (e.form && e.form.cooldown) cmdLines.push(traceLine(0, "INFO", "preview.dry.cmd.cooldown", { cooldown: e.form.cooldown }, "cooldown: " + e.form.cooldown + " between two runs of the same player (not evaluated: the dry run reads no state)"));
    cmdLines.push(traceLine(0, "INFO", "preview.dry.actions", {}, "actions (would execute):"));
    var done = own.taken ? parted.find(e, own.taken.part) : e;
    if (own.ways.length && !own.taken) return send(res, 200, { name: name, fromDraft: false, match: "FAIL", lines: cmdLines.slice(0, 2), notes: [], ways: own.ways });
    if (Array.isArray(done.actions)) traceSteps(cmdLines, 1, name, done, [name], body);
    else cmdLines.push(traceLine(1, "WOULD_EXECUTE", "preview.dry.cmd.messageSelf", { player: who, text: (e.form && e.form.message) || "" }, "message to " + whoWords));
    return send(res, 200, { name: name, fromDraft: !!(draft && draft.kind === kind && draft.name === name), match: "PASS", lines: cmdLines, notes: [], ways: own.ways });
  }
  if (parts[2] === "reset" && kind === "triggers") {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    if (session.role !== "editor") return send(res, 403, { message: "Read-only session." });
    if (!body.player) return send(res, 400, { message: "choose a player" });
    return send(res, 200, { changed: String(body.player) !== "Nobody", player: String(body.player), trigger: name });
  }

  if (parts[2] === "yaml") {
    var yaml = require(path.join(__dirname, "mock-yaml.js"));
    if (method === "GET") return send(res, 200, yaml.show(kind, name, e, !!(draft && draft.kind === kind && draft.name === name), session.role === "editor"));
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
  }

  // M43d: a short form as a list of actions
  if (parts[2] === "full" && kind === "commands") {
    var turned = require(path.join(__dirname, "mock-yaml.js")).turn(name, e, String(url.searchParams.get("part") || ""));
    if (turned) turned.notes = turned.noteTexts.map(function (one) { return presets.words(one.key, one.params).message; });
    return turned ? send(res, 200, turned) : send(res, 422, presets.words("diag.fullForm.notThis", { name: name }));
  }

  if (session.role !== "editor" && method !== "GET") return send(res, 403, { message: "Read-only session." });

  // M13F F2: mirror the real server's guarded mutation routes: compare-and-set revision, and no implicit Draft switch.
  if (method === "POST" && ["form", "field", "actions", "trigger", "steps", "subcommands", "usages", "yaml"].indexOf(parts[2]) >= 0) {
    var targetDraft = draft && draft.kind === kind && draft.name === name ? draft : null;
    if (body.revision !== undefined && body.revision !== null) {
      if (typeof body.revision !== "number" || Math.floor(body.revision) !== body.revision) return send(res, 400, { message: "'revision' must be a whole number" });
      var currentRevision = targetDraft ? targetDraft.revision : 0;
      if (body.revision !== currentRevision) {
        return send(res, 409, { message: "the draft changed (you saw revision " + body.revision + ", it is now revision " + currentRevision + "); refresh before editing again",
          code: "REVISION_CONFLICT", expectedRevision: body.revision, revision: currentRevision, draft: pub(draft) });
      }
    }
    if (draft && !targetDraft) {
      var heldKind = draft.kind === "commands" ? "command" : "trigger";
      var wantedKind = kind === "commands" ? "command" : "trigger";
      return send(res, 409, { message: "you have unsaved changes to " + heldKind + " '" + draft.name + "'; apply or discard them before opening " + wantedKind + " '" + name + "'",
        code: "DRAFT_SWITCH_REQUIRED", current: { kind: heldKind, name: draft.name }, requested: { kind: wantedKind, name: name } });
    }
  }

  // M40d: a definition typed anew as YAML
  if (parts[2] === "yaml") {
    var before = yaml.show(kind, name, e, false, true);
    if (body.stamp && body.stamp !== before.stamp) return send(res, 409, Object.assign(presets.words("diag.yamlEdit.changed", {}), { code: "SOURCE_CHANGED" }));
    var typedAnew = yaml.read(kind, name, body.yaml);
    if (typedAnew.key) return send(res, 422, Object.assign(presets.words(typedAnew.key, typedAnew.params), { line: typedAnew.line }));
    var entry = (kind === "commands" ? exampleCommand : exampleTrigger)(typedAnew.value);
    if (body.yaml !== before.yaml) {
      ["file", "origin"].forEach(function (key) { entry[key] = e[key]; });
      Object.keys(e).forEach(function (key) { delete e[key]; });
      Object.assign(e, entry);
      e.typed = { text: body.yaml, means: yaml.show(kind, name, e, false, true).yaml };
      touch(kind, name);
    }
    return send(res, 200, { draft: pub(draft), validation: validate(e) });
  }

  if (parts[2] === "enabled") {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    if (typeof body.enabled !== "boolean") return send(res, 400, { message: "'enabled' must be a boolean" });
    if (draft && draft.file === e.file) {
      return send(res, 400, { message: "this file has a draft with unsaved changes; save or discard it, then switch the definition on or off" });
    }
    var previousEnabled = e.enabled;
    var changed = previousEnabled !== body.enabled;
    // Like EditorService: console/backend actions are never switched from the browser, on or off. The change becomes
    // the draft and the answer carries its one-time apply code.
    // DraftInspector's rule: console_command, kick, transfer, a player_command on the backend, a required resource pack.
    var privilegedToggle = e.type === "console_command" || (e.actions || []).some(function (action) {
      var f = action.fields || {};
      return ["console_command", "kick", "transfer"].indexOf(action.type) >= 0
        || (action.type === "player_command" && String(f["runs-on"] || "backend").toLowerCase() === "backend")
        || (action.type === "resource_pack" && f.required !== undefined && String(f.required).toLowerCase() !== "false");
    });
    if (changed && privilegedToggle) {
      if (draft && !(draft.kind === kind && draft.name === name)) {
        return send(res, 409, { message: "you have unsaved changes to '" + draft.name + "'; apply or discard them before opening '" + name + "'",
          code: "DRAFT_SWITCH_REQUIRED", current: { kind: draft.kind === "commands" ? "command" : "trigger", name: draft.name }, requested: { kind: kind === "commands" ? "command" : "trigger", name: name } });
      }
      touch(kind, name, previousEnabled);
      // The store keeps the live value: a discarded draft must not leave the definition switched.
      var toggleCode = giveCode(draft, e.file);
      return send(res, 200, {
        applied: false, needsConfirmation: true, enabled: body.enabled, code: toggleCode, target: e.file, revision: draft.revision, draft: pub(draft),
        message: "this draft contains a privileged console/backend action; confirm it in the console or chat: /velocityconduit weditor apply " + toggleCode + " confirm",
        text: { key: "diag.webServer.privilegedConfirm", params: { command: "/velocityconduit weditor apply " + toggleCode + " confirm" } }
      });
    }
    if (changed) {
      e.enabled = body.enabled;
      var toggleValidation = validate(e);
      if (!toggleValidation.ok) {
        e.enabled = previousEnabled;
        return send(res, 422, { message: "The enabled state was not changed because validation failed.", validation: toggleValidation });
      }
    }
    return send(res, 200, {
      enabled: e.enabled, changed: changed,
      backup: changed ? "mock-backup/" + e.file : null,
      message: changed ? ((e.enabled ? "Enabled " : "Disabled ") + kind.slice(0, -1) + " '" + name + "' immediately.") :
        ((e.enabled ? "Already enabled: " : "Already disabled: ") + name + ".")
    });
  }

  // M34d: rename or delete one definition: a draft, like every edit; the apply route carries it out
  if (parts[2] === "rename" || parts[2] === "delete") {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    if (session.role !== "editor") return send(res, 403, { message: "Read-only session." });
    var isRename = parts[2] === "rename";
    var newName = isRename ? String(body.to || "").trim() : null;
    if (isRename && !newName) return send(res, 400, { message: "the new name is required" });
    if (isRename && !/^[A-Za-z0-9_-]+$/.test(newName)) return send(res, 400, { message: "'" + newName + "' is not a valid name: use letters, digits, _ and -" });
    if (isRename && store[kind][newName]) return send(res, 400, { message: kind.slice(0, -1) + " '" + newName + "' already exists" });
    touch(kind, name, e.enabled);
    draft.op = isRename ? { rename: newName } : { remove: true };
    return send(res, 200, { draft: pub(draft), validation: validate(e), kind: kind.slice(0, -1), name: name, op: parts[2], to: newName });
  }

  if (parts[2] === "actions") {
    var slot = method === "GET" ? url.searchParams.get("slot") : body.slot;
    var whole = slot;
    if (slot) slot = slot.split(".")[0];
    if (slot && SLOT_KEYS.indexOf(slot) < 0) {
      return send(res, method === "GET" ? 404 : 400, { message: "a " + kind.slice(0, -1) + " has no action list '" + slot + "'" });
    }
    var held = kind === "commands" ? parted.find(e, (method === "GET" ? url.searchParams.get("part") : body.part) || "") : e;
    if (!held) return send(res, method === "GET" ? 404 : 400, { message: "that part of the command is no longer there" });
    if (method === "POST" && !held.actions) held.actions = [];
    var list = branches.find(listOf(held, slot), whole);
    if (!list) return send(res, 400, { message: "that place is no longer there" });
    if (method === "GET") return send(res, 200, { actions: alist(held, slot) });
    var b = body, i = b.index;
    var built = null;
    if ((b.op === "add" || b.op === "copy") && list.length >= MAX_ACTIONS) return send(res, 400, { message: "this action list has " + (list.length + 1) + " actions, more than the limit of " + MAX_ACTIONS,
      text: { key: "diag.actionParser.tooManyActions", params: { count: list.length + 1, max: MAX_ACTIONS } } });
    if (b.op === "add" || (b.op === "edit" && list[i])) {
      var builtType = b.type || (list[i] && list[i].type);
      var specs = SCHEMAS[builtType];
      if (!specs) return send(res, 400, { message: "'" + builtType + "' is not a valid action type here" });
      var allowedKeys = specs.map(function (spec) { return spec.key; });
      var unknownKey = Object.keys(b.fields || {}).filter(function (key) { return allowedKeys.indexOf(key) < 0; })[0];
      if (unknownKey) return send(res, 400, { message: "field '" + unknownKey + "' is not valid for a " + builtType + " action" });
      var kept = {};
      if (b.op === "edit") Object.keys(list[i].fields).forEach(function (key) { if (allowedKeys.indexOf(key) >= 0) kept[key] = list[i].fields[key]; });
      built = Object.assign(act(builtType, applyFields(kept, branches.plain(specs), branches.texts(builtType, b.fields)), b.op === "edit" ? list[i].foreign : []), branches.built(builtType, b.fields, b.op === "edit" ? list[i] : null));
      var missing = missingRequired(builtType, built.fields);
      if (missing.length) return send(res, 400, { message: "Required field(s) must not be blank: " + missing.join(", ") + "." });
    }
    if (b.op === "add") list.push(built);
    else if (b.op === "copy" && list[i]) list.splice(i + 1, 0, JSON.parse(JSON.stringify(list[i])));
    else if (b.op === "remove" && list[i]) list.splice(i, 1);
    else if (b.op === "move" && list[i] && list[i + b.delta]) { var t = list[i]; list[i] = list[i + b.delta]; list[i + b.delta] = t; }
    else if (b.op === "edit" && list[i]) list[i] = built;
    else if (b.op === "branch" && list[i]) { var wrong = branches.change(list[i], b); if (wrong) return send(res, 400, { message: wrong }); }
    else if (b.op === "replace" && Array.isArray(b.list) && b.list.length && i >= 0 && i + b.count <= list.length) { // M41: actions that belong together, in one edit
      var strange = b.list.filter(function (one) { return !SCHEMAS[one.type]; })[0], silent = b.list.filter(function (one) { return SCHEMAS[one.type] && (missingRequired(one.type, one.fields).length || (one.type === "animation" && isBlank(one.fields.text) && isBlank(one.fields.frames))); })[0];
      if (strange) return send(res, 400, { message: "'" + strange.type + "' is not a valid action type here" });
      if (silent) return send(res, 400, { message: "an animation needs a 'text' that moves, or 'frames' drawn by hand", text: { key: "diag.animation.needsText", params: {} } });
      list.splice.apply(list, [i, b.count].concat(b.list.map(function (one) { // what the editor does not know of stays with the entry it came from
        return act(one.type, applyFields({}, SCHEMAS[one.type], one.fields), one.was >= i && one.was < i + b.count ? list[one.was].foreign : []);
      })));
    }
    else return send(res, 400, { message: "Invalid operation '" + b.op + "'." });
    touch(kind, name);
    return send(res, 200, { draft: pub(draft), validation: validate(e), actions: alist(held, slot), parts: kind === "commands" ? parted.view(name, e, true) : undefined });
  }

  // M13F F4.2/F4.3: the console step list and the one-level subcommand builder, in the shape the real routes answer.
  if (kind === "commands" && parts[2] === "steps") {
    if (e.type !== "console_command") return send(res, 404, { message: "'" + name + "' is not a console_command, so it has no steps" });
    var stepsView = function () {
      return { canEdit: session.role === "editor", steps: e.steps, maxSteps: 1000, fieldKeys: ["executes-on", "runs-on", "command"], executesOn: ["console", "player"], runsOn: ["velocity", "backend"] };
    };
    if (method === "GET") return send(res, 200, { draft: pub(draft), steps: stepsView() });
    var sb = body;
    var at = e.steps.findIndex(function (step) { return step.key === sb.key; });
    if (sb.op === "add" || sb.op === "edit") {
      var f = Object.assign({}, sb.op === "edit" && at >= 0 ? e.steps[at].fields : {}, sb.fields || {});
      var bad = ["executes-on", "runs-on", "command"].filter(function (k) { return isBlank(f[k]); });
      if (bad.length) return send(res, 400, { message: "required field '" + bad[0] + "' must not be blank for a to-run step" });
      if (f["executes-on"] === "console" && f["runs-on"] === "backend") return send(res, 400, { message: "console commands may only run on the proxy; set runs-on to \"velocity\"" });
    }
    if (sb.op === "add") {
      var highest = e.steps.reduce(function (max, step) { return /^\d+$/.test(step.key) ? Math.max(max, Number(step.key)) : max; }, 0);
      e.steps.push({ key: String(highest + 1), fields: sb.fields, foreign: [] });
    } else if (at < 0) {
      return send(res, 400, { message: "no step '" + sb.key + "' in to-run" });
    } else if (sb.op === "edit") e.steps[at].fields = Object.assign({}, e.steps[at].fields, sb.fields);
    else if (sb.op === "remove") e.steps.splice(at, 1);
    else if (sb.op === "copy") {
      var highestCopy = e.steps.reduce(function (max, step) { return /^\d+$/.test(step.key) ? Math.max(max, Number(step.key)) : max; }, 0);
      e.steps.splice(at + 1, 0, JSON.parse(JSON.stringify(Object.assign({}, e.steps[at], { key: String(highestCopy + 1) }))));
    } else if (sb.op === "move" && e.steps[at + sb.delta]) { var st = e.steps[at]; e.steps[at] = e.steps[at + sb.delta]; e.steps[at + sb.delta] = st; }
    else return send(res, 400, { message: "unknown op '" + sb.op + "'" });
    touch(kind, name);
    return send(res, 200, { draft: pub(draft), validation: validate(e), steps: stepsView() });
  }

  if (kind === "commands" && (parts[2] === "subcommands" || parts[2] === "usages")) {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    try { parted[parts[2]](e, body); } catch (refusal) { if (!refusal.status) throw refusal; return send(res, refusal.status, { message: refusal.message }); }
    touch(kind, name);
    return send(res, 200, { draft: pub(draft), validation: validate(e), parts: parted.view(name, e, true) });
  }

  if (kind === "triggers" && parts[2] === "trigger") {
    if (method !== "POST") return send(res, 405, { message: "method not allowed" });
    if (body.op === "settings") {
      if (!Array.isArray(body.events) || !body.events.length) return send(res, 400, { message: "A trigger needs at least one event." });
      e.on = body.events;
      e.type = e.on.join(", ");
      if (body.scope && e.on.indexOf("interval") >= 0) e.scope = body.scope; else delete e.scope;
    } else if (body.op === "field") {
      var key = body.field;
      var editable = ["scope", "from", "to", "once", "max_times", "cooldown", "while-running", "every", "start", "at",
        "days", "timezone", "conditions", "proxy_conditions", "then", "on_failure", "on_error", "commands", "cancel", "arguments"];
      if (editable.indexOf(key) < 0) return send(res, 400, { message: "Unknown trigger field '" + key + "'." });
      if (body.clear === true) delete e[key];
      else {
        if (key === "every" && (typeof body.value !== "string" || !/^\d+(?:ms|s|m|h|d)$/.test(body.value))) {
          return send(res, 400, { message: "Enter an interval such as 10m." });
        }
        e[key] = body.value;
      }
    } else return send(res, 400, { message: "Unknown trigger settings op." });
    touch(kind, name);
    return send(res, 200, { draft: pub(draft), validation: validate(e), trigger: triggerForm(name, e) });
  }

  // M43c: what stands below a command, and the form of one part of it
  if (kind === "commands" && parts[2] === "parts") return send(res, 200, { parts: parted.view(name, e, session.role === "editor") });
  if (kind === "commands" && (parts[2] === "form" || parts[2] === "field")) {
    var partOf = (method === "GET" ? url.searchParams.get("part") : body.part) || "", whole = e, usage = partOf.indexOf("#") >= 0;
    e = parted.find(e, partOf);
    if (!e) return send(res, 400, { message: "that part of the command is no longer there" });
    if (method === "GET") return send(res, 200, { form: commandForm(name, e, session.role === "editor", usage) });
    // CommandForms.apply, set and clear: a type switch keeps every field; only the ones sent change
    var sent = parts[2] === "form" ? Object.assign({}, body.fields) : {};
    var nextType = parts[2] === "form" ? body.type || e.type : e.type;
    if (parts[2] === "field" && body.clear !== true) sent[body.field] = body.value;
    var formSpecs = commandFields(nextType).concat(usage ? { key: "arguments", kind: "string" } : []);
    if (FORM_TYPES.indexOf(nextType) < 0) return send(res, 400, { message: "'" + nextType + "' is not a known command type" });
    var refused = Object.keys(sent).filter(function (key) { return !formSpecs.some(function (spec) { return spec.key === key; }); })[0];
    if (refused) return send(res, 400, { message: "Field '" + refused + "' is not valid for type " + nextType + "." });
    e.type = nextType;
    if (nextType === "sequence" && !e.actions) e.actions = [];
    if (parts[2] === "field" && body.clear === true) { if (body.field === "actions" || body.field === "conditions") delete e[body.field]; else if (SLOT_KEYS.indexOf(body.field) >= 0) delete (e.handlers || {})[body.field]; else delete parted.formOf(e)[body.field]; }
    if (sent.conditions !== undefined) { e.conditions = sent.conditions && sent.conditions.length ? sent.conditions : undefined; delete sent.conditions; }
    if (sent.enabled !== undefined) { e.enabled = String(sent.enabled) !== "false"; delete sent.enabled; }
    applyFields(parted.formOf(e), formSpecs, sent);
    touch(kind, name);
    return send(res, 200, { draft: pub(draft), validation: validate(whole), form: commandForm(name, e, session.role === "editor", usage), parts: parted.view(name, whole, true) });
  }
  return send(res, 404, { message: "Unknown route." });
}

// config.yaml, editor.look: what WebServer writes on the body of the page. /__mock/look?grow=0&sliding=false&warning=%23f0f sets it.
var look = { colors: { normal: "auto", warning: "auto", critical: "auto" }, grow: 2500, animations: true, sliding: true };

http.createServer(function (req, res) {
  var url = new URL(req.url, "http://localhost");
  var p = url.pathname;

  if (p === "/__mock/confirm-import") {
    // A test hook standing in for the operator running "weditor import <code> confirm" in the console.
    if (importPlan) {
      var fromPreset = !!importPlan.made;
      importConfirmed = applyImportPlan();
      if (fromPreset) importConfirmed.words = presets.words("diag.import.applied", { created: importConfirmed.created.length, replaced: 0 });
    }
    return send(res, 200, "confirmed\n");
  }
  if (p === "/__mock/restore-draft") {
    // A test hook standing in for a proxy restart with editor.drafts.journal on: a draft is there that the page did not make.
    touch("commands", "broadcast");
    draft.revision = 3;
    draft.restored = true;
    return send(res, 200, "restored\n");
  }
  if (p === "/__mock/short-code") {
    // A test hook standing in for the operator running "weditor code" in the console.
    mockShort = "K7M2QX9R";
    mockShortFailures = 0;
    return send(res, 200, mockShort + "\n");
  }
  if (/^\/__mock\/console-(apply|fail|late)$/.test(p) || p === "/__mock/draft-late") {
    // Test hooks standing in for the operator running "weditor apply <code> confirm" in the console (console-apply), for a
    // save that fails there, for a code that runs out unused, and for drafts that run out after ten quiet minutes.
    Object.keys(applyCodes).forEach(function (code) {
      var given = applyCodes[code];
      if (!pendingFor(drafts[given.kind]) || given.ended || p === "/__mock/draft-late") return;
      given.ended = p === "/__mock/console-apply" ? "applied" : p === "/__mock/console-fail" ? "failed" : "expired";
      if (given.ended === "applied") drafts[given.kind] = null;
    });
    if (p === "/__mock/draft-late") drafts = { commands: null, triggers: null };
    draft = drafts[draftKind];
    return send(res, 200, "done\n");
  }
  if (p.indexOf("/__mock/presets/") === 0) {
    var hook = p.slice("/__mock/presets/".length);
    return presets.hook(hook) ? send(res, 200, "mock presets: " + hook + "\n") : send(res, 404, "use own, broken or reset\n");
  }
  if (p.indexOf("/__mock/show/") === 0) return send(res, 200, show.hook(p.slice("/__mock/show/".length).split("/")));
  if (p.indexOf("/__mock/overview/") === 0) {
    var happened = p.slice("/__mock/overview/".length);
    return overview.hook(happened) ? send(res, 200, "mock overview: " + happened + "\n") : send(res, 404, "see mock-overview.js\n");
  }
  if (p === "/__mock/look") {
    url.searchParams.forEach(function (value, key) {
      if (look.colors[key]) look.colors[key] = value;
      else if (key === "grow") look.grow = +value;
      else if (key === "animations" || key === "sliding") look[key] = value !== "false";
    });
    return send(res, 200, JSON.stringify(look) + "\n");
  }
  if (p.indexOf("/__mock/mode/") === 0) {
    MODE = p.slice("/__mock/mode/".length);
    return send(res, 200, "mock mode: " + MODE + "\n");
  }
  if (p === "/dev-login") {
    var s = newSession(res, url.searchParams.get("role") === "viewer" ? "viewer" : "editor");
    res.writeHead(302, Object.assign({ Location: "/" }, s.headers));
    return res.end();
  }
  if (/^\/i18n\//.test(p)) {
    var payload = languagePayload(p);
    if (payload === null) return send(res, 404, "not found");
    res.writeHead(200, { "Content-Type": "application/json; charset=utf-8", "Cache-Control": "no-cache, must-revalidate" });
    return res.end(payload);
  }
  // M36a: the design mockup, from tools/design/m36 (development only; the plugin serves no such path)
  var design = /^\/design\/m36\/(index\.html|m36\.css|m36\.js)$/.exec(p === "/design/m36/" ? "/design/m36/index.html" : p);
  if (design) {
    return fs.readFile(path.join(__dirname, "..", "..", "..", "..", "tools", "design", "m36", design[1]), function (err, data) {
      if (err) return send(res, 404, "not found");
      res.writeHead(200, { "Content-Type": TYPES[path.extname(design[1])] || "text/plain", "Cache-Control": "no-cache",
        "Content-Security-Policy": "default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' data:; base-uri 'none'; frame-ancestors 'none'" });
      res.end(data);
    });
  }
  // M22: the page script files, the same names WebServer serves
  if (/^\/js\/[a-z][a-z0-9-]{0,40}\.js$/.test(p)) STATIC[p] = p.slice(1);
  var localized = localizedFile(p);
  if (STATIC[p] || localized) {
    var file = localized || path.join(__dirname, STATIC[p]);
    if (MODE === "nowiki" && p.indexOf("/wiki/") === 0) return send(res, 404, "not found");
    // like StyleSheet.java: the files that style.css lists go out as one
    var readAsset = p !== "/style.css" ? fs.readFile : function (name, done) { var sheet = null; try { sheet = styleSheet(__dirname); } catch (e) { return done(e); } done(null, sheet); };
    return readAsset(file, function (err, data) {
      if (err) return send(res, 404, localized ? "not found" : "missing " + STATIC[p]);
      if (STATIC[p] === "index.html") data = Buffer.from(String(data).replace("<body>", '<body data-look="' + JSON.stringify(look).replace(/&/g, "&amp;").replace(/"/g, "&quot;") + '">'));
      var etag = '"' + crypto.createHash("sha256").update(data).digest("hex") + '"';
      var headers = {
        "Content-Type": TYPES[path.extname(file)] || "text/plain",
        // The same policy WebServer sends, so the page is tried under it here: an inline style attribute or script that the
        // real server would refuse shows up as a console error in the browser acceptance run.
        "Content-Security-Policy": "default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; img-src 'self' data:; base-uri 'none'; form-action 'none'; frame-ancestors 'none'",
        "Cache-Control": "no-cache, must-revalidate",
        "Pragma": "no-cache",
        "Expires": "0",
        "ETag": etag
      };
      if (matchesIfNoneMatch(req.headers["if-none-match"], etag)) {
        res.writeHead(304, headers);
        return res.end();
      }
      res.writeHead(200, headers);
      res.end(data);
    });
  }
  if (p.indexOf("/api/") !== 0) return send(res, 404, "not found");

  readBody(req, function handle(body, raw, bytes) {
    var go = function () {
      if (MODE === "offline") return req.socket.destroy();
      if (MODE === "html") return send(res, 502, "<html><body>Bad Gateway</body></html>", { "Content-Type": "text/html" });
      if (MODE === "error" && p !== "/api/session/redeem") return send(res, 500, { message: "Mock internal error" });

      if (p === "/api/session/redeem" && req.method === "POST") {
        // "dev" is the documented token; the longer one lets tests exercise the paste-a-link path (tokens are >= 8 characters).
        if (typeof body.shortCode === "string") {
          // M15d.6: a stand-in for WebSessions.redeemShort: single use, five wrong guesses burn the code.
          if (!mockShort) return send(res, 401, { message: "invalid or expired pairing link" });
          if (body.shortCode !== mockShort) {
            mockShortFailures++;
            if (mockShortFailures >= 5) mockShort = null;
            return send(res, 401, { message: "invalid or expired pairing link" });
          }
          mockShort = null;
          var cs = newSession(res, "editor");
          return send(res, 200, { csrfToken: sessions[cs.sid].csrf }, cs.headers);
        }
        if (body.pairingToken !== "dev" && body.pairingToken !== "dev-pairing-token") return send(res, 401, { message: "invalid pairing token" });
        var ns = newSession(res, "editor");
        return send(res, 200, { csrfToken: sessions[ns.sid].csrf }, ns.headers);
      }
      if (p === "/api/help" && req.method === "GET") {
        // The Wiki's "Step-by-step workflows" page: the body WebServer.handleHelp sends, exported by M17ReferenceCheck.
        return send(res, 200, GUIDE);
      }
      var sid = cookieSid(req);
      var session = sid && sessions[sid];
      if (MODE === "expire" || MODE === "noauth") { if (sid) delete sessions[sid]; session = null; }
      if (!session) return send(res, 401, { message: "not signed in" });

      if (req.method !== "GET" && req.headers["x-csrf-token"] !== session.csrf) return send(res, 403, { message: "bad CSRF token" });
      if (p === "/api/upload" && req.method === "POST") return mockUpload(res, url, sid, bytes);
      if (req.headers["x-vc-upload"] && req.method !== "GET") {
        var sent = uploads[sid];
        delete uploads[sid];
        if (!sent || sent.id !== req.headers["x-vc-upload"] || sent.data.length !== sent.size) return send(res, 409, presets.words("diag.web.uploadIncomplete"));
        delete req.headers["x-vc-upload"];
        return readText(sent.data, handle);
      }
      draftKind = /^\/api\/triggers(\/|$)/.test(p) ? "triggers" : /^\/api\/commands(\/|$)/.test(p) ? "commands"
        : (req.headers["x-vc-kind"] === "triggers" ? "triggers" : "commands");
      draft = drafts[draftKind];
      var aimed = /^\/api\/(commands|triggers)\/([^/]+)/.exec(p), aimedAt = aimed && decodeURIComponent(aimed[2]);
      if (aimed && req.method !== "GET" && !draft && Object.prototype.hasOwnProperty.call(store[draftKind], aimedAt)) bases[draftKind] = { name: aimedAt, json: JSON.stringify(store[draftKind][aimedAt]) };
      if (p === "/api/session") {
        return send(res, 200, { actor: { console: false, id: "069f3c1a-0000-0000-0000-000000000000" }, csrfToken: session.csrf,
          // a set on the server, so in no order the page may count on
          permissions: session.role === "editor" ? ["velocityconduit.editor.edit", "velocityconduit.editor"] : ["velocityconduit.editor"], draft: pub(draft), drafts: { commands: pub(drafts.commands), triggers: pub(drafts.triggers) }, triggerEvents: TRIGGER_EVENTS,
          timing: sessionTiming(session), connection: { via: "local", address: "http://localhost:" + PORT } });
      }
      if (p === "/api/session/extend" && req.method === "POST") {
        // A stand-in for WebServer.handleExtend: +15 minutes, never more than an hour in total, nothing at the sign-in cap.
        var beforeExtra = Math.max(0, session.extraMs || 0);
        var baseTtl = MODE === "warn" ? 125000 : MODE === "short" ? 20000 : 600000;
        session.extraMs = MODE === "limit" ? beforeExtra : Math.min(beforeExtra + 900000, 3600000 - baseTtl);
        return send(res, 200, { timing: sessionTiming(session), addedMs: Math.max(0, session.extraMs - beforeExtra), csrfToken: session.csrf });
      }
      if ((p === "/api/export" || p === "/api/export/plan") && req.method === "GET") return mockExport(res, url, p === "/api/export/plan");
      if (p.indexOf("/api/import/") === 0 && session) return mockImport(req, res, url, p, body, raw, session);
      if (p === "/api/presets" || p.indexOf("/api/presets/") === 0) return presets.handle(req, res, url, p, body, session);
      if (p === "/api/backups" && req.method === "GET") {
        // Stand-in for WebServer.handleBackupGroups so the Backups tab can be previewed: two files, one with history.
        var bkind = url.searchParams.get("kind") === "triggers" ? "triggers" : "commands";
        var bnow = Date.now();
        return send(res, 200, { kind: bkind, page: 1, pageSize: 20, pages: 1, total: 2, groups: [
          { kind: bkind, targetName: "default.yaml", targetPath: bkind + "/default.yaml", targetExists: true, count: 3, newest: bnow - 3600000 },
          { kind: bkind, targetName: "old.yml", targetPath: bkind + "/old.yml", targetExists: false, count: 1, newest: bnow - 86400000 }
        ] });
      }
      // M24: one file's version history, so the Backups timeline can be drawn and checked (default.yaml: three
      // versions, the second pinned; old.yml: one version whose file is gone and that cannot be restored)
      var historyMatch = req.method === "GET" && /^\/api\/backups\/(commands|triggers)\/([^/]+)$/.exec(p);
      if (historyMatch) {
        var hkind = historyMatch[1], hname = decodeURIComponent(historyMatch[2]), hnow = Date.now();
        var hexists = hname === "default.yaml";
        var hbackups = hexists ? [
          { id: "a1b2c3d4e5f60718", timestamp: hnow - 3600000, sizeBytes: 2150, restorable: true, protectedSnapshot: false, targetExists: true },
          { id: "b2c3d4e5f6071829", timestamp: hnow - 86400000 - 3600000, sizeBytes: 2101, restorable: true, protectedSnapshot: true, targetExists: true },
          { id: "c3d4e5f60718293a", timestamp: hnow - 2 * 86400000, sizeBytes: 1984, restorable: true, protectedSnapshot: false, targetExists: true }
        ] : [
          { id: "d4e5f60718293a4b", timestamp: hnow - 86400000, sizeBytes: 512, restorable: false, protectedSnapshot: false, targetExists: false, unavailableReason: "The file no longer exists." }
        ];
        return send(res, 200, { kind: hkind, targetName: hname, targetPath: hkind + "/" + hname, page: 1, pageSize: 20, pages: 1, total: hbackups.length, backups: hbackups });
      }
      if ((p === "/api/overview" || p === "/api/overview/live") && req.method === "GET") return overview.handle(res, p, url.searchParams);
      if (p === "/api/about" && req.method === "GET") {
        var version = pluginVersion();
        return send(res, 200, { name: "VelocityConduit", version: version, prerelease: version.indexOf("-") >= 0, url: "https://github.com/AnyaChann/VelocityConduit",
          authors: ["BachCter"], proxy: { name: "Velocity", version: "3.4.0-SNAPSHOT (git-mock)" }, java: { version: "21.0.5", vendor: "Eclipse Adoptium" } });
      }
      if (p === "/api/reference" && req.method === "GET") {
        // M17c: the real catalogue, exported by M17ReferenceCheck into tools/check/fixtures, not a hand-written copy.
        var catalogue = path.join(__dirname, "..", "..", "..", "..", "tools", "check", "fixtures", "reference-catalog.json");
        if (!fs.existsSync(catalogue)) return send(res, 404, { message: "Mock: run M17ReferenceCheck to export the reference catalogue" });
        // M32c: plus one plugin's vocabulary, as the live catalogue lists it (the fixture holds the built-ins only)
        var reference = JSON.parse(fs.readFileSync(catalogue, "utf8"));
        reference.events.push(mockAddonNeeds({ id: "quests_plus_quest_done", label: "A quest is finished", description: "When a player hands in a quest. %quests_plus_quest% is the quest's id.",
          group: "Other", source: "QuestsPlus", note: "", context: "player", settings: ["once", "max_times", "cooldown", "conditions", "then", "on_failure", "on_error"],
          provides: ["quests_plus_quest", "quests_plus_reward"], example: "quest-done:\n  on: quests_plus_quest_done\n  actions:\n    - type: title\n      title: \"<gold>%quests_plus_quest% done!\"" }));
        reference.conditions.leaves.push(mockAddonNeeds({ id: "quests_plus_has_quest", scope: "player", label: "has the quest", negLabel: "does not have the quest",
          help: "a quest the player has started (one id or a list)", kind: "text_or_list", default: "", options: [], example: "conditions:\n  - quests_plus_has_quest: dragon" }));
        reference.placeholders.push(mockAddonNeeds({ id: "quests_plus_level", token: "%quests_plus_level%", scope: "player", description: "the player's quest level",
          parameterised: false, example: "message: \"Level %quests_plus_level%\"" }));
        return send(res, 200, reference);
      }
      if (p === "/api/configs" && req.method === "GET") {
        // A small stand-in for WebServer.handleConfigs: enough for the Configs tab to draw and be edited in a browser test.
        var cfg = { "state.prune-after": "off", "chain.max-depth": 100, "chain.max-runs": 100, "chain.retries": 2, "chain.retry-delay": "1s", "editor.backups.max-per-file": 10, "language.default": "en", "language.follow-client": true,
          "editor.look.colors.normal": look.colors.normal, "editor.look.colors.warning": look.colors.warning, "editor.look.colors.critical": look.colors.critical,
          "editor.look.grow-time": look.grow / 1000 + "s", "editor.look.animations": look.animations, "editor.look.sliding": look.sliding };
        var standard = Object.assign({}, cfg, { "editor.look.colors.normal": "auto", "editor.look.colors.warning": "auto", "editor.look.colors.critical": "auto", "editor.look.grow-time": "2.5s", "editor.look.animations": true, "editor.look.sliding": true });
        var all = {}; Object.keys(cfg).forEach(function (k) { all[k] = true; });
        return send(res, 200, { fingerprint: "mock-config", languages: [{ code: "en", name: "English" }, { code: "vi", name: "Tiếng Việt" }], canEdit: !!session && session.role === "editor" && !draft, canEditPermission: !!session && session.role === "editor", hasDefinitionDraft: !!draft, hasErrors: false, diagnostics: [],
          look: look, fields: cfg, defaults: standard, effective: cfg, explicit: all, editable: all, draft: null, web: {},
          integrations: [
            { id: "proxy", name: "Velocity", kind: "proxy", state: "active", version: "3.4.0", reason: "", errors: 0, provides: ["%proxy_server_count%", "%proxy_server_online:…%"], dependents: 0, dependentNames: [] },
            { id: MOCK_ADDON.id, name: MOCK_ADDON.name, kind: "addon", state: MOCK_ADDON.state, version: "1.2.0", reason: "Switched off in config.yaml", errors: 0,
              provides: ["on: quests_plus_quest_done", "quests_plus_has_quest", "%quests_plus_level%"], dependents: 0, dependentNames: [] },
            { id: "veloauth", name: "VeloAuth", kind: "plugin", state: "absent", version: "", reason: "Not installed; veloauth_auth_success triggers will not run", errors: 0, provides: ["on: veloauth_auth_success", "auth_method"], dependents: 1, dependentNames: ["welcome-login"] }
          ] });
      }
      if (p === "/api/session/logout") { delete sessions[sid]; return send(res, 200, {}); }
      if (p === "/api/show" && req.method === "GET") return session.role === "editor" ? show.who(res) : send(res, 403, { message: "Read-only session." });
      if (p === "/api/show/stop" && req.method === "POST") return show.stop(res, body);
      if (p === "/api/show/try" && req.method === "POST") return session.role === "editor" ? show.tryOut(res, body) : send(res, 403, { message: "Read-only session." });
      if (p === "/api/history" && req.method === "GET") return mockHistory(res, url.searchParams.get("trigger"), url.searchParams.get("player"));
      // whether a server can run commands for the proxy: the lobby can, the others have not got the plugin
      if (p === "/api/live/server") return send(res, 200, url.searchParams.get("name") === "lobby" ? { state: "RAN", message: "it answers" } : { state: "NO_SERVER", message: "it does not answer" });
      if (p === "/api/live") return send(res, 200, { available: true, servers: LIVE_SERVERS, players: Object.keys(LIVE_PLAYERS).sort(function (a, b) { return a.toLowerCase() < b.toLowerCase() ? -1 : 1; }), onlinePlayers: Object.keys(LIVE_PLAYERS).length });
      if (p === "/api/conditions/test" && req.method === "POST") return mockConditionTest(res, body);
      api(req, res, url, session, body);
    };
    MODE === "slow" ? setTimeout(go, 1800) : go();
  });
}).listen(PORT, function () {
  console.log("mock server on http://localhost:" + PORT + "/dev-login   (viewer: ?role=viewer, pair token: #pair=dev)");
  console.log("fault modes: /__mock/mode/<ok|slow|error|empty|bad|html|offline|expire|noauth|nowiki|noprivilege>");
});
