package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.faculty.FacultyService;
import com.smartattendance.cloud.fraud.FraudService;
import com.smartattendance.cloud.student.VerificationProviders.FraudEvaluationInput;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.scheduler.enabled=false",
        "cloud.ml.enabled=false",
        "cloud.jwt.secret=phase5i51-defect-fixes-secret-at-least-32-bytes-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=http://localhost:18443",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class Phase5I51DefectCorrectionsTest {

    private static final String PASS = "FixTestPass123!";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    @TestConfiguration
    static class H2Config {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:phase5i51test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FacultyService facultyService;
    @Autowired FraudService fraudService;
    private final ObjectMapper mapper = new ObjectMapper();
    private String pwHash;

    @BeforeAll
    void initSchemas() {
        String[] schemas = {
                "prod_attendance_auth_db", "prod_attendance_faculty_db", "prod_attendance_student_db",
                "prod_attendance_db", "prod_attendance_device_db", "prod_attendance_location_db",
                "prod_attendance_fraud_db", "prod_attendance_ml_db"
        };
        for (String s : schemas) jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + s);

        jdbc.execute("CREATE TABLE prod_attendance_auth_db.users (id BIGINT PRIMARY KEY, account_status VARCHAR(20), created_at TIMESTAMP, email VARCHAR(150) UNIQUE, name VARCHAR(255), password_hash VARCHAR(255), role VARCHAR(30), updated_at TIMESTAMP, must_change_password INT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.departments (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(150) UNIQUE, code VARCHAR(50) UNIQUE, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.faculty (id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, department VARCHAR(255), designation VARCHAR(255), email VARCHAR(150) UNIQUE, employee_id VARCHAR(50) UNIQUE, full_name VARCHAR(255), phone VARCHAR(20), status VARCHAR(20), updated_at TIMESTAMP, user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.subjects (id BIGINT AUTO_INCREMENT PRIMARY KEY, academic_year VARCHAR(50), course VARCHAR(100), created_at TIMESTAMP, department VARCHAR(100), faculty_user_id BIGINT, section VARCHAR(20), semester VARCHAR(20), status VARCHAR(20), subject_code VARCHAR(50), subject_id VARCHAR(100) UNIQUE, subject_name VARCHAR(255), updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.student_subject_assignments (id BIGINT AUTO_INCREMENT PRIMARY KEY, subject_id VARCHAR(100), student_user_id BIGINT, status VARCHAR(20), assigned_at TIMESTAMP, updated_at TIMESTAMP, UNIQUE(subject_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.system_settings (id BIGINT AUTO_INCREMENT PRIMARY KEY, setting_key VARCHAR(100) UNIQUE, setting_value VARCHAR(500), updated_by VARCHAR(150), updated_at TIMESTAMP, version BIGINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.admin_activities (id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_user_id BIGINT, actor_email VARCHAR(150), actor_role VARCHAR(30), action_type VARCHAR(80), entity_type VARCHAR(60), entity_id VARCHAR(120), description VARCHAR(500), created_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_student_db.students (id BIGINT AUTO_INCREMENT PRIMARY KEY, course VARCHAR(255), created_at TIMESTAMP, department VARCHAR(255), email VARCHAR(150) UNIQUE, enrollment_status VARCHAR(20), full_name VARCHAR(255), phone VARCHAR(20), section VARCHAR(50), status VARCHAR(20), student_id VARCHAR(50) UNIQUE, updated_at TIMESTAMP, user_id BIGINT, academic_year VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), model_version VARCHAR(50), template_reference VARCHAR(2000), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, updated_at TIMESTAMP, session_id VARCHAR(100) UNIQUE, subject_id VARCHAR(100), subject_code VARCHAR(100), subject_name VARCHAR(255), faculty_user_id BIGINT, session_date VARCHAR(50), start_time VARCHAR(50), end_time VARCHAR(50), status VARCHAR(20), latitude DOUBLE, longitude DOUBLE, location_accuracy_meters DOUBLE, location_source VARCHAR(50), location_timestamp BIGINT, allowed_radius_meters DOUBLE, qr_token_hash VARCHAR(255), plaintext_qr_token VARCHAR(255), attendance_code VARCHAR(20), qr_issued_at TIMESTAMP, qr_expires_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, session_id VARCHAR(100), student_user_id BIGINT, qr_status VARCHAR(50), face_status VARCHAR(50), location_status VARCHAR(50), device_status VARCHAR(50), overall_status VARCHAR(50), created_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, attendance_status VARCHAR(20), decision VARCHAR(20), marked_at TIMESTAMP, verification_attempt_id VARCHAR(100), UNIQUE(session_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT)");

        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_user_id BIGINT, student_email VARCHAR(150) UNIQUE, status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), session_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), submitted_fingerprint_hash VARCHAR(255), enrolled_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), status VARCHAR(50), reason VARCHAR(255), verified_at TIMESTAMP, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), session_id VARCHAR(100), latitude DOUBLE, longitude DOUBLE, accuracy DOUBLE, distance_meters DOUBLE, location_timestamp BIGINT, status VARCHAR(50), verified_at TIMESTAMP, created_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64) UNIQUE, attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, qr_status VARCHAR(32), face_status VARCHAR(32), device_status VARCHAR(32), location_status VARCHAR(32), risk_level VARCHAR(32), decision VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, feature_id VARCHAR(64) UNIQUE, attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, subject_id VARCHAR(64), feature_version VARCHAR(16), timestamp TIMESTAMP, qr_valid INT, face_valid INT, device_valid INT, location_valid INT, location_distance_meters DOUBLE, location_accuracy_meters DOUBLE, device_known INT, device_change_indicator INT, attendance_hour INT, attendance_day_of_week INT, student_session_count INT DEFAULT 0, student_subject_attendance_count INT DEFAULT 0, student_recent_attendance_count INT DEFAULT 0, time_since_previous_attendance INT, time_since_previous_session INT, fraud_rule_count INT, deterministic_risk_level VARCHAR(32), deterministic_decision VARCHAR(32), anomaly_score DOUBLE, anomaly_label VARCHAR(32), UNIQUE(attempt_id, feature_version))");

        pwHash = new BCryptPasswordEncoder(4).encode(PASS);
    }

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM prod_attendance_ml_db.ml_attendance_features");
        jdbc.update("DELETE FROM prod_attendance_fraud_db.triggered_rules");
        jdbc.update("DELETE FROM prod_attendance_fraud_db.fraud_assessments");
        jdbc.update("DELETE FROM prod_attendance_location_db.location_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_records");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_sessions");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.student_subject_assignments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.subjects");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.faculty");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.system_settings");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Dr. Rao',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (10,'ACTIVE',CURRENT_TIMESTAMP,'s1@college.edu','Stu One',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (11,'ACTIVE',CURRENT_TIMESTAMP,'s2@college.edu','Stu Two',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (12,'ACTIVE',CURRENT_TIMESTAMP,'s3@college.edu','Stu Three',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (13,'ACTIVE',CURRENT_TIMESTAMP,'s4@college.edu','Stu Four',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);

        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (2,'F1','Dr. Rao','fac@college.edu','AIDS','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-FIX','AI601','AI Systems','AIDS','B.Tech','2026','6','C',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        for (int i = 0; i < 4; i++) {
            long uid = 10 + i;
            jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (?,?,?,?,'s' || ? || '@college.edu','AIDS','B.Tech','6','C','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                    uid, uid, "STU" + uid, "Student " + uid, (i + 1));
            jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (?,'COMPLETED','v1','enc:v1:stub',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", uid);
        }

        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','100','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('faceRecognitionThreshold','0.82','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','30','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('requireDeviceVerification','true','system',0)");
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void tidbLocalDateTimeCutoffPreventsLateEnrolledStudentsFromHistoricalSessionsAndAutoAbsent() throws Exception {
        Instant sessionCreated = Instant.now().minusSeconds(600);
        LocalDateTime sessionCreatedLdt = LocalDateTime.ofInstant(sessionCreated, ZoneOffset.UTC);
        LocalDateTime beforeLdt = LocalDateTime.ofInstant(sessionCreated.minusSeconds(120), ZoneOffset.UTC);
        LocalDateTime afterLdt = LocalDateTime.ofInstant(sessionCreated.plusSeconds(120), ZoneOffset.UTC);

        assertEquals(sessionCreated.toEpochMilli(), TimeUtils.toUtcInstant(sessionCreatedLdt).toEpochMilli());
        assertTrue(TimeUtils.toUtcInstant(afterLdt).isAfter(TimeUtils.toUtcInstant(sessionCreatedLdt)));
        assertFalse(TimeUtils.toUtcInstant(beforeLdt).isAfter(TimeUtils.toUtcInstant(sessionCreatedLdt)));

        // Enroll students 10, 11, 12 BEFORE session creation; student 13 AFTER session creation
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-FIX',10,'ACTIVE',?,?)", Timestamp.from(sessionCreated.minusSeconds(120)), Timestamp.from(sessionCreated));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-FIX',11,'ACTIVE',?,?)", Timestamp.from(sessionCreated.minusSeconds(120)), Timestamp.from(sessionCreated));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-FIX',12,'ACTIVE',?,?)", Timestamp.from(sessionCreated.minusSeconds(120)), Timestamp.from(sessionCreated));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-FIX',13,'ACTIVE',?,?)", Timestamp.from(sessionCreated.plusSeconds(120)), Timestamp.from(sessionCreated.plusSeconds(120)));

        ZonedDateTime nowIst = ZonedDateTime.now(IST);
        String date = nowIst.toLocalDate().format(DATE_FMT);
        String start = nowIst.toLocalTime().isAfter(LocalTime.of(22, 0)) ? "00:00" : nowIst.toLocalTime().format(TIME_FMT);
        String end = nowIst.toLocalTime().isAfter(LocalTime.of(22, 0)) ? "23:59" : nowIst.toLocalTime().plusMinutes(30).format(TIME_FMT);

        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at, updated_at) VALUES ('S-HIST','SUB-FIX','AI601','AI Systems',2,?,?,?,'LIVE',11.0,77.0,10.0,'BROWSER_GPS',100.0,?,?)",
                date, start, end, Timestamp.from(sessionCreated), Timestamp.from(sessionCreated));

        // Verify late-enrolled student 13 does NOT see S-HIST in live sessions and is blocked from location verify
        String s13Tok = login("s4@college.edu");
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + s13Tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + s13Tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-HIST\",\"latitude\":11.0,\"longitude\":77.0,\"accuracy\":10.0}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STUDENT_INELIGIBLE"));

        // Student 10 is already PRESENT; close session -> students 11 & 12 marked ABSENT, student 13 excluded!
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-HIST',10,'PRESENT','SAFE',CURRENT_TIMESTAMP,'ATT-10')");

        String facTok = login("fac@college.edu");
        mvc.perform(post("/api/faculty/attendance/sessions/S-HIST/close").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.attendedCount").value(1))
                .andExpect(jsonPath("$.absentCount").value(2))
                .andExpect(jsonPath("$.totalStudents").value(3));

        // Direct markAbsentIdempotently with a raw java.time.LocalDateTime value (TiDB Connector/J return type)
        int extra = facultyService.markAbsentIdempotently(Map.of(
                "session_id", "S-HIST",
                "subject_id", "SUB-FIX",
                "created_at", sessionCreatedLdt
        ));
        assertEquals(0, extra, "Re-running absent marking with LocalDateTime must remain idempotent and exclude late student 13");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-HIST' AND student_user_id=10 AND attendance_status='PRESENT'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-HIST' AND student_user_id=13", Integer.class));

        // Roster change AFTER close (deactivate student 12) -> historical closed session totals stay 3 / 1 / 2
        jdbc.update("UPDATE prod_attendance_student_db.students SET status='INACTIVE' WHERE user_id=12");
        mvc.perform(get("/api/faculty/attendance/sessions/S-HIST").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalStudents").value(3))
                .andExpect(jsonPath("$.attendedCount").value(1))
                .andExpect(jsonPath("$.absentCount").value(2));
    }

    @Test
    void adminQrSettingsReflectAuthoritative60SecondsAndRejectDriftedValues() throws Exception {
        String adminTok = login("admin@college.edu");

        // DB starts with legacy 30 -> API exposes authoritative 60 and flags stored value transparently
        mvc.perform(get("/api/admin/settings").header("Authorization", "Bearer " + adminTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrCodeValiditySeconds").value(60))
                .andExpect(jsonPath("$.effectiveQrRotationSeconds").value(60))
                .andExpect(jsonPath("$.storedQrCodeValiditySeconds").value(30));

        // Reject drifting away from 60s
        mvc.perform(put("/api/admin/settings").header("Authorization", "Bearer " + adminTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrCodeValiditySeconds\":30}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SETTING_VALUE"));

        // Accepting 60 synchronizes stored setting cleanly
        mvc.perform(put("/api/admin/settings").header("Authorization", "Bearer " + adminTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"qrCodeValiditySeconds\":60}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrCodeValiditySeconds").value(60))
                .andExpect(jsonPath("$.effectiveQrRotationSeconds").value(60));
        assertEquals("60", jdbc.queryForObject("SELECT setting_value FROM prod_attendance_faculty_db.system_settings WHERE setting_key='qrCodeValiditySeconds'", String.class));
    }

    @Test
    void mlFeatureVectorPopulatesRealLocationTelemetryAndHistoricalCountsAcrossSessions() {
        // Inference contract stays strictly 10 features for anomaly_engine.py
        Map<String, Object> inf = FraudService.buildMlFeatureMap(
                new FraudEvaluationInput("A0", "S0", 10L, "QR_VALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_VALID"),
                "LOW", 0
        );
        assertEquals(10, inf.size());

        Instant s1Time = Instant.now().minusSeconds(3600);
        Instant s2Time = Instant.now().minusSeconds(300);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, created_at, updated_at, status) VALUES ('S-ML-1','SUB-FIX',?,?,'CLOSED')",
                Timestamp.from(s1Time), Timestamp.from(s1Time));
        jdbc.update("INSERT INTO prod_attendance_location_db.location_verification_attempts (attempt_id, attendance_attempt_id, session_id, student_user_id, accuracy, distance_meters, status) VALUES ('LOC-1','ATT-ML-1','S-ML-1',10,9.2,42.5,'LOCATION_VALID')");

        fraudService.evaluate(new FraudEvaluationInput("ATT-ML-1", "S-ML-1", 10L, "QR_VALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_VALID"));
        Map<String, Object> f1 = jdbc.queryForMap("SELECT * FROM prod_attendance_ml_db.ml_attendance_features WHERE attempt_id='ATT-ML-1'");
        assertEquals(42.5, ((Number) f1.get("location_distance_meters")).doubleValue(), 0.01);
        assertEquals(9.2, ((Number) f1.get("location_accuracy_meters")).doubleValue(), 0.01);
        assertEquals(1, ((Number) f1.get("student_session_count")).intValue());
        assertEquals(0, ((Number) f1.get("student_subject_attendance_count")).intValue());
        assertEquals(0, ((Number) f1.get("student_recent_attendance_count")).intValue());
        assertNull(f1.get("time_since_previous_attendance"));

        // Persist student's first PRESENT record + second session 55 min later
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-ML-1',10,'PRESENT','SAFE',?,'ATT-ML-1')",
                Timestamp.from(s1Time.plusSeconds(60)));
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, created_at, updated_at, status) VALUES ('S-ML-2','SUB-FIX',?,?,'LIVE')",
                Timestamp.from(s2Time), Timestamp.from(s2Time));
        jdbc.update("INSERT INTO prod_attendance_location_db.location_verification_attempts (attempt_id, attendance_attempt_id, session_id, student_user_id, accuracy, distance_meters, status) VALUES ('LOC-2','ATT-ML-2','S-ML-2',10,6.0,18.3,'LOCATION_VALID')");

        fraudService.evaluate(new FraudEvaluationInput("ATT-ML-2", "S-ML-2", 10L, "QR_VALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_VALID"));
        Map<String, Object> f2 = jdbc.queryForMap("SELECT * FROM prod_attendance_ml_db.ml_attendance_features WHERE attempt_id='ATT-ML-2'");
        assertEquals(18.3, ((Number) f2.get("location_distance_meters")).doubleValue(), 0.01);
        assertEquals(6.0, ((Number) f2.get("location_accuracy_meters")).doubleValue(), 0.01);
        assertEquals(2, ((Number) f2.get("student_session_count")).intValue());
        assertEquals(1, ((Number) f2.get("student_subject_attendance_count")).intValue());
        assertEquals(1, ((Number) f2.get("student_recent_attendance_count")).intValue());
        assertTrue(((Number) f2.get("time_since_previous_attendance")).intValue() >= 55);
        assertTrue(((Number) f2.get("time_since_previous_session")).intValue() >= 55);
    }

    @Test
    void deviceVerificationSuppressesDuplicateSuccessLogsWhilePreservingMismatchesAndRetries() throws Exception {
        String s1Tok = login("s1@college.edu");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, faculty_user_id, status, created_at, updated_at) VALUES ('S-DEV','SUB-FIX',2,'LIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_verification_attempts (attempt_id, session_id, student_user_id, qr_status, created_at, updated_at) VALUES ('ATT-DEV','S-DEV',10,'QR_VALID',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        String matchingPayload = mapper.writeValueAsString(Map.of(
                "userAgent", "Mozilla/5.0", "platform", "Android", "language", "en-IN",
                "screenDimensions", "412x915x24", "timezone", "Asia/Kolkata", "hardwareConcurrency", "8",
                "deviceMemory", "8", "touchSupport", "5", "sessionId", "S-DEV", "attemptId", "ATT-DEV"));
        String mismatchPayload = mapper.writeValueAsString(Map.of(
                "userAgent", "Mozilla/5.0", "platform", "Windows", "language", "en-US",
                "screenDimensions", "1920x1080x24", "timezone", "Asia/Kolkata", "hardwareConcurrency", "16",
                "deviceMemory", "16", "touchSupport", "0", "sessionId", "S-DEV", "attemptId", "ATT-DEV"));

        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + s1Tok)
                        .contentType(MediaType.APPLICATION_JSON).content(matchingPayload))
                .andExpect(status().isOk());

        // Two rapid duplicate calls for the same attempt -> ONLY 1 DEVICE_RECOGNIZED audit log row
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + s1Tok)
                        .contentType(MediaType.APPLICATION_JSON).content(matchingPayload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DEVICE_VALID"));
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + s1Tok)
                        .contentType(MediaType.APPLICATION_JSON).content(matchingPayload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DEVICE_VALID"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_device_db.device_verification_attempts WHERE attendance_attempt_id='ATT-DEV' AND status='DEVICE_RECOGNIZED'", Integer.class));

        // Mismatch is ALWAYS logged as a security audit event
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + s1Tok)
                        .contentType(MediaType.APPLICATION_JSON).content(mismatchPayload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DEVICE_MISMATCH"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_device_db.device_verification_attempts WHERE attendance_attempt_id='ATT-DEV' AND status='DEVICE_MISMATCH'", Integer.class));

        // Legitimate retry after failure IS logged
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + s1Tok)
                        .contentType(MediaType.APPLICATION_JSON).content(matchingPayload))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("DEVICE_VALID"));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_device_db.device_verification_attempts WHERE attendance_attempt_id='ATT-DEV' AND status='DEVICE_RECOGNIZED'", Integer.class));
    }
}
