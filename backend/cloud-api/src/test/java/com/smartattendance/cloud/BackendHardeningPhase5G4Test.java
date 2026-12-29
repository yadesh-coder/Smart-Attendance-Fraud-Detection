package com.smartattendance.cloud;

import com.smartattendance.cloud.face.BiometricCryptoService;
import com.smartattendance.cloud.fraud.FraudRepository;
import com.smartattendance.cloud.fraud.FraudRuleEngine.TriggeredRule;
import com.smartattendance.cloud.fraud.FraudService;
import com.smartattendance.cloud.student.VerificationProviders.FraudEvaluationInput;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Targeted Phase 5G.4 regression tests verifying:
 * 1. Zero DELETE SQL on triggered_rules (SELECT/INSERT/UPDATE only, compatible with app_rw_user).
 * 2. Re-evaluation after retry clears superseded rules with zero stale/duplicate monitoring rows.
 * 3. Mandatory biometric encryption (fail-closed when key missing, malformed, or wrong length).
 */
@SpringBootTest
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestPropertySource(properties = {
        "cloud.db.enabled=false",
        "cloud.schema.prefix=prod_",
        "cloud.jwt.secret=p5g4-hardening-secret-at-least-32-bytes-long-ok!",
        "cloud.jwt.issuer=smart-attendance-prod",
        "cloud.jwt.audience=smart-attendance-cloud-api",
        "cloud.ml.enabled=false"
})
class BackendHardeningPhase5G4Test {

    @TestConfiguration
    static class H2P5g4Config {
        @Bean
        @Primary
        DataSource dataSource() {
            DriverManagerDataSource ds = new DriverManagerDataSource();
            ds.setDriverClassName("org.h2.Driver");
            ds.setUrl("jdbc:h2:mem:p5g4test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1");
            ds.setUsername("sa");
            ds.setPassword("");
            return ds;
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired FraudRepository fraudRepo;
    @Autowired FraudService fraudService;

    @BeforeAll
    void initSchemas() {
        String[] schemas = {
                "prod_attendance_auth_db", "prod_attendance_faculty_db", "prod_attendance_student_db",
                "prod_attendance_db", "prod_attendance_device_db", "prod_attendance_location_db",
                "prod_attendance_fraud_db", "prod_attendance_ml_db"
        };
        for (String s : schemas) jdbc.execute("CREATE SCHEMA IF NOT EXISTS " + s);

        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_sessions (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100) UNIQUE, subject_id VARCHAR(100), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_db.attendance_records (id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(100), student_user_id BIGINT, attendance_status VARCHAR(20), marked_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_location_db.location_verification_attempts (id BIGINT AUTO_INCREMENT PRIMARY KEY, attendance_attempt_id VARCHAR(100), session_id VARCHAR(100), student_user_id BIGINT, accuracy DOUBLE, distance_meters DOUBLE, status VARCHAR(50))");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.fraud_assessments (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64) UNIQUE, attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, qr_status VARCHAR(32), face_status VARCHAR(32), device_status VARCHAR(32), location_status VARCHAR(32), risk_level VARCHAR(32), decision VARCHAR(32), ml_anomaly_score DOUBLE, ml_anomaly_label VARCHAR(32), created_at TIMESTAMP, updated_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_fraud_db.triggered_rules (id BIGINT AUTO_INCREMENT PRIMARY KEY, assessment_id VARCHAR(64), rule_code VARCHAR(64), rule_description VARCHAR(255), severity VARCHAR(32), created_at TIMESTAMP)");
        jdbc.execute("CREATE TABLE prod_attendance_ml_db.ml_attendance_features (id BIGINT AUTO_INCREMENT PRIMARY KEY, feature_id VARCHAR(64) UNIQUE, attempt_id VARCHAR(64), session_id VARCHAR(64), student_user_id BIGINT, subject_id VARCHAR(64), feature_version VARCHAR(16), timestamp TIMESTAMP, qr_valid INT, face_valid INT, device_valid INT, location_valid INT, location_distance_meters DOUBLE, location_accuracy_meters DOUBLE, device_known INT, device_change_indicator INT, attendance_hour INT, attendance_day_of_week INT, student_session_count INT DEFAULT 0, student_subject_attendance_count INT DEFAULT 0, student_recent_attendance_count INT DEFAULT 0, time_since_previous_attendance INT, time_since_previous_session INT, fraud_rule_count INT, deterministic_risk_level VARCHAR(32), deterministic_decision VARCHAR(32), anomaly_score DOUBLE, anomaly_label VARCHAR(32), UNIQUE(attempt_id, feature_version))");
        jdbc.update("INSERT INTO prod_attendance_db.attendance_sessions (session_id, subject_id, created_at) VALUES ('S-RETRY', 'SUB-1', CURRENT_TIMESTAMP)");
    }

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM prod_attendance_fraud_db.triggered_rules");
        jdbc.update("DELETE FROM prod_attendance_fraud_db.fraud_assessments");
        jdbc.update("DELETE FROM prod_attendance_ml_db.ml_attendance_features");
    }

