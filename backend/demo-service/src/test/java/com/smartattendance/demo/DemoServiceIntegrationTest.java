package com.smartattendance.demo;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.demo.security.JwtTokenService;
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

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "demo.db.enabled=false",
        "demo.schema.prefix=demo_",
        "demo.schema.allow-test-prefix=false",
        "demo.jwt.secret=integration-test-demo-jwt-secret-key-min-32-bytes-ok",
        "demo.jwt.issuer=smart-attendance-demo",
        "demo.jwt.audience=smart-attendance-cloud-demo",
        "demo.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "demo.rate-limit.login.max-attempts=50",
        "demo.rate-limit.login.window-seconds=300"
})
class DemoServiceIntegrationTest {

    private static final String TEST_PASS = "TestPassDemo123!";

    @TestConfiguration
    static class H2Config {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:demotest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtTokenService jwtService;
    private final ObjectMapper mapper = new ObjectMapper();

    private String adminToken;
    private String facultyToken;
    private String studentToken;

    @BeforeAll
    void seedH2Schemas() throws Exception {
        String[] schemas = {
                "demo_attendance_auth_db", "demo_attendance_faculty_db", "demo_attendance_student_db",
                "demo_attendance_db", "demo_attendance_device_db", "demo_attendance_location_db",
                "demo_attendance_fraud_db", "demo_attendance_ml_db"
        };
        for (String s : schemas) {
            jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + s);
        }

        jdbc.execute("CREATE TABLE demo_attendance_auth_db.users (id BIGINT PRIMARY KEY, email VARCHAR(150), name VARCHAR(255), role VARCHAR(30), account_status VARCHAR(20), password_hash VARCHAR(255))");
        jdbc.execute("CREATE TABLE demo_attendance_faculty_db.departments (id BIGINT PRIMARY KEY, name VARCHAR(150), code VARCHAR(50), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE demo_attendance_faculty_db.faculty (id BIGINT PRIMARY KEY, user_id BIGINT, employee_id VARCHAR(50), full_name VARCHAR(255), email VARCHAR(150), department VARCHAR(100), designation VARCHAR(100), status VARCHAR(20))");
        jdbc.execute("CREATE TABLE demo_attendance_faculty_db.subjects (id BIGINT PRIMARY KEY, subject_id VARCHAR(100), subject_code VARCHAR(50), subject_name VARCHAR(255), department VARCHAR(100), course VARCHAR(100), academic_year VARCHAR(50), semester VARCHAR(20), section VARCHAR(20), faculty_user_id BIGINT, status VARCHAR(20))");
        jdbc.execute("CREATE TABLE demo_attendance_faculty_db.student_subject_assignments (id BIGINT PRIMARY KEY, subject_id VARCHAR(100), student_user_id BIGINT, status VARCHAR(20))");
        jdbc.execute("CREATE TABLE demo_attendance_faculty_db.admin_activities (id BIGINT PRIMARY KEY, actor_user_id BIGINT, actor_email VARCHAR(150), actor_role VARCHAR(30), action_type VARCHAR(80), entity_type VARCHAR(60), entity_id VARCHAR(120), description VARCHAR(500), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE demo_attendance_faculty_db.system_settings (id BIGINT PRIMARY KEY, setting_key VARCHAR(100), setting_value VARCHAR(500), updated_by VARCHAR(150), updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE demo_attendance_student_db.students (id BIGINT PRIMARY KEY, user_id BIGINT, student_id VARCHAR(50), full_name VARCHAR(255), email VARCHAR(150), phone VARCHAR(20), department VARCHAR(100), course VARCHAR(100), academic_year VARCHAR(20), section VARCHAR(20), status VARCHAR(20), enrollment_status VARCHAR(20))");
        jdbc.execute("CREATE TABLE demo_attendance_student_db.face_enrollments (id BIGINT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), template_reference VARCHAR(255))");
        jdbc.execute("CREATE TABLE demo_attendance_device_db.device_enrollments (id BIGINT PRIMARY KEY, student_email VARCHAR(150), status VARCHAR(20), device_fingerprint_hash VARCHAR(255))");
        jdbc.execute("CREATE TABLE demo_attendance_db.attendance_sessions (id BIGINT PRIMARY KEY, session_id VARCHAR(100), subject_id VARCHAR(100), subject_code VARCHAR(50), subject_name VARCHAR(255), faculty_user_id BIGINT, session_date VARCHAR(20), start_time VARCHAR(20), end_time VARCHAR(20), status VARCHAR(20), allowed_radius_meters DOUBLE, latitude DOUBLE, longitude DOUBLE, plaintext_qr_token VARCHAR(255), qr_token_hash VARCHAR(255), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE demo_attendance_db.attendance_verification_attempts (id BIGINT PRIMARY KEY, attempt_id VARCHAR(100), overall_status VARCHAR(50))");
        jdbc.execute("CREATE TABLE demo_attendance_db.attendance_records (id BIGINT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, attendance_status VARCHAR(20), decision VARCHAR(20), marked_at TIMESTAMP, verification_attempt_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE demo_attendance_fraud_db.fraud_assessments (id BIGINT PRIMARY KEY, assessment_id VARCHAR(64), attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, decision VARCHAR(32), risk_level VARCHAR(32), qr_status VARCHAR(32), face_status VARCHAR(32), location_status VARCHAR(32), device_status VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE demo_attendance_fraud_db.triggered_rules (id BIGINT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32))");
        jdbc.execute("CREATE TABLE demo_attendance_ml_db.ml_attendance_features (id BIGINT PRIMARY KEY, attempt_id VARCHAR(64), feature_version VARCHAR(16), anomaly_score DOUBLE, anomaly_label VARCHAR(32))");
        jdbc.execute("CREATE VIEW demo_attendance_student_db.v_ro_face_enrollments AS SELECT id, student_id, status FROM demo_attendance_student_db.face_enrollments");
        jdbc.execute("CREATE VIEW demo_attendance_device_db.v_ro_device_enrollments AS SELECT id, student_email, status FROM demo_attendance_device_db.device_enrollments");
        jdbc.execute("CREATE VIEW demo_attendance_db.v_ro_attendance_sessions AS SELECT id, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, allowed_radius_meters, created_at FROM demo_attendance_db.attendance_sessions");
        jdbc.execute("CREATE VIEW demo_attendance_ml_db.v_ro_ml_attendance_features AS SELECT attempt_id, feature_version, anomaly_score, anomaly_label FROM demo_attendance_ml_db.ml_attendance_features");

