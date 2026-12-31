// M38b: Add from a preset, and Save as preset. A preset is a definition, or a few that belong together, with a handful of
// questions left open. The server reads presets, checks names and answers and fills them in; this page asks, shows the
// result and hands it to the import, which writes it. Nothing is written before Save.

var PRESET_ASK_KEYS = { server: "ui.presets.ask.server", servers: "ui.presets.ask.servers", duration: "ui.presets.ask.duration", permission: "ui.presets.ask.permission", text: "ui.presets.ask.text", time: "ui.presets.ask.time" };
// what differs from one use to the next most of the time, so it is ticked from the start
var PRESET_ASKED_FIRST = { server: true, servers: true, permission: true };

function presetAmount(preset) {
  var parts = [];
  if (preset.commands + preset.triggers < 2) return "";
  if (preset.commands) parts.push(t("ui.presets.commands", { count: preset.commands }));
  if (preset.triggers) parts.push(t("ui.presets.triggers", { count: preset.triggers }));
  return parts.join(", ");
}

function presetIcon(preset) {
  return preset.commands ? "command" : preset.triggers > 1 ? "chain" : "trigger";
}

// Search and names compare without accents and capitals, as the server does.
function presetFileId(name) {
  return foldText(name).replace(/[^\p{L}\p{N}]+/gu, "-").replace(/^-+|-+$/g, "");
}

// The preset that already has this name: capitals, accents and spaces make no difference to a file name.
function presetNamed(list, name) {
  var id = presetFileId(name);
  function same(preset) { return preset.id === id || presetFileId(preset.name) === id; }
  return list.filter(function (preset) { return preset.own && same(preset); })[0]
    || list.filter(function (preset) { return !preset.own && same(preset); })[0] || null;
}
function presetFreeName(list, name) {
  var stem = name.trim().replace(/ \d+$/, "").slice(0, 56).trim();
  for (var n = 2; n < 1000; n++) if (!presetNamed(list, stem + " " + n)) return stem + " " + n;
  return stem;
}

function loadPresets() { return api("/api/presets?lang=" + encodeURIComponent(I18N.locale)); }

// ---- the frame of these dialogs: a title row, a body that scrolls and buttons that stay in view ------------------------
// stays(): asked when somebody wants to leave; true when it takes care of that itself
function presetFrame(id, onClose, stays) {
  var before = document.activeElement;
  var title = el("div", { class: "ps-title" });
  var body = el("div", { class: "ps-body" });
  var foot = el("div", { class: "ps-foot" });
  var shut = el("button", { type: "button", class: "link icon-btn ps-close", "aria-label": t("ui.presets.close"), title: t("ui.presets.close"), onclick: leave }, [explorerActionIcon("close")]);
  var dialog = el("div", { class: "confirm-dialog ps-dialog", role: "dialog", "aria-modal": "true", "aria-labelledby": id + "-title" }, [el("div", { class: "ps-head" }, [title, shut]), body, foot]);
  var overlay = el("div", { id: id, class: "confirm-overlay ps-overlay" }, [dialog]);
  var open = true;
  function onKey(event) {
    if (!dialogHasKeys(overlay)) return;
    if (event.key === "Escape") { event.preventDefault(); leave(); return; }
    keepTabInside(dialog, event);
  }
  function leave() { if (!stays || !stays()) close(); }
  function close() {
    if (!open) return;
    open = false;
    document.removeEventListener("keydown", onKey);
    dropDialog(overlay);
    if (before && document.body.contains(before) && before.focus) before.focus();
    if (onClose) onClose();
  }
  overlay.addEventListener("mousedown", function (event) { if (event.target === overlay) leave(); });
  document.addEventListener("keydown", onKey);
  pushDialog(overlay, close);
  return {
    dialog: dialog, body: body, close: close, leave: leave,
    isOpen: function () { return open; },
    setTitle: function (heading, hint, back) {
      title.textContent = "";
      if (back) title.appendChild(el("button", { type: "button", class: "link icon-btn ps-back", "aria-label": t("ui.presets.back"), title: t("ui.presets.back"), onclick: back }, [explorerActionIcon("back")]));
      title.appendChild(el("div", null, [el("h2", { id: id + "-title", text: heading }), hint ? el("p", { text: hint }) : null]));
    },
    setBody: function (kind, nodes) {
      body.className = "ps-body " + kind;
      body.textContent = "";
      nodes.forEach(function (node) { if (node) body.appendChild(node); });
      body.scrollTop = 0;
    },
    setFoot: function (nodes) {
      foot.textContent = "";
      foot.classList.toggle("hidden", !nodes.length);
      nodes.forEach(function (node) { foot.appendChild(node); });
    },
    // What went wrong, above everything else in the body; null takes it away.
    say: function (error) {
      var old = dialog.querySelector(".ps-fail");
      if (old) old.remove();
      if (!error) return;
      if (error.status === 401) { window.fail(error); return; }
      dialog.insertBefore(el("p", { class: "ps-fail", role: "alert", text: str(error.message, t("ui.error.unexpected")) }), body);
    }
  };
}

