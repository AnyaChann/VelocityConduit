"use strict";

// The Configs tab (M13c/M13e).

function hideColumns(hidden) {
   var columns = document.querySelector(".columns");
   var searchbar = document.querySelector(".searchbar");
   if (columns) columns.classList.toggle("hidden", hidden);
   if (searchbar) searchbar.classList.toggle("hidden", hidden);
   // M19c: Wiki/Backups/Configs take over this area; the draft diff panel floats over it too, so close it first.
   if (hidden && state.draftDiffOpen) closeDraftDiffPanel();
}

// ---- M13c/M13e: Configs tab ------------------------------------------------------------------
// Labels and help are translation keys; the YAML key, type and range are the stable, untranslated part.
var CONFIG_FIELD_DEFS = [
  { key: "language.default", label: "configs.field.languageDefault", group: "language", type: "language", help: "configs.field.languageDefaultHelp" },
  { key: "language.follow-client", label: "configs.field.followClient", group: "language", type: "boolean", help: "configs.field.followClientHelp" },
  { key: "state.prune-after", label: "configs.field.pruneAfter", group: "state", type: "text", placeholder: "off / 365d", help: "configs.field.pruneAfterHelp" },
  { key: "chain.max-depth", label: "configs.field.maxDepth", group: "chains", type: "number", min: 1, max: 32, step: 1, help: "configs.field.maxDepthHelp" },
  { key: "chain.max-runs", label: "configs.field.maxRuns", group: "chains", type: "number", min: 1, max: 500, step: 1, help: "configs.field.maxRunsHelp" },
  { key: "chain.retries", label: "configs.field.retries", group: "chains", type: "number", min: 0, max: 10, step: 1, help: "configs.field.retriesHelp" },
  { key: "chain.retry-delay", label: "configs.field.retryDelay", group: "chains", type: "text", placeholder: "1s", help: "configs.field.retryDelayHelp" },
  { key: "editor.backups.max-per-file", label: "configs.field.backupsPerFile", group: "backups", type: "number", min: 1, max: 100, step: 1, help: "configs.field.backupsPerFileHelp" }
];
var CONFIG_WEB_FIELDS = [
  ["enabled", "configs.web.enabled"], ["bind", "configs.web.bind"], ["port", "configs.web.port"], ["public-base-url", "configs.web.publicBaseUrl"],
  ["session-ttl", "configs.web.sessionTtl"], ["pairing-ttl", "configs.web.pairingTtl"], ["apply-ttl", "configs.web.applyTtl"],
  ["idle-timeout", "configs.web.idleTimeout"], ["allow-lan-http", "configs.web.allowLanHttp"], ["lan-hosts", "configs.web.lanHosts"],
  ["allow-insecure-http", "configs.web.allowInsecureHttp"], ["trusted-proxies", "configs.web.trustedProxies"],
  ["short-code", "configs.web.shortCode"], ["mode", "configs.web.mode"], ["relay", "configs.web.relay"]
];

function showConfigs() {
  if (!state.session) return;
  state.navigationSeq++;
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
  if (state.aboutOpen) hideAbout();
  state.configsOpen = true;
  state.recoveryReady = false;
  state.configReview = null;
  state.reviewOpen = false;
  hideReview();
  syncWorkspaceTabs();
  updateAddButton();
  saveWorkspace();
  var host = document.getElementById("configs-host");
  if (!host) return;
  host.classList.remove("hidden");
  hideColumns(true);
  host.textContent = "";
  host.appendChild(el("div", { class: "configs-loading", role: "status", "aria-busy": "true" }, [
    el("span", { class: "offscreen", text: t("configs.loading") }),
    el("div", { class: "skeleton config-skeleton", "aria-hidden": "true" }),
    el("div", { class: "skeleton config-skeleton", "aria-hidden": "true" }),
    el("div", { class: "skeleton config-skeleton", "aria-hidden": "true" })
  ]));
  api("/api/configs").then(function (snapshot) {
    if (!state.configsOpen) return;
    state.configSnapshot = snapshot;
    if (!state.configLocalDirty || !state.configValues) {
      state.configValues = Object.assign({}, snapshot.fields || {});
      if (snapshot.draft && Array.isArray(snapshot.draft.changes)) {
        snapshot.draft.changes.forEach(function (change) { state.configValues[change.key] = change.after; });
      }
      state.configLocalDirty = false;
    }
    state.configDraft = snapshot.draft || null;
    state.configReview = null;
    renderConfigs();
    ensureRecoveryOffer();
  }).catch(function (error) {
    if (!state.configsOpen) return;
    host.textContent = "";
    host.appendChild(errorBox(error && error.message ? error.message : t("configs.loadFailed"), showConfigs));
  });
}

