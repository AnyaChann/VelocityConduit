"use strict";

// Export and import of definitions (M15a, M15b).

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

// A file for the person to keep. It is fetched first: a link to the server itself would not go through the relay.
function saveBlob(blob, filename) {
  var url = URL.createObjectURL(blob);
  var link = el("a", { href: url, download: filename, class: "offscreen" });
  document.body.appendChild(link);
  link.click();
  document.body.removeChild(link);
  setTimeout(function () { URL.revokeObjectURL(url); }, 4000);
}

function downloadExport(params) {
  return fetchExport(params).then(function (result) {
    saveBlob(result.blob, result.filename);
    toast(t("ui.export.downloaded", { file: result.filename }), "success");
  }).catch(function (error) { if (error && error.status === 401) fail(error); else toast(t("ui.export.failed", { message: str(error && error.message) }), "error"); });
}

function copyExport(params) {
  return fetchExport(params).then(function (result) { return result.blob.text(); }).then(function (text) { copyText(text); })
    .catch(function (error) { if (error && error.status === 401) fail(error); else toast(t("ui.export.failed", { message: str(error && error.message) }), "error"); });
}

// The file an export makes: its name, what is in it, and for one YAML file a button that copies the text instead. The
// size is the server's for the whole plan, so it is left out once a trigger has been unticked.
function exportFileCard(plan, count, whole, copy) {
  return el("div", { class: "export-file" }, [
    el("span", { class: "export-file-icon", "aria-hidden": "true" }, [explorerActionIcon(/\.zip$/i.test(plan.filename) ? "archive" : "file")]),
    el("div", { class: "export-file-text" }, [
      el("span", { class: "export-line", text: plan.filename }),
      el("span", { class: "muted small", text: (whole ? formatBytes(plan.size) + " · " : "") + tn("ui.export.definitions", count) })
    ]),
    copy
  ]);
}

// One dialog for every scope: it asks the server for a plan, shows it, and downloads (or copies) on request. A chain also
// lets the person untick triggers and choose the direction; the plan is asked again after each change of direction.
function openExportDialog(base) {
  var chain = base.scope === "chain";
  var params = Object.assign({}, base);
  var unticked = Object.create(null);
  var plan = null;
  var seq = 0;
  var copy = base.scope === "all" ? null : withIcon(el("button", {
    type: "button", id: "export-copy", class: "link btn-sm", text: t("ui.export.copy"), onclick: function () { copyExport(downloadParams()); }
  }), "copy");
  var summary = el("div", { class: "export-summary" });
  var region = el("div", { class: "export-plan", "aria-live": "polite" });
  var content = el("div", { class: "export-dialog" }, [chain ? directionField() : null, region]);

  function kept() { return plan.members.filter(function (member) { return !unticked[member.name]; }); }

  function downloadParams() {
    var out = Object.assign({}, params);
    if (chain && plan && kept().length !== plan.members.length) out.include = kept().map(function (member) { return member.name; }).join(",");
    return out;
  }

  // Which way the chain is followed. The choice stays where it is while the plan for another one is fetched.
  function directionField() {
    var select = el("select", { id: "export-direction" });
    ["down", "up", "both"].forEach(function (value) { select.appendChild(el("option", { value: value, text: t(EXPORT_DIRECTION_KEYS[value]) })); });
    select.value = params.direction || "down";
    select.addEventListener("change", function () { params.direction = select.value; unticked = Object.create(null); load(); });
    return el("div", { class: "dialog-field" }, [el("label", { for: "export-direction", text: t("ui.export.directionLabel") }), select]);
  }

  function memberRow(member, index) {
    var box = el("input", { type: "checkbox", id: "export-member-" + index, checked: true, disabled: index === 0 });
    box.addEventListener("change", function () {
      if (box.checked) delete unticked[member.name]; else unticked[member.name] = true;
      drawSummary();
    });
    return el("li", null, [box, el("label", { for: "export-member-" + index, text: member.name }),
      member.privileged ? el("span", { class: "badge warn", title: t("ui.privileged.hint"), text: t("ui.privileged.badge") }) : null]);
  }

  function drawSummary() {
    var members = chain ? kept() : plan.members;
    var whole = members.length === plan.members.length;
    var privileged = chain ? members.filter(function (member) { return member.privileged; }).length : plan.privileged;
    summary.textContent = "";
    summary.appendChild(exportFileCard(plan, chain ? members.length : plan.definitions, whole, copy));
    if (privileged > 0) summary.appendChild(el("p", { class: "export-warn", text: tn("ui.export.privileged", privileged) }));
    if (plan.draftOpen) summary.appendChild(el("p", { class: "export-warn", text: t("ui.export.draftOpen") }));
    if (plan.commentsKept === false) summary.appendChild(el("p", { class: "export-warn", text: t("ui.export.commentsDropped") }));
    if (!chain && (plan.dangling || []).length) summary.appendChild(el("p", { class: "export-warn", text: t("ui.export.dangling", { list: plan.dangling.join(", ") }) }));
    (plan.notes || []).forEach(function (note) { summary.appendChild(el("p", { class: "muted small", text: diagText(note.text, note.message) })); });
    if (!whole) summary.appendChild(el("p", { class: "muted small", text: t("ui.export.untickedHint") }));
  }

  function draw() {
    region.textContent = "";
    if (chain) region.appendChild(el("ul", { class: "export-members", "aria-label": t("ui.export.members") }, plan.members.map(memberRow)));
    drawSummary();
    region.appendChild(summary);
  }

  // There is something to download once a plan is there.
  function setReady(ready) {
    var download = document.querySelector("#confirm-overlay-host .confirm-dialog .primary");
    if (download) download.disabled = !ready;
    region.classList.toggle("is-loading", !ready && !!plan);
  }

  function load() {
    var mine = ++seq;
    setReady(false);
    if (!plan) {
      region.textContent = "";
      region.appendChild(el("p", { class: "muted", text: t("ui.export.preparing") }));
    }
    api("/api/export/plan?" + exportQuery(params)).then(function (next) {
      if (mine !== seq) return;
      plan = next;
      draw();
      setReady(true);
    }).catch(function (error) {
      if (mine !== seq) return;
      plan = null;
      setReady(false);
      if (error && error.status === 401) { fail(error); return; }
      region.textContent = "";
      region.appendChild(el("p", { class: "export-warn", role: "alert", text: t("ui.export.failed", { message: str(error && error.message) }) }));
    });
  }

  var shown = showConfirmDialog({
    title: t(EXPORT_TITLE_KEYS[base.scope], { name: base.name || base.file || "" }),
    confirmLabel: t("ui.export.download"),
    cancelLabel: t("ui.export.close"),
    content: content,
    onResume: function () { if (!plan) load(); },
    onConfirm: function () { downloadExport(downloadParams()); }
  });
  if (shown) load();
}

