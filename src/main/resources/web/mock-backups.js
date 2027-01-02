"use strict";
// Saved versions for the mock server: the twin of BackupRestoreRoutes. default.yaml has three versions, the second one pinned; the
// file of old.yml is gone and its one version cannot be restored. VC_MOCK_MANY=1: 600 more files, and 74 versions of each.
var HOUR = 3600000, DAY = 24 * HOUR;

module.exports = function (mock) {
  var gone = Object.create(null), pinned = { b2c3d4e5f6071829: true }, codes = Object.create(null);
  function one(id, ago, size, more) { return Object.assign({ id: id, timestamp: Date.now() - ago, sizeBytes: size, restorable: true, protectedSnapshot: !!pinned[id], targetExists: true }, more); }
  function versions(name) {
    var all = name === "old.yml" ? [one("d4e5f60718293a4b", DAY, 512, { restorable: false, targetExists: false, unavailableReason: "The file no longer exists." })]
      : [one("a1b2c3d4e5f60718", HOUR, 2150), one("b2c3d4e5f6071829", DAY + HOUR, 2101), one("c3d4e5f60718293a", 2 * DAY, 1984)];
    if (mock.many && name !== "old.yml") for (var i = 0; i < 71; i++) all.push(one("f" + (1e14 + i * 7919).toString(16), 2 * DAY + (i + 1) * 7 * HOUR, 1900 - i * 11));
    return all.filter(function (backup) { return !gone[name + backup.id]; });
  }
  function files(kind) {
    var all = ["default.yaml", "old.yml"];
    if (mock.many) for (var i = 0; i < 600; i++) all.push(["lobby", "survival", "skyblock", "bedwars", "event", "shop", "quest", "vote"][i % 8] + "-" + (i + 1) + ".yml");
    return all.map(function (name, at) { var list = versions(name); return list.length ? { kind: kind, targetName: name, targetPath: kind + "/" + name, targetExists: list[0].targetExists, count: list.length, newest: list[0].timestamp - at * 60000 } : null; }).filter(Boolean);
  }
  function paged(list, query) {
    var size = Math.max(1, Number(query.get("pageSize")) || 20), pages = Math.max(1, Math.ceil(list.length / size)), page = Math.max(1, Math.min(pages, Number(query.get("page")) || 1));
    return { page: page, pageSize: size, pages: pages, total: list.length, items: list.slice((page - 1) * size, page * size) };
  }
  function diff(text) { return text.map(function (line) { return { op: line.charAt(0), text: line.slice(1) }; }); }
  function preview(id) {
    var bad = id === "d4e5f60718293a4b";
    return { backup: Object.assign(versions(bad ? "old.yml" : "default.yaml").filter(function (backup) { return backup.id === id; })[0] || one(id, 3 * DAY, 1500), { targetPath: bad ? "triggers/old.yml" : "triggers/default.yaml" }),
      operation: bad ? "recreate" : "replace", privileged: false, wouldBeAccepted: !bad, validation: { ok: !bad, errors: 0, warnings: 0, feedback: [] }, diffUnavailable: false, diffTruncated: false,
      diff: bad ? [] : diff([" welcome:", "   on: first_join", "-  enabled: false", "+  enabled: true", "   actions:", "     - type: title", "-      title: \"<gold>Welcome\"", "+      title: \"<green>Welcome to %server%\"", "+      subtitle: \"Type /rules first\""]) };
  }

  return function handle(req, res, url, body, editor) {
    var part, path = url.pathname, query = url.searchParams, page;
    if (path === "/api/backups") {
      var kind = query.get("kind") === "triggers" ? "triggers" : "commands"; page = paged(files(kind), query);
      return mock.send(res, 200, { kind: kind, page: page.page, pageSize: page.pageSize, pages: page.pages, total: page.total, groups: page.items });
    }
    if ((part = /^\/api\/backups\/preview\/([^/]+)$/.exec(path))) return mock.send(res, 200, preview(part[1]));
    if (req.method === "GET" && (part = /^\/api\/backups\/(commands|triggers)\/([^/]+)$/.exec(path))) {
      var name = decodeURIComponent(part[2]); page = paged(versions(name), query);
      return mock.send(res, 200, { kind: part[1], targetName: name, targetPath: part[1] + "/" + name, page: page.page, pageSize: page.pageSize, pages: page.pages, total: page.total, backups: page.items });
    }
    if (req.method === "GET" && (part = /^\/api\/backups\/restore\/([^/]+)$/.exec(path))) return mock.send(res, 200, codes[part[1]] ? { status: "pending" } : { status: "unknown" });
    if (!editor) return mock.send(res, 403, { message: "Read-only session." });
    if (path === "/api/backups/protect") { pinned[body.id] = !!body.protected; return mock.send(res, 200, { protected: !!body.protected }); }
    if (path === "/api/backups/delete") { ["default.yaml", "old.yml"].forEach(function (name) { gone[name + body.id] = true; }); return mock.send(res, 200, { deleted: true }); }
    if (path === "/api/backups/restore") { codes.MOCK7 = body.id; return mock.send(res, 200, { code: "MOCK7", command: "/velocityconduit weditor restore MOCK7 confirm" }); }
    return mock.send(res, 404, { message: "no such backup route" });
  };
};
