"use strict";

// The Configs tab (M13c/M13e). At the left the line goes down through the parts, lit as far as the one that is read; beside them each
// setting is one row: what it is, and its control. A part that holds a change says so on the line.

function hideColumns(hidden) {
   var columns = document.querySelector(".columns");
   if (columns) columns.classList.toggle("hidden", hidden);
   // M19c: Wiki/Backups/Configs take over this area; the draft diff panel floats over it too, so close it first.
   if (hidden && state.draftDiffOpen) closeDraftDiffPanel();
}

// ---- M13c/M13e: Configs tab ------------------------------------------------------------------
// Labels and help are translation keys; the YAML key, type and range are the stable, untranslated part.
var CONFIG_FIELD_DEFS = [
  { key: "language.default", label: "configs.field.languageDefault", group: "language", type: "language", help: "configs.field.languageDefaultHelp" },
  { key: "language.follow-client", label: "configs.field.followClient", group: "language", type: "boolean", help: "configs.field.followClientHelp" },
  { key: "editor.look.colors.normal", label: "configs.field.lookNormal", group: "look", type: "colours", state: "normal", placeholder: "auto", help: "configs.field.lookNormalHelp" },
  { key: "editor.look.colors.warning", label: "configs.field.lookWarning", group: "look", type: "colours", state: "warning", placeholder: "auto", help: "configs.field.lookWarningHelp" },
  { key: "editor.look.colors.critical", label: "configs.field.lookCritical", group: "look", type: "colours", state: "critical", placeholder: "auto", help: "configs.field.lookCriticalHelp" },
  { key: "editor.look.grow-time", label: "configs.field.lookGrowTime", group: "look", type: "growth", placeholder: "2.5s", help: "configs.field.lookGrowTimeHelp" },
  { key: "editor.look.animations", label: "configs.field.lookAnimations", group: "look", type: "boolean", help: "configs.field.lookAnimationsHelp" },
  { key: "editor.look.sliding", label: "configs.field.lookSliding", group: "look", type: "boolean", help: "configs.field.lookSlidingHelp" },
  { key: "editor.look.game-pictures", label: "configs.field.lookPictures", group: "look", type: "boolean", help: "configs.field.lookPicturesHelp" },
  { key: "state.prune-after", label: "configs.field.pruneAfter", group: "state", type: "text", placeholder: "off / 365d", help: "configs.field.pruneAfterHelp" },
  { key: "state.keep-runs", label: "configs.field.keepRuns", group: "state", type: "text", placeholder: "30d", help: "configs.field.keepRunsHelp" },
  { key: "chain.max-depth", label: "configs.field.maxDepth", group: "chains", type: "number", min: 1, max: 1000, step: 1, help: "configs.field.maxDepthHelp" },
  { key: "chain.max-runs", label: "configs.field.maxRuns", group: "chains", type: "number", min: 0, max: 100000, step: 1, none: "configs.field.maxRunsNone", help: "configs.field.maxRunsHelp" },
  { key: "chain.retries", label: "configs.field.retries", group: "chains", type: "number", min: 0, max: 100, step: 1, help: "configs.field.retriesHelp" },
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
  if (state.overviewOpen) hideOverview();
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
    if (snapshot.look) applyLook(snapshot.look); // it may have been changed since this page was opened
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
  if (!!snapshot.hasDefinitionDraft === !!(state.draft && state.draft.changed !== false)) return;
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

// To one setting, from wherever one is (jump.js)
var configAim = null;
function openConfigField(key) {
  configAim = key;
  if (state.configsOpen && state.configSnapshot) { configFind = ""; aimConfigField(); } else showConfigs();
}
function aimConfigField() {
  var find = document.getElementById("configs-find"), row = configAim && document.querySelector('.config-field[data-key="' + configAim + '"]');
  if (!row) return;
  configAim = null;
  if (find && find.value) { find.value = ""; siftConfigs(); }
  row.scrollIntoView({ block: "center" });
  flash(row);
  var control = row.querySelector(".config-field-control :is(button, input, select):not(:disabled)");
  if (control) control.focus({ preventScroll: true });
}

function hideConfigs() {
  captureRecoveryNow();
  state.configsOpen = false;
  state.recoveryReady = !!state.detail;
  if (state.recoveryOffer && state.recoveryOffer.scope === "configs") state.recoveryOffer = null;
  state.configReview = null;
  configFind = "";
  syncWorkspaceTabs();
  updateAddButton();
  var host = document.getElementById("configs-host");
  if (host) { host.classList.add("hidden"); host.textContent = ""; }
  hideColumns(false);
  syncBannerOffset(); // the Configs save bar is gone: the back-to-top button drops back down
  saveWorkspace();
}

var configFind = ""; // what the search over the parts holds
var configRead = { part: null, hold: null }; // the part that is read, and one that was pressed, until the page is there

function configFieldDef(key) {
  return CONFIG_FIELD_DEFS.filter(function (field) { return field.key === key; })[0] || null;
}

function configText(value) {
  return value === null || value === undefined ? "" : String(value).trim();
}

function configShow(value) {
  var text = configText(value);
  return text === "" ? t("configs.empty") : text === "true" ? t("configs.on") : text === "false" ? t("configs.off") : text;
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
  if (configText(value) === "") return t("configs.error.empty");
  return field.group === "look" && field.type !== "boolean" ? lookProblem(field, value) : "";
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
  var input = row.querySelector(".config-input");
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
  row.querySelector(".config-default").classList.toggle("hidden", atDefault); // nothing to say about what is as it comes
  var message = row.querySelector(".config-field-error");
  message.textContent = problem;
  message.classList.toggle("hidden", !problem);
  if (problem) input.setAttribute("aria-invalid", "true"); else input.removeAttribute("aria-invalid");
}

// How many changes each part holds, beside its name, and its ring
function markConfigParts() {
  var edited = {}, here = true;
  configEditedKeys().forEach(function (key) { var group = configFieldDef(key).group; edited[group] = (edited[group] || 0) + 1; });
  Array.prototype.forEach.call(document.querySelectorAll(".config-part"), function (one) {
    var part = one.dataset.part, many = edited[part] || 0, now = part === configRead.part, own = document.querySelector("#config-part-" + part + " > .ln-head > .ln-knot");
    one.querySelector(".config-part-count").textContent = many || "";
    one.querySelector(".ln-knot").setAttribute("data-kind", many ? "pin" : here ? "end" : "plain");
    if (own) own.setAttribute("data-kind", many ? "pin" : "end");
    if (here) one.setAttribute("data-goes", ""); else one.removeAttribute("data-goes");
    one.classList.toggle("is-now", now);
    if (now) one.querySelector(".config-part-name").setAttribute("aria-current", "true"); else one.querySelector(".config-part-name").removeAttribute("aria-current");
    if (now) here = false;
  });
  drawPageLanes();
}

// Which part is read: the last one that begins in the upper third of the window, or at the end of the page the last one
function readConfigPart() {
  if (!state.configsOpen) return;
  var shown = Array.prototype.filter.call(document.querySelectorAll(".config-group"), function (one) { return one.offsetHeight > 0; }), now = shown[0];
  if (!now) return;
  shown.forEach(function (one) { if (one.getBoundingClientRect().top < window.innerHeight * .35) now = one; });
  if (window.scrollY > 4 && window.innerHeight + window.scrollY >= document.documentElement.scrollHeight - 4) now = shown[shown.length - 1];
  now = configRead.hold || now.dataset.part;
  if (now === configRead.part && document.querySelector(".config-part.is-now")) return;
  configRead.part = now;
  markConfigParts();
}

// The settings that the search names, by their name, their key and what is said about them; all of a part whose name it is
function siftConfigs() {
  var words = configFind.trim().toLocaleLowerCase(), any = false;
  function holds(node) { return node.textContent.toLocaleLowerCase().indexOf(words) >= 0; }
  Array.prototype.forEach.call(document.querySelectorAll(".config-group"), function (group) {
    var all = holds(group.querySelector("h3")), some = false;
    Array.prototype.forEach.call(group.querySelectorAll(".config-field, .config-readonly-list > dt"), function (row) {
      var value = row.tagName === "DT" ? row.nextElementSibling : null, hit = all || holds(row) || !!value && holds(value);
      row.classList.toggle("hidden", !hit);
      if (value) value.classList.toggle("hidden", !hit);
      some = some || hit;
    });
    group.classList.toggle("hidden", !some);
    document.querySelector('.config-part[data-part="' + group.dataset.part + '"]').classList.toggle("is-out", !some);
    any = any || some;
  });
  document.getElementById("configs-none").classList.toggle("hidden", any);
  readConfigPart();
  drawPageLanes();
}

function renderConfigOutline(groups) {
  var find = el("input", { type: "search", id: "configs-find", class: "ln-find", maxlength: String(SEARCH_MAX_LENGTH), placeholder: t("configs.find"), "aria-label": t("configs.find"), "aria-keyshortcuts": "/", autocomplete: "off", spellcheck: "false" });
  find.value = configFind;
  find.addEventListener("input", function () { configFind = find.value; siftConfigs(); });
  find.addEventListener("keydown", function (event) {
    if (event.key !== "Escape") return;
    event.preventDefault();
    event.stopPropagation();
    if (find.value) { find.value = configFind = ""; siftConfigs(); } else find.blur();
  });
  var parts = groups.map(function (group) {
    var part = group.dataset.part, name = el("button", { type: "button", class: "config-part-name", text: group.querySelector("h3").textContent, onclick: function () {
      if (group.classList.contains("hidden")) { find.value = configFind = ""; siftConfigs(); }
      configRead.hold = part;
      group.scrollIntoView({ block: "start", behavior: scrollBehavior() });
      readConfigPart();
      setTimeout(function () { configRead.hold = null; }, 900);
    } });
    return laneStop(knot("plain"), [name, el("span", { class: "config-part-count" })], null, { class: "config-part", dataset: { part: part } });
  });
  return el("nav", { class: "config-outline", "aria-label": t("configs.title") }, [
    el("div", { class: "config-tools" }, [find, laneTool("refresh", t("configs.refresh"), loadConfigs, { id: "configs-refresh", disabled: state.configBusy })]),
    lane("through", parts)
  ]);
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
  primary.classList.toggle("hidden", !snapshot.canEdit);
  primary.disabled = !snapshot.canEdit || state.configBusy || invalid > 0 || (!edited && !state.configDraft);
  if (undoAll) undoAll.classList.toggle("hidden", !edited || !!state.configDraft);
  // with nothing to say there is no bar
  document.querySelector(".configs-dock").classList.toggle("is-idle", !edited && !state.configDraft && !state.configBusy && document.getElementById("configs-error").classList.contains("hidden"));
  markConfigParts();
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
    el("span", { class: "config-edited hidden", title: t("configs.edited") }, [el("span", { class: "offscreen", text: t("configs.edited") })]),
    el("code", { class: "config-key", text: field.key })
  ]));
  copy.appendChild(el("p", { class: "config-help", id: id + "-help", text: t(field.help) }));
  if (!supportedScalar) {
    var exists = explicit[field.key] === true;
    copy.appendChild(el("p", { class: "config-locked", text: exists
      ? t("configs.notScalar")
      : t("configs.absent") }));
  }

  var control = el("div", { class: "config-field-control" });
  var props = {
    id: id, class: "field-input config-input",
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
  if (field.type === "boolean") {
    input = el("button", { id: id, type: "button", class: "switch config-input config-switch", role: "switch", disabled: props.disabled, "aria-describedby": props["aria-describedby"] },
      [el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })])]);
  } else if (field.type === "language") {
    var current = configCurrentValue(field.key) == null ? "" : String(configCurrentValue(field.key));
    var choices = (snapshot.languages || []).map(function (language) { return [language.code, language.name && language.name !== language.code ? language.name + " (" + language.code + ")" : language.code]; });
    if (current && !choices.some(function (choice) { return choice[0] === current; })) choices.push([current, current]);
    input = el("select", { id: id, class: "field-input config-input", disabled: props.disabled, "aria-describedby": props["aria-describedby"] },
      choices.map(function (choice) { return el("option", { value: choice[0], text: choice[1] }); }));
    input.value = current;
  } else {
    input = el("input", props);
  }

  function put(value) {
    if (field.type !== "boolean") { input.value = value; return; }
    input.classList.toggle("on", value === "true");
    input.setAttribute("aria-checked", String(value === "true"));
  }
  if (field.type === "boolean") put(props.value);

  var usable = snapshot.canEdit && supportedScalar, extras = null; // what shows the value besides its text
  function apply(raw) {
    var next = field.type === "number" ? (raw === "" ? "" : Number(raw)) : raw;
    setConfigValue(field.key, next);
    if (extras) extras(raw);
    updateConfigField(row, field);
    updateConfigBar();
  }
  if (usable && field.type === "boolean") input.addEventListener("click", function () { var on = String(input.getAttribute("aria-checked") !== "true"); put(on); apply(on); });
  else if (usable) {
    input.addEventListener(input.tagName === "SELECT" ? "change" : "input", function () { apply(input.value); });
  }

  var inputRow = el("div", { class: "config-input-row" }, [input]);
  inputRow.appendChild(el("button", {
    type: "button", class: "link config-undo hidden", text: t("configs.undo"),
    title: t("configs.undoTitle", { value: configShow(saved[field.key]) }),
    onclick: function () { var was = saved[field.key] == null ? "" : String(saved[field.key]); put(was); apply(was); input.focus(); }
  }));
  control.appendChild(inputRow);
  control.appendChild(el("p", { class: "config-field-error hidden", id: id + "-error" }));

  if (field.none) { // 0 stands for something else than a number: say so beside it
    var none = el("span", { class: "config-none", text: t(field.none) });
    inputRow.insertBefore(none, input.nextSibling);
    extras = function (value) { none.classList.toggle("hidden", String(value).trim() !== "0"); };
    extras(input.value);
  }

  if (field.type === "colours" || field.type === "growth") {
    extras = lookExtras(field, inputRow, control, input, usable, function (text) { input.value = text; apply(text); });
    extras(input.value);
  }

  var defaultText = defaults[field.key] == null ? "" : String(defaults[field.key]);
  var meta = el("div", { class: "config-meta" }, [
    el("span", { class: "config-default", text: t("configs.default", { value: configShow(defaultText) }) }),
    el("button", {
      type: "button", class: "config-inline-btn config-use-default hidden", text: t("configs.useDefault"),
      title: t("configs.useDefaultTitle", { value: configShow(defaultText) }),
      onclick: function () { put(defaultText); apply(defaultText); input.focus(); }
    })
  ]);
  // The effective value only needs mentioning when it is not simply what the field already shows.
  if (configText(effective[field.key]) !== configText(saved[field.key])) {
    meta.appendChild(el("span", { class: "config-effective", text: t("configs.effective", { value: configShow(effective[field.key]) }) }));
  }
  control.appendChild(meta);
  if (field.key === "editor.look.game-pictures" && gamePicturesWanted()) control.appendChild(gamePicturesRow(snapshot.canEditPermission));

  row.appendChild(copy);
  row.appendChild(control);
  return row;
}

