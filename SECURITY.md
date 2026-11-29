# Security policy

## Supported code

Security fixes target the current `main` branch. Older revisions do not have a separate security maintenance commitment. Apply fixes with compatible frontend, database migrations and deployment configuration.

## Report a vulnerability

1. Open the repository's [Security advisories](https://github.com/dinhdev-nu/cane-ecommerce-api/security/advisories) page. If **Report a vulnerability** is available, submit a private report there.
2. If private reporting is unavailable, check the [maintainer's profile](https://github.com/dinhdev-nu) for a private contact. If none is listed, open an issue titled **Request for private security contact**, without vulnerability details, and wait for a private channel.

Include the affected commit, local reproduction steps, expected and actual behavior, impact and a suggested fix if available. Identify whether the API, worker, staff CLI or deployment configuration is affected.

Use sample data. Redact database/Redis/SMTP credentials, API keys, passwords, cookies, CSRF values, HMAC keys and order-access links. Remove customer, order, payment and recipient information from logs, screenshots and database extracts.

Coordinate disclosure with the maintainer so a fix can be prepared. Do not publish exploit details in a public issue or pull request before coordination. Test only systems and data you own or are authorized to assess. Use isolated local services for reproductions that change orders, money, inventory or notification delivery.

Private reporting depends on the repository setting; this document does not enable that feature. There is no guaranteed response time or paid bug bounty.

## Tiếng Việt

Bản `main` hiện tại là nơi tiếp nhận bản sửa bảo mật. Nếu GitHub có nút **Report a vulnerability**, gửi báo cáo riêng qua nút đó. Nếu chưa có, tìm kênh riêng trên hồ sơ người duy trì; khi chưa thấy kênh liên hệ, chỉ mở Issue xin kênh báo cáo, không đăng chi tiết lỗ hổng.

Gửi revision, bước tái hiện local, phạm vi ảnh hưởng và tác động. Che credential, cookie/CSRF, khóa hoặc liên kết HMAC và dữ liệu khách/đơn/tiền. Phối hợp trước khi công bố; không kiểm thử ghi dữ liệu hoặc gửi thông báo trên hệ thống đang vận hành.
