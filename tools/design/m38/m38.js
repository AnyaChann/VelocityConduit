"use strict";

// M38b mockup: Add from a preset, and Save as preset, on top of the real Weditor page (its functions, controls, colours
// and previews). Presets of your own live in this tab only; saving changes the mock server's memory and nothing else.
(function () {
  var P = window.M38_PRESETS;
  var SERVERS = ["lobby", "survival", "creative", "minigames"];
  var OWN_KEY = "m38-own-presets";

  var W = {
    en: {
      add: "Add", find: "Search", addTitle: "Add something new", addHint: "Start from a preset and answer a few questions, or start blank.",
      search: "Search presets", all: "All", own: "Your presets", blank: { commands: "Blank command", triggers: "Blank trigger" },
      blankText: "Choose a name and a file, then build it step by step.", none: "No preset matches “{q}”.", clear: "Clear the search",
      ownNone: "Nothing here yet. Open a command or a trigger, press ⋯ and choose Save as preset.",
      console: "Uses the console", needs: "Needs {plugin}", close: "Close", back: "Presets", cancel: "Cancel",
      count: { command: ["1 command", "{n} commands"], trigger: ["1 trigger", "{n} triggers"] },
      types: "What players type", name: "Name", names: "Name for the group", nameTriggerHint: "Letters, digits, - and _.",
      nameGroupHint: "They are called {names}.", on: "Switch on as soon as it is saved", off: "It is added switched off.",
      preview: "Preview", yaml: "YAML", gets: "What gets saved", isNew: "New", save: "Save", code: "Get the console code",
      missing: "{plugin} is not on this proxy. You can add this now; it starts working once {plugin} is installed.",
      consoleNote: "This runs a console command, so the console confirms it with a one-time code.",
      taken: "“{name}” already exists. Try {free}.", useFree: "Use {free}", badName: "Use letters, digits, - and _ only.",
      required: "Fill this in.", badDuration: "Write a time such as 30s, 10m or 2h.", badTime: "Write a time of day such as 03:55.", badNumber: "Write a whole number, 1 or more.",
      saved: "Saved. {name} is on.", savedOff: "Saved. {name} is switched off.", savedMany: "Saved. All {n} are on.", savedManyOff: "Saved. All {n} are switched off.",
      confirmTitle: "Confirm in the console", confirmText: "Run this in the proxy console, or in chat with the privileged permission. The code works once, for 5 minutes.",
      copy: "Copy", pretend: "Mockup: the console confirmed it", waiting: "Waiting for the console…",
      saveAs: "Save as preset", saveAsTitle: "Save “{name}” as a preset", saveAsHint: "Use it again under another name, or hand it to someone as one file.",
      presetName: "Preset name", presetDesc: "What is it for? (optional)", include: "What goes in", startsAlso: "It starts these too:",
      asks: "What to ask each time", asksHint: "Tick what should change from one use to the next. The rest stays as it is now.", asksNone: "Nothing here looks like an answer. The preset will only ask for a name.",
      question: "Question", keep: "Save preset", see: "“{name}” is in Your presets.",
      download: "Download", del: "Delete", delTitle: "Delete the preset “{name}”?", delText: "What was made from it stays. A backup of the file is kept.", menu: "Actions for {name}", deleted: "Deleted.",
      hello: "Mockup M38: press Add beside the search, or ⋯ on a definition. Nothing leaves this page.",
      q: { server: "Which server?", duration: "How long?", permission: "Which permission?", text: "Text", time: "What time?" }, step: "action {n}", when: "when it runs", itself: "the command itself"
    },
    vi: {
      add: "Thêm", find: "Tìm kiếm", addTitle: "Thêm mới", addHint: "Bắt đầu từ một mẫu và trả lời vài câu, hoặc bắt đầu trống.",
      search: "Tìm mẫu", all: "Tất cả", own: "Mẫu của bạn", blank: { commands: "Lệnh trống", triggers: "Trigger trống" },
      blankText: "Chọn tên và file, rồi tự dựng từng bước.", none: "Không có mẫu nào khớp “{q}”.", clear: "Xoá ô tìm",
      ownNone: "Chưa có gì. Mở một lệnh hoặc trigger, bấm ⋯ rồi chọn Lưu thành mẫu.",
      console: "Dùng console", needs: "Cần {plugin}", close: "Đóng", back: "Các mẫu", cancel: "Huỷ",
      count: { command: ["1 lệnh", "{n} lệnh"], trigger: ["1 trigger", "{n} trigger"] },
      types: "Người chơi gõ gì", name: "Tên", names: "Tên chung", nameTriggerHint: "Chữ cái, chữ số, - và _.",
      nameGroupHint: "Sẽ có tên {names}.", on: "Bật ngay khi lưu xong", off: "Được thêm ở trạng thái tắt.",
      preview: "Xem trước", yaml: "YAML", gets: "Những gì sẽ được lưu", isNew: "Mới", save: "Lưu", code: "Lấy mã cho console",
      missing: "Proxy này chưa có {plugin}. Bạn vẫn thêm được; nó sẽ chạy khi {plugin} được cài.",
      consoleNote: "Mẫu này chạy một lệnh console, nên cần xác nhận ở console bằng mã dùng một lần.",
      taken: "“{name}” đã có rồi. Thử {free}.", useFree: "Dùng {free}", badName: "Chỉ dùng chữ cái không dấu, chữ số, - và _.",
      required: "Hãy điền ô này.", badDuration: "Viết thời lượng như 30s, 10m hoặc 2h.", badTime: "Viết giờ trong ngày như 03:55.", badNumber: "Viết một số nguyên từ 1 trở lên.",
      saved: "Đã lưu. {name} đang bật.", savedOff: "Đã lưu. {name} đang tắt.", savedMany: "Đã lưu. Cả {n} đang bật.", savedManyOff: "Đã lưu. Cả {n} đang tắt.",
      confirmTitle: "Xác nhận ở console", confirmText: "Chạy lệnh này ở console của proxy, hoặc trong chat nếu có quyền đặc quyền. Mã chỉ dùng được một lần, trong 5 phút.",
      copy: "Sao chép", pretend: "Mockup: console đã xác nhận", waiting: "Đang chờ console…",
      saveAs: "Lưu thành mẫu", saveAsTitle: "Lưu “{name}” thành mẫu", saveAsHint: "Dùng lại dưới tên khác, hoặc đưa cho người khác bằng một file.",
      presetName: "Tên mẫu", presetDesc: "Dùng để làm gì? (không bắt buộc)", include: "Gồm những gì", startsAlso: "Nó còn khởi động:",
      asks: "Mỗi lần dùng sẽ hỏi gì", asksHint: "Đánh dấu những gì thay đổi giữa các lần dùng. Phần còn lại giữ như hiện tại.", asksNone: "Không có gì ở đây giống một câu trả lời. Mẫu sẽ chỉ hỏi tên.",
      question: "Câu hỏi", keep: "Lưu mẫu", see: "“{name}” đã có trong Mẫu của bạn.",
      download: "Tải xuống", del: "Xoá", delTitle: "Xoá mẫu “{name}”?", delText: "Những gì đã tạo từ mẫu vẫn còn. File được giữ một bản sao lưu.", menu: "Thao tác với {name}", deleted: "Đã xoá.",
      hello: "Mockup M38: bấm Thêm cạnh ô tìm, hoặc ⋯ ở một định nghĩa. Không có gì rời khỏi trang này.",
      q: { server: "Server nào?", duration: "Bao lâu?", permission: "Quyền nào?", text: "Nội dung", time: "Lúc mấy giờ?" }, step: "hành động {n}", when: "khi nào chạy", itself: "chính lệnh này"
    }
  };

  function lang() { return I18N.locale === "vi" ? "vi" : "en"; }
  function w(path, params) {
    var value = path.split(".").reduce(function (at, key) { return at[key]; }, W[lang()]);
    return String(value).replace(/\{(\w+)\}/g, function (all, key) { return params && params[key] !== undefined ? params[key] : all; });
  }
  function L(value) { return value && typeof value === "object" ? (value[lang()] || value.en) : value === undefined ? "" : value; }
  function own() { try { return JSON.parse(sessionStorage.getItem(OWN_KEY)) || []; } catch (ignored) { return []; } }
  function keepOwn(all) { sessionStorage.setItem(OWN_KEY, JSON.stringify(all)); }
  function parts(preset, kind) { return Object.keys(preset[kind] || {}).length; }
  function usesConsole(preset) { return /"type":"console_command"/.test(JSON.stringify([preset.commands, preset.triggers])); }
  function amount(preset) {
    return ["commands", "triggers"].map(function (kind) {
      var n = parts(preset, kind), words = W[lang()].count[kind.slice(0, -1)];
      return n && parts(preset, "commands") + parts(preset, "triggers") > 1 ? words[n === 1 ? 0 : 1].replace("{n}", n) : "";
    }).filter(Boolean).join(", ");
  }
  function iconOf(preset) { return parts(preset, "commands") ? "command" : parts(preset, "triggers") > 1 ? "chain" : "trigger"; }
  function plain(text) { return String(text).normalize("NFD").replace(/[̀-ͯ]/g, "").replace(/đ/g, "d").replace(/Đ/g, "D").toLowerCase(); }

  // ---- one dialog frame for both screens: a title row, a body that scrolls and buttons that stay ----------------------
  function frame(id, onClose) {
    var before = document.activeElement;
    var title = el("div", { class: "ps-title" });
    var body = el("div", { class: "ps-body" });
    var foot = el("div", { class: "ps-foot" });
    var shut = el("button", { type: "button", class: "link icon-btn ps-close", "aria-label": w("close"), title: w("close"), onclick: function () { close(); } }, [explorerActionIcon("close")]);
    var dialog = el("div", { class: "confirm-dialog ps-dialog", role: "dialog", "aria-modal": "true", "aria-labelledby": id + "-title" }, [el("div", { class: "ps-head" }, [title, shut]), body, foot]);
    var overlay = el("div", { id: id, class: "confirm-overlay ps-overlay" }, [dialog]);
    function onKey(event) {
      if (!dialogHasKeys(overlay)) return;
      if (event.key === "Escape") { event.preventDefault(); close(); return; }
      keepTabInside(dialog, event);
    }
    function close() {
      document.removeEventListener("keydown", onKey);
      dropDialog(overlay);
      if (before && document.body.contains(before)) before.focus();
      if (onClose) onClose();
    }
    overlay.addEventListener("mousedown", function (event) { if (event.target === overlay) close(); });
    document.addEventListener("keydown", onKey);
    pushDialog(overlay, close);
    return {
      dialog: dialog, body: body, foot: foot, close: close,
      setTitle: function (heading, hint, back) {
        title.textContent = "";
        if (back) title.appendChild(el("button", { type: "button", class: "link icon-btn ps-back", "aria-label": w("back"), title: w("back"), onclick: back }, [explorerActionIcon("back")]));
        title.appendChild(el("div", null, [el("h2", { id: id + "-title", text: heading }), hint ? el("p", { text: hint }) : null]));
      },
      setFoot: function (nodes) {
        foot.textContent = "";
        foot.classList.toggle("hidden", !nodes.length);
        nodes.forEach(function (node) { if (node) foot.appendChild(node); });
      }
    };
  }

  // ---- Add: choose ------------------------------------------------------------------------------------------------------
  function openChooser(fromOwn) {
    if (document.getElementById("preset-overlay")) return;
    var ui = frame("preset-overlay");
    var chosen = { group: fromOwn ? "own" : "all", query: "", scroll: 0 };
    var names = { commands: [], triggers: [] };
    api("/design/m38/names").then(function (got) { names = got; });

    function choose() {
      ui.setTitle(w("addTitle"), w("addHint"));
      ui.setFoot([]);
      ui.body.className = "ps-body ps-choose";
      ui.body.textContent = "";
      var search = el("input", { type: "search", id: "preset-search", placeholder: w("search"), "aria-label": w("search"), autocomplete: "off" });
      search.value = chosen.query;
      var nav = el("nav", { class: "ps-groups", "aria-label": w("back") });
      var results = el("div", { class: "ps-results" });
      ui.body.appendChild(el("div", { class: "ps-side" }, [el("div", { class: "search-field" }, [search]), nav]));
      ui.body.appendChild(results);

      function groups() {
        var order = P.groups.slice();
        if (state.kind === "triggers") order.push(order.shift()); // the tab's own kind comes first
        var mine = own();
        return (mine.length || chosen.group === "own" ? [{ id: "own", label: w("own"), list: mine }] : []).concat(order.map(function (group) {
          return { id: group.id, label: L(group.label), list: P.list.filter(function (preset) { return preset.group === group.id; }) };
        })).concat(mine.length || chosen.group === "own" ? [] : [{ id: "own", label: w("own"), list: [] }]);
      }
      function matches(preset) {
        var needle = plain(chosen.query.trim());
        return !needle || plain([L(preset.name), L(preset.desc), preset.needs || "", preset.base, JSON.stringify([preset.commands, preset.triggers])].join(" ")).indexOf(needle) >= 0;
      }
      function drawNav() {
        nav.textContent = "";
        var all = groups(), total = all.reduce(function (sum, group) { return sum + group.list.length; }, 0);
        [{ id: "all", label: w("all"), list: { length: total } }].concat(all).forEach(function (group) {
          nav.appendChild(el("button", {
            type: "button", class: "ps-group", "aria-pressed": String(chosen.group === group.id && !chosen.query), dataset: { group: group.id },
            onclick: function () { chosen.group = group.id; chosen.query = search.value = ""; chosen.scroll = 0; drawNav(); drawResults(); nav.querySelector("[data-group=" + group.id + "]").focus(); }
          }, [el("span", { text: group.label }), el("span", { class: "ps-count", text: String(group.list.length) })]));
        });
      }
      function drawResults() {
        results.textContent = "";
        var shown = 0;
        if (!chosen.query && chosen.group === "all") {
          results.appendChild(el("div", { class: "ps-rows ps-blank" }, [row({ icon: "plus", name: w("blank." + state.kind), desc: w("blankText"), id: "preset-blank", open: function () { ui.close(); realAdd(); } })]));
        }
        groups().forEach(function (group) {
          if (!chosen.query && chosen.group !== "all" && chosen.group !== group.id) return;
          var list = group.list.filter(matches);
          shown += list.length;
          if (!list.length && chosen.group !== group.id) return;
          results.appendChild(el("h3", { class: "ps-heading", text: group.label }));
          if (!list.length) { if (!chosen.query) results.appendChild(el("p", { class: "ps-empty", text: w("ownNone") })); return; }
          results.appendChild(el("div", { class: "ps-rows" }, list.map(function (preset) {
            return row({
              icon: iconOf(preset), name: L(preset.name), desc: L(preset.desc), meta: amount(preset), needs: preset.needs, missing: preset.needs && !preset.installed, console: usesConsole(preset),
              open: function () { chosen.scroll = results.scrollTop; answer(preset); }, preset: group.id === "own" ? preset : null, id: "preset-" + preset.id
            });
          })));
        });
        if (chosen.query && !shown) {
          results.textContent = "";
          results.appendChild(el("div", { class: "ps-nothing" }, [el("p", { text: w("none", { q: chosen.query.trim() }) }),
            el("button", { type: "button", class: "link btn-sm", text: w("clear"), onclick: function () { chosen.query = search.value = ""; drawNav(); drawResults(); search.focus(); } })]));
        }
        results.scrollTop = chosen.scroll;
      }
      function row(item) {
        var marks = [
          item.meta ? el("span", { text: item.meta }) : null,
          item.needs ? el("span", { class: item.missing ? "ps-mark-warn" : null, text: w("needs", { plugin: item.needs }) }) : null,
          item.console ? el("span", { text: w("console") }) : null
        ].filter(Boolean);
        var button = el("button", { type: "button", class: "ps-row", id: item.id, onclick: item.open }, [
          el("span", { class: "ps-icon", "aria-hidden": "true" }, [explorerActionIcon(item.icon)]),
          el("span", { class: "ps-row-text" }, [el("span", { class: "ps-row-name", text: item.name }), el("span", { class: "ps-row-desc", text: item.desc }),
            marks.length ? el("span", { class: "ps-marks" }, marks) : null]),
          el("span", { class: "ps-go", "aria-hidden": "true" }, [explorerActionIcon("chevron")])
        ]);
        if (!item.preset) return el("div", { class: "ps-row-wrap" }, [button]);
        return el("div", { class: "ps-row-wrap has-menu" }, [button, realMenu("preset-menu-" + item.preset.id, w("menu", { name: L(item.preset.name) }), [
          { icon: "download", label: w("download"), onSelect: function () { download(item.preset); } },
          { icon: "trash", label: w("del"), danger: true, onSelect: function () {
            showConfirmDialog({ title: w("delTitle", { name: L(item.preset.name) }), message: w("delText"), confirmLabel: w("del"), danger: true, onConfirm: function () {
              keepOwn(own().filter(function (preset) { return preset.id !== item.preset.id; }));
              drawNav(); drawResults(); toast(w("deleted"), "success"); search.focus();
            } });
          } }
        ], true)]);
      }
      search.addEventListener("input", function () { chosen.query = search.value; chosen.scroll = 0; drawNav(); drawResults(); });
      drawNav();
      drawResults();
      if (window.matchMedia("(min-width: 821px)").matches) search.focus(); else ui.dialog.querySelector(".ps-close").focus();
    }

    // ---- Add: answer, with the result beside it -------------------------------------------------------------------------
    function answer(preset) {
      var many = parts(preset, "commands") + parts(preset, "triggers") > 1;
      var isCommand = parts(preset, "commands") > 0;
      var kind = isCommand ? "commands" : "triggers";
      var answers = {}, fields = {}, enabled = true, view = "preview";
      (preset.inputs || []).forEach(function (input) { answers[input.id] = String(L(input.def)); });

      function taken(name) { return P.fill(preset, answers, name, lang()).some(function (d) { return names[d.kind].indexOf(d.name) >= 0; }); }
      function free(name) {
        var stem = name.replace(/-\d+$/, "");
        for (var n = 2; ; n++) if (!taken(stem + "-" + n)) return stem + "-" + n;
      }
      var name = taken(preset.base) ? free(preset.base) : preset.base, lastName = name;

      ui.setTitle(L(preset.name), L(preset.desc), function () { choose(); var again = document.getElementById("preset-" + preset.id); if (again) again.focus(); });
      ui.body.className = "ps-body ps-answer";
      ui.body.textContent = "";
      var form = el("div", { class: "ps-form" });
      var result = el("div", { class: "ps-result" });
      ui.body.appendChild(form);
      ui.body.appendChild(result);
      ui.body.scrollTop = 0;

      if (preset.needs && !preset.installed) form.appendChild(note("warn", w("missing", { plugin: preset.needs })));
      field("name", isCommand && !many ? w("types") : many ? w("names") : w("name"), nameControl(), nameHint());
      (preset.inputs || []).forEach(function (input) { field(input.id, L(input.label), control(input), L(input.help)); });

      var track = el("button", { type: "button", role: "switch", id: "preset-enabled", class: "switch on", "aria-checked": "true", onclick: function () {
        enabled = !enabled;
        track.classList.toggle("on", enabled);
        track.setAttribute("aria-checked", String(enabled));
        draw();
      } }, [el("span", { class: "switch-track", "aria-hidden": "true" }, [el("span", { class: "switch-thumb" })]), el("span", { class: "switch-label", text: w("on") })]);
      form.appendChild(el("div", { class: "ps-switch" }, [track]));
      if (usesConsole(preset)) form.appendChild(note("", w("consoleNote")));
      Array.prototype.forEach.call(form.querySelectorAll("select"), function (select) { decorateSelect(select); });

      var save = el("button", { type: "button", class: "primary", id: "preset-save", text: usesConsole(preset) ? w("code") : w("save"), onclick: submit });
      ui.setFoot([el("button", { type: "button", class: "link", text: w("cancel"), onclick: ui.close }), save]);
      draw();
      var first = fields.name.input;
      if (window.matchMedia("(min-width: 821px)").matches) { first.focus(); first.select(); } else ui.dialog.querySelector(".ps-back").focus();

      function nameHint() { return many ? w("nameGroupHint", { names: filled().map(function (d) { return d.name; }).join(", ") }) : isCommand ? "" : w("nameTriggerHint"); }
      function note(level, words) { return el("p", { class: "ps-note" + (level ? " " + level : ""), text: words }); }
      function nameControl() {
        var input = el("input", { type: "text", maxlength: "48", autocomplete: "off", spellcheck: "false", class: "mono" });
        input.value = name;
        input.addEventListener("input", function () { name = input.value.trim(); check("name"); if (many) fields.name.hint.textContent = nameHint(); draw(); });
        return isCommand && !many ? el("div", { class: "ps-slash" }, [el("span", { class: "mono", "aria-hidden": "true", text: "/" }), input]) : input;
      }
      function control(input) {
        var node;
        if (input.type === "server" || input.type === "choice") {
          var options = input.type === "server" ? SERVERS.concat(SERVERS.indexOf(answers[input.id]) < 0 ? [answers[input.id]] : []).map(function (server) { return [server, server]; }) : input.options;
          node = el("select", null, options.map(function (option) { return el("option", { value: option[0], text: L(option[1]) }); }));
        } else {
          node = el("input", { type: "text", autocomplete: "off", spellcheck: input.type === "text" ? null : "false", inputmode: input.type === "number" ? "numeric" : null, class: input.type === "text" ? null : "mono" + (input.type === "permission" ? "" : " ps-short") });
        }
        node.value = answers[input.id];
        node.addEventListener(node.tagName === "SELECT" ? "change" : "input", function () {
          answers[input.id] = node.value;
          if (fields[input.id].wrong) check(input.id);
          draw();
        });
        node.addEventListener("blur", function () { check(input.id); });
        return node;
      }
      function field(id, label, node, hint) {
        var input = node.matches("input, select") ? node : node.querySelector("input");
        input.id = "preset-in-" + id;
        var hintNode = el("p", { class: "ps-hint", id: input.id + "-hint", text: hint || "" });
        var error = el("p", { class: "ps-error", id: input.id + "-error", role: "alert" });
        input.setAttribute("aria-describedby", hintNode.id + " " + error.id);
        fields[id] = { input: input, hint: hintNode, error: error, wrong: false, type: ((preset.inputs || []).filter(function (one) { return one.id === id; })[0] || {}).type };
        form.appendChild(el("div", { class: "ps-field" }, [el("label", { for: input.id, text: label }), node, hintNode, error]));
      }
      function problem(id) {
        if (id === "name") {
          if (!name) return w("required");
          if (!/^[A-Za-z0-9_-]+$/.test(name)) return w("badName");
          return taken(name) ? w("taken", { name: name, free: free(name) }) : "";
        }
        var value = answers[id].trim(), type = fields[id].type;
        if (!value) return w("required");
        if (type === "duration" && !/^\d+(ms|s|m|h|d)$/.test(value)) return w("badDuration");
        if (type === "time" && !/^([01]?\d|2[0-3]):[0-5]\d$/.test(value)) return w("badTime");
        if (type === "number" && !/^[1-9]\d*$/.test(value)) return w("badNumber");
        return "";
      }
      function check(id) {
        var words = problem(id), f = fields[id];
        f.wrong = !!words;
        f.error.textContent = words;
        f.hint.classList.toggle("hidden", !!words || !f.hint.textContent);
        if (words) f.input.setAttribute("aria-invalid", "true"); else f.input.removeAttribute("aria-invalid");
        if (words && id === "name" && name && taken(name)) {
          var next = free(name);
          f.error.appendChild(el("button", { type: "button", class: "ps-inline", text: w("useFree", { free: next }), onclick: function () { f.input.value = name = next; check("name"); draw(); f.input.focus(); } }));
          f.error.firstChild.textContent = words.replace(/ [^ ]+ [^ ]+$/, "") + " ";
        }
        return !words;
      }
      // a name that cannot be used stays in its field; the result keeps the last good one
      function goodName() { if (/^[A-Za-z0-9_-]+$/.test(name)) lastName = name; return lastName; }
      function filled() { return P.fill(preset, answers, goodName(), lang()); }
      function fileOf(d) { return d.kind + "/" + goodName() + ".yml"; }

      function draw() {
        var definitions = filled();
        var scroll = result.scrollTop;
        result.textContent = "";
        var toggle = el("div", { class: "preview-sim-toggle", role: "group" }, ["preview", "yaml"].map(function (id) {
          return el("button", { type: "button", class: "link", id: "preset-view-" + id, "aria-pressed": String(view === id), text: w(id), onclick: function () { view = id; draw(); document.getElementById("preset-view-" + id).focus(); } });
        }));
        result.appendChild(el("div", { class: "ps-result-head" }, [toggle]));
        if (view === "yaml") result.appendChild(el("pre", { class: "ps-yaml mono", tabindex: "0", text: P.toYaml(definitions, enabled) }));
        else definitions.forEach(function (d) { result.appendChild(definitionPreview(d, definitions.length > 1)); });
        result.appendChild(el("h3", { class: "ps-heading", text: w("gets") }));
        var files = {};
        definitions.forEach(function (d) { (files[fileOf(d)] = files[fileOf(d)] || []).push(d); });
        result.appendChild(importFiles(Object.keys(files).map(function (path) { return { path: path, created: true, definitions: files[path].length }; })));
        if (!enabled) result.appendChild(el("p", { class: "ps-hint", text: w("off") }));
        result.scrollTop = scroll;
      }

      function submit() {
        var wrong = Object.keys(fields).filter(function (id) { return !check(id); });
        if (wrong.length) {
          var input = fields[wrong[0]].input;
          (document.getElementById(input.id + "-control") || input).focus();
          return;
        }
        if (usesConsole(preset)) return confirm();
        store();
      }
      function store() {
        var definitions = filled();
        definitions.forEach(function (d) { d.file = fileOf(d); if (!enabled) d.raw = Object.assign({ enabled: false }, d.raw); });
        save.disabled = true;
        api("/design/m38/save", { method: "POST", body: { definitions: definitions } }).then(function () {
          ui.close();
          toast(w((definitions.length > 1 ? "savedMany" : "saved") + (enabled ? "" : "Off"), { name: definitions[0].name, n: definitions.length }), "success");
          show(kind, definitions[0].name);
        });
      }
      function confirm() {
        ui.setTitle(w("confirmTitle"), w("confirmText"), function () { answerAgain(); });
        ui.body.className = "ps-body ps-code";
        ui.body.textContent = "";
        var command = "velocityconduit weditor import K7M2QX9R confirm";
        ui.body.appendChild(el("div", { class: "ps-code-line" }, [el("code", { class: "mono", text: command }), withIcon(el("button", { type: "button", class: "link btn-sm", id: "preset-copy", text: w("copy"), onclick: function () { copyText(command); } }), "copy")]));
        ui.body.appendChild(el("p", { class: "ps-wait", role: "status" }, [el("span", { class: "ps-dot", "aria-hidden": "true" }), w("waiting")]));
        ui.setFoot([el("button", { type: "button", class: "link", text: w("cancel"), onclick: ui.close }), el("button", { type: "button", class: "primary", id: "preset-pretend", text: w("pretend"), onclick: store })]);
        document.getElementById("preset-copy").focus();
      }
      // back from the code: the answers are still there, only the frame is drawn again
      function answerAgain() {
        ui.setTitle(L(preset.name), L(preset.desc), function () { choose(); });
        ui.body.className = "ps-body ps-answer";
        ui.body.textContent = "";
        ui.body.appendChild(form);
        ui.body.appendChild(result);
        ui.setFoot([el("button", { type: "button", class: "link", text: w("cancel"), onclick: ui.close }), save]);
        save.focus();
      }
    }
    choose();
  }

  // What a definition does, drawn by the editor's own preview.
  function definitionPreview(d, named) {
    var raw = d.raw, info = TYPES();
    var actions = raw.actions || (raw.type === "server" ? [{ type: "message", message: raw.message }, { type: "connect", server: raw.server }] : [{ type: raw.type === "broadcast" ? "broadcast" : "message", message: raw.message }]);
    var items = actions.map(function (action, index) {
      var type = action.type || "delay", effect = { title: "title", sound: "sound", delay: "delay", message: "message", broadcast: "broadcast", actionbar: "actionbar" }[type];
      var values = {};
      Object.keys(action).forEach(function (key) { if (key !== "type") values[key] = String(action[key]); });
      return { index: index, type: type, effect: effect || "other", result: effect ? "STATIC" : "NOT_SIMULATED", previewMode: effect && effect !== "sound" && effect !== "delay" ? "rendered" : "raw",
        fields: values, line: type === "set_var" ? values.name + " +1" : values.command || values.trigger || values.server || "" };
    });
    var sim = actionPreviewFromList({ items: items, typeInfo: info });
    var how = d.kind === "commands" ? raw.command : typeNames([].concat(raw.on)) + when(raw);
    return el("section", { class: "ps-def" }, [
      el("div", { class: "ps-def-head" }, [explorerActionIcon(d.kind === "commands" ? "command" : "trigger"), named ? el("strong", { class: "mono", text: d.name }) : null, el("span", { class: d.kind === "commands" ? "mono" : null, text: how })]),
      sim
    ]);
  }
  function when(raw) {
    var bits = [raw.every, raw.at, raw.server].filter(Boolean);
    (raw.conditions || []).forEach(function (c) { Object.keys(c).forEach(function (key) { bits.push(c[key] === true ? key : key + ": " + c[key]); }); });
    return bits.length ? " · " + bits.join(" · ") : "";
  }
  function TYPES() { return (state.detail && state.detail.actionList && state.detail.actionList.typeInfo) || {}; }

  function show(kind, name) {
    navOpenedForUser();
    navShowDefinitions(kind, name);
    state.revealSelection = true;
    loadList();
  }
  function download(preset) {
    var answers = {};
    (preset.inputs || []).forEach(function (input) { answers[input.id] = "${" + input.id + "}"; });
    var header = "preset:\n  format: 1\n  name: " + JSON.stringify(L(preset.name)) + "\n" + (L(preset.desc) ? "  description: " + JSON.stringify(L(preset.desc)) + "\n" : "") +
      ((preset.inputs || []).length ? "  inputs:\n" + preset.inputs.map(function (i) { return "    " + i.id + ":\n      type: " + i.type + "\n      label: " + JSON.stringify(L(i.label)) + "\n      default: " + JSON.stringify(L(i.def)) + "\n"; }).join("") : "");
    var link = el("a", { href: URL.createObjectURL(new Blob([header + P.toYaml(P.fill(Object.assign({}, preset, { inputs: [] }), answers, preset.base, lang()))], { type: "application/x-yaml" })), download: preset.id + ".yml" });
    document.body.appendChild(link); link.click(); link.remove();
  }

  // ---- Save as preset ---------------------------------------------------------------------------------------------------
  function openSaveAs(kind, name) {
    api("/design/m38/raw?kind=" + kind + "&name=" + encodeURIComponent(name)).then(function (got) {
      var ui = frame("save-preset-overlay");
      var all = got.definitions, taken = {};
      all.forEach(function (d) { taken[d.kind + d.name] = true; });
      ui.setTitle(w("saveAsTitle", { name: name }), w("saveAsHint"));
      ui.body.className = "ps-body ps-save";
      var title = el("input", { type: "text", id: "save-preset-name", maxlength: "60", autocomplete: "off" });
      title.value = name.charAt(0).toUpperCase() + name.slice(1).replace(/[-_]/g, " ");
      var desc = el("input", { type: "text", id: "save-preset-desc", maxlength: "120", autocomplete: "off" });
      var error = el("p", { class: "ps-error", role: "alert" });
      ui.body.appendChild(el("div", { class: "ps-field" }, [el("label", { for: title.id, text: w("presetName") }), title, error]));
      ui.body.appendChild(el("div", { class: "ps-field" }, [el("label", { for: desc.id, text: w("presetDesc") }), desc]));
      if (all.length > 1) {
        ui.body.appendChild(el("h3", { class: "ps-heading", text: w("include") }));
        ui.body.appendChild(el("p", { class: "ps-hint", text: w("startsAlso") }));
        ui.body.appendChild(el("ul", { class: "ps-checks" }, all.slice(1).map(function (d, index) {
          var box = el("input", { type: "checkbox", id: "save-part-" + index });
          box.checked = true;
          box.addEventListener("change", function () { taken[d.kind + d.name] = box.checked; drawAsks(); });
          return el("li", null, [box, el("label", { for: box.id }, [el("span", { class: "mono", text: d.name }), el("span", { class: "muted", text: typeNames([].concat(d.raw.on)) })])]);
        })));
      }
      ui.body.appendChild(el("h3", { class: "ps-heading", text: w("asks") }));
      var asksHint = el("p", { class: "ps-hint" });
      var asks = el("ul", { class: "ps-asks" });
      ui.body.appendChild(asksHint);
      ui.body.appendChild(asks);
      var found = {};
      function candidates() {
        var seen = {}, out = [];
        all.forEach(function (d) {
          if (!taken[d.kind + d.name]) return;
          (function walk(value, key, where) {
            if (Array.isArray(value)) return value.forEach(function (item, i) { walk(item, key, key === "actions" ? w("step", { n: i + 1 }) : where); });
            if (value && typeof value === "object") return Object.keys(value).forEach(function (k) { walk(value[k], k, where); });
            var type = /^(server|from|to)$/.test(key) ? "server" : /^(delay|every|cooldown)$/.test(key) ? "duration" : /permission$/.test(key) ? "permission" : key === "at" ? "time" : /^(message|title|subtitle)$/.test(key) ? "text" : null;
            if (!type || value === "" || value === undefined) return;
            var id = type + ":" + value;
            if (seen[id]) { seen[id].count++; return; }
            seen[id] = found[id] = found[id] || { id: id, type: type, value: String(value), on: type === "server" || type === "permission", label: "" };
            seen[id].count = 1;
            seen[id].where = (all.length > 1 ? d.name + " · " : "") + (where || w(d.kind === "commands" ? "itself" : "when"));
            out.push(seen[id]);
          })(d.raw, "", "");
        });
        return out;
      }
      function drawAsks() {
        var list = candidates();
        asksHint.textContent = list.length ? w("asksHint") : w("asksNone");
        asks.textContent = "";
        list.forEach(function (c, index) {
          var box = el("input", { type: "checkbox", id: "save-ask-" + index });
          box.checked = c.on;
          var question = el("input", { type: "text", "aria-label": w("question"), maxlength: "60", placeholder: w("question") });
          question.value = c.label || w("q." + c.type);
          question.addEventListener("input", function () { c.label = question.value; });
          var line = el("li", { class: c.on ? "on" : null }, [
            box, el("label", { for: box.id }, [el("span", { class: "ps-ask-value" + (c.type === "text" ? "" : " mono") }, [document.createTextNode(c.type === "text" ? renderMinecraftText(c.value).textContent : c.value)]), el("span", { class: "muted", text: c.where + (c.count > 1 ? " · ×" + c.count : "") })]), question
          ]);
          box.addEventListener("change", function () { c.on = box.checked; line.classList.toggle("on", c.on); question.disabled = !c.on; });
          question.disabled = !c.on;
          asks.appendChild(line);
        });
      }
      drawAsks();
      title.addEventListener("input", function () { error.textContent = ""; title.removeAttribute("aria-invalid"); });
      ui.setFoot([el("button", { type: "button", class: "link", text: w("cancel"), onclick: ui.close }), el("button", { type: "button", class: "primary", id: "save-preset", text: w("keep"), onclick: function () {
        if (!title.value.trim()) { error.textContent = w("required"); title.setAttribute("aria-invalid", "true"); title.focus(); return; }
        var inputs = [], swap = {}, used = {};
        candidates().filter(function (c) { return c.on; }).slice(0, 12).forEach(function (c) {
          used[c.type] = (used[c.type] || 0) + 1;
          var id = c.type + (used[c.type] > 1 ? "_" + used[c.type] : "");
          inputs.push({ id: id, type: c.type, label: c.label || w("q." + c.type), def: c.value });
          swap[c.id] = "${" + id + "}";
        });
        var kept = all.filter(function (d) { return taken[d.kind + d.name]; }), inside = {};
        var many = kept.length > 1;
        // what their names begin with together ("journey-" of journey-start, journey-kit) becomes the name to choose
        var shared = many ? kept.reduce(function (start, d) { while (d.name.indexOf(start) !== 0) start = start.slice(0, -1); return start; }, name).replace(/[^-_]*$/, "") : "";
        if (kept.some(function (d) { return d.name === shared; })) shared = "";
        kept.forEach(function (d) { inside[d.kind + d.name] = shared ? d.name.slice(shared.length) : d === all[0] && many ? "main" : d.name; });
        var preset = { id: "own-" + Date.now(), base: shared ? shared.replace(/[-_]+$/, "") : name, name: title.value.trim(), desc: desc.value.trim(), inputs: inputs, commands: {}, triggers: {} };
        kept.forEach(function (d) {
          var raw = (function walk(value, key) {
            if (Array.isArray(value)) return value.map(function (item) { return walk(item, key); });
            if (value && typeof value === "object") { var out = {}; Object.keys(value).forEach(function (k) { if (k !== "enabled") out[k] = walk(value[k], k); }); return out; }
            if ((key === "then" || key === "trigger") && inside["triggers" + value]) return "@" + inside["triggers" + value];
            var type = ["server", "duration", "permission", "time", "text"].filter(function (t) { return swap[t + ":" + value]; })[0];
            var fits = /^(server|from|to|delay|every|cooldown|permission|view_permission|at|message|title|subtitle)$/.test(key);
            return type && fits ? swap[type + ":" + value] : value;
          })(d.raw, "");
          if (d.kind === "commands") raw.command = "/" + String(raw.command || "").replace(/^\/?\S*/, "");
          preset[d.kind][many ? inside[d.kind + d.name] : ""] = raw;
        });
        ["commands", "triggers"].forEach(function (k) { if (!Object.keys(preset[k]).length) delete preset[k]; });
        keepOwn([preset].concat(own()));
        ui.close();
        toast(w("see", { name: preset.name }), "success");
      } })]);
      title.focus();
      title.select();
    }).catch(function (problem) { toast(String(problem && problem.message), "error"); });
  }

  // ---- hooks into the real page -----------------------------------------------------------------------------------------
  var realAdd = window.openAddDialog;
  var realMenu = window.actionMenu;
  window.actionMenu = function (id, label, items, floating) {
    if (id === "definition-menu" && state.canEdit && state.detail) {
      var name = state.detail.name, kind = state.kind;
      items = items.slice(0, -1).concat([{ id: "definition-save-preset", icon: "archive", label: w("saveAs"), onSelect: function () { openSaveAs(kind, name); } }], items.slice(-1));
    }
    return realMenu(id, label, items, floating);
  };
  function placeAdd() {
    var bar = document.querySelector(".explorer-pane > .searchbar");
    if (!bar) return;
    var button = document.getElementById("preset-add");
    if (!button) {
      button = withIcon(el("button", { type: "button", id: "preset-add", class: "primary btn-sm", text: w("add"), onclick: function () { guardUnsaved(function () { openChooser(false); }); } }), "plus");
      bar.appendChild(button);
    }
    setButtonLabel(button, w("add"));
    button.classList.toggle("hidden", !state.canEdit);
    if (state.canEdit) bar.querySelector("input").placeholder = w("find"); // the button takes the room of the longer hint
  }
  var realList = window.renderList;
  var greeted = false;
  window.renderList = function () {
    var out = realList.apply(this, arguments);
    placeAdd();
    if (!greeted) { greeted = true; toast(w("hello"), "info"); }
    return out;
  };
})();
