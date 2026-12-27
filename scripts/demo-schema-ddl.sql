-- Smart Attendance Fraud Detection System
-- Isolated Demonstration Schema DDL Template (STRUCTURE ONLY - NO DATA, NO CREDENTIALS)
-- Replace __PREFIX__ with a validated non-empty prefix ending in underscore (e.g. demo_).
-- NEVER run with an empty prefix against production/original TiDB schemas.

-- Schema: __PREFIX__attendance_auth_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_auth_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_auth_db;

CREATE TABLE IF NOT EXISTS `users` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `account_status` enum('ACTIVE','INACTIVE') COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `email` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  `name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `password_hash` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `role` enum('ADMIN','FACULTY','STUDENT') COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `must_change_password` bit(1) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK6dotkott2kjsp8vw4d0m25fb7` (`email`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Schema: __PREFIX__attendance_faculty_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_faculty_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_faculty_db;

CREATE TABLE IF NOT EXISTS `admin_activities` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `actor_user_id` bigint DEFAULT NULL,
  `actor_email` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  `actor_role` varchar(30) COLLATE utf8mb4_unicode_ci NOT NULL,
  `action_type` varchar(80) COLLATE utf8mb4_unicode_ci NOT NULL,
  `entity_type` varchar(60) COLLATE utf8mb4_unicode_ci NOT NULL,
  `entity_id` varchar(120) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `description` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_admin_activities_created_at` (`created_at`),
  KEY `idx_admin_activities_entity` (`entity_type`,`entity_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `departments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `name` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  `code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `name` (`name`),
  UNIQUE KEY `code` (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `faculty` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `department` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `designation` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `email` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  `employee_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `full_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `user_id` bigint NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKeivw7fxg6ss3qdh80ew3ol3u9` (`email`),
  UNIQUE KEY `UKampa1e06lnexbipr83hut0t5g` (`employee_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `student_subject_assignments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `subject_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `student_user_id` bigint NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ACTIVE',
  `assigned_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_subject_student` (`subject_id`,`student_user_id`),
  UNIQUE KEY `UKh8rhv2ea7kyrgyals61an5sit` (`subject_id`,`student_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `subjects` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `academic_year` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `course` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `created_at` datetime(6) NOT NULL,
  `department` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `faculty_user_id` bigint NOT NULL,
  `section` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `semester` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `subject_code` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `subject_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `subject_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK1kdylusf76wnal2ebsy4po4v7` (`subject_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `system_settings` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `setting_key` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `setting_value` varchar(500) COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_by` varchar(150) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `updated_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `version` bigint NOT NULL DEFAULT '0',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_system_settings_key` (`setting_key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Schema: __PREFIX__attendance_student_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_student_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_student_db;

CREATE TABLE IF NOT EXISTS `device_enrollments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `device_fingerprint_hash` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `device_label` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `enrolled_at` datetime(6) DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `student_id` bigint NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `face_enrollments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `enrolled_at` datetime(6) DEFAULT NULL,
  `model_version` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `student_id` bigint NOT NULL,
  `template_reference` longtext COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `students` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `course` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `department` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `email` varchar(150) COLLATE utf8mb4_unicode_ci NOT NULL,
  `enrollment_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `full_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `phone` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `section` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `student_id` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `user_id` bigint NOT NULL,
  `academic_year` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKe2rndfrsx22acpq2ty1caeuyw` (`email`),
  UNIQUE KEY `UK5mbus2m1tm2acucrp6t627jmx` (`student_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Schema: __PREFIX__attendance_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_db;

CREATE TABLE IF NOT EXISTS `attendance_records` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `attendance_status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `decision` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `marked_at` datetime(6) NOT NULL,
  `session_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `student_user_id` bigint NOT NULL,
  `verification_attempt_id` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK90qtmk1awv9j7jo32pofslur2` (`session_id`,`student_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `attendance_sessions` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `created_at` datetime(6) NOT NULL,
  `end_time` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `faculty_user_id` bigint NOT NULL,
  `qr_expires_at` datetime(6) DEFAULT NULL,
  `qr_issued_at` datetime(6) DEFAULT NULL,
  `qr_token_hash` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL,
  `session_date` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `session_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `start_time` varchar(50) COLLATE utf8mb4_unicode_ci NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_unicode_ci NOT NULL,
  `subject_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `subject_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `updated_at` datetime(6) NOT NULL,
  `allowed_radius_meters` double DEFAULT NULL,
  `latitude` double DEFAULT NULL,
  `longitude` double DEFAULT NULL,
  `attendance_code` varchar(20) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `plaintext_qr_token` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `location_accuracy_meters` double DEFAULT NULL,
  `location_source` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `location_timestamp` bigint DEFAULT NULL,
  `subject_code` varchar(100) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UKc22pvod6xbe0omao0ovvxplf3` (`session_id`),
  KEY `idx_session_identity` (`faculty_user_id`,`subject_id`,`session_date`,`start_time`,`end_time`),
  KEY `idx_session_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `attendance_verification_attempts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `attempt_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `device_status` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `face_status` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `location_status` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `overall_status` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `qr_status` varchar(50) COLLATE utf8mb4_unicode_ci DEFAULT NULL,
  `session_id` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL,
  `student_user_id` bigint NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK6oqlbmxesd3eg7nagpc074sat` (`attempt_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- Schema: __PREFIX__attendance_device_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_device_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_device_db;

CREATE TABLE IF NOT EXISTS `device_enrollments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `device_fingerprint_hash` varchar(255) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `device_label` varchar(100) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `enrolled_at` datetime(6) NOT NULL,
  `status` varchar(20) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `student_email` varchar(150) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `student_user_id` bigint DEFAULT NULL,
  `updated_at` datetime(6) DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `idx_student_email` (`student_email`),
  KEY `idx_fingerprint_hash` (`device_fingerprint_hash`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS `device_verification_attempts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `attempt_id` varchar(100) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `attendance_attempt_id` varchar(100) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `session_id` varchar(100) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `student_user_id` bigint DEFAULT NULL,
  `student_email` varchar(150) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `submitted_fingerprint_hash` varchar(255) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `enrolled_fingerprint_hash` varchar(255) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `device_label` varchar(100) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `status` varchar(50) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `reason` varchar(255) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `verified_at` datetime(6) NOT NULL,
  `created_at` datetime(6) NOT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `attempt_id` (`attempt_id`),
  KEY `idx_dev_ver_email` (`student_email`),
  KEY `idx_dev_ver_att` (`attendance_attempt_id`),
  KEY `idx_dev_ver_sess` (`session_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Schema: __PREFIX__attendance_location_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_location_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_location_db;

CREATE TABLE IF NOT EXISTS `location_verification_attempts` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `accuracy` double DEFAULT NULL,
  `attempt_id` varchar(100) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `latitude` double DEFAULT NULL,
  `longitude` double DEFAULT NULL,
  `session_id` varchar(100) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `status` varchar(50) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `student_email` varchar(150) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `student_user_id` bigint NOT NULL,
  `verified_at` datetime(6) NOT NULL,
  `attendance_attempt_id` varchar(100) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `distance_meters` double DEFAULT NULL,
  `location_timestamp` bigint DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK1x8wppskryxsf93d3dfoshkgv` (`attempt_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Schema: __PREFIX__attendance_fraud_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_fraud_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_fraud_db;

CREATE TABLE IF NOT EXISTS `fraud_assessments` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `assessment_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `attempt_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `decision` varchar(32) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `device_status` varchar(32) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `face_status` varchar(32) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `location_status` varchar(32) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `qr_status` varchar(32) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `risk_level` varchar(32) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `session_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `student_user_id` bigint NOT NULL,
  `updated_at` datetime(6) NOT NULL,
  `ml_anomaly_score` double DEFAULT NULL,
  `ml_anomaly_label` varchar(32) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `UK44y32f9g6hm5dag60e11urw6l` (`assessment_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS `triggered_rules` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `assessment_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `created_at` datetime(6) NOT NULL,
  `rule_code` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `rule_description` varchar(255) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `severity` varchar(32) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  PRIMARY KEY (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Schema: __PREFIX__attendance_ml_db
CREATE DATABASE IF NOT EXISTS __PREFIX__attendance_ml_db DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
USE __PREFIX__attendance_ml_db;

CREATE TABLE IF NOT EXISTS `ml_attendance_features` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `feature_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `attempt_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `session_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `student_user_id` bigint NOT NULL,
  `subject_id` varchar(64) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `feature_version` varchar(16) COLLATE utf8mb4_0900_ai_ci NOT NULL DEFAULT 'v1',
  `timestamp` datetime NOT NULL,
  `qr_valid` int DEFAULT NULL,
  `face_valid` int DEFAULT NULL,
  `device_valid` int DEFAULT NULL,
  `location_valid` int DEFAULT NULL,
  `location_distance_meters` float DEFAULT NULL,
  `location_accuracy_meters` float DEFAULT NULL,
  `device_known` int DEFAULT NULL,
  `device_change_indicator` int DEFAULT NULL,
  `attendance_hour` int NOT NULL,
  `attendance_day_of_week` int NOT NULL,
  `student_session_count` int NOT NULL DEFAULT '0',
  `student_subject_attendance_count` int NOT NULL DEFAULT '0',
  `student_recent_attendance_count` int NOT NULL DEFAULT '0',
  `time_since_previous_attendance` int DEFAULT NULL,
  `time_since_previous_session` int DEFAULT NULL,
  `fraud_rule_count` int NOT NULL DEFAULT '0',
  `deterministic_risk_level` varchar(32) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `deterministic_decision` varchar(32) COLLATE utf8mb4_0900_ai_ci NOT NULL,
  `anomaly_score` float DEFAULT NULL,
  `anomaly_label` varchar(32) COLLATE utf8mb4_0900_ai_ci DEFAULT NULL,
  `created_at` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `feature_id` (`feature_id`),
  KEY `idx_attempt_id` (`attempt_id`),
  KEY `idx_session_id` (`session_id`),
  KEY `idx_student_user_id` (`student_user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
