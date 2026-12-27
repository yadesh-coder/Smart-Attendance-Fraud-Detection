package com.smartattendance.faculty.controller;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class FraudAlertQueryHelper {

    private static String baseSelect(String schemaPrefix) {
        String p = schemaPrefix != null ? schemaPrefix.replaceAll("[^a-zA-Z0-9_]", "") : "";
        return "SELECT fa.id AS id, fa.assessment_id AS assessmentId, fa.attempt_id AS attemptId, " +
                "fa.session_id AS sessionId, fa.student_user_id AS studentUserId, " +
                "COALESCE(stu.full_name, CONCAT('Student #', fa.student_user_id)) AS studentName, " +
                "COALESCE(stu.student_id, '') AS studentRoll, " +
                "COALESCE(stu.department, '') AS department, " +
                "COALESCE(f.full_name, 'Faculty') AS facultyName, " +
                "COALESCE(s.subject_name, s.subject_id) AS subjectName, " +
                "COALESCE(s.subject_code, s.subject_id) AS subjectCode, " +
                "s.session_date AS sessionDate, s.start_time AS sessionTime, " +
                "COALESCE(ar.attendance_status, fa.decision) AS attendanceStatus, " +
                "fa.decision AS fraudStatus, fa.decision AS decision, fa.risk_level AS riskLevel, " +
                "fa.created_at AS timestamp, " +
                "fa.qr_status AS qrStatus, fa.face_status AS faceStatus, " +
                "fa.location_status AS locationStatus, fa.device_status AS deviceStatus, " +
                "COALESCE(fa.ml_anomaly_score, ml.anomaly_score) AS mlAnomalyScore, " +
                "COALESCE(fa.ml_anomaly_label, ml.anomaly_label) AS mlAnomalyLabel " +
                "FROM " + p + "attendance_fraud_db.fraud_assessments fa " +
                "LEFT JOIN " + p + "attendance_db.attendance_sessions s ON fa.session_id COLLATE utf8mb4_0900_ai_ci = s.session_id COLLATE utf8mb4_0900_ai_ci " +
                "LEFT JOIN " + p + "attendance_faculty_db.faculty f ON s.faculty_user_id = f.user_id " +
                "LEFT JOIN " + p + "attendance_student_db.students stu ON fa.student_user_id = stu.user_id " +
                "LEFT JOIN " + p + "attendance_db.attendance_records ar ON fa.attempt_id COLLATE utf8mb4_0900_ai_ci = ar.verification_attempt_id COLLATE utf8mb4_0900_ai_ci " +
                "LEFT JOIN " + p + "attendance_ml_db.ml_attendance_features ml ON fa.attempt_id COLLATE utf8mb4_0900_ai_ci = ml.attempt_id COLLATE utf8mb4_0900_ai_ci AND ml.feature_version COLLATE utf8mb4_0900_ai_ci = 'v1' ";
    }

    private FraudAlertQueryHelper() {}

    static List<Map<String, Object>> findAlerts(JdbcTemplate jdbcTemplate, String facultyEmailOrNull, String schemaPrefix) {
        if (facultyEmailOrNull != null) {
            String sql = baseSelect(schemaPrefix) +
                    "WHERE LOWER(f.email) = LOWER(?) AND fa.decision IN ('SUSPICIOUS', 'REJECTED') " +
                    "ORDER BY fa.id DESC LIMIT 50";
            return jdbcTemplate.queryForList(sql, facultyEmailOrNull);
        }
        String sql = baseSelect(schemaPrefix) +
                "WHERE fa.decision IN ('SUSPICIOUS', 'REJECTED') " +
                "ORDER BY fa.id DESC LIMIT 50";
        return jdbcTemplate.queryForList(sql);
    }

    static Map<String, Object> findAlertById(JdbcTemplate jdbcTemplate, String id, String facultyEmailOrNull, String schemaPrefix) {
        String p = schemaPrefix != null ? schemaPrefix.replaceAll("[^a-zA-Z0-9_]", "") : "";
        List<Map<String, Object>> list;
        if (facultyEmailOrNull != null) {
            String sql = baseSelect(schemaPrefix) +
                    "WHERE LOWER(f.email) = LOWER(?) AND (CAST(fa.id AS CHAR) = ? OR fa.assessment_id = ? OR fa.attempt_id = ?) " +
                    "LIMIT 1";
            list = jdbcTemplate.queryForList(sql, facultyEmailOrNull, id, id, id);
        } else {
            String sql = baseSelect(schemaPrefix) +
                    "WHERE CAST(fa.id AS CHAR) = ? OR fa.assessment_id = ? OR fa.attempt_id = ? " +
                    "LIMIT 1";
            list = jdbcTemplate.queryForList(sql, id, id, id);
        }
        if (list.isEmpty()) {
            return null;
        }
        Map<String, Object> record = new LinkedHashMap<>(list.get(0));
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("qrStatus", record.get("qrStatus"));
        summary.put("faceStatus", record.get("faceStatus"));
        summary.put("locationStatus", record.get("locationStatus"));
        summary.put("deviceStatus", record.get("deviceStatus"));
        record.put("verificationSummary", summary);

        String assessmentId = String.valueOf(record.get("assessmentId"));
        List<Map<String, Object>> rules = jdbcTemplate.queryForList(
                "SELECT rule_code AS ruleCode, rule_description AS ruleDescription, severity FROM " + p + "attendance_fraud_db.triggered_rules WHERE assessment_id = ?",
                assessmentId
        );
        record.put("triggeredRules", rules);
        return record;
    }
}
