# Tích hợp

**Tích hợp** là kết nối giữa plugin này với những thứ bên ngoài nó: chính proxy Velocity, hoặc một plugin khác như VeloAuth. Các tích hợp quyết định bạn có thêm những sự kiện và `%placeholder%` nào, và hiện tại chúng có giá trị hay không. Weditor chỉ hiển thị thông tin; muốn thay đổi, bạn sửa trong `config.yaml`.

## Xem các tích hợp

- **Weditor:** thẻ **Cấu hình** có nhóm **Tích hợp** (chỉ đọc). Mỗi tích hợp hiển thị trạng thái, phiên bản, những gì nó cung cấp và các trigger đang nạp có phụ thuộc vào nó.
- **Chat hoặc console:** `/velocityconduit integrations` liệt kê các tích hợp, `integrations info <id>` xem chi tiết, `integrations check` kiểm tra lại mà không thay đổi gì.
- **Nhật ký khởi động:** mỗi tích hợp chiếm một dòng trong phần *Integrations*.

| Trạng thái | Ý nghĩa |
|---|---|
| Đang hoạt động | tích hợp đang được sử dụng |
| Chưa cài | plugin kia không có trên proxy này |
| Không tương thích | đã cài nhưng ở phiên bản mà plugin này không đọc được |
| Bị tắt do lỗi | gây ra quá nhiều lỗi trong một phút (`failure-threshold`); chạy `integrations check` để bật lại |
| Tắt trong config.yaml | bạn đã đặt `integrations.<tên>: off` |

## Ảnh hưởng tới các định nghĩa của bạn

Lệnh hoặc trigger dùng tới một tích hợp không hoạt động **vẫn được nạp và vẫn chỉnh sửa được**. Đây không bao giờ bị coi là lỗi, và không có gì bị xoá hay bị tắt trên đĩa.

- Trigger `veloauth_auth_success` (của VeloAuth) sẽ không bao giờ chạy, và khi nạp cấu hình bạn sẽ thấy một cảnh báo nêu rõ lý do.
- Placeholder của tích hợp không hoạt động sẽ hiển thị giá trị rỗng.
- Sự kiện, điều kiện và liên kết được cố định khi proxy khởi động. Vì vậy, cài đặt, gỡ bỏ hoặc tắt một tích hợp đều cần khởi động lại proxy. `integrations check` cho biết những gì đã thay đổi.

## Plugin bổ sung từ vựng

Một plugin khác trên proxy có thể thêm sự kiện trigger, `%placeholder%` và điều kiện của riêng nó qua API của
VelocityConduit khi proxy khởi động. Mỗi plugin như vậy là một tích hợp riêng, mang tên của nó: mọi thứ nó thêm đều
bắt đầu bằng tên đó (`on: quests_plus_quest_done`, `%quests_plus_level%`, `- quests_plus_has_quest: dragon`). Sự kiện
của nó nằm dưới tên plugin trong bộ chọn sự kiện, điều kiện và placeholder nằm cạnh những cái có sẵn, và các trang
tham khảo của Wiki này hiện chúng kèm ví dụ của chính plugin.

Mọi điều ở trên đều áp dụng cho nó: tắt nó bằng `integrations.<tên>: off`; nếu nó trả lời quá chậm hoặc lỗi quá nhiều
thì nó bị tắt cho tới khi chạy `integrations check`. Khi nó bị tắt, các định nghĩa của bạn vẫn nạp được, nhưng sự kiện
của nó không bao giờ chạy, điều kiện của nó không đạt và placeholder của nó để trống. Giá trị của nó luôn hiện dưới dạng
chữ thường. Chạy thử không thể hỏi plugin khác, nên không biết điều kiện như vậy có đạt hay không.

Nó cũng có thể thêm **hành động**, viết `- type: quests_plus_give_points` kèm các trường mà nó khai báo. Mọi hành
động đến từ plugin khác đều là hành động đặc quyền, giống `console_command`: lưu một định nghĩa dùng nó cần quyền đặc
quyền và, từ Weditor, một lần xác nhận ở console. Xem trước và chạy thử hiện nó là không mô phỏng. Khi plugin bị tắt,
hành động thất bại (`on_failure` của bạn chạy và cho biết plugin không hoạt động); nếu plugin ném lỗi, `on_error` chạy.

Khác với VeloAuth, từ vựng của một plugin chỉ tồn tại khi plugin đó được cài. Nếu bạn gỡ plugin, trigger lắng nghe một
sự kiện của nó hoặc dùng một điều kiện của nó sẽ không nạp được (báo cáo khởi động có ghi tên), còn placeholder của nó
hiện nguyên như đã viết. Hãy cài lại plugin, hoặc bỏ những phần đó đi.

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
