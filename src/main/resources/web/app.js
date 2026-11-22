"use strict";

// The M10b visual browser plus the M10c block editor and immediate hot Enable/Disable toggle. Vanilla JS, no build step, no CDN.
// Definition edits use detached drafts. YAML file create/rename/delete use dedicated allow-listed endpoints that
// validate, back up and reload on the server; the browser sends a basename, never a filesystem path.

var state = { csrf: null, actor: null, permissions: [], kind: "commands", query: "", selected: null, targetFileName: null, session: null, detail: null, draft: null, items: [], files: [], skipped: 0, listSeq: 0, detailSeq: 0, navigationSeq: 0, busy: false, actionSeq: 0, enabledOverrides: Object.create(null), restoreSelection: null, restoreListScrollTop: null, restorePageScrollY: null, helpOpen: false, reviewOpen: false, reviewSeq: 0, draftDiffOpen: false, draftDiffSeq: 0, awaitingConsoleApply: false, collapsedFiles: Object.create(null), listBody: null, restoringWorkspace: false, canEdit: false, triggerEvents: [], revealSelection: false, pendingDetailScroll: false, backupsOpen: false, backupsKind: "commands", backupsQuery: "", backupsGroupsCache: Object.create(null), backupsSearchTimer: null, backupsGroup: null, backupsGroupsPage: 1, backupsListPage: 1, backupsSelected: null, backupsPreview: null, backupsSeq: 0, backupsPendingCode: null, backupsPoll: null, configsOpen: false, configSnapshot: null, configValues: null, configDraft: null, configReview: null, configLocalDirty: false, configBusy: false, gateKey: null, gateMessage: null, gateRetry: null };

var HTML_BOOLEAN_ATTRIBUTES = {
  allowfullscreen: true, async: true, autofocus: true, autoplay: true, checked: true,
  controls: true, default: true, defer: true, disabled: true, formnovalidate: true,
  hidden: true, inert: true, ismap: true, itemscope: true, loop: true, multiple: true,
  muted: true, nomodule: true, novalidate: true, open: true, playsinline: true,
  readonly: true, required: true, reversed: true, scoped: true, seamless: true, selected: true
};

function el(tag, props, children) {
  var node = document.createElement(tag);
  if (props) {
    Object.keys(props).forEach(function (key) {
      var value = props[key];
      if (key === "class") node.className = value;
      else if (key === "text") node.textContent = value;
      else if (key === "onclick") node.addEventListener("click", value);
      else if (key === "dataset") Object.keys(value).forEach(function (d) { node.dataset[d] = value[d]; });
      else if (value === null || value === undefined) return;
      else if (typeof value === "boolean") {
        var attributeName = key.toLowerCase();
        // Only HTML boolean attributes use presence/absence semantics. ARIA and other attributes need
        // their literal "true"/"false" value; disabled="false" would still disable a control.
        if (attributeName.indexOf("aria-") === 0 || !Object.prototype.hasOwnProperty.call(HTML_BOOLEAN_ATTRIBUTES, attributeName)) {
          node.setAttribute(key, String(value));
        } else if (value) {
          node.setAttribute(key, "");
        }
      } else {
        node.setAttribute(key, value);
      }
    });
  }
  (children || []).forEach(function (child) {
    if (child === null || child === undefined) return;
    node.appendChild(typeof child === "string" ? document.createTextNode(child) : child);
  });
  return node;
}

// ---- M13a: internationalization -----------------------------------------------------------------
// The server owns the language list: /i18n/index.json names every language it has (the bundled ones plus any
// plugins/velocityconduit/lang/<code>.yml an administrator added), and /i18n/<code>.json serves one language's messages
// as a flat map. Adding a language therefore needs no change here. Nothing is fetched from a translation service. t() looks a key up in the active locale, then in English. A key missing from both is
// shown as readable words (never as "configs.save"), and the localization check fails the build long before that happens.
// Values are plain text: they are only ever assigned through textContent or attributes, never parsed as markup.
var DEFAULT_LOCALE = "en";
var LOCALE_STORAGE_KEY = "vc-weditor-locale";
var LOCALE_CODE = /^[a-z]{2,3}(?:-[a-z0-9]{2,8})?$/;
// M21: the theme. Automatic (nothing stored) follows the system through prefers-color-scheme in style.css; Light and
// Dark are an explicit choice, stored in this browser like the language and applied before anything is drawn.
var THEME_STORAGE_KEY = "vc-weditor-theme";
var THEMES = ["auto", "light", "dark"];
function storedTheme() {
  try {
    var value = window.localStorage ? window.localStorage.getItem(THEME_STORAGE_KEY) : null;
    return value === "light" || value === "dark" ? value : "auto";
  } catch (ignored) { return "auto"; }
}
function applyTheme(theme) {
  if (theme === "light" || theme === "dark") document.documentElement.setAttribute("data-theme", theme);
  else document.documentElement.removeAttribute("data-theme");
}
function setTheme(theme) {
  try {
    if (window.localStorage) {
      if (theme === "light" || theme === "dark") window.localStorage.setItem(THEME_STORAGE_KEY, theme);
      else window.localStorage.removeItem(THEME_STORAGE_KEY);
    }
  } catch (ignored) {}
  applyTheme(theme);
  renderThemeToggle();
}
function nextTheme(theme) { return THEMES[(THEMES.indexOf(theme) + 1) % THEMES.length]; }
// Named in full so the language check can see each key is used.
function themeName(theme) {
  if (theme === "light") return t("shell.theme.light");
  if (theme === "dark") return t("shell.theme.dark");
  return t("shell.theme.auto");
}
function renderThemeToggle() {
  var button = document.getElementById("theme-toggle");
  if (!button) return;
  var theme = storedTheme();
  var label = t("shell.themeButton", { current: themeName(theme), next: themeName(nextTheme(theme)) });
  button.setAttribute("data-theme-choice", theme);
  button.setAttribute("aria-label", label);
  button.title = label;
}
applyTheme(storedTheme());
// languages: [{ code, name }] from the server; English alone until (or unless) the list loads.
var I18N = { locale: DEFAULT_LOCALE, bundles: Object.create(null), loading: Object.create(null), languages: [{ code: DEFAULT_LOCALE, name: "English" }] };

function availableLocale(code) {
  return I18N.languages.some(function (language) { return language.code === code; });
}

function normalizeLocale(raw) {
  var code = String(raw || "").trim().toLowerCase().replace(/_/g, "-");
  if (!code) return null;
  if (availableLocale(code)) return code;
  var base = code.split("-")[0];
  return availableLocale(base) ? base : null;
}

// A malformed or missing list leaves English as the only choice; the page still works.
function installLanguageList(raw) {
  var seen = Object.create(null);
  var list = (raw && Array.isArray(raw.languages) ? raw.languages : []).filter(function (language) {
    if (!language || typeof language.code !== "string" || !LOCALE_CODE.test(language.code) || seen[language.code]) return false;
    seen[language.code] = true;
    return true;
  }).map(function (language) {
    var name = typeof language.name === "string" && language.name.trim() ? language.name.trim().slice(0, 64) : language.code;
    return { code: language.code, name: name };
  });
  if (!seen[DEFAULT_LOCALE]) list.unshift({ code: DEFAULT_LOCALE, name: "English" });
  I18N.languages = list;
  return list;
}

function fetchLanguageList() {
  return fetch("/i18n/index.json", { credentials: "same-origin", headers: { Accept: "application/json" } })
    .then(function (response) { if (!response.ok) throw new Error("HTTP " + response.status); return response.json(); })
    .then(installLanguageList)
    .catch(function (error) { console.warn("The language list could not be loaded; English is used.", error); return I18N.languages; });
}

// Only the language code is stored: a harmless display preference, never a session, pairing or apply secret.
function storedLocale() {
  try { return window.localStorage ? normalizeLocale(window.localStorage.getItem(LOCALE_STORAGE_KEY)) : null; }
  catch (ignored) { return null; }
}

function storeLocale(locale) {
  try { if (window.localStorage) window.localStorage.setItem(LOCALE_STORAGE_KEY, locale); } catch (ignored) {}
}

// An explicit earlier choice wins; otherwise the first supported browser language; otherwise English.
function preferredLocale() {
  var stored = storedLocale();
  if (stored) return stored;
  var languages = (navigator.languages && navigator.languages.length) ? navigator.languages : [navigator.language];
  for (var i = 0; i < languages.length; i++) {
    var match = normalizeLocale(languages[i]);
    if (match) return match;
  }
  return DEFAULT_LOCALE;
}

function installLocaleBundle(locale, bundle) {
  if (!bundle || typeof bundle !== "object" || Array.isArray(bundle)) return false;
  var clean = Object.create(null);
  Object.keys(bundle).forEach(function (key) { if (typeof bundle[key] === "string") clean[key] = bundle[key]; });
  I18N.bundles[locale] = clean;
  return true;
}

function fetchLocaleBundle(locale) {
  if (I18N.bundles[locale]) return Promise.resolve(true);
  if (I18N.loading[locale]) return I18N.loading[locale];
  var request = fetch("/i18n/" + locale + ".json", { credentials: "same-origin", headers: { Accept: "application/json" } })
    .then(function (response) { if (!response.ok) throw new Error("HTTP " + response.status); return response.json(); })
    .then(function (bundle) { return installLocaleBundle(locale, bundle); })
    .catch(function (error) { console.warn("Locale bundle " + locale + " could not be loaded; English is used instead.", error); return false; })
    .then(function (ok) { delete I18N.loading[locale]; return ok; });
  I18N.loading[locale] = request;
  return request;
}

// Resolves once English (the fallback) and the requested locale are available; a failed locale falls back to English.
function loadLocale(locale) {
  var target = normalizeLocale(locale) || DEFAULT_LOCALE;
  return fetchLocaleBundle(DEFAULT_LOCALE).then(function () {
    return target === DEFAULT_LOCALE ? true : fetchLocaleBundle(target);
  }).then(function (ok) {
    I18N.locale = ok ? target : DEFAULT_LOCALE;
    return I18N.locale;
  });
}

function i18nLookup(key) {
  var active = I18N.bundles[I18N.locale];
  if (active && typeof active[key] === "string") return active[key];
  var fallback = I18N.bundles[DEFAULT_LOCALE];
  if (fallback && typeof fallback[key] === "string") return fallback[key];
  return null;
}

function humanizeI18nKey(key) {
  var last = String(key || "").split(".").pop() || "";
  var words = last.replace(/([a-z0-9])([A-Z])/g, "$1 $2").replace(/[-_]+/g, " ").toLowerCase();
  return words ? words.charAt(0).toUpperCase() + words.slice(1) : "";
}

function formatNumber(value) {
  try { return new Intl.NumberFormat(I18N.locale).format(value); } catch (ignored) { return String(value); }
}

function interpolateText(template, params) {
  return String(template).replace(/\{([A-Za-z0-9_]+)\}/g, function (whole, name) {
    if (!params || !Object.prototype.hasOwnProperty.call(params, name)) return whole;
    var value = params[name];
    if (typeof value === "number") return formatNumber(value);
    return value === null || value === undefined ? "" : String(value);
  });
}

// t("configs.title") or t("configs.default", { value: "8" }). Parameters are inserted as text, never as markup.
function t(key, params) {
  var template = i18nLookup(key);
  if (template === null) {
    if (window.console && console.warn) console.warn("Missing translation: " + key);
    return humanizeI18nKey(key);
  }
  return interpolateText(template, params);
}

// Registry display text (event labels, condition phrases, field help, action-list names, trigger settings) arrives from
// the server in English, because the same text also drives logic such as grouping settings. tx() shows it in the active
// language at the moment it is displayed: the English catalog lists every registry text under a registry.* key, and the
// key's translation is used when the active language has one. Anything else is returned unchanged.
var REGISTRY_INDEX = { bundle: null, map: null };
function tx(text) {
  if (text === null || text === undefined) return text;
  var source = String(text);
  var english = I18N.bundles[DEFAULT_LOCALE];
  if (!source || !english || I18N.locale === DEFAULT_LOCALE) return source;
  if (REGISTRY_INDEX.bundle !== english) {
    var map = Object.create(null);
    Object.keys(english).forEach(function (key) {
      if (key.indexOf("registry.") === 0 && !(english[key] in map)) map[english[key]] = key;
    });
    REGISTRY_INDEX.bundle = english;
    REGISTRY_INDEX.map = map;
  }
  var key = REGISTRY_INDEX.map[source.trim()];
  var active = I18N.bundles[I18N.locale];
  return key && active && typeof active[key] === "string" ? active[key] : source;
}

// Core messages (validation problems, editor refusals, API errors) arrive as English text plus { key, params }. In
// English the server's text is shown as it is; in another language the key is rendered with its parameters (a nested
// { key, params } is rendered first). A key the language does not translate falls back to the English text.
function renderServerText(obj) {
  if (!obj || typeof obj !== "object" || typeof obj.key !== "string") return null;
  var params = {};
  var raw = obj.params && typeof obj.params === "object" ? obj.params : {};
  Object.keys(raw).forEach(function (name) {
    var value = raw[name];
    params[name] = value && typeof value === "object" ? (renderServerText(value) || "") : (value === null || value === undefined ? "" : String(value));
  });
  if (obj.key === "raw") return String(params.text || "");
  if (obj.key === "join") {
    var parts = [];
    for (var i = 0; Object.prototype.hasOwnProperty.call(params, String(i)); i++) parts.push(params[String(i)]);
    return parts.join(params.separator || "");
  }
  var active = I18N.bundles[I18N.locale];
  var english = I18N.bundles[DEFAULT_LOCALE];
  var template = active && typeof active[obj.key] === "string" ? active[obj.key]
    : (english && typeof english[obj.key] === "string" ? english[obj.key] : null);
  if (template === null) return null;
  return interpolateText(template, params);
}

// A server message ({ message, text }) in the active language; English (or fallback) when it has no key.
function serverMessage(body, fallback) {
  var english = body && body.message !== undefined && body.message !== null ? String(body.message) : "";
  var shown = body ? diagText(body.text, english) : english;
  return shown ? shown : (fallback === undefined ? "" : fallback);
}

function diagText(obj, fallback) {
  if (I18N.locale === DEFAULT_LOCALE || !obj) return fallback;
  var rendered = renderServerText(obj);
  return rendered === null ? fallback : rendered;
}

// A validation row in the active language; the route ("action 2") the server put before the message stays as it is.
function feedbackDetail(row) {
  var detail = row && row.detail !== undefined && row.detail !== null ? String(row.detail) : "";
  if (!row || !row.text) return detail;
  var message = diagText(row.text, null);
  if (message === null) return detail;
  var where = row.where ? String(row.where) : "";
  return where && detail.indexOf(where + ": ") === 0 ? where + ": " + message : message;
}

// The same lookup under a second name, for the few functions that keep a local variable called "t" (a trigger).
function i18nT(key, params) { return t(key, params); }

// Plural-aware lookup: key.one / key.few / key.other ... chosen by the locale's plural rules; {count} is always available.
function tn(key, count, params) {
  var category = "other";
  try { category = new Intl.PluralRules(I18N.locale).select(count); } catch (ignored) { category = count === 1 ? "one" : "other"; }
  var merged = Object.assign({ count: count }, params || {});
  if (i18nLookup(key + "." + category) !== null) return t(key + "." + category, merged);
  return t(key + ".other", merged);
}

// Static shell text in index.html carries data-i18n="key" (text) and data-i18n-attr="attr:key;attr:key" (attributes).
function applyStaticTranslations(root) {
  var scope = root || document;
  Array.prototype.forEach.call(scope.querySelectorAll("[data-i18n]"), function (node) {
    node.textContent = t(node.getAttribute("data-i18n"));
  });
  Array.prototype.forEach.call(scope.querySelectorAll("[data-i18n-attr]"), function (node) {
    String(node.getAttribute("data-i18n-attr")).split(";").forEach(function (pair) {
      var at = pair.indexOf(":");
      if (at <= 0) return;
      var attribute = pair.slice(0, at).trim();
      var key = pair.slice(at + 1).trim();
      if (/^(?:aria-[a-z]+|title|placeholder|alt)$/.test(attribute) && key) node.setAttribute(attribute, t(key));
    });
  });
  if (!root) {
    document.documentElement.setAttribute("lang", I18N.locale);
    document.title = t("shell.documentTitle");
    // the theme button's label names the current and the next theme, not just "Theme"
    renderThemeToggle();
  }
}

function renderLocalePicker() {
  var select = document.getElementById("locale-select");
  if (!select) return;
  select.textContent = "";
  I18N.languages.forEach(function (language) {
    // Each language is named in its own language (meta.name in its file) so it can be found whatever the current locale is.
    var option = el("option", { value: language.code, lang: language.code, text: language.name });
    if (language.code === I18N.locale) option.selected = true;
    select.appendChild(option);
  });
  select.value = I18N.locale;
  // One language needs no picker.
  var picker = select.closest ? select.closest(".locale-picker") : null;
  if (picker) picker.classList.toggle("hidden", I18N.languages.length < 2);
}

// Switching language re-renders only the localized views from in-memory state. It never refetches definitions, touches the
// Commands/Triggers draft, discards the Configs values being edited, or sends anything to the server.
function setLocale(locale) {
  var target = normalizeLocale(locale) || DEFAULT_LOCALE;
  storeLocale(target);
  return loadLocale(target).then(function (active) {
    applyStaticTranslations();
    renderLocalePicker();
    // M19d: applyStaticTranslations just reset the top bar's section breadcrumb to its static fallback text;
    // syncWorkspaceTabs is what redraws it (and the rail's active state) from the current, language-independent state.
    if (state.session) syncWorkspaceTabs();
    labelExplorerResizer();
    // The session clock pill (and its "+ 15 minutes") is built once and then only ticks; rebuild it in the new language.
    var clockHost = document.getElementById("session-clock-host");
    if (clockHost) { clockHost.remove(); paintSessionClock(); }
    if (state.session) renderSession();
    else if (state.gateKey) gateT(state.gateKey, state.gateRetry);
    else if (state.gateMessage !== null && state.gateMessage !== undefined) gate(state.gateMessage, state.gateRetry);
    if (state.configsOpen && state.configSnapshot) renderConfigs();
    if (state.helpOpen) renderWikiView();
    // Commands/Triggers: the Explorer and the draft banner redraw from memory. The open definition is read again (a
    // GET, no draft change) only when nothing typed is waiting to be saved, so a language switch never loses input.
    if (state.session && state.listBody) renderList(state.listBody);
    if (state.session) renderDraftPanel();
    if (state.session && state.selected && !state.helpOpen && !state.configsOpen && !state.backupsOpen && !hasUnsavedInput()) refreshDetail();
    return active;
  });
}

function initI18n() {
  return fetchLanguageList().then(function () { return loadLocale(preferredLocale()); }).then(function () {
    applyStaticTranslations();
    renderLocalePicker();
    labelExplorerResizer();
  }, function () {
    applyStaticTranslations();
    renderLocalePicker();
  });
}

// Free-text fields (chat messages, titles, MOTD lines, anything MiniMessage) are shown as a wrapping, auto-growing
// textarea instead of a one-line input, so long text stays fully visible while editing. Real line breaks are kept
// exactly as stored (multi-line messages are normal): Enter inserts a new line, Ctrl/Cmd+Enter saves the command form.
var LONG_TEXT_KEY = /(^|[-_.])(message|msg|text|title|subtitle|actionbar|motd|reason|line|description|format|prefix|suffix)s?($|[-_.])/i;
function isLongTextSpec(spec) {
  if (!spec) return false;
  if (LONG_TEXT_KEY.test(String(spec.key || ""))) return true;
  return /minimessage|chat text|&-code|motd/i.test(String(spec.help || ""));
}
// Browsers with CSS field-sizing (Chrome/Edge 123+, Safari 26+) size the textarea to its content natively, including
// programmatic value changes and the moment the form becomes visible. Everywhere else a JS fallback does the same.
var NATIVE_FIELD_SIZING = !!(window.CSS && CSS.supports && CSS.supports("field-sizing", "content"));
// Long-text fields (message, title, MOTD...) can be tall, so they are listed after every short field; the relative order
// inside each group is the server's own.
function orderFieldSpecs(specs) {
  var list = specs || [];
  var short = list.filter(function (spec) { return !isLongTextSpec(spec); });
  var long = list.filter(function (spec) { return isLongTextSpec(spec); });
  return short.concat(long);
}
function autoGrowTextarea(node) {
  if (NATIVE_FIELD_SIZING || !node || node.tagName !== "TEXTAREA") return;
  node.style.height = "auto";
  // scrollHeight is 0 while the form is hidden or detached; keep height:auto so CSS min-height applies, and the
  // ResizeObserver below grows it again as soon as it is shown.
  if (node.scrollHeight > 0) node.style.height = (node.scrollHeight + 2) + "px";
}
// Two-way scroll sync between a long-text textarea and its Server view. The two panes wrap text differently, so they
// are kept at the same relative position (0% = top, 100% = bottom) rather than the same pixel offset. A lock marks the
// pane that was just moved from code so its own scroll event is not echoed back, which would make the panes fight.
function linkLinePreviewScroll(area, box) {
  var lock = null;
  function hold(target) {
    lock = target;
    if (window.requestAnimationFrame) window.requestAnimationFrame(function () { if (lock === target) lock = null; });
    else lock = null;
  }
  function range(node) { return node.scrollHeight - node.clientHeight; }
  function follow(from, to) {
    from.addEventListener("scroll", function () {
      if (lock === from) return;
      var fromMax = range(from);
      var toMax = range(to);
      if (fromMax <= 0 || toMax <= 0) return;
      hold(to);
      to.scrollTop = (from.scrollTop / fromMax) * toMax;
    });
  }
  follow(area, box);
  follow(box, area);
  return {
    // Called just before the Server view is rebuilt: rebuilding resets its scroll, which must not move the textarea.
    lockBox: function () { hold(box); },
    // Called right after the rebuild: put the Server view back at the textarea's relative position.
    align: function () {
      var areaMax = range(area);
      var boxMax = range(box);
      box.scrollTop = areaMax > 0 && boxMax > 0 ? (area.scrollTop / areaMax) * boxMax : 0;
    }
  };
}
// Keep a small line-numbered "Server view" under a long-text textarea. It is created lazily, once the textarea has
// been attached, so every caller that builds the field the usual way gets it without further changes.
function syncLinePreview(node) {
  if (!node || node.tagName !== "TEXTAREA" || !node.classList.contains("field-textarea")) return;
  var box = node._linePreview;
  if (!box) {
    if (!node.parentNode) return;
    box = el("div", { class: "field-linepreview", "aria-hidden": "true" });
    node.parentNode.insertBefore(box, node.nextSibling);
    node._linePreview = box;
    node._lpSync = linkLinePreviewScroll(node, box);
  }
  node._lpSync.lockBox();
  box.textContent = "";
  if (!node.value) { box.hidden = true; return; }
  box.hidden = false;
  mcParseLines(node.value).forEach(function (segs, i) {
    var cell = el("span", { class: "lp-t" });
    if (segs.length) mcAppendSegments(cell, segs);
    else cell.textContent = "\u00a0";
    box.appendChild(el("div", { class: "lp-row" }, [el("span", { class: "lp-n", text: String(i + 1) }), cell]));
  });
  node._lpSync.align();
}
function scheduleAutoGrow(node) {
  if (!node || node.tagName !== "TEXTAREA") return;
  syncLinePreview(node);
  autoGrowTextarea(node);
  if (window.requestAnimationFrame) window.requestAnimationFrame(function () { syncLinePreview(node); autoGrowTextarea(node); });
}
// Build the control for one schema field: a textarea for long text, a plain text input otherwise.
function createFieldControl(spec, props, value) {
  var v = value === undefined || value === null ? "" : String(value);
  if (!isLongTextSpec(spec)) {
    if (v !== "") props.value = v;
    return el("input", props);
  }
  var attrs = {};
  Object.keys(props).forEach(function (k) { if (k !== "type") attrs[k] = props[k]; });
  attrs["class"] = "field-textarea";
  attrs.rows = "2";
  attrs.wrap = "soft";
  attrs.spellcheck = "false";
  attrs.autocomplete = "off";
  var area = el("textarea", attrs);
  if (v !== "") { area.value = v; area.defaultValue = v; }
  area.addEventListener("input", function () { autoGrowTextarea(area); syncLinePreview(area); });
  area.addEventListener("focus", function () { autoGrowTextarea(area); });
  if (!NATIVE_FIELD_SIZING && window.ResizeObserver) {
    // Fires once when observed and again whenever the width changes or the field goes from hidden to visible, which
    // are exactly the moments a height measured earlier becomes wrong (the edit form is filled while still laying out).
    var lastWidth = -1;
    new ResizeObserver(function () {
      var w = area.clientWidth;
      if (w !== lastWidth) { lastWidth = w; autoGrowTextarea(area); }
    }).observe(area);
  }
  scheduleAutoGrow(area);
  return area;
}
window.addEventListener("resize", function () {
  Array.prototype.forEach.call(document.querySelectorAll("textarea.field-textarea"), autoGrowTextarea);
});

// The server names a change by its enum (ADDED, REMOVED, CHANGED); the badge says it in the page's language.
var REVIEW_CHANGE_KINDS = { ADDED: "ui.renderReview.kind.added", REMOVED: "ui.renderReview.kind.removed", CHANGED: "ui.renderReview.kind.changed" };
function reviewChangeKind(kind) {
  var key = REVIEW_CHANGE_KINDS[String(kind || "CHANGED").toUpperCase()];
  return key ? t(key) : str(kind, "changed");
}

// Keep native select values as the source of truth, but render the menu in <body> so scrolling
// panes cannot clip it. Every option remains available in a bounded, independently scrollable list.
var selectUiSequence = 0;
function decorateSelect(select) {
  if (!select || select._selectUiSync) return select;
  var id = select.id || ("vc-select-" + (++selectUiSequence));
  var triggerId = id + "-control";
  var menuId = triggerId + "-listbox";
  var parent = select.parentNode;
  var wrapper = el("div", { class: "select-control" });
  var trigger = el("button", {
    id: triggerId, type: "button", class: "select-trigger", role: "combobox",
    "aria-haspopup": "listbox", "aria-expanded": "false", "aria-controls": menuId
  });
  var valueNode = el("span", { class: "select-value" });
  var chevron = el("span", { class: "select-chevron", "aria-hidden": "true", text: "▾" });
  trigger.appendChild(valueNode);
  trigger.appendChild(chevron);
  if (select.getAttribute("aria-label")) trigger.setAttribute("aria-label", select.getAttribute("aria-label"));
  if (select.hasAttribute("required") || select.getAttribute("aria-required") === "true") trigger.setAttribute("aria-required", "true");

  // Keep the visible label associated with the actual, keyboard-accessible control.
  Array.prototype.forEach.call(parent.querySelectorAll("label[for]"), function (label) {
    if (label.getAttribute("for") === select.id) label.setAttribute("for", triggerId);
  });
  parent.insertBefore(wrapper, select);
  wrapper.appendChild(trigger);
  wrapper.appendChild(select);
  select.classList.add("select-native-source");
  select.setAttribute("aria-hidden", "true");
  select.tabIndex = -1;

  var menu = null;
  var optionButtons = [];

  function sync() {
    var selected = select.options[select.selectedIndex];
    valueNode.textContent = (selected ? selected.textContent : t("ui.decorateSelect.chooseOption"));
    trigger.disabled = !!select.disabled;
    if (select.getAttribute("aria-invalid") === "true") trigger.setAttribute("aria-invalid", "true");
    else trigger.removeAttribute("aria-invalid");
    trigger.title = selected ? selected.textContent : "";
    if (menu) {
      optionButtons.forEach(function (button, index) {
        var option = select.options[index];
        var current = !!option && index === select.selectedIndex;
        button.setAttribute("aria-selected", String(current));
        button.classList.toggle("is-selected", current);
        button.disabled = !!(option && option.disabled);
      });
    }
  }

  function positionMenu() {
    if (!menu || !menu.isConnected) return;
    var rect = trigger.getBoundingClientRect();
    var padding = 8;
    var preferredMax = Math.min(320, Math.floor(window.innerHeight * 0.55));
    var estimatedHeight = Math.min(select.options.length * 38 + 8, preferredMax);
    var below = window.innerHeight - rect.bottom - padding;
    var above = rect.top - padding;
    var openAbove = below < Math.min(estimatedHeight, 150) && above > below;
    var available = openAbove ? above : below;
    var maxHeight = Math.max(80, Math.min(preferredMax, available));
    var width = Math.min(rect.width, window.innerWidth - padding * 2);
    var left = Math.max(padding, Math.min(rect.left, window.innerWidth - width - padding));
    menu.style.left = left + "px";
    menu.style.width = width + "px";
    menu.style.maxHeight = maxHeight + "px";
    menu.style.top = (openAbove ? Math.max(padding, rect.top - Math.min(estimatedHeight, maxHeight) - 4) : rect.bottom + 4) + "px";
  }

  function closeMenu(restoreFocus) {
    if (!menu) return;
    document.removeEventListener("pointerdown", onOutsidePointer, true);
    document.removeEventListener("keydown", onDocumentKeydown, true);
    window.removeEventListener("resize", positionMenu);
    window.removeEventListener("scroll", positionMenu, true);
    if (menu.parentNode) menu.parentNode.removeChild(menu);
    menu = null;
    optionButtons = [];
    trigger.setAttribute("aria-expanded", "false");
    trigger.removeAttribute("aria-activedescendant");
    if (restoreFocus && trigger.isConnected) trigger.focus();
  }

  function onOutsidePointer(event) {
    if (!wrapper.contains(event.target) && (!menu || !menu.contains(event.target))) closeMenu(false);
  }

  function onDocumentKeydown(event) {
    if (event.key === "Escape") {
      event.preventDefault();
      event.stopPropagation();
      closeMenu(true);
    }
  }

  function choose(option) {
    if (!option || option.disabled || select.disabled) return;
    var changed = select.value !== option.value;
    select.value = option.value;
    closeMenu(false);
    sync();
    if (changed) select.dispatchEvent(new Event("change", { bubbles: true }));
    if (trigger.isConnected) trigger.focus();
  }

  function focusOption(index) {
    if (!menu || !optionButtons.length) return;
    var enabled = optionButtons.map(function (button, i) { return { button: button, index: i }; })
      .filter(function (row) { return !row.button.disabled; });
    if (!enabled.length) return;
    var match = enabled.filter(function (row) { return row.index === index; })[0];
    if (!match) match = index < 0 ? enabled[enabled.length - 1] : enabled[0];
    match.button.focus();
    trigger.setAttribute("aria-activedescendant", match.button.id);
  }

  function openMenu() {
    if (select.disabled) return;
    if (menu) { closeMenu(false); return; }
    menu = el("div", { id: menuId, class: "select-menu", role: "listbox", "aria-label": trigger.getAttribute("aria-label") || id });
    optionButtons = [];
    Array.prototype.forEach.call(select.options, function (option, index) {
      var item = el("button", {
        id: menuId + "-option-" + index, type: "button", class: "select-option",
        role: "option", "aria-selected": String(index === select.selectedIndex),
        text: option.textContent
      });
      item.disabled = !!option.disabled;
      item.classList.toggle("is-selected", index === select.selectedIndex);
      item.addEventListener("click", function () { choose(option); });
      item.addEventListener("keydown", function (event) {
        var activeIndex = optionButtons.indexOf(item);
        if (event.key === "ArrowDown" || event.key === "ArrowUp") {
          event.preventDefault();
          focusOption(activeIndex + (event.key === "ArrowDown" ? 1 : -1));
        } else if (event.key === "Home") {
          event.preventDefault(); focusOption(0);
        } else if (event.key === "End") {
          event.preventDefault(); focusOption(optionButtons.length - 1);
        } else if (event.key === "Enter" || event.key === " ") {
          event.preventDefault(); choose(option);
        }
      });
      optionButtons.push(item);
      menu.appendChild(item);
    });
    if (!optionButtons.length) menu.appendChild(el("div", { class: "select-empty", role: "option", "aria-disabled": "true", text: t("ui.decorateSelect.noOptionsAvailable") }));
    document.body.appendChild(menu);
    trigger.setAttribute("aria-expanded", "true");
    positionMenu();
    document.addEventListener("pointerdown", onOutsidePointer, true);
    document.addEventListener("keydown", onDocumentKeydown, true);
    window.addEventListener("resize", positionMenu);
    window.addEventListener("scroll", positionMenu, true);
    focusOption(select.selectedIndex);
  }

  trigger.addEventListener("click", function () { openMenu(); });
  trigger.addEventListener("keydown", function (event) {
    if (event.key === "ArrowDown" || event.key === "ArrowUp" || event.key === "Enter" || event.key === " ") {
      event.preventDefault();
      if (!menu) openMenu();
      else focusOption(event.key === "ArrowUp" ? optionButtons.length - 1 : Math.max(0, select.selectedIndex));
    }
  });
  select.addEventListener("change", sync);
  select._selectUiSync = sync;
  sync();
  return select;
}

function apiError(message, status, kind, body) {
  var e = new Error(message);
  e.status = status;
  e.kind = kind;
  e.body = body || null;
  return e;
}

function statusText(s) {
  if (s === 403) return t("ui.statusText.youDoNotHave");
  if (s === 404) return t("ui.statusText.notFoundMayHave");
  if (s === 409) return t("ui.statusText.draftChangedServerReload");
  if (s === 429) return t("ui.statusText.tooManyRequestsWait");
  if (s >= 500) return t("ui.statusText.serverErrorCheckProxy", { s: s });
  return t("ui.statusText.requestFailed", { s: s });
}

// Every failure is normalised: kind "network" (status 0, unreachable or timeout) or "http". Anything without a kind is a
// bug or malformed data on this side and is reported generically by handle().
function rawApi(path, options) {
  options = options || {};
  var startedAt = nowMs();
  var headers = { "Accept": "application/json" };
  if (options.body) headers["Content-Type"] = "application/json";
  if (state.csrf && options.method && options.method !== "GET") headers["X-CSRF-Token"] = state.csrf;
  var ctrl = window.AbortController ? new AbortController() : null;
  var timer = ctrl ? setTimeout(function () { ctrl.abort(); }, 15000) : null;
  return fetch(path, {
    method: options.method || "GET",
    headers: headers,
    credentials: "same-origin",
    // Browsing data is live filesystem state; bypass cached empty listings from older editor sessions.
    cache: "no-store",
    body: options.body ? JSON.stringify(options.body) : undefined,
    signal: ctrl ? ctrl.signal : undefined
  }).then(function (response) {
    clearTimeout(timer);
    return response.json().catch(function () { return null; }).then(function (body) {
      if (!response.ok) throw apiError(diagText(body && body.text, body && body.message) || statusText(response.status), response.status, "http", body);
      var result = body && typeof body === "object" ? body : {};
      noteAuthenticatedResponse(path, startedAt, result);
      return result;
    });
  }, function (err) {
    clearTimeout(timer);
    throw apiError((err && err.name === "AbortError" ? t("ui.rawApi.serverTookTooLong") : t("ui.rawApi.cannotReachServerCheck")), 0, "network");
  });
}

// M13F F2: Draft-mutating requests carry the Draft revision this page last saw. The server answers
// 409 REVISION_CONFLICT when the Draft changed elsewhere (Chat, another tab) and 409 DRAFT_SWITCH_REQUIRED when a
// different target holds unsaved edits; in both cases nothing was applied. Guarded requests run one at a time so each
// one sends the revision produced by the previous response instead of racing it.
var GUARDED_ROUTE = /^\/api\/(commands|triggers)\/([^\/?#]+)\/(?:form|field|actions|trigger|steps|subcommands)(?:[?#].*)?$/;
var guardedQueue = Promise.resolve();

function safeDecode(text) {
  try { return decodeURIComponent(text); } catch (ignored) { return text; }
}

function expectedDraftRevision(plural, encodedName) {
  var kind = plural === "triggers" ? "trigger" : "command";
  var name = safeDecode(encodedName).toLowerCase();
  var draft = state.draft;
  if (draft && draft.kind === kind && String(draft.name).toLowerCase() === name && typeof draft.revision === "number") return draft.revision;
  return 0;
}

function api(path, options) {
  options = options || {};
  var match = options.method === "POST" && options.body && typeof options.body === "object" ? GUARDED_ROUTE.exec(path) : null;
  if (!match) return rawApi(path, options);
  var run = function () {
    var body = Object.assign({}, options.body);
    if (body.revision === undefined) body.revision = expectedDraftRevision(match[1], match[2]);
    return rawApi(path, Object.assign({}, options, { body: body })).then(function (resp) {
      if (resp && resp.draft && typeof resp.draft === "object") state.draft = resp.draft;
      return resp;
    }, function (error) {
      noteDraftConflict(error);
      throw error;
    });
  };
  var result = guardedQueue.then(run, run);
  guardedQueue = result.then(function () {}, function () {});
  return result;
}

// "command" / "trigger" (as the server names a definition's kind) as a translated word.
function kindWordFor(kind) {
  var value = String(kind || "").toLowerCase();
  if (value === "command" || value === "commands") return t("ui.kind.command");
  if (value === "trigger" || value === "triggers") return t("ui.kind.trigger");
  return String(kind || "");
}

// The server's "enabled" / "disabled" state as a translated word.
function stateWordFor(value) {
  if (value === "enabled") return t("ui.state.enabled");
  if (value === "disabled") return t("ui.state.disabled");
  return str(value, t("ui.common.unknown"));
}

function noteDraftConflict(error) {
  var body = error && error.status === 409 && error.body && typeof error.body === "object" ? error.body : null;
  if (!body) return;
  if (body.code === "REVISION_CONFLICT") {
    // Adopt the server's current Draft and reload the definition, so the person sees what changed before repeating
    // the edit; keeping the stale revision would only fail again, adopting it without a reload would overwrite it.
    state.draft = body.draft && typeof body.draft === "object" ? body.draft : null;
    error.draftConflict = true;
    error.message = t("ui.conflict.revision", { expected: body.expectedRevision, revision: body.revision });
    setTimeout(function () { renderDraftPanel(); refreshDetail(); loadList(); }, 0);
  } else if (body.code === "DRAFT_SWITCH_REQUIRED") {
    var held = body.current || {};
    var wanted = body.requested || {};
    error.draftSwitchRequired = true;
    error.message = t("ui.conflict.switch", {
      heldKind: held.kind ? kindWordFor(held.kind) : t("ui.conflict.aDefinition"), heldName: str(held.name, "?"),
      wantedKind: wanted.kind ? kindWordFor(wanted.kind) : t("ui.conflict.anotherDefinition"), wantedName: str(wanted.name, "?")
    });
    setTimeout(renderDraftPanel, 0);
  }
}
// Keep the server's listener alive while a signed-in person is actively using the SPA, including local form edits
// that have not generated an API mutation yet. The server still owns the deadline and independently closes the socket.
// This is deliberately bounded: the ping only fires for 60s after real human input, and the interval itself is paused
// while the tab is hidden, so a backgrounded or idle tab never keeps the listener alive forever.
var lastHumanActivityAt = 0;
var lastActivityPingAt = 0;
var activityTimer = null;

function noteHumanActivity() {
  lastHumanActivityAt = Date.now();
}

function reconcileConsoleApplyStatus(body) {
  if (!state.awaitingConsoleApply || !body || body.draft != null) return false;
  state.awaitingConsoleApply = false;
  if (state.draft && state.draft.name) clearRecoveryScope(definitionScope(state.draft.kind || "", state.draft.name));
  state.draft = null;
  state.enabledOverrides = Object.create(null);
  return true;
}

function activityHeartbeat() {
  if (!state.session || !state.actor || document.visibilityState === "hidden") return;
  var now = Date.now();
  if (!lastHumanActivityAt || now - lastHumanActivityAt > 60_000 || now - lastActivityPingAt < 25_000) return;
  lastActivityPingAt = now;
  // M15c.4: with a draft open, the same bounded ping (visible tab, input in the last minute) also keeps that draft alive.
  // The answer carries the draft, so a console-confirmed apply is still noticed. An idle or hidden tab never gets here.
  var ping = state.draft ? api("/api/draft/touch", { method: "POST", body: {} }) : api("/api/session");
  ping.then(function (body) {
    if (body.csrfToken) state.csrf = body.csrfToken;
    // A console-confirmed apply closes the server-side draft but deliberately keeps this browser session alive.
    // Reconcile the visible editor when the operator returns from chat/console and the heartbeat sees draft=null.
    if (reconcileConsoleApplyStatus(body)) {
      hideReview();
      renderDraftPanel();
      loadList();
      refreshDetail();
      toast(t("ui.activityHeartbeat.consoleConfirmationSucceededYour"), "success");
    }
  }).catch(function (error) {
    if (error && error.status === 401) {
      state.csrf = null;
      state.session = null;
      gateT("gate.expired");
    } else if (error && error.kind === "network" && navigator.onLine !== false) {
      state.csrf = null;
      state.session = null;
      gateT("gate.unreachable", loadSession);
    }
  });
}

function startActivityHeartbeat() {
  if (activityTimer === null) activityTimer = setInterval(activityHeartbeat, 15_000);
}

function stopActivityHeartbeat() {
  if (activityTimer !== null) {
    clearInterval(activityTimer);
    activityTimer = null;
  }
}

function installActivityHeartbeat() {
  ["pointerdown", "pointermove", "keydown", "input", "scroll", "touchstart"].forEach(function (eventName) {
    document.addEventListener(eventName, noteHumanActivity, { passive: true });
  });
  document.addEventListener("visibilitychange", function () {
    if (document.visibilityState === "hidden") {
      stopActivityHeartbeat();
    } else {
      noteHumanActivity();
      // Force an immediate session/draft refresh when returning from the console instead of waiting for the next timer.
      lastActivityPingAt = 0;
      startActivityHeartbeat();
      activityHeartbeat();
      resumeIfSignedInElsewhere();
    }
  });
  if (document.visibilityState !== "hidden") startActivityHeartbeat();
}



// ---- M15a: export ------------------------------------------------------------------------------------
// Read-only: the server builds YAML from the STORED files (never the open draft) and the page offers it as a download or
// a copy. A summary is shown first so a person sees what is in it, what is privileged and what is left out.
var EXPORT_TITLE_KEYS = { definition: "ui.export.title.definition", file: "ui.export.title.file", chain: "ui.export.title.chain", all: "ui.export.title.all" };
var EXPORT_DIRECTION_KEYS = { down: "ui.export.direction.down", up: "ui.export.direction.up", both: "ui.export.direction.both" };

function exportQuery(params) {
  return Object.keys(params).filter(function (key) { return params[key] !== undefined && params[key] !== null && params[key] !== ""; })
    .map(function (key) { return encodeURIComponent(key) + "=" + encodeURIComponent(params[key]); }).join("&");
}

function fetchExport(params) {
  var startedAt = nowMs();
  return fetch("/api/export?" + exportQuery(params), { credentials: "same-origin", cache: "no-store" }).then(function (response) {
    if (!response.ok) {
      return response.json().catch(function () { return null; }).then(function (body) {
        throw apiError(diagText(body && body.text, body && body.message) || statusText(response.status), response.status, "http", body);
      });
    }
    noteSessionRenewed(startedAt);
    var match = /filename="([^"]+)"/.exec(response.headers.get("Content-Disposition") || "");
    return response.blob().then(function (blob) { return { blob: blob, filename: match ? match[1] : "export.yml" }; });
  }, function () { throw apiError(t("ui.rawApi.cannotReachServerCheck"), 0, "network"); });
}

function downloadExport(params) {
  return fetchExport(params).then(function (result) {
    var url = URL.createObjectURL(result.blob);
    var link = el("a", { href: url, download: result.filename, class: "offscreen" });
    document.body.appendChild(link);
    link.click();
    document.body.removeChild(link);
    setTimeout(function () { URL.revokeObjectURL(url); }, 4000);
    toast(t("ui.export.downloaded", { file: result.filename }), "success");
  }).catch(function (error) { if (error && error.status === 401) fail(error); else toast(t("ui.export.failed", { message: str(error && error.message) }), "error"); });
}

function copyExport(params) {
  return fetchExport(params).then(function (result) { return result.blob.text(); }).then(function (text) { copyText(text); })
    .catch(function (error) { if (error && error.status === 401) fail(error); else toast(t("ui.export.failed", { message: str(error && error.message) }), "error"); });
}

function exportSummaryNodes(plan) {
  var nodes = [];
  nodes.push(el("p", { class: "export-line", text: t("ui.export.summary", { file: plan.filename, size: formatBytes(plan.size), count: tn("ui.export.definitions", plan.definitions) }) }));
  if (plan.privileged > 0) nodes.push(el("p", { class: "export-warn", text: tn("ui.export.privileged", plan.privileged) }));
  if (plan.draftOpen) nodes.push(el("p", { class: "export-warn", text: t("ui.export.draftOpen") }));
  if (plan.commentsKept === false) nodes.push(el("p", { class: "export-warn", text: t("ui.export.commentsDropped") }));
  (plan.dangling || []).length && nodes.push(el("p", { class: "export-warn", text: t("ui.export.dangling", { list: plan.dangling.join(", ") }) }));
  (plan.notes || []).forEach(function (note) { nodes.push(el("p", { class: "muted small", text: diagText(note.text, note.message) })); });
  return nodes;
}

function formatBytes(size) {
  var n = Number(size) || 0;
  if (n < 1024) return n + " B";
  if (n < 1024 * 1024) return (n / 1024).toFixed(1) + " KiB";
  return (n / (1024 * 1024)).toFixed(1) + " MiB";
}

// One dialog for every scope: it asks the server for a plan, shows it, and downloads (or copies) on request. A chain also
// lets the person untick triggers and choose the direction; the plan is asked again after each change.
function openExportDialog(base) {
  var content = el("div", { class: "export-dialog", "aria-live": "polite" });
  var params = Object.assign({}, base);
  var unticked = Object.create(null);
  var members = [];
  var seq = 0;
  var downloadParams = function () {
    var out = Object.assign({}, params);
    if (base.scope === "chain") {
      var keep = members.filter(function (name) { return !unticked[name]; });
      if (keep.length !== members.length) out.include = keep.join(",");
    }
    return out;
  };

  function draw(plan) {
    content.textContent = "";
    members = plan.members.map(function (m) { return m.name; });
    if (base.scope === "chain") {
      var direction = el("select", { id: "export-direction", "aria-label": t("ui.export.directionLabel") });
      ["down", "up", "both"].forEach(function (value) {
        var option = el("option", { value: value, text: t(EXPORT_DIRECTION_KEYS[value]) });
        if ((params.direction || "down") === value) option.selected = true;
        direction.appendChild(option);
      });
      direction.addEventListener("change", function () { params.direction = direction.value; unticked = Object.create(null); load(); });
      content.appendChild(el("label", { class: "export-direction", for: "export-direction", text: t("ui.export.directionLabel") + " " }, [direction]));
      var list = el("ul", { class: "export-members", "aria-label": t("ui.export.members") });
      plan.members.forEach(function (member, index) {
        var box = el("input", { type: "checkbox", id: "export-member-" + index, checked: !unticked[member.name], disabled: index === 0 });
        box.addEventListener("change", function () { if (box.checked) delete unticked[member.name]; else unticked[member.name] = true; refreshSummary(); });
        list.appendChild(el("li", null, [box, el("label", { for: "export-member-" + index, text: " " + member.name + (member.privileged ? " (!)" : "") })]));
      });
      content.appendChild(list);
    }
    content.appendChild(el("div", { class: "export-summary" }));
    if (base.scope !== "all") {
      content.appendChild(el("button", { type: "button", id: "export-copy", class: "link", text: t("ui.export.copy"), onclick: function () { copyExport(downloadParams()); } }));
    }
    refreshSummary(plan);
  }

  var lastPlan = null;
  function refreshSummary(plan) {
    if (plan) lastPlan = plan;
    var host = content.querySelector(".export-summary");
    if (!host || !lastPlan) return;
    host.textContent = "";
    var keep = members.filter(function (name) { return !unticked[name]; });
    var shown = Object.assign({}, lastPlan, { definitions: base.scope === "chain" ? keep.length : lastPlan.definitions });
    if (base.scope === "chain") {
      shown.dangling = [];
      shown.privileged = lastPlan.members.filter(function (m) { return !unticked[m.name] && m.privileged; }).length;
    }
    exportSummaryNodes(shown).forEach(function (node) { host.appendChild(node); });
    if (base.scope === "chain" && keep.length !== members.length) {
      host.appendChild(el("p", { class: "muted small", text: t("ui.export.untickedHint") }));
    }
  }

  function load() {
    var mine = ++seq;
    content.textContent = "";
    content.appendChild(el("p", { class: "muted", text: t("ui.export.preparing") }));
    api("/api/export/plan?" + exportQuery(params)).then(function (plan) {
      if (mine === seq) draw(plan);
    }).catch(function (error) {
      if (mine !== seq) return;
      if (error && error.status === 401) { fail(error); return; }
      content.textContent = "";
      content.appendChild(el("p", { class: "export-warn", role: "alert", text: t("ui.export.failed", { message: str(error && error.message) }) }));
    });
  }

  showConfirmDialog({
    title: t(EXPORT_TITLE_KEYS[base.scope], { name: base.name || base.file || "" }),
    message: "",
    confirmLabel: t("ui.export.download"),
    cancelLabel: t("ui.export.close"),
    content: content,
    onConfirm: function () { downloadExport(downloadParams()); }
  });
  load();
}

// ---- M15d.7: automatic retry when the server cannot be reached ---------------------------------------
// The gate for "unreachable" retries by itself with a growing pause, then gives up and offers the reconnect form (a restarted
// listener needs a new link). An attempt is the existing retry (loadSession): it resumes silently into the saved workspace,
// or answers 401 when the listener came back without its sessions, which opens the reconnect form.
var GATE_RETRY_DELAYS = [2000, 4000, 8000, 15000, 30000];
var GATE_RETRY_MAX = 12;
var gateRetryTimer = null;
var gateRetryTick = null;
var gateRetryAttempt = 0;

function gateRetryDelay(attempt) { return GATE_RETRY_DELAYS[Math.max(0, Math.min(attempt, GATE_RETRY_DELAYS.length - 1))]; }

function cancelGateRetry() {
  if (gateRetryTimer !== null) { clearTimeout(gateRetryTimer); gateRetryTimer = null; }
  if (gateRetryTick !== null) { clearInterval(gateRetryTick); gateRetryTick = null; }
  var note = document.getElementById("gate-retry-note");
  if (note) note.textContent = "";
}

function scheduleGateRetry(retry) {
  cancelGateRetry();
  if (gateRetryAttempt >= GATE_RETRY_MAX) {
    gateT("gate.retryGaveUp", function () { gateRetryAttempt = 0; retry(); });
    return;
  }
  var delay = gateRetryDelay(gateRetryAttempt);
  var due = nowMs() + delay;
  var note = document.getElementById("gate-retry-note");
  function paint() {
    if (!note) return;
    note.textContent = t("gate.retrying", { seconds: Math.max(0, Math.ceil((due - nowMs()) / 1000)), attempt: gateRetryAttempt + 1, max: GATE_RETRY_MAX });
  }
  function fire() {
    // Nothing is attempted while the tab is hidden; the next check comes a second later.
    if (document.visibilityState === "hidden") { gateRetryTimer = setTimeout(fire, 1000); return; }
    cancelGateRetry();
    gateRetryAttempt++;
    retry();
  }
  paint();
  gateRetryTick = setInterval(paint, 1000);
  gateRetryTimer = setTimeout(fire, delay);
}

// ---- M15b: import ------------------------------------------------------------------------------------
// A plan is built on the server from an upload and shown here; nothing is written until it has been reviewed and applied.
// The page keeps only the plan id and the review token, so a reload can show the plan again.
var IMPORT_STATUS_KEYS = { "new": "ui.import.status.new", identical: "ui.import.status.identical", conflict: "ui.import.status.conflict", invalid: "ui.import.status.invalid", reserved: "ui.import.status.reserved", badname: "ui.import.status.badname", blocked: "ui.import.status.blocked" };
var IMPORT_ACTION_KEYS = { skip: "ui.import.action.skip", "import": "ui.import.action.import", replace: "ui.import.action.replace", rename: "ui.import.action.rename" };
var IMPORT_ALLOWED = { "new": ["import", "skip", "rename"], conflict: ["skip", "replace", "rename"], reserved: ["skip", "rename"], badname: ["skip", "rename"] };

function uploadImport(body, name, type) {
  var startedAt = nowMs();
  return fetch("/api/import/plan?name=" + encodeURIComponent(name || "upload"), {
    method: "POST", credentials: "same-origin", cache: "no-store",
    headers: { "Content-Type": type, "X-CSRF-Token": state.csrf || "", "Accept": "application/json" }, body: body
  }).then(function (response) {
    return response.json().catch(function () { return null; }).then(function (parsed) {
      if (!response.ok) throw apiError(diagText(parsed && parsed.text, parsed && parsed.message) || statusText(response.status), response.status, "http", parsed);
      noteSessionRenewed(startedAt);
      return parsed || {};
    });
  }, function () { throw apiError(t("ui.rawApi.cannotReachServerCheck"), 0, "network"); });
}

function openImportDialog() {
  if (document.getElementById("import-overlay-host")) return;
  var previousFocus = document.activeElement;
  var plan = null;
  var token = null;
  var codeTimer = null;
  var body = el("div", { class: "import-body" });
  var title = el("h2", { id: "import-title", text: t("ui.import.title") });
  var dialog = el("div", { class: "confirm-dialog import-dialog", role: "dialog", "aria-modal": "true", "aria-labelledby": "import-title" }, [title, body]);
  var overlay = el("div", { id: "import-overlay-host", class: "confirm-overlay" }, [dialog]);

  function close() {
    if (codeTimer !== null) { clearInterval(codeTimer); codeTimer = null; }
    document.removeEventListener("keydown", onKey);
    if (overlay.parentNode) overlay.parentNode.removeChild(overlay);
    if (previousFocus && document.body.contains(previousFocus) && previousFocus.focus) previousFocus.focus();
  }
  function onKey(event) { if (event.key === "Escape") { event.preventDefault(); close(); } }
  overlay.addEventListener("click", function (event) { if (event.target === overlay) close(); });
  dialog.addEventListener("click", function (event) { event.stopPropagation(); });
  document.addEventListener("keydown", onKey);

  function fail(error) {
    if (error && error.status === 401) { close(); window.fail(error); return; }
    var box = body.querySelector(".import-error");
    if (!box) { box = el("p", { class: "export-warn import-error", role: "alert" }); body.insertBefore(box, body.firstChild); }
    box.textContent = str(error && error.message, t("ui.error.unexpected"));
  }

  function drawChoose() {
    body.textContent = "";
    plan = null;
    token = null;
    var file = el("input", { type: "file", id: "import-file", accept: ".yml,.yaml,.zip" });
    var paste = el("textarea", { id: "import-paste", rows: "6", spellcheck: "false", "aria-label": t("ui.import.pasteLabel") });
    var read = el("button", { type: "button", class: "primary", id: "import-read", text: t("ui.import.read") });
    function busy(on) { read.disabled = on; file.disabled = on; paste.disabled = on; }
    function send(data, name, type) {
      busy(true);
      uploadImport(data, name, type).then(function (result) { plan = result; drawPlan(); }, function (error) { busy(false); fail(error); });
    }
    file.addEventListener("change", function () {
      var picked = file.files && file.files[0];
      if (!picked) return;
      picked.arrayBuffer().then(function (buffer) { send(buffer, picked.name, /\.zip$/i.test(picked.name) ? "application/zip" : "application/x-yaml"); });
    });
    read.addEventListener("click", function () {
      if (!paste.value.trim()) { fail({ message: t("ui.import.nothingPasted") }); return; }
      send(paste.value, "pasted.yml", "application/x-yaml");
    });
    body.appendChild(el("p", { class: "muted", text: t("ui.import.intro") }));
    body.appendChild(el("label", { for: "import-file", text: t("ui.import.fileLabel") }));
    body.appendChild(file);
    body.appendChild(el("label", { for: "import-paste", text: t("ui.import.pasteLabel") }));
    body.appendChild(paste);
    body.appendChild(el("div", { class: "apply-actions" }, [
      el("button", { type: "button", class: "link", text: t("ui.export.close"), onclick: close }), read
    ]));
    file.focus();
  }

  function choose(item, action, name) {
    var entry = { id: item.id, action: action };
    if (name !== undefined) entry.name = name;
    api("/api/import/resolve", { method: "POST", body: { planId: plan.planId, items: [entry] } }).then(function (next) { plan = next; token = null; drawPlan(); }, fail);
  }

  function itemNode(item) {
    var allowed = IMPORT_ALLOWED[item.status] || ["skip"];
    var select = el("select", { id: "import-action-" + item.id, "aria-label": t("ui.import.chooseFor", { name: item.name }), disabled: allowed.length < 2 });
    allowed.forEach(function (action) {
      var option = el("option", { value: action, text: t(IMPORT_ACTION_KEYS[action]) });
      if (action === item.action) option.selected = true;
      select.appendChild(option);
    });
    select.addEventListener("change", function () {
      if (select.value === "rename") {
        var current = item.targetName && item.targetName !== item.name ? item.targetName : item.name + "-2";
        choose(item, "rename", current);
      } else choose(item, select.value);
    });
    var head = el("div", { class: "import-item-head" }, [
      el("span", { class: "badge import-status-" + item.status, text: t(IMPORT_STATUS_KEYS[item.status] || IMPORT_STATUS_KEYS.invalid) }),
      el("strong", { text: item.name }),
      el("span", { class: "muted small", text: item.kind }),
      item.privileged ? el("span", { class: "badge warn", text: t("ui.import.privilegedBadge") }) : null,
      el("span", { class: "import-choice" }, [select])
    ]);
    var li = el("li", { class: "import-item", id: "import-item-" + item.id }, [head]);
    if (item.summary) li.appendChild(el("p", { class: "muted small mono import-summary", text: item.summary }));
    if (item.action === "rename") {
      var name = el("input", { type: "text", id: "import-name-" + item.id, value: item.targetName, autocomplete: "off", spellcheck: "false", "aria-label": t("ui.import.newNameFor", { name: item.name }) });
      var apply = function () { if (name.value && name.value !== item.targetName) choose(item, "rename", name.value); };
      name.addEventListener("change", apply);
      li.appendChild(el("div", { class: "import-rename" }, [name]));
    }
    item.reasons.concat(item.errors).forEach(function (row) { li.appendChild(el("p", { class: "export-warn", text: diagText(row.text, row.message) })); });
    item.problems.forEach(function (row) { li.appendChild(el("p", { class: row.level === "ERROR" ? "export-warn import-problem" : "muted small", text: diagText(row.text, row.detail) })); });
    if (item.status === "conflict") {
      var diffHost = el("pre", { class: "import-diff hidden", id: "import-diff-" + item.id });
      li.appendChild(el("button", { type: "button", class: "link", id: "import-show-diff-" + item.id, text: t("ui.import.showDiff"), onclick: function () {
        if (!diffHost.classList.contains("hidden")) { diffHost.classList.add("hidden"); return; }
        api("/api/import/diff?planId=" + encodeURIComponent(plan.planId) + "&item=" + item.id).then(function (result) {
          diffHost.textContent = "";
          (result.lines || []).forEach(function (line) { diffHost.appendChild(el("span", { class: "diff-" + (line.op === "+" ? "add" : "del"), text: line.op + " " + line.text + "\n" })); });
          if (!result.available) diffHost.textContent = t("ui.import.noDiff");
          diffHost.classList.remove("hidden");
        }, fail);
      } }));
      li.appendChild(diffHost);
    }
    return li;
  }

  function drawPlan() {
    body.textContent = "";
    var counts = plan.counts;
    body.appendChild(el("p", { class: "import-totals", text: t("ui.import.counts", { imported: counts.imported, replaced: counts.replaced, skipped: counts.skipped, privileged: counts.privileged, warnings: counts.warnings }) }));
    plan.notes.forEach(function (note) { body.appendChild(el("p", { class: "muted small", text: diagText(note.text, note.message) })); });
    if (plan.block) body.appendChild(el("p", { class: "export-warn", role: "alert", text: diagText(plan.block.text, plan.block.message) }));
    plan.problems.forEach(function (row) { body.appendChild(el("p", { class: row.level === "ERROR" ? "export-warn" : "muted small", text: diagText(row.text, row.detail) })); });
    var list = el("ul", { class: "import-items", "aria-label": t("ui.import.itemsLabel") });
    plan.items.forEach(function (item) { list.appendChild(itemNode(item)); });
    body.appendChild(list);
    plan.files.forEach(function (file) {
      body.appendChild(el("p", { class: "muted small mono", text: t(file.created ? "ui.import.newFile" : "ui.import.changedFile", { path: file.path, count: file.definitions }) }));
    });
    var review = el("button", { type: "button", class: "primary", id: "import-review", text: t("ui.import.review"), disabled: !plan.canReview });
    review.addEventListener("click", function () {
      api("/api/import/review", { method: "POST", body: { planId: plan.planId } }).then(function (result) { token = result.token; drawReviewed(); }, fail);
    });
    body.appendChild(el("div", { class: "apply-actions" }, [
      el("button", { type: "button", class: "link", id: "import-discard", text: t("ui.import.discard"), onclick: function () { api("/api/import/cancel", { method: "POST", body: {} }).then(drawChoose, fail); } }),
      el("button", { type: "button", class: "link", text: t("ui.export.close"), onclick: close }),
      review
    ]));
    var first = body.querySelector("select:not(:disabled)") || review;
    if (first && first.focus) first.focus();
  }

  function drawReviewed() {
    body.textContent = "";
    var counts = plan.counts;
    body.appendChild(el("p", { text: t("ui.import.reviewedIntro") }));
    body.appendChild(el("p", { class: "import-totals", text: t("ui.import.counts", { imported: counts.imported, replaced: counts.replaced, skipped: counts.skipped, privileged: counts.privileged, warnings: counts.warnings }) }));
    plan.files.forEach(function (file) {
      body.appendChild(el("p", { class: "muted small mono", text: t(file.created ? "ui.import.newFile" : "ui.import.changedFile", { path: file.path, count: file.definitions }) }));
    });
    var back = el("button", { type: "button", class: "link", text: t("ui.import.back"), onclick: drawPlan });
    if (plan.privileged) {
      body.appendChild(el("p", { class: "export-warn", text: t("ui.import.needsConsole") }));
      var codeBox = el("div", { id: "import-code-box" });
      body.appendChild(codeBox);
      var getCode = el("button", { type: "button", class: "primary", id: "import-get-code", text: t("ui.import.getCode") });
      getCode.addEventListener("click", function () {
        getCode.disabled = true;
        api("/api/import/apply-code", { method: "POST", body: { planId: plan.planId } }).then(function (result) {
          codeBox.textContent = "";
          codeBox.appendChild(el("p", { text: t("ui.import.runCommand") }));
          codeBox.appendChild(el("code", { id: "import-code-command", text: result.command }));
          codeBox.appendChild(el("button", { type: "button", class: "link", text: t("gate.reconnect.copy"), onclick: function () { copyText(result.command); } }));
          codeBox.appendChild(el("p", { class: "muted small", id: "import-code-status", text: t("ui.import.waitingConsole") }));
          codeTimer = setInterval(function () {
            api("/api/import/apply-code/" + encodeURIComponent(result.code)).then(function (status) {
              if (status.status === "waiting") return;
              clearInterval(codeTimer);
              codeTimer = null;
              if (status.status === "confirmed" && status.applied) drawDone({ created: status.created || [], replaced: status.replaced || [] });
              else { var line = document.getElementById("import-code-status"); if (line) line.textContent = status.status === "confirmed" ? diagText(status.text, status.message) : t("ui.import.codeExpired"); getCode.disabled = false; }
            }, function () { /* a missed poll is retried */ });
          }, 2000);
        }, function (error) { getCode.disabled = false; fail(error); });
      });
      body.appendChild(el("div", { class: "apply-actions" }, [back, getCode]));
      return;
    }
    var apply = el("button", { type: "button", class: "primary", id: "import-apply", text: t("ui.import.apply") });
    apply.addEventListener("click", function () {
      apply.disabled = true;
      api("/api/import/apply", { method: "POST", body: { planId: plan.planId, token: token } }).then(drawDone, function (error) { apply.disabled = false; fail(error); });
    });
    body.appendChild(el("div", { class: "apply-actions" }, [back, apply]));
    apply.focus();
  }

  function drawDone(result) {
    if (codeTimer !== null) { clearInterval(codeTimer); codeTimer = null; }
    body.textContent = "";
    body.appendChild(el("p", { class: "import-done", role: "status", text: t("ui.import.done", { created: (result.created || []).length, replaced: (result.replaced || []).length }) }));
    (result.created || []).forEach(function (path) { body.appendChild(el("p", { class: "muted small mono", text: "+ " + path })); });
    (result.replaced || []).forEach(function (path) { body.appendChild(el("p", { class: "muted small mono", text: "~ " + path })); });
    if (result.warning) body.appendChild(el("p", { class: "export-warn", text: result.warning }));
    var done = el("button", { type: "button", class: "primary", id: "import-done", text: t("ui.export.close"), onclick: close });
    body.appendChild(el("div", { class: "apply-actions" }, [done]));
    loadList();
    refreshDetail();
    done.focus();
  }

  document.body.appendChild(overlay);
  // A plan that is already waiting on the server (a reload, another tab) is shown instead of asking for the file again.
  api("/api/import/plan").then(function (result) {
    if (result && result.plan) { plan = result.plan; drawPlan(); } else drawChoose();
  }, function () { drawChoose(); });
}

// ---- M15d: expiry warning and reconnect form -----------------------------------------------------
// The server reports relative durations on GET /api/session (timing). Every authenticated API call renews both the
// browser session and the listener's idle clock, so the page derives the deadline from the time each request STARTED
// (never later than the server's renewal, so it can only warn early) and resynchronises on every /api/session answer.
// Nothing here changes a lifetime: a background tab still does not keep anything alive.
var SESSION_WARN_MS = 120000;
// Message keys are named as whole strings (not built from parts) so the key-coverage check can see every one.
var EXPIRY_KEYS = { session: "ui.expiry.session", listener: "ui.expiry.listener", limit: "ui.expiry.limit" };
var EXPIRY_LIVE_KEYS = { 120: "ui.expiry.live120", 60: "ui.expiry.live60", 30: "ui.expiry.live30" };
var sessionClock = null; // { ttl, idle, hardAt, sessionEnd, idleEnd } in nowMs() units
var sessionWarnTimer = null;
var sessionTickTimer = null;
var sessionAnnounced = 0;
var RECONNECT_GATES = { "gate.retryGaveUp": true, "gate.expired": true, "gate.signedOut": true, "gate.signedOutNew": true, "gate.invalidLink": true, "gate.malformed": true, "gate.tooMany": true, "gate.hint": true };

function nowMs() { return window.performance && typeof performance.now === "function" ? performance.now() : Date.now(); }

function timingNumber(value) { return typeof value === "number" && isFinite(value) && value >= 0 ? value : null; }

// M15c.4: how long the draft survives without activity, as the server last said (read-only; the server owns the deadline).
var draftClock = null; // { ms, at } in nowMs() units

function noteDraftRemaining(ms, startedAt) {
  var left = timingNumber(ms);
  draftClock = left === null ? null : { ms: left, at: startedAt };
}

// Whole minutes left (at least 1), or null when the server did not say. Rounded up so it never promises less than it says.
function draftMinutesLeft() {
  if (!draftClock || !state.draft) return null;
  var left = draftClock.ms - (nowMs() - draftClock.at);
  return left <= 0 ? null : Math.max(1, Math.ceil(left / 60000));
}

function noteSessionTiming(timing, startedAt) {
  noteDraftRemaining(timing && typeof timing === "object" ? timing.draftRemainingMs : null, startedAt);
  var ttl = timing && typeof timing === "object" ? timingNumber(timing.sessionTtlMs) : null;
  var idle = timing && typeof timing === "object" ? timingNumber(timing.idleTimeoutMs) : null;
  var hard = timing && typeof timing === "object" ? timingNumber(timing.hardRemainingMs) : null;
  // An older server sends no timing: the feature switches itself off and today's behaviour remains.
  if (ttl === null || idle === null || hard === null || ttl <= 0 || idle <= 0) { clearSessionClock(); return; }
  // The server says how long each deadline has left (that includes time added with "+"); an older server that does not is
  // taken to have just renewed both for their full window.
  var sessionLeft = timingNumber(timing.sessionRemainingMs);
  var idleLeft = timingNumber(timing.idleRemainingMs);
  sessionClock = {
    ttl: ttl, idle: idle, hardAt: startedAt + hard,
    sessionEnd: startedAt + (sessionLeft === null ? ttl : sessionLeft), idleEnd: startedAt + (idleLeft === null ? idle : idleLeft)
  };
  scheduleSessionWarning();
}

// Any other authenticated answer means the server renewed both windows, but renewal only ever raises a deadline: time added
// with "+" is kept, not cut back to the ordinary window.
function noteSessionRenewed(startedAt) {
  if (!sessionClock) return;
  sessionClock.sessionEnd = Math.max(sessionClock.sessionEnd, startedAt + sessionClock.ttl);
  sessionClock.idleEnd = Math.max(sessionClock.idleEnd, startedAt + sessionClock.idle);
  scheduleSessionWarning();
}

function noteAuthenticatedResponse(path, startedAt, body) {
  var route = String(path).split("?")[0];
  if (route.indexOf("/api/") !== 0 || route === "/api/health" || route === "/api/help" || route === "/api/session/redeem" || route === "/api/session/logout") return;
  if (route === "/api/session" || route === "/api/session/extend") noteSessionTiming(body && body.timing, startedAt);
  else {
    noteSessionRenewed(startedAt);
    if (route === "/api/draft/touch") noteDraftRemaining(body && body.draftRemainingMs, startedAt);
  }
}

// When the session would end if nothing else happens, and what would end it.
function sessionDeadline() {
  var clock = sessionClock;
  if (!clock) return null;
  var softEnd = Math.min(clock.sessionEnd, clock.idleEnd);
  var binding = clock.hardAt <= softEnd ? "limit" : (clock.idleEnd < clock.sessionEnd ? "listener" : "session");
  return { endsAt: Math.min(softEnd, clock.hardAt), binding: binding };
}

function clearSessionClock() {
  sessionClock = null;
  if (sessionWarnTimer !== null) { clearTimeout(sessionWarnTimer); sessionWarnTimer = null; }
  hideSessionBanner();
  hideSessionClock();
}

function scheduleSessionWarning() {
  if (sessionWarnTimer !== null) { clearTimeout(sessionWarnTimer); sessionWarnTimer = null; }
  var deadline = sessionDeadline();
  if (!deadline || !state.session) { hideSessionBanner(); hideSessionClock(); return; }
  // The countdown beside the language picker is always there. Only the sign-in cap, which cannot be extended and needs the
  // sign-in form, still raises the banner (in the last two minutes).
  paintSessionClock();
  if (deadline.binding !== "limit") { hideSessionBanner(); return; }
  var remaining = deadline.endsAt - nowMs();
  if (remaining <= SESSION_WARN_MS) { showSessionBanner(); return; }
  hideSessionBanner();
  sessionWarnTimer = setTimeout(showSessionBanner, remaining - SESSION_WARN_MS);
}

// ---- M15d: the always-visible countdown -------------------------------------------------------------
// A small clock next to the language picker shows how long is left if nothing else happens (the earliest of the session,
// the listener and the sign-in cap). It turns amber in the last two minutes and red in the last half minute. Where staying
// signed in is possible it is a button that renews the session; at the sign-in cap it is only a display, and the banner
// above still offers to sign in again. Screen readers are told at 2 min, 1 min and 30 s, not every second.
var sessionClockTimer = null;

function hideSessionClock() {
  if (sessionClockTimer !== null) { clearInterval(sessionClockTimer); sessionClockTimer = null; }
  var host = document.getElementById("session-clock-host");
  if (host) host.remove();
}

function paintSessionClock() {
  var deadline = sessionDeadline();
  var tools = document.querySelector(".topbar-tools");
  if (!deadline || !state.session || !tools) { hideSessionClock(); return; }
  var host = document.getElementById("session-clock-host");
  var renewable = deadline.binding !== "limit";
  if (host && host.dataset.renewable !== String(renewable)) { host.remove(); host = null; }
  if (!host) {
    host = el("span", { id: "session-clock-host", class: "session-clock-host" });
    host.dataset.renewable = String(renewable);
    var face = el("span", { class: "session-clock-face" }, [el("span", { class: "session-clock-icon", "aria-hidden": "true" }), el("span", { class: "session-clock-time", id: "session-clock-time", "aria-hidden": "true" })]);
    face.firstChild.appendChild(explorerActionIcon("clock"));
    var control = el("span", { id: "session-clock", class: "session-clock", role: "img", "aria-label": renewable ? t("ui.expiry.clockLabel") : t("ui.expiry.clockLimit") }, [face]);
    host.appendChild(control);
    if (renewable) {
      // "+" renews the session: the same one authenticated request as before, now a button of its own beside the clock.
      var add = el("button", { type: "button", id: "session-clock-add", class: "session-clock-add", title: t("ui.expiry.clockAdd"), "aria-label": t("ui.expiry.clockStay"), onclick: staySignedIn });
      add.appendChild(explorerActionIcon("plus"));
      host.appendChild(add);
    }
    host.appendChild(el("span", { class: "offscreen", role: "status", "aria-live": "polite", id: "session-clock-live" }));
    var picker = tools.querySelector(".locale-picker");
    if (picker && picker.nextSibling) tools.insertBefore(host, picker.nextSibling); else tools.insertBefore(host, tools.firstChild);
    sessionAnnounced = 0;
  }
  var remaining = deadline.endsAt - nowMs();
  var control2 = document.getElementById("session-clock");
  document.getElementById("session-clock-time").textContent = formatSessionTime(remaining);
  var level = remaining <= 30000 ? "critical" : remaining <= SESSION_WARN_MS ? "warn" : "ok";
  control2.className = "session-clock " + level;
  control2.title = t(EXPIRY_KEYS[deadline.binding], { time: formatSessionTime(remaining) });
  // One pill: the clock and, where time can be added, the + inside it. The level colours the whole pill.
  host.className = "session-clock-host " + level;
  var addButton = document.getElementById("session-clock-add");
  if (addButton) addButton.className = "session-clock-add";
  if (remaining > SESSION_WARN_MS) {
    sessionAnnounced = 0;
  } else if (renewable) {
    var step = remaining <= 30000 ? 30 : remaining <= 60000 ? 60 : 120;
    if (step !== sessionAnnounced) {
      sessionAnnounced = step;
      document.getElementById("session-clock-live").textContent = t(EXPIRY_LIVE_KEYS[step]);
    }
  }
  if (sessionClockTimer === null) {
    sessionClockTimer = setInterval(function () { if (document.visibilityState !== "hidden") paintSessionClock(); }, 1000);
  }
}

function formatSessionTime(ms) {
  var seconds = Math.max(0, Math.ceil(ms / 1000));
  var minutes = Math.floor(seconds / 60);
  var rest = seconds % 60;
  return minutes + ":" + (rest < 10 ? "0" : "") + rest;
}

function hideSessionBanner() {
  if (sessionTickTimer !== null) { clearInterval(sessionTickTimer); sessionTickTimer = null; }
  sessionAnnounced = 0;
  var host = document.getElementById("session-banner");
  if (host) { host.classList.add("hidden"); host.textContent = ""; }
  syncBannerOffset();
}

function showSessionBanner() {
  var host = document.getElementById("session-banner");
  var deadline = sessionDeadline();
  if (!host || !deadline || !state.session) return;
  host.textContent = "";
  host.classList.remove("hidden");
    var timeNode = el("span", { class: "session-banner-time", "aria-hidden": "true" });
  var textNode = el("span", { class: "session-banner-text" });
  var live = el("span", { class: "offscreen", role: "status", "aria-live": "polite", id: "session-banner-live" });
  var row = el("div", { class: "session-banner-row" }, [textNode, live]);
  var slot = el("div", { class: "session-banner-slot" });
  function paint() {
    var current = sessionDeadline();
    if (!current) { hideSessionBanner(); return; }
    var remaining = current.endsAt - nowMs();
    if (remaining > SESSION_WARN_MS) { scheduleSessionWarning(); return; }
    timeNode.textContent = formatSessionTime(remaining);
    textNode.textContent = t(EXPIRY_KEYS[current.binding], { time: formatSessionTime(remaining) });
    // The live region is updated only at 2 min, 1 min and 30 s so a screen reader is not read a number every second.
    var step = remaining <= 30000 ? 30 : remaining <= 60000 ? 60 : 120;
    if (step !== sessionAnnounced && (step === 120 || remaining <= step * 1000)) {
      sessionAnnounced = step;
      live.textContent = t(EXPIRY_LIVE_KEYS[step]);
    }
  }
  if (deadline.binding === "limit") {
    row.appendChild(el("button", { type: "button", text: t("ui.expiry.signInAgain"), onclick: function () {
      slot.textContent = "";
      slot.appendChild(buildReconnectForm());
      var input = slot.querySelector("input");
      if (input) input.focus();
    } }));
  }
  host.appendChild(row);
  host.appendChild(slot);
  paint();
  if (sessionTickTimer !== null) clearInterval(sessionTickTimer);
  sessionTickTimer = setInterval(function () { if (document.visibilityState !== "hidden") paint(); }, 1000);
  syncBannerOffset();
}

// "+": asks the server to add 15 minutes to the session and to the listener's idle shutdown (one hour ahead at most, never
// past the sign-in cap). The answer carries the new timing, so the countdown jumps up by what was really added.
function staySignedIn() {
  var button = document.getElementById("session-clock-add");
  if (button) button.disabled = true;
  api("/api/session/extend", { method: "POST", body: {} }).then(function (body) {
    if (button) button.disabled = false;
    if (body.csrfToken) state.csrf = body.csrfToken;
    scheduleSessionWarning();
    if (state.draft) api("/api/draft/touch", { method: "POST", body: {} }).catch(function () {});
    var added = typeof body.addedMs === "number" ? body.addedMs : 0;
    var current = sessionDeadline();
    var time = current ? formatSessionTime(current.endsAt - nowMs()) : "";
    toast(added > 0 ? t("ui.expiry.added", { minutes: Math.round(added / 60000), time: time }) : t("ui.expiry.atMaximum", { time: time }), "info");
  }).catch(function (error) {
    if (error && error.status === 401) { state.csrf = null; state.session = null; gateT("gate.expired"); return; }
    if (button) button.disabled = false;
    toast(error && error.status === 429 ? t("ui.expiry.tooFast") : t("ui.expiry.unreachable"), "error");
  });
}

// What a person may paste to sign in again: the whole printed link, "#pair=<token>", or the bare token. Only the token is
// used, and it is always sent to THIS origin, whatever host the pasted link names. The server decides validity.
function parsePairingInput(text) {
  if (typeof text !== "string") return null;
  var value = text.trim();
  if (!value || value.length > 2048) return null;
  var embedded = /(?:^|[#&?\s])pair=([A-Za-z0-9_-]{8,128})(?![A-Za-z0-9_-])/.exec(value);
  if (embedded) return embedded[1];
  var bare = value.replace(/^[\s"'<(\[]+|[\s"'>)\].,;]+$/g, "");
  return /^[A-Za-z0-9_-]{8,128}$/.test(bare) ? bare : null;
}

// M15d.6: the short sign-in code `weditor code` prints (XXXX-XXXX, 30 symbols, no 0 O 1 I L U). Spaces and hyphens are
// ignored and case does not matter. Returns the 8 normalised symbols, or null when the input is anything else.
var SHORT_CODE_SYMBOLS = "23456789ABCDEFGHJKMNPQRSTVWXYZ";
function parseShortCode(text) {
  if (typeof text !== "string" || text.length > 40) return null;
  var value = text.replace(/[\s-]+/g, "").toUpperCase();
  if (value.length !== 8) return null;
  for (var i = 0; i < value.length; i++) if (SHORT_CODE_SYMBOLS.indexOf(value.charAt(i)) < 0) return null;
  return value;
}

// What the sign-in field accepted: a link or token (kind "token") or a short code (kind "code"), or null. A link is
// recognised first; a real token is 43 characters, so an 8-symbol input is never mistaken for one.
function parseSignIn(text) {
  var embedded = typeof text === "string" && /(?:^|[#&?\s])pair=/.test(text);
  if (!embedded) {
    var code = parseShortCode(text);
    if (code) return { kind: "code", value: code };
  }
  var token = parsePairingInput(text);
  return token ? { kind: "token", value: token } : null;
}

function reconnectErrorText(error) {
  if (error && error.kind === "network") return error.message;
  if (error && error.status === 400 && error.message === "unexpected Host header") return t("gate.badHost");
  if (error && error.status === 429) return t("gate.tooMany");
  return t("gate.invalidLink");
}

// The command to run, a Copy button and a field for the new link. Used by the gate and by the "limit" banner.
function buildReconnectForm() {
  var command = "/velocityconduit weditor";
  var input = el("input", { type: "text", id: "reconnect-input", autocomplete: "off", autocapitalize: "off", spellcheck: "false", inputmode: "url", "aria-describedby": "reconnect-error" });
  var submit = el("button", { type: "button", class: "primary", text: t("gate.reconnect.continue") });
  var error = el("p", { class: "reconnect-error", id: "reconnect-error", role: "alert" });
  var busy = false;
  function setBusy(on) {
    busy = on;
    input.disabled = on;
    submit.disabled = on;
  }
  function go() {
    if (busy) return;
    var entered = parseSignIn(input.value);
    error.textContent = "";
    if (!entered) { error.textContent = t("gate.reconnect.invalidInput"); input.focus(); return; }
    // The token or code is single-use and secret: take it out of the field before the request, not after.
    input.value = "";
    setBusy(true);
    error.textContent = t("gate.reconnect.working");
    redeemToken(entered.value, entered.kind).then(function () {
      toast(t("gate.reconnect.success"), "success");
      return loadSession();
    }).catch(function (failure) {
      setBusy(false);
      error.textContent = reconnectErrorText(failure);
      input.focus();
    });
  }
  submit.addEventListener("click", go);
  input.addEventListener("keydown", function (event) { if (event.key === "Enter") { event.preventDefault(); go(); } });
  input.addEventListener("paste", function () {
    // A paste that parses cleanly signs in at once; anything else waits for Continue so it can be corrected.
    setTimeout(function () { if (!busy && parseSignIn(input.value)) go(); }, 0);
  });
  return el("div", { class: "reconnect" }, [
    el("span", { class: "muted small", text: t("gate.reconnect.command") }),
    el("div", { class: "reconnect-command" }, [
      el("code", { text: command }),
      el("button", { type: "button", text: t("gate.reconnect.copy"), onclick: function () { copyText(command); } })
    ]),
    el("label", { for: "reconnect-input", text: t("gate.reconnect.pasteLabel") }),
    el("div", { class: "reconnect-paste" }, [input, submit]),
    error,
    el("p", { class: "reconnect-tip muted small", text: t("gate.reconnect.tip") })
  ]);
}

function mountReconnectForm(key) {
  var host = document.getElementById("gate-reconnect");
  if (!host) return;
  host.textContent = "";
  if (key && RECONNECT_GATES[key]) host.appendChild(buildReconnectForm());
}

// The shared cookie means a link opened in another tab signs this tab in too. While a reconnect gate is showing, one
// GET /api/session on focus tells whether that happened. No timer; a 401 changes nothing.
var resumeChecking = false;
function resumeIfSignedInElsewhere() {
  if (state.session || resumeChecking || !state.gateKey || !RECONNECT_GATES[state.gateKey]) return;
  var gateNode = document.getElementById("gate");
  if (!gateNode || gateNode.classList.contains("hidden")) return;
  resumeChecking = true;
  rawApi("/api/session").then(function () {
    resumeChecking = false;
    return loadSession();
  }, function () { resumeChecking = false; });
}

function show(id) { document.getElementById(id).classList.remove("hidden"); }
function hide(id) { document.getElementById(id).classList.add("hidden"); }

// Motion and layout helpers: honour "reduce motion", and bring the detail pane into view when it is stacked below the list.
function prefersReducedMotion() { return !!(window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches); }
function scrollBehavior() { return prefersReducedMotion() ? "auto" : "smooth"; }
function isCompactLayout() { return !!(window.matchMedia && window.matchMedia("(max-width: 820px)").matches); }
// afterRender: the detail is still a short skeleton while loading, so the page cannot scroll far enough yet; scroll
// again once the definition has actually rendered (see settleDetailScroll).
function scrollDetailIntoView(afterRender) {
  if (!isCompactLayout()) return;
  state.pendingDetailScroll = !!afterRender;
  var detail = document.getElementById("detail");
  if (detail && detail.scrollIntoView) detail.scrollIntoView({ behavior: scrollBehavior(), block: "start" });
}
function settleDetailScroll() {
  if (!state.pendingDetailScroll) return;
  state.pendingDetailScroll = false;
  var detail = document.getElementById("detail");
  if (detail && detail.scrollIntoView) detail.scrollIntoView({ behavior: scrollBehavior(), block: "start" });
}
// A trigger, a command or a Wiki page can be very long, so a round button appears once the page is scrolled well past
// the top and takes the reader back. It is hidden (and out of the tab order) at the top, and the scroll honours the
// reduced-motion setting. Focus moves to the brand so a keyboard user lands at the start of the page, not nowhere.
// The Configs save bar sticks to the bottom edge (above the phone nav bar and the draft bar), but at the end of the
// page it rides up above the footer. --configs-dock-h is how far the back-to-top button must rise to clear it where it
// actually is right now, so it never covers the bar's buttons; 0 when Configs is closed.
function syncConfigsDockLift() {
  var dock = document.querySelector("#configs-host:not(.hidden) .configs-dock");
  var lift = 0;
  if (dock) {
    var styles = window.getComputedStyle(document.documentElement);
    var below = (parseFloat(styles.getPropertyValue("--nav-bar-h")) || 0) + (parseFloat(styles.getPropertyValue("--draft-bar-h")) || 0);
    lift = Math.max(0, Math.round((window.innerHeight || 0) - dock.getBoundingClientRect().top - below));
  }
  document.documentElement.style.setProperty("--configs-dock-h", lift + "px");
}

function setupBackToTop() {
  var button = document.getElementById("back-to-top");
  if (!button) return;
  var queued = false;
  function update() {
    queued = false;
    var far = Math.max(400, Math.round((window.innerHeight || 800) * 0.75));
    button.classList.toggle("is-visible", (window.scrollY || document.documentElement.scrollTop || 0) > far);
    syncConfigsDockLift();
  }
  function schedule() {
    if (queued) return;
    queued = true;
    if (window.requestAnimationFrame) window.requestAnimationFrame(update); else update();
  }
  window.addEventListener("scroll", schedule, { passive: true });
  window.addEventListener("resize", schedule);
  button.addEventListener("click", function () {
    window.scrollTo({ top: 0, behavior: scrollBehavior() });
    var brand = document.querySelector(".topbar .brand");
    if (brand) {
      brand.setAttribute("tabindex", "-1");
      try { brand.focus({ preventScroll: true }); } catch (ignored) { brand.focus(); }
    }
  });
  update();
}

// The offline banner and the draft bar are both sticky at the top. Publish their real heights as CSS variables so the
// draft bar sits below the banner and scrolled-to content (scroll-margin) is not hidden underneath either of them.
function syncBannerOffset() {
  var banner = document.getElementById("net-banner");
  var panel = document.getElementById("draft-panel");
  var bannerHeight = banner && !banner.classList.contains("hidden") ? banner.offsetHeight : 0;
  var sessionBanner = document.getElementById("session-banner");
  var sessionBannerHeight = sessionBanner && !sessionBanner.classList.contains("hidden") ? sessionBanner.offsetHeight : 0;
  var root = document.documentElement.style;
  root.setProperty("--net-banner-h", bannerHeight + "px");
  root.setProperty("--banner-h", (bannerHeight + sessionBannerHeight) + "px");
  // The sticky Explorer sits right under the sticky top bar, so it needs the bar's real height (it changes with the
  // language, the font and wrapping); a fixed guess left a few pixels of page background showing between the two.
  var topbar = document.querySelector(".topbar");
  var topbarHeight = topbar && window.getComputedStyle(topbar).position === "sticky" ? topbar.offsetHeight : 0;
  root.setProperty("--topbar-h", topbarHeight + "px");
  // M19a: below 820px the nav rail folds into a fixed bottom tab bar (position: fixed only in that tier); its real
  // height is published so the draft bar can dock above it instead of sharing the bottom edge, and so .workspace-main
  // and #back-to-top leave it room. At wider widths the rail is a sticky side column, not fixed, so this is 0.
  var navRail = document.querySelector(".nav-rail");
  var navBarHeight = navRail && window.getComputedStyle(navRail).position === "fixed" ? navRail.offsetHeight : 0;
  root.setProperty("--nav-bar-h", navBarHeight + "px");
  // The draft bar lies over the bottom edge (above the nav bar on a phone); the back-to-top button sits above both.
  var draftBar = document.getElementById("draft-panel");
  root.setProperty("--draft-bar-h", (draftBar && !draftBar.classList.contains("hidden") ? draftBar.offsetHeight : 0) + "px");
  syncConfigsDockLift();
  // The draft bar is a fixed overlay at the bottom, so it no longer offsets sticky/scroll-margin at the top.
  root.setProperty("--draft-h", "0px");
  document.body.classList.toggle("has-draft", !!(panel && !panel.classList.contains("hidden")));
}

// A message key (index.html shows the same text before the script runs); renderDetailMessage translates it.
var PLACEHOLDER = "detail.empty";

function str(v, fallback) { return v === null || v === undefined || v === "" ? (fallback === undefined ? "" : fallback) : String(v); }
function cls(v) { return String(v || "unknown").replace(/[^a-z0-9-]/gi, "") || "unknown"; }


// ---- M15c.6: a second tab of the same browser -------------------------------------------------------
// The server allows one draft per admin, so two tabs signed in as the same person share it; a change saved in one is a
// revision conflict in the other. Tabs of one browser tell each other they exist over a BroadcastChannel (same origin,
// nothing is sent to the server) and the page warns. Messages carry only a random tab id: no name, text or credential.
// It does not try to synchronise the tabs. Without BroadcastChannel the feature stays off.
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
  try { tabs.channel.postMessage({ v: 1, t: type, id: tabs.id }); } catch (e) { /* a closed channel: nothing to tell */ }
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
  } else return;
  tabsPaint();
}

function tabsPaint() {
  tabsPrune();
  var count = Object.keys(tabs.peers).length;
  var host = document.getElementById("tabs-banner");
  if (count === 0 || tabs.dismissed || !state.session) {
    if (host) { host.classList.add("hidden"); host.textContent = ""; }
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
var RECOVERY_HOSTS = ["command-form", "trigger-settings", "trigger-after", "nested-steps", "nested-subcommands", "action-fields"];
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
    action = { mode: a.mode, slot: a.slot, type: a.type, index: typeof a.index === "number" && a.index >= 0 && a.index < 10000 && Math.floor(a.index) === a.index ? a.index : null };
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
  var slot = state.kind === "triggers" ? currentActionSlot() : "actions";
  return { mode: formState.editIndex === null ? "add" : "edit", slot: slot, type: formState.editIndex === null ? String(formState.select.value || "") : String(formState.editType || ""), index: formState.editIndex === null ? null : formState.editIndex };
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
    line.appendChild(el("button", { type: "button", id: "recovery-show", "aria-expanded": String(!!offer.showConflicts), text: t("ui.recovery.show"), onclick: function () { offer.showConflicts = !offer.showConflicts; renderRecoveryBanner(); } }));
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
  var anchor = configs ? parent.querySelector(".configs-head") : parent.querySelector(".detail-file");
  if (anchor && anchor.nextSibling) parent.insertBefore(banner, anchor.nextSibling);
  else if (anchor) parent.appendChild(banner);
  else parent.insertBefore(banner, parent.firstChild);
}

// Brings the add/edit action form into the state the record was taken in. "wait" means the editor has not loaded yet.
function prepareRecoveredActionForm(action) {
  if (!action) return "ok";
  if (!formState || !formState.select || !document.body.contains(formState.select)) return "wait";
  var slot = state.kind === "triggers" ? currentActionSlot() : "actions";
  if (action.slot !== slot) return "fail";
  if (action.mode === "edit") {
    var items = flowStore().actions[action.slot];
    if (!items) return "wait";
    var item = items[action.index];
    if (!item || item.type !== action.type) return "fail";
    if (formState.editIndex !== action.index) fillForm(item);
    return "ok";
  }
  if (formState.editIndex !== null) return "fail";
  if (action.type && formState.select.value !== action.type) {
    if (!formState.schemas || !formState.schemas[action.type]) return "fail";
    formState.select.value = action.type;
    if (formState.select._selectUiSync) formState.select._selectUiSync();
    formState.currentSpecs = formState.schemas[action.type];
    renderFieldInputs(formState.currentSpecs);
  }
  var fold = document.getElementById("action-add-fold");
  if (fold) fold.open = true;
  return "ok";
}

// One field of the record against the page as it is now: "ok" (restored), "kept" (the person already typed here),
// "wait" (not drawn yet), or "gone" / "changed" (a conflict, not applied).
function applyRecoveredItem(item, offer) {
  if (item.host === "configs") return applyRecoveredConfig(item);
  var root = document.getElementById(item.host);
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
  var out = { kind: kind, name: name, slot: RECOVERY_SLOTS[raw.slot] === true ? raw.slot : null, edit: null, folds: Object.create(null), testPlayer: "" };
  var edit = raw.edit;
  if (edit && typeof edit === "object" && RECOVERY_SLOTS[edit.slot] === true && typeof edit.index === "number" && edit.index >= 0 && edit.index < 10000 && Math.floor(edit.index) === edit.index
    && typeof edit.type === "string" && /^[A-Za-z0-9_.-]{1,64}$/.test(edit.type)) {
    out.edit = { slot: edit.slot, index: edit.index, type: edit.type };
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
  var slot = state.kind === "triggers" && state.actionSlotFor === state.kind + ":" + state.detail.name ? state.actionSlot : null;
  var edit = formState && formState.editIndex !== null && formState.editType ? { slot: state.kind === "triggers" ? (state.actionSlot || "actions") : "actions", index: formState.editIndex, type: formState.editType } : null;
  return { kind: state.kind, name: state.detail.name, slot: slot, edit: edit, folds: folds, testPlayer: state.conditionTestPlayer || "" };
}

function applySavedDetailRoute(saved) {
  state.restoreEdit = null;
  var route = saved && saved.detail;
  if (!route || route.kind !== state.kind || route.name !== state.restoreSelection) return;
  if (route.slot && state.kind === "triggers") { state.actionSlotFor = state.kind + ":" + route.name; state.actionSlot = route.slot; }
  state.openFolds = state.openFolds || Object.create(null);
  Object.keys(route.folds).forEach(function (id) { state.openFolds[id] = route.folds[id]; });
  if (route.testPlayer) state.conditionTestPlayer = route.testPlayer;
  if (route.edit) state.restoreEdit = { name: route.name, slot: route.edit.slot, index: route.edit.index, type: route.edit.type };
}

// Reopens the action that was being edited, once the action editor has loaded. A moved index or a different type just
// leaves the editor closed.
function pollRestoreEdit(attempts) {
  var edit = state.restoreEdit;
  if (!edit) return;
  // The selection is applied after the list loads, so "nothing selected yet" is still waiting; a different one is not.
  if (!state.session || attempts > 30 || (state.selected && state.selected !== edit.name)) { state.restoreEdit = null; return; }
  var ready = state.detail && state.detail.name === edit.name && formState && formState.select && document.body.contains(formState.select);
  var slot = state.kind === "triggers" ? currentActionSlot() : "actions";
  var items = ready ? flowStore().actions[slot] : null;
  if (ready && items && slot === edit.slot) {
    state.restoreEdit = null;
    var item = items[edit.index];
    if (item && item.type === edit.type && formState.editIndex === null && !hasUnsavedInput()) fillForm(item);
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
    return { kind: route ? route.kind : (saved.kind === "triggers" ? "triggers" : "commands"), query: query, selected: route ? route.selected : selected, helpOpen: saved.helpOpen === true, wikiPage: sanitizeWikiPageId(saved.wikiPage), reviewOpen: saved.reviewOpen === true, configsOpen: saved.configsOpen === true, backups: sanitizeBackupsRoute(saved.backups), listScrollTop: listScrollTop, pageScrollY: pageScrollY, collapsedFiles: sanitizeCollapsedFiles(saved.collapsedFiles), detail: sanitizeDetailRoute(saved.detail) };
  } catch (ignored) {
    return route ? { kind: route.kind, query: "", selected: route.selected, helpOpen: false, reviewOpen: false, listScrollTop: 0, pageScrollY: 0 } : null;
  }
}
function writeRouteWorkspace() {
  try {
    if (!history.replaceState) return;
    var route = { kind: state.kind === "triggers" ? "triggers" : "commands" };
    if (typeof state.selected === "string" && state.selected.length <= 256) route.selected = state.selected;
    var hash = "#vc-workspace=" + encodeURIComponent(JSON.stringify(route));
    if (location.hash !== hash) history.replaceState(history.state || null, "", location.pathname + location.search + hash);
  } catch (ignored) {}
}
function saveWorkspace() {
  if (!state.session || state.restoringWorkspace) return;
  writeRouteWorkspace();
  try {
    if (!window.sessionStorage) return;
    var list = document.getElementById("list");
    window.sessionStorage.setItem(WORKSPACE_STORAGE_KEY, JSON.stringify({
      version: 2, kind: state.kind === "triggers" ? "triggers" : "commands",
      collapsedFiles: Object.keys(state.collapsedFiles || {}).filter(function (key) { return state.collapsedFiles[key]; }).slice(0, 200),
      detail: currentDetailRoute(),
      query: String(state.query || "").slice(0, 256),
      selected: typeof state.selected === "string" ? state.selected.slice(0, 256) : null,
      helpOpen: !!state.helpOpen, wikiPage: state.helpOpen ? wiki.page : null, reviewOpen: !!state.reviewOpen, configsOpen: !!state.configsOpen,
      backups: state.backupsOpen ? {
        open: true, kind: state.backupsKind === "triggers" ? "triggers" : "commands",
        group: state.backupsGroup ? { kind: state.backupsGroup.kind, targetName: state.backupsGroup.targetName, targetPath: state.backupsGroup.targetPath } : null,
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
  try { if (window.sessionStorage) window.sessionStorage.removeItem(WORKSPACE_STORAGE_KEY); } catch (ignored) {}
  try {
    if (history.replaceState && location.hash.indexOf("#vc-workspace=") === 0) {
      history.replaceState(history.state || null, "", location.pathname + location.search);
    }
  } catch (ignored) {}
}

function syncWorkspaceTabs() {
  Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (tab) {
    var on = !state.helpOpen && !state.backupsOpen && !state.configsOpen && tab.dataset.kind === state.kind;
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
  var configsButton = document.getElementById("configs-tab");
  if (configsButton) {
    configsButton.classList.toggle("active", !!state.configsOpen);
    if (state.configsOpen) configsButton.setAttribute("aria-current", "page"); else configsButton.removeAttribute("aria-current");
  }
  updateTopbarBreadcrumb();
}

// M19d: the top bar names the open section ("VelocityConduit / Commands") instead of a static "/ Web Editor"
// suffix, once signed in — a repo-style breadcrumb now that the tab row it used to sit under is the left rail
// (M19a). gate() reverts #topbar-section to its static fallback text when signing out.
function topbarSectionLabel() {
  if (state.helpOpen) return t("nav.wiki");
  if (state.backupsOpen) return t("nav.backups");
  if (state.configsOpen) return t("nav.configs");
  return t(state.kind === "triggers" ? "nav.triggers" : "nav.commands");
}
function updateTopbarBreadcrumb() {
  var host = document.getElementById("topbar-section");
  if (!host || !state.session) return;
  host.textContent = "/ " + topbarSectionLabel();
}

function restorePageScroll() {
  if (state.restorePageScrollY === null || typeof state.restorePageScrollY !== "number") return;
  var y = state.restorePageScrollY;
  state.restorePageScrollY = null;
  if (window.requestAnimationFrame) window.requestAnimationFrame(function () { window.scrollTo(0, y); saveWorkspace(); });
  else { window.scrollTo(0, y); saveWorkspace(); }
}

function clearToasts(group) {
  var host = document.getElementById("toasts");
  if (!host) return;
  Array.prototype.slice.call(host.children).forEach(function (node) {
    if (!group || (node.dataset && node.dataset.toastGroup === group)) {
      if (node.parentNode) node.parentNode.removeChild(node);
    }
  });
}

function clearToastsForTarget(targetId) {
  if (!targetId) return;
  var host = document.getElementById("toasts");
  if (!host) return;
  Array.prototype.slice.call(host.children).forEach(function (node) {
    if (node.dataset && node.dataset.toastTargetId === targetId && node.parentNode) node.parentNode.removeChild(node);
  });
}

function clearValidationMark(target) {
  if (!target) return;
  target.removeAttribute("aria-invalid");
  target.classList.remove("validation-error-target", "validation-warning-target", "validation-target");
  if (target.dataset) { delete target.dataset.validationState; delete target.dataset.validationKey; }
}

function markValidationTarget(target, level, key) {
  if (!target) return;
  if (key && target.dataset) target.dataset.validationKey = key;
  var kind = String(level || "ERROR").toUpperCase();
  target.dataset.validationState = kind;
  if (kind === "ERROR") {
    target.setAttribute("aria-invalid", "true");
    target.classList.add("validation-error-target");
    target.classList.remove("validation-warning-target");
  } else {
    target.removeAttribute("aria-invalid");
    target.classList.add("validation-warning-target");
    target.classList.remove("validation-error-target");
  }
}

// M11-T3: per-field validation state is keyed by the editor context plus the field path the server sent. The key
// lets one field be cleared on input without touching any other still-invalid field, and lets a re-render drop only
// the marks that belong to the pane being redrawn.
var validationFieldState = {};

function validationStateKey(context, fieldPath) {
  var area = context && context.area ? String(context.area) : "";
  return area + "|" + String(fieldPath || "");
}

function clearValidationKey(key) {
  if (!key) return;
  delete validationFieldState[key];
  var root = document.getElementById("detail") || document;
  var nodes = root.querySelectorAll("[data-validation-key]");
  Array.prototype.forEach.call(nodes, function (node) {
    if (node.dataset && node.dataset.validationKey === key) clearValidationMark(node);
  });
}

function clearValidationMarks(context) {
  context = context || {};
  var area = context.area ? String(context.area) : "";
  Object.keys(validationFieldState).forEach(function (key) {
    if (!area || key.indexOf(area + "|") === 0) delete validationFieldState[key];
  });
  var root = null;
  if (context.area === "Command fields") root = document.getElementById("form-fields");
  else if (context.area === "Action form") root = document.getElementById("action-editor") || document.getElementById("action-fields");
  else if (context.area === "Trigger settings") root = document.getElementById("trigger-settings");
  else root = document.getElementById("detail");
  if (!root) return;
  var nodes = [];
  if (root.matches && root.matches("[data-validation-state]")) nodes.push(root);
  Array.prototype.forEach.call(root.querySelectorAll("[data-validation-state]"), function (target) { nodes.push(target); });
  nodes.forEach(clearValidationMark);
}

function clearValidationForInput(target) {
  if (!target) return;
  if (target.hasAttribute && target.getAttribute("aria-required") === "true" && !String(target.value || "").trim()) return;
  if (target.id === "trigger-events" && typeof checkedEvents === "function" && !checkedEvents(target).length) return;
  // Clear only this field, identified by the same key it was marked with. Other still-invalid fields keep their marks.
  var key = target.dataset ? target.dataset.validationKey : null;
  clearValidationMark(target);
  if (key) clearValidationKey(key);
  clearToastsForTarget(target.id);
}

// Slide the toast out before removing it (falls back to instant removal when motion is reduced).
function dismissToast(node) {
  if (!node || !node.parentNode || node.classList.contains("leaving")) return;
  node.classList.add("leaving");
  setTimeout(function () { if (node.parentNode) node.parentNode.removeChild(node); }, 200);
}

function toast(message, level, onLocate, group, targetId) {
  var host = document.getElementById("toasts");
  if (!host) return;
  var kind = ["error", "warn", "success", "info"].indexOf(level) >= 0 ? level : "info";
  var node = el("div", {
    class: "toast " + kind,
    role: kind === "error" ? "alert" : "status",
    title: (onLocate ? t("ui.toast.useLocateJumpRelevant") : t("ui.toast.clickDismiss"))
  });
  if (group) node.dataset.toastGroup = group;
  if (targetId) node.dataset.toastTargetId = targetId;
  node.appendChild(el("span", { class: "toast-message", text: message }));
  if (typeof onLocate === "function") {
    var locate = el("button", { type: "button", class: "toast-locate", text: t("ui.toast.locate") });
    locate.addEventListener("click", function (event) {
      event.stopPropagation();
      onLocate();
      dismissToast(node);
    });
    node.appendChild(locate);
  }
  node.addEventListener("click", function () { dismissToast(node); });
  host.appendChild(node);
  while (host.children.length > 5) host.removeChild(host.firstElementChild);
  var ms = Math.max(kind === "error" ? 7000 : 3500, Math.min(kind === "error" ? 10000 : 7000, String(message).length * 45));
  setTimeout(function () { dismissToast(node); }, ms);
}

function errorBox(message, retry) {
  return el("div", { class: "state-box error", role: "alert" }, [
    el("p", { text: message }),
    retry ? el("button", { type: "button", class: "primary", text: t("ui.errorBox.retry"), onclick: retry }) : null
  ]);
}

// Search boxes are capped, and a query is clipped before it is echoed back in a message, so a pasted wall of text can never
// stretch a panel. The CSS also lets long unbroken words wrap as a second line of defence.
var SEARCH_MAX_LENGTH = 80;
var SEARCH_ECHO_LENGTH = 40;
function clipQuery(value) {
  var text = String(value == null ? "" : value);
  return text.length > SEARCH_ECHO_LENGTH ? text.slice(0, SEARCH_ECHO_LENGTH) + "…" : text;
}

function emptyBox(title, hint, action, label) {
  return el("div", { class: "state-box" }, [
    el("p", { class: "state-title", text: title }),
    hint ? el("p", { class: "muted small", text: hint }) : null,
    action ? el("button", { type: "button", class: "link", text: label, onclick: action }) : null
  ]);
}

function fail(error) {
  if (error && error.status === 401) gateT("gate.expired");
  else toast(str(error && error.message, t("ui.error.unexpected")), "error");
}

function formError(error, context) {
  if (error && error.status === 401) { fail(error); return; }
  var detail = str(error && error.message, t("ui.error.unexpected"));
  context = context || {};
  var parts = [];
  if (context.definition || (state.detail && state.detail.name)) parts.push(context.definition || state.detail.name);
  if (context.area) parts.push(context.area);
  if (context.field) parts.push("field " + context.field);
  var message = (parts.length ? parts.join(" · ") + ": " : "") + detail;
  var target = findValidationTarget({ detail: detail, field: context.field }, context);
  if (target) {
    markValidationTarget(target, "ERROR");
    clearToastsForTarget(target.id);
  }
  toast(message, "error", target ? function () { focusValidationTarget(target, context); } : null,
    "validation", target ? target.id : null);
}

function setBusy(on) { var d = document.getElementById("detail"); if (d) d.classList.toggle("busy", on); }
function refreshDetail() { if (state.selected) loadDetail({ name: state.selected }); }
function clearSearch() {
  var q = document.getElementById("query");
  if (q) q.value = "";
  state.query = "";
  saveWorkspace();
  loadList();
}

function boot() {
  var match = /(?:^|[#&])pair=([^&]+)/.exec(location.hash || "");
  if (!match) { loadSession(); return; }
  var token;
  try { token = decodeURIComponent(match[1]); }
  catch (e) { gateT("gate.malformed"); return; }
  redeem(token);
}

// POSTs a pairing token and keeps the CSRF token; the caller decides what to do next and how to show a failure.
function redeemToken(token, kind) {
  var payload = kind === "code" ? { shortCode: token } : { pairingToken: token };
  return api("/api/session/redeem", { method: "POST", body: payload }).then(function (body) {
    state.csrf = body.csrfToken;
    if (history.replaceState) history.replaceState(null, "", location.pathname);
    return body;
  });
}

function redeem(token) {
  redeemToken(token)
    .then(function () {
      return loadSession();
    })
    .catch(function (error) {
      if (error.kind === "network") {
        gate(error.message, function () { redeem(token); });
      } else if (error.status === 400 && error.message === "unexpected Host header") {
        gateT("gate.badHost");
      } else if (error.status === 429) {
        gateT("gate.tooMany");
      } else {
        gateT("gate.invalidLink");
      }
    });
}

function loadSession() {
  return api("/api/session").then(function (body) {
    // M15c.4: a sign-in again (the gate was showing) is the moment to say that the draft survived it.
    var cameBack = !!state.gateKey;
    state.gateKey = null;
    state.actor = body.actor || null;
    state.permissions = Array.isArray(body.permissions) ? body.permissions : [];
    state.canEdit = state.permissions.indexOf("velocityconduit.editor.edit") >= 0;
    // M10 add: the static trigger event vocabulary the Add Trigger form offers; never a client-supplied list.
    state.triggerEvents = Array.isArray(body.triggerEvents) ? body.triggerEvents : [];
    // A page reload (F5) loses the in-memory CSRF token; the session view restores it so POSTs keep working.
    if (body.csrfToken) state.csrf = body.csrfToken;
    state.session = body;
    gateRetryAttempt = 0;
    cancelGateRetry();
    scheduleSessionWarning();
    lastHumanActivityAt = Date.now();
    state.awaitingConsoleApply = false;
    state.draft = body.draft || null;

    // A sign-in again in this tab (the gate round trip) leaves the old definition and its typed text on screen. That text
    // is already in the recovery record: clear the page's dirty state so re-selecting the definition does not ask to
    // discard it, and offer it back once the definition is drawn. If storage refused the record, leave the page alone.
    if (state.recoveryReady && captureRecoveryNow()) discardUnsavedInputs(document.getElementById("detail"));
    state.recoveryReady = false;
    state.recoveryOffer = null;

    var saved = readWorkspaceSnapshot();
    state.restoringWorkspace = true;
    state.kind = saved ? saved.kind : "commands";
    state.query = saved ? saved.query : "";
    state.selected = null;
    state.restoreSelection = saved ? saved.selected : null;
    if (saved && saved.collapsedFiles) {
      state.collapsedFiles = Object.create(null);
      saved.collapsedFiles.forEach(function (key) { state.collapsedFiles[key] = true; });
    }
    applySavedDetailRoute(saved);
    state.restoreListScrollTop = saved ? saved.listScrollTop : null;
    state.restorePageScrollY = saved ? saved.pageScrollY : null;
    state.helpOpen = saved ? saved.helpOpen : false;
    if (saved && saved.wikiPage) wiki.page = saved.wikiPage;
    state.reviewOpen = saved ? saved.reviewOpen : false;
    // A saved Review is only restored when it belongs to the active Commands/Triggers workspace.
    if (state.reviewOpen && state.draft && state.draft.kind) {
      var expectedReviewKind = state.kind === "triggers" ? "trigger" : "command";
      if (state.draft.kind !== expectedReviewKind) state.reviewOpen = false;
    }

    // Rebuild draft-only enabled status from the server response instead of relying on this page's old JS memory.
    state.enabledOverrides = Object.create(null);
    if (state.draft && state.draft.enabledChanged === true && typeof state.draft.enabled === "boolean") {
      state.enabledOverrides[definitionKey(state.draft.kind, state.draft.name)] = state.draft.enabled;
    }

    var queryInput = document.getElementById("query");
    if (queryInput) queryInput.value = state.query;
    syncWorkspaceTabs();
    if (state.reviewOpen && !state.draft) {
      state.reviewOpen = false;
      toast(t("ui.loadSession.previousReviewNoLonger"), "info");
    }

    hide("gate");
    show("workspace");
    renderSession();
    updateAddButton();
    renderDraftPanel();
    if (state.draft && state.draft.restored === true) announceDraftRestored();
    else if (cameBack && state.draft) announceDraftSurvived();
    tabsStart();
    loadList();
    if (state.helpOpen) showHelp();
    else {
      hideHelp();
      // Reopen the Backups view (file, page and open snapshot) exactly where the reload left it.
      if (saved && saved.backups) {
        var b = saved.backups;
        openBackups({
          kind: b.kind, targetName: b.group ? b.group.targetName : null, targetPath: b.group ? b.group.targetPath : null,
          groupsPage: b.groupsPage, listPage: b.listPage, selected: b.selected
        });
      } else if (saved && saved.configsOpen) {
        // Configs reopens too; its saved draft lives on the server, so the page reads it back from there.
        showConfigs();
      }
    }
    restoreReviewOrPendingApply();
    saveWorkspace();
    pollRestoreEdit(0);
  }).catch(function (error) {
    if (error && error.status === 401) gateT("gate.expired");
    else if (error && error.kind === "network") gateT("gate.unreachable", loadSession);
    else if (error && error.kind) gate(error.message, loadSession);
    else { console.error(error); gateT("gate.unreadable", loadSession); }
  });
}

// M15c.5: the draft came back from the journal after a proxy restart. It is an ordinary pending draft; say so, and that it
// still has to be reviewed. The server stops flagging it as soon as it is edited, so a reload later does not repeat this.
function announceDraftRestored() {
  var minutes = draftMinutesLeft();
  var name = str(state.draft && state.draft.name, "?");
  toast(minutes === null ? t("ui.draft.restoredNoTime", { name: name }) : t("ui.draft.restored", { name: name, minutes: minutes }), "warn");
}

function announceDraftSurvived() {
  var minutes = draftMinutesLeft();
  var name = str(state.draft && state.draft.name, "?");
  toast(minutes === null ? t("ui.draft.survivedNoTime", { name: name }) : t("ui.draft.survived", { name: name, minutes: minutes }), "info");
}

// M15c.7: after a reload the page rebuilds "waiting for the console" from the server instead of showing a stale Review. If
// this very session was already given a code for the open draft, the code is read back (never minted again): the page
// returns to waiting, and a console-confirmed apply is noticed by the heartbeat. Otherwise the saved Review reopens as before.
function restoreReviewOrPendingApply() {
  // the review panel already on screen follows the draft by itself (refreshDraftDiffPanel); only a closed or
  // freshly loaded page needs it reopened here
  var wantsReview = !!state.reviewOpen && !(state.draftDiffOpen && state.reviewMode === "review");
  if (!state.draft || !state.canEdit) { if (wantsReview && state.draft) review(); return; }
  var draftAtStart = state.draft;
  api("/api/draft/pending-apply").then(function (body) {
    if (state.draft !== draftAtStart || !state.session) return;
    if (!body || body.pending !== true || typeof body.code !== "string" || !/^[A-Za-z0-9]{4,64}$/.test(body.code)) {
      if (wantsReview) review();
      return;
    }
    state.awaitingConsoleApply = true;
    if (wantsReview) {
      state.reviewOpen = true;
      body.restored = true;
      renderConsoleConfirm(body);
      saveWorkspace();
    }
  }).catch(function () { if (wantsReview && state.draft === draftAtStart) review(); });
}

function gate(message, retry, title, key) {
  // Text typed a moment ago may not have been written yet; the gate must never be the reason it is lost.
  captureRecoveryNow();
  tabsStop();
  hideSessionClock();
  hide("workspace");
  show("gate");
  clearSessionClock();
  // M19d: the top bar's section breadcrumb (updateTopbarBreadcrumb) only makes sense while the workspace is shown.
  var topbarSection = document.getElementById("topbar-section");
  if (topbarSection) topbarSection.textContent = t("shell.brandSuffix");
  state.gateKey = key || null;
  state.gateMessage = message;
  state.gateRetry = retry || null;
  var heading = document.querySelector("#gate h1");
  if (heading) heading.textContent = title || t("gate.title");
  document.getElementById("gate-message").textContent = message;
  var actions = document.getElementById("gate-actions");
  if (actions) {
    actions.textContent = "";
    if (retry) actions.appendChild(el("button", { type: "button", class: "primary", text: t("gate.retry"), onclick: retry }));
  }
  mountReconnectForm(key);
  if (key === "gate.unreachable" && retry) scheduleGateRetry(retry);
  else cancelGateRetry();
  if (key !== "gate.unreachable" && key !== "gate.retryGaveUp") gateRetryAttempt = 0;
}

// A gate whose message is one of the shell's own texts, so a language switch can show it again in the new language.
function gateT(key, retry) {
  gate(t(key), retry, undefined, key);
}

// A small "leave" glyph (door with an arrow), drawn inline so it follows the text colour and needs no asset.
function signOutIcon() {
  var ns = "http://www.w3.org/2000/svg";
  var svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 16 16");
  svg.setAttribute("width", "14");
  svg.setAttribute("height", "14");
  svg.setAttribute("aria-hidden", "true");
  svg.setAttribute("class", "session-signout-icon");
  ["M6 2.5H3.5a1 1 0 0 0-1 1v9a1 1 0 0 0 1 1H6", "M10 5l3 3-3 3", "M13 8H6.5"].forEach(function (d) {
    var path = document.createElementNS(ns, "path");
    path.setAttribute("d", d);
    path.setAttribute("fill", "none");
    path.setAttribute("stroke", "currentColor");
    path.setAttribute("stroke-width", "1.5");
    path.setAttribute("stroke-linecap", "round");
    path.setAttribute("stroke-linejoin", "round");
    svg.appendChild(path);
  });
  return svg;
}

function renderSession() {
  var box = document.getElementById("session");
  box.textContent = "";
  var actor = state.actor || {};
  var label = actor.console ? t("session.console") : t("session.player", { id: String(actor.id || "").slice(0, 8) || "?" });
  // On a phone the text is hidden to save room; the title keeps it one touch away.
  var who = t("session.signedInAs", { who: label });
  box.setAttribute("title", who);
  box.setAttribute("role", "group");
  box.setAttribute("aria-label", who);
  var canEdit = state.permissions.indexOf("velocityconduit.editor.edit") >= 0;
  var initial = (label.replace(/^[^\p{L}\p{N}]+/u, "").charAt(0) || "?").toUpperCase();
  box.appendChild(el("span", { class: "session-avatar", "aria-hidden": "true", text: initial }));
  box.appendChild(el("span", { class: "session-identity" }, [
    el("span", { class: "session-name", text: label }),
    el("span", { class: "session-role " + (canEdit ? "ok" : "muted"), text: canEdit ? t("session.editor") : t("session.readOnly") })
  ]));
  var signOut = el("button", { type: "button", class: "link session-signout", title: t("session.signOut"), "aria-label": t("session.signOut"), onclick: logout });
  signOut.appendChild(signOutIcon());
  signOut.appendChild(el("span", { text: t("session.signOut") }));
  box.appendChild(signOut);
}

// Explorer actions are rendered in context beside the active folder and each YAML file.
function updateAddButton() {
  if (state.listBody) renderList(state.listBody);
}

function logout() {
  api("/api/session/logout", { method: "POST", body: {} }).then(function () {
    state.csrf = null;
    state.draft = null;
    state.session = null;
    state.enabledOverrides = Object.create(null);
    clearWorkspaceSnapshot();
    gateT("gate.signedOutNew");
  }).catch(function (error) {
    if (error && error.status === 401) {
      state.csrf = null;
      state.draft = null;
      state.session = null;
      clearWorkspaceSnapshot();
      gateT("gate.signedOut");
    }
    else toast(t("ui.logout.signOutFailed", { message: str(error && error.message) }), "error");
  });
}

// The Explorer is a tree of all YAML files, not a single paginated list. Load every definitions page
// before grouping entries by source file; otherwise anything beyond the first API page appears to have zero children.
function fetchAllDefinitionPages(path, firstBody) {
  var pageCount = Number(firstBody && firstBody.pages) || 1;
  var pageSize = Number(firstBody && firstBody.pageSize) || 0;
  if (pageCount <= 1 || pageSize <= 0 || !Array.isArray(firstBody.items)) return Promise.resolve(firstBody);

  var separator = path.indexOf("?") >= 0 ? "&" : "?";
  var requests = [];
  for (var page = 2; page <= pageCount; page++) {
    requests.push(api(path + separator + "page=" + page + "&pageSize=" + pageSize));
  }
  return Promise.all(requests).then(function (pages) {
    var complete = Object.assign({}, firstBody);
    var items = firstBody.items.slice();
    pages.forEach(function (body) {
      if (Array.isArray(body.items)) items = items.concat(body.items);
    });
    complete.items = items;
    complete.page = 1;
    complete.pageSize = items.length;
    complete.pages = 1;
    return complete;
  });
}

// Out-of-order guard: only the latest list/detail request may touch the DOM (fast typing, tab switches, double clicks).
function loadList() {
  var seq = ++state.listSeq;
  var list = document.getElementById("list");
  var query = state.query ? "?query=" + encodeURIComponent(state.query) : "";
  var listPath = "/api/" + state.kind + query;
  // Use a larger first page for ordinary servers and transparently fetch any remaining pages for large catalogs.
  var listRequest = listPath + (query ? "&" : "?") + "pageSize=200";
  if (!state.items.length && !state.files.length) {
    list.textContent = "";
    for (var i = 0; i < 5; i++) list.appendChild(el("li", { class: "skeleton row-skeleton", "aria-hidden": "true" }));
  }
  api(listRequest).then(function (body) {
    if (seq !== state.listSeq) return null;
    return fetchAllDefinitionPages(listPath, body);
  }).then(function (body) {
    if (seq !== state.listSeq || !body) return;
    var raw = Array.isArray(body.items) ? body.items : [];
    state.items = raw.filter(function (i) { return i && typeof i.name === "string" && i.name !== ""; });
    state.files = Array.isArray(body.files) ? body.files.filter(function (file) { return file && typeof file.name === "string" && typeof file.path === "string"; }) : [];
    state.skipped = raw.length - state.items.length;
    renderList(body);
    if (typeof state.restoreListScrollTop === "number") {
      list.scrollTop = state.restoreListScrollTop;
      state.restoreListScrollTop = null;
    }
    var restoringSelection = state.restoreSelection;
    if (restoringSelection) {
      state.restoreSelection = null;
      var resumeItem = null;
      for (var index = 0; index < state.items.length; index++) {
        if (state.items[index].name === restoringSelection) { resumeItem = state.items[index]; break; }
      }
      if (resumeItem) {
        select(resumeItem);
      } else {
        // Keep the open detail even when the currently filtered list does not include it.
        state.selected = restoringSelection;
        markSelected();
        saveWorkspace();
        loadDetail({ name: restoringSelection });
      }
    }
    if (state.revealSelection) { state.revealSelection = false; revealSelectedInList(); }
    if (!restoringSelection || !state.selected) restorePageScroll();
    if (state.restoringWorkspace) {
      state.restoringWorkspace = false;
      saveWorkspace();
    }
  }).catch(function (error) {
    if (seq !== state.listSeq) return;
    if (error.status === 401) { fail(error); return; }
    state.items = [];
    state.files = [];
    list.textContent = "";
    document.getElementById("count").textContent = "";
    if (!error.kind) console.error(error);
    list.appendChild(el("li", null, [errorBox((error.kind ? error.message : t("ui.loadList.listDataCouldNot")), loadList)]));
  });
}

function explorerActionIcon(name) {
  var ns = "http://www.w3.org/2000/svg";
  var svg = document.createElementNS(ns, "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("width", "16");
  svg.setAttribute("height", "16");
  svg.setAttribute("fill", "none");
  svg.setAttribute("stroke", "currentColor");
  // M19d: was 1.8, the only place in the app that didn't use the --ic-* mask icons' 2px stroke; now one weight
  // everywhere an icon appears, instead of this registry's icons reading slightly thinner next to the rail's.
  svg.setAttribute("stroke-width", "2");
  svg.setAttribute("stroke-linecap", "round");
  svg.setAttribute("stroke-linejoin", "round");
  svg.setAttribute("aria-hidden", "true");
  svg.setAttribute("focusable", "false");
  var paths = {
    plus: ["M12 5v14", "M5 12h14"],
    pencil: ["M12 20h9", "M16.5 3.5a2.12 2.12 0 0 1 3 3L8 18l-4 1 1-4Z"],
    trash: ["M3 6h18", "M8 6V4h8v2", "M19 6l-1 14H6L5 6", "M10 11v6", "M14 11v6"],
    up: ["M12 19V5", "M5 12l7-7 7 7"],
    down: ["M12 5v14", "M19 12l-7 7-7-7"],
    copy: ["M9 9h10a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H9a1 1 0 0 1-1-1V10a1 1 0 0 1 1-1Z", "M5 15H4a1 1 0 0 1-1-1V4a1 1 0 0 1 1-1h10a1 1 0 0 1 1 1v1"],
    archive: ["M3 4h18v4H3z", "M5 8v12h14V8", "M10 12h4"],
    collapse: ["M7 4l5 5 5-5", "M7 20l5-5 5 5"],
    sidebarClose: ["M3 4h18v16H3z", "M9 4v16", "M16 9l-3 3 3 3"],
    sidebarOpen: ["M3 4h18v16H3z", "M9 4v16", "M13 9l3 3-3 3"],
    expand: ["M7 9l5-5 5 5", "M7 15l5 5 5-5"],
    command: ["M4 5h16v14H4z", "m7 10 3 2-3 2", "M12 15h4"],
    trigger: ["M13 2 5 14h6l-1 8 9-12h-6z"],
    download: ["M12 3v12", "M7 10l5 5 5-5", "M5 21h14"],
    upload: ["M12 15V3", "M7 8l5-5 5 5", "M5 21h14"],
    clock: ["M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z", "M12 7v5l3 2"],
    // M19b: a single right-pointing chevron, rotated 90° by CSS when its row is expanded, replacing the old
    // "▸"/"▾" text glyphs (GitHub's own tree view rotates one chevron rather than swapping two characters).
    chevron: ["M9 6l6 6-6 6"],
    // M19d: a stroke folder outline, replacing the Explorer's filled, hard-coded-gold .folder-icon background image
    // — the one icon in the app that wasn't this feather-style monochrome set.
    folder: ["M22 19a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h5l2 3h9a2 2 0 0 1 2 2z"],
    close: ["M18 6 6 18", "M6 6l12 12"],
    review: ["M3 4h18v16H3z", "M14 4v16", "M6 9h5", "M6 13h5"],
    chain: ["M10 13a5 5 0 0 0 7.54.54l3-3a5 5 0 0 0-7.07-7.07l-1.72 1.71", "M14 11a5 5 0 0 0-7.54-.54l-3 3a5 5 0 0 0 7.07 7.07l1.71-1.71"],
    signOut: ["M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4", "M16 17l5-5-5-5", "M21 12H9"]
  };
  (paths[name] || paths.plus).forEach(function (d) {
    var path = document.createElementNS(ns, "path");
    path.setAttribute("d", d);
    svg.appendChild(path);
  });
  return svg;
}

// M19b: the disclosure chevron shared by a folder row and a file row; CSS rotates it from the toggle button's own
// aria-expanded, so this never needs to know or re-render for collapsed vs expanded.
function explorerCaret() {
  var caret = el("span", { class: "explorer-caret", "aria-hidden": "true" });
  caret.appendChild(explorerActionIcon("chevron"));
  return caret;
}

// M19d: a folder row's icon, drawn from the same registry explorerDefinitionIcon uses for a file row's — replaces
// the old filled, hard-coded-gold .folder-icon background image (the one icon that wasn't this stroke set).
function explorerFolderIcon() {
  var icon = el("span", { class: "explorer-icon", "aria-hidden": "true" });
  icon.appendChild(explorerActionIcon("folder"));
  return icon;
}

function explorerDefinitionIcon(kind) {
  var isTrigger = kind === "triggers" || kind === "trigger";
  var icon = el("span", {
    class: "explorer-icon yaml-icon " + (isTrigger ? "yaml-icon-trigger" : "yaml-icon-command"),
    "aria-hidden": "true"
  });
  icon.appendChild(explorerActionIcon(isTrigger ? "trigger" : "command"));
  return icon;
}

// compactIconButton: a compact icon-only button; the label is its tooltip and accessible name. tone: "danger" for a destructive action.
function compactIconButton(iconName, label, onClick, tone) {
  var button = el("button", { type: "button", class: "icon-action" + (tone ? " " + tone : ""), title: label, "aria-label": label, onclick: onClick });
  button.appendChild(explorerActionIcon(iconName));
  return button;
}

function explorerActionButton(iconName, title, onClick, danger) {
  var button = el("button", {
    type: "button",
    class: "link explorer-file-action explorer-icon-button" + (danger ? " danger-text" : ""),
    title: title,
    "aria-label": title,
    onclick: onClick
  });
  button.appendChild(explorerActionIcon(iconName));
  return button;
}

// The numbered circle in front of an action. A list can hold 100 actions, and "100" does not sit comfortably in a
// 22px circle at the usual size, so a three-digit number gets the small style.
function stepBadge(number, attrs) {
  var label = String(number);
  var props = { class: "step" + (label.length > 2 ? " step-wide" : ""), text: label };
  Object.keys(attrs || {}).forEach(function (key) { props[key] = attrs[key]; });
  return el("span", props);
}

// Compact icon-only button for toolbars. The label is both the tooltip and the accessible name.
function iconButton(iconName, label, disabled, onclick, danger) {
  var node = el("button", {
    type: "button",
    class: "link icon-btn" + (danger ? " danger" : ""),
    title: label,
    "aria-label": label,
    onclick: onclick
  });
  node.appendChild(explorerActionIcon(iconName));
  if (disabled) node.disabled = true;
  return node;
}

// The Explorer can be folded away on a wide screen to give the editor the whole width. The choice is a per-browser
// convenience: it is remembered, and the page works the same when storage is unavailable.
var EXPLORER_COLLAPSED_KEY = "velocityconduit:explorer-collapsed";
function readExplorerCollapsed() {
  try { return !!window.localStorage && window.localStorage.getItem(EXPLORER_COLLAPSED_KEY) === "1"; } catch (ignored) { return false; }
}
function applyExplorerCollapsed() {
  var columns = document.querySelector(".columns");
  if (columns) columns.classList.toggle("explorer-collapsed", state.explorerCollapsed === true);
}
function setExplorerCollapsed(collapsed, keepFocus) {
  state.explorerCollapsed = collapsed === true;
  try { if (window.localStorage) window.localStorage.setItem(EXPLORER_COLLAPSED_KEY, state.explorerCollapsed ? "1" : "0"); } catch (ignored) {}
  applyExplorerCollapsed();
  renderList(state.listBody);
  var toggle = document.querySelector("#list .explorer-collapse-toggle");
  if (toggle && !keepFocus) toggle.focus();
}
state.explorerCollapsed = readExplorerCollapsed();

// The Explorer's width is dragged (or set with the arrow keys) on a wide screen and remembered per browser; dragging it
// narrower than EXPLORER_WIDTH.snap folds it away, the same as the hide button. Without storage the default width stays.
var EXPLORER_WIDTH_KEY = "velocityconduit:explorer-width";
var EXPLORER_WIDTH = { min: 220, max: 560, def: 310, snap: 170 };
function clampExplorerWidth(width) {
  var columns = document.querySelector(".columns");
  var room = columns && columns.clientWidth ? Math.floor(columns.clientWidth * 0.5) : EXPLORER_WIDTH.max;
  return Math.max(EXPLORER_WIDTH.min, Math.min(EXPLORER_WIDTH.max, room, Math.round(width)));
}
function readExplorerWidth() {
  try {
    var value = window.localStorage ? parseInt(window.localStorage.getItem(EXPLORER_WIDTH_KEY), 10) : NaN;
    return isFinite(value) ? Math.max(EXPLORER_WIDTH.min, Math.min(EXPLORER_WIDTH.max, value)) : null;
  } catch (ignored) { return null; }
}
state.explorerWidth = readExplorerWidth();
function applyExplorerWidth() {
  var columns = document.querySelector(".columns");
  var resizer = document.getElementById("explorer-resizer");
  if (!columns) return;
  var width = state.explorerWidth ? clampExplorerWidth(state.explorerWidth) : null;
  // M19a: --explorer-w is set on .workspace-main, not .columns, so the search field (a sibling of .columns, not a
  // descendant of it) can read the real, possibly-dragged width too (bug found from a screenshot: the search field
  // was a fixed guess at 310px-wide Explorer and never tracked an actual drag, which can be 220-560px).
  var widthHost = document.querySelector(".workspace-main") || columns;
  if (width) widthHost.style.setProperty("--explorer-w", width + "px");
  else widthHost.style.removeProperty("--explorer-w");
  if (resizer) {
    resizer.setAttribute("aria-valuemin", String(EXPLORER_WIDTH.min));
    resizer.setAttribute("aria-valuemax", String(EXPLORER_WIDTH.max));
    resizer.setAttribute("aria-valuenow", String(width || EXPLORER_WIDTH.def));
  }
}
function setExplorerWidth(width, persist) {
  state.explorerWidth = width === null ? null : clampExplorerWidth(width);
  applyExplorerWidth();
  if (!persist) return;
  try {
    if (!window.localStorage) return;
    if (state.explorerWidth === null) window.localStorage.removeItem(EXPLORER_WIDTH_KEY);
    else window.localStorage.setItem(EXPLORER_WIDTH_KEY, String(state.explorerWidth));
  } catch (ignored) { /* the width is a convenience; the page works without storage */ }
}
// The handle is built once, before the language file may have loaded, so setLocale labels it again.
function labelExplorerResizer() {
  var resizer = document.getElementById("explorer-resizer");
  if (!resizer) return;
  resizer.setAttribute("aria-label", t("ui.renderList.resizeExplorer"));
  resizer.setAttribute("title", t("ui.renderList.resizeExplorer"));
}
function initExplorerResizer() {
  var columns = document.querySelector(".columns");
  var resizer = document.getElementById("explorer-resizer");
  if (!columns || !resizer || resizer.getAttribute("data-ready")) return;
  resizer.setAttribute("data-ready", "true");
  labelExplorerResizer();
  applyExplorerWidth();
  var dragging = false;
  var raw = 0;
  function widthFrom(event) { return event.clientX - columns.getBoundingClientRect().left; }
  resizer.addEventListener("pointerdown", function (event) {
    if (event.button !== undefined && event.button !== 0) return;
    dragging = true;
    raw = widthFrom(event);
    columns.classList.add("explorer-resizing");
    try { resizer.setPointerCapture(event.pointerId); } catch (ignored) {}
    event.preventDefault();
  });
  resizer.addEventListener("pointermove", function (event) {
    if (!dragging) return;
    raw = widthFrom(event);
    if (state.explorerCollapsed) {
      // dragged out of the rail: show the Explorer and carry on resizing it under the pointer
      if (raw < EXPLORER_WIDTH.snap) return;
      setExplorerCollapsed(false, true);
    }
    setExplorerWidth(raw, false);
    columns.classList.toggle("explorer-resizing-snap", raw < EXPLORER_WIDTH.snap);
  });
  function endDrag(event) {
    if (!dragging) return;
    dragging = false;
    columns.classList.remove("explorer-resizing", "explorer-resizing-snap");
    try { resizer.releasePointerCapture(event.pointerId); } catch (ignored) {}
    if (state.explorerCollapsed) return;
    if (raw < EXPLORER_WIDTH.snap) {
      // dragged shut: fold the Explorer and keep the last real width for when it is shown again
      state.explorerWidth = readExplorerWidth();
      applyExplorerWidth();
      setExplorerCollapsed(true);
      return;
    }
    setExplorerWidth(raw, true);
  }
  resizer.addEventListener("pointerup", endDrag);
  resizer.addEventListener("pointercancel", endDrag);
  resizer.addEventListener("dblclick", function () { setExplorerWidth(null, true); });
  resizer.addEventListener("keydown", function (event) {
    if (state.explorerCollapsed) {
      if (event.key === "ArrowRight" || event.key === "Enter" || event.key === "End") { event.preventDefault(); setExplorerCollapsed(false, true); }
      return;
    }
    var current = state.explorerWidth || EXPLORER_WIDTH.def;
    var step = event.shiftKey ? 48 : 16;
    var next = null;
    if (event.key === "ArrowLeft") next = current - step;
    else if (event.key === "ArrowRight") next = current + step;
    else if (event.key === "Home") next = EXPLORER_WIDTH.min;
    else if (event.key === "End") next = EXPLORER_WIDTH.max;
    else if (event.key === "Enter") { setExplorerWidth(null, true); event.preventDefault(); return; }
    if (next === null) return;
    event.preventDefault();
    setExplorerWidth(next, true);
  });
  window.addEventListener("resize", applyExplorerWidth);
  // the empty part of the slim rail brings the Explorer back
  var rail = document.getElementById("list");
  if (rail) rail.addEventListener("click", function (event) {
    if (state.explorerCollapsed && !(event.target.closest && event.target.closest("button"))) setExplorerCollapsed(false);
  });
  // Ctrl/Cmd+B hides or shows the Explorer on a wide screen, but never takes the key away from a text field.
  document.addEventListener("keydown", function (event) {
    if (!(event.ctrlKey || event.metaKey) || event.shiftKey || event.altKey || String(event.key).toLowerCase() !== "b") return;
    if (!window.matchMedia || !window.matchMedia("(min-width: 821px)").matches) return;
    var target = event.target;
    if (target && (target.isContentEditable || /^(INPUT|TEXTAREA|SELECT)$/.test(target.tagName || ""))) return;
    if (!document.querySelector("#list .explorer-collapse-toggle")) return;
    event.preventDefault();
    setExplorerCollapsed(!state.explorerCollapsed);
  });
}

var lastListSignature = null;
function renderList(body) {
  var list = document.getElementById("list");
  // Skip the rebuild when nothing visible changed (every edit calls loadList); rebuilding flashes and resets hover/scroll.
  var signature = null;
  try {
    signature = JSON.stringify([state.kind, state.query, state.items, state.files, state.skipped, state.draft && [state.draft.kind, state.draft.name, state.draft.file],
      state.enabledOverrides, state.collapsedFiles, state.targetFileName, state.selected, state.canEdit, state.helpOpen, state.explorerCollapsed,
      I18N.locale]); // a language switch must rebuild the header/row tooltips too
  } catch (ignored) { signature = null; }
  applyExplorerCollapsed();
  if (signature !== null && signature === lastListSignature && list.querySelector(".explorer-header")) return;
  lastListSignature = signature;
  var previousScrollTop = list.scrollTop;
  list.textContent = "";
  state.listBody = body || state.listBody || { items: state.items, total: state.items.length };
  var total = typeof state.listBody.total === "number" ? state.listBody.total : state.items.length;
  var displayItems = state.items.slice();
  var draftOnlyItem = null;
  var expectedDraftKind = state.kind === "triggers" ? "trigger" : "command";
  if (state.draft && state.draft.kind === expectedDraftKind && state.draft.name
      && state.draft.file && !displayItems.some(function (item) { return item.name === state.draft.name; })) {
    draftOnlyItem = {
      name: state.draft.name,
      file: state.draft.file,
      type: "new",
      enabled: false,
      state: "draft",
      origin: (state.files.filter(function (file) { return file.path === state.draft.file; })[0] || {}).origin || "editor",
      draftOnly: true
    };
    displayItems.push(draftOnlyItem);
  }

  var countText = state.query ? tn("ui.list.countMatching", total) : tn("ui.list.count", total);
  if (draftOnlyItem) countText += t("ui.renderList.unappliedDraft");
  if (state.skipped) countText += t("ui.renderList.unreadableSkipped", { skipped: state.skipped });
  document.getElementById("count").textContent = countText;
  list.removeAttribute("role");
  list.setAttribute("aria-label", (state.kind === "triggers" ? t("ui.renderList.triggerFileExplorer") : t("ui.renderList.commandFileExplorer")));

  var queryNeedle = state.query.toLowerCase();
  var visibleFiles = state.files.filter(function (file) {
    return !queryNeedle || file.name.toLowerCase().indexOf(queryNeedle) >= 0
      || displayItems.some(function (item) {
        return item.file === file.path && (!queryNeedle || item.name.toLowerCase().indexOf(queryNeedle) >= 0 || state.items.indexOf(item) >= 0);
      });
  });
  if (!displayItems.length && !visibleFiles.length) {
    var title = (state.query ? t("ui.renderList.noMatch", { query: clipQuery(state.query) }) : t("ui.renderList.noDefinedYet", { kind: state.kind }));
    var hint = state.listBody.message || (state.query ? t("ui.list.tryShorter") : t("ui.list.addDefinitions"));
    list.appendChild(el("li", { class: "explorer-empty" }, [emptyBox(title, hint, state.query ? clearSearch : null, t("ui.list.clearSearch"))]));
    return;
  }

  // The server returns real YAML files separately from definition search results, including files with no definitions.
  // Paths are display metadata only; mutations send a basename which the server resolves inside the allow-list.
  var root = { folders: Object.create(null), files: Object.create(null) };
  function ensureFile(filePath, metadata) {
    var normalPath = str(filePath, t("ui.list.unassignedFile")).replace(/\\/g, "/");
    var parts = normalPath.split("/").filter(function (part) { return !!part && part !== "."; });
    if (!parts.length) parts = [t("ui.list.unassignedFile")];
    var filename = parts.pop();
    var folder = root;
    var accumulated = [];
    parts.forEach(function (part) {
      accumulated.push(part);
      var folderPath = accumulated.join("/");
      if (!folder.folders[part]) folder.folders[part] = { name: part, path: folderPath, folders: Object.create(null), files: Object.create(null) };
      folder = folder.folders[part];
    });
    if (!folder.files[filename]) folder.files[filename] = { name: filename, path: normalPath, items: [], meta: null };
    if (metadata) folder.files[filename].meta = metadata;
    return folder.files[filename];
  }

  visibleFiles.forEach(function (file) {
    ensureFile(file.path, file);
  });
  displayItems.forEach(function (item) {
    var filePath = str(item.file, t("ui.list.unassignedFile")).replace(/\\/g, "/");
    ensureFile(filePath, null).items.push(item);
  });

  var fileKeys = [];
  var folderKeys = [];
  var itemsByFile = Object.create(null);
  (function collectFileKeys(folder) {
    Object.keys(folder.folders).forEach(function (name) {
      // the kind's own root folder is not drawn (see the end of renderList), so there is nothing of its own to fold
      if (folder !== root || name !== state.kind) folderKeys.push(state.kind + ":folder:" + folder.folders[name].path);
      collectFileKeys(folder.folders[name]);
    });
    Object.keys(folder.files).forEach(function (name) {
      var key = state.kind + ":file:" + folder.files[name].path;
      if (folder.files[name].items.length === 1) return;
      fileKeys.push(key);
      itemsByFile[key] = folder.files[name].items;
    });
  })(root);
  // the file holding the open definition stays unfolded, so "collapse all" never hides where you are; read when
  // used, because choosing a definition only marks its row and does not rebuild this list
  function foldableFileKeys() {
    return fileKeys.filter(function (key) {
      return !(state.selected && itemsByFile[key].some(function (item) { return item.name === state.selected; }));
    });
  }
  var anyFileOpen = foldableFileKeys().some(function (key) { return !state.collapsedFiles[key]; });
  var foldLabel = state.explorerCollapsed ? t("ui.renderList.showExplorer") : t("ui.renderList.hideExplorer");
  var foldToggle = explorerActionButton(state.explorerCollapsed ? "sidebarOpen" : "sidebarClose", foldLabel + " (Ctrl+B)", function () {
    setExplorerCollapsed(!state.explorerCollapsed);
  }, false);
  foldToggle.classList.add("explorer-collapse-toggle");
  foldToggle.setAttribute("aria-expanded", String(!state.explorerCollapsed));
  foldToggle.setAttribute("aria-controls", "list");
  foldToggle.setAttribute("aria-keyshortcuts", "Control+B Meta+B");
  foldToggle.setAttribute("aria-label", foldLabel);
  // The rail that stays when the Explorer is hidden keeps the Commands / Triggers switch within reach.
  var railKinds = el("div", { class: "explorer-rail-kinds" }, ["commands", "triggers"].map(function (kind) {
    var tab = document.querySelector('.tab[data-kind="' + kind + '"]');
    var label = tab ? tab.textContent.trim() : kind;
    var button = explorerActionButton(kind === "triggers" ? "trigger" : "command", label, function () {
      if (tab && state.kind !== kind) tab.click();
    }, false);
    button.classList.add("explorer-rail-kind");
    button.setAttribute("aria-pressed", String(state.kind === kind));
    return button;
  }));
  // One button folds or unfolds every file, whichever is next; unfolding also reopens collapsed folders.
  var foldAll = explorerActionButton(anyFileOpen ? "collapse" : "expand",
    anyFileOpen ? t("ui.renderList.collapseAllFiles") : t("ui.renderList.expandAllFiles"), function () {
      var foldNow = foldableFileKeys().some(function (key) { return !state.collapsedFiles[key]; });
      if (foldNow) foldableFileKeys().forEach(function (key) { state.collapsedFiles[key] = true; });
      else fileKeys.concat(folderKeys).forEach(function (key) { delete state.collapsedFiles[key]; });
      renderList(state.listBody);
    }, false);
  foldAll.classList.add("explorer-fold-all");
  if (!fileKeys.length && !folderKeys.length) foldAll = null; // every file is a one-definition row: nothing to fold
  // New YAML files are created in the kind's own folder; its button lives in the header now that that folder is not
  // drawn as a row of its own (it only repeated the section the rail already shows).
  var addFileButton = null;
  if (state.canEdit && !state.helpOpen) {
    addFileButton = explorerActionButton("plus", t("ui.renderList.addYamlFile", { path: state.kind }), openCreateFileDialog, false);
    addFileButton.classList.add("explorer-header-add");
  }
  list.appendChild(el("li", { class: "explorer-header" }, [
    el("span", { class: "explorer-heading", id: "explorer-breadcrumb" }),
    el("div", { class: "explorer-header-actions" }, [
      foldToggle,
      railKinds,
      foldAll,
      explorerActionButton("download", t("ui.export.all"), function () { openExportDialog({ scope: "all", kind: "both" }); }, false),
      state.canEdit ? explorerActionButton("upload", t("ui.import.open"), function () { openImportDialog(); }, false) : null,
      addFileButton
    ])
  ]));

  function folderCount(folder) {
    var count = 0;
    Object.keys(folder.files).forEach(function (name) { count += folder.files[name].items.length; });
    Object.keys(folder.folders).forEach(function (name) { count += folderCount(folder.folders[name]); });
    return count;
  }

  function appendFolder(folder, parent) {
    var key = state.kind + ":folder:" + folder.path;
    var collapsed = !!state.collapsedFiles[key];
    var toggle = el("button", {
      type: "button",
      class: "explorer-toggle explorer-folder-toggle",
      "aria-expanded": String(!collapsed),
      title: folder.path,
      onclick: function () {
        state.collapsedFiles[key] = !state.collapsedFiles[key];
        renderList(state.listBody);
      }
    }, [
      explorerCaret(),
      explorerFolderIcon(),
      el("span", { class: "explorer-label", text: folder.name, title: folder.path }),
      el("span", { class: "explorer-count", text: String(folderCount(folder)) })
    ]);
    var folderChildren = [toggle];
    var folderRow = el("div", { class: "explorer-folder-row" }, folderChildren);
    var li = el("li", { class: "explorer-folder" }, [folderRow]);
    parent.appendChild(li);
    if (collapsed) return;
    var children = el("ul", { class: "explorer-children" });
    Object.keys(folder.folders).sort(function (a, b) { return a.localeCompare(b); }).forEach(function (name) {
      appendFolder(folder.folders[name], children);
    });
    Object.keys(folder.files).sort(function (a, b) { return a.localeCompare(b); }).forEach(function (name) {
      appendFile(folder.files[name], children);
    });
    li.appendChild(children);
  }

  function appendFile(file, parent) {
    var key = state.kind + ":file:" + file.path;
    var collapsed = !!state.collapsedFiles[key];
    // The API supplies definitions in their source YAML order; retain it in the Explorer.
    var items = file.items.slice();
    // A file that holds a single definition is one row, not a file row with one child under it: the definition's
    // own row, with the file name beside it when the two differ. The file's actions still appear on hover.
    var single = items.length === 1;
    var meta = file.meta || {};
    var toggle = single ? singleDefinitionRow(items[0], file, meta) : el("button", {
      type: "button",
      class: "explorer-toggle explorer-file-toggle" + (state.targetFileName === file.name ? " target-selected" : ""),
      "aria-expanded": String(!collapsed),
      title: t("ui.renderList.clickFilenameChooseWhere", { path: file.path }),
      onclick: function (event) {
        if (event && event.target && event.target.closest && event.target.closest(".explorer-label")) {
          state.targetFileName = file.name;
          state.collapsedFiles[key] = false;
          renderList(state.listBody);
          toast(t("ui.renderList.newDefinitionsWillAdded", { path: file.path }), "info");
          return;
        }
        state.collapsedFiles[key] = !state.collapsedFiles[key];
        renderList(state.listBody);
      }
    }, [
      explorerCaret(),
      explorerDefinitionIcon(state.kind),
      el("span", { class: "explorer-label mono", text: file.name, title: file.path }),
      el("span", { class: "explorer-count", text: String(items.length) })
    ]);
    var rowChildren = [toggle];
    if (!single) rowChildren.push(el("span", {
      class: "explorer-file-origin origin-" + cls(meta.origin),
      text: str(meta.origin, "unknown"),
      title: t("ui.list.sourceTitle", { origin: str(meta.origin, t("ui.common.unknown")) })
    }));
    // One group, so the icons sit side by side instead of on top of each other (the group is an overlay at the row's end).
    var fileActions = [];
    if (state.session && !state.helpOpen) {
      fileActions.push(explorerActionButton(
        "download",
        t("ui.export.file", { name: file.name }),
        function () { openExportDialog({ scope: "file", kind: state.kind === "triggers" ? "trigger" : "command", file: file.name }); },
        false
      ));
      fileActions.push(explorerActionButton(
        "archive",
        t("ui.renderList.viewBackups", { name: file.name }),
        function () {
          openBackups({ kind: state.kind, targetName: file.name, targetPath: file.path });
        },
        false
      ));
    }
    if (state.canEdit && !state.helpOpen) {
      fileActions.push(explorerActionButton(
        "plus",
        t(state.kind === "triggers" ? "ui.list.addTriggerTo" : "ui.list.addCommandTo", { file: file.name }),
        function () {
          state.targetFileName = file.name;
          openAddDialog();
        },
        false
      ));
      fileActions.push(explorerActionButton(
        "pencil",
        t("ui.renderList.rename", { name: file.name }),
        function () { openRenameFileDialog(file.meta || { name: file.name, path: file.path, origin: "unknown" }); },
        false
      ));
      fileActions.push(explorerActionButton(
        "trash",
        t("ui.renderList.delete", { name: file.name }),
        function () { confirmDeleteFile(file.meta || { name: file.name, path: file.path, origin: "unknown" }); },
        true
      ));
    }
    if (fileActions.length) rowChildren.push(el("div", { class: "explorer-file-actions" }, fileActions));
    var fileRow = el("div", { class: "explorer-file-row" + (single ? " explorer-file-single" : "") }, rowChildren);
    var li = el("li", { class: "explorer-file" + (single ? " explorer-definition" : "") }, [fileRow]);
    parent.appendChild(li);
    if (collapsed || single) return;
    var children = el("ul", { class: "explorer-children explorer-definitions" });
    items.forEach(function (item) { children.appendChild(listItem(item)); });
    li.appendChild(children);
  }

  // The kind's own root folder ("commands/" under Commands) is not drawn as a row: it would only repeat the section
  // already named by the rail and the top bar. Its sub-folders and files sit at the top level instead.
  var kindRoot = root.folders[state.kind];
  var topFolders = Object.keys(root.folders).filter(function (name) { return name !== state.kind; }).map(function (name) { return root.folders[name]; });
  var topFiles = Object.keys(root.files).map(function (name) { return root.files[name]; });
  if (kindRoot) {
    Object.keys(kindRoot.folders).forEach(function (name) { topFolders.push(kindRoot.folders[name]); });
    Object.keys(kindRoot.files).forEach(function (name) { topFiles.push(kindRoot.files[name]); });
  }
  topFolders.sort(function (a, b) { return a.name.localeCompare(b.name); }).forEach(function (folder) { appendFolder(folder, list); });
  topFiles.sort(function (a, b) { return a.name.localeCompare(b.name); }).forEach(function (file) { appendFile(file, list); });
  list.scrollTop = previousScrollTop;
  updateExplorerBreadcrumb();
}

// M19b: the Explorer header names where you are instead of saying the static, kind-less "Explorer" it used to.
// Kind, then any real sub-folders (the single folder matching the kind's own root — see renderList's ensureFile —
// is skipped, since showing "Commands / commands" would just repeat the rail section you're already on), the open
// file and the selected definition. Plain text, not links: this is current-location context, not new navigation.
function explorerBreadcrumbSegments() {
  var segments = [t(state.kind === "triggers" ? "nav.triggers" : "nav.commands")];
  var item = null;
  if (state.selected) {
    item = state.items.filter(function (candidate) { return candidate.name === state.selected; })[0];
    if (!item && state.draft && state.draft.name === state.selected) item = state.draft;
  }
  var filePath = item && typeof item.file === "string" ? item.file : (!state.selected && state.targetFileName ? state.targetFileName : null);
  var fileName = null;
  if (filePath) {
    var parts = filePath.replace(/\\/g, "/").split("/").filter(function (part) { return !!part && part !== "."; });
    fileName = parts.pop();
    if (parts[0] === state.kind) parts.shift();
    parts.forEach(function (part) { segments.push(part); });
    if (fileName) segments.push(fileName);
  }
  // a one-definition file named after its definition ("spawn.yml" holding "spawn") says it once
  var sameAsFile = fileName && fileName.replace(/\.ya?ml$/i, "") === state.selected;
  if (state.selected && !sameAsFile) segments.push(state.selected);
  return segments;
}

// Called after a full Explorer rebuild (renderList) and from markSelected, which updates selection without one
// (choosing a definition only marks its row for performance — see the comment above foldableFileKeys).
function updateExplorerBreadcrumb() {
  var host = document.getElementById("explorer-breadcrumb");
  if (!host) return;
  // The section name itself is already in the rail and the top bar, so it is not repeated here; with nothing open the
  // header shows the definition count instead.
  var segments = explorerBreadcrumbSegments().slice(1);
  if (!segments.length) {
    var count = document.getElementById("count");
    segments = [count && count.textContent ? count.textContent : t(state.kind === "triggers" ? "nav.triggers" : "nav.commands")];
  }
  host.textContent = "";
  host.title = segments.join(" / ");
  segments.forEach(function (segment, index) {
    if (index > 0) host.appendChild(el("span", { class: "explorer-breadcrumb-sep", "aria-hidden": "true", text: "/" }));
    host.appendChild(el("span", {
      class: "explorer-breadcrumb-seg" + (index === segments.length - 1 ? " explorer-breadcrumb-current" : ""),
      text: segment
    }));
  });
}

function definitionKey(kind, name) { return kind + ":" + name; }

// The merged Explorer row for a YAML file with exactly one definition (see renderList's appendFile): the definition's
// own .row button (same selection, state dot and type), plus the file name when it differs from the definition name.
function singleDefinitionRow(item, file, meta) {
  var button = listItem(item).firstChild;
  var stem = file.name.replace(/\.ya?ml$/i, "");
  if (stem !== item.name) {
    button.insertBefore(el("span", { class: "row-file mono", text: file.name }), button.querySelector(".row-type-tag"));
  }
  button.title = item.name + " — " + file.path + (meta.origin ? " (" + meta.origin + ")" : "");
  return button;
}

function listItem(item) {
  var key = definitionKey(state.kind, item.name);
  var hasOverride = Object.prototype.hasOwnProperty.call(state.enabledOverrides, key);
  var enabled = hasOverride ? state.enabledOverrides[key] : !!item.enabled;
  var enabledText = (item.draftOnly ? t("ui.listItem.draft") : (hasOverride ? (enabled ? t("ui.listItem.draftOn") : t("ui.listItem.draftOff")) : (enabled ? t("ui.listItem.on") : t("ui.listItem.off"))));
  var type = str(item.type, "?");
  var button = el("button", {
    type: "button",
    class: "row" + (state.selected === item.name ? " selected" : ""),
    dataset: { name: item.name, type: type },
    title: item.name,
    onclick: function () { select(item); }
  }, [
    el("span", { class: "row-name", text: item.name, title: item.name }),
    el("span", { class: "badge row-type-tag", text: type, title: t("ui.listItem.definitionType", { type: type }) }),
    el("span", {
      class: "badge row-state-tag " + (enabled ? "ok" : "off") + (hasOverride || item.draftOnly ? " warn" : ""),
      text: enabledText,
      title: (item.draftOnly ? t("ui.listItem.unappliedDraft") : (hasOverride ? t("ui.listItem.enabledStateChangedDraft") : (enabled ? t("ui.listItem.enabled") : t("ui.listItem.disabled"))))
    })
  ]);
  if (state.selected === item.name) button.setAttribute("aria-current", "true");
  return el("li", { class: "explorer-definition" }, [button]);
}

function markSelected() {
  Array.prototype.forEach.call(document.querySelectorAll("#list .row"), function (row) {
    var on = row.dataset.name === state.selected;
    row.classList.toggle("selected", on);
    if (on) row.setAttribute("aria-current", "true"); else row.removeAttribute("aria-current");
  });
  updateExplorerBreadcrumb();
}

// Explorer keys (see renderList) of the folders and YAML file that contain a definition.
function explorerKeysFor(item) {
  var file = str(item.file, t("ui.list.unassignedFile")).replace(/\\/g, "/");
  var parts = file.split("/").filter(function (part) { return !!part && part !== "."; });
  if (!parts.length) parts = [t("ui.list.unassignedFile")];
  parts.pop();
  var keys = [state.kind + ":file:" + file];
  var accumulated = [];
  parts.forEach(function (part) {
    accumulated.push(part);
    keys.push(state.kind + ":folder:" + accumulated.join("/"));
  });
  return keys;
}

// After jumping to a definition (dependency link, newly created item) make sure its row is visible in the Explorer:
// expand any collapsed parent and scroll only the list pane, never the page.
function revealSelectedInList() {
  if (!state.selected) return;
  var item = null;
  for (var i = 0; i < state.items.length; i++) {
    if (state.items[i].name === state.selected) { item = state.items[i]; break; }
  }
  if (!item && state.draft && state.draft.name === state.selected && state.draft.file) {
    var expectedKind = state.kind === "triggers" ? "trigger" : "command";
    if (state.draft.kind === expectedKind) item = { name: state.draft.name, file: state.draft.file };
  }
  if (!item) return;
  var changed = false;
  explorerKeysFor(item).forEach(function (key) {
    if (state.collapsedFiles[key]) { state.collapsedFiles[key] = false; changed = true; }
  });
  if (changed) renderList(state.listBody);
  var list = document.getElementById("list");
  var row = list && list.querySelector(".row.selected");
  if (!row) return;
  var header = list.querySelector(".explorer-header");
  var headerHeight = header ? header.offsetHeight : 0;
  var listRect = list.getBoundingClientRect();
  var rowRect = row.getBoundingClientRect();
  if (rowRect.top < listRect.top + headerHeight) list.scrollTop -= (listRect.top + headerHeight - rowRect.top) + 8;
  else if (rowRect.bottom > listRect.bottom) list.scrollTop += (rowRect.bottom - listRect.bottom) + 8;
}

function select(item) {
  var nextTargetFile = null;
  if (item && typeof item.file === "string") {
    var selectedParts = item.file.replace(/\\/g, "/").split("/");
    nextTargetFile = selectedParts[selectedParts.length - 1] || null;
  }
  // The review panel shows the draft, whichever definition is open beside it, so choosing another one leaves it open;
  // with the panel closed, a review response still in flight is dropped.
  if (!state.reviewOpen) state.reviewSeq++;
  // Re-clicking the open definition must not reload it (that silently threw away anything typed in its forms).
  if (state.selected === item.name && state.detail && state.detail.name === item.name) {
    if (nextTargetFile && state.targetFileName !== nextTargetFile) {
      state.targetFileName = nextTargetFile;
      renderList(state.listBody);
    }
    scrollDetailIntoView();
    return;
  }
  guardUnsaved(function () {
    if (nextTargetFile) state.targetFileName = nextTargetFile;
    state.selected = item.name;
    state.restoreSelection = null;
    markSelected();
    saveWorkspace();
    loadDetail(item);
    scrollDetailIntoView(true);
  });
}

// Anti-jitter: while a definition is reloading (skeleton -> form -> async actions/preview), keep the pane at its previous
// height so the page does not collapse and re-grow. Released once the async parts have rendered.
function holdDetailHeight() {
  var d = document.getElementById("detail");
  if (d && d.offsetHeight > 0) d.style.minHeight = Math.min(d.offsetHeight, 1600) + "px";
}
function releaseDetailHeight() {
  var release = function () { var d = document.getElementById("detail"); if (d) d.style.minHeight = ""; };
  if (window.requestAnimationFrame) window.requestAnimationFrame(function () { window.requestAnimationFrame(release); });
  else release();
}

// The lists of one definition (actions, steps, subcommands) are requested together with the definition itself instead of
// after it, so opening one costs a single round trip and the page is drawn once. A request is used once, by the editor
// that asked for it, and only while it is fresh.
var prefetched = Object.create(null);
var capabilitiesByType = Object.create(null);
function prefetchGet(url) {
  var promise = api(url);
  promise.catch(function () { /* the consumer reports it; an unused request is simply dropped */ });
  prefetched[url] = { promise: promise, at: Date.now() };
  return promise;
}
function apiOrPrefetched(url) {
  var entry = prefetched[url];
  delete prefetched[url];
  return entry && Date.now() - entry.at < 10000 ? entry.promise : api(url);
}

function loadDetail(item) {
  var seq = ++state.detailSeq;
  var detail = document.getElementById("detail");
  // Reloading the definition that is already open (after an edit, a toggle, a conflict) redraws it in place: no skeleton,
  // no entrance animation, and unsaved text in its forms is carried over.
  var inPlace = !!(state.detail && state.detail.name === item.name && state.detailKind === state.kind && state.selected === item.name);
  var type = item.type || (inPlace ? state.detail.type : "");
  if (!inPlace) {
    state.recoveryReady = false;
    state.detail = null;
    holdDetailHeight();
    detail.textContent = "";
    for (var i = 0; i < 4; i++) detail.appendChild(el("div", { class: "skeleton line-skeleton", "aria-hidden": "true" }));
  }
  var base = "/api/" + state.kind + "/" + encodeURIComponent(item.name);
  var wanted = [];
  if (state.canEdit) {
    var slot = inPlace ? currentActionSlot() : "actions";
    var actionsUrl = base + "/actions" + (slot === "actions" ? "" : "?slot=" + encodeURIComponent(slot));
    if (state.kind === "triggers") wanted.push(actionsUrl);
    else {
      wanted.push(base + "/subcommands");
      // What a type owns is learned from an earlier open of that type; the first open of a type asks for it afterwards.
      var learned = { form: { capabilities: capabilitiesByType[type] } };
      if (commandHas(learned, "action_list")) wanted.push(actionsUrl);
      if (commandHas(learned, "step_list")) wanted.push(base + "/steps");
    }
  }
  prefetched = Object.create(null);
  var companions = wanted.map(function (url) { return prefetchGet(url).then(null, function () { return null; }); });
  api(base).then(function (body) {
    if (seq !== state.detailSeq) return null;
    // Wait briefly for the companions so everything appears together; a slow one is picked up by its own editor.
    var grace = new Promise(function (resolve) { setTimeout(resolve, 1500); });
    return Promise.race([Promise.all(companions), grace]).then(function () { return body; });
  }).then(function (body) {
    if (!body || seq !== state.detailSeq) return;
    if (!body.name) { renderDetailMessage(serverMessage(body, t("ui.detail.incomplete"))); return; }
    state.animateDetail = !inPlace;
    renderDetail(body);
    prefetched = Object.create(null);
  }).catch(function (error) {
    prefetched = Object.create(null);
    if (seq !== state.detailSeq) return;
    if (error.status === 404) {
      recoveryDefinitionGone(state.kind, item.name);
      state.selected = null;
      renderDetailMessage(PLACEHOLDER);
      toast(t("ui.loadDetail.definitionNoLongerExists"), "error");
      loadList();
      return;
    }
    handle(error, function () { loadDetail(item); });
  });
}

function renderDetailMessage(message) {
  var detail = document.getElementById("detail");
  detail.textContent = "";
  detail.appendChild(el("p", { class: "muted", text: message === PLACEHOLDER ? t(PLACEHOLDER) : message }));
  state.pendingDetailScroll = false;
  restorePageScroll();
}

// What a command's type owns in the editor (its own action list, its numbered step list) comes from the server's command
// type registry through the form; the page keeps no list of type ids.
function commandHas(detail, capability) {
  var caps = detail && detail.form && detail.form.capabilities;
  return !!caps && caps.indexOf(capability) >= 0;
}

function renderDetail(d) {
  var enabledKey = definitionKey(state.kind, d.name);
  var hasEnabledOverride = Object.prototype.hasOwnProperty.call(state.enabledOverrides, enabledKey);
  if (hasEnabledOverride) {
    d.enabled = state.enabledOverrides[enabledKey];
    d.enabledDraft = true;
    d.state = d.enabled ? t("ui.detail.enabledDraft") : t("ui.detail.disabledDraft");
    (Array.isArray(d.fields) ? d.fields : []).forEach(function (field) {
      if (field && field.key === "enabled") field.value = String(d.enabled);
    });
  }
  // Unsaved text of the definition that is already open survives a rebuild of the same definition (a conflict reload, an
  // enable toggle, a type change); a different definition starts clean.
  var sameDefinition = !!(state.detail && state.detail.name === d.name);
  // Whether that definition is still drawn right now (a sign-in again also resets recoveryReady, see the gate code).
  var stillDrawn = sameDefinition && !!document.querySelector("#detail .detail-head");
  var carriedInputs = {};
  if (sameDefinition) {
    // Per editor host: two hosts can use the same control id (the command form and the action form both have field-message).
    ["command-form", "trigger-settings", "trigger-after", "nested-steps", "nested-subcommands"].forEach(function (hostId) {
      var captured = captureUnsavedInputs(document.getElementById(hostId));
      if (Object.keys(captured).length) carriedInputs[hostId] = captured;
    });
  }
  state.carriedInputs = carriedInputs;
  var restoreFocus = sameDefinition ? rememberFocus() : function () {};
  state.detail = d;
  state.detailKind = state.kind;
  if (state.kind === "commands" && d.type && d.form && Array.isArray(d.form.capabilities)) capabilitiesByType[d.type] = d.form.capabilities;
  var detail = document.getElementById("detail");
  detail.textContent = "";
  var detailHead = el("div", { class: "detail-head" }, [
    el("h2", { text: d.name }),
    el("span", { class: "badge", text: d.type || (state.kind === "triggers" ? "trigger" : "?") }),
    el("span", { id: "detail-enabled-status", class: "badge " + (d.enabled ? "ok" : "off") + (d.enabledDraft ? " warn" : ""), text: d.enabledDraft ? (d.enabled ? t("ui.detail.enabledDraft") : t("ui.detail.disabledDraft")) : stateWordFor(d.state) }),
    el("span", { class: "badge src-" + cls(d.origin), text: t("ui.detail.source", { origin: str(d.origin, t("ui.common.unknown")) }) })
  ]);
  Object.keys(d.textFormats || {}).forEach(function (key) {
    var info = d.textFormats[key] || {};
    var format = typeof info === "string" ? info : info.format;
    if (!format) return;
    detailHead.appendChild(el("span", {
      class: "badge " + (format === "MIXED" ? "warn" : (format === "LEGACY" || format === "MINIMESSAGE" ? "ok" : "muted")),
      title: diagText(info.text, info.message) || "",
      text: key + ": " + String(format).toLowerCase()
    }));
  });
  var exportKind = state.kind === "triggers" ? "trigger" : "command";
  detailHead.appendChild(el("div", { class: "detail-export" }, [
    exportIconButton("export-definition", "download", t("ui.export.button"), t("ui.export.buttonHint"),
      function () { openExportDialog({ scope: "definition", kind: exportKind, name: d.name }); }),
    state.kind === "triggers" ? exportIconButton("export-chain", "chain", t("ui.export.withChain"), t("ui.export.withChain"),
      function () { openExportDialog({ scope: "chain", kind: "trigger", name: d.name, direction: "down" }); }) : null
  ]));
  detail.appendChild(detailHead);
  detail.appendChild(el("p", { class: "muted mono detail-file", text: d.file }));

  if (d.canEditHere) {
    var enabledButton = el("button", {
      id: "enabled-toggle", type: "button", role: "switch",
      title: t("ui.renderDetail.hotEnableDisableSaves"),
      class: "switch" + (d.enabled ? " on" : ""),
      "aria-checked": String(!!d.enabled),
      onclick: function () { setDefinitionEnabled(!d.enabled); }
    }, [
      el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })]),
      el("span", { class: "switch-label", text: t("ui.renderDetail.enabled") })
    ]);
    detail.appendChild(el("div", { class: "definition-actions" }, [enabledButton]));
  }


  // Keep editable values in the same visual section as the definition preview instead of duplicating
  // them in a separate bordered editor card.
  var editableCommandForm = state.kind === "commands" && d.canEditHere && d.form;
  var sequenceInvocationOnly = !!(editableCommandForm && commandHas(d, "action_list"));
  var editableTriggerSettings = state.kind === "triggers" && d.canEditHere && d.trigger;
  var editableKeys = Object.create(null);
  if (editableCommandForm) {
    (d.form.fields || []).forEach(function (spec) {
      if (spec && spec.key !== undefined) editableKeys[String(spec.key)] = true;
    });
  }
  if (editableTriggerSettings) {
    // Keys with their own control (events, scope, the enable switch, each action list) come from the server.
    (d.trigger.dedicatedFields || []).forEach(function (key) { editableKeys[String(key)] = true; });
    (d.trigger.shownFields || []).forEach(function (key) { editableKeys[String(key)] = true; });
  }

  var fields = document.createElement("dl");
  fields.className = "fields";
  (Array.isArray(d.fields) ? d.fields : []).forEach(function (field) {
    if (!field || field.key === undefined || editableKeys[String(field.key)]) return;
    fields.appendChild(el("dt", { text: String(field.key) }));
    fields.appendChild(el("dd", { class: "mono", text: str(field.value, "—") }));
  });

  var hasEditableActions = d.canEditHere &&
    ((state.kind === "commands" && commandHas(d, "action_list")) || state.kind === "triggers");
  // One rail carries every editable part: each part is a stage whose header says what it is set to.
  var railHost = null;
  if (d.canEditHere && (state.kind === "triggers" ? !!d.trigger : !!d.form)) {
    if (!d.enabled) detail.appendChild(el("p", { class: "stage-off-note muted small", text: t("ui.renderDetail.disabledNoneRunsUntil") }));
    railHost = el("div", { id: "stages", class: "stages" });
    detail.appendChild(railHost);
  }
  var stageParent = railHost || detail;
  var afterStage = null;
  var runStage = null;
  var definitionPreviewHost = null;
  var commandFormHost = null;
  var triggerSettingsHost = null;
  var showFieldList = fields.childNodes.length > 0 && !editableCommandForm && !editableTriggerSettings;
  if (showFieldList || (editableCommandForm && !sequenceInvocationOnly) || editableTriggerSettings) {
    definitionPreviewHost = el("section", { class: "definition-preview" });
    // The read-only key list only helps when nothing here is editable; an editor shows the same values as controls.
    if (showFieldList) definitionPreviewHost.appendChild(fields);
    if (editableCommandForm && !sequenceInvocationOnly) {
      commandFormHost = el("div", { id: "command-form", class: "editor" });
      definitionPreviewHost.appendChild(commandFormHost);
    }
    if (editableTriggerSettings) {
      triggerSettingsHost = el("div", { id: "trigger-settings", class: "editor" });
      definitionPreviewHost.appendChild(triggerSettingsHost);
    }
    if (railHost && (editableTriggerSettings || commandFormHost)) {
      var firstStage = stageEl(editableTriggerSettings ? "when" : "command", { id: editableTriggerSettings ? "stage-when" : "stage-command" });
      firstStage.body.appendChild(definitionPreviewHost);
      railHost.appendChild(firstStage.root);
    } else {
      detail.appendChild(definitionPreviewHost);
    }
    if (commandFormHost) renderCommandForm(d.form, d.name, false);
  }

  if (hasEditableActions) {
    // Order follows the work: invocation fields (sequence only), the action list tabs and block editor, then the
    // preview of the selected list, so the preview reads as the result of what was just edited.
    var sequenceCommandHost = null;
    if (sequenceInvocationOnly) {
      sequenceCommandHost = el("div", { id: "command-form", class: "editor" });
      var commandStage = stageEl("command", { id: "stage-command" });
      commandStage.body.appendChild(el("div", { id: "action-preview", class: "action-preview" }, [sequenceCommandHost]));
      stageParent.appendChild(commandStage.root);
      renderCommandForm(d.form, d.name, true);
    }
    runStage = stageEl("run", { id: "stage-run" });
    stageParent.appendChild(runStage.root);
    var slotTabs = actionSlotTabs();
    if (slotTabs) {
      runStage.body.appendChild(slotTabs);
      runStage.body.appendChild(el("p", { id: "action-slot-help", class: "muted small slot-help", text: actionSlotHelp(currentActionSlot()) }));
    }
    runStage.body.appendChild(el("div", { id: "action-editor", class: "editor" }, [
      el("p", { class: "muted", text: t("ui.renderDetail.loadingActionBlocks") })
    ]));
    var previewDetails = el("details", { id: "preview-fold", class: "preview-fold" }, [
      el("summary", { text: t("ui.renderDetail.preview") }),
      el("div", { id: "action-preview-content" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingDraftPreview") })])
    ]);
    previewDetails.open = !!(state.openFolds && state.openFolds["preview-fold"]);
    previewDetails.addEventListener("toggle", function () {
      state.openFolds = state.openFolds || Object.create(null);
      state.openFolds["preview-fold"] = previewDetails.open;
    });
    runStage.body.appendChild(previewDetails);
    if (state.kind === "triggers") {
      afterStage = stageEl("after", { id: "stage-after" });
      afterStage.body.appendChild(el("div", { id: "trigger-after", class: "editor trigger-after" }));
      stageParent.appendChild(afterStage.root);
    }
    loadActions();
  } else if (d.actions && d.actions.length) {
    detail.appendChild(actionTimeline(d.actions));
  }
  // Rendered after the action editor exists, so settings that belong below the action lists can be placed there.
  if (triggerSettingsHost) renderTriggerSettings(d.trigger, d.name);

  // M13F F4.2/F4.3: nested builders for a command. Steps only exist on a console_command; subcommands on any command.
  var hasNested = state.kind === "commands" && d.canEditHere;
  if (hasNested && commandHas(d, "step_list")) {
    runStage = stageEl("run", { id: "stage-run" });
    runStage.body.appendChild(el("div", { id: "nested-steps", class: "editor" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingSteps") })]));
    stageParent.appendChild(runStage.root);
    nestedState.stepEdit = null;
    loadNested("steps");
  }
  if (hasNested) {
    var subsStage = stageEl("subs", { id: "sub-fold", open: false });
    subsStage.body.appendChild(el("div", { id: "nested-subcommands", class: "editor" }, [el("p", { class: "muted", text: t("ui.renderDetail.loadingSubcommands") })]));
    stageParent.appendChild(subsStage.root);
    nestedState.subEdit = null;
    loadNested("subcommands");
  }

  renderFlow();

  var dependencyHost = el("div", { id: "dependency-tree-host" });
  if (state.kind === "triggers") {
    // The chain map and the list of what this trigger starts belong to the end of its path.
    var chainParent = afterStage ? afterStage.body : detail;
    chainParent.appendChild(el("div", { id: "chain-map-host", class: "chain-map-host" }));
    chainParent.appendChild(el("details", { class: "stage-details" }, [
      el("summary", { text: t("ui.renderDetail.whatTriggerStartsAs") }),
      dependencyHost
    ]));
    renderChainMap();
  } else {
    (runStage ? runStage.body : detail).appendChild(dependencyHost);
  }
  renderDependencyTree(d, state.kind, dependencyHost);
  // M20b: what happened to this trigger lately, fetched only while the section is open
  if (state.kind === "triggers") detail.appendChild(historyFold(d.name));

  if (d.extraFields && d.extraFields.length) detail.appendChild(extraFields(d.extraFields));
  var note = (d.canEditHere ? "" : t("ui.renderDetail.readOnlyPreviewRendered"));
  if (note) detail.appendChild(el("p", { class: "muted small", text: note }));
  restorePageScroll();
  restoreFocus();
  saveWorkspace();
  settleDetailScroll();
  restoreValidationMarks();
  // A rebuild of a definition that is still drawn (a saved event tick, a conflict reload) is not a reload: the page
  // still holds every unsaved value, and the stored copy was taken before the save made some of it the new baseline.
  // Offering that stale copy would show a recovery banner for text nobody lost, so only the stored copy is refreshed
  // (debounced, so panels that restore carried text asynchronously are included) unless an offer is already pending.
  if (stillDrawn && state.recoveryReady && !state.recoveryOffer) scheduleRecoveryCapture();
  else ensureRecoveryOffer();
  if (!hasEditableActions) releaseDetailHeight();
  // Entrance animation only when a definition was just opened, never on in-place redraws after an edit.
  if (state.animateDetail) {
    state.animateDetail = false;
    detail.classList.remove("enter");
    void detail.offsetWidth;
    detail.classList.add("enter");
    setTimeout(function () { detail.classList.remove("enter"); }, 500);
  }
}

function displayEnabledValidation(validation) {
  var host = document.getElementById("enabled-validation");
  if (!host) return;
  host.textContent = "";
  host.className = "validation";
  if (!validation) return;
  if (validation.ok && !(validation.warnings > 0)) {
    host.textContent = t("ui.displayEnabledValidation.draftValid");
    host.classList.add("ok");
    return;
  }
  host.classList.add(validation.ok ? "warn" : "error");
  (validation.feedback || []).forEach(function (row) {
    host.appendChild(el("div", { class: "mono small", text: "[" + row.level + "] " + feedbackDetail(row) }));
  });
  if (!(validation.feedback || []).length) host.textContent = (validation.ok ? t("ui.displayEnabledValidation.draftValidWarnings") : t("ui.displayEnabledValidation.draftHasErrors"));
}

function setDefinitionEnabled(enabled) {
  if (!state.detail || state.busy) return;
  var name = state.detail.name;
  var kind = state.kind;
  var key = definitionKey(kind, name);
  state.busy = true;
  setBusy(true);
  api("/api/" + kind + "/" + encodeURIComponent(name) + "/enabled", { method: "POST", body: { enabled: enabled } })
    .then(function (resp) {
      // The endpoint applies this one-field operation immediately using backup/validation/reload/rollback.
      // It does not create or mutate a detached draft.
      delete state.enabledOverrides[key];
      // Re-fetch the detail from the live catalog after the successful server-side reload.
      loadList();
      refreshDetail();
      var message = serverMessage(resp, t(resp.enabled ? "ui.toggle.enabled" : "ui.toggle.disabled", { name: name }));
      if (resp.backup) message += t("ui.setDefinitionEnabled.backup", { backup: resp.backup });
      if (resp.warning) message += " " + diagText(resp.warningText, resp.warning);
      toast(message, resp.warning ? "error" : (resp.changed ? "success" : "info"));
    })
    .catch(function (error) {
      // A pending draft against the same YAML source is deliberately protected from becoming stale.
      fail(error);
    })
    .then(function () { state.busy = false; setBusy(false); });
}

// M13F F4.2 / F4.3: the console_command step list and the one-level subcommand builder. Both read and write through
// /steps and /subcommands, which go through the shared core operations, and re-render from the server's response.
// Steps are a mapping on disk: the keys shown are the stored keys and are never renamed by an edit or a move.
var nestedState = { stepEdit: null, subEdit: null };

function loadNested(which) {
  if (!state.detail) return;
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  apiOrPrefetched("/api/" + kind + "/" + encodeURIComponent(name) + "/" + which)
    .then(function (body) {
      if (detailSeq !== state.detailSeq || state.selected !== name) return;
      renderNested(which, body[which], name);
    })
    .catch(function (error) {
      if (detailSeq !== state.detailSeq) return;
      var host = document.getElementById("nested-" + which);
      if (host) { host.textContent = ""; host.appendChild(el("p", { class: "muted small", text: t("ui.loadNested.couldNotLoad", { which: which }) })); }
      handle(error);
    });
}

// ───────── Flow: where a run starts, what it passes, what it does and what follows ─────────
// A read-only map of the open definition, drawn from the same data the editors use (field specs, values, action slots,
// the action list), never from lists of ids kept in this file. A trigger or command reads as a path instead of a stack
// of inputs, and every step jumps to the editor that owns it. It redraws with each render, so it cannot drift.
function flowStore() {
  var key = state.kind + ":" + (state.detail ? state.detail.name : "");
  if (!state.flow || state.flow.key !== key) state.flow = { key: key, actions: Object.create(null), steps: null, subs: null };
  return state.flow;
}

// Opens the fold around a target, scrolls it to the middle of the view and flashes it once. A slot key first switches
// the action list tab, so a branch step lands on the list it describes.
function flowJump(selector, slotKey) {
  if (slotKey) {
    var tab = document.getElementById("action-slot-tab-" + slotKey);
    if (tab && !tab.classList.contains("active")) tab.click();
  }
  var target = document.querySelector(selector);
  if (!target) return;
  var fold = target.closest ? target.closest("details") : null;
  if (target.tagName === "DETAILS") target.open = true;
  else if (fold) fold.open = true;
  var holder = target.closest ? target.closest(".stage") : null;
  if (holder && holder.classList.contains("is-collapsed")) stageSetOpen(holder, true);
  target.scrollIntoView({ behavior: scrollBehavior(), block: "center" });
  target.classList.remove("flow-flash");
  void target.offsetWidth;
  target.classList.add("flow-flash");
  setTimeout(function () { target.classList.remove("flow-flash"); }, 1400);
}

function flowCount(n, one, many) { return n + " " + (n === 1 ? one : many); }

function flowShort(text, max) {
  var value = String(text === undefined || text === null ? "" : text).replace(/\s+/g, " ").trim();
  return value.length > max ? value.slice(0, max - 1) + "…" : value;
}

// A stage is one part of the path: an icon on the rail, a header that says in one line what this part is set to (kept
// live by renderFlow), and a body that holds the editor for it. Stages are joined by one rail, so the page reads as a single
// path from where a run starts to what follows it, not as separate boxes. A header folds its body; the choice is remembered.
var STAGE_KINDS = {
  started: { icon: "link", kicker: "ui.flow.kicker.started" },
  when: { icon: "bolt", kicker: "ui.flow.kicker.when" },
  command: { icon: "user", kicker: "ui.flow.kicker.command" },
  run: { icon: "play", kicker: "ui.flow.kicker.run" },
  after: { icon: "flag", kicker: "ui.flow.kicker.after" },
  subs: { icon: "branch", kicker: "ui.flow.kicker.subs" }
};

// The parts of a stage by position (icon, then a card of header, extras and body), so no selector engine is needed.
function stageParts(root) {
  var card = root && root.children[1];
  var head = card && card.children[0];
  return {
    icon: root && root.children[0], head: head, extras: card && card.children[1], body: card && card.children[2],
    title: head && head.children[1], detail: head && head.children[2]
  };
}

function stageIsOpen(key, fallback) {
  var saved = state.openFolds && ("stage-" + key) in state.openFolds ? state.openFolds["stage-" + key] : undefined;
  return saved === undefined ? fallback : !!saved;
}

function stageSetOpen(root, open) {
  if (!root) return;
  var parts = stageParts(root);
  root.classList.toggle("is-collapsed", !open);
  if (parts.body) parts.body.hidden = !open;
  if (parts.head) parts.head.setAttribute("aria-expanded", String(!!open));
  state.openFolds = state.openFolds || Object.create(null);
  state.openFolds["stage-" + root.getAttribute("data-stage")] = !!open;
}

// options.open: whether the body starts open (a remembered choice wins); options.noBody: a header that only jumps.
function stageEl(key, options) {
  options = options || {};
  var kind = STAGE_KINDS[key];
  var icon = el("span", { class: "flow-icon", "aria-hidden": "true" });
  icon.setAttribute("data-icon", kind.icon);
  var head = el("button", { type: "button", class: "stage-head", "aria-controls": "stage-body-" + key }, [
    el("span", { class: "stage-kicker", text: t(kind.kicker) }),
    el("span", { class: "stage-title", text: options.title || "" }),
    el("span", { class: "stage-detail", text: "" }),
    options.noBody ? null : el("span", { class: "stage-chevron", "aria-hidden": "true" })
  ]);
  var body = el("div", { class: "stage-body", id: "stage-body-" + key });
  var card = el("div", { class: "stage-card" }, [head, el("div", { class: "stage-extras" }), body]);
  var root = el("section", { class: "stage stage-" + key + (options.noBody ? " is-static" : ""), id: options.id || null, "data-stage": key }, [icon, card]);
  if (options.noBody) {
    body.hidden = true;
    head.removeAttribute("aria-controls");
    if (options.jump) head.addEventListener("click", function () { flowJump(options.jump); });
  } else {
    stageSetOpen(root, stageIsOpen(key, options.open !== false));
    head.addEventListener("click", function () { stageSetOpen(root, body.hidden); });
  }
  return { root: root, body: body, head: head };
}

// Writes what a stage is currently set to into its header: a title, one line of detail, a state and optional extras.
function stageFill(root, info) {
  if (!root || !info) return;
  var parts = stageParts(root);
  var title = parts.title, detail = parts.detail, extras = parts.extras, icon = parts.icon;
  if (title) title.textContent = info.title || "";
  if (detail) detail.textContent = info.detail || "";
  root.classList.remove("is-set", "is-unset", "is-warn");
  if (info.state) root.classList.add("is-" + info.state);
  if (icon) {
    if (info.event) icon.setAttribute("data-event", info.event); else icon.removeAttribute("data-event");
  }
  if (extras) {
    extras.textContent = "";
    if (info.extras) extras.appendChild(info.extras);
  }
}

// The ordered actions of a list as small numbered chips joined by arrows; more than six fold into a "+n more" chip.
function flowActionChips(items, slotKey) {
  var list = el("ol", { class: "flow-chips", "aria-label": t("ui.flowActionChips.actionsOrder") });
  var shown = items.slice(0, 6);
  shown.forEach(function (item, i) {
    var index = typeof item.index === "number" ? item.index : i;
    var chip = el("button", {
      type: "button", class: "flow-chip effect-" + cls(item.effect || "other"),
      title: (item.type || "action") + (item.summary ? ": " + item.summary : "")
    }, [
      el("span", { class: "flow-chip-n", "aria-hidden": "true", text: String(index + 1) }),
      el("span", { class: "flow-chip-icon", "aria-hidden": "true" }),
      el("span", { class: "flow-chip-text", text: flowShort(item.summary || item.type || "action", 26) })
    ]);
    chip.addEventListener("click", function () { flowJump("#action-block-" + (index + 1), slotKey); });
    list.appendChild(el("li", {}, [chip]));
  });
  if (items.length > shown.length) {
    var more = el("button", { type: "button", class: "flow-chip flow-more", text: t("ui.flowActionChips.more", { shown: (items.length - shown.length) }) });
    more.addEventListener("click", function () { flowJump("#action-editor", slotKey); });
    list.appendChild(el("li", {}, [more]));
  }
  return list;
}

// A value the way the settings summary shows it, or null when the field holds nothing worth drawing.
function flowFieldText(spec, value) {
  if (value === undefined || value === null || value === "" || value === false) return null;
  if (Array.isArray(value) && !value.length) return null;
  var label = tx(String(spec.label || spec.key));
  if (spec.kind === "condition-tree") {
    var count = Array.isArray(value) ? value.length : 1;
    return label + ": " + tn("ui.count.rule", count);
  }
  if (value === true) return label;
  if (Array.isArray(value) && value.every(function (part) { return typeof part !== "object"; })) return label + ": " + value.join(", ");
  return label + ": " + triggerConfiguredValue(value);
}

// The editable list of the primary action slot, with the handler lists below it as branches.
function flowRunStep(d, slots) {
  var store = flowStore();
  var primary = slots[0] || { key: "actions", label: t("ui.flowRunStep.actions") };
  var items = store.actions[primary.key];
  var step = {
    role: "run", icon: "play", kicker: t("ui.flowRunStep.thenRuns"), target: "#action-editor", slot: primary.key,
    hint: t("ui.flowRunStep.runsTopBottomOne")
  };
  if (!items) {
    step.title = t("ui.flowRunStep.loadingActions");
  } else if (!items.length) {
    step.title = t("ui.flowRunStep.noActionsYet");
    step.detail = t("ui.flowRunStep.nothingHappensWhenRuns");
    step.state = "warn";
  } else {
    step.title = t("ui.flow.inOrder", { count: tn("ui.count.action", items.length) });
    step.extras = flowActionChips(items, primary.key);
  }
  var branches = slots.slice(1);
  if (branches.length) {
    var list = el("ul", { class: "flow-branches" });
    branches.forEach(function (slot) {
      var own = store.actions[slot.key];
      var count = own ? own.length : (Array.isArray(triggerFieldValue(d.trigger, slot.key)) ? triggerFieldValue(d.trigger, slot.key).length : 0);
      var help = tx(String(slot.help || "")).replace(/^optional:\s*/i, "");
      var button = el("button", {
        type: "button", class: "flow-branch" + (count ? " is-set" : ""), title: help,
        "aria-label": t(help ? "ui.flow.branchAriaHelp" : "ui.flow.branchAria", { label: tx(slot.label), count: count ? tn("ui.count.action", count) : t("ui.flow.noneLower"), help: help })
      }, [
        el("span", { class: "flow-branch-icon", "aria-hidden": "true" }),
        el("span", { class: "flow-branch-label", text: tx(slot.label) }),
        el("span", { class: "flow-branch-count", text: (count ? tn("ui.count.action", count) : t("ui.flowRunStep.none")) }),
        help ? el("span", { class: "flow-branch-help", text: help.charAt(0).toUpperCase() + help.slice(1) }) : null
      ]);
      button.addEventListener("click", function () { flowJump("#action-editor", slot.key); });
      list.appendChild(el("li", {}, [button]));
    });
    step.extras = step.extras ? el("div", {}, [step.extras, list]) : list;
  }
  return step;
}

// What each stage of a trigger says about itself, read from the same data its editors use.
function flowTriggerStages(d) {
  var t = d.trigger;
  if (!t) return {};
  var events = (t.events || []).slice();
  var info = t.eventInfo || {};
  var contexts = t.eventContexts || {};
  var context = triggerExecutionContext(events, t.scope || "", contexts);
  var capabilities = t.eventCapabilities || {};
  var specs = (Array.isArray(t.fieldSpecs) ? t.fieldSpecs : []).filter(function (spec) {
    return spec && spec.key && triggerRuleApplies(spec.when, events, context, capabilities);
  });

  var groups = [];
  var byName = Object.create(null);
  specs.forEach(function (spec) {
    var title = String(spec.group || i18nT("ui.trigger.settings"));
    if (!byName[title]) { byName[title] = { title: title, placement: spec.placement, parts: [], values: [] }; groups.push(byName[title]); }
    var value = triggerFieldValue(t, String(spec.key));
    var text = flowFieldText(spec, value);
    if (text) { byName[title].parts.push(text); byName[title].values.push(value); }
  });

  var out = {};
  var graph = state.chainGraph && state.chainGraph.name === d.name ? state.chainGraph : null;
  var callers = graph ? (graph.incoming[d.name] || []) : [];
  if (callers.length) {
    var callerNames = [];
    callers.forEach(function (entry) { if (callerNames.indexOf(entry.from) < 0) callerNames.push(entry.from); });
    var callerLinks = el("ul", { class: "flow-links", "aria-label": i18nT("ui.flowTriggerStages.triggersStartOne") });
    callers.forEach(function (entry) {
      var link = el("button", {
        type: "button", class: "flow-chip flow-link", title: i18nT("ui.flowTriggerStages.open", { from: entry.from }),
        text: entry.from + " · " + (entry.ref.relation === "then" ? "then" : i18nT("ui.flow.actionN", { index: entry.ref.actionIndex }))
      });
      link.addEventListener("click", function () { navigateToDefinition("triggers", entry.from); });
      callerLinks.appendChild(el("li", {}, [link]));
    });
    out.started = {
      title: callerNames.length === 1 ? callerNames[0] : tn("ui.count.trigger", callerNames.length),
      detail: i18nT("ui.flowTriggerStages.startsOneSeeWhere"), state: "set", extras: callerLinks
    };
  }

  var labels = events.map(function (event) { return tx((info[event] && info[event].label) || event); });
  var timing = [];
  var checks = [];
  groups.forEach(function (group) {
    if (group.placement === "event") timing = timing.concat(group.parts);
    else if (group.placement !== "after-actions" && group.parts.length) checks = checks.concat(group.parts);
  });
  out.when = {
    title: (labels.length ? (labels.length > 2 ? labels[0] + " +" + (labels.length - 1) + " more" : labels.join(" or ")) : i18nT("ui.flowTriggerStages.noEventPickedYet")),
    detail: [context === "proxy" ? i18nT("ui.flow.oncePerProxy") : i18nT("ui.flow.perPlayer")]
      .concat(timing).concat([checks.length ? i18nT("ui.flow.onlyIf", { checks: checks.join(i18nT("ui.flow.and")) }) : i18nT("ui.flow.noLimits")]).join(" · "),
    state: labels.length ? "set" : "warn"
  };

  out.run = flowRunStep(d, Array.isArray(t.actionSlots) ? t.actionSlots : []);

  groups.forEach(function (group) {
    if (group.placement !== "after-actions") return;
    var names = [];
    group.values.forEach(function (value) {
      (Array.isArray(value) ? value : [value]).forEach(function (name) { if (typeof name === "string" && name) names.push(name); });
    });
    var extras = null;
    if (names.length) {
      extras = el("ul", { class: "flow-links", "aria-label": tx(group.title) });
      names.forEach(function (name) {
        var link = el("button", { type: "button", class: "flow-chip flow-link", title: i18nT("ui.flowTriggerStages.open2", { name: name }), text: name });
        link.addEventListener("click", function () { navigateToDefinition(state.kind, name); });
        extras.appendChild(el("li", {}, [link]));
      });
    }
    out.after = {
      title: names.length ? i18nT("ui.flow.starts", { count: tn("ui.count.more_trigger", names.length) }) : i18nT("ui.flow.nothingFollows"),
      detail: (names.length ? "" : i18nT("ui.flowTriggerStages.runEndsAfterActions")),
      state: names.length ? "set" : "unset", extras: extras
    };
  });
  if (!out.after) out.after = { title: i18nT("ui.flowTriggerStages.nothingFollows"), detail: i18nT("ui.flowTriggerStages.runEndsAfterActions"), state: "unset" };
  return out;
}

function flowCommandStages(d) {
  if (!d.form) return {};
  var store = flowStore();
  var fieldValue = function (key) {
    // The form's own value first (it is the draft), then the read-only field list.
    var own = ((d.form && d.form.fields) || []).filter(function (spec) { return spec && spec.key === key && spec.value !== undefined && spec.value !== null && String(spec.value) !== ""; })[0];
    if (own) return String(own.value);
    var found = (Array.isArray(d.fields) ? d.fields : []).filter(function (field) { return field && field.key === key; })[0];
    return found && found.value !== undefined && found.value !== null && String(found.value) !== "" ? String(found.value) : "";
  };
  var invoked = fieldValue("command") || d.name;
  var out = {};
  var hasList = commandHas(d, "action_list");
  var hasSteps = commandHas(d, "step_list");
  var own = [];
  if (!hasList) {
    own = ((d.form && d.form.fields) || []).map(function (spec) {
      var value = spec && spec.key !== undefined ? fieldValue(String(spec.key)) : "";
      return value ? String(spec.label || spec.key) + ": " + flowShort(value, 40) : "";
    }).filter(Boolean).slice(0, 2);
  }
  out.command = {
    title: t("ui.flowCommandStages.playersType", { invoked: invoked.replace(/^\/+/, "") }),
    detail: [d.type ? "type " + d.type : ""].concat(own).filter(Boolean).join(" · "), state: "set"
  };

  if (hasList) {
    out.run = flowRunStep(d, [{ key: "actions", label: t("ui.flowRunStep.actions") }]);
  } else if (hasSteps) {
    var list = store.steps;
    var step = {};
    if (!list) {
      step.title = t("ui.renderDetail.loadingSteps");
    } else if (!list.length) {
      step.title = t("ui.flowCommandStages.noStepsYet");
      step.detail = t("ui.flowCommandStages.nothingHappensWhenRuns");
      step.state = "warn";
    } else {
      step.title = t("ui.flow.inOrder", { count: tn("ui.count.step", list.length) });
      var chips = el("ol", { class: "flow-chips", "aria-label": t("ui.flowCommandStages.stepsOrder") });
      list.slice(0, 6).forEach(function (item, i) {
        var chip = el("button", { type: "button", class: "flow-chip effect-command", title: item.label }, [
          el("span", { class: "flow-chip-n", "aria-hidden": "true", text: String(i + 1) }),
          el("span", { class: "flow-chip-icon", "aria-hidden": "true" }),
          el("span", { class: "flow-chip-text", text: flowShort(item.label, 26) })
        ]);
        chip.addEventListener("click", function () { flowJump("#nested-steps"); });
        chips.appendChild(el("li", {}, [chip]));
      });
      if (list.length > 6) chips.appendChild(el("li", {}, [el("span", { class: "flow-chip flow-more", text: t("ui.flowCommandStages.more", { list: (list.length - 6) }) })]));
      step.extras = chips;
      step.state = "set";
    }
    out.run = step;
  }

  if (d.canEditHere) {
    var subs = store.subs;
    var count = subs ? subs.length : 0;
    out.subs = {
      title: (subs ? (count ? tn("ui.count.subcommand", count) : t("ui.flow.none")) : t("ui.flowCommandStages.loading")),
      detail: (count ? subs.slice(0, 4).join(" · ") + (count > 4 ? " …" : "") : t("ui.flowCommandStages.playersUseCommandOwn")),
      state: count ? "set" : "unset"
    };
  }
  return out;
}

function stageFind(rail, key) {
  for (var i = 0; i < rail.children.length; i++) if (rail.children[i].getAttribute("data-stage") === key) return rail.children[i];
  return null;
}

// Keeps every header in step with the draft. The "started by" stage only exists while another trigger starts this one.
function renderFlow() {
  var rail = document.getElementById("stages");
  if (!rail || !state.detail) return;
  var d = state.detail;
  var infos = state.kind === "triggers" ? flowTriggerStages(d) : flowCommandStages(d);
  if (state.kind === "triggers") {
    var started = stageFind(rail, "started");
    if (infos.started && !started) {
      var made = stageEl("started", { noBody: true, jump: "#chain-map-host", id: "stage-started" });
      rail.insertBefore(made.root, rail.firstChild);
    } else if (!infos.started && started) {
      rail.removeChild(started);
    }
  }
  Object.keys(infos).forEach(function (key) {
    stageFill(stageFind(rail, key), infos[key]);
  });
  rail.classList.toggle("is-off", !d.enabled);
}

// ───────── Chain map: who starts this trigger, and what it starts ─────────
// The configured links between triggers (then, and run_trigger at an action step) drawn left to right: the triggers that
// start the open one on its left, the open one highlighted in the middle, what it starts on its right. It is built from
// the detail of every trigger (the same draft-aware route the editor uses), so it needs no server route of its own, and
// it never runs anything: it follows declared links only.
// Edits to the open trigger are read live from its own detail, so only a draft on some other definition (or an apply or
// discard) makes the other triggers' links worth fetching again.
function chainCacheKey(name) {
  var draft = state.draft;
  if (!draft) return "none";
  return draft.kind === "trigger" && String(draft.name).toLowerCase() === String(name).toLowerCase() ? "own" : [draft.kind, draft.name, draft.revision].join("|");
}

// One trigger as the map needs it: its events, whether it is enabled, and the triggers it names.
function chainNodeOf(detail) {
  return {
    name: detail.name, file: str(detail.file, ""), enabled: !!detail.enabled,
    events: triggerEventInfo(detail).known ? triggerEventInfo(detail).values : [],
    out: linkedDefinitionRefs(detail, "triggers").filter(function (ref) { return ref.kind === "triggers" && ref.name; })
  };
}

function loadChainNodes(current) {
  return api("/api/triggers").then(function (first) { return fetchAllDefinitionPages("/api/triggers", first); }).then(function (all) {
    var names = (all.items || []).map(function (item) { return item.name; }).filter(function (name) { return name && name !== current.name; });
    var nodes = Object.create(null);
    nodes[current.name] = chainNodeOf(current);
    var next = 0;
    function worker() {
      if (next >= names.length) return Promise.resolve();
      var name = names[next++];
      return api("/api/triggers/" + encodeURIComponent(name)).then(function (detail) {
        if (detail && detail.name) nodes[detail.name] = chainNodeOf(detail);
      }, function () { /* a trigger that cannot be read is simply left off the map */ }).then(worker);
    }
    var pool = [];
    for (var i = 0; i < Math.min(6, names.length); i++) pool.push(worker());
    return Promise.all(pool).then(function () { return nodes; });
  });
}

// Levels count steps away from the open trigger: negative upstream (who starts it), positive downstream (what it starts).
function chainGraphFor(name, nodes) {
  var incoming = Object.create(null);
  Object.keys(nodes).forEach(function (from) {
    nodes[from].out.forEach(function (ref) {
      if (!nodes[ref.name]) return;
      (incoming[ref.name] = incoming[ref.name] || []).push({ from: from, ref: ref });
    });
  });
  var level = Object.create(null);
  level[name] = 0;
  var count = 1, truncated = false;
  function walk(step, limit, neighbours) {
    var frontier = [name];
    for (var depth = 1; depth <= limit && frontier.length; depth++) {
      var following = [];
      frontier.forEach(function (current) {
        neighbours(current).forEach(function (other) {
          if (other in level) return;
          if (count >= 30) { truncated = true; return; }
          level[other] = step * depth;
          count++;
          following.push(other);
        });
      });
      frontier = following;
    }
  }
  walk(1, 5, function (current) { return nodes[current].out.map(function (ref) { return ref.name; }).filter(function (other) { return !!nodes[other]; }); });
  walk(-1, 4, function (current) { return (incoming[current] || []).map(function (entry) { return entry.from; }); });

  var edges = [];
  var seen = Object.create(null);
  Object.keys(level).forEach(function (from) {
    nodes[from].out.forEach(function (ref) {
      if (!(ref.name in level)) return;
      var id = from + ">" + ref.name + ":" + ref.relation + ":" + (ref.actionIndex === null ? "" : ref.actionIndex);
      if (seen[id]) return;
      seen[id] = true;
      edges.push({ from: from, to: ref.name, relation: ref.relation, actionIndex: ref.actionIndex });
    });
  });
  return { name: name, nodes: nodes, level: level, edges: edges, truncated: truncated, incoming: incoming };
}

// Why a link would not carry a run: the runtime starts a target only when it is enabled and listens to chain.
function chainBlockReason(node) {
  if (!node.enabled) return t("ui.chainBlockReason.disabled");
  if (node.events.indexOf("chain") < 0) return t("ui.chainBlockReason.notSetStartFrom");
  return "";
}

function chainEdgeLabel(edge) {
  return edge.relation === "then" ? "then" : t("ui.flow.actionN", { index: edge.actionIndex });
}

function drawChainMap(host, name, nodes) {
  var graph = chainGraphFor(name, nodes);
  state.chainGraph = graph;
  host.textContent = "";
  renderFlow();
  var section = el("section", { class: "chain-map", "aria-label": t("ui.drawChainMap.chainMap") });
  section.appendChild(el("h3", { text: t("ui.drawChainMap.chainMap") }));
  var linked = graph.edges.length > 0;
  section.appendChild(el("p", { class: "muted small chain-lead", text: (linked ? t("ui.drawChainMap.readLeftRightTriggers") : t("ui.drawChainMap.triggerNotLinkedAny")) }));
  if (!linked) { host.appendChild(section); return; }

  var levels = Object.keys(graph.level).map(function (n) { return graph.level[n]; });
  var minLevel = Math.min.apply(null, levels), maxLevel = Math.max.apply(null, levels);
  var W = 196, H = 54, GX = 112, GY = 16, PAD = 28;
  var columns = [];
  for (var lv = minLevel; lv <= maxLevel; lv++) {
    columns.push(Object.keys(graph.level).filter(function (n) { return graph.level[n] === lv; }).sort());
  }
  var tallest = Math.max.apply(null, columns.map(function (c) { return c.length; }));
  var bodyH = tallest * H + (tallest - 1) * GY;
  var hasBack = graph.edges.some(function (e) { return graph.level[e.to] <= graph.level[e.from]; });
  var height = PAD * 2 + bodyH + (hasBack ? 46 : 0);
  var width = PAD * 2 + columns.length * W + (columns.length - 1) * GX;
  var pos = Object.create(null);
  columns.forEach(function (column, ci) {
    var colH = column.length * H + (column.length - 1) * GY;
    column.forEach(function (n, ri) {
      pos[n] = { x: PAD + ci * (W + GX), y: PAD + (bodyH - colH) / 2 + ri * (H + GY) };
    });
  });

  var scroll = el("div", { class: "chain-scroll" });
  // Sizes and positions go through the style object: the page's Content-Security-Policy (style-src 'self') refuses a
  // style attribute, but allows setting properties one by one.
  function place(node, box) {
    Object.keys(box).forEach(function (side) { node.style[side] = box[side] + "px"; });
    return node;
  }
  var canvas = place(el("div", { class: "chain-canvas" }), { width: width, height: height });
  var NS = "http://www.w3.org/2000/svg";
  var svg = document.createElementNS(NS, "svg");
  svg.setAttribute("class", "chain-edges");
  svg.setAttribute("width", String(width));
  svg.setAttribute("height", String(height));
  svg.setAttribute("aria-hidden", "true");
  var defs = document.createElementNS(NS, "defs");
  // M21: the colours are the theme's (CSS variables in a style, since SVG attributes cannot read var())
  [["plain", "var(--chain-plain)"], ["live", "var(--accent)"], ["warn", "var(--warn)"]].forEach(function (kind) {
    var marker = document.createElementNS(NS, "marker");
    marker.setAttribute("id", "chain-arrow-" + kind[0]);
    marker.setAttribute("viewBox", "0 0 10 10");
    marker.setAttribute("refX", "9"); marker.setAttribute("refY", "5");
    marker.setAttribute("markerUnits", "userSpaceOnUse");
    marker.setAttribute("markerWidth", "10"); marker.setAttribute("markerHeight", "10");
    marker.setAttribute("orient", "auto-start-reverse");
    var tip = document.createElementNS(NS, "path");
    tip.setAttribute("d", "M0 0 L10 5 L0 10 z");
    tip.style.fill = kind[1];
    marker.appendChild(tip);
    defs.appendChild(marker);
  });
  svg.appendChild(defs);
  canvas.appendChild(svg);

  var labels = [];
  var summary = el("ul", { class: "visually-hidden", "aria-label": t("ui.drawChainMap.linksBetweenTriggers") });
  graph.edges.forEach(function (edge) {
    var a = pos[edge.from], b = pos[edge.to];
    var back = graph.level[edge.to] <= graph.level[edge.from];
    var d, mx, my;
    if (back) {
      // A link that returns to an earlier column loops underneath, from the bottom of one card to the bottom of the other.
      var sx = a.x + W / 2, sy = a.y + H, tx = b.x + W / 2, ty = b.y + H;
      var low = PAD + bodyH + 34;
      d = "M" + sx + " " + sy + " C" + sx + " " + low + " " + tx + " " + low + " " + tx + " " + ty;
      mx = (sx + tx) / 2; my = sy + (low - sy) * 0.75;
    } else {
      var x1 = a.x + W, y1 = a.y + H / 2, x2 = b.x, y2 = b.y + H / 2;
      d = "M" + x1 + " " + y1 + " C" + (x1 + GX / 2) + " " + y1 + " " + (x2 - GX / 2) + " " + y2 + " " + x2 + " " + y2;
      // The label sits halfway along the link, well clear of the arrowhead at the target end.
      mx = (x1 + x2) / 2; my = (y1 + y2) / 2;
    }
    var reason = chainBlockReason(nodes[edge.to]);
    var touches = edge.from === name || edge.to === name;
    var kind = reason ? "warn" : (touches ? "live" : "plain");
    var path = document.createElementNS(NS, "path");
    path.setAttribute("d", d);
    path.setAttribute("fill", "none");
    path.style.stroke = { plain: "var(--chain-plain)", live: "var(--accent)", warn: "var(--warn)" }[kind];
    path.setAttribute("stroke-width", touches ? "2" : "1.5");
    if (edge.relation !== "then" || reason) path.setAttribute("stroke-dasharray", "6 4");
    path.setAttribute("marker-end", "url(#chain-arrow-" + kind + ")");
    svg.appendChild(path);
    labels.push(place(el("span", {
      class: "chain-edge-label" + (reason ? " is-warn" : "") + (touches ? " is-live" : ""),
      title: (edge.relation === "then" ? t("ui.chain.startsAfter", { from: edge.from }) : t("ui.chain.startsAt", { index: edge.actionIndex, from: edge.from })) + (reason ? " " + t("ui.chain.willNotRun", { to: edge.to, reason: reason }) : ""),
      text: chainEdgeLabel(edge)
    }), { left: mx, top: my }));
    summary.appendChild(el("li", { text: reason
      ? t("ui.chain.linkBlocked", { from: edge.from, to: edge.to, link: chainEdgeLabel(edge), reason: reason })
      : t("ui.chain.link", { from: edge.from, to: edge.to, link: chainEdgeLabel(edge) }) }));
  });

  Object.keys(pos).forEach(function (n) {
    var node = nodes[n];
    var current = n === name;
    var isRoot = graph.level[n] === minLevel && !current && !(graph.incoming[n] || []).length;
    var blocked = !current ? chainBlockReason(node) : "";
    var started = (graph.incoming[n] || []).length > 0;
    var button = el("button", {
      type: "button", class: "chain-node" + (current ? " is-current" : "") + (node.enabled ? "" : " is-off"),
      title: node.file || n,
      "aria-label": t(current ? "ui.chain.nodeCurrent" : "ui.chain.node", { name: n, state: node.enabled ? t("ui.state.enabled") : t("ui.state.disabled") })
        + (node.events.length ? t("ui.chain.startsOn", { events: node.events.join(", ") }) : "") + (current ? "" : t("ui.chain.openIt")),
      "aria-current": current ? "true" : null
    }, [
      el("span", { class: "chain-node-name", text: n }),
      el("span", { class: "chain-node-meta" }, [
        el("span", { class: "chain-dot " + (node.enabled ? "ok" : "off"), "aria-hidden": "true" }),
        el("span", { text: (node.events.length ? node.events.join(" · ") : t("ui.drawChainMap.noEvent")) })
      ]),
      current ? el("span", { class: "chain-tag", text: t("ui.drawChainMap.trigger") })
        : (blocked && started ? el("span", { class: "chain-tag is-warn", title: t("ui.drawChainMap.linkIntoTriggerWill", { blocked: blocked }), text: t("ui.drawChainMap.wonTRun") })
        : (isRoot ? el("span", { class: "chain-tag is-root", text: t("ui.drawChainMap.startsChain") }) : null))
    ]);
    place(button, { left: pos[n].x, top: pos[n].y, width: W, height: H });
    if (!current) button.addEventListener("click", function () { navigateToDefinition("triggers", n); });
    canvas.appendChild(button);
  });
  labels.forEach(function (label) { canvas.appendChild(label); });
  scroll.appendChild(canvas);
  section.appendChild(scroll);
  section.appendChild(summary);
  section.appendChild(el("p", { class: "muted small chain-legend" }, [
    t("ui.chain.legend.solid"), el("strong", { text: t("ui.drawChainMap.then") }), t("ui.chain.legend.solidAfter"), el("strong", { text: t("ui.drawChainMap.actionN") }),
    t("ui.chain.legend.dashedAfter")
  ]));
  if (graph.truncated) section.appendChild(el("p", { class: "muted small", text: t("ui.drawChainMap.onlyClosestTriggersShown") }));
  host.appendChild(section);
  // Keep the open trigger in view when the map is wider than the page.
  var focus = canvas.querySelector(".is-current");
  if (focus && scroll.scrollWidth > scroll.clientWidth) scroll.scrollLeft = Math.max(0, pos[name].x - (scroll.clientWidth - W) / 2);
}

function renderChainMap() {
  var host = document.getElementById("chain-map-host");
  if (!host || state.kind !== "triggers" || !state.detail) return;
  var detail = state.detail;
  var sequence = state.detailSeq;
  var key = chainCacheKey(detail.name);
  var cache = state.chainCache;
  if (cache) {
    // Draw what is known at once (the open trigger is always fresh), then refresh the others only when they may have changed.
    cache.nodes[detail.name] = chainNodeOf(detail);
    drawChainMap(host, detail.name, cache.nodes);
    if (cache.key === key) return;
  } else {
    host.appendChild(el("p", { class: "muted small chain-loading", text: t("ui.renderChainMap.mappingHowTriggersConnect") }));
  }
  if (state.chainLoading === key) return;
  state.chainLoading = key;
  loadChainNodes(detail).then(function (nodes) {
    state.chainLoading = null;
    state.chainCache = { key: key, nodes: nodes };
    if (sequence !== state.detailSeq || !host.isConnected) return;
    drawChainMap(host, detail.name, nodes);
  }).catch(function () {
    state.chainLoading = null;
    if (sequence !== state.detailSeq || !host.isConnected) return;
    if (!state.chainCache) host.textContent = "";
  });
}

// An "Add …" form folded behind one button. Its open state survives redraws, and it opens by itself when it holds
// text the user typed but has not saved.
function addFold(id, label, form) {
  var fold = el("details", { id: id, class: "add-fold" }, [el("summary", { class: "add-fold-summary", text: "+ " + label }), form]);
  if (state.openFolds && state.openFolds[id]) fold.open = true;
  fold.addEventListener("toggle", function () {
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds[id] = fold.open;
  });
  return fold;
}

// Settings save to the draft as soon as a value is committed (Enter, leaving the field, a click), so the page needs no
// Save button per field. A redraw after the save must not steal the caret from the field the user moved on to.
function rememberFocus() {
  var active = document.activeElement;
  if (!active || !active.id || !document.getElementById("detail") || !document.getElementById("detail").contains(active)) return function () {};
  var id = active.id;
  var start = null, end = null;
  try { start = active.selectionStart; end = active.selectionEnd; } catch (e) { /* not a text control */ }
  return function () {
    var next = document.getElementById(id);
    if (!next || next === document.activeElement || typeof next.focus !== "function") return;
    next.focus({ preventScroll: true });
    try { if (start !== null && typeof next.setSelectionRange === "function") next.setSelectionRange(start, end); } catch (e) { /* ignore */ }
  };
}

function renderNested(which, data, name) {
  var host = document.getElementById("nested-" + which);
  if (!host || !data) return;
  var flowData = flowStore();
  if (which === "steps") {
    flowData.steps = (data.steps || []).map(function (step) { return { label: String((step.fields && step.fields.command) || step.key || "step") }; });
  } else {
    flowData.subs = (data.children || []).map(function (child) { return String(child.name || ""); }).filter(Boolean);
  }
  renderFlow();
  if (which === "subcommands") {
    var fold = document.getElementById("sub-fold");
    var count = (data.children || []).length;
    if (fold && (count || nestedState.subEdit) && fold.classList.contains("is-collapsed")) stageSetOpen(fold, true);
  }
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "nested-" + which);
  host.textContent = "";
  host.appendChild(which === "steps" ? stepEditor(data, name) : subcommandEditor(data, name));
  Array.prototype.forEach.call(host.querySelectorAll("select"), decorateSelect);
  reportRestoredInputs(restoreUnsavedInputs(host, carried));
  consumeCarriedInputs("nested-" + which);
}

function nestedMutate(which, body, onDone) {
  if (!state.detail) { toast(t("ui.nestedMutate.selectDefinitionFirst"), "error"); return; }
  if (state.busy) return;
  state.busy = true;
  setBusy(true);
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  api("/api/" + kind + "/" + encodeURIComponent(name) + "/" + which, { method: "POST", body: body })
    .then(function (resp) {
      state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
      var current = detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name;
      if (current) {
        if (onDone) onDone();
        // A submitted form is committed: its typed text must not come back as "unsaved" after the redraw.
        if (body.op === "add" || body.op === "edit" || body.op === "rename") discardUnsavedInputs(document.getElementById("nested-" + which));
        renderNested(which, resp[which], name);
        showValidation(resp.validation, { definition: name, area: which === "steps" ? "Steps" : "Subcommands", validationHostId: "nested-" + which + "-validation" });
      }
      renderDraftPanel();
      hideReview();
    })
    .catch(function (error) {
      var current = detailSeq === state.detailSeq && state.kind === kind && state.selected === name && state.detail && state.detail.name === name;
      if (current) formError(error, { definition: name, area: which === "steps" ? "Steps" : "Subcommands" });
      else if (error && error.status === 401) fail(error);
    })
    .then(function () { state.busy = false; setBusy(false); });
}

function nestedSelect(id, options, value) {
  var select = el("select", { id: id });
  options.forEach(function (option) { select.appendChild(el("option", { value: option, text: option })); });
  if (value) select.value = value;
  // The shown option is the committed baseline: without it a pristine select reads as an unsaved edit.
  if (select.selectedIndex >= 0) select.options[select.selectedIndex].defaultSelected = true;
  return select;
}

// A labelled control in the editor grid the command form uses, so the nested forms line up with it.
function nestedField(labelText, forId, control) {
  return [el("label", { text: labelText, for: forId }), el("div", { class: "field-control" }, [control])];
}

function stepEditor(data, name) {
  var wrap = el("div", { class: "block-editor" });
  var steps = data.steps || [];
  var maxSteps = Number(data.maxSteps) || 0;
  var stepsFull = maxSteps > 0 && steps.length >= maxSteps;
  if (maxSteps) wrap.appendChild(el("p", { class: "muted small step-count", text: t("ui.stepEditor.count", { count: steps.length, max: maxSteps }) }));
  wrap.appendChild(el("h3", { text: t("ui.stepEditor.steps", { stepsCount: steps.length }) }));
  wrap.appendChild(el("p", { id: "nested-steps-validation", class: "validation" }));
  var list = el("ol", { class: "blocks" });
  steps.forEach(function (step, i) {
    var f = step.fields || {};
    var head = el("div", { class: "block-head" }, [
      el("span", { class: "badge mono step-key", text: step.key, title: t("ui.stepEditor.storedKey") }),
      el("span", { class: "badge", text: (f["executes-on"] || "?") + " / " + (f["runs-on"] || "?") }),
      el("span", { class: "preview mono", text: f.command || "" })
    ]);
    var row = el("li", { id: "step-row-" + step.key, class: "block", tabindex: "-1" }, [head]);
    if (step.foreign && step.foreign.length) row.appendChild(el("p", { class: "muted small", text: t("ui.stepEditor.kept", { foreign: step.foreign.join(", ") }) }));
    if (data.canEdit) {
      head.appendChild(el("div", { class: "block-controls", role: "toolbar", "aria-label": t("ui.stepEditor.stepTools", { key: step.key }) }, [
        iconButton("up", t("ui.stepEditor.moveStepUp", { key: step.key }), i === 0, function () { nestedMutate("steps", { op: "move", key: step.key, delta: -1 }); }),
        iconButton("down", t("ui.stepEditor.moveStepDown", { key: step.key }), i === steps.length - 1, function () { nestedMutate("steps", { op: "move", key: step.key, delta: 1 }); }),
        el("span", { class: "toolbar-sep", "aria-hidden": "true" }),
        iconButton("copy", t("ui.stepEditor.copyStep", { key: step.key }), stepsFull, function () { nestedMutate("steps", { op: "copy", key: step.key }); }),
        iconButton("pencil", t("ui.stepEditor.editStep", { key: step.key }), false, function () { nestedState.stepEdit = step.key; renderNested("steps", data, name); }),
        iconButton("trash", t("ui.stepEditor.removeStep2", { key: step.key }), false, function () {
          showConfirmDialog({
            title: t("ui.stepEditor.removeStep", { key: step.key }),
            message: t("ui.stepEditor.removedFromDraftOnly"),
            confirmLabel: t("ui.stepEditor.remove"), danger: true,
            onConfirm: function () { nestedMutate("steps", { op: "remove", key: step.key }); }
          });
        }, true)
      ]));
    }
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!steps.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.stepEditor.noStepsYet") }));
  if (!data.canEdit) return wrap;

  var editing = steps.filter(function (s) { return s.key === nestedState.stepEdit; })[0] || null;
  if (!editing) nestedState.stepEdit = null;
  var cur = (editing && editing.fields) || {};
  var executes = nestedSelect("step-executes-on", data.executesOn || [], cur["executes-on"] || (data.executesOn || [])[0]);
  var runs = nestedSelect("step-runs-on", data.runsOn || [], cur["runs-on"] || (data.runsOn || [])[0]);
  var command = el("input", { id: "step-command", type: "text", placeholder: t("ui.stepEditor.commandRequired") });
  command.value = cur.command || "";
  command.defaultValue = command.value;
  var form = el("div", { class: "action-form" }, [
    editing ? el("h4", { text: t("ui.stepEditor.editStep", { key: editing.key }) }) : null,
    el("div", { class: "field-inputs" },
      nestedField("executes-on", "step-executes-on", executes)
        .concat(nestedField("runs-on", "step-runs-on", runs))
        .concat(nestedField("command *", "step-command", command)))
  ]);
  var save = el("button", { type: "button", class: "primary", text: (editing ? t("ui.stepEditor.saveStep") : t("ui.stepEditor.addStep")) });
  save.addEventListener("click", function () {
    var fields = { "executes-on": executes.value, "runs-on": runs.value, command: command.value };
    var body = editing ? { op: "edit", key: editing.key, fields: fields } : { op: "add", fields: fields };
    nestedMutate("steps", body, function () { nestedState.stepEdit = null; });
  });
  var actions = el("div", { class: "form-actions" }, [save]);
  if (editing) actions.appendChild(button(t("ui.showFileNameDialog.cancel"), false, function () { nestedState.stepEdit = null; renderNested("steps", data, name); }));
  form.appendChild(actions);
  if (!editing && stepsFull) wrap.appendChild(el("p", { class: "muted", role: "status", text: t("ui.stepEditor.limitReached", { count: steps.length, max: maxSteps }) }));
  else wrap.appendChild(editing ? form : addFold("step-add-fold", t("ui.stepEditor.addStep"), form));
  return wrap;
}

function subcommandEditor(data, name) {
  var wrap = el("div", { class: "block-editor" });
  var children = data.children || [];
  wrap.appendChild(el("h3", { text: t("ui.subcommandEditor.subcommands", { childrenCount: children.length }) }));
  wrap.appendChild(el("p", { id: "nested-subcommands-validation", class: "validation" }));
  if (data.malformed) {
    wrap.appendChild(el("p", { class: "muted", text: t("ui.subcommandEditor.subcommandsFileNotMapping") }));
    return wrap;
  }
  var list = el("ol", { class: "blocks" });
  children.forEach(function (child, i) {
    var head = el("div", { class: "block-head" }, [
      el("span", { class: "badge mono step-key", text: child.name, title: t("ui.subcommandEditor.subcommandName") }),
      el("span", { class: "badge", text: child.type || "?" }),
      el("span", { class: "preview mono", text: (child.fields && child.fields.command) || "" })
    ]);
    var row = el("li", { id: "sub-row-" + child.name, class: "block", tabindex: "-1" }, [head]);
    if (child.inactive && child.inactive.length) {
      row.appendChild(el("p", { class: "muted small", text: t("ui.subcommandEditor.inactiveKeptParserIgnores", { inactive: child.inactive.join(", ") }) }));
    }
    if (child.foreign && child.foreign.length) row.appendChild(el("p", { class: "muted small", text: t("ui.stepEditor.kept", { foreign: child.foreign.join(", ") }) }));
    if (data.canEdit) {
      head.appendChild(el("div", { class: "block-controls", role: "toolbar", "aria-label": t("ui.subcommandEditor.subcommandTools", { name: child.name }) }, [
        iconButton("up", t("ui.subcommandEditor.moveUp", { name: child.name }), i === 0, function () { nestedMutate("subcommands", { op: "move", child: child.name, delta: -1 }); }),
        iconButton("down", t("ui.subcommandEditor.moveDown", { name: child.name }), i === children.length - 1, function () { nestedMutate("subcommands", { op: "move", child: child.name, delta: 1 }); }),
        el("span", { class: "toolbar-sep", "aria-hidden": "true" }),
        iconButton("pencil", t("ui.subcommandEditor.edit", { name: child.name }), false, function () { nestedState.subEdit = child.name; renderNested("subcommands", data, name); }),
        iconButton("trash", t("ui.subcommandEditor.remove", { name: child.name }), false, function () {
          showConfirmDialog({
            title: t("ui.subcommandEditor.removeSubcommand", { name: child.name }),
            message: t("ui.stepEditor.removedFromDraftOnly"),
            confirmLabel: t("ui.stepEditor.remove"), danger: true,
            onConfirm: function () { nestedMutate("subcommands", { op: "remove", child: child.name }); }
          });
        }, true)
      ]));
    }
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!children.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.subcommandEditor.noSubcommands") }));
  if (!data.canEdit) return wrap;

  var editing = children.filter(function (c) { return c.name === nestedState.subEdit; })[0] || null;
  if (!editing) nestedState.subEdit = null;
  var nameInput = el("input", { id: "sub-name", type: "text", placeholder: t("ui.subcommandEditor.nameLettersDigits") });
  nameInput.value = editing ? editing.name : "";
  nameInput.defaultValue = nameInput.value;
  if (editing) nameInput.disabled = true;
  var typeSelect = nestedSelect("sub-type", data.types || [], editing ? editing.type : (data.types || [])[0]);
  var fieldHost = el("div", { id: "sub-fields", class: "field-inputs" });
  function drawFields() {
    fieldHost.textContent = "";
    var specs = (data.schemas && data.schemas[typeSelect.value]) || [];
    specs.forEach(function (spec) {
      if (spec.structured) {
        fieldHost.appendChild(el("p", { class: "muted small", text: t("ui.subcommandEditor.keptAsStoredNot", { key: spec.key }) }));
        return;
      }
      var input = el("input", { id: "sub-field-" + spec.key, type: "text", placeholder: tx(spec.help) || spec.key, title: tx(spec.help) || "" });
      var existing = editing && editing.type === typeSelect.value && editing.fields ? editing.fields[spec.key] : "";
      input.value = existing || "";
      input.defaultValue = input.value;
      nestedField(spec.key + (spec.required ? " *" : ""), "sub-field-" + spec.key, input).forEach(function (node) { fieldHost.appendChild(node); });
    });
  }
  typeSelect.addEventListener("change", drawFields);
  drawFields();
  var form = el("div", { class: "action-form" }, [
    editing ? el("h4", { text: t("ui.subcommandEditor.edit", { name: editing.name }) }) : null,
    el("div", { class: "field-inputs" }, nestedField("name *", "sub-name", nameInput).concat(nestedField("type", "sub-type", typeSelect))),
    fieldHost
  ]);
  if (editing) {
    // Renaming is its own operation: the child keeps its place and every key, only the name changes.
    var renameInput = el("input", { id: "sub-rename", type: "text", placeholder: t("ui.subcommandEditor.newName") });
    renameInput.value = editing.name;
    renameInput.defaultValue = renameInput.value;
    var renameButton = button(t("ui.subcommandEditor.rename"), false, function () {
      nestedMutate("subcommands", { op: "rename", child: editing.name, to: renameInput.value.trim() }, function () { nestedState.subEdit = renameInput.value.trim(); });
    });
    form.appendChild(el("div", { class: "field-inputs" }, nestedField("rename to", "sub-rename", renameInput)));
    form.appendChild(el("div", { class: "form-actions" }, [renameButton]));
  }
  var save = el("button", { type: "button", class: "primary", text: (editing ? t("ui.subcommandEditor.saveSubcommand") : t("ui.subcommandEditor.addSubcommand")) });
  save.addEventListener("click", function () {
    var fields = {};
    Array.prototype.forEach.call(fieldHost.querySelectorAll("input"), function (input) {
      if (input.value !== "") fields[input.id.slice("sub-field-".length)] = input.value;
    });
    var body = editing
      ? { op: "edit", child: editing.name, type: typeSelect.value, fields: fields }
      : { op: "add", child: nameInput.value.trim(), type: typeSelect.value, fields: fields };
    nestedMutate("subcommands", body, function () { nestedState.subEdit = null; });
  });
  var actions = el("div", { class: "form-actions" }, [save]);
  if (editing) actions.appendChild(button(t("ui.showFileNameDialog.cancel"), false, function () { nestedState.subEdit = null; renderNested("subcommands", data, name); }));
  form.appendChild(actions);
  wrap.appendChild(editing ? form : addFold("sub-add-fold", t("ui.subcommandEditor.addSubcommand"), form));
  return wrap;
}

// The M10c block editor: add, copy, remove, reorder and edit action blocks in the detached draft. Buttons post to the
// shared core operations and re-render from the server's response, so the view can never drift from the draft.
// M13F F7: a definition can hold several action lists (Action List Slots): a trigger has actions, on_failure and
// on_error. They share one block editor; the slot decides which list it edits and the server decides what that list
// may contain, so the editor never offers an action the parser would refuse in that list.
function currentActionSlot() {
  var key = state.detail ? state.detail.name : "";
  if (state.actionSlotFor !== state.kind + ":" + key) {
    state.actionSlotFor = state.kind + ":" + key;
    state.actionSlot = "actions";
  }
  // A slot restored from the saved route must still exist on this definition (a trigger has all three, a command none).
  if (state.detail && state.detail.trigger && Array.isArray(state.detail.trigger.actionSlots) && state.actionSlot && !actionSlotInfo(state.actionSlot)) state.actionSlot = "actions";
  return state.actionSlot || "actions";
}

function actionSlotInfo(slotKey) {
  var slots = (state.detail && state.detail.trigger && state.detail.trigger.actionSlots) || [];
  for (var i = 0; i < slots.length; i++) if (slots[i].key === slotKey) return slots[i];
  return null;
}

// One plain sentence under the tabs: when the selected list runs, so the three lists read as a path, not as peers.
function actionSlotHelp(slotKey) {
  var slot = actionSlotInfo(slotKey);
  var help = tx(String((slot && slot.help) || "")).replace(/^optional:\s*/i, "").trim();
  if (!help) return "";
  return t("ui.slot.helpLine", { help: help.charAt(0).toUpperCase() + help.slice(1) });
}

function actionSlotTabs() {
  var slots = (state.detail && state.detail.trigger && state.detail.trigger.actionSlots) || [];
  if (state.kind !== "triggers" || slots.length < 2) return null;
  var active = currentActionSlot();
  var bar = el("div", { id: "action-slot-tabs", class: "slot-tabs", role: "group", "aria-label": t("ui.actionSlotTabs.actionLists") });
  slots.forEach(function (slot) {
    var tab = el("button", {
      id: "action-slot-tab-" + slot.key, type: "button", class: "link slot-tab" + (slot.key === active ? " active" : ""), text: slot.required ? tx(slot.label) : t("ui.common.optionalLabel", { label: tx(slot.label) }),
      title: tx(slot.help) || "", "aria-pressed": String(slot.key === active)
    });
    tab.addEventListener("click", function () {
      if (state.actionSlot === slot.key) return;
      state.actionSlot = slot.key;
      var slotHelp = document.getElementById("action-slot-help");
      if (slotHelp) slotHelp.textContent = actionSlotHelp(slot.key);
      Array.prototype.forEach.call(bar.querySelectorAll("button"), function (other) {
        var on = other === tab;
        other.classList.toggle("active", on);
        other.setAttribute("aria-pressed", String(on));
      });
      loadActions();
    });
    bar.appendChild(tab);
  });
  return bar;
}

function loadActions() {
  if (!state.detail) return;
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  var actionSeq = ++state.actionSeq;
  function isCurrentDetail() {
    return actionSeq === state.actionSeq && detailSeq === state.detailSeq && kind === state.kind
      && state.selected === name && state.detail && state.detail.name === name;
  }
  var slotKey = currentActionSlot();
  apiOrPrefetched("/api/" + kind + "/" + encodeURIComponent(name) + "/actions" + (slotKey === "actions" ? "" : "?slot=" + encodeURIComponent(slotKey)))
    .then(function (body) {
      // A tab or definition can change while this request is in flight. Never render stale actions into the new detail.
      if (!isCurrentDetail()) return;
      var foldSummary = document.querySelector("#preview-fold > summary");
      if (foldSummary) {
        var stepCount = body.actions && body.actions.items ? body.actions.items.length : 0;
        foldSummary.textContent = stepCount ? t("ui.preview.titleSteps", { steps: tn("ui.count.step", stepCount) }) : t("ui.preview.title");
      }
      flowStore().actions[slotKey] = body.actions && body.actions.items ? body.actions.items : [];
      renderFlow();
      var previewHost = document.getElementById("action-preview-content") || document.getElementById("action-preview");
      if (previewHost) {
        previewHost.textContent = "";
        previewHost.appendChild(actionPreviewFromList(body.actions));
      }
      var host = document.getElementById("action-editor");
      if (!host) return;
      host.textContent = "";
      host.appendChild(actionEditor(body.actions, name));
      mountActionForm(null);
      restoreValidationMarks();
      releaseDetailHeight();
    })
    .catch(function (error) {
      if (!isCurrentDetail()) return;
      releaseDetailHeight();
      handle(error);
    });
}

// M10 fix B: the guided form for a non-sequence command. The type choices and the valid fields for the current type
// come from the shared CommandSchema through the detail route; a whole-form edit posts to /form and a single field to
// /field. Both re-render from the server's response, so the view cannot drift from the draft.
function renderCommandForm(form, name, sequenceInvocationOnly) {
  var host = document.getElementById("command-form");
  if (!host) return;
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "command-form");
  host.textContent = "";
  var wrap = el("div", { class: "block-editor" });
  wrap.appendChild(el("h3", { text: (sequenceInvocationOnly ? t("ui.renderCommandForm.invocationFields") : t("ui.renderCommandForm.commandFields")) }));
  if (sequenceInvocationOnly) {
    wrap.appendChild(el("p", { class: "muted small", text: t("ui.renderCommandForm.setCommandPlayersUse") }));
  }
  wrap.appendChild(el("p", { id: sequenceInvocationOnly ? "sequence-command-validation" : "validation", class: "validation" }));

  var select = el("select", { id: "form-type" });
  (form.types || []).forEach(function (type) { select.appendChild(el("option", { value: type, text: type })); });
  if (form.type) select.value = form.type;
  // Type remains available for sequences too. When the type changes, submit only common command fields;
  // stale fields from the previous type may not be valid in the newly selected schema.
  select.addEventListener("change", function () { submitForm(name, true); });
  // The type is not a field: it decides which fields exist below, so it gets its own panel and a heading for the fields.
  var typeRow = el("div", { class: "type-panel" });
  var typeLabel = el("label", { text: t("ui.renderCommandForm.type"), for: "form-type" });
  var typeControl = el("div", { class: "type-control" }, [select]);
  typeRow.appendChild(typeLabel);
  typeRow.appendChild(typeControl);
  typeRow.appendChild(el("p", { class: "type-hint", text: t("ui.renderCommandForm.changingTypeChangesFields") }));
  wrap.appendChild(typeRow);
  decorateSelect(select);
  typeLabel.setAttribute("for", "form-type-control");

  wrap.appendChild(el("h4", { class: "fields-title", text: t("ui.form.fieldsFor", { type: select.value || t("ui.form.thisType") }) }));
  var fieldHost = el("div", { id: "form-fields", class: "field-inputs" });
  orderFieldSpecs(form.fields || []).forEach(function (spec) {
    if (spec.key === "type") return;
    if (sequenceInvocationOnly && (spec.key === "actions" || spec.key === "enabled")) return;
    // M13F F4.2: console_command steps are a mapping edited in the Steps panel, never as text in this form.
    if (spec.key === "to-run") return;
    var input = createFieldControl(spec, {
      id: "field-" + spec.key, type: "text",
      placeholder: tx(spec.help) || (spec.required ? t("ui.field.requiredPlaceholder", { key: spec.key }) : spec.key), title: tx(spec.help) || ""
    }, spec.value || "");
    if (spec.required) {
      input.setAttribute("aria-required", "true");
      input.required = true;
    }
    // Editing one field clears only its stale highlight/toast; other invalid fields remain visibly marked.
    input.addEventListener("input", function () { clearValidationForInput(input); });
    input.addEventListener("keydown", function (e) {
      if (e.key !== "Enter" || e.isComposing) return;
      // A textarea needs Enter for new lines, so it saves on Ctrl/Cmd+Enter; single-line inputs keep plain Enter.
      if (input.tagName === "TEXTAREA" && !(e.ctrlKey || e.metaKey)) return;
      e.preventDefault();
      submitForm(name, false, true);
    });
    fieldHost.appendChild(el("label", {
      text: spec.key + (spec.required ? " *" : ""), for: "field-" + spec.key
    }));
    var control = el("div", { class: "field-control" });
    control.appendChild(input);

    fieldHost.appendChild(control);
  });
  wrap.appendChild(fieldHost);

  // M13F F4.4: the parameter DSL is written in the command text; chips only show what the parser reads from it.
  if (form.parameters && form.parameters.length) {
    var chips = el("div", { class: "param-chips", "aria-label": t("ui.renderCommandForm.parametersReadFromCommand") }, [el("span", { class: "muted small", text: t("ui.renderCommandForm.parameters") })]);
    form.parameters.forEach(function (p) {
      chips.appendChild(el("span", { class: "badge muted mono", text: p.name + ":" + p.type + (p.optional ? "?" : "") }));
    });
    wrap.appendChild(chips);
  }

  // M13F F4.4: known fields the current type does not use. They stay in the file; removing one is explicit.
  if (form.inactiveFields && form.inactiveFields.length && form.canEditHere) {
    var inactive = el("div", { class: "inactive-fields" }, [
      el("h4", { class: "fields-title", text: t("ui.renderCommandForm.inactiveFieldsKeptFile") })
    ]);
    form.inactiveFields.forEach(function (f) {
      inactive.appendChild(el("div", { class: "inactive-row" }, [
        el("span", { class: "mono", text: f.key + ": " + (f.value || "") }),
        button(t("ui.stepEditor.remove"), false, function () {
          showConfirmDialog({
            title: t("ui.renderCommandForm.remove", { key: f.key }),
            message: t("ui.stepEditor.removedFromDraftOnly"),
            confirmLabel: t("ui.stepEditor.remove"), danger: true,
            onConfirm: function () { clearField(name, f.key); }
          });
        }, "danger")
      ]));
    });
    wrap.appendChild(inactive);
  }

  // Fields save to the draft when a value is committed; a multi-line message commits when the field is left.
  wrap.addEventListener("change", function (event) {
    var target = event.target;
    if (!target || !target.id || target.id.indexOf("field-") !== 0) return;
    submitForm(name, false, true);
  });
  host.appendChild(wrap);
  reportRestoredInputs(restoreUnsavedInputs(host, carried));
  consumeCarriedInputs("command-form");
}
function currentFormType() {
  var select = document.getElementById("form-type");
  return select ? select.value : null;
}

function collectFormFields(commonOnly) {
  var fields = {};
  var common = ["command", "aliases", "permission", "sound"];
  Array.prototype.forEach.call(document.querySelectorAll("#form-fields input, #form-fields textarea"), function (input) {
    if (input.id.indexOf("field-") !== 0 || input.value === "") return;
    var key = input.id.slice("field-".length);
    if (commonOnly && common.indexOf(key) < 0) return;
    fields[key] = input.value;
  });
  return fields;
}

function applyFormResult(resp, name) {
  state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
  // M10 add: when a new command's type becomes a sequence, its fields are edited with the block editor instead of the
  // command form, so re-render the whole detail (which then loads the action blocks).
  var newType = resp.form ? resp.form.type : null;
  var wasSequence = !!(state.detail && commandHas(state.detail, "action_list"));
  var isSequence = !!(resp.form && commandHas({ form: resp.form }, "action_list"));
  // Entering or leaving sequence changes the detail layout: refresh so the action editor is added/removed.
  if (newType && isSequence !== wasSequence) {
    renderDraftPanel();
    hideReview();
    refreshDetail();
    return;
  }
  var sequenceInvocationEdit = wasSequence && isSequence;
  if (resp.form) renderCommandForm(resp.form, name, sequenceInvocationEdit);
  if (newType && state.detail && state.detail.name === name) {
    state.detail.type = newType;
    state.detail.form = resp.form;
    var typeBadge = document.querySelector("#detail .detail-head .badge");
    if (typeBadge) typeBadge.textContent = newType;
  }
  if (sequenceInvocationEdit && state.detail && Array.isArray(state.detail.fields)) {
    (resp.form.fields || []).forEach(function (spec) {
      var field = state.detail.fields.filter(function (item) { return item && item.key === spec.key; })[0];
      if (field) field.value = spec.value;
    });
  }
  showValidation(resp.validation, {
    area: sequenceInvocationEdit ? "Sequence invocation fields" : "Command fields",
    validationHostId: sequenceInvocationEdit ? "sequence-command-validation" : "validation"
  });
  renderDraftPanel();
  hideReview();
}

function submitForm(name, commonOnly, quiet) {
  api("/api/commands/" + encodeURIComponent(name) + "/form", {
    method: "POST", body: { type: currentFormType(), fields: collectFormFields(!!commonOnly) }
  }).then(function (resp) {
    var restoreFocus = rememberFocus();
    applyFormResult(resp, name);
    restoreFocus();
    if (!quiet && resp.validation && resp.validation.ok) toast(t("ui.submitForm.fieldsSavedDraft"), "info");
  }).catch(function (error) { formError(error, { definition: name, area: "Command fields" }); });
}

function clearField(name, field) {
  api("/api/commands/" + encodeURIComponent(name) + "/field", {
    method: "POST", body: { field: field, clear: true }
  }).then(function (resp) {
    applyFormResult(resp, name);
  }).catch(function (error) {
    formError(error, { definition: name, area: "Command fields", field: field });
  });
}

function submitField(name, field, value) {
  api("/api/commands/" + encodeURIComponent(name) + "/field", {
    method: "POST", body: { field: field, value: value }
  }).then(function (resp) {
    applyFormResult(resp, name);
  }).catch(function (error) {
    formError(error, { definition: name, area: "Command fields", field: field, targetId: "field-" + field });
  });
}

// The M10c block editor: add, copy, remove, reorder and edit action blocks in the detached draft. Buttons post to the
// shared core operations and re-render from the server's response, so the view can never drift from the draft.
function actionEditor(alist, name) {
  var wrap = el("div", { class: "block-editor" });
  var items = (alist && alist.items) || [];
  var slotInfo = actionSlotInfo(currentActionSlot());
  wrap.appendChild(el("h3", { text: t("ui.actions.heading", { label: slotInfo ? tx(slotInfo.label) : t("ui.actions.title"), count: items.length }) }));
  wrap.appendChild(el("p", { id: "validation", class: "validation" }));

  var maxActions = Number(alist && alist.maxActions) || 0;
  var actionsFull = maxActions > 0 && items.length >= maxActions;
  if (maxActions) wrap.appendChild(el("p", { class: "muted small action-count", text: t("ui.actionEditor.count", { count: items.length, max: maxActions }) }));
  var list = el("ol", { class: "blocks" });
  items.forEach(function (item, i) {
    var row = el("li", { id: "action-block-" + (i + 1), class: "block card effect-" + (item.effect || "other"), tabindex: "-1" });
    var head = el("div", { class: "card-head" }, [
      stepBadge(i + 1, {}),
      el("span", { class: "block-icon", "aria-hidden": "true" }),
      el("span", { class: "badge", text: item.type || "delay" }),
      el("span", { class: "preview mono", text: item.summary || "" })
    ]);
    row.appendChild(head);
    if (item.foreignFields && item.foreignFields.length) {
      row.appendChild(el("p", { class: "muted small", text: t("ui.actionEditor.kept", { foreignFields: item.foreignFields.join(", ") }) }));
    }

    var controls = el("div", { class: "block-controls", role: "toolbar", "aria-label": t("ui.actionEditor.actionTools", { i: (i + 1) }) }, [
      iconButton("up", t("ui.actionEditor.moveActionUp", { i: (i + 1) }), i === 0, function () { mutate({ op: "move", index: i, delta: -1 }); }),
      iconButton("down", t("ui.actionEditor.moveActionDown", { i: (i + 1) }), i === items.length - 1, function () { mutate({ op: "move", index: i, delta: 1 }); }),
      el("span", { class: "toolbar-sep", "aria-hidden": "true" }),
      iconButton("copy", t("ui.actionEditor.copyAction", { i: (i + 1) }), actionsFull, function () { mutate({ op: "copy", index: i }); }),
      iconButton("pencil", t("ui.actionEditor.editAction", { i: (i + 1) }), false, function () { fillForm(item); }),
      iconButton("trash", t("ui.actionEditor.removeAction2", { i: (i + 1) }), false, function () {
        showConfirmDialog({
          title: t("ui.actionEditor.removeAction", { i: (i + 1) }),
          message: t("ui.stepEditor.removedFromDraftOnly"),
          confirmLabel: t("ui.stepEditor.remove"),
          danger: true,
          onConfirm: function () { mutate({ op: "remove", index: i }); }
        });
      }, true)
    ]);
    head.appendChild(controls);
    list.appendChild(row);
  });
  wrap.appendChild(list);
  if (!items.length) wrap.appendChild(el("p", { class: "muted", text: t("ui.actionEditor.noActionsYetAdd") }));
  if (actionsFull) wrap.appendChild(el("p", { class: "muted", role: "status", text: t("ui.actionEditor.limitReached", { count: items.length, max: maxActions }) }));
  else wrap.appendChild(addFold("action-add-fold", t("ui.actionForm.addAction"), actionForm(alist, name)));
  return wrap;
}

function button(label, disabled, onclick, extra, ariaLabel) {
  var node = el("button", { type: "button", class: "link" + (extra ? " " + extra : ""), text: label, onclick: onclick });
  if (ariaLabel) { node.setAttribute("aria-label", ariaLabel); node.title = ariaLabel; }
  if (disabled) node.disabled = true;
  return node;
}

var formState = { editIndex: null, currentSpecs: [] };

// A schema-driven add/edit form: the valid fields for the selected action type come from the shared ActionSchema.
function actionForm(alist, name) {
  var types = (alist && alist.types) || [];
  var schemas = (alist && alist.schemas) || {};
  // A new form never inherits the previous definition's "editing action N" state (that made Add act as an Edit).
  formState.editIndex = null;
  formState.editType = null;
  formState.clearButton = null;
  formState.title = null;
  if (!types.length) {
    formState.select = null;
    formState.submit = null;
    return el("p", { class: "muted", text: t("ui.actionForm.serverOfferedNoAction") });
  }
  var form = el("div", { class: "add-form" });
  var select = el("select", { id: "action-type" });
  types.forEach(function (type) {
    select.appendChild(el("option", { value: type, text: type }));
  });
  select.addEventListener("change", function () {
    clearToasts("validation");
    clearValidationMarks({ area: "Action form" });
    formState.currentSpecs = schemas[select.value] || [];
    renderFieldInputs(formState.currentSpecs);
  });
  var formTitle = el("h4", { class: "form-title", text: t("ui.actionForm.addAction") });
  form.appendChild(formTitle);
  var typeRow = el("div", { class: "type-panel" });
  var typeLabel = el("label", { text: t("ui.renderCommandForm.type"), for: "action-type" });
  typeRow.appendChild(typeLabel);
  typeRow.appendChild(el("div", { class: "type-control" }, [select]));
  var typeHint = el("p", { class: "type-hint" });
  typeRow.appendChild(typeHint);
  form.appendChild(typeRow);
  // M17c: the chosen type's name and sentence (the same registry text as the Wiki), and a link to its Wiki entry.
  var typeInfo = (alist && alist.typeInfo) || {};
  var describeType = function () {
    typeHint.textContent = "";
    var info = typeInfo[select.value];
    if (info && info.label) {
      typeHint.appendChild(el("strong", { text: tx(info.label) }));
      typeHint.appendChild(document.createTextNode(" — " + tx(info.description || "") + " "));
      typeHint.appendChild(wikiReferenceLink("action-types", select.value));
      typeHint.appendChild(el("br"));
    }
    typeHint.appendChild(document.createTextNode(t("ui.actionForm.fieldsBelowDependAction")));
  };
  select.addEventListener("change", describeType);
  describeType();

  form.appendChild(el("h4", { id: "action-fields-title", class: "fields-title" }));
  var fieldHost = el("div", { id: "action-fields", class: "field-inputs" });
  form.appendChild(fieldHost);
  form.appendChild(el("p", { id: "action-form-validation", class: "validation", role: "status" }));

  var submit = el("button", { type: "button", class: "primary action-submit", text: t("ui.actionForm.addAction") });
  submit.addEventListener("click", function () {
    var specs = schemas[select.value] || [];
    if (!updateActionFormValidity(specs)) {
      var missing = missingRequiredFields(specs);
      clearValidationMarks({ area: "Action form" });
      missing.forEach(function (spec) {
        var input = document.getElementById("field-" + spec.key);
        if (!input) return;
        markValidationTarget(input, "ERROR");
        toast(t("ui.actionForm.actionRequiredField", { value: select.value, key: spec.key }), "error", function () {
          focusValidationTarget(input, { area: "Action form" });
        }, "validation", input.id);
      });
      return;
    }
    clearToasts("validation");
    var fields = collectFields(specs);
    if (formState.editIndex === null) mutate({ op: "add", type: select.value, fields: fields });
    else mutate({ op: "edit", index: formState.editIndex, type: select.value, fields: fields });
  });
  var clearButton = button(t("ui.syncActionClearButton.resetFields"), false, function () { resetForm(); });
  clearButton.hidden = true;
  form.appendChild(el("div", { class: "form-actions" }, [submit, clearButton]));

  formState.select = select;
  formState.schemas = schemas;
  formState.submit = submit;
  formState.clearButton = clearButton;
  formState.title = formTitle;
  formState.currentSpecs = schemas[types[0]] || [];
  decorateSelect(select);
  typeLabel.setAttribute("for", "action-type-control");
  // The field inputs are rendered by mountActionForm() once this form is attached to the page; rendering here found no
  // #action-fields yet, so the default type showed no inputs at all.
  return form;
}

function syncActionClearButton() {
  var clear = formState.clearButton;
  if (!clear) return;
  var editing = formState.editIndex !== null;
  var hasValue = Array.prototype.some.call(document.querySelectorAll("#action-fields input, #action-fields textarea"), function (input) {
    return String(input.value || "").length > 0;
  });
  clear.textContent = (editing ? t("ui.syncActionClearButton.cancelEdit") : t("ui.syncActionClearButton.resetFields"));
  clear.hidden = !editing && !hasValue;
}

function renderFieldInputs(specs) {
  var host = document.getElementById("action-fields");
  if (!host) return;
  host.textContent = "";
  var fieldsTitle = document.getElementById("action-fields-title");
  if (fieldsTitle) fieldsTitle.textContent = t("ui.form.fieldsFor", { type: (formState.select && formState.select.value) || t("ui.form.thisType") });
  formState.currentSpecs = specs || [];
  orderFieldSpecs(formState.currentSpecs).forEach(function (spec) {
    var props = {
      id: "field-" + spec.key, type: "text",
      placeholder: tx(spec.help) || (spec.required ? t("ui.field.requiredPlaceholder", { key: spec.key }) : spec.key),
      title: tx(spec.help) || ""
    };
    if (spec.required) {
      props.required = "required";
      props["aria-required"] = "true";
    }
    var input = createFieldControl(spec, props, "");
    input.addEventListener("input", function () {
      clearValidationForInput(input);
      updateActionFormValidity(formState.currentSpecs);
      syncActionClearButton();
    });
    host.appendChild(el("label", { text: spec.key + (spec.required ? " *" : ""), for: "field-" + spec.key }));
    var control = el("div", { class: "field-control" });
    control.appendChild(input);

    host.appendChild(control);
  });
  updateActionFormValidity(formState.currentSpecs);
  syncActionClearButton();
}

function missingRequiredFields(specs) {
  return (specs || []).filter(function (spec) {
    if (!spec.required) return false;
    var input = document.getElementById("field-" + spec.key);
    return !input || !String(input.value || "").trim();
  });
}

function updateActionFormValidity(specs) {
  var missing = missingRequiredFields(specs);
  var host = document.getElementById("action-form-validation");
  if (host) {
    host.textContent = (missing.length ? t("ui.updateActionFormValidity.required", { key: missing.map(function (spec) { return spec.key; }).join(", ") }) : "");
    host.className = missing.length ? "validation warn" : "validation";
  }
  if (formState.submit) formState.submit.disabled = missing.length > 0;
  return missing.length === 0;
}

function collectFields(specs) {
  var fields = {};
  specs.forEach(function (spec) {
    var input = document.getElementById("field-" + spec.key);
    if (input && input.value !== "") fields[spec.key] = input.value;
  });
  return fields;
}

function fillForm(item) {
  formState.editIndex = item.index;
  formState.editType = item.type;
  var addFoldNode = document.getElementById("action-add-fold");
  if (addFoldNode) addFoldNode.open = true;
  if (formState.select) {
    formState.select.value = item.type;
    if (formState.select._selectUiSync) formState.select._selectUiSync();
    var specs = (formState.schemas || {})[item.type];
    if (!specs) {
      toast(t("ui.fillForm.unknownActionTypeShowing", { type: item.type }), "error");
      specs = Object.keys(item.fields || {}).map(function (k) { return { key: k }; });
    }
    renderFieldInputs(specs);
  }
  Object.keys(item.fields || {}).forEach(function (key) {
    var input = document.getElementById("field-" + key);
    if (input) { input.value = item.fields[key]; input.defaultValue = input.value; scheduleAutoGrow(input); }
  });
  if (!formState.select) return;
  var label = formState.submit;
  label.textContent = t("ui.fillForm.saveAction", { index: (item.index + 1) });
  if (formState.title) formState.title.textContent = t("ui.fillForm.editAction", { index: (item.index + 1) });
  if (formState.clearButton) { formState.clearButton.textContent = t("ui.syncActionClearButton.cancelEdit"); formState.clearButton.hidden = false; }
  markEditingBlock(item.index);
  updateActionFormValidity(formState.currentSpecs);
  var firstInput = document.querySelector("#action-fields input, #action-fields textarea");
  if (firstInput) {
    if (firstInput.scrollIntoView) firstInput.scrollIntoView({ block: "center", behavior: scrollBehavior() });
    firstInput.focus({ preventScroll: true });
  }
}

function resetForm() {
  formState.editIndex = null;
  formState.editType = null;
  Array.prototype.forEach.call(document.querySelectorAll("#action-fields input, #action-fields textarea"), function (input) { input.value = ""; input.defaultValue = ""; scheduleAutoGrow(input); });
  if (formState.submit) formState.submit.textContent = t("ui.actionForm.addAction");
  if (formState.title) formState.title.textContent = t("ui.actionForm.addAction");
  if (formState.clearButton) formState.clearButton.textContent = t("ui.syncActionClearButton.resetFields");
  markEditingBlock(null);
  updateActionFormValidity(formState.currentSpecs);
  syncActionClearButton();
}

// Highlight the block that the form is currently editing (null clears it).
function markEditingBlock(index) {
  Array.prototype.forEach.call(document.querySelectorAll("#action-editor .block.editing"), function (node) {
    node.classList.remove("editing");
    node.removeAttribute("aria-current");
  });
  if (typeof index !== "number") return;
  var block = document.getElementById("action-block-" + (index + 1));
  if (block) { block.classList.add("editing"); block.setAttribute("aria-current", "true"); }
}

// What the user typed into the "Add action" form, so a move/copy/remove (which redraws the editor) does not wipe it.
function captureActionFormDraft() {
  if (!formState.select || !document.body.contains(formState.select) || formState.editIndex !== null) return null;

  // Only carry the Add-action form across a redraw if the operator actually changed a field/type. Capturing the
  // untouched schema defaults and restoring them into fresh controls used to mark those controls dirty and trigger
  // a false "Discard unsaved input?" prompt on the next definition selection.
  var dirtyFields = document.querySelectorAll("#action-fields [data-unsaved-input='true']");
  var selectDirty = formState.select.getAttribute("data-unsaved-input") === "true";
  if (!dirtyFields.length && !selectDirty) return null;

  var values = {};
  Array.prototype.forEach.call(document.querySelectorAll("#action-fields input, #action-fields textarea"), function (input) { values[input.id] = input.value; });
  return { type: formState.select.value, values: values };
}

// Render the field inputs of a freshly attached action form and optionally restore a captured draft into it.
function mountActionForm(carry) {
  if (!formState.select) return;
  if (carry && carry.type && formState.schemas && formState.schemas[carry.type]) {
    formState.select.value = carry.type;
    if (formState.select._selectUiSync) formState.select._selectUiSync();
    formState.currentSpecs = formState.schemas[carry.type];
  }
  renderFieldInputs(formState.currentSpecs);
  if (carry && carry.values && Object.keys(carry.values).length) {
    var carryFold = document.getElementById("action-add-fold");
    if (carryFold) carryFold.open = true;
  }
  if (carry && carry.values) {
    Object.keys(carry.values).forEach(function (id) {
      var input = document.getElementById(id);
      if (input) {
        input.value = carry.values[id];
        scheduleAutoGrow(input);
        syncUnsavedInputMarker(input);
      }
    });
    updateActionFormValidity(formState.currentSpecs);
  }
}

// The editor is redrawn after every mutation, which drops keyboard focus; put it back where the user was working.
function focusAfterMutation(body, count) {
  var target = null;
  if (body.op === "move" && typeof body.index === "number") {
    var block = document.getElementById("action-block-" + (body.index + body.delta + 1));
    var buttons = block ? block.querySelectorAll(".block-controls button") : [];
    var preferred = buttons[body.delta < 0 ? 0 : 1];
    var other = buttons[body.delta < 0 ? 1 : 0];
    target = preferred && !preferred.disabled ? preferred : other;
  } else if (body.op === "remove" && count > 0 && typeof body.index === "number") {
    target = document.getElementById("action-block-" + Math.min(body.index + 1, count));
  }
  if (target && typeof target.focus === "function") target.focus();
}

function mutate(body) {
  if (!state.detail) { toast(t("ui.nestedMutate.selectDefinitionFirst"), "error"); return; }
  if (state.busy) return;
  state.busy = true;
  state.actionSeq++;
  setBusy(true);
  var kind = state.kind;
  var name = state.detail.name;
  var detailSeq = state.detailSeq;
  var mutateSlot = currentActionSlot();
  body.slot = mutateSlot;
  api("/api/" + kind + "/" + encodeURIComponent(name) + "/actions", { method: "POST", body: body })
    .then(function (resp) {
      // The server mutation belongs to the captured definition, but its response must not overwrite another tab's DOM.
      state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
      var isCurrentDetail = detailSeq === state.detailSeq && state.kind === kind
        && state.selected === name && state.detail && state.detail.name === name;
      if (isCurrentDetail) {
        // Keep the user's half-typed "Add action" input through move/copy/remove; after add/edit keep only the chosen type.
        var carry = null;
        if (body.op === "add" && formState.select && document.body.contains(formState.select)) carry = { type: formState.select.value, values: {} };
        else if (body.op !== "edit") carry = captureActionFormDraft();
        // Must target the content slot only: #action-preview also holds the sequence invocation form.
        var previewHost = document.getElementById("action-preview-content");
        if (previewHost) {
          previewHost.textContent = "";
          previewHost.appendChild(actionPreviewFromList(resp.actions));
        }
        var host = document.getElementById("action-editor");
        if (host) {
          host.textContent = "";
          host.appendChild(actionEditor(resp.actions, name));
          mountActionForm(carry);
          focusAfterMutation(body, ((resp.actions && resp.actions.items) || []).length);
        }
        if (state.detail && mutateSlot === "actions") state.detail.actions = Array.isArray(resp.actions && resp.actions.items) ? resp.actions.items : state.detail.actions;
        renderDependencyTree(state.detail, state.kind, document.getElementById("dependency-tree-host"));
        showValidation(resp.validation, {
          definition: name,
          area: "Action form",
          actionIndex: typeof body.index === "number" ? body.index + 1 : null
        });
      }
      renderDraftPanel();
      hideReview();
    })
    .catch(function (error) {
      var isCurrentDetail = detailSeq === state.detailSeq && state.kind === kind
        && state.selected === name && state.detail && state.detail.name === name;
      if (isCurrentDetail) formError(error, {
        definition: name,
        area: "Action form",
        actionIndex: typeof body.index === "number" ? body.index + 1 : null
      });
      else if (error && error.status === 401) fail(error);
    })
    .then(function () { state.busy = false; setBusy(false); });
}

// Field marks come from server responses, so any redraw (switching definitions, re-rendering a form) used to drop them
// until the next Review & apply. Re-apply them silently from the draft's current validation: no toasts, no scrolling,
// and only for the definition that owns the draft.
function restoreValidationMarks() {
  if (!state.draft || !state.detail || !state.canEdit) return;
  var name = state.detail.name;
  var kind = state.kind;
  var detailSeq = state.detailSeq;
  var seq = state.markSeq = (state.markSeq || 0) + 1;
  api("/api/draft/review").then(function (body) {
    if (seq !== state.markSeq || detailSeq !== state.detailSeq || kind !== state.kind) return;
    if (!body || body.name !== name || !body.validation) return;
    var contexts = kind === "triggers"
      ? [{ definition: name, area: "Trigger settings" }, { definition: name, area: "Review validation" }]
      : [{ definition: name, area: "Review validation" }];
    (body.validation.feedback || []).forEach(function (row) {
      var level = String(row && row.level || "").toUpperCase();
      if (level === "WARNING") level = "WARN";
      if (level !== "ERROR" && level !== "WARN") return;
      var target = null;
      var used = null;
      for (var i = 0; i < contexts.length && !target; i++) {
        used = contexts[i];
        target = findValidationTarget(row, used);
      }
      if (!target) return;
      var key = validationStateKey(used, structuredFieldPath(row) || validationFieldKey(row));
      markValidationTarget(target, level, key);
      validationFieldState[key] = { level: level, targetId: target.id };
    });
  }).catch(function () { /* marks are a convenience; the Review step still reports everything */ });
}

// The editor areas are identifiers in the code ("Command fields", "Action form"...); this is their shown name.
var AREA_KEYS = {
  "Command fields": "ui.area.commandFields", "Sequence invocation fields": "ui.area.invocationFields", "Action form": "ui.area.actionForm",
  "Trigger settings": "ui.area.triggerSettings", "Review validation": "ui.area.review", "Steps": "ui.area.steps", "Subcommands": "ui.area.subcommands"
};
function areaLabel(area) {
  return AREA_KEYS[area] ? t(AREA_KEYS[area]) : String(area);
}

function validationLocation(row, context) {
  var parts = [];
  var definition = row && row.definition || context && context.definition || state.detail && state.detail.name || state.selected;
  var where = row && (row.where || row.route);
  if (definition) parts.push(String(definition));
  if (where) parts.push(String(where));
  if (context && context.area && !where) parts.push(areaLabel(context.area));
  var file = row && row.file || context && context.file;
  if (file) parts.push(String(file));
  return parts.join(" · ");
}

function validationMessage(row, context) {
  var level = String(row && row.level || "ERROR").toUpperCase();
  var location = validationLocation(row, context);
  var detail = String(row && row.detail ? feedbackDetail(row) : t("ui.validation.failed"));
  var where = row && (row.where || row.route);
  if (where && detail.indexOf(String(where) + ": ") === 0) detail = detail.slice(String(where).length + 2);
  return "[" + level + "] " + (location ? location + ": " : "") + detail;
}

// M11-T3: the structured field path the parser attached to a problem (for example "command", "on" or
// "actions.2.message"). It is null when the producer could not map the problem to a field.
function structuredFieldPath(row) {
  if (row && typeof row.field === "string" && row.field.trim()) return row.field.trim();
  return null;
}

// M11-T3: the one-based action position the server sent for a per-action diagnostic, when it knew it.
function structuredActionIndex(row) {
  if (row && typeof row.actionIndex === "number" && row.actionIndex > 0) return row.actionIndex;
  return null;
}

// The leaf key of a dotted field path ("actions.2.message" -> "message"); a bare key is returned unchanged.
function fieldLeafKey(fieldPath) {
  if (fieldPath === undefined || fieldPath === null) return null;
  var parts = String(fieldPath).split(".");
  return parts[parts.length - 1].replace(/^field-/, "").toLowerCase();
}

function validationFieldKey(row) {
  // Prefer the structured identity the parser attached. Only fall back to the explicit "field 'name'" phrase for
  // legacy rows with no structured field. Do not infer from arbitrary prose tokens: "missing required field
  // 'command'" also contains the English word "message", causing the prior false match.
  var path = structuredFieldPath(row);
  if (path) return fieldLeafKey(path);
  var detail = String(row && row.detail || "");
  var match = /\bfield\s+['"\`]([a-z][a-z0-9_-]*)['"\`]/i.exec(detail);
  if (!match) match = /\bmissing\s+(?:required\s+)?field\s+([a-z][a-z0-9_-]*)\b/i.exec(detail);
  return match ? match[1].toLowerCase() : null;
}

function findFieldWithin(root, key) {
  if (!root || !key) return null;
  var fields = root.querySelectorAll("input, select, textarea");
  for (var i = 0; i < fields.length; i++) {
    if (String(fields[i].id || "").toLowerCase() === "field-" + key) return fields[i];
  }
  return null;
}

function findTriggerFieldWithin(root, key) {
  if (!root || !key) return null;
  var fields = root.querySelectorAll("input, select, textarea, .trigger-condition-editor");
  for (var i = 0; i < fields.length; i++) {
    if (String(fields[i].id || "").toLowerCase() === "trigger-field-" + key) {
      return fields[i].getClientRects().length ? fields[i] : null;
    }
  }
  return null;
}

// Deterministic target resolution (M11-T3): structured action index first, then the structured field path, then an
// explicit API target, then the request's own action index. It never guesses a control from prose (the removed
// P2/P3/P4 fallbacks); an unmappable diagnostic returns null and is shown verbatim with no target.
// A diagnostic about a console step ("to-run.5.command") or a subcommand ("subcommands.help.message") targets the field
// of the open edit form when that very step or child is being edited, otherwise its row. Null when the panel does not
// show it (not loaded yet, or the key is not a row).
function nestedValidationTarget(row) {
  var path = structuredFieldPath(row);
  var match = path ? /^(to-run|subcommands)\.([^.]+)(?:\.(.+))?$/.exec(path) : null;
  if (!match) return null;
  var steps = match[1] === "to-run";
  var leaf = match[3] ? fieldLeafKey(match[3]) : null;
  var editing = steps ? nestedState.stepEdit : nestedState.subEdit;
  if (leaf && editing === match[2]) {
    var input = document.getElementById((steps ? "step-" : "sub-field-") + leaf);
    if (input) return input;
  }
  return document.getElementById((steps ? "step-row-" : "sub-row-") + match[2]);
}

// The action list a diagnostic is about: the first segment of its field path when that is one of the trigger's list
// keys ("on_failure.2.message"), otherwise the primary list.
function diagnosticListKey(row) {
  var path = structuredFieldPath(row);
  var first = path ? String(path).split(".")[0] : "";
  return first && actionSlotInfo(first) ? first : "actions";
}

function findValidationTarget(row, context) {
  context = context || {};
  var rowActionIndex = structuredActionIndex(row);
  var key = validationFieldKey(row) || (context.field ? fieldLeafKey(context.field) : null);

  // 0. A problem inside a console step or a subcommand targets that step or child.
  var nestedTarget = nestedValidationTarget(row);
  if (nestedTarget) return nestedTarget;
  // A nested problem whose step or child is not showing has no target: it must never fall back to a block or field of
  // the top-level definition.
  var nestedPath = structuredFieldPath(row);
  if (nestedPath && /^(to-run|subcommands)\./.test(nestedPath)) return null;

  // 1. A per-action diagnostic targets its action block directly, in the list it belongs to. When another action
  //    list is showing (a trigger's on_failure while the diagnostic is about actions), it targets that list's tab, so
  //    a block of the wrong list is never marked.
  if (rowActionIndex !== null) {
    var rowList = diagnosticListKey(row);
    if (rowList !== currentActionSlot()) {
      var listTab = document.getElementById("action-slot-tab-" + rowList);
      if (listTab) return listTab;
    }
    var actionBlock = document.getElementById("action-block-" + rowActionIndex);
    if (actionBlock) return actionBlock;
  }

  // 2. Trigger controls that are not plain inputs: the events group and the scope select.
  if (context.area === "Trigger settings") {
    if (key === "on" || key === "event" || key === "events") {
      var events = document.getElementById("trigger-events");
      if (events) return events;
    }
    if (key === "scope") {
      var scope = document.getElementById("trigger-scope");
      if (scope) return scope;
    }
    var triggerField = findTriggerFieldWithin(document.getElementById("trigger-settings"), key);
    if (triggerField) return triggerField;
  }

  // 3. The structured field key, resolved within the editor named by the validation context. Duplicate field IDs
  // can exist in separate editor panes; document-wide ID/token scans can select a hidden or similarly named field.
  if (key) {
    if (context.area === "Command fields") {
      var commandField = findFieldWithin(document.getElementById("form-fields"), key);
      if (commandField) return commandField;
    } else if (context.area === "Action form") {
      var actionField = findFieldWithin(document.getElementById("action-fields"), key);
      if (actionField) return actionField;
    } else {
      var commandCandidate = findFieldWithin(document.getElementById("form-fields"), key);
      if (commandCandidate && commandCandidate.getClientRects().length) return commandCandidate;
      var actionCandidate = findFieldWithin(document.getElementById("action-fields"), key);
      if (actionCandidate && actionCandidate.getClientRects().length) return actionCandidate;
    }
  }

  // 4. API errors with an explicit target are safe only after parser feedback's field mapping was attempted.
  if (context.targetId) {
    var explicit = document.getElementById(context.targetId);
    if (explicit) return explicit;
  }

  // 5. The request's own action index, for a mutation error with no parser row.
  if (context.actionIndex !== undefined && context.actionIndex !== null) {
    var explicitAction = document.getElementById("action-block-" + context.actionIndex);
    if (explicitAction) return explicitAction;
  }
  return null;
}

function focusValidationTarget(target, context) {
  if (!target) target = findValidationTarget(null, context);
  if (!target || !document.body.contains(target)) return;
  // A diagnostic about another action list opens that list first.
  if (target.classList && target.classList.contains("slot-tab") && target.getAttribute("aria-pressed") !== "true") target.click();
  if (target.scrollIntoView) target.scrollIntoView({ behavior: scrollBehavior(), block: "center" });
  target.classList.add("validation-target");
  setTimeout(function () { if (target && target.classList) target.classList.remove("validation-target"); }, 3000);
  if (typeof target.focus === "function") target.focus({ preventScroll: true });
}

function showValidationToasts(validation, context) {
  clearToasts("validation");
  clearValidationMarks(context || {});
  if (!validation) return;
  var rows = (validation.feedback || []).filter(function (row) {
    var level = String(row && row.level || "").toUpperCase();
    return level === "ERROR" || level === "WARN" || level === "WARNING";
  });
  if (!rows.length) {
    if (!validation.ok || Number(validation.errors) > 0) {
      toast(t("ui.showValidationToasts.validationFailedOpenReview"), "error", function () { review(); }, "validation");
    }
    return;
  }

  // Mark every invalid field (M11-T3): a draft with more than four invalid fields marks all of them, not just the
  // first four. Each mark is keyed by editor context + field path so a later fix clears only its own field.
  rows.forEach(function (row) {
    var level = String(row.level || "ERROR").toUpperCase();
    var target = findValidationTarget(row, context || {});
    var fieldPath = structuredFieldPath(row) || validationFieldKey(row);
    if (target) {
      var key = validationStateKey(context || {}, fieldPath);
      markValidationTarget(target, level, key);
      validationFieldState[key] = { level: level, targetId: target.id };
    }
    toast(validationMessage(row, context || {}), level === "ERROR" ? "error" : "warn",
      target ? function () { focusValidationTarget(target, context || {}); } : null,
      "validation", target ? target.id : null);
  });
}

function showValidation(validation, context) {
  var hostId = context && context.validationHostId ? context.validationHostId : "validation";
  var host = document.getElementById(hostId);
  if (host) {
    host.textContent = "";
    host.className = "validation";
  }
  showValidationToasts(validation, context);
}

// The preview of an editable list reads as what the player gets, step by step: chat lines, titles, sounds and waits are
// drawn the way they appear (supported formats only, approximately); a command or a trigger is only described, never run.
// "Rendered / Raw" switches every text between the drawn form and the exact configured text.
function actionPreviewFromList(alist) {
  var items = ((alist && alist.items) || []).map(function (item, i) {
    return {
      index: typeof item.index === "number" ? item.index : i,
      type: item.type || "delay",
      effect: item.effect || "other",
      // The preview classification comes from the action type's registered preview; without it the row is only described.
      result: item.result || "NOT_SIMULATED",
      previewMode: item.previewMode || "raw",
      fields: item.fields || {},
      textFormats: item.textFormats || {}
    };
  });
  var wrap = el("div", { class: "preview-sim" + (state.previewRaw ? " show-raw" : "") });
  wrap.appendChild(el("h3", { text: t("ui.actionPreviewFromList.previewDraft") }));
  if (!items.length) {
    wrap.appendChild(el("p", { class: "muted", text: t("ui.actionPreviewFromList.noActionsPreview") }));
    return wrap;
  }

  var described = items.filter(function (item) { return item.result !== "STATIC"; }).length;
  var anyRendered = items.some(function (item) { return item.previewMode === "rendered" && item.result === "STATIC"; });
  var summary = described
    ? tn("ui.preview.described", described)
    : t("ui.preview.approximate");
  var bar = el("div", { class: "preview-sim-bar" }, [el("span", { class: "preview-sim-summary muted", text: summary })]);
  if (anyRendered) {
    var group = el("div", { class: "preview-sim-toggle", role: "group", "aria-label": t("ui.actionPreviewFromList.textDisplay") });
    [[t("ui.preview.rendered"), false], [t("ui.preview.raw"), true]].forEach(function (option) {
      var button = el("button", {
        type: "button", class: "link", text: option[0],
        "aria-pressed": String(!!state.previewRaw === option[1])
      });
      button.addEventListener("click", function () {
        state.previewRaw = option[1];
        wrap.classList.toggle("show-raw", option[1]);
        Array.prototype.forEach.call(group.querySelectorAll("button"), function (other) {
          other.setAttribute("aria-pressed", String(other === button));
        });
      });
      group.appendChild(button);
    });
    bar.appendChild(group);
  }
  wrap.appendChild(bar);

  function text(value, rendered) {
    var both = el("span", { class: "sim-text" });
    if (rendered) {
      both.appendChild(el("span", { class: "sim-rendered" }, [renderMinecraftText(value)]));
      both.appendChild(el("span", { class: "sim-raw mono", text: value }));
    } else {
      both.appendChild(el("span", { class: "mono", text: value }));
    }
    return both;
  }

  var steps = el("ol", { class: "preview-sim-steps" });
  items.forEach(function (item) {
    var effect = item.effect;
    var fields = item.fields;
    var isStatic = item.result === "STATIC";
    var rendered = isStatic && item.previewMode === "rendered";
    var step = el("li", { class: "sim-step sim-fx-" + cls(effect) + (isStatic ? "" : " sim-described") });
    step.appendChild(stepBadge(item.index + 1, { "aria-hidden": "true" }));
    var content = el("div", { class: "sim-body" });

    if (!isStatic) {
      content.appendChild(el("span", { class: "sim-note", text: notSimulatedText({ effect: effect, fields: fields }) }));
    } else if (effect === "delay") {
      content.appendChild(el("span", { class: "sim-note", text: t("ui.actionPreviewFromList.wait", { delay: (fields.delay || "?") }) }));
    } else if (effect === "sound") {
      content.appendChild(el("span", { class: "sim-note" }, [
        "♪ ", el("span", { class: "mono", text: fields.sound || "?" }),
        el("span", { class: "muted", text: (fields.volume ? "  " + t("ui.preview.volume", { value: fields.volume }) : "") + (fields.pitch ? "  " + t("ui.preview.pitch", { value: fields.pitch }) : "") })
      ]));
    } else if (effect === "title") {
      var title = el("div", { class: "sim-title" });
      title.appendChild(text(fields.title || t("ui.preview.noTitle"), rendered));
      if (fields.subtitle) title.appendChild(el("div", { class: "sim-subtitle" }, [text(fields.subtitle, rendered)]));
      content.appendChild(title);
    } else {
      content.appendChild(el("div", { class: "sim-chat" }, [text(fields.message || t("ui.preview.noText"), rendered)]));
    }

    // The type is named only when the picture does not already say it (a broadcast looks like any chat line).
    var tags = item.type !== effect ? [item.type] : [];
    var formats = item.textFormats;
    var mixed = null;
    Object.keys(formats).forEach(function (key) {
      var info = formats[key] || {};
      var format = typeof info === "string" ? info : info.format;
      if (!format) return;
      if (format === "MIXED") mixed = diagText(info.text, info.message) || t("ui.preview.mixed");
      else if (isStatic && rendered && tags.indexOf(String(format).toLowerCase()) < 0) tags.push(String(format).toLowerCase());
    });
    if (tags.length || mixed) {
      var meta = el("span", { class: "sim-meta muted" }, [tags.join(" · ")]);
      if (mixed) meta.appendChild(el("span", { class: "badge warn", title: mixed, text: t("ui.actionPreviewFromList.mixedFormats") }));
      content.appendChild(meta);
    }
    step.appendChild(content);
    steps.appendChild(step);
  });
  wrap.appendChild(steps);
  return wrap;
}

function actionTimeline(actions) {
  var wrap = el("div", { class: "timeline" });
  wrap.appendChild(el("h3", { text: t("ui.actionTimeline.actions", { actionsCount: actions.length }) }));
  (Array.isArray(actions) ? actions : []).forEach(function (action, i) {
    wrap.appendChild(actionCard(action || {}, i));
  });
  return wrap;
}

function actionCard(action, pos) {
  var card = el("div", { class: "card effect-" + cls(action.effect || "other") });
  var head = el("div", { class: "card-head" }, [
    stepBadge((typeof action.index === "number" ? action.index : pos) + 1, {}),
    el("span", { class: "badge", text: action.type || "delay" }),
    el("span", { class: "badge " + (action.result === "STATIC" ? "ok" : "warn"), text: str(action.result, "UNKNOWN") })
  ]);
  (function () {
    var formats = action.textFormats || {};
    Object.keys(formats).forEach(function (key) {
      var info = formats[key] || {};
      var format = typeof info === "string" ? info : info.format;
      if (!format) return;
      var label = key + ": " + String(format).toLowerCase();
      var badgeClass = format === "MIXED" ? "badge warn" : (format === "MINIMESSAGE" || format === "LEGACY" ? "badge ok" : "badge muted");
      head.appendChild(el("span", { class: badgeClass, title: diagText(info.text, info.message) || "", text: label }));
    });
  })();
  card.appendChild(head);

  // M10 fix B / CTE-59: build the raw-vs-rendered badge from previewMode before the NOT_SIMULATED early return, so a
  // non-simulated (raw) card still gets its raw label instead of that branch being unreachable. Supported text effects
  // get an approximate client-side render (MiniMessage basic tags / legacy '&'/'§' codes); the exact raw text stays
  // available, and anything unsupported is shown raw.
  var rendered = action.previewMode === "rendered";
  var previewBadge = el("span", { class: "badge " + (rendered ? "ok" : "muted"), text: (rendered ? t("ui.actionCard.rendered") : t("ui.actionCard.raw")) });

  if (action.result === "NOT_SIMULATED") {
    card.appendChild(el("p", { class: "muted" }, [previewBadge, " " + notSimulatedText(action)]));
    return card;
  }

  var value = previewValue(action);
  if (value !== null) {
    var preview = el("p", { class: "preview" }, [previewBadge]);
    if (rendered) preview.appendChild(renderMinecraftText(value));
    else preview.appendChild(el("span", { class: "mono", text: value }));
    card.appendChild(preview);
    if (rendered) card.appendChild(el("p", { class: "muted small mono", text: t("ui.actionCard.raw2", { value: value }) }));
  }
  var extra = action.fields || {};
  Object.keys(extra).forEach(function (key) {
    if (key === previewKey(action)) return;
    card.appendChild(el("p", { class: "muted small", text: key + ": " + extra[key] }));
  });
  return card;
}

function previewKey(action) {
  if (action.effect === "sound") return "sound";
  if (action.effect === "title") return "title";
  if (action.effect === "delay") return "delay";
  return "message";
}

function previewValue(action) {
  var fields = action.fields || {};
  if (action.effect === "delay") return t("ui.previewValue.wait", { delay: (fields.delay || "?") });
  if (action.effect === "title") return (fields.title || t("ui.preview.noTitle")) + (fields.subtitle ? "  [" + fields.subtitle + "]" : "");
  if (action.effect === "sound") return "sound " + (fields.sound || "?") + (fields.volume ? " vol " + fields.volume : "") + (fields.pitch ? " pitch " + fields.pitch : "");
  if (fields.message) return fields.message;
  return t("ui.previewValue.noText");
}

function notSimulatedText(action) {
  var fields = action.fields || {};
  if (action.effect === "command") return t("ui.notSimulatedText.runsCommand", { command: (fields.command || "?") });
  if (action.effect === "trigger") return t("ui.notSimulatedText.startsTrigger", { trigger: (fields.trigger || "?") });
  return t("ui.notSimulatedText.notSimulated");
}

function referenceNameList(value) {
  if (Array.isArray(value)) {
    return value.reduce(function (all, entry) { return all.concat(referenceNameList(entry)); }, []);
  }
  if (value === null || value === undefined || typeof value === "object") return [];
  var text = String(value).trim();
  if (!text) return [];
  if (text.charAt(0) === "[" && text.charAt(text.length - 1) === "]") text = text.slice(1, -1);
  return text.split(",").map(function (part) {
    return part.trim().replace(/^["']|["']$/g, "");
  }).filter(function (part) { return !!part; });
}

// Resolve only explicit, schema-backed links. This does not parse arbitrary command text or execute anything.
function dependencyNodeKey(kind, name) {
  return String(kind || "") + ":" + String(name || "").toLowerCase();
}

// Resolve only explicit, schema-backed links. This does not parse arbitrary command text or execute anything.
// run_trigger edges are kept in action order; then edges follow them because then runs after the caller's actions.
function linkedDefinitionRefs(definition, kind) {
  var refs = [];
  var seen = Object.create(null);
  function add(targetKind, relation, value, actionIndex) {
    referenceNameList(value).forEach(function (name, index) {
      var key = dependencyNodeKey(targetKind, name) + ":" + relation + ":" + (actionIndex === null ? "then" : actionIndex) + ":" + index;
      if (!seen[key] && name) {
        seen[key] = true;
        refs.push({
          kind: targetKind,
          name: name,
          relation: relation,
          actionIndex: actionIndex,
          targetIndex: index + 1
        });
      }
    });
  }

  (Array.isArray(definition && definition.actions) ? definition.actions : []).forEach(function (action, index) {
    if (!action) return;
    var type = String(action.type || "").toLowerCase();
    var fields = action.fields || {};
    if (type === "run_trigger" || type === "trigger" || action.effect === "trigger") {
      add("triggers", "run_trigger", fields.trigger || fields.name || fields.target, index + 1);
    }
  });

  if (kind === "triggers") {
    var triggerDetails = definition && definition.trigger || {};
    var values = triggerDetails.values || {};
    var hasStructuredTargets = Array.isArray(triggerDetails.thenTargets);
    var thenValue = hasStructuredTargets ? triggerDetails.thenTargets : values.then;
    function isListCountSummary(value) {
      return typeof value === "string" && /^\d+\s+items?\(\)$/i.test(value.trim());
    }
    if (!hasStructuredTargets && (thenValue === undefined || thenValue === null || isListCountSummary(thenValue))) {
      thenValue = null;
      (Array.isArray(definition && definition.fields) ? definition.fields : []).some(function (field) {
        if (field && String(field.key).toLowerCase() === "then" && !isListCountSummary(field.value)) {
          thenValue = field.value;
          return true;
        }
        return false;
      });
    }
    add("triggers", "then", thenValue, null);
  }
  return refs;
}

function triggerEventInfo(definition) {
  var triggerDetails = definition && definition.trigger || {};
  var values = triggerDetails.values || {};
  var onValue = Array.isArray(triggerDetails.events) ? triggerDetails.events : values.on;
  if (onValue === undefined || onValue === null) {
    (Array.isArray(definition && definition.fields) ? definition.fields : []).some(function (field) {
      if (field && String(field.key).toLowerCase() === "on") {
        onValue = field.value;
        return true;
      }
      return false;
    });
  }
  return { known: onValue !== undefined && onValue !== null, values: referenceNameList(onValue) };
}

function dependencyRelationLabel(ref) {
  if (ref.relation === "run_trigger") return t("ui.dependencyRelationLabel.runTriggerAction", { actionIndex: ref.actionIndex });
  return t("ui.dependencyRelationLabel.thenAfterActionsTarget", { targetIndex: ref.targetIndex });
}

function navigateToDefinition(kind, name) {
  if (kind !== "commands" && kind !== "triggers") return;
  guardUnsaved(function () {
    if (state.helpOpen) hideHelp();
    hideReview();
    if (state.kind !== kind) state.items = [];
    state.kind = kind;
    state.query = "";
    state.selected = name;
    state.restoreSelection = null;
    state.revealSelection = true;
    var query = document.getElementById("query");
    if (query) query.value = "";
    syncWorkspaceTabs();
    updateAddButton();
    saveWorkspace();
    loadList();
    loadDetail({ name: name });
    scrollDetailIntoView(true);
  });
}

function renderDependencyTree(definition, kind, host) {
  if (!host) return;
  host.textContent = "";
  var refs = linkedDefinitionRefs(definition, kind);
  if (!refs.length && kind !== "triggers") return;

  var sequence = state.detailSeq;
  var section = el("section", { class: "dependency-tree" }, [
    el("h3", { text: (kind === "triggers" ? t("ui.renderDependencyTree.triggerChain") : t("ui.renderDependencyTree.linkedDefinitions")) }),
    el("p", {
      class: "muted small dependency-summary-text",
      text: t("ui.renderDependencyTree.whatOneStartsListed")
    }),
    el("div", { class: "dependency-root" }, [
      el("span", { class: "dependency-icon dependency-root-icon", text: kind === "triggers" ? "T" : "C", "aria-hidden": "true" }),
      el("div", { class: "dependency-root-content" }, [
        el("strong", { class: "dependency-root-name", text: str(definition.name, t("ui.deps.currentDefinition")) }),
        el("span", { class: "dependency-file mono small", text: str(definition.file, t("ui.deps.fileUnknown")) })
      ]),
      el("span", { class: "dependency-root-kind", text: (kind === "triggers" ? t("ui.drawChainMap.trigger") : t("ui.renderDependencyTree.command")) })
    ])
  ]);

  if (kind === "triggers") {
    section.appendChild(el("details", { class: "dependency-help" }, [
      el("summary", { text: t("ui.renderDependencyTree.howTriggerChainsWork") }),
      el("div", { class: "dependency-help-body" }, [
        el("p", { text: t("ui.renderDependencyTree.runTriggerInvokesTarget") }),
        el("p", { text: t("ui.renderDependencyTree.thenInvokesTargetAfter") }),
        el("p", { text: t("ui.renderDependencyTree.cyclesAllowedButRuntime") }),
        el("p", { text: t("ui.renderDependencyTree.disabledNonChainTargets") })
      ])
    ]));
    var eventInfo = triggerEventInfo(definition);
    var rootEvents = eventInfo.known ? eventInfo.values : [];
    var rootStatusText = eventInfo.known
      ? "on: " + (rootEvents.length ? rootEvents.join(", ") : "(empty)")
      : t("ui.deps.eventsUnavailable");
    if (rootEvents.length === 1 && rootEvents[0].toLowerCase() === "chain") {
      rootStatusText = t("ui.deps.chainRoot");
    }
    section.querySelector(".dependency-root").appendChild(el("span", {
      class: "dependency-root-status",
      text: rootStatusText
    }));
  }

  if (!refs.length) {
    section.appendChild(el("p", {
      class: "dependency-empty muted small",
      text: t("ui.renderDependencyTree.noOutgoingLinksTrigger")
    }));
    host.appendChild(section);
    return;
  }

  var list = el("ul", { class: "dependency-list", "aria-label": t("ui.renderDependencyTree.triggerChainLinks") });
  section.appendChild(list);
  host.appendChild(section);
  var budget = { count: 0 };
  var rootKey = dependencyNodeKey(kind, definition.name);
  refs.forEach(function (ref) {
    renderDependencyNode(ref, list, 1, [rootKey], budget, sequence, host);
  });
}

function renderDependencyNode(ref, parent, depth, ancestry, budget, sequence, treeHost) {
  var li = el("li", { class: "dependency-node" });
  var row = el("div", { class: "dependency-row" });
  var children = el("ul", { class: "dependency-children", hidden: true });
  // Until the target has loaded and has children this is only a placeholder; it must not claim to be an expanded control.
  var toggle = el("button", {
    type: "button",
    class: "dependency-toggle",
    text: "·",
    disabled: true,
    "aria-hidden": "true",
    "aria-label": t("ui.renderDependencyNode.expand", { name: ref.name }),
    onclick: function () {
      var expanded = toggle.getAttribute("aria-expanded") !== "true";
      toggle.setAttribute("aria-expanded", expanded ? "true" : "false");
      toggle.textContent = expanded ? "⌄" : "›";
      toggle.setAttribute("aria-label", t(expanded ? "ui.deps.collapse" : "ui.deps.expand", { name: ref.name }));
      children.hidden = !expanded;
    }
  });
  row.appendChild(toggle);
  row.appendChild(el("span", {
    class: "dependency-icon",
    text: ref.kind === "triggers" ? "T" : "C",
    "aria-hidden": "true"
  }));
  row.appendChild(el("button", {
    type: "button",
    class: "dependency-target",
    text: ref.name,
    onclick: function () { navigateToDefinition(ref.kind, ref.name); }
  }));
  row.appendChild(el("span", { class: "dependency-relation", text: dependencyRelationLabel(ref) }));
  var fileLabel = el("span", { class: "dependency-file mono small", text: t("ui.renderDependencyNode.loadingDefinition") });
  var status = el("span", { class: "dependency-status muted small", text: t("ui.renderDependencyNode.loading") });
  row.appendChild(fileLabel);
  row.appendChild(status);
  li.appendChild(row);
  parent.appendChild(li);

  function makeLeaf(message, className) {
    status.className = "dependency-status muted small" + (className ? " " + className : "");
    status.textContent = message;
    toggle.hidden = true;
    toggle.disabled = true;
    if (children.parentNode) children.parentNode.removeChild(children);
  }

  var key = dependencyNodeKey(ref.kind, ref.name);
  if (ancestry.indexOf(key) >= 0) {
    fileLabel.textContent = "";
    makeLeaf("cycle detected", "dependency-warning");
    return;
  }
  if (depth >= 8) {
    fileLabel.textContent = "";
    makeLeaf(t("ui.deps.depthLimit"), "dependency-warning");
    return;
  }
  if (budget.count >= 24) {
    fileLabel.textContent = "";
    makeLeaf(t("ui.deps.nodeLimit"), "dependency-warning");
    return;
  }
  budget.count++;

  api("/api/" + ref.kind + "/" + encodeURIComponent(ref.name)).then(function (definition) {
    if (sequence !== state.detailSeq || !treeHost.isConnected) return;
    fileLabel.textContent = str(definition.file, t("ui.deps.fileUnknown"));

    var runtimeStopReason = null;
    var eventInfo = null;
    if (ref.kind === "triggers") {
      eventInfo = triggerEventInfo(definition);
      if (definition.enabled === false) {
        runtimeStopReason = t("ui.deps.stopsDisabled");
      } else if (eventInfo.known && !eventInfo.values.some(function (value) { return value.toLowerCase() === "chain"; })) {
        runtimeStopReason = t("ui.deps.stopsNoChain");
      } else {
        status.className = "dependency-status small dependency-valid";
        status.textContent = (eventInfo.known ? t("ui.renderDependencyNode.chain") : t("ui.renderDependencyNode.chainStatusUnknown"));
      }
    }

    // This is a configuration tree, not a prediction of the execution path. Keep showing known descendants even
    // below disabled/non-chain targets, while explicitly marking that runtime execution would stop at this node.
    var nestedRefs = linkedDefinitionRefs(definition, ref.kind);
    if (!nestedRefs.length) {
      if (runtimeStopReason) {
        makeLeaf(runtimeStopReason, "dependency-warning");
      } else {
        toggle.hidden = true;
        toggle.disabled = true;
        status.className += " dependency-leaf-status";
        if (status.textContent === "loading") status.textContent = t("ui.renderDependencyNode.leaf");
      }
      return;
    }

    toggle.disabled = false;
    toggle.removeAttribute("aria-hidden");
    toggle.textContent = "⌄";
    toggle.setAttribute("aria-expanded", "true");
    toggle.setAttribute("aria-label", t("ui.renderDependencyNode.collapse", { name: ref.name }));
    if (runtimeStopReason) {
      status.className = "dependency-status small dependency-warning";
      status.textContent = t("ui.renderDependencyNode.descendantsConfigurationOnly", { runtimeStopReason: runtimeStopReason });
    }
    children.hidden = false;
    li.appendChild(children);
    var nextAncestry = ancestry.concat([key]);
    nestedRefs.forEach(function (child) {
      renderDependencyNode(child, children, depth + 1, nextAncestry, budget, sequence, treeHost);
    });
  }).catch(function (error) {
    if (sequence !== state.detailSeq || !treeHost.isConnected) return;
    fileLabel.textContent = "";
    makeLeaf(error && error.status === 404 ? t("ui.deps.notFound") : t("ui.deps.unavailable"), "dependency-warning");
  });
}

// M10 fix B: a small, approximate renderer for the text formats the plugin supports, so a preview is labelled honestly
// as rendered or raw. It is presentation only: it never runs an action. MiniMessage basic colour/tag names and legacy
// '&'/'§' codes are mapped; anything it does not understand is left as plain text (the raw string stays available).
var MC_COLOURS = {
  black: "#000000", dark_blue: "#0000AA", dark_green: "#00AA00", dark_aqua: "#00AAAA",
  dark_red: "#AA0000", dark_purple: "#AA00AA", gold: "#FFAA00", gray: "#AAAAAA",
  dark_gray: "#555555", blue: "#5555FF", green: "#55FF55", aqua: "#55FFFF",
  red: "#FF5555", light_purple: "#FF55FF", yellow: "#FFFF55", white: "#FFFFFF"
};
var MC_LEGACY = {
  "0": "#000000", "1": "#0000AA", "2": "#00AA00", "3": "#00AAAA", "4": "#AA0000", "5": "#AA00AA",
  "6": "#FFAA00", "7": "#AAAAAA", "8": "#555555", "9": "#5555FF", "a": "#55FF55", "b": "#55FFFF",
  "c": "#FF5555", "d": "#FF55FF", "e": "#FFFF55", "f": "#FFFFFF"
};

var MC_NAME_ALIAS = { dark_grey: "dark_gray", grey: "gray" };
var MC_DECORATIONS = {
  bold: "bold", b: "bold", italic: "italic", i: "italic", em: "italic",
  underlined: "underline", u: "underline", strikethrough: "strike", st: "strike"
};

function mcColourOf(name) {
  name = String(name || "").trim().toLowerCase();
  if (MC_NAME_ALIAS[name]) name = MC_NAME_ALIAS[name];
  if (MC_COLOURS[name]) return MC_COLOURS[name];
  return /^#[0-9a-f]{6}$/.test(name) ? name : null;
}
function mcRgbToHex(rgb) {
  return "#" + rgb.map(function (v) {
    v = Math.max(0, Math.min(255, Math.round(v)));
    return (v < 16 ? "0" : "") + v.toString(16);
  }).join("");
}
function mcHexToRgb(hex) {
  return [parseInt(hex.substr(1, 2), 16), parseInt(hex.substr(3, 2), 16), parseInt(hex.substr(5, 2), 16)];
}
function mcGradientAt(stops, t) {
  if (stops.length === 1) return stops[0];
  t = Math.max(0, Math.min(1, t));
  var pos = t * (stops.length - 1);
  var i = Math.min(Math.floor(pos), stops.length - 2);
  var f = pos - i;
  var a = mcHexToRgb(stops[i]);
  var b = mcHexToRgb(stops[i + 1]);
  return mcRgbToHex([a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, a[2] + (b[2] - a[2]) * f]);
}
function mcRainbowAt(h) {
  h = ((h % 1) + 1) % 1;
  var x = h * 6;
  var i = Math.floor(x) % 6;
  var f = x - Math.floor(x);
  var q = 1 - f;
  var rgb = [[1, f, 0], [q, 1, 0], [0, 1, f], [0, q, 1], [f, 0, 1], [1, 0, q]][i];
  return mcRgbToHex([rgb[0] * 255, rgb[1] * 255, rgb[2] * 255]);
}

// Split a message into display lines the way the server shows it. Real line breaks and <newline>/<br> start a new line;
// each line is a list of segments {t, color, bold, italic, underline, strike}. Supports named/hex colours, <color:..>,
// <gradient:..>, <rainbow>, decorations, <reset> and legacy &/§ codes. Click/hover/font and other non-visual tags are
// dropped; placeholders such as %player_name% stay literal. It is presentation only and approximates the client.
function mcParseLines(raw) {
  var text = String(raw == null ? "" : raw).replace(/\r\n?/g, "\n");
  var tokens = [];
  var re = /(<\/?[a-zA-Z#!?_][^<>\n]*>)|((?:&|\u00a7)[0-9a-fk-orA-FK-OR])|(\n)/g;
  var last = 0;
  var m;
  while ((m = re.exec(text)) !== null) {
    if (m.index > last) tokens.push({ k: "text", v: text.slice(last, m.index) });
    last = re.lastIndex;
    if (m[1]) {
      var body = m[1].slice(1, -1).trim();
      var closing = body.charAt(0) === "/";
      if (closing) body = body.slice(1).trim();
      var selfClose = !closing && /\/$/.test(body);
      if (selfClose) body = body.slice(0, -1).trim();
      var parts = body.split(":");
      tokens.push({ k: "tag", name: parts[0].toLowerCase(), args: parts.slice(1), closing: closing });
    } else if (m[2]) tokens.push({ k: "legacy", v: m[2] });
    else tokens.push({ k: "nl" });
  }
  if (last < text.length) tokens.push({ k: "text", v: text.slice(last) });

  // Visible characters covered by the tag opened at tokens[from] (up to its matching close, or the end).
  function spanLength(from, name) {
    var depth = 1;
    var n = 0;
    for (var j = from + 1; j < tokens.length; j++) {
      var tk = tokens[j];
      if (tk.k === "text") n += tk.v.length;
      else if (tk.k === "tag" && tk.name === name) {
        depth += tk.closing ? -1 : 1;
        if (depth === 0) break;
      }
    }
    return n;
  }

  var lines = [[]];
  var stack = [];
  var legacy = null;
  var dec = { bold: false, italic: false, underline: false, strike: false };

  function resetAll() {
    stack = [];
    legacy = null;
    dec.bold = dec.italic = dec.underline = dec.strike = false;
  }
  function colourNow() {
    var top = stack[stack.length - 1];
    if (!top) return legacy;
    if (top.kind === "grad") return mcGradientAt(top.stops, top.total > 1 ? top.idx / (top.total - 1) : 0);
    if (top.kind === "rainbow") return mcRainbowAt((top.total > 0 ? top.idx / top.total : 0) * (top.reverse ? -1 : 1));
    return top.color;
  }
  function emit(str) {
    if (!str) return;
    var top = stack[stack.length - 1];
    var chunks = top && top.kind !== "solid" ? str.split("") : [str];
    chunks.forEach(function (chunk) {
      lines[lines.length - 1].push({
        t: chunk, color: colourNow(), bold: dec.bold, italic: dec.italic, underline: dec.underline, strike: dec.strike
      });
      stack.forEach(function (entry) { if (entry.kind !== "solid") entry.idx += chunk.length; });
    });
  }

  tokens.forEach(function (tok, index) {
    if (tok.k === "text") { emit(tok.v); return; }
    if (tok.k === "nl") { lines.push([]); return; }
    if (tok.k === "legacy") {
      var c = tok.v.slice(1).toLowerCase();
      if (MC_LEGACY[c]) { stack = []; legacy = MC_LEGACY[c]; dec.bold = dec.italic = dec.underline = dec.strike = false; }
      else if (c === "l") dec.bold = true;
      else if (c === "o") dec.italic = true;
      else if (c === "n") dec.underline = true;
      else if (c === "m") dec.strike = true;
      else if (c === "r") resetAll();
      return;
    }
    var name = tok.name;
    if (name === "newline" || name === "br") { if (!tok.closing) lines.push([]); return; }
    if (name === "reset") { if (!tok.closing) resetAll(); return; }
    if (name.charAt(0) === "!" && MC_DECORATIONS[name.slice(1)]) { dec[MC_DECORATIONS[name.slice(1)]] = false; return; }
    if (MC_DECORATIONS[name]) { dec[MC_DECORATIONS[name]] = !tok.closing; return; }
    if (tok.closing) {
      for (var i = stack.length - 1; i >= 0; i--) {
        if (stack[i].tag === name) { stack.splice(i, 1); break; }
      }
      return;
    }
    if (name === "gradient") {
      var stops = tok.args.map(mcColourOf).filter(Boolean);
      if (!stops.length) stops = ["#ffffff", "#000000"];
      stack.push({ kind: "grad", tag: name, stops: stops, total: spanLength(index, name), idx: 0 });
      return;
    }
    if (name === "rainbow") {
      stack.push({ kind: "rainbow", tag: name, reverse: tok.args.indexOf("!") >= 0, total: spanLength(index, name), idx: 0 });
      return;
    }
    var colour = (name === "color" || name === "colour" || name === "c") ? mcColourOf(tok.args[0]) : mcColourOf(name);
    if (colour) stack.push({ kind: "solid", tag: name, color: colour });
  });
  return lines;
}

function mcAppendSegments(host, segs) {
  segs.forEach(function (seg) {
    var span = el("span", { text: seg.t });
    if (seg.color) span.style.color = seg.color;
    if (seg.bold) span.style.fontWeight = "bold";
    if (seg.italic) span.style.fontStyle = "italic";
    var deco = [];
    if (seg.underline) deco.push("underline");
    if (seg.strike) deco.push("line-through");
    if (deco.length) span.style.textDecoration = deco.join(" ");
    host.appendChild(span);
  });
}

function renderMinecraftText(raw) {
  var wrap = el("span", { class: "mc-preview" });
  mcParseLines(raw).forEach(function (segs, i) {
    if (i) wrap.appendChild(document.createTextNode("\n"));
    mcAppendSegments(wrap, segs);
  });
  return wrap;
}

function extraFields(fields) {
  var wrap = el("div", { class: "extras" }, [el("h3", { text: t("ui.extraFields.otherFieldsKeptAs") })]);
  fields.forEach(function (field) {
    wrap.appendChild(el("p", { class: "muted mono small", text: field.key + ": " + field.value }));
  });
  return wrap;
}

// M10d: the pending-changes banner. It is shown whenever the server reports an open detached draft, so the operator can
// always review and apply it. The browser never writes a file; Review and Confirm invoke the server-side shared apply pipeline.
function renderDraftPanel() {
  var panel = document.getElementById("draft-panel");
  if (!panel) return;
  panel.textContent = "";
  syncConfigsDraftLock();
  if (!state.draft) {
    panel.classList.add("hidden");
    syncBannerOffset();
    // M19c: the draft diff panel has nothing left to show; close it directly rather than looping back through
    // renderDraftPanel (this branch) via closeDraftDiffPanel.
    if (state.draftDiffOpen) {
      state.draftDiffOpen = false;
      state.draftDiffSeq++;
      var diffPanel = document.getElementById("draft-diff-panel");
      if (diffPanel) diffPanel.classList.remove("open");
    }
    return;
  }
  panel.classList.remove("hidden");
  panel.appendChild(el("div", { class: "draft-info" }, [
    el("span", { class: "badge warn", text: t("ui.renderDraftPanel.pendingDraft") }),
    el("span", { class: "mono draft-file", text: state.draft.file, title: state.draft.file }),
    el("span", { class: "muted small", text: t("ui.renderDraftPanel.rev", { revision: state.draft.revision, draft: state.draft.state }) })
  ]));
  // Compact: Discard is an icon button (its name stays in the tooltip and the accessible name); one button opens and
  // closes the review panel, which holds the diff, the validation and Confirm & apply.
  var discardButton = compactIconButton("trash", t("ui.renderDraftPanel.discard"), discard, "danger");
  discardButton.classList.add("draft-discard");
  var reviewToggle = el("button", {
    type: "button",
    class: "primary btn-sm draft-review-toggle",
    "aria-expanded": String(!!state.draftDiffOpen),
    "aria-controls": "draft-diff-panel",
    onclick: toggleDraftDiffPanel
  }, [explorerActionIcon("review"), el("span", { text: t("ui.renderDraftPanel.reviewApply") })]);
  panel.appendChild(el("div", { class: "draft-actions" }, [discardButton, reviewToggle]));
  syncBannerOffset();
  // M19c: the panel's own diff is refreshed from the same draft mutation this bar already redraws for — on open and
  // on every subsequent save while it stays open, never while collapsed and never on a timer (decision 2).
  refreshDraftDiffPanel();
}

// M19c: a persistent, collapsible right-hand panel showing the pending draft's diff beside the still-interactive
// Explorer/Detail columns, instead of only the full-page Review & apply view (docs/M19_WEDITOR_GITHUB_UI_SCOPE.md).
// Validation and the apply/confirm step stay on the full page only — this panel's own "Review & apply" opens it.
function toggleDraftDiffPanel() {
  if (state.draftDiffOpen) closeDraftDiffPanel();
  else openDraftDiffPanel();
}

function openDraftDiffPanel() {
  if (!state.draft) return;
  showReviewPanel();
  review();
  var panel = document.getElementById("draft-diff-panel");
  var closeButton = panel && panel.querySelector(".draft-diff-panel-close");
  if (closeButton) closeButton.focus();
}

function closeDraftDiffPanel() {
  hideReview();
}

// The review lives in the right-hand panel (#review-host is inside it): opening it never moves or hides the
// Explorer/Detail panes, so an edit in progress there is never disturbed.
function showReviewPanel() {
  state.draftDiffOpen = true;
  var panel = document.getElementById("draft-diff-panel");
  if (panel) panel.classList.add("open");
  syncReviewToggle();
}

function syncReviewToggle() {
  var toggle = document.querySelector("#draft-panel .draft-review-toggle");
  if (toggle) toggle.setAttribute("aria-expanded", String(!!state.draftDiffOpen));
}

// Called after every full renderDraftPanel redraw (so after every draft mutation, and on open/close); a no-op
// while the panel is collapsed or there is no draft, which is what keeps this off a timer and off every keystroke.
var draftDiffRefreshQueued = false;
function refreshDraftDiffPanel() {
  // the one-time console code view stays put until it is closed; only the review itself follows the draft
  if (!state.draftDiffOpen || !state.draft || state.reviewMode !== "review") return;
  // one draft save can redraw the draft bar more than once in a row; those redraws share one refetch
  if (draftDiffRefreshQueued) return;
  draftDiffRefreshQueued = true;
  setTimeout(function () {
    draftDiffRefreshQueued = false;
    if (state.draftDiffOpen && state.draft && state.reviewMode === "review") review(true);
  }, 0);
}

function discard() {
  showConfirmDialog({
    title: t("ui.discard.discardPendingDraft"),
    message: t("ui.discard.allEditsHaveNot"),
    confirmLabel: t("ui.discard.discardDraft"),
    cancelLabel: t("ui.discard.keepDraft"),
    danger: true,
    onConfirm: discardDraft
  });
}

function discardDraft() {
  api("/api/draft/discard", { method: "POST", body: {} }).then(function () {
    state.awaitingConsoleApply = false;
    if (state.draft && state.draft.name) clearRecoveryScope(definitionScope(state.draft.kind || "", state.draft.name));
    state.draft = null;
    state.enabledOverrides = Object.create(null);
    renderDraftPanel();
    hideReview();
    loadList();
    refreshDetail();
  }).catch(fail);
}

/**
 * The review of the pending draft sits above the editor; a Wiki, Backups or Configs page open at the same time would
 * share the screen with it (and the Explorer stays hidden behind them), so they close first. The draft diff panel
 * (M19c) shows a subset of the same information, so the full page closes it too rather than showing both at once.
 */
function leavePanelsForReview() {
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
  if (state.configsOpen) hideConfigs();
}

function hideReview() {
  state.reviewSeq++;
  state.reviewOpen = false;
  state.reviewMode = null;
  state.draftDiffOpen = false;
  var panel = document.getElementById("draft-diff-panel");
  if (panel) panel.classList.remove("open");
  syncReviewToggle();
  saveWorkspace();
  var host = document.getElementById("review-host");
  if (!host) return;
  host.classList.add("hidden");
  host.textContent = "";
}

// quiet: a refresh after a draft save while the panel is open — no validation toasts, and a failed load says so in
// the panel instead of failing the page.
function review(quiet) {
  var requestSeq = ++state.reviewSeq;
  var scroller = document.getElementById("draft-diff-panel-body");
  if (scroller && state.draftDiffOpen) scroller.setAttribute("aria-busy", "true");
  api("/api/draft/review").then(function (result) {
    if (requestSeq !== state.reviewSeq) return;
    if (scroller) scroller.removeAttribute("aria-busy");
    if (result.message && !result.name) { hideReview(); toast(serverMessage(result), "error"); return; }
    renderReview(result, quiet === true);
  }).catch(function (error) {
    if (requestSeq !== state.reviewSeq) return;
    if (scroller) scroller.removeAttribute("aria-busy");
    if (quiet === true && !(error && error.status === 401)) {
      var host = document.getElementById("review-host");
      if (host) { host.classList.remove("hidden"); host.textContent = ""; host.appendChild(el("p", { class: "muted", text: t("ui.draftDiffPanel.couldNotLoad") })); }
      return;
    }
    fail(error);
  });
}

// The review step: the semantic diff, the exact text diff and the validation, each parser message linked to the
// definition/field it came from. Confirm & apply sends only an acknowledgement; the server mints/consumes its one-time code internally and uses the shared save/backup/reload/rollback path.
// M19c: the head (title, source, revision) and the diff (semantic changes + exact text diff) are shared between
// the full Review & apply page and the persistent draft diff panel, so the two can never disagree — not a second
// implementation of either.
// The detail head's Export buttons: icon-only, the label as accessible name and the hint as tooltip.
function exportIconButton(id, iconName, label, hint, onClick) {
  var button = compactIconButton(iconName, label, onClick);
  button.id = id;
  button.title = hint || label;
  return button;
}

function renderReviewHead(review) {
  return el("div", { class: "detail-head" }, [
    el("h2", { text: t("ui.renderReview.review", { name: review.name }) }),
    el("span", { class: "badge src-" + cls(review.origin), text: t("ui.detail.source", { origin: str(review.origin, t("ui.common.unknown")) }) }),
    el("span", { class: "badge", text: t("ui.renderReview.rev", { revision: review.revision }) })
  ]);
}

function renderReviewDiff(review) {
  var frag = document.createDocumentFragment();
  var diff = review.diff || { changes: [], lines: [] };
  frag.appendChild(el("h3", { text: t("ui.renderReview.changes", { summary: (diff.summary || "") }) }));
  var changes = el("ul", { class: "changes" });
  (diff.changes || []).forEach(function (change) {
    changes.appendChild(el("li", { class: "change-" + cls(str(change.kind, "changed")).toLowerCase() }, [
      el("span", { class: "badge", text: reviewChangeKind(change.kind) }),
      el("span", { class: "mono", text: change.path }),
      el("span", { class: "muted mono small", text: (diagText(change.beforeText, change.before) || "—") + " → " + (diagText(change.afterText, change.after) || "—") })
    ]));
  });
  if (!(diff.changes || []).length) changes.appendChild(el("li", { class: "muted", text: t("ui.renderReview.noSemanticChanges") }));
  frag.appendChild(changes);

  if ((diff.changes || []).length) {
    // The same diff box as a Backups snapshot: a heading with the +added/−removed line count, then tinted "op text" rows.
    var lineDiff = renderLineDiff(diff.changes);
    var diffHead = el("div", { class: "backup-changes-head" }, [el("h3", { text: t("ui.renderReview.exactDiff") })]);
    if (lineDiff.added || lineDiff.removed) {
      diffHead.appendChild(diffStat(lineDiff.added, lineDiff.removed));
    }
    frag.appendChild(diffHead);
    frag.appendChild(lineDiff.box);
  } else if ((diff.lines || []).length) {
    frag.appendChild(el("h3", { text: t("ui.renderReview.exactDiff") }));
    var diffBox = el("pre", { class: "diff mono" });
    diff.lines.forEach(function (line, index) {
      var mark = String(line).charAt(0);
      var kind = mark === "+" ? " diff-add" : (mark === "-" ? " diff-del" : (mark === "@" ? " diff-hunk" : ""));
      var shown = diagText((diff.lineTexts || [])[index], String(line));
      diffBox.appendChild(el("span", { class: "diff-line" + kind, text: shown || " " }));
    });
    frag.appendChild(diffBox);
  }
  return frag;
}

// A line diff of each change, drawn like the Backups snapshot diff: removed lines "- " in red, added lines "+ " in green,
// unchanged lines of a multi-line value (a MiniMessage message, say) as context, one "@@ path @@" row per change. The
// server's summary lines put a whole multi-line value on one "~ path: before -> after" line, which hides what changed.
function diffValueLines(text, value) {
  var shown = diagText(text, value);
  if (shown === null || shown === undefined) shown = value === null || value === undefined ? "" : String(value);
  return String(shown).replace(/\r\n?/g, "\n").split("\n");
}

function diffLineOps(before, after) {
  var n = before.length, m = after.length, ops = [];
  if (n * m > 250000) { // too large to align: show it all as removed, then added
    before.forEach(function (line) { ops.push(["-", line]); });
    after.forEach(function (line) { ops.push(["+", line]); });
    return ops;
  }
  var lcs = [], i, j;
  for (i = 0; i <= n; i++) { lcs.push(new Array(m + 1).fill(0)); }
  for (i = n - 1; i >= 0; i--) {
    for (j = m - 1; j >= 0; j--) {
      lcs[i][j] = before[i] === after[j] ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
    }
  }
  i = 0; j = 0;
  while (i < n && j < m) {
    if (before[i] === after[j]) { ops.push([" ", before[i]]); i++; j++; }
    else if (lcs[i + 1][j] >= lcs[i][j + 1]) { ops.push(["-", before[i]]); i++; }
    else { ops.push(["+", after[j]]); j++; }
  }
  for (; i < n; i++) ops.push(["-", before[i]]);
  for (; j < m; j++) ops.push(["+", after[j]]);
  return ops;
}

// The "+added −removed" line count beside a diff heading (Review and Backups). A plain span cannot carry an
// aria-label, so screen readers get the sentence as offscreen text and skip the terse visible numbers.
function diffStat(added, removed) {
  return el("span", { class: "backup-diff-stat mono" }, [
    el("span", { class: "add", "aria-hidden": "true", text: "+" + added }),
    el("span", { class: "del", "aria-hidden": "true", text: "−" + removed }),
    el("span", { class: "offscreen", text: t("ui.renderBackupPreview.linesAddedLinesRemoved", { added: added, removed: removed }) })
  ]);
}

function renderLineDiff(changes) {
  var box = el("pre", { class: "diff mono" });
  var added = 0, removed = 0;
  function row(kind, text) { box.appendChild(el("span", { class: "diff-line" + kind, text: text })); }
  changes.forEach(function (change) {
    var kind = String(change.kind || "CHANGED").toUpperCase();
    var before = kind === "ADDED" ? [] : diffValueLines(change.beforeText, change.before);
    var after = kind === "REMOVED" ? [] : diffValueLines(change.afterText, change.after);
    row(" diff-hunk", "@@ " + change.path + " @@");
    var ops = diffLineOps(before, after);
    // Keep three unchanged lines around each change and fold longer unchanged runs into one row.
    var keep = ops.map(function (op, index) {
      if (op[0] !== " ") return true;
      for (var k = Math.max(0, index - 3); k <= Math.min(ops.length - 1, index + 3); k++) { if (ops[k][0] !== " ") return true; }
      return false;
    });
    var folded = 0;
    function flushFold() {
      if (folded) row(" diff-fold", "⋯ " + tn("ui.renderReview.unchangedLines", folded));
      folded = 0;
    }
    ops.forEach(function (op, index) {
      if (!keep[index]) { folded++; return; }
      flushFold();
      if (op[0] === "+") added++; else if (op[0] === "-") removed++;
      row(op[0] === "+" ? " diff-add" : (op[0] === "-" ? " diff-del" : ""), op[0] + " " + op[1]);
    });
    flushFold();
  });
  return { box: box, added: added, removed: removed };
}

function renderReview(review, quiet) {
  if (!quiet) leavePanelsForReview();
  state.reviewOpen = true;
  state.reviewMode = "review";
  showReviewPanel();
  saveWorkspace();
  var host = document.getElementById("review-host");
  var scroller = document.getElementById("draft-diff-panel-body");
  var keepScroll = quiet && scroller ? scroller.scrollTop : 0;
  host.textContent = "";
  host.classList.remove("hidden");
  host.appendChild(renderReviewHead(review));
  host.appendChild(el("p", { class: "muted mono", text: review.file }));
  if (review.needsConfirmation) {
    host.appendChild(el("p", { class: "warning", text: t("ui.renderReview.draftContainsPrivilegedConsole", { command: "/velocityconduit weditor apply <code> confirm" }) }));
  }

  var validation = review.validation || { ok: false, feedback: [] };
  host.appendChild(el("h3", { text: t("ui.renderReview.validation") }));
  var vhost = el("div", { class: "validation " + (validation.ok ? "ok" : "error") });
  var rows = validation.feedback || [];
  if (!rows.length) vhost.appendChild(el("div", { text: (validation.ok ? t("ui.renderReview.noParserErrors") : t("ui.renderReview.noDetails")) }));
  rows.forEach(function (row) {
    var where = [];
    if (row.definition) where.push(row.definition);
    if (row.where) where.push(row.where);
    if (row.file) where.push(row.file);
    var prefix = where.length ? " (" + where.join(" · ") + ")" : "";
    vhost.appendChild(el("div", { class: "mono small", text: "[" + row.level + "] " + feedbackDetail(row) + prefix }));
  });
  host.appendChild(vhost);
  if (!quiet) showValidationToasts(validation, { definition: review.name, file: review.file, area: "Review validation" });

  host.appendChild(renderReviewDiff(review));

  var hasEffectiveChanges = reviewHasEffectiveChanges(review);
  if (!hasEffectiveChanges) {
    host.appendChild(el("p", {
      class: "no-changes-notice",
      role: "status",
      text: t("ui.renderReview.noChangesDetectedConfirm")
    }));
  }
  var confirmButton = el("button", { type: "button", class: "primary apply-commit", text: t("ui.renderReview.confirmApply"), onclick: function () { confirmApply(review); } });
  if (!validation.ok || !hasEffectiveChanges) confirmButton.disabled = true;
  host.appendChild(el("p", { class: "muted small", text: t("ui.renderReview.confirmApplyWritesEdits") }));
  // the actions come last so they can stick to the bottom of the panel while the diff scrolls above them
  host.appendChild(el("div", { class: "apply-actions" }, [
    el("button", { type: "button", class: "link", text: t("ui.renderReview.close"), onclick: hideReview }),
    confirmButton
  ]));
  if (scroller) scroller.scrollTop = keepScroll;
}

// One in-page confirmation used everywhere instead of the browser-native confirm(): focus is trapped, Escape and a
// click on the backdrop cancel, and the safe choice (Cancel) has the initial focus.
function showConfirmDialog(opts) {
  if (document.getElementById("confirm-overlay-host")) return;

  var previousFocus = document.activeElement;
  var overlay = null;
  var dialog = null;

  function close(restoreFocus) {
    document.removeEventListener("keydown", handleKeydown);
    if (overlay && overlay.parentNode) overlay.parentNode.removeChild(overlay);
    if (restoreFocus !== false && previousFocus && document.body.contains(previousFocus)
        && typeof previousFocus.focus === "function") previousFocus.focus();
  }

  function handleKeydown(event) {
    if (event.key === "Escape") {
      event.preventDefault();
      close(true);
      return;
    }
    if (event.key !== "Tab" || !dialog) return;
    var focusable = Array.prototype.slice.call(dialog.querySelectorAll(
      "button:not(:disabled), [href], input:not(:disabled), select:not(:disabled), textarea:not(:disabled), [tabindex]:not([tabindex='-1'])"
    ));
    if (!focusable.length) {
      event.preventDefault();
      return;
    }
    var first = focusable[0];
    var last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }

  var cancelButton = el("button", {
    type: "button", class: "link", text: opts.cancelLabel || t("ui.common.cancel"),
    onclick: function () { close(true); }
  });
  var continueButton = el("button", {
    type: "button", class: "primary" + (opts.danger ? " danger" : ""), text: opts.confirmLabel || t("ui.common.continue"),
    onclick: function () {
      close(false);
      if (typeof opts.onConfirm === "function") opts.onConfirm();
    }
  });

  var dialogChildren = [
    el("h2", { id: "confirm-dialog-title", text: opts.title || t("ui.common.confirm") }),
    el("p", { id: "confirm-dialog-message", text: opts.message || "" })
  ];
  if (opts.content) dialogChildren.push(opts.content);
  dialogChildren.push(el("div", { class: "apply-actions" }, [cancelButton, continueButton]));
  dialog = el("div", {
    class: "confirm-dialog",
    role: "dialog",
    "aria-modal": "true",
    "aria-labelledby": "confirm-dialog-title",
    "aria-describedby": "confirm-dialog-message"
  }, dialogChildren);

  overlay = el("div", { id: "confirm-overlay-host", class: "confirm-overlay" }, [dialog]);
  overlay.addEventListener("click", function (event) {
    if (event.target === overlay) close(true);
  });
  dialog.addEventListener("click", function (event) { event.stopPropagation(); });
  document.body.appendChild(overlay);
  document.addEventListener("keydown", handleKeydown);
  if (opts.initialFocus && typeof opts.initialFocus.focus === "function") opts.initialFocus.focus();
  else cancelButton.focus();
}

function showApplyConfirmation(onContinue) {
  showConfirmDialog({
    title: t("ui.showApplyConfirmation.confirmChange"),
    message: t("ui.showApplyConfirmation.appliesReviewedYamlChanges"),
    confirmLabel: t("ui.showApplyConfirmation.continue"),
    onConfirm: onContinue
  });
}

// Dirty state is marked only after a real input/change event. This avoids false discard prompts from autofill,
// browser-controlled form values or newly rendered controls whose DOM default value is not a user edit.
function syncUnsavedInputMarker(input) {
  if (!input || !input.matches || !input.matches("input, select, textarea")) return;
  var changed = false;
  if (input.type === "checkbox" || input.type === "radio") {
    changed = input.checked !== input.defaultChecked;
  } else if (input.tagName === "SELECT") {
    for (var i = 0; i < input.options.length; i++) {
      if (input.options[i].selected !== input.options[i].defaultSelected) { changed = true; break; }
    }
  } else {
    changed = input.value !== input.defaultValue;
  }
  if (changed) input.setAttribute("data-unsaved-input", "true");
  else input.removeAttribute("data-unsaved-input");
}

// M13F F8: dirty input preservation. A re-render (a saved field, a type change, a conflict reload) rebuilds a form
// from the server's committed Draft; text the person typed and has not saved must not vanish with it. Before a form is
// rebuilt its unsaved controls are captured by id, and after it is rebuilt they are put back and marked, so the page
// always shows two different things: the committed Draft (the control's own baseline) and the local, unsaved text.
function captureUnsavedInputs(root) {
  var saved = {};
  if (!root || !root.querySelectorAll) return saved;
  Array.prototype.forEach.call(root.querySelectorAll("[data-unsaved-input='true']"), function (control) {
    syncUnsavedInputMarker(control);
    if (control.getAttribute("data-unsaved-input") !== "true" || !control.id || control.hasAttribute("data-no-recovery")) return;
    saved[control.id] = (control.type === "checkbox" || control.type === "radio") ? control.checked : control.value;
  });
  return saved;
}

// Puts captured text back into the controls that exist again and removes what it restored from `saved`, so a later
// asynchronous panel can restore the rest. A control whose committed value now equals the typed text is not dirty.
function restoreUnsavedInputs(root, saved) {
  var restored = 0;
  if (!root || !root.querySelectorAll || !saved) return restored;
  Array.prototype.forEach.call(root.querySelectorAll("input[id], textarea[id], select[id]"), function (control) {
    if (!Object.prototype.hasOwnProperty.call(saved, control.id) || control.disabled) return;
    var value = saved[control.id];
    delete saved[control.id];
    if (control.type === "checkbox" || control.type === "radio") control.checked = !!value;
    else control.value = value;
    syncUnsavedInputMarker(control);
    if (control.getAttribute("data-unsaved-input") === "true") {
      var holder = control.closest ? control.closest("details") : null;
      if (holder) holder.open = true;
      control.classList.add("unsaved-input");
      control.title = t("ui.restoreUnsavedInputs.typedHereNotDraft");
      if (typeof scheduleAutoGrow === "function" && control.tagName === "TEXTAREA") scheduleAutoGrow(control);
      if (control.hasAttribute("data-recover-commit")) control.dispatchEvent(new Event("change", { bubbles: true }));
      restored++;
    }
  });
  return restored;
}

// Drops the unsaved marker (and the typed text) of the controls in a host, back to their committed baseline.
function discardUnsavedInputs(root) {
  if (!root || !root.querySelectorAll) return;
  Array.prototype.forEach.call(root.querySelectorAll("[data-unsaved-input='true']"), function (control) {
    if (control.type === "checkbox" || control.type === "radio") control.checked = control.defaultChecked;
    else control.value = control.defaultValue;
    control.removeAttribute("data-unsaved-input");
    control.classList.remove("unsaved-input");
  });
}

// Text carried over from a rebuilt detail waits per editor host until that host is drawn again.
function mergeCarriedInputs(carried, hostId) {
  var waiting = state.carriedInputs && state.carriedInputs[hostId];
  if (waiting) Object.keys(waiting).forEach(function (id) { if (!(id in carried)) carried[id] = waiting[id]; });
  return carried;
}

function consumeCarriedInputs(hostId) {
  if (state.carriedInputs) delete state.carriedInputs[hostId];
}

function reportRestoredInputs(count) {
  if (count > 0) toast(tn("ui.unsaved.kept", count), "info", null, "unsaved");
}

// Text typed into a form but not yet saved to the draft lives only in the page.
function hasUnsavedInput() {
  var detail = document.getElementById("detail");
  if (!detail || !state.session) return false;

  // Re-check marked controls against their current baseline before prompting. A stale marker can survive a
  // programmatic value reset in a reused form, and must not make an untouched definition look dirty.
  var marked = detail.querySelectorAll("[data-unsaved-input='true']");
  for (var i = 0; i < marked.length; i++) {
    syncUnsavedInputMarker(marked[i]);
    if (marked[i].getAttribute("data-unsaved-input") === "true") return true;
  }
  return false;
}

function guardUnsaved(proceed) {
  if (!hasUnsavedInput()) { proceed(); return; }
  showConfirmDialog({
    title: t("ui.guardUnsaved.discardUnsavedInput"),
    message: t("ui.guardUnsaved.youHaveTypedValues"),
    confirmLabel: t("ui.guardUnsaved.discardContinue"),
    cancelLabel: t("ui.guardUnsaved.keepEditing"),
    danger: true,
    onConfirm: function () { clearRecoveryScope(recoveryScopeKey()); proceed(); }
  });
}

function reviewHasEffectiveChanges(reviewData) {
  var diff = reviewData && reviewData.diff;
  if (!diff) return false;
  if (Array.isArray(diff.changes)) return diff.changes.length > 0;
  return Number(diff.added || 0) + Number(diff.removed || 0) + Number(diff.changed || 0) > 0;
}

function confirmApply(reviewData) {
  if (!reviewData || !reviewData.validation || !reviewData.validation.ok) {
    toast(t("ui.confirmApply.fixValidationErrorsBefore"), "error");
    return;
  }
  if (!reviewHasEffectiveChanges(reviewData)) {
    toast(t("ui.confirmApply.thereNoConfigurationChanges"), "info");
    return;
  }
  if (reviewData.needsConfirmation) {
    showApplyConfirmation(function () { submitApplyRequest(reviewData); });
    return;
  }
  submitApplyRequest(reviewData);
}

function submitApplyRequest(reviewData) {
  if (!reviewHasEffectiveChanges(reviewData)) {
    toast(t("ui.confirmApply.thereNoConfigurationChanges"), "info");
    return;
  }
  api("/api/draft/apply", {
    method: "POST",
    body: {
      confirmed: true,
      revision: reviewData.revision,
      kind: reviewData.kind,
      name: reviewData.name,
      target: reviewData.file
    }
  }).then(function (body) {
    if (!body.applied) {
      toast(serverMessage(body, t("ui.apply.failed")), "error");
      return;
    }

    var message = t("ui.apply.applied", { target: str(body.target, t("ui.apply.configuration")) });
    if (body.backup) message += t("ui.setDefinitionEnabled.backup", { backup: body.backup });
    state.awaitingConsoleApply = false;
    clearRecoveryScope(definitionScope(reviewData.kind || "", reviewData.name || ""));
    state.draft = null;
    state.enabledOverrides = Object.create(null);
    hideReview();
    renderDraftPanel();
    loadList();
    refreshDetail();
    toast(t("ui.submitApplyRequest.youCanContinueEditing", { message: message }), "info");
  }).catch(function (error) {
    var body = error && error.body;
    if (error && error.status === 409 && body && body.needsConfirmation) {
      renderConsoleConfirm(body);
      return;
    }
    if (error && error.status === 409) {
      toast(t("ui.submitApplyRequest.draftChangedSinceReview"), "error");
      review();
    } else {
      fail(error);
    }
  });
}

// A draft with privileged console/backend actions is never applied from the browser. The server returns a one-time apply code; the
// operator runs the confirm form in the console or chat. Shown in place of the Review panel with a copy shortcut.
function renderConsoleConfirm(body) {
  leavePanelsForReview();
  state.reviewMode = "console";
  showReviewPanel();
  var deletingFile = body && body.needsConsoleConfirmation === true;
  state.awaitingConsoleApply = !deletingFile;
  var host = document.getElementById("review-host");
  host.textContent = "";
  host.classList.remove("hidden");
  host.appendChild(el("h2", { text: t("ui.renderConsoleConfirm.consoleConfirmationRequired") }));
  host.appendChild(el("p", { class: "muted", text: serverMessage(body, t("ui.apply.needsConsole")) }));
  var command = str(body.command, "/velocityconduit weditor apply " + str(body.code, "") + " confirm");
  host.appendChild(el("pre", { class: "mono", text: command }));
  if (body && body.restored === true) host.appendChild(el("p", { class: "muted small", text: t("ui.renderConsoleConfirm.restored") }));
  var actions = [
    el("button", { type: "button", class: "primary", text: t("ui.renderConsoleConfirm.copyCommand"), onclick: function () { copyText(command); } }),
    el("button", { type: "button", class: "link", text: (deletingFile ? t("ui.renderConsoleConfirm.refreshFileList") : t("ui.renderReview.close")), onclick: function () {
      hideReview();
      if (deletingFile) loadList();
    } })
  ];
  host.appendChild(el("p", { class: "muted small", text: (deletingFile ? t("ui.renderConsoleConfirm.fileRemainsUnchangedUntil") : t("ui.renderConsoleConfirm.draftStaysOpenUntil")) }));
  host.appendChild(el("div", { class: "apply-actions" }, actions.reverse()));
  var consoleScroller = document.getElementById("draft-diff-panel-body");
  if (consoleScroller) consoleScroller.scrollTop = 0;
}

// navigator.clipboard only exists in secure contexts, so plain-http LAN access needs the textarea fallback.
function copyText(text) {
  function legacy() {
    var area = el("textarea", { class: "offscreen", "aria-hidden": "true" });
    area.value = text;
    document.body.appendChild(area);
    area.select();
    var ok = false;
    try { ok = document.execCommand("copy"); } catch (e) { ok = false; }
    document.body.removeChild(area);
    toast((ok ? t("ui.copyText.copied") : t("ui.copyText.copyFailedSelectCommand")), ok ? "info" : "error");
  }
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text).then(function () { toast(t("ui.copyText.copied"), "info"); }, legacy);
  } else {
    legacy();
  }
}

// Central error view for the detail pane. 401 returns to the gate; an error without a kind is a render or data bug here,
// so it is logged and shown generically rather than leaking a raw JS exception message.
function handle(error, retry) {
  if (error && error.status === 401) { gateT("gate.expired"); return; }
  var message = (error && error.kind ? error.message : t("ui.handle.serverSentDataPage"));
  if (!error || !error.kind) console.error(error);
  var detail = document.getElementById("detail");
  state.pendingDetailScroll = false;
  detail.textContent = "";
  detail.appendChild(errorBox(message, retry));
}

// ---- M13b: built-in offline Wiki ----------------------------------------------------------------
// Pages are authored in docs/wiki/<locale>/<id>.md, packaged into the plugin JAR and served from this origin, so the Wiki
// needs no Internet access. The index (docs/wiki/index.json) lists every subject area, including the reference articles
// that are planned for a later release. Markdown is rendered by a small allow-listed renderer that only ever creates DOM
// nodes with textContent: raw HTML in a page is shown as text, and only https/http and in-Wiki links become links.
// Opening, searching or copying from a page never runs an action or changes a file.
var WIKI_PAGE_ID = /^[a-z0-9]+(?:-[a-z0-9]+){0,7}$/;
var WIKI_INDEX_PAGE = "index";
var WIKI_DEFAULT_PAGE = "overview";
var WIKI_MAX_PAGE_CHARS = 64 * 1024;
var WIKI_MAX_LINES = 2000;
var wiki = { index: null, indexPromise: null, pages: Object.create(null), page: WIKI_DEFAULT_PAGE, anchor: null, query: "", seq: 0, searchTimer: null, navOpen: false };

function sanitizeWikiPageId(raw) {
  var id = typeof raw === "string" ? raw : "";
  return id === WIKI_INDEX_PAGE || WIKI_PAGE_ID.test(id) ? id : null;
}

// Page and group titles live in the language files (wiki.page.<id>.title / .summary, wiki.group.<id>), so a language
// file translates the Wiki index too. A page without a title message falls back to English, then to readable words.
function wikiPageTitle(page) {
  return i18nLookup("wiki.page." + page.id + ".title") === null ? humanizeI18nKey(page.id) : t("wiki.page." + page.id + ".title");
}
function wikiPageSummary(page) { return i18nLookup("wiki.page." + page.id + ".summary") === null ? "" : t("wiki.page." + page.id + ".summary"); }
function wikiGroupTitle(group) {
  return i18nLookup("wiki.group." + group.id) === null ? humanizeI18nKey(group.id) : t("wiki.group." + group.id);
}

// A malformed entry is dropped rather than failing the whole Wiki.
function sanitizeWikiIndex(raw) {
  if (!raw || typeof raw !== "object" || !Array.isArray(raw.pages)) throw new Error("malformed wiki index");
  var groups = (Array.isArray(raw.groups) ? raw.groups : []).filter(function (group) {
    return group && typeof group.id === "string" && WIKI_PAGE_ID.test(group.id);
  });
  var seen = Object.create(null);
  var pages = raw.pages.filter(function (page) {
    if (!page || typeof page.id !== "string" || !WIKI_PAGE_ID.test(page.id) || seen[page.id]) return false;
    seen[page.id] = true;
    return true;
  }).map(function (page) {
    return {
      id: page.id, group: typeof page.group === "string" ? page.group : "",
      status: page.status === "planned" ? "planned" : "ready",
      source: page.source === "builtin-help" ? "builtin-help" : page.source === "registry" && isReferenceKind(page.kind) ? "registry" : "markdown",
      kind: page.source === "registry" && isReferenceKind(page.kind) ? page.kind : null
    };
  });
  return { groups: groups, pages: pages };
}

function loadWikiIndex() {
  if (wiki.index) return Promise.resolve(wiki.index);
  if (wiki.indexPromise) return wiki.indexPromise;
  wiki.indexPromise = fetch("/wiki/index.json", { credentials: "same-origin", headers: { Accept: "application/json" } })
    .then(function (response) { if (!response.ok) throw new Error("HTTP " + response.status); return response.json(); })
    .then(function (raw) { wiki.index = sanitizeWikiIndex(raw); wiki.indexPromise = null; return wiki.index; })
    .catch(function (error) { wiki.indexPromise = null; throw error; });
  return wiki.indexPromise;
}

function wikiPageEntry(id) {
  if (!wiki.index) return null;
  return wiki.index.pages.filter(function (page) { return page.id === id; })[0] || null;
}

function fetchWikiText(locale, id) {
  var key = locale + "/" + id;
  if (wiki.pages[key]) return wiki.pages[key];
  var request = fetch("/wiki/" + locale + "/" + id + ".md", { credentials: "same-origin", headers: { Accept: "text/markdown, text/plain" } })
    .then(function (response) {
      if (response.status === 404) return null;
      if (!response.ok) throw new Error("HTTP " + response.status);
      return response.text();
    })
    .then(function (text) { return text === null ? null : String(text).slice(0, WIKI_MAX_PAGE_CHARS); })
    .catch(function (error) { delete wiki.pages[key]; throw error; });
  wiki.pages[key] = request;
  return request;
}

// The active locale first; a page that is not translated yet falls back to English and says so.
function loadWikiPage(id) {
  var locale = I18N.locale;
  return fetchWikiText(locale, id).then(function (text) {
    if (text !== null) return { text: text, locale: locale, fallback: false };
    if (locale === DEFAULT_LOCALE) return null;
    return fetchWikiText(DEFAULT_LOCALE, id).then(function (english) {
      return english === null ? null : { text: english, locale: DEFAULT_LOCALE, fallback: true };
    });
  });
}

function wikiSlug(text) {
  var plain = String(text || "");
  try { plain = plain.normalize("NFD").replace(/[̀-ͯ]/g, ""); } catch (ignored) {}
  return plain.toLowerCase().replace(/đ/g, "d").replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "").slice(0, 64) || "section";
}

function wikiFold(text) {
  var plain = String(text || "").toLowerCase();
  try { plain = plain.normalize("NFD").replace(/[̀-ͯ]/g, ""); } catch (ignored) {}
  return plain.replace(/đ/g, "d");
}

function wikiLink(label, pageId, anchor) {
  var link = el("a", { href: "#", class: "wiki-link", text: label });
  link.addEventListener("click", function (event) {
    event.preventDefault();
    openWikiPage(pageId || wiki.page, anchor || null);
  });
  return link;
}

// Inline Markdown: `code`, **bold**, *emphasis* and [label](target). Everything else is literal text.
function renderWikiInline(text, parent) {
  var pattern = /`([^`]+)`|\*\*([^*]+)\*\*|\*([^*\s][^*]*)\*|\[([^\]]+)\]\(([^)\s]+)\)/g;
  var last = 0;
  var source = String(text || "");
  var match;
  while ((match = pattern.exec(source)) !== null) {
    if (match.index > last) parent.appendChild(document.createTextNode(source.slice(last, match.index)));
    if (match[1] !== undefined) parent.appendChild(el("code", { text: match[1] }));
    else if (match[2] !== undefined) parent.appendChild(el("strong", { text: match[2] }));
    else if (match[3] !== undefined) parent.appendChild(el("em", { text: match[3] }));
    else parent.appendChild(renderWikiHref(match[4], match[5]));
    last = pattern.lastIndex;
  }
  if (last < source.length) parent.appendChild(document.createTextNode(source.slice(last)));
  return parent;
}

function renderWikiHref(label, target) {
  if (/^https?:\/\/[^\s<>"']+$/i.test(target)) {
    // Supplementary only: the Wiki never needs an external page to complete a task.
    return el("a", { href: target, class: "wiki-external", target: "_blank", rel: "noopener noreferrer", text: label });
  }
  var local = /^([a-z0-9]+(?:-[a-z0-9]+){0,7})?(?:#([a-z0-9-]{1,64}))?$/.exec(target);
  if (local && (local[1] || local[2])) return wikiLink(label, local[1] || null, local[2] || null);
  // Anything else (javascript:, data:, relative file paths...) is shown as plain text, never as a link.
  return el("span", { class: "wiki-unlinked", text: label });
}

function wikiCodeBlock(lines) {
  var code = lines.join("\n");
  var copy = el("button", { type: "button", class: "link wiki-copy", text: t("wiki.copy"), "aria-label": t("wiki.copyAria") });
  copy.addEventListener("click", function () {
    // Copies text only; nothing is executed.
    var done = function () { toast(t("wiki.copied"), "success"); };
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(code).then(done, function () { toast(t("wiki.copyFailed"), "error"); });
    } else {
      toast(t("wiki.copyFailed"), "error");
    }
  });
  return el("div", { class: "wiki-code" }, [copy, el("pre", null, [el("code", { text: code })])]);
}

function wikiTableCells(line) {
  var body = line.trim().replace(/^\|/, "").replace(/\|$/, "");
  return body.split("|").map(function (cell) { return cell.trim(); });
}

// Block Markdown: headings (#, ##, ###), paragraphs, - and 1. lists, > notes, ``` fences and | tables.
function renderWikiMarkdown(text) {
  var fragment = document.createDocumentFragment();
  var lines = String(text || "").replace(/\r\n?/g, "\n").split("\n").slice(0, WIKI_MAX_LINES);
  var headings = [];
  var used = Object.create(null);
  var i = 0;
  function isBlockStart(line) {
    return /^#{1,3}\s/.test(line) || /^```/.test(line) || /^>\s?/.test(line) || /^\s*[-*]\s+/.test(line)
      || /^\s*\d+\.\s+/.test(line) || /^\|/.test(line.trim());
  }
  while (i < lines.length) {
    var line = lines[i];
    if (!line.trim()) { i++; continue; }
    var heading = /^(#{1,3})\s+(.*)$/.exec(line);
    if (heading) {
      var level = heading[1].length;
      var title = heading[2].trim();
      var slug = wikiSlug(title);
      if (used[slug]) { used[slug]++; slug += "-" + used[slug]; } else used[slug] = 1;
      var node = renderWikiInline(title, el("h" + (level + 1), { id: "wiki-h-" + slug, class: "wiki-heading", tabindex: "-1" }));
      if (level > 1) headings.push({ slug: slug, title: title, level: level });
      fragment.appendChild(node);
      i++;
      continue;
    }
    if (/^```/.test(line)) {
      var code = [];
      i++;
      while (i < lines.length && !/^```/.test(lines[i])) { code.push(lines[i]); i++; }
      i++;
      fragment.appendChild(wikiCodeBlock(code));
      continue;
    }
    if (/^>\s?/.test(line)) {
      var quote = [];
      while (i < lines.length && /^>\s?/.test(lines[i])) { quote.push(lines[i].replace(/^>\s?/, "")); i++; }
      fragment.appendChild(el("div", { class: "wiki-note", role: "note" }, [renderWikiInline(quote.join(" "), el("p"))]));
      continue;
    }
    if (/^\|/.test(line.trim()) && i + 1 < lines.length && /^\|?\s*:?-{3,}/.test(lines[i + 1].trim())) {
      var head = wikiTableCells(line);
      var table = el("table", { class: "wiki-table" });
      var headRow = el("tr");
      head.forEach(function (cell) { headRow.appendChild(renderWikiInline(cell, el("th", { scope: "col" }))); });
      table.appendChild(el("thead", null, [headRow]));
      var tbody = el("tbody");
      i += 2;
      while (i < lines.length && /^\|/.test(lines[i].trim())) {
        var row = el("tr");
        wikiTableCells(lines[i]).forEach(function (cell) { row.appendChild(renderWikiInline(cell, el("td"))); });
        tbody.appendChild(row);
        i++;
      }
      table.appendChild(tbody);
      fragment.appendChild(wikiTableWrap(table));
      continue;
    }
    var bullet = /^\s*[-*]\s+/.test(line);
    var numbered = /^\s*\d+\.\s+/.test(line);
    if (bullet || numbered) {
      var list = el(numbered ? "ol" : "ul", { class: "wiki-list" });
      var itemPattern = numbered ? /^\s*\d+\.\s+/ : /^\s*[-*]\s+/;
      while (i < lines.length && itemPattern.test(lines[i])) {
        list.appendChild(renderWikiInline(lines[i].replace(itemPattern, ""), el("li")));
        i++;
      }
      fragment.appendChild(list);
      continue;
    }
    var paragraph = [];
    while (i < lines.length && lines[i].trim() && !isBlockStart(lines[i])) { paragraph.push(lines[i].trim()); i++; }
    if (!paragraph.length) { paragraph.push(line.trim()); i++; }
    fragment.appendChild(renderWikiInline(paragraph.join(" "), el("p")));
  }
  return { fragment: fragment, headings: headings };
}

// M10e: the small built-in quick-start and legend now open as the Wiki. state.helpOpen keeps its name so saved
// workspaces and older checks still restore the same view.
function showHelp() {
   state.navigationSeq++;
   if (state.backupsOpen) hideBackups();
   if (state.configsOpen) hideConfigs();
   hideReview();
   state.helpOpen = true;
   syncWorkspaceTabs();
  updateAddButton();
  saveWorkspace();
  var host = document.getElementById("help-host");
  if (!host) return;
  host.classList.remove("hidden");
  hideColumns(true);
  renderWikiView();
}

function renderWikiView() {
  var host = document.getElementById("help-host");
  if (!host || !state.helpOpen) return;
  var seq = ++wiki.seq;
  host.textContent = "";
  host.appendChild(el("p", { class: "muted", role: "status", text: t("wiki.loading") }));
  loadWikiIndex().then(function () {
    if (seq !== wiki.seq || !state.helpOpen) return;
    renderWikiShell(host);
  }).catch(function (error) {
    if (seq !== wiki.seq || !state.helpOpen) return;
    console.warn("The Wiki index could not be loaded.", error);
    host.textContent = "";
    host.appendChild(errorBox(t("wiki.indexUnavailable"), function () { wiki.index = null; renderWikiView(); }));
  });
}

function renderWikiShell(host) {
  host.textContent = "";
  var layout = el("div", { class: "wiki" });
  var nav = el("aside", { class: "wiki-nav", "aria-label": t("wiki.navLabel") });
  var search = el("input", {
    id: "wiki-query", type: "search", class: "field-input", autocomplete: "off", maxlength: String(SEARCH_MAX_LENGTH),
    placeholder: t("wiki.searchPlaceholder"), "aria-label": t("wiki.searchLabel"), "aria-controls": "wiki-article"
  });
  search.value = wiki.query;
  search.addEventListener("input", function () {
    wiki.query = search.value.trim();
    clearTimeout(wiki.searchTimer);
    wiki.searchTimer = setTimeout(renderWikiArticle, 150);
  });
  search.addEventListener("keydown", function (event) {
    if (event.key === "Escape" && search.value) { event.preventDefault(); search.value = ""; wiki.query = ""; renderWikiArticle(); }
  });
  nav.appendChild(el("div", { class: "wiki-search" }, [search]));
  // M17b: on a narrow screen the page list folds behind one button that names the open page, so the article starts on
  // the first screen. On a wide screen the button is hidden (style.css) and the list is always shown.
  var toggle = el("button", { type: "button", class: "wiki-pages-toggle", id: "wiki-pages-toggle", "aria-controls": "wiki-pages", "aria-expanded": wiki.navOpen ? "true" : "false" }, [
    el("span", { class: "wiki-pages-label", text: t("wiki.pagesToggle") }),
    el("span", { class: "wiki-pages-current", id: "wiki-pages-current" })
  ]);
  toggle.addEventListener("click", function () { setWikiNavOpen(!wiki.navOpen); });
  nav.appendChild(toggle);
  var pagesHost = el("div", { class: "wiki-pages", id: "wiki-pages" });
  pagesHost.appendChild(el("ul", { class: "wiki-toc" }, [el("li", null, [wikiNavButton(WIKI_INDEX_PAGE, t("wiki.allPages"), null)])]));
  wiki.index.groups.forEach(function (group) {
    var pages = wiki.index.pages.filter(function (page) { return page.group === group.id; });
    if (!pages.length) return;
    pagesHost.appendChild(el("h3", { class: "wiki-nav-group", text: wikiGroupTitle(group) }));
    var list = el("ul", { class: "wiki-toc" });
    pages.forEach(function (page) {
      list.appendChild(el("li", null, [wikiNavButton(page.id, wikiPageTitle(page), page.status === "planned" ? t("wiki.planned") : null)]));
    });
    pagesHost.appendChild(list);
  });
  nav.appendChild(pagesHost);
  nav.classList.toggle("open", wiki.navOpen);
  layout.appendChild(nav);
  layout.appendChild(el("article", { id: "wiki-article", class: "wiki-article", tabindex: "-1", "aria-live": "polite" }));
  host.appendChild(layout);
  renderWikiArticle();
}

function wikiNavButton(id, label, badge) {
  var button = el("button", { type: "button", class: "wiki-nav-item", dataset: { wikiPage: id } }, [
    el("span", { text: label }),
    badge ? el("span", { class: "badge muted", text: badge }) : null
  ]);
  button.addEventListener("click", function () {
    var query = document.getElementById("wiki-query");
    if (query) query.value = "";
    wiki.query = "";
    setWikiNavOpen(false);
    openWikiPage(id, null);
  });
  return button;
}

function setWikiNavOpen(open) {
  wiki.navOpen = !!open;
  var nav = document.querySelector(".wiki-nav");
  if (nav) nav.classList.toggle("open", wiki.navOpen);
  var toggle = document.getElementById("wiki-pages-toggle");
  if (toggle) toggle.setAttribute("aria-expanded", wiki.navOpen ? "true" : "false");
}

function syncWikiNav() {
  Array.prototype.forEach.call(document.querySelectorAll(".wiki-nav-item"), function (button) {
    var on = !wiki.query && button.dataset.wikiPage === wiki.page;
    button.classList.toggle("active", on);
    if (on) button.setAttribute("aria-current", "page"); else button.removeAttribute("aria-current");
  });
  var current = document.getElementById("wiki-pages-current");
  if (current) {
    var entry = wiki.page === WIKI_INDEX_PAGE ? null : wikiPageEntry(wiki.page);
    current.textContent = entry ? wikiPageTitle(entry) : t("wiki.allPages");
  }
}

function openWikiPage(id, anchor) {
  var page = sanitizeWikiPageId(id) || WIKI_DEFAULT_PAGE;
  wiki.page = page;
  wiki.anchor = anchor || null;
  wiki.query = "";
  var query = document.getElementById("wiki-query");
  if (query) query.value = "";
  saveWorkspace();
  renderWikiArticle();
}

function wikiScrollToAnchor(article) {
  var target = wiki.anchor ? document.getElementById("wiki-h-" + wiki.anchor) : null;
  wiki.anchor = null;
  if (target) {
    target.focus({ preventScroll: true });
    if (target.scrollIntoView) target.scrollIntoView({ block: "start" });
  } else if (article && article.scrollIntoView && article.getBoundingClientRect && article.getBoundingClientRect().top < 0) {
    article.scrollIntoView({ block: "start" });
  }
}

function renderWikiArticle() {
  var article = document.getElementById("wiki-article");
  if (!article || !wiki.index) return;
  var seq = ++wiki.seq;
  syncWikiNav();
  article.textContent = "";
  if (wiki.query) { renderWikiSearch(article, seq); return; }
  if (wiki.page === WIKI_INDEX_PAGE) { renderWikiIndexPage(article); return; }
  var entry = wikiPageEntry(wiki.page);
  if (!entry) { renderWikiMissing(article); return; }
  if (entry.status === "planned") {
    article.appendChild(el("h2", { text: wikiPageTitle(entry) }));
    article.appendChild(el("span", { class: "badge muted", text: t("wiki.planned") }));
    article.appendChild(el("p", { text: wikiPageSummary(entry) }));
    article.appendChild(el("p", { class: "muted", text: t("wiki.plannedBody") }));
    article.appendChild(wikiBackLink());
    return;
  }
  article.appendChild(el("p", { class: "muted", role: "status", text: t("wiki.loading") }));
  if (entry.source === "registry") { renderReferencePage(entry, article, seq); return; }
  if (entry.source === "builtin-help") {
    api("/api/help").then(function (help) {
      if (seq !== wiki.seq) return;
      article.textContent = "";
      article.appendChild(el("h2", { text: wikiPageTitle(entry) }));
      article.appendChild(helpPanel(help));
      article.appendChild(wikiBackLink());
      wikiScrollToAnchor(article);
    }).catch(function (error) {
      if (seq !== wiki.seq) return;
      if (error && error.status === 401) { fail(error); return; }
      renderWikiMissing(article);
    });
    return;
  }
  loadWikiPage(entry.id).then(function (page) {
    if (seq !== wiki.seq) return;
    article.textContent = "";
    if (!page) { renderWikiMissing(article); return; }
    if (page.fallback) article.appendChild(el("div", { class: "wiki-note", role: "note", text: t("wiki.notTranslated") }));
    var rendered = renderWikiMarkdown(page.text);
    var body = el("div", { class: "wiki-body", lang: page.locale });
    body.appendChild(rendered.fragment);
    if (rendered.headings.length > 2) {
      var toc = el("nav", { class: "wiki-page-toc", "aria-label": t("wiki.onThisPage") }, [el("p", { class: "wiki-page-toc-title", text: t("wiki.onThisPage") })]);
      var list = el("ul");
      rendered.headings.filter(function (h) { return h.level === 2; }).forEach(function (h) {
        list.appendChild(el("li", null, [wikiLink(h.title, entry.id, h.slug)]));
      });
      toc.appendChild(list);
      var title = body.querySelector("h2");
      if (title && title.nextSibling) body.insertBefore(toc, title.nextSibling); else body.appendChild(toc);
    }
    article.appendChild(body);
    article.appendChild(wikiBackLink());
    wikiScrollToAnchor(article);
  }).catch(function (error) {
    if (seq !== wiki.seq) return;
    console.warn("Wiki page " + entry.id + " could not be loaded.", error);
    renderWikiMissing(article);
  });
}

// ---- M17c: reference pages generated from the plugin's registries ----
// The index names a page's catalogue section with "kind". The page is drawn from GET /api/reference with the Wiki's own
// elements, and its registry text is shown through tx(), exactly as the editors show it, so a newly registered command
// type, action, event, condition or placeholder appears here with no documentation edit.
var REFERENCE_KINDS = { commandTypes: true, actionTypes: true, events: true, conditions: true, placeholders: true };
// Message keys written out in full, so the language check can see that each one is used.
var REFERENCE_TEXT = {
  scope: { command: "wiki.ref.scope.command", trigger: "wiki.ref.scope.trigger", proxy_trigger: "wiki.ref.scope.proxyTrigger" },
  runsFor: { player: "wiki.ref.runsFor.player", proxy: "wiki.ref.runsFor.proxy", scope: "wiki.ref.runsFor.scope" },
  where: { player: "wiki.ref.where.player", proxy: "wiki.ref.where.proxy" },
  kind: { boolean: "wiki.ref.kind.boolean", text_or_list: "wiki.ref.kind.textOrList", text: "wiki.ref.kind.text", count_or_range: "wiki.ref.kind.countOrRange" },
  placeholder: { player: "wiki.ref.placeholderPlayer", proxy: "wiki.ref.placeholderProxy" },
  valueGroup: { trigger: "wiki.ref.values.trigger", event: "wiki.ref.values.event", failure: "wiki.ref.values.failure" },
  valueWhere: { trigger: "wiki.ref.values.whereTrigger", event: "wiki.ref.values.whereEvent", failure: "wiki.ref.values.whereFailure" },
  lead: {
    "command-types": "wiki.page.command-types.lead", "action-types": "wiki.page.action-types.lead", "trigger-events": "wiki.page.trigger-events.lead",
    conditions: "wiki.page.conditions.lead", placeholders: "wiki.page.placeholders.lead"
  }
};
// Own keys only: "constructor" or "toString" from the index must not count as a catalogue section.
function isReferenceKind(kind) { return typeof kind === "string" && Object.prototype.hasOwnProperty.call(REFERENCE_KINDS, kind); }

function refT(group, value, params) {
  var key = Object.prototype.hasOwnProperty.call(REFERENCE_TEXT[group], value) ? REFERENCE_TEXT[group][value] : null;
  return key ? t(key, params) : refText(value);
}

function loadReference() {
  if (wiki.reference) return Promise.resolve(wiki.reference);
  if (!wiki.referencePromise) {
    wiki.referencePromise = api("/api/reference").then(function (reference) {
      if (!reference || typeof reference !== "object") throw new Error("malformed reference");
      wiki.reference = reference;
      wiki.referencePromise = null;
      return reference;
    }, function (error) { wiki.referencePromise = null; throw error; });
  }
  return wiki.referencePromise;
}

// A link from an editor to one entry of a reference page; it opens the Wiki tab at that entry and never leaves the page.
function wikiReferenceLink(pageId, id) {
  var link = el("a", { href: "#", class: "wiki-ref-link", text: t("wiki.ref.learnMore"), "aria-label": t("wiki.ref.learnMoreAbout", { name: id }) });
  link.addEventListener("click", function (event) {
    event.preventDefault();
    event.stopPropagation();
    openWikiReference(pageId, id);
  });
  return link;
}

function openWikiReference(pageId, id) {
  wiki.page = pageId;
  wiki.anchor = id ? wikiSlug(id) : null;
  wiki.query = "";
  ++state.navigationSeq;
  Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (other) { other.classList.remove("active"); });
  showHelp();
}

// A Wiki table scrolls sideways when it is wider than the page (a phone, a narrow window, wide fonts): the scrolling box
// takes keyboard focus and is a named region, so it can be scrolled without a mouse (axe: scrollable-region-focusable).
function wikiTableWrap(table) {
  return el("div", { class: "wiki-table-wrap", tabindex: "0", role: "region", "aria-label": t("wiki.tableRegion") }, [table]);
}

function refList(value) { return Array.isArray(value) ? value : []; }
function refText(value) { return value === null || value === undefined ? "" : String(value); }

function referenceFieldTable(fields) {
  var rows = refList(fields);
  if (!rows.length) return null;
  var table = el("table", { class: "wiki-table" });
  table.appendChild(el("thead", null, [el("tr", null, [
    el("th", { text: t("wiki.ref.field") }), el("th", { text: t("wiki.ref.needed") }), el("th", { text: t("wiki.ref.meaning") })
  ])]));
  var body = el("tbody");
  rows.forEach(function (field) {
    body.appendChild(el("tr", null, [
      el("td", null, [el("code", { text: refText(field.key) })]),
      el("td", { text: field.required ? t("wiki.ref.required") : t("wiki.ref.optional") }),
      el("td", { text: tx(refText(field.help)) })
    ]));
  });
  table.appendChild(body);
  return wikiTableWrap(table);
}

function referenceNote(text) { return text ? el("p", { class: "wiki-ref-meta muted small", text: text }) : null; }

function referenceNeeds(item) {
  var needs = integrationNeedsText(item);
  if (needs) return el("div", { class: "wiki-note", role: "note" }, [el("p", { text: needs })]);
  return item && item.requiresName ? referenceNote(t("wiki.ref.comesFrom", { name: refText(item.requiresName) })) : null;
}

function referenceExample(item) {
  var example = refText(item && item.example);
  if (!example) return null;
  return el("div", { class: "wiki-ref-example" }, [el("p", { class: "wiki-ref-label", text: t("wiki.ref.example") }), wikiCodeBlock(example.split("\n"))]);
}

// One entry per registry item: its heading, anchor, body nodes and the words search looks for.
function referenceEntries(kind, reference) {
  var out = [];
  var words = function () { return Array.prototype.slice.call(arguments).map(refText).join(" "); };
  if (kind === "commandTypes") {
    var common = refList(reference.commonCommandFields);
    if (common.length) {
      out.push({ id: "common-fields", title: t("wiki.ref.commonFields"), code: null, body: [referenceFieldTable(common)],
        text: words(t("wiki.ref.commonFields"), common.map(function (f) { return f.key + " " + tx(f.help); }).join(" ")) });
    }
    refList(reference.commandTypes).forEach(function (type) {
      var notes = refList(type.capabilities).map(function (capability) {
        return capability === "action_list" ? t("wiki.ref.capability.actionList") : capability === "step_list" ? t("wiki.ref.capability.stepList") : "";
      }).filter(Boolean);
      out.push({ id: type.id, title: tx(type.label) || type.id, code: "type: " + type.id, body: [
        el("p", { text: tx(type.description) }),
        referenceFieldTable(type.fields),
        notes.length ? referenceNote(notes.join(" ")) : null,
        referencePrivilege(type.privileged),
        referenceExample(type)
      ], text: words(type.id, tx(type.label), tx(type.description), refList(type.fields).map(function (f) { return f.key + " " + tx(f.help); }).join(" ")) });
    });
  } else if (kind === "actionTypes") {
    refList(reference.actionTypes).forEach(function (type) {
      var where = refList(type.scopes).map(function (scope) { return refT("scope", scope); });
      out.push({ id: type.id, title: tx(type.label) || type.id, code: "type: " + type.id, body: [
        el("p", { text: tx(type.description) }),
        referenceNote(t("wiki.ref.usedIn", { where: where.join(", ") })),
        referenceFieldTable(type.fields),
        referencePrivilege(type.privileged),
        referenceExample(type)
      ], text: words(type.id, tx(type.label), tx(type.description), refList(type.fields).map(function (f) { return f.key + " " + tx(f.help); }).join(" ")) });
    });
  } else if (kind === "events") {
    refList(reference.events).forEach(function (event) {
      var settings = refList(event.settings);
      var context = Object.prototype.hasOwnProperty.call(REFERENCE_TEXT.runsFor, event.context) ? event.context : "player";
      // an event of an integration is listed under "<source> · <group>", so two "Logins" groups are never mistaken for one
      var eventGroup = event.source && event.source !== "Velocity proxy" ? tx(event.source) + " \u00b7 " + tx(event.group) : tx(event.group);
      out.push({ id: event.id, group: eventGroup, title: tx(event.label) || event.id, code: "on: " + event.id, body: [
        el("p", { text: tx(event.description) }),
        event.note ? referenceNote(tx(event.note)) : null,
        referenceNote(refT("runsFor", context)),
        settings.length ? el("p", { class: "wiki-ref-meta small" }, [document.createTextNode(t("wiki.ref.settings") + " ")].concat(
          settings.map(function (key, index) { return el("span", null, [index ? document.createTextNode(", ") : null, el("code", { text: key })]); }))) : null,
        refList(event.provides).length ? el("p", { class: "wiki-ref-meta small" }, [document.createTextNode(t("wiki.ref.provides") + " ")].concat(
          refList(event.provides).map(function (name, index) { return el("span", null, [index ? document.createTextNode(", ") : null, el("code", { text: "%" + name + "%" })]); }))) : null,
        referenceNeeds(event),
        referenceExample(event)
      ], text: words(event.id, tx(event.label), tx(event.description), tx(event.note), settings.join(" "), refList(event.provides).join(" ")) });
    });
  } else if (kind === "conditions") {
    var conditions = reference.conditions || {};
    refList(conditions.leaves).forEach(function (leaf) {
      var options = refList(leaf.options);
      var list = leaf.scope === "proxy" ? "proxy_conditions" : "conditions";
      // A condition offered to both kinds of trigger appears twice; the proxy one gets its own anchor.
      var twin = leaf.scope === "proxy" && refList(conditions.leaves).some(function (other) { return other !== leaf && other.id === leaf.id; });
      out.push({ id: twin ? leaf.id + "-proxy" : leaf.id, title: leaf.id, code: list, body: [
        el("p", { text: tx(leaf.help) }),
        referenceNote(t("wiki.ref.reads", { label: tx(leaf.label), negLabel: tx(leaf.negLabel) })),
        referenceNote(refT("where", leaf.scope === "proxy" ? "proxy" : "player")),
        referenceNote(t("wiki.ref.valueKind", { kind: refT("kind", refText(leaf.kind)) })),
        options.length ? referenceNote(t("wiki.ref.options", { values: options.join(", ") })) : null,
        referenceNeeds(leaf),
        referenceExample(leaf)
      ], text: words(leaf.id, tx(leaf.label), tx(leaf.negLabel), tx(leaf.help), options.join(" ")) });
    });
    refList(conditions.groups).forEach(function (group) {
      out.push({ id: "group-" + group.id, group: t("wiki.ref.groups"), title: group.id, code: tx(group.label), body: [
        el("p", { text: tx(group.help) })
      ], text: words(group.id, tx(group.label), tx(group.help)) });
    });
  } else if (kind === "placeholders") {
    var anywhere = t("wiki.ref.values.anywhere");
    refList(reference.placeholders).forEach(function (entry) {
      out.push({ id: entry.id, group: anywhere, title: refText(entry.token), code: null, body: [
        el("p", { text: tx(entry.description) }),
        referenceNote(refT("placeholder", entry.scope === "proxy" ? "proxy" : "player")),
        entry.parameterised ? referenceNote(t("wiki.ref.placeholderArgument", { token: "%" + entry.id + ":…%" })) : null,
        referenceNeeds(entry),
        referenceExample(entry)
      ], text: words(entry.id, entry.token, tx(entry.description)) });
    });
    // M17h: the values a trigger run fills, then command parameters; all generated from the registries.
    refList(reference.values).forEach(function (value) {
      var group = Object.prototype.hasOwnProperty.call(REFERENCE_TEXT.valueGroup, value.group) ? value.group : "trigger";
      var events = refList(value.events);
      out.push({ id: "value-" + value.id, group: refT("valueGroup", group), title: refText(value.token), code: null, body: [
        el("p", { text: tx(value.description) }),
        referenceNote(group === "event" && events.length ? t("wiki.ref.values.filledBy", { events: events.map(function (id) { return "on: " + id; }).join(", ") }) : refT("valueWhere", group)),
        referenceExample(value)
      ], text: words(value.id, value.token, tx(value.description), events.join(" ")) });
    });
    if (refList(reference.values).length) {
      out.push({ id: "command-parameters", group: t("wiki.ref.values.parameters"), title: "%<parameter>%", code: null, body: [
        el("p", { text: t("wiki.ref.values.parametersText") }),
        el("div", { class: "wiki-ref-example" }, [el("p", { class: "wiki-ref-label", text: t("wiki.ref.example") }),
          wikiCodeBlock(["alert:", "  type: broadcast", "  command: /alert [message:greedy_string]", "  message: \"<red>[Alert]</red> %message%\""])])
      ], text: words("parameter", "command", t("wiki.ref.values.parametersText")) });
    }
  }
  out.forEach(function (item) { item.anchor = wikiSlug(item.id); });
  return out;
}

function referencePrivilege(level) {
  if (level === "always") return el("div", { class: "wiki-note", role: "note" }, [el("p", { text: t("wiki.ref.privileged.always") })]);
  if (level === "on_backend") return el("div", { class: "wiki-note", role: "note" }, [el("p", { text: t("wiki.ref.privileged.onBackend") })]);
  if (level === "when_required") return el("div", { class: "wiki-note", role: "note" }, [el("p", { text: t("wiki.ref.privileged.whenRequired") })]);
  return null;
}

function referenceLead(page) {
  var key = Object.prototype.hasOwnProperty.call(REFERENCE_TEXT.lead, page.id) ? REFERENCE_TEXT.lead[page.id] : null;
  return !key || i18nLookup(key) === null ? null : renderWikiInline(t(key), el("p", { class: "wiki-ref-lead" }));
}

function renderReferencePage(entry, article, seq) {
  loadReference().then(function (reference) {
    if (seq !== wiki.seq) return;
    article.textContent = "";
    var items = referenceEntries(entry.kind, reference);
    var body = el("div", { class: "wiki-body wiki-reference", lang: I18N.locale });
    body.appendChild(el("h2", { text: wikiPageTitle(entry) }));
    var lead = referenceLead(entry);
    if (lead) body.appendChild(lead);
    if (items.length > 2) {
      var toc = el("nav", { class: "wiki-page-toc", "aria-label": t("wiki.onThisPage") }, [el("p", { class: "wiki-page-toc-title", text: t("wiki.onThisPage") })]);
      var list = el("ul", { class: "wiki-ref-toc" });
      items.forEach(function (item) { list.appendChild(el("li", null, [wikiLink(item.title, entry.id, item.anchor)])); });
      toc.appendChild(list);
      body.appendChild(toc);
    }
    var group = null;
    items.forEach(function (item) {
      if (item.group && item.group !== group) {
        group = item.group;
        body.appendChild(el("h3", { class: "wiki-ref-group", text: group }));
      }
      var section = el("section", { class: "wiki-ref-entry" });
      var heading = el(item.group ? "h4" : "h3", { id: "wiki-h-" + item.anchor, class: "wiki-heading", tabindex: "-1" }, [
        el("span", { text: item.title }),
        item.code && item.code !== item.title ? el("code", { class: "wiki-ref-id", text: item.code }) : null
      ]);
      section.appendChild(heading);
      item.body.forEach(function (node) { if (node) section.appendChild(node); });
      body.appendChild(section);
    });
    if (!items.length) body.appendChild(el("p", { class: "muted", text: t("wiki.ref.empty") }));
    article.appendChild(body);
    article.appendChild(wikiBackLink());
    wikiScrollToAnchor(article);
  }).catch(function (error) {
    if (seq !== wiki.seq) return;
    if (error && error.status === 401) { fail(error); return; }
    renderWikiMissing(article);
  });
}

function wikiBackLink() {
  return el("p", { class: "wiki-back" }, [wikiLink(t("wiki.backToIndex"), WIKI_INDEX_PAGE, null)]);
}

function renderWikiMissing(article) {
  article.textContent = "";
  article.appendChild(el("div", { class: "config-banner warn", role: "status" }, [
    el("strong", { text: t("wiki.unavailableTitle") }),
    el("p", { text: t("wiki.unavailableBody") })
  ]));
  article.appendChild(wikiBackLink());
}

function renderWikiIndexPage(article) {
  article.appendChild(el("h2", { text: t("wiki.indexTitle") }));
  article.appendChild(el("p", { class: "muted", text: t("wiki.indexIntro") }));
  wiki.index.groups.forEach(function (group) {
    var pages = wiki.index.pages.filter(function (page) { return page.group === group.id; });
    if (!pages.length) return;
    article.appendChild(el("h3", { text: wikiGroupTitle(group) }));
    var list = el("ul", { class: "wiki-index-list" });
    pages.forEach(function (page) {
      list.appendChild(el("li", null, [
        el("div", { class: "wiki-index-title" }, [
          wikiLink(wikiPageTitle(page), page.id, null),
          page.status === "planned" ? el("span", { class: "badge muted", text: t("wiki.planned") }) : null
        ]),
        el("p", { class: "muted small", text: wikiPageSummary(page) })
      ]));
    });
    article.appendChild(list);
  });
}

// Local full-text search over the ready pages of the current locale (English when a page is not translated).
function renderWikiSearch(article, seq) {
  var terms = wikiFold(wiki.query).split(/\s+/).filter(Boolean);
  article.appendChild(el("p", { class: "muted", role: "status", text: t("wiki.searching") }));
  var ready = wiki.index.pages.filter(function (page) { return page.status === "ready"; });
  Promise.all(ready.map(function (page) {
    if (page.source === "registry") {
      return loadReference().then(function (reference) {
        var items = referenceEntries(page.kind, reference);
        var hit = items.filter(function (item) { var hay = wikiFold(item.title + " " + item.text); return terms.every(function (term) { return hay.indexOf(term) >= 0; }); })[0];
        return { page: page, text: items.map(function (item) { return item.title + " " + item.text; }).join("\n"), anchor: hit ? hit.anchor : null, snippetText: hit ? hit.text : "" };
      }, function () { return { page: page, text: "" }; });
    }
    if (page.source !== "markdown") return Promise.resolve({ page: page, text: "" });
    return loadWikiPage(page.id).then(function (loaded) { return { page: page, text: loaded ? loaded.text : "" }; }, function () { return { page: page, text: "" }; });
  })).then(function (entries) {
    if (seq !== wiki.seq) return;
    var planned = wiki.index.pages.filter(function (page) { return page.status === "planned"; }).map(function (page) { return { page: page, text: "" }; });
    var hits = entries.concat(planned).map(function (entry) {
      var title = wikiPageTitle(entry.page);
      var summary = wikiPageSummary(entry.page);
      var haystack = wikiFold(title + "\n" + summary + "\n" + entry.text);
      var all = terms.every(function (term) { return haystack.indexOf(term) >= 0; });
      return all ? { page: entry.page, title: title, summary: summary, anchor: entry.anchor || null, snippet: wikiSnippet(entry.snippetText || entry.text, terms) } : null;
    }).filter(Boolean);
    article.textContent = "";
    article.appendChild(el("h2", { text: tn("wiki.results", hits.length, { query: clipQuery(wiki.query) }) }));
    if (!hits.length) {
      article.appendChild(el("p", { class: "muted", text: t("wiki.noResults") }));
      article.appendChild(wikiBackLink());
      return;
    }
    var list = el("ul", { class: "wiki-index-list" });
    hits.forEach(function (hit) {
      list.appendChild(el("li", null, [
        el("div", { class: "wiki-index-title" }, [
          wikiLink(hit.title || hit.page.id, hit.page.id, hit.anchor),
          hit.page.status === "planned" ? el("span", { class: "badge muted", text: t("wiki.planned") }) : null
        ]),
        el("p", { class: "muted small", text: hit.snippet || hit.summary })
      ]));
    });
    article.appendChild(list);
  });
}

function wikiSnippet(text, terms) {
  var plain = String(text || "").replace(/[#*`>|]/g, " ").replace(/\[([^\]]+)\]\([^)]*\)/g, "$1").replace(/\s+/g, " ").trim();
  if (!plain || !terms.length) return "";
  var folded = wikiFold(plain);
  var at = folded.indexOf(terms[0]);
  if (at < 0) return "";
  var start = Math.max(0, at - 60);
  var end = Math.min(plain.length, at + 100);
  return (start > 0 ? "…" : "") + plain.slice(start, end).trim() + (end < plain.length ? "…" : "");
}

function hideHelp() {
  state.helpOpen = false;
  syncWorkspaceTabs();
  updateAddButton();
  saveWorkspace();
  var host = document.getElementById("help-host");
  if (host) { host.classList.add("hidden"); host.textContent = ""; }
  hideColumns(false);
}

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
  ["idle-timeout", "configs.web.idleTimeout"], ["allow-lan-http", "configs.web.allowLanHttp"], ["trusted-proxies", "configs.web.trustedProxies"],
  ["short-code", "configs.web.shortCode"]
];

function showConfigs() {
  if (!state.session) return;
  state.navigationSeq++;
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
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
  head.appendChild(el("button", { type: "button", class: "link", text: t("configs.refresh"), disabled: state.configBusy, onclick: loadConfigs }));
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
  actions.appendChild(el("button", { id: "configs-review-btn", type: "button", class: "primary btn-sm", text: state.configDraft ? t("configs.reviewDraft") : t("configs.reviewApply"), onclick: prepareConfigReview }));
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

// ---- M12c: backup browser / recovery view --------------------------------------------------
// The recovery view is read-only until the operator deliberately starts a restore. A restore is never applied from the
// browser: the server mints a one-time code and the operator confirms it in the proxy console/chat. This view refreshes
// its file tree and definition list only from the authoritative restore result.

function formatStamp(ms) {
   var value = Number(ms);
   if (!isFinite(value) || value <= 0) return t("ui.formatStamp.unknownTime");
   try { return new Date(value).toLocaleString(); } catch (e) { return String(ms); }
}

function formatBytes(size) {
   var value = Number(size);
   if (!isFinite(value) || value < 0) return "?";
   if (value < 1024) return value + " B";
   if (value < 1024 * 1024) return t("ui.formatBytes.kib", { value: (value / 1024).toFixed(1) });
   return t("ui.formatBytes.mib", { value: (value / (1024 * 1024)).toFixed(1) });
}

function formatRelative(ms) {
   var value = Number(ms);
   if (!isFinite(value) || value <= 0) return "";
   var seconds = Math.max(0, Math.round((Date.now() - value) / 1000));
   if (seconds < 45) return t("ui.formatRelative.justNow");
   var minutes = Math.round(seconds / 60);
   if (minutes < 60) return tn("ui.time.minutesAgo", minutes);
   var hours = Math.round(minutes / 60);
   if (hours < 24) return tn("ui.time.hoursAgo", hours);
   var days = Math.round(hours / 24);
   if (days < 30) return tn("ui.time.daysAgo", days);
   var months = Math.round(days / 30);
   if (months < 12) return tn("ui.time.monthsAgo", months);
   var years = Math.round(days / 365);
   return tn("ui.time.yearsAgo", years);
}

function formatClock(ms) {
   var value = Number(ms);
   if (!isFinite(value) || value <= 0) return t("ui.formatStamp.unknownTime");
   try { return new Date(value).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", second: "2-digit" }); } catch (e) { return String(ms); }
}

function backupDayKey(ms) {
   var value = Number(ms);
   if (!isFinite(value) || value <= 0) return "unknown";
   var d = new Date(value);
   return d.getFullYear() + "-" + d.getMonth() + "-" + d.getDate();
}

function formatDayLabel(ms) {
   var value = Number(ms);
   if (!isFinite(value) || value <= 0) return t("ui.formatDayLabel.unknownDate");
   var d = new Date(value), now = new Date();
   var startToday = new Date(now.getFullYear(), now.getMonth(), now.getDate()).getTime();
   var startDay = new Date(d.getFullYear(), d.getMonth(), d.getDate()).getTime();
   var diff = Math.round((startToday - startDay) / 86400000);
   if (diff === 0) return t("ui.formatDayLabel.today");
   if (diff === 1) return t("ui.formatDayLabel.yesterday");
   try {
      return d.toLocaleDateString([], { weekday: "short", month: "short", day: "numeric", year: d.getFullYear() === now.getFullYear() ? undefined : "numeric" });
   } catch (e) { return d.toDateString(); }
}

// ---- M20b: Recent runs ----
// What the trigger runtime decided about one trigger lately (GET /api/history): ran, skipped and why, an action failed,
// its chain stopped. Fetched when the section is opened and by Refresh, never on a timer and never while it is closed.
var historySeq = 0;

function historyFold(name) {
  var body = el("div", { id: "history-body", class: "history-body", "aria-live": "polite" });
  var fold = el("details", { id: "history-fold", class: "stage-details history-fold" }, [
    el("summary", { text: t("ui.history.title") }),
    body
  ]);
  fold.open = !!(state.openFolds && state.openFolds["history-fold"]);
  fold.addEventListener("toggle", function () {
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds["history-fold"] = fold.open;
    if (fold.open) loadHistory(name, body);
  });
  if (fold.open) loadHistory(name, body);
  return fold;
}

function loadHistory(name, body) {
  // one request at a time: opening the section and its own toggle event must not fetch twice
  if (body.getAttribute("data-loading") === "true") return;
  body.setAttribute("data-loading", "true");
  var seq = ++historySeq;
  if (!body.firstChild) body.appendChild(el("p", { class: "muted small", text: t("ui.history.loading") }));
  api("/api/history?trigger=" + encodeURIComponent(name)).then(function (resp) {
    if (seq === historySeq && body.isConnected) renderHistory(name, body, resp || {});
  }, function () {
    if (seq !== historySeq || !body.isConnected) return;
    body.textContent = "";
    body.appendChild(el("p", { class: "error small", text: t("ui.history.couldNotLoad") }));
    body.appendChild(historyRefreshButton(name, body));
  }).then(function () { body.removeAttribute("data-loading"); });
}

function historyRefreshButton(name, body) {
  return el("button", { type: "button", id: "history-refresh", class: "link small history-refresh", text: t("ui.history.refresh"),
    onclick: function () { loadHistory(name, body); } });
}

function renderHistory(name, body, resp) {
  body.textContent = "";
  body.appendChild(el("div", { class: "history-head" }, [
    el("p", { class: "muted small", text: t("ui.history.hint", { capacity: Number(resp.capacity) || 0 }) }),
    historyRefreshButton(name, body)
  ]));
  if (resp.available === false) {
    body.appendChild(el("p", { class: "muted", text: t("ui.history.unavailable") }));
    return;
  }
  var entries = Array.isArray(resp.entries) ? resp.entries : [];
  if (!entries.length) {
    body.appendChild(el("p", { class: "history-empty", text: t("ui.history.empty", { since: historyTime(resp.since) }) }));
    body.appendChild(el("p", { class: "muted small", text: resp.loaded
      ? t("ui.history.listens", { events: (Array.isArray(resp.events) ? resp.events : []).join(", ") })
      : t("ui.history.notLoaded") }));
    return;
  }
  var list = el("ol", { class: "history-list" });
  entries.forEach(function (entry) { list.appendChild(historyRow(entry)); });
  body.appendChild(list);
  if (Number(resp.total) > entries.length) body.appendChild(el("p", { class: "muted small", text: t("ui.history.shown", { shown: entries.length, total: Number(resp.total) }) }));
}

// Named in full, one key per outcome, so the language check can see that each is used.
function historyOutcomeWord(outcome) {
  if (outcome === "ran") return t("ui.history.outcome.ran");
  if (outcome === "skipped") return t("ui.history.outcome.skipped");
  if (outcome === "failed") return t("ui.history.outcome.failed");
  if (outcome === "stopped") return t("ui.history.outcome.stopped");
  return str(outcome, "");
}

var HISTORY_BADGE = { ran: "ok", skipped: "warn", failed: "err", stopped: "err" };

function historyRow(entry) {
  var count = Math.max(1, Number(entry.count) || 1);
  var last = Number(entry.last) || 0;
  var parts = [
    el("time", { class: "history-time mono", datetime: last ? new Date(last).toISOString() : "", text: historyTime(last),
      title: t("ui.history.times", { count: count, first: formatStamp(entry.first), last: formatStamp(last) }) }),
    el("span", { class: "badge history-outcome " + (HISTORY_BADGE[entry.outcome] || "off"), text: historyOutcomeWord(entry.outcome) }),
    el("span", { class: "history-player" + (entry.player ? "" : " muted"), text: entry.player ? String(entry.player) : t("ui.history.proxy") }),
    el("span", { class: "history-event mono muted", text: str(entry.event, "") })
  ];
  if (count > 1) parts.push(el("span", { class: "history-count", text: t("ui.history.repeated", { count: count }) }));
  var row = el("li", { class: "history-row history-" + cls(entry.outcome) }, [el("div", { class: "history-line" }, parts)]);
  var english = entry.message === null || entry.message === undefined ? "" : String(entry.message);
  var detail = entry.text ? diagText(entry.text, english) : english;
  if (detail) row.appendChild(el("p", { class: "history-detail", text: detail }));
  return row;
}

// A time of today as its clock time, an older one with its date.
function historyTime(ms) {
  var value = Number(ms);
  if (!isFinite(value) || value <= 0) return t("ui.formatStamp.unknownTime");
  var d = new Date(value);
  return d.toDateString() === new Date().toDateString() ? formatClock(value) : formatStamp(value);
}

// Up/Down moves between rows of a list of buttons, so a long timeline can be scanned from the keyboard.
function enableArrowNav(container, selector) {
   container.addEventListener("keydown", function (event) {
      if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
      var items = Array.prototype.slice.call(container.querySelectorAll(selector));
      var index = items.indexOf(document.activeElement);
      if (index < 0) return;
      var next = items[index + (event.key === "ArrowDown" ? 1 : -1)];
      if (!next) return;
      event.preventDefault();
      next.focus();
   });
}

function stopBackupPoll() {
   if (state.backupsPoll) { clearInterval(state.backupsPoll); state.backupsPoll = null; }
}

function hideBackups() {
   closeBackupDialog(false);
   state.backupsOpen = false;
   state.backupsPendingCode = null;
   stopBackupPoll();
   syncWorkspaceTabs();
   updateAddButton();
   var host = document.getElementById("backups-host");
   if (host) { host.classList.add("hidden"); host.textContent = ""; }
   hideColumns(false);
   saveWorkspace();
}

// Opens the recovery view, optionally scoped to one YAML file from the Explorer "View backups" action.
function openBackups(scope) {
   if (!state.session) return;
   if (state.configsOpen) hideConfigs();
   // Explorer shortcuts can open this view without using the top-level Backups tab.
   // Invalidate any navigation callback left behind by a slower confirmation dialog.
   state.navigationSeq++;
   if (state.helpOpen) hideHelp();
   stopBackupPoll();
   state.backupsOpen = true;
   state.backupsQuery = "";
   state.backupsGroupsCache = Object.create(null);
   if (state.backupsSearchTimer) { clearTimeout(state.backupsSearchTimer); state.backupsSearchTimer = null; }
   state.backupsKind = scope && scope.kind === "triggers" ? "triggers" : (scope ? "commands" : (state.kind === "triggers" ? "triggers" : "commands"));
   backupsRestoreId = scope && scope.selected ? scope.selected : null;
   state.backupsGroup = scope && scope.targetName
      ? { kind: state.backupsKind, targetName: scope.targetName, targetPath: scope.targetPath }
      : null;
   state.backupsGroupsPage = scope && scope.groupsPage > 0 ? scope.groupsPage : 1;
   state.backupsListPage = scope && scope.listPage > 0 ? scope.listPage : 1;
   state.backupsSelected = null;
   state.backupsPreview = null;
   state.backupsPendingCode = null;
   state.reviewOpen = false;
   hideReview();
   hideColumns(true);
   syncWorkspaceTabs();
   var host = document.getElementById("backups-host");
   if (host) host.classList.remove("hidden");
   renderBackups();
   saveWorkspace();
}

var backupsGroupsSeq = 0;
var backupsEnterNext = false;
var backupsRestoreId = null;

// Backups use the same master-detail layout as Commands/Triggers: files with retained snapshots on the left,
// the selected file's timeline, diff and restore controls on the right.
function renderBackups() {
   var host = document.getElementById("backups-host");
   if (!host || !state.backupsOpen) return;
   host.textContent = "";
   var columns = el("div", { class: "backups-columns" });
   var groupsList = el("ul", { class: "list backups-groups", id: "backups-groups", "aria-label": t("ui.renderBackups.filesBackups") });
   enableArrowNav(groupsList, ".backup-file");
   columns.appendChild(groupsList);
   columns.appendChild(el("article", { class: "detail backups-detail", id: "backups-body" }));
   host.appendChild(columns);
   backupsEnterNext = true;
   loadBackupBody();
}

function loadBackupBody() {
   loadBackupGroups();
   loadBackupHistory();
}

function resetBackupSelection() {
   state.backupsSelected = null;
   state.backupsPreview = null;
   state.backupsPendingCode = null;
   stopBackupPoll();
}

function backupsEmptyState() {
   return el("div", { class: "backups-empty" }, [
      el("p", { class: "state-title", text: t("ui.backupsEmptyState.pickFileSeeHistory") }),
      el("ul", { class: "backups-empty-notes" }, [
         el("li", { text: t("ui.backupsEmptyState.everyYamlFileKeeps") }),
         el("li", { text: t("ui.backupsEmptyState.selectingVersionOnlyCompares") }),
         el("li", { text: t("ui.backupsEmptyState.restoreSeparateStepNeeds") })
      ])
   ]);
}

function backupsErrorMessage(error, what) {
   return error && error.status === 403 ? t("ui.backups.noPermission") : t("ui.backups.couldNotDisplay", { what: what, reason: str(error && error.message) });
}

function backupsListHeader(list) {
    var segmented = el("div", { class: "backups-kinds", role: "group", "aria-label": t("ui.backupsListHeader.definitionType") });
    [["commands", t("nav.commands")], ["triggers", t("nav.triggers")]].forEach(function (pair) {
       var on = state.backupsKind === pair[0];
       segmented.appendChild(el("button", {
          type: "button", class: "backups-kind" + (on ? " active" : ""), text: pair[1], "aria-pressed": String(on),
          onclick: function () {
             if (state.backupsKind === pair[0]) return;
             state.backupsKind = pair[0];
             state.backupsQuery = "";
             state.backupsGroupsCache = Object.create(null);
             if (state.backupsSearchTimer) { clearTimeout(state.backupsSearchTimer); state.backupsSearchTimer = null; }
             state.backupsGroup = null;
             state.backupsGroupsPage = 1;
             state.backupsListPage = 1;
             backupsRestoreId = null;
             resetBackupSelection();
             saveWorkspace();
             renderBackups();
          }
       }));
    });
    // Laid out like the Explorer pane: search on top, then the header. The header holds only the Commands / Triggers
    // switch; a "Backups" heading would repeat the top bar's section name.
    var headerItem = el("li", { class: "explorer-header backups-list-header" }, [segmented]);
    list.appendChild(headerItem);

    var search = el("input", {
       id: "backups-file-query", type: "search", maxlength: String(SEARCH_MAX_LENGTH),
       placeholder: t("ui.backupsListHeader.searchFileNames"), "aria-label": t("ui.backupsListHeader.searchBackupFileNames"),
       "aria-keyshortcuts": "/", title: t("ui.backupsListHeader.pressFocusSearch"),
       autocomplete: "off", spellcheck: "false"
    });
    search.value = state.backupsQuery || "";
    search.addEventListener("input", function () {
       state.backupsQuery = search.value.trim();
       // Invalidate an in-flight page batch immediately; the debounced request will render the latest query.
       ++backupsGroupsSeq;
       if (state.backupsSearchTimer) clearTimeout(state.backupsSearchTimer);
       state.backupsSearchTimer = setTimeout(function () {
          state.backupsSearchTimer = null;
          loadBackupGroups(true);
       }, 160);
    });
    search.addEventListener("keydown", function (event) {
       if (event.key !== "Escape") return;
       event.preventDefault();
       event.stopPropagation();
       if (search.value) {
          search.value = "";
          search.dispatchEvent(new Event("input", { bubbles: true }));
       } else {
          search.blur();
       }
    });
    var searchField = el("div", { class: "search-field" }, [
       search,
       el("kbd", { "aria-hidden": "true", text: "/" })
    ]);
    list.insertBefore(el("li", { class: "backups-search-item" }, [
       el("div", { class: "searchbar backups-searchbar", role: "search" }, [searchField])
    ]), headerItem);
}


function requestBackupGroupPage(kind, page) {
    return api("/api/backups?kind=" + encodeURIComponent(kind) + "&page=" + page + "&pageSize=20");
}

function loadAllBackupGroups(kind) {
    return requestBackupGroupPage(kind, 1).then(function (first) {
       var firstGroups = first.groups || [];
       var pages = Math.max(1, Number(first.pages) || Math.ceil((Number(first.total) || firstGroups.length) / 20));
       var groups = firstGroups.slice();
       var nextPage = 2;

       function loadBatch() {
          if (nextPage > pages) {
             var seen = Object.create(null);
             return groups.filter(function (group) {
                var key = String(group.targetName || "");
                if (!key || seen[key]) return false;
                seen[key] = true;
                return true;
             });
          }
          // Keep concurrency bounded if the backup catalogue contains many files.
          var endPage = Math.min(pages, nextPage + 7);
          var requests = [];
          for (var page = nextPage; page <= endPage; page++) requests.push(requestBackupGroupPage(kind, page));
          nextPage = endPage + 1;
          return Promise.all(requests).then(function (payloads) {
             payloads.forEach(function (payload) {
                groups = groups.concat(payload.groups || []);
             });
             return loadBatch();
          });
       }

       return loadBatch();
    });
}

function clearBackupGroupResults(list) {
    // The first two rows are the type header and search field. Keep them mounted during typing so focus is preserved.
    while (list.children.length > 2) list.removeChild(list.lastChild);
}

function loadBackupGroups(preserveSearch) {
    var list = document.getElementById("backups-groups");
    if (!list) return;
    var seq = ++backupsGroupsSeq;
    var kind = state.backupsKind;
    var query = String(state.backupsQuery || "").trim().toLocaleLowerCase();

    if (!preserveSearch) {
       delete state.backupsGroupsCache[kind];
       list.textContent = "";
       backupsListHeader(list);
    } else {
       clearBackupGroupResults(list);
    }
    list.appendChild(el("li", { class: "offscreen", role: "status", text: t("ui.loadBackupGroups.loadingBackups") }));
    for (var i = 0; i < 4; i++) list.appendChild(el("li", { class: "skeleton backup-skeleton", "aria-hidden": "true" }));

    function stillCurrent() {
       return seq === backupsGroupsSeq && state.backupsOpen && state.backupsKind === kind
          && query === String(state.backupsQuery || "").trim().toLocaleLowerCase();
    }
    function showMatches(groups) {
       if (!stillCurrent()) return;
       clearBackupGroupResults(list);
       var matches = groups.filter(function (group) {
          return String(group.targetName || "").toLocaleLowerCase().indexOf(query) >= 0;
       });
       renderBackupGroups(list, {
          groups: matches, total: matches.length, page: 1, pages: 1
       }, { search: true, query: String(state.backupsQuery || "").trim() });
    }
    function showError(error) {
       if (seq !== backupsGroupsSeq) return;
       clearBackupGroupResults(list);
       var item = el("li", { class: "backups-list-error" });
       item.appendChild(errorBox(backupsErrorMessage(error, t("ui.backups.what.list")), function () {
          loadBackupGroups(!!state.backupsQuery);
       }));
       list.appendChild(item);
    }

    if (query) {
       var cached = state.backupsGroupsCache[kind];
       if (cached) {
          // Share an in-flight catalogue load when the query changes rapidly.
          if (typeof cached.then === "function") cached.then(showMatches).catch(showError);
          else showMatches(cached);
       } else {
          var pending = loadAllBackupGroups(kind);
          state.backupsGroupsCache[kind] = pending;
          pending.then(function (groups) {
             // A completed catalogue remains useful for subsequent keystrokes during this Backups visit.
             if (state.backupsOpen && state.backupsKind === kind && state.backupsGroupsCache[kind] === pending) {
                state.backupsGroupsCache[kind] = groups;
             }
             showMatches(groups);
          }).catch(function (error) {
             if (state.backupsGroupsCache[kind] === pending) delete state.backupsGroupsCache[kind];
             showError(error);
          });
       }
       return;
    }

    // Leaving search invalidates its cache so later searches reflect the latest catalogue.
    delete state.backupsGroupsCache[kind];
    requestBackupGroupPage(kind, state.backupsGroupsPage).then(function (payload) {
       if (seq !== backupsGroupsSeq || !state.backupsOpen || state.backupsKind !== kind) return;
       clearBackupGroupResults(list);
       renderBackupGroups(list, payload);
    }).catch(showError);
}


function loadBackupHistory() {
   var body = document.getElementById("backups-body");
   if (!body) return;
   var seq = ++state.backupsSeq;
   body.textContent = "";
   if (!state.backupsGroup) { body.appendChild(backupsEmptyState()); return; }
   body.appendChild(el("span", { class: "offscreen", role: "status", text: t("ui.loadBackupGroups.loadingBackups") }));
   for (var i = 0; i < 4; i++) body.appendChild(el("div", { class: "skeleton line-skeleton", "aria-hidden": "true" }));
   var kind = state.backupsGroup.kind;
   var path = "/api/backups/" + encodeURIComponent(kind) + "/" + encodeURIComponent(state.backupsGroup.targetName)
      + "?page=" + state.backupsListPage + "&pageSize=20";
   api(path).then(function (payload) {
      if (seq !== state.backupsSeq || !state.backupsOpen) return;
      body.textContent = "";
      renderBackupList(body, payload);
      if (backupsEnterNext) {
         backupsEnterNext = false;
         // Same section-by-section entrance as opening a definition; only on selection, not on every refresh.
         body.classList.remove("enter");
         void body.offsetWidth;
         body.classList.add("enter");
         setTimeout(function () { body.classList.remove("enter"); }, 500);
      }
   }).catch(function (error) {
      if (seq !== state.backupsSeq) return;
      body.textContent = "";
      body.appendChild(errorBox(backupsErrorMessage(error, t("ui.backups.what.history")), loadBackupHistory));
   });
}

function pager(container, model, onPage) {
   if (!model || Number(model.pages) <= 1) return;
   var row = el("div", { class: "backups-pager" });
   var prev = el("button", { type: "button", class: "link", text: t("ui.pager.previous") });
   prev.disabled = Number(model.page) <= 1;
   prev.addEventListener("click", function () { onPage(Number(model.page) - 1); });
   var next = el("button", { type: "button", class: "link", text: t("ui.pager.next") });
   next.disabled = Number(model.page) >= Number(model.pages);
   next.addEventListener("click", function () { onPage(Number(model.page) + 1); });
   row.appendChild(prev);
   row.appendChild(el("span", { class: "muted small", text: t("ui.pager.page", { page: model.page, pages: model.pages }) }));
   row.appendChild(next);
   container.appendChild(row);
}

function markBackupGroupSelection() {
   Array.prototype.forEach.call(document.querySelectorAll(".backup-file"), function (row) {
      var on = !!state.backupsGroup && row.dataset.targetName === state.backupsGroup.targetName;
      row.classList.toggle("target-selected", on);
      if (on) row.setAttribute("aria-current", "true"); else row.removeAttribute("aria-current");
   });
}

function renderBackupGroups(list, payload, options) {
    options = options || {};
    var groups = payload.groups || [];
    if (!groups.length) {
       var emptyText = options.search
          ? t("ui.backups.noMatch", { query: clipQuery(options.query) })
          : t("ui.backups.none");
       list.appendChild(el("li", { class: "explorer-empty muted small backups-list-note", text: emptyText }));
       return;
    }
    if (options.search) {
       list.appendChild(el("li", {
          class: "backups-list-note muted small",
          text: tn("ui.backups.matchingFiles", groups.length)
       }));
    }
    if (!options.search && Number(payload.total) > 0) {
       list.appendChild(el("li", {
          class: "backups-list-note muted small",
          text: tn("ui.backups.filesWithVersions", Number(payload.total) || 0)
       }));
    }
    groups.forEach(function (group) {
       var selected = !!state.backupsGroup && state.backupsGroup.targetName === group.targetName;
       var row = el("button", {
          type: "button",
          class: "explorer-toggle backup-file" + (selected ? " target-selected" : ""),
          dataset: { targetName: group.targetName },
          "aria-current": selected ? "true" : null,
          title: (group.targetExists ? t("ui.renderBackupGroups.showSavedVersions") : t("ui.renderBackupGroups.currentFileMissingRestoring")),
          onclick: function () {
             state.backupsGroup = { kind: group.kind, targetName: group.targetName, targetPath: group.targetPath };
             state.backupsListPage = 1;
             backupsRestoreId = null;
             resetBackupSelection();
             markBackupGroupSelection();
             saveWorkspace();
             backupsEnterNext = true;
             loadBackupHistory();
             // In the stacked mobile layout the history sits below the list, so bring it into view.
             if (window.matchMedia && window.matchMedia("(max-width: 820px)").matches) {
                var pane = document.getElementById("backups-body");
                if (pane && pane.scrollIntoView) pane.scrollIntoView({ block: "start" });
             }
          }
       }, [
          explorerDefinitionIcon(group.kind),
          el("span", { class: "backup-file-copy" }, [
             el("span", { class: "explorer-label mono", text: group.targetName }),
             el("span", { class: "backup-file-sub muted small", title: formatStamp(group.newest), text: t(group.targetExists ? "ui.backups.latest" : "ui.backups.latestMissing", { when: formatRelative(group.newest) || formatStamp(group.newest) }) })
          ]),
          el("span", { class: "explorer-count badge" + (group.targetExists ? "" : " warn"), title: tn("ui.backups.savedVersions", Number(group.count) || 0), text: String(group.count) })
       ]);
       list.appendChild(el("li", { class: "backup-group" }, [row]));
    });
    if (!options.search) {
       var pagerItem = el("li", { class: "backups-pager-item" });
       pager(pagerItem, payload, function (page) { state.backupsGroupsPage = page; saveWorkspace(); loadBackupGroups(); });
       if (pagerItem.firstChild) list.appendChild(pagerItem);
    }
}


function renderBackupList(host, payload) {
   var backups = payload.backups || [];
   var total = Number(payload.total) || backups.length;
   host.appendChild(el("div", { class: "detail-head" }, [
      el("h2", { class: "mono", text: payload.targetName }),
      el("span", { class: "badge", text: tn("ui.backups.savedVersions", total) })
   ]));
   if (state.backupsGroup && state.backupsGroup.targetPath) {
      host.appendChild(el("p", { class: "detail-file muted mono", text: state.backupsGroup.targetPath }));
   }
   host.appendChild(el("p", { class: "muted small backup-history-caption", text: t("ui.renderBackupList.newestFirstSelectVersion") }));
   if (!backups.length) {
      host.appendChild(el("p", { class: "muted", text: t("ui.renderBackupList.noRetainedBackupsFile") }));
      return;
   }
   var currentExists = !!backups[0].targetExists;
   var list = el("ul", {
      class: "backup-list backup-timeline-list",
      "aria-label": t("ui.renderBackupList.backupTimeline", { targetName: payload.targetName })
   });
   enableArrowNav(list, ".backup-history-selectable");
   list.appendChild(el("li", { class: "backup-timeline-head" }, [
      el("span", {
         class: "backup-timeline-node " + (currentExists ? "backup-timeline-node-current" : "backup-timeline-node-missing"),
         "aria-hidden": "true"
      }),
      el("div", { class: "backup-timeline-head-copy" }, [
         el("div", { class: "backup-timeline-title" }, [
            el("strong", { text: (currentExists ? t("ui.renderBackupList.currentFile") : t("ui.renderBackupList.currentFileMissing")) }),
            el("span", { class: "badge " + (currentExists ? "ok" : "warn"), text: (currentExists ? t("ui.renderBackupList.liveHead") : t("ui.renderBackupList.missing")) })
         ]),
         el("p", { class: "muted small", text: (currentExists ? t("ui.renderBackupList.activeYamlDiskNot") : t("ui.renderBackupList.noLiveYamlFile")) })
      ])
   ]));

   // Rows are grouped by day so each one only needs its time; a version is flagged only when something is unusual
   // (pinned, or not restorable), which keeps the common case quiet and easy to scan.
   var lastDay = null;
   backups.forEach(function (backup) {
      var dayKey = backupDayKey(backup.timestamp);
      if (dayKey !== lastDay) {
         lastDay = dayKey;
         list.appendChild(el("li", { class: "backup-day" }, [el("span", { text: formatDayLabel(backup.timestamp) })]));
      }
      var selected = state.backupsSelected === backup.id;
      var shortId = String(backup.id || "").slice(0, 8);
      var stamp = formatStamp(backup.timestamp);
      var row = el("button", {
         type: "button",
         class: "backup-row backup-timeline-row backup-history-selectable"
            + (selected ? " selected" : "") + (backup.protectedSnapshot ? " pinned" : "") + (backup.restorable ? "" : " unavailable"),
         "aria-pressed": String(selected),
         "aria-label": t("ui.backups.inspectFrom", { stamp: stamp })
            + (backup.restorable ? "" : t("ui.backups.restoreUnavailable"))
            + (backup.protectedSnapshot ? t("ui.backups.pinned") : ""),
         title: t("ui.renderBackupList.inspectVersionCompareCurrent", { stamp: stamp }),
         dataset: { backupId: backup.id },
         onclick: function () { selectBackup(backup); }
      }, [
         el("div", { class: "backup-timeline-main" }, [
            el("div", { class: "backup-timeline-title" }, [
               el("span", { class: "backup-when", text: formatClock(backup.timestamp) }),
               el("span", { class: "backup-rel", text: formatRelative(backup.timestamp) }),
               el("span", { class: "backup-timeline-ref mono", title: t("ui.renderBackupList.snapshotId"), text: shortId })
            ])
         ]),
         el("div", { class: "backup-timeline-meta" }, [
            backup.restorable ? null : el("span", { class: "badge warn", text: t("ui.renderBackupList.restoreUnavailable") }),
            el("span", { class: "backup-size", text: formatBytes(backup.sizeBytes) })
         ]),
         (!backup.restorable && backup.unavailableReason) ? el("span", {
            class: "backup-timeline-unavailable muted small",
            text: diagText(backup.unavailableText, backup.unavailableReason)
         }) : null
      ]);
      list.appendChild(el("li", { class: "backup-item backup-timeline-item" }, [row, pinButton(backup, "backup-row-pin")]));
   });

   host.appendChild(list);
   pager(host, payload, function (page) { state.backupsListPage = page; saveWorkspace(); loadBackupHistory(); });
   if (backupsRestoreId) {
      var restoreId = backupsRestoreId;
      backupsRestoreId = null;
      var restored = backups.filter(function (item) { return item.id === restoreId; })[0];
      if (restored) selectBackup(restored); else saveWorkspace();
   }

}

var BACKUP_ICONS = {
   star: '<polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2"/>',
   close: '<path d="M18 6 6 18M6 6l12 12"/>'
};

function backupIcon(name) {
   var span = el("span", { class: "backup-icon", "aria-hidden": "true" });
   // Static, trusted SVG markup only.
   span.innerHTML = '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">' + BACKUP_ICONS[name] + '</svg>';
   return span;
}

function pinLabel(pinned) {
   return pinned ? t("ui.backups.unpin") : t("ui.backups.pin");
}

// One pin/star control shared by the timeline rows and the dialog, so a version is marked the same way everywhere.
function pinButton(backup, extraClass) {
   var pinned = !!backup.protectedSnapshot;
   var button = el("button", {
      type: "button", class: "link icon-btn pin-btn" + (extraClass ? " " + extraClass : ""),
      "aria-pressed": String(pinned), "aria-label": pinLabel(pinned), title: (state.canEdit ? pinLabel(pinned) : t("ui.pinButton.youDoNotHave")),
      disabled: !state.canEdit, dataset: { backupId: backup.id }
   }, [backupIcon("star")]);
   button.addEventListener("click", function (event) {
      event.stopPropagation();
      setBackupProtection(backup, button.getAttribute("aria-pressed") !== "true");
   });
   return button;
}

var backupDialog = null;

function closeBackupDialog(restoreFocus) {
   if (!backupDialog) return;
   var current = backupDialog;
   backupDialog = null;
   document.removeEventListener("keydown", current.onKey);
   if (current.overlay.parentNode) current.overlay.parentNode.removeChild(current.overlay);
   state.backupsSelected = null;
   state.backupsPreview = null;
   saveWorkspace();
   Array.prototype.forEach.call(document.querySelectorAll(".backup-history-selectable"), function (row) {
      row.classList.remove("selected");
      row.setAttribute("aria-pressed", "false");
   });
   if (restoreFocus !== false && current.previousFocus && document.body.contains(current.previousFocus) && typeof current.previousFocus.focus === "function") {
      current.previousFocus.focus();
   }
}

function openBackupDialog(backup) {
   closeBackupDialog(false);
   var previousFocus = document.activeElement;
   var closeButton = el("button", { type: "button", class: "link icon-btn", "aria-label": t("ui.renderReview.close"), title: t("ui.renderReview.close"), onclick: function () { closeBackupDialog(true); } }, [backupIcon("close")]);
   var head = el("header", { class: "backup-dialog-head" }, [
      el("div", { class: "backup-dialog-heading" }, [
         el("h2", { id: "backup-dialog-title", text: formatStamp(backup.timestamp) }),
         el("p", { class: "muted small mono", id: "backup-dialog-sub", text: t("ui.openBackupDialog.snapshot", { id: String(backup.id || "").slice(0, 8), sizeBytes: formatBytes(backup.sizeBytes) }) })
      ]),
      el("div", { class: "backup-dialog-tools" }, [pinButton(backup, "backup-dialog-pin"), closeButton])
   ]);
   var body = el("div", { class: "backup-dialog-body", id: "backup-preview-host" }, [el("p", { class: "muted", text: t("ui.openBackupDialog.loadingPreview") })]);
   var foot = el("footer", { class: "backup-dialog-foot", id: "backup-dialog-foot" });
   var dialog = el("div", { class: "backup-dialog", role: "dialog", "aria-modal": "true", "aria-labelledby": "backup-dialog-title" }, [head, body, foot]);
   var overlay = el("div", { id: "backup-overlay-host", class: "confirm-overlay backup-overlay" }, [dialog]);
   overlay.addEventListener("click", function (event) { if (event.target === overlay) closeBackupDialog(true); });
   function onKey(event) {
      if (document.getElementById("confirm-overlay-host")) return; // a nested confirmation owns the keyboard
      if (event.key === "Escape") { event.preventDefault(); closeBackupDialog(true); return; }
      if (event.key !== "Tab") return;
      var focusable = Array.prototype.slice.call(dialog.querySelectorAll("button:not(:disabled), [href], input:not(:disabled), [tabindex]:not([tabindex='-1'])"));
      if (!focusable.length) { event.preventDefault(); return; }
      var first = focusable[0], last = focusable[focusable.length - 1];
      if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
      else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
   }
   document.addEventListener("keydown", onKey);
   document.body.appendChild(overlay);
   backupDialog = { overlay: overlay, dialog: dialog, onKey: onKey, previousFocus: previousFocus };
   closeButton.focus();
}

function selectBackup(backup) {
   state.backupsSelected = backup.id;
   state.backupsPreview = null;
   state.backupsPendingCode = null;
   stopBackupPoll();
   Array.prototype.forEach.call(document.querySelectorAll(".backup-history-selectable"), function (row) {
      var on = row.dataset.backupId === backup.id;
      row.classList.toggle("selected", on);
      row.setAttribute("aria-pressed", String(on));
   });
   openBackupDialog(backup);
   saveWorkspace();
   api("/api/backups/preview/" + encodeURIComponent(backup.id)).then(function (payload) {
      if (state.backupsSelected !== backup.id || !state.backupsOpen || !backupDialog) return;
      state.backupsPreview = payload;
      renderBackupPreview(payload);
   }).catch(function (error) {
      if (state.backupsSelected !== backup.id || !backupDialog) return;
      var host = document.getElementById("backup-preview-host");
      if (host) { host.textContent = ""; host.appendChild(errorBox(str(error && error.message, t("ui.backups.previewFailed")), function () { selectBackup(backup); })); }
   });
}

function renderBackupPreview(preview) {
   var host = document.getElementById("backup-preview-host");
   var foot = document.getElementById("backup-dialog-foot");
   if (!host || !foot) return;
   host.textContent = "";
   foot.textContent = "";
   var backup = preview.backup || {};
   var validation = preview.validation || {};

   // Keep the dialog's own header in step with the authoritative preview.
   var sub = document.getElementById("backup-dialog-sub");
   if (sub) sub.textContent = t("ui.openBackupDialog.snapshot", { id: String(backup.id || "").slice(0, 8), sizeBytes: formatBytes(backup.sizeBytes) });
   applyPinState(backup.id, !!backup.protectedSnapshot, true);

   var status = el("div", { class: "backup-status" });
   status.appendChild(el("span", { class: "badge pin backup-pin-badge" + (backup.protectedSnapshot ? "" : " hidden"), text: t("ui.renderBackupPreview.pinned") }));
   status.appendChild(el("span", { class: "badge", text: (preview.operation === "recreate" ? t("ui.renderBackupPreview.recreatesDeletedFile") : t("ui.renderBackupPreview.overwritesCurrentFile")) }));
   status.appendChild(el("span", { class: "badge " + (validation.ok ? "ok" : "warn"), text: validation.ok ? ((Number(validation.warnings) || 0) ? t("ui.backups.validatesWarnings", { count: validation.warnings }) : t("ui.backups.validates")) : t("ui.backups.willBeRefused") }));
   if (preview.privileged) status.appendChild(el("span", { class: "badge warn", text: t("ui.renderBackupPreview.privilegedAction") }));
   host.appendChild(status);

   var meta = el("ul", { class: "backup-meta" });
   meta.appendChild(el("li", null, [el("span", { class: "muted", text: t("ui.renderBackupPreview.target") }), el("span", { class: "mono", text: str(backup.targetPath) })]));
   meta.appendChild(el("li", null, [el("span", { class: "muted", text: t("ui.renderBackupPreview.currentFile") }), el("span", { text: (backup.targetExists ? t("ui.renderBackupPreview.existsReplacedRestoreRecovery") : t("ui.renderBackupPreview.missingRecreatedRestore")) })]));
   host.appendChild(meta);
   if (backup.unavailableReason) host.appendChild(el("p", { class: "muted small", text: t("ui.renderBackupPreview.restoreUnavailable", { unavailableReason: diagText(backup.unavailableText, backup.unavailableReason) }) }));
   if (preview.privileged) host.appendChild(el("p", { class: "muted small", text: t("ui.renderBackupPreview.snapshotContainsPrivilegedConsole") }));

   if (!validation.ok) {
      host.appendChild(el("h3", { text: t("ui.renderReview.validation") }));
      host.appendChild(el("p", { class: "muted", text: t("ui.renderBackupPreview.snapshotDoesNotValidate") }));
      var problems = el("ul", { class: "backup-validation" });
      (validation.feedback || []).forEach(function (item) {
         problems.appendChild(el("li", { class: "muted small", text: str(item.where) + ": " + str(feedbackDetail(item)) }));
      });
      host.appendChild(problems);
   }

   var diffRows = preview.diff || [];
   var added = 0, removed = 0;
   diffRows.forEach(function (line) { if (line.op === "+") added++; else if (line.op === "-") removed++; });
   var changesHead = el("div", { class: "backup-changes-head" }, [el("h3", { text: t("ui.renderBackupPreview.changesCurrentSnapshot") })]);
   if (!preview.diffUnavailable && (added || removed)) {
      changesHead.appendChild(diffStat(added, removed));
   }
   host.appendChild(changesHead);
   if (preview.diffUnavailable) {
      host.appendChild(el("p", { class: "muted", text: t("ui.renderBackupPreview.filesTooLargeLine") }));
   } else if (!(preview.diff || []).length) {
      host.appendChild(el("p", { class: "muted", text: (backup.targetExists ? t("ui.renderBackupPreview.noTextualDifferenceFrom") : t("ui.renderBackupPreview.currentFileMissingSnapshot")) }));
   } else {
      var box = el("pre", { class: "diff mono" });
      (preview.diff || []).forEach(function (line) {
         var op = str(line.op, " ");
         var kind = op === "+" ? " diff-add" : (op === "-" ? " diff-del" : "");
         box.appendChild(el("span", { class: "diff-line" + kind, text: op + " " + str(line.text) }));
      });
      host.appendChild(box);
      if (preview.diffTruncated) host.appendChild(el("p", { class: "muted small", text: t("ui.renderBackupPreview.diffTruncatedFirstChanged") }));
   }

   host.appendChild(el("details", { class: "backup-safety" }, [
      el("summary", { text: t("ui.renderBackupPreview.howRestoreProtected") }),
      el("p", { class: "muted small", text: t("ui.renderBackupPreview.restoreWholeFileChange") })
   ]));
   var panel = el("div", { class: "backup-restore-panel", id: "backup-restore-panel" });
   host.appendChild(panel);
   if (state.backupsPendingCode) panel.appendChild(el("p", { class: "muted", text: t("ui.renderBackupPreview.waitingConsoleChatConfirmation") }));

   // Footer: destructive action on the left, dismiss + the primary action on the right, all in the shared button styles.
   var pinned = !!backup.protectedSnapshot;
   foot.appendChild(el("button", {
      type: "button", class: "link danger", id: "backup-delete-btn", text: t("ui.renderBackupPreview.delete"),
      disabled: !state.canEdit || pinned,
      title: (pinned ? t("ui.renderBackupPreview.unpinVersionBeforeDeleting") : t("ui.renderBackupPreview.deleteSavedVersion")),
      onclick: function () { confirmDeleteBackup(backup); }
   }));
   foot.appendChild(el("span", { class: "backup-foot-spacer" }));
   foot.appendChild(el("button", { type: "button", class: "link", text: t("ui.renderReview.close"), onclick: function () { closeBackupDialog(true); } }));
   foot.appendChild(el("button", {
      type: "button", id: "backup-restore-btn", class: "primary" + (preview.wouldBeAccepted ? " danger" : ""), text: t("ui.renderBackupPreview.restoreVersion"),
      disabled: !state.canEdit || !preview.wouldBeAccepted || !!state.backupsPendingCode,
      title: (!state.canEdit ? t("ui.renderBackupPreview.youDoNotHave") : (preview.wouldBeAccepted ? t("ui.backups.restoreThis") : t("ui.backups.wouldBeRefused"))),
      onclick: function () { guardUnsaved(function () { startBackupRestore(backup.id); }); }
   }));
}

// Updates every pin control for one snapshot in place (timeline row, dialog header, badge, delete guard) without a reload.
function applyPinState(id, pinned, quiet) {
   if (!id) return;
   Array.prototype.forEach.call(document.querySelectorAll(".pin-btn"), function (button) {
      if (button.dataset.backupId !== id) return;
      button.setAttribute("aria-pressed", String(pinned));
      button.setAttribute("aria-label", pinLabel(pinned));
      if (state.canEdit) button.title = pinLabel(pinned);
   });
   Array.prototype.forEach.call(document.querySelectorAll(".backup-history-selectable"), function (row) {
      if (row.dataset.backupId === id) row.classList.toggle("pinned", pinned);
   });
   var badge = document.querySelector(".backup-pin-badge");
   if (badge) badge.classList.toggle("hidden", !pinned);
   var del = document.getElementById("backup-delete-btn");
   if (del) {
      del.disabled = !state.canEdit || pinned;
      del.title = (pinned ? t("ui.renderBackupPreview.unpinVersionBeforeDeleting") : t("ui.renderBackupPreview.deleteSavedVersion"));
   }
   if (state.backupsPreview && state.backupsPreview.backup && state.backupsPreview.backup.id === id) {
      state.backupsPreview.backup.protectedSnapshot = pinned;
   }
}

function setBackupProtection(backup, protect) {
   if (!state.canEdit || !backup || !backup.id) {
      toast(t("ui.setBackupProtection.youDoNotHave"), "error");
      return;
   }
   api("/api/backups/protect", { method: "POST", body: { id: backup.id, protected: !!protect } }).then(function (body) {
      backup.protectedSnapshot = !!body.protected;
      applyPinState(backup.id, !!body.protected);
      toast((body.protected ? t("ui.setBackupProtection.versionPinnedKeptFrom") : t("ui.setBackupProtection.versionUnpinnedAutomaticCleanup")), "success");
   }).catch(function (error) {
      toast(t("ui.setBackupProtection.couldNotChangePin", { message: str(error && error.message) }), "error");
   });
}

function confirmDeleteBackup(backup) {
   if (!state.canEdit || !backup || !backup.id) {
      toast(t("ui.confirmDeleteBackup.youDoNotHave"), "error");
      return;
   }
   showConfirmDialog({
      title: t("ui.confirmDeleteBackup.deleteBackupSnapshot"),
      message: t("ui.backups.deleteConfirm", { file: str(backup.targetPath, t("ui.backups.selectedFile")) }),
      confirmLabel: t("ui.confirmDeleteBackup.deleteBackup"),
      cancelLabel: t("ui.confirmDeleteBackup.keepBackup"),
      danger: true,
      onConfirm: function () {
         api("/api/backups/delete", { method: "POST", body: { id: backup.id } }).then(function (body) {
            if (!body.deleted) {
               toast(t("ui.confirmDeleteBackup.backupWasNotDeleted"), "error");
               loadBackupBody();
               return;
            }
            closeBackupDialog(false);
            state.backupsPendingCode = null;
            stopBackupPoll();
            toast(t("ui.confirmDeleteBackup.backupSnapshotDeletedLive"), "success");
            loadBackupBody();
         }).catch(function (error) {
            toast(t("ui.confirmDeleteBackup.couldNotDeleteBackup", { message: str(error && error.message) }), "error");
         });
      }
   });
}

function startBackupRestore(id) {
   if (!state.canEdit) { toast(t("ui.startBackupRestore.youDoNotHave"), "error"); return; }
   api("/api/backups/restore", { method: "POST", body: { id: id } }).then(function (body) {
      renderBackupConsoleHandoff(body);
   }).catch(function (error) {
      if (error && error.status === 409 && error.body && error.body.confirmationRequired) {
         renderBackupConsoleHandoff(error.body);
         return;
      }
      if (error && error.status === 409) {
         toast(str(error && error.message, t("ui.backups.changed")), "error");
         loadBackupBody();
         return;
      }
      toast(t("ui.startBackupRestore.couldNotStartRestore", { message: str(error && error.message) }), "error");
   });
}

// The restore button is locked while a one-time code is outstanding, and unlocked again if the code lapses or fails.
function setBackupRestoreWaiting(waiting) {
   var button = document.getElementById("backup-restore-btn");
   if (!button) return;
   var preview = state.backupsPreview;
   if (waiting) {
      button.disabled = true;
      button.title = t("ui.setBackupRestoreWaiting.waitingConsoleConfirmation");
      return;
   }
   button.disabled = !state.canEdit || !preview || !preview.wouldBeAccepted;
   button.title = (!state.canEdit ? t("ui.renderBackupPreview.youDoNotHave") : (preview && preview.wouldBeAccepted ? t("ui.backups.restoreThis") : t("ui.backups.wouldBeRefused")));
}

function renderBackupConsoleHandoff(body) {
   state.backupsPendingCode = body.code || null;
   var panel = document.getElementById("backup-restore-panel");
   if (!panel) return;
   panel.textContent = "";
   var command = str(body.command, "/velocityconduit weditor restore " + str(body.code, "") + " confirm");
   panel.appendChild(el("h3", { text: t("ui.renderBackupConsoleHandoff.confirmProxyConsole") }));
   panel.appendChild(el("p", { class: "muted", text: serverMessage(body, t("ui.backups.confirmInConsole")) }));
   panel.appendChild(el("div", { class: "backup-command" }, [
      el("pre", { class: "mono", text: command }),
      el("button", { type: "button", class: "primary", text: t("ui.renderBackupConsoleHandoff.copy"), onclick: function () { copyText(command); } })
   ]));
   panel.appendChild(el("div", { class: "backup-wait", role: "status" }, [
      el("span", { class: "backup-wait-dot", "aria-hidden": "true" }),
      el("span", { text: t("ui.renderBackupConsoleHandoff.waitingConfirmationViewUpdates") }),
      el("button", { type: "button", class: "link", text: t("ui.renderBackupConsoleHandoff.checkNow"), onclick: function () { pollBackupRestore(body.code, true); } })
   ]));
   panel.appendChild(el("p", { class: "muted small", text: t("ui.renderBackupConsoleHandoff.nothingWrittenUntilCommand") }));
   setBackupRestoreWaiting(true);
   if (panel.scrollIntoView) panel.scrollIntoView({ block: "nearest" });
   if (state.backupsPendingCode) {
      stopBackupPoll();
      state.backupsPoll = setInterval(function () { pollBackupRestore(state.backupsPendingCode, false); }, 3000);
   }
}

function pollBackupRestore(code, manual) {
   if (!code) return;
   api("/api/backups/restore/" + encodeURIComponent(code)).then(function (body) {
      var status = body && body.status;
      if (status === "confirmed") {
         stopBackupPoll();
         state.backupsPendingCode = null;
         var message = serverMessage(body, body.restored ? t("ui.backups.restoreComplete") : t("ui.backups.restoreFailed"));
         if (body.recoveryBackup) message += t("ui.pollBackupRestore.recoveryBackup", { recoveryBackup: body.recoveryBackup });
         toast(message, body.restored ? "success" : "error");
         // The list refresh alone is insufficient: an open detail pane otherwise keeps the pre-restore
         // enabled state and preview. Refresh the selected definition from the authoritative backend too.
         if (body.restored) {
            var restoredPath = String(body.targetPath || "");
            var restoredParts = restoredPath.split("/");
            var restoredKind = restoredParts.length > 1 ? restoredParts[0] : "";
            var restoredName = restoredParts.length > 1 ? restoredParts[restoredParts.length - 1] : "";
            var selectedFile = state.detail && state.detail.file ? String(state.detail.file).split("/").pop() : state.targetFileName;
            if (restoredKind === state.kind && restoredName && selectedFile === restoredName && state.selected) {
               delete state.enabledOverrides[definitionKey(state.kind, state.selected)];
            }
            if (state.draft && restoredName) {
               var draftPath = String(state.draft.file || "");
               var draftFile = draftPath.split("/").pop();
               var draftKind = String(state.draft.kind || "");
               var expectedDraftKind = restoredKind === "commands" ? "command" : "trigger";
               var sameDraftKind = draftKind === restoredKind || draftKind === expectedDraftKind
                  || draftPath.indexOf(restoredKind + "/") >= 0;
               if (draftFile === restoredName && sameDraftKind) {
                  state.draft = null;
                  state.awaitingConsoleApply = false;
                  hideReview();
                  renderDraftPanel();
               }
            }
            refreshDetail();
         }
         loadList();
         if (body.restored) {
            // The version on disk has changed, so the open preview is stale; close it and show the refreshed history.
            closeBackupDialog(false);
         } else {
            setBackupRestoreWaiting(false);
            var failedPanel = document.getElementById("backup-restore-panel");
            if (failedPanel) {
               failedPanel.textContent = "";
               failedPanel.appendChild(el("p", { class: "muted", text: t("ui.pollBackupRestore.restoreDidNotComplete", { message: message }) }));
            }
            return;
         }
         state.backupsSelected = null;
         state.backupsPreview = null;
         loadBackupBody();
         return;
      }
      if (status === "unknown") {
         stopBackupPoll();
         state.backupsPendingCode = null;
         setBackupRestoreWaiting(false);
         var lapsedPanel = document.getElementById("backup-restore-panel");
         if (lapsedPanel) {
            lapsedPanel.textContent = "";
            lapsedPanel.appendChild(el("p", { class: "muted", text: t("ui.pollBackupRestore.restoreCodeExpiredWas") }));
         }
         if (manual) toast(t("ui.pollBackupRestore.restoreCodeHasExpired"), "info");
         return;
      }
      if (manual) toast(t("ui.pollBackupRestore.stillWaitingConsoleConfirmation"), "info");
   }).catch(function (error) {
      if (manual) toast(t("ui.pollBackupRestore.couldNotReadRestore", { message: str(error && error.message) }), "error");
   });
}

// The server's help text is the English catalog's help.api.* messages; show the reader's language by looking it up.
var HELP_INDEX = { bundle: null, map: {} };
function helpT(text) {
  var source = text === null || text === undefined ? "" : String(text);
  var english = I18N.bundles[DEFAULT_LOCALE];
  if (!english || I18N.locale === DEFAULT_LOCALE) return source;
  if (HELP_INDEX.bundle !== english) {
    var map = {};
    Object.keys(english).forEach(function (key) {
      if (key.indexOf("help.api.") === 0 && typeof english[key] === "string") map[english[key]] = key;
    });
    HELP_INDEX.bundle = english;
    HELP_INDEX.map = map;
  }
  var key = HELP_INDEX.map[source];
  var active = I18N.bundles[I18N.locale];
  return key && active && typeof active[key] === "string" ? active[key] : source;
}

function helpPanel(help) {
  var wrap = el("div", { class: "help-panel" });
  wrap.appendChild(el("h3", { text: t("help.quickStart") }));
  var steps = el("ol", { class: "help-steps" });
  (help.quickStart || []).forEach(function (step) { steps.appendChild(el("li", { text: helpT(step) })); });
  wrap.appendChild(steps);

  if ((help.workflows || []).length) wrap.appendChild(el("h3", { text: t("help.howTo") }));
  var workflows = el("div", { class: "help-workflows" });
  (help.workflows || []).forEach(function (workflow) {
    var card = el("section", { class: "help-card" });
    card.appendChild(el("h4", { text: workflow.title ? helpT(workflow.title) : t("help.workflow") }));
    if (workflow.description) card.appendChild(el("p", { class: "muted", text: helpT(workflow.description) }));
    var list = el("ol", { class: "help-workflow-steps" });
    (workflow.steps || []).forEach(function (step) { list.appendChild(el("li", { text: helpT(step) })); });
    card.appendChild(list);
    workflows.appendChild(card);
  });
  wrap.appendChild(workflows);

  function legendBlock(title, rows) {
    if (!rows || !rows.length) return;
    wrap.appendChild(el("h3", { text: title }));
    var list = el("ul", { class: "help-legend" });
    (rows || []).forEach(function (row) {
      list.appendChild(el("li", null, [
        el("span", { class: "badge", text: helpT(row.label) }),
        el("span", { text: helpT(row.text) })
      ]));
    });
    wrap.appendChild(list);
  }

  legendBlock(t("help.commonIssues"), help.troubleshooting);
  legendBlock(t("help.sources"), help.sourceLegend);
  legendBlock(t("help.previewResults"), help.previewLegend);

  if ((help.safety || []).length) {
    wrap.appendChild(el("h3", { text: t("help.safety") }));
    var notes = el("ul", { class: "help-notes" });
    help.safety.forEach(function (note) { notes.appendChild(el("li", { class: "muted", text: helpT(note) })); });
    wrap.appendChild(notes);
  }
  return wrap;
}

function showFileNameDialog(opts) {
  var input = el("input", {
    type: "text",
    id: "yaml-file-name",
    maxlength: "69",
    autocomplete: "off",
    placeholder: t("ui.showFileNameDialog.sharedYml"),
    "aria-label": t("ui.showFileNameDialog.yamlFilename")
  });
  input.value = opts.initialValue || "";
  var content = el("div", { class: "file-name-dialog-field" }, [
    el("label", { text: t("ui.showFileNameDialog.filename"), for: "yaml-file-name" }),
    input,
    el("p", { class: "muted small", text: t("ui.showFileNameDialog.useLettersDigitsYml") })
  ]);
  showConfirmDialog({
    title: opts.title,
    message: opts.message,
    confirmLabel: opts.confirmLabel || t("ui.common.save"),
    cancelLabel: t("ui.showFileNameDialog.cancel"),
    content: content,
    initialFocus: input,
    onConfirm: function () {
      var name = input.value.trim();
      if (name && !/\.(?:yml|yaml)$/i.test(name)) name += ".yml";
      opts.onSubmit(name);
    }
  });
  input.addEventListener("keydown", function (event) {
    if (event.key === "Enter") {
      event.preventDefault();
      var button = document.querySelector("#confirm-overlay-host .confirm-dialog .primary");
      if (button) button.click();
    }
  });
}

function openCreateFileDialog() {
  if (!state.canEdit || state.helpOpen) return;
  showFileNameDialog({
    title: t("ui.openCreateFileDialog.createYamlFile"),
    message: t("ui.openCreateFileDialog.createEmptySourceFile", { kind: state.kind }),
    confirmLabel: t("ui.openCreateFileDialog.createFile"),
    onSubmit: function (name) {
      api("/api/" + state.kind + "/files", { method: "POST", body: { name: name } }).then(function (body) {
        toast(serverMessage(body, t("ui.files.created")), "success");
        state.query = "";
        var query = document.getElementById("query");
        if (query) query.value = "";
        loadList();
      }).catch(function (error) {
        toast(t("ui.openCreateFileDialog.couldNotCreateYaml", { message: str(error && error.message) }), "error");
      });
    }
  });
}

function openRenameFileDialog(file) {
  if (!state.canEdit || state.helpOpen || !file || !file.name) return;
  var sensitive = file.origin === "default" || file.origin === "manual";
  showFileNameDialog({
    title: t("ui.openRenameFileDialog.renameYamlFile"),
    message: (sensitive ? t("ui.files.renameSensitive", { origin: file.origin }) + " " : "")
      + t("ui.files.renameConfirm", { file: file.name }),
    initialValue: file.name,
    confirmLabel: t("ui.openRenameFileDialog.renameFile"),
    onSubmit: function (name) {
      if (name === file.name) {
        toast(t("ui.openRenameFileDialog.filenameUnchanged"), "info");
        return;
      }
      api("/api/" + state.kind + "/files/" + encodeURIComponent(file.name), {
        method: "PATCH",
        body: { name: name, fingerprint: file.fingerprint, confirmed: true }
      }).then(function (body) {
        toast(serverMessage(body, t("ui.files.renamed")) + (body.backup ? " " + t("ui.files.backup", { backup: body.backup }) : ""), "success");
        if (state.targetFileName === file.name) state.targetFileName = str(body.path, "").split("/").pop() || state.targetFileName;
        refreshAfterFileMutation(file.path, false);
      }).catch(function (error) {
        toast(t("ui.openRenameFileDialog.couldNotRenameYaml", { message: str(error && error.message) }), "error");
        if (error && error.status === 409) loadList();
      });
    }
  });
}

function confirmDeleteFile(file) {
  if (!state.canEdit || state.helpOpen || !file || !file.name) return;
  var sensitive = file.origin === "default" || file.origin === "manual";
  showConfirmDialog({
    title: t("ui.confirmDeleteFile.deleteYamlFile"),
    message: (sensitive ? t("ui.files.deleteSensitive", { origin: file.origin }) + " " : "")
      + t("ui.files.deleteConfirm", { file: file.path, count: Number(file.definitions || 0) }),
    confirmLabel: t("ui.confirmDeleteFile.deleteFile"),
    danger: true,
    onConfirm: function () {
      api("/api/" + state.kind + "/files/" + encodeURIComponent(file.name), {
        method: "DELETE",
        body: { fingerprint: file.fingerprint, confirmed: true }
      }).then(function (body) {
        var message = serverMessage(body, t("ui.files.deleted"));
        if (body.backup) message += t("ui.setDefinitionEnabled.backup", { backup: body.backup });
        toast(message, body.defaultRecreated ? "info" : "success");
        refreshAfterFileMutation(file.path, true);
      }).catch(function (error) {
        if (error && error.body && error.body.needsConsoleConfirmation) {
          renderConsoleConfirm(error.body);
          return;
        }
        toast(t("ui.confirmDeleteFile.couldNotDeleteYaml", { message: str(error && error.message) }), "error");
        if (error && error.status === 409) loadList();
      });
    }
  });
}

function refreshAfterFileMutation(path, deleted) {
  state.chainCache = null;
  var selectedFile = state.detail && state.detail.file;
  if (deleted && selectedFile === path) {
    state.selected = null;
    state.detail = null;
    state.detailSeq++;
    state.restoreSelection = null;
    renderDetailMessage(PLACEHOLDER);
    saveWorkspace();
  } else if (state.selected) {
    state.restoreSelection = state.selected;
  }
  loadList();
}

// M10 add: the Add Command / Add Trigger form. It collects only the minimum (a name and, for a trigger, the starting
// event) and posts to the shared create route; every field is validated server-side. Nothing is
// written: the server puts the new definition in the detached draft, which the detail pane then opens in its editor.
function openAddDialog() {
  if (!state.canEdit) return;
  guardUnsaved(buildAddDialog);
}

function buildAddDialog() {
  hideReview();
  var kind = state.kind;
  var isTrigger = kind === "triggers";
  var detail = document.getElementById("detail");
  detail.textContent = "";
  state.detail = null;
  // The form replaces the open definition: cancel in-flight loads and clear the stale highlight in the Explorer.
  state.detailSeq++;
  state.actionSeq++;
  state.selected = null;
  markSelected();
  saveWorkspace();

  var form = el("div", { class: "add-dialog editor" });
  form.appendChild(el("h2", { text: (isTrigger ? t("ui.buildAddDialog.addTrigger") : t("ui.buildAddDialog.addCommand")) }));
  form.appendChild(el("p", { class: "muted", text: t("ui.buildAddDialog.createdYourDetachedDraft") }));

  var nameInput = el("input", { id: "add-name", type: "text", placeholder: t("ui.subcommandEditor.nameLettersDigits"), autocomplete: "off", maxlength: "64" });
  form.appendChild(el("label", { text: t("ui.buildAddDialog.name"), for: "add-name" }));
  form.appendChild(nameInput);

  var targetFileSelect = el("select", { id: "add-target-file", "aria-label": t("ui.buildAddDialog.targetYamlFile") });
  var preferredFile = state.targetFileName;
  if (!preferredFile && state.detail && typeof state.detail.file === "string") {
    var detailParts = state.detail.file.replace(/\\/g, "/").split("/");
    preferredFile = detailParts[detailParts.length - 1];
  }
  if (!preferredFile && state.items.length) {
    var selectedItem = state.items.filter(function (item) { return item.name === state.selected; })[0];
    if (selectedItem && selectedItem.file) preferredFile = selectedItem.file.split("/").pop();
  }
  if (!preferredFile) {
    var managed = state.files.filter(function (file) { return file.origin === "editor"; })[0];
    var defaultFile = state.files.filter(function (file) { return file.origin === "default"; })[0];
    preferredFile = managed ? managed.name : (defaultFile ? defaultFile.name : (state.files[0] && state.files[0].name));
  }
  (state.files || []).forEach(function (file) {
    targetFileSelect.appendChild(el("option", {
      value: file.name,
      text: file.name + " · " + str(file.origin, "source")
    }));
  });
  if (state.files.length) {
    targetFileSelect.value = state.files.some(function (file) { return file.name === preferredFile; })
      ? preferredFile : state.files[0].name;
    state.targetFileName = targetFileSelect.value;
  } else {
    targetFileSelect.appendChild(el("option", { value: "", text: t("ui.buildAddDialog.noYamlFilesAvailable") }));
    targetFileSelect.disabled = true;
  }
  form.appendChild(el("label", { text: t("ui.buildAddDialog.yamlFile"), for: "add-target-file" }));
  form.appendChild(targetFileSelect);
  form.appendChild(el("p", { class: "muted small", text: t("ui.buildAddDialog.newDefinitionWillAdded") }));
  targetFileSelect.addEventListener("change", function () {
    state.targetFileName = targetFileSelect.value || null;
    renderList(state.listBody);
  });
  decorateSelect(targetFileSelect);

  var eventSelect = null;
  if (isTrigger) {
    eventSelect = el("select", { id: "add-event" });
    (state.triggerEvents || []).forEach(function (event) { eventSelect.appendChild(el("option", { value: event, text: event })); });
    form.appendChild(el("label", { text: t("ui.buildAddDialog.startingEvent"), for: "add-event" }));
    form.appendChild(eventSelect);
    form.appendChild(el("p", { class: "muted small", text: t("ui.buildAddDialog.scopeConditionsHandlersEdited") }));
  } else {
    form.appendChild(el("p", { class: "muted small", text: t("ui.buildAddDialog.chooseCommandTypeFields") }));
  }

  form.appendChild(el("p", { id: "add-error", class: "validation error hidden" }));
  var create = el("button", { type: "button", class: "primary", text: (isTrigger ? t("ui.buildAddDialog.createTrigger") : t("ui.buildAddDialog.createCommand")) });
  create.addEventListener("click", function () {
    if (create.disabled) return;
    create.disabled = true;
    submitAdd(kind, nameInput, eventSelect, targetFileSelect, function () { create.disabled = false; });
  });
  nameInput.addEventListener("keydown", function (e) { if (e.key === "Enter") { e.preventDefault(); create.click(); } });
  form.appendChild(el("div", { class: "apply-actions" }, [
    create,
    el("button", { type: "button", class: "link", text: t("ui.showFileNameDialog.cancel"), onclick: function () { renderDetailMessage(PLACEHOLDER); } })
  ]));

  detail.appendChild(form);
  nameInput.addEventListener("input", function () { clearValidationForInput(nameInput); });
  if (eventSelect) {
    eventSelect.addEventListener("change", function () { clearValidationForInput(eventSelect); });
    decorateSelect(eventSelect);
  }
  scrollDetailIntoView();
  nameInput.focus({ preventScroll: isCompactLayout() });
}

function showAddError(message, targetId) {
  var err = document.getElementById("add-error");
  if (err) { err.textContent = ""; err.classList.add("hidden"); }
  var target = document.getElementById(targetId || "add-name");
  if (target) markValidationTarget(target, "ERROR");
  toast(t("ui.showAddError.createDefinition", { message: message }), "error", target ? function () {
    focusValidationTarget(target, { targetId: targetId || "add-name" });
  } : null, "validation", target ? target.id : null);
}

function submitAdd(kind, nameInput, eventSelect, targetFileSelect, done) {
  done = typeof done === "function" ? done : function () {};
  var name = (nameInput.value || "").trim();
  if (!name) { showAddError(t("ui.add.enterName"), "add-name"); done(); return; }
  var targetFile = targetFileSelect && targetFileSelect.value;
  if (!targetFile) { showAddError(t("ui.add.chooseFile"), "add-target-file"); done(); return; }
  var body = { name: name, targetFile: targetFile };
  if (kind === "triggers") {
    body.event = eventSelect ? eventSelect.value : "";
  }
  api("/api/" + kind, { method: "POST", body: body }).then(function (resp) {
    state.targetFileName = targetFile;
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    renderDraftPanel();
    state.selected = resp.name || name;
    state.restoreSelection = null;
    state.revealSelection = true;
    loadList();
    loadDetail({ name: state.selected });
    toast(t("ui.submitAdd.createdDraftFinishThen"), "info");
  }).catch(function (error) {
    showAddError(error.message || t("ui.add.failed"), "add-name");
    done();
  });
}

// Trigger event and scope are one settings transaction. Keep Scope available as soon as interval is selected,
// rather than freezing its visibility to the event set that happened to be loaded when this form was opened.
function triggerFieldValue(trigger, key) {
  return trigger && trigger.values && Object.prototype.hasOwnProperty.call(trigger.values, key)
    ? trigger.values[key] : undefined;
}

function triggerFieldText(value) {
  if (value === undefined || value === null) return "";
  return Array.isArray(value) ? value.join(", ") : String(value);
}

function triggerFieldJson(value) {
  return JSON.stringify(value === undefined || value === null ? [] : value, null, 2);
}

// M13F F6: the condition vocabulary (leaves, their value shape, groups, depth limit) comes from the server's condition
// registry through the trigger settings, never from lists in this file. A leaf is edited by its value kind.
function triggerConditionSchema(trigger, key) {
  var all = (trigger && trigger.conditionSchema) || {};
  return all[key === "proxy_conditions" ? "proxy" : "player"] || { leaves: [], groups: [], maxDepth: 8 };
}

// M16: "Needs VeloAuth: Not installed" for an event or condition whose integration is not active. The server only sends
// needsName / needsState for those, so an active integration (or none) adds nothing.
function integrationNeedsText(item) {
  if (!item || !item.needsState) return "";
  var states = {
    absent: t("configs.integrationState.absent"),
    incompatible: t("configs.integrationState.incompatible"),
    failed: t("configs.integrationState.failed"),
    disabled: t("configs.integrationState.disabled")
  };
  return t("ui.integrationNeeds", { name: String(item.needsName || ""), state: states[item.needsState] || String(item.needsState) });
}

function triggerConditionLeaf(schema, type) {
  var leaves = schema.leaves || [];
  for (var i = 0; i < leaves.length; i++) if (leaves[i].id === type) return leaves[i];
  return null;
}

function triggerConditionNames(schema) {
  return (schema.leaves || []).map(function (leaf) { return leaf.id; }).concat(schema.groups || []);
}

function isWholeNonNegative(value) {
  return typeof value !== "object" && /^(?:0|[1-9]\d*)$/.test(String(value));
}

// A value is representable when its shape fits the leaf's kind; the server parser still decides whether it is valid.
function triggerConditionValueFits(kind, value) {
  if (kind === "boolean") return value === true || value === false || /^(true|false)$/i.test(String(value));
  if (kind === "count_or_range") {
    if (value && typeof value === "object") {
      if (Array.isArray(value)) return false;
      var bounds = Object.keys(value);
      return bounds.every(function (field) { return (field === "min" || field === "max") && isWholeNonNegative(value[field]); });
    }
    return isWholeNonNegative(value);
  }
  if (kind === "text_or_list") {
    var values = Array.isArray(value) ? value : [value];
    return values.length > 0 && values.every(function (item) { return item !== null && item !== undefined && typeof item !== "object"; });
  }
  return value !== null && value !== undefined && typeof value !== "object";
}

function normaliseTriggerConditionTree(raw, schema) {
  if (!Array.isArray(raw)) return null;
  var groups = schema.groups || [];
  function cloneNode(node) {
    if (!node || typeof node !== "object" || Array.isArray(node)) return null;
    var keys = Object.keys(node);
    if (keys.length !== 1) return null;
    var type = keys[0];
    var value = node[type];
    if (groups.indexOf(type) >= 0) {
      var children = Array.isArray(value) ? value : (value && typeof value === "object" ? [value] : null);
      if (!children) return null;
      var cloned = [];
      for (var i = 0; i < children.length; i++) {
        var child = cloneNode(children[i]);
        if (!child) return null;
        cloned.push(child);
      }
      var group = {};
      group[type] = cloned;
      return group;
    }
    var leafDef = triggerConditionLeaf(schema, type);
    if (!leafDef || !triggerConditionValueFits(leafDef.kind, value)) return null;
    var leaf = {};
    try { leaf[type] = value === undefined ? null : JSON.parse(JSON.stringify(value)); }
    catch (error) { return null; }
    return leaf;
  }
  var result = [];
  for (var i = 0; i < raw.length; i++) {
    var node = cloneNode(raw[i]);
    if (!node) return null;
    result.push(node);
  }
  return result;
}

function defaultTriggerConditionNode(type, schema) {
  var groups = schema.groups || [];
  var first = (schema.leaves || [])[0];
  if (groups.indexOf(type) >= 0) {
    var child = {};
    if (first) child[first.id] = JSON.parse(JSON.stringify(first.default === undefined ? "" : first.default));
    var group = {};
    group[type] = first ? [child] : [];
    return group;
  }
  var leaf = triggerConditionLeaf(schema, type);
  var node = {};
  node[type] = leaf ? JSON.parse(JSON.stringify(leaf.default === undefined ? "" : leaf.default)) : "";
  return node;
}

// Registered servers and online players from the proxy, for value suggestions and condition tests. Cached briefly so
// several editors on one page share a request; a failure just means no suggestions.
var liveFactsCache = null;
function loadLiveFacts() {
  var now = Date.now();
  if (liveFactsCache && now - liveFactsCache.at < 20000) return liveFactsCache.promise;
  var promise = api("/api/live").catch(function () { return { available: false, servers: [], players: [], onlinePlayers: 0 }; });
  liveFactsCache = { at: now, promise: promise };
  return promise;
}

function createTriggerConditionEditor(trigger, key) {
  var raw = triggerFieldValue(trigger, key);
  if (raw === undefined || raw === null) raw = [];
  var schema = triggerConditionSchema(trigger, key);
  var tree = normaliseTriggerConditionTree(raw, schema);
  if (!tree) return null;

  var proxy = key === "proxy_conditions";
  var groups = schema.groups || [];
  var firstLeaf = (schema.leaves || [])[0];
  var firstLeafId = firstLeaf ? firstLeaf.id : "";
  // Safe limits come from the server's parsers (ConditionLimits); 0 means the server sent none, so none is enforced here.
  var limits = schema.limits || {};
  var maxNodes = Number(limits.maxNodes) || 0;
  var maxValues = Number(limits.maxValues) || 0;
  var maxTextLength = Number(limits.maxTextLength) || 0;
  function countNodes(list) {
    var total = 0;
    (Array.isArray(list) ? list : []).forEach(function (node) {
      total += 1;
      var type = node && typeof node === "object" ? Object.keys(node)[0] : null;
      if (type && (schema.groups || []).indexOf(type) >= 0 && Array.isArray(node[type])) total += countNodes(node[type]);
    });
    return total;
  }
  // Whether `extra` more conditions or groups still fit; a new group counts its first condition too.
  function hasRoom(extra) { return !maxNodes || countNodes(root._conditionValue || tree) + extra <= maxNodes; }
  function limitText() { return t("ui.createTriggerConditionEditor.limitReached", { max: maxNodes }); }
  function limitAdd(button, extra) {
    if (!hasRoom(extra)) { button.disabled = true; button.title = limitText(); }
    return button;
  }
  var root = el("div", {
    id: "trigger-field-" + key,
    class: "trigger-condition-editor",
    tabindex: "-1",
    "aria-label": (proxy ? t("ui.createTriggerConditionEditor.proxyConditionBuilder") : t("ui.createTriggerConditionEditor.playerConditionBuilder"))
  });
  root._conditionValue = tree;
  var groupInfo = schema.groupInfo || {};
  var subject = tx(schema.subject || "");

  // ---- reading a condition as words ----
  function leafPhrase(id, negated) {
    var leaf = triggerConditionLeaf(schema, id);
    if (leaf && leaf.label) return negated ? (leaf.negLabel ? tx(leaf.negLabel) : "not " + tx(leaf.label)) : tx(leaf.label);
    var plain = String(id).replace(/_/g, " ");
    return negated ? "not " + plain : plain;
  }
  function isGroupNode(node) { return groups.indexOf(Object.keys(node)[0]) >= 0; }
  function valueWords(id, value) {
    var leaf = triggerConditionLeaf(schema, id);
    if (leaf && leaf.kind === "boolean") return "";
    if (Array.isArray(value)) return value.length ? value.join(" or ") : "…";
    if (value && typeof value === "object") {
      var hasMin = value.min !== undefined && value.min !== null && value.min !== "";
      var hasMax = value.max !== undefined && value.max !== null && value.max !== "";
      if (hasMin && hasMax) return t("ui.createTriggerConditionEditor.between", { value: value.min, value2: value.max });
      if (hasMin) return t("ui.createTriggerConditionEditor.atLeast", { value: value.min });
      if (hasMax) return t("ui.createTriggerConditionEditor.atMost", { value: value.max });
      return "…";
    }
    return value === "" || value === null || value === undefined ? "…" : String(value);
  }
  // A leaf, or a 'not' around one leaf, is one row: what is checked, whether it must hold, and the value.
  function asRow(node) {
    var id = Object.keys(node)[0];
    var value = node[id];
    if (id === "not" && groups.indexOf("not") >= 0 && Array.isArray(value) && value.length === 1 && !isGroupNode(value[0])) {
      var inner = Object.keys(value[0])[0];
      return { id: inner, negated: true, value: value[0][inner] };
    }
    if (isGroupNode(node)) return null;
    var leaf = triggerConditionLeaf(schema, id);
    if (leaf && leaf.kind === "boolean") {
      return { id: id, negated: value === false || String(value).toLowerCase() === "false", value: true };
    }
    return { id: id, negated: false, value: value };
  }
  function rowNode(row) {
    var leaf = triggerConditionLeaf(schema, row.id);
    var node = {};
    if (leaf && leaf.kind === "boolean") { node[row.id] = !row.negated; return node; }
    node[row.id] = row.value;
    if (!row.negated) return node;
    return { not: [node] };
  }
  function sentence(list, joiner) {
    return list.map(function (node) {
      var row = asRow(node);
      if (row) {
        var words = valueWords(row.id, row.value);
        return leafPhrase(row.id, row.negated) + (words ? " " + words : "");
      }
      var type = Object.keys(node)[0];
      var children = Array.isArray(node[type]) ? node[type] : [];
      if (type === "any") return "(" + sentence(children, t("ui.conditions.or")) + ")";
      if (type === "not") return t("ui.conditions.notGroup", { inner: sentence(children, t("ui.flow.and")) });
      return "(" + sentence(children, t("ui.flow.and")) + ")";
    }).join(joiner);
  }
  function summaryText() {
    if (!tree.length) return t("ui.createTriggerConditionEditor.noConditionsActionsRun");
    var simple = simpleShape();
    var body = simple ? sentence(simple.rows.map(rowNode), simple.mode === "any" ? " or " : " and ") : sentence(tree, " and ");
    return t("ui.createTriggerConditionEditor.runsOnlyIf", { subject: (subject ? subject + " " : ""), body: body });
  }
  function updateSummary() {
    var node = root.querySelector(".trigger-condition-summary");
    if (node) node.textContent = summaryText();
    if (lastTest) { lastTest = null; markRows(); }
  }

  // ---- simple list: Match all / any over rows; anything else needs the group builder ----
  function simpleShape() {
    var mode = "all";
    var list = tree;
    if (tree.length === 1 && Object.keys(tree[0])[0] === "any" && Array.isArray(tree[0].any)) {
      mode = "any";
      list = tree[0].any;
    }
    var rows = [];
    for (var i = 0; i < list.length; i++) {
      var row = asRow(list[i]);
      if (!row) return null;
      rows.push(row);
    }
    return { mode: mode, rows: rows };
  }
  function writeSimple(shape) {
    var nodes = shape.rows.map(rowNode);
    tree = shape.mode === "any" && nodes.length > 0 ? [{ any: nodes }] : nodes;
    root._conditionValue = tree;
  }
  // The group builder stays chosen across redraws of this trigger; a tree the simple list cannot show always needs it.
  var modeKey = (trigger && trigger.name ? trigger.name : "") + ":" + key;
  state.conditionAdvanced = state.conditionAdvanced || Object.create(null);
  var advanced = !simpleShape() || state.conditionAdvanced[modeKey] === true;
  function setAdvanced(on) {
    advanced = on;
    state.conditionAdvanced[modeKey] = on;
    repaint(true);
  }

  function listAtPath(path) {
    var list = tree;
    (path || []).forEach(function (index) {
      var node = list[index];
      if (!node || typeof node !== "object") { list = []; return; }
      var type = Object.keys(node)[0];
      list = groups.indexOf(type) >= 0 && Array.isArray(node[type]) ? node[type] : [];
    });
    return list;
  }

  function appendValueEditor(host, type, value, onValue) {
    var leafDef = triggerConditionLeaf(schema, type);
    var kind = leafDef ? leafDef.kind : "text";
    if (kind === "boolean") {
      var bool = el("select", { class: "trigger-condition-value", "aria-label": t("ui.createTriggerConditionEditor.value", { g: type.replace(/_/g, " ") }) });
      [["true", leafPhrase(type, false)], ["false", leafPhrase(type, true)]].forEach(function (option) {
        bool.appendChild(el("option", { value: option[0], text: option[1] }));
      });
      bool.value = value === false || String(value).toLowerCase() === "false" ? "false" : "true";
      bool.addEventListener("change", function () { onValue(bool.value === "true"); });
      host.appendChild(bool);
      return;
    }

    if (kind === "count_or_range") {
      var range = value && typeof value === "object" && !Array.isArray(value);
      var mode = el("select", { class: "trigger-condition-mode", "aria-label": t("ui.createTriggerConditionEditor.onlinePlayerMatchingMode") });
      mode.appendChild(el("option", { value: "exact", text: t("ui.createTriggerConditionEditor.exactly") }));
      mode.appendChild(el("option", { value: "range", text: t("ui.createTriggerConditionEditor.betweenMinMax") }));
      mode.value = range ? "range" : "exact";
      host.appendChild(mode);
      var exact = el("input", { type: "number", min: "0", step: "1", class: "trigger-condition-value", placeholder: t("ui.createTriggerConditionEditor.playerCount"), "aria-label": t("ui.createTriggerConditionEditor.exactOnlinePlayerCount") });
      var min = el("input", { type: "number", min: "0", step: "1", class: "trigger-condition-value", placeholder: t("ui.createTriggerConditionEditor.noMinimum"), "aria-label": t("ui.createTriggerConditionEditor.minimumOnlinePlayers") });
      var max = el("input", { type: "number", min: "0", step: "1", class: "trigger-condition-value", placeholder: t("ui.createTriggerConditionEditor.noMaximum"), "aria-label": t("ui.createTriggerConditionEditor.maximumOnlinePlayers") });
      exact.value = range ? "" : (value === undefined || value === null ? "" : String(value));
      min.value = range && value.min !== undefined && value.min !== null ? String(value.min) : "";
      max.value = range && value.max !== undefined && value.max !== null ? String(value.max) : "";
      function syncOnlinePlayers() {
        if (mode.value === "range") {
          var limits = {};
          if (min.value.trim() !== "") limits.min = Number(min.value);
          if (max.value.trim() !== "") limits.max = Number(max.value);
          onValue(limits);
        } else {
          onValue(exact.value.trim() === "" ? "" : Number(exact.value));
        }
      }
      function showOnlineMode(updateValue) {
        exact.classList.toggle("hidden", mode.value === "range");
        min.classList.toggle("hidden", mode.value !== "range");
        max.classList.toggle("hidden", mode.value !== "range");
        if (updateValue) syncOnlinePlayers();
      }
      mode.addEventListener("change", function () { showOnlineMode(true); });
      exact.addEventListener("input", syncOnlinePlayers);
      min.addEventListener("input", syncOnlinePlayers);
      max.addEventListener("input", syncOnlinePlayers);
      host.appendChild(exact);
      host.appendChild(min);
      host.appendChild(max);
      // Merely opening the editor must not coerce an existing numeric/string YAML scalar.
      showOnlineMode(false);
      return;
    }

    var listLike = kind === "text_or_list";
    var wasList = Array.isArray(value);
    var input = el("input", {
      type: "text",
      class: "trigger-condition-value",
      placeholder: (listLike ? t("ui.createTriggerConditionEditor.oneValueSeparateMultiple") : ((leafDef && tx(leafDef.help)) || "Enter a value")),
      "aria-label": t("ui.createTriggerConditionEditor.conditionValue", { g: type.replace(/_/g, " ") })
    });
    // A typed list is one input holding several values, so only a single value is capped here; each value's length and
    // the number of values are flagged as they are typed, and the server refuses a tree that is over a limit.
    if (maxTextLength && !listLike) input.maxLength = maxTextLength;
    input.value = Array.isArray(value) ? value.join(", ") : (value === undefined || value === null ? "" : String(value));
    input.addEventListener("input", function () {
      var parts = input.value.split(",").map(function (part) { return part.trim(); }).filter(Boolean);
      var next;
      if (!listLike) next = input.value;
      else if (wasList || parts.length > 1) next = parts;
      else next = input.value;
      var tooMany = listLike && maxValues && parts.length > maxValues;
      var tooLong = maxTextLength && parts.some(function (part) { return part.length > maxTextLength; });
      input.setAttribute("aria-invalid", tooMany || tooLong ? "true" : "false");
      input.title = tooMany ? t("ui.createTriggerConditionEditor.tooManyValues", { max: maxValues }) : tooLong ? t("ui.createTriggerConditionEditor.valueTooLong", { max: maxTextLength }) : "";
      onValue(next);
      if (refreshSuggestions) refreshSuggestions();
    });
    host.appendChild(input);

    // Values the proxy knows (registered servers) or the condition declares (VeloAuth methods), one click to add.
    var suggestions = null;
    var refreshSuggestions = null;
    var fixedOptions = leafDef && Array.isArray(leafDef.options) ? leafDef.options : [];
    var liveSource = leafDef && leafDef.suggest ? String(leafDef.suggest) : "";
    if (fixedOptions.length || liveSource) {
      var chips = el("div", { class: "trigger-condition-suggest", "aria-label": t("ui.createTriggerConditionEditor.suggestions") });
      host.appendChild(chips);
      refreshSuggestions = function () {
        if (!suggestions) return;
        var used = input.value.split(",").map(function (part) { return part.trim().toLowerCase(); }).filter(Boolean);
        chips.textContent = "";
        suggestions.filter(function (option) { return used.indexOf(String(option).toLowerCase()) < 0; }).slice(0, 12).forEach(function (option) {
          var chip = el("button", { type: "button", class: "suggest-chip", text: "+ " + option, title: t("ui.createTriggerConditionEditor.add", { option: option }) });
          chip.addEventListener("click", function () {
            var parts = input.value.split(",").map(function (part) { return part.trim(); }).filter(Boolean);
            if (listLike) parts.push(String(option)); else parts = [String(option)];
            input.value = parts.join(", ");
            input.dispatchEvent(new Event("input", { bubbles: true }));
            input.dispatchEvent(new Event("change", { bubbles: true }));
          });
          chips.appendChild(chip);
        });
      };
      if (fixedOptions.length) { suggestions = fixedOptions.slice(); refreshSuggestions(); }
      else loadLiveFacts().then(function (live) {
        suggestions = (live && Array.isArray(live[liveSource]) ? live[liveSource] : []);
        refreshSuggestions();
      });
    }
  }

  function renderList(list, path, depth) {
    var container = el("div", { class: "trigger-condition-list" + (path.length ? " nested" : "") });
    if (!list.length && path.length) {
      container.appendChild(el("p", { class: "muted small", text: t("ui.createTriggerConditionEditor.groupNeedsAtLeast") }));
    }
    list.forEach(function (node, index) {
      var type = Object.keys(node)[0];
      var isGroup = groups.indexOf(type) >= 0;
      var value = node[type];
      var item = el("div", { class: "trigger-condition-node" + (isGroup ? " is-group" : "") });
      var header = el("div", { class: "trigger-condition-node-head" });
      var select = el("select", { class: "trigger-condition-type", "aria-label": t("ui.createTriggerConditionEditor.conditionType") });
      var options = triggerConditionNames(schema);
      if (options.indexOf(type) < 0) options.unshift(type);
      var groupInfo = schema.groupInfo || {};
      options.forEach(function (option) {
        var label = groupInfo[option] && groupInfo[option].label ? tx(groupInfo[option].label) : leafPhrase(option, false);
        var needs = integrationNeedsText(triggerConditionLeaf(schema, option));
        select.appendChild(el("option", { value: option, text: needs ? label + " (" + needs + ")" : label }));
      });
      select.value = type;
      select.addEventListener("change", function () {
        list[index] = defaultTriggerConditionNode(select.value, schema);
        root._conditionValue = tree;
        repaint();
      });
      header.appendChild(select);
      var remove = iconButton("trash", (isGroup ? t("ui.createTriggerConditionEditor.removeGroup") : t("ui.createTriggerConditionEditor.removeCondition")), false, function () {
        list.splice(index, 1);
        root._conditionValue = tree;
        repaint();
      }, true);
      remove.classList.add("trigger-condition-remove");
      item.appendChild(header);

      if (isGroup) {
        var children = Array.isArray(value) ? value : [];
        item.appendChild(el("p", { class: "muted small trigger-condition-group-note", text: tx(((schema.groupInfo || {})[type] || {}).help || "") }));
        item.appendChild(renderList(children, path.concat(index), depth + 1));
        var childActions = [limitAdd(el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.condition") }), 1)];
        childActions[0].addEventListener("click", function () {
          children.push(defaultTriggerConditionNode(firstLeafId, schema));
          root._conditionValue = tree;
          repaint();
        });
        if (depth < (schema.maxDepth || 8) - 1) {
          var addGroup = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.group") });
          addGroup.addEventListener("click", function () {
            children.push(defaultTriggerConditionNode(groups[0], schema));
            root._conditionValue = tree;
            repaint();
          });
          childActions.push(limitAdd(addGroup, 2));
        }
        if (!hasRoom(1)) childActions.push(el("span", { class: "muted small", text: limitText() }));
        item.appendChild(el("div", { class: "trigger-condition-actions" }, childActions));
        header.appendChild(remove);
      } else {
        // A leaf reads as one line: what is checked, the value, and its remove button.
        var valueHost = el("div", { class: "trigger-condition-value-wrap" });
        appendValueEditor(valueHost, type, value, function (next) {
          node[type] = next;
          root._conditionValue = tree;
          updateSummary();
        });
        header.appendChild(valueHost);
        header.appendChild(remove);
      }
      container.appendChild(item);
    });
    return container;
  }

  // A complete tree saves itself shortly after a change; one with an empty value waits until it is filled in, so adding
  // a condition does not immediately report "value required".
  var painted = false;
  var saveTimer = null;
  function incomplete(list) {
    return list.some(function (node) {
      var type = Object.keys(node)[0];
      var value = node[type];
      if (groups.indexOf(type) >= 0) return !Array.isArray(value) || !value.length || incomplete(value);
      if (value === "" || value === null || value === undefined) return true;
      if (Array.isArray(value)) return !value.length;
      if (typeof value === "object") return !Object.keys(value).length;
      return false;
    });
  }
  function scheduleSave() {
    clearTimeout(saveTimer);
    var waiting = root.querySelector(".trigger-condition-waiting");
    if (waiting) waiting.classList.toggle("hidden", !incomplete(tree));
    if (incomplete(tree)) return;
    saveTimer = setTimeout(function () { if (typeof root._onCommit === "function") root._onCommit(); }, 400);
  }
  root.addEventListener("change", scheduleSave);

  function renderSimple() {
    var shape = simpleShape();
    if (shape.rows.length > 1 && groups.indexOf("any") >= 0) {
      var match = el("select", { class: "trigger-condition-match", "aria-label": t("ui.createTriggerConditionEditor.howConditionsCombine") });
      match.appendChild(el("option", { value: "all", text: t("ui.createTriggerConditionEditor.allTheseMustTrue") }));
      match.appendChild(el("option", { value: "any", text: t("ui.createTriggerConditionEditor.anyOneTheseEnough") }));
      match.value = shape.mode;
      match.addEventListener("change", function () { shape.mode = match.value; writeSimple(shape); repaint(); });
      root.appendChild(el("div", { class: "trigger-condition-match-row" }, [match]));
    }
    var list = el("div", { class: "trigger-condition-list" });
    shape.rows.forEach(function (row, index) {
      var line = el("div", { class: "trigger-condition-node" });
      var head = el("div", { class: "trigger-condition-node-head" });
      if (subject) head.appendChild(el("span", { class: "trigger-condition-subject", text: subject.charAt(0).toUpperCase() + subject.slice(1) }));
      // One select names the check and whether it must hold: "is on server" / "is not on server".
      var what = el("select", { class: "trigger-condition-type", "aria-label": t("ui.createTriggerConditionEditor.condition2") });
      (schema.leaves || []).forEach(function (leaf) {
        var needs = integrationNeedsText(leaf);
        what.appendChild(el("option", { value: leaf.id + ":yes", text: leafPhrase(leaf.id, false) + (needs ? " (" + needs + ")" : "") }));
        what.appendChild(el("option", { value: leaf.id + ":no", text: leafPhrase(leaf.id, true) + (needs ? " (" + needs + ")" : "") }));
      });
      what.value = row.id + (row.negated ? ":no" : ":yes");
      what.addEventListener("change", function () {
        var parts = what.value.split(":");
        var changedLeaf = parts[0] !== row.id;
        row.id = parts[0];
        row.negated = parts[1] === "no";
        if (changedLeaf) {
          var fresh = defaultTriggerConditionNode(row.id, schema);
          row.value = fresh[row.id];
        }
        writeSimple(shape);
        repaint();
      });
      head.appendChild(what);
      var leaf = triggerConditionLeaf(schema, row.id);
      if (!(leaf && leaf.kind === "boolean")) {
        var valueHost = el("div", { class: "trigger-condition-value-wrap" });
        appendValueEditor(valueHost, row.id, row.value, function (next) {
          row.value = next;
          writeSimple(shape);
          updateSummary();
        });
        head.appendChild(valueHost);
      }
      var remove = iconButton("trash", t("ui.createTriggerConditionEditor.removeCondition"), false, function () {
        shape.rows.splice(index, 1);
        writeSimple(shape);
        repaint();
      }, true);
      remove.classList.add("trigger-condition-remove");
      head.appendChild(remove);
      line.appendChild(head);
      list.appendChild(line);
    });
    root.appendChild(list);
    var add = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.condition") });
    add.addEventListener("click", function () {
      var fresh = defaultTriggerConditionNode(firstLeafId, schema);
      shape.rows.push(asRow(fresh));
      writeSimple(shape);
      repaint();
    });
    limitAdd(add, 1);
    var actions = [add];
    if (!hasRoom(1)) actions.push(el("span", { class: "muted small", text: limitText() }));
    if (groups.length) {
      var toAdvanced = el("button", { type: "button", class: "link add-link subtle", text: t("ui.createTriggerConditionEditor.useGroupsAdvanced") });
      toAdvanced.addEventListener("click", function () { setAdvanced(true); });
      actions.push(toAdvanced);
    }
    return actions;
  }

  function renderAdvanced() {
    root.appendChild(renderList(tree, [], 0));
    var add = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.condition") });
    add.addEventListener("click", function () {
      tree.push(defaultTriggerConditionNode(firstLeafId, schema));
      root._conditionValue = tree;
      repaint();
    });
    limitAdd(add, 1);
    var actions = [add];
    if (!hasRoom(1)) actions.push(el("span", { class: "muted small", text: limitText() }));
    if (groups.length) {
      var addGroup = el("button", { type: "button", class: "link add-link", text: t("ui.createTriggerConditionEditor.group") });
      addGroup.addEventListener("click", function () {
        tree.push(defaultTriggerConditionNode(groups[0], schema));
        root._conditionValue = tree;
        repaint();
      });
      actions.push(limitAdd(addGroup, 2));
    }
    if (simpleShape()) {
      var toSimple = el("button", { type: "button", class: "link add-link subtle", text: t("ui.createTriggerConditionEditor.backSimpleList") });
      toSimple.addEventListener("click", function () { setAdvanced(false); });
      actions.push(toSimple);
    }
    return actions;
  }

  // ---- "Would this run for …?" against an online player (or the current player count) ----
  var lastTest = null;
  state.conditionTestPlayer = state.conditionTestPlayer || "";
  function treeUses(predicate) {
    var found = false;
    (function walk(list) {
      list.forEach(function (node) {
        var type = Object.keys(node)[0];
        if (groups.indexOf(type) >= 0) walk(Array.isArray(node[type]) ? node[type] : []);
        else if (predicate(triggerConditionLeaf(schema, type))) found = true;
      });
    })(tree);
    return found;
  }
  function markRows() {
    var rows = root.querySelectorAll(".trigger-condition-list:not(.nested) > .trigger-condition-node");
    Array.prototype.forEach.call(rows, function (row, index) {
      row.classList.remove("test-pass", "test-fail");
      var old = row.querySelector(".test-mark");
      if (old) old.remove();
      if (!lastTest || advanced || !Array.isArray(lastTest.rows) || index >= lastTest.rows.length) return;
      var ok = lastTest.rows[index] === true;
      row.classList.add(ok ? "test-pass" : "test-fail");
      var head = row.querySelector(".trigger-condition-node-head");
      if (head) head.insertBefore(el("span", { class: "test-mark", title: (ok ? t("ui.createTriggerConditionEditor.trueTest") : t("ui.createTriggerConditionEditor.falseTest")), text: ok ? "✓" : "✗" }), head.firstChild);
    });
  }
  function renderTest() {
    var box = el("div", { class: "trigger-condition-test" });
    var result = el("p", { class: "trigger-condition-test-result muted small", "aria-live": "polite" });
    var run = el("button", { type: "button", class: "secondary condition-test-run", text: (proxy ? t("ui.createTriggerConditionEditor.testNow") : t("ui.createTriggerConditionEditor.test")) });
    var body = { field: key };
    var controls = [el("span", { class: "trigger-condition-test-title", text: (proxy ? t("ui.createTriggerConditionEditor.wouldRunNow") : t("ui.createTriggerConditionEditor.wouldRun")) })];
    var who = null, firstJoin = null, optionLeaf = null, optionSelect = null;
    if (!proxy) {
      who = el("select", { id: "condition-test-player-" + key, "aria-label": t("ui.createTriggerConditionEditor.onlinePlayerTest") });
      controls.push(who);
      if (treeUses(function (leaf) { return leaf && leaf.kind === "boolean"; })) {
        firstJoin = el("input", { type: "checkbox", id: "condition-test-first-" + key });
        controls.push(el("label", { class: "trigger-condition-test-check", for: "condition-test-first-" + key }, [firstJoin, el("span", { text: t("ui.createTriggerConditionEditor.asTheirFirstJoin") })]));
      }
      (schema.leaves || []).forEach(function (leaf) {
        if (optionLeaf || !Array.isArray(leaf.options) || !leaf.options.length) return;
        if (!treeUses(function (used) { return used && used.id === leaf.id; })) return;
        optionLeaf = leaf;
        optionSelect = el("select", { "aria-label": leafPhrase(leaf.id, false) });
        optionSelect.appendChild(el("option", { value: "", text: t("ui.conditions.anyOption", { phrase: leafPhrase(leaf.id, false) }) }));
        leaf.options.forEach(function (option) { optionSelect.appendChild(el("option", { value: option, text: leafPhrase(leaf.id, false) + " " + option })); });
        controls.push(optionSelect);
      });
      loadLiveFacts().then(function (live) {
        var players = live && Array.isArray(live.players) ? live.players : [];
        who.textContent = "";
        players.forEach(function (name) { who.appendChild(el("option", { value: name, text: name })); });
        if (players.indexOf(state.conditionTestPlayer) >= 0) who.value = state.conditionTestPlayer;
        if (who._selectUiSync) who._selectUiSync();
        if (!players.length) {
          run.disabled = true;
          result.textContent = t("ui.createTriggerConditionEditor.noPlayersOnlineTest");
        }
      });
      who.addEventListener("change", function (event) { event.stopPropagation(); state.conditionTestPlayer = who.value; });
    }
    controls.push(run);
    // The test's own controls never count as a change to the conditions.
    box.addEventListener("change", function (event) { event.stopPropagation(); });
    box.addEventListener("input", function (event) { event.stopPropagation(); });
    run.addEventListener("click", function () {
      if (incomplete(tree)) { result.textContent = t("ui.createTriggerConditionEditor.fillEveryValueTest"); return; }
      body.value = tree;
      if (who) body.player = who.value;
      if (firstJoin) body.firstJoin = firstJoin.checked;
      if (optionSelect) body.authMethod = optionSelect.value;
      run.disabled = true;
      api("/api/conditions/test", { method: "POST", body: body }).then(function (answer) {
        lastTest = answer;
        var where = answer.server ? t("ui.test.onServer", { server: answer.server }) : "";
        result.textContent = proxy
          ? t(answer.pass ? "ui.test.runsNow" : "ui.test.notNow", { online: answer.onlinePlayers })
          : t(answer.pass ? "ui.test.runsFor" : "ui.test.notFor", { player: answer.player, where: where });
        result.className = "trigger-condition-test-result small " + (answer.pass ? "test-pass" : "test-fail");
        markRows();
      }).catch(function (error) {
        lastTest = null;
        markRows();
        result.textContent = (error && error.message ? error.message : t("ui.createTriggerConditionEditor.testCouldNotRun"));
        result.className = "trigger-condition-test-result small test-fail";
      }).then(function () { run.disabled = false; });
    });
    box.appendChild(el("div", { class: "trigger-condition-test-row" }, controls));
    box.appendChild(result);
    return box;
  }

  // viewOnly: a change of presentation (simple list / groups), not of the conditions, so nothing is saved.
  function repaint(viewOnly) {
    root.textContent = "";
    root._conditionValue = tree;
    root.appendChild(el("p", { class: "trigger-condition-summary", "aria-live": "polite", text: summaryText() }));
    var actions = advanced ? renderAdvanced() : renderSimple();
    actions.push(el("span", { class: "muted small trigger-condition-waiting hidden", text: t("ui.createTriggerConditionEditor.fillEveryValueSave") }));
    root.appendChild(el("div", { class: "trigger-condition-actions" }, actions));
    if (maxNodes) root.appendChild(el("p", { class: "muted small trigger-condition-count", text: t("ui.createTriggerConditionEditor.count", { count: countNodes(tree), max: maxNodes }) }));
    if (!viewOnly) lastTest = null;
    root.appendChild(renderTest());
    Array.prototype.forEach.call(root.querySelectorAll("select"), decorateSelect);
    markRows();
    if (painted && !viewOnly) scheduleSave();
    painted = true;
  }

  repaint();
  return root;
}

function createTriggerFieldEditor(trigger, name, spec) {
  if (!spec || !spec.key) return null;
  var key = String(spec.key);
  var kind = String(spec.kind || "text");
  var labelText = tx(String(spec.label || key));
  var value = triggerFieldValue(trigger, key);
  var hasValue = value !== undefined && value !== null;
  var row = el("div", { class: "trigger-setting-field", dataset: { triggerRule: String(spec.when || "") } });
  var id = "trigger-field-" + key;
  var label = el("label", { text: labelText, for: id });
  if (kind !== "boolean") row.appendChild(label);
  var control;

  if (kind === "boolean") {
    control = el("input", { id: id, type: "checkbox", class: "trigger-setting-boolean" });
    control.checked = value === true || String(value).toLowerCase() === "true";
    control.defaultChecked = control.checked;
    row.appendChild(el("label", { class: "trigger-setting-check", for: id }, [control, el("span", { text: labelText })]));
  } else if (kind === "select") {
    control = el("select", { id: id, class: "trigger-setting-input" });
    (Array.isArray(spec.options) ? spec.options : []).forEach(function (option) {
      if (!option) return;
      control.appendChild(el("option", { value: String(option.value), text: tx(String(option.label)) }));
    });
    control.value = hasValue ? String(value) : "";
    control.defaultValue = control.value;
    row.appendChild(control);
    decorateSelect(control);
  } else if (kind === "condition-tree") {
    control = createTriggerConditionEditor(trigger, key);
    if (control) {
      row.appendChild(control);
    } else {
      // Keep malformed hand-written values editable without normalising or discarding their original structure.
      control = el("textarea", { id: id, class: "field-textarea trigger-setting-json", rows: "4", spellcheck: "false", placeholder: "[]" });
      control.value = triggerFieldJson(value);
      control.defaultValue = control.value;
      control.addEventListener("input", function () { scheduleAutoGrow(control); });
      row.appendChild(el("div", { class: "field-control" }, [control]));
      scheduleAutoGrow(control);
    }
  } else if (kind === "json") {
    control = el("textarea", { id: id, class: "field-textarea trigger-setting-json", rows: "4", spellcheck: "false", placeholder: spec.placeholder || "[]" });
    control.value = triggerFieldJson(value);
    control.defaultValue = control.value;
    control.addEventListener("input", function () { scheduleAutoGrow(control); });
    row.appendChild(el("div", { class: "field-control" }, [control]));
    scheduleAutoGrow(control);
  } else {
    // M17g: an example reads as one ("e.g. 3"), not as a value already set.
    control = el("input", {
      id: id, type: kind === "number" ? "number" : "text",
      class: "trigger-setting-input", placeholder: spec.placeholder ? i18nT("ui.field.example", { value: tx(String(spec.placeholder)) }) : ""
    });
    control.value = triggerFieldText(value);
    control.defaultValue = control.value;
    if (kind === "number") control.min = "1";
    row.appendChild(el("div", { class: "field-control" }, [control]));
  }

  if (spec.help) {
    row.title = tx(String(spec.help));
    if (control && control.setAttribute && !control.getAttribute("placeholder") && kind !== "boolean" && kind !== "select") control.setAttribute("placeholder", tx(String(spec.help)));
  }
  if (kind === "condition-tree" && control && control.classList && control.classList.contains("trigger-condition-editor")) {
    control._onCommit = function () { submitTriggerField(name, key, control, kind, false, spec.required === true, true); };
  } else if (kind === "condition-tree" || kind === "json") {
    // Hand-written values the builder cannot show stay raw text and are saved on purpose.
    var save = el("button", { type: "button", class: "secondary", text: t("ui.createTriggerFieldEditor.saveConditions") });
    save.addEventListener("click", function () { submitTriggerField(name, key, control, kind, false, spec.required === true); });
    row.appendChild(el("div", { class: "form-actions trigger-setting-actions" }, [save]));
  } else {
    // Committing a value (Enter, leaving the field, a click) saves it; an empty optional field removes the setting.
    control.addEventListener("change", function () { submitTriggerField(name, key, control, kind, false, spec.required === true, true); });
  }
  return row;
}

function submitTriggerField(name, key, control, kind, clear, required, quiet) {
  var value;
  if (!clear) {
    try {
      if (kind === "boolean") value = !!control.checked;
      else if (kind === "number") {
        if (!String(control.value || "").trim()) clear = true;
        else {
          value = Number(control.value);
          if (!Number.isInteger(value)) throw new Error(t("ui.field.wholeNumber"));
        }
      } else if (kind === "list") {
        value = String(control.value || "").split(",").map(function (part) { return part.trim(); }).filter(Boolean);
        if (!value.length) {
          if (required) throw new Error(t("ui.field.atLeastOne"));
          clear = true;
        }
      } else if (kind === "condition-tree") {
        value = control._conditionValue !== undefined ? control._conditionValue : JSON.parse(control.value || "[]");
      } else if (kind === "json") {
        value = JSON.parse(control.value || "[]");
      } else {
        value = String(control.value || "").trim();
        if (!value) {
          if (required) throw new Error(t("ui.field.required"));
          clear = true;
        }
      }
    } catch (error) {
      formError({ message: t(kind === "json" ? "ui.field.invalidJson" : "ui.field.invalid", { key: key, reason: str(error && error.message, t("ui.field.checkValue")) }) },
        { definition: name, area: "Trigger settings", field: key });
      return;
    }
  }

  api("/api/triggers/" + encodeURIComponent(name) + "/trigger", {
    method: "POST",
    body: clear ? { op: "field", field: key, clear: true } : { op: "field", field: key, value: value }
  }).then(function (resp) {
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    showValidationToasts(resp.validation, { definition: name, area: "Trigger settings", field: key });
    renderDraftPanel();
    hideReview();
    if (state.selected === name) refreshDetail();
    if (!quiet && resp.validation && resp.validation.ok && !(resp.validation.warnings > 0)) {
      toast(t("ui.submitTriggerField.savedDraft", { name: name, key: key }), "success");
    }
  }).catch(function (error) {
    formError(error, { definition: name, area: "Trigger settings", field: key });
  });
}

// The full trigger form is driven by TriggerSchema: only fields valid for the selected event/scope are shown.
// Trigger visibility is evaluated from server-provided predicates and event execution-context metadata.
// Adding an event does not require adding event-specific branches to this browser code.
function triggerExecutionContext(events, scope, eventContexts) {
  var proxyWide = (events || []).some(function (event) {
    var execution = eventContexts && eventContexts[event];
    return execution === "proxy" || (execution === "scope" && scope === "proxy");
  });
  return proxyWide ? "proxy" : "player";
}

function triggerRuleApplies(rule, events, context, eventCapabilities) {
  if (!rule) return true;
  return String(rule).split("&").every(function (condition) {
    if (!condition) return true;
    if (condition.indexOf("event:") === 0) {
      return (events || []).indexOf(condition.slice("event:".length)) >= 0;
    }
    if (condition.indexOf("capability:") === 0) {
      var capability = condition.slice("capability:".length);
      return (events || []).some(function (event) {
        return eventCapabilities && Array.isArray(eventCapabilities[event])
          && eventCapabilities[event].indexOf(capability) >= 0;
      });
    }
    if (condition === "context:player") return context === "player";
    if (condition === "context:proxy") return context === "proxy";
    return false;
  });
}

function triggerConfiguredValue(value) {
  if (Array.isArray(value)) return value.length + (value.length === 1 ? " item" : " items");
  if (value && typeof value === "object") return Object.keys(value).length + " fields";
  if (typeof value === "boolean") return value ? "enabled" : "disabled";
  return String(value);
}

// The event list floats under the chosen events; one page-wide listener closes whichever one is open.
var eventPickerDismiss = null;
document.addEventListener("pointerdown", function (event) { if (eventPickerDismiss) eventPickerDismiss(event); }, true);
document.addEventListener("keydown", function (event) { if (event.key === "Escape" && eventPickerDismiss) eventPickerDismiss(event); });

function renderTriggerSettings(t, name) {
  var host = document.getElementById("trigger-settings");
  if (!host) return;
  var afterHost = document.getElementById("trigger-after");
  var carried = mergeCarriedInputs(captureUnsavedInputs(host), "trigger-settings");
  if (afterHost) {
    var carriedAfter = mergeCarriedInputs(captureUnsavedInputs(afterHost), "trigger-after");
    Object.keys(carriedAfter).forEach(function (id) { carried[id] = carriedAfter[id]; });
    afterHost.textContent = "";
  }
  host.textContent = "";
  var wrap = el("div", { class: "block-editor inline-editor trigger-settings-editor" });
  wrap.appendChild(el("p", { id: "trigger-validation", class: "validation" }));

  // Events are listed by what happens, in the groups the server names, with the YAML id kept small for reference.
  // M17g: one short line per event in a searchable list, folded behind the chosen events once there are some.
  var info = t.eventInfo || {};
  var contexts = t.eventContexts || {};
  var eventCaps = t.eventCapabilities || {};
  var eventSelect = el("div", { id: "trigger-events", class: "event-group event-list", role: "group", "aria-label": i18nT("ui.renderTriggerSettings.startsWhen") });
  var current = {};
  (t.events || []).forEach(function (event) { current[event] = true; });
  // Two levels: who raises the event (the proxy, VeloAuth, another login plugin ...), then what kind of moment it is.
  // Each source keeps its own events, so a plugin that adds a similar one later never gets mixed into another's list.
  var groupHosts = Object.create(null);
  var sourceHosts = Object.create(null);
  (t.options || []).forEach(function (opt) {
    var meta = info[opt] || {};
    var groupName = meta.group || i18nT("ui.trigger.events");
    var sourceName = meta.source || "";
    var groupKey = sourceName + "\u0000" + groupName;
    if (!sourceHosts[sourceName]) {
      sourceHosts[sourceName] = el("div", { class: "event-source" }, sourceName ? [el("h5", { class: "event-source-title", text: tx(sourceName) })] : []);
      eventSelect.appendChild(sourceHosts[sourceName]);
    }
    if (!groupHosts[groupKey]) {
      groupHosts[groupKey] = el("div", { class: "event-cards" });
      sourceHosts[sourceName].appendChild(el("div", { class: "event-family" }, [el("p", { class: "event-family-title", text: tx(groupName) }), groupHosts[groupKey]]));
    }
    // a restored tick is sent on, like a click: the chips follow it and the choice is saved
    var box = el("input", { type: "checkbox", value: opt, id: "trigger-event-" + opt, "data-recover-commit": "true" });
    box.checked = !!current[opt];
    box.defaultChecked = box.checked;
    var fullText = tx(meta.description || "");
    groupHosts[groupKey].appendChild(el("label", { class: "event-choice event-card event-row", for: "trigger-event-" + opt, title: [fullText, tx(meta.note || "")].filter(Boolean).join(" "), dataset: { event: opt, search: (tx(meta.label || opt) + " " + opt + " " + fullText).toLowerCase() } }, [
      box,
      el("span", { class: "event-card-icon", "aria-hidden": "true" }), el("span", { class: "event-card-text" }, [
        el("span", { class: "event-card-label" }, [el("strong", { text: tx(meta.label || opt) }), el("code", { class: "event-card-id", text: opt })]),
        meta.needsState ? el("span", { class: "badge integration-needs " + (meta.needsState === "failed" || meta.needsState === "incompatible" ? "err" : "warn"), text: integrationNeedsText(meta) }) : null,
        fullText ? el("span", { class: "event-card-desc" }, codeChips(firstSentence(fullText))) : null,
        wikiReferenceLink("trigger-events", opt)
      ])
    ]));
  });

  var whenSection = el("section", { class: "trigger-settings-group trigger-when" });
  whenSection.appendChild(el("h4", { text: i18nT("ui.renderTriggerSettings.startsWhen") }));

  // A: the chosen events as chips. A chip opens the list to swap that event, "Add event" opens it to add one; the
  // list floats under the chips, so nothing below moves. While nothing is chosen it sits open in the page instead.
  var openKey = "trigger-events-" + name;
  var pickerOpen = !(t.events || []).length || !!(state.openFolds && state.openFolds[openKey]);
  var pickerInline = !(t.events || []).length;
  var replaceTarget = state.eventReplace && state.eventReplace.name === name && current[state.eventReplace.event] ? state.eventReplace.event : null;
  var showLocked = false;
  var chips = el("ul", { id: "trigger-event-chips", class: "event-chips", "aria-label": i18nT("ui.events.chosen") });
  var toggle = el("button", { type: "button", id: "trigger-events-toggle", class: "event-toggle", "aria-controls": "trigger-event-picker", "aria-haspopup": "true" });
  var pickerTitle = el("p", { id: "trigger-event-picker-title", class: "event-picker-title" });
  var pickerDone = el("button", { type: "button", id: "trigger-events-done", class: "event-picker-done", text: i18nT("ui.events.done") });
  // a filter, not data: it is never kept as unsaved text nor offered for recovery
  var search = el("input", { type: "search", id: "trigger-event-search", class: "event-search", maxlength: "40", autocomplete: "off", spellcheck: "false", "data-no-recovery": "true",
    placeholder: i18nT("ui.events.find"), "aria-label": i18nT("ui.events.find") });
  var noMatch = el("p", { class: "muted small hidden", id: "trigger-events-nomatch", text: i18nT("ui.events.noMatch") });
  var hiddenNote = el("span", { id: "trigger-events-hidden" });
  var lockedToggle = el("button", { type: "button", class: "link event-show-locked", "aria-controls": "trigger-events" });
  var hiddenRow = el("p", { class: "muted small event-hidden-row" }, [hiddenNote, " ", lockedToggle]);
  var pickerScroll = el("div", { class: "event-picker-scroll" }, [eventSelect, noMatch, hiddenRow]);
  var picker = el("div", { id: "trigger-event-picker", class: "event-picker" }, [el("div", { class: "event-picker-head" }, [pickerTitle, pickerDone]), search, pickerScroll]);
  var anyNote = el("p", { id: "trigger-events-any", class: "muted small event-any-note" });
  var momentNote = el("p", { id: "trigger-events-moment", class: "validation warn event-moment-note", role: "note" });
  var valuesRow = el("p", { id: "trigger-event-values", class: "event-values small" });
  var chosenWrap = el("div", { class: "event-chosen" }, [el("div", { class: "event-chosen-row" }, [chips, toggle]), picker]);
  whenSection.appendChild(chosenWrap);
  whenSection.appendChild(anyNote);
  whenSection.appendChild(momentNote);
  whenSection.appendChild(valuesRow);
  wrap.appendChild(whenSection);

  var selectedSummary = el("p", { id: "trigger-selected-events", class: "muted small", "aria-live": "polite" });
  whenSection.appendChild(selectedSummary);

  // target: the chosen event the list is opened to swap; without one, ticking adds to the choice.
  function setPickerOpen(open, target) {
    var chosen = checkedEvents(eventSelect);
    pickerOpen = open;
    replaceTarget = open && target && chosen.indexOf(target) >= 0 ? target : null;
    if (!open || chosen.length) pickerInline = !chosen.length && open;
    state.openFolds = state.openFolds || Object.create(null);
    state.openFolds[openKey] = open && !pickerInline;
    state.eventReplace = replaceTarget ? { name: name, event: replaceTarget } : null;
    picker.classList.toggle("hidden", !open);
    picker.classList.toggle("event-picker-inline", pickerInline);
    picker.classList.toggle("event-picker-replace", !!replaceTarget);
    pickerDone.classList.toggle("hidden", pickerInline);
    pickerTitle.textContent = replaceTarget
      ? i18nT("ui.events.replaceTitle", { event: tx((info[replaceTarget] || {}).label || replaceTarget) })
      : i18nT(pickerInline ? "ui.events.chooseTitle" : "ui.events.addTitle");
    updateSelectedSummary();
  }
  function closePicker(focusEvent) {
    setPickerOpen(false);
    var back = focusEvent ? chips.querySelector('.event-chip[data-event="' + focusEvent + '"] .event-chip-pick') : null;
    (back || toggle).focus();
  }
  // opened by hand: bring the whole list into view (it may reach below the window) and start in the search box
  function openPicker(target) {
    setPickerOpen(true, target);
    if (picker.scrollIntoView) picker.scrollIntoView({ block: "nearest" });
    search.focus({ preventScroll: true });
  }
  toggle.addEventListener("click", function () {
    if (pickerOpen && !replaceTarget) { setPickerOpen(false); return; }
    openPicker(null);
  });
  pickerDone.addEventListener("click", function () { closePicker(replaceTarget); });
  pickerScroll.addEventListener("scroll", function () { state.eventPickerScroll = pickerScroll.scrollTop; });
  eventPickerDismiss = function (event) {
    if (!pickerOpen || pickerInline || !document.body.contains(picker)) return;
    if (event.type === "keydown") { event.preventDefault(); closePicker(replaceTarget); }
    else if (!chosenWrap.contains(event.target)) setPickerOpen(false);
  };
  lockedToggle.addEventListener("click", function () { showLocked = !showLocked; applyEventVisibility(); });
  search.addEventListener("input", function () {
    // the filter text is never "unsaved": it is not a setting and must not raise the recovery offer
    search.defaultValue = search.value;
    applyEventVisibility();
  });
  search.addEventListener("keydown", function (event) { if (event.key === "Escape" && search.value) { search.value = ""; applyEventVisibility(); event.stopPropagation(); } });

  // B/C: the search filters rows; events the choice locks stay out of sight behind one note.
  function applyEventVisibility() {
    var query = String(search.value || "").trim().toLowerCase();
    var lockedCount = 0;
    var shown = 0;
    Array.prototype.forEach.call(eventSelect.querySelectorAll(".event-row"), function (row) {
      var box = row.querySelector("input");
      var locked = !!(box && box.disabled);
      if (locked) lockedCount++;
      var matches = !query || String(row.dataset.search || "").indexOf(query) >= 0;
      var visible = matches && (!locked || showLocked);
      row.classList.toggle("hidden", !visible);
      if (visible) shown++;
    });
    Array.prototype.forEach.call(eventSelect.querySelectorAll(".event-family"), function (family) {
      family.classList.toggle("hidden", !family.querySelector(".event-row:not(.hidden)"));
    });
    Array.prototype.forEach.call(eventSelect.querySelectorAll(".event-source"), function (source) {
      source.classList.toggle("hidden", !source.querySelector(".event-row:not(.hidden)"));
    });
    noMatch.classList.toggle("hidden", shown > 0 || !query);
    hiddenRow.classList.toggle("hidden", lockedCount === 0);
    var chosen = checkedEvents(eventSelect).map(function (event) { return tx((info[event] || {}).label || event); });
    hiddenNote.textContent = lockedCount ? i18nT("ui.events.lockedNote", { count: lockedCount, events: chosen.join(", ") }) : "";
    lockedToggle.textContent = showLocked ? i18nT("ui.events.hideLocked") : i18nT("ui.events.showLocked");
    lockedToggle.setAttribute("aria-expanded", showLocked ? "true" : "false");
  }

  // A/E/H: the chips, the "any of these" note, the same-moment warning and the values the chosen events fill.
  function renderChosen(selected) {
    chips.textContent = "";
    chips.classList.toggle("event-chips-many", selected.length > 1);
    selected.forEach(function (event) {
      var meta = info[event] || {};
      var remove = el("button", { type: "button", class: "event-chip-remove", text: "\u00d7",
        "aria-label": i18nT("ui.events.remove", { event: tx(meta.label || event) }), title: i18nT("ui.events.remove", { event: tx(meta.label || event) }) });
      remove.hidden = selected.length < 2;
      remove.addEventListener("click", function () {
        var box = document.getElementById("trigger-event-" + event);
        if (!box) return;
        box.checked = false;
        box.dispatchEvent(new Event("change", { bubbles: true }));
      });
      // the chip is the control: it opens the list to put another event in this one's place
      var pick = el("button", { type: "button", class: "event-chip-pick", "aria-haspopup": "true", "aria-controls": "trigger-event-picker",
        "aria-expanded": pickerOpen && replaceTarget === event ? "true" : "false", title: i18nT("ui.events.changeOne", { event: tx(meta.label || event) }) }, [
        el("span", { class: "event-card-icon", "aria-hidden": "true" }),
        el("strong", { text: tx(meta.label || event) }), el("code", { class: "event-card-id", text: event }),
        el("span", { class: "event-chip-caret", "aria-hidden": "true" })
      ]);
      pick.addEventListener("click", function () {
        if (pickerOpen && replaceTarget === event) { closePicker(event); return; }
        openPicker(event);
      });
      chips.appendChild(el("li", { class: "event-chip" + (pickerOpen && replaceTarget === event ? " is-picking" : ""), dataset: { event: event } }, [
        pick, wikiReferenceLink("trigger-events", event), remove
      ]));
    });
    if (!selected.length) chips.appendChild(el("li", { class: "event-chip-empty muted", text: i18nT("ui.events.none") }));

    anyNote.textContent = selected.length > 1 ? i18nT("ui.events.anyOf") : "";
    anyNote.classList.toggle("hidden", selected.length < 2);
    var sameMoment = selected.filter(function (event) { return Array.isArray(eventCaps[event]) && eventCaps[event].indexOf("shared_join_moment") >= 0; });
    momentNote.textContent = sameMoment.length > 1 ? i18nT("ui.events.sameMoment", { events: sameMoment.map(function (event) { return tx((info[event] || {}).label || event); }).join(" + ") }) : "";
    momentNote.classList.toggle("hidden", sameMoment.length < 2);

    var values = [];
    selected.forEach(function (event) {
      String((info[event] || {}).provides || "").split(",").forEach(function (value) {
        if (value && values.indexOf(value) < 0) values.push(value);
      });
    });
    valuesRow.textContent = "";
    valuesRow.classList.toggle("hidden", !values.length);
    if (values.length) {
      valuesRow.appendChild(el("span", { class: "muted", text: i18nT("ui.events.values") + " " }));
      values.forEach(function (value) {
        var token = "%" + value + "%";
        var copy = el("button", { type: "button", class: "event-value", title: i18nT("ui.events.copyValue", { value: token }), "aria-label": i18nT("ui.events.copyValue", { value: token }) }, [el("code", { text: token })]);
        copy.addEventListener("click", function () {
          if (navigator.clipboard && navigator.clipboard.writeText) {
            navigator.clipboard.writeText(token).then(function () { toast(i18nT("ui.events.copied", { value: token }), "success"); }, function () {});
          }
        });
        valuesRow.appendChild(copy);
        valuesRow.appendChild(document.createTextNode(" "));
      });
    }
  }

  // Scope reads as a plain choice; the select stays the value the save sends.
  var scopeSelect = el("select", { id: "trigger-scope", class: "visually-hidden", tabindex: "-1", "aria-hidden": "true" });
  [["", i18nT("ui.trigger.scopeDefault")], ["player", "player"], ["proxy", i18nT("ui.trigger.scopeProxy")]].forEach(function (opt) {
    var option = el("option", { value: opt[0], text: opt[1] });
    if ((t.scope || "") === opt[0]) { option.selected = true; option.defaultSelected = true; }
    scopeSelect.appendChild(option);
  });
  var perPlayer = el("input", { type: "radio", name: "trigger-scope-choice", id: "trigger-scope-player", value: "player" });
  var wholeProxy = el("input", { type: "radio", name: "trigger-scope-choice", id: "trigger-scope-proxy", value: "proxy" });
  perPlayer.checked = scopeSelect.value !== "proxy";
  wholeProxy.checked = scopeSelect.value === "proxy";
  perPlayer.defaultChecked = perPlayer.checked;
  wholeProxy.defaultChecked = wholeProxy.checked;
  function pickScope(value) {
    // Keep an unset scope unset when "each player" (the default) is chosen again.
    scopeSelect.value = value === "proxy" ? "proxy" : ((t.scope || "") === "player" ? "player" : "");
    scopeSelect.dispatchEvent(new Event("change", { bubbles: true }));
  }
  perPlayer.addEventListener("change", function () { if (perPlayer.checked) pickScope("player"); });
  wholeProxy.addEventListener("change", function () { if (wholeProxy.checked) pickScope("proxy"); });
  var scopeLabel = el("p", { class: "event-family-title", text: i18nT("ui.renderTriggerSettings.runs") });
  var scopeControl = el("div", { class: "scope-choice", role: "radiogroup", "aria-label": i18nT("ui.renderTriggerSettings.runs") }, [
    el("label", { class: "event-choice", for: "trigger-scope-player" }, [perPlayer, el("span", { text: i18nT("ui.renderTriggerSettings.eachOnlinePlayer") })]),
    el("label", { class: "event-choice", for: "trigger-scope-proxy" }, [wholeProxy, el("span", { text: i18nT("ui.renderTriggerSettings.onceWholeProxy") })]),
    scopeSelect
  ]);
  whenSection.appendChild(scopeLabel);
  whenSection.appendChild(scopeControl);

  var proxyNote = el("p", { class: "muted small", text: i18nT("ui.renderTriggerSettings.runsOnceWholeProxy") });
  whenSection.appendChild(proxyNote);

  // A trigger that runs for the whole proxy listens to exactly one event, so other choices are locked while it is picked.
  function lockIncompatibleEvents(selected, context) {
    Array.prototype.forEach.call(eventSelect.querySelectorAll("input[type=checkbox]"), function (box) {
      var locked = !box.checked && selected.length > 0 && (context === "proxy" || contexts[box.value] === "proxy");
      box.disabled = locked;
      var card = box.closest ? box.closest(".event-card") : null;
      if (card) {
        card.classList.toggle("locked", locked);
        if (locked) card.title = i18nT("ui.renderTriggerSettings.triggerRunsOnceWhole");
      }
    });
  }

  var settingRows = Object.create(null);
  var settingGroups = [];
  var groupByName = Object.create(null);
  var fieldSpecs = Array.isArray(t.fieldSpecs) ? t.fieldSpecs : [];

  function ensureGroup(spec) {
    var title = String(spec.group || i18nT("ui.trigger.settings"));
    if (groupByName[title]) return groupByName[title];
    var section;
    var body;
    if (spec.advanced) {
      section = el("details", { class: "trigger-settings-group trigger-settings-advanced" });
      // Only this group's own settings: a cooldown belongs to the limits, not to "Only when".
      var configured = fieldSpecs.filter(function (candidate) {
        var value = triggerFieldValue(t, String(candidate.key));
        return candidate.advanced && candidate.group === spec.group && value !== undefined && value !== null;
      });
      // An optional group stays folded until it is needed; one that already holds a value opens by itself.
      var optional = !fieldSpecs.some(function (candidate) { return candidate.advanced && candidate.group === spec.group && candidate.required; });
      var summary = el("summary", {
        text: (optional ? i18nT("ui.common.optionalLabel", { label: tx(title) }) : tx(title)) + (configured.length
          ? " · " + configured.map(function (candidate) {
              return candidate.kind === "condition-tree"
                ? i18nT("ui.trigger.fieldSet", { label: tx(String(candidate.label || candidate.key)) })
                : tx(String(candidate.label || candidate.key)) + ": " + triggerConfiguredValue(triggerFieldValue(t, String(candidate.key)));
            }).join(" · ")
          : "")
      });
      var foldId = "trigger-group-" + name + "-" + title;
      section.open = state.openFolds && foldId in state.openFolds ? !!state.openFolds[foldId] : configured.length > 0;
      section.addEventListener("toggle", function () {
        state.openFolds = state.openFolds || Object.create(null);
        state.openFolds[foldId] = section.open;
      });
      section.appendChild(summary);
      body = el("div", { class: "trigger-settings-advanced-body" });
      section.appendChild(body);
    } else {
      section = el("section", { class: "trigger-settings-group" });
      section.appendChild(el("h4", { text: tx(title) }));
      if (spec.groupHelp) section.querySelector("h4").title = tx(String(spec.groupHelp));
      body = section;
    }
    section.setAttribute("data-flow-group", title);
    var group = { section: section, body: body, fields: [] };
    groupByName[title] = group;
    settingGroups.push(group);
    // Settings that only exist for the chosen event sit right under the event picker.
    (spec.placement === "event" ? whenSection : wrap).appendChild(section);
    return group;
  }

  fieldSpecs.forEach(function (spec) {
    if (!spec || !spec.key) return;
    var field = createTriggerFieldEditor(t, name, spec);
    if (!field) return;
    var key = String(spec.key);
    if (spec.placement === "after-actions" && afterHost) {
      // Shown under the action lists: it describes what follows them, not a condition for running.
      if (!afterHost.firstChild) {
        afterHost.appendChild(el("h4", { text: (spec.group ? tx(spec.group) : i18nT("ui.renderTriggerSettings.afterActions")), title: tx(String(spec.groupHelp || "")) }));
      }
      settingRows[key] = { row: field, spec: spec };
      afterHost.appendChild(field);
      return;
    }
    var group = ensureGroup(spec);
    settingRows[key] = { row: field, spec: spec };
    group.fields.push(key);
    group.body.appendChild(field);
  });

  function updateSelectedSummary() {
    var selectedEvents = checkedEvents(eventSelect);
    selectedSummary.textContent = (selectedEvents.length ? "" : i18nT("ui.renderTriggerSettings.pickAtLeastOne"));
    var context = triggerExecutionContext(selectedEvents, scopeSelect.value, t.eventContexts || {});
    // while an event is being swapped it no longer counts: whatever could take its place can be picked
    var kept = replaceTarget ? selectedEvents.filter(function (event) { return event !== replaceTarget; }) : selectedEvents;
    lockIncompatibleEvents(kept, replaceTarget ? triggerExecutionContext(kept, scopeSelect.value, t.eventContexts || {}) : context);
    renderChosen(selectedEvents);
    applyEventVisibility();
    toggle.textContent = selectedEvents.length ? i18nT("ui.events.add") : i18nT("ui.events.choose");
    toggle.setAttribute("aria-expanded", pickerOpen && !replaceTarget ? "true" : "false");
    toggle.classList.toggle("hidden", pickerInline);
    scopeLabel.classList.toggle("hidden", !triggerRuleApplies(t.scopeWhen, selectedEvents, context, t.eventCapabilities || {}));
    scopeControl.classList.toggle("hidden", !triggerRuleApplies(t.scopeWhen, selectedEvents, context, t.eventCapabilities || {}));
    proxyNote.classList.toggle("hidden", context !== "proxy");

    Object.keys(settingRows).forEach(function (key) {
      var entry = settingRows[key];
      var visible = triggerRuleApplies(entry.spec.when, selectedEvents, context, t.eventCapabilities || {});
      entry.row.classList.toggle("hidden", !visible);
    });
    if (afterHost) afterHost.classList.toggle("hidden", !Object.keys(settingRows).some(function (key) {
      return afterHost.contains(settingRows[key].row) && !settingRows[key].row.classList.contains("hidden");
    }));
    settingGroups.forEach(function (group) {
      var hasVisibleField = group.fields.some(function (key) {
        return settingRows[key] && !settingRows[key].row.classList.contains("hidden");
      });
      group.section.classList.toggle("hidden", !hasVisibleField);
      // M17g: with several events, settings that only one of them reads say so, so From/To of a server switch is not
      // taken to filter a join as well.
      var readers = [];
      group.fields.forEach(function (key) {
        var entry = settingRows[key];
        if (!entry || entry.row.classList.contains("hidden") || !entry.spec.when) return;
        selectedEvents.forEach(function (event) {
          if (readers.indexOf(event) < 0 && triggerRuleApplies(entry.spec.when, [event], context, t.eventCapabilities || {})) readers.push(event);
        });
      });
      var partial = selectedEvents.length > 1 && readers.length > 0 && readers.length < selectedEvents.length;
      if (!group.scopeNote) {
        group.scopeNote = el("p", { class: "event-scope-note small", role: "note" });
        // under the group's heading (a plain group) or at the top of a folded group's body
        var heading = group.body === group.section ? group.section.querySelector("h4") : null;
        group.body.insertBefore(group.scopeNote, heading ? heading.nextSibling : group.body.firstChild);
      }
      group.scopeNote.classList.toggle("hidden", !partial);
      group.section.classList.toggle("event-scoped", partial);
      group.scopeNote.textContent = partial ? i18nT("ui.events.onlyFor", {
        events: readers.map(function (event) { return tx((info[event] || {}).label || event); }).join(", "),
        others: selectedEvents.filter(function (event) { return readers.indexOf(event) < 0; }).map(function (event) { return tx((info[event] || {}).label || event); }).join(", ")
      }) : "";
    });
  }

  eventSelect.addEventListener("change", function (change) {
    var box = change.target;
    if (box && box.type === "checkbox" && pickerOpen && (replaceTarget || pickerInline)) {
      // one pick and the list closes: the first event of a trigger, or the one that takes a chip's place
      var swapped = replaceTarget;
      if (swapped && box.checked && box.value !== swapped) {
        var old = document.getElementById("trigger-event-" + swapped);
        if (old) old.checked = false;
      } else if (swapped) box.checked = true; // an event that is already chosen stays chosen
      if (box.checked) {
        clearValidationForInput(eventSelect);
        closePicker(box.value);
        return;
      }
    }
    clearValidationForInput(eventSelect);
    updateSelectedSummary();
  });
  scopeSelect.addEventListener("change", function () {
    clearValidationForInput(scopeSelect);
    updateSelectedSummary();
  });
  setPickerOpen(pickerOpen, replaceTarget);

  // Events and scope save as soon as they change; a short pause lets several boxes be ticked before the page redraws.
  var settingsTimer = null;
  function saveSettingsSoon() {
    clearTimeout(settingsTimer);
    settingsTimer = setTimeout(function () { submitTriggerSettings(name, eventSelect, scopeSelect, true); }, 500);
  }
  eventSelect.addEventListener("change", saveSettingsSoon);
  scopeSelect.addEventListener("change", saveSettingsSoon);
  host.appendChild(wrap);
  if (pickerOpen && !pickerInline && state.eventPickerScroll) pickerScroll.scrollTop = state.eventPickerScroll;
  var restoredCount = restoreUnsavedInputs(host, carried);
  if (afterHost) restoredCount += restoreUnsavedInputs(afterHost, carried);
  reportRestoredInputs(restoredCount);
  consumeCarriedInputs("trigger-settings");
  consumeCarriedInputs("trigger-after");
}

/** M17g: the first sentence of a description (the rest is in the row's tooltip and the Wiki). */
function firstSentence(text) {
  var value = String(text || "");
  var match = /^(.+?[.!?])(\s|$)/.exec(value);
  return match ? match[1] : value;
}

/** M17g: text with %placeholders% and 'yaml: keys' shown as code, never as markup. */
function codeChips(text) {
  var parts = [];
  var pattern = /(%[A-Za-z0-9_:.-]+%|'[^']{1,40}')/g;
  var last = 0;
  var value = String(text || "");
  var match;
  while ((match = pattern.exec(value))) {
    if (match.index > last) parts.push(document.createTextNode(value.slice(last, match.index)));
    var token = match[0].charAt(0) === "'" ? match[0].slice(1, -1) : match[0];
    parts.push(el("code", { class: "inline-code", text: token }));
    last = match.index + match[0].length;
  }
  if (last < value.length) parts.push(document.createTextNode(value.slice(last)));
  return parts;
}

function checkedEvents(group) {
  return Array.prototype.map.call(group.querySelectorAll("input[type=checkbox]:checked"), function (box) { return box.value; });
}

function submitTriggerSettings(name, eventSelect, scopeSelect, quiet) {
  var events = checkedEvents(eventSelect);
  var err = document.getElementById("trigger-validation");
  if (!events.length) {
    clearToasts("validation");
    clearValidationMarks({ area: "Trigger settings" });
    var eventsTarget = document.getElementById("trigger-events");
    markValidationTarget(eventsTarget, "ERROR");
    toast(t("ui.submitTriggerSettings.triggerSettingsEventsSelect", { name: name }), "error", function () {
      focusValidationTarget(eventsTarget, { area: "Trigger settings" });
    }, "validation", eventsTarget ? eventsTarget.id : null);
    if (err) { err.textContent = ""; err.className = "validation"; }
    return;
  }

  api("/api/triggers/" + encodeURIComponent(name) + "/trigger", {
    method: "POST", body: { op: "settings", events: events, scope: scopeSelect ? scopeSelect.value : "" }
  }).then(function (resp) {
    state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
    var validationHost = document.getElementById("trigger-validation");
    if (validationHost) { validationHost.textContent = ""; validationHost.className = "validation"; }
    showValidationToasts(resp.validation, { definition: name, area: "Trigger settings" });
    if (!quiet && resp.validation && resp.validation.ok && !(resp.validation.warnings > 0)) {
      toast(t("ui.submitTriggerSettings.triggerSettingsSavedDraft", { name: name }), "success");
    }
    renderDraftPanel();
    hideReview();
    // Scope changes alter the action vocabulary, so reload the complete selected detail from the authoritative draft.
    if (state.selected === name) refreshDetail();
  }).catch(function (error) {
    formError(error, { definition: name, area: "Trigger settings", targetId: "trigger-events" });
    if (err) { err.textContent = ""; err.className = "validation"; }
  });
}

function bind() {
  initExplorerResizer();
  var detailRoot = document.getElementById("detail");
  if (detailRoot) {
    var markDirty = function (event) {
      if (state.reviewOpen) hideReview();
      else state.reviewSeq++;
      syncUnsavedInputMarker(event.target);
      scheduleRecoveryCapture();
    };
    detailRoot.addEventListener("input", markDirty);
    detailRoot.addEventListener("change", markDirty);
  }
  Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (tab) {
    tab.addEventListener("click", function () {
      // A later navigation intent wins over any earlier tab click waiting on the unsaved-input confirmation.
      var navigationSeq = ++state.navigationSeq;
      // Clicking the current kind while an overlay is open means "return to this workspace", not a no-op.
      if (tab.dataset.kind === state.kind) {
        hideReview();
        if (state.backupsOpen) hideBackups();
        if (state.helpOpen) hideHelp();
        if (state.configsOpen) hideConfigs();
        return;
      }
      guardUnsaved(function () {
        if (navigationSeq !== state.navigationSeq) return;
        // Update the selected kind before hideHelp() synchronizes the tab styles from state.
        if (state.backupsOpen) hideBackups();
        if (state.configsOpen) hideConfigs();
        hideReview();
        state.kind = tab.dataset.kind;
        state.targetFileName = null;
        hideHelp();
        state.selected = null;
        state.detail = null;
        state.detailSeq++;
        state.items = [];
        state.files = [];
        renderDetailMessage(PLACEHOLDER);
        saveWorkspace();
        loadList();
      });
    });
  });
  var localeSelect = document.getElementById("locale-select");
  if (localeSelect) {
    localeSelect.addEventListener("change", function () { setLocale(localeSelect.value); });
  }
  var themeToggle = document.getElementById("theme-toggle");
  if (themeToggle) {
    themeToggle.addEventListener("click", function () { setTheme(nextTheme(storedTheme())); });
    renderThemeToggle();
  }
  var helpTab = document.getElementById("help-tab");
  if (helpTab) {
    helpTab.addEventListener("click", function () {
      ++state.navigationSeq;
      Array.prototype.forEach.call(document.querySelectorAll(".tab"), function (other) { other.classList.remove("active"); });
      showHelp();
    });
  }
  var backupsTab = document.getElementById("backups-tab");
  if (backupsTab) {
    backupsTab.addEventListener("click", function () {
      var navigationSeq = ++state.navigationSeq;
      if (state.backupsOpen) { hideBackups(); return; }
      guardUnsaved(function () {
        if (navigationSeq !== state.navigationSeq) return;
        openBackups(null);
      });
    });
  }
  var configsTab = document.getElementById("configs-tab");
  if (configsTab) {
    configsTab.addEventListener("click", function () {
      var navigationSeq = ++state.navigationSeq;
      if (state.configsOpen) { hideConfigs(); return; }
      guardUnsaved(function () {
        if (navigationSeq !== state.navigationSeq) return;
        showConfigs();
      });
    });
  }

  // The review panel's static chrome (index.html): its close button.
  var draftDiffClose = document.getElementById("draft-diff-panel-close");
  if (draftDiffClose) {
    // M19d: drawn from the shared icon registry (app.js explorerActionIcon) instead of a one-off inline <svg> in
    // index.html, so the X glyph has one definition, not two copies that could drift.
    draftDiffClose.appendChild(explorerActionIcon("close"));
    draftDiffClose.addEventListener("click", closeDraftDiffPanel);
  }
  var draftDiffPanelEl = document.getElementById("draft-diff-panel");
  if (draftDiffPanelEl) {
    draftDiffPanelEl.addEventListener("keydown", function (event) {
      if (event.key === "Escape") { event.preventDefault(); closeDraftDiffPanel(); }
    });
  }

  var query = document.getElementById("query");
  query.maxLength = SEARCH_MAX_LENGTH;
  if (state.query && state.query.length > SEARCH_MAX_LENGTH) state.query = state.query.slice(0, SEARCH_MAX_LENGTH);
  var timer = null;
  query.addEventListener("input", function () {
    state.query = query.value.trim();
    saveWorkspace();
    clearTimeout(timer);
    timer = setTimeout(function () { loadList(); }, 150);
  });
  query.addEventListener("keydown", function (e) { if (e.key === "Escape" && query.value) { e.preventDefault(); clearSearch(); } });
  document.addEventListener("keydown", function (e) {
    var tag = (e.target && e.target.tagName) || "";
    var typing = tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || (e.target && e.target.isContentEditable);
    var searchVisible = query.offsetParent !== null && !document.getElementById("confirm-overlay-host");
    if (e.key === "/" && !typing && !e.ctrlKey && !e.metaKey && !e.altKey) {
      if (state.backupsOpen) {
        var backupSearch = document.getElementById("backups-file-query");
        if (backupSearch && backupSearch.offsetParent !== null) {
          e.preventDefault();
          backupSearch.focus();
          backupSearch.select();
          return;
        }
      }
      if (searchVisible) { e.preventDefault(); query.focus(); query.select(); }
    }
  });
  function net(online) {
    var banner = document.getElementById("net-banner");
    if (banner) banner.classList.toggle("hidden", online);
    syncBannerOffset();
    if (online && state.session) { toast(t("shell.backOnline"), "info"); loadList(); }
    // The browser came back online while the gate is retrying: try now instead of waiting out the pause.
    if (online && !state.session && state.gateKey === "gate.unreachable" && state.gateRetry) { var again = state.gateRetry; cancelGateRetry(); again(); }
  }
  window.addEventListener("offline", function () { net(false); });
  window.addEventListener("online", function () { net(true); });
  window.addEventListener("pagehide", function () { captureRecoveryNow(); saveWorkspace(); });
  document.addEventListener("visibilitychange", function () { if (document.visibilityState === "hidden") captureRecoveryNow(); });
  window.addEventListener("focus", resumeIfSignedInElsewhere);
  window.addEventListener("resize", syncBannerOffset);
  var topbarNode = document.querySelector(".topbar");
  if (topbarNode && window.ResizeObserver) new ResizeObserver(function () { syncBannerOffset(); }).observe(topbarNode);
  setupBackToTop();
  window.addEventListener("beforeunload", function (e) {
    if (hasUnsavedInput()) { e.preventDefault(); e.returnValue = ""; }
  });
  if (navigator.onLine === false) net(false);
}

document.addEventListener("DOMContentLoaded", function () {
  bind();
  installActivityHeartbeat();
  // The locale bundle is local and small; boot waits for it so the first screen is already in the chosen language.
  initI18n().then(boot, boot);
});
