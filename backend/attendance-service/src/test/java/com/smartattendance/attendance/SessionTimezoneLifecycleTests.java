package com.smartattendance.attendance;

import com.smartattendance.attendance.dto.AttendanceSessionResponse;
import com.smartattendance.attendance.dto.CreateSessionRequest;
import com.smartattendance.attendance.entity.AttendanceSessionEntity;
import com.smartattendance.attendance.repository.AttendanceRecordRepository;
import com.smartattendance.attendance.repository.AttendanceSessionRepository;
import com.smartattendance.attendance.service.AttendanceService;
import com.smartattendance.attendance.service.FacultyServiceClient;
import com.smartattendance.attendance.service.FraudServiceClient;
import com.smartattendance.attendance.service.StudentServiceClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class SessionTimezoneLifecycleTests {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private AttendanceService attendanceService;

    @Autowired
    private AttendanceSessionRepository sessionRepository;

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @MockBean
    private FacultyServiceClient facultyServiceClient;

    @MockBean
    private StudentServiceClient studentServiceClient;

    @MockBean
    private FraudServiceClient fraudServiceClient;

    @Test
    void durationModeIgnoresStaleUtcSessionDateAndRemainsLiveForStudents() {
        recordRepository.deleteAll();
        sessionRepository.deleteAll();

        when(facultyServiceClient.getFacultyProfile(anyString())).thenReturn(Map.of("status", "ACTIVE"));
        when(facultyServiceClient.getSubjectDetails(anyString(), anyString())).thenReturn(Map.of(
                "subjectId", "TZ_SUB_1",
                "subjectCode", "TZ501",
                "subjectName", "Timezone Lab",
                "department", "IT",
                "semester", "5",
                "section", "A",
                "facultyUserId", 20L,
                "status", "ACTIVE",
                "assignedStudentUserIds", List.of(31L)
        ));
        when(studentServiceClient.getStudentProfile(anyString())).thenReturn(Map.of(
                "userId", 31L,
                "department", "IT",
                "academicYear", "5",
                "section", "A",
                "status", "ACTIVE"
        ));

        ZonedDateTime nowIst = ZonedDateTime.now(IST);
        String yesterdayDate = nowIst.minusDays(1).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String todayIstDate = nowIst.format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));

        CreateSessionRequest req = new CreateSessionRequest();
        req.setSubjectId("TZ_SUB_1");
        req.setSubjectCode("TZ501");
        req.setSubjectName("Timezone Lab");
        // Simulate frontend sending UTC date one day behind IST between 00:00 and 05:30 IST
        req.setSessionDate(yesterdayDate);
        req.setDurationMinutes(30);
        req.setLatitude(10.967);
        req.setLongitude(78.069);
        req.setAllowedRadiusMeters(100.0);

        AttendanceSessionResponse created = attendanceService.createSession(req, 20L, "Bearer test-fac");
        assertEquals("LIVE", created.getStatus());
        assertEquals(todayIstDate, created.getSessionDate(), "Server must use authoritative IST date, not client UTC date");

        AttendanceSessionEntity stored = sessionRepository.findById(created.getId()).orElseThrow();
        assertFalse(stored.isExpired(nowIst), "Newly created 30-min session must not be expired");

        // Auto-expire sweep must NOT close the newly created session
        attendanceService.autoExpireSessions();
        AttendanceSessionEntity afterSweep = sessionRepository.findById(created.getId()).orElseThrow();
        assertEquals("LIVE", afterSweep.getStatus(), "Scheduler must not prematurely close active session");

        // Student live sessions query must include the session WITHOUT exposing QR token or attendance code
        List<AttendanceSessionResponse> studentSessions = attendanceService.getStudentLiveSessions(31L, "Bearer test-stu");
        assertEquals(1, studentSessions.size());
        assertEquals(created.getSessionId(), studentSessions.get(0).getSessionId());
        assertNull(studentSessions.get(0).getQrToken());
        assertNull(studentSessions.get(0).getAttendanceCode());
    }

    @Test
    void midnightCrossingEndDateTimeIsNotPrematurelyExpired() {
        AttendanceSessionEntity s = new AttendanceSessionEntity();
        s.setSessionDate("2026-12-26");
        s.setStartTime("23:45");
        s.setEndTime("00:15");
        s.setStatus("LIVE");

        ZonedDateTime duringSession = ZonedDateTime.of(2026, 12, 27, 0, 5, 0, 0, IST);
        ZonedDateTime afterSession = ZonedDateTime.of(2026, 12, 27, 0, 16, 0, 0, IST);

        assertFalse(s.isExpired(duringSession), "23:45-00:15 session must remain LIVE at 00:05 next day");
        assertTrue(s.isExpired(afterSession), "23:45-00:15 session must expire after 00:15 next day");
    }
}
