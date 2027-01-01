"use strict";

// The line goes on from the tabs through the parts of a definition, from ring to ring. Where a list of actions is open it bends in at
// 45° and runs through their numbers, which are rings on it too, to the one with the plus, and back. A branch (another way to type a
// command, a subcommand, what follows a failure, one of the lists inside an action) leaves the line and hangs beside it, and what it does stands there with an icon. It is
// lit as far as something is set. Measured from the page, so it follows folding, long titles and an action being edited.
function drawStageWire(rail, moving) {
  var sheet = rail.wire;
  if (!sheet) { sheet = rail.wire = lineSheet(rail, "wire-stages"); watchWire(rail, function () { drawStageWire(rail); }); }
  if (!rail.offsetHeight) return;
  placeWire(sheet);
  var x = wireLane(sheet, rail), away = wireLen(13), round = wireRing(24), cut = wirePx.cut, lines = [], lastSet = -1, runs = false, floor = Infinity;
  function middle(node) { var own = wireBox(node); return wireOn((own.top + own.bottom) / 2 - sheet.y); }
  // What was open once keeps its size when it is folded away (Chrome), so the folds around it are asked as well
  function seen(node) {
    if (!node.offsetHeight) return false;
    for (var fold = node.parentElement.closest("details:not([open]):not(.is-shutting)"); fold; fold = fold.parentElement.closest("details:not([open]):not(.is-shutting)")) {
      if (!fold.firstElementChild.contains(node)) return false; // its summary is always there
    }
    return true;
  }
  function shown(nodes) { return Array.prototype.filter.call(nodes, seen); }
  function own(node, name) { // what stands right in it, when it is seen
    for (var one = node && node.firstElementChild; one; one = one.nextElementSibling) if (one.classList.contains(name) && seen(one)) return one;
    return null;
  }

  // While a part opens or closes (slide.js) the line goes no further down in it than to its foot, and what hangs below that is not drawn
  function within(node, draw) {
    var was = floor;
    if (node && slides.on.length) floor = Math.min(floor, wireOn(slideFloor(node) - sheet.y));
    var made = draw();
    floor = was;
    return made;
  }

  // What is drawn in one stroke: at is how far the line has come where this one begins, lit how many places of it are lit
  function stroke(at) {
    var one = { at: at, way: [], lit: 0, long: 0, rings: [] };
    one.go = function (x, y, lit) {
      y = Math.min(y, floor);
      var end = one.way[one.way.length - 1];
      if (!end || end[0] !== x || end[1] !== y) { if (end) one.long += wireLong([end, [x, y]]); one.way.push([x, y]); }
      if (lit) one.lit = one.way.length;
    };
    one.ring = function (kind, x, y, size, right) { if (y <= floor) one.rings.push({ x: x, y: y, size: size, right: right, class: kind, at: one.at + one.long }); };
    lines.push(one);
    return one;
  }
  // One that leaves it at 45° and goes on to the side
  function leave(one, x, y, to, on, lit) {
    one.go(x, y - cut, on);
    var side = stroke(one.at + one.long);
    if (y > floor) lines.pop();
    side.go(x, y - cut, lit); side.go(x + cut, y, lit); side.go(to, y, lit);
    return side;
  }

  // Down through the numbers of a list to the plus after them (add: what holds that). on: what stands in it is lit; after: so is what
  // comes after it. An open search or form is a stop that is lit, too
  function follow(one, rows, add, x, on, after) {
    rows.forEach(function (row) {
      var number = row.querySelector(":scope > .card-head > .step"), y = middle(number), search = searchIn(row);
      one.go(x, y, on);
      one.ring(on ? "is-end" : "is-plain", x, y, round, wireBox(number).right - sheet.x);
      if (search) under(one, search, x);
      asks(one, own(row, "act-form"), x, on);
      if (own(row, "ways")) fork(one, own(row, "ways"), x, on);
    });
    var plus = add && plusOf(add), y = plus && middle(plus), search = searchIn(add), lit = after || !!search || !!own(add, "act-form");
    if (!plus) return null;
    one.go(x, y, lit);
    one.ring(lit ? "is-end" : "is-plain", x, y, round);
    if (search) under(one, search, x);
    asks(one, own(add, "act-form"), x, true);
    return y;
  }
  // The conditions of one action, in its form: they stand beside the line, which goes on past them too, because what comes after the action
  // runs without them as well. What comes out of them goes back to it
  function asks(one, form, x, on) {
    if (!form) return;
    within(form, function () {
      shown(form.querySelectorAll(".act-if-label > .way-dot")).forEach(function (dot) {
        var editor = own(dot.parentNode.nextElementSibling, "trigger-condition-editor"), y = middle(dot), inner = wireOn(wireBox(dot).left - sheet.x + round / 2), side;
        if (!editor) return;
        side = leave(one, x, y, inner, on, on);
        side.ring(on ? "is-end" : "is-plain", inner, y, wireRing(10));
        through(side, editor, inner, on, x);
        if (editor._circuit) one.go(x, wireBox(editor).top - sheet.y + editor._circuit.out + cut, on);
      });
    });
  }
  function plusOf(add) { return add.querySelector(":scope > .act-plus > .btn-icon") || add; }
  function searchIn(node) { return own(node, "pick"); }
  // The line under what is typed in a search leaves it, to a small ring below the cross that closes it. In one that was just opened it
  // runs there (slidePick, pick.js)
  function under(one, search, x) { within(search.firstElementChild, function () { underIt(one, search, x); }); }
  function underIt(one, search, x) {
    var head = wireBox(search.firstElementChild), cross = wireBox(search.querySelector(".pick-close")), low = wireOn(head.bottom - sheet.y - wirePx.half), end = wireOn((cross.left + cross.right) / 2 - sheet.x), from = one.way[one.way.length - 1], side;
    if (low > floor) return;
    side = stroke(one.at + one.long);
    var way = [from, [x, low - cut], [x + cut, low], [end, low]], come = search.slide ? search.slide() : 1, run = come < 1 ? wireRun(way, Math.max(1, wireLong(way) * come)) : { way: way, ring: end };
    run.way.forEach(function (place) { side.go(place[0], place[1], true); });
    if (run.ring !== null) side.ring("is-end", run.ring, low, wireRing(10));
    search.classList.add("on-line");
    if (come < 1) runs = true;
  }
  // The line goes straight on, and each branch leaves it: to the ring at its head, down along what it does and what hangs below that, and
  // to the plus where the next one goes
  function fork(one, holder, x, on) { within(holder, function () { forkIt(one, holder, x, on); }); }
  function forkIt(one, holder, x, on) {
    shown(holder.children).forEach(function (child) {
      if (child.classList.contains("way")) { branch(one, child, x, on); return; }
      var plus = child.querySelector(":scope > .way-add > .btn-icon");
      if (!plus) return;
      var size = wireRing(18), at = wireBox(plus).left - sheet.x + round / 2, y = middle(plus);
      leave(one, x, y, at - (size - wirePx.thick) / 2, false, false);
      one.ring("is-plain", at, y, size);
    });
  }
  // Conditions are a part of the line (gates.js): it leaves for each of them, and what comes out of their last gate is where it goes on. Where a
  // try found that they do not hold it is dark from there. Returns the line that goes on
  function through(one, editor, x, on, back) { return within(editor, function () { return throughIt(one, editor, x, on, back); }); }
  function throughIt(one, editor, x, on, back) {
    var c = editor._circuit, box = wireBox(editor), left = box.left - sheet.x, top = box.top - sheet.y, finds = shown(editor.querySelectorAll(".pick"));
    if (!c) { finds.forEach(function (search) { under(one, search, x); }); return one; }
    var page = pageWire(), start = one.way[one.way.length - 1][1], begin = one.at + one.long;
    editor.classList.toggle("is-dark", !on || !lineLit(page, page.far + begin));
    function far(place) { return begin + top + place[1] - start + (place[0] - c.x) / 4; } // the light comes down in all of them at once
    c.taps.forEach(function (tap) {
      var y = top + tap[0];
      finds = finds.filter(function (search) { if (wireBox(search).top - sheet.y > y) return true; under(one, search, x); return false; });
      leave(one, x, y, left + tap[1], on, on);
    });
    finds.forEach(function (search) { under(one, search, x); });
    c.wires.forEach(function (wire) {
      if (top + wire.way[0][1] > floor) return;
      var part = stroke(far(wire.way[0]));
      wire.way.some(function (place, at) {
        var y = top + place[1], was = at && wire.way[at - 1];
        if (y <= floor) { part.go(left + place[0], y, on && wire.on); return false; }
        part.go(left + was[0] + (place[0] - was[0]) * (floor - top - was[1]) / (place[1] - was[1]), floor, on && wire.on); // cut at the foot of what is opening
        return true;
      });
    });
    var out = stroke(far([c.x, c.out]));
    if (c.joins) { // to the line they hang from
      if (top + c.out > floor) return out;
      [[x + c.joins, top + c.out], [back + cut, top + c.out], [back, top + c.out + cut]].forEach(function (place) { out.go(place[0], place[1], on && c.runs); });
      return out;
    }
    out.go(x, top + c.out, on && c.runs);
    if (c.test) leave(out, x, top + c.test[1], left + c.test[0], on && c.runs, false);
    return out;
  }
  function branch(one, way, x, on) {
    var dot = way.querySelector(":scope > .way-head > .way-dot"), y = middle(dot), inner = wireBox(dot).left - sheet.x + round / 2, side = leave(one, x, y, inner, on, on), body = own(way, "way-body"), add = own(body, "act-add"), ways = own(body, "ways");
    side.ring(on ? "is-end" : "is-plain", inner, y, wireRing(10));
    var only = shown(way.querySelectorAll(":scope > .way-set .trigger-condition-editor, :scope > .way-body > .way-set .trigger-condition-editor"))[0];
    if (only) { side = through(side, only, inner, on); if (only._circuit && !only._circuit.runs) on = false; }
    within(body && body.firstElementChild, function () { inside(side, way, body, add, ways, inner, on); });
  }
  function inside(side, way, body, add, ways, inner, on) {
    var rows = rowsOf(own(body, "blocks")), last = rows.length ? middle(rows[rows.length - 1].querySelector(":scope > .card-head")) : 0;
    rows.forEach(function (row) { // on its line are only a search that stands open in it, and the branches of an action
      if (searchIn(row)) under(side, searchIn(row), inner);
      asks(side, own(row, "act-form"), inner, on);
      if (own(row, "ways")) fork(side, own(row, "ways"), inner, on);
    });
    if (last > side.way[side.way.length - 1][1]) side.go(inner, last, on);
    if (add && searchIn(add)) under(side, searchIn(add), inner);
    else if (add) {
      var form = own(add, "act-form"), next = form ? form.querySelector(":scope > .act-head > .block-icon") : plusOf(add), box = wireBox(next), lit = on && !!form;
      leave(side, inner, middle(next), wireOn((box.left + box.right) / 2 - sheet.x - wireLen(form ? 13 : 11)), lit, lit);
      asks(side, form, inner, lit);
    }
    if (ways) fork(side, ways, inner, on);
  }
  function rowsOf(list) { return list ? shown(list.children).filter(function (row) { return row.querySelector(":scope > .card-head > .step"); }) : []; }

  var into = wireInto(sheet, x), main = stroke(0), first = main, low = -Infinity;
  rail.style.setProperty("--lane-ring", (x - round / 2 + sheet.x - wireBox(rail).left) / wirePx.scale + "px"); // where a ring on it begins (.more-plus)
  into.forEach(function (one) { main.go(one[0], one[1]); });
  if (into.length) main.ring("is-end", x, into[1][1], nodeStop(x, 0).size);
  var stages = shown(rail.children).filter(function (node) { return node.classList.contains("stage"); });
  stages.forEach(function (stage, at) { if (stage.classList.contains("is-set") || stage.classList.contains("is-warn") || stage.classList.contains("stage-more") && shown(stage.querySelectorAll(".pick")).length) lastSet = at; });
  stages.forEach(function (stage, at) {
    var plus = shown(stage.querySelectorAll(".more-plus"))[0], y = middle(plus || stage.querySelector(".stage-kicker")), set = stage.classList.contains("is-set"), wrong = stage.classList.contains("is-warn"), on = at <= lastSet, after = at < lastSet;
    main.go(x, y, on);
    main.ring(wrong ? "is-warn" : set && on ? "is-end" : "is-plain", x, y, plus ? round : wireRing(set || wrong ? 12 : 10));
    within(stage.querySelector(".stage-body"), function () { stageIn(stage, at, x, y, on, after, stages.length); });
  });
  // what stands in the body of a stage
  function stageIn(stage, at, x, y, on, after, count) {
    // one that stands in the part itself: for an event, the type of a command, a condition
    shown(stage.querySelectorAll(".stage-body .pick")).forEach(function (search) { if (!search.closest(".act-tree, .trigger-condition-editor")) under(main, search, x); });
    shown(stage.querySelectorAll(".stage-body .trigger-condition-editor")).forEach(function (editor) {
      if (editor.closest(".act-tree")) return;
      main = through(main, editor, x, on);
      if (editor._circuit && !editor._circuit.runs) { lastSet = Math.min(lastSet, at); on = after = false; }
    });
    // the console steps of a command come before the other ways to type it
    var steps = shown(stage.querySelectorAll("#nested-steps > .block-editor"))[0], tree = shown(stage.querySelectorAll(":is(#action-editor, #nested-subcommands) > .act-tree"))[0], ways = own(tree, "ways");
    if (steps) list(rowsOf(own(steps, "blocks")), shown(steps.querySelectorAll(".add-fold :is(.add-fold-summary > .btn-icon, .add-form > .form-title)"))[0], ways);
    if (tree) list(rowsOf(own(tree, "blocks")), own(tree, "act-add"), ways);
    if (ways) fork(main, ways, x, on);

    function list(rows, plus, more) {
      if (!rows.length && !plus) return;
      var first = rows.length ? rows[0].querySelector(":scope > .card-head > .step") : plusOf(plus), inner = wireBox(first).left - sheet.x + round / 2, bend = inner - x, down = Math.max(y, middle(first) - away - bend), goes = after || !!more && on;
      main.go(x, down, on); main.go(inner, down + bend, on);
      var last = follow(main, rows, plus, inner, on, goes);
      if (last === null) last = main.way[main.way.length - 1][1];
      if (at < count - 1 || more) { main.go(inner, last + away, goes); main.go(x, last + away + bend, goes); }
    }
  }
  lines.forEach(function (one) { for (var i = 0; i < one.lit; i++) low = Math.max(low, one.way[i][1]); });
  sheet.way = first.way; sheet.last = low;
  shadeDoes();
  lightTree(sheet, lines, moving);
  if (runs && !sheet.slides) sheet.slides = requestAnimationFrame(function () { sheet.slides = null; drawStageWire(rail); });
}

