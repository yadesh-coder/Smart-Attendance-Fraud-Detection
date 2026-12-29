package com.smartattendance.cloud.fraud;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import com.smartattendance.cloud.fraud.FraudRuleEngine.TriggeredRule;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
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

    public record ContextualFeatures(
            Double locationDistanceMeters,
            Double locationAccuracyMeters,
            int studentSessionCount,
            int studentSubjectAttendanceCount,
            int studentRecentAttendanceCount,
            Integer timeSincePreviousAttendance,
            Integer timeSincePreviousSession
    ) {
        public static ContextualFeatures empty() {
            return new ContextualFeatures(null, null, 0, 0, 0, null, null);
        }
    }

    /**
     * Collects privacy-minimized location telemetry (distance & accuracy ONLY — never raw GPS)
     * and historical attendance aggregates matching original ml-service/feature_service.py semantics.
     * Uses TimeUtils.toUtcInstant() for TiDB DATETIME(6) LocalDateTime compatibility and portable
     * UTC Timestamp parameters compatible with both TiDB/MySQL and H2.
     */
    public ContextualFeatures collectContextualFeatures(
            String attemptId, String sessionId, long studentUserId, String subjectId, Instant evalInstantUtc
    ) {
        Instant nowUtc = evalInstantUtc != null ? evalInstantUtc : TimeUtils.nowUtc();
        Timestamp nowTs = Timestamp.from(nowUtc);
        Timestamp sevenDaysAgoTs = Timestamp.from(nowUtc.minus(Duration.ofDays(7)));

        Double locDist = null;
        Double locAcc = null;
        List<Map<String, Object>> locRows = jdbc.queryForList(
                "SELECT distance_meters, accuracy FROM " + db("attendance_location_db") + ".location_verification_attempts " +
                "WHERE student_user_id = ? AND session_id = ? AND attendance_attempt_id = ? " +
                "ORDER BY id DESC LIMIT 1",
                studentUserId, sessionId, attemptId
        );
        if (!locRows.isEmpty()) {
            Map<String, Object> lr = ciMap(locRows.get(0));
            Double d = toFiniteDouble(lr.get("distance_meters"));
            if (d != null && d >= 0.0) locDist = d;
            Double a = toFiniteDouble(lr.get("accuracy"));
            if (a != null && a >= 0.0) locAcc = a;
        }

        String effectiveSubId = (subjectId == null || subjectId.isBlank()) ? "UNKNOWN" : subjectId;
        int sessionCount = queryCount(
                "SELECT COUNT(*) FROM " + db("attendance_db") + ".attendance_sessions WHERE subject_id = ?",
                effectiveSubId
        );
        int subjectAttCount = queryCount(
                "SELECT COUNT(*) FROM " + db("attendance_db") + ".attendance_records r " +
                "JOIN " + db("attendance_db") + ".attendance_sessions s ON r.session_id = s.session_id " +
                "WHERE r.student_user_id = ? AND s.subject_id = ? AND UPPER(r.attendance_status) = 'PRESENT'",
                studentUserId, effectiveSubId
        );
        int recentAttCount = queryCount(
                "SELECT COUNT(*) FROM " + db("attendance_db") + ".attendance_records " +
                "WHERE student_user_id = ? AND marked_at >= ? AND UPPER(attendance_status) = 'PRESENT'",
                studentUserId, sevenDaysAgoTs
        );

        Integer minSincePrevAtt = null;
        List<Map<String, Object>> prevAttRows = jdbc.queryForList(
                "SELECT marked_at FROM " + db("attendance_db") + ".attendance_records " +
                "WHERE student_user_id = ? AND marked_at < ? ORDER BY marked_at DESC LIMIT 1",
                studentUserId, nowTs
        );
        if (!prevAttRows.isEmpty()) {
            Instant prevUtc = TimeUtils.toUtcInstant(ciMap(prevAttRows.get(0)).get("marked_at"));
            if (prevUtc != null) {
                minSincePrevAtt = (int) Math.max(0L, Duration.between(prevUtc, nowUtc).toMinutes());
            }
        }

        Integer minSincePrevSess = null;
        List<Map<String, Object>> prevSessRows = jdbc.queryForList(
                "SELECT created_at FROM " + db("attendance_db") + ".attendance_sessions " +
                "WHERE subject_id = ? AND session_id <> ? AND created_at < ? ORDER BY created_at DESC LIMIT 1",
                effectiveSubId, sessionId == null ? "" : sessionId, nowTs
        );
        if (!prevSessRows.isEmpty()) {
            Instant prevUtc = TimeUtils.toUtcInstant(ciMap(prevSessRows.get(0)).get("created_at"));
            if (prevUtc != null) {
                minSincePrevSess = (int) Math.max(0L, Duration.between(prevUtc, nowUtc).toMinutes());
            }
        }

        return new ContextualFeatures(locDist, locAcc, sessionCount, subjectAttCount, recentAttCount, minSincePrevAtt, minSincePrevSess);
    }

    public void upsertMlFeatures(
            String attemptId, String sessionId, long studentUserId, String subjectId,
            Map<String, Object> f, ContextualFeatures ctx, int ruleCount, String riskLevel, String decision,
            Double anomalyScore, String anomalyLabel
    ) {
        ContextualFeatures c = ctx != null ? ctx : ContextualFeatures.empty();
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
                    "location_distance_meters = ?, location_accuracy_meters = ?, " +
                    "device_known = ?, device_change_indicator = ?, attendance_hour = ?, attendance_day_of_week = ?, " +
                    "student_session_count = ?, student_subject_attendance_count = ?, student_recent_attendance_count = ?, " +
                    "time_since_previous_attendance = ?, time_since_previous_session = ?, " +
                    "fraud_rule_count = ?, deterministic_risk_level = ?, deterministic_decision = ?, " +
                    "anomaly_score = ?, anomaly_label = ? WHERE attempt_id = ? AND feature_version = 'v1'",
                    f.get("qr_valid"), f.get("face_valid"), f.get("device_valid"), f.get("location_valid"),
                    c.locationDistanceMeters(), c.locationAccuracyMeters(),
                    f.get("device_known"), f.get("device_change_indicator"), f.get("attendance_hour"), f.get("attendance_day_of_week"),
                    c.studentSessionCount(), c.studentSubjectAttendanceCount(), c.studentRecentAttendanceCount(),
                    c.timeSincePreviousAttendance(), c.timeSincePreviousSession(),
                    ruleCount, riskLevel, decision, anomalyScore, anomalyLabel, attemptId
            );
            return;
        }
        String featureId = "FEAT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        jdbc.update(
                "INSERT INTO " + db("attendance_ml_db") + ".ml_attendance_features " +
                "(feature_id, attempt_id, session_id, student_user_id, subject_id, feature_version, timestamp, " +
                "qr_valid, face_valid, device_valid, location_valid, location_distance_meters, location_accuracy_meters, " +
                "device_known, device_change_indicator, attendance_hour, attendance_day_of_week, " +
                "student_session_count, student_subject_attendance_count, student_recent_attendance_count, " +
                "time_since_previous_attendance, time_since_previous_session, " +
                "fraud_rule_count, deterministic_risk_level, deterministic_decision, anomaly_score, anomaly_label) " +
                "VALUES (?, ?, ?, ?, ?, 'v1', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                featureId, attemptId, sessionId, studentUserId, subjectId == null ? "UNKNOWN" : subjectId, now,
                f.get("qr_valid"), f.get("face_valid"), f.get("device_valid"), f.get("location_valid"),
                c.locationDistanceMeters(), c.locationAccuracyMeters(),
                f.get("device_known"), f.get("device_change_indicator"), f.get("attendance_hour"), f.get("attendance_day_of_week"),
                c.studentSessionCount(), c.studentSubjectAttendanceCount(), c.studentRecentAttendanceCount(),
                c.timeSincePreviousAttendance(), c.timeSincePreviousSession(),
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

    private int queryCount(String sql, Object... args) {
        Integer n = jdbc.queryForObject(sql, Integer.class, args);
        return n != null ? Math.max(0, n) : 0;
    }

    private static Double toFiniteDouble(Object v) {
        if (v instanceof Number n) {
            double d = n.doubleValue();
            return Double.isFinite(d) ? d : null;
        }
        return null;
    }

    private static Map<String, Object> ciMap(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (e.getKey() != null) out.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
        }
        return out;
    }
}
