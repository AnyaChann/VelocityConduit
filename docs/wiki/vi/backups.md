# Sao lưu và khôi phục

Mỗi lần trình soạn thảo lưu, nó sao chép file đích vào thư mục `.editor-backups/` bên cạnh trước. Nếu việc tải lại sau khi lưu thất bại, nội dung cũ được khôi phục tự động. Bật/tắt lệnh và trigger dùng chung một bản sao lưu: khi file chỉ khác bản sao lưu mới nhất ở các dòng `enabled:`, bản đó đã giữ trạng thái trước các lần bật/tắt nên không tạo thêm bản mới.

## Thẻ Backups

- Chọn một file để xem dòng thời gian các bản chụp, mới nhất ở trên.
- Mở một bản chụp để xem nội dung và so sánh với file hiện tại.
- **Ghim** một bản chụp để nó không bị dọn tự động. Các bản chụp không ghim vượt quá `editor.backups.max-per-file` sẽ bị xoá, cũ nhất trước, theo từng file.

## Khôi phục

Việc khôi phục không bao giờ được áp dụng từ trình duyệt. Trang yêu cầu máy chủ cấp một mã dùng một lần, và bạn xác nhận trong console hoặc chat của proxy bằng lệnh được hiển thị. File hiện tại được sao lưu trước khi khôi phục, nên chính việc khôi phục cũng có thể hoàn tác.

## Thiết lập liên quan

`editor.backups.max-per-file` (mặc định 20, cho phép 1–100) có thể đổi trong [thẻ Configs](configs).
