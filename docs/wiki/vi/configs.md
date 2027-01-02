# Thẻ Cấu hình

Thẻ **Cấu hình** trong Weditor cho phép bạn chỉnh sửa một số thiết lập được plugin hỗ trợ trong file `config.yaml`. Danh sách này được xác định sẵn; bạn không thể thêm tuỳ ý các khoá cấu hình tại đây. Thẻ Cấu hình chỉ có trong Weditor, không có trong trình chỉnh sửa qua chat hoặc console.

## Thiết lập được hỗ trợ

| Thiết lập | Đường dẫn YAML | Giá trị cho phép | Mặc định |
|---|---|---|---|
| Ngôn ngữ mặc định | `language.default` | một ngôn ngữ plugin có sẵn: `en`, `vi`, hoặc ngôn ngữ bạn đã thêm | `en` |
| Theo ngôn ngữ client của người chơi | `language.follow-client` | bật hoặc tắt | bật |
| Dọn trạng thái người chơi | `state.prune-after` | `off`, hoặc một khoảng thời gian tối thiểu `1d` | `off` |
| Đếm số lần chạy trong bao lâu | `state.keep-runs` | `off`, hoặc 1d–30d | 30d |
| Độ sâu chuỗi tối đa | `chain.max-depth` | 1–1000 | 100 |
| Số lần chạy tối đa mỗi chuỗi | `chain.max-runs` | 0–100000 (0 = không giới hạn) | 100 |
| Số lần thử lại của chuỗi | `chain.retries` | 0–100 | 3 |
| Độ trễ thử lại | `chain.retry-delay` | 100ms–1h | 1s |
| Số bản sao lưu mỗi file | `editor.backups.max-per-file` | 1–100 (không cho phép 0) | 20 |
| Màu đường sáng | `editor.look.colors.normal` | `auto`, một màu hoặc hai màu | `auto` |
| Màu cảnh báo | `editor.look.colors.warning` | `auto`, một màu hoặc hai màu | `auto` |
| Màu lúc sắp hết giờ | `editor.look.colors.critical` | `auto`, một màu hoặc hai màu | `auto` |
| Thời gian trang mọc ra | `editor.look.grow-time` | 0s–10s | 2.5s |
| Chuyển động | `editor.look.animations` | bật hoặc tắt | bật |
| Hiệu ứng trượt | `editor.look.sliding` | bật hoặc tắt | bật |
| Hình thật của game | `editor.look.game-pictures` | bật hoặc tắt | bật |

Bên trái là các phần của trang, mỗi phần ghi số thay đổi bạn đã sửa trong đó; ô tìm kiếm phía trên tìm thiết lập theo tên, theo đường dẫn YAML hoặc theo mô tả. Giá trị nào khác mặc định thì bên dưới có ghi giá trị mặc định và nút để đặt lại. Nếu một khoá chưa có trong file, plugin vẫn sử dụng giá trị mặc định. Weditor sẽ ghi rõ trường hợp này để bạn không nhầm rằng giá trị mặc định đã được lưu trong file.

Sau khi nâng cấp, mỗi lần khởi động plugin sẽ thêm vào `config.yaml` của bạn các thiết lập mà phiên bản mới mang lại, kèm chú thích, mà không thay đổi giá trị nào của bạn; file cũ được giữ lại trong thẻ Sao lưu. Nhờ vậy, một thiết lập ra đời sau cũng hiển thị ở đây và chỉnh sửa được như các thiết lập khác.

## Giao diện Weditor

