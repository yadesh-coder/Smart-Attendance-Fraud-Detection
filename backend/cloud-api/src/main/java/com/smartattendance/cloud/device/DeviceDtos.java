package com.smartattendance.cloud.device;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public final class DeviceDtos {

    private DeviceDtos() {}

    /**
     * Exact 8-attribute canonical device signal contract matching original
     * device-service DeviceSignalDto and frontend studentService/verificationService.
     */
    public record DeviceSignalRequest(
            @Size(max = 512) String userAgent,
            @Size(max = 128) String platform,
            @Size(max = 64) String language,
            @Size(max = 64) String screenDimensions,
            @Size(max = 64) String timezone,
            @Size(max = 32) String hardwareConcurrency,
            @Size(max = 32) String deviceMemory,
            @Size(max = 32) String touchSupport,
            @Size(max = 100) String deviceLabel,
            @Size(max = 100) String sessionId,
            @Size(max = 100) String attemptId
    ) {
        public boolean isMissingCoreSignals() {
            return blank(userAgent) && blank(platform) && blank(screenDimensions);
        }

        public String resolvedLabel() {
            if (!blank(deviceLabel)) {
                String clean = deviceLabel.trim();
                return clean.length() > 100 ? clean.substring(0, 100) : clean;
            }
            return (!blank(platform) ? platform.trim() : "Web") + " Browser";
        }

        private static boolean blank(String s) {
            return s == null || s.isBlank();
        }
    }

    public record ResetDeviceRequest(
            @NotBlank(message = "An explicit reason is required to reset a student's device binding.")
            @Size(min = 5, max = 500, message = "Reset reason must be between 5 and 500 characters.")
            String reason
    ) {}
}
