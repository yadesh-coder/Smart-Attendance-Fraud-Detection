package com.smartattendance.demo.repository;

import com.smartattendance.demo.config.DemoSchemaProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Connection;
import java.util.*;

/**
 * Pure parameterized read-only JDBC repository across the strict demo_ schema allowlist.
 * NEVER selects biometric templates (template_reference), precise GPS coordinates
 * (latitude, longitude), device fingerprints (device_fingerprint_hash), or QR tokens.
 * Password hash is loaded ONLY by findAuthUserByEmail for in-memory BCrypt verification
 * and is never included in any API response.
 */
@Repository
public class DemoReadRepository {

    private final JdbcTemplate jdbc;
    private final DemoSchemaProperties schemas;
    private volatile Boolean isH2;

    public DemoReadRepository(JdbcTemplate jdbc, DemoSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    private String db(String base) {
        return schemas.resolve(base);
    }

    private String col() {
        Boolean cached = isH2;
        if (cached == null) {
            boolean detectedH2 = Boolean.TRUE.equals(jdbc.execute((Connection c) -> {
                String name = c.getMetaData().getDatabaseProductName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("h2");
            }));
            isH2 = detectedH2;
            cached = detectedH2;
        }
        return cached ? "" : " COLLATE utf8mb4_0900_ai_ci";
    }

    public boolean pingDatabase() {
        Integer one = jdbc.queryForObject("SELECT 1", Integer.class);
        return one != null && one == 1;
    }

    public Optional<Map<String, Object>> findAuthUserByEmail(String email) {
        String sql = "SELECT id, email, name, role, account_status, password_hash " +
                "FROM " + db("attendance_auth_db") + ".users WHERE LOWER(email) = LOWER(?) LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, email);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<Map<String, Object>> findStudentByUserId(long userId) {
        String sql = "SELECT id, user_id, student_id, full_name, email, department, course, " +
                "academic_year, section, status, enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students WHERE user_id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<Map<String, Object>> findStudentById(long id) {
        String sql = "SELECT id, user_id, student_id, full_name, email, department, course, " +
                "academic_year, section, status, enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students WHERE id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findAllStudents() {
        String sql = "SELECT id, user_id, student_id, full_name, email, department, course, " +
                "academic_year, section, status, enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students ORDER BY id DESC";
        return ciList(jdbc.queryForList(sql));
    }

    public Map<Long, String> findLatestFaceStatuses() {
        String sql = "SELECT student_id, status FROM " + db("attendance_student_db") + ".v_ro_face_enrollments ORDER BY id ASC";
        Map<Long, String> out = new HashMap<>();
        for (Map<String, Object> r : ciList(jdbc.queryForList(sql))) {
            Object sid = r.get("student_id");
            if (sid instanceof Number n) {
                out.put(n.longValue(), strVal(r.get("status"), "PENDING").toUpperCase());
            }
        }
        return out;
    }

    public Map<String, String> findLatestDeviceStatusesByEmail() {
        String sql = "SELECT LOWER(student_email) AS email_key, status FROM " +
                db("attendance_device_db") + ".v_ro_device_enrollments ORDER BY id ASC";
        Map<String, String> out = new HashMap<>();
        for (Map<String, Object> r : ciList(jdbc.queryForList(sql))) {
            String key = strVal(r.get("email_key"), "");
            if (!key.isEmpty()) {
                out.put(key, strVal(r.get("status"), "PENDING").toUpperCase());
            }
        }
        return out;
    }

    public List<Map<String, Object>> findAttendanceHistoryByStudentUserId(long studentUserId) {
        String sql = "SELECT r.id, r.session_id, r.student_user_id, r.attendance_status, r.decision, " +
                "r.marked_at, r.verification_attempt_id, " +
                "s.subject_id, s.subject_code, s.subject_name, s.session_date, s.start_time, s.end_time, " +
                "f.full_name AS faculty_name, " +
                "va.overall_status AS verification_status " +
                "FROM " + db("attendance_db") + ".attendance_records r " +
                "LEFT JOIN " + db("attendance_db") + ".v_ro_attendance_sessions s ON r.session_id = s.session_id " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_verification_attempts va " +
                "ON r.verification_attempt_id = va.attempt_id " +
                "WHERE r.student_user_id = ? " +
                "ORDER BY r.marked_at DESC, r.id DESC";
        return ciList(jdbc.queryForList(sql, studentUserId));
    }

    public List<Map<String, Object>> findLiveSessions() {
        String sql = "SELECT id, session_id, subject_id, subject_code, subject_name, faculty_user_id, " +
                "session_date, start_time, end_time, status, allowed_radius_meters, created_at " +
                "FROM " + db("attendance_db") + ".v_ro_attendance_sessions " +
                "WHERE UPPER(status) = 'LIVE' ORDER BY id DESC";
        return ciList(jdbc.queryForList(sql));
    }

    public List<String> findAssignedSubjectIdsForStudent(long studentUserId) {
        String sql = "SELECT subject_id FROM " + db("attendance_faculty_db") +
                ".student_subject_assignments WHERE student_user_id = ? AND UPPER(status) = 'ACTIVE'";
        return jdbc.queryForList(sql, String.class, studentUserId);
    }

    public Optional<Map<String, Object>> findFacultyByUserId(long userId) {
        String sql = "SELECT id, user_id, employee_id, full_name, email, department, designation, status " +
                "FROM " + db("attendance_faculty_db") + ".faculty WHERE user_id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<Map<String, Object>> findFacultyById(long id) {
        String sql = "SELECT id, user_id, employee_id, full_name, email, department, designation, status " +
                "FROM " + db("attendance_faculty_db") + ".faculty WHERE id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findAllFacultyWithSubjectCounts() {
        String sql = "SELECT f.id, f.user_id, f.employee_id, f.full_name, f.email, f.department, " +
                "f.designation, f.status, COUNT(sub.id) AS assigned_subjects_count " +
                "FROM " + db("attendance_faculty_db") + ".faculty f " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub ON sub.faculty_user_id = f.user_id " +
                "GROUP BY f.id, f.user_id, f.employee_id, f.full_name, f.email, f.department, f.designation, f.status " +
                "ORDER BY f.id DESC";
        return ciList(jdbc.queryForList(sql));
    }

    public List<Map<String, Object>> findSubjectsByFacultyUserId(long facultyUserId) {
        String sql = "SELECT id, subject_id, subject_code, subject_name, department, course, " +
                "academic_year, semester, section, faculty_user_id, status " +
                "FROM " + db("attendance_faculty_db") + ".subjects WHERE faculty_user_id = ? ORDER BY id DESC";
        return ciList(jdbc.queryForList(sql, facultyUserId));
    }

    public List<Map<String, Object>> findAllSubjects() {
        String sql = "SELECT sub.id, sub.subject_id, sub.subject_code, sub.subject_name, sub.department, " +
                "sub.course, sub.academic_year, sub.semester, sub.section, sub.faculty_user_id, sub.status, " +
                "COALESCE(f.full_name, 'Unassigned') AS faculty_name " +
                "FROM " + db("attendance_faculty_db") + ".subjects sub " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON sub.faculty_user_id = f.user_id " +
                "ORDER BY sub.id DESC";
        return ciList(jdbc.queryForList(sql));
    }

    public Optional<Map<String, Object>> findSubjectById(long id) {
        String sql = "SELECT sub.id, sub.subject_id, sub.subject_code, sub.subject_name, sub.department, " +
                "sub.course, sub.academic_year, sub.semester, sub.section, sub.faculty_user_id, sub.status, " +
                "COALESCE(f.full_name, 'Unassigned') AS faculty_name " +
                "FROM " + db("attendance_faculty_db") + ".subjects sub " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON sub.faculty_user_id = f.user_id " +
                "WHERE sub.id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findAssignedStudentsForFaculty(long facultyUserId) {
        String sql = "SELECT DISTINCT stu.id, stu.user_id, stu.student_id, stu.full_name, stu.email, " +
                "stu.department, stu.course, stu.academic_year, stu.section, stu.status, stu.enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students stu " +
                "JOIN " + db("attendance_faculty_db") + ".student_subject_assignments a ON stu.user_id = a.student_user_id " +
                "JOIN " + db("attendance_faculty_db") + ".subjects sub ON a.subject_id = sub.subject_id " +
                "WHERE sub.faculty_user_id = ? AND UPPER(a.status) = 'ACTIVE' " +
                "ORDER BY stu.id DESC";
        return ciList(jdbc.queryForList(sql, facultyUserId));
    }

    public List<Map<String, Object>> findSessionsByFacultyUserId(long facultyUserId) {
        String sql = "SELECT s.id, s.session_id, s.subject_id, s.subject_code, s.subject_name, " +
                "s.faculty_user_id, s.session_date, s.start_time, s.end_time, s.status, " +
                "s.allowed_radius_meters, s.created_at, " +
                "sub.department AS department, sub.semester AS semester, sub.section AS section, " +
                "COUNT(CASE WHEN UPPER(r.attendance_status) = 'PRESENT' THEN 1 END) AS attended_count " +
                "FROM " + db("attendance_db") + ".v_ro_attendance_sessions s " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub " +
                "ON s.subject_id" + col() + " = sub.subject_id" + col() + " " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_records r ON s.session_id = r.session_id " +
                "WHERE s.faculty_user_id = ? " +
                "GROUP BY s.id, s.session_id, s.subject_id, s.subject_code, s.subject_name, " +
                "s.faculty_user_id, s.session_date, s.start_time, s.end_time, s.status, " +
                "s.allowed_radius_meters, s.created_at, " +
                "sub.department, sub.semester, sub.section " +
                "ORDER BY s.session_date DESC, s.start_time DESC, s.id DESC";
        return ciList(jdbc.queryForList(sql, facultyUserId));
    }

    public Optional<Map<String, Object>> findSessionByIdentifier(String idOrSessionId) {
        String sql = "SELECT s.id, s.session_id, s.subject_id, s.subject_code, s.subject_name, " +
                "s.faculty_user_id, s.session_date, s.start_time, s.end_time, s.status, " +
                "s.allowed_radius_meters, s.created_at, " +
                "sub.department AS department, sub.semester AS semester, sub.section AS section " +
                "FROM " + db("attendance_db") + ".v_ro_attendance_sessions s " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub " +
                "ON s.subject_id" + col() + " = sub.subject_id" + col() + " " +
                "WHERE s.session_id = ? OR CAST(s.id AS CHAR) = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, idOrSessionId, idOrSessionId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findAttendanceRecordsBySessionIds(List<String> sessionIds) {
        if (sessionIds.isEmpty()) return List.of();
        String placeholders = String.join(",", Collections.nCopies(sessionIds.size(), "?"));
        String sql = "SELECT r.id, r.session_id, r.student_user_id, r.attendance_status, r.decision, " +
                "r.marked_at, r.verification_attempt_id, " +
                "COALESCE(stu.full_name, 'Student') AS student_name, " +
                "COALESCE(stu.student_id, '') AS student_roll_number, " +
                "COALESCE(stu.department, '') AS department, " +
                "COALESCE(stu.academic_year, '') AS semester, " +
                "COALESCE(stu.section, '') AS section " +
                "FROM " + db("attendance_db") + ".attendance_records r " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON r.student_user_id = stu.user_id " +
                "WHERE r.session_id IN (" + placeholders + ") " +
                "ORDER BY r.marked_at DESC, r.id DESC";
        return ciList(jdbc.queryForList(sql, sessionIds.toArray()));
    }

    public List<Map<String, Object>> findAllDepartments() {
        String sql = "SELECT id, name, code, created_at FROM " + db("attendance_faculty_db") +
                ".departments ORDER BY name ASC";
        return ciList(jdbc.queryForList(sql));
    }

    public List<Map<String, Object>> findAdminActivities(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 50));
        String sql = "SELECT id, actor_user_id, actor_email, actor_role, action_type, " +
                "entity_type, entity_id, description, created_at " +
                "FROM " + db("attendance_faculty_db") + ".admin_activities " +
                "ORDER BY created_at DESC, id DESC LIMIT ?";
        return ciList(jdbc.queryForList(sql, safeLimit));
    }

    public List<Map<String, Object>> findSystemSettings() {
        String sql = "SELECT setting_key, setting_value, updated_by, updated_at " +
                "FROM " + db("attendance_faculty_db") + ".system_settings ORDER BY setting_key ASC";
        return ciList(jdbc.queryForList(sql));
    }

    public List<Map<String, Object>> findFraudAlerts(Long facultyUserIdOrNull) {
        String base = "SELECT fa.id, fa.assessment_id, fa.attempt_id, fa.session_id, fa.student_user_id, " +
                "COALESCE(stu.full_name, CONCAT('Student #', fa.student_user_id)) AS student_name, " +
                "COALESCE(stu.student_id, '') AS student_roll, " +
                "COALESCE(stu.department, '') AS department, " +
                "COALESCE(f.full_name, 'Faculty') AS faculty_name, " +
                "COALESCE(s.subject_name, s.subject_id) AS subject_name, " +
                "COALESCE(s.subject_code, s.subject_id) AS subject_code, " +
                "s.session_date, s.start_time AS session_time, " +
                "COALESCE(ar.attendance_status, fa.decision) AS attendance_status, " +
                "fa.decision, fa.risk_level, fa.created_at, " +
                "fa.qr_status, fa.face_status, fa.location_status, fa.device_status, " +
                "COALESCE(fa.ml_anomaly_score, ml.anomaly_score) AS ml_anomaly_score, " +
                "COALESCE(fa.ml_anomaly_label, ml.anomaly_label) AS ml_anomaly_label " +
                "FROM " + db("attendance_fraud_db") + ".fraud_assessments fa " +
                "LEFT JOIN " + db("attendance_db") + ".v_ro_attendance_sessions s ON fa.session_id" + col() + " = s.session_id" + col() + " " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON fa.student_user_id = stu.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_records ar ON fa.attempt_id" + col() + " = ar.verification_attempt_id" + col() + " " +
                "LEFT JOIN " + db("attendance_ml_db") + ".v_ro_ml_attendance_features ml ON fa.attempt_id" + col() + " = ml.attempt_id" + col() + " AND ml.feature_version" + col() + " = 'v1' ";
        if (facultyUserIdOrNull != null) {
            return ciList(jdbc.queryForList(
                    base + "WHERE s.faculty_user_id = ? AND fa.decision IN ('SUSPICIOUS', 'REJECTED') ORDER BY fa.id DESC LIMIT 50",
                    facultyUserIdOrNull
            ));
        }
        return ciList(jdbc.queryForList(
                base + "WHERE fa.decision IN ('SUSPICIOUS', 'REJECTED') ORDER BY fa.id DESC LIMIT 50"
        ));
    }

    public Optional<Map<String, Object>> findFraudAlertById(String id, Long facultyUserIdOrNull) {
        String base = "SELECT fa.id, fa.assessment_id, fa.attempt_id, fa.session_id, fa.student_user_id, " +
                "COALESCE(stu.full_name, CONCAT('Student #', fa.student_user_id)) AS student_name, " +
                "COALESCE(stu.student_id, '') AS student_roll, " +
                "COALESCE(stu.department, '') AS department, " +
                "COALESCE(f.full_name, 'Faculty') AS faculty_name, " +
                "COALESCE(s.subject_name, s.subject_id) AS subject_name, " +
                "COALESCE(s.subject_code, s.subject_id) AS subject_code, " +
                "s.session_date, s.start_time AS session_time, " +
                "COALESCE(ar.attendance_status, fa.decision) AS attendance_status, " +
                "fa.decision, fa.risk_level, fa.created_at, " +
                "fa.qr_status, fa.face_status, fa.location_status, fa.device_status, " +
                "COALESCE(fa.ml_anomaly_score, ml.anomaly_score) AS ml_anomaly_score, " +
                "COALESCE(fa.ml_anomaly_label, ml.anomaly_label) AS ml_anomaly_label " +
                "FROM " + db("attendance_fraud_db") + ".fraud_assessments fa " +
                "LEFT JOIN " + db("attendance_db") + ".v_ro_attendance_sessions s ON fa.session_id" + col() + " = s.session_id" + col() + " " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON fa.student_user_id = stu.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_records ar ON fa.attempt_id" + col() + " = ar.verification_attempt_id" + col() + " " +
                "LEFT JOIN " + db("attendance_ml_db") + ".v_ro_ml_attendance_features ml ON fa.attempt_id" + col() + " = ml.attempt_id" + col() + " AND ml.feature_version" + col() + " = 'v1' ";
        List<Map<String, Object>> rows;
        if (facultyUserIdOrNull != null) {
            rows = jdbc.queryForList(
                    base + "WHERE s.faculty_user_id = ? AND (CAST(fa.id AS CHAR) = ? OR fa.assessment_id = ? OR fa.attempt_id = ?) LIMIT 1",
                    facultyUserIdOrNull, id, id, id
            );
        } else {
            rows = jdbc.queryForList(
                    base + "WHERE CAST(fa.id AS CHAR) = ? OR fa.assessment_id = ? OR fa.attempt_id = ? LIMIT 1",
                    id, id, id
            );
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findTriggeredRulesByAssessmentId(String assessmentId) {
        String sql = "SELECT rule_code, rule_description, severity FROM " +
                db("attendance_fraud_db") + ".triggered_rules WHERE assessment_id = ? ORDER BY id ASC";
        return ciList(jdbc.queryForList(sql, assessmentId));
    }

    public long countTable(String baseSchema, String table) {
        // Table identifiers are strictly internal constants from callers only.
        Long count = jdbc.queryForObject("SELECT COUNT(*) FROM " + db(baseSchema) + "." + table, Long.class);
        return count != null ? count : 0L;
    }

    public long countActiveFraudAlerts() {
        Long count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + db("attendance_fraud_db") + ".fraud_assessments WHERE decision IN ('SUSPICIOUS', 'REJECTED')",
                Long.class
        );
        return count != null ? count : 0L;
    }

    private static Map<String, Object> ciMap(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (e.getKey() != null) {
                out.put(e.getKey().toLowerCase(), e.getValue());
            }
        }
        return out;
    }

    private static List<Map<String, Object>> ciList(List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            out.add(ciMap(r));
        }
        return out;
    }

    public static String strVal(Object v, String fallback) {
        return v == null ? fallback : String.valueOf(v).trim();
    }
}