// Configs is read-only while a Commands/Triggers draft is open. That lock comes from the /api/configs snapshot, so when
// the draft is discarded or applied (or a new one starts) while Configs is on screen, fetch the snapshot again quietly
// instead of leaving the tab locked until the person presses Refresh.
var configsLockRefreshQueued = false;
function syncConfigsDraftLock() {
  var snapshot = state.configSnapshot;
  if (!state.configsOpen || !snapshot || configsLockRefreshQueued) return;
  if (!!snapshot.hasDefinitionDraft === !!state.draft) return;
  configsLockRefreshQueued = true;
  api("/api/configs").then(function (fresh) {
    configsLockRefreshQueued = false;
    if (!state.configsOpen) return;
    state.configSnapshot = fresh;
    if (!state.configLocalDirty || !state.configValues) {
      state.configValues = Object.assign({}, fresh.fields || {});
      if (fresh.draft && Array.isArray(fresh.draft.changes)) {
        fresh.draft.changes.forEach(function (change) { state.configValues[change.key] = change.after; });
      }
      state.configLocalDirty = false;
    }
    state.configDraft = fresh.draft || null;
    var scrollY = window.scrollY;
    renderConfigs();
    window.scrollTo(0, scrollY);
  }).catch(function () { configsLockRefreshQueued = false; });
}

function hideConfigs() {
  captureRecoveryNow();
  state.configsOpen = false;
  state.recoveryReady = !!state.detail;
  if (state.recoveryOffer && state.recoveryOffer.scope === "configs") state.recoveryOffer = null;
  state.configReview = null;
  syncWorkspaceTabs();
  updateAddButton();
  var host = document.getElementById("configs-host");
  if (host) { host.classList.add("hidden"); host.textContent = ""; }
  hideColumns(false);
  syncBannerOffset(); // the Configs save bar is gone: the back-to-top button drops back down
  saveWorkspace();
}

var configWebOpen = false;

function configFieldDef(key) {
  return CONFIG_FIELD_DEFS.filter(function (field) { return field.key === key; })[0] || null;
}

function configText(value) {
  return value === null || value === undefined ? "" : String(value).trim();
}

function configShow(value) {
  var text = configText(value);
  return text === "" ? t("configs.empty") : text;
}

function configCurrentValue(key) {
  var snapshot = state.configSnapshot || {};
  var values = state.configValues || snapshot.fields || {};
  return values[key];
}

// Client-side range check for a value the person has edited. The server stays the authority; this only
// tells them what is wrong while they are still on the field.
function validateConfigField(field, value) {
  if (field.type === "number") {
    if (value === "" || value === null || value === undefined) return t("configs.error.enterWhole");
    var n = Number(value);
    if (!isFinite(n) || Math.floor(n) !== n) return t("configs.error.useWhole");
    if ((field.min != null && n < field.min) || (field.max != null && n > field.max)) {
      return t("configs.error.range", { min: field.min, max: field.max });
    }
    return "";
  }
  return configText(value) === "" ? t("configs.error.empty") : "";
}

function configEditedKeys() {
  var snapshot = state.configSnapshot;
  if (!snapshot) return [];
  var editable = snapshot.editable || {};
  var saved = snapshot.fields || {};
  return CONFIG_FIELD_DEFS.filter(function (field) {
    return editable[field.key] === true && configText(configCurrentValue(field.key)) !== configText(saved[field.key]);
  }).map(function (field) { return field.key; });
}

function configInvalidKeys() {
  return configEditedKeys().filter(function (key) {
    return validateConfigField(configFieldDef(key), configCurrentValue(key)) !== "";
  });
}

// Refresh asks first when the form holds edits that a reload would drop.
function loadConfigs() {
  function reload() {
    clearRecoveryScope("configs");
    state.configLocalDirty = false;
    state.configValues = null;
    state.configReview = null;
    state.configSnapshot = null;
    showConfigs();
  }
  if (configEditedKeys().length) {
    showConfirmDialog({
      title: t("configs.discardTitle"),
      message: t("configs.discardMessage"),
      confirmLabel: t("configs.discardConfirm"),
      cancelLabel: t("configs.keepEditing"),
      danger: true,
      onConfirm: reload
    });
    return;
  }
  reload();
}

function setConfigValue(key, value) {
  scheduleRecoveryCapture();
  if (!state.configValues) state.configValues = {};
  state.configValues[key] = value;
  state.configLocalDirty = true;
  state.configReview = null;
  var review = document.getElementById("configs-review");
  if (review) { review.classList.add("hidden"); review.textContent = ""; }
  var error = document.getElementById("configs-error");
  if (error) { error.classList.add("hidden"); error.textContent = ""; }
}

