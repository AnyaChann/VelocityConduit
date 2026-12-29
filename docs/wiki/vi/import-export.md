# Xuất và nhập YAML

Weditor hỗ trợ chuyển cấu hình Lệnh và Trigger giữa các máy chủ VelocityConduit bằng YAML. Bạn có thể xuất cấu hình từ máy chủ này rồi nhập vào máy chủ khác.

Hai chức năng Xuất và Nhập chỉ tác động đến các file Lệnh và Trigger. Chúng không đọc hoặc ghi `config.yaml`, dữ liệu trạng thái, bản sao lưu hay file ngôn ngữ. Quá trình xuất/nhập cũng không thực thi lệnh hoặc hành động nào.

## Xuất

**Xuất** trong menu **⋮** của một định nghĩa tải định nghĩa đó về dưới dạng YAML (kèm các chú thích) hoặc sao chép nội dung. Với trigger, **Xuất kèm chuỗi…** lấy thêm các trigger mà nó khởi động (hoặc các trigger khởi động nó); bạn có thể bỏ chọn những trigger không cần. **Xuất** trong menu **⋯** của một file tải xuống đúng nội dung đang được lưu. Nút **Xuất** phía trên danh sách lấy tất cả thành một gói: một file `.zip`, bên trong có manifest `vc-export.yml` và mã checksum để kiểm tra tính toàn vẹn của từng file.

Chức năng xuất chỉ đọc những gì **đã lưu**. Các thay đổi trong bản nháp đang mở không được đưa vào, và hộp thoại có ghi rõ điều này. Định nghĩa có hành động console hoặc backend sẽ được đánh dấu: bạn vẫn xuất được, nhưng muốn nhập nó ở máy chủ khác thì người nhập cần quyền đặc quyền.

Trong chat hoặc console, lệnh `/velocityconduit editor export definition|file|chain|all …` ghi các file tương tự vào `plugins/velocityconduit/exports/` (chỉ giữ 20 file mới nhất). Lệnh này cần quyền chỉnh sửa vì nó ghi file lên máy chủ.

## Nhập

