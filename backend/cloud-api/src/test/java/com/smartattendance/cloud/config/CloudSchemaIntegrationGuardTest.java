package com.smartattendance.cloud.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CloudSchemaIntegrationGuardTest {

    @Test
    void integrationModeAcceptsOnlyExactP5iPrefix() {
        CloudSchemaProperties props = new CloudSchemaProperties("p5i_", false, true);
        assertTrue(props.isIntegrationMode());
        assertEquals("p5i_attendance_auth_db", props.resolve("attendance_auth_db"));
        assertEquals("p5i_attendance_ml_db", props.resolve("attendance_ml_db"));

        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("", false, true));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("prod_", false, true));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("demo_", false, true));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("attendance_", false, true));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("other_", false, true));
    }

    @Test
    void productionModeStillRequiresOnlyProdPrefix() {
        CloudSchemaProperties props = new CloudSchemaProperties("prod_", false, false);
        assertFalse(props.isIntegrationMode());
        assertEquals("prod_attendance_db", props.resolve("attendance_db"));

        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("p5i_", false, false));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("demo_", false, false));
        assertThrows(IllegalStateException.class, () -> new CloudSchemaProperties("", false, false));
    }

    @Test
    void integrationModeRejectsProdUserAndRootAndNonLoopbackDisabledSsl() {
        CloudDataSourceConfig cfg = new CloudDataSourceConfig();
        CloudSchemaProperties p5i = new CloudSchemaProperties("p5i_", false, true);

        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(p5i, "example.tidb.invalid", 4000, "cluster.app_rw_user", "pw", "VERIFY_IDENTITY", "", 3, 0, 60000, 300000, 5000));
        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(p5i, "example.tidb.invalid", 4000, "cluster.demo_ro_user", "pw", "VERIFY_IDENTITY", "", 3, 0, 60000, 300000, 5000));
        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(p5i, "example.tidb.invalid", 4000, "root", "pw", "VERIFY_IDENTITY", "", 3, 0, 60000, 300000, 5000));
        assertThrows(IllegalStateException.class, () ->
                cfg.dataSource(p5i, "example.tidb.invalid", 4000, "cluster.p5i_rw_user", "pw", "DISABLED", "", 3, 0, 60000, 300000, 5000));
    }
}
