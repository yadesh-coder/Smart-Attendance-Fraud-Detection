package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.face.BiometricCryptoService;
import com.smartattendance.cloud.fraud.FraudRuleEngine;
import com.smartattendance.cloud.fraud.FraudRuleEngine.EvaluationResult;
import com.smartattendance.cloud.fraud.FraudService;
import com.smartattendance.cloud.student.VerificationProviders.FraudEvaluationInput;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=fraud-crypto-integration-secret-min-32-bytes-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class FraudAndCryptoIntegrationTest {

    private static final String PASS = "FraudStrongPass123!";
    private static final String ML_SECRET = "fraud-test-ml-secret-at-least-32-bytes-long-ok!";
    private static final String BIO_KEY_B64;
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final AtomicReference<String> PREDICT_BODY = new AtomicReference<>("{\"modelStatus\":\"LOADED\",\"anomalyScore\":0.18,\"anomalyLabel\":\"NORMAL\"}");
    private static final AtomicInteger PREDICT_STATUS = new AtomicInteger(200);
    private static final AtomicReference<String> LAST_PREDICT_REQ = new AtomicReference<>("");
    private static final AtomicReference<String> READY_BODY = new AtomicReference<>("{\"status\":\"READY\",\"faceModelsLoaded\":true,\"anomalyModelLoaded\":true}");
    private static final AtomicInteger READY_STATUS = new AtomicInteger(200);
    private static final AtomicReference<String> EMB_BODY = new AtomicReference<>();
    private static final HttpServer mockMl;
    private static final int mockPort;

    static {
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        BIO_KEY_B64 = Base64.getEncoder().encodeToString(keyBytes);
        try {
            mockMl = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            mockPort = mockMl.getAddress().getPort();
            mockMl.createContext("/api/ml/ready", ex -> {
                byte[] b = READY_BODY.get().getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(READY_STATUS.get(), b.length);
                ex.getResponseBody().write(b);
                ex.close();
            });
            mockMl.createContext("/api/ml/predict", ex -> {
                LAST_PREDICT_REQ.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] b = PREDICT_BODY.get().getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(PREDICT_STATUS.get(), b.length);
                ex.getResponseBody().write(b);
                ex.close();
            });
            mockMl.createContext("/api/ml/face/embedding", ex -> {
                byte[] b = EMB_BODY.get().getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(200, b.length);
                ex.getResponseBody().write(b);
                ex.close();
            });
            mockMl.start();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        r.add("cloud.ml.enabled", () -> "true");
        r.add("cloud.ml.url", () -> "http://127.0.0.1:" + mockPort);
        r.add("cloud.ml.internal-secret", () -> ML_SECRET);
        r.add("cloud.ml.allow-loopback-http", () -> "true");
        r.add("cloud.biometric.encryption-key", () -> BIO_KEY_B64);
    }

    @TestConfiguration
    static class H2FraudConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:fraudcryptotest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FraudRuleEngine ruleEngine;
    @Autowired FraudService fraudService;
    @Autowired BiometricCryptoService crypto;
    private String pwHash;

    @BeforeAll
    void initSchemas() {
        String[] schemas = {
                "prod_attendance_auth_db", "prod_attendance_faculty_db", "prod_attendance_student_db",
                "prod_attendance_db", "prod_attendance_device_db", "prod_attendance_location_db",
                "prod_attendance_fraud_db", "prod_attendance_ml_db"
        };
        for (String s : schemas) jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + s);

        jdbc.execute("CREATE TABLE prod_attendance_auth_db.users (id BIGINT AUTO_INCREMENT PRIMARY KEY, account_status VARCHAR(20), created_at TIMESTAMP, email VARCHAR(150) UNIQUE, name VARCHAR(255), password_hash VARCHAR(255), role VARCHAR(30), updated_at TIMESTAMP, must_change_password INT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.departments (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(150) UNIQUE, code VARCHAR(50) UNIQUE, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.faculty (id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, department VARCHAR(255), designation VARCHAR(255), email VARCHAR(150) UNIQUE, employee_id VARCHAR(50) UNIQUE, full_name VARCHAR(255), phone VARCHAR(20), status VARCHAR(20), updated_at TIMESTAMP, user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.subjects (id BIGINT AUTO_INCREMENT PRIMARY KEY, academic_year VARCHAR(50), course VARCHAR(100), created_at TIMESTAMP, department VARCHAR(100), faculty_user_id BIGINT, section VARCHAR(20), semester VARCHAR(20), status VARCHAR(20), subject_code VARCHAR(50), subject_id VARCHAR(100) UNIQUE, subject_name VARCHAR(255), updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.student_subject_assignments (id BIGINT AUTO_INCREMENT PRIMARY KEY, subject_id VARCHAR(100), student_user_id BIGINT, status VARCHAR(20), assigned_at TIMESTAMP, updated_at TIMESTAMP, UNIQUE(subject_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.system_settings (id BIGINT AUTO_INCREMENT PRIMARY KEY, setting_key VARCHAR(100) UNIQUE, setting_value VARCHAR(500), updated_by VARCHAR(150), updated_at TIMESTAMP, version BIGINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.admin_activities (id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_user_id BIGINT, actor_email VARCHAR(150), actor_role VARCHAR(30), action_type VARCHAR(80), entity_type VARCHAR(60), entity_id VARCHAR(120), description VARCHAR(500), created_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_student_db.students (id BIGINT AUTO_INCREMENT PRIMARY KEY, course VARCHAR(255), created_at TIMESTAMP, department VARCHAR(255), email VARCHAR(150) UNIQUE, enrollment_status VARCHAR(20), full_name VARCHAR(255), phone VARCHAR(20), section VARCHAR(50), status VARCHAR(20), student_id VARCHAR(50) UNIQUE, updated_at TIMESTAMP, user_id BIGINT, academic_year VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), model_version VARCHAR(50), template_reference VARCHAR(20000), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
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

    @AfterAll
    void stopMock() {
        mockMl.stop(0);
    }

    @Test
    void fraudRuleEngineExactParityForR1ThroughR8AndPriority() {
        // SAFE
        EvaluationResult safe = ruleEngine.evaluate("QR_VALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_VALID");
        assertEquals("SAFE", safe.decision());
        assertEquals("LOW", safe.riskLevel());
        assertTrue(safe.triggeredRules().isEmpty());

        // R1 Invalid QR
        assertTrue(ruleEngine.evaluate("QR_INVALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_VALID").triggeredRules().stream().anyMatch(r -> r.ruleCode().equals("R1_INVALID_QR_CODE")));
        // R2 Face mismatch / multi-face / poor quality
        assertEquals("REJECTED", ruleEngine.evaluate("QR_VALID", "FACE_MISMATCH", "DEVICE_VALID", "LOCATION_VALID").decision());
        assertTrue(ruleEngine.evaluate("QR_VALID", "MULTIPLE_FACES_DETECTED", "DEVICE_VALID", "LOCATION_VALID").triggeredRules().stream().anyMatch(r -> r.ruleCode().equals("R2_FACE_MISMATCH")));
        // R3 Unenrolled face
        assertTrue(ruleEngine.evaluate("QR_VALID", "NOT_ENROLLED", "DEVICE_VALID", "LOCATION_VALID").triggeredRules().stream().anyMatch(r -> r.ruleCode().equals("R3_UNENROLLED_FACE")));
        // R4 Out of bounds (CRITICAL) vs Uncertain (INFO retryable PENDING)
        assertEquals("REJECTED", ruleEngine.evaluate("QR_VALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_OUTSIDE_RADIUS").decision());
        EvaluationResult unc = ruleEngine.evaluate("QR_VALID", "FACE_MATCH", "DEVICE_VALID", "LOCATION_UNCERTAIN");
        assertEquals("PENDING", unc.decision());
        assertTrue(unc.triggeredRules().stream().anyMatch(r -> r.ruleCode().equals("R4_LOCATION_UNCERTAIN_RETRYABLE")));
        // R5 Device mismatch / reset required
        assertEquals("REJECTED", ruleEngine.evaluate("QR_VALID", "FACE_MATCH", "DEVICE_MISMATCH", "LOCATION_VALID").decision());
        assertEquals("REJECTED", ruleEngine.evaluate("QR_VALID", "FACE_MATCH", "RESET_REQUIRED", "LOCATION_VALID").decision());
        // R6 New device -> SUSPICIOUS/HIGH
        EvaluationResult r6 = ruleEngine.evaluate("QR_VALID", "FACE_MATCH", "NEW_DEVICE", "LOCATION_VALID");
        assertEquals("SUSPICIOUS", r6.decision());
        assertEquals("HIGH", r6.riskLevel());
        // R7 Incomplete & R8 Service unavailable -> PENDING
        assertTrue(ruleEngine.evaluate("QR_VALID", "NOT_AVAILABLE", "DEVICE_VALID", "LOCATION_VALID").triggeredRules().stream().anyMatch(r -> r.ruleCode().equals("R7_INCOMPLETE_PIPELINE")));
        assertTrue(ruleEngine.evaluate("QR_VALID", "SERVICE_UNAVAILABLE", "DEVICE_VALID", "LOCATION_VALID").triggeredRules().stream().anyMatch(r -> r.ruleCode().equals("R8_SERVICE_UNAVAILABLE")));
        // Priority: CRITICAL never downgraded by WARNING or INFO
        EvaluationResult combo = ruleEngine.evaluate("QR_VALID", "FACE_MISMATCH", "NEW_DEVICE", "LOCATION_UNCERTAIN");
        assertEquals("REJECTED", combo.decision());
        assertEquals("CRITICAL", combo.riskLevel());
    }

    @Test
    void biometricAes256GcmEncryptionRoundTripTamperAndCrossStudentProtection() {
        assertTrue(crypto.isEncryptionEnabled());
        String tpl = "[0.1,0.2,0.3]";
        String c1 = crypto.protect(tpl, 10L);
        String c2 = crypto.protect(tpl, 10L);
        assertTrue(c1.startsWith("enc:v1:"));
        assertNotEquals(c1, c2, "Random IV must produce unique ciphertext each call");
        assertEquals(tpl, crypto.unprotect(c1, 10L));

        // Cross-student AAD swap MUST fail closed
        assertThrows(IllegalStateException.class, () -> crypto.unprotect(c1, 99L));

        // Wrong key MUST fail closed
        byte[] otherKey = new byte[32];
        new SecureRandom().nextBytes(otherKey);
        BiometricCryptoService wrongKey = new BiometricCryptoService(Base64.getEncoder().encodeToString(otherKey));
        assertThrows(IllegalStateException.class, () -> wrongKey.unprotect(c1, 10L));

        // Tampered ciphertext MUST fail closed
        String tampered = c1.substring(0, c1.length() - 3) + "AAA";
        assertThrows(IllegalStateException.class, () -> crypto.unprotect(tampered, 10L));

        // Legacy plaintext JSON still readable
        assertEquals(tpl, crypto.unprotect(tpl, 10L));

        // Invalid key length rejected at startup
        assertThrows(IllegalStateException.class, () -> new BiometricCryptoService(Base64.getEncoder().encodeToString(new byte[16])));
    }

    @Test
    void fullPipelineR9EscalationMlOutageReadinessAndEncryptedFaceE2e() throws Exception {
        // 1. Live HealthController reports actual ML READY status
        mvc.perform(get("/api/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mlServiceStatus").value("READY"))
                .andExpect(jsonPath("$.mlFaceReady").value(true))
                .andExpect(jsonPath("$.mlAnomalyReady").value(true));

        // 2. Seed Admin, Faculty, Student, Dept, Subject, Assignment
        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password) VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password) VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Dr. Rao',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password) VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'stu@college.edu','Alice',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (2,'E1','Dr. Rao','fac@college.edu','CSE','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-E2E','CS101','Algorithms','CSE','B.Tech','1','1','A',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (1,3,'R1','Alice','stu@college.edu','CSE','B.Tech','1','A','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        Timestamp past = Timestamp.from(Instant.now().minusSeconds(3600));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-E2E',3,'ACTIVE',?,?)", past, past);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('faceRecognitionThreshold','0.82','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','100','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','60','system',0)");

        String adminTok = login("admin@college.edu");
        String facTok = login("fac@college.edu");
        String stuTok = login("stu@college.edu");

        // 3. Enroll device + encrypted face template
        List<Double> unitVec = new ArrayList<>(Collections.nCopies(512, 0.0));
        unitVec.set(0, 1.0);
        EMB_BODY.set(MAPPER.writeValueAsString(Map.of("verified", true, "status", "OK", "facesDetected", 1, "embeddingDimension", 512, "frameId", "F1", "embedding", unitVec)));
        String devPayload = MAPPER.writeValueAsString(Map.of(
                "userAgent", "Mozilla/5.0", "platform", "Android", "language", "en-IN",
                "screenDimensions", "412x915x24", "timezone", "Asia/Kolkata", "hardwareConcurrency", "8", "deviceMemory", "8", "touchSupport", "5"));
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + stuTok).contentType(MediaType.APPLICATION_JSON).content(devPayload)).andExpect(status().isOk());
        String dummyB64 = Base64.getEncoder().encodeToString(new byte[120]);
        mvc.perform(post("/api/student/face/enroll").header("Authorization", "Bearer " + stuTok).contentType(MediaType.APPLICATION_JSON).content("{\"frame\":\"" + dummyB64 + "\"}")).andExpect(status().isOk());

        // Verify stored template in DB is encrypted with enc:v1:
        String rawDbTpl = jdbc.queryForObject("SELECT template_reference FROM prod_attendance_student_db.face_enrollments WHERE student_id=1", String.class);
        assertTrue(rawDbTpl.startsWith("enc:v1:"), "Expected encrypted biometric template at rest!");

        // 4. Faculty creates & starts LIVE session
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        String date = now.toLocalDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String start = now.toLocalTime().format(DateTimeFormatter.ofPattern("HH:mm"));
        String end = now.toLocalTime().isAfter(LocalTime.of(22, 0)) ? "23:59" : now.toLocalTime().plusMinutes(45).format(DateTimeFormatter.ofPattern("HH:mm"));
        if (now.toLocalTime().isAfter(LocalTime.of(22, 0))) start = "00:00";

        MvcResult sRes = mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + facTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of(
                                "subjectId", "SUB-E2E", "sessionDate", date, "startTime", start, "endTime", end,
                                "durationMinutes", 45, "latitude", 12.9716, "longitude", 77.5946, "allowedRadiusMeters", 100.0))))
                .andExpect(status().isCreated()).andReturn();
        String sid = MAPPER.readTree(sRes.getResponse().getContentAsString()).get("sessionId").asText();
        String qr = MAPPER.readTree(mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/start").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("qrToken").asText();

        // 5. Full student pipeline with ANOMALOUS ML response -> escalates SAFE to SUSPICIOUS/HIGH (R9)!
        PREDICT_STATUS.set(200);
        PREDICT_BODY.set("{\"modelStatus\":\"LOADED\",\"anomalyScore\":-0.142,\"anomalyLabel\":\"ANOMALOUS\"}");

        String attemptId = MAPPER.readTree(mvc.perform(post("/api/student/attendance/verify-qr").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON).content(MAPPER.writeValueAsString(Map.of("sessionId", sid, "qrToken", qr))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("attemptId").asText();

        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON).content(MAPPER.writeValueAsString(Map.of("frame", dummyB64, "sessionId", sid, "attemptId", attemptId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("FACE_MATCH"));
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON).content(MAPPER.writeValueAsString(Map.of("sessionId", sid, "attemptId", attemptId, "latitude", 12.9716, "longitude", 77.5946, "accuracy", 10.0, "timestamp", System.currentTimeMillis()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOCATION_VALID"));
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON).content(MAPPER.writeValueAsString(Map.of(
                                "userAgent", "Mozilla/5.0", "platform", "Android", "language", "en-IN",
                                "screenDimensions", "412x915x24", "timezone", "Asia/Kolkata", "hardwareConcurrency", "8",
                                "deviceMemory", "8", "touchSupport", "5", "sessionId", sid, "attemptId", attemptId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));

        mvc.perform(post("/api/student/attendance/evaluate").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON).content(MAPPER.writeValueAsString(Map.of("sessionId", sid, "attemptId", attemptId))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.decision").value("SUSPICIOUS"))
                .andExpect(jsonPath("$.attendanceStatus").value("SUSPICIOUS"))
                .andExpect(jsonPath("$.riskLevel").value("HIGH"))
                .andExpect(jsonPath("$.mlAnomalyScore").value(-0.142))
                .andExpect(jsonPath("$.mlAnomalyLabel").value("ANOMALOUS"));

        // Verify exact 10-feature ML contract sent
        JsonNode sentFeatures = MAPPER.readTree(LAST_PREDICT_REQ.get()).path("features");
        assertEquals(10, sentFeatures.size());
        assertEquals(1, sentFeatures.path("qr_valid").asInt());
        assertEquals(1, sentFeatures.path("face_valid").asInt());
        assertEquals(1, sentFeatures.path("device_valid").asInt());
        assertEquals(1, sentFeatures.path("location_valid").asInt());

        // Verify Admin & Faculty fraud dashboards match cleanly (single alert, no duplicate counting!)
        mvc.perform(get("/api/admin/fraud").header("Authorization", "Bearer " + adminTok))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].mlAnomalyLabel").value("ANOMALOUS"));
        mvc.perform(get("/api/faculty/fraud-alerts").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].riskLevel").value("HIGH"));

        // Student history hides confidential fraud rules & ML score
        String stuHist = mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + stuTok))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(stuHist.contains("R9_ML_ANOMALY_DETECTED"));
        assertFalse(stuHist.contains("-0.142"));

        // 6. Optional ML outage NEVER overrides CRITICAL rejection
        PREDICT_STATUS.set(500);
        var rej = fraudService.evaluate(new FraudEvaluationInput("ATT-ML-DOWN", sid, 3L, "QR_VALID", "FACE_MISMATCH", "LOCATION_VALID", "DEVICE_VALID"));
        assertEquals("REJECTED", rej.decision());
        assertEquals("CRITICAL", rej.riskLevel());
        assertNull(rej.mlAnomalyScore());
        assertNull(rej.mlAnomalyLabel());
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return MAPPER.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }
}
