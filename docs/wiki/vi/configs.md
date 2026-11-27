# Thẻ Configs

Thẻ **Configs** chỉnh sửa một danh sách cố định các thiết lập trong `config.yaml` của plugin. Thẻ này chỉ có trong Weditor; trình soạn thảo trong game và console không có.

## Thiết lập được hỗ trợ

| Đường dẫn YAML | Giá trị cho phép | Mặc định |
|---|---|---|
| `state.prune-after` | `off`, hoặc thời lượng ít nhất `1d` | `off` |
| `chain.max-depth` | 1–32 | 8 |
| `chain.max-runs` | 1–500 | 32 |
| `chain.retries` | 0–10 | 3 |
| `chain.retry-delay` | 100ms–5m | 1s |
| `editor.backups.max-per-file` | 1–100 (không cho phép 0) | 20 |

Mỗi trường hiển thị mô tả, giá trị hiện tại, giá trị mặc định và khoảng cho phép. Khoá không có trong file sẽ dùng giá trị mặc định; thẻ ghi rõ điều đó thay vì giả vờ rằng giá trị mặc định đã được ghi vào file.

Sau khi nâng cấp, plugin thêm các thiết lập mà phiên bản mới đem lại vào `config.yaml` của bạn khi khởi động, kèm chú thích, mà không đổi giá trị của bạn; file cũ được giữ trong Sao lưu. Nhờ vậy một thiết lập ra đời sau cũng hiện ở đây và sửa được như các thiết lập khác.

## Cách lưu một thay đổi

1. Nhập giá trị mới. Thay đổi chỉ nằm trên trang cho tới khi bạn nhấn **Review & apply**.
2. Phần xem lại liệt kê mọi đường dẫn đã đổi cùng giá trị cũ và mới.
3. **Confirm & apply** chỉ vá đúng các giá trị đó. Chú thích, thứ tự khoá và khoá không xác định được giữ nguyên. Máy chủ tạo bản sao lưu trước, tải lại cấu hình, và nếu tải lại bị từ chối thì khôi phục file trước đó.

Nếu `config.yaml` bị thay đổi trên đĩa sau khi bạn mở thẻ, phần xem lại sẽ bị từ chối. Hãy làm mới và sửa lại.

## Vì sao editor.web.* chỉ đọc

Nhóm **Web editor connection & security** hiển thị mọi giá trị `editor.web.*` chỉ để tham khảo. Đổi địa chỉ bind, cổng, URL công khai, thời hạn phiên hay danh sách proxy tin cậy từ trình duyệt có thể cắt chính phiên đang thực hiện thay đổi hoặc làm yếu bảo mật. Máy chủ từ chối các thay đổi này kể cả khi yêu cầu không đến từ trang này.

Để thay đổi các giá trị này:

1. Sửa trực tiếp `config.yaml` trên máy chủ.
2. Chạy `/velocityconduit reload`. Đổi địa chỉ bind hoặc cổng sẽ dừng listener đang chạy.
3. Chạy `/velocityconduit weditor start` để nhận liên kết mới.

## Cố ý không có ở đây

- `settings.useLegacyColours` đã lỗi thời và bị bỏ qua. Định dạng được nhận diện theo từng tin nhắn; xem [Định dạng tin nhắn](text-formats).
- Lệnh và trigger được sửa trong thẻ riêng của chúng, không bao giờ từ Configs.
