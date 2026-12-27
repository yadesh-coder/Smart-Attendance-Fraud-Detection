package com.smartattendance.fraud;

import com.smartattendance.fraud.config.JwtTokenProvider;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FraudInternalAuthSecurityTests {

    @Autowired
    private MockMvc mockMvc;

    @Value("${jwt.secret}")
    private String jwtSecret;

    private String makeStudentJwt() {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject("student@college.edu")
                .claim("role", "STUDENT")
                .claim("userId", 99L)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();
    }

    @Test
    void evaluateRejectsStudentWithoutInternalHeader() throws Exception {
        String body = "{\"attemptId\":\"ATT_X\",\"sessionId\":\"SESS_X\",\"studentUserId\":99,\"qrStatus\":\"QR_VALID\",\"faceStatus\":\"FACE_MATCH\",\"deviceStatus\":\"DEVICE_RECOGNIZED\",\"locationStatus\":\"LOCATION_VALID\"}";
        mockMvc.perform(post("/api/fraud/evaluate")
                        .header("Authorization", "Bearer " + makeStudentJwt())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void evaluateRejectsInvalidInternalSecret() throws Exception {
        String body = "{\"attemptId\":\"ATT_X\",\"sessionId\":\"SESS_X\",\"studentUserId\":99}";
        mockMvc.perform(post("/api/fraud/evaluate")
                        .header("X-Service-Auth", "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());
    }
}
