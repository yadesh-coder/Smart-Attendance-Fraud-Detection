package com.smartattendance.cloud;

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
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Isolated H2 integration test verifying V4__add_users_phone.sql additive migration
 * and persistent Admin Profile phone number CRUD without touching any existing table
 * contracts or production databases.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=admin-phone-test-secret-at-least-32-bytes-long-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class AdminProfilePhoneIntegrationTest {

    private static final String ADMIN_PASS = "AdminPhoneTest123!";
    private static final String FAC_PASS = "FacPhoneTest123!";

    @TestConfiguration
    static class H2Config {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:adminphonetest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    private final ObjectMapper mapper = new ObjectMapper();
    private String adminHash;
    private String facHash;

    @BeforeAll
    void initAndMigrate() throws Exception {
        for (String s : new String[]{"prod_attendance_auth_db", "prod_attendance_faculty_db"}) {
            jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + s);
        }
        // Create pre-V4 users table WITHOUT phone column to verify additive migration directly.
        jdbc.execute("CREATE TABLE prod_attendance_auth_db.users (id BIGINT PRIMARY KEY, account_status VARCHAR(20), created_at TIMESTAMP, email VARCHAR(150) UNIQUE, name VARCHAR(255), password_hash VARCHAR(255), role VARCHAR(30), updated_at TIMESTAMP, must_change_password INT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.faculty (id BIGINT AUTO_INCREMENT PRIMARY KEY, created_at TIMESTAMP, department VARCHAR(255), designation VARCHAR(255), email VARCHAR(150) UNIQUE, employee_id VARCHAR(50) UNIQUE, full_name VARCHAR(255), phone VARCHAR(20), status VARCHAR(20), updated_at TIMESTAMP, user_id BIGINT)");
        jdbc.execute("CREATE TABLE prod_attendance_faculty_db.admin_activities (id BIGINT AUTO_INCREMENT PRIMARY KEY, actor_user_id BIGINT, actor_email VARCHAR(150), actor_role VARCHAR(30), action_type VARCHAR(80), entity_type VARCHAR(60), entity_id VARCHAR(120), description VARCHAR(500), created_at TIMESTAMP)");

        adminHash = new BCryptPasswordEncoder(4).encode(ADMIN_PASS);
        facHash = new BCryptPasswordEncoder(4).encode(FAC_PASS);

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Root Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", adminHash);

        // Apply the literal V4__add_users_phone.sql migration against prod_attendance_auth_db.
        String migrationSql = new ClassPathResource("db/migration/V4__add_users_phone.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        String executable = migrationSql.lines()
                .filter(l -> !l.trim().startsWith("--"))
                .reduce("", (a, b) -> a + "\n" + b)
                .replace("ALTER TABLE users", "ALTER TABLE prod_attendance_auth_db.users")
                .trim();
        if (executable.endsWith(";")) {
            executable = executable.substring(0, executable.length() - 1);
        }
        jdbc.execute(executable);

        // Confirm pre-existing row survived with NULL phone.
        assertNull(jdbc.queryForObject("SELECT phone FROM prod_attendance_auth_db.users WHERE id=1", String.class));
        assertEquals("admin@college.edu", jdbc.queryForObject("SELECT email FROM prod_attendance_auth_db.users WHERE id=1", String.class));
    }

    @BeforeEach
    void resetRows() {
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.faculty");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");
        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password, phone) VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Root Admin',?,'ADMIN',CURRENT_TIMESTAMP,0,NULL)", adminHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password, phone) VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'admin2@college.edu','Other Admin',?,'ADMIN',CURRENT_TIMESTAMP,0,'+91 90000 00002')", adminHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users (id, account_status, created_at, email, name, password_hash, role, updated_at, must_change_password, phone) VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Faculty User',?,'FACULTY',CURRENT_TIMESTAMP,0,NULL)", facHash);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (created_at, department, designation, email, employee_id, full_name, phone, status, updated_at, user_id) VALUES (CURRENT_TIMESTAMP,'CSE','Professor','fac@college.edu','EMP1','Faculty User',NULL,'ACTIVE',CURRENT_TIMESTAMP,3)");
    }

    private String login(String email, String pass) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", pass))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    @Test
    void persistsUpdatesValidatesAndPreservesAdminProfilePhoneAndSecurityFields() throws Exception {
        String tok = login("admin@college.edu", ADMIN_PASS);

        // 1. Existing administrator with no phone number returns null phone
        mvc.perform(get("/api/admin/profile").header("Authorization", "Bearer " + tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Root Admin"))
                .andExpect(jsonPath("$.email").value("admin@college.edu"))
                .andExpect(jsonPath("$.phone").value((Object) null))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.accountStatus").value("ACTIVE"));

        // 2. Save valid Indian phone number with +91 country code
        mvc.perform(put("/api/admin/profile").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Root Admin\",\"phone\":\"+91 98765 43210\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("+91 98765 43210"));

        // 3. Phone persists across a fresh GET request
        mvc.perform(get("/api/admin/profile").header("Authorization", "Bearer " + tok))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value("+91 98765 43210"));

        // 4. Update existing phone number, preserving leading zeros & formatting
        for (String valid : List.of("09876543210", "+919876543210", "044-28123456", "+91-91234-56789")) {
            mvc.perform(put("/api/admin/profile").header("Authorization", "Bearer " + tok)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of("name", "Root Admin", "phone", valid))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.phone").value(valid));
            assertEquals(valid, jdbc.queryForObject("SELECT phone FROM prod_attendance_auth_db.users WHERE id=1", String.class));
        }

        // 5. Invalid phone numbers (including old cached frontend placeholder) rejected (400) without overwriting stored phone
        for (String invalid : List.of("+1 (555) 019-2834", "12345", "+91 12345", "abc9876543210", "--------", "+91 98765432101", "9".repeat(21))) {
            mvc.perform(put("/api/admin/profile").header("Authorization", "Bearer " + tok)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(mapper.writeValueAsString(Map.of("name", "Root Admin", "phone", invalid))))
                    .andExpect(status().isBadRequest());
        }
        assertEquals("+91-91234-56789", jdbc.queryForObject("SELECT phone FROM prod_attendance_auth_db.users WHERE id=1", String.class));

        // 6. Name-only update (phone omitted) preserves existing stored phone
        mvc.perform(put("/api/admin/profile").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Updated Admin\",\"email\":\"spoofed@college.edu\",\"role\":\"STUDENT\",\"accountStatus\":\"INACTIVE\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Updated Admin"))
                .andExpect(jsonPath("$.email").value("admin@college.edu"))
                .andExpect(jsonPath("$.phone").value("+91-91234-56789"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andExpect(jsonPath("$.accountStatus").value("ACTIVE"));

        // 7. Other admin, password hash, role, email, and account status remain untouched
        assertEquals("+91 90000 00002", jdbc.queryForObject("SELECT phone FROM prod_attendance_auth_db.users WHERE id=2", String.class));
        assertEquals(adminHash, jdbc.queryForObject("SELECT password_hash FROM prod_attendance_auth_db.users WHERE id=1", String.class));
        assertEquals("ADMIN", jdbc.queryForObject("SELECT role FROM prod_attendance_auth_db.users WHERE id=1", String.class));
        assertEquals("ACTIVE", jdbc.queryForObject("SELECT account_status FROM prod_attendance_auth_db.users WHERE id=1", String.class));
        assertEquals("admin@college.edu", jdbc.queryForObject("SELECT email FROM prod_attendance_auth_db.users WHERE id=1", String.class));

        // 8. Audit log never contains raw phone digits
        List<String> descs = jdbc.queryForList("SELECT description FROM prod_attendance_faculty_db.admin_activities", String.class);
        assertFalse(descs.isEmpty());
        for (String d : descs) {
            assertFalse(d.contains("98765"), "Audit log must not contain phone numbers");
            assertFalse(d.contains("91234"), "Audit log must not contain phone numbers");
        }

        // 9. Explicit empty phone clears DB value to NULL
        mvc.perform(put("/api/admin/profile").header("Authorization", "Bearer " + tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Updated Admin\",\"phone\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.phone").value((Object) null));
        assertNull(jdbc.queryForObject("SELECT phone FROM prod_attendance_auth_db.users WHERE id=1", String.class));

        // 10. Unauthorized (401) and non-ADMIN (403) rejected
        mvc.perform(put("/api/admin/profile")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"No Auth\",\"phone\":\"9876543210\"}"))
                .andExpect(status().isUnauthorized());

        String facTok = login("fac@college.edu", FAC_PASS);
        mvc.perform(put("/api/admin/profile").header("Authorization", "Bearer " + facTok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Fac Spoof\",\"phone\":\"9876543210\"}"))
                .andExpect(status().isForbidden());
    }
}
