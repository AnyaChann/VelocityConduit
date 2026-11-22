# Tổng quan và bắt đầu

Weditor là trình soạn thảo web tích hợp của VelocityConduit. Quản trị viên có thể duyệt, xem trước và thay đổi Lệnh (Commands), Trigger và một số thiết lập `config.yaml` được hỗ trợ ngay trên trình duyệt. Mọi trang Wiki này đều đi kèm plugin, nên Wiki hoạt động cả khi không có Internet.

## Đăng nhập

1. Trong console của proxy hoặc trong chat, chạy `/velocityconduit weditor start` (hoặc ngắn hơn: `/vc weditor start`).
2. Mở liên kết dùng một lần được in ra. Liên kết chỉ dùng được một lần và hết hạn nhanh.
3. Phiên trình duyệt có thời hạn ngắn. Một đồng hồ cạnh ô chọn ngôn ngữ cho biết thời gian còn lại (nhấn **+** bên cạnh để thêm 15 phút); khi phiên đã kết thúc, hãy dán liên kết mới vào ô trên trang để tiếp tục đúng chỗ đang làm.

Nếu không mở được trang hoặc bị từ chối liên tục, chạy `/velocityconduit weditor check`. [Kết nối](connecting) giải thích việc hết phiên, kết nối lại, lỗi khởi động và lệnh kiểm tra đó.

> Phiên của bạn có thể chỉ được đọc. Muốn chỉnh sửa cần quyền `velocityconduit.editor.edit`; chỉ duyệt thì cần quyền duyệt.

## Sửa, xem lại, áp dụng

Mọi thay đổi thông thường đều theo ba bước:

1. **Sửa** — thay đổi trường, hành động hoặc thiết lập. Thay đổi được lưu trong một bản nháp tách rời. Không có gì chạy và không file nào bị ghi.
2. **Xem lại** — mở **Review & apply** để xem kết quả kiểm tra, danh sách thay đổi và diff chính xác.
3. **Áp dụng** — máy chủ tạo bản sao lưu, ghi file, tải lại cấu hình và hoàn tác nếu tải lại thất bại.

Hai ngoại lệ có hiệu lực ngay: công tắc **Enabled** của một định nghĩa, và việc tạo, đổi tên hoặc xoá file YAML. Cả hai vẫn sao lưu và tải lại trên máy chủ.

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

Tài liệu tham khảo đầy đủ cho mọi loại lệnh, hành động, sự kiện trigger và điều kiện sẽ có trong bản phát hành sau. Trong lúc chờ, `docs/CONFIGURATION_REFERENCE.md` trong kho mã của plugin là nguồn chuẩn.
