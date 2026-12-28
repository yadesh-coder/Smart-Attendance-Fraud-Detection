package com.smartattendance.cloud.security;

import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded in-memory revocation list for explicitly logged-out JWT IDs (jti).
 * Password changes and account deactivations are additionally invalidated
 * across restarts via live pwdVer and account_status verification against TiDB.
 */
@Component
public class TokenRevocationStore {

    private static final int MAX_ENTRIES = 10_000;
    private final ConcurrentHashMap<String, Long> revokedExpiryEpochMs = new ConcurrentHashMap<>();

    public void revoke(String jti, Instant expiresAt) {
        if (jti == null || jti.isBlank()) return;
        pruneExpired();
        long expMs = expiresAt != null ? expiresAt.toEpochMilli() : (System.currentTimeMillis() + 3600_000L);
        if (revokedExpiryEpochMs.size() >= MAX_ENTRIES) {
            revokedExpiryEpochMs.clear();
        }
        revokedExpiryEpochMs.put(jti, expMs);
    }

    public boolean isRevoked(String jti) {
        if (jti == null || jti.isBlank()) return false;
        Long expMs = revokedExpiryEpochMs.get(jti);
        if (expMs == null) return false;
        if (expMs < System.currentTimeMillis()) {
            revokedExpiryEpochMs.remove(jti);
            return false;
        }
        return true;
    }

    private void pruneExpired() {
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : revokedExpiryEpochMs.entrySet()) {
            if (e.getValue() < now) {
                revokedExpiryEpochMs.remove(e.getKey());
            }
        }
    }
}
