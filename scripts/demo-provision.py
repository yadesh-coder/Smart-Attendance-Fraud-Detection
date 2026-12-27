#!/usr/bin/env python3
"""
Isolated demonstration database verification and provisioning helper.

Modes:
  --check-only
      Read-only TLS preflight check verifying that ALL 8 <prefix>attendance_*
      schemas and ALL 19 expected tables (plus post-Step-3B ML anomaly columns)
      exist. Refuses empty/unsafe prefixes and never falls back to original DB.

  --provision --confirm-create-schemas
      Creates ONLY isolated <prefix>attendance_* schemas and empty table
      structures from scripts/demo-schema-ddl.sql, seeds the 6 approved
      system_settings defaults, and inserts strictly synthetic demo records
      (department, subject, admin/faculty/student accounts with randomly
      generated BCrypt passwords saved outside Git).
      NEVER copies original accounts, passwords, biometric templates, or GPS.
"""
import argparse
import glob
import os
import re
import secrets
import string
import subprocess
import sys
import tempfile
from pathlib import Path

EXPECTED_TABLES = {
    "attendance_auth_db": ["users"],
    "attendance_faculty_db": [
        "admin_activities",
        "departments",
        "faculty",
        "student_subject_assignments",
        "subjects",
        "system_settings",
    ],
    "attendance_student_db": ["device_enrollments", "face_enrollments", "students"],
    "attendance_db": [
        "attendance_records",
        "attendance_sessions",
        "attendance_verification_attempts",
    ],
    "attendance_device_db": ["device_enrollments", "device_verification_attempts"],
    "attendance_location_db": ["location_verification_attempts"],
    "attendance_fraud_db": ["fraud_assessments", "triggered_rules"],
    "attendance_ml_db": ["ml_attendance_features"],
}

DEFAULT_SETTINGS = [
    ("geoFencingRadiusMeters", "50", "system", 0),
    ("faceRecognitionThreshold", "0.82", "system", 0),
    ("qrCodeValiditySeconds", "30", "system", 0),
    ("requireDeviceVerification", "true", "system", 0),
    ("allowProxyAppeal", "true", "system", 0),
    ("notifyOnCriticalFraud", "true", "system", 0),
]

PREFIX_RE = re.compile(r"^[a-zA-Z][a-zA-Z0-9]*_$")


def validate_prefix(prefix: str) -> str:
    p = (prefix or "").strip()
    if not PREFIX_RE.match(p):
        print(
            "ERROR: Refusing unsafe or empty schema prefix. "
            "Must match ^[a-zA-Z][a-zA-Z0-9]*_$ (e.g. demo_). "
            "Never targets original unprefixed schemas.",
            file=sys.stderr,
        )
        sys.exit(2)
    return p


def connect_tidb():
    import mysql.connector

    host = os.environ.get("DB_HOST") or os.environ.get("MYSQL_HOST")
    port = int(os.environ.get("DB_PORT") or os.environ.get("MYSQL_PORT") or "4000")
    user = os.environ.get("DB_USERNAME") or os.environ.get("MYSQL_USER")
    password = os.environ.get("DB_PASSWORD") or os.environ.get("MYSQL_PASSWORD")
    ssl_ca = os.environ.get("DB_SSL_CA") or os.environ.get("MYSQL_SSL_CA")

    missing = [
        name
        for name, val in [
            ("DB_HOST", host),
            ("DB_USERNAME", user),
            ("DB_PASSWORD", password),
            ("DB_SSL_CA", ssl_ca),
        ]
        if not val
    ]
    if missing:
        print(f"ERROR: Missing required DB env var(s): {', '.join(missing)}", file=sys.stderr)
        sys.exit(2)

    if not os.path.isabs(ssl_ca) or not os.path.isfile(ssl_ca):
        print(f"ERROR: DB_SSL_CA must be an existing absolute file path: {ssl_ca}", file=sys.stderr)
        sys.exit(2)

    return mysql.connector.connect(
        host=host,
        port=port,
        user=user,
        password=password,
        ssl_ca=ssl_ca,
        ssl_verify_cert=True,
        ssl_verify_identity=True,
        connection_timeout=15,
    )


