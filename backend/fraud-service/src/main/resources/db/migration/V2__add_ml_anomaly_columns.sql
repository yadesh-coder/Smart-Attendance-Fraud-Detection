-- Phase 3 Final Step 2 (Prepared Migration — DO NOT execute on original TiDB without explicit approval)
-- Adds nullable ML anomaly persistence columns to attendance_fraud_db.fraud_assessments
-- so GET /api/fraud/assessments/{attempt,student,session} can return persisted ML scores/labels.

ALTER TABLE fraud_assessments
    ADD COLUMN ml_anomaly_score DOUBLE NULL,
    ADD COLUMN ml_anomaly_label VARCHAR(32) NULL;
