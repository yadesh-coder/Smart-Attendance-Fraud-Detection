package com.smartattendance.cloud.admin;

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
 * Pure parameterized Spring JDBC repository for Admin CRUD across prod_attendance_*.
 * Never exposes password_hash, template_reference, device_fingerprint_hash, or GPS coordinates.
 */
@Repository
public class AdminRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;
    private final DatabaseDialectHelper dialect;

    public AdminRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas, DatabaseDialectHelper dialect) {
        this.jdbc = jdbc;
        this.schemas = schemas;
        this.dialect = dialect;
    }

    private String db(String base) { return schemas.resolve(base); }
    private String col() { return dialect.crossSchemaCollate(); }

    // ================= METRICS & AUDIT =================

    public long count(String baseSchema, String table) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM " + db(baseSchema) + "." + table, Long.class);
        return n != null ? n : 0L;
    }

    public long countUsersByStatus(String status) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + db("attendance_auth_db") + ".users WHERE UPPER(account_status) = UPPER(?)",
                Long.class, status
        );
        return n != null ? n : 0L;
    }

    public long countActiveAdmins() {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + db("attendance_auth_db") + ".users WHERE UPPER(role) = 'ADMIN' AND UPPER(account_status) = 'ACTIVE'",
                Long.class
        );
        return n != null ? n : 0L;
    }

    public long countActiveFraudAlerts() {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + db("attendance_fraud_db") + ".fraud_assessments WHERE UPPER(decision) IN ('SUSPICIOUS','REJECTED')",
                Long.class
        );
        return n != null ? n : 0L;
    }

    public List<Map<String, Object>> findActivities(int limit, int offset) {
        String sql = "SELECT id, actor_user_id, actor_email, actor_role, action_type, entity_type, entity_id, description, created_at " +
                "FROM " + db("attendance_faculty_db") + ".admin_activities " +
                "ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?";
        return ciList(jdbc.queryForList(sql, limit, offset));
    }

    // ================= USERS / AUTH =================

    public Optional<Map<String, Object>> findUserById(long id) {
        String sql = "SELECT id, email, name, role, account_status, must_change_password, created_at, updated_at " +
                "FROM " + db("attendance_auth_db") + ".users WHERE id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<Map<String, Object>> findAdminProfileById(long id) {
        String sql = "SELECT id, email, name, phone, role, account_status, must_change_password, created_at, updated_at " +
                "FROM " + db("attendance_auth_db") + ".users WHERE id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public void updateAdminProfile(long userId, String name, String phone, boolean updatePhone) {
        if (updatePhone) {
            jdbc.update(
                    "UPDATE " + db("attendance_auth_db") + ".users SET name = ?, phone = ?, updated_at = ? WHERE id = ?",
                    name, phone, TimeUtils.nowUtcTimestamp(), userId
            );
        } else {
            updateUserName(userId, name);
        }
    }

    public Optional<Map<String, Object>> findUserByEmail(String email) {
        String sql = "SELECT id, email, name, role, account_status, must_change_password " +
                "FROM " + db("attendance_auth_db") + ".users WHERE LOWER(email) = LOWER(?) LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, email);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findUsers(String roleFilter, String statusFilter, String search, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, email, name, role, account_status, must_change_password, created_at, updated_at FROM " +
                db("attendance_auth_db") + ".users WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (roleFilter != null && !roleFilter.isBlank()) {
            sql.append(" AND UPPER(role) = UPPER(?)");
            params.add(roleFilter.trim());
        }
        if (statusFilter != null && !statusFilter.isBlank()) {
            sql.append(" AND UPPER(account_status) = UPPER(?)");
            params.add(statusFilter.trim());
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(email) LIKE ? OR LOWER(name) LIKE ?)");
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY id DESC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public long insertUser(String email, String name, String passwordHash, String role, String status, boolean mustChangePassword) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_auth_db") + ".users " +
                "(account_status, created_at, email, name, password_hash, role, updated_at, must_change_password) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        return insertReturningId(sql, status, now, email, name, passwordHash, role, now, mustChangePassword ? 1 : 0);
    }

    public void updateUserName(long userId, String name) {
        jdbc.update(
                "UPDATE " + db("attendance_auth_db") + ".users SET name = ?, updated_at = ? WHERE id = ?",
                name, TimeUtils.nowUtcTimestamp(), userId
        );
    }

    public void updateUserStatus(long userId, String status) {
        jdbc.update(
                "UPDATE " + db("attendance_auth_db") + ".users SET account_status = ?, updated_at = ? WHERE id = ?",
                status, TimeUtils.nowUtcTimestamp(), userId
        );
    }

    public void resetUserPassword(long userId, String newHash) {
        jdbc.update(
                "UPDATE " + db("attendance_auth_db") + ".users SET password_hash = ?, must_change_password = 1, updated_at = ? WHERE id = ?",
                newHash, TimeUtils.nowUtcTimestamp(), userId
        );
    }

    public void deleteUserById(long userId) {
        jdbc.update("DELETE FROM " + db("attendance_auth_db") + ".users WHERE id = ?", userId);
    }

    // ================= DEPARTMENTS =================

    public List<Map<String, Object>> findDepartments(String search, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, name, code, created_at FROM " + db("attendance_faculty_db") + ".departments WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(name) LIKE ? OR LOWER(code) LIKE ?)");
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY name ASC, id ASC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public Optional<Map<String, Object>> findDepartmentById(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, name, code, created_at FROM " + db("attendance_faculty_db") + ".departments WHERE id = ? LIMIT 1",
                id
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<Map<String, Object>> findDepartmentByNameOrCode(String value) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, name, code, created_at FROM " + db("attendance_faculty_db") + ".departments " +
                "WHERE LOWER(name) = LOWER(?) OR LOWER(code) = LOWER(?) LIMIT 1",
                value, value
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public long insertDepartment(String name, String code) {
        String sql = "INSERT INTO " + db("attendance_faculty_db") + ".departments (name, code, created_at) VALUES (?, ?, ?)";
        return insertReturningId(sql, name, code, TimeUtils.nowUtcTimestamp());
    }

    public void updateDepartment(long id, String name, String code) {
        jdbc.update(
                "UPDATE " + db("attendance_faculty_db") + ".departments SET name = ?, code = ? WHERE id = ?",
                name, code, id
        );
    }

    public void deleteDepartment(long id) {
        jdbc.update("DELETE FROM " + db("attendance_faculty_db") + ".departments WHERE id = ?", id);
    }

    public long countDepartmentReferences(String name, String code) {
        long f = countWhereDept(db("attendance_faculty_db") + ".faculty", name, code);
        long s = countWhereDept(db("attendance_faculty_db") + ".subjects", name, code);
        long st = countWhereDept(db("attendance_student_db") + ".students", name, code);
        return f + s + st;
    }

    public long[] departmentRefBreakdown(String name, String code) {
        return new long[]{
                countWhereDept(db("attendance_faculty_db") + ".faculty", name, code),
                countWhereDept(db("attendance_faculty_db") + ".subjects", name, code),
                countWhereDept(db("attendance_student_db") + ".students", name, code)
        };
    }

    private long countWhereDept(String fullTable, String name, String code) {
        Long c = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + fullTable + " WHERE LOWER(department) = LOWER(?) OR LOWER(department) = LOWER(?)",
                Long.class, name, code
        );
        return c != null ? c : 0L;
    }

    // ================= FACULTY =================

    public List<Map<String, Object>> findFacultyList(String search, String department, String status, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "SELECT f.id, f.user_id, f.employee_id, f.full_name, f.email, f.department, f.designation, f.phone, f.status, " +
                "f.created_at, f.updated_at, COUNT(sub.id) AS assigned_subjects_count " +
                "FROM " + db("attendance_faculty_db") + ".faculty f " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub ON sub.faculty_user_id = f.user_id " +
                "WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (department != null && !department.isBlank()) {
            sql.append(" AND LOWER(f.department) = LOWER(?)");
            params.add(department.trim());
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND UPPER(f.status) = UPPER(?)");
            params.add(status.trim());
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(f.full_name) LIKE ? OR LOWER(f.email) LIKE ? OR LOWER(f.employee_id) LIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" GROUP BY f.id, f.user_id, f.employee_id, f.full_name, f.email, f.department, f.designation, f.phone, f.status, f.created_at, f.updated_at");
        sql.append(" ORDER BY f.id DESC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public Optional<Map<String, Object>> findFacultyById(long id) {
        String sql = "SELECT f.id, f.user_id, f.employee_id, f.full_name, f.email, f.department, f.designation, f.phone, f.status, " +
                "f.created_at, f.updated_at, COUNT(sub.id) AS assigned_subjects_count " +
                "FROM " + db("attendance_faculty_db") + ".faculty f " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub ON sub.faculty_user_id = f.user_id " +
                "WHERE f.id = ? " +
                "GROUP BY f.id, f.user_id, f.employee_id, f.full_name, f.email, f.department, f.designation, f.phone, f.status, f.created_at, f.updated_at " +
                "LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<Map<String, Object>> findFacultyByUserId(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, user_id, employee_id, full_name, email, department, designation, phone, status " +
                "FROM " + db("attendance_faculty_db") + ".faculty WHERE user_id = ? LIMIT 1",
                userId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public long insertFaculty(long userId, String employeeId, String fullName, String email, String department, String designation, String phone, String status) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_faculty_db") + ".faculty " +
                "(created_at, department, designation, email, employee_id, full_name, phone, status, updated_at, user_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        return insertReturningId(sql, now, department, designation, email, employeeId, fullName, phone, status, now, userId);
    }

    public void updateFaculty(long id, String employeeId, String fullName, String department, String designation, String phone, String status) {
        jdbc.update(
                "UPDATE " + db("attendance_faculty_db") + ".faculty " +
                "SET employee_id = ?, full_name = ?, department = ?, designation = ?, phone = ?, status = ?, updated_at = ? WHERE id = ?",
                employeeId, fullName, department, designation, phone, status, TimeUtils.nowUtcTimestamp(), id
        );
    }

    public long countSessionsForFaculty(long facultyUserId) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + db("attendance_db") + ".attendance_sessions WHERE faculty_user_id = ?",
                Long.class, facultyUserId
        );
        return n != null ? n : 0L;
    }

    public long countSubjectsForFaculty(long facultyUserId) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + db("attendance_faculty_db") + ".subjects WHERE faculty_user_id = ?",
                Long.class, facultyUserId
        );
        return n != null ? n : 0L;
    }

    public void deleteFacultyById(long id) {
        jdbc.update("DELETE FROM " + db("attendance_faculty_db") + ".faculty WHERE id = ?", id);
    }

    // ================= STUDENTS =================

    public List<Map<String, Object>> findStudents(String search, String department, String semester, String section, String status, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, user_id, student_id, full_name, email, phone, department, course, academic_year, section, status, enrollment_status, created_at, updated_at " +
                "FROM " + db("attendance_student_db") + ".students WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (department != null && !department.isBlank()) {
            sql.append(" AND LOWER(department) = LOWER(?)");
            params.add(department.trim());
        }
        if (semester != null && !semester.isBlank()) {
            sql.append(" AND academic_year = ?");
            params.add(semester.trim());
        }
        if (section != null && !section.isBlank()) {
            sql.append(" AND UPPER(section) = UPPER(?)");
            params.add(section.trim());
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND UPPER(status) = UPPER(?)");
            params.add(status.trim());
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(full_name) LIKE ? OR LOWER(email) LIKE ? OR LOWER(student_id) LIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY id DESC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public Optional<Map<String, Object>> findStudentById(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, user_id, student_id, full_name, email, phone, department, course, academic_year, section, status, enrollment_status, created_at, updated_at " +
                "FROM " + db("attendance_student_db") + ".students WHERE id = ? LIMIT 1",
                id
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Map<Long, String> findLatestFaceStatuses() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT student_id, status, " +
                "CASE WHEN template_reference IS NOT NULL AND CHAR_LENGTH(TRIM(template_reference)) > 0 THEN 1 ELSE 0 END AS has_template " +
                "FROM " + db("attendance_student_db") + ".face_enrollments ORDER BY id ASC"
        );
        Map<Long, String> out = new HashMap<>();
        for (Map<String, Object> r : ciList(rows)) {
            if (r.get("student_id") instanceof Number n) {
                String st = str(r.get("status"), "PENDING").toUpperCase(Locale.ROOT);
                boolean hasTpl = toBool(r.get("has_template"));
                out.put(n.longValue(), ("COMPLETED".equals(st) || "REGISTERED".equals(st)) && hasTpl ? st : "PENDING");
            }
        }
        return out;
    }

    public Map<String, String> findLatestDeviceStatusesByEmail() {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT LOWER(student_email) AS email_key, status, " +
                "CASE WHEN device_fingerprint_hash IS NOT NULL AND CHAR_LENGTH(TRIM(device_fingerprint_hash)) > 0 " +
                "AND UPPER(device_fingerprint_hash) NOT LIKE 'RESET_PENDING_%' THEN 1 ELSE 0 END AS has_hash " +
                "FROM " + db("attendance_device_db") + ".device_enrollments ORDER BY id ASC"
        );
        Map<String, String> out = new HashMap<>();
        for (Map<String, Object> r : ciList(rows)) {
            String key = str(r.get("email_key"), "");
            if (!key.isEmpty()) {
                String st = str(r.get("status"), "PENDING").toUpperCase(Locale.ROOT);
                boolean hasHash = toBool(r.get("has_hash"));
                out.put(key, "COMPLETED".equals(st) && hasHash ? st : "PENDING");
            }
        }
        return out;
    }

    public long insertStudent(long userId, String studentId, String fullName, String email, String phone, String department, String course, String semester, String section, String status) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_student_db") + ".students " +
                "(course, created_at, department, email, enrollment_status, full_name, phone, section, status, student_id, updated_at, user_id, academic_year) " +
                "VALUES (?, ?, ?, ?, 'PENDING', ?, ?, ?, ?, ?, ?, ?, ?)";
        return insertReturningId(sql, course, now, department, email, fullName, phone, section, status, studentId, now, userId, semester);
    }

    public void updateStudent(long id, String studentId, String fullName, String phone, String department, String course, String semester, String section, String status) {
        jdbc.update(
                "UPDATE " + db("attendance_student_db") + ".students " +
                "SET student_id = ?, full_name = ?, phone = ?, department = ?, course = ?, academic_year = ?, section = ?, status = ?, updated_at = ? WHERE id = ?",
                studentId, fullName, phone, department, course, semester, section, status, TimeUtils.nowUtcTimestamp(), id
        );
    }

    public long countHistoryForStudent(long studentUserId) {
        Long a = jdbc.queryForObject("SELECT COUNT(*) FROM " + db("attendance_db") + ".attendance_records WHERE student_user_id = ?", Long.class, studentUserId);
        Long v = jdbc.queryForObject("SELECT COUNT(*) FROM " + db("attendance_db") + ".attendance_verification_attempts WHERE student_user_id = ?", Long.class, studentUserId);
        Long f = jdbc.queryForObject("SELECT COUNT(*) FROM " + db("attendance_fraud_db") + ".fraud_assessments WHERE student_user_id = ?", Long.class, studentUserId);
        return (a != null ? a : 0L) + (v != null ? v : 0L) + (f != null ? f : 0L);
    }

    public void deleteStudentAndEnrollments(long studentId, long studentUserId, String email) {
        jdbc.update("DELETE FROM " + db("attendance_student_db") + ".face_enrollments WHERE student_id = ?", studentId);
        jdbc.update("DELETE FROM " + db("attendance_student_db") + ".device_enrollments WHERE student_id = ?", studentId);
        jdbc.update("DELETE FROM " + db("attendance_device_db") + ".device_enrollments WHERE LOWER(student_email) = LOWER(?)", email);
        jdbc.update("DELETE FROM " + db("attendance_faculty_db") + ".student_subject_assignments WHERE student_user_id = ?", studentUserId);
        jdbc.update("DELETE FROM " + db("attendance_student_db") + ".students WHERE id = ?", studentId);
    }

    // ================= SUBJECTS & ASSIGNMENTS =================

    public List<Map<String, Object>> findSubjects(String search, String department, String semester, String section, String status, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "SELECT sub.id, sub.subject_id, sub.subject_code, sub.subject_name, sub.department, sub.course, " +
                "sub.academic_year, sub.semester, sub.section, sub.faculty_user_id, sub.status, " +
                "COALESCE(f.full_name, 'Not Assigned') AS faculty_name " +
                "FROM " + db("attendance_faculty_db") + ".subjects sub " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON sub.faculty_user_id = f.user_id " +
                "WHERE 1=1"
        );
        List<Object> params = new ArrayList<>();
        if (department != null && !department.isBlank()) {
            sql.append(" AND LOWER(sub.department) = LOWER(?)");
            params.add(department.trim());
        }
        if (semester != null && !semester.isBlank()) {
            sql.append(" AND sub.semester = ?");
            params.add(semester.trim());
        }
        if (section != null && !section.isBlank()) {
            sql.append(" AND UPPER(sub.section) = UPPER(?)");
            params.add(section.trim());
        }
        if (status != null && !status.isBlank()) {
            sql.append(" AND UPPER(sub.status) = UPPER(?)");
            params.add(status.trim());
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(sub.subject_code) LIKE ? OR LOWER(sub.subject_name) LIKE ? OR LOWER(sub.subject_id) LIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY sub.id DESC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public Optional<Map<String, Object>> findSubjectByIdOrCode(String idOrSubjectId) {
        String base = "SELECT sub.id, sub.subject_id, sub.subject_code, sub.subject_name, sub.department, sub.course, " +
                "sub.academic_year, sub.semester, sub.section, sub.faculty_user_id, sub.status, " +
                "COALESCE(f.full_name, 'Not Assigned') AS faculty_name " +
                "FROM " + db("attendance_faculty_db") + ".subjects sub " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON sub.faculty_user_id = f.user_id ";
        List<Map<String, Object>> rows = jdbc.queryForList(base + "WHERE sub.subject_id = ? LIMIT 1", idOrSubjectId);
        if (rows.isEmpty()) {
            try {
                long numId = Long.parseLong(idOrSubjectId);
                rows = jdbc.queryForList(base + "WHERE sub.id = ? LIMIT 1", numId);
            } catch (NumberFormatException ignored) {}
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public boolean existsDuplicateSubject(String subjectCode, String department, String semester, String section, Long excludeId) {
        StringBuilder sql = new StringBuilder(
                "SELECT COUNT(*) FROM " + db("attendance_faculty_db") + ".subjects " +
                "WHERE UPPER(subject_code) = UPPER(?) AND LOWER(department) = LOWER(?) AND semester = ? AND UPPER(section) = UPPER(?)"
        );
        List<Object> params = new ArrayList<>(List.of(subjectCode, department, semester, section));
        if (excludeId != null) {
            sql.append(" AND id <> ?");
            params.add(excludeId);
        }
        Long c = jdbc.queryForObject(sql.toString(), Long.class, params.toArray());
        return c != null && c > 0;
    }

    public long insertSubject(String subjectId, String code, String name, String department, String course, String academicYear, String semester, String section, long facultyUserId, String status) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_faculty_db") + ".subjects " +
                "(academic_year, course, created_at, department, faculty_user_id, section, semester, status, subject_code, subject_id, subject_name, updated_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        return insertReturningId(sql, academicYear, course, now, department, facultyUserId, section, semester, status, code, subjectId, name, now);
    }

    public void updateSubject(long id, String code, String name, String department, String course, String academicYear, String semester, String section, long facultyUserId, String status) {
        jdbc.update(
                "UPDATE " + db("attendance_faculty_db") + ".subjects " +
                "SET subject_code = ?, subject_name = ?, department = ?, course = ?, academic_year = ?, semester = ?, section = ?, faculty_user_id = ?, status = ?, updated_at = ? WHERE id = ?",
                code, name, department, course, academicYear, semester, section, facultyUserId, status, TimeUtils.nowUtcTimestamp(), id
        );
    }

    public void syncSessionSubjectMetadata(String subjectId, String code, String name) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_sessions SET subject_code = ?, subject_name = ?, updated_at = ? WHERE subject_id = ?",
                code, name, TimeUtils.nowUtcTimestamp(), subjectId
        );
    }

    public long countSessionsForSubject(String subjectId) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM " + db("attendance_db") + ".attendance_sessions WHERE subject_id = ?",
                Long.class, subjectId
        );
        return n != null ? n : 0L;
    }

    public void deleteSubjectAndAssignments(long id, String subjectId) {
        jdbc.update("DELETE FROM " + db("attendance_faculty_db") + ".student_subject_assignments WHERE subject_id = ?", subjectId);
        jdbc.update("DELETE FROM " + db("attendance_faculty_db") + ".subjects WHERE id = ?", id);
    }

    public void upsertStudentSubjectAssignment(String subjectId, long studentUserId) {
        int updated = jdbc.update(
                "UPDATE " + db("attendance_faculty_db") + ".student_subject_assignments " +
                "SET status = 'ACTIVE', updated_at = ? WHERE subject_id = ? AND student_user_id = ?",
                TimeUtils.nowUtcTimestamp(), subjectId, studentUserId
        );
        if (updated == 0) {
            Timestamp now = TimeUtils.nowUtcTimestamp();
            jdbc.update(
                    "INSERT INTO " + db("attendance_faculty_db") + ".student_subject_assignments " +
                    "(subject_id, student_user_id, status, assigned_at, updated_at) VALUES (?, ?, 'ACTIVE', ?, ?)",
                    subjectId, studentUserId, now, now
            );
        }
    }

    public int removeStudentSubjectAssignment(String subjectId, long studentUserId) {
        return jdbc.update(
                "DELETE FROM " + db("attendance_faculty_db") + ".student_subject_assignments WHERE subject_id = ? AND student_user_id = ?",
                subjectId, studentUserId
        );
    }

    public List<Map<String, Object>> findSubjectEnrollments(String subjectId) {
        String sql = "SELECT a.student_user_id, a.status, a.assigned_at, stu.id AS student_profile_id, " +
                "stu.student_id, stu.full_name, stu.email, stu.department, stu.academic_year AS semester, stu.section " +
                "FROM " + db("attendance_faculty_db") + ".student_subject_assignments a " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON a.student_user_id = stu.user_id " +
                "WHERE a.subject_id = ? AND UPPER(a.status) = 'ACTIVE' ORDER BY stu.full_name ASC";
        return ciList(jdbc.queryForList(sql, subjectId));
    }

    // ================= SYSTEM SETTINGS =================

    public List<Map<String, Object>> findAllSettings() {
        return ciList(jdbc.queryForList(
                "SELECT setting_key, setting_value, updated_by, updated_at, version FROM " +
                db("attendance_faculty_db") + ".system_settings ORDER BY setting_key ASC"
        ));
    }

    public int updateSetting(String key, String value, String updatedBy) {
        return jdbc.update(
                "UPDATE " + db("attendance_faculty_db") + ".system_settings " +
                "SET setting_value = ?, updated_by = ?, updated_at = ?, version = version + 1 WHERE setting_key = ?",
                value, updatedBy, TimeUtils.nowUtcTimestamp(), key
        );
    }

    // ================= FRAUD MONITORING (READ-ONLY) =================

    public List<Map<String, Object>> findFraudAlerts(String riskLevel, String decision, String department, int limit, int offset) {
        StringBuilder sql = new StringBuilder(
                "SELECT fa.id, fa.assessment_id, fa.attempt_id, fa.session_id, fa.student_user_id, " +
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
                "LEFT JOIN " + db("attendance_db") + ".attendance_sessions s ON fa.session_id" + col() + " = s.session_id" + col() + " " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON fa.student_user_id = stu.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_records ar ON fa.attempt_id" + col() + " = ar.verification_attempt_id" + col() + " " +
                "LEFT JOIN " + db("attendance_ml_db") + ".ml_attendance_features ml ON fa.attempt_id" + col() + " = ml.attempt_id" + col() + " AND ml.feature_version" + col() + " = 'v1' " +
                "WHERE UPPER(fa.decision) IN ('SUSPICIOUS','REJECTED')"
        );
        List<Object> params = new ArrayList<>();
        if (riskLevel != null && !riskLevel.isBlank()) {
            sql.append(" AND UPPER(fa.risk_level) = UPPER(?)");
            params.add(riskLevel.trim());
        }
        if (decision != null && !decision.isBlank()) {
            sql.append(" AND UPPER(fa.decision) = UPPER(?)");
            params.add(decision.trim());
        }
        if (department != null && !department.isBlank()) {
            sql.append(" AND LOWER(stu.department) = LOWER(?)");
            params.add(department.trim());
        }
        sql.append(" ORDER BY fa.id DESC LIMIT ? OFFSET ?");
        params.add(limit);
        params.add(offset);
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public Optional<Map<String, Object>> findFraudAlertById(String id) {
        String sql = "SELECT fa.id, fa.assessment_id, fa.attempt_id, fa.session_id, fa.student_user_id, " +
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
                "LEFT JOIN " + db("attendance_db") + ".attendance_sessions s ON fa.session_id" + col() + " = s.session_id" + col() + " " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".faculty f ON s.faculty_user_id = f.user_id " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON fa.student_user_id = stu.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_records ar ON fa.attempt_id" + col() + " = ar.verification_attempt_id" + col() + " " +
                "LEFT JOIN " + db("attendance_ml_db") + ".ml_attendance_features ml ON fa.attempt_id" + col() + " = ml.attempt_id" + col() + " AND ml.feature_version" + col() + " = 'v1' " +
                "WHERE CAST(fa.id AS CHAR) = ? OR fa.assessment_id = ? OR fa.attempt_id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, id, id, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findTriggeredRules(String assessmentId) {
        return ciList(jdbc.queryForList(
                "SELECT rule_code, rule_description, severity FROM " + db("attendance_fraud_db") +
                ".triggered_rules WHERE assessment_id = ? AND rule_code <> 'SUPERSEDED' ORDER BY id ASC",
                assessmentId
        ));
    }

    // ================= HELPERS =================

    private long insertReturningId(String sql, Object... args) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) {
                ps.setObject(i + 1, args[i]);
            }
            return ps;
        }, kh);
        Number key = kh.getKey();
        if (key == null) throw new IllegalStateException("Insert did not return a generated key.");
        return key.longValue();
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

    public static boolean toBool(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        if (v instanceof byte[] bytes) return bytes.length > 0 && bytes[0] != 0;
        return "1".equals(String.valueOf(v)) || "true".equalsIgnoreCase(String.valueOf(v));
    }
}
