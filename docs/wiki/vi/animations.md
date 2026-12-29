# Hoạt ảnh

Chữ tự gõ, lấp lánh, đếm ngược hoặc chạy ngang màn hình. Hoạt ảnh là một [hành động](action-types#animation) như tin nhắn: nó nằm trong danh sách của lệnh hoặc trigger, và hiện ở thanh hành động, tiêu đề, dòng phụ hoặc thanh boss. Bản cài mới có sẵn một hoạt ảnh ở mỗi chỗ này: hãy gõ `/showcase` trong game.

## Tạo một hoạt ảnh

1. Mở một lệnh hoặc trigger, bấm **Thêm hành động** rồi chọn **Hoạt ảnh**. Nếu chữ đã có sẵn, hãy mở tiêu đề, thanh hành động hoặc thanh boss đó và bấm **Thêm chuyển động**.
2. Chọn một trong 79 **Mẫu**: chào đón, sự kiện, đếm ngược, tin tức, phần thưởng, cảnh báo và nhiều nữa. Tìm mẫu bằng một từ, hoặc bấm tên nhóm. Để chuột trên một mẫu để xem nó chạy trên màn hình.
3. Bấm **Chỉnh mẫu này**, rồi viết chữ của bạn ở **Chữ**. Khi bạn chọn mẫu khác, chữ được giữ nguyên và lấy màu của mẫu đó.
4. Đổi những gì bạn muốn. **Xuất hiện**, **Đang hiện** và **Biến mất** là ba đoạn ghép với nhau thế nào cũng được.
5. Bấm **Xem trong game**. Nó phát trong game cho bạn, hoặc cho người chơi bạn chọn, và phát lại sau mỗi lần sửa. Bấm lần nữa để dừng.
6. Bấm **Thêm**, rồi **Lưu** như mọi khi.

Màn hình trong trình tạo có kiểu chữ, vị trí và kích thước như cửa sổ mặc định của game, và báo khi chữ quá dài so với cửa sổ đó. **Ngẫu nhiên** thử một kiểu khác cho cùng dòng chữ, còn **Ctrl+Z** lùi lại một bước.

## Nhiều dòng cùng lúc

**Thêm chữ ở chỗ khác** thêm một dòng nữa. Tiêu đề, dòng phụ, thanh hành động và thanh boss có thể cùng chạy. Phần thiết lập chỉ dành cho một dòng tại một thời điểm: bấm tên dòng đó ở cạnh phần thiết lập hoặc dưới màn hình, hoặc bấm thẳng vào chữ trên màn hình; dòng đang sửa có khung bao quanh.

Dưới màn hình, mỗi dòng có một khối cho từng đoạn: kéo mép khối để đoạn đó lâu hơn, hoặc kéo cả khối để dòng đó bắt đầu trễ hơn. Nút **+** và **−** cạnh hàng thời gian phóng to hoặc thu nhỏ, cũng như lăn chuột khi giữ **Ctrl**. Trên bàn phím, mũi tên trái phải chỉnh một khối, mũi tên lên xuống sang dòng khác, **Space** phát và **Delete** bỏ dòng đó.

Trong file, mỗi dòng là một `animation` riêng:

```yaml
- type: animation
  show: title
  text: "<gold><b>GIẢI ĐẤU</b></gold>"
  in: unfold
  while: shine
  stay: 5s
  wait: false
- type: animation
  show: subtitle
  text: "<gray>Gõ <white>/event</white> để tham gia"
  after: 500ms
  stay: 4s
```

Các hoạt ảnh đứng liền nhau sẽ chạy cùng lúc khi mọi cái trừ cái cuối đều ghi `wait: false`, tất cả dành cho cùng những người chơi (`to`, `view_permission` và `if-busy` giống nhau), và mỗi cái có một chỗ riêng. Hành động tiếp theo đến khi dòng cuối cùng chạy xong, hoặc đến ngay nếu cái cuối cũng ghi `wait: false`.

## Ai thấy

Nút có hình người ghi sẵn ai thấy hoạt ảnh. Bấm vào để mở những gì áp dụng cho mọi dòng: ai thấy, hành động sau có chờ đến khi hết không, và làm gì khi chỗ đó đang bận.

- **Người chơi này** (`to: player`): người mà trigger chạy cho, hoặc người gõ lệnh.
- **Cả server của họ** (`to: server`): mọi người ở server mà người chơi đó đang ở.
- **Mọi người** (`to: everyone`): cả mạng. Trigger không gắn với người chơi nào, chẳng hạn trigger chạy theo giờ, luôn hiện cho mọi người.

**Chỉ ai có quyền** bỏ qua những người không có quyền đó. Ai vào mạng, hoặc sang server đó, trong lúc nó đang chạy sẽ thấy nó từ lúc ấy; ai rời server đó thì không thấy nữa.

## Khi chỗ đó đang bận

Mỗi người chơi chỉ có một tiêu đề kèm dòng phụ, và một thanh hành động. Các thanh boss thì xếp chồng dưới nhau. **Khi chỗ đó đang bận** quyết định làm gì khi một hoạt ảnh khác đang ở đó:

| Lựa chọn | Trong file | Điều gì xảy ra |
|---|---|---|
| **Thay thế** | `replace` | Cái kia biến mất ngay. Đây là cách thường dùng. |
| **Đợi đến lượt** | `wait` | Nó hiện khi cái kia chạy xong, nếu không phải chờ quá một phút. |
| **Bỏ qua** | `skip` | Cái kia chạy tiếp. |

Tiêu đề hoặc thanh hành động thường luôn chiếm chỗ. Các plugin trên server game không biết những điều này: người chơi thấy thứ được gửi sau cùng.

## Đếm ngược và giá trị thay đổi

- `<count>` trong chữ là thời gian còn lại, còn `<bar>` là một thanh vơi dần. **Đếm ngược** trong **Đang hiện** đặt con số vào chữ. Chữ hiện bao lâu thì đếm bấy lâu.
- Các placeholder như `%proxy_total_players%` hay `%player_ping%` được xem lại mỗi giây trong lúc chữ còn hiện. Nội dung người chơi đã gõ thì giữ nguyên.

## Vẽ từng khung hình

**Tự vẽ từng khung** tách hoạt ảnh thành các khung riêng. Bạn sửa, nhân đôi, di chuyển hoặc xoá từng khung. Giữ **Shift** hoặc **Ctrl** để chọn nhiều khung, trên điện thoại thì dùng **Chọn nhiều khung**; nút bạn bấm sau đó áp dụng cho tất cả. **Bóng khung trước** vẽ mờ hình liền trước dưới khung đang sửa; người chơi không thấy nó. Bạn cũng có thể bấm **Dạng chữ** để viết chúng thành dòng: mỗi dòng một khung, với `300ms | ` ở đầu dòng nếu khung đó cần lâu hơn. **Dùng kiểu có sẵn** đưa bạn quay lại.

## Game làm được gì

- Chữ thay đổi nhiều nhất 20 lần một giây.
- Chat nằm đè lên thanh hành động: ở cửa sổ mặc định của game, tin nhắn nhiều dòng che chỗ đó trong mười giây. Hãy để tin nhắn như vậy sau hoạt ảnh, như trong `/showcase`.
- Màu như `#ff8800` cần Minecraft 1.16; bản cũ hơn hiện màu gần nhất trong 16 màu. Thanh boss cần 1.9.
- Chữ chớp hơn ba lần một giây có thể gây hại cho người bị động kinh nhạy cảm ánh sáng. Không mẫu nào như vậy, và plugin cảnh báo khi **Nhấp nháy** quá nhanh.
- Không giới hạn số hoạt ảnh đang chạy hay số người xem. Khi vài trăm người cùng xem một dòng mà chữ nào cũng đổi màu, plugin gửi ít khoảnh khắc hơn để proxy vẫn nhanh. Nội dung và thời gian không đổi.

Có định nghĩa hoàn chỉnh để sao chép trong [Ví dụ hoàn chỉnh](examples#mot-tieu-de-chuyen-dong).
