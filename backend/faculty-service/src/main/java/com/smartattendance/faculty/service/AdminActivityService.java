package com.smartattendance.faculty.service;

import com.smartattendance.faculty.entity.AdminActivityEntity;
import com.smartattendance.faculty.exception.FacultyException;
import com.smartattendance.faculty.repository.AdminActivityRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class AdminActivityService {

    private static final Logger log = LoggerFactory.getLogger(AdminActivityService.class);
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AdminActivityRepository activityRepository;

    public AdminActivityService(AdminActivityRepository activityRepository) {
        this.activityRepository = activityRepository;
    }

    @Transactional
    public void recordCurrentActorActivity(String actionType, String entityType, String entityId, String description) {
        Long actorUserId = null;
        String actorEmail = "system";
        String actorRole = "SYSTEM";

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
            actorEmail = String.valueOf(auth.getPrincipal());
            if (auth.getDetails() instanceof Map<?, ?> details) {
                Object uid = details.get("userId");
                if (uid instanceof Number n) {
                    actorUserId = n.longValue();
                } else if (uid instanceof String s && !s.isBlank()) {
                    try {
                        actorUserId = Long.parseLong(s);
                    } catch (NumberFormatException ignored) {}
                }
            }
            for (GrantedAuthority ga : auth.getAuthorities()) {
                String role = ga.getAuthority();
                if (role != null && role.startsWith("ROLE_")) {
                    actorRole = role.substring(5);
                    break;
                }
            }
        }

        recordActivity(actorUserId, actorEmail, actorRole, actionType, entityType, entityId, description);
    }

    @Transactional
    public void recordActivity(Long actorUserId, String actorEmail, String actorRole,
                               String actionType, String entityType, String entityId, String description) {
        if (actionType == null || actionType.isBlank() || entityType == null || entityType.isBlank()) {
            return;
        }
        String safeDesc = sanitizeDescription(description);
        String safeEntityId = entityId != null ? entityId.substring(0, Math.min(120, entityId.length())) : null;
        try {
            activityRepository.save(new AdminActivityEntity(
                    actorUserId,
                    actorEmail != null && !actorEmail.isBlank() ? actorEmail : "system",
                    actorRole != null && !actorRole.isBlank() ? actorRole : "SYSTEM",
                    actionType.trim().toUpperCase(),
                    entityType.trim().toUpperCase(),
                    safeEntityId,
                    safeDesc
            ));
        } catch (Exception ex) {
            log.warn("Failed to persist admin activity action={} entity={}: {}", actionType, entityType, ex.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public List<Map<String, Object>> getRecentActivities(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        try {
            List<AdminActivityEntity> rows = activityRepository.findAllByOrderByCreatedAtDescIdDesc(
                    PageRequest.of(safePage, safeSize)
            );
            List<Map<String, Object>> result = new ArrayList<>(rows.size());
            for (AdminActivityEntity row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", String.valueOf(row.getId()));
                m.put("action", humanizeAction(row.getActionType()));
                m.put("actionType", row.getActionType());
                m.put("target", row.getDescription());
                m.put("description", row.getDescription());
                m.put("entityType", row.getEntityType());
                m.put("entityId", row.getEntityId());
                m.put("actorUserId", row.getActorUserId());
                m.put("actorEmail", row.getActorEmail());
                m.put("actorRole", row.getActorRole());
                String createdStr = row.getCreatedAt() != null ? row.getCreatedAt().toString() : null;
                m.put("createdAt", createdStr);
                m.put("timestamp", row.getCreatedAt() != null ? row.getCreatedAt().format(TS_FMT) : "");
                result.add(m);
            }
            return result;
        } catch (Exception ex) {
            log.error("Unable to read admin_activities table: {}", ex.getMessage());
            throw new FacultyException("Admin activity history is currently unavailable.", HttpStatus.SERVICE_UNAVAILABLE);
        }
    }

    private String sanitizeDescription(String raw) {
        if (raw == null || raw.isBlank()) {
            return "Administrative action recorded.";
        }
        String trimmed = raw.replaceAll("[\\r\\n]+", " ").trim();
        return trimmed.length() > 500 ? trimmed.substring(0, 500) : trimmed;
    }

    private String humanizeAction(String actionType) {
        if (actionType == null || actionType.isBlank()) {
            return "System Update";
        }
        String[] parts = actionType.toLowerCase().split("_");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0))).append(p.substring(1));
        }
        return sb.toString();
    }
}
