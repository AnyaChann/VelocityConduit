"use strict";

// Page layout helpers: show/hide, reduced motion, compact layout, scrolling the detail pane, the back-to-top button and banner offsets.

function show(id) { document.getElementById(id).classList.remove("hidden"); }
function hide(id) { document.getElementById(id).classList.add("hidden"); }

// Motion and layout helpers: honour "reduce motion", and bring the detail pane into view when it is stacked below the list.
// By the settings of the computer, or by config.yaml (editor.look.animations), which speaks of Weditor itself: what it shows of the
// game, where the text moves for the players, asks systemReducesMotion.
function prefersReducedMotion() { return document.documentElement.hasAttribute("data-still") || systemReducesMotion(); }
function systemReducesMotion() { return !!(window.matchMedia && window.matchMedia("(prefers-reduced-motion: reduce)").matches); }
function scrollBehavior() { return prefersReducedMotion() ? "auto" : "smooth"; }
function isCompactLayout() { return !!(window.matchMedia && window.matchMedia("(max-width: 820px)").matches); }
// afterRender: the detail is still a short skeleton while loading, so the page cannot scroll far enough yet; scroll
// again once the definition has actually rendered (see settleDetailScroll).
// M36d: in the compact layout the list and the open definition are two screens, so the definition starts at the top
// of the page instead of being scrolled to below the list.
function scrollDetailIntoView(afterRender) {
  if (!isCompactLayout()) return;
  state.pendingDetailScroll = !!afterRender;
  syncDetailScreen();
  window.scrollTo(0, 0);
}
function settleDetailScroll() {
  if (!state.pendingDetailScroll) return;
  state.pendingDetailScroll = false;
  if (isCompactLayout()) window.scrollTo(0, 0);
}

// M36d: up to 820px wide (the bottom bar's layout) a definition opens on its own screen over the list; .has-open on
// the columns says which of the two shows (style.css), and the bar above it goes back to the list. Wider, the class
// changes nothing: the list and the definition sit side by side.
function syncDetailScreen() {
  var columns = document.querySelector(".columns");
  if (columns) columns.classList.toggle("has-open", !!state.selected);
  // the top bar's own Back arrow would be a second way back on the same screen; the bar says where it goes
  document.documentElement.classList.toggle("vc-definition-open", !!state.selected && !state.helpOpen && !state.backupsOpen && !state.configsOpen && !state.aboutOpen && !state.overviewOpen);
  var back = document.getElementById("detail-back");
  if (!back) return;
  var list = t(state.kind === "triggers" ? "nav.triggers" : "nav.commands");
  var label = document.getElementById("detail-back-label");
  if (label) label.textContent = list;
  var text = t("shell.back", { place: list });
  back.setAttribute("aria-label", text);
  back.title = text;
}

// Back to the list: the browser's own Back when the list is the screen just behind this one (it also puts the list's
// scroll back), otherwise the list of the same kind as a new screen, with the definition's row in view.
function backToList() {
  var current = typeof navEntry === "function" && window.history ? navEntry(history.state) : null;
  var prev = current && current.depth > 0 ? current.prev : null;
  if (prev && prev.section === state.kind && !prev.name && window.history && history.back) { history.back(); return; }
  var name = state.selected;
  guardUnsaved(function () {
    // a scroll still being put back from the page load would land after this one
    state.restorePageScrollY = null;
    if (typeof nav === "object") { nav.scrollSeq++; nav.restoring = false; }
    navShowDefinitions(state.kind, null);
    syncDetailScreen();
    window.scrollTo(0, 0);
    var reveal = function () {
      var row = name ? document.querySelector('#list .row[data-name="' + (window.CSS && CSS.escape ? CSS.escape(name) : name) + '"]') : null;
      if (row && row.scrollIntoView) row.scrollIntoView({ block: "center" });
    };
    if (window.requestAnimationFrame) window.requestAnimationFrame(reveal); else reveal();
  });
}
// A trigger, a command or a Wiki page can be very long, so a round button appears once the page is scrolled well past
// the top and takes the reader back. It is hidden (and out of the tab order) at the top, and the scroll honours the
// reduced-motion setting. Focus moves to the brand so a keyboard user lands at the start of the page, not nowhere.
// What else has buttons on the bottom edge, above the draft bar and the phone's nav bar: the save bars of Configs and of YAML that
// is being written, and what the review panel asks for. At the end of the page they ride up above the footer. --dock-h is how
// far the back-to-top button and the messages must rise to clear them where they actually are right now, so neither ever
// covers one of those buttons; 0 where there is none, or room below it.
var DOCK_ROOM = 100; // pixels that the button, or a message, needs below a bar
function syncDockLift() {
  var docks = document.querySelectorAll(".configs-dock, .yaml-dock, .draft-diff-panel.open .apply-actions"), lift = 0;
  if (docks.length) {
    var styles = window.getComputedStyle(document.documentElement);
    var edge = (window.innerHeight || 0) - (parseFloat(styles.getPropertyValue("--nav-bar-h")) || 0) - (parseFloat(styles.getPropertyValue("--draft-bar-h")) || 0);
    Array.prototype.forEach.call(docks, function (dock) {
      var box = dock.getBoundingClientRect();
      if (box.height && box.top < edge && edge - box.bottom < DOCK_ROOM) lift = Math.max(lift, Math.round(edge - box.top));
    });
  }
  publishSize("--dock-h", lift + "px");
}

