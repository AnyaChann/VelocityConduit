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
          codeBox.appendChild(withIcon(el("button", { type: "button", class: "link", text: t("gate.reconnect.copy"), onclick: function () { copyText(result.command); } }), "copy"));
          codeBox.appendChild(copyWithoutSlashButton(result.command));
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
