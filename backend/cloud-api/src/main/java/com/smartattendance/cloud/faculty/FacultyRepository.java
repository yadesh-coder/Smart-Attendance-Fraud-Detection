package com.smartattendance.cloud.faculty;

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

@Repository
public class FacultyRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;
    private final DatabaseDialectHelper dialect;

    public FacultyRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas, DatabaseDialectHelper dialect) {
        this.jdbc = jdbc;
        this.schemas = schemas;
        this.dialect = dialect;
    }

    private String db(String base) { return schemas.resolve(base); }
    private String col() { return dialect.crossSchemaCollate(); }

    // ================= PROFILE & SETTINGS =================

    public Optional<Map<String, Object>> findFacultyProfileByUserId(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, user_id, employee_id, full_name, email, department, designation, phone, status " +
                "FROM " + db("attendance_faculty_db") + ".faculty WHERE user_id = ? LIMIT 1", userId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public void updateFacultyContact(long userId, String fullName, String phone) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        jdbc.update(
                "UPDATE " + db("attendance_faculty_db") + ".faculty SET full_name = ?, phone = ?, updated_at = ? WHERE user_id = ?",
                fullName, phone, now, userId
        );
        jdbc.update(
                "UPDATE " + db("attendance_auth_db") + ".users SET name = ?, updated_at = ? WHERE id = ?",
                fullName, now, userId
        );
    }

    public Map<String, String> findSettingsMap() {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT setting_key, setting_value FROM " + db("attendance_faculty_db") + ".system_settings"
        ));
        Map<String, String> map = new HashMap<>();
        for (Map<String, Object> r : rows) {
            map.put(str(r.get("setting_key"), ""), str(r.get("setting_value"), ""));
        }
        return map;
    }

    // ================= SUBJECTS =================

    public List<Map<String, Object>> findSubjectsByFaculty(long facultyUserId, String search, String department, String semester, String section) {
        StringBuilder sql = new StringBuilder(
                "SELECT id, subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status " +
                "FROM " + db("attendance_faculty_db") + ".subjects WHERE faculty_user_id = ?"
        );
        List<Object> params = new ArrayList<>();
        params.add(facultyUserId);
        if (department != null && !department.isBlank()) { sql.append(" AND LOWER(department) = LOWER(?)"); params.add(department.trim()); }
        if (semester != null && !semester.isBlank()) { sql.append(" AND semester = ?"); params.add(semester.trim()); }
        if (section != null && !section.isBlank()) { sql.append(" AND UPPER(section) = UPPER(?)"); params.add(section.trim()); }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(subject_code) LIKE ? OR LOWER(subject_name) LIKE ? OR LOWER(subject_id) LIKE ?)");
            params.add(like); params.add(like); params.add(like);
        }
        sql.append(" ORDER BY id DESC");
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public Optional<Map<String, Object>> findSubjectByIdentifier(String idOrSubjectId) {
        String base = "SELECT id, subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status " +
                "FROM " + db("attendance_faculty_db") + ".subjects ";
        List<Map<String, Object>> rows = jdbc.queryForList(base + "WHERE subject_id = ? LIMIT 1", idOrSubjectId);
        if (rows.isEmpty()) {
            try {
                rows = jdbc.queryForList(base + "WHERE id = ? LIMIT 1", Long.parseLong(idOrSubjectId));
            } catch (NumberFormatException ignored) {}
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    // ================= ELIGIBILITY & STUDENTS =================

    public List<Map<String, Object>> findExplicitAssignments(String subjectId) {
        return ciList(jdbc.queryForList(
                "SELECT student_user_id, assigned_at FROM " + db("attendance_faculty_db") +
                ".student_subject_assignments WHERE subject_id = ? AND UPPER(status) = 'ACTIVE'",
                subjectId
        ));
    }

    public List<Map<String, Object>> findStudentsByUserIds(List<Long> userIds, boolean activeOnly) {
        if (userIds == null || userIds.isEmpty()) return List.of();
        String ph = String.join(",", Collections.nCopies(userIds.size(), "?"));
        String sql = "SELECT id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students WHERE user_id IN (" + ph + ")" +
                (activeOnly ? " AND UPPER(status) = 'ACTIVE'" : "") + " ORDER BY full_name ASC";
        return ciList(jdbc.queryForList(sql, userIds.toArray()));
    }

    public List<Map<String, Object>> findStudentsByCohort(String department, String semester, String section, boolean activeOnly) {
        String sql = "SELECT id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students " +
                "WHERE LOWER(department) = LOWER(?) AND academic_year = ? AND UPPER(section) = UPPER(?)" +
                (activeOnly ? " AND UPPER(status) = 'ACTIVE'" : "") + " ORDER BY full_name ASC";
        return ciList(jdbc.queryForList(sql, department, semester, section));
    }

    public Optional<Map<String, Object>> findStudentById(long id) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status " +
                "FROM " + db("attendance_student_db") + ".students WHERE id = ? LIMIT 1", id
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Map<Long, String> findLatestFaceStatuses() {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT student_id, status, CASE WHEN template_reference IS NOT NULL AND CHAR_LENGTH(TRIM(template_reference)) > 0 THEN 1 ELSE 0 END AS has_tpl " +
                "FROM " + db("attendance_student_db") + ".face_enrollments ORDER BY id ASC"
        ));
        Map<Long, String> out = new HashMap<>();
        for (Map<String, Object> r : rows) {
            if (r.get("student_id") instanceof Number n) {
                String st = str(r.get("status"), "PENDING").toUpperCase(Locale.ROOT);
                out.put(n.longValue(), ("COMPLETED".equals(st) || "REGISTERED".equals(st)) && toBool(r.get("has_tpl")) ? st : "PENDING");
            }
        }
        return out;
    }

    public Map<String, String> findLatestDeviceStatusesByEmail() {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT LOWER(student_email) AS email_key, status, " +
                "CASE WHEN device_fingerprint_hash IS NOT NULL AND CHAR_LENGTH(TRIM(device_fingerprint_hash)) > 0 " +
                "AND UPPER(device_fingerprint_hash) NOT LIKE 'RESET_PENDING_%' THEN 1 ELSE 0 END AS has_hash " +
                "FROM " + db("attendance_device_db") + ".device_enrollments ORDER BY id ASC"
        ));
        Map<String, String> out = new HashMap<>();
        for (Map<String, Object> r : rows) {
            String key = str(r.get("email_key"), "");
            if (!key.isEmpty()) {
                String st = str(r.get("status"), "PENDING").toUpperCase(Locale.ROOT);
                out.put(key, "COMPLETED".equals(st) && toBool(r.get("has_hash")) ? st : "PENDING");
            }
        }
        return out;
    }

    // ================= SESSIONS =================

    public long insertSession(
            String sessionId, String subjectId, String subjectCode, String subjectName,
            long facultyUserId, String sessionDate, String startTime, String endTime,
            String status, Double lat, Double lon, Double accuracy, String locSource, Long locTs,
            Double radius, String qrHash, String plainQr, String manualCode,
            Timestamp qrIssuedAt, Timestamp qrExpiresAt
    ) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        String sql = "INSERT INTO " + db("attendance_db") + ".attendance_sessions " +
                "(created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, " +
                "session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, " +
                "location_source, location_timestamp, allowed_radius_meters, qr_token_hash, plaintext_qr_token, " +
                "attendance_code, qr_issued_at, qr_expires_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            Object[] args = {now, now, sessionId, subjectId, subjectCode, subjectName, facultyUserId,
                    sessionDate, startTime, endTime, status, lat, lon, accuracy, locSource, locTs,
                    radius, qrHash, plainQr, manualCode, qrIssuedAt, qrExpiresAt};
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, kh);
        Number k = kh.getKey();
        if (k == null) throw new IllegalStateException("Session insert failed to return generated key.");
        return k.longValue();
    }

    public List<Map<String, Object>> findSessionsByFaculty(long facultyUserId) {
        String sql = "SELECT s.id, s.session_id, s.subject_id, s.subject_code, s.subject_name, s.faculty_user_id, " +
                "s.session_date, s.start_time, s.end_time, s.status, s.allowed_radius_meters, " +
                "s.latitude, s.longitude, s.location_accuracy_meters, s.location_source, s.location_timestamp, " +
                "s.plaintext_qr_token, s.attendance_code, s.qr_expires_at, s.created_at, s.updated_at, " +
                "sub.department AS department, sub.semester AS semester, sub.section AS section " +
                "FROM " + db("attendance_db") + ".attendance_sessions s " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub ON s.subject_id" + col() + " = sub.subject_id" + col() + " " +
                "WHERE s.faculty_user_id = ? " +
                "ORDER BY s.session_date DESC, s.start_time DESC, s.id DESC";
        return ciList(jdbc.queryForList(sql, facultyUserId));
    }

    public List<Map<String, Object>> findActiveSessionsForFaculty(long facultyUserId) {
        String sql = "SELECT id, session_id, subject_id, subject_code, faculty_user_id, session_date, start_time, end_time, status, created_at " +
                "FROM " + db("attendance_db") + ".attendance_sessions " +
                "WHERE faculty_user_id = ? AND UPPER(status) IN ('CREATED','SCHEDULED','LIVE','ACTIVE')";
        return ciList(jdbc.queryForList(sql, facultyUserId));
    }

    public List<Map<String, Object>> findAllOpenSessionsForReconciliation() {
        String sql = "SELECT id, session_id, subject_id, subject_code, faculty_user_id, session_date, start_time, end_time, status, created_at " +
                "FROM " + db("attendance_db") + ".attendance_sessions " +
                "WHERE UPPER(status) IN ('CREATED','SCHEDULED','LIVE','ACTIVE')";
        return ciList(jdbc.queryForList(sql));
    }

    public List<Map<String, Object>> findOverlappingCandidatesForFaculty(long facultyUserId, Long excludeId) {
        StringBuilder sql = new StringBuilder(
                "SELECT s.id, s.session_id, s.subject_id, s.subject_code, s.session_date, s.start_time, s.end_time, s.status, " +
                "sub.department AS department, sub.semester AS semester, sub.section AS section " +
                "FROM " + db("attendance_db") + ".attendance_sessions s " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub ON s.subject_id" + col() + " = sub.subject_id" + col() + " " +
                "WHERE s.faculty_user_id = ? AND UPPER(s.status) IN ('CREATED','SCHEDULED','LIVE','ACTIVE')"
        );
        List<Object> params = new ArrayList<>();
        params.add(facultyUserId);
        if (excludeId != null) {
            sql.append(" AND s.id <> ?");
            params.add(excludeId);
        }
        return ciList(jdbc.queryForList(sql.toString(), params.toArray()));
    }

    public List<Map<String, Object>> findActiveSessionsForSubject(String subjectId) {
        String sql = "SELECT id, session_id, session_date, start_time, end_time, status " +
                "FROM " + db("attendance_db") + ".attendance_sessions " +
                "WHERE subject_id = ? AND UPPER(status) IN ('CREATED','SCHEDULED','LIVE','ACTIVE')";
        return ciList(jdbc.queryForList(sql, subjectId));
    }

    public Optional<Map<String, Object>> findSessionByIdentifier(String idOrSessionId) {
        String base = "SELECT s.id, s.session_id, s.subject_id, s.subject_code, s.subject_name, s.faculty_user_id, " +
                "s.session_date, s.start_time, s.end_time, s.status, s.allowed_radius_meters, " +
                "s.latitude, s.longitude, s.location_accuracy_meters, s.location_source, s.location_timestamp, " +
                "s.qr_token_hash, s.plaintext_qr_token, s.attendance_code, s.qr_issued_at, s.qr_expires_at, s.created_at, s.updated_at, " +
                "sub.department AS department, sub.semester AS semester, sub.section AS section " +
                "FROM " + db("attendance_db") + ".attendance_sessions s " +
                "LEFT JOIN " + db("attendance_faculty_db") + ".subjects sub ON s.subject_id" + col() + " = sub.subject_id" + col() + " ";
        List<Map<String, Object>> rows = jdbc.queryForList(base + "WHERE s.session_id = ? LIMIT 1", idOrSessionId);
        if (rows.isEmpty()) {
            try {
                rows = jdbc.queryForList(base + "WHERE s.id = ? LIMIT 1", Long.parseLong(idOrSessionId));
            } catch (NumberFormatException ignored) {}
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public int updateSessionStatusConditional(long id, String newStatus, List<String> allowedFrom) {
        String ph = String.join(",", Collections.nCopies(allowedFrom.size(), "?"));
        List<Object> params = new ArrayList<>();
        params.add(newStatus);
        params.add(TimeUtils.nowUtcTimestamp());
        params.add(id);
        params.addAll(allowedFrom);
        boolean clearCodes = "CLOSED".equalsIgnoreCase(newStatus)
                || "CANCELLED".equalsIgnoreCase(newStatus)
                || "EXPIRED".equalsIgnoreCase(newStatus)
                || "MISSED_REVIEW".equalsIgnoreCase(newStatus);
        String sql = "UPDATE " + db("attendance_db") + ".attendance_sessions SET status = ?, updated_at = ?" +
                (clearCodes ? ", plaintext_qr_token = NULL, attendance_code = NULL, qr_expires_at = NULL" : "") +
                " WHERE id = ? AND UPPER(status) IN (" + ph + ")";
        return jdbc.update(sql, params.toArray());
    }

    public void updateSessionEditableFields(long id, String endTime, Double radius) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_sessions SET end_time = ?, allowed_radius_meters = ?, updated_at = ? WHERE id = ?",
                endTime, radius, TimeUtils.nowUtcTimestamp(), id
        );
    }

    public void updateSessionEditableFieldsFull(
            long id, String sessionDate, String startTime, String endTime, Double radius,
            Double lat, Double lon, Double accuracy, String locationSource, Long locationTimestamp
    ) {
        if (lat != null && lon != null) {
            jdbc.update(
                    "UPDATE " + db("attendance_db") + ".attendance_sessions " +
                    "SET session_date = ?, start_time = ?, end_time = ?, allowed_radius_meters = ?, " +
                    "latitude = ?, longitude = ?, location_accuracy_meters = ?, location_source = ?, location_timestamp = ?, updated_at = ? " +
                    "WHERE id = ?",
                    sessionDate, startTime, endTime, radius, lat, lon, accuracy, locationSource, locationTimestamp,
                    TimeUtils.nowUtcTimestamp(), id
            );
        } else {
            jdbc.update(
                    "UPDATE " + db("attendance_db") + ".attendance_sessions " +
                    "SET session_date = ?, start_time = ?, end_time = ?, allowed_radius_meters = ?, updated_at = ? " +
                    "WHERE id = ?",
                    sessionDate, startTime, endTime, radius, TimeUtils.nowUtcTimestamp(), id
            );
        }
    }

    public void rotateSessionCredentials(long id, String qrHash, String plainQr, String manualCode, Timestamp issuedAt, Timestamp expiresAt) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_sessions " +
                "SET qr_token_hash = ?, plaintext_qr_token = ?, attendance_code = ?, qr_issued_at = ?, qr_expires_at = ?, updated_at = ? " +
                "WHERE id = ?",
                qrHash, plainQr, manualCode, issuedAt, expiresAt, TimeUtils.nowUtcTimestamp(), id
        );
    }

    /**
     * Atomically transitions a session from one of {@code allowedFrom} into LIVE while
     * issuing its initial QR token and 6-digit manual code in a single SQL statement.
     * Prevents race windows where a session is LIVE without credentials or where two
     * concurrent wake requests overwrite each other's newly generated credentials.
     */
    public int activateSessionAtomic(
            long id, List<String> allowedFrom,
            String qrHash, String plainQr, String manualCode,
            Timestamp issuedAt, Timestamp expiresAt, Timestamp nowTs
    ) {
        String ph = String.join(",", Collections.nCopies(allowedFrom.size(), "?"));
        List<Object> params = new ArrayList<>();
        params.add(qrHash);
        params.add(plainQr);
        params.add(manualCode);
        params.add(issuedAt);
        params.add(expiresAt);
        params.add(nowTs);
        params.add(id);
        params.addAll(allowedFrom);
        return jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_sessions " +
                "SET status = 'LIVE', qr_token_hash = ?, plaintext_qr_token = ?, attendance_code = ?, " +
                "qr_issued_at = ?, qr_expires_at = ?, updated_at = ? " +
                "WHERE id = ? AND UPPER(status) IN (" + ph + ")",
                params.toArray()
        );
    }

    /**
     * Atomically rotates ONLY the QR token when the session is LIVE/ACTIVE and its current
     * QR is missing or expired. Prevents concurrent polling races from invalidating a newly
     * issued token and preserves the existing 6-digit manual code unchanged.
     */
    public int rotateSessionQrIfExpired(
            long id, String qrHash, String plainQr, Timestamp issuedAt, Timestamp expiresAt, Timestamp nowTs
    ) {
        return jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_sessions " +
                "SET qr_token_hash = ?, plaintext_qr_token = ?, qr_issued_at = ?, qr_expires_at = ?, updated_at = ? " +
                "WHERE id = ? AND UPPER(status) IN ('LIVE','ACTIVE') " +
                "AND (qr_expires_at IS NULL OR qr_expires_at <= ? OR plaintext_qr_token IS NULL OR CHAR_LENGTH(TRIM(plaintext_qr_token)) = 0)",
                qrHash, plainQr, issuedAt, expiresAt, nowTs, id, nowTs
        );
    }

    // ================= RECORDS & CORRECTIONS =================

    public List<Map<String, Object>> findRecordsBySessionIds(List<String> sessionIds) {
        if (sessionIds == null || sessionIds.isEmpty()) return List.of();
        String ph = String.join(",", Collections.nCopies(sessionIds.size(), "?"));
        String sql = "SELECT r.id, r.session_id, r.student_user_id, r.attendance_status, r.decision, r.marked_at, r.verification_attempt_id, " +
                "COALESCE(stu.full_name, 'Student') AS student_name, COALESCE(stu.student_id, '') AS student_roll_number, " +
                "COALESCE(stu.department, '') AS department, COALESCE(stu.academic_year, '') AS semester, COALESCE(stu.section, '') AS section " +
                "FROM " + db("attendance_db") + ".attendance_records r " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON r.student_user_id = stu.user_id " +
                "WHERE r.session_id IN (" + ph + ") ORDER BY r.marked_at DESC, r.id DESC";
        return ciList(jdbc.queryForList(sql, sessionIds.toArray()));
    }

    public Set<Long> findExistingStudentIdsInSession(String sessionId) {
        List<Long> ids = jdbc.queryForList(
                "SELECT student_user_id FROM " + db("attendance_db") + ".attendance_records WHERE session_id = ?",
                Long.class, sessionId
        );
        return new HashSet<>(ids);
    }

    public int insertAbsentRecordIfMissing(String sessionId, long studentUserId) {
        return jdbc.update(
                "INSERT INTO " + db("attendance_db") + ".attendance_records " +
                "(session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) " +
                "VALUES (?, ?, 'ABSENT', 'ABSENT', ?, NULL)",
                sessionId, studentUserId, TimeUtils.nowUtcTimestamp()
        );
    }

    public Optional<Map<String, Object>> findRecordById(long recordId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id " +
                "FROM " + db("attendance_db") + ".attendance_records WHERE id = ? LIMIT 1", recordId
        );
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public void updateRecordStatus(long recordId, String newStatus) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_records SET attendance_status = ?, decision = ? WHERE id = ?",
                newStatus, newStatus, recordId
        );
    }

    public void insertAttendanceCorrection(long recordId, String sessionId, long studentUserId, String prevStatus, String newStatus, String reason, long actorId, String actorEmail, String actorRole) {
        jdbc.update(
                "INSERT INTO " + db("attendance_db") + ".attendance_corrections " +
                "(attendance_record_id, session_id, student_user_id, previous_status, new_status, reason, corrected_by_user_id, corrected_by_email, corrected_by_role, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                recordId, sessionId, studentUserId, prevStatus, newStatus, reason, actorId, actorEmail, actorRole, TimeUtils.nowUtcTimestamp()
        );
    }

    public List<Map<String, Object>> findCorrectionsByRecordId(long recordId) {
        return ciList(jdbc.queryForList(
                "SELECT id, attendance_record_id, session_id, student_user_id, previous_status, new_status, reason, " +
                "corrected_by_user_id, corrected_by_email, corrected_by_role, created_at " +
                "FROM " + db("attendance_db") + ".attendance_corrections WHERE attendance_record_id = ? ORDER BY id DESC",
                recordId
        ));
    }

    public List<Map<String, Object>> findRecentActivitiesForFaculty(long facultyUserId, int limit) {
        return ciList(jdbc.queryForList(
                "SELECT id, action_type, entity_type, entity_id, description, created_at " +
                "FROM " + db("attendance_faculty_db") + ".admin_activities " +
                "WHERE actor_user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?",
                facultyUserId, limit
        ));
    }

    // ================= FRAUD ALERTS (READ-ONLY, FACULTY SCOPED) =================

    public List<Map<String, Object>> findFraudAlertsForFaculty(long facultyUserId) {
        String sql = "SELECT fa.id, fa.assessment_id, fa.attempt_id, fa.session_id, fa.student_user_id, " +
                "COALESCE(stu.full_name, CONCAT('Student #', fa.student_user_id)) AS student_name, " +
                "COALESCE(stu.student_id, '') AS student_roll, COALESCE(stu.department, '') AS department, " +
                "COALESCE(s.subject_name, s.subject_id) AS subject_name, COALESCE(s.subject_code, s.subject_id) AS subject_code, " +
                "s.session_date, s.start_time AS session_time, COALESCE(ar.attendance_status, fa.decision) AS attendance_status, " +
                "fa.decision, fa.risk_level, fa.created_at, fa.qr_status, fa.face_status, fa.location_status, fa.device_status, " +
                "COALESCE(fa.ml_anomaly_score, ml.anomaly_score) AS ml_anomaly_score, " +
                "COALESCE(fa.ml_anomaly_label, ml.anomaly_label) AS ml_anomaly_label " +
                "FROM " + db("attendance_fraud_db") + ".fraud_assessments fa " +
                "INNER JOIN " + db("attendance_db") + ".attendance_sessions s ON fa.session_id" + col() + " = s.session_id" + col() + " " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON fa.student_user_id = stu.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_records ar ON fa.attempt_id" + col() + " = ar.verification_attempt_id" + col() + " " +
                "LEFT JOIN " + db("attendance_ml_db") + ".ml_attendance_features ml ON fa.attempt_id" + col() + " = ml.attempt_id" + col() + " AND ml.feature_version" + col() + " = 'v1' " +
                "WHERE s.faculty_user_id = ? AND UPPER(fa.decision) IN ('SUSPICIOUS','REJECTED') ORDER BY fa.id DESC LIMIT 100";
        return ciList(jdbc.queryForList(sql, facultyUserId));
    }

    public Optional<Map<String, Object>> findFraudAlertByIdForFaculty(String id, long facultyUserId) {
        String sql = "SELECT fa.id, fa.assessment_id, fa.attempt_id, fa.session_id, fa.student_user_id, " +
                "COALESCE(stu.full_name, CONCAT('Student #', fa.student_user_id)) AS student_name, " +
                "COALESCE(stu.student_id, '') AS student_roll, COALESCE(stu.department, '') AS department, " +
                "COALESCE(s.subject_name, s.subject_id) AS subject_name, COALESCE(s.subject_code, s.subject_id) AS subject_code, " +
                "s.session_date, s.start_time AS session_time, COALESCE(ar.attendance_status, fa.decision) AS attendance_status, " +
                "fa.decision, fa.risk_level, fa.created_at, fa.qr_status, fa.face_status, fa.location_status, fa.device_status, " +
                "COALESCE(fa.ml_anomaly_score, ml.anomaly_score) AS ml_anomaly_score, " +
                "COALESCE(fa.ml_anomaly_label, ml.anomaly_label) AS ml_anomaly_label " +
                "FROM " + db("attendance_fraud_db") + ".fraud_assessments fa " +
                "INNER JOIN " + db("attendance_db") + ".attendance_sessions s ON fa.session_id" + col() + " = s.session_id" + col() + " " +
                "LEFT JOIN " + db("attendance_student_db") + ".students stu ON fa.student_user_id = stu.user_id " +
                "LEFT JOIN " + db("attendance_db") + ".attendance_records ar ON fa.attempt_id" + col() + " = ar.verification_attempt_id" + col() + " " +
                "LEFT JOIN " + db("attendance_ml_db") + ".ml_attendance_features ml ON fa.attempt_id" + col() + " = ml.attempt_id" + col() + " AND ml.feature_version" + col() + " = 'v1' " +
                "WHERE s.faculty_user_id = ? AND (CAST(fa.id AS CHAR) = ? OR fa.assessment_id = ? OR fa.attempt_id = ?) LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, facultyUserId, id, id, id);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public List<Map<String, Object>> findTriggeredRules(String assessmentId) {
        return ciList(jdbc.queryForList(
                "SELECT rule_code, rule_description, severity FROM " + db("attendance_fraud_db") +
                ".triggered_rules WHERE assessment_id = ? AND rule_code <> 'SUPERSEDED' ORDER BY id ASC", assessmentId
        ));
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
