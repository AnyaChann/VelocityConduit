"use strict";

// M44d: the Links tab: who starts what, on the line of the page (lanes.js). From the top down, as it happens: what starts this
// definition, itself as a large ring, and what it starts, each with what follows from it. Read from the definitions (GET /api/links,
// one answer for the whole network, also with a thousand of them); nothing is run.

// One map for both kinds, the names as the proxy compares them: capitals do not count.
function linkKey(kind, name) { return (kind === "commands" ? "/" : "") + String(name || "").toLowerCase(); }
function linkNode(kind, one) {
  return { key: linkKey(kind, one.name), kind: kind, name: one.name, file: str(one.file, ""), enabled: one.enabled !== false, events: one.events || [], out: one.out || [] };
}
// The open definition is read from the page, where a change that has just been made is known already
function linkNodeOf(detail, kind) {
  var info = kind === "triggers" ? triggerEventInfo(detail) : { values: [] };
  return linkNode(kind, { name: detail.name, file: detail.file, enabled: !!detail.enabled, events: info.values,
    out: linkedDefinitionRefs(detail, kind).filter(function (ref) { return ref.kind === "triggers" && ref.name; }) });
}
function loadLinkNodes() {
  return api("/api/links").then(function (resp) {
    var nodes = Object.create(null);
    ["triggers", "commands"].forEach(function (kind) {
      (resp && resp[kind] || []).forEach(function (one) {
        var node = linkNode(kind, one);
        node.out = node.out.map(function (ref) { return { name: ref.name, relation: ref.relation, actionIndex: ref.action === undefined ? null : ref.action, slot: ref.slot || null }; });
        nodes[node.key] = node;
      });
    });
    return nodes;
  });
}

// Why a link would not carry a run: the proxy starts a trigger only when it is there, on, and listens to chain.
function chainBlockReason(node) {
  if (!node) return t("ui.links.missing");
  if (!node.enabled) return t("ui.chainBlockReason.disabled");
  if (!node.events.some(function (event) { return String(event).toLowerCase() === "chain"; })) return t("ui.chainBlockReason.notSetStartFrom");
  return "";
}

// The name of a trigger's failure or error list, from its key.
function slotWords(key) {
  var text = i18nLookup("registry.slot.trigger_" + key + ".label");
  return text === null ? fieldWords(key) : text;
}

// Where in the caller a link starts: one of its actions, or one in its failure or error list.
function chainLinkWords(link) {
  return link.slot ? t("ui.chain.inList", { index: link.actionIndex, list: slotWords(link.slot) }) : t("ui.flow.actionN", { index: link.actionIndex });
}
function chainEdgeLabel(edge) {
  if (edge.relation === "then") return t("ui.chain.then");
  return edge.slot ? slotWords(edge.slot) : chainLinkWords(edge);
}
// The whole story of a link, for its tooltip.
function chainEdgeSentence(edge, from) {
  if (edge.relation === "then") return t("ui.chain.startsAfter", { from: from });
  return t(edge.relation === "run_random" ? "ui.chain.startsAtRandom" : "ui.chain.startsAt", { step: chainLinkWords(edge), from: from });
}
function linkName(node) { return (node.kind === "commands" ? "/" : "") + node.name; }

// What one starts and what starts it, each once; those that are off come last.
function linksFrom(nodes, key) {
  var seen = Object.create(null);
  return !nodes[key] ? [] : nodes[key].out.filter(function (ref) { var to = linkKey("triggers", ref.name); return seen[to] ? false : (seen[to] = true); })
    .map(function (ref) { return Object.assign({ from: key, to: linkKey("triggers", ref.name) }, ref); });
}
function linksInto(nodes, key) {
  var into = nodes.into, seen = Object.create(null);
  if (!into) { // of everything at once: asked one by one it would be a thousand times a thousand
    into = Object.create(null);
    Object.keys(nodes).forEach(function (from) { nodes[from].out.forEach(function (ref) { var to = linkKey("triggers", ref.name); (into[to] = into[to] || []).push(Object.assign({ from: from, to: to }, ref)); }); });
    Object.defineProperty(nodes, "into", { value: into, configurable: true }); // not one of the nodes
  }
  var list = (into[key] || []).filter(function (edge) { return edge.from !== key && !seen[edge.from] && (seen[edge.from] = true); });
  return list.filter(function (edge) { return nodes[edge.from].enabled; }).concat(list.filter(function (edge) { return !nodes[edge.from].enabled; }));
}
// Who starts a trigger, when that is known: for its first stage and for its dry run
function linkCallers(name) { var nodes = state.linkNodes; return nodes ? linksInto(nodes, linkKey("triggers", name)).map(function (edge) { return { node: nodes[edge.from], edge: edge }; }) : []; }

