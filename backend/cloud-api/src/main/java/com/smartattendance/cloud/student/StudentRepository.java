package com.smartattendance.cloud.student;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import com.smartattendance.cloud.config.DatabaseDialectHelper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.*;

/**
 * Parameterized Spring JDBC repository for Phase 5F student functionality.
 * Authoritative enrollment sources (matching original microservices & Phase 5D/5E):
 *  - Face enrollment: attendance_student_db.face_enrollments (never returns template_reference)
 *  - Device enrollment: attendance_device_db.device_enrollments (never returns device_fingerprint_hash)
 */
@Repository
public class StudentRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;
    private final DatabaseDialectHelper dialect;

    public StudentRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas, DatabaseDialectHelper dialect) {
        this.jdbc = jdbc;
        this.schemas = schemas;
        this.dialect = dialect;
    }

    private String db(String base) { return schemas.resolve(base); }
    private String col() { return dialect.crossSchemaCollate(); }

    // ================= PROFILE =================

    public Optional<Map<String, Object>> findStudentByUserId(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, user_id, student_id, full_name, email, department, course, academic_year, section, phone, status, enrollment_status, created_at, updated_at " +
                "FROM " + db("attendance_student_db") + ".students WHERE user_id = ? LIMIT 1",
                userId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public void updateStudentContact(long userId, String fullName, String phone) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        if (fullName != null && !fullName.isBlank()) {
            jdbc.update(
                    "UPDATE " + db("attendance_student_db") + ".students SET full_name = ?, phone = ?, updated_at = ? WHERE user_id = ?",
                    fullName, phone, now, userId
            );
            jdbc.update(
                    "UPDATE " + db("attendance_auth_db") + ".users SET name = ?, updated_at = ? WHERE id = ?",
                    fullName, now, userId
            );
        } else {
            jdbc.update(
                    "UPDATE " + db("attendance_student_db") + ".students SET phone = ?, updated_at = ? WHERE user_id = ?",
                    phone, now, userId
            );
        }
    }

    public void markEnrollmentInProgressIfPending(long studentProfileId) {
        jdbc.update(
                "UPDATE " + db("attendance_student_db") + ".students SET enrollment_status = 'IN_PROGRESS', updated_at = ? " +
                "WHERE id = ? AND UPPER(enrollment_status) = 'PENDING'",
                TimeUtils.nowUtcTimestamp(), studentProfileId
        );
    }

    public boolean isMustChangePassword(long userId) {
        List<Integer> flags = jdbc.queryForList(
                "SELECT COALESCE(must_change_password, 0) FROM " + db("attendance_auth_db") + ".users WHERE id = ? LIMIT 1",
                Integer.class, userId
        );
        return !flags.isEmpty() && flags.get(0) != null && flags.get(0) != 0;
    }

    // ================= AUTHORITATIVE ENROLLMENT STATUS (NO SECRETS) =================

    public Map<String, Object> findLatestFaceEnrollmentSafe(long studentProfileId) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT status, model_version, enrolled_at, updated_at, " +
                "CASE WHEN template_reference IS NOT NULL AND CHAR_LENGTH(TRIM(template_reference)) > 0 THEN 1 ELSE 0 END AS has_tpl " +
                "FROM " + db("attendance_student_db") + ".face_enrollments WHERE student_id = ? ORDER BY id DESC LIMIT 1",
                studentProfileId
        ));
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    public Map<String, Object> findLatestDeviceEnrollmentSafe(String studentEmail) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT status, device_label, enrolled_at, updated_at, " +
                "CASE WHEN device_fingerprint_hash IS NOT NULL AND CHAR_LENGTH(TRIM(device_fingerprint_hash)) > 0 " +
                "AND UPPER(device_fingerprint_hash) NOT LIKE 'RESET_PENDING_%' THEN 1 ELSE 0 END AS has_hash " +
                "FROM " + db("attendance_device_db") + ".device_enrollments WHERE LOWER(student_email) = LOWER(?) ORDER BY id DESC LIMIT 1",
                studentEmail
        ));
        return rows.isEmpty() ? Map.of() : rows.get(0);
    }

    // ================= SUBJECTS & ELIGIBILITY =================

    public List<Map<String, Object>> findAllActiveSubjectsWithFaculty() {
        String sql = "SELECT sub.id, sub.subject_id, sub.subject_code, sub.subject_name, sub.department, sub.course, " +
                "sub.academic_year, sub.semester, sub.section, sub.faculty_user_id, sub.status, " +
                "COALESCE(f.full_name, 'Assigned Faculty') AS faculty_name, " +
                "COALESCE(f.email, '') AS faculty_email " +
                "FROM " + db("attendance_faculty_db") + ".subjects sub " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON sub.faculty_user_id = f.user_id " +
                "WHERE UPPER(sub.status) = 'ACTIVE' ORDER BY sub.subject_code ASC, sub.id ASC";
        return ciList(jdbc.queryForList(sql));
    }

    public Optional<Map<String, Object>> findSubjectWithFaculty(String idOrSubjectId) {
        String base = "SELECT sub.id, sub.subject_id, sub.subject_code, sub.subject_name, sub.department, sub.course, " +
                "sub.academic_year, sub.semester, sub.section, sub.faculty_user_id, sub.status, " +
                "COALESCE(f.full_name, 'Assigned Faculty') AS faculty_name, " +
                "COALESCE(f.email, '') AS faculty_email " +
                "FROM " + db("attendance_faculty_db") + ".subjects sub " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON sub.faculty_user_id = f.user_id ";
        List<Map<String, Object>> rows = jdbc.queryForList(base + "WHERE sub.subject_id = ? LIMIT 1", idOrSubjectId);
        if (rows.isEmpty()) {
            try {
                rows = jdbc.queryForList(base + "WHERE sub.id = ? LIMIT 1", Long.parseLong(idOrSubjectId));
            } catch (NumberFormatException ignored) {}
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Map<String, List<Map<String, Object>>> findActiveAssignmentsBySubjectIds(Collection<String> subjectIds) {
        if (subjectIds == null || subjectIds.isEmpty()) return Map.of();
        String ph = String.join(",", Collections.nCopies(subjectIds.size(), "?"));
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT subject_id, student_user_id, assigned_at FROM " + db("attendance_faculty_db") +
                ".student_subject_assignments WHERE UPPER(status) = 'ACTIVE' AND subject_id IN (" + ph + ")",
                subjectIds.toArray()
        ));
        Map<String, List<Map<String, Object>>> out = new HashMap<>();
        for (Map<String, Object> r : rows) {
            out.computeIfAbsent(str(r.get("subject_id"), ""), k -> new ArrayList<>()).add(r);
        }
        return out;
    }

    public List<Map<String, Object>> findActiveAssignmentsForSubject(String subjectId) {
        return ciList(jdbc.queryForList(
                "SELECT student_user_id, assigned_at FROM " + db("attendance_faculty_db") +
                ".student_subject_assignments WHERE subject_id = ? AND UPPER(status) = 'ACTIVE'",
                subjectId
        ));
    }

    public List<Map<String, Object>> findNonCancelledSessionsBySubjectIds(Collection<String> subjectIds) {
        if (subjectIds == null || subjectIds.isEmpty()) return List.of();
        String ph = String.join(",", Collections.nCopies(subjectIds.size(), "?"));
        return ciList(jdbc.queryForList(
                "SELECT session_id, subject_id, status, session_date, start_time, end_time " +
                "FROM " + db("attendance_db") + ".attendance_sessions " +
                "WHERE subject_id IN (" + ph + ") AND UPPER(status) <> 'CANCELLED'",
                subjectIds.toArray()
        ));
    }

    // ================= SESSIONS (NO QR/CODE/GPS SECRETS EXPOSED) =================

    public List<Map<String, Object>> findOpenSessionsSafe() {
        String sql = "SELECT s.id, s.session_id, s.subject_id, s.subject_code, s.subject_name, s.faculty_user_id, " +
                "s.session_date, s.start_time, s.end_time, s.status, s.allowed_radius_meters, s.created_at, " +
                "COALESCE(f.full_name, 'Assigned Faculty') AS faculty_name " +
                "FROM " + db("attendance_db") + ".attendance_sessions s " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id " +
                "WHERE UPPER(s.status) IN ('CREATED','SCHEDULED','LIVE','ACTIVE') " +
                "ORDER BY s.session_date DESC, s.start_time DESC, s.id DESC";
        return ciList(jdbc.queryForList(sql));
    }

    public Optional<Map<String, Object>> findSessionSafeByIdentifier(String idOrSessionId) {
        String base = "SELECT s.id, s.session_id, s.subject_id, s.subject_code, s.subject_name, s.faculty_user_id, " +
                "s.session_date, s.start_time, s.end_time, s.status, s.allowed_radius_meters, s.created_at, " +
                "COALESCE(f.full_name, 'Assigned Faculty') AS faculty_name " +
                "FROM " + db("attendance_db") + ".attendance_sessions s " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id ";
        List<Map<String, Object>> rows = jdbc.queryForList(base + "WHERE s.session_id = ? LIMIT 1", idOrSessionId);
        if (rows.isEmpty()) {
            try {
                rows = jdbc.queryForList(base + "WHERE s.id = ? LIMIT 1", Long.parseLong(idOrSessionId));
            } catch (NumberFormatException ignored) {}
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<String> findSessionIdByQrHash(String qrHash) {
        List<String> rows = jdbc.queryForList(
                "SELECT session_id FROM " + db("attendance_db") + ".attendance_sessions " +
                "WHERE qr_token_hash = ? ORDER BY id DESC LIMIT 1",
                String.class, qrHash
        );
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
    }

    public Optional<String> findActiveSessionIdByManualCode(String code) {
        List<String> rows = jdbc.queryForList(
                "SELECT session_id FROM " + db("attendance_db") + ".attendance_sessions " +
                "WHERE attendance_code = ? AND UPPER(status) IN ('LIVE','ACTIVE') ORDER BY id DESC LIMIT 1",
                String.class, code
        );
        return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.get(0));
    }

    // ================= VERIFICATION ATTEMPTS & RECORDS =================

    public Optional<Map<String, Object>> findAttemptByAttemptId(String attemptId, long studentUserId) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, attempt_id, session_id, student_user_id, qr_status, face_status, location_status, device_status, overall_status, created_at, updated_at " +
                "FROM " + db("attendance_db") + ".attendance_verification_attempts " +
                "WHERE attempt_id = ? AND student_user_id = ? LIMIT 1",
                attemptId, studentUserId
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public Optional<Map<String, Object>> findLatestAttempt(String sessionId, long studentUserId) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, attempt_id, session_id, student_user_id, qr_status, face_status, location_status, device_status, overall_status, created_at, updated_at " +
                "FROM " + db("attendance_db") + ".attendance_verification_attempts " +
                "WHERE session_id = ? AND student_user_id = ? ORDER BY id DESC LIMIT 1",
                sessionId, studentUserId
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public long insertAttempt(String attemptId, String sessionId, long studentUserId,
                              String qrStatus, String faceStatus, String locationStatus, String deviceStatus, String overallStatus) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_db") + ".attendance_verification_attempts " +
                "(attempt_id, session_id, student_user_id, qr_status, face_status, location_status, device_status, overall_status, created_at, updated_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            Object[] args = {attemptId, sessionId, studentUserId, qrStatus, faceStatus, locationStatus, deviceStatus, overallStatus, now, now};
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, kh);
        Number key = kh.getKey();
        return key != null ? key.longValue() : 0L;
    }

    public void updateAttemptStatuses(String attemptId, long studentUserId,
                                      String qrStatus, String faceStatus, String locationStatus, String deviceStatus, String overallStatus) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_verification_attempts " +
                "SET qr_status = ?, face_status = ?, location_status = ?, device_status = ?, overall_status = ?, updated_at = ? " +
                "WHERE attempt_id = ? AND student_user_id = ?",
                qrStatus, faceStatus, locationStatus, deviceStatus, overallStatus, TimeUtils.nowUtcTimestamp(), attemptId, studentUserId
        );
    }

    public Optional<Map<String, Object>> findRecordForStudentSession(String sessionId, long studentUserId) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id " +
                "FROM " + db("attendance_db") + ".attendance_records WHERE session_id = ? AND student_user_id = ? LIMIT 1",
                sessionId, studentUserId
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public long insertAttendanceRecord(String sessionId, long studentUserId, String attemptId, String attendanceStatus, String decision) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_db") + ".attendance_records " +
                "(session_id, student_user_id, verification_attempt_id, attendance_status, decision, marked_at) " +
                "VALUES (?, ?, ?, ?, ?, ?)";
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, sessionId);
            ps.setLong(2, studentUserId);
            ps.setString(3, attemptId);
            ps.setString(4, attendanceStatus);
            ps.setString(5, decision);
            ps.setTimestamp(6, now);
            return ps;
        }, kh);
        Number key = kh.getKey();
        return key != null ? key.longValue() : 0L;
    }

    public int updateRecordIfPending(long recordId, String attemptId, String attendanceStatus, String decision) {
        return jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_records " +
                "SET verification_attempt_id = ?, attendance_status = ?, decision = ?, marked_at = ? " +
                "WHERE id = ? AND UPPER(attendance_status) = 'PENDING'",
                attemptId, attendanceStatus, decision, TimeUtils.nowUtcTimestamp(), recordId
        );
    }

    public Map<String, Map<String, Object>> findStudentRecordsMapBySessionIds(long studentUserId, Collection<String> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) return Map.of();
        String ph = String.join(",", Collections.nCopies(sessionIds.size(), "?"));
        List<Object> params = new ArrayList<>();
        params.add(studentUserId);
        params.addAll(sessionIds);
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, session_id, attendance_status, decision, marked_at, verification_attempt_id " +
                "FROM " + db("attendance_db") + ".attendance_records " +
                "WHERE student_user_id = ? AND session_id IN (" + ph + ")",
                params.toArray()
        ));
        Map<String, Map<String, Object>> out = new HashMap<>();
        for (Map<String, Object> r : rows) out.put(str(r.get("session_id"), ""), r);
        return out;
    }

    // ================= HISTORY (SCOPED TO AUTHENTICATED STUDENT) =================

    public List<Map<String, Object>> findStudentHistoryRows(long studentUserId) {
        String sql = "SELECT r.id, r.session_id, r.student_user_id, r.verification_attempt_id, " +
                "r.attendance_status, r.decision, r.marked_at, " +
                "s.subject_id, s.subject_code, s.subject_name, s.session_date, s.start_time, s.end_time, s.status AS session_status, " +
                "COALESCE(f.full_name, 'Assigned Faculty') AS faculty_name, " +
                "a.qr_status, a.face_status, a.location_status, a.device_status, a.overall_status " +
                "FROM " + db("attendance_db") + ".attendance_records r " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_sessions s ON r.session_id" + col() + " = s.session_id" + col() + " " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_verification_attempts a ON r.verification_attempt_id" + col() + " = a.attempt_id" + col() + " AND a.student_user_id = r.student_user_id " +
                "WHERE r.student_user_id = ? AND (s.status IS NULL OR UPPER(s.status) <> 'CANCELLED') " +
                "ORDER BY s.session_date DESC, r.marked_at DESC, r.id DESC";
        return ciList(jdbc.queryForList(sql, studentUserId));
    }

    // ================= HELPERS =================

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

    public static boolean toBool(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        if (v instanceof byte[] bytes) return bytes.length > 0 && bytes[0] != 0;
        return "1".equals(String.valueOf(v)) || "true".equalsIgnoreCase(String.valueOf(v));
    }
}
