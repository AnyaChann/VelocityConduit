# Ngôn ngữ và bản dịch

Dùng bộ chọn ngôn ngữ trên thanh trên cùng để đổi ngôn ngữ giao diện Weditor. Hiện có sẵn tiếng Anh và tiếng Việt.

## Cách chọn ngôn ngữ

1. Nếu trước đó bạn đã chọn một ngôn ngữ, ngôn ngữ đó được dùng lại.
2. Nếu chưa, Weditor dùng ngôn ngữ đầu tiên trong danh sách của trình duyệt mà nó hỗ trợ.
3. Nếu không có ngôn ngữ nào phù hợp, giao diện hiển thị bằng tiếng Anh.

Lựa chọn này chỉ là tuỳ chọn hiển thị được lưu trong trình duyệt bạn đang dùng, không bao giờ chứa phiên đăng nhập hay mã nào. Đổi ngôn ngữ không tải lại dữ liệu, không bỏ bản nháp và không thay đổi gì trên máy chủ.

## Những gì được dịch

- **Weditor:** thanh điều hướng, thẻ Cấu hình, Wiki này và các văn bản giao diện dùng chung.
- **Nhật ký máy chủ:** các thông báo khi khởi động, khi tải lại và trong lúc chạy dùng ngôn ngữ `language.default`. Những dòng được in ra trước khi `config.yaml` được đọc vẫn là tiếng Anh.
- **Trình chỉnh sửa trong chat và console:** phản hồi của `/velocityconduit` cùng các lệnh `editor`, `weditor`, `reload`, `state` và `debug`. Người chơi thấy ngôn ngữ của client Minecraft nếu ngôn ngữ đó có sẵn; console dùng `language.default` trong `config.yaml`. Đặt `language.follow-client: false` để mọi người đều thấy `language.default`.

Ngoài ra, những nội dung sau cũng được dịch: tên và phần giải thích của sự kiện, điều kiện, hành động và thiết lập trigger; thông báo kiểm tra tính hợp lệ và thông báo lỗi; mọi màn hình của Weditor; bản diff, bản xem trước luồng và chạy thử; các hướng dẫn từng bước; `%failure_reason%`; và nhật ký máy chủ (theo `language.default`). Câu nào chưa có bản dịch sẽ luôn hiển thị bằng tiếng Anh.

Không bao giờ được dịch: tin nhắn trong lệnh và trigger do bạn tự viết, khoá YAML, mã định danh của sự kiện và hành động, tên file, cú pháp lệnh và giá trị cấu hình.

## Thêm một ngôn ngữ

Không cần sửa mã nguồn và không cần build lại plugin.

1. Sao chép `plugins/velocityconduit/lang/en.yml` thành `plugins/velocityconduit/lang/<mã>.yml`, ví dụ `de.yml` hoặc `pt-br.yml`. Plugin luôn giữ sẵn một bản đầy đủ của mỗi ngôn ngữ đi kèm trong thư mục đó. Khi nâng cấp, plugin chỉ làm mới những file bạn chưa sửa; file đã sửa được giữ nguyên, và nội dung mới được đặt bên cạnh dưới tên `<mã>.yml.new` (không bao giờ được nạp) để bạn tự gộp. (Nội dung tương tự có trong kho mã của plugin tại `src/main/resources/lang/en.yml`.)
2. Đặt `meta.name` là tên của ngôn ngữ viết bằng chính ngôn ngữ đó, ví dụ `Deutsch`, rồi dịch các giá trị. Giữ nguyên các khoá và mọi `{placeholder}`. Câu nào bạn bỏ qua sẽ hiển thị bằng tiếng Anh.
3. Chạy `/velocityconduit reload`. Ngôn ngữ mới sẽ xuất hiện trong bộ chọn ở lần tải trang tiếp theo.
4. Không bắt buộc: dịch các trang Wiki và lưu thành `plugins/velocityconduit/lang/wiki/<mã>/<trang>.md`, ví dụ `wiki/de/overview.md`. Trang chưa được dịch sẽ hiển thị bằng tiếng Anh.

Nếu chỉ muốn đổi vài câu của một ngôn ngữ có sẵn, hãy tạo `en.yml` hoặc `vi.yml` trong cùng thư mục và chỉ ghi những khoá cần đổi. Đừng sao chép nguyên một file có sẵn dưới đúng tên của nó: file đó sẽ ghi đè văn bản của plugin và giữ lại câu chữ cũ sau khi nâng cấp.

Khi tải lại, plugin in cảnh báo nếu một file không đọc được, nếu một câu có `{placeholder}` khác với bản tiếng Anh (câu đó sẽ giữ nguyên tiếng Anh), hoặc nếu một khoá không tồn tại. Muốn đóng gói một ngôn ngữ cùng plugin, hãy thêm file vào `src/main/resources/lang/` và các trang Wiki vào `docs/wiki/<mã>/`; quá trình build sẽ tự tìm thấy chúng.
