# Smart Attendance Fraud Detection System

A multi-signal academic attendance verification and fraud prevention platform built with **10 Java Spring Boot microservices**, a **Python FastAPI ML service**, a **React 19 + Vite web frontend**, and **TiDB Cloud Starter (MySQL 8.0-compatible)**.

Instead of trusting a single client-reported check-in, every attendance attempt passes through server-authoritative verification—time-bound QR/code validation, ArcFace facial recognition, Haversine GPS geofencing, and SHA-256 device fingerprinting—evaluated by deterministic fraud rules (`R1`–`R9`) and `IsolationForest` anomaly scoring.

[![Public Preview](https://img.shields.io/badge/Public%20Preview-Cloudflare%20Pages-F38020?logo=cloudflare&logoColor=white)](https://smart-attendance-fraud-detection.pages.dev/)
[![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)](#technology-stack)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?logo=springboot&logoColor=white)](#technology-stack)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.110%2B-009688?logo=fastapi&logoColor=white)](#technology-stack)
[![React](https://img.shields.io/badge/React-19.0.1-61DAFB?logo=react&logoColor=black)](#technology-stack)
[![TiDB](https://img.shields.io/badge/TiDB%20Cloud-MySQL%208.0-E30C34)](#database-architecture)

---

## Live Preview & Deployment Transparency

- **Public Frontend Preview (24/7 HTTPS):** [https://smart-attendance-fraud-detection.pages.dev/](https://smart-attendance-fraud-detection.pages.dev/)
- **Deployment Model:** **Card-free (₹0/month) hybrid architecture**—not a 24/7 cloud-hosted backend.

| Component | Where It Runs | Availability | Notes |
|---|---|---|---|
| **Public Frontend** | Cloudflare Pages Free | Always on (HTTPS) | `VITE_BACKEND_MODE=public`, `VITE_DEMO_MODE=false`. Displays an honest offline notice on `/login`; no mock login or simulated data. |
| **Database** | TiDB Cloud Starter | Always on (TLS `VERIFY_IDENTITY`) | 8 original schemas + 8 isolated `demo_` schemas (sanitized `v_ro_*` views for read-only access). |
| **Full Application Backend (11 Services)** | Local host (`127.0.0.1` only) | On demand | Complete Spring Boot microservices + Python ML service via `demo-start.ps1` / `start-local.ps1`. |
| **Lightweight Demo Backend (`backend/demo-service`)** | Standalone Spring Boot + Spring JDBC | **Railway deployment pending** | Read-only synthetic exploration with JWT auth, zero Eureka/ML dependency, restricted physical verification (`503 DEMO_FEATURE_UNAVAILABLE`). |
| **Demo HTTPS Ingress** | Cloudflare Quick Tunnel | On demand | Ephemeral `trycloudflare.com` URL gated by `scripts/demo-proxy.mjs` (passcode cookie). |
| **Biometric Endpoints** | `face-service` + `ml-service` | Private / blocked default | `/api/student/face/**` and `/api/ml/**` return `HTTP 403` through the demo proxy by default. |

See [DEPLOYMENT_HYBRID.md](DEPLOYMENT_HYBRID.md) and [docs/INTERVIEW_DEMO.md](docs/INTERVIEW_DEMO.md) for the live demonstration workflow.

---

## Problem Statement

Conventional classroom and basic digital attendance tools are vulnerable to proxy check-ins, shared static QR/links, off-campus GPS spoofing, browser-side status tampering, and uncontrolled device sharing. Binary `Present` / `Absent` logs also leave faculty with no diagnostic evidence to review suspicious attempts.

## Proposed Solution

This platform splits verification across isolated, JWT-secured microservices that independently report signed verification signals (`X-Service-Auth`) to the Attendance Service:

1. **Dynamic QR & Manual Code Validation** (SHA-256 hashed, expiring session tokens)
2. **Biometric Face Verification** (InsightFace `buffalo_sc` / ArcFace 512-D embeddings, cosine similarity `>= 0.82`)
3. **GPS Geofencing** (Haversine distance, accuracy `<= 200 m`, anti-replay freshness window)
4. **Device Binding** (per-student salted SHA-256 device fingerprints, faculty-approved resets)
5. **Fraud Engine & ML Scoring** (deterministic rules `R1`–`R9` + `IsolationForest` anomaly prediction)

---

## Key Features & Role Capabilities

| Role | Capabilities |
|---|---|
| **Student** | First-login password change, 4-step enrollment setup, live eligible session discovery, ordered QR/face/GPS/device check-in, attendance history & details calendar, read-only profile consistency |
| **Faculty** | Subject & student cohort management, device reset approvals, GPS-anchored live session creation, dynamic QR & 6-digit manual code display, live rosters, batched attendance reports, subject-scoped fraud alerts & analytics |
| **Admin** | Faculty CRUD, student & subject directories, department management, persistent system settings, administrative activity log, cross-department fraud monitoring |

---

## Technology Stack

| Layer | Technologies |
|---|---|
| **Frontend** | React `19.0.1`, Vite `6.2.3` (npm-standardized), Tailwind CSS `4.1.14`, React Router DOM `7.18.2`, Lucide React `0.546.0`, Motion `12.23.24`, `qrcode.react` `4.2.0`, `jsqr` `1.4.0`, `leaflet` `1.9.4` |
| **Discovery & Gateway** | Spring Cloud `2023.0.3`, Netflix Eureka Server/Client, Spring Cloud Gateway (`discovery.locator.enabled: false`) |
| **Backend Services** | Java `17` (built with JDK 21), Spring Boot `3.3.5`, Spring Data JPA / Hibernate, Spring Security, JJWT `0.12.6`, BCrypt |
| **ML & Biometrics** | Python `3.11+`, FastAPI `>=0.110.0`, Uvicorn, Pydantic, InsightFace `>=0.7.3` (`buffalo_sc`), ONNX Runtime, OpenCV headless, scikit-learn `>=1.4.0` (`IsolationForest`), NumPy, Pandas, PyJWT, `py_eureka_client` |
| **Database** | TiDB Cloud Starter (MySQL 8.0-compatible, TLS `VERIFY_IDENTITY`) or local MySQL `8.0+`; H2 for Java unit tests |
| **Deployment & Tooling** | Cloudflare Pages Free, Cloudflare Quick Tunnel (`cloudflared`), PowerShell automation, zero-dependency Node.js reverse proxy |

---

## System Architecture

```mermaid
flowchart TB
    Public["Public Reviewer Browser"]
    Demo["Live Demo Browser (Desktop / Mobile)"]
    CFP["Cloudflare Pages<br/>Static React 19 + Vite UI"]
    CFT["Cloudflare Quick Tunnel<br/>Ephemeral HTTPS"]

    subgraph Local["Local Backend (127.0.0.1 Loopback)"]
        Proxy["demo-proxy.mjs :4173<br/>Passcode Gate · Biometrics Blocked"]
        GW["API Gateway :8081"]
        EU["Eureka Server :8761"]

        Auth["auth-service :8082"]
        Fac["faculty-service :8083"]
        Stu["student-service :8084"]
        Att["attendance-service :8085"]
        Face["face-service :8086"]
        Dev["device-service :8087"]
        Loc["location-service :8088"]
        Fraud["fraud-service :8089"]
        ML["ml-service :8090<br/>FastAPI · ArcFace + IsolationForest"]
    end

    DB[("TiDB Cloud Starter<br/>8 Isolated Schemas · TLS")]

    Public --> CFP
    Demo --> CFT --> Proxy --> GW
    GW --> Auth & Fac & Stu & Att & Face & Dev & Loc & Fraud & ML

    Auth & GW & Fac & Stu & Att & Face & Dev & Loc & Fraud & ML -.-> EU
    Auth & Fac & Stu & Att & Dev & Loc & Fraud & ML --> DB
```

Full component and dependency matrix: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

---

## Microservices (11 Backend Services)

| # | Service | Path | Port | Primary Responsibility | Database Schema |
|---|---|---|---|---|---|
| 1 | `eureka-server` | `backend/eureka-server` | `8761` | Service registry & discovery | — |
| 2 | `api-gateway` | `backend/api-gateway` | `8081` | Explicit route gateway & CORS policy | — |
| 3 | `auth-service` | `backend/auth-service` | `8082` | Login/logout, BCrypt, JWT issuance, first-login password enforcement | `attendance_auth_db` |
| 4 | `faculty-service` | `backend/faculty-service` | `8083` | Faculty/Admin governance, subjects, departments, settings, audit logs, fraud/analytics queries | `attendance_faculty_db` |
| 5 | `student-service` | `backend/student-service` | `8084` | Student profiles, eligibility lookup, stored biometric/device enrollments | `attendance_student_db` |
| 6 | `attendance-service` | `backend/attendance-service` | `8085` | Live sessions, QR/code checks, signal aggregation, auto-absent expiration, records | `attendance_db` |
| 7 | `face-service` | `backend/face-service` | `8086` | Image decoding, ML embedding orchestration, cosine similarity (`>= 0.82`) | — *(stateless)* |
| 8 | `device-service` | `backend/device-service` | `8087` | Salted SHA-256 device hashing, conflict checks, reset enforcement | `attendance_device_db` |
| 9 | `location-service` | `backend/location-service` | `8088` | Bounds, accuracy (`<= 200 m`), freshness, Haversine geofencing | `attendance_location_db` |
| 10 | `fraud-service` | `backend/fraud-service` | `8089` | Deterministic rules `R1`–`R9`, ML score persistence & alerts | `attendance_fraud_db` |
| 11 | `ml-service` | `backend/ml-service` | `8090` | InsightFace `buffalo_sc` embeddings + `IsolationForest` anomaly scoring | `attendance_ml_db` |

---

## Attendance Verification Workflow

```mermaid
sequenceDiagram
    actor Faculty
    actor Student
    participant UI as React UI
    participant GW as API Gateway
    participant Att as Attendance
    participant Face as Face Service
    participant Loc as Location Service
    participant Dev as Device Service
    participant Fraud as Fraud Service
    participant ML as ML Service

    Faculty->>GW: Create live session (GPS, radius, duration)
    GW->>Att: Persist session + SHA-256 QR hash
    Student->>GW: Verify QR / 6-digit manual code
    GW->>Att: Validate LIVE + expiry -> create attemptId
    Student->>GW: Submit live camera frame
    GW->>Face: Request 512-D embedding from ML
    Face->>ML: POST /api/ml/face/embedding
    Face->>Att: X-Service-Auth signal (FACE_MATCH / MISMATCH)
    Student->>GW: Submit GPS coordinates + accuracy + timestamp
    GW->>Loc: Haversine + freshness + uncertainty check
    Loc->>Att: X-Service-Auth signal (LOCATION_VALID / OUT / UNCERTAIN)
    Student->>GW: Submit browser/hardware signals
    GW->>Dev: Compare salted SHA-256 fingerprint
    Dev->>Att: X-Service-Auth signal (DEVICE_RECOGNIZED / MISMATCH)
    Att->>Fraud: POST /api/fraud/evaluate (X-Service-Auth)
    Fraud->>ML: POST /api/ml/predict (10-feature vector)
    Fraud-->>Att: Decision + risk level + triggered rules + ML score
    Att-->>UI: Persist final record (PRESENT / SUSPICIOUS / REJECTED / PENDING)
```

---

## Verification & Fraud Detection Details

- **Dynamic QR & Manual Code:** `QR_<UUID>` tokens stored as SHA-256 digests (`qr_token_hash`) with issued/expiry timestamps; plaintext tokens are never exposed to student live-session endpoints. Expired sessions close automatically and mark eligible non-participating students `ABSENT` without overwriting existing decisions.
- **Face Recognition & Enrollment:** InsightFace `buffalo_sc` (SCRFD detector + ArcFace `w600k_mbf.onnx`) produces L2-normalized 512-D embeddings. Rejects zero or multiple faces, checks cosine similarity (`>= 0.82`), and surfaces explicit `SERVICE_UNAVAILABLE` if `ml-service` is unreachable. Pretrained weights are excluded from Git (non-commercial research license).
- **GPS Geofencing:** Uses authoritative faculty coordinates and radius fetched directly from `attendance-service`. Enforces valid coordinate bounds, non-null accuracy `<= 200 m`, timestamp freshness (`-60 s` to `+300 s`), and retryable `LOCATION_UNCERTAIN` handling near radius boundaries.
- **Device Binding:** Computes a per-student salted SHA-256 hash from browser/hardware metadata, blocks cross-account reuse (`409 Conflict`), and requires faculty-approved reset before replacing a bound device.
- **Deterministic Fraud Rules (`R1`–`R9`):**
  - `R1_INVALID_QR_CODE` (`CRITICAL`), `R2_FACE_MISMATCH` (`CRITICAL`), `R3_UNENROLLED_FACE` (`CRITICAL`), `R4_LOCATION_OUT_OF_BOUNDS` (`CRITICAL`), `R5_DEVICE_MISMATCH` (`CRITICAL`) → **`REJECTED`**
  - `R6_NEW_DEVICE` (`WARNING`) → **`SUSPICIOUS`** (`HIGH` risk) if no critical rule triggers
  - `R4_LOCATION_UNCERTAIN_RETRYABLE`, `R7_INCOMPLETE_PIPELINE`, `R8_SERVICE_UNAVAILABLE` (`INFO`) → **`PENDING`**
  - `R9_ML_ANOMALY_DETECTED` (`WARNING`) → escalates `SAFE` to `SUSPICIOUS` (`HIGH`) when `IsolationForest` flags `ANOMALOUS` (cannot override `CRITICAL` rejections)
- **ML Anomaly Model:** `sklearn.ensemble.IsolationForest` trained via `backend/ml-service/train_model.py` on 10 features (`qr_valid`, `face_valid`, `device_valid`, `location_valid`, `device_known`, `device_change_indicator`, `attendance_hour`, `attendance_day_of_week`, `fraud_rule_count`, `deterministic_risk_level_encoded`). ML scores persist in `attendance_fraud_db.fraud_assessments` (`ml_anomaly_score`, `ml_anomaly_label`) and remain `NULL` if ML is unavailable.

---

## Security Highlights

- Fail-closed `JWT_SECRET` (≥32 bytes) and `INTERNAL_SERVICE_SECRET` (`X-Service-Auth`) across services.
- Mandatory first-login password change (`mustChangePassword` claim enforced in Java & FastAPI).
- Strict `@college.edu` authentication validation with no demo bypasses.
- Explicit API Gateway routes (`discovery.locator.enabled: false`) and loopback-only local binding (`127.0.0.1`).
- Protected reverse proxy (`scripts/demo-proxy.mjs`) with HTTP-only passcode cookie, `Host` allowlist, same-origin `Origin` handling, and `403` blocks on internal/actuator/eureka/ML/biometric routes.

Full security breakdown: [docs/SECURITY.md](docs/SECURITY.md).

---

## Database Architecture

8 dedicated MySQL/TiDB schemas (`ddl-auto=none` and TLS `VERIFY_IDENTITY` under the `tidb` profile; prefixed via `DB_SCHEMA_PREFIX` / `MYSQL_DB_PREFIX` for isolated demos):

| Schema | Owning Service | Tables |
|---|---|---|
| `attendance_auth_db` | `auth-service` | `users` |
| `attendance_faculty_db` | `faculty-service` | `departments`, `faculty`, `subjects`, `student_subject_assignments`, `admin_activities`, `system_settings` |
| `attendance_student_db` | `student-service` | `students`, `face_enrollments`, `device_enrollments` |
| `attendance_db` | `attendance-service` | `attendance_sessions`, `attendance_verification_attempts`, `attendance_records` |
| `attendance_device_db` | `device-service` | `device_enrollments`, `device_verification_attempts` |
| `attendance_location_db` | `location-service` | `location_verification_attempts` |
| `attendance_fraud_db` | `fraud-service` | `fraud_assessments`, `triggered_rules` |
| `attendance_ml_db` | `ml-service` | `ml_attendance_features` |

---

## Screenshots

All screenshots are fresh captures from the isolated read-only `cloud_demo` environment using synthetic accounts only—no personal emails, credentials, biometric frames, or GPS coordinates.

| Public Landing Page | Sign-In Page |
| :---: | :---: |
| ![Landing Page](docs/screenshots/landing.png) | ![Login Page](docs/screenshots/login.png) |

| Student Dashboard (`DEMO-STU-001`, Sem 1) | Faculty Workspace |
| :---: | :---: |
| ![Student Dashboard](docs/screenshots/student-dashboard.png) | ![Faculty Dashboard](docs/screenshots/faculty-dashboard.png) |

| Admin Control Center | Faculty Attendance Reports (`Dept: DEMO · Sem 1 · Sec A`) |
| :---: | :---: |
| ![Admin Dashboard](docs/screenshots/admin-dashboard.png) | ![Attendance History](docs/screenshots/attendance-history.png) |

| Admin Fraud & Anomaly Monitoring | Mobile Student Dashboard (`390×844`) |
| :---: | :---: |
| ![Fraud Monitoring](docs/screenshots/fraud-monitoring.png) | ![Mobile Student Dashboard](docs/screenshots/mobile-dashboard.png) |

---

## Repository Structure

```text
Smart-Attendance-Fraud-Detection/
├── backend/
│   ├── demo-service/            # Lightweight read-only Spring JDBC demo backend (Railway pending)
│   └── ...                      # 10 Spring Boot microservices + Python FastAPI ml-service
├── frontend/                    # React 19 + Vite + Tailwind v4 SPA (npm-standardized)
│   ├── public/                  # _redirects, _headers, favicon assets
│   ├── src/                     # Role-scoped pages, layouts, context, API client
│   ├── .env.example             # Local dev env template (placeholders)
│   └── .env.production.example  # Cloudflare Pages env template (placeholders)
├── scripts/
│   ├── demo-provision.py        # Safe isolated demo_ schema checker & synthetic seeder
│   ├── demo-proxy.mjs           # Zero-dep passcode-gated same-origin reverse proxy
│   ├── demo-schema-ddl.sql      # Structure-only 8-schema / 19-table DDL template
│   └── demo-set-env.ps1         # Hidden-input PowerShell credential loader
├── docs/
│   ├── ARCHITECTURE.md
│   ├── SETUP.md
│   ├── API_OVERVIEW.md
│   ├── SECURITY.md
│   ├── TESTING.md
│   ├── INTERVIEW_DEMO.md
│   └── screenshots/             # 8 privacy-reviewed UI screenshots (desktop + mobile)
├── tests/                       # 21 Python cross-service regression test modules
├── start-local.ps1              # Start 11 services on 127.0.0.1 in dependency order
├── stop-local.ps1               # Stop tracked local service PIDs safely
├── check-health.ps1             # Accurate UP / REGISTERED BUT UNVERIFIED / STARTING / DOWN
├── demo-start.ps1               # One-command protected demo + Quick Tunnel launcher
├── demo-stop.ps1                # Safe demo shutdown & ephemeral file cleanup
├── DEPLOYMENT_HYBRID.md         # Hybrid Cloudflare Pages + TiDB + local backend guide
└── README.md
```

---

## Quick Start (Summary)

Full instructions and environment variable placeholders are in [docs/SETUP.md](docs/SETUP.md).

```powershell
# 1. Install & build frontend (npm only)
cd frontend && npm ci && npm run build && cd ..

# 2. Load TiDB credentials & ephemeral secrets securely (Windows PowerShell)
Set-ExecutionPolicy -Scope Process Bypass
.\scripts\demo-set-env.ps1 -SchemaPrefix demo_

# 3. Start all 11 loopback services + protected proxy + Quick Tunnel
.\demo-start.ps1 -SchemaPrefix demo_ -Profile tidb

# 4. Check accurate readiness across all services
.\check-health.ps1

# 5. Stop cleanly
.\demo-stop.ps1 -IncludeBackend
```

---

## Testing & Verification Summary

- **Java Spring Boot tests:** `160 / 160` passed (H2 test profile baseline)
- **Python ML tests:** `39 / 39` passed (`pytest`)
- **Frontend:** `npm ci` (`209` packages) and `npm run build` (`1,792` modules) passed on Node `v22.22.3`
- **Cloudflare Pages public build:** `1.06 MB`, zero `localhost` or `github.io` leaks, verified offline `503` behavior via Chrome CDP
- **Demo proxy security tests:** `15 / 15` loopback + live HTTPS gate checks passed (including cross-origin `403` and biometric `403` default blocks)
- **TiDB isolation integrity:** `19 / 19` canonical table SHA-256 checksums unchanged across original schemas

Full record: [docs/TESTING.md](docs/TESTING.md).

---

## Documentation Index

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — system topology, call matrix, schema ownership, verification pipeline
- [docs/SETUP.md](docs/SETUP.md) — local setup, build commands, environment placeholders, demo provisioning
- [docs/API_OVERVIEW.md](docs/API_OVERVIEW.md) — gateway routes, role access, internal & proxy-blocked paths
- [docs/SECURITY.md](docs/SECURITY.md) — JWT, RBAC, `X-Service-Auth`, anti-spoofing controls, demo proxy protections
- [docs/TESTING.md](docs/TESTING.md) — verified test counts, Phase 4 checks, known test limitations
- [docs/INTERVIEW_DEMO.md](docs/INTERVIEW_DEMO.md) — repeatable 5-minute interview demonstration runbook
- [DEPLOYMENT_HYBRID.md](DEPLOYMENT_HYBRID.md) — Cloudflare Pages build settings and card-free hybrid deployment guide

---

## Current Limitations

- **Hybrid hosting:** Public preview hosts the static frontend only; authentication and API workflows require starting the local 11-service backend on demand.
- **Biometric model licensing:** InsightFace `buffalo_sc` weights are limited to non-commercial research/academic use; biometric routes are blocked (`403`) by default on the public demo proxy.
- **No face liveness model yet:** Dedicated anti-spoofing (printed photo / screen replay detection) is not yet implemented.
- **Synthetic ML training data:** `IsolationForest` is trained on synthetic records generated by `train_model.py`; real-world fraud detection precision/recall is not claimed.
- **Ephemeral Quick Tunnel URLs:** Each `demo-start.ps1` run generates a new random `trycloudflare.com` hostname whose DNS propagation can take 10–60+ seconds.
- **Partial Actuator coverage:** 9 of 10 Java services do not expose `/actuator/health`, so `check-health.ps1` reports them honestly as `REGISTERED BUT UNVERIFIED`.

## Future Improvements

- Add passive/active face liveness detection in `ml-service`.
- Expose `/actuator/health` across all remaining Java microservices.
- Support polygon campus geofencing and impossible-travel velocity correlation.
- Add automated ML retraining and evaluation pipelines against labeled audit outcomes.
- Explore containerized orchestration once dedicated cloud compute budget is available.

---

## Author

- **Yadesh M** — [@yadesh-coder](https://github.com/yadesh-coder)
- Repository: [https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection](https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection)
- Contributor: [@Visothan](https://github.com/Visothan)
