"use strict";

// M40 mockup: the Overview page, the first one someone sees after signing in. It stands in the place of Check-up in the
// menu, because what the check-up finds is on it, and it borrows that page's part of the screen. Who is online, what ran
// and what comes next are examples; the rest is asked for as the real page would.
(function () {
  var M = window.M40, w = M.w, mock = M.mock;
  var FEW = 5;          // servers, and definitions with a finding, before "Show all"
  var FEW_RAN = 8;      // triggers that ran, before "Show all"
  var REFRESH = 5000;   // the numbers are brought up to date in place; no row changes its place while someone reads
  var STARTED = Date.now() - (4 * 60 + 17) * 60000;
  var firstVisit = !/vc-workspace=/.test(location.hash);
  var facts = null, live = null, all = {}, timer = null, asked = 0;

  // name, runs, failed, seconds since the last run
  var BUSY = [["lobby-greeting", 3861, 0, 4], ["afk-warning", 655, 0, 31], ["vote-reward", 412, 3, 95], ["welcome", 214, 0, 160], ["staff-join", 96, 0, 840],
    ["announcements", 9920, 0, 1020], ["rank-up", 37, 0, 1500], ["event-winner", 6, 0, 2900], ["shop-thanks", 4, 0, 5200], ["welcome-back", 11, 0, 6100],
    ["birthday", 2, 0, 9800], ["on-proxy-start", 1, 0, 15420]];
  var USED = [["on-join", 128, 1, 20], ["after-welcome", 128, 0, 20], ["on-first-join", 9, 0, 600], ["on-command", 31, 0, 1900]];

  function say(key, params) { return w("overview." + key, params); }
  function several(key, n, params) { return w("overview." + key + "." + (n === 1 ? 0 : 1), Object.assign({ n: formatNumber(n) }, params)); }
  function clock(ms) { return new Date(ms).toLocaleTimeString(dateLocale(), { hour: "numeric", minute: "2-digit" }); }
  // the time, or the day when that was not today
  function when(ms) {
    var at = new Date(ms);
    return at.toDateString() === new Date().toDateString() ? clock(ms) : at.toLocaleDateString(dateLocale(), { day: "numeric", month: "numeric" });
  }
  function away(ms) {
    var minutes = Math.max(1, Math.round((ms - Date.now()) / 60000));
    return M.spoken(minutes < 60 ? minutes + "m" : Math.round(minutes / 60) + "h");
  }
  function nextAt(time) {
    var parts = String(time).split(":"), at = new Date();
    at.setHours(Number(parts[0]) || 0, Number(parts[1]) || 0, 0, 0);
    if (at.getTime() <= Date.now()) at.setDate(at.getDate() + 1);
    return at.getTime();
  }
  // how many are on and off; the busy network has more of them than this page's test data
  function onOff(kind, list) {
    if (mock.busy) return kind === "commands" ? { on: 21, off: 3 } : { on: 26, off: 4 };
    var on = list.filter(function (one) { return one.enabled; }).length;
    return { on: on, off: list.length - on };
  }
  function sum(list, of) { return list.reduce(function (total, one) { return total + of(one); }, 0); }

  // ---- what the page shows ------------------------------------------------------------------------------------------------
  // 1,240 people on 40 servers, most of them in the lobbies, two servers empty
  function crowd() {
    var first = { lobby: [104, 88, 81, 73, 62], survival: 58, skyblock: 41, bedwars: 37 }, step = { survival: 5, skyblock: 4, bedwars: 3 };
    return M.servers.map(function (name) {
      var parts = name.split("-"), place = Number(parts[1]) - 1;
      return { name: name, players: Array.isArray(first[parts[0]]) ? first[parts[0]][place] : Math.max(0, first[parts[0]] - step[parts[0]] * place) };
    });
  }
  function onServers(names) {
    if (mock.busy) return crowd();
    return names.map(function (name) { return { name: name, players: M.people.filter(function (person) { return person[1] === name; }).length }; });
  }
  function comingUp(triggers) {
    if (mock.busy) return Promise.resolve([{ name: "evening-quiz", at: nextAt("20:00") }, { name: "restart-warning", at: nextAt("04:55") }, { name: "announcements", every: "30m" }]);
    return Promise.all(triggers.filter(function (one) { return one.enabled && (one.type === "schedule" || one.type === "interval"); }).slice(0, FEW).map(function (one) {
      return api("/api/triggers/" + encodeURIComponent(one.name)).then(function (d) {
        var times = [].concat(triggerFieldValue(d.trigger, "at") || []).map(nextAt);
        return times.length ? { name: one.name, at: Math.min.apply(null, times) } : { name: one.name, every: triggerFieldValue(d.trigger, "every") };
      });
    }));
  }
  function gather() {
    return Promise.all([api("/api/commands"), api("/api/triggers"), api("/api/live"), api("/api/checkup"), api("/api/about")]).then(function (got) {
      var commands = got[0].items || [], triggers = got[1].items || [];
      return comingUp(triggers).then(function (next) {
        var has = function (list, name) { return list.some(function (one) { return one.name === name; }); };
        var ran = (mock.busy ? BUSY : USED.filter(function (row) { return has(triggers, row[0]); }))
          .map(function (row) { return { name: row[0], runs: row[1], failed: row[2], last: Date.now() - row[3] * 1000 }; });
        // what failed belongs to what needs attention, beside what the check-up found
        var failures = ran.filter(function (one) { return one.failed; }).map(function (one) {
          var at = one.last, runs = one.runs;
          return { level: "fault", kind: "triggers", name: one.name, file: "",
            says: function () { return say("failedWhy", { failed: formatNumber(one.failed), runs: formatNumber(runs), time: when(at), why: say("sampleWhy") }); } };
        });
        return {
          about: got[4], commands: commands, triggers: triggers, count: { commands: onOff("commands", commands), triggers: onOff("triggers", triggers) }, findings: failures.concat(got[3].findings || []),
          servers: onServers(got[2].servers || []).sort(function (a, b) { return b.players - a.players || (a.name < b.name ? -1 : 1); }),
          next: next.sort(function (a, b) { return (a.at || Infinity) - (b.at || Infinity); }), ran: ran, isNew: !mock.used && !mock.busy
        };
      });
    });
  }

  // ---- drawing --------------------------------------------------------------------------------------------------------------
  function open(kind, name, runs) {
    if (!facts[kind].some(function (one) { return one.name === name; })) { toast(say("example", { name: name }), "info"); return; }
    if (runs) state.detailTab = "runs";
    navigateToDefinition(kind, name);
  }
  function nameButton(kind, name, runs) {
    return el("button", { type: "button", class: "ov-name", title: name, text: name, onclick: function () { open(kind, name, runs); } });
  }
  function panel(id, title, content) {
    return el("section", { id: "ov-" + id, class: "ov-panel", "aria-labelledby": "ov-" + id + "-title", tabindex: "-1" }, [el("h3", { id: "ov-" + id + "-title", text: title })].concat(content));
  }
  // "Show all 40", and back
  function moreButton(what, count) {
    return el("button", { type: "button", id: "ov-more-" + what, class: "link btn-sm ov-more", "aria-expanded": String(!!all[what]), text: all[what] ? say("fewer") : say("all", { n: formatNumber(count) }),
      onclick: function () { all[what] = !all[what]; draw(); document.getElementById("ov-more-" + what).focus({ preventScroll: true }); } });
  }

  function head() {
    var proxy = facts.about.proxy || {};
    return el("header", { class: "configs-head" }, [
      el("div", {}, [el("h2", { text: say("title") }), el("p", { text: say("facts", { version: facts.about.version, proxy: proxy.name + " " + String(proxy.version).split(/[\s-]/)[0], time: when(STARTED) }) })]),
      state.canEdit ? withIcon(el("button", { type: "button", id: "ov-add", class: "primary", text: say("add"), onclick: function () { openPresets(); } }), "plus") : null
    ]);
  }

  function status() {
    var cards = checkupCards(facts.findings), n = facts.findings.length;
    var fault = facts.findings.some(function (finding) { return finding.level === "fault"; });
    var again = withIcon(el("button", { type: "button", id: "checkup-again", class: "link btn-sm", text: t("ui.checkup.again"), onclick: function () { loadCheckup(true); } }), "refresh");
    var rows = (all.needs ? cards : cards.slice(0, FEW)).map(function (card) {
      var runs = card.findings.some(function (finding) { return !!finding.says; });
      var opens = !!facts[card.kind] && !!card.name;   // a file that cannot be read has nothing to open
      return el("li", { class: "ov-need" }, [
        el("div", { class: "ov-need-text" }, [
          el("strong", {}, [opens ? el("span", { class: "checkup-kind is-" + card.kind, role: "img", "aria-label": t("nav." + card.kind), title: t("nav." + card.kind) }) : null, el("span", { text: card.name || card.file })])
        ].concat(card.findings.map(function (finding) {
          var words = finding.level === "fault" ? t("ui.checkup.fault") : t("ui.checkup.hint");
          return el("p", {}, [el("span", { class: "dryrun-mark is-" + (finding.level === "fault" ? "fail" : "unsure"), role: "img", "aria-label": words, title: words }), el("span", { text: finding.says ? finding.says() : dryRunServerWords(finding) })]);
        }))),
        opens ? el("button", { type: "button", class: "link btn-sm", text: t("ui.checkup.open"), "aria-label": t("ui.checkup.openName", { name: card.name }), onclick: function () { open(card.kind, card.name, runs); } }) : null
      ]);
    });
    return el("section", { class: "ov-status", "aria-labelledby": "ov-status-title" }, [
      el("div", { class: "ov-status-head" }, [
        el("span", { class: "dryrun-mark is-" + (fault ? "fail" : n ? "unsure" : "pass"), "aria-hidden": "true" }),
        el("div", { class: "ov-status-text", role: "status" }, [
          el("h3", { id: "ov-status-title", text: n ? several("needs", n) : say("fine") }),
          el("p", { text: t("ui.checkup.looked", { commands: facts.count.commands.on, triggers: facts.count.triggers.on }) })
        ]),
        again
      ]),
      rows.length ? el("ul", { class: "ov-needs" }, rows) : null,
      cards.length > FEW ? moreButton("needs", cards.length) : null,
      state.draft ? el("p", { class: "ov-draft", text: t("ui.checkup.draft") }) : null
    ]);
  }

  // a number, and a way to what is behind it when there is something
  function tile(id, label, value, side, onclick) {
    live[id] = el("span", { class: "ov-tile-value", text: value });
    live[id + "-side"] = el("span", { class: "ov-tile-side" }, side);
    var words = [el("span", { class: "ov-tile-label", text: label }), live[id], live[id + "-side"]];
    return el("li", {}, [onclick ? el("button", { type: "button", id: "ov-tile-" + id, class: "ov-tile", onclick: onclick }, words) : el("div", { id: "ov-tile-" + id, class: "ov-tile" }, words)]);
  }
  function show(id) {
    var part = document.getElementById("ov-" + id);
    part.scrollIntoView({ block: "nearest", behavior: scrollBehavior() });
    part.focus({ preventScroll: true });
    // the page's own short ring, for when the panel is in view already and nothing else would show
    part.classList.remove("flow-flash");
    void part.offsetWidth;
    part.classList.add("flow-flash");
    setTimeout(function () { part.classList.remove("flow-flash"); }, 1400);
  }
  function kindTile(kind) {
    var count = facts.count[kind];
    return tile(kind, say(kind), formatNumber(count.on), [count.off ? several("off", count.off) : say("noneOff")], function () { document.querySelector('.tab[data-kind="' + kind + '"]').click(); });
  }
  function onWords() {
    var busy = facts.servers.filter(function (one) { return one.players; }).length;
    return busy ? several("onServers", busy, { all: formatNumber(facts.servers.length) }) : say("onNone");
  }
  function tiles() {
    var failed = sum(facts.ran, function (one) { return one.failed; });
    return el("ul", { class: "ov-tiles" }, [
      tile("players", say("players"), formatNumber(sum(facts.servers, function (one) { return one.players; })), [onWords()], function () { show("servers"); }),
      kindTile("commands"), kindTile("triggers"),
      tile("runs", say("runs"), formatNumber(sum(facts.ran, function (one) { return one.runs; })),
        [say("since", { time: when(STARTED) })].concat(failed ? [", ", el("span", { class: "ov-failed", text: say("failed", { n: formatNumber(failed) }) })] : []), facts.ran.length ? function () { show("ran"); } : null)
    ]);
  }

  function serversPanel() {
    var shown = all.servers ? facts.servers : facts.servers.slice(0, FEW), rest = facts.servers.slice(shown.length);
    live.bars = {};
    var rows = shown.map(function (one) {
      var bar = el("span", { class: "ov-bar" }), value = el("span", { class: "ov-num" });
      live.bars[one.name] = { bar: bar, value: value };
      return el("li", { class: "ov-server" }, [el("span", { class: "ov-server-name", title: one.name, text: one.name }), el("span", { class: "ov-track", "aria-hidden": "true" }, [bar]), value]);
    });
    live.rest = rest.length ? el("span", { class: "ov-num" }) : null;
    var list = el("ul", { class: "ov-servers" + (all.servers ? " is-all" : ""), tabindex: all.servers ? "0" : null, "aria-labelledby": "ov-servers-title" }, rows);
    // as wide as the longest name of them all, so the bars start at the same place with five rows and with forty
    list.style.setProperty("--ov-name", facts.servers.reduce(function (most, one) { return Math.max(most, one.name.length); }, 5) + "ch");
    return panel("servers", say("servers"), [
      list,
      rest.length || all.servers ? el("div", { class: "ov-rest" }, [moreButton("servers", facts.servers.length), rest.length ? el("span", { class: "ov-rest-name", text: several("moreServers", rest.length) }) : null, live.rest]) : null
    ]);
  }

  function nextPanel() {
    return panel("next", say("next"), [facts.next.length ? el("ul", { class: "ov-next" }, facts.next.map(function (one) {
      return el("li", {}, [
        M.glyph(one.at ? "calendar" : "repeat"), nameButton("triggers", one.name),
        el("span", { class: "ov-when", text: one.at ? say("at", { time: clock(one.at), left: away(one.at) }) : say("every", { every: M.spoken(one.every) }) })
      ]);
    })) : el("p", { class: "ov-none", text: say("nextNone") })]);
  }

  function ranPanel() {
    live.ran = {};
    return panel("ran", say("lately"), [el("table", { class: "ov-table" }, [
      el("thead", {}, [el("tr", {}, [el("th", { scope: "col", text: say("trigger") }), el("th", { scope: "col", class: "ov-num", text: say("count") }), el("th", { scope: "col", class: "ov-num", text: say("last") })])]),
      el("tbody", {}, (all.ran ? facts.ran : facts.ran.slice(0, FEW_RAN)).map(function (one) {
        var runs = el("td", { class: "ov-num" }), last = el("td", { class: "ov-num" });
        live.ran[one.name] = { runs: runs, last: last };
        return el("tr", {}, [
          el("td", {}, [el("div", { class: "ov-ran" }, [nameButton("triggers", one.name, true), one.failed ? el("span", { class: "badge err", text: say("failed", { n: formatNumber(one.failed) }) }) : null])]), runs, last
        ]);
      }))
    ]), facts.ran.length > FEW_RAN ? moreButton("ran", facts.ran.length) : null]);
  }

  function put(node, text) { if (node && node.textContent !== text) node.textContent = text; }
  function fillNumbers() {
    var most = Math.max.apply(null, [1].concat(facts.servers.map(function (one) { return one.players; })));
    var shown = 0;
    put(live.players, formatNumber(sum(facts.servers, function (one) { return one.players; })));
    put(live["players-side"], onWords());
    put(live.runs, formatNumber(sum(facts.ran, function (one) { return one.runs; })));
    facts.servers.forEach(function (one) {
      var row = live.bars[one.name];
      if (!row) return;
      shown += one.players;
      put(row.value, formatNumber(one.players));
      row.bar.style.width = one.players ? Math.max(2, Math.round(one.players / most * 1000) / 10) + "%" : "0";
    });
    put(live.rest, formatNumber(sum(facts.servers, function (one) { return one.players; }) - shown));
    facts.ran.forEach(function (one) { put(live.ran[one.name] && live.ran[one.name].runs, formatNumber(one.runs)); put(live.ran[one.name] && live.ran[one.name].last, when(one.last)); });
  }

  function draw(failure) {
    var host = document.getElementById("checkup-host");
    if (!host || !state.checkupOpen) return;
    host.classList.add("is-overview");
    host.setAttribute("aria-label", say("title"));
    host.textContent = "";
    if (failure) { host.appendChild(errorBox(failure, function () { loadCheckup(true); })); return; }
    if (!facts) return;
    live = {};
    var before = facts.isNew ? [M.startPage("overview")] : [], side = [serversPanel(), nextPanel()];
    // until a trigger has run, the two parts on the left stand beside each other
    [head()].concat(before, [status(), tiles(), el("div", { class: "ov-columns" + (all.servers ? " is-long" : "") }, facts.ran.length ? [el("div", { class: "ov-side" }, side), ranPanel()] : side)])
      .forEach(function (part) { host.appendChild(part); });
    fillNumbers();
  }

  // people come and go, and triggers run
  function pass() {
    if (!state.checkupOpen || !facts || !mock.busy || document.hidden) return;
    facts.servers.forEach(function (one, place) {
      if (!one.players) return;
      one.players = Math.max(1, one.players + [1, -1, 0, 2, -2, 0, 1][(place * 5 + asked) % 7]);
    });
    facts.ran.forEach(function (one, place) {
      if (place > 4 || place > 2 && (asked + place) % 9) return;   // the last three wait for a time, a rank or a start
      one.runs += place ? 1 : 14;
      one.last = Date.now();
    });
    asked++;
    fillNumbers();
  }

  // ---- in the place of Check-up ----------------------------------------------------------------------------------------------
  var seq = 0;
  window.loadCheckup = function (again) {
    var mine = ++seq, button = document.getElementById("checkup-again");
    if (button) { button.disabled = true; button.setAttribute("aria-busy", "true"); }
    M.learnUsed().then(gather).then(function (got) {
      if (mine !== seq || !state.checkupOpen) return;
      facts = got;
      draw();
      if (again && document.getElementById("checkup-again")) document.getElementById("checkup-again").focus();
      if (!timer) timer = setInterval(pass, REFRESH);
    }, function (error) { if (mine === seq) draw(t("ui.checkup.failed") + (error && error.message ? " " + error.message : "")); });
  };
  window.renderCheckup = function () { draw(); };
  var plainT = window.t;
  window.t = function (key) {
    if (key === "nav.checkup") return say("title");
    if (key === "nav.checkupTitle") return say("menu");
    return plainT.apply(this, arguments);
  };
  var tab = document.getElementById("checkup-tab");
  tab.parentNode.insertBefore(tab, tab.parentNode.firstChild);
  // the first screen after signing in, unless a link or a reload names another one
  var plainWiki = window.restoreWikiFloat;
  window.restoreWikiFloat = function () {
    if (firstVisit && !state.helpOpen && !state.backupsOpen && !state.configsOpen && !state.aboutOpen && !state.checkupOpen) showCheckup();
    firstVisit = false;
    return plainWiki.apply(this, arguments);
  };
})();
