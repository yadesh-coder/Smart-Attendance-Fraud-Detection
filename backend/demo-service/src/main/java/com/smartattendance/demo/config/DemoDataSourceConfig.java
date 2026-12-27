package com.smartattendance.demo.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Configures a minimal, read-only, serverless-sleep-friendly HikariCP pool
 * (maxPoolSize=2, minimumIdle=0, no keep-alive queries) with mandatory TLS
 * VERIFY_IDENTITY against TiDB Cloud Starter.
 */
@Configuration
public class DemoDataSourceConfig {

    @Bean
    @ConditionalOnProperty(name = "demo.db.enabled", havingValue = "true", matchIfMissing = true)
    public DataSource dataSource(
            DemoSchemaProperties schemaProps,
            @Value("${demo.db.host:}") String host,
            @Value("${demo.db.port:4000}") int port,
            @Value("${demo.db.username:}") String username,
            @Value("${demo.db.password:}") String password,
            @Value("${demo.db.ssl-mode:VERIFY_IDENTITY}") String sslMode,
            @Value("${demo.db.ssl-ca:}") String sslCa,
            @Value("${demo.db.pool.max-size:2}") int maxPoolSize,
            @Value("${demo.db.pool.min-idle:0}") int minIdle,
            @Value("${demo.db.pool.idle-timeout-ms:60000}") long idleTimeoutMs,
            @Value("${demo.db.pool.max-lifetime-ms:300000}") long maxLifetimeMs,
            @Value("${demo.db.pool.connection-timeout-ms:10000}") long connectionTimeoutMs
    ) {
        if (host.isBlank() || username.isBlank() || password.isBlank()) {
            throw new IllegalStateException(
                    "Missing required database environment variables (DB_HOST, DB_USERNAME, DB_PASSWORD)."
            );
        }
        String normalizedSsl = sslMode == null ? "" : sslMode.trim().toUpperCase();
        if (!"VERIFY_IDENTITY".equals(normalizedSsl)) {
            throw new IllegalStateException(
                    "Unsafe DB_SSL_MODE configuration. Cloud demo service requires DB_SSL_MODE=VERIFY_IDENTITY."
            );
        }

        String defaultDb = schemaProps.resolve("attendance_auth_db");
        StringBuilder jdbcUrl = new StringBuilder();
        jdbcUrl.append("jdbc:mysql://").append(host.trim()).append(":").append(port)
               .append("/").append(defaultDb)
               .append("?createDatabaseIfNotExist=false")
               .append("&allowPublicKeyRetrieval=false")
               .append("&sslMode=VERIFY_IDENTITY")
               .append("&enabledTLSProtocols=TLSv1.2,TLSv1.3")
               .append("&serverTimezone=UTC")
               .append("&connectTimeout=").append(connectionTimeoutMs)
               .append("&socketTimeout=8000");
        // Uses the JVM standard CA truststore (ISRG Root X1 is trusted natively in Temurin 17/21),
        // matching all existing services' application-tidb.properties.
        if (sslCa != null && !sslCa.isBlank() && (sslCa.endsWith(".jks") || sslCa.endsWith(".p12"))) {
            jdbcUrl.append("&trustCertificateKeyStoreUrl=file:").append(URLEncoder.encode(sslCa.trim(), StandardCharsets.UTF_8));
        }

        HikariConfig cfg = new HikariConfig();
        cfg.setPoolName("demo-ro-pool");
        cfg.setJdbcUrl(jdbcUrl.toString());
        cfg.setUsername(username.trim());
        cfg.setPassword(password);
        cfg.setDriverClassName("com.mysql.cj.jdbc.Driver");
        // Do NOT call cfg.setReadOnly(true): TiDB Serverless rejects SET TRANSACTION READ ONLY
        // unless tidb_enable_noop_functions is enabled. Read-only enforcement is guaranteed by
        // the dedicated SELECT-only DB user grants and DisabledFeatureController.
        cfg.setReadOnly(false);
        cfg.setMaximumPoolSize(Math.max(1, Math.min(maxPoolSize, 2)));
        cfg.setMinimumIdle(Math.max(0, Math.min(minIdle, 1)));
        cfg.setIdleTimeout(idleTimeoutMs);
        cfg.setMaxLifetime(maxLifetimeMs);
        cfg.setConnectionTimeout(connectionTimeoutMs);
        // Zero startup blocking if DB is temporarily unreachable on cold start
        cfg.setInitializationFailTimeout(-1);
        return new HikariDataSource(cfg);
    }

    @Bean
    public JdbcTemplate jdbcTemplate(
            DataSource dataSource,
            @Value("${demo.db.query-timeout-seconds:8}") int queryTimeoutSeconds
    ) {
        JdbcTemplate tpl = new JdbcTemplate(dataSource);
        tpl.setQueryTimeout(Math.max(1, queryTimeoutSeconds));
        return tpl;
    }
}
