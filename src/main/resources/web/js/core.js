"use strict";

// The M10b visual browser plus the M10c block editor and immediate hot Enable/Disable toggle. Vanilla JS, no build step, no CDN.
// Definition edits use detached drafts. YAML file create/rename/delete use dedicated allow-listed endpoints that
// validate, back up and reload on the server; the browser sends a basename, never a filesystem path.
//
// Shared foundation: page state, the el() DOM helper, translations (t, tn, server texts), the theme, form field controls, the API client (api, draft revisions) and the small formatters every screen uses.

var state = { csrf: null, actor: null, permissions: [], kind: "commands", query: "", selected: null, targetFileName: null, session: null, detail: null, items: [], files: [], skipped: 0, listSeq: 0, detailSeq: 0, navigationSeq: 0, busy: false, actionSeq: 0, enabledOverrides: Object.create(null), restoreSelection: null, restoreListScrollTop: null, restorePageScrollY: null, helpOpen: false, reviewOpen: false, reviewSeq: 0, draftDiffOpen: false, draftDiffSeq: 0, collapsedFiles: Object.create(null), listBody: null, restoringWorkspace: false, canEdit: false, triggerEvents: [], revealSelection: false, pendingDetailScroll: false, backupsOpen: false, backupsKind: "commands", backupsQuery: "", backupsGroupsCache: Object.create(null), backupsSearchTimer: null, backupsGroup: null, backupsGroupsPage: 1, backupsListPage: 1, backupsSelected: null, backupsPreview: null, backupsSeq: 0, backupsPendingCode: null, backupsPoll: null, configsOpen: false, configSnapshot: null, configValues: null, configDraft: null, configReview: null, configLocalDirty: false, configBusy: false, gateKey: null, gateMessage: null, gateRetry: null };

// M36: a person holds a draft of each kind, Commands and Triggers, and neither replaces the other. state.draft is the
// one of the kind on screen; a draft stored through it goes under its own kind, so an answer that arrives after a tab
// switch cannot land on the other kind. The tab of the kind not on screen is marked while its draft is pending.
state.draftsByKind = { commands: null, triggers: null };
function draftKindKey(kind) { return String(kind || "").indexOf("trigger") === 0 ? "triggers" : "commands"; }
Object.defineProperty(state, "draft", {
  enumerable: true,
  configurable: true,
  get: function () { return state.draftsByKind[draftKindKey(state.kind)] || null; },
  set: function (value) {
    var held = value && typeof value === "object" ? value : null;
    state.draftsByKind[draftKindKey(held && held.kind ? held.kind : state.kind)] = held;
    if (typeof markDraftTabs === "function") markDraftTabs();
  }
});
// The one-time code each kind's draft waits for in the console, with the answer that brought it: { code, body } or null.
state.consoleWaits = { commands: null, triggers: null };
function markDraftTabs() {
  if (typeof document === "undefined" || !document.querySelectorAll) return;
  Array.prototype.forEach.call(document.querySelectorAll(".tab[data-kind]"), function (tab) {
    var kind = tab.dataset.kind;
    var on = kind !== state.kind && !!state.draftsByKind[kind];
    var dot = tab.querySelector(".tab-draft-dot");
    if (on && !dot) tab.appendChild(el("span", { class: "tab-draft-dot", title: t("ui.draftBar.tabDot"), "aria-label": t("ui.draftBar.tabDot"), role: "img" }));
    else if (!on && dot) dot.remove();
  });
}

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
      if (value === null || value === undefined) return;
      if (key === "class") node.className = value;
      else if (key === "text") node.textContent = value;
      else if (key === "onclick") node.addEventListener("click", value);
      else if (key === "dataset") Object.keys(value).forEach(function (d) { node.dataset[d] = value[d]; });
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

// M23: an icon before a button's (or link's) text, from the shared stroke icon set (explorerActionIcon). The text moves into
// a label span so setButtonLabel() can change it later without dropping the icon; calling withIcon again swaps the icon.
function withIcon(node, name) {
  if (!node) return node;
  var label = node.querySelector(":scope > .btn-label");
  if (!label) {
    label = el("span", { class: "btn-label", text: node.textContent });
    node.textContent = "";
    node.appendChild(label);
  }
  var old = node.querySelector(":scope > .btn-icon");
  var icon = el("span", { class: "btn-icon", "aria-hidden": "true" }, [explorerActionIcon(name)]);
  if (old) node.replaceChild(icon, old); else node.insertBefore(icon, label);
  node.classList.add("has-icon");
  return node;
}

// A short ring around what the page just led to, or what was just made.
function flash(node) {
  node.classList.remove("flow-flash");
  void node.offsetWidth;
  node.classList.add("flow-flash");
  setTimeout(function () { node.classList.remove("flow-flash"); }, 1400);
}

