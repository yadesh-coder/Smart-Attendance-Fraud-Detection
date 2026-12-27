package com.smartattendance.attendance;

import com.smartattendance.attendance.dto.AttendanceSessionResponse;
import com.smartattendance.attendance.entity.AttendanceRecordEntity;
import com.smartattendance.attendance.entity.AttendanceSessionEntity;
import com.smartattendance.attendance.repository.AttendanceRecordRepository;
import com.smartattendance.attendance.repository.AttendanceSessionRepository;
import com.smartattendance.attendance.service.AttendanceService;
import com.smartattendance.attendance.service.FacultyServiceClient;
import com.smartattendance.attendance.service.StudentServiceClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

@SpringBootTest
@ActiveProfiles("test")
class EligibleCountTests {

    @Autowired
    private AttendanceSessionRepository sessionRepository;

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @Autowired
    private AttendanceService attendanceService;

    @MockBean
    private FacultyServiceClient facultyServiceClient;

    @MockBean
    private StudentServiceClient studentServiceClient;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAll();
        sessionRepository.deleteAll();

        when(facultyServiceClient.getSubjectDetails(anyString(), anyString())).thenReturn(Map.of(
                "subjectId", "SUB_CNT",
                "subjectCode", "CS501",
                "subjectName", "Cloud Security",
                "department", "CSE",
                "semester", "5",
                "section", "A",
                "status", "ACTIVE"
        ));
    }

    private AttendanceSessionEntity saveSession(String sessionId) {
        AttendanceSessionEntity s = new AttendanceSessionEntity(
                sessionId, 2L, "SUB_CNT", "Cloud Security", "2026-12-26", "09:00", "10:00", "h-" + sessionId);
        s.setStatus("CLOSED");
        s.setUpdatedAt(LocalDateTime.now());
        return sessionRepository.saveAndFlush(s);
    }

    @Test
    void clientReturnsActualListAndCachesPerHashedToken() {
        StudentServiceClient client = new StudentServiceClient("http://localhost:8081", 1000, 2000, 1, 5L, 10_000L);
        RestTemplate rt = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);

        server.expect(requestTo("http://localhost:8081/api/faculty/students"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("[{\"userId\":1,\"department\":\"CSE\",\"semester\":\"5\",\"section\":\"A\",\"status\":\"ACTIVE\"}]", MediaType.APPLICATION_JSON));

        Optional<List<Map<String, Object>>> r1 = client.fetchAllStudents("Bearer tok-A");
        Optional<List<Map<String, Object>>> r2 = client.fetchAllStudents("Bearer tok-A");
        assertTrue(r1.isPresent());
        assertEquals(1, r1.get().size());
        assertTrue(r2.isPresent());
        assertEquals(1, r2.get().size());
        server.verify(); // Only 1 HTTP request due to short-lived cache
    }

    @Test
    void clientDistinguishesEmptyListFromTimeout5xxAnd401() {
        StudentServiceClient client = new StudentServiceClient("http://localhost:8081", 1000, 2000, 1, 5L, 0L);
        RestTemplate rt = (RestTemplate) ReflectionTestUtils.getField(client, "restTemplate");
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);

        // 1. Genuinely empty 200 list -> Optional.of([])
        server.expect(requestTo("http://localhost:8081/api/faculty/students"))
                .andRespond(withSuccess("[]", MediaType.APPLICATION_JSON));
        Optional<List<Map<String, Object>>> emptyOk = client.fetchAllStudents("Bearer tok-empty");
        assertTrue(emptyOk.isPresent());
        assertTrue(emptyOk.get().isEmpty());
        server.verify();

        // 2. Timeout -> retries once -> Optional.empty()
        server.reset();
        server.expect(requestTo("http://localhost:8081/api/faculty/students"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));
        server.expect(requestTo("http://localhost:8081/api/faculty/students"))
                .andRespond(withException(new SocketTimeoutException("Read timed out")));
        assertTrue(client.fetchAllStudents("Bearer tok-timeout").isEmpty());
        server.verify();

        // 3. HTTP 503 -> retries once -> recovers with 200
        server.reset();
        server.expect(requestTo("http://localhost:8081/api/faculty/students"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo("http://localhost:8081/api/faculty/students"))
                .andRespond(withSuccess("[{\"userId\":2}]", MediaType.APPLICATION_JSON));
        Optional<List<Map<String, Object>>> recovered = client.fetchAllStudents("Bearer tok-503");
        assertTrue(recovered.isPresent());
        assertEquals(1, recovered.get().size());
        server.verify();

        // 4. HTTP 401 -> does NOT retry -> Optional.empty()
        server.reset();
        server.expect(requestTo("http://localhost:8081/api/faculty/students"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertTrue(client.fetchAllStudents("Bearer tok-bad").isEmpty());
        server.verify();
    }

    @Test
    void sessionResponseUsesNullWhenStudentServiceUnavailableAndZeroWhenEmpty() {
        AttendanceSessionEntity s = saveSession("SESS_CNT_TEST");
        AttendanceRecordEntity rec = new AttendanceRecordEntity(s.getSessionId(), 10L, "ATT_10");
        rec.setAttendanceStatus("PRESENT");
        rec.setDecision("SAFE");
        recordRepository.saveAndFlush(rec);

        // Unavailable roster -> totalStudents = null, eligibleCountAvailable = false (NEVER invented 1!)
        when(studentServiceClient.fetchAllStudents(anyString())).thenReturn(Optional.empty());
        List<AttendanceSessionResponse> unavailList = attendanceService.getFacultySessions(2L, "Bearer valid");
        assertEquals(1, unavailList.size());
        assertEquals(1, unavailList.get(0).getAttendedCount());
        assertNull(unavailList.get(0).getTotalStudents());
        assertEquals(Boolean.FALSE, unavailList.get(0).getEligibleCountAvailable());

        AttendanceSessionResponse unavailOne = attendanceService.getFacultySessionById(s.getSessionId(), 2L, "Bearer valid");
        assertNull(unavailOne.getTotalStudents());
        assertEquals(Boolean.FALSE, unavailOne.getEligibleCountAvailable());

        // Genuinely empty roster -> totalStudents = 0, eligibleCountAvailable = true
        when(studentServiceClient.fetchAllStudents(anyString())).thenReturn(Optional.of(List.of()));
        AttendanceSessionResponse emptyOne = attendanceService.getFacultySessionById(s.getSessionId(), 2L, "Bearer valid");
        assertEquals(0, emptyOne.getTotalStudents());
        assertEquals(Boolean.TRUE, emptyOne.getEligibleCountAvailable());

        // Real roster with 3 matching ACTIVE students + 1 INACTIVE + 1 ECE -> totalStudents = 3
        when(studentServiceClient.fetchAllStudents(anyString())).thenReturn(Optional.of(List.of(
                Map.of("userId", 10L, "department", "CSE", "semester", "5", "section", "A", "status", "ACTIVE"),
                Map.of("userId", 11L, "department", "CSE", "semester", "5", "section", "A", "status", "ACTIVE"),
                Map.of("userId", 12L, "department", "CSE", "semester", "5", "section", "A", "status", "ACTIVE"),
                Map.of("userId", 13L, "department", "CSE", "semester", "5", "section", "A", "status", "INACTIVE"),
                Map.of("userId", 14L, "department", "ECE", "semester", "5", "section", "B", "status", "ACTIVE")
        )));
        AttendanceSessionResponse okOne = attendanceService.getFacultySessionById(s.getSessionId(), 2L, "Bearer valid");
        assertEquals(3, okOne.getTotalStudents());
        assertEquals(Boolean.TRUE, okOne.getEligibleCountAvailable());
    }
}
