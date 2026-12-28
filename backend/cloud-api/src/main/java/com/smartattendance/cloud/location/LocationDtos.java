package com.smartattendance.cloud.location;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class LocationDtos {

    private LocationDtos() {}

    /**
     * Student GPS verification payload matching frontend verificationService.verifyGeolocation
     * and studentService.verifyLocation. Client-submitted reference coords, radius, or distance
     * fields are intentionally excluded and ignored.
     */
    public record LocationVerifyRequest(
            @NotBlank(message = "Session ID is required for location verification.")
            @Size(max = 100)
            String sessionId,
            @Size(max = 100)
            String attemptId,
            Double latitude,
            Double longitude,
            Double accuracy,
            Long timestamp
    ) {}
}
