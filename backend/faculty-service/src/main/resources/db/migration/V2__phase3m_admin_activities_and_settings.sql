-- =============================================================================
-- Smart Attendance Fraud Detection System
-- Phase 3M Migration: Admin Activities & Persistent System Settings
-- Target Schema: attendance_faculty_db (or <prefix>attendance_faculty_db)
--
-- SAFETY NOTES:
--   - Strictly additive and idempotent (CREATE TABLE IF NOT EXISTS / INSERT IGNORE).
--   - Does NOT alter, drop, or delete any existing tables or records.
--   - Tested ONLY in disposable p3m_ schemas first.
--   - Apply to original TiDB ONLY after explicit user approval.
-- =============================================================================

CREATE TABLE IF NOT EXISTS admin_activities (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    actor_user_id BIGINT NULL,
    actor_email VARCHAR(150) NOT NULL,
    actor_role VARCHAR(30) NOT NULL,
    action_type VARCHAR(80) NOT NULL,
    entity_type VARCHAR(60) NOT NULL,
    entity_id VARCHAR(120) NULL,
    description VARCHAR(500) NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    INDEX idx_admin_activities_created_at (created_at),
    INDEX idx_admin_activities_entity (entity_type, entity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS system_settings (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    setting_key VARCHAR(100) NOT NULL,
    setting_value VARCHAR(500) NOT NULL,
    updated_by VARCHAR(150) NULL,
    updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    version BIGINT NOT NULL DEFAULT 0,
    UNIQUE KEY uk_system_settings_key (setting_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO system_settings (setting_key, setting_value, updated_by, version) VALUES
    ('geoFencingRadiusMeters', '50', 'system', 0),
    ('faceRecognitionThreshold', '0.82', 'system', 0),
    ('qrCodeValiditySeconds', '30', 'system', 0),
    ('requireDeviceVerification', 'true', 'system', 0),
    ('allowProxyAppeal', 'true', 'system', 0),
    ('notifyOnCriticalFraud', 'true', 'system', 0);
