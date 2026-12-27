package com.smartattendance.fraud;

import com.smartattendance.fraud.entity.FraudAssessmentEntity;
import com.smartattendance.fraud.repository.FraudAssessmentRepository;
import com.smartattendance.fraud.repository.TriggeredRuleRepository;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FacultySessionOwnershipTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private FraudAssessmentRepository assessmentRepository;

    @Autowired
    private TriggeredRuleRepository triggeredRuleRepository;

    @Value("${jwt.secret}")
    private String jwtSecret;

    private String makeJwt(long userId, String email, String role) {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject(email)
                .claim("userId", String.valueOf(userId))
                .claim("role", role)
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(key)
                .compact();
    }

    @BeforeEach
    void setUp() {
        triggeredRuleRepository.deleteAll();
        assessmentRepository.deleteAll();

        jdbcTemplate.execute("CREATE SCHEMA IF NOT EXISTS attendance_db");
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS attendance_db.attendance_sessions (" +
                "id BIGINT AUTO_INCREMENT PRIMARY KEY, session_id VARCHAR(64) NOT NULL, faculty_user_id BIGINT NOT NULL)");
        jdbcTemplate.execute("DELETE FROM attendance_db.attendance_sessions");
        jdbcTemplate.update("INSERT INTO attendance_db.attendance_sessions (session_id, faculty_user_id) VALUES (?, ?)",
                "SESS_OWN_1", 20L);

        FraudAssessmentEntity withMl = new FraudAssessmentEntity("FA_ML_1", "ATT_ML_1", "SESS_OWN_1", 35L,
                "QR_VALID", "FACE_MATCH", "DEVICE_RECOGNIZED", "LOCATION_VALID", "LOW", "SAFE");
        withMl.setMlAnomalyScore(0.12);
        withMl.setMlAnomalyLabel("NORMAL");
        assessmentRepository.saveAndFlush(withMl);

        FraudAssessmentEntity legacyNoMl = new FraudAssessmentEntity("FA_LEG_1", "ATT_LEG_1", "SESS_OWN_1", 36L,
                "QR_VALID", "FACE_MATCH", "DEVICE_RECOGNIZED", "LOCATION_VALID", "LOW", "SAFE");
        assessmentRepository.saveAndFlush(legacyNoMl);
    }

    @Test
    void ownerFacultyCanAccessSessionAndReceivesPersistedMlFields() throws Exception {
        mockMvc.perform(get("/api/fraud/assessments/session/SESS_OWN_1")
                        .header("Authorization", "Bearer " + makeJwt(20L, "owner@college.edu", "FACULTY")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].mlAnomalyScore", is(0.12)))
                .andExpect(jsonPath("$[0].mlAnomalyLabel", is("NORMAL")))
                .andExpect(jsonPath("$[1].mlAnomalyScore").value(nullValue()))
                .andExpect(jsonPath("$[1].mlAnomalyLabel").value(nullValue()));
    }

    @Test
    void nonOwningFacultyRejectedWith403() throws Exception {
        mockMvc.perform(get("/api/fraud/assessments/session/SESS_OWN_1")
                        .header("Authorization", "Bearer " + makeJwt(99L, "other@college.edu", "FACULTY")))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminRetainsAccessAndStudentRejected() throws Exception {
        mockMvc.perform(get("/api/fraud/assessments/session/SESS_OWN_1")
                        .header("Authorization", "Bearer " + makeJwt(1L, "admin@college.edu", "ADMIN")))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/fraud/assessments/session/SESS_OWN_1")
                        .header("Authorization", "Bearer " + makeJwt(35L, "student@college.edu", "STUDENT")))
                .andExpect(status().isForbidden());
    }
}
