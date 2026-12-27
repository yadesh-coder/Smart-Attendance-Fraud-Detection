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
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Component
public class StudentServiceClient {

    private static final Logger log = LoggerFactory.getLogger(StudentServiceClient.class);
    private static final Set<Integer> RETRYABLE_STATUSES = Set.of(502, 503, 504);

    private record CachedRoster(List<Map<String, Object>> students, long expiresAtMs) {}

    private final RestTemplate restTemplate;
    private final String gatewayUrl;
    private final String internalUrl;
    private final String internalServiceSecret;
    private final int maxRetries;
    private final long retryBackoffMs;
    private final long rosterCacheTtlMs;
    private final ConcurrentHashMap<String, CachedRoster> rosterCache = new ConcurrentHashMap<>();

    public StudentServiceClient(String gatewayUrl) {
        this(gatewayUrl, "http://localhost:8084", "", 2000, 5000, 1, 200L, 15_000L);
    }

    public StudentServiceClient(String gatewayUrl, int connectTimeoutMs, int readTimeoutMs, int maxRetries, long retryBackoffMs, long rosterCacheTtlMs) {
        this(gatewayUrl, "http://localhost:8084", "", connectTimeoutMs, readTimeoutMs, maxRetries, retryBackoffMs, rosterCacheTtlMs);
    }

