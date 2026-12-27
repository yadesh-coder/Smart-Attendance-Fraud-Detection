# API Overview

All browser requests enter through **API Gateway (`http://127.0.0.1:8081`)** (or same-origin `/api/**` through `scripts/demo-proxy.mjs`). `discovery.locator.enabled` is set to `false`; only the explicit routes in `backend/api-gateway/src/main/resources/application.yml` are exposed.

Authenticated endpoints require `Authorization: Bearer <jwt>`. Internal endpoints additionally require the shared `X-Service-Auth` header and are **blocked (`HTTP 403`)** by `scripts/demo-proxy.mjs`.

---

## 1. Auth Service (`8082` · `/api/auth`)

| Method / Prefix | Access | Purpose |
|---|---|---|
| `POST /api/auth/login` | Public | Authenticate institutional email/username + BCrypt password; returns JWT and user summary |
| `POST /api/auth/logout` | Authenticated | Sign out current session |
| `GET /api/auth/me` | Authenticated | Return current authenticated user claims |
| `PUT /api/auth/password` | Authenticated | Change password (clears `mustChangePassword` flag and refreshes JWT) |

---

## 2. Faculty & Admin Governance (`8083`)

| Prefix | Role | Purpose |
|---|---|---|
| `/api/departments` | Public / Admin | List departments; Admin creates/updates/deletes |
| `/api/admin` | `ADMIN` | Dashboard metrics, administrative activity logs, persistent system settings |
| `/api/admin/faculty` | `ADMIN` | Faculty account provisioning, lookup, update, deactivation |
| `/api/faculty/profile` | `FACULTY` | Authenticated faculty profile |
| `/api/faculty/subjects` | `FACULTY` / `ADMIN` | Create, view, update, delete subjects and assign/remove students |
| `/api/faculty/fraud-alerts` | `FACULTY` | Fraud alerts scoped to the faculty member's subjects |
| `/api/faculty/analytics` | `FACULTY` | Subject-level attendance analytics |
| `/api/subjects/**` | Authenticated | Shared subject metadata lookup |
| `/api/faculty/internal/**` | Internal (`X-Service-Auth`) | Subject and faculty name lookup (**blocked by demo proxy**) |

---

## 3. Student Service (`8084`)

| Prefix | Role | Purpose |
|---|---|---|
| `/api/student/profile` | `STUDENT` | Authenticated student profile (consistent `department`, `semester`, `section`, enrollment state) |
| `/api/student/enrollment/**` | `STUDENT` (read) / Internal | Enrollment status lookup; direct student write access to `/enrollment/{face,device}` and `/stored-template` is blocked |
| `/api/faculty/students/**` | `FACULTY` / `ADMIN` | Student CRUD, roster view, device reset approval |
| `/api/student/internal/**` | Internal (`X-Service-Auth`) | Eligible cohort lookup (`/eligible-students`) & enrollment storage (**blocked by demo proxy**) |

---

## 4. Attendance Service (`8085`)

| Prefix | Role | Purpose |
|---|---|---|
| `/api/faculty/attendance/**` | `FACULTY` / `ADMIN` | Create, start, inspect, close sessions; generate QR tokens; fetch live rosters & batched attendance reports |
| `/api/student/attendance/**` | `STUDENT` | List live eligible sessions (plaintext QR tokens stripped), verify QR/manual code, view attendance history & details |
| `/api/verification/**` | Authenticated | Verification attempt status summary |
| `/api/attendance/internal/**` | Internal (`X-Service-Auth`) | Authoritative verification signal ingestion from `face`, `device`, and `location` services (**blocked by demo proxy**) |

---

## 5. Verification Services (`8086`–`8088`)

| Service | Prefix | Access | Purpose |
|---|---|---|---|
| `face-service` (`8086`) | `/api/student/face/**` | `STUDENT` (loopback) | `POST /enroll` (multipart or JSON) and `POST /verify`; **blocked (`403`) by default in `scripts/demo-proxy.mjs`** |
| `device-service` (`8087`) | `/api/student/device/**` | `STUDENT` | `POST /enroll` and `POST /verify` using SHA-256 per-student device fingerprints |
| `location-service` (`8088`) | `/api/student/location/**` | `STUDENT` | `POST /verify` using Haversine distance, accuracy bounds, and timestamp freshness checks |

---

## 6. Fraud & ML Services (`8089`–`8090`)

| Service | Prefix | Access | Purpose |
|---|---|---|---|
| `fraud-service` (`8089`) | `/api/fraud/**` | `FACULTY` / `ADMIN` (read) | Assessment & triggered-rule inspection (faculty ownership enforced) |
| `fraud-service` (`8089`) | `POST /api/fraud/evaluate` | Internal (`X-Service-Auth`) | Execute `R1`–`R9` + persist assessment & ML anomaly fields (**blocked by demo proxy**) |
| `ml-service` (`8090`) | `GET /api/ml/health`, `GET /api/ml/ready` | Internal / health check | Liveness and model+database readiness probes (**blocked via public demo proxy**) |
| `ml-service` (`8090`) | `POST /api/ml/face/**` | Internal / authorized | 512-D ArcFace embedding extraction (**blocked by demo proxy**) |
| `ml-service` (`8090`) | `POST /api/ml/features/**`, `POST /api/ml/predict` | Internal / authorized | Feature generation and `IsolationForest` anomaly prediction (**blocked by demo proxy**) |

---

## 7. Blocked Paths on the Public Demo Proxy

`scripts/demo-proxy.mjs` enforces `HTTP 403` regardless of passcode authentication on:
- `/api/attendance/internal/**`
- `/api/faculty/internal/**`
- `/api/student/internal/**`
- `/api/fraud/evaluate`
- `/api/student/enrollment/face/**`
- `/api/student/enrollment/device/**`
- `/api/ml/**`
- `/actuator/**`, `/eureka/**`
- `/api/student/face/**` *(blocked by default; opt-in only via `-AllowBiometric`)*