// Runs when a definition is opened, or changed. The others are asked for again only when they may have changed: a draft of this
// one is known from the page.
function linksAsOf(kind, name) {
  var draft = state.draft;
  if (!draft) return "none";
  return draft.kind + "s" === kind && linkKey(kind, draft.name) === linkKey(kind, name) ? "own" : [draft.kind, draft.name, draft.revision].join("|");
}
function renderLinks() {
  var host = document.getElementById("links-host"), detail = state.detail, kind = state.kind, sequence = state.detailSeq;
  if (!host || !detail) return;
  var asOf = linksAsOf(kind, detail.name), cache = state.linkCache;
  if (cache) {
    drawLinks(host, detail, kind, cache.nodes);
    if (cache.asOf === asOf) return;
  } else if (!host.firstChild) host.appendChild(el("p", { class: "muted small", text: t("ui.links.loading") }));
  if (state.linksLoading === asOf) return;
  state.linksLoading = asOf;
  // Another one may have been opened meanwhile, and waited for this answer
  function still() {
    if (sequence === state.detailSeq && host.isConnected) return true;
    renderLinks();
    return false;
  }
  loadLinkNodes().then(function (nodes) {
    state.linksLoading = null;
    state.linkCache = { asOf: asOf, nodes: nodes };
    if (still()) drawLinks(host, detail, kind, nodes);
  }, function () {
    state.linksLoading = null;
    if (still() && !state.linkCache) { host.textContent = ""; host.appendChild(el("p", { class: "error small", text: t("ui.links.failed") })); }
  });
}

