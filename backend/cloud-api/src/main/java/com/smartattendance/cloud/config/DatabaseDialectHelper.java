package com.smartattendance.cloud.config;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.util.Locale;

/**
 * Provides dialect-safe SQL helpers so cross-schema joins work seamlessly on
 * both TiDB/MySQL (utf8mb4_unicode_ci vs utf8mb4_0900_ai_ci) and H2 unit tests.
 */
@Component
public class DatabaseDialectHelper {

    private final JdbcTemplate jdbc;
    private volatile Boolean isH2;

    public DatabaseDialectHelper(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isH2Database() {
        Boolean cached = isH2;
        if (cached == null) {
            boolean detected = Boolean.TRUE.equals(jdbc.execute((Connection c) -> {
                String name = c.getMetaData().getDatabaseProductName();
                return name != null && name.toLowerCase(Locale.ROOT).contains("h2");
            }));
            isH2 = detected;
            cached = detected;
        }
        return cached;
    }

    public String crossSchemaCollate() {
        return isH2Database() ? "" : " COLLATE utf8mb4_0900_ai_ci";
    }
}
