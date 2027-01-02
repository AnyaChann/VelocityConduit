# Menu, hộp thoại và bảng bên phải

VelocityConduit tự đặt được mọi thứ lên màn hình người chơi: chiếc rương có các món để bấm, cửa sổ có ô để điền, quyển sách, và các dòng ở bên phải. Chúng chạy trên mọi server trong mạng, và không cần cài gì ở đó. Mỗi thứ là một [hành động](actions) như một tin nhắn, nên lệnh hay trigger nào cũng mở được.

| | Là gì | Từ phiên bản game nào |
| --- | --- | --- |
| [menu](action-types#menu) | chiếc rương từ một đến sáu hàng | 1.8 |
| [dialog](action-types#dialog) | chữ, ô để điền và nút | 1.21.6; game cũ hơn nhận chữ và nút trong khung chat |
| [book](action-types#book) | các trang để đọc | 1.8 |
| [sidebar](action-types#sidebar) | nhiều nhất 15 dòng | 1.8 |

Bản cài mới có sẵn mỗi thứ một ví dụ: gõ `/menu`, `/feedback`, `/handbook` và `/panel`.

## Tạo một cái

1. Mở một lệnh hoặc trigger, bấm **Thêm hành động** rồi chọn **Menu**, **Hộp thoại** hoặc **Bảng bên phải**.
2. Chọn một mẫu, hoặc bắt đầu từ mẫu trống. Các mẫu chọn server có sẵn những server trong mạng của bạn.
3. Bên trái là màn hình game. Bấm vào một ô để đặt món, kéo món để đổi chỗ. Với hộp thoại, bấm vào phần muốn sửa.
4. **Món** có tên và các dòng, **Khi bấm** là việc nó làm, **Ai thấy** là các điều kiện. Hành động trong đó làm như mọi hành động khác, và có thể là một menu nữa.
5. **Thử bấm** cho bạn bấm như người chơi và nói điều gì sẽ xảy ra. **Xem trong game** mở nó ngay trong game của bạn.
6. Bấm **Thêm**, rồi **Lưu** như mọi khi.

Bạn cũng có thể làm menu ngay trong game, trên chính chiếc rương: xem [Sửa menu ngay trên rương](editor#sua-menu-ngay-tren-ruong).

- **Xếp nhanh.** Lấy một món ở **Món hay dùng** rồi rê qua nhiều ô. **Viền** và **Lấp ô trống** đặt các tấm kính, **Chia đều các món** đặt các món cách đều nhau. Phím mũi tên đi từ ô này sang ô khác, **Delete** xoá món trong ô, **Ctrl+Z** lùi lại một bước.
- **Đủ món của mọi phiên bản.** Ô tìm biết các món của từng bản game từ 1.8, và cho biết món có từ bản nào. Đặt **Bản game cũ nhất cần hỗ trợ** thì chỉ những món bản đó có mới được đưa ra. Với món mới hơn, **Thêm món thay cho game cũ** cho người chơi bản cũ một món hợp lý.
- **Phiên bản được tính là của từng người chơi.** Các server có thể chạy phiên bản khác nhau: mỗi người thấy những món mà game của chính họ có. Có ViaVersion trên proxy thì cũng vậy.
- **Các món trông đúng như trong game.** Proxy tải hình từ Mojang khi có người đăng nhập Weditor lần đầu. Khi hình chưa tải xong, với món không có hình, và khi **Hình thật của game** đang tắt trong [Cấu hình](configs), bạn thấy hình vẽ riêng cho VelocityConduit, theo sát hình dáng và màu sắc trong game. Người chơi thấy hình của game hoặc của gói tài nguyên họ dùng.

## Menu

```yaml
commands:
  servers:
    command: /servers
    actions:
      - type: menu
        title: "<dark_aqua><bold>Bạn muốn đi đâu?"
        rows: 3
        items:
          - slot: 12
            item: diamond_sword
            name: "<aqua>Sinh tồn"
            lines:
              - "<gray>Đang chơi: <white>%proxy_server_online:survival%"
            actions:
              - type: connect
                server: survival
          - slot: 16
            item: netherite_pickaxe, diamond_pickaxe
            name: "<red>Chỉ cho nhân viên"
            if:
              - permission: network.staff
            click: right
            close: false
            actions:
              - type: message
                message: "Bạn đã bấm kiểu %click%."
          - slot: border
            item: black_stained_glass_pane
            name: " "
        on_close:
          - type: message
            message: "<gray>Hẹn gặp lại."
```

- **Chỗ đặt** đếm từ 1 ở góc trên bên trái, mỗi hàng chín ô. `slot` còn nhận một khoảng (`10-17`), nhiều ô (`1, 3, 5`), `border` cho viền rương và `rest` cho mọi ô còn trống. `border` và `rest` không bao giờ che món khác.
- **Món** mang tên của game, ví dụ `diamond_sword`. Viết nhiều tên cách nhau bằng dấu phẩy thì mỗi người thấy món đầu tiên mà game của họ có: `copper_golem_statue, lightning_rod`. Game không có món nào trong đó thì hiện một tờ giấy với cùng tên và cùng các dòng, nên nút vẫn bấm được; `air` giữ một ô luôn trống.
- **Vẻ ngoài**: `name`, `lines`, `amount` (1 đến 99), `glint: true` cho ánh lấp lánh như phù phép, `head` cho đầu người chơi (một cái tên, hoặc chuỗi của một skin), và `model` cho gói tài nguyên.
- **Ai thấy**: với `if`, món chỉ có ở đó với những người thoả [điều kiện](conditions). Hai món được đặt cùng một ô: món đầu tiên thoả điều kiện sẽ hiện.
- **Khi bấm**, các `actions` của món chạy, và `%click%` cho biết bấm kiểu gì: `left`, `right`, `shift` hoặc `other`. `click: right` thì chỉ kiểu đó mới tính. Menu sẽ đóng; `close: false` giữ nó mở.
- **Số liệu** như `%player_ping%` được đọc lại mỗi giây. Muốn khác thì ghi vào `refresh`, hoặc `never`.
- `on_close` chạy khi người chơi đóng menu mà không bấm gì. Với `wait: true`, hành động kế tiếp chờ tới khi menu đóng.

Hành động trong một món mở được menu khác, nên menu nhiều trang chỉ là những menu mở lẫn nhau.

Không món nào trong menu thuộc về người chơi: họ không lấy ra được, và đồ của họ vẫn ở nguyên chỗ.

## Hộp thoại

```yaml
commands:
  report:
    command: /report
    actions:
      - type: dialog
        title: "<gold>Có chuyện gì vậy?"
        parts:
          - text: "<gray>Nhân viên đọc được ngay."
          - field: who
            label: Chuyện về ai?
          - field: reason
            label: Đã xảy ra chuyện gì?
            lines: 4
          - choice: kind
            label: Loại nào?
            options: [Chat, Phá hoại, Gian lận]
          - range: sure
            label: Bạn chắc tới đâu?
            from: 1
            to: 5
          - switch: answer
            label: Hãy trả lời tôi
          - button: "<green>Gửi"
            actions:
              - type: message
                to: permission:network.staff
                message: "%player_name% báo cáo %who% (%kind%, %sure%/5): %reason%"
          - button: "<gray>Thôi"
```

- Mỗi phần là một trong `text`, `field`, `switch`, `range`, `choice` hoặc `button`. Từ đứng sau `field`, `switch`, `range` và `choice` là một cái tên: trong các hành động của nút, `%who%` là điều đã được điền ở đó.
- `field` nhận 256 ký tự trừ khi `long` ghi khác, và có bao nhiêu `lines` tuỳ bạn. `start` là điều có sẵn lúc đầu.
- Game đặt chữ lên trước, rồi các ô để điền, rồi các nút.
- `esc: false` thì chỉ các nút mới đóng được hộp thoại.
- Game trước 1.21.6 không có hộp thoại. Người chơi đọc chữ trong khung chat và bấm nút ở đó; các ô giữ nguyên điều có sẵn lúc đầu. Với những người này, [hỏi trong khung chat](commands#nhieu-cach-go) là cách tốt hơn để nhận câu trả lời.

Điều người chơi viết chỉ là chữ: màu và chỗ bấm trong đó không có tác dụng, và nó không bao giờ tự thành một phần của lệnh.

## Sách

```yaml
- type: book
  text:
    - "<dark_blue><bold>Nội quy"
    - ""
    - "1. Tôn trọng nhau."
    - "---"
    - "2. Không phá hoại."
```

Dòng chỉ có `---` bắt đầu một trang mới. Sách mở ra ngay; người chơi không nhận món nào. Liên kết và chữ hiện khi rê chuột đều dùng được.

## Bảng bên phải

```yaml
triggers:
  panel:
    on: join
    actions:
      - type: sidebar
        title: "<gold><bold>TÊN MẠNG"
        lines:
          - ""
          - "<gray>Server: <white>%server_name%"
          - "<gray>Đang chơi: <aqua>%proxy_total_players%"
          - ""
          - "<yellow>play.example.com"
```

- Bảng ở đó tới khi có [clear_sidebar](action-types#clear-sidebar), tới khi hết `duration`, hoặc tới khi người chơi rời đi. Đổi server không làm nó mất.
- Số liệu trong đó được đọc lại mỗi giây, hoặc theo `refresh`.
- Bảng thứ hai thay chỗ bảng thứ nhất.
- Server có thể có bảng riêng, một plugin khác trên proxy cũng vậy, ví dụ TAB. Bảng của bạn hiện thay vào đó, và bảng kia trở lại khi bảng của bạn mất. Với `if-busy: skip`, bảng kia được giữ.

Muốn chỉ hiện ở vài server, hãy bắt đầu bằng `on: server_switch` với một điều kiện, và cất nó đi ở những server khác:

```yaml
triggers:
  panel-in-lobby:
    on: server_switch
    actions:
      - type: choose
        branches:
          - if:
              - server: lobby
            actions:
              - type: sidebar
                title: "<gold>Sảnh"
                lines: ["<gray>Chọn trò chơi bằng <white>/servers"]
        else:
          - type: clear_sidebar
```

## Vắng và trở lại

`on: afk` bắt đầu khi một người chơi không làm gì trong khoảng thời gian ghi ở `after` (5 phút nếu không ghi): không di chuyển, không nhìn quanh, không bấm, không viết. `on: back` bắt đầu khi họ làm gì đó trở lại sau ít nhất chừng ấy thời gian. `%afk_for%` là họ đã vắng bao lâu.

```yaml
triggers:
  away:
    on: afk
    after: 10m
    conditions:
      - not:
          - server: lobby
    actions:
      - type: close_menu
      - type: connect
        server: lobby
  back:
    on: back
    after: 10m
    actions:
      - type: message
        message: "<gray>Bạn đã vắng <white>%afk_for%</white>."
```

Người bị server dịch chuyển vẫn tính là vắng. Người bị một cỗ máy đẩy đi, ví dụ bằng nước, thì không: khi điều đó quan trọng, hãy dùng điều kiện bên dưới cùng những quy định của bạn.

## Điều game biết về người chơi

Bốn [điều kiện](conditions) đọc những gì diễn ra trong game của người chơi:

- `afk: "> 10m"`, hoặc `afk: true` cho năm phút;
- `world: nether`, hoặc tên của thế giới bất kỳ theo cách server gọi;
- `game_mode: creative`, hoặc nhiều chế độ;
- `health: "< 6"`, với 20 là đầy.

Chúng chạy mà không cần gì trên server của bạn, và không tốn gì khi chưa có lệnh hay trigger nào dùng tới.

## Khi có thứ không hiện

- **Một menu của server đang mở.** Menu của bạn thay chỗ, như thể người chơi đã đóng menu kia. `if-busy: skip` thì menu của server được giữ.
- **Bảng riêng của server không trở lại** ngay sau khi bạn viết bảng đầu tiên: trước đó VelocityConduit chưa để ý tới nó. Từ lần đổi server hay lần vào kế tiếp thì có.
- **Phiên bản game mới hơn điều VelocityConduit biết.** Những người chơi đó không thấy gì, và console báo một lần; mọi thứ khác vẫn chạy. Bản VelocityConduit mới sẽ biết game mới.
- **Người chơi Bedrock** thấy menu và đơn theo cách Geyser vẽ.
- **Xem trong game** hiện menu, hộp thoại, sách hay bảng bên phải cho riêng bạn. Bấm trong đó không có tác dụng; muốn thử thì hãy tự gõ lệnh.
