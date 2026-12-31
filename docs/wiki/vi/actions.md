# Hành động: đi sâu hơn

Các hành động chạy từ trên xuống dưới. Trang này nói về mọi thứ không phải là hành động này nối tiếp hành động kia: ai nhận hành động, khi nào nó bị bỏ qua, và danh sách nằm trong danh sách. Mọi [loại hành động](action-types) đều có trong phần tra cứu.

## Ai nhận: `to`

Một hành động dành cho người đã gõ lệnh, hoặc người mà trigger đang chạy cho. `to` đưa nó cho người khác:

```yaml
commands:
  restart:
    command: /restartsoon
    permission: network.admin
    actions:
      - type: title
        to: everyone
        title: "<red>Khởi động lại sau 5 phút"
      - type: sound
        to: "permission:network.staff"
        sound: block.note_block.bell
```

| `to` | Ai |
|---|---|
| `player` | người chơi mà nó đang chạy cho; giống như không có `to` |
| `server` | mọi người trên server của người chơi đó |
| `server:lobby` | mọi người trên server `lobby` |
| `everyone` | mọi người trong mạng |
| `permission:network.vip` | mọi người có quyền đó |
| `%friend%` | người chơi có tên nằm trong một đối số hoặc một biến |

- Văn bản vẫn nói về người mà nó đang chạy cho: `%player_name%` là tên của họ, dù ai đọc. Muốn mỗi người đọc thấy tên của chính mình, hãy dùng [cho từng người chơi](#cho-tung-nguoi-choi).
- Trigger theo lịch hoặc của cả proxy không có người chơi nào, nên ở đó `to` phải nêu rõ là ai: `everyone`, `server:lobby` hoặc `permission:…`.
- Việc đưa người khác sang server, đuổi họ hoặc gõ lệnh thay họ cần được xác nhận một lần trong console của proxy khi bạn áp dụng, giống như `console_command`.

## Chỉ khi: `if`

Mỗi hành động và mỗi quãng nghỉ có thể có `if` với các [điều kiện](conditions). Khi chúng không đúng, riêng cái đó bị bỏ qua và cái tiếp theo vẫn chạy.

```yaml
triggers:
  hello:
    on: join
    actions:
      - type: message
        message: "<green>Chào mừng, %player_name%!"
      - type: message
        if:
          - permission: network.staff
        message: "<gray>Kênh của ban quản trị đang mở."
```

Trong Weditor, hãy mở một hành động: **Cho ai** và **Chỉ khi** nằm dưới các trường của nó. Khi đã đặt, cả hai hiện ngay trên hàng.

## Một trong nhiều

`choose` chạy nhánh đầu tiên có điều kiện đúng, và chạy `else` khi không nhánh nào đúng. `random` mỗi lần rút một nhánh; `weight` là 9 thì trúng nhiều gấp chín lần `weight` là 1.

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
                message: "<aqua>%player_name% vào ca trực."
          - if:
              - permission: network.vip
            actions:
              - type: broadcast
                message: "<gold>%player_name% đã tới!"
        else:
          - type: message
            message: "<gray>Mừng bạn trở lại."
```

Những gì đứng sau `choose` hoặc `random` trong danh sách sẽ chạy khi nhánh đó xong, dù là nhánh nào.

## Lặp lại

`repeat` chạy `actions` của nó đủ số lần trong `times`, hoặc chừng nào điều kiện trong `while` còn đúng, hoặc mãi mãi khi không có cả hai.

```yaml
commands:
  countdown:
    command: /countdown [seconds:number(1-60)]
    actions:
      - type: repeat
        times: "%seconds%"
        every: 1s
        actions:
          - type: title
            title: "<gold>%turns_left%"
            fade-in: 0
            fade-out: 0
      - type: title
        title: "<green>Bắt đầu!"
```

- `every` là quãng nghỉ giữa hai vòng. `%turn%` đếm lên từ 1, còn `%turns_left%` đếm xuống tới 0.
- `while` được xét trước mỗi vòng.
- Một `repeat` mãi mãi mất ít nhất 50 ms cho mỗi vòng, đúng một nhịp của game, nên không thể làm nghẽn proxy.
- Nó dừng khi người chơi rời đi, khi bạn sửa hoặc tắt lệnh hay trigger chứa nó, hoặc khi bấm **Dừng** ở trang [Lần chạy](editor).

## Cho từng người chơi

`for_each` chạy các hành động của nó một lần cho mỗi người chơi được nêu, như thể chính họ đã bắt đầu: tên, server, quyền và biến đều là của họ. `%started_by%` là người đã bắt đầu thật.

```yaml
commands:
  callall:
    command: /callall
    permission: network.staff
    actions:
      - type: for_each
        players: everyone
        matching:
          - not:
              - server: event
        actions:
          - type: message
            message: "<yellow>%player_name% ơi, %started_by% đang chờ bạn. Bạn đang ở %server_name%."
```

- `players` nhận những gì `to` nhận. `matching` bỏ qua những người không thoả điều kiện.
- Tất cả bắt đầu cùng lúc; có `every: 1s` thì lần lượt từng người.
- Khi mọi người chỉ cần nhận cùng một thứ, `to` ngắn hơn.

## Chờ một điều gì đó

`delay` chờ một khoảng thời gian. `wait_for` chờ tới khi điều kiện đúng:

```yaml
commands:
  starter:
    command: /starter
    actions:
      - type: connect
        server: survival
      - type: wait_for
        until:
          - server: survival
        within: 20s
        otherwise:
          - type: message
            message: "<red>Lâu quá rồi. Bạn thử lại nhé."
      - type: message
        message: "<green>Bạn đã tới nơi!"
```

Không có `within` thì nó chờ chừng nào người chơi còn trực tuyến. Khi hết giờ, `otherwise` chạy và danh sách kết thúc ở đó.

Những hành động cần một lúc mới xong, như `connect` hoặc `server_command`, có thể có `wait: true`: khi đó hành động tiếp theo chỉ bắt đầu khi chúng đã xong.

## Dừng lại

`stop` kết thúc tất cả: không gì đứng sau nó chạy nữa. Bên trong một `repeat`, `what: repeat` chỉ kết thúc việc lặp, còn `what: turn` sang luôn vòng tiếp theo.

## Giá trị chung cho cả mạng

`set_var` giữ một điều cho một người chơi. `set_global` giữ cho cả mạng, kể cả khi khởi động lại, và `%global:tên%` hiện nó trong mọi văn bản:

```yaml
triggers:
  count-joins:
    on: first_join
    actions:
      - type: set_global
        name: players_ever
        op: add
        value: 1
      - type: broadcast
        message: "<yellow>%player_name% là người thứ %global:players_ever%!"
```

## Lệnh trên một server

`console_command` chạy trong console của proxy. `server_command` chạy trong console của một server phía sau, kể cả khi server đó không có ai:

```yaml
commands:
  reward:
    command: /reward
    once: true
    actions:
      - type: server_command
        server: survival
        command: "give %player_name% diamond 3"
```

Không có `server` thì đó là server người chơi đang ở. Cách chuẩn bị:

1. Đặt chính file jar VelocityConduit này vào thư mục `plugins` của server đó rồi khởi động lại nó. Dùng được trên Paper, Folia, Spigot 1.19 trở lên và các bản phát triển từ chúng. Không cần mở cổng, không cần mật khẩu.
2. Với `player-info-forwarding-mode = "modern"` thì vậy là xong: hai bên đã có chung khoá của nó.
3. Nếu không, gõ `vcserver key` trong console của server, rồi gõ dòng nó trả lời vào console của proxy.

`/velocityconduit pair` cho biết với từng server là đã gửi lệnh tới được chưa. Proxy phải là Velocity 3.4.0 trở lên.

- Khi một lệnh thất bại, `on_failure` chạy, và `%failure_reason%` nói server đã trả lời gì.
- `allow` trong `plugins/VelocityConduit/config.yml` trên server có thể giới hạn proxy vào một số lệnh, ví dụ `[give, "lp user"]`.
- Những gì người chơi gõ không thể thêm từ vào lệnh, giống như trong console của proxy.

## Ghi lại

`log` ghi một dòng vào console của proxy, hoặc với `file: help` thì vào `logs/help.log` trong thư mục của plugin, kèm ngày giờ. Một file được bắt đầu lại khi tới 10 MB; file trước đó vẫn được giữ.
