package com.smartattendance.student;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EnrollmentSecurityTests {

    @Autowired
    private MockMvc mockMvc;

    @Value("${jwt.secret}")
    private String jwtSecret;

    private String studentJwt() {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject("yadesh@college.edu")
                .claim("role", "STUDENT")
                .claim("userId", 35L)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();
    }

    @Test
    void directClientAccessToEnrollmentStorageIsForbidden() throws Exception {
        String tok = "Bearer " + studentJwt();
        mockMvc.perform(post("/api/student/enrollment/face")
                        .header("Authorization", tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"templateReference\":\"forged\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/student/enrollment/face/stored-template")
                        .header("Authorization", tok))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/student/enrollment/device")
                        .header("Authorization", tok)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceFingerprintHash\":\"forged\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void internalEnrollmentTemplateRejectsMissingOrInvalidSecret() throws Exception {
        mockMvc.perform(get("/api/student/internal/enrollment/face/stored-template")
                        .param("email", "yadesh@college.edu"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/student/internal/enrollment/face/stored-template")
                        .header("X-Service-Auth", "bad-secret")
                        .param("email", "yadesh@college.edu"))
                .andExpect(status().isForbidden());
    }
}
