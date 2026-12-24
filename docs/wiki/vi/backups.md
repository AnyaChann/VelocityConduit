# Sao lưu và khôi phục

Trước mỗi lần lưu, trình chỉnh sửa tạo một bản sao của file trong thư mục `.editor-backups/` nằm cùng vị trí với file đó. Nếu cấu hình tải lại không thành công sau khi lưu, plugin sẽ tự khôi phục nội dung file trước đó.

Các thao tác bật hoặc tắt lệnh và trigger cũng dùng chung cơ chế sao lưu. Nếu file hiện tại chỉ khác bản sao lưu mới nhất ở các dòng `enabled:`, bản sao lưu đó đã chứa trạng thái trước khi bật/tắt. Vì vậy, plugin không tạo thêm một bản sao lưu trùng lặp.

## Thẻ Sao lưu

- Chọn một file để xem lịch sử của nó: file như hiện tại, rồi tới các phiên bản đã lưu, mới nhất ở trên.
- Chọn một phiên bản để xem việc khôi phục nó sẽ thay đổi gì. Chỉ xem thì không có gì thay đổi.
- **Ghim** một phiên bản để nó không bị dọn tự động. Khi một file có nhiều phiên bản hơn `editor.backups.max-per-file`, tính cả các phiên bản đã ghim, những phiên bản cũ nhất chưa ghim sẽ bị xoá. Phiên bản đã ghim thì không bao giờ bị xoá tự động. Trong chat hoặc console: `/velocityconduit editor backups pin <id>` và `unpin <id>`.
- **Xoá** bỏ hẳn một phiên bản đã lưu. File hiện tại không thay đổi, và phiên bản đã ghim phải được bỏ ghim trước.

## Khôi phục

**Khôi phục phiên bản** không ghi gì từ trình duyệt. Trang hiển thị một lệnh dùng một lần, và bạn xác nhận việc khôi phục bằng cách chạy lệnh đó trong console của proxy hoặc trong chat. File hiện tại được sao lưu trước khi khôi phục, nên chính việc khôi phục cũng có thể được hoàn tác.

## Bản sao lưu của mẫu

Khi bạn xoá hoặc thay một [mẫu](editor#mau) của mình, file của mẫu được chép vào `plugins/velocityconduit/presets/.editor-backups/` trước. Thẻ **Sao lưu** không liệt kê các bản này. Để lấy lại một mẫu, hãy chép bản sao vào thư mục `presets` rồi bỏ phần ngày giờ và `.bak` ở cuối tên file.

## Thiết lập liên quan

`editor.backups.max-per-file` (mặc định 20, cho phép từ 1 đến 100) có thể thay đổi trong [thẻ Cấu hình](configs).
