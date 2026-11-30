# Xuất và nhập YAML

Weditor hỗ trợ chuyển cấu hình Lệnh và Trigger giữa các máy chủ VelocityConduit bằng YAML. Bạn có thể xuất cấu hình từ máy chủ này rồi nhập vào máy chủ khác.

Hai chức năng Xuất và Nhập chỉ tác động đến các file Lệnh và Trigger. Chúng không đọc hoặc ghi `config.yaml`, dữ liệu trạng thái, bản sao lưu hay file ngôn ngữ. Quá trình xuất/nhập cũng không thực thi lệnh hoặc hành động nào.

## Xuất

Chọn **Xuất** trên một mục cấu hình để tải mục đó về dưới dạng YAML (bao gồm các chú thích) hoặc sao chép nội dung vào clipboard. Với trigger, **Xuất kèm chuỗi…** lấy thêm các trigger mà nó khởi chạy (hoặc các trigger khởi chạy nó); bạn có thể bỏ chọn những trigger không cần. Ở mỗi file, nút **Xuất file** sẽ tải xuống đúng nội dung đang được lưu trên máy chủ. Nút **Xuất tất cả** ở đầu Explorer tạo một file `.zip`, bên trong có manifest `vc-export.yml` và mã checksum để kiểm tra tính toàn vẹn của từng file.

Chức năng xuất chỉ đọc những gì **đã lưu**. Các thay đổi trong bản nháp đang mở không được đưa vào, và hộp thoại có ghi rõ điều này. Định nghĩa có hành động console hoặc backend sẽ được đánh dấu: bạn vẫn xuất được, nhưng muốn nhập nó ở máy chủ khác thì người nhập cần quyền đặc quyền.

Trong chat hoặc console, lệnh `/velocityconduit editor export definition|file|chain|all …` ghi các file tương tự vào `plugins/velocityconduit/exports/` (chỉ giữ 20 file mới nhất). Lệnh này cần quyền chỉnh sửa vì nó ghi file lên máy chủ.

## Nhập

Nút **Nhập** (ở đầu Explorer, cần quyền chỉnh sửa) nhận một file `.yml`, nội dung YAML được dán vào, hoặc một file `.zip` đã xuất trước đó. Chưa có gì được ghi cho đến khi bạn xem kế hoạch nhập, trong đó mỗi mục cấu hình được liệt kê cùng trạng thái.

| Trạng thái | Ý nghĩa | Mặc định |
|---|---|---|
| mới | tên chưa có ai dùng | nhập |
| Trùng khớp | Đã tồn tại mục cấu hình có nội dung giống hệt | Bỏ qua |
| Xung đột | Tên đã được sử dụng nhưng nội dung khác nhau | Bỏ qua (có thể chọn **Thay thế** để xem diff, hoặc **Đổi tên**) |
| Không hợp lệ / Tên dành riêng / Tên không hợp lệ | Máy chủ không thể phân tích cấu hình, tên thuộc danh sách dành riêng (`velocityconduit`, `vc`) hoặc tên không được chấp nhận | Không thể nhập cho đến khi sửa nội dung hoặc đổi tên |
| Bị chặn | Mục cấu hình chứa hành động console hoặc backend nhưng bạn không có quyền đặc quyền | Không thể nhập |

Các mục cấu hình mới hoặc đã được đổi tên được ghi vào **một file mới do trình chỉnh sửa tạo, mỗi loại một file** (`_imported-<ngày>-<giờ>.yml`); file do người dùng tự tạo hoặc file mặc định đi kèm plugin sẽ không bị ghi đè hay chèn thêm nội dung. **Thay thế** sửa file đang chứa mục cấu hình đó, và thao tác sẽ bị từ chối nếu không thể sửa file mà không ảnh hưởng đến phần khác. Tên được tham chiếu trong các mục cấu hình khác (`then`, `run_trigger`) không bị tự động sửa theo; nếu một trigger đích đã bị đổi tên, bạn sẽ nhận được cảnh báo.

Sau khi chọn các mục cần nhập, plugin sẽ kiểm tra toàn bộ cấu hình như một tập hợp thống nhất. **Xem lại** và **Áp dụng** là hai bước riêng, dùng mã dùng một lần. Nếu có file không ghi được hoặc cấu hình mới bị từ chối khi tải lại, plugin sẽ khôi phục tất cả file đã thay đổi trong lần nhập đó và thông báo lỗi. Bản sao lưu của từng file bị thay thế nằm trong thẻ Sao lưu. Lưu ý: nếu proxy bị dừng đột ngột giữa lúc ghi nhiều file, quá trình nhập có thể chỉ hoàn tất một phần. Khi đó, hãy dùng các bản sao lưu để khôi phục thủ công. Nếu một file đã thay đổi sau khi bạn xem lại, hoặc một quản trị viên khác đang có bản nháp chưa lưu, việc áp dụng sẽ bị từ chối: hãy xem lại.

Kế hoạch có hành động đặc quyền không được áp dụng từ trình duyệt. Khi bạn nhấn Áp dụng, trang hiển thị một mã dùng một lần để chạy `/velocityconduit weditor import <mã> confirm` (người chạy lệnh cần quyền đặc quyền), giống như với bản nháp đặc quyền.

Giới hạn: 512 KiB cho mỗi nội dung YAML; 2 MiB cho mỗi file zip (tối đa 400 mục, mỗi mục 1 MiB, tổng 8 MiB sau khi giải nén); tối đa 200 mục cấu hình, mỗi mục tối đa 64 KiB. Plugin sẽ từ chối toàn bộ file ZIP nếu phát hiện nội dung nguy hiểm, chẳng hạn đường dẫn file cố ghi ra ngoài thư mục đích (path traversal), ZIP bomb, văn bản UTF-8 không hợp lệ hoặc ký tự điều khiển.

Trong chat hoặc console, hãy đặt file vào `plugins/velocityconduit/imports/` rồi chạy `/velocityconduit editor import <file>`, sau đó dùng `editor import show [n]`, `resolve <n> skip|import|replace|rename [tên]`, `review` và `confirm <token>` (hoặc `cancel`). Các mục được đánh số từ 1. Plugin chỉ đọc file thường nằm trực tiếp trong `imports/`; liên kết tượng trưng (symlink) bị từ chối. Việc tải file lên từ trình duyệt không có lệnh tương đương trong chat.

## Liên quan

- [Lệnh và Trigger](editor): Explorer, nơi có các nút xuất và nhập.
- [Sao lưu và khôi phục](backups): mỗi file bị thay thế đều được sao lưu trước khi lần nhập ghi vào nó.
