# Chuỗi trigger

Một trigger có thể kích hoạt trigger khác cho cùng một người chơi. Ví dụ, khi người chơi vào server, chuyển sang server khác hoặc đến thời điểm đã hẹn, sự kiện đó có thể làm nhiều trigger chạy nối tiếp nhau. Toàn bộ các lần kích hoạt có liên quan như vậy được gọi là một **chuỗi trigger** (chain).

## Hai cách khởi chạy một trigger

- `then: [tên, …]` chạy các trigger được liệt kê sau khi trigger hiện tại hoàn tất toàn bộ hành động, bao gồm cả những khoảng chờ (`delay`).
- Hành động `- type: run_trigger` ([Khởi chạy một trigger](action-types#run-trigger)) bắt đầu trigger được chỉ định ngay tại bước đó, không chờ trigger hiện tại chạy xong.

Trigger được khởi chạy phải lắng nghe [sự kiện chain](trigger-events#chain): `on: chain`, hoặc chẳng hạn `on: [join, chain]` nếu muốn nó chạy cả khi người chơi vào mạng.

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

## Trigger được khởi chạy nhận được gì

- Các điều kiện, thời gian chờ (`cooldown`), `once` và `max_times` của trigger được kích hoạt vẫn có hiệu lực. Plugin kiểm tra chúng dựa trên sự kiện ban đầu. `from` và `to` chỉ áp dụng cho sự kiện thật.
- Các giá trị như `%trigger%` và `%first_join%` là của sự kiện gốc.

## Khi một liên kết không chạy được

- **Trigger đích không tồn tại, đang tắt, bị loại vì lỗi, hoặc không lắng nghe `chain`:** cả chuỗi dừng lại và console ghi lý do. Plugin đã cảnh báo ngay khi nạp cấu hình, và chế độ xem luồng của trình chỉnh sửa cũng đánh dấu liên kết đó.
- **Trigger đích không chạy do điều kiện không thoả mãn hoặc vẫn đang trong thời gian chờ:** plugin sẽ thử kích hoạt lại tối đa `chain.retries` lần. Mỗi lần thử cách nhau `chain.retry-delay`. Hết số lần thử lại thì chuỗi dừng.
- **Trigger đích đã dùng hết `once` hoặc `max_times`:** chuỗi dừng ngay, không thử lại. Vì vậy, hãy đặt `once` và `max_times` ở trigger đầu chuỗi chứ không đặt ở một trigger giữa chuỗi.

## Được plugin khác khởi chạy

Một trigger có `on: chain` và `external: true` (tuỳ chọn **Plugin khác có thể khởi động** trong trình chỉnh sửa) cũng có thể được plugin khác trên cùng proxy kích hoạt thông qua API của VelocityConduit. Người chơi được kích hoạt phải đang online.

Cơ chế chạy của trigger không thay đổi: các điều kiện, thời gian chờ (`cooldown`), `once` và `max_times` vẫn được kiểm tra. Trigger này sẽ mở đầu một chuỗi riêng. Nếu không bật `external: true`, plugin khác không thể kích hoạt trigger đó.

```yaml
triggers:
  daily-reward:
    on: chain
    external: true
    cooldown: 20h
    actions:
      - type: message
        message: "<gold>Đã nhận phần thưởng hằng ngày!"
```

Thẻ **Lần chạy gần đây** và lệnh `/velocityconduit history` hiển thị tên plugin đã kích hoạt trigger. Plugin đó cũng có thể xoá thời gian chờ (`cooldown`) và bộ đếm của người chơi cho trigger này, nhưng không thể làm vậy với các trigger khác.

## Vòng lặp

Một trigger có thể khởi chạy chính nó, hoặc khởi chạy một trigger khác dẫn ngược về nó. Nếu một trigger trong vòng lặp không thể chạy, hệ thống quay lại thử trigger đầu tiên. Nếu trigger đầu tiên cũng không thể chạy, vòng lặp kết thúc mà không phát sinh thông báo. Một vòng lặp không có gì chặn lại sẽ chạy cho tới khi chạm `chain.max-runs`; hãy thêm một bước `delay` để nó chạy chậm lại.

## Giới hạn trong config.yaml

| Thiết lập | Mặc định | Khoảng cho phép | Giới hạn điều gì |
|---|---|---|---|
| `chain.max-depth` | 100 | 1–1000 | Số cấp của chuỗi; cả một vòng lặp chỉ tính là một cấp. Chuỗi sâu hơn giới hạn này bị báo lỗi khi nạp. |
| `chain.max-runs` | 100 | 1–100000 | Tổng số lần chạy trigger trong một chuỗi, tính mọi lần gọi và mọi vòng lặp. |
| `chain.retries` | 3 | 0–100 | Số lần thử lại một trigger đích đã từ chối chạy. |
| `chain.retry-delay` | 1s | 100ms–1h | Khoảng thời gian giữa hai lần thử lại. |

Bạn có thể thay đổi cả bốn thiết lập này trong [thẻ Cấu hình](configs).

## Khi một hành động thất bại: on_failure và on_error

Một trigger cũng có thể khai báo các hành động sẽ chạy khi một hành động của nó gặp sự cố. Các hành động này không làm dừng danh sách chính, và không được tính là một lần chạy trigger.

- `on_failure` chạy khi một hành động báo thất bại, ví dụ một lệnh trả về kết quả không thành công.
- `on_error` chạy khi một hành động bị lỗi giữa chừng.
- Cả hai đều dùng được `%failed_action%`, `%failed_command%`, `%failure_reason%` và `%error%`.

## Đọc chế độ xem luồng

Chế độ **Luồng** của một trigger được đọc từ trái sang phải: các trigger khởi chạy nó, rồi đến chính nó, rồi đến các trigger mà nó khởi chạy. Mỗi liên kết ghi rõ là `then` hay `action n`, và liên kết nào không chạy được thì ghi kèm lý do. Trong chat, lệnh `/velocityconduit editor flow trigger <tên>` cho xem cùng nội dung.
