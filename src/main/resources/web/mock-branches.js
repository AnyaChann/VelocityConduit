"use strict";
// M43d: the lists inside an action, for the local mock (mock-server.js), as ActionLists, ActionPlace and WebViews have them. An action
// here is { type, fields, foreign, conditions: { if, until, … }, branches: [{ if | weight, actions }], lists: { else, actions, … } }.
// Development only: the build leaves this file out of the JAR.

var TURN = /\.(\d+)\.(?:(branches|items|parts)\.(\d+)\.)?([a-z_-]+)/g;
function copy(value) { return JSON.parse(JSON.stringify(value)); }

module.exports = function (mock) {
  function specs(type, kind) { return (mock.schemas[type] || []).filter(function (spec) { return spec.kind === kind; }); }
  function isInside(type, key) { return ["ACTIONS", "BRANCHES", "CONDITION_TREE", "PIECES"].some(function (kind) { return specs(type, kind).some(function (spec) { return spec.key === key; }); }); }
  function plain(list) { return list.filter(function (spec) { return ["ACTIONS", "BRANCHES", "CONDITION_TREE", "PIECES"].indexOf(spec.kind) < 0; }); }
  function freshBranch(type) { return type === "choose" ? { "if": [], actions: [] } : { weight: "1", actions: [] }; }

  // M43f: the items of a menu, the parts of a dialog: as they are written, but their actions are actions of the mock
  function piece(raw) { return raw && raw.actions ? Object.assign({}, raw, { actions: raw.actions.map(mock.action) }) : raw; }

  return {
    isInside: isInside,
    plain: plain,
    texts: function (type, fields) { var out = {}; Object.keys(fields || {}).forEach(function (key) { if (!isInside(type, key)) out[key] = fields[key]; }); return out; },
    // from the YAML of an example
    read: function (type, raw, action) {
      var out = { conditions: {} };
      specs(type, "CONDITION_TREE").forEach(function (spec) { if (raw[spec.key]) out.conditions[spec.key] = raw[spec.key]; });
      if (specs(type, "BRANCHES").length) out.branches = (raw.branches || []).map(function (one) { return Object.assign(type === "choose" ? { "if": one["if"] || [] } : { weight: String(one.weight || 1) }, { actions: (one.actions || []).map(action) }); });
      specs(type, "ACTIONS").forEach(function (spec) { if (raw[spec.key]) { out.lists = out.lists || {}; out.lists[spec.key] = raw[spec.key].map(action); } });
      specs(type, "PIECES").forEach(function (spec) { out.pieces = out.pieces || {}; out.pieces[spec.key] = (Array.isArray(raw[spec.key]) ? raw[spec.key] : []).map(piece); });
      return out;
    },
    // as the form sends it; was: the action before
    built: function (type, fields, was) {
      var out = { conditions: {} }, same = was && was.type === type;
      specs(type, "CONDITION_TREE").forEach(function (spec) {
        var tree = fields && fields[spec.key] !== undefined ? fields[spec.key] : was && (was.conditions || {})[spec.key];
        if (tree && tree.length) out.conditions[spec.key] = tree;
      });
      if (specs(type, "BRANCHES").length) out.branches = same ? was.branches : type === "random" ? [freshBranch(type), freshBranch(type)] : [freshBranch(type)];
      specs(type, "ACTIONS").forEach(function (spec) { if (same && (was.lists || {})[spec.key] || spec.required) { out.lists = out.lists || {}; out.lists[spec.key] = same && was.lists[spec.key] || []; } });
      specs(type, "PIECES").forEach(function (spec) { out.pieces = out.pieces || {}; out.pieces[spec.key] = fields && fields[spec.key] ? fields[spec.key].map(piece) : same && (was.pieces || {})[spec.key] || []; });
      return out;
    },
    find: function (list, slot) {
      var match;
      TURN.lastIndex = 0;
      while (list && (match = TURN.exec(slot || ""))) {
        var action = list[Number(match[1]) - 1], all = match[2] === "branches" ? (action || {}).branches : ((action || {}).pieces || {})[match[2]], branch = action && match[2] ? (all || [])[Number(match[3]) - 1] : null;
        if (!action || match[2] && !branch) return null;
        if (branch) list = branch.actions;
        else { action.lists = action.lists || {}; list = action.lists[match[4]] = action.lists[match[4]] || []; }
      }
      return list;
    },
    change: function (action, body) {
      var all = action.branches || [], at = body.branch;
      if (body.change === "drop") { delete action.lists[body.values.list]; return null; }
      if (body.change === "add") all.push(freshBranch(action.type));
      else if (!all[at]) return "that place is no longer there";
      else if (body.change === "copy") all.splice(at + 1, 0, copy(all[at]));
      else if (body.change === "remove") { if (all.length < 2) return "This is the last branch; remove the whole action instead."; all.splice(at, 1); }
      else if (body.change === "move") all.splice(at + body.delta, 0, all.splice(at, 1)[0]);
      else if (body.change === "set") Object.assign(all[at], body.values);
      else return "Invalid operation '" + body.change + "'.";
      return null;
    },
    view: function (action, row) {
      var out = {}, parts = [];
      if (Object.keys(action.conditions || {}).length) out.conditions = action.conditions;
      specs(action.type, "BRANCHES").forEach(function () {
        (action.branches || []).forEach(function (one, at) {
          parts.push(Object.assign({ key: "branches", number: at + 1, path: "branches." + (at + 1) + ".actions" }, one["if"] ? { conditions: one["if"] } : { weight: String(one.weight) }, { there: true, items: one.actions.map(row) }));
        });
      });
      specs(action.type, "ACTIONS").forEach(function (spec) { var list = (action.lists || {})[spec.key]; parts.push({ key: spec.key, path: spec.key, there: !!list && (spec.required || list.length > 0), items: (list || []).map(row) }); });
      specs(action.type, "PIECES").forEach(function (spec) {
        out.pieces = out.pieces || {};
        out.pieces[spec.key] = (action.pieces[spec.key] || []).map(rawPiece);
        action.pieces[spec.key].forEach(function (one, at) { if (one && one.actions) parts.push({ key: spec.key, number: at + 1, path: spec.key + "." + (at + 1) + ".actions", there: true, items: one.actions.map(row) }); });
      });
      if (parts.length) out.parts = parts;
      return out;
    },
    // The conditions nobody can work out, and those that were supposed (editor/DryRunConditions.asks)
    asks: function (raw, facts, state) {
      var self = this, suppose = facts.suppose || {};
      return (raw || []).filter(function (one) { return suppose[askKey(one)] !== undefined || (state !== "PASS" && state !== "FAIL" && self.ask([one], facts) === "UNKNOWN"); })
        .map(function (one) { var out = { key: askKey(one), conditions: [one] }; if (suppose[askKey(one)] !== undefined) out.holds = suppose[askKey(one)]; return out; });
    },
    // What an ordinary dry run can tell of conditions: a permission and a server, when they are assumed
    ask: function ask(raw, facts) {
      return (raw || []).reduce(function (all, one) {
        var key = Object.keys(one)[0], has = facts[key === "permission" ? "permissions" : key], wants = [].concat(one[key]);
        var said = (facts.suppose || {})[askKey(one)];
        var here = said !== undefined ? (said ? "PASS" : "FAIL") : key !== "permission" && key !== "server" || !has ? "UNKNOWN" : wants.some(function (want) { return [].concat(has).indexOf(want) >= 0 || [].concat(has).indexOf("*") >= 0; }) ? "PASS" : "FAIL";
        return all === "FAIL" || here === "FAIL" ? "FAIL" : all === "UNKNOWN" || here === "UNKNOWN" ? "UNKNOWN" : "PASS";
      }, "PASS");
    },
    // The lists of an action as DryRun goes through them: { key, params, state, conditions, actions }, and whether it ends there
    traced: function (action, facts) {
      var f = action.fields || {}, lists = action.lists || {}, own = action.conditions || {}, self = this, out = [], sum, certain = true;
      function add(key, params, state, conditions, actions) { out.push({ key: "preview.dry.branch." + key, params: params, state: state, conditions: conditions, actions: actions }); }
      if (action.type === "choose") {
        (action.branches || []).some(function (one, at) {
          var state = self.ask(one["if"], facts);
          add("if", { number: String(at + 1), shape: JSON.stringify(one["if"]) }, state, one["if"], one.actions);
          if (state === "PASS") certain = false;
          return state === "PASS";
        });
        if (certain && lists["else"]) add("else", {}, "INFO", null, lists["else"]);
      } else if (action.type === "random") {
        sum = action.branches.reduce(function (all, one) { return all + Number(one.weight || 1); }, 0);
        action.branches.forEach(function (one, at) { add("chance", { number: String(at + 1), percent: String(Math.round(1000 * Number(one.weight || 1) / sum) / 10) }, "INFO", null, one.actions); });
      } else if (action.type === "repeat") {
        var turns = f.times ? { key: "preview.dry.branch.times", params: { times: String(f.times) } } : { key: "preview.dry.branch." + (own["while"] ? "while" : "forGood"), params: {} };
        if (f.every) add("every", { what: turns, every: f.every }, own["while"] ? self.ask(own["while"], facts) : "INFO", own["while"], lists.actions);
        else add(turns.key.split(".").pop(), turns.params, own["while"] ? self.ask(own["while"], facts) : "INFO", own["while"], lists.actions);
      } else if (action.pieces) {
        Object.keys(action.pieces).forEach(function (key) { action.pieces[key].forEach(function (one, at) { // ids: looks only
          if (one && one.actions) add(key === "items" ? "item" : "button", { number: String(at + 1), name: String(one.button || [].concat(one.name || one.item)[0]).replace(/<[^>]*>/g, "").trim() }, one["if"] ? self.ask(one["if"], facts) : "INFO", one["if"], one.actions);
        }); });
        if (lists.on_close) add("closed", {}, "INFO", null, lists.on_close);
      } else if (action.type === "for_each") add("each", { who: f.players || "" }, own.matching ? self.ask(own.matching, { suppose: facts.suppose }) : "INFO", own.matching, lists.actions);
      else if (action.type === "wait_for") {
        if (self.ask(own.until, facts) === "PASS") { add("already", {}, "PASS", own.until); return out; }
        add("waits", {}, "UNKNOWN", own.until);
        if (lists.otherwise) add("otherwise", { within: f.within || "" }, "INFO", null, lists.otherwise);
      }
      return out;
    },
    problems: function look(list, path, where) {
      return list.reduce(function (rows, action, at) {
        var here = path + "." + (at + 1), said = where + (at + 1);
        (action.branches || []).forEach(function (one, k) {
          if (one["if"] && !one["if"].length) rows.push({ level: "ERROR", detail: "a branch needs 'if' with the conditions it runs under; what runs when no branch does belongs under 'else'",
            text: { key: "diag.actionParser.branchNeedsIf", params: {} }, field: here + ".branches." + (k + 1) + ".if", actionIndex: Number(here.split(".")[1]), where: said });
          rows = rows.concat(look(one.actions, here + ".branches." + (k + 1) + ".actions", said + " > branch " + (k + 1) + " > action "));
        });
        Object.keys(action.lists || {}).forEach(function (key) { rows = rows.concat(look(action.lists[key], here + "." + key, said + " > " + key + " > action ")); });
        return rows;
      }, []);
    }
  };
};

function askKey(one) { var key = Object.keys(one)[0]; return key + ": " + JSON.stringify(one[key]); }
function rawPiece(one) { return one && one.actions ? Object.assign({}, one, { actions: one.actions.map(require("./mock-yaml.js").rawAction) }) : one; }

// For the YAML of a definition
module.exports.raw = function (action, raw) {
  var out = {};
  Object.keys(action.conditions || {}).forEach(function (key) { out[key] = action.conditions[key]; });
  if (action.branches) out.branches = action.branches.map(function (one) { return Object.assign(one["if"] ? { "if": one["if"] } : { weight: Number(one.weight) }, { actions: one.actions.map(raw) }); });
  Object.keys(action.lists || {}).forEach(function (key) { if (action.lists[key].length || key === "actions") out[key] = action.lists[key].map(raw); });
  Object.keys(action.pieces || {}).forEach(function (key) { out[key] = action.pieces[key].map(rawPiece); });
  return out;
};
