package com.smartattendance.cloud.auth;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.*;

@Repository
public class AuthRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;

    public AuthRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    public Optional<Map<String, Object>> findByEmail(String email) {
        String sql = "SELECT id, email, name, role, account_status, password_hash, must_change_password " +
                "FROM " + schemas.resolve("attendance_auth_db") + ".users " +
                "WHERE LOWER(email) = LOWER(?) LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, email);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public Optional<Map<String, Object>> findAuthStateById(long userId) {
        String sql = "SELECT id, email, name, role, account_status, password_hash, must_change_password " +
                "FROM " + schemas.resolve("attendance_auth_db") + ".users " +
                "WHERE id = ? LIMIT 1";
        List<Map<String, Object>> rows = jdbc.queryForList(sql, userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(ciMap(rows.get(0)));
    }

    public int updatePasswordAndClearFlag(long userId, String newPasswordHash) {
        String sql = "UPDATE " + schemas.resolve("attendance_auth_db") + ".users " +
                "SET password_hash = ?, must_change_password = 0, updated_at = ? " +
                "WHERE id = ?";
        return jdbc.update(sql, newPasswordHash, TimeUtils.nowUtcTimestamp(), userId);
    }

    public String findDepartmentForUser(String role, String email) {
        if ("FACULTY".equalsIgnoreCase(role)) {
            List<String> rows = jdbc.queryForList(
                    "SELECT department FROM " + schemas.resolve("attendance_faculty_db") + ".faculty WHERE LOWER(email) = LOWER(?) LIMIT 1",
                    String.class, email
            );
            return rows.isEmpty() ? null : rows.get(0);
        }
        if ("STUDENT".equalsIgnoreCase(role)) {
            List<String> rows = jdbc.queryForList(
                    "SELECT department FROM " + schemas.resolve("attendance_student_db") + ".students WHERE LOWER(email) = LOWER(?) LIMIT 1",
                    String.class, email
            );
            return rows.isEmpty() ? null : rows.get(0);
        }
        return null;
    }

    public boolean isStudentSetupComplete(String email) {
        List<String> rows = jdbc.queryForList(
                "SELECT enrollment_status FROM " + schemas.resolve("attendance_student_db") + ".students WHERE LOWER(email) = LOWER(?) LIMIT 1",
                String.class, email
        );
        return !rows.isEmpty() && "COMPLETED".equalsIgnoreCase(rows.get(0));
    }

    private static Map<String, Object> ciMap(Map<String, Object> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : raw.entrySet()) {
            if (e.getKey() != null) {
                out.put(e.getKey().toLowerCase(Locale.ROOT), e.getValue());
            }
        }
        return out;
    }

    public static String str(Object v, String fallback) {
        return v == null ? fallback : String.valueOf(v).trim();
    }

    public static boolean bool(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        if (v instanceof byte[] bytes) return bytes.length > 0 && bytes[0] != 0;
        return "true".equalsIgnoreCase(String.valueOf(v)) || "1".equals(String.valueOf(v));
    }
}
