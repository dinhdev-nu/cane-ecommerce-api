<p align="right">
  <strong>Tiếng Việt</strong> · <a href="README.en.md">English</a>
</p>

<p align="center">
  <a href="docs/asset/readme/backend-banner.png"><img src="docs/asset/readme/backend-banner.png" width="1000" alt="CANE backend: one build, two runtimes; API, PostgreSQL and worker"></a>
</p>

<p align="center">
  <img src="docs/asset/readme/cane-logo.png" width="180" height="56" alt="CANE">
</p>

<h1 align="center">Cane API &amp; Worker Ecommerce</h1>

<p align="center">
  Backend cho CANE Ecommerce: đặt hàng, quản lý tiền và tồn kho,<br>cùng worker gửi thông báo và xử lý công việc nền.
</p>

<p align="center">
  <a href="#architecture">Kiến trúc</a> ·
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-web">Frontend</a> ·
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/README.md">Tài liệu hệ thống</a> ·
  <a href="https://cane.tbdinh.xyz/">Website</a>
</p>

<p align="center">
  <a href="pom.xml"><img src="https://img.shields.io/badge/Java-25-ED8B00?style=flat&amp;logo=openjdk&amp;logoColor=white" alt="Java 25 — OpenJDK"></a>
  <a href="pom.xml"><img src="https://img.shields.io/badge/Spring_Boot-4.1.2-6DB33F?style=flat&amp;logo=springboot&amp;logoColor=white" alt="Spring Boot 4.1.2"></a>
  <a href="compose.yaml"><img src="https://img.shields.io/badge/PostgreSQL-18.6-4169E1?style=flat&amp;logo=postgresql&amp;logoColor=white" alt="PostgreSQL 18.6"></a>
  <a href="compose.yaml"><img src="https://img.shields.io/badge/Redis-8.10.3-FF4438?style=flat&amp;logo=redis&amp;logoColor=white" alt="Redis 8.10.3"></a>
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-api/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/dinhdev-nu/cane-ecommerce-api/ci.yml?branch=main&amp;style=flat&amp;logo=githubactions&amp;logoColor=white&amp;label=CI" alt="Backend CI — GitHub Actions"></a>
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-api/releases/tag/v1.0.0"><img src="https://img.shields.io/badge/version-v1.0.0-217A58?style=flat" alt="Phiên bản v1.0.0"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-217A58?style=flat" alt="Mã nguồn: MIT"></a>
</p>

<a name="live-demo"></a>

## <img src="docs/asset/readme/sections/demo.gif" width="80" height="80" align="absmiddle" alt=""> Live Demo

<table align="center" width="760">
<tr><td width="760">
  <video src="https://github.com/user-attachments/assets/5077e7a9-e430-4ef6-be49-149d2cb0054a" controls playsinline preload="metadata" width="760" poster="docs/asset/readme/backend-live-demo-poster.png" aria-label="Chạy backend CANE từ clone mới đến gọi API public">
    <track kind="chapters" src="docs/asset/readme/backend-live-demo.chapters.vtt" srclang="vi" label="Tiếng Việt">
    <a href="docs/asset/readme/backend-live-demo.mp4">Mở video MP4</a>
  </video>
</td></tr>
</table>

Video thao tác PowerShell thật: clone, Docker, migration, build và unit test, seed, API/worker, rồi gọi sáu API public. Giữ nguyên tốc độ gõ lệnh và nhấn Enter; tăng tốc phần kết quả và chờ.

