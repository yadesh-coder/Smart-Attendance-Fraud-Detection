# Smart Attendance & Fraud Detection System

A full-stack academic attendance platform designed to prevent and detect proxy attendance through multi-factor verification, deterministic fraud rules, and machine learning anomaly scoring across Student, Faculty, and Administrator workspaces.

[![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)](#technology-stack)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?logo=springboot&logoColor=white)](#technology-stack)
[![React](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)](#technology-stack)
[![Python](https://img.shields.io/badge/Python-3.11%2B-3776AB?logo=python&logoColor=white)](#technology-stack)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.110%2B-009688?logo=fastapi&logoColor=white)](#technology-stack)
[![TiDB](https://img.shields.io/badge/TiDB%20Cloud-MySQL%208.0-E30C34)](#deployment-status)

## Live Demo (Read-Only)

| Resource | Details |
| :--- | :--- |
| **Live Website** | [smart-attendance-fraud-detection.pages.dev](https://smart-attendance-fraud-detection.pages.dev/) |
| **Login** | [smart-attendance-fraud-detection.pages.dev/login](https://smart-attendance-fraud-detection.pages.dev/login) |
| **Backend Health** | [demo-service /api/health](https://demo-service-production-3c8fa94a.up.railway.app/api/health) · [Readiness (/api/ready)](https://demo-service-production-3c8fa94a.up.railway.app/api/ready) |

The currently hosted deployment runs the **read-only cloud demonstration** (`backend/demo-service`) over synthetic `demo_*` TiDB views. Write operations, camera/biometric capture, and live GPS verification are intentionally restricted in the hosted demo for security purposes. No passwords, emails, database credentials, or JWT secrets are published in this repository.

> **Persistent Backend Status:** The full persistent backend (`backend/cloud-api/` + `backend/cloud-ml/` + `frontend/` `production` mode) is **implemented and verified locally against isolated TiDB Cloud schemas** — it is **not yet deployed** to public cloud hosting.

## Project Overview

Conventional sign-in sheets and static QR attendance forms are easy to bypass via shared links, off-campus check-ins, client-side spoofing, and device sharing. They also leave faculty with binary logs that offer no evidence when suspicious submissions occur.

This platform addresses proxy attendance by chaining independent, server-verified checks for every submission: expiring QR/manual codes, ArcFace facial matching, Haversine GPS geofencing, and bound browser device fingerprints. Every attempt is evaluated by a deterministic rule engine (`R1`–`R9`) and an optional Isolation Forest model before an attendance decision is recorded.

## Key Features

- Dynamic QR code attendance with hashed, expiring session tokens and live session countdowns
- Six-digit manual attendance code fallback with rate limiting
- Facial enrollment & matching using InsightFace (`buffalo_sc` / ArcFace 512-D embeddings)
- Mandatory **AES-256-GCM encryption** at rest for stored biometric templates (`enc:v1:`)
- GPS geofencing with accuracy bounds (`<= 200 m`), freshness checks, and retryable uncertain status
- Per-student device fingerprint hashing (`dev_v1_`) with Administrator-only reset and audit reason
- Rule-based fraud detection (`R1`–`R9`) with non-destructive superseded-rule tracking
- Isolation Forest anomaly detection via stateless FastAPI ML service (`cloud-ml` / `ml-service`)
- JWT authentication with live database `pwdVer` and account-status checks, BCrypt(10), and fail-closed secrets
- Mandatory first-login password change enforcement across all roles
- Full Administrator CRUD (departments, faculty, students, subjects, faculty assignments, enrollments, password resets, device resets, settings, and append-only audit logs)
- Faculty attendance session management, automatic `ABSENT` marking on closure/expiry, live participant tracking, reports, and **CSV export** (`GET /api/faculty/reports/export`)
- Student attendance history, calendar heatmap, enrollment checklist, and authoritative result breakdown
- Responsive dark-mode UI tested across desktop, tablet, and mobile viewports

## User Roles

| Role | Capabilities |
| :--- | :--- |
| **Student** | First-time enrollment (face + device), live session discovery, QR/manual code check-in, multi-factor verification result view, attendance history and calendar, and profile management. |
| **Faculty** | Assigned subject view, live session creation and QR/code broadcast, real-time participant monitoring, session closure with auto-absent marking, attendance reports with CSV export, and fraud alert monitoring. *(In `production` mode, student/subject CRUD and device resets are restricted to Administrators.)* |
| **Administrator** | Full CRUD for departments, faculty, students, and subjects; faculty-to-subject assignments; student enrollments; password and device resets; policy settings; live **Platform Health** readiness (`GET /api/ready`); fraud monitoring; and append-only activity logs. |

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
| **Frontend** | React.js (`19`), JavaScript, Vite (`6`), Tailwind CSS (`4`), React Router, `jsqr`, `qrcode.react`, `leaflet` |
| **Persistent Cloud Backend** | Java (`17+`), Spring Boot (`3.3.5`), Spring JDBC, Spring Security, HikariCP (`max=3` TiDB-safe) |
| **Original Microservices** | Java (`17+`), Spring Boot (`3.3.5`), Spring Cloud (`2023.0.3`, Eureka & Gateway), JPA / REST APIs |
| **Machine Learning** | Python (`3.11+`), FastAPI, InsightFace (`buffalo_sc`), ArcFace, ONNX Runtime (CPU), Scikit-learn, Isolation Forest |
| **Database** | TiDB Cloud Starter (MySQL 8.0-compatible, TLS `VERIFY_IDENTITY`), MySQL 8.0, H2 (unit tests) |
| **Security** | JWT (`jjwt`), BCrypt(10), RBAC, AES-256-GCM biometric encryption, salted SHA-256 device hashing, `X-Service-Secret` ML auth |
| **Deployment** | Cloudflare Pages (frontend), Railway (read-only `demo-service`), Dockerfiles ready for `cloud-api` & `cloud-ml` |
| **Tooling** | Git, GitHub, Maven, npm, pytest |

## System Architecture

The repository supports **three** cleanly isolated backend options sharing the same React frontend:

1. **Hosted Read-Only Cloud Demo (`backend/demo-service`):** Deployed on Railway using restricted `demo_ro_user` credentials scoped strictly to sanitized `v_ro_*` views over synthetic `demo_*` TiDB schemas.
2. **Consolidated Persistent Cloud Backend (`backend/cloud-api/` + `backend/cloud-ml/`):** Lightweight Spring Boot + Spring JDBC API paired with a stateless CPU-only FastAPI inference service (`X-Service-Secret` authenticated). Targets 8 isolated TiDB schemas (`20` tables, least-privilege `app_rw_user`, append-only audit & correction tables). Strict startup guardrails require `DB_SCHEMA_PREFIX=prod_` in production mode (or `p5i_` only when `--cloud.schema.integration-mode=true`).
3. **Complete Original Microservices (11 Services):** Preserved in `backend/` (Eureka, API Gateway, 8 Spring Boot domain services, and Python FastAPI ML service) for local demonstration and academic reference.

```mermaid
flowchart TB
    Browser["User Browser (Desktop / Mobile)"]
    CFP["Cloudflare Pages<br/>React + Vite Frontend"]

    subgraph CloudDemo["Hosted Read-Only Demo (Currently Deployed)"]
        DemoSvc["demo-service (Railway)<br/>Spring Boot + Spring JDBC"]
    end

    subgraph CloudProd["Persistent Cloud Architecture (Implemented, Local-Verified)"]
        CloudAPI["cloud-api<br/>Spring Boot + Spring JDBC"]
        CloudML["cloud-ml (FastAPI)<br/>SCRFD + ArcFace + IsolationForest"]
    end

    subgraph FullLocal["Original 11-Service Microservices (Preserved)"]
        GW["api-gateway :8081 / eureka-server :8761"]
        Core["auth · faculty · student · attendance · face · device · location · fraud · ml"]
    end

    TiDB[("TiDB Cloud Starter<br/>TLS VERIFY_IDENTITY<br/>Isolated schema prefixes")]

    Browser --> CFP
    CFP -->|"cloud_demo mode"| DemoSvc -->|"demo_ro_user (views)"| TiDB
    CFP -.->|"production mode"| CloudAPI -->|"app_rw_user (20 tables)"| TiDB
    CloudAPI -->|"X-Service-Secret"| CloudML
    CFP -.->|"local microservices"| GW --> Core --> TiDB
```

| Module | Role | Status |
| :--- | :--- | :--- |
| `frontend/` | React + Vite SPA (`standard`, `public`, `cloud_demo`, `production` build modes) | Deployed (`cloud_demo` mode) |
| `backend/demo-service/` | Read-only recruiter demo API over synthetic `demo_*` views | Deployed (Railway) |
| `backend/cloud-api/` | Persistent consolidated backend (Auth, Admin CRUD, Faculty, Student, Device, Location, Face, Fraud R1–R9, CSV export, Platform Health) | Implemented & verified locally (not deployed) |
| `backend/cloud-ml/` | Stateless CPU-only FastAPI inference (`buffalo_sc` + Isolation Forest, authenticated via `X-Service-Secret`) | Implemented & verified locally (not deployed) |
| `backend/*-service/` (11) | Original Eureka + Gateway + domain microservices architecture | Preserved |

## Attendance Verification Workflow

```mermaid
flowchart LR
    A["Faculty Creates &<br/>Starts Session"] --> B["QR / 6-Digit<br/>Manual Code"]
    B --> C["Face Match<br/>(ArcFace >= 0.82)"]
    C --> D["GPS Geofence<br/>(Haversine)"]
    D --> E["Device Binding<br/>(SHA-256)"]
    E --> F["Fraud Rules<br/>(R1–R9)"]
    F --> G["Isolation Forest<br/>(when ML ready)"]
    G --> H["Server-Authoritative<br/>Decision"]
    H --> I["Persistent History<br/>& CSV Reports"]
```

## Fraud Detection (`R1`–`R9` + Isolation Forest)

Every attendance attempt is evaluated server-side — client-supplied verification statuses, scores, or decisions are rejected (`403 CLIENT_VERIFICATION_FORBIDDEN`):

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

The **Isolation Forest** model (`backend/ml-service/train_model.py`) scores a 10-feature vector covering verification statuses, device familiarity, attendance timing, rule count, and deterministic risk level. Because it is trained on synthetic data rather than real institutional incident logs, no production accuracy, precision, or recall claims are made. When ML is unavailable, deterministic rules remain authoritative and ML score fields stay `NULL`.

## Deployment Status

| Component | Platform | Mode / Database | Status |
| :--- | :--- | :--- | :--- |
| Frontend | Cloudflare Pages | `cloud_demo` | **Live (Read-Only Demo)** |
| Read-only Backend | Railway | `demo-service` / `demo_*` views | **Live (Read-Only Demo)** |
| Persistent Backend | Docker-ready (`backend/cloud-api/`) | `prod_attendance_*` (20 tables) | **Implemented & Local-Verified (Not Deployed)** |
| ML Inference Service | Docker-ready (`backend/cloud-ml/`) | Stateless CPU-only | **Implemented & Local-Verified (Not Deployed)** |
| Original Microservices | Local | 11 services | **Preserved** |

## Environment Variables & Database Setup

Sanitized templates (placeholders only — never commit real `.env` files):

- `frontend/.env.example` — `VITE_BACKEND_MODE` (`public` / `cloud_demo` / `production`), `VITE_DEMO_MODE`, `VITE_API_BASE_URL`
- `backend/cloud-api/.env.example` — `DB_HOST`, `DB_PORT`, `DB_USERNAME`, `DB_PASSWORD`, `DB_SCHEMA_PREFIX=prod_`, `DB_SSL_MODE=VERIFY_IDENTITY`, `JWT_SECRET` (>= 32 bytes), `BIOMETRIC_ENCRYPTION_KEY` (32-byte Base64 AES-256-GCM key), `ML_ENABLED`, `ML_SERVICE_URL`, `INTERNAL_SERVICE_SECRET`
- `backend/cloud-ml/.env.example` — `INTERNAL_SERVICE_SECRET`, `INSIGHTFACE_HOME`, `IF_MODEL_PATH`, `OMP_NUM_THREADS=1`
- `backend/demo-service/.env.example` — read-only demo variables

See [docs/SETUP.md](docs/SETUP.md), [backend/cloud-api/README.md](backend/cloud-api/README.md), and [backend/cloud-ml/README.md](backend/cloud-ml/README.md) for full instructions.

## Installation and Testing

**Prerequisites:** Java 17+, Maven 3.9+, Node.js 22+ (npm), Python 3.11+, and TiDB Cloud / MySQL 8.0.

```bash
# Clone the repository
git clone https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection.git
cd Smart-Attendance-Fraud-Detection

# Frontend install & production build modes
cd frontend
npm ci
npm run build
cd ..

# Persistent cloud-api tests & package
cd backend/cloud-api
mvn test package
cd ../..

# Stateless cloud-ml tests
cd backend/cloud-ml
pytest
cd ../..

# Read-only demo-service tests
cd backend/demo-service
mvn test
```

## Known Limitations & Pending Verification

- **No liveness / anti-spoofing model** (`livenessSupported=false`); InsightFace `buffalo_sc` model weights are non-commercial research-only.
- **In-memory explicit logout revocation:** Password changes and account deactivations revoke tokens across restarts via live `pwdVer` / `account_status` checks, whereas explicit logout JWT revocation (`TokenRevocationStore`) is currently in-memory and resets on backend restart (durable `users.token_version` migration planned).
- **Physical end-to-end attendance cycle pending:** Real physical Android face enrollment (AES-256-GCM `enc:v1:`) and device enrollment (`dev_v1_`) have been verified against isolated TiDB `p5i_` schemas; completing a live QR/manual submission → face match → physical GPS → `R1`–`R9` → Isolation Forest → `PRESENT` record in the cloud staging environment remains pending.
- **Synthetic ML training data:** Isolation Forest is trained on synthetic features; no institutional accuracy claims are made.
- **Linux container RSS / deployment unverified locally** (all measured RSS values are from Windows).

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — system topology, dual environments, service matrix, schema ownership
- [docs/SETUP.md](docs/SETUP.md) — environment placeholders, local setup, and demo provisioning
- [docs/API_OVERVIEW.md](docs/API_OVERVIEW.md) — API routes, role guards, and restricted endpoints
- [docs/SECURITY.md](docs/SECURITY.md) — JWT, RBAC, internal service auth, and anti-spoofing controls
- [docs/TESTING.md](docs/TESTING.md) — automated and live verification record
- [docs/INTERVIEW_DEMO.md](docs/INTERVIEW_DEMO.md) — structured walkthrough for live demonstrations
- [DEPLOYMENT_HYBRID.md](DEPLOYMENT_HYBRID.md) — hybrid deployment and Cloudflare Pages guide

## Author and Contributors

- **Author:** Yadesh M — [github.com/yadesh-coder](https://github.com/yadesh-coder)
- **Contributor:** [@Visothan](https://github.com/Visothan)
- **License:** [MIT License](LICENSE)
