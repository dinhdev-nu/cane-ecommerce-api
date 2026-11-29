# Tích hợp API và hành vi cần giữ

Dùng [hợp đồng API](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-api-design.md), [thiết kế xử lý](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-processing-design.md) và [thiết kế bảo mật](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-security-design.md) của Cane-MVP để tra endpoint, DTO, quyền và quy tắc nghiệp vụ đầy đủ. Tài liệu này tập trung vào các điểm dễ sai khi tích hợp hoặc bảo trì BE.

## Catalog và checkout

- `/api/v1/shop` và `/api/v1/prices` trả hai projection công khai riêng. Redis cache giá theo `cane:<environment>:cache:prices:v1` với hạn tối đa 15 giây. Khi Redis không dùng được, đọc SQL. Writer thay đổi giá hoặc tồn có ảnh hưởng đến projection làm mất hiệu lực cache sau commit. Một lỗi DEL sau commit cần xử lý cache, còn kết quả nghiệp vụ đã ghi vẫn có hiệu lực.
- `POST /api/v1/checkout/quote` đọc nhất quán, tính giá/điều kiện và không giữ tồn. `POST /api/v1/orders` tính lại dưới khóa. Khi tổng đổi, `QUOTE_CHANGED` yêu cầu khách đọc quote mới và xác nhận lại. Một giao dịch ghi đơn, dòng đơn, tồn, ledger, event và outbox.
- Khi chưa rõ trạng thái gửi đơn, thử lại với cùng key và dữ kiện đã gửi. BE kiểm replay trước các guard có thể thay đổi. Với key cũ, hash nghiệp vụ loại `expectedTotalVnd` theo hợp đồng đặt đơn. Đổi dữ kiện cần theo kết quả xác nhận lại của luồng checkout.
- Đơn chuyển khoản thủ công có mốc nhắc và giữ `expiresAt=null`. Tác vụ qua mốc chỉ nhắc Owner. Đơn COD và thanh toán thủ công được ghi nhận theo bước xử lý đơn và quy tắc tiền trong hợp đồng.

## Link xem đơn và HMAC

URL xem đơn dùng `/orders/view#t=...`. API guest đọc bearer token. Token chỉ có quyền trên một đơn, được đối chiếu với phiên bản và hạn hiện tại trong DB. Mọi thao tác ghi kiểm lại điều kiện dưới khóa. Hết hạn hoặc thu hồi thì xử lý theo hợp đồng guest.

API và worker dùng cùng `PUBLIC_ORIGIN`, `LINK_SECRETS` và `LINK_ACTIVE_KID` của môi trường. `LINK_SECRETS` là JSON map kid đến key Base64URL, với key ít nhất 32 byte. [Hướng dẫn local](local-development.md#4-tạo-key-ring-hmac-local-một-lần) có lệnh tạo lần đầu và bảo vệ file nguồn.

Khi xoay khóa, triển khai ring có cả khóa cũ và mới cho API lẫn worker, rồi đổi active kid trên cả hai. Giữ các khóa verify cũ cho tới khi link tương ứng hết hạn hoặc đã được thu hồi. Khi đổi link của một đơn, dùng luồng resend/rotate của sản phẩm. Worker dựng link khi gửi dựa trên phiên bản và hạn hiện hành. Giữ token, ring và URL chứa fragment ngoài log và báo cáo.

## Phiên Admin và chống thực hiện lặp

- FE dùng `/api/v1/admin/me` để lấy thông tin phiên và CSRF bootstrap, kể cả khi chưa đăng nhập. Các thao tác ghi dùng cookie cùng origin và CSRF theo hợp đồng. Quyền, role, cờ Operator và `auth_version` được đọc lại từ SQL. Phiên hết hạn, logout hoặc thay quyền cần được xử lý ở cả server lẫn client.
- Với POST nghiệp vụ, service chuẩn hóa một command bất biến rồi dùng `CanonicalOperation.adminPost` để hash method, route thực và body canonical. Luồng kiểm quyền hiện tại trước replay, trả lại cùng `operationId` và kết quả đã ghi. `REQUEST_IN_PROGRESS` yêu cầu đợi theo `Retry-After` rồi thử lại cùng key và body. `IDEMPOTENCY_MISMATCH` báo key đã gắn với dữ kiện khác.
- Khi client cần biết trạng thái hiện tại sau replay, đọc lại GET. PATCH giá và PUT settings có semantics ghi tuyệt đối riêng. Nếu kết quả chưa rõ, đọc lại trước khi quyết định ghi tiếp.
- Event hoặc `operation_noop` cung cấp biên nhận cho POST nghiệp vụ. Ghi các thay đổi, biên nhận và outbox trong cùng transaction. Một no-op hợp lệ không xếp lại thông báo. Khi thêm writer, gọi service tại ranh giới transaction, theo thứ tự khóa actor/key → order → payment → SKU tăng dần khi các đối tượng tương ứng tham gia. Deadlock được retry bằng transaction mới. Redis và provider IO chạy ngoài transaction ghi.

## Tiền và xử lý đơn

- Các luồng thu, đối soát và hoàn ghi nhận giao dịch thật đã được xử lý bên ngoài. Bằng chứng ngân hàng được so theo ngân hàng, tài khoản và mã tham chiếu. Khoản phụ cần review không tự đổi đơn thành paid. Quyền xác nhận của Operator phụ thuộc cờ hiện hành. Chốt quyền, điều kiện và dữ kiện theo endpoint trong hợp đồng.
- COD giao tận nơi có thể hoàn tất giao trong khi chưa ghi nhận tiền. Nhận tại cửa hàng với COD chưa thu ghi khoản thu đủ và hoàn tất trong cùng transaction. Khi đóng vấn đề giao thất bại hoặc hủy, tồn và tiền đi theo điều kiện và ledger tương ứng. Hoàn ghi nhận toàn bộ khoản thu đủ điều kiện theo hợp đồng.
- Với kho, `expectedStockQty` được đối chiếu dưới khóa. Replay cùng key trả biên nhận cũ trước khi xét lại expected. Với settings, `values` chỉ chứa khóa cần đổi và giữ đúng kiểu của `false`, `0`, `null` hoặc cấu trúc lồng.

## Lỗi và kiểm thử

Giữ lỗi theo contract, gồm code và request ID phù hợp. Lỗi nhập liệu, xung đột, quyền và lỗi hạ tầng cần giữ HTTP status riêng. Payload lỗi và log chỉ dùng dữ liệu cho phép. Rate limit qua Redis với fallback trong tiến trình. Khi triển khai proxy, tra cấu hình tin cậy và kiểm header giả trước khi nhận lưu lượng. [Hướng dẫn smoke và vận hành](operations.md#triển-khai-và-smoke)

Chạy `pwsh -NoProfile -File scripts/Test-Backend.ps1` từ gốc repo. Khi thay checkout, đối chiếu `PlaceOrderIT`. Khi thay thu, đối soát hoặc hoàn, đối chiếu `ManualPaymentsIT`. Dùng runner và fixture PostgreSQL/Redis hiện có cho các ca quyền, race, rollback và cache. [Hồ sơ kiểm và nghiệm thu](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/README.md)
