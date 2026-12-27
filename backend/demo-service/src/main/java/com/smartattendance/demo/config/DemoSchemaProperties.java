package com.smartattendance.demo.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Enforces strict schema isolation for the cloud demonstration backend.
 * In cloud runtime, prefix MUST equal "demo_" — empty, missing, or unexpected
 * prefixes fail startup immediately. Only the 8 allowlisted base schemas may
 * ever be resolved; original unprefixed schemas are never permitted.
 */
@Component
public class DemoSchemaProperties {

    public static final String REQUIRED_DEMO_PREFIX = "demo_";

    private static final Set<String> ALLOWED_BASE_SCHEMAS = Set.of(
            "attendance_auth_db",
            "attendance_faculty_db",
            "attendance_student_db",
            "attendance_db",
            "attendance_device_db",
            "attendance_location_db",
            "attendance_fraud_db",
            "attendance_ml_db"
    );

    private final String prefix;

    public DemoSchemaProperties(
            @Value("${demo.schema.prefix:}") String configuredPrefix,
            @Value("${demo.schema.allow-test-prefix:false}") boolean allowTestPrefix
    ) {
        String trimmed = configuredPrefix == null ? "" : configuredPrefix.trim();
        if (!allowTestPrefix) {
            if (!REQUIRED_DEMO_PREFIX.equals(trimmed)) {
                throw new IllegalStateException(
                        "Unsafe DB_SCHEMA_PREFIX configuration. Cloud demo service requires DB_SCHEMA_PREFIX=demo_ " +
                        "and refuses empty, missing, or unexpected prefixes."
                );
            }
        } else {
            if (trimmed.isEmpty() || !trimmed.matches("^[a-zA-Z][a-zA-Z0-9_]*_$")) {
                throw new IllegalStateException(
                        "Invalid test schema prefix. Must be non-empty alphanumeric ending with '_'."
                );
            }
        }
        this.prefix = trimmed;
    }

    public String getPrefix() {
        return prefix;
    }

    public String resolve(String baseSchema) {
        if (baseSchema == null || !ALLOWED_BASE_SCHEMAS.contains(baseSchema)) {
            throw new IllegalArgumentException("Schema is not in the demo allowlist.");
        }
        return prefix + baseSchema;
    }
}
