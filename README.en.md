<p align="right">
  <a href="README.md">Tiếng Việt</a> · <strong>English</strong>
</p>

<p align="center">
  <a href="docs/asset/readme/backend-banner.png"><img src="docs/asset/readme/backend-banner.png" width="760" alt="CANE backend: one build, two runtimes; API, PostgreSQL and worker"></a>
</p>

<p align="center">
  <img src="docs/asset/readme/cane-logo.png" width="180" height="56" alt="CANE">
</p>

<h1 align="center">Cane API &amp; Worker Ecommerce</h1>

<p align="center">
  The backend for CANE Ecommerce: ordering, payments and inventory,<br>with a worker for notifications and scheduled operations.
</p>

<p align="center">
  <a href="#architecture">Architecture</a> ·
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-web">Frontend</a> ·
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/README.md">System docs</a> ·
  <a href="https://cane.tbdinh.xyz/">Website</a>
</p>

<p align="center">
  <a href="pom.xml"><img src="https://img.shields.io/badge/Java-25-ED8B00?style=flat&amp;logo=openjdk&amp;logoColor=white" alt="Java 25 — OpenJDK"></a>
  <a href="pom.xml"><img src="https://img.shields.io/badge/Spring_Boot-4.1.2-6DB33F?style=flat&amp;logo=springboot&amp;logoColor=white" alt="Spring Boot 4.1.2"></a>
  <a href="compose.yaml"><img src="https://img.shields.io/badge/PostgreSQL-18.6-4169E1?style=flat&amp;logo=postgresql&amp;logoColor=white" alt="PostgreSQL 18.6"></a>
  <a href="compose.yaml"><img src="https://img.shields.io/badge/Redis-8.10.3-FF4438?style=flat&amp;logo=redis&amp;logoColor=white" alt="Redis 8.10.3"></a>
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-api/actions/workflows/ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/dinhdev-nu/cane-ecommerce-api/ci.yml?branch=main&amp;style=flat&amp;logo=githubactions&amp;logoColor=white&amp;label=CI" alt="Backend CI — GitHub Actions"></a>
  <a href="https://github.com/dinhdev-nu/cane-ecommerce-api/releases/tag/v1.0.0"><img src="https://img.shields.io/badge/version-v1.0.0-217A58?style=flat" alt="Version v1.0.0"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-217A58?style=flat" alt="Source code: MIT"></a>
</p>

<a name="live-demo"></a>

## <img src="docs/asset/readme/sections/demo.gif" width="80" height="80" align="absmiddle" alt=""> Live Demo

<table align="center" width="760">
<tr><td width="760">
  <video src="https://github.com/user-attachments/assets/5077e7a9-e430-4ef6-be49-149d2cb0054a" controls playsinline preload="metadata" width="760" poster="docs/asset/readme/backend-live-demo-poster.png" aria-label="Run the CANE backend from clone to public APIs">
    <track kind="chapters" src="docs/asset/readme/backend-live-demo.chapters.en.vtt" srclang="en" label="English">
    <a href="docs/asset/readme/backend-live-demo.mp4">Open the MP4 video</a>
  </video>
</td></tr>
</table>

A real PowerShell recording: clone, Docker, migration, build and unit tests, seed, API/worker, then six public API calls. Typing and Enter stay at their original speed; output and waits are accelerated. On-screen guidance is in Vietnamese.

