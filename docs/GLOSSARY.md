# Glossary

One word for one thing, in the log, in chat, in Weditor, in the Wiki and in both languages. Before adding a text, find
its term here; when a term has to change, change it everywhere, and change `M34bGlossaryCheck` with it (the check reads
this list's second-word rules, not this page).

The Vietnamese column was fixed by the owner on 2026-12-21: **old tone-mark style** (`xoá`, `hoà`, `huỷ`, `tuỳ`,
`khoá`, `hoá`, as in `vô hiệu hoá`), and **`định nghĩa`** for a definition. The check fails on the other style.

| English | Vietnamese | Where it appears | Not used |
| --- | --- | --- | --- |
| command | lệnh | everywhere | |
| subcommand | lệnh con | chat editor, Weditor, Wiki | sub-command |
| way to type a command (`usages`) | cách gõ | Weditor, Wiki | cú pháp |
| branch | nhánh | one of the lists of `choose` and `random`, and one way to type a command, in Weditor | case |
| weight | trọng số | how often a branch of `random` is drawn, compared with the others | chance |
| turn (`%turn%`) | vòng | one time through the actions of `repeat`. A *run* (*lần chạy*) is the whole list | round, iteration |
| network variable (`set_global`) | biến của mạng | a value kept for everybody; a *player variable* belongs to one | global |
| argument (`[name:type]`) | đối số | Weditor, Wiki | tham số |
| trigger | trigger | everywhere (kept in English) | bộ kích hoạt |
| action | hành động | everywhere | |
| condition | điều kiện | everywhere | |
| step | bước | `console_command` steps, flow preview | |
| definition | định nghĩa | one command or one trigger in a YAML file | mục cấu hình |
| file | file | YAML files, backups | tệp, tập tin |
| folder | thư mục | | |
| server | server | a Minecraft server behind the proxy (lobby, backend); a filter, a switch, a name | máy chủ backend, chuyển máy chủ |
| host machine | máy chủ | the machine that runs the proxy and the web editor: "máy chủ web", "trên máy chủ", "lỗi máy chủ" | server web |
| draft | bản nháp | every edit waits in one until saved | |
| Review & apply | Xem lại & áp dụng | the button in Configs that shows the changed values before they are saved | Review and apply |
| Review changes | Xem thay đổi | the draft bar's button and the panel it opens: the validation and the exact diff | |
| Save | Lưu | the draft bar's button that writes the file | |
| discard | bỏ | the draft bar's button that drops the draft | |
| apply | áp dụng | writing the reviewed draft (backup, then reload) | |
| reload | tải lại | `/vc reload`, and what a save does after writing | nạp lại |
| backup | bản sao lưu | `.editor-backups/`, Weditor's history | |
| preset | mẫu | a ready-made command, trigger or group that asks questions first: Add in Weditor, `editor presets` in chat. The folder and the YAML key stay `presets/` and `preset:` | khuôn mẫu, bản mẫu, preset (in a Vietnamese sentence) |
| version, saved version | phiên bản, phiên bản đã lưu | one backup of a file, in the Backups tab (the chat editor still says snapshot, bản chụp) | |
| integration | tích hợp | VeloAuth, LuckPerms and the others | |
| placeholder | placeholder | `%name%` values, the Placeholders page | |
| cooldown | thời gian chờ | the time between two runs of a command or a trigger | thời gian hồi |
| dry run | chạy thử | the trigger, command and chat dry runs | |
| More options | Tuỳ chọn khác | the last card of a definition's page: the optional parts that are empty. One of them is a part, *phần* | advanced settings, cài đặt nâng cao |
| tag; & code | thẻ; mã & | the two ways to write a colour in a text: `<gold>`, `&6`. The text tools write tags | MiniMessage tag, legacy code (only in *Message formats*) |
| Show me | Xem trong game | plays what can be seen of a definition for one player; `editor play` in chat. It is not a dry run, which only tells | |
| animation | hoạt ảnh | the action `animation`: a text that moves. Its parts are *Appears*, *Stays*, *Leaves* (*Xuất hiện*, *Đang hiện*, *Biến mất*) | |
| example | mẫu | a finished animation in the creator, to begin with. In a file or the Wiki it is a *ví dụ* | |
| menu | menu | the action `menu`: a chest with items to click. What lies in a slot is an item, *món* | |
| dialog | hộp thoại | the action `dialog`: a window of the game with texts, fields and buttons, which are its parts, *phần*. Weditor's own windows have no name in a text | |
| sidebar | bảng bên phải | the action `sidebar`: the lines at the right side of the game | scoreboard |
| away | vắng | the events `afk` and `back`, the condition `afk` | |
| gate | cổng | what joins conditions under *Only when*: *AND* (*VÀ*), *OR* (*HOẶC*), *XOR* in both languages. In the file they are `all`, `any` and `xor` (or `one`, its word in 1.16.0) | |
| not | không | turns a condition or a gate round. Weditor draws it as a small triangle with a circle and does not write it out as a label | |
| Overview | Tổng quan | Weditor's first page. The Wiki's first page is *First steps* (*Những bước đầu tiên*) | dashboard, bảng điều khiển |
| start page | trang bắt đầu | *What do you want to do?*, on the Overview of a new server and beside the list while nothing is open. A word for the documents; the page itself only asks | welcome page |
| check-up | kiểm tra | `/vc check`; in Weditor what it finds is on the Overview | |
| load | mức tải | what the plugin was busy with in the last hour: `/vc load`, and *Load in the last hour* on the Overview. *Work* (*làm việc*) is the time it took, *waiting* (*đang chờ*) a run at a pause | performance, lag |
| needs attention | cần xử lý | what the Overview lists first: problems and suggestions | |
| recent runs | lần chạy gần đây | Weditor's list of what a trigger decided | |
| ran / skipped / failed / stopped | đã chạy / bỏ qua / lỗi / dừng | `/vc history` and Recent runs, in the same words | |
| addon | addon | a plugin that uses the public API | add-on |

How the check uses it: `M34bGlossaryCheck` reads `lang/en.yml`, `lang/vi.yml`, the Wiki's Markdown files in both
languages and `docs/wiki/`, and fails on a word in the *Not used* column, on the other tone-mark style, on a leftover
`(s)`, on a Vietnamese text that is not NFC or ends in a space, and when the outcome words of the chat history and of
Recent runs differ. It cannot tell if a text reads naturally; that is the close read of M34 section 5.6.