        String hash = new BCryptPasswordEncoder(4).encode(TEST_PASS);
        jdbc.update("INSERT INTO demo_attendance_auth_db.users VALUES (1,'admin.demo@college.edu','Demo Admin','ADMIN','ACTIVE',?)", hash);
        jdbc.update("INSERT INTO demo_attendance_auth_db.users VALUES (2,'faculty.demo@college.edu','Demo Faculty','FACULTY','ACTIVE',?)", hash);
        jdbc.update("INSERT INTO demo_attendance_auth_db.users VALUES (3,'student.demo@college.edu','Demo Student','STUDENT','ACTIVE',?)", hash);
        jdbc.update("INSERT INTO demo_attendance_auth_db.users VALUES (4,'disabled.demo@college.edu','Disabled','STUDENT','INACTIVE',?)", hash);
        jdbc.update("INSERT INTO demo_attendance_auth_db.users VALUES (5,'otherfac.demo@college.edu','Other Faculty','FACULTY','ACTIVE',?)", hash);
        jdbc.update("INSERT INTO demo_attendance_auth_db.users VALUES (6,'otherstu.demo@college.edu','Other Student','STUDENT','ACTIVE',?)", hash);

        jdbc.update("INSERT INTO demo_attendance_faculty_db.departments VALUES (1,'Demo Computing','DEMO',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.faculty VALUES (1,2,'DEMO-FAC-001','Demo Faculty','faculty.demo@college.edu','DEMO','Lecturer','ACTIVE')");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.faculty VALUES (2,5,'DEMO-FAC-002','Other Faculty','otherfac.demo@college.edu','DEMO','Lecturer','ACTIVE')");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.subjects VALUES (1,'DEMO-CS101','CS101','Demo Systems','DEMO','B.Tech','2026','1','A',2,'ACTIVE')");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.subjects VALUES (2,'DEMO-CS202','CS202','Other Course','DEMO','B.Tech','2026','1','B',5,'ACTIVE')");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.student_subject_assignments VALUES (1,'DEMO-CS101',3,'ACTIVE')");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.student_subject_assignments VALUES (2,'DEMO-CS202',6,'ACTIVE')");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.system_settings VALUES (1,'geoFencingRadiusMeters','50','system',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO demo_attendance_faculty_db.admin_activities VALUES (1,1,'admin.demo@college.edu','ADMIN','DEMO_SEED','SYSTEM','1','Synthetic activity',CURRENT_TIMESTAMP)");

        jdbc.update("INSERT INTO demo_attendance_student_db.students VALUES (1,3,'DEMO-STU-001','Demo Student','student.demo@college.edu','9999999999','DEMO','B.Tech','1','A','ACTIVE','PENDING')");
        jdbc.update("INSERT INTO demo_attendance_student_db.students VALUES (2,6,'DEMO-STU-002','Other Student','otherstu.demo@college.edu','8888888888','DEMO','B.Tech','1','B','ACTIVE','PENDING')");
        jdbc.update("INSERT INTO demo_attendance_student_db.face_enrollments VALUES (1,1,'PENDING','SECRET_EMBEDDING_SHOULD_NOT_LEAK')");
        jdbc.update("INSERT INTO demo_attendance_device_db.device_enrollments VALUES (1,'student.demo@college.edu','PENDING','SECRET_HASH_SHOULD_NOT_LEAK')");

        jdbc.update("INSERT INTO demo_attendance_db.attendance_sessions VALUES (1,'SESS-1','DEMO-CS101','CS101','Demo Systems',2,'2026-12-20','09:00','09:45','CLOSED',50,12.3456,77.6543,'SECRET_QR','SECRET_QR_HASH',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO demo_attendance_db.attendance_sessions VALUES (2,'SESS-2','DEMO-CS202','CS202','Other Course',5,'2026-12-21','10:00','10:45','LIVE',50,12.3456,77.6543,'SECRET_QR_2','SECRET_QR_HASH_2',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO demo_attendance_db.attendance_records VALUES (1,'SESS-1',3,'PRESENT','SAFE',TIMESTAMP '2026-12-20 09:05:00','ATT-1')");
        jdbc.update("INSERT INTO demo_attendance_db.attendance_records VALUES (2,'SESS-1',6,'REJECTED','REJECTED',TIMESTAMP '2026-12-20 09:06:00','ATT-2')");
        jdbc.update("INSERT INTO demo_attendance_fraud_db.fraud_assessments VALUES (1,'FRAUD-1','ATT-2','SESS-1',6,'REJECTED','CRITICAL','QR_VALID','FACE_MISMATCH','LOCATION_VALID','DEVICE_VALID',-0.42,'ANOMALOUS',CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO demo_attendance_fraud_db.triggered_rules VALUES (1,'FRAUD-1','R2_FACE_MISMATCH','Face mismatch detected','CRITICAL')");

        adminToken = loginAndGetToken("admin.demo@college.edu", TEST_PASS);
        facultyToken = loginAndGetToken("faculty.demo@college.edu", TEST_PASS);
        studentToken = loginAndGetToken("student.demo@college.edu", TEST_PASS);
    }

    private String loginAndGetToken(String email, String pass) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + pass + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode json = mapper.readTree(r.getResponse().getContentAsString());
        assertFalse(r.getResponse().getContentAsString().contains("password_hash"));
        return json.get("accessToken").asText();
    }

    @Test
    void healthAndReadinessReportDemoServiceOnly() throws Exception {
        mvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.originalMicroservicesOnline").value(false));
        mvc.perform(get("/api/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.database").value("UP"));
    }

    @Test
    void rejectsInvalidPasswordDomainAndDisabledAccounts() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin.demo@college.edu\",\"password\":\"WrongPass!\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password."));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@test.local\",\"password\":\"" + TEST_PASS + "\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Invalid email or password."));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"disabled.demo@college.edu\",\"password\":\"" + TEST_PASS + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
    }

    @Test
    void enforcesMissingAndInvalidJwtAndCrossRoleAuthorization() throws Exception {
        mvc.perform(get("/api/admin/metrics")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/metrics").header("Authorization", "Bearer invalid.jwt.token"))
                .andExpect(status().isUnauthorized());
        String expired = new JwtTokenService("integration-test-demo-jwt-secret-key-min-32-bytes-ok", -1000,
                "smart-attendance-demo", "smart-attendance-cloud-demo").generateToken(1, "admin.demo@college.edu", "ADMIN", "Admin");
        mvc.perform(get("/api/admin/metrics").header("Authorization", "Bearer " + expired))
                .andExpect(status().isUnauthorized());

        mvc.perform(get("/api/admin/metrics").header("Authorization", "Bearer " + studentToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/faculty/subjects").header("Authorization", "Bearer " + studentToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/metrics").header("Authorization", "Bearer " + facultyToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/profile").header("Authorization", "Bearer " + facultyToken)).andExpect(status().isForbidden());
    }

    @Test
    void enforcesStudentOwnershipAndPreventsSensitiveLeaks() throws Exception {
        MvcResult r = mvc.perform(get("/api/student/profile").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.studentId").value("DEMO-STU-001"))
                .andExpect(jsonPath("$.semester").value("1"))
                .andReturn();
        String body = r.getResponse().getContentAsString();
        assertFalse(body.contains("SECRET_EMBEDDING"));
        assertFalse(body.contains("SECRET_HASH"));
        assertFalse(body.contains("9999999999"));

        mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].attendanceStatus").value("PRESENT"));
    }

    @Test
    void enforcesFacultyAssignmentIsolationAndAccurateReports() throws Exception {
        mvc.perform(get("/api/faculty/subjects").header("Authorization", "Bearer " + facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].subjectCode").value("CS101"));

        // Faculty 1 cannot read Faculty 2's subject, student, or session
        mvc.perform(get("/api/faculty/subjects/2").header("Authorization", "Bearer " + facultyToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/faculty/students/2").header("Authorization", "Bearer " + facultyToken)).andExpect(status().isForbidden());
        mvc.perform(get("/api/faculty/attendance/sessions/SESS-2").header("Authorization", "Bearer " + facultyToken)).andExpect(status().isForbidden());

        MvcResult rep = mvc.perform(get("/api/faculty/attendance/reports").header("Authorization", "Bearer " + facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sessionId").value("SESS-1"))
                .andExpect(jsonPath("$[0].department").value("DEMO"))
                .andExpect(jsonPath("$[0].semester").value("1"))
                .andExpect(jsonPath("$[0].section").value("A"))
                .andExpect(jsonPath("$[0].attendedCount").value(1))
                .andExpect(jsonPath("$[0].eligibleCount").value(2))
                .andExpect(jsonPath("$[0].attendancePercentage").value(50.0))
                .andExpect(jsonPath("$[0].durationMinutes").value(45))
                .andReturn();
        assertFalse(rep.getResponse().getContentAsString().contains("SECRET_QR"));
        assertFalse(rep.getResponse().getContentAsString().contains("12.3456"));

        // Orphaned subject_id must yield null metadata (never fabricated or inferred from students)
        jdbc.update("INSERT INTO demo_attendance_db.attendance_sessions VALUES (99,'SESS-ORPHAN','MISSING-SUB','MISS','Orphan Session',2,'2026-01-01','09:00','10:00','CLOSED',50.0,NULL,NULL,NULL,NULL,CURRENT_TIMESTAMP)");
        try {
            mvc.perform(get("/api/faculty/attendance/reports").header("Authorization", "Bearer " + facultyToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.sessionId=='SESS-ORPHAN')].department").value(hasItem(nullValue())))
                    .andExpect(jsonPath("$[?(@.sessionId=='SESS-ORPHAN')].semester").value(hasItem(nullValue())))
                    .andExpect(jsonPath("$[?(@.sessionId=='SESS-ORPHAN')].section").value(hasItem(nullValue())))
                    .andExpect(jsonPath("$[?(@.sessionId=='SESS-1')].department").value(hasItem("DEMO")));

            mvc.perform(get("/api/faculty/attendance/sessions/SESS-1").header("Authorization", "Bearer " + facultyToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.department").value("DEMO"))
                    .andExpect(jsonPath("$.semester").value("1"))
                    .andExpect(jsonPath("$.section").value("A"));
        } finally {
            jdbc.update("DELETE FROM demo_attendance_db.attendance_sessions WHERE id = 99");
        }
    }

    @Test
    void adminReadsFraudAlertsAndTriggeredRulesWithoutMutations() throws Exception {
        mvc.perform(get("/api/admin/metrics").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalFaculty").value(2))
                .andExpect(jsonPath("$.totalStudents").value(2))
                .andExpect(jsonPath("$.fraudAlertsCount").value(1));

        mvc.perform(get("/api/admin/fraud/FRAUD-1").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mlAnomalyScore").value(-0.42))
                .andExpect(jsonPath("$.mlAnomalyLabel").value("ANOMALOUS"))
                .andExpect(jsonPath("$.triggeredRules[0].ruleCode").value("R2_FACE_MISMATCH"));
    }

    @Test
    void rejectsAllMutationsDisabledFeaturesAndInternalEndpoints() throws Exception {
        String[] unavailablePosts = {
                "/api/student/face/enroll", "/api/student/face/verify",
                "/api/student/location/verify", "/api/student/device/enroll",
                "/api/student/attendance/verify-qr", "/api/student/attendance/verify-code",
                "/api/ml/predict"
        };
        for (String p : unavailablePosts) {
            mvc.perform(post(p).header("Authorization", "Bearer " + studentToken))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.code").value("DEMO_FEATURE_UNAVAILABLE"));
        }

        mvc.perform(post("/api/admin/faculty").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEMO_READ_ONLY"));
        mvc.perform(put("/api/admin/settings").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEMO_READ_ONLY"));
        mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEMO_READ_ONLY"));
        mvc.perform(post("/api/faculty/attendance/sessions").header("Authorization", "Bearer " + facultyToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEMO_READ_ONLY"));
        mvc.perform(delete("/api/faculty/subjects/1").header("Authorization", "Bearer " + facultyToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEMO_READ_ONLY"));
        mvc.perform(patch("/api/fraud/alerts/1").header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("DEMO_READ_ONLY"));

        mvc.perform(post("/api/fraud/evaluate")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/student/internal/eligible-students")).andExpect(status().is4xxClientError());
    }

    @Test
    void enforcesRestrictedCorsAllowlist() throws Exception {
        mvc.perform(options("/api/auth/login")
                        .header("Origin", "https://smart-attendance-fraud-detection.pages.dev")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://smart-attendance-fraud-detection.pages.dev"));

        mvc.perform(options("/api/auth/login")
                        .header("Origin", "https://evil.example.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden());
    }

    @Test
    void handlesEmptyDatasetForStudentAndFacultyGracefully() throws Exception {
        String emptyStu = jwtService.generateToken(99L, "empty.demo@college.edu", "STUDENT", "Empty Student");
        mvc.perform(get("/api/student/attendance/history").header("Authorization", "Bearer " + emptyStu))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));

        String emptyFac = jwtService.generateToken(98L, "emptyfac.demo@college.edu", "FACULTY", "Empty Faculty");
        mvc.perform(get("/api/faculty/attendance/reports").header("Authorization", "Bearer " + emptyFac))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }
}
