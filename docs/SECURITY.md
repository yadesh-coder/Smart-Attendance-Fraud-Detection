# Security Architecture & Controls

This document summarizes the implemented security controls, trust boundaries, privacy protections, and known licensing/deployment restrictions in the **Smart Attendance Fraud Detection System**.

---

## 1. Authentication & Authorization

- **Stateless JWT (`JJWT 0.12.6` / `PyJWT`):**
  - Users authenticate at `POST /api/auth/login` using institutional email/username and BCrypt-verified passwords.
  - `JWT_SECRET` is configured via environment variable across all 9 JWT-validating services (minimum 32 UTF-8 bytes, fail-closed when missing or invalid, no hardcoded production fallback).
  - Tokens carry `userId`, subject email, server-authoritative `role` (`ADMIN`, `FACULTY`, `STUDENT`), and `mustChangePassword`.
- **Mandatory First-Login Password Change:** When `mustChangePassword` is `true`, Java and FastAPI security guards reject protected API calls (`HTTP 403`) until `PUT /api/auth/password` updates credentials.
- **Role-Based Access Control (RBAC):**
  - Backend endpoints enforce route- and method-level authorization; roles are never trusted from client request bodies.
  - Frontend `ProtectedRoute` and `RoleRoute` enforce UI navigation boundaries (backed by server-side enforcement).
  - Student endpoints verify resource ownership; faculty fraud alert and session endpoints verify faculty subject ownership.
- **Strict Institutional Email Policy:** Account creation and login enforce `@college.edu` email formatting with no demo-account bypasses.

---

## 2. Internal Service-to-Service Trust (`X-Service-Auth`)

- Verification microservices (`face-service`, `device-service`, `location-service`) report results directly to `attendance-service` (`POST /api/attendance/internal/verification-signals`) using a shared `INTERNAL_SERVICE_SECRET` verified in constant time.
- Frontend clients cannot forge `qrStatus`, `faceStatus`, `deviceStatus`, or `locationStatus` values.
- `POST /api/fraud/evaluate` and `/api/student/internal/enrollment/**` require `X-Service-Auth`.
- Direct student write access to `/api/student/enrollment/{face,device}`, `/stored-template`, and `/api/ml/face/verify` is blocked.
- Classroom latitude/longitude are stripped from student-facing session lookup responses (`/by-code`), and plaintext QR tokens are never exposed in student live-session endpoints.

---

## 3. Multi-Signal Anti-Spoofing Controls

| Signal | Controls Implemented |
|---|---|
| **QR / Manual Code** | Session-bound `QR_<UUID>` tokens stored as SHA-256 digests (`qr_token_hash`), expiration timestamps, automatic session expiry & closure. |
| **Biometric Face** | Single-face enforcement (`0` faces → `FACE_NOT_DETECTED`, `>1` → `MULTIPLE_FACES_DETECTED`), cosine similarity threshold `0.82`, explicit `SERVICE_UNAVAILABLE` on ML outage. |
| **GPS Geofence** | Bounds validation, non-null accuracy `<= 200 m`, timestamp freshness window (`-60 s` to `+300 s`), Haversine distance against authoritative faculty coordinates, retryable `LOCATION_UNCERTAIN` handling near radius boundaries. |
| **Device Binding** | Per-student salted SHA-256 hash (`device_fingerprint_hash`), raw hashes withheld from clients, cross-account sharing rejected (`409 Conflict`), silent overwrite blocked until faculty approves reset. |

---

## 4. Hybrid Demo & Public Preview Protections

- **Public Cloudflare Pages Frontend:** Static assets only; `VITE_BACKEND_MODE=public`, `VITE_DEMO_MODE=false`, `VITE_API_BASE_URL` blank. Never embeds credentials, never simulates logins, and honestly reports `503` backend unavailability.
- **Loopback-Only Backend:** `start-local.ps1` binds all 11 services strictly to `127.0.0.1` (`SERVER_ADDRESS=127.0.0.1`, `--host 127.0.0.1`).
- **Protected Reverse Proxy (`scripts/demo-proxy.mjs`):**
  - Requires an ephemeral HTTP-only `Secure; SameSite=Lax` passcode cookie before serving the app or forwarding approved `/api/**` calls.
  - Enforces a strict `Host` allowlist (`127.0.0.1`, `localhost`, `*.trycloudflare.com`).
  - Strips the `Origin` header **only** when `originHost === reqHost` (same-origin tunnel requests); cross-origin requests remain forwarded and rejected with `HTTP 403`.
  - Unconditionally returns `HTTP 403` for `/api/*/internal/**`, `/api/fraud/evaluate`, `/api/student/enrollment/{face,device}`, `/api/ml/**`, `/actuator/**`, and `/eureka/**`.
  - **Biometric privacy default:** Blocks `/api/student/face/**` with `HTTP 403` unless explicitly enabled via `-AllowBiometric`.
  - Never logs secrets, passwords, cookies, JWTs, biometric payloads, or raw GPS coordinates.
- **Gateway Tightening:** `discovery.locator.enabled: false` prevents unmapped Eureka service proxy paths.

---

## 5. Database & Credential Hygiene

- **TiDB TLS:** `sslMode=VERIFY_IDENTITY`, `enabledTLSProtocols=TLSv1.2,TLSv1.3`, `allowPublicKeyRetrieval=false`, `ddl-auto=none`, and `serverTimezone=UTC`.
- **Isolated Demo Schemas:** `demo-provision.py` and `demo-start.ps1` enforce `^[a-zA-Z][a-zA-Z0-9]*_$` and run a read-only preflight check before starting backend services. They **never** fall back to unprefixed original schemas and never copy original records, credentials, biometrics, or GPS history.
- **Repository Exclusions (`.gitignore`):** Real `.env` files, `*.bak*`, `*.db`, `scratch/`, `dist/`, `target/`, `node_modules/`, `.venv/`, and `.vite/` are excluded. Only placeholder templates (`frontend/.env.example`, `frontend/.env.production.example`) are tracked.

---

## 6. Known Security & Licensing Limitations

- **Biometric model license:** InsightFace `buffalo_sc` pretrained weights (`det_500m.onnx`, `w600k_mbf.onnx`) are restricted to **non-commercial research and academic use** and are excluded from Git. Biometric endpoints remain blocked by default in the demo proxy.
- **No face liveness / anti-spoofing model yet:** Defending against printed photos or screen replays is listed as a future improvement.
- **No centralized secret manager:** Local demos rely on process-only PowerShell environment variables loaded via `scripts/demo-set-env.ps1`.
- **Non-Actuator Java services:** 9 Java services do not expose `/actuator/health`; `check-health.ps1` reports them honestly as `REGISTERED BUT UNVERIFIED` rather than `UP`.
