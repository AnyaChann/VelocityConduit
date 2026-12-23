# Lệnh và Trigger

Hai thẻ **Lệnh** và **Trigger** có cùng bố cục: Explorer với các file của bạn nằm bên trái, trang của định nghĩa đang chọn nằm bên phải.

Trên điện thoại hoặc cửa sổ hẹp (tới 820 px), danh sách và trang định nghĩa là hai màn hình. Chạm vào một định nghĩa để mở; thanh ở trên cùng (**‹ Lệnh** hoặc **‹ Trigger**) hoặc nút Quay lại của trình duyệt đưa bạn về danh sách, đúng chỗ bạn đã cuộn tới. Mỗi thẻ giữ định nghĩa đang mở của riêng nó. Trên các màn hình này, nút chuyển, sao chép và xoá một hành động, một bước hoặc một lệnh con nằm trong menu **⋯** ở cuối hàng.

## Explorer

- Các định nghĩa được nhóm theo từng file YAML. Ô tìm kiếm (nhấn `/`) lọc theo tên, loại, tóm tắt hoặc file; có thể tìm một loại bằng tên hiện trên trang hoặc bằng mã của nó trong YAML.
- Các nút phía trên danh sách dùng để ẩn Explorer, thu gọn mọi file, xuất tất cả, nhập YAML và thêm một file YAML.
- Trên mỗi file, nút **+** thêm một lệnh hoặc trigger vào file đó. Menu **⋯** của file dùng để đổi tên, xuất hoặc xoá file, và mở các bản sao lưu của nó.
- Để đổi tên hoặc xoá **một định nghĩa**, hãy chọn nó rồi dùng menu **⋯** cạnh công tắc **Bật**. Cả hai việc đều nằm trong bản nháp, và chưa có gì được ghi cho đến khi bạn nhấn **Lưu**. Phần `command:` của một lệnh đổi theo tên mới; những nơi khác nhắc đến tên cũ (ví dụ danh sách `then` của một trigger) bạn cần tự sửa.
- Nhãn trên mỗi file cho biết file đó từ đâu mà có: **Weditor** (tạo trong trình chỉnh sửa này), **mặc định** (file đi kèm plugin) hoặc **viết tay** (viết bên ngoài trình chỉnh sửa). Cả ba loại đều được sửa theo cùng một cách. Khi đổi tên một file mặc định hoặc viết tay, bạn được hỏi xác nhận trước. Khi xoá, bạn còn phải chạy một lệnh dùng một lần trong console của proxy, và file mặc định đã xoá không được tạo lại.
- **Trên máy chủ Windows**, file tạo trong trình chỉnh sửa được ghi nhãn **viết tay**, và khi đổi tên hoặc xoá, bạn được hỏi giống như với file viết tay. Trình chỉnh sửa chỉ phân biệt được file của nó với file khác nhờ định danh của file trên ổ đĩa, mà Java không cung cấp thông tin này trên Windows, nên nó chọn cách an toàn. Ngoài ra không có gì khác: file vẫn hoạt động và sửa được như bình thường.

## Trang của một định nghĩa

