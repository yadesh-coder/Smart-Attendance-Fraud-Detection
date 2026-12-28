package com.smartattendance.cloud.student;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Clean Phase 5G verification integration contracts.
 * Production defaults fail closed (SERVICE_UNAVAILABLE, passed=false) so
 * cloud-api never fakes biometric, GPS, device, or fraud verification.
 * Phase 5G registers real providers; automated tests may supply isolated test doubles.
 */
public final class VerificationProviders {

    private VerificationProviders() {}

    public record VerificationStepResult(
            String status,
            boolean passed,
            boolean available,
            boolean retryable,
            String message
    ) {
        public static VerificationStepResult unavailable(String component) {
            return new VerificationStepResult(
                    "SERVICE_UNAVAILABLE",
                    false,
                    false,
                    true,
                    component + " verification service is not yet configured in this deployment."
            );
        }
    }

    public record FraudEvaluationInput(
            String attemptId,
            String sessionId,
            long studentUserId,
            String qrStatus,
            String faceStatus,
            String locationStatus,
            String deviceStatus
    ) {}

    public record FraudDecisionResult(
            String decision,
            String riskLevel,
            Double mlAnomalyScore,
            String mlAnomalyLabel,
            boolean available,
            boolean retryable,
            String message
    ) {
        public static FraudDecisionResult unavailable() {
            return new FraudDecisionResult(
                    "PENDING",
                    null,
                    null,
                    null,
                    false,
                    true,
                    "Fraud evaluation engine is temporarily unavailable. Attendance cannot be finalized."
            );
        }
    }

    public interface FaceVerificationProvider {
        VerificationStepResult verifyFace(long studentUserId, String sessionId, String attemptId);
    }

    public interface LocationVerificationProvider {
        VerificationStepResult verifyLocation(long studentUserId, String sessionId, String attemptId);
    }

    public interface DeviceVerificationProvider {
        VerificationStepResult verifyDevice(long studentUserId, String studentEmail, String sessionId, String attemptId);
    }

    public interface FraudEvaluationProvider {
        FraudDecisionResult evaluate(FraudEvaluationInput input);
    }

    @Configuration
    static class FailClosedDefaultsConfig {

        @Bean
        @ConditionalOnMissingBean(FaceVerificationProvider.class)
        FaceVerificationProvider failClosedFaceProvider() {
            return (studentUserId, sessionId, attemptId) -> VerificationStepResult.unavailable("Face");
        }

        @Bean
        @ConditionalOnMissingBean(LocationVerificationProvider.class)
        LocationVerificationProvider failClosedLocationProvider() {
            return (studentUserId, sessionId, attemptId) -> VerificationStepResult.unavailable("Location");
        }

        @Bean
        @ConditionalOnMissingBean(DeviceVerificationProvider.class)
        DeviceVerificationProvider failClosedDeviceProvider() {
            return (studentUserId, studentEmail, sessionId, attemptId) -> VerificationStepResult.unavailable("Device");
        }

        @Bean
        @ConditionalOnMissingBean(FraudEvaluationProvider.class)
        FraudEvaluationProvider failClosedFraudProvider() {
            return input -> FraudDecisionResult.unavailable();
        }
    }
}