// The text of a button that may carry an icon (withIcon): only its label changes.
function setButtonLabel(node, text) {
  if (!node) return;
  var label = node.querySelector(":scope > .btn-label");
  if (label) label.textContent = text; else node.textContent = text;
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
// The colour a browser or app window gives its own bar (title bar, mobile address bar): the top bar's, per theme, so the
// window frame runs into the page instead of standing above it as a black band. A chosen theme overrides the system one.
var THEME_BAR_COLOURS = { dark: "#161c26", light: "#f7f8fa" };
function applyTheme(theme) {
  if (theme === "light" || theme === "dark") document.documentElement.setAttribute("data-theme", theme);
  else document.documentElement.removeAttribute("data-theme");
  Array.prototype.forEach.call(document.querySelectorAll('meta[name="theme-color"]'), function (meta) {
    var system = /light/.test(meta.getAttribute("media") || "") ? "light" : "dark";
    meta.setAttribute("content", THEME_BAR_COLOURS[theme === "light" || theme === "dark" ? theme : system]);
  });
}
// @param origin the element the change came from (the theme button): the new theme grows from its centre
function setTheme(theme, origin) {
  try {
    if (window.localStorage) {
      if (theme === "light" || theme === "dark") window.localStorage.setItem(THEME_STORAGE_KEY, theme);
      else window.localStorage.removeItem(THEME_STORAGE_KEY);
    }
  } catch (ignored) {}
  var change = function () { applyTheme(theme); renderThemeToggle(); };
  var root = document.documentElement;
  if (prefersReducedMotion()) { change(); return; }
  // M24: a circle from the button with View Transitions; a short colour fade where they are not supported
  if (typeof document.startViewTransition === "function") {
    var box = origin && origin.getBoundingClientRect ? origin.getBoundingClientRect() : null;
    var x = box ? box.left + box.width / 2 : window.innerWidth, y = box ? box.top + box.height / 2 : 0;
    root.style.setProperty("--vt-x", x + "px");
    root.style.setProperty("--vt-y", y + "px");
    root.style.setProperty("--vt-r", Math.hypot(Math.max(x, window.innerWidth - x), Math.max(y, window.innerHeight - y)) + "px");
    root.classList.add("theme-switching");
    var transition = document.startViewTransition(change);
    transition.finished.then(function () { root.classList.remove("theme-switching"); }, function () { root.classList.remove("theme-switching"); });
    return;
  }
  root.classList.add("theme-fade");
  change();
  setTimeout(function () { root.classList.remove("theme-fade"); }, 350);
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
  return capitalFirst(last.replace(/([a-z0-9])([A-Z])/g, "$1 $2").replace(/[-_]+/g, " ").toLowerCase());
}

// The same words with a capital first letter, for a text that stands as a line of its own.
function capitalFirst(words) { return words ? words.charAt(0).toUpperCase() + words.slice(1) : ""; }
// The same words inside a sentence: "A player joins" is "a player joins". A first word such as LuckPerms stays as it is.
function inSentence(words) { return words && !/^\S+\p{Lu}/u.test(words) ? words.charAt(0).toLowerCase() + words.slice(1) : words || ""; }

// Capitals and accents make no difference to a search.
function foldText(text) {
  return String(text).normalize("NFD").replace(/[\u0300-\u036f]/g, "").replace(/[đĐ]/g, "d").toLowerCase();
}

function formatNumber(value) {
  try { return new Intl.NumberFormat(I18N.locale).format(value); } catch (ignored) { return String(value); }
}

// {name} is a value; {name:one|other} is a word chosen by the number in {name} (1 takes the first form; a language
// with one form writes one).
function interpolateText(template, params) {
  return String(template).replace(/\{([A-Za-z0-9_]+)(?::([^{}|]*\|[^{}]*))?\}/g, function (whole, name, forms) {
    if (!params || !Object.prototype.hasOwnProperty.call(params, name)) return whole;
    var value = params[name];
    if (forms !== undefined) {
      var bar = forms.indexOf("|");
      if (bar < 0) return forms;
      return Number(value) === 1 ? forms.slice(0, bar) : forms.slice(bar + 1);
    }
    if (typeof value === "number") return formatNumber(value);
    return value === null || value === undefined ? "" : String(value);
  });
}

// t("configs.title") or t("configs.default", { value: "8" }). Parameters are inserted as text, never as markup.
function t(key, params) {
  var template = i18nLookup(key);
  if (template === null) {
    // before the English messages have loaded every key is missing, and the page is drawn again once they have
    if (I18N.bundles[DEFAULT_LOCALE] && window.console && console.warn) console.warn("Missing translation: " + key);
    return humanizeI18nKey(key);
  }
  return interpolateText(template, params);
}

// "Type / to search", with the / drawn as a key, over a search that / leads to (main.js). The field's own placeholder says
// what it looks for; it takes over once the field has the keyboard, and where there is no keyboard (style.css).
function searchHint() {
  var words = t("search.hint").split("{key}");
  return el("span", { class: "search-hint", "aria-hidden": "true" }, [words[0], el("kbd", { text: "/" }), words[1] || ""]);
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
  if (select._selectUiSync) {
    select._selectUiSync();
    var trigger = document.getElementById("locale-select-control");
    if (trigger) trigger.setAttribute("aria-label", t("shell.language"));
  }
  var code = document.getElementById("locale-code");
  if (code) code.textContent = I18N.locale.split("-")[0].toUpperCase();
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
    // The top bar's height changes with the language (longer labels can wrap); measure it now rather than waiting for
    // its ResizeObserver, so the sticky Explorer and Wiki page list sit right under it in the very next frame.
    if (typeof syncBannerOffset === "function") syncBannerOffset();
    // M19d: applyStaticTranslations just reset the top bar's section breadcrumb to its static fallback text;
    // syncWorkspaceTabs is what redraws it (and the rail's active state) from the current, language-independent state.
    if (state.session) syncWorkspaceTabs();
    labelListPane();
    // The session clock pill (and its "+ 15 minutes") is built once and then only ticks; rebuild it in the new language.
    var clockHost = document.getElementById("session-clock-host");
    if (clockHost) { clockHost.remove(); paintSessionClock(); }
    if (state.session) renderSession();
    else if (state.gateKey) gateT(state.gateKey, state.gateRetry);
    else if (state.gateMessage !== null && state.gateMessage !== undefined) gate(state.gateMessage, state.gateRetry);
    if (state.configsOpen && state.configSnapshot) renderConfigs();
    if (state.aboutOpen) renderAbout();
    if (state.overviewOpen) renderOverview();
    if (state.helpOpen || (typeof wiki !== "undefined" && wiki.floating)) renderWikiView();
    // Commands/Triggers: the Explorer and the draft banner redraw from memory. The open definition is read again (a
    // GET, no draft change) and redrawn in place: text typed into its forms, the Add/Edit action form included, is
    // carried over, so a language switch never loses input.
    if (state.session && state.listBody) renderList(state.listBody);
    if (state.session) renderDraftPanel();
    if (state.session && state.selected && !state.helpOpen && !state.configsOpen && !state.backupsOpen && !state.aboutOpen && !state.overviewOpen) refreshDetail();
    // The right-hand panel: the review is read again (a GET), the one-time console code is redrawn from what it showed.
    if (state.session && state.draftDiffOpen) {
      if (state.reviewMode === "console" && state.consoleConfirmBody) renderConsoleConfirm(state.consoleConfirmBody);
      else if (state.reviewMode === "review" && state.draft) review(true);
    }
    if (state.session && state.backupsOpen) relabelBackups();
    return active;
  });
}

