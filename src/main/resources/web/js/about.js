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

// "VelocityConduit 1.2.0-beta.12 · Velocity 3.4.0 (git-…) · Java 21.0.5 (Eclipse Adoptium)": what a bug report needs.
function aboutSummary(info) {
  var proxy = info.proxy || {}, java = info.java || {};
  return [
    (aboutText(info.name) || "VelocityConduit") + " " + aboutText(info.version),
    aboutText(proxy.name) ? aboutText(proxy.name) + " " + aboutText(proxy.version) : "",
    aboutText(java.version) ? "Java " + aboutText(java.version) + (aboutText(java.vendor) ? " (" + aboutText(java.vendor) + ")" : "") : ""
  ].filter(Boolean).join(" · ");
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
    el("span", { class: "brand-mark about-mark", "aria-hidden": "true" }),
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
    el("p", { class: "muted small", text: t("ui.about.inspired") }),
    el("p", { class: "muted small", text: t("ui.about.license") })
  ]);
  host.appendChild(el("div", { class: "about-page" }, [head, intro, versions, links, credits]));
}
