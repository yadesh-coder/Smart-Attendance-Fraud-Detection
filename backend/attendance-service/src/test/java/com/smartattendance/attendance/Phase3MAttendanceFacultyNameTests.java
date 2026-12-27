package com.smartattendance.attendance;

import com.smartattendance.attendance.dto.AttendanceRecordResponse;
import com.smartattendance.attendance.entity.AttendanceRecordEntity;
import com.smartattendance.attendance.entity.AttendanceSessionEntity;
import com.smartattendance.attendance.repository.AttendanceRecordRepository;
import com.smartattendance.attendance.repository.AttendanceSessionRepository;
import com.smartattendance.attendance.service.AttendanceService;
import com.smartattendance.attendance.service.FacultyServiceClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest
@ActiveProfiles("test")
class Phase3MAttendanceFacultyNameTests {

    @Autowired
    private AttendanceService attendanceService;

    @Autowired
    private AttendanceSessionRepository sessionRepository;

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @MockBean
    private FacultyServiceClient facultyServiceClient;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAll();
        sessionRepository.deleteAll();
    }

    @Test
    void studentHistoryBatchResolvesFacultyNamesWithoutNPlusOne() {
        AttendanceSessionEntity s1 = new AttendanceSessionEntity("SES_P3M_1", 20L, "SUB1", "Networks", "2026-12-26", "09:00", "10:00", "hash1");
        s1.setSubjectCode("IT501");
        AttendanceSessionEntity s2 = new AttendanceSessionEntity("SES_P3M_2", 21L, "SUB2", "Security", "2026-12-26", "10:00", "11:00", "hash2");
        s2.setSubjectCode("IT502");
        AttendanceSessionEntity s3 = new AttendanceSessionEntity("SES_P3M_3", 99L, "SUB3", "Cloud", "2026-12-26", "11:00", "12:00", "hash3");
        s3.setSubjectCode("IT503");
        sessionRepository.saveAll(List.of(s1, s2, s3));

        AttendanceRecordEntity r1 = new AttendanceRecordEntity("SES_P3M_1", 500L, "ATT_1");
        r1.setAttendanceStatus("PRESENT");
        r1.setDecision("SAFE");
        AttendanceRecordEntity r2 = new AttendanceRecordEntity("SES_P3M_2", 500L, null);
        r2.setAttendanceStatus("ABSENT");
        r2.setDecision("ABSENT");
        AttendanceRecordEntity r3 = new AttendanceRecordEntity("SES_P3M_3", 500L, "ATT_3");
        r3.setAttendanceStatus("SUSPICIOUS");
        r3.setDecision("SUSPICIOUS");
        recordRepository.saveAll(List.of(r1, r2, r3));

        Mockito.when(facultyServiceClient.getFacultyNamesByUserIdsInternal(anyCollection()))
                .thenReturn(Map.of(20L, "Dr. Alpha One", 21L, "Dr. Beta Two"));

        List<AttendanceRecordResponse> history = attendanceService.getStudentHistory(500L);

        assertEquals(3, history.size());
        verify(facultyServiceClient, times(1)).getFacultyNamesByUserIdsInternal(anyCollection());

        AttendanceRecordResponse h1 = history.stream().filter(h -> "SES_P3M_1".equals(h.getSessionId())).findFirst().orElseThrow();
        AttendanceRecordResponse h2 = history.stream().filter(h -> "SES_P3M_2".equals(h.getSessionId())).findFirst().orElseThrow();
        AttendanceRecordResponse h3 = history.stream().filter(h -> "SES_P3M_3".equals(h.getSessionId())).findFirst().orElseThrow();

        assertEquals("Dr. Alpha One", h1.getFacultyName());
        assertEquals("Dr. Beta Two", h2.getFacultyName());
        assertNull(h3.getFacultyName());
    }
}
