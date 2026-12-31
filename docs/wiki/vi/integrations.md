# Tích hợp

**Tích hợp (integration)** là cách VelocityConduit kết nối với những thành phần khác trong máy chủ, chẳng hạn proxy Velocity hoặc plugin VeloAuth. Tích hợp có thể cung cấp thêm sự kiện và `%placeholders%` (biến thay thế) để bạn sử dụng trong cấu hình.

Weditor chỉ hiển thị trạng thái của các tích hợp. Muốn bật, tắt hoặc thay đổi cách một tích hợp hoạt động, bạn cần chỉnh `config.yaml`.

## Xem các tích hợp

- **Weditor:** thẻ **Cấu hình** có nhóm **Tích hợp** (chỉ đọc). Mỗi tích hợp hiển thị trạng thái, phiên bản, những gì nó cung cấp và các trigger đang nạp có phụ thuộc vào nó.
- **Chat hoặc console:** `/velocityconduit integrations` liệt kê các tích hợp, `integrations info <id>` xem chi tiết, `integrations check` kiểm tra lại mà không thay đổi gì.
- **Nhật ký khởi động:** mỗi tích hợp chiếm một dòng trong phần *Integrations*.

| Trạng thái | Ý nghĩa |
|---|---|
| Đang hoạt động | tích hợp đang được sử dụng |
| Chưa cài | plugin kia không có trên proxy này |
| Không tương thích | Plugin đã được cài nhưng phiên bản hoặc API của nó không tương thích với VelocityConduit |
| Bị tắt do lỗi | gây ra quá nhiều lỗi trong một phút (`failure-threshold`); chạy `integrations check` để bật lại |
| Tắt trong config.yaml | bạn đã đặt `integrations.<tên>: off` |

## Những gì đã được thử

| Tích hợp | Đã được script kiểm chứng trên proxy thật (VelocityConduit 1.9.0, năm dòng cuối là 1.10.0; Velocity 3.5.1 nếu không ghi khác) | Đã có người dùng thử | Chưa thử |
|---|---|---|---|
| VeloAuth | có, VeloAuth 1.6.4 (Velocity 4.3.1) | có, chủ dự án | các chế độ `embedded`, `premium` và `bedrock` |
| LuckPerms | có, LuckPerms 5.5.95 | có, chủ dự án | context, cơ sở dữ liệu dùng chung |
| Floodgate hoặc Geyser | có, Floodgate 2.2.5 | chưa | một client Bedrock thật |
| MiniPlaceholders | có, MiniPlaceholders 3.2.0 | chưa | các expansion khác, văn bản của plugin khác |
| Maintenance | có, Maintenance 5.1.1 (Velocity 4.3.1) | chưa | hẹn giờ, Maintenance 4 |
| LimboAuth | có, LimboAuth 1.1.14 với LimboAPI 1.2.0 (Velocity 4.4.1) | chưa | |
| AuthMeVelocity | có, AuthMeVelocity 4.3.0: các sự kiện được liên kết | chưa | đăng nhập qua AuthMe |
| LibertyBans | có, LibertyBans 1.1.4 | chưa | mute, ban IP |
| LibreLogin | có, LibreLogin 0.24.0 | chưa | người chơi premium |
| NuVotifier | có, NuVotifier 2.7.3, bằng lượt bình chọn thử của nó | chưa | một lượt bình chọn từ trang thật |
| ajQueue | có, ajQueue 2.9.1 | chưa | nhóm server, độ ưu tiên |
| SayanVanish | có, SayanVanish 1.7.2, ẩn từ proxy | chưa | `/vanish` trên server backend |
| TAB | có, TAB 6.3.0: phần header, và scoreboard của nó bên cạnh một bảng bên phải (Velocity 4.4.1) | chưa | name tag |

