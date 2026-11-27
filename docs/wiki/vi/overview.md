# Tổng quan và bắt đầu

Weditor là trình chỉnh sửa web tích hợp sẵn trong VelocityConduit. Ngay trên trình duyệt, quản trị viên có thể duyệt, xem trước và chỉnh sửa các Lệnh, Trigger cùng một số thiết lập được hỗ trợ trong `config.yaml`. Toàn bộ Wiki này được đóng gói cùng plugin, nên vẫn đọc được khi không có Internet.

## Đăng nhập

1. Trong console của proxy hoặc trong chat, chạy `/velocityconduit weditor` (hoặc gọn hơn: `/vc weditor`). Mặc định, Weditor được mở qua relay nên không cần mở cổng; nếu muốn dùng một cổng trên chính máy này, hãy chạy `/vc weditor mode local`.
2. Mở liên kết đăng nhập được in ra. Liên kết chỉ dùng được một lần và sẽ hết hạn sau ít phút.
3. Phiên làm việc trên trình duyệt có thời hạn. Đồng hồ cạnh ô chọn ngôn ngữ cho biết thời gian còn lại; nhấn **+** bên cạnh để thêm 15 phút. Khi phiên đã kết thúc, hãy dán liên kết mới vào ô trên trang để tiếp tục đúng chỗ bạn đang làm.

Nếu không mở được trang hoặc liên tục bị từ chối, hãy chạy `/velocityconduit weditor check`. Trang [Kết nối](connecting) giải thích về việc hết phiên, kết nối lại, lỗi khi khởi động và lệnh kiểm tra này.

> Phiên của bạn có thể chỉ có quyền xem. Để chỉnh sửa, bạn cần quyền `velocityconduit.editor.edit`; để duyệt, chỉ cần quyền xem.

## Sửa, xem lại và áp dụng

Mọi thay đổi thông thường đều đi qua các bước sau:

1. **Sửa**: thay đổi một trường, một hành động hoặc một thiết lập. Thay đổi được giữ trong một bản nháp riêng; chưa có gì được chạy và chưa có file nào bị ghi.
2. **Lưu**: nhấn **Lưu** trên thanh bản nháp, hoặc `Ctrl+S` (`⌘S` trên Mac). Máy chủ kiểm tra bản nháp, tạo bản sao lưu, ghi file, tải lại cấu hình, và hoàn tác nếu việc tải lại thất bại. Bản nháp có lỗi sẽ không được lưu: màn hình **Xem thay đổi** mở ra và liệt kê các lỗi. Cảnh báo không chặn việc lưu; thông báo sau khi lưu sẽ nêu rõ chúng.
3. **Xem lại** (tuỳ chọn): **Xem thay đổi** hiển thị kết quả kiểm tra tính hợp lệ, danh sách thay đổi và bản diff chính xác, kèm nút **Xác nhận & áp dụng** để lưu ngay từ đó.

Mỗi lúc chỉ có một bản nháp được mở. Nếu bạn sửa một lệnh hoặc trigger khác trong khi bản nháp hiện tại chưa được lưu, Weditor sẽ hỏi: **Lưu rồi tiếp tục**, **Bỏ rồi tiếp tục** hoặc **Ở lại**.

Có hai ngoại lệ có hiệu lực ngay lập tức: công tắc **Bật** của một định nghĩa, và việc tạo, đổi tên hoặc xoá file YAML. Cả hai vẫn được sao lưu và tải lại trên máy chủ. Riêng định nghĩa có hành động console hoặc backend (`console_command`, `kick`, `transfer`…) thì không bật hay tắt ngay: Weditor hiển thị một lệnh dùng một lần để bạn xác nhận trong console, giống như khi lưu bản nháp có các hành động đó.

## Giao diện sáng và tối

Weditor theo chế độ sáng hoặc tối của hệ thống. Nút cạnh ô chọn ngôn ngữ chuyển giữa **Tự động (theo hệ thống)**, **Sáng** và **Tối**; lựa chọn của bạn được ghi nhớ trên trình duyệt này. Phần xem trước tin nhắn luôn giữ nền tối của khung chat Minecraft ở cả hai chế độ, để màu sắc hiển thị giống như trong game.

## Đọc tiếp

- [Lệnh và Trigger](editor): giới thiệu ngắn về trình chỉnh sửa.
- [Thẻ Cấu hình](configs): phiên đăng nhập và các thiết lập `config.yaml` được hỗ trợ.
- [Định dạng tin nhắn](text-formats): Legacy, Raw và MiniMessage.
- [Xuất và nhập YAML](import-export): chuyển YAML giữa các máy chủ.
- [Kết nối](connecting): hết phiên, kết nối lại và lệnh kiểm tra kết nối.
- [Sao lưu và khôi phục](backups): hoàn tác thay đổi một cách an toàn.
- [Quy trình từng bước](workflows): hướng dẫn chi tiết cho từng tác vụ.
- [Tích hợp](integrations): proxy, VeloAuth và điều gì xảy ra khi thiếu một tích hợp.
- [Ngôn ngữ và bản dịch](language): ngôn ngữ giao diện và cách thêm ngôn ngữ mới.

Phần tham khảo bao gồm mọi loại lệnh, hành động, sự kiện trigger, điều kiện và placeholder. Phần này được tạo ra từ chính plugin bạn đang chạy, nên luôn khớp với phiên bản đó:

- [Các loại lệnh](command-types): mọi loại lệnh và các trường của chúng.
- [Các loại hành động](action-types): mọi hành động, các trường và tác dụng của chúng.
- [Sự kiện Trigger](trigger-events): mọi sự kiện khởi động, phạm vi và những giá trị mà sự kiện cung cấp.
- [Điều kiện](conditions): các điều kiện và các nhóm `all`, `any`, `not`.
- [Chuỗi Trigger](chains): `then`, `run_trigger`, `on: chain`, giới hạn và cơ chế thử lại.
- [Placeholder và giới hạn](placeholders): mọi placeholder và các giới hạn khi chạy.
- [Ví dụ chi tiết](examples): các file hoàn chỉnh để sao chép.
