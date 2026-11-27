# Tổng quan và bắt đầu

Weditor là trình soạn thảo web tích hợp của VelocityConduit. Quản trị viên có thể duyệt, xem trước và thay đổi Lệnh (Commands), Trigger và một số thiết lập `config.yaml` được hỗ trợ ngay trên trình duyệt. Mọi trang Wiki này đều đi kèm plugin, nên Wiki hoạt động cả khi không có Internet.

## Đăng nhập

1. Trong console của proxy hoặc trong chat, chạy `/velocityconduit weditor` (hoặc ngắn hơn: `/vc weditor`). Lệnh mở qua relay, không cần mở cổng; `/vc weditor mode local` thay vào đó dùng một cổng trên máy này.
2. Mở liên kết dùng một lần được in ra. Liên kết chỉ dùng được một lần và hết hạn nhanh.
3. Phiên trình duyệt có thời hạn ngắn. Một đồng hồ cạnh ô chọn ngôn ngữ cho biết thời gian còn lại (nhấn **+** bên cạnh để thêm 15 phút); khi phiên đã kết thúc, hãy dán liên kết mới vào ô trên trang để tiếp tục đúng chỗ đang làm.

Nếu không mở được trang hoặc bị từ chối liên tục, chạy `/velocityconduit weditor check`. [Kết nối](connecting) giải thích việc hết phiên, kết nối lại, lỗi khởi động và lệnh kiểm tra đó.

> Phiên của bạn có thể chỉ được đọc. Muốn chỉnh sửa cần quyền `velocityconduit.editor.edit`; chỉ duyệt thì cần quyền duyệt.

## Sửa, xem lại, áp dụng

Mọi thay đổi thông thường đều theo các bước:

1. **Sửa** — thay đổi trường, hành động hoặc thiết lập. Thay đổi được lưu trong một bản nháp tách rời. Không có gì chạy và không file nào bị ghi.
2. **Lưu** — nhấn **Lưu** trên thanh bản nháp, hoặc `Ctrl+S` (`⌘S` trên Mac). Máy chủ kiểm tra bản nháp, tạo bản sao lưu, ghi file, tải lại cấu hình và hoàn tác nếu tải lại thất bại. Bản nháp có lỗi thì không được lưu: **Xem thay đổi** mở ra và liệt kê các lỗi. Cảnh báo không chặn việc lưu; thông báo sẽ nêu chúng.
3. **Xem lại** (tuỳ chọn) — **Xem thay đổi** hiện kết quả kiểm tra, danh sách thay đổi và diff chính xác, kèm **Xác nhận & áp dụng** để lưu từ đó.

Mỗi lúc chỉ mở một bản nháp. Nếu bạn sửa lệnh hoặc trigger khác khi bản nháp hiện tại chưa lưu, Weditor hỏi: **Lưu rồi tiếp tục**, **Bỏ rồi tiếp tục** hoặc **Ở lại**.

Hai ngoại lệ có hiệu lực ngay: công tắc **Enabled** của một định nghĩa, và việc tạo, đổi tên hoặc xoá file YAML. Cả hai vẫn sao lưu và tải lại trên máy chủ. Một định nghĩa có hành động console hoặc backend (`console_command`, `kick`, `transfer`…) thì không bật hay tắt ngay: Weditor hiện lệnh dùng một lần để xác nhận trong console, giống như khi lưu bản nháp như vậy.

## Sáng và tối

Weditor theo cài đặt sáng hoặc tối của hệ thống. Nút bên cạnh ô chọn ngôn ngữ chuyển giữa **Tự động**, **Sáng** và **Tối**; lựa chọn của bạn được nhớ trong trình duyệt này. Phần xem trước tin nhắn giữ nền tối của khung chat Minecraft ở cả hai chế độ, để màu sắc trông như trong game.

## Đọc tiếp

- [Lệnh và Trigger](editor) — giới thiệu ngắn về trình soạn thảo.
- [Thẻ Configs](configs) — các thiết lập `config.yaml` được hỗ trợ.
- [Định dạng tin nhắn](text-formats) — Legacy, Raw và MiniMessage.
- [Xuất và nhập YAML](import-export) — chuyển YAML giữa các máy chủ.
- [Kết nối](connecting) — hết phiên, kết nối lại và lệnh kiểm tra kết nối.
- [Sao lưu và khôi phục](backups) — hoàn tác thay đổi an toàn.
- [Quy trình từng bước](workflows) — hướng dẫn chi tiết từng tác vụ.
- [Tích hợp](integrations) — proxy, VeloAuth và điều gì xảy ra khi thiếu một tích hợp.
- [Ngôn ngữ và bản dịch](language) — ngôn ngữ giao diện và cách thêm ngôn ngữ mới.

Phần tham khảo bao gồm mọi loại lệnh, hành động, sự kiện trigger, điều kiện và placeholder. Phần này được tạo từ chính plugin bạn đang chạy, nên luôn khớp với phiên bản của nó:

- [Các loại lệnh](command-types) — mọi loại lệnh và các trường của chúng.
- [Các loại hành động](action-types) — mọi hành động, các trường và tác dụng của chúng.
- [Sự kiện Trigger](trigger-events) — mọi sự kiện khởi động, phạm vi và các giá trị nó điền.
- [Điều kiện](conditions) — các điều kiện và các nhóm `all`, `any`, `not`.
- [Chuỗi Trigger](chains) — `then`, `run_trigger`, `on: chain`, giới hạn và thử lại.
- [Placeholder và giới hạn](placeholders) — mọi placeholder và giới hạn khi chạy.
- [Ví dụ chi tiết](examples) — các file đầy đủ để sao chép.