[Watch the demo · 4:43 · 1080p](docs/asset/readme/backend-live-demo.mp4) · [Steps and chapters](docs/local-development.en.md#live-demo)

<a name="system"></a>

## <img src="docs/asset/readme/sections/system.gif" width="80" height="80" align="absmiddle" alt=""> What runs here

CANE commits orders, money and inventory in PostgreSQL, then lets the worker deliver notifications. A provider failure does not undo a committed checkout.

- **Commerce:** public pricing, delivery/pickup quotes, order placement and private order links.

- **Operations:** order processing, pricing, stock, payment records, reconciliation and refunds within Owner/Operator permissions.

- **Background work:** customer/Owner email, messages to a configured Owner Telegram chat, operational reminders and expired-session cleanup.

The current release supports **COD and manually confirmed bank transfers**. Automatic bank confirmation and online payment gateways are not integrated.

<p align="center">
  <a href="docs/asset/readme/system-context.png"><img src="docs/asset/readme/system-context.png" width="880" alt="Customers and staff use the frontend; API and worker connect to email and Telegram"></a>
</p>

<a name="architecture"></a>

## <img src="docs/asset/readme/sections/architecture.gif" width="80" height="80" align="absmiddle" alt=""> Architecture

One Spring Boot codebase, **one JAR running as two processes**. The five business modules are `catalog`, `checkout`, `orders`, `payments` and `admin`; `support`, `bootstrap` and `worker` provide shared mechanisms and runtime wiring.

<p align="center">
  <a href="docs/asset/readme/application-architecture.png"><img src="docs/asset/readme/application-architecture.png" width="880" alt="API calls application services; one transaction writes business state and outbox; worker delivers after commit"></a>
</p>

- Application services own transactions and access data through Spring JDBC/SQL. Related order changes, stock movements, events and outbox entries commit together.

- The worker dispatches committed outbox entries. Provider network calls stay outside the transaction holding business locks.

- PostgreSQL stores business state and staff sessions. Redis holds only public price caching and rate counters.

[Transaction rules](docs/api-integration.md#phiên-admin-và-chống-thực-hiện-lặp) · [Outbox and operation receipts](docs/operations.md#cấu-hình-và-xử-lý-thông-báo)

<a name="local-development"></a>

## <img src="docs/asset/readme/sections/bootstrap.gif" width="80" height="80" align="absmiddle" alt=""> Run locally

**Requirements:** PowerShell 7, Temurin **25.0.5+8**, Docker Engine **29.9.2** and Compose **5.6.1**. The repository downloads Maven **3.10.0** through its Wrapper. The first setup needs network access for tools, dependencies and images.

```powershell
git clone https://github.com/dinhdev-nu/cane-ecommerce-api.git
cd cane-ecommerce-api
pwsh -File scripts/Test-Toolchain.ps1
```

<a name="flyway-và-wp01"></a>

**First setup:** follow [local development](docs/local-development.en.md) to generate private configuration, start PostgreSQL/Redis, migrate, grant runtime access, seed local data and create the HMAC key ring. The root Compose file runs DB/Redis only; Java runs the API and worker on the host.

<a name="chạy-api-và-worker"></a>

Once prepared, load `PUBLIC_ORIGIN`, `LINK_SECRETS` and `LINK_ACTIVE_KID` as documented in **both terminals** at the repository root:

| Terminal | Command                                | Result                          |
| -------- | -------------------------------------- | ------------------------------- |
| API      | `./scripts/Run-Local.ps1 -Mode api`    | HTTP at `http://127.0.0.1:8080` |
| Worker   | `./scripts/Run-Local.ps1 -Mode worker` | Scheduler, no HTTP listener     |

Check the API with `Invoke-RestMethod http://127.0.0.1:8080/api/v1/prices`. Create a local Owner through the [staff CLI](docs/data-maintenance.md#tài-khoản-nhân-viên) to use Admin. There are no default accounts or passwords.

<a name="api"></a>

## <img src="docs/asset/readme/sections/endpoints.gif" width="80" height="80" align="absmiddle" alt=""> Use the API

Paths below are relative to `/api/v1`. See the [API contract](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-api-design.md) for parameters, DTOs and errors.

| Endpoint                   | Purpose                                         | Access                                                    |
| -------------------------- | ----------------------------------------------- | --------------------------------------------------------- |
| `GET /shop`, `GET /prices` | Public shop configuration and current pricing   | Public                                                    |
| `POST /checkout/quote`     | Calculate a quote and check purchase conditions | Public                                                    |
| `POST /orders`             | Create an order and recheck pricing/stock       | `Idempotency-Key`                                         |
| `GET /guest/order`         | Read one order through a private link           | HMAC Bearer token                                         |
| `/admin/*`                 | Orders, payment records, inventory and settings | Session + roles; Origin/CSRF as required by each contract |

<details open>
<summary><strong>PowerShell example: read prices and request a pickup quote</strong></summary>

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

A quote does not reserve stock. Order placement rechecks availability and pricing; `QUOTE_CHANGED` requires customer confirmation. Retry order placement with the same key and body according to the [checkout contract](docs/api-integration.md#catalog-và-checkout).

</details>

<a name="configuration"></a>

## <img src="docs/asset/readme/sections/persistence.gif" width="80" height="80" align="absmiddle" alt=""> Configuration

[`.env.example`](.env.example) describes the runtime inputs. `Run-Local.ps1` reads local credentials from `.local/dev.env`; origin and HMAC settings are inherited from the process environment.

| Group            | Main inputs                                                                    | Role                                                  |
| ---------------- | ------------------------------------------------------------------------------ | ----------------------------------------------------- |
| Runtime          | `CANE_ENVIRONMENT`, Spring profiles                                            | Environment and `api` / `worker` mode                 |
| PostgreSQL       | `CANE_DB_URL`, `CANE_DB_USER`, `CANE_DB_PASSWORD`                              | Separate credentials per runtime                      |
| Redis            | `CANE_REDIS_HOST`, `CANE_REDIS_PORT`, `CANE_REDIS_USER`, `CANE_REDIS_PASSWORD` | Cache and rate limits                                 |
| Origin and links | `PUBLIC_ORIGIN`, `LINK_SECRETS`, `LINK_ACTIVE_KID`                             | Exact FE origin and shared API/worker key ring        |
| Notifications    | `NOTIFICATIONS_ENABLED`, `SMTP_*`, `EMAIL_*`, `TELEGRAM_*`                     | Worker; live delivery requires provider configuration |

Local notifications are **disabled by default**. For local delivery tests, use [SMTP capture and Telegram mock](docs/operations.md#thử-thông-báo-cục-bộ). These modes are not available in staging/production.

- **Migrations:** [`src/main/resources/db/migration/core/`](src/main/resources/db/migration/core), run explicitly with a migration role. Runtime processes never migrate automatically.

- **Test data:** catalog/settings in `scripts/dev/`, stock fixture in `src/test/resources/catalog/wp02/`; local/test only.

- **Operational data:** follow the [catalog, initial stock and shop configuration guides](docs/data-maintenance.md). Keep secrets outside Git and separate from fixtures.

<a name="testing"></a>

## <img src="docs/asset/readme/sections/verification.gif" width="80" height="80" align="absmiddle" alt=""> Testing and quality

| Check                                                        | PowerShell command at the repository root                     |
| ------------------------------------------------------------ | ------------------------------------------------------------- |
| Unit tests and format validation                             | `.\mvnw.cmd -B -ntp test`                                     |
| Package the JAR, including unit tests                        | `.\mvnw.cmd -B -ntp package`                                  |
| Full unit/integration checks with real PostgreSQL and Redis  | `pwsh -File scripts/Test-Backend.ps1`                         |
| Staging-style configuration on isolated local infrastructure | `pwsh -File scripts/operations/Test-StagingConfiguration.ps1` |

On Linux, replace `.\mvnw.cmd` with `./mvnw`. Surefire runs `*Test`; Failsafe runs `*IT`. Integration checks need Docker. The JAR and reports are written to `target/`; [CI](https://github.com/dinhdev-nu/cane-ecommerce-api/actions/workflows/ci.yml) uploads evidence defined by the workflow.

<a name="deployment"></a>

## <img src="docs/asset/readme/sections/deployment.gif" width="80" height="80" align="absmiddle" alt=""> Deployment

Nginx serves one HTTPS origin, routing pages to Next.js and `/api/v1` to the API. API and worker share one JAR on the VM, with separate systemd services, DB credentials and environment files.

<p align="center">
  <a href="docs/asset/readme/deployment-topology.png"><img src="docs/asset/readme/deployment-topology.png" width="880" alt="Nginx, FE, API, worker, PostgreSQL and Redis on Lightsail; pgBackRest sends backups and WAL to S3"></a>
</p>

Release flow: **verify → package JAR/checksum → configure → migrate/grant → start services → HTTPS smoke → admit traffic**. Follow the [deployment runbook](docs/operations.md#triển-khai-và-smoke) and [production operations guide](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md) for the target environment.

pgBackRest sends backups and WAL to S3. Recovery and rollback require checking schema compatibility, real-world payments and changes after the recovery point. [Production backup scripts](scripts/operations/production) · [PITR plan](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/pm/wp07-s3-pitr-plan.md)

<a name="documentation"></a>

## <img src="docs/asset/readme/sections/reference.gif" width="80" height="80" align="absmiddle" alt=""> Documentation

| Looking for                                 | Guide                                                                                                                                                                                                         |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| A fresh clone through running API/worker    | [Local development](docs/local-development.en.md)                                                                                                                                                             |
| Project structure                           | [Modules, layers and where to add code (Vietnamese)](docs/project-structure.md)                                                                                                                               |
| Authentication, sessions and staff accounts | [Auth](docs/api-integration.md#phiên-admin-và-chống-thực-hiện-lặp) · [Staff CLI](docs/data-maintenance.md#tài-khoản-nhân-viên)                                                                                |
| Checkout and money                          | [Checkout](docs/api-integration.md#catalog-và-checkout) · [Manual payments](docs/api-integration.md#tiền-và-xử-lý-đơn)                                                                                        |
| Worker and notifications                    | [Email/Telegram](docs/operations.md#thử-thông-báo-cục-bộ) · [Operational jobs](docs/operations.md#cấu-hình-và-xử-lý-thông-báo)                                                                                |
| Schema, access and readiness                | [Migrations and runtime grants](docs/data-maintenance.md#migration-và-quyền-runtime) · [Readiness](docs/operations.md#chẩn-đoán-startup)                                                                      |
| System contracts and acceptance             | [Cane-MVP](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/README.md) · [WP07 evidence](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/evidence/wp07/wp07-execution.md)         |
| Handover and maintenance                    | [Handover guide](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/tai-lieu-goc/README.md) · [Operations](https://github.com/dinhdev-nu/cane-ecommerce-docs/blob/main/docs/03-operations-design.md) |

The system documentation repository is currently private and requires access. Some linked guides are in Vietnamese.

<a name="contributing-and-security"></a>

## <img src="docs/asset/readme/sections/collaboration.gif" width="80" height="80" align="absmiddle" alt=""> Contributing & security

Read the [contribution guide](CONTRIBUTING.md) before opening an issue or pull request.

1. Open an issue to agree on substantial changes, then branch from `main`.

2. Preserve module boundaries, transaction rules and released migrations. Add meaningful behavioral tests and run the relevant [checks](#testing).

3. Submit a PR describing the problem, solution and validation.

Report vulnerabilities using the [security policy](SECURITY.md). Remove passwords, cookies, CSRF values, HMAC order links and customer data from issues, PRs, logs and screenshots.

<a name="license"></a>

## <img src="docs/asset/readme/sections/license.gif" width="80" height="80" align="absmiddle" alt=""> License

Project-owned source code and documentation in this backend repository are available under the [MIT license](LICENSE). The frontend and system documentation repositories have their own licensing scope.

Dependencies, technology logos and third-party assets retain their owners' licenses and notices. The CANE logo, banner, diagrams and video retain the rights of their underlying materials; MIT grants no trademark rights and does not relicense third-party assets.
