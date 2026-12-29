package com.smartattendance.cloud.location;

import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.faculty.FacultyService;
import com.smartattendance.cloud.location.LocationDtos.LocationVerifyRequest;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.student.StudentRepository;
import com.smartattendance.cloud.student.VerificationProviders.LocationVerificationProvider;
import com.smartattendance.cloud.student.VerificationProviders.VerificationStepResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.*;

/**
 * Permanent server-authoritative GPS geofencing service.
 * Implements LocationVerificationProvider for StudentService orchestration.
 * Preserves exact original Haversine distance and accuracy-margin policy.
 * Privacy rule: raw GPS coordinates are NEVER logged, returned, or stored.
 *
 * Security note: Browser geolocation can be spoofed by rooted/mock-GPS clients;
 * GPS is combined with QR, device binding, face biometrics, and fraud rules.
 */
@Service
public class LocationService implements LocationVerificationProvider {

    private static final Logger log = LoggerFactory.getLogger(LocationService.class);

    public static final double MAX_ACCURACY_THRESHOLD_METERS = 200.0;
    private static final double GOOD_ACCURACY_METERS = 30.0;
    private static final double MODERATE_ACCURACY_METERS = 75.0;
    private static final double BOUNDARY_RATIO = 0.80;
    private static final double BOUNDARY_BUFFER_METERS = 15.0;
    private static final long MAX_AGE_MS = 300_000L;        // 5 minutes
    private static final long MAX_FUTURE_SKEW_MS = 60_000L; // 1 minute
    private static final int EARTH_RADIUS_METERS = 6371000;
    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    public static final String R4_UNCERTAIN_CODE = "R4_LOCATION_UNCERTAIN_RETRYABLE";

    private final LocationRepository repo;
    private final StudentRepository studentRepo;
    private final FacultyService facultyService;

    public LocationService(LocationRepository repo, StudentRepository studentRepo, FacultyService facultyService) {
        this.repo = repo;
        this.studentRepo = studentRepo;
        this.facultyService = facultyService;
    }

    @Transactional
    public Map<String, Object> verifyLocationEndpoint(CloudUserPrincipal actor, LocationVerifyRequest req) {
        Map<String, Object> student = requireActiveStudentReady(actor);
        String rawSessionId = req.sessionId().trim();
        String attemptId = blankToNull(req.attemptId());

        // Resolve & reconcile session first
        Map<String, Object> session = repo.findSessionReferenceForVerification(rawSessionId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Attendance session not found."));
        if (session.get("faculty_user_id") instanceof Number n) {
            facultyService.reconcileExpiredSessionsForFaculty(n.longValue());
        }
        session = repo.findSessionReferenceForVerification(rawSessionId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Attendance session not found."));
        String canonicalSessionId = LocationRepository.str(session.get("session_id"), rawSessionId);
        String sessStatus = LocationRepository.str(session.get("status"), "").toUpperCase(Locale.ROOT);
        if ("CANCELLED".equals(sessStatus)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_CANCELLED", "Attendance session was cancelled.");
        }
        if ("CLOSED".equals(sessStatus) || "EXPIRED".equals(sessStatus) || isSessionExpired(session, ZonedDateTime.now(IST))) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_EXPIRED", "Attendance session has closed or expired.");
        }
        if (!"LIVE".equals(sessStatus) && !"ACTIVE".equals(sessStatus)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_NOT_LIVE", "Attendance session is not active.");
        }

        // Verify student eligibility for the session's subject
        verifyStudentEligibility(actor.userId(), student, session);

        // Verify attempt binding when provided
        if (attemptId != null) {
            studentRepo.findAttemptByAttemptId(attemptId, actor.userId())
                    .filter(a -> canonicalSessionId.equalsIgnoreCase(LocationRepository.str(a.get("session_id"), "")))
                    .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "ATTEMPT_NOT_FOUND",
                            "Verification attempt not found for this student and session."));
        }

        Double lat = req.latitude();
        Double lon = req.longitude();
        Double accuracy = req.accuracy();
        Long ts = req.timestamp();

