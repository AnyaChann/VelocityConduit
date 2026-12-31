"use strict";

// M40d: a definition as YAML, in place of its form: the person's open draft of it, else what is saved. It is read when it is
// looked at and again whenever the draft changed. Who may edit can type it anew here: the text goes into the draft, as an edit of
// the form does, and the server says which line it cannot take. Nothing is saved from here.

// One line of YAML, its key or comment marked. The text inside a block ("message: |") is no YAML, whatever it looks like:
// `block` is the indentation of the key whose block the line may be in, else -1; `after` is the same for the next line.
function yamlMark(line, block) {
  var indent = /^ */.exec(line)[0].length;
  if (block >= 0 && (indent > block || !line.trim())) return { line: line, block: block, after: block, parts: [line] };
  var after = -1, parts;
  if (/^\s*#/.test(line)) parts = [["yaml-note", line]];
  else {
    var found = /^(\s*(?:- +)*)("[^"]*"|'[^']*'|[^\s:#"'\[{&*!|>%@`-][^:#]*|-[^\s:#][^:#]*)(:)(?= |$)(.*)$/.exec(line);
    var rest = found ? found[4] : line;
    if (/(^|\s)[|>][+\-\d]*\s*(#.*)?$/.test(rest)) after = found ? found[1].length : indent;
    parts = found ? [found[1], ["yaml-key", found[2]], ":" + rest] : [line];
  }
  return { line: line, block: block, after: after, parts: parts };
}

// The lines of a text. `old` are those of the text before it: what is as it was is taken from there, so a letter typed into
// a very long definition costs only its own line.
function yamlMarks(text, old) {
  var lines = text.split("\n"), marks = [], from = 0, end = 0;
  old = old || [];
  while (from < lines.length && from < old.length && lines[from] === old[from].line) marks.push(old[from++]);
  while (end < lines.length - from && end < old.length - from && lines[lines.length - 1 - end] === old[old.length - 1 - end].line) end++;
  for (var at = from; at < lines.length; at++) {
    var block = at > 0 ? marks[at - 1].after : -1, was = at >= lines.length - end ? old[at - lines.length + old.length] : null;
    if (was && was.block === block) return marks.concat(old.slice(at - lines.length + old.length));
    marks.push(yamlMark(lines[at], block));
  }
  return marks;
}

function yamlParts(mark, end) {
  var nodes = mark.parts.map(function (part) {
    return typeof part === "string" ? document.createTextNode(part) : el("span", { class: part[0], text: part[1] });
  });
  if (end) nodes.push(document.createTextNode(end));
  return nodes;
}

function yamlBox(id, text) {
  var marks = yamlMarks(String(text).replace(/\n$/, "")), nodes = [];
  marks.forEach(function (mark, at) { yamlParts(mark, at < marks.length - 1 ? "\n" : "").forEach(function (node) { nodes.push(node); }); });
  return el("pre", { class: "yaml-view mono", id: id, tabindex: "0", role: "region", "aria-label": t("ui.detailTabs.yaml") }, nodes);
}

// What is shown depends on the definition and on the draft as it is now.
function yamlKey() {
  var d = state.detail, draft = state.draft;
  return [state.kind, d.name, d.file, d.enabled, I18N.locale, draft ? [draft.kind, draft.name, draft.revision].join("/") : ""].join("|");
}

var yamlAsked = 0, yamlLast = null; // the last answer: the view is drawn from it at once while the next one is on its way
var yamlTyping = null; // {owner, got, text}: a text is being typed; kept here, as the page may draw the whole definition again

function drawYaml(panel, got) {
  panel.textContent = "";
  var hint = [t(got.fromDraft ? "ui.yaml.draft" : "ui.yaml.saved", { file: got.file })];
  if (!got.comments) hint.push(t("ui.yaml.noComments"));
  if (!got.editable && state.canEdit) hint.push(t("ui.yaml.inFile"));
  panel.appendChild(el("div", { class: "yaml-head" }, [
    el("p", { id: "yaml-hint", class: "yaml-hint", text: hint.join(" ") }),
    el("div", { class: "yaml-tools" }, [
      got.editable ? withIcon(el("button", { type: "button", id: "yaml-edit", class: "link btn-sm page-tool", text: t("ui.yaml.edit"), onclick: function () {
        yamlTyping = { owner: yamlOwner(), got: got, text: got.yaml };
        drawYamlEditor(panel);
        var area = document.getElementById("yaml-text");
        area.focus({ preventScroll: true });
        area.setSelectionRange(0, 0);
      } }), "pencil") : null,
      withIcon(el("button", { type: "button", id: "yaml-copy", class: "link btn-sm page-tool", text: t("ui.yaml.copy"), onclick: function () {
        copyText(got.yaml, t("ui.yaml.copied"), t("ui.yaml.copyFailed"));
      } }), "copy")
    ])
  ]));
  panel.appendChild(yamlBox("definition-yaml", got.yaml));
  drawPageWire(); // the line went with what was here
}

function yamlOwner() { return state.kind + "/" + state.detail.name; }

function syncYaml() {
  var panel = document.getElementById("does-yaml"), d = state.detail;
  if (yamlTyping && d && yamlTyping.owner !== yamlOwner()) yamlTyping = null;
  if (!panel || !d || panel.getAttribute("data-of") !== state.kind) return; // the other tab was pressed and this one is about to go
  if (yamlTyping) {
    if (!panel.querySelector("#yaml-text")) drawYamlEditor(panel);
    return;
  }
  if (panel.hidden || panel.parentNode.hidden) return;
  var key = yamlKey();
  if (panel.getAttribute("data-yaml") === key) return;
  panel.setAttribute("data-yaml", key);
  var asked = ++yamlAsked, owner = yamlOwner();
  if (!panel.firstChild && yamlLast && yamlLast.owner === owner) drawYaml(panel, yamlLast.got);
  else if (!panel.firstChild) panel.appendChild(el("div", { class: "skeleton line-skeleton", "aria-hidden": "true" }));
  api("/api/" + state.kind + "/" + encodeURIComponent(d.name) + "/yaml").then(function (got) {
    if (asked !== yamlAsked || !panel.isConnected || yamlTyping) return;
    var same = yamlLast && yamlLast.owner === owner && JSON.stringify(yamlLast.got) === JSON.stringify(got) && panel.querySelector("#definition-yaml");
    yamlLast = { owner: owner, got: got };
    if (!same) drawYaml(panel, got);
  }).catch(function (error) {
    if (asked !== yamlAsked || !panel.isConnected || yamlTyping) return;
    panel.removeAttribute("data-yaml"); // the next look asks again
    if (error && error.status === 401) { fail(error); return; }
    panel.textContent = "";
    panel.appendChild(el("p", { class: "muted", text: serverMessage(error && error.body, t("ui.yaml.unreadable")) }));
    drawPageWire();
  });
}

// ---- Typing it ----------------------------------------------------------------------------------------------------------
// A text field that writes with invisible ink, over the same text in colours: the browser's own field, so its Undo, its
// spelling of accents and a phone's keyboard work as everywhere. Both wrap alike, and the coloured one gives the height.

function drawYamlEditor(panel) {
  var typing = yamlTyping, got = typing.got, drawn = [];
  var paint = el("div", { class: "yaml-paint", "aria-hidden": "true" });
  var area = el("textarea", { id: "yaml-text", class: "yaml-text", spellcheck: "false", autocapitalize: "off", autocomplete: "off", autocorrect: "off",
    "aria-label": t("ui.yaml.label", { name: state.detail.name }), "aria-describedby": "yaml-hint yaml-keys yaml-error" });
  area.defaultValue = got.yaml;
  area.value = typing.text;
  var error = el("p", { id: "yaml-error", class: "yaml-error", role: "alert" });
  var send = withIcon(el("button", { type: "button", id: "yaml-put", class: "primary", text: t("ui.yaml.put"), onclick: put }), "check");
  panel.textContent = "";
  panel.removeAttribute("data-yaml");
  panel.appendChild(el("div", { class: "yaml-head" }, [
    el("p", { id: "yaml-hint", class: "yaml-hint", text: t("ui.yaml.typing", { name: state.detail.name }) })
  ]));
  panel.appendChild(el("div", { id: "yaml-editor", class: "yaml-editor" }, [
    el("div", { class: "yaml-edit mono" }, [paint, area]),
    el("div", { class: "yaml-dock" }, [
      error,
      el("div", { class: "yaml-dock-row" }, [
        send,
        el("button", { type: "button", id: "yaml-cancel", class: "link", text: t("ui.yaml.cancel"), onclick: cancel }),
        el("span", { id: "yaml-keys", class: "yaml-keys", text: t("ui.yaml.keys") })
      ])
    ])
  ]));

  // Only the lines that changed are drawn anew: a long definition stays quick to type in.
  function draw() {
    var marks = yamlMarks(area.value, drawn), from = 0, end = 0;
    while (from < marks.length && from < drawn.length && marks[from] === drawn[from]) from++;
    while (end < marks.length - from && end < drawn.length - from && marks[marks.length - 1 - end] === drawn[drawn.length - 1 - end]) end++;
    var after = paint.children[drawn.length - end] || null;
    for (var gone = from; gone < drawn.length - end; gone++) paint.removeChild(paint.children[from]);
    var fresh = document.createDocumentFragment();
    marks.slice(from, marks.length - end).forEach(function (mark) { fresh.appendChild(el("div", { class: "yaml-line" }, yamlParts(mark, "\n"))); });
    paint.insertBefore(fresh, after);
    drawn = marks;
    paint.parentNode.style.setProperty("--digits", Math.max(2, String(marks.length).length));
  }

  function mark(line, message) {
    var wrong = paint.querySelector(".is-wrong");
    if (wrong) wrong.classList.remove("is-wrong");
    error.textContent = message;
    if (message) area.setAttribute("aria-invalid", "true"); else area.removeAttribute("aria-invalid");
    var node = line > 0 ? paint.children[line - 1] : null;
    if (!node) return;
    node.classList.add("is-wrong");
    var at = area.value.split("\n").slice(0, line).join("\n").length;
    area.focus({ preventScroll: true });
    area.setSelectionRange(at, at);
    node.scrollIntoView({ block: "center", behavior: scrollBehavior() });
  }

  function put() {
    if (state.busy) return;
    if (area.value === got.yaml) { close(); return; }
    var kind = state.kind, name = state.detail.name, sent = area.value;
    state.busy = true;
    setBusy(true);
    send.disabled = true;
    api("/api/" + kind + "/" + encodeURIComponent(name) + "/yaml", { method: "POST", body: { yaml: sent, stamp: got.stamp } }).then(function (resp) {
      state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
      if (yamlTyping === typing) yamlTyping = null;
      renderDraftPanel();
      hideReview();
      if (state.kind !== kind || !state.detail || state.detail.name !== name) return null;
      if (area.isConnected) { discardUnsavedInputs(panel); panel.textContent = ""; yamlLast = null; syncYaml(); }
      return loadDetail({ name: name }).then(function () {
        if (state.kind !== kind || !state.detail || state.detail.name !== name) return;
        showValidation(resp.validation, { definition: name });
        var ok = resp.validation && resp.validation.ok;
        if (ok) toast(t(state.draft ? "ui.yaml.taken" : "ui.yaml.same"), state.draft ? "success" : "info");
        var again = document.getElementById("yaml-edit");
        if (again && (!document.activeElement || document.activeElement === document.body)) again.focus({ preventScroll: true });
      });
    }).catch(function (failure) {
      var body = failure && failure.body;
      if (failure && failure.status === 401) { fail(failure); return; }
      if (!area.isConnected) { toast(failure.message, "error"); return; }
      var line = body && typeof body.line === "number" ? body.line : 0, message = serverMessage(body, failure.message);
      mark(line, line > 0 ? t("ui.yaml.atLine", { line: line, message: message }) : message);
    }).then(function () { state.busy = false; setBusy(false); send.disabled = false; });
  }

  function close() {
    yamlTyping = null;
    discardUnsavedInputs(panel);
    panel.textContent = "";
    syncYaml();
    var again = document.getElementById("yaml-edit");
    if (again) again.focus({ preventScroll: true });
  }

  function cancel() {
    if (area.value === got.yaml) close(); else askUnsaved(close);
  }

  // Typed the way the person would: Undo takes it back.
  function write(from, to, what) {
    var value = area.value;
    area.focus({ preventScroll: true });
    area.setSelectionRange(from, to);
    if (what) document.execCommand("insertText", false, what); else if (to > from) document.execCommand("delete");
    if (area.value === value && value.slice(from, to) !== what) {
      area.setRangeText(what, from, to, "end");
      area.dispatchEvent(new Event("input", { bubbles: true }));
    }
  }

  // Tab moves the lines two spaces in, Shift+Tab back out.
  function shift(back) {
    var value = area.value, a = area.selectionStart, b = area.selectionEnd;
    if (!back && a === b) { write(a, b, "  "); return; }
    var from = value.lastIndexOf("\n", a - 1) + 1, last = b > a && value.charAt(b - 1) === "\n" ? b - 1 : b, to = value.indexOf("\n", last);
    if (to < 0) to = value.length;
    var old = value.slice(from, to), now = old.split("\n").map(function (line) { return back ? line.replace(/^ {1,2}/, "") : line ? "  " + line : line; }).join("\n");
    if (now === old) return;
    write(from, to, now);
    var first = /^ */.exec(old)[0].length - /^ */.exec(now)[0].length;
    if (a === b) area.setSelectionRange(Math.max(from, a - first), Math.max(from, a - first)); else area.setSelectionRange(from, from + now.length);
  }

  var leave = false; // Escape, then Tab goes on to the next control, so a keyboard is never caught in here
  area.addEventListener("keydown", function (e) {
    if (e.isComposing) return;
    if (e.key === "Escape") { leave = true; return; }
    if (e.key === "Tab" && !e.ctrlKey && !e.altKey && !e.metaKey && !leave) { e.preventDefault(); shift(e.shiftKey); }
    else if (e.key === "Enter" && (e.ctrlKey || e.metaKey)) { e.preventDefault(); put(); }
    if (e.key !== "Shift") leave = false;
  });
  // A new line stands under the one before it, or two spaces further in after "key:" and "- ".
  area.addEventListener("beforeinput", function (e) {
    if (e.inputType !== "insertLineBreak" && e.inputType !== "insertParagraph") return;
    var at = area.selectionStart, line = area.value.slice(area.value.lastIndexOf("\n", at - 1) + 1, at), indent = /^ */.exec(line)[0];
    if (/^ *- +[^\s#]/.test(line) && !/^ *- +\{/.test(line)) indent += "  ";
    if (/^ *[^#].*:(\s+[|>][+\-\d]*)?\s*$/.test(line)) indent += "  ";
    if (!indent) return;
    e.preventDefault();
    write(at, area.selectionEnd, "\n" + indent);
  });
  area.addEventListener("input", function () {
    typing.text = area.value;
    draw();
    if (error.textContent) mark(0, "");
  });
  draw();
  drawPageWire();
  syncUnsavedInputMarker(area);
}

// The person chose to lose what was typed.
function forgetYamlTyping() { yamlTyping = null; }

// ---- A short form as a list of actions -------------------------------------------------------------------------------------
// The server writes the command anew and says which lines change; it goes into the draft as if it had been typed.

var FULL_NEAR = 2; // that many unchanged lines are shown before and after what changes
function turnedLines(lines) {
  var box = el("pre", { class: "diff mono full-form", tabindex: "0", role: "region", "aria-label": t("ui.detailTabs.yaml") }), far = false;
  while (lines.length && !lines[lines.length - 1].trim()) lines.pop();
  lines.forEach(function (line, at) {
    var sign = line.charAt(0), near = sign !== " ";
    for (var by = 1; by <= FULL_NEAR && !near; by++) near = (lines[at - by] || " ").charAt(0) !== " " || (lines[at + by] || " ").charAt(0) !== " ";
    if (near) box.appendChild(el("span", { class: "diff-line" + (sign === "+" ? " diff-add" : sign === "-" ? " diff-del" : ""), text: line }));
    else if (!far) box.appendChild(el("span", { class: "diff-line diff-fold", text: " \u22ef" }));
    far = !near;
  });
  return box;
}

function fullFormLink(part) {
  return withIcon(el("button", { type: "button", class: "link btn-sm page-tool full-form-link", title: t("ui.fullForm.why"), text: t("ui.fullForm.offer"), onclick: function () { offerFullForm(part || ""); } }), "steps");
}

function offerFullForm(part) {
  var name = state.detail.name, kind = state.kind, path = "/api/commands/" + encodeURIComponent(name);
  api(path + "/full?part=" + encodeURIComponent(part)).then(function (got) {
    if (state.kind !== kind || !state.detail || state.detail.name !== name) return;
    var notes = (got.noteTexts || []).map(function (text, at) { return diagText(text, got.notes[at]); });
    showConfirmDialog({
      title: t("ui.fullForm.title", { name: "/" + (part ? name + " " + part.split("/").join(" ") : name) }), message: t("ui.fullForm.message"), className: "full-form-dialog",
      content: el("div", {}, [turnedLines(got.lines), notes.length ? el("p", { class: "full-form-different", text: t("ui.fullForm.different") }) : null,
        notes.length ? el("ul", { class: "confirm-points" }, notes.map(function (note) { return el("li", { text: note }); })) : null]),
      confirmLabel: t("ui.fullForm.confirm"), keepOpen: true,
      onConfirm: function (close, busy) {
        busy(true);
        api(path + "/yaml", { method: "POST", body: { yaml: got.yaml, stamp: got.stamp } }).then(function (resp) {
          close();
          state.draft = resp && Object.prototype.hasOwnProperty.call(resp, "draft") ? resp.draft : state.draft;
          renderDraftPanel();
          hideReview();
          if (state.kind !== kind || !state.detail || state.detail.name !== name) return null;
          return loadDetail({ name: name }).then(function () {
            showValidation(resp.validation, { definition: name });
            if (resp.validation && resp.validation.ok) toast(t("ui.fullForm.done"), "success");
          });
        }).catch(function (error) { busy(false); close(); fail(error); });
      }
    });
  }).catch(fail);
}
