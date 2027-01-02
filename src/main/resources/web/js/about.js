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

  // one that copies, and says so for a moment
  function copies(button, label, what, failed) {
    withIcon(button, "copy");
    button.addEventListener("click", function () {
      var done = function () { setButtonLabel(button, t("ui.about.copied")); button.title = t("ui.about.copied"); setTimeout(function () { setButtonLabel(button, label); button.title = label; }, 1600); };
      if (navigator.clipboard && navigator.clipboard.writeText) navigator.clipboard.writeText(what()).then(done, failed); else failed();
    });
    return button;
  }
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

  var line = function () { return aboutSummary(info); };
  var copyButton = copies(el("button", { type: "button", class: "link page-tool is-icon about-copy", title: t("ui.about.copy"), text: t("ui.about.copy") }), t("ui.about.copy"), line, function () { toast(line(), "info"); });
  function fact(label, value) { return value ? laneStop(knot("end", "s"), [el("span", { class: "ln-name", text: label }), el("code", { text: value })], null, { class: "ln-row about-fact" }) : null; }
  function part(id, title, tool, content) { return laneStop(knot("end"), [], [el("h3", { id: id }, [title, tool])].concat(content), { class: "ln-col" }); }
  var versions = part("about-versions", t("ui.about.versions"), copyButton, [lane("off", [
    fact(t("ui.about.plugin"), version),
    fact(t("ui.about.proxy"), [aboutText(proxy.name), aboutText(proxy.version)].filter(Boolean).join(" ")),
    fact(t("ui.about.java"), aboutText(java.version) + (aboutText(java.vendor) ? " · " + aboutText(java.vendor) : ""))
  ])]);

  // Report a bug: a new issue with the environment already filled in, or the same report copied for another channel.
  var bugCopy = copies(el("button", { type: "button", class: "link page-tool about-bug-copy", text: t("ui.about.bugCopy") }), t("ui.about.bugCopy"), function () { return aboutBugReport(info); }, function () { toast(t("ui.about.bugCopyFailed"), "error"); });
  var bugOpen = url ? withIcon(el("a", { class: "link page-tool about-bug-open", target: "_blank", rel: "noopener noreferrer",
    href: aboutIssueUrl(url, aboutBugReport(info)), text: t("ui.about.bugOpen") }), "chain") : null;
  var bug = part("about-bug", t("ui.about.bug"), null, [el("p", { class: "ln-side", text: url ? t("ui.about.bugIntro") : t("ui.about.bugIntroCopy") }), el("div", { class: "ln-buttons" }, [bugOpen, bugCopy])]);

  function way(label, href) {
    var link = el("a", Object.assign({ class: "ln-name", href: href || "#", text: label }, href ? { target: "_blank", rel: "noopener noreferrer" } : {}));
    if (!href) link.addEventListener("click", function (event) { event.preventDefault(); showHelp(); });
    return laneStop(knot("end", "s"), [link], null, { class: "ln-row" });
  }
  var links = part("about-links", t("ui.about.links"), null, [lane("off", [way(t("ui.about.wiki")), url ? way(t("ui.about.releases"), url + "/releases") : null, url ? way(t("ui.about.source"), url) : null])]);
  var authors = Array.isArray(info.authors) ? info.authors.filter(function (a) { return typeof a === "string" && a; }) : [];
  var credits = el("div", { class: "about-credits" }, [
    authors.length ? el("p", { text: t("ui.about.madeBy", { authors: authors.join(", ") }) }) : null,
    el("p", { text: t("ui.about.withClaude") }), el("p", { text: t("ui.about.inspired") }), el("p", { text: t("ui.about.license") })
  ]);
  host.appendChild(lane("through", [
    laneStop(knot("end"), [head], [el("p", { class: "about-tagline", text: t("ui.about.tagline") }), info.prerelease ? el("p", { class: "ln-side", text: t("ui.about.prereleaseNote") }) : null,
      lane("row", [versions, links, bug], { class: "ln-stations is-three" })], { class: "ln-first" }),
    laneStop(knot("end"), [credits])
  ], { class: "ln-page about-page" }));
  drawMark(document.getElementById("about-mark"));
  drawPageLanes();
}