Nút **Nhập** phía trên danh sách cần quyền chỉnh sửa. Nó nhận một file `.yml`, nội dung YAML được dán vào, hoặc một file `.zip` đã xuất trước đó. ([File mẫu](#chia-se-va-nhap-mau) được nhận ra và xử lý riêng.) Nhấn **Tiếp tục** để xem kế hoạch nhập, trong đó mỗi định nghĩa có một trạng thái. Lúc này chưa có gì được ghi.

| Trạng thái | Ý nghĩa | Cách xử lý |
|---|---|---|
| **mới** | tên chưa được dùng | **Nhập** |
| **giống** | đã có đúng định nghĩa đó | **Bỏ qua** |
| **trùng tên** | tên đã được dùng nhưng nội dung khác | **Bỏ qua**, trừ khi bạn chọn **Thay thế** (**Xem khác biệt** cho thấy điều gì sẽ đổi) hoặc **Đổi tên** |
| **không hợp lệ**, **bị dành riêng**, **tên sai** | plugin không đọc được định nghĩa, hoặc tên thuộc danh sách dành riêng (`velocityconduit`, `vc`), hoặc tên không được chấp nhận | không nhập được cho đến khi sửa nội dung hoặc đổi tên |
| **bị chặn** | có hành động console hoặc backend nhưng bạn không có quyền đặc quyền | không nhập được |

Các định nghĩa mới hoặc đã được đổi tên được ghi vào **một file mới cho mỗi loại** (`_imported-<ngày>-<giờ>.yml`); file viết tay hoặc file mặc định không bao giờ bị chèn thêm nội dung. **Thay thế** sửa file đang chứa định nghĩa đó, và thao tác sẽ bị từ chối nếu không thể sửa file mà không ảnh hưởng đến phần khác. Tên được nhắc tới trong các định nghĩa khác (`then`, `run_trigger`) không được tự động sửa theo; nếu một trigger đích đã bị đổi tên, bạn sẽ nhận được cảnh báo.

Sau khi bạn chọn các mục cần nhập, plugin kiểm tra toàn bộ kết quả cùng một lúc. **Xem lại** và **Áp dụng** là hai bước riêng, dùng mã dùng một lần. Nếu có file không ghi được hoặc cấu hình mới bị từ chối khi tải lại, plugin sẽ khôi phục tất cả file đã thay đổi trong lần nhập đó và thông báo lỗi. Bản sao lưu của từng file bị thay thế nằm trong thẻ **Sao lưu**. Lưu ý: nếu proxy bị dừng đột ngột giữa lúc ghi nhiều file, quá trình nhập có thể chỉ hoàn tất một phần. Khi đó, hãy dùng các bản sao lưu để khôi phục thủ công. Nếu một file đã thay đổi sau khi bạn xem lại, hoặc một quản trị viên khác đang có bản nháp chưa lưu cho file đó, việc áp dụng sẽ bị từ chối: hãy xem lại.

Kế hoạch có hành động console hoặc backend không được áp dụng từ trình duyệt. Khi đó nút **Lấy mã console** thay cho **Áp dụng** và hiện một lệnh dùng một lần, `/velocityconduit weditor import <mã> confirm`, để chạy trong console của proxy hoặc trong chat. Người chạy lệnh cần quyền đặc quyền.

Giới hạn: 3 MB cho mỗi nội dung YAML; 8 MB cho mỗi file zip (tối đa 5.000 mục, mỗi mục 3 MB, tổng 16 MB sau khi giải nén nếu proxy có 512 MB bộ nhớ, nhiều bộ nhớ hơn thì tới 32 MB); tối đa 5.000 định nghĩa. Nội dung vượt quá sức chứa của một file được chia ra nhiều file. Plugin sẽ từ chối toàn bộ file ZIP nếu phát hiện nội dung nguy hiểm, chẳng hạn đường dẫn file cố ghi ra ngoài thư mục đích (path traversal), ZIP bomb, văn bản UTF-8 không hợp lệ hoặc ký tự điều khiển.

Trong chat hoặc console, hãy đặt file vào `plugins/velocityconduit/imports/` rồi chạy `/velocityconduit editor import <file>`, sau đó dùng `editor import show [n]`, `resolve <n> skip|import|replace|rename [tên]`, `review` và `confirm <token>` (hoặc `cancel`). Các mục được đánh số từ 1. Plugin chỉ đọc file thường nằm trực tiếp trong `imports/`; liên kết tượng trưng (symlink) bị từ chối. Việc tải file lên từ trình duyệt không có lệnh tương đương trong chat.

## File mẫu

[Mẫu](editor#mau) của riêng bạn là các file trong `plugins/velocityconduit/presets/`, tối đa 1.000 file, mỗi file một mẫu. Plugin đọc chúng khi có người xem danh sách mẫu, nên file bạn đặt vào đó xuất hiện mà không cần tải lại. Thư mục này không bao giờ được nạp như lệnh hay trigger. File không dùng được sẽ hiện trong danh sách kèm lý do và không ảnh hưởng đến gì khác.

### Viết một mẫu

Một mẫu gồm phần đầu `preset:` và các định nghĩa bình thường. Mẫu này tạo ra một lệnh và một trigger:

```yaml
preset:
  format: 1
  name: Sự kiện hằng tuần
  description: Lời nhắc mỗi thứ Bảy và một lệnh để đến nơi.
  base: event
  inputs:
    server:
      type: server
      label: Sự kiện ở server nào?
      default: survival
    time:
      type: time
      label: Gửi lời nhắc lúc mấy giờ?
      help: Theo đồng hồ của proxy.
      default: "19:55"
    colour:
      type: choice
      label: Màu của lời nhắc
      options:
        gold: Vàng
        aqua: Xanh lam
      default: gold
commands:
  join:
    type: server
    command: /join
    server: ${server}
triggers:
  reminder:
    on: schedule
    at: ${time}
    days: [sat]
    actions:
      - type: broadcast
        message: "<${colour}>Sự kiện sắp bắt đầu! Gõ /${name}-join"
```

Khi dùng với tên `event`, mẫu tạo ra lệnh `/event-join` và trigger `event-reminder`.

| Khoá | Ý nghĩa |
|---|---|
| `format` | `1`. Bắt buộc. |
| `name` | tên mẫu, tối đa 60 ký tự. Bắt buộc. |
| `description` | một dòng nói mẫu làm gì, tối đa 200 ký tự |
| `base` | tên được gợi ý cho những gì mẫu tạo ra. Nếu ghi dấu của một câu hỏi loại `server`, ví dụ `${server}`, thì đó là tên server được chọn. Nếu không có `base`: tên của chính định nghĩa đó, hoặc tên file khi có nhiều định nghĩa |
| `needs` | id của các [tích hợp](integrations) mà mẫu sử dụng, ví dụ `[luckperms]` |
| `inputs` | các câu hỏi, theo id: chữ thường không dấu, chữ số và `_`. Tối đa 50; không dùng được `name` và `enabled` |

Mỗi câu hỏi có một `type`, và có thể có `label` (chính câu hỏi), một dòng `help` và một `default`:

| Loại | Câu trả lời |
|---|---|
| `text` | một dòng, tối đa 1000 ký tự |
| `number` | một số nguyên từ 1 trở lên |
| `duration` | `30s`, `10m`, `2h` |
| `time` | giờ trong ngày, `03:55` |
| `server` | một server của proxy |
| `servers` | một hoặc nhiều server, cách nhau bằng dấu phẩy; nhiều server thì thành một danh sách |
| `permission` | một quyền |
| `choice` | một trong các `options`: một danh sách, hoặc các cặp `giá trị: nhãn` |

- Một dấu như `${server}` được thay bằng câu trả lời cho câu hỏi đó. `${name}` là tên được chọn cho những gì mẫu tạo ra. Placeholder như `%player_name%` được giữ nguyên và chỉ được điền khi định nghĩa chạy.
- Dấu có thể nằm trong mọi giá trị của một định nghĩa, trừ `type`. Dấu không được nằm trong tên khoá, và ở phần đầu chỉ `base` có thể là một dấu. Câu trả lời chỉ điền vào một giá trị: nó không bao giờ thêm được một dòng, một hành động hay một thiết lập.
- Tên mà các định nghĩa dùng để gọi nhau (`then`, `run_trigger`, `run_random`) đổi theo tên mới, nên có thể thêm một chuỗi hai lần mà hai bản không đụng nhau.
- Đừng ghi `enabled`: người dùng mẫu sẽ quyết định.
- Giới hạn: 3 MB và 500 định nghĩa trong một mẫu.

### Chia sẻ và nhập mẫu

**Tải xuống**, trong menu **⋯** của một mẫu của bạn, cho bạn file của mẫu đó. Để nhận một mẫu, hãy thả file vào cửa sổ **Nhập** hoặc đặt nó vào thư mục `presets`. Chức năng nhập nhận ra đó là một mẫu và hỏi: **Giữ làm mẫu**, hoặc **Dùng ngay** mà không giữ lại. Nếu đã có mẫu trùng tên, mẫu đó không bị ghi đè, trừ khi bạn chọn thay mẫu của chính mình.

Trong chat hoặc console, hãy đặt file vào `plugins/velocityconduit/imports/` rồi chạy `/velocityconduit editor presets keep <file>`. Mẫu được giữ lại sẽ được ghi mới, nên các chú thích trong file bị mất; file do bạn tự đặt vào thư mục thì giữ nguyên như bạn đã viết.

> Hãy xem kỹ một mẫu của người khác trước khi lưu những gì nó tạo ra, như với mọi file YAML. Các hành động console và backend trong đó được đánh dấu, cần quyền đặc quyền và phải được xác nhận trong console.

## Liên quan

- [Lệnh và Trigger](editor): danh sách, nơi có các nút và menu xuất, nhập.
- [Sao lưu và khôi phục](backups): mỗi file bị thay thế đều được sao lưu trước khi lần nhập ghi vào nó.
