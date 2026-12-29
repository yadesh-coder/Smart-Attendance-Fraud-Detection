package com.smartattendance.cloud.device;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.*;

@Repository
public class DeviceRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;

    public DeviceRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    private String db(String base) { return schemas.resolve(base); }

    public Optional<Map<String, Object>> findEnrollmentByEmail(String email) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, student_user_id, student_email, device_fingerprint_hash, device_label, status, enrolled_at, updated_at " +
                "FROM " + db("attendance_device_db") + ".device_enrollments WHERE LOWER(student_email) = LOWER(?) LIMIT 1",
                email
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public Optional<Map<String, Object>> findEnrollmentByFingerprintHash(String hash) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, student_user_id, student_email, device_fingerprint_hash, device_label, status, enrolled_at, updated_at " +
                "FROM " + db("attendance_device_db") + ".device_enrollments WHERE device_fingerprint_hash = ? LIMIT 1",
                hash
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public long insertEnrollment(long studentUserId, String email, String hash, String label) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_device_db") + ".device_enrollments " +
                "(student_user_id, student_email, device_fingerprint_hash, device_label, status, enrolled_at, updated_at) " +
                "VALUES (?, ?, ?, ?, 'COMPLETED', ?, ?)";
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, studentUserId);
            ps.setString(2, email);
            ps.setString(3, hash);
            ps.setString(4, label);
            ps.setTimestamp(5, now);
            ps.setTimestamp(6, now);
            return ps;
        }, kh);
        Number k = kh.getKey();
        return k != null ? k.longValue() : 0L;
    }

    public void updateEnrollmentCompleted(long id, long studentUserId, String hash, String label) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        jdbc.update(
                "UPDATE " + db("attendance_device_db") + ".device_enrollments " +
                "SET student_user_id = ?, device_fingerprint_hash = ?, device_label = ?, status = 'COMPLETED', enrolled_at = ?, updated_at = ? " +
                "WHERE id = ?",
                studentUserId, hash, label, now, now, id
        );
    }

    public void invalidateEnrollmentForReset(long id, String resetTokenHash) {
        jdbc.update(
                "UPDATE " + db("attendance_device_db") + ".device_enrollments " +
                "SET device_fingerprint_hash = ?, status = 'RESET_REQUIRED', updated_at = ? WHERE id = ?",
                resetTokenHash, TimeUtils.nowUtcTimestamp(), id
        );
    }

    public void insertVerificationAttempt(
            String devAttemptId, String attendanceAttemptId, String sessionId,
            Long studentUserId, String studentEmail, String submittedHash,
            String enrolledHash, String deviceLabel, String status, String reason
    ) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String safeReason = reason == null ? "" : (reason.length() > 255 ? reason.substring(0, 255) : reason);
        jdbc.update(
                "INSERT INTO " + db("attendance_device_db") + ".device_verification_attempts " +
                "(attempt_id, attendance_attempt_id, session_id, student_user_id, student_email, " +
                "submitted_fingerprint_hash, enrolled_fingerprint_hash, device_label, status, reason, verified_at, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                devAttemptId, attendanceAttemptId, sessionId, studentUserId, studentEmail,
                submittedHash, enrolledHash, deviceLabel, status, safeReason, now, now
        );
    }

    public Optional<Map<String, Object>> findLatestVerificationForAttempt(long studentUserId, String sessionId, String attemptId) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, attempt_id, attendance_attempt_id, session_id, student_user_id, " +
                "submitted_fingerprint_hash, enrolled_fingerprint_hash, status, reason, verified_at " +
                "FROM " + db("attendance_device_db") + ".device_verification_attempts " +
                "WHERE student_user_id = ? AND session_id = ? AND attendance_attempt_id = ? " +
                "ORDER BY id DESC LIMIT 1",
                studentUserId, sessionId, attemptId
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public Optional<Map<String, Object>> findStudentByIdOrUserId(long id) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, user_id, email, full_name, status, enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students WHERE id = ? LIMIT 1", id
        ));
        if (rows.isEmpty()) {
            rows = ciList(jdbc.queryForList(
                    "SELECT id, user_id, email, full_name, status, enrollment_status " +
                    "FROM " + db("attendance_student_db") + ".students WHERE user_id = ? LIMIT 1", id
            ));
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public void markStudentEnrollmentInProgressIfCompleted(long studentProfileId) {
        jdbc.update(
                "UPDATE " + db("attendance_student_db") + ".students SET enrollment_status = 'IN_PROGRESS', updated_at = ? " +
                "WHERE id = ? AND UPPER(enrollment_status) = 'COMPLETED'",
                TimeUtils.nowUtcTimestamp(), studentProfileId
        );
    }

    /**
     * Synchronizes students.enrollment_status against authoritative face & device enrollment records:
     * COMPLETED when both face + device are complete; IN_PROGRESS when only one is complete; PENDING when neither.
     */
    public String syncStudentEnrollmentStatus(long studentProfileId, String studentEmail) {
        List<Integer> faceOk = jdbc.queryForList(
                "SELECT COUNT(*) FROM " + db("attendance_student_db") + ".face_enrollments " +
                "WHERE student_id = ? AND UPPER(status) IN ('COMPLETED','REGISTERED') " +
                "AND template_reference IS NOT NULL AND CHAR_LENGTH(TRIM(template_reference)) > 0",
                Integer.class, studentProfileId
        );
        List<Integer> devOk = jdbc.queryForList(
                "SELECT COUNT(*) FROM " + db("attendance_device_db") + ".device_enrollments " +
                "WHERE LOWER(student_email) = LOWER(?) AND UPPER(status) = 'COMPLETED' " +
                "AND device_fingerprint_hash IS NOT NULL AND CHAR_LENGTH(TRIM(device_fingerprint_hash)) > 0 " +
                "AND UPPER(device_fingerprint_hash) NOT LIKE 'RESET_PENDING_%'",
                Integer.class, studentEmail
        );
        boolean faceDone = !faceOk.isEmpty() && faceOk.get(0) != null && faceOk.get(0) > 0;
        boolean devDone = !devOk.isEmpty() && devOk.get(0) != null && devOk.get(0) > 0;
        String newStatus = (faceDone && devDone) ? "COMPLETED" : ((faceDone || devDone) ? "IN_PROGRESS" : "PENDING");
        jdbc.update(
                "UPDATE " + db("attendance_student_db") + ".students SET enrollment_status = ?, updated_at = ? WHERE id = ?",
                newStatus, TimeUtils.nowUtcTimestamp(), studentProfileId
        );
        return newStatus;
    }

    public void updateAttemptDeviceStatus(String attemptId, long studentUserId, String sessionId, String deviceStatus) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_verification_attempts " +
                "SET device_status = ?, updated_at = ? " +
                "WHERE attempt_id = ? AND student_user_id = ? AND session_id = ?",
                deviceStatus, TimeUtils.nowUtcTimestamp(), attemptId, studentUserId, sessionId
        );
    }

    public boolean isRequireDeviceVerification() {
        List<String> rows = jdbc.queryForList(
                "SELECT setting_value FROM " + db("attendance_faculty_db") + ".system_settings " +
                "WHERE setting_key = 'requireDeviceVerification' LIMIT 1", String.class
        );
        if (rows.isEmpty() || rows.get(0) == null || rows.get(0).isBlank()) {
            return true; // Fail-closed default
        }
        return !"false".equalsIgnoreCase(rows.get(0).trim());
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
