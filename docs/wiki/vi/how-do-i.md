# Làm thế nào để…?

Tìm việc bạn muốn làm. Mỗi câu trả lời nêu [mẫu](editor#mau) làm được việc đó. Trong Weditor, bấm vào tên mẫu rồi trả lời vài câu hỏi; chưa có gì được ghi cho tới khi bạn bấm **Lưu**. Câu cuối cho biết có thể làm gì thêm.

## Đi lại giữa các server

### Đưa người chơi về sảnh bằng một lệnh

[Lệnh về sảnh](preset:lobby) tạo lệnh `/lobby`. Ghi tên một sảnh, hoặc nhiều sảnh cách nhau bằng dấu phẩy, rồi chọn thử sảnh nào trước: ít người nhất, phản hồi đầu tiên, hay sảnh bất kỳ. Sảnh nào không nhận người chơi thì được bỏ qua. **Làm thêm:** đặt thêm tên khác, chẳng hạn `hub`, ở ô **Bí danh**.

### Giữ người chơi ở lại khi một server dừng

[Khi một server dừng](preset:server-stops) chuyển người chơi sang server khác thay vì để họ bị ngắt kết nối, và nói cho họ biết vì sao. Người bị đuổi hay bị cấm thì không được chuyển. **Làm thêm:** muốn áp dụng cho vài server thôi, hãy thêm điều kiện [server](conditions#server) với tên của chúng; xem thêm [sự kiện này](trigger-events#server-stopped).

### Đặt lệnh riêng cho một server

[Lối tắt tới server](preset:server-shortcut) tạo một lệnh như `/survival`. **Làm thêm:** đặt **Quyền** để chỉ một số người chơi dùng được lệnh.

### Cho người chơi biết họ đang ở đâu sau khi đổi server

[Báo khi đổi server](preset:switch-notice) hiện tên server phía trên thanh vật phẩm. **Làm thêm:** giới hạn ở những server bạn chọn bằng **Từ server** và **Đến server**.

## Chào người chơi

### Chào người mới vào lần đầu

[Chào người chơi mới](preset:first-join) hiện tên mạng bằng chữ lớn chuyển động, phát âm thanh và gửi tin nhắn, mỗi người một lần. **Làm thêm:** [Hành trình chào mừng](preset:journey) chia quà khởi đầu, nội quy và mẹo ra vài phút đầu, thành một [chuỗi](chains).

### Chào người chơi quay lại

[Chào người quay lại](preset:welcome-back) gõ dần một dòng trên thanh hành động mỗi lần họ vào. **Làm thêm:** đặt **Thời gian chờ** như `12h` cho những người ra vào liên tục.

### Chờ người chơi đăng nhập xong

[Chào sau khi đăng nhập](preset:after-login) dành cho server có plugin đăng nhập: tin nhắn đến sau khi đăng nhập, không phải ở màn hình đăng nhập. **Làm thêm:** trigger nào cũng có thể bắt đầu như vậy; xem [Tích hợp](integrations).

### Báo ai vừa vào, ai vừa rời

[Tin nhắn vào và rời](preset:join-leave) báo cho mọi người. **Làm thêm:** thêm điều kiện [permission](conditions#permission) để chỉ báo khi đó là nhân viên hoặc VIP.

### Thưởng cho người chơi quay lại

[Đếm lượt vào và tặng quà](preset:visit-reward) đếm số lượt vào và chạy một lệnh console ở lượt bạn chọn. **Làm thêm:** sao chép trigger thứ hai để tặng quà lớn hơn ở một mốc khác, rồi cho trigger đầu bắt đầu cả bản sao đó.

### Cảm ơn VIP, người bình chọn, người vừa lên hạng

[Cảm ơn VIP](preset:vip-thanks) dựa vào một quyền, [Cảm ơn người bình chọn](preset:vote-thanks) cần NuVotifier, còn [Chúc mừng lên hạng](preset:rank-up) cần LuckPerms. **Làm thêm:** thêm một hành động nữa, chẳng hạn [sound](action-types#sound).

### Nhắn riêng cho người chơi Bedrock

[Mẹo cho người chơi Bedrock](preset:bedrock-tip) gửi tin nhắn mà chỉ họ nhận được. **Làm thêm:** điều kiện đó dùng được cho mọi trigger khác.

## Thông báo cho mọi người

### Nhắc lại một tin nhắn sau mỗi vài phút

[Thông báo định kỳ](preset:announcement) gửi tới toàn mạng khi có đủ người chơi, còn [Lời nhắc ở một server](preset:server-reminder) chỉ gửi tới một server. **Làm thêm:** muốn luân phiên nhiều tin nhắn, hãy bắt đầu một trong nhiều trigger bằng [run_random](action-types#run-random).

### Nói điều gì đó bằng chữ lớn

[Thông báo chữ lớn](preset:headline) tạo lệnh `/headline`: những gì nhân viên gõ sau nó hiện cho mọi người bằng chữ lớn, và nằm trong chat để đọc lại. **Làm thêm:** mở tiêu đề của nó và chọn kiểu khác; xem [Hoạt ảnh](animations).

### Đếm ngược tới một sự kiện

[Đếm ngược sự kiện](preset:countdown) hiện cho mọi người một thanh vơi dần, rồi tên sự kiện bằng chữ lớn. **Làm thêm:** thêm một [lệnh console](action-types#console-command) ở cuối để mở sự kiện đó.

### Báo trước khi khởi động lại

[Báo trước khi khởi động lại](preset:restart) báo vào giờ đã định, đếm ngược trên một thanh, và báo khi đến lúc. **Làm thêm:** chọn **Ngày**, và **Múi giờ** nếu đồng hồ của máy chủ không theo giờ của bạn.

### Báo bảo trì

[Báo bảo trì](preset:maintenance) cần plugin Maintenance. **Làm thêm:** bảo trì một server có [sự kiện riêng](trigger-events#maintenance-server-changed).

### Đưa liên kết: cửa hàng, bản đồ, Discord

[Liên kết](preset:link) trả lời một lệnh bằng chữ bấm được. **Làm thêm:** tin nhắn nào cũng chứa được liên kết; dùng nút **Liên kết** phía trên ô chữ.

### Cho xem nội quy

[Nội quy có nhiều trang](preset:rules) là một menu ngắn, mỗi phần một trang. **Làm thêm:** mỗi trang là một **lệnh con**, nên bạn thêm bao nhiêu cũng được.

## Nhân viên

### Trò chuyện giữa nhân viên

[Chat riêng cho nhân viên](preset:staff-chat) là kênh mà chỉ nhân viên viết và đọc được. **Làm thêm:** đặt cho lệnh một bí danh chỉ có một chữ cái.

### Gửi thông báo tới toàn mạng

[Thông báo của nhân viên](preset:staff-alert) gửi một tin nhắn tới mọi người. **Làm thêm:** phần nhãn đứng trước nằm trong nội dung tin nhắn; đổi màu nhãn bằng công cụ phía trên ô chữ.

### Biết ai bị đẩy ra hay bị phạt

[Báo nhân viên khi có người bị đẩy ra](preset:kick-note) cho biết ai bị server đẩy ra và vì sao. [Báo hình phạt](preset:punishment) cần một plugin hình phạt được hỗ trợ; xem [Tích hợp](integrations). **Làm thêm:** giới hạn ở một server bằng điều kiện [server](conditions#server).

### Cho người chơi nhắn nhau giữa các server

[Tin nhắn riêng](preset:private-message) dùng được ở mọi server trong mạng. **Làm thêm:** đặt **Thời gian chờ** để hạn chế nhắn liên tục.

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
