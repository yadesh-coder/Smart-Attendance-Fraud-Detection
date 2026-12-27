package com.smartattendance.attendance;

import com.smartattendance.attendance.controller.InternalVerificationController;
import com.smartattendance.attendance.dto.AttendanceSessionResponse;
import com.smartattendance.attendance.dto.CreateSessionRequest;
import com.smartattendance.attendance.exception.AttendanceException;
import com.smartattendance.attendance.repository.AttendanceRecordRepository;
import com.smartattendance.attendance.repository.AttendanceSessionRepository;
import com.smartattendance.attendance.repository.AttendanceVerificationAttemptRepository;
import com.smartattendance.attendance.service.AttendanceService;
import com.smartattendance.attendance.service.FacultyServiceClient;
import com.smartattendance.attendance.service.FraudServiceClient;
import com.smartattendance.attendance.service.MlFeatureClient;
import com.smartattendance.attendance.service.StudentServiceClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AttendanceServiceApplicationTests {

    private static final String TEST_INTERNAL_SECRET = "test-internal-service-secret";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AttendanceSessionRepository sessionRepository;

    @Autowired
    private AttendanceVerificationAttemptRepository verificationAttemptRepository;

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @Autowired
    private AttendanceService attendanceService;

    @MockBean
    private FacultyServiceClient facultyServiceClient;

    @MockBean
    private StudentServiceClient studentServiceClient;

    @MockBean
    private FraudServiceClient fraudServiceClient;

    @MockBean
    private MlFeatureClient mlFeatureClient;

    private String adminToken;
    private String facultyToken;
    private String faculty2Token;
    private String studentToken;
    private String ineligibleStudentToken;
    private String liveDateIst;
    private String liveStartTimeIst;
    private String liveStartTime2Ist;
    private String liveEndTimeIst;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAll();
        verificationAttemptRepository.deleteAll();
        sessionRepository.deleteAll();

        adminToken = "Bearer " + generateTestToken("1", "admin@college.edu", "ADMIN");
        facultyToken = "Bearer " + generateTestToken("2", "faculty@college.edu", "FACULTY");
        faculty2Token = "Bearer " + generateTestToken("22", "faculty2@college.edu", "FACULTY");
        studentToken = "Bearer " + generateTestToken("3", "student@college.edu", "STUDENT");
        ineligibleStudentToken = "Bearer " + generateTestToken("99", "ineligible@college.edu", "STUDENT");

        ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        java.time.LocalTime t = nowIst.toLocalTime();
        ZonedDateTime startZ = t.isBefore(java.time.LocalTime.of(0, 10)) ? nowIst : nowIst.minusMinutes(5);
        ZonedDateTime startZ2 = startZ.plusMinutes(1);
        ZonedDateTime endZ = t.isAfter(java.time.LocalTime.of(23, 5))
                ? nowIst.withHour(23).withMinute(59)
                : nowIst.plusMinutes(50);
        liveDateIst = nowIst.toLocalDate().toString();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("HH:mm");
        liveStartTimeIst = startZ.format(fmt);
        liveStartTime2Ist = startZ2.format(fmt);
        liveEndTimeIst = endZ.format(fmt);

        Map<String, Object> activeFacultyMap = Map.of("status", "ACTIVE", "userId", 2L);
        Map<String, Object> subjectMap = Map.of(
                "subjectId", "SUB101",
                "subjectCode", "CS101",
                "subjectName", "Data Structures",
                "department", "CSE",
                "semester", "5",
                "section", "A",
                "status", "ACTIVE",
                "facultyUserId", 2L
        );

        Mockito.when(facultyServiceClient.getFacultyProfile(anyString())).thenReturn(activeFacultyMap);
        Mockito.when(facultyServiceClient.getSubjectDetails(anyString(), any())).thenReturn(subjectMap);
        Mockito.when(facultyServiceClient.checkStudentSubjectAssignment(anyString(), any(), any())).thenReturn(false);
        Mockito.when(studentServiceClient.getStudentProfile(Mockito.eq(studentToken)))
                .thenReturn(Map.of("userId", 3L, "department", "CSE", "semester", "5", "section", "A"));
        Mockito.when(studentServiceClient.getStudentProfile(Mockito.eq(ineligibleStudentToken)))
                .thenReturn(Map.of("userId", 99L, "department", "EEE", "semester", "1", "section", "B"));
        Mockito.when(fraudServiceClient.evaluateFraud(any(), any())).thenReturn(Map.of("decision", "PENDING", "riskLevel", "LOW"));
    }

    private CreateSessionRequest buildLiveRequest(String subjectId, String subjectName, String startTime, String endTime) {
        CreateSessionRequest req = new CreateSessionRequest(subjectId, subjectName, liveDateIst, startTime, endTime);
        req.setLatitude(12.9716);
        req.setLongitude(77.5946);
        req.setAllowedRadiusMeters(100.0);
        return req;
    }

    private String generateTestToken(String userId, String email, String role) {
        return io.jsonwebtoken.Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("role", role)
                .expiration(new java.util.Date(System.currentTimeMillis() + 3600000))
                .signWith(io.jsonwebtoken.security.Keys.hmacShaKeyFor("smart_attendance_fraud_detection_jwt_secret_key_32bytes_minimum".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .compact();
    }

    @Test
    void test1_FacultyCreatesSessionSuccessfully() throws Exception {
        String json = String.format("""
                {
                    "subjectId": "SUB101",
                    "subjectName": "Data Structures",
                    "sessionDate": "%s",
                    "startTime": "%s",
                    "endTime": "%s",
                    "latitude": 12.9716,
                    "longitude": 77.5946,
                    "allowedRadiusMeters": 100.0
                }
                """, liveDateIst, liveStartTimeIst, liveEndTimeIst);

        mockMvc.perform(post("/api/faculty/attendance/sessions")
                .header("Authorization", facultyToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sessionId", notNullValue()))
                .andExpect(jsonPath("$.subjectId", is("SUB101")))
                .andExpect(jsonPath("$.qrToken", notNullValue()))
                .andExpect(jsonPath("$.attendanceCode", notNullValue()))
                .andExpect(jsonPath("$.status", anyOf(is("CREATED"), is("LIVE"))));
    }

    @Test
    void test2_StudentCannotCreateSession() throws Exception {
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                .header("Authorization", studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subjectId\":\"SUB101\",\"sessionDate\":\"2026-08-13\",\"startTime\":\"10:00\",\"endTime\":\"11:00\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void test3_AdminCannotCreateSession() throws Exception {
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"subjectId\":\"SUB101\",\"sessionDate\":\"2026-08-13\",\"startTime\":\"10:00\",\"endTime\":\"11:00\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void test4_UnauthenticatedRequestReturns401() throws Exception {
        mockMvc.perform(post("/api/faculty/attendance/sessions"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void test5_FacultyStartsOwnSessionSuccessfully() throws Exception {
        AttendanceSessionResponse created = attendanceService.createSession(
                buildLiveRequest("SUB101", "Math", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);

        mockMvc.perform(post("/api/faculty/attendance/sessions/" + created.getId() + "/start")
                .header("Authorization", facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("LIVE")))
                .andExpect(jsonPath("$.qrExpiresAt", notNullValue()));
    }

    @Test
    void test6_FacultyClosesOwnSessionSuccessfully() throws Exception {
        AttendanceSessionResponse created = attendanceService.createSession(
                buildLiveRequest("SUB101", "Math", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);

        mockMvc.perform(post("/api/faculty/attendance/sessions/" + created.getId() + "/close")
                .header("Authorization", facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("CLOSED")));
    }

    @Test
    void test7_FacultyCannotModifyAnotherFacultySession() throws Exception {
        AttendanceSessionResponse createdByFaculty1 = attendanceService.createSession(
                buildLiveRequest("SUB101", "Math", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);

        mockMvc.perform(post("/api/faculty/attendance/sessions/" + createdByFaculty1.getId() + "/start")
                .header("Authorization", faculty2Token))
                .andExpect(status().isForbidden());
    }

    @Test
    void test8_EachCreatedSessionReceivesADifferentQrToken() throws Exception {
        AttendanceSessionResponse s1 = attendanceService.createSession(
                buildLiveRequest("SUB101", "Math", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);
        AttendanceSessionResponse s2 = attendanceService.createSession(
                buildLiveRequest("SUB101", "Physics", liveStartTime2Ist, liveEndTimeIst), 2L, facultyToken);

        org.junit.jupiter.api.Assertions.assertNotEquals(s1.getQrToken(), s2.getQrToken());
    }

    @Test
    void test9_StudentCanValidateValidManualCode() throws Exception {
        AttendanceSessionResponse created = attendanceService.createSession(
                buildLiveRequest("SUB101", "Math", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);
        attendanceService.startSession(created.getId(), 2L);

        mockMvc.perform(post("/api/student/attendance/verify-code")
                .header("Authorization", studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attendanceCode\":\"" + created.getAttendanceCode() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus", is("QR_VALID")))
                .andExpect(jsonPath("$.verificationAttemptId", notNullValue()));
    }

    @Test
    void test10_InvalidManualCodeIsRejected() throws Exception {
        mockMvc.perform(post("/api/student/attendance/verify-code")
                .header("Authorization", studentToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attendanceCode\":\"999999\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void test11_FacultySessionsResolveUpdatedAndStoredSubjectCodes() throws Exception {
        CreateSessionRequest req = buildLiveRequest("SUB101", "Data Structures", liveStartTimeIst, liveEndTimeIst);
        AttendanceSessionResponse created = attendanceService.createSession(req, 2L, facultyToken);
        org.junit.jupiter.api.Assertions.assertEquals("CS101", created.getSubjectCode());

        // 1. Live subject code from faculty-service (updated to CS102) is reflected in session list & detail
        Mockito.when(facultyServiceClient.getSubjectDetails(Mockito.eq("SUB101"), any()))
                .thenReturn(Map.of("subjectId", "SUB101", "subjectCode", "CS102", "subjectName", "Data Structures II", "status", "ACTIVE", "facultyUserId", 2L));

        mockMvc.perform(get("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].subjectId", is("SUB101")))
                .andExpect(jsonPath("$[0].subjectCode", is("CS102")))
                .andExpect(jsonPath("$[0].subjectName", is("Data Structures II")));

        mockMvc.perform(get("/api/faculty/attendance/sessions/" + created.getId())
                        .header("Authorization", facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subjectCode", is("CS102")));

        // 2. Fallback to stored entity subjectCode ("CS101") rather than canonical "SUB101" if faculty-service is unavailable
        Mockito.when(facultyServiceClient.getSubjectDetails(Mockito.eq("SUB101"), any()))
                .thenThrow(new RuntimeException("Service unavailable"));

        mockMvc.perform(get("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].subjectCode", is("CS101")));
    }

    @Test
    void test12_StudentCannotRetrievePlaintextQrOrCodeAndOwnerCanVerifyQr() throws Exception {
        AttendanceSessionResponse created = attendanceService.createSession(
                buildLiveRequest("SUB101", "Data Structures", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);
        AttendanceSessionResponse started = attendanceService.startSession(created.getId(), 2L);

        // Student live-sessions must NEVER expose qrToken or attendanceCode
        mockMvc.perform(get("/api/student/attendance/live-sessions")
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].sessionId", is(created.getSessionId())))
                .andExpect(jsonPath("$[0].qrToken").value(nullValue()))
                .andExpect(jsonPath("$[0].attendanceCode").value(nullValue()));

        // Student session lookup by-code must NEVER expose qrToken, attendanceCode, or classroom GPS coordinates
        mockMvc.perform(get("/api/student/attendance/sessions/by-code/" + created.getSessionId())
                        .header("Authorization", studentToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrToken").value(nullValue()))
                .andExpect(jsonPath("$.attendanceCode").value(nullValue()))
                .andExpect(jsonPath("$.latitude").value(nullValue()))
                .andExpect(jsonPath("$.longitude").value(nullValue()));

        // Non-owning faculty cannot access session details/QR
        mockMvc.perform(get("/api/faculty/attendance/sessions/" + created.getSessionId())
                        .header("Authorization", faculty2Token))
                .andExpect(status().isForbidden());

        // Owning faculty still retrieves qrToken & attendanceCode
        mockMvc.perform(get("/api/faculty/attendance/sessions/" + created.getSessionId())
                        .header("Authorization", facultyToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrToken", is(started.getQrToken())))
                .andExpect(jsonPath("$.attendanceCode", is(started.getAttendanceCode())));

        // Valid QR token verification still succeeds
        mockMvc.perform(post("/api/student/attendance/verify-qr")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sessionId\":\"" + created.getSessionId() + "\",\"qrToken\":\"" + started.getQrToken() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus", is("QR_VALID")));
    }

    @Test
    void test13_ManualCodeEnforcesSubjectEligibilityAndDuplicateProtection() throws Exception {
        AttendanceSessionResponse created = attendanceService.createSession(
                buildLiveRequest("SUB101", "Data Structures", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);
        attendanceService.startSession(created.getId(), 2L);

        // Ineligible student (EEE Sem 1 Sec B) must be rejected with 403
        mockMvc.perform(post("/api/student/attendance/verify-code")
                        .header("Authorization", ineligibleStudentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attendanceCode\":\"" + created.getAttendanceCode() + "\"}"))
                .andExpect(status().isForbidden());

        // Eligible student (CSE Sem 5 Sec A) succeeds once
        mockMvc.perform(post("/api/student/attendance/verify-code")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attendanceCode\":\"" + created.getAttendanceCode() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.qrStatus", is("QR_VALID")));

        // Duplicate code submission returns 409 Conflict
        mockMvc.perform(post("/api/student/attendance/verify-code")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"attendanceCode\":\"" + created.getAttendanceCode() + "\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void test14_InternalVerificationEndpointRequiresConfiguredSecret() throws Exception {
        AttendanceSessionResponse created = attendanceService.createSession(
                buildLiveRequest("SUB101", "Data Structures", liveStartTimeIst, liveEndTimeIst), 2L, facultyToken);

        String payload = "{\"sessionId\":\"" + created.getSessionId() + "\",\"studentUserId\":3,\"signalType\":\"FACE\",\"status\":\"FACE_MATCH\"}";

        mockMvc.perform(post("/api/attendance/internal/verification-signals")
                        .header("Authorization", studentToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/attendance/internal/verification-signals")
                        .header("Authorization", studentToken)
                        .header("X-Service-Auth", "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/attendance/internal/verification-signals")
                        .header("Authorization", studentToken)
                        .header("X-Service-Auth", TEST_INTERNAL_SECRET)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.faceStatus", is("FACE_MATCH")));

        InternalVerificationController unconfigured = new InternalVerificationController(attendanceService, "");
        AttendanceException ex = assertThrows(AttendanceException.class,
                () -> unconfigured.recordVerifiedSignal(Map.of("sessionId", created.getSessionId()), "any", studentToken));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getStatus());
    }

    @Test
    void test15_SessionTimeRangeAndDurationValidation() throws Exception {
        // Reversed range -> 400
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB101\",\"sessionDate\":\"" + liveDateIst + "\",\"startTime\":\"15:00\",\"endTime\":\"14:00\",\"latitude\":12.9716,\"longitude\":77.5946}"))
                .andExpect(status().isBadRequest());

        // Equal start and end -> 400
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB101\",\"sessionDate\":\"" + liveDateIst + "\",\"startTime\":\"14:00\",\"endTime\":\"14:00\",\"latitude\":12.9716,\"longitude\":77.5946}"))
                .andExpect(status().isBadRequest());

        // Missing startTime -> 400
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB101\",\"sessionDate\":\"" + liveDateIst + "\",\"endTime\":\"14:00\",\"latitude\":12.9716,\"longitude\":77.5946}"))
                .andExpect(status().isBadRequest());

        // Missing endTime -> 400
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB101\",\"sessionDate\":\"" + liveDateIst + "\",\"startTime\":\"14:00\",\"latitude\":12.9716,\"longitude\":77.5946}"))
                .andExpect(status().isBadRequest());

        // Invalid date/time format -> 400
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB101\",\"sessionDate\":\"2026/12/24\",\"startTime\":\"bad\",\"endTime\":\"14:00\",\"latitude\":12.9716,\"longitude\":77.5946}"))
                .andExpect(status().isBadRequest());

        // Invalid duration (0, negative, > 480) -> 400
        for (int badDur : new int[]{0, -15, 600}) {
            mockMvc.perform(post("/api/faculty/attendance/sessions")
                            .header("Authorization", facultyToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"subjectId\":\"SUB101\",\"durationMinutes\":" + badDur + ",\"latitude\":12.9716,\"longitude\":77.5946}"))
                    .andExpect(status().isBadRequest());
        }

        // Valid durationMinutes mode succeeds and returns 201
        mockMvc.perform(post("/api/faculty/attendance/sessions")
                        .header("Authorization", facultyToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"subjectId\":\"SUB101\",\"durationMinutes\":45,\"latitude\":12.9716,\"longitude\":77.5946}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.subjectCode", is("CS101")));
    }
}
