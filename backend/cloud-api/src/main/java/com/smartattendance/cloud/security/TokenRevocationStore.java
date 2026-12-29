package com.smartattendance.cloud.security;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.config.CloudSchemaProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Durable revocation store for explicitly logged-out JWT IDs (jti).
 * Persists ONLY SHA-256 hashes of jti values in attendance_auth_db.revoked_tokens
 * (never stores raw JWT tokens) so revocations survive backend restarts.
 * Password changes and account deactivations are additionally invalidated
 * across restarts via live pwdVer and account_status verification against TiDB.
 *
 * If the V3 revoked_tokens table has not been applied to a target database yet,
 * gracefully falls back to bounded in-memory revocation with a single WARN log.
 */
@Component
public class TokenRevocationStore {

    private static final Logger log = LoggerFactory.getLogger(TokenRevocationStore.class);
    private static final int MAX_ENTRIES = 10_000;
    private static final long DB_PRUNE_INTERVAL_MS = 60_000L;

    private final JdbcTemplate jdbc;
    private final CloudSchemaProperties schemas;
    private final ConcurrentHashMap<String, Long> revokedExpiryEpochMs = new ConcurrentHashMap<>();
    private final AtomicBoolean warnedTableUnavailable = new AtomicBoolean(false);
    private final AtomicLong lastDbPruneMs = new AtomicLong(0L);

    @Autowired
    public TokenRevocationStore(JdbcTemplate jdbc, CloudSchemaProperties schemas) {
        this.jdbc = jdbc;
        this.schemas = schemas;
    }

    public void revoke(String jti, Instant expiresAt) {
        revoke(jti, expiresAt, null);
    }

    public void revoke(String jti, Instant expiresAt, Long userId) {
        if (jti == null || jti.isBlank()) return;
        pruneExpiredMemory();
        String jtiHash = hashJti(jti);
        Instant effectiveExpiry = expiresAt != null ? expiresAt : Instant.now().plusSeconds(3600L);
        long expMs = effectiveExpiry.toEpochMilli();

        if (revokedExpiryEpochMs.size() >= MAX_ENTRIES) {
            revokedExpiryEpochMs.clear();
        }
        revokedExpiryEpochMs.put(jtiHash, expMs);

        if (jdbc == null || schemas == null) {
            return;
        }
        String table = tableName();
        Timestamp now = TimeUtils.nowUtcTimestamp();
        Timestamp expTs = Timestamp.from(effectiveExpiry);
        try {
            jdbc.update(
                    "INSERT INTO " + table + " (jti_hash, user_id, expires_at, revoked_at) VALUES (?, ?, ?, ?)",
                    jtiHash, userId, expTs, now
            );
            warnedTableUnavailable.set(false);
            maybePruneExpiredDb(table, now);
        } catch (DuplicateKeyException ignored) {
            // Idempotent: token jti hash is already persisted as revoked.
            warnedTableUnavailable.set(false);
        } catch (DataAccessException ex) {
            if (warnedTableUnavailable.compareAndSet(false, true)) {
                log.warn("revoked_tokens table unavailable; falling back to in-memory revocation until V3 migration is applied ({})",
                        ex.getClass().getSimpleName());
            }
        }
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) return false;
        String jtiHash = hashJti(jti);
        long nowMs = System.currentTimeMillis();

        Long cachedExpMs = revokedExpiryEpochMs.get(jtiHash);
        if (cachedExpMs != null) {
            if (cachedExpMs < nowMs) {
                revokedExpiryEpochMs.remove(jtiHash);
                return false;
            }
            return true;
        }

        if (jdbc == null || schemas == null) {
            return false;
        }
        try {
            List<Timestamp> rows = jdbc.queryForList(
                    "SELECT expires_at FROM " + tableName() + " WHERE jti_hash = ? LIMIT 1",
                    Timestamp.class,
                    jtiHash
            );
            warnedTableUnavailable.set(false);
            if (rows.isEmpty() || rows.get(0) == null) {
                return false;
            }
            long dbExpMs = rows.get(0).toInstant().toEpochMilli();
            if (dbExpMs < nowMs) {
                return false;
            }
            if (revokedExpiryEpochMs.size() >= MAX_ENTRIES) {
                pruneExpiredMemory();
            }
            if (revokedExpiryEpochMs.size() < MAX_ENTRIES) {
                revokedExpiryEpochMs.put(jtiHash, dbExpMs);
            }
            return true;
        } catch (DataAccessException ex) {
            if (warnedTableUnavailable.compareAndSet(false, true)) {
                log.warn("revoked_tokens lookup unavailable; falling back to in-memory revocation until V3 migration is applied ({})",
                        ex.getClass().getSimpleName());
            }
            return false;
        }
    }

    static String hashJti(String jti) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(jti.trim().getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable.", e);
        }
    }

    private String tableName() {
        return schemas.resolve("attendance_auth_db") + ".revoked_tokens";
    }

    private void pruneExpiredMemory() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : revokedExpiryEpochMs.entrySet()) {
            if (e.getValue() < now) {
                revokedExpiryEpochMs.remove(e.getKey());
            }
        }
    }

    private void maybePruneExpiredDb(String table, Timestamp now) {
        long nowMs = System.currentTimeMillis();
        long prev = lastDbPruneMs.get();
        if (nowMs - prev < DB_PRUNE_INTERVAL_MS) {
            return;
        }
        if (!lastDbPruneMs.compareAndSet(prev, nowMs)) {
            return;
        }
        try {
            jdbc.update("DELETE FROM " + table + " WHERE expires_at < ?", now);
        } catch (DataAccessException ex) {
            log.debug("Skipped pruning expired revoked_tokens ({})", ex.getClass().getSimpleName());
        }
    }
}
