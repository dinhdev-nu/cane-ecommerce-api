# Local development from a fresh clone

[README](../README.en.md) · [Tiếng Việt](local-development.md)

Use PowerShell 7 at the repository root with the README toolchain. Data initialization below is for a fresh local database. For an existing environment, use its configuration and inspect its state before repeating seeds or migrations.

## 1. Generate configuration and start DB/Redis

```powershell
if (-not (Test-Path .local/dev.env)) { ./scripts/New-LocalEnvironment.ps1 }
docker compose --env-file .local/dev.env up --detach --wait
if ($LASTEXITCODE -ne 0) { throw 'Infrastructure startup failed' }
```

Random secrets are stored in `.local/dev.env`. Compose binds ports on loopback only. Do not print or commit this file.

## 2. Migrate and grant runtime access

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

## 3. Build and load test data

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

The seed loads nine SKUs, stock and test settings. Bank details in fixtures are MOCK values and must not be used for payments. Never use this loader in production or reseed an order database merely to change settings.

## 4. Create the local HMAC key ring once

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

The command refuses to overwrite a file. If one already exists, use its key ring and active kid according to the [HMAC guide](api-integration.md#link-xem-đơn-và-hmac); do not regenerate secrets to fix startup failures. Protect file access through Windows ACLs or owner-only permissions on Linux.

## 5. Start both runtimes

Open two PowerShell terminals at the repository root. Load the following into **both**. `local-dev` matches the newly generated key; use the configured active kid for an existing ring.

```powershell
$env:PUBLIC_ORIGIN = 'http://localhost:3000'
$env:LINK_SECRETS = Get-Content -Raw -LiteralPath .local/link-keys-local.json
$env:LINK_ACTIVE_KID = 'local-dev'
```

API terminal:

```powershell
./scripts/Run-Local.ps1 -Mode api
```

Worker terminal:

```powershell
./scripts/Run-Local.ps1 -Mode worker
```

Notification dispatch is disabled by default. The API runs at `http://127.0.0.1:8080`. Match `PUBLIC_ORIGIN` to your frontend in both processes if it uses another origin.

```powershell
Invoke-RestMethod http://127.0.0.1:8080/api/v1/prices
```

## 6. Create an Owner for Admin

In the build/seed terminal from step 3, operational credentials remain available. Run the following interactively; the CLI prompts for the password twice without displaying it. `owner` is an example username chosen by the operator.

```powershell
pwsh -NoProfile -File scripts/staff/Manage-Staff.ps1 -Action create-owner -Username owner
```

In a new terminal, reload `CANE_OPERATIONS_DB_URL`, `CANE_OPERATIONS_DB_USER` and `CANE_OPERATIONS_DB_PASSWORD` from local configuration as in steps 2–3. Do not use API/worker credentials for the staff CLI. [CLI details](data-maintenance.md#tài-khoản-nhân-viên).

## 7. Stop the local session

Press Ctrl+C in both runtime terminals, then stop Compose:

```powershell
docker compose --env-file .local/dev.env stop
```

Data volumes remain intact. Close configuration terminals to discard process-local secret variables. For email/Telegram tests, follow the [notification guide](operations.md#thử-thông-báo-cục-bộ) in a dedicated test environment.

<a name="live-demo"></a>

## Recorded walkthrough

[MP4 · 4:43 · 1080p](asset/readme/backend-live-demo.mp4) · PowerShell 7 + Docker

Real local execution, edited from two terminal recordings. Typing and Enter stay at their original speed; output/waits play at 2×, with some long waits at 6×. The recording uses sample local data, with email and Telegram disabled.

| Time                                                  | Content                          | Purpose                                                                                                 |
| ----------------------------------------------------- | -------------------------------- | ------------------------------------------------------------------------------------------------------- |
| [00:00](asset/readme/backend-live-demo.mp4#t=0.800)   | Check tools                      | Confirm PowerShell 7, Java 25, Git and Docker work before setup.                                        |
| [00:13](asset/readme/backend-live-demo.mp4#t=13.925)  | Clone the repository             | Fetch a fresh backend clone from GitHub and check the repository toolchain.                             |
| [00:32](asset/readme/backend-live-demo.mp4#t=32.041)  | Start PostgreSQL and Redis       | Generate local configuration with random secrets; Compose uses isolated services and data volumes.      |
| [00:53](asset/readme/backend-live-demo.mp4#t=53.302)  | Migrate and grant runtime access | Flyway creates the schema; API and worker receive separate runtime permissions.                         |
| [01:33](asset/readme/backend-live-demo.mp4#t=93.391)  | Build, unit tests and seed       | Maven Wrapper packages the JAR; 207 unit tests pass, then local catalog/stock fixtures populate 9 SKUs. |
| [02:15](asset/readme/backend-live-demo.mp4#t=135.001) | Create a local HMAC key ring     | API and worker share local keys to sign and verify private order links; key values remain hidden.       |
| [02:33](asset/readme/backend-live-demo.mp4#t=153.617) | Start the API                    | Start the API profile, expose HTTP at `127.0.0.1:8080` and check readiness.                             |
| [03:03](asset/readme/backend-live-demo.mp4#t=183.353) | Start the worker                 | Run the worker profile in a separate terminal for background tasks, without an HTTP listener.           |
| [03:32](asset/readme/backend-live-demo.mp4#t=212.127) | Call six APIs                    | Read shop/prices → quote → create an order → read it with a token → request cancellation.               |
| [04:12](asset/readme/backend-live-demo.mp4#t=252.901) | Stop the environment             | Ctrl+C stops worker and API, then PostgreSQL/Redis stop; retain data volumes for the next run.          |

| API (under `/api/v1`)              | Result | Purpose                                                          |
| ---------------------------------- | ------ | ---------------------------------------------------------------- |
| `GET /shop`                        | 200    | Read shop configuration.                                         |
| `GET /prices`                      | 200    | Read seeded public prices.                                       |
| `POST /checkout/quote`             | 200    | Quote a pickup order paid by COD.                                |
| `POST /orders`                     | 201    | Create an order in the local database with an `Idempotency-Key`. |
| `GET /guest/order`                 | 200    | Read the private order with its token; the token is not printed. |
| `POST /guest/order/cancel-request` | 200    | Submit a cancellation request for that order.                    |

The recording uses sample local data with email/Telegram delivery disabled. It has Vietnamese on-screen guidance and no voice-over. It does not cover Owner creation, Admin sign-in, the full integration suite or VM deployment. See step 6 above for Owner creation.