[Xem video demo · 4:43 · 1080p](docs/asset/readme/backend-live-demo.mp4) · [Hướng dẫn và mốc thời gian](docs/local-development.md#live-demo)

<a name="system"></a>

## <img src="docs/asset/readme/sections/system.gif" width="80" height="80" align="absmiddle" alt=""> Vai trò của backend

CANE xử lý đơn hàng và tiền/tồn trong PostgreSQL, rồi giao việc gửi thông báo cho worker. Cách tách này giữ kết quả đặt hàng độc lập với lỗi của nhà cung cấp email hoặc Telegram.

- **Mua hàng:** giá công khai, báo giá theo địa chỉ/nhận tại cửa hàng, tạo đơn và liên kết xem đơn riêng.

- **Vận hành:** xử lý đơn, thay đổi giá/tồn, ghi nhận khoản thu, đối soát và hoàn tiền theo quyền Owner/Operator.

- **Tác vụ nền:** gửi email cho khách/Owner, Telegram tới chat Owner đã cấu hình; nhắc việc và dọn phiên hết hạn.

Bản hiện tại nhận **COD và chuyển khoản xác nhận thủ công**. Tự động xác nhận ngân hàng và cổng thanh toán trực tuyến chưa được tích hợp.

<p align="center">
  <a href="docs/asset/readme/system-context.png"><img src="docs/asset/readme/system-context.png" width="880" alt="Khách và nhân viên dùng FE; API và worker kết nối tới email và Telegram"></a>
</p>

<a name="architecture"></a>

## <img src="docs/asset/readme/sections/architecture.gif" width="80" height="80" align="absmiddle" alt=""> Kiến trúc backend

Một codebase Spring Boot, **một JAR chạy thành hai tiến trình**. Năm mô-đun nghiệp vụ là `catalog`, `checkout`, `orders`, `payments`, `admin`; `support`, `bootstrap` và `worker` cung cấp cơ chế dùng chung và runtime.

<p align="center">
  <a href="docs/asset/readme/application-architecture.png"><img src="docs/asset/readme/application-architecture.png" width="880" alt="API gọi application service; transaction ghi đơn, tồn, tiền, audit và outbox; worker gửi sau commit"></a>
</p>

- Application service sở hữu transaction; Spring JDBC/SQL truy cập dữ liệu. Đơn, thay đổi kho, sự kiện và outbox liên quan được ghi cùng transaction.

- Worker đọc outbox đã commit rồi gửi tới provider; thao tác mạng nằm ngoài transaction giữ khóa.

- PostgreSQL giữ dữ liệu nghiệp vụ và phiên đăng nhập. Redis chỉ phục vụ cache giá công khai và bộ đếm giới hạn tần suất.

[Xem quy tắc transaction](docs/api-integration.md#phiên-admin-và-chống-thực-hiện-lặp) · [Outbox và biên nhận](docs/operations.md#cấu-hình-và-xử-lý-thông-báo)

<a name="local-development"></a>

## <img src="docs/asset/readme/sections/bootstrap.gif" width="80" height="80" align="absmiddle" alt=""> Khởi chạy local

**Cần có:** PowerShell 7, Temurin **25.0.5+8**, Docker Engine **29.9.2** và Compose **5.6.1**. Repo tải Maven **3.10.0** qua Wrapper; lần đầu cần mạng để tải công cụ, dependency và image.

```powershell
git clone https://github.com/dinhdev-nu/cane-ecommerce-api.git
cd cane-ecommerce-api
pwsh -File scripts/Test-Toolchain.ps1
```

<a name="flyway-và-wp01"></a>

**Lần đầu:** làm theo [hướng dẫn dựng local](docs/local-development.md) để tạo cấu hình riêng, khởi động PostgreSQL/Redis, migrate, cấp quyền, nạp dữ liệu thử và tạo HMAC key ring. Compose ở gốc repo chỉ chạy DB/Redis; API và worker chạy bằng Java trên máy.

<a name="chạy-api-và-worker"></a>

Sau khi chuẩn bị, nạp `PUBLIC_ORIGIN`, `LINK_SECRETS`, `LINK_ACTIVE_KID` theo hướng dẫn vào **cả hai terminal** tại gốc repo:

| Terminal | Lệnh                                   | Kết quả                          |
| -------- | -------------------------------------- | -------------------------------- |
| API      | `./scripts/Run-Local.ps1 -Mode api`    | HTTP tại `http://127.0.0.1:8080` |
| Worker   | `./scripts/Run-Local.ps1 -Mode worker` | Scheduler, không mở HTTP         |

Kiểm API bằng `Invoke-RestMethod http://127.0.0.1:8080/api/v1/prices`. Tạo Owner local bằng [CLI nhân viên](docs/data-maintenance.md#tài-khoản-nhân-viên) để dùng Admin; không có tài khoản hay mật khẩu mặc định.

<a name="api"></a>

## <img src="docs/asset/readme/sections/endpoints.gif" width="80" height="80" align="absmiddle" alt=""> Sử dụng API

Các đường dẫn dưới đây tính từ `/api/v1`. Tham số, DTO và lỗi chi tiết nằm trong [đặc tả API](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-api-design.md).

| Endpoint                   | Mục đích                           | Quyền                                                  |
| -------------------------- | ---------------------------------- | ------------------------------------------------------ |
| `GET /shop`, `GET /prices` | Cấu hình mua hàng và giá hiện hành | Công khai                                              |
| `POST /checkout/quote`     | Tính báo giá, kiểm điều kiện mua   | Công khai                                              |
| `POST /orders`             | Tạo đơn, kiểm lại giá/tồn          | `Idempotency-Key`                                      |
| `GET /guest/order`         | Đọc một đơn qua liên kết riêng     | Bearer token HMAC                                      |
| `/admin/*`                 | Đơn, khoản thu, kho và cài đặt     | Session + quyền; Origin/CSRF cho request theo hợp đồng |

<details open>
<summary><strong>Ví dụ PowerShell: xem giá và lấy báo giá nhận tại cửa hàng</strong></summary>

```powershell
$api = 'http://127.0.0.1:8080/api/v1'
Invoke-RestMethod "$api/prices"

$body = @{
  items = @(@{ sku = 'cane-juice-bottle'; quantity = 1 })
  fulfillmentMethod = 'pickup'
  address = $null
  paymentMethod = 'cod'
} | ConvertTo-Json -Depth 4

Invoke-RestMethod "$api/checkout/quote" -Method Post `
  -ContentType 'application/json' -Body $body
```

Báo giá không giữ hàng. API kiểm lại khi tạo đơn; `QUOTE_CHANGED` yêu cầu người mua xác nhận lại. Khi thử lại thao tác tạo đơn, giữ nguyên key và body theo [hợp đồng checkout](docs/api-integration.md#catalog-và-checkout).

</details>

<a name="configuration"></a>

## <img src="docs/asset/readme/sections/persistence.gif" width="80" height="80" align="absmiddle" alt=""> Cấu hình và dữ liệu

[`.env.example`](.env.example) mô tả cấu hình. `Run-Local.ps1` đọc credential local trong `.local/dev.env`; origin và HMAC được kế thừa từ môi trường tiến trình.

| Nhóm           | Biến chính                                                                     | Vai trò                                          |
| -------------- | ------------------------------------------------------------------------------ | ------------------------------------------------ |
| Runtime        | `CANE_ENVIRONMENT`, Spring profiles                                            | Chọn môi trường và `api` / `worker`              |
| PostgreSQL     | `CANE_DB_URL`, `CANE_DB_USER`, `CANE_DB_PASSWORD`                              | Credential riêng cho từng runtime                |
| Redis          | `CANE_REDIS_HOST`, `CANE_REDIS_PORT`, `CANE_REDIS_USER`, `CANE_REDIS_PASSWORD` | Cache và rate limit                              |
| Origin và link | `PUBLIC_ORIGIN`, `LINK_SECRETS`, `LINK_ACTIVE_KID`                             | Origin FE chính xác và key ring chung API/worker |
| Thông báo      | `NOTIFICATIONS_ENABLED`, `SMTP_*`, `EMAIL_*`, `TELEGRAM_*`                     | Worker; gửi thật cần cấu hình provider riêng     |

Thông báo local **mặc định tắt**. Khi bật gửi thử, dùng [SMTP capture và Telegram mock](docs/operations.md#thử-thông-báo-cục-bộ); các chế độ này không dùng cho staging/production.

- **Migration:** [`src/main/resources/db/migration/core/`](src/main/resources/db/migration/core), chạy riêng bằng role migration. Runtime không tự migrate.

- **Dữ liệu thử:** catalog/settings ở `scripts/dev/`, stock fixture ở `src/test/resources/catalog/wp02/`; chỉ dùng local/test.

- **Dữ liệu vận hành:** dùng [luồng seed, nhập tồn và cấu hình shop](docs/data-maintenance.md). Giữ secret ngoài Git và tách khỏi dữ liệu mẫu.

<a name="testing"></a>

## <img src="docs/asset/readme/sections/verification.gif" width="80" height="80" align="absmiddle" alt=""> Kiểm thử

| Kiểm tra                                       | Lệnh PowerShell tại gốc repo                                  |
| ---------------------------------------------- | ------------------------------------------------------------- |
| Unit test và kiểm định dạng                    | `.\mvnw.cmd -B -ntp test`                                     |
| Đóng gói JAR, kèm unit test                    | `.\mvnw.cmd -B -ntp package`                                  |
| Toàn bộ unit/integration trên DB và Redis thật | `pwsh -File scripts/Test-Backend.ps1`                         |
| Cấu hình kiểu staging trên hạ tầng thử riêng   | `pwsh -File scripts/operations/Test-StagingConfiguration.ps1` |

Trên Linux dùng `./mvnw` thay `.\mvnw.cmd`. `*Test` chạy Surefire; `*IT` chạy Failsafe. Integration cần Docker. JAR và báo cáo nằm trong `target/`; [CI](https://github.com/dinhdev-nu/cane-ecommerce-api/actions/workflows/ci.yml) lưu bằng chứng kiểm thử theo workflow.

<a name="deployment"></a>

## <img src="docs/asset/readme/sections/deployment.gif" width="80" height="80" align="absmiddle" alt=""> Triển khai

Nginx phục vụ một origin HTTPS, chuyển trang tới Next.js và `/api/v1` tới API. Trên VM, API và worker dùng chung JAR nhưng có systemd service, credential DB và file môi trường riêng.

<p align="center">
  <a href="docs/asset/readme/deployment-topology.png"><img src="docs/asset/readme/deployment-topology.png" width="880" alt="Nginx, FE, API, worker, PostgreSQL và Redis trên Lightsail; pgBackRest gửi backup/WAL tới S3"></a>
</p>

Luồng phát hành: **kiểm thử → đóng gói JAR/checksum → chuẩn bị cấu hình → migrate/cấp quyền → khởi động dịch vụ → smoke HTTPS → mở lưu lượng**. Theo [runbook triển khai](docs/operations.md#triển-khai-và-smoke) và [vận hành production](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md) để thực hiện trên đúng môi trường.

Backup dùng pgBackRest/WAL tới S3; phục hồi và rollback phải đối chiếu schema, tiền thực tế và dữ liệu sau điểm khôi phục. [Script backup production](scripts/operations/production) · [Kế hoạch PITR](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/pm/wp07-s3-pitr-plan.md)

<a name="documentation"></a>

## <img src="docs/asset/readme/sections/reference.gif" width="80" height="80" align="absmiddle" alt=""> Tài liệu kỹ thuật

| Cần tra                              | Tài liệu                                                                                                                                                                                                        |
| ------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| Từ clone mới tới API/worker local    | [Local development](docs/local-development.md)                                                                                                                                                                  |
| Cấu trúc dự án                       | [Mô-đun, phân lớp và vị trí đặt code](docs/project-structure.md)                                                                                                                                                |
| Auth, session và tài khoản nhân viên | [Auth](docs/api-integration.md#phiên-admin-và-chống-thực-hiện-lặp) · [Staff CLI](docs/data-maintenance.md#tài-khoản-nhân-viên)                                                                                  |
| Checkout và tiền                     | [Checkout](docs/api-integration.md#catalog-và-checkout) · [Thanh toán thủ công](docs/api-integration.md#tiền-và-xử-lý-đơn)                                                                                      |
| Worker và thông báo                  | [Email/Telegram](docs/operations.md#thử-thông-báo-cục-bộ) · [Tác vụ vận hành](docs/operations.md#cấu-hình-và-xử-lý-thông-báo)                                                                                   |
| Schema, quyền và readiness           | [Migration và quyền runtime](docs/data-maintenance.md#migration-và-quyền-runtime) · [Readiness](docs/operations.md#chẩn-đoán-startup)                                                                           |
| Hợp đồng hệ thống và nghiệm thu      | [Cane-MVP](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/README.md) · [Hồ sơ WP07](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp07/wp07-execution.md)              |
| Bàn giao và bảo trì                  | [Hướng dẫn bàn giao](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/tai-lieu-goc/README.md) · [Vận hành](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md) |

Repo tài liệu hệ thống hiện private; cần quyền truy cập để mở các link Cane-MVP.

<a name="contributing-and-security"></a>

## <img src="docs/asset/readme/sections/collaboration.gif" width="80" height="80" align="absmiddle" alt=""> Đóng góp & bảo mật

Đọc [hướng dẫn đóng góp](CONTRIBUTING.md) trước khi mở Issue hoặc PR.

1. Mở Issue để thống nhất thay đổi lớn, rồi tạo nhánh từ `main`.

2. Giữ ranh giới mô-đun, transaction và migration đã phát hành. Bổ sung kiểm thử đúng hành vi; chạy các lệnh liên quan ở [mục kiểm thử](#testing).

3. Gửi PR có mô tả vấn đề, cách sửa và kết quả kiểm tra.

Báo lỗ hổng theo [chính sách bảo mật](SECURITY.md). Loại bỏ mật khẩu, cookie, CSRF, HMAC link và dữ liệu khách khỏi Issue, PR, log và ảnh.

<a name="license"></a>

## <img src="docs/asset/readme/sections/license.gif" width="80" height="80" align="absmiddle" alt=""> Giấy phép

Mã nguồn và tài liệu do dự án sở hữu trong repo BE được phát hành theo [MIT](LICENSE). Repo FE và tài liệu hệ thống có phạm vi giấy phép riêng.

Dependency, logo công nghệ và tài nguyên bên thứ ba giữ giấy phép và thông báo của chủ sở hữu. Logo CANE, banner, sơ đồ và video giữ các quyền của tài nguyên bên trong; MIT không cấp quyền thương hiệu hay tái cấp phép tài nguyên bên thứ ba.
