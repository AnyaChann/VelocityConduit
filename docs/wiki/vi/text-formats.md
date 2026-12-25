# Định dạng tin nhắn: Legacy, Raw, MiniMessage

Trong Weditor, bạn chưa cần biết những điều này: [công cụ viết chữ](editor#cong-cu-viet-chu) viết thẻ thay bạn.

VelocityConduit tự xác định cách hiển thị cho từng mẫu tin nhắn. Bạn không cần và cũng không có một tuỳ chọn chung để ép toàn bộ tin nhắn dùng cùng một định dạng.

## Ba định dạng

| Định dạng | Được nhận diện khi | Ví dụ |
|---|---|---|
| **MiniMessage** | văn bản chứa một thẻ MiniMessage hợp lệ | `<gold>Welcome</gold>` |
| **Legacy** | không có thẻ MiniMessage nhưng có ít nhất một mã `&` hoặc `§` hợp lệ | `&aWelcome` |
| **Raw (nguyên văn)** | Không chứa cú pháp MiniMessage hoặc mã màu Legacy hợp lệ; nội dung được hiển thị nguyên văn | `Research & Development` |

Plugin chỉ nhận diện định dạng khi tìm thấy cú pháp hợp lệ, không dựa vào việc văn bản trông có vẻ giống một thẻ hay mã màu. Những đoạn như `<3` hay một `<từ>` không phải thẻ hợp lệ vẫn được coi là Raw, và dấu `&` không đi kèm một mã hợp lệ thì không được tính là định dạng.

## Quy tắc

- Việc nhận diện diễn ra trên mẫu **trước khi** điền placeholder. Tên người chơi và đối số lệnh được thay vào sau bước nhận diện định dạng, dưới dạng văn bản thuần. Vì vậy, người chơi không thể lợi dụng placeholder để chèn mã màu hoặc thẻ MiniMessage vào mẫu tin nhắn.
- Một mẫu không được trộn lẫn mã Legacy và thẻ MiniMessage. Bước kiểm tra sẽ báo lỗi này trước khi bản nháp được áp dụng.
- Placeholder nằm trong `<gradient>` hoặc `<rainbow>` vẫn được điền, và màu chuyển dần trên giá trị của nó.
- Dấu `&` trong địa chỉ của liên kết là một phần của địa chỉ: `<click:open_url:'https://example.com/?a=1&b=2'>`. Placeholder ở trong đó không được điền.
- Định dạng được nhận diện hiển thị cạnh các trường tin nhắn trong trình chỉnh sửa và trong bản xem trước.

## Hiển thị ký hiệu nguyên văn

Nếu muốn hiển thị một chuỗi như `&a` hoặc `<gold>` dưới dạng ký tự thông thường, hãy thêm dấu gạch chéo ngược (`\`) ngay trước ký hiệu đó:

```
message: '\&a is the code for green'
broadcast: '\<gold> is a MiniMessage tag'
```

Trong chuỗi YAML đặt giữa dấu nháy kép, dấu gạch chéo ngược phải viết hai lần, ví dụ `"\\&a"`. Một đoạn như `R&D` dễ gây nhầm lẫn vì `&D` là một mã Legacy hợp lệ; hãy viết `R\&D` để giữ nguyên văn.

## Nâng cấp từ useLegacyColours

`settings.useLegacyColours` đã lỗi thời và không còn tác dụng. File cũ có khoá này vẫn nạp được và plugin in một cảnh báo khi khởi động, nhưng giá trị của nó không còn ảnh hưởng tới cách phân tích tin nhắn. File `config.yaml` mới không còn khoá này, và bạn có thể xoá nó bất cứ lúc nào.