// Updates one row in place (edited marker, undo, default shortcut, inline error) so typing never loses focus.
function updateConfigField(row, field) {
  var snapshot = state.configSnapshot;
  if (!snapshot || !row || !field) return;
  if ((snapshot.editable || {})[field.key] !== true) return;
  var input = row.querySelector("input.field-input, select.field-input");
  var value = configCurrentValue(field.key);
  var saved = (snapshot.fields || {})[field.key];
  var defaults = snapshot.defaults || {};
  var edited = configText(value) !== configText(saved);
  var problem = edited ? validateConfigField(field, value) : "";
  var atDefault = configText(value) === configText(defaults[field.key]);
  row.classList.toggle("modified", edited);
  row.classList.toggle("invalid", !!problem);
  row.querySelector(".config-edited").classList.toggle("hidden", !edited);
  row.querySelector(".config-undo").classList.toggle("hidden", !edited);
  row.querySelector(".config-use-default").classList.toggle("hidden", atDefault || !snapshot.canEdit);
  row.querySelector(".config-default").textContent = atDefault
    ? t("configs.usingDefault")
    : t("configs.default", { value: configShow(defaults[field.key]) });
  var message = row.querySelector(".config-field-error");
  message.textContent = problem;
  message.classList.toggle("hidden", !problem);
  if (problem) input.setAttribute("aria-invalid", "true"); else input.removeAttribute("aria-invalid");
}

function updateConfigBar() {
  var snapshot = state.configSnapshot;
  var status = document.getElementById("configs-bar-status");
  var primary = document.getElementById("configs-review-btn");
  var undoAll = document.getElementById("configs-undo-all");
  if (!snapshot || !status || !primary) return;
  var edited = configEditedKeys().length;
  var invalid = configInvalidKeys().length;
  var text, tone = "";
  if (!snapshot.canEdit) {
    text = snapshot.hasDefinitionDraft ? t("configs.bar.locked") : t("configs.bar.readOnly");
  } else if (state.configBusy) {
    text = t("configs.bar.working");
  } else if (invalid) {
    text = tn("configs.bar.invalid", invalid);
    tone = " error";
  } else if (edited) {
    text = tn("configs.bar.unsaved", edited);
    tone = " dirty";
  } else if (state.configDraft) {
    text = t("configs.bar.savedDraft");
  } else {
    text = t("configs.bar.noChanges");
  }
  status.textContent = text;
  status.className = "configs-bar-status" + tone;
  primary.disabled = !snapshot.canEdit || state.configBusy || invalid > 0 || (!edited && !state.configDraft);
  if (undoAll) undoAll.classList.toggle("hidden", !edited || !!state.configDraft);
  syncBannerOffset();
}

function undoAllConfigEdits() {
  if (!state.configSnapshot || state.configBusy) return;
  state.configValues = Object.assign({}, state.configSnapshot.fields || {});
  state.configLocalDirty = false;
  state.configReview = null;
  clearRecoveryScope("configs");
  renderConfigs();
}

