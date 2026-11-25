"use strict";

// The backup browser and restore (M12c).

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
   if (state.aboutOpen) hideAbout();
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

// A language switch: the same file and page, drawn again in the new language (GETs only, the selection is kept).
function relabelBackups() {
   if (!state.backupsOpen) return;
   renderBackups();
   backupsEnterNext = false;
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
       segmented.appendChild(withIcon(el("button", {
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
       }), pair[0] === "commands" ? "command" : "trigger"));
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
      withIcon(el("button", { type: "button", class: "primary", text: t("ui.renderBackupConsoleHandoff.copy"), onclick: function () { copyText(command); } }), "copy"),
      copyWithoutSlashButton(command)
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
