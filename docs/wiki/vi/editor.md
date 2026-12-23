# Lệnh và Trigger

Hai thẻ **Lệnh** và **Trigger** có cùng bố cục: danh sách Explorer nằm bên trái, nội dung định nghĩa đang chọn nằm bên phải.

Trên điện thoại hoặc cửa sổ hẹp (tới 820 px), danh sách và định nghĩa là hai màn hình. Chạm vào một định nghĩa để mở; thanh ở trên cùng (**‹ Lệnh** hoặc **‹ Trigger**) hoặc nút Quay lại của trình duyệt đưa bạn về danh sách, đúng chỗ bạn đã cuộn tới. Mỗi thẻ giữ định nghĩa đang mở của riêng nó. Trên các màn hình này, nút chuyển, sao chép và xoá một hành động nằm trong menu **⋯** ở cuối hàng.

## Explorer

- Các định nghĩa được nhóm theo từng file YAML. Dùng ô tìm kiếm (nhấn `/`) để lọc theo tên, loại, tóm tắt hoặc file.
- Cạnh mỗi thư mục hoặc file, bạn có thể thêm định nghĩa, thêm file YAML, đổi tên hoặc xoá file, hoặc mở các bản sao lưu của file đó.
- Để đổi tên hoặc xoá **một định nghĩa**, hãy chọn mục đó rồi dùng **Đổi tên** hoặc **Xoá** trong menu **⋯** cạnh công tắc bật/tắt. Cả hai chỉ tạo bản nháp: thanh bản nháp cho thấy điều gì sẽ đổi, và chưa có gì được ghi cho đến khi bạn Xem lại và Lưu. Phần `command:` của một lệnh đổi theo tên mới; những nơi khác nhắc đến tên cũ (ví dụ danh sách `then` của một trigger) bạn cần tự sửa.
- Nhãn bên cạnh mỗi mục cho biết file chứa mục đó có nguồn gốc từ đâu: **editor** (do trình chỉnh sửa tạo), **default** (file mặc định đi kèm plugin) hoặc **manual** (file viết tay). Cả ba loại đều chỉnh sửa được. Khi đổi tên hoặc xoá một file default hay manual, bạn sẽ được hỏi xác nhận trước.
- **Trên máy chủ Windows**, file do trình chỉnh sửa tạo sẽ hiện là **manual**, và khi đổi tên hoặc xoá, bạn sẽ được hỏi xác nhận. Trình chỉnh sửa chỉ phân biệt được file của nó với file viết tay nhờ định danh của file trên ổ đĩa, mà Java không cung cấp thông tin này trên Windows, nên nó chọn cách an toàn. Ngoài ra không có gì khác: file vẫn hoạt động và chỉnh sửa được như bình thường.

## Một lệnh

- Bộ chọn loại quyết định biểu mẫu hiển thị những trường nào. Trường bắt buộc có dấu sao.
- Lệnh kiểu `sequence` có danh sách **Hành động**. Bạn có thể thêm, sửa, sao chép, sắp xếp lại hoặc xoá từng khối; các hành động chạy lần lượt từ trên xuống dưới.
- Lệnh `console_command` có danh sách **Các bước** chạy theo thứ tự, và có thể có thêm một cấp **Lệnh con**.

## Một trigger

1. **Thời điểm kích hoạt**: chọn một hoặc nhiều sự kiện. Sau đó, chỉ cấu hình những giới hạn cần thiết, chẳng hạn server áp dụng, thời gian, giới hạn theo người chơi và điều kiện.
2. **Làm gì**: xây dựng danh sách hành động chính. Các thẻ `on_failure` và `on_error` chứa danh sách hành động xử lý khi có lỗi.
3. **Sau khi hoàn tất**: kích hoạt thêm các trigger khác sau khi toàn bộ hành động của trigger hiện tại đã chạy xong.

> Điều kiện quyết định trigger có được phép chạy hay không. Nếu điều kiện không thoả mãn, trigger sẽ không thực hiện hành động nào, kể cả các hành động trong `on_failure`.

## Xem trước

Chức năng xem trước chỉ hiển thị kết quả dự kiến. Nó không gửi tin nhắn, phát âm thanh hoặc thực thi lệnh thật. Các thẻ được gắn nhãn **nguyên văn** (đúng văn bản đã cấu hình) hoặc **đã hiển thị** (mô phỏng cách hiển thị), và mỗi trường tin nhắn cho biết định dạng mà máy chủ nhận diện được. Xem [Định dạng tin nhắn](text-formats).

