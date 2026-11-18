# Ví dụ hoàn chỉnh

Các định nghĩa hoàn chỉnh để sao chép vào một file. Mỗi khối là một file trọn vẹn: đặt khối `commands:` vào thư mục commands và khối `triggers:` vào thư mục triggers, hoặc dán vào [Nhập](import-export). Mọi khối ở đây đều được chính bộ kiểm tra của plugin nạp thử, nên chúng hợp lệ đúng như đã viết.

## Lệnh chào mừng

Một [chuỗi hành động](command-types#sequence) chào người chơi bằng tiêu đề, chờ một chút rồi hướng dẫn việc cần làm.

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

## Chuyến làm quen lần đầu, tiếp tục ở trigger thứ hai

Trigger đầu chạy khi người chơi [vào lần đầu](trigger-events#first-join), sau đó khởi động `show-rules`, trigger nghe [sự kiện chain](trigger-events#chain). Xem [Chuỗi trigger](chains).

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

Chạy [vào giờ đã định](trigger-events#schedule), một lần cho cả proxy, và chỉ vào hai ngày trong tuần.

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

## Tin nhắn khi người chơi đổi server

Chỉ khi đi từ `lobby` sang `survival` hoặc `creative`, và tối đa mười giây một lần cho mỗi người chơi. Xem [server_switch](trigger-events#server-switch).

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

[Người chơi đăng nhập bằng VeloAuth](trigger-events#veloauth-auth-success) cần VeloAuth. Điều kiện [auth_method](conditions#auth-method) giới hạn ở đăng nhập bằng mật khẩu, và trigger chỉ chạy ở lần vào đầu tiên.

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

## Lời nhắc chỉ một số người chơi nhận

Mỗi mười phút, cho người chơi ở lobby chưa có quyền đánh dấu đã đọc luật. Nhóm `not` được mô tả trong [Điều kiện](conditions#group-not).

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

Một [biến](action-types#set-var) cho mỗi người chơi, cộng thêm mỗi lần vào mạng và hiển thị bằng `%var:visits%`; trigger thứ hai đọc nó bằng điều kiện [var](conditions#var). Biến được giữ trong `state.json` qua các lần khởi động lại.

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

Một [trigger theo lệnh](trigger-events#command) với `cancel: true` chặn `/spawn` và mọi `/warp …` trên server `arena`, kèm lời giải thích. Lệnh có đối số được client ký (như `/msg`) không chặn được; console sẽ báo một lần.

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

## Báo cho mọi người khi một server ngừng chạy

Cần bật `integrations.server-status` trong `config.yaml` (ví dụ `30s`). Cứ năm phút, một trigger toàn proxy kiểm tra [server_up](conditions#server-up-proxy) và thông báo khi `survival` không trả lời.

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

Hai [lối tắt tới server](command-types#server). Người chơi đã ở sẵn server đó sẽ được báo; nếu server đang tắt hoặc từ chối, họ được báo lý do bằng ngôn ngữ của họ.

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

Mỗi khi vào mạng, [tab list](action-types#tablist) hiện tên mạng và server người chơi đang ở. Từ 20:00 đến 23:00, cứ mười người thì có một người nhận thêm một bất ngờ nhỏ: điều kiện [time](conditions#time) và [chance](conditions#chance) quyết định.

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

## Đưa người chơi mới vào hướng dẫn, và bắt các lần bị kick

Lần đầu vào mạng, người chơi được [chuyển](action-types#connect) tới `tutorial`; nếu không được, `on_failure` báo lý do. Khi một server backend [kick](trigger-events#kicked) người chơi, trigger thứ hai cho họ biết đó là server nào và nó đã nói gì.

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

## Đề nghị resource pack, và giúp người chơi từ chối nó

Lần đầu vào mạng, người chơi được đề nghị [resource pack](action-types#resource-pack) của mạng. Một [trigger resource pack](trigger-events#resource-pack) chỉ phản ứng với `declined` và `failed`. Ở đây gói là tuỳ chọn; với `required: true`, người chơi từ chối sẽ bị ngắt kết nối và việc lưu cần xác nhận đặc quyền.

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

Hai [alias](command-types#alias). `/h` chuyển đối số tuỳ chọn của nó cho `/home` của server backend; `/l` chạy lệnh `/server lobby` của chính proxy. Cả hai chạy với tư cách người chơi, bằng quyền của chính họ.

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

Hai trigger toàn proxy với [server_registered](trigger-events#server-registered) và [server_unregistered](trigger-events#server-unregistered), cho các mạng có plugin thêm và gỡ server trong lúc proxy chạy.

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

Người chơi vắng mặt hơn một tuần ([last_seen](conditions#last-seen)) nhận một trong ba món quà, chọn bằng [run_random](action-types#run-random): coin là thường gặp nhất, danh hiệu thì hiếm. Mỗi món quà là một trigger nghe sự kiện `chain`.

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

## Lời chào khi đăng nhập cho mọi plugin đăng nhập, và server chỉ dành cho VIP

Mỗi nguồn đăng nhập có event riêng, nên trigger chọn nguồn mà nó tin: [VeloAuth](trigger-events#veloauth-auth-success), [kiểm tra online mode của proxy](trigger-events#online-mode-auth-success) hoặc, ở dưới, [plugin đăng nhập khác](trigger-events#external-auth-success). Event cuối chào người chơi khi plugin đó báo một lượt đăng nhập: thêm `velocityconduit auth %player% nlogin` (theo cú pháp placeholder của plugin đó) vào danh sách lệnh chạy sau khi đăng nhập của plugin. Liệt kê nhiều event trong `on` để phản ứng với nhiều nguồn. Một trigger [server_connect](trigger-events#server-connect) không cho người không có quyền vào `vip`.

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
