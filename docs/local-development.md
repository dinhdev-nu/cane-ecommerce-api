# Dựng local từ clone mới

[README](../README.md) · [English](local-development.en.md)

Dùng PowerShell 7 tại gốc repo, với toolchain trong README. Các bước tạo dữ liệu chỉ dành cho database local mới; nếu đã có môi trường, dùng cấu hình hiện hữu và kiểm trạng thái trước khi chạy lại seed/migrate.

## 1. Tạo cấu hình và khởi động DB/Redis

```powershell
if (-not (Test-Path .local/dev.env)) { ./scripts/New-LocalEnvironment.ps1 }
docker compose --env-file .local/dev.env up --detach --wait
if ($LASTEXITCODE -ne 0) { throw 'Infrastructure startup failed' }
```

Secret được sinh ngẫu nhiên trong `.local/dev.env`. Compose chỉ bind cổng loopback. Không in hoặc commit file này.

## 2. Migrate và cấp quyền runtime

```powershell
$localConfig = ConvertFrom-StringData (Get-Content -Raw -LiteralPath .local/dev.env)
$env:CANE_MIGRATION_URL = "jdbc:postgresql://127.0.0.1:$($localConfig.CANE_POSTGRES_PORT)/cane_local"
$env:CANE_MIGRATION_USER = 'cane_migrator'
$env:CANE_MIGRATION_PASSWORD = $localConfig.CANE_MIGRATION_PASSWORD
./scripts/database/Migrate-Core.ps1
if ($LASTEXITCODE -ne 0) { throw 'Migration failed' }

Get-Content -Raw scripts/database/Grant-Runtime.sql |
  docker compose --env-file .local/dev.env exec -T postgres psql -X --no-password `
    -U cane_migrator -d cane_local -v cane_api_role=cane_api `
    -v cane_worker_role=cane_worker -f /dev/stdin
if ($LASTEXITCODE -ne 0) { throw 'Runtime grants failed' }
```

## 3. Build và nạp dữ liệu thử

```powershell
$maven = if ($IsWindows) { '.\mvnw.cmd' } else { './mvnw' }
& $maven -B -ntp package
if ($LASTEXITCODE -ne 0) { throw 'Build failed' }

$env:CANE_OPERATIONS_DB_URL = $env:CANE_MIGRATION_URL
$env:CANE_OPERATIONS_DB_USER = $env:CANE_MIGRATION_USER
$env:CANE_OPERATIONS_DB_PASSWORD = $env:CANE_MIGRATION_PASSWORD
$env:CANE_API_DB_USER = 'cane_api'
$env:CANE_WORKER_DB_USER = 'cane_worker'
$env:CANE_ENVIRONMENT = 'local'
$env:CANE_REDIS_HOST = '127.0.0.1'
$env:CANE_REDIS_PORT = $localConfig.CANE_REDIS_PORT
$env:CANE_REDIS_USER = 'cane_runtime'
$env:CANE_REDIS_PASSWORD = $localConfig.CANE_REDIS_PASSWORD
./scripts/dev/Initialize-Wp02.ps1 -Environment local
if ($LASTEXITCODE -ne 0) { throw 'Local seed failed' }
```

Seed gồm chín SKU, tồn và cấu hình thử. Thông tin ngân hàng trong fixture là MOCK; không dùng để chuyển tiền. Không dùng loader này trên production hoặc chạy lại trên DB đã có đơn chỉ để đổi settings.

## 4. Tạo key ring HMAC local một lần

```powershell
$kid = 'local-dev'
$keyPath = Join-Path (Get-Location) '.local/link-keys-local.json'
$keyBytes = [Security.Cryptography.RandomNumberGenerator]::GetBytes(32)
try {
  $encoded = [Convert]::ToBase64String($keyBytes).TrimEnd('=').Replace('+','-').Replace('/','_')
  $keyMap = @{ $kid = $encoded } | ConvertTo-Json -Compress
  $stream = [IO.File]::Open($keyPath, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
  try {
    $writer = [IO.StreamWriter]::new($stream, [Text.UTF8Encoding]::new($false))
    try { $writer.Write($keyMap) } finally { $writer.Dispose() }
  } finally { $stream.Dispose() }
} finally { [Array]::Clear($keyBytes) }
```

