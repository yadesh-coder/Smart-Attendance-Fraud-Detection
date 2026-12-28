package com.smartattendance.cloud.fraud;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import com.smartattendance.cloud.fraud.FraudRuleEngine.TriggeredRule;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.*;

@Repository
public class FraudRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;

    public FraudRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    private String db(String base) { return schemas.resolve(base); }

    public String upsertAssessment(
            String attemptId, String sessionId, long studentUserId,
            String qrStatus, String faceStatus, String deviceStatus, String locationStatus,
            String riskLevel, String decision, Double mlScore, String mlLabel
    ) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        List<String> existing = jdbc.queryForList(
                "SELECT assessment_id FROM " + db("attendance_fraud_db") + ".fraud_assessments WHERE attempt_id = ? LIMIT 1",
                String.class, attemptId
        );
        if (!existing.isEmpty() && existing.get(0) != null) {
            String assessmentId = existing.get(0);
            jdbc.update(
                    "UPDATE " + db("attendance_fraud_db") + ".fraud_assessments " +
                    "SET session_id = ?, student_user_id = ?, qr_status = ?, face_status = ?, device_status = ?, location_status = ?, " +
                    "risk_level = ?, decision = ?, ml_anomaly_score = ?, ml_anomaly_label = ?, updated_at = ? " +
                    "WHERE assessment_id = ?",
                    sessionId, studentUserId, qrStatus, faceStatus, deviceStatus, locationStatus,
                    riskLevel, decision, mlScore, mlLabel, now, assessmentId
            );
            return assessmentId;
        }
        String assessmentId = "FRAUD_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        jdbc.update(
                "INSERT INTO " + db("attendance_fraud_db") + ".fraud_assessments " +
                "(assessment_id, attempt_id, session_id, student_user_id, qr_status, face_status, device_status, location_status, " +
                "risk_level, decision, ml_anomaly_score, ml_anomaly_label, created_at, updated_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                assessmentId, attemptId, sessionId, studentUserId, qrStatus, faceStatus, deviceStatus, locationStatus,
                riskLevel, decision, mlScore, mlLabel, now, now
        );
        return assessmentId;
    }

    /**
     * Replaces triggered rules using SELECT/INSERT/UPDATE ONLY (NO DELETE), matching
     * the least-privilege app_rw_user grant matrix on prod_attendance_fraud_db.triggered_rules.
     * Excess rows from a previous evaluation (e.g., PENDING retry -> SAFE) are marked
     * rule_code='SUPERSEDED' / severity='SUPERSEDED' and filtered out of monitoring views.
     */
    public void replaceTriggeredRules(String assessmentId, List<TriggeredRule> rules) {
        List<Long> existingIds = jdbc.queryForList(
                "SELECT id FROM " + db("attendance_fraud_db") + ".triggered_rules WHERE assessment_id = ? ORDER BY id ASC",
                Long.class, assessmentId
        );
        Timestamp now = TimeUtils.nowUtcTimestamp();
        List<TriggeredRule> target = rules == null ? List.of() : rules;

        int overlap = Math.min(existingIds.size(), target.size());
        for (int i = 0; i < overlap; i++) {
            TriggeredRule r = target.get(i);
            String desc = r.ruleDescription().length() > 255 ? r.ruleDescription().substring(0, 255) : r.ruleDescription();
            jdbc.update(
                    "UPDATE " + db("attendance_fraud_db") + ".triggered_rules " +
                    "SET rule_code = ?, rule_description = ?, severity = ?, created_at = ? WHERE id = ?",
                    r.ruleCode(), desc, r.severity(), now, existingIds.get(i)
            );
        }
        for (int i = overlap; i < target.size(); i++) {
            TriggeredRule r = target.get(i);
            String desc = r.ruleDescription().length() > 255 ? r.ruleDescription().substring(0, 255) : r.ruleDescription();
            jdbc.update(
                    "INSERT INTO " + db("attendance_fraud_db") + ".triggered_rules " +
                    "(assessment_id, rule_code, rule_description, severity, created_at) VALUES (?, ?, ?, ?, ?)",
                    assessmentId, r.ruleCode(), desc, r.severity(), now
            );
        }
        for (int i = target.size(); i < existingIds.size(); i++) {
            jdbc.update(
                    "UPDATE " + db("attendance_fraud_db") + ".triggered_rules " +
                    "SET rule_code = 'SUPERSEDED', rule_description = 'Superseded by re-evaluation.', severity = 'SUPERSEDED', created_at = ? WHERE id = ?",
                    now, existingIds.get(i)
            );
        }
    }

    public void upsertMlFeatures(
            String attemptId, String sessionId, long studentUserId, String subjectId,
            Map<String, Object> f, int ruleCount, String riskLevel, String decision,
            Double anomalyScore, String anomalyLabel
    ) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        List<String> existing = jdbc.queryForList(
                "SELECT feature_id FROM " + db("attendance_ml_db") + ".ml_attendance_features " +
                "WHERE attempt_id = ? AND feature_version = 'v1' LIMIT 1",
                String.class, attemptId
        );
        if (!existing.isEmpty() && existing.get(0) != null) {
            jdbc.update(
                    "UPDATE " + db("attendance_ml_db") + ".ml_attendance_features " +
                    "SET qr_valid = ?, face_valid = ?, device_valid = ?, location_valid = ?, " +
                    "device_known = ?, device_change_indicator = ?, attendance_hour = ?, attendance_day_of_week = ?, " +
                    "fraud_rule_count = ?, deterministic_risk_level = ?, deterministic_decision = ?, " +
                    "anomaly_score = ?, anomaly_label = ? WHERE attempt_id = ? AND feature_version = 'v1'",
                    f.get("qr_valid"), f.get("face_valid"), f.get("device_valid"), f.get("location_valid"),
                    f.get("device_known"), f.get("device_change_indicator"), f.get("attendance_hour"), f.get("attendance_day_of_week"),
                    ruleCount, riskLevel, decision, anomalyScore, anomalyLabel, attemptId
            );
            return;
        }
        String featureId = "FEAT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        jdbc.update(
                "INSERT INTO " + db("attendance_ml_db") + ".ml_attendance_features " +
                "(feature_id, attempt_id, session_id, student_user_id, subject_id, feature_version, timestamp, " +
                "qr_valid, face_valid, device_valid, location_valid, device_known, device_change_indicator, " +
                "attendance_hour, attendance_day_of_week, fraud_rule_count, deterministic_risk_level, deterministic_decision, " +
                "anomaly_score, anomaly_label) " +
                "VALUES (?, ?, ?, ?, ?, 'v1', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                featureId, attemptId, sessionId, studentUserId, subjectId == null ? "UNKNOWN" : subjectId, now,
                f.get("qr_valid"), f.get("face_valid"), f.get("device_valid"), f.get("location_valid"),
                f.get("device_known"), f.get("device_change_indicator"), f.get("attendance_hour"), f.get("attendance_day_of_week"),
                ruleCount, riskLevel, decision, anomalyScore, anomalyLabel
        );
    }

    public String findSubjectIdForSession(String sessionId) {
        List<String> rows = jdbc.queryForList(
                "SELECT subject_id FROM " + db("attendance_db") + ".attendance_sessions WHERE session_id = ? LIMIT 1",
                String.class, sessionId
        );
        return rows.isEmpty() ? "UNKNOWN" : rows.get(0);
    }
}
