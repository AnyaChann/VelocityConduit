"use strict";

// Tabs of the same browser, unsaved-input recovery and the saved workspace route (M15c).

// ---- M15c.6: a second tab of the same browser -------------------------------------------------------
// The server allows one draft per admin, so two tabs signed in as the same person share it; a change saved in one is a
// revision conflict in the other. Tabs of one browser tell each other they exist over a BroadcastChannel (same origin,
// nothing is sent to the server) and the page warns. Messages carry a random tab id and how long the session still lasts
// (session.js): no name, text or credential. It does not try to synchronise what the tabs show. Without BroadcastChannel the
// feature stays off.
var TAB_CHANNEL = "velocityconduit:m15-tabs:v1";
var TAB_BEAT_MS = 10000;
var TAB_STALE_MS = 150000; // background timers can be slowed, so a peer is only dropped after several missed beats
var tabs = { id: null, channel: null, peers: Object.create(null), timer: null, dismissed: false };

function tabsNewId() {
  var bytes = new Uint8Array(8);
  if (window.crypto && crypto.getRandomValues) crypto.getRandomValues(bytes);
  else for (var i = 0; i < bytes.length; i++) bytes[i] = Math.floor(Math.random() * 256);
  return Array.prototype.map.call(bytes, function (b) { return ("0" + b.toString(16)).slice(-2); }).join("");
}

function tabsSend(type) {
  if (!tabs.channel) return;
  try { tabs.channel.postMessage(Object.assign({ v: 1, t: type, id: tabs.id }, sessionForTabs())); } catch (e) { /* a closed channel: nothing to tell */ }
}

function tabsPrune() {
  var now = Date.now();
  Object.keys(tabs.peers).forEach(function (id) { if (now - tabs.peers[id] > TAB_STALE_MS) delete tabs.peers[id]; });
}

function tabsReceive(event) {
  var m = event && event.data;
  if (!m || typeof m !== "object" || m.v !== 1 || typeof m.id !== "string" || !/^[0-9a-f]{16}$/.test(m.id) || m.id === tabs.id) return;
  if (m.t === "bye") delete tabs.peers[m.id];
  else if (m.t === "hello" || m.t === "here") {
    tabs.peers[m.id] = Date.now();
    if (m.t === "hello") tabsSend("here");
    noteSessionElsewhere(m);
  } else return;
  tabsPaint();
}

function tabsPaint() {
  tabsPrune();
  var count = Object.keys(tabs.peers).length;
  var host = document.getElementById("tabs-banner"), shown = !!host && !host.classList.contains("hidden");
  if (count === 0 || tabs.dismissed || !state.session) {
    if (shown) { host.classList.add("hidden"); host.textContent = ""; drawWires(); } // with it all of the page moves, perhaps by a part of a pixel
    return;
  }
  if (!host) {
    host = el("div", { id: "tabs-banner", class: "tabs-banner", role: "status" });
    var anchor = document.getElementById("session-banner");
    if (anchor && anchor.parentNode) anchor.parentNode.insertBefore(host, anchor.nextSibling);
    else document.body.insertBefore(host, document.body.firstChild);
  }
  host.classList.remove("hidden");
  host.textContent = "";
  host.appendChild(el("span", { class: "tabs-banner-text", text: t("ui.tabs.other") }));
  host.appendChild(el("button", { type: "button", id: "tabs-dismiss", text: t("ui.tabs.dismiss"), onclick: function () { tabs.dismissed = true; tabsPaint(); } }));
  if (!shown) drawWires();
}

function tabsStart() {
  if (tabs.channel || typeof BroadcastChannel !== "function") return;
  try {
    tabs.id = tabs.id || tabsNewId();
    tabs.channel = new BroadcastChannel(TAB_CHANNEL);
    tabs.channel.onmessage = tabsReceive;
  } catch (e) { tabs.channel = null; return; }
  tabsSend("hello");
  tabs.timer = setInterval(function () { tabsSend("here"); tabsPaint(); }, TAB_BEAT_MS);
}

function tabsStop() {
  if (tabs.timer !== null) { clearInterval(tabs.timer); tabs.timer = null; }
  if (tabs.channel) {
    tabsSend("bye");
    try { tabs.channel.close(); } catch (e) { /* already closed */ }
    tabs.channel = null;
  }
  tabs.peers = Object.create(null);
  tabs.dismissed = false;
  tabsPaint();
}

window.addEventListener("pagehide", function () { tabsSend("bye"); });

