# Ngôn ngữ và bản dịch

Dùng bộ chọn ngôn ngữ trên thanh trên cùng để đổi ngôn ngữ giao diện Weditor. Có sẵn tiếng Anh và tiếng Việt.

## Cách chọn ngôn ngữ

1. Ngôn ngữ bạn đã chọn trước đó được dùng lại.
2. Nếu chưa chọn, dùng ngôn ngữ được hỗ trợ đầu tiên của trình duyệt.
3. Nếu không có, giao diện dùng tiếng Anh.

Lựa chọn này chỉ là tuỳ chọn hiển thị lưu trong trình duyệt này. Nó không bao giờ chứa phiên đăng nhập hay mã nào. Đổi ngôn ngữ không tải lại dữ liệu, không bỏ bản nháp và không thay đổi máy chủ.

## Những gì được dịch

- **Weditor:** thanh điều hướng, thẻ Configs, Wiki này và các văn bản giao diện dùng chung.
- **Log máy chủ:** thông báo khi khởi động, nạp lại và khi chạy dùng `language.default`. Các dòng in ra trước khi đọc `config.yaml` vẫn bằng tiếng Anh.
- **Trình soạn trong chat và console:** phản hồi của `/velocityconduit` và các lệnh `editor`, `weditor`, `reload`, `state`, `debug`. Người chơi thấy ngôn ngữ của client Minecraft nếu có sẵn; console dùng `language.default` trong `config.yaml`. Đặt `language.follow-client: false` để mọi người đều thấy `language.default`.

Không bao giờ được dịch: tin nhắn lệnh và trigger do bạn viết, khoá YAML, định danh sự kiện và hành động, tên file, cú pháp lệnh và giá trị cấu hình. Tên và phần giải thích của sự kiện, điều kiện, hành động và thiết lập trigger cũng được dịch. Thông báo kiểm tra hợp lệ và thông báo lỗi, mọi màn của Weditor, diff, xem trước luồng, chạy thử, các hướng dẫn từng bước, `%failure_reason%` và log của máy chủ (theo `language.default`) cũng được dịch. Bản dịch còn thiếu luôn quay về tiếng Anh.

## Thêm một ngôn ngữ

Không cần sửa code và không cần build lại.

1. Sao chép `plugins/velocityconduit/lang/en.yml` thành `plugins/velocityconduit/lang/<mã>.yml`, ví dụ `de.yml` hoặc `pt-br.yml`. Plugin giữ sẵn một bản thật của mỗi ngôn ngữ có sẵn ở đó. Khi nâng cấp, chỉ file chưa bị sửa mới được làm mới; file đã sửa được giữ nguyên và bản mới được đặt cạnh dưới tên `<mã>.yml.new` (không bao giờ được nạp) để bạn tự gộp. (Cùng nội dung có trong kho mã của plugin tại `src/main/resources/lang/en.yml`.)
2. Đặt `meta.name` là tên ngôn ngữ bằng chính ngôn ngữ đó, ví dụ `Deutsch`, rồi dịch các giá trị. Giữ nguyên khoá và mọi `{placeholder}`. Câu nào bỏ trống sẽ hiển thị tiếng Anh.
3. Chạy `/velocityconduit reload`. Ngôn ngữ xuất hiện trong bộ chọn ở lần tải trang tiếp theo.
4. Tuỳ chọn: dịch các trang Wiki thành `plugins/velocityconduit/lang/wiki/<mã>/<trang>.md`, ví dụ `wiki/de/overview.md`. Trang chưa dịch sẽ hiển thị tiếng Anh.

Muốn đổi vài câu của ngôn ngữ có sẵn, tạo `en.yml` hoặc `vi.yml` trong cùng thư mục chỉ với các khoá đó. Đừng chép nguyên một file có sẵn dưới đúng tên của nó: file đó sẽ ghi đè văn bản của plugin và giữ chữ cũ sau khi nâng cấp.

Lệnh reload in cảnh báo khi một file không đọc được, khi một câu có `{placeholder}` khác tiếng Anh (câu đó giữ tiếng Anh) và khi một khoá không tồn tại. Muốn đóng gói ngôn ngữ cùng plugin, thêm file vào `src/main/resources/lang/` và các trang vào `docs/wiki/<mã>/`; bản build tự tìm thấy.