// ---- M15b: import ------------------------------------------------------------------------------------
// A plan is built on the server from an upload and shown here; nothing is written until it has been reviewed and applied.
// The page keeps only the plan id and the review token, so a reload can show the plan again.
var IMPORT_STATUS_KEYS = { "new": "ui.import.status.new", identical: "ui.import.status.identical", conflict: "ui.import.status.conflict", invalid: "ui.import.status.invalid", reserved: "ui.import.status.reserved", badname: "ui.import.status.badname", blocked: "ui.import.status.blocked" };
var IMPORT_ACTION_KEYS = { skip: "ui.import.action.skip", "import": "ui.import.action.import", replace: "ui.import.action.replace", rename: "ui.import.action.rename" };
var IMPORT_ALLOWED = { "new": ["import", "skip", "rename"], conflict: ["skip", "replace", "rename"], reserved: ["skip", "rename"], badname: ["skip", "rename"] };
var IMPORT_COUNT_KEYS = { imported: "ui.import.count.imported", replaced: "ui.import.count.replaced", skipped: "ui.import.count.skipped", privileged: "ui.import.count.privileged" };

function uploadImport(content, name, type) {
  var bytes = typeof content === "string" ? new TextEncoder().encode(content) : new Uint8Array(content);
  return rawApi("/api/import/plan?name=" + encodeURIComponent(name || "upload"), { method: "POST", bytes: bytes, type: type });
}

// "1 to import · 2 skipped": what there is none of is left out.
function importTotals(counts) {
  var parts = Object.keys(IMPORT_COUNT_KEYS).filter(function (key) { return counts[key] > 0; }).map(function (key) { return t(IMPORT_COUNT_KEYS[key], { count: counts[key] }); });
  if (counts.warnings > 0) parts.push(tn("ui.import.count.warning", counts.warnings));
  return el("p", { class: "import-totals", text: parts.join(" · ") });
}

