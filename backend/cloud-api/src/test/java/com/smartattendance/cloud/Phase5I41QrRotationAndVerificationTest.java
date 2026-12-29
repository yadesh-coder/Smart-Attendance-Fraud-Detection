package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.faculty.FacultyRepository;
import com.smartattendance.cloud.faculty.FacultyService;
import org.junit.jupiter.api.AfterEach;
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
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.scheduler.enabled=false",
        "cloud.jwt.secret=qr-rotation-phase5i41-secret-at-least-32-bytes-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=http://localhost:18443",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class Phase5I41QrRotationAndVerificationTest {

    private static final String PASS = "QrTestPass123!";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current;
        private final ZoneId zone;

        MutableClock(Instant initial, ZoneId zone) {
            this.current = new AtomicReference<>(initial);
            this.zone = zone;
        }

        void advanceSeconds(long seconds) {
            current.updateAndGet(i -> i.plusSeconds(seconds));
        }

        @Override public ZoneId getZone() { return zone; }
        @Override public Clock withZone(ZoneId z) { return new MutableClock(current.get(), z); }
        @Override public Instant instant() { return current.get(); }
    }

    @TestConfiguration
    static class H2QrTestConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:qr5i41test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FacultyService facultyService;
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
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), model_version VARCHAR(50), template_reference VARCHAR(20000), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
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
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT)");

        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_user_id BIGINT, student_email VARCHAR(150) UNIQUE, status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), session_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), submitted_fingerprint_hash VARCHAR(255), enrolled_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), status VARCHAR(50), reason VARCHAR(255), verified_at TIMESTAMP, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), session_id VARCHAR(100), latitude DOUBLE, longitude DOUBLE, accuracy DOUBLE, distance_meters DOUBLE, location_timestamp BIGINT, status VARCHAR(50), verified_at TIMESTAMP, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, decision VARCHAR(32), risk_level VARCHAR(32), qr_status VARCHAR(32), face_status VARCHAR(32), location_status VARCHAR(32), device_status VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32))");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(64), feature_version VARCHAR(16), anomaly_score DOUBLE, anomaly_label VARCHAR(32))");

        pwHash = new BCryptPasswordEncoder(4).encode(PASS);
    }

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM prod_attendance_db.attendance_records");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_sessions");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.student_subject_assignments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.subjects");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.faculty");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.system_settings");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Prof. Rao',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'stu@college.edu','Yadesh',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);

        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (1,'FAC-1','Prof. Rao','fac@college.edu','AIDS','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-1','AD101','AI Basics','AIDS','B.Tech','6','6','C',1,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-2','AD102','Data Mining','AIDS','B.Tech','6','6','C',1,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (1,2,'STU006','Yadesh','stu@college.edu','AIDS','B.Tech','6','C','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        String tpl = "[" + "0.04419417,".repeat(511) + "0.04419417]";
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (1,'COMPLETED','v1',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", tpl);
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_user_id, student_email, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (2,'stu@college.edu','COMPLETED','FP_HASH_1','Android',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Even with legacy 30s setting in DB, backend enforces authoritative 60-second QR rotation without modifying DB rows.
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','30','system',0)");
    }

    @AfterEach
    void restoreClock() {
        facultyService.setClock(Clock.systemUTC());
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private JsonNode createFullDayLiveSession(String facTok, String subjectId) throws Exception {
        String todayIst = LocalDate.now(IST).format(DATE_FMT);
        MvcResult r = mvc.perform(post("/api/faculty/attendance/sessions")
                        .header("Authorization", "Bearer " + facTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "subjectId", subjectId,
                                "sessionDate", todayIst,
                                "startTime", "00:00",
                                "endTime", "23:59",
                                "latitude", 12.9716,
                                "longitude", 77.5946,
                                "allowedRadiusMeters", 50,
                                "locationAccuracyMeters", 10.0
                        ))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andReturn();
        return mapper.readTree(r.getResponse().getContentAsString());
    }

    @Test
    void enforces60SecondRotationWindowCountdownRefreshStabilityAndPreviousTokenRejection() throws Exception {
        MutableClock clock = new MutableClock(Instant.now(), ZoneOffset.UTC);
        facultyService.setClock(clock);

        String facTok = login("fac@college.edu");
        String stuTok = login("stu@college.edu");

        JsonNode created = createFullDayLiveSession(facTok, "SUB-1");
        String sid = created.get("sessionId").asText();
        String qr1 = created.get("qrToken").asText();
        String manualCode1 = created.get("attendanceCode").asText();
        Instant exp1 = Instant.parse(created.get("qrExpiresAt").asText());

        assertEquals(60, created.get("qrRotationIntervalSeconds").asInt());
        assertEquals(60L, created.get("qrRemainingSeconds").asLong());
        assertEquals(clock.instant().plusSeconds(60).getEpochSecond(), exp1.getEpochSecond());

        // Polling / page refresh at +0s, +25s, +59s returns exact SAME token and matching countdown
        clock.advanceSeconds(25);
        JsonNode at25 = mapper.readTree(mvc.perform(get("/api/faculty/attendance/sessions/" + sid)
                        .header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(qr1, at25.get("qrToken").asText());
        assertEquals(35L, at25.get("qrRemainingSeconds").asLong());
        assertEquals(exp1.getEpochSecond(), Instant.parse(at25.get("qrExpiresAt").asText()).getEpochSecond());
        assertEquals(manualCode1, at25.get("attendanceCode").asText());

        clock.advanceSeconds(34); // +59s total
        JsonNode at59 = mapper.readTree(mvc.perform(get("/api/faculty/attendance/sessions/" + sid)
                        .header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(qr1, at59.get("qrToken").asText());
        assertEquals(1L, at59.get("qrRemainingSeconds").asLong());
        assertTrue(facultyService.validateActiveQrToken(sid, qr1));

        // Exact 60-second boundary: previous QR rejected, new QR generated, countdown resets to 60, manual code preserved
        clock.advanceSeconds(1); // +60s total
        assertFalse(facultyService.validateActiveQrToken(sid, qr1));
        mvc.perform(post("/api/student/attendance/verify-qr")
                        .header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", sid, "qrToken", qr1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_QR"));

        JsonNode at60 = mapper.readTree(mvc.perform(get("/api/faculty/attendance/sessions/" + sid)
                        .header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String qr2 = at60.get("qrToken").asText();
        Instant exp2 = Instant.parse(at60.get("qrExpiresAt").asText());
        assertNotEquals(qr1, qr2);
        assertEquals(60L, at60.get("qrRemainingSeconds").asLong());
        assertEquals(clock.instant().plusSeconds(60).getEpochSecond(), exp2.getEpochSecond());
        assertEquals(manualCode1, at60.get("attendanceCode").asText());

        // Old QR stays invalid; new QR accepted
        assertFalse(facultyService.validateActiveQrToken(sid, qr1));
        assertTrue(facultyService.validateActiveQrToken(sid, qr2));

        // Refresh again at +80s keeps qr2 unchanged
        clock.advanceSeconds(20);
        JsonNode at80 = mapper.readTree(mvc.perform(get("/api/faculty/attendance/sessions/" + sid)
                        .header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertEquals(qr2, at80.get("qrToken").asText());
        assertEquals(40L, at80.get("qrRemainingSeconds").asLong());

        // Manual code remains valid and unchanged across automatic QR rotation
        mvc.perform(post("/api/student/attendance/verify-code")
                        .header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", sid, "attendanceCode", manualCode1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus").value("QR_VALID"));
    }

    @Test
    void rejectsWrongSessionAndClosedSessionAndSuccessfulQrSurvivesRotation() throws Exception {
        MutableClock clock = new MutableClock(Instant.now(), ZoneOffset.UTC);
        facultyService.setClock(clock);

        String facTok = login("fac@college.edu");
        String stuTok = login("stu@college.edu");

        JsonNode s1 = createFullDayLiveSession(facTok, "SUB-1");
        String sid1 = s1.get("sessionId").asText();
        String qr1 = s1.get("qrToken").asText();

        // Create second session for a different subject using a non-overlapping row inserted directly
        String todayIst = LocalDate.now(IST).format(DATE_FMT);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions " +
                        "(created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, " +
                        "session_date, start_time, end_time, status, latitude, longitude, allowed_radius_meters, " +
                        "qr_token_hash, plaintext_qr_token, attendance_code, qr_issued_at, qr_expires_at) " +
                        "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-OTHER', 'SUB-2', 'AD102', 'Data Mining', 1, " +
                        "?, '00:00', '23:59', 'LIVE', 12.9716, 77.5946, 50.0, 'other_hash', 'QR_OTHER_TOKEN', '111222', ?, ?)",
                todayIst, Timestamp.from(clock.instant()), Timestamp.from(clock.instant().plusSeconds(60)));

        // Wrong session QR rejected
        mvc.perform(post("/api/student/attendance/verify-qr")
                        .header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", "S-OTHER", "qrToken", qr1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_QR"));

        // Valid QR accepted -> creates PENDING attempt with QR_VALID
        MvcResult verRes = mvc.perform(post("/api/student/attendance/verify-qr")
                        .header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", sid1, "qrToken", qr1))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus").value("QR_VALID"))
                .andExpect(jsonPath("$.overallStatus").value("PENDING"))
                .andReturn();
        String attemptId = mapper.readTree(verRes.getResponse().getContentAsString()).get("attemptId").asText();

        // Advance past 60s rotation boundary -> QR rotates to qr2 (qr1 now invalid for new scans)
        clock.advanceSeconds(65);
        JsonNode rotated = mapper.readTree(mvc.perform(get("/api/faculty/attendance/sessions/" + sid1)
                        .header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String qr2 = rotated.get("qrToken").asText();
        assertNotEquals(qr1, qr2);
        assertFalse(facultyService.validateActiveQrToken(sid1, qr1));

        // Already-verified QR attempt survives subsequent rotation (qr_status remains QR_VALID; evaluate
        // passes the QR gate and only fails closed on unavailable downstream ML provider, NOT INVALID_QR!)
        assertEquals("QR_VALID", jdbc.queryForObject(
                "SELECT qr_status FROM prod_attendance_db.attendance_verification_attempts WHERE attempt_id=?",
                String.class, attemptId));
        mvc.perform(post("/api/student/attendance/evaluate")
                        .header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", sid1, "attemptId", attemptId))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));

        // Close session immediately stops QR availability and rejects even the latest qr2
        mvc.perform(post("/api/faculty/attendance/sessions/" + sid1 + "/close")
                        .header("Authorization", "Bearer " + facTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.qrToken").doesNotExist())
                .andExpect(jsonPath("$.qrExpiresAt").doesNotExist());

        assertFalse(facultyService.validateActiveQrToken(sid1, qr2));
        mvc.perform(post("/api/student/attendance/verify-qr")
                        .header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", sid1, "qrToken", qr2))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message", containsString("closed")));
    }

    @Test
    void handlesMySqlLocalDateTimeForQrExpiryAndIsoUtcSerialization() {
        Instant base = Instant.parse("2026-12-29T05:23:11.856Z");
        java.time.LocalDateTime ldtFuture = java.time.LocalDateTime.ofInstant(base.plusSeconds(60), ZoneOffset.UTC);
        java.time.LocalDateTime ldtPast = java.time.LocalDateTime.ofInstant(base.minusSeconds(1), ZoneOffset.UTC);

        // TimeUtils MUST serialize MySQL Connector/J LocalDateTime as explicit UTC ISO string ending with 'Z'
        assertEquals(base.plusSeconds(60), TimeUtils.toUtcInstant(ldtFuture));
        assertEquals("2026-12-29T05:24:11.856Z", TimeUtils.toIsoUtc(ldtFuture));

        // Direct unit check with a stubbed FacultyRepository returning LocalDateTime (matching TiDB DATETIME(6))
        String rawToken = "QR_TIDB_LOCALDATETIME_TEST_TOKEN";
        String tokenHash;
        try {
            tokenHash = java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(java.nio.charset.StandardCharsets.UTF_8))
            );
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        String todayIst = LocalDate.now(IST).format(DATE_FMT);
        Map<String, Object> activeRow = new java.util.HashMap<>();
        activeRow.put("id", 120002L);
        activeRow.put("session_id", "SESS-LDT-1");
        activeRow.put("status", "LIVE");
        activeRow.put("session_date", todayIst);
        activeRow.put("start_time", "00:00");
        activeRow.put("end_time", "23:59");
        activeRow.put("qr_token_hash", tokenHash);
        activeRow.put("qr_expires_at", ldtFuture);

        FacultyRepository stubRepo = org.mockito.Mockito.mock(FacultyRepository.class);
        org.mockito.Mockito.when(stubRepo.findSessionByIdentifier("SESS-LDT-1")).thenReturn(java.util.Optional.of(activeRow));

        FacultyService svc = new FacultyService(stubRepo, null);
        svc.setClock(Clock.fixed(base, ZoneOffset.UTC));
        assertTrue(svc.validateActiveQrToken("SESS-LDT-1", rawToken),
                "Active TiDB DATETIME(6) LocalDateTime qr_expires_at must be accepted!");

        // Expired LocalDateTime must still be rejected
        activeRow.put("qr_expires_at", ldtPast);
        assertFalse(svc.validateActiveQrToken("SESS-LDT-1", rawToken),
                "Expired TiDB DATETIME(6) LocalDateTime qr_expires_at must be rejected!");
    }
}
