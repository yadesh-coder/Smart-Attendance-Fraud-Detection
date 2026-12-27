package com.smartattendance.demo;

import com.smartattendance.demo.config.DemoSchemaProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DemoSchemaIsolationTest {

    @Test
    void acceptsOnlyDemoPrefixInProductionMode() {
        DemoSchemaProperties props = new DemoSchemaProperties("demo_", false);
        assertEquals("demo_", props.getPrefix());
        assertEquals("demo_attendance_auth_db", props.resolve("attendance_auth_db"));
        assertEquals("demo_attendance_fraud_db", props.resolve("attendance_fraud_db"));
    }

    @Test
    void rejectsEmptyOrUnexpectedPrefixesInProductionMode() {
        assertThrows(IllegalStateException.class, () -> new DemoSchemaProperties("", false));
        assertThrows(IllegalStateException.class, () -> new DemoSchemaProperties("   ", false));
        assertThrows(IllegalStateException.class, () -> new DemoSchemaProperties(null, false));
        assertThrows(IllegalStateException.class, () -> new DemoSchemaProperties("prod_", false));
        assertThrows(IllegalStateException.class, () -> new DemoSchemaProperties("demo", false));
        assertThrows(IllegalStateException.class, () -> new DemoSchemaProperties("p3i_", false));
    }

    @Test
    void rejectsUnallowlistedSchemas() {
        DemoSchemaProperties props = new DemoSchemaProperties("demo_", false);
        assertThrows(IllegalArgumentException.class, () -> props.resolve("mysql"));
        assertThrows(IllegalArgumentException.class, () -> props.resolve("sys"));
        assertThrows(IllegalArgumentException.class, () -> props.resolve("attendance_auth_db; DROP TABLE users"));
    }
}
