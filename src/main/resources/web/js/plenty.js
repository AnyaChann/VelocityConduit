"use strict";

// M44d: what a network with a thousand commands and triggers needs. A long list shows its first few; the whole of it opens in place,
// with a search, an order, and as many columns as there is room for, a part at a time: a page with thousands of rows gets slow.
var PLENTY_FEW = 6, PLENTY_PART = 60;
function fewOf(list, few) { var so = few || PLENTY_FEW; return list.length > so + 2 ? so : list.length; } // nothing is folded away for the sake of one or two

// "See all 40", and back
function allButton(id, count, open, onclick) {
  return el("button", { type: "button", id: id, class: "ln-more", "aria-expanded": String(open), text: open ? t("ui.plenty.fewer") : t("ui.plenty.all", { count: count }), onclick: onclick });
}

// list: what there is; draw(one): its row; words(one): what the search looks in; sorts: [[its name, compare]], where the first one is
// the order the list comes in
function plenty(list, draw, words, sorts) {
  var shown = PLENTY_PART, by = 0, folded = null;
  var grid = el("div", { class: "ln-grid" }), foot = el("div", { class: "ln-foot" }), count = el("span", { class: "ln-side", role: "status" });
  var input = el("input", { type: "search", class: "ln-find", placeholder: t("ui.plenty.find", { count: list.length }), "aria-label": t("ui.plenty.find", { count: list.length }) });
  input.addEventListener("input", function () { shown = PLENTY_PART; fill(); });
  var picks = (sorts || []).map(function (one, place) {
    return el("button", { type: "button", class: "ln-pick", "aria-pressed": String(!place), text: one[0], onclick: function () {
      by = place; shown = PLENTY_PART;
      picks.forEach(function (pick, at) { pick.setAttribute("aria-pressed", String(at === place)); });
      fill();
    } });
  });
  function fill() {
    var needle = wikiFold(input.value).trim(), found = list;
    if (needle) {
      folded = folded || list.map(function (one) { return wikiFold(words(one)); });
      found = list.filter(function (one, place) { return folded[place].indexOf(needle) >= 0; });
    }
    if (by) found = found.slice().sort(sorts[by][1]);
    grid.textContent = ""; foot.textContent = "";
    found.slice(0, shown).forEach(function (one) { grid.appendChild(draw(one)); });
    count.textContent = needle ? t("ui.plenty.found", { count: found.length }) : "";
    if (found.length > shown) foot.appendChild(el("button", { type: "button", class: "ln-more", text: t("ui.plenty.more", { more: Math.min(PLENTY_PART, found.length - shown), shown: shown, count: found.length }),
      onclick: function () { var next = shown; shown += PLENTY_PART; fill(); var way = grid.children[next] && grid.children[next].querySelector("button"); if (way) way.focus({ preventScroll: true }); } }));
    if (!found.length) grid.appendChild(el("p", { class: "ln-side", text: t("ui.plenty.none") }));
  }
  fill();
  return el("div", { class: "ln-plenty" }, [el("div", { class: "ln-tools" }, [input, count].concat(picks.length > 1 ? [el("div", { class: "ln-picks", role: "group", "aria-label": t("ui.plenty.order") }, picks)] : [])), grid, foot]);
}
// One row of it. kind: fail, warn or plain for one that is off; more: what it says when the pointer is on it
function plentyItem(kind, name, side, more) { return el("div", { class: "ln-item" + (kind ? " is-" + kind : ""), title: more || null }, [name, el("span", { class: "ln-side", text: side || "" })]); }
function byName(a, b) { return a.name < b.name ? -1 : a.name > b.name ? 1 : 0; }

// ---- how far back: one choice for all pages, remembered by this browser --------------------------------------------------------
var SPANS = { "24h": 86400000, "7d": 604800000, "30d": 2592000000 }, spanNow = "24h";
try { if (SPANS[localStorage.getItem("vc-span")]) spanNow = localStorage.getItem("vc-span"); } catch (notAllowed) { /* then it is asked again */ }
// "in the last 7 days"; or "since 3 January" when it is not known for so long, from where the numbers begin
function spanWords(since, now) {
  return since && since - (now - SPANS[spanNow]) > 3600000 ? t("ui.overview.since", { time: overviewWhen(since) }) : t("ui.span.in." + spanNow);
}
function spanPick(changed) {
  return el("div", { class: "ln-picks ln-span", role: "group", "aria-label": t("ui.span.label") }, Object.keys(SPANS).map(function (one) {
    return el("button", { type: "button", id: "span-" + one, class: "ln-pick", "aria-pressed": String(one === spanNow), text: t("ui.span." + one), onclick: function () {
      if (spanNow === one) return;
      spanNow = one;
      try { localStorage.setItem("vc-span", one); } catch (notAllowed) { /* for this visit */ }
      changed();
    } });
  }));
}
