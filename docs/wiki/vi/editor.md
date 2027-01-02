# Lệnh và Trigger

Hai thẻ **Lệnh** và **Trigger** có cùng bố cục: danh sách các file của bạn nằm bên trái, trang của định nghĩa đang chọn nằm bên phải.

Trên điện thoại hoặc cửa sổ hẹp (tới 820 px), danh sách và trang định nghĩa là hai màn hình. Chạm vào một định nghĩa để mở; thanh ở trên cùng (**‹ Lệnh** hoặc **‹ Trigger**) hoặc nút Quay lại của trình duyệt đưa bạn về danh sách, đúng chỗ bạn đã cuộn tới. Mỗi thẻ giữ định nghĩa đang mở của riêng nó. Trên các màn hình này, nút chuyển, sao chép và xoá một hành động, một bước hoặc một lệnh con nằm trong menu **⋮** ở cuối hàng.

## Danh sách

- Các định nghĩa được nhóm theo từng file YAML. Dòng chữ ở cuối danh sách cho biết có bao nhiêu lệnh hoặc trigger, còn khi tìm kiếm thì cho biết có bao nhiêu kết quả.
- Nút **Mẫu**, ở đầu hàng phía trên danh sách, tạo một lệnh hoặc trigger từ một [mẫu](#mau), hoặc từ đầu.
- **File mới**, **Nhập** và **Xuất** bên cạnh dùng để tạo file YAML, nhập YAML và xuất tất cả. Khi danh sách hẹp, chúng chỉ còn biểu tượng; trên màn hình rất nhỏ, chúng nằm trong một menu **⋮**.
- Nút kính lúp ngay sau đó, hoặc phím `/`, mở ô tìm kiếm. Ô này lọc theo tên, loại, tóm tắt hoặc file; có thể tìm một loại bằng tên hiện trên trang hoặc bằng mã của nó trong YAML. Phím **Esc** xoá những gì bạn đã gõ, sau đó đóng ô tìm kiếm.
- Nút hình phễu dùng để sắp xếp danh sách: **Theo file**, **Theo sự kiện** (với lệnh là **Theo loại**) hoặc **Theo từ đầu của tên**, và để chỉ hiện **những cái cần xem**, **những cái đang tắt** hoặc những cái **đang bật nhưng chưa chạy** gần đây. Trình duyệt nhớ cách sắp xếp bạn chọn.
- Khi có hơn 200 lệnh hoặc trigger, mọi file đều đóng lúc đầu và mỗi lúc chỉ mở một file.
- **Ctrl+K**, hoặc kính lúp ở đầu trang, đưa bạn tới bất kỳ lệnh, trigger, cấu hình, trang hay bài Wiki nào, dù đang ở đâu: gõ một phần của tên rồi nhấn **Enter**. Khi chưa gõ gì, ở đó là những thứ bạn vừa mở.
- Chấm vàng sau tên đánh dấu lệnh hoặc trigger đang có thay đổi chưa lưu.
- Nút ở cuối hàng dùng để thu gọn hoặc mở rộng mọi file.
- Nút nhỏ ở mép danh sách dùng để ẩn danh sách, **Ctrl+B** cũng vậy. Nhấn Ctrl+B lần nữa hoặc nhấp vào dải hẹp còn lại để danh sách hiện ra.
- Trên mỗi file, nút **+** thêm một lệnh hoặc trigger vào file đó. Menu **⋮** của file dùng để đổi tên, xuất hoặc xoá file, mở các bản sao lưu của nó và lưu cả file thành một mẫu.
- Để đổi tên hoặc xoá **một định nghĩa**, hãy chọn nó rồi dùng menu **⋮** cạnh công tắc **Bật**. Cả hai việc đều nằm trong bản nháp, và chưa có gì được ghi cho đến khi bạn nhấn **Lưu**. Phần `command:` của một lệnh đổi theo tên mới; những nơi khác nhắc đến tên cũ (ví dụ danh sách `then` của một trigger) bạn cần tự sửa.
- Nhãn trên mỗi file cho biết file đó từ đâu mà có: **Weditor** (tạo trong trình chỉnh sửa này), **mặc định** (file đi kèm plugin) hoặc **viết tay** (viết bên ngoài trình chỉnh sửa). Cả ba loại đều được sửa theo cùng một cách. Khi đổi tên một file mặc định hoặc viết tay, bạn được hỏi xác nhận trước. Khi xoá, bạn còn phải chạy một lệnh dùng một lần trong console của proxy, và file mặc định đã xoá không được tạo lại.
- **Trên máy chủ Windows**, file tạo trong trình chỉnh sửa được ghi nhãn **viết tay**, và khi đổi tên hoặc xoá, bạn được hỏi giống như với file viết tay. Trình chỉnh sửa chỉ phân biệt được file của nó với file khác nhờ định danh của file trên ổ đĩa, mà Java không cung cấp thông tin này trên Windows, nên nó chọn cách an toàn. Ngoài ra không có gì khác: file vẫn hoạt động và sửa được như bình thường.

## Mẫu

Mẫu là một lệnh, một trigger hoặc cả một nhóm đã dựng sẵn, chỉ hỏi bạn vài câu trước: server nào, bao lâu một lần, nội dung gì. Plugin có sẵn hơn hai mươi mẫu, và bạn có thể [lưu mẫu của riêng mình](#luu-thanh-mau).

### Thêm từ một mẫu

1. Chọn một mẫu. Trang **Bạn muốn làm gì?** có sáu mẫu thường được chọn đầu tiên: trang này nằm ở [Tổng quan](#tong-quan) của một server mới và, trên màn hình rộng, cạnh danh sách khi chưa mở mục nào. Nút **Mẫu** phía trên danh sách có tất cả các mẫu: bạn có thể tìm theo tên hoặc chọn một nhóm. **Lệnh trống** và **Trigger trống** thì bắt đầu từ đầu.
2. Đặt **tên** và trả lời các câu hỏi. Với một lệnh đơn lẻ, tên chính là những gì người chơi gõ; lệnh đưa tới một server thì lấy tên server bạn chọn, cho tới khi bạn gõ tên khác. Khi mẫu tạo ra nhiều định nghĩa, tên được đặt trước từng cái: `tour` cho ra `tour-start`, `tour-rules`, v.v.
3. Xem kết quả bên cạnh các câu hỏi: phần **Xem trước**, phần **YAML** và những file sẽ được ghi.
4. Nhấn **Lưu**. Một khung nhỏ cho biết điều gì sẽ xảy ra: ai gõ được lệnh, hoặc lần tới trigger chạy lúc nào. **Chỉnh thêm** mở mục bạn vừa tạo.

- Tên đã được dùng sẽ bị từ chối, không phân biệt chữ hoa chữ thường: tên của một định nghĩa, tên hoặc bí danh của một lệnh khác, hoặc tên một file. Nút **Dùng …** điền sẵn một tên còn trống.
- Những gì bạn thêm sẽ được bật. Hãy tắt **Bật ngay khi lưu xong** nếu muốn thêm ở trạng thái tắt.
- Nội dung được ghi vào một file mới mang tên bạn đã chọn, trong thư mục lệnh, thư mục trigger hoặc cả hai. Không file nào đang có bị thay đổi. Hoặc tất cả được ghi, hoặc không có gì.
- Sau đó, đây là định nghĩa bình thường. Bạn sửa tuỳ ý; nó không còn liên kết với mẫu.
- **Dùng console** đánh dấu một mẫu có hành động console hoặc backend. Mẫu này cần quyền đặc quyền, và nút **Lấy mã cho console** thay cho **Lưu**: hãy chạy lệnh dùng một lần hiện ra trong console của proxy hoặc trong chat.
- **Cần …** nêu plugin mà mẫu sử dụng. Khi proxy chưa có plugin đó, bạn vẫn thêm được; mẫu sẽ chạy khi plugin được cài.

### Lưu thành mẫu

Mọi lệnh và trigger đều có thể trở thành mẫu, dù nằm trong file nào và do ai viết. Chọn **Lưu thành mẫu** trong menu **⋮** của định nghĩa đang mở, hoặc trên hàng của nó trong danh sách. Trong menu **⋮** của một file, mục này lấy mọi thứ trong file đó.

1. **Tên mẫu**: phải khác các mẫu khác của bạn và các mẫu có sẵn. Chữ hoa, dấu và khoảng trắng không tạo ra khác biệt. Bạn có thể thay một mẫu của chính mình.
2. **Gồm những gì**: định nghĩa đó và các trigger mà nó khởi động. Hãy bỏ chọn những gì bạn không cần.
3. **Mỗi lần dùng sẽ hỏi gì**: các server, quyền, thời gian và nội dung tìm thấy. Đánh dấu những gì thay đổi giữa các lần dùng (tối đa 50) và viết câu hỏi cho từng mục. Phần còn lại giữ như hiện tại.
4. Nhấn **Lưu mẫu**. Lần sau khi nhấn nút **Mẫu**, bạn sẽ thấy nó trong **Mẫu của bạn**.

Mẫu không gồm bí danh của lệnh, vì hai lệnh không thể dùng chung một tên. Việc lưu mẫu không làm thay đổi định nghĩa ban đầu.

Menu **⋮** của một mẫu của bạn dùng để tải xuống hoặc xoá mẫu. Khi xoá hoặc thay một mẫu, bạn được hỏi trước và mẫu cũ được giữ một [bản sao lưu](backups#ban-sao-luu-cua-mau); những gì đã tạo từ mẫu vẫn còn. Để đưa mẫu cho người khác hoặc tự viết một mẫu, xem [File mẫu](import-export#file-mau).

### Mẫu trong chat

| Lệnh | Tác dụng |
|---|---|
| `/velocityconduit editor presets` | liệt kê các mẫu, mỗi mẫu kèm id |
| `editor presets use <id>` | hiện các câu hỏi với câu trả lời có sẵn, và kế hoạch |
| `editor presets use <id> name=news every=30m message="Vote for us!"` | như trên nhưng với câu trả lời của bạn; đặt câu trả lời có khoảng trắng trong ngoặc kép |
| `editor presets save <id> from command <tên>` | giữ một lệnh làm mẫu; dùng `from trigger <tên>` cho trigger |

`use` chưa ghi gì. Hãy hoàn tất bằng `editor import review` rồi lệnh `confirm` mà nó đưa ra. Thêm `enabled=no` để thêm ở trạng thái tắt. Mẫu lưu từ chat lấy kèm các trigger mà định nghĩa đó khởi động, và hỏi về các server và quyền tìm thấy; hãy dùng Weditor nếu muốn tự chọn.

## Trang của một định nghĩa

| Thẻ | Nội dung |
|---|---|
| **Nó làm gì** | Các thiết lập và hành động, dưới dạng biểu mẫu hoặc [YAML](#yaml). Đây là nơi bạn chỉnh sửa. |
| **Chạy thử** | [Chạy thử](#chay-thu) với một người chơi do bạn mô tả. |
| **Lần chạy gần đây** | Với trigger: [những gì vừa xảy ra với nó](#lan-chay-gan-day). |
| **Liên kết** | Các định nghĩa mà nó khởi động; với trigger thì có thêm các định nghĩa khởi động nó, kèm sơ đồ của cả chuỗi. Xem [Chuỗi Trigger](chains). |

Thay đổi vào bản nháp ngay khi bạn nhấn **Enter** hoặc rời khỏi ô, trong hành động cũng như trong thiết lập: không cần nhấn thêm gì. Khi đó thanh ở cuối trang có các nút **Lưu** (hoặc **Ctrl+S**), **Xem thay đổi** và **Bỏ**. Hai mũi tên trên thanh hoàn tác thay đổi cuối cùng và làm lại nó, từng bước một, bao nhiêu lần cũng được; **Ctrl+Z** và **Ctrl+Y** cũng vậy. Khi bạn đang gõ, hai phím này thuộc về ô đang gõ, như ở mọi nơi khác. Lệnh và trigger có bản nháp riêng, và mỗi bản nháp chứa một định nghĩa tại một thời điểm.

Danh sách dài hơn một tá mục, chẳng hạn người chơi, server hay sự kiện, có thể tìm được: mở ra rồi gõ một phần của tên. Chữ hoa và dấu không ảnh hưởng. Danh sách hiện 50 mục đầu và cho biết còn bao nhiêu mục nữa; phím mũi tên, **Enter** và **Esc** dùng như mọi danh sách khác.

Công tắc **Bật** không chờ bạn lưu: nó có hiệu lực ngay. Công tắc bị từ chối khi có người đang có bản nháp chưa lưu cho cùng file.

Một đường nối chạy từ đồng hồ của phiên tới những gì đang mở, rồi đi tiếp qua các phần và hành động theo đúng thứ tự chúng chạy. Khi định nghĩa đang tắt, ánh sáng của đường dừng ở công tắc.

### Tuỳ chọn khác

Trang chỉ hiện những phần mà định nghĩa đang dùng. Các phần không bắt buộc và còn trống nằm trong phần cuối cùng, **Tuỳ chọn khác**. Nhấn vào đó thì ô tìm kiếm trượt ra, như khi thêm hành động: mỗi phần kèm một dòng cho biết khi nào bạn cần tới nó. Chọn một phần để thêm nó vào trang.

- Phần đang có nội dung luôn được hiện.
- Phần bạn đã thêm nhưng để trống sẽ trở lại **Tuỳ chọn khác** trong lần mở định nghĩa sau.
- **Luôn hiện đủ mọi phần**, ở cuối phần đó, giữ mọi phần trên trang. Trình duyệt của bạn nhớ lựa chọn này.

### YAML

**Biểu mẫu** và **YAML**, ở đầu thẻ **Nó làm gì**, là hai cách xem cùng một định nghĩa. **YAML** hiện nó dưới dạng chữ cùng các ghi chú trong file, và có cả những thay đổi trong bản nháp trước khi bạn lưu. Nút **Sao chép** lấy toàn bộ.

Nút **Sửa** cho bạn gõ thẳng vào đó. **Đưa vào bản nháp** kiểm tra nội dung rồi thêm vào bản nháp của bạn, và biểu mẫu cũng cập nhật theo. Chưa có gì được lưu cho tới khi bạn lưu bản nháp, như với mọi thay đổi khác.

- Ghi chú và cách trình bày của bạn được giữ nguyên. Phần còn lại của file không bị đụng tới.
- Chỗ sai được chỉ ra kèm số dòng, và nội dung bạn gõ vẫn còn đó. Thường gặp nhất là đoạn chữ có dấu hai chấm, hoặc bắt đầu bằng ký tự như `%` hay `@`: hãy đặt đoạn chữ đó trong dấu nháy.
- Giữ dòng đầu (`commands:` hoặc `triggers:`) và tên nằm dưới nó. Muốn đổi tên, hãy dùng menu **⋮**.
- **Tab** và **Shift+Tab** đẩy dòng vào và ra. **Ctrl+Enter** đưa nội dung vào bản nháp. Muốn rời khỏi ô bằng bàn phím, nhấn **Escape** rồi **Tab**.
- Định nghĩa có dùng neo của YAML (`&tên`, `*tên`) không có nút **Sửa**: hãy sửa trong file rồi chạy `/vc reload`.

## Một lệnh

- **Lệnh** gồm loại, dòng lệnh người chơi gõ và các trường của loại đã chọn. Trường bắt buộc có dấu sao. Những gì gõ được sau tên lệnh nằm ngay bên dưới, mỗi đối số một hàng: tên, loại, và có thể bỏ trống hay không. Bí danh, quyền, thời gian chờ và mọi thứ khác một lệnh có thể đòi hỏi nằm trong [Tuỳ chọn khác](#tuy-chon-khac) cho tới khi bạn dùng tới; xem [Lệnh: đi sâu hơn](commands).
- **Thời gian chờ** (`cooldown`) buộc cùng một người chơi phải đợi giữa hai lần chạy, ví dụ `30s`, `10m` hoặc `2h`. Họ được báo còn phải đợi bao lâu. Mỗi lệnh con có thời gian chờ riêng, hoặc không có. Người chơi có quyền `velocityconduit.cooldown.bypass` không bao giờ phải đợi, và khởi động lại proxy sẽ xoá mọi lượt chờ.
- **Hành động** có ở loại **Chuỗi hành động** (`sequence`): bạn có thể thêm, sửa, sao chép, sắp xếp lại hoặc xoá từng hành động; chúng chạy lần lượt từ trên xuống dưới. **Thêm hành động** mở một ô tìm: gõ điều bạn muốn nó làm, ví dụ `âm thanh` hoặc `đếm ngược`. Với loại **Các bước console** (`console_command`), phần này liệt kê các bước, chạy theo thứ tự.
- **Đổi thành hành động**, cạnh loại lệnh, viết lại một dạng ngắn như thông báo hoặc lối tắt tới server thành danh sách hành động, để bạn thêm được âm thanh, khoảng nghỉ hoặc nhánh. Nó cho xem trước những dòng nào thay đổi.
- **Các cách gõ khác**, trong **Tuỳ chọn khác**, thêm một nhánh có đối số và hành động riêng.
- **Lệnh con** chứa các lệnh nằm dưới lệnh này, sâu tới tám cấp, mỗi lệnh con có loại, các trường và hành động riêng. Lệnh thuộc loại nào cũng có thể có lệnh con; khi chưa có lệnh con nào, phần này nằm trong **Tuỳ chọn khác**.
- Trường mà loại đã chọn không dùng vẫn nằm trong file và được liệt kê trên trang. Nó được dùng lại khi bạn đổi loại về như cũ.

## Một trigger

1. **Khi nào chạy**: ở mục **Bắt đầu khi**, chọn một hoặc nhiều sự kiện, rồi đặt chi tiết và thời gian cho những sự kiện có các mục đó. **Chỉ khi** và giới hạn theo người chơi nằm trong [Tuỳ chọn khác](#tuy-chon-khac) cho tới khi bạn dùng tới.
2. **Hành động**: những việc trigger làm, từ trên xuống dưới. **Khi thất bại** và **Khi có lỗi** trong **Tuỳ chọn khác** (`on_failure` và `on_error` trong YAML) thêm một nhánh ngay dưới các hành động, có danh sách riêng: những việc cần làm khi một hành động không thành công hoặc gặp lỗi lúc chạy.
3. **Sau khi chạy**: các trigger được khởi động khi mọi hành động đã chạy xong; phần này cũng nằm trong **Tuỳ chọn khác** cho tới khi bạn dùng tới.

### Chỉ khi

Sự kiện của trigger, điều kiện và loại lệnh đều được chọn giống như chọn hành động: một ô tìm mở ra ngay tại chỗ, đầu tiên là những thứ hay dùng, phần còn lại chia theo nhóm. Bạn gõ điều mình muốn, ví dụ `kick` hoặc `rank`, hoặc chọn trong một nhóm. Phím **Esc** đóng ô tìm.

Các điều kiện được vẽ như một mạch logic nằm ngay trên đường sáng của trang. Đường sáng đi vào mỗi điều kiện ở bên trái và đi ra ở bên phải. Từ đó, nó qua các cổng, quay về đèn, rồi đi tiếp xuống các hành động.

- **+ Điều kiện** thêm một điều kiện. Khi có từ hai điều kiện, các đường của chúng chập lại ở một cổng.
- Bấm vào cổng để chọn loại. **VÀ**: phải đúng tất cả. **HOẶC**: chỉ cần một. **XOR**: đúng một, không hơn.
- **+ hoặc** cạnh một điều kiện cho nó một cổng riêng, để một điều kiện khác có thể thay cho nó. Trong danh sách dùng cổng HOẶC, nút đó là **+ và**. Khi cổng như vậy chỉ còn một điều kiện thì cổng tự mất.
- **+ không** cạnh một điều kiện sẽ đảo điều kiện đó. Câu của nó đổi theo, ví dụ *không ở server*, và đường sáng đi vào qua một hình tam giác nhỏ có vòng tròn, ký hiệu của cổng NOT. Nút này ở cạnh một cổng thì đảo cả cụm, để trigger chạy khi cụm đó không đạt. **− không** ở cùng chỗ sẽ bỏ nó.

Câu cạnh đèn nói lại đúng như thế bằng chữ: *Chỉ chạy nếu người chơi đang ở server lobby và có quyền vip*.

Khi đang gấp lại, **Chỉ khi** ghi ngay cạnh tên những điều cần đúng.

Dưới câu đó, chọn một người chơi đang online rồi bấm **Có chạy không?**. Không có gì được chạy. Điều kiện nào đúng thì sáng lên; nếu câu trả lời là không thì đường sáng tắt từ chỗ đó trở đi. Khi chưa có ai online thì chưa thử được.

> Điều kiện quyết định trigger có được chạy hay không. Khi các điều kiện không thoả mãn thì không có gì chạy, kể cả danh sách **Khi thất bại**.

## Hành động nằm trong hành động

**Rẽ nhánh**, **Ngẫu nhiên**, **Lặp lại**, **Với từng người chơi** và **Chờ tới khi** chứa những hành động của riêng chúng. Chúng treo trên đường sáng như các nhánh, mỗi nhánh có dấu **+** riêng ở cuối. Những gì đứng sau các nhánh lại nằm trên đường chính.

- **Điều kiện hoặc trọng số** nằm ở đầu nhánh; bấm vào để đổi. Các nút bên cạnh dời, sao chép và gỡ nhánh, còn **Thêm nhánh** cho một nhánh mới.
- **Mũi tên** ở đầu nhánh gập nhánh lại. Khi gập, nó ghi trong đó có bao nhiêu hành động.
- Mở một hành động, và **Cho ai** cùng **Chỉ khi** nằm dưới các trường của nó. Biểu tượng phễu trên hàng cũng đặt **Chỉ khi**. Khi đã đặt, cả hai hiện ngay trên hàng.

Từng loại làm gì, kèm ví dụ: [Hành động: đi sâu hơn](actions).

## Công cụ viết chữ

Trên mỗi trường chứa nội dung người chơi sẽ thấy có một hàng công cụ. Bôi đen vài chữ, hoặc không bôi đen gì để áp dụng cho cả đoạn, rồi bấm:

- **Màu**: 16 màu của game, bốn kiểu chuyển từ màu này sang màu khác, hoặc màu của riêng bạn.
- **B**, *I*, U và S: đậm, nghiêng, gạch chân, gạch ngang. Trên điện thoại, chúng nằm trong **Kiểu**.
- **Liên kết**: mở một trang web, chạy một lệnh, điền lệnh vào ô chat, hoặc hiện chữ khi rê chuột. Bấm vào một liên kết để đổi hoặc gỡ nó.
- **Chèn**: những gì đoạn chữ có thể nói về lần chạy này, chẳng hạn tên người chơi hay server họ đang ở, liệt kê theo ý nghĩa và kèm ví dụ. Ô lệnh, ô giá trị cần lưu và mọi ô khác dùng được placeholder cũng có **Chèn**, ở cuối dòng của ô.

Các công cụ viết ra thẻ như `<gold>`, và bạn vẫn sửa bằng tay được. **Ctrl+Z** lấy lại thay đổi vừa rồi. Đoạn dùng mã `&` thì hiện nút **Đổi sang thẻ**: nút này viết lại các mã thành thẻ, còn hình thức của đoạn chữ giữ nguyên.

Placeholder nằm trong địa chỉ hoặc lệnh của liên kết không được điền, nên Weditor không nhận nó ở đó.

**Thêm chuyển động**, nằm dưới tiêu đề, thanh hành động hoặc thanh boss, mở đoạn chữ đó trong trình tạo [hoạt ảnh](animations).

**Menu**, **Hộp thoại** và **Bảng bên phải** được tạo trên một màn hình game riêng: xem [Menu, hộp thoại và bảng bên phải](menus#tạo-một-cái).

## Xem trước

**Xem trước**, nằm dưới các hành động, vẽ những gì người chơi nhận được: tin nhắn, tiêu đề, thanh hành động, thanh boss, hoạt ảnh và âm thanh. Công tắc của nó chọn **Đã hiển thị** (gần giống trong game) hoặc **Nguyên văn** (đúng văn bản trong file). Bước có tác động lên máy chủ chỉ được mô tả: phần xem trước không bao giờ gửi tin nhắn, phát âm thanh hay chạy lệnh. Mỗi trường tin nhắn cũng cho biết định dạng mà máy chủ nhận diện được. Xem [Định dạng tin nhắn](text-formats).

## Xem trong game

Nút **Xem trong game**, cạnh tên của lệnh hoặc trigger, phát tất cả những gì nhìn thấy được: trên một màn hình game ngay trong Weditor, và trong game cho riêng bạn. Đó là tin nhắn, tiêu đề, thanh hành động, thanh boss, [hoạt ảnh](animations), âm thanh và các khoảng chờ ở giữa, với tên của chính bạn trong các placeholder. Những thay đổi chưa lưu cũng được tính. Sau khi bạn bấm **Lưu**, Weditor cũng đưa ra nút này.

- **Màn hình** có kiểu chữ, vị trí và kích thước như cửa sổ mặc định của game, và không cần ai online. Bấm một bước bên cạnh để tới bước đó, hoặc kéo thanh thời gian bên dưới. Các nút ở đó bật tiếng, đổi cảnh phía sau chữ và lưu thành ảnh GIF.
- **Ngoài ra không có gì xảy ra.** Lệnh, việc chuyển server, biến và các trigger mà nó sẽ khởi động đều được bỏ qua và liệt kê ra. Không có gì bị tính: thời gian chờ, giới hạn hay lần chạy gần đây đều giữ nguyên.
- Nó vẫn phát khi định nghĩa đang tắt, hoặc khi các điều kiện không cho chạy. Muốn biết nó có chạy hay không, hãy dùng [Chạy thử](#chay-thu).
- Tin nhắn gửi cho mọi người chỉ hiện cho bạn.
- Trong nhiều nhánh, chỉ một nhánh được phát: nhánh đầu, hoặc nhánh hay ra nhất. Chọn nhánh khác ở bên cạnh màn hình. **Lặp lại** phát mười vòng đầu.
- Mỗi khoảng chờ được rút còn tối đa 5 giây; thanh boss hoặc tiêu đề ở lại lâu hơn sẽ biến mất sau 10 giây, còn hoạt ảnh dừng sau một phút. Thời gian thật được ghi bên cạnh.
- Giá trị chỉ có khi chạy thật, chẳng hạn nội dung ai đó gõ, được hiện dưới dạng `<message>`.
- **Dừng** kết thúc ngay trong game, **Phát lại** phát thêm một lần. Với lệnh có lệnh con, hãy chọn lệnh con muốn xem.

Muốn xem trong game, bạn phải đang ở trong mạng của mình. Nếu mở Weditor từ console, hãy bấm **Chọn người chơi**; người đó được báo rằng đây là bản xem trước. Xem trong game cần quyền chỉnh sửa.

Trong chat: `/velocityconduit editor play trigger welcome`, hoặc nút **[Xem trong game]** của định nghĩa. Lệnh con viết sau tên. Trong console thì tên người chơi viết trước: `/velocityconduit editor play command rules Steve building`.

## Kiểm tra tính hợp lệ

Các vấn đề máy chủ tìm thấy được liệt kê trong **Xem thay đổi** và đánh dấu ngay tại trường của chúng. Nhấn vào một vấn đề để tới đúng trường. Không thể lưu một bản nháp còn lỗi.

Định nghĩa có hành động console hoặc backend được lưu từ console. Khi đó nút **Lưu** đổi thành **Lấy mã console** và hiện một lệnh dùng một lần, `/velocityconduit weditor apply <code> confirm`, để chạy trong console của proxy hoặc trong chat.

Mã dùng được một lần, trong năm phút (`editor.web.apply-ttl`), và chỉ cho bản nháp đúng như lúc bạn lấy mã. Weditor cho biết kết quả của mã: đã lưu, chưa lưu và vì sao, hay đã hết hạn. Khi mã hết hạn, hoặc khi bạn sửa thêm, hãy lưu lại để lấy mã mới.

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
| ? | không biết được: còn thiếu một dữ kiện, hoặc chỉ lúc chạy thật mới biết |

**Giả sử điều này đúng / sai.** Giờ giấc, kết quả ngẫu nhiên, giá trị biến hay câu trả lời của một plugin khác không tính trước được ở đây. Những điều kiện như vậy sẽ hỏi bạn: chọn **đúng** hoặc **sai**, và lần chạy thử đi tiếp từ đó, để bạn thấy mỗi câu trả lời dẫn tới đâu. Nhấn lại chính chữ đó để bỏ câu trả lời. Điều kiện của một hành động hay một nhánh cũng dùng được cách này.

**Nó sẽ làm gì** liệt kê các hành động theo thứ tự; nếu một hành động khởi động trigger khác thì các hành động của trigger đó nằm ngay trong hàng ấy. Hành động có nhãn **không mô phỏng** là việc mà chạy thử không làm nên không biết kết quả: lệnh console, lệnh gửi tới server backend, hoặc việc chuyển người chơi sang server khác. Thời gian chờ và giới hạn số lần chạy không được xét. Các placeholder khác ngoài đối số của lệnh chỉ được điền khi lệnh thực sự chạy.

### Trong chat hoặc console

`/velocityconduit editor dryrun` chạy thử bản nháp đang mở của bạn, với các dữ kiện gõ phía sau: `event <e>`, `player <name>`, `server <s>`, `permission <node>` (lặp lại để thêm; `permission all` là mọi quyền, `permission none` là không có quyền nào), `auth <method>`, `online <n>`, `firstjoin true|false`, và với một lệnh là `line /<lệnh> …`, đặt cuối cùng. Ví dụ:

```
/velocityconduit editor dryrun event join player Steve server lobby permission none
/velocityconduit editor dryrun player Steve permission all line /warp lobby fast
```

## Lần chạy gần đây

Thẻ **Lần chạy gần đây** của một trigger cho biết những gì vừa xảy ra với nó, mới nhất ở trên cùng. Mỗi dòng cho biết trigger **đã chạy**, bị **bỏ qua** (kèm lý do: điều kiện không đạt, nêu đúng như bạn đã viết; đang trong thời gian chờ (`cooldown`); `once` / `max_times` đã dùng hết; hoặc một lượt chuyển server không khớp `from` / `to`), bị **lỗi** (hành động nào lỗi và vì sao) hay chuỗi của nó bị **dừng**, cùng với người chơi và sự kiện liên quan. Cùng một kết quả lặp lại được gộp thành một dòng kèm số lần; di chuột lên thời gian để xem lần đầu và lần cuối. Khi chưa có lần chạy nào được ghi nhận, thẻ này cho biết trigger có đang được nạp hay không và nó đang chờ những sự kiện nào.

Nhấn vào tên một người chơi để xem các lần chạy **của họ** ở mọi trigger, mỗi dòng ghi rõ trigger nào; **Quay lại** để trở về trigger. Nếu có quyền chỉnh sửa, màn hình này còn cho phép xoá bộ đếm của người chơi đó cho trigger này (`once`, `max_times` và thời gian chờ (`cooldown`) được đặt lại cho người chơi đó, giống lệnh `/velocityconduit state reset`); trình chỉnh sửa hỏi lại trước, và bản thân trigger không thay đổi.

Dữ liệu được tải khi bạn mở thẻ này và khi bạn nhấn **Làm mới**. Plugin giữ tối đa 20.000 dòng cho tất cả trigger. Khi đã đầy, trigger có nhiều dòng nhất bỏ dòng cũ của chính nó, nên một lời nhắc chạy cho mọi người không đẩy mất trigger bị lỗi sáng nay. Các dòng này chỉ nằm trong bộ nhớ: khởi động lại proxy sẽ xoá hết. Số lần một trigger đã chạy, bị bỏ qua hay bị lỗi thì được đếm lâu hơn, tới 30 ngày ([`state.keep-runs`](configs)), và thẻ này hiện chúng phía trên các dòng. Trong chat hoặc console, lệnh `/velocityconduit history` cho xem cùng nội dung.

## Tổng quan

**Tổng quan** là trang đầu tiên sau khi đăng nhập và là mục đầu tiên của menu. Trang này cho biết mọi thứ có ổn không và những gì đang chạy. Trên một server chưa có lệnh hay trigger nào của riêng mình, trang hỏi **Bạn muốn làm gì?** trước.

- **Những chỗ cần xử lý** nằm trên cùng. Mỗi mục nêu lý do, và nút **Mở** đưa bạn tới định nghĩa đó.
  - **Vấn đề:** file không đọc được; trigger có lần chạy bị lỗi; tên một server mà proxy này không có, kèm tên gần đúng nhất đang có; sự kiện hoặc điều kiện của một plugin chưa cài hoặc đang tắt; chuỗi có trigger kế tiếp đang tắt.
  - **Gợi ý** (đánh dấu hỏi): hai trigger cùng chào người chơi mới, và các cảnh báo khác của lần tải gần nhất.
- **Các con số:** người chơi đang online, số lệnh và trigger đang bật, và số lần trigger đã chạy. Nhấn vào mỗi số để tới phần tương ứng.
- **24 giờ, 7 ngày hoặc 30 ngày** ở đầu trang chọn khoảng thời gian trang này xem lại. Danh sách dài chỉ hiện vài mục đầu; **Xem cả** mở phần còn lại, có ô tìm và cách sắp xếp để chọn.
- **Người chơi theo server:** server đông nhất đứng đầu.
- **Sắp chạy:** những gì sẽ chạy theo giờ, và những gì lặp lại sau bao lâu. Giờ hiển thị theo múi giờ của bạn. Khi một lịch được viết theo múi giờ khác, đưa chuột vào để xem giờ gốc của nó.
- **Vừa chạy:** mỗi trigger kèm số lần chạy, số lần lỗi và lần chạy cuối. Nhấn tên để mở [lần chạy gần đây](#lan-chay-gan-day) của nó.
- **Mức tải trong giờ qua:** plugin đã làm việc bao lâu, và những lệnh, trigger nào tốn nhiều công nhất. **Lâu nhất** là lần nó bận lâu nhất một mạch. **Đang chờ** là số lần chạy đang ở một khoảng chờ. **Bị làm chậm** đánh dấu trigger tự gọi lại chính mình mà không nghỉ: hãy thêm một bước `delay` cho nó.

Khi trang đang mở, các con số tự cập nhật sau mỗi vài giây và mọi hàng giữ nguyên vị trí. Những chỗ cần xử lý được tìm khi mở trang, sau khi một thay đổi được tải, và khi bạn nhấn **Kiểm tra lại**. Trang này nói về những gì đang được tải, không xét bản nháp đang mở, và không thay đổi gì.

Một trigger bị lỗi ở lại trong danh sách cho đến khi được sửa, hoặc đã chạy tốt suốt một ngày. Các số đếm được giữ lại khi proxy khởi động lại; giữ trong bao lâu là do `state.keep-runs` trong [Cấu hình](configs).

Trong chat hoặc console, `/velocityconduit check` liệt kê những chỗ cần xử lý, còn `/velocityconduit load` cho xem mức tải.

## Sửa trong chat

`/velocityconduit editor` (viết tắt `/vc editor`) mở trình chỉnh sửa ngay trong khung chat của game. Hãy mở khung chat (phím **T**) để thấy trọn một trang, rồi bấm vào thứ muốn sửa. Nó dùng chung bản nháp và quyền với Weditor, và chưa ghi gì cho tới khi bạn bấm **[Lưu]**.

- Những gì đã đặt nằm ở trên, viết bằng lời. Những gì chưa đặt gom vào một hàng ở cuối: bấm vào tên để thêm.
- Bấm vào một giá trị để sửa, bấm **✕** để bỏ. Rê chuột lên bất kỳ chỗ nào để biết nó dùng làm gì.
- Sửa xong, bạn vẫn ở đúng trang đó, dòng vừa sửa có chấm vàng. **[Hoàn tác]** lùi lại một bước. **[Lưu]** cho xem mọi thay đổi trước khi ghi.
- **[Xem thử]** chạy cho riêng bạn xem. **[Weditor]** mở trình duyệt ở đúng chỗ bạn đang xem.
- **Trợ giúp** ở trang đầu liệt kê mọi lệnh của trình chỉnh sửa theo việc cần làm. Console không có nút, nên ở đó bạn gõ chính các lệnh ấy.

### Cửa sổ của game

Từ Minecraft 1.21.6, chữ được viết trong một cửa sổ của game: dài bao nhiêu cũng được, xuống dòng được, và xem trước được. Thời gian chờ, một điều kiện hay một món đồ có mọi giá trị trong cùng một cửa sổ. Nếu có gì không lưu được, cửa sổ nói rõ lý do và giữ nguyên những gì bạn đã gõ. Game cũ hơn dùng ô chat như trước. Nếu thích ô chat hơn, gõ `/velocityconduit editor windows off` để tắt cửa sổ cho riêng bạn.

### Sửa menu ngay trên rương

Ở trang của hành động `menu`, nút **[Sửa trên rương]** mở menu đúng như người chơi sẽ thấy, ở mọi phiên bản game:

- Bấm chuột phải vào một món để cầm lên, rồi bấm vào ô khác để đặt xuống. Đặt lên một món khác thì hai món đổi chỗ.
- Bấm chuột trái vào một món để sửa tên, các dòng chữ, ô, số lượng và việc xảy ra khi bấm vào nó.
- Bấm vào ô trống để chọn trong mọi vật phẩm mà game của bạn có. Các món ở nửa dưới để lấy ngay.
- Hàng dưới cùng là các công cụ: Xong, Hoàn tác, tiêu đề, thêm hoặc bớt một hàng, viền, tìm vật phẩm, xem thử menu, và chỗ vứt món không cần.

Đồ của chính bạn không bị đụng tới: trình chỉnh sửa chỉ che lên trên, đóng lại là đồ hiện ra như cũ.

## Wiki cạnh trình chỉnh sửa

Nút hình quyển sách trên thanh trên cùng, hoặc phím **F1**, mở Wiki trong một cửa sổ nổi phía trên Weditor, để bạn đọc một trang ngay cạnh thứ đang chỉnh sửa. Mọi liên kết **Xem trong Wiki** trong trình chỉnh sửa cũng mở vào đó, đúng mục được nhắc tới.

- Kéo thanh tiêu đề để di chuyển cửa sổ (hoặc chọn nút di chuyển rồi dùng các phím mũi tên); kéo góc dưới bên phải để đổi kích thước.
- **Thu nhỏ** gập cửa sổ lại chỉ còn thanh tiêu đề; **Esc** hoặc nút đóng sẽ đóng nó. Cửa sổ giữ nguyên vị trí, kích thước và trang đang mở trong tab trình duyệt này, kể cả sau khi tải lại trang.
- **Mở trong thẻ Wiki** hiển thị cùng trang đó ở kích thước đầy đủ. Trên điện thoại, cửa sổ chiếm cả màn hình.

**Trong trang này** liệt kê các mục của trang và đánh dấu phần đang hiện trên màn hình. Khi đủ chỗ, nó nằm cạnh bài viết. Trong cửa sổ này và trên điện thoại, nó là một dòng ở đầu bài ghi mục bạn đang đọc: bấm vào để xem tất cả.

## Xuất và nhập

Định nghĩa, file hoặc toàn bộ cấu hình có thể chuyển giữa các máy chủ dưới dạng YAML: **Xuất** nằm trong menu của mỗi định nghĩa (**⋮**) và mỗi file (**⋮**). Phía trên danh sách, nút **Xuất** lấy tất cả thành một gói, còn nút **Nhập** đưa YAML vào. Xem [Xuất và nhập YAML](import-export).

## Khôi phục nội dung chưa lưu

Nội dung bạn đã nhập nhưng chưa lưu được giữ lại trong tab trình duyệt này. Sau khi tải lại trang, khi tab gặp sự cố, hoặc sau khi đăng nhập lại, Weditor đề xuất lại nội dung đó với hai lựa chọn **Khôi phục** hoặc **Bỏ**; không có gì được tự động áp dụng. Nếu giá trị đã lưu của một trường thay đổi trong lúc đó, trường đó sẽ không bị ghi đè: nội dung của bạn được hiển thị để bạn tự sao chép. Đóng tab, đăng xuất, lưu hoặc bỏ bản nháp sẽ xoá nội dung này.