        // 1. Coordinate validity
        if (!isFinite(lat) || !isFinite(lon) || lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            return recordAndBuild(attemptId, actor, canonicalSessionId, null, null, ts,
                    "LOCATION_INVALID", false, "Latitude or longitude coordinates are invalid or out of range.",
                    null, null, true, "INVALID_COORDINATES");
        }

        // 2. Accuracy presence & finiteness (never fabricate default accuracy)
        if (!isFinite(accuracy) || accuracy < 0.0) {
            return recordAndBuild(attemptId, actor, canonicalSessionId, null, null, ts,
                    "LOCATION_INVALID", false, "Location accuracy is missing or invalid.",
                    null, null, true, "MISSING_ACCURACY");
        }

        // 3. Timestamp freshness (anti-replay & future-skew guard)
        if (ts == null || ts <= 0) {
            return recordAndBuild(attemptId, actor, canonicalSessionId, accuracy, null, ts,
                    "LOCATION_INVALID", false, "Location timestamp is missing or invalid.",
                    null, null, true, "INVALID_TIMESTAMP");
        }
        long ageMs = System.currentTimeMillis() - ts;
        if (ageMs > MAX_AGE_MS || ageMs < -MAX_FUTURE_SKEW_MS) {
            String errCode = ageMs < -MAX_FUTURE_SKEW_MS ? "FUTURE_TIMESTAMP" : "STALE_LOCATION";
            return recordAndBuild(attemptId, actor, canonicalSessionId, accuracy, null, ts,
                    "LOCATION_STALE", false, "Location reading is stale or has an invalid clock timestamp. Please acquire a fresh location and retry.",
                    null, null, true, errCode);
        }

        // 4. Server-authoritative session reference coordinates & radius
        Double refLat = toDouble(session.get("latitude"));
        Double refLon = toDouble(session.get("longitude"));
        Double sessionRadius = toDouble(session.get("allowed_radius_meters"));
        Double allowedRadius = (isFinite(sessionRadius) && sessionRadius > 0.0)
                ? sessionRadius
                : repo.findConfiguredGeoFencingRadius();
        String refSource = LocationRepository.str(session.get("location_source"), "BROWSER_GPS");
        Double refAccuracy = "MANUAL_MAP".equalsIgnoreCase(refSource) ? null : toDouble(session.get("location_accuracy_meters"));

        if (!isFinite(refLat) || !isFinite(refLon) || !isFinite(allowedRadius) || allowedRadius <= 0.0) {
            return recordAndBuild(attemptId, actor, canonicalSessionId, accuracy, null, ts,
                    "SESSION_LOCATION_UNAVAILABLE", false, "Attendance session reference location is missing or invalid.",
                    allowedRadius, refAccuracy, true, "SESSION_LOCATION_UNAVAILABLE");
        }

        // 5. Poor student GPS accuracy -> retryable uncertain (never false-fraud!)
        if (accuracy > MAX_ACCURACY_THRESHOLD_METERS) {
            return recordAndBuild(attemptId, actor, canonicalSessionId, accuracy, null, ts,
                    "LOCATION_UNCERTAIN", false, "Your location accuracy is too low. Enable precise location and try again.",
                    allowedRadius, refAccuracy, true, R4_UNCERTAIN_CODE);
        }

        // 6. Server-authoritative Haversine distance
        double distanceMeters = calculateHaversineDistance(lat, lon, refLat, refLon);
        double roundedDistance = Math.round(distanceMeters * 100.0) / 100.0;

        double refErrComponent = (isFinite(refAccuracy) && refAccuracy > 0.0)
                ? Math.min(refAccuracy, MAX_ACCURACY_THRESHOLD_METERS) * 0.5
                : 0.0;
        double combinedHalfUncertainty = (accuracy * 0.5) + refErrComponent;

        String status;
        boolean verified;
        boolean retryable;
        String errorCode;
        String message;

