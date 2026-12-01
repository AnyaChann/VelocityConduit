# Tích hợp

**Tích hợp (integration)** là cách VelocityConduit kết nối với những thành phần khác trong máy chủ, chẳng hạn proxy Velocity hoặc plugin VeloAuth. Tích hợp có thể cung cấp thêm sự kiện và `%placeholders%` (biến thay thế) để bạn sử dụng trong cấu hình.

Weditor chỉ hiển thị trạng thái của các tích hợp. Muốn bật, tắt hoặc thay đổi cách một tích hợp hoạt động, bạn cần chỉnh `config.yaml`.

## Xem các tích hợp

- **Weditor:** thẻ **Cấu hình** có nhóm **Tích hợp** (chỉ đọc). Mỗi tích hợp hiển thị trạng thái, phiên bản, những gì nó cung cấp và các trigger đang nạp có phụ thuộc vào nó.
- **Chat hoặc console:** `/velocityconduit integrations` liệt kê các tích hợp, `integrations info <id>` xem chi tiết, `integrations check` kiểm tra lại mà không thay đổi gì.
- **Nhật ký khởi động:** mỗi tích hợp chiếm một dòng trong phần *Integrations*.

| Trạng thái | Ý nghĩa |
|---|---|
| Đang hoạt động | tích hợp đang được sử dụng |
| Chưa cài | plugin kia không có trên proxy này |
| Không tương thích | Plugin đã được cài nhưng phiên bản hoặc API của nó không tương thích với VelocityConduit |
| Bị tắt do lỗi | gây ra quá nhiều lỗi trong một phút (`failure-threshold`); chạy `integrations check` để bật lại |
| Tắt trong config.yaml | bạn đã đặt `integrations.<tên>: off` |

## Ảnh hưởng đến cấu hình hiện có của bạn

Nếu lệnh hoặc trigger sử dụng một tích hợp hiện không hoạt động, cấu hình đó **vẫn được nạp và bạn vẫn có thể chỉnh sửa**. Đây không bị xem là lỗi cấu hình; plugin cũng không tự xóa hoặc vô hiệu hóa file trên ổ đĩa.

- Trigger `veloauth_auth_success` (của VeloAuth) sẽ không bao giờ chạy, và khi nạp cấu hình bạn sẽ thấy một cảnh báo nêu rõ lý do.
- Placeholder của tích hợp không hoạt động sẽ hiển thị giá trị rỗng.
- Các sự kiện, điều kiện và liên kết (bindings) mà plugin cung cấp được đăng ký khi proxy khởi động. Vì vậy, cài đặt, gỡ bỏ hoặc tắt một tích hợp đều cần khởi động lại proxy. `integrations check` cho biết những gì đã thay đổi.

## VeloAuth

Bản VeloAuth bạn tải về không phát sự kiện đăng nhập nào, nên VelocityConduit theo dõi nó qua **auth server**.
VeloAuth không cho ai đi qua auth server khi chưa đăng nhập, nên lần đầu trong một lượt vào mà người chơi có mặt ở
một server khác là họ đã đăng nhập: lúc đó `veloauth_auth_success` chạy, mỗi lượt vào một lần. Cách này dùng được với
cả auth server `external` lẫn `embedded` của VeloAuth. `%auth_method%` là những gì quan sát được:

| `%auth_method%` | Khi nào |
|---|---|
| `premium` | tài khoản online mode (Mojang) |
| `offline` | đăng nhập bằng mật khẩu, đăng ký, hoặc còn phiên (VeloAuth không cho biết là cách nào) |
| `bedrock` | người chơi Bedrock được VeloAuth cho bỏ qua auth server (tuỳ chọn Floodgate của nó) |

Bản VeloAuth có sẵn `PlayerAuthenticatedEvent` riêng thì được đọc từ sự kiện đó, với `login`, `register`, `totp`,
`premium` hoặc `session`. `/velocityconduit integrations info veloauth` và dòng lúc khởi động cho biết VeloAuth đang
được theo dõi theo cách nào. Nếu VeloAuth thay đổi khiến cả hai cách đều không dùng được, nó hiện là *Không tương
thích* chứ không đoán mò.

## Plugin mở rộng các thành phần cấu hình

