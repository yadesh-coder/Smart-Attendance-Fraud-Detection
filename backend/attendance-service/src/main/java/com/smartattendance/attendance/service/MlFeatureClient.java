package com.smartattendance.attendance.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Post-commit helper that idempotently triggers ML feature persistence after all
 * verification signals are complete. Uses bounded timeouts and safe retries on transient
 * I/O or 502/503/504 errors without ever blocking or rejecting attendance evaluation.
 */
@Component
public class MlFeatureClient {

    private static final Logger log = LoggerFactory.getLogger(MlFeatureClient.class);
    private static final Set<Integer> RETRYABLE_STATUSES = Set.of(502, 503, 504);

    private final RestTemplate restTemplate;
    private final String mlServiceUrl;
    private final int maxRetries;
    private final long retryBackoffMs;
    private final ConcurrentHashMap<String, Long> recentTriggers = new ConcurrentHashMap<>();

    public MlFeatureClient(String mlServiceUrl) {
        this(mlServiceUrl, 3000, 8000, 1, 250L);
    }

    public MlFeatureClient(String mlServiceUrl, int connectTimeoutMs, int readTimeoutMs) {
        this(mlServiceUrl, connectTimeoutMs, readTimeoutMs, 1, 250L);
    }

    @Autowired
    public MlFeatureClient(
            @Value("${ml.service.url:http://127.0.0.1:8090/api/ml}") String mlServiceUrl,
            @Value("${ml.service.connect-timeout-ms:3000}") int connectTimeoutMs,
            @Value("${ml.service.read-timeout-ms:8000}") int readTimeoutMs,
            @Value("${ml.service.max-retries:1}") int maxRetries,
            @Value("${ml.service.retry-backoff-ms:250}") long retryBackoffMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(500, connectTimeoutMs));
        factory.setReadTimeout(Math.max(1000, readTimeoutMs));
        this.restTemplate = new RestTemplate(factory);
        this.mlServiceUrl = mlServiceUrl != null ? mlServiceUrl.replaceAll("/+$", "") : "http://127.0.0.1:8090/api/ml";
        this.maxRetries = Math.max(0, Math.min(3, maxRetries));
        this.retryBackoffMs = Math.max(0L, retryBackoffMs);
    }

    public void triggerFeatureGeneration(String attemptId, String bearerToken) {
        if (attemptId == null || attemptId.isBlank()) {
            return;
        }
        long now = System.currentTimeMillis();
        Long prev = recentTriggers.putIfAbsent(attemptId, now);
        if (prev != null && (now - prev) < 15_000L) {
            return;
        }
        recentTriggers.put(attemptId, now);
        if (recentTriggers.size() > 1000) {
            recentTriggers.clear();
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearerToken != null && !bearerToken.isBlank()) {
            headers.set("Authorization", bearerToken.startsWith("Bearer ") ? bearerToken : "Bearer " + bearerToken);
        }
        HttpEntity<Map<String, String>> entity = new HttpEntity<>(Map.of("attemptId", attemptId), headers);

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                restTemplate.exchange(mlServiceUrl + "/features/generate", HttpMethod.POST, entity, Map.class);
                return;
            } catch (HttpServerErrorException ex) {
                int code = ex.getStatusCode().value();
                if (attempt < maxRetries && RETRYABLE_STATUSES.contains(code)) {
                    log.warn("ML feature generation HTTP {} on attempt {}/{} for attemptId={}; retrying.",
                            code, attempt + 1, maxRetries + 1, attemptId);
                    sleepBackoff(attempt);
                    continue;
                }
                log.warn("Non-blocking ML feature persistence skipped (HTTP {}) for attemptId={}", code, attemptId);
                return;
            } catch (HttpStatusCodeException ex) {
                log.warn("Non-blocking ML feature persistence rejected (HTTP {}) for attemptId={}; not retrying.",
                        ex.getStatusCode().value(), attemptId);
                return;
            } catch (ResourceAccessException ex) {
                String reason = classifyIoError(ex);
                if (attempt < maxRetries) {
                    log.warn("ML feature generation {} on attempt {}/{} for attemptId={}; retrying.",
                            reason, attempt + 1, maxRetries + 1, attemptId);
                    sleepBackoff(attempt);
                    continue;
                }
                log.warn("Non-blocking ML feature persistence skipped ({}) for attemptId={}", reason, attemptId);
                return;
            } catch (Exception ex) {
                log.warn("Non-blocking ML feature persistence skipped ({}) for attemptId={}",
                        ex.getClass().getSimpleName(), attemptId);
                return;
            }
        }
    }

    private String classifyIoError(ResourceAccessException ex) {
        Throwable cause = ex.getCause();
        if (cause instanceof SocketTimeoutException) {
            return "read timeout";
        }
        String msg = ex.getMessage() != null ? ex.getMessage().toLowerCase() : "";
        if (msg.contains("connect timed out")) return "connect timeout";
        if (msg.contains("read timed out")) return "read timeout";
        if (msg.contains("connection refused")) return "connection refused";
        return "I/O error (" + ex.getMessage() + ")";
    }

    private void sleepBackoff(int attempt) {
        if (retryBackoffMs <= 0) return;
        long delay = retryBackoffMs * (1L << attempt);
        long jitter = ThreadLocalRandom.current().nextLong(0, Math.max(1L, retryBackoffMs / 2));
        try {
            Thread.sleep(Math.min(delay + jitter, 2000L));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
