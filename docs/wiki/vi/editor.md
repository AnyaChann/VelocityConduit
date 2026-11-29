# Lệnh và Trigger

Hai thẻ **Lệnh** và **Trigger** có cùng bố cục: Explorer ở bên trái, định nghĩa đang chọn ở bên phải.

## Explorer

- Các định nghĩa được nhóm theo file YAML. Dùng ô tìm kiếm (nhấn `/`) để lọc theo tên, loại, tóm tắt hoặc file.
- Cạnh mỗi thư mục hoặc file, bạn có thể thêm định nghĩa, thêm file YAML, đổi tên hoặc xoá file, hoặc mở các bản sao lưu của file đó.
- Nhãn trên mỗi dòng cho biết nguồn gốc của file: **editor** (do trình chỉnh sửa tạo), **default** (file mặc định đi kèm plugin) hoặc **manual** (file viết tay). Cả ba loại đều chỉnh sửa được.

## Một lệnh

- Bộ chọn loại quyết định biểu mẫu hiển thị những trường nào. Trường bắt buộc có dấu sao.
- Lệnh `sequence` có danh sách **Hành động**. Bạn có thể thêm, sửa, sao chép, sắp xếp lại hoặc xoá từng khối; các hành động chạy lần lượt từ trên xuống dưới.
- Lệnh `console_command` có danh sách **Các bước** chạy theo thứ tự, và có thể có thêm một cấp **Lệnh con**.

## Một trigger

1. **Khi nào chạy**: chọn một hoặc nhiều sự kiện, rồi chỉ thêm những giới hạn thật sự cần: server, thời gian, giới hạn theo người chơi và điều kiện.
2. **Làm gì**: xây dựng danh sách hành động chính. Các thẻ `on_failure` và `on_error` chứa danh sách hành động xử lý khi có lỗi.
3. **Sau khi chạy**: khởi chạy một trigger khác sau khi mọi hành động đã hoàn tất.

> Điều kiện đóng vai trò như một cổng chặn. Khi điều kiện không đạt, không có gì được chạy, kể cả `on_failure`.

## Xem trước

Bản xem trước chỉ mang tính minh hoạ: nó không bao giờ gửi tin nhắn, phát âm thanh hay chạy lệnh. Các thẻ được gắn nhãn **nguyên văn** (đúng văn bản đã cấu hình) hoặc **đã hiển thị** (mô phỏng cách hiển thị), và mỗi trường tin nhắn cho biết định dạng mà máy chủ nhận diện được. Xem [Định dạng tin nhắn](text-formats).

## Kiểm tra tính hợp lệ

Các lỗi do máy chủ phát hiện được liệt kê trong màn hình **Xem thay đổi** và được đánh dấu ngay tại trường liên quan. Không thể áp dụng một bản nháp còn lỗi. Bản nháp chứa hành động console hoặc backend đặc quyền cần được xác nhận bằng lệnh dùng một lần `/velocityconduit weditor apply <code> confirm` trong console của proxy.

## Chạy thử

**Chạy thử** cho thấy điều gì sẽ xảy ra mà không có gì thực sự xảy ra: không có gì được chạy, gửi đi hay lưu lại. Mục này nằm cuối trang của một trigger hoặc một lệnh. Nếu bạn đang có thay đổi chưa lưu cho định nghĩa đó thì các thay đổi đó được dùng, nếu không thì dùng định nghĩa như đã lưu.

### Một trigger

1. Chọn một **sự kiện** của trigger, hoặc không chọn để chỉ xét điều kiện.
2. Điền những gì cần giả định: **người chơi**, **server** họ đang ở và **quyền của họ**. Quyền mặc định là **Không có quyền nào** (người chơi thường); chọn **Mọi quyền** (như admin) hoặc **Chỉ những quyền này…** để nhập danh sách.
3. Chỉ mở **Dữ kiện khác** khi trigger cần tới: phương thức đăng nhập, số người chơi online, lần đầu vào mạng. Sự kiện `first_join` luôn được tính là lần đầu vào mạng.
4. Nhấn **Chạy thử**.

Kết quả cho biết trigger **có chạy không**, rồi liệt kê từng bước kiểm tra (sự kiện, điều kiện) và các hành động sẽ chạy.

### Một lệnh

1. Ở ô **Người chơi gõ**, nhập dòng lệnh, ví dụ `/warp lobby fast`. Dòng lệnh như viết trong lệnh được hiện ngay bên dưới (`/warp [target:word] [note:greedy_string?]`). Nhấn **Enter** hoặc **Chạy thử**.
2. **Ai gõ lệnh** và **Server họ đang ở** là về người gõ, không phải dòng lệnh: tên người chơi mà lệnh nhận làm đối số thì gõ trong dòng lệnh.
3. **Quyền của họ** mặc định là **Mọi quyền**, để thấy lệnh làm gì; chọn **Không có quyền nào** hoặc **Chỉ những quyền này…** để xem ai được dùng lệnh.

Dòng lệnh được đọc đúng như proxy đọc, nên kết quả cho thấy lệnh nhận đối số nào, tới subcommand nào, người chơi có quyền hay không, và lệnh sẽ làm gì với các giá trị đã gõ được điền vào. Dòng lệnh không khớp sẽ được giải thích: còn thiếu gì, thừa gì, hoặc có những subcommand nào.