Lệnh từ chối ghi đè. Nếu file đã có, dùng key ring và active kid hiện hữu theo [hướng dẫn HMAC](api-integration.md#link-xem-đơn-và-hmac), không sinh khóa mới để chữa lỗi startup. Bảo vệ quyền đọc file bằng ACL trên Windows hoặc quyền chỉ user vận hành trên Linux.

## 5. Chạy hai runtime

Mở hai terminal PowerShell tại gốc repo. Nạp đoạn sau vào **cả hai**. `local-dev` khớp key vừa tạo; với ring hiện hữu, dùng active kid của môi trường đó.

```powershell
$env:PUBLIC_ORIGIN = 'http://localhost:3000'
$env:LINK_SECRETS = Get-Content -Raw -LiteralPath .local/link-keys-local.json
$env:LINK_ACTIVE_KID = 'local-dev'
```

Terminal API:

```powershell
./scripts/Run-Local.ps1 -Mode api
```

Terminal worker:

```powershell
./scripts/Run-Local.ps1 -Mode worker
```

Worker mặc định không gửi thông báo. API chạy ở `http://127.0.0.1:8080`. Nếu FE dùng origin khác, đổi `PUBLIC_ORIGIN` cho khớp cả hai tiến trình.

```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/v1/prices
```

## 6. Tạo Owner khi dùng Admin

Trong terminal đã build/seed ở bước 3, credential vận hành còn trong phiên. Chạy lệnh dưới trong terminal tương tác; CLI hỏi mật khẩu hai lần và không hiển thị. `owner` là tên ví dụ do người vận hành chọn.

```powershell
pwsh -NoProfile -File scripts/staff/Manage-Staff.ps1 -Action create-owner -Username owner
```

Nếu mở terminal mới, cấp lại `CANE_OPERATIONS_DB_URL`, `CANE_OPERATIONS_DB_USER`, `CANE_OPERATIONS_DB_PASSWORD` từ cấu hình local như bước 2–3; không dùng credential API/worker cho CLI nhân viên. [Chi tiết CLI](data-maintenance.md#tài-khoản-nhân-viên).

## 7. Dừng phiên local

Dùng Ctrl+C ở hai terminal runtime, rồi dừng Compose:

```powershell
docker compose --env-file .local/dev.env stop
```

Volume dữ liệu được giữ lại. Đóng terminal cấu hình để bỏ các biến secret của phiên. Để thử email/Telegram, làm theo [hướng dẫn thông báo](operations.md#thử-thông-báo-cục-bộ) với môi trường thử riêng.

<a name="live-demo"></a>

## Video thao tác thực tế

[MP4 · 4:43 · 1080p](asset/readme/backend-live-demo.mp4) · PowerShell 7 + Docker

Ghi trực tiếp lệnh và phản hồi trên môi trường local riêng, biên tập từ hai lượt quay terminal. Gõ lệnh và nhấn Enter giữ tốc độ gốc; phần kết quả/chờ ở 2×, một số đoạn chờ dài ở 6×. Dùng dữ liệu thử, tắt email và Telegram.

| Mốc                                                   | Nội dung                      | Ý nghĩa                                                                                                 |
| ----------------------------------------------------- | ----------------------------- | ------------------------------------------------------------------------------------------------------- |
| [00:00](asset/readme/backend-live-demo.mp4#t=0.800)   | Kiểm tra công cụ              | Xác nhận PowerShell 7, Java 25, Git và Docker hoạt động trước khi chạy dự án.                           |
| [00:13](asset/readme/backend-live-demo.mp4#t=13.925)  | Clone mã nguồn                | Lấy một bản BE mới từ GitHub, kiểm tra toolchain của repo.                                              |
| [00:32](asset/readme/backend-live-demo.mp4#t=32.041)  | Khởi động PostgreSQL và Redis | Tạo cấu hình local với secret ngẫu nhiên; Compose chạy dịch vụ và volume riêng cho demo.                |
| [00:53](asset/readme/backend-live-demo.mp4#t=53.302)  | Migration và quyền runtime    | Flyway tạo schema; cấp quyền riêng cho API và worker để chạy đúng vai trò.                              |
| [01:33](asset/readme/backend-live-demo.mp4#t=93.391)  | Build, unit test và seed      | Maven Wrapper đóng gói JAR; 207 unit test đạt, sau đó nạp catalog và tồn mẫu cho 9 SKU.                 |
| [02:15](asset/readme/backend-live-demo.mp4#t=135.001) | Tạo key ring HMAC             | Tạo khóa local dùng chung cho API/worker để ký và kiểm tra liên kết xem đơn riêng; không hiển thị khóa. |
| [02:33](asset/readme/backend-live-demo.mp4#t=153.617) | Chạy API                      | Khởi động profile API, nhận HTTP tại `127.0.0.1:8080` và kiểm tra sẵn sàng.                             |
| [03:03](asset/readme/backend-live-demo.mp4#t=183.353) | Chạy worker                   | Chạy profile worker ở terminal riêng; xử lý tác vụ nền, không mở HTTP.                                  |
| [03:32](asset/readme/backend-live-demo.mp4#t=212.127) | Gọi sáu API                   | Đọc shop/giá → báo giá → tạo đơn → xem đơn bằng token → gửi yêu cầu hủy.                                |
| [04:12](asset/readme/backend-live-demo.mp4#t=252.901) | Dừng môi trường               | Ctrl+C dừng worker rồi API, sau đó dừng PostgreSQL/Redis; giữ volume dữ liệu để chạy lại.               |

| API (sau `/api/v1`)                | Kết quả | Mục đích                                                          |
| ---------------------------------- | ------- | ----------------------------------------------------------------- |
| `GET /shop`                        | 200     | Đọc cấu hình cửa hàng.                                            |
| `GET /prices`                      | 200     | Đọc bảng giá đã seed.                                             |
| `POST /checkout/quote`             | 200     | Tính báo giá cho đơn nhận tại cửa hàng, thanh toán COD.           |
| `POST /orders`                     | 201     | Tạo đơn trong database local với `Idempotency-Key`.               |
| `GET /guest/order`                 | 200     | Dùng token của đơn để đọc đơn riêng; không in token lên màn hình. |
| `POST /guest/order/cancel-request` | 200     | Gửi yêu cầu hủy cho đơn đó.                                       |

Video dùng dữ liệu local mẫu, tắt gửi email/Telegram và không có lời thuyết minh; phần chú thích hiển thị bằng tiếng Việt. Video chưa gồm tạo Owner, đăng nhập Admin, toàn bộ integration test hoặc triển khai VM. Hướng dẫn tạo Owner nằm ở mục 6 phía trên.
