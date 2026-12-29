"use strict";

// The About tab: what VelocityConduit is, the version (and whether it is a pre-release), the proxy and Java it runs on,
// with a one-line copy of all three for a bug report, links and credits. Read from GET /api/about, once per session.

var aboutInfo = null;

function showAbout() {
  if (!state.session) return;
  state.navigationSeq++;
  if (state.helpOpen) hideHelp();
  if (state.backupsOpen) hideBackups();
  if (state.configsOpen) hideConfigs();
  if (state.overviewOpen) hideOverview();
  hideReview();
  state.aboutOpen = true;
  syncWorkspaceTabs();
  updateAddButton();
  saveWorkspace();
  var host = document.getElementById("about-host");
  if (!host) return;
  host.classList.remove("hidden");
  hideColumns(true);
  if (aboutInfo) { renderAbout(); return; }
  host.textContent = "";
  host.appendChild(el("p", { class: "muted", role: "status", text: t("ui.about.loading") }));
  api("/api/about").then(function (info) {
    aboutInfo = info && typeof info === "object" ? info : {};
    if (state.aboutOpen) renderAbout();
  }).catch(function (error) {
    if (!state.aboutOpen) return;
    host.textContent = "";
    host.appendChild(errorBox(t("ui.about.failed") + (error && error.message ? " " + error.message : ""), showAbout));
  });
}

function hideAbout() {
  state.aboutOpen = false;
  syncWorkspaceTabs();
  updateAddButton();
  var host = document.getElementById("about-host");
  if (host) { host.classList.add("hidden"); host.textContent = ""; }
  hideColumns(false);
  saveWorkspace();
}

function aboutText(value) { return typeof value === "string" ? value : ""; }

// "VelocityConduit 1.8.0 · Velocity 3.4.0 (git-…) · Java 21.0.5 (Eclipse Adoptium)": what a bug report needs.
function aboutSummary(info) {
  var proxy = info.proxy || {}, java = info.java || {};
  return [
    (aboutText(info.name) || "VelocityConduit") + " " + aboutText(info.version),
    aboutText(proxy.name) ? aboutText(proxy.name) + " " + aboutText(proxy.version) : "",
    aboutText(java.version) ? "Java " + aboutText(java.version) + (aboutText(java.vendor) ? " (" + aboutText(java.vendor) + ")" : "") : ""
  ].filter(Boolean).join(" · ");
}

// The body of a bug report: the project's own template (.github/ISSUE_TEMPLATE/bug_report.md) with the environment filled
// in. It stays in English, the language of the issue tracker, whatever the page's language. Nothing is sent from here:
// the report is opened in a new tab or copied, and the reader decides what to submit.
function aboutBugReport(info) {
  var proxy = info.proxy || {}, java = info.java || {};
  var connection = state.session && state.session.connection ? state.session.connection.via : "";
  return [
    "## Describe the bug",
    "",
    "<!-- What happened, and what did you expect instead? -->",
    "",
    "## Steps to reproduce",
    "",
    "1.",
    "2.",
    "3.",
    "",
    "## Environment",
    "",
    "- VelocityConduit version: " + aboutText(info.version) + (info.prerelease ? " (pre-release)" : ""),
    "- Velocity version: " + [aboutText(proxy.name), aboutText(proxy.version)].filter(Boolean).join(" "),
    "- Java version: " + aboutText(java.version) + (aboutText(java.vendor) ? " (" + aboutText(java.vendor) + ")" : ""),
    "- Weditor: " + (connection === "relay" ? "through the relay" : connection === "local" ? "this proxy's listener" : "-")
      + ", interface language " + I18N.locale,
    "- Browser: " + String(navigator.userAgent || "-").slice(0, 300),
    "- Relevant `config.yaml` / command / trigger YAML (if applicable):",
    "",
    "## Logs",
    "",
    "<!-- Paste relevant proxy console output or `/velocityconduit debug` output. -->",
    ""
  ].join("\n");
}

function aboutIssueUrl(url, body) {
  return url + "/issues/new?labels=bug&body=" + encodeURIComponent(body);
}

