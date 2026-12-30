-- =============================================================================
-- Smart Attendance Cloud API
-- Additive Migration V4: Administrator Profile Phone Number
-- Target Schema: attendance_auth_db (or <prefix>attendance_auth_db)
--
-- SAFETY NOTES:
--   - Strictly additive and backward-compatible (nullable VARCHAR(20)).
--   - Matches faculty.phone and students.phone column definition.
--   - Preserves all existing account records, passwords, roles and statuses
--     (existing rows default to NULL).
--   - Pre-check before applying manually on TiDB/MySQL (since MySQL 8.0 does
--     not support ADD COLUMN IF NOT EXISTS):
--       SHOW COLUMNS FROM users LIKE 'phone';
--   - Grant note: app_rw_user already holds table-level SELECT, INSERT, UPDATE
--     on <prefix>attendance_auth_db.users, so no extra grant is required.
--   - Do NOT apply to prod_ without explicit approval and a fresh backup.
-- =============================================================================

ALTER TABLE users
    ADD COLUMN phone VARCHAR(20) NULL;