function presetWide() { return window.matchMedia("(min-width: 821px)").matches; }
function presetCancel(ui) { return el("button", { type: "button", class: "link", text: t("ui.presets.cancel"), onclick: ui.close }); }

// ---- Add: choose, answer, save -----------------------------------------------------------------------------------------
// upload: a preset that was just uploaded in the import dialog, to be used at once instead of being kept.
// job: one of the start page (start.js): its preset's questions come at once, under the words that were pressed;
// a link in the Wiki names only the preset.
function openPresets(upload, job) {
  if (document.getElementById("preset-overlay")) return;
  var held = false; // a plan waits on the server for its console code: leaving the dialog gives it up
  var codeTimer = null;
  var ui = presetFrame("preset-overlay", function () {
    if (codeTimer !== null) clearInterval(codeTimer);
    if (held) api("/api/import/cancel", { method: "POST", body: {} }).catch(function () { /* it expires by itself */ });
  });
  var chosen = { group: "all", query: "", scroll: 0 };
  var all = null;

  ui.setFoot([]);
  if (!upload) {
    if (job && job.name) ui.setTitle(t(job.name), t(job.text)); else ui.setTitle(t("ui.presets.title"), t("ui.presets.hint"));
    ui.dialog.querySelector(".ps-close").focus();
  }
  loadPresets().then(function (result) {
    if (!ui.isOpen()) return;
    all = result;
    var asked = job && all.presets.filter(function (preset) { return !preset.own && preset.id === job.preset; })[0];
    if (upload || asked) answer(upload || asked, asked ? job : null); else choose();
  }, ui.say);

  function reload() {
    return loadPresets().then(function (result) { all = result; });
  }

  function choose(focusId) {
    ui.say(null);
    ui.setTitle(t("ui.presets.title"), t("ui.presets.hint"));
    ui.setFoot([]);
    var search = el("input", { type: "search", id: "preset-search", placeholder: t("ui.presets.search"), "aria-label": t("ui.presets.search"), autocomplete: "off", maxlength: "80" });
    search.value = chosen.query;
    var nav = el("nav", { class: "ps-groups", "aria-label": t("ui.presets.back") });
    var results = el("div", { class: "ps-results" });
    ui.setBody("ps-choose", [el("div", { class: "ps-side" }, [el("div", { class: "search-field" }, [search]), nav]), results]);

    function groups() {
      var order = [], mine = { id: "own", label: t("ui.presets.own"), list: [] };
      all.presets.forEach(function (preset) {
        if (preset.own) { mine.list.push(preset); return; }
        var group = order.filter(function (one) { return one.id === preset.group; })[0];
        if (!group) order.push(group = { id: preset.group, label: t("preset.group." + preset.group), list: [] });
        group.list.push(preset);
      });
      // the open tab's own kind comes first
      var fits = function (group) { return group.list.some(function (preset) { return state.kind === "triggers" ? !preset.commands : preset.commands; }); };
      order = order.filter(fits).concat(order.filter(function (group) { return !fits(group); }));
      return mine.list.length || chosen.group === "own" ? [mine].concat(order) : order.concat([mine]);
    }
    function matches(preset) {
      var needle = foldText(chosen.query.trim());
      var words = [preset.name, preset.description, preset.words].concat(preset.needs.map(function (need) { return need.label; }));
      return !needle || foldText(words.join(" ")).indexOf(needle) >= 0;
    }
    function drawNav() {
      nav.textContent = "";
      [{ id: "all", label: t("ui.presets.all"), list: all.presets }].concat(groups()).forEach(function (group) {
        nav.appendChild(el("button", {
          type: "button", class: "ps-group", id: "preset-group-" + group.id, "aria-pressed": String(chosen.group === group.id && !chosen.query),
          onclick: function () {
            chosen.group = group.id; chosen.query = search.value = ""; chosen.scroll = 0;
            drawNav(); drawResults();
            document.getElementById("preset-group-" + group.id).focus();
          }
        }, [el("span", { text: group.label }), el("span", { class: "ps-count", text: String(group.list.length) })]));
      });
    }
    function drawResults() {
      var shown = 0;
      results.textContent = "";
      if (!chosen.query && chosen.group === "all") {
        // the Overview belongs to neither kind, so it offers both
        results.appendChild(el("div", { class: "ps-rows ps-blank" }, (state.overviewOpen ? ["commands", "triggers"] : [state.kind]).map(function (kind) {
          return row({
            icon: "plus", name: t(kind === "triggers" ? "ui.presets.blankTrigger" : "ui.presets.blankCommand"), text: t("ui.presets.blankText"),
            id: "preset-blank" + (state.overviewOpen ? "-" + kind : ""), open: function () { ui.close(); openBlank(kind); }
          });
        })));
      }
      groups().forEach(function (group) {
        if (!chosen.query && chosen.group !== "all" && chosen.group !== group.id) return;
        var list = chosen.query ? group.list.filter(matches) : group.list;
        shown += list.length;
        if (!list.length && (chosen.query || chosen.group !== group.id)) return;
        results.appendChild(el("h3", { class: "ps-heading", text: group.label }));
        results.appendChild(list.length ? el("div", { class: "ps-rows" }, list.map(presetRow)) : el("p", { class: "ps-empty", text: t("ui.presets.ownNone") }));
      });
      if (chosen.query && !shown) {
        results.appendChild(el("div", { class: "ps-nothing" }, [el("p", { role: "status", text: t("ui.presets.none", { query: chosen.query.trim() }) }),
          el("button", { type: "button", class: "link btn-sm", text: t("ui.presets.clear"), onclick: function () { chosen.query = search.value = ""; drawNav(); drawResults(); search.focus(); } })]));
      }
      results.scrollTop = chosen.scroll;
    }
    function presetRow(preset) {
      var marks = [];
      var amount = presetAmount(preset);
      if (amount) marks.push(el("span", { text: amount }));
      preset.needs.forEach(function (need) { marks.push(el("span", { class: need.present ? null : "ps-mark-warn", text: t("ui.presets.needs", { plugin: need.label }) })); });
      if (preset.privileged) marks.push(el("span", { text: t("ui.presets.console") }));
      return row({
        id: "preset-" + (preset.own ? "own-" : "") + preset.id, icon: presetIcon(preset), name: preset.name, marks: marks, preset: preset.own ? preset : null, broken: !!preset.broken,
        text: preset.broken ? t("ui.presets.broken", { reason: diagText(preset.broken.text, preset.broken.message) }) : preset.description,
        open: function () { chosen.scroll = results.scrollTop; answer(preset); }
      });
    }
    function row(item) {
      var parts = [
        el("span", { class: "ps-icon", "aria-hidden": "true" }, [explorerActionIcon(item.icon)]),
        el("span", { class: "ps-row-text" }, [
          el("span", { class: "ps-row-name", text: item.name }),
          item.text ? el("span", { class: "ps-row-desc" + (item.broken ? " ps-mark-warn" : ""), text: item.text }) : null,
          item.marks && item.marks.length ? el("span", { class: "ps-marks" }, item.marks) : null
        ])
      ];
      // a file that cannot be read has nothing to open, only its menu
      var main = item.broken ? el("div", { class: "ps-row is-broken", id: item.id }, parts)
        : el("button", { type: "button", class: "ps-row", id: item.id, onclick: item.open }, parts.concat([el("span", { class: "ps-go", "aria-hidden": "true" }, [explorerActionIcon("chevron")])]));
      if (!item.preset) return el("div", { class: "ps-row-wrap" }, [main]);
      return el("div", { class: "ps-row-wrap has-menu" }, [main, actionMenu("preset-menu-" + item.preset.id, t("ui.presets.menu", { name: item.name }), [
        { icon: "download", label: t("ui.presets.download"), onSelect: function () { download(item.preset); } },
        { icon: "trash", label: t("ui.presets.delete"), danger: true, onSelect: function () { askDelete(item.preset); } }
      ], true)]);
    }
    function askDelete(preset) {
      showConfirmDialog({
        title: t("ui.presets.deleteTitle", { name: preset.name }), message: t("ui.presets.deleteText"), confirmLabel: t("ui.presets.delete"), cancelLabel: t("ui.presets.cancel"), danger: true,
        onConfirm: function () {
          api("/api/presets/own/" + encodeURIComponent(preset.id), { method: "DELETE" }).then(reload).then(function () {
            if (!ui.isOpen()) return;
            chosen.scroll = results.scrollTop;
            drawNav(); drawResults(); search.focus();
            toast(t("ui.presets.deleted"), "success");
          }).catch(ui.say);
        }
      });
    }

    search.addEventListener("input", function () { chosen.query = search.value; chosen.scroll = 0; drawNav(); drawResults(); });
    drawNav();
    drawResults();
    var target = focusId ? document.getElementById(focusId) : null;
    if (target) target.focus(); else if (presetWide()) search.focus(); else ui.dialog.querySelector(".ps-close").focus();
  }

  function download(preset) {
    fetch("/api/presets/own/" + encodeURIComponent(preset.id), { credentials: "same-origin", cache: "no-store" }).then(function (response) {
      if (!response.ok) return response.json().catch(function () { return null; }).then(function (body) { throw apiError(serverMessage(body, statusText(response.status)), response.status, "http", body); });
      return response.blob().then(function (blob) { saveBlob(blob, preset.id + ".yml"); toast(t("ui.export.downloaded", { file: preset.id + ".yml" }), "success"); });
    }).catch(ui.say);
  }

  // ---- the questions, with what they make beside them --------------------------------------------------------------------
  function answer(preset, job) {
    var many = preset.commands + preset.triggers > 1;
    var isCommand = preset.commands > 0;
    var missing = preset.needs.filter(function (need) { return !need.present; });
    var answers = {}, fields = {}, enabled = true, view = "preview";
    var name = null;       // what the person typed; until then the server offers one that is free and goes with the answers
    var result = null;     // the server's last answer
    var typed = 0;         // counts the changes, so a late answer to an old question is dropped
    var answered = 0;      // the change that the last answer was about
    var timer = null;
    var refused = preset.privileged && !all.canPrivileged;
    preset.inputs.forEach(function (input) { answers[input.id] = input.default; });

    var back = upload ? null : function () { typed++; clearTimeout(timer); choose("preset-" + (preset.own ? "own-" : "") + preset.id); };
    var form = el("div", { class: "ps-form" });
    var made = el("div", { class: "ps-result" });
    var save = el("button", { type: "button", class: "primary", id: "preset-save", text: t(preset.privileged ? "ui.presets.getCode" : "ui.presets.save"), disabled: refused, onclick: submit });

    missing.forEach(function (need) { form.appendChild(note("warn", t("ui.presets.missing", { plugin: need.label }))); });
    if (refused) form.appendChild(note("warn", t("ui.presets.noPrivilege", { permission: all.privilegedPermission })));
    field("name", t(many ? "ui.presets.groupName" : isCommand ? "ui.presets.types" : "ui.presets.name"), nameControl(), many || isCommand ? "" : t("ui.presets.nameHint"));
    preset.inputs.forEach(function (input) { 
      // an answer players will read is written with the same tools as any message
      field(input.id, input.label, control(input), input.help, !input.formatted ? null : function (node) {
        return textTools(node, function () {
          return { player: input.player, own: input.values.map(function (id) { return { id: id, typed: preset.commands > 0 && !((wiki.reference || {}).values || []).some(function (value) { return value.id === id; }) }; }) };
        });
      });
    });
    var track = el("button", { type: "button", role: "switch", id: "preset-enabled", class: "switch on", "aria-checked": "true", onclick: function () {
      enabled = !enabled;
      track.classList.toggle("on", enabled);
      track.setAttribute("aria-checked", String(enabled));
      ask(0);
    } }, [el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })]), el("span", { class: "switch-label", text: t("ui.presets.enable") })]);
    form.appendChild(el("div", { class: "ps-switch" }, [track]));
    if (preset.privileged && !refused) form.appendChild(note("", t("ui.presets.consoleNote")));

    show();
    decorateSelects(form.querySelectorAll("select"));
    ask(0).then(function () { if (ui.isOpen() && presetWide() && document.activeElement === fields.name.input) fields.name.input.select(); });
    if (presetWide()) fields.name.input.focus(); else ui.dialog.querySelector(back ? ".ps-back" : ".ps-close").focus();

    // also the way back from the console code: the answers are still there, only the frame is filled again
    function show() {
      ui.say(null);
      if (job && job.name) ui.setTitle(t(job.name), t(job.text), back); else ui.setTitle(preset.name, preset.description, back);
      ui.setBody("ps-answer", [form, made]);
      ui.setFoot([presetCancel(ui), save]);
    }
    function note(level, words) { return el("p", { class: "ps-note" + (level ? " " + level : ""), text: words }); }
    function nameControl() {
      var input = el("input", { type: "text", maxlength: "64", autocomplete: "off", spellcheck: "false", class: "mono" });
      input.addEventListener("input", function () { name = input.value.trim(); ask(200); });
      return isCommand && !many ? el("div", { class: "ps-slash" }, [el("span", { class: "mono", "aria-hidden": "true", text: "/" }), input]) : input;
    }
    function control(input) {
      var node, short = /^(number|duration|time)$/.test(input.type);
      if (input.type === "choice" || (input.type === "server" && all.servers.length)) {
        var options = input.type === "choice" ? input.options : all.servers.map(function (server) { return { value: server, label: server }; });
        // a preset's own server that this proxy does not have is no answer here
        if (!options.some(function (option) { return option.value === answers[input.id]; })) answers[input.id] = options[0].value;
        node = el("select", null, options.map(function (option) { return el("option", { value: option.value, text: option.label }); }));
      } else {
        node = el("input", { type: "text", autocomplete: "off", maxlength: "1000", spellcheck: input.type === "text" ? null : "false", inputmode: input.type === "number" ? "numeric" : null, class: input.type === "text" ? null : "mono" + (short ? " ps-short" : "") });
      }
      if (input.type === "servers" && all.servers.length) {
        // the same for several, and a built-in preset's own answer stands for every server that sounds like a lobby; without one, the first
        var known = (preset.own || answers[input.id] !== input.default) && answers[input.id].split(",").every(function (one) { return all.servers.indexOf(one.trim()) >= 0; }), lobbies = all.servers.filter(function (one) { return /lobby|hub/i.test(one); });
        if (!known) answers[input.id] = (lobbies.length ? lobbies.slice(0, 10) : all.servers.slice(0, 1)).join(", ");
      }
      node.value = answers[input.id];
      node.addEventListener(node.tagName === "SELECT" ? "change" : "input", function () { answers[input.id] = node.value; ask(node.tagName === "SELECT" ? 0 : 200); });
      node.addEventListener("blur", function () { fields[input.id].left = true; mark(input.id); });
      if (input.type === "servers") return el("div", null, [node, valueChips(node, { options: all.servers, list: true, id: function (part) { return "preset-in-" + input.id + "-" + part; } })]);
      return node;
    }
    function field(id, label, node, hint, tools) {
      var input = node.matches("input, select") ? node : node.querySelector("input");
      input.id = "preset-in-" + id;
      var hintNode = el("p", { class: "ps-hint", id: input.id + "-hint", text: hint || "" });
      var error = el("p", { class: "ps-error", id: input.id + "-error", role: "alert" });
      input.setAttribute("aria-describedby", hintNode.id + " " + error.id);
      // left: a wrong answer is only called wrong once the person has gone on from it
      fields[id] = { input: input, hint: hintNode, error: error, left: id === "name" };
      form.appendChild(el("div", { class: "ps-field" }, [el("label", { for: input.id, text: label }), tools ? tools(input) : null, node, hintNode, error]));
    }

    function request(path) {
      var body = { id: preset.id, own: preset.own, upload: !!upload, lang: I18N.locale, answers: answers, enabled: enabled };
      if (name !== null) body.name = name; else if (path === "plan") body.name = fields.name.input.value.trim();
      return api("/api/presets/" + path, { method: "POST", body: body });
    }
    // Asks the server what the answers make, a moment after the last key.
    function ask(wait) {
      var mine = ++typed;
      clearTimeout(timer);
      return new Promise(function (resolve) {
        timer = setTimeout(function () {
          request("preview").then(function (got) {
            if (mine === typed && ui.isOpen()) { answered = mine; take(got); }
            resolve();
          }, function (error) {
            if (mine === typed && ui.isOpen()) ui.say(error);
            resolve();
          });
        }, wait);
      });
    }
    function take(got) {
      result = got;
      ui.say(null);
      if (name === null) fields.name.input.value = got.name;
      if (many) fields.name.hint.textContent = t("ui.presets.groupHint", { names: got.definitions.map(function (d) { return d.name; }).join(", ") });
      Object.keys(fields).forEach(mark);
      draw();
    }
    function wrong(id) { return !result ? null : id === "name" ? result.nameProblem : result.answers[id] || null; }
    function mark(id) {
      var f = fields[id], row = f.left ? wrong(id) : null;
      var words = row ? diagText(row.text, row.message) : "";
      if (f.shown === words && !(row && id === "name")) return;
      f.shown = words;
      f.error.textContent = words;
      f.hint.classList.toggle("hidden", !!words);
      if (words) f.input.setAttribute("aria-invalid", "true"); else f.input.removeAttribute("aria-invalid");
      if (row && id === "name" && result.free) {
        f.error.appendChild(document.createTextNode(" "));
        f.error.appendChild(el("button", { type: "button", class: "ps-inline", text: t("ui.presets.useFree", { name: result.free }), onclick: function () { f.input.value = name = result.free; f.input.focus(); ask(0); } }));
      }
    }
    function draw() {
      var scroll = made.scrollTop, held = document.activeElement && made.contains(document.activeElement) ? document.activeElement.id : "";
      made.textContent = "";
      made.appendChild(el("div", { class: "ps-result-head" }, [el("div", { class: "preview-sim-toggle", role: "group", "aria-label": t("ui.presets.view") }, ["preview", "yaml"].map(function (id) {
        return withIcon(el("button", { type: "button", class: "link", id: "preset-view-" + id, "aria-pressed": String(view === id), text: t(id === "yaml" ? "ui.presets.yaml" : "ui.presets.preview"), onclick: function () { view = id; draw(); } }), id === "yaml" ? "code" : "eye");
      }))]));
      if (view === "yaml") made.appendChild(yamlBox("preset-yaml", result.yaml));
      else result.definitions.forEach(function (d) { made.appendChild(definition(d)); });
      made.appendChild(el("h3", { class: "ps-heading", text: t("ui.presets.gets") }));
      made.appendChild(importFiles(result.files));
      if (!enabled) made.appendChild(el("p", { class: "ps-hint", text: t("ui.presets.addedOff") }));
      if (result.plan) problems(result.plan).forEach(function (node) { made.appendChild(node); });
      made.scrollTop = scroll;
      if (held && document.getElementById(held)) document.getElementById(held).focus();
    }
    // What the checks of the import say about it, such as a server that this proxy does not have.
    function problems(plan) {
      var out = plan.block ? [el("p", { class: "export-warn", text: diagText(plan.block.text, plan.block.message) })] : [];
      plan.problems.forEach(function (row) { out.push(problemRow(row, [many ? row.definition : null, placeWords(row.where)])); });
      plan.items.forEach(function (item) {
        item.reasons.concat(item.errors).forEach(function (row) { out.push(el("p", { class: "export-warn", text: diagText(row.text, row.message) })); });
        item.problems.forEach(function (row) { out.push(problemRow(row, [many ? item.name : null, placeWords(row.where)])); });
      });
      return out;
    }
    // One definition, drawn by the editor's own preview.
    offeredConditions = all.conditionSchema;
    function definition(d) {
      var command = d.kind === "commands";
      var how = command ? d.command : d.details.length ? t("ui.presets.when", { events: typeNames(d.events), details: d.details.join(" · ") }) : typeNames(d.events);
      var player = conditionWords(all, "conditions", d.conditions), proxy = conditionWords(all, "proxy_conditions", d.proxyConditions);
      var only = player && proxy ? player + t("ui.flow.and") + proxy : player || proxy;
      return el("section", { class: "ps-def" }, [
        el("div", { class: "ps-def-head" }, [explorerActionIcon(command ? "command" : "trigger"), many ? el("strong", { class: "mono", text: d.name }) : null, el("span", { class: command ? "mono" : null, text: how })]),
        only ? el("p", { class: "ps-hint", text: t("ui.createTriggerConditionEditor.runsOnlyIf", { conditions: only }) }) : null,
        actionPreviewFromList({ items: d.items, typeInfo: d.typeInfo })
      ]);
    }

    function busy(on) { save.disabled = on || refused; }
    // What is saved is what the screen shows, so an answer given a moment ago comes first. The server then checks everything
    // again: someone may have taken the name since this screen opened.
    function submit() {
      busy(true);
      (answered === typed ? Promise.resolve() : ask(0)).then(function () {
        typed++;
        clearTimeout(timer);
        return request("plan");
      }).then(function (got) {
        if (!ui.isOpen()) return null;
        answered = typed;
        Object.keys(fields).forEach(function (id) { fields[id].left = true; });
        take(got);
        var bad = Object.keys(fields).filter(wrong)[0];
        if (bad) {
          busy(false);
          (document.getElementById(fields[bad].input.id + "-control") || fields[bad].input).focus();
          return null;
        }
        if (!got.plan || !got.plan.canReview) {
          busy(false);
          var row = made.querySelector(".export-warn, .validation-row") || made.lastChild;
          if (row) row.scrollIntoView({ block: "nearest" });
          return null;
        }
        held = true;
        return api("/api/import/review", { method: "POST", body: { planId: got.plan.planId } }).then(function (reviewed) {
          if (got.plan.privileged) return api("/api/import/apply-code", { method: "POST", body: { planId: got.plan.planId } }).then(function (code) { busy(false); if (ui.isOpen()) waitForConsole(code, got); });
          return api("/api/import/apply", { method: "POST", body: { planId: got.plan.planId, token: reviewed.token } }).then(function (applied) { finish(applied, got); });
        });
      }).catch(function (error) { busy(false); if (ui.isOpen()) ui.say(error); });
    }

    function waitForConsole(code, got) {
      function stop() { if (codeTimer !== null) { clearInterval(codeTimer); codeTimer = null; } }
      var status = el("span", { text: t("ui.import.waitingConsole") });
      var waiting = el("div", { class: "console-wait", role: "status" }, [el("span", { class: "console-wait-dot", "aria-hidden": "true" }), status]);
      ui.setTitle(t("ui.presets.confirmTitle"), t("ui.presets.confirmText"), function () { stop(); show(); save.focus(); });
      ui.dialog.querySelector(".ps-back").setAttribute("aria-label", t("ui.import.back"));
      ui.dialog.querySelector(".ps-back").title = t("ui.import.back");
      ui.setBody("ps-code", [consoleCommandBox(code.command, "preset-code"), waiting]);
      ui.setFoot([presetCancel(ui)]);
      ui.body.querySelector("button").focus();
      stop();
      codeTimer = setInterval(function () {
        if (!state.session) return;
        api("/api/import/apply-code/" + encodeURIComponent(code.code)).then(function (reply) {
          if (reply.status === "waiting" || codeTimer === null) return;
          stop();
          if (reply.status === "confirmed" && reply.applied) { finish(reply, got); return; }
          waiting.classList.add("is-over");
          status.textContent = reply.status === "confirmed" ? diagText(reply.text, reply.message) : t("ui.import.codeExpired");
        }, function () { /* a missed poll is retried */ });
      }, 2000);
    }

    function finish(applied, got) {
      held = false;
      if (applied.warning) toast(diagText(applied.warningText, applied.warning), "warn");
      presetSaved(got, enabled, all, ui.close);
    }
  }
}

