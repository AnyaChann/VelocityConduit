# Làm thế nào để…?

Tìm việc bạn muốn làm. Mỗi câu trả lời nêu [mẫu](editor#mau) làm được việc đó. Trong Weditor, bấm vào tên mẫu rồi trả lời vài câu hỏi; chưa có gì được ghi cho tới khi bạn bấm **Lưu**. Câu cuối cho biết có thể làm gì thêm.

## Đi lại giữa các server

### Đưa người chơi về sảnh bằng một lệnh

[Lệnh về sảnh](preset:lobby) tạo lệnh `/lobby`. Ghi tên một sảnh, hoặc nhiều sảnh cách nhau bằng dấu phẩy, rồi chọn thử sảnh nào trước: ít người nhất, phản hồi đầu tiên, hay sảnh bất kỳ. Sảnh nào không nhận người chơi thì được bỏ qua. **Làm thêm:** đặt thêm tên khác, chẳng hạn `hub`, ở ô **Bí danh**.

### Mở menu có các server của bạn

[Menu server](preset:server-menu) tạo lệnh `/servers`: một chiếc rương, mỗi server là một món kèm số người chơi ở đó. **Làm thêm:** thêm một món cho mỗi server khác; xem [Menu](menus#menu).

### Giữ người chơi ở lại khi một server dừng

[Khi một server dừng](preset:server-stops) chuyển người chơi sang server khác thay vì để họ bị ngắt kết nối, và nói cho họ biết vì sao. Người bị đuổi hay bị cấm thì không được chuyển. **Làm thêm:** muốn áp dụng cho vài server thôi, hãy thêm điều kiện [server](conditions#server) với tên của chúng; xem thêm [sự kiện này](trigger-events#server-stopped).

### Đặt lệnh riêng cho một server

[Lối tắt tới server](preset:server-shortcut) tạo một lệnh như `/survival`. **Làm thêm:** đặt **Quyền** để chỉ một số người chơi dùng được lệnh.

### Cho người chơi biết họ đang ở đâu sau khi đổi server

[Báo khi đổi server](preset:switch-notice) hiện tên server phía trên thanh vật phẩm. **Làm thêm:** giới hạn ở những server bạn chọn bằng **Từ server** và **Đến server**.

### Chọn nơi người mới bắt đầu

[Người mới bắt đầu ở nơi khác](preset:first-server) đưa người vào lần đầu thẳng tới server hướng dẫn, không phải ghé sảnh. **Làm thêm:** bất kỳ [điều kiện](conditions) nào cũng chọn được server: quyền, phiên bản game, địa chỉ; xem [Cửa vào](triggers#cua-vao).

## Chào người chơi

### Chào người mới vào lần đầu

[Chào người chơi mới](preset:first-join) hiện tên mạng bằng chữ lớn chuyển động, phát âm thanh và gửi tin nhắn, mỗi người một lần. **Làm thêm:** [Hành trình chào mừng](preset:journey) chia quà khởi đầu, nội quy và mẹo ra vài phút đầu, thành một [chuỗi](chains).

### Chào người chơi quay lại

[Chào người quay lại](preset:welcome-back) gõ dần một dòng trên thanh hành động mỗi lần họ vào. **Làm thêm:** đặt **Thời gian chờ** như `12h` cho những người ra vào liên tục.

### Chào nhân viên, VIP và những người khác theo cách riêng

[Chào theo cấp bậc](preset:rank-greeting) chọn một trong ba lời chào theo quyền. **Làm thêm:** thêm nhánh của bạn vào **Rẽ nhánh**, với bất kỳ [điều kiện](conditions) nào; xem [Một trong nhiều](actions#mot-trong-nhieu).

### Chờ người chơi đăng nhập xong

[Chào sau khi đăng nhập](preset:after-login) dành cho server có plugin đăng nhập: tin nhắn đến sau khi đăng nhập, không phải ở màn hình đăng nhập. **Làm thêm:** trigger nào cũng có thể bắt đầu như vậy; xem [Tích hợp](integrations).

### Báo ai vừa vào, ai vừa rời

[Tin nhắn vào và rời](preset:join-leave) báo cho mọi người. **Làm thêm:** thêm điều kiện [permission](conditions#permission) để chỉ báo khi đó là nhân viên hoặc VIP.

### Chỉ cho một số người vào

[Đóng cửa, nhưng không phải với mọi người](preset:members-only) từ chối những người còn lại kèm một tin nhắn, và ghi rõ trong danh sách server. **Làm thêm:** bật tắt cả hai trigger bằng một [biến của mạng](actions#gia-tri-chung-cho-ca-mang) thay cho quyền.

### Đánh số mỗi người chơi mới

[Đánh số người chơi mới](preset:player-count) báo cho mọi người "người chơi thứ 1204". **Làm thêm:** `%global:players_ever%` hiện con số đó trong mọi văn bản khác; xem [Giá trị chung cho cả mạng](actions#gia-tri-chung-cho-ca-mang).

### Thưởng cho người chơi quay lại

[Đếm lượt vào và tặng quà](preset:visit-reward) đếm số lượt vào và chạy một lệnh console ở lượt bạn chọn. **Làm thêm:** sao chép trigger thứ hai để tặng quà lớn hơn ở một mốc khác, rồi cho trigger đầu bắt đầu cả bản sao đó.

### Cảm ơn VIP, người bình chọn, người vừa lên hạng

[Cảm ơn VIP](preset:vip-thanks) dựa vào một quyền, [Cảm ơn người bình chọn](preset:vote-thanks) cần NuVotifier, còn [Chúc mừng lên hạng](preset:rank-up) cần LuckPerms. **Làm thêm:** thêm một hành động nữa, chẳng hạn [sound](action-types#sound).

### Đưa người mới một quyển sách

[Sách hướng dẫn](preset:guide-book) tự mở cho người mới, và mở bằng `/guide` cho mọi người. **Làm thêm:** dòng chỉ có `---` bắt đầu một trang mới; xem [Sách](menus#sach).

### Nhắn riêng cho người chơi Bedrock

[Mẹo cho người chơi Bedrock](preset:bedrock-tip) gửi tin nhắn mà chỉ họ nhận được. **Làm thêm:** điều kiện đó dùng được cho mọi trigger khác.

## Thông báo cho mọi người

### Nhắc lại một tin nhắn sau mỗi vài phút

[Thông báo định kỳ](preset:announcement) gửi tới toàn mạng khi có đủ người chơi, còn [Lời nhắc ở một server](preset:server-reminder) chỉ gửi tới một server. **Làm thêm:** muốn luân phiên nhiều tin nhắn, hãy bắt đầu một trong nhiều trigger bằng [run_random](action-types#run-random).

### Giữ vài dòng ở bên phải màn hình

[Bảng bên phải cho cả mạng](preset:network-sidebar) hiện server, số người chơi và ping, và vẫn ở đó khi người chơi đổi server. **Làm thêm:** một bảng khác cho riêng một server, hoặc không hiện ở đó; xem [Bảng bên phải](menus#bang-ben-phai).

### Nói điều gì đó bằng chữ lớn

[Thông báo chữ lớn](preset:headline) tạo lệnh `/headline`: những gì nhân viên gõ sau nó hiện cho mọi người bằng chữ lớn, và nằm trong chat để đọc lại. **Làm thêm:** mở tiêu đề của nó và chọn kiểu khác; xem [Hoạt ảnh](animations).

### Đổi chữ trong danh sách server

[Dòng của bạn trong danh sách server](preset:server-list) đặt cả hai dòng, và dòng đầu khác vào những ngày như Giáng Sinh. **Làm thêm:** số người chơi và những dòng phía sau nó là các trường của cùng hành động đó; xem [Dòng của bạn trong danh sách server](triggers#dong-cua-ban-trong-danh-sach-server).

### Trả lời điều người chơi hỏi trong khung chat

[Trả lời câu hỏi trong khung chat](preset:chat-answer) để ý những từ như "discord", và chỉ người hỏi đọc được câu trả lời. **Làm thêm:** thêm từ khác ở ô **Từ**.

### Ăn mừng khi đông người cùng lúc

[Mừng khi đông đủ](preset:milestone) báo cho mọi người khi có 100 người online, hoặc con số bạn chọn. **Làm thêm:** thêm quà bằng [cho từng người chơi](actions#cho-tung-nguoi-choi).

### Đếm ngược tới một sự kiện

[Đếm ngược sự kiện](preset:countdown) hiện cho mọi người một thanh vơi dần, rồi tên sự kiện bằng chữ lớn. **Làm thêm:** thêm một [lệnh console](action-types#console-command) ở cuối để mở sự kiện đó.

### Đếm từng giây bằng số lớn

[Đếm ngược bằng số lớn](preset:big-countdown) tạo `/count 10` cho nhân viên. **Làm thêm:** đặt bất kỳ hành động nào vào trong **Lặp lại**; xem [Lặp lại](actions#lap-lai).

### Báo trước khi khởi động lại

[Báo trước khi khởi động lại](preset:restart) báo vào giờ đã định, đếm ngược trên một thanh, và báo khi đến lúc. **Làm thêm:** chọn **Ngày trong tuần**, và **Múi giờ** nếu đồng hồ của máy chủ không theo giờ của bạn.

### Báo bảo trì

[Báo bảo trì](preset:maintenance) cần plugin Maintenance. **Làm thêm:** bảo trì một server có [sự kiện riêng](trigger-events#maintenance-server-changed).

### Đưa liên kết: cửa hàng, bản đồ, Discord

[Liên kết](preset:link) trả lời một lệnh bằng chữ bấm được. **Làm thêm:** tin nhắn nào cũng chứa được liên kết; dùng nút **Liên kết** phía trên ô chữ.

### Cho xem nội quy

[Nội quy có nhiều trang](preset:rules) là một menu ngắn, mỗi phần một trang. **Làm thêm:** mỗi trang là một **lệnh con**, nên bạn thêm bao nhiêu cũng được.

## Tặng quà

### Tặng vật phẩm trên một server

[Quà trên một server](preset:server-gift) chạy một lệnh như `give` trong console của một server, mỗi người chơi một lần. Thư mục `plugins` của server đó cũng phải có VelocityConduit; xem [Lệnh trên một server](actions#lenh-tren-mot-server). **Làm thêm:** đặt **Thời gian chờ** là `1d` thay cho `once` thì thành quà hằng ngày.

### Rút thưởng

[Rút thưởng](preset:prize-draw) tạo `/draw`: quay một lúc rồi ra một trong ba kết quả, có cái hay ra hơn cái khác. **Làm thêm:** thêm một [lệnh trên server](action-types#server-command) vào một nhánh để trao quà, và đổi **trọng số** của nó.

## Nhân viên

### Trò chuyện giữa nhân viên

[Chat riêng cho nhân viên](preset:staff-chat) là kênh mà chỉ nhân viên viết và đọc được. **Làm thêm:** đặt cho lệnh một bí danh chỉ có một chữ cái.

### Gửi thông báo tới toàn mạng

[Thông báo của nhân viên](preset:staff-alert) gửi một tin nhắn tới mọi người. **Làm thêm:** phần nhãn đứng trước nằm trong nội dung tin nhắn; đổi màu nhãn bằng công cụ phía trên ô chữ.

### Biết ai bị đẩy ra hay bị phạt

[Báo nhân viên khi có người bị đẩy ra](preset:kick-note) cho biết ai bị server đẩy ra và vì sao. [Báo hình phạt](preset:punishment) cần một plugin hình phạt được hỗ trợ; xem [Tích hợp](integrations). **Làm thêm:** giới hạn ở một server bằng điều kiện [server](conditions#server).

### Biết khi một server ngừng

[Biết khi một server ngừng](preset:server-watch) báo cho nhân viên, ghi vào console, và báo khi server trở lại. **Làm thêm:** với điều kiện như `compare: "%server% = survival"`, nó chỉ nói về một server.

### Cho người chơi gọi trợ giúp

[Gọi nhân viên](preset:call-staff) tạo `/helpme`: nhân viên đọc lý do, nghe tiếng chuông, và `logs/helpme.log` giữ lại. **Làm thêm:** thêm vào [tin nhắn](action-types#message) một liên kết để nhân viên bấm là tới server đó.

### Cho người chơi báo cáo bằng đơn

[Đơn báo cáo](preset:report-form) tạo `/report`: một cửa sổ có hai ô để điền. Nhân viên đọc được ngay, và `logs/reports.log` giữ lại. **Làm thêm:** thêm một mục chọn hay một công tắc; xem [Hộp thoại](menus#hop-thoai).

### Cho người chơi nhắn nhau giữa các server

[Tin nhắn riêng](preset:private-message) dùng được ở mọi server trong mạng, và `/r` trả lời tin gần nhất. **Làm thêm:** đặt **Thời gian chờ** để hạn chế nhắn liên tục.

### Chuyển người đang vắng đi nơi khác

[Khi người chơi vắng](preset:away) đưa người không làm gì suốt mười phút sang server khác, và báo cho họ khi trở lại. **Làm thêm:** thay việc chuyển đi bằng [kick](action-types#kick), hoặc chỉ một tin nhắn; xem [Vắng và trở lại](menus#vang-va-tro-lai).

### Hỏi một người chơi đang ở đâu

[Người chơi đang ở đâu](preset:find-player) tạo lệnh `/find`: nó cho biết người đó đang ở server nào, và nhân viên bấm vào để tới đó. **Làm thêm:** lệnh thuộc loại [list](command-types#list) cho xem tất cả những ai đang trực tuyến.

### Ẩn một lệnh với người chơi

[Ẩn một lệnh](preset:hide-command) giữ một lệnh như `/plugins` cho riêng nhân viên. Người khác không thấy nó trong gợi ý và không chạy được. **Làm thêm:** đặt **Tin nhắn** để nói lý do.

### Chạy lệnh console khi proxy khởi động

[Khi proxy đã khởi động](preset:started) chạy lệnh đó mỗi lần khởi động. **Làm thêm:** những thời điểm khác của proxy nằm ở [Sự kiện Trigger](trigger-events).

## Với những gì bạn đã làm

### Xem trước khi người chơi thấy

Bấm **Xem trong game** ở trang của nó: tin nhắn, tiêu đề và âm thanh chỉ hiện với bạn, ngoài ra không làm gì khác. **Chạy thử** cho biết những bước nào sẽ chạy với người chơi bạn nêu tên.

### Tắt tạm một thứ

Dùng công tắc ở đầu trang của nó. Nội dung và thiết lập vẫn giữ nguyên.

### Tìm lý do một thứ không chạy

Mở **Lần chạy gần đây** ở trang của trigger. Ở đó ghi trigger đã chạy lúc nào và, nếu không chạy, điều kiện nào đã chặn.

### Lấy lại bản cũ

Mở **Sao lưu** và khôi phục file; xem [Sao lưu và khôi phục](backups). Muốn chuyển sang proxy khác, xem [Xuất và nhập](import-export).

### Dùng lại với câu trả lời khác

Chọn **Lưu thành mẫu** trong menu **⋮** của nó. Xem [Lưu thành mẫu](editor#luu-thanh-mau).
