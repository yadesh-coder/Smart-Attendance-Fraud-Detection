package com.smartattendance.cloud.faculty;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * One-shot session lifecycle reconciliation when cloud-api starts or wakes from sleep.
 * Ensures overdue LIVE sessions close cleanly, missed SCHEDULED windows become MISSED_REVIEW
 * without marking students absent, and due SCHEDULED sessions activate immediately even when
 * periodic background scheduling (CLOUD_SCHEDULER_ENABLED=false) is disabled for Railway Free.
 * Generates zero recurring outbound traffic after boot.
 */
@Component
@ConditionalOnProperty(name = "cloud.scheduler.startup-reconcile", havingValue = "true", matchIfMissing = true)
public class SessionStartupReconciler {

    private static final Logger log = LoggerFactory.getLogger(SessionStartupReconciler.class);
    private final FacultyService facultyService;

    public SessionStartupReconciler(FacultyService facultyService) {
        this.facultyService = facultyService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        try {
            int markedAbsent = facultyService.reconcileAllOpenSessions();
            log.info("Startup session lifecycle reconciliation completed (absentMarked={}).", markedAbsent);
        } catch (Exception ex) {
            log.warn("Startup session lifecycle reconciliation skipped ({}).", ex.getClass().getSimpleName());
        }
    }
}
