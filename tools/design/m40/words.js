"use strict";
// M40 mockup: its words. In the real thing they go to lang/en.yml and lang/vi.yml.
window.M40_WORDS = {
  en: {
    seeNow: "Want to see it before they do? Show me plays it for you alone, in game.",
    show: "Show me", showTitle: "Play it for yourself, in game. Nobody else sees it.", stop: "Stop",
    who: "Who should see it?", whoHint: "You signed in from the console, so choose someone who is online.", on: "on {server}",
    units: { s: ["second", "seconds"], m: ["minute", "minutes"], h: ["hour", "hours"], d: ["day", "days"] },
    find: "Type a name", moreFound: "{n} more", noneFound: "Nothing with that name.",
    playing: "Playing for {name}", played: "Shown to {name}", playingYou: "Playing for you", playedYou: "Shown to you", stopped: "Stopped", nothing: "There is nothing to see in this one.",
    leftOut: "Left out, because it would really happen:", notInGame: "Join your network first, then press Show me again.",
    drafted: "Your unsaved changes are included.", sampled: "%message% and the like are filled with examples.", again: "Again", close: "Close",
    step: { title: "Title", message: "Chat message", broadcast: "Message to everyone, shown only to you", actionbar: "Action bar", bossbar: "Boss bar", sound: "Sound", delay: "Wait {time}" },
    bar: "Text tools", colour: "Colour", bold: "Bold", italic: "Italic", underline: "Underline", strike: "Strikethrough", style: "Style", link: "Link", insert: "Insert",
    wholeOrPart: "For the words you selected, or for the whole text.", ready: "Blends", own: "Your own", use: "Use", clear: "No colour",
    linkKinds: { open_url: "Open a web page", run_command: "Run a command", suggest_command: "Put a command in their chat box", hover: "Show a text on hover" },
    linkWhat: "When someone clicks it", linkValue: { open_url: "https://discord.gg/example", run_command: "/rules", suggest_command: "/msg ", hover: "Click to join us" }, badUrl: "Start with https://",
    addLink: "Add",
    insertFind: "Search, for example ping", insertNone: "Nothing matches.", groups: { own: "Only here", player: "The player", network: "The network", time: "Time" },
    values: {
      message: ["What they typed", "hello"], player_name: ["The player's name", "Alex"], server_name: ["Their server", "lobby"], player_ping: ["Their ping", "34"],
      player_locale: ["Their language", "en_us"], proxy_total_players: ["Players on the network", "128"], server_online_players: ["Players on their server", "42"],
      kicked_from: ["The server that kicked them", "survival"], kick_reason: ["What the server said", "Idle too long"], time: ["The time", "21:05"], date: ["The date", "2026-12-25"]
    },
    legacy: "This text uses & codes. The buttons write <tags>, and the two do not mix.", convert: "Change to tags",
    moreTitle: "More options", moreAlways: "Always show every part", moreAdd: "Add",
    parts: { // the names are the page's own, so one thing keeps one name
      conditions: "Run it for some players only: on one server, with a permission, in the evening",
      limits: "Once for each player, or not again within ten minutes",
      on_failure: "Do something else when an action could not be done, such as a move to a server that is down",
      on_error: "Do something else when an action breaks, such as telling staff",
      then: "Start other triggers, to build a longer sequence out of small ones",
      aliases: "Other names for it: /hub can do the same as /lobby", permission: "Only players with this permission can use it",
      cooldown: "How long the same player waits before using it again", sound: "A sound for the player who used it",
      view_permission: "Only players with this permission see the message", message: "Shown to the player once they are on the server",
      subs: "/rules chat and /rules building, each with its own answer"
    },
    yaml: "YAML", yamlHint: "What is saved in {file}. To edit it there, change the file and run /vc reload.", copy: "Copy", copied: "Copied.",
    mock: "Mockup", mockTitle: "Mockup M40", mockText: "Nothing here reaches a server. Saving changes only this page's test data.",
    mockYou: "Show me: you are", mockStates: { game: "signed in from the game", console: "signed in from the console", away: "not in the game" }, mockTry: "Try",
    mockCrowd: "The network has", mockCrowds: ["3 people online", "1,240 people online, on 40 servers"],
    mockSteps: ["Look at the overview: a new server is asked what to do first.", "Choose a job on the start page and save it.", "Press Show me.", "Open the message, select a word and press Colour.", "Open More options, then the YAML tab."],
    mockWindow: "Mockup: this stands for your Minecraft window"
  },
  vi: {
    seeNow: "Muốn xem trước? Bấm Xem trong game, chỉ mình bạn thấy.",
    show: "Xem trong game", showTitle: "Phát cho riêng bạn. Người khác không thấy.", stop: "Dừng",
    who: "Ai sẽ xem?", whoHint: "Bạn đăng nhập từ console, nên hãy chọn một người đang online.", on: "ở {server}",
    units: { s: ["giây", "giây"], m: ["phút", "phút"], h: ["giờ", "giờ"], d: ["ngày", "ngày"] },
    find: "Gõ tên để tìm", moreFound: "Còn {n} nữa", noneFound: "Không có tên nào như vậy.",
    playing: "Đang phát cho {name}", played: "Đã phát cho {name}", playingYou: "Đang phát cho bạn", playedYou: "Đã phát cho bạn", stopped: "Đã dừng", nothing: "Cái này không có gì để xem.",
    leftOut: "Bỏ qua, vì sẽ xảy ra thật:", notInGame: "Hãy vào network của bạn trước, rồi bấm lại.",
    drafted: "Gồm cả những thay đổi chưa lưu.", sampled: "%message% và những giá trị tương tự được điền ví dụ.", again: "Phát lại", close: "Đóng",
    step: { title: "Tiêu đề", message: "Tin nhắn chat", broadcast: "Tin cho mọi người, lần này chỉ bạn thấy", actionbar: "Action bar", bossbar: "Boss bar", sound: "Âm thanh", delay: "Chờ {time}" },
    bar: "Công cụ viết chữ", colour: "Màu", bold: "Đậm", italic: "Nghiêng", underline: "Gạch chân", strike: "Gạch ngang", style: "Kiểu", link: "Liên kết", insert: "Chèn",
    wholeOrPart: "Áp dụng cho phần bạn bôi đen, hoặc cả đoạn chữ.", ready: "Chuyển màu", own: "Màu riêng", use: "Dùng", clear: "Bỏ màu",
    linkKinds: { open_url: "Mở một trang web", run_command: "Chạy một lệnh", suggest_command: "Điền lệnh vào ô chat của họ", hover: "Hiện chữ khi rê chuột" },
    linkWhat: "Khi có người bấm vào", linkValue: { open_url: "https://discord.gg/example", run_command: "/rules", suggest_command: "/msg ", hover: "Bấm để tham gia" }, badUrl: "Hãy bắt đầu bằng https://",
    addLink: "Thêm",
    insertFind: "Tìm, ví dụ ping", insertNone: "Không có gì khớp.", groups: { own: "Chỉ có ở đây", player: "Người chơi", network: "Network", time: "Thời gian" },
    values: {
      message: ["Nội dung họ gõ", "xin chào"], player_name: ["Tên người chơi", "Alex"], server_name: ["Server họ đang ở", "lobby"], player_ping: ["Ping của họ", "34"],
      player_locale: ["Ngôn ngữ của họ", "vi_vn"], proxy_total_players: ["Số người trên network", "128"], server_online_players: ["Số người trên server của họ", "42"],
      kicked_from: ["Server đã đẩy họ ra", "survival"], kick_reason: ["Lý do server đưa ra", "Đứng yên quá lâu"], time: ["Giờ", "21:05"], date: ["Ngày", "2026-12-25"]
    },
    legacy: "Đoạn này dùng mã &. Các nút viết <thẻ>, hai kiểu không dùng chung được.", convert: "Đổi sang thẻ",
    moreTitle: "Tuỳ chọn khác", moreAlways: "Luôn hiện đủ mọi phần", moreAdd: "Thêm",
    parts: {
      conditions: "Chỉ chạy cho một số người: ở một server, khi có quyền, hoặc vào buổi tối",
      limits: "Mỗi người một lần, hoặc cách nhau ít nhất mười phút",
      on_failure: "Làm việc khác khi một hành động không thực hiện được, ví dụ server định tới đang tắt",
      on_error: "Làm việc khác khi một hành động bị lỗi, ví dụ báo cho staff",
      then: "Khởi động các trigger khác, để ghép nhiều phần nhỏ thành một chuỗi dài",
      aliases: "Tên khác của lệnh: /hub có thể làm giống hệt /lobby", permission: "Chỉ người có quyền này mới dùng được",
      cooldown: "Một người phải chờ bao lâu mới dùng lại được", sound: "Âm thanh cho người vừa dùng lệnh",
      view_permission: "Chỉ người có quyền này mới thấy tin nhắn", message: "Hiện cho người chơi khi họ đã vào server",
      subs: "/rules chat và /rules building, mỗi lệnh trả lời riêng"
    },
    yaml: "YAML", yamlHint: "Nội dung lưu trong {file}. Muốn sửa ở đó thì sửa file rồi chạy /vc reload.", copy: "Sao chép", copied: "Đã sao chép.",
    mock: "Mockup", mockTitle: "Mockup M40", mockText: "Không có gì ở đây chạm tới server thật. Lưu chỉ đổi dữ liệu thử của trang này.",
    mockYou: "Khi xem trong game, bạn đang", mockStates: { game: "đăng nhập từ game", console: "đăng nhập từ console", away: "không ở trong game" }, mockTry: "Thử xem",
    mockCrowd: "Network đang có", mockCrowds: ["3 người online", "1.240 người online, 40 server"],
    mockSteps: ["Xem trang Tổng quan: server mới được hỏi muốn làm gì trước.", "Chọn một việc ở trang bắt đầu rồi lưu.", "Bấm Xem trong game.", "Mở tin nhắn, bôi đen một chữ rồi bấm Màu.", "Mở Tuỳ chọn khác, rồi tab YAML."],
    mockWindow: "Mockup: đây thay cho cửa sổ Minecraft của bạn"
  }
};
