-- =============================================================================
-- Smart Attendance Cloud API
-- Phase 5I.3 Additive Migration: Durable JWT Token Revocation
-- Target Schema: attendance_auth_db (or <prefix>attendance_auth_db)
--
-- SAFETY NOTES:
--   - Strictly additive and idempotent (CREATE TABLE IF NOT EXISTS).
--   - Stores ONLY SHA-256 hashes of JWT IDs (jti_hash), NEVER raw JWT tokens.
--   - Preserves individual-session logout across backend restarts.
--   - Password changes and account deactivations remain immediately enforced
--     via live pwdVer and account_status checks against users.
--   - Apply to p5i_ testing schema first. Do NOT apply to prod_ without approval.
-- =============================================================================

CREATE TABLE IF NOT EXISTS revoked_tokens (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    jti_hash VARCHAR(64) NOT NULL,
    user_id BIGINT NULL,
    expires_at DATETIME(6) NOT NULL,
    revoked_at DATETIME(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
    UNIQUE KEY uk_revoked_tokens_jti_hash (jti_hash),
    INDEX idx_revoked_tokens_expires_at (expires_at),
    INDEX idx_revoked_tokens_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
