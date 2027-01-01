"use strict";

// The built-in Wiki (M13b) and the reference pages generated from the registries (M17c).

// ---- M13b: built-in offline Wiki ----------------------------------------------------------------
// Pages are authored in docs/wiki/<locale>/<id>.md, packaged into the plugin JAR and served from this origin, so the Wiki
// needs no Internet access. The index (docs/wiki/index.json) lists every subject area, including the reference articles
// that are planned for a later release (none at the moment). Markdown is rendered by a small allow-listed renderer that only ever creates DOM
// nodes with textContent: raw HTML in a page is shown as text, and only https/http and in-Wiki links become links.
// Opening, searching or copying from a page never runs an action or changes a file.
var WIKI_PAGE_ID = /^[a-z0-9]+(?:-[a-z0-9]+){0,7}$/;
var WIKI_INDEX_PAGE = "index";
var WIKI_DEFAULT_PAGE = "overview";
var WIKI_MAX_PAGE_CHARS = 64 * 1024;
var WIKI_MAX_LINES = 2000;
var wiki = { index: null, indexPromise: null, pages: Object.create(null), page: WIKI_DEFAULT_PAGE, anchor: null, query: "", seq: 0, searchTimer: null, navOpen: false, floating: false };

// M29: the Wiki is drawn in one place at a time: the Wiki tab, or the floating Wiki window over the editor
// (wiki-float.js). The same renderer, the same element ids; opening the tab moves the floating Wiki into it.
function wikiHost() {
  if (wiki.floating) return document.getElementById("wiki-float-body");
  return state.helpOpen ? document.getElementById("help-host") : null;
}
function wikiShown() { return !!wiki.floating || !!state.helpOpen; }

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

function wikiPresetLink(label, id) {
  if (!state.canEdit || typeof openPresets !== "function") return el("strong", { text: label });
  return el("button", { type: "button", class: "wiki-preset", "data-preset": id, title: t("wiki.usePreset", { name: label }), text: label, onclick: function () {
    guardUnsaved(function () { openPresets(null, { preset: id }); });
  } });
}

// An inline `/velocityconduit …` or `/vc …` command gets a copy button that copies it without the leading "/". The
// console takes it that way, and in game pressing / opens the chat with the slash already typed, so pasting works there too.
var WIKI_PLUGIN_COMMAND = /^\/(?:velocityconduit|vc)(?:\s|$)/;

function wikiInlineCode(text, parent) {
  var code = el("code", { text: text });
  if (/^H\d$/.test(parent.tagName) || !WIKI_PLUGIN_COMMAND.test(text)) return code;
  var bare = text.slice(1);
  var label = t("wiki.copyCommand", { command: bare });
  var button = el("button", { type: "button", class: "wiki-cmd-copy", title: label, "aria-label": label });
  button.appendChild(explorerActionIcon("copy"));
  button.addEventListener("click", function () {
    // Copies text only; nothing is executed.
    copyText(bare, t("wiki.copiedCommand", { command: bare }), t("wiki.copyFailed"));
  });
  return el("span", { class: "wiki-cmd" }, [code, button]);
}

