package com.smartattendance.cloud.device;

import com.smartattendance.cloud.audit.AuditLogService;
import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.student.StudentRepository;
import com.smartattendance.cloud.student.VerificationProviders.DeviceVerificationProvider;
import com.smartattendance.cloud.student.VerificationProviders.VerificationStepResult;
import com.smartattendance.cloud.device.DeviceDtos.DeviceSignalRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/**
 * Permanent device enrollment, verification, and admin reset service.
 * Implements DeviceVerificationProvider so StudentService orchestrates cleanly.
 * Authoritative store: attendance_device_db.device_enrollments.
 *
 * Security note: Browser fingerprints are convenience anti-proxy signals and are
 * NOT unforgeable proof of hardware ownership (future hardening: WebAuthn / device-bound keys).
 */
@Service
public class DeviceService implements DeviceVerificationProvider {

    private static final Logger log = LoggerFactory.getLogger(DeviceService.class);

    private final DeviceRepository repo;
    private final StudentRepository studentRepo;
    private final AuditLogService audit;

    public DeviceService(DeviceRepository repo, StudentRepository studentRepo, AuditLogService audit) {
        this.repo = repo;
        this.studentRepo = studentRepo;
        this.audit = audit;
    }

    @Transactional
    public Map<String, Object> enrollDevice(CloudUserPrincipal actor, DeviceSignalRequest req) {
        Map<String, Object> student = requireActiveStudentReady(actor);
        long studentProfileId = ((Number) student.get("id")).longValue();
        if (req == null || req.isMissingCoreSignals()) {
            logAttempt(null, null, actor.userId(), actor.email(), null, null,
                    req != null ? req.resolvedLabel() : null, "INVALID_REQUEST", "Incomplete device signal payload.");
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_DEVICE_PAYLOAD",
                    "Invalid or incomplete device signal payload.");
        }

        String hash = computeDeviceFingerprintHash(req);
        String label = req.resolvedLabel();

        // Cross-account collision guard (ignore RESET_PENDING_* invalidated hashes)
        Optional<Map<String, Object>> byHash = repo.findEnrollmentByFingerprintHash(hash);
        if (byHash.isPresent()) {
            String ownerEmail = DeviceRepository.str(byHash.get().get("student_email"), "");
            String ownerStatus = DeviceRepository.str(byHash.get().get("status"), "").toUpperCase(Locale.ROOT);
            if (!ownerEmail.equalsIgnoreCase(actor.email()) && "COMPLETED".equals(ownerStatus)) {
                logAttempt(req.attemptId(), req.sessionId(), actor.userId(), actor.email(),
                        hash, hash, label, "DEVICE_MISMATCH",
                        "Device already registered to another student account.");
                throw new CloudApiException(HttpStatus.CONFLICT, "DEVICE_ALREADY_BOUND",
                        "This device is already registered to another student account.");
            }
        }

        Optional<Map<String, Object>> existingOpt = repo.findEnrollmentByEmail(actor.email());
        if (existingOpt.isPresent()) {
            Map<String, Object> existing = existingOpt.get();
            long existingId = ((Number) existing.get("id")).longValue();
            String existingStatus = DeviceRepository.str(existing.get("status"), "").toUpperCase(Locale.ROOT);
            String existingHash = DeviceRepository.str(existing.get("device_fingerprint_hash"), "");
            boolean activeBinding = isActiveBinding(existingStatus, existingHash);

            if (activeBinding && !constantTimeEquals(existingHash, hash)) {
                logAttempt(req.attemptId(), req.sessionId(), actor.userId(), actor.email(),
                        hash, existingHash, label, "DEVICE_MISMATCH",
                        "Blocked silent device re-enrollment; administrator reset required.");
                throw new CloudApiException(HttpStatus.CONFLICT, "DEVICE_CHANGE_REQUIRES_RESET",
                        "A different device is already bound to your account. Request an administrator device reset before enrolling a new device.");
            }
            repo.updateEnrollmentCompleted(existingId, actor.userId(), hash, label);
        } else {
            try {
                repo.insertEnrollment(actor.userId(), actor.email(), hash, label);
            } catch (DuplicateKeyException ex) {
                throw new CloudApiException(HttpStatus.CONFLICT, "DEVICE_ENROLLMENT_CONFLICT",
                        "Device enrollment changed concurrently. Please retry.");
            }
        }

