# Sao lưu và khôi phục

Trước mỗi lần lưu, trình chỉnh sửa tạo một bản sao của file trong thư mục `.editor-backups/` nằm cùng vị trí với file đó. Nếu cấu hình tải lại không thành công sau khi lưu, plugin sẽ tự khôi phục nội dung file trước đó.

Các thao tác bật hoặc tắt lệnh và trigger cũng dùng chung cơ chế sao lưu. Nếu file hiện tại chỉ khác bản sao lưu mới nhất ở các dòng `enabled:`, bản sao lưu đó đã chứa trạng thái trước khi bật/tắt. Vì vậy, plugin không tạo thêm một bản sao lưu trùng lặp.

## Thẻ Sao lưu

- Chọn một file để xem lịch sử các bản sao lưu. Bản mới nhất được hiển thị trước.
- Mở một bản sao lưu để xem nội dung tại thời điểm đó và đối chiếu với file hiện tại.
- **Ghim** một bản sao lưu để nó không bị dọn dẹp tự động. Với từng file, nếu số bản sao lưu chưa ghim vượt quá giới hạn `editor.backups.max-per-file`, plugin sẽ xóa các bản cũ nhất trước. Trong chat hoặc console: `/velocityconduit editor backups pin <id>` và `unpin <id>`.

## Khôi phục

Việc khôi phục không bao giờ được áp dụng trực tiếp từ trình duyệt. Trang sẽ yêu cầu máy chủ cấp một mã dùng một lần, và bạn xác nhận bằng lệnh được hiển thị trong console hoặc chat của proxy. File hiện tại được sao lưu trước khi khôi phục, nên chính việc khôi phục cũng có thể được hoàn tác.

## Thiết lập liên quan

`editor.backups.max-per-file` (mặc định 20, cho phép từ 1 đến 100) có thể thay đổi trong [thẻ Cấu hình](configs).