function renderAbout() {
  var host = document.getElementById("about-host");
  if (!host || !state.aboutOpen) return;
  var info = aboutInfo || {};
  var proxy = info.proxy || {}, java = info.java || {};
  var version = aboutText(info.version);
  var url = /^https:\/\//.test(aboutText(info.url)) ? info.url : "";
  host.textContent = "";

  var head = el("header", { class: "about-head" }, [
    el("span", { id: "about-mark", class: "brand-mark about-mark", "aria-hidden": "true" }),
    el("div", { class: "about-title" }, [
      el("h2", { text: aboutText(info.name) || "VelocityConduit" }),
      el("p", { class: "about-version" }, [
        el("code", { text: version }),
        el("span", { class: "badge " + (info.prerelease ? "warn" : "ok"), text: info.prerelease ? t("ui.about.prerelease") : t("ui.about.release") })
      ])
    ])
  ]);
  var intro = el("section", { class: "about-section" }, [
    el("p", { class: "about-tagline", text: t("ui.about.tagline") }),
    info.prerelease ? el("p", { class: "muted small", text: t("ui.about.prereleaseNote") }) : null
  ]);

  var copyButton = withIcon(el("button", { type: "button", class: "link about-copy", text: t("ui.about.copy") }), "copy");
  copyButton.addEventListener("click", function () {
    var line = aboutSummary(info);
    var done = function () { setButtonLabel(copyButton, t("ui.about.copied")); setTimeout(function () { setButtonLabel(copyButton, t("ui.about.copy")); }, 1600); };
    if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(line).then(done, function () { toast(line, "info"); });
    else toast(line, "info");
  });
  var row = function (label, value) { return value ? [el("dt", { text: label }), el("dd", {}, [el("code", { text: value })])] : []; };
  var versions = el("section", { class: "about-section", "aria-labelledby": "about-versions" }, [
    el("div", { class: "about-section-head" }, [el("h3", { id: "about-versions", text: t("ui.about.versions") }), copyButton]),
    el("dl", { class: "about-facts" }, [].concat(
      row(t("ui.about.plugin"), version),
      row(t("ui.about.proxy"), [aboutText(proxy.name), aboutText(proxy.version)].filter(Boolean).join(" ")),
      row(t("ui.about.java"), aboutText(java.version) + (aboutText(java.vendor) ? " · " + aboutText(java.vendor) : ""))
    ))
  ]);

  // Report a bug: a new issue with the environment already filled in, or the same report copied for another channel.
  var bugCopy = withIcon(el("button", { type: "button", class: "link about-bug-copy", text: t("ui.about.bugCopy") }), "copy");
  bugCopy.addEventListener("click", function () {
    var report = aboutBugReport(info);
    var done = function () { setButtonLabel(bugCopy, t("ui.about.copied")); setTimeout(function () { setButtonLabel(bugCopy, t("ui.about.bugCopy")); }, 1600); };
    if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(report).then(done, function () { toast(t("ui.about.bugCopyFailed"), "error"); });
    else toast(t("ui.about.bugCopyFailed"), "error");
  });
  var bugOpen = url ? el("a", { class: "primary about-bug-open", target: "_blank", rel: "noopener noreferrer",
    href: aboutIssueUrl(url, aboutBugReport(info)), text: t("ui.about.bugOpen") }) : null;
  var bug = el("section", { class: "about-section", "aria-labelledby": "about-bug" }, [
    el("h3", { id: "about-bug", text: t("ui.about.bug") }),
    el("p", { class: "muted", text: url ? t("ui.about.bugIntro") : t("ui.about.bugIntroCopy") }),
    el("div", { class: "about-bug-actions" }, [bugOpen, bugCopy])
  ]);

  var wikiLink = el("a", { href: "#", text: t("ui.about.wiki") });
  wikiLink.addEventListener("click", function (event) { event.preventDefault(); showHelp(); });
  var links = el("section", { class: "about-section", "aria-labelledby": "about-links" }, [
    el("h3", { id: "about-links", text: t("ui.about.links") }),
    el("ul", { class: "about-links" }, [
      el("li", {}, [wikiLink]),
      url ? el("li", {}, [el("a", { href: url + "/releases", target: "_blank", rel: "noopener noreferrer", text: t("ui.about.releases") })]) : null,
      url ? el("li", {}, [el("a", { href: url, target: "_blank", rel: "noopener noreferrer", text: t("ui.about.source") })]) : null
    ])
  ]);
  var authors = Array.isArray(info.authors) ? info.authors.filter(function (a) { return typeof a === "string" && a; }) : [];
  var credits = el("section", { class: "about-section about-credits" }, [
    authors.length ? el("p", { text: t("ui.about.madeBy", { authors: authors.join(", ") }) }) : null,
    el("p", { text: t("ui.about.withClaude") }),
    el("p", { class: "muted small", text: t("ui.about.inspired") }),
    el("p", { class: "muted small", text: t("ui.about.license") })
  ]);
  host.appendChild(el("div", { class: "about-page" }, [head, intro, versions, bug, links, credits]));
  drawMark(document.getElementById("about-mark"));
}
