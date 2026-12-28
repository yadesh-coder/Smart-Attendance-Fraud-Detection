package com.smartattendance.cloud.audit;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Append-only audit repository targeting prod_attendance_faculty_db.admin_activities.
 * app_rw_user has SELECT, INSERT only on this table (enforced at DB level).
 */
@Repository
public class AuditLogRepository {

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;

    public AuditLogRepository(JdbcTemplate jdbc, CloudSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    public void append(
            Long actorUserId,
            String actorEmail,
            String actorRole,
            String actionType,
            String entityType,
            String entityId,
            String description
    ) {
        String sql = "INSERT INTO " + schemas.resolve("attendance_faculty_db") + ".admin_activities " +
                "(actor_user_id, actor_email, actor_role, action_type, entity_type, entity_id, description, created_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
        String safeDesc = description == null ? "" : (description.length() > 500 ? description.substring(0, 500) : description);
        jdbc.update(
                sql,
                actorUserId,
                actorEmail == null ? "system" : actorEmail,
                actorRole == null ? "SYSTEM" : actorRole,
                actionType,
                entityType,
                entityId,
                safeDesc,
                TimeUtils.nowUtcTimestamp()
        );
    }
}
