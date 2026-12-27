# System Architecture

This document describes the runtime architecture, inter-service communication patterns, database ownership, and hybrid deployment topology of the **Smart Attendance Fraud Detection System**.

---

## 1. High-Level Topology

```mermaid
flowchart TB
    PublicUser["Recruiter / Reviewer Browser"]
    DemoUser["Interview / Testing Browser<br/>(Desktop or Mobile HTTPS)"]

    CFPages["Cloudflare Pages Free<br/>React 19 + Vite Static Frontend<br/>(Public Preview — No Backend)"]
    CFTunnel["Cloudflare Quick Tunnel<br/>(Ephemeral HTTPS — Scheduled Demos)"]

    subgraph LocalHost["Local Host Machine (Loopback 127.0.0.1 Only)"]
        Proxy["Protected Reverse Proxy<br/>scripts/demo-proxy.mjs :4173<br/>(Passcode Gate · Biometrics Blocked Default)"]
        Gateway["API Gateway :8081<br/>Spring Cloud Gateway"]
        Eureka["Eureka Server :8761"]

        Auth["auth-service :8082"]
        Faculty["faculty-service :8083"]
        Student["student-service :8084"]
        Attendance["attendance-service :8085"]
        Face["face-service :8086"]
        Device["device-service :8087"]
        Location["location-service :8088"]
        Fraud["fraud-service :8089"]
        ML["ml-service :8090<br/>FastAPI · ArcFace + IsolationForest"]
    end

    TiDB[("TiDB Cloud Starter<br/>8 Isolated Schemas · TLS VERIFY_IDENTITY")]

    PublicUser --> CFPages
    DemoUser --> CFTunnel
    CFTunnel --> Proxy
    Proxy -->|"Approved /api/** (Same-Origin)"| Gateway

    Gateway --> Auth
    Gateway --> Faculty
    Gateway --> Student
    Gateway --> Attendance
    Gateway --> Face
    Gateway --> Device
    Gateway --> Location
    Gateway --> Fraud
    Gateway --> ML

    Auth -.-> Eureka
    Gateway -.-> Eureka
    Faculty -.-> Eureka
    Student -.-> Eureka
    Attendance -.-> Eureka
    Face -.-> Eureka
    Device -.-> Eureka
    Location -.-> Eureka
    Fraud -.-> Eureka
    ML -.-> Eureka

    Auth --> TiDB
    Faculty --> TiDB
    Student --> TiDB
    Attendance --> TiDB
    Device --> TiDB
    Location --> TiDB
    Fraud --> TiDB
    ML --> TiDB
```

---

## 2. Application Environments

The repository supports **two distinct environments** sharing the same React frontend and TiDB Cloud Starter database without altering the original microservice architecture:

### A. Full Application (Local / Live Demonstration)
- **Original 11 backend services** (`eureka-server`, `api-gateway`, 8 Spring Boot domain services, Python FastAPI `ml-service`) running on `127.0.0.1` loopback.
- Complete multi-factor attendance verification: dynamic QR/code, ArcFace 512-D face recognition, Haversine GPS geofencing, SHA-256 device binding, deterministic rules `R1`–`R9`, `IsolationForest` ML anomaly scoring, and automatic `ABSENT` session expiration.
- Exposed on demand for scheduled demonstrations via a protected Cloudflare Quick Tunnel (`scripts/demo-proxy.mjs` passcode cookie; biometric/ML routes blocked by default).

### B. Lightweight Recruiter Demonstration (`backend/demo-service/`) *(Railway deployment pending)*
- **Independent Spring Boot `3.3.5` + Spring JDBC service** (zero Eureka, zero JPA/Hibernate, zero Python ML dependency, `~28 MB` fat JAR, `512 MB` container target).
- Dedicated **read-only** database account (`demo_ro_user`) restricted exclusively to synthetic `demo_*` schemas and sanitized `SQL SECURITY DEFINER` views (`v_ro_*`), over mandatory TLS `VERIFY_IDENTITY` with Hikari `maxPoolSize=2` and `minimumIdle=0` (serverless-sleep friendly, no keep-alive queries).
- Independent JWT authentication (`DEMO_JWT_SECRET`, issuer/audience validation, role-based access control) for exploring Student, Faculty, and Admin dashboards, attendance history, reports, and fraud records.
- Physical verification and mutation routes remain fail-closed (`403 DEMO_READ_ONLY`, `503 DEMO_FEATURE_UNAVAILABLE`), with matching UI guards in `VITE_BACKEND_MODE=cloud_demo` mode so no camera, GPS, or write calls are initiated.

| Tier | Host | Availability | Notes |
|---|---|---|---|
| Public frontend preview | Cloudflare Pages (`smart-attendance-fraud-detection.pages.dev`) | Always on (HTTPS) | Currently `VITE_BACKEND_MODE=public`, `VITE_DEMO_MODE=false`, `VITE_API_BASE_URL` blank (honest offline notice on `/login`). |
| Relational database | TiDB Cloud Starter (MySQL 8.0-compatible) | Always on (TLS `VERIFY_IDENTITY`) | 8 original `attendance_*` schemas + 8 isolated `demo_attendance_*` schemas. |
| Full 11-service backend | Local machine (`127.0.0.1` loopback) | On demand | Launched via `demo-start.ps1` / `start-local.ps1` with `-Xmx256m` per JVM. |
| Lightweight demo backend | `backend/demo-service` | **Railway pending** | Not yet deployed to Railway; verified locally against isolated `demo_*` schemas. |
| Demo ingress | Cloudflare Quick Tunnel (`trycloudflare.com`) | On demand | Ephemeral HTTPS URL routed solely through `scripts/demo-proxy.mjs`. |

