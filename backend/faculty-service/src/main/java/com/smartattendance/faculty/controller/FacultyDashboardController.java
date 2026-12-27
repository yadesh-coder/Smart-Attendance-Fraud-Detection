package com.smartattendance.faculty.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/faculty")
@PreAuthorize("hasRole('FACULTY')")
public class FacultyDashboardController {

    private final JdbcTemplate jdbcTemplate;

    @Value("${db.schema.prefix:}")
    private String dbSchemaPrefix = "";

    public FacultyDashboardController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    private String schema(String base) {
        String p = dbSchemaPrefix != null ? dbSchemaPrefix.replaceAll("[^a-zA-Z0-9_]", "") : "";
        return p + base;
    }

    @GetMapping("/analytics")
    public ResponseEntity<Map<String, Object>> getAnalytics() {
        org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(FacultyDashboardController.class);
        String email = getAuthenticatedUserEmail();
        Long totalClasses = null;
        Long totalProxies = null;
        Long verifiedAttendanceCount = null;
        Long failedVerificationCount = null;
        Long totalRecords = null;
        Double avgAttendanceRate = null;

        String attDb = schema("attendance_db");
        String facDb = schema("attendance_faculty_db");
        String fraudDb = schema("attendance_fraud_db");

        try {
            totalClasses = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + attDb + ".attendance_sessions s " +
                "JOIN " + facDb + ".faculty f ON s.faculty_user_id = f.user_id " +
                "WHERE LOWER(f.email) = LOWER(?)", Long.class, email);
        } catch (Exception e) {
            log.warn("Faculty analytics: failed to query totalClasses ({})", e.getClass().getSimpleName());
        }

        try {
            totalProxies = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + fraudDb + ".fraud_assessments fa " +
                "JOIN " + attDb + ".attendance_sessions s ON fa.session_id COLLATE utf8mb4_0900_ai_ci = s.session_id COLLATE utf8mb4_0900_ai_ci " +
                "JOIN " + facDb + ".faculty f ON s.faculty_user_id = f.user_id " +
                "WHERE LOWER(f.email) = LOWER(?) AND fa.decision IN ('SUSPICIOUS', 'REJECTED')", Long.class, email);
        } catch (Exception e) {
            log.warn("Faculty analytics: failed to query totalProxies ({})", e.getClass().getSimpleName());
        }

        try {
            verifiedAttendanceCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + attDb + ".attendance_records r " +
                "JOIN " + attDb + ".attendance_sessions s ON r.session_id = s.session_id " +
                "JOIN " + facDb + ".faculty f ON s.faculty_user_id = f.user_id " +
                "WHERE LOWER(f.email) = LOWER(?) AND r.attendance_status = 'PRESENT'", Long.class, email);
        } catch (Exception e) {
            log.warn("Faculty analytics: failed to query verifiedAttendanceCount ({})", e.getClass().getSimpleName());
        }

        try {
            failedVerificationCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + attDb + ".attendance_records r " +
                "JOIN " + attDb + ".attendance_sessions s ON r.session_id = s.session_id " +
                "JOIN " + facDb + ".faculty f ON s.faculty_user_id = f.user_id " +
                "WHERE LOWER(f.email) = LOWER(?) AND r.attendance_status IN ('REJECTED', 'FAILED')", Long.class, email);
        } catch (Exception e) {
            log.warn("Faculty analytics: failed to query failedVerificationCount ({})", e.getClass().getSimpleName());
        }

        try {
            totalRecords = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + attDb + ".attendance_records r " +
                "JOIN " + attDb + ".attendance_sessions s ON r.session_id = s.session_id " +
                "JOIN " + facDb + ".faculty f ON s.faculty_user_id = f.user_id " +
                "WHERE LOWER(f.email) = LOWER(?)", Long.class, email);
        } catch (Exception e) {
            log.warn("Faculty analytics: failed to query totalRecords ({})", e.getClass().getSimpleName());
        }

        if (totalRecords != null && verifiedAttendanceCount != null) {
            avgAttendanceRate = totalRecords > 0
                    ? Math.round((verifiedAttendanceCount * 100.0 / totalRecords) * 10.0) / 10.0
                    : 0.0;
        }

        Map<String, Object> res = new HashMap<>();
        res.put("averageAttendanceRate", avgAttendanceRate);
        res.put("totalClassesConducted", totalClasses);
        res.put("totalFlaggedProxies", totalProxies);
        res.put("verifiedAttendanceCount", verifiedAttendanceCount);
        res.put("suspiciousAttemptsCount", totalProxies);
        res.put("failedVerificationCount", failedVerificationCount);

        return ResponseEntity.ok(res);
    }

    @GetMapping("/fraud-alerts")
    public ResponseEntity<List<Map<String, Object>>> getFraudAlerts() {
        String email = getAuthenticatedUserEmail();
        return ResponseEntity.ok(FraudAlertQueryHelper.findAlerts(jdbcTemplate, email, dbSchemaPrefix));
    }

    @GetMapping("/fraud-alerts/{id}")
    public ResponseEntity<Map<String, Object>> getFraudAlertById(@PathVariable String id) {
        String email = getAuthenticatedUserEmail();
        Map<String, Object> record = FraudAlertQueryHelper.findAlertById(jdbcTemplate, id, email, dbSchemaPrefix);
        if (record == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(record);
    }

    private String getAuthenticatedUserEmail() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            return "";
        }
        return auth.getName();
    }
}
