package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.audit.AuditLogService;
import com.smartattendance.cloud.security.JwtTokenService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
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
        "cloud.jwt.secret=integration-prod-jwt-secret-min-32-bytes-long-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=3",
        "cloud.rate-limit.login.window-seconds=300"
})
class CloudApiAuthIntegrationTest {

    private static final String SECRET = "integration-prod-jwt-secret-min-32-bytes-long-ok!";
    private static final String PASS = "StrongPass123!";
    private static final String NEW_PASS = "UpdatedStrongPass456!";

    @TestConfiguration
    static class TestConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:cloudapitest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }

        // Minimal test-only probes to verify centralized RBAC and mustChangePassword enforcement
        @RestController
        static class RoleProbeController {
            @GetMapping("/api/admin/probe")
            public Map<String, String> adminProbe() { return Map.of("role", "ADMIN"); }
            @GetMapping("/api/faculty/probe")
            public Map<String, String> facultyProbe() { return Map.of("role", "FACULTY"); }
            @GetMapping("/api/student/probe")
            public Map<String, String> studentProbe() { return Map.of("role", "STUDENT"); }
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtTokenService jwtService;
    @Autowired AuditLogService auditLogService;
    @Autowired TransactionTemplate txTemplate;
    private final ObjectMapper mapper = new ObjectMapper();
    private String initialHash;

    @BeforeAll
    void initSchema() {
        String[] schemas = {
                "prod_attendance_auth_db", "prod_attendance_faculty_db", "prod_attendance_student_db",
                "prod_attendance_db", "prod_attendance_device_db", "prod_attendance_location_db",
                "prod_attendance_fraud_db", "prod_attendance_ml_db"
        };
        for (String s : schemas) jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + s);

        jdbc.execute("CREATE TABLE prod_attendance_auth_db.users (id BIGINT PRIMARY KEY, account_status VARCHAR(20), created_at TIMESTAMP, email VARCHAR(150), name VARCHAR(255), password_hash VARCHAR(255), role VARCHAR(30), updated_at TIMESTAMP, must_change_password INT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.departments (id BIGINT PRIMARY KEY, name VARCHAR(150), code VARCHAR(50))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.faculty (id BIGINT PRIMARY KEY, user_id BIGINT, email VARCHAR(150), department VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.subjects (id BIGINT PRIMARY KEY, subject_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.student_subject_assignments (id BIGINT PRIMARY KEY, subject_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.system_settings (id BIGINT PRIMARY KEY, setting_key VARCHAR(100), setting_value VARCHAR(500))");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.admin_activities (id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_user_id BIGINT, actor_email VARCHAR(150), actor_role VARCHAR(30), action_type VARCHAR(80), entity_type VARCHAR(60), entity_id VARCHAR(120), description VARCHAR(500), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.students (id BIGINT PRIMARY KEY, email VARCHAR(150), department VARCHAR(100), enrollment_status VARCHAR(20))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.face_enrollments (id BIGINT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), template_reference VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_student_db.device_enrollments (id BIGINT PRIMARY KEY, student_id BIGINT, status VARCHAR(20), device_fingerprint_hash VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (id BIGINT PRIMARY KEY, session_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_verification_attempts (id BIGINT PRIMARY KEY, attempt_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (id BIGINT PRIMARY KEY, session_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (id BIGINT PRIMARY KEY, student_email VARCHAR(150), status VARCHAR(20), device_fingerprint_hash VARCHAR(255))");
        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_verification_attempts (id BIGINT PRIMARY KEY, attempt_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT PRIMARY KEY, attempt_id VARCHAR(100))");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT PRIMARY KEY, assessment_id VARCHAR(64))");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT PRIMARY KEY, assessment_id VARCHAR(64))");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT PRIMARY KEY, attempt_id VARCHAR(100))");

        initialHash = new BCryptPasswordEncoder(10).encode(PASS);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty VALUES (1,2,'fac@college.edu','CSE')");
        jdbc.update("INSERT INTO prod_attendance_student_db.students VALUES (1,'stu@college.edu','CSE','COMPLETED')");
    }

    @BeforeEach
    void resetUsersAndAudit() {
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Prod Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", initialHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Prod Faculty',?,'FACULTY',CURRENT_TIMESTAMP,0)", initialHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'stu@college.edu','Prod Student',?,'STUDENT',CURRENT_TIMESTAMP,0)", initialHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (4,'INACTIVE',CURRENT_TIMESTAMP,'off@college.edu','Disabled User',?,'STUDENT',CURRENT_TIMESTAMP,0)", initialHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (5,'ACTIVE',CURRENT_TIMESTAMP,'first@college.edu','First Login Admin',?,'ADMIN',CURRENT_TIMESTAMP,1)", initialHash);
    }

    private String loginAs(String email, String pw, String clientIp) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .header("X-Forwarded-For", clientIp)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", pw))))
                .andExpect(status().isOk())
                .andExpect(header().exists("X-Request-Id"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andReturn();
        String body = r.getResponse().getContentAsString();
        assertFalse(body.contains("password_hash"));
        assertFalse(body.contains("$2a$"));
        return mapper.readTree(body).get("accessToken").asText();
    }

    @Test
    void readinessVerifiesAllRequiredTables() throws Exception {
        mvc.perform(get("/api/ready"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("READY"))
                .andExpect(jsonPath("$.database").value("UP"))
                .andExpect(jsonPath("$.tablesVerified").value(20))
                .andExpect(jsonPath("$.mlServiceStatus").value("NOT_CONFIGURED"));
    }

    @Test
    void handlesInvalidPasswordEmailValidationDisabledAndRateLimit() throws Exception {
        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", "10.0.0.1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@college.edu\",\"password\":\"wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", "10.0.0.2")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@gmail.com\",\"password\":\"StrongPass123!\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_EMAIL"));

        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", "10.0.0.3")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"\",\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", "10.0.0.4")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"off@college.edu\",\"password\":\"" + PASS + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));

        // Rate limit triggers on 4th attempt (max=3)
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/auth/login").header("X-Forwarded-For", "10.0.0.99")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"admin@college.edu\",\"password\":\"wrong\"}"));
        }
        mvc.perform(post("/api/auth/login").header("X-Forwarded-For", "10.0.0.99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@college.edu\",\"password\":\"wrong\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
    }

    @Test
    void rejectsMissingInvalidExpiredWrongIssuerAudienceAndDemoTokens() throws Exception {
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer bad.token.val")).andExpect(status().isUnauthorized());

        var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String demoIss = Jwts.builder().id("d1").issuer("smart-attendance-demo").audience().add("smart-attendance-cloud-api").and()
                .subject("admin@college.edu").claim("userId", 1).claim("role", "ADMIN").claim("pwdVer", jwtService.computePasswordVersion(initialHash))
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(600))).signWith(key).compact();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + demoIss)).andExpect(status().isUnauthorized());

        String demoAud = Jwts.builder().id("d2").issuer("smart-attendance-prod").audience().add("smart-attendance-cloud-demo").and()
                .subject("admin@college.edu").claim("userId", 1).claim("role", "ADMIN").claim("pwdVer", jwtService.computePasswordVersion(initialHash))
                .issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(600))).signWith(key).compact();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + demoAud)).andExpect(status().isUnauthorized());

        String expired = Jwts.builder().id("d3").issuer("smart-attendance-prod").audience().add("smart-attendance-cloud-api").and()
                .subject("admin@college.edu").claim("userId", 1).claim("role", "ADMIN").claim("pwdVer", jwtService.computePasswordVersion(initialHash))
                .issuedAt(Date.from(now.minusSeconds(120))).expiration(Date.from(now.minusSeconds(60))).signWith(key).compact();
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + expired)).andExpect(status().isUnauthorized());
    }

    @Test
    void enforcesRoleBoundariesDefaultDenyAndInternalBlocks() throws Exception {
        String adminTok = loginAs("admin@college.edu", PASS, "10.1.0.1");
        String facTok = loginAs("fac@college.edu", PASS, "10.1.0.2");
        String stuTok = loginAs("stu@college.edu", PASS, "10.1.0.3");

        mvc.perform(get("/api/admin/probe").header("Authorization", "Bearer " + adminTok)).andExpect(status().isOk());
        mvc.perform(get("/api/admin/probe").header("Authorization", "Bearer " + facTok)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/probe").header("Authorization", "Bearer " + stuTok)).andExpect(status().isForbidden());

        mvc.perform(get("/api/faculty/probe").header("Authorization", "Bearer " + facTok)).andExpect(status().isOk());
        mvc.perform(get("/api/faculty/probe").header("Authorization", "Bearer " + stuTok)).andExpect(status().isForbidden());

        mvc.perform(get("/api/student/probe").header("Authorization", "Bearer " + stuTok)).andExpect(status().isOk());
        mvc.perform(get("/api/student/probe").header("Authorization", "Bearer " + facTok)).andExpect(status().isForbidden());

        // Internal & unconfigured routes denied
        mvc.perform(post("/api/fraud/evaluate").header("Authorization", "Bearer " + adminTok)).andExpect(status().isForbidden());
        mvc.perform(get("/api/student/internal/eligible-students").header("Authorization", "Bearer " + adminTok)).andExpect(status().isForbidden());
        mvc.perform(get("/api/unknown/route").header("Authorization", "Bearer " + adminTok)).andExpect(status().isForbidden());
    }

    @Test
    void enforcesMandatoryPasswordChangeInvalidatesOldTokensAndWritesAuditLog() throws Exception {
        String firstTok = loginAs("first@college.edu", PASS, "10.2.0.1");

        // Blocked on protected route until password changed
        mvc.perform(get("/api/admin/probe").header("Authorization", "Bearer " + firstTok))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));

        // Allowed /api/auth/me
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + firstTok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(true));

        // Same password rejected
        mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + firstTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currentPassword", PASS, "newPassword", PASS))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SAME_PASSWORD"));

        // Successful change returns fresh token, clears flag, logs audit
        MvcResult ch = mvc.perform(put("/api/auth/password").header("Authorization", "Bearer " + firstTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("currentPassword", PASS, "newPassword", NEW_PASS))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false))
                .andReturn();
        String freshTok = mapper.readTree(ch.getResponse().getContentAsString()).get("accessToken").asText();

        // Previous token is immediately invalidated!
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + firstTok))
                .andExpect(status().isUnauthorized());

        // Fresh token unlocks Admin route
        mvc.perform(get("/api/admin/probe").header("Authorization", "Bearer " + freshTok))
                .andExpect(status().isOk());

        // Append-only audit entry recorded without password
        Integer auditCnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE action_type='PASSWORD_CHANGED'",
                Integer.class
        );
        assertEquals(1, auditCnt);
        String auditDesc = jdbc.queryForObject(
                "SELECT description FROM prod_attendance_faculty_db.admin_activities LIMIT 1",
                String.class
        );
        assertFalse(auditDesc.contains(NEW_PASS));
    }

    @Test
    void logoutRevokesTokenAndLiveDeactivationBlocksActiveSession() throws Exception {
        String stuTok = loginAs("stu@college.edu", PASS, "10.3.0.1");
        mvc.perform(post("/api/auth/logout").header("Authorization", "Bearer " + stuTok))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + stuTok))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_REVOKED"));

        String facTok = loginAs("fac@college.edu", PASS, "10.3.0.2");
        jdbc.update("UPDATE prod_attendance_auth_db.users SET account_status='INACTIVE' WHERE id=2");
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + facTok))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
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
    void transactionalRollbackRevertsAuditInsert() {
        assertThrows(RuntimeException.class, () ->
                txTemplate.executeWithoutResult(status -> {
                    auditLogService.record(null, "TX_TEST", "USER", "999", "Should roll back");
                    throw new RuntimeException("Simulated failure");
                })
        );
        Integer cnt = jdbc.queryForObject(
                "SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE action_type='TX_TEST'",
                Integer.class
        );
        assertEquals(0, cnt);
    }
}