// ---- Save as preset ------------------------------------------------------------------------------------------------------
// kind: "commands" or "triggers"; from: { name } for one definition, { file, path } for everything in a file.
function openSavePreset(kind, from) {
  if (document.getElementById("save-preset-overlay")) return;
  var body = { kind: kind };
  if (from.file) body.file = from.path; else body.name = from.name;
  Promise.all([api("/api/presets/source", { method: "POST", body: body }), loadPresets()]).then(function (got) {
    buildSavePreset(kind, from, got[0], got[1]);
  }).catch(function (error) {
    if (error && error.status === 401) fail(error); else toast(str(error && error.message, t("ui.error.unexpected")), "error");
  });
}

function buildSavePreset(kind, from, source, known) {
  var ui = presetFrame("save-preset-overlay");
  var taken = {}; // the pieces that go in
  var picked = {}; // what was ticked or worded, by candidate: it outlives a piece that is taken out and put back
  source.pieces.forEach(function (piece) { taken[piece.key] = true; });
  ui.setTitle(t("ui.presets.saveAsTitle", { name: from.file || from.name }), t("ui.presets.saveAsHint"));

  var title = el("input", { type: "text", id: "save-preset-name", maxlength: "60", autocomplete: "off" });
  var stem = (from.file ? from.file.replace(/\.ya?ml$/i, "") : from.name).replace(/[-_]+/g, " ").trim();
  title.value = (stem.charAt(0).toUpperCase() + stem.slice(1)).slice(0, 60);
  if (presetNamed(known.presets, title.value)) title.value = presetFreeName(known.presets, title.value);
  var description = el("input", { type: "text", id: "save-preset-description", maxlength: "200", autocomplete: "off" });
  var where = el("p", { class: "ps-hint mono", id: "save-preset-where" });
  var error = el("p", { class: "ps-error", id: "save-preset-error", role: "alert" });
  title.setAttribute("aria-describedby", where.id + " " + error.id);
  var nodes = [
    el("div", { class: "ps-field" }, [el("label", { for: title.id, text: t("ui.presets.presetName") }), title, where, error]),
    el("div", { class: "ps-field" }, [el("label", { for: description.id, text: t("ui.presets.presetDescription") }), description])
  ];

  function checkName() {
    var words = title.value.trim(), id = presetFileId(words), same = id ? presetNamed(known.presets, words) : null;
    error.textContent = "";
    if (!words) error.textContent = t("diag.preset.answer.required");
    else if (!id) error.textContent = t("diag.preset.nameNeedsLetter");
    else if (same) {
      var next = presetFreeName(known.presets, words);
      error.textContent = t(same.own ? "diag.preset.ownTaken" : "diag.preset.bundledTaken", { name: same.name }) + " ";
      error.appendChild(el("button", { type: "button", class: "ps-inline", text: t("ui.presets.useFree", { name: "“" + next + "”" }), onclick: function () { title.value = next; checkName(); title.focus(); } }));
      if (same.own) {
        error.appendChild(document.createTextNode(" · "));
        error.appendChild(el("button", { type: "button", class: "ps-inline", id: "save-preset-replace", text: t("ui.presets.replace"), onclick: function () { if (someTaken()) askReplacePreset(same, function () { keep(same.id); }); } }));
      }
    }
    var wrong = !!error.textContent;
    where.textContent = "presets/" + id + ".yml";
    where.classList.toggle("hidden", wrong);
    if (wrong) title.setAttribute("aria-invalid", "true"); else title.removeAttribute("aria-invalid");
    return !wrong;
  }

  // the definition itself always goes in; the triggers it starts, or the parts of a file, can be left out
  var listed = from.file ? source.pieces : source.pieces.slice(1);
  var partsError = el("p", { class: "ps-error", role: "alert" });
  function someTaken() {
    var some = source.pieces.some(function (piece) { return taken[piece.key]; });
    partsError.textContent = some ? "" : t("ui.presets.nothing");
    if (!some) document.getElementById("save-part-0").focus();
    return some;
  }
  if (listed.length) {
    nodes.push(el("h3", { class: "ps-heading", text: t("ui.presets.include") }), partsError,
      el("p", { class: "ps-hint", text: from.file ? t("ui.presets.inFile", { file: source.file || from.path || from.file }) : t("ui.presets.startsAlso") }),
      el("ul", { class: "ps-checks" }, listed.map(function (piece, index) {
        var box = el("input", { type: "checkbox", id: "save-part-" + index });
        box.checked = true;
        box.addEventListener("change", function () { taken[piece.key] = box.checked; if (box.checked) partsError.textContent = ""; drawAliases(); drawAsks(); });
        return el("li", null, [box, el("label", { for: box.id }, [el("span", { class: "mono", text: piece.name }), el("span", { class: "muted", text: piece.kind === "commands" ? piece.words : typeNames(typeIds(piece.words)) })])]);
      })));
  }
  var aliasNote = el("p", { class: "ps-hint" });
  function drawAliases() {
    var list = [];
    source.pieces.forEach(function (piece) { if (taken[piece.key]) piece.aliases.forEach(function (alias) { list.push("/" + alias.replace(/^\//, "")); }); });
    aliasNote.textContent = list.length ? t("ui.presets.aliasesOut", { list: list.join(", ") }) : "";
  }
  var asksHint = el("p", { class: "ps-hint" });
  var asks = el("ul", { class: "ps-asks" });
  nodes.push(aliasNote, el("h3", { class: "ps-heading", text: t("ui.presets.asks") }), asksHint, asks);

  // the first line that says something, as the player reads it
  function readable(value) {
    return renderMinecraftText(String(value)).textContent.split(/\n|<br>/).filter(function (line) { return /[\p{L}\p{N}]/u.test(line); })[0] || "";
  }
  function pieceOf(key) { return source.pieces.filter(function (piece) { return piece.key === key; })[0]; }
  function placeText(place) {
    var piece = pieceOf(place.piece);
    var at = place.step > 0 ? t("ui.presets.step", { number: place.step }) : t(piece.kind === "commands" ? "ui.presets.itself" : "ui.presets.whenRuns");
    return source.pieces.length > 1 ? piece.name + " · " + at : at;
  }
  function candidates() {
    var on = 0;
    return source.candidates.map(function (candidate) {
      var places = candidate.places.filter(function (place) { return taken[place.piece]; });
      if (!places.length || (candidate.type === "text" && !readable(candidate.value))) return null;
      var key = candidate.type + ":" + candidate.value;
      var kept = picked[key] = picked[key] || { on: !!PRESET_ASKED_FIRST[candidate.type], label: "" };
      if (kept.on && ++on > known.maxQuestions) kept.on = false;
      return { type: candidate.type, value: candidate.value, places: places, kept: kept };
    }).filter(Boolean);
  }
  function drawAsks() {
    var list = candidates(), most = known.maxQuestions;
    asksHint.textContent = !list.length ? t("ui.presets.asksNone") : t("ui.presets.asksHint") + (list.length > most ? " " + t("ui.presets.asksMost", { limit: most }) : "");
    asks.textContent = "";
    function full() {
      var room = list.filter(function (candidate) { return candidate.kept.on; }).length < most;
      Array.prototype.forEach.call(asks.querySelectorAll("input[type=checkbox]"), function (box) { box.disabled = !room && !box.checked; });
    }
    list.forEach(function (candidate, index) {
      var kept = candidate.kept, isText = candidate.type === "text";
      var box = el("input", { type: "checkbox", id: "save-ask-" + index });
      box.checked = kept.on;
      var question = el("input", { type: "text", "aria-label": t("ui.presets.question"), maxlength: "80", placeholder: t("ui.presets.question") });
      question.value = kept.label || t(PRESET_ASK_KEYS[candidate.type]);
      question.disabled = !kept.on;
      question.addEventListener("input", function () { kept.label = question.value; });
      var place = placeText(candidate.places[0]);
      var line = el("li", { class: kept.on ? "on" : null }, [box, el("label", { for: box.id }, [
        el("span", { class: "ps-ask-value" + (isText ? "" : " mono"), text: isText ? readable(candidate.value) : candidate.value }),
        el("span", { class: "muted", text: candidate.places.length > 1 ? t("ui.presets.times", { place: place, count: candidate.places.length }) : place })
      ]), question]);
      box.addEventListener("change", function () { kept.on = box.checked; line.classList.toggle("on", kept.on); question.disabled = !kept.on; full(); });
      asks.appendChild(line);
    });
    full();
  }

  // replaces: the id of the preset of yours that this one takes the place of
  function keep(replaces) {
    var button = document.getElementById("save-preset");
    var request = {
      kind: kind, lang: I18N.locale, title: title.value.trim(), description: description.value.trim(), replaces: replaces,
      pieces: source.pieces.filter(function (piece) { return taken[piece.key]; }).map(function (piece) { return piece.key; }),
      asks: candidates().filter(function (candidate) { return candidate.kept.on; }).map(function (candidate) {
        return { type: candidate.type, value: candidate.value, label: candidate.kept.label.trim() || t(PRESET_ASK_KEYS[candidate.type]) };
      })
    };
    if (from.file) request.file = from.path; else request.name = from.name;
    button.disabled = true;
    ui.say(null);
    api("/api/presets/save", { method: "POST", body: request }).then(function (preset) {
      ui.close();
      toast(t("ui.presets.kept", { name: preset.name }), "success");
    }, function (problem) {
      button.disabled = false;
      ui.say(problem);
      loadPresets().then(function (result) { known = result; checkName(); }, function () { /* the message above says enough */ });
    });
  }

  ui.setBody("ps-save", nodes);
  ui.setFoot([presetCancel(ui), el("button", { type: "button", class: "primary", id: "save-preset", text: t("ui.presets.keep"), onclick: function () {
    if (!checkName()) { title.focus(); return; }
    if (someTaken()) keep(null);
  } })]);
  title.addEventListener("input", checkName);
  checkName();
  drawAliases();
  drawAsks();
  title.focus();
  title.select();
}

function askReplacePreset(preset, proceed) {
  showConfirmDialog({
    title: t("ui.presets.replaceTitle", { name: preset.name }), message: t("ui.presets.replaceText"),
    confirmLabel: t("ui.presets.replace"), cancelLabel: t("ui.presets.cancel"), danger: true, onConfirm: proceed
  });
}

// The button above the list. The list places it again with every change of tab, language or permission.
function placePresetAdd() {
  var button = document.getElementById("preset-add");
  if (!button) return;
  button.classList.toggle("hidden", !state.canEdit);
  button.title = state.kind === "triggers" ? t("ui.buildAddDialog.addTrigger") : t("ui.buildAddDialog.addCommand");
  startSync();
}
