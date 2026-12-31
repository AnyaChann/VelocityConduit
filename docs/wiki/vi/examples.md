# Ví dụ hoàn chỉnh

Trang này cung cấp các mẫu cấu hình hoàn chỉnh để bạn có thể sao chép và sử dụng. Mỗi khối code tương ứng với một file riêng: đặt khối `commands:` trong thư mục `commands`, khối `triggers:` trong thư mục `triggers`, hoặc dùng chức năng [Nhập](import-export) của Weditor.

Tất cả ví dụ đều đã được chạy qua bộ kiểm tra cấu hình của plugin, nên bạn có thể sử dụng đúng theo nội dung được cung cấp.

## Lệnh chào mừng

Một lệnh [sequence](command-types#sequence) chào người chơi bằng tiêu đề, chờ một lát rồi hướng dẫn họ bắt đầu.

```yaml
commands:
  welcome:
    type: sequence
    command: /welcome
    actions:
      - type: title
        title: "<gold>Chào mừng %player_name%"
        subtitle: "<gray>đến với server"
      - type: sound
        sound: entity.player.levelup
      - delay: 2s
      - type: message
        message: "<gray>Nhập <white>/help</white> để bắt đầu."
```

## Mọi hiệu ứng trong một lệnh

Một [chuỗi hành động](command-types#sequence) lần lượt hiện tiêu đề, phát âm thanh, hiện chữ trên thanh hành động và [thanh boss](action-types#bossbar). Thời gian của tiêu đề tính bằng tick: 20 tick là một giây.

```yaml
commands:
  effects:
    type: sequence
    command: /effects
    actions:
      - type: title
        title: "<gold>Xin chào %player_name%"
        subtitle: "<gray>Tiêu đề và dòng phụ"
        fade-in: 10
        stay: 70
        fade-out: 20
      - type: sound
        sound: ui.toast.in
      - delay: 3s
      - type: actionbar
        message: "<aqua>Ping: %player_ping% ms"
      - type: bossbar
        message: "<yellow>Thanh boss, hiện trong 8 giây"
        color: yellow
        overlay: progress
        duration: 8s
```

## Một tiêu đề chuyển động

Một trigger [first_join](trigger-events#first-join) có tiêu đề mở ra từ giữa và lấp lánh, trong lúc lời chào tự gõ ở dòng phụ. Dòng đầu ghi `wait: false` nên cả hai chạy cùng lúc; xem [Hoạt ảnh](animations#nhieu-dong-cung-luc).

```yaml
triggers:
  big-welcome:
    on: first_join
    actions:
      - type: animation
        show: title
        text: "<gold><b>MẠNG CỦA TÔI</b></gold>"
        in: unfold
        in-time: 600ms
        while: shine
        stay: 3900ms
        wait: false
      - type: animation
        show: subtitle
        text: "<gray>Chào mừng <white>%player_name%</white>!"
        in: typewriter
        in-time: 900ms
        after: 600ms
        stay: 3s
```

## Đếm ngược cho mọi người

Lúc 19:55, một thanh boss đếm ngược năm phút và vơi dần. Sau đó một tiêu đề hiện cho mọi người đang online. [Hoạt ảnh](action-types#animation) trong trigger chạy theo [giờ đã định](trigger-events#schedule) luôn dành cho mọi người.

```yaml
triggers:
  tournament:
    on: schedule
    at: "19:55"
    actions:
      - type: animation
        show: bossbar
        text: "<yellow>Giải đấu bắt đầu sau <b><count></b>"
        color: yellow
        progress: drain
        in: none
        stay: 5m
        out: none
      - type: animation
        show: title
        text: "<gold><b>GIẢI ĐẤU</b></gold>"
        in: unfold
        while: shine
        stay: 4s
```

## Một lệnh cho nhân viên, chạy hai lệnh khác

Lệnh kiểu [console_command](command-types#console-command) chạy các bước theo thứ tự: bước đầu do console chạy trên proxy, bước sau do chính người chơi chạy trên server của họ. Bước của console có toàn quyền, nên hãy đặt một quyền chỉ nhân viên mới có.

```yaml
commands:
  bring:
    type: console_command
    command: /bring [playerName:player] [serverName:word]
    permission: network.staff
    to-run:
      1:
        executes-on: console
        runs-on: velocity
        command: "send %playerName% %serverName%"
      2:
        executes-on: player
        runs-on: backend
        command: "/say %playerName% đang được chuyển tới %serverName%"
```

## Hướng dẫn cho người mới, tiếp nối bằng trigger thứ hai

Trigger đầu tiên chạy khi người chơi [vào mạng lần đầu](trigger-events#first-join), sau đó khởi chạy `show-rules`, một trigger lắng nghe [sự kiện chain](trigger-events#chain). Xem [Chuỗi trigger](chains).

```yaml
triggers:
  welcome-tour:
    on: first_join
    actions:
      - type: title
        title: "<gold>Chào mừng %player_name%"
      - delay: 3s
    then: [show-rules]
  show-rules:
    on: chain
    actions:
      - type: message
        message: "<white>Vui lòng đọc nội quy bằng lệnh /rules."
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
        message: "<red>Máy chủ sẽ khởi động lại sau 5 phút."
      - delay: 5m
      - type: broadcast
        message: "<red>Đang khởi động lại server."
```

## Thông báo khi người chơi chuyển server

Chỉ kích hoạt khi người chơi chuyển từ `lobby` sang `survival` hoặc `creative`. Với mỗi người chơi, trigger chỉ có thể chạy một lần trong mỗi khoảng thời gian 10 giây. Xem [server_switch](trigger-events#server-switch).

```yaml
triggers:
  switch-notice:
    on: server_switch
    from: lobby
    to: [survival, creative]
    cooldown: 10s
    actions:
      - type: actionbar
        message: "<aqua>Bạn đang ở %server_name%"
```

## Lời chào sau khi đăng nhập VeloAuth

Sự kiện [Người chơi đăng nhập bằng VeloAuth](trigger-events#veloauth-auth-success) cần có VeloAuth. Điều kiện [auth_method](conditions#auth-method) chỉ nhận lượt đăng nhập hoặc đăng ký bằng mật khẩu (`offline` khi VeloAuth được theo dõi qua auth server, giá trị này gồm cả trường hợp còn phiên), và trigger chỉ chạy ở lần vào mạng đầu tiên.

```yaml
triggers:
  login-welcome:
    on: veloauth_auth_success
    conditions:
      - auth_method: [login, register, offline]
      - first_join: true
    actions:
      - type: title
        title: "<gold>Chào mừng %player_name%"
        subtitle: "<gray>Đăng nhập bằng %auth_method%"
```

## Lời nhắc chỉ gửi cho một số người chơi

Cứ mỗi 10 phút, trigger kiểm tra những người chơi đang ở `lobby` và gửi lời nhắc cho những ai chưa có quyền xác nhận đã đọc nội quy. Nhóm `not` được mô tả trong [Điều kiện](conditions#group-not).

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
        message: "<aqua>Nhập /rules để đọc nội quy server"
```

## Chạy ngay khi người chơi đủ điều kiện

Không có sự kiện nào ứng với "khi người chơi đang ở `survival` và có quyền VIP", vì họ có thể nhận quyền rất lâu sau khi vào mạng. [conditions_met](trigger-events#conditions-met) chờ chính các điều kiện đó. Trigger chạy một lần khi điều kiện trở thành đúng, hoặc ngay sau khi người chơi vào mạng nếu điều kiện đã đúng sẵn; `once: true` giới hạn mỗi người chơi chỉ một lần duy nhất.

```yaml
triggers:
  vip-gift:
    on: conditions_met
    once: true
    conditions:
      - server: survival
      - permission: network.vip
    actions:
      - type: message
        message: "<gold>Cảm ơn bạn đã ủng hộ VIP! Đây là quà của bạn."
      - type: console_command
        command: "alert %player_name% vừa trở thành VIP"
```

## Đếm số lần người chơi truy cập server

Ví dụ này dùng một [biến](action-types#set-var) riêng cho từng người chơi. Mỗi lần người chơi vào mạng, giá trị biến tăng thêm 1 và có thể hiển thị bằng `%var:visits%`. Trigger thứ hai sử dụng điều kiện [var](conditions#var) để kiểm tra giá trị đó.

Các biến vẫn được giữ sau khi proxy khởi động lại.

```yaml
triggers:
  visit-counter:
    on: join
    actions:
      - type: set_var
        name: visits
        op: add
      - type: message
        message: "<gray>Chào mừng trở lại! Đây là lần truy cập thứ %var:visits% của bạn."
  tenth-visit:
    on: join
    conditions:
      - var: "visits = 10"
    actions:
      - type: title
        title: "<gold>Cảm ơn bạn đã ghé thăm 10 lần!"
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
        message: "<red>Lệnh /%command% đã bị vô hiệu hoá tại arena."
```

## Báo cho mọi người khi một server ngừng hoạt động

Ví dụ này yêu cầu bật tích hợp `integrations.server-status` trong `config.yaml` (chẳng hạn đặt chu kỳ kiểm tra là `30s`). Cứ mỗi 5 phút, một trigger áp dụng trên toàn proxy sẽ kiểm tra điều kiện [server_up](conditions#server-up-proxy). Nếu server `survival` không phản hồi, trigger sẽ gửi thông báo.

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
        message: "<red>Máy chủ Survival không phản hồi. Chúng tôi đang kiểm tra."
```

## Lối tắt tới server: /lobby và /survival

Đây là hai [lệnh chuyển nhanh đến server](command-types#server). Nếu người chơi đã ở server đích, plugin sẽ thông báo để họ biết. Nếu server không hoạt động hoặc từ chối kết nối, plugin sẽ hiển thị lý do bằng ngôn ngữ của người chơi.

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
    message: "<green>Chào mừng %player_name% đến với Survival!"
```

## Một lệnh, nhiều cách gõ

`/warp` gõ một mình thì liệt kê các nơi, `/warp shop` đưa người chơi tới đó sau ba giây chờ, còn `/warp shop Alex` chỉ dành cho nhân viên. Mỗi mục dưới [`usages`](commands#nhieu-cach-go) được thử từ trên xuống; game gợi ý các nơi ngay khi người chơi gõ. `/warp help` là một lệnh con.

```yaml
commands:
  warp:
    command: /warp
    actions:
      - type: message
        message: "<gray>Các nơi: <white>shop, arena, mine"
    usages:
      - arguments: "[place:choice(shop,arena,mine)]"
        warmup: 3s
        actions:
          - type: connect
            server: "%place%"
      - arguments: "[place:choice(shop,arena,mine)] [who:player]"
        permission: network.staff
        actions:
          - type: message
            message: "<gray>Bạn hỏi về %who% ở %place%."
    subcommands:
      help:
        aliases: [h]
        actions:
          - type: message
            message: "<gray>Gõ /warp và tên một nơi."
```

## Để người chơi tự tắt một thứ

`/greetings` bật và tắt một biến của người chơi, còn trigger thì hỏi biến đó. Biến có giá trị `on` hoặc `off`.

```yaml
commands:
  greetings:
    type: toggle
    command: /greetings
    variable: greetings
    starts_on: true
    message_on: "<green>Bạn sẽ được chào."
    message_off: "<gray>Không chào nữa."
triggers:
  greeting:
    on: join
    conditions:
      - not:
          - var: "greetings = off"
    actions:
      - type: title
        title: "<gold>Chào mừng, %player_name%"
```

## Danh sách người chơi (tab list) và phần thưởng bất ngờ buổi tối

Mỗi khi vào mạng, [tab list](action-types#tablist) hiển thị tên mạng và server người chơi đang ở. Từ 20:00 đến 23:00, cứ khoảng mười người thì có một người nhận thêm một bất ngờ nhỏ, do điều kiện [time](conditions#time) và [chance](conditions#chance) quyết định.

```yaml
triggers:
  network-tablist:
    on: [join, server_switch]
    actions:
      - type: tablist
        header: "<gold><bold>Mạng server của tôi"
        footer: "<gray>Bạn đang ở %server_name% · %time%"
  evening-surprise:
    on: join
    cooldown: 1d
    conditions:
      - time: "20:00-23:00"
      - chance: 10%
    actions:
      - type: title
        title: "<light_purple>Buổi tối may mắn!"
        subtitle: "<gray>Kết quả ngẫu nhiên: %random:1-100%"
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
        message: "<red>Khu hướng dẫn hiện không khả dụng: %failure_reason%"
  kicked-notice:
    on: kicked
    actions:
      - type: message
        message: "<red>%kicked_from% đã ngắt kết nối bạn: <gray>%kick_reason%"
```

## Gửi resource pack và xử lý khi người chơi từ chối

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
        prompt: "<gold>Gói tài nguyên này bổ sung các vật phẩm riêng của server"
  pack-declined:
    on: resource_pack
    pack_status: [declined, failed]
    actions:
      - type: message
        message: "<yellow>Nếu không có gói tài nguyên, một số vật phẩm có thể hiển thị không đúng. Hãy vào lại để tải gói."
```

## Alias ngắn: /h và /l

Đây là hai [lệnh bí danh (alias)](command-types#alias). `/h` chuyển đối số tuỳ chọn cho lệnh `/home` trên server backend; `/l` thực thi lệnh `/server lobby` của proxy. Cả hai đều chạy dưới quyền của chính người chơi, không dùng quyền console.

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

## Thông báo cho đội ngũ quản trị khi server được thêm hoặc gỡ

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
        message: "<green>Chào mừng trở lại, %player_name%! Đây là một món quà dành cho bạn."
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
        title: "<light_purple>Bạn thật may mắn!"
```

## Lời chào sau khi đăng nhập với mọi plugin đăng nhập, và server chỉ dành cho VIP

Mỗi nguồn đăng nhập có sự kiện riêng, nên trigger chọn nguồn mà nó tin cậy: [VeloAuth](trigger-events#veloauth-auth-success), [kiểm tra online mode của proxy](trigger-events#online-mode-auth-success), hoặc như bên dưới, [một plugin đăng nhập khác](trigger-events#external-auth-success). Sự kiện cuối cùng chào người chơi khi plugin đó báo một lượt đăng nhập: hãy thêm `velocityconduit auth %player% nlogin` (theo cú pháp placeholder của plugin đó) vào danh sách lệnh chạy sau khi đăng nhập của plugin. Liệt kê nhiều sự kiện trong `on` để phản hồi nhiều nguồn cùng lúc. Một trigger [server_connect](trigger-events#server-connect) chặn người không có quyền vào server `vip`.

```yaml
triggers:
  logged-in:
    on: external_auth_success
    actions:
      - type: title
        title: "<green>Chào mừng, %player_name%!"
        subtitle: "<gray>Đăng nhập bằng %auth_method%"
  vip-only:
    on: server_connect
    to: vip
    cancel: true
    conditions:
      - not:
          - permission: network.vip
    actions:
      - type: message
        message: "<red>%target_server% chỉ dành cho người chơi VIP."
```

## Nhiều sảnh, và đường về khi một server dừng

`/lobby` đưa người chơi tới sảnh [ít người nhất](command-types#server) trong ba sảnh; sảnh nào đang tắt hoặc đã đầy thì được bỏ qua. Khi server mà người chơi đang ở [dừng lại](trigger-events#server-stopped), trigger chuyển họ về sảnh trước khi Velocity ngắt kết nối, và tin nhắn đến khi họ đã ở đó. Hãy để `enable-status` bật trong `server.properties` của các server: nhờ vậy mới phân biệt được server dừng với người chơi bị đuổi.

```yaml
commands:
  lobby:
    type: server
    command: /lobby
    aliases: [hub]
    server: [lobby-1, lobby-2, lobby-3]
    pick: fewest
```

```yaml
triggers:
  back-to-lobby:
    on: server_stopped
    actions:
      - type: connect
        server: [lobby-1, lobby-2, lobby-3]
        pick: fewest
      - type: message
        message: "<yellow>%stopped_server% đã dừng. Bạn đang ở sảnh."
```

## Quà mỗi ngày theo xác suất

`/daily` dùng được một lần mỗi ngày. [Ngẫu nhiên](action-types#random) rút một trong ba danh sách hành động: cứ mười người thì sáu người nhận coin, ba người nhận chìa khoá và một người nhận món hiếm. Quà được trao bằng một [lệnh trên server](action-types#server-command) mà người chơi đang ở, nên VelocityConduit cũng phải có trong thư mục `plugins` của server đó. Món hiếm được [ghi vào một file](action-types#log): `logs/gifts.log`.

```yaml
commands:
  daily:
    command: /daily
    cooldown: 1d
    actions:
      - type: random
        branches:
          - weight: 6
            actions:
              - type: server_command
                command: "eco give %player_name% 500"
              - type: message
                message: "<green>Bạn nhận 500 coin. Hẹn gặp lại ngày mai!"
          - weight: 3
            actions:
              - type: server_command
                command: "crate give %player_name% vote 1"
              - type: message
                message: "<aqua>Một chìa khoá cho rương vote!"
          - weight: 1
            actions:
              - type: server_command
                command: "give %player_name% netherite_ingot 1"
              - type: broadcast
                message: "<light_purple>%player_name% vừa rút được món quà hiếm của ngày!"
              - type: log
                message: "%player_name% drew the rare gift on %server_name%"
                file: gifts
```

## Mỗi hạng một lời chào

[Rẽ nhánh](action-types#choose) đi qua các nhánh từ trên xuống và chạy nhánh đầu tiên có điều kiện đúng; `else` dành cho những người còn lại. Một trigger là đủ, thay vì ba trigger phải loại trừ lẫn nhau.

```yaml
triggers:
  greet-by-rank:
    on: join
    actions:
      - type: choose
        branches:
          - if:
              - permission: network.staff
            actions:
              - type: message
                message: "<aqua>Chúc ca trực vui vẻ, %player_name%."
          - if:
              - permission: network.vip
            actions:
              - type: title
                title: "<gold>Mừng bạn trở lại, %player_name%"
              - type: broadcast
                message: "<gold>%player_name% (VIP) đã vào!"
        else:
          - type: message
            message: "<gray>Xin chào, %player_name%."
```

## Gọi đội ngũ hỗ trợ

[Với từng người chơi](action-types#for-each) chạy các hành động bên trong một lần cho mỗi nhân viên đang online, dù họ ở server nào. Bên trong, `%player_name%` là nhân viên đó, còn `%started_by%` là người đã gọi. Bấm vào tin nhắn là tới chỗ người gọi. Mỗi lần gọi cũng được ghi vào `logs/help.log`.

```yaml
commands:
  helpme:
    command: /helpme [reason:greedy_string]
    cooldown: 1m
    actions:
      - type: for_each
        players: "permission:network.staff"
        actions:
          - type: message
            message: "<yellow>%started_by% cần giúp: <white>%reason%</white> <click:run_command:'/server %server_name%'><aqua>[%server_name%]</aqua></click>"
          - type: sound
            sound: block.note_block.bell
      - type: log
        message: "%player_name% on %server_name%: %reason%"
        file: help
      - type: message
        message: "<gray>Đã báo cho đội ngũ hỗ trợ."
```

## Tới nơi rồi mới nhận quà

`/starter` đưa người chơi tới `survival` rồi trao bộ đồ ở đó. [Chờ tới khi](action-types#wait-for) giữ danh sách lại cho tới khi người chơi đã đến nơi; quá 30 giây thì `otherwise` chạy và phần sau thì không. Hai hành động đầu có điều kiện riêng (`if`), và [dừng](action-types#stop) kết thúc lệnh: ai đã nhận rồi thì không đi tiếp.

```yaml
commands:
  starter:
    command: /starter
    actions:
      - type: message
        message: "<red>Bạn đã nhận bộ đồ khởi đầu rồi."
        if:
          - var: "starter = yes"
      - type: stop
        if:
          - var: "starter = yes"
      - type: connect
        server: survival
      - type: wait_for
        until:
          - server: survival
        within: 30s
        otherwise:
          - type: message
            message: "<red>Survival không trả lời. Hãy thử lại sau."
      - type: server_command
        server: survival
        command: "give %player_name% iron_pickaxe 1"
      - type: set_var
        name: starter
        value: "yes"
      - type: message
        message: "<green>Cúp đã nằm trong túi đồ. Chơi vui nhé!"
```

## Server sự kiện chỉ mở một buổi tối

`/event open` cho proxy biết thêm một server và [lặp lại](action-types#repeat) lời mời năm lần, mỗi lần cách nhau một phút. `/event close` đưa mọi người về và cho proxy [quên server đó](action-types#remove-server). Không phải ghi gì vào `velocity.toml`.

```yaml
commands:
  event:
    command: /event
    permission: network.staff
    actions:
      - type: message
        message: "<gray>/event open, /event close"
    subcommands:
      open:
        actions:
          - type: add_server
            name: event
            address: "10.0.0.5:25566"
          - type: repeat
            times: 5
            every: 1m
            actions:
              - type: broadcast
                message: "<gold>Sự kiện đã mở! <click:run_command:'/server event'><aqua>[Tham gia]</aqua></click> <gray>Còn nhắc %turns_left% lần nữa."
      close:
        confirm: 15s
        actions:
          - type: for_each
            players: "server:event"
            actions:
              - type: connect
                server: lobby
              - type: message
                message: "<yellow>Sự kiện đã kết thúc. Cảm ơn bạn đã tham gia!"
          - delay: 5s
          - type: remove_server
            name: event
```

## Đếm lượt vote của cả mạng

[Đặt biến của mạng](action-types#set-global) giữ một con số chung cho mọi người, kể cả khi proxy khởi động lại. Mọi nội dung đều hiện được nó bằng `%global:votes%`.

```yaml
triggers:
  count-votes:
    on: nuvotifier_vote
    actions:
      - type: set_global
        name: votes
        op: add
      - type: broadcast
        message: "<green>%vote_player% đã vote. Tổng cộng <white>%global:votes%</white> lượt!"
```

## Màn hình yên tĩnh

`/quiet` dọn những gì đang nằm trên màn hình của người chơi: [khung chat](action-types#clear-chat), [các thanh boss](action-types#clear-bossbar), tiêu đề và [âm thanh](action-types#stop-sound).

```yaml
commands:
  quiet:
    command: /quiet
    actions:
      - type: clear_chat
      - type: clear_bossbar
      - type: clear_title
      - type: stop_sound
```

## Liên kết trong menu tạm dừng và từ gợi ý trong chat

Khi người chơi vào, menu tạm dừng của họ có [các liên kết của bạn](action-types#server-links) (Minecraft 1.21 trở lên) và khung chat gợi ý [vài từ](action-types#suggestions) khi nhấn Tab (1.19.1 trở lên). Người dùng bản game cũ hơn không thấy gì khác.

```yaml
triggers:
  extras:
    on: join
    actions:
      - type: server_links
        links:
          - "website | https://example.com"
          - "<aqua>Discord của chúng tôi | https://example.com/discord"
      - type: suggestions
        words: [":heart:", ":star:", "gg"]
        op: add
```

## Sang mạng khác kèm lời nhắn, và menu của plugin khác

`/partner` đặt một [cookie](action-types#set-cookie) vào game của người chơi rồi [chuyển](action-types#transfer) họ đi; mạng bên kia đọc được họ từ đâu tới (Minecraft 1.20.5 trở lên). `/menu` gửi một [thông điệp plugin](action-types#plugin-message) tới server mà người chơi đang ở: kênh và dữ liệu là những gì plugin ở đó cần.

```yaml
commands:
  partner:
    command: /partner
    confirm: 15s
    actions:
      - type: set_cookie
        key: "mynetwork:origin"
        value: "%server_name%"
      - type: transfer
        host: play.example.net
        port: 25565
  menu:
    command: /menu
    actions:
      - type: plugin_message
        channel: "myplugin:main"
        data:
          - open-menu
          - "%player_name%"
```

## Điều mà mạng khác, một plugin hay một lệnh để lại

Phía bên kia của ví dụ trên. [cookie](trigger-events#cookie) đọc lời nhắn khi có người vào, còn [transferred](trigger-events#transferred) chào những ai đến từ một địa chỉ khác. [plugin_message](trigger-events#plugin-message) nghe một plugin trên server, và [command_done](trigger-events#command-done) chạy sau một lệnh, ở đây là khi một server đã lo việc đó.

```yaml
triggers:
  back-where-they-were:
    on: cookie
    cookie: "mynetwork:origin"
    conditions:
      - compare: "%cookie_value% = survival"
    actions:
      - type: connect
        server: survival
  from-afar:
    on: transferred
    actions:
      - type: message
        message: "<green>Chào mừng bạn đến đây, %player_name%!"
  arena-won:
    on: plugin_message
    channel: "myplugin:events"
    conditions:
      - compare: "%plugin_data_1% = arena_won"
    actions:
      - type: broadcast
        message: "<gold>%player_name% đã thắng ở %plugin_data_2%!"
  after-the-vote:
    on: command_done
    commands: [vote]
    conditions:
      - compare: "%command_result% = server"
    actions:
      - type: message
        message: "<gray>Cảm ơn bạn đã ủng hộ!"
```
