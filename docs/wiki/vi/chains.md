# Chuỗi trigger

Một trigger có thể khởi động các trigger khác cho cùng người chơi. Mọi thứ mà một sự kiện thật (vào mạng, đổi server, hẹn giờ) kéo theo là một **chuỗi**.

## Hai cách khởi động một trigger

- `then: [tên, …]` khởi động các trigger được nêu sau khi mọi hành động của trigger này đã xong, kể cả các bước chờ.
- Một hành động `- type: run_trigger` ([Khởi động một trigger](action-types#run-trigger)) khởi động trigger ngay tại bước đó, không chờ nó chạy xong.

Trigger được khởi động phải nghe [sự kiện chain](trigger-events#chain): `on: chain`, hoặc ví dụ `on: [join, chain]` để chạy cả khi người chơi vào mạng.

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

## Trigger được khởi động thấy gì

- Điều kiện, cooldown, `once` và `max_times` của chính nó vẫn áp dụng, xét theo sự kiện gốc. `from` và `to` chỉ áp dụng cho sự kiện thật.
- Các giá trị như `%trigger%` và `%first_join%` thuộc về sự kiện gốc.

## Khi một liên kết không chạy được

- **Trigger đích không tồn tại, bị tắt, bị bỏ vì lỗi, hoặc không nghe `chain`:** cả chuỗi dừng và console ghi lý do. Lúc nạp đã có cảnh báo, và chế độ xem luồng của trình soạn thảo đánh dấu liên kết đó.
- **Trigger đích từ chối vì điều kiện hoặc cooldown:** nó được thử lại `chain.retries` lần, cách nhau `chain.retry-delay`. Hết lượt thử lại thì chuỗi dừng.
- **Trigger đích đã dùng hết `once` hoặc `max_times`:** chuỗi dừng ngay, không thử lại. Hãy đặt `once` và `max_times` ở trigger đầu chuỗi, không phải ở một trigger giữa chuỗi.

## Vòng lặp

Một trigger có thể khởi động chính nó hoặc một trigger dẫn ngược về nó. Khi một trigger trong vòng từ chối, vòng quay về trigger đầu tiên; khi trigger đó cũng từ chối, vòng kết thúc lặng lẽ. Một vòng không có gì chặn sẽ chạy tới `chain.max-runs`; thêm một bước `delay` để chạy chậm lại.

## Giới hạn trong config.yaml

| Thiết lập | Mặc định | Khoảng | Giới hạn điều gì |
|---|---|---|---|
| `chain.max-depth` | 8 | 1–32 | Số cấp của chuỗi; cả một vòng lặp tính là một cấp. Chuỗi sâu hơn là lỗi lúc nạp. |
| `chain.max-runs` | 32 | 1–500 | Số lần chạy trigger trong một chuỗi, tính mọi lần gọi và mọi vòng lặp. |
| `chain.retries` | 3 | 0–10 | Số lần thử lại một trigger đích đã từ chối. |
| `chain.retry-delay` | 1s | 100ms–5m | Thời gian giữa hai lần thử lại. |

Cả bốn đều sửa được trong [tab Configs](configs).

## Khi một hành động thất bại: on_failure và on_error

Một trigger cũng có thể liệt kê các hành động chạy khi một hành động của nó gặp trục trặc. Chúng không dừng danh sách chính, và không tính là thêm một lần chạy trigger.

- `on_failure` chạy khi một hành động báo thất bại, ví dụ một lệnh trả lời rằng nó không thành công.
- `on_error` chạy khi một hành động hỏng vì lỗi.
- Cả hai dùng được `%failed_action%`, `%failed_command%`, `%failure_reason%` và `%error%`.

## Đọc chế độ xem luồng

Chế độ **Flow** của một trigger đọc từ trái sang phải: các trigger khởi động nó, rồi chính nó, rồi các trigger nó khởi động; mỗi liên kết ghi `then` hoặc `action n`. Liên kết nào không chạy được thì ghi lý do. Trong chat, `/velocityconduit editor flow trigger <tên>` cho thấy điều tương tự.