// Inline Markdown: `code`, **bold**, *emphasis* and [label](target). Everything else is literal text.
function renderWikiInline(text, parent) {
  var pattern = /`([^`]+)`|\*\*([^*]+)\*\*|\*([^*\s][^*]*)\*|\[([^\]]+)\]\(([^)\s]+)\)/g;
  var last = 0;
  var source = String(text || "");
  var match;
  while ((match = pattern.exec(source)) !== null) {
    if (match.index > last) parent.appendChild(document.createTextNode(source.slice(last, match.index)));
    if (match[1] !== undefined) parent.appendChild(wikiInlineCode(match[1], parent));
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
  // M40e: "preset:lobby" opens that preset's questions. Who may not add one, and the public Wiki, sees its name.
  var preset = /^preset:([a-z0-9]+(?:-[a-z0-9]+){0,7})$/.exec(target);
  if (preset) return wikiPresetLink(label, preset[1]);
  // Anything else (javascript:, data:, relative file paths...) is shown as plain text, never as a link.
  return el("span", { class: "wiki-unlinked", text: label });
}

function wikiCodeBlock(lines) {
  var code = lines.join("\n");
  var copy = el("button", { type: "button", class: "link wiki-copy", text: t("wiki.copy"), "aria-label": t("wiki.copyAria") });
  copy.addEventListener("click", function () {
    // Copies text only; nothing is executed. copyText also works on plain http, where navigator.clipboard is missing.
    copyText(code, t("wiki.copied"), t("wiki.copyFailed"));
  });
  // A long line scrolls sideways (the floating Wiki is narrow): like a wide table, the block takes keyboard focus and is a
  // named region, so it can be scrolled without a mouse (axe: scrollable-region-focusable).
  return el("div", { class: "wiki-code" }, [copy, el("pre", { tabindex: "0", role: "region", "aria-label": t("wiki.codeRegion") }, [el("code", { text: code })])]);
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
      // "## 1. Sign in": a step. Its number is drawn beside it and is not part of its address, so links to it go on working.
      var step = level > 1 ? /^(\d{1,2})\.\s+(.+)$/.exec(title) : null;
      if (step) title = step[2];
      var slug = wikiSlug(title);
      if (used[slug]) { used[slug]++; slug += "-" + used[slug]; } else used[slug] = 1;
      var node = renderWikiInline(title, el("h" + (level + 1), { id: "wiki-h-" + slug, class: "wiki-heading", tabindex: "-1" }, step ? [el("span", { class: "wiki-step", text: step[1] }), " "] : null));
      if (level > 1) headings.push({ slug: slug, title: title, level: level, step: step ? step[1] : null });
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
        var item = [lines[i].replace(itemPattern, "")];
        i++;
        // an item may be wrapped: the indented lines under it that begin nothing of their own belong to it
        while (i < lines.length && /^\s+\S/.test(lines[i]) && !isBlockStart(lines[i])) { item.push(lines[i].trim()); i++; }
        list.appendChild(renderWikiInline(item.join(" "), el("li")));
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
   // M29: the tab takes over the floating Wiki, on the page it showed
   if (wiki.floating && typeof closeWikiFloat === "function") closeWikiFloat({ docking: true });
   if (state.backupsOpen) hideBackups();
   if (state.configsOpen) hideConfigs();
   if (state.aboutOpen) hideAbout();
   if (state.overviewOpen) hideOverview();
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
  var host = wikiHost();
  if (!host) return;
  var seq = ++wiki.seq;
  host.textContent = "";
  host.appendChild(el("p", { class: "muted", role: "status", text: t("wiki.loading") }));
  loadWikiIndex().then(function () {
    if (seq !== wiki.seq || !wikiShown() || wikiHost() !== host) return;
    renderWikiShell(host);
  }).catch(function (error) {
    if (seq !== wiki.seq || !wikiShown() || wikiHost() !== host) return;
    console.warn("The Wiki index could not be loaded.", error);
    host.textContent = "";
    host.appendChild(errorBox(t("wiki.indexUnavailable"), function () { wiki.index = null; renderWikiView(); }));
  });
}

function renderWikiShell(host) {
  host.textContent = "";
  // The page list (folded behind "Pages" on a phone and in the floating Wiki) starts folded every time the Wiki is drawn:
  // left open from before, it looked like a menu stuck open after a reload or reopening the window.
  wiki.navOpen = false;
  var layout = el("div", { class: "wiki" });
  var nav = el("aside", { class: "wiki-nav", "aria-label": t("wiki.navLabel") });
  var search = el("input", {
    id: "wiki-query", type: "search", autocomplete: "off", maxlength: String(SEARCH_MAX_LENGTH),
    placeholder: t("wiki.searchPlaceholder"), "aria-label": t("wiki.searchLabel"), "aria-controls": "wiki-article",
    "aria-keyshortcuts": "/", title: t("search.shortcut")
  });
  search.value = wiki.query;
  search.addEventListener("input", function () {
    wiki.query = search.value.trim();
    clearTimeout(wiki.searchTimer);
    wiki.searchTimer = setTimeout(renderWikiArticle, 150);
  });
  search.addEventListener("keydown", function (event) {
    if (event.key !== "Escape") return;
    event.preventDefault();
    if (search.value) { search.value = ""; wiki.query = ""; renderWikiArticle(); } else search.blur();
  });
  if (!wiki.floating) search.classList.add("has-hint");
  // The same search field as the list's and the Backups'. In the floating window / can also lead to the search of the page
  // behind it (main.js), so there the field only says what it looks for.
  nav.appendChild(el("div", { class: "wiki-search searchbar", role: "search" }, [
    el("div", { class: "search-field" }, [search, wiki.floating ? null : searchHint()])
  ]));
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
  if (nav && nav.classList.contains("open") !== wiki.navOpen) slideBox(nav, function () { nav.classList.toggle("open", wiki.navOpen); }, { keep: function () { return [nav.querySelector(".wiki-pages")]; } });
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
  if (wiki.floating) return;
  showWikiRow();
  drawWikiWire(true); // the line of the page goes to that row (shell-wire.js)
}

// An address or a link in a text may open a page whose row in the list is not in view: the list goes there, and only the list
function showWikiRow() {
  var pages = document.getElementById("wiki-pages"), open = pages && pages.querySelector(".active");
  if (!open || window.innerWidth <= 820) return;
  var view = pages.getBoundingClientRect(), row = open.getBoundingClientRect();
  if (row.top < view.top || row.bottom > view.bottom) pages.scrollTop += (row.top + row.bottom - view.top - view.bottom) / 2;
}

function openWikiPage(id, anchor) {
  setWikiNavOpen(false); // a page opened from a link in the article folds the page list too
  var page = sanitizeWikiPageId(id) || WIKI_DEFAULT_PAGE;
  wiki.page = page;
  wiki.anchor = anchor || null;
  wiki.query = "";
  var query = document.getElementById("wiki-query");
  if (query) query.value = "";
  saveWorkspace();
  if (wiki.floating && typeof saveWikiFloat === "function") saveWikiFloat();
  renderWikiArticle();
}

function wikiScrollToAnchor(article) {
  var target = wiki.anchor ? document.getElementById("wiki-h-" + wiki.anchor) : null;
  wiki.anchor = null;
  if (target) {
    target.focus({ preventScroll: true });
    if (target.scrollIntoView) target.scrollIntoView({ block: "start" });
  } else if (wiki.floating) {
    // the floating Wiki scrolls inside its own window: a new page starts at its top
    var floatBody = document.getElementById("wiki-float-body");
    if (floatBody) floatBody.scrollTop = 0;
  } else if (article && article.scrollIntoView && article.getBoundingClientRect && article.getBoundingClientRect().top < 0) {
    article.scrollIntoView({ block: "start" });
  }
}

// ---- M42c: On this page ----
// Beside the article where there is room, else one line above it that opens (style.css decides). A line runs along the
// headings and bends in for the smaller ones; the bright stretch of it marks the sections that are on the screen. It is drawn
// in pixels of the screen, like the line of the page (wire-sheet.js).
// entries: { slug, title, step: its number, inner: under the one before, group: only a name for those that follow }
function wikiOutline(article, entries) {
  var list = el("ol", { class: "wiki-outline-list" }), lit = null, asked = null, waiting = 0, size = null, drawn = 0;
  var now = el("span", { class: "wiki-outline-now" });
  var bar = el("button", { type: "button", class: "wiki-outline-bar", "aria-expanded": "false", "aria-controls": "wiki-outline-body", onclick: function () { open(!nav.classList.contains("open")); } }, [
    explorerActionIcon("outline"), el("span", { class: "wiki-outline-word", text: t("wiki.onThisPage") }), now, el("span", { class: "wiki-outline-chevron", "aria-hidden": "true" })
  ]);
  var body = el("div", { class: "wiki-outline-body", id: "wiki-outline-body" }, [list]);
  var rail = wireSheet(body), bright = wireSheet(body), spot = wireSheet(body); // all of the line, the bright stretch, and the ring at what is read
  var track = wirePart("path", { class: "wire-plain" }, rail.svg), glow = wirePart("path", {}, bright.svg), ring = wirePart("circle", { class: "wiki-outline-ring" }, spot.svg);
  bright.svg.classList.add("wiki-outline-lit");
  var nav = el("nav", { class: "wiki-outline", "aria-label": t("wiki.onThisPage"), "aria-live": "off" }, [bar, el("p", { class: "wiki-outline-title", "aria-hidden": "true" }, [explorerActionIcon("outline"), el("span", { text: t("wiki.onThisPage") })]), body]);
  var rows = [];
  entries.forEach(function (one) {
    if (one.group) { list.appendChild(el("li", { class: "wiki-outline-group", text: one.title })); return; }
    var link = el("a", { href: "#", class: "wiki-outline-link", onclick: function (event) {
      event.preventDefault();
      asked = one.slug; open(false);
      wiki.anchor = one.slug; saveWorkspace(); wikiScrollToAnchor(article);
      follow();
    } }, [one.step ? el("span", { class: "wiki-step", "aria-hidden": "true", text: one.step }) : null, el("span", { text: one.title })]);
    var row = el("li", { class: one.inner ? "is-inner" : "" }, [link]);
    list.appendChild(row); rows.push({ one: one, row: row, link: link, at: null });
  });
  function open(on) {
    if (nav.classList.contains("open") === on) return;
    nav.classList.toggle("open", on); bar.setAttribute("aria-expanded", String(on));
    if (on) { draw(); follow(); }
  }
  // The line, measured from the rows: a title may take two lines, and the font is the reader's.
  function draw() {
    var way = [], was = null;
    if (!list.offsetHeight) return;
    // within the list also after rounding: half a pixel more, and the outline would get a scroll bar with nothing to scroll
    var high = Math.floor(list.getBoundingClientRect().height * wirePx.scale) - 1;
    [rail, bright, spot].forEach(function (sheet) { placeWire(sheet, high); });
    Array.prototype.forEach.call(list.children, function (row) {
      var x = sideOf(row), box = wireBox(row), turn = Math.abs(x - was) / 2;
      if (was === null) way.push([x, box.top - rail.y]);
      else if (was !== x) way.push([was, box.top - rail.y - turn], [x, box.top - rail.y + turn]);
      if (!row.nextSibling) way.push([x, Math.min(high, box.bottom - rail.y)]);
      was = x;
    });
    track.setAttribute("d", wireWay(way)); glow.setAttribute("d", wireWay(way));
    ring.setAttribute("r", (wireRing(12) - wirePx.thick) / 2);
    drawn = wirePx.scale; lit = null;
  }
  function sideOf(row) { return wireOn(list.getBoundingClientRect().left * wirePx.scale - rail.x + 9 * wirePx.scale) + (row.classList.contains("is-inner") ? wireLen(8) : 0); }
  // What is on the screen: the section that reaches in from above, and each one that begins in view.
  function follow() {
    if (!nav.isConnected) { stop(); return; }
    fitWire();
    if (drawn !== wirePx.scale) draw();
    var view = article.closest(".wiki-float-body"), box = view ? view.getBoundingClientRect() : { top: 0, bottom: window.innerHeight };
    var top = box.top + (rows[0].at ? parseFloat(getComputedStyle(rows[0].at).scrollMarginTop) || 0 : 0) + 8, bottom = box.bottom - 48, first = 0, last = 0, there = -1;
    rows.forEach(function (row, at) {
      row.at = row.at || document.getElementById("wiki-h-" + row.one.slug);
      if (!row.at) return;
      var y = row.at.getBoundingClientRect().top;
      if (y <= top + 72) first = at; // the last lines of the one before do not count as reading it
      if (row.one.slug === asked && y >= box.top && y <= bottom) there = at;
      if (y <= bottom) last = at;
    });
    if (there >= 0) first = Math.min(first, there); else asked = null;
    last = Math.max(first, last);
    var chosen = there >= 0 ? there : first; // one pressed near the end of the page cannot come to the top, and is the one being read all the same
    var key = first + " " + last + " " + chosen;
    if (key === lit) return;
    lit = key;
    rows.forEach(function (row, at) {
      row.row.classList.toggle("is-seen", at >= first && at <= last);
      if (at === chosen) row.link.setAttribute("aria-current", "location"); else row.link.removeAttribute("aria-current");
    });
    now.textContent = rows[chosen].one.title;
    var from = rows[first].row, to = rows[last].row, one = rows[chosen].row;
    if (!list.offsetHeight) return;
    [rail, bright, spot].forEach(function (sheet) { placeWire(sheet, sheet.high); });
    // it begins at the ring, or where a section starts that is still seen above that, and ends with the last one; one alone has the ring
    var y = wireOn(one.getBoundingClientRect().top * wirePx.scale + 14 * wirePx.scale - rail.y), begin = first === chosen ? Math.floor(y) : wireBox(from).top - rail.y + wireLen(4), end = first === last ? begin : wireBox(to).bottom - rail.y - wireLen(4);
    bright.svg.style.clipPath = "inset(" + wireCss(begin) + " 0 " + wireCss(Math.max(0, bright.high - end)) + " 0)";
    ring.style.transform = "translate(" + sideOf(one) + "px, " + y + "px)";
    if (body.scrollHeight > body.clientHeight + 1) { // a long outline goes along; only it scrolls, not the page
      if (from.offsetTop < body.scrollTop + 24) body.scrollTop = from.offsetTop - 24;
      else if (to.offsetTop + to.offsetHeight > body.scrollTop + body.clientHeight - 24) body.scrollTop = Math.min(from.offsetTop - 24, to.offsetTop + to.offsetHeight - body.clientHeight + 24);
    }
  }
  function soon(event) {
    if (event && event.target === body) return;
    if (!waiting) waiting = requestAnimationFrame(function () { waiting = 0; follow(); });
  }
  function outside(event) { if (nav.classList.contains("open") && !nav.contains(event.target)) open(false); }
  function stop() {
    cancelAnimationFrame(waiting);
    document.removeEventListener("scroll", soon, true); document.removeEventListener("pointerdown", outside, true); window.removeEventListener("resize", soon);
    if (size) size.disconnect();
    if (wiki.outline && wiki.outline.nav === nav) wiki.outline = null;
  }
  nav.addEventListener("keydown", function (event) {
    if (event.key !== "Escape" || !nav.classList.contains("open")) return;
    event.preventDefault(); event.stopPropagation(); open(false); bar.focus();
  });
  document.addEventListener("scroll", soon, true); // also of the floating Wiki, which scrolls in its own window
  document.addEventListener("pointerdown", outside, true); window.addEventListener("resize", soon);
  if (typeof ResizeObserver === "function") { size = new ResizeObserver(function () { draw(); follow(); }); size.observe(list); }
  wiki.outline = { nav: nav, stop: stop };
  soon();
  return nav;
}

function renderWikiArticle() {
  var article = document.getElementById("wiki-article");
  if (!article || !wiki.index) return;
  var seq = ++wiki.seq;
  syncWikiNav();
  if (wiki.outline) wiki.outline.stop();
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
    if (rendered.headings.length > 2) article.appendChild(wikiOutline(article, rendered.headings.map(function (h) {
      return { slug: h.slug, title: h.title, step: h.step, inner: h.level > 2 };
    })));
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

// A link from an editor to one entry of a reference page; it opens the floating Wiki (M29) at that entry, beside what is
// being edited, and never leaves the page. Without the floating Wiki (the public Wiki site) it opens the Wiki itself.
function wikiReferenceLink(pageId, id) {
  // the title is the name where only the icon shows (a row of the event list)
  var link = withIcon(el("a", { href: "#", class: "wiki-ref-link", text: t("wiki.ref.learnMore"), "aria-label": t("wiki.ref.learnMoreAbout", { name: id }), title: t("wiki.ref.learnMoreAbout", { name: id }) }), "book");
  link.addEventListener("click", function (event) {
    event.preventDefault();
    event.stopPropagation();
    openWikiReference(pageId, id);
  });
  return link;
}

function openWikiReference(pageId, id) {
  if (typeof openWikiFloat === "function" && state.session && !state.helpOpen) {
    openWikiFloat(pageId, id ? wikiSlug(id) : null, "article");
    return;
  }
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
    var shared = refList(reference.commonActionFields);
    if (shared.length) {
      out.push({ id: "common-fields", title: t("wiki.ref.commonActionFields"), code: null, body: [el("p", { text: t("wiki.ref.commonActionLead") }), referenceFieldTable(shared)],
        text: words(t("wiki.ref.commonActionFields"), shared.map(function (f) { return f.key + " " + tx(f.help); }).join(" ")) });
    }
    refList(reference.actionTypes).forEach(function (type) {
      var where = refList(type.scopes).map(function (scope) { return refT("scope", scope); });
      out.push({ id: type.id, title: tx(type.label) || type.id, code: "type: " + type.id, body: [
        el("p", { text: tx(type.description) }),
        referenceNote(t("wiki.ref.usedIn", { where: where.join(", ") })),
        referenceFieldTable(type.fields),
        refList(type.common).length ? referenceNote(t("wiki.ref.alsoTakes", { fields: type.common.map(function (key) { return "'" + key + "'"; }).join(", ") })) : null,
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
  if (level === "for_others") return el("div", { class: "wiki-note", role: "note" }, [el("p", { text: t("wiki.ref.privileged.forOthers") })]);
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
    var items = referenceEntries(entry.kind, reference), order = [];
    items.forEach(function (item) { if (order.indexOf(item.group) < 0) order.push(item.group); });
    items = order.reduce(function (all, group) { return all.concat(items.filter(function (item) { return item.group === group; })); }, []); // each group once
    var body = el("div", { class: "wiki-body wiki-reference", lang: I18N.locale });
    body.appendChild(el("h2", { text: wikiPageTitle(entry) }));
    var lead = referenceLead(entry);
    if (lead) body.appendChild(lead);
    if (items.length > 2) {
      var above = null, entries = [];
      items.forEach(function (item) {
        if (item.group && item.group !== above) { above = item.group; entries.push({ title: item.group, slug: item.anchor, group: true }); }
        entries.push({ slug: item.anchor, title: item.title, inner: !!item.group });
      });
      article.appendChild(wikiOutline(article, entries));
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
