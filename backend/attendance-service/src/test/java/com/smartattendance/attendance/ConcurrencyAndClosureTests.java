package com.smartattendance.attendance;

import com.smartattendance.attendance.dto.AttendanceSessionResponse;
import com.smartattendance.attendance.dto.QrValidationResponse;
import com.smartattendance.attendance.dto.VerifyCodeRequest;
import com.smartattendance.attendance.entity.AttendanceRecordEntity;
import com.smartattendance.attendance.entity.AttendanceSessionEntity;
import com.smartattendance.attendance.exception.AttendanceException;
import com.smartattendance.attendance.repository.AttendanceRecordRepository;
import com.smartattendance.attendance.repository.AttendanceSessionRepository;
import com.smartattendance.attendance.repository.AttendanceVerificationAttemptRepository;
import com.smartattendance.attendance.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class ConcurrencyAndClosureTests {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Autowired
    private AttendanceService attendanceService;

    @Autowired
    private AttendanceSessionRepository sessionRepository;

    @Autowired
    private AttendanceRecordRepository recordRepository;

    @Autowired
    private AttendanceVerificationAttemptRepository attemptRepository;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager txManager;

    @MockBean
    private FacultyServiceClient facultyServiceClient;

    @MockBean
    private StudentServiceClient studentServiceClient;

    @MockBean
    private FraudServiceClient fraudServiceClient;

    @MockBean
    private AbsentMarkingService absentMarkingService;

    private AttendanceSessionEntity liveSession;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAll();
        attemptRepository.deleteAll();
        sessionRepository.deleteAll();

        ZonedDateTime nowIst = ZonedDateTime.now(IST);
        ZonedDateTime endIst = nowIst.plusMinutes(45);
        liveSession = new AttendanceSessionEntity(
                "SES_CON_1", 20L, "SUB_CON", "Concurrency 101",
                nowIst.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")),
                nowIst.format(DateTimeFormatter.ofPattern("HH:mm")),
                endIst.format(DateTimeFormatter.ofPattern("HH:mm")),
                "hash_con_1"
        );
        liveSession.setSubjectCode("CS601");
        liveSession.setAttendanceCode("654321");
        liveSession.setStatus("LIVE");
        liveSession.setQrIssuedAt(nowIst.toLocalDateTime());
        liveSession.setQrExpiresAt(endIst.toLocalDateTime());
        liveSession = sessionRepository.saveAndFlush(liveSession);

        Mockito.when(facultyServiceClient.getSubjectDetails(anyString(), anyString()))
                .thenReturn(Map.of("subjectId", "SUB_CON", "department", "IT", "semester", "5", "section", "A"));
        Mockito.when(facultyServiceClient.checkStudentSubjectAssignment(anyString(), anyLong(), anyString()))
                .thenReturn(true);
        Mockito.when(studentServiceClient.getStudentProfile(anyString()))
                .thenReturn(Map.of("department", "IT", "semester", "5", "section", "A", "status", "ACTIVE"));
        Mockito.when(fraudServiceClient.evaluateFraud(anyMap(), anyString()))
                .thenReturn(Map.of("decision", "PENDING", "riskLevel", "LOW"));
    }

    @Test
    void concurrentSessionCloseExecutesAbsentMarkingExactlyOnce() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(3);
        List<Future<AttendanceSessionResponse>> futures = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return attendanceService.closeSession("SES_CON_1", 20L);
            }));
        }
        start.countDown();
        for (Future<AttendanceSessionResponse> f : futures) {
            AttendanceSessionResponse res = f.get(10, TimeUnit.SECONDS);
            assertEquals("CLOSED", res.getStatus());
        }
        pool.shutdownNow();

        // Only ONE thread wins closeSessionIfActive() -> ABSENT marking invoked strictly ONCE!
        Mockito.verify(absentMarkingService, Mockito.times(1)).markAbsentForSession(any());
    }

    @Test
    void concurrentDuplicateStudentSubmissionsCreateSingleRecordAndReturn409() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(5);
        AtomicInteger ok = new AtomicInteger();
        AtomicInteger conflicts = new AtomicInteger();
        AtomicInteger other = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            futures.add(pool.submit(() -> {
                try {
                    start.await();
                    VerifyCodeRequest req = new VerifyCodeRequest();
                    req.setAttendanceCode("654321");
                    QrValidationResponse resp = attendanceService.verifyCode(req, 501L, "Bearer test");
                    if (resp != null && resp.getAttemptId() != null) {
                        ok.incrementAndGet();
                    }
                } catch (AttendanceException ex) {
                    if (ex.getStatus() == HttpStatus.CONFLICT) {
                        conflicts.incrementAndGet();
                    } else {
                        other.incrementAndGet();
                    }
                } catch (Exception ex) {
                    other.incrementAndGet();
                }
            }));
        }
        start.countDown();
        for (Future<?> f : futures) {
            f.get(10, TimeUnit.SECONDS);
        }
        pool.shutdownNow();

        assertEquals(1, ok.get(), "Exactly one duplicate submit must succeed");
        assertEquals(4, conflicts.get(), "Remaining four must fail cleanly with HTTP 409");
        assertEquals(0, other.get(), "Zero unhandled exceptions allowed");
        assertEquals(1, recordRepository.findBySessionId("SES_CON_1").size());
    }

    @Test
    void submissionIsRejectedIfSessionClosesBetweenLookupAndPersist() {
        // Simulate session closing right during the remote HTTP eligibility check!
        Mockito.when(facultyServiceClient.getSubjectDetails(anyString(), anyString())).thenAnswer(inv -> {
            new org.springframework.transaction.support.TransactionTemplate(txManager)
                    .executeWithoutResult(s -> sessionRepository.closeSessionIfActive(liveSession.getId(), LocalDateTime.now()));
            return Map.of("subjectId", "SUB_CON", "department", "IT", "semester", "5", "section", "A");
        });

        VerifyCodeRequest req = new VerifyCodeRequest();
        req.setAttendanceCode("654321");
        AttendanceException ex = assertThrows(AttendanceException.class,
                () -> attendanceService.verifyCode(req, 502L, "Bearer test"));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getStatus());
        assertEquals(0, recordRepository.findBySessionId("SES_CON_1").size());
    }
}
