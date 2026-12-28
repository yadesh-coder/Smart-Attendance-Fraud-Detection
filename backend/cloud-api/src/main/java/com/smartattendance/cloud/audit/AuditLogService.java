package com.smartattendance.cloud.audit;

import com.smartattendance.cloud.security.CloudUserPrincipal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuditLogService {

    private final AuditLogRepository repository;

    public AuditLogService(AuditLogRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void record(
            CloudUserPrincipal actor,
            String actionType,
            String entityType,
            String entityId,
            String description
    ) {
        repository.append(
                actor != null ? actor.userId() : null,
                actor != null ? actor.email() : "system",
                actor != null ? actor.role() : "SYSTEM",
                actionType,
                entityType,
                entityId,
                description
        );
    }
}
