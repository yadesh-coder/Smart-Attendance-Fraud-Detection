package com.smartattendance.device.service;

import com.smartattendance.device.dto.DeviceEnrollmentResponse;
import com.smartattendance.device.dto.DeviceSignalDto;
import com.smartattendance.device.entity.DeviceEnrollmentEntity;
import com.smartattendance.device.entity.DeviceVerificationAttemptEntity;
import com.smartattendance.device.exception.DeviceProcessingException;
import com.smartattendance.device.repository.DeviceEnrollmentRepository;
import com.smartattendance.device.repository.DeviceVerificationAttemptRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Service
public class DeviceProcessingService {

    private final DeviceEnrollmentRepository repository;
    private final DeviceVerificationAttemptRepository attemptRepository;
    private final StudentServiceClient studentServiceClient;
    private final AttendanceServiceClient attendanceServiceClient;

    public DeviceProcessingService(DeviceEnrollmentRepository repository,
                                   DeviceVerificationAttemptRepository attemptRepository,
                                   StudentServiceClient studentServiceClient,
                                   AttendanceServiceClient attendanceServiceClient) {
        this.repository = repository;
        this.attemptRepository = attemptRepository;
        this.studentServiceClient = studentServiceClient;
        this.attendanceServiceClient = attendanceServiceClient;
    }

    @Transactional(noRollbackFor = DeviceProcessingException.class)
    public DeviceEnrollmentResponse processDeviceEnrollment(DeviceSignalDto dto, String studentEmail, String bearerToken) {
        return processDeviceEnrollment(dto, null, studentEmail, bearerToken);
    }

    @Transactional(noRollbackFor = DeviceProcessingException.class)
    public DeviceEnrollmentResponse processDeviceEnrollment(DeviceSignalDto dto, Long studentUserId, String studentEmail, String bearerToken) {
        if (studentEmail == null || studentEmail.isBlank()) {
            throw new DeviceProcessingException("Authenticated student identity required.", HttpStatus.UNAUTHORIZED);
        }

        if (dto == null || isPayloadInvalid(dto)) {
            saveAttempt(null, null, studentUserId, studentEmail, null, null,
                    dto != null ? dto.getDeviceLabel() : null,
                    "INVALID_REQUEST", "Invalid or incomplete device signal payload during enrollment.");
            throw new DeviceProcessingException("Invalid or incomplete device signal payload.", HttpStatus.BAD_REQUEST);
        }

        // 1. Normalize Signals into Canonical Representation
        String canonicalSignals = buildCanonicalSignals(dto);

        // 2. Generate Privacy-Preserving Cryptographic Hash (SHA-256)
        String deviceFingerprintHash = generateDeviceFingerprintHash(canonicalSignals, studentEmail);

        // 3. Resolve Device Label
        String deviceLabel = dto.getDeviceLabel();
        if (deviceLabel == null || deviceLabel.isBlank()) {
            deviceLabel = (dto.getPlatform() != null ? dto.getPlatform() : "Web") + " Browser";
        }

        // 4. Cross-Account Conflict Handling
        Optional<DeviceEnrollmentEntity> existingWithSameHash = repository.findByDeviceFingerprintHash(deviceFingerprintHash);
        if (existingWithSameHash.isPresent()) {
            DeviceEnrollmentEntity existing = existingWithSameHash.get();
            if (!existing.getStudentEmail().equalsIgnoreCase(studentEmail)) {
                saveAttempt(dto.getAttemptId(), dto.getSessionId(), studentUserId, studentEmail,
                        deviceFingerprintHash, existing.getDeviceFingerprintHash(), deviceLabel,
                        "DEVICE_MISMATCH", "Attempted enrollment of device already registered to another student account.");
                throw new DeviceProcessingException("This device is already registered to another student account.", HttpStatus.CONFLICT);
            }
        }

        // 5. Prevent Silent Overwrite if Student Already Has a Completed Different Device Binding
        Optional<DeviceEnrollmentEntity> existingStudentBinding = repository.findByStudentEmailIgnoreCase(studentEmail);
        if (existingStudentBinding.isPresent()) {
            DeviceEnrollmentEntity existing = existingStudentBinding.get();
            boolean isActiveBinding = "COMPLETED".equalsIgnoreCase(existing.getStatus())
                    && existing.getDeviceFingerprintHash() != null
                    && !existing.getDeviceFingerprintHash().isBlank();
            if (isActiveBinding && !existing.getDeviceFingerprintHash().equalsIgnoreCase(deviceFingerprintHash)) {
                saveAttempt(dto.getAttemptId(), dto.getSessionId(), studentUserId, studentEmail,
                        deviceFingerprintHash, existing.getDeviceFingerprintHash(), deviceLabel,
                        "DEVICE_MISMATCH", "Blocked silent device re-enrollment; faculty reset approval is required for a changed device.");
                throw new DeviceProcessingException(
                        "A different device is already bound to your account. Contact faculty to approve a device reset before enrolling a new device.",
                        HttpStatus.CONFLICT
                );
            }
        }

        // 6. Save or Confirm Student Device Enrollment Entity (fresh or RESET_REQUIRED or idempotent same device)
        final String hash = deviceFingerprintHash;
        final String label = deviceLabel;
        DeviceEnrollmentEntity entity = existingStudentBinding
                .orElseGet(() -> new DeviceEnrollmentEntity(studentEmail, hash, label));

        if (studentUserId != null) {
            entity.setStudentUserId(studentUserId);
        }
        entity.setDeviceFingerprintHash(deviceFingerprintHash);
        entity.setDeviceLabel(deviceLabel);
        entity.setStatus("COMPLETED");
        if (entity.getEnrolledAt() == null) {
            entity.setEnrolledAt(LocalDateTime.now());
        }
        entity.setUpdatedAt(LocalDateTime.now());
        repository.save(entity);

        saveAttempt(dto.getAttemptId(), dto.getSessionId(), studentUserId, studentEmail,
                deviceFingerprintHash, deviceFingerprintHash, deviceLabel,
                "DEVICE_ENROLLED", "Device enrolled/confirmed successfully.");

        // 7. Notify Student Service via Internal REST Client (authenticated via X-Service-Auth)
        studentServiceClient.registerDeviceEnrollment(studentEmail, deviceFingerprintHash, deviceLabel, bearerToken);

        // 8. Return Safe Response (Privacy Rule: Never expose raw signals or fingerprint hash)
        return new DeviceEnrollmentResponse("COMPLETED", "Device enrolled successfully.", true);
    }

