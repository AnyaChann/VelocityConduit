# Kết nối và giữ kết nối

## Mở trình chỉnh sửa

1. Trong console của proxy hoặc trong chat, chạy `/velocityconduit weditor` (hoặc `/vc weditor`). Để mở Weditor, `editor.web.enabled` phải được đặt thành `true` và người chạy lệnh phải có quyền chỉnh sửa. Lệnh chạy từ console của proxy luôn được phép. Mặc định, Weditor kết nối [thông qua relay](#khong-can-cong-relay), vì vậy bạn không cần mở cổng trên proxy. Nếu muốn truy cập trực tiếp qua máy chủ web chạy trên chính máy proxy, hãy dùng `/velocityconduit weditor mode local` (xem hướng dẫn bên dưới). Thiết lập `editor.web.mode` xác định chế độ được dùng khi chạy lệnh `weditor` thông thường. Chạy `weditor mode` để xem chế độ hiện tại.
2. Mở liên kết đăng nhập mà lệnh in ra. Người chơi có thêm nút **Sao chép liên kết**, và dòng thông báo cho biết liên kết còn hiệu lực trong bao lâu. Mỗi liên kết chỉ dùng được một lần.
3. Để dừng, chạy `/velocityconduit weditor stop`; lệnh này thu hồi mọi phiên và mọi mã đang có hiệu lực.

## Khi phiên sắp hết hạn

Phiên đăng nhập sẽ hết hạn nếu bạn không hoạt động trong 30 phút hoặc khi đạt giới hạn tối đa 8 giờ kể từ lúc đăng nhập. Ngoài ra, máy chủ web sẽ tự đóng nếu không nhận được hoạt động nào từ trình duyệt trong 30 phút. Đồng hồ trên thanh trên cùng cho biết thời gian còn lại của phiên nếu bạn ngừng thao tác. Khi còn dưới 2 phút, đồng hồ cùng đường nối chạy từ nó qua cả trang chuyển sang màu vàng cam; khi còn dưới 30 giây thì chuyển đỏ. Bấm vào đồng hồ để cộng thêm 15 phút cho phiên đăng nhập và thời gian máy chủ web tiếp tục hoạt động. Bạn có thể nhấn nhiều lần, nhưng chỉ gia hạn tối đa thêm 1 giờ so với thời điểm hiện tại. Khi chạm giới hạn 8 giờ thì không thể gia hạn nữa: nút **+** biến mất và một banner đề nghị **Đăng nhập lại**. Mỗi thao tác trên trang, kể cả di chuột, đều làm mới bộ đếm thời gian của phiên. Trang chỉ để mở thì không, tab bị ẩn cũng vậy; đồng hồ sẽ cập nhật lại khi bạn quay lại tab. Khi có một mã đang chờ xác nhận trong console, trang tự giữ phiên cho tới khi mã được dùng hoặc hết hạn.

Khi hết giờ, trang tự báo và hiển thị lệnh cần chạy kèm nút **Sao chép**, cùng một ô để dán liên kết đã in (hoặc chỉ phần token). Dán vào là bạn đăng nhập lại ngay trong tab đó và quay về đúng chỗ đang làm. Nếu mở liên kết trong một tab mới, bạn sẽ bắt đầu từ trang [Tổng quan](editor#tong-quan).

## Phiên của bạn

Nhấn vào ảnh tròn ở góc trên bên phải để xem phiên đăng nhập. Ảnh có chữ cái đầu của tên bạn và một chấm: xanh khi bạn được chỉnh sửa, xám khi bạn chỉ được xem.

| Dòng | Nội dung |
|---|---|
| tên của bạn | người chơi, kèm UUID, hoặc **Console** nếu liên kết được lấy từ console của proxy |
| **Quyền** | xem, chỉnh sửa, hành động đặc quyền |
| **Kết nối** | qua relay (kèm địa chỉ, mã hoá đầu cuối), hoặc thẳng tới proxy này (kèm địa chỉ) |
| **Đăng nhập** | thời điểm đăng nhập và đã bao lâu |
| **Kết thúc** | thời gian còn lại nếu bạn không dùng; mỗi lần dùng đều gia hạn |
| **Giới hạn** | 8 giờ kể từ lúc đăng nhập, và thời gian còn lại |

Nút **+15 phút** gia hạn phiên, giống như khi bấm vào đồng hồ. Nút **Đăng xuất** kết thúc phiên ngay.

## Tải lại trang không làm mất gì

Weditor ghi nhớ trạng thái làm việc của bạn, bao gồm danh sách đang xem, hành động đang mở, các mục đã thu gọn và những file đã gấp lại. Nội dung bạn đã nhập nhưng chưa lưu được giữ trong tab này và được đề xuất lại với hai lựa chọn **Khôi phục** / **Bỏ**; xem [Lệnh và Trigger](editor). Nếu kết nối tới máy chủ tạm thời bị gián đoạn, trang sẽ tự thử kết nối lại sau 2, 4, 8, 15 rồi 30 giây (tối đa 12 lần). Khi kết nối thành công, Weditor mở lại đúng không gian làm việc đã lưu. Sau lần thử cuối, trang sẽ yêu cầu một liên kết mới.

Bản nháp được lưu tạm trong bộ nhớ của máy chủ: dừng rồi mở lại máy chủ web vẫn giữ bản nháp, nhưng bản nháp sẽ mất sau 10 phút không hoạt động, khi người chơi ngắt kết nối, và khi proxy khởi động lại. Ngoại lệ là khi quản trị viên bật nhật ký bản nháp (`editor.drafts.journal: true`): khi đó các bản nháp đang mở được lưu cả trên đĩa và được khôi phục sau khi khởi động lại. Bản nháp được khôi phục là một bản nháp chờ xử lý bình thường: Weditor báo cho bạn biết, bạn xem lại nó, và nó sẽ bị từ chối nếu file đã thay đổi trong lúc đó. Trong lúc bạn đang dùng trang (di chuột, bấm hoặc nhập), bản nháp của bạn được giữ cho khỏi hết hạn; một tab bị ẩn hoặc bị bỏ quên thì không. Sau khi đăng nhập lại, trang cho biết bản nháp vẫn còn mở và còn bao nhiêu phút.

Nếu bạn đã lưu một bản nháp cần xác nhận trong console (có hành động console hoặc backend) rồi tải lại trang trước khi chạy lệnh xác nhận, trang sẽ hiển thị lại đúng lệnh đó và tự nhận ra khi console đã xác nhận.

Nếu Weditor được mở ở hai tab của cùng một trình duyệt, cả hai tab đều hiển thị một ghi chú: chúng dùng chung các bản nháp, nên thay đổi lưu ở tab này có thể xung đột với tab kia. Không có gì được đồng bộ giữa hai tab; hãy chỉ chỉnh sửa trong một tab.

## Mở từ máy khác

Ở chế độ local (`weditor mode local` hoặc `editor.web.mode: local`), máy chủ web mặc định chỉ chấp nhận kết nối từ chính máy đang chạy proxy. Hãy chọn dòng phù hợp với nơi proxy đang chạy:

| Proxy chạy ở đâu | Cần làm gì |
|---|---|
| máy tính của bạn | không cần gì: mở liên kết được in ra |
| bất cứ nơi nào bạn không mở hay chuyển tiếp được cổng (hosting panel, mạng gia đình) | `/velocityconduit weditor`, cách mặc định: xem [Không cần cổng](#khong-can-cong-relay) bên dưới |
| VPS hoặc máy chủ riêng mà bạn truy cập qua SSH | `ssh -L 38123:127.0.0.1:38123 you@server`, rồi mở liên kết trên máy tính của bạn. Cổng cục bộ nào còn trống cũng được (`-L 8080:127.0.0.1:38123`, rồi dùng `localhost:8080` trong liên kết) |
| Docker do bạn tự chạy | `bind: auto` đã lắng nghe bên trong container; publish cổng ra loopback của máy chủ (`-p 127.0.0.1:38123:38123`, hoặc một cổng khác trên máy chủ) rồi mở liên kết trên máy chủ, hoặc qua SSH như trên |
| mạng ở nhà, ở văn phòng, hoặc VPN (Tailscale, ZeroTier, WireGuard) | `bind: 0.0.0.0` và `allow-lan-http: true`. Liên kết sẽ dùng địa chỉ nội bộ của máy này. Nếu muốn dùng tên như `mypc.local` hoặc tên MagicDNS, hãy khai báo trong `lan-hosts` |
| hosting panel (Pterodactyl, Pelican và tương tự) | giữ `bind: auto` (hoặc đặt `0.0.0.0`), đặt `port` thành một cổng mà panel cấp cho bạn, `public-base-url` thành `http://IP:CỔNG` với IP của máy chủ và cổng đó, và `allow-insecure-http: true` |
| tên miền có HTTPS (nginx, Caddy, Cloudflare Tunnel) | dùng reverse proxy tới `127.0.0.1:38123` và đặt `public-base-url: https://ten.mien.cua.ban`; khai báo proxy đó trong `trusted-proxies` |

Tất cả các thiết lập này nằm trong mục `editor.web` của `config.yaml`; chạy `/velocityconduit reload` sau khi thay đổi.

Các phương án LAN và hosting panel bên trên sử dụng HTTP thường, không có mã hoá. Vì vậy, liên kết đăng nhập, dữ liệu phiên và nội dung chỉnh sửa **có thể bị đọc khi truyền qua mạng**. Khi đó Weditor hiển thị **Không mã hoá** trên thanh trên cùng, và console cùng `weditor check` cũng cảnh báo. Trên mạng LAN hoặc VPN của riêng bạn thì thường không sao. Trên hosting panel, dữ liệu đi qua Internet: hãy dừng trình chỉnh sửa bằng `/velocityconduit weditor stop` khi xong việc, và chuyển sang tên miền có HTTPS khi có thể. Dòng LAN chỉ chấp nhận địa chỉ nội bộ (`192.168.x`, `10.x`, `172.16-31.x`, `100.64-127.x`), không bao giờ chấp nhận địa chỉ công khai của máy chủ.

## Không cần cổng: relay

**Thử nghiệm.** Tính năng đã hoạt động nhưng còn mới: nếu gặp trục trặc, hãy dùng một trong các cách ở trên và [báo lỗi](https://github.com/AnyaChann/VelocityConduit/issues).

`/velocityconduit weditor` (hoặc `weditor mode relay` khi `editor.web.mode` là `local`) mở Weditor mà proxy không cần lắng nghe cổng nào, tương tự cách LuckPerms mở trình chỉnh sửa của mình. Proxy kết nối **ra ngoài** tới một relay; liên kết được in ra sẽ mở trang của relay, và trang này liên lạc với proxy qua chính kết nối đó. Lệnh yêu cầu cùng quyền như `weditor start`.

- **Riêng tư**: trang và mọi thay đổi đều được mã hoá đầu-cuối. Khoá nằm trong liên kết, sau dấu `#`, là phần địa chỉ mà trình duyệt không bao giờ gửi cho relay; vì vậy relay chỉ chuyển tiếp dữ liệu mà nó không thể đọc hay sửa. Hãy giữ liên kết này cẩn thận như liên kết cục bộ: nó chỉ đăng nhập được một lần và hết hạn theo cùng quy tắc.
- **Vẫn là Weditor**: bản thân trang vẫn được tải từ proxy của bạn, nên luôn khớp với phiên bản plugin đang chạy. Đăng nhập, đồng hồ phiên, bản nháp và bước xác nhận trong console đều hoạt động như với liên kết cục bộ.
- **Chỉ trong tab này**: tải lại trang vẫn giữ trạng thái đăng nhập; một tab hoặc trình duyệt khác thì cần liên kết mới.
- **Dừng**: `/velocityconduit weditor stop`, hoặc khi hết thời gian chờ, cũng đóng kết nối relay. `weditor status` cho biết `relay=` và `listener=`.
- **Nếu relay ngừng hoạt động**: chỉ cách mở Weditor này dừng lại. Lệnh và trigger của bạn không bao giờ dùng relay; `/velocityconduit weditor mode local`, trình chỉnh sửa trong chat và các file YAML vẫn hoạt động. Ai cũng có thể chạy [relay của riêng mình](https://github.com/AnyaChann/VelocityConduit/blob/master/relay/README.md#your-own-copy).

Relay được thiết lập trong mục `editor.web.relay` của `config.yaml`: `enabled` (mặc định bật) và `url` (để trống để dùng relay của dự án, hoặc điền địa chỉ relay riêng của bạn). Nếu không khởi động được, thông báo sẽ nêu thiết lập cần thay đổi.

## Đăng nhập bằng mã ngắn

Nếu quản trị viên đặt `editor.web.short-code: true`, lệnh `/velocityconduit weditor code` sẽ in ra một mã như `K7M2-QX9R` thay cho liên kết. Mở địa chỉ mà lệnh hiển thị trên bất kỳ thiết bị nào và nhập mã vào ô đăng nhập (chính là ô dùng để dán liên kết). Mỗi mã chỉ sử dụng được một lần và có hiệu lực tối đa 2 phút. Vì mã ngắn có ít khả năng kết hợp hơn nhiều so với liên kết, sau 5 lần nhập sai, mọi mã còn hiệu lực sẽ bị thu hồi và bạn cần chạy lại lệnh. Hãy ưu tiên dùng liên kết, trừ khi thật sự không thể sao chép.

## Khi không khởi động hoặc không mở được

Nếu không khởi động được, thông báo sẽ nêu lý do và thiết lập cần thay đổi:

| Lý do | Cách khắc phục |
|---|---|
| tính năng đang tắt | đặt `editor.web.enabled: true` rồi reload |
| bind từ xa nhưng không có cách nào truy cập | dùng `public-base-url` https, `allow-lan-http: true` trong LAN hoặc VPN tin cậy, hoặc `allow-insecure-http: true` trên hosting panel (xem ở trên) |
| cổng đã bị chiếm | dừng chương trình đang dùng cổng đó, hoặc đổi `editor.web.port` |
| không được phép lắng nghe | dùng cổng lớn hơn 1024 hoặc một địa chỉ khác |
| địa chỉ không thuộc máy này | sửa `editor.web.bind` |
| relay đang tắt, hoặc chưa thiết lập relay | `editor.web.relay.enabled: true`, và một `url` nếu relay của dự án chưa được thiết lập |
| relay không phản hồi | kiểm tra proxy có kết nối được tới địa chỉ của relay hay không (tường lửa chiều đi), rồi thử lại; trong lúc đó có thể dùng `weditor mode local` để mở máy chủ web |

Plugin không tự chuyển sang cổng khác khi cổng đã chọn bị chiếm dụng. Việc tự đổi cổng có thể khiến dấu trang và quy tắc tường lửa đã cấu hình không còn đúng.

Hãy chạy `/velocityconduit weditor check` (người chơi có thêm nút **Kiểm tra** trong `status`). Lệnh liệt kê các thiết lập kết nối, giải thích các tổ hợp sai thường gặp và kiểm tra máy chủ web có phản hồi hay không. Lệnh không in ra token nào và chỉ dành cho người được phép mở máy chủ web. Các gợi ý thường gặp:

- bind LAN hoặc wildcard với `allow-lan-http: false`: trình duyệt truy cập qua `http://<ip>` sẽ bị từ chối; hãy mở URL công khai, hoặc chủ động bật tuỳ chọn này trên mạng LAN tin cậy;
- chạy trong container mà không có URL công khai: làm theo các bước dành cho hosting panel ở trên;
- HTTP không mã hoá tới máy khác: cảnh báo kết nối không được mã hoá;
- bind loopback kèm `public-base-url`: chỉ truy cập được qua reverse proxy trên chính máy này;
- `public-base-url` là https nhưng `trusted-proxies` để trống: mọi người truy cập đều dùng chung một hạn mức giới hạn tốc độ;
- dùng https nghĩa là cookie được đánh dấu `Secure`: hãy mở trang qua https.

## Liên quan

- [Những bước đầu tiên](overview)
- [Sao lưu và khôi phục](backups)
