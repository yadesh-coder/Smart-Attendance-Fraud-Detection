package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.Map;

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
        "cloud.jwt.secret=student-integration-secret-at-least-32-bytes-ok!!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class StudentIntegrationTest {

    private static final String PASS = "StuStrongPass123!";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    @TestConfiguration
    static class H2StudentConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:studenttest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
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
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), " +
                "session_id VARCHAR(100), student_user_id BIGINT, student_email VARCHAR(150), " +
                "submitted_fingerprint_hash VARCHAR(255), enrolled_fingerprint_hash VARCHAR(255), " +
                "device_label VARCHAR(100), status VARCHAR(50), reason VARCHAR(255), verified_at TIMESTAMP, created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100) UNIQUE, attendance_attempt_id VARCHAR(100), " +
                "student_user_id BIGINT, student_email VARCHAR(150), session_id VARCHAR(100), " +
                "latitude DOUBLE, longitude DOUBLE, accuracy DOUBLE, distance_meters DOUBLE, " +
                "location_timestamp BIGINT, status VARCHAR(50), verified_at TIMESTAMP, created_at TIMESTAMP)");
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
        jdbc.update("DELETE FROM prod_attendance_student_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        // Users: 1=Admin, 2=Faculty, 3=Alice (enrolled), 4=Bob (unenrolled), 5=FirstLoginStu, 6=OtherDeptStu
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Dr. Rao',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'alice@college.edu','Alice',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (4,'ACTIVE',CURRENT_TIMESTAMP,'bob@college.edu','Bob',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (5,'ACTIVE',CURRENT_TIMESTAMP,'newstu@college.edu','New Stu',?,'STUDENT',CURRENT_TIMESTAMP,1)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (6,'ACTIVE',CURRENT_TIMESTAMP,'ece@college.edu','Eve ECE',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);

        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (2,'EMP-1','Dr. Rao','fac@college.edu','CSE','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','60','system',0)");

        // Subjects: SUB-EXP (explicit), SUB-COH (cohort CSE/1/A), SUB-ECE (ECE/1/A), SUB-OFF (inactive)
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-EXP','CS101','Algorithms','CSE','B.Tech','1','1','A',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-COH','CS102','Databases','CSE','B.Tech','1','1','A',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-ECE','EC101','Circuits','ECE','B.Tech','1','1','A',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-OFF','CS199','Archived','CSE','B.Tech','1','1','A',2,'INACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Students (academic_year holds semester 1..8)
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, phone, status, enrollment_status, created_at, updated_at) VALUES (1,3,'ROLL-1','Alice','alice@college.edu','CSE','B.Tech','1','A','9000011111','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, phone, status, enrollment_status, created_at, updated_at) VALUES (2,4,'ROLL-2','Bob','bob@college.edu','CSE','B.Tech','1','A','','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, phone, status, enrollment_status, created_at, updated_at) VALUES (3,5,'ROLL-3','New Stu','newstu@college.edu','CSE','B.Tech','1','A','','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, phone, status, enrollment_status, created_at, updated_at) VALUES (4,6,'ROLL-4','Eve ECE','ece@college.edu','ECE','B.Tech','1','A','','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Alice completed authoritative face (valid 512D vector) & device enrollment (device stored ONLY in attendance_device_db!)
        String secretTpl512 = "[" + "0.04419417,".repeat(511) + "0.04419417]";
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (1,'COMPLETED','v1',?,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)", secretTpl512);
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_user_id, student_email, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (3,'alice@college.edu','COMPLETED','SECRET_FP_HASH','Pixel Browser',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Bob has a stale mirror row in student_db ONLY — authoritative device_db is missing, so MUST NOT be marked enrolled!
        jdbc.update("INSERT INTO prod_attendance_student_db.device_enrollments (student_id, status, device_fingerprint_hash, device_label, enrolled_at, updated_at) VALUES (2,'COMPLETED','STALE_MIRROR','Old Mirror',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Explicit assignment for Alice and Bob 48h ago
        Timestamp past = Timestamp.from(Instant.now().minusSeconds(172800));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-EXP',3,'ACTIVE',?,?)", past, past);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-EXP',4,'ACTIVE',?,?)", past, past);
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private static String sha256(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    private void insertLiveSession(String sid, String subId, String qrPlain, String manualCode, Instant createdAt) throws Exception {
        ZonedDateTime now = ZonedDateTime.now(IST);
        String date = now.toLocalDate().format(DATE_FMT);
        String start = now.toLocalTime().minusMinutes(5).format(TIME_FMT);
        String end = now.toLocalTime().plusMinutes(40).format(TIME_FMT);
        if (now.toLocalTime().isAfter(LocalTime.of(23, 0)) || now.toLocalTime().isBefore(LocalTime.of(0, 10))) {
            start = "00:00"; end = "23:59";
        }
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, allowed_radius_meters, qr_token_hash, plaintext_qr_token, attendance_code, qr_issued_at, qr_expires_at) " +
                        "VALUES (?, ?, ?, ?, 'CS101', 'Algorithms', 2, ?, ?, ?, 'LIVE', 12.9716, 77.5946, 50.0, ?, ?, ?, ?, ?)",
                Timestamp.from(createdAt), Timestamp.from(createdAt), sid, subId, date, start, end,
                sha256(qrPlain), qrPlain, manualCode, Timestamp.from(Instant.now()), Timestamp.from(Instant.now().plusSeconds(120)));
    }

    @Test
    void emptyDashboardProfileRestrictionsEnrollmentAuthorityAndRbac() throws Exception {
        String alice = login("alice@college.edu");
        String bob = login("bob@college.edu");
        String fac = login("fac@college.edu");
        String admin = login("admin@college.edu");
        String newStu = login("newstu@college.edu");

        // Empty dashboard returns accurate zeros & never leaks secrets
        String dashBody = mvc.perform(get("/api/student/dashboard").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentId").value("ROLL-1"))
                .andExpect(jsonPath("$.semester").value("1"))
                .andExpect(jsonPath("$.enrollmentComplete").value(true))
                .andExpect(jsonPath("$.eligibleForAttendance").value(true))
                .andExpect(jsonPath("$.attendancePercentage").value(0.0))
                .andExpect(jsonPath("$.totalAttendanceRecords").value(0))
                .andExpect(jsonPath("$.activeSessionsCount").value(0))
                .andReturn().getResponse().getContentAsString();
        assertFalse(dashBody.contains("0.04419417"));
        assertFalse(dashBody.contains("SECRET_FP_HASH"));

        // Restricted fields ignored on profile update
        mvc.perform(put("/api/student/profile").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Alice Updated\",\"phone\":\"9876543210\",\"role\":\"ADMIN\",\"department\":\"HACK\",\"semester\":\"8\",\"section\":\"Z\",\"studentId\":\"FAKE\",\"status\":\"INACTIVE\",\"enrollmentStatus\":\"PENDING\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Alice Updated"))
                .andExpect(jsonPath("$.phone").value("9876543210"))
                .andExpect(jsonPath("$.department").value("CSE"))
                .andExpect(jsonPath("$.semester").value("1"))
                .andExpect(jsonPath("$.section").value("A"))
                .andExpect(jsonPath("$.studentId").value("ROLL-1"));

        // Bob has mirror device row ONLY in student_db — authoritative device_db is empty -> NOT completed!
        mvc.perform(get("/api/student/enrollment/status").header("Authorization", "Bearer " + bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faceEnrollmentStatus").value("PENDING"))
                .andExpect(jsonPath("$.deviceEnrollmentStatus").value("PENDING"))
                .andExpect(jsonPath("$.enrollmentComplete").value(false))
                .andExpect(jsonPath("$.eligibleForAttendance").value(false))
                .andExpect(jsonPath("$.authoritativeDeviceStore").value("attendance_device_db.device_enrollments"));

        // Start enrollment moves PENDING -> IN_PROGRESS only
        mvc.perform(post("/api/student/enrollment/start").header("Authorization", "Bearer " + bob))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enrollmentStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.enrollmentComplete").value(false));

        // Direct template/hash tampering & extraction blocked
        mvc.perform(post("/api/student/enrollment/face").header("Authorization", "Bearer " + bob).contentType(MediaType.APPLICATION_JSON).content("{\"template\":\"fake\"}")).andExpect(status().isForbidden());
        mvc.perform(post("/api/student/enrollment/device").header("Authorization", "Bearer " + bob).contentType(MediaType.APPLICATION_JSON).content("{\"hash\":\"fake\"}")).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/enrollment/face/stored-template").header("Authorization", "Bearer " + alice)).andExpect(status().isForbidden());

        // Read-only face/device status never leak secrets and truthfully report ML availability & liveness
        String fStat = mvc.perform(get("/api/student/face/status").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.biometricProcessingAvailable").value(false))
                .andExpect(jsonPath("$.mlServiceStatus").value("NOT_CONFIGURED"))
                .andExpect(jsonPath("$.livenessSupported").value(false))
                .andReturn().getResponse().getContentAsString();
        String dStat = mvc.perform(get("/api/student/device/status").header("Authorization", "Bearer " + alice)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertFalse(fStat.contains("0.04419417"));
        assertFalse(fStat.contains("Phase 5G"));
        assertFalse(dStat.contains("SECRET_FP_HASH"));

        // Phase 5G.2 face processing remains fail-closed when ML_ENABLED=false; device & location enforce real validation
        String dummyB64 = java.util.Base64.getEncoder().encodeToString(new byte[120]);
        mvc.perform(post("/api/student/face/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"frame\":\"" + dummyB64 + "\"}"))
                .andExpect(status().isServiceUnavailable());
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + alice)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());

        // RBAC & mandatory password change enforcement
        mvc.perform(get("/api/student/profile")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/student/profile").header("Authorization", "Bearer " + fac)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/profile").header("Authorization", "Bearer " + admin)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/subjects").header("Authorization", "Bearer " + newStu))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    }

    @Test
    void subjectAndSessionEligibilityExcludeClosedExpiredCancelledAndPostCutoff() throws Exception {
        String alice = login("alice@college.edu");
        String eve = login("ece@college.edu");

        // Alice sees explicit SUB-EXP and cohort SUB-COH, NOT SUB-ECE or inactive SUB-OFF
        mvc.perform(get("/api/student/subjects").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)));
        mvc.perform(get("/api/student/subjects/SUB-ECE").header("Authorization", "Bearer " + alice)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/subjects/SUB-OFF").header("Authorization", "Bearer " + alice)).andExpect(status().isForbidden());

        // Insert LIVE eligible, CANCELLED, and expired sessions
        insertLiveSession("S-LIVE", "SUB-EXP", "QR_SECRET_LIVE_123", "004219", Instant.now().minusSeconds(600));
        insertLiveSession("S-ECE", "SUB-ECE", "QR_ECE_999", "999111", Instant.now().minusSeconds(600));
        String yest = LocalDate.now(IST).minusDays(1).format(DATE_FMT);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-EXP', 'SUB-EXP', 'CS101', 'Algorithms', 2, ?, '09:00', '10:00', 'LIVE')", yest);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-CANC', 'SUB-EXP', 'CS101', 'Algorithms', 2, ?, '10:00', '11:00', 'CANCELLED')", yest);

        // Enroll Alice in a new subject AFTER a session started -> excluded by cutoff
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-LATE','CS109','Late','CSE','B.Tech','1','1','A',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        insertLiveSession("S-LATE", "SUB-LATE", "QR_LATE", "111222", Instant.now().minusSeconds(3600));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-LATE',3,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Alice sees ONLY S-LIVE, and NO secrets (qrToken, attendanceCode, latitude, longitude)
        String body = mvc.perform(get("/api/student/attendance/live-sessions").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sessionId").value("S-LIVE"))
                .andExpect(jsonPath("$[0].facultyName").value("Dr. Rao"))
                .andReturn().getResponse().getContentAsString();
        assertFalse(body.contains("QR_SECRET_LIVE_123"));
        assertFalse(body.contains("004219"));
        assertFalse(body.contains("12.9716"));
        assertFalse(body.contains("77.5946"));

        // Eve (ECE) cannot inspect Alice's CSE session
        mvc.perform(get("/api/student/attendance/sessions/by-code/S-LIVE").header("Authorization", "Bearer " + eve))
                .andExpect(status().isForbidden());
    }

    @Test
    void qrAndLeadingZeroManualCodeFailClosedEvaluationAndRateLimiting() throws Exception {
        String alice = login("alice@college.edu");
        String bob = login("bob@college.edu");
        insertLiveSession("S-1", "SUB-EXP", "QR_VALID_TOKEN_ABC", "004219", Instant.now().minusSeconds(600));

        // Bob (enrollment incomplete) blocked even with valid QR
        mvc.perform(post("/api/student/attendance/verify-qr").header("Authorization", "Bearer " + bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-1\",\"qrToken\":\"QR_VALID_TOKEN_ABC\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ENROLLMENT_INCOMPLETE"));

        // Leading-zero manual code succeeds -> creates PENDING attempt, NOT PRESENT record!
        MvcResult codeRes = mvc.perform(post("/api/student/attendance/verify-code").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-1\",\"attendanceCode\":\"004219\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus").value("QR_VALID"))
                .andExpect(jsonPath("$.overallStatus").value("PENDING"))
                .andExpect(jsonPath("$.attendanceStatus").value("PENDING"))
                .andReturn();
        String attemptId = mapper.readTree(codeRes.getResponse().getContentAsString()).get("attemptId").asText();
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-1' AND attendance_status='PRESENT'", Integer.class));

        // Client-submitted verification overrides rejected (403)
        mvc.perform(post("/api/student/attendance/evaluate").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-1\",\"attemptId\":\"" + attemptId + "\",\"faceStatus\":\"FACE_MATCH\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CLIENT_VERIFICATION_FORBIDDEN"));

        // Default production evaluation fails closed -> 503 VERIFICATION_UNAVAILABLE, NEVER marks PRESENT!
        mvc.perform(post("/api/student/attendance/evaluate").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-1\",\"attemptId\":\"" + attemptId + "\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-1'", Integer.class));

        // Invalid manual code rejected + rate limited on repeated attempts
        mvc.perform(post("/api/student/attendance/verify-code").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-1\",\"attendanceCode\":\"12AB56\"}"))
                .andExpect(status().isBadRequest());

        boolean hit429 = false;
        for (int i = 0; i < 10; i++) {
            int code = mvc.perform(post("/api/student/attendance/verify-code").header("Authorization", "Bearer " + alice)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"sessionId\":\"S-1\",\"attendanceCode\":\"999999\"}"))
                    .andReturn().getResponse().getStatus();
            if (code == 429) { hit429 = true; break; }
        }
        assertTrue(hit429, "Expected manual code brute-force rate limit 429");
    }

    @Test
    void historyCalendarFilteringExcludesCancelledAndMarksAutoAbsentNotAttempted() throws Exception {
        String alice = login("alice@college.edu");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-H1', 'SUB-EXP', 'CS101', 'Algorithms', 2, '2026-10-01', '09:00', '10:00', 'CLOSED')");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-H2', 'SUB-COH', 'CS102', 'Databases', 2, '2026-10-02', '11:00', '12:00', 'CLOSED')");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-HC', 'SUB-EXP', 'CS101', 'Algorithms', 2, '2026-10-03', '09:00', '10:00', 'CANCELLED')");

        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-H1', 3, 'PRESENT', 'SAFE', CURRENT_TIMESTAMP, 'ATT-H1')");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-H2', 3, 'ABSENT', 'ABSENT', CURRENT_TIMESTAMP, NULL)");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-HC', 3, 'ABSENT', 'ABSENT', CURRENT_TIMESTAMP, NULL)");
        // Another student's record MUST NOT appear
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at, verification_attempt_id) VALUES ('S-H1', 4, 'PRESENT', 'SAFE', CURRENT_TIMESTAMP, 'ATT-BOB')");

        mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].verificationStatus").value("NOT_ATTEMPTED"))
                .andExpect(jsonPath("$[1].verificationStatus").value("VERIFIED"));

        mvc.perform(get("/api/student/attendance/calendar").header("Authorization", "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalRecords").value(2))
                .andExpect(jsonPath("$.presentCount").value(1))
                .andExpect(jsonPath("$.absentCount").value(1))
                .andExpect(jsonPath("$.attendancePercentage").value(50.0))
                .andExpect(jsonPath("$.calendar", hasSize(2)));

        // Cannot read another student's record by ID
        long bobRecId = jdbc.queryForObject("SELECT id FROM prod_attendance_db.attendance_records WHERE student_user_id=4", Long.class);
        mvc.perform(get("/api/student/attendance/history/" + bobRecId).header("Authorization", "Bearer " + alice))
                .andExpect(status().isNotFound());
    }
}