    @Transactional(noRollbackFor = DeviceProcessingException.class)
    public java.util.Map<String, Object> verifyDevice(DeviceSignalDto dto, String studentEmail, String bearerToken) {
        return verifyDevice(dto, null, studentEmail, bearerToken);
    }

    @Transactional(noRollbackFor = DeviceProcessingException.class)
    public java.util.Map<String, Object> verifyDevice(DeviceSignalDto dto, Long studentUserId, String studentEmail, String bearerToken) {
        if (studentEmail == null || studentEmail.isBlank()) {
            throw new DeviceProcessingException("Authenticated student identity required.", HttpStatus.UNAUTHORIZED);
        }

        String sessionId = dto != null ? dto.getSessionId() : null;
        String attemptId = dto != null ? dto.getAttemptId() : null;

        if (dto == null || isPayloadInvalid(dto)) {
            saveAttempt(attemptId, sessionId, studentUserId, studentEmail, null, null,
                    dto != null ? dto.getDeviceLabel() : null,
                    "INVALID_REQUEST", "Invalid or incomplete device signal payload.");
            throw new DeviceProcessingException("Invalid or incomplete device signal payload.", HttpStatus.BAD_REQUEST);
        }

        String canonicalSignals = buildCanonicalSignals(dto);
        String deviceFingerprintHash = generateDeviceFingerprintHash(canonicalSignals, studentEmail);
        String deviceLabel = dto.getDeviceLabel();

        Optional<DeviceEnrollmentEntity> existing = repository.findByStudentEmailIgnoreCase(studentEmail);
        if (existing.isEmpty() || !"COMPLETED".equalsIgnoreCase(existing.get().getStatus())
                || existing.get().getDeviceFingerprintHash() == null
                || existing.get().getDeviceFingerprintHash().isBlank()) {
            saveAttempt(attemptId, sessionId, studentUserId, studentEmail,
                    deviceFingerprintHash, null, deviceLabel,
                    "NOT_ENROLLED", "Student does not have an active completed device enrollment.");
            recordDeviceSignalIfSession(sessionId, attemptId, studentUserId, "NOT_ENROLLED", bearerToken);
            return java.util.Map.of(
                    "status", "NOT_ENROLLED",
                    "rawStatus", "NOT_ENROLLED",
                    "verified", false,
                    "message", "Student has not enrolled any active device or a faculty-approved device re-enrollment is pending."
            );
        }

        DeviceEnrollmentEntity enrolled = existing.get();
        if (enrolled.getDeviceFingerprintHash().equalsIgnoreCase(deviceFingerprintHash)) {
            saveAttempt(attemptId, sessionId, studentUserId, studentEmail,
                    deviceFingerprintHash, enrolled.getDeviceFingerprintHash(), deviceLabel,
                    "DEVICE_RECOGNIZED", "Device fingerprint matched registered enrollment.");
            recordDeviceSignalIfSession(sessionId, attemptId, studentUserId, "DEVICE_RECOGNIZED", bearerToken);
            return java.util.Map.of(
                    "status", "DEVICE_VALID",
                    "rawStatus", "DEVICE_RECOGNIZED",
                    "verified", true,
                    "message", "Device fingerprint verified successfully."
            );
        } else {
            saveAttempt(attemptId, sessionId, studentUserId, studentEmail,
                    deviceFingerprintHash, enrolled.getDeviceFingerprintHash(), deviceLabel,
                    "DEVICE_MISMATCH", "Submitted device fingerprint does not match registered device.");
            recordDeviceSignalIfSession(sessionId, attemptId, studentUserId, "DEVICE_MISMATCH", bearerToken);
            return java.util.Map.of(
                    "status", "DEVICE_MISMATCH",
                    "rawStatus", "DEVICE_MISMATCH",
                    "verified", false,
                    "deviceChanged", true,
                    "message", "Registered device mismatch detected. Existing binding was preserved; request a faculty-approved device reset if you changed devices."
            );
        }
    }