        if (distanceMeters <= allowedRadius) {
            if (distanceMeters > (allowedRadius * BOUNDARY_RATIO)
                    && (distanceMeters + combinedHalfUncertainty) > (allowedRadius + BOUNDARY_BUFFER_METERS)) {
                status = "LOCATION_UNCERTAIN";
                verified = false;
                retryable = true;
                errorCode = R4_UNCERTAIN_CODE;
                message = "Location accuracy is uncertain near the attendance boundary. Move to clearer signal and retry.";
            } else {
                status = "LOCATION_VALID";
                verified = true;
                retryable = false;
                errorCode = null;
                message = "Location verified within session attendance area.";
            }
        } else {
            boolean heavyUncertaintyOverlap = (isFinite(refAccuracy) && refAccuracy > allowedRadius)
                    || ((accuracy > MODERATE_ACCURACY_METERS) && (distanceMeters - combinedHalfUncertainty) <= allowedRadius);
            if (heavyUncertaintyOverlap) {
                status = "LOCATION_UNCERTAIN";
                verified = false;
                retryable = true;
                errorCode = R4_UNCERTAIN_CODE;
                message = "Location accuracy is insufficient to confirm your position relative to the geofence. Please retry.";
            } else {
                status = "LOCATION_OUTSIDE_RADIUS";
                verified = false;
                retryable = false;
                errorCode = "OUTSIDE_RADIUS";
                message = "Your current location is outside the allowed attendance radius.";
            }
        }

        // Privacy: NEVER log raw latitude/longitude!
        log.info("Location verification: sessionId={}, radius={}m, accuracy={}m, distance={}m, status={}, verified={}",
                canonicalSessionId, allowedRadius, Math.round(accuracy * 10.0) / 10.0, roundedDistance, status, verified);