def check_isolated_schemas(prefix: str) -> int:
    conn = connect_tidb()
    try:
        cur = conn.cursor()
        cur.execute("SHOW DATABASES")
        existing_dbs = {row[0] for row in cur.fetchall()}

        missing_dbs = []
        missing_tables = []
        for base_db, tables in EXPECTED_TABLES.items():
            full_db = f"{prefix}{base_db}"
            if full_db not in existing_dbs:
                missing_dbs.append(full_db)
                continue
            cur.execute(f"SHOW TABLES FROM `{full_db}`")
            existing_tables = {row[0] for row in cur.fetchall()}
            for t in tables:
                if t not in existing_tables:
                    missing_tables.append(f"{full_db}.{t}")

        missing_cols = []
        fraud_db = f"{prefix}attendance_fraud_db"
        if fraud_db in existing_dbs and f"{fraud_db}.fraud_assessments" not in missing_tables:
            cur.execute(f"SHOW COLUMNS FROM `{fraud_db}`.`fraud_assessments`")
            cols = {row[0] for row in cur.fetchall()}
            for col in ("ml_anomaly_score", "ml_anomaly_label"):
                if col not in cols:
                    missing_cols.append(f"{fraud_db}.fraud_assessments.{col}")

        if missing_dbs or missing_tables or missing_cols:
            print(f"SCHEMA_CHECK_FAILED prefix={prefix}", file=sys.stderr)
            if missing_dbs:
                print(f"  Missing schemas ({len(missing_dbs)}): {', '.join(missing_dbs)}", file=sys.stderr)
            if missing_tables:
                print(f"  Missing tables ({len(missing_tables)}): {', '.join(missing_tables)}", file=sys.stderr)
            if missing_cols:
                print(f"  Missing columns ({len(missing_cols)}): {', '.join(missing_cols)}", file=sys.stderr)
            print("  Refusing to start. Never falls back to original TiDB schemas.", file=sys.stderr)
            return 1

        print(f"SCHEMA_CHECK_OK prefix={prefix} schemas={len(EXPECTED_TABLES)} tables=19 ml_columns=OK")
        return 0
    finally:
        conn.close()


def gen_password(length: int = 16) -> str:
    alphabet = string.ascii_letters + string.digits
    return "".join(secrets.choice(alphabet) for _ in range(length))


def bcrypt_hash(plaintext: str) -> str:
    # Try Python bcrypt if already installed (no auto-install)
    try:
        import bcrypt  # type: ignore

        return bcrypt.hashpw(plaintext.encode("utf-8"), bcrypt.gensalt(rounds=10)).decode("utf-8")
    except ImportError:
        pass

    # Fallback: use existing local Maven spring-security-crypto JAR (zero new dependencies)
    m2 = Path.home() / ".m2" / "repository"
    sec_jars = sorted(glob.glob(str(m2 / "org/springframework/security/spring-security-crypto/**/spring-security-crypto-*.jar"), recursive=True))
    log_jars = sorted(glob.glob(str(m2 / "commons-logging/commons-logging/**/commons-logging-*.jar"), recursive=True))
    if not sec_jars:
        raise RuntimeError(
            "Neither Python 'bcrypt' nor local Maven 'spring-security-crypto' JAR is available to hash synthetic demo passwords."
        )
    cp = os.pathsep.join([sec_jars[-1]] + ([log_jars[-1]] if log_jars else []))
    code = (
        "import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;"
        "var enc = new BCryptPasswordEncoder(10);"
        "var pw = System.getenv(\"DEMO_PW_TO_HASH\");"
        "System.out.print(enc.encode(pw));"
    )
    env = os.environ.copy()
    env["DEMO_PW_TO_HASH"] = plaintext
    proc = subprocess.run(
        ["jshell", "--class-path", cp, "-s", "-"],
        input=code + "\n/exit\n",
        text=True,
        capture_output=True,
        env=env,
        timeout=30,
    )
    out = proc.stdout.strip()
    if proc.returncode != 0 or not out.startswith("$2"):
        raise RuntimeError("Failed to generate BCrypt hash via local spring-security-crypto JAR.")
    return out