    private void recordDeviceSignalIfSession(String sessionId, String attemptId, Long studentUserId, String status, String bearerToken) {
        if (sessionId != null && !sessionId.isBlank()) {
            attendanceServiceClient.recordDeviceSignal(sessionId, attemptId, studentUserId, status, bearerToken);
        }
    }

    private void saveAttempt(String attendanceAttemptId, String sessionId, Long studentUserId,
                             String studentEmail, String submittedHash, String enrolledHash,
                             String deviceLabel, String status, String reason) {
        String devAttemptId = "DEV_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        DeviceVerificationAttemptEntity log = new DeviceVerificationAttemptEntity(
                devAttemptId, attendanceAttemptId, sessionId, studentUserId,
                studentEmail, submittedHash, enrolledHash, deviceLabel, status, reason
        );
        attemptRepository.save(log);
    }

    private boolean isPayloadInvalid(DeviceSignalDto dto) {
        return (dto.getUserAgent() == null || dto.getUserAgent().isBlank()) &&
               (dto.getPlatform() == null || dto.getPlatform().isBlank()) &&
               (dto.getScreenDimensions() == null || dto.getScreenDimensions().isBlank());
    }

    private String buildCanonicalSignals(DeviceSignalDto dto) {
        StringBuilder sb = new StringBuilder();
        sb.append(dto.getUserAgent() != null ? dto.getUserAgent().trim() : "").append("|");
        sb.append(dto.getPlatform() != null ? dto.getPlatform().trim() : "").append("|");
        sb.append(dto.getLanguage() != null ? dto.getLanguage().trim() : "").append("|");
        sb.append(dto.getScreenDimensions() != null ? dto.getScreenDimensions().trim() : "").append("|");
        sb.append(dto.getTimezone() != null ? dto.getTimezone().trim() : "").append("|");
        sb.append(dto.getHardwareConcurrency() != null ? dto.getHardwareConcurrency().trim() : "").append("|");
        sb.append(dto.getDeviceMemory() != null ? dto.getDeviceMemory().trim() : "").append("|");
        sb.append(dto.getTouchSupport() != null ? dto.getTouchSupport().trim() : "");
        return sb.toString();
    }

    private String generateDeviceFingerprintHash(String canonicalSignals, String studentEmail) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            md.update(canonicalSignals.getBytes(StandardCharsets.UTF_8));
            byte[] hash = md.digest();

            StringBuilder sb = new StringBuilder("dev_v1_");
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return "dev_v1_" + System.currentTimeMillis() + "_" + Math.abs(canonicalSignals.hashCode());
        }
    }
}
