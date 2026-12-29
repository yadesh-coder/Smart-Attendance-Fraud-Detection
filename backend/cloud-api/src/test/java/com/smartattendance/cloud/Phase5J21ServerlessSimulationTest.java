package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.face.BiometricCryptoService;
import com.smartattendance.cloud.face.MlClient;
import com.smartattendance.cloud.face.MlClientProperties;
import com.smartattendance.cloud.faculty.FacultyService;
import com.smartattendance.cloud.faculty.SessionLifecycleScheduler;
import com.smartattendance.cloud.faculty.SessionStartupReconciler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ApplicationContext;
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
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 5J.2.1 isolated serverless simulation tests covering Scenarios A-J,
 * scheduler opt-out wiring, startup reconciliation, atomic transitions,
 * concurrency safety, audit idempotency, QR expiration across sleep,
 * and configurable ML cold-start timeouts.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.scheduler.enabled=false",
        "cloud.scheduler.startup-reconcile=true",
        "cloud.ml.enabled=true",
        "cloud.ml.url=http://127.0.0.1:19996",
        "cloud.ml.internal-secret=0123456789abcdef0123456789abcdef",
        "cloud.ml.allow-loopback-http=true",
        "cloud.ml.connect-timeout-ms=10000",
        "cloud.ml.read-timeout-ms=25000",
        "cloud.ml.ready-timeout-ms=15000",
        "cloud.ml.predict-timeout-ms=15000",
        "cloud.biometric.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "cloud.biometric.require-encryption=true",
        "cloud.jwt.secret=phase5j21-serverless-sim-secret-at-least-32-bytes!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class Phase5J21ServerlessSimulationTest {

    private static final String PASS = "SimTest123!";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    // Fixed mid-day IST date to avoid midnight rollover flakiness
    private static final LocalDate BASE_DATE = LocalDate.of(2027, 6, 15);
    private static final Instant T_BEFORE = ZonedDateTime.of(BASE_DATE, java.time.LocalTime.of(9, 45), IST).toInstant();
    private static final Instant T_START  = ZonedDateTime.of(BASE_DATE, java.time.LocalTime.of(10, 0), IST).toInstant();
    private static final Instant T_DURING = ZonedDateTime.of(BASE_DATE, java.time.LocalTime.of(10, 15), IST).toInstant();
    private static final Instant T_AFTER  = ZonedDateTime.of(BASE_DATE, java.time.LocalTime.of(11, 5), IST).toInstant();

    @TestConfiguration
    static class H2Config {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:phase5j21test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired ApplicationContext context;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FacultyService facultyService;
    @Autowired SessionStartupReconciler startupReconciler;
    @Autowired MlClientProperties mlProps;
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
        facultyService.setClock(Clock.fixed(T_BEFORE, IST));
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
                "prod_attendance_faculty_db.admin_activities",
                "prod_attendance_faculty_db.system_settings",
                "prod_attendance_student_db.face_enrollments",
                "prod_attendance_student_db.students",
                "prod_attendance_auth_db.users"
        )) jdbc.update("DELETE FROM " + t);

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Dr. Rao',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (10,'ACTIVE',CURRENT_TIMESTAMP,'s1@college.edu','Stu One',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (11,'ACTIVE',CURRENT_TIMESTAMP,'s2@college.edu','Stu Two',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (2,'F1','Dr. Rao','fac@college.edu','AIDS','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-SIM','AI602','Cloud AI','AIDS','B.Tech','2026','6','C',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (10,10,'S1','Stu One','s1@college.edu','AIDS','B.Tech','6','C','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (11,11,'S2','Stu Two','s2@college.edu','AIDS','B.Tech','6','C','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_user_id, student_email, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (10,'s1@college.edu','COMPLETED','dev_v1_aaa','Android',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_user_id, student_email, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (11,'s2@college.edu','COMPLETED','dev_v1_bbb','Android',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        StringBuilder emb = new StringBuilder("[1.0");
        for (int i = 1; i < 512; i++) emb.append(",0.0");
        emb.append("]");
        BiometricCryptoService crypto = new BiometricCryptoService("AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=", true, true);
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (10,'COMPLETED','buffalo_sc',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", crypto.protect(emb.toString(), 10L));
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (11,'COMPLETED','buffalo_sc',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", crypto.protect(emb.toString(), 11L));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('faceRecognitionThreshold','0.82','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','100','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','60','system',0)");
    }

    @AfterEach
    void resetClock() {
        facultyService.setClock(Clock.systemUTC());
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private void insertScheduled(String sid, String date, String start, String end, Instant createdAt) {
        Timestamp ts = Timestamp.from(createdAt);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at, updated_at) VALUES (?,'SUB-SIM','AI602','Cloud AI',2,?,?,?,'SCHEDULED',11.0,77.0,10.0,'BROWSER_GPS',100.0,?,?)",
                sid, date, start, end, ts, ts);
    }

    @Test
    void schedulerDisabledAndStartupReconcilerAndTimeoutPropsWired() {
        assertTrue(context.getBeansOfType(SessionLifecycleScheduler.class).isEmpty(),
                "Periodic SessionLifecycleScheduler MUST NOT be registered when CLOUD_SCHEDULER_ENABLED=false");
        assertEquals(1, context.getBeansOfType(SessionStartupReconciler.class).size(),
                "One-shot SessionStartupReconciler MUST be registered by default");
        assertEquals(10_000, mlProps.getConnectTimeoutMs());
        assertEquals(25_000, mlProps.getReadTimeoutMs());
        assertEquals(15_000, mlProps.getReadyTimeoutMs());
        assertEquals(15_000, mlProps.getPredictTimeoutMs());
    }

    @Test
    void scenariosA_B_C_D_E_and_J_fullSleepWakeLifecycle() throws Exception {
        String d = BASE_DATE.toString();
        String prevD = BASE_DATE.minusDays(1).toString();
        insertScheduled("S-MAIN", d, "10:00", "11:00", T_BEFORE.minusSeconds(600));
        insertScheduled("S-MISSED", prevD, "09:00", "10:00", T_BEFORE.minusSeconds(90_000));
        // Scenario J fixtures: already CLOSED and CANCELLED sessions
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at, updated_at) VALUES ('S-CLOSED','SUB-SIM','AI602','Cloud AI',2,?,'08:00','09:00','CLOSED',11.0,77.0,10.0,'BROWSER_GPS',100.0,?,?)",
                prevD, Timestamp.from(T_BEFORE.minusSeconds(90_000)), Timestamp.from(T_BEFORE.minusSeconds(90_000)));
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, created_at, updated_at) VALUES ('S-CANCELLED','SUB-SIM','AI602','Cloud AI',2,?,'14:00','15:00','CANCELLED',11.0,77.0,10.0,'BROWSER_GPS',100.0,?,?)",
                d, Timestamp.from(T_BEFORE.minusSeconds(600)), Timestamp.from(T_BEFORE.minusSeconds(600)));

        String facTok = login("fac@college.edu");
        String stu1Tok = login("s1@college.edu");

        // Scenario A: Before scheduled start (09:45) -> S-MAIN stays SCHEDULED and hidden from students;
        // Scenario E: S-MISSED (yesterday) becomes MISSED_REVIEW with 0 ABSENT rows;
        // Scenario J: S-CLOSED and S-CANCELLED untouched.
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + stu1Tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        assertEquals("SCHEDULED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        assertNull(jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        assertEquals("MISSED_REVIEW", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MISSED'", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-MISSED'", Integer.class));
        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-CLOSED'", String.class));
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-CANCELLED'", String.class));

        // Scenario B: Advance clock to 10:15 (during class) -> student wakes backend -> auto-activates LIVE
        facultyService.setClock(Clock.fixed(T_DURING, IST));
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + stu1Tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sessionId").value("S-MAIN"));

        assertEquals("LIVE", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        String qrDuring = jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class);
        String codeDuring = jdbc.queryForObject("SELECT attendance_code FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class);
        assertNotNull(qrDuring);
        assertNotNull(codeDuring);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE entity_id='S-MAIN' AND action_type='SESSION_AUTO_STARTED'", Integer.class));

        // Scenario G: Simulated backend restart during attendance -> QR, code, and PRESENT record remain intact
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-MAIN',10,'PRESENT','SAFE',CURRENT_TIMESTAMP,'ATT-S1')");
        startupReconciler.reconcileOnStartup();
        assertEquals("LIVE", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        assertEquals(qrDuring, jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        assertEquals(codeDuring, jdbc.queryForObject("SELECT attendance_code FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));

        // Scenario D: Advance clock to 11:05 (after class ends) -> student opens history -> reconciles,
        // closes S-MAIN, clears QR/code, marks ONLY student 11 ABSENT, keeps student 10 PRESENT, rejects late QR
        facultyService.setClock(Clock.fixed(T_AFTER, IST));
        mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + stu1Tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].sessionId").value("S-MAIN"))
                .andExpect(jsonPath("$[0].attendanceStatus").value("PRESENT"));

        String stu2Tok = login("s2@college.edu");
        mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + stu2Tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].attendanceStatus").value("ABSENT"));

        mvc.perform(post("/api/student/attendance/verify-qr").header("Authorization", "Bearer " + stu2Tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", "S-MAIN", "qrToken", qrDuring))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));

        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        assertNull(jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        assertNull(jdbc.queryForObject("SELECT attendance_code FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MAIN'", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE entity_id='S-MAIN' AND action_type='SESSION_AUTO_CLOSED'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE entity_id='S-MISSED' AND action_type='SESSION_MISSED_FOR_REVIEW'", Integer.class));

        // Verify faculty dashboard & reports consistency (S-MAIN & S-CLOSED counted; S-MISSED & S-CANCELLED excluded)
        MvcResult repRes = mvc.perform(get("/api/faculty/attendance/reports").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andReturn();
        JsonNode reports = mapper.readTree(repRes.getResponse().getContentAsString());
        assertEquals(2, reports.size());
        for (JsonNode rep : reports) {
            if ("S-MAIN".equals(rep.get("sessionId").asText())) {
                assertEquals(1, rep.get("attendedCount").asInt());
                assertEquals(2, rep.get("eligibleCount").asInt());
            }
        }
        mvc.perform(get("/api/faculty/analytics").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalClassesConducted").value(2))
                .andExpect(jsonPath("$.activeSessionsCount").value(0));

        // Scenario J: Cannot cancel/reopen CLOSED, CANCELLED, or MISSED_REVIEW sessions
        mvc.perform(post("/api/faculty/attendance/sessions/S-CLOSED/cancel").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/faculty/attendance/sessions/S-CANCELLED/start").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isConflict());
        mvc.perform(put("/api/faculty/attendance/sessions/S-MISSED").header("Authorization", "Bearer " + facTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowedRadiusMeters\":75}"))
                .andExpect(status().isConflict());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-CLOSED'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-CANCELLED'", Integer.class));
    }

    @Test
    void scenarioC_facultyOpensScheduledSessionAfterStart() throws Exception {
        insertScheduled("S-FAC-WAKE", BASE_DATE.toString(), "10:00", "11:00", T_BEFORE);
        String facTok = login("fac@college.edu");

        facultyService.setClock(Clock.fixed(T_DURING, IST));
        MvcResult r = mvc.perform(get("/api/faculty/attendance/sessions/S-FAC-WAKE").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andExpect(jsonPath("$.qrRotationIntervalSeconds").value(60))
                .andReturn();
        JsonNode body = mapper.readTree(r.getResponse().getContentAsString());
        assertNotNull(body.get("qrToken").asText());
        assertEquals(6, body.get("attendanceCode").asText().length());
    }

    @Test
    void scenarioF_concurrentWakeAndCloseAreAtomicAndIdempotent() throws Exception {
        insertScheduled("S-RACE", BASE_DATE.toString(), "10:00", "11:00", T_BEFORE);
        facultyService.setClock(Clock.fixed(T_START, IST));

        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        Set<String> errors = ConcurrentHashMap.newKeySet();
        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                try {
                    gate.await();
                    facultyService.reconcileAllOpenSessions();
                } catch (Exception ex) {
                    errors.add(ex.getClass().getSimpleName() + ": " + ex.getMessage());
                }
            }));
        }
        gate.countDown();
        for (Future<?> f : futures) f.get(15, TimeUnit.SECONDS);

        assertTrue(errors.isEmpty(), "Concurrent activation errors: " + errors);
        assertEquals("LIVE", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-RACE'", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE entity_id='S-RACE' AND action_type='SESSION_AUTO_STARTED'", Integer.class));

        // Now race 8 threads closing after session end
        facultyService.setClock(Clock.fixed(T_AFTER, IST));
        CountDownLatch closeGate = new CountDownLatch(1);
        futures.clear();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                try {
                    closeGate.await();
                    facultyService.reconcileAllOpenSessions();
                } catch (Exception ex) {
                    errors.add(ex.getClass().getSimpleName() + ": " + ex.getMessage());
                }
            }));
        }
        closeGate.countDown();
        for (Future<?> f : futures) f.get(15, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertTrue(errors.isEmpty(), "Concurrent close errors: " + errors);
        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-RACE'", String.class));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-RACE' AND attendance_status='ABSENT'", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE entity_id='S-RACE' AND action_type='SESSION_AUTO_CLOSED'", Integer.class));
    }

    @Test
    void scenarioI_qrExpiresDuringSleepRejectsOldAndRotatesOnlyQrOnWake() throws Exception {
        insertScheduled("S-QR-SLEEP", BASE_DATE.toString(), "10:00", "11:00", T_BEFORE);
        String facTok = login("fac@college.edu");
        String stuTok = login("s1@college.edu");

        // Wake at 10:00 -> initial QR & manual code issued (valid for 60s until 10:01)
        facultyService.setClock(Clock.fixed(T_START, IST));
        JsonNode initial = mapper.readTree(
                mvc.perform(get("/api/faculty/attendance/sessions/S-QR-SLEEP").header("Authorization", "Bearer " + facTok))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()
        );
        String oldQr = initial.get("qrToken").asText();
        String origCode = initial.get("attendanceCode").asText();

        // Simulate sleep until 10:15 (14 minutes after QR expired!)
        facultyService.setClock(Clock.fixed(T_DURING, IST));

        // Student submitting stale QR MUST be rejected
        mvc.perform(post("/api/student/attendance/verify-qr").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", "S-QR-SLEEP", "qrToken", oldQr))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_QR"));

        // Faculty opens session details -> rotates ONLY QR token; manual code preserved
        JsonNode rotated = mapper.readTree(
                mvc.perform(get("/api/faculty/attendance/sessions/S-QR-SLEEP").header("Authorization", "Bearer " + facTok))
                        .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()
        );
        String newQr = rotated.get("qrToken").asText();
        assertNotEquals(oldQr, newQr);
        assertEquals(origCode, rotated.get("attendanceCode").asText());

        // Old QR remains rejected; new QR and preserved manual code succeed
        mvc.perform(post("/api/student/attendance/verify-qr").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", "S-QR-SLEEP", "qrToken", oldQr))))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/student/attendance/verify-qr").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", "S-QR-SLEEP", "qrToken", newQr))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus").value("QR_VALID"));
        mvc.perform(post("/api/student/attendance/verify-code").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", "S-QR-SLEEP", "attendanceCode", origCode))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus").value("QR_VALID"));
    }

    @Test
    void scenarioH_mlColdStartSlowReadySucceedsAndOutageReturns503() throws Exception {
        // Prove ML_READY_TIMEOUT_MS removes the old 4s hard cap using a 4.5s delayed /api/ml/ready mock
        HttpServer srv = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = srv.getAddress().getPort();
        srv.createContext("/api/ml/ready", ex -> {
            try { Thread.sleep(4_500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            byte[] body = "{\"faceModelsLoaded\":true,\"anomalyModelLoaded\":true}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        srv.start();
        try {
            MlClientProperties coldProps = new MlClientProperties(
                    true, "http://127.0.0.1:" + port,
                    "0123456789abcdef0123456789abcdef",
                    10_000, 25_000, 10_000, 15_000, 2, true, false, "", 8090
            );
            MlClient.MlReadiness res = new MlClient(coldProps).checkReadiness();
            assertEquals("READY", res.status());
            assertTrue(res.faceReady());
            assertTrue(res.anomalyReady());
        } finally {
            srv.stop(0);
        }

        // Now verify sleeping/unreachable ML during verification fails closed (503, zero records, zero fraud)
        insertScheduled("S-ML-SLEEP", BASE_DATE.toString(), "10:00", "11:00", T_BEFORE);
        facultyService.setClock(Clock.fixed(T_DURING, IST));
        facultyService.reconcileAllOpenSessions();
        jdbc.update("INSERT INTO prod_attendance_db.attendance_verification_attempts (attempt_id, session_id, student_user_id, qr_status, location_status, device_status, overall_status, created_at, updated_at) VALUES ('ATT-H','S-ML-SLEEP',10,'QR_VALID','LOCATION_VALID','DEVICE_VALID','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        String stuTok = login("s1@college.edu");
        String fakeImg = Base64.getEncoder().encodeToString(new byte[120]);
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("frame", fakeImg, "sessionId", "S-ML-SLEEP", "attemptId", "ATT-H"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));
        mvc.perform(post("/api/student/attendance/evaluate").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-ML-SLEEP\",\"attemptId\":\"ATT-H\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-ML-SLEEP'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.fraud_assessments WHERE session_id='S-ML-SLEEP'", Integer.class));
    }
}
