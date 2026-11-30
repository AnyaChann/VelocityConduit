# Thẻ Cấu hình

Thẻ **Cấu hình** trong Weditor cho phép bạn chỉnh sửa một số thiết lập được plugin hỗ trợ trong file `config.yaml`. Danh sách này được xác định sẵn; bạn không thể thêm tùy ý các khóa cấu hình tại đây. Thẻ Cấu hình chỉ có trong Weditor, không có trong trình chỉnh sửa qua chat hoặc console.

## Phiên đăng nhập

Phần đầu thẻ cho biết tài khoản nào đang truy cập Weditor và phiên đăng nhập còn hiệu lực trong bao lâu. Đây chỉ là thông tin để xem, không phải các thiết lập có thể chỉnh sửa; nội dung ở phần này không được ghi vào `config.yaml`.

| Dòng | Nội dung |
|---|---|
| Tài khoản truy cập | Console của proxy hoặc người chơi (kèm UUID) |
| Quyền | xem, chỉnh sửa, hành động đặc quyền |
| Kết nối qua | Relay (hiển thị địa chỉ và cho biết kết nối có được mã hóa đầu cuối hay không), hoặc máy chủ web của proxy (hiển thị địa chỉ) |
| Thời điểm đăng nhập | Thời điểm đăng nhập và khoảng thời gian đã trôi qua |
| Phiên hết hạn | Thời gian còn lại nếu bạn không thao tác; mỗi lần sử dụng trang sẽ gia hạn phiên |
| Giới hạn đăng nhập | 8 giờ kể từ lúc đăng nhập, và thời gian còn lại |

Nút **+15 phút** gia hạn phiên giống nút **+** cạnh đồng hồ; nút **Đăng xuất** kết thúc phiên ngay.

## Thiết lập được hỗ trợ

| Đường dẫn YAML | Giá trị cho phép | Mặc định |
|---|---|---|
| `state.prune-after` | `off`, hoặc một khoảng thời gian tối thiểu `1d` | `off` |
| `chain.max-depth` | 1–32 | 8 |
| `chain.max-runs` | 1–500 | 32 |
| `chain.retries` | 0–10 | 3 |
| `chain.retry-delay` | 100ms–5m | 1s |
| `editor.backups.max-per-file` | 1–100 (không cho phép 0) | 20 |

Với mỗi thiết lập, Weditor hiển thị mô tả, giá trị hiện tại, giá trị mặc định và phạm vi giá trị được chấp nhận. Nếu một khóa chưa có trong file, plugin vẫn sử dụng giá trị mặc định. Weditor sẽ ghi rõ trường hợp này để bạn không nhầm rằng giá trị mặc định đã được lưu trong file.

Sau khi nâng cấp, mỗi lần khởi động plugin sẽ thêm vào `config.yaml` của bạn các thiết lập mà phiên bản mới mang lại, kèm chú thích, mà không thay đổi giá trị nào của bạn; file cũ được giữ lại trong thẻ Sao lưu. Nhờ vậy, một thiết lập ra đời sau cũng hiển thị ở đây và chỉnh sửa được như các thiết lập khác.

## Cách lưu một thay đổi

1. Nhập giá trị mới. Thay đổi chỉ nằm trên trang cho tới khi bạn nhấn **Xem lại & áp dụng**.
2. Màn hình xem lại liệt kê mọi đường dẫn đã thay đổi, kèm giá trị cũ và mới.
3. **Xác nhận & áp dụng** chỉ sửa đúng các giá trị đó. Các chú thích, thứ tự khóa và cả những khóa mà Weditor không nhận diện đều được giữ nguyên. Máy chủ tạo bản sao lưu trước, sau đó tải lại cấu hình; nếu việc tải lại bị từ chối, file trước đó sẽ được khôi phục.

Nếu `config.yaml` bị thay đổi trên đĩa sau khi bạn mở thẻ, bước xem lại sẽ bị từ chối. Hãy nhấn **Làm mới** rồi thực hiện lại thay đổi.

## Vì sao editor.web.* chỉ đọc

Nhóm **Kết nối và bảo mật Web Editor** hiển thị mọi giá trị `editor.web.*` chỉ để tham khảo. Nếu thay đổi địa chỉ bind, cổng, URL công khai, thời hạn phiên hay danh sách proxy tin cậy từ trình duyệt, bạn có thể tự cắt đứt chính phiên đang thực hiện thay đổi, hoặc làm suy yếu bảo mật. Máy chủ từ chối những thay đổi này, kể cả khi yêu cầu không đến từ trang này.

Để thay đổi các giá trị này:

1. Sửa trực tiếp `config.yaml` trên máy chủ.
2. Chạy `/velocityconduit reload`. Nếu đổi địa chỉ bind hoặc cổng, máy chủ web đang chạy sẽ dừng.
3. Chạy `/velocityconduit weditor` để lấy liên kết đăng nhập mới.

## Cố ý không có ở đây

- `settings.useLegacyColours` đã lỗi thời và bị bỏ qua. Định dạng được nhận diện riêng cho từng tin nhắn; xem [Định dạng tin nhắn](text-formats).
- Lệnh và trigger được chỉnh sửa trong thẻ riêng của chúng, không bao giờ từ thẻ Cấu hình.
