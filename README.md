# Smart Attendance & Fraud Detection System

A full-stack academic attendance platform designed to prevent and detect proxy attendance through multi-factor verification, deterministic fraud rules, and machine learning anomaly scoring across Student, Faculty, and Administrator workspaces.

[![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)](#technology-stack)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-6DB33F?logo=springboot&logoColor=white)](#technology-stack)
[![React](https://img.shields.io/badge/React-19-61DAFB?logo=react&logoColor=black)](#technology-stack)
[![Python](https://img.shields.io/badge/Python-3.11%2B-3776AB?logo=python&logoColor=white)](#technology-stack)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.110%2B-009688?logo=fastapi&logoColor=white)](#technology-stack)
[![TiDB](https://img.shields.io/badge/TiDB%20Cloud-MySQL%208.0-E30C34)](#cloud-deployment)

## Live Demo

| Resource | Details |
| :--- | :--- |
| **Live Website** | [smart-attendance-fraud-detection.pages.dev](https://smart-attendance-fraud-detection.pages.dev/) |
| **Login** | [smart-attendance-fraud-detection.pages.dev/login](https://smart-attendance-fraud-detection.pages.dev/login) |
| **Backend Health** | [demo-service /api/health](https://demo-service-production-3c8fa94a.up.railway.app/api/health) · [Readiness (/api/ready)](https://demo-service-production-3c8fa94a.up.railway.app/api/ready) |
| **GitHub Repository** | [yadesh-coder/Smart-Attendance-Fraud-Detection](https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection) |
| **Demo Administrator** | **Name:** Mei · **Email:** `mei@college.edu` · **Password:** Available upon request · **Role:** Administrator · **Access:** Read-only |

Recruiters can explore the hosted demo across:

- Administrator dashboard
- Student and faculty management overview
- Subject and department information
- Attendance analytics
- Fraud detection and monitoring
- System settings overview
- Synthetic demonstration data

Write operations are restricted in the hosted demonstration for security purposes. No passwords, database credentials, or JWT secrets are published in this repository.

## Project Overview

Conventional sign-in sheets and static QR attendance forms are easy to bypass via shared links, off-campus check-ins, client-side spoofing, and device sharing. They also leave faculty with binary logs that offer no evidence when suspicious submissions occur.

This platform addresses proxy attendance by chaining independent, server-verified checks for every submission: expiring QR/manual codes, ArcFace facial matching, Haversine GPS geofencing, and bound browser device fingerprints. Every attempt is evaluated by a rule engine and an optional Isolation Forest model before an attendance decision is recorded.

## Key Features

- Dynamic QR code attendance with hashed, expiring session tokens
- Six-digit manual attendance code fallback
- Facial recognition using InsightFace (`buffalo_sc` / ArcFace 512-D embeddings)
- GPS geofencing with accuracy bounds and freshness checks
- Per-student device fingerprint verification and reset controls
- Rule-based fraud detection (`R1`–`R9`)
- Isolation Forest anomaly detection via FastAPI ML service
- JWT authentication with fail-closed secret validation
- Role-based access control (Student, Faculty, Administrator)
- Attendance analytics, session reports, and calendar history
- Responsive dark-mode user interface for desktop and mobile

## User Roles

| Role | Responsibilities |
| :--- | :--- |
| **Student** | Attendance tracking, live session check-in, attendance history and calendar heatmap, face enrollment, device verification, and profile management. |
| **Faculty** | Subject management, attendance session creation and monitoring, student roster and device reset handling, fraud alerts, and session reports. |
| **Administrator** | Faculty, student, department, and subject management, cross-department fraud monitoring, administrative activity logs, and system settings. |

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
| **Backend** | Java (`17`), Spring Boot (`3.3.5`), Spring Cloud (`2023.0.3`, Eureka & Gateway), Spring JDBC / JPA, REST APIs |
| **Machine Learning** | Python (`3.11+`), FastAPI, InsightFace (`buffalo_sc`), ArcFace, ONNX Runtime, Scikit-learn, Isolation Forest |
| **Database** | TiDB Cloud (MySQL 8.0-compatible, TLS `VERIFY_IDENTITY`), MySQL, H2 (unit tests) |
| **Security** | Spring Security, JWT (`jjwt`), BCrypt, RBAC, salted SHA-256 device hashing |
| **Deployment** | Cloudflare Pages, Railway, Docker |
| **Development Tools** | Git, GitHub, Maven, npm |

## System Architecture

The repository supports two clearly separated backend architectures sharing the same React frontend and TiDB Cloud database:

- **Complete Local Architecture:** All 11 original microservices (Eureka, API Gateway, 8 domain services, and Python FastAPI ML service) execute the full verification pipeline on demand.
- **Hosted Read-Only Cloud Architecture:** An independent lightweight Spring Boot + Spring JDBC module (`backend/demo-service`) runs on Railway without Eureka, Hibernate, or Python ML dependencies, reading exclusively from sanitized views over synthetic `demo_*` TiDB schemas.

```mermaid
flowchart TB
    Browser["User Browser (Desktop / Mobile)"]
    CFP["Cloudflare Pages<br/>React + Vite Frontend"]

    subgraph CloudDemo["Hosted Read-Only Cloud Path"]
        DemoSvc["demo-service (Railway)<br/>Spring Boot + Spring JDBC"]
    end

    subgraph FullLocal["Complete Local Microservices Architecture (11 Services)"]
        GW["api-gateway :8081"]
        EU["eureka-server :8761"]
        Auth["auth-service :8082"]
        Fac["faculty-service :8083"]
        Stu["student-service :8084"]
        Att["attendance-service :8085"]
        Face["face-service :8086"]
        Dev["device-service :8087"]
        Loc["location-service :8088"]
        Fraud["fraud-service :8089"]
        ML["ml-service :8090 (FastAPI)"]
    end

    TiDB[("TiDB Cloud Starter<br/>TLS VERIFY_IDENTITY")]

    Browser --> CFP
    CFP -->|"cloud_demo mode"| DemoSvc -->|"demo_ro_user (views only)"| TiDB
    CFP -.->|"local / live demo"| GW
    GW --> Auth & Fac & Stu & Att & Face & Dev & Loc & Fraud & ML
    Auth & GW & Fac & Stu & Att & Face & Dev & Loc & Fraud & ML -.-> EU
    Auth & Fac & Stu & Att & Dev & Loc & Fraud & ML --> TiDB
```

| Service | Port | Responsibility |
| :--- | :--- | :--- |
| `eureka-server` | `8761` | Service registry and discovery |
| `api-gateway` | `8081` | Explicit route gateway and CORS policy |
| `auth-service` | `8082` | Login/logout, BCrypt hashing, JWT issuance, first-login password policy |
| `faculty-service` | `8083` | Faculty/Admin management, subjects, departments, settings, audit logs |
| `student-service` | `8084` | Student profiles, eligibility lookup, enrollment state storage |
| `attendance-service` | `8085` | Live sessions, QR/code checks, signal aggregation, auto-absent expiry |
| `face-service` | `8086` | Frame validation, ArcFace embedding orchestration, cosine similarity (`>= 0.82`) |
| `device-service` | `8087` | Salted SHA-256 device hashing, conflict checks, faculty reset enforcement |
| `location-service` | `8088` | Coordinate bounds, accuracy (`<= 200 m`), freshness, Haversine geofencing |
| `fraud-service` | `8089` | Deterministic rules `R1`–`R9`, ML score persistence, fraud assessments |
| `ml-service` | `8090` | InsightFace `buffalo_sc` embeddings and Isolation Forest anomaly scoring |
| `demo-service` *(separate)* | `PORT` | Standalone read-only Spring JDBC backend hosted on Railway for synthetic demo exploration |

## Attendance Verification Workflow

```mermaid
flowchart LR
    A["Session Creation"] --> B["QR / Manual Code"]
    B --> C["Face Verification"]
    C --> D["GPS Verification"]
    D --> E["Device Verification"]
    E --> F["Fraud Evaluation"]
    F --> G["ML Anomaly Detection<br/>(when available)"]
    G --> H["Attendance Decision"]
    H --> I["Attendance History"]
```

## Fraud Detection

Every attendance attempt is evaluated by `FraudRuleEngine` and `FraudAssessmentService` in `backend/fraud-service`:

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

The **Isolation Forest** model (`backend/ml-service/train_model.py`) scores a 10-feature vector covering verification statuses, device familiarity, attendance timing, rule count, and deterministic risk level. Because it is trained on synthetic data rather than real institutional incident logs, no production accuracy, precision, or recall claims are made. When `ml-service` is unavailable, deterministic rules remain authoritative and ML score fields stay `NULL`.

## Cloud Deployment

| Component | Platform | Status |
| :--- | :--- | :--- |
| Frontend | Cloudflare Pages | Hosted |
| Backend | Railway | Read-only `demo-service` |
| Database | TiDB Cloud | Isolated `demo_*` schemas |
| Full Microservices | Local | On-demand demonstration |

- The cloud demo operates independently of the developer laptop.
- Student, Faculty, and Administrator dashboards display synthetic demonstration data only.
- The hosted `demo-service` connects using a restricted read-only TiDB account scoped to sanitized `v_ro_*` views; mutation and physical verification endpoints fail closed (`403` / `503`) on both UI and server.
- Write operations, biometric registration, camera/QR capture, GPS verification, and live ML inference require running the complete 11-service system.
- Hosting availability and sleep behavior depend on provider plan limits; permanent free hosting and guaranteed uptime are not claimed.

## Installation and Setup

**Prerequisites:** Java 17+, Maven 3.9+, Node.js 22+ (npm), Python 3.11+, and MySQL 8.0+ or TiDB Cloud.

```bash
# Clone the repository
git clone https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection.git
cd Smart-Attendance-Fraud-Detection

# Install and build the frontend
cd frontend
npm ci
npm run build
cd ..

# Run cloud demo backend tests
cd backend/demo-service
mvn test
cd ../..

# Run Python ML tests
cd backend/ml-service
pytest
```

Detailed environment variable placeholders, TiDB TLS configuration, and full 11-service startup instructions are documented in [docs/SETUP.md](docs/SETUP.md). Never commit real credentials or `.env` files.

## Testing

The following results reflect previously verified repository test runs (not rerun for this documentation update):

- **Original Java microservices tests:** `160` passed (H2 test profile)
- **Python ML tests:** `39` passed (`pytest`)
- **Cloud demo backend (`demo-service`) tests:** `18` passed (`mvn test`, including schema isolation, DB-unavailable, JWT, and metadata regression tests)
- **Frontend production builds:** `standard`, `public`, and `cloud_demo` builds passed (`vite build`)

Details and verification limitations are recorded in [docs/TESTING.md](docs/TESTING.md).

## Documentation

- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — system topology, dual environments, service matrix, schema ownership
- [docs/SETUP.md](docs/SETUP.md) — environment placeholders, local setup, and demo provisioning
- [docs/API_OVERVIEW.md](docs/API_OVERVIEW.md) — API routes, role guards, and restricted endpoints
- [docs/SECURITY.md](docs/SECURITY.md) — JWT, RBAC, internal service auth, and anti-spoofing controls
- [docs/TESTING.md](docs/TESTING.md) — automated and live verification record
- [docs/INTERVIEW_DEMO.md](docs/INTERVIEW_DEMO.md) — structured walkthrough for live demonstrations
- [DEPLOYMENT_HYBRID.md](DEPLOYMENT_HYBRID.md) — hybrid deployment and Cloudflare Pages guide

## Future Improvements

- Facial liveness detection to defend against photo and screen replay attacks
- Polygon-based classroom geofencing and improved indoor accuracy handling
- Expanded real-world ML training data with offline evaluation pipelines
- Full cloud scaling and container orchestration for all 11 microservices
- Enhanced observability with unified `/actuator/health` probes and centralized metrics

## Author and Contributors

- **Author:** Yadesh M — [github.com/yadesh-coder](https://github.com/yadesh-coder)
- **Contributor:** [@Visothan](https://github.com/Visothan)
- **License:** [MIT License](LICENSE)
