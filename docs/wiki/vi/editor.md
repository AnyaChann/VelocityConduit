# Lệnh và Trigger

Thẻ **Commands** và **Triggers** dùng chung một bố cục: Explorer bên trái và định nghĩa đang chọn bên phải.

## Explorer

- Các định nghĩa được nhóm theo file YAML. Dùng ô tìm kiếm (nhấn `/`) để lọc theo tên, loại, tóm tắt hoặc file.
- Cạnh mỗi thư mục hoặc file, bạn có thể thêm định nghĩa, thêm file YAML, đổi tên hoặc xoá file, hay mở các bản sao lưu của nó.
- Nhãn trên mỗi dòng cho biết nguồn: **managed** (do trình soạn thảo tạo), **default** (file mặc định đi kèm) hoặc **manual** (file viết tay). Cả ba đều sửa được.

## Một lệnh

- Bộ chọn loại quyết định biểu mẫu hiển thị những trường nào. Trường bắt buộc có dấu sao.
- Lệnh `sequence` có danh sách **Actions**. Thêm, sửa, sao chép, sắp xếp lại hoặc xoá khối; các hành động chạy từ trên xuống dưới.
- Lệnh `console_command` giữ danh sách **Steps** có thứ tự và có thể nhóm một cấp **Subcommands**.

## Một trigger

1. **Khi nào trigger chạy** — chọn một hoặc nhiều sự kiện, rồi chỉ thêm những giới hạn cần thiết: máy chủ, thời gian, giới hạn theo người chơi và điều kiện.
2. **Trigger làm gì** — xây dựng danh sách hành động chính. Các thẻ `on_failure` và `on_error` chứa danh sách xử lý lỗi.
3. **Sau khi chạy** — khởi động trigger khác khi mọi hành động đã hoàn tất.

> Điều kiện là một cổng chặn. Khi điều kiện sai thì không có gì chạy, kể cả `on_failure`.

## Xem trước

Bản xem trước chỉ mang tính mô tả. Nó không bao giờ gửi tin nhắn, phát âm thanh hay chạy lệnh. Các thẻ được gắn nhãn **raw** (đúng văn bản đã cấu hình) hoặc **rendered** (hiển thị gần đúng), và các trường tin nhắn cho biết định dạng mà máy chủ nhận diện. Xem [Định dạng tin nhắn](text-formats).

## Kiểm tra hợp lệ

Các lỗi do máy chủ phát hiện được liệt kê trong phần Review và đánh dấu tại trường liên quan. Bản nháp có lỗi không thể áp dụng. Bản nháp chứa hành động console hoặc backend đặc quyền cần chạy lệnh dùng một lần `/velocityconduit weditor apply <code> confirm` trong console của proxy.

## Lần chạy gần đây

Trang của một trigger kết thúc bằng **Lần chạy gần đây**: những gì đã xảy ra với nó gần đây, mới nhất trước. Mỗi dòng cho biết nó **đã chạy**, bị **bỏ qua** (kèm lý do: điều kiện không đạt, đúng như bạn đã viết; thời gian chờ; `once` / `max_times` đã dùng hết; một lượt chuyển server mà `from` / `to` không yêu cầu), bị **lỗi** (action nào, và vì sao) hay chuỗi của nó bị **dừng**, cho người chơi nào và ở sự kiện nào. Cùng một quyết định lặp lại được gộp thành một dòng kèm số lần; di chuột lên thời gian để xem lần đầu và lần cuối. Khi chưa ghi nhận gì, mục này cho biết trigger có đang được nạp không và nó chờ những sự kiện nào.

Mục này được tải khi bạn mở nó và khi bạn bấm **Làm mới**. Plugin chỉ giữ các quyết định mới nhất về mọi trigger trong bộ nhớ, nên khởi động lại proxy sẽ xoá chúng. Từ chat hoặc console, `/velocityconduit history` cho xem cùng nội dung.

## Xuất và nhập

**Xuất** và **Nhập** (đầu Explorer) chuyển định nghĩa, file hoặc cả bộ giữa các máy chủ dưới dạng YAML. Xem [Xuất và nhập YAML](import-export).

## Nội dung được khôi phục

Nội dung bạn đã gõ nhưng chưa lưu được giữ trong tab trình duyệt này. Sau khi tải lại, tab bị lỗi hoặc đăng nhập lại, Weditor đưa nó trở lại với **Khôi phục** hoặc **Bỏ**; không có gì tự được áp dụng. Trường mà giá trị đã lưu thay đổi trong lúc đó sẽ không bị ghi đè: nội dung của bạn được hiện ra để bạn sao chép. Đóng tab, đăng xuất, áp dụng hoặc bỏ bản nháp sẽ xóa nó.
