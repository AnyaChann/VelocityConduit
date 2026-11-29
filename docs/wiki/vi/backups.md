# Sao lưu và khôi phục

Mỗi lần trình chỉnh sửa lưu một file, file đó sẽ được sao chép vào thư mục `.editor-backups/` bên cạnh trước tiên. Nếu việc tải lại sau khi lưu thất bại, nội dung cũ sẽ được khôi phục tự động. Các lần bật/tắt lệnh và trigger dùng chung một bản sao lưu: khi file chỉ khác bản sao lưu gần nhất ở các dòng `enabled:`, bản đó đã lưu trạng thái trước các lần bật/tắt, nên không cần tạo thêm bản mới.

## Thẻ Sao lưu

- Chọn một file để xem dòng thời gian các bản sao lưu của nó, mới nhất ở trên cùng.
- Mở một bản sao lưu để xem nội dung và so sánh với file hiện tại.
- **Ghim** một bản sao lưu để nó không bị dọn dẹp tự động. Với mỗi file, các bản không được ghim vượt quá `editor.backups.max-per-file` sẽ bị xoá, bắt đầu từ bản cũ nhất. Trong chat hoặc console: `/velocityconduit editor backups pin <id>` và `unpin <id>`.

## Khôi phục

Việc khôi phục không bao giờ được áp dụng trực tiếp từ trình duyệt. Trang sẽ yêu cầu máy chủ cấp một mã dùng một lần, và bạn xác nhận bằng lệnh được hiển thị trong console hoặc chat của proxy. File hiện tại được sao lưu trước khi khôi phục, nên chính việc khôi phục cũng có thể được hoàn tác.

## Thiết lập liên quan

`editor.backups.max-per-file` (mặc định 20, cho phép từ 1 đến 100) có thể thay đổi trong [thẻ Cấu hình](configs).
