package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.faculty.FacultyService;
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
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 5I.4 tests covering:
 * - Advance IST scheduling, non-overlapping multi-session support, overlap rejection
 * - Automatic SCHEDULED -> LIVE, SCHEDULED (missed offline) -> MISSED_REVIEW (no absent),
 *   LIVE -> CLOSED (idempotent concurrent absent marking), legacy CREATED safety,
 *   CANCELLED never restarts
 * - Student exact start/end boundary visibility & eligibility enforcement
 * - Faculty ownership enforcement on edit/cancel/close/start
 * - Shared 8-char password policy (uppercase, digit, special, 72-byte BCrypt limit,
 *   no reuse, session invalidation)
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.scheduler.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=phase5i4-test-jwt-secret-at-least-32-bytes-long!!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.rate-limit.login.max-attempts=100"
})
class Phase5I4SchedulingAndPasswordTest {

    private static final String PASS = "StrongPass1!";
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
            ds.setUrl("jdbc:h2:mem:phase5i4test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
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
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, updated_at TIMESTAMP, " +
                "session_id VARCHAR(100) UNIQUE, subject_id VARCHAR(100), subject_code VARCHAR(100), subject_name VARCHAR(255), " +
                "faculty_user_id BIGINT, session_date VARCHAR(50), start_time VARCHAR(50), end_time VARCHAR(50), status VARCHAR(20), " +
                "latitude DOUBLE, longitude DOUBLE, location_accuracy_meters DOUBLE, location_source VARCHAR(50), location_timestamp BIGINT, " +
                "allowed_radius_meters DOUBLE, qr_token_hash VARCHAR(255), plaintext_qr_token VARCHAR(255), " +
                "attendance_code VARCHAR(20), qr_issued_at TIMESTAMP, qr_expires_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, session_id VARCHAR(100), student_user_id BIGINT, qr_status VARCHAR(50), face_status VARCHAR(50), location_status VARCHAR(50), device_status VARCHAR(50), overall_status VARCHAR(50), created_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, attendance_status VARCHAR(20), decision VARCHAR(20), marked_at TIMESTAMP, verification_attempt_id VARCHAR(100), UNIQUE(session_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, session_id VARCHAR(100), student_user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, session_id VARCHAR(100), student_user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, decision VARCHAR(32), risk_level VARCHAR(32), qr_status VARCHAR(32), face_status VARCHAR(32), location_status VARCHAR(32), device_status VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32))");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(64), feature_version VARCHAR(16), anomaly_score DOUBLE, anomaly_label VARCHAR(32))");

        pwHash = new BCryptPasswordEncoder(4).encode(PASS);
    }

    @BeforeEach
    void seed() {
        jdbc.update("DELETE FROM prod_attendance_auth_db.revoked_tokens");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_records");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_sessions");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.student_subject_assignments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.subjects");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.faculty");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.system_settings");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac1@college.edu','Vishal',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'fac2@college.edu','Other Fac',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (4,'ACTIVE',CURRENT_TIMESTAMP,'stu1@college.edu','Yadesh',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (5,'ACTIVE',CURRENT_TIMESTAMP,'stu2@college.edu','Other Cohort',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);

        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (2,'FAC1','Vishal','fac1@college.edu','AIDS','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (3,'FAC2','Other Fac','fac2@college.edu','CSE','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('AIDS-AD101-S6C','AD101','AI','AIDS','B.Tech','2026','6','C',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('AIDS-AD102-S6C','AD102','ML','AIDS','B.Tech','2026','6','C',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('CSE-CS101-S1A','CS101','DSA','CSE','B.Tech','2026','1','A',3,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (1,4,'STU006','Yadesh','stu1@college.edu','AIDS','B.Tech','6','C','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (2,5,'STU009','Other','stu2@college.edu','CSE','B.Tech','1','A','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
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
    void advanceSchedulingOverlapEditCancelAndStudentHiddenBeforeStart() throws Exception {
        String fac1 = login("fac1@college.edu");
        String fac2 = login("fac2@college.edu");
        String stu1 = login("stu1@college.edu");
        String tomorrow = LocalDate.now(IST).plusDays(1).format(DATE_FMT);

        // Invalid range & already-ended session rejected
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "subjectId", "AIDS-AD101-S6C", "sessionDate", tomorrow,
                                "startTime", "10:30", "endTime", "10:00",
                                "latitude", 10.87, "longitude", 77.02, "allowedRadiusMeters", 100, "locationSource", "MANUAL_MAP"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_TIME_RANGE"));

        String yesterday = LocalDate.now(IST).minusDays(1).format(DATE_FMT);
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "subjectId", "AIDS-AD101-S6C", "sessionDate", yesterday,
                                "startTime", "10:00", "endTime", "10:30",
                                "latitude", 10.87, "longitude", 77.02, "allowedRadiusMeters", 100, "locationSource", "MANUAL_MAP"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("EXPIRED_SESSION_TIME"));

        // Schedule tomorrow 10:00-10:30 IST -> SCHEDULED, no secrets exposed
        MvcResult schedRes = mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "subjectId", "AIDS-AD101-S6C", "sessionDate", tomorrow,
                                "startTime", "10:00", "endTime", "10:30",
                                "latitude", 10.87, "longitude", 77.02, "allowedRadiusMeters", 100, "locationSource", "MANUAL_MAP"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"))
                .andExpect(jsonPath("$.qrToken").doesNotExist())
                .andExpect(jsonPath("$.attendanceCode").doesNotExist())
                .andExpect(jsonPath("$.locationSource").value("MANUAL_MAP"))
                .andReturn();
        String sid = mapper.readTree(schedRes.getResponse().getContentAsString()).get("sessionId").asText();

        // Overlapping session for SAME faculty + SAME classroom group (AD102 S6C) rejected!
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "subjectId", "AIDS-AD102-S6C", "sessionDate", tomorrow,
                                "startTime", "10:15", "endTime", "10:45",
                                "latitude", 10.87, "longitude", 77.02, "allowedRadiusMeters", 100, "locationSource", "MANUAL_MAP"))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVE_SESSION_EXISTS"));

        // Non-overlapping later session (14:00-14:30) for SAME subject ALLOWED!
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "subjectId", "AIDS-AD101-S6C", "sessionDate", tomorrow,
                                "startTime", "14:00", "endTime", "14:30",
                                "latitude", 10.87, "longitude", 77.02, "allowedRadiusMeters", 100, "locationSource", "MANUAL_MAP"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("SCHEDULED"));

        // Hidden from student before start time (list + direct URL blocked!)
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + stu1))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/student/attendance/sessions/by-code/" + sid).header("Authorization", "Bearer " + stu1))
                .andExpect(status().isNotFound());

        // Cannot manually start or close a future SCHEDULED session
        mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/start").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_NOT_STARTED"));
        mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/close").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_NOT_LIVE"));

        // Faculty ownership enforced on edit & cancel
        mvc.perform(put("/api/faculty/attendance/sessions/" + sid).header("Authorization", "Bearer " + fac2)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"endTime\":\"10:45\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/cancel").header("Authorization", "Bearer " + fac2))
                .andExpect(status().isForbidden());

        // Owner edits scheduled session successfully
        mvc.perform(put("/api/faculty/attendance/sessions/" + sid).header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"startTime\":\"11:00\",\"endTime\":\"11:45\",\"allowedRadiusMeters\":120}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startTime").value("11:00"))
                .andExpect(jsonPath("$.endTime").value("11:45"))
                .andExpect(jsonPath("$.allowedRadiusMeters").value(120.0));

        // Owner cancels session -> never auto-starts, zero absent records
        mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/cancel").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        facultyService.reconcileAllOpenSessions();
        assertEquals("CANCELLED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id=?", String.class, sid));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id=?", Integer.class, sid));
    }

    @Test
    void automaticLifecycleHandlesStartMissedReviewLegacyCreatedAndConcurrentClose() throws Exception {
        String stu1 = login("stu1@college.edu");
        String stu2 = login("stu2@college.edu");
        String today = LocalDate.now(IST).format(DATE_FMT);
        String yesterday = LocalDate.now(IST).minusDays(1).format(DATE_FMT);
        Timestamp pastCreated = Timestamp.from(Instant.now().minusSeconds(3600));

        // 1. Due SCHEDULED session (00:00-23:59 today) -> auto-transitions to LIVE and generates QR + manual code
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, allowed_radius_meters, qr_token_hash) " +
                "VALUES (?, ?, 'S-AUTO-LIVE', 'AIDS-AD101-S6C', 'AD101', 'AI', 2, ?, '00:00', '23:59', 'SCHEDULED', 100, 'placeholder')", pastCreated, pastCreated, today);

        // 2. Missed-offline SCHEDULED session (yesterday) -> MISSED_REVIEW, 0 absent!
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, allowed_radius_meters, qr_token_hash) " +
                "VALUES (?, ?, 'S-MISSED', 'AIDS-AD101-S6C', 'AD101', 'AI', 2, ?, '09:00', '10:00', 'SCHEDULED', 100, 'placeholder')", pastCreated, pastCreated, yesterday);

        // 3. Legacy CREATED session (00:00-23:59 today) -> MUST NOT auto-activate to LIVE!
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, allowed_radius_meters, qr_token_hash) " +
                "VALUES (?, ?, 'S-LEGACY', 'AIDS-AD102-S6C', 'AD102', 'ML', 2, ?, '00:00', '23:59', 'CREATED', 100, 'placeholder')", pastCreated, pastCreated, today);

        // Concurrent reconciliation across 4 threads must stay completely idempotent
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch latch = new CountDownLatch(1);
        Future<?>[] futs = new Future[4];
        for (int i = 0; i < 4; i++) {
            futs[i] = pool.submit(() -> {
                try { latch.await(); facultyService.reconcileAllOpenSessions(); }
                catch (InterruptedException ignored) {}
            });
        }
        latch.countDown();
        for (Future<?> f : futs) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        assertEquals("LIVE", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-AUTO-LIVE'", String.class));
        assertNotNull(jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id='S-AUTO-LIVE'", String.class));
        assertNotNull(jdbc.queryForObject("SELECT attendance_code FROM prod_attendance_db.attendance_sessions WHERE session_id='S-AUTO-LIVE'", String.class));

        assertEquals("MISSED_REVIEW", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-MISSED'", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-MISSED'", Integer.class));

        assertEquals("CREATED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-LEGACY'", String.class));

        // Eligible student sees ONLY S-AUTO-LIVE; ineligible student (CSE) sees 0 sessions and gets 403 by code!
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + stu1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sessionId").value("S-AUTO-LIVE"));
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + stu2))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/api/student/attendance/sessions/by-code/S-AUTO-LIVE").header("Authorization", "Bearer " + stu2))
                .andExpect(status().isForbidden());

        // Advance end_time to yesterday -> reconcile closes LIVE idempotently and marks only stu1 ABSENT
        jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET session_date=?, end_time='01:00' WHERE session_id='S-AUTO-LIVE'", yesterday);
        facultyService.reconcileAllOpenSessions();
        facultyService.reconcileAllOpenSessions();
        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-AUTO-LIVE'", String.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-AUTO-LIVE' AND student_user_id=4 AND attendance_status='ABSENT'", Integer.class));
        mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + stu1))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void enforcesEightCharPasswordPolicyAcrossRolesWithSessionInvalidation() throws Exception {
        String stuTok = login("stu1@college.edu");

        // Weak passwords rejected
        for (String weak : new String[]{"Ab1!xyz", "abc123!@", "Abcdef!@", "Abcdef12", "A1!" + "x".repeat(71)}) {
            mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + stuTok)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of("currentPassword", PASS, "newPassword", weak))))
                    .andExpect(status().isBadRequest());
        }

        // Wrong current password rejected
        mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currentPassword", "Wrong1!@", "newPassword", "Valid8!A"))))
                .andExpect(status().isBadRequest());

        // Same password rejected
        mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currentPassword", PASS, "newPassword", PASS))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("SAME_PASSWORD"));

        // Valid 8-character password (no mandatory lowercase!) accepted & invalidates previous JWT
        MvcResult ok = mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + stuTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currentPassword", PASS, "newPassword", "ABC123!@"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists())
                .andReturn();
        String freshTok = mapper.readTree(ok.getResponse().getContentAsString()).get("accessToken").asText();

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + stuTok)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + freshTok)).andExpect(status().isOk());
    }
}