function renderConfigField(field, snapshot) {
  var defaults = snapshot.defaults || {};
  var effective = snapshot.effective || snapshot.fields || {};
  var explicit = snapshot.explicit || {};
  var editable = snapshot.editable || {};
  var saved = snapshot.fields || {};
  var supportedScalar = editable[field.key] === true;
  var id = "config-" + field.key.replace(/[^a-zA-Z0-9_-]/g, "-");
  var row = el("div", { class: "config-field", dataset: { key: field.key } });

  var copy = el("div", { class: "config-field-copy" });
  copy.appendChild(el("div", { class: "config-field-title" }, [
    el("label", { for: id, text: t(field.label) }),
    el("span", { class: "badge config-edited hidden", text: t("configs.edited") })
  ]));
  copy.appendChild(el("p", { class: "config-help", id: id + "-help", text: t(field.help) }));
  copy.appendChild(el("code", { text: field.key }));
  if (!supportedScalar) {
    var exists = explicit[field.key] === true;
    copy.appendChild(el("p", { class: "config-locked", text: exists
      ? t("configs.notScalar")
      : t("configs.absent") }));
  }

  var control = el("div", { class: "config-field-control" });
  var props = {
    id: id, class: "field-input",
    value: configCurrentValue(field.key) == null ? "" : String(configCurrentValue(field.key)),
    disabled: !snapshot.canEdit || !supportedScalar,
    "aria-describedby": id + "-help " + id + "-error"
  };
  if (field.type === "number") {
    props.type = "number"; props.min = field.min; props.max = field.max; props.step = field.step;
    props.inputmode = "numeric";
  } else {
    props.type = "text"; props.placeholder = field.placeholder || "";
    props.autocomplete = "off";
    props.spellcheck = "false";
  }
  var input;
  if (field.type === "language" || field.type === "boolean") {
    var current = configCurrentValue(field.key) == null ? "" : String(configCurrentValue(field.key));
    var choices = field.type === "boolean"
      ? [["true", t("configs.on")], ["false", t("configs.off")]]
      : (snapshot.languages || []).map(function (language) { return [language.code, language.name && language.name !== language.code ? language.name + " (" + language.code + ")" : language.code]; });
    if (current && !choices.some(function (choice) { return choice[0] === current; })) choices.push([current, current]);
    input = el("select", { id: id, class: "field-input", disabled: props.disabled, "aria-describedby": props["aria-describedby"] },
      choices.map(function (choice) { return el("option", { value: choice[0], text: choice[1] }); }));
    input.value = current;
  } else {
    input = el("input", props);
  }

  function apply(raw) {
    var next = field.type === "number" ? (raw === "" ? "" : Number(raw)) : raw;
    setConfigValue(field.key, next);
    updateConfigField(row, field);
    updateConfigBar();
  }
  if (snapshot.canEdit && supportedScalar) {
    input.addEventListener(input.tagName === "SELECT" ? "change" : "input", function () { apply(input.value); });
  }

  var inputRow = el("div", { class: "config-input-row" }, [input]);
  inputRow.appendChild(el("button", {
    type: "button", class: "link config-undo hidden", text: t("configs.undo"),
    title: t("configs.undoTitle", { value: configShow(saved[field.key]) }),
    onclick: function () { input.value = saved[field.key] == null ? "" : String(saved[field.key]); apply(input.value); input.focus(); }
  }));
  control.appendChild(inputRow);
  control.appendChild(el("p", { class: "config-field-error hidden", id: id + "-error" }));

  var defaultText = defaults[field.key] == null ? "" : String(defaults[field.key]);
  var meta = el("div", { class: "config-meta" }, [
    el("span", { class: "config-default", text: t("configs.default", { value: configShow(defaultText) }) }),
    el("button", {
      type: "button", class: "config-inline-btn config-use-default hidden", text: t("configs.useDefault"),
      title: t("configs.useDefaultTitle", { value: configShow(defaultText) }),
      onclick: function () { input.value = defaultText; apply(input.value); input.focus(); }
    })
  ]);
  // The effective value only needs mentioning when it is not simply what the field already shows.
  if (configText(effective[field.key]) !== configText(saved[field.key])) {
    meta.appendChild(el("span", { class: "config-effective", text: t("configs.effective", { value: configShow(effective[field.key]) }) }));
  }
  control.appendChild(meta);

  row.appendChild(copy);
  row.appendChild(control);
  return row;
}

function renderConfigGroup(title, description, fields, snapshot) {
  var group = el("section", { class: "config-group" });
  group.appendChild(el("div", { class: "config-group-head" }, [
    el("h3", { text: title }),
    el("p", { text: description })
  ]));
  var body = el("div", { class: "config-fields" });
  fields.forEach(function (field) { body.appendChild(renderConfigField(field, snapshot)); });
  group.appendChild(body);
  return group;
}

// Connection and security keys are reference only, so they sit in a collapsed section instead of a wall of disabled inputs.
function renderReadOnlyWebGroup(snapshot) {
  var group = el("details", { class: "config-group config-readonly" });
  if (configWebOpen) group.setAttribute("open", "");
  group.addEventListener("toggle", function () { configWebOpen = group.open; });
  group.appendChild(el("summary", null, [
    el("h3", { text: t("configs.group.web") }),
    el("span", { class: "badge", text: t("configs.readOnlyBadge") })
  ]));
  var body = el("div", { class: "config-readonly-body" });
  body.appendChild(el("p", { text: t("configs.webIntro") }));
  var web = snapshot.web || {};
  var list = el("dl", { class: "config-readonly-list" });
  CONFIG_WEB_FIELDS.forEach(function (item) {
    var key = item[0], label = t(item[1]);
    var value = web[key];
    if (Array.isArray(value)) value = value.length ? value.join(", ") : t("configs.none");
    if (value === "") value = t("configs.notSet");
    list.appendChild(el("dt", null, [
      el("span", { text: label }),
      el("code", { text: "editor.web." + key })
    ]));
    list.appendChild(el("dd", { class: "mono", text: value == null ? t("configs.defaultValue") : String(value) }));
  });
  body.appendChild(list);
  body.appendChild(el("p", { class: "muted small", text: t("configs.webServerEnforced") }));
  group.appendChild(body);
  return group;
}

