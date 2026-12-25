"use strict";
// M40 mockup: its words. In the real thing they go to lang/en.yml and lang/vi.yml.
window.M40_WORDS = {
  en: {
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
    mockTry: "Try",
    mockSteps: ["Look at the overview: a new server is asked what to do first.", "Choose a job on the start page and save it.", "Open the message, select a word and press Colour.", "Open More options, then the YAML tab."]
  },
  vi: {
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
    mockTry: "Thử xem",
    mockSteps: ["Xem trang Tổng quan: server mới được hỏi muốn làm gì trước.", "Chọn một việc ở trang bắt đầu rồi lưu.", "Mở tin nhắn, bôi đen một chữ rồi bấm Màu.", "Mở Tuỳ chọn khác, rồi tab YAML."]
  }
};
