package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.student.VerificationProviders.*;
import org.junit.jupiter.api.BeforeAll;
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
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Isolated end-to-end workflow test with TEST-ONLY verification doubles.
 * Zero dummy verification code exists in src/main/java.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=e2e-attendance-workflow-secret-at-least-32-bytes!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class EndToEndAttendanceWorkflowIntegrationTest {

    private static final String ADMIN_PASS = "AdminRootPass123!";
    private static final String USER_PASS = "StrongUserPass123!";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    @TestConfiguration
    static class E2eTestConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:e2eworkflowtest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }

        // Isolated TEST-ONLY verification doubles (production beans remain fail-closed 503!)
        @Bean
        @Primary
        FaceVerificationProvider testFaceProvider() {
            return (stuId, sessId, attId) -> new VerificationStepResult("FACE_MATCH", true, true, false, "Test match");
        }

        @Bean
        @Primary
        LocationVerificationProvider testLocationProvider() {
            return (stuId, sessId, attId) -> new VerificationStepResult("LOCATION_VALID", true, true, false, "Test inside geofence");
        }

        @Bean
        @Primary
        DeviceVerificationProvider testDeviceProvider() {
            return (stuId, email, sessId, attId) -> new VerificationStepResult("DEVICE_VALID", true, true, false, "Test device match");
        }

        @Bean
        @Primary
        FraudEvaluationProvider testFraudProvider() {
            return input -> new FraudDecisionResult("SAFE", "LOW", 0.05, "NORMAL", true, false, "Test safe");
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();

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
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), model_version VARCHAR(50), template_reference VARCHAR(500), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, updated_at TIMESTAMP, " +
                "session_id VARCHAR(100) UNIQUE, subject_id VARCHAR(100), subject_code VARCHAR(100), subject_name VARCHAR(255), " +
                "faculty_user_id BIGINT, session_date VARCHAR(50), start_time VARCHAR(50), end_time VARCHAR(50), status VARCHAR(20), " +
                "latitude DOUBLE, longitude DOUBLE, location_accuracy_meters DOUBLE, location_source VARCHAR(50), location_timestamp BIGINT, " +
                "allowed_radius_meters DOUBLE, qr_token_hash VARCHAR(255), plaintext_qr_token VARCHAR(255), " +
                "attendance_code VARCHAR(20), qr_issued_at TIMESTAMP, qr_expires_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, session_id VARCHAR(100), " +
                "student_user_id BIGINT, qr_status VARCHAR(50), face_status VARCHAR(50), location_status VARCHAR(50), " +
                "device_status VARCHAR(50), overall_status VARCHAR(50), created_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, " +
                "attendance_status VARCHAR(20), decision VARCHAR(20), marked_at TIMESTAMP, verification_attempt_id VARCHAR(100), " +
                "UNIQUE(session_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT, session_id VARCHAR(100), student_user_id BIGINT, " +
                "previous_status VARCHAR(20), new_status VARCHAR(20), reason VARCHAR(500), " +
                "corrected_by_user_id BIGINT, corrected_by_email VARCHAR(150), corrected_by_role VARCHAR(30), created_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_user_id BIGINT, student_email VARCHAR(150) UNIQUE, status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, decision VARCHAR(32), risk_level VARCHAR(32), qr_status VARCHAR(32), face_status VARCHAR(32), location_status VARCHAR(32), device_status VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32))");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(64), feature_version VARCHAR(16), anomaly_score DOUBLE, anomaly_label VARCHAR(32))");

        String adminHash = new BCryptPasswordEncoder(4).encode(ADMIN_PASS);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password) VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Root Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", adminHash);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','50','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','60','system',0)");
    }

    private String login(String email, String pw) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", pw))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void fullAdminToFacultyToStudentWorkflowConcurrentSafetyAndReportConsistency() throws Exception {
        String admin = login("admin@college.edu", ADMIN_PASS);

        // 1. Admin creates Department
        mvc.perform(post("/api/admin/departments").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Computer Science\",\"code\":\"CSE\"}"))
                .andExpect(status().isCreated());

        // 2. Admin creates Faculty
        MvcResult fRes = mvc.perform(post("/api/admin/faculty").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"prof@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Dr. Rao\",\"employeeId\":\"EMP-10\",\"department\":\"CSE\",\"designation\":\"Professor\"}"))
                .andExpect(status().isCreated()).andReturn();
        long facUserId = mapper.readTree(fRes.getResponse().getContentAsString()).get("userId").asLong();
        jdbc.update("UPDATE prod_attendance_auth_db.users SET must_change_password=0 WHERE id=?", facUserId);

        // 3. Admin creates Students Alice & Bob
        MvcResult s1Res = mvc.perform(post("/api/admin/students").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Alice\",\"studentId\":\"CSE01\",\"department\":\"CSE\",\"semester\":\"1\",\"section\":\"A\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode s1 = mapper.readTree(s1Res.getResponse().getContentAsString());
        long aliceStuId = s1.get("id").asLong();
        long aliceUserId = s1.get("userId").asLong();

        MvcResult s2Res = mvc.perform(post("/api/admin/students").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"bob@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Bob\",\"studentId\":\"CSE02\",\"department\":\"CSE\",\"semester\":\"1\",\"section\":\"A\"}"))
                .andExpect(status().isCreated()).andReturn();
        JsonNode s2 = mapper.readTree(s2Res.getResponse().getContentAsString());
        long bobStuId = s2.get("id").asLong();
        long bobUserId = s2.get("userId").asLong();

        // Simulate completed face & device enrollment records + cleared first-login flag
        jdbc.update("UPDATE prod_attendance_auth_db.users SET must_change_password=0 WHERE id IN (?,?)", aliceUserId, bobUserId);
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (?,'COMPLETED','v1','tpl-alice',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", aliceStuId);
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_user_id, student_email, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (?,'alice@college.edu','COMPLETED','fp-alice','Alice Phone',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", aliceUserId);
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (?,'COMPLETED','v1','tpl-bob',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", bobStuId);
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_user_id, student_email, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (?,'bob@college.edu','COMPLETED','fp-bob','Bob Phone',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", bobUserId);

        // 4. Admin creates Subject & assigns Faculty
        MvcResult subRes = mvc.perform(post("/api/admin/subjects").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectCode\":\"CS101\",\"subjectName\":\"Algorithms\",\"department\":\"CSE\",\"semester\":\"1\",\"section\":\"A\",\"facultyUserId\":" + facUserId + "}"))
                .andExpect(status().isCreated()).andReturn();
        String subId = mapper.readTree(subRes.getResponse().getContentAsString()).get("subjectId").asText();

        // 5. Admin enrolls Alice & Bob (backdate 10m so session creation is clearly after enrollment)
        mvc.perform(post("/api/admin/subjects/" + subId + "/students").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"studentUserId\":" + aliceUserId + "}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/admin/subjects/" + subId + "/students").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"studentUserId\":" + bobUserId + "}"))
                .andExpect(status().isCreated());
        jdbc.update("UPDATE prod_attendance_faculty_db.student_subject_assignments SET assigned_at = ?",
                Timestamp.from(Instant.now().minusSeconds(600)));

        // 6. Faculty creates & starts LIVE session
        String fac = login("prof@college.edu", USER_PASS);
        ZonedDateTime now = ZonedDateTime.now(IST);
        String date = now.toLocalDate().format(DATE_FMT);
        String start = now.toLocalTime().format(TIME_FMT);
        String end = now.toLocalTime().plusMinutes(45).format(TIME_FMT);
        if (now.toLocalTime().isAfter(LocalTime.of(22, 0))) { start = "00:00"; end = "23:59"; }

        MvcResult sessRes = mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "subjectId", subId, "sessionDate", date, "startTime", start, "endTime", end,
                                "durationMinutes", 45, "latitude", 12.9716, "longitude", 77.5946, "allowedRadiusMeters", 50.0))))
                .andExpect(status().isCreated()).andReturn();
        String sid = mapper.readTree(sessRes.getResponse().getContentAsString()).get("sessionId").asText();

        MvcResult startRes = mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/start").header("Authorization", "Bearer " + fac))
                .andExpect(status().isOk()).andReturn();
        String qrToken = mapper.readTree(startRes.getResponse().getContentAsString()).get("qrToken").asText();

        // 7. Alice discovers eligible live session (secrets stripped!)
        String alice = login("alice@college.edu", USER_PASS);
        String liveJson = mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sessionId").value(sid))
                .andReturn().getResponse().getContentAsString();
        assertFalse(liveJson.contains(qrToken));

        // 8. Alice submits QR -> PENDING attempt
        MvcResult qrRes = mvc.perform(post("/api/student/attendance/verify-qr").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", sid, "qrToken", qrToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus").value("QR_VALID"))
                .andExpect(jsonPath("$.overallStatus").value("PENDING"))
                .andReturn();
        String attemptId = mapper.readTree(qrRes.getResponse().getContentAsString()).get("attemptId").asText();

        // 9. Concurrent evaluations for Alice -> exactly ONE 200 PRESENT, others 409 ALREADY_MARKED
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger okCount = new AtomicInteger();
        AtomicInteger conflictCount = new AtomicInteger();
        Future<?>[] futs = new Future[4];
        String evalPayload = mapper.writeValueAsString(Map.of("sessionId", sid, "attemptId", attemptId));
        for (int i = 0; i < 4; i++) {
            futs[i] = pool.submit(() -> {
                try {
                    latch.await();
                    int code = mvc.perform(post("/api/student/attendance/evaluate").header("Authorization", "Bearer " + alice)
                                    .contentType(MediaType.APPLICATION_JSON).content(evalPayload))
                            .andReturn().getResponse().getStatus();
                    if (code == 200) okCount.incrementAndGet();
                    else if (code == 409) conflictCount.incrementAndGet();
                } catch (Exception ignored) {}
            });
        }
        latch.countDown();
        for (Future<?> f : futs) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(1, okCount.get());
        assertEquals(3, conflictCount.get());

        // 10. Simulate session expiration -> reconcile closes session and marks Bob ABSENT, preserves Alice PRESENT
        jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET session_date = ?, start_time = '08:00', end_time = '09:00' WHERE session_id = ?",
                LocalDate.now(IST).minusDays(1).format(DATE_FMT), sid);

        mvc.perform(post("/api/faculty/attendance/sessions/reconcile").header("Authorization", "Bearer " + fac))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newlyMarkedAbsentCount").value(1));

        // 11. Verify Faculty report and Student histories agree 100%
        mvc.perform(get("/api/faculty/attendance/reports").header("Authorization", "Bearer " + fac))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].attendedCount").value(1))
                .andExpect(jsonPath("$[0].eligibleCount").value(2))
                .andExpect(jsonPath("$[0].attendancePercentage").value(50.0));

        mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].attendanceStatus").value("PRESENT"))
                .andExpect(jsonPath("$[0].verificationStatus").value("VERIFIED"));

        String bob = login("bob@college.edu", USER_PASS);
        mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].attendanceStatus").value("ABSENT"))
                .andExpect(jsonPath("$[0].verificationStatus").value("NOT_ATTEMPTED"));
    }
}
