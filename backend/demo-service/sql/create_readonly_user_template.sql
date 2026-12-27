-- =============================================================================
-- TEMPLATE ONLY — DO NOT EXECUTE AUTOMATICALLY
-- Dedicated least-privilege READ-ONLY database user for backend/demo-service/
--
-- TiDB Serverless v8.5.3 compatibility note:
--   Column-level GRANT SELECT (cols) is accepted by SHOW GRANTS in v8.5.3 but
--   causes runtime SELECT denials (errno 1142) on granted columns. Therefore,
--   this template uses sanitized SQL SECURITY DEFINER read-only views exposing
--   strictly non-sensitive columns, granting SELECT ONLY on those views.
--
-- Sensitive data excluded at the database layer:
--   - All original attendance_* schemas (zero grants)
--   - face_enrollments.template_reference (biometrics withheld)
--   - device_enrollments.device_fingerprint_hash (hashes withheld)
--   - attendance_sessions.{latitude, longitude, qr_token_hash, plaintext_qr_token}
--   - location_verification_attempts (entire table denied)
--
-- TiDB Serverless username note: prefix with <cluster_prefix>.<demo_ro_user>
-- Replace placeholders before executing manually as administrator.
-- =============================================================================

CREATE USER IF NOT EXISTS '<cluster_prefix>.<demo_ro_user>'@'%' IDENTIFIED BY '<strong_random_password>';

-- 1. Sanitized read-only views for tables containing sensitive columns
CREATE OR REPLACE SQL SECURITY DEFINER VIEW `demo_attendance_student_db`.`v_ro_face_enrollments` AS
  SELECT id, student_id, status, enrolled_at, updated_at
  FROM `demo_attendance_student_db`.`face_enrollments`;

CREATE OR REPLACE SQL SECURITY DEFINER VIEW `demo_attendance_student_db`.`v_ro_device_enrollments` AS
  SELECT id, student_id, status, enrolled_at, updated_at
  FROM `demo_attendance_student_db`.`device_enrollments`;

CREATE OR REPLACE SQL SECURITY DEFINER VIEW `demo_attendance_device_db`.`v_ro_device_enrollments` AS
  SELECT id, student_email, student_user_id, status, enrolled_at, updated_at
  FROM `demo_attendance_device_db`.`device_enrollments`;

CREATE OR REPLACE SQL SECURITY DEFINER VIEW `demo_attendance_db`.`v_ro_attendance_sessions` AS
  SELECT id, session_id, subject_id, subject_code, subject_name, faculty_user_id,
         session_date, start_time, end_time, status, allowed_radius_meters, created_at, updated_at
  FROM `demo_attendance_db`.`attendance_sessions`;

CREATE OR REPLACE SQL SECURITY DEFINER VIEW `demo_attendance_ml_db`.`v_ro_ml_attendance_features` AS
  SELECT attempt_id, feature_version, anomaly_score, anomaly_label
  FROM `demo_attendance_ml_db`.`ml_attendance_features`;

GRANT SELECT ON `demo_attendance_student_db`.`v_ro_face_enrollments` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_student_db`.`v_ro_device_enrollments` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_device_db`.`v_ro_device_enrollments` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_db`.`v_ro_attendance_sessions` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_ml_db`.`v_ro_ml_attendance_features` TO '<cluster_prefix>.<demo_ro_user>'@'%';

-- 2. Table-level SELECT ONLY on strictly non-sensitive demo_ tables
GRANT SELECT ON `demo_attendance_auth_db`.`users` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_faculty_db`.`departments` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_faculty_db`.`faculty` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_faculty_db`.`subjects` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_faculty_db`.`student_subject_assignments` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_faculty_db`.`admin_activities` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_faculty_db`.`system_settings` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_student_db`.`students` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_db`.`attendance_verification_attempts` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_db`.`attendance_records` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_fraud_db`.`fraud_assessments` TO '<cluster_prefix>.<demo_ro_user>'@'%';
GRANT SELECT ON `demo_attendance_fraud_db`.`triggered_rules` TO '<cluster_prefix>.<demo_ro_user>'@'%';

FLUSH PRIVILEGES;
