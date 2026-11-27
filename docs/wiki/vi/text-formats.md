# Định dạng tin nhắn: Legacy, Raw, MiniMessage

VelocityConduit tự nhận diện định dạng của từng mẫu tin nhắn, nên không có công tắc chung nào cho việc này.

## Ba định dạng

| Định dạng | Được nhận diện khi | Ví dụ |
|---|---|---|
| **MiniMessage** | văn bản chứa một thẻ MiniMessage hợp lệ | `<gold>Welcome</gold>` |
| **Legacy** | không có thẻ MiniMessage nhưng có ít nhất một mã `&` hoặc `§` hợp lệ | `&aWelcome` |
| **Raw** | không có cả hai loại trên; văn bản hiển thị đúng như đã viết | `Research & Development` |

Việc nhận diện chỉ dựa trên cú pháp thật sự. Những đoạn như `<3` hay một `<từ>` không phải thẻ hợp lệ vẫn được coi là Raw, và dấu `&` không đi kèm một mã hợp lệ thì không được tính là định dạng.

## Quy tắc

- Việc nhận diện diễn ra trên mẫu **trước khi** điền placeholder. Tên người chơi và tham số lệnh được chèn vào dưới dạng văn bản thường, nên người chơi không thể chèn màu hay thẻ.
- Một mẫu không được trộn lẫn mã Legacy và thẻ MiniMessage. Bước kiểm tra sẽ báo lỗi này trước khi bản nháp được áp dụng.
- Định dạng được nhận diện hiển thị cạnh các trường tin nhắn trong trình chỉnh sửa và trong bản xem trước.

## Hiển thị ký hiệu nguyên văn

Đặt một dấu gạch chéo ngược trước ký hiệu:

```
message: '\&a is the code for green'
broadcast: '\<gold> is a MiniMessage tag'
```

Trong chuỗi YAML đặt giữa dấu nháy kép, dấu gạch chéo ngược phải viết hai lần, ví dụ `"\\&a"`. Một đoạn như `R&D` dễ gây nhầm lẫn vì `&D` là một mã Legacy hợp lệ; hãy viết `R\&D` để giữ nguyên văn.

## Nâng cấp từ useLegacyColours

`settings.useLegacyColours` đã ngừng được hỗ trợ. File cũ có khoá này vẫn nạp được và plugin in một cảnh báo khi khởi động, nhưng giá trị của nó không còn ảnh hưởng tới cách phân tích tin nhắn. File `config.yaml` mới không còn khoá này, và bạn có thể xoá nó bất cứ lúc nào.
