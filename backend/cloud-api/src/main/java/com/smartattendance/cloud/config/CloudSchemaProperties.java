package com.smartattendance.cloud.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Enforces strict production schema isolation.
 * In cloud runtime (allowTestPrefix=false, integrationMode=false), DB_SCHEMA_PREFIX MUST equal "prod_".
 * In explicit Phase 5I integration mode (integrationMode=true), DB_SCHEMA_PREFIX MUST equal "p5i_".
 * Empty, missing, "demo_", original "attendance_*", or arbitrary prefixes fail startup immediately.
 * Only the 8 allowlisted base schemas may ever be resolved.
 */
@Component
public class CloudSchemaProperties {

    public static final String REQUIRED_PROD_PREFIX = "prod_";
    public static final String REQUIRED_INTEGRATION_PREFIX = "p5i_";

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
    private final boolean integrationMode;

    public CloudSchemaProperties(String configuredPrefix, boolean allowTestPrefix) {
        this(configuredPrefix, allowTestPrefix, false);
    }

    @Autowired
    public CloudSchemaProperties(
            @Value("${cloud.schema.prefix:}") String configuredPrefix,
            @Value("${cloud.schema.allow-test-prefix:false}") boolean allowTestPrefix,
            @Value("${cloud.schema.integration-mode:false}") boolean integrationMode
    ) {
        String trimmed = configuredPrefix == null ? "" : configuredPrefix.trim();
        if (integrationMode) {
            if (!REQUIRED_INTEGRATION_PREFIX.equals(trimmed)) {
                throw new IllegalStateException(
                        "Unsafe DB_SCHEMA_PREFIX for integration mode. Integration mode permits ONLY DB_SCHEMA_PREFIX=p5i_ " +
                        "and rejects original, demo_, prod_, empty, or arbitrary prefixes."
                );
            }
        } else if (!allowTestPrefix) {
            if (!REQUIRED_PROD_PREFIX.equals(trimmed)) {
                throw new IllegalStateException(
                        "Unsafe DB_SCHEMA_PREFIX configuration. Production cloud-api requires DB_SCHEMA_PREFIX=prod_ " +
                        "and refuses empty, missing, demo_, or unexpected prefixes."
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
        this.integrationMode = integrationMode;
    }

    public boolean isIntegrationMode() {
        return integrationMode;
    }

    public String getPrefix() {
        return prefix;
    }

    public Set<String> getAllowedBaseSchemas() {
        return ALLOWED_BASE_SCHEMAS;
    }

    public String resolve(String baseSchema) {
        if (baseSchema == null || !ALLOWED_BASE_SCHEMAS.contains(baseSchema)) {
            throw new IllegalArgumentException("Requested schema is not in the production allowlist.");
        }
        return prefix + baseSchema;
    }
}