// The files an import writes or has written: a new one or a changed one, and how many definitions go into it.
function importFiles(files) {
  return el("ul", { class: "import-files" }, files.map(function (file) {
    return el("li", null, [
      el("span", { class: "import-file-icon", "aria-hidden": "true" }, [explorerActionIcon(file.created ? "plus" : "pencil")]),
      el("span", { class: "import-file-text" }, [
        el("span", { class: "import-file-path mono", text: file.path }),
        el("span", { text: t(file.created ? "ui.import.newFile" : "ui.import.changedFile") + (file.definitions ? " · " + tn("ui.export.definitions", file.definitions) : "") })
      ])
    ]);
  }));
}

// What an item of the upload is: its type or events in words, then its command, or how many actions it has.
function importItemWords(item) {
  var ids = typeIds(item.type), trigger = item.kind === "trigger";
  return el("p", { class: "muted small import-summary" }, [
    el("span", {
      title: ids.length ? t(trigger ? "ui.listItem.startsOn" : "ui.listItem.commandType", { list: typeFullNames(ids, trigger ? "triggers" : "commands") }) : null,
      text: ids.length ? typeNames(ids) : t("ui.listItem.noType")
    }),
    item.command || item.actions ? " · " : null,
    item.command ? el("span", { class: "mono", text: item.command }) : item.actions ? tn("ui.count.action", item.actions) : null
  ]);
}

