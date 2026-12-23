package com.smartattendance.location.service;

import com.smartattendance.location.dto.AttendanceSessionDto;
import com.smartattendance.location.exception.LocationProcessingException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

@Service
public class AttendanceServiceClient {

    private final RestTemplate restTemplate;

    @Value("${gateway.url:http://localhost:8081}")
    private String gatewayUrl;

    @Value("${internal.service.secret:smart_attendance_internal_svc_auth_2026_key}")
    private String internalServiceSecret;

    public AttendanceServiceClient() {
        this.restTemplate = new RestTemplate();
    }

    public AttendanceSessionDto getAttendanceSession(String sessionId, String bearerToken) {
        try {
            String url = gatewayUrl + "/api/student/attendance/sessions/by-code/" + sessionId;
            HttpHeaders headers = new HttpHeaders();
            headers.set("Authorization", bearerToken);
            HttpEntity<Void> entity = new HttpEntity<>(headers);

            ResponseEntity<AttendanceSessionDto> response = restTemplate.exchange(
                    url, HttpMethod.GET, entity, AttendanceSessionDto.class
            );

            if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null) {
                return response.getBody();
            }
            throw new LocationProcessingException("Attendance session not found for sessionId: " + sessionId, HttpStatus.NOT_FOUND);
        } catch (LocationProcessingException ex) {
            throw ex;
        } catch (Exception e) {
            throw new LocationProcessingException("Unable to retrieve attendance session details: " + e.getMessage(), HttpStatus.BAD_REQUEST);
        }
    }

    public boolean updateLocationStatus(String sessionId, Long studentUserId, String locationStatus, String bearerToken) {
        return updateLocationStatus(sessionId, null, studentUserId, locationStatus, bearerToken);
    }

    public boolean updateLocationStatus(String sessionId, String attemptId, Long studentUserId, String locationStatus, String bearerToken) {
        try {
            String url = gatewayUrl + "/api/attendance/internal/verification-signals";
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.set("Authorization", bearerToken);
            headers.set("X-Service-Auth", internalServiceSecret);

            Map<String, Object> body = new HashMap<>();
            body.put("sessionId", sessionId);
            if (attemptId != null && !attemptId.isBlank()) {
                body.put("attemptId", attemptId);
            }
            if (studentUserId != null) {
                body.put("studentUserId", studentUserId);
            }
            body.put("signalType", "LOCATION");
            body.put("status", locationStatus);

            HttpEntity<Map<String, Object>> entity = new HttpEntity<>(body, headers);

            ResponseEntity<String> response = restTemplate.exchange(
                    url, HttpMethod.POST, entity, String.class
            );

            return response.getStatusCode().is2xxSuccessful();
        } catch (Exception e) {
            System.err.println("LocationService: Failed to update attendance-service location signal: " + e.getMessage());
            return false;
        }
    }
}
