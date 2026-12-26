"use strict";

// The Explorer: icons, folding, its width and resizer, the tree, the breadcrumb and selection.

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
    file: ["M14 3H6a1 1 0 0 0-1 1v16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V8z", "M14 3v5h5"],
    fileAdd: ["M14 3H6a1 1 0 0 0-1 1v16a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V8z", "M14 3v5h5", "M12 11v6", "M9 14h6"],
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
    info: ["M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18Z", "M12 16v-5", "M12 8h.01"],
    signOut: ["M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4", "M16 17l5-5-5-5", "M21 12H9"],
    // M23: icons for action buttons that had only text
    refresh: ["M21 12a9 9 0 1 1-2.64-6.36L21 8", "M21 3v5h-5"],
    play: ["M7 4.5v15l12-7.5z"],
    check: ["M20 6 9 17l-5-5"],
    book: ["M4 19.5A2.5 2.5 0 0 1 6.5 17H20", "M6.5 2H20v20H6.5A2.5 2.5 0 0 1 4 19.5v-15A2.5 2.5 0 0 1 6.5 2z"],
    // the top bar's Back button
    back: ["M19 12H5", "M12 19l-7-7 7-7"],
    // the event picker's bar for events the choice locks
    lock: ["M5 11h14v10H5z", "M8 11V7a4 4 0 0 1 8 0v4"],
    // M29: the floating Wiki's window controls
    move: ["M12 3v18", "M3 12h18", "M9 6l3-3 3 3", "M9 18l3 3 3-3", "M6 9l-3 3 3 3", "M18 9l3 3-3 3"],
    minimize: ["M5 12h14"],
    // M38b: a bookmark, as the box already means Backups
    preset: ["M6 3h12v18l-6-4.5L6 21z"],
    maximize: ["M4 4h16v16H4z", "M4 9h16"],
    // M40d: the switches between two views of one thing: a form's fields, text as a player sees it, and code
    form: ["M4 4h16v6H4z", "M4 14h16v6H4z"],
    eye: ["M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12Z", "M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6Z"],
    code: ["M8 6l-6 6 6 6", "M16 6l6 6-6 6"],
    // M36: the menu behind a definition's "more" button (three dots)
    more: ["M5 11a1 1 0 1 0 0 2 1 1 0 0 0 0-2Z", "M12 11a1 1 0 1 0 0 2 1 1 0 0 0 0-2Z", "M19 11a1 1 0 1 0 0 2 1 1 0 0 0 0-2Z"]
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
    if (dialogIsOpen() || !window.matchMedia || !window.matchMedia("(min-width: 821px)").matches) return;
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
  placePresetAdd();
  if (signature !== null && signature === lastListSignature && list.querySelector(".explorer-header")) return;
  lastListSignature = signature;
  if (openFloatingMenu) openFloatingMenu(); // the row its button is in is about to be replaced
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
    // Without a file there is no row, and no header with its "+", to start from: the way to the first file is here.
    var canStart = state.canEdit && !state.helpOpen;
    list.appendChild(el("li", { class: "explorer-empty" }, [state.query
      ? emptyBox(t("ui.renderList.noMatch", { query: clipQuery(state.query) }), t("ui.list.tryShorter"), clearSearch, t("ui.list.clearSearch"))
      : emptyBox(state.kind === "triggers" ? t("ui.renderList.noTriggersYet") : t("ui.renderList.noCommandsYet"),
        canStart ? t("ui.list.firstFile") : null, canStart ? openCreateFileDialog : null, t("ui.openCreateFileDialog.createYamlFile"))]));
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
    addFileButton = explorerActionButton("fileAdd", t("ui.renderList.addYamlFile", { path: state.kind }), openCreateFileDialog, false);
    addFileButton.classList.add("explorer-header-add");
  }
  list.appendChild(el("li", { class: "explorer-header" }, [
    el("span", { class: "explorer-heading", id: "explorer-breadcrumb" }),
    el("div", { class: "explorer-header-actions" }, [
      foldToggle,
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

  var fileMenus = 0;
  function appendFile(file, parent) {
    var key = state.kind + ":file:" + file.path;
    var collapsed = !!state.collapsedFiles[key];
    // The API supplies definitions in their source YAML order; retain it in the Explorer.
    var items = file.items.slice();
    // Every file is a file row with its definitions under it, whether it holds one or many. (A file with one definition
    // used to be merged into a single row; that row sat beside the other files' rows and looked like it belonged to the
    // group above it, and the file's own row, with its origin, rename and delete, was gone.)
    var meta = file.meta || {};
    var toggle = el("button", {
      type: "button",
      class: "explorer-toggle explorer-file-toggle" + (isMarkedTargetFile(file.name, collapsed) ? " target-selected" : ""),
      dataset: { file: file.name },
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
    var origin = originWords(meta.origin);
    rowChildren.push(el("span", { class: "explorer-file-origin origin-" + origin.id, text: origin.brief, title: origin.full }));
    // M36e: adding a definition keeps its own button; the file's other actions share one menu. Five icons over the row
    // hid the file's count and source, and on a touch screen a red bin stood on every row.
    var fileActions = [];
    var canUseFile = !!state.session && !state.helpOpen;
    var canChangeFile = state.canEdit && !state.helpOpen;
    if (canChangeFile) {
      fileActions.push(explorerActionButton(
        "plus",
        t(state.kind === "triggers" ? "ui.list.addTriggerTo" : "ui.list.addCommandTo", { file: file.name }),
        function () {
          state.targetFileName = file.name;
          openAddDialog();
        },
        false
      ));
    }
    if (canUseFile || canChangeFile) {
      var fileMeta = file.meta || { name: file.name, path: file.path, origin: "unknown" };
      fileActions.push(actionMenu("file-menu-" + (++fileMenus), t("ui.detail.menu", { name: file.name }), [
        canChangeFile ? { icon: "pencil", label: t("ui.definitionOps.rename"), onSelect: function () { openRenameFileDialog(fileMeta); } } : null,
        canUseFile ? { icon: "download", label: t("ui.export.button"), onSelect: function () { openExportDialog({ scope: "file", kind: state.kind === "triggers" ? "trigger" : "command", file: file.name }); } } : null,
        canChangeFile && items.length ? { icon: "preset", label: t("ui.presets.saveAs"), onSelect: function () { openSavePreset(state.kind, { file: file.name, path: file.path }); } } : null,
        canUseFile ? { icon: "archive", label: t("nav.backups"), onSelect: function () { openBackups({ kind: state.kind, targetName: file.name, targetPath: file.path }); } } : null,
        canChangeFile ? { icon: "trash", label: t("ui.definitionOps.delete"), danger: true, onSelect: function () { confirmDeleteFile(fileMeta); } } : null
      ], true));
    }
    if (fileActions.length) rowChildren.push(el("div", { class: "explorer-file-actions" }, fileActions));
    var fileRow = el("div", { class: "explorer-file-row" }, rowChildren);
    var li = el("li", { class: "explorer-file" }, [fileRow]);
    parent.appendChild(li);
    if (collapsed) return;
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
  var item = openDefinitionItem();
  var filePath = item && typeof item.file === "string" ? item.file : (!state.selected && state.targetFileName ? state.targetFileName : null);
  var fileName = null;
  if (filePath) {
    var parts = filePath.replace(/\\/g, "/").split("/").filter(function (part) { return !!part && part !== "."; });
    fileName = parts.pop();
    if (parts[0] === state.kind) parts.shift();
    parts.forEach(function (part) { segments.push(part); });
    if (fileName) segments.push(fileName);
  }
  // M36: the definition is always named, also when its file has the same name ("test.yml / test"): leaving it out
  // made the header read as if the file itself were open
  if (state.selected) segments.push(state.selected);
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

// The open definition as the list knows it, or the draft when it is new and not in the list yet.
function openDefinitionItem() {
  if (!state.selected) return null;
  var item = state.items.filter(function (candidate) { return candidate.name === state.selected; })[0];
  return item || (state.draft && state.draft.name === state.selected ? state.draft : null);
}

// The file that new definitions go into is marked in the tree, except when the open definition shows right under it:
// that row already says where you are, and two marked rows read as two things being open.
function isMarkedTargetFile(fileName, collapsed) {
  if (!fileName || state.targetFileName !== fileName) return false;
  var item = openDefinitionItem();
  var openFile = item && typeof item.file === "string" ? item.file.replace(/\\/g, "/").split("/").pop() : null;
  return collapsed || openFile !== fileName;
}

function definitionKey(kind, name) { return kind + ":" + name; }

// Where a YAML file came from: brief for the file's row, in full for its tooltip and for the open definition.
function originWords(origin) {
  if (origin === "editor") return { id: "editor", brief: t("ui.list.origin.editor"), full: t("ui.detail.origin.editor") };
  if (origin === "default") return { id: "default", brief: t("ui.list.origin.default"), full: t("ui.detail.origin.default") };
  if (origin === "manual") return { id: "manual", brief: t("ui.list.origin.manual"), full: t("ui.detail.origin.manual") };
  return { id: "unknown", brief: t("ui.list.origin.unknown"), full: t("ui.detail.origin.unknown") };
}

// M36e: the pane says what a definition is in a word or two (typeShortName, core.js).
// The words in the pane are the page's own, and the server searches the ids: the ids behind the words that match go
// with the search, so "first join" finds what "first_join" finds, in every language and with or without its accents.
function typeIdsMatching(query) {
  var needle = wikiFold(query).trim(), prefix = "ui.typeName.";
  if (!needle) return [];
  return Object.keys(I18N.bundles[DEFAULT_LOCALE] || {}).filter(function (key) {
    return key.indexOf(prefix) === 0 && wikiFold(typeShortName(key.slice(prefix.length))).indexOf(needle) >= 0;
  }).map(function (key) { return key.slice(prefix.length); });
}

function typeTag(item) {
  if (item.draftOnly) return el("span", { class: "row-type-tag", text: t("ui.listItem.newType") });
  var ids = typeIds(item.type);
  if (!ids.length) return el("span", { class: "row-type-tag", text: t("ui.listItem.noType") });
  return el("span", {
    class: "row-type-tag",
    title: t(state.kind === "triggers" ? "ui.listItem.startsOn" : "ui.listItem.commandType", { list: typeFullNames(ids, state.kind) })
  }, [
    el("span", { class: "row-type-word", text: typeShortName(ids[0]) }),
    ids.length > 1 ? el("span", { class: "row-type-more", text: "+" + (ids.length - 1) }) : null
  ]);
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
    typeTag(item),
    el("span", {
      class: "badge row-state-tag " + (enabled ? "ok" : "off") + (hasOverride || item.draftOnly ? " warn" : ""),
      text: enabledText,
      title: (item.draftOnly ? t("ui.listItem.unappliedDraft") : (hasOverride ? t("ui.listItem.enabledStateChangedDraft") : (enabled ? t("ui.listItem.enabled") : t("ui.listItem.disabled"))))
    })
  ]);
  if (state.selected === item.name) button.setAttribute("aria-current", "true");
  // M38b: over the type, while the pointer is on the row. The keyboard and touch have the same action in the menu of the
  // open definition, so the list keeps one Tab stop for each row.
  var keep = state.canEdit && !state.helpOpen && !item.draftOnly ? el("button", {
    type: "button", class: "link icon-btn row-preset", tabindex: "-1", title: t("ui.presets.saveAs"), "aria-label": t("ui.presets.saveAsName", { name: item.name }),
    onclick: function () { openSavePreset(state.kind, { name: item.name }); }
  }, [explorerActionIcon("preset")]) : null;
  return el("li", { class: "explorer-definition" }, [button, keep]);
}

function markSelected() {
  Array.prototype.forEach.call(document.querySelectorAll("#list .row"), function (row) {
    var on = row.dataset.name === state.selected;
    row.classList.toggle("selected", on);
    if (on) row.setAttribute("aria-current", "true"); else row.removeAttribute("aria-current");
  });
  // the marked file follows the open definition: without a rebuild of the tree it stayed on the previous file
  Array.prototype.forEach.call(document.querySelectorAll("#list .explorer-file-toggle"), function (toggle) {
    toggle.classList.toggle("target-selected", isMarkedTargetFile(toggle.dataset.file, toggle.getAttribute("aria-expanded") === "false"));
  });
  updateExplorerBreadcrumb();
  syncDetailScreen();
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
function revealSelectedInList() { if (state.selected) revealInList(state.selected); }
// Returns the row, or null when the list does not have it.
function revealInList(name) {
  var item = null;
  for (var i = 0; i < state.items.length; i++) {
    if (state.items[i].name === name) { item = state.items[i]; break; }
  }
  if (!item && state.draft && state.draft.name === name && state.draft.file) {
    var expectedKind = state.kind === "triggers" ? "trigger" : "command";
    if (state.draft.kind === expectedKind) item = { name: state.draft.name, file: state.draft.file };
  }
  if (!item) return null;
  var changed = false;
  explorerKeysFor(item).forEach(function (key) {
    if (state.collapsedFiles[key]) { state.collapsedFiles[key] = false; changed = true; }
  });
  if (changed) renderList(state.listBody);
  var list = document.getElementById("list");
  var row = Array.prototype.filter.call(list.querySelectorAll(".row"), function (one) { return one.dataset.name === name; })[0];
  if (!row) return null;
  var header = list.querySelector(".explorer-header");
  var headerHeight = header ? header.offsetHeight : 0;
  var listRect = list.getBoundingClientRect();
  var rowRect = row.getBoundingClientRect();
  if (rowRect.top < listRect.top + headerHeight) list.scrollTop -= (listRect.top + headerHeight - rowRect.top) + 8;
  else if (rowRect.bottom > listRect.bottom) list.scrollTop += (rowRect.bottom - listRect.bottom) + 8;
  return row;
}

// M40a: what was just made, with the page's own short ring around its row.
function flashInList(name) {
  var row = revealInList(name);
  if (row) flash(row);
  return row;
}