function openImportDialog() {
  if (document.getElementById("import-overlay-host")) return;
  var previousFocus = document.activeElement;
  var plan = null;
  var token = null;
  var codeTimer = null;
  var choosing = null; // a choice on its way to the server: Review waits for its answer
  var diffs = Object.create(null); // the differences the person has opened, by item
  var drawnItems = Object.create(null); // what is on screen of each item: one that did not change is not drawn again
  // The body scrolls and is drawn again at every step and choice. The buttons stay below it, so they are always in view
  // and the click that ends a change (a new name, then Review) is not lost with a button that was just replaced.
  var body = el("div", { class: "import-body" });
  var foot = el("div", { class: "apply-actions" });
  var title = el("h2", { id: "import-title", text: t("ui.import.title") });
  var dialog = el("div", { class: "confirm-dialog import-dialog", role: "dialog", "aria-modal": "true", "aria-labelledby": "import-title" }, [title, body, foot]);
  var overlay = el("div", { id: "import-overlay-host", class: "confirm-overlay" }, [dialog]);
  var review = el("button", { type: "button", class: "primary", id: "import-review", text: t("ui.import.review"), onclick: askReview });
  var discard = el("button", { type: "button", class: "link", id: "import-discard", text: t("ui.import.discard"), onclick: function () {
    api("/api/import/cancel", { method: "POST", body: {} }).then(drawChoose, fail);
  } });

  function stopWaiting() {
    if (codeTimer !== null) { clearInterval(codeTimer); codeTimer = null; }
  }
  function close() {
    stopWaiting();
    document.removeEventListener("keydown", onKey);
    dropDialog(overlay);
    if (previousFocus && document.body.contains(previousFocus) && previousFocus.focus) previousFocus.focus();
  }
  function onKey(event) {
    if (!dialogHasKeys(overlay)) return;
    if (event.key === "Escape") { event.preventDefault(); close(); return; }
    keepTabInside(dialog, event);
  }
  overlay.addEventListener("click", function (event) { if (event.target === overlay) close(); });
  dialog.addEventListener("click", function (event) { event.stopPropagation(); });
  document.addEventListener("keydown", onKey);

  function closeButton() { return el("button", { type: "button", class: "link", text: t("ui.export.close"), onclick: close }); }
  function setFoot(buttons) {
    foot.textContent = "";
    buttons.forEach(function (button) { foot.appendChild(button); });
  }

  function fail(error) {
    if (error && error.status === 401) { window.fail(error); return; }
    var box = body.querySelector(".import-error");
    if (!box) { box = el("p", { class: "export-warn import-error", role: "alert" }); body.insertBefore(box, body.firstChild); }
    box.textContent = str(error && error.message, t("ui.error.unexpected"));
    body.scrollTop = 0;
  }

  // The page draws its own drop-down over a <select>: the focus belongs on the one the person sees.
  function focusOn(id) {
    var node = id ? document.getElementById(id + "-control") || document.getElementById(id) : null;
    if (!node || node.disabled || !dialog.contains(node)) return false;
    node.focus();
    return true;
  }

  function drawChoose() {
    body.textContent = "";
    plan = null;
    token = null;
    diffs = Object.create(null);
    drawnItems = Object.create(null);
    stopWaiting();
    // The browser's own file button cannot be translated or styled: the input stays for the keyboard and the click, the
    // page draws the button, and a file can be dropped on the whole box.
    var file = el("input", { type: "file", id: "import-file", class: "offscreen", accept: ".yml,.yaml,.zip" });
    var drop = el("div", { class: "import-drop" }, [
      file, el("label", { class: "import-drop-button", for: "import-file" }, [explorerActionIcon("upload"), el("span", { text: t("ui.import.chooseFile") })]),
      el("span", { class: "muted small", text: t("ui.import.dropHint") })
    ]);
    var paste = el("textarea", { id: "import-paste", rows: "6", spellcheck: "false" });
    var read = el("button", { type: "button", class: "primary", id: "import-read", text: t("ui.import.read") });
    function busy(on) { read.disabled = on; file.disabled = on; paste.disabled = on; }
    function send(data, name, type) {
      busy(true);
      uploadImport(data, name, type).then(function (result) { if (result.preset) { drawPreset(result.preset); return; } plan = result; drawPlan(); }, function (error) { busy(false); fail(error); });
    }
    function take(picked) {
      if (!picked || file.disabled) return;
      picked.arrayBuffer().then(function (buffer) { send(buffer, picked.name, /\.zip$/i.test(picked.name) ? "application/zip" : "application/x-yaml"); });
    }
    file.addEventListener("change", function () { take(file.files && file.files[0]); });
    ["dragenter", "dragover"].forEach(function (type) {
      drop.addEventListener(type, function (event) { event.preventDefault(); drop.classList.add("is-over"); });
    });
    drop.addEventListener("dragleave", function (event) { if (!drop.contains(event.relatedTarget)) drop.classList.remove("is-over"); });
    drop.addEventListener("drop", function (event) {
      event.preventDefault();
      drop.classList.remove("is-over");
      take(event.dataTransfer && event.dataTransfer.files[0]);
    });
    read.addEventListener("click", function () {
      if (!paste.value.trim()) { fail({ message: t("ui.import.nothingPasted") }); return; }
      send(paste.value, "pasted.yml", "application/x-yaml");
    });
    body.appendChild(el("p", { class: "muted", text: t("ui.import.intro") }));
    body.appendChild(drop);
    body.appendChild(el("div", { class: "dialog-field" }, [el("label", { for: "import-paste", text: t("ui.import.pasteLabel") }), paste]));
    setFoot([closeButton(), read]);
    file.focus();
  }

  // M38b: the upload is a preset. It is kept with the person's own, or used at once; nothing is imported from it here.
  function drawPreset(preset) {
    var back = el("button", { type: "button", class: "link", text: t("ui.import.back"), onclick: drawChoose });
    var use = el("button", { type: "button", class: "link", id: "import-preset-use", text: t("ui.presets.upload.use"), onclick: function () { close(); openPresets(preset); } });
    var keep = el("button", { type: "button", class: "primary", id: "import-preset-keep", text: t("ui.presets.upload.keep"), onclick: function () {
      keep.disabled = true;
      loadPresets().then(function (known) {
        var same = presetNamed(known.presets.filter(function (one) { return one.own; }), preset.name);
        keep.disabled = false;
        if (same) askReplacePreset(same, function () { send(same.id); }); else send(null);
      }).catch(function (error) { keep.disabled = false; fail(error); });
    } });
    function send(replaces) {
      keep.disabled = true;
      api("/api/presets/keep", { method: "POST", body: { replaces: replaces, lang: I18N.locale } }).then(function (kept) {
        close();
        toast(t("ui.presets.kept", { name: kept.name }), "success");
      }, function (error) { keep.disabled = false; fail(error); });
    }
    body.textContent = "";
    body.appendChild(el("p", { text: t("ui.presets.upload.intro", { name: preset.name }) }));
    if (preset.description) body.appendChild(el("p", { class: "muted", text: preset.description }));
    setFoot([back, use, keep]);
    keep.focus();
  }

  function choose(item, action, name) {
    var entry = { id: item.id, action: action };
    if (name !== undefined) entry.name = name;
    choosing = api("/api/import/resolve", { method: "POST", body: { planId: plan.planId, items: [entry] } }).then(function (next) {
      var asksName = action === "rename" && item.action !== "rename";
      choosing = null;
      plan = next;
      token = null;
      drawPlan(asksName ? "import-name-" + item.id : null);
      var input = asksName ? document.getElementById("import-name-" + item.id) : null;
      if (input) input.select();
      return true;
    }, function (error) {
      choosing = null;
      drawnItems = Object.create(null);
      if (error && error.status === 401) drawPlan(); // the choice has not reached the server: show what it still has
      fail(error);
      return false;
    });
  }

  function askReview() {
    Promise.resolve(choosing).then(function (accepted) {
      if (accepted === false || !plan || !plan.canReview) return null;
      return api("/api/import/review", { method: "POST", body: { planId: plan.planId } }).then(function (result) { token = result.token; drawReviewed(); });
    }).catch(fail);
  }

  // The lines that a replacement changes, under the item; the button opens and closes them.
  function diffParts(item) {
    var host = el("pre", { class: "import-diff", id: "import-diff-" + item.id });
    var button = el("button", { type: "button", class: "link btn-sm", id: "import-show-diff-" + item.id, "aria-controls": host.id });
    function show(result) {
      host.textContent = result && !result.available ? t("ui.import.noDiff") : "";
      if (result && result.available) (result.lines || []).forEach(function (line) { host.appendChild(el("span", { class: "diff-" + (line.op === "+" ? "add" : "del"), text: line.op + " " + line.text + "\n" })); });
      host.classList.toggle("hidden", !result);
      button.setAttribute("aria-expanded", String(!!result));
      button.textContent = t(result ? "ui.import.hideDiff" : "ui.import.showDiff");
    }
    button.addEventListener("click", function () {
      if (diffs[item.id]) { delete diffs[item.id]; slideBox(host.parentElement, function () { show(null); }, { keep: function () { return [host]; } }); return; }
      api("/api/import/diff?planId=" + encodeURIComponent(plan.planId) + "&item=" + item.id).then(function (result) { diffs[item.id] = result; show(result); slideIn(host); }, fail);
    });
    show(diffs[item.id]);
    return { button: button, host: host };
  }

  function keptItem(item) {
    var key = JSON.stringify(item), kept = drawnItems[item.id];
    if (!kept || kept.key !== key) kept = drawnItems[item.id] = { key: key, node: itemNode(item) };
    return kept.node;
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
    var diff = item.status === "conflict" ? diffParts(item) : null;
    var li = el("li", { class: "import-item", id: "import-item-" + item.id }, [
      el("div", { class: "import-item-head" }, [
        el("span", { class: "badge import-status-" + item.status, text: t(IMPORT_STATUS_KEYS[item.status] || IMPORT_STATUS_KEYS.invalid) }),
        el("strong", { text: item.name }),
        el("span", { class: "muted small", text: kindWordFor(item.kind) }),
        item.privileged ? el("span", { class: "badge warn", title: t("ui.privileged.hint"), text: t("ui.privileged.badge") }) : null,
        el("span", { class: "import-choice" }, [select])
      ]),
      item.type || diff ? el("div", { class: "import-item-line" }, [item.type ? importItemWords(item) : null, diff ? diff.button : null]) : null
    ]);
    if (item.action === "rename") {
      var name = el("input", { type: "text", id: "import-name-" + item.id, value: item.targetName, autocomplete: "off", spellcheck: "false", "aria-label": t("ui.import.newNameFor", { name: item.name }) });
      name.addEventListener("change", function () { if (name.value && name.value !== item.targetName) choose(item, "rename", name.value); });
      li.appendChild(el("div", { class: "dialog-field import-rename" }, [el("label", { for: name.id, text: t("ui.definitionOps.renameLabel") }), name]));
    }
    item.reasons.concat(item.errors).forEach(function (row) { li.appendChild(el("p", { class: "export-warn", text: diagText(row.text, row.message) })); });
    item.problems.forEach(function (row) { li.appendChild(problemRow(row, [placeWords(row.where)])); });
    if (diff) li.appendChild(diff.host);
    return li;
  }

  // Drawn again after every choice: the focus goes back to where it was, unless the choice asks for something new.
  function drawPlan(focusId) {
    var held = focusId || (dialog.contains(document.activeElement) ? document.activeElement.id : "");
    body.textContent = "";
    body.appendChild(importTotals(plan.counts));
    plan.notes.forEach(function (note) { body.appendChild(el("p", { class: "muted small", text: diagText(note.text, note.message) })); });
    if (plan.block) body.appendChild(el("p", { class: "export-warn", role: "alert", text: diagText(plan.block.text, plan.block.message) }));
    plan.problems.forEach(function (row) { body.appendChild(problemRow(row, [row.definition, placeWords(row.where)])); });
    body.appendChild(el("ul", { class: "import-items", "aria-label": t("ui.import.itemsLabel") }, plan.items.map(keptItem)));
    if (plan.files.length) body.appendChild(importFiles(plan.files));
    review.disabled = !plan.canReview;
    if (!foot.contains(review)) setFoot([discard, closeButton(), review]);
    decorateAllSelects(body);
    var first = body.querySelector("select:not(:disabled)");
    if (!focusOn(held) && !focusOn(first && first.id) && !focusOn("import-review")) focusOn("import-discard");
  }

  // A plan with console or backend actions: its command is run in the proxy console, and the dialog waits for that.
  function drawCode(host, result, ask) {
    var status = el("span", { id: "import-code-status", text: t("ui.import.waitingConsole") });
    var waiting = el("div", { class: "console-wait", role: "status" }, [el("span", { class: "console-wait-dot", "aria-hidden": "true" }), status]);
    host.textContent = "";
    host.appendChild(el("p", { text: t("ui.import.runCommand") }));
    host.appendChild(consoleCommandBox(result.command, "import-code-command"));
    host.appendChild(waiting);
    host.querySelector("button").focus();
    ask.hidden = true;
    stopWaiting();
    codeTimer = setInterval(function () {
      if (!state.session) return;
      api("/api/import/apply-code/" + encodeURIComponent(result.code)).then(function (answer) {
        if (answer.status === "waiting") return;
        stopWaiting();
        if (answer.status === "confirmed" && answer.applied) { drawDone(answer); return; }
        waiting.classList.add("is-over");
        status.textContent = answer.status === "confirmed" ? diagText(answer.text, answer.message) : t("ui.import.codeExpired");
        ask.hidden = false;
        ask.disabled = false;
      }, function () { /* a missed poll is retried */ });
    }, 2000);
  }

  function drawReviewed() {
    var back = el("button", { type: "button", class: "link", text: t("ui.import.back"), onclick: function () { drawPlan(); } });
    body.textContent = "";
    body.appendChild(el("p", { text: t("ui.import.reviewedIntro") }));
    body.appendChild(importTotals(plan.counts));
    body.appendChild(importFiles(plan.files));
    if (plan.privileged) {
      body.appendChild(el("p", { class: "export-warn", text: t("ui.import.needsConsole") }));
      var codeBox = el("div", { id: "import-code-box" });
      body.appendChild(codeBox);
      var getCode = el("button", { type: "button", class: "primary", id: "import-get-code", text: t("ui.import.getCode") });
      getCode.addEventListener("click", function () {
        getCode.disabled = true;
        api("/api/import/apply-code", { method: "POST", body: { planId: plan.planId } }).then(function (result) { drawCode(codeBox, result, getCode); }, function (error) { getCode.disabled = false; fail(error); });
      });
      setFoot([back, getCode]);
      getCode.focus();
      return;
    }
    var apply = el("button", { type: "button", class: "primary", id: "import-apply", text: t("ui.import.apply") });
    apply.addEventListener("click", function () {
      apply.disabled = true;
      api("/api/import/apply", { method: "POST", body: { planId: plan.planId, token: token } }).then(drawDone, function (error) { apply.disabled = false; fail(error); });
    });
    setFoot([back, apply]);
    apply.focus();
  }

  function drawDone(result) {
    var created = result.created || [], replaced = result.replaced || [];
    stopWaiting();
    body.textContent = "";
    body.appendChild(el("p", { class: "import-done", role: "status", text: t("ui.import.done", { created: created.length, replaced: replaced.length }) }));
    body.appendChild(importFiles(created.map(function (path) { return { path: path, created: true }; }).concat(replaced.map(function (path) { return { path: path, created: false }; }))));
    if (result.warning) body.appendChild(el("p", { class: "export-warn", text: diagText(result.warningText, result.warning) }));
    var done = el("button", { type: "button", class: "primary", id: "import-done", text: t("ui.export.close"), onclick: close });
    setFoot([done]);
    loadList();
    refreshDetail();
    done.focus();
  }

  pushDialog(overlay, close);
  // A plan that is already waiting on the server (a reload, another tab) is shown instead of asking for the file again.
  api("/api/import/plan").then(function (result) {
    if (result && result.plan) { plan = result.plan; drawPlan(); } else drawChoose();
  }, function () { drawChoose(); });
}
