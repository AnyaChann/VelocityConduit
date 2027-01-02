"use strict";

// The backup browser and restore (M12c). The files hang from the line under the two kinds; the versions of one stand on the line of the
// page, and the one that is chosen opens where it stands: what differs, and the button that brings it back.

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
   state.backupsOpen = false;
   resetBackupSelection();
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
   if (state.overviewOpen) hideOverview();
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
   state.backupsFirst = false;
   state.backupsGroup = scope && scope.targetName
      ? { kind: state.backupsKind, targetName: scope.targetName, targetPath: scope.targetPath }
      : null;
   state.backupsGroupsPage = scope && scope.groupsPage > 0 ? scope.groupsPage : 1;
   state.backupsListPage = scope && scope.listPage > 0 ? scope.listPage : 1;
   resetBackupSelection();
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
var BACKUP_FILES = 200, BACKUP_VERSIONS = 20; // how many more are shown at a time

// Backups use the same master-detail layout as Commands/Triggers: files with retained snapshots on the left,
// the selected file's timeline, diff and restore controls on the right.
function renderBackups() {
   var host = document.getElementById("backups-host");
   if (!host || !state.backupsOpen) return;
   var before = host.querySelector(".list-head"), wire = before && before.wire;
   host.textContent = "";
   var columns = el("div", { class: "backups-columns" });
   var groupsList = el("ul", { class: "list backups-groups", id: "backups-groups", "aria-label": t("ui.renderBackups.filesBackups") });
   enableArrowNav(groupsList, ".backup-file");
   columns.appendChild(el("div", { class: "backups-pane" }, [backupsPaneHead(), groupsList, el("div", { class: "list-foot" }, [
      el("span", { id: "backups-count", class: "list-count", "aria-live": "polite" })
   ])]));
   columns.appendChild(el("article", { class: "detail backups-detail", id: "backups-body" }));
   host.appendChild(columns);
   if (wire) { // the line under the kinds is the one that was there, and runs on to the other
      var head = columns.querySelector(".list-head");
      head.wire = wire;
      head.appendChild(wire.svg);
   }
   drawKindsWire(!!wire);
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
   backupHandoff = null;
   stopBackupPoll();
}