Một plugin khác trên proxy có thể thêm sự kiện trigger, `%placeholders%` và điều kiện của riêng nó qua API của
VelocityConduit khi proxy khởi động. Mỗi plugin như vậy là một tích hợp riêng, mang tên của nó: mọi thứ nó thêm đều
bắt đầu bằng tên đó (`on: quests_plus_quest_done`, `%quests_plus_level%`, `- quests_plus_has_quest: dragon`). Sự kiện
của nó nằm dưới tên plugin trong bộ chọn sự kiện, điều kiện và placeholder nằm cạnh những cái có sẵn, và các trang
tham khảo của Wiki này hiện chúng kèm ví dụ của chính plugin.

Các quy tắc quản lý tích hợp nêu trên cũng áp dụng với những plugin bổ sung thành phần cấu hình: tắt nó bằng `integrations.<tên>: off`; nếu plugin phản hồi quá chậm hoặc phát sinh quá nhiều lỗi, VelocityConduit sẽ tạm ngừng gọi plugin đó cho đến khi quản trị viên chạy `integrations check`. Khi plugin bị tắt, cấu hình của bạn vẫn được nạp. Tuy nhiên, sự kiện do plugin cung cấp sẽ không được kích hoạt, điều kiện của plugin sẽ không thỏa mãn và placeholder của plugin sẽ trả về giá trị rỗng.

Mọi giá trị do plugin cung cấp đều được hiển thị dưới dạng văn bản thuần (plain text), không được diễn giải thành mã định dạng. Chế độ chạy thử không gọi các plugin bên ngoài, vì vậy không thể xác định điều kiện do plugin đó cung cấp có thỏa mãn hay không.

Plugin cũng có thể đăng ký **hành động** riêng. Trong YAML, bạn gọi hành động đó bằng trường `type` và cung cấp các trường đầu vào mà nhà phát triển đã khai báo, ví dụ `- type: quests_plus_give_points`.

VelocityConduit luôn xem hành động do plugin bên ngoài cung cấp là hành động đặc quyền, tương tự `console_command`. Để lưu mục cấu hình có sử dụng hành động đó, người thực hiện phải có quyền đặc quyền; nếu lưu bằng Weditor, họ còn phải xác nhận trong console.

Bản xem trước và chế độ chạy thử sẽ đánh dấu hành động này là **không thể mô phỏng**. Nếu plugin bị tắt, hành động sẽ thất bại và `on_failure` có thể hiển thị lý do. Nếu plugin gặp lỗi khi xử lý hành động, `on_error` sẽ được kích hoạt.

Khác với tích hợp VeloAuth, các thành phần cấu hình do plugin bên ngoài đăng ký chỉ tồn tại khi plugin đó được cài đặt. Nếu bạn gỡ plugin cung cấp các thành phần này, những trigger sử dụng sự kiện hoặc điều kiện của plugin đó sẽ không thể được nạp. Báo cáo lúc khởi động sẽ cho biết cấu hình nào bị ảnh hưởng. Placeholder do plugin cung cấp sẽ không còn được xử lý; tên placeholder sẽ hiển thị nguyên văn trong nội dung. Hãy cài lại plugin, hoặc bỏ những phần đó đi.

## Placeholder của proxy

Các placeholder sau đến từ chính proxy và luôn có sẵn: `%proxy_server_count%`, `%proxy_server_online:<server>%` (số người chơi trên server đó, hoặc `Unknown` nếu proxy không biết tên server này), `%proxy_client_brand%`, `%proxy_client_version%`, `%proxy_protocol%` và `%proxy_virtual_host%`. Hai placeholder đầu tiên còn dùng được trong các trigger áp dụng cho toàn proxy, vốn không gắn với người chơi nào.

```yaml
message: "Sảnh: %proxy_server_online:lobby% người chơi, bạn đang chơi bằng %proxy_client_brand%"
```

## Thiết lập

```yaml
integrations:
  veloauth: auto          # auto hoặc off
  call-timeout: 1s
  failure-threshold: 20
```

Xem tài liệu tham chiếu cấu hình để biết các giới hạn. Thay đổi `veloauth` cần khởi động lại proxy; hai giá trị còn lại có hiệu lực sau khi tải lại (`/velocityconduit reload`).
