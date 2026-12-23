# Xuất và nhập YAML

Weditor hỗ trợ chuyển cấu hình Lệnh và Trigger giữa các máy chủ VelocityConduit bằng YAML. Bạn có thể xuất cấu hình từ máy chủ này rồi nhập vào máy chủ khác.

Hai chức năng Xuất và Nhập chỉ tác động đến các file Lệnh và Trigger. Chúng không đọc hoặc ghi `config.yaml`, dữ liệu trạng thái, bản sao lưu hay file ngôn ngữ. Quá trình xuất/nhập cũng không thực thi lệnh hoặc hành động nào.

## Xuất

**Xuất** trong menu **⋯** của một định nghĩa tải định nghĩa đó về dưới dạng YAML (kèm các chú thích) hoặc sao chép nội dung. Với trigger, **Xuất kèm chuỗi…** lấy thêm các trigger mà nó khởi động (hoặc các trigger khởi động nó); bạn có thể bỏ chọn những trigger không cần. **Xuất** trong menu **⋯** của một file tải xuống đúng nội dung đang được lưu. Nút **Xuất tất cả thành một gói** phía trên danh sách tạo một file `.zip`, bên trong có manifest `vc-export.yml` và mã checksum để kiểm tra tính toàn vẹn của từng file.

Chức năng xuất chỉ đọc những gì **đã lưu**. Các thay đổi trong bản nháp đang mở không được đưa vào, và hộp thoại có ghi rõ điều này. Định nghĩa có hành động console hoặc backend sẽ được đánh dấu: bạn vẫn xuất được, nhưng muốn nhập nó ở máy chủ khác thì người nhập cần quyền đặc quyền.

Trong chat hoặc console, lệnh `/velocityconduit editor export definition|file|chain|all …` ghi các file tương tự vào `plugins/velocityconduit/exports/` (chỉ giữ 20 file mới nhất). Lệnh này cần quyền chỉnh sửa vì nó ghi file lên máy chủ.

## Nhập

Nút **Nhập YAML** phía trên danh sách cần quyền chỉnh sửa. Nó nhận một file `.yml`, nội dung YAML được dán vào, hoặc một file `.zip` đã xuất trước đó. Nhấn **Tiếp tục** để xem kế hoạch nhập, trong đó mỗi định nghĩa có một trạng thái. Lúc này chưa có gì được ghi.

| Trạng thái | Ý nghĩa | Cách xử lý |
|---|---|---|
| **mới** | tên chưa được dùng | **Nhập** |
| **giống** | đã có đúng định nghĩa đó | **Bỏ qua** |
| **trùng tên** | tên đã được dùng nhưng nội dung khác | **Bỏ qua**, trừ khi bạn chọn **Thay thế** (**Xem khác biệt** cho thấy điều gì sẽ đổi) hoặc **Đổi tên** |
| **không hợp lệ**, **bị dành riêng**, **tên sai** | plugin không đọc được định nghĩa, hoặc tên thuộc danh sách dành riêng (`velocityconduit`, `vc`), hoặc tên không được chấp nhận | không nhập được cho đến khi sửa nội dung hoặc đổi tên |
| **bị chặn** | có hành động console hoặc backend nhưng bạn không có quyền đặc quyền | không nhập được |

Các định nghĩa mới hoặc đã được đổi tên được ghi vào **một file mới cho mỗi loại** (`_imported-<ngày>-<giờ>.yml`); file viết tay hoặc file mặc định không bao giờ bị chèn thêm nội dung. **Thay thế** sửa file đang chứa định nghĩa đó, và thao tác sẽ bị từ chối nếu không thể sửa file mà không ảnh hưởng đến phần khác. Tên được nhắc tới trong các định nghĩa khác (`then`, `run_trigger`) không được tự động sửa theo; nếu một trigger đích đã bị đổi tên, bạn sẽ nhận được cảnh báo.

Sau khi bạn chọn các mục cần nhập, plugin kiểm tra toàn bộ kết quả cùng một lúc. **Xem lại** và **Áp dụng** là hai bước riêng, dùng mã dùng một lần. Nếu có file không ghi được hoặc cấu hình mới bị từ chối khi tải lại, plugin sẽ khôi phục tất cả file đã thay đổi trong lần nhập đó và thông báo lỗi. Bản sao lưu của từng file bị thay thế nằm trong thẻ **Sao lưu**. Lưu ý: nếu proxy bị dừng đột ngột giữa lúc ghi nhiều file, quá trình nhập có thể chỉ hoàn tất một phần. Khi đó, hãy dùng các bản sao lưu để khôi phục thủ công. Nếu một file đã thay đổi sau khi bạn xem lại, hoặc một quản trị viên khác đang có bản nháp chưa lưu cho file đó, việc áp dụng sẽ bị từ chối: hãy xem lại.

Kế hoạch có hành động console hoặc backend không được áp dụng từ trình duyệt. Khi đó nút **Lấy mã console** thay cho **Áp dụng** và hiện một lệnh dùng một lần, `/velocityconduit weditor import <mã> confirm`, để chạy trong console của proxy hoặc trong chat. Người chạy lệnh cần quyền đặc quyền.

Giới hạn: 512 KiB cho mỗi nội dung YAML; 2 MiB cho mỗi file zip (tối đa 400 mục, mỗi mục 1 MiB, tổng 8 MiB sau khi giải nén); tối đa 200 định nghĩa, mỗi định nghĩa tối đa 64 KiB. Plugin sẽ từ chối toàn bộ file ZIP nếu phát hiện nội dung nguy hiểm, chẳng hạn đường dẫn file cố ghi ra ngoài thư mục đích (path traversal), ZIP bomb, văn bản UTF-8 không hợp lệ hoặc ký tự điều khiển.

Trong chat hoặc console, hãy đặt file vào `plugins/velocityconduit/imports/` rồi chạy `/velocityconduit editor import <file>`, sau đó dùng `editor import show [n]`, `resolve <n> skip|import|replace|rename [tên]`, `review` và `confirm <token>` (hoặc `cancel`). Các mục được đánh số từ 1. Plugin chỉ đọc file thường nằm trực tiếp trong `imports/`; liên kết tượng trưng (symlink) bị từ chối. Việc tải file lên từ trình duyệt không có lệnh tương đương trong chat.

## Liên quan

- [Lệnh và Trigger](editor): Explorer, nơi có các nút và menu xuất, nhập.
- [Sao lưu và khôi phục](backups): mỗi file bị thay thế đều được sao lưu trước khi lần nhập ghi vào nó.
