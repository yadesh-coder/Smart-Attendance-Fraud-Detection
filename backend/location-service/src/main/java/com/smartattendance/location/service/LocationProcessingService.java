package com.smartattendance.location.service;

import com.smartattendance.location.dto.AttendanceSessionDto;
import com.smartattendance.location.dto.LocationVerificationRequest;
import com.smartattendance.location.dto.LocationVerificationResponse;
import com.smartattendance.location.entity.LocationVerificationAttemptEntity;
import com.smartattendance.location.exception.LocationProcessingException;
import com.smartattendance.location.repository.LocationVerificationAttemptRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class LocationProcessingService {

    private static final Logger log = LoggerFactory.getLogger(LocationProcessingService.class);

    public static final double MAX_ACCURACY_THRESHOLD_METERS = 200.0;
    private static final double GOOD_ACCURACY_METERS = 30.0;
    private static final double MODERATE_ACCURACY_METERS = 75.0;
    private static final double BOUNDARY_RATIO = 0.80;
    private static final double BOUNDARY_BUFFER_METERS = 15.0;
    private static final long MAX_AGE_MS = 300_000L;       // 5 minutes
    private static final long MAX_FUTURE_SKEW_MS = 60_000L; // 1 minute
    private static final int EARTH_RADIUS_METERS = 6371000;

    private final LocationVerificationAttemptRepository repository;
    private final AttendanceServiceClient attendanceServiceClient;

    public LocationProcessingService(LocationVerificationAttemptRepository repository,
                                     AttendanceServiceClient attendanceServiceClient) {
        this.repository = repository;
        this.attendanceServiceClient = attendanceServiceClient;
    }

    public static String classifyAccuracyQuality(Double accuracyMeters) {
        if (accuracyMeters == null || Double.isNaN(accuracyMeters) || Double.isInfinite(accuracyMeters) || accuracyMeters < 0) {
            return "UNKNOWN";
        }
        if (accuracyMeters <= GOOD_ACCURACY_METERS) return "HIGH";
        if (accuracyMeters <= MODERATE_ACCURACY_METERS) return "MODERATE";
        if (accuracyMeters <= MAX_ACCURACY_THRESHOLD_METERS) return "LOW";
        return "POOR";
    }

    @Transactional
    public LocationVerificationResponse verifyLocation(LocationVerificationRequest request,
                                                       Long studentUserId,
                                                       String studentEmail,
                                                       String bearerToken) {
        // 1. Basic Request Validation
        if (request == null || request.getSessionId() == null || request.getSessionId().isBlank()) {
            throw new LocationProcessingException("Session ID is required for location verification.", HttpStatus.BAD_REQUEST);
        }

        Double lat = request.getLatitude();
        Double lon = request.getLongitude();
        String attendanceAttemptId = request.getAttemptId();
        Long locationTimestamp = request.getTimestamp();
        Double accuracy = request.getAccuracy();

        if (lat == null || Double.isNaN(lat) || Double.isInfinite(lat) || lat < -90.0 || lat > 90.0 ||
            lon == null || Double.isNaN(lon) || Double.isInfinite(lon) || lon < -180.0 || lon > 180.0) {
            String status = "LOCATION_INVALID";
            saveAttempt(attendanceAttemptId, studentUserId, studentEmail, request.getSessionId(), lat, lon, accuracy, null, locationTimestamp, status);
            attendanceServiceClient.updateLocationStatus(request.getSessionId(), attendanceAttemptId, studentUserId, status, bearerToken);
            return buildResponse(status, false, "Latitude or longitude coordinates are invalid or out of range.",
                    null, null, accuracy, null, true, "INVALID_COORDINATES");
        }

        // Reject missing or invalid GPS accuracy (never fabricate a default accuracy)
        if (accuracy == null || Double.isNaN(accuracy) || Double.isInfinite(accuracy) || accuracy < 0.0) {
            String status = "LOCATION_INVALID";
            saveAttempt(attendanceAttemptId, studentUserId, studentEmail, request.getSessionId(), lat, lon, accuracy, null, locationTimestamp, status);
            attendanceServiceClient.updateLocationStatus(request.getSessionId(), attendanceAttemptId, studentUserId, status, bearerToken);
            return buildResponse(status, false, "Location accuracy is missing or invalid.",
                    null, null, accuracy, null, true, "MISSING_ACCURACY");
        }

        // Require and validate GPS timestamp freshness (Anti-Replay / Staleness)
        if (locationTimestamp == null || locationTimestamp <= 0) {
            String status = "LOCATION_INVALID";
            saveAttempt(attendanceAttemptId, studentUserId, studentEmail, request.getSessionId(), lat, lon, accuracy, null, locationTimestamp, status);
            attendanceServiceClient.updateLocationStatus(request.getSessionId(), attendanceAttemptId, studentUserId, status, bearerToken);
            return buildResponse(status, false, "Location timestamp is missing or invalid.",
                    null, null, accuracy, null, true, "INVALID_TIMESTAMP");
        }
        long currentMs = System.currentTimeMillis();
        long ageMs = currentMs - locationTimestamp;
        if (ageMs > MAX_AGE_MS || ageMs < -MAX_FUTURE_SKEW_MS) {
            String status = "LOCATION_STALE";
            saveAttempt(attendanceAttemptId, studentUserId, studentEmail, request.getSessionId(), lat, lon, accuracy, null, locationTimestamp, status);
            attendanceServiceClient.updateLocationStatus(request.getSessionId(), attendanceAttemptId, studentUserId, status, bearerToken);
            return buildResponse(status, false, "Location reading is stale or has an invalid clock timestamp. Please acquire a fresh location and try again.",
                    null, null, accuracy, null, true, ageMs < -MAX_FUTURE_SKEW_MS ? "FUTURE_TIMESTAMP" : "STALE_LOCATION");
        }

        // 2. Fetch Session Details from Attendance Service
        AttendanceSessionDto session = attendanceServiceClient.getAttendanceSession(request.getSessionId(), bearerToken);
        if (session == null) {
            throw new LocationProcessingException("Attendance session not found: " + request.getSessionId(), HttpStatus.NOT_FOUND);
        }
        if (!"LIVE".equalsIgnoreCase(session.getStatus())) {
            throw new LocationProcessingException("Attendance session is not active (Status: " + session.getStatus() + ").", HttpStatus.BAD_REQUEST);
        }

        if (session.getLatitude() == null || session.getLongitude() == null || session.getAllowedRadiusMeters() == null || session.getAllowedRadiusMeters() <= 0.0) {
            String status = "SESSION_LOCATION_UNAVAILABLE";
            saveAttempt(attendanceAttemptId, studentUserId, studentEmail, request.getSessionId(), lat, lon, accuracy, null, locationTimestamp, status);
            attendanceServiceClient.updateLocationStatus(request.getSessionId(), attendanceAttemptId, studentUserId, status, bearerToken);
            return buildResponse(status, false, "Attendance session reference location is missing or invalid.",
                    null, session.getAllowedRadiusMeters(), accuracy, session.getLocationAccuracyMeters(), true, "SESSION_LOCATION_UNAVAILABLE");
        }

        double targetLat = session.getLatitude();
        double targetLon = session.getLongitude();
        double allowedRadius = session.getAllowedRadiusMeters();
        Double refAccuracy = "MANUAL_MAP".equalsIgnoreCase(session.getLocationSource())
                ? null
                : session.getLocationAccuracyMeters();

        // 3. Poor Student GPS Accuracy -> retryable LOCATION_UNCERTAIN (never mark OUTSIDE_RADIUS or PRESENT)
        if (accuracy > MAX_ACCURACY_THRESHOLD_METERS) {
            String status = "LOCATION_UNCERTAIN";
            saveAttempt(attendanceAttemptId, studentUserId, studentEmail, request.getSessionId(), lat, lon, accuracy, null, locationTimestamp, status);
            attendanceServiceClient.updateLocationStatus(request.getSessionId(), attendanceAttemptId, studentUserId, status, bearerToken);
            return buildResponse(status, false,
                    "Your location accuracy is too low. Enable precise location and try again.",
                    null, allowedRadius, accuracy, refAccuracy, true, "POOR_ACCURACY");
        }

        // 4. Server-Authoritative Haversine Distance Calculation
        double actualDistanceMeters = calculateHaversineDistance(lat, lon, targetLat, targetLon);
        double roundedDistanceMeters = Math.round(actualDistanceMeters * 100.0) / 100.0;

        // 5. Radius Check & Boundary Uncertainty Evaluation (strict: never auto-enlarge radius or auto-accept inaccurate readings)
        String status;
        boolean verified;
        String message;
        boolean retryable = false;
        String errorCode = null;

        double refErrorComponent = (refAccuracy != null && !Double.isNaN(refAccuracy) && refAccuracy > 0.0)
                ? Math.min(refAccuracy, MAX_ACCURACY_THRESHOLD_METERS) * 0.5
                : 0.0;
        double combinedHalfUncertainty = (accuracy * 0.5) + refErrorComponent;

        if (actualDistanceMeters <= allowedRadius) {
            if (actualDistanceMeters > (allowedRadius * BOUNDARY_RATIO)
                    && (actualDistanceMeters + combinedHalfUncertainty) > (allowedRadius + BOUNDARY_BUFFER_METERS)) {
                status = "LOCATION_UNCERTAIN";
                verified = false;
                retryable = true;
                errorCode = "BOUNDARY_UNCERTAIN";
                message = "Location accuracy is uncertain near the attendance boundary. Move to an area with clearer GPS signal and retry.";
            } else {
                status = "LOCATION_VALID";
                verified = true;
                message = "Location verified within session attendance area.";
            }
        } else {
            // Outside radius: distinguish clearly uncertain GPS overlap vs confirmed outside-radius violation
            boolean heavyUncertaintyOverlap = (refAccuracy != null && refAccuracy > allowedRadius)
                    || ((accuracy > MODERATE_ACCURACY_METERS) && (actualDistanceMeters - combinedHalfUncertainty) <= allowedRadius);
            if (heavyUncertaintyOverlap) {
                status = "LOCATION_UNCERTAIN";
                verified = false;
                retryable = true;
                errorCode = "POOR_ACCURACY";
                message = "Your location accuracy or the session reference GPS uncertainty is too large to confirm your position. Please retry with precise location enabled.";
            } else {
                status = "LOCATION_OUTSIDE_RADIUS";
                verified = false;
                retryable = false;
                errorCode = "OUTSIDE_RADIUS";
                message = "Your current location is outside the allowed attendance radius.";
            }
        }

        // Privacy: NEVER log raw latitude/longitude coordinates
        log.info("Location verification: sessionId={}, radius={}m, studentAccuracy={}m, refSource={}, distance={}m, status={}, verified={}",
                request.getSessionId(), allowedRadius, Math.round(accuracy * 10.0) / 10.0,
                session.getLocationSource(), roundedDistanceMeters, status, verified);

        // 6. Persist attempt
        saveAttempt(attendanceAttemptId, studentUserId, studentEmail, request.getSessionId(), lat, lon, accuracy, roundedDistanceMeters, locationTimestamp, status);

        // 7. Forward server-authoritative signal to Attendance Service
        attendanceServiceClient.updateLocationStatus(request.getSessionId(), attendanceAttemptId, studentUserId, status, bearerToken);

        return buildResponse(status, verified, message, roundedDistanceMeters, allowedRadius, accuracy, refAccuracy, retryable, errorCode);
    }

    private LocationVerificationResponse buildResponse(String status, boolean verified, String message,
                                                       Double distanceMeters, Double allowedRadiusMeters,
                                                       Double accuracyMeters, Double refAccuracyMeters,
                                                       boolean retryable, String errorCode) {
        LocationVerificationResponse res = new LocationVerificationResponse(status, verified, message, distanceMeters);
        res.setAllowedRadiusMeters(allowedRadiusMeters);
        res.setAccuracyMeters(accuracyMeters);
        res.setReferenceAccuracyMeters(refAccuracyMeters);
        res.setLocationQuality(classifyAccuracyQuality(accuracyMeters));
        res.setRetryable(retryable);
        res.setErrorCode(errorCode);
        return res;
    }

    private void saveAttempt(String attendanceAttemptId, Long studentUserId, String studentEmail, String sessionId,
                             Double lat, Double lon, Double accuracy, Double distanceMeters, Long locationTimestamp, String status) {
        String attemptId = "LOC_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
        LocationVerificationAttemptEntity entity = new LocationVerificationAttemptEntity(
                attemptId, attendanceAttemptId, studentUserId, studentEmail, sessionId,
                lat, lon, accuracy, distanceMeters, locationTimestamp, status
        );
        repository.save(entity);
    }

    public double calculateHaversineDistance(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                        Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_METERS * c;
    }
}