function initI18n() {
  return fetchLanguageList().then(function () { return loadLocale(preferredLocale()); }).then(function () {
    applyStaticTranslations();
    renderLocalePicker();
    labelListPane();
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
  if (spec.kind === "MULTILINE_TEXT" || LONG_TEXT_KEY.test(String(spec.key || ""))) return true;
  return /minimessage|chat text|&-code|motd/i.test(String(spec.help || ""));
}
// Browsers with CSS field-sizing (Chrome/Edge 123+, Safari 26+) size the textarea to its content natively, including
// programmatic value changes and the moment the form becomes visible. Everywhere else a JS fallback does the same.
var NATIVE_FIELD_SIZING = !!(window.CSS && CSS.supports && CSS.supports("field-sizing", "content"));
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
    box = linePreviewBox();
    node.parentNode.insertBefore(box, node.nextSibling);
    node._linePreview = box;
    node._lpSync = linkLinePreviewScroll(node, box);
  }
  node._lpSync.lockBox();
  fillLinePreview(box, node.value);
  node._lpSync.align();
}
// A text as the player sees it, line by line, in a box of its own; an empty text has no box.
function linePreviewBox() { return el("div", { class: "field-linepreview", "aria-hidden": "true", "data-caption": t("ui.field.serverView") }); }
function fillLinePreview(box, text) {
  box.textContent = "";
  box.hidden = !text;
  if (!text) return;
  var lines = mcParseLines(text);
  // One line needs no number.
  box.classList.toggle("is-single", lines.length === 1);
  lines.forEach(function (segs, i) {
    var cell = el("span", { class: "lp-t" });
    if (segs.length) mcAppendSegments(cell, segs);
    else cell.textContent = "\u00a0";
    box.appendChild(el("div", { class: "lp-row" }, [el("span", { class: "lp-n", text: String(i + 1) }), cell]));
  });
}
function scheduleAutoGrow(node) {
  if (!node || node.tagName !== "TEXTAREA") return;
  syncLinePreview(node);
  autoGrowTextarea(node);
  if (window.requestAnimationFrame) window.requestAnimationFrame(function () { syncLinePreview(node); autoGrowTextarea(node); });
}
// Build the control for one schema field: a textarea for long text and for every text that is stored with a line break
// (a one-line input would join its lines, and saving the form would then store them joined), a plain input otherwise.
function createFieldControl(spec, props, value) {
  var v = value === undefined || value === null ? "" : String(value);
  if (isBooleanSpec(spec)) return booleanControl(spec, props, v);
  if (spec.options && spec.options.length) return choiceControl(spec, props, v);
  if (!isLongTextSpec(spec) && !/[\r\n]/.test(v)) {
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

// M36e: a true/false field is picked, not typed: not set (the default), yes or no. A stored text that is neither stays
// as a choice of its own, so opening the form changes nothing. There is no placeholder to say what the field does, so
// fieldHint() puts its help under the control.
function isBooleanSpec(spec) { return !!spec && spec.kind === "BOOLEAN"; }
// A list of actions or steps: it is edited in a list of its own, never as text.
function isListSpec(spec) { return !!spec && (spec.kind === "ORDERED_LIST" || spec.kind === "KEYED_STEP_MAP"); }

function booleanControl(spec, props, value) {
  var choices = [["", t("ui.field.notSet")], ["true", t("ui.field.yes")], ["false", t("ui.field.no")]];
  if (value !== "" && value !== "true" && value !== "false") choices.push([value, value]);
  var select = el("select", { id: props.id, title: props.title || null, "aria-required": spec.required ? "true" : null },
    choices.map(function (choice) { return el("option", { value: choice[0], text: choice[1] }); }));
  setControlBaseline(select, value);
  return select;
}

// M40e: a field with a fixed set of choices. The first one is what applies when the field is absent, so choosing it leaves
// the field out, unless the file names it. A stored text that is none of them stays as a choice of its own.
function choiceControl(spec, props, value) {
  var choices = spec.options.map(function (option, place) { return [place === 0 && value !== option.value ? "" : option.value, tx(option.label)]; });
  if (!choices.some(function (choice) { return choice[0] === value; })) choices.push([value, value]);
  var select = el("select", { id: props.id, title: props.title || null }, choices.map(function (choice) { return el("option", { value: choice[0], text: choice[1] }); }));
  setControlBaseline(select, value);
  return select;
}

// M40e: what is offered for a field: the names the proxy knows, one click to add. Null for a field without an offer.
function fieldOffers(spec, input) {
  if (!spec || !spec.suggest) return null;
  return valueChips(input, { live: String(spec.suggest), list: spec.kind === "STRING_LIST", id: function (part) { return input.id + "-" + part; } });
}

// M40e: a field that only means something once a list field beside it holds more than one ("which one first") is shown
// from then on. One that is set is always shown: what a definition uses is never hidden.
function watchSeveral(specs, prefix) {
  (specs || []).forEach(function (spec) {
    var list = spec.several ? document.getElementById(prefix + spec.several) : null, control = list && document.getElementById(prefix + spec.key);
    if (!control) return;
    var holder = control.closest(".field-control"), label = holder.previousElementSibling;
    var sync = function () {
      var away = !control.value && list.value.split(",").filter(function (part) { return part.trim(); }).length < 2;
      holder.classList.toggle("hidden", away);
      label.classList.toggle("hidden", away);
    };
    list.addEventListener("input", sync);
    control.addEventListener("change", sync);
    sync();
  });
}

function fieldHint(spec) {
  if (!isBooleanSpec(spec) || !spec.help) return null;
  // The chat editor and the Wiki show the same help, where "(true or false)" says what to write; here the choices do.
  var text = tx(spec.help).replace(/\s*\(true [^;)]*false\)/i, "").replace(/\(true [^;)]*false;\s*/i, "(");
  return el("p", { class: "field-hint", text: capitalFirst(text) });
}

// Sets what a control shows, and makes that its saved value: what it shows afterwards is compared with it.
function setControlBaseline(control, value) {
  if (control.tagName === "SELECT") {
    Array.prototype.forEach.call(control.options, function (option) { option.defaultSelected = option.value === value; });
    control.value = value;
    if (control._selectUiSync) control._selectUiSync();
    return;
  }
  control.value = value;
  control.defaultValue = value;
}

// The server names a change by its enum (ADDED, REMOVED, CHANGED); the badge says it in the page's language.
var REVIEW_CHANGE_KINDS = { ADDED: "ui.renderReview.kind.added", REMOVED: "ui.renderReview.kind.removed", CHANGED: "ui.renderReview.kind.changed" };
function reviewChangeKind(kind) {
  var key = REVIEW_CHANGE_KINDS[String(kind || "CHANGED").toUpperCase()];
  return key ? t(key) : str(kind, "changed");
}

// M40f: a list too long to look through (players, servers, events) has a field to type in. However many entries it has, it
// draws a few dozen (or all, when that is not twice as many) and says how many more there are, and it keeps its place and its height while someone types.
var SEARCH_FROM = 13;  // a drop-down with so many entries gets the field
var SEARCH_DRAWN = 50;
var SEARCH_ROOM = 200; // where neither side of the control has as much, the list lies over it

// how: { label, entries: [{ text, title, disabled }], current: the place of the chosen one or -1, typed: what is in the
// field at first, choose(place), closed() }. The control it belongs to needs an id.
function openSearchList(anchor, how) {
  closeOpenList();
  var listId = anchor.id + "-listbox";
  var find = el("input", {
    type: "text", role: "combobox", "aria-autocomplete": "list", "aria-expanded": "true", "aria-controls": listId, "aria-label": how.label,
    placeholder: t("ui.decorateSelect.find"), autocomplete: "off", spellcheck: "false", maxlength: "64"
  });
  var list = el("div", { id: listId, class: "select-options", role: "listbox", tabindex: "-1", "aria-label": how.label });
  var rest = el("p", { class: "select-rest", role: "status" });
  var panel = el("div", { class: "select-menu is-search", role: "dialog", "aria-label": how.label }, [el("div", { class: "search-field" }, [find]), list, rest]);
  var folded = how.entries.map(function (entry) { return foldText(entry.text); });
  var drawn = [];  // the places of the entries that are drawn
  var active = -1; // the row Enter takes
  var height = 0;

  function matches(typed) {
    var all = how.entries.map(function (entry, place) { return place; });
    if (!typed) {
      // in their own order; a chosen one too far down to be drawn comes first
      return how.current < SEARCH_DRAWN ? all : [how.current].concat(all.filter(function (place) { return place !== how.current; }));
    }
    return all.filter(function (place) { return folded[place].indexOf(typed) === 0; })
      .concat(all.filter(function (place) { return folded[place].indexOf(typed) > 0; }));
  }
  function draw() {
    var typed = foldText(find.value.trim()), found = matches(typed);
    drawn = found.length <= SEARCH_DRAWN * 2 ? found : found.slice(0, SEARCH_DRAWN);
    active = -1;
    list.textContent = "";
    drawn.forEach(function (place, row) {
      var entry = how.entries[place], chosen = place === how.current;
      list.appendChild(el("div", {
        id: listId + "-option-" + place, class: "select-option" + (chosen ? " is-selected" : ""), role: "option", title: entry.title || entry.text,
        "aria-selected": String(chosen), "aria-disabled": entry.disabled ? "true" : null, "aria-setsize": String(found.length), "aria-posinset": String(row + 1)
      }, [el("span", { text: entry.text })]));
    });
    list.scrollTop = 0;
    panel.classList.toggle("is-empty", !found.length);
    rest.textContent = !found.length ? t("ui.decorateSelect.nothing", { text: find.value.trim() })
      : found.length > drawn.length ? t("ui.decorateSelect.more", { count: found.length - drawn.length }) : "";
    if (typed) step(1); else setActive(drawn.indexOf(how.current));
  }
  function setActive(row) {
    if (list.children[active]) list.children[active].classList.remove("is-active");
    active = row;
    var option = list.children[row];
    [find, list].forEach(function (node) {
      if (option) node.setAttribute("aria-activedescendant", option.id); else node.removeAttribute("aria-activedescendant");
    });
    if (option) option.classList.add("is-active");
  }
  function show(row) {
    setActive(row);
    var option = list.children[row];
    if (!option) return;
    if (option.offsetTop < list.scrollTop) list.scrollTop = option.offsetTop;
    else if (option.offsetTop + option.offsetHeight > list.scrollTop + list.clientHeight) list.scrollTop = option.offsetTop + option.offsetHeight - list.clientHeight;
  }
  // so many rows down or up, passing over the ones that cannot be chosen; one step from an end leads to the other
  function step(by) {
    var last = drawn.length - 1, way = by < 0 ? -1 : 1;
    var row = active < 0 ? (way > 0 ? 0 : last) : active + by;
    if (row < 0) row = Math.abs(by) > 1 && active > 0 ? 0 : last;
    if (row > last) row = Math.abs(by) > 1 && active < last ? last : 0;
    for (var tries = 0; tries <= last && how.entries[drawn[row]].disabled; tries++) row = (row + way + last + 1) % (last + 1);
    if (last >= 0 && !how.entries[drawn[row]].disabled) show(row);
  }
  function take(row) {
    var place = drawn[row];
    if (place === undefined || how.entries[place].disabled) return;
    close(false);
    how.choose(place);
  }

  // beside the control, on the side with more room, and inside what is seen of the page: a phone's keyboard covers a part
  function put() {
    if (!anchor.isConnected) { close(false); return; }
    var seen = window.visualViewport;
    var top = seen ? seen.offsetTop : 0, bottom = top + (seen ? seen.height : window.innerHeight);
    var left = seen ? seen.offsetLeft : 0, right = left + (seen ? seen.width : document.documentElement.clientWidth);
    var box = anchor.getBoundingClientRect(), below = bottom - box.bottom - 12, above = box.top - top - 12;
    var up = below < height && above > below;
    var high = Math.min(height, Math.max(up ? above : below, Math.min(SEARCH_ROOM, bottom - top - 16)));
    var wide = Math.min(Math.max(box.width, 260), right - left - 16);
    panel.style.width = wide + "px";
    panel.style.height = high + "px";
    panel.style.left = Math.max(left + 8, Math.min(box.left, right - wide - 8)) + "px";
    panel.style.top = Math.max(top + 8, Math.min(up ? box.top - high - 4 : box.bottom + 4, bottom - high - 8)) + "px";
  }
  function onScroll(event) { if (!panel.contains(event.target)) put(); }
  function onOutside(event) { if (!panel.contains(event.target) && !anchor.contains(event.target)) close(false); }
  function onKey(event) {
    if (event.key === "Escape" || event.key === "Tab") {
      // Tab goes on from the control, as the list stands at the end of the page
      if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); }
      close(true);
    } else if (event.isComposing || !panel.contains(event.target)) {
      return;
    } else if (event.key === "Enter") {
      event.preventDefault();
      take(active);
    } else if (event.key === "ArrowDown" || event.key === "ArrowUp" || event.key === "PageDown" || event.key === "PageUp") {
      event.preventDefault();
      step((/Down$/.test(event.key) ? 1 : -1) * (/^Page/.test(event.key) ? 7 : 1));
    } else if (event.key.length === 1 && !event.ctrlKey && !event.metaKey && !event.altKey) {
      find.focus({ preventScroll: true });
    }
  }
  function close(restoreFocus) {
    if (!panel.isConnected) return;
    document.removeEventListener("pointerdown", onOutside, true);
    document.removeEventListener("keydown", onKey, true);
    window.removeEventListener("scroll", onScroll, true);
    window.removeEventListener("resize", put);
    if (window.visualViewport) ["resize", "scroll"].forEach(function (name) { window.visualViewport.removeEventListener(name, put); });
    panel.remove();
    openSelectList = null;
    drawWaiting();
    anchor.setAttribute("aria-expanded", "false");
    if (how.closed) how.closed();
    if (restoreFocus && anchor.isConnected) anchor.focus({ preventScroll: true });
  }

  find.addEventListener("input", draw);
  list.addEventListener("mousedown", function (event) { event.preventDefault(); }); // the field keeps the focus
  list.addEventListener("mousemove", function (event) {
    var row = Array.prototype.indexOf.call(list.children, event.target.closest(".select-option"));
    if (row >= 0 && row !== active && !how.entries[drawn[row]].disabled) setActive(row);
  });
  list.addEventListener("click", function (event) { take(Array.prototype.indexOf.call(list.children, event.target.closest(".select-option"))); });

  find.value = how.typed || "";
  document.body.appendChild(panel);
  draw();
  height = panel.offsetHeight;
  put();
  show(active);
  openSelectList = function () { close(true); };
  anchor.setAttribute("aria-expanded", "true");
  document.addEventListener("pointerdown", onOutside, true);
  document.addEventListener("keydown", onKey, true);
  window.addEventListener("scroll", onScroll, true);
  window.addEventListener("resize", put);
  if (window.visualViewport) ["resize", "scroll"].forEach(function (name) { window.visualViewport.addEventListener(name, put); });
  // on a touch screen the keyboard would cover the list: it comes when the field is touched
  (window.matchMedia("(pointer: coarse)").matches ? list : find).focus({ preventScroll: true });
  return { close: close };
}

