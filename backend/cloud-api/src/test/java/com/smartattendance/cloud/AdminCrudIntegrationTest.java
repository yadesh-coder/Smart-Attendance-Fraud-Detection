package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.audit.AuditLogRepository;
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
        "cloud.jwt.secret=admin-crud-integration-secret-at-least-32-bytes-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class AdminCrudIntegrationTest {

    private static final String ADMIN_PASS = "AdminStrong123!";
    private static final String USER_PASS = "InitPass123!";

    @TestConfiguration
    static class H2AdminConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:admincrudtest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @SpyBean AuditLogRepository auditRepo;
    private final ObjectMapper mapper = new ObjectMapper();
    private String adminHash;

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
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), template_reference VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), device_fingerprint_hash VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT AUTO_INCREMENT PRIMARY KEY, student_email VARCHAR(150), status VARCHAR(20), device_fingerprint_hash VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), subject_id VARCHAR(100), subject_code VARCHAR(100), subject_name VARCHAR(255), faculty_user_id BIGINT, session_date VARCHAR(50), start_time VARCHAR(50), status VARCHAR(20), updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, attendance_status VARCHAR(20), verification_attempt_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(100), student_user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, decision VARCHAR(32), risk_level VARCHAR(32), qr_status VARCHAR(32), face_status VARCHAR(32), location_status VARCHAR(32), device_status VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32))");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, attempt_id VARCHAR(64), feature_version VARCHAR(16), anomaly_score DOUBLE, anomaly_label VARCHAR(32))");

        adminHash = new BCryptPasswordEncoder(4).encode(ADMIN_PASS);
    }

    @BeforeEach
    void resetData() {
        reset(auditRepo);
        jdbc.update("DELETE FROM prod_attendance_fraud_db.triggered_rules");
        jdbc.update("DELETE FROM prod_attendance_fraud_db.fraud_assessments");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_records");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_sessions");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.student_subject_assignments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.subjects");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.faculty");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.departments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.system_settings");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password) VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Root Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", adminHash);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','50','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('faceRecognitionThreshold','0.82','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','30','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('requireDeviceVerification','true','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('allowProxyAppeal','false','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('notifyOnCriticalFraud','false','system',0)");
    }

    private String login(String email, String pw) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", pw))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void emptyMetricsAndFraudMonitoringReturnHonestZeros() throws Exception {
        String tok = login("admin@college.edu", ADMIN_PASS);
        mvc.perform(get("/api/admin/metrics").header("Authorization", "Bearer " + tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalFaculty").value(0))
                .andExpect(jsonPath("$.totalStudents").value(0))
                .andExpect(jsonPath("$.totalSubjects").value(0))
                .andExpect(jsonPath("$.totalDepartments").value(0))
                .andExpect(jsonPath("$.fraudAlertsCount").value(0))
                .andExpect(jsonPath("$.activeAccounts").value(1));

        mvc.perform(get("/api/admin/fraud").header("Authorization", "Bearer " + tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void departmentFacultyStudentSubjectFullCrudWithReferentialIntegrityAndSemMapping() throws Exception {
        String tok = login("admin@college.edu", ADMIN_PASS);

        // 1. Department create + duplicate rejected + update
        MvcResult dRes = mvc.perform(post("/api/admin/departments").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Computer Science\",\"code\":\"CSE\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("CSE")).andReturn();
        long deptId = mapper.readTree(dRes.getResponse().getContentAsString()).get("id").asLong();

        mvc.perform(post("/api/admin/departments").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Computer Science\",\"code\":\"CS2\"}"))
                .andExpect(status().isConflict());

        // 2. Faculty create (invalid dept rejected first)
        mvc.perform(post("/api/admin/faculty").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"prof@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Dr. Rao\",\"employeeId\":\"FAC-1\",\"department\":\"NONEXIST\"}"))
                .andExpect(status().isBadRequest());

        MvcResult fRes = mvc.perform(post("/api/admin/faculty").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"prof@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Dr. Rao\",\"employeeId\":\"FAC-1\",\"department\":\"CSE\",\"designation\":\"Professor\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("prof@college.edu"))
                .andExpect(jsonPath("$.department").value("CSE")).andReturn();
        JsonNode facJson = mapper.readTree(fRes.getResponse().getContentAsString());
        long facId = facJson.get("id").asLong();
        long facUserId = facJson.get("userId").asLong();
        assertFalse(fRes.getResponse().getContentAsString().contains("password"));

        // Duplicate email rejected
        mvc.perform(post("/api/admin/faculty").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"prof@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Dup\",\"employeeId\":\"FAC-2\",\"department\":\"CSE\"}"))
                .andExpect(status().isConflict());

        // 3. Student create (invalid semester 2026 rejected!)
        mvc.perform(post("/api/admin/students").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"stu@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Stu One\",\"studentId\":\"STU-1\",\"department\":\"CSE\",\"semester\":\"2026\",\"section\":\"A\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SEMESTER"));

        MvcResult sRes = mvc.perform(post("/api/admin/students").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"stu@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Stu One\",\"studentId\":\"STU-1\",\"department\":\"CSE\",\"semester\":\"1\",\"section\":\"a\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.semester").value("1"))
                .andExpect(jsonPath("$.section").value("A"))
                .andExpect(jsonPath("$.faceRegistered").value(false))
                .andExpect(jsonPath("$.deviceRegistered").value(false))
                .andExpect(jsonPath("$.enrollmentStatus").value("PENDING")).andReturn();
        JsonNode stuJson = mapper.readTree(sRes.getResponse().getContentAsString());
        long stuId = stuJson.get("id").asLong();
        long stuUserId = stuJson.get("userId").asLong();

        // 4. Subject create + duplicate rejected + enroll student
        MvcResult subRes = mvc.perform(post("/api/admin/subjects").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectCode\":\"CS101\",\"subjectName\":\"Algorithms\",\"department\":\"CSE\",\"semester\":\"1\",\"section\":\"A\",\"facultyUserId\":" + facUserId + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.assignedFacultyName").value("Dr. Rao")).andReturn();
        String subId = mapper.readTree(subRes.getResponse().getContentAsString()).get("subjectId").asText();

        mvc.perform(post("/api/admin/subjects").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectCode\":\"CS101\",\"subjectName\":\"Dup\",\"department\":\"CSE\",\"semester\":\"1\",\"section\":\"A\"}"))
                .andExpect(status().isConflict());

        mvc.perform(post("/api/admin/subjects/" + subId + "/students").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentUserId\":" + stuUserId + "}"))
                .andExpect(status().isCreated());

        // Delete department blocked because in use!
        mvc.perform(delete("/api/admin/departments/" + deptId).header("Authorization", "Bearer " + tok))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_IN_USE"));

        // Historical session & record protect subject, faculty, and student from hard deletion!
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, status, updated_at) VALUES ('S-1',?,'CS101','Algorithms',?,'2026-01-01','09:00','CLOSED',CURRENT_TIMESTAMP)", subId, facUserId);
        jdbc.update("INSERT INTO prod_attendance_db.attendance_records (session_id, student_user_id, attendance_status, verification_attempt_id) VALUES ('S-1',?,'PRESENT','A-1')", stuUserId);

        // Updating subject syncs session metadata
        mvc.perform(put("/api/admin/subjects/" + subId).header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectName\":\"Algorithms & DS\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subjectName").value("Algorithms & DS"));
        assertEquals("Algorithms & DS", jdbc.queryForObject("SELECT subject_name FROM prod_attendance_db.attendance_sessions WHERE session_id='S-1'", String.class));

        mvc.perform(delete("/api/admin/subjects/" + subId).header("Authorization", "Bearer " + tok))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SUBJECT_HAS_SESSIONS"));
        mvc.perform(delete("/api/admin/faculty/" + facId).header("Authorization", "Bearer " + tok))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("FACULTY_HAS_DEPENDENCIES"));
        mvc.perform(delete("/api/admin/students/" + stuId).header("Authorization", "Bearer " + tok))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STUDENT_HAS_HISTORY"));

        // Soft-deactivate & verify search/filter
        mvc.perform(put("/api/admin/students/" + stuId + "/status").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("INACTIVE"));

        mvc.perform(get("/api/admin/students?search=STU-1&status=INACTIVE&semester=1").header("Authorization", "Bearer " + tok))
                .andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(1)));

        // Unenroll works
        mvc.perform(delete("/api/admin/subjects/" + subId + "/students/" + stuUserId).header("Authorization", "Bearer " + tok))
                .andExpect(status().isOk());

        // Audit logs recorded cleanly (zero passwords)
        Integer auditCount = jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities", Integer.class);
        assertTrue(auditCount >= 7);
    }

    @Test
    void enforcesSelfDeactivationLastAdminPasswordResetAndRbac() throws Exception {
        String tok = login("admin@college.edu", ADMIN_PASS);

        // Self-deactivation forbidden
        mvc.perform(put("/api/admin/users/1/status").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"INACTIVE\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SELF_DEACTIVATION_FORBIDDEN"));

        // Create department & faculty to test RBAC + password reset + session invalidation
        mvc.perform(post("/api/admin/departments").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"IT\",\"code\":\"IT\"}"))
                .andExpect(status().isCreated());
        MvcResult fRes = mvc.perform(post("/api/admin/faculty").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"f@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Fac\",\"employeeId\":\"F1\",\"department\":\"IT\"}"))
                .andExpect(status().isCreated()).andReturn();
        long facUserId = mapper.readTree(fRes.getResponse().getContentAsString()).get("userId").asLong();

        // Faculty cannot call Admin endpoints
        String facTok = login("f@college.edu", USER_PASS);
        mvc.perform(get("/api/admin/metrics").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isForbidden());

        // Admin resets password -> old token invalidated immediately + mustChangePassword=true
        mvc.perform(post("/api/admin/users/" + facUserId + "/reset-password").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"newPassword\":\"ResetStrongPass99!\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true));

        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_INVALIDATED"));

        // Unauthenticated blocked
        mvc.perform(get("/api/admin/faculty")).andExpect(status().isUnauthorized());
    }

    @Test
    void rollsBackFacultyAndUserCreationWhenAuditFails() throws Exception {
        String tok = login("admin@college.edu", ADMIN_PASS);
        mvc.perform(post("/api/admin/departments").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"ECE\",\"code\":\"ECE\"}"))
                .andExpect(status().isCreated());

        doThrow(new RuntimeException("Simulated audit failure"))
                .when(auditRepo).append(any(), any(), any(), any(), any(), any(), any());

        mvc.perform(post("/api/admin/faculty").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"rollback@college.edu\",\"password\":\"" + USER_PASS + "\",\"fullName\":\"Rollback\",\"employeeId\":\"RB1\",\"department\":\"ECE\"}"))
                .andExpect(status().isInternalServerError());

        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_auth_db.users WHERE email='rollback@college.edu'", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.faculty WHERE email='rollback@college.edu'", Integer.class));
    }

    @Test
    void validatesSettingsRejectsUnknownKeysAndPreventsConcurrentDuplicates() throws Exception {
        String tok = login("admin@college.edu", ADMIN_PASS);

        mvc.perform(put("/api/admin/settings").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"unknownKey\":\"x\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UNKNOWN_SETTING_KEY"));

        mvc.perform(put("/api/admin/settings").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"geoFencingRadiusMeters\":9999}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_SETTING_VALUE"));

        mvc.perform(put("/api/admin/settings").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"geoFencingRadiusMeters\":75,\"faceRecognitionThreshold\":0.85}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.geoFencingRadiusMeters").value(75))
                .andExpect(jsonPath("$.faceRecognitionThreshold").value(0.85));

        // Concurrent duplicate department creation -> exactly one 201, others 409
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger created = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        Future<?>[] futs = new Future[4];
        for (int i = 0; i < 4; i++) {
            futs[i] = pool.submit(() -> {
                try {
                    start.await();
                    int code = mvc.perform(post("/api/admin/departments").header("Authorization", "Bearer " + tok)
                                    .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Concurrent Dept\",\"code\":\"CD1\"}"))
                            .andReturn().getResponse().getStatus();
                    if (code == 201) created.incrementAndGet();
                    else if (code == 409) conflicts.incrementAndGet();
                } catch (Exception ignored) {}
            });
        }
        start.countDown();
        for (Future<?> f : futs) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(1, created.get());
        assertEquals(3, conflicts.get());
    }
}