// As lightDoes (shell-wire.js), for a line with branches: each comes out as the light gets to where it leaves the one before
function lightTree(sheet, lines, moving) {
  var page = pageWire(), waits = page.waits, low = window.innerHeight * wirePx.scale - sheet.y, whole = 0, seen = 0, long = 0, rings = [];
  lines.forEach(function (one) {
    one.on = one.way.slice(0, one.lit); one.off = one.way.slice(Math.max(0, one.lit - 1)); one.goes = one.lit > 1 ? wireLong(one.on) : 0;
    whole = Math.max(whole, one.goes ? one.at + one.goes : 0);
    if (one.way[0] && one.way[0][1] < low) seen = Math.max(seen, one.at + Math.min(one.goes, wireSeen(sheet, one.on.length > 1 ? one.on : one.way)));
    rings = rings.concat(one.rings);
  });
  function paint(now) {
    var plain = [], lit = [], head = [];
    long = now;
    lines.forEach(function (one) {
      var gone = now === whole ? one.goes : Math.min(one.goes, now - one.at), two = gone >= one.goes ? [one.on, one.off] : gone > 0 ? wireCut(one.way, gone) : [[], one.way];
      var parts = lineParts(page, two[0], page.far + one.at);
      plain = plain.concat(parts.plain, two[1].length > 1 ? [two[1]] : []); lit = lit.concat(parts.lit); head = head.concat(parts.head);
    });
    paintWire(sheet, { plain: plain.map(wireWay).join(""), lit: lit, head: head },
      rings.map(function (one) { return one.at - one.size / 2 <= now && lineLit(page, page.far + one.at) ? one : { x: one.x, y: one.y, size: one.size, right: one.right, class: "is-plain" }; }));
  }
  page.does = function () { paint(long); }; page.whole = page.far + Math.min(whole, seen);
  runWire(sheet, waits ? 0 : whole, 0, waits ? false : moving, paint, seen);
}
