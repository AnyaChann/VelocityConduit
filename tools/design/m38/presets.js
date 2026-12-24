"use strict";

// M38 mockup: the bundled presets of scope section 5.2, as data. Every one is written in the plugin's real vocabulary, so
// what is approved here can become the real preset files. `L(en, vi)` is a text in both languages; `${id}` is an answer.
// Loaded by the page (window.M38_PRESETS) and by Node (module.exports).
(function (root) {
  function L(en, vi) { return { en: en, vi: vi }; }
  function text(id, label, def, help) { return { id: id, type: "text", label: label, def: def, help: help }; }
  function server(id, label, def) { return { id: id, type: "server", label: label, def: def }; }
  function duration(id, label, def, help) { return { id: id, type: "duration", label: label, def: def, help: help }; }
  function perm(id, label, def) { return { id: id, type: "permission", label: label, def: def }; }
  function msg(value) { return { type: "message", message: value }; }

  var STAFF = L("Permission of your staff", "Quyền của nhân viên");

  var groups = [
    { id: "commands", label: L("Commands", "Lệnh") },
    { id: "welcome", label: L("Welcome", "Chào mừng") },
    { id: "daily", label: L("Every day", "Hằng ngày") },
    { id: "upkeep", label: L("Upkeep", "Vận hành") },
    { id: "plugins", label: L("With other plugins", "Cùng plugin khác") }
  ];

  var list = [
    { id: "server-shortcut", group: "commands", base: "lobby", name: L("Server shortcut", "Lối tắt tới server"),
      desc: L("A command such as /lobby that sends the player to a server.", "Một lệnh như /lobby đưa người chơi tới một server."),
      inputs: [server("server", L("Which server?", "Server nào?"), "lobby"),
        text("message", L("What to say on the way", "Nói gì khi chuyển"), L("<gray>Sending you to the lobby…", "<gray>Đang đưa bạn về sảnh…"))],
      commands: { "": { type: "server", command: "/", server: "${server}", message: "${message}" } } },
    { id: "link", group: "commands", base: "discord", name: L("Link", "Đường dẫn"),
      desc: L("Answers with a link to click: Discord, store, map, vote page.", "Trả lời bằng một đường dẫn bấm được: Discord, cửa hàng, bản đồ, trang vote."),
      inputs: [text("label", L("Text to show", "Chữ hiển thị"), L("Join our Discord", "Vào Discord của chúng tôi")),
        text("url", L("Address", "Địa chỉ"), "https://discord.gg/example")],
      commands: { "": { type: "message_self", command: "/", message: "<aqua><click:open_url:'${url}'>${label}: <white><underlined>${url}</underlined></white></click>" } } },
    { id: "rules", group: "commands", base: "rules", name: L("Rules with pages", "Nội quy có nhiều trang"),
      desc: L("A short menu, with a subcommand for each part.", "Một menu ngắn, mỗi phần là một lệnh con."),
      inputs: [text("general", L("General rules", "Nội quy chung"), L("1. Be kind.<br>2. No griefing.<br>3. Have fun.", "1. Tôn trọng nhau.<br>2. Không phá hoại.<br>3. Chơi vui.")),
        text("chat", L("Chat rules", "Nội quy chat"), L("No spam and no advertising.", "Không spam, không quảng cáo."))],
      commands: { "": { type: "message_self", command: "/", message: "<gold>/${name} general</gold> <dark_gray>·</dark_gray> <gold>/${name} chat</gold>", subcommands: {
        general: { type: "message_self", command: "/general", message: "<white>${general}" },
        chat: { type: "message_self", command: "/chat", message: "<white>${chat}" } } } } },
    { id: "staff-alert", group: "commands", base: "alert", name: L("Staff alert", "Thông báo của nhân viên"),
      desc: L("Staff send one message to the whole network.", "Nhân viên gửi một tin tới toàn mạng."),
      inputs: [perm("permission", STAFF, "network.staff"), text("tag", L("Tag before the message", "Nhãn trước tin nhắn"), L("ALERT", "THÔNG BÁO"))],
      commands: { "": { type: "broadcast", command: "/ [message:greedy_string]", permission: "${permission}", message: "<dark_gray>[<aqua>${tag}</aqua>]</dark_gray> <white>%message%" } } },
    { id: "staff-chat", group: "commands", base: "sc", name: L("Staff chat", "Chat riêng cho nhân viên"),
      desc: L("A private channel that only staff write to and see.", "Kênh riêng, chỉ nhân viên viết và đọc được."),
      inputs: [perm("permission", STAFF, "network.staff")],
      commands: { "": { type: "broadcast", command: "/ [message:greedy_string]", permission: "${permission}", view_permission: "${permission}", message: "<dark_aqua>[Staff]</dark_aqua> <aqua>%player_name%</aqua><gray>: <white>%message%" } } },
    { id: "private-message", group: "commands", base: "msg", name: L("Private message", "Tin nhắn riêng"),
      desc: L("One player writes to another, on any server.", "Người chơi nhắn cho nhau, ở bất kỳ server nào."),
      inputs: [text("sound", L("Sound for the one who gets it", "Âm thanh cho người nhận"), "ui.toast.in")],
      commands: { "": { type: "message_other_player", command: "/ [otherPlayer:player] [message:greedy_string]", message: "<gray>%player_name% <dark_gray>→</dark_gray> <white>%message%", sound: "${sound}" } } },

    { id: "first-join", group: "welcome", base: "welcome", name: L("First-join welcome", "Chào người chơi mới"),
      desc: L("A title, a sound and a message, once, the first time a player joins.", "Tiêu đề, âm thanh và tin nhắn, một lần duy nhất khi người chơi vào lần đầu."),
      inputs: [text("network", L("Your network's name", "Tên mạng của bạn"), "My Network"),
        text("message", L("Message", "Tin nhắn"), L("Type <aqua>/rules</aqua> to get started.", "Gõ <aqua>/rules</aqua> để bắt đầu.")),
        duration("wait", L("Wait before the message", "Chờ trước khi nhắn"), "3s")],
      triggers: { "": { on: "first_join", actions: [
        { type: "title", title: L("<gold>Welcome to ${network}", "<gold>Chào mừng tới ${network}"), subtitle: "<gray>%player_name%" },
        { type: "sound", sound: "ui.toast.in" }, { delay: "${wait}" }, msg("<white>${message}")] } } },
    { id: "after-login", group: "welcome", base: "login-welcome", name: L("Welcome after login", "Chào sau khi đăng nhập"),
      desc: L("For servers with a login plugin: it waits until the player has logged in.", "Cho server có plugin đăng nhập: chờ tới khi người chơi đăng nhập xong."),
      inputs: [{ id: "event", type: "choice", label: L("How do players log in?", "Người chơi đăng nhập bằng gì?"), def: "veloauth_auth_success", options: [
          ["veloauth_auth_success", "VeloAuth"], ["limboauth_auth_success", "LimboAuth"], ["authmevelocity_auth_success", "AuthMeVelocity"],
          ["online_mode_auth_success", L("Premium accounts only", "Chỉ tài khoản bản quyền")], ["external_auth_success", L("Another plugin", "Plugin khác")]] },
        text("message", L("Message", "Tin nhắn"), L("Welcome back, %player_name%!", "Chào mừng trở lại, %player_name%!"))],
      triggers: { "": { on: "${event}", actions: [msg("<green>${message}")] } } },
    { id: "journey", group: "welcome", base: "journey", name: L("Welcome journey", "Hành trình chào mừng"),
      desc: L("A chain of five: a title, a starter kit, the rules, a tip and a note to staff.", "Chuỗi năm trigger: tiêu đề, bộ đồ khởi đầu, nội quy, mẹo và lời nhắn cho nhân viên."),
      inputs: [text("network", L("Your network's name", "Tên mạng của bạn"), "My Network"),
        text("kit", L("Command that gives the kit", "Lệnh phát bộ đồ"), "kit give starter %player_name%", L("Run by the console, without a slash.", "Console chạy lệnh này, không có dấu gạch chéo.")),
        perm("permission", STAFF, "network.staff")],
      triggers: {
        start: { on: "first_join", once: true, actions: [{ type: "title", title: L("<gold>Welcome to ${network}", "<gold>Chào mừng tới ${network}"), subtitle: L("<gray>Let us show you around", "<gray>Để chúng tôi dẫn bạn đi một vòng") },
          { type: "run_trigger", trigger: "@kit" }, { delay: "3s" }, msg(L("<white>Here is how the server works.", "<white>Server hoạt động như sau."))], then: ["@rules", "@staff-note"] },
        kit: { on: "chain", actions: [{ type: "console_command", command: "${kit}" }, msg(L("<white>You received the starter kit.", "<white>Bạn đã nhận bộ đồ khởi đầu."))],
          on_failure: [msg(L("<red>Your kit could not be given. Please tell a staff member.", "<red>Không phát được bộ đồ. Hãy báo cho nhân viên."))] },
        rules: { on: "chain", actions: [msg(L("<white>Please read <aqua>/rules</aqua>.", "<white>Hãy đọc <aqua>/rules</aqua>.")), { delay: "2s" }], then: ["@tip"] },
        tip: { on: "chain", actions: [{ type: "actionbar", message: L("<aqua>Tip: type <white>/lobby</white> to come back here", "<aqua>Mẹo: gõ <white>/lobby</white> để quay lại đây") }] },
        "staff-note": { on: "chain", actions: [{ type: "broadcast", message: L("<gray>%player_name% is new here.", "<gray>%player_name% là người mới."), view_permission: "${permission}" }] } } },

    { id: "join-leave", group: "daily", base: "presence", name: L("Join and leave messages", "Tin nhắn vào và rời"),
      desc: L("Tells everyone when a player joins or leaves the network.", "Báo cho mọi người khi có người vào hoặc rời mạng."),
      inputs: [text("joined", L("When someone joins", "Khi có người vào"), L("<green>+</green> <gray>%player_name%", "<green>+</green> <gray>%player_name%")),
        text("left", L("When someone leaves", "Khi có người rời"), L("<red>-</red> <gray>%player_name%", "<red>-</red> <gray>%player_name%"))],
      triggers: { join: { on: "join", actions: [{ type: "broadcast", message: "${joined}" }] }, leave: { on: "disconnect", actions: [{ type: "broadcast", message: "${left}" }] } } },
    { id: "switch-notice", group: "daily", base: "switch-notice", name: L("Server-switch notice", "Báo khi đổi server"),
      desc: L("Shows where the player is now, above the hotbar.", "Hiện nơi người chơi đang đứng, phía trên thanh đồ."),
      inputs: [text("message", L("Text", "Nội dung"), L("Now on %server_name%", "Đang ở %server_name%")), duration("cooldown", L("At most once every", "Tối đa một lần mỗi"), "10s")],
      triggers: { "": { on: "server_switch", cooldown: "${cooldown}", actions: [{ type: "actionbar", message: "<aqua>${message}" }] } } },
    { id: "server-reminder", group: "daily", base: "reminder", name: L("Reminder on one server", "Lời nhắc ở một server"),
      desc: L("Repeats a short text for the players of one server.", "Lặp lại một dòng chữ cho người chơi ở một server."),
      inputs: [server("server", L("Which server?", "Server nào?"), "lobby"), text("message", L("Text", "Nội dung"), L("Type /rules to read the rules", "Gõ /rules để đọc nội quy")), duration("every", L("How often", "Bao lâu một lần"), "10m")],
      triggers: { "": { on: "interval", every: "${every}", conditions: [{ server: "${server}" }], actions: [{ type: "actionbar", message: "<aqua>${message}" }] } } },
    { id: "announcement", group: "daily", base: "announcement", name: L("Repeating announcement", "Thông báo định kỳ"),
      desc: L("One message to everyone every so often, only while enough players are online.", "Một tin cho mọi người theo chu kỳ, chỉ khi có đủ người chơi."),
      inputs: [text("message", L("Message", "Tin nhắn"), L("Vote for us with /vote!", "Vote cho server bằng /vote!")), duration("every", L("How often", "Bao lâu một lần"), "30m"),
        { id: "min", type: "number", label: L("Players needed", "Số người cần có"), def: "5" }],
      triggers: { "": { on: "interval", scope: "proxy", every: "${every}", proxy_conditions: [{ online_players: { min: "${min}" } }], actions: [{ type: "broadcast", message: "<aqua>${message}" }] } } },
    { id: "visit-reward", group: "daily", base: "visits", name: L("Visit counter with a reward", "Đếm lượt vào và tặng quà"),
      desc: L("Counts each player's visits and runs a command on the one you choose.", "Đếm số lần mỗi người vào và chạy một lệnh ở lần bạn chọn."),
      inputs: [{ id: "visits", type: "number", label: L("Reward on visit number", "Tặng ở lần vào thứ"), def: "10" },
        text("command", L("Command that gives the reward", "Lệnh tặng quà"), "crate give %player_name% vote 1", L("Run by the console, without a slash.", "Console chạy lệnh này, không có dấu gạch chéo."))],
      triggers: {
        count: { on: "join", actions: [{ type: "set_var", name: "visits", op: "add" }], then: ["@reward"] },
        reward: { on: "chain", conditions: [{ "var": "visits = ${visits}" }], once: true, actions: [{ type: "console_command", command: "${command}" }, msg(L("<gold>Thank you for visit number %var:visits%!", "<gold>Cảm ơn bạn đã vào lần thứ %var:visits%!"))] } } },

    { id: "restart", group: "upkeep", base: "restart-warning", name: L("Restart warning", "Báo trước khi khởi động lại"),
      desc: L("Warns everyone at a set time, then again when it happens.", "Báo cho mọi người vào giờ đã định, rồi báo lại khi tới lúc."),
      inputs: [{ id: "at", type: "time", label: L("First warning at", "Báo lần đầu lúc"), def: "03:55", help: L("The proxy's own clock.", "Theo đồng hồ của proxy.") }, duration("wait", L("Restart after", "Khởi động lại sau"), "5m")],
      triggers: { "": { on: "schedule", at: "${at}", actions: [{ type: "broadcast", message: L("<red>The network restarts in ${wait}.", "<red>Mạng sẽ khởi động lại sau ${wait}.") }, { delay: "${wait}" }, { type: "broadcast", message: L("<red>Restarting now.", "<red>Đang khởi động lại.") }] } } },
    { id: "kick-note", group: "upkeep", base: "kick-note", name: L("Tell staff about kicks", "Báo nhân viên khi có người bị đẩy ra"),
      desc: L("Staff see who a server kicked, and why.", "Nhân viên thấy ai bị server đẩy ra và vì sao."),
      inputs: [perm("permission", STAFF, "network.staff")],
      triggers: { "": { on: "kicked", actions: [{ type: "broadcast", message: L("<gray>%player_name% was kicked from %kicked_from%: %kick_reason%", "<gray>%player_name% bị đẩy khỏi %kicked_from%: %kick_reason%"), view_permission: "${permission}" }] } } },
    { id: "started", group: "upkeep", base: "proxy-started", name: L("When the proxy has started", "Khi proxy đã khởi động"),
      desc: L("Runs one console command each time the proxy starts.", "Chạy một lệnh console mỗi khi proxy khởi động."),
      inputs: [text("command", L("Console command", "Lệnh console"), "velocity info", L("Without a slash.", "Không có dấu gạch chéo."))],
      triggers: { "": { on: "proxy_start", actions: [{ type: "console_command", command: "${command}" }] } } },

    { id: "vip-thanks", group: "plugins", base: "vip-thanks", name: L("VIP thank-you", "Cảm ơn VIP"),
      desc: L("Once, as soon as a player has the permission your store gives.", "Một lần, ngay khi người chơi có quyền mà cửa hàng cấp."),
      inputs: [perm("permission", L("Permission of a VIP", "Quyền của VIP"), "network.vip"), text("message", L("Message", "Tin nhắn"), L("Thank you for supporting us!", "Cảm ơn bạn đã ủng hộ!"))],
      triggers: { "": { on: "conditions_met", conditions: [{ permission: "${permission}" }], once: true, actions: [msg("<gold>${message}")] } } },
    { id: "rank-up", group: "plugins", base: "rank-up", needs: "LuckPerms", installed: true, name: L("Rank-up message", "Chúc mừng lên hạng"),
      desc: L("When LuckPerms gives an online player a new group.", "Khi LuckPerms cấp nhóm mới cho người đang chơi."),
      inputs: [text("message", L("Title", "Tiêu đề"), L("You are now %luckperms_changed_group%", "Bạn đã lên %luckperms_changed_group%"))],
      triggers: { "": { on: "luckperms_group_added", actions: [{ type: "title", title: "<gold>${message}" }, { type: "sound", sound: "entity.player.levelup" }] } } },
    { id: "bedrock-tip", group: "plugins", base: "bedrock-tip", needs: "Floodgate / Geyser", installed: true, name: L("Tip for Bedrock players", "Mẹo cho người chơi Bedrock"),
      desc: L("A message only Bedrock players get when they join.", "Tin nhắn chỉ người chơi Bedrock nhận được khi vào."),
      inputs: [text("message", L("Message", "Tin nhắn"), L("Sneak and tap to open menus.", "Ngồi xuống rồi chạm để mở menu."))],
      triggers: { "": { on: "join", conditions: [{ bedrock: true }], actions: [msg("<gray>${message}")] } } },
    { id: "maintenance", group: "plugins", base: "maintenance-notice", needs: "Maintenance", installed: false, name: L("Maintenance notice", "Báo bảo trì"),
      desc: L("Tells everyone when maintenance starts or ends.", "Báo cho mọi người khi bảo trì bắt đầu hoặc kết thúc."),
      inputs: [text("message", L("Message", "Tin nhắn"), L("Maintenance is now %maintenance_state%", "Bảo trì: %maintenance_state%"))],
      triggers: { "": { on: "maintenance_changed", actions: [{ type: "broadcast", message: "<yellow>${message}" }] } } },
    { id: "punishment", group: "plugins", base: "punishment-notice", needs: "LibertyBans", installed: false, name: L("Punishment notice", "Báo hình phạt"),
      desc: L("Staff see each ban, mute, warning and kick.", "Nhân viên thấy mỗi lần cấm, khoá chat, cảnh cáo và đuổi."),
      inputs: [perm("permission", STAFF, "network.staff")],
      triggers: { "": { on: "libertybans_punished", actions: [{ type: "broadcast", message: "<red>%punished_name%<gray>: %punish_type%, %punish_duration% (%punish_reason%)", view_permission: "${permission}" }] } } }
    // "Vote thank-you" (NuVotifier) joins this group with M38c, once there is an event to listen to.
  ];

  // Fills the answers into the parsed values, never into text that is parsed again (scope 5.1). A value that is only
  // "${id}" of a number input becomes a number. "@part" names another definition of the same preset.
  function fill(preset, answers, name, locale) {
    var types = {};
    (preset.inputs || []).forEach(function (input) { types[input.id] = input.type; });
    function local(value) { return value && typeof value === "object" && typeof value.en === "string" ? (value[locale] || value.en) : value; }
    function full(part) { return part ? name + "-" + part : name; }
    function walk(value) {
      value = local(value);
      if (typeof value === "string") {
        if (value.charAt(0) === "@") return full(value.slice(1));
        var whole = /^\$\{([a-z0-9_]+)\}$/.exec(value);
        if (whole && types[whole[1]] === "number") return Number(answers[whole[1]]);
        return value.replace(/\$\{([a-z0-9_]+)\}/g, function (all, id) { return id === "name" ? name : answers[id] !== undefined ? answers[id] : all; });
      }
      if (Array.isArray(value)) return value.map(walk);
      if (value && typeof value === "object") {
        var out = {};
        Object.keys(value).forEach(function (key) { out[key] = walk(value[key]); });
        return out;
      }
      return value;
    }
    var out = [];
    ["commands", "triggers"].forEach(function (kind) {
      Object.keys(preset[kind] || {}).forEach(function (part) {
        var raw = walk(preset[kind][part]);
        if (kind === "commands" && /^\/( |$)/.test(raw.command || "")) raw.command = "/" + full(part) + raw.command.slice(1);
        out.push({ kind: kind, name: full(part), part: part, raw: raw });
      });
    });
    return out;
  }

  function scalar(value) {
    if (typeof value !== "string") return String(value);
    if (value === "" || /^[\s\-?:,\[\]{}#&*!|>'"%@`]|: |:$| #|\s$|^(true|false|null|yes|no|on|off|~)$|^[\d.:+]+$/i.test(value)) return "\"" + value.replace(/\\/g, "\\\\").replace(/"/g, "\\\"") + "\"";
    return value;
  }
  function yaml(value, indent) {
    var pad = new Array(indent + 1).join(" ");
    return Object.keys(value).map(function (key) {
      var item = value[key];
      if (Array.isArray(item)) return pad + key + ":\n" + item.map(function (entry) {
        if (!entry || typeof entry !== "object") return pad + "  - " + scalar(entry) + "\n";
        return pad + "  - " + yaml(entry, indent + 4).slice(indent + 4);
      }).join("");
      if (item && typeof item === "object") return pad + key + ":\n" + yaml(item, indent + 2);
      return pad + key + ": " + scalar(item) + "\n";
    }).join("");
  }
  function toYaml(definitions, enabled) {
    return ["commands", "triggers"].map(function (kind) {
      var body = {};
      definitions.forEach(function (d) {
        if (d.kind !== kind) return;
        body[d.name] = enabled === false ? Object.assign({ enabled: false }, d.raw) : d.raw;
      });
      if (!Object.keys(body).length) return "";
      var wrap = {}; wrap[kind] = body;
      return yaml(wrap, 0);
    }).filter(Boolean).join("\n");
  }

  var api = { groups: groups, list: list, fill: fill, toYaml: toYaml };
  if (typeof module !== "undefined" && module.exports) module.exports = api; else root.M38_PRESETS = api;
})(this);
