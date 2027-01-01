"use strict";

// M43: conditions as a circuit that is a part of the line of the page. Every condition is a block on it: the line goes into it at the
// left and comes out of it at the right, and from there down into the gate of the list (all of them, or one of them). What comes out of that runs
// back under the list to the lamp at the left, and on to what is done. Inside each block, before its words, the line ends in a ring. What is
// turned round has the sign of a NOT instead: a condition in the place of its ring, and a gate under its tip. A group is the same once more,
// beside the lines that pass it. No line crosses another: the last condition goes down nearest to the words, those above it further to the right. All of it is measured in pixels of the screen (wire-sheet.js). In the definition the line of the page draws the wires
// (through, tree-wire.js); elsewhere, as in the creator of a menu, they are drawn here.

var GATE = { lane: 14, wide: 60, high: 28, pad: 8, stop: 10, lamp: 14, lead: 22 };

// The outline of a gate that looks down, from its corner
function gateShape(kind, wide, high) {
  var half = wide / 2, round = Math.min(half, Math.round(high * .6));
  function at(x, y) { return x + " " + y; }
  if (kind !== "all") {
    return "M" + at(0, 0) + "L" + at(0, high * .3) + "Q" + at(0, high * .78) + " " + at(half, high) + "Q" + at(wide, high * .78) + " " + at(wide, high * .3) + "L" + at(wide, 0) + "Q" + at(half, high * .3) + " " + at(0, 0) + "Z"
      + (kind === "xor" ? "M" + at(0, -high / 7) + "Q" + at(half, high * .3 - high / 7) + " " + at(wide, -high / 7) : ""); // exactly one: a second line before it
  }
  return "M" + at(0, 0) + "L" + at(0, high - round) + "C" + at(0, high - round * .45) + " " + at(half * .45, high) + " " + at(half, high) + "C" + at(wide - half * .45, high) + " " + at(wide, high - round * .45) + " " + at(wide, high - round) + "L" + at(wide, 0) + "Z";
}
function gateDent(kind, wide, high, at) { // how far below its edge the back of a gate lies there
  var part = at / wide;
  return kind === "all" ? 0 : Math.round(high * .3 * 2 * part * (1 - part) - (kind === "xor" ? high / 7 : 0));
}

function gateInputs(level) { return Array.prototype.slice.call(level.querySelectorAll(":scope > .gate-in > .trigger-condition-list > .trigger-condition-node")); }
function gateOf(level) { return level.querySelector(":scope > .logic-gate"); }
function gateInner(node) { return node.querySelector(":scope > .trigger-condition-group > .gate-level"); }
// The parts of a definition it belongs to, when the line of the page comes by there
function gateRail(root) { return root.closest("#stages"); }
// The ring at the head of what it is about: a branch, or the conditions of one action in its form
function gateHead(root) {
  var own = root.closest(".act-if"), way = !own && root.closest(".way-set") && root.closest(".way");
  return own ? own.previousElementSibling.querySelector(".way-dot") : way ? way.querySelector(":scope > .way-head > .way-dot") : null;
}
// Where the line comes down: that of the page, of the branch it is about, or one of its own
function gateLane(root, rail) {
  var dot = gateHead(root);
  return wireOn(dot ? wireBox(dot).left + wireRing(24) / 2 : rail ? wireBox(rail).left + 7 * wirePx.scale : wireBox(root).left + wireLen(GATE.pad));
}

// How far right the lines of a list go, and where that of each condition goes down: that of the last one nearest to the words
function gatePlan(level, lane) {
  var nodes = gateInputs(level), gate = gateOf(level), inside = nodes.map(function (node) { var inner = gateInner(node); return inner && gatePlan(inner, lane); }), least = gate ? wireLen(GATE.wide - 2 * GATE.pad) : 0;
  function span(one) { return one ? one.wide + wireLen(6) : 0; }
  var wide = (nodes.length - 1) * lane + inside.slice(1).reduce(function (sum, one) { return sum + span(one); }, 0) + (inside[0] ? inside[0].wide : 0);
  var more = nodes.length > 1 ? Math.max(0, least - wide) / (nodes.length - 1) : 0, at = 0, places = [];
  for (var i = nodes.length - 1; i >= 0; i--) { places[i] = Math.round(at); at += lane + more + span(inside[i]); }
  wide = Math.max(wide, least);
  return { nodes: nodes, gate: gate, inside: inside, places: places, wide: wide, lane: lane };
}

