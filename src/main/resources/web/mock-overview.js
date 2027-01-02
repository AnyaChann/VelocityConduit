"use strict";
// M40a: GET /api/overview and /api/overview/live of the local mock (mock-server.js), in the shapes of
// web/OverviewRoutes.java. The numbers stand still until a test hook moves one. Development only: the build leaves this
// file out of the JAR.
//
//   /__mock/overview/run/<trigger>    the trigger runs
//   /__mock/overview/fail/<trigger>   it runs, and one of its actions fails
//   /__mock/overview/tick/<trigger>   the clock has started it, so its next time is a later one
//   /__mock/overview/join/<server>    one more player is on that server   (leave/<server>: one fewer)
//   /__mock/overview/server/<server>  a server is added to the proxy
//   /__mock/overview/load             the definitions are loaded again, as after somebody's change
//   /__mock/overview/clear            somebody empties the run history
//   /__mock/overview/work/<name>      a command or trigger ran and was 5 ms of work; a new one is a row more
//   /__mock/overview/slow/<count>     so many tasks stand in line behind slow ones

var MINUTE = 60000, HOUR = 60 * MINUTE, DAY = 24 * HOUR;
var UNITS = { s: 1000, m: MINUTE, h: HOUR, d: DAY };

// name, runs, failed, seconds since the last run
var USED = [["on-join", 128, 1, 20], ["after-welcome", 128, 0, 25], ["on-first-join", 9, 0, 600], ["on-command", 31, 0, 1900]];
var BUSY = [["lobby-hello", 3861, 0, 4], ["afk-warning", 655, 0, 31], ["vote-reward", 412, 3, 95], ["first-steps", 214, 0, 160], ["staff-join", 96, 0, 840],
  ["news", 9920, 0, 1020], ["rank-up", 37, 0, 1500], ["event-winner", 6, 0, 2900], ["shop-thanks", 4, 0, 5200], ["back-after-a-week", 11, 0, 6100],
  ["birthday", 2, 0, 9800], ["on-proxy-start", 1, 0, 9900]];
var BUSY_CLOCK = { "evening-quiz": { at: ["20:00"] }, "daily-restart-warning": { at: ["04:55"], timezone: "Asia/Ho_Chi_Minh" }, "new-york-morning": { at: ["09:00"], timezone: "America/New_York" },
  "weekend-double-coins": { at: ["10:00", "18:30"] }, news: { every: "30m" }, "vote-reminder": { every: "1h 30m" }, "tab-list-tip": { every: "45s" } };

// M43b: what the plugin was busy with: kind, name, runs, microseconds of work, the longest, waiting, slowed down
var WORK = [["triggers", "on-join", 128, 41200, 2100, 3, 0], ["commands", "welcome", 212, 18400, 900, 0, 0], ["triggers", "after-welcome", 128, 9700, 310, 0, 0], ["triggers", "deleted-since", 12, 800, 90, 0, 0]];
var BUSY_WORK = [["triggers", "lobby-hello", 3861, 1920000, 14200, 212, 0], ["commands", "welcome", 5210, 803000, 6100, 0, 0], ["triggers", "news", 9920, 512000, 900, 0, 0], ["triggers", "rank-up", 1210, 208000, 640, 1, 1180],
  ["triggers", "vote-reward", 412, 96000, 8800, 36, 0], ["commands", "welcome_back", 377, 21000, 400, 0, 0], ["triggers", "afk-warning", 655, 18000, 260, 0, 0]];

