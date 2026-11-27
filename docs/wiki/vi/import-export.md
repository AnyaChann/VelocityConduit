# Xuất và nhập YAML

Weditor có thể chuyển YAML giữa các máy chủ: xuất những gì bạn đang có và nhập những gì người khác gửi cho bạn. Cả hai chức năng chỉ đọc hoặc ghi Lệnh và Trigger; `config.yaml`, dữ liệu trạng thái (state), bản sao lưu và file ngôn ngữ không bao giờ được xuất hay nhập. Không thao tác nào trong số này chạy bất kỳ hành động nào.

## Xuất

Nút **Xuất** trên một định nghĩa cho phép tải định nghĩa đó về dưới dạng YAML (giữ nguyên các chú thích của nó) hoặc sao chép vào bộ nhớ tạm. Với trigger, **Xuất kèm chuỗi…** lấy thêm các trigger mà nó khởi chạy (hoặc các trigger khởi chạy nó); bạn có thể bỏ chọn những trigger không cần. Mỗi dòng file có nút **Xuất file** (xuất đúng file như đang lưu), và đầu Explorer có nút **Xuất tất cả** (một file `.zip`, kèm file `vc-export.yml` nhỏ chứa mã kiểm tra của từng file).

Chức năng xuất chỉ đọc những gì **đã lưu**. Các thay đổi trong bản nháp đang mở không được đưa vào, và hộp thoại có ghi rõ điều này. Định nghĩa có hành động console hoặc backend sẽ được đánh dấu: bạn vẫn xuất được, nhưng muốn nhập nó ở máy chủ khác thì người nhập cần quyền đặc quyền.

Trong chat hoặc console, lệnh `/velocityconduit editor export definition|file|chain|all …` ghi các file tương tự vào `plugins/velocityconduit/exports/` (chỉ giữ 20 file mới nhất). Lệnh này cần quyền chỉnh sửa vì nó ghi file lên máy chủ.

## Nhập

Nút **Nhập** (ở đầu Explorer, cần quyền chỉnh sửa) nhận một file `.yml`, nội dung YAML được dán vào, hoặc một file `.zip` đã xuất trước đó. Chưa có gì được ghi cho đến khi bạn xem kế hoạch nhập, trong đó mỗi định nghĩa được liệt kê kèm trạng thái của nó.

| Trạng thái | Ý nghĩa | Mặc định |
|---|---|---|
| mới | tên chưa có ai dùng | nhập |
| giống | đã có một định nghĩa giống hệt | bỏ qua |
| trùng tên | tên đã có nhưng nội dung khác | bỏ qua (có thể chọn **Thay thế**, kèm bản diff, hoặc **Đổi tên**) |
| không hợp lệ / bị dành riêng / tên sai | bộ phân tích của máy chủ từ chối, hoặc tên bị dành riêng (`velocityconduit`, `vc`) hay không được phép | không nhập được cho đến khi sửa hoặc đổi tên |
| bị chặn | có hành động console hoặc backend mà bạn không có quyền đặc quyền | không nhập được |

Định nghĩa mới và định nghĩa đã đổi tên được ghi vào **một file mới do trình chỉnh sửa tạo, mỗi loại một file** (`_imported-<ngày>-<giờ>.yml`); file viết tay hoặc file mặc định không bao giờ bị ghi thêm vào. **Thay thế** sửa file đang chứa định nghĩa đó, và mục đó sẽ bị từ chối nếu không thể sửa file mà không ảnh hưởng đến phần khác. Tên được nhắc tới trong các định nghĩa khác (`then`, `run_trigger`) không bị tự động sửa theo; nếu một trigger đích đã bị đổi tên, bạn sẽ nhận được cảnh báo.

Toàn bộ kết quả được kiểm tra cùng một lúc. **Xem lại** và **Áp dụng** là hai bước riêng, dùng mã dùng một lần. Nếu ghi một file bị lỗi hoặc lần tải lại cấu hình từ chối kết quả, mọi file mà lần nhập đã đụng tới đều được khôi phục và lỗi được báo lại. Bản sao lưu của từng file bị thay thế nằm trong thẻ Sao lưu. Nếu chính proxy dừng giữa hai lần ghi file thì lần nhập không còn trọn vẹn; khi đó các bản sao lưu là thứ giúp bạn khôi phục. Nếu một file đã thay đổi sau khi bạn xem lại, hoặc một quản trị viên khác đang có bản nháp chưa lưu, việc áp dụng sẽ bị từ chối: hãy xem lại.

Kế hoạch có hành động đặc quyền không được áp dụng từ trình duyệt. Khi bạn nhấn Áp dụng, trang hiển thị một mã dùng một lần để chạy `/velocityconduit weditor import <mã> confirm` (người chạy lệnh cần quyền đặc quyền), giống như với bản nháp đặc quyền.

Giới hạn: 512 KiB cho mỗi nội dung YAML; 2 MiB cho mỗi file zip (tối đa 400 mục, mỗi mục 1 MiB, tổng 8 MiB sau khi giải nén); tối đa 200 định nghĩa, mỗi định nghĩa tối đa 64 KiB. Một file nén độc hại (tên file thoát ra ngoài thư mục, bom nén, UTF-8 sai, ký tự điều khiển) sẽ bị từ chối toàn bộ.

Trong chat hoặc console, hãy đặt file vào `plugins/velocityconduit/imports/` rồi chạy `/velocityconduit editor import <file>`, sau đó dùng `editor import show [n]`, `resolve <n> skip|import|replace|rename [tên]`, `review` và `confirm <token>` (hoặc `cancel`). Các mục được đánh số từ 1. Plugin chỉ đọc file thường nằm trực tiếp trong `imports/`; liên kết tượng trưng (symlink) bị từ chối. Việc tải file lên từ trình duyệt không có lệnh tương đương trong chat.

## Liên quan

- [Lệnh và Trigger](editor): Explorer, nơi có các nút xuất và nhập.
- [Sao lưu và khôi phục](backups): mỗi file bị thay thế đều được sao lưu trước khi lần nhập ghi vào nó.
