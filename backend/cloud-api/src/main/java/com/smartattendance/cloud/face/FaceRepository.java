package com.smartattendance.cloud.face;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.*;

@Repository
public class FaceRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;

    public FaceRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    private String db(String base) { return schemas.resolve(base); }

    /** Internal use ONLY — NEVER expose template_reference in API responses or logs! */
    public Optional<Map<String, Object>> findLatestEnrollmentInternal(long studentProfileId) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, student_id, status, model_version, template_reference, enrolled_at, updated_at " +
                "FROM " + db("attendance_student_db") + ".face_enrollments " +
                "WHERE student_id = ? ORDER BY id DESC LIMIT 1",
                studentProfileId
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public void saveCompletedEnrollment(long studentProfileId, String modelVersion, String serializedTemplate) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        jdbc.update(
                "INSERT INTO " + db("attendance_student_db") + ".face_enrollments " +
                "(student_id, status, model_version, template_reference, enrolled_at, updated_at) " +
                "VALUES (?, 'COMPLETED', ?, ?, ?, ?)",
                studentProfileId, modelVersion, serializedTemplate, now, now
        );
    }

    public void updateExistingEnrollment(long enrollmentId, String modelVersion, String serializedTemplate) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        jdbc.update(
                "UPDATE " + db("attendance_student_db") + ".face_enrollments " +
                "SET status = 'COMPLETED', model_version = ?, template_reference = ?, enrolled_at = ?, updated_at = ? " +
                "WHERE id = ?",
                modelVersion, serializedTemplate, now, now, enrollmentId
        );
    }

    public void updateStudentEnrollmentCompletedIfDeviceDone(long studentProfileId, String studentEmail) {
        List<Integer> devOk = jdbc.queryForList(
                "SELECT COUNT(*) FROM " + db("attendance_device_db") + ".device_enrollments " +
                "WHERE LOWER(student_email) = LOWER(?) AND UPPER(status) = 'COMPLETED' " +
                "AND device_fingerprint_hash IS NOT NULL AND CHAR_LENGTH(TRIM(device_fingerprint_hash)) > 0 " +
                "AND UPPER(device_fingerprint_hash) NOT LIKE 'RESET_PENDING_%'",
                Integer.class, studentEmail
        );
        String newStatus = (!devOk.isEmpty() && devOk.get(0) != null && devOk.get(0) > 0) ? "COMPLETED" : "IN_PROGRESS";
        jdbc.update(
                "UPDATE " + db("attendance_student_db") + ".students SET enrollment_status = ?, updated_at = ? WHERE id = ?",
                newStatus, TimeUtils.nowUtcTimestamp(), studentProfileId
        );
    }

    public void updateAttemptFaceStatus(String attemptId, long studentUserId, String sessionId, String faceStatus) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_verification_attempts " +
                "SET face_status = ?, updated_at = ? " +
                "WHERE attempt_id = ? AND student_user_id = ? AND session_id = ?",
                faceStatus, TimeUtils.nowUtcTimestamp(), attemptId, studentUserId, sessionId
        );
    }

    public Optional<String> findAttemptFaceStatus(long studentUserId, String sessionId, String attemptId) {
        List<String> rows = jdbc.queryForList(
                "SELECT face_status FROM " + db("attendance_db") + ".attendance_verification_attempts " +
                "WHERE student_user_id = ? AND session_id = ? AND attempt_id = ? LIMIT 1",
                String.class, studentUserId, sessionId, attemptId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
    }

    public double findFaceRecognitionThreshold() {
        List<String> rows = jdbc.queryForList(
                "SELECT setting_value FROM " + db("attendance_faculty_db") + ".system_settings " +
                "WHERE setting_key = 'faceRecognitionThreshold' LIMIT 1", String.class
        );
        if (rows.isEmpty() || rows.get(0) == null || rows.get(0).isBlank()) return 0.82;
        try {
            double v = Double.parseDouble(rows.get(0).trim());
            return (Double.isFinite(v) && v >= 0.1 && v <= 0.99) ? v : 0.82;
        } catch (NumberFormatException ex) {
            return 0.82;
        }
    }

    private static Map<String, Object> ciMap(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (e.getKey() != null) out.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
        }
        return out;
    }

    private static List<Map<String, Object>> ciList(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) out.add(ciMap(r));
        return out;
    }

    public static String str(Object v, String fallback) {
        return v == null ? fallback : String.valueOf(v).trim();
    }
}
