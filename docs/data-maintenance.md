# Migration và dữ liệu vận hành

Phạm vi của tài liệu này là các lệnh trong repo BE. Tra [thiết kế dữ liệu](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-database-design.md) và [thiết kế vận hành](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md) của Cane-MVP để biết schema, hợp đồng và chính sách production. Dựng môi trường thử từ [hướng dẫn local](local-development.md).

## Migration và quyền runtime

1. Xác minh DB đích, bản ứng dụng và phương án quay lui trước khi triển khai. Cấp `CANE_MIGRATION_URL`, `CANE_MIGRATION_USER` và `CANE_MIGRATION_PASSWORD` cho tiến trình migration qua nguồn cấu hình được bảo vệ.
2. Chạy `pwsh -NoProfile -File scripts/database/Migrate-Core.ps1` tại gốc repo. Script validate trước và sau migrate. Migration đã phát hành giữ nguyên. Khi schema có dữ liệu nhưng thiếu history, checksum lệch hoặc schema mới hơn artifact, dừng và đối chiếu bản phát hành, schema và backup trước khi xử lý.
3. Dùng chủ schema chạy [`Grant-Runtime.sql`](../scripts/database/Grant-Runtime.sql), truyền đúng hai tên role qua `cane_api_role` và `cane_worker_role`. API và worker dùng hai role giới hạn riêng. SQL grant là nguồn tra quyền theo bảng/cột và có thể chạy lại để áp đúng ma trận.
4. Khởi động hai tiến trình bằng credential runtime tương ứng. Chúng kiểm tra schema và quyền khi startup. [Cách đọc trạng thái sẵn sàng](operations.md#chẩn-đoán-startup).

Ví dụ tại máy có `psql`, với host, database, TLS và credential đã cấu hình cho đúng môi trường.

```powershell
psql -X --no-password -v ON_ERROR_STOP=1 `
  -v cane_api_role=cane_api -v cane_worker_role=cane_worker `
  -f scripts/database/Grant-Runtime.sql
```

Tra [thư mục migration](../src/main/resources/db/migration/core/) và lớp kiểm thử `DataProtectionIT` khi sửa schema hoặc grant. Giữ việc cấp quyền hạ tầng, cấp quyền runtime, migration và nạp dữ liệu thành các bước vận hành riêng.

## Catalog và tồn đầu

Build JAR bằng Maven Wrapper sau khi chọn đúng revision. Dùng `CANE_OPERATIONS_DB_URL`, `CANE_OPERATIONS_DB_USER` và `CANE_OPERATIONS_DB_PASSWORD` cho các CLI dữ liệu. Cấu hình `CANE_ENVIRONMENT` trùng `-Environment` và cấp `CANE_REDIS_HOST`, `CANE_REDIS_PORT`, `CANE_REDIS_USER`, `CANE_REDIS_PASSWORD` của môi trường đích. `-Jar` có thể chọn artifact đã build.

- **Catalog** dùng bản sao riêng của [`catalog-template.json`](../scripts/catalog/catalog-template.json) với `dataKind: release` và đủ chín SKU. Điền giá VND, trạng thái bán và phạm vi giao đã duyệt. Quy cách ly 500 ml gồm đá, phạm vi giao là `near`. Seed chỉ thêm SKU thiếu với tồn bằng 0. Sửa giá, phạm vi hoặc trạng thái bán của SKU đã có qua luồng Admin.
- **Tồn đầu** dùng một manifest cho mỗi SKU, với sáu trường `dataKind`, `ownerId`, `sku`, `quantity`, `reason` và `key`. Dùng `dataKind: release`, UUID của Owner đang hoạt động và số lượng đã kiểm đếm. Sinh key một lần và lưu cùng manifest. Cấp thêm `CANE_API_DB_USER` và `CANE_WORKER_DB_USER` theo hai tên role đã grant. CLI khởi tạo từ tồn 0 trong transaction riêng cho SKU đó. Điều chỉnh tồn sau mở bán dùng luồng kho Admin.

```powershell
pwsh -NoProfile -File scripts/catalog/Seed-Catalog.ps1 -Manifest '.local/catalog-release.json' -Environment production
pwsh -NoProfile -File scripts/catalog/Initialize-Stock.ps1 -Manifest '.local/initial-stock-cane-tea.json' -Environment production
```

Khi chưa rõ CLI tồn đã ghi hay chưa, chạy lại với **cùng** Owner, manifest và key. Kết quả replay là biên nhận cũ. Đọc tồn hiện tại riêng nếu cần. Cảnh báo invalidation Redis sau commit yêu cầu kiểm cấu hình cache. Giao dịch DB đã commit vẫn có hiệu lực, dùng [hướng dẫn cache](api-integration.md#catalog-và-checkout) để chẩn đoán.

Dùng [`Export-CatalogContract.ps1`](../scripts/catalog/Export-CatalogContract.ps1) sau compile hoặc package để xuất catalog cho FE. Với thay đổi tập SKU hoặc đơn vị, phối hợp cập nhật revision và checksum của FE. [Quyết định về chín SKU](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp02/wp02-01-02-execution.md)

## Settings và dữ liệu thử

- **Local/test** dùng [`Initialize-Wp02.ps1`](../scripts/dev/Initialize-Wp02.ps1) trên DB thử riêng. `-Settings` và `-Stock` chọn bản sao tùy chỉnh của fixture. Thông tin ngân hàng, giá, vùng giao và người nhận trong fixture chỉ dành cho kiểm thử. Dùng giao dịch giả lập cho luồng chuyển khoản. Tra [hồ sơ cô lập môi trường WP02](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp02/wp02-01-02-execution.md) khi cần tái hiện kịch bản đã nghiệm thu.
- **Staging/production** dùng bản sao riêng của [`settings-live.template.json`](../scripts/operations/settings-live.template.json). Owner xác minh thông tin cửa hàng và hỗ trợ, ngân hàng, kênh nhận thông báo, vùng giao, phí, giới hạn và thanh toán trước khi ghi. Dùng Admin hoặc `PUT /api/v1/admin/settings` với `values` theo hợp đồng. Đọc lại Admin settings cùng `/shop` và `/prices` sau cập nhật. Bản mở bán thủ công dùng `bank_auto_confirm=false`.

Giữ `accepting_orders` tắt trong lúc chuẩn bị môi trường mở bán. Đối chiếu cả chín SKU, tồn thật, các phương thức thanh toán và luồng giao/nhận trước khi bật. Thông tin vận chuyển SMTP/Telegram và credential hạ tầng đi qua biến môi trường bảo mật. [Hướng dẫn triển khai và smoke](operations.md#triển-khai-và-smoke)

## Tài khoản nhân viên

[`Manage-Staff.ps1`](../scripts/staff/Manage-Staff.ps1) dùng JAR đã build, DB đã migrate và `CANE_OPERATIONS_DB_*` của môi trường đích. Chạy bằng console tương tác để nhập mật khẩu ở prompt ẩn.

```powershell
pwsh -NoProfile -File scripts/staff/Manage-Staff.ps1 -Action create-owner -Username owner
pwsh -NoProfile -File scripts/staff/Manage-Staff.ps1 -Action create-operator -Username operator
pwsh -NoProfile -File scripts/staff/Manage-Staff.ps1 -Action reset-password -Username operator
pwsh -NoProfile -File scripts/staff/Manage-Staff.ps1 -Action set-role -Username operator -Role owner
pwsh -NoProfile -File scripts/staff/Manage-Staff.ps1 -Action set-active -Username operator -Active false
```

Tên ở ví dụ do người vận hành chọn. Đổi mật khẩu và thay đổi role/active có hiệu lực sẽ tăng `auth_version` và thu hồi phiên. Guard bảo vệ Owner active cuối cùng. Tra trạng thái hiện tại trước khi thực hiện thêm thao tác, nhất là sau khi terminal mất phản hồi lúc đổi mật khẩu.