module.exports = function (mock) {
  var started = mock.started, since = started, loads = 1, added = {}, extraServers = [], behind = 0;
  var work = (mock.fresh ? [] : mock.busy ? BUSY_WORK : WORK).map(function (row) { return row.slice(); });
  var runs = Object.create(null), ticked = Object.create(null);

  // a busy network has about a hundred triggers, so that a name on the page leads somewhere
  if (mock.busy) {
    BUSY.map(function (row) { return row[0]; }).concat(Object.keys(BUSY_CLOCK)).forEach(function (name) { add(name, BUSY_CLOCK[name]); });
    for (var number = 1; Object.keys(mock.store.triggers).length < 100; number++) add("quest-" + number + "-done", null);
  }
  function add(name, clock) {
    if (mock.store.triggers[name]) return;
    var on = !clock ? "join" : clock.every ? "interval" : "schedule";
    mock.store.triggers[name] = Object.assign({ type: on, enabled: true, on: [on], origin: "manual", file: "triggers/network.yml",
      actions: [{ type: "message", fields: { message: "&a" + name }, foreign: [] }] }, clock || {});
  }

  (mock.fresh ? [] : mock.busy ? BUSY : USED).concat(mock.many ? mock.many.used : []).forEach(function (row) {
    var last = Math.max(started, Date.now() - row[3] * 1000);
    runs[row[0]] = { name: row[0], runs: row[1], failed: row[2], last: last, lastFailed: row[2] ? last : 0, unchanged: true, earlier: [row[1], row[2]] };
  });
  // the days before: every day about as much as the last one
  function lately(one, days) { var more = one.earlier || [0, 0]; return { name: one.name, runs: one.runs + more[0] * (days - 1), failed: one.failed + more[1] * (days - 1), last: one.last }; }

  function loaded(kind) { return Object.keys(mock.store[kind]).filter(function (name) { return mock.store[kind][name].enabled !== false; }); }
  function count(kind) { var on = loaded(kind).length; return { on: on, off: Object.keys(mock.store[kind]).length - on }; }
  function needsLook(one) { return one.failed > 0 && one.unchanged; }

  function servers() {
    var on = Object.create(null);
    Object.keys(mock.players).forEach(function (name) { on[mock.players[name].server] = (on[mock.players[name].server] || 0) + 1; });
    return mock.servers.concat(extraServers).sort().map(function (name) { return { name: name, players: Math.max(0, (on[name] || 0) + (added[name] || 0)) }; });
  }

  // when a time of day comes next, by this machine's clock; the page only shows it, so the zone need not fit
  function nextAt(time, after) {
    var parts = time.split(":"), at = new Date(after);
    at.setHours(Number(parts[0]), Number(parts[1]), 0, 0);
    if (at.getTime() <= after) at.setDate(at.getDate() + 1);
    return at.getTime();
  }
  function upcoming(now) {
    var zone = Intl.DateTimeFormat().resolvedOptions().timeZone, out = [];
    loaded("triggers").forEach(function (name) {
      var trigger = mock.store.triggers[name];
      if (trigger.at) {
        var after = Math.max(now, ticked[name] || 0);
        out.push({ name: name, at: Math.min.apply(null, trigger.at.map(function (time) { return nextAt(time, after); })), zone: trigger.timezone || zone, every: 0 });
      } else if (trigger.every) {
        var every = 0;
        String(trigger.every).replace(/(\d+)\s*([smhd])/g, function (all, amount, unit) { every += amount * UNITS[unit]; return all; });
        out.push({ name: name, at: 0, zone: "", every: every });
      }
    });
    return out.sort(function (a, b) { return (a.at || Infinity) - (b.at || Infinity) || a.every - b.every; });
  }

  function load(now) {
    var rows = work.slice().sort(function (a, b) { return b[3] - a[3]; }), look = work.length ? { runs: 0, busy: mock.busy ? 402000 : 3100, longest: mock.busy ? 3900 : 120 } : null;
    var rest = mock.busy ? { count: 31, runs: 804, busy: 9100, longest: 210 } : { count: 0, runs: 0, busy: 0, longest: 0 };
    return {
      covered: mock.fresh ? now - started + 1000 : mock.busy ? 3480000 : 47 * MINUTE, busy: rows.reduce(function (sum, row) { return sum + row[3]; }, rest.busy + (look ? look.busy : 0)),
      waiting: rows.reduce(function (sum, row) { return sum + row[5]; }, 0), behind: behind, slow: behind ? 9 : 0,
      rows: rows.map(function (row) { return { runs: row[2], busy: row[3], longest: row[4], kind: row[0], name: row[1], open: mock.store[row[0]][row[1]] ? row[1] : null, waiting: row[5], slowed: row[6] }; }),
      rest: rest, look: look
    };
  }

  function numbers(now, from, span) {
    var days = { "7d": 7, "30d": 30 }[span] || 1;
    var known = servers(), all = Object.keys(runs).map(function (name) { return runs[name]; }).sort(function (a, b) { return b.last - a.last; });
    var shown = all.filter(function (one) { return mock.store.triggers[one.name] && mock.store.triggers[one.name].enabled !== false; });
    return {
      now: now, players: known.reduce(function (sum, one) { return sum + one.players; }, 0), servers: known, commands: count("commands"), triggers: count("triggers"),
      runs: {
        span: days === 1 ? "24h" : span, since: days === 1 ? since : Math.min(since, now - Math.min(days, 12) * 24 * 60 * MINUTE),
        total: all.reduce(function (sum, one) { return sum + lately(one, days).runs; }, 0), failed: all.reduce(function (sum, one) { return sum + lately(one, days).failed; }, 0),
        triggers: shown.filter(function (one) { return one.last >= from; }).map(function (one) { return lately(one, days); }),
        needsLook: shown.filter(needsLook).map(function (one) { return one.name; })
      },
      used: work.filter(function (row) { return row[0] === "commands"; }).map(function (row) { return { name: row[1], runs: row[2] * days, last: row[7] || started, open: mock.store.commands[row[1]] ? row[1] : null }; }).concat(mock.many && mock.many.commands || [])
        .filter(function (one) { return Math.floor(one.last / 1000) >= Math.floor(from / 1000); }),
      load: load(now),
      state: [loads, since, known.length, days].join("-")
    };
  }

  // what failed lately, then one of each kind of finding of the check-up; a new server has none
  function findings() {
    function row(level, kind, name, at, key, params, message) {
      return { level: level, kind: kind, name: name, file: (mock.store[kind][name] || {}).file || kind + "/default.yaml", at: at, message: message, text: { key: key, params: params } };
    }
    var latest = Object.keys(runs).map(function (name) { return runs[name]; }).filter(needsLook).sort(function (a, b) { return b.lastFailed - a.lastFailed; });
    var failed = latest.map(function (one) {
      return row("fault", "triggers", one.name, one.lastFailed, "diag.checkUp.runsFailed", { failed: String(one.failed), runs: String(one.runs), time: "00:00",
        why: { key: "runtime.history.failed.action", params: { action: "connect", reason: { key: "runtime.connect.unreachable", params: { server: "lobby" } } } } },
        one.failed + " of " + one.runs + " runs failed. The last one (00:00): action connect failed: the server 'lobby' could not be reached");
    });
    if (mock.fresh) return failed;
    var command = Object.keys(mock.store.commands)[0], triggers = Object.keys(mock.store.triggers);
    var unknown = ["diag.checkUp.unknownServerNear", { server: "loby", near: "lobby" }, "names the server 'loby', which this proxy does not have; did you mean 'lobby'?"];
    return failed.concat(mock.many ? mock.many.findings(row) : []).concat([
      row.apply(null, ["fault", "commands", command, 0].concat(unknown)),
      row("fault", "triggers", triggers[1], 0, "diag.triggerManager.needsIntegration.absent", { event: "libertybans_punished", integration: "LibertyBans", id: "libertybans" },
        "listens to 'libertybans_punished', but LibertyBans is not installed, so it never runs"),
      row.apply(null, ["fault", "triggers", triggers[1], 0].concat(unknown)),
      row("hint", "triggers", triggers[2], 0, "diag.checkUp.twoWelcomes", { other: "welcome" }, "greets a new player, and so does 'welcome': they get both")
    ]);
  }

  function page(now, span) {
    return Object.assign(numbers(now, 0, span), { started: started, version: mock.version(), proxy: { name: "Velocity", version: "3.4.0-SNAPSHOT (git-mock)" }, fresh: mock.isFresh(), next: upcoming(now), findings: findings() });
  }

  return {
    handle: function (res, path, query) {
      var now = Date.now(), span = query.get("span");
      if (path === "/api/overview") return mock.send(res, 200, page(now, span));
      var from = Number(query.get("since")) || 0, live = numbers(now, from, span), before = Object.create(null);
      if (live.state !== query.get("state")) return mock.send(res, 200, page(now, span));
      upcoming(from).forEach(function (one) { before[one.name] = one.at; });
      live.next = upcoming(now).filter(function (one) { return one.at !== before[one.name] || ticked[one.name]; });
      return mock.send(res, 200, live);
    },
    hook: function (words) {
      var at = words.indexOf("/"), what = at < 0 ? words : words.slice(0, at), name = at < 0 ? "" : decodeURIComponent(words.slice(at + 1)), now = Date.now();
      if (what === "run" || what === "fail") {
        var one = runs[name] || (runs[name] = { name: name, runs: 0, failed: 0, last: 0, lastFailed: 0, unchanged: true });
        one.runs++;
        one.last = now;
        if (what === "fail") { one.failed++; one.lastFailed = now; one.unchanged = true; }
      } else if (what === "tick") ticked[name] = upcoming(now).filter(function (one) { return one.name === name; })[0].at;
      else if (what === "join" || what === "leave") added[name] = (added[name] || 0) + (what === "join" ? 1 : -1);
      else if (what === "work") {
        var row = work.filter(function (row) { return row[1] === name; })[0];
        if (!row) work.push(row = [mock.store.commands[name] ? "commands" : "triggers", name, 0, 0, 0, 0, 0]);
        row[2]++; row[7] = now; row[3] += 5000; row[4] = Math.max(row[4], 5000);
      } else if (what === "slow") behind = Number(name);
      else if (what === "server") extraServers.push(name);
      else if (what === "load") { loads++; Object.keys(runs).forEach(function (name) { runs[name].unchanged = false; }); }
      else if (what === "clear") { runs = Object.create(null); since = now; }
      else return false;
      return true;
    }
  };
};
