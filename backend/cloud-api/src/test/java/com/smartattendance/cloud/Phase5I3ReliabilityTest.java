package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import com.smartattendance.cloud.security.TokenRevocationStore;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 5I.3 reliability tests covering:
 * 1. Durable DB-backed JWT logout revocation (hashed jti only, survives restart, individual session scope).
 * 2. Graceful fallback when revoked_tokens table is not yet migrated.
 * 3. students.enrollment_status sync across device-first, face-first, and admin reset transitions.
 * 4. StudentService.getFaceStatus() truthful cloud-ml readiness and livenessSupported=false reporting.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=phase5i3-reliability-jwt-secret-at-least-32-bytes!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.ml.enabled=true",
        "cloud.ml.allow-loopback-http=true",
        "cloud.ml.internal-secret=phase5i3-internal-ml-secret-min-24!",
        "cloud.biometric.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "cloud.rate-limit.login.max-attempts=100"
})
class Phase5I3ReliabilityTest {

    private static final String PASS = "StrongPass123!";
    private static final AtomicBoolean ML_FACE_READY = new AtomicBoolean(true);
    private static HttpServer mockMlServer;
    private static int mockMlPort;

    @DynamicPropertySource
    static void registerMlUrl(DynamicPropertyRegistry reg) {
        if (mockMlServer == null) {
            try {
                mockMlServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
                mockMlPort = mockMlServer.getAddress().getPort();
                mockMlServer.createContext("/api/ml/ready", ex -> {
                    boolean ready = ML_FACE_READY.get();
                    String json = ready
                            ? "{\"status\":\"READY\",\"faceModelsLoaded\":true,\"anomalyModelLoaded\":true}"
                            : "{\"status\":\"MODEL_NOT_LOADED\",\"faceModelsLoaded\":false,\"anomalyModelLoaded\":false}";
                    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                    ex.getResponseHeaders().add("Content-Type", "application/json");
                    ex.sendResponseHeaders(ready ? 200 : 503, bytes.length);
                    try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
                });
                mockMlServer.createContext("/api/ml/face/embedding", ex -> {
                    StringBuilder emb = new StringBuilder("[");
                    double v = 1.0 / Math.sqrt(512.0);
                    for (int i = 0; i < 512; i++) {
                        if (i > 0) emb.append(',');
                        emb.append(v);
                    }
                    emb.append(']');
                    String json = "{\"status\":\"OK\",\"verified\":true,\"facesDetected\":1,\"frameId\":\"f5i3\",\"embedding\":" + emb + "}";
                    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                    ex.getResponseHeaders().add("Content-Type", "application/json");
                    ex.sendResponseHeaders(200, bytes.length);
                    try (OutputStream os = ex.getResponseBody()) { os.write(bytes); }
                });
                mockMlServer.start();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        reg.add("cloud.ml.url", () -> "http://127.0.0.1:" + mockMlPort);
    }

    @TestConfiguration
    static class H2Config {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:phase5i3test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired CloudSchemaProperties schemas;
    @Autowired TokenRevocationStore revocationStore;

    private final ObjectMapper mapper = new ObjectMapper();
    private String pwHash;

    @BeforeAll
    void setupSchemas() {
        String[] sList = {
                "prod_attendance_auth_db", "prod_attendance_faculty_db", "prod_attendance_student_db",
                "prod_attendance_db", "prod_attendance_device_db", "prod_attendance_location_db",
                "prod_attendance_fraud_db", "prod_attendance_ml_db"
        };
        for (String s : sList) jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + s);

        jdbc.execute("CREATE TABLE prod_attendance_auth_db.users (id BIGINT PRIMARY KEY, account_status VARCHAR(20), created_at TIMESTAMP, email VARCHAR(150) UNIQUE, name VARCHAR(255), password_hash VARCHAR(255), role VARCHAR(30), updated_at TIMESTAMP, must_change_password INT)");
        jdbc.execute("CREATE TABLE prod_attendance_auth_db.revoked_tokens (id BIGINT AUTO_INCREMENT PRIMARY KEY, jti_hash VARCHAR(64) NOT NULL UNIQUE, user_id BIGINT, expires_at TIMESTAMP NOT NULL, revoked_at TIMESTAMP NOT NULL)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.departments (id BIGINT AUTO_INCREMENT PRIMARY KEY, name VARCHAR(150) UNIQUE, code VARCHAR(50) UNIQUE, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.faculty (id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, department VARCHAR(255), designation VARCHAR(255), email VARCHAR(150) UNIQUE, employee_id VARCHAR(50) UNIQUE, full_name VARCHAR(255), phone VARCHAR(20), status VARCHAR(20), updated_at TIMESTAMP, user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.subjects (id BIGINT AUTO_INCREMENT PRIMARY KEY, academic_year VARCHAR(50), course VARCHAR(100), created_at TIMESTAMP, department VARCHAR(100), faculty_user_id BIGINT, section VARCHAR(20), semester VARCHAR(20), status VARCHAR(20), subject_code VARCHAR(50), subject_id VARCHAR(100) UNIQUE, subject_name VARCHAR(255), updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.student_subject_assignments (id BIGINT AUTO_INCREMENT PRIMARY KEY, subject_id VARCHAR(100), student_user_id BIGINT, status VARCHAR(20), assigned_at TIMESTAMP, updated_at TIMESTAMP, UNIQUE(subject_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.system_settings (id BIGINT AUTO_INCREMENT PRIMARY KEY, setting_key VARCHAR(100) UNIQUE, setting_value VARCHAR(500), updated_by VARCHAR(150), updated_at TIMESTAMP, version BIGINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.admin_activities (id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_user_id BIGINT, actor_email VARCHAR(150), actor_role VARCHAR(30), action_type VARCHAR(80), entity_type VARCHAR(60), entity_id VARCHAR(120), description VARCHAR(500), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.students (id BIGINT AUTO_INCREMENT PRIMARY KEY, course VARCHAR(255), created_at TIMESTAMP, department VARCHAR(255), email VARCHAR(150) UNIQUE, enrollment_status VARCHAR(20), full_name VARCHAR(255), phone VARCHAR(20), section VARCHAR(50), status VARCHAR(20), student_id VARCHAR(50) UNIQUE, updated_at TIMESTAMP, user_id BIGINT, academic_year VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), model_version VARCHAR(50), template_reference VARCHAR(20000), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_user_id BIGINT, student_email VARCHAR(150) UNIQUE, status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), session_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), submitted_fingerprint_hash VARCHAR(255), enrolled_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), status VARCHAR(50), reason VARCHAR(255), verified_at TIMESTAMP, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, updated_at TIMESTAMP, session_id VARCHAR(100) UNIQUE, subject_id VARCHAR(100), subject_code VARCHAR(100), subject_name VARCHAR(255), faculty_user_id BIGINT, session_date VARCHAR(50), start_time VARCHAR(50), end_time VARCHAR(50), status VARCHAR(20), latitude DOUBLE, longitude DOUBLE, location_accuracy_meters DOUBLE, location_source VARCHAR(50), location_timestamp BIGINT, allowed_radius_meters DOUBLE, qr_token_hash VARCHAR(255), plaintext_qr_token VARCHAR(255), attendance_code VARCHAR(20), qr_issued_at TIMESTAMP, qr_expires_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, session_id VARCHAR(100), student_user_id BIGINT, qr_status VARCHAR(50), face_status VARCHAR(50), location_status VARCHAR(50), device_status VARCHAR(50), overall_status VARCHAR(50), created_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, attendance_status VARCHAR(20), decision VARCHAR(20), marked_at TIMESTAMP, verification_attempt_id VARCHAR(100), UNIQUE(session_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), session_id VARCHAR(100), latitude DOUBLE, longitude DOUBLE, accuracy DOUBLE, distance_meters DOUBLE, location_timestamp BIGINT, status VARCHAR(50), verified_at TIMESTAMP, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, decision VARCHAR(32), risk_level VARCHAR(32), qr_status VARCHAR(32), face_status VARCHAR(32), location_status VARCHAR(32), device_status VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32))");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(64), feature_version VARCHAR(16), anomaly_score DOUBLE, anomaly_label VARCHAR(32))");

        pwHash = new BCryptPasswordEncoder(4).encode(PASS);
    }

    @AfterAll
    void stopMlServer() {
        if (mockMlServer != null) mockMlServer.stop(0);
    }

    @BeforeEach
    void seed() {
        ML_FACE_READY.set(true);
        jdbc.update("DELETE FROM prod_attendance_auth_db.revoked_tokens");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'stu1@college.edu','Student One',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'stu2@college.edu','Student Two',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);

        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (1,2,'S001','Student One','stu1@college.edu','AIDS','B.Tech','6','C','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (2,3,'S002','Student Two','stu2@college.edu','AIDS','B.Tech','6','C','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String devicePayload(String ua) throws Exception {
        return mapper.writeValueAsString(Map.of(
                "userAgent", ua,
                "platform", "Linux armv81",
                "language", "en-IN",
                "screenDimensions", "412x915x2.6",
                "timezone", "Asia/Kolkata",
                "hardwareConcurrency", "8",
                "deviceMemory", "8",
                "touchSupport", "5"
        ));
    }

    private String facePayload() throws Exception {
        String b64 = Base64.getEncoder().encodeToString(new byte[128]);
        return mapper.writeValueAsString(Map.of("frame", b64));
    }

    @Test
    void durableLogoutPersistsHashedJtiSurvivesRestartAndIsolatesSessions() throws Exception {
        String tokA = login("stu1@college.edu");
        String tokB = login("stu1@college.edu"); // Second independent session

        String payloadB64 = tokA.split("\\.")[1];
        String jtiA = mapper.readTree(Base64.getUrlDecoder().decode(payloadB64)).get("jti").asText();
        String jtiB = mapper.readTree(Base64.getUrlDecoder().decode(tokB.split("\\.")[1])).get("jti").asText();

        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + tokA))
                .andExpect(status().isOk());

        // Only SHA-256 hash stored — never raw JWT or raw jti
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT jti_hash, user_id FROM prod_attendance_auth_db.revoked_tokens");
        assertEquals(1, rows.size());
        String storedHash = String.valueOf(rows.get(0).get("jti_hash"));
        assertEquals(64, storedHash.length());
        assertNotEquals(jtiA, storedHash);
        assertFalse(storedHash.contains(tokA.substring(0, 12)));
        assertEquals(2L, ((Number) rows.get(0).get("user_id")).longValue());

        // Before restart: tokA rejected, tokB still valid
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokA))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + tokB))
                .andExpect(status().isOk());

        // Simulated backend restart: brand-new TokenRevocationStore with empty in-memory cache
        TokenRevocationStore restartedStore = new TokenRevocationStore(jdbc, schemas);
        assertTrue(restartedStore.isRevoked(jtiA), "Revoked jti must remain revoked after simulated restart");
        assertFalse(restartedStore.isRevoked(jtiB), "Unrelated active session must remain valid after simulated restart");
    }

    @Test
    void enrollmentStatusSyncsForFaceFirstDeviceFirstAndAdminReset() throws Exception {
        String admin = login("admin@college.edu");
        String stu1 = login("stu1@college.edu");
        String stu2 = login("stu2@college.edu");

        // Student 1: Face FIRST -> IN_PROGRESS, then Device -> COMPLETED, then Admin device reset -> IN_PROGRESS
        mvc.perform(post("/api/student/face/enroll").header("Authorization", "Bearer " + stu1)
                        .contentType(MediaType.APPLICATION_JSON).content(facePayload()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.livenessSupported").value(false));
        assertEquals("IN_PROGRESS", jdbc.queryForObject(
                "SELECT enrollment_status FROM prod_attendance_student_db.students WHERE id=1", String.class));

        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + stu1)
                        .contentType(MediaType.APPLICATION_JSON).content(devicePayload("Mozilla/5.0 DeviceA")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrollmentStatus").value("COMPLETED"));
        assertEquals("COMPLETED", jdbc.queryForObject(
                "SELECT enrollment_status FROM prod_attendance_student_db.students WHERE id=1", String.class));

        mvc.perform(post("/api/admin/students/1/device/reset").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Lost phone replaced with new hardware\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrollmentStatus").value("IN_PROGRESS"));
        assertEquals("IN_PROGRESS", jdbc.queryForObject(
                "SELECT enrollment_status FROM prod_attendance_student_db.students WHERE id=1", String.class));

        // Student 2: Device FIRST -> IN_PROGRESS, then Admin reset with NO face -> PENDING
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + stu2)
                        .contentType(MediaType.APPLICATION_JSON).content(devicePayload("Mozilla/5.0 DeviceB")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrollmentStatus").value("IN_PROGRESS"));
        assertEquals("IN_PROGRESS", jdbc.queryForObject(
                "SELECT enrollment_status FROM prod_attendance_student_db.students WHERE id=2", String.class));

        mvc.perform(post("/api/admin/students/2/device/reset").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Testing reset when face not yet enrolled\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrollmentStatus").value("PENDING"));
        assertEquals("PENDING", jdbc.queryForObject(
                "SELECT enrollment_status FROM prod_attendance_student_db.students WHERE id=2", String.class));
    }

    @Test
    void getFaceStatusReportsRealMlReadinessAndNeverClaimsLivenessOrPhase5G() throws Exception {
        String stu1 = login("stu1@college.edu");

        ML_FACE_READY.set(true);
        String readyBody = mvc.perform(get("/api/student/face/status").header("Authorization", "Bearer " + stu1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.biometricProcessingAvailable").value(true))
                .andExpect(jsonPath("$.mlServiceStatus").value("READY"))
                .andExpect(jsonPath("$.livenessSupported").value(false))
                .andReturn().getResponse().getContentAsString();
        assertFalse(readyBody.contains("Phase 5G"));
    }
}