// The sign-in section (first in the tab): who is signed in, with which permissions, how this page reaches the proxy and
// how long the session lasts. Read only: it shows GET /api/session and the session clock, and writes nothing to config.yaml.
function sessionSpan(ms) {
  var minutes = Math.max(0, Math.round(ms / 60000));
  var hours = Math.floor(minutes / 60);
  return hours > 0 ? hours + "h " + (minutes % 60 < 10 ? "0" : "") + (minutes % 60) + "m" : minutes + "m";
}

function renderSessionGroup() {
  var body = state.session;
  if (!body || !state.actor) return null;
  var actor = state.actor;
  var group = el("section", { class: "config-group config-session", "aria-labelledby": "config-session-title" });
  group.appendChild(el("div", { class: "config-session-head" }, [
    el("h3", { id: "config-session-title", text: t("configs.session.title") }),
    el("span", { class: "badge", text: t("configs.readOnlyBadge") })
  ]));
  group.appendChild(el("p", { class: "muted", text: t("configs.session.intro") }));
  var list = el("dl", { class: "config-readonly-list config-session-list" });
  function row(label, value, mono) {
    list.appendChild(el("dt", { text: label }));
    list.appendChild(el("dd", { class: mono ? "mono" : "", text: value }));
  }
  row(t("configs.session.who"), actor.console ? t("configs.session.console") : t("configs.session.player", { id: String(actor.id || "?") }));
  var names = { "velocityconduit.editor.browse": t("configs.session.perm.browse"), "velocityconduit.editor.edit": t("configs.session.perm.edit"),
    "velocityconduit.editor.privileged": t("configs.session.perm.privileged") };
  var held = (state.permissions || []).map(function (node) { return names[node] || node; });
  row(t("configs.session.permissions"), held.length ? held.join(", ") : t("configs.none"));
  var connection = body.connection || {};
  if (connection.via) {
    var address = { address: connection.address || "" };
    row(t("configs.session.connection"), connection.via === "relay" ? t("configs.session.viaRelay", address) : t("configs.session.viaLocal", address));
  }
  var timing = body.timing || {};
  // Wall-clock times (Date.now) here; the session clock's deadline below is on nowMs(), and the two never mix.
  var received = state.sessionReceivedAt || Date.now();
  if (typeof timing.signedInAgoMs === "number") {
    var at = received - timing.signedInAgoMs;
    var clock;
    try { clock = new Date(at).toLocaleTimeString(I18N.locale, { hour: "2-digit", minute: "2-digit" }); } catch (e) { clock = ""; }
    row(t("configs.session.signedIn"), t("configs.session.signedInAt", { time: clock, ago: sessionSpan(Date.now() - at) }));
  }
  var deadline = typeof sessionDeadline === "function" ? sessionDeadline() : null;
  if (deadline) row(t("configs.session.ends"), t("configs.session.endsValue", { time: sessionSpan(deadline.endsAt - nowMs()) }));
  if (typeof timing.maxLifetimeMs === "number" && typeof timing.hardRemainingMs === "number") {
    var hardLeft = timing.hardRemainingMs - (Date.now() - received);
    row(t("configs.session.limit"), t("configs.session.limitValue", { hours: Math.round(timing.maxLifetimeMs / 3600000), time: sessionSpan(hardLeft) }));
  }
  group.appendChild(list);
  group.appendChild(el("div", { class: "config-session-actions" }, [
    withIcon(el("button", { type: "button", class: "link btn-sm", text: t("configs.session.extend"), onclick: function () { staySignedIn(); setTimeout(renderConfigs, 600); } }), "clock"),
    withIcon(el("button", { type: "button", class: "link btn-sm", text: t("session.signOut"), onclick: logout }), "signOut")
  ]));
  return group;
}

var configIntegrationsOpen = false;

