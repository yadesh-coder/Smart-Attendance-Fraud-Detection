package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.audit.AuditLogRepository;
import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.faculty.FacultyRepository;
import com.smartattendance.cloud.faculty.FacultyService;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.SpyBean;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=faculty-integration-secret-at-least-32-bytes-ok!!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class FacultyIntegrationTest {

    private static final String PASS = "FacStrongPass123!";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    @TestConfiguration
    static class H2FacultyConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:facultytest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired FacultyService facultyService;
    @Autowired FacultyRepository facultyRepo;
    @SpyBean AuditLogRepository auditRepo;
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
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), template_reference VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), device_fingerprint_hash VARCHAR(255))");

        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, updated_at TIMESTAMP, " +
                "session_id VARCHAR(100) UNIQUE, subject_id VARCHAR(100), subject_code VARCHAR(100), subject_name VARCHAR(255), " +
                "faculty_user_id BIGINT, session_date VARCHAR(50), start_time VARCHAR(50), end_time VARCHAR(50), status VARCHAR(20), " +
                "latitude DOUBLE, longitude DOUBLE, location_accuracy_meters DOUBLE, location_source VARCHAR(50), location_timestamp BIGINT, " +
                "allowed_radius_meters DOUBLE, qr_token_hash VARCHAR(255), plaintext_qr_token VARCHAR(255), " +
                "attendance_code VARCHAR(20), qr_issued_at TIMESTAMP, qr_expires_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, " +
                "attendance_status VARCHAR(20), decision VARCHAR(20), marked_at TIMESTAMP, verification_attempt_id VARCHAR(100), " +
                "UNIQUE(session_id, student_user_id))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100), student_user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT, session_id VARCHAR(100), student_user_id BIGINT, " +
                "previous_status VARCHAR(20), new_status VARCHAR(20), reason VARCHAR(500), " +
                "corrected_by_user_id BIGINT, corrected_by_email VARCHAR(150), corrected_by_role VARCHAR(30), created_at TIMESTAMP)");

        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_email VARCHAR(150), status VARCHAR(20), device_fingerprint_hash VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100))");

        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, decision VARCHAR(32), risk_level VARCHAR(32), qr_status VARCHAR(32), face_status VARCHAR(32), location_status VARCHAR(32), device_status VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32))");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(64), feature_version VARCHAR(16), anomaly_score DOUBLE, anomaly_label VARCHAR(32))");

        pwHash = new BCryptPasswordEncoder(4).encode(PASS);
    }

    @BeforeEach
    void seedData() {
        reset(auditRepo);
        jdbc.update("DELETE FROM prod_attendance_fraud_db.triggered_rules");
        jdbc.update("DELETE FROM prod_attendance_fraud_db.fraud_assessments");
        jdbc.update("DELETE FROM prod_attendance_ml_db.ml_attendance_features");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_corrections");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_records");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_sessions");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.student_subject_assignments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.subjects");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.faculty");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.departments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.system_settings");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        // Users: 1=Admin, 2=Faculty1, 3=Faculty2, 4=Stu1, 5=Stu2, 6=StuInactive, 7=StuCohort, 8=FirstLoginFac
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac1@college.edu','Dr. One',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'fac2@college.edu','Dr. Two',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (4,'ACTIVE',CURRENT_TIMESTAMP,'stu1@college.edu','Alice',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (5,'ACTIVE',CURRENT_TIMESTAMP,'stu2@college.edu','Bob',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (6,'INACTIVE',CURRENT_TIMESTAMP,'stu3@college.edu','Carol Inactive',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (7,'ACTIVE',CURRENT_TIMESTAMP,'stu4@college.edu','Dave Cohort',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (8,'ACTIVE',CURRENT_TIMESTAMP,'firstfac@college.edu','New Fac',?,'FACULTY',CURRENT_TIMESTAMP,1)", pwHash);

        jdbc.update("INSERT INTO prod_attendance_faculty_db.departments (name, code, created_at) VALUES ('Computer Science','CSE',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, designation, phone, status, created_at, updated_at) VALUES (2,'EMP-1','Dr. One','fac1@college.edu','CSE','Professor','9876543210','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, designation, phone, status, created_at, updated_at) VALUES (3,'EMP-2','Dr. Two','fac2@college.edu','CSE','Lecturer','9999999999','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, designation, phone, status, created_at, updated_at) VALUES (8,'EMP-3','New Fac','firstfac@college.edu','CSE','Lecturer','','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Subject SUB-EXP (Faculty 1, explicit assignments) & SUB-COH (Faculty 1, cohort fallback) & SUB-OTHER (Faculty 2)
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-EXP','CS101','Algorithms','CSE','B.Tech','1','1','A',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-COH','CS102','Databases','CSE','B.Tech','1','1','B',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-OTHER','CS201','Networks','CSE','B.Tech','2','3','A',3,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Students
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (1,4,'ROLL-1','Alice','stu1@college.edu','CSE','B.Tech','1','A','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (2,5,'ROLL-2','Bob','stu2@college.edu','CSE','B.Tech','1','A','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (3,6,'ROLL-3','Carol Inactive','stu3@college.edu','CSE','B.Tech','1','A','INACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (4,7,'ROLL-4','Dave Cohort','stu4@college.edu','CSE','B.Tech','1','B','ACTIVE','COMPLETED',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        // Face & device enrollments for Alice
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, template_reference) VALUES (1,'COMPLETED','tpl-ref-1')");
        jdbc.update("INSERT INTO prod_attendance_device_db.device_enrollments (student_email, status, device_fingerprint_hash) VALUES ('stu1@college.edu','COMPLETED','fp-hash-1')");

        // Explicit assignments on SUB-EXP (assigned 48h ago so yesterday's session includes Alice, Bob, Carol(inactive))
        Timestamp past = Timestamp.from(Instant.now().minusSeconds(172800));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-EXP',4,'ACTIVE',?,?)", past, past);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-EXP',5,'ACTIVE',?,?)", past, past);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-EXP',6,'ACTIVE',?,?)", past, past);

        // Settings
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','50','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','30','system',0)");
    }

    private String login(String email, String pw) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", pw))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String createOpenSessionBody(String subjectId, double lat, double lon, double radius, int durationMinutes) throws Exception {
        ZonedDateTime now = ZonedDateTime.now(IST);
        String date = now.toLocalDate().format(DATE_FMT);
        String start = now.toLocalTime().format(TIME_FMT);
        String end = now.toLocalTime().plusMinutes(durationMinutes).format(TIME_FMT);
        // Handle late-night IST wrap cleanly by clamping inside the same day for test determinism
        if (now.toLocalTime().isAfter(LocalTime.of(22, 0))) {
            start = "09:00";
            end = "10:00";
            date = now.toLocalDate().plusDays(1).format(DATE_FMT);
        }
        return mapper.writeValueAsString(Map.of(
                "subjectId", subjectId,
                "sessionDate", date,
                "startTime", start,
                "endTime", end,
                "durationMinutes", durationMinutes,
                "latitude", lat,
                "longitude", lon,
                "allowedRadiusMeters", radius,
                "locationAccuracyMeters", 12.5
        ));
    }

    @Test
    void emptyAnalyticsProfileUpdateAndForbiddenRoleProtection() throws Exception {
        String fac1 = login("fac1@college.edu", PASS);
        String admin = login("admin@college.edu", PASS);
        String stu = login("stu1@college.edu", PASS);
        String firstFac = login("firstfac@college.edu", PASS);

        // Empty analytics returns honest zero-denominator safe defaults
        mvc.perform(get("/api/faculty/analytics").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.averageAttendanceRate").value(0.0))
                .andExpect(jsonPath("$.totalClassesConducted").value(0))
                .andExpect(jsonPath("$.assignedSubjectsCount").value(2))
                .andExpect(jsonPath("$.totalEligibleStudents").value(3)); // Alice, Bob (explicit active) + Dave (cohort active)

        // Profile update alters only name & phone, ignores unauthorized fields
        mvc.perform(put("/api/faculty/profile").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Dr. One Updated\",\"phone\":\"1112223333\",\"department\":\"HACKED\",\"role\":\"ADMIN\",\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Dr. One Updated"))
                .andExpect(jsonPath("$.phone").value("1112223333"))
                .andExpect(jsonPath("$.department").value("CSE"))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        assertEquals("Dr. One Updated", jdbc.queryForObject("SELECT name FROM prod_attendance_auth_db.users WHERE id=2", String.class));

        // RBAC & unauthenticated & mandatory password change enforcement
        mvc.perform(get("/api/faculty/subjects")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/faculty/subjects").header("Authorization", "Bearer " + stu)).andExpect(status().isForbidden());
        mvc.perform(get("/api/faculty/subjects").header("Authorization", "Bearer " + admin)).andExpect(status().isForbidden());
        mvc.perform(get("/api/faculty/subjects").header("Authorization", "Bearer " + firstFac))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
    }

    @Test
    void enforcesSubjectStudentAndSessionOwnershipAndEligibilityRules() throws Exception {
        String fac1 = login("fac1@college.edu", PASS);
        String fac2 = login("fac2@college.edu", PASS);

        // Faculty 1 cannot read Faculty 2's subject
        mvc.perform(get("/api/faculty/subjects/SUB-OTHER").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isForbidden());

        // Explicit eligibility excludes inactive Carol by default, includes with flag
        mvc.perform(get("/api/faculty/subjects/SUB-EXP/students").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].faceRegistered").value(true))
                .andExpect(jsonPath("$[0].deviceRegistered").value(true));

        mvc.perform(get("/api/faculty/subjects/SUB-EXP/students?includeInactive=true").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));

        // Cohort eligibility resolves Dave on SUB-COH
        mvc.perform(get("/api/faculty/subjects/SUB-COH/students").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].studentId").value("ROLL-4"));

        // Create session as Faculty 2 -> Faculty 1 forbidden to view/start/close/cancel/rotate
        MvcResult otherSess = mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac2)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOpenSessionBody("SUB-OTHER", 12.9716, 77.5946, 50, 45)))
                .andExpect(status().isCreated()).andReturn();
        String otherSid = mapper.readTree(otherSess.getResponse().getContentAsString()).get("sessionId").asText();

        mvc.perform(get("/api/faculty/attendance/sessions/" + otherSid).header("Authorization", "Bearer " + fac1)).andExpect(status().isForbidden());
        mvc.perform(post("/api/faculty/attendance/sessions/" + otherSid + "/start").header("Authorization", "Bearer " + fac1)).andExpect(status().isForbidden());
        mvc.perform(post("/api/faculty/attendance/sessions/" + otherSid + "/close").header("Authorization", "Bearer " + fac1)).andExpect(status().isForbidden());
        mvc.perform(post("/api/faculty/attendance/sessions/" + otherSid + "/cancel").header("Authorization", "Bearer " + fac1)).andExpect(status().isForbidden());
        mvc.perform(post("/api/faculty/attendance/sessions/" + otherSid + "/rotate-qr").header("Authorization", "Bearer " + fac1)).andExpect(status().isForbidden());
    }

    @Test
    void fullSessionLifecycleQrRotationManualCodeValidationAndRateLimiting() throws Exception {
        String fac1 = login("fac1@college.edu", PASS);

        // Validation guards: invalid GPS, poor accuracy, invalid radius, invalid duration
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB-EXP\",\"latitude\":999,\"longitude\":77.5,\"allowedRadiusMeters\":50,\"durationMinutes\":30}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_LOCATION"));
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB-EXP\",\"latitude\":12.9,\"longitude\":77.5,\"locationAccuracyMeters\":250,\"allowedRadiusMeters\":50,\"durationMinutes\":30}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("POOR_LOCATION_ACCURACY"));
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB-EXP\",\"latitude\":12.9,\"longitude\":77.5,\"allowedRadiusMeters\":5,\"durationMinutes\":30}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RADIUS"));
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB-EXP\",\"latitude\":12.9,\"longitude\":77.5,\"allowedRadiusMeters\":50,\"durationMinutes\":300}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_DURATION"));

        // Create future/scheduled session -> starts as SCHEDULED (no secrets exposed), or LIVE if immediate
        MvcResult createRes = mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOpenSessionBody("SUB-EXP", 12.9716, 77.5946, 50, 45)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status", anyOf(is("LIVE"), is("SCHEDULED"))))
                .andReturn();
        JsonNode createdJson = mapper.readTree(createRes.getResponse().getContentAsString());
        String sid = createdJson.get("sessionId").asText();

        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOpenSessionBody("SUB-EXP", 12.9716, 77.5946, 50, 45)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACTIVE_SESSION_EXISTS"));

        // Edit radius while open works
        mvc.perform(put("/api/faculty/attendance/sessions/" + sid).header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"allowedRadiusMeters\":75}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedRadiusMeters").value(75.0));

        // Ensure session is LIVE (for late-night test runs where createOpenSessionBody schedules tomorrow 09:00)
        if ("SCHEDULED".equals(createdJson.get("status").asText())) {
            String today = LocalDate.now(IST).format(DATE_FMT);
            jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET session_date=?, start_time='00:00', end_time='23:59', status='CREATED' WHERE session_id=?", today, sid);
        }

        // Start session (ensures LIVE with dynamic QR + 6-digit code)
        MvcResult startRes = mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/start").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LIVE"))
                .andReturn();
        JsonNode liveJson = mapper.readTree(startRes.getResponse().getContentAsString());
        String qr1 = liveJson.get("qrToken").asText();
        String code1 = liveJson.get("attendanceCode").asText();

        assertTrue(facultyService.validateActiveQrToken(sid, qr1));
        assertFalse(facultyService.validateActiveQrToken("OTHER-SESSION", qr1));
        assertTrue(facultyService.validateActiveManualCode(sid, "stu-ok", code1));
        assertFalse(facultyService.validateActiveManualCode(sid, "stu-bad", "000000"));

        // Rotate QR invalidates old QR token
        MvcResult rotRes = mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/rotate-qr").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk()).andReturn();
        String qr2 = mapper.readTree(rotRes.getResponse().getContentAsString()).get("qrToken").asText();
        assertNotEquals(qr1, qr2);
        assertFalse(facultyService.validateActiveQrToken(sid, qr1));
        assertTrue(facultyService.validateActiveQrToken(sid, qr2));

        // Expired QR rejected
        jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET qr_expires_at = ? WHERE session_id = ?",
                Timestamp.from(Instant.now().minusSeconds(120)), sid);
        assertFalse(facultyService.validateActiveQrToken(sid, qr2));

        // Rate limiting on manual code (max=8 attempts)
        for (int i = 0; i < 8; i++) {
            assertFalse(facultyService.validateActiveManualCode(sid, "brute-stu", "123456"));
        }
        assertThrows(CloudApiException.class, () -> facultyService.validateActiveManualCode(sid, "brute-stu", "123456"));

        // Close session clears QR & code, blocks further edits, prevents validation
        mvc.perform(post("/api/faculty/attendance/sessions/" + sid + "/close").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CLOSED"))
                .andExpect(jsonPath("$.qrToken").doesNotExist())
                .andExpect(jsonPath("$.attendanceCode").doesNotExist())
                .andExpect(jsonPath("$.newlyMarkedAbsentCount").value(2)); // Alice & Bob (excludes inactive Carol)

        assertFalse(facultyService.validateActiveQrToken(sid, qr2));
        mvc.perform(put("/api/faculty/attendance/sessions/" + sid).header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"allowedRadiusMeters\":90}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_NOT_EDITABLE"));

        // DB credentials actually cleared
        assertNull(jdbc.queryForObject("SELECT plaintext_qr_token FROM prod_attendance_db.attendance_sessions WHERE session_id=?", String.class, sid));
        assertNull(jdbc.queryForObject("SELECT attendance_code FROM prod_attendance_db.attendance_sessions WHERE session_id=?", String.class, sid));
    }

    @Test
    void autoAbsentIdempotentRestartSafePreservesDecisionsAndExcludesNewEnrollmentsAndCancelled() throws Exception {
        String fac1 = login("fac1@college.edu", PASS);

        // Insert a past-expired LIVE session directly (simulates restart/sleep after deadline)
        String pastDate = LocalDate.now(IST).minusDays(1).format(DATE_FMT);
        Timestamp sessionCreated = Timestamp.from(Instant.now().minusSeconds(86400));
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, allowed_radius_meters) " +
                        "VALUES (?, ?, 'S-EXP', 'SUB-EXP', 'CS101', 'Algorithms', 2, ?, '09:00', '10:00', 'LIVE', 50)",
                sessionCreated, sessionCreated, pastDate);

        // Alice already marked PRESENT; add a newly enrolled active student AFTER session creation
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at) VALUES ('S-EXP', 4, 'PRESENT', 'PRESENT', ?)", sessionCreated);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-EXP', 7, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");

        // Reconcile endpoint marks only Bob ABSENT (preserves Alice PRESENT, skips inactive Carol & newly enrolled Dave)
        mvc.perform(post("/api/faculty/attendance/sessions/reconcile").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newlyMarkedAbsentCount").value(1));

        // Second reconcile is completely idempotent
        mvc.perform(post("/api/faculty/attendance/sessions/reconcile").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newlyMarkedAbsentCount").value(0));

        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM prod_attendance_db.attendance_sessions WHERE session_id='S-EXP'", String.class));
        assertEquals("PRESENT", jdbc.queryForObject("SELECT attendance_status FROM prod_attendance_db.attendance_records WHERE session_id='S-EXP' AND student_user_id=4", String.class));
        assertEquals("ABSENT", jdbc.queryForObject("SELECT attendance_status FROM prod_attendance_db.attendance_records WHERE session_id='S-EXP' AND student_user_id=5", String.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-EXP' AND student_user_id IN (6,7)", Integer.class));

        // Direct concurrent markAbsentIdempotently safety test
        var sessRow = facultyRepo.findSessionByIdentifier("S-EXP").orElseThrow();
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger totalInserted = new AtomicInteger();
        Future<?>[] futs = new Future[4];
        for (int i = 0; i < 4; i++) {
            futs[i] = pool.submit(() -> {
                try { latch.await(); totalInserted.addAndGet(facultyService.markAbsentIdempotently(sessRow)); }
                catch (InterruptedException ignored) {}
            });
        }
        latch.countDown();
        for (Future<?> f : futs) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(0, totalInserted.get());

        // Cancelled session marks NOBODY absent and is excluded from reports & analytics
        MvcResult cRes = mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOpenSessionBody("SUB-COH", 12.9716, 77.5946, 50, 45)))
                .andExpect(status().isCreated()).andReturn();
        String cSid = mapper.readTree(cRes.getResponse().getContentAsString()).get("sessionId").asText();

        mvc.perform(post("/api/faculty/attendance/sessions/" + cSid + "/cancel").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id=?", Integer.class, cSid));

        mvc.perform(get("/api/faculty/attendance/reports").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].sessionId").value("S-EXP"))
                .andExpect(jsonPath("$[0].department").value("CSE"))
                .andExpect(jsonPath("$[0].semester").value("1"))
                .andExpect(jsonPath("$[0].section").value("A"))
                .andExpect(jsonPath("$[0].attendancePercentage").value(50.0));
    }

    @Test
    void transactionalManualCorrectionRollbackHistoryCsvFormulaEscapeAndFraudIsolation() throws Exception {
        String fac1 = login("fac1@college.edu", PASS);

        // Open session rejects manual correction
        MvcResult openRes = mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createOpenSessionBody("SUB-COH", 12.9716, 77.5946, 50, 45)))
                .andExpect(status().isCreated()).andReturn();
        JsonNode openJson = mapper.readTree(openRes.getResponse().getContentAsString());
        String openSid = openJson.get("sessionId").asText();
        if ("SCHEDULED".equals(openJson.get("status").asText())) {
            String today = LocalDate.now(IST).format(DATE_FMT);
            jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET session_date=?, start_time='00:00', end_time='23:59', status='LIVE' WHERE session_id=?", today, openSid);
        }
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, decision, marked_at) VALUES (?, 7, 'ABSENT', 'ABSENT', CURRENT_TIMESTAMP)", openSid);
        long openRecId = jdbc.queryForObject("SELECT id FROM prod_attendance_db.attendance_records WHERE session_id=?", Long.class, openSid);

        mvc.perform(put("/api/faculty/attendance/records/" + openRecId + "/correction").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"Manual override test\"}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_STILL_OPEN"));

        // Close session and test atomic rollback when audit fails
        mvc.perform(post("/api/faculty/attendance/sessions/" + openSid + "/close").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk());

        doThrow(new RuntimeException("Simulated audit failure"))
                .when(auditRepo).append(any(), any(), any(), any(), any(), any(), any());
        mvc.perform(put("/api/faculty/attendance/records/" + openRecId + "/correction").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"Rollback verification\"}"))
                .andExpect(status().isInternalServerError());
        assertEquals("ABSENT", jdbc.queryForObject("SELECT attendance_status FROM prod_attendance_db.attendance_records WHERE id=?", String.class, openRecId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_corrections WHERE attendance_record_id=?", Integer.class, openRecId));

        // Succeed after resetting audit spy -> updates record + appends correction + appends audit log
        reset(auditRepo);
        mvc.perform(put("/api/faculty/attendance/records/" + openRecId + "/correction").header("Authorization", "Bearer " + fac1)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newStatus\":\"PRESENT\",\"reason\":\"Verified medical exemption\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.previousStatus").value("ABSENT"))
                .andExpect(jsonPath("$.newStatus").value("PRESENT"));

        mvc.perform(get("/api/faculty/attendance/records/" + openRecId + "/corrections").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].reason").value("Verified medical exemption"));

        // History filter & pagination
        mvc.perform(get("/api/faculty/attendance/history?subjectId=SUB-COH&status=PRESENT&search=Dave").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].studentName").value("Dave Cohort"));

        // CSV formula-injection neutralization
        jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET subject_name='=CMD()' WHERE session_id=?", openSid);
        String csv = mvc.perform(get("/api/faculty/reports/export").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", containsString("text/csv")))
                .andReturn().getResponse().getContentAsString();
        assertTrue(csv.contains("\"'=CMD()\""));

        // Faculty-scoped read-only fraud alerts (excludes Faculty 2's sessions)
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status) " +
                "VALUES (CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 'S-F2', 'SUB-OTHER', 'CS201', 'Networks', 3, '2026-01-01', '09:00', '10:00', 'CLOSED')");
        jdbc.update("INSERT INTO prod_attendance_fraud_db.fraud_assessments (assessment_id, attempt_id, session_id, student_user_id, decision, risk_level, qr_status, face_status, location_status, device_status, created_at) " +
                "VALUES ('FA-1', 'ATT-1', ?, 7, 'SUSPICIOUS', 'HIGH', 'VALID', 'MATCH', 'OUTSIDE', 'VALID', CURRENT_TIMESTAMP)", openSid);
        jdbc.update("INSERT INTO prod_attendance_fraud_db.fraud_assessments (assessment_id, attempt_id, session_id, student_user_id, decision, risk_level, qr_status, face_status, location_status, device_status, created_at) " +
                "VALUES ('FA-2', 'ATT-2', 'S-F2', 4, 'REJECTED', 'CRITICAL', 'INVALID', 'MISMATCH', 'OUTSIDE', 'INVALID', CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_fraud_db.triggered_rules (assessment_id, rule_code, rule_description, severity) VALUES ('FA-1', 'R4', 'Outside geofence', 'HIGH')");

        mvc.perform(get("/api/faculty/fraud-alerts").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].assessmentId").value("FA-1"));
        mvc.perform(get("/api/faculty/fraud-alerts/FA-1").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.triggeredRules[0].ruleCode").value("R4"));
        mvc.perform(get("/api/faculty/fraud-alerts/FA-2").header("Authorization", "Bearer " + fac1))
                .andExpect(status().isNotFound());
    }
}
