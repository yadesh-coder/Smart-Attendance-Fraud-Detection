# Interview & Live Demonstration Runbook

This runbook lets you deliver a clean, repeatable live demonstration during placement interviews or project evaluations using the **isolated `demo_` TiDB schemas** and **protected Cloudflare Quick Tunnel**—without starting 11 backend services manually.

---

## 1. Pre-Demo Preparation (1–2 Minutes)

1. Open **Windows PowerShell** inside the repository root.
2. Enable local script execution for this PowerShell window only:
   ```powershell
   Set-ExecutionPolicy -Scope Process Bypass
   ```
3. Load TiDB credentials and auto-generate ephemeral `JWT_SECRET` & `INTERNAL_SERVICE_SECRET` (hidden password prompt, never printed or written to disk):
   ```powershell
   .\scripts\demo-set-env.ps1 -SchemaPrefix demo_
   ```

*(The 8 isolated `demo_` schemas and 3 synthetic `@college.edu` accounts are already provisioned. Do **not** re-run `demo-provision.py --provision` unless setting up a fresh cluster.)*

---

## 2. Start the Protected Demo Stack

```powershell
.\demo-start.ps1 -SchemaPrefix demo_ -Profile tidb
```

What this automates in sequence:
1. Runs read-only `demo-provision.py --prefix demo_ --check-only` (refuses to start if isolated schemas are missing; never falls back to original TiDB).
2. Starts all 11 backend services bound strictly to `127.0.0.1` (`eureka-server` first, then 9 Java services, then `ml-service`).
3. Runs `check-health.ps1` (verifies `eureka-server` `UP`, `ml-service` + `ml-ready` `UP`, and `10/10` Eureka apps registered).
4. Builds the local same-origin frontend bundle into `%TEMP%\smart-attendance-demo\dist`.
5. Starts `scripts/demo-proxy.mjs` (`127.0.0.1:4173`, passcode-gated, biometric routes blocked `403` by default).
6. Opens an ephemeral Cloudflare Quick Tunnel and waits up to 60s for DNS resolution + protected HTTPS gate `HTTP 200`.

---

## 3. Retrieve Demo URL, Gate Passcode & Synthetic Accounts

Run locally when needed (keep values private during screen sharing if recording):

```powershell
# Temporary HTTPS URL
Get-Content "$env:TEMP\smart-attendance-demo\demo-url.txt"

# Ephemeral gate passcode
Get-Content "$env:TEMP\smart-attendance-demo\demo-gate-passcode.txt"

# Synthetic @college.edu demo accounts (Admin, Faculty, Student)
Get-Content "$env:TEMP\smart-attendance-demo\demo-credentials.txt"
```

Synthetic demo accounts:
- **Admin:** `admin.demo@college.edu`
- **Faculty:** `faculty.demo@college.edu` (`DEMO-CS101` — `Demo Systems Engineering`, Dept `DEMO`, Sem `1`, Sec `A`)
- **Student:** `student.demo@college.edu` (`DEMO-STU-001`, Dept `DEMO`, Sem `1`, Sec `A`)

---

## 4. Suggested 5-Minute Interview Walkthrough

1. **Public Preview First:** Open [https://smart-attendance-fraud-detection.pages.dev/](https://smart-attendance-fraud-detection.pages.dev/) to show the always-on landing page and honest offline notice on `/login` (explaining the card-free hybrid architecture).
2. **Protected Demo Gate:** Open the ephemeral `trycloudflare.com/login` URL, enter the gate passcode, and explain how all 11 backend services stay loopback-only (`127.0.0.1`) behind `scripts/demo-proxy.mjs`.
3. **Admin View (`admin.demo@college.edu`):** Walk through the Admin Control Center, Faculty/Student/Subject management, Settings, and Fraud Monitoring (noting the honest `Platform Health` indicator).
4. **Faculty View (`faculty.demo@college.edu`):** Show `My Subjects` (`CS101 | Demo Systems Engineering | DEMO | Semester 1 | Section A`), session creation flow (GPS anchor + dynamic QR + attendance code), Attendance History, and Fraud Alerts.
5. **Student View (`student.demo@college.edu`):** Show the clean isolated student dashboard (`DEMO-STU-001 · DEMO · Sem 1 · Sec A`), enrollment status, and profile parity.
6. **Health & Security Proof:** Run `.\check-health.ps1` in PowerShell to show `UP=3 | REGISTERED_UNVERIFIED=9 | STARTING=0 | DOWN=0`, and mention why `/api/student/face/**` and `/api/ml/**` return `403` by default (non-commercial InsightFace model licensing).

---

## 5. Stop Cleanly After the Interview

```powershell
.\demo-stop.ps1 -IncludeBackend
```

This stops only the tracked demo proxy, `cloudflared` tunnel, and 11 backend service PIDs, and deletes the ephemeral passcode/URL files—leaving unrelated applications, original TiDB records, and your `demo_` schemas intact.

---

## 6. Quick Troubleshooting

- **`PSSecurityException`:** Run `Set-ExecutionPolicy -Scope Process Bypass` first.
- **Duplicate startup error:** Run `.\demo-stop.ps1` (or `.\demo-stop.ps1 -IncludeBackend`) before launching a fresh session.
- **DNS warning after 60s:** Wait 15–30s and reload the `trycloudflare.com` URL in your browser; local ISP DNS occasionally propagates slowly for newly generated Quick Tunnel subdomains.
- **Biometric check returns `403`:** Expected under the default private demo configuration.
