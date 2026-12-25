"use strict";
// M40 mockup: its words. In the real thing they go to lang/en.yml and lang/vi.yml.
window.M40_WORDS = {
  en: {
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