// Keep native select values as the source of truth, but render the menu in <body> so scrolling
// panes cannot clip it. Every option remains available in a bounded, independently scrollable list.
var selectUiSequence = 0;
// M25: a select laid out by its parent's flexbox keeps that size: its wrapper takes the select's flex.
function selectFlex(select) {
  if (!/flex/.test(window.getComputedStyle(select.parentNode).display)) return "";
  var flex = window.getComputedStyle(select).flex;
  return flex && flex !== "0 1 auto" ? flex : "";
}

// The labels around a select, by the id each one names.
function labelsAround(select) {
  var named = Object.create(null);
  Array.prototype.forEach.call(select.getRootNode().querySelectorAll("label[for]"), function (label) {
    (named[label.getAttribute("for")] = named[label.getAttribute("for")] || []).push(label);
  });
  return named;
}

// All of them at once: their styles and labels are read before the first one is changed. A look at either after a change
// goes through the whole page again, and a trigger with a thousand conditions has a thousand selects.
function decorateSelects(selects) {
  var plain = Array.prototype.filter.call(selects, function (select) { return !select._selectUiSync; });
  if (!plain.length) return;
  var sizes = plain.map(selectFlex), labels = labelsAround(plain[0]);
  plain.forEach(function (select, i) { decorateSelect(select, sizes[i], labels); });
}