- **Màu sắc.** Đường sáng chạy qua trang có một màu cho mỗi trạng thái của đồng hồ phiên: bình thường, cảnh báo trong hai phút cuối, và 30 giây cuối. Hãy chọn màu ở hai ô vuông (hai đầu của đường sáng) hoặc tự viết: `auto` là màu của Weditor, một màu như `#2fb5ea`, hoặc hai màu chuyển dần `#2fb5ea #3ddc84`. Đoạn đường sáng phía trên ô nhập cho thấy kết quả. Nếu một màu khó nhìn trên nền sáng hoặc nền tối, Weditor dùng tông đậm hơn hoặc nhạt hơn của chính màu đó.
- **Thời gian trang mọc ra.** Sau khi đăng nhập, trang mọc ra từ chữ VelocityConduit. Nút **Xem thử** cho trang bạn đang mở mọc ra đúng trong thời gian vừa viết. `0s` là hiện tất cả ngay. Dù đặt bao lâu, chỉ cần bấm chuột, gõ phím hoặc lăn chuột là cả trang hiện ra.
- **Chuyển động** tắt: không gì trong Weditor chuyển động. Phần mô phỏng trong game, như **Xem trong game**, vẫn chạy. Máy tính đã đặt giảm chuyển động thì luôn như vậy.
- **Hiệu ứng trượt** tắt: đường sáng, các vòng tròn, ô tìm kiếm và các phần đóng mở có mặt ngay ở chỗ của chúng.
- **Hình thật của game** bật: các món trong trình tạo menu hiện đúng như trong game. Plugin không chứa hình nào của game. Khi có người đăng nhập Weditor lần đầu, proxy tải bản game từ Mojang một lần, khoảng 40 MB, tạo hình từ đó, khoảng 1 MB, rồi xoá bản game; dưới công tắc bạn thấy đã tải tới đâu. Khi bật, bạn đồng ý với [điều khoản của Minecraft](https://www.minecraft.net/eula). Nếu không kết nối được tới Mojang, Weditor giữ hình vẽ riêng và nút **Thử lại** sẽ tải lần nữa. Tắt thì các hình bị xoá.

Các thiết lập này áp dụng cho mọi người mở Weditor trên proxy này. Trong `config.yaml`, màu phải nằm trong dấu ngoặc kép, `normal: "#2fb5ea"`: không có ngoặc thì YAML coi `#` là bắt đầu ghi chú.

## Cách lưu một thay đổi

1. Nhập giá trị mới. Thay đổi chỉ nằm trên trang cho tới khi bạn nhấn **Xem thay đổi**.
2. Màn hình xem lại liệt kê mọi đường dẫn đã thay đổi, kèm giá trị cũ và mới.
3. **Lưu** chỉ sửa đúng các giá trị đó. Các chú thích, thứ tự khoá và cả những khoá mà Weditor không nhận diện đều được giữ nguyên. Máy chủ tạo bản sao lưu trước, sau đó tải lại cấu hình; nếu việc tải lại bị từ chối, file trước đó sẽ được khôi phục.

Nếu `config.yaml` bị thay đổi trên đĩa sau khi bạn mở thẻ, bước xem lại sẽ bị từ chối. Hãy nhấn **Làm mới** rồi thực hiện lại thay đổi.

## Vì sao editor.web.* chỉ đọc

Nhóm **Kết nối và bảo mật** hiển thị mọi giá trị `editor.web.*` chỉ để tham khảo. Nếu thay đổi địa chỉ bind, cổng, URL công khai, thời hạn phiên hay danh sách proxy tin cậy từ trình duyệt, bạn có thể tự cắt đứt chính phiên đang thực hiện thay đổi, hoặc làm suy yếu bảo mật. Máy chủ từ chối những thay đổi này, kể cả khi yêu cầu không đến từ trang này.

Để thay đổi các giá trị này:

1. Sửa trực tiếp `config.yaml` trên máy chủ.
2. Chạy `/velocityconduit reload`. Nếu đổi địa chỉ bind hoặc cổng, máy chủ web đang chạy sẽ dừng.
3. Chạy `/velocityconduit weditor` để lấy liên kết đăng nhập mới.

## Cố ý không có ở đây

- Nhóm **Tích hợp** cho biết proxy và các plugin khác mà VelocityConduit có thể sử dụng, kèm trạng thái của chúng. Việc có dùng một tích hợp hay không được đặt trong `config.yaml`; xem [Tích hợp](integrations).
- `settings.useLegacyColours` đã lỗi thời và bị bỏ qua. Định dạng được nhận diện riêng cho từng tin nhắn; xem [Định dạng tin nhắn](text-formats).
- Lệnh và trigger được chỉnh sửa trong thẻ riêng của chúng, không bao giờ từ thẻ Cấu hình.
