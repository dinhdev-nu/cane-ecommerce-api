# Cấu trúc dự án Cane Backend

Cane Backend dùng Java, Spring Boot, Spring JDBC, PostgreSQL và Redis. Một JAR hỗ trợ hai vai trò runtime là API và worker, cùng các điểm vào CLI cho lệnh vận hành. Các cây bên dưới chỉ ra package đang dùng, file đầu mối và nơi đặt code khi mở rộng dự án.

- [Gốc repo và runtime](#gốc-repo-và-runtime)
- [Các mô-đun nghiệp vụ](#các-mô-đun-nghiệp-vụ)
- [Bootstrap, support và worker](#bootstrap-support-và-worker)
- [Phân lớp và hướng gọi](#phân-lớp-và-hướng-gọi)
- [Lần theo các luồng thực tế](#lần-theo-các-luồng-thực-tế)
- [Migration và kiểm thử](#migration-và-kiểm-thử)

## Gốc repo và runtime

```text
.
├── .github/workflows/ci.yml               # Kiểm backend, staging và export catalog
├── .mvn/                                  # Cấu hình JVM và Maven Wrapper
├── docs/
│   ├── project-structure.md
│   ├── local-development.md               # Dựng API và worker từ clone mới
│   ├── local-development.en.md
│   ├── api-integration.md                 # Tích hợp API, auth, retry và ghi dữ liệu
│   ├── data-maintenance.md                # Migration, grant và lệnh quản lý dữ liệu
│   ├── operations.md                      # Runtime, triển khai, backup và thông báo
│   └── asset/readme/
├── scripts/
│   ├── New-LocalEnvironment.ps1
│   ├── Run-Local.ps1
│   ├── Test-Backend.ps1
│   ├── Test-Toolchain.ps1
│   ├── catalog/                           # Seed SKU, nhập tồn đầu và export cho FE
│   ├── database/                          # Migrate-Core.ps1 và Grant-Runtime.sql
│   ├── dev/                               # Init hạ tầng và nạp dữ liệu môi trường thử
│   ├── staff/                             # Manage-Staff.ps1
│   └── operations/
│       ├── staging/                       # Compose, systemd, mẫu env và reverse proxy
│       └── production/                    # Script, service và timer sao lưu
├── src/
│   ├── main/
│   │   ├── java/vn/cane/
│   │   └── resources/
│   └── test/
│       ├── java/vn/cane/
│       └── resources/
├── .env.example
├── compose.yaml                           # PostgreSQL và Redis cho local
├── compose.notifications.yaml             # Hạ tầng thử gửi email local
├── pom.xml                                # Dependency, formatter và test lifecycle
├── mvnw
├── mvnw.cmd
└── README.md
```

```text
src/main/resources/
├── application.yml                        # Cấu hình chung
├── application-api.yml
├── application-worker.yml
├── application-local.yml
├── application-staging.yml
├── application-production.yml
├── mail/                                  # Mẫu email tiếng Việt và PNG nhúng trong thư
├── telegram/                              # Mẫu tin vận hành tiếng Việt cho chủ cửa hàng
├── META-INF/spring.factories              # Đăng ký RuntimeModeInitializer
└── db/migration/core/                     # SQL versioned và hướng dẫn migration
```

- `CaneApplication.java` khởi động Spring Boot cho API hoặc worker. Script vận hành chọn class CLI riêng, chẳng hạn `StaffCommand` hoặc `InitialStockCli`, qua `PropertiesLauncher`. `RuntimeModeInitializer` yêu cầu đúng một môi trường trong `local`, `test`, `staging`, `production` và một vai trò trong `api`, `worker`. Profile kiểm thử có cấu hình bổ sung trong `src/test/resources/application-test.yml`.
- API phục vụ HTTP. Worker chạy lịch, nhắc việc, dọn phiên và xử lý hàng đợi thông báo. Hai runtime dùng cùng JAR và role DB riêng. Bootstrap kiểm hạ tầng, schema và quyền trước khi tiếp nhận request hoặc chạy job.
- PostgreSQL lưu dữ liệu nghiệp vụ, phiên, biên nhận và outbox. Redis phục vụ cache giá công khai và bộ đếm rate limit. Hai cơ chế này có đường dự phòng tương ứng ở Catalog và `support/ratelimit/`.
- Script là điểm chạy và nạp cấu hình cho môi trường. CLI nghiệp vụ gọi application service và adapter sẵn có. Giữ SQL migration và grant trong luồng DB riêng. [Dựng local](local-development.md) · [Chẩn đoán startup](operations.md#chẩn-đoán-startup)

## Các mô-đun nghiệp vụ

Các package trong cây này nằm dưới `src/main/java/vn/cane/`. Tên file trong mỗi nhánh là điểm bắt đầu khi đọc code.

```text
src/main/java/vn/cane/
├── CaneApplication.java
├── admin/                                 # Staff, session, quyền và cấu hình shop
│   ├── api/                               # AdminAuthController, AdminSettingsController, PublicShopController
│   ├── application/                       # StaffLoginService, StaffSessionService, AdminSettingsService
│   ├── domain/                            # StaffRole, StaffActor, LoginLock, SessionToken
│   └── infrastructure/                    # JDBC cho staff, session và settings
│       ├── cli/                           # StaffCommand và prompt mật khẩu
│       └── security/                      # Cookie, session filter, Origin và CSRF
├── catalog/                               # SKU, giá, tồn và sổ biến động tồn
│   ├── api/                               # PublicPricesController, AdminCatalogController
│   ├── application/                       # PublicPricesService, AdminCatalogService, CheckoutCatalog
│   ├── domain/                            # CatalogSkus, PublicPrice
│   └── infrastructure/                    # JDBC đọc/khóa SKU, ledger và Redis cache giá
│       └── cli/                           # CatalogContractCli, CatalogSeedCommand, InitialStockCli
├── checkout/                              # Báo giá, vùng/phí giao và điều kiện mua
│   ├── api/                               # QuoteController
│   ├── application/                       # QuoteService, CheckoutPolicy, CheckoutInputs
│   └── domain/                            # CheckoutInput, Quote
├── orders/                                # Tạo đơn, snapshot, vòng đời và quyền truy cập đơn
│   ├── api/                               # PlaceOrder, guest, vòng đời, admin read/link và thao tác tiền
│   ├── application/                       # PlaceOrderService, OrderLifecycleService, OrderMoneyService, OrderLinkService
│   ├── domain/                            # OrderLinkState và lỗi nghiệp vụ
│   └── infrastructure/                    # JDBC đọc, khóa và ghi đơn
│       └── security/                      # HmacOrderLinkTokens và LinkKeyRing
├── payments/                              # Khoản thu, đối soát, hoàn và quy tắc tiền
│   ├── api/                               # PaymentListController
│   ├── application/                       # ReceiptService, PaymentReadService và contract về khoản thu
│   ├── domain/                            # MoneyPolicy, BankEvidence, PaymentReceipt
│   └── infrastructure/                    # JDBC cho khoản thu, khóa và dữ liệu thông báo
├── bootstrap/
├── support/
└── worker/
```

- `checkout` lấy giá, tồn, cấu hình từ contract của Catalog và Admin. `orders` điều phối ghi đơn, snapshot, kho và các thao tác tiền liên quan đến đơn. `catalog` sở hữu thay đổi tồn và ledger. `payments` sở hữu khoản thu và điều kiện đối soát/hoàn. Đi qua contract của bên sở hữu khi một giao dịch chạm nhiều mô-đun.
- `admin` sở hữu cả quyền phiên staff lẫn settings. `PublicShopController` cũng nằm ở Admin vì phục vụ projection công khai của dữ liệu shop. `OrderLinkService` nằm ở Orders vì link cấp quyền trên từng đơn. HMAC signing và key ring là adapter security của Orders.

## Bootstrap, support và worker

```text
src/main/java/vn/cane/
├── bootstrap/
│   ├── RuntimeModeInitializer.java
│   ├── InfrastructureStartupCheck.java
│   ├── InfrastructureReadiness.java
│   ├── DatabaseReadiness.java
│   ├── ApiWebConfiguration.java
│   ├── SecurityConfiguration.java
│   ├── TransactionConfiguration.java
│   ├── PasswordConfiguration.java
│   ├── OrderLinkConfiguration.java
│   ├── PricesConfiguration.java
│   ├── RateLimitConfiguration.java
│   ├── WorkerConfiguration.java
│   └── cli/                               # OperationalDatabase, cache invalidation và dev seed
├── support/
│   ├── web/                               # Request ID, JSON body, lỗi HTTP và filter rate
│   ├── validation/                        # Parse/normalize input và miền giá trị dùng chung
│   ├── transaction/                       # Transactions, AdvisoryLocks và phân loại lỗi SQL
│   ├── idempotency/                       # CanonicalOperation, IdempotentOperations và biên nhận
│   ├── audit/                             # BusinessEvent và BusinessEventWriter
│   ├── outbox/                            # Notification và OutboxWriter
│   └── ratelimit/                         # Redis counter, fallback và xác định IP
└── worker/
    ├── OperationalJobs.java               # Lịch nhắc và dọn phiên
    ├── ReminderService.java
    ├── JdbcReminderHistory.java
    ├── OutboxDispatchService.java         # Claim/lease và ghi nhận kết quả
    ├── JdbcOutboxQueue.java
    ├── NotificationDispatcher.java
    ├── NotificationSourceLoader.java
    ├── NotificationRenderer.java
    ├── EmailTemplates.java                # Bố cục email, chi tiết đơn và thư chủ cửa hàng
    ├── CustomerEmail.java                 # Tiêu đề và nội dung gửi khách theo sự kiện
    ├── OwnerAlert.java                    # Dữ kiện và hướng dẫn xử lý chung cho email và Telegram
    ├── TelegramTemplate.java              # Nội dung và hướng dẫn xử lý trên Telegram
    └── ConfiguredNotificationProvider.java
```

`bootstrap` ghép cấu hình Spring, profile và adapter. `support` cung cấp cơ chế trung tính cho các mô-đun. `support/audit/` và `support/outbox/` ghi dữ kiện do service nghiệp vụ xác định. `worker` lấy công việc từ hàng đợi, dựng nội dung và gọi provider. Chọn nơi thay đổi theo khâu chịu trách nhiệm.

## Phân lớp và hướng gọi

| Lớp              | Code thuộc lớp này                                                                       | Caller đi tiếp tới                                                             |
| ---------------- | ---------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------ |
| `api`            | Controller, DTO, validate/normalize đầu vào HTTP theo contract, mapping response và lỗi. | Application service của mô-đun.                                                |
| `application`    | Use case, guard nghiệp vụ, điều phối transaction và interface cần dùng từ hạ tầng.       | Domain, contract IO được inject và service/contract công khai của mô-đun khác. |
| `domain`         | Kiểu, enum, policy và tính toán thuần của nghiệp vụ.                                     | Các kiểu và hàm thuần, độc lập với Spring, HTTP, SQL, Redis và provider.       |
| `infrastructure` | JDBC repository, SQL bind tham số, mapping, adapter security hoặc CLI của mô-đun.        | Hạ tầng tương ứng, tham gia transaction của caller khi có.                     |

- HTTP, job và CLI đi qua service hoặc contract của nghiệp vụ. Giữ repository triển khai bên trong mô-đun sở hữu dữ liệu. `support` độc lập với nghiệp vụ và `bootstrap` chịu trách nhiệm ghép dependency. Tránh vòng gọi giữa Orders và Payments bằng cách giữ điều phối ở Orders và quy tắc tiền ở Payments.
- Dùng package chữ thường theo năng lực, tên file trùng type Java chính. Đặt tên theo trách nhiệm như `PlaceOrderService` và `JdbcOrderPlacementRepository`. Dùng constructor injection và visibility vừa đủ. Giữ helper bên cạnh chủ sở hữu, chỉ mở package hoặc interface khi có trách nhiệm cần tách.
- Dùng camelCase cho hàm, biến Java và trường JSON HTTP. Dùng snake_case trong SQL. Tên biến nên thể hiện đơn vị hoặc ý nghĩa như `amountVnd`, `stockQty` và `expiresAt`. Giữ tiền nguyên VND với kiểm giới hạn và dùng nguồn thời gian có thể kiểm soát trong test khi luồng phụ thuộc hạn hoặc thời điểm.
- Application service sở hữu transaction. `Transactions.write` dùng `READ COMMITTED`, `readSnapshot` dùng `REPEATABLE READ` và read-only. Repository giữ SQL, khóa row và mapping. Với thao tác có liên quan, giữ thứ tự actor/key → order → payment → SKU theo hợp đồng. Ghi đơn, tồn, ledger, event, biên nhận và outbox cùng transaction khi các phần này thuộc một thao tác. Gọi Redis và provider ngoài transaction ghi.
- Với POST nghiệp vụ Admin, đi qua kiểm quyền hiện hành rồi mới replay. Chuẩn hóa một command bất biến dùng cho cả hash và thao tác ghi. Dùng cơ chế retry sau rollback ở ranh giới transaction. Giữ cookie, body nhạy cảm, secret, token và dữ liệu khách ngoài log và biên nhận. [Tích hợp API và transaction](api-integration.md#phiên-admin-và-chống-thực-hiện-lặp)

## Lần theo các luồng thực tế

1. **Báo giá và tạo đơn.** `checkout/api/QuoteController.java` → `checkout/application/QuoteService.java` → `CheckoutPolicy.java`. `orders/api/PlaceOrderController.java` gọi `PlaceOrderService.java`, dùng lại policy khi tính dưới khóa và ghi qua `JdbcOrderPlacementRepository.java`. Kho đi qua contract `catalog/application/CheckoutCatalog.java`. Bắt đầu từ đây khi đổi phí giao, điều kiện báo giá hoặc tạo đơn. [Catalog và checkout](api-integration.md#catalog-và-checkout)
2. **Phiên và quyền Admin.** `admin/api/AdminAuthController.java` nhận request, `StaffLoginService.java` và `StaffSessionService.java` xử lý đăng nhập/phiên, còn `admin/infrastructure/security/` giữ cookie, filter và Origin/CSRF. `StaffAuthorization.java` kiểm quyền hiện hành cho thao tác ghi. Lệnh nhân viên đi từ `scripts/staff/Manage-Staff.ps1` qua `StaffCommand.java` đến `StaffCommandService.java`.
3. **Thu tiền, đối soát và hoàn.** `orders/api/AdminMoneyController.java` gọi `orders/application/OrderMoneyService.java`. Service điều phối thao tác theo đơn, phối hợp `payments/application/ReceiptService.java` và `payments/domain/MoneyPolicy.java`. Danh sách khoản thu đọc qua `PaymentListController.java` và `PaymentReadService.java`. [Tiền và xử lý đơn](api-integration.md#tiền-và-xử-lý-đơn)
4. **Link khách xem đơn.** `orders/api/GuestOrderController.java` gọi phần xử lý link của Orders. `OrderLinkService.java` quản lý quyền và vòng đời, `HmacOrderLinkTokens.java` giữ cơ chế ký, và `OrderLinkConfiguration.java` ghép key ring cho API/worker. Giữ kiểm quyền ghi tại ranh giới transaction của luồng. [Link xem đơn](api-integration.md#link-xem-đơn-và-hmac)
5. **Thông báo.** Use case ghi qua `support/outbox/OutboxWriter.java` cùng transaction nghiệp vụ. Trong worker, `OutboxDispatchService.java` claim/lease, `NotificationSourceLoader.java` tải dữ liệu, `NotificationRenderer.java` tạo nội dung và `ConfiguredNotificationProvider.java` gửi email hoặc Telegram ngoài transaction ghi. `NotificationDispatcher.java` ghép các bước. [Vận hành thông báo](operations.md#cấu-hình-và-xử-lý-thông-báo)
6. **Giá công khai, seed và tồn đầu.** `PublicPricesController.java` dùng `PublicPricesService.java` và `RedisPricesCache.java` với đường đọc SQL dự phòng. Seed và tồn đầu đi qua script trong `scripts/catalog/`, CLI của Catalog và `CatalogSeedService.java` hoặc `InitialStockService.java`. Khi thao tác làm đổi projection giá, invalidation chạy sau commit. [Catalog và tồn đầu](data-maintenance.md#catalog-và-tồn-đầu)

## Migration và kiểm thử

```text
src/test/
├── java/vn/cane/
│   ├── admin/                             # Auth HTTP, session, settings và quyền
│   │   ├── api/
│   │   ├── application/
│   │   ├── domain/
│   │   └── infrastructure/security/
│   ├── bootstrap/                         # Readiness, runtime và bảo vệ dữ liệu
│   │   └── cli/
│   ├── catalog/                           # Catalog, seed, tồn và CLI
│   │   ├── api/
│   │   ├── application/
│   │   └── infrastructure/cli/
│   ├── fixture/                           # TestInfrastructure và helper test dùng lại
│   ├── orders/                            # Đặt đơn, vòng đời, link và read API
│   │   ├── api/
│   │   ├── application/
│   │   └── infrastructure/security/
│   ├── payments/                          # Quy tắc và luồng tiền
│   │   ├── api/
│   │   ├── application/
│   │   └── domain/
│   ├── support/
│   │   ├── audit/
│   │   ├── idempotency/
│   │   ├── ratelimit/
│   │   ├── transaction/
│   │   ├── validation/
│   │   └── web/
│   └── worker/                            # Renderer, provider, job và dispatch
└── resources/
    ├── application-test.yml
    ├── admin/wp02/
    ├── catalog/
    │   ├── nine-skus-fixture.json
    │   └── wp02/
    ├── database/
    └── public/wp02/
```

- Schema đổi qua migration versioned mới trong `src/main/resources/db/migration/core/`. Giữ migration đã phát hành, dùng `scripts/database/Migrate-Core.ps1` để validate và migrate bằng role migration. `Grant-Runtime.sql` cấp quyền hai vai trò riêng. Runtime kiểm schema, history và quyền khi khởi động. [Migration và dữ liệu](data-maintenance.md#migration-và-quyền-runtime)
- Đặt test theo package được kiểm. `*Test` chạy qua Surefire, `*IT` chạy qua Failsafe. Dùng PostgreSQL thật cho constraint, khóa, rollback và race. Dùng Redis thật cho hành vi phụ thuộc cache hoặc bộ đếm. Fixture và cấu hình test nằm trong `src/test/`. Giữ dữ liệu mở bán và credential ngoài fixture.
- Tra `PlaceOrderIT` và `ManualPaymentsIT` khi sửa đặt đơn hoặc thanh toán, `AdminAuthIT` khi sửa session, `NotificationWorkerIT` khi sửa dispatch và `RuntimeReadinessIT` hoặc `DataProtectionIT` khi sửa runtime/migration. Dùng Maven Wrapper hoặc `scripts/Test-Backend.ps1` theo phạm vi. Workflow `.github/workflows/ci.yml` còn chạy kiểm staging, phục hồi systemd và export contract cho FE. [Hướng dẫn đóng góp](../CONTRIBUTING.md)

Tra đặc tả hệ thống trước khi thay đổi nghiệp vụ, API, schema hoặc quyền. [Thiết kế kỹ thuật Cane-MVP](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-technical-design.md)
