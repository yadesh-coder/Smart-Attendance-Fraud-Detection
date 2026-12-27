package com.smartattendance.demo.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded single-instance sliding-window login rate limiter.
 * Hard-capped at 1000 keys to prevent memory growth inside a 512 MB container.
 */
@Component
public class LoginRateLimiter {

    private static final int MAX_TRACKED_KEYS = 1000;

    private final int maxAttempts;
    private final long windowSeconds;
    private final ConcurrentHashMap<String, Deque<Long>> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(
            @Value("${demo.rate-limit.login.max-attempts:10}") int maxAttempts,
            @Value("${demo.rate-limit.login.window-seconds:300}") long windowSeconds
    ) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.windowSeconds = Math.max(10, windowSeconds);
    }

    public synchronized boolean allow(String key) {
        long now = Instant.now().getEpochSecond();
        long cutoff = now - windowSeconds;
        pruneIfNeeded(cutoff);

        Deque<Long> q = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!q.isEmpty() && q.peekFirst() < cutoff) {
            q.pollFirst();
        }
        if (q.size() >= maxAttempts) {
            return false;
        }
        q.addLast(now);
        return true;
    }

    public synchronized void reset(String key) {
        attempts.remove(key);
    }

    private void pruneIfNeeded(long cutoff) {
        if (attempts.size() < MAX_TRACKED_KEYS) {
            return;
        }
        Iterator<Map.Entry<String, Deque<Long>>> it = attempts.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Deque<Long>> e = it.next();
            Deque<Long> q = e.getValue();
            while (!q.isEmpty() && q.peekFirst() < cutoff) {
                q.pollFirst();
            }
            if (q.isEmpty()) {
                it.remove();
            }
        }
        if (attempts.size() >= MAX_TRACKED_KEYS) {
            attempts.clear();
        }
    }
}
