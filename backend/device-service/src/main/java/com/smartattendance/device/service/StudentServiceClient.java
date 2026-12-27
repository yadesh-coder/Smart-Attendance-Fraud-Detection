package com.smartattendance.device.service;

import com.smartattendance.device.exception.DeviceProcessingException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;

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

    public boolean registerDeviceEnrollment(String studentEmail, String deviceFingerprintHash, String deviceLabel, String bearerToken) {
        if (studentEmail == null || studentEmail.isBlank()) {
            throw new DeviceProcessingException("Authenticated student identity required.", HttpStatus.UNAUTHORIZED);
        }
        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            throw new DeviceProcessingException("Internal service authentication is not configured.", HttpStatus.SERVICE_UNAVAILABLE);
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-Service-Auth", internalServiceSecret);

        Map<String, String> body = new HashMap<>();
        body.put("studentEmail", studentEmail.trim());
        body.put("deviceFingerprintHash", deviceFingerprintHash);
        body.put("deviceLabel", deviceLabel);

        HttpEntity<Map<String, String>> request = new HttpEntity<>(body, headers);
        String url = studentInternalBaseUrl + "/api/student/internal/enrollment/device";

        try {
            ResponseEntity<Map> response = restTemplate.postForEntity(url, request, Map.class);
            return response.getStatusCode().is2xxSuccessful();
        } catch (ResourceAccessException ex) {
            log.warn("Timeout/connectivity error registering device enrollment with Student Service: {}", ex.getMessage());
            throw new DeviceProcessingException("Student Service is temporarily unavailable. Please retry.", HttpStatus.SERVICE_UNAVAILABLE);
        } catch (RestClientResponseException ex) {
            log.warn("Student Service rejected device enrollment with HTTP {}", ex.getStatusCode().value());
            throw new DeviceProcessingException("Failed to register device enrollment with Student Service (HTTP " + ex.getStatusCode().value() + ").", HttpStatus.BAD_GATEWAY);
        } catch (Exception ex) {
            log.warn("Unexpected error registering device enrollment with Student Service: {}", ex.getClass().getSimpleName());
            throw new DeviceProcessingException("Failed to register device enrollment with Student Service.", HttpStatus.BAD_GATEWAY);
        }
    }

    public boolean registerDeviceEnrollment(String deviceFingerprintHash, String deviceLabel, String bearerToken) {
        return registerDeviceEnrollment(null, deviceFingerprintHash, deviceLabel, bearerToken);
    }
}
