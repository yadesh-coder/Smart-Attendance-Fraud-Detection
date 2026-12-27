package com.smartattendance.demo;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import javax.sql.DataSource;
import java.lang.reflect.Proxy;
import java.sql.SQLException;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "demo.db.enabled=false",
        "demo.schema.prefix=demo_",
        "demo.schema.allow-test-prefix=false",
        "demo.jwt.secret=db-down-test-demo-jwt-secret-key-at-least-32-bytes-ok",
        "demo.cors.allowed-origins=https://smart-attendance-fraud-detection.pages.dev"
})
class DemoDatabaseUnavailableTest {

    @TestConfiguration
    static class FailingDsConfig {
        @Bean
        @Primary
        DataSource failingDataSource() {
            return (DataSource) Proxy.newProxyInstance(
                    DataSource.class.getClassLoader(),
                    new Class<?>[]{DataSource.class},
                    (proxy, method, args) -> {
                        if ("getConnection".equals(method.getName())) {
                            throw new SQLException("Simulated database outage");
                        }
                        if ("unwrap".equals(method.getName())) return null;
                        if ("isWrapperFor".equals(method.getName())) return false;
                        return null;
                    }
            );
        }
    }

    @Autowired MockMvc mvc;

    @Test
    void readinessReports503WhenDatabaseIsUnreachable() throws Exception {
        mvc.perform(get("/api/ready"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("NOT_READY"))
                .andExpect(jsonPath("$.database").value("DOWN"));
    }

    @Test
    void publicDepartmentsReturns503InsteadOf500WhenDatabaseIsDown() throws Exception {
        mvc.perform(get("/api/departments"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("DATABASE_UNAVAILABLE"));
    }
}