// M16f: a read-only list of the integrations (the proxy itself and other plugins such as VeloAuth). Nothing here can
// be changed from the browser; the on/off setting lives in config.yaml (integrations.<id>) and needs a restart.
function renderIntegrationsGroup(snapshot) {
  var rows = Array.isArray(snapshot.integrations) ? snapshot.integrations : [];
  var group = el("details", { class: "config-group config-readonly config-integrations" });
  if (configIntegrationsOpen) group.setAttribute("open", "");
  group.addEventListener("toggle", function () { configIntegrationsOpen = group.open; });
  group.appendChild(el("summary", null, [
    el("h3", { text: t("configs.group.integrations") }),
    el("span", { class: "badge", text: t("configs.readOnlyBadge") })
  ]));
  var body = el("div", { class: "config-readonly-body" });
  body.appendChild(el("p", { text: t("configs.integrationsIntro") }));
  var stateLabels = {
    active: t("configs.integrationState.active"),
    absent: t("configs.integrationState.absent"),
    incompatible: t("configs.integrationState.incompatible"),
    failed: t("configs.integrationState.failed"),
    disabled: t("configs.integrationState.disabled")
  };
  if (!rows.length) {
    body.appendChild(el("p", { class: "muted", text: t("configs.integrationsNone") }));
  } else {
    var list = el("dl", { class: "config-readonly-list" });
    rows.forEach(function (row) {
      var state = String(row.state || "absent");
      var title = el("span", { text: String(row.name || row.id) });
      list.appendChild(el("dt", null, row.kind === "proxy" ? [title] : [title, el("code", { text: "integrations." + String(row.id) })]));
      var cell = el("dd", { class: "integration-cell" });
      var line = el("span", { class: "integration-state" }, [
        el("span", { class: "badge integration-badge " + (state === "active" ? "ok" : (state === "failed" || state === "incompatible" ? "err" : "off")), text: stateLabels[state] || state })
      ]);
      if (row.version) line.appendChild(el("span", { class: "mono", text: " " + String(row.version) }));
      cell.appendChild(line);
      if (row.reason && state !== "active") cell.appendChild(el("span", { class: "muted small", text: String(row.reason) }));
      if (Array.isArray(row.provides) && row.provides.length) {
        cell.appendChild(el("span", { class: "small", text: t("configs.integrationProvides", { names: row.provides.join(", ") }) }));
      }
      if (row.dependents > 0) {
        var names = Array.isArray(row.dependentNames) ? row.dependentNames.join(", ") : "";
        cell.appendChild(el("span", { class: "small", text: tn("configs.integrationDependents", row.dependents, { names: names }) }));
      }
      if (row.errors > 0) cell.appendChild(el("span", { class: "small", text: tn("configs.integrationErrors", row.errors) }));
      list.appendChild(cell);
    });
    body.appendChild(list);
  }
  body.appendChild(el("p", { class: "muted small", text: t("configs.integrationsRestart") }));
  group.appendChild(body);
  return group;
}

function renderConfigReview(review) {
  var host = document.getElementById("configs-review");
  if (!host) return;
  host.textContent = "";
  host.classList.remove("hidden");
  var changes = review.changes || [];
  host.appendChild(el("h3", { id: "configs-review-title", tabindex: "-1", text: tn("configs.review.title", changes.length) }));
  host.appendChild(el("p", { class: "muted", text: t("configs.review.intro") }));
  var list = el("ul", { class: "config-change-list" });
  changes.forEach(function (change) {
    var def = configFieldDef(change.key);
    list.appendChild(el("li", null, [
      el("div", { class: "config-change-key" }, [
        el("strong", { text: def ? t(def.label) : change.key }),
        el("code", { text: change.key })
      ]),
      el("div", { class: "config-change-diff" }, [
        el("del", { text: configShow(change.before) }),
        el("span", { class: "config-change-arrow", "aria-hidden": "true", text: "→" }),
        el("ins", { text: configShow(change.after) })
      ])
    ]));
  });
  host.appendChild(list);
  if (review.warning) host.appendChild(el("div", { class: "config-banner warn", text: t("configs.reviewReadOnly") }));
  var actions = el("div", { class: "configs-actions" });
  actions.appendChild(el("button", { type: "button", class: "link", text: t("configs.review.back"), onclick: function () {
    state.configReview = null; renderConfigs();
  }}));
  actions.appendChild(el("button", { type: "button", class: "primary", text: t("configs.review.confirm"), disabled: !state.canEdit || state.configBusy, onclick: applyConfigDraft }));
  host.appendChild(actions);
}

function focusConfigReview() {
  var title = document.getElementById("configs-review-title");
  if (!title) return;
  title.focus({ preventScroll: true });
  var host = document.getElementById("configs-review");
  if (host && host.scrollIntoView) host.scrollIntoView({ block: "start" });
}