| Thẻ | Nội dung |
|---|---|
| **Nó làm gì** | Các thiết lập và hành động. Đây là nơi bạn chỉnh sửa. |
| **Chạy thử** | [Chạy thử](#chay-thu) với một người chơi do bạn mô tả. |
| **Lần chạy gần đây** | Với trigger: [những gì vừa xảy ra với nó](#lan-chay-gan-day). |
| **Liên kết** | Các định nghĩa mà nó khởi động; với trigger thì có thêm các định nghĩa khởi động nó, kèm sơ đồ của cả chuỗi. Xem [Chuỗi Trigger](chains). |

Thay đổi vào bản nháp ngay khi bạn nhấn **Enter** hoặc rời khỏi ô. Khi đó thanh ở đầu trang có các nút **Lưu** (hoặc **Ctrl+S**), **Xem thay đổi** và **Bỏ**. Lệnh và trigger có bản nháp riêng, và mỗi bản nháp chứa một định nghĩa tại một thời điểm.

Công tắc **Bật** không chờ bạn lưu: nó có hiệu lực ngay. Công tắc bị từ chối khi có người đang có bản nháp chưa lưu cho cùng file.

## Một lệnh

- **Lệnh** gồm loại, dòng lệnh người chơi gõ, các bí danh, quyền và âm thanh, rồi tới các trường của loại đã chọn. Trường bắt buộc có dấu sao.
- **Hành động** có ở loại **Chuỗi hành động** (`sequence`): bạn có thể thêm, sửa, sao chép, sắp xếp lại hoặc xoá từng hành động; chúng chạy lần lượt từ trên xuống dưới. Với loại **Các bước console** (`console_command`), phần này liệt kê các bước, chạy theo thứ tự.
- **Lệnh con** chứa một cấp lệnh con, mỗi lệnh con có loại và các trường riêng. Lệnh thuộc loại nào cũng có thể có lệnh con.
- Trường mà loại đã chọn không dùng vẫn nằm trong file và được liệt kê trên trang. Nó được dùng lại khi bạn đổi loại về như cũ.

## Một trigger

1. **Khi nào chạy**: ở mục **Bắt đầu khi**, chọn một hoặc nhiều sự kiện, rồi chỉ thêm những giới hạn cần thiết: chi tiết của sự kiện, thời gian, giới hạn theo người chơi và **Chỉ khi**.
2. **Hành động**: những việc trigger làm, từ trên xuống dưới. Hai thẻ **Khi thất bại** và **Khi có lỗi** phía trên danh sách (`on_failure` và `on_error` trong YAML) chứa những việc cần làm khi một hành động không thành công hoặc gặp lỗi lúc chạy.
3. **Sau khi chạy**: các trigger được khởi động khi mọi hành động đã chạy xong.

### Chỉ khi

Các điều kiện của một trigger đọc như một câu, bắt đầu bằng *Chỉ chạy nếu*. **+ Điều kiện** thêm một điều kiện, **+ Nhóm lựa chọn thay thế** thêm một nhóm mà chỉ cần một điều đúng, còn **+ Nhóm phải đúng cả** thêm một nhóm mà mọi điều đều phải đúng. Có thể đặt nhóm trong nhóm.

Phía dưới, dòng **Có chạy cho** kiểm tra các điều kiện với một người chơi đang online. Không có gì được chạy; mỗi điều kiện cho thấy nó đúng hay không.

> Điều kiện quyết định trigger có được chạy hay không. Khi các điều kiện không thoả mãn thì không có gì chạy, kể cả danh sách **Khi thất bại**.

## Xem trước

**Xem trước**, nằm dưới các hành động, vẽ những gì người chơi nhận được: tin nhắn, tiêu đề, thanh hành động, thanh boss và âm thanh. Công tắc của nó chọn **Đã hiển thị** (gần giống trong game) hoặc **Nguyên văn** (đúng văn bản trong file). Bước có tác động lên máy chủ chỉ được mô tả: phần xem trước không bao giờ gửi tin nhắn, phát âm thanh hay chạy lệnh. Mỗi trường tin nhắn cũng cho biết định dạng mà máy chủ nhận diện được. Xem [Định dạng tin nhắn](text-formats).

## Kiểm tra tính hợp lệ

Các vấn đề máy chủ tìm thấy được liệt kê trong **Xem thay đổi** và đánh dấu ngay tại trường của chúng. Nhấn vào một vấn đề để tới đúng trường. Không thể lưu một bản nháp còn lỗi.

Định nghĩa có hành động console hoặc backend được lưu từ console. Khi đó nút **Lưu** đổi thành **Lấy mã console** và hiện một lệnh dùng một lần, `/velocityconduit weditor apply <code> confirm`, để chạy trong console của proxy hoặc trong chat.

## Chạy thử

Chạy thử cho biết điều gì sẽ xảy ra mà không làm gì thật: không có hành động nào được chạy, tin nhắn nào được gửi hay thay đổi nào được lưu. Đây là thẻ **Chạy thử** trên trang của mỗi lệnh hoặc trigger. Nếu bạn đang có thay đổi chưa lưu cho định nghĩa đó, Weditor chạy thử với các thay đổi ấy; nếu không, Weditor dùng nội dung đã lưu.

### Một trigger

1. Chọn một **sự kiện** của trigger, hoặc không chọn để chỉ xét điều kiện.
2. Nhập các thông tin giả định để mô phỏng: **người chơi**, **server** họ đang ở và **quyền của họ**. Quyền mặc định là **Không có quyền nào** (người chơi thường); chọn **Mọi quyền** (như admin) hoặc **Chỉ những quyền này…** để nhập danh sách.
3. Chỉ mở **Dữ kiện khác** khi trigger cần tới: phương thức đăng nhập, số người chơi online, lần đầu vào mạng. Sự kiện `first_join` luôn được tính là lần đầu vào mạng.
4. Nhấn **Chạy thử**.

Kết quả cho biết trigger **có chạy không**, rồi liệt kê từng bước kiểm tra (sự kiện, điều kiện) và những việc nó sẽ làm.

Nếu một trigger chỉ do trigger khác khởi động, thẻ này nêu tên các trigger đó. Hãy chạy thử một trong số chúng để thấy cả chuỗi.

### Một lệnh

1. Ở ô **Người chơi gõ**, nhập dòng lệnh, ví dụ `/warp lobby fast`. Dòng lệnh như viết trong lệnh được hiện ngay bên dưới (`/warp [target:word] [note:greedy_string?]`). Nhấn **Enter** hoặc **Chạy thử**.
2. **Ai gõ lệnh** và **Server họ đang ở** là về người gõ, không phải dòng lệnh: tên người chơi mà lệnh nhận làm đối số thì gõ trong dòng lệnh.
3. **Quyền của họ** mặc định là **Mọi quyền** để bạn xem lệnh làm gì; chọn **Không có quyền nào** hoặc **Chỉ những quyền này…** để xem ai được dùng lệnh.

Weditor phân tích dòng lệnh theo đúng cách proxy xử lý lệnh thật. Kết quả cho biết những đối số nào được nhận, lệnh đi tới lệnh con nào, người chơi có đủ quyền hay không và các giá trị đã nhập sẽ được dùng ra sao. Dòng lệnh không khớp sẽ được giải thích: còn thiếu gì, thừa gì, hoặc có những lệnh con nào.

### Đọc kết quả

Ở trên cùng, **Sẽ chạy**, **Sẽ không chạy** hoặc **Không xác định được với các giả định này** tóm tắt kết quả. Bên dưới, mỗi bước kiểm tra là một câu có dấu:

| Dấu | Ý nghĩa |
|---|---|
| ✓ | đúng với những gì bạn giả định |
| ✕ | không đúng |
| ? | còn thiếu một dữ kiện; dòng bên dưới nêu rõ còn cần giả định gì |

**Nó sẽ làm gì** liệt kê các hành động theo thứ tự; nếu một hành động khởi động trigger khác thì các hành động của trigger đó nằm ngay trong hàng ấy. Hành động có nhãn **không mô phỏng** là việc mà chạy thử không làm nên không biết kết quả: lệnh console, lệnh gửi tới server backend, hoặc việc chuyển người chơi sang server khác. Thời gian thực, kết quả ngẫu nhiên và giá trị biến cũng không giả định trước được. Thời gian chờ và giới hạn số lần chạy không được xét. Các placeholder khác ngoài đối số của lệnh chỉ được điền khi lệnh thực sự chạy.

### Trong chat hoặc console

`/velocityconduit editor dryrun` chạy thử bản nháp đang mở của bạn, với các dữ kiện gõ phía sau: `event <e>`, `player <name>`, `server <s>`, `permission <node>` (lặp lại để thêm; `permission all` là mọi quyền, `permission none` là không có quyền nào), `auth <method>`, `online <n>`, `firstjoin true|false`, và với một lệnh là `line /<lệnh> …`, đặt cuối cùng. Ví dụ:

```
/velocityconduit editor dryrun event join player Steve server lobby permission none
/velocityconduit editor dryrun player Steve permission all line /warp lobby fast
```

## Lần chạy gần đây

Thẻ **Lần chạy gần đây** của một trigger cho biết những gì vừa xảy ra với nó, mới nhất ở trên cùng. Mỗi dòng cho biết trigger **đã chạy**, bị **bỏ qua** (kèm lý do: điều kiện không đạt, nêu đúng như bạn đã viết; đang trong thời gian chờ (`cooldown`); `once` / `max_times` đã dùng hết; hoặc một lượt chuyển server không khớp `from` / `to`), bị **lỗi** (hành động nào lỗi và vì sao) hay chuỗi của nó bị **dừng**, cùng với người chơi và sự kiện liên quan. Cùng một kết quả lặp lại được gộp thành một dòng kèm số lần; di chuột lên thời gian để xem lần đầu và lần cuối. Khi chưa có lần chạy nào được ghi nhận, thẻ này cho biết trigger có đang được nạp hay không và nó đang chờ những sự kiện nào.

Nhấn vào tên một người chơi để xem các lần chạy **của họ** ở mọi trigger, mỗi dòng ghi rõ trigger nào; **Quay lại** để trở về trigger. Nếu có quyền chỉnh sửa, màn hình này còn cho phép xoá bộ đếm của người chơi đó cho trigger này (`once`, `max_times` và thời gian chờ (`cooldown`) được đặt lại cho người chơi đó, giống lệnh `/velocityconduit state reset`); trình chỉnh sửa hỏi lại trước, và bản thân trigger không thay đổi.

Dữ liệu được tải khi bạn mở thẻ này và khi bạn nhấn **Làm mới**. Plugin chỉ giữ các kết quả gần nhất của mọi trigger trong bộ nhớ, nên khởi động lại proxy sẽ xoá chúng. Trong chat hoặc console, lệnh `/velocityconduit history` cho xem cùng nội dung.

## Wiki cạnh trình chỉnh sửa

Nút hình quyển sách trên thanh trên cùng, hoặc phím **F1**, mở Wiki trong một cửa sổ nổi phía trên Weditor, để bạn đọc một trang ngay cạnh thứ đang chỉnh sửa. Mọi liên kết **Xem trong Wiki** trong trình chỉnh sửa cũng mở vào đó, đúng mục được nhắc tới.

- Kéo thanh tiêu đề để di chuyển cửa sổ (hoặc chọn nút di chuyển rồi dùng các phím mũi tên); kéo góc dưới bên phải để đổi kích thước.
- **Thu nhỏ** gập cửa sổ lại chỉ còn thanh tiêu đề; **Esc** hoặc nút đóng sẽ đóng nó. Cửa sổ giữ nguyên vị trí, kích thước và trang đang mở trong tab trình duyệt này, kể cả sau khi tải lại trang.
- **Mở trong thẻ Wiki** hiển thị cùng trang đó ở kích thước đầy đủ. Trên điện thoại, cửa sổ chiếm cả màn hình.

## Xuất và nhập

Định nghĩa, file hoặc toàn bộ cấu hình có thể chuyển giữa các máy chủ dưới dạng YAML: **Xuất** nằm trong menu **⋯** của mỗi định nghĩa và mỗi file, còn **Xuất tất cả thành một gói** và **Nhập YAML** nằm phía trên danh sách. Xem [Xuất và nhập YAML](import-export).

## Khôi phục nội dung chưa lưu

Nội dung bạn đã nhập nhưng chưa lưu được giữ lại trong tab trình duyệt này. Sau khi tải lại trang, khi tab gặp sự cố, hoặc sau khi đăng nhập lại, Weditor đề xuất lại nội dung đó với hai lựa chọn **Khôi phục** hoặc **Bỏ**; không có gì được tự động áp dụng. Nếu giá trị đã lưu của một trường thay đổi trong lúc đó, trường đó sẽ không bị ghi đè: nội dung của bạn được hiển thị để bạn tự sao chép. Đóng tab, đăng xuất, lưu hoặc bỏ bản nháp sẽ xoá nội dung này.
