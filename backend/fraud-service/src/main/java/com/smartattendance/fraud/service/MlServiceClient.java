package com.smartattendance.fraud.service;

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
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Timeout-guarded, bounded-retry client for the Python ML IsolationForest prediction endpoint.
 * Never throws; returns Optional.empty() when ML is unavailable, timed out, or malformed so
 * deterministic fraud rules remain authoritative without fabricating a SAFE ML result.
 */
@Component
public class MlServiceClient {

    private static final Logger log = LoggerFactory.getLogger(MlServiceClient.class);
    private static final Set<String> VALID_LABELS = Set.of("NORMAL", "ANOMALOUS");
    private static final Set<Integer> RETRYABLE_STATUSES = Set.of(502, 503, 504);

    public record MlPrediction(double anomalyScore, String anomalyLabel) {}

    private final RestTemplate restTemplate;
    private final String mlServiceUrl;
    private final int maxRetries;
    private final long retryBackoffMs;

    public MlServiceClient(String mlServiceUrl) {
        this(mlServiceUrl, 3000, 8000, 1, 250L);
    }

    @Autowired
    public MlServiceClient(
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

    @SuppressWarnings("unchecked")
    public Optional<MlPrediction> predict(String attemptId, Map<String, Object> features, String bearerToken) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearerToken != null && !bearerToken.isBlank()) {
            headers.set("Authorization", bearerToken.startsWith("Bearer ") ? bearerToken : "Bearer " + bearerToken);
        }

        Map<String, Object> payload = new HashMap<>();
        if (attemptId != null && !attemptId.isBlank()) {
            payload.put("attemptId", attemptId);
        }
        payload.put("features", features);
        HttpEntity<Map<String, Object>> entity = new HttpEntity<>(payload, headers);

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                ResponseEntity<Map> response = restTemplate.exchange(
                        mlServiceUrl + "/predict",
                        HttpMethod.POST,
                        entity,
                        Map.class
                );

                if (!response.getStatusCode().is2xxSuccessful() || response.getBody() == null) {
                    log.warn("ML prediction returned non-2xx/empty response (HTTP {}) for attemptId={}",
                            response.getStatusCode(), attemptId);
                    return Optional.empty();
                }

                Map<String, Object> body = (Map<String, Object>) response.getBody();
                String modelStatus = body.get("modelStatus") != null
                        ? String.valueOf(body.get("modelStatus")).trim().toUpperCase() : "";
                String label = body.get("anomalyLabel") != null
                        ? String.valueOf(body.get("anomalyLabel")).trim().toUpperCase() : "";
                Object scoreObj = body.get("anomalyScore");

                if (!"LOADED".equals(modelStatus) || !VALID_LABELS.contains(label) || !(scoreObj instanceof Number)) {
                    log.warn("ML prediction unusable payload (modelStatus={}, label={}) for attemptId={}",
                            modelStatus, label, attemptId);
                    return Optional.empty();
                }

                double score = ((Number) scoreObj).doubleValue();
                if (!Double.isFinite(score)) {
                    log.warn("ML prediction returned non-finite score for attemptId={}", attemptId);
                    return Optional.empty();
                }

                return Optional.of(new MlPrediction(score, label));
            } catch (HttpServerErrorException ex) {
                int code = ex.getStatusCode().value();
                if (attempt < maxRetries && RETRYABLE_STATUSES.contains(code)) {
                    log.warn("ML prediction HTTP {} on attempt {}/{} for attemptId={}; retrying.",
                            code, attempt + 1, maxRetries + 1, attemptId);
                    sleepBackoff(attempt);
                    continue;
                }
                log.warn("ML prediction failed with HTTP {} for attemptId={}; deterministic rules used.",
                        code, attemptId);
                return Optional.empty();
            } catch (HttpStatusCodeException ex) {
                log.warn("ML prediction rejected with HTTP {} for attemptId={}; not retrying.",
                        ex.getStatusCode().value(), attemptId);
                return Optional.empty();
            } catch (ResourceAccessException ex) {
                String reason = classifyIoError(ex);
                if (attempt < maxRetries) {
                    log.warn("ML prediction {} on attempt {}/{} for attemptId={}; retrying.",
                            reason, attempt + 1, maxRetries + 1, attemptId);
                    sleepBackoff(attempt);
                    continue;
                }
                log.warn("ML prediction {} after {} attempt(s) for attemptId={}; deterministic rules used.",
                        reason, attempt + 1, attemptId);
                return Optional.empty();
            } catch (Exception ex) {
                log.warn("ML prediction unexpected failure ({}) for attemptId={}; deterministic rules used.",
                        ex.getClass().getSimpleName(), attemptId);
                return Optional.empty();
            }
        }
        return Optional.empty();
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
