package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.face.FaceService;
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
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests real MlClient HTTP calls, X-Service-Secret authentication, embedding validation,
 * cosine similarity, threshold enforcement, duplicate enrollment guards, and fail-closed
 * behavior using an isolated in-process loopback mock HTTP server.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=face-integration-secret-at-least-32-bytes-long-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class FaceIntegrationTest {

    private static final String PASS = "FaceStrongPass123!";
    private static final String ML_SECRET = "test-ml-internal-secret-at-least-32-bytes-long!";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final AtomicReference<String> MOCK_RESPONSE = new AtomicReference<>();
    private static final AtomicReference<Integer> MOCK_STATUS = new AtomicReference<>(200);
    private static final AtomicReference<String> SEEN_SECRET = new AtomicReference<>();
    private static HttpServer mockMlServer;
    private static int mockPort;

    static {
        try {
            mockMlServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            mockPort = mockMlServer.getAddress().getPort();
            mockMlServer.createContext("/api/ml/face/embedding", ex -> {
                SEEN_SECRET.set(ex.getRequestHeaders().getFirst("X-Service-Secret"));
                byte[] body = MOCK_RESPONSE.get().getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(MOCK_STATUS.get(), body.length);
                ex.getResponseBody().write(body);
                ex.close();
            });
            mockMlServer.start();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    @DynamicPropertySource
    static void registerMlProps(DynamicPropertyRegistry reg) {
        byte[] key = new byte[32];
        new java.security.SecureRandom().nextBytes(key);
        String keyB64 = Base64.getEncoder().encodeToString(key);
        reg.add("cloud.ml.enabled", () -> "true");
        reg.add("cloud.ml.url", () -> "http://127.0.0.1:" + mockPort);
        reg.add("cloud.ml.internal-secret", () -> ML_SECRET);
        reg.add("cloud.ml.allow-loopback-http", () -> "true");
        reg.add("cloud.biometric.encryption-key", () -> keyB64);
    }

    @TestConfiguration
    static class H2FaceConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:facetest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    private String pwHash;
    private String validB64;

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
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.student_subject_assignments (id BIGINT AUTO_INCREMENT PRIMARY KEY, subject_id VARCHAR(100), student_user_id BIGINT, status VARCHAR(20), assigned_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.system_settings (id BIGINT AUTO_INCREMENT PRIMARY KEY, setting_key VARCHAR(100) UNIQUE, setting_value VARCHAR(500), updated_by VARCHAR(150), updated_at TIMESTAMP, version BIGINT DEFAULT 0)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.admin_activities (id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_user_id BIGINT, actor_email VARCHAR(150), actor_role VARCHAR(30), action_type VARCHAR(80), entity_type VARCHAR(60), entity_id VARCHAR(120), description VARCHAR(500), created_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_student_db.students (id BIGINT AUTO_INCREMENT PRIMARY KEY, course VARCHAR(255), created_at TIMESTAMP, department VARCHAR(255), email VARCHAR(150) UNIQUE, enrollment_status VARCHAR(20), full_name VARCHAR(255), phone VARCHAR(20), section VARCHAR(50), status VARCHAR(20), student_id VARCHAR(50) UNIQUE, updated_at TIMESTAMP, user_id BIGINT, academic_year VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), model_version VARCHAR(50), template_reference VARCHAR(20000), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_user_id BIGINT, student_email VARCHAR(150) UNIQUE, status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, updated_at TIMESTAMP, session_id VARCHAR(100) UNIQUE, subject_id VARCHAR(100), subject_code VARCHAR(100), subject_name VARCHAR(255), faculty_user_id BIGINT, session_date VARCHAR(50), start_time VARCHAR(50), end_time VARCHAR(50), status VARCHAR(20), latitude DOUBLE, longitude DOUBLE, location_accuracy_meters DOUBLE, location_source VARCHAR(50), allowed_radius_meters DOUBLE, qr_token_hash VARCHAR(255), plaintext_qr_token VARCHAR(255), attendance_code VARCHAR(20), qr_issued_at TIMESTAMP, qr_expires_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, session_id VARCHAR(100), student_user_id BIGINT, qr_status VARCHAR(50), face_status VARCHAR(50), location_status VARCHAR(50), device_status VARCHAR(50), overall_status VARCHAR(50), created_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, attendance_status VARCHAR(20), decision VARCHAR(20), marked_at TIMESTAMP, verification_attempt_id VARCHAR(100), UNIQUE(session_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100), attendance_attempt_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), session_id VARCHAR(100), latitude DOUBLE, longitude DOUBLE, accuracy DOUBLE, distance_meters DOUBLE, location_timestamp BIGINT, status VARCHAR(50), verified_at TIMESTAMP, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100), attendance_attempt_id VARCHAR(100), session_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), submitted_fingerprint_hash VARCHAR(255), enrolled_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), status VARCHAR(50), reason VARCHAR(255), verified_at TIMESTAMP, created_at TIMESTAMP)");

        pwHash = new BCryptPasswordEncoder(4).encode(PASS);
        validB64 = Base64.getEncoder().encodeToString(new byte[128]);
    }

    @AfterAll
    void stopMockServer() {
        if (mockMlServer != null) mockMlServer.stop(0);
    }

    @BeforeEach
    void seed() {
        MOCK_STATUS.set(200);
        SEEN_SECRET.set(null);
        jdbc.update("DELETE FROM prod_attendance_db.attendance_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_sessions");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.system_settings");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'alice@college.edu','Alice',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (1,1,'R1','Alice','alice@college.edu','CSE','B.Tech','1','A','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('faceRecognitionThreshold','0.82','system',0)");
    }

    private String login() throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("email", "alice@college.edu", "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return MAPPER.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private static List<Double> unitVec(double first, double second) {
        List<Double> v = new ArrayList<>(Collections.nCopies(512, 0.0));
        double norm = Math.sqrt(first * first + second * second);
        v.set(0, first / norm);
        v.set(1, second / norm);
        return v;
    }

    private static String okJson(List<Double> emb) throws Exception {
        return MAPPER.writeValueAsString(Map.of(
                "verified", true, "status", "OK", "facesDetected", 1,
                "embeddingDimension", emb.size(), "frameId", "FRM_TEST", "embedding", emb
        ));
    }

    @Test
    void enrollVerifyMatchMismatchDuplicateWrongDimAndSecretHeader() throws Exception {
        String tok = login();
        List<Double> aliceEmb = unitVec(1.0, 0.0);
        List<Double> otherEmb = unitVec(0.0, 1.0);

        // 1. Successful enrollment sends X-Service-Secret and never leaks embedding
        MOCK_RESPONSE.set(okJson(aliceEmb));
        String enrollBody = mvc.perform(post("/api/student/face/enroll").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"frame\":\"" + validB64 + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.enrolled").value(true))
                .andExpect(jsonPath("$.livenessSupported").value(false))
                .andReturn().getResponse().getContentAsString();
        assertEquals(ML_SECRET, SEEN_SECRET.get());
        assertFalse(enrollBody.contains("embedding"));

        // 2. Duplicate overwrite blocked (409)
        mvc.perform(post("/api/student/face/enroll").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"frame\":\"" + validB64 + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FACE_ALREADY_ENROLLED"));

        // 3. Matching verification tied to active session & attempt
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        String date = now.toLocalDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String end = now.toLocalTime().isAfter(LocalTime.of(23, 0)) ? "23:59" : now.toLocalTime().plusMinutes(30).format(DateTimeFormatter.ofPattern("HH:mm"));
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-FACE', 'SUB-1', 'CS101', 'Algorithms', 99, ?, '00:00', ?, 'LIVE')", date, end);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_verification_attempts (attempt_id, session_id, student_user_id, qr_status, face_status, location_status, device_status, overall_status, created_at, updated_at) " +
                "VALUES ('ATT-F1', 'S-FACE', 1, 'QR_VALID', 'NOT_AVAILABLE', 'NOT_AVAILABLE', 'NOT_AVAILABLE', 'PENDING', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");

        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-FACE", "attemptId", "ATT-F1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FACE_MATCH"))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.threshold").value(0.82));
        assertEquals("FACE_MATCH", jdbc.queryForObject("SELECT face_status FROM prod_attendance_db.attendance_verification_attempts WHERE attempt_id='ATT-F1'", String.class));

        // 4. Mismatched face
        MOCK_RESPONSE.set(okJson(otherEmb));
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-FACE", "attemptId", "ATT-F1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FACE_MISMATCH"))
                .andExpect(jsonPath("$.verified").value(false));
        assertEquals("FACE_MISMATCH", jdbc.queryForObject("SELECT face_status FROM prod_attendance_db.attendance_verification_attempts WHERE attempt_id='ATT-F1'", String.class));

        // 5. Wrong embedding dimension fails closed (503)
        MOCK_RESPONSE.set(okJson(Collections.nCopies(128, 0.1)));
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-FACE", "attemptId", "ATT-F1"))))
                .andExpect(status().isServiceUnavailable());
        assertEquals("SERVICE_UNAVAILABLE", jdbc.queryForObject("SELECT face_status FROM prod_attendance_db.attendance_verification_attempts WHERE attempt_id='ATT-F1'", String.class));

        // 6. Cross-session attempt rejected (404)
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-FACE", "attemptId", "OTHER-ATT"))))
                .andExpect(status().isNotFound());

        // 7. Cosine similarity sanity
        assertEquals(1.0, FaceService.computeCosineSimilarity(aliceEmb, aliceEmb), 1e-6);
        assertEquals(0.0, FaceService.computeCosineSimilarity(aliceEmb, otherEmb), 1e-6);
    }

    @Test
    void phase5j7_distinguishesFaceErrorsCorruptTemplateAuthExpiryAndThresholdBehavior() throws Exception {
        String tok = login();
        ZonedDateTime now = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        String date = now.toLocalDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String end = now.toLocalTime().isAfter(LocalTime.of(23, 0)) ? "23:59" : now.toLocalTime().plusMinutes(30).format(DateTimeFormatter.ofPattern("HH:mm"));
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-5J7', 'SUB-1', 'CS101', 'Algorithms', 99, ?, '00:00', ?, 'LIVE')", date, end);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_verification_attempts (attempt_id, session_id, student_user_id, qr_status, face_status, location_status, device_status, overall_status, created_at, updated_at) " +
                "VALUES ('ATT-5J7', 'S-5J7', 1, 'QR_VALID', 'NOT_AVAILABLE', 'NOT_AVAILABLE', 'NOT_AVAILABLE', 'PENDING', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");

        // 1. Missing enrollment -> FACE_ENROLLMENT_REQUIRED
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-5J7", "attemptId", "ATT-5J7"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FACE_ENROLLMENT_REQUIRED"))
                .andExpect(jsonPath("$.verified").value(false));

        // 2. Unauthenticated request -> 401
        mvc.perform(post("/api/student/face/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-5J7", "attemptId", "ATT-5J7"))))
                .andExpect(status().isUnauthorized());

        // 3. Enroll encrypted enc:v1 template, verify borderline 0.72 similarity rejected at 0.82
        List<Double> base = unitVec(1.0, 0.0);
        MOCK_RESPONSE.set(okJson(base));
        mvc.perform(post("/api/student/face/enroll").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"frame\":\"" + validB64 + "\"}"))
                .andExpect(status().isOk());
        String storedFmt = jdbc.queryForObject("SELECT template_reference FROM prod_attendance_student_db.face_enrollments ORDER BY id DESC LIMIT 1", String.class);
        assertNotNull(storedFmt);
        assertTrue(storedFmt.startsWith("enc:v1:"));

        // Construct unit vector with cosine similarity ~0.72 against (1, 0)
        double simTarget = 0.72;
        List<Double> realRangeEmb = unitVec(simTarget, Math.sqrt(1.0 - simTarget * simTarget));
        MOCK_RESPONSE.set(okJson(realRangeEmb));
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-5J7", "attemptId", "ATT-5J7"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FACE_MISMATCH"))
                .andExpect(jsonPath("$.similarity").value(0.72))
                .andExpect(jsonPath("$.threshold").value(0.82));

        // 4. FACE_NOT_DETECTED / MULTIPLE_FACES_DETECTED / FACE_POOR_QUALITY preserved accurately
        for (String st : List.of("FACE_NOT_DETECTED", "MULTIPLE_FACES_DETECTED", "FACE_POOR_QUALITY")) {
            MOCK_RESPONSE.set(MAPPER.writeValueAsString(Map.of("verified", false, "status", st, "facesDetected", 0, "message", st)));
            mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-5J7", "attemptId", "ATT-5J7"))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value(st))
                    .andExpect(jsonPath("$.verified").value(false));
        }

        // 5. ML HTTP 503 -> 503 VERIFICATION_UNAVAILABLE
        MOCK_STATUS.set(503);
        MOCK_RESPONSE.set("{\"status\":\"MODEL_UNAVAILABLE\"}");
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-5J7", "attemptId", "ATT-5J7"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));
        MOCK_STATUS.set(200);

        // 6. Tampered enc:v1 ciphertext -> 503 BIOMETRIC_TEMPLATE_ERROR (NOT FACE_MISMATCH)
        jdbc.update("UPDATE prod_attendance_student_db.face_enrollments SET template_reference='enc:v1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA'");
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-5J7", "attemptId", "ATT-5J7"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BIOMETRIC_TEMPLATE_ERROR"));

        // 7. Corrupt non-encrypted template on COMPLETED row -> 503 BIOMETRIC_TEMPLATE_ERROR (NOT FACE_ENROLLMENT_REQUIRED)
        jdbc.update("UPDATE prod_attendance_student_db.face_enrollments SET template_reference='[1.0,0.0]'");
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(MAPPER.writeValueAsString(Map.of("frame", validB64, "sessionId", "S-5J7", "attemptId", "ATT-5J7"))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("BIOMETRIC_TEMPLATE_ERROR"));
    }
}