// A part of the page. On a phone, where there is no list of them beside it, the line goes through the parts themselves
function renderConfigGroup(part, title, description, inside) {
  return el("section", { id: "config-part-" + part, class: "config-group ln-stop", "data-goes": "", dataset: { part: part }, "aria-labelledby": "config-part-" + part + "-title" }, [
    el("div", { class: "ln-head" }, [knot("end"), el("h3", { id: "config-part-" + part + "-title", text: title })]),
    el("p", { class: "ln-side", text: description })
  ].concat(inside));
}
function renderConfigFields(part, title, description, snapshot) {
  return renderConfigGroup(part, title, description, CONFIG_FIELD_DEFS.filter(function (field) { return field.group === part; }).map(function (field) { return renderConfigField(field, snapshot); }));
}

// What is only shown: how the page is reached is set in the file, as a change here could cut off this session.
function renderReadOnlyWebGroup(snapshot) {
  var web = snapshot.web || {}, list = el("dl", { class: "config-readonly-list" });
  CONFIG_WEB_FIELDS.forEach(function (item) {
    var key = item[0], value = web[key];
    if (Array.isArray(value)) value = value.length ? value.join(", ") : t("configs.none");
    if (value === "") value = t("configs.notSet");
    list.appendChild(el("dt", null, [el("span", { text: t(item[1]) }), el("code", { class: "config-key", text: "editor.web." + key })]));
    list.appendChild(el("dd", { class: "mono", text: value == null ? t("configs.defaultValue") : String(value) }));
  });
  return renderConfigGroup("web", t("configs.group.web"), t("configs.webIntro"), [list]);
}