function decorateSelect(select, size, labels) {
  if (!select || select._selectUiSync) return select;
  if (size === undefined) size = selectFlex(select);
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
  // M25: the same stroke chevron as the rest of the page (it was a "▾" glyph); CSS turns it down, and up while open
  var chevron = el("span", { class: "select-chevron", "aria-hidden": "true" }, [explorerActionIcon("chevron")]);
  trigger.appendChild(valueNode);
  trigger.appendChild(chevron);
  if (select.getAttribute("aria-label")) trigger.setAttribute("aria-label", select.getAttribute("aria-label"));
  if (select.hasAttribute("required") || select.getAttribute("aria-required") === "true") trigger.setAttribute("aria-required", "true");

  // Keep the visible label associated with the actual, keyboard-accessible control. In a form the label stands beside
  // the control's own box, not inside it, so the labels the browser knows of are looked at too.
  ((labels || labelsAround(select))[select.id] || []).forEach(function (label) { label.setAttribute("for", triggerId); });
  if (size) wrapper.style.flex = size;
  parent.insertBefore(wrapper, select);
  wrapper.appendChild(trigger);
  wrapper.appendChild(select);
  select.classList.add("select-native-source");
  select.setAttribute("aria-hidden", "true");
  select.tabIndex = -1;

  var menu = null;
  var search = null; // the open list with a field to type in, instead of the menu
  var optionButtons = [];

  function isLong() { return (select._later ? select._later.count : select.options.length) >= SEARCH_FROM; }
  // select._opens(trigger, typed): somebody else shows what there is to choose (the search of pick.js).
  // select._later: { count, fill } of a select that holds only its chosen option until its list is opened.
  function fillOptions() {
    var later = select._later;
    select._later = null;
    if (later) later.fill();
  }

  function sync() {
    var selected = select.options[select.selectedIndex];
    valueNode.textContent = (selected ? selected.textContent : t("ui.decorateSelect.chooseOption"));
    trigger.disabled = !!select.disabled;
    if (select.getAttribute("aria-invalid") === "true") trigger.setAttribute("aria-invalid", "true");
    else trigger.removeAttribute("aria-invalid");
    trigger.title = selected ? selected.title || selected.textContent : "";
    trigger.setAttribute("aria-haspopup", isLong() ? "dialog" : "listbox");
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
    if (rect.width < 100) { // a control that shows only a sign: its list is as wide as its words, and ends where the control does
      menu.style.width = "max-content";
      width = Math.min(Math.max(rect.width, menu.offsetWidth + 1, 148), window.innerWidth - 2 * padding);
      left = Math.max(padding, Math.min(rect.left, window.innerWidth - width - padding));
    }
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
    openSelectList = null;
    drawWaiting();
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
    } else if (event.key === "Tab") {
      closeMenu(true); // the menu stands at the end of the page: Tab goes on from the control it belongs to
    }
  }

  function choose(option) {
    if (!option || option.disabled || select.disabled) return;
    var changed = select.value !== option.value;
    select.value = option.value;
    closeMenu(false);
    sync();
    trigger.focus(); // before the change is told: a form that is drawn again for it gives the focus back
    if (changed) select.dispatchEvent(new Event("change", { bubbles: true }));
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

  function openSearch(typed) {
    fillOptions();
    var options = Array.prototype.slice.call(select.options);
    search = openSearchList(trigger, {
      label: trigger.getAttribute("aria-label") || labelText() || t("ui.decorateSelect.chooseOption"),
      entries: options.map(function (option) { return { text: option.textContent, title: option.title, disabled: option.disabled }; }),
      current: select.selectedIndex,
      typed: typed,
      choose: function (place) { choose(options[place]); },
      closed: function () { search = null; }
    });
  }

  function labelText() {
    var label = document.querySelector('label[for="' + CSS.escape(triggerId) + '"]');
    return label ? label.textContent.trim() : "";
  }

  function openMenu() {
    if (select.disabled) return;
    if (select._opens) { select._opens(trigger); return; }
    if (search) { search.close(true); return; }
    if (menu) { closeMenu(false); return; }
    if (isLong()) { openSearch(""); return; }
    fillOptions();
    menu = el("div", { id: menuId, class: "select-menu", role: "listbox", "aria-label": trigger.getAttribute("aria-label") || id });
    optionButtons = [];
    Array.prototype.forEach.call(select.options, function (option, index) {
      var item = el("button", {
        id: menuId + "-option-" + index, type: "button", class: "select-option",
        role: "option", "aria-selected": String(index === select.selectedIndex), title: option.title || null,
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
    openSelectList = function () { closeMenu(true); };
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
    } else if (event.key.length === 1 && isLong() && !select.disabled && !event.ctrlKey && !event.metaKey && !event.altKey) {
      event.preventDefault(); // typing on the closed control searches at once
      if (select._opens) { select._opens(trigger, event.key); return; }
      openSearch(event.key);
    }
  });
  select.addEventListener("change", sync);
  // M25: a select switched on or off, or marked invalid, after it was decorated: the trigger follows
  if (typeof MutationObserver === "function") {
    new MutationObserver(sync).observe(select, { attributes: true, attributeFilter: ["disabled", "aria-invalid"] });
  }
  select._selectUiSync = sync;
  sync();
  return select;
}

// ---- Dialogs ----
// An open dialog holds the page: everything that comes before it (the page, the floating Wiki, a dialog underneath) is
// inert, so no click, key or screen reader reaches it. The messages stay live, and a list opened in the dialog comes
// after it. Each entry is { overlay, cancel, resume }; cancel does what Escape does. The last one is on top.
// When the session ends, the open dialogs are put away with what was typed in them, so the sign-in form can be used, and
// they come back after signing in again (resume: what a dialog then has to ask the server for once more).
var openDialogs = [];
var dialogsAway = false;
var focusBeforeAway = null;

function topDialog() { return dialogsAway ? null : openDialogs[openDialogs.length - 1] || null; }
function dialogIsOpen() { return !!topDialog(); }

// The dialogs listen for keys on the whole page: each one asks first whether it is the one in front.
function dialogHasKeys(overlay) { return dialogIsOpen() && topDialog().overlay === overlay; }

function pushDialog(overlay, cancel, resume) {
  openDialogs.push({ overlay: overlay, cancel: cancel, resume: resume });
  overlay.classList.toggle("hidden", dialogsAway);
  document.body.appendChild(overlay);
  holdPageBehindDialogs();
}

function dropDialog(overlay) {
  openDialogs = openDialogs.filter(function (open) { return open.overlay !== overlay; });
  if (overlay.parentNode) overlay.parentNode.removeChild(overlay);
  holdPageBehindDialogs(); // before the caller gives the focus back: an inert element cannot take it
}

// A drop-down's list or a menu that is drawn over the page, closed as Escape would.
var openSelectList = null;
function closeOpenList() {
  if (openSelectList) openSelectList();
  if (openFloatingMenu) openFloatingMenu();
}

// ---- Drawing again after a save ----
// M40f: what is changed goes into the draft at once, and then its part of the page is drawn again. While a list or a menu is
// open there, that would take away the control it belongs to, and what is chosen would go nowhere: the redraw waits until
// it is closed and what was chosen in it is saved.
var waitingRedraws = Object.create(null); // by part of the page; a newer one takes the place of an older one
var writesUnderway = 0;

function holdsRedraw() { return !!openSelectList || !!popover || !!document.querySelector("#detail .action-menu.open, #detail .type-panel > .pick, #trigger-events > .pick:not(.is-fixed), #detail .trigger-condition-editor .pick"); }

function drawAgain(part, draw) {
  delete waitingRedraws[part];
  if (holdsRedraw()) waitingRedraws[part] = draw; else draw();
}

// Asked after a list or a menu was closed and after every write. A choice tells the page what changed only after its list is
// closed, hence the timer.
function drawWaiting() {
  setTimeout(function () {
    if (holdsRedraw() || writesUnderway || Object.keys(pendingDraftWrites).length) return;
    var ready = waitingRedraws;
    waitingRedraws = Object.create(null);
    Object.keys(ready).forEach(function (part) { ready[part](); });
  }, 0);
}

function noteWrite(answer) {
  writesUnderway++;
  answer.then(function () { writesUnderway--; drawWaiting(); }, function () {
    writesUnderway--;
    waitingRedraws = Object.create(null); // the form says what is wrong with it, and that has to stay
  });
}

function putDialogsAway() {
  if (dialogsAway) return;
  focusBeforeAway = document.activeElement;
  dialogsAway = true;
  openDialogs.forEach(function (open) { open.overlay.classList.add("hidden"); });
  holdPageBehindDialogs();
}

function bringDialogsBack() {
  if (!dialogsAway) return;
  dialogsAway = false;
  openDialogs.forEach(function (open) {
    open.overlay.classList.remove("hidden");
    document.body.appendChild(open.overlay); // in front of what signing in has just drawn
    if (open.resume) open.resume();
  });
  holdPageBehindDialogs();
  var top = topDialog();
  if (!top) return;
  if (top.overlay.contains(focusBeforeAway)) focusBeforeAway.focus();
  if (!top.overlay.contains(document.activeElement)) (dialogStops(top.overlay)[0] || document.body).focus();
}

function cancelAllDialogs() {
  openDialogs.slice().reverse().forEach(function (open) { open.cancel(); });
}

// The browser's Back closes the dialog on top instead of changing the screen under it. False when none is open.
function cancelTopDialog() {
  var top = topDialog();
  if (top) top.cancel();
  return !!top;
}

function holdPageBehindDialogs() {
  var top = dialogIsOpen() ? topDialog().overlay : null;
  Array.prototype.forEach.call(document.body.children, function (node) {
    if (node.tagName === "SCRIPT" || node.id === "toasts" || node.id === "net-banner") return;
    if (top && (node.compareDocumentPosition(top) & 4)) node.setAttribute("inert", ""); // 4: the dialog comes after it
    else node.removeAttribute("inert");
  });
}

function dialogStops(dialog) {
  return Array.prototype.filter.call(dialog.querySelectorAll("button, [href], input, select, textarea, [tabindex]"), function (node) {
    return !node.disabled && node.tabIndex >= 0 && !node.closest("[hidden], .hidden");
  });
}

// Tab and Shift+Tab go round inside an open dialog, and come back into it from anywhere else on the page.
function keepTabInside(dialog, event) {
  if (event.key !== "Tab" || !dialog) return;
  var stops = dialogStops(dialog);
  if (!stops.length) { event.preventDefault(); return; }
  var first = stops[0], last = stops[stops.length - 1], active = document.activeElement;
  if (event.shiftKey ? active !== first && dialog.contains(active) : active !== last && dialog.contains(active)) return;
  event.preventDefault();
  (event.shiftKey ? last : first).focus();
}

// M25: every <select> on the page is drawn by decorateSelect, so all dropdowns look and open the same way. A select
// that is deliberately hidden (aria-hidden, .visually-hidden) is left alone. New selects are picked up as they appear.
function decorateAllSelects(scope) {
  decorateSelects(Array.prototype.filter.call((scope || document).querySelectorAll("select"), function (select) {
    return select.parentNode && select.getAttribute("aria-hidden") !== "true"
        && !select.classList.contains("visually-hidden") && !select.classList.contains("select-native-source");
  }));
}

function watchSelects() {
  decorateAllSelects(document);
  if (typeof MutationObserver !== "function") return;
  new MutationObserver(function (records) {
    for (var i = 0; i < records.length; i++) {
      for (var j = 0; j < records[i].addedNodes.length; j++) {
        var node = records[i].addedNodes[j];
        if (node.nodeType === 1) decorateAllSelects(node.tagName === "SELECT" ? node.parentNode : node);
      }
    }
  }).observe(document.body, { childList: true, subtree: true });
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

// What is larger than this goes to the server in parts: the relay lets no message through that is over 1 MiB.
var PART_BYTES = 512 * 1024;

// The parts one after another; ends with the id that the request they belong to names.
function sendInParts(bytes) {
  function part(at, id) {
    var next = Math.min(at + PART_BYTES, bytes.byteLength);
    return askServer("/api/upload?" + (id === null ? "size=" + bytes.byteLength : "id=" + encodeURIComponent(id) + "&at=" + at), {
      method: "POST", type: "application/octet-stream", patient: true
    }, bytes.slice(at, next), null).then(function (answer) { return next < bytes.byteLength ? part(next, answer.id) : answer.id; });
  }
  return part(0, null);
}

// options: method, and body (sent as JSON) or bytes (sent as they are, with their type).
function rawApi(path, options) {
  options = options || {};
  var sent = options.bytes || (options.body ? JSON.stringify(options.body) : null);
  // a character takes at most three bytes
  if (typeof sent === "string" && sent.length * 3 > PART_BYTES) sent = new TextEncoder().encode(sent);
  var large = sent && typeof sent !== "string" && sent.byteLength > PART_BYTES;
  var answer = large ? sendInParts(sent).then(function (id) { return askServer(path, options, null, id); }) : askServer(path, options, sent, null);
  if (options.method && options.method !== "GET") noteWrite(answer);
  return answer;
}

// Every failure is normalised: kind "network" (status 0, unreachable or timeout) or "http". Anything without a kind is a
// bug or malformed data on this side and is reported generically by handle().
function askServer(path, options, sent, upload) {
  var startedAt = nowMs();
  var headers = { "Accept": "application/json" };
  if (options.type || options.body) headers["Content-Type"] = options.type || "application/json";
  if (upload) headers["X-VC-Upload"] = upload;
  if (state.csrf && options.method && options.method !== "GET") headers["X-CSRF-Token"] = state.csrf;
  // M36: which of the person's two drafts a draft route means
  if (state.kind === "commands" || state.kind === "triggers") headers["X-VC-Kind"] = state.kind;
  var ctrl = window.AbortController ? new AbortController() : null;
  var timer = ctrl ? setTimeout(function () { ctrl.abort(); }, upload || options.bytes || options.patient ? 60000 : 15000) : null;
  return fetch(path, {
    method: options.method || "GET",
    headers: headers,
    credentials: "same-origin",
    // Browsing data is live filesystem state; bypass cached empty listings from older editor sessions.
    cache: "no-store",
    body: sent || undefined,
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
var GUARDED_ROUTE = /^\/api\/(commands|triggers)\/([^\/?#]+)\/(?:form|field|actions|trigger|steps|subcommands|usages|yaml)(?:[?#].*)?$/;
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
  var attempt = function (mayResolveSwitch) {
    var body = Object.assign({}, options.body);
    if (body.revision === undefined) body.revision = expectedDraftRevision(match[1], match[2]);
    return rawApi(path, Object.assign({}, options, { body: body })).then(function (resp) {
      if (resp && resp.draft && typeof resp.draft === "object") state.draft = resp.draft;
      return resp;
    }, function (error) {
      noteDraftConflict(error);
      // Another definition holds unsaved edits: ask whether to save or discard them, then make this edit after all,
      // instead of refusing it. Staying keeps the refusal, so nothing changes.
      if (mayResolveSwitch && error && error.draftSwitchRequired && typeof resolveDraftSwitch === "function") {
        return resolveDraftSwitch(error).then(function (resolved) {
          if (!resolved) throw error;
          return attempt(false);
        });
      }
      throw error;
    });
  };
  var run = function () { return attempt(true); };
  var result = guardedQueue.then(run, run);
  guardedQueue = result.then(function () {}, function () {});
  return result;
}

// Draft writes that wait for a short pause (ticking several event boxes, building a condition). Save runs them at
// once first, so what was just changed is part of what gets saved.
var pendingDraftWrites = Object.create(null);
function deferDraftWrite(key, write, delay) {
  var waiting = pendingDraftWrites[key];
  if (waiting) clearTimeout(waiting.timer);
  var run = function () { delete pendingDraftWrites[key]; write(); };
  pendingDraftWrites[key] = { timer: setTimeout(run, delay), run: run };
}
function cancelDraftWrite(key) {
  var waiting = pendingDraftWrites[key];
  if (waiting) clearTimeout(waiting.timer);
  delete pendingDraftWrites[key];
}
function flushDraftWrites() {
  Object.keys(pendingDraftWrites).forEach(function (key) {
    var waiting = pendingDraftWrites[key];
    clearTimeout(waiting.timer);
    waiting.run();
  });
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

// ---- M36e: names for ids ----
// The page says what a thing is in words; the id that the YAML file holds stays in tooltips and small code. An id
// this page has no words for (another plugin's event, a typing mistake in the file) is shown as it is written,
// without its underscores.
// A command type or an event in a word or two, for a list: "First join".
function typeShortName(id) {
  var text = i18nLookup("ui.typeName." + id);
  return text === null ? String(id).replace(/_+/g, " ") : text;
}

// Its name in the pickers and the Wiki: "A player joins for the first time".
function typeLabel(id, kind) {
  var text = i18nLookup("registry." + (kind === "triggers" ? "event." : "commandType.") + id + ".label");
  return text === null ? typeShortName(id) : text;
}

// The same with the id, for a tooltip.
function typeFullName(id, kind) { return typeLabel(id, kind) + " (" + id + ")"; }

// The ids in what the server sends as a type: one for a command, one or more events for a trigger, "?" for none.
function typeIds(text) { return String(text || "").split(/[\s,]+/).filter(function (id) { return id && id !== "?"; }); }

function typeNames(ids, separator) { return (ids || []).map(typeShortName).join(separator || ", "); }

function typeFullNames(ids, kind) { return (ids || []).map(function (id) { return typeFullName(id, kind); }).join(", "); }

// An action's kind in words: the list's own label for it, else the registry's; "Wait" for a bare pause.
function actionTypeWords(type, info) {
  if (info && info.label) return tx(info.label);
  var text = type ? i18nLookup("registry.actionType." + type + ".label") : null;
  return text === null ? fieldLabel(type || "delay") : text;
}

// A form field's name, from its key or its spec: the schema's own label when it has one, the page's words for the key,
// a trigger setting's label, else the key read as words ("max-uses" is "Max uses").
function fieldLabel(field) {
  var spec = field && typeof field === "object" ? field : null;
  var key = String((spec ? spec.key : field) || "");
  if (spec && spec.label) return tx(String(spec.label));
  var text = i18nLookup("ui.fieldName." + key.replace(/-/g, "_"));
  if (text === null) text = i18nLookup("registry.triggerField." + key + ".label");
  return text === null ? fieldWords(key) : text;
}

function fieldWords(key) {
  return capitalFirst(String(key || "").replace(/[-_]+/g, " ").trim()) || String(key || "");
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

function str(v, fallback) { return v === null || v === undefined || v === "" ? (fallback === undefined ? "" : fallback) : String(v); }
function cls(v) { return String(v || "unknown").replace(/[^a-z0-9-]/gi, "") || "unknown"; }

// ---- M12c: backup browser / recovery view --------------------------------------------------
// The recovery view is read-only until the operator deliberately starts a restore. A restore is never applied from the
// browser: the server mints a one-time code and the operator confirms it in the proxy console/chat. This view refreshes
// its file tree and definition list only from the authoritative restore result.

// Dates are written in the page's language, in the browser's own form of it when it has one (en-GB rather than en-US).
function dateLocale() {
   var own = I18N.locale.split("-")[0];
   var listed = navigator.languages && navigator.languages.length ? navigator.languages : [navigator.language];
   for (var i = 0; i < listed.length; i++) {
      if (String(listed[i] || "").toLowerCase().split("-")[0] === own) return listed[i];
   }
   return I18N.locale;
}

function formatStamp(ms) {
   var value = Number(ms);
   if (!isFinite(value) || value <= 0) return t("ui.formatStamp.unknownTime");
   try { return new Date(value).toLocaleString(dateLocale()); } catch (e) { return String(ms); }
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
   try { return new Date(value).toLocaleTimeString(dateLocale(), { hour: "2-digit", minute: "2-digit", second: "2-digit" }); } catch (e) { return String(ms); }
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
      return d.toLocaleDateString(dateLocale(), { weekday: "short", month: "short", day: "numeric", year: d.getFullYear() === now.getFullYear() ? undefined : "numeric" });
   } catch (e) { return d.toDateString(); }
}
