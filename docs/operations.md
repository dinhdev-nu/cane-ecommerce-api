# Triển khai và vận hành API, worker

Tra chính sách production, sao lưu, phục hồi và điều kiện mở lại dịch vụ trong [thiết kế vận hành Cane-MVP](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md). Tra môi trường, revision và kết quả đã xác nhận trong [hồ sơ phát hành](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp07/wp07-execution.md). Tài liệu này liệt kê các thành phần và lệnh thực thi từ repo BE.

## Chẩn đoán startup

API và worker dùng cùng JAR, mỗi tiến trình chọn đúng một môi trường và một vai trò. API phục vụ HTTP, worker chạy job nền. Dùng role DB riêng cho mỗi vai trò và cùng bộ cấu hình HMAC của môi trường. Thực hiện [migration và cấp quyền](data-maintenance.md#migration-và-quyền-runtime) trước khi khởi động. Runtime kiểm schema, checksum và quyền. Migration thực hiện bằng lệnh riêng.

| Trạng thái             | Việc cần kiểm                                                                                                |
| ---------------------- | ------------------------------------------------------------------------------------------------------------ |
| `DATABASE_UNAVAILABLE` | Kết nối, dịch vụ PostgreSQL và credential đúng môi trường.                                                   |
| `CONFIGURATION_UNSAFE` | Isolation, `search_path`, timeout SQL và khóa.                                                               |
| `ROLE_UNSAFE`          | Role, quyền hạ tầng, membership và ownership. Dùng vai trò runtime đã cấp quyền giới hạn.                    |
| `SCHEMA_UNAVAILABLE`   | Phiên bản artifact, Flyway history, schema và grant runtime.                                                 |
| `redis=DEGRADED`       | Kết nối, ACL và namespace Redis. Khi DB sẵn sàng, kiểm fallback SQL cho giá và bộ đếm cục bộ cho rate limit. |

DB phải sẵn sàng trước khi API nhận request hoặc worker bắt đầu job. Readiness nền cần đi cùng kiểm dữ liệu/cấu hình mở bán. Dùng mã lỗi và request ID để đối chiếu log, giữ credential, SQL nhạy cảm, cookie và token ngoài report.

## Triển khai và smoke

1. Xác minh môi trường đích và xác định revision, artifact hiện tại, bản sẽ triển khai và bản có thể quay lui. Tra [mẫu hạ tầng staging](../scripts/operations/staging/), env riêng cho hạ tầng/API/worker, systemd units và cấu hình Nginx trong thư mục đó. Các file mẫu dùng placeholder. Secret, origin, quyền file và thông số thật lấy từ cấu hình được duyệt của môi trường.
2. Đối chiếu backup và khả năng phục hồi, rồi chạy migration, grant và các bước dữ liệu cần thiết. Triển khai API và worker cùng release. Kiểm tiến trình, loopback binding, kết nối riêng đến DB/Redis và log readiness. Với proxy, xác minh HTTPS, origin, peer tin cậy và xử lý header forwarded trước lúc mở lưu lượng.
3. Chạy smoke trên staging bằng tài khoản thử của từng vai. Đặt `$stagingOrigin` theo origin staging, `$testOwner` và `$testOperator` theo tên tài khoản thử. Script yêu cầu HTTPS với chứng chỉ được trust và đọc mật khẩu tại prompt. Kết quả chứa status, request ID và thời gian. Kiểm cookie thật bằng browser trong lượt riêng.

   ```powershell
   pwsh -NoProfile -File scripts/operations/Smoke-Https.ps1 -Origin $stagingOrigin -Username $testOwner -ExpectedRole owner
   pwsh -NoProfile -File scripts/operations/Smoke-Https.ps1 -Origin $stagingOrigin -Username $testOperator -ExpectedRole operator
   ```

4. Đối chiếu luồng public/Admin, cờ nhận đơn và provider theo checklist Cane-MVP. Ghi revision, artifact, trạng thái, request ID và phạm vi đã kiểm. Với lỗi rate limit khi login, chờ theo `Retry-After` trước khi thử lại. Dùng môi trường cô lập để kiểm Redis/DB lỗi và nguồn IP giả.

Kiểm cấu hình staging trên máy local bằng [`Test-StagingConfiguration.ps1`](../scripts/operations/Test-StagingConfiguration.ps1), dùng DB và Redis thử riêng. Kiểm này bổ sung cho [`Test-Backend.ps1`](../scripts/Test-Backend.ps1). Smoke HTTP local, smoke HTTPS và nghiệm thu bằng browser là ba lượt kiểm khác nhau.

## Quay lui và phục hồi

Khi triển khai lỗi ở schema, quyền, TLS hoặc smoke, dừng nhận ghi theo runbook Cane-MVP. Để quay lui ứng dụng, dừng API và worker, chọn release đã xác nhận tương thích schema và key ring, chuyển release pointer, khởi động cả hai rồi chạy lại smoke. Bảo toàn database, Flyway history và key ring cần cho những link còn hiệu lực. [Kết quả diễn tập quay lui](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp07/wp07-execution.md#wp07-rollback-drill)

Sao lưu production dùng [script và service/timer trong repo](../scripts/operations/production/). Khôi phục database hoặc PITR theo [runbook Cane-MVP](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md). Giữ API cô lập và worker tắt gửi khi phục hồi. Áp migration tương thích, đối chiếu tiền, tồn, outbox và quyết định xóa dữ liệu trước khi phục vụ lại. Bảo toàn log và bằng chứng cần thiết, đã che dữ liệu nhạy cảm.

Tác vụ xóa thông tin giao nhận dùng [`recipient-retention.py`](../scripts/operations/recipient-retention.py) dưới quyền vận hành. Dùng `candidates` và `preview` để rà, `apply` để áp quyết định đã duyệt, `replay` để áp lại sau phục hồi. Hai lệnh ghi cần journal nằm ngoài DB và SHA-256 của bản đã duyệt. [Chính sách lưu và xóa dữ liệu](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md#data-retention-policy)

## Thử thông báo cục bộ

1. Dựng [môi trường local](local-development.md) hoặc database thử riêng. API và worker dùng cùng `PUBLIC_ORIGIN`, `LINK_SECRETS` và `LINK_ACTIVE_KID`.
2. Chạy [`Prepare-Wp05.ps1`](../scripts/dev/Prepare-Wp05.ps1) với `-InputFile` và `-Destination` riêng ngoài Git. Helper nhận origin loopback và sinh `settings.dev.json`, `worker.dev.env` cùng file ghi chú. Nạp settings đó bằng `Initialize-Wp02.ps1 -Environment local -Settings <settings.dev.json>` trên DB thử đã chọn.
3. Chạy `docker compose -f compose.notifications.yaml up -d`. Mailpit nhận SMTP mặc định ở cổng `1025`, giao diện local ở `http://127.0.0.1:8025`. Chạy `./scripts/Run-Local.ps1 -Mode worker -NotificationEnvFile <worker.dev.env>` với `NOTIFICATIONS_ENABLED=true`, `SMTP_MODE=capture`, `TELEGRAM_MODE=mock` và thư mục capture ngoài repo.
4. Tạo đơn giả lập trên FE, kiểm nội dung Mailpit, link xem đơn và kết quả Telegram mock. Khi xong, dừng đúng tiến trình và Compose dùng cho lượt kiểm. Giữ token link, địa chỉ thử, body tin và artifact thô ngoài Git.

## Cấu hình và xử lý thông báo

### Email tiếng Việt

Với `EMAIL_LANGUAGE=vi`, worker dựng HTML cho 9 loại email khách hàng từ [các mẫu trong JAR](../src/main/resources/mail). Thư ghi nhận thanh toán (`payment_received`), đang giao (`shipped`) và liên kết xem đơn (`link_resent`) bỏ truy vấn mặt hàng, kể cả khi tạo dòng xem trước. Thư đang giao hiển thị số tiền cần trả nếu khách chưa thanh toán. Sáu loại còn lại giữ chi tiết đơn theo dữ liệu lúc đặt. Trạng thái và khoản thu hoặc hoàn lấy theo sự kiện. Mẫu không chứa thông tin người nhận hay ghi chú nội bộ. Link xem đơn dùng `PUBLIC_ORIGIN` và phiên bản còn hiệu lực tại lúc gửi.

[Mẫu thư chủ cửa hàng](../src/main/resources/mail/owner.html) và [bản văn bản thuần](../src/main/resources/mail/owner.txt) dùng cho đơn mới, nhắc chuyển khoản và cảnh báo vận hành. Cả lần nhắc đầu và các lần nhắc lại đều dùng chung mẫu. Nút xử lý mở `PUBLIC_ORIGIN/admin/orders` và yêu cầu đăng nhập. Thư có đơn liên quan chỉ hiện bốn số cuối của điện thoại. Đơn đã ẩn danh bỏ thông tin người nhận. Thư về khoản thu chưa xác minh bỏ mã đơn và chi tiết đơn hàng. Thư chờ hoàn ghi tổng đơn để chủ cửa hàng đối chiếu khoản chính trước khi hoàn.

| Email chủ cửa hàng | Sản phẩm |
|---|---|
| Đơn mới, đơn đã xác nhận chờ chuẩn bị | Tên, số lượng, quy cách, giá và ảnh theo SKU nếu có |
| Đang chuẩn bị quá lâu, khách chưa đến lấy | Tên và số lượng |
| Nhắc chuyển khoản, yêu cầu hủy, lỗi giao, COD chưa thu, chờ hoàn, đối soát, liên kết hết hạn, lỗi gửi | Bỏ truy vấn mặt hàng và tên sản phẩm trong dòng xem trước |

Mẫu CANE mới áp dụng khi `EMAIL_LANGUAGE=vi`. Cấu hình `en` vẫn dùng định dạng cũ. Dùng dữ liệu giả lập để kiểm tra thư tiếng Việt. Với đơn tại quầy, kiểm tra phương thức thanh toán và bảo đảm thư chủ cửa hàng không hiện phí giao hàng. Với cảnh báo không có đơn, đối chiếu mã khoản thu hoặc mã thông báo và hướng dẫn xử lý.

Khi kiểm trên Mailpit, đối chiếu phần văn bản và HTML. Worker nhúng PNG từ `mail/images/` bằng Content-ID, mỗi ảnh một lần trong thư dù được dùng lại. Ảnh sản phẩm chọn theo SKU. SKU chưa có ảnh vẫn hiển thị tên và giá. Kiểm cả trường hợp liên kết hết hạn và khi thiết bị chặn ảnh.

### Telegram cho chủ cửa hàng

Với `EMAIL_LANGUAGE=vi`, worker dùng [một mẫu tin](../src/main/resources/telegram/owner.html) cho đơn mới, nhắc chuyển khoản và cảnh báo. Tin ghi thời điểm sự kiện theo giờ Việt Nam. Mã đơn có thể sao chép. Nút **Mở danh sách đơn hàng** dẫn tới `PUBLIC_ORIGIN/admin/orders`, yêu cầu đăng nhập quản trị. Thông báo không kèm ảnh, thông tin cá nhân, chứng từ, ghi chú hoặc liên kết xem đơn của khách.

- Chỉ tin đơn mới tải các mặt hàng. Tin hiển thị tối đa 6 dòng kèm thành tiền và số mặt hàng còn lại. Số tiền lấy từ toàn bộ đơn lúc đặt. Đơn giao tận nơi có tạm tính và phí giao hàng. Vị trí chỉ gồm phường, xã hoặc tên điểm nhận.
- Tin nhắc chuyển khoản có thời điểm đặt, mốc kiểm tra và số tiền. Tin nhắc xử lý đơn dùng mốc bắt đầu chờ lưu trong sự kiện nếu có. Tin chờ hoàn ghi **Tổng đơn** để chủ shop đối chiếu khoản chính trước khi hoàn.
- Tin đối soát dùng số tiền trong sự kiện khoản thu. Tin nhắc đối soát định kỳ lấy số tiền từ bản ghi khoản thu. Nếu chưa xác minh liên kết, tin bỏ mã đơn. Tin báo lỗi nêu kênh gửi thất bại. Tám ký tự đầu của mã khoản thu hoặc mã thông báo giúp tìm bản ghi trong **Đối soát** hoặc **Lỗi gửi**.
- Kiểm tra bằng `TELEGRAM_MODE=mock` với dữ liệu giả lập. Trong tệp `*.telegram.json` ở thư mục capture, đối chiếu `text`, `parse_mode=HTML` và nút trong `reply_markup.inline_keyboard` với [Telegram Bot API](https://core.telegram.org/bots/api#sendmessage). Mock không gọi mạng. Cơ chế kiểm tra lại điều kiện nhắc, người nhận và số lần thử giữ nguyên.

### Cấu hình dùng chung

| Nhóm      | Cấu hình                                                                                                                   |
| --------- | -------------------------------------------------------------------------------------------------------------------------- |
| Bật gửi   | `NOTIFICATIONS_ENABLED`, mặc định tắt.                                                                                     |
| SMTP      | `SMTP_MODE`, `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`. Live dùng STARTTLS và xác minh chứng chỉ.         |
| Email     | `EMAIL_FROM`, `EMAIL_FROM_NAME`, `EMAIL_REPLY_TO`, `EMAIL_FEEDBACK_TO`, `EMAIL_LANGUAGE` (`vi` hoặc `en`).                 |
| Telegram  | `TELEGRAM_MODE` (`mock` hoặc `live`), `TELEGRAM_BOT_TOKEN` cho live, `NOTIFICATION_CAPTURE_DIRECTORY` ngoài repo cho mock. |
| Recipient | `settings.owner_notify` chứa email và chat ID của Owner. Địa chỉ khách lấy từ đơn tương ứng.                               |

Khi đổi nhà cung cấp, xác minh sender, SPF/DKIM/DMARC, quyền SMTP, bot/chat và origin HTTPS trước khi chuyển lưu lượng. Sau khi được phép gửi thử, kiểm tiếp nhận, timeout và đường retry trên kênh được duyệt. Sửa env cần restart worker. Thay settings qua luồng Admin. Recipient và channel của dòng đã enqueue được giữ khi retry. [Spring Boot Mail](https://docs.spring.io/spring-boot/reference/io/email.html) · [Telegram Bot API](https://core.telegram.org/bots/api#sendmessage)

Worker claim theo lô và lease rồi gọi provider ngoài transaction. Provider có thể đã nhận dù worker chưa kịp đánh dấu `sent`, vì vậy retry có thể gửi trùng. Dùng outbox ID, trạng thái, attempt, lease và log đã che dữ liệu để đối chiếu. `sent`, `skipped` và `exhausted` là trạng thái kết thúc. Luồng resend của Owner tạo thông báo mới khi phù hợp.

Các job khác gồm nhắc chuyển khoản thủ công, nhắc tồn đọng và dọn phiên nhân viên hết hạn. Job nhắc chuyển khoản giữ nguyên trạng thái đơn và tồn. Khi điều tra, đối chiếu mốc nhắc và event nguồn với [thiết kế xử lý](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-processing-design.md) và [hồ sơ vận hành worker](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp06/wp06-execution.md).
