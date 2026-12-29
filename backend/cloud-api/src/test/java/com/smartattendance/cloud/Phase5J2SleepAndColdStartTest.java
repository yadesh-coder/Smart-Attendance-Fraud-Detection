package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.faculty.FacultyService;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.student.StudentService;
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
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Isolated simulation of Railway serverless sleep/wake transitions (scheduler DISABLED)
 * and cloud-ml cold-start/sleeping unavailability.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.scheduler.enabled=false",
        "cloud.ml.enabled=true",
        "cloud.ml.url=http://127.0.0.1:19997",
        "cloud.ml.internal-secret=0123456789abcdef0123456789abcdef",
        "cloud.ml.allow-loopback-http=true",
        "cloud.ml.connect-timeout-ms=500",
        "cloud.ml.read-timeout-ms=1000",
        "cloud.biometric.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "cloud.biometric.require-encryption=true",
        "cloud.jwt.secret=phase5j2-sleep-coldstart-secret-at-least-32-bytes!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class Phase5J2SleepAndColdStartTest {

    private static final String PASS = "SleepTest123!";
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
            ds.setUrl("jdbc:h2:mem:phase5j2test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FacultyService facultyService;
    @Autowired StudentService studentService;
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
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), model_version VARCHAR(50), template_reference VARCHAR(12000), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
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
        for (String t : List.of(
                "prod_attendance_ml_db.ml_attendance_features",
                "prod_attendance_fraud_db.triggered_rules",
                "prod_attendance_fraud_db.fraud_assessments",
                "prod_attendance_location_db.location_verification_attempts",
                "prod_attendance_device_db.device_verification_attempts",
                "prod_attendance_device_db.device_enrollments",
                "prod_attendance_db.attendance_records",
                "prod_attendance_db.attendance_verification_attempts",
                "prod_attendance_db.attendance_sessions",
                "prod_attendance_faculty_db.student_subject_assignments",
                "prod_attendance_faculty_db.subjects",
                "prod_attendance_faculty_db.faculty",
                "prod_attendance_faculty_db.system_settings",
                "prod_attendance_student_db.face_enrollments",
                "prod_attendance_student_db.students",
                "prod_attendance_auth_db.users"
        )) jdbc.update("DELETE FROM " + t);

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Dr. Rao',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (10,'ACTIVE',CURRENT_TIMESTAMP,'s1@college.edu','Stu One',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (11,'ACTIVE',CURRENT_TIMESTAMP,'s2@college.edu','Stu Two',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (2,'F1','Dr. Rao','fac@college.edu','AIDS','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-SL','AI602','Cloud AI','AIDS','B.Tech','2026','6','C',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (10,10,'S1','Stu One','s1@college.edu','AIDS','B.Tech','6','C','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (11,11,'S2','Stu Two','s2@college.edu','AIDS','B.Tech','6','C','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_user_id, student_email, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (10,'s1@college.edu','COMPLETED','dev_v1_aaa','Android',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('faceRecognitionThreshold','0.82','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','100','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','60','system',0)");
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void sleepAndWakeReconcilesAutoStartOverdueCloseAndMissedReviewWithoutDuplicatesOrFalseAbsents() throws Exception {
        ZonedDateTime nowIst = ZonedDateTime.now(IST);
        String today = nowIst.toLocalDate().format(DATE_FMT);
        String yesterday = nowIst.toLocalDate().minusDays(1).format(DATE_FMT);
        String pastStart = nowIst.toLocalTime().isBefore(LocalTime.of(0, 10)) ? "00:00" : nowIst.toLocalTime().minusMinutes(5).format(TIME_FMT);
        String futureEnd = nowIst.toLocalTime().isAfter(LocalTime.of(23, 25)) ? "23:59" : nowIst.toLocalTime().plusMinutes(30).format(TIME_FMT);
        Timestamp createdPast = Timestamp.from(Instant.now().minusSeconds(3600));

        // Scenario A: Backend slept past scheduled start -> student wakes API -> auto-transitions SCHEDULED -> LIVE
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at, updated_at) VALUES ('S-WAKE-LIVE','SUB-SL','AI602','Cloud AI',2,?,?,?,'SCHEDULED',11.0,77.0,10.0,'BROWSER_GPS',100.0,?,?)",
                today, pastStart, futureEnd, createdPast, createdPast);

        // Scenario D: Backend slept through ENTIRE SCHEDULED session (yesterday) -> MUST become MISSED_REVIEW with 0 ABSENT rows
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at, updated_at) VALUES ('S-MISSED','SUB-SL','AI602','Cloud AI',2,?,'09:00','10:00','SCHEDULED',11.0,77.0,10.0,'BROWSER_GPS',100.0,?,?)",
                yesterday, createdPast, createdPast);

        // Scenario C: Backend slept past end of a LIVE session with 1 PRESENT student -> MUST close, clear QR/code, mark ONLY student 11 ABSENT
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, plaintext_qr_token, attendance_code, qr_expires_at, created_at, updated_at) VALUES ('S-OVERDUE','SUB-SL','AI602','Cloud AI',2,?,'09:00','10:00','LIVE',11.0,77.0,10.0,'BROWSER_GPS',100.0,'STALE_QR','123456',CURRENT_TIMESTAMP,?,?)",
                yesterday, createdPast, createdPast);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-OVERDUE',10,'PRESENT','SAFE',CURRENT_TIMESTAMP,'ATT-P')");

        String stuTok = login("s1@college.edu");
        // Student hits live-sessions after wake-up (NO scheduler running!)
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + stuTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sessionId").value("S-WAKE-LIVE"));

        assertEquals("LIVE", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-WAKE-LIVE'", String.class));
        assertNotNull(jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id='S-WAKE-LIVE'", String.class));

        assertEquals("MISSED_REVIEW", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MISSED'", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-MISSED'", Integer.class));

        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-OVERDUE'", String.class));
        assertNull(jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id='S-OVERDUE'", String.class));
        assertNull(jdbc.queryForObject("SELECT attendance_code FROM prod_attendance_db.attendance_sessions WHERE session_id='S-OVERDUE'", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-OVERDUE' AND student_user_id=10 AND attendance_status='PRESENT'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-OVERDUE' AND student_user_id=11 AND attendance_status='ABSENT'", Integer.class));

        // Repeated reconciliation on wake stays strictly idempotent (zero duplicates)
        int extra = facultyService.reconcileAllOpenSessions();
        assertEquals(0, extra);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-OVERDUE'", Integer.class));
    }

    @Test
    void mlSleepingOrUnreachableFailsClosedWith503WithoutMarkingPresentAbsentOrFraud() throws Exception {
        // Seed encrypted valid 512-D face embedding for student 10
        StringBuilder sb = new StringBuilder("[1.0");
        for (int i = 1; i < 512; i++) sb.append(",0.0");
        sb.append("]");
        // Use simple AES-encrypted value via real BiometricCryptoService bean
        String enc = new com.smartattendance.cloud.face.BiometricCryptoService(
                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", true, true
        ).protect(sb.toString(), 10L);
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (10,'COMPLETED','buffalo_sc',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", enc);

        ZonedDateTime nowIst = ZonedDateTime.now(IST);
        String today = nowIst.toLocalDate().format(DATE_FMT);
        String start = nowIst.toLocalTime().isBefore(LocalTime.of(0, 10)) ? "00:00" : nowIst.toLocalTime().minusMinutes(5).format(TIME_FMT);
        String end = nowIst.toLocalTime().isAfter(LocalTime.of(23, 25)) ? "23:59" : nowIst.toLocalTime().plusMinutes(30).format(TIME_FMT);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at, updated_at) VALUES ('S-ML-DOWN','SUB-SL','AI602','Cloud AI',2,?,?,?,'LIVE',11.0,77.0,10.0,'BROWSER_GPS',100.0,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)",
                today, start, end);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_verification_attempts (attempt_id, session_id, student_user_id, qr_status, location_status, device_status, overall_status, created_at, updated_at) VALUES ('ATT-MLD','S-ML-DOWN',10,'QR_VALID','LOCATION_VALID','DEVICE_VALID','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        String stuTok = login("s1@college.edu");
        String fakeImg = Base64.getEncoder().encodeToString(new byte[120]);

        // Face verify against unreachable ML (port 19997) -> 503 VERIFICATION_UNAVAILABLE, NOT FACE_MISMATCH
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("frame", fakeImg, "sessionId", "S-ML-DOWN", "attemptId", "ATT-MLD"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));

        assertEquals("SERVICE_UNAVAILABLE", jdbc.queryForObject("SELECT face_status FROM prod_attendance_db.attendance_verification_attempts WHERE attempt_id='ATT-MLD'", String.class));

        // Evaluate attendance -> 503 VERIFICATION_UNAVAILABLE, ZERO attendance_records, ZERO fraud_assessments
        mvc.perform(post("/api/student/attendance/evaluate").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-ML-DOWN\",\"attemptId\":\"ATT-MLD\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-ML-DOWN'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.fraud_assessments WHERE session_id='S-ML-DOWN'", Integer.class));
    }
}
