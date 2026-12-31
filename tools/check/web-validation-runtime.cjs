"use strict";

// M11-F1 runtime check (not a static string scan): loads the real page script (src/main/resources/web/js/*.js, in index.html order)
// into a jsdom document and drives the editor's validation and confirmation UI as a browser would.
//
// Runtime coverage includes:
//   - per-field validation marking/clearing, deterministic target resolution, rerender cleanup and action targeting;
//   - the sensitive-apply modal's warning text, focus management, Cancel/Continue, Escape and backdrop dismissal;
//   - console-apply status reconciliation, preserving the browser session while clearing only the completed draft state.
// jsdom is optional so Java-only check runs can still pass without this dependency.
//
// jsdom is an OPTIONAL tool: this repo is Java/Maven only. When node or jsdom is unavailable the harness
// prints a SKIP line and exits 0 so tools/check/run.sh never fails its Java-only path. No new dependency is
// added by this file. Provide jsdom via NODE_PATH, JSDOM_MODULE=<path to jsdom package> or node_modules/jsdom.

var fs = require("fs");
var path = require("path");

var root = path.resolve(__dirname, "..", "..");
// M22: the page script is split into web/js/*.js; index.html lists them in load order, and this reads them in that order
var webDir = path.join(root, "src", "main", "resources", "web");
var indexHtml = path.join(webDir, "index.html");

function skip(reason) {
  console.log("SKIP web validation runtime check: " + reason);
  process.exit(0);
}

function resolveJsdom() {
  var candidates = [];
  if (process.env.JSDOM_MODULE) candidates.push(process.env.JSDOM_MODULE);
  (process.env.NODE_PATH || "").split(path.delimiter).filter(Boolean).forEach(function (p) {
    candidates.push(path.join(p, "jsdom"));
    candidates.push(p);
  });
  candidates.push(path.join(root, "node_modules", "jsdom"));
  candidates.push(path.join(__dirname, "node_modules", "jsdom"));
  for (var i = 0; i < candidates.length; i++) {
    try { return require.resolve(candidates[i]); } catch (e) { /* try next */ }
  }
  try { return require.resolve("jsdom"); } catch (e) { /* fallthrough */ }
  return null;
}

if (!fs.existsSync(indexHtml)) skip("index.html not found at " + indexHtml);
var scriptFiles = (fs.readFileSync(indexHtml, "utf8").match(/<script src="\/js\/[a-z][a-z0-9-]*\.js"><\/script>/g) || [])
  .map(function (tag) { return path.join(webDir, tag.replace(/^<script src="\//, "").replace(/"><\/script>$/, "")); });
if (!scriptFiles.length) { console.log("FAIL web validation runtime check: index.html loads no /js/*.js script"); process.exit(1); }
var jsdomPath = resolveJsdom();
if (!jsdomPath) skip("jsdom not installed (set NODE_PATH or JSDOM_MODULE to run it)");
var JSDOM = require(jsdomPath).JSDOM;