### Đọc kết quả

| Nhãn | Ý nghĩa |
|---|---|
| **đạt** / **không đạt** | bước kiểm tra đúng hoặc sai với những gì bạn giả định |
| **sẽ chạy** | hành động này sẽ chạy |
| **chưa rõ** | còn thiếu một dữ kiện; dòng bên dưới nêu rõ còn cần giả định gì |
| **không mô phỏng** | điều chạy thử không biết được |

Không mô phỏng là các lệnh console hoặc ở backend, việc chuyển sang server khác, và những dữ kiện chạy thử không giả định được: thời gian, lượt rút ngẫu nhiên, biến. Ở trên cùng, **Sẽ chạy**, **Sẽ không chạy** hoặc **Không xác định được với các giả định này** tóm tắt lại. Các placeholder khác ngoài đối số của lệnh chỉ được điền khi lệnh thực sự chạy.

### Trong chat hoặc console

`/velocityconduit editor dryrun` chạy thử bản nháp đang mở của bạn, với các dữ kiện gõ phía sau: `event <e>`, `player <name>`, `server <s>`, `permission <node>` (lặp lại để thêm; `permission all` là mọi quyền, `permission none` là không có quyền nào), `auth <method>`, `online <n>`, `firstjoin true|false`, và với một lệnh là `line /<lệnh> …`, đặt cuối cùng. Ví dụ:

```
/velocityconduit editor dryrun event join player Steve server lobby permission none
/velocityconduit editor dryrun player Steve permission all line /warp lobby fast
```

## Lần chạy gần đây

Trang của một trigger kết thúc bằng mục **Lần chạy gần đây**: những gì đã xảy ra với trigger đó gần đây, mới nhất ở trên cùng. Mỗi dòng cho biết trigger **đã chạy**, bị **bỏ qua** (kèm lý do: điều kiện không đạt, nêu đúng như bạn đã viết; đang trong thời gian chờ; `once` / `max_times` đã dùng hết; hoặc một lượt chuyển server không khớp `from` / `to`), bị **lỗi** (hành động nào lỗi và vì sao) hay chuỗi của nó bị **dừng**, cùng với người chơi và sự kiện liên quan. Cùng một kết quả lặp lại được gộp thành một dòng kèm số lần; di chuột lên thời gian để xem lần đầu và lần cuối. Khi chưa có lần chạy nào được ghi nhận, mục này cho biết trigger có đang được nạp hay không và nó đang chờ những sự kiện nào.

Nhấn vào tên một người chơi để xem các lần chạy **của họ** ở mọi trigger, mỗi dòng ghi rõ trigger nào; **Quay lại** để trở về trigger. Nếu có quyền chỉnh sửa, màn hình này còn cho phép xoá bộ đếm của người chơi đó cho trigger này (`once`, `max_times` và thời gian chờ được tính lại từ đầu cho họ, giống lệnh `/velocityconduit state reset`); trình chỉnh sửa hỏi lại trước, và bản thân trigger không thay đổi.

Mục này được tải khi bạn mở nó và khi bạn nhấn **Làm mới**. Plugin chỉ giữ các kết quả gần nhất của mọi trigger trong bộ nhớ, nên khởi động lại proxy sẽ xoá chúng. Trong chat hoặc console, lệnh `/velocityconduit history` cho xem cùng nội dung.

## Wiki cạnh trình chỉnh sửa

Nút hình quyển sách trên thanh trên cùng, hoặc phím **F1**, mở Wiki trong một cửa sổ nổi phía trên Weditor, để bạn đọc một trang ngay cạnh thứ đang chỉnh sửa. Mọi liên kết **Xem trong Wiki** trong trình chỉnh sửa cũng mở vào đó, đúng mục được nhắc tới.

- Kéo thanh tiêu đề để di chuyển cửa sổ (hoặc chọn nút di chuyển rồi dùng các phím mũi tên); kéo góc dưới bên phải để đổi kích thước.
- **Thu nhỏ** gập cửa sổ lại chỉ còn thanh tiêu đề; **Esc** hoặc nút đóng sẽ đóng nó. Cửa sổ giữ nguyên vị trí, kích thước và trang đang mở trong tab trình duyệt này, kể cả sau khi tải lại trang.
- **Mở trong thẻ Wiki** hiển thị cùng trang đó ở kích thước đầy đủ. Trên điện thoại, cửa sổ chiếm cả màn hình.

## Xuất và nhập

Nút **Xuất** và **Nhập** (ở đầu Explorer) chuyển định nghĩa, file hoặc toàn bộ cấu hình giữa các máy chủ dưới dạng YAML. Xem [Xuất và nhập YAML](import-export).

## Nội dung được khôi phục

Nội dung bạn đã nhập nhưng chưa lưu được giữ lại trong tab trình duyệt này. Sau khi tải lại trang, khi tab gặp sự cố, hoặc sau khi đăng nhập lại, Weditor đề xuất lại nội dung đó với hai lựa chọn **Khôi phục** hoặc **Bỏ**; không có gì được tự động áp dụng. Nếu giá trị đã lưu của một trường thay đổi trong lúc đó, trường đó sẽ không bị ghi đè: nội dung của bạn được hiển thị để bạn tự sao chép. Đóng tab, đăng xuất, áp dụng hoặc bỏ bản nháp sẽ xoá nội dung này.