See [../DEPLOYMENT_HYBRID.md](../DEPLOYMENT_HYBRID.md) for the live hybrid demonstration workflow.

---

## 3. Service Dependency & Call Matrix

| Caller | Callee | Transport / Auth | Purpose |
|---|---|---|---|
| React UI | `api-gateway` (`8081`) | HTTPS (same-origin via proxy) + Bearer JWT | All browser API traffic |
| `faculty-service` | `auth-service` | Internal REST + JWT | Provision/deactivate faculty user accounts |
| `student-service` | `auth-service` | Internal REST + JWT | Provision/deactivate student user accounts |
| `attendance-service` | `faculty-service` | Internal REST + `X-Service-Auth` | Subject lookup, faculty ownership checks |
| `attendance-service` | `student-service` | Internal REST + `X-Service-Auth` | Eligible student cohort matching for counts & auto-absent |
| `attendance-service` | `fraud-service` | Internal REST + `X-Service-Auth` | Trigger deterministic rule + ML evaluation (`POST /api/fraud/evaluate`) |
| `face-service` | `student-service` | Internal REST + `X-Service-Auth` | Fetch/save 512-D ArcFace templates |
| `face-service` | `ml-service` | Internal REST + JWT / `X-Service-Auth` | Extract live 512-D face embedding (`POST /api/ml/face/embedding`) |
| `device-service` | `student-service` | Internal REST + `X-Service-Auth` | Persist device enrollment status |
| `location-service` | `attendance-service` | Internal REST | Retrieve authoritative classroom coordinates & radius |
| `face-service`, `device-service`, `location-service` | `attendance-service` | Internal REST + `X-Service-Auth` | Report authoritative verification signals |
| `fraud-service` | `ml-service` | Internal REST + `X-Service-Auth` | Request `IsolationForest` anomaly score (`POST /api/ml/predict`) |

All internal REST clients configure explicit bounded timeouts and fail safe (`PENDING` / unavailable indicators rather than fabricated passes).

---

## 4. Database Schema Ownership

Each domain service owns its own schema (prefixed by `DB_SCHEMA_PREFIX` / `MYSQL_DB_PREFIX` during isolated demos):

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

The TiDB Spring profile (`application-tidb.properties` / `application-tidb.yml`) sets `spring.jpa.hibernate.ddl-auto=none`, `createDatabaseIfNotExist=false`, `allowPublicKeyRetrieval=false`, `sslMode=VERIFY_IDENTITY`, and `serverTimezone=UTC`.

---

## 5. Verification & Decision Pipeline

```mermaid
flowchart LR
    QR["1. QR / Manual Code<br/>(attendance-service)"]
    Face["2. Face Embedding<br/>ArcFace 512-D<br/>cosine >= 0.82"]
    GPS["3. GPS Geofence<br/>Haversine + Accuracy<br/>+ Timestamp Freshness"]
    Dev["4. Device Binding<br/>Per-student SHA-256<br/>Fingerprint"]
    Rules["5. Rule Engine<br/>R1–R8<br/>(fraud-service)"]
    ML["6. IsolationForest<br/>10-Feature Vector<br/>R9 Warning"]
    Persist["7. Attendance Record<br/>PRESENT / SUSPICIOUS /<br/>REJECTED / PENDING"]

    QR --> Face --> GPS --> Dev --> Rules --> ML --> Persist
```

- **Fail-safe precedence:** Deterministic `CRITICAL` rules (`R1`–`R5`) always reject (`REJECTED` / `CRITICAL`) and cannot be overridden by ML.
- **ML outage safety:** If `ml-service` is unreachable, deterministic rule decisions are retained with `ml_anomaly_score = NULL` and `ml_anomaly_label = NULL` (no fabricated scores).
- **Incomplete or unavailable signals:** `R7_INCOMPLETE_PIPELINE`, `R8_SERVICE_UNAVAILABLE`, and `R4_LOCATION_UNCERTAIN_RETRYABLE` hold the attempt at `PENDING` rather than producing false rejections or false approvals.
- **Automatic session expiration & absent marking:** Scheduled processing closes expired sessions and marks eligible non-participating students `ABSENT` without overwriting existing attendance decisions.

---

## 6. Frontend Architecture

- Built with **React 19**, **Vite 6**, **Tailwind CSS v4**, and **React Router v7**.
- Route guards (`ProtectedRoute`, `RoleRoute`) enforce role separation (`ADMIN`, `FACULTY`, `STUDENT`).
- Two-mode collapsible sidebar (`68px` icon rail ↔ `256px` expanded panel on desktop; overlay drawer on mobile).
- Public mode (`VITE_BACKEND_MODE=public`, `VITE_API_BASE_URL` blank) detects offline deployment cleanly and throws honest `503` errors (`backendUnavailable: true`) with zero simulated authentication or mock data.
- `frontend/public/_redirects` handles SPA deep-link refreshes on Cloudflare Pages; `frontend/public/_headers` configures security and `Permissions-Policy` headers (`camera=(self), geolocation=(self), microphone=()`).
