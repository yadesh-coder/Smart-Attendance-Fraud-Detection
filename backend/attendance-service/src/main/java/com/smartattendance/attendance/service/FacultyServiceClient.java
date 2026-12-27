package com.smartattendance.attendance.service;

import com.smartattendance.attendance.exception.AttendanceException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Map;
import java.util.Optional;

@Component
public class FacultyServiceClient {

    private static final Logger log = LoggerFactory.getLogger(FacultyServiceClient.class);

    private final RestTemplate restTemplate;
    private final String gatewayUrl;
    private final String internalUrl;
    private final String internalServiceSecret;
    private volatile Map<String, Object> cachedSettings;
    private volatile long cachedSettingsExpiresAtMs = 0L;

    public FacultyServiceClient(String gatewayUrl) {
        this(gatewayUrl, "http://localhost:8083", "", 2000, 5000);
    }

    @Autowired
    public FacultyServiceClient(
            @Value("${gateway.service.url:http://localhost:8081}") String gatewayUrl,
            @Value("${faculty.service.internal-url:http://localhost:8083}") String internalUrl,
            @Value("${internal.service.secret:}") String internalServiceSecret,
            @Value("${internal.service.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${internal.service.read-timeout-ms:5000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Math.max(500, connectTimeoutMs));
        factory.setReadTimeout(Math.max(1000, readTimeoutMs));
        this.restTemplate = new RestTemplate(factory);
        this.gatewayUrl = gatewayUrl;
        this.internalUrl = internalUrl != null ? internalUrl.replaceAll("/+$", "") : "http://localhost:8083";
        this.internalServiceSecret = internalServiceSecret;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getSubjectDetails(String subjectId, String bearerToken) {
        String url = gatewayUrl + "/api/faculty/subjects/by-code/" + subjectId;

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
            throw new AttendanceException("Subject not found or inaccessible.", HttpStatus.NOT_FOUND);
        } catch (AttendanceException ae) {
            throw ae;
        } catch (Exception ex) {
            throw new AttendanceException("Failed to validate subject with Faculty Service: " + ex.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> getFacultyProfile(String bearerToken) {
        String url = gatewayUrl + "/api/faculty/profile";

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
            throw new AttendanceException("Faculty profile not found.", HttpStatus.NOT_FOUND);
        } catch (AttendanceException ae) {
            throw ae;
        } catch (Exception ex) {
            throw new AttendanceException("Failed to validate faculty account status: " + ex.getMessage(), HttpStatus.BAD_GATEWAY);
        }
    }

    @SuppressWarnings("unchecked")
    public boolean checkStudentSubjectAssignment(String subjectId, Long studentUserId, String bearerToken) {
        String url = gatewayUrl + "/api/faculty/subjects/by-code/" + subjectId + "/assigned-students/" + studentUserId;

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
                Object assignedObj = response.getBody().get("assigned");
                return Boolean.TRUE.equals(assignedObj) || "true".equalsIgnoreCase(String.valueOf(assignedObj));
            }
            return false;
        } catch (Exception ex) {
            return false;
        }
    }

    /**
     * Authenticated internal lookup using X-Service-Auth (no user JWT required).
     * Returns Optional.empty() when internal secret is unconfigured or faculty-service is unavailable.
     */
    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> getSubjectEligibilityInternal(String subjectId) {
        if (subjectId == null || subjectId.isBlank()) {
            return Optional.empty();
        }
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            log.warn("Cannot fetch subject eligibility internally: internal.service.secret is not configured.");
            return Optional.empty();
        }
        String url = UriComponentsBuilder.fromHttpUrl(internalUrl)
                .path("/api/faculty/internal/subjects/{subjectId}/eligibility")
                .buildAndExpand(subjectId.trim())
                .toUriString();

        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Service-Auth", internalServiceSecret);
        HttpEntity<Void> request = new HttpEntity<>(headers);

        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, request, Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return Optional.of((Map<String, Object>) response.getBody());
            }
            log.warn("Internal subject eligibility lookup returned HTTP {} for subjectId={}", response.getStatusCode(), subjectId);
            return Optional.empty();
        } catch (Exception ex) {
            log.warn("Internal subject eligibility lookup failed for subjectId={}: {}", subjectId, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Batch-resolves faculty display names for the given auth user IDs via X-Service-Auth.
     * Avoids N+1 calls and works for student history endpoints without granting faculty access to students.
     */
    @SuppressWarnings("unchecked")
    public Map<Long, String> getFacultyNamesByUserIdsInternal(java.util.Collection<Long> facultyUserIds) {
        Map<Long, String> result = new java.util.HashMap<>();
        if (facultyUserIds == null || facultyUserIds.isEmpty()) {
            return result;
        }
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            log.warn("Cannot fetch faculty names internally: internal.service.secret is not configured.");
            return result;
        }
        java.util.List<Long> distinctIds = facultyUserIds.stream()
                .filter(java.util.Objects::nonNull)
                .distinct()
                .limit(200)
                .toList();
        if (distinctIds.isEmpty()) {
            return result;
        }
        String url = internalUrl + "/api/faculty/internal/faculty/names";
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Service-Auth", internalServiceSecret);
        HttpEntity<Map<String, java.util.List<Long>>> request = new HttpEntity<>(Map.of("userIds", distinctIds), headers);
        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.POST, request, Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                for (Map.Entry<Object, Object> entry : ((Map<Object, Object>) response.getBody()).entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) continue;
                    try {
                        Long uid = Long.parseLong(String.valueOf(entry.getKey()));
                        String name = String.valueOf(entry.getValue()).trim();
                        if (!name.isBlank()) {
                            result.put(uid, name);
                        }
                    } catch (NumberFormatException ignored) {}
                }
            }
        } catch (Exception ex) {
            log.warn("Internal batch faculty name lookup failed: {}", ex.getMessage());
        }
        return result;
    }

    /**
     * Fetches validated global system settings from faculty-service over X-Service-Auth,
     * cached in-memory for 30 seconds to avoid unnecessary database queries per request.
     */
    @SuppressWarnings("unchecked")
    public Optional<Map<String, Object>> getSystemSettingsInternal() {
        long now = System.currentTimeMillis();
        Map<String, Object> snap = cachedSettings;
        if (snap != null && now < cachedSettingsExpiresAtMs) {
            return Optional.of(snap);
        }
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            return Optional.empty();
        }
        String url = internalUrl + "/api/faculty/internal/settings";
        HttpHeaders headers = new HttpHeaders();
        headers.set("X-Service-Auth", internalServiceSecret);
        HttpEntity<Void> request = new HttpEntity<>(headers);
        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, request, Map.class);
            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                Map<String, Object> body = Map.copyOf((Map<String, Object>) response.getBody());
                this.cachedSettings = body;
                this.cachedSettingsExpiresAtMs = now + 30_000L;
                return Optional.of(body);
            }
        } catch (Exception ex) {
            log.warn("Internal system settings lookup failed: {}", ex.getMessage());
        }
        return Optional.ofNullable(snap);
    }
}