function backupsEmptyState() {
   return el("div", { class: "backups-empty" }, [
      el("p", { id: "backups-empty-title", class: "state-title", text: t("ui.backupsEmptyState.pickFileSeeHistory") }),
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

// The same row as over the list of commands: which list on the left, the search on the right. How much it holds is under it.
function backupsPaneHead() {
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
             state.backupsFirst = false;
             state.backupsGroupsPage = 1;
             state.backupsListPage = 1;
             backupsRestoreId = null;
             resetBackupSelection();
             saveWorkspace();
             renderBackups();
          }
       }), pair[0] === "commands" ? "command" : "trigger"));
    });
    var search = el("input", {
       id: "backups-file-query", type: "search", maxlength: String(SEARCH_MAX_LENGTH),
       placeholder: t("ui.backupsListHeader.searchFileNames"), "aria-label": t("ui.backupsListHeader.searchBackupFileNames"),
       "aria-keyshortcuts": "/", autocomplete: "off", spellcheck: "false"
    });
    search.value = state.backupsQuery || "";
    search.addEventListener("input", function () {
       state.backupsQuery = search.value.trim();
       state.backupsGroupsPage = 1;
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
    var field = el("div", { class: "search-field" }, [search]);
    var glass = slidingSearch("backups-find", search, function () {
       search.value = "";
       search.dispatchEvent(new Event("input", { bubbles: true }));
    });
    var head = el("div", { class: "list-head" }, [
       el("div", { class: "list-tools" }, [segmented, glass.button]),
       el("div", { class: "list-search", role: "search" }, [field]),
       el("div", { class: "list-ends" })
    ]);
    if (window.ResizeObserver) new ResizeObserver(function () { placeSearch(head); }).observe(head);
    return head;
}

function requestBackupGroups(kind, page, size) {
    return api("/api/backups?kind=" + encodeURIComponent(kind) + "&page=" + page + "&pageSize=" + size);
}

// Every file, for the search: a thousand for one request
function loadAllBackupGroups(kind) {
    return requestBackupGroups(kind, 1, 1000).then(function (first) {
       var rest = [];
       for (var page = 2; page <= (Number(first.pages) || 1); page++) rest.push(requestBackupGroups(kind, page, 1000));
       return Promise.all(rest).then(function (more) {
          var seen = Object.create(null);
          return [first].concat(more).reduce(function (all, one) { return all.concat(one.groups || []); }, []).filter(function (group) {
             var key = String(group.targetName || "");
             if (!key || seen[key]) return false;
             return (seen[key] = true);
          });
       });
    });
}

// still: what is there stays until the answer is
function loadBackupGroups(preserveSearch, still) {
    var list = document.getElementById("backups-groups");
    if (!list) return;
    var seq = ++backupsGroupsSeq;
    var kind = state.backupsKind;
    var query = String(state.backupsQuery || "").trim().toLocaleLowerCase();

    if (!preserveSearch) delete state.backupsGroupsCache[kind];
    if (!still) {
       list.textContent = "";
       list.appendChild(el("li", { class: "offscreen", role: "status", text: t("ui.loadBackupGroups.loadingBackups") }));
       for (var i = 0; i < 4; i++) list.appendChild(el("li", { class: "skeleton backup-skeleton", "aria-hidden": "true" }));
    }

    function stillCurrent() {
       return seq === backupsGroupsSeq && state.backupsOpen && state.backupsKind === kind
          && query === String(state.backupsQuery || "").trim().toLocaleLowerCase();
    }
    function showMatches(groups) {
       if (!stillCurrent()) return;
       list.textContent = "";
       var matches = groups.filter(function (group) {
          return String(group.targetName || "").toLocaleLowerCase().indexOf(query) >= 0;
       });
       renderBackupGroups(list, { groups: matches.slice(0, state.backupsGroupsPage * BACKUP_FILES), total: matches.length }, { search: true, query: String(state.backupsQuery || "").trim() });
    }
    function showError(error) {
       if (seq !== backupsGroupsSeq) return;
       list.textContent = "";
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
    requestBackupGroups(kind, 1, state.backupsGroupsPage * BACKUP_FILES).then(function (payload) {
       if (seq !== backupsGroupsSeq || !state.backupsOpen || state.backupsKind !== kind) return;
       list.textContent = "";
       if (!state.backupsGroup && (payload.groups || []).length && window.innerWidth > 820) { // the newest one is open, so the page is never half empty
          chooseBackupGroup(payload.groups[0]);
          state.backupsFirst = true; // nobody chose it: it is no step to go back to (navigation.js)
          loadBackupHistory();
       }
       renderBackupGroups(list, payload);
       // With no file in the list there is none to choose: the heading beside it says so.
       var emptyTitle = document.getElementById("backups-empty-title");
       if (emptyTitle) emptyTitle.textContent = Number(payload.total) > 0 || (payload.groups || []).length ? t("ui.backupsEmptyState.pickFileSeeHistory") : t("ui.backupsEmptyState.nothingSavedYet");
    }).catch(showError);
}


// still: what is there stays until the answer is, and so does the version that is open
function loadBackupHistory(still) {
   var body = document.getElementById("backups-body");
   if (!body) return;
   var seq = ++state.backupsSeq;
   if (still !== true) body.textContent = "";
   if (!state.backupsGroup) { body.appendChild(backupsEmptyState()); drawPageLanes(); return; }
   if (still !== true) {
      body.appendChild(el("span", { class: "offscreen", role: "status", text: t("ui.loadBackupGroups.loadingBackups") }));
      for (var i = 0; i < 4; i++) body.appendChild(el("div", { class: "skeleton line-skeleton", "aria-hidden": "true" }));
   }
   api("/api/backups/" + encodeURIComponent(state.backupsGroup.kind) + "/" + encodeURIComponent(state.backupsGroup.targetName)
      + "?page=1&pageSize=" + state.backupsListPage * BACKUP_VERSIONS).then(function (payload) {
      if (seq !== state.backupsSeq || !state.backupsOpen) return;
      var opened = still === true && document.getElementById("backup-opened"), had = body.querySelectorAll(".backup-version").length;
      body.textContent = "";
      renderBackupList(body, payload, opened);
      if (still === true) {
         var next = body.querySelectorAll(".backup-version")[had];
         if (next) next.focus({ preventScroll: true });
         return;
      }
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
      drawPageLanes();
   });
}

function chooseBackupGroup(group) {
   state.backupsGroup = { kind: group.kind, targetName: group.targetName, targetPath: group.targetPath };
   state.backupsFirst = false;
   state.backupsListPage = 1;
   backupsRestoreId = null;
   resetBackupSelection();
}

function markBackupGroupSelection() {
   Array.prototype.forEach.call(document.querySelectorAll(".backup-file"), function (row) {
      var on = !!state.backupsGroup && row.dataset.targetName === state.backupsGroup.targetName;
      row.classList.toggle("target-selected", on);
      if (on) row.setAttribute("aria-current", "true"); else row.removeAttribute("aria-current");
   });
   drawBackupFiles(true);
}

// "180 more": of a list that is longer than what is shown
function backupsMore(words, onclick, extra) { return el("button", Object.assign({ type: "button", class: "ln-more", text: words, onclick: onclick }, extra || {})); }

function renderBackupGroups(list, payload, options) {
    options = options || {};
    var groups = payload.groups || [], total = Number(payload.total) || groups.length;
    var count = document.getElementById("backups-count");
    if (count) count.textContent = !groups.length ? "" : options.search ? tn("ui.backups.matchingFiles", total) : tn("ui.backups.filesWithVersions", total);
    if (!groups.length) {
       var emptyText = options.search
          ? t("ui.backups.noMatch", { query: clipQuery(options.query) })
          : t("ui.backups.none");
       list.appendChild(el("li", { class: "explorer-empty muted small backups-list-note", text: emptyText }));
       drawBackupFiles();
       return;
    }
    groups.forEach(function (group) {
       var selected = !!state.backupsGroup && state.backupsGroup.targetName === group.targetName, when = formatRelative(group.newest) || formatStamp(group.newest);
       var row = el("button", {
          type: "button",
          class: "explorer-toggle backup-file" + (selected ? " target-selected" : ""),
          dataset: { targetName: group.targetName },
          "aria-current": selected ? "true" : null,
          title: (group.targetExists ? t("ui.renderBackupGroups.showSavedVersions") : t("ui.renderBackupGroups.currentFileMissingRestoring")),
          onclick: function () {
             chooseBackupGroup(group);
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
             el("span", { class: "backup-file-sub" + (group.targetExists ? "" : " is-warn"), title: formatStamp(group.newest), text: group.targetExists ? when : t("ui.backups.gone", { when: when }) })
          ]),
          el("span", { class: "explorer-count", title: tn("ui.backups.savedVersions", Number(group.count) || 0), text: String(group.count) })
       ]);
       list.appendChild(el("li", { class: "backup-group" }, [knot("plain", "s"), row]));
    });
    if (groups.length < total) list.appendChild(el("li", { class: "backups-more" }, [backupsMore(tn("ui.backups.moreFiles", total - groups.length), function () {
       state.backupsGroupsPage++;
       saveWorkspace();
       loadBackupGroups(true, true);
    }, { id: "backups-more-files" })]));
    drawBackupFiles();
}

function backupItem(id) { return Array.prototype.filter.call(document.querySelectorAll(".backup-item"), function (one) { return one.dataset.backupId === id; })[0] || null; }

// opened: the part of a version that was open before the list was drawn again
function renderBackupList(host, payload, opened) {
   var backups = payload.backups || [], total = Number(payload.total) || backups.length, there = !!backups.length && !!backups[0].targetExists, day = null, stops = [];
   host.appendChild(el("div", { class: "backups-title" }, [
      el("h2", { class: "mono", text: payload.targetName }),
      el("p", { class: "ln-side" }, [
         state.backupsGroup && state.backupsGroup.targetPath ? el("span", { class: "mono", text: state.backupsGroup.targetPath }) : null,
         el("span", { text: tn("ui.backups.savedVersions", total) })
      ])
   ]));
   if (!backups.length) {
      host.appendChild(el("p", { class: "ln-side backups-none", text: t("ui.renderBackupList.noRetainedBackupsFile") }));
      drawPageLanes();
      return;
   }
   stops.push(laneStop(knot(there ? "end" : "warn", "l", knotIcon(there ? "tick" : "alert")), [el("div", { class: "backups-live-words" }, [
      el("strong", { text: there ? t("ui.renderBackupList.liveHead") : t("ui.renderBackupList.missing") }),
      el("p", { class: "ln-side", text: there ? t("ui.renderBackupList.activeYamlDiskNot") : t("ui.renderBackupList.noLiveYamlFile") })
   ])], null, { class: "backups-live" }));

   // One heading for each day, so a version only carries its time; it says more only when something is unusual.
   backups.forEach(function (backup) {
      var key = backupDayKey(backup.timestamp), stamp = formatStamp(backup.timestamp);
      if (key !== day) {
         day = key;
         stops.push(laneStop(knot("plain", "s"), [el("span", { class: "backup-day", text: formatDayLabel(backup.timestamp) })], null, { class: "backup-dayrow" }));
      }
      var row = el("button", {
         type: "button", class: "backup-version", "aria-expanded": "false",
         "aria-label": t("ui.backups.inspectFrom", { stamp: stamp })
            + (backup.restorable ? "" : t("ui.backups.restoreUnavailable"))
            + (backup.protectedSnapshot ? t("ui.backups.pinned") : ""),
         title: t("ui.renderBackupList.inspectVersionCompareCurrent", { stamp: stamp }),
         onclick: function () { if (state.backupsSelected === backup.id) closeBackup(); else selectBackup(backup); }
      }, [
         el("span", { class: "backup-when", text: formatClock(backup.timestamp) }),
         el("span", { class: "backup-rel", text: formatRelative(backup.timestamp) }),
         backup.restorable ? null : el("span", { class: "ln-note is-warn", text: t("ui.renderBackupList.restoreUnavailable") }),
         el("span", { class: "ln-fill" }),
         el("span", { class: "backup-ref mono", title: t("ui.renderBackupList.snapshotId"), text: String(backup.id || "").slice(0, 8) }),
         el("span", { class: "backup-size", text: formatBytes(backup.sizeBytes) })
      ]);
      var why = !backup.restorable && backup.unavailableReason;
      stops.push(laneStop(knot(backupKnot(backup)), [row, pinButton(backup, "backup-row-pin")],
         why ? [el("p", { class: "ln-side backup-why", text: diagText(backup.unavailableText, backup.unavailableReason) })] : null,
         { class: "backup-item" + (backup.protectedSnapshot ? " is-pinned" : ""), dataset: { backupId: backup.id, knot: backupKnot(backup), bare: backup.restorable ? "plain" : "warn" } }));
   });
   if (backups.length < total) stops.push(laneStop(knot("plain", "s"), [backupsMore(tn("ui.backups.olderVersions", total - backups.length), function () {
      state.backupsListPage++;
      saveWorkspace();
      loadBackupHistory(true);
   }, { id: "backups-older" })]));
   var list = lane("through", stops, { class: "backup-versions", role: "group", "aria-label": t("ui.renderBackupList.backupTimeline", { targetName: payload.targetName }) });
   enableArrowNav(list, ".backup-version");
   host.appendChild(list);

   var id = backupsRestoreId || state.backupsSelected, open = id && backups.filter(function (one) { return one.id === id; })[0], again = !backupsRestoreId;
   backupsRestoreId = null;
   if (!open) { if (id) { resetBackupSelection(); saveWorkspace(); } }
   else if (opened) { backupItem(id).appendChild(opened); markOpenBackup(); }
   else stillSlide(function () { selectBackup(open, again); });
   drawPageLanes();
}
function backupKnot(backup) { return backup.protectedSnapshot ? "pin" : backup.restorable ? "plain" : "warn"; }

// The line is lit from what is in use down to the version that is open
function markOpenBackup() {
   var goes = !!(state.backupsSelected && backupItem(state.backupsSelected));
   Array.prototype.forEach.call(document.querySelectorAll(".backup-versions > .ln-stop"), function (stop) {
      var ring = stop.querySelector(".ln-knot"), on = !!stop.dataset.backupId && stop.dataset.backupId === state.backupsSelected;
      if (goes) stop.setAttribute("data-goes", ""); else stop.removeAttribute("data-goes");
      if (on) goes = false;
      if (!stop.dataset.backupId) return;
      stop.classList.toggle("is-open", on);
      ring.setAttribute("data-kind", on ? "end" : stop.dataset.knot);
      stop.querySelector(".backup-version").setAttribute("aria-expanded", String(on));
   });
   drawPageLanes();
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

var backupHandoff = null; // the one-time code that is waited for, as the server gave it

function closeBackup(focus) {
   var opened = document.getElementById("backup-opened"), id = state.backupsSelected;
   if (!id) return;
   resetBackupSelection();
   markOpenBackup();
   if (opened) { opened.removeAttribute("id"); slideOut(opened); }
   if (focus) backupItem(id).querySelector(".backup-version").focus();
   saveWorkspace();
}

// again: the list was drawn anew, and the version that was open still is
function selectBackup(backup, again) {
   var item = backupItem(backup.id), old = document.getElementById("backup-opened");
   if (!item) return;
   if (old) { old.removeAttribute("id"); slideOut(old); }
   if (!again) resetBackupSelection();
   state.backupsSelected = backup.id;
   state.backupsFirst = false;
   var host = el("div", { id: "backup-preview-host" }, [el("p", { class: "ln-side", role: "status", text: t("ui.openBackupDialog.loadingPreview") })]);
   var opened = el("div", { id: "backup-opened", class: "backup-opened" }, [host, el("div", { id: "backup-preview-foot", class: "ln-buttons" })]);
   opened.addEventListener("keydown", function (event) { if (event.key === "Escape") { event.preventDefault(); event.stopPropagation(); closeBackup(true); } });
   item.appendChild(opened);
   slideIn(opened);
   markOpenBackup();
   saveWorkspace();
   function mine() { return state.backupsSelected === backup.id && state.backupsOpen && opened.isConnected; }
   function show(draw) { if (again) { draw(); drawPageLanes(); } else slideBox(opened, draw); }
   api("/api/backups/preview/" + encodeURIComponent(backup.id)).then(function (payload) {
      if (!mine()) return;
      state.backupsPreview = payload;
      show(function () { renderBackupPreview(payload); });
   }).catch(function (error) {
      if (!mine()) return;
      show(function () {
         host.textContent = "";
         host.appendChild(errorBox(str(error && error.message, t("ui.backups.previewFailed")), function () { selectBackup(backup); }));
      });
   });
}

function renderBackupPreview(preview) {
   var host = document.getElementById("backup-preview-host");
   var foot = document.getElementById("backup-preview-foot");
   if (!host || !foot) return;
   host.textContent = "";
   foot.textContent = "";
   var backup = preview.backup || {};
   var validation = preview.validation || {};

   applyPinState(backup.id, !!backup.protectedSnapshot);
   if (preview.privileged) host.appendChild(el("p", { class: "ln-side is-warn", text: t("ui.renderBackupPreview.snapshotContainsPrivilegedConsole") }));

   if (!backup.unavailableReason) { // why it cannot be restored stands under its row already
      var diffRows = preview.diff || [];
      var added = 0, removed = 0;
      diffRows.forEach(function (line) { if (line.op === "+") added++; else if (line.op === "-") removed++; });
      var changesHead = el("div", { class: "backup-changes-head" }, [el("h3", { text: t("ui.renderBackupPreview.changesCurrentSnapshot") })]);
      if (!preview.diffUnavailable && (added || removed)) changesHead.appendChild(diffStat(added, removed));
      if (validation.ok) changesHead.appendChild(el("span", { class: "ln-note", text: Number(validation.warnings) ? t("ui.backups.validatesWarnings", { count: validation.warnings }) : t("ui.backups.validates") }));
      host.appendChild(changesHead);
      if (preview.diffUnavailable) {
         host.appendChild(el("p", { class: "ln-side", text: t("ui.renderBackupPreview.filesTooLargeLine") }));
      } else if (!(preview.diff || []).length) {
         host.appendChild(el("p", { class: "ln-side", text: (backup.targetExists ? t("ui.renderBackupPreview.noTextualDifferenceFrom") : t("ui.renderBackupPreview.currentFileMissingSnapshot")) }));
      } else {
         var box = el("pre", { class: "diff mono" });
         (preview.diff || []).forEach(function (line) {
            var op = str(line.op, " ");
            var kind = op === "+" ? " diff-add" : (op === "-" ? " diff-del" : "");
            box.appendChild(el("span", { class: "diff-line" + kind, text: op + " " + str(line.text) }));
         });
         host.appendChild(box);
         if (preview.diffTruncated) host.appendChild(el("p", { class: "ln-side", text: t("ui.renderBackupPreview.diffTruncatedFirstChanged") }));
      }

      if (!validation.ok || (validation.feedback || []).length) {
         if (!validation.ok) host.appendChild(el("p", { class: "ln-side is-warn backup-refused", text: t("ui.renderBackupPreview.snapshotDoesNotValidate") }));
         host.appendChild(renderReviewProblems({ file: backup.targetPath }, validation));
      }
   }

   host.appendChild(el("details", { class: "backup-safety" }, [
      el("summary", { text: t("ui.renderBackupPreview.howRestoreProtected") }),
      el("p", { class: "ln-side", text: t("ui.renderBackupPreview.restoreWholeFileChange") })
   ]));
   host.appendChild(el("div", { class: "backup-restore-panel", id: "backup-restore-panel" }));

   var pinned = !!backup.protectedSnapshot;
   foot.appendChild(el("button", {
      type: "button", id: "backup-restore-btn", class: "primary btn-sm", text: t("ui.renderBackupPreview.restoreVersion"),
      disabled: !state.canEdit || !preview.wouldBeAccepted || !!state.backupsPendingCode,
      title: (!state.canEdit ? t("ui.renderBackupPreview.youDoNotHave") : (preview.wouldBeAccepted ? t("ui.backups.restoreThis") : t("ui.backups.wouldBeRefused"))),
      onclick: function () { guardUnsaved(function () { startBackupRestore(backup.id); }); }
   }));
   foot.appendChild(withIcon(el("button", {
      type: "button", class: "link page-tool is-danger", id: "backup-delete-btn", text: t("ui.renderBackupPreview.delete"),
      disabled: !state.canEdit || pinned,
      title: (pinned ? t("ui.renderBackupPreview.unpinVersionBeforeDeleting") : t("ui.renderBackupPreview.deleteSavedVersion")),
      onclick: function () { confirmDeleteBackup(backup); }
   }), "trash"));
   if (backupHandoff && state.backupsPendingCode) renderBackupConsoleHandoff(backupHandoff);
}

// Updates the pin of one version in place (its row, its ring, the delete guard) without a reload.
function applyPinState(id, pinned) {
   if (!id) return;
   Array.prototype.forEach.call(document.querySelectorAll(".pin-btn"), function (button) {
      if (button.dataset.backupId !== id) return;
      button.setAttribute("aria-pressed", String(pinned));
      button.setAttribute("aria-label", pinLabel(pinned));
      if (state.canEdit) button.title = pinLabel(pinned);
   });
   var item = backupItem(id);
   if (item) {
      item.classList.toggle("is-pinned", pinned);
      item.dataset.knot = pinned ? "pin" : item.dataset.bare;
      markOpenBackup();
   }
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
            resetBackupSelection();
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
   backupHandoff = body;
   var panel = document.getElementById("backup-restore-panel");
   if (!panel) return;
   panel.textContent = "";
   var command = str(body.command, "/velocityconduit weditor restore " + str(body.code, "") + " confirm");
   panel.appendChild(el("h3", { text: t("ui.renderBackupConsoleHandoff.confirmProxyConsole") }));
   panel.appendChild(el("p", { class: "muted", text: serverMessage(body, t("ui.backups.confirmInConsole")) }));
   panel.appendChild(consoleCommandBox(command));
   panel.appendChild(el("div", { class: "console-wait", role: "status" }, [
      el("span", { class: "console-wait-dot", "aria-hidden": "true" }),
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
                  state.consoleWaits[draftKindKey(state.kind)] = null;
                  hideReview();
                  renderDraftPanel();
               }
            }
            refreshDetail();
         }
         loadList();
         if (body.restored) {
            // The version on disk has changed, so the open preview is stale; close it and show the refreshed history.
            resetBackupSelection();
         } else {
            setBackupRestoreWaiting(false);
            var failedPanel = document.getElementById("backup-restore-panel");
            if (failedPanel) {
               failedPanel.textContent = "";
               failedPanel.appendChild(el("p", { class: "muted", text: t("ui.pollBackupRestore.restoreDidNotComplete", { message: message }) }));
            }
            return;
         }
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
