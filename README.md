# Smart Attendance Fraud Detection System

> **Multi-signal academic attendance verification and fraud prevention platform** combining time-bound dynamic QR sessions, InsightFace ArcFace biometric recognition, Haversine GPS geofencing, cryptographic device fingerprinting, deterministic fraud rules, and IsolationForest anomaly scoring on a Java 17 Spring Boot microservice and Python FastAPI architecture.

[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Java](https://img.shields.io/badge/Java-17-orange.svg)](#9-technology-stack)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.5-brightgreen.svg)](#9-technology-stack)
[![Spring Cloud](https://img.shields.io/badge/Spring%20Cloud-2023.0.3-brightgreen.svg)](#9-technology-stack)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.110%2B-009688.svg)](#9-technology-stack)
[![React](https://img.shields.io/badge/React-19.0.1-61DAFB.svg)](#9-technology-stack)
[![Vite](https://img.shields.io/badge/Vite-6.2.3-646CFF.svg)](#9-technology-stack)
[![MySQL](https://img.shields.io/badge/MySQL-8.0%2B-4479A1.svg)](#13-database-architecture)

---

## Table of Contents

1. [Project Title and Introduction](#1-project-title-and-introduction)
2. [Project Overview](#2-project-overview)
3. [Problem Statement](#3-problem-statement)
4. [Project Objectives](#4-project-objectives)
5. [Key Features](#5-key-features)
6. [User Roles and Responsibilities](#6-user-roles-and-responsibilities)
7. [Attendance Verification Mechanisms](#7-attendance-verification-mechanisms)
8. [Fraud Detection System](#8-fraud-detection-system)
9. [Technology Stack](#9-technology-stack)
10. [System Architecture](#10-system-architecture)
11. [Microservices Architecture](#11-microservices-architecture)
12. [Project Folder Structure](#12-project-folder-structure)
13. [Database Architecture](#13-database-architecture)
14. [Authentication and Authorization](#14-authentication-and-authorization)
15. [Attendance Workflow](#15-attendance-workflow)
16. [Fraud Detection Workflow](#16-fraud-detection-workflow)
17. [API Overview](#17-api-overview)
18. [Installation and Setup Instructions](#18-installation-and-setup-instructions)
19. [Environment Configuration](#19-environment-configuration)
20. [Running the Application](#20-running-the-application)
21. [Testing](#21-testing)
22. [Application Screenshots](#22-application-screenshots)
23. [Security Features](#23-security-features)
24. [Future Enhancements](#24-future-enhancements)
25. [Author Information](#25-author-information)

---

## 1. Project Title and Introduction

**Smart Attendance Fraud Detection System** is a full-stack distributed web platform designed to eliminate proxy check-ins ("buddy punching"), off-campus location spoofing, and shared-device attendance abuse in academic institutions.

Instead of trusting a single check-in signal from a client browser, the platform enforces a four-stage **server-authoritative verification pipeline**—QR/session validation, 512-dimensional ArcFace facial matching, server-validated GPS geofencing, and SHA-256 device fingerprint matching—before persisting final attendance records and scoring behavioral anomalies with `IsolationForest`.

---

## 2. Project Overview

The system is architected around **12 independently runnable runtime components**:

- **Netflix Eureka Server (`8761`)** for service registration and discovery.
- **Spring Cloud Gateway (`8081`)** acting as the centralized CORS-enabled reverse proxy for frontend-to-backend traffic.
- **8 Domain Spring Boot Microservices (`8082`–`8089`)** managing authentication, faculty/admin governance, student onboarding, attendance sessions, face verification, device verification, geolocation verification, and deterministic fraud assessment across isolated MySQL databases.
- **Python FastAPI ML Service (`8090`)** powering InsightFace (`buffalo_sc` / ArcFace) biometric embedding extraction and scikit-learn `IsolationForest` anomaly prediction.
- **React 19 + Vite Web Application (`3000`)** providing role-scoped portals for Admins, Faculty, and Students with a collapsible navigation sidebar and step-by-step live attendance verification UI.

---

## 3. Problem Statement

Conventional classroom and digital attendance systems suffer from critical integrity vulnerabilities:

- **Proxy Attendance & Shared Links:** Static sign-in links or predictable codes allow absent students to be marked present by peers.
- **Client-Side Status Spoofing:** Applications that allow frontend clients to self-report `"verified"` statuses can be bypassed with modified API requests.
- **Location Spoofing & Stale GPS Submissions:** Missing timestamp freshness checks or client-supplied geofence radii allow off-campus attendance submissions.
- **Uncontrolled Device Switching:** Lack of binding between student accounts and registered hardware profiles enables one device to check in for multiple accounts or silently overwrite enrolled devices.
- **Limited Audit Visibility:** Traditional systems record binary `Present`/`Absent` states without capturing rule-level diagnostic evidence or anomaly risk scores for faculty review.

---

## 4. Project Objectives

- Enforce **multi-factor attendance verification** combining session QR/code checks, facial recognition, geolocation, and device fingerprinting.
- Prevent **client-side verification tampering** via server-authoritative signal reporting (`X-Service-Auth`) between verification microservices and the Attendance Service.
- Isolate domain responsibilities across **stateless JWT-secured microservices** with strict role-based access control (`ADMIN`, `FACULTY`, `STUDENT`).
- Pair **deterministic fraud rules (`R1`–`R8`)** with unsupervised **IsolationForest ML anomaly detection** to evaluate risk cleanly without allowing an ML score to override mandatory biometric or location failures.
- Provide **role-specific academic management dashboards** with live session rosters, attendance histories, and actionable fraud alert inspection.

---

## 5. Key Features

- **Server-Authoritative Multi-Signal Verification:** Individual microservices (`face-service`, `device-service`, `location-service`) independently report signed internal verification signals (`POST /api/attendance/internal/verification-signals`) so frontend payloads cannot falsify verification states.
- **Biometric Face Enrollment & Verification:** InsightFace `buffalo_sc` (SCRFD face detector + ArcFace `w600k_mbf.onnx` recognizer) extracts normalized 512-dimensional face embeddings and compares live captures using a cosine similarity threshold (`0.82`), enforcing single-face detection.
- **Haversine Geolocation & Anti-Replay Validation:** Validates coordinate bounds, non-null GPS accuracy (`<= 200 m`), timestamp freshness (`-60 s` to `+300 s`), boundary uncertainty, and distance against the faculty-anchored session radius.
- **Tamper-Resistant Device Binding:** Computes a per-student salted SHA-256 device fingerprint hash from normalized browser/hardware attributes, rejects cross-account device sharing, and blocks silent device overwrites unless faculty explicitly approve a reset (`POST /api/faculty/students/{id}/device/reset`).
- **Deterministic Fraud Engine + ML Anomaly Scoring:** Evaluates 8 explicit fraud/completeness rules (`R1`–`R8`) to emit `SAFE`, `SUSPICIOUS`, `REJECTED`, or `PENDING` decisions alongside `IsolationForest` feature extraction and anomaly scores (`NORMAL` / `ANOMALOUS`).
- **Dynamic Time-Bound Attendance Sessions:** Faculty generate live sessions anchored with GPS coordinates, configurable radius, randomized UUID QR tokens (SHA-256 hashed), and short attendance codes with automatic expiration (`Asia/Kolkata` timezone checks).
- **Mandatory First-Login Password Change:** Auth JWTs carry a `mustChangePassword` claim enforced across Spring Security filters and FastAPI dependencies until the user updates their initial credentials.
- **Two-Mode Responsive UI:** Public landing page, clean RBAC login without hardcoded demo shortcuts, and a desktop-persistent collapsible icon-rail sidebar (`68px` ↔ `256px`) plus mobile slide-over drawer.

---

## 6. User Roles and Responsibilities

### Student
- Sign in with institutional credentials (`STUDENT` role), update temporary password on first login if flagged, and complete 4-step biometric & hardware onboarding (`FirstTimeSetup`).
- Browse live active attendance sessions for assigned subjects and complete the ordered 4-step check-in flow:
  1. Dynamic QR scan or attendance code entry
  2. Live camera face verification
  3. High-accuracy GPS location check
  4. Registered device fingerprint verification
- Review verification results (`PRESENT`, `PENDING_REVIEW`, `REJECTED`, `PENDING`), personal attendance history, and profile/enrollment status.

### Faculty
- Manage assigned students (provision accounts, update profiles, and approve device reset requests) and subjects/student-subject enrollments.
- Create, start, monitor, and close live attendance sessions anchored to verified classroom GPS coordinates and allowed radius.
- Display dynamic session QR codes and manual attendance codes.
- Inspect real-time session attendance rosters, participation analytics, attendance reports, and detailed fraud alerts with triggered rule breakdowns.

### Admin
- Manage system-wide faculty accounts (`POST/GET/PUT/DELETE /api/admin/faculty`) and view student/subject inventories.
- Configure and manage academic departments (`CSE`, `IT`, `EEE`, `ECE`, `ME`, custom additions) and global platform settings.
- Monitor system metrics, recent audit activities, and cross-department fraud monitoring alerts.

---

## 7. Attendance Verification Mechanisms

### 1. Time-Bound QR Verification
- Handled by **Attendance Service (`8085`)** via `POST /api/student/attendance/verify-qr` and `POST /api/student/attendance/verify-code`.
- Sessions generate a `QR_<UUID>` token whose SHA-256 digest is persisted in `attendance_sessions` alongside `qr_issued_at` and `qr_expires_at`, plus an attendance session code fallback.
- Rejects inactive, closed, or expired sessions and creates/updates an `AttendanceVerificationAttemptEntity` (`ATTEMPT_...`) for the authenticated student.

### 2. Face Verification
- Orchestrated by **Face Service (`8086`)** (`POST /api/student/face/enroll`, `POST /api/student/face/verify`) calling **Student Service (`8084`)** for stored templates and **ML Service (`8090`)** (`POST /api/ml/face/embedding`) for live feature extraction.
- **Detection & Recognition Pipeline:** OpenCV decodes submitted JPEG/Base64 frames; InsightFace `buffalo_sc` runs SCRFD face detection (`det_size=(640, 640)`) and extracts L2-normalized 512-dimensional ArcFace embeddings (`w600k_mbf.onnx`).
- **Strict Enforcement:**
  - `0` faces detected → `FACE_NOT_DETECTED`
  - `> 1` face detected → `MULTIPLE_FACES_DETECTED`
  - Missing enrollment → `FACE_ENROLLMENT_REQUIRED`
  - ML service unreachable → explicit `SERVICE_UNAVAILABLE` (never converted into a false mismatch)
  - Cosine similarity `< 0.82` → `FACE_MISMATCH`; `>= 0.82` → `FACE_MATCH`.
- **Multi-Sample Enrollment:** Supports averaging and L2-renormalizing multiple valid samples into a single stored 512-D template.

### 3. GPS Location Verification
- Handled by **Location Service (`8088`)** via `POST /api/student/location/verify`.
- Retrieves authoritative faculty-configured `latitude`, `longitude`, and `allowedRadiusMeters` directly from `attendance-service` (students cannot override the session radius).
- **Validation Gates:**
  - Valid latitude (`[-90, 90]`) and longitude (`[-180, 180]`), rejecting `null`/`NaN`/`Infinity`.
  - Non-null, non-negative GPS accuracy (`<= 200.0 m`).
  - Anti-replay timestamp freshness window: rejects missing timestamps, timestamps older than `300,000 ms` (5 minutes), or timestamps `> 60,000 ms` in the future (`LOCATION_STALE`).
  - Computes distance using the **Haversine formula** (`EARTH_RADIUS_METERS = 6,371,000`) and detects boundary uncertainty when a student is near the edge (`> 80%` radius) with large accuracy error (`distance + 0.5 * accuracy > radius + 15 m`), emitting `LOCATION_UNCERTAIN`.
  - Logs every check into `location_verification_attempts`.

### 4. Device Fingerprint Verification
- Handled by **Device Service (`8087`)** via `POST /api/student/device/enroll` and `POST /api/student/device/verify`.
- Collects browser/device metadata (`userAgent`, `platform`, `language`, `screenDimensions`, `timezone`, `hardwareConcurrency`, `deviceMemory`, `touchSupport`) and generates a privacy-preserving **SHA-256 hash** scoped to the student email (`canonicalSignals + studentEmail`), never returning raw hashes to the frontend.
- Blocks cross-account device sharing (`409 CONFLICT`) and prevents silent overwrite of an already-bound device; changed devices require a faculty-triggered device reset (`RESET_REQUIRED`) before re-enrollment.

---

## 8. Fraud Detection System

**FRAUD-SERVICE (`8089`)** is the authoritative rule decision engine, complemented by **ML-SERVICE (`8090`)** anomaly scoring:

### Deterministic Fraud Rules (`FraudRuleEngine.java`)

| Rule Code | Trigger Condition | Severity | Resulting Impact |
|---|---|---|---|
| `R1_INVALID_QR_CODE` | `qrStatus` present and not `QR_VALID` / `NOT_AVAILABLE` / `SERVICE_UNAVAILABLE` | `CRITICAL` | Sets decision to `REJECTED` (`CRITICAL` risk) |
| `R2_FACE_MISMATCH` | `FACE_MISMATCH`, `NO_FACE_DETECTED`, `FACE_NOT_DETECTED`, `MULTIPLE_FACES`, `MULTIPLE_FACES_DETECTED`, `FACE_INVALID`, `INVALID_FACE_FRAME` | `CRITICAL` | Sets decision to `REJECTED` (`CRITICAL` risk) |
| `R3_UNENROLLED_FACE` | `faceStatus == NOT_ENROLLED` | `CRITICAL` | Sets decision to `REJECTED` (`CRITICAL` risk) |
| `R4_LOCATION_OUT_OF_BOUNDS` | `OUT_OF_BOUNDS`, `LOCATION_OUT_OF_BOUNDS`, `LOCATION_OUTSIDE_RADIUS`, `LOCATION_INVALID`, `LOCATION_SPOOFED`, `LOCATION_STALE`, `LOCATION_UNCERTAIN`, `SESSION_LOCATION_UNAVAILABLE` | `CRITICAL` | Sets decision to `REJECTED` (`CRITICAL` risk) |
| `R5_DEVICE_MISMATCH` | `DEVICE_MISMATCH` (or `NOT_ENROLLED` when face is enrolled) | `CRITICAL` | Sets decision to `REJECTED` (`CRITICAL` risk) |
| `R6_NEW_DEVICE` | `deviceStatus == NEW_DEVICE` | `WARNING` | Marks `SUSPICIOUS` (`HIGH` risk) if no critical rule triggers |
| `R7_INCOMPLETE_PIPELINE` | Required verification signal still `NOT_AVAILABLE` / blank | `INFO` | Holds status as `PENDING` |
| `R8_SERVICE_UNAVAILABLE` | Any signal reported `SERVICE_UNAVAILABLE` | `INFO` | Prevents finalization (`PENDING`) |

- **Final Decision Mapping (`AttendanceService.java`):**
  - `SAFE` → Attendance saved as `PRESENT`
  - `SUSPICIOUS` → Attendance saved as `SUSPICIOUS` (surfaced in UI as pending review)
  - `REJECTED` → Attendance saved as `REJECTED`
  - Incomplete / unavailable signals → `PENDING`

### Machine Learning Anomaly Model (`backend/ml-service`)
- **Model:** `sklearn.ensemble.IsolationForest` (`n_estimators=100`, `contamination=0.10`, `random_state=42`) stored in `backend/ml-service/models/isolation_forest_model.joblib` (trained via `train_model.py` on 5,000 synthetic normal/anomalous attendance records).
- **10 Evaluated Features:** `qr_valid`, `face_valid`, `device_valid`, `location_valid`, `device_known`, `device_change_indicator`, `attendance_hour`, `attendance_day_of_week`, `fraud_rule_count`, and `deterministic_risk_level_encoded`.
- **Outputs:** Continuous `anomaly_score` (`decision_function`) and discrete `anomaly_label` (`NORMAL` / `ANOMALOUS`), stored idempotently in `attendance_ml_db.ml_attendance_features`.

---

## 9. Technology Stack

| Layer | Technologies & Versions (Observed in Repository) |
|---|---|
| **Frontend** | React `19.0.1`, Vite `6.2.3`, JavaScript (JSX), React Router DOM `7.18.2`, Tailwind CSS `4.1.14` (`@tailwindcss/vite`), Lucide React `0.546.0`, Motion `12.23.24`, `qrcode.react` `4.2.0` |
| **API Gateway & Discovery** | Spring Cloud `2023.0.3`, Spring Cloud Gateway, Netflix Eureka Server & Client, Spring Cloud LoadBalancer |
| **Backend Microservices** | Java `17`, Spring Boot `3.3.5`, Spring Web, Spring Data JPA / Hibernate (`ddl-auto=update`), Spring Security, JJWT `0.12.6`, RestTemplate, JDBC (`JdbcTemplate`) |
| **ML & Biometrics Service** | Python `3.10+` (`3.12` in local `.venv`), FastAPI `>=0.110.0`, Uvicorn `>=0.28.0`, Pydantic `>=2.6.0`, InsightFace (`buffalo_sc` / SCRFD + ArcFace `w600k_mbf.onnx`), ONNX Runtime, OpenCV (`cv2`), scikit-learn `>=1.4.0` (`IsolationForest`), NumPy `>=1.26.0`, Pandas `>=2.2.0`, `joblib`, `py_eureka_client`, PyJWT `>=2.8.0` |
| **Databases** | MySQL `8.0+` (`mysql-connector-j`, `mysql-connector-python`), H2 (unit test profile only) |
| **Testing & Tooling** | Maven Surefire `3.1.2`, JUnit 5, Spring MockMvc, `pytest >=8.0.0`, `requests`, GitHub Actions (`actions/deploy-pages`) |

---

## 10. System Architecture

```mermaid
flowchart TB
    Browser["React 19 + Vite Frontend<br/>(Port 3000 · Geolocation, Camera, Device Signals)"]
    Gateway["API Gateway<br/>(Spring Cloud Gateway · Port 8081)"]
    Eureka["Eureka Discovery Server<br/>(Port 8761)"]

    Auth["Auth Service (8082)<br/>JWT + BCrypt + RBAC"]
    Faculty["Faculty Service (8083)<br/>Faculty · Subjects · Admin Metrics"]
    Student["Student Service (8084)<br/>Profiles · Biometric Templates"]
    Attendance["Attendance Service (8085)<br/>Sessions · QR · Verification Attempts · Records"]
    Face["Face Service (8086)<br/>Similarity & Enrollment Orchestration"]
    Device["Device Service (8087)<br/>SHA-256 Hardware Binding"]
    Location["Location Service (8088)<br/>Haversine & Anti-Replay Checks"]
    Fraud["Fraud Service (8089)<br/>Deterministic Rule Engine R1–R8"]
    ML["ML Service (8090 · FastAPI)<br/>ArcFace 512D + IsolationForest"]

    Browser -->|REST + Bearer JWT| Gateway
    Gateway --> Auth
    Gateway --> Faculty
    Gateway --> Student
    Gateway --> Attendance
    Gateway --> Face
    Gateway --> Device
    Gateway --> Location
    Gateway --> Fraud
    Gateway --> ML

    Faculty -->|Create/Deactivate User| Auth
    Student -->|Create/Deactivate User| Auth
    Face -->|Stored Template| Student
    Face -->|512D Embedding| ML
    Device -->|Register Enrollment| Student
    Location -->|Fetch Session Coordinates| Attendance

    Face -->|X-Service-Auth Signal| Attendance
    Device -->|X-Service-Auth Signal| Attendance
    Location -->|X-Service-Auth Signal| Attendance
    Attendance -->|Evaluate Rules| Fraud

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
```

---

## 11. Microservices Architecture

| Service | Code Path | Default Port | Eureka App Name | Gateway Route(s) | Primary Responsibility | MySQL Database |
|---|---|---|---|---|---|---|
| **Eureka Server** | `backend/eureka-server` | `8761` | `eureka-server` | — | Service registry & health discovery | — |
| **API Gateway** | `backend/api-gateway` | `8081` | `api-gateway` | `/api/**` | Centralized HTTP routing & global CORS policy | — |
| **Auth Service** | `backend/auth-service` | `8082` | `auth-service` | `/api/auth/**` | Login/logout, BCrypt hashing, JWT issuance, password-change enforcement | `attendance_auth_db` |
| **Faculty Service** | `backend/faculty-service` | `8083` | `faculty-service` | `/api/admin/**`, `/api/departments/**`, `/api/faculty/profile`, `/api/faculty/subjects/**`, `/api/faculty/fraud-alerts/**`, `/api/faculty/analytics/**`, `/api/subjects/**` | Faculty CRUD, subject & roster assignments, departments, admin settings, fraud/analytics queries | `attendance_faculty_db` |
| **Student Service** | `backend/student-service` | `8084` | `student-service` | `/api/faculty/students/**`, `/api/student/profile`, `/api/student/enrollment/**` | Student profiles, subject enrollments, stored face embeddings & device bindings | `attendance_student_db` |
| **Attendance Service** | `backend/attendance-service` | `8085` | `attendance-service` | `/api/faculty/attendance/**`, `/api/student/attendance/**`, `/api/attendance/**`, `/api/verification/**` | Attendance sessions, QR/code generation & validation, internal signal aggregation, attendance persistence | `attendance_db` |
| **Face Service** | `backend/face-service` | `8086` | `FACE-SERVICE` | `/api/student/face/**` | Base64/multipart decoding, ML embedding orchestration, cosine similarity (`>= 0.82`) | — (stateless + internal REST) |
| **Device Service** | `backend/device-service` | `8087` | `DEVICE-SERVICE` | `/api/student/device/**` | Signal canonicalization, SHA-256 device hashing, conflict/reset guards, attempt auditing | `attendance_device_db` |
| **Location Service** | `backend/location-service` | `8088` | `LOCATION-SERVICE` | `/api/student/location/**` | Range, accuracy, timestamp freshness, and Haversine geofence verification + attempt audit | `attendance_location_db` |
| **Fraud Service** | `backend/fraud-service` | `8089` | `FRAUD-SERVICE` | `/api/fraud/**` | Rule engine (`R1`–`R8`), risk classification, persisted fraud assessments & triggered rules | `attendance_fraud_db` |
| **ML Service** | `backend/ml-service` | `8090` | `ML-SERVICE` | `/api/ml/**` | InsightFace `buffalo_sc` embedding extraction + `IsolationForest` anomaly prediction | `attendance_ml_db` (+ reads domain tables) |
| **Frontend Web App** | `frontend` | `3000` | — | — | React 19 SPA serving Admin, Faculty, Student portals & public landing page | — |

---

## 12. Project Folder Structure

```text
Smart-Attendance-Fraud-Detection/
├── .github/
│   └── workflows/
│       └── deploy.yml                    # GitHub Pages frontend build/deploy workflow
├── backend/
│   ├── eureka-server/                    # Service discovery server (8761)
│   ├── api-gateway/                      # Spring Cloud Gateway router (8081)
│   ├── auth-service/                     # JWT auth, BCrypt, user management (8082)
│   ├── faculty-service/                  # Admin/Faculty governance & subjects (8083)
│   ├── student-service/                  # Student profiles & biometric storage (8084)
│   ├── attendance-service/               # Sessions, QR verification & attendance (8085)
│   ├── face-service/                     # Face verification & matching engine (8086)
│   ├── device-service/                   # Hardware signal hashing & verification (8087)
│   ├── location-service/                 # Haversine GPS geofence validation (8088)
│   ├── fraud-service/                    # Rule engine R1-R8 & assessments (8089)
│   └── ml-service/                       # FastAPI service: InsightFace + IsolationForest (8090)
│       ├── app/
│       │   ├── main.py                   # FastAPI entrypoint & Eureka lifecycle
│       │   ├── config.py                 # Env-backed MySQL, JWT, Eureka settings
│       │   ├── database.py               # MySQL connector helpers
│       │   ├── security.py               # JWT validation, mustChangePassword & student guards
│       │   ├── routes/                   # health.py, face.py, features.py, predict.py
│       │   └── services/                 # face_service.py, feature_service.py, anomaly_service.py
│       ├── models/
│       │   └── isolation_forest_model.joblib
│       ├── tests/                        # ML pytest suite
│       ├── requirements.txt
│       └── train_model.py                # Reproducible IsolationForest training script
├── frontend/
│   ├── src/
│   │   ├── components/
│   │   │   ├── common/                   # Badges, QR code, Countdown timer, Modals, Steppers
│   │   │   ├── forms/                    # Form & password inputs
│   │   │   ├── layout/                   # DashboardLayout, Header, two-mode Sidebar
│   │   │   ├── student/                  # CameraFrame, LiveSessionCard, Enrollment/Verification UI
│   │   │   └── tables/                   # DataTable, SearchBar, Filter
│   │   ├── context/                      # AuthContext, ToastContext, VerificationContext
│   │   ├── pages/
│   │   │   ├── LandingPage.jsx           # Public landing page
│   │   │   ├── auth/LoginPage.jsx        # Clean server-backed login view
│   │   │   ├── admin/                    # Admin dashboard, faculty/student/subject/dept/fraud views
│   │   │   ├── faculty/                  # Sessions, QR generation, rosters, reports, alerts
│   │   │   └── student/                  # Onboarding wizard, live attendance steps, history
│   │   ├── routes/                       # ProtectedRoute, RoleRoute
│   │   ├── services/                     # apiClient & service wrappers
│   │   ├── App.jsx
│   │   └── main.jsx
│   ├── .env.example
│   ├── package.json
│   └── vite.config.js
├── tests/                                # Python cross-service regression & hardening suite (21 files)
├── .gitignore
├── LICENSE
└── README.md
```

---

## 13. Database Architecture

Each microservice persists to a dedicated MySQL 8.0+ database schema (`hibernate.ddl-auto=update` on Java services, with `createDatabaseIfNotExist=true` on Spring Boot JDBC URLs):

| Database Schema | Owning Service | Core Tables / JPA Entities |
|---|---|---|
| `attendance_auth_db` | `auth-service` | `users` (`UserEntity`: email, username, hashed password, `Role`, `AccountStatus`, `mustChangePassword`) |
| `attendance_faculty_db` | `faculty-service` | `faculty` (`FacultyEntity`), `subjects` (`SubjectEntity`), `student_subject_assignments` (`StudentSubjectAssignmentEntity`), `departments` |
| `attendance_student_db` | `student-service` | `students` (`StudentEntity`), `face_enrollments` (`FaceEnrollmentEntity`: 512-D `templateReference`), `device_enrollments` (`DeviceEnrollmentEntity`) |
| `attendance_db` | `attendance-service` | `attendance_sessions` (`AttendanceSessionEntity`: canonical `session_id`, `qr_token_hash`, coordinates, radius, expiry), `attendance_verification_attempts` (`AttendanceVerificationAttemptEntity`: per-signal status snapshot), `attendance_records` (`AttendanceRecordEntity`: unique student+session attendance state & decision) |
| `attendance_device_db` | `device-service` | `device_enrollments` (`DeviceEnrollmentEntity`: hashed fingerprint & reset state), `device_verification_attempts` (`DeviceVerificationAttemptEntity`: submitted/expected hash & audit status) |
| `attendance_location_db` | `location-service` | `location_verification_attempts` (`LocationVerificationAttemptEntity`: lat, lon, accuracy, distance, GPS timestamp, status) |
| `attendance_fraud_db` | `fraud-service` | `fraud_assessments` (`FraudAssessmentEntity`: attempt/session signals, `risk_level`, `decision`), `triggered_rules` (`TriggeredRuleEntity`: rule codes, descriptions, severity) |
| `attendance_ml_db` | `ml-service` | `ml_attendance_features` (`feature_id`, `attempt_id`, 10-feature vector, `anomaly_score`, `anomaly_label`, `feature_version`) |

---

## 14. Authentication and Authorization

- **Stateless JWT Security (`JJWT 0.12.6` & `PyJWT`):**
  - Users authenticate via `POST /api/auth/login` using username or email plus BCrypt-verified password.
  - `JwtTokenProvider` issues HMAC-SHA signed JWTs containing subject email/username, numeric `userId`, authoritative server `role`, and `mustChangePassword`.
  - Every downstream Spring Boot microservice (`auth`, `faculty`, `student`, `attendance`, `face`, `device`, `location`, `fraud`) and `ml-service` independently validates the Bearer JWT signature and populates security context authorities.
- **Role-Based Access Control (RBAC):**
  - Roles are strictly derived from the authenticated backend record (`ADMIN`, `FACULTY`, `STUDENT`), never from client-supplied role parameters.
  - Backend endpoints enforce `@PreAuthorize` / `SecurityFilterChain` route rules, and frontend `ProtectedRoute` + `RoleRoute` redirect users only to their authorized dashboard.
  - Student endpoints verify ownership (`authenticatedUserId` vs target `studentUserId` or enrolled student match).
- **Mandatory First-Login Password Change:**
  - When `mustChangePassword` is `true`, `JwtAuthenticationFilter` (Java) and `get_current_user` (FastAPI) block protected APIs with HTTP `403` until `PUT /api/auth/password` completes and returns a refreshed token.
- **Internal Service Authentication:**
  - Verification microservices report verified check results to `attendance-service` (`POST /api/attendance/internal/verification-signals`) using both the student's Bearer JWT and a constant-time verified `X-Service-Auth` internal secret header.

---

## 15. Attendance Workflow

```mermaid
sequenceDiagram
    actor Faculty
    actor Student
    participant UI as React UI (3000)
    participant GW as API Gateway (8081)
    participant Att as Attendance Service (8085)
    participant Face as Face Service (8086)
    participant Loc as Location Service (8088)
    participant Dev as Device Service (8087)
    participant Fraud as Fraud Service (8089)
    participant ML as ML Service (8090)

    Faculty->>UI: Create Live Session (Subject, Duration, GPS, Radius)
    UI->>GW: POST /api/faculty/attendance/sessions
    GW->>Att: Store Session & SHA-256 QR Hash
    Att-->>UI: Canonical sessionId + QR Token + Code

    Student->>UI: Scan QR / Enter Attendance Code
    UI->>GW: POST /api/student/attendance/verify-qr
    GW->>Att: Validate Session LIVE & Expiry
    Att-->>UI: attemptId + qrStatus=QR_VALID

    Student->>UI: Capture Live Webcam Frame
    UI->>GW: POST /api/student/face/verify
    GW->>Face: Decode Image & Request Embedding
    Face->>ML: POST /api/ml/face/embedding (ArcFace 512D)
    Face->>Att: X-Service-Auth Signal (FACE_MATCH / MISMATCH)

    Student->>UI: Submit High-Accuracy GPS Coordinates
    UI->>GW: POST /api/student/location/verify
    GW->>Loc: Check Bounds, Accuracy<=200m, Freshness, Haversine Distance
    Loc->>Att: X-Service-Auth Signal (LOCATION_VALID / OUTSIDE_RADIUS)

    Student->>UI: Submit Device Browser/Hardware Signals
    UI->>GW: POST /api/student/device/verify
    GW->>Dev: Compare Salted SHA-256 Device Hash
    Dev->>Att: X-Service-Auth Signal (DEVICE_RECOGNIZED / MISMATCH)

    UI->>GW: PUT /api/student/attendance/location-status
    GW->>Att: Consolidate Server Signals
    Att->>Fraud: POST /api/fraud/evaluate (R1-R8)
    Fraud-->>Att: SAFE / SUSPICIOUS / REJECTED / PENDING
    Att->>Att: Persist Unique attendance_records Row
    UI->>GW: POST /api/ml/features/generate
    GW->>ML: Extract 10 Features & Run IsolationForest
```

---

## 16. Fraud Detection Workflow

1. **Signal Aggregation:** As the student completes QR, Face, Location, and Device steps, each backend service pushes its verified status directly into `attendance_verification_attempts` via `InternalVerificationController` (`X-Service-Auth`), eliminating frontend signal forgery.
2. **Rule Evaluation:** `AttendanceService.evaluateAndUpdateRecord(...)` sends the stored server signals to `FRAUD-SERVICE` (`POST /api/fraud/evaluate`), which runs `FraudRuleEngine` (`R1`–`R8`).
3. **Persistence & Alerting:** `FraudAssessmentService` saves the decision (`SAFE`, `SUSPICIOUS`, `REJECTED`, `PENDING`), risk level (`LOW`, `MEDIUM`, `HIGH`, `CRITICAL`), and associated `TriggeredRuleEntity` rows into `attendance_fraud_db`.
4. **Anomaly Scoring:** `ML-SERVICE` (`POST /api/ml/features/generate` or `POST /api/ml/predict`) aggregates verification statuses, timestamps, and deterministic rule counts into `attendance_ml_db.ml_attendance_features` and computes an `IsolationForest` `anomaly_score` (`NORMAL` / `ANOMALOUS`).
5. **Faculty & Admin Review:** `FacultyDashboardController` and `AdminDashboardController` query `fraud_assessments` and `triggered_rules` to surface suspicious or rejected attempts for review and device reset management.

---

## 17. API Overview

All client requests target the API Gateway (`http://localhost:8081` by default):

| Domain | Method & Path | Role Access | Description |
|---|---|---|---|
| **Authentication** | `POST /api/auth/login`, `GET /api/auth/me`, `POST /api/auth/logout` | Public / Authenticated | Login, current verified profile, logout |
| **Password & Users** | `PUT /api/auth/password`, `POST /api/auth/admin/users`, `DELETE /api/auth/admin/users/by-email` | Authenticated / Internal | Change password & internal user provisioning |
| **Admin Governance** | `GET /api/admin/metrics`, `GET /api/admin/activities`, `GET /api/admin/fraud/{id}` | `ADMIN` | Platform metrics, logs, and fraud alert inspection |
| **Faculty & Depts** | `GET/POST/PUT/DELETE /api/admin/faculty`, `GET/POST/DELETE /api/admin/departments`, `GET /api/departments` | `ADMIN` / Public GET | Faculty CRUD and department management |
| **Faculty Ops** | `GET/POST/PUT/DELETE /api/faculty/subjects/**`, `GET/POST/PUT/DELETE /api/faculty/students/**`, `POST /api/faculty/students/{id}/device/reset` | `FACULTY` | Subject/enrollment CRUD, student CRUD, device reset approval |
| **Faculty Attendance** | `POST/GET /api/faculty/attendance/sessions`, `POST /api/faculty/attendance/sessions/{id}/start\|close`, `GET .../attendance`, `GET /api/faculty/attendance/reports` | `FACULTY` | Live attendance session lifecycle, rosters, and reports |
| **Faculty Fraud & Analytics** | `GET /api/faculty/fraud-alerts`, `GET /api/faculty/fraud-alerts/{id}`, `GET /api/faculty/analytics` | `FACULTY` | Subject-scoped fraud alerts and participation analytics |
| **Student Onboarding** | `GET /api/student/profile`, `POST /api/student/enrollment/start`, `GET /api/student/enrollment/status`, `POST /api/student/enrollment/face`, `POST /api/student/enrollment/device` | `STUDENT` | Profile lookup, onboarding workflow, stored biometrics |
| **Attendance Verification** | `GET /api/student/attendance/live-sessions`, `POST .../verify-qr`, `POST .../verify-code`, `POST /api/student/face/verify`, `POST /api/student/location/verify`, `POST /api/student/device/verify`, `PUT /api/student/attendance/location-status`, `GET /api/student/attendance/history` | `STUDENT` | End-to-end multi-factor attendance check-in & student history |
| **Fraud & ML** | `POST /api/fraud/evaluate`, `GET /api/fraud/assessments/attempt/{attemptId}`, `GET /api/ml/health`, `POST /api/ml/face/embedding`, `POST /api/ml/face/verify`, `POST /api/ml/features/generate`, `POST /api/ml/predict` | Authenticated / Role-checked | Rule assessment, ArcFace inference, IsolationForest prediction |

---

## 18. Installation and Setup Instructions

### Prerequisites
- **Java Development Kit:** JDK 17+
- **Build Tool:** Apache Maven (`mvn` / included Maven wrapper configuration)
- **Node.js & npm:** Node.js 18+ (verified on Node 22)
- **Python:** Python 3.10+ (3.12 tested)
- **Database:** MySQL Server 8.0+ running on `localhost:3306`

### 1. Clone the Repository

```bash
git clone https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection.git
cd Smart-Attendance-Fraud-Detection
```

### 2. Provision MySQL Schemas

Create the databases (Hibernate automatically creates/updates the JPA tables on service startup; `attendance_ml_db` is used by the ML feature store):

```sql
CREATE DATABASE IF NOT EXISTS attendance_auth_db;
CREATE DATABASE IF NOT EXISTS attendance_faculty_db;
CREATE DATABASE IF NOT EXISTS attendance_student_db;
CREATE DATABASE IF NOT EXISTS attendance_db;
CREATE DATABASE IF NOT EXISTS attendance_device_db;
CREATE DATABASE IF NOT EXISTS attendance_location_db;
CREATE DATABASE IF NOT EXISTS attendance_fraud_db;
CREATE DATABASE IF NOT EXISTS attendance_ml_db;
```

*Ensure the `ml_attendance_features` table exists in `attendance_ml_db` or initialize your ML schema before triggering `POST /api/ml/features/generate`.*

### 3. Set Up the Python ML Environment

```bash
cd backend/ml-service
python -m venv .venv
# Windows PowerShell:
.venv\Scripts\Activate.ps1
# Linux/macOS:
# source .venv/bin/activate

pip install -r requirements.txt
pip install insightface onnxruntime opencv-python
```

### 4. Install Frontend Dependencies

```bash
cd frontend
npm install
```

---

## 19. Environment Configuration

Reference configuration files are provided at [`backend/student-service/.env.example`](backend/student-service/.env.example) and [`frontend/.env.example`](frontend/.env.example). **Never commit real credentials or secrets.**

### Backend Environment Variables

| Variable | Description | Example / Placeholder |
|---|---|---|
| `DB_HOST` / `DB_PORT` | MySQL host & port | `localhost` / `3306` |
| `DB_NAME` | Service-specific database name | `attendance_student_db` |
| `DB_USERNAME` / `DB_PASSWORD` | MySQL credentials (`MYSQL_USER` / `MYSQL_PASSWORD` in `ml-service`) | `root` / `<your_mysql_password>` |
| `JWT_SECRET` | Shared HMAC secret (minimum 32 bytes across all Java services and `ml-service`) | `<your_jwt_secret_32bytes_minimum>` |
| `JWT_EXPIRATION_MS` | Token lifetime in milliseconds (`auth-service`) | `86400000` |
| `INTERNAL_SERVICE_SECRET` | Shared secret for `X-Service-Auth` internal signal calls | `<your_internal_service_secret>` |
| `INITIAL_ADMIN_EMAIL` / `INITIAL_ADMIN_PASSWORD` | Optional initial Admin seed on empty `attendance_auth_db` (`auth-service`) | `<admin_email>` / `<initial_password>` |
| `AUTH_SERVICE_URL` / `GATEWAY_SERVICE_URL` / `GATEWAY_URL` | Upstream gateway/service base URLs when gateway port differs from `8081` | `http://localhost:8081` |
| `MYSQL_HOST` / `MYSQL_PORT` / `EUREKA_SERVER` | ML service MySQL and Eureka endpoints | `localhost` / `3306` / `http://localhost:8761/eureka/` |

### Frontend Environment Variables (`frontend/.env`)

```dotenv
VITE_API_BASE_URL=http://localhost:8081
```

*(If running the API Gateway on a custom port such as `18081`, update `VITE_API_BASE_URL` and upstream `*_URL` env vars consistently.)*

---

## 20. Running the Application

Start all services in dependency order (each backend service from its own directory):

| Startup Order | Component | Directory | Command | Port |
|---|---|---|---|---|
| 1 | Eureka Server | `backend/eureka-server` | `mvn spring-boot:run` *(Windows: `mvn.cmd spring-boot:run`)* | `8761` |
| 2 | API Gateway | `backend/api-gateway` | `mvn spring-boot:run` | `8081` |
| 3 | Auth Service | `backend/auth-service` | `mvn spring-boot:run` | `8082` |
| 4 | Faculty Service | `backend/faculty-service` | `mvn spring-boot:run` | `8083` |
| 5 | Student Service | `backend/student-service` | `mvn spring-boot:run` | `8084` |
| 6 | Attendance Service | `backend/attendance-service` | `mvn spring-boot:run` | `8085` |
| 7 | Face Service | `backend/face-service` | `mvn spring-boot:run` | `8086` |
| 8 | Device Service | `backend/device-service` | `mvn spring-boot:run` | `8087` |
| 9 | Location Service | `backend/location-service` | `mvn spring-boot:run` | `8088` |
| 10 | Fraud Service | `backend/fraud-service` | `mvn spring-boot:run` | `8089` |
| 11 | ML Service | `backend/ml-service` | `.venv\Scripts\python.exe -m uvicorn app.main:app --host 0.0.0.0 --port 8090` | `8090` |
| 12 | React Frontend | `frontend` | `npm run dev` | `3000` |

Once running, access:
- **Web Application:** `http://localhost:3000`
- **Eureka Dashboard:** `http://localhost:8761`
- **ML Health Check:** `http://localhost:8090/api/ml/health`

---

## 21. Testing

### Frontend Production Build
Verified cleanly on the current React 19 + Vite codebase (`npm.cmd run build` inside `frontend/`):

```bash
cd frontend
npm run build
```

### Backend Spring Boot Unit Tests
Each Spring Boot module includes a test suite configured with an H2 test profile (`src/test/java/.../*Tests.java`):

```bash
cd backend/<service-directory>
mvn test
```

*(Note: Individual `mvn test` execution uses each service's `application-test.properties` / H2 configuration. Run tests per microservice directory.)*

### Python ML Unit Tests

```bash
cd backend/ml-service
pytest tests/
```

### Cross-Service Regression & Hardening Suite
The repository also contains 21 end-to-end Python regression test modules in `tests/` (covering geolocation hardening, session lifecycle, RBAC authorization, biometric persistence, and zero auto-creation behavior) intended to run against live local services:

```bash
pytest tests/
```

---

## 22. Application Screenshots

No static UI screenshots are currently committed inside the repository. To display project visuals here for reviewers and recruiters, capture screenshots of the live application and save them under `docs/screenshots/`:

| Planned View | Recommended File Path |
|---|---|
| Public Landing Page | `docs/screenshots/landing-page.png` |
| Role-Based Login Page | `docs/screenshots/login.png` |
| Admin Dashboard & Fraud Monitoring | `docs/screenshots/admin-dashboard.png` |
| Faculty Live Session & QR Generator | `docs/screenshots/faculty-qr-session.png` |
| Student Multi-Step Verification Flow | `docs/screenshots/student-verification.png` |
| Collapsed / Expanded Sidebar View | `docs/screenshots/sidebar-navigation.png` |

---

## 23. Security Features

- **Password Security:** BCrypt encoding via Spring Security `PasswordEncoder`, forced password update (`mustChangePassword`) prior to dashboard/API access, and zero demo/default passwords in frontend code or `DataInitializer`.
- **Stateless JWT Verification & Role Isolation:** Independent signature verification in API services and FastAPI `get_current_user`, preventing role tampering or cross-student resource access (`verify_student_access`).
- **Cryptographic Tokens & Privacy-Preserving Identifiers:** Session QR tokens are SHA-256 hashed before storage; device signals are canonicalized and SHA-256 salted per student (`device_fingerprint_hash`) rather than exposing raw hardware signals.
- **Anti-Tampering Internal Signal Channel:** Verification statuses (`faceStatus`, `deviceStatus`, `locationStatus`) are accepted from peer microservices only when authenticated with `X-Service-Auth` and matched against the caller's JWT identity.
- **GPS Replay & Boundary Defenses:** Rejects missing, future (`> 60 s`), stale (`> 5 min`), or low-accuracy (`> 200 m`) GPS readings and enforces immutable faculty session coordinates.
- **Auditability:** Persists granular attempt trails in `attendance_verification_attempts`, `device_verification_attempts`, `location_verification_attempts`, `fraud_assessments`, `triggered_rules`, and `ml_attendance_features`.

---

## 24. Future Enhancements

- **Passive / Active Face Liveness Detection:** Integrate anti-spoofing models (e.g., MiniFASNet / blink or head-pose challenges) into `ml-service` to defend against printed photos and screen replays.
- **Polygon Campus Geofencing:** Upgrade radius checks in `location-service` with spatial polygon containment (e.g., JTS Topology Suite / MySQL Spatial types) for multi-building classrooms.
- **Impossible-Travel Velocity Checks:** Correlate consecutive `location_verification_attempts` timestamps and coordinates across sessions.
- **Automated ML Retraining Pipeline:** Periodically retrain `IsolationForest` on anonymized production records from `attendance_ml_db.ml_attendance_features` with precision/recall tracking against confirmed fraud labels.
- **Containerized Orchestration & Centralized Secrets:** Add Docker Compose / Kubernetes manifests and Vault/Spring Cloud Config integration for zero-manual-step deployment.

---

## 25. Author Information

- **Primary Author:** Yadesh ([@yadesh-coder](https://github.com/yadesh-coder))
- **Contributor:** [@Visothan](https://github.com/Visothan)
- **Repository:** https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection
- **License:** [MIT License](LICENSE)
