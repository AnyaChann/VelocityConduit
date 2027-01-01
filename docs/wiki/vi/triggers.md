# Trigger: đi sâu hơn

Một trigger chờ một sự kiện, xét điều kiện của nó, rồi chạy các hành động. Trang này nói về những sự kiện quanh lúc vào mạng, danh sách server, khung chat và chính các server, và về những điều kiện hỏi nhiều hơn là server hay quyền. Danh sách đầy đủ ở [sự kiện trigger](trigger-events) và [điều kiện](conditions).

## Cửa vào

Ba sự kiện nối nhau khi có người vào:

| `on` | Khi nào | Dùng để |
|---|---|---|
| `login` | proxy đã biết đó là ai, nhưng chưa cho vào | từ chối ai đó |
| `first_server` | proxy tìm server đầu tiên cho họ | chọn server đó |
| `join` | họ đã ở trên một server | mọi thứ họ cần thấy |

```yaml
triggers:
  members-only:
    on: login
    conditions:
      - not:
          - permission: network.member
    actions:
      - type: kick
        message: "<red>Mạng mở cửa lúc 20:00 thứ Sáu."
  new-players-first:
    on: first_server
    conditions:
      - first_join: true
    actions:
      - type: connect
        server: [tutorial-1, tutorial-2]
        pick: fewest
```

- Ở `login`, `kick` là điều người chơi đọc được khi bị từ chối. Game của họ chưa hiện được gì khác, nên tin nhắn đặt ở đó sẽ bị bỏ qua, và plugin báo điều này khi tải. Đếm, đặt biến và báo cho người khác vẫn chạy bình thường.
- Ở `first_server`, hành động `connect` đầu tiên quyết định. Server nào không trả lời thì bỏ qua; không có `connect`, hoặc không server nào trả lời, thì Velocity quyết định như mọi khi. Các hành động còn lại chạy khi người chơi đã tới nơi.

## Dòng của bạn trong danh sách server

Với `on: server_list`, hành động `motd` cho biết game hiện gì về mạng của bạn:

```yaml
triggers:
  our-line:
    on: server_list
    actions:
      - type: choose
        branches:
          - if:
              - date: 12-24 - 12-26
            actions:
              - type: motd
                text: |-
                  <red><bold>My Network</bold> <gray>| <white>Giáng Sinh vui vẻ
                  <white>%proxy_total_players% <gray>người đang bóc quà
        else:
          - type: motd
            text: |-
              <gradient:#4CAF87:#8BD8BD><bold>My Network</bold></gradient> <gray>1.8 - 1.21
              <white>%proxy_total_players% người đang chơi
            max: "+1"
            hover: |-
              <yellow>Survival, SkyBlock, Minigames
              <gray>play.example.com
```

| Trường | Nói gì |
|---|---|
| `text` | hai dòng dưới tên |
| `players` | số người chơi: một con số, `+5` là hơn số thật năm người, hoặc `hidden` |
| `max` | con số phía sau: một con số, hoặc `+1` là hơn số người đang hiện một người |
| `hover` | những dòng hiện khi rê chuột vào con số |
| `version` | một đoạn chữ ngắn thay cho con số, ví dụ "Mở lại lúc 20:00" |

Phần bạn không viết thì giữ như proxy đang có, hoặc như một plugin khác đã viết, ví dụ MiniMOTD. Trigger đầu tiên đúng điều kiện sẽ trả lời. Khi Maintenance đang bật thì dòng của nó hiện. Câu trả lời được làm nhiều nhất mỗi giây một lần, dù bao nhiêu game hỏi, nên danh sách đông người xem cũng không làm proxy nặng thêm. Ở đây chưa biết ai đang xem: điều kiện và placeholder là của cả mạng, còn `%hostname%` là địa chỉ họ đã gõ. Weditor hiện dòng này trong phần xem trước ngay khi bạn viết.

## Điều người chơi nói và gõ

```yaml
triggers:
  how-to-join:
    on: chat
    words: [ip, "vào kiểu gì"]
    cooldown: 1m
    actions:
      - type: message
        message: "<aqua>Địa chỉ là <white>play.example.com"
  after-the-vote:
    on: command_done
    commands: [vote]
    actions:
      - type: message
        message: "<gray>Cảm ơn bạn đã ủng hộ!"
```

