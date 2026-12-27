# Smart Attendance — Lightweight Cloud Demo Service (`backend/demo-service`)

Standalone, read-only **Spring Boot 3.3.5 + Spring JDBC** API designed to run inside a single `512 MB RAM / 1 vCPU` container (e.g., Railway Free) so recruiters can explore Student, Faculty, and Admin dashboards while the full 11-service local stack is offline.

## Key Design Decisions
- **Spring JDBC (`JdbcTemplate`) instead of JPA/Hibernate** — minimal fat JAR, lower RSS, faster cold start.
- **No Eureka, Gateway, OpenCV, InsightFace, Python ML, Redis, or schedulers.**
- **Strict isolation:** Fails startup unless `DB_SCHEMA_PREFIX=demo_` and `DB_SSL_MODE=VERIFY_IDENTITY`. Never accesses original `attendance_*` schemas.
- **Independent JWT:** Requires `DEMO_JWT_SECRET` (≥32 bytes) with dedicated `iss`/`aud` claims (`smart-attendance-demo` / `smart-attendance-cloud-demo`).
- **Read-only by construction:** HikariCP `readOnly=true`, `maximumPoolSize=2`, `minimumIdle=0` (serverless sleep compatible), column-level least-privilege SQL template in `sql/create_readonly_user_template.sql`.
- **Disabled features return honest errors:** `503 DEMO_FEATURE_UNAVAILABLE` (face, ML, GPS, device, QR/live check-in) and `403 DEMO_READ_ONLY` (all mutations).

## Required Environment Variables (Placeholders Only)
See `.env.example`:
- `PORT` (default `8080`)
- `DB_SCHEMA_PREFIX=demo_`
- `DB_HOST`, `DB_PORT`, `DB_USERNAME`, `DB_PASSWORD`, `DB_SSL_MODE=VERIFY_IDENTITY`
- `DEMO_JWT_SECRET` (≥32 random bytes, unique to cloud demo)
- `CORS_ALLOWED_ORIGINS` (e.g., `https://smart-attendance-fraud-detection.pages.dev`)

## Local Build & Test
```powershell
cd backend\demo-service
mvn test
mvn clean package -DskipTests
```

## Safe Future Railway Deployment (Not Executed in Phase 4I)
1. Provision the least-privilege read-only TiDB user manually using `sql/create_readonly_user_template.sql` (replace placeholders).
2. Create a Railway service pointing at root directory `backend/demo-service` (uses `Dockerfile`).
3. Set all environment variables above in Railway service settings (no secrets in Git).
4. Verify `GET /api/health` (`200`) and `GET /api/ready` (`200` with `database: UP`).
5. Update Cloudflare Pages env vars to `VITE_BACKEND_MODE=cloud_demo`, `VITE_DEMO_MODE=false`, and `VITE_API_BASE_URL=https://<your-railway-domain>`.