function renderConfigs() {
  var host = document.getElementById("configs-host");
  var snapshot = state.configSnapshot;
  if (!host || !state.configsOpen || !snapshot) return;
  host.textContent = "";

  var head = el("div", { class: "configs-head" });
  var heading = el("div");
  heading.appendChild(el("h2", { text: t("configs.title") }));
  heading.appendChild(el("p", { text: t("configs.intro") }));
  head.appendChild(heading);
  head.appendChild(withIcon(el("button", { type: "button", class: "link", text: t("configs.refresh"), disabled: state.configBusy, onclick: loadConfigs }), "refresh"));
  host.appendChild(head);

  // Anything that explains why the page is locked or unhealthy comes first, before the person starts editing.
  if (Array.isArray(snapshot.diagnostics) && snapshot.diagnostics.length) {
    var diagnostics = el("div", { class: "config-banner " + (snapshot.hasErrors ? "error" : "warn"), role: "status" });
    diagnostics.appendChild(el("strong", { text: snapshot.hasErrors ? t("configs.diag.errors") : t("configs.diag.title") }));
    var lines = el("ul");
    var diagnosticLines = Array.isArray(snapshot.diagnosticTexts) && snapshot.diagnosticTexts.length === snapshot.diagnostics.length
      ? snapshot.diagnosticTexts.map(function (row, index) {
          var english = String(snapshot.diagnostics[index]);
          var message = diagText(row && row.text, null);
          return message === null ? english : (row.where ? row.where + ": " : "") + message;
        })
      : snapshot.diagnostics;
    diagnosticLines.join("\n").split("\n").forEach(function (line) {
      if (line.trim()) lines.appendChild(el("li", { text: line }));
    });
    diagnostics.appendChild(lines);
    host.appendChild(diagnostics);
  }
  if (snapshot.hasDefinitionDraft) {
    host.appendChild(el("div", { class: "config-banner", text: t("configs.banner.definitionDraft") }));
  } else if (!snapshot.canEditPermission) {
    host.appendChild(el("div", { class: "config-banner", text: t("configs.banner.readOnly") }));
  } else if (state.configDraft && !state.configReview) {
    host.appendChild(el("div", { class: "config-banner", text: t("configs.banner.savedDraft") }));
  }

  var signIn = renderSessionGroup();
  if (signIn) host.appendChild(signIn);

  host.appendChild(el("section", { id: "configs-review", class: "configs-review hidden", "aria-labelledby": "configs-review-title" }));

  var reviewing = !!state.configReview;
  var grid = el("div", { class: "configs-grid" + (reviewing ? " is-reviewing" : "") });
  function fieldsIn(group) { return CONFIG_FIELD_DEFS.filter(function (f) { return f.group === group; }); }
  grid.appendChild(renderConfigGroup(t("configs.group.language"), t("configs.group.languageHelp"), fieldsIn("language"), snapshot));
  grid.appendChild(renderConfigGroup(t("configs.group.state"), t("configs.group.stateHelp"), fieldsIn("state"), snapshot));
  grid.appendChild(renderConfigGroup(t("configs.group.chains"), t("configs.group.chainsHelp"), fieldsIn("chains"), snapshot));
  grid.appendChild(renderConfigGroup(t("configs.group.backups"), t("configs.group.backupsHelp"), fieldsIn("backups"), snapshot));
  grid.appendChild(renderReadOnlyWebGroup(snapshot));
  grid.appendChild(renderIntegrationsGroup(snapshot));
  if (reviewing) { grid.setAttribute("inert", ""); grid.setAttribute("aria-hidden", "true"); }
  host.appendChild(grid);

  host.appendChild(el("p", { class: "configs-footnote muted small", text: t("configs.formatFootnote") }));

  // The dock stays in view while scrolling a long form, so Review is always one click away and server errors are never off-screen.
  var actions = el("div", { class: "configs-actions" });
  if (state.configDraft) {
    actions.appendChild(el("button", { type: "button", class: "link danger", text: t("configs.discardDraft"), disabled: state.configBusy || !snapshot.canEdit, onclick: discardConfigDraft }));
  }
  actions.appendChild(el("button", { id: "configs-undo-all", type: "button", class: "link btn-sm hidden", text: t("configs.undoAll"), disabled: state.configBusy, onclick: undoAllConfigEdits }));
  actions.appendChild(withIcon(el("button", { id: "configs-review-btn", type: "button", class: "primary btn-sm", text: state.configDraft ? t("configs.reviewDraft") : t("configs.reviewApply"), onclick: prepareConfigReview }), "review"));
  host.appendChild(el("div", { class: "configs-dock" }, [
    el("div", { id: "configs-error", class: "config-banner error configs-error hidden", role: "alert" }),
    el("div", { id: "configs-bar", class: "configs-bar" + (reviewing ? " hidden" : "") }, [
      el("span", { id: "configs-bar-status", class: "configs-bar-status", role: "status" }),
      actions
    ])
  ]));

  Array.prototype.forEach.call(host.querySelectorAll(".config-field[data-key]"), function (row) {
    updateConfigField(row, configFieldDef(row.dataset.key));
  });
  updateConfigBar();
  if (reviewing) renderConfigReview(state.configReview);
  if (state.recoveryOffer && state.recoveryOffer.scope === "configs") renderRecoveryBanner();
}