Script khởi động một proxy Velocity thật cùng plugin kia và kiểm tra những gì VelocityConduit đọc được. Nếu bạn dùng thử
một tích hợp trên máy chủ của mình, hãy báo cho chúng tôi qua issue [I tried an integration](https://github.com/AnyaChann/VelocityConduit/issues/new?template=field_test.md),
dù kết quả thế nào.

## Ảnh hưởng đến cấu hình hiện có của bạn

Nếu lệnh hoặc trigger sử dụng một tích hợp hiện không hoạt động, cấu hình đó **vẫn được nạp và bạn vẫn có thể chỉnh sửa**. Đây không bị xem là lỗi cấu hình; plugin cũng không tự xoá hoặc vô hiệu hoá file trên ổ đĩa.

- Trigger `veloauth_auth_success` (của VeloAuth) sẽ không bao giờ chạy, và khi nạp cấu hình bạn sẽ thấy một cảnh báo nêu rõ lý do.
- Placeholder của tích hợp không hoạt động sẽ hiển thị giá trị rỗng.
- Các sự kiện, điều kiện và liên kết (bindings) mà plugin cung cấp được đăng ký khi proxy khởi động. Vì vậy, cài đặt, gỡ bỏ hoặc tắt một tích hợp đều cần khởi động lại proxy. `integrations check` cho biết những gì đã thay đổi.

## VeloAuth

Bản VeloAuth bạn tải về không phát sự kiện đăng nhập nào, nên VelocityConduit theo dõi nó qua **auth server**.
VeloAuth không cho ai đi qua auth server khi chưa đăng nhập, nên lần đầu trong một lượt vào mà người chơi có mặt ở
một server khác là họ đã đăng nhập: lúc đó `veloauth_auth_success` chạy, mỗi lượt vào một lần. Cách này dùng được với
cả auth server `external` lẫn `embedded` của VeloAuth. `%auth_method%` là những gì quan sát được:

| `%auth_method%` | Khi nào |
|---|---|
| `premium` | tài khoản online mode (Mojang) |
| `offline` | đăng nhập bằng mật khẩu, đăng ký, hoặc còn phiên (VeloAuth không cho biết là cách nào) |
| `bedrock` | người chơi Bedrock được VeloAuth cho bỏ qua auth server (tuỳ chọn Floodgate của nó) |

Bản VeloAuth có sẵn `PlayerAuthenticatedEvent` riêng thì được đọc từ sự kiện đó, với `login`, `register`, `totp`,
`premium` hoặc `session`. `/velocityconduit integrations info veloauth` và dòng lúc khởi động cho biết VeloAuth đang
được theo dõi theo cách nào. Nếu VeloAuth thay đổi khiến cả hai cách đều không dùng được, nó hiện là *Không tương
thích* chứ không đoán mò.

## Các plugin đăng nhập khác

Ngoài VeloAuth, có ba plugin đăng nhập được đọc trực tiếp, mỗi plugin có sự kiện đăng nhập riêng (mỗi lượt vào một
lần):

- **LimboAuth**: `limboauth_auth_success`, với `%auth_method%` là `login`, `register`, `session` (LimboAuth nhớ lượt
  đăng nhập) hoặc `premium`.
- **AuthMeVelocity** (AuthMe trên các server backend): `authmevelocity_auth_success`, với `login` hoặc `register`.
- **LibreLogin**: `librelogin_auth_success`, với `login`, `register`, `session` (phiên đã nhớ) hoặc `premium`.

Mọi plugin đăng nhập khác (nLogin, JPremium …) có thể báo một lượt đăng nhập bằng lệnh console
`/velocityconduit auth <người chơi> [method] [server]` trong mục "lệnh sau khi đăng nhập" của nó:
`external_auth_success`.

## LuckPerms

Khi proxy có LuckPerms, VelocityConduit đọc những gì LuckPerms biết về người chơi đang online:

- `%luckperms_group%`, `%luckperms_prefix%`, `%luckperms_suffix%` và `%luckperms_meta:<khoá>%`. Prefix và suffix ở
  dạng chữ thường: mã màu bị bỏ đi, vì placeholder luôn được chèn như văn bản.
- Điều kiện `luckperms_group: vip` (trực tiếp hoặc qua kế thừa; một danh sách nghĩa là bất kỳ nhóm nào trong đó) và
  `luckperms_permission: network.fly` (theo cách LuckPerms tính quyền).
- Sự kiện `luckperms_group_added` và `luckperms_group_removed`, khi LuckPerms thêm hoặc gỡ một nhóm cho người chơi
  đang online; `%luckperms_changed_group%` là nhóm đó.

Tích hợp này chỉ đọc: muốn cấp nhóm, dùng `console_command` với lệnh của chính LuckPerms, ví dụ
`lpv user %player_name% parent add vip`. Tắt nó bằng `integrations.luckperms: off`.

## Người chơi Bedrock (Floodgate hoặc Geyser)

Khi proxy có Floodgate hoặc Geyser, `bedrock: true` lọc ra người chơi vào từ Bedrock Edition (còn `bedrock: false` là
người chơi Java), `bedrock_linked` cho biết tài khoản của họ đã liên kết với tài khoản Java chưa, và
`%bedrock_device%`, `%bedrock_input%`, `%bedrock_username%` mô tả họ (rỗng với người chơi Java). Nếu cài cả hai thì
Floodgate được dùng. Tắt bằng `integrations.bedrock: off`.

```yaml
triggers:
  bedrock-tip:
    on: join
    conditions:
      - bedrock: true
    actions:
      - type: message
        message: "<gray>Bạn đang chơi trên %bedrock_device% bằng %bedrock_input%"
```

## MiniPlaceholders

Khi proxy có MiniPlaceholders 3, placeholder chạy được cả hai chiều:

- Tin nhắn gửi cho một người chơi có thể dùng mọi tag của MiniPlaceholders, ví dụ `<luckperms_prefix>` giữ nguyên
  màu: `message: "<luckperms_prefix> <white>%player_name% vừa vào"`. Broadcast và lệnh console giữ nguyên các tag đó,
  văn bản dùng mã màu `&` cũng vậy.
- Plugin khác có thể hiện placeholder của VelocityConduit trong văn bản MiniMessage của họ:
  `<velocityconduit_player_name>`, `<velocityconduit_var:coins>`, `<velocityconduit_proxy_server_status:survival>`.

Giá trị luôn đi qua dưới dạng chữ thường. Tắt bằng `integrations.miniplaceholders: off`.

## Maintenance

Khi proxy có Maintenance (của kennytv), trigger có thể phản ứng lúc bảo trì bắt đầu hoặc kết thúc, cho cả mạng
(`on: maintenance_changed`) hoặc cho một server (`on: maintenance_server_changed`, kèm `%maintenance_server%`);
`%maintenance_state%` là `on` hoặc `off`. Điều kiện `maintenance: true` và `maintenance_server: survival` dùng được cho
người chơi và trong `proxy_conditions`, còn `%maintenance_enabled%` và `%maintenance_servers%` cho biết trạng thái.

```yaml
triggers:
  maintenance-notice:
    on: maintenance_changed
    actions:
      - type: broadcast
        message: "<yellow>Chế độ bảo trì giờ là %maintenance_state%"
```

## LibertyBans

Khi proxy có LibertyBans, trigger có thể phản ứng lúc một hình phạt được đưa ra (`on: libertybans_punished`) hoặc được gỡ
(`on: libertybans_pardoned`), với `%punish_type%` (ban, mute, warn, kick), `%punish_reason%`, `%punish_operator%`,
`%punish_duration%` và `%punished_name%`. Người chơi có thể đang offline, nên các trigger này chạy một lần cho cả proxy.

```yaml
triggers:
  ban-notice:
    on: libertybans_punished
    actions:
      - type: broadcast
        message: "<red>%punished_name% vừa nhận %punish_type% (%punish_duration%)"
```

## NuVotifier

Khi proxy có NuVotifier, mỗi lượt bình chọn nó nhận được sẽ chạy `on: nuvotifier_vote`, với `%vote_player%` (tên người đó gõ
trên trang bình chọn) và `%vote_site%`. Người bình chọn thường đang offline, nên trigger chạy một lần cho cả proxy. Tên này
có thể là bất cứ thứ gì ai đó gõ vào: lệnh console từ chối tên có dấu cách.

```yaml
triggers:
  vote-thanks:
    on: nuvotifier_vote
    actions:
      - type: broadcast
        message: "<green>%vote_player% vừa bình chọn trên %vote_site%. Cảm ơn bạn!"
```

Mẫu *Cảm ơn người bình chọn* tạo sẵn trigger này cho bạn.

## ajQueue

Khi proxy có ajQueue, `%ajqueue_position%` là vị trí của người chơi trong hàng (1 là người kế tiếp) và `%ajqueue_server%` là
server họ đang đợi; cả hai đều rỗng khi người chơi không ở hàng nào. `ajqueue_queued: true` chọn ra những người đang đợi, và
`on: ajqueue_sent` chạy khi ajQueue vừa chuyển người chơi tới server họ đợi.

```yaml
triggers:
  queue-news:
    on: interval
    every: 30s
    conditions:
      - ajqueue_queued: true
    actions:
      - type: actionbar
        message: "<yellow>Bạn đứng thứ %ajqueue_position% trong hàng vào %ajqueue_server%"
```

## Người chơi đang ẩn (SayanVanish)

Khi proxy có SayanVanish, `vanished: true` đúng với người chơi đang ẩn. Công dụng chính lại là chiều ngược lại: thiếu nó, tin
nhắn "đã rời mạng" sẽ làm lộ nhân viên đang ẩn.

```yaml
triggers:
  goodbye:
    on: disconnect
    conditions:
      - vanished: false
    actions:
      - type: broadcast
        message: "<gray>%player_name% đã rời mạng"
```

**Khi không có plugin vanish** thì không ai ẩn được, nên `vanished: false` đúng với mọi người và tin nhắn trên vẫn chạy như
trước. Nếu có SayanVanish nhưng không đọc được nó, cả `true` lẫn `false` đều không đúng: thà tin nhắn không hiện còn hơn làm
lộ ai đó.

`on: vanish_started` và `on: vanish_ended` chạy khi một người chơi đang online ẩn đi hoặc hiện lại. Vào mạng trong lúc đang
ẩn không tính là thay đổi. Để lệnh `/vanish` gõ trên server backend có tác dụng, SayanVanish trên proxy và trên các server
phải dùng chung một cơ sở dữ liệu (`database.yml` của nó). Tắt bằng `integrations.vanish: off`.

## TAB

Khi proxy có TAB, văn bản của nó hiện được các placeholder của VelocityConduit, với `velocityconduit_` ở phía trước:
`%velocityconduit_player_name%`, `%velocityconduit_var:coins%`, `%velocityconduit_proxy_server_status:survival%`. Chúng được
hỏi lại mỗi giây và luôn là chữ thường. Nếu bạn dùng MiniPlaceholders thì TAB đã có sẵn chúng.

Scoreboard của TAB và [bảng bên phải](menus#bang-ben-phai) của bạn dùng chung một chỗ trên màn hình. Bảng của bạn hiện chừng
nào nó còn ở đó, rồi scoreboard của TAB trở lại. Phía trên và dưới danh sách người chơi thì ngược lại: TAB viết phần đầu và
phần cuối của nó liên tục, nên phần của hành động [tablist](action-types#tablist) mất ngay. Hãy viết chúng trong TAB, hoặc tắt
phần của TAB (`header-footer`).

## Plugin mở rộng các thành phần cấu hình

Một plugin khác trên proxy có thể thêm sự kiện trigger, `%placeholders%` và điều kiện của riêng nó qua API của
VelocityConduit khi proxy khởi động. Mỗi plugin như vậy là một tích hợp riêng, mang tên của nó: mọi thứ nó thêm đều
bắt đầu bằng tên đó (`on: quests_plus_quest_done`, `%quests_plus_level%`, `- quests_plus_has_quest: dragon`). Sự kiện
của nó nằm dưới tên plugin trong bộ chọn sự kiện, điều kiện và placeholder nằm cạnh những cái có sẵn, và các trang
tham khảo của Wiki này hiện chúng kèm ví dụ của chính plugin.

Các quy tắc quản lý tích hợp nêu trên cũng áp dụng với những plugin bổ sung thành phần cấu hình: tắt nó bằng `integrations.<tên>: off`; nếu plugin phản hồi quá chậm hoặc phát sinh quá nhiều lỗi, VelocityConduit sẽ tạm ngừng gọi plugin đó cho đến khi quản trị viên chạy `integrations check`. Khi plugin bị tắt, cấu hình của bạn vẫn được nạp. Tuy nhiên, sự kiện do plugin cung cấp sẽ không được kích hoạt, điều kiện của plugin sẽ không thoả mãn và placeholder của plugin sẽ trả về giá trị rỗng.

Mọi giá trị do plugin cung cấp đều được hiển thị dưới dạng văn bản thuần (plain text), không được diễn giải thành mã định dạng. Chế độ chạy thử không gọi các plugin bên ngoài, vì vậy không thể xác định điều kiện do plugin đó cung cấp có thoả mãn hay không.

Plugin cũng có thể đăng ký **hành động** riêng. Trong YAML, bạn gọi hành động đó bằng trường `type` và cung cấp các trường đầu vào mà nhà phát triển đã khai báo, ví dụ `- type: quests_plus_give_points`.

VelocityConduit luôn xem hành động do plugin bên ngoài cung cấp là hành động đặc quyền, tương tự `console_command`. Để lưu định nghĩa có sử dụng hành động đó, người thực hiện phải có quyền đặc quyền; nếu lưu bằng Weditor, họ còn phải xác nhận trong console.

Bản xem trước và chế độ chạy thử sẽ đánh dấu hành động này là **không thể mô phỏng**. Nếu plugin bị tắt, hành động sẽ thất bại và `on_failure` có thể hiển thị lý do. Nếu plugin gặp lỗi khi xử lý hành động, `on_error` sẽ được kích hoạt.

Khác với tích hợp VeloAuth, các thành phần cấu hình do plugin bên ngoài đăng ký chỉ tồn tại khi plugin đó được cài đặt. Nếu bạn gỡ plugin cung cấp các thành phần này, những trigger sử dụng sự kiện hoặc điều kiện của plugin đó sẽ không thể được nạp. Báo cáo lúc khởi động sẽ cho biết cấu hình nào bị ảnh hưởng. Placeholder do plugin cung cấp sẽ không còn được xử lý; tên placeholder sẽ hiển thị nguyên văn trong nội dung. Hãy cài lại plugin, hoặc bỏ những phần đó đi.

## Placeholder của proxy

Các placeholder sau đến từ chính proxy và luôn có sẵn: `%proxy_server_count%`, `%proxy_server_online:<server>%` (số người chơi trên server đó, hoặc `Unknown` nếu proxy không biết tên server này), `%proxy_client_brand%`, `%proxy_client_version%`, `%proxy_protocol%` và `%proxy_virtual_host%`. Hai placeholder đầu tiên còn dùng được trong các trigger áp dụng cho toàn proxy, vốn không gắn với người chơi nào.

```yaml
message: "Sảnh: %proxy_server_online:lobby% người chơi, bạn đang chơi bằng %proxy_client_brand%"
```

## Thiết lập

```yaml
integrations:
  veloauth: auto          # auto hoặc off
  luckperms: auto
  bedrock: auto           # Floodgate hoặc Geyser
  miniplaceholders: auto
  maintenance: auto
  limboauth: auto
  authmevelocity: auto
  libertybans: auto
  librelogin: auto
  nuvotifier: auto
  ajqueue: auto
  vanish: auto            # SayanVanish
  tab: auto
  call-timeout: 1s
  failure-threshold: 20
```

Xem tài liệu tham chiếu cấu hình để biết các giới hạn. Bật hoặc tắt một plugin cần khởi động lại proxy; `call-timeout` và `failure-threshold` có hiệu lực sau khi tải lại (`/velocityconduit reload`). Dòng nào không có thì được coi là `auto`.
