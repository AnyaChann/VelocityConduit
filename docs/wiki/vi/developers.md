# Plugin xây dựng trên VelocityConduit

Các plugin chạy trên Velocity có thể tích hợp với VelocityConduit thông qua API công khai của nó. Trang này dành cho bạn, người quản trị proxy: trang giải thích plugin bên ngoài có thể làm gì và bạn vẫn kiểm soát những gì. Nếu bạn là người phát triển plugin, hãy xem [hướng dẫn sử dụng API](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/API.md).

## Plugin có thể làm gì

- **Xem thông tin** về các lệnh, trigger, tích hợp và lịch sử chạy trigger gần đây của máy chủ.
- **Kích hoạt trigger mà bạn đã cho phép**: trigger lắng nghe `chain` và có `external: true` (tùy chọn **Plugin khác có thể khởi chạy** trong trình chỉnh sửa, xem [Chuỗi trigger](chains)). Các điều kiện, thời gian hồi (`cooldown`), `once` và `max_times` của trigger vẫn được áp dụng. Tên plugin đã kích hoạt trigger sẽ xuất hiện trong mục **Lịch sử chạy gần đây** và kết quả của lệnh `/velocityconduit history`. Các trigger khác không được phép kích hoạt từ bên ngoài.
- **Lưu biến riêng cho từng người chơi**: plugin có thể tạo tối đa 16 biến cho mỗi người chơi. Tên biến phải bắt đầu bằng namespace (tiền tố định danh) của plugin, ví dụ `quests_plus_stage`. Các biến này có giới hạn riêng, không tính vào giới hạn 32 biến do các hành động `set_var` của bạn quản lý. Trigger có thể đọc các biến đó bằng điều kiện `var` hoặc placeholder `%var:<name>%`.
- **Bổ sung thành phần cấu hình** trong lúc proxy khởi động: sự kiện trigger, `%placeholders%`, điều kiện và hành động, tất cả mang tên của
  plugin (`on: quests_plus_quest_done`, `%quests_plus_level%`). Chúng hiện trong trình chỉnh sửa dưới tên plugin và trong
  các trang tham khảo của Wiki này kèm ví dụ của chính plugin. Xem [Tích hợp](integrations).

## Những gì vẫn do bạn quyết định

- Mọi **hành động** do plugin bên ngoài bổ sung đều được xem là hành động đặc quyền, tương tự `console_command`. Vì vậy, để lưu cấu hình có sử dụng hành động này, người thực hiện phải có quyền đặc quyền. Nếu lưu bằng Weditor, họ còn phải xác nhận thao tác trong console.
- Mỗi plugin như vậy là một [tích hợp](integrations): `/velocityconduit integrations` liệt kê nó, và
  `integrations.<tên>: off` trong `config.yaml` tắt nó. Nếu plugin phát sinh quá nhiều lỗi hoặc mất hơn 50 ms để phản hồi, VelocityConduit sẽ tạm ngừng gọi plugin đó. Quản trị viên có thể kích hoạt lại bằng lệnh `integrations check`.
- Mọi giá trị do plugin cung cấp luôn được hiển thị dưới dạng văn bản thuần (plain text): `<red>` hay `&c` từ plugin không được coi là định dạng.
- Không plugin nào thay đổi các file YAML của bạn.

## Dùng thử

Dự án có một plugin mẫu nhỏ, `tools/example-addon` trong kho mã. Nó thêm một hành động chào người chơi, một sự kiện được
phát sau mỗi lần chào, một placeholder và một điều kiện; README của nó liệt kê các trigger để thử.
