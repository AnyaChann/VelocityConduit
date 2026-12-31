# Lệnh: đi sâu hơn

Một lệnh nói ba điều: ai được dùng, gõ được những gì, và chuyện gì xảy ra. Lệnh có `actions` thì không cần `type`; các [loại lệnh](command-types) khác là cách viết ngắn cho một việc.

```yaml
commands:
  warp:
    command: /warp
    actions:
      - type: message
        message: "<gray>Các nơi: <white>shop, arena"
```

## Gõ được những gì

Mỗi đối số viết là `[tên:loại]`. Điều người chơi đã gõ là `%tên%` trong mọi văn bản và hành động bên dưới. Game gợi ý những gì hợp lệ ngay khi họ gõ.

| Loại | Nhận gì |
|---|---|
| `word` | một từ |
| `string` | một từ, hoặc một đoạn trong dấu ngoặc kép |
| `greedy_string` | phần còn lại của dòng; chỉ đứng cuối cùng |
| `player` | người chơi đang trực tuyến |
| `known_player` | người chơi đã từng vào, trực tuyến hay không |
| `server` | một server của mạng |
| `number` | số nguyên; `number(1-60)` đặt khoảng |
| `decimal` | số, có thể có phần lẻ; cũng đặt được khoảng |
| `duration` | khoảng thời gian, ví dụ `30s`, `10m` hoặc `2h` |
| `yes_no` | có hoặc không |
| `choice(shop,arena)` | một trong các từ bạn nêu |

- `[page:number?]` có thể bỏ trống. `[page:number=1]` cũng vậy, và khi đó là `1`. Chỉ những đối số cuối mới bỏ trống được.
- Trong Weditor, mỗi đối số là một hàng dưới **Lệnh**: tên, loại, và có thể bỏ trống hay không.

## Nhiều cách gõ

`usages` chứa những cách gõ khác của cùng một lệnh. Mỗi cách có `arguments` và `actions` riêng; phần nằm ngay dưới lệnh là việc xảy ra khi chỉ gõ tên lệnh.

```yaml
commands:
  warp:
    command: /warp
    actions:
      - type: message
        message: "<gray>Các nơi: <white>shop, arena"
    usages:
      - arguments: "[place:choice(shop,arena)]"
        actions:
          - type: connect
            server: "%place%"
      - arguments: "[place:choice(shop,arena)] [who:player]"
        permission: network.staff
        actions:
          - type: message
            message: "<gray>Bạn hỏi về %who%."
```

- Cách nào khớp với điều đã gõ thì chạy. Khi một từ hợp với nhiều loại, loại chính xác nhất nhận nó: lựa chọn trước số, số trước người chơi, từ bất kỳ sau cùng.
- Hai cách không thể phân biệt được là một lỗi, và lỗi nêu tên cả hai.
- Mỗi cách gõ có thể có `permission`, `conditions`, `cooldown`, `confirm` và các thiết lập khác bên dưới của riêng nó. Của lệnh được xét trước: người chơi cần cả hai quyền.
- Trong Weditor, chọn **Các cách gõ khác** trong **Tuỳ chọn khác**. Mỗi cách là một nhánh của đường sáng. **Chạy thử** cho biết cách nào nhận dòng vừa gõ, và vì sao các cách kia không nhận.

## Lệnh con

`subcommands` là những lệnh riêng nằm dưới một lệnh, sâu tới tám cấp. Mỗi lệnh con mang tên của khoá và có mọi thứ một lệnh có: loại hoặc `actions`, `aliases`, `usages` và lệnh con của nó.

```yaml
commands:
  shop:
    command: /shop
    subcommands:
      sell:
        aliases: [s]
        actions:
          - type: message
            message: "<gray>Hãy cầm món bạn muốn bán."
      admin:
        permission: network.admin
        subcommands:
          close:
            confirm: 15s
            actions:
              - type: broadcast
                message: "<red>Cửa hàng đã đóng."
```

- `/shop admin close` chạy lệnh cuối cùng. Chỉ khi lệnh con nhận đối số mới cần dòng `command`: `command: /sell [amount:number]`.
- Mỗi lệnh con có quyền riêng; quyền của lệnh bên trên không tính cho nó.
- Lệnh chỉ chứa lệnh con thì tự nó không làm gì. Người chơi gõ nó sẽ đọc được cách dùng.

## Trước khi chạy

| Trường | Tác dụng |
|---|---|
| `conditions` | điều người chơi phải thoả, dùng cùng các [điều kiện](conditions) như trigger; `refused` là câu họ đọc khi không thoả |
| `cooldown` | cùng một người chơi phải đợi bao lâu mới dùng lại được |
| `once`, `max_times` | một lần cho mỗi người chơi, hoặc chừng ấy lần tất cả |
| `confirm: 15s` | hỏi "chắc chắn chứ?" trước; người chơi có chừng ấy thời gian để bấm hoặc gõ lại |
| `warmup: 3s` | chờ trước đã; sang server khác thì thôi |
| `missing` | câu người chơi đọc khi gõ thiếu. `true` cho xem cách gõ; trong lời của bạn, `%usage%` là cách gõ đó |

Chỉ lần chạy đã bắt đầu mới tính vào `once`, `max_times` và `cooldown`.

## Khi một hành động thất bại

`on_failure` chứa các hành động cho lúc một việc không làm được, ví dụ server đang tắt; `on_error` cho lúc một hành động gặp lỗi. Chúng giống như ở [trigger](trigger-events) và dùng được `%failure_reason%`.

## Các cách viết ngắn

| Loại | Dùng để |
|---|---|
| [list](command-types#list) | xem ai đang trực tuyến, theo trang: tất cả, một server, hoặc những người có một quyền |
| [find](command-types#find) | xem một người đang ở server nào |
| [reply](command-types#reply) | `/r`: trả lời tin nhắn riêng gần nhất |
| [toggle](command-types#toggle) | bật và tắt một biến của người chơi; trigger có thể hỏi biến đó |
| [block](command-types#block) | ẩn một lệnh của mạng với những ai không có quyền |

`block` ẩn lệnh ghi ở dòng `command:`; tên của chính định nghĩa không quan trọng. Lệnh đó có thể vẫn còn trong gợi ý của người đang trực tuyến cho tới khi họ sang server khác. Trên Velocity 3.3.0 lệnh chỉ biến mất khỏi gợi ý chứ vẫn chạy; muốn chặn được thì cần 3.4.0 trở lên.