    @Test
    void triggeredRulesReplacedWithoutDeleteAndSupersededProperlyOnRetry() {
        // Initial evaluation: 2 rules (R7_INCOMPLETE_PIPELINE + R4_LOCATION_UNCERTAIN_RETRYABLE) -> PENDING
        var first = fraudService.evaluate(new FraudEvaluationInput(
                "ATT-R1", "S-RETRY", 10L, "QR_VALID", "NOT_AVAILABLE", "LOCATION_UNCERTAIN", "DEVICE_VALID"
        ));
        assertEquals("PENDING", first.decision());
        String assId = jdbc.queryForObject("SELECT assessment_id FROM prod_attendance_fraud_db.fraud_assessments WHERE attempt_id='ATT-R1'", String.class);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.triggered_rules WHERE assessment_id=? AND rule_code <> 'SUPERSEDED'", Integer.class, assId));

        // Re-evaluation after retry succeeds (0 active rules) -> marks previous rows SUPERSEDED (ZERO DELETEs!)
        var second = fraudService.evaluate(new FraudEvaluationInput(
                "ATT-R1", "S-RETRY", 10L, "QR_VALID", "FACE_MATCH", "LOCATION_VALID", "DEVICE_VALID"
        ));
        assertEquals("SAFE", second.decision());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.triggered_rules WHERE assessment_id=? AND rule_code <> 'SUPERSEDED'", Integer.class, assId));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.triggered_rules WHERE assessment_id=? AND rule_code = 'SUPERSEDED'", Integer.class, assId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.fraud_assessments WHERE attempt_id='ATT-R1'", Integer.class));

        // Re-evaluation with 1 rule reuses row #1 cleanly instead of growing unboundedly
        fraudRepo.replaceTriggeredRules(assId, List.of(new TriggeredRule("R2_FACE_MISMATCH", "Mismatch", "CRITICAL")));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.triggered_rules WHERE assessment_id=?", Integer.class, assId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM prod_attendance_fraud_db.triggered_rules WHERE assessment_id=? AND rule_code <> 'SUPERSEDED'", Integer.class, assId));
        assertEquals("R2_FACE_MISMATCH", jdbc.queryForObject("SELECT rule_code FROM prod_attendance_fraud_db.triggered_rules WHERE assessment_id=? AND rule_code <> 'SUPERSEDED'", String.class, assId));
    }

    @Test
    void mandatoryBiometricEncryptionFailsClosedWhenKeyMissingMalformedOrWrongLength() {
        // Missing key when ML enabled & encryption required -> startup fails fast!
        assertThrows(IllegalStateException.class, () -> new BiometricCryptoService("", true, true));

        // Missing key when writing -> NEVER falls back to plaintext!
        BiometricCryptoService noKeyRequired = new BiometricCryptoService("", true, false);
        assertThrows(IllegalStateException.class, () -> noKeyRequired.protect("[0.1,0.2]", 1L));

        // Malformed Base64 & wrong key length rejected at startup
        assertThrows(IllegalStateException.class, () -> new BiometricCryptoService("!!!not-base64!!!", true, true));
        assertThrows(IllegalStateException.class, () -> new BiometricCryptoService(Base64.getEncoder().encodeToString(new byte[16]), true, true));

        // Restart persistence with identical externally configured key
        byte[] keyBytes = new byte[32];
        new SecureRandom().nextBytes(keyBytes);
        String keyB64 = Base64.getEncoder().encodeToString(keyBytes);
        BiometricCryptoService instance1 = new BiometricCryptoService(keyB64, true, true);
        BiometricCryptoService instance2 = new BiometricCryptoService(keyB64, true, true);
        String encrypted = instance1.protect("[0.25,0.75]", 42L);
        assertTrue(encrypted.startsWith("enc:v1:"));
        assertEquals("[0.25,0.75]", instance2.unprotect(encrypted, 42L));
    }
}
