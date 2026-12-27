# Hybrid Deployment & Live Demonstration Guide (₹0 / Card-Free)

This guide documents **Option C** from the Phase 4B feasibility assessment:
- **Public Frontend (24/7 HTTPS, ₹0, no card):** Cloudflare Pages Free
- **Managed Database (24/7 TLS, ₹0, no card):** TiDB Cloud Starter
- **Backend (11 microservices, ₹0, no card):** Existing local Spring Boot + FastAPI stack
- **Live Demo Ingress (scheduled demos, ₹0, no account/card):** Protected Cloudflare Quick Tunnel (`trycloudflare.com`)

---

## 1. Cloudflare Pages Build Settings (Public Frontend)

Connect the GitHub repository (`yadesh-coder/Smart-Attendance-Fraud-Detection`, branch `main`) to **Cloudflare Pages**:

| Setting | Value |
|---|---|
| **Framework preset** | `Vite` |
| **Root directory** | `frontend` |
| **Build command** | `npm run build` |
| **Build output directory** | `dist` |
| **Node.js version** | `20` (or `22`) |

### Cloudflare Pages Environment Variables
| Variable | Value | Purpose |
|---|---|---|
| `VITE_API_BASE_URL` | *(blank)* | Keeps public preview cleanly decoupled from ephemeral tunnel URLs |
| `VITE_BACKEND_MODE` | `public` | Displays honest offline notice on `/login` and prevents broken HTML 404/405 API errors |
| `VITE_DEMO_MODE` | `false` | Never serves simulated auth or attendance data |

SPA route refreshes (`/login`, `/admin/*`, `/faculty/*`, `/student/*`) are handled automatically by `frontend/public/_redirects` and security/permission headers by `frontend/public/_headers`.

> **Important:** The public Cloudflare Pages deployment never embeds secrets, database credentials, biometric data, or hardcoded `localhost` URLs. It never needs to be edited or rebuilt when a temporary demonstration tunnel URL changes.

---

## 2. Windows Prerequisites (Local Backend & Demo)

- **JDK 21** (target bytecode Java 17) & **Maven 3.9+**
- **Python 3.11** with `backend/ml-service/.venv` installed
- **Node.js 20+** & **npm**
- **cloudflared** (installed on `PATH`, `%LOCALAPPDATA%\cloudflared\cloudflared.exe`, or via `$env:CLOUDFLARED_PATH`)
- TiDB CA certificate (`isrgrootx1.pem`) stored **outside** Git

---

## 3. Required Local Backend Environment Variables

Set these securely in your PowerShell session (never commit or hardcode them):

- **Database (TiDB Cloud Starter, TLS mandatory):**
  - `DB_HOST`, `DB_PORT`, `DB_USERNAME`, `DB_PASSWORD`, `DB_SSL_CA`
  - `DB_SSL_MODE=VERIFY_IDENTITY`, `DB_DDL_AUTO=none`, `DB_CREATE_IF_NOT_EXIST=false`, `DB_ALLOW_PUBLIC_KEY_RETRIEVAL=false`
  - Python ML aliases: `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_SSL_CA`, `MYSQL_SSL_VERIFY_IDENTITY=true`
- **Security (required, fail-closed):**
  - `JWT_SECRET` (identical random secret, ≥32 bytes, shared across all 9 JWT services)
  - `INTERNAL_SERVICE_SECRET` (shared `X-Service-Auth` secret for internal service-to-service endpoints)
- **Database Isolation & Timezone:**
  - `DB_SCHEMA_PREFIX` / `MYSQL_DB_PREFIX` (e.g., `demo_` for isolated demos; leave empty only for approved original schemas)
  - `ATTENDANCE_DB_TIMEZONE=UTC`
- **Service Endpoints (defaults to loopback `127.0.0.1`):**
  - `GATEWAY_SERVICE_URL=http://127.0.0.1:8081`
  - `FACULTY_SERVICE_INTERNAL_URL=http://127.0.0.1:8083`
  - `STUDENT_SERVICE_INTERNAL_URL=http://127.0.0.1:8084`
  - `ATTENDANCE_SERVICE_INTERNAL_URL=http://127.0.0.1:8085`
  - `ML_SERVICE_URL=http://127.0.0.1:8090/api/ml`

