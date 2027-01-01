# Những bước đầu tiên

VelocityConduit giúp mọi thứ tự diễn ra trên cả mạng của bạn: lời chào, cảnh báo khởi động lại, tin nhắn khi có người bình chọn hoặc lên hạng, và các lệnh của riêng bạn. Bạn thiết lập mà không cần viết plugin, và khi một thứ không chạy, [Lần chạy gần đây](editor#lan-chay-gan-day) cho biết lý do.

Weditor là công cụ chỉnh sửa cấu hình VelocityConduit chạy trên trình duyệt và được tích hợp sẵn trong plugin. Quản trị viên có thể dùng Weditor để xem, xem trước và chỉnh sửa các cấu hình **Lệnh**, **Trigger** cùng một số tuỳ chọn trong `config.yaml`.

Trong Wiki, **Trigger** là một quy tắc tự động: khi sự kiện tương ứng xảy ra và các điều kiện được đáp ứng, trigger sẽ chạy những hành động bạn đã cấu hình. **Placeholder** là biến thay thế, dùng để chèn thông tin như tên người chơi hoặc tên server vào tin nhắn.

Các trang Wiki được đóng gói bên trong plugin, vì vậy bạn vẫn có thể đọc tài liệu ngay cả khi máy chủ không có kết nối Internet.

## 1. Đăng nhập

1. Trong console của proxy hoặc trong chat, chạy `/velocityconduit weditor` (hoặc gọn hơn: `/vc weditor`). Mặc định, Weditor được mở qua relay nên không cần mở cổng; nếu muốn dùng một cổng trên chính máy này, hãy chạy `/vc weditor mode local`.
2. Mở liên kết đăng nhập mà lệnh vừa hiển thị. Mỗi liên kết chỉ sử dụng được một lần và sẽ tự hết hạn sau một khoảng thời gian ngắn. Trang đầu tiên là [Tổng quan](editor#tong-quan): chỗ nào cần xử lý, có bao nhiêu người online và trigger nào vừa chạy. Trên một server mới, trang này hỏi bạn muốn làm gì.
3. Phiên đăng nhập trên trình duyệt có giới hạn thời gian. Đồng hồ trên thanh trên cùng cho biết phiên còn bao lâu; bấm vào đó để gia hạn thêm 15 phút.

Khi phiên hết hạn, hãy chạy lại lệnh để lấy liên kết mới rồi dán liên kết đó vào ô đăng nhập trên trang. Bạn có thể tiếp tục công việc đang làm mà không cần mở lại từ đầu.

Nếu không mở được trang hoặc liên tục bị từ chối, hãy chạy `/velocityconduit weditor check`. Trang [Kết nối](connecting) giải thích về việc hết phiên, kết nối lại, lỗi khi khởi động và lệnh kiểm tra này.

> Phiên của bạn có thể chỉ có quyền xem. Để chỉnh sửa, bạn cần quyền `velocityconduit.editor.edit`; để duyệt, chỉ cần quyền xem.

## 2. Sửa, xem lại và áp dụng

Với hầu hết thao tác chỉnh sửa, thay đổi chỉ có hiệu lực sau khi bạn hoàn tất quy trình gồm các bước sau:

1. **Sửa**: thay đổi một trường, một hành động hoặc một thiết lập. Thay đổi được giữ trong một bản nháp riêng; chưa có gì được chạy và chưa có file nào bị ghi.
2. **Lưu**: nhấn **Lưu** trên thanh bản nháp, hoặc `Ctrl+S` (`⌘S` trên Mac). Máy chủ sẽ kiểm tra bản nháp, tạo bản sao lưu rồi mới ghi nội dung vào file. Sau đó, plugin tải lại cấu hình. Nếu bước tải lại thất bại, file sẽ được khôi phục về trạng thái trước khi lưu. Thanh bản nháp cho biết có bao nhiêu thay đổi đang chờ, và nút duy nhất của nó nói rõ việc sẽ làm: **Lưu**; **Lấy mã console** khi định nghĩa có hành động console hoặc backend nên phải được xác nhận trong console; hoặc nút **Lưu** bị tắt, cạnh đó là **Sửa N lỗi trước**, bấm vào sẽ mở danh sách lỗi. Nếu bản nháp có lỗi, Weditor sẽ không cho lưu. Cảnh báo không chặn việc lưu; thông báo sau khi lưu sẽ nêu rõ chúng.
3. **Xem lại** (tuỳ chọn): **Xem thay đổi** hiển thị kết quả kiểm tra tính hợp lệ, danh sách thay đổi và bản diff chính xác. Nút **Lưu** trên thanh bên dưới lưu đúng những gì bạn đang thấy.

Lệnh và trigger có bản nháp riêng, mở song song: thay đổi một trigger không đụng tới bản nháp của lệnh. Thanh bản nháp cho thấy bản nháp của thẻ bạn đang xem, còn thẻ kia có một chấm khi bản nháp của nó có thay đổi chưa lưu. Nếu bạn sửa một lệnh khác trong khi bản nháp lệnh chưa được lưu (hoặc một trigger khác khi bản nháp trigger chưa được lưu), Weditor sẽ hỏi: **Lưu rồi tiếp tục**, **Bỏ rồi tiếp tục** hoặc **Ở lại**.

Có hai loại thao tác được áp dụng ngay, không cần qua quy trình bản nháp thông thường: bật/tắt công tắc **Bật** của một định nghĩa; hoặc tạo, đổi tên hay xoá file YAML. Cả hai vẫn được sao lưu và tải lại trên máy chủ. Riêng định nghĩa có hành động console hoặc backend (`console_command`, `kick`, `transfer`…) thì không bật hay tắt ngay: Weditor hiển thị một lệnh dùng một lần để bạn xác nhận trong console, giống như khi lưu bản nháp có các hành động đó.

## Bản cài mới có sẵn gì

Một số ví dụ cho thấy VelocityConduit làm được gì, nằm trong `commands/default.yaml` và `triggers/default.yaml`. Hãy mở ví dụ trong Weditor để thay bằng chữ của bạn, hoặc xoá những cái bạn không cần.

Các lệnh để thử trong game. Chỉ người gõ lệnh nhìn thấy:

| Lệnh | Cho thấy điều gì |
|---|---|
| `/showcase` | [Hoạt ảnh](animations) ở mọi vị trí cùng lúc: chữ lớn, một thanh đếm ngược, một đoàn tàu phía trên thanh vật phẩm, rồi vài dòng trong chat |
| `/train` | Đếm ngược, rồi một đoàn tàu có tên người chơi trên toa |
| `/liftoff` | Số lớn đếm ngược, bên dưới là các hình tự vẽ từng khung |
| `/fortune` | Một số ngẫu nhiên hiện dần ra từ các ký tự lạ, và thời gian chờ giữa hai lần dùng |
| `/chest` | Một chiếc rương mở ra sau năm nhịp, bên trong là một trong ba phần thưởng rút ngẫu nhiên |
| `/menu` | Một [rương](menus) có các món để bấm: đầu của chính bạn, số người trực tuyến, một chiếc chuông kêu được |
| `/handbook` | Một [cuốn sách](menus#sach) hai trang |
| `/feedback` | Một [hộp thoại](menus#hop-thoai) có các ô để điền, từ Minecraft 1.21.6 trở lên |
| `/panel` | Một [bảng bên phải](menus#bang-ben-phai) luôn cập nhật, và `/panel off` |
| `/network` | Một bảng chọn trong chat, có lệnh con và ping đo trực tiếp |
| `/note` | Ghi chú của riêng bạn: một lệnh có nhiều cách gõ, và `/note clear` hỏi lại trước khi xoá |
| `/online` | Ai đang trực tuyến, theo từng trang |

Hai lệnh đang tắt vì chúng tác động tới người khác: `/callstaff` gọi mọi nhân viên đang trực tuyến, còn `/celebrate` cho mọi người thấy tên người thắng cuộc và cần quyền `velocityconduit.celebrate`.

Các [trigger](trigger-events) đều đang tắt. Nhấn **Xem trong game** để xem thử, sửa những gì bạn muốn rồi bật lên:

| Trigger | Làm gì |
|---|---|
| `welcome-show`, `welcome-tips` | Lời chào có hoạt ảnh cho người chơi mới, tiếp nối sang trigger thứ hai |
| `next-stop` | Một đoàn tàu mang tên máy chủ mà người chơi vừa tới |
| `rank-greeting` | Lời chào riêng cho nhân viên, cho VIP và cho những người còn lại |
| `server-rescue` | Đưa người chơi về sảnh khi máy chủ của họ dừng |
| `visit-counter`, `tenth-visit` | Đếm số lần ghé của từng người chơi và chúc mừng lần thứ mười |
| `friday-event` | Đếm ngược cho mọi người vào mỗi tối thứ Sáu |
| `lucky-evening` | Bất ngờ cho một trong mười người, chỉ vào buổi tối |
| `team-call` | Kết hợp điều kiện: thuộc đúng một trong hai đội, và đang là buổi tối hoặc có đội trưởng trực tuyến |
| `fell-asleep`, `woke-up` | Nhận ra ai không làm gì suốt mười phút, và khi nào họ quay lại |
| `hide-plugins` | Chỉ cho nhân viên dùng `/plugins` |
| `our-line` | Dòng của bạn trong danh sách máy chủ, dịp Giáng sinh có dòng khác |
| `how-to-join` | Trả lời người hỏi địa chỉ trong chat |

Weditor hỏi **Bạn muốn làm gì?** Hãy chọn một trong sáu việc, hoặc **Tất cả các mẫu**. Trả lời hai, ba câu hỏi rồi nhấn **Lưu**. Sau đó một khung nhỏ cho biết điều gì sẽ xảy ra, ví dụ ai sẽ nhận được lời chào. **Chỉnh thêm** mở mục bạn vừa tạo.

Nếu bạn thích làm việc với file, cả hai file đều giải thích từng ví dụ trong phần chú thích, còn trang [ví dụ chi tiết](examples) có các file hoàn chỉnh để sao chép.

## Giao diện sáng và tối

Mặc định, Weditor tự động sử dụng giao diện sáng hoặc tối theo cài đặt của hệ điều hành. Nút cạnh tài khoản của bạn chuyển giữa **Tự động (theo hệ thống)**, **Sáng** và **Tối**; lựa chọn của bạn được ghi nhớ trên trình duyệt này. Khung xem trước tin nhắn luôn dùng nền tối giống khung chat trong Minecraft, bất kể bạn đang chọn giao diện sáng hay tối. Nhờ vậy, bạn có thể hình dung màu sắc sẽ xuất hiện trong game như thế nào.

## Cập nhật, quay lại bản cũ, gỡ bỏ

- **Cập nhật.** Thay jar rồi khởi động lại proxy. `config.yaml` được thêm các cài đặt mà bản mới bổ sung, kèm chú thích, sau khi file cũ được sao vào `.editor-backups/` (log nêu tên bản sao); các giá trị bạn đã đặt không bao giờ bị đổi. Lệnh và trigger của bạn không bị động tới.
- **Quay lại bản cũ.** Dừng proxy như bình thường rồi thay jar bằng bản cũ hơn. Lệnh, trigger và `config.yaml` giữ nguyên; cài đặt mà bản cũ không biết sẽ được báo một lần rồi bỏ qua. Dữ liệu người chơi (ai từng vào, bộ đếm và biến của họ) nằm trong `.internal/state.db`, kèm một bản sao ở `.internal/state.json` mà bản cũ đọc được. Bản cũ chạy tiếp từ bản sao đó; khi bạn quay lại bản mới, nó nhận về những gì bản cũ đã thay đổi. Nếu bạn từng cố ý xoá hết file trong `commands/` hoặc `triggers/`, bản cũ sẽ đặt lại các ví dụ vào đó.
- **Gỡ bỏ.** Xoá jar rồi khởi động lại. Mọi thứ VelocityConduit đã tạo vẫn nằm trong `plugins/velocityconduit/` cho đến khi bạn xoá thư mục đó: `config.yaml`, `commands/`, `triggers/`, `lang/`, `.internal/` (dữ liệu người chơi), và nếu bạn đã dùng trình chỉnh sửa thì có cả `.editor-backups/`, `exports/`, `imports/` và `presets/`. Các lệnh nó đã đăng ký biến mất cùng nó.

## Đọc tiếp

- [Lệnh và Trigger](editor): giới thiệu ngắn về trình chỉnh sửa.
- [Mẫu](editor#mau): bắt đầu từ một lệnh hoặc trigger dựng sẵn, và lưu mẫu của riêng bạn.
- [Tổng quan](editor#tong-quan): chỗ nào cần xử lý, và những gì đang chạy.
- [Thẻ Cấu hình](configs): các thiết lập `config.yaml` được hỗ trợ.
- [Định dạng tin nhắn](text-formats): Legacy, Raw và MiniMessage.
- [Hoạt ảnh](animations): chữ chuyển động, làm ngay trên màn hình game.
- [Xuất và nhập YAML](import-export): chuyển YAML giữa các máy chủ.
- [Kết nối](connecting): hết phiên, kết nối lại và lệnh kiểm tra kết nối.
- [Sao lưu và khôi phục](backups): hoàn tác thay đổi một cách an toàn.
- [Quy trình từng bước](workflows): hướng dẫn chi tiết cho từng tác vụ.
- [Tích hợp](integrations): proxy, các plugin đăng nhập, LuckPerms, người chơi Bedrock, MiniPlaceholders, Maintenance, LibertyBans, bình chọn, hàng đợi, người chơi đang ẩn, TAB, và điều gì xảy ra khi thiếu một tích hợp.
- [Ngôn ngữ và bản dịch](language): ngôn ngữ giao diện và cách thêm ngôn ngữ mới.

Phần tham khảo bao gồm mọi loại lệnh, hành động, sự kiện trigger, điều kiện và placeholder. Phần này được tạo ra từ chính plugin bạn đang chạy, nên luôn khớp với phiên bản đó:

- [Làm thế nào để…?](how-do-i): những việc hằng ngày, mỗi việc kèm mẫu làm được việc đó.
- [Lệnh: đi sâu hơn](commands): đối số, nhiều cách gõ cho một lệnh, lệnh con, hỏi lại trước khi chạy.
- [Hành động: đi sâu hơn](actions): ai nhận một hành động, điều kiện, rẽ nhánh, lặp lại, lệnh trên một server.
- [Trigger: đi sâu hơn](triggers): từ chối người chơi, server đầu tiên, danh sách server, khung chat, server ngừng và trở lại.
- [Các loại lệnh](command-types): mọi loại lệnh và các trường của chúng.
- [Các loại hành động](action-types): mọi hành động, các trường và tác dụng của chúng.
- [Sự kiện Trigger](trigger-events): mọi sự kiện khởi động, phạm vi và những giá trị mà sự kiện cung cấp.
- [Điều kiện](conditions): các điều kiện và các nhóm `all`, `any`, `xor`, `not`.
- [Chuỗi Trigger](chains): `then`, `run_trigger`, `on: chain`, giới hạn và cơ chế thử lại.
- [Placeholder và giới hạn](placeholders): mọi placeholder và các giới hạn khi chạy.
- [Ví dụ chi tiết](examples): các file hoàn chỉnh để sao chép.
