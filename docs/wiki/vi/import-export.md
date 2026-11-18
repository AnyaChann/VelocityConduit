# Xuất và nhập YAML

Weditor có thể chuyển YAML giữa các máy chủ: xuất những gì bạn có, nhập những gì người khác gửi. Cả hai chỉ đọc hoặc ghi Lệnh và Trigger; `config.yaml`, state, bản sao lưu và file ngôn ngữ không bao giờ được xuất hay nhập. Không hành động nào chạy bất cứ thứ gì.

## Xuất

Nút **Xuất** trên một định nghĩa tải nó về dưới dạng YAML, giữ nguyên chú thích của chính nó, hoặc sao chép. Với trigger, **Xuất kèm chuỗi…** lấy thêm các trigger mà nó kích hoạt (hoặc các trigger kích hoạt nó); bỏ chọn những cái bạn không muốn. Mỗi dòng file có **Xuất file** (đúng file như đã lưu) và phần đầu Explorer có **Xuất tất cả** (một file `.zip` kèm `vc-export.yml` nhỏ và mã kiểm tra cho từng file).

Xuất đọc những gì **đã lưu**. Thay đổi trong bản nháp đang mở không được đưa vào, và hộp thoại có nói rõ. Định nghĩa có action console hoặc backend được đánh dấu: vẫn được phép xuất, nhưng nhập nó ở nơi khác sẽ cần quyền đặc quyền.

Trong chat hoặc console, `/velocityconduit editor export definition|file|chain|all …` ghi cùng các file đó vào `plugins/velocityconduit/exports/` (giữ 20 file mới nhất). Lệnh cần quyền chỉnh sửa vì nó ghi một file trên server.

## Nhập

**Nhập** (đầu Explorer, cần quyền chỉnh sửa) nhận một file `.yml`, YAML dán vào, hoặc một `.zip` xuất ra. Chưa có gì được ghi cho đến khi bạn xem một kế hoạch: mỗi định nghĩa được liệt kê kèm trạng thái.

| Trạng thái | Ý nghĩa | Mặc định |
|---|---|---|
| Mới | tên còn trống | nhập |
| Giống hệt | định nghĩa y như vậy đã có | bỏ qua |
| Xung đột | tên đã có nhưng nội dung khác | bỏ qua (có thể **thay thế**, kèm diff, hoặc **đổi tên**) |
| Không hợp lệ / Tên dành riêng / Tên sai | bộ phân tích của máy chủ từ chối, hoặc tên bị dành riêng (`velocityconduit`, `vc`) hay không được phép | không nhập được cho đến khi sửa hoặc đổi tên |
| Bị chặn | có action console hoặc backend mà bạn thiếu quyền đặc quyền | không nhập được |

Định nghĩa mới và đã đổi tên được ghi vào **một file mới do trình soạn thảo quản lý cho mỗi loại** (`_imported-<ngày>-<giờ>.yml`); file thủ công hoặc mặc định không bao giờ bị nối thêm. **Thay thế** sửa file đang chứa định nghĩa đó, và bị từ chối cho mục đó nếu không thể vá file mà không đụng gì khác. Tên trong các định nghĩa khác (`then`, `run_trigger`) không bị viết lại; đích đã đổi tên được báo bằng một cảnh báo.

Toàn bộ kết quả được kiểm tra cùng lúc. **Xem lại** rồi **Áp dụng** là hai bước với mã dùng một lần. Nếu một file ghi lỗi hoặc lần tải lại từ chối kết quả, mọi file mà lần nhập đã chạm vào được khôi phục và lỗi được báo. Bản sao lưu của mỗi file bị thay thế nằm trong trình duyệt sao lưu. Nếu chính proxy dừng giữa hai lần ghi file thì lần nhập không còn nguyên tử; những bản sao lưu là thứ còn lại. File đổi sau khi bạn xem lại, hoặc đang có bản nháp chưa lưu của admin khác, sẽ từ chối áp dụng: hãy xem lại.

Kế hoạch có action đặc quyền không được áp dụng từ trình duyệt: Áp dụng hiện một mã dùng một lần để chạy `/velocityconduit weditor import <mã> confirm` (người chạy cần quyền đặc quyền), giống bản nháp đặc quyền.

Giới hạn: 512 KiB mỗi YAML, 2 MiB mỗi zip (tối đa 400 mục, 1 MiB mỗi mục, 8 MiB sau giải nén), 200 định nghĩa, mỗi định nghĩa tối đa 64 KiB. Một archive độc hại (tên thoát khỏi thư mục, bom nén, UTF-8 sai, ký tự điều khiển) bị từ chối toàn bộ.

Trong chat hoặc console, đặt file vào `plugins/velocityconduit/imports/` rồi chạy `/velocityconduit editor import <file>`, sau đó `editor import show [n]`, `resolve <n> skip|import|replace|rename [tên]`, `review` và `confirm <token>` (hoặc `cancel`). Các mục đánh số từ 1. Chỉ đọc file thường nằm trực tiếp trong `imports/`; liên kết tượng trưng bị từ chối. Tải lên từ trình duyệt không có tương đương trong chat.

## Liên quan

- [Lệnh và Trigger](editor) — Explorer, nơi có các nút.
- [Sao lưu và khôi phục](backups) — mỗi file bị thay thế được sao lưu trước khi nhập ghi vào nó.
