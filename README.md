# Smart Attendance & Fraud Detection System

A full-stack academic attendance platform built with **Java (Spring Boot)**, **React**, **Python (FastAPI)**, and **TiDB Cloud** to prevent proxy attendance through multi-factor verification, deterministic fraud rules (`R1`–`R9`), machine learning anomaly detection, and scheduled session lifecycle automation across Student, Faculty, and Administrator workspaces.

[![Java](https://img.shields.io/badge/Java-17%2B-ED8B00?logo=openjdk&logoColor=white)](#technology-stack)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?logo=springboot&logoColor=white)](#technology-stack)
[![React](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)](#technology-stack)
[![Python](https://img.shields.io/badge/Python-3.11%2B-3776AB?logo=python&logoColor=white)](#technology-stack)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.110%2B-009688?logo=fastapi&logoColor=white)](#technology-stack)
[![TiDB](https://img.shields.io/badge/TiDB%20Cloud-MySQL%208.0-E30C34)](#database-architecture)
[![License](https://img.shields.io/badge/License-MIT-blue.svg)](LICENSE)

## Live Deployment Status

| Resource | Details |
| :--- | :--- |
| **Production Website** | [smart-attendance-fraud-detection.pages.dev](https://smart-attendance-fraud-detection.pages.dev/) |
| **Login** | [smart-attendance-fraud-detection.pages.dev/login](https://smart-attendance-fraud-detection.pages.dev/login) |
| **Production API Health** | [cloud-api /api/health](https://cloud-api-production-86755143.up.railway.app/api/health) · [Readiness (/api/ready)](https://cloud-api-production-86755143.up.railway.app/api/ready) |
| **Read-Only Demo API Health** | [demo-service /api/health](https://demo-service-production-3c8fa94a.up.railway.app/api/health) · [Readiness (/api/ready)](https://demo-service-production-3c8fa94a.up.railway.app/api/ready) |

| Environment | Status | Details |
| :--- | :--- | :--- |
| **Persistent Production App** | **Live** | Cloudflare Pages frontend (`production` mode) connected to Railway `backend/cloud-api` and private Railway `backend/cloud-ml` (no public domain; persistent model volume at `/models`), backed by 8 isolated `prod_attendance_*` TiDB Cloud schemas (`21` tables including `V3` `revoked_tokens`). |
| **Read-Only Demo Service** | **Live (Preserved)** | Railway `backend/demo-service` remains deployed separately over sanitized read-only views of synthetic `demo_*` data. |
| **Original 11-Service Architecture** | **Preserved Locally** | Complete Eureka + API Gateway + 8 domain services + Python ML service retained under `backend/` for local academic and architectural reference. |

No personal emails, credentials, database secrets, JWT secrets, or biometric templates are published in this repository.

## Key Features

- **Scheduled Attendance Sessions:** Create sessions in `Asia/Kolkata` (`IST`) for immediate launch or future scheduling; backend scheduler (`SessionLifecycleScheduler`) automatically transitions `SCHEDULED` → `LIVE` → `CLOSED` (with idempotent `ABSENT` marking) and flags missed offline windows as `MISSED_REVIEW` without falsely marking students absent.
- **Dynamic 60-Second QR Rotation:** Authoritative server-controlled 60-second token rotation (`QR_ROTATION_INTERVAL_SECONDS = 60`) with millisecond-accurate UTC expiry handling, synced frontend countdown, previous-token invalidation, and automatic credential clearing on session close.
- **Six-Digit Manual Code Fallback:** Rate-limited manual attendance code preserved across QR rotations and invalidated immediately when a session closes.
- **Real-Time Session Statistics:** Faculty Session Details displays database-backed **Total Students**, **Present**, and **Absent** counts (provisional with open-attendance tooltip while `LIVE`, finalized records after closure) and simplified **View Session** navigation.
- **Facial Biometrics & Encryption at Rest:** InsightFace (`buffalo_sc` / ArcFace 512-D embeddings) with mandatory **AES-256-GCM encryption** (`enc:v1:`) bound per student via AAD, plus real-time backend readiness reporting.
- **Privacy-Minimized GPS Geofencing:** Server-authoritative Haversine distance and accuracy checks (`<= 200 m`); persists only distance and accuracy, never raw student latitude/longitude coordinates.
- **Device Fingerprint Binding:** Canonical 8-attribute SHA-256 browser binding (`dev_v1_`), duplicate success-log suppression per attempt while preserving mismatch and retry audit events, and Administrator-only reset with mandatory reason.
- **Deterministic Fraud Engine (`R1`–`R9`) + Isolation Forest:** Server-side evaluation with non-destructive superseded-rule tracking and stateless FastAPI anomaly scoring; contextual location and historical attendance features are persisted without exposing raw GPS.
- **Durable Authentication & Password Management:** BCrypt(10), live `pwdVer` and account-status checks, database-backed JWT revocation table (`revoked_tokens`, storing SHA-256 hashes of `jti` only) surviving backend restarts, mandatory first-login password change, and unified **Change Password** modal with policy validation across all three roles.
- **Resource & Lifecycle Hygiene:** Automatic camera stream and geolocation watcher cleanup on unmount, navigation, and tab hide; TiDB `DATETIME(6)` / `LocalDateTime` UTC compatibility via `TimeUtils.toUtcInstant()`.

## User Roles

| Role | Capabilities |
| :--- | :--- |
| **Administrator** | Full CRUD for departments, faculty, students, and subjects; faculty-to-subject assignments; student enrollments; password and device resets; policy settings (authoritative 60s QR policy display, default geofence radius); live Platform Health readiness (`GET /api/ready`); fraud monitoring; append-only activity logs; and account password management. |
| **Faculty** | Assigned subjects overview, immediate or future-scheduled session creation (`IST`), edit/cancel/close controls, live 60-second QR & manual code broadcast, **Total Students / Present / Absent** monitoring, live participant roster, attendance reports with CSV export (`GET /api/faculty/reports/export`), fraud alert monitoring, and account password management. *(In `production` mode, student/subject CRUD and device resets are managed by Administrators.)* |
| **Student** | First-time enrollment checklist (synchronized with real face and device records), live eligible session discovery, sequential QR/manual code → face → GPS → device verification flow, authoritative result breakdown, attendance history and calendar heatmap, profile view, and account password management. |

## Screenshots

All captures use synthetic demonstration accounts with no personal emails, credentials, raw GPS coordinates, or biometric images.

| Landing Page | Login Page |
| :---: | :---: |
| ![Landing Page](docs/screenshots/landing.png) | ![Login Page](docs/screenshots/login.png) |

| Student Dashboard | Faculty Dashboard |
| :---: | :---: |
| ![Student Dashboard](docs/screenshots/student-dashboard.png) | ![Faculty Dashboard](docs/screenshots/faculty-dashboard.png) |

<details>
<summary>View Admin, Reports, Fraud Monitoring, and Mobile Screenshots</summary>

| Admin Dashboard | Attendance History & Reports |
| :---: | :---: |
| ![Admin Dashboard](docs/screenshots/admin-dashboard.png) | ![Attendance History](docs/screenshots/attendance-history.png) |

| Fraud Monitoring | Mobile Dashboard |
| :---: | :---: |
| ![Fraud Monitoring](docs/screenshots/fraud-monitoring.png) | ![Mobile Dashboard](docs/screenshots/mobile-dashboard.png) |

</details>

## Technology Stack

| Layer | Technologies |
| :--- | :--- |
| **Frontend** | React 19, JavaScript, Vite 6, Tailwind CSS 4, React Router, `jsqr`, `qrcode.react`, `leaflet`, Lucide Icons |
| **Persistent Cloud Backend** | Java 17+, Spring Boot 3.3.5, Spring JDBC, Spring Security, HikariCP (`max=3` TiDB-safe) |
| **Original Microservices** | Java 17+, Spring Boot 3.3.5, Spring Cloud 2023.0.3 (Eureka & API Gateway), JPA / REST |
| **Machine Learning** | Python 3.11+, FastAPI, InsightFace (`buffalo_sc` / ArcFace), ONNX Runtime (CPU), Scikit-learn, Isolation Forest |
| **Database** | TiDB Cloud Starter (MySQL 8.0-compatible, TLS `VERIFY_IDENTITY`), MySQL 8.0, H2 (automated tests) |
| **Security** | JWT (`jjwt`), durable `revoked_tokens` (`jti` SHA-256 hashes), BCrypt(10), RBAC, AES-256-GCM biometric encryption, SHA-256 device binding, `X-Service-Secret` ML auth |
| **Deployment** | Cloudflare Pages (frontend), Railway (`cloud-api`, private `cloud-ml`, preserved `demo-service`), TiDB Cloud |
| **Tooling** | Git, GitHub, Maven, npm, pytest |

## System Architecture

The repository supports **three** cleanly isolated backend options sharing the same React frontend:

1. **Hosted Read-Only Demo (`backend/demo-service`):** Deployed on Railway using restricted read-only credentials scoped to sanitized views over synthetic demo schemas.
2. **Consolidated Persistent Cloud Backend (`backend/cloud-api` + `backend/cloud-ml`):** Lightweight Spring Boot + Spring JDBC API paired with a stateless CPU-only FastAPI ML service authenticated via `X-Service-Secret`. Targets 8 isolated TiDB schemas with least-privilege credentials and strict prefix guardrails (`prod_` in production mode; integration prefix allowed only via explicit opt-in flag).
3. **Original 11-Service Microservices:** Complete Eureka + API Gateway + 8 Spring Boot domain services + Python FastAPI ML service preserved in `backend/` for academic and architectural reference.

```mermaid
flowchart TB
    Browser["User Browser (Desktop / Mobile)"]
    CFP["Cloudflare Pages<br/>React + Vite Frontend"]

    subgraph CloudDemo["Read-Only Demo Service (Preserved on Railway)"]
        DemoSvc["demo-service (Railway)<br/>Spring Boot + Spring JDBC"]
    end

    subgraph CloudProd["Persistent Production Backend (Live on Railway)"]
        CloudAPI["cloud-api (Railway)<br/>Spring Boot + Spring JDBC + Startup Reconciler"]
        CloudML["cloud-ml (Railway Private)<br/>SCRFD + ArcFace + IsolationForest"]
    end

    subgraph FullLocal["Original 11-Service Microservices (Preserved)"]
        GW["api-gateway :8081 / eureka-server :8761"]
        Core["auth · faculty · student · attendance · face · device · location · fraud · ml"]
    end

    TiDB[("TiDB Cloud Starter<br/>TLS VERIFY_IDENTITY<br/>Isolated schema prefixes")]

    Browser --> CFP
    CFP -->|"production mode"| CloudAPI -->|"least-privilege RW"| TiDB
    CloudAPI -->|"Private HTTP + X-Service-Secret"| CloudML
    CFP -.->|"cloud_demo mode"| DemoSvc -->|"read-only views"| TiDB
    CFP -.->|"local microservices"| GW --> Core --> TiDB
```

| Module | Purpose | Status |
| :--- | :--- | :--- |
| `frontend/` | React + Vite SPA (`development`, `public`, `cloud_demo`, `production` build modes) | Deployed (`production` mode) |
| `backend/cloud-api/` | Consolidated persistent API (Auth, Admin CRUD, Faculty, Student, Scheduler, Device, Location, Face, Fraud `R1`–`R9`, CSV export, Health) | Deployed (Railway) |
| `backend/cloud-ml/` | Stateless CPU-only FastAPI inference (`buffalo_sc` + Isolation Forest, private networking + `X-Service-Secret`) | Deployed (Railway Private) |
| `backend/demo-service/` | Read-only demo backend over sanitized synthetic views | Deployed (Railway, preserved) |
| `backend/*-service/` (11) | Original Eureka + Gateway + domain microservices | Preserved |

## Attendance Verification Workflow

```mermaid
flowchart LR
    A["Faculty Schedules or<br/>Launches Session (IST)"] --> B["60s Rotating QR or<br/>6-Digit Manual Code"]
    B --> C["Face Match<br/>(ArcFace >= DB Threshold)"]
    C --> D["GPS Geofence<br/>(Haversine, Dist/Acc Only)"]
    D --> E["Device Binding<br/>(SHA-256 Deduplicated)"]
    E --> F["Fraud Rules<br/>(R1–R9)"]
    F --> G["Isolation Forest<br/>(10-Feature Inference)"]
    G --> H["Server-Authoritative<br/>Decision & Persist"]
    H --> I["Live Stats, History<br/>& Auto-Close Finalization"]
```

### Verification Controls
- **Dynamic QR Rotation:** Generated on session activation with a server-controlled 60-second interval; previous tokens become invalid upon rotation; polling or refreshing never triggers premature rotation.
- **Face Recognition:** Matches live capture against the student's AES-256-GCM-encrypted 512-D ArcFace embedding using the live database-configured `faceRecognitionThreshold` (`0.50`–`0.99`, read on every verification without restart; fallback `0.82` only if unavailable).
- **GPS Geofencing:** Computes Haversine distance against the session reference coordinates server-side with accuracy validation (`<= 200 m`) and retryable `LOCATION_UNCERTAIN` handling. Raw student coordinates are never stored or returned.
- **Device Verification:** Hashes 8 canonical browser attributes (`dev_v1_`) and prevents silent re-enrollment without an audited Administrator reset. Redundant success logs for the same attempt are suppressed while mismatches and legitimate retries remain audited.

## Fraud Detection (`R1`–`R9` + Isolation Forest)

Every attempt is evaluated exclusively on the server; client-supplied verification statuses, scores, or decisions are rejected (`403 CLIENT_VERIFICATION_FORBIDDEN`):

| Rule | Severity | Outcome | Condition |
| :--- | :--- | :--- | :--- |
| `R1_INVALID_QR_CODE` | `CRITICAL` | `REJECTED` | Invalid or expired QR token or manual attendance code |
| `R2_FACE_MISMATCH` | `CRITICAL` | `REJECTED` | Face mismatch, missing face, multiple faces, or invalid frame |
| `R3_UNENROLLED_FACE` | `CRITICAL` | `REJECTED` | Student has not completed face enrollment |
| `R4_LOCATION_OUT_OF_BOUNDS` | `CRITICAL` | `REJECTED` | Location outside allowed radius, invalid, or spoofed |
| `R4_LOCATION_UNCERTAIN_RETRYABLE` | `INFO` | `PENDING` | Low GPS accuracy, stale timestamp, or missing session reference |
| `R5_DEVICE_MISMATCH` | `CRITICAL` | `REJECTED` | Unrecognized or mismatched bound device fingerprint |
| `R6_NEW_DEVICE` | `WARNING` | `SUSPICIOUS` | Submission from a new device without critical failures |
| `R7_INCOMPLETE_PIPELINE` | `INFO` | `PENDING` | One or more required verification signals missing |
| `R8_SERVICE_UNAVAILABLE` | `INFO` | `PENDING` | Required verification service unreachable |
| `R9_ML_ANOMALY_DETECTED` | `WARNING` | `SUSPICIOUS` | Isolation Forest flags `ANOMALOUS`; cannot override `CRITICAL` rejections |

The **Isolation Forest** model receives a fixed 10-feature inference vector (verification statuses, device familiarity, attendance hour/day in `IST`, rule count, and encoded risk level). Additional privacy-safe contextual columns (`location_distance_meters`, `location_accuracy_meters`, session/subject/recent attendance counts, and elapsed minutes since previous attendance and session) are persisted in `ml_attendance_features` for auditing and future analysis. When ML is unavailable, deterministic rules remain authoritative and ML score fields stay `NULL`.

## Authentication & Security

- **Password Policy & Storage:** BCrypt(10) hashing, unified client/server `PasswordPolicy`, mandatory first-login password change, and self-service **Change Password** modal across all roles.
- **Session Invalidation:** Password changes and account deactivations immediately invalidate existing tokens via live database `pwdVer` and `account_status` checks.
- **Durable Logout Revocation:** Explicit logouts persist only the SHA-256 hash of each JWT `jti` into `attendance_auth_db.revoked_tokens` (additive migration [`V3__add_revoked_tokens.sql`](backend/cloud-api/src/main/resources/db/migration/V3__add_revoked_tokens.sql)), ensuring revoked tokens stay rejected (`401`) across backend restarts while leaving other sessions valid.
- **Service-to-Service Protection:** `cloud-ml` endpoints require `X-Service-Secret`; reverse proxy blocks external access to internal ML routes (`403`).
- **Biometric & Data Minimization:** Encrypted embeddings at rest (`enc:v1:` AES-256-GCM with per-student AAD), unique constraints preventing duplicate `(session_id, student_user_id)` attendance rows, and append-only audit logs.

## Database Architecture

TiDB Cloud Starter (MySQL 8.0-compatible, TLS `VERIFY_IDENTITY`) organizes data across 8 isolated schemas (20 base tables + additive `revoked_tokens` migration):

- `attendance_auth_db` — `users`, **`revoked_tokens`** (V3 additive migration)
- `attendance_faculty_db` — `departments`, `faculty`, `subjects`, `student_subject_assignments`, `system_settings`, `admin_activities`
- `attendance_student_db` — `students`, `face_enrollments`, `device_enrollments`
- `attendance_db` — `attendance_sessions`, `attendance_records` (`UNIQUE(session_id, student_user_id)`), `attendance_verification_attempts`, `attendance_corrections`
- `attendance_device_db` — `device_enrollments`, `device_verification_attempts`
- `attendance_location_db` — `location_verification_attempts` (distance & accuracy only; raw student coordinates `NULL`)
- `attendance_fraud_db` — `fraud_assessments` (`ml_anomaly_score`, `ml_anomaly_label`), `triggered_rules` (non-destructive `SUPERSEDED` tracking)
- `attendance_ml_db` — `ml_attendance_features`

All UTC database timestamps read through JDBC are normalized via `TimeUtils.toUtcInstant()` to handle both `java.sql.Timestamp` and MySQL Connector/J `java.time.LocalDateTime` values consistently for `DATETIME(6)` columns.

## Project Structure

```text
Smart-Attendance-Fraud-Detection/
├── frontend/                              # React 19 + Vite 6 + Tailwind CSS 4 SPA
│   ├── .env.example                       # Sanitized frontend env template
│   ├── .env.production.example
│   └── src/
│       ├── components/                    # Common (SessionQRCode, ChangePasswordModal, StatusBadge), layout, student
│       ├── context/                       # Auth, Toast, Verification contexts
│       ├── hooks/                         # High-accuracy geolocation & helpers
│       ├── pages/                         # admin/, faculty/, student/, auth/, landing
│       ├── routes/                        # Role-guarded routes
│       ├── services/                      # API client & role service layers
│       └── utils/                         # backendMode, mediaCleanup, passwordValidation, queryCache
├── backend/
│   ├── cloud-api/                         # Consolidated persistent Spring Boot API
│   │   ├── Dockerfile
│   │   ├── .env.example
│   │   └── src/
│   │       ├── main/java/com/smartattendance/cloud/
│   │       │   ├── admin/ · auth/ · common/ · config/ · device/ · exception/
│   │       │   ├── face/ · faculty/ · fraud/ · health/ · location/ · security/ · student/
│   │       └── main/resources/db/migration/V3__add_revoked_tokens.sql
│   ├── cloud-ml/                          # Stateless FastAPI ML inference service
│   │   ├── Dockerfile
│   │   ├── .env.example
│   │   ├── app/                           # main, config, security, services/ (face_engine, anomaly_engine)
│   │   └── tests/                         # pytest suite
│   ├── demo-service/                      # Hosted read-only demo backend (Railway)
│   ├── api-gateway/ · eureka-server/      # Original microservices infrastructure
│   └── *-service/ (9 services)            # Original auth, faculty, student, attendance, face, device, location, fraud, ml
├── docs/                                  # Architecture, API, Security, Setup, Testing & screenshots
├── scripts/                               # Repository utility scripts
├── DEPLOYMENT_HYBRID.md                   # Cloudflare Pages & hybrid testing notes
└── LICENSE                                # MIT License
```

## Local Installation & Configuration

**Prerequisites:** Java 17+, Maven 3.9+, Node.js 22+ (npm), Python 3.11+, and TiDB Cloud / MySQL 8.0.

```bash
# 1. Clone repository
git clone https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection.git
cd Smart-Attendance-Fraud-Detection

# 2. Frontend setup & build
cd frontend
npm ci
npm run build
cd ..

# 3. Persistent backend tests & package
cd backend/cloud-api
mvn test package
cd ../..

# 4. Read-only demo backend tests
cd backend/demo-service
mvn test
cd ../..

# 5. Stateless ML service tests (inside your Python virtualenv)
cd backend/cloud-ml
pytest
```

### Environment Variable Templates (Placeholders Only)

Copy the appropriate `.env.example` locally and supply secrets at runtime — never commit real `.env` files:

- `frontend/.env.example` — `VITE_BACKEND_MODE` (`public` / `cloud_demo` / `production`), `VITE_DEMO_MODE`, `VITE_API_BASE_URL`
- `backend/cloud-api/.env.example` — `DB_HOST`, `DB_PORT`, `DB_USERNAME`, `DB_PASSWORD`, `DB_SCHEMA_PREFIX`, `DB_SSL_MODE=VERIFY_IDENTITY`, `JWT_SECRET` (≥ 32 bytes), `BIOMETRIC_ENCRYPTION_KEY` (32-byte Base64 AES-256-GCM key), `ML_ENABLED`, `ML_SERVICE_URL`, `INTERNAL_SERVICE_SECRET`
- `backend/cloud-ml/.env.example` — `INTERNAL_SERVICE_SECRET`, `INSIGHTFACE_HOME`, `IF_MODEL_PATH`, `OMP_NUM_THREADS=1`
- `backend/demo-service/.env.example` — read-only demonstration connection settings

### Database Migration Status

[`V3__add_revoked_tokens.sql`](backend/cloud-api/src/main/resources/db/migration/V3__add_revoked_tokens.sql) is applied to the production `attendance_auth_db` schema (`SELECT, INSERT, DELETE` grants). New deployments must apply this migration to their target auth schema before launch.

## Testing & Verified Results

| Suite / Check | Result | Scope |
| :--- | :--- | :--- |
| `backend/cloud-api` (`mvn test`) | **69 / 69 passed** | Auth, RBAC, Admin CRUD, Faculty scheduling & auto-close, Student flow, Device/GPS, AES-256-GCM, Fraud `R1`–`R9`, TiDB `LocalDateTime` cutoff, 60s QR rotation, sleep/cold-start reconciliation, Railway private networking, dynamic face threshold calibration |
| `backend/demo-service` (`mvn clean test package`) | **18 / 18 passed** | Schema isolation, read-only enforcement, JWT handling, DB unavailability fallback |
| `backend/cloud-ml` (`pytest`) | **9 / 9 passed** | Internal secret auth, payload validation, model readiness & real `buffalo_sc` inference regression tests (3 deprecation warnings) |
| Frontend Vite builds | **4 / 4 modes passed** | `development`, `production`, `public`, `cloud_demo` |
| Durable JWT logout (live TiDB + restart) | **PASS** | Two distinct sessions created; session 1 logged out (`401`), `jti` SHA-256 hash persisted in `revoked_tokens`, `cloud-api` restarted, session 1 stayed `401`, session 2 stayed `200`, no in-memory fallback warnings |
| Physical Android end-to-end check-in | **Verified in testing env** | Real QR scan → face match → GPS geofence → device binding → `R1`–`R9` + Isolation Forest → `PRESENT` / `SAFE`, plus automatic scheduled closure clearing QR and manual code |

## Known Limitations

- **No liveness / anti-spoofing model** (`livenessSupported=false`); InsightFace `buffalo_sc` model weights are licensed for non-commercial research use only.
- **Sleep-compatible scheduling (`CLOUD_SCHEDULER_ENABLED=false`):** In Railway production with Serverless app sleeping enabled, periodic background polling is disabled; `SessionStartupReconciler` and request-time guards reconcile `SCHEDULED` → `LIVE` → `CLOSED` / `MISSED_REVIEW` on wake or API activity rather than continuously while asleep.
- **Face recognition threshold calibration:** Institutional accuracy/FAR/FRR guarantees cannot be claimed from limited synthetic and single-device captures; the active DB-backed threshold should be reviewed before broad rollout.
- **Synthetic Isolation Forest training data:** Model weights are trained on synthetic feature distributions; no institutional accuracy, precision, or recall claims are made.
- **Unsupported preference rows:** Admin settings for session timeout, email notifications, and proxy appeal workflows are not yet implemented; only default geofence radius, face recognition threshold, and authoritative 60-second QR validity are active.

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — system topology, dual environments, service matrix, and schema ownership
- [docs/SETUP.md](docs/SETUP.md) — environment configuration, local setup, and demo provisioning
- [docs/API_OVERVIEW.md](docs/API_OVERVIEW.md) — API routes, role guards, and restricted endpoints
- [docs/SECURITY.md](docs/SECURITY.md) — JWT, RBAC, internal service auth, and anti-spoofing controls
- [docs/TESTING.md](docs/TESTING.md) — automated and live verification record
- [docs/INTERVIEW_DEMO.md](docs/INTERVIEW_DEMO.md) — walkthrough guide for live demonstrations
- [DEPLOYMENT_HYBRID.md](DEPLOYMENT_HYBRID.md) — Cloudflare Pages and hybrid testing guide

## Author and Contributors

- **Author:** Yadesh M — [github.com/yadesh-coder](https://github.com/yadesh-coder)
- **Contributor:** [@Visothan](https://github.com/Visothan)
- **License:** [MIT License](LICENSE)
