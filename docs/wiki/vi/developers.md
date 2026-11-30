# Plugin xây dựng trên VelocityConduit

Các plugin Velocity khác có thể xây dựng trên VelocityConduit qua API của nó. Trang này nói điều đó có nghĩa gì với
bạn, người quản lý proxy; hướng dẫn cho người viết plugin nằm ở [docs/API.md](https://github.com/AnyaChann/VelocityConduit/blob/master/docs/API.md).

## Plugin có thể làm gì

- **Đọc** các lệnh và trigger của bạn, các tích hợp và những lần chạy trigger gần đây.
- **Khởi chạy một trigger bạn cho phép**: trigger lắng nghe `chain` và có `external: true` (**Plugin khác có thể khởi
  động** trong trình chỉnh sửa, xem [Chuỗi trigger](chains)). Điều kiện, thời gian chờ, `once` và `max_times` của nó vẫn
  áp dụng, và **Lần chạy gần đây** cùng `/velocityconduit history` ghi tên plugin. Ngoài ra không có gì được khởi chạy từ
  bên ngoài.
- **Giữ biến người chơi** mang tên của nó (ví dụ `quests_plus_stage`), tối đa 16 biến cho mỗi người chơi, ngoài 32 biến
  mà các hành động `set_var` của bạn dùng. Trigger của bạn đọc chúng bằng điều kiện `var` và `%var:<tên>%`.
- **Thêm từ vựng** khi proxy khởi động: sự kiện trigger, `%placeholder%`, điều kiện và hành động, tất cả mang tên của
  plugin (`on: quests_plus_quest_done`, `%quests_plus_level%`). Chúng hiện trong trình chỉnh sửa dưới tên plugin và trong
  các trang tham khảo của Wiki này kèm ví dụ của chính plugin. Xem [Tích hợp](integrations).

## Những gì vẫn do bạn quyết định

- Mọi **hành động** đến từ plugin khác đều là hành động đặc quyền, giống `console_command`: lưu một định nghĩa dùng nó
  cần quyền đặc quyền và, từ Weditor, một lần xác nhận ở console.
- Mỗi plugin như vậy là một [tích hợp](integrations): `/velocityconduit integrations` liệt kê nó, và
  `integrations.<tên>: off` trong `config.yaml` tắt nó. Một plugin lỗi quá nhiều, hoặc trả lời chậm hơn 50 ms, sẽ tự bị
  tắt cho tới khi chạy `integrations check`.
- Những gì plugin đưa vào luôn hiện dưới dạng chữ thường: `<red>` hay `&c` từ plugin không được coi là định dạng.
- Không plugin nào thay đổi các file YAML của bạn.

## Dùng thử

Dự án có một plugin mẫu nhỏ, `tools/example-addon` trong kho mã. Nó thêm một hành động chào người chơi, một sự kiện được
phát sau mỗi lần chào, một placeholder và một điều kiện; README của nó liệt kê các trigger để thử.