function setupBackToTop() {
  var button = document.getElementById("back-to-top");
  if (!button) return;
  var queued = false;
  var endRoom = parseFloat(window.getComputedStyle(document.documentElement).getPropertyValue("--end-room")) || 0;
  function update() {
    queued = false;
    var far = Math.max(400, Math.round((window.innerHeight || 800) * 0.75));
    // A page that can be scrolled far enough to show the button ends with room for it (.long-page in style.css), so its
    // last field is never under it. The page's length decides, not the button: room that came with the button would move
    // the end away from someone who has just reached it. The room itself does not count: a page near the limit was
    // longer once it had been long, so after a reload the place to scroll back to was not there.
    var room = document.body.classList.contains("long-page") ? endRoom : 0;
    document.body.classList.toggle("long-page", document.documentElement.scrollHeight - room - window.innerHeight > far);
    button.classList.toggle("is-visible", (window.scrollY || document.documentElement.scrollTop || 0) > far);
    syncDockLift();
  }
  function schedule() {
    if (queued) return;
    queued = true;
    if (window.requestAnimationFrame) window.requestAnimationFrame(update); else update();
  }
  window.addEventListener("scroll", schedule, { passive: true });
  window.addEventListener("resize", schedule);
  if (window.ResizeObserver) new ResizeObserver(schedule).observe(document.querySelector("main"));
  button.addEventListener("click", function () {
    window.scrollTo({ top: 0, behavior: scrollBehavior() });
    var brand = document.querySelector(".topbar .brand");
    if (brand) {
      brand.setAttribute("tabindex", "-1");
      try { brand.focus({ preventScroll: true }); } catch (ignored) { brand.focus(); }
    }
  });
  update();
}

// The room a scrollbar takes beside the page: published while the page has none, so that nothing at the right edge moves
// when one comes (style.css, --free-lane). It is 0 where scrollbars lie over the page. Zooming changes it, so it is asked
// again with every size. What is measured does not depend on what is published: with the room or with the scrollbar the
// content is equally wide, so neither can bring the other back.
function initScrollbarLane() {
  var root = document.documentElement, probe = el("div", { class: "scrollbar-probe", "aria-hidden": "true" }, [el("div")]);
  document.body.appendChild(probe);
  function publish() {
    var lane = probe.getBoundingClientRect().width - probe.firstChild.getBoundingClientRect().width;
    publishSize("--free-lane", (window.innerWidth - root.clientWidth >= 1 ? 0 : lane) + "px");
  }
  // before the next picture is drawn, so the change is never seen
  if (window.ResizeObserver) new ResizeObserver(publish).observe(root);
  window.addEventListener("resize", publish);
  publish();
}

// The height of a bar that is shown (0 when it is not), with its fraction. offsetHeight rounds to whole CSS pixels, and
// on a scaled screen (Windows at 125, 150 or 175 %) a bar is rarely a whole number of them: the top bar is 52.67px high
// at 150 %. Published as 53, whatever sticks under it sat half a screen pixel lower on a long page than on a short one,
// so on every change of tab (short while loading, then long) the side rail moved and its icons changed size.
function barHeight(node) { return node && !node.classList.contains("hidden") ? node.getBoundingClientRect().height : 0; }

// The offline banner and the draft bar are both sticky at the top. Publish their real heights as CSS variables so the
// draft bar sits below the banner and scrolled-to content (scroll-margin) is not hidden underneath either of them.
// Whatever is written on the root is inherited by everything on the page, so the browser goes through all of it again, also
// when the value is the one that was there: with a long list that made up most of the time to open a definition.
function publishSize(name, value) { // says whether it is another one now
  var root = document.documentElement.style;
  if (root.getPropertyValue(name) === value) return false;
  root.setProperty(name, value);
  return true;
}

function syncBannerOffset() {
  var banner = document.getElementById("net-banner");
  var panel = document.getElementById("draft-panel");
  var bannerHeight = barHeight(banner);
  var sessionBannerHeight = barHeight(document.getElementById("session-banner"));
  publishSize("--net-banner-h", bannerHeight + "px");
  var moved = publishSize("--banner-h", (bannerHeight + sessionBannerHeight) + "px");
  // The sticky Explorer sits right under the sticky top bar, so it needs the bar's real height (it changes with the
  // language, the font and wrapping); a fixed guess left a few pixels of page background showing between the two.
  var topbar = document.querySelector(".topbar");
  var topbarHeight = topbar && window.getComputedStyle(topbar).position === "sticky" ? barHeight(topbar) : 0;
  moved = publishSize("--topbar-h", topbarHeight + "px") || moved;
  publishSize("--topbar-full-h", barHeight(topbar) + "px"); // also where it scrolls away with the page
  // M19a: below 820px the nav rail folds into a fixed bottom tab bar (position: fixed only in that tier); its real
  // height is published so the draft bar can dock above it instead of sharing the bottom edge, and so .workspace-main
  // and #back-to-top leave it room. At wider widths the rail is a sticky side column, not fixed, so this is 0.
  var navRail = document.querySelector(".nav-rail");
  var navBarHeight = navRail && window.getComputedStyle(navRail).position === "fixed" ? barHeight(navRail) : 0;
  publishSize("--nav-bar-h", navBarHeight + "px");
  // The draft bar lies over the bottom edge (above the nav bar on a phone); the back-to-top button sits above both.
  publishSize("--draft-bar-h", barHeight(document.getElementById("draft-panel")) + "px");
  syncDockLift();
  // The draft bar is a fixed overlay at the bottom, so it no longer offsets sticky/scroll-margin at the top.
  publishSize("--draft-h", "0px");
  document.body.classList.toggle("has-draft", !!(panel && !panel.classList.contains("hidden")));
  if (moved) drawWires(); // all of the page stands on another place, perhaps between two pixels
}
