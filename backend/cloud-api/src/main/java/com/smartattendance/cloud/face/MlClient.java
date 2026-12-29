package com.smartattendance.cloud.face;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.common.CorrelationIdFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Lightweight JDK HttpClient wrapper for authenticated cloud-ml calls.
 * Includes timeouts, bounded concurrency, simple circuit breaker,
 * strict response/embedding validation, and zero sensitive logging.
 */
@Component
public class MlClient {

    private static final Logger log = LoggerFactory.getLogger(MlClient.class);
    private static final int EXPECTED_DIM = 512;
    private static final int CB_FAILURE_THRESHOLD = 3;
    private static final long CB_OPEN_DURATION_MS = 20_000L;

    public record EmbeddingResult(
            boolean available,
            String status,
            int facesDetected,
            List<Double> embedding,
            String frameId,
            String message
    ) {}

    public record PredictResult(
            boolean available,
            Double anomalyScore,
            String anomalyLabel,
            String modelStatus
    ) {}

    public record MlReadiness(
            String status,
            boolean faceReady,
            boolean anomalyReady
    ) {}

    private static final long READINESS_CACHE_MS = 30_000L;
    private volatile MlReadiness cachedReadiness = null;
    private volatile long cachedReadinessAtMs = 0L;

    private final MlClientProperties props;
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Semaphore semaphore;
    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicLong circuitOpenUntilMs = new AtomicLong(0L);