## Kiểm tra tính hợp lệ

Các lỗi do máy chủ phát hiện được liệt kê trong màn hình **Xem thay đổi** và được đánh dấu ngay tại trường liên quan. Không thể áp dụng một bản nháp còn lỗi. Bản nháp chứa hành động console hoặc backend đặc quyền cần được xác nhận bằng lệnh dùng một lần `/velocityconduit weditor apply <code> confirm` trong console của proxy.

## Chạy thử

**Chạy thử (Dry run)** mô phỏng kết quả dự kiến mà không thực thi thật. Không có hành động nào được chạy, tin nhắn nào được gửi hay thay đổi nào được lưu. Bạn có thể mở chức năng này ở cuối trang cấu hình của từng lệnh hoặc trigger. Nếu định nghĩa đang có bản nháp chưa lưu, Weditor sẽ dùng nội dung trong bản nháp để chạy thử. Nếu không, Weditor sẽ dùng nội dung đã lưu.

### Một trigger

1. Chọn một **sự kiện** của trigger, hoặc không chọn để chỉ xét điều kiện.
2. Nhập các thông tin giả định để mô phỏng: **người chơi**, **server** họ đang ở và **quyền của họ**. Quyền mặc định là **Không có quyền nào** (người chơi thường); chọn **Mọi quyền** (như admin) hoặc **Chỉ những quyền này…** để nhập danh sách.
3. Chỉ mở **Dữ kiện khác** khi trigger cần tới: phương thức đăng nhập, số người chơi online, lần đầu vào mạng. Sự kiện `first_join` luôn được tính là lần đầu vào mạng.
4. Nhấn **Chạy thử**.

Kết quả cho biết trigger **có chạy không**, rồi liệt kê từng bước kiểm tra (sự kiện, điều kiện) và các hành động sẽ chạy.

### Một lệnh

1. Ở ô **Người chơi gõ**, nhập dòng lệnh, ví dụ `/warp lobby fast`. Dòng lệnh như viết trong lệnh được hiện ngay bên dưới (`/warp [target:word] [note:greedy_string?]`). Nhấn **Enter** hoặc **Chạy thử**.
2. **Ai gõ lệnh** và **Server họ đang ở** là về người gõ, không phải dòng lệnh: tên người chơi mà lệnh nhận làm đối số thì gõ trong dòng lệnh.
3. **Quyền của người chơi** mặc định là **Mọi quyền** để bạn kiểm tra lệnh trong trường hợp người chơi có đầy đủ quyền; chọn **Không có quyền nào** hoặc **Chỉ những quyền này…** để xem ai được dùng lệnh.

Weditor phân tích dòng lệnh theo đúng cách proxy xử lý lệnh thật. Kết quả cho biết những đối số nào được nhận, lệnh đi tới lệnh con nào, người chơi có đủ quyền hay không và các giá trị đã nhập sẽ được dùng ra sao. Dòng lệnh không khớp sẽ được giải thích: còn thiếu gì, thừa gì, hoặc có những subcommand nào.

### Đọc kết quả

| Nhãn | Ý nghĩa |
|---|---|
| **đạt** / **không đạt** | bước kiểm tra đúng hoặc sai với những gì bạn giả định |
| **sẽ chạy** | hành động này sẽ chạy |
| **chưa rõ** | còn thiếu một dữ kiện; dòng bên dưới nêu rõ còn cần giả định gì |
| **không mô phỏng** | điều chạy thử không biết được |

Các thao tác sau không thể được mô phỏng: lệnh chạy bằng console, lệnh gửi tới server backend, chuyển người chơi sang server khác và những dữ liệu không thể giả định trước như thời gian thực, kết quả ngẫu nhiên hoặc giá trị biến. Ở trên cùng, **Sẽ chạy**, **Sẽ không chạy** hoặc **Không xác định được với các giả định này** tóm tắt lại. Các placeholder khác ngoài đối số của lệnh chỉ được điền khi lệnh thực sự chạy.

### Trong chat hoặc console

