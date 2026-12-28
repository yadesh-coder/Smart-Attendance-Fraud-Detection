package com.smartattendance.cloud.student;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Map;

public final class StudentDtos {

    private StudentDtos() {}

    /**
     * Only permitted contact fields may be updated by a student.
     * Restricted fields (role, status, studentId, department, semester, section,
     * enrollmentStatus, verification flags) are intentionally excluded and ignored.
     */
    public record UpdateStudentProfileRequest(
            @Size(min = 2, max = 255, message = "Full name must be between 2 and 255 characters.")
            String fullName,
            @Size(min = 2, max = 255, message = "Name must be between 2 and 255 characters.")
            String name,
            @Size(max = 20, message = "Phone number must not exceed 20 characters.")
            String phone
    ) {
        public String resolvedName() {
            if (fullName != null && !fullName.isBlank()) return fullName.trim();
            if (name != null && !name.isBlank()) return name.trim();
            return null;
        }
    }

    public record VerifyQrRequest(
            String sessionId,
            @NotBlank(message = "QR token is required for verification.")
            @Size(max = 512, message = "Invalid QR token length.")
            String qrToken
    ) {}

    public record VerifyCodeRequest(
            String sessionId,
            @NotBlank(message = "Attendance code is required.")
            @Pattern(regexp = "^\\d{6}$", message = "Attendance code must be exactly 6 digits.")
            String attendanceCode
    ) {}

    /**
     * Used for POST /api/student/attendance/evaluate and PUT /api/student/attendance/location-status.
     * Raw map inspection rejects client-supplied status/decision/risk overrides cleanly with HTTP 403.
     */
    public record EvaluateAttendanceRequest(
            String sessionId,
            String attemptId,
            Object studentUserId
    ) {
        public static boolean hasForbiddenClientClaim(Map<String, Object> body) {
            if (body == null) return false;
            String[] forbidden = {
                    "qrStatus", "faceStatus", "locationStatus", "deviceStatus",
                    "overallStatus", "attendanceStatus", "decision", "fraudStatus",
                    "riskLevel", "riskScore", "mlAnomalyScore", "mlAnomalyLabel", "verified"
            };
            for (String key : forbidden) {
                Object val = body.get(key);
                if (val != null && !String.valueOf(val).isBlank() && !"null".equalsIgnoreCase(String.valueOf(val))) {
                    return true;
                }
            }
            return false;
        }
    }
}