// held(item): whether a condition or a group holds (undefined: nobody tried), runs: the same of the whole; flow: the wires fill from above
function drawGates(root, held, runs, flow) {
  var top = root.querySelector(".gate-level");
  if (!top || !root.isConnected || !root.getBoundingClientRect().width) return;
  if (!root._sheet) root._sheet = wireSheet(root);
  if (root.firstChild !== root._sheet.svg) root.insertBefore(root._sheet.svg, root.firstChild);
  root._sheet.svg.classList.add("gate-sheet");
  fitWire();
  var L = wireLen, rail = gateRail(root), across = root.getBoundingClientRect().width, small = across < 560, thick = wirePx.thick, cut = L(6);
  root.classList.toggle("is-joined", !!rail);
  root.classList.toggle("is-narrow", small);
  root.classList.toggle("is-tight", across < 330); // in the form of an action on a phone
  // in a long list they stand closer together, and those that find no room share the last line
  var most = L(small ? 60 : 144), lane = gateLane(root, rail), plan = [GATE.lane, 10, 6].reduce(function (found, wide) { return found && found.wide <= most ? found : gatePlan(top, L(wide)); }, null), box = wireBox(root);
  var gated = plan.gate || plan.inside[0], room = gated ? Math.min((plan.gate ? plan : plan.inside[0]).wide, Math.max(most, L(GATE.wide - 2 * GATE.pad))) + L(GATE.pad) : 0, x0 = box.right - room - wirePx.thick;
  root.style.setProperty("--gate-in", wireCss(Math.max(0, lane + L(GATE.lead) - box.left)));
  root.style.setProperty("--gate-out", wireCss(room + L(gated ? GATE.pad + 12 : 18)));
  placeWire(root._sheet);
  var sheet = root._sheet, svg = sheet.svg, wires = [], taps = [];
  svg.textContent = "";
  function state(on) { return on === undefined ? "" : on ? " is-live" : " is-dead"; }
  function col(x) { return wireOn(Math.min(x, x0 + Math.max(most, L(GATE.wide)))); }
  function shape(name, points, kind, parent) { return wirePart(name, Object.assign(points, { class: kind }), parent || svg); }
  function wire(points, on, step) {
    if (rail) { wires.push({ way: points.map(function (one) { return [one[0] - box.left, one[1] - box.top]; }), on: on !== false }); if (!on) return; } // what a try found to hold shines over it
    var line = shape("path", { d: wireWay(points.map(function (one) { return [one[0] - sheet.x, one[1] - sheet.y]; })) }, "gate-wire" + state(on));
    if (on && flow) { line.setAttribute("pathLength", "1"); line.classList.add("is-flowing"); line.style.animationDelay = step * 160 + "ms"; }
  }
  // The sign of a NOT: a triangle that points where the line goes, from the middle of its back, with a circle at its tip. Returns its length
  function not(x, y, down) {
    var side = L(6), tip = L(11), size = wireRing(7), at = tip + size / 2;
    shape("path", { d: down ? "M" + -side + " 0H" + side + "L0 " + tip + "Z" : "M0 " + -side + "V" + side + "L" + tip + " 0Z", transform: "translate(" + (x - sheet.x) + " " + (y - sheet.y) + ")" }, "gate-not");
    shape("circle", { cx: x - sheet.x + (down ? 0 : at), cy: y - sheet.y + (down ? at : 0), r: (size - thick) / 2 }, "gate-not");
    return tip + size;
  }
  // A condition: the line goes in at its left, up to a ring or the sign of a NOT before its words, and comes out at its right
  function row(node, x) {
    var head = node.querySelector(":scope > .trigger-condition-node-head"), stop = head.querySelector(":scope > .line-stop"), on = held(node), own = wireBox(head);
    var asked = wireBox(head.querySelector(":scope > .select-control") || head), y = wireOn((asked.top + asked.bottom) / 2), size = wireRing(GATE.stop), start = wireOn(wireBox(stop).left);
    head.classList.toggle("is-live", on === true); head.classList.toggle("is-dead", on === false);
    if (stop.classList.contains("not-sign")) not(start, y, false);
    else {
      start += L(11) + wireRing(7) - size; // it ends where the sign would, near the words
      shape("circle", { cx: start + size / 2 - sheet.x, cy: y - sheet.y, r: (size - thick) / 2 }, "gate-ring" + state(on));
    }
    taps.push([y - box.top, start - box.left]);
    if (!rail) wire([[lane, y - cut], [lane + cut, y], [start, y]], undefined, 0);
    return { from: [[own.right, y], [x - cut, y], [x, y + cut]], x: x, on: on, step: 0 };
  }

  // A list, whose last condition goes down at x. Returns what comes out of it: the way it has begun, where it goes down and whether it holds
  function list(plan, x, node) {
    var ends = plan.nodes.map(function (node, index) { return plan.inside[index] ? list(plan.inside[index], x + plan.places[index], node) : row(node, col(x + plan.places[index])); });
    if (!plan.gate) return ends[0];
    var gate = plan.gate, kind = gate.dataset.kind, on = !ends.every(function (end) { return end.on !== undefined; }) ? undefined : kind === "all" ? ends.every(function (end) { return end.on; }) : kind === "any" ? ends.some(function (end) { return end.on; }) : ends.filter(function (end) { return end.on; }).length === 1;
    var left = col(x) - L(GATE.pad), wide = col(x + plan.wide) + L(GATE.pad) - left, high = L(GATE.high), foot = wireBox(plan.nodes[0].closest(".gate-in").querySelector(":scope > .trigger-condition-actions")), upper = Math.round(foot.bottom - L(18) - high / 2), level = wireBox(gate.parentNode), step = 0;
    ends.forEach(function (end) { step = Math.max(step, end.step); wire(end.from.concat([[end.x, upper + gateDent(kind, wide, high, end.x - left)]]), end.on, end.step); });
    gate._shape = shape("path", { d: gateShape(kind, wide, high), transform: "translate(" + (left - sheet.x) + " " + (upper - sheet.y) + ")" }, "gate-shape" + state(on));
    gate.style.left = wireCss(left - level.left); gate.style.top = wireCss(upper - level.top); gate.style.width = wireCss(wide); gate.style.height = wireCss(high);
    var centre = wireOn(left + wide / 2), low = upper + high, sign = gate.parentNode.querySelector(":scope > .not-sign");
    if (sign) { // that of a gate hangs under it
      var back = wireOn(low + L(4));
      wire([[centre, low], [centre, back]], on, step + 1);
      sign.style.left = wireCss(centre - L(11) - level.left); sign.style.top = wireCss(back - level.top);
      low = back + not(centre, back, true);
      if (node) on = held(node);
    }
    if (!node) return { from: [[centre, low]], x: centre, on: on, step: step + 1 };
    // to where the list goes down, at 45°, and level where that is far
    var far = centre - col(x), bend = Math.min(far, L(8)), out = low + L(2);
    return { from: far > 2 * bend ? [[centre, low], [centre, out], [centre - bend, out + bend], [col(x) + bend, out + bend], [col(x), out + 2 * bend]] : [[centre, low], [centre, out], [col(x), out + far]], x: col(x), on: on, step: step + 1 };
  }

  // what comes out of all runs back under the list, to the lamp
  var end = list(plan, x0, null), under = wireBox(top), low = wireOn(under.bottom - L(6)), says = root.querySelector(".gate-out"), shown = says && says.offsetHeight, on = end.on === undefined ? undefined : runs, after = low + cut;
  var joins = !!rail && !!root.closest(".act-if"); // those of one action go on beside their own line, back to that of the page (asks, tree-wire.js)
  if (joins) after = low;
  wire(end.from.concat([[end.x, low - cut], [end.x - cut, low], [lane + cut, low]], joins ? [] : [[lane, after]]), on, end.step);
  if (!rail) { // here nothing comes from above: it begins with a ring beside the first of them
    var head = gateHead(root), at = head && wireBox(head), begins = at ? wireOn((at.top + at.bottom) / 2) : wireOn(box.top + taps[0][0] - L(18)), begin = wireRing(at ? 10 : 8);
    shape("circle", { cx: lane - sheet.x, cy: begins - sheet.y, r: (begin - thick) / 2 }, "gate-ring");
    wire([[lane, begins + begin / 2], [lane, box.top + taps[taps.length - 1][0] - cut]], undefined, 0);
  }
  if (shown || !rail) {
    var size = wireRing(shown ? GATE.lamp : 10), y = shown ? wireOn(wireBox(says).top + L(18)) : after + size / 2, ring;
    if (shown) wire([[lane, after], [lane, y - size / 2]], on, end.step + 1);
    ring = shape("circle", { cx: lane - sheet.x, cy: y - sheet.y, r: (size - thick) / 2 }, "gate-lamp" + state(on));
    if (on && flow) { ring.classList.add("is-flowing"); ring.style.animationDelay = (end.step + 1) * 160 + "ms"; }
    after = y + size / 2;
  }
  // trying it hangs from the line, as a branch does
  var test = shown && says.querySelector(".trigger-condition-test"), tried = null;
  if (test && test.offsetHeight) {
    var mark = wireRing(10), line = wireOn(wireBox(test).top + L(18)), at = wireBox(says.querySelector(".trigger-condition-summary")).left + mark / 2;
    shape("circle", { cx: at - sheet.x, cy: line - sheet.y, r: (mark - thick) / 2 }, "gate-try" + state(on));
    tried = [at - mark / 2 - box.left, line - box.top];
    if (!rail) wire([[lane, line - cut], [lane + cut, line], [at - mark / 2, line]], undefined, 0);
  }
  if (!rail) { root._circuit = null; return; }
  // what the line of the page needs to know of it, from the corner of the builder
  var circuit = { x: lane - box.left, taps: taps, wires: wires, out: after - box.top, runs: on !== false, test: tried, joins: joins && cut }, words = JSON.stringify(circuit);
  if (root._circuitWords === words) return;
  root._circuitWords = words; root._circuit = circuit;
  drawStageWire(rail);
}