`/velocityconduit editor dryrun` chạy thử bản nháp đang mở của bạn, với các dữ kiện gõ phía sau: `event <e>`, `player <name>`, `server <s>`, `permission <node>` (lặp lại để thêm; `permission all` là mọi quyền, `permission none` là không có quyền nào), `auth <method>`, `online <n>`, `firstjoin true|false`, và với một lệnh là `line /<lệnh> …`, đặt cuối cùng. Ví dụ:

```
/velocityconduit editor dryrun event join player Steve server lobby permission none
/velocityconduit editor dryrun player Steve permission all line /warp lobby fast
```

## Lịch sử chạy gần đây

Trang của một trigger kết thúc bằng mục **Lần chạy gần đây**: những gì đã xảy ra với trigger đó gần đây, mới nhất ở trên cùng. Mỗi dòng cho biết trigger **đã chạy**, bị **bỏ qua** (kèm lý do: điều kiện không đạt, nêu đúng như bạn đã viết; đang trong thời gian hồi (`cooldown`); `once` / `max_times` đã dùng hết; hoặc một lượt chuyển server không khớp `from` / `to`), bị **lỗi** (hành động nào lỗi và vì sao) hay chuỗi của nó bị **dừng**, cùng với người chơi và sự kiện liên quan. Cùng một kết quả lặp lại được gộp thành một dòng kèm số lần; di chuột lên thời gian để xem lần đầu và lần cuối. Khi chưa có lần chạy nào được ghi nhận, mục này cho biết trigger có đang được nạp hay không và nó đang chờ những sự kiện nào.

Nhấn vào tên một người chơi để xem các lần chạy **của họ** ở mọi trigger, mỗi dòng ghi rõ trigger nào; **Quay lại** để trở về trigger. Nếu có quyền chỉnh sửa, màn hình này còn cho phép xoá bộ đếm của người chơi đó cho trigger này (`once`, `max_times` và thời gian hồi (`cooldown`) được đặt lại cho người chơi đó, giống lệnh `/velocityconduit state reset`); trình chỉnh sửa hỏi lại trước, và bản thân trigger không thay đổi.

Dữ liệu được tải khi bạn mở mục này. Bạn cũng có thể nhấn **Làm mới** để lấy kết quả mới nhất. Plugin chỉ giữ các kết quả gần nhất của mọi trigger trong bộ nhớ, nên khởi động lại proxy sẽ xoá chúng. Trong chat hoặc console, lệnh `/velocityconduit history` cho xem cùng nội dung.

## Wiki cạnh trình chỉnh sửa

Nút hình quyển sách trên thanh trên cùng, hoặc phím **F1**, mở Wiki trong một cửa sổ nổi phía trên Weditor, để bạn đọc một trang ngay cạnh thứ đang chỉnh sửa. Mọi liên kết **Xem trong Wiki** trong trình chỉnh sửa cũng mở vào đó, đúng mục được nhắc tới.

- Kéo thanh tiêu đề để di chuyển cửa sổ (hoặc chọn nút di chuyển rồi dùng các phím mũi tên); kéo góc dưới bên phải để đổi kích thước.
- **Thu nhỏ** gập cửa sổ lại chỉ còn thanh tiêu đề; **Esc** hoặc nút đóng sẽ đóng nó. Cửa sổ giữ nguyên vị trí, kích thước và trang đang mở trong tab trình duyệt này, kể cả sau khi tải lại trang.
- **Mở trong thẻ Wiki** hiển thị cùng trang đó ở kích thước đầy đủ. Trên điện thoại, cửa sổ chiếm cả màn hình.

## Xuất và nhập

Nút **Xuất** và **Nhập** (ở đầu Explorer) cho phép chuyển các định nghĩa, file hoặc toàn bộ cấu hình giữa các máy chủ dưới dạng YAML. Xem [Xuất và nhập YAML](import-export).

## Khôi phục nội dung chưa lưu

Nội dung bạn đã nhập nhưng chưa lưu được giữ lại trong tab trình duyệt này. Sau khi tải lại trang, khi tab gặp sự cố, hoặc sau khi đăng nhập lại, Weditor đề xuất lại nội dung đó với hai lựa chọn **Khôi phục** hoặc **Bỏ**; không có gì được tự động áp dụng. Nếu giá trị đã lưu của một trường thay đổi trong lúc đó, trường đó sẽ không bị ghi đè: nội dung của bạn được hiển thị để bạn tự sao chép. Đóng tab, đăng xuất, áp dụng hoặc bỏ bản nháp sẽ xoá nội dung này.
