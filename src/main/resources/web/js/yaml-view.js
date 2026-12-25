"use strict";

// M40d: a definition as YAML, beside its form: the person's open draft of it, else what is saved. It is read when its tab is
// opened and again whenever the draft changed; nothing is written here.

// YAML in lines, with its keys marked. The text inside a block ("message: |") is no YAML, whatever it looks like.
function yamlLines(text) {
  var block = -1;
  return String(text).replace(/\n$/, "").split("\n").map(function (line, at, all) {
    var end = at < all.length - 1 ? "\n" : "", indent = /^ */.exec(line)[0].length;
    if (block >= 0 && (indent > block || !line.trim())) return document.createTextNode(line + end);
    block = -1;
    if (/^\s*#/.test(line)) return el("span", { class: "yaml-note", text: line + end });
    var found = /^(\s*(?:- +)*)("[^"]*"|'[^']*'|[^\s:#"'\[{&*!|>%@`-][^:#]*|-[^\s:#][^:#]*)(:)(?= |$)(.*)$/.exec(line);
    var rest = found ? found[4] : line;
    if (/(^|\s)[|>][+\-\d]*\s*(#.*)?$/.test(rest)) block = found ? found[1].length : indent;
    return found ? el("span", null, [found[1], el("span", { class: "yaml-key", text: found[2] }), ":" + rest + end]) : document.createTextNode(line + end);
  });
}

function yamlBox(id, text) {
  return el("pre", { class: "yaml-view mono", id: id, tabindex: "0", role: "region", "aria-label": t("ui.detailTabs.yaml") }, yamlLines(text));
}

// What the tab shows depends on the definition and on the draft as it is now.
function yamlKey() {
  var d = state.detail, draft = state.draft;
  return [state.kind, d.name, d.file, d.enabled, I18N.locale, draft ? [draft.kind, draft.name, draft.revision].join("/") : ""].join("|");
}

var yamlAsked = 0, yamlLast = null; // the last answer: the tab is drawn from it at once while the next one is on its way

function drawYaml(panel, got) {
  panel.textContent = "";
  var hint = t(got.fromDraft ? "ui.yaml.draft" : "ui.yaml.saved", { file: got.file }) + (got.comments ? "" : " " + t("ui.yaml.noComments"));
  panel.appendChild(el("div", { class: "yaml-head" }, [
    el("p", { id: "yaml-hint", class: "yaml-hint", text: hint }),
    withIcon(el("button", { type: "button", id: "yaml-copy", class: "link btn-sm", text: t("ui.yaml.copy"), onclick: function () {
      copyText(got.yaml, t("ui.yaml.copied"), t("ui.yaml.copyFailed"));
    } }), "copy")
  ]));
  panel.appendChild(yamlBox("definition-yaml", got.yaml));
}

function syncYaml() {
  var panel = document.getElementById("detail-panel-yaml"), d = state.detail;
  if (!panel || panel.hidden || !d) return;
  var key = yamlKey();
  if (panel.getAttribute("data-yaml") === key) return;
  panel.setAttribute("data-yaml", key);
  var asked = ++yamlAsked, owner = state.kind + "/" + d.name;
  if (!panel.firstChild && yamlLast && yamlLast.owner === owner) drawYaml(panel, yamlLast.got);
  else if (!panel.firstChild) panel.appendChild(el("div", { class: "skeleton line-skeleton", "aria-hidden": "true" }));
  api("/api/" + state.kind + "/" + encodeURIComponent(d.name) + "/yaml").then(function (got) {
    if (asked !== yamlAsked || !panel.isConnected) return;
    var same = yamlLast && yamlLast.owner === owner && JSON.stringify(yamlLast.got) === JSON.stringify(got) && panel.querySelector("#definition-yaml");
    yamlLast = { owner: owner, got: got };
    if (!same) drawYaml(panel, got);
  }).catch(function (error) {
    if (asked !== yamlAsked || !panel.isConnected) return;
    panel.removeAttribute("data-yaml"); // the next look at the tab asks again
    if (error && error.status === 401) { fail(error); return; }
    panel.textContent = "";
    panel.appendChild(el("p", { class: "muted", text: serverMessage(error && error.body, t("ui.yaml.unreadable")) }));
  });
}
