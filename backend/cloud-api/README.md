# cloud-api (Persistent Cloud Backend Foundation)

Lightweight, persistent **Spring Boot 3.3.5 + Spring JDBC** backend targeting the isolated `prod_attendance_*` TiDB Cloud schemas (Java 17 bytecode, zero Hibernate/JPA, zero Eureka, zero OpenCV/ML binaries).

## Current Scope (Foundation)
- Strict `prod_` schema isolation and TLS `VERIFY_IDENTITY` (`HikariCP maxPoolSize=3`, `minIdle=0`, `ddl-auto=none` equivalent — zero automatic DDL/reseeding)
- Database-backed authentication (`POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me`, `PUT /api/auth/password`)
- Mandatory first-login password change enforcement (`must_change_password=1` → `403 PASSWORD_CHANGE_REQUIRED`)
- Immediate JWT invalidation on password change (keyed `pwdVer` claim), account deactivation (live status check), and logout (`jti` revocation)
- Production-scoped JWT issuer/audience (rejects `demo-service` tokens)
- Correlation IDs (`X-Request-Id`), login rate limiting, append-only audit logging (`admin_activities`), structured JSON errors, and `/api/health` + `/api/ready`

## Scheduled Next Modules
`admin`, `faculty`, `student`, `attendance`, `device`, `location`, `face`, `fraud`, and `ml` packages are intentionally reserved for subsequent phases and do not expose mock or stubbed endpoints.

## Build & Test
```bash
mvn test
mvn package -DskipTests
```
