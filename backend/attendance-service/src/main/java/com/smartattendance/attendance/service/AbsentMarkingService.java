package com.smartattendance.attendance.service;

import com.smartattendance.attendance.entity.AttendanceRecordEntity;
import com.smartattendance.attendance.entity.AttendanceSessionEntity;
import com.smartattendance.attendance.repository.AttendanceRecordRepository;
import com.smartattendance.attendance.repository.AttendanceSessionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Safely and idempotently marks eligible students without an attendance record as ABSENT
 * when an attendance session expires or is manually closed.
 *
 * Eligibility source of truth: current enrollment at expiration/closure time, fetched via
 * authenticated internal endpoints (X-Service-Auth). If faculty-service has explicit ACTIVE
 * student_subject_assignments for the subject, only active students in that assignment set
 * are eligible; otherwise active students matching (department, semester, section) are eligible.
 *
 * Guarantees:
 * - Never overwrites PRESENT, REJECTED, SUSPICIOUS, PENDING, PENDING_REVIEW, or any existing row.
 * - Uses atomic conditional session close so concurrent scheduler runs don't double-close.
 * - Processes missing students in REQUIRES_NEW batches so partial failures leave committed
 *   batches intact and retry safely on the next execution.
 * - Never marks a session finalized if roster services are unavailable or a DB batch fails.
 */
@Service
public class AbsentMarkingService {

    private static final Logger log = LoggerFactory.getLogger(AbsentMarkingService.class);
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final int MAX_COMPLETED_CACHE_SIZE = 5000;

    private final AttendanceSessionRepository sessionRepository;
    private final AttendanceRecordRepository recordRepository;
    private final FacultyServiceClient facultyServiceClient;
    private final StudentServiceClient studentServiceClient;
    private final TransactionTemplate requiresNewTx;
    private final boolean autoMarkingEnabled;
    private final int batchSize;
    private final int recoveryLookbackHours;
    private final Set<String> completedAbsentSessions = ConcurrentHashMap.newKeySet();
    private final Set<String> inFlightAbsentSessions = ConcurrentHashMap.newKeySet();