        String enrollmentStatus = repo.syncStudentEnrollmentStatus(studentProfileId, actor.email());
        logAttempt(req.attemptId(), req.sessionId(), actor.userId(), actor.email(),
                hash, hash, label, "DEVICE_ENROLLED", "Device enrolled/confirmed successfully.");
        log.info("Device enrollment completed for userId={} enrollmentStatus={}", actor.userId(), enrollmentStatus);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "COMPLETED");
        out.put("enrolled", true);
        out.put("deviceLabel", label);
        out.put("enrollmentStatus", enrollmentStatus);
        out.put("message", "Device enrolled successfully.");
        return out;
    }

    @Transactional
    public Map<String, Object> verifyDeviceEndpoint(CloudUserPrincipal actor, DeviceSignalRequest req) {
        requireActiveStudentReady(actor);
        String sessionId = req != null ? blankToNull(req.sessionId()) : null;
        String attemptId = req != null ? blankToNull(req.attemptId()) : null;

        if (req == null || req.isMissingCoreSignals()) {
            logAttempt(attemptId, sessionId, actor.userId(), actor.email(),
                    null, null, req != null ? req.resolvedLabel() : null,
                    "INVALID_REQUEST", "Invalid or incomplete device signal payload.");
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_DEVICE_PAYLOAD",
                    "Invalid or incomplete device signal payload.");
        }

        // Validate session + attempt binding when provided
        if (sessionId != null && attemptId != null) {
            studentRepo.findAttemptByAttemptId(attemptId, actor.userId())
                    .filter(a -> sessionId.equalsIgnoreCase(DeviceRepository.str(a.get("session_id"), "")))
                    .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "ATTEMPT_NOT_FOUND",
                            "Verification attempt not found for this student and session."));
        }

        String submittedHash = computeDeviceFingerprintHash(req);
        String label = req.resolvedLabel();

        Optional<Map<String, Object>> enrolledOpt = repo.findEnrollmentByEmail(actor.email());
        if (enrolledOpt.isEmpty()) {
            logAttempt(attemptId, sessionId, actor.userId(), actor.email(),
                    submittedHash, null, label, "NOT_ENROLLED", "No device enrollment found.");
            syncAttemptStatus(attemptId, actor.userId(), sessionId, "NOT_ENROLLED");
            return buildVerifyResponse("NOT_ENROLLED", "NOT_ENROLLED", false, false,
                    "No active device enrollment found. Complete device enrollment first.");
        }

        Map<String, Object> enrolled = enrolledOpt.get();
        String enrolledStatus = DeviceRepository.str(enrolled.get("status"), "").toUpperCase(Locale.ROOT);
        String enrolledHash = DeviceRepository.str(enrolled.get("device_fingerprint_hash"), "");

        if ("RESET_REQUIRED".equals(enrolledStatus) || enrolledHash.toUpperCase(Locale.ROOT).startsWith("RESET_PENDING_")) {
            logAttempt(attemptId, sessionId, actor.userId(), actor.email(),
                    submittedHash, enrolledHash, label, "RESET_REQUIRED", "Device binding is reset-pending.");
            syncAttemptStatus(attemptId, actor.userId(), sessionId, "RESET_REQUIRED");
            return buildVerifyResponse("RESET_REQUIRED", "RESET_REQUIRED", false, false,
                    "Your device binding was reset. Please re-enroll your current device.");
        }

        if (!isActiveBinding(enrolledStatus, enrolledHash)) {
            logAttempt(attemptId, sessionId, actor.userId(), actor.email(),
                    submittedHash, enrolledHash, label, "NOT_ENROLLED", "Device enrollment is not active.");
            syncAttemptStatus(attemptId, actor.userId(), sessionId, "NOT_ENROLLED");
            return buildVerifyResponse("NOT_ENROLLED", "NOT_ENROLLED", false, false,
                    "Device enrollment is inactive or incomplete.");
        }

        if (constantTimeEquals(enrolledHash, submittedHash)) {
            boolean alreadyLoggedForAttempt = false;
            if (attemptId != null && sessionId != null) {
                Optional<Map<String, Object>> prevOpt = repo.findLatestVerificationForAttempt(actor.userId(), sessionId, attemptId);
                if (prevOpt.isPresent()) {
                    Map<String, Object> prev = prevOpt.get();
                    String prevStatus = DeviceRepository.str(prev.get("status"), "").toUpperCase(Locale.ROOT);
                    String prevSubmitted = DeviceRepository.str(prev.get("submitted_fingerprint_hash"), "");
                    String prevEnrolled = DeviceRepository.str(prev.get("enrolled_fingerprint_hash"), "");
                    alreadyLoggedForAttempt = "DEVICE_RECOGNIZED".equals(prevStatus)
                            && constantTimeEquals(prevSubmitted, submittedHash)
                            && constantTimeEquals(prevEnrolled, enrolledHash);
                }
            }
            if (!alreadyLoggedForAttempt) {
                logAttempt(attemptId, sessionId, actor.userId(), actor.email(),
                        submittedHash, enrolledHash, label, "DEVICE_RECOGNIZED", "Device fingerprint matched registered binding.");
                log.info("Device verification matched for userId={}", actor.userId());
            } else {
                log.debug("Suppressed duplicate DEVICE_RECOGNIZED log for already-verified attemptId={}", attemptId);
            }
            syncAttemptStatus(attemptId, actor.userId(), sessionId, "DEVICE_RECOGNIZED");
            return buildVerifyResponse("DEVICE_VALID", "DEVICE_RECOGNIZED", true, false,
                    "Device fingerprint verified successfully.");
        }

        logAttempt(attemptId, sessionId, actor.userId(), actor.email(),
                submittedHash, enrolledHash, label, "DEVICE_MISMATCH", "Submitted device fingerprint does not match registered binding.");
        syncAttemptStatus(attemptId, actor.userId(), sessionId, "DEVICE_MISMATCH");
        log.info("Device verification mismatch for userId={}", actor.userId());
        return buildVerifyResponse("DEVICE_MISMATCH", "DEVICE_MISMATCH", false, true,
                "Registered device mismatch detected. Request an administrator device reset if you changed devices.");
    }

    /**
     * Admin-only device reset: invalidates binding immediately while preserving
     * enrollment & verification history and writing an append-only audit log entry.
     */
    @Transactional
    public Map<String, Object> resetStudentDeviceByAdmin(CloudUserPrincipal admin, long studentIdOrUserId, String reason) {
        if (reason == null || reason.trim().length() < 5) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_REASON",
                    "An explicit reason (at least 5 characters) is required for device reset.");
        }
        Map<String, Object> student = repo.findStudentByIdOrUserId(studentIdOrUserId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student not found."));
        long studentProfileId = ((Number) student.get("id")).longValue();
        long studentUserId = ((Number) student.get("user_id")).longValue();
        String studentEmail = DeviceRepository.str(student.get("email"), "");

        Optional<Map<String, Object>> enrollOpt = repo.findEnrollmentByEmail(studentEmail);
        String prevHash = null;
        if (enrollOpt.isPresent()) {
            long enrollId = ((Number) enrollOpt.get().get("id")).longValue();
            prevHash = DeviceRepository.str(enrollOpt.get().get("device_fingerprint_hash"), null);
            String resetMarker = "RESET_PENDING_" + UUID.randomUUID().toString().replace("-", "");
            repo.invalidateEnrollmentForReset(enrollId, resetMarker);
        }

        logAttempt(null, null, studentUserId, studentEmail,
                null, prevHash, null, "RESET_REQUIRED", "Admin reset: " + reason.trim());
        String newEnrollmentStatus = repo.syncStudentEnrollmentStatus(studentProfileId, studentEmail);
        audit.record(admin, "DEVICE_RESET", "STUDENT", String.valueOf(studentProfileId),
                "Reset device binding for student userId=" + studentUserId + ". Reason: " + reason.trim());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("studentId", studentProfileId);
        out.put("studentUserId", studentUserId);
        out.put("deviceEnrollmentStatus", "RESET_REQUIRED");
        out.put("enrollmentStatus", newEnrollmentStatus);
        out.put("reason", reason.trim());
        out.put("message", "Device binding invalidated. Student must re-enroll their device before attendance.");
        return out;
    }

    /**
     * Concrete DeviceVerificationProvider invoked by StudentService.evaluateAttendance().
     * Reads attempt-bound server record only — never trusts client claims.
     */
    @Override
    public VerificationStepResult verifyDevice(long studentUserId, String studentEmail, String sessionId, String attemptId) {
        boolean required = repo.isRequireDeviceVerification();
        Optional<Map<String, Object>> latestOpt = repo.findLatestVerificationForAttempt(studentUserId, sessionId, attemptId);

        if (latestOpt.isEmpty()) {
            if (!required) {
                return new VerificationStepResult("DEVICE_NOT_REQUIRED", true, true, false,
                        "Device verification disabled by administrator setting.");
            }
            return new VerificationStepResult("NOT_AVAILABLE", false, false, true,
                    "Device verification has not been completed for this attempt.");
        }

        String status = DeviceRepository.str(latestOpt.get().get("status"), "DEVICE_MISMATCH").toUpperCase(Locale.ROOT);
        if ("DEVICE_RECOGNIZED".equals(status) || "DEVICE_VALID".equals(status)) {
            return new VerificationStepResult("DEVICE_VALID", true, true, false,
                    "Device fingerprint matched registered binding.");
        }
        if (!required) {
            return new VerificationStepResult("DEVICE_NOT_REQUIRED", true, true, false,
                    "Device verification optional per administrator policy (recorded status: " + status + ").");
        }
        return new VerificationStepResult(status, false, true, false,
                "Device verification did not pass (" + status + ").");
    }

    // ================= HELPERS =================

    private Map<String, Object> requireActiveStudentReady(CloudUserPrincipal actor) {
        Map<String, Object> stu = studentRepo.findStudentByUserId(actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student profile not found."));
        if (!"ACTIVE".equalsIgnoreCase(DeviceRepository.str(stu.get("status"), ""))) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Student account is inactive.");
        }
        if (studentRepo.isMustChangePassword(actor.userId())) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
                    "Complete mandatory password change first.");
        }
        return stu;
    }

    private void syncAttemptStatus(String attemptId, long studentUserId, String sessionId, String status) {
        if (attemptId != null && sessionId != null) {
            repo.updateAttemptDeviceStatus(attemptId, studentUserId, sessionId, status);
        }
    }

    private void logAttempt(String attendanceAttemptId, String sessionId, long studentUserId, String email,
                            String submittedHash, String enrolledHash, String label, String status, String reason) {
        String id = "DEV_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        repo.insertVerificationAttempt(id, attendanceAttemptId, sessionId, studentUserId, email,
                submittedHash, enrolledHash, label, status, reason);
    }

    /** Exact 8-attribute canonical SHA-256 fingerprint format (dev_v1_<hex>) matching original device-service. */
    public static String computeDeviceFingerprintHash(DeviceSignalRequest dto) {
        String canonical = safe(dto.userAgent()) + "|" +
                safe(dto.platform()) + "|" +
                safe(dto.language()) + "|" +
                safe(dto.screenDimensions()) + "|" +
                safe(dto.timezone()) + "|" +
                safe(dto.hardwareConcurrency()) + "|" +
                safe(dto.deviceMemory()) + "|" +
                safe(dto.touchSupport());
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return "dev_v1_" + HexFormat.of().formatHex(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable.", e);
        }
    }

    private static boolean isActiveBinding(String status, String hash) {
        return "COMPLETED".equalsIgnoreCase(status)
                && hash != null && !hash.isBlank()
                && !hash.toUpperCase(Locale.ROOT).startsWith("RESET_PENDING_");
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<String, Object> buildVerifyResponse(String status, String rawStatus, boolean verified,
                                                           boolean deviceChanged, String message) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", status);
        out.put("rawStatus", rawStatus);
        out.put("verified", verified);
        if (deviceChanged) out.put("deviceChanged", true);
        out.put("message", message);
        return out;
    }

    private static String safe(String v) { return v == null ? "" : v.trim(); }
    private static String blankToNull(String v) { return (v == null || v.isBlank()) ? null : v.trim(); }
}
