# Tích hợp

**Tích hợp** là kết nối giữa plugin này và thứ nằm ngoài nó: chính proxy Velocity, hoặc một plugin khác như VeloAuth. Tích hợp quyết định có thêm những sự kiện và `%placeholder%` nào, và hiện tại chúng có giá trị hay không. Weditor chỉ hiển thị; bạn thay đổi trong `config.yaml`.

## Xem chúng

- **Weditor:** thẻ **Configs** có mục **Integrations** chỉ đọc. Mỗi tích hợp hiện trạng thái, phiên bản, những gì nó cung cấp và các trigger đang tải phụ thuộc vào nó.
- **Chat hoặc console:** `/velocityconduit integrations` liệt kê, `integrations info <id>` xem chi tiết, `integrations check` kiểm tra lại mà không đổi gì.
- **Nhật ký khởi động:** mỗi tích hợp một dòng trong mục *Integrations*.

| Trạng thái | Ý nghĩa |
|---|---|
| Đang hoạt động | đang được dùng |
| Chưa cài | plugin kia không có trên proxy này |
| Không tương thích | đã cài nhưng không ở dạng mà plugin này đọc được |
| Bị tắt do lỗi | gây quá nhiều lỗi trong một phút (`failure-threshold`); `integrations check` bật lại |
| Tắt trong config.yaml | bạn đặt `integrations.<tên>: off` |

## Ảnh hưởng đến định nghĩa của bạn

Lệnh hoặc trigger dùng thứ thuộc về một tích hợp không hoạt động **vẫn được tải và vẫn sửa được**. Đó không bao giờ là lỗi, và không có gì bị xóa hay tắt trên đĩa.

- Trigger `veloauth_auth_success` (VeloAuth) sẽ không bao giờ chạy, và khi tải có một cảnh báo nói rõ lý do.
- Placeholder của tích hợp không hoạt động hiện giá trị rỗng.
- Sự kiện, điều kiện và liên kết được cố định khi proxy khởi động. Vì vậy cài, gỡ hoặc tắt một tích hợp cần khởi động lại. `integrations check` cho biết có gì thay đổi.

## Placeholder từ proxy

Các placeholder này đến từ chính proxy và luôn có: `%proxy_server_count%`, `%proxy_server_online:<server>%` (số người trên server đó, `Unknown` nếu proxy không biết tên), `%proxy_client_brand%`, `%proxy_client_version%`, `%proxy_protocol%` và `%proxy_virtual_host%`. Hai cái đầu cũng dùng được trong trigger toàn proxy vốn không có người chơi.

```yaml
message: "Sảnh: %proxy_server_online:lobby% người, bạn chơi bằng %proxy_client_brand%"
```

## Thiết lập

```yaml
integrations:
  veloauth: auto          # auto hoặc off
  call-timeout: 1s
  failure-threshold: 20
```

Xem tài liệu tham chiếu cấu hình để biết giới hạn. Đổi `veloauth` cần khởi động lại; hai giá trị còn lại áp dụng khi reload.