    public AbsentMarkingService(
            AttendanceSessionRepository sessionRepository,
            AttendanceRecordRepository recordRepository,
            FacultyServiceClient facultyServiceClient,
            StudentServiceClient studentServiceClient,
            PlatformTransactionManager transactionManager,
            @Value("${absent.auto-marking.enabled:true}") boolean autoMarkingEnabled,
            @Value("${absent.marking.batch-size:100}") int batchSize,
            @Value("${absent.recovery.lookback-hours:24}") int recoveryLookbackHours) {
        this.sessionRepository = sessionRepository;
        this.recordRepository = recordRepository;
        this.facultyServiceClient = facultyServiceClient;
        this.studentServiceClient = studentServiceClient;
        this.requiresNewTx = new TransactionTemplate(transactionManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.autoMarkingEnabled = autoMarkingEnabled;
        this.batchSize = Math.max(1, batchSize);
        this.recoveryLookbackHours = Math.max(1, recoveryLookbackHours);
    }

    /**
     * Atomically closes expired active sessions and reconciles ABSENT records for both newly
     * expired sessions and recently closed sessions that were not yet finalized (e.g. after a
     * restart or transient roster/DB outage).
     */
    public int expireAndMarkAbsent() {
        ZonedDateTime nowIst = ZonedDateTime.now(IST);
        LocalDateTime nowLocal = LocalDateTime.now();
        int totalInserted = 0;
        Set<String> attemptedThisTick = new HashSet<>();

        // 1. Always close expired active sessions whose IST end datetime has passed,
        // even when automatic ABSENT marking is disabled via configuration.
        List<AttendanceSessionEntity> activeSessions =
                sessionRepository.findByStatusIn(Arrays.asList("LIVE", "ACTIVE", "CREATED"));
        for (AttendanceSessionEntity session : activeSessions) {
            if (session.isExpired(nowIst)) {
                Integer updated = requiresNewTx.execute(status ->
                        sessionRepository.closeSessionIfActive(session.getId(), nowLocal));
                if (updated != null && updated > 0) {
                    session.setStatus("CLOSED");
                    session.setUpdatedAt(nowLocal);
                    if (session.getSessionId() != null) {
                        attemptedThisTick.add(session.getSessionId());
                    }
                    if (autoMarkingEnabled) {
                        totalInserted += Math.max(0, markAbsentForSession(session));
                    }
                }
            }
        }

        if (!autoMarkingEnabled) {
            return 0;
        }

        // 2. Recovery sweep: retry recently CLOSED/EXPIRED sessions not yet marked complete.
        LocalDateTime lookbackCutoff = nowLocal.minusHours(recoveryLookbackHours);
        List<AttendanceSessionEntity> recentlyClosed =
                sessionRepository.findByStatusInAndUpdatedAtAfter(
                        Arrays.asList("CLOSED", "EXPIRED"), lookbackCutoff);
        for (AttendanceSessionEntity session : recentlyClosed) {
            String key = session.getSessionId();
            if (key != null && !attemptedThisTick.contains(key) && !completedAbsentSessions.contains(key)) {
                totalInserted += Math.max(0, markAbsentForSession(session));
            }
        }

        return totalInserted;
    }

    /**
     * Marks all eligible students without an existing record for the given closed/expired session
     * as ABSENT. Returns the count of newly inserted ABSENT rows, or -1 if deferred for retry
     * due to a roster service outage or partial database failure.
     */
    public int markAbsentForSession(AttendanceSessionEntity session) {
        if (session == null || session.getSessionId() == null || session.getSessionId().isBlank()) {
            return 0;
        }
        String status = session.getStatus() != null ? session.getStatus().trim().toUpperCase() : "";
        if (!"CLOSED".equals(status) && !"EXPIRED".equals(status)) {
            return 0;
        }

        String sessionId = session.getSessionId().trim();
        if (!inFlightAbsentSessions.add(sessionId)) {
            log.debug("Skipping concurrent ABSENT marking for session {}: already in progress.", sessionId);
            return 0;
        }
        try {
            return executeMarkAbsentForSession(session, sessionId);
        } finally {
            inFlightAbsentSessions.remove(sessionId);
        }
    }

    private int executeMarkAbsentForSession(AttendanceSessionEntity session, String sessionId) {
        Optional<List<Long>> eligibleOpt = resolveEligibleStudentIds(session);
        if (eligibleOpt.isEmpty()) {
            // Roster service unavailable; keep session unfinalized so next scheduler tick retries.
            log.warn("Deferring ABSENT marking for session {}: eligible roster unavailable.", sessionId);
            return -1;
        }

        List<Long> eligibleIds = eligibleOpt.get();
        if (eligibleIds.isEmpty()) {
            markSessionCompleted(sessionId);
            return 0;
        }

        Set<Long> existingStudentIds = loadExistingStudentIds(session);
        List<Long> missingStudentIds = eligibleIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .filter(id -> !existingStudentIds.contains(id))
                .sorted()
                .toList();

        if (missingStudentIds.isEmpty()) {
            markSessionCompleted(sessionId);
            return 0;
        }

        int insertedCount = 0;
        boolean allBatchesSucceeded = true;
        LocalDateTime markedAtIst = LocalDateTime.now(IST);

        for (int start = 0; start < missingStudentIds.size(); start += batchSize) {
            int end = Math.min(start + batchSize, missingStudentIds.size());
            List<Long> batch = missingStudentIds.subList(start, end);
            try {
                Integer batchInserted = requiresNewTx.execute(txStatus ->
                        insertAbsentBatch(sessionId, session.getId(), batch, markedAtIst));
                if (batchInserted != null) {
                    insertedCount += batchInserted;
                }
            } catch (DataIntegrityViolationException dupEx) {
                // Concurrent instance inserted at least one row in this batch; retry row-by-row.
                try {
                    insertedCount += insertAbsentIndividually(sessionId, session.getId(), batch, markedAtIst);
                } catch (Exception rowEx) {
                    log.error("Partial failure during row-level ABSENT fallback for session {}: {}", sessionId, rowEx.getMessage());
                    allBatchesSucceeded = false;
                }
            } catch (Exception ex) {
                log.error("Batch ABSENT insertion failed for session {} (batch {}-{}): {}",
                        sessionId, start, end, ex.getMessage());
                allBatchesSucceeded = false;
            }
        }

        if (allBatchesSucceeded) {
            markSessionCompleted(sessionId);
            return insertedCount;
        }
        return -1;
    }

    /** Clears in-memory completion tracking (used to simulate scheduler restarts in tests). */
    public void resetCompletionCache() {
        completedAbsentSessions.clear();
    }

    private Optional<List<Long>> resolveEligibleStudentIds(AttendanceSessionEntity session) {
        Optional<Map<String, Object>> subjectOpt = facultyServiceClient.getSubjectEligibilityInternal(session.getSubjectId());
        if (subjectOpt.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> subject = subjectOpt.get();
        List<Long> assignedIds = parseIdList(subject.get("assignedStudentUserIds"));

        Optional<List<Map<String, Object>>> studentsOpt;
        if (!assignedIds.isEmpty()) {
            // Explicit per-subject roster configured: verify each student is ACTIVE in student-service.
            studentsOpt = studentServiceClient.getEligibleStudentsInternal(null, null, null, assignedIds);
        } else {
            // Standard enrollment model: ACTIVE students matching (department, semester, section).
            String department = asTrimmedString(subject.get("department"));
            String semester = asTrimmedString(subject.get("semester"));
            String section = asTrimmedString(subject.get("section"));
            if (department.isBlank() || semester.isBlank() || section.isBlank()) {
                return Optional.of(List.of());
            }
            studentsOpt = studentServiceClient.getEligibleStudentsInternal(department, semester, section, null);
        }

        if (studentsOpt.isEmpty()) {
            return Optional.empty();
        }

        Set<Long> eligible = new TreeSet<>();
        Set<Long> assignedFilter = assignedIds.isEmpty() ? null : new HashSet<>(assignedIds);
        for (Map<String, Object> st : studentsOpt.get()) {
            if (st == null) continue;
            Object statusObj = st.get("status");
            if (statusObj != null && !"ACTIVE".equalsIgnoreCase(String.valueOf(statusObj).trim())) {
                continue;
            }
            Long userId = parseLong(st.get("userId"));
            if (userId == null) continue;
            if (assignedFilter != null && !assignedFilter.contains(userId)) {
                continue;
            }
            eligible.add(userId);
        }
        return Optional.of(new ArrayList<>(eligible));
    }

    private Set<Long> loadExistingStudentIds(AttendanceSessionEntity session) {
        Set<Long> existing = new HashSet<>();
        for (AttendanceRecordEntity r : recordRepository.findBySessionId(session.getSessionId())) {
            if (r.getStudentUserId() != null) {
                existing.add(r.getStudentUserId());
            }
        }
        if (session.getId() != null) {
            String numericId = String.valueOf(session.getId());
            if (!numericId.equals(session.getSessionId())) {
                for (AttendanceRecordEntity r : recordRepository.findBySessionId(numericId)) {
                    if (r.getStudentUserId() != null) {
                        existing.add(r.getStudentUserId());
                    }
                }
            }
        }
        return existing;
    }

    private int insertAbsentBatch(String sessionId, Long numericSessionId, List<Long> batch, LocalDateTime markedAtIst) {
        List<AttendanceRecordEntity> toInsert = new ArrayList<>(batch.size());
        String numericKey = numericSessionId != null ? String.valueOf(numericSessionId) : null;
        for (Long studentUserId : batch) {
            if (recordRepository.existsBySessionIdAndStudentUserId(sessionId, studentUserId)) {
                continue;
            }
            if (numericKey != null && !numericKey.equals(sessionId)
                    && recordRepository.existsBySessionIdAndStudentUserId(numericKey, studentUserId)) {
                continue;
            }
            toInsert.add(buildAbsentRecord(sessionId, studentUserId, markedAtIst));
        }
        if (toInsert.isEmpty()) {
            return 0;
        }
        recordRepository.saveAll(toInsert);
        recordRepository.flush();
        return toInsert.size();
    }

    private int insertAbsentIndividually(String sessionId, Long numericSessionId, List<Long> batch, LocalDateTime markedAtIst) {
        int inserted = 0;
        String numericKey = numericSessionId != null ? String.valueOf(numericSessionId) : null;
        for (Long studentUserId : batch) {
            try {
                Integer res = requiresNewTx.execute(txStatus -> {
                    if (recordRepository.existsBySessionIdAndStudentUserId(sessionId, studentUserId)) {
                        return 0;
                    }
                    if (numericKey != null && !numericKey.equals(sessionId)
                            && recordRepository.existsBySessionIdAndStudentUserId(numericKey, studentUserId)) {
                        return 0;
                    }
                    recordRepository.saveAndFlush(buildAbsentRecord(sessionId, studentUserId, markedAtIst));
                    return 1;
                });
                if (res != null) {
                    inserted += res;
                }
            } catch (DataIntegrityViolationException ignoredDuplicate) {
                // Another thread/instance already persisted a record for this (session, student).
            }
        }
        return inserted;
    }

    private AttendanceRecordEntity buildAbsentRecord(String sessionId, Long studentUserId, LocalDateTime markedAtIst) {
        AttendanceRecordEntity rec = new AttendanceRecordEntity(sessionId, studentUserId, null);
        rec.setAttendanceStatus("ABSENT");
        rec.setDecision("ABSENT");
        rec.setMarkedAt(markedAtIst);
        return rec;
    }

    private void markSessionCompleted(String sessionId) {
        if (completedAbsentSessions.size() >= MAX_COMPLETED_CACHE_SIZE) {
            completedAbsentSessions.clear();
        }
        completedAbsentSessions.add(sessionId);
    }

    private List<Long> parseIdList(Object obj) {
        if (!(obj instanceof Collection<?> col) || col.isEmpty()) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (Object item : col) {
            Long id = parseLong(item);
            if (id != null) {
                ids.add(id);
            }
        }
        return ids;
    }

    private Long parseLong(Object obj) {
        if (obj == null) return null;
        if (obj instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(String.valueOf(obj).trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String asTrimmedString(Object obj) {
        return obj == null ? "" : String.valueOf(obj).trim();
    }
}
