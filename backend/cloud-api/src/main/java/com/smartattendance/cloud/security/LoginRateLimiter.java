package com.smartattendance.cloud.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class LoginRateLimiter {

    private static final int MAX_KEYS = 5_000;
    private final int maxAttempts;
    private final long windowMs;
    private final ConcurrentHashMap<String, Deque<Long>> attempts = new ConcurrentHashMap<>();

    public LoginRateLimiter(
            @Value("${cloud.rate-limit.login.max-attempts:10}") int maxAttempts,
            @Value("${cloud.rate-limit.login.window-seconds:300}") long windowSeconds
    ) {
        this.maxAttempts = Math.max(1, maxAttempts);
        this.windowMs = Math.max(10L, windowSeconds) * 1000L;
    }

    public boolean allow(String key) {
        long now = Instant.now().toEpochMilli();
        if (attempts.size() > MAX_KEYS) {
            attempts.clear();
        }
        Deque<Long> q = attempts.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            while (!q.isEmpty() && now - q.peekFirst() > windowMs) {
                q.pollFirst();
            }
            if (q.size() >= maxAttempts) {
                return false;
            }
            q.addLast(now);
            return true;
        }
    }

    public void reset(String key) {
        attempts.remove(key);
    }
}
