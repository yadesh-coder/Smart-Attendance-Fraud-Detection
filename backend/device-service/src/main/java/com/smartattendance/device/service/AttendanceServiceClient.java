package com.smartattendance.device.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

@Component
public class AttendanceServiceClient {

    private final RestTemplate restTemplate;
    private final String attendanceSignalUrl;
    private final String internalServiceSecret;

    public AttendanceServiceClient(
            @Value("${attendance.service.url:http://localhost:8081/api/attendance/internal/verification-signals}") String attendanceSignalUrl,
            @Value("${internal.service.secret:smart_attendance_internal_svc_auth_2026_key}") String internalServiceSecret) {
        this.restTemplate = new RestTemplate();
        this.attendanceSignalUrl = attendanceSignalUrl;
        this.internalServiceSecret = internalServiceSecret;
    }

    public boolean recordDeviceSignal(String sessionId, String attemptId, Long studentUserId, String deviceStatus, String bearerToken) {
        if (sessionId == null || sessionId.isBlank() || bearerToken == null || bearerToken.isBlank()) {
            return false;
        }
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", bearerToken.startsWith("Bearer ") ? bearerToken : "Bearer " + bearerToken);
            headers.set("X-Service-Auth", internalServiceSecret);

            Map<String, Object> body = new HashMap<>();
            body.put("sessionId", sessionId);
            if (attemptId != null && !attemptId.isBlank()) {
                body.put("attemptId", attemptId);
            }
            if (studentUserId != null) {
                body.put("studentUserId", studentUserId);
            }
            body.put("signalType", "DEVICE");
            body.put("status", deviceStatus);

            HttpEntity<Map<String, Object>> request = new HttpEntity<>(body, headers);
            ResponseEntity<Map> response = restTemplate.exchange(attendanceSignalUrl, HttpMethod.POST, request, Map.class);
            return response.getStatusCode().is2xxSuccessful();
        } catch (Exception ex) {
            System.err.println("DeviceService: Failed to record device signal with attendance-service: " + ex.getMessage());
            return false;
        }
    }
}
