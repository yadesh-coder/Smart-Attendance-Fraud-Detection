package com.smartattendance.cloud;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.device.DeviceDtos.DeviceSignalRequest;
import com.smartattendance.cloud.device.DeviceService;
import com.smartattendance.cloud.location.LocationService;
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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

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
        "cloud.jwt.secret=dev-loc-integration-secret-at-least-32-bytes-ok!!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev",
        "cloud.rate-limit.login.max-attempts=100",
        "cloud.rate-limit.login.window-seconds=300"
})
class DeviceAndLocationIntegrationTest {

    private static final String PASS = "StrongPass123!";
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final double REF_LAT = 12.9716;
    private static final double REF_LON = 77.5946;

    @TestConfiguration
    static class H2DevLocConfig {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:devloctest;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired DeviceService deviceService;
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
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_corrections (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_record_id BIGINT)");

        jdbc.execute("CREATE TABLE prod_attendance_device_db.device_enrollments (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, student_user_id BIGINT, student_email VARCHAR(150) UNIQUE, " +
                "status VARCHAR(20), device_fingerprint_hash VARCHAR(255), device_label VARCHAR(100), enrolled_at TIMESTAMP, updated_at TIMESTAMP)");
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
        jdbc.update("DELETE FROM prod_attendance_location_db.location_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_device_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.device_enrollments");
        jdbc.update("DELETE FROM prod_attendance_student_db.face_enrollments");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_records");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_verification_attempts");
        jdbc.update("DELETE FROM prod_attendance_db.attendance_sessions");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.student_subject_assignments");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.subjects");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.faculty");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.admin_activities");
        jdbc.update("DELETE FROM prod_attendance_faculty_db.system_settings");
        jdbc.update("DELETE FROM prod_attendance_student_db.students");
        jdbc.update("DELETE FROM prod_attendance_auth_db.users");

        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (1,'ACTIVE',CURRENT_TIMESTAMP,'admin@college.edu','Admin',?,'ADMIN',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (2,'ACTIVE',CURRENT_TIMESTAMP,'fac@college.edu','Dr. Rao',?,'FACULTY',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (3,'ACTIVE',CURRENT_TIMESTAMP,'alice@college.edu','Alice',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);
        jdbc.update("INSERT INTO prod_attendance_auth_db.users VALUES (4,'ACTIVE',CURRENT_TIMESTAMP,'bob@college.edu','Bob',?,'STUDENT',CURRENT_TIMESTAMP,0)", pwHash);

        jdbc.update("INSERT INTO prod_attendance_faculty_db.faculty (user_id, employee_id, full_name, email, department, status, created_at, updated_at) VALUES (2,'EMP-1','Dr. Rao','fac@college.edu','CSE','ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.subjects (subject_id, subject_code, subject_name, department, course, academic_year, semester, section, faculty_user_id, status, created_at, updated_at) VALUES ('SUB-1','CS101','Algorithms','CSE','B.Tech','1','1','A',2,'ACTIVE',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (1,3,'R1','Alice','alice@college.edu','CSE','B.Tech','1','A','ACTIVE','IN_PROGRESS',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.students (id, user_id, student_id, full_name, email, department, course, academic_year, section, status, enrollment_status, created_at, updated_at) VALUES (2,4,'R2','Bob','bob@college.edu','CSE','B.Tech','1','A','ACTIVE','PENDING',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
        jdbc.update("INSERT INTO prod_attendance_student_db.face_enrollments (student_id, status, model_version, template_reference, enrolled_at, updated_at) VALUES (1,'COMPLETED','v1','tpl-alice',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");

        Timestamp past = Timestamp.from(Instant.now().minusSeconds(172800));
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-1',3,'ACTIVE',?,?)", past, past);
        jdbc.update("INSERT INTO prod_attendance_faculty_db.student_subject_assignments (subject_id, student_user_id, status, assigned_at, updated_at) VALUES ('SUB-1',4,'ACTIVE',?,?)", past, past);

        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('geoFencingRadiusMeters','100','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('requireDeviceVerification','true','system',0)");
        jdbc.update("INSERT INTO prod_attendance_faculty_db.system_settings (setting_key, setting_value, updated_by, version) VALUES ('qrCodeValiditySeconds','60','system',0)");
    }

    private String login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("email", email, "password", PASS))))
                .andExpect(status().isOk()).andReturn();
        return mapper.readTree(r.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private Map<String, Object> devicePayload(String ua, String platform, String screen, String label, String sid, String aid) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("userAgent", ua);
        m.put("platform", platform);
        m.put("language", "en-IN");
        m.put("screenDimensions", screen);
        m.put("timezone", "Asia/Kolkata");
        m.put("hardwareConcurrency", "8");
        m.put("deviceMemory", "8");
        m.put("touchSupport", "5");
        m.put("deviceLabel", label);
        if (sid != null) m.put("sessionId", sid);
        if (aid != null) m.put("attemptId", aid);
        return m;
    }

    private static String sha256(String s) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    }

    private void insertLiveSession(String sid, Double lat, Double lon, Double radius, String qr, String code) throws Exception {
        ZonedDateTime now = ZonedDateTime.now(IST);
        String date = now.toLocalDate().format(DATE_FMT);
        String start = now.toLocalTime().minusMinutes(5).format(TIME_FMT);
        String end = now.toLocalTime().plusMinutes(40).format(TIME_FMT);
        if (now.toLocalTime().isAfter(LocalTime.of(23, 0)) || now.toLocalTime().isBefore(LocalTime.of(0, 10))) {
            start = "00:00"; end = "23:59";
        }
        Timestamp ts = Timestamp.from(Instant.now().minusSeconds(600));
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (created_at, updated_at, session_id, subject_id, subject_code, subject_name, faculty_user_id, session_date, start_time, end_time, status, latitude, longitude, location_accuracy_meters, location_source, allowed_radius_meters, qr_token_hash, plaintext_qr_token, attendance_code, qr_issued_at, qr_expires_at) " +
                        "VALUES (?, ?, ?, 'SUB-1', 'CS101', 'Algorithms', 2, ?, ?, ?, 'LIVE', ?, ?, 10.0, 'BROWSER_GPS', ?, ?, ?, ?, ?, ?)",
                ts, ts, sid, date, start, end, lat, lon, radius, sha256(qr), qr, code, Timestamp.from(Instant.now()), Timestamp.from(Instant.now().plusSeconds(120)));
    }

    @Test
    void deviceEnrollCollisionSilentOverwriteGuardResetAndReEnroll() throws Exception {
        String alice = login("alice@college.edu");
        String bob = login("bob@college.edu");
        String fac = login("fac@college.edu");
        String admin = login("admin@college.edu");

        // Canonical dev_v1_ hash format sanity check
        String expectedHash = DeviceService.computeDeviceFingerprintHash(
                new DeviceSignalRequest("Mozilla/5.0 Alice", "Android", "en-IN", "412x915x24", "Asia/Kolkata", "8", "8", "5", "Pixel", null, null));
        assertTrue(expectedHash.startsWith("dev_v1_"));
        assertEquals(71, expectedHash.length());

        // Malformed empty payload rejected
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());

        // Unregistered verify returns NOT_ENROLLED
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("NOT_ENROLLED"))
                .andExpect(jsonPath("$.verified").value(false));

        // Successful enrollment -> never leaks hash or raw UA
        String enrollResp = mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.enrolled").value(true))
                .andReturn().getResponse().getContentAsString();
        assertFalse(enrollResp.contains(expectedHash));
        assertFalse(enrollResp.contains("Mozilla/5.0 Alice"));

        // Idempotent re-enrollment with same device succeeds
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", null, null))))
                .andExpect(status().isOk());

        // Silent overwrite with different device blocked (409)
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Other", "iPhone", "390x844x24", "iPhone", null, null))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_CHANGE_REQUIRES_RESET"));

        // Cross-account collision blocked (Bob tries Alice's device)
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + bob)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", null, null))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEVICE_ALREADY_BOUND"));

        // Matching & mismatching verification
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEVICE_VALID"))
                .andExpect(jsonPath("$.verified").value(true));
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Other", "iPhone", "390x844x24", "iPhone", null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DEVICE_MISMATCH"))
                .andExpect(jsonPath("$.deviceChanged").value(true))
                .andExpect(jsonPath("$.verified").value(false));

        // Unauthorized resets blocked (Student & Faculty -> 403)
        mvc.perform(post("/api/admin/students/1/device/reset").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Lost phone\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/students/1/device/reset").header("Authorization", "Bearer " + fac)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Lost phone\"}"))
                .andExpect(status().isForbidden());

        // Admin reset requires reason
        mvc.perform(post("/api/admin/students/1/device/reset").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"no\"}"))
                .andExpect(status().isBadRequest());

        // Authorized Admin reset invalidates binding, keeps history, logs audit
        mvc.perform(post("/api/admin/students/1/device/reset").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Student replaced lost phone\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deviceEnrollmentStatus").value("RESET_REQUIRED"));

        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("RESET_REQUIRED"))
                .andExpect(jsonPath("$.verified").value(false));

        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_faculty_db.admin_activities WHERE action_type='DEVICE_RESET'", Integer.class));
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_device_db.device_verification_attempts WHERE status='RESET_REQUIRED'", Integer.class) >= 1);

        // Fresh re-enrollment with new device succeeds after reset!
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 New", "iPhone", "390x844x24", "iPhone 15", null, null))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        // Concurrent enrollment race safety on Bob
        ExecutorService pool = Executors.newFixedThreadPool(4);
        CountDownLatch latch = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger();
        Future<?>[] futs = new Future[4];
        String bobJson = mapper.writeValueAsString(devicePayload("Mozilla/5.0 Bob", "Windows", "1920x1080x24", "Laptop", null, null));
        for (int i = 0; i < 4; i++) {
            futs[i] = pool.submit(() -> {
                try {
                    latch.await();
                    int code = mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + bob)
                                    .contentType(MediaType.APPLICATION_JSON).content(bobJson))
                            .andReturn().getResponse().getStatus();
                    if (code == 200 || code == 409) ok.incrementAndGet();
                } catch (Exception ignored) {}
            });
        }
        latch.countDown();
        for (Future<?> f : futs) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(4, ok.get());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_device_db.device_enrollments WHERE student_email='bob@college.edu'", Integer.class));
    }

    @Test
    void gpsHaversineValidationPrivacyMinimizationAndR4UncertainRetry() throws Exception {
        // Pure Haversine checks
        assertEquals(0.0, LocationService.calculateHaversineDistance(REF_LAT, REF_LON, REF_LAT, REF_LON), 0.001);
        double d111 = LocationService.calculateHaversineDistance(REF_LAT, REF_LON, REF_LAT + 0.001, REF_LON);
        assertTrue(d111 > 109.0 && d111 < 113.0, "Expected ~111m for 0.001 deg latitude, got " + d111);

        String alice = login("alice@college.edu");
        insertLiveSession("S-GPS", REF_LAT, REF_LON, 100.0, "QR_GPS_1", "123456");
        insertLiveSession("S-NOREF", null, null, 100.0, "QR_NOREF", "654321");
        long nowMs = System.currentTimeMillis();

        // 1. Inside radius -> LOCATION_VALID + raw coords NEVER returned or stored!
        String okBody = mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", REF_LAT + 0.0002, "longitude", REF_LON,
                                "accuracy", 15.0, "timestamp", nowMs, "allowedRadiusMeters", 99999))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOCATION_VALID"))
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.allowedRadiusMeters").value(100.0))
                .andReturn().getResponse().getContentAsString();
        assertFalse(okBody.contains("12.9718"));
        assertFalse(okBody.contains("77.5946"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_location_db.location_verification_attempts WHERE latitude IS NOT NULL OR longitude IS NOT NULL", Integer.class));

        // 2. Outside radius -> LOCATION_OUTSIDE_RADIUS, non-retryable
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", REF_LAT + 0.005, "longitude", REF_LON,
                                "accuracy", 10.0, "timestamp", nowMs))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOCATION_OUTSIDE_RADIUS"))
                .andExpect(jsonPath("$.verified").value(false))
                .andExpect(jsonPath("$.retryable").value(false));

        // 3. Poor GPS accuracy (>200m) -> retryable R4_LOCATION_UNCERTAIN_RETRYABLE
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", REF_LAT, "longitude", REF_LON,
                                "accuracy", 280.0, "timestamp", nowMs))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("LOCATION_UNCERTAIN"))
                .andExpect(jsonPath("$.retryable").value(true))
                .andExpect(jsonPath("$.errorCode").value("R4_LOCATION_UNCERTAIN_RETRYABLE"));

        // 4. Invalid coords, missing accuracy, stale & future timestamps, missing ref coords
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", 95.0, "longitude", REF_LON, "accuracy", 10.0, "timestamp", nowMs))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOCATION_INVALID"));

        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", REF_LAT, "longitude", REF_LON, "timestamp", nowMs))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.errorCode").value("MISSING_ACCURACY"));

        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 10.0, "timestamp", nowMs - 400_000L))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOCATION_STALE"))
                .andExpect(jsonPath("$.errorCode").value("STALE_LOCATION"));

        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 10.0, "timestamp", nowMs + 120_000L))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOCATION_STALE"))
                .andExpect(jsonPath("$.errorCode").value("FUTURE_TIMESTAMP"));

        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-NOREF", "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 10.0, "timestamp", nowMs))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SESSION_LOCATION_UNAVAILABLE"));

        // 5. Fallback to configured geoFencingRadiusMeters when session radius is NULL
        jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET allowed_radius_meters = NULL WHERE session_id='S-GPS'");
        jdbc.update("UPDATE prod_attendance_faculty_db.system_settings SET setting_value = '45' WHERE setting_key='geoFencingRadiusMeters'");
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-GPS", "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 10.0, "timestamp", nowMs))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.allowedRadiusMeters").value(45.0));

        // 6. Expired & cancelled session blocked
        jdbc.update("UPDATE prod_attendance_db.attendance_sessions SET status='CANCELLED' WHERE session_id='S-NOREF'");
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-NOREF", "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 10.0, "timestamp", nowMs))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SESSION_CANCELLED"));
    }

    @Test
    void pipelineIntegrationPersistsDeviceAndLocationButStillFailsClosedWithoutFaceAndFraud() throws Exception {
        String alice = login("alice@college.edu");
        insertLiveSession("S-INT", REF_LAT, REF_LON, 100.0, "QR_INT_99", "005577");

        // Enroll Alice's device
        mvc.perform(post("/api/student/device/enroll").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", null, null))))
                .andExpect(status().isOk());

        // Manual code with leading zero creates PENDING attempt
        MvcResult codeRes = mvc.perform(post("/api/student/attendance/verify-code").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"S-INT\",\"attendanceCode\":\"005577\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus").value("QR_VALID"))
                .andReturn();
        String attemptId = mapper.readTree(codeRes.getResponse().getContentAsString()).get("attemptId").asText();

        // Cross-session attempt binding rejected
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-INT", "attemptId", "WRONG-ATTEMPT",
                                "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 10.0, "timestamp", System.currentTimeMillis()))))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("ATTEMPT_NOT_FOUND"));

        // Real device verify bound to attempt
        mvc.perform(post("/api/student/device/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(devicePayload("Mozilla/5.0 Alice", "Android", "412x915x24", "Pixel", "S-INT", attemptId))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.verified").value(true));

        // Low-accuracy GPS retry -> first UNCERTAIN, second VALID!
        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-INT", "attemptId", attemptId,
                                "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 250.0, "timestamp", System.currentTimeMillis()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOCATION_UNCERTAIN"));

        mvc.perform(post("/api/student/location/verify").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of(
                                "sessionId", "S-INT", "attemptId", attemptId,
                                "latitude", REF_LAT, "longitude", REF_LON, "accuracy", 12.0, "timestamp", System.currentTimeMillis()))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("LOCATION_VALID"));

        // Evaluate STILL fails closed (503) because Face & Fraud providers are pending Phase 5G.2!
        mvc.perform(post("/api/student/attendance/evaluate").header("Authorization", "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(mapper.writeValueAsString(Map.of("sessionId", "S-INT", "attemptId", attemptId))))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VERIFICATION_UNAVAILABLE"));

        // Verify attempt persisted real device & location statuses, zero PRESENT records!
        Map<String, Object> att = jdbc.queryForMap("SELECT qr_status, face_status, location_status, device_status, overall_status FROM prod_attendance_db.attendance_verification_attempts WHERE attempt_id=?", attemptId);
        assertEquals("QR_VALID", att.get("qr_status"));
        assertEquals("SERVICE_UNAVAILABLE", att.get("face_status"));
        assertEquals("LOCATION_VALID", att.get("location_status"));
        assertEquals("DEVICE_VALID", att.get("device_status"));
        assertEquals("PENDING", att.get("overall_status"));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_db.attendance_records WHERE session_id='S-INT'", Integer.class));
    }
}
