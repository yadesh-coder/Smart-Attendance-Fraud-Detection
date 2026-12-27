package com.smartattendance.attendance;

import com.smartattendance.attendance.entity.AttendanceRecordEntity;
import com.smartattendance.attendance.entity.AttendanceSessionEntity;
import com.smartattendance.attendance.repository.AttendanceRecordRepository;
import com.smartattendance.attendance.repository.AttendanceSessionRepository;
import com.smartattendance.attendance.service.AbsentMarkingService;
import com.smartattendance.attendance.service.AttendanceService;
import com.smartattendance.attendance.service.FacultyServiceClient;
import com.smartattendance.attendance.service.StudentServiceClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@ActiveProfiles("test")
class AbsentMarkingServiceTests {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private AttendanceSessionRepository sessionRepository;

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private AttendanceService attendanceService;

    @MockBean
    private FacultyServiceClient facultyServiceClient;

    @MockBean
    private StudentServiceClient studentServiceClient;

    private AbsentMarkingService absentMarkingService;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAll();
        sessionRepository.deleteAll();
        absentMarkingService = new AbsentMarkingService(
                sessionRepository,
                recordRepository,
                facultyServiceClient,
                studentServiceClient,
                transactionManager,
                true,
                2,
                24
        );
    }

    private AttendanceSessionEntity saveSession(String sessionId, String subjectId, String status,
                                                String date, String start, String end) {
        AttendanceSessionEntity s = new AttendanceSessionEntity(
                sessionId, 2L, subjectId, "Test Subject", date, start, end, "hash-" + sessionId);
        s.setStatus(status);
        s.setUpdatedAt(LocalDateTime.now());
        return sessionRepository.saveAndFlush(s);
    }

    private AttendanceRecordEntity saveRecord(String sessionId, Long studentUserId, String status, String decision) {
        AttendanceRecordEntity r = new AttendanceRecordEntity(sessionId, studentUserId, "ATT_" + studentUserId);
        r.setAttendanceStatus(status);
        r.setDecision(decision);
        r.setMarkedAt(LocalDateTime.now(IST));
        return recordRepository.saveAndFlush(r);
    }

    private Map<String, Object> subjectEligibility(String subjectId, String dept, String sem, String sec, List<Long> assigned) {
        Map<String, Object> m = new HashMap<>();
        m.put("subjectId", subjectId);
        m.put("department", dept);
        m.put("semester", sem);
        m.put("section", sec);
        m.put("status", "ACTIVE");
        m.put("assignedStudentUserIds", assigned);
        return m;
    }

    private Map<String, Object> studentMap(Long userId, String dept, String sem, String sec, String status) {
        return Map.of("userId", userId, "department", dept, "semester", sem, "section", sec, "status", status);
    }

    @Test
    void marksOnlyEligibleMissingStudentsAndPreservesAllExistingStatuses() {
        ZonedDateTime past = ZonedDateTime.now(IST).minusHours(2);
        AttendanceSessionEntity s = saveSession("SESS_PRESERVE", "SUB1", "LIVE",
                past.toLocalDate().toString(),
                past.format(DateTimeFormatter.ofPattern("HH:mm")),
                past.plusMinutes(45).format(DateTimeFormatter.ofPattern("HH:mm")));

        saveRecord(s.getSessionId(), 10L, "PRESENT", "SAFE");
        saveRecord(s.getSessionId(), 11L, "REJECTED", "REJECTED");
        saveRecord(s.getSessionId(), 12L, "SUSPICIOUS", "SUSPICIOUS");
        saveRecord(s.getSessionId(), 13L, "PENDING_REVIEW", "PENDING");
        // 14L eligible without record -> ABSENT
        // 15L ineligible (handled by student-service filter) -> excluded
        // 16L inactive -> excluded

        when(facultyServiceClient.getSubjectEligibilityInternal("SUB1"))
                .thenReturn(Optional.of(subjectEligibility("SUB1", "CSE", "5", "A", List.of())));
        when(studentServiceClient.getEligibleStudentsInternal(eq("CSE"), eq("5"), eq("A"), isNull()))
                .thenReturn(Optional.of(List.of(
                        studentMap(10L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(11L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(12L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(13L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(14L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(16L, "CSE", "5", "A", "INACTIVE")
                )));

        int inserted = absentMarkingService.expireAndMarkAbsent();
        assertEquals(1, inserted);
        assertEquals("CLOSED", sessionRepository.findBySessionId("SESS_PRESERVE").orElseThrow().getStatus());

        assertEquals("PRESENT", recordRepository.findBySessionIdAndStudentUserId("SESS_PRESERVE", 10L).orElseThrow().getAttendanceStatus());
        assertEquals("REJECTED", recordRepository.findBySessionIdAndStudentUserId("SESS_PRESERVE", 11L).orElseThrow().getAttendanceStatus());
        assertEquals("SUSPICIOUS", recordRepository.findBySessionIdAndStudentUserId("SESS_PRESERVE", 12L).orElseThrow().getAttendanceStatus());
        assertEquals("PENDING_REVIEW", recordRepository.findBySessionIdAndStudentUserId("SESS_PRESERVE", 13L).orElseThrow().getAttendanceStatus());
        AttendanceRecordEntity absent = recordRepository.findBySessionIdAndStudentUserId("SESS_PRESERVE", 14L).orElseThrow();
        assertEquals("ABSENT", absent.getAttendanceStatus());
        assertEquals("ABSENT", absent.getDecision());
        assertNull(absent.getVerificationAttemptId());
        assertFalse(recordRepository.existsBySessionIdAndStudentUserId("SESS_PRESERVE", 15L));
        assertFalse(recordRepository.existsBySessionIdAndStudentUserId("SESS_PRESERVE", 16L));
    }

    @Test
    void respectsExplicitSubjectAssignmentsAndIgnoresStudentsInOtherSubject() {
        AttendanceSessionEntity s = saveSession("SESS_ASSIGNED", "SUB_ASSIGNED", "CLOSED",
                "2026-12-24", "09:00", "10:00");
        // Student 20 assigned to SUB_ASSIGNED; Student 21 enrolled in another subject only.
        when(facultyServiceClient.getSubjectEligibilityInternal("SUB_ASSIGNED"))
                .thenReturn(Optional.of(subjectEligibility("SUB_ASSIGNED", "CSE", "5", "A", List.of(20L))));
        when(studentServiceClient.getEligibleStudentsInternal(isNull(), isNull(), isNull(), eq(List.of(20L))))
                .thenReturn(Optional.of(List.of(
                        studentMap(20L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(21L, "CSE", "5", "A", "ACTIVE")
                )));

        int inserted = absentMarkingService.markAbsentForSession(s);
        assertEquals(1, inserted);
        assertTrue(recordRepository.existsBySessionIdAndStudentUserId("SESS_ASSIGNED", 20L));
        assertFalse(recordRepository.existsBySessionIdAndStudentUserId("SESS_ASSIGNED", 21L));
    }

    @Test
    void activeSessionIsNotMarkedAndManualCloseIsSupported() {
        ZonedDateTime now = ZonedDateTime.now(IST);
        AttendanceSessionEntity active = saveSession("SESS_ACTIVE", "SUB1", "LIVE",
                now.toLocalDate().toString(),
                now.minusMinutes(5).format(DateTimeFormatter.ofPattern("HH:mm")),
                now.plusMinutes(45).format(DateTimeFormatter.ofPattern("HH:mm")));
        // Avoid boundary if near midnight
        if (now.toLocalTime().isAfter(java.time.LocalTime.of(23, 10))) {
            active.setEndTime("23:59");
            sessionRepository.saveAndFlush(active);
        }

        assertEquals(0, absentMarkingService.expireAndMarkAbsent());
        assertEquals("LIVE", sessionRepository.findBySessionId("SESS_ACTIVE").orElseThrow().getStatus());
        assertTrue(recordRepository.findBySessionId("SESS_ACTIVE").isEmpty());

        when(facultyServiceClient.getSubjectEligibilityInternal("SUB1"))
                .thenReturn(Optional.of(subjectEligibility("SUB1", "CSE", "5", "A", List.of())));
        when(studentServiceClient.getEligibleStudentsInternal(eq("CSE"), eq("5"), eq("A"), isNull()))
                .thenReturn(Optional.of(List.of(studentMap(30L, "CSE", "5", "A", "ACTIVE"))));

        attendanceService.closeSession(active.getSessionId(), 2L);
        assertEquals("CLOSED", sessionRepository.findBySessionId("SESS_ACTIVE").orElseThrow().getStatus());
        assertEquals(0, absentMarkingService.markAbsentForSession(sessionRepository.findBySessionId("SESS_ACTIVE").orElseThrow()));
        // Verify direct manual mark when absentMarkingService is wired
        recordRepository.deleteAll();
        AttendanceSessionEntity closed = sessionRepository.findBySessionId("SESS_ACTIVE").orElseThrow();
        assertEquals(1, absentMarkingService.markAbsentForSession(closed));
        assertEquals("ABSENT", recordRepository.findBySessionIdAndStudentUserId("SESS_ACTIVE", 30L).orElseThrow().getAttendanceStatus());
    }

    @Test
    void repeatedAndConcurrentExecutionsCreateNoDuplicates() throws Exception {
        ZonedDateTime past = ZonedDateTime.now(IST).minusHours(3);
        saveSession("SESS_CONC", "SUB_C", "LIVE",
                past.toLocalDate().toString(),
                past.format(DateTimeFormatter.ofPattern("HH:mm")),
                past.plusMinutes(30).format(DateTimeFormatter.ofPattern("HH:mm")));

        when(facultyServiceClient.getSubjectEligibilityInternal("SUB_C"))
                .thenReturn(Optional.of(subjectEligibility("SUB_C", "CSE", "5", "A", List.of())));
        when(studentServiceClient.getEligibleStudentsInternal(eq("CSE"), eq("5"), eq("A"), isNull()))
                .thenReturn(Optional.of(List.of(
                        studentMap(40L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(41L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(42L, "CSE", "5", "A", "ACTIVE")
                )));

        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                return absentMarkingService.expireAndMarkAbsent();
            }));
        }
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        go.countDown();
        int totalReturned = 0;
        for (Future<Integer> f : futures) {
            totalReturned += f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertEquals(3, recordRepository.findBySessionId("SESS_CONC").size());
        assertEquals(3, totalReturned);
        // Repeated run inserts 0
        assertEquals(0, absentMarkingService.expireAndMarkAbsent());
        // Simulated restart recovery inserts 0 duplicates
        absentMarkingService.resetCompletionCache();
        assertEquals(0, absentMarkingService.expireAndMarkAbsent());
        assertEquals(3, recordRepository.findBySessionId("SESS_CONC").size());
    }

    @Test
    void midnightCrossingSessionRespectsAsiaKolkataBoundaries() {
        AttendanceSessionEntity s = saveSession("SESS_MIDNIGHT", "SUB_M", "LIVE",
                "2026-12-24", "23:30", "00:30");

        ZonedDateTime beforeEnd = ZonedDateTime.of(2026, 12, 25, 0, 15, 0, 0, IST);
        ZonedDateTime atEnd = ZonedDateTime.of(2026, 12, 25, 0, 30, 0, 0, IST);
        ZonedDateTime afterEnd = ZonedDateTime.of(2026, 12, 25, 0, 31, 0, 0, IST);

        assertEquals(ZonedDateTime.of(2026, 12, 25, 0, 30, 0, 0, IST), s.calculateEndDateTime());
        assertFalse(s.isExpired(beforeEnd));
        assertTrue(s.isExpired(atEnd));
        assertTrue(s.isExpired(afterEnd));
    }

    @Test
    void rosterOutageDefersAndRecoversAfterRestart() {
        ZonedDateTime past = ZonedDateTime.now(IST).minusHours(1);
        ZonedDateTime pastStart = past.minusMinutes(30);
        saveSession("SESS_OUTAGE", "SUB_O", "LIVE",
                pastStart.toLocalDate().toString(),
                pastStart.format(DateTimeFormatter.ofPattern("HH:mm")),
                past.format(DateTimeFormatter.ofPattern("HH:mm")));

        when(facultyServiceClient.getSubjectEligibilityInternal("SUB_O"))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(subjectEligibility("SUB_O", "CSE", "5", "A", List.of())));
        when(studentServiceClient.getEligibleStudentsInternal(eq("CSE"), eq("5"), eq("A"), isNull()))
                .thenReturn(Optional.of(List.of(studentMap(50L, "CSE", "5", "A", "ACTIVE"))));

        // Tick 1: session closes, roster unavailable -> deferred (0 inserted, not marked complete)
        assertEquals(0, absentMarkingService.expireAndMarkAbsent());
        assertEquals("CLOSED", sessionRepository.findBySessionId("SESS_OUTAGE").orElseThrow().getStatus());
        assertTrue(recordRepository.findBySessionId("SESS_OUTAGE").isEmpty());

        // Tick 2 (or after restart): roster available -> recovery sweep marks ABSENT
        absentMarkingService.resetCompletionCache();
        assertEquals(1, absentMarkingService.expireAndMarkAbsent());
        assertEquals("ABSENT", recordRepository.findBySessionIdAndStudentUserId("SESS_OUTAGE", 50L).orElseThrow().getAttendanceStatus());
    }

    @Test
    void expiredSessionStillClosesWhenAutoAbsentMarkingIsDisabled() {
        ZonedDateTime pastEnd = ZonedDateTime.now(IST).minusMinutes(5);
        ZonedDateTime pastStart = pastEnd.minusMinutes(20);
        saveSession("SESS_EXP_DISABLED", "SUB_EXP", "LIVE",
                pastStart.toLocalDate().toString(),
                pastStart.format(DateTimeFormatter.ofPattern("HH:mm")),
                pastEnd.format(DateTimeFormatter.ofPattern("HH:mm")));

        AbsentMarkingService disabled = new AbsentMarkingService(
                sessionRepository, recordRepository, facultyServiceClient, studentServiceClient,
                transactionManager, false, 100, 24);
        assertEquals(0, disabled.expireAndMarkAbsent());
        assertEquals("CLOSED", sessionRepository.findBySessionId("SESS_EXP_DISABLED").orElseThrow().getStatus());
        assertTrue(recordRepository.findBySessionId("SESS_EXP_DISABLED").isEmpty());
    }

    @Test
    void partialBatchFailurePreservesCommittedBatchAndRetriesRemainder() {
        AttendanceSessionEntity s = saveSession("SESS_PARTIAL", "SUB_P", "CLOSED",
                "2026-12-24", "09:00", "10:00");

        when(facultyServiceClient.getSubjectEligibilityInternal("SUB_P"))
                .thenReturn(Optional.of(subjectEligibility("SUB_P", "CSE", "5", "A", List.of())));
        when(studentServiceClient.getEligibleStudentsInternal(eq("CSE"), eq("5"), eq("A"), isNull()))
                .thenReturn(Optional.of(List.of(
                        studentMap(60L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(61L, "CSE", "5", "A", "ACTIVE"),
                        studentMap(62L, "CSE", "5", "A", "ACTIVE")
                )));

        AtomicInteger saveAllCalls = new AtomicInteger();
        AttendanceRecordRepository delegatingRepo = mock(
                AttendanceRecordRepository.class,
                inv -> {
                    if ("saveAll".equals(inv.getMethod().getName()) && saveAllCalls.incrementAndGet() == 2) {
                        throw new RuntimeException("Simulated transient DB failure on batch 2");
                    }
                    return inv.getMethod().invoke(recordRepository, inv.getArguments());
                });

        AbsentMarkingService serviceWithSpy = new AbsentMarkingService(
                sessionRepository, delegatingRepo, facultyServiceClient, studentServiceClient,
                transactionManager, true, 2, 24);

        // Batch 1 (60, 61) commits; Batch 2 (62) fails -> returns -1
        assertEquals(-1, serviceWithSpy.markAbsentForSession(s));
        assertEquals(2, recordRepository.findBySessionId("SESS_PARTIAL").size());
        assertTrue(recordRepository.existsBySessionIdAndStudentUserId("SESS_PARTIAL", 60L));
        assertTrue(recordRepository.existsBySessionIdAndStudentUserId("SESS_PARTIAL", 61L));
        assertFalse(recordRepository.existsBySessionIdAndStudentUserId("SESS_PARTIAL", 62L));

        // Retry with healthy repo inserts only remaining student 62
        assertEquals(1, absentMarkingService.markAbsentForSession(s));
        assertEquals(3, recordRepository.findBySessionId("SESS_PARTIAL").size());
        assertEquals("ABSENT", recordRepository.findBySessionIdAndStudentUserId("SESS_PARTIAL", 62L).orElseThrow().getAttendanceStatus());
    }
}
