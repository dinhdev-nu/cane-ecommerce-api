# Contributing to Cane API & Worker Ecommerce

Contributions to the API, worker, tests and documentation are welcome. Start with the [Vietnamese README](README.md), [English README](README.en.md) and [local setup guide](docs/local-development.en.md).

## Before you start

- Search existing issues and pull requests. Discuss substantial features or business-rule changes in an issue before implementing them.
- Read the [backend structure guide](.agents/skills/cane-backend-structure/SKILL.md) and the relevant [system contracts](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/README.md). Cane-MVP requires GitHub access; ask the maintainer which contracts apply if you cannot open it.
- Use [SECURITY.md](SECURITY.md) for vulnerability reports. Be respectful, give constructive feedback and protect other people's privacy.

## Make a change

1. Fork the repository and create a focused branch from `main`. Use the pinned toolchain and Maven Wrapper.
2. Keep changes with the module that owns the business behavior. Preserve transaction boundaries, lock ordering, authorization and the separation between API and worker.
3. Add a new versioned migration when the schema changes. Do not edit a released migration, rewrite its checksum or run repair/clean to make a test pass.
4. Add meaningful behavioral tests. Use real PostgreSQL/Redis for behavior that depends on their constraints, transactions or concurrency.
5. Run the relevant checks below and open a pull request with the problem, change and results. Describe API, schema, runtime configuration and deployment impacts; state any checks you could not run.

## Check your change

From PowerShell at the repository root:

| Scope                                 | Command                               |
| ------------------------------------- | ------------------------------------- |
| Unit tests and Java formatting        | `.\mvnw.cmd -B -ntp test`             |
| Package the JAR, including unit tests | `.\mvnw.cmd -B -ntp package`          |
| Full checks with PostgreSQL and Redis | `pwsh -File scripts/Test-Backend.ps1` |

On Linux, use `./mvnw` instead of `.\mvnw.cmd`. Surefire runs `*Test`; Failsafe runs `*IT`. Integration checks need Docker. Documentation-only changes require checking content, links, commands and media paths; they do not require rebuilding the database.

Use an isolated local environment for tests that create or update data. Never run sample seeds against production. Do not commit `.local/`, real environment files, passwords, session cookies, CSRF values, HMAC links, customer data or test output. Keep README media in `docs/asset/readme/`, outside application resources.

## Rights and review

Submit only work you have permission to contribute. Contributions to project-owned code and documentation use the [MIT license](LICENSE); retain third-party notices and the exclusions in the [license scope](README.en.md#license). Do not relicense dependency code, technology logos or other third-party assets as MIT.

Maintainers may request changes before merging. This project does not promise a response time or a release date for a contribution.

## Tiếng Việt

Fork repo, tạo nhánh từ `main`, sửa theo phạm vi đã thống nhất rồi mở PR kèm kết quả kiểm tra. Giữ ranh giới mô-đun, transaction, quyền truy cập và migration đã phát hành. Chạy unit/integration phù hợp với hành vi thay đổi; kiểm tra ghi dữ liệu trên môi trường local riêng. Dùng [hướng dẫn dựng local](docs/local-development.md), bảo vệ dữ liệu nhạy cảm và báo lỗ hổng theo [chính sách bảo mật](SECURITY.md).