        return recordAndBuild(attemptId, actor, canonicalSessionId, accuracy, roundedDistance, ts,
                status, verified, message, allowedRadius, refAccuracy, retryable, errorCode);
    }

    /** Concrete LocationVerificationProvider reading attempt-bound persisted server record only. */
    @Override
    public VerificationStepResult verifyLocation(long studentUserId, String sessionId, String attemptId) {
        Optional<Map<String, Object>> latestOpt = repo.findLatestForAttempt(studentUserId, sessionId, attemptId);
        if (latestOpt.isEmpty()) {
            return new VerificationStepResult("NOT_AVAILABLE", false, false, true,
                    "Location verification has not been completed for this attempt.");
        }
        String status = LocationRepository.str(latestOpt.get().get("status"), "LOCATION_INVALID").toUpperCase(Locale.ROOT);
        if ("LOCATION_VALID".equals(status)) {
            return new VerificationStepResult("LOCATION_VALID", true, true, false,
                    "Location verified within session attendance area.");
        }
        boolean retryable = "LOCATION_UNCERTAIN".equals(status) || "LOCATION_STALE".equals(status)
                || "SESSION_LOCATION_UNAVAILABLE".equals(status);
        return new VerificationStepResult(status, false, true, retryable,
                retryable ? R4_UNCERTAIN_CODE : "Location verification failed (" + status + ").");
    }

    // ================= PURE CALCULATION HELPERS =================

    public static double calculateHaversineDistance(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                        Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }

    public static String classifyAccuracyQuality(Double accuracyMeters) {
        if (!isFinite(accuracyMeters) || accuracyMeters < 0) return "UNKNOWN";
        if (accuracyMeters <= GOOD_ACCURACY_METERS) return "HIGH";
        if (accuracyMeters <= MODERATE_ACCURACY_METERS) return "MODERATE";
        if (accuracyMeters <= MAX_ACCURACY_THRESHOLD_METERS) return "LOW";
        return "POOR";
    }

    // ================= INTERNAL HELPERS =================

    private Map<String, Object> recordAndBuild(
            String attendanceAttemptId, CloudUserPrincipal actor, String sessionId,
            Double accuracy, Double distanceMeters, Long locationTs,
            String status, boolean verified, String message,
            Double allowedRadius, Double refAccuracy, boolean retryable, String errorCode
    ) {
        String locAttemptId = "LOC_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
        repo.insertVerificationAttemptMinimized(locAttemptId, attendanceAttemptId, actor.userId(), actor.email(),
                sessionId, accuracy, distanceMeters, locationTs, status);
        if (attendanceAttemptId != null) {
            repo.updateAttemptLocationStatus(attendanceAttemptId, actor.userId(), sessionId, status);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", status);
        res.put("verified", verified);
        res.put("message", message);
        res.put("distanceMeters", distanceMeters);
        res.put("allowedRadiusMeters", allowedRadius);
        res.put("accuracyMeters", accuracy);
        res.put("referenceAccuracyMeters", refAccuracy);
        res.put("locationQuality", classifyAccuracyQuality(accuracy));
        res.put("retryable", retryable);
        res.put("errorCode", errorCode);
        return res;
    }

    private Map<String, Object> requireActiveStudentReady(CloudUserPrincipal actor) {
        Map<String, Object> stu = studentRepo.findStudentByUserId(actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student profile not found."));
        if (!"ACTIVE".equalsIgnoreCase(LocationRepository.str(stu.get("status"), ""))) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Student account is inactive.");
        }
        if (studentRepo.isMustChangePassword(actor.userId())) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED",
                    "Complete mandatory password change first.");
        }
        return stu;
    }

    private void verifyStudentEligibility(long studentUserId, Map<String, Object> student, Map<String, Object> session) {
        String subId = LocationRepository.str(session.get("subject_id"), "");
        Map<String, Object> sub = studentRepo.findSubjectWithFaculty(subId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.FORBIDDEN, "STUDENT_INELIGIBLE", "Subject unavailable."));
        if (!"ACTIVE".equalsIgnoreCase(LocationRepository.str(sub.get("status"), ""))) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "STUDENT_INELIGIBLE", "Subject is inactive.");
        }
        List<Map<String, Object>> assignments = studentRepo.findActiveAssignmentsForSubject(subId);
        Instant createdAt = TimeUtils.toUtcInstant(session.get("created_at"));
        if (!assignments.isEmpty()) {
            boolean ok = assignments.stream().anyMatch(a -> {
                if (!(a.get("student_user_id") instanceof Number n) || n.longValue() != studentUserId) {
                    return false;
                }
                Instant assignedAt = TimeUtils.toUtcInstant(a.get("assigned_at"));
                return !(createdAt != null && assignedAt != null && assignedAt.isAfter(createdAt));
            });
            if (!ok) {
                throw new CloudApiException(HttpStatus.FORBIDDEN, "STUDENT_INELIGIBLE", "Not eligible for this attendance session.");
            }
            return;
        }
        boolean cohortOk = LocationRepository.str(student.get("department"), "").equalsIgnoreCase(LocationRepository.str(sub.get("department"), ""))
                && LocationRepository.str(student.get("academic_year"), "").equalsIgnoreCase(LocationRepository.str(sub.get("semester"), ""))
                && LocationRepository.str(student.get("section"), "").equalsIgnoreCase(LocationRepository.str(sub.get("section"), ""));
        if (!cohortOk) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "STUDENT_INELIGIBLE", "Not eligible for this attendance session.");
        }
    }

    private boolean isSessionExpired(Map<String, Object> s, ZonedDateTime nowIst) {
        try {
            LocalDate d = LocalDate.parse(LocationRepository.str(s.get("session_date"), ""));
            String endRaw = LocationRepository.str(s.get("end_time"), "");
            LocalTime t = LocalTime.parse(endRaw.length() >= 5 ? endRaw.substring(0, 5) : endRaw);
            return nowIst.isAfter(ZonedDateTime.of(d, t, IST));
        } catch (Exception ex) { return false; }
    }

    private static boolean isFinite(Double v) { return v != null && Double.isFinite(v); }
    private static Double toDouble(Object v) { return v instanceof Number n ? n.doubleValue() : null; }
    private static String blankToNull(String v) { return (v == null || v.isBlank()) ? null : v.trim(); }
}