---

## 4. Scheduled Live Demonstration Workflow (One-Command Repeatable Setup)

### A. One-Time Isolated Demo Database Provisioning (Requires Your Approval)
Before running a live TiDB demo for the first time, provision the 8 isolated `demo_*` schemas using structure-only DDL (`scripts/demo-schema-ddl.sql`) and strictly synthetic demo accounts (never copies original records, credentials, biometrics, or GPS):
```powershell
# 1. Load credentials securely in the current PowerShell process (hidden password prompt)
powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\demo-set-env.ps1 -SchemaPrefix demo_

# 2. Provision isolated demo_ schemas ONLY after reviewing and approving schema creation:
.\backend\ml-service\.venv\Scripts\python.exe .\scripts\demo-provision.py --prefix demo_ --provision --confirm-create-schemas
```
*(Or in an interactive PowerShell session where `Set-ExecutionPolicy -Scope Process Bypass` is run once, you can invoke `.\scripts\demo-set-env.ps1` and `.\demo-start.ps1` directly.)*
- Synthetic accounts use `@college.edu` (`admin.demo@college.edu`, `faculty.demo@college.edu`, `student.demo@college.edu`) to satisfy strict institutional email validation with no auth bypasses.
- Synthetic credentials are saved outside Git at `$env:TEMP\smart-attendance-demo\demo-credentials.txt` (never printed).
- Read-only schema check anytime:
  ```powershell
  .\backend\ml-service\.venv\Scripts\python.exe .\scripts\demo-provision.py --prefix demo_ --check-only
  ```

### B. Start Complete Protected Demo
```powershell
# Run once per new PowerShell window to allow local scripts without changing system policy:
Set-ExecutionPolicy -Scope Process Bypass

# 1. Load credentials securely (if starting a fresh PowerShell window)
.\scripts\demo-set-env.ps1 -SchemaPrefix demo_

# 2. Run isolated schema preflight, start all 11 loopback services, build same-origin
#    frontend in %TEMP%, start passcode-gated proxy (biometric OFF by default),
#    and open an ephemeral Cloudflare Quick Tunnel:
.\demo-start.ps1 -SchemaPrefix demo_ -Profile tidb
```
*(Pass `-AllowBiometric` only if you explicitly approve running face verification during a private academic demonstration.)*

### C. Retrieve Temporary HTTPS URL & Gate Passcode
```powershell
# Temporary HTTPS demo URL (never printed with secrets):
Get-Content "$env:TEMP\smart-attendance-demo\demo-url.txt"

# Ephemeral gate passcode (saved outside Git):
Get-Content "$env:TEMP\smart-attendance-demo\demo-gate-passcode.txt"
```

### D. Check Application Health
```powershell
.\check-health.ps1
```

### E. Stop Demo Safely (Leaves Unrelated Processes & Local MySQL Untouched)
```powershell
.\demo-stop.ps1 -IncludeBackend
```

---

## 5. Security & Licensing Notes

- All 11 backend services bind strictly to **`127.0.0.1`**; only the passcode-gated proxy is exposed through the tunnel.
- `scripts/demo-proxy.mjs` explicitly blocks `/api/*/internal/**`, `/api/fraud/evaluate`, `/api/student/enrollment/{face,device}`, `/api/ml/face/verify`, `/actuator/**`, and `/eureka/**` with `HTTP 403`.
- InsightFace pretrained weights (`buffalo_sc`: `det_500m.onnx`, `w600k_mbf.onnx`) are restricted to **non-commercial research/academic demonstration only** and remain excluded from public Git.

---

## 6. Troubleshooting

- **`JWT_SECRET environment variable must be set...`**: Set a ≥32-byte random secret in your PowerShell session before running `start-local.ps1` / `demo-start.ps1`.
- **`cloudflared executable not found`**: Install `cloudflared` or set `$env:CLOUDFLARED_PATH` to its path.
- **`Public preview — backend services are offline`**: Expected on Cloudflare Pages between live demo windows; use the active `trycloudflare.com/login` URL printed by `demo-start.ps1` during demonstrations.
- **Mobile GPS / camera blocked**: Ensure you open the **HTTPS** `trycloudflare.com` URL (not plain HTTP LAN IP).
