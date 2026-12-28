package com.smartattendance.cloud.health;

import com.smartattendance.cloud.config.CloudSchemaProperties;
import com.smartattendance.cloud.face.MlClient;
import com.smartattendance.cloud.face.MlClient.MlReadiness;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exposes lightweight health and readiness probes without leaking DB hosts,
 * credentials, schema prefixes, or unverified ML availability claims.
 */
@RestController
public class HealthController {

    private static final Logger log = LoggerFactory.getLogger(HealthController.class);
    private static final List<String[]> REQUIRED_TABLES = List.of(
            new String[]{"attendance_auth_db", "users"},
            new String[]{"attendance_faculty_db", "departments"},
            new String[]{"attendance_faculty_db", "faculty"},
            new String[]{"attendance_faculty_db", "subjects"},
            new String[]{"attendance_faculty_db", "student_subject_assignments"},
            new String[]{"attendance_faculty_db", "system_settings"},
            new String[]{"attendance_faculty_db", "admin_activities"},
            new String[]{"attendance_student_db", "students"},
            new String[]{"attendance_student_db", "face_enrollments"},
            new String[]{"attendance_student_db", "device_enrollments"},
            new String[]{"attendance_db", "attendance_sessions"},
            new String[]{"attendance_db", "attendance_verification_attempts"},
            new String[]{"attendance_db", "attendance_records"},
            new String[]{"attendance_db", "attendance_corrections"},
            new String[]{"attendance_device_db", "device_enrollments"},
            new String[]{"attendance_device_db", "device_verification_attempts"},
            new String[]{"attendance_location_db", "location_verification_attempts"},
            new String[]{"attendance_fraud_db", "fraud_assessments"},
            new String[]{"attendance_fraud_db", "triggered_rules"},
            new String[]{"attendance_ml_db", "ml_attendance_features"}
    );

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;
    private final MlClient mlClient;

    public HealthController(JdbcTemplate jdbc, CloudSchemaProperties schemas, MlClient mlClient) {
        this.jdbc = jdbc;
        this.schemas = schemas;
        this.mlClient = mlClient;
    }

    @GetMapping("/api/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", "cloud-api");
        body.put("status", "UP");
        body.put("mlServiceConfigured", mlClient.isEnabled());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/api/ready")
    public ResponseEntity<Map<String, Object>> ready() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", "cloud-api");
        MlReadiness ml = mlClient.checkReadiness();
        try {
            Integer one = jdbc.queryForObject("SELECT 1", Integer.class);
            if (one == null || one != 1) {
                throw new IllegalStateException("Ping returned unexpected value");
            }
            int verifiedTables = 0;
            for (String[] pair : REQUIRED_TABLES) {
                jdbc.query(
                        "SELECT 1 FROM " + schemas.resolve(pair[0]) + "." + pair[1] + " WHERE 1 = 0",
                        (rs, rn) -> 1
                );
                verifiedTables++;
            }
            body.put("status", "READY");
            body.put("database", "UP");
            body.put("schemasVerified", schemas.getAllowedBaseSchemas().size());
            body.put("tablesVerified", verifiedTables);
            body.put("mlServiceStatus", ml.status());
            body.put("mlFaceReady", ml.faceReady());
            body.put("mlAnomalyReady", ml.anomalyReady());
            return ResponseEntity.ok(body);
        } catch (Exception ex) {
            log.warn("Readiness check failed ({})", ex.getClass().getSimpleName());
            body.put("status", "NOT_READY");
            body.put("database", "DOWN");
            body.put("mlServiceStatus", ml.status());
            body.put("mlFaceReady", false);
            body.put("mlAnomalyReady", false);
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
        }
    }
}