// M16f: the integrations (the proxy itself and other plugins such as VeloAuth). Nothing here can be changed from the
// browser; the on/off setting lives in config.yaml (integrations.<id>) and needs a restart.
function renderIntegrationsGroup(snapshot) {
  var rows = Array.isArray(snapshot.integrations) ? snapshot.integrations : [];
  var stateLabels = {
    active: t("configs.integrationState.active"),
    absent: t("configs.integrationState.absent"),
    incompatible: t("configs.integrationState.incompatible"),
    failed: t("configs.integrationState.failed"),
    disabled: t("configs.integrationState.disabled")
  };
  var list = el("dl", { class: "config-readonly-list config-integrations" });
  rows.forEach(function (row) {
    var state = String(row.state || "absent"), cell = el("dd", { class: "integration-cell" }), title = el("span", { text: String(row.name || row.id) });
    list.appendChild(el("dt", null, row.kind === "proxy" ? [title] : [title, el("code", { class: "config-key", text: "integrations." + String(row.id) })]));
    function say(words) { cell.appendChild(el("span", { class: "ln-side", text: words })); }
    cell.appendChild(el("span", { class: "integration-state is-" + (state === "active" ? "ok" : state === "failed" || state === "incompatible" ? "fail" : "off") }, [
      el("span", { text: stateLabels[state] || state }), row.version ? el("span", { class: "mono", text: String(row.version) }) : null
    ]));
    if (row.reason && state !== "active") say(diagText(row.text, String(row.reason)));
    if (Array.isArray(row.provides) && row.provides.length) say(t("configs.integrationProvides", { names: row.provides.join(", ") }));
    if (row.dependents > 0) say(tn("configs.integrationDependents", row.dependents, { names: Array.isArray(row.dependentNames) ? row.dependentNames.join(", ") : "" }));
    if (row.errors > 0) say(tn("configs.integrationErrors", row.errors));
    list.appendChild(cell);
  });
  return renderConfigGroup("integrations", t("configs.group.integrations"), t("configs.integrationsIntro"), [
    rows.length ? list : el("p", { class: "ln-side config-nothing", text: t("configs.integrationsNone") }),
    el("p", { class: "ln-side config-foot", text: t("configs.integrationsRestart") })
  ]);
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

  var body = el("div", { class: "config-settings" });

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
    body.appendChild(diagnostics);
  }
  if (snapshot.hasDefinitionDraft) {
    body.appendChild(el("div", { class: "config-banner", text: t("configs.banner.definitionDraft") }));
  } else if (!snapshot.canEditPermission) {
    body.appendChild(el("div", { class: "config-banner", text: t("configs.banner.readOnly") }));
  } else if (state.configDraft && !state.configReview) {
    body.appendChild(el("div", { class: "config-banner", text: t("configs.banner.savedDraft") }));
  }

  body.appendChild(el("section", { id: "configs-review", class: "configs-review hidden", "aria-labelledby": "configs-review-title" }));

  var reviewing = !!state.configReview;
  var groups = [["language", t("configs.group.language"), t("configs.group.languageHelp")], ["look", t("configs.group.look"), t("configs.group.lookHelp")], ["state", t("configs.group.state"), t("configs.group.stateHelp")],
    ["chains", t("configs.group.chains"), t("configs.group.chainsHelp")], ["backups", t("configs.group.backups"), t("configs.group.backupsHelp")]].map(function (one) { return renderConfigFields(one[0], one[1], one[2], snapshot); })
    .concat(renderReadOnlyWebGroup(snapshot), renderIntegrationsGroup(snapshot));
  var grid = lane("through", groups, { class: "configs-grid" + (reviewing ? " is-reviewing" : "") });
  if (reviewing) { grid.setAttribute("inert", ""); grid.setAttribute("aria-hidden", "true"); }
  body.appendChild(grid);
  body.appendChild(el("p", { id: "configs-none", class: "ln-side hidden", role: "status", text: t("configs.findNone") }));
  host.appendChild(el("div", { class: "config-page" }, [renderConfigOutline(groups), body]));

  // The dock stays in view while scrolling a long form, so Review is always one click away and server errors are never off-screen.
  var actions = el("div", { class: "configs-actions" });
  if (state.configDraft) {
    actions.appendChild(el("button", { type: "button", class: "link danger", text: t("configs.discardDraft"), disabled: state.configBusy || !snapshot.canEdit, onclick: discardConfigDraft }));
  }
  actions.appendChild(el("button", { id: "configs-undo-all", type: "button", class: "link btn-sm hidden", text: t("configs.undoAll"), disabled: state.configBusy, onclick: undoAllConfigEdits }));
  actions.appendChild(withIcon(el("button", { id: "configs-review-btn", type: "button", class: "primary btn-sm", text: t("configs.reviewApply"), onclick: prepareConfigReview }), "review"));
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
  configRead.part = null;
  siftConfigs();
  updateConfigBar();
  if (!configRead.follows) { configRead.follows = true; window.addEventListener("scroll", onceAFrame(readConfigPart), { passive: true }); }
  if (reviewing) renderConfigReview(state.configReview);
  if (state.recoveryOffer && state.recoveryOffer.scope === "configs") renderRecoveryBanner();
  if (configAim && !reviewing) aimConfigField();
}

function showConfigError(message) {
  var host = document.getElementById("configs-error");
  if (!host) { toast(message, "error"); return; }
  host.textContent = message || t("configs.error.generic");
  host.classList.remove("hidden");
  updateConfigBar();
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
    if (body.snapshot.look) applyLook(body.snapshot.look);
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
