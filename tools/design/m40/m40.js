"use strict";

// M40 mockup, on top of the real Weditor page: the start page, Show me, the text tools, More options and the YAML tab. It
// wraps the page's own functions and uses its controls, colours and previews. Show me plays into a stand-in for the game.
(function () {
  var narrow = window.matchMedia("(max-width: 820px)");
  var JOBS = [["first-join", "userplus"], ["server-shortcut", "terminal"], ["link", "link"], ["announcement", "megaphone"], ["restart", "calendar"], ["staff-chat", "chat"]];
  var mock = { who: "game", busy: false, presets: 23, used: false };

  function words() { return window.M40_WORDS[I18N.locale === "vi" ? "vi" : "en"]; }
  function fill(text, params) { return String(text).replace(/\{(\w+)\}/g, function (all, key) { return params && params[key] !== undefined ? params[key] : all; }); }
  function w(path, params) { return fill(path.split(".").reduce(function (at, key) { return at[key]; }, words()), params); }
  function many(pair, n) { return fill(pair[n === 1 ? 0 : 1], { n: n }); }
  function glyph(name) { return el("span", { class: "m40-glyph m40-i-" + name, "aria-hidden": "true" }); }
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
    if (anchor.classList.contains("select-trigger")) panel.style.width = Math.max(anchor.offsetWidth, 260) + "px";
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

  // ---- one list for few and for thousands: the first ones, how many more, and a field to type in. It draws a handful of
  // rows whatever the number, and keeps its height, so nothing moves under the pointer while someone types. ------------------
  // rows: [[name, what stands beside it]]; above: the height of what the panel shows before the list
  function longList(anchor, above, rows, chosen, then) {
    // as many rows as fit beside the control, so the panel never lies over it
    var box = anchor.getBoundingClientRect(), room = Math.max(window.innerHeight - box.bottom, box.top) - 16 - 116 - above;
    var few = Math.max(3, Math.min(narrow.matches ? 5 : 8, Math.floor(room / (narrow.matches ? 42 : 34)))), long = rows.length > few;
    var find = el("input", { type: "search", placeholder: w("find"), "aria-label": w("find"), autocomplete: "off", maxlength: "40" });
    var list = el("div", { class: "m40-list m40-names" }), rest = el("p", { class: "m40-pop-text m40-rest", role: "status" });
    function draw() {
      var typed = presetFold(find.value.trim());
      var starts = [], holds = [];
      rows.forEach(function (row) {
        var at = presetFold(row[0]).indexOf(typed);
        if (at === 0 && !(typed === "" && row === chosen)) starts.push(row); else if (at > 0) holds.push(row);
      });
      var found = (typed === "" && chosen ? [chosen] : []).concat(starts, holds);
      list.textContent = "";
      found.slice(0, long ? few : found.length).forEach(function (row) {
        list.appendChild(el("button", { type: "button", class: "m40-row" + (row === chosen ? " is-on" : ""), title: row[0], onclick: function () { openPop.close(true); then(row); } },
          [el("span", { text: row[0] }), row[1] ? el("span", { class: "m40-row-side", text: row[1] }) : null]));
      });
      var more = found.length - few;
      rest.textContent = !long ? "" : !found.length ? w("noneFound") : more > 0 ? w("moreFound", { n: more.toLocaleString(I18N.locale === "vi" ? "vi-VN" : "en-US") }) : "";
    }
    function step(event) {
      var stops = Array.prototype.slice.call(list.children), at = stops.indexOf(document.activeElement);
      if (event.key === "Enter" && event.target === find) { event.preventDefault(); if (stops[0]) stops[0].click(); return; }
      if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
      event.preventDefault();
      var to = at + (event.key === "ArrowDown" ? 1 : -1);
      (to < 0 ? (long ? find : stops[0]) : stops[Math.min(to, stops.length - 1)] || find).focus({ preventScroll: true });
    }
    find.addEventListener("input", draw);
    find.addEventListener("keydown", step);
    list.addEventListener("keydown", step);
    if (long) list.style.setProperty("--m40-few", few);
    list.classList.toggle("is-long", long);
    draw();
    // on a phone the keyboard would cover the list: it opens when the field is touched
    return { parts: long ? [find, list, rest] : [list], open: function () { (long && !narrow.matches ? find : list.children[0] || find).focus({ preventScroll: true }); } };
  }
  // the page's own dropdown takes it over once it holds more than a dozen entries (servers, players)
  function longSelect(event) {
    if (event.type === "keydown" && ["ArrowDown", "ArrowUp", "Enter", " "].indexOf(event.key) < 0) return;
    var trigger = event.target.closest && event.target.closest(".select-trigger"), select = trigger && trigger.parentNode.querySelector("select");
    if (!select || select.disabled || select.options.length <= 12) return;
    event.preventDefault();
    event.stopImmediatePropagation();
    if (openPop && openPop.anchor === trigger) { openPop.close(true); return; }
    var rows = Array.prototype.map.call(select.options, function (option) { return [option.textContent, "", option.value]; });
    var list = longList(trigger, 0, rows, rows[select.selectedIndex], function (row) {
      select.value = row[2];
      select._selectUiSync();
      select.dispatchEvent(new Event("change", { bubbles: true }));
    });
    pop(trigger, trigger.getAttribute("aria-label") || w("find"), list.parts, list.open);
  }
  document.addEventListener("click", longSelect, true);
  document.addEventListener("keydown", longSelect, true);

  // ---- M40a: the start page ------------------------------------------------------------------------------------------------
  // the server has something of its own: a definition someone made, or an example that was switched on
  function learnUsed() {
    return Promise.all([api("/api/commands"), api("/api/triggers")]).then(function (both) {
      var used = both.some(function (body) { return (body.items || []).some(function (item) { return item.origin !== "default" || (item.enabled && item.name !== "showcase"); }); });
      if (used !== mock.used) { mock.used = used; placeStart(); }
    }, function () { /* the page says so itself */ });
  }
  function openJob(id) {
    document.body.classList.add("m40-jump"); // the list of all presets is passed over without being seen
    openPresets();
    var tries = 0;
    (function look() {
      var row = document.getElementById("preset-" + id);
      if (row) row.click();
      if (row || ++tries > 80) { document.body.classList.remove("m40-jump"); return; }
      setTimeout(look, 25);
    })();
  }
  function startPage(phone) {
    var used = mock.used;
    var title = "m40-start-title" + (phone ? "-phone" : "");
    var jobs = el("div", { class: "m40-jobs" }, JOBS.map(function (job) {
      return el("button", { type: "button", class: "m40-job", "data-job": job[0], onclick: function () { openJob(job[0]); } }, [
        glyph(job[1]),
        el("span", { class: "m40-job-text" }, [el("span", { class: "m40-job-name", text: w("jobs." + job[0] + ".0") }), el("span", { class: "m40-job-desc", text: w("jobs." + job[0] + ".1") })])
      ]);
    }));
    var other = el("div", { class: "m40-other" }, [
      el("button", { type: "button", class: "link btn-sm", text: w("all", { n: mock.presets }), onclick: function () { openPresets(); } }),
      el("button", { type: "button", class: "link btn-sm", text: w("blank"), onclick: function () { openAddDialog(); } }),
      el("button", { type: "button", class: "link btn-sm", text: w("import"), onclick: function () { openImportDialog(); } })
    ]);
    var check = used && !phone ? el("div", { class: "m40-check" }) : null;
    if (check) api("/api/checkup").then(function (got) {
      var n = (got.findings || []).length;
      check.classList.toggle("is-bad", n > 0);
      check.appendChild(glyph(n ? "alert" : "check"));
      check.appendChild(el("span", { text: n ? many(words().checkBad, n) : w("checkFine") }));
      if (n) check.appendChild(el("button", { type: "button", class: "link btn-sm", text: w("checkOpen"), onclick: function () { document.getElementById("checkup-tab").click(); } }));
    }, function () { check.remove(); });
    return el("section", { class: "m40-start" + (phone ? " is-phone" : ""), "aria-labelledby": title }, [
      el("h2", { id: title, text: w(used ? "next" : "start") }), used && !phone ? null : el("p", { class: "m40-lead", text: w("startHint") }), jobs, other, check
    ]);
  }
  function placeStart() {
    if (state.session && !mock.asked) { mock.asked = true; learnUsed(); }
    var detail = document.getElementById("detail"), alone = detail.children.length === 1 ? detail.firstElementChild : null;
    var signature = I18N.locale + mock.used;
    if (state.session && state.canEdit && alone && ((alone.matches("p.muted") && alone.textContent === t(PLACEHOLDER)) || (alone.matches(".m40-start") && alone.m40 !== signature))) {
      var page = startPage(false);
      page.m40 = signature;
      detail.textContent = "";
      detail.appendChild(page);
    }
    // a phone shows the list first, so the question stands above it until the server has something of its own
    var pane = document.querySelector(".explorer-pane"), old = pane.querySelector(".m40-start");
    var wanted = state.session && state.canEdit && narrow.matches && !mock.used && !state.query;
    if (old && (!wanted || old.m40 !== signature)) { old.remove(); old = null; }
    if (wanted && !old) {
      var small = startPage(true);
      small.m40 = signature;
      pane.insertBefore(small, document.getElementById("list"));
    }
  }

  // ---- after Save: what happens next, and a way to see it now ---------------------------------------------------------------
  var savedFromPreset = false;
  document.addEventListener("click", function (event) {
    var save = event.target.closest && event.target.closest("#preset-save");
    if (save) savedFromPreset = true; else if (event.target.closest && event.target.closest("#preset-overlay")) savedFromPreset = false;
  }, true);
  var plainToast = window.toast;
  window.toast = function (message, level) {
    if (savedFromPreset && level === "success") return undefined; // the panel below says it
    return plainToast.apply(this, arguments);
  };
  after("navShowDefinitions", function (kind, name) {
    if (!savedFromPreset || !name) return;
    savedFromPreset = false;
    learnUsed();
    api("/api/" + kind + "/" + encodeURIComponent(name)).then(function (d) { savedPanel(kind, d); });
  });
  function nextWords(kind, d) {
    if (d.enabled === false) return w("whenOff");
    if (kind === "commands") {
      var typed = ((d.form && d.form.fields) || []).filter(function (f) { return f.key === "command"; })[0];
      return w("whenCommand", { command: String((typed && typed.value) || "/" + d.name).split(" ")[0] });
    }
    var events = (d.trigger && d.trigger.events) || [d.type];
    if (events[0] === "first_join") return w("whenFirst");
    if (events[0] === "interval") return w("whenEvery", { every: spoken(triggerFieldValue(d.trigger, "every")) });
    if (events[0] === "schedule") return w("whenAt", { at: triggerFieldValue(d.trigger, "at") });
    return w("whenOther", { event: typeNames(events) });
  }
  function savedPanel(kind, d) {
    var ui = presetFrame("m40-saved");
    var on = d.enabled !== false;
    ui.setTitle(w(on ? "saved" : "savedOff", { name: d.name }), nextWords(kind, d));
    ui.dialog.querySelector(".ps-title").insertBefore(el("span", { class: "m40-tick", "aria-hidden": "true" }, [explorerActionIcon("check")]), ui.dialog.querySelector(".ps-title").firstChild);
    ui.setBody("m40-saved-body", [el("p", { text: w("seeNow") })]);
    var show = withIcon(el("button", { type: "button", class: "primary", text: w("show"), onclick: function () {
      ui.close();
      showMe(kind, d, document.getElementById("m40-show"));
    } }), "play");
    ui.setFoot([
      el("button", { type: "button", class: "link", text: w("done"), onclick: function () { ui.close(); document.getElementById("detail-back").click(); clearSelection(); } }),
      el("button", { type: "button", class: "link", text: w("more"), onclick: ui.close }), show
    ]);
    show.focus();
  }
  function clearSelection() {
    state.selected = null;
    state.detail = null;
    renderDetailMessage(PLACEHOLDER);
    markSelected();
  }

  // ---- M40b: Show me -----------------------------------------------------------------------------------------------------
  var PEOPLE = [["Alex", "lobby"], ["Steve", "survival"], ["Mai", "lobby"]];
  var SERVERS = [["lobby", 5], ["survival", 10], ["skyblock", 10], ["bedwars", 15]].reduce(function (all, one) { for (var i = 1; i <= one[1]; i++) all.push(one[0] + "-" + i); return all; }, []);
  var CROWD = "Alex An Bao Creeper Dragon Ender Fox Golem Huy Iron Jade Khang Linh Mai Minh Nova Owl Pixel Quan Raven Steve Thao Umbra Vy Wolf Xeno Yuki Zed".split(" ").reduce(function (all, first) {
    "|Craft|Pro|_2009|MC|Gamer|_vn|123|TheFox|Builder|VN|Miner|King|99|_Dev|Plays|HD|2k8|Ninja|_PvP|Boss|Cat|Red|Sky|_01|_02|_03|TV|YT|Zone|Storm|Moon|Sun|Ice|Lava|_77|_88|Duck|Panda|Tiger|Queen|Lord|Gold|Stone|Wood".split("|").forEach(function (last) { all.push([first + last, SERVERS[(all.length * 7) % SERVERS.length]]); });
    return all;
  }, []).slice(0, 1239).concat([[".TheVeryLongName_2009", "skyblock-10"]]).sort(function (a, b) { return a[0].toLowerCase() < b[0].toLowerCase() ? -1 : 1; });
  var VISIBLE = { title: true, message: true, broadcast: true, actionbar: true, bossbar: true, sound: true, delay: true };
  var chosenPerson = null, playing = null;

  function duration(text) {
    var total = 0;
    String(text || "").replace(/([\d.]+)\s*(ms|s|m|h|d)/g, function (all, n, unit) { total += Number(n) * { ms: 1, s: 1000, m: 60000, h: 3600000, d: 86400000 }[unit]; return all; });
    return total;
  }
  // 1h30m the way people say it
  function spoken(text) {
    return String(text || "").replace(/(\d+)\s*(s|m|h|d)(?![a-z])/g, function (all, n, unit) { return n + " " + words().units[unit][n === "1" ? 0 : 1] + " "; }).trim();
  }
  function filled(text, person) {
    return String(text === undefined ? "" : text).replace(/%([a-z_]+)(?::[^%]*)?%/g, function (all, key) {
      if (key === "player_name") return person[0];
      if (key === "server_name") return person[1];
      return words().values[key] ? words().values[key][1] : all;
    });
  }
  function showButton() {
    return withIcon(el("button", { type: "button", id: "m40-show", class: "link btn-sm", title: w("showTitle"), text: w("show"), onclick: function (event) {
      if (state.detail) showMe(state.kind, state.detail, event.currentTarget);
    } }), "play");
  }
  function showMe(kind, d, anchor) {
    if (openPop && openPop.anchor === anchor) { openPop.close(true); return; }
    if (mock.who === "away") {
      pop(anchor, w("show"), [el("p", { class: "m40-pop-text", text: w("notInGame") })], function () { anchor.focus(); });
      return;
    }
    if (mock.who === "game") { play(kind, d, PEOPLE[0]); return; }
    var rows = (mock.busy ? CROWD : PEOPLE).map(function (person) { return [person[0], w("on", { server: person[1] }), person]; });
    var list = longList(anchor, 76, rows, rows.filter(function (row) { return chosenPerson && row[0] === chosenPerson[0]; })[0], function (row) { chosenPerson = row[2]; play(kind, d, row[2]); });
    pop(anchor, w("who"), [el("strong", { class: "m40-pop-title", text: w("who") }), el("p", { class: "m40-pop-text", text: w("whoHint") })].concat(list.parts), list.open);
  }
  function stepsOf(kind, d) {
    var field = function (key) { return (((d.form && d.form.fields) || []).filter(function (f) { return f.key === key; })[0] || {}).value; };
    var plain = kind === "commands" && field("message") ? [{ type: d.type === "broadcast" ? "broadcast" : "message", fields: { message: field("message") } }] : [];
    if (kind === "commands" && !commandHas(d, "action_list")) {
      if (d.type === "server") plain.unshift({ type: "connect", line: field("server") });
      if (d.type === "console_command") plain.unshift({ type: "console_command", line: "" });
      return Promise.resolve(plain);
    }
    return api("/api/" + kind + "/" + encodeURIComponent(d.name) + "/actions").then(function (body) { return (body.actions && body.actions.items) || []; });
  }
  function play(kind, d, person) {
    if (playing) playing.end();
    stepsOf(kind, d).then(function (items) {
      var shown = items.filter(function (item) { return VISIBLE[item.type]; });
      var left = items.filter(function (item) { return !VISIBLE[item.type]; });
      if (kind === "triggers" && d.trigger && (triggerFieldValue(d.trigger, "then") || []).length) left.push({ type: "run_trigger", line: [].concat(triggerFieldValue(d.trigger, "then")).join(", ") });
      var game = gameWindow(person);
      var status = el("strong", { role: "status" });
      var rows = shown.map(function (item) {
        return el("li", { class: "m40-step" }, [el("span", { class: "m40-step-dot", "aria-hidden": "true" }), el("span", { text: w("step." + item.type, { time: spoken(item.fields && item.fields.delay || item.line) }) })]);
      });
      var stop = el("button", { type: "button", class: "link btn-sm", onclick: function () { if (running) finish("stopped"); else play(kind, d, person); } });
      var shut = el("button", { type: "button", class: "link icon-btn", "aria-label": w("close"), title: w("close"), onclick: function () { end(); } }, [explorerActionIcon("close")]);
      var raw = JSON.stringify(shown);
      var panel = el("section", { class: "m40-play", "aria-label": w("show") }, [
        el("div", { class: "m40-play-head" }, [status, stop, shut]),
        shown.length ? el("ol", { class: "m40-steps" }, rows) : el("p", { class: "m40-pop-text", text: w("nothing") }),
        left.length ? el("div", { class: "m40-left" }, [el("p", { text: w("leftOut") }), el("ul", null, left.map(function (item) {
          return el("li", null, [el("span", { text: actionTypeWords(item.type) }), item.line ? el("code", { text: item.line }) : null]);
        }))]) : null,
        /%(message|kicked_from|kick_reason)%/.test(raw) ? el("p", { class: "m40-note", text: w("sampled") }) : null,
        state.draft ? el("p", { class: "m40-note", text: w("drafted") }) : null
      ]);
      var host = el("div", { class: "m40-player" }, [game.root, panel]);
      document.body.appendChild(host);
      var running = true, timer = null, at = 0;
      function say(key) { status.textContent = w(mock.who === "game" && key !== "stopped" ? key + "You" : key, { name: person[0] }); setButtonLabel(stop, w(running ? "stop" : "again")); stop.hidden = !shown.length; }
      function finish(key) { running = false; clearTimeout(timer); rows.forEach(function (row) { row.classList.remove("is-now"); }); say(key); }
      function end() { running = false; clearTimeout(timer); host.remove(); playing = null; }
      playing = { end: end };
      say(shown.length ? "playing" : "played");
      if (!shown.length) { running = false; status.textContent = d.name; return; }
      (function next() {
        if (at > 0) { rows[at - 1].classList.remove("is-now"); rows[at - 1].classList.add("is-done"); }
        if (at >= shown.length) { finish("played"); return; }
        var item = shown[at], row = rows[at++];
        row.classList.add("is-now");
        var wait = item.type === "delay" ? Math.min(duration((item.fields && item.fields.delay) || item.line), 5000) : 450;
        if (item.type !== "delay") game.show(item);
        timer = setTimeout(next, wait);
      })();
    });
  }
  function rich(text) { var node = el("span"); node.appendChild(renderMinecraftText(text)); return node; }
  function gameWindow(person) {
    var title = el("div", { class: "m40-g-title" }), chat = el("div", { class: "m40-g-chat" }), bar = el("div", { class: "m40-g-bar" }), boss = el("div", { class: "m40-g-boss" }), sound = el("div", { class: "m40-g-sound" });
    var root = el("figure", { class: "m40-game" }, [
      el("figcaption", { text: w("mockWindow") }),
      el("div", { class: "m40-g-view" }, [boss, title, sound, chat, bar, el("div", { class: "m40-g-hotbar", "aria-hidden": "true" }, [1, 2, 3, 4, 5, 6, 7, 8, 9].map(function (n) { return el("i", { class: n === 1 ? "is-on" : null }); }))])
    ]);
    return { root: root, show: function (item) {
      var f = item.fields || {};
      if (item.type === "title") {
        title.textContent = "";
        title.appendChild(el("div", { class: "m40-g-big" }, [rich(filled(f.title, person))]));
        if (f.subtitle) title.appendChild(el("div", { class: "m40-g-small" }, [rich(filled(f.subtitle, person))]));
        title.classList.remove("is-in"); void title.offsetWidth; title.classList.add("is-in");
      } else if (item.type === "message" || item.type === "broadcast") {
        String(filled(f.message, person)).split(/\n|<br>|<newline>/).forEach(function (line) { chat.appendChild(el("div", null, [rich(line)])); });
      } else if (item.type === "actionbar") { bar.textContent = ""; bar.appendChild(rich(filled(f.message, person))); }
      else if (item.type === "bossbar") { boss.textContent = ""; boss.appendChild(rich(filled(f.message || f.title || f.text, person))); boss.classList.add("is-in"); }
      else if (item.type === "sound") { sound.textContent = "♪ " + (f.sound || item.line); sound.classList.remove("is-in"); void sound.offsetWidth; sound.classList.add("is-in"); }
    } };
  }

  // ---- M40c: the text tools ------------------------------------------------------------------------------------------------
  var COLOURS = ["white", "gray", "dark_gray", "black", "red", "dark_red", "gold", "yellow", "green", "dark_green", "aqua", "dark_aqua", "blue", "dark_blue", "light_purple", "dark_purple"];
  var COLOUR_VI = ["Trắng", "Xám", "Xám đậm", "Đen", "Đỏ", "Đỏ đậm", "Vàng kim", "Vàng", "Xanh lá", "Xanh lá đậm", "Xanh ngọc", "Xanh ngọc đậm", "Xanh dương", "Xanh dương đậm", "Hồng tím", "Tím đậm"];
  var STYLES = [["bold", "B", "bold"], ["italic", "I", "italic"], ["underline", "U", "underlined"], ["strike", "S", "strikethrough"]];
  var BLENDS = ["#ffd54a:#ff7a18", "#55ffff:#0088ff", "#7ee787:#1ee07e", "#ff6ec7:#8a5bff"];
  var COLOUR_TAG = "(?:" + COLOURS.join("|") + "|grey|dark_grey|#[0-9a-fA-F]{6}|gradient(?::[^>]*)?|rainbow(?::[^>]*)?)";
  var LEGACY = /[&§](?:[0-9a-fk-orA-FK-OR]|#[0-9a-fA-F]{6})/;
  var LEGACY_TAGS = { 0: "black", 1: "dark_blue", 2: "dark_green", 3: "dark_aqua", 4: "dark_red", 5: "dark_purple", 6: "gold", 7: "gray", 8: "dark_gray", 9: "blue", a: "green", b: "aqua", c: "red", d: "light_purple", e: "yellow", f: "white", l: "bold", o: "italic", n: "underlined", m: "strikethrough", k: "obfuscated", r: "reset" };

  function colourName(id) { return I18N.locale === "vi" ? COLOUR_VI[COLOURS.indexOf(id)] : capitalFirst(id.replace("_", " ")); }
  function put(field, start, end, text, from, to) {
    field.focus({ preventScroll: true });
    field.setSelectionRange(start, end);
    // as typing, so the browser's own Undo takes it back
    if (!document.execCommand || !document.execCommand("insertText", false, text)) field.setRangeText(text, start, end, "end");
    field.setSelectionRange(start + from, start + to);
    field.dispatchEvent(new Event("input", { bubbles: true }));
  }
  function textBar(field) {
    var range = [0, 0];
    function remember() { range = [field.selectionStart, field.selectionEnd]; }
    // the words that were selected, or all of the text
    function part() {
      // opening a panel takes the focus from the field, so the page saves it and may draw it anew: the edit goes to the new one
      if (!field.isConnected) field = document.getElementById(field.id) || field;
      return range[0] === range[1] ? [0, field.value.length] : range;
    }
    function wrap(open, close) {
      var at = part(), inner = field.value.slice(at[0], at[1]);
      if (inner.indexOf(open) === 0 && inner.slice(-close.length) === close) { inner = inner.slice(open.length, -close.length); put(field, at[0], at[1], inner, 0, inner.length); }
      else put(field, at[0], at[1], open + inner + close, 0, open.length + inner.length + close.length);
      remember();
    }
    function colour(tag) {
      var at = part(), inner = field.value.slice(at[0], at[1]);
      var first = new RegExp("^<(" + COLOUR_TAG + ")>"), found = first.exec(inner), open = found && inner.slice(-("</" + found[1].split(":")[0] + ">").length) !== "</" + found[1].split(":")[0] + ">";
      if (found) {
        inner = inner.slice(found[0].length);
        if (!open) inner = inner.slice(0, -("</" + found[1].split(":")[0] + ">").length);
      }
      var name = tag && tag.split(":")[0], out = tag ? "<" + tag + ">" + inner + (open ? "" : "</" + name + ">") : inner;
      put(field, at[0], at[1], out, 0, out.length);
      remember();
    }
    function insert(text) { part(); put(field, range[1], range[1], text, text.length, text.length); remember(); } // after what is selected, never over it

    function tool(id, label, icon, run, menu) {
      var button = el("button", { type: "button", class: "m40-tool" + (menu ? " has-menu" : ""), "data-tool": id, title: menu ? null : label, "aria-label": label, "aria-haspopup": menu ? "dialog" : null, "aria-expanded": menu ? "false" : null },
        [icon, menu ? el("span", { text: label }) : null]);
      button.addEventListener("mousedown", function (event) { event.preventDefault(); }); // the selection in the field stays
      button.addEventListener("click", function () { remember(); run(button); });
      return button;
    }
    function letter(text, name) { return el("span", { class: "m40-letter is-" + name, "aria-hidden": "true", text: text }); }
    function colourMenu(button) {
      var one = el("input", { type: "color", value: "#2ccaf2", "aria-label": w("own") });
      pop(button, w("colour"), [
        el("p", { class: "m40-pop-text", text: w("wholeOrPart") }),
        el("div", { class: "m40-swatches" }, COLOURS.map(function (id) {
          var swatch = el("button", { type: "button", class: "m40-swatch", title: colourName(id), "aria-label": colourName(id), onclick: function () { openPop.close(); colour(id); } });
          swatch.style.background = mcColourOf(id);
          return swatch;
        })),
        el("strong", { class: "m40-pop-title", text: w("ready") }),
        el("div", { class: "m40-blends" }, BLENDS.map(function (blend, i) {
          var swatch = el("button", { type: "button", class: "m40-swatch is-wide", "aria-label": w("ready") + " " + (i + 1), title: blend.replace(":", " → "), onclick: function () { openPop.close(); colour("gradient:" + blend); } });
          swatch.style.background = "linear-gradient(90deg, " + blend.replace(":", ", ") + ")";
          return swatch;
        })),
        el("div", { class: "m40-own" }, [el("label", null, [el("span", { text: w("own") }), one]),
          el("button", { type: "button", class: "link btn-sm", text: w("use"), onclick: function () { openPop.close(); colour(one.value); } }),
          el("button", { type: "button", class: "link btn-sm", text: w("clear"), onclick: function () { openPop.close(); colour(null); } })])
      ]);
    }
    function styleMenu(button) {
      pop(button, w("style"), [el("p", { class: "m40-pop-text", text: w("wholeOrPart") }), el("div", { class: "m40-list" }, STYLES.map(function (style) {
        return el("button", { type: "button", class: "m40-row is-start", onclick: function () { openPop.close(); wrap("<" + style[2] + ">", "</" + style[2] + ">"); } }, [letter(style[1], style[0]), el("span", { text: w(style[0]) })]);
      }))]);
    }
    function linkMenu(button) {
      var kind = "open_url", id = "m40-link-" + Math.random().toString(36).slice(2, 8);
      var value = el("input", { type: "text", id: id, placeholder: w("linkValue.open_url"), autocomplete: "off", spellcheck: "false" });
      var problem = el("p", { class: "m40-problem", role: "alert" });
      function add() {
        var text = value.value.trim();
        if (!text) { value.focus(); return; }
        if (kind === "open_url" && !/^https?:\/\//.test(text)) { problem.textContent = w("badUrl"); value.focus(); openPop.place(); return; }
        text = "'" + text.replace(/\\/g, "\\\\").replace(/'/g, "\\'") + "'";
        openPop.close();
        if (kind === "hover") wrap("<hover:show_text:" + text + ">", "</hover>"); else wrap("<click:" + kind + ":" + text + ">", "</click>");
      }
      value.addEventListener("keydown", function (event) { if (event.key === "Enter") { event.preventDefault(); event.stopPropagation(); add(); } });
      pop(button, w("link"), [
        el("p", { class: "m40-pop-text", text: w("wholeOrPart") }),
        el("div", { class: "m40-list", role: "radiogroup", "aria-label": w("linkWhat") }, Object.keys(words().linkKinds).map(function (key) {
          return el("button", { type: "button", role: "radio", class: "m40-row" + (key === kind ? " is-on" : ""), "aria-checked": String(key === kind), text: w("linkKinds." + key), onclick: function (event) {
            kind = key;
            Array.prototype.forEach.call(event.currentTarget.parentNode.children, function (other) { other.classList.toggle("is-on", other === event.currentTarget); other.setAttribute("aria-checked", String(other === event.currentTarget)); });
            value.placeholder = w("linkValue." + key);
            problem.textContent = "";
            value.focus();
          } });
        })),
        el("div", { class: "m40-own" }, [value, el("button", { type: "button", class: "primary btn-sm", text: w("addLink"), onclick: add })]), problem
      ], function () { value.setAttribute("aria-label", w("linkWhat")); value.focus({ preventScroll: true }); });
    }
    function insertMenu(button) {
      var own = ownValues();
      var groups = [["own", own], ["player", ["player_name", "server_name", "player_ping", "player_locale"]], ["network", ["proxy_total_players", "server_online_players"]], ["time", ["time", "date"]]];
      var find = el("input", { type: "search", placeholder: w("insertFind"), "aria-label": w("insertFind"), autocomplete: "off" });
      var list = el("div", { class: "m40-values" });
      function draw() {
        list.textContent = "";
        groups.forEach(function (group) {
          var rows = group[1].filter(function (key) { return presetFold(key + " " + (words().values[key] || [""])[0]).indexOf(presetFold(find.value.trim())) >= 0; });
          if (!rows.length) return;
          list.appendChild(el("strong", { class: "m40-pop-title", text: w("groups." + group[0]) }));
          rows.forEach(function (key) {
            var about = words().values[key] || [fieldWords(key), ""];
            list.appendChild(el("button", { type: "button", class: "m40-row", "data-value": key, onclick: function () { openPop.close(); insert("%" + key + "%"); } },
              [el("span", null, [el("span", { text: about[0] }), el("code", { text: "%" + key + "%" })]), el("span", { class: "m40-row-side", text: about[1] })]));
          });
        });
        if (!list.children.length) list.appendChild(el("p", { class: "m40-pop-text", text: w("insertNone") }));
      }
      find.addEventListener("input", draw);
      draw();
      pop(button, w("insert"), [find, list], function () { find.focus({ preventScroll: true }); });
    }
    var tools = el("div", { class: "m40-tools", role: "group", "aria-label": w("bar") }, [
      tool("colour", w("colour"), el("span", { class: "m40-drop", "aria-hidden": "true" }), colourMenu, true),
      tool("style", w("style"), letter("B", "bold"), styleMenu, true) // a phone has the four of them in one menu
    ].concat(STYLES.map(function (style) {
      return tool(style[0], w(style[0]), letter(style[1], style[0]), function () { wrap("<" + style[2] + ">", "</" + style[2] + ">"); });
    }), [
      tool("link", w("link"), glyph("link"), linkMenu, true),
      tool("insert", w("insert"), explorerActionIcon("plus"), insertMenu, true)
    ]));
    var note = el("div", { class: "m40-legacy" }, [el("span", { text: w("legacy") }), el("button", { type: "button", class: "link btn-sm", text: w("convert"), onclick: function () {
      var text = field.value.replace(/[&§]#([0-9a-fA-F]{6})/g, "<#$1>").replace(/[&§]([0-9a-fk-orA-FK-OR])/g, function (all, code) { return "<" + LEGACY_TAGS[code.toLowerCase()] + ">"; });
      put(field, 0, field.value.length, text, text.length, text.length);
    } })]);
    var root = el("div", { class: "m40-textbar" }, [tools, note]);
    function format() { root.classList.toggle("is-legacy", LEGACY.test(field.value) && !/<[a-z#/][^>]*>/i.test(field.value)); }
    field.addEventListener("input", format);
    format();
    return root;
  }
  // what the person typed after the command, or what the event brings along
  function ownValues() {
    var d = document.getElementById("preset-overlay") ? null : state.detail;
    if (!d) return [];
    if (state.kind === "commands") {
      var typed = ((d.form && d.form.fields) || []).filter(function (f) { return f.key === "command"; })[0], found = [];
      String((typed && typed.value) || "").replace(/\[([a-z_]+):/g, function (all, name) { found.push(name); return all; });
      return found;
    }
    return ((d.trigger && d.trigger.events) || []).indexOf("kicked") >= 0 ? ["kicked_from", "kick_reason"] : [];
  }
  function placeTextBars() {
    Array.prototype.forEach.call(document.querySelectorAll("textarea.field-textarea, #preset-overlay #preset-in-message"), function (field) {
      if (field.m40bar && field.m40bar.isConnected && field.m40lang === I18N.locale) return;
      if (field.disabled || field.readOnly) return;
      if (field.m40bar) field.m40bar.remove();
      field.m40bar = textBar(field);
      field.m40lang = I18N.locale;
      field.parentNode.insertBefore(field.m40bar, field);
    });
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
    var side = document.querySelector("#detail .detail-head-side");
    if (side && d.canEditHere) side.insertBefore(showButton(), side.firstChild);
    // a narrow page leaves the second half of a long tab name out of sight, so five tabs keep one line; read aloud it is whole
    var runs = document.getElementById("detail-tab-runs"), cut = runs ? runs.textContent.indexOf(" gần đây") : -1;
    if (cut > 0) { var rest = runs.textContent.slice(cut); runs.textContent = runs.textContent.slice(0, cut); runs.appendChild(el("span", { class: "m40-tab-rest", text: rest })); }
    drawYaml();
  });
  // another definition: what was only looked at is folded away again
  after("select", function () { opened = {}; if (playing) playing.end(); });

  // First-join welcome no longer sends people to /rules, which a new server has switched off
  var plainPresets = window.loadPresets;
  window.loadPresets = function () {
    return plainPresets().then(function (got) {
      if (got.servers) { got.few = got.few || got.servers; got.servers = mock.busy ? SERVERS : got.few; }
      (got.presets || got.groups || []).forEach(function each(item) {
        if (Array.isArray(item.presets)) { item.presets.forEach(each); return; }
        if (item.id === "first-join" && !item.own) item.inputs.forEach(function (input) { if (input.id === "message") input.default = I18N.locale === "vi" ? "Chúc bạn chơi vui! Cần gì cứ hỏi staff." : "Have fun! Questions? Ask our staff."; });
      });
      return got;
    });
  };

  var plainApi = window.api;
  window.api = function (path) {
    if (mock.busy && path === "/api/live") return Promise.resolve({ available: true, servers: SERVERS, players: CROWD.map(function (person) { return person[0]; }), onlinePlayers: CROWD.length });
    return plainApi.apply(this, arguments);
  };

  // ---- the mockup's own switches ----------------------------------------------------------------------------------------------
  function mockChip() {
    var old = document.getElementById("m40-chip");
    if (old && old.lang === I18N.locale) return;
    if (old) old.remove();
    var chip = el("button", { type: "button", id: "m40-chip", "aria-haspopup": "dialog", "aria-expanded": "false", lang: I18N.locale, text: w("mock"), onclick: function () {
      pop(chip, w("mockTitle"), [
        el("strong", { class: "m40-pop-title", text: w("mockTitle") }), el("p", { class: "m40-pop-text", text: w("mockText") }),
        el("strong", { class: "m40-pop-title", text: w("mockTry") }), el("ol", { class: "m40-try" }, words().mockSteps.map(function (step) { return el("li", { text: step }); })),
        el("strong", { class: "m40-pop-title", text: w("mockYou") }),
        el("div", { class: "m40-list" }, Object.keys(words().mockStates).map(function (key) {
          return el("button", { type: "button", class: "m40-row" + (mock.who === key ? " is-on" : ""), "aria-pressed": String(mock.who === key), text: w("mockStates." + key), onclick: function () { mock.who = key; openPop.close(true); } });
        })),
        el("strong", { class: "m40-pop-title", text: w("mockCrowd") }),
        el("div", { class: "m40-list" }, words().mockCrowds.map(function (text, busy) {
          return el("button", { type: "button", class: "m40-row" + (+mock.busy === busy ? " is-on" : ""), "aria-pressed": String(+mock.busy === busy), text: text, onclick: function () { mock.busy = !!busy; liveFactsCache = null; openPop.close(true); } });
        }))
      ]);
    } });
    document.querySelector(".brand").appendChild(chip);
  }

  var waiting = false;
  function settle() {
    if (waiting) return;
    waiting = true;
    // before the next paint, so nothing is seen moving into place
    Promise.resolve().then(function () { waiting = false; mockChip(); placeStart(); placeTextBars(); arrange(); });
  }
  new MutationObserver(settle).observe(document.body, { childList: true, subtree: true });
  new MutationObserver(settle).observe(document.documentElement, { attributes: true, attributeFilter: ["lang"] });
  narrow.addEventListener("change", settle);
})();
