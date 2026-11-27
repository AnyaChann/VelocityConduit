# Kết nối và giữ kết nối

## Mở trình soạn thảo

1. Trong console proxy hoặc chat, chạy `/velocityconduit weditor` (hoặc `/vc weditor`). Cần `editor.web.enabled: true` và quyền chỉnh sửa; console luôn đủ điều kiện. Mặc định lệnh mở Weditor [qua relay](#khong-can-cong-relay), proxy không mở cổng nào; `/velocityconduit weditor mode local` thay vào đó mở listener trên máy này (xem bên dưới). `editor.web.mode` quyết định `weditor` dùng cách nào, và `weditor mode` cho biết cách đang dùng.
2. Mở liên kết dùng một lần mà lệnh in ra. Người chơi có nút **Sao chép liên kết**, và dòng đó nói liên kết còn hiệu lực bao lâu. Liên kết chỉ dùng được một lần.
3. Dừng bằng `/velocityconduit weditor stop`; lệnh này thu hồi mọi phiên và mã.

## Khi phiên sắp hết

Phiên kết thúc sau 30 phút không hoạt động, hoặc ở giới hạn đăng nhập 8 giờ; listener đóng sau 30 phút không có hoạt động của trình duyệt. Một chiếc đồng hồ nhỏ cạnh ô chọn ngôn ngữ luôn cho biết còn bao lâu nếu bạn không làm gì: nó chuyển sang màu hổ phách trong hai phút cuối và màu đỏ trong nửa phút cuối, và nút **+** cạnh nó thêm 15 phút cho phiên và cho thời gian trước khi trình soạn thảo web tự đóng (nhấn tiếp để thêm, tối đa một giờ phía trước). Ở giới hạn 8 giờ không thể gia hạn, nên không có nút **+** và một banner đề nghị **Đăng nhập lại**. Mọi thao tác trên trang đều làm mới thời gian. Tab bị ẩn không giữ listener sống; đồng hồ cập nhật lại khi bạn quay lại.

Khi phiên đã kết thúc, trang hiện lệnh cần chạy kèm nút **Sao chép** và một ô nhận liên kết đã in (hoặc chỉ token). Dán vào là bạn đăng nhập lại trong cùng tab, trở về chỗ cũ. Mở liên kết trong tab mới thì bắt đầu ở danh sách Lệnh.

## Tải lại không mất gì

Weditor nhớ bạn đang ở đâu (danh sách, action đang mở, các nếp gấp, file đã thu gọn). Nội dung bạn đã gõ nhưng chưa lưu được giữ trong tab này và đưa lại với **Khôi phục** / **Bỏ**; xem [Lệnh và Trigger](editor). Nếu máy chủ tạm thời không với tới, trang tự thử lại (2, 4, 8, 15, rồi 30 giây, mười hai lần) và tiếp tục vào không gian đã lưu. Sau lần cuối, nó xin liên kết mới. Bản nháp nằm trong bộ nhớ máy chủ: dừng rồi bật lại listener vẫn giữ nó, nhưng nó mất sau 10 phút không hoạt động, khi người chơi ngắt kết nối và khi proxy khởi động lại — trừ khi quản trị viên bật nhật ký bản nháp (`editor.drafts.journal: true`), khi đó bản nháp đang mở được giữ trong `.editor-drafts/` và quay lại sau khi khởi động lại. Bản nháp được khôi phục là một bản nháp chờ xử lý bình thường: Weditor báo như vậy, bạn xem lại nó, và nó bị từ chối nếu file đã đổi trong lúc đó. Khi bạn đang dùng trang (trang hiển thị và bạn đã di chuột hoặc gõ trong phút vừa qua), bản nháp của chính bạn được giữ sống; tab bị ẩn hoặc bị bỏ quên không giữ gì. Sau khi đăng nhập lại, trang cho biết bản nháp vẫn còn mở và còn bao nhiêu phút.

Nếu bạn đã áp dụng một bản nháp cần console (action đặc quyền hoặc file có sẵn) rồi tải lại trang trước khi chạy lệnh, trang hiện lại đúng lệnh đó và nhận ra khi console đã xác nhận.

Nếu Weditor mở ở tab thứ hai của cùng trình duyệt, cả hai tab đều hiện một ghi chú: chúng dùng chung một bản nháp, nên thay đổi lưu ở tab này có thể xung đột với tab kia. Không có gì được đồng bộ; hãy dùng một tab để chỉnh sửa.

## Mở từ máy khác

Cách local (`weditor mode local`, hoặc `editor.web.mode: local`) mặc định chỉ lắng nghe trên chính máy chạy proxy. Chọn dòng đúng với nơi proxy đang chạy:

| Proxy chạy ở đâu | Cần làm gì |
|---|---|
| máy tính của bạn | không cần gì: mở liên kết được in ra |
| bất cứ nơi nào bạn không mở hay chuyển tiếp được cổng (hosting panel, mạng ở nhà) | `/velocityconduit weditor`, cách mặc định: xem [Không cần cổng](#khong-can-cong-relay) bên dưới |
| VPS hoặc máy chủ riêng bạn vào bằng SSH | `ssh -L 38123:127.0.0.1:38123 you@server`, rồi mở liên kết trên máy tính của bạn. Cổng cục bộ nào còn trống cũng được (`-L 8080:127.0.0.1:38123`, rồi dùng `localhost:8080` trong liên kết) |
| Docker do bạn tự chạy | `bind: auto` đã lắng nghe trong container; publish cổng vào loopback của máy chủ (`-p 127.0.0.1:38123:38123`, hoặc cổng khác trên máy chủ) rồi mở liên kết trên máy chủ, hoặc qua SSH như trên |
| mạng ở nhà, văn phòng, hoặc VPN (Tailscale, ZeroTier, WireGuard) | `bind: 0.0.0.0` và `allow-lan-http: true`. Liên kết dùng địa chỉ riêng của máy này. Muốn dùng tên như `mypc.local` hay tên MagicDNS thì ghi vào `lan-hosts` |
| hosting panel (Pterodactyl, Pelican và tương tự) | giữ `bind: auto` (hoặc đặt `0.0.0.0`), đặt `port` thành một cổng panel cấp cho bạn, `public-base-url` thành `http://IP:CỔNG` với IP của máy chủ và cổng đó, và `allow-insecure-http: true` |
| tên miền có HTTPS (nginx, Caddy, Cloudflare Tunnel) | reverse proxy tới `127.0.0.1:38123` và `public-base-url: https://ten.mien.cua.ban`; ghi proxy vào `trusted-proxies` |

Tất cả nằm trong `editor.web` của `config.yaml`; chạy `/velocityconduit reload` sau khi đổi.

Hai dòng LAN và hosting panel dùng http thuần, nên liên kết, phiên và những gì bạn sửa **không được mã hoá**. Khi đó Weditor hiện **Không mã hoá** trên thanh trên cùng, console và `weditor check` cũng báo. Trên LAN hay VPN của bạn thì thường ổn. Trên hosting panel thì dữ liệu đi qua Internet: tắt trình soạn bằng `/velocityconduit weditor stop` khi xong, và dùng tên miền có HTTPS khi có thể. Dòng LAN chỉ nhận địa chỉ riêng (`192.168.x`, `10.x`, `172.16-31.x`, `100.64-127.x`), không bao giờ nhận địa chỉ công khai của máy chủ.

## Không cần cổng: relay

**Thử nghiệm.** Tính năng đã chạy được nhưng còn mới: nếu gặp trục trặc, hãy dùng một trong các cách ở trên và [báo lỗi](https://github.com/AnyaChann/VelocityConduit/issues).

`/velocityconduit weditor` (hoặc `weditor mode relay` khi `editor.web.mode` là `local`) mở Weditor mà proxy không lắng nghe cổng nào, giống cách LuckPerms mở trình soạn của nó. Proxy kết nối **ra ngoài** tới một relay, và liên kết được in ra mở trang của relay, trang này tới được proxy qua kết nối đó. Lệnh cần cùng quyền như `weditor start`.

- **Riêng tư**: trang và mọi thay đổi được mã hoá đầu-cuối. Khoá nằm trong liên kết sau dấu `#`, phần địa chỉ mà trình duyệt không bao giờ gửi cho relay, nên relay chỉ chuyển tiếp dữ liệu mà nó không đọc hay sửa được. Hãy giữ liên kết như liên kết cục bộ: nó đăng nhập một lần và hết hạn theo cùng cách.
- **Vẫn là Weditor**: bản thân trang vẫn được tải từ proxy của bạn, nên luôn khớp phiên bản plugin đang chạy. Đăng nhập, đồng hồ phiên, bản nháp và xác nhận trên console hoạt động như với liên kết cục bộ.
- **Trong tab này**: tải lại trang vẫn giữ đăng nhập; tab hoặc trình duyệt khác cần liên kết mới.
- **Dừng**: `/velocityconduit weditor stop`, hoặc hết thời gian chờ, cũng đóng kết nối relay. `weditor status` cho biết `relay=` và `listener=`.

Relay được đặt trong `editor.web.relay` của `config.yaml`: `enabled` (mặc định bật) và `url` (để trống để dùng relay của dự án, hoặc địa chỉ bản relay riêng của bạn). Khởi động thất bại sẽ nói thiết lập cần đổi.

## Đăng nhập bằng mã ngắn

Nếu quản trị viên đặt `editor.web.short-code: true`, `/velocityconduit weditor code` in một mã như `K7M2-QX9R` thay vì liên kết. Mở địa chỉ mà lệnh hiện ra trên bất kỳ thiết bị nào và gõ mã vào ô đăng nhập (chính ô nhận liên kết đã dán). Mã chỉ dùng một lần và hết hạn sau tối đa 2 phút. Mã ngắn có ít giá trị hơn nhiều so với liên kết, nên sau 5 mã sai mọi mã còn hiệu lực đều bị thu hồi và bạn chạy lại lệnh. Hãy ưu tiên liên kết trừ khi thật sự không sao chép được.

## Khi không khởi động hoặc không mở được

Khởi động thất bại sẽ nói lý do và thiết lập cần đổi:

| Lý do | Cách sửa |
|---|---|
| tính năng đang tắt | đặt `editor.web.enabled: true` rồi reload |
| bind từ xa mà không có cách nào vào | `public-base-url` https, `allow-lan-http: true` trong LAN hoặc VPN tin cậy, hoặc `allow-insecure-http: true` trên hosting panel (xem ở trên) |
| cổng đã được dùng | dừng chương trình kia hoặc đổi `editor.web.port` |
| không được phép lắng nghe | dùng cổng trên 1024 hoặc địa chỉ khác |
| địa chỉ không thuộc máy này | sửa `editor.web.bind` |
| relay đang tắt, hoặc chưa đặt relay | `editor.web.relay.enabled: true`, và một `url` nếu relay của dự án chưa được đặt |
| relay không trả lời | kiểm tra proxy kết nối được tới địa chỉ của relay (tường lửa chiều đi), rồi thử lại; trong lúc đó `weditor mode local` mở listener |

Không có việc tự đổi cổng: cổng thay đổi sẽ làm hỏng dấu trang và quy tắc tường lửa.

Chạy `/velocityconduit weditor check` (người chơi còn có nút **Kiểm tra** ở `status`). Lệnh liệt kê các thiết lập kết nối, giải thích các tổ hợp sai đã biết và kiểm tra listener có trả lời không. Nó không in token và chỉ dành cho người được phép mở listener. Các gợi ý thường gặp:

- bind LAN hoặc wildcard với `allow-lan-http: false`: trình duyệt ở `http://<ip>` bị từ chối; mở URL công khai hoặc chủ động bật trên LAN tin cậy;
- trong container mà không có URL công khai: các bước cho hosting panel ở trên;
- http thuần tới máy khác: cảnh báo kết nối không được mã hoá;
- bind loopback kèm `public-base-url`: chỉ truy cập được qua reverse proxy trên chính máy này;
- `public-base-url` https mà `trusted-proxies` trống: mọi khách dùng chung một giỏ giới hạn tốc độ;
- https nghĩa là cookie `Secure`: hãy mở qua https.

## Liên quan

- [Tổng quan và bắt đầu](overview)
- [Sao lưu và khôi phục](backups)