- `chat` chỉ lắng nghe: tin nhắn vẫn đi như cũ. `words` tìm cả từ, không phân biệt hoa thường, nên `ip` không khớp với "ship"; `serv*` khớp với "server" và "servers". Không có `words` thì tin nhắn nào cũng tính. `%chat_message%` là điều đã viết.
- `command_done` chạy sau một lệnh, [`command`](trigger-events#command) chạy trước lệnh đó. `%command_result%` là `done`, `wrong` khi gõ sai cách, `failed`, hoặc `server` khi một server lo việc đó.

## Server ngừng và trở lại

`server_down` chạy khi một server không trả lời hai lần liên tiếp, `server_started` khi nó trả lời trở lại. Cả hai chạy một lần cho cả proxy, và `%server%` là tên server.

```yaml
triggers:
  tell-staff:
    on: server_down
    actions:
      - type: message
        to: permission:network.staff
        message: "<red>%server% không còn trả lời nữa."
  survival-is-back:
    on: server_started
    proxy_conditions:
      - compare: "%server% = survival"
    actions:
      - type: broadcast
        message: "<green>Survival đã trở lại!"
```

Khi có trigger như vậy đang bật, các server được hỏi mỗi 10 giây, hoặc theo `integrations.server-status` trong `config.yaml`. Với những người đang ở trên server đó thì có [`server_stopped`](trigger-events#server-stopped): nó chạy cho từng người và có thể đưa họ đi nơi khác.

## Mạng khác, plugin khác

- `transferred` chạy khi có người được chuyển đến từ một địa chỉ khác, ngay sau `join`. Proxy phải là Velocity 3.4.0 trở lên.
- `cookie` hỏi game của người chơi về một ghi chú, theo tên trong `cookie`, khi họ vào. Mạng khác, hoặc [`set_cookie`](action-types#set-cookie) của chính bạn, có thể đã để nó lại. `%cookie_value%` là nội dung. Cả hai cần Minecraft 1.20.5 trở lên.
- `plugin_message` nghe một plugin trên server của bạn, trên kênh ghi ở `channel`. `%plugin_data_1%` đến `%plugin_data_5%` là những đoạn chữ đầu tiên trong đó. Thứ do game của người chơi gửi thì không bao giờ được nhận.

```yaml
triggers:
  arena-won:
    on: plugin_message
    channel: "myplugin:events"
    conditions:
      - compare: "%plugin_data_1% = arena_won"
    actions:
      - type: broadcast
        message: "<gold>%player_name% đã thắng ở %plugin_data_2%!"
```

## Khi điều kiện thành đúng

`conditions_met` không có sự kiện riêng: nó chạy mỗi khi các điều kiện của nó thành đúng với một người chơi. Với `scope: proxy`, nó xét cả mạng và chạy một lần cho cả mạng:

```yaml
triggers:
  crowd:
    on: conditions_met
    scope: proxy
    proxy_conditions:
      - online_players: {min: 100}
    actions:
      - type: broadcast
        message: "<gold>Một trăm người cùng lúc. Cảm ơn mọi người!"
```

Nó được xét mỗi giây một lần, và chỉ chạy lại sau khi điều kiện đã có lúc không đúng.

## Vào những ngày nhất định

`schedule` có thể có `dates` bên cạnh `days`:

```yaml
triggers:
  christmas:
    on: schedule
    at: "18:00"
    dates: ["12-24", "12-25"]
    actions:
      - type: broadcast
        message: "<red>Giáng Sinh vui vẻ!"
```

| Viết | Những ngày |
|---|---|
| `12-25` | ngày đó của mọi năm |
| `2026-12-25` | đúng một ngày đó |
| `15`, `last` | ngày đó của mọi tháng |
| `12-24 - 12-26` | từ ngày này đến ngày kia, tính cả hai; `12-24 - 01-02` đi qua năm mới |

Điều kiện `date` đọc giống như vậy, và đúng suốt cả ngày.

## Điều kiện so sánh

| Điều kiện | Đúng khi |
|---|---|
| `compare: "%player_ping% > 200"` | hai giá trị đứng với nhau như thế; mỗi bên là chữ, số hoặc placeholder bất kỳ, kể cả của plugin khác. `=`, `!=`, `>`, `<`, `>=`, `<=` và `contains` |
| `online_for: "> 10m"` | lần vào này đã kéo dài chừng ấy; `%online_for%` hiện ra nó |
| `playtime: "> 10h"` | mọi lần vào cộng lại đã chừng ấy; `%playtime%` hiện ra nó. Tính từ phiên bản 1.15.0 |
| `ping: "< 150"` | ping của họ như thế |
| `hostname: "*.example.com"` | họ đã gõ địa chỉ này |
| `online_mode: true` | họ đăng nhập bằng tài khoản bản quyền |
| `global: "event = open"` | một [biến của mạng](actions#gia-tri-chung-cho-ca-mang) có giá trị này; chỉ ghi tên nghĩa là biến đó đã được đặt |
| `online: Alex` | người chơi này đang ở trong mạng |
| `online_with: network.staff` | có người mang quyền này đang ở trong mạng |

Trừ những điều kiện nói về một người chơi, tất cả đều dùng được trong `proxy_conditions`. Người chơi đang ẩn không tính ở hai điều kiện cuối.

## Kết hợp nhiều điều kiện

Các điều kiện trong cùng một danh sách đều phải đúng. Bốn từ sau kết hợp chúng theo cách khác, và có thể lồng vào nhau:

| Từ | Đúng khi |
|---|---|
| `all` | mọi điều kiện bên trong đều đúng |
| `any` | có ít nhất một điều kiện đúng |
| `xor` | có đúng một điều kiện đúng, không hơn |
| `not` | không phải tất cả đều đúng; nếu bên trong chỉ có một điều kiện: điều kiện đó sai |

```yaml
triggers:
  one-arena-open:
    on: join
    conditions:
      - xor:
          - server_up: arena-1
          - server_up: arena-2
      - not:
          - permission: network.staff
    actions:
      - type: message
        message: "<yellow>Hôm nay có một đấu trường đang mở. Vào chơi nhé!"
```

Trong Weditor, bốn từ này là các cổng VÀ, HOẶC, XOR và KHÔNG ở mục [Chỉ khi](editor#chi-khi). `one` có nghĩa như `xor`; bản 1.16.0 chỉ biết từ `one`.
