# Local Setup Guide

This guide covers prerequisites, environment configuration, building all services, and running the Smart Attendance Fraud Detection System locally on Windows (PowerShell) with either TiDB Cloud Starter (default `tidb` profile) or local MySQL 8.0+ (`local` profile).

---

## 1. Prerequisites

| Tool | Required Version | Purpose |
|---|---|---|
| JDK | **21** (compiles Java 17 bytecode) | Run all 10 Spring Boot services |
| Maven | **3.9+** | Build & test Java microservices |
| Python | **3.11+** (venv at `backend/ml-service/.venv`) | Run FastAPI ML service & helper scripts |
| Node.js / npm | **22 LTS** / **10+** | Frontend (`npm ci` / `npm run build`) & reverse proxy |
| Database | TiDB Cloud Starter (TLS) or MySQL `8.0+` | 8 application schemas |
| `cloudflared` | Official portable binary (optional for demos) | Ephemeral HTTPS Quick Tunnel |

> **Package manager note:** The frontend is standardized strictly on **npm** (`frontend/package-lock.json`). Do not reintroduce `bun.lock`.

---

## 2. Clone & Build

```powershell
git clone https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection.git
cd Smart-Attendance-Fraud-Detection
```

### Build Frontend
```powershell
cd frontend
npm ci
npm run build
cd ..
```

### Build Java Microservices
Run inside each service under `backend/` (or iterate with PowerShell):
```powershell
$services = @(
  'eureka-server','api-gateway','auth-service','faculty-service',
  'student-service','attendance-service','face-service','device-service',
  'location-service','fraud-service'
)
foreach ($s in $services) {
  Push-Location "backend\$s"
  mvn clean package -DskipTests
  if ($LASTEXITCODE -ne 0) { throw "Build failed for $s" }
  Pop-Location
}
```

### Set Up Python ML Service
```powershell
cd backend\ml-service
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements.txt
cd ..\..
```

Pretrained InsightFace weights (`buffalo_sc`: `det_500m.onnx`, `w600k_mbf.onnx`) are excluded from Git and downloaded by InsightFace into `~/.insightface/models/buffalo_sc/` on first use (non-commercial research/academic usage only).

---

## 3. Environment Variables (Placeholders Only)

Never commit real credentials, `.env` files, or TLS private keys.

### Database (`tidb` profile — TLS mandatory)
| Variable | Example / Placeholder |
|---|---|
| `DB_HOST` | `<your-tidb-host>` |
| `DB_PORT` | `4000` |
| `DB_USERNAME` | `<your-tidb-username>` |
| `DB_PASSWORD` | `<your-tidb-password>` |
| `DB_SSL_CA` | `<absolute-path-to-isrgrootx1.pem>` |
| `DB_SSL_MODE` | `VERIFY_IDENTITY` |
| `DB_DDL_AUTO` | `none` |
| `DB_CREATE_IF_NOT_EXIST` | `false` |
| `DB_ALLOW_PUBLIC_KEY_RETRIEVAL` | `false` |
| `DB_SCHEMA_PREFIX` | `demo_` (isolated) or blank (original schemas) |
| `ATTENDANCE_DB_TIMEZONE` | `UTC` |

Python ML aliases: `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_SSL_CA`, `MYSQL_SSL_VERIFY_IDENTITY=true`, `MYSQL_DB_PREFIX`.

### Security (Fail-Closed — Required)
| Variable | Requirement |
|---|---|
| `JWT_SECRET` | Random secret, **at least 32 UTF-8 bytes**, shared across all 9 JWT-validating services |
| `INTERNAL_SERVICE_SECRET` | Shared random secret for `X-Service-Auth` internal calls |

### Frontend (`frontend/.env.production.example`)
| Variable | Cloudflare Pages (Public) | Local Dev (`frontend/.env`) |
|---|---|---|
| `VITE_API_BASE_URL` | *(blank)* | `http://localhost:8081` |
| `VITE_BACKEND_MODE` | `public` | *(unset)* |
| `VITE_DEMO_MODE` | `false` | `false` |

---

## 4. Secure Credential Loader (Recommended on Windows)

Use the interactive hidden-input helper to populate process-only environment variables (writes nothing to disk and never prints passwords):

```powershell
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\demo-set-env.ps1 -SchemaPrefix demo_
```

This also generates high-entropy ephemeral values for `JWT_SECRET` and `INTERNAL_SERVICE_SECRET` if not already set.

---

## 5. One-Time Isolated Demo Schema Provisioning

To create isolated `<prefix>attendance_*` schemas from the structure-only DDL template (`scripts/demo-schema-ddl.sql`) with strictly synthetic `@college.edu` accounts:

```powershell
.\backend\ml-service\.venv\Scripts\python.exe .\scripts\demo-provision.py --prefix demo_ --provision --confirm-create-schemas
```

- Refuses empty or unsafe prefixes (never touches unprefixed original schemas).
- Requires explicit `--confirm-create-schemas`.
- Hashes synthetic passwords with BCrypt via local Maven `spring-security-crypto` (`jshell`) or `bcrypt` if installed.
- Saves synthetic login credentials outside Git at `$env:TEMP\smart-attendance-demo\demo-credentials.txt`.

Read-only schema preflight check anytime:
```powershell
.\backend\ml-service\.venv\Scripts\python.exe .\scripts\demo-provision.py --prefix demo_ --check-only
```

---

## 6. Start, Verify Health & Stop

### Start All 11 Services + Protected Demo Proxy + Quick Tunnel
```powershell
.\demo-start.ps1 -SchemaPrefix demo_ -Profile tidb
```

### Start Local Backend Only (No Tunnel)
```powershell
.\start-local.ps1 -Profile tidb -SchemaPrefix demo_ -RequireSchemaPrefix -StartFrontend
```

### Check Health
```powershell
.\check-health.ps1
```
Statuses distinguish `UP` (verified HTTP `200` probe), `REGISTERED BUT UNVERIFIED` (Eureka `UP`, no Actuator endpoint), `STARTING`, and `DOWN`.

### Stop Safely
```powershell
.\demo-stop.ps1 -IncludeBackend
```
Or if started via `start-local.ps1`:
```powershell
.\stop-local.ps1 -IncludeFrontend
```

For full hybrid deployment details, see [../DEPLOYMENT_HYBRID.md](../DEPLOYMENT_HYBRID.md).