def provision_isolated_schemas(prefix: str, confirm: bool) -> int:
    if not confirm:
        print(
            "ERROR: --provision requires explicit --confirm-create-schemas flag. "
            "No cloud database schemas were created or modified.",
            file=sys.stderr,
        )
        return 2

    ddl_path = Path(__file__).resolve().parent / "demo-schema-ddl.sql"
    if not ddl_path.is_file():
        print(f"ERROR: DDL template not found: {ddl_path}", file=sys.stderr)
        return 2

    raw_sql = ddl_path.read_text(encoding="utf-8").replace("__PREFIX__", prefix)
    statements = [s.strip() for s in raw_sql.split(";") if s.strip()]

    # Generate synthetic credentials (NEVER printed to console, saved outside Git)
    accounts = [
        ("ADMIN", "Demo Administrator", "admin.demo@college.edu", gen_password()),
        ("FACULTY", "Demo Faculty", "faculty.demo@college.edu", gen_password()),
        ("STUDENT", "Demo Student", "student.demo@college.edu", gen_password()),
    ]
    hashes = {email: bcrypt_hash(pw) for _, _, email, pw in accounts}

    conn = connect_tidb()
    try:
        cur = conn.cursor()
        for stmt in statements:
            cur.execute(stmt)

        # Seed default system settings
        fac_db = f"{prefix}attendance_faculty_db"
        auth_db = f"{prefix}attendance_auth_db"
        stu_db = f"{prefix}attendance_student_db"

        for k, v, upd_by, ver in DEFAULT_SETTINGS:
            cur.execute(
                f"INSERT IGNORE INTO `{fac_db}`.`system_settings` "
                "(setting_key, setting_value, updated_by, version) VALUES (%s, %s, %s, %s)",
                (k, v, upd_by, ver),
            )

        # Seed synthetic demo users (no original credentials copied)
        user_ids = {}
        for role, name, email, _ in accounts:
            cur.execute(f"SELECT id FROM `{auth_db}`.`users` WHERE email = %s", (email,))
            row = cur.fetchone()
            if row:
                user_ids[email] = row[0]
            else:
                cur.execute(
                    f"INSERT INTO `{auth_db}`.`users` "
                    "(account_status, created_at, email, name, password_hash, role, updated_at, must_change_password) "
                    "VALUES ('ACTIVE', UTC_TIMESTAMP(6), %s, %s, %s, %s, UTC_TIMESTAMP(6), 0)",
                    (email, name, hashes[email], role),
                )
                user_ids[email] = cur.lastrowid

        # Seed synthetic department, faculty profile, subject, student profile, assignment
        cur.execute(
            f"INSERT IGNORE INTO `{fac_db}`.`departments` (name, code) VALUES ('Demo Computing', 'DEMO')"
        )
        cur.execute(
            f"SELECT id FROM `{fac_db}`.`faculty` WHERE email = %s", ("faculty.demo@college.edu",)
        )
        if not cur.fetchone():
            cur.execute(
                f"INSERT INTO `{fac_db}`.`faculty` "
                "(created_at, department, designation, email, employee_id, full_name, phone, status, updated_at, user_id) "
                "VALUES (UTC_TIMESTAMP(6), 'DEMO', 'Lecturer', 'faculty.demo@college.edu', 'DEMO-FAC-001', 'Demo Faculty', NULL, 'ACTIVE', UTC_TIMESTAMP(6), %s)",
                (user_ids["faculty.demo@college.edu"],),
            )
        cur.execute(
            f"SELECT id FROM `{fac_db}`.`subjects` WHERE subject_id = 'DEMO-CS101'"
        )
        if not cur.fetchone():
            cur.execute(
                f"INSERT INTO `{fac_db}`.`subjects` "
                "(academic_year, course, created_at, department, faculty_user_id, section, semester, status, subject_code, subject_id, subject_name, updated_at) "
                "VALUES ('2026', 'B.Tech', UTC_TIMESTAMP(6), 'DEMO', %s, 'A', '1', 'ACTIVE', 'CS101', 'DEMO-CS101', 'Demo Systems Engineering', UTC_TIMESTAMP(6))",
                (user_ids["faculty.demo@college.edu"],),
            )
        cur.execute(
            f"SELECT id FROM `{stu_db}`.`students` WHERE email = %s", ("student.demo@college.edu",)
        )
        if not cur.fetchone():
            cur.execute(
                f"INSERT INTO `{stu_db}`.`students` "
                "(course, created_at, department, email, enrollment_status, full_name, phone, section, status, student_id, updated_at, user_id, academic_year) "
                "VALUES ('B.Tech', UTC_TIMESTAMP(6), 'DEMO', 'student.demo@college.edu', 'PENDING', 'Demo Student', NULL, 'A', 'ACTIVE', 'DEMO-STU-001', UTC_TIMESTAMP(6), %s, '1')",
                (user_ids["student.demo@college.edu"],),
            )
        cur.execute(
            f"INSERT IGNORE INTO `{fac_db}`.`student_subject_assignments` "
            "(subject_id, student_user_id, status) VALUES ('DEMO-CS101', %s, 'ACTIVE')",
            (user_ids["student.demo@college.edu"],),
        )
        conn.commit()
    finally:
        conn.close()

    # Save generated synthetic credentials outside Git (never printed to stdout)
    cred_dir = Path(tempfile.gettempdir()) / "smart-attendance-demo"
    cred_dir.mkdir(parents=True, exist_ok=True)
    cred_file = cred_dir / "demo-credentials.txt"
    lines = [
        f"# Synthetic Smart Attendance Demo Credentials (prefix: {prefix})",
        "# Generated locally; NEVER commit or share publicly.",
        "",
    ]
    for role, name, email, pw in accounts:
        lines.append(f"{role}: {email} | {pw}")
    cred_file.write_text("\n".join(lines) + "\n", encoding="utf-8")

    print(f"PROVISION_OK prefix={prefix} schemas=8 tables=19 synthetic_accounts=3")
    print(f"Credentials saved outside Git (NOT printed): {cred_file}")
    return check_isolated_schemas(prefix)


def main() -> int:
    parser = argparse.ArgumentParser(description="Verify or provision isolated Smart Attendance demo schemas.")
    parser.add_argument("--prefix", default=os.environ.get("DB_SCHEMA_PREFIX", "demo_"), help="Isolated schema prefix ending in '_' (e.g. demo_)")
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--check-only", action="store_true", help="Read-only preflight check (does not modify DB).")
    group.add_argument("--provision", action="store_true", help="Create isolated demo schemas and synthetic seed records.")
    parser.add_argument("--confirm-create-schemas", action="store_true", help="Explicit confirmation required for --provision.")
    args = parser.parse_args()

    prefix = validate_prefix(args.prefix)
    if args.check_only:
        return check_isolated_schemas(prefix)
    return provision_isolated_schemas(prefix, args.confirm_create_schemas)


if __name__ == "__main__":
    raise SystemExit(main())
