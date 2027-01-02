"use strict";
// Recent runs for the mock server: the twin of HistoryRoutes, and of TriggerLinks for the map of who starts whom.
var DAY = 24 * 3600 * 1000, SPANS = { "24h": DAY, "7d": 7 * DAY, "30d": 30 * DAY };
var CAPACITY = 20000, LIMIT = 50, MOST = 1000;

module.exports = function (mock) {
  // on-join has an entry of every outcome, and 70 older ones from the days before; the other triggers have nothing yet
  function rows(now) {
    function row(ago, count, outcome, player, event, key, params, english) {
      return { first: now - ago - (count - 1) * 60000, last: now - ago, count: count, outcome: outcome, trigger: "on-join", event: event, player: player, message: english, text: key ? { key: key, params: params } : null };
    }
    var all = [
      row(20000, 1, "ran", "Alex", "join", null, null, null),
      row(45000, 3, "skipped", "Bea", "join", "runtime.history.skipped.conditions", { condition: "server: [survival]" }, "condition not met: server: [survival]"),
      row(90000, 1, "failed", "Alex", "join", "runtime.history.failed.action", { action: "connect", reason: { key: "raw", params: { text: "the server 'lobby' is offline" } } }, "action connect failed: the server 'lobby' is offline"),
      row(120000, 2, "skipped", "Cy", "join", "runtime.history.skipped.cooldown", { cooldown: "10m" }, "on cooldown (10m between runs)"),
      row(300000, 1, "stopped", "Alex", "chain", "runtime.history.stopped.limit", { limit: { key: "log.trigger.limitRuns", params: { count: "100" } }, caller: "on-join" }, "chain.max-runs (100) reached (called by 'on-join'); the rest of this branch did not run"),
      row(600000, 1, "ran", "Bea", "join", null, null, null)
    ];
    for (var i = 0; i < 70; i++) {
      var ago = DAY + 3600000 + i * 7 * 3600000;
      all.push(i % 6 === 5 ? row(ago, 1, "skipped", "Guest" + i, "join", "runtime.history.skipped.conditions", { condition: "server: [survival]" }, "condition not met: server: [survival]") : row(ago, 1, "ran", "Guest" + i, "join", null, null, null));
    }
    all.push(Object.assign(row(70000, 1, "ran", "Alex", "first_join", null, null, null), { trigger: "on-first-join" }));
    return all.sort(function (a, b) { return b.last - a.last; });
  }

  function history(res, query) {
    var player = query.get("player"), name = query.get("trigger"), now = Date.now(), span = query.has("span") ? SPANS[query.get("span")] || DAY : 0;
    if (!player && !name) return mock.send(res, 400, { message: "name one trigger: ?trigger= followed by its name (at most 128 characters)" });
    var found = rows(now).filter(function (row) { return player ? String(row.player).toLowerCase() === player.toLowerCase() : row.trigger === name; })
      .filter(function (row) { return span ? row.last >= now - span : row.last >= now - DAY; });
    var counts = { ran: 0, failed: 0, skipped: 0, stopped: 0 };
    found.forEach(function (row) { counts[row.outcome] += row.count; });
    if (query.get("outcome")) found = found.filter(function (row) { return row.outcome === query.get("outcome"); });
    var limit = /^\d{1,6}$/.test(query.get("limit") || "") ? Math.max(1, Math.min(MOST, Number(query.get("limit")))) : LIMIT;
    var entry = mock.store.triggers[name], loaded = !!entry && entry.enabled !== false, out = player ? { player: player } : { trigger: name, loaded: loaded, events: loaded ? (entry.on || []).slice().sort() : [] };
    return mock.send(res, 200, Object.assign(out, { available: true, capacity: CAPACITY, since: mock.started, counted: now - 12 * DAY, counts: counts, total: found.length,
      entries: found.slice(0, limit).map(function (row) { var one = Object.assign({}, row); if (!player) delete one.trigger; return one; }) }));
  }

  function links(res, store) {
    function of(kind) {
      return Object.keys(store[kind]).map(function (name) {
        var one = store[kind][name], out = [];
        function look(actions, number, slot) {
          (actions || []).forEach(function (action, at) {
            var fields = action.fields || action, outer = number || at + 1;
            (action.type === "run_trigger" ? [fields.trigger] : action.type === "run_random" ? [].concat(fields.triggers || []) : []).filter(Boolean)
              .forEach(function (target) { out.push(Object.assign({ name: target, relation: action.type, action: outer }, slot ? { slot: slot } : {})); });
            ["actions", "else", "otherwise", "on_close"].forEach(function (key) { if (Array.isArray(fields[key])) look(fields[key], outer, slot); });
            ["branches", "items", "parts"].forEach(function (key) { if (Array.isArray(fields[key])) fields[key].forEach(function (branch) { look(branch && branch.actions, outer, slot); }); });
          });
        }
        look(one.actions, 0, null);
        ["on_failure", "on_error"].forEach(function (slot) { if (Array.isArray(one[slot])) look(one[slot], 0, slot); });
        if (kind === "triggers") (one.then || []).forEach(function (target) { out.push({ name: target, relation: "then" }); });
        return Object.assign({ name: name, file: one.file, enabled: one.enabled !== false, out: out }, kind === "triggers" ? { events: one.on || [] } : {});
      }).filter(function (one) { return kind === "triggers" || one.out.length; });
    }
    return mock.send(res, 200, { triggers: of("triggers"), commands: of("commands") });
  }

  return { history: history, links: links };
};
