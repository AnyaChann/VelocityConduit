# Ví dụ hoàn chỉnh

Các định nghĩa hoàn chỉnh để bạn sao chép vào một file. Mỗi khối là một file trọn vẹn: đặt khối `commands:` vào thư mục commands và khối `triggers:` vào thư mục triggers, hoặc dán vào chức năng [Nhập](import-export). Mọi khối ở đây đều được chính bộ kiểm tra của plugin nạp thử, nên chúng hợp lệ đúng như được viết.

## Lệnh chào mừng

Một lệnh [sequence](command-types#sequence) chào người chơi bằng tiêu đề, chờ một lát rồi hướng dẫn họ bắt đầu.

```yaml
commands:
  welcome:
    type: sequence
    command: /welcome
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
        subtitle: "<gray>to the network"
      - type: sound
        sound: entity.player.levelup
      - delay: 2s
      - type: message
        message: "<gray>Type <white>/help</white> to get started."
```

## Hướng dẫn cho người mới, tiếp nối bằng trigger thứ hai

Trigger đầu tiên chạy khi người chơi [vào mạng lần đầu](trigger-events#first-join), sau đó khởi chạy `show-rules`, một trigger lắng nghe [sự kiện chain](trigger-events#chain). Xem [Chuỗi trigger](chains).

```yaml
triggers:
  welcome-tour:
    on: first_join
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
      - delay: 3s
    then: [show-rules]
  show-rules:
    on: chain
    actions:
      - type: message
        message: "<white>Please read the rules with /rules."
```

## Thông báo theo lịch

Chạy [vào giờ đã hẹn](trigger-events#schedule), mỗi lần chỉ chạy một lần cho cả proxy, và chỉ vào hai ngày trong tuần.

```yaml
triggers:
  restart-warning:
    on: schedule
    at: "03:55"
    days: [mon, thu]
    actions:
      - type: broadcast
        message: "<red>The network restarts in 5 minutes."
      - delay: 5m
      - type: broadcast
        message: "<red>Restarting now."
```

## Thông báo khi người chơi chuyển server

Chỉ chạy khi người chơi đi từ `lobby` sang `survival` hoặc `creative`, và mỗi người chơi tối đa một lần trong mười giây. Xem [server_switch](trigger-events#server-switch).

```yaml
triggers:
  switch-notice:
    on: server_switch
    from: lobby
    to: [survival, creative]
    cooldown: 10s
    actions:
      - type: actionbar
        message: "<aqua>Now on %server_name%"
```

## Lời chào sau khi đăng nhập VeloAuth

Sự kiện [Người chơi đăng nhập bằng VeloAuth](trigger-events#veloauth-auth-success) cần có VeloAuth. Điều kiện [auth_method](conditions#auth-method) chỉ nhận lượt đăng nhập hoặc đăng ký bằng mật khẩu, và trigger chỉ chạy ở lần vào mạng đầu tiên.

```yaml
triggers:
  login-welcome:
    on: veloauth_auth_success
    conditions:
      - auth_method: [login, register]
      - first_join: true
    actions:
      - type: title
        title: "<gold>Welcome %player_name%"
        subtitle: "<gray>Signed in (%auth_method%)"
```

## Lời nhắc chỉ gửi cho một số người chơi

Cứ mười phút một lần, nhắc những người chơi ở lobby chưa có quyền xác nhận đã đọc luật. Nhóm `not` được mô tả trong [Điều kiện](conditions#group-not).

```yaml
triggers:
  rules-reminder:
    on: interval
    every: 10m
    conditions:
      - server: lobby
      - not:
          - permission: network.rules.read
    actions:
      - type: actionbar
        message: "<aqua>Type /rules to read the server rules"
```

## Đếm số lần người chơi ghé thăm

Một [biến](action-types#set-var) riêng cho mỗi người chơi, tăng thêm một mỗi lần họ vào mạng và được hiển thị bằng `%var:visits%`; trigger thứ hai đọc biến này bằng điều kiện [var](conditions#var). Biến được lưu trong `state.json` nên vẫn còn sau khi khởi động lại.

```yaml
triggers:
  visit-counter:
    on: join
    actions:
      - type: set_var
        name: visits
        op: add
      - type: message
        message: "<gray>Welcome back! This is visit number %var:visits%."
  tenth-visit:
    on: join
    conditions:
      - var: "visits = 10"
    actions:
      - type: title
        title: "<gold>10 visits, thank you!"
```

## Chặn một lệnh trên một server

Một [trigger theo lệnh](trigger-events#command) với `cancel: true` chặn `/spawn` và mọi lệnh `/warp …` trên server `arena`, kèm lời giải thích. Những lệnh có đối số được client ký (như `/msg`) thì không chặn được; console sẽ báo điều này một lần.

```yaml
triggers:
  no-spawn-in-arena:
    on: command
    commands: [spawn, "warp *"]
    cancel: true
    conditions:
      - server: arena
    actions:
      - type: message
        message: "<red>/%command% is disabled in the arena."
```

## Báo cho mọi người khi một server ngừng hoạt động

Cần bật `integrations.server-status` trong `config.yaml` (ví dụ `30s`). Cứ năm phút, một trigger áp dụng cho toàn proxy kiểm tra điều kiện [server_up](conditions#server-up-proxy) và thông báo khi `survival` không phản hồi.

```yaml
triggers:
  survival-down:
    on: interval
    scope: proxy
    every: 5m
    proxy_conditions:
      - not:
          - server_up: survival
    actions:
      - type: broadcast
        message: "<red>Survival is not answering. We are on it."
```

## Lối tắt tới server: /lobby và /survival

Hai [lối tắt tới server](command-types#server). Người chơi đang ở sẵn server đó sẽ được thông báo; nếu server đang tắt hoặc từ chối kết nối, họ sẽ được báo lý do bằng ngôn ngữ của mình.

```yaml
commands:
  lobby:
    type: server
    command: /lobby
    aliases: [hub]
    server: lobby
  survival:
    type: server
    command: /survival
    permission: network.survival
    server: survival
    message: "<green>Welcome to Survival, %player_name%!"
```

## Tab list cho mọi người và một bất ngờ buổi tối

Mỗi khi vào mạng, [tab list](action-types#tablist) hiển thị tên mạng và server người chơi đang ở. Từ 20:00 đến 23:00, cứ khoảng mười người thì có một người nhận thêm một bất ngờ nhỏ, do điều kiện [time](conditions#time) và [chance](conditions#chance) quyết định.

```yaml
triggers:
  network-tablist:
    on: [join, server_switch]
    actions:
      - type: tablist
        header: "<gold><bold>My Network"
        footer: "<gray>You are on %server_name% · %time%"
  evening-surprise:
    on: join
    cooldown: 1d
    conditions:
      - time: "20:00-23:00"
      - chance: 10%
    actions:
      - type: title
        title: "<light_purple>Lucky evening!"
        subtitle: "<gray>Rolled %random:1-100%"
```

## Đưa người chơi mới vào khu hướng dẫn và thông báo khi bị kick

Lần đầu vào mạng, người chơi được [chuyển](action-types#connect) tới `tutorial`; nếu không chuyển được, `on_failure` sẽ báo lý do. Khi một server backend [kick](trigger-events#kicked) người chơi, trigger thứ hai cho họ biết đó là server nào và server đã nói gì.

```yaml
triggers:
  to-tutorial:
    on: first_join
    actions:
      - type: connect
        server: tutorial
    on_failure:
      - type: message
        message: "<red>The tutorial is not available: %failure_reason%"
  kicked-notice:
    on: kicked
    actions:
      - type: message
        message: "<red>%kicked_from% sent you away: <gray>%kick_reason%"
```

## Đề nghị resource pack và hỗ trợ người chơi từ chối

Lần đầu vào mạng, người chơi được đề nghị tải [resource pack](action-types#resource-pack) của mạng. Một [trigger resource pack](trigger-events#resource-pack) chỉ phản hồi khi trạng thái là `declined` hoặc `failed`. Ở đây gói tài nguyên là không bắt buộc; với `required: true`, người chơi từ chối sẽ bị ngắt kết nối và việc lưu cần được xác nhận đặc quyền.

```yaml
triggers:
  offer-pack:
    on: join
    once: true
    actions:
      - type: resource_pack
        url: "https://example.com/packs/network.zip"
        hash: 2fd4e1c67a2d28fced849ee1bb76e7391b93eb12
        prompt: "<gold>Our pack adds the custom items"
  pack-declined:
    on: resource_pack
    pack_status: [declined, failed]
    actions:
      - type: message
        message: "<yellow>Without the pack some items look wrong. Rejoin to get it again."
```

## Alias ngắn: /h và /l

Hai [alias](command-types#alias). `/h` chuyển đối số tuỳ chọn của nó cho lệnh `/home` của server backend; `/l` chạy lệnh `/server lobby` của chính proxy. Cả hai đều chạy dưới danh nghĩa người chơi, với quyền của chính họ.

```yaml
commands:
  h:
    type: alias
    command: /h [home:word?]
    runs: "home %home%"
  l:
    type: alias
    command: /l
    runs: "server lobby"
```

## Báo cho staff khi server được thêm hoặc gỡ

Hai trigger áp dụng cho toàn proxy, dùng [server_registered](trigger-events#server-registered) và [server_unregistered](trigger-events#server-unregistered), dành cho các mạng có plugin thêm hoặc gỡ server trong lúc proxy đang chạy.

```yaml
triggers:
  server-added:
    on: server_registered
    actions:
      - type: broadcast
        message: "<green>A new server joined the network: %server%"
        view_permission: network.staff
  server-removed:
    on: server_unregistered
    actions:
      - type: broadcast
        message: "<gray>%server% left the network"
        view_permission: network.staff
```

## Chào mừng trở lại kèm quà ngẫu nhiên

Người chơi vắng mặt hơn một tuần ([last_seen](conditions#last-seen)) nhận một trong ba món quà, được chọn bằng [run_random](action-types#run-random): coin là phổ biến nhất, còn danh hiệu thì hiếm. Mỗi món quà là một trigger lắng nghe sự kiện `chain`.

```yaml
triggers:
  welcome-back:
    on: join
    conditions:
      - last_seen: "> 7d"
    actions:
      - type: message
        message: "<green>Welcome back, %player_name%! Here is a gift."
      - type: run_random
        triggers: [gift-coins, gift-key, gift-title]
        weights: [6, 3, 1]
  gift-coins:
    on: chain
    actions:
      - type: console_command
        command: "eco give %player_name% 500"
  gift-key:
    on: chain
    actions:
      - type: console_command
        command: "crate give %player_name% vote 1"
  gift-title:
    on: chain
    actions:
      - type: title
        title: "<light_purple>Lucky you!"
```

## Lời chào sau khi đăng nhập với mọi plugin đăng nhập, và server chỉ dành cho VIP

Mỗi nguồn đăng nhập có sự kiện riêng, nên trigger chọn nguồn mà nó tin cậy: [VeloAuth](trigger-events#veloauth-auth-success), [kiểm tra online mode của proxy](trigger-events#online-mode-auth-success), hoặc như bên dưới, [một plugin đăng nhập khác](trigger-events#external-auth-success). Sự kiện cuối cùng chào người chơi khi plugin đó báo một lượt đăng nhập: hãy thêm `velocityconduit auth %player% nlogin` (theo cú pháp placeholder của plugin đó) vào danh sách lệnh chạy sau khi đăng nhập của plugin. Liệt kê nhiều sự kiện trong `on` để phản hồi nhiều nguồn cùng lúc. Một trigger [server_connect](trigger-events#server-connect) chặn người không có quyền vào server `vip`.

```yaml
triggers:
  logged-in:
    on: external_auth_success
    actions:
      - type: title
        title: "<green>Welcome, %player_name%"
        subtitle: "<gray>Logged in with %auth_method%"
  vip-only:
    on: server_connect
    to: vip
    cancel: true
    conditions:
      - not:
          - permission: network.vip
    actions:
      - type: message
        message: "<red>%target_server% is for VIP players."
```
