# Ngôn ngữ và bản dịch

Sử dụng bộ chọn ngôn ngữ trên thanh công cụ phía trên để thay đổi ngôn ngữ hiển thị của Weditor. Hiện tại, plugin cung cấp sẵn tiếng Anh và tiếng Việt.

## Cách chọn ngôn ngữ

1. Nếu trước đó bạn đã chọn một ngôn ngữ, ngôn ngữ đó được dùng lại.
2. Nếu chưa, Weditor dùng ngôn ngữ đầu tiên trong danh sách của trình duyệt mà nó hỗ trợ.
3. Nếu không có ngôn ngữ nào phù hợp, giao diện hiển thị bằng tiếng Anh.

Ngôn ngữ bạn chọn chỉ là tùy chọn hiển thị và được lưu trong trình duyệt hiện tại. Thông tin này không chứa dữ liệu phiên đăng nhập hoặc mã xác thực. Đổi ngôn ngữ không tải lại dữ liệu, không bỏ bản nháp và không thay đổi gì trên máy chủ.

## Nội dung được dịch

- **Weditor:** thanh điều hướng, thẻ Cấu hình, Wiki này và các văn bản giao diện dùng chung.
- **Nhật ký máy chủ:** các thông báo khi khởi động, khi tải lại và trong lúc chạy dùng ngôn ngữ `language.default`. Những dòng được in ra trước khi `config.yaml` được đọc vẫn là tiếng Anh.
- **Trình chỉnh sửa trong chat và console:** phản hồi của `/velocityconduit` cùng các lệnh `editor`, `weditor`, `reload`, `state` và `debug`. Người chơi thấy ngôn ngữ của client Minecraft nếu ngôn ngữ đó có sẵn; console dùng `language.default` trong `config.yaml`. Đặt `language.follow-client: false` để mọi người đều thấy `language.default`.

Ngoài các mục trên, những nội dung sau cũng được dịch: tên và mô tả của sự kiện, điều kiện, hành động và thiết lập trigger; thông báo kiểm tra cấu hình và thông báo lỗi; nội dung trên các màn hình Weditor; bản so sánh thay đổi (diff), sơ đồ luồng và kết quả chạy thử; hướng dẫn từng bước; cùng các thông báo như `%failure_reason%`. Nếu chưa có bản dịch, nội dung sẽ tự động hiển thị bằng tiếng Anh.

## Nội dung không được dịch

Các nội dung sau được giữ nguyên như người quản trị đã cấu hình hoặc như plugin yêu cầu:

- Tin nhắn do bạn tự viết trong lệnh và trigger.
- Tên khóa YAML, mã định danh của sự kiện và hành động.
- Tên file, cú pháp lệnh và giá trị cấu hình.
- Placeholder và các đoạn mã được chèn vào nội dung.

## Bổ sung ngôn ngữ mới

Không cần sửa mã nguồn và không cần build lại plugin.

1. Sao chép `plugins/velocityconduit/lang/en.yml` thành `plugins/velocityconduit/lang/<mã>.yml`, ví dụ `de.yml` hoặc `pt-br.yml`. Plugin luôn giữ sẵn một bản đầy đủ của mỗi ngôn ngữ đi kèm trong thư mục đó. Khi nâng cấp, plugin chỉ làm mới những file bạn chưa sửa; file đã sửa được giữ nguyên, và nội dung mới được đặt bên cạnh dưới tên `<mã>.yml.new` (không bao giờ được nạp) để bạn tự gộp. (Nội dung tương tự có trong kho mã của plugin tại `src/main/resources/lang/en.yml`.)
2. Đặt `meta.name` là tên của ngôn ngữ viết bằng chính ngôn ngữ đó, ví dụ `Deutsch`, rồi dịch các giá trị. Giữ nguyên các khoá và mọi `{placeholder}`. Câu nào bạn bỏ qua sẽ hiển thị bằng tiếng Anh.
3. Chạy `/velocityconduit reload`. Ngôn ngữ mới sẽ xuất hiện trong bộ chọn ở lần tải trang tiếp theo.
4. Không bắt buộc: dịch các trang Wiki và lưu thành `plugins/velocityconduit/lang/wiki/<mã>/<trang>.md`, ví dụ `wiki/de/overview.md`. Trang chưa được dịch sẽ hiển thị bằng tiếng Anh.

Nếu bạn chỉ muốn tùy chỉnh một vài câu trong ngôn ngữ đã được tích hợp sẵn, hãy tạo file `en.yml` hoặc `vi.yml` trong cùng thư mục và chỉ khai báo những khóa cần thay đổi. Đừng sao chép nguyên một file có sẵn dưới đúng tên của nó: file đó sẽ ghi đè văn bản của plugin và giữ lại câu chữ cũ sau khi nâng cấp.

Khi chạy lệnh tải lại cấu hình, plugin sẽ cảnh báo nếu không đọc được file, nếu một thông điệp có danh sách `{placeholder}` khác với bản tiếng Anh (thông điệp đó sẽ dùng lại bản tiếng Anh), hoặc nếu file chứa khóa không tồn tại. Muốn đóng gói một ngôn ngữ cùng plugin, hãy thêm file vào `src/main/resources/lang/` và các trang Wiki vào `docs/wiki/<mã>/`; quá trình build sẽ tự tìm thấy chúng.