    public MlClient(MlClientProperties props) {
        this.props = props;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(props.getConnectTimeoutMs()))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.semaphore = new Semaphore(props.getMaxConcurrent());
    }

    public boolean isEnabled() {
        return props.isConfiguredAndEnabled();
    }

    /** On-demand cached readiness probe (30s TTL; zero background keep-alive traffic). */
    public MlReadiness checkReadiness() {
        if (!props.isEnabled()) {
            return new MlReadiness(props.getBaseUrl().isEmpty() ? "NOT_CONFIGURED" : "DISABLED", false, false);
        }
        if (!props.isConfiguredAndEnabled()) {
            return new MlReadiness("NOT_CONFIGURED", false, false);
        }
        long now = System.currentTimeMillis();
        MlReadiness cached = cachedReadiness;
        if (cached != null && (now - cachedReadinessAtMs) < READINESS_CACHE_MS) {
            return cached;
        }
        MlReadiness fresh;
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(props.getBaseUrl() + "/api/ml/ready"))
                    .timeout(Duration.ofMillis(props.getReadyTimeoutMs()))
                    .GET()
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200 || resp.statusCode() == 503) {
                JsonNode node = mapper.readTree(resp.body());
                boolean faceReady = node.path("faceModelsLoaded").asBoolean(false);
                boolean anomalyReady = node.path("anomalyModelLoaded").asBoolean(false);
                boolean ready = resp.statusCode() == 200 && faceReady && anomalyReady;
                fresh = new MlReadiness(ready ? "READY" : "MODEL_NOT_LOADED", faceReady, anomalyReady);
            } else {
                fresh = new MlReadiness("UNAVAILABLE", false, false);
            }
        } catch (java.net.http.HttpTimeoutException te) {
            fresh = new MlReadiness("TIMEOUT", false, false);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            fresh = new MlReadiness("UNAVAILABLE", false, false);
        } catch (Exception ex) {
            fresh = new MlReadiness("UNAVAILABLE", false, false);
        }
        cachedReadiness = fresh;
        cachedReadinessAtMs = now;
        return fresh;
    }

    public EmbeddingResult extractEmbedding(String base64Image) {
        if (!props.isConfiguredAndEnabled()) {
            return new EmbeddingResult(false, "SERVICE_UNAVAILABLE", 0, null, null,
                    "ML face recognition service is not configured.");
        }
        if (System.currentTimeMillis() < circuitOpenUntilMs.get()) {
            return new EmbeddingResult(false, "SERVICE_UNAVAILABLE", 0, null, null,
                    "ML face recognition service circuit breaker is temporarily open. Please retry shortly.");
        }
        if (!semaphore.tryAcquire()) {
            return new EmbeddingResult(false, "SERVICE_UNAVAILABLE", 0, null, null,
                    "ML face recognition service is busy. Please retry.");
        }
        try {
            String json = mapper.writeValueAsString(Map.of("image", base64Image));
            HttpRequest.Builder rb = HttpRequest.newBuilder()
                    .uri(URI.create(props.getBaseUrl() + "/api/ml/face/embedding"))
                    .timeout(Duration.ofMillis(props.getReadTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("X-Service-Secret", props.getInternalSecret())
                    .POST(HttpRequest.BodyPublishers.ofString(json));
            String reqId = MDC.get(CorrelationIdFilter.MDC_KEY);
            if (reqId != null && !reqId.isBlank()) rb.header("X-Request-Id", reqId);

            HttpResponse<String> resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            int code = resp.statusCode();
            if (code == 401 || code == 403 || code >= 500) {
                recordFailure();
                log.warn("ML embedding endpoint returned HTTP {}", code);
                return new EmbeddingResult(false, "SERVICE_UNAVAILABLE", 0, null, null,
                        "ML face recognition service is currently unavailable.");
            }
            if (code < 200 || code >= 300) {
                return new EmbeddingResult(true, "FACE_INVALID", 0, null, null,
                        "Face image rejected by inference service.");
            }

            recordSuccess();
            JsonNode node = mapper.readTree(resp.body());
            String status = node.path("status").asText("FACE_INVALID");
            int faces = node.path("facesDetected").asInt(0);
            String frameId = node.hasNonNull("frameId") ? node.get("frameId").asText() : null;
            String message = node.path("message").asText("Face inference completed.");

            if (!"OK".equalsIgnoreCase(status) || !node.path("verified").asBoolean(false)) {
                return new EmbeddingResult(true, status, faces, null, frameId, message);
            }

            JsonNode embNode = node.get("embedding");
            if (embNode == null || !embNode.isArray() || embNode.size() != EXPECTED_DIM) {
                return new EmbeddingResult(false, "INVALID_EMBEDDING", faces, null, frameId,
                        "Inference service returned an invalid embedding dimension.");
            }
            List<Double> embedding = new ArrayList<>(EXPECTED_DIM);
            double sqSum = 0.0;
            for (JsonNode v : embNode) {
                if (!v.isNumber()) {
                    return new EmbeddingResult(false, "INVALID_EMBEDDING", faces, null, frameId,
                            "Inference service returned non-numeric embedding values.");
                }
                double d = v.asDouble();
                if (!Double.isFinite(d)) {
                    return new EmbeddingResult(false, "INVALID_EMBEDDING", faces, null, frameId,
                            "Inference service returned non-finite embedding values.");
                }
                embedding.add(d);
                sqSum += d * d;
            }
            double norm = Math.sqrt(sqSum);
            if (!Double.isFinite(norm) || norm <= 1e-6) {
                return new EmbeddingResult(false, "INVALID_EMBEDDING", faces, null, frameId,
                        "Inference service returned a degenerate zero embedding.");
            }
            return new EmbeddingResult(true, "OK", 1, embedding, frameId, message);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            recordFailure();
            return new EmbeddingResult(false, "SERVICE_UNAVAILABLE", 0, null, null,
                    "ML inference request interrupted.");
        } catch (Exception ex) {
            recordFailure();
            log.warn("ML embedding call failed ({})", ex.getClass().getSimpleName());
            return new EmbeddingResult(false, "SERVICE_UNAVAILABLE", 0, null, null,
                    "ML face recognition service timed out or is unreachable.");
        } finally {
            semaphore.release();
        }
    }

    public PredictResult predictAnomaly(Map<String, Object> features) {
        if (!props.isConfiguredAndEnabled()) {
            return new PredictResult(false, null, null, "NOT_CONFIGURED");
        }
        if (System.currentTimeMillis() < circuitOpenUntilMs.get()) {
            return new PredictResult(false, null, null, "CIRCUIT_OPEN");
        }
        if (!semaphore.tryAcquire()) {
            return new PredictResult(false, null, null, "BUSY");
        }
        try {
            String json = mapper.writeValueAsString(Map.of("features", features));
            HttpRequest.Builder rb = HttpRequest.newBuilder()
                    .uri(URI.create(props.getBaseUrl() + "/api/ml/predict"))
                    .timeout(Duration.ofMillis(props.getPredictTimeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("X-Service-Secret", props.getInternalSecret())
                    .POST(HttpRequest.BodyPublishers.ofString(json));
            String reqId = MDC.get(CorrelationIdFilter.MDC_KEY);
            if (reqId != null && !reqId.isBlank()) rb.header("X-Request-Id", reqId);

            HttpResponse<String> resp = http.send(rb.build(), HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                recordFailure();
                return new PredictResult(false, null, null, "UNAVAILABLE");
            }
            recordSuccess();
            JsonNode node = mapper.readTree(resp.body());
            String modelStatus = node.path("modelStatus").asText("UNAVAILABLE");
            if (!"LOADED".equalsIgnoreCase(modelStatus)) {
                return new PredictResult(false, null, null, modelStatus);
            }
            Double score = node.hasNonNull("anomalyScore") && node.get("anomalyScore").isNumber()
                    ? node.get("anomalyScore").asDouble() : null;
            String label = node.hasNonNull("anomalyLabel") ? node.get("anomalyLabel").asText() : null;
            if (score != null && !Double.isFinite(score)) score = null;
            return new PredictResult(score != null && label != null, score, label, modelStatus);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            recordFailure();
            return new PredictResult(false, null, null, "INTERRUPTED");
        } catch (Exception ex) {
            recordFailure();
            log.warn("ML predict call failed ({})", ex.getClass().getSimpleName());
            return new PredictResult(false, null, null, "UNAVAILABLE");
        } finally {
            semaphore.release();
        }
    }

    private void recordFailure() {
        if (consecutiveFailures.incrementAndGet() >= CB_FAILURE_THRESHOLD) {
            circuitOpenUntilMs.set(System.currentTimeMillis() + CB_OPEN_DURATION_MS);
        }
    }

    private void recordSuccess() {
        consecutiveFailures.set(0);
        circuitOpenUntilMs.set(0L);
    }
}
