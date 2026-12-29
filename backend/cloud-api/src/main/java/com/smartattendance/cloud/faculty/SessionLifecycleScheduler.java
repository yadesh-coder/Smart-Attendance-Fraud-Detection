package com.smartattendance.cloud.faculty;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Authoritative backend scheduler reconciling SCHEDULED -> LIVE,
 * SCHEDULED (missed while offline) -> MISSED_REVIEW, and LIVE -> CLOSED transitions.
 * Gentle 15-second cadence keeps TiDB load minimal while request-time checks enforce
 * exact start/end boundaries immediately even between ticks.
 */
@Component
@ConditionalOnProperty(name = "cloud.scheduler.enabled", havingValue = "true", matchIfMissing = true)
public class SessionLifecycleScheduler {

    private static final Logger log = LoggerFactory.getLogger(SessionLifecycleScheduler.class);
    private final FacultyService facultyService;

    public SessionLifecycleScheduler(FacultyService facultyService) {
        this.facultyService = facultyService;
    }

    @Scheduled(fixedDelayString = "${cloud.scheduler.session-lifecycle-ms:15000}", initialDelayString = "10000")
    public void reconcileSessions() {
        try {
            facultyService.reconcileAllOpenSessions();
        } catch (Exception ex) {
            log.warn("Scheduled session lifecycle reconciliation skipped ({})", ex.getClass().getSimpleName());
        }
    }
}
