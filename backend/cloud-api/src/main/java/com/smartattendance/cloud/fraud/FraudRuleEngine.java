package com.smartattendance.cloud.fraud;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure, deterministic port of the original backend/fraud-service FraudRuleEngine.
 * Zero HTTP or database dependencies. Exact parity for rules R1–R8 (R9 applied by FraudService).
 */
@Component
public class FraudRuleEngine {

    public record TriggeredRule(String ruleCode, String ruleDescription, String severity) {}

    public record EvaluationResult(String riskLevel, String decision, List<TriggeredRule> triggeredRules) {}

    public EvaluationResult evaluate(String qrStatus, String faceStatus, String deviceStatus, String locationStatus) {
        List<TriggeredRule> rules = new ArrayList<>();

        boolean isServiceUnavailable = isServiceUnavailable(qrStatus) || isServiceUnavailable(faceStatus)
                || isServiceUnavailable(deviceStatus) || isServiceUnavailable(locationStatus);

        boolean isIncomplete = isNotAvailable(qrStatus) || isNotAvailable(faceStatus)
                || isNotAvailable(deviceStatus) || isNotAvailable(locationStatus) || isServiceUnavailable;

        if (isServiceUnavailable) {
            rules.add(new TriggeredRule(
                    "R8_SERVICE_UNAVAILABLE",
                    "A required verification service was unavailable. Attendance cannot be finalized until completed.",
                    "INFO"
            ));
        }

        if (isIncomplete && !isServiceUnavailable) {
            rules.add(new TriggeredRule(
                    "R7_INCOMPLETE_PIPELINE",
                    "Multi-signal verification pipeline is incomplete. Awaiting required verification signals.",
                    "INFO"
            ));
        }

        // R1: Invalid QR / Code
        if (qrStatus != null && !"QR_VALID".equalsIgnoreCase(qrStatus)
                && !"NOT_AVAILABLE".equalsIgnoreCase(qrStatus)
                && !"SERVICE_UNAVAILABLE".equalsIgnoreCase(qrStatus)) {
            rules.add(new TriggeredRule(
                    "R1_INVALID_QR_CODE",
                    "QR code or manual attendance code verification failed or is invalid.",
                    "CRITICAL"
            ));
        }

        // R2: Face Mismatch / Detection Failure
        if (faceStatus != null) {
            String f = faceStatus.trim().toUpperCase(Locale.ROOT);
            if ("FACE_MISMATCH".equals(f)
                    || "NO_FACE_DETECTED".equals(f)
                    || "FACE_NOT_DETECTED".equals(f)
                    || "MULTIPLE_FACES".equals(f)
                    || "MULTIPLE_FACES_DETECTED".equals(f)
                    || "FACE_INVALID".equals(f)
                    || "INVALID_FACE_FRAME".equals(f)
                    || "FACE_POOR_QUALITY".equals(f)) {
                rules.add(new TriggeredRule(
                        "R2_FACE_MISMATCH",
                        "Face verification failed or biometric mismatch detected.",
                        "CRITICAL"
                ));
            }
        }

        // R3: Unenrolled Face
        if ("NOT_ENROLLED".equalsIgnoreCase(faceStatus)) {
            rules.add(new TriggeredRule(
                    "R3_UNENROLLED_FACE",
                    "Student has not completed face biometric enrollment.",
                    "CRITICAL"
            ));
        }

        // R4: Confirmed Location Out of Bounds / Invalid / Spoofed (CRITICAL -> REJECTED)
        if (locationStatus != null) {
            String l = locationStatus.trim().toUpperCase(Locale.ROOT);
            if ("OUT_OF_BOUNDS".equals(l)
                    || "LOCATION_OUT_OF_BOUNDS".equals(l)
                    || "LOCATION_OUTSIDE_RADIUS".equals(l)
                    || "LOCATION_INVALID".equals(l)
                    || "LOCATION_SPOOFED".equals(l)) {
                rules.add(new TriggeredRule(
                        "R4_LOCATION_OUT_OF_BOUNDS",
                        "Geolocation verification failed: Location outside attendance bounds or invalid.",
                        "CRITICAL"
                ));
            }
        }

        // R4 Retryable: uncertain / stale / missing session reference keeps pipeline PENDING (never PRESENT or irreversible rejection)
        boolean isRetryableLocation = locationStatus != null && (
                "LOCATION_UNCERTAIN".equalsIgnoreCase(locationStatus)
                        || "LOCATION_STALE".equalsIgnoreCase(locationStatus)
                        || "SESSION_LOCATION_UNAVAILABLE".equalsIgnoreCase(locationStatus)
        );
        if (isRetryableLocation) {
            isIncomplete = true;
            rules.add(new TriggeredRule(
                    "R4_LOCATION_UNCERTAIN_RETRYABLE",
                    "Geolocation could not be reliably verified due to low accuracy, stale timestamp, or unavailable session reference. Retry required.",
                    "INFO"
            ));
        }

        // R5: Device Mismatch (RESET_REQUIRED also fails closed as CRITICAL)
        if (deviceStatus != null && !"DEVICE_NOT_REQUIRED".equalsIgnoreCase(deviceStatus)) {
            String d = deviceStatus.trim().toUpperCase(Locale.ROOT);
            if ("DEVICE_MISMATCH".equals(d)
                    || "RESET_REQUIRED".equals(d)
                    || ("NOT_ENROLLED".equals(d) && !"NOT_ENROLLED".equalsIgnoreCase(faceStatus))) {
                rules.add(new TriggeredRule(
                        "R5_DEVICE_MISMATCH",
                        "Device verification failed or un-enrolled device hardware fingerprint detected.",
                        "CRITICAL"
                ));
            }
        }

        // R6: New Device Warning
        if ("NEW_DEVICE".equalsIgnoreCase(deviceStatus)) {
            rules.add(new TriggeredRule(
                    "R6_NEW_DEVICE",
                    "Attendance submitted from a new unrecognized device.",
                    "WARNING"
            ));
        }

        boolean hasCritical = rules.stream().anyMatch(r -> "CRITICAL".equalsIgnoreCase(r.severity()));
        boolean hasWarning = rules.stream().anyMatch(r -> "WARNING".equalsIgnoreCase(r.severity()));

        String decision;
        String riskLevel;

        if (hasCritical) {
            decision = "REJECTED";
            riskLevel = "CRITICAL";
        } else if (isIncomplete) {
            decision = "PENDING";
            riskLevel = hasWarning ? "MEDIUM" : "LOW";
        } else if (hasWarning) {
            decision = "SUSPICIOUS";
            riskLevel = "HIGH";
        } else {
            decision = "SAFE";
            riskLevel = "LOW";
        }

        return new EvaluationResult(riskLevel, decision, rules);
    }

    private static boolean isNotAvailable(String status) {
        return status == null || status.isBlank() || "NOT_AVAILABLE".equalsIgnoreCase(status);
    }

    private static boolean isServiceUnavailable(String status) {
        return "SERVICE_UNAVAILABLE".equalsIgnoreCase(status);
    }
}
