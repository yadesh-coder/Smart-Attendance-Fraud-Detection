package com.smartattendance.cloud.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Configures a single shared HikariCP DataSource targeting prod_attendance_*
 * schemas over mandatory TLS VERIFY_IDENTITY (TiDB Cloud Starter compatible).
 * Supports atomic cross-schema Spring JDBC transactions.
 */
@Configuration
@EnableTransactionManagement
public class CloudDataSourceConfig {

    @Bean
    @ConditionalOnProperty(name = "cloud.db.enabled", havingValue = "true", matchIfMissing = true)
    public DataSource dataSource(
            CloudSchemaProperties schemaProps,
            @Value("${cloud.db.host:}") String host,
            @Value("${cloud.db.port:4000}") int port,
            @Value("${cloud.db.username:}") String username,
            @Value("${cloud.db.password:}") String password,
            @Value("${cloud.db.ssl-mode:VERIFY_IDENTITY}") String sslMode,
            @Value("${cloud.db.ssl-ca:}") String sslCa,
            @Value("${cloud.db.pool.max-size:3}") int maxPoolSize,
            @Value("${cloud.db.pool.min-idle:0}") int minIdle,
            @Value("${cloud.db.pool.idle-timeout-ms:60000}") long idleTimeoutMs,
            @Value("${cloud.db.pool.max-lifetime-ms:300000}") long maxLifetimeMs,
            @Value("${cloud.db.pool.connection-timeout-ms:10000}") long connectionTimeoutMs
    ) {
        if (host.isBlank() || username.isBlank() || password.isBlank()) {
            throw new IllegalStateException(
                    "Missing required database environment variables (DB_HOST, DB_USERNAME, DB_PASSWORD)."
            );
        }
        String trimmedUser = username.trim();
        if (trimmedUser.endsWith("demo_ro_user") || trimmedUser.endsWith(".root") || "root".equalsIgnoreCase(trimmedUser)) {
            throw new IllegalStateException(
                    "Unsafe DB_USERNAME configuration. cloud-api refuses demo_ro_user and privileged root accounts."
            );
        }
        if (schemaProps.isIntegrationMode() && (trimmedUser.endsWith("app_rw_user") || "app_rw_user".equalsIgnoreCase(trimmedUser))) {
            throw new IllegalStateException(
                    "Unsafe DB_USERNAME for integration mode. Integration mode refuses the production app_rw_user account."
            );
        }
        String trimmedHost = host.trim();
        boolean isLoopbackHost = "127.0.0.1".equals(trimmedHost) || "localhost".equalsIgnoreCase(trimmedHost);
        String normalizedSsl = sslMode == null ? "" : sslMode.trim().toUpperCase();
        boolean allowLocalNoSsl = schemaProps.isIntegrationMode() && isLoopbackHost && "DISABLED".equals(normalizedSsl);
        if (!"VERIFY_IDENTITY".equals(normalizedSsl) && !allowLocalNoSsl) {
            throw new IllegalStateException(
                    "Unsafe DB_SSL_MODE configuration. cloud-api requires DB_SSL_MODE=VERIFY_IDENTITY."
            );
        }

        String defaultDb = schemaProps.resolve("attendance_auth_db");
        StringBuilder jdbcUrl = new StringBuilder();
        jdbcUrl.append("jdbc:mysql://").append(trimmedHost).append(":").append(port)
               .append("/").append(defaultDb)
               .append("?createDatabaseIfNotExist=false")
               .append("&allowPublicKeyRetrieval=").append(allowLocalNoSsl ? "true" : "false")
               .append("&sslMode=").append(allowLocalNoSsl ? "DISABLED" : "VERIFY_IDENTITY")
               .append(allowLocalNoSsl ? "" : "&enabledTLSProtocols=TLSv1.2,TLSv1.3")
               .append("&serverTimezone=UTC")
               .append("&useUnicode=true&characterEncoding=UTF-8")
               .append("&connectTimeout=").append(connectionTimeoutMs)
               .append("&socketTimeout=8000");

        if (sslCa != null && !sslCa.isBlank() && (sslCa.endsWith(".jks") || sslCa.endsWith(".p12"))) {
            jdbcUrl.append("&trustCertificateKeyStoreUrl=file:")
                   .append(URLEncoder.encode(sslCa.trim(), StandardCharsets.UTF_8));
        }

        HikariConfig cfg = new HikariConfig();
        cfg.setPoolName("cloud-rw-pool");
        cfg.setJdbcUrl(jdbcUrl.toString());
        cfg.setUsername(trimmedUser);
        cfg.setPassword(password);
        cfg.setDriverClassName("com.mysql.cj.jdbc.Driver");
        // TiDB Serverless rejects SET TRANSACTION READ ONLY unless noop functions are enabled.
        cfg.setReadOnly(false);
        cfg.setMaximumPoolSize(Math.max(1, Math.min(maxPoolSize, 3)));
        cfg.setMinimumIdle(Math.max(0, Math.min(minIdle, 1)));
        cfg.setIdleTimeout(idleTimeoutMs);
        cfg.setMaxLifetime(maxLifetimeMs);
        cfg.setConnectionTimeout(connectionTimeoutMs);
        cfg.setInitializationFailTimeout(-1);
        return new HikariDataSource(cfg);
    }

    @Bean
    public JdbcTemplate jdbcTemplate(
            DataSource dataSource,
            @Value("${cloud.db.query-timeout-seconds:8}") int queryTimeoutSeconds
    ) {
        JdbcTemplate tpl = new JdbcTemplate(dataSource);
        tpl.setQueryTimeout(Math.max(1, queryTimeoutSeconds));
        return tpl;
    }

    @Bean
    public NamedParameterJdbcTemplate namedParameterJdbcTemplate(JdbcTemplate jdbcTemplate) {
        return new NamedParameterJdbcTemplate(jdbcTemplate);
    }

    @Bean
    public PlatformTransactionManager transactionManager(DataSource dataSource) {
        return new DataSourceTransactionManager(dataSource);
    }
}
