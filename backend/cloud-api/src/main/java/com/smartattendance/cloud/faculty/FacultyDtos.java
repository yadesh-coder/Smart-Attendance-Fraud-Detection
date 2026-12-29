package com.smartattendance.cloud.faculty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class FacultyDtos {

    private FacultyDtos() {}

    public record UpdateFacultyProfileRequest(
            @NotBlank(message = "Full name is required.")
            @Size(min = 2, max = 255)
            String fullName,
            String name,
            @Size(max = 20)
            String phone
    ) {
        public String resolvedName() {
            return (fullName != null && !fullName.isBlank()) ? fullName.trim() : (name == null ? "" : name.trim());
        }
    }

    public record CreateSessionRequest(
            @NotBlank(message = "subjectId is required.")
            String subjectId,
            String subjectCode,
            String subjectName,
            String sessionDate,
            String startTime,
            String endTime,
            Integer durationMinutes,
            Double latitude,
            Double longitude,
            Double allowedRadiusMeters,
            Double locationAccuracyMeters,
            Long locationTimestamp,
            String locationSource
    ) {}

    public record UpdateSessionRequest(
            String sessionDate,
            String startTime,
            Integer durationMinutes,
            String endTime,
            Double allowedRadiusMeters,
            Double latitude,
            Double longitude,
            Double locationAccuracyMeters,
            Long locationTimestamp,
            String locationSource
    ) {}

    public record AttendanceCorrectionRequest(
            @NotBlank(message = "newStatus is required.")
            @Pattern(regexp = "^(PRESENT|ABSENT|REJECTED|SUSPICIOUS)$", message = "Status must be PRESENT, ABSENT, REJECTED, or SUSPICIOUS.")
            String newStatus,

            @NotBlank(message = "Correction reason is required.")
            @Size(min = 5, max = 500, message = "Reason must be between 5 and 500 characters.")
            String reason
    ) {}
}
