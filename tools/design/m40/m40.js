"use strict";

// M40 mockup, on top of the real Weditor page: More options and the YAML tab. (The start page, the panel
// after Save, Show me and the text tools were part of it until they were built: js/start.js, js/show.js and js/text-tools.js.) It wraps the page's own
// functions and uses its controls, colours and previews.
(function () {
  var narrow = window.matchMedia("(max-width: 820px)");

  function words() { return window.M40_WORDS[I18N.locale === "vi" ? "vi" : "en"]; }
  function fill(text, params) { return String(text).replace(/\{(\w+)\}/g, function (all, key) { return params && params[key] !== undefined ? params[key] : all; }); }
  function w(path, params) { return fill(path.split(".").reduce(function (at, key) { return at[key]; }, words()), params); }
  function stored(key) { try { return localStorage.getItem(key); } catch (ignored) { return null; } }
  function store(key, value) { try { localStorage.setItem(key, value); } catch (ignored) { /* private window */ } }
  function after(name, then) {
    var before = window[name];
    window[name] = function () { var out = before.apply(this, arguments); then.apply(this, arguments); return out; };
  }

  // ---- a small panel under a button: closed by Escape, a click elsewhere or a second press -----------------------------
  var openPop = null;
  function pop(anchor, label, content, onOpen) {
    if (openPop) { var same = openPop.anchor === anchor; openPop.close(); if (same) return null; }
    var panel = el("div", { class: "m40-pop", role: "dialog", "aria-label": label }, content);
    document.body.appendChild(panel);
    function place() {
      if (!anchor.isConnected) { close(); return; }
      var box = anchor.getBoundingClientRect(), height = panel.offsetHeight, room = window.innerHeight - box.bottom - 12;
      var up = room < height && box.top > room;
      panel.style.top = Math.max(8, up ? box.top - height - 6 : Math.min(box.bottom + 6, window.innerHeight - height - 8)) + "px";
      panel.style.left = Math.max(8, Math.min(box.left, document.body.clientWidth - panel.offsetWidth - 8)) + "px";
    }
    function outside(event) { if (!panel.contains(event.target) && !anchor.contains(event.target)) close(); }
    function key(event) {
      if (event.key === "Escape") { event.preventDefault(); event.stopImmediatePropagation(); close(true); return; }
      if (event.key === "Tab" && panel.contains(document.activeElement)) { event.stopImmediatePropagation(); keepTabInside(panel, event); }
    }
    function close(back) {
      if (openPop !== me) return;
      openPop = null;
      document.removeEventListener("mousedown", outside, true);
      document.removeEventListener("keydown", key, true);
      window.removeEventListener("resize", place);
      window.removeEventListener("scroll", place, true);
      anchor.setAttribute("aria-expanded", "false");
      panel.remove();
      if (back && anchor.isConnected) anchor.focus({ preventScroll: true });
    }
    var me = openPop = { anchor: anchor, close: close, place: place, panel: panel };
    anchor.setAttribute("aria-expanded", "true");
    document.addEventListener("mousedown", outside, true);
    document.addEventListener("keydown", key, true);
    window.addEventListener("resize", place);
    window.addEventListener("scroll", place, true);
    place();
    if (onOpen) onOpen(panel); else { var first = panel.querySelector("button, input"); if (first) first.focus({ preventScroll: true }); }
    return me;
  }

  // ---- M40d: More options, and the definition as YAML ------------------------------------------------------------------------
  var opened = {}; // the parts someone asked for, by definition
  function always() { return stored("m40-always") === "1"; }
  function hasValue(value) { return Array.isArray(value) ? value.length > 0 : !(value === undefined || value === null || value === false || value === ""); }
  function plainName(text) { return text.replace(/\s*\([^)]*\)\s*$/, "").trim(); } // without "(optional)"
  function partsHere() {
    var d = state.detail, list = [];
    if (state.kind === "triggers" && d.trigger) {
      Array.prototype.forEach.call(document.querySelectorAll("#trigger-settings details.trigger-settings-advanced"), function (fold) {
        var limits = !!fold.querySelector("[id^=trigger-field-cooldown], [id^=trigger-field-once], [id^=trigger-field-max]");
        var keys = limits ? ["cooldown", "once", "max_times"] : ["conditions", "proxy_conditions"];
        list.push({ id: limits ? "limits" : "conditions", name: plainName(fold.querySelector("summary").textContent), nodes: [fold], used: keys.some(function (key) { return hasValue(triggerFieldValue(d.trigger, key)); }), reveal: function () { fold.open = true; } });
      });
      ["on_failure", "on_error"].forEach(function (slot) {
        var tab = document.getElementById("action-slot-tab-" + slot);
        if (tab) list.push({ id: slot, name: plainName(tab.textContent), nodes: [tab], used: hasValue(triggerFieldValue(d.trigger, slot)) || currentActionSlot() === slot, reveal: function () { tab.click(); } });
      });
      var stage = document.getElementById("stage-after");
      if (stage) list.push({ id: "then", name: stage.querySelector(".stage-kicker").textContent, nodes: [stage], used: hasValue(triggerFieldValue(d.trigger, "then")), reveal: function () { stageSetOpen(stage, true); } });
      list.sort(function (a, b) { return a.id === "conditions" ? -1 : b.id === "conditions" ? 1 : 0; });
    }
    if (state.kind === "commands" && d.form) {
      (d.form.fields || []).forEach(function (spec) {
        var control = document.getElementById("field-" + spec.key), box = control && control.closest(".field-control");
        if (!box || spec.required || spec.key === "type" || !words().parts[spec.key]) return;
        list.push({ id: spec.key, name: box.previousElementSibling.textContent, nodes: [box, box.previousElementSibling], used: hasValue(spec.value) || hasValue(control.value), reveal: function () { } });
      });
      var subs = document.getElementById("sub-fold");
      if (subs) list.push({ id: "subs", name: subs.querySelector(".stage-kicker").textContent, nodes: [subs], used: !subs.classList.contains("is-unset"), reveal: function () { stageSetOpen(subs, true); } });
    }
    return list;
  }
  function arrange() {
    var stages = document.getElementById("stages"), old = document.getElementById("m40-more");
    if (!stages || !state.detail) { if (old) old.remove(); return; }
    var key = state.kind + ":" + state.detail.name, asked = opened[key] = opened[key] || {}, all = always(), hidden = [];
    var parts = partsHere();
    parts.forEach(function (part) {
      if (part.used) asked[part.id] = true; // emptied by hand: it stays until the page is opened again
      var away = !all && !asked[part.id];
      part.nodes.forEach(function (node) { node.classList.toggle("m40-away", away); });
      if (away) hidden.push(part);
    });
    var tabs = document.getElementById("action-slot-tabs");
    if (tabs) {
      var alone = !tabs.querySelector("#action-slot-tab-on_failure:not(.m40-away), #action-slot-tab-on_error:not(.m40-away)");
      tabs.classList.toggle("m40-away", alone);
      document.getElementById("action-slot-help").classList.toggle("m40-away", alone);
    }
    var signature = key + I18N.locale + all + hidden.map(function (part) { return part.id; }).join();
    if (old && old.m40 === signature && stages.lastElementChild === old) return;
    var focusInside = old && old.contains(document.activeElement);
    if (old) old.remove();
    if (!parts.length) return;
    var isOpen = stored("m40-more-open") === "1";
    var head = el("button", { type: "button", class: "stage-head", "aria-controls": "m40-more-body", "aria-expanded": String(isOpen) }, [
      el("span", { class: "stage-kicker", text: w("moreTitle") }),
      el("span", { class: "stage-detail", text: hidden.map(function (part) { return part.name; }).join(" · ") }), el("span", { class: "stage-chevron", "aria-hidden": "true" })
    ]);
    var body = el("div", { class: "stage-body", id: "m40-more-body", hidden: !isOpen }, [
      hidden.length ? el("div", { class: "m40-parts" }, hidden.map(function (part) {
        return el("button", { type: "button", class: "m40-part", "data-part": part.id, onclick: function () {
          asked[part.id] = true;
          part.nodes.forEach(function (node) { node.classList.remove("m40-away"); });
          part.reveal();
          arrange();
          var target = part.nodes[0];
          target.scrollIntoView({ block: "center", behavior: scrollBehavior() });
          var focus = target.matches("button") ? target : target.querySelector(".stage-body input, input, textarea, button:not(.stage-head), summary");
          if (focus) focus.focus({ preventScroll: true });
          target.classList.add("m40-found");
          setTimeout(function () { target.classList.remove("m40-found"); }, 1400);
        } }, [el("span", { class: "m40-part-text" }, [el("span", { class: "m40-part-name", text: part.name }), el("span", { class: "m40-part-desc", text: w("parts." + part.id) })]),
          el("span", { class: "m40-part-add" }, [explorerActionIcon("plus"), el("span", { text: w("moreAdd") })])]);
      })) : null,
      el("div", { class: "m40-always" }, [el("button", { type: "button", role: "switch", class: "switch" + (all ? " on" : ""), "aria-checked": String(all), id: "m40-always", onclick: function () { store("m40-always", all ? "0" : "1"); arrange(); } },
        [el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })]), el("span", { class: "switch-label", text: w("moreAlways") })])])
    ]);
    var root = el("section", { id: "m40-more", class: "stage m40-more" + (isOpen ? "" : " is-collapsed") }, [el("div", { class: "stage-card" }, [head, body])]);
    head.addEventListener("click", function () {
      var open = body.hidden;
      body.hidden = !open;
      root.classList.toggle("is-collapsed", !open);
      head.setAttribute("aria-expanded", String(open));
      store("m40-more-open", open ? "1" : "0");
    });
    root.m40 = signature;
    stages.appendChild(root);
    if (focusInside) { var back = document.getElementById("m40-always"); if (back) back.focus({ preventScroll: true }); }
  }

  var plainT = window.t;
  window.t = function (key, params) { return key === "m40.yaml" ? w("yaml") : plainT(key, params); };
  DETAIL_TABS.commands.push(["yaml", "m40.yaml"]);
  DETAIL_TABS.triggers.push(["yaml", "m40.yaml"]);
  function yamlLine(line) {
    var found = /^(\s*(?:- )?)([\w-]+)(:)(.*)$/.exec(line);
    if (!found) return el("span", { text: line + "\n" });
    return el("span", null, [document.createTextNode(found[1]), el("b", { text: found[2] }), document.createTextNode(found[3] + found[4] + "\n")]);
  }
  function drawYaml() {
    var panel = document.getElementById("detail-panel-yaml"), d = state.detail;
    if (!panel || !d) return;
    api("/design/m40/yaml?kind=" + state.kind + "&name=" + encodeURIComponent(d.name)).then(function (got) {
      if (state.detail !== d) return;
      panel.textContent = "";
      panel.appendChild(el("div", { class: "m40-yaml-head" }, [el("p", { text: w("yamlHint", { file: d.file }) }),
        withIcon(el("button", { type: "button", class: "link btn-sm", text: w("copy"), onclick: function () { navigator.clipboard.writeText(got.yaml).then(function () { plainToast(w("copied"), "success"); }); } }), "copy")]));
      panel.appendChild(el("pre", { class: "m40-yaml mono", tabindex: "0", "aria-label": w("yaml") }, got.yaml.replace(/\n$/, "").split("\n").map(yamlLine)));
    });
  }
  after("renderDetail", function (d) {
    // a narrow page leaves the second half of a long tab name out of sight, so five tabs keep one line; read aloud it is whole
    var runs = document.getElementById("detail-tab-runs"), cut = runs ? runs.textContent.indexOf(" gần đây") : -1;
    if (cut > 0) { var rest = runs.textContent.slice(cut); runs.textContent = runs.textContent.slice(0, cut); runs.appendChild(el("span", { class: "m40-tab-rest", text: rest })); }
    drawYaml();
  });
  // another definition: what was only looked at is folded away again
  after("select", function () { opened = {}; });

  // ---- what the mockup says about itself ----------------------------------------------------------------------------------------------
  function mockChip() {
    var old = document.getElementById("m40-chip");
    if (old && old.lang === I18N.locale) return;
    if (old) old.remove();
    var chip = el("button", { type: "button", id: "m40-chip", "aria-haspopup": "dialog", "aria-expanded": "false", lang: I18N.locale, text: w("mock"), onclick: function () {
      pop(chip, w("mockTitle"), [
        el("strong", { class: "m40-pop-title", text: w("mockTitle") }), el("p", { class: "m40-pop-text", text: w("mockText") }),
        el("strong", { class: "m40-pop-title", text: w("mockTry") }), el("ol", { class: "m40-try" }, words().mockSteps.map(function (step) { return el("li", { text: step }); }))
      ]);
    } });
    document.querySelector(".brand").appendChild(chip);
  }

  var waiting = false;
  function settle() {
    if (waiting) return;
    waiting = true;
    // before the next paint, so nothing is seen moving into place
    Promise.resolve().then(function () { waiting = false; mockChip(); arrange(); });
  }
  new MutationObserver(settle).observe(document.body, { childList: true, subtree: true });
  new MutationObserver(settle).observe(document.documentElement, { attributes: true, attributeFilter: ["lang"] });
  narrow.addEventListener("change", settle);
})();
