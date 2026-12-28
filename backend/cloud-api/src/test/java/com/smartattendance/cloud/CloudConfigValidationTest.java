package com.smartattendance.cloud;

import com.smartattendance.cloud.config.CloudDataSourceConfig;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import com.smartattendance.cloud.security.JwtTokenService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudConfigValidationTest {

    private static final String VALID_SECRET = "prod-test-secret-key-at-least-32-bytes-long-ok!!";

    @Test
    void schemaPrefixAllowsOnlyProdWhenNotInTestMode() {
        CloudSchemaProperties ok = new CloudSchemaProperties("prod_", false);
        assertEquals("prod_attendance_auth_db", ok.resolve("attendance_auth_db"));
        assertThrows(IllegalArgumentException.class, () -> ok.resolve("unknown_db"));

        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("", false));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("demo_", false));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("prod", false));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("p5c_tmp_", false));
    }

    @Test
    void dataSourceRejectsMissingUnsafeOrDemoCredentials() {
        CloudDataSourceConfig cfg = new CloudDataSourceConfig();
        CloudSchemaProperties schemas = new CloudSchemaProperties("prod_", false);

        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(schemas, "", 4000, "x.app_rw_user", "pw", "VERIFY_IDENTITY", "", 3, 0, 60000, 300000, 10000));
        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(schemas, "db.example.com", 4000, "x.demo_ro_user", "pw", "VERIFY_IDENTITY", "", 3, 0, 60000, 300000, 10000));
        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(schemas, "db.example.com", 4000, "x.root", "pw", "VERIFY_IDENTITY", "", 3, 0, 60000, 300000, 10000));
        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(schemas, "db.example.com", 4000, "x.app_rw_user", "pw", "DISABLED", "", 3, 0, 60000, 300000, 10000));
    }

    @Test
    void jwtConfigRejectsShortSecretAndDemoIssuerOrAudience() {
        assertThrows(IllegalStateException.class, () ->
                new JwtTokenService("short", 3600000, "smart-attendance-prod", "smart-attendance-cloud-api"));
        assertThrows(IllegalStateException.class, () ->
                new JwtTokenService(VALID_SECRET, 3600000, "smart-attendance-demo", "smart-attendance-cloud-api"));
        assertThrows(IllegalStateException.class, () ->
                new JwtTokenService(VALID_SECRET, 3600000, "smart-attendance-prod", "smart-attendance-cloud-demo"));
    }
}
