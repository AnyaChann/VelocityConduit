# Chuỗi trigger

Một trigger có thể khởi chạy các trigger khác cho cùng một người chơi. Toàn bộ những gì được kéo theo từ một sự kiện thật (người chơi vào mạng, chuyển server, đến giờ hẹn) được gọi là một **chuỗi**.

## Hai cách khởi chạy một trigger

- `then: [tên, …]` khởi chạy các trigger được liệt kê sau khi mọi hành động của trigger hiện tại đã hoàn tất, kể cả các bước chờ.
- Hành động `- type: run_trigger` ([Khởi chạy một trigger](action-types#run-trigger)) khởi chạy trigger ngay tại bước đó, không chờ trigger kia chạy xong.

Trigger được khởi chạy phải lắng nghe [sự kiện chain](trigger-events#chain): `on: chain`, hoặc chẳng hạn `on: [join, chain]` nếu muốn nó chạy cả khi người chơi vào mạng.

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

## Trigger được khởi chạy nhận được gì

- Điều kiện, thời gian chờ (cooldown), `once` và `max_times` của chính nó vẫn được áp dụng, và được xét theo sự kiện gốc. `from` và `to` chỉ áp dụng cho sự kiện thật.
- Các giá trị như `%trigger%` và `%first_join%` là của sự kiện gốc.

## Khi một liên kết không chạy được

- **Trigger đích không tồn tại, đang tắt, bị loại vì lỗi, hoặc không lắng nghe `chain`:** cả chuỗi dừng lại và console ghi lý do. Plugin đã cảnh báo ngay khi nạp cấu hình, và chế độ xem luồng của trình chỉnh sửa cũng đánh dấu liên kết đó.
- **Trigger đích từ chối chạy vì điều kiện hoặc thời gian chờ:** plugin thử lại `chain.retries` lần, mỗi lần cách nhau `chain.retry-delay`. Hết số lần thử lại thì chuỗi dừng.
- **Trigger đích đã dùng hết `once` hoặc `max_times`:** chuỗi dừng ngay, không thử lại. Vì vậy, hãy đặt `once` và `max_times` ở trigger đầu chuỗi chứ không đặt ở một trigger giữa chuỗi.

## Được plugin khác khởi chạy

Một trigger lắng nghe `chain` và có `external: true` (**Plugin khác có thể khởi động** trong trình chỉnh sửa) cũng có
thể được một plugin khác trên proxy khởi chạy qua API của VelocityConduit, cho một người chơi đang online. Ngoài ra
không có gì thay đổi: điều kiện, thời gian chờ, `once` và `max_times` của nó vẫn áp dụng, và nó là trigger đầu tiên
của một chuỗi riêng. Không có `external: true` thì không plugin nào khởi chạy được nó.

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

**Lần chạy gần đây** và `/velocityconduit history` ghi tên plugin đã khởi chạy nó. Một plugin cũng có thể xoá thời
gian chờ và bộ đếm của người chơi cho trigger như vậy, nhưng không cho trigger nào khác.

## Vòng lặp

Một trigger có thể khởi chạy chính nó, hoặc khởi chạy một trigger khác dẫn ngược về nó. Khi một trigger trong vòng từ chối chạy, vòng quay về trigger đầu tiên; nếu trigger đó cũng từ chối, vòng lặp kết thúc mà không báo gì. Một vòng lặp không có gì chặn lại sẽ chạy cho tới khi chạm `chain.max-runs`; hãy thêm một bước `delay` để nó chạy chậm lại.

## Giới hạn trong config.yaml

| Thiết lập | Mặc định | Khoảng cho phép | Giới hạn điều gì |
|---|---|---|---|
| `chain.max-depth` | 8 | 1–32 | Số cấp của chuỗi; cả một vòng lặp chỉ tính là một cấp. Chuỗi sâu hơn giới hạn này bị báo lỗi khi nạp. |
| `chain.max-runs` | 32 | 1–500 | Tổng số lần chạy trigger trong một chuỗi, tính mọi lần gọi và mọi vòng lặp. |
| `chain.retries` | 3 | 0–10 | Số lần thử lại một trigger đích đã từ chối chạy. |
| `chain.retry-delay` | 1s | 100ms–5m | Khoảng thời gian giữa hai lần thử lại. |

Cả bốn thiết lập đều chỉnh được trong [thẻ Cấu hình](configs).

## Khi một hành động thất bại: on_failure và on_error

Một trigger cũng có thể khai báo các hành động sẽ chạy khi một hành động của nó gặp sự cố. Các hành động này không làm dừng danh sách chính, và không được tính là một lần chạy trigger.

- `on_failure` chạy khi một hành động báo thất bại, ví dụ một lệnh trả về kết quả không thành công.
- `on_error` chạy khi một hành động bị lỗi giữa chừng.
- Cả hai đều dùng được `%failed_action%`, `%failed_command%`, `%failure_reason%` và `%error%`.

## Đọc chế độ xem luồng

Chế độ **Luồng** của một trigger được đọc từ trái sang phải: các trigger khởi chạy nó, rồi đến chính nó, rồi đến các trigger mà nó khởi chạy. Mỗi liên kết ghi rõ là `then` hay `action n`, và liên kết nào không chạy được thì ghi kèm lý do. Trong chat, lệnh `/velocityconduit editor flow trigger <tên>` cho xem cùng nội dung.