var src = scriptFiles.map(function (file) { return fs.readFileSync(file, "utf8"); }).join("\n");
// Drop the DOMContentLoaded boot (it would call the /api endpoints) and expose the functions under test.
src = src.replace(/document\.addEventListener\("DOMContentLoaded"[\s\S]*$/, "");
src += "\nwindow.__i18n = { installLocaleBundle: installLocaleBundle, installLanguageList: installLanguageList, t: t, tx: tx, diagText: diagText, feedbackDetail: feedbackDetail, tn: tn, I18N: I18N, normalizeLocale: normalizeLocale, renderWikiMarkdown: renderWikiMarkdown, sanitizeWikiPageId: sanitizeWikiPageId, wikiSlug: wikiSlug, referenceEntries: referenceEntries, sanitizeWikiIndex: sanitizeWikiIndex };\n";
src += "\nwindow.__t = { tree: function () { return tree; }, showValidationToasts: showValidationToasts, clearValidationForInput: clearValidationForInput, clearValidationMarks: clearValidationMarks, findValidationTarget: findValidationTarget, showApplyConfirmation: showApplyConfirmation, settleConsoleCode: settleConsoleCode, reviewHasEffectiveChanges: reviewHasEffectiveChanges, renderList: renderList, renderReview: renderReview, linkedDefinitionRefs: linkedDefinitionRefs, triggerEventInfo: triggerEventInfo, renderDependencyTree: renderDependencyTree, renderBackupPreview: renderBackupPreview, syncWorkspaceTabs: syncWorkspaceTabs, bind: bind, hideBackups: hideBackups, el: el, state: state, captureUnsavedInputs: captureUnsavedInputs, restoreUnsavedInputs: restoreUnsavedInputs, discardUnsavedInputs: discardUnsavedInputs, syncUnsavedInputMarker: syncUnsavedInputMarker, diagnosticListKey: diagnosticListKey, currentActionSlot: currentActionSlot, GUARDED_ROUTE: GUARDED_ROUTE, nestedState: nestedState };\n";

var html = [
  "<!doctype html><body>",
  '<div id="toasts"></div><div id="validation"></div><span id="count"></span>',
  '<nav class="tabs" aria-label="Definition type"><button class="tab active" data-kind="commands" type="button">Commands</button><button class="tab" data-kind="triggers" type="button">Triggers</button><button id="backups-tab" class="tab-recovery" type="button">Backups</button><button id="help-tab" class="tab-help" type="button">Help</button></nav>',
  '<div id="list-head" class="list-head"><div id="list-tools"><button id="preset-add" type="button"></button></div><div class="search-field"><input id="query"></div><div id="list-ends"></div></div>',
  '<div class="columns"><ul id="list"></ul><div id="detail">',
  '  <div id="form-fields"><input id="field-command" value=""><input id="field-message" value=""></div>',
  '  <div id="action-editor"><div id="action-fields"></div>',
  '    <div id="action-block-1"></div><div id="action-block-2"></div></div>',
  "</div></div>",
  '<section id="help-host" class="help hidden"></section><section id="backups-host" class="backups hidden"></section><section id="review-host" class="hidden"></section>',
  '<div id="trigger-settings"><select id="trigger-events"></select><select id="trigger-scope"></select></div>',
  '<button id="modal-trigger" type="button">Confirm & apply</button>',
  "</body>"
].join("\n");

var dom;
try {
  dom = new JSDOM(html, { runScripts: "outside-only", pretendToBeVisual: true });
} catch (e) {
  console.log("FAIL web validation runtime check: could not create jsdom document: " + e.message);
  process.exit(1);
}
var w = dom.window;
function wideScreen() { return { matches: false, addEventListener: function () {} }; } // jsdom has no matchMedia
w.matchMedia = wideScreen;
var d = w.document;
try {
  w.eval(src);
} catch (e) {
  console.log("FAIL web validation runtime check: the page script did not evaluate: " + (e && e.stack || e));
  process.exit(1);
}

// M13a: the page loads its English bundle before boot; this harness strips boot, so it installs the bundle itself.
try {
  var LANGUAGES = require(path.join(__dirname, "lang-yaml.cjs")).loadLanguages(path.join(root, "src", "main", "resources", "lang"));
  w.__i18n.installLocaleBundle("en", LANGUAGES.messages.en);
} catch (e) {
  console.log("FAIL web validation runtime check: the English locale bundle could not be installed: " + e.message);
  process.exit(1);
}

var T = w.__t;
if (!T || typeof T.showValidationToasts !== "function") {
  console.log("FAIL web validation runtime check: the page script did not expose showValidationToasts");
  process.exit(1);
}

var passed = 0;
var failed = 0;
function check(condition, label) {
  if (condition) { passed++; console.log("PASS " + label); }
  else { failed++; console.log("FAIL " + label); }
}

var cmd = d.getElementById("field-command");
var msg = d.getElementById("field-message");
var ctx = { definition: "CTE74", area: "Command fields" };
function row(field, detail, extra) {
  var r = { level: "ERROR", detail: detail };
  if (field !== null && field !== undefined) r.field = field;
  if (extra) { Object.keys(extra).forEach(function (k) { r[k] = extra[k]; }); }
  return r;
}
function marked(el) { return el.getAttribute("aria-invalid") === "true"; }
function validation(payload, context) { T.showValidationToasts(payload, context); }

// 1. two invalid fields both get aria-invalid
validation({ ok: false, errors: 2, feedback: [
  row("command", "missing required field 'command'"),
  row("message", "missing required field 'message'")
] }, ctx);
check(marked(cmd) && marked(msg), "1. two invalid fields both get aria-invalid");

// 2. fixing A clears A but leaves the still-invalid B marked
cmd.value = "now valid";
T.clearValidationForInput(cmd);
check(!marked(cmd), "2a. fixing field A clears A");
check(marked(msg), "2b. fixing field A leaves still-invalid field B marked");

// 3. "missing required field 'command'" must never mark message
validation({ ok: false, errors: 1, feedback: [row("command", "missing required field 'command'")] }, ctx);
check(marked(cmd), "3a. command diagnostic marks command");
check(!msg.hasAttribute("aria-invalid") && !msg.dataset.validationState,
  "3b. command diagnostic never marks message");

// 4. an unmappable diagnostic marks nothing but is still surfaced verbatim
validation({ ok: false, errors: 1, feedback: [row(null, "something unmappable happened")] }, ctx);
check(!cmd.hasAttribute("aria-invalid") && !msg.hasAttribute("aria-invalid"),
  "4a. unmappable diagnostic marks nothing");
var toasts = Array.prototype.slice.call(d.querySelectorAll("#toasts *"));
check(toasts.some(function (n) { return n.textContent.indexOf("something unmappable happened") >= 0; }),
  "4b. unmappable diagnostic is rendered verbatim");

// guard: a rerender that no longer lists A drops A's stale mark but keeps B
validation({ ok: false, errors: 2, feedback: [row("command", "x"), row("message", "y")] }, ctx);
validation({ ok: false, errors: 1, feedback: [row("message", "y")] }, ctx);
check(!marked(cmd) && marked(msg), "5. rerender drops the stale A mark and keeps B");

// guard: a per-action diagnostic targets its action block, not a command field
validation({ ok: false, errors: 1, feedback: [row("command", "c", { actionIndex: 2 })] },
  { definition: "CTE74", area: "Action form" });
var block2 = d.getElementById("action-block-2");
check(block2.getAttribute("aria-invalid") === "true" || block2.dataset.validationState !== undefined,
  "6a. per-action diagnostic targets its action block");
check(!marked(cmd), "6b. per-action diagnostic does not mark a command field");

// 7. sensitive apply uses the in-page modal, not the browser's native confirmation.
var modalTrigger = d.getElementById("modal-trigger");
var applyMessage = "This draft runs commands as the console or on a backend server, so it is saved from the proxy console. You get a one-time code to run there; the file is backed up first.";
var continued = 0;
modalTrigger.focus();
T.showApplyConfirmation(function () { continued++; });
var confirmOverlay = d.getElementById("confirm-overlay-host");
check(!!confirmOverlay && !!confirmOverlay.querySelector('[role="dialog"][aria-modal="true"]')
  && confirmOverlay.textContent.indexOf(applyMessage) >= 0,
  "7. sensitive apply shows the accessible confirmation modal and expected warning");
check(d.getElementById("list").closest("[inert]") && d.getElementById("detail").closest("[inert]") && !d.getElementById("toasts").closest("[inert]")
  && !confirmOverlay.closest("[inert]"), "7b. the page behind the modal is held, the messages and the modal are not");
check(d.activeElement.textContent === "Cancel", "8. modal initially focuses Cancel");

confirmOverlay.querySelector("button").click();
check(!d.getElementById("confirm-overlay-host") && continued === 0 && d.activeElement === modalTrigger,
  "9. Cancel closes the modal without continuing and restores focus");
check(!d.querySelector("[inert]"), "9b. and the page is free again");

modalTrigger.focus();
T.showApplyConfirmation(function () { continued++; });
confirmOverlay = d.getElementById("confirm-overlay-host");
var confirmButtons = confirmOverlay.querySelectorAll("button");
d.dispatchEvent(new w.KeyboardEvent("keydown", { key: "Tab", shiftKey: true, bubbles: true, cancelable: true }));
check(d.activeElement === confirmButtons[1], "10. Shift+Tab wraps focus to the last modal control");
d.dispatchEvent(new w.KeyboardEvent("keydown", { key: "Tab", bubbles: true, cancelable: true }));
check(d.activeElement === confirmButtons[0], "11. Tab wraps focus to the first modal control");
d.dispatchEvent(new w.KeyboardEvent("keydown", { key: "Escape", bubbles: true, cancelable: true }));
check(!d.getElementById("confirm-overlay-host") && continued === 0 && d.activeElement === modalTrigger,
  "12. Escape dismisses the modal without continuing");

modalTrigger.focus();
T.showApplyConfirmation(function () { continued++; });
confirmOverlay = d.getElementById("confirm-overlay-host");
confirmOverlay.querySelectorAll("button")[1].click();
check(!d.getElementById("confirm-overlay-host") && continued === 1,
  "13. Continue closes the modal and invokes the apply continuation");

modalTrigger.focus();
T.showApplyConfirmation(function () { continued++; });
confirmOverlay = d.getElementById("confirm-overlay-host");
confirmOverlay.click();
check(!d.getElementById("confirm-overlay-host") && continued === 1,
  "14. clicking the backdrop dismisses the modal without continuing");

w.fetch = function () { return new Promise(function () {}); }; // an ended code reads the list again; nobody answers here
// 15. a code that still waits, or an answer without a status, ends nothing: a missing draft alone proves nothing.
T.state.consoleWaits.commands = { code: "A", body: {} };
T.state.draft = { file: "commands/default.yaml", revision: 4 };
T.state.enabledOverrides = { "commands:builtin": false };
check(!T.settleConsoleCode("commands", { status: "waiting", drafts: { commands: { revision: 4 } } })
  && !T.settleConsoleCode("commands", { draft: null })
  && T.state.consoleWaits.commands && T.state.draft !== null,
  "15. pending confirmation keeps the browser's draft state while the server still says waiting");

// 16. after confirmation, close only the pending draft state and clear draft-only overrides.
check(T.settleConsoleCode("commands", { status: "applied", drafts: { commands: null, triggers: null } })
  && !T.state.consoleWaits.commands && T.state.draft === null
  && Object.keys(T.state.enabledOverrides).length === 0,
  "16. confirmed console apply reconciles to a clean draft state without clearing the session");

// 17. handle the completion only once.
check(!T.settleConsoleCode("commands", { status: "applied", drafts: {} }),
  "17. repeated heartbeat responses do not re-handle a completed apply");

// 17b. an answer that is older than the last edit does not bring the older draft back.
T.state.consoleWaits.commands = { code: "B", body: {} };
T.state.draft = { file: "commands/default.yaml", name: "builtin", revision: 6 };
check(T.settleConsoleCode("commands", { status: "changed", drafts: { commands: { file: "commands/default.yaml", name: "builtin", revision: 5 } } })
  && T.state.draft.revision === 6 && !T.state.consoleWaits.commands,
  "17b. an ended code keeps the newer draft of the page");
T.state.draft = null;

// 18-20. No-op apply is blocked based on the server's semantic diff, while real changes remain eligible.
check(!T.reviewHasEffectiveChanges({ diff: { changes: [] } }),
  "18. empty semantic diff is not an applicable change");
check(T.reviewHasEffectiveChanges({ diff: { changes: [{ kind: "CHANGED", path: "actions[0]" }] } }),
  "19. a semantic change is eligible for apply");
check(!T.reviewHasEffectiveChanges({ diff: { added: 0, removed: 0, changed: 0 } }),
  "20. zero diff counts are not an applicable change");

// 21. listings render nested directory, YAML file and definition nodes.
T.state.kind = "commands";
T.state.selected = null;
T.state.skipped = 0;
T.state.collapsedFiles = Object.create(null);
T.state.items = [
  { name: "alpha", file: "commands/core/alpha.yml", type: "sequence", enabled: true, state: "enabled", origin: "editor" },
  { name: "beta", file: "commands/core/alpha.yml", type: "sequence", enabled: true, state: "enabled", origin: "editor" },
  { name: "builtin", file: "defaults/builtin.yml", type: "sequence", enabled: true, state: "enabled", origin: "default" }
];
T.renderList({ total: 3, items: T.state.items });
// The kind's own root folder ("commands/") is not drawn; its sub-folder "core" sits at the top level beside "defaults".
check(d.querySelectorAll("#list > .explorer-folder").length === 2
  && d.querySelectorAll("#list .explorer-folder").length === 2
  && !Array.prototype.some.call(d.querySelectorAll("#list .explorer-folder-toggle"), function (b) { return b.title === "commands"; })
  && d.querySelectorAll("#list .explorer-file").length === 2
  && d.querySelectorAll("#list .explorer-definition .row").length === 3,
  "21. nested source directories, YAML files, and definitions render as Explorer nodes");

// 22. the Explorer preserves action order and distinguishes run_trigger from then, including duplicate targets.
var linked = T.linkedDefinitionRefs({
  name: "on-join",
  actions: [
    { type: "broadcast", fields: { message: "hello" } },
    { type: "run_trigger", fields: { trigger: "on-first-join" } },
    { type: "run_trigger", fields: { trigger: "warmup" } }
  ],
  trigger: { values: { then: ["on-first-join", "after-login", "welcome-chain"] } }
}, "triggers");
check(linked.length === 5
  && linked[0].name === "on-first-join" && linked[0].relation === "run_trigger" && linked[0].actionIndex === 2
  && linked[1].name === "warmup" && linked[1].actionIndex === 3
  && linked[2].name === "on-first-join" && linked[2].relation === "then"
  && linked[4].name === "welcome-chain",
  "22. linked references preserve action order and distinguish run_trigger from then");
 
// 23. renderReview says so when a valid draft changes nothing.
T.state.session = null;
T.renderReview({
  kind: "command", name: "noop", file: "commands/noop.yml", origin: "editor",
  revision: 1, defaultTarget: false, needsConfirmation: false,
  validation: { ok: true, errors: 0, warnings: 0, feedback: [] },
  diff: { summary: "no changes", changes: [], added: 0, removed: 0, changed: 0, lines: [] }
});
check(!d.querySelector("#review-host button") && !!d.querySelector("#review-host .no-changes-notice"),
  "23. rendered Review explains an empty diff");

// 24. Explorer folders collapse and expand without losing unrelated source groups.
var commandFolder = d.querySelector("#list > .explorer-folder");
commandFolder.querySelector(".explorer-folder-toggle").click();
commandFolder = d.querySelector("#list > .explorer-folder");
check(commandFolder.querySelector(".explorer-folder-toggle").getAttribute("aria-expanded") === "false"
  && d.querySelectorAll("#list .explorer-definition .row").length === 1,
  "24. collapsing a directory hides only its own YAML definitions");
commandFolder.querySelector(".explorer-folder-toggle").click();
check(d.querySelectorAll("#list .explorer-definition .row").length === 3,
  "25. expanding a directory restores its nested YAML definitions");

// 26. Explorer rows keep tags compact: the type in words and the enabled state, not a repeated source badge.
var explorerBadges = d.querySelectorAll("#list .explorer-definition .row .badge");
check(explorerBadges.length === 3
  && d.querySelectorAll("#list .explorer-definition .row .row-type-tag").length === 3
  && d.querySelectorAll("#list .explorer-definition .row .src-editor, #list .explorer-definition .row .src-default").length === 0,
  "26. Explorer leaves show compact type/state tags and avoid redundant source tags");

// 27-31. the rendered chain is top-down, expandable, and distinguishes static links from runtime blockers.
var dependencyHost = d.createElement("div");
dependencyHost.id = "dependency-test-host";
d.body.appendChild(dependencyHost);
var dependencyDefs = {
  next: { name: "next", file: "triggers/next.yml", enabled: true, trigger: { events: ["chain"], values: { on: "1 item(s)" }, thenTargets: [] }, actions: [] },
  blocked: { name: "blocked", file: "triggers/blocked.yml", enabled: true, trigger: { events: ["join"], values: { on: "join" }, thenTargets: [] }, actions: [{ type: "run_trigger", fields: { trigger: "unreachable" } }] },
  disabled: { name: "disabled", file: "triggers/disabled.yml", enabled: false, trigger: { events: ["chain"], values: { on: "chain" }, thenTargets: [] }, actions: [{ type: "run_trigger", fields: { trigger: "nested" } }] },
  after: { name: "after", file: "triggers/after.yml", enabled: true, trigger: { events: ["chain"], values: { on: "chain" }, thenTargets: [] }, actions: [{ type: "run_trigger", fields: { trigger: "nested" } }] },
  nested: { name: "nested", file: "triggers/nested.yml", enabled: true, trigger: { events: ["chain"], values: { on: "chain" }, thenTargets: [] }, actions: [] }
};
w.fetch = function (url) {
  var key = decodeURIComponent(String(url).split("/").pop());
  var body = dependencyDefs[key];
  return Promise.resolve({
    ok: !!body,
    status: body ? 200 : 404,
    json: function () { return Promise.resolve(body || { message: "Not found" }); }
  });
};
T.renderDependencyTree({
  name: "root",
  file: "triggers/root.yml",
  trigger: { events: ["join"], values: { on: "join", then: "1 item(s)" }, thenTargets: ["after"] },
  actions: [
    { type: "run_trigger", fields: { trigger: "next" } },
    { type: "run_trigger", fields: { trigger: "blocked" } },
    { type: "run_trigger", fields: { trigger: "disabled" } }
  ]
}, "triggers", dependencyHost);
var rootChainNodes = dependencyHost.querySelectorAll(".dependency-list > .dependency-node");
check(dependencyHost.querySelector(".dependency-tree h3").textContent === "Trigger chain"
  && dependencyHost.querySelector(".dependency-help summary")
  && rootChainNodes.length === 4
  && rootChainNodes[0].querySelector(".dependency-target").textContent === "next"
  && rootChainNodes[1].querySelector(".dependency-target").textContent === "blocked"
  && rootChainNodes[2].querySelector(".dependency-target").textContent === "disabled"
  && rootChainNodes[3].querySelector(".dependency-target").textContent === "after"
  && rootChainNodes[0].querySelector(".dependency-relation").textContent === "from action 1"
  && rootChainNodes[3].querySelector(".dependency-relation").textContent === "after its actions",
  "27. chain renders top-down with ordered run_trigger links and then timing");

// 28-31. the Restore control reflects permission and snapshot state through the real attribute, not disabled="false" (CTE-94).
// renderBackupPreview(preview) draws into the backup dialog's own hosts.
var restoreHost = d.createElement("div");
var restoreFoot = d.createElement("div");
restoreHost.id = "backup-preview-host";
restoreFoot.id = "backup-dialog-foot";
d.body.appendChild(restoreHost);
d.body.appendChild(restoreFoot);
var restorePreview = {
  backup: { id: "backup-1", targetPath: "commands/greet.yml", timestamp: 1700000000000, sizeBytes: 42, targetExists: true },
  operation: "overwrite",
  privileged: false,
  wouldBeAccepted: true,
  validation: { ok: true, warnings: 0, feedback: [] },
  diff: []
};
function restoreButton() {
  return restoreFoot.querySelector("#backup-restore-btn");
}
T.state.canEdit = true;
T.renderBackupPreview(restorePreview);
check(!!restoreButton() && restoreButton().getAttribute("disabled") !== "false"
  && !restoreButton().hasAttribute("disabled") && !restoreButton().disabled,
  "28. an editable admin sees an enabled Restore button on a valid snapshot");

restoreHost.textContent = "";
T.state.canEdit = false;
T.renderBackupPreview(restorePreview);
check(!!restoreButton() && restoreButton().hasAttribute("disabled") && restoreButton().disabled,
  "29. a browse-only actor sees Restore disabled");

restoreHost.textContent = "";
T.state.canEdit = true;
T.renderBackupPreview({
  backup: restorePreview.backup, operation: "overwrite", privileged: false, wouldBeAccepted: false,
  validation: { ok: true, warnings: 0, feedback: [] }, diff: []
});
check(!!restoreButton() && restoreButton().disabled,
  "30. a snapshot that would not be accepted keeps Restore disabled");

restoreHost.textContent = "";
T.state.canEdit = true;
T.renderBackupPreview({
  backup: { id: "backup-unavailable", targetPath: "commands/legacy.yml", timestamp: 1700000000000,
    sizeBytes: 12, targetExists: true, restorable: false, unavailableReason: "target is not a regular file" },
  operation: "overwrite", privileged: false, wouldBeAccepted: false,
  validation: { ok: false, warnings: 0, feedback: [] }, diff: []
});
function deleteBackupButton() {
  return restoreFoot.querySelector("#backup-delete-btn");
}
check(!!deleteBackupButton() && !deleteBackupButton().disabled && !!restoreButton() && restoreButton().disabled,
  "31. an unavailable snapshot can still be selected for deletion while Restore stays disabled");
if (deleteBackupButton()) deleteBackupButton().click();
check(!!d.getElementById("confirm-overlay-host")
  && d.getElementById("confirm-overlay-host").textContent.indexOf("cannot be recovered") >= 0,
  "32. deleting a backup requires an explicit irreversible-action confirmation");
var keepBackupButton = d.getElementById("confirm-overlay-host")
  && Array.prototype.slice.call(d.querySelectorAll("#confirm-overlay-host button")).filter(function (b) { return b.textContent === "Keep backup"; })[0];
if (keepBackupButton) keepBackupButton.click();
check(!d.getElementById("confirm-overlay-host"), "33. cancelling backup deletion leaves the confirmation closed without deleting");

restoreHost.textContent = "";
var helperOff = T.el("button", { type: "button", disabled: false, "aria-disabled": false, text: "off" });
var helperOn = T.el("button", { type: "button", disabled: true, text: "on" });
var helperAria = T.el("div", { "aria-hidden": true, "aria-expanded": false });
check(!helperOff.hasAttribute("disabled") && helperOff.getAttribute("aria-disabled") === "false" && !helperOff.disabled
  && helperOn.hasAttribute("disabled") && helperOn.disabled && helperOn.getAttribute("disabled") === "",
  "31. el() uses presence semantics only for HTML boolean attributes");
check(helperAria.getAttribute("aria-hidden") === "true" && helperAria.getAttribute("aria-expanded") === "false",
  "32. el() preserves explicit true/false values for ARIA attributes");

setTimeout(function () {
  var topLevel = Array.prototype.slice.call(dependencyHost.querySelectorAll(".dependency-list > .dependency-node"));
  function nodeNamed(name) {
    return topLevel.filter(function (node) {
      var target = node.querySelector(".dependency-target");
      return target && target.textContent === name;
    })[0];
  }
  var afterNode = nodeNamed("after");
  var blockedNode = nodeNamed("blocked");
  var disabledNode = nodeNamed("disabled");
  var nestedNode = afterNode && afterNode.querySelector(".dependency-children > .dependency-node");
  check(!!nestedNode && nestedNode.querySelector(".dependency-target").textContent === "nested"
    && afterNode.querySelector(".dependency-status").textContent === "ready",
    "33. valid chain targets expand into nested Explorer children and say they are ready");
  var blockedChild = blockedNode && blockedNode.querySelector(".dependency-children > .dependency-node");
  check(!!blockedNode && blockedNode.querySelector(".dependency-status").textContent.indexOf("not set to start from another trigger") === 0
    && blockedNode.querySelector(".dependency-status").textContent.indexOf("the chain stops here") >= 0
    && !!blockedChild && blockedChild.querySelector(".dependency-target").textContent === "unreachable",
    "34. a non-chain target is marked as a runtime blocker but its static descendants stay inspectable");
  var disabledChild = disabledNode && disabledNode.querySelector(".dependency-children > .dependency-node");
  check(!!disabledNode && disabledNode.querySelector(".dependency-status").textContent.indexOf("disabled") === 0
    && !!disabledChild && disabledChild.querySelector(".dependency-target").textContent === "nested",
    "35. disabled targets still reveal configured descendants while marking the runtime stop");
  if (afterNode && afterNode.querySelector(".dependency-toggle")) {
    var toggle = afterNode.querySelector(".dependency-toggle");
    toggle.click();
    var collapsed = !!afterNode.querySelector(".dependency-children").hidden;
    toggle.click();
    check(collapsed && !afterNode.querySelector(".dependency-children").hidden,
      "36. dependency branches collapse and expand like Explorer folders");
  } else {
    check(false, "36. dependency branches collapse and expand like Explorer folders");
  }
  // 37. A kind tab matching the workspace kind must close Backups instead of returning early over the overlay.
  T.state.kind = "triggers";
  T.state.helpOpen = false;
  T.state.backupsOpen = true;
  d.getElementById("backups-host").classList.remove("hidden");
  d.querySelector(".columns").classList.add("hidden");
  T.bind();
  d.querySelector('.tab[data-kind="triggers"]').click();
  check(!T.state.backupsOpen && d.getElementById("backups-host").classList.contains("hidden")
    && !d.querySelector(".columns").classList.contains("hidden")
    && d.querySelector('.tab[data-kind="triggers"]').classList.contains("active"),
    "37. clicking the current kind closes Backups and returns to the matching workspace");

  // 38-44 (M13F F8): dirty input preservation, guarded nested routes, and list-addressed diagnostics.
  function freshHost(id, inputs) {
    var old = d.getElementById(id);
    if (old) old.remove();
    var host = d.createElement("div");
    host.id = id;
    inputs.forEach(function (spec) {
      var input = d.createElement(spec.tag || "input");
      input.id = spec.id;
      if (spec.tag === "textarea") input.defaultValue = spec.value; else input.setAttribute("value", spec.value);
      input.value = spec.value;
      host.appendChild(input);
    });
    d.body.appendChild(host);
    return host;
  }
  var hostA = freshHost("dirty-host", [{ id: "dirty-one", value: "committed" }, { id: "dirty-two", value: "also committed" }]);
  var typed = hostA.querySelector("#dirty-one");
  typed.value = "typed but unsaved";
  T.syncUnsavedInputMarker(typed);
  var carried = T.captureUnsavedInputs(hostA);
  check(Object.keys(carried).length === 1 && carried["dirty-one"] === "typed but unsaved",
    "38. only the control the person edited is captured as unsaved");
  var hostB = freshHost("dirty-host", [{ id: "dirty-one", value: "newer committed" }, { id: "dirty-two", value: "also committed" }]);
  var count = T.restoreUnsavedInputs(hostB, carried);
  var restored = hostB.querySelector("#dirty-one");
  check(count === 1 && restored.value === "typed but unsaved" && restored.getAttribute("data-unsaved-input") === "true"
    && restored.classList.contains("unsaved-input") && Object.keys(carried).length === 0,
    "39. after a rebuild the unsaved text is put back, marked apart from the committed value, and consumed");
  check(hostB.querySelector("#dirty-two").value === "also committed" && !hostB.querySelector("#dirty-two").hasAttribute("data-unsaved-input"),
    "40. a control the person did not edit shows the committed value");
  var hostC = freshHost("dirty-host", [{ id: "dirty-one", value: "typed but unsaved" }]);
  check(T.restoreUnsavedInputs(hostC, { "dirty-one": "typed but unsaved" }) === 0 && !hostC.querySelector("#dirty-one").hasAttribute("data-unsaved-input"),
    "41. text that now equals the committed value is not reported as unsaved");
  var hostD = freshHost("dirty-host", [{ id: "dirty-one", value: "base" }]);
  var typedD = hostD.querySelector("#dirty-one");
  typedD.value = "edited";
  T.syncUnsavedInputMarker(typedD);
  T.discardUnsavedInputs(hostD);
  check(typedD.value === "base" && !typedD.hasAttribute("data-unsaved-input"), "42. a committed form is reset to its baseline, not restored as unsaved");

  check(["steps", "subcommands", "usages", "actions", "form", "field", "trigger"].every(function (route) {
      return T.GUARDED_ROUTE.test("/api/commands/alpha/" + route);
    }) && T.GUARDED_ROUTE.test("/api/triggers/t/actions?slot=on_failure") && !T.GUARDED_ROUTE.test("/api/commands/alpha/enabled"),
    "43. step, subcommand and slot writes carry the Draft revision like every other Draft write");

  T.state.kind = "triggers";
  T.state.detail = { name: "t", trigger: { actionSlots: [{ key: "actions", label: "Actions" }, { key: "on_failure", label: "On failure" }, { key: "on_error", label: "On error" }] } };
  T.state.actionSlotFor = "triggers:t";
  T.state.actionSlot = "actions";
  var tabs = d.createElement("div");
  tabs.innerHTML = '<button id="action-slot-tab-actions" class="slot-tab" aria-pressed="true"></button><button id="action-slot-tab-on_failure" class="slot-tab" aria-pressed="false"></button>';
  d.body.appendChild(tabs);
  var handlerRow = { level: "ERROR", detail: "x", field: "on_failure.1.message", actionIndex: 1 };
  var primaryRow = { level: "ERROR", detail: "x", field: "actions.1.message", actionIndex: 1 };
  check(T.diagnosticListKey(handlerRow) === "on_failure" && T.diagnosticListKey(primaryRow) === "actions", "44a. a diagnostic names the action list it is about");
  check(T.findValidationTarget(handlerRow, { area: "Action form" }) === d.getElementById("action-slot-tab-on_failure"),
    "44b. while the primary list shows, a handler diagnostic targets the handler's tab, not an action block of the wrong list");
  check(T.findValidationTarget(primaryRow, { area: "Action form" }) === d.getElementById("action-block-1"),
    "44c. a diagnostic about the showing list targets its action block");
  T.state.actionSlot = "on_failure";
  check(T.findValidationTarget(handlerRow, { area: "Action form" }) === d.getElementById("action-block-1")
    && T.findValidationTarget(primaryRow, { area: "Action form" }) === d.getElementById("action-slot-tab-actions"),
    "44d. with the handler list showing, the roles swap");
  T.state.detail = null;
  T.state.actionSlotFor = null;
  T.state.actionSlot = "actions";

  // 45 (M13F F8): problems inside a console step or a subcommand target that step or child.
  var nestedHost = d.createElement("div");
  nestedHost.innerHTML = '<ol><li id="step-row-5"></li><li id="step-row-first"></li></ol><ol><li id="sub-row-help"></li></ol>';
  d.body.appendChild(nestedHost);
  var stepRow = { level: "ERROR", detail: "x", field: "to-run.5.command" };
  check(T.findValidationTarget(stepRow, { area: "Steps" }) === d.getElementById("step-row-5"), "45a. a step problem targets the step's row");
  check(T.findValidationTarget({ level: "ERROR", detail: "x", field: "to-run.first" }, { area: "Steps" }) === d.getElementById("step-row-first"),
    "45b. so does a problem about the step as a whole, with the key as stored");
  var stepForm = d.createElement("input");
  stepForm.id = "step-command";
  nestedHost.appendChild(stepForm);
  T.nestedState.stepEdit = "5";
  check(T.findValidationTarget(stepRow, { area: "Steps" }) === stepForm, "45c. while that step is being edited the problem targets the field of the form");
  T.nestedState.stepEdit = "first";
  check(T.findValidationTarget(stepRow, { area: "Steps" }) === d.getElementById("step-row-5"), "45d. another step's form is not marked");
  T.nestedState.stepEdit = null;
  // the parts of a command (M43c) have their fields in the panel that stands open under the row
  T.state.kind = "commands";
  T.state.detail = { name: "alpha", form: {} };
  var subField = d.createElement("input");
  subField.id = "part-field-message";
  nestedHost.appendChild(subField);
  var subRow = { level: "ERROR", detail: "x", field: "subcommands.help.message" };
  check(T.findValidationTarget(subRow, { area: "Subcommands" }) === d.getElementById("sub-row-help"), "45e. a subcommand problem targets the child's row");
  T.tree().panel = { part: "help", node: subField };
  check(T.findValidationTarget(subRow, { area: "Subcommands" }) === subField, "45f. or its form field while it is being edited");
  T.tree().panel = null;
  check(T.findValidationTarget({ level: "ERROR", detail: "x", field: "subcommands.gone.message", actionIndex: 1 }, { area: "Subcommands" }) !== d.getElementById("action-block-1"),
    "45g. a problem of a child that is not shown never marks an action block of the top-level list");

  // 46 (M13a): translation lookup, plural rules, English fallback and the no-raw-key guarantee.
  var I = w.__i18n;
  var vi = LANGUAGES.messages.vi;
  I.installLocaleBundle("vi", vi);
  I.I18N.locale = "en";
  check(I.t("configs.default", { value: "8" }) === "Default: 8", "46a. English text interpolates its parameters");
  check(I.tn("configs.bar.unsaved", 1) === "1 unsaved change" && I.tn("configs.bar.unsaved", 3) === "3 unsaved changes", "46b. English plural forms follow the count");
  I.I18N.locale = "vi";
  check(I.t("configs.default", { value: "8" }) === "Mặc định: 8", "46c. Vietnamese text is used once selected");
  var viMissing = I.I18N.bundles.vi["configs.refresh"];
  delete I.I18N.bundles.vi["configs.refresh"];
  check(I.t("configs.refresh") === "Refresh", "46d. a key missing in Vietnamese falls back to English");
  I.I18N.bundles.vi["configs.refresh"] = viMissing;
  var unknown = I.t("configs.someMissingKey");
  check(unknown.indexOf(".") < 0 && unknown === "Some missing key", "46e. a key missing everywhere never shows the raw key");
  I.I18N.locale = "vi";
  check(I.tx("A player joins") === "Người chơi vào mạng" && I.tx("Per-player limits") === "Giới hạn theo người chơi",
    "46j. registry text from the server is shown in the active language");
  check(I.tx("lobby") === "lobby" && I.tx("") === "" && I.tx(null) === null, "46k. other text, empty text and null pass through unchanged");
  I.I18N.locale = "en";
  check(I.tx("A player joins") === "A player joins", "46l. English shows the registry text as received");
  // 46m-q (step 4): core messages from the server render in the active language from their key and parameters.
  I.I18N.locale = "vi";
  var missing = { key: "diag.commandValidator.missingRequiredField", params: { key: "message" } };
  check(I.diagText(missing, "missing required field 'message'") === "thiếu trường bắt buộc 'message'", "46m. a core message renders in Vietnamese from its key");
  check(I.diagText({ key: "diag.editorBrowser.noNamed2", params: { kind: { key: "chat.kind.command", params: {} }, name: "greet" } }, "x") === "không có lệnh nào tên 'greet'",
    "46n. nested message parameters are rendered first");
  check(I.diagText({ key: "raw", params: { text: "library said no" } }, "x") === "library said no" && I.diagText({ key: "diag.nope", params: {} }, "English") === "English",
    "46o. text without a key shows as it is, an unknown key falls back to the English text");
  check(I.feedbackDetail({ detail: "action 2: missing required field 'message'", where: "action 2", text: missing }) === "action 2: thiếu trường bắt buộc 'message'",
    "46p. a validation row keeps its route and translates its message");
  I.I18N.locale = "en";
  check(I.diagText(missing, "missing required field 'message'") === "missing required field 'message'", "46q. English shows the server's text unchanged");
  I.I18N.locale = "vi";
  I.installLanguageList(LANGUAGES.index);
  check(I.normalizeLocale("vi-VN") === "vi" && I.normalizeLocale("fr") === null && I.normalizeLocale("EN_us") === "en", "46f. browser locales normalize to a language the server lists, or none");
  I.installLanguageList({ languages: [{ code: "de", name: "Deutsch" }, { code: "../x", name: "bad" }, { code: "de", name: "dup" }] });
  check(I.I18N.languages.map(function (l) { return l.code; }).join(",") === "en,de" && I.normalizeLocale("de-AT") === "de",
    "46h. a language listed only by the server becomes selectable; bad and duplicate entries are dropped and English is always kept");
  I.installLanguageList(null);
  check(I.I18N.languages.length === 1 && I.I18N.languages[0].code === "en", "46i. without a language list English is the only choice");
  I.installLanguageList(LANGUAGES.index);
  check(I.t("configs.error.range", { min: "<b>", max: 2 }) === "Phải nằm trong khoảng <b> đến 2.", "46g. parameters are inserted as plain text");
  I.I18N.locale = "en";

  // 47 (M13b): the Wiki Markdown renderer only creates text nodes and allow-listed links.
  var rendered = I.renderWikiMarkdown("# Title\n\n<script>alert(1)</script> and <img src=x onerror=alert(1)>\n\n[bad](javascript:alert(1)) [ok](configs#why) [web](https://example.com)\n\n```\n<b>code</b>\n```\n\n| a | b |\n|---|---|\n| `x` | **y** |");
  var holder = d.createElement("div");
  holder.appendChild(rendered.fragment);
  check(!holder.querySelector("script") && !holder.querySelector("img") && holder.textContent.indexOf("<script>alert(1)</script>") >= 0, "47a. raw HTML in a page is shown as text");
  var anchors = holder.querySelectorAll("a");
  check(anchors.length === 2 && !Array.prototype.some.call(anchors, function (a) { return /javascript:/i.test(a.getAttribute("href")); }), "47b. a javascript: link is not a link");
  check(holder.querySelector(".wiki-unlinked").textContent === "bad", "47c. the unsafe link keeps its label as text");
  check(holder.querySelector("a.wiki-external").getAttribute("rel") === "noopener noreferrer", "47d. external links are isolated");
  check(holder.querySelector(".wiki-code code").textContent === "<b>code</b>" && !holder.querySelector(".wiki-code b"), "47e. code blocks stay literal");
  check(holder.querySelector(".wiki-table td code") && holder.querySelector(".wiki-table td strong"), "47f. tables render inline code and emphasis");
  check(holder.querySelector("h2#wiki-h-title") !== null, "47g. headings get stable anchors");
  check(I.sanitizeWikiPageId("../app") === null && I.sanitizeWikiPageId("overview") === "overview", "47h. only valid Wiki page ids are accepted");
  check(I.wikiSlug("Vì sao editor.web.* chỉ đọc") === "vi-sao-editor-web-chi-doc", "47i. Vietnamese headings make plain anchors");

  // 48 (M15c/M15d): recovery record, route v2, pairing input and the expiry deadline. A second document with a real origin,
  // because sessionStorage does not exist on about:blank.
  (function () {
    var m15Src = src + "\nwindow.__m15 = { sanitizeRecovery: sanitizeRecovery, readRecovery: readRecovery, writeRecovery: writeRecovery, emptyRecovery: emptyRecovery, recoveryHash: recoveryHash, applyRecoveredItem: applyRecoveredItem, collectDirtyInputs: collectDirtyInputs, clearRecoveryScope: clearRecoveryScope, clearRecoveryAll: clearRecoveryAll, sanitizeDetailRoute: sanitizeDetailRoute, sanitizeCollapsedFiles: sanitizeCollapsedFiles, parsePairingInput: parsePairingInput, sessionDeadline: sessionDeadline, noteSessionTiming: noteSessionTiming, formatSessionTime: formatSessionTime, gateRetryDelay: gateRetryDelay, GATE_RETRY_MAX: GATE_RETRY_MAX, RECOVERY_KEY: RECOVERY_KEY, RECOVERY_LIMITS: RECOVERY_LIMITS, state: state, syncUnsavedInputMarker: syncUnsavedInputMarker, controlBaseline: controlBaseline, applyRecoveredConfig: applyRecoveredConfig, setConfigValue: setConfigValue, collectConfigInputs: collectConfigInputs, hashOf: recoveryHash, noteDraftRemaining: noteDraftRemaining, noteSessionRenewed: noteSessionRenewed, parseSignIn: parseSignIn, parseShortCode: parseShortCode, draftMinutesLeft: draftMinutesLeft, tabsReceive: tabsReceive, tabs: tabs, nowMs: nowMs };\n";
    var dom2 = new JSDOM(html, { url: "http://localhost/", runScripts: "outside-only", pretendToBeVisual: true });
    var w2 = dom2.window;
    w2.matchMedia = wideScreen;
    w2.eval(m15Src);
    w2.__i18n.installLocaleBundle("en", LANGUAGES.messages.en);
    var M = w2.__m15;
    var d2 = w2.document;
    var NOW = Date.now();
    M.state.actor = { id: "actor-1" };

    function raw(entry, extra) { return Object.assign({ version: 1, actor: "actor-1", scopes: { "commands:spawn": entry } }, extra || {}); }
    function entry(overrides) {
      return Object.assign({ savedAt: NOW, hosts: { "command-form": { "field-target": { v: "x", b: M.hashOf("lobby"), l: "target" } } } }, overrides || {});
    }

    // 48a: sanitising the record
    var ok = M.sanitizeRecovery(raw(entry()), "actor-1", NOW);
    check(Object.keys(ok.scopes).length === 1 && ok.scopes["commands:spawn"].hosts["command-form"]["field-target"].v === "x", "48a. a well-formed record is accepted");
    check(Object.keys(M.sanitizeRecovery(raw(entry(), { version: 2 }), "actor-1", NOW).scopes).length === 0, "48b. a different version is ignored");
    check(Object.keys(M.sanitizeRecovery(raw(entry(), { actor: "other" }), "actor-1", NOW).scopes).length === 0, "48c. a record of another actor is ignored");
    check(Object.keys(M.sanitizeRecovery(raw(entry({ savedAt: NOW - 5 * 3600 * 1000 })), "actor-1", NOW).scopes).length === 0, "48d. a scope older than four hours is dropped");
    check(Object.keys(M.sanitizeRecovery(raw(entry({ savedAt: NOW + 3600 * 1000 })), "actor-1", NOW).scopes).length === 0, "48e. a scope dated in the future is dropped");
    var hostile = M.sanitizeRecovery({ version: 1, actor: "actor-1", scopes: JSON.parse('{"__proto__":{"savedAt":1},"commands:a":{"savedAt":' + NOW + ',"hosts":{"command-form":{"__proto__":{"v":"x","b":"1:1","l":"l"},"field-ok":{"v":"y","b":"1:1","l":"l"},"bad id!":{"v":"z","b":"1:1","l":"l"},"field-long":{"v":"' + "a".repeat(16385) + '","b":"1:1","l":"l"},"field-obj":{"v":{"a":1},"b":"1:1","l":"l"}},"evil-host":{"field-x":{"v":"q","b":"1:1","l":"l"}}}},"configs-x":{"savedAt":' + NOW + '}}') }, "actor-1", NOW);
    var hostileHost = hostile.scopes["commands:a"] && hostile.scopes["commands:a"].hosts;
    check(Object.keys(hostile.scopes).join(",") === "commands:a" && ({}).polluted === undefined, "48f. hostile scope keys are dropped and the prototype is untouched");
    check(hostileHost && Object.keys(hostileHost["command-form"]).sort().join(",") === "__proto__,field-ok" && !hostileHost["evil-host"], "48g. bad ids, oversize and non-scalar values and unknown hosts are dropped");
    check(M.sanitizeRecovery(null, "actor-1", NOW).scopes && M.sanitizeRecovery("x", "actor-1", NOW).version === 1, "48h. garbage input gives an empty record");

    // 48i-k: storage behaviour
    M.writeRecovery(M.sanitizeRecovery(raw(entry()), "actor-1", NOW));
    check(M.readRecovery().scopes["commands:spawn"] !== undefined, "48i. a written record reads back");
    M.state.actor = { id: "actor-2" };
    check(Object.keys(M.readRecovery().scopes).length === 0 && w2.sessionStorage.getItem(M.RECOVERY_KEY) === null, "48j. another admin signing in purges the record without offering it");
    M.state.actor = { id: "actor-1" };
    var many = M.emptyRecovery("actor-1");
    for (var i = 0; i < 7; i++) many.scopes["commands:n" + i] = entry({ savedAt: NOW + i });
    M.writeRecovery(many);
    var kept = Object.keys(M.readRecovery().scopes);
    check(kept.length === 5 && kept.indexOf("commands:n0") < 0 && kept.indexOf("commands:n6") >= 0, "48k. only the five newest scopes are kept");
    var big = M.emptyRecovery("actor-1");
    for (var j = 0; j < 4; j++) big.scopes["commands:b" + j] = entry({ savedAt: NOW + j, hosts: { "command-form": { "field-a": { v: "z".repeat(16000), b: "1:1", l: "a" }, "field-b": { v: "z".repeat(16000), b: "1:1", l: "b" } } } });
    M.writeRecovery(big);
    check(Object.keys(M.readRecovery().scopes).length <= 4 && JSON.stringify(M.readRecovery()).length < 140000, "48l. the whole record stays within its size cap");
    var realSet = w2.Storage.prototype.setItem;
    w2.Storage.prototype.setItem = function () { throw new w2.Error("quota"); };
    var threw = false, wrote = true;
    try { wrote = M.writeRecovery(M.sanitizeRecovery(raw(entry()), "actor-1", NOW)); } catch (e) { threw = true; }
    w2.Storage.prototype.setItem = realSet;
    check(!threw && wrote === false, "48m. a storage that refuses is not an error and reports failure");
    M.clearRecoveryAll();
    check(w2.sessionStorage.getItem(M.RECOVERY_KEY) === null, "48n. sign-out clearing removes the record");

    // 48o-t: the per-field baseline rule
    var host = d2.getElementById("command-form");
    if (!host) { host = d2.createElement("div"); host.id = "command-form"; d2.body.appendChild(host); }
    host.textContent = "";
    var text = d2.createElement("input"); text.id = "field-target"; text.setAttribute("value", "lobby"); host.appendChild(text);
    var item = { host: "command-form", id: "field-target", v: "typed", b: M.hashOf("lobby"), l: "target" };
    check(M.applyRecoveredItem(item, {}) === "ok" && text.value === "typed" && text.getAttribute("data-unsaved-input") === "true", "48o. a field whose baseline is unchanged is restored and marked unsaved");
    text.value = "lobby"; text.removeAttribute("data-unsaved-input");
    check(M.applyRecoveredItem(Object.assign({}, item, { b: M.hashOf("other") }), {}) === "changed" && text.value === "lobby", "48p. a changed baseline is a conflict and the field is untouched");
    text.value = "mine"; M.syncUnsavedInputMarker(text);
    check(M.applyRecoveredItem(item, {}) === "kept" && text.value === "mine", "48q. text the person already typed is never overwritten");
    check(M.applyRecoveredItem(Object.assign({}, item, { id: "field-missing" }), {}) === "wait", "48r. a control that is not drawn yet is waited for");
    var sel = d2.createElement("select"); sel.id = "field-mode";
    var o1 = d2.createElement("option"); o1.setAttribute("value", "a"); o1.setAttribute("selected", ""); o1.textContent = "a"; sel.appendChild(o1);
    host.appendChild(sel);
    check(M.applyRecoveredItem({ host: "command-form", id: "field-mode", v: "zzz", b: M.hashOf("a"), l: "mode" }, {}) === "gone", "48s. a select without the stored option is a conflict");
    var box = d2.createElement("input"); box.type = "checkbox"; box.id = "field-flag"; host.appendChild(box);
    check(M.applyRecoveredItem({ host: "command-form", id: "field-flag", v: true, b: "false", l: "flag" }, {}) === "ok" && box.checked === true, "48t. a checkbox is restored against its default state");

    // 48u-w: capture
    host.textContent = "";
    var t1 = d2.createElement("input"); t1.id = "field-target"; t1.setAttribute("value", "lobby"); host.appendChild(t1);
    var lab = d2.createElement("label"); lab.setAttribute("for", "field-target"); lab.textContent = "target *"; host.appendChild(lab);
    var pw = d2.createElement("input"); pw.id = "field-secret"; pw.type = "password"; host.appendChild(pw);
    var nr = d2.createElement("input"); nr.id = "field-nr"; nr.setAttribute("data-no-recovery", ""); host.appendChild(nr);
    t1.value = "typed"; M.syncUnsavedInputMarker(t1);
    pw.value = "p"; M.syncUnsavedInputMarker(pw);
    nr.value = "n"; M.syncUnsavedInputMarker(nr);
    var dirty = M.collectDirtyInputs();
    var fields = dirty.hosts["command-form"] || {};
    check(Object.keys(fields).join(",") === "field-target" && fields["field-target"].v === "typed" && fields["field-target"].b === M.hashOf("lobby") && fields["field-target"].l === "target", "48u. only dirty, recordable controls are captured, with baseline token and label");
    t1.value = "x".repeat(16385); M.syncUnsavedInputMarker(t1);
    var oversize = M.collectDirtyInputs();
    check(!oversize.hosts["command-form"] && oversize.skipped === 1, "48v. an oversize value is not stored (never truncated) and is counted");

    // 48w: Configs
    M.state.configSnapshot = { fields: { "chain.max-depth": 8 }, editable: { "chain.max-depth": true } };
    M.state.configValues = { "chain.max-depth": 12 };
    var cfg = M.collectConfigInputs();
    check(cfg.hosts.configs && cfg.hosts.configs["chain.max-depth"].v === 12 && cfg.hosts.configs["chain.max-depth"].b === M.hashOf("8"), "48w. an edited Configs value is captured against its saved value");
    check(M.applyRecoveredConfig({ host: "configs", id: "chain.max-depth", v: 12, b: M.hashOf("8"), l: "d" }) === "ok" && M.state.configValues["chain.max-depth"] === 12, "48x. a Configs value is restored when its saved value is unchanged");
    check(M.applyRecoveredConfig({ host: "configs", id: "chain.max-depth", v: 12, b: M.hashOf("9"), l: "d" }) === "changed", "48y. a Configs value whose saved value changed is a conflict");
    check(M.applyRecoveredConfig({ host: "configs", id: "chain.unknown", v: 1, b: "1:1", l: "x" }) === "gone", "48z. an unknown Configs key is a conflict");

    // 49: route v2
    var route = M.sanitizeDetailRoute({ kind: "triggers", name: "on-join", slot: "on_failure", edit: { slot: "actions", index: 2, type: "message" }, folds: { "preview-fold": true, "BAD ID": true, "x": "yes" }, testPlayer: "Steve" });
    check(route && route.slot === "on_failure" && route.edit.index === 2 && route.folds["preview-fold"] === true && Object.keys(route.folds).length === 1 && route.testPlayer === "Steve", "49a. a valid detail route is accepted and bad folds are dropped");
    check(M.sanitizeDetailRoute({ kind: "triggers", name: "x", slot: "evil", edit: { slot: "actions", index: -1, type: "m" }, testPlayer: "<b>" }).slot === null, "49b. an unknown slot is dropped");
    var oddRoute = M.sanitizeDetailRoute({ kind: "triggers", name: "x", slot: "evil", edit: { slot: "actions", index: -1, type: "m" }, testPlayer: "<b>" });
    check(oddRoute.edit === null && oddRoute.testPlayer === "", "49c. a bad edit index and a bad player name are dropped");
    check(M.sanitizeDetailRoute({ kind: "other", name: "x" }) === null && M.sanitizeDetailRoute(null) === null && M.sanitizeDetailRoute({ kind: "commands", name: "a".repeat(300) }) === null, "49d. a route for an unknown kind or a huge name is refused");
    check(M.sanitizeCollapsedFiles(["a", 3, "", "b".repeat(300), "c"]).join(",") === "a,c" && M.sanitizeCollapsedFiles("x").length === 0, "49e. collapsed files keep only short strings");

    // 50: pairing input and deadline
    var P = M.parsePairingInput;
    var tok = "abcDEF_123-xyzABC0123456789abcdefghijklmnopqrs";
    check(P("http://host:38123/#pair=" + tok) === tok && P("#pair=" + tok) === tok && P("pair=" + tok) === tok && P(tok) === tok, "50a. the printed link, the fragment and the bare token all give the token");
    check(P("  " + tok + "\n") === tok && P("(" + tok + ").") === tok && P("Here: http://h/#pair=" + tok + ".") === tok, "50b. spaces, line breaks and chat punctuation are trimmed");
    check(P("") === null && P("hello world") === null && P("javascript:alert(1)") === null && P("http://host:38123/") === null && P("short") === null && P(null) === null, "50c. text that is not a link gives nothing");
    check(P("x".repeat(3000)) === null && P("\u0000" + tok + "\u0000") === null, "50d. very long and control-character input is refused");
    check(P("my token is " + tok + " ok") === null, "50e. a token inside a sentence is not guessed");
    var start = 1000;
    M.noteSessionTiming({ sessionTtlMs: 600000, idleTimeoutMs: 900000, hardRemainingMs: 28800000 }, start);
    var dl = M.sessionDeadline();
    check(dl.binding === "session" && dl.endsAt === start + 600000, "50f. the session window is the deadline when it is shortest");
    M.noteSessionTiming({ sessionTtlMs: 1800000, idleTimeoutMs: 900000, hardRemainingMs: 28800000 }, start);
    dl = M.sessionDeadline();
    check(dl.binding === "listener" && dl.endsAt === start + 900000, "50g. the listener idle window binds when it is shorter");
    M.noteSessionTiming({ sessionTtlMs: 600000, idleTimeoutMs: 900000, hardRemainingMs: 90000 }, start);
    dl = M.sessionDeadline();
    check(dl.binding === "limit" && dl.endsAt === start + 90000, "50h. the sign-in cap binds when it is nearest");
    M.noteSessionTiming(undefined, start);
    check(M.sessionDeadline() === null, "50i. no timing from the server switches the feature off");
    M.noteSessionTiming({ sessionTtlMs: "x", idleTimeoutMs: -1, hardRemainingMs: null }, start);
    check(M.sessionDeadline() === null, "50j. malformed timing switches the feature off");
    check(M.gateRetryDelay(0) === 2000 && M.gateRetryDelay(1) === 4000 && M.gateRetryDelay(2) === 8000 && M.gateRetryDelay(3) === 15000 && M.gateRetryDelay(4) === 30000, "51a. the retry pauses grow 2, 4, 8, 15, 30 seconds");
    check(M.gateRetryDelay(11) === 30000 && M.gateRetryDelay(500) === 30000 && M.gateRetryDelay(-3) === 2000, "51b. later attempts keep the longest pause and a bad index is safe");
    check(M.GATE_RETRY_MAX === 12, "51c. the page gives up after twelve attempts");
    // "+": the server's remaining values (which include time added) win; renewal never cuts added time back.
    M.noteSessionTiming({ sessionTtlMs: 600000, idleTimeoutMs: 900000, sessionRemainingMs: 1500000, idleRemainingMs: 1800000, hardRemainingMs: 28800000 }, start);
    dl = M.sessionDeadline();
    check(dl && Math.round(dl.endsAt - start) === 1500000 && dl.binding === "session", "55a. time added with + moves the end (25 min) and the session still binds");
    M.noteSessionTiming({ sessionTtlMs: 600000, idleTimeoutMs: 900000, sessionRemainingMs: 3600000, idleRemainingMs: 1200000, hardRemainingMs: 28800000 }, start);
    dl = M.sessionDeadline();
    check(dl && Math.round(dl.endsAt - start) === 1200000 && dl.binding === "listener", "55b. the earlier of the two deadlines decides, and says which");
    M.noteSessionTiming({ sessionTtlMs: 600000, idleTimeoutMs: 900000, sessionRemainingMs: 1500000, idleRemainingMs: 1800000, hardRemainingMs: 28800000 }, start);
    M.noteSessionRenewed(start + 1000);
    dl = M.sessionDeadline();
    check(dl && Math.round(dl.endsAt - start) === 1500000, "55c. an ordinary renewal does not cut added time back to 10 minutes");
    M.noteSessionRenewed(start + 1400000);
    dl = M.sessionDeadline();
    check(dl && Math.round(dl.endsAt - start) === 1400000 + 600000, "55d. once the added time is nearly used, renewal takes over again");
    M.noteSessionTiming({ sessionTtlMs: 600000, idleTimeoutMs: 900000, sessionRemainingMs: 1500000, idleRemainingMs: 1800000, hardRemainingMs: 300000 }, start);
    dl = M.sessionDeadline();
    check(dl && Math.round(dl.endsAt - start) === 300000 && dl.binding === "limit", "55e. the sign-in cap still wins over added time");
    check(M.formatSessionTime(125000) === "2:05" && M.formatSessionTime(0) === "0:00" && M.formatSessionTime(-5) === "0:00", "50k. the countdown is formatted as m:ss and never negative");

    // M15c.4: minutes left for the draft, rounded up so the page never promises more than the server said.
    var at = M.nowMs();
    M.state.draft = { name: "x" };
    M.noteDraftRemaining(600000, at);
    check(M.draftMinutesLeft() === 10, "52a. a full draft shows 10 minutes");
    M.noteDraftRemaining(61000, at);
    check(M.draftMinutesLeft() === 2, "52b. 61 s left rounds up to 2 minutes");
    M.noteDraftRemaining(1000, at);
    check(M.draftMinutesLeft() === 1, "52c. under a minute is still shown as 1");
    M.noteDraftRemaining(0, at);
    check(M.draftMinutesLeft() === null, "52d. nothing left shows nothing");
    M.noteDraftRemaining("soon", at);
    check(M.draftMinutesLeft() === null, "52e. a malformed value is ignored");
    M.noteDraftRemaining(undefined, at);
    check(M.draftMinutesLeft() === null, "52f. an older server that sends none shows none");
    M.noteDraftRemaining(600000, at);
    M.state.draft = null;
    check(M.draftMinutesLeft() === null, "52g. with no draft there is no draft time");

    // M15d.6: the sign-in field takes a link, a token or the short code.
    var code = M.parseShortCode;
    check(code("K7M2-QX9R") === "K7M2QX9R" && code("k7m2qx9r") === "K7M2QX9R" && code(" k7m2 - qx9r ") === "K7M2QX9R", "54a. a short code is read in any case, with or without the hyphen");
    check(code("K7M2-QX9") === null && code("K7M2-QX9R2") === null && code("") === null && code(null) === null, "54b. a code of the wrong length is not one");
    check(code("K0M2-QX9R") === null && code("KOM2QX9R") === null && code("KIM2QX9R") === null && code("KUM2QX9R") === null, "54c. symbols outside the alphabet (0 O I U) are not accepted");
    check(M.parseSignIn("K7M2-QX9R").kind === "code" && M.parseSignIn("K7M2-QX9R").value === "K7M2QX9R", "54d. the field recognises a code");
    var longToken = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-abcde";
    check(M.parseSignIn(longToken).kind === "token" && M.parseSignIn(longToken).value === longToken, "54e. a bare token is still a token");
    check(M.parseSignIn("http://host:38123/#pair=" + longToken).kind === "token", "54f. a pasted link is still a token");
    check(M.parseSignIn("#pair=ABCD2345").kind === "token", "54g. an explicit pair= is a token even when it looks like a code");
    check(M.parseSignIn("hello") === null && M.parseSignIn("") === null && M.parseSignIn(5) === null, "54h. other input is refused");

    // M15c.6: only well-formed messages from another tab count.
    M.tabs.id = "aaaaaaaaaaaaaaaa";
    M.tabs.peers = Object.create(null);
    M.tabsReceive({ data: { v: 1, t: "here", id: "bbbbbbbbbbbbbbbb" } });
    check(Object.keys(M.tabs.peers).length === 1, "53a. a well-formed message from another tab adds a peer");
    M.tabsReceive({ data: { v: 1, t: "here", id: "aaaaaaaaaaaaaaaa" } });
    check(Object.keys(M.tabs.peers).length === 1, "53b. a tab ignores its own messages");
    [null, "x", 5, { v: 2, t: "here", id: "cccccccccccccccc" }, { v: 1, t: "evil", id: "cccccccccccccccc" }, { v: 1, t: "here", id: "short" },
      { v: 1, t: "here", id: "CCCCCCCCCCCCCCCC" }, { v: 1, t: "here", id: { toString: function () { return "cccccccccccccccc"; } } }].forEach(function (junk) { M.tabsReceive({ data: junk }); });
    check(Object.keys(M.tabs.peers).length === 1, "53c. malformed, unknown or oversized messages are ignored");
    M.tabsReceive({ data: { v: 1, t: "bye", id: "bbbbbbbbbbbbbbbb" } });
    check(Object.keys(M.tabs.peers).length === 0, "53d. goodbye removes the peer");
  })();

  // M17c: the Wiki reference pages are drawn from the catalogue the server builds; render each from the exported fixture.
  (function () {
    var I = w.__i18n;
    var catalogue = JSON.parse(fs.readFileSync(path.join(root, "tools", "check", "fixtures", "reference-catalog.json"), "utf8"));
    var expected = {
      commandTypes: catalogue.commandTypes.length + (catalogue.commonCommandFields.length ? 1 : 0),
      actionTypes: catalogue.actionTypes.length + ((catalogue.commonActionFields || []).length ? 1 : 0),
      events: catalogue.events.length,
      conditions: catalogue.conditions.leaves.length + catalogue.conditions.groups.length,
      // M17h: the page also lists every value a trigger run fills, and one entry for command parameters
      placeholders: catalogue.placeholders.length + (catalogue.values || []).length + ((catalogue.values || []).length ? 1 : 0)
    };
    Object.keys(expected).forEach(function (kind) {
      var entries = I.referenceEntries(kind, catalogue);
      var anchors = Object.create(null);
      entries.forEach(function (entry) { anchors[entry.anchor] = true; });
      check(entries.length === expected[kind] && Object.keys(anchors).length === entries.length, "60a. the " + kind + " page has one entry per catalogue item, each with its own anchor");
      check(entries.every(function (entry) { return /^[a-z0-9-]{1,64}$/.test(entry.anchor) && entry.title; }), "60b. " + kind + " anchors are valid Wiki anchors and every entry has a title");
    });
    var withExample = I.referenceEntries("actionTypes", catalogue).filter(function (entry) {
      return entry.body.some(function (node) { return node && node.className === "wiki-ref-example"; });
    });
    check(withExample.length === catalogue.actionTypes.length, "60c. every action type shows its example");
    // The events that need an integration (VeloAuth's and, M33, the other plugins' — the fixture is built with all of them
    // absent) carry a note, and only they do; the note is also shown on a copy whose kicked event needs one
    var isNote = function (node) { return node && node.className === "wiki-note"; };
    var marked = JSON.parse(JSON.stringify(catalogue));
    marked.events.forEach(function (event) { if (event.id === "kicked") { event.requires = "fake"; event.needsName = "Fake"; event.needsState = "absent"; } });
    var events = I.referenceEntries("events", marked);
    var shipped = I.referenceEntries("events", catalogue);
    var noted = shipped.filter(function (entry) { return entry.body.some(isNote); }).map(function (entry) { return entry.id; });
    var needing = catalogue.events.filter(function (event) { return event.requires; }).map(function (event) { return event.id; });
    check(events[0].group && events.some(function (entry) { return entry.id === "kicked" && entry.body.some(isNote); })
        && noted.length === needing.length && needing.every(function (id) { return noted.indexOf(id) >= 0; }) && noted.indexOf("veloauth_auth_success") >= 0,
      "60d. events come in their groups, and one that needs an absent integration carries a note (of the shipped events, exactly those that need one: " + noted.length + ")");
    // an event of an integration is listed under its source, so the two "Logins" groups are told apart
    var groups = shipped.map(function (entry) { return entry.group; });
    check(groups.some(function (g) { return /VeloAuth\W+Logins/.test(g); }) && groups.some(function (g) { return /Other login plugins\W+Logins/.test(g); }) && !groups.some(function (g) { return /Velocity proxy/.test(g); }),
      "60g. a non-proxy event is listed under '<source> · <group>', the proxy's under its plain group");
    check(I.referenceEntries("placeholders", catalogue).some(function (entry) { return entry.title === "%proxy_server_online:<argument>%"; }), "60e. a parameterised placeholder is written with its argument");
    var index = I.sanitizeWikiIndex({ groups: [{ id: "reference" }], pages: [
      { id: "conditions", group: "reference", status: "ready", source: "registry", kind: "conditions" },
      { id: "bogus", group: "reference", status: "ready", source: "registry", kind: "constructor" }
    ] });
    check(index.pages[0].source === "registry" && index.pages[0].kind === "conditions" && index.pages[1].source === "markdown" && index.pages[1].kind === null,
      "60f. only a known catalogue section makes a page generated; anything else falls back to Markdown");
  })();

  console.log("\nweb validation runtime check: " + passed + " passed, " + failed + " failed");
  process.exit(failed === 0 ? 0 : 1);
}, 0);
