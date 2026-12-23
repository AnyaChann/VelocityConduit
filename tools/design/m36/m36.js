"use strict";

// M36a mockup of the Weditor detail page. Everything here is fake data in memory; nothing is sent anywhere.
// The strip at the top switches what is shown (command or trigger, the draft's state, language), so the owner can try
// each case of scope sections 4 to 7 without a server.

(function () {
  var T = {
    en: {
      commands: "Commands", triggers: "Triggers", configs: "Configs", backups: "Backups",
      search: "Search", made: "made in Weditor", hand: "written by hand", on: "On", off: "Off",
      rename: "Rename", exportIt: "Export", del: "Delete",
      tabDoes: "What it does", tabTry: "Try it", tabRuns: "Recent runs", tabLinks: "Links",
      command: "Command", type: "Type", typeHelp: "Changing the type changes the fields below.",
      typed: "Players type", actions: "Actions", inOrder: "run top to bottom",
      addAction: "+ Add action", subcommands: "Subcommands", none: "None: players use the command on its own",
      addSub: "+ Add subcommand", whenRuns: "When it runs", startsWhen: "Starts when", addEvent: "+ Add event",
      limits: "Limits per player", conditions: "Only when", noneSet: "none", afterRuns: "After it runs",
      then: "Then start", done: "Done", up: "Move up", down: "Move down", copy: "Copy", more: "More",
      consoleFlag: "needs the console", missing: "needs a sound name",
      tryLine: "What a player types", run: "Try", tryNote: "Nothing is sent to players and no command runs; each step says what it would do.",
      when: "When", player: "Player", result: "Result", why: "Why",
      starts: "What this starts", startedBy: "What starts this", map: "Show as a map",
      notChain: "on-join is not set to be started by another trigger, so this link will not run it.",
      barNone: "No changes", changes: "1 change in welcome.yml", changesSub: "Action 1: the message text",
      review: "Review first", save: "Save",
      consoleWhat: "1 change in welcome.yml", consoleSub: "It adds a console command, so the console confirms it with a one-time code.",
      getCode: "Get the console code", errWhat: "1 problem to fix before saving", errSub: "Action 3 needs a sound name.",
      show: "Show", reviewTitle: "Review: welcome", savesTo: "Saving backs up commands/welcome.yml, writes it and reloads. A failed reload puts the old file back.",
      codeTitle: "Confirm in the console", codeHelp: "Run this in the proxy console or in chat. The code works once, for 5 minutes.",
      close: "Close", saved: "Saved. welcome reloaded.",
      kinds: { message: "Send a message", title: "Show a title", sound: "Play a sound", delay: "Wait", command: "Run a console command", trigger: "Start a trigger" },
      demo: "Mockup", cmd: "Command", trig: "Trigger", d0: "No draft", d1: "Draft", d2: "Needs console", d3: "Has a problem"
    },
    vi: {
      commands: "Lệnh", triggers: "Trigger", configs: "Cấu hình", backups: "Sao lưu",
      search: "Tìm", made: "tạo trong Weditor", hand: "viết tay", on: "Bật", off: "Tắt",
      rename: "Đổi tên", exportIt: "Xuất", del: "Xoá",
      tabDoes: "Nó làm gì", tabTry: "Chạy thử", tabRuns: "Lần chạy gần đây", tabLinks: "Liên kết",
      command: "Lệnh", type: "Loại", typeHelp: "Đổi loại sẽ đổi các trường bên dưới.",
      typed: "Người chơi gõ", actions: "Hành động", inOrder: "chạy từ trên xuống",
      addAction: "+ Thêm hành động", subcommands: "Lệnh con", none: "Không có: người chơi dùng lệnh này một mình",
      addSub: "+ Thêm lệnh con", whenRuns: "Khi nào chạy", startsWhen: "Bắt đầu khi", addEvent: "+ Thêm sự kiện",
      limits: "Giới hạn mỗi người chơi", conditions: "Chỉ khi", noneSet: "không có", afterRuns: "Sau khi chạy",
      then: "Sau đó chạy", done: "Xong", up: "Lên", down: "Xuống", copy: "Nhân bản", more: "Thêm",
      consoleFlag: "cần console", missing: "thiếu tên âm thanh",
      tryLine: "Người chơi gõ gì", run: "Chạy thử", tryNote: "Không gửi gì cho người chơi và không chạy lệnh nào; mỗi bước cho biết nó sẽ làm gì.",
      when: "Lúc", player: "Người chơi", result: "Kết quả", why: "Lý do",
      starts: "Những gì nó khởi động", startedBy: "Những gì khởi động nó", map: "Xem dạng sơ đồ",
      notChain: "on-join chưa được đặt để trigger khác khởi động, nên liên kết này sẽ không chạy nó.",
      barNone: "Không có thay đổi", changes: "1 thay đổi trong welcome.yml", changesSub: "Hành động 1: nội dung tin nhắn",
      review: "Xem trước", save: "Lưu",
      consoleWhat: "1 thay đổi trong welcome.yml", consoleSub: "Thay đổi này thêm một lệnh console, nên cần xác nhận ở console bằng mã dùng một lần.",
      getCode: "Lấy mã cho console", errWhat: "1 lỗi cần sửa trước khi lưu", errSub: "Hành động 3 thiếu tên âm thanh.",
      show: "Xem", reviewTitle: "Xem trước: welcome", savesTo: "Khi lưu, commands/welcome.yml được sao lưu, ghi lại và nạp lại. Nếu nạp lỗi, file cũ được khôi phục.",
      codeTitle: "Xác nhận ở console", codeHelp: "Chạy lệnh này ở console của proxy hoặc trong chat. Mã chỉ dùng được một lần, trong 5 phút.",
      close: "Đóng", saved: "Đã lưu. welcome đã được nạp lại.",
      kinds: { message: "Gửi tin nhắn", title: "Hiện tiêu đề", sound: "Phát âm thanh", delay: "Chờ", command: "Chạy lệnh console", trigger: "Chạy trigger" },
      demo: "Mockup", cmd: "Lệnh", trig: "Trigger", d0: "Không có nháp", d1: "Có nháp", d2: "Cần console", d3: "Có lỗi"
    }
  };

  var ICON = { message: "&#128172;", title: "T", sound: "&#9835;", delay: "&#9201;", command: "&gt;_", trigger: "&#9889;" };

  var state = {
    lang: "en", what: "command", draft: 0, tab: "does", open: -1, enabled: true, menu: false, sheet: null,
    screen: window.matchMedia("(max-width: 700px)").matches ? "list" : "detail"
  };

  var DATA = {
    command: {
      name: "welcome", file: "commands/welcome.yml", made: true, typed: "/welcome",
      steps: [
        { kind: "message", value: "<gold>Welcome to <bold>CTER Network</bold>!</gold>" },
        { kind: "title", value: "&bWelcome | &7have fun" },
        { kind: "sound", value: "entity.player.levelup · volume 1 · pitch 1.2" },
        { kind: "delay", value: "2s" },
        { kind: "command", value: "server lobby", console: true },
        { kind: "trigger", value: "on-join" }
      ]
    },
    trigger: {
      name: "on-join", file: "triggers/on-join.yml", made: true, event: "A player joins",
      steps: [
        { kind: "message", value: "&aWelcome back" },
        { kind: "trigger", value: "on-first-join" }
      ],
      then: "after-welcome"
    }
  };

  function t(key) { return T[state.lang][key]; }
  function $(id) { return document.getElementById(id); }
  function esc(s) { return String(s).replace(/[&<>"]/g, function (c) { return { "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" }[c]; }); }

  function demo() {
    function b(label, pressed, act) { return '<button type="button" data-act="' + act + '" aria-pressed="' + pressed + '">' + esc(label) + "</button>"; }
    $("demo").innerHTML = "<strong>" + t("demo") + "</strong>" +
      b(t("cmd"), state.what === "command", "what:command") + b(t("trig"), state.what === "trigger", "what:trigger") +
      '<span class="m-sep"></span>' +
      b(t("d0"), state.draft === 0, "draft:0") + b(t("d1"), state.draft === 1, "draft:1") +
      b(t("d2"), state.draft === 2, "draft:2") + b(t("d3"), state.draft === 3, "draft:3") +
      '<span class="m-sep"></span>' + b("EN", state.lang === "en", "lang:en") + b("VI", state.lang === "vi", "lang:vi");
  }

  function nav() {
    var items = [["commands", "&gt;_"], ["triggers", "&#9889;"], ["configs", "&#9881;"], ["backups", "&#8635;"]];
    var current = state.what === "command" ? "commands" : "triggers";
    $("nav").innerHTML = items.map(function (i) {
      return '<a href="#" data-act="what:' + (i[0] === "triggers" ? "trigger" : "command") + '"' + (i[0] === current ? ' aria-current="page"' : "") + ">" + i[1] + " &nbsp;" + t(i[0]) + "</a>";
    }).join("");
    $("bottom").innerHTML = items.map(function (i) {
      return '<a href="#" data-act="what:' + (i[0] === "triggers" ? "trigger" : "command") + '"' + (i[0] === current ? ' aria-current="page"' : "") + "><span>" + i[1] + "</span>" + t(i[0]) + "</a>";
    }).join("");
    $("crumb").textContent = "/ " + t(current);
  }

  function list() {
    var rows = state.what === "command"
      ? [["broadcast.yml", [["broadcast", true, "sequence"]]], ["default.yaml", [["alert", false, "broadcast"], ["messageother", false, "message_other_player"], ["showcase", true, "broadcast"]]], ["welcome.yml", [["welcome", true, "sequence"], ["welcome_back", true, "sequence"]]]]
      : [["on-join.yml", [["on-join", true, "join"]]], ["on-first-join.yml", [["on-first-join", true, "join"]]], ["on-schedule.yml", [["on-schedule", false, "schedule"]]]];
    var current = DATA[state.what].name;
    $("list").innerHTML = '<input class="m-search" placeholder="' + t("search") + '">' + rows.map(function (f) {
      return '<div class="m-file"><span class="mono">' + f[0] + "</span><span>" + f[1].length + "</span></div>" + f[1].map(function (d) {
        return '<button type="button" class="m-item" data-act="open:' + d[0] + '"' + (d[0] === current ? ' aria-current="true"' : "") +
          ' title="' + d[0] + '"><span class="m-dot' + (d[1] ? " on" : "") + '"></span><span class="m-item-name">' + d[0] +
          '</span><span class="m-item-kind">' + d[2] + "</span></button>";
      }).join("");
    }).join("");
  }

  function stepRow(s, i, n) {
    var err = state.draft === 3 && s.kind === "sound";
    var flag = s.console ? '<span class="m-step-flag">' + t("consoleFlag") + "</span>" : err ? '<span class="m-step-flag">' + t("missing") + "</span>" : "";
    var value = err ? "" : s.value;
    var body = state.open === i ? '<div class="m-step-edit">' + editor(s) + '<button type="button" class="m-ghost" data-act="close">' + t("done") + "</button></div>" : "";
    return '<li class="m-step' + (err ? " err" : "") + '"><div class="m-step-row">' +
      '<button type="button" class="m-open" data-act="step:' + i + '" aria-expanded="' + (state.open === i) + '">' +
      '<span class="m-num">' + (i + 1) + '</span><span aria-hidden="true">' + ICON[s.kind] + '</span><span class="m-step-kind">' + t("kinds")[s.kind] +
      '</span><span class="m-step-value">' + esc(value) + "</span></button>" + flag +
      '<span class="m-step-tools">' +
      '<button type="button" class="m-tool" aria-label="' + t("up") + '"' + (i === 0 ? " disabled" : "") + ">&#8593;</button>" +
      '<button type="button" class="m-tool" aria-label="' + t("down") + '"' + (i === n - 1 ? " disabled" : "") + ">&#8595;</button>" +
      '<button type="button" class="m-tool" aria-label="' + t("copy") + '">&#10697;</button>' +
      '<button type="button" class="m-tool" aria-label="' + t("del") + '">&#128465;</button>' +
      '<button type="button" class="m-tool more" aria-label="' + t("more") + '">&#8943;</button>' +
      "</span></div>" + body + "</li>";
  }

  function editor(s) {
    if (s.kind === "message") return '<div class="m-field"><label>Text</label><div><textarea class="m-input">' + esc(s.value) + '</textarea><p class="m-help">MiniMessage · &amp; colour codes also work</p></div></div>';
    if (s.kind === "sound") return '<div class="m-field"><label>Sound</label><input class="m-input mono" value="entity.player.levelup"></div><div class="m-field"><label>Volume</label><input class="m-input" value="1"></div><div class="m-field"><label>Pitch</label><input class="m-input" value="1.2"></div>';
    return '<div class="m-field"><label>' + t("kinds")[s.kind] + '</label><input class="m-input mono" value="' + esc(s.value) + '"></div>';
  }

  function steps(d) {
    return '<section class="m-card"><h2>' + t("actions") + ' <span class="m-note">' + d.steps.length + " · " + t("inOrder") + "</span></h2>" +
      '<div class="m-card-body"><ol class="m-steps">' + d.steps.map(function (s, i) { return stepRow(s, i, d.steps.length); }).join("") +
      '</ol><button type="button" class="m-add">' + t("addAction") + "</button></div></section>";
  }

  function does(d) {
    if (state.what === "command") {
      return '<section class="m-card"><h2>' + t("command") + '</h2><div class="m-card-body">' +
        '<div class="m-field"><label>' + t("type") + '</label><div><select class="m-select"><option>Sequence of actions</option><option>Alias</option><option>Broadcast</option></select><p class="m-help">' + t("typeHelp") + "</p></div></div>" +
        '<div class="m-field"><label>' + t("typed") + '</label><input class="m-input mono" value="' + d.typed + '"></div></div></section>' +
        steps(d) +
        '<section class="m-card"><h2>' + t("subcommands") + ' <span class="m-note">' + t("none") + '</span></h2><div class="m-card-body"><button type="button" class="m-add">' + t("addSub") + "</button></div></section>";
    }
    return '<section class="m-card"><h2>' + t("whenRuns") + '</h2><div class="m-card-body">' +
      '<div class="m-field"><label>' + t("startsWhen") + '</label><div class="m-chips"><span class="m-chip">&#128100; ' + d.event + '</span><button type="button" class="m-add">' + t("addEvent") + "</button></div></div>" +
      '<div class="m-field"><label>' + t("limits") + "</label><span>" + t("noneSet") + "</span></div>" +
      '<div class="m-field"><label>' + t("conditions") + "</label><span>" + t("noneSet") + "</span></div></div></section>" +
      steps(d) +
      '<section class="m-card"><h2>' + t("afterRuns") + '</h2><div class="m-card-body"><div class="m-field"><label>' + t("then") + '</label><input class="m-input mono" value="' + d.then + '"></div></div></section>';
  }

  function tryIt(d) {
    var line = state.what === "command" ? d.typed : "join · Steve";
    var rows = d.steps.map(function (s, i) {
      var r = s.console ? '<span class="m-skip">' + (state.lang === "vi" ? "không chạy thật" : "not run here") + "</span>" : '<span class="m-ok">' + (state.lang === "vi" ? "sẽ chạy" : "would run") + "</span>";
      return "<tr><td>" + (i + 1) + "</td><td>" + t("kinds")[s.kind] + '</td><td class="mono">' + esc(s.value) + "</td><td>" + r + "</td></tr>";
    }).join("");
    return '<section class="m-card"><div class="m-card-body"><div class="m-field"><label>' + t("tryLine") + '</label><div class="m-chips"><input class="m-input mono" value="' + line + '"><button type="button" class="m-primary">' + t("run") + '</button></div></div><p class="m-help">' + t("tryNote") + '</p></div></section>' +
      '<section class="m-card"><div class="m-card-body"><table class="m-table"><thead><tr><th>#</th><th>' + t("actions") + "</th><th></th><th>" + t("result") + "</th></tr></thead><tbody>" + rows + "</tbody></table></div></section>";
  }

  function runs() {
    var vi = state.lang === "vi";
    var rows = [["13:42", "Steve", '<span class="m-ok">' + (vi ? "đã chạy" : "ran") + "</span>", ""],
      ["13:40", "Alex", '<span class="m-skip">' + (vi ? "bỏ qua" : "skipped") + "</span>", vi ? "đang ở server survival, trigger chỉ chạy ở lobby" : "on survival; this trigger runs on lobby only"],
      ["13:31", "Steve", '<span class="m-fail">' + (vi ? "lỗi" : "failed") + "</span>", vi ? "hành động 2: người chơi đã thoát" : "action 2: the player had left"]];
    return '<section class="m-card"><div class="m-card-body"><table class="m-table"><thead><tr><th>' + t("when") + "</th><th>" + t("player") + "</th><th>" + t("result") + "</th><th>" + t("why") + "</th></tr></thead><tbody>" +
      rows.map(function (r) { return "<tr><td>" + r.join("</td><td>") + "</td></tr>"; }).join("") + "</tbody></table></div></section>";
  }

  function links(d) {
    var vi = state.lang === "vi";
    var starts = state.what === "command"
      ? ['<div class="m-link"><a href="#">on-join</a><span class="m-why">' + (vi ? "hành động 6" : "action 6") + '</span></div><div class="m-warnline">' + t("notChain") + "</div>"]
      : ['<div class="m-link"><a href="#">after-welcome</a><span class="m-why">' + (vi ? "sau mọi hành động" : "after every action") + '</span></div><div class="m-link"><a href="#">on-first-join</a><span class="m-why">' + (vi ? "hành động 2" : "action 2") + "</span></div>"];
    var by = state.what === "command" ? '<p class="m-help">' + (vi ? "Người chơi gõ /welcome." : "A player typing /welcome.") + "</p>" : '<div class="m-link"><a href="#">welcome</a><span class="m-why">' + (vi ? "lệnh, hành động 6" : "command, action 6") + "</span></div>";
    return '<div class="m-links"><section class="m-card"><h2>' + t("starts") + '</h2><div class="m-card-body">' + starts.join("") + '</div></section><section class="m-card"><h2>' + t("startedBy") + '</h2><div class="m-card-body">' + by + "</div></section></div>" +
      '<button type="button" class="m-more">' + t("map") + " &#8594;</button>";
  }

  function detail() {
    var d = DATA[state.what];
    var tabs = [["does", t("tabDoes"), ""], ["try", t("tabTry"), ""]];
    if (state.what === "trigger") tabs.push(["runs", t("tabRuns"), "3"]);
    tabs.push(["links", t("tabLinks"), state.what === "command" ? "1" : "3"]);
    if (state.tab === "runs" && state.what !== "trigger") state.tab = "does";
    var body = state.tab === "does" ? does(d) : state.tab === "try" ? tryIt(d) : state.tab === "runs" ? runs() : links(d);
    $("detail").innerHTML =
      '<div class="m-head"><div><h1>' + d.name + '</h1><div class="m-sub"><span class="mono">' + d.file + "</span> · " + (d.made ? t("made") : t("hand")) + "</div></div>" +
      '<div class="m-head-right"><button type="button" class="m-switch" role="switch" data-act="toggle" aria-checked="' + state.enabled + '"><span class="m-switch-track"></span>' + (state.enabled ? t("on") : t("off")) + "</button>" +
      '<div class="m-menu-wrap"><button type="button" class="m-icon" data-act="menu" aria-label="' + t("more") + '" aria-expanded="' + state.menu + '">&#8943;</button>' +
      (state.menu ? '<div class="m-menu"><button type="button">' + t("rename") + '</button><button type="button">' + t("exportIt") + '</button><button type="button" class="danger">' + t("del") + "</button></div>" : "") +
      "</div></div></div>" +
      '<div class="m-tabs" role="tablist">' + tabs.map(function (x) {
        return '<button type="button" role="tab" class="m-tab" data-act="tab:' + x[0] + '" aria-selected="' + (state.tab === x[0]) + '">' + x[1] + (x[2] ? '<span class="m-count">' + x[2] + "</span>" : "") + "</button>";
      }).join("") + "</div>" + body;
  }

  function bar() {
    var el = $("bar");
    if (state.draft === 0) { el.hidden = true; return; }
    el.hidden = false;
    if (state.draft === 1) {
      el.innerHTML = '<div class="m-what">' + t("changes") + "<small>" + t("changesSub") + '</small></div><button type="button" class="m-link-btn" data-act="sheet:review">' + t("review") + '</button><button type="button" class="m-primary" data-act="save">' + t("save") + "</button>";
    } else if (state.draft === 2) {
      el.innerHTML = '<div class="m-what">' + t("consoleWhat") + "<small>" + t("consoleSub") + '</small></div><button type="button" class="m-link-btn" data-act="sheet:review">' + t("review") + '</button><button type="button" class="m-primary" data-act="sheet:code">' + t("getCode") + "</button>";
    } else {
      el.innerHTML = '<div class="m-what m-err">' + t("errWhat") + "<small>" + t("errSub") + '</small></div><button type="button" class="m-link-btn" data-act="step:2">' + t("show") + '</button><button type="button" class="m-primary" disabled>' + t("save") + "</button>";
    }
  }

  function sheet() {
    var old = document.querySelector(".m-sheet");
    if (old) old.remove();
    if (!state.sheet) return;
    var el = document.createElement("div");
    el.className = "m-sheet";
    el.setAttribute("role", "dialog");
    var diff = '<div class="m-diff"><div>  welcome:</div><div>    actions:</div><div class="del">-     - message: "&lt;gold&gt;Welcome!&lt;/gold&gt;"</div><div class="add">+     - message: "&lt;gold&gt;Welcome to &lt;bold&gt;CTER Network&lt;/bold&gt;!&lt;/gold&gt;"</div>' +
      (state.draft === 2 ? '<div class="add">+     - command: "server lobby"</div>' : "") + "</div>";
    if (state.sheet === "review") {
      el.innerHTML = "<h2>" + t("reviewTitle") + '</h2><p class="m-help">commands/welcome.yml</p>' + diff + "<p>" + t("savesTo") + "</p>" +
        '<div class="m-chips"><button type="button" class="m-ghost" data-act="sheet:">' + t("close") + "</button>" +
        (state.draft === 2 ? '<button type="button" class="m-primary" data-act="sheet:code">' + t("getCode") + "</button>" : '<button type="button" class="m-primary" data-act="save">' + t("save") + "</button>") + "</div>";
    } else {
      el.innerHTML = "<h2>" + t("codeTitle") + "</h2><p>" + t("codeHelp") + '</p><div class="m-code">/velocityconduit weditor apply 7K2Q-9MXD confirm</div>' + diff +
        '<button type="button" class="m-ghost" data-act="sheet:">' + t("close") + "</button>";
    }
    document.body.appendChild(el);
  }

  function render() {
    document.documentElement.lang = state.lang;
    document.body.setAttribute("data-screen", state.screen);
    demo(); nav(); list(); detail(); bar(); sheet();
  }

  document.addEventListener("click", function (e) {
    var b = e.target.closest("[data-act]");
    if (!b) { if (state.menu) { state.menu = false; render(); } return; }
    e.preventDefault();
    var parts = b.getAttribute("data-act").split(":"), act = parts[0], arg = parts.slice(1).join(":");
    if (act === "what") { state.what = arg; state.tab = "does"; state.open = -1; state.screen = "list"; if (!window.matchMedia("(max-width: 700px)").matches) state.screen = "detail"; }
    else if (act === "draft") { state.draft = Number(arg); state.sheet = null; }
    else if (act === "lang") state.lang = arg;
    else if (act === "open") { if (arg === "on-join" || arg === "welcome") state.what = arg === "welcome" ? "command" : "trigger"; state.screen = "detail"; state.tab = "does"; }
    else if (act === "tab") { state.tab = arg; state.open = -1; }
    else if (act === "step") { var i = Number(arg); state.tab = "does"; state.open = state.open === i ? -1 : i; }
    else if (act === "close") state.open = -1;
    else if (act === "toggle") state.enabled = !state.enabled;
    else if (act === "menu") state.menu = !state.menu;
    else if (act === "sheet") state.sheet = arg || null;
    else if (act === "save") { state.draft = 0; state.sheet = null; }
    if (act !== "menu") state.menu = false;
    render();
  });
  $("back").addEventListener("click", function () { state.screen = "list"; render(); });
  $("theme").addEventListener("click", function () {
    var root = document.documentElement;
    root.setAttribute("data-theme", root.getAttribute("data-theme") === "light" ? "dark" : "light");
  });

  render();
})();
