package com.smartattendance.attendance;

import com.smartattendance.attendance.dto.AttendanceRecordResponse;
import com.smartattendance.attendance.dto.AttendanceSessionResponse;
import com.smartattendance.attendance.dto.FacultyReportResponse;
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
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class FacultyHistoryAndBatchTests {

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
                "subjectId", "SUB_BATCH",
                "subjectCode", "MIT101",
                "subjectName", "JAVA",
                "department", "MIT",
                "semester", "5",
                "section", "A",
                "status", "ACTIVE"
        ));
        List<Map<String, Object>> roster = List.of(
                Map.of(
                        "userId", 35L,
                        "fullName", "Yadesh",
                        "studentId", "717824F362",
                        "department", "MIT",
                        "semester", "5",
                        "section", "A"
                )
        );
        when(studentServiceClient.getAllStudents(anyString())).thenReturn(roster);
        when(studentServiceClient.fetchAllStudents(anyString())).thenReturn(Optional.of(roster));
    }

    private AttendanceSessionEntity createSession(String sid, String date, String start, String end) {
        AttendanceSessionEntity s = new AttendanceSessionEntity(
                sid, 20L, "SUB_BATCH", "JAVA", date, start, end, "h-" + sid);
        s.setSubjectCode("MIT101");
        s.setStatus("CLOSED");
        s.setUpdatedAt(LocalDateTime.now());
        return sessionRepository.saveAndFlush(s);
    }

    @Test
    void facultyReportsSortedNewestFirstAndContainsRollNumber() {
        createSession("SESS_OLD", "2026-12-26", "09:00", "09:15");
        createSession("SESS_NEW", "2026-12-27", "09:13", "09:28");

        AttendanceRecordEntity rec = new AttendanceRecordEntity("SESS_NEW", 35L, "ATT_1");
        rec.setAttendanceStatus("PRESENT");
        rec.setDecision("SAFE");
        rec.setMarkedAt(LocalDateTime.of(2026, 12, 27, 9, 14));
        recordRepository.saveAndFlush(rec);

        List<FacultyReportResponse> reports = attendanceService.getFacultyAttendanceReports(20L, "tok");
        assertEquals(2, reports.size());
        assertEquals("SESS_NEW", reports.get(0).getSessionId());
        assertEquals("SESS_OLD", reports.get(1).getSessionId());
        assertEquals(1, reports.get(0).getAttendedCount());
        assertEquals("717824F362", reports.get(0).getParticipants().get(0).getStudentRollNumber());
    }

    @Test
    void facultySessionsBatchesPresentCountsAndMergesKeys() {
        AttendanceSessionEntity s1 = createSession("SESS_B1", "2026-12-27", "09:00", "09:15");
        AttendanceSessionEntity s2 = createSession("SESS_B2", "2026-12-27", "09:20", "09:35");

        AttendanceRecordEntity r1 = new AttendanceRecordEntity(s1.getSessionId(), 35L, "ATT_B1");
        r1.setAttendanceStatus("PRESENT");
        r1.setDecision("SAFE");
        recordRepository.saveAndFlush(r1);

        // Numeric key duplicate on s1 should merge rather than double count
        AttendanceRecordEntity r1Dup = new AttendanceRecordEntity(String.valueOf(s1.getId()), 35L, "ATT_B1_D");
        r1Dup.setAttendanceStatus("PRESENT");
        r1Dup.setDecision("SAFE");
        recordRepository.saveAndFlush(r1Dup);

        List<AttendanceSessionResponse> sessions = attendanceService.getFacultySessions(20L, "tok");
        assertEquals(2, sessions.size());
        AttendanceSessionResponse out1 = sessions.stream().filter(s -> s.getSessionId().equals(s1.getSessionId())).findFirst().orElseThrow();
        AttendanceSessionResponse out2 = sessions.stream().filter(s -> s.getSessionId().equals(s2.getSessionId())).findFirst().orElseThrow();
        assertEquals(1, out1.getAttendedCount());
        assertEquals(0, out2.getAttendedCount());
    }

    @Test
    void sessionParticipantsUsesBatchedRosterNotPerRecordGetById() {
        AttendanceSessionEntity s = createSession("SESS_PART", "2026-12-27", "09:13", "09:28");
        AttendanceRecordEntity r = new AttendanceRecordEntity(s.getSessionId(), 35L, "ATT_P1");
        r.setAttendanceStatus("PRESENT");
        r.setDecision("SAFE");
        recordRepository.saveAndFlush(r);

        List<AttendanceRecordResponse> participants = attendanceService.getSessionParticipants(s.getSessionId(), 20L, "tok");
        assertEquals(1, participants.size());
        assertEquals("Yadesh", participants.get(0).getStudentName());
        assertEquals("717824F362", participants.get(0).getStudentRollNumber());
        verify(studentServiceClient, never()).getStudentById(anyLong(), anyString());
    }

    @Test
    void studentHistoryPreservesPendingDecisionAndSubjectCode() {
        createSession("SESS_PEND_DEC", "2026-12-27", "09:00", "09:15");
        AttendanceRecordEntity r = new AttendanceRecordEntity("SESS_PEND_DEC", 35L, "ATT_N1");
        r.setAttendanceStatus("PENDING");
        r.setDecision("PENDING");
        recordRepository.saveAndFlush(r);

        List<AttendanceRecordResponse> history = attendanceService.getStudentHistory(35L);
        assertEquals(1, history.size());
        assertEquals("PENDING", history.get(0).getFraudStatus());
        assertEquals("MIT101", history.get(0).getSubjectCode());
    }
}