var linksOpen = { of: null, side: null }; // the whole list that is open, and of whom
function drawLinks(host, detail, kind, nodes) {
  var key = linkKey(kind, detail.name), me = nodes[key] = linkNodeOf(detail, kind), told = Object.create(null), isCommand = kind === "commands";
  Object.defineProperty(nodes, "into", { value: null, configurable: true });
  if (linksOpen.of !== key) linksOpen = { of: key, side: null };
  state.linkNodes = nodes;
  renderFlow(); renderDryRunCallers(detail);

  function go(node, title) { return laneName(linkName(node), function () { navigateToDefinition(node.kind, node.name); }, { title: title }); }
  // of a trigger that is named and not there, its name and what is the matter
  function target(edge, title) { var node = nodes[edge.to]; return node ? go(node, title) : laneName(edge.name); }
  // So many of a long list as stops, and one more that opens all of it in place
  function some(list, side, draw, item, words) {
    var few = fewOf(list, 5), open = linksOpen.side === side, stops = list.slice(0, few).map(draw);
    if (few < list.length) stops.push(laneStop(knot("plain", "s"), [allButton("links-all-" + side, list.length, open, function () {
      linksOpen.side = open ? null : side; drawLinks(host, detail, kind, nodes);
      var again = document.getElementById("links-all-" + side); if (again) again.focus({ preventScroll: true });
    })], open ? [plenty(list, item, words, [[t("ui.links.inFiles")], [t("ui.plenty.byName"), function (a, b) { return words(a).localeCompare(words(b)); }]])] : null, { class: "ln-rest" }));
    return stops;
  }
  // The rest of a list further in is where that one is open
  function rest(count, node) {
    var words = t("ui.links.rest", { count: count, name: linkName(node) });
    return laneStop(knot("plain", "s"), [el("button", { type: "button", class: "ln-more", text: words, onclick: function () { navigateToDefinition(node.kind, node.name); } })]);
  }
  function note(words, warns, title) { return el("span", { class: "ln-note" + (warns ? " is-warn" : ""), text: words, title: title || null }); }

  function effect(edge, depth) {
    var node = nodes[edge.to], no = chainBlockReason(node), again = told[edge.to], follow = [];
    if (!again && node && depth < 5) { told[edge.to] = true; follow = linksFrom(nodes, edge.to); }
    var few = fewOf(follow, depth ? 3 : 4), rows = follow.slice(0, few).map(function (one) { return effect(one, depth + 1); });
    if (few < follow.length) rows.push(rest(follow.length, node));
    return laneStop(knot(no ? "warn" : "end"), [target(edge, chainEdgeSentence(edge, linkName(nodes[edge.from]))), el("span", { class: "ln-side", text: chainEdgeLabel(edge) }),
      edge.relation === "run_random" ? note(t("ui.links.random")) : null, no ? note(node ? t("ui.links.wont") + ": " + no : no, true) : null, again && follow.length === 0 && linksFrom(nodes, edge.to).length ? note(t("ui.links.above")) : null],
      rows.length ? [lane("off", rows)] : null, { class: "ln-link" });
  }
  function cause(edge, depth, seen) {
    var node = nodes[edge.from], above = !seen[edge.from] && depth < 4 ? (seen[edge.from] = true, linksInto(nodes, edge.from)) : [], few = fewOf(above, 2);
    var rows = above.slice(0, few).map(function (one) { return cause(one, depth + 1, seen); });
    if (few < above.length) rows.push(rest(above.length, node));
    var no = node.enabled && nodes[edge.to].enabled ? chainBlockReason(nodes[edge.to]) : ""; // it is called and does not listen
    return laneStop(knot(no ? "warn" : node.enabled ? "end" : "plain"), [go(node, chainEdgeSentence(edge, linkName(node))), el("span", { class: "ln-side", text: chainEdgeLabel(edge) }),
      no ? note(t("ui.links.deaf", { name: nodes[edge.to].name }), true) : node.enabled ? null : note(t("ui.links.off"), true)], rows.length ? [lane("off", rows)] : null, { class: "ln-link" });
  }
  function caption(words, count) { return el("p", { class: "ln-caption", text: count > PLENTY_FEW + 2 ? words + " \u00B7 " + formatNumber(count) : words }); }

  var into = linksInto(nodes, key), after = linksFrom(nodes, key).filter(function (edge) { return edge.to !== key; }), seen = Object.create(null), stops = [];
  told[key] = seen[key] = true;
  if (!isCommand) {
    var starts = me.events.filter(function (event) { return event !== "chain" && event !== "manual"; }).map(function (event) {
      return laneStop(knot("end"), [laneName(typeFullName(event, "triggers")), el("span", { class: "ln-side", text: t("ui.links.event") })], null, { class: "ln-link" });
    }).concat(some(into, "in", function (edge) { return cause(edge, 0, seen); },
      function (edge) { var node = nodes[edge.from]; return plentyItem(node.enabled ? null : "plain", go(node, chainEdgeSentence(edge, linkName(node))), chainEdgeLabel(edge)); },
      function (edge) { return linkName(nodes[edge.from]); }));
    stops.push(laneStop(knot("plain", "s"), [caption(t("ui.links.starts"), into.length)], [starts.length ? lane("join", starts) : el("p", { class: "ln-side", text: t("ui.links.startsNone") })],
      { id: "links-in", class: "ln-causes", "data-goes": "" }));
  }
  var effects = some(after, "out", function (edge) { return effect(edge, 0); }, function (edge) {
    var no = chainBlockReason(nodes[edge.to]);
    return plentyItem(no ? "warn" : null, target(edge, no || chainEdgeSentence(edge, linkName(me))), chainEdgeLabel(edge));
  }, function (edge) { return edge.name; });
  var tools = el("div", { class: "ln-buttons" }, [
    state.canEdit && detail.canEditHere !== false ? withIcon(el("button", { type: "button", id: "links-add", class: "link page-tool", text: t(isCommand ? "ui.links.addFirst" : "ui.links.add"),
      onclick: function () { showDetailTab("does", true); showDoesView(false, true); var tab = document.getElementById("detail-tab-does"); if (tab) tab.focus(); } }), "plus") : null,
    withIcon(el("button", { type: "button", class: "link page-tool", text: t("ui.links.how"), onclick: function () { openWikiReference("chains"); } }), "book")
  ]);
  var itself = t(isCommand ? "ui.links.thisCommand" : "ui.links.thisTrigger");
  stops.push(laneStop(knot("end", "xl", knotIcon(isCommand ? "command" : "bolt")), [el("strong", { text: linkName(me) }), el("span", { class: "ln-side", text: me.enabled ? itself : itself + " \u00B7 " + t("ui.links.off") })],
    [caption(t("ui.links.does"), after.length), effects.length ? lane("off", effects) : el("p", { class: "ln-side", text: t("ui.links.doesNone") }), tools], { id: "links-out", class: "ln-self" }));
  host.textContent = "";
  host.appendChild(lane("through", stops, effects.length ? null : { "data-open": "96" }));
  drawTabLanes();
}
