# CANE backend

## Cấu trúc backend

Đọc [tài liệu cấu trúc dự án](docs/project-structure.md) trước khi thêm, sửa, refactor hoặc review code. Cập nhật tài liệu khi thay đổi ranh giới hoặc trách nhiệm của mô-đun.

- API và worker dùng Java/Spring Boot, Spring JDBC, PostgreSQL và Flyway. Giữ quyền sở hữu của `catalog`, `checkout`, `orders`, `payments` và `admin`. Application service sở hữu transaction, domain giữ logic thuần và repository sở hữu SQL bind cùng mapping.
- Tra hợp đồng và thiết kế trong `cane-mvp` tại workspace gốc, kể cả khi làm trong worktree. Đối chiếu [biên bản phát hành](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp07/wp07-execution.md#wp07-go-live-20261126) khi bảo trì production và [hồ sơ WP01](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp01/README.md) khi cần truy vết nền. Chọn cách tổ chức code trong thiết kế hiện hành. Hỏi chủ dự án khi nghiệp vụ, API, schema, quyền hoặc quyết định kiến trúc còn thiếu hay mâu thuẫn.
- Dùng Maven Wrapper và runner hiện có. `*Test` kiểm unit, `*IT` kiểm tích hợp với PostgreSQL và Redis thật theo phạm vi. Ghi nhận kết quả theo đúng bản và môi trường đã kiểm.
- Giữ secret, body nhạy cảm, session/link token và dữ liệu khách ngoài Git, log, báo cáo và biên nhận. Tách fixture khỏi dữ liệu mở bán.
- Khi được phép triển khai, dùng branch/commit có phạm vi rõ và tạo PR, merge qua GitHub trên trình duyệt theo yêu cầu. Giữ các thay đổi có sẵn và chỉ stage file hoặc hunk liên quan.