function showConfigError(message) {
  var host = document.getElementById("configs-error");
  if (!host) { toast(message, "error"); return; }
  host.textContent = message || t("configs.error.generic");
  host.classList.remove("hidden");
}

function prepareConfigReview() {
  if (!state.configSnapshot || state.configBusy || !state.configSnapshot.canEdit) return;
  var changes = {};
  var staleError = document.getElementById("configs-error");
  if (staleError) { staleError.classList.add("hidden"); staleError.textContent = ""; }
  CONFIG_FIELD_DEFS.forEach(function (field) {
    // Absent or non-scalar keys cannot be edited here, so an empty value for them must not block the review.
    if ((state.configSnapshot.editable || {})[field.key] !== true) return;
    var next = state.configValues ? state.configValues[field.key] : state.configSnapshot.fields[field.key];
    var current = state.configSnapshot.fields[field.key];
    if (field.type === "number") {
      if (next === "" || next === null || next === undefined || !isFinite(Number(next)) || Math.floor(Number(next)) !== Number(next)) {
        showConfigError(t("configs.error.keyWhole", { key: field.key }));
        return;
      }
      next = Number(next);
    } else {
      next = String(next == null ? "" : next).trim();
      if (!next) { showConfigError(t("configs.error.keyEmpty", { key: field.key })); return; }
    }
    var same = String(next) === String(current);
    if (field.type === "boolean") next = next === "true";
    if (!same) changes[field.key] = next;
  });
  if (document.getElementById("configs-error") && !document.getElementById("configs-error").classList.contains("hidden")) return;
  if (!Object.keys(changes).length && !state.configDraft) {
    toast(t("configs.noChanges"), "info");
    return;
  }
  state.configBusy = true;
  renderConfigs();
  var create = Object.keys(changes).length
    ? api("/api/configs/draft", { method: "POST", body: { fingerprint: state.configSnapshot.fingerprint, changes: changes } })
    : Promise.resolve(state.configDraft);
  create.then(function (draft) {
    state.configDraft = draft || state.configDraft;
    return api("/api/configs/review", { method: "POST", body: {} });
  }).then(function (review) {
    state.configDraft = { revision: review.revision, fingerprint: review.fingerprint, changes: review.changes };
    state.configReview = review;
    state.configBusy = false;
    renderConfigs();
    focusConfigReview();
  }).catch(function (error) {
    state.configBusy = false;
    if (error && error.status === 409) state.configReview = null;
    renderConfigs();
    showConfigError(error && error.message ? error.message : t("configs.error.review"));
  });
}

function applyConfigDraft() {
  if (!state.configReview || state.configBusy) return;
  state.configBusy = true;
  renderConfigs();
  api("/api/configs/apply", { method: "POST", body: {
    confirmed: true, revision: state.configReview.revision, reviewToken: state.configReview.reviewToken
  }}).then(function (body) {
    state.configBusy = false;
    if (!body.saved) {
      state.configReview = null;
      renderConfigs();
      var detail = (body.error ? diagText(body.errorText, body.error) : "") || t("configs.error.notSaved");
      if (Array.isArray(body.diagnostics) && body.diagnostics.length) {
        detail += "\n" + body.diagnostics.map(function (line, index) {
          return diagText((body.diagnosticTexts || [])[index], String(line));
        }).join("\n");
      }
      if (body.warning) detail += "\n" + diagText(body.warningText, body.warning);
      showConfigError(detail);
      return;
    }
    state.configSnapshot = body.snapshot;
    state.configValues = Object.assign({}, body.snapshot.fields || {});
    state.configDraft = null;
    state.configReview = null;
    state.configLocalDirty = false;
    clearRecoveryScope("configs");
    renderConfigs();
    toast(t("configs.saved"), "success");
  }).catch(function (error) {
    state.configBusy = false;
    state.configReview = null;
    renderConfigs();
    showConfigError(error && error.message ? error.message : t("configs.error.apply"));
  });
}

function discardConfigDraft() {
  if (state.configBusy) return;
  state.configBusy = true;
  api("/api/configs/discard", { method: "POST", body: {} }).then(function () {
    state.configBusy = false;
    state.configDraft = null;
    state.configReview = null;
    state.configValues = Object.assign({}, state.configSnapshot && state.configSnapshot.fields || {});
    state.configLocalDirty = false;
    clearRecoveryScope("configs");
    renderConfigs();
    toast(t("configs.discarded"), "info");
  }).catch(function (error) {
    state.configBusy = false;
    renderConfigs();
    showConfigError(error && error.message ? error.message : t("configs.error.discard"));
  });
}