    @Autowired
    public StudentServiceClient(
            @Value("${gateway.service.url:http://localhost:8081}") String gatewayUrl,
            @Value("${student.service.internal-url:http://localhost:8084}") String internalUrl,
            @Value("${internal.service.secret:}") String internalServiceSecret,
            @Value("${internal.service.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${internal.service.read-timeout-ms:5000}") int readTimeoutMs,
            @Value("${student.roster.max-retries:1}") int maxRetries,
            @Value("${student.roster.retry-backoff-ms:200}") long retryBackoffMs,
            @Value("${student.roster.cache-ttl-ms:15000}") long rosterCacheTtlMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(500, connectTimeoutMs));
        factory.setReadTimeout(Math.max(1000, readTimeoutMs));
        this.restTemplate = new RestTemplate(factory);
        this.gatewayUrl = gatewayUrl;
        this.internalUrl = internalUrl != null ? internalUrl.replaceAll("/+$", "") : "http://localhost:8084";
        this.internalServiceSecret = internalServiceSecret;
        this.maxRetries = Math.max(0, Math.min(3, maxRetries));
        this.retryBackoffMs = Math.max(0L, retryBackoffMs);
        this.rosterCacheTtlMs = Math.max(0L, rosterCacheTtlMs);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getStudentProfile(String bearerToken) {
        String url = gatewayUrl + "/api/student/profile";

        HttpHeaders headers = new HttpHeaders();
        if (bearerToken != null && !bearerToken.isBlank()) {
            if (!bearerToken.startsWith("Bearer ")) {
                bearerToken = "Bearer " + bearerToken;
            }
            headers.set("Authorization", bearerToken);
        }

        HttpEntity<Void> request = new HttpEntity<>(headers);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, request, Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return (Map<String, Object>) response.getBody();
            }
            return null;
        } catch (Exception ex) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getStudentById(Long studentUserId, String bearerToken) {
        String url = gatewayUrl + "/api/faculty/students/" + studentUserId;

        HttpHeaders headers = new HttpHeaders();
        if (bearerToken != null && !bearerToken.isBlank()) {
            if (!bearerToken.startsWith("Bearer ")) {
                bearerToken = "Bearer " + bearerToken;
            }
            headers.set("Authorization", bearerToken);
        }

        HttpEntity<Void> request = new HttpEntity<>(headers);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, request, Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return (Map<String, Object>) response.getBody();
            }
            return null;
        } catch (Exception ex) {
            return null;
        }
    }

    /**
     * Backward-compatible wrapper returning an empty list on failure.
     * Prefer {@link #fetchAllStudents(String)} wherever unavailability must be distinguished from 0 students.
     */
    public List<Map<String, Object>> getAllStudents(String bearerToken) {
        return fetchAllStudents(bearerToken).orElse(Collections.emptyList());
    }

    /**
     * Fetches the full student roster visible to the caller's bearer token.
     * Uses bounded retries on transient I/O / 502 / 503 / 504 errors (never retries 4xx)
     * and a short-lived cache keyed by SHA-256 of the bearer token (never stores raw tokens).
     *
     * Returns Optional.of(list) on HTTP 2xx (including genuinely empty lists),
     * or Optional.empty() when the Student Service is unavailable or rejects authorization.
     */
    @SuppressWarnings("unchecked")
    public Optional<List<Map<String, Object>>> fetchAllStudents(String bearerToken) {
        if (bearerToken == null || bearerToken.isBlank()) {
            return Optional.empty();
        }
        String normalizedToken = bearerToken.startsWith("Bearer ") ? bearerToken : "Bearer " + bearerToken;
        String cacheKey = rosterCacheTtlMs > 0 ? hashTokenKey(normalizedToken) : null;
        long now = System.currentTimeMillis();
        if (cacheKey != null) {
            CachedRoster cached = rosterCache.get(cacheKey);
            if (cached != null && now < cached.expiresAtMs()) {
                return Optional.of(cached.students());
            }
        }

        String url = gatewayUrl + "/api/faculty/students";
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", normalizedToken);
        HttpEntity<Void> request = new HttpEntity<>(headers);

        for (int attempt = 0; attempt <= maxRetries; attempt++) {
            try {
                ResponseEntity<List> response = restTemplate.exchange(url, HttpMethod.GET, request, List.class);
                if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                    List<Map<String, Object>> roster = (List<Map<String, Object>>) response.getBody();
                    if (cacheKey != null) {
                        if (rosterCache.size() > 256) {
                            rosterCache.clear();
                        }
                        rosterCache.put(cacheKey, new CachedRoster(roster, System.currentTimeMillis() + rosterCacheTtlMs));
                    }
                    return Optional.of(roster);
                }
                log.warn("Student roster lookup returned non-2xx/empty response (HTTP {}).", response.getStatusCode());
                return Optional.empty();
            } catch (HttpServerErrorException ex) {
                int code = ex.getStatusCode().value();
                if (attempt < maxRetries && RETRYABLE_STATUSES.contains(code)) {
                    log.warn("Student roster lookup HTTP {} on attempt {}/{}; retrying.", code, attempt + 1, maxRetries + 1);
                    sleepBackoff(attempt);
                    continue;
                }
                log.warn("Student roster lookup failed with HTTP {}; count unavailable.", code);
                return Optional.empty();
            } catch (HttpStatusCodeException ex) {
                log.warn("Student roster lookup rejected with HTTP {}; not retrying.", ex.getStatusCode().value());
                return Optional.empty();
            } catch (ResourceAccessException ex) {
                if (attempt < maxRetries) {
                    log.warn("Student roster lookup I/O error on attempt {}/{} ({}); retrying.",
                            attempt + 1, maxRetries + 1, ex.getMessage());
                    sleepBackoff(attempt);
                    continue;
                }
                log.warn("Student roster lookup unavailable after {} attempt(s): {}", attempt + 1, ex.getMessage());
                return Optional.empty();
            } catch (Exception ex) {
                log.warn("Student roster lookup unexpected error ({}); count unavailable.", ex.getClass().getSimpleName());
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    /**
     * Authenticated internal lookup using X-Service-Auth (no user JWT required).
     * Returns Optional.empty() when internal secret is unconfigured or student-service is unavailable.
     */
    @SuppressWarnings("unchecked")
    public Optional<List<Map<String, Object>>> getEligibleStudentsInternal(
            String department, String semester, String section, List<Long> explicitAssignedUserIds) {
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            log.warn("Cannot fetch eligible students internally: internal.service.secret is not configured.");
            return Optional.empty();
        }
        UriComponentsBuilder builder = UriComponentsBuilder.fromHttpUrl(internalUrl)
                .path("/api/student/internal/eligible-students");
        if (explicitAssignedUserIds != null && !explicitAssignedUserIds.isEmpty()) {
            String csv = explicitAssignedUserIds.stream()
                    .filter(Objects::nonNull)
                    .distinct()
                    .map(String::valueOf)
                    .collect(Collectors.joining(","));
            builder.queryParam("studentUserIds", csv);
        } else {
            if (department != null && !department.isBlank()) builder.queryParam("department", department.trim());
            if (semester != null && !semester.isBlank()) builder.queryParam("semester", semester.trim());
            if (section != null && !section.isBlank()) builder.queryParam("section", section.trim());
        }

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Service-Auth", internalServiceSecret);
        HttpEntity<Void> request = new HttpEntity<>(headers);

        try {
            ResponseEntity<List> response = restTemplate.exchange(builder.toUriString(), HttpMethod.GET, request, List.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return Optional.of((List<Map<String, Object>>) response.getBody());
            }
            log.warn("Internal eligible students lookup returned HTTP {}", response.getStatusCode());
            return Optional.empty();
        } catch (Exception ex) {
            log.warn("Internal eligible students lookup failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    private String hashTokenKey(String normalizedToken) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(normalizedToken.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(digest);
        } catch (Exception ex) {
            return null;
        }
    }

    private void sleepBackoff(int attempt) {
        if (retryBackoffMs <= 0) return;
        long delay = retryBackoffMs * (1L << attempt);
        long jitter = ThreadLocalRandom.current().nextLong(0, Math.max(1L, retryBackoffMs / 2));
        try {
            Thread.sleep(Math.min(delay + jitter, 1500L));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }
}
