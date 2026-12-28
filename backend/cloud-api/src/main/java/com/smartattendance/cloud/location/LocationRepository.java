package com.smartattendance.cloud.location;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.*;

@Repository
public class LocationRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;

    public LocationRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    private String db(String base) { return schemas.resolve(base); }

    /** Internal read only — NEVER serialize latitude/longitude back to students! */
    public Optional<Map<String, Object>> findSessionReferenceForVerification(String idOrSessionId) {
        String base = "SELECT id, session_id, subject_id, faculty_user_id, session_date, start_time, end_time, status, " +
                "latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at " +
                "FROM " + db("attendance_db") + ".attendance_sessions ";
        List<Map<String, Object>> rows = jdbc.queryForList(base + "WHERE session_id = ? LIMIT 1", idOrSessionId);
        if (rows.isEmpty()) {
            try {
                rows = jdbc.queryForList(base + "WHERE id = ? LIMIT 1", Long.parseLong(idOrSessionId));
            } catch (NumberFormatException ignored) {}
        }
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    /**
     * Privacy minimization: stores NULL for raw latitude/longitude while persisting
     * calculated distance, accuracy, timestamp, session/attempt references, and status.
     */
    public void insertVerificationAttemptMinimized(
            String locAttemptId, String attendanceAttemptId, long studentUserId, String studentEmail,
            String sessionId, Double accuracy, Double distanceMeters, Long locationTimestamp, String status
    ) {
        Timestamp now = TimeUtils.nowUtcTimestamp();
        jdbc.update(
                "INSERT INTO " + db("attendance_location_db") + ".location_verification_attempts " +
                "(attempt_id, attendance_attempt_id, student_user_id, student_email, session_id, " +
                "latitude, longitude, accuracy, distance_meters, location_timestamp, status, verified_at, created_at) " +
                "VALUES (?, ?, ?, ?, ?, NULL, NULL, ?, ?, ?, ?, ?, ?)",
                locAttemptId, attendanceAttemptId, studentUserId, studentEmail, sessionId,
                accuracy, distanceMeters, locationTimestamp, status, now, now
        );
    }

    public Optional<Map<String, Object>> findLatestForAttempt(long studentUserId, String sessionId, String attemptId) {
        List<Map<String, Object>> rows = ciList(jdbc.queryForList(
                "SELECT id, attempt_id, attendance_attempt_id, session_id, student_user_id, accuracy, distance_meters, status, verified_at " +
                "FROM " + db("attendance_location_db") + ".location_verification_attempts " +
                "WHERE student_user_id = ? AND session_id = ? AND attendance_attempt_id = ? " +
                "ORDER BY id DESC LIMIT 1",
                studentUserId, sessionId, attemptId
        ));
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    public void updateAttemptLocationStatus(String attemptId, long studentUserId, String sessionId, String status) {
        jdbc.update(
                "UPDATE " + db("attendance_db") + ".attendance_verification_attempts " +
                "SET location_status = ?, updated_at = ? " +
                "WHERE attempt_id = ? AND student_user_id = ? AND session_id = ?",
                status, TimeUtils.nowUtcTimestamp(), attemptId, studentUserId, sessionId
        );
    }

    public Double findConfiguredGeoFencingRadius() {
        List<String> rows = jdbc.queryForList(
                "SELECT setting_value FROM " + db("attendance_faculty_db") + ".system_settings " +
                "WHERE setting_key = 'geoFencingRadiusMeters' LIMIT 1", String.class
        );
        if (rows.isEmpty() || rows.get(0) == null || rows.get(0).isBlank()) return 100.0;
        try {
            double v = Double.parseDouble(rows.get(0).trim());
            return (Double.isFinite(v) && v >= 10.0 && v <= 500.0) ? v : 100.0;
        } catch (NumberFormatException ex) {
            return 100.0;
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
