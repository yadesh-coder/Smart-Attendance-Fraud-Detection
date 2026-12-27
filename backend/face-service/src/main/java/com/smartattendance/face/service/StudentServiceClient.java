package com.smartattendance.face.service;

import com.smartattendance.face.exception.FaceProcessingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.HashMap;
import java.util.Map;

@Component
public class StudentServiceClient {

    private static final Logger log = LoggerFactory.getLogger(StudentServiceClient.class);

    private final RestTemplate restTemplate;
    private final String studentInternalBaseUrl;
    private final String internalServiceSecret;

    public StudentServiceClient(
            @Value("${student.service.internal-url:http://localhost:8084}") String studentInternalBaseUrl,
            @Value("${internal.service.secret:}") String internalServiceSecret) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(5000);
        factory.setReadTimeout(10000);
        this.restTemplate = new RestTemplate(factory);
        this.studentInternalBaseUrl = studentInternalBaseUrl.replaceAll("/+$", "");
        this.internalServiceSecret = internalServiceSecret;
    }

    private HttpHeaders buildInternalHeaders() {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            throw new FaceProcessingException("Internal service authentication is not configured.", HttpStatus.SERVICE_UNAVAILABLE);
        }
        headers.set("X-Service-Auth", internalServiceSecret);
        return headers;
    }

    public boolean registerFaceTemplate(String studentEmail, String templateReference, String bearerToken) {
        if (studentEmail == null || studentEmail.isBlank()) {
            throw new FaceProcessingException("Authenticated student identity required.", HttpStatus.UNAUTHORIZED);
        }
        Map<String, String> body = new HashMap<>();
        body.put("studentEmail", studentEmail.trim());
        body.put("templateReference", templateReference);

        HttpEntity<Map<String, String>> request = new HttpEntity<>(body, buildInternalHeaders());
        String url = studentInternalBaseUrl + "/api/student/internal/enrollment/face";

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(url, request, Map.class);
            return response.getStatusCode().is2xxSuccessful();
        } catch (ResourceAccessException ex) {
            log.warn("Timeout/connectivity error registering face template with Student Service: {}", ex.getMessage());
            throw new FaceProcessingException("Student Service is temporarily unavailable. Please retry.", HttpStatus.SERVICE_UNAVAILABLE);
        } catch (RestClientResponseException ex) {
            log.warn("Student Service rejected face template registration with HTTP {}", ex.getStatusCode().value());
            throw new FaceProcessingException("Failed to register face template with Student Service (HTTP " + ex.getStatusCode().value() + ").", HttpStatus.BAD_GATEWAY);
        } catch (Exception ex) {
            log.warn("Unexpected error registering face template with Student Service: {}", ex.getClass().getSimpleName());
            throw new FaceProcessingException("Failed to register face template with Student Service.", HttpStatus.BAD_GATEWAY);
        }
    }

    /**
     * Backward-compatible overload for unit tests.
     */
    public boolean registerFaceTemplate(String templateReference, String bearerToken) {
        return registerFaceTemplate(null, templateReference, bearerToken);
    }

    /**
     * Fetches the stored face template from Student Service's private internal endpoint.
     * Strictly differentiates genuine missing enrollment (enrolled=false, HTTP 200)
     * from dependency outages, timeouts, non-2xx responses, or invalid payloads.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> getStoredFaceTemplate(String studentEmail, String bearerToken) {
        if (studentEmail == null || studentEmail.isBlank()) {
            throw new FaceProcessingException("Authenticated student identity required.", HttpStatus.UNAUTHORIZED);
        }
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            log.warn("INTERNAL_SERVICE_SECRET is not configured in face-service.");
            return Map.of("enrolled", false, "status", "SERVICE_UNAVAILABLE", "serviceUnavailable", true,
                    "errorCode", "INTERNAL_AUTH_NOT_CONFIGURED");
        }

        HttpEntity<Void> request = new HttpEntity<>(buildInternalHeaders());
        String url = UriComponentsBuilder
                .fromHttpUrl(studentInternalBaseUrl + "/api/student/internal/enrollment/face/stored-template")
                .queryParam("email", studentEmail.trim())
                .toUriString();

        try {
            ResponseEntity<Map> response = restTemplate.exchange(url, HttpMethod.GET, request, Map.class);
            if (!response.getStatusCode().is2xxSuccessful()) {
                log.warn("Student Service returned non-2xx status {} fetching stored face template", response.getStatusCode().value());
                return Map.of("enrolled", false, "status", "SERVICE_UNAVAILABLE", "serviceUnavailable", true,
                        "errorCode", "STUDENT_SERVICE_HTTP_" + response.getStatusCode().value());
            }
            Map<String, Object> body = response.getBody();
            if (body == null || (!body.containsKey("enrolled") && !body.containsKey("status"))) {
                log.warn("Student Service returned invalid/empty payload fetching stored face template");
                return Map.of("enrolled", false, "status", "SERVICE_UNAVAILABLE", "serviceUnavailable", true,
                        "errorCode", "INVALID_RESPONSE");
            }
            return body;
        } catch (ResourceAccessException ex) {
            log.warn("Timeout/connectivity error fetching stored face template from Student Service: {}", ex.getMessage());
            return Map.of("enrolled", false, "status", "SERVICE_UNAVAILABLE", "serviceUnavailable", true,
                    "errorCode", "STUDENT_SERVICE_TIMEOUT");
        } catch (RestClientResponseException ex) {
            if (ex.getStatusCode().value() == 404) {
                return Map.of("enrolled", false, "status", "FACE_ENROLLMENT_REQUIRED");
            }
            log.warn("Student Service returned HTTP {} fetching stored face template", ex.getStatusCode().value());
            return Map.of("enrolled", false, "status", "SERVICE_UNAVAILABLE", "serviceUnavailable", true,
                    "errorCode", "STUDENT_SERVICE_HTTP_" + ex.getStatusCode().value());
        } catch (Exception ex) {
            log.warn("Unexpected error fetching stored face template from Student Service: {}", ex.getClass().getSimpleName());
            return Map.of("enrolled", false, "status", "SERVICE_UNAVAILABLE", "serviceUnavailable", true,
                    "errorCode", "STUDENT_SERVICE_UNAVAILABLE");
        }
    }

    /**
     * Backward-compatible overload for unit tests.
     */
    public Map<String, Object> getStoredFaceTemplate(String bearerToken) {
        return Map.of("enrolled", false, "status", "SERVICE_UNAVAILABLE", "serviceUnavailable", true,
                "errorCode", "MISSING_STUDENT_IDENTITY");
    }
}