// ---- M15c: richer workspace route and unsaved-input recovery -------------------------------------
// The browser keeps WHERE the person was (route v2, in the workspace snapshot) and text typed but not yet saved (a
// recovery record). Both live in this tab's sessionStorage only; credentials, tokens and the server's draft never do.
// Typed text is never applied on its own: after a reload the person is offered Restore / Discard, and a field whose
// committed value changed in the meantime is not restored but kept for copying (the per-field baseline rule).
var RECOVERY_KEY = "velocityconduit:m15-recovery:v1";
var RECOVERY_LIMITS = { scopes: 5, fields: 40, value: 16384, total: 131072, ttlMs: 4 * 60 * 60 * 1000, debounceMs: 400, label: 80 };
var RECOVERY_HOSTS = ["command-form", "trigger-settings", "trigger-after", "nested-steps", "action-fields", "yaml-editor"];
var RECOVERY_PART = /^[A-Za-z0-9_.\/-]{0,200}(#\d{1,4})?$/; // which part of a command it stands in (ways.js)
var RECOVERY_ID = /^[A-Za-z0-9_.:-]{1,128}$/;
var RECOVERY_SLOTS = { actions: true, on_failure: true, on_error: true };
var recoveryTimer = null;

function recoveryStorage() { try { return window.sessionStorage || null; } catch (ignored) { return null; } }

function recoveryActor() {
  var actor = state.actor;
  if (!actor) return "";
  if (actor.console) return "console";
  return actor.id === undefined || actor.id === null ? "" : String(actor.id);
}

// FNV-1a over the text plus its length: a small token for a control's committed value, so the record never holds a
// second copy of committed content and a changed baseline is still detected.
function recoveryHash(text) {
  var hash = 0x811c9dc5;
  for (var i = 0; i < text.length; i++) { hash ^= text.charCodeAt(i); hash = Math.imul(hash, 0x01000193) >>> 0; }
  return hash.toString(16) + ":" + text.length;
}

function controlBaseline(control) {
  if (control.type === "checkbox" || control.type === "radio") return !!control.defaultChecked;
  if (control.tagName === "SELECT") {
    for (var i = 0; i < control.options.length; i++) if (control.options[i].defaultSelected) return control.options[i].value;
    return control.options.length ? control.options[0].value : "";
  }
  return control.defaultValue;
}
function baselineToken(control) { var base = controlBaseline(control); return typeof base === "boolean" ? String(base) : recoveryHash(String(base)); }
function controlValue(control) { return control.type === "checkbox" || control.type === "radio" ? !!control.checked : control.value; }

function controlLabel(control) {
  var text = "";
  var labels = document.getElementsByTagName("label");
  for (var i = 0; i < labels.length; i++) if (control.id && labels[i].getAttribute("for") === control.id) { text = labels[i].textContent; break; }
  if (!text) text = control.getAttribute("aria-label") || control.getAttribute("placeholder") || control.id || "";
  return String(text).replace(/\s+/g, " ").replace(/\s*\*$/, "").trim().slice(0, RECOVERY_LIMITS.label);
}

function findControlIn(root, id) {
  var nodes = root.querySelectorAll("input[id], textarea[id], select[id]");
  for (var i = 0; i < nodes.length; i++) if (nodes[i].id === id) return nodes[i];
  return null;
}

function emptyRecovery(actor) { return { version: 1, actor: actor, scopes: Object.create(null) }; }

function sanitizeRecoveryEntry(raw, now) {
  if (!raw || typeof raw !== "object" || typeof raw.savedAt !== "number" || !isFinite(raw.savedAt) || now - raw.savedAt > RECOVERY_LIMITS.ttlMs || raw.savedAt > now + 60000) return null;
  var hosts = Object.create(null);
  var count = 0;
  if (!raw.hosts || typeof raw.hosts !== "object") return null;
  Object.keys(raw.hosts).forEach(function (hostId) {
    if (RECOVERY_HOSTS.indexOf(hostId) < 0 && hostId !== "configs") return;
    var source = raw.hosts[hostId];
    if (!source || typeof source !== "object") return;
    var fields = Object.create(null);
    Object.keys(source).forEach(function (id) {
      var item = source[id];
      if (!RECOVERY_ID.test(id) || !item || typeof item !== "object" || count >= RECOVERY_LIMITS.fields) return;
      var v = item.v;
      if (typeof v === "string" ? v.length > RECOVERY_LIMITS.value : (typeof v !== "boolean" && !(typeof v === "number" && isFinite(v)))) return;
      if (typeof item.b !== "string" || item.b.length > 64) return;
      fields[id] = { v: v, b: item.b, l: typeof item.l === "string" ? item.l.slice(0, RECOVERY_LIMITS.label) : id };
      count++;
    });
    if (Object.keys(fields).length) hosts[hostId] = fields;
  });
  if (!Object.keys(hosts).length) return null;
  var action = null;
  var a = raw.action;
  if (a && typeof a === "object" && (a.mode === "add" || a.mode === "edit") && RECOVERY_SLOTS[a.slot] === true && typeof a.type === "string" && /^[A-Za-z0-9_.-]{0,64}$/.test(a.type)) {
    action = { mode: a.mode, part: typeof a.part === "string" && RECOVERY_PART.test(a.part) ? a.part : "", slot: a.slot, type: a.type, index: typeof a.index === "number" && a.index >= 0 && a.index < 10000 && Math.floor(a.index) === a.index ? a.index : null };
  }
  return { savedAt: raw.savedAt, hosts: hosts, action: action, skipped: typeof raw.skipped === "number" && raw.skipped > 0 && raw.skipped < 1000 ? Math.floor(raw.skipped) : 0 };
}

function sanitizeRecovery(raw, actor, now) {
  var out = emptyRecovery(actor);
  if (!raw || typeof raw !== "object" || raw.version !== 1 || raw.actor !== actor || !raw.scopes || typeof raw.scopes !== "object") return out;
  Object.keys(raw.scopes).forEach(function (key) {
    if (Object.keys(out.scopes).length >= RECOVERY_LIMITS.scopes) return;
    if (!/^(?:commands|triggers):[^\u0000-\u001f]{1,256}$/.test(key) && key !== "configs") return;
    var entry = sanitizeRecoveryEntry(raw.scopes[key], now);
    if (entry) out.scopes[key] = entry;
  });
  return out;
}

function readRecovery() {
  var actor = recoveryActor();
  var store = recoveryStorage();
  if (!actor || !store) return null;
  try {
    var text = store.getItem(RECOVERY_KEY);
    if (!text) return emptyRecovery(actor);
    var parsed = JSON.parse(text);
    // Another admin signing in in this tab must never be offered the previous admin's text.
    if (parsed && parsed.actor !== actor) { store.removeItem(RECOVERY_KEY); return emptyRecovery(actor); }
    return sanitizeRecovery(parsed, actor, Date.now());
  } catch (ignored) { return emptyRecovery(actor); }
}

function recoverySize(record) {
  var total = 0;
  Object.keys(record.scopes).forEach(function (key) {
    Object.keys(record.scopes[key].hosts).forEach(function (hostId) {
      Object.keys(record.scopes[key].hosts[hostId]).forEach(function (id) {
        var v = record.scopes[key].hosts[hostId][id].v;
        total += typeof v === "string" ? v.length : 8;
      });
    });
  });
  return total;
}

function dropOldestRecoveryScope(record) {
  var oldest = null;
  Object.keys(record.scopes).forEach(function (key) { if (oldest === null || record.scopes[key].savedAt < record.scopes[oldest].savedAt) oldest = key; });
  if (oldest !== null) delete record.scopes[oldest];
}

// Returns whether the record is now in storage (or there is nothing to keep). Storage that refuses is not an error:
// the page then behaves exactly as it did before M15c.
function writeRecovery(record) {
  var store = recoveryStorage();
  if (!store) return false;
  try {
    if (!Object.keys(record.scopes).length) { store.removeItem(RECOVERY_KEY); return true; }
    while (Object.keys(record.scopes).length > RECOVERY_LIMITS.scopes || recoverySize(record) > RECOVERY_LIMITS.total) dropOldestRecoveryScope(record);
    for (var attempt = 0; attempt < 2; attempt++) {
      try { store.setItem(RECOVERY_KEY, JSON.stringify(record)); return true; }
      catch (full) { dropOldestRecoveryScope(record); if (!Object.keys(record.scopes).length) return false; }
    }
  } catch (ignored) { /* storage unavailable */ }
  return false;
}

function recoveryScopeKey() {
  if (state.configsOpen) return "configs";
  return state.detail && state.detail.name && state.detailKind === state.kind ? state.kind + ":" + state.detail.name : null;
}

function collectDirtyInputs() {
  var hosts = Object.create(null);
  var count = 0;
  var skipped = 0;
  RECOVERY_HOSTS.forEach(function (hostId) {
    var root = document.getElementById(hostId);
    if (!root) return;
    var fields = Object.create(null);
    Array.prototype.forEach.call(root.querySelectorAll("[data-unsaved-input='true']"), function (control) {
      syncUnsavedInputMarker(control);
      if (control.getAttribute("data-unsaved-input") !== "true" || !control.id || !RECOVERY_ID.test(control.id)) return;
      if (control.hasAttribute("data-no-recovery") || control.type === "password" || control.type === "file" || control.type === "hidden") return;
      var value = controlValue(control);
      if ((typeof value === "string" && value.length > RECOVERY_LIMITS.value) || count >= RECOVERY_LIMITS.fields) { skipped++; return; }
      fields[control.id] = { v: value, b: baselineToken(control), l: controlLabel(control) };
      count++;
    });
    if (Object.keys(fields).length) hosts[hostId] = fields;
  });
  return { hosts: hosts, skipped: skipped };
}

function collectConfigInputs() {
  var snapshot = state.configSnapshot;
  var fields = Object.create(null);
  if (snapshot && state.configValues) {
    configEditedKeys().forEach(function (key) {
      var def = configFieldDef(key);
      var value = configCurrentValue(key);
      if (!RECOVERY_ID.test(key) || (typeof value !== "string" && typeof value !== "number" && typeof value !== "boolean")) return;
      fields[key] = { v: value, b: recoveryHash(configText((snapshot.fields || {})[key])), l: def ? String(t(def.label)).slice(0, RECOVERY_LIMITS.label) : key };
    });
  }
  var hosts = Object.create(null);
  if (Object.keys(fields).length) hosts.configs = fields;
  return { hosts: hosts, skipped: 0 };
}

// What the add/edit action form was doing, so a restore can reopen it the same way.
function currentActionFormState() {
  if (!formState || !formState.select || !document.body.contains(formState.select)) return null;
  return { mode: formState.editIndex === null ? "add" : "edit", part: formState.place.part, slot: formState.place.slot, type: formState.editIndex === null ? String(formState.select.value || "") : String(formState.editType || ""), index: formState.editIndex === null ? null : formState.editIndex };
}

function mergeRecoveryHosts(older, newer) {
  var merged = Object.create(null);
  [older, newer].forEach(function (source) {
    if (!source) return;
    Object.keys(source).forEach(function (hostId) {
      merged[hostId] = merged[hostId] || Object.create(null);
      Object.keys(source[hostId]).forEach(function (id) { merged[hostId][id] = source[hostId][id]; });
    });
  });
  return merged;
}

function scheduleRecoveryCapture() {
  if (recoveryTimer !== null) clearTimeout(recoveryTimer);
  recoveryTimer = setTimeout(captureRecoveryNow, RECOVERY_LIMITS.debounceMs);
}

// Replaces the current scope's entry with what is dirty now. While an offer is waiting, its text is merged in (what is
// typed now wins) so typing elsewhere before deciding never destroys it. Returns whether storage holds the result.
function captureRecoveryNow() {
  if (recoveryTimer !== null) { clearTimeout(recoveryTimer); recoveryTimer = null; }
  if (!state.recoveryReady) return true;
  var record = readRecovery();
  var scope = recoveryScopeKey();
  if (!record || !scope) return false;
  var dirty = scope === "configs" ? collectConfigInputs() : collectDirtyInputs();
  var offer = state.recoveryOffer && state.recoveryOffer.scope === scope ? state.recoveryOffer : null;
  var hosts = offer && offer.pendingHosts ? mergeRecoveryHosts(offer.pendingHosts, dirty.hosts) : dirty.hosts;
  if (!Object.keys(hosts).length) delete record.scopes[scope];
  else record.scopes[scope] = {
    savedAt: Date.now(), hosts: hosts, skipped: dirty.skipped,
    action: scope === "configs" ? null : (hosts["action-fields"] ? (currentActionFormState() || (record.scopes[scope] && record.scopes[scope].action) || null) : null)
  };
  return writeRecovery(record);
}

function clearRecoveryScope(scope) {
  var record = readRecovery();
  if (record && scope && record.scopes[scope]) { delete record.scopes[scope]; writeRecovery(record); }
  if (state.recoveryOffer && state.recoveryOffer.scope === scope) state.recoveryOffer = null;
  var banner = document.getElementById("recovery-banner");
  if (banner && banner.parentNode) banner.parentNode.removeChild(banner);
}

function clearRecoveryAll() {
  var store = recoveryStorage();
  try { if (store) store.removeItem(RECOVERY_KEY); } catch (ignored) { /* nothing to clear */ }
  if (recoveryTimer !== null) { clearTimeout(recoveryTimer); recoveryTimer = null; }
  state.recoveryOffer = null;
  state.recoveryReady = false;
}

function definitionScope(kind, name) {
  return (String(kind).toLowerCase().indexOf("trigger") === 0 ? "triggers" : "commands") + ":" + name;
}

function countRecoveryItems(hosts) {
  var count = 0;
  Object.keys(hosts).forEach(function (hostId) { count += Object.keys(hosts[hostId]).length; });
  return count;
}

function flattenRecovery(hosts) {
  var items = [];
  Object.keys(hosts).forEach(function (hostId) {
    Object.keys(hosts[hostId]).forEach(function (id) { items.push({ host: hostId, id: id, v: hosts[hostId][id].v, b: hosts[hostId][id].b, l: hosts[hostId][id].l }); });
  });
  return items;
}

function hostsFromItems(items) {
  var hosts = Object.create(null);
  items.forEach(function (item) {
    hosts[item.host] = hosts[item.host] || Object.create(null);
    hosts[item.host][item.id] = { v: item.v, b: item.b, l: item.l };
  });
  return hosts;
}

// Called when the open definition (or the Configs tab) has been drawn: offers text kept from before a reload, a
// crash or a sign-in again, but never over text the page already holds.
function ensureRecoveryOffer() {
  state.recoveryReady = true;
  var scope = recoveryScopeKey();
  if (!scope) return;
  if (state.recoveryOffer && state.recoveryOffer.scope !== scope) state.recoveryOffer = null;
  if (!state.recoveryOffer) {
    if (scope !== "configs" && hasUnsavedInput()) return;
    if (scope === "configs" && state.configLocalDirty) return;
    var record = readRecovery();
    var entry = record && record.scopes[scope];
    if (!entry) return;
    state.recoveryOffer = { scope: scope, phase: "offer", entry: entry, pendingHosts: entry.hosts, restored: 0, conflicts: [], showConflicts: false };
  }
  renderRecoveryBanner();
}

function renderRecoveryBanner() {
  var offer = state.recoveryOffer;
  var old = document.getElementById("recovery-banner");
  if (old && old.parentNode) old.parentNode.removeChild(old);
  if (!offer) return;
  var configs = offer.scope === "configs";
  var parent = document.getElementById(configs ? "configs-host" : "detail");
  if (!parent || (configs && !state.configsOpen)) return;
  var banner = el("div", { id: "recovery-banner", class: "recovery-banner", role: "group", "aria-label": t("ui.recovery.region") });
  var line = el("div", { class: "recovery-line" });
  if (offer.phase === "offer") {
    var count = countRecoveryItems(offer.entry.hosts);
    var text = tn("ui.recovery.offer", count);
    if (offer.entry.skipped) text += " " + tn("ui.recovery.tooLarge", offer.entry.skipped);
    line.appendChild(el("span", { class: "recovery-text", text: text }));
    line.appendChild(el("button", { type: "button", class: "primary", id: "recovery-restore", text: t("ui.recovery.restore"), onclick: restoreRecovery }));
    line.appendChild(el("button", { type: "button", id: "recovery-discard", text: t("ui.recovery.discard"), onclick: function () { clearRecoveryScope(offer.scope); } }));
  } else {
    var done = tn("ui.recovery.restored", offer.restored);
    if (offer.conflicts.length) done += " " + tn("ui.recovery.conflicts", offer.conflicts.length);
    line.appendChild(el("span", { class: "recovery-text", text: done }));
    line.appendChild(el("button", { type: "button", id: "recovery-show", "aria-expanded": String(!!offer.showConflicts), text: t("ui.recovery.show"), onclick: function () { slideBox(function () { return document.getElementById("recovery-banner"); }, function () { offer.showConflicts = !offer.showConflicts; renderRecoveryBanner(); }, { gone: document.querySelector("#recovery-banner .recovery-conflicts") }); } }));
    line.appendChild(el("button", { type: "button", id: "recovery-dismiss", text: t("ui.recovery.dismiss"), onclick: function () { state.recoveryOffer = null; var b = document.getElementById("recovery-banner"); if (b && b.parentNode) b.parentNode.removeChild(b); captureRecoveryNow(); } }));
  }
  banner.appendChild(line);
  if (offer.phase === "result" && offer.showConflicts) {
    var list = el("ul", { class: "recovery-conflicts" });
    offer.conflicts.forEach(function (item) {
      var shown = typeof item.v === "string" ? item.v : String(item.v);
      var area = el("textarea", { class: "recovery-text-copy", readonly: true, rows: "2", "aria-label": t("ui.recovery.yourText") });
      area.value = shown;
      list.appendChild(el("li", null, [
        el("strong", { text: item.l + " " }),
        el("span", { class: "muted small", text: item.reason === "gone" ? t("ui.recovery.gone") : t("ui.recovery.changed") }),
        area,
        el("button", { type: "button", text: t("ui.recovery.copy"), onclick: function () { copyText(shown); } })
      ]));
    });
    banner.appendChild(list);
  }
  // Under the tabs, beside the line of the page. Over them that comes down from the switch, and on a narrow page Form | YAML stands there.
  var anchor = configs ? null : parent.querySelector(":scope > .detail-tabs-row");
  if (anchor && anchor.nextSibling) parent.insertBefore(banner, anchor.nextSibling);
  else if (anchor) parent.appendChild(banner);
  else if (configs) parent.querySelector(".config-settings").insertBefore(banner, parent.querySelector(".configs-grid"));
  else parent.insertBefore(banner, parent.firstChild);
}

// Brings the add/edit action form into the state the record was taken in. "wait" means the editor has not loaded yet.
function prepareRecoveredActionForm(action) {
  if (!action) return "ok";
  if (!treeHere()) return "wait";
  var place = { part: action.part || "", slot: action.slot }, open = formState.select && samePlace(formState.place, place);
  if (action.mode === "edit") {
    var item = itemsAt(place)[action.index];
    if (!item || item.type !== action.type) return "fail";
    return open && formState.editIndex === action.index || openAction(place, action.index) ? "ok" : "fail";
  }
  if (open && formState.editIndex === null && formState.select.value === action.type) return "ok";
  if (!addHost(place) && !place.part && handlerSlots().some(function (slot) { return slot.key === place.slot; })) { tree.shown["|" + place.slot] = true; drawTree(); } // it was only just begun
  if (formState.select || !actionSpecs(place)[action.type] || !addHost(place)) return "fail";
  closeAct();
  tree.at = { place: place, index: null };
  return openForm(place, null, action.type) ? "ok" : "fail";
}

// One field of the record against the page as it is now: "ok" (restored), "kept" (the person already typed here),
// "wait" (not drawn yet), or "gone" / "changed" (a conflict, not applied).
function applyRecoveredItem(item, offer) {
  if (item.host === "configs") return applyRecoveredConfig(item);
  var root = document.getElementById(item.host);
  if (!root && item.host === "yaml-editor") { // its view is opened, and the field with it
    showDetailTab("does", true);
    showDoesView(true, true);
    var edit = document.getElementById("yaml-edit");
    if (edit) edit.click();
    return "wait";
  }
  if (!root) return "wait";
  var control = findControlIn(root, item.id);
  if (!control) return "wait";
  if (control.disabled) return "gone";
  if (control.getAttribute("data-unsaved-input") === "true") return "kept";
  if (baselineToken(control) !== item.b) return "changed";
  if (control.tagName === "SELECT") {
    var known = false;
    for (var i = 0; i < control.options.length; i++) if (control.options[i].value === item.v) known = true;
    if (!known) return "gone";
  }
  if (control.type === "checkbox" || control.type === "radio") control.checked = !!item.v;
  else control.value = String(item.v);
  syncUnsavedInputMarker(control);
  if (control.getAttribute("data-unsaved-input") === "true") {
    var holder = control.closest ? control.closest("details") : null;
    if (holder) holder.open = true;
    bringOutPartOf(control);
    control.classList.add("unsaved-input");
    control.title = t("ui.restoreUnsavedInputs.typedHereNotDraft");
    if (typeof scheduleAutoGrow === "function" && control.tagName === "TEXTAREA") scheduleAutoGrow(control);
    if (control.hasAttribute("data-recover-commit")) control.dispatchEvent(new Event("change", { bubbles: true }));
  }
  return "ok";
}

function applyRecoveredConfig(item) {
  var snapshot = state.configSnapshot;
  var def = configFieldDef(item.id);
  if (!snapshot || !def || (snapshot.editable || {})[item.id] !== true) return "gone";
  if (recoveryHash(configText((snapshot.fields || {})[item.id])) !== item.b) return "changed";
  var value = def.type === "number" ? (item.v === "" ? "" : Number(item.v)) : String(item.v);
  setConfigValue(item.id, value);
  return "ok";
}

function restoreRecovery() {
  var offer = state.recoveryOffer;
  if (!offer || offer.phase !== "offer") return;
  var pending = flattenRecovery(offer.entry.hosts);
  var action = offer.entry.action;
  var needsAction = pending.some(function (item) { return item.host === "action-fields"; });
  offer.phase = "result";
  offer.restored = 0;
  offer.conflicts = [];
  var attempts = 0;
  function finish() {
    offer.pendingHosts = hostsFromItems(offer.conflicts);
    if (offer.scope === "configs") renderConfigs();
    var restored = offer.restored;
    if (!offer.conflicts.length) state.recoveryOffer = null;
    captureRecoveryNow();
    renderRecoveryBanner();
    if (restored > 0) toast(tn("ui.recovery.restored", restored), "info", null, "unsaved");
  }
  function step() {
    attempts++;
    if (offer.scope !== recoveryScopeKey()) { return; }   // the person moved on; the record stays as it is
    var actionState = needsAction ? prepareRecoveredActionForm(action) : "ok";
    var remaining = [];
    pending.forEach(function (item) {
      var outcome;
      if (item.host === "action-fields" && actionState !== "ok") outcome = actionState === "fail" ? "gone" : "wait";
      else outcome = applyRecoveredItem(item, offer);
      if (outcome === "ok") offer.restored++;
      else if (outcome === "wait") remaining.push(item);
      else if (outcome === "gone" || outcome === "changed") { item.reason = outcome; offer.conflicts.push(item); }
    });
    pending = remaining;
    if (pending.length && attempts < 30) { setTimeout(step, 150); return; }
    pending.forEach(function (item) { item.reason = "gone"; offer.conflicts.push(item); });
    finish();
  }
  step();
}

// A definition that was open before the reload no longer exists: tell the person once and drop its text.
function recoveryDefinitionGone(kind, name) {
  var scope = definitionScope(kind, name);
  var record = readRecovery();
  if (record && record.scopes[scope]) {
    clearRecoveryScope(scope);
    toast(t("ui.recovery.definitionGone", { name: name }), "info");
  }
}

// ---- M15c.1: route v2 --------------------------------------------------------------------------
function sanitizeDetailRoute(raw) {
  if (!raw || typeof raw !== "object") return null;
  var kind = raw.kind === "triggers" ? "triggers" : (raw.kind === "commands" ? "commands" : null);
  var name = typeof raw.name === "string" && raw.name.length > 0 && raw.name.length <= 256 ? raw.name : null;
  if (!kind || !name) return null;
  var out = { kind: kind, name: name, edit: null, folds: Object.create(null), testPlayer: "" };
  var edit = raw.edit;
  if (edit && typeof edit === "object" && RECOVERY_SLOTS[edit.slot] === true && typeof edit.index === "number" && edit.index >= 0 && edit.index < 10000 && Math.floor(edit.index) === edit.index
    && typeof edit.type === "string" && /^[A-Za-z0-9_.-]{1,64}$/.test(edit.type)) {
    out.edit = { part: typeof edit.part === "string" && RECOVERY_PART.test(edit.part) ? edit.part : "", slot: edit.slot, index: edit.index, type: edit.type };
  }
  if (raw.folds && typeof raw.folds === "object") {
    Object.keys(raw.folds).slice(0, 64).forEach(function (id) { if (/^[a-z0-9-]{1,64}$/.test(id) && typeof raw.folds[id] === "boolean") out.folds[id] = raw.folds[id]; });
  }
  if (typeof raw.testPlayer === "string" && /^[A-Za-z0-9_.]{1,32}$/.test(raw.testPlayer)) out.testPlayer = raw.testPlayer;
  return out;
}

function sanitizeCollapsedFiles(raw) {
  if (!Array.isArray(raw)) return [];
  return raw.filter(function (key) { return typeof key === "string" && key.length > 0 && key.length <= 256; }).slice(0, 200);
}

function currentDetailRoute() {
  if (!state.selected || !state.detail || state.detail.name !== state.selected || state.detailKind !== state.kind) return null;
  var folds = {};
  Object.keys(state.openFolds || {}).slice(0, 64).forEach(function (id) { if (/^[a-z0-9-]{1,64}$/.test(id) && typeof state.openFolds[id] === "boolean") folds[id] = state.openFolds[id]; });
  var edit = formState.editIndex !== null && formState.editType && formState.place ? { part: formState.place.part, slot: formState.place.slot, index: formState.editIndex, type: formState.editType } : null;
  return { kind: state.kind, name: state.detail.name, edit: edit, folds: folds, testPlayer: state.conditionTestPlayer || "" };
}

function applySavedDetailRoute(saved) {
  state.restoreEdit = null;
  var route = saved && saved.detail;
  if (!route || route.kind !== state.kind || route.name !== state.restoreSelection) return;
  state.openFolds = state.openFolds || Object.create(null);
  Object.keys(route.folds).forEach(function (id) { state.openFolds[id] = route.folds[id]; });
  if (route.testPlayer) state.conditionTestPlayer = route.testPlayer;
  if (route.edit) state.restoreEdit = { name: route.name, part: route.edit.part, slot: route.edit.slot, index: route.edit.index, type: route.edit.type };
}

// Reopens the action that was being edited, once the action editor has loaded. A moved index or a different type just
// leaves the editor closed.
function pollRestoreEdit(attempts) {
  var edit = state.restoreEdit;
  if (!edit) return;
  // The selection is applied after the list loads, so "nothing selected yet" is still waiting; a different one is not.
  if (!state.session || attempts > 30 || (state.selected && state.selected !== edit.name)) { state.restoreEdit = null; return; }
  if (state.detail && state.detail.name === edit.name && treeHere()) {
    state.restoreEdit = null;
    var place = { part: edit.part || "", slot: edit.slot }, item = itemsAt(place)[edit.index];
    if (item && item.type === edit.type && !tree.at && !hasUnsavedInput()) openAction(place, edit.index);
    return;
  }
  setTimeout(function () { pollRestoreEdit(attempts + 1); }, 150);
}

// Resume navigation after an ordinary reload in this tab. This stores UI state only; auth credentials and draft content
// stay in the server session and are deliberately never copied into browser storage.
var WORKSPACE_STORAGE_KEY = "velocityconduit:m10-workspace:v1";

function readRouteWorkspace() {
  try {
    var match = /(?:^|[#&])vc-workspace=([^&]+)/.exec(location.hash || "");
    if (!match) return null;
    var route = JSON.parse(decodeURIComponent(match[1]));
    if (!route || (route.kind !== "commands" && route.kind !== "triggers")) return null;
    return { kind: route.kind, selected: typeof route.selected === "string" && route.selected.length <= 256 ? route.selected : null };
  } catch (ignored) { return null; }
}
function sanitizeBackupsRoute(raw) {
  if (!raw || raw.open !== true) return null;
  function text(v) { return typeof v === "string" && v.length > 0 && v.length <= 256 ? v : null; }
  function page(v) { return typeof v === "number" && isFinite(v) && v >= 1 && v <= 100000 ? Math.floor(v) : 1; }
  var kind = raw.kind === "triggers" ? "triggers" : "commands";
  var group = null;
  if (raw.group && text(raw.group.targetName)) {
    group = { kind: kind, targetName: raw.group.targetName, targetPath: text(raw.group.targetPath) || raw.group.targetName };
  }
  return { open: true, kind: kind, group: group, groupsPage: page(raw.groupsPage), listPage: page(raw.listPage), selected: group ? text(raw.selected) : null };
}
// M36: the definition open under Commands and under Triggers, each kept while the other is shown.
function rememberSelectionOfKind() {
  state.selectedByKind = state.selectedByKind || {};
  // while a remembered definition is still being reopened, the empty selection of that moment is not a choice
  if (state.restoreSelection && !state.selected) return;
  if (state.kind === "commands" || state.kind === "triggers") state.selectedByKind[state.kind] = state.selected || null;
}
// M36: a link to a definition, Back and Forward can lead to the other kind. The definition open in the kind being left is
// remembered as for a click on its tab, its files are not those of the new kind, and the draft bar and the tabs' dots
// follow the kind on screen. True when the kind did change.
function changeOpenKind(kind) {
  if (state.kind === kind) return false;
  rememberSelectionOfKind();
  state.kind = kind;
  arrangeKind();
  state.items = [];
  state.files = [];
  state.targetFileName = null;
  markDraftTabs();
  renderDraftPanel();
  return true;
}
function sanitizeSelectedByKind(value) {
  var out = {};
  if (!value || typeof value !== "object") return out;
  ["commands", "triggers"].forEach(function (kind) {
    if (typeof value[kind] === "string" && value[kind].length && value[kind].length <= 256) out[kind] = value[kind];
  });
  return out;
}
function readWorkspaceSnapshot() {
  var route = readRouteWorkspace();
  try {
    var raw = window.sessionStorage ? window.sessionStorage.getItem(WORKSPACE_STORAGE_KEY) : null;
    var saved = raw ? JSON.parse(raw) : null;
    if (!saved || (saved.version !== 1 && saved.version !== 2)) return route ? { kind: route.kind, query: "", selected: route.selected, helpOpen: false, reviewOpen: false, listScrollTop: 0, pageScrollY: 0 } : null;
    var selected = typeof saved.selected === "string" && saved.selected.length <= 256 ? saved.selected : null;
    var query = typeof saved.query === "string" ? saved.query.slice(0, 256) : "";
    var listScrollTop = typeof saved.listScrollTop === "number" && isFinite(saved.listScrollTop) && saved.listScrollTop >= 0 ? saved.listScrollTop : 0;
    var pageScrollY = typeof saved.pageScrollY === "number" && isFinite(saved.pageScrollY) && saved.pageScrollY >= 0 ? saved.pageScrollY : 0;
    // the Overview's own address names no definition, so an address that does leads there (up to 1.10 it was Check-up)
    return { kind: route ? route.kind : (saved.kind === "triggers" ? "triggers" : "commands"), query: query, selected: route ? route.selected : selected, helpOpen: saved.helpOpen === true, wikiPage: sanitizeWikiPageId(saved.wikiPage), reviewOpen: saved.reviewOpen === true, configsOpen: saved.configsOpen === true, aboutOpen: saved.aboutOpen === true, overviewOpen: saved.overviewOpen === true && !route || saved.checkupOpen === true, backups: sanitizeBackupsRoute(saved.backups), listScrollTop: listScrollTop, pageScrollY: pageScrollY, collapsedFiles: sanitizeCollapsedFiles(saved.collapsedFiles), openFiles: sanitizeCollapsedFiles(saved.openFiles), detail: sanitizeDetailRoute(saved.detail), selectedByKind: sanitizeSelectedByKind(saved.selectedByKind) };
  } catch (ignored) {
    return route ? { kind: route.kind, query: "", selected: route.selected, helpOpen: false, reviewOpen: false, listScrollTop: 0, pageScrollY: 0 } : null;
  }
}
// The URL's route and the browser history entry of this screen are written by navigation.js, once the change that
// called this has been handled (several calls in one click make one history entry).
function writeRouteWorkspace() {
  navNoteRoute();
}
function saveWorkspace() {
  syncDetailScreen();
  if (!state.session || state.restoringWorkspace) return;
  writeRouteWorkspace();
  try {
    if (!window.sessionStorage) return;
    var list = document.getElementById("list");
    window.sessionStorage.setItem(WORKSPACE_STORAGE_KEY, JSON.stringify({
      version: 2, kind: state.kind === "triggers" ? "triggers" : "commands",
      collapsedFiles: Object.keys(state.collapsedFiles).filter(function (key) { return state.collapsedFiles[key]; }).slice(0, 200),
      openFiles: Object.keys(state.collapsedFiles).filter(function (key) { return state.collapsedFiles[key] === false; }).slice(0, 200), // of a long list, which is closed at first
      detail: currentDetailRoute(),
      query: String(state.query || "").slice(0, 256),
      selected: typeof state.selected === "string" ? state.selected.slice(0, 256) : null,
      selectedByKind: (function () { rememberSelectionOfKind(); return state.selectedByKind; })(),
      helpOpen: !!state.helpOpen, wikiPage: state.helpOpen ? wiki.page : null, reviewOpen: !!state.reviewOpen, configsOpen: !!state.configsOpen, aboutOpen: !!state.aboutOpen, overviewOpen: !!state.overviewOpen,
      backups: state.backupsOpen ? {
        open: true, kind: state.backupsKind === "triggers" ? "triggers" : "commands",
        group: state.backupsGroup && !state.backupsFirst ? { kind: state.backupsGroup.kind, targetName: state.backupsGroup.targetName, targetPath: state.backupsGroup.targetPath } : null,
        groupsPage: state.backupsGroupsPage, listPage: state.backupsListPage,
        selected: state.backupsSelected || backupsRestoreId || null
      } : null,
      listScrollTop: list ? Math.max(0, list.scrollTop) : 0,
      pageScrollY: typeof window.scrollY === "number" ? Math.max(0, window.scrollY) : 0
    }));
  } catch (ignored) {}
}
function clearWorkspaceSnapshot() {
  clearRecoveryAll();
  try { if (window.sessionStorage) { window.sessionStorage.removeItem(WORKSPACE_STORAGE_KEY); window.sessionStorage.removeItem(JUMP_KEY); jump = { at: 0, all: [], lately: [] }; } } catch (ignored) {}
  try {
    if (history.replaceState && location.hash.indexOf("#vc-workspace=") === 0) {
      history.replaceState(history.state || null, "", location.pathname + location.search);
    }
  } catch (ignored) {}
}

function syncWorkspaceTabs() {
  syncWikiFloatToggle(); // M29: the floating Wiki's button is hidden on the Wiki tab
  Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (tab) {
    var on = !state.helpOpen && !state.backupsOpen && !state.configsOpen && !state.aboutOpen && !state.overviewOpen && tab.dataset.kind === state.kind;
    tab.classList.toggle("active", on);
    if (on) tab.setAttribute("aria-current", "true"); else tab.removeAttribute("aria-current");
  });
  var helpButton = document.getElementById("help-tab");
  if (helpButton) {
    helpButton.classList.toggle("active", !!state.helpOpen);
    if (state.helpOpen) helpButton.setAttribute("aria-current", "true"); else helpButton.removeAttribute("aria-current");
  }
  var backupsButton = document.getElementById("backups-tab");
  if (backupsButton) {
    backupsButton.classList.toggle("active", !!state.backupsOpen);
    if (state.backupsOpen) backupsButton.setAttribute("aria-current", "true"); else backupsButton.removeAttribute("aria-current");
  }
  var aboutButton = document.getElementById("about-tab");
  if (aboutButton) {
    aboutButton.classList.toggle("active", !!state.aboutOpen);
    if (state.aboutOpen) aboutButton.setAttribute("aria-current", "page"); else aboutButton.removeAttribute("aria-current");
  }
  var overviewButton = document.getElementById("overview-tab");
  if (overviewButton) {
    overviewButton.classList.toggle("active", !!state.overviewOpen);
    if (state.overviewOpen) overviewButton.setAttribute("aria-current", "page"); else overviewButton.removeAttribute("aria-current");
  }
  var configsButton = document.getElementById("configs-tab");
  if (configsButton) {
    configsButton.classList.toggle("active", !!state.configsOpen);
    if (state.configsOpen) configsButton.setAttribute("aria-current", "page"); else configsButton.removeAttribute("aria-current");
  }
  drawMenuWire();
  drawBranches();
  updateTopbarBreadcrumb();
}

// M19d: the top bar names the open section ("VelocityConduit / Commands") instead of a static "/ Web Editor"
// suffix, once signed in — a repo-style breadcrumb now that the tab row it used to sit under is the left rail
// (M19a). gate() reverts #topbar-section to its static fallback text when signing out.
function topbarSectionLabel() {
  if (state.helpOpen) return t("nav.wiki");
  if (state.backupsOpen) return t("nav.backups");
  if (state.configsOpen) return t("nav.configs");
  if (state.aboutOpen) return t("nav.about");
  if (state.overviewOpen) return t("nav.overview");
  return t(state.kind === "triggers" ? "nav.triggers" : "nav.commands");
}
function updateTopbarBreadcrumb() {
  navRenderBack();
  syncDetailScreen();
  var host = document.getElementById("topbar-section");
  if (!host || !state.session) return;
  host.textContent = "/ " + topbarSectionLabel();
}
