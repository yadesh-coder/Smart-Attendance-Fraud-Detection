package com.smartattendance.attendance.controller;

import com.smartattendance.attendance.dto.QrValidationResponse;
import com.smartattendance.attendance.exception.AttendanceException;
import com.smartattendance.attendance.service.AttendanceService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/attendance/internal")
@PreAuthorize("hasRole('STUDENT')")
public class InternalVerificationController {

    private static final Set<String> ALLOWED_FACE_STATUSES = Set.of(
            "FACE_MATCH", "FACE_MISMATCH", "FACE_NOT_DETECTED", "NO_FACE_DETECTED",
            "MULTIPLE_FACES", "MULTIPLE_FACES_DETECTED", "FACE_INVALID",
            "INVALID_FACE_FRAME", "NOT_ENROLLED", "SERVICE_UNAVAILABLE"
    );

    private static final Set<String> ALLOWED_DEVICE_STATUSES = Set.of(
            "DEVICE_RECOGNIZED", "DEVICE_VALID", "DEVICE_MISMATCH", "NEW_DEVICE", "NOT_ENROLLED"
    );

    private static final Set<String> ALLOWED_LOCATION_STATUSES = Set.of(
            "LOCATION_VALID", "LOCATION_OUTSIDE_RADIUS", "OUT_OF_BOUNDS", "LOCATION_OUT_OF_BOUNDS",
            "LOCATION_INVALID", "LOCATION_STALE", "LOCATION_UNCERTAIN",
            "SESSION_LOCATION_UNAVAILABLE", "LOCATION_SPOOFED"
    );

    private final AttendanceService attendanceService;
    private final String internalServiceSecret;

    public InternalVerificationController(
            AttendanceService attendanceService,
            @Value("${internal.service.secret:}") String internalServiceSecret) {
        this.attendanceService = attendanceService;
        this.internalServiceSecret = internalServiceSecret;
    }

    @PostMapping("/verification-signals")
    public ResponseEntity<QrValidationResponse> recordVerifiedSignal(
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "X-Service-Auth", required = false) String serviceAuth,
            @RequestHeader(value = "Authorization", required = false) String bearerToken) {

        if (internalServiceSecret == null || internalServiceSecret.isBlank()) {
            throw new AttendanceException("Internal service authentication is not configured.", HttpStatus.SERVICE_UNAVAILABLE);
        }

        if (!isValidServiceAuth(serviceAuth)) {
            throw new AttendanceException("Forbidden: Valid internal service authentication is required.", HttpStatus.FORBIDDEN);
        }

        if (body == null) {
            throw new AttendanceException("Verification signal payload is required.", HttpStatus.BAD_REQUEST);
        }

        String sessionId = body.get("sessionId") != null ? String.valueOf(body.get("sessionId")).trim() : "";
        if (sessionId.isBlank()) {
            throw new AttendanceException("Session ID is required.", HttpStatus.BAD_REQUEST);
        }

        Long authenticatedUserId = getAuthenticatedUserId();
        Object bodyStudentUserId = body.get("studentUserId");
        if (bodyStudentUserId != null && !String.valueOf(bodyStudentUserId).isBlank() && !"null".equalsIgnoreCase(String.valueOf(bodyStudentUserId))) {
            try {
                Long providedId = Long.parseLong(String.valueOf(bodyStudentUserId));
                if (!providedId.equals(authenticatedUserId)) {
                    throw new AttendanceException("Access Denied: Authenticated student identity mismatch.", HttpStatus.FORBIDDEN);
                }
            } catch (NumberFormatException ex) {
                throw new AttendanceException("Invalid studentUserId parameter.", HttpStatus.BAD_REQUEST);
            }
        }

        String signalType = body.get("signalType") != null ? String.valueOf(body.get("signalType")).trim().toUpperCase() : "";
        String status = body.get("status") != null ? String.valueOf(body.get("status")).trim().toUpperCase() : "";
        String attemptId = body.get("attemptId") != null ? String.valueOf(body.get("attemptId")).trim() : null;

        if (!isValidSignalStatus(signalType, status)) {
            throw new AttendanceException("Invalid verification signal or status: " + signalType + "=" + status, HttpStatus.BAD_REQUEST);
        }

        QrValidationResponse response = attendanceService.updateServerVerifiedSignal(
                sessionId, attemptId, authenticatedUserId, signalType, status, bearerToken
        );
        return ResponseEntity.ok(response);
    }

    private boolean isValidServiceAuth(String provided) {
        if (provided == null || internalServiceSecret == null || internalServiceSecret.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                provided.getBytes(StandardCharsets.UTF_8),
                internalServiceSecret.getBytes(StandardCharsets.UTF_8)
        );
    }

    private boolean isValidSignalStatus(String signalType, String status) {
        return switch (signalType) {
            case "FACE" -> ALLOWED_FACE_STATUSES.contains(status);
            case "DEVICE" -> ALLOWED_DEVICE_STATUSES.contains(status);
            case "LOCATION" -> ALLOWED_LOCATION_STATUSES.contains(status);
            default -> false;
        };
    }

    @SuppressWarnings("unchecked")
    private Long getAuthenticatedUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getDetails() instanceof Map) {
            Map<String, Object> details = (Map<String, Object>) auth.getDetails();
            Object userIdObj = details.get("userId");
            if (userIdObj instanceof Number) {
                return ((Number) userIdObj).longValue();
            } else if (userIdObj instanceof String) {
                return Long.parseLong((String) userIdObj);
            }
        }
        throw new AttendanceException("Authenticated student user ID could not be identified.", HttpStatus.UNAUTHORIZED);
    }
}
