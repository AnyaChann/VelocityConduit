# Định dạng tin nhắn: Legacy, Raw, MiniMessage

VelocityConduit tự nhận diện định dạng của từng mẫu tin nhắn. Không có công tắc chung.

## Ba định dạng

| Định dạng | Nhận diện khi | Ví dụ |
|---|---|---|
| **MiniMessage** | văn bản chứa một thẻ MiniMessage hợp lệ | `<gold>Welcome</gold>` |
| **Legacy** | không có thẻ MiniMessage nhưng có ít nhất một mã `&` hoặc `§` hợp lệ | `&aWelcome` |
| **Raw** | không có cả hai; văn bản hiển thị nguyên văn | `Research & Development` |

Việc nhận diện chỉ dựa vào cú pháp thật. Văn bản như `<3` hay `<từ>` không xác định vẫn là Raw, và dấu `&` không theo sau bởi mã hợp lệ thì không phải định dạng.

## Quy tắc

- Việc nhận diện chạy trên mẫu **trước khi** điền placeholder. Tên người chơi và tham số lệnh được chèn dưới dạng văn bản thường, nên không thể chèn màu hay thẻ.
- Một mẫu không được trộn mã Legacy và thẻ MiniMessage. Bước kiểm tra sẽ báo lỗi này trước khi bản nháp được áp dụng.
- Định dạng nhận diện được hiển thị cạnh các trường tin nhắn trong trình soạn thảo và bản xem trước.

## Hiển thị ký hiệu nguyên văn

Đặt dấu gạch chéo ngược trước ký hiệu:

```
message: '\&a is the code for green'
broadcast: '\<gold> is a MiniMessage tag'
```

Trong chuỗi YAML đặt trong dấu nháy kép, dấu gạch chéo ngược phải viết hai lần, ví dụ `"\\&a"`. Văn bản như `R&D` không rõ ràng vì `&D` là một mã Legacy hợp lệ; hãy viết `R\&D` để giữ nguyên văn.

## Nâng cấp từ useLegacyColours

`settings.useLegacyColours` đã lỗi thời. File cũ chứa khoá này vẫn tải được và in một cảnh báo khi khởi động, nhưng giá trị đó không còn thay đổi cách phân tích tin nhắn. File `config.yaml` mới không còn khoá này. Bạn có thể xoá khoá bất cứ lúc nào.
