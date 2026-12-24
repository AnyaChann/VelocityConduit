"use strict";

// M38d: the Check-up page: what is switched on but cannot work as written (an unknown server, a plugin that is not
// there, a broken chain), or deserves a second look. Read from GET /api/checkup each time the page opens or is asked
// again, never by itself; the chat twin is /velocityconduit check. Read-only: a finding opens its definition.

var checkupResult = null;
var checkupSeq = 0;

function showCheckup() {
  if (!state.session) return;
  state.navigationSeq++;
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
  if (state.configsOpen) hideConfigs();
  if (state.aboutOpen) hideAbout();
  hideReview();
  state.checkupOpen = true;
  syncWorkspaceTabs();
  updateAddButton();
  saveWorkspace();
  var host = document.getElementById("checkup-host");
  if (!host) return;
  host.classList.remove("hidden");
  hideColumns(true);
  checkupResult = null;
  loadCheckup();
}

function hideCheckup() {
  state.checkupOpen = false;
  checkupSeq++;
  syncWorkspaceTabs();
  updateAddButton();
  var host = document.getElementById("checkup-host");
  if (host) { host.classList.add("hidden"); host.textContent = ""; }
  hideColumns(false);
  saveWorkspace();
}

// The last result stays on screen while it is looked up again; only the first time there is nothing to show yet.
function loadCheckup(again) {
  var seq = ++checkupSeq;
  if (!checkupResult) renderCheckup();
  var button = document.getElementById("checkup-again");
  if (button) { button.disabled = true; button.setAttribute("aria-busy", "true"); }
  api("/api/checkup").then(function (result) {
    if (seq !== checkupSeq || !state.checkupOpen) return;
    checkupResult = result && typeof result === "object" ? result : {};
    renderCheckup();
    if (again) {
      var next = document.getElementById("checkup-again");
      if (next) next.focus();
    }
  }).catch(function (error) {
    if (seq !== checkupSeq || !state.checkupOpen) return;
    checkupResult = null;
    renderCheckup(t("ui.checkup.failed") + (error && error.message ? " " + error.message : ""));
  });
}

// One card for each definition, with everything found in it; the server lists problems first, and so do the cards.
function checkupCards(findings) {
  var cards = [], byKey = Object.create(null);
  findings.forEach(function (finding) {
    var key = [finding.kind || "", finding.file || "", finding.name || ""].join("\n");
    if (!byKey[key]) { byKey[key] = { kind: finding.kind, name: str(finding.name), file: str(finding.file), findings: [] }; cards.push(byKey[key]); }
    byKey[key].findings.push(finding);
  });
  return cards;
}

function checkupCard(card) {
  var opens = (card.kind === "commands" || card.kind === "triggers") && card.name;
  var open = opens ? el("button", { type: "button", class: "link checkup-open", text: t("ui.checkup.open"),
    "aria-label": t("ui.checkup.openName", { name: card.name }), onclick: function () { navigateToDefinition(card.kind, card.name); } }) : null;
  return el("li", { class: "checkup-card" }, [
    el("div", { class: "checkup-card-head" }, [
      opens ? el("span", { class: "checkup-kind is-" + card.kind, role: "img", "aria-label": t("nav." + card.kind), title: t("nav." + card.kind) }) : null,
      el("div", { class: "checkup-card-title" }, [
        el("h3", { text: card.name || card.file }),
        card.name ? el("span", { class: "checkup-file", text: card.file }) : null
      ]),
      open
    ]),
    el("ul", { class: "checkup-findings" }, card.findings.map(function (finding) {
      var fault = finding.level === "fault";
      var words = fault ? t("ui.checkup.fault") : t("ui.checkup.hint");
      return el("li", {}, [
        el("span", { class: "dryrun-mark is-" + (fault ? "fail" : "unsure"), role: "img", "aria-label": words, title: words }),
        el("p", { text: dryRunServerWords(finding) })
      ]);
    }))
  ]);
}

function renderCheckup(failure) {
  var host = document.getElementById("checkup-host");
  if (!host || !state.checkupOpen) return;
  host.textContent = "";
  var again = withIcon(el("button", { type: "button", class: "link", id: "checkup-again", text: t("ui.checkup.again"),
    onclick: function () { loadCheckup(true); } }), "refresh");
  host.appendChild(el("header", { class: "configs-head" }, [
    el("div", {}, [el("h2", { text: t("nav.checkup") }), el("p", { text: t("ui.checkup.intro") })]),
    again
  ]));
  if (failure) { host.appendChild(errorBox(failure, function () { loadCheckup(true); })); return; }
  if (!checkupResult) {
    again.disabled = true;
    host.appendChild(el("p", { class: "muted", role: "status", text: t("ui.checkup.loading") }));
    return;
  }

  var findings = Array.isArray(checkupResult.findings) ? checkupResult.findings : [];
  var faults = findings.filter(function (finding) { return finding.level === "fault"; }).length;
  var hints = findings.length - faults;
  host.appendChild(el("p", { class: "checkup-summary", role: "status" }, [
    faults ? el("span", { class: "badge err", text: t("ui.checkup.faults", { count: faults }) }) : null,
    hints ? el("span", { class: "badge warn", text: t("ui.checkup.hints", { count: hints }) }) : null,
    el("span", { text: t("ui.checkup.looked", { commands: Number(checkupResult.commands) || 0, triggers: Number(checkupResult.triggers) || 0 }) })
  ]));
  if (findings.length) host.appendChild(el("ul", { class: "checkup-list" }, checkupCards(findings).map(checkupCard)));
  else {
    var clean = emptyBox(t("ui.checkup.cleanTitle"), t("ui.checkup.cleanHint"));
    clean.classList.add("checkup-clean");
    clean.insertBefore(el("span", { class: "dryrun-mark is-pass", "aria-hidden": "true" }), clean.firstChild);
    host.appendChild(clean);
  }
  if (state.draft) host.appendChild(el("p", { class: "muted small", text: t("ui.checkup.draft") }));
}
