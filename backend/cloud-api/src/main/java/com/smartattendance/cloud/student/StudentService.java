package com.smartattendance.cloud.student;

import com.smartattendance.cloud.audit.AuditLogService;
import com.smartattendance.cloud.common.PaginationUtils;
import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.face.MlClient;
import com.smartattendance.cloud.faculty.FacultyService;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.security.LoginRateLimiter;
import com.smartattendance.cloud.student.StudentDtos.*;
import com.smartattendance.cloud.student.VerificationProviders.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

@Service
public class StudentService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Set<String> FINAL_RECORD_STATUSES = Set.of("PRESENT", "ABSENT", "REJECTED", "SUSPICIOUS");

    private final StudentRepository repo;
    private final FacultyService facultyService;
    private final AuditLogService audit;
    private final TransactionTemplate txTemplate;
    private final FaceVerificationProvider faceProvider;
    private final LocationVerificationProvider locationProvider;
    private final DeviceVerificationProvider deviceProvider;
    private final FraudEvaluationProvider fraudProvider;
    private final MlClient mlClient;
    private final LoginRateLimiter unknownCodeRateLimiter = new LoginRateLimiter(8, 300);

    public StudentService(
            StudentRepository repo,
            FacultyService facultyService,
            AuditLogService audit,
            TransactionTemplate txTemplate,
            FaceVerificationProvider faceProvider,
            LocationVerificationProvider locationProvider,
            DeviceVerificationProvider deviceProvider,
            FraudEvaluationProvider fraudProvider,
            MlClient mlClient
    ) {
        this.repo = repo;
        this.facultyService = facultyService;
        this.audit = audit;
        this.txTemplate = txTemplate;
        this.faceProvider = faceProvider;
        this.locationProvider = locationProvider;
        this.deviceProvider = deviceProvider;
        this.fraudProvider = fraudProvider;
        this.mlClient = mlClient;
    }

    // ================= PROFILE & DASHBOARD =================

    public Map<String, Object> getProfile(CloudUserPrincipal actor) {
        Map<String, Object> s = requireStudentProfile(actor);
        EnrollmentSnapshot enroll = buildEnrollmentSnapshot(actor, s);
        return mapProfileSafe(s, enroll);
    }

    @Transactional
    public Map<String, Object> updateProfile(CloudUserPrincipal actor, UpdateStudentProfileRequest req) {
        Map<String, Object> s = requireStudentProfile(actor);
        String newName = req.resolvedName();
        String newPhone = req.phone() == null ? StudentRepository.str(s.get("phone"), "") : req.phone().trim();
        repo.updateStudentContact(actor.userId(), newName, newPhone);
        audit.record(actor, "STUDENT_PROFILE_UPDATED", "STUDENT", String.valueOf(s.get("id")),
                "Student updated permitted contact profile fields.");
        return getProfile(actor);
    }

    public Map<String, Object> getDashboard(CloudUserPrincipal actor) {
        Map<String, Object> s = requireStudentProfile(actor);
        EnrollmentSnapshot enroll = buildEnrollmentSnapshot(actor, s);
        List<Map<String, Object>> liveSessions = getLiveSessions(actor);
        List<Map<String, Object>> history = getHistoryInternal(actor);
        List<Map<String, Object>> subjects = getSubjects(actor);

        long present = countStatus(history, "PRESENT");
        long absent = countStatus(history, "ABSENT");
        long rejected = countStatus(history, "REJECTED");
        long suspicious = countStatus(history, "SUSPICIOUS");
        long total = history.size();
        double pct = total > 0 ? round1(present * 100.0 / total) : 0.0;

        Map<String, Object> out = new LinkedHashMap<>(mapProfileSafe(s, enroll));
        out.put("enrollment", mapEnrollmentResponse(enroll));
        out.put("activeSessionsCount", liveSessions.size());
        out.put("activeSessions", liveSessions);
        out.put("totalAttendanceRecords", total);
        out.put("presentCount", present);
        out.put("absentCount", absent);
        out.put("rejectedCount", rejected);
        out.put("suspiciousCount", suspicious);
        out.put("attendancePercentage", pct);
        out.put("activityCalendar", buildCalendar(history));
        out.put("recentHistory", history.size() > 10 ? history.subList(0, 10) : history);
        out.put("subjectsSummary", subjects);
        return out;
    }

    // ================= ENROLLMENT & BIOMETRIC/DEVICE STATUS =================

    public Map<String, Object> getEnrollmentStatus(CloudUserPrincipal actor) {
        Map<String, Object> s = requireStudentProfile(actor);
        return mapEnrollmentResponse(buildEnrollmentSnapshot(actor, s));
    }

    @Transactional
    public Map<String, Object> startEnrollment(CloudUserPrincipal actor) {
        Map<String, Object> s = requireStudentProfile(actor);
        repo.markEnrollmentInProgressIfPending(((Number) s.get("id")).longValue());
        return getEnrollmentStatus(actor);
    }

    public Map<String, Object> getFaceStatus(CloudUserPrincipal actor) {
        Map<String, Object> s = requireStudentProfile(actor);
        EnrollmentSnapshot enroll = buildEnrollmentSnapshot(actor, s);
        MlClient.MlReadiness readiness = mlClient.checkReadiness();
        boolean mlAvailable = readiness.faceReady();
        String mlStatus = readiness.status();

        String message;
        if (enroll.faceCompleted()) {
            message = mlAvailable
                    ? "Face enrollment record is completed and face recognition service is ready."
                    : "Face enrollment record is completed. Face verification is currently unavailable (" + mlStatus + ").";
        } else if (mlAvailable) {
            message = "Face biometric enrollment is pending. Face recognition service is ready.";
        } else {
            message = "Face biometric enrollment is pending. Face recognition service is currently unavailable (" + mlStatus + ").";
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", enroll.faceStatus());
        out.put("registered", enroll.faceCompleted());
        out.put("authoritativeStore", "attendance_student_db.face_enrollments");
        out.put("biometricProcessingAvailable", mlAvailable);
        out.put("mlServiceStatus", mlStatus);
        out.put("livenessSupported", false);
        out.put("message", message);
        return out;
    }

    public Map<String, Object> getDeviceStatus(CloudUserPrincipal actor) {
        Map<String, Object> s = requireStudentProfile(actor);
        EnrollmentSnapshot enroll = buildEnrollmentSnapshot(actor, s);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", enroll.deviceStatus());
        out.put("registered", enroll.deviceCompleted());
        out.put("deviceLabel", enroll.deviceLabel());
        out.put("enrolledAt", enroll.deviceEnrolledAt());
        out.put("authoritativeStore", "attendance_device_db.device_enrollments");
        out.put("deviceVerificationAvailable", true);
        out.put("message", enroll.deviceCompleted()
                ? "Device binding record is completed."
                : "Device registration is pending.");
        return out;
    }

    // ================= SUBJECTS =================

    public List<Map<String, Object>> getSubjects(CloudUserPrincipal actor) {
        Map<String, Object> student = requireStudentProfile(actor);
        if (!"ACTIVE".equalsIgnoreCase(StudentRepository.str(student.get("status"), ""))) {
            return List.of();
        }
        reconcileOpenSessions();
        List<Map<String, Object>> allSubjects = repo.findAllActiveSubjectsWithFaculty();
        if (allSubjects.isEmpty()) return List.of();

        List<String> allSubIds = allSubjects.stream().map(x -> StudentRepository.str(x.get("subject_id"), "")).toList();
        Map<String, List<Map<String, Object>>> assignments = repo.findActiveAssignmentsBySubjectIds(allSubIds);

        List<Map<String, Object>> eligibleSubjects = new ArrayList<>();
        List<String> eligibleIds = new ArrayList<>();
        for (Map<String, Object> sub : allSubjects) {
            String sid = StudentRepository.str(sub.get("subject_id"), "");
            if (isEligibleForSubject(actor.userId(), student, sub, assignments.getOrDefault(sid, List.of()), null)) {
                eligibleSubjects.add(sub);
                eligibleIds.add(sid);
            }
        }
        if (eligibleSubjects.isEmpty()) return List.of();

        List<Map<String, Object>> sessions = repo.findNonCancelledSessionsBySubjectIds(eligibleIds);
        List<String> allSessionIds = sessions.stream().map(x -> StudentRepository.str(x.get("session_id"), "")).toList();
        Map<String, Map<String, Object>> myRecords = repo.findStudentRecordsMapBySessionIds(actor.userId(), allSessionIds);

        Map<String, List<Map<String, Object>>> sessionsBySubject = new HashMap<>();
        for (Map<String, Object> sess : sessions) {
            sessionsBySubject.computeIfAbsent(StudentRepository.str(sess.get("subject_id"), ""), k -> new ArrayList<>()).add(sess);
        }

        List<Map<String, Object>> result = new ArrayList<>(eligibleSubjects.size());
        for (Map<String, Object> sub : eligibleSubjects) {
            String sid = StudentRepository.str(sub.get("subject_id"), "");
            List<Map<String, Object>> subSessions = sessionsBySubject.getOrDefault(sid, List.of());
            long completed = 0, present = 0, absent = 0;
            for (Map<String, Object> sess : subSessions) {
                String st = StudentRepository.str(sess.get("status"), "").toUpperCase(Locale.ROOT);
                if ("CLOSED".equals(st) || "EXPIRED".equals(st)) completed++;
                Map<String, Object> rec = myRecords.get(StudentRepository.str(sess.get("session_id"), ""));
                if (rec != null) {
                    String ast = StudentRepository.str(rec.get("attendance_status"), "").toUpperCase(Locale.ROOT);
                    if ("PRESENT".equals(ast)) present++;
                    else if ("ABSENT".equals(ast)) absent++;
                }
            }
            long denom = present + absent;
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("id", String.valueOf(sub.get("id")));
            dto.put("subjectId", sid);
            dto.put("subjectCode", StudentRepository.str(sub.get("subject_code"), sid));
            dto.put("subjectName", StudentRepository.str(sub.get("subject_name"), sid));
            dto.put("department", StudentRepository.str(sub.get("department"), ""));
            dto.put("course", StudentRepository.str(sub.get("course"), ""));
            dto.put("semester", StudentRepository.str(sub.get("semester"), ""));
            dto.put("section", StudentRepository.str(sub.get("section"), ""));
            dto.put("facultyUserId", sub.get("faculty_user_id"));
            dto.put("facultyName", StudentRepository.str(sub.get("faculty_name"), "Assigned Faculty"));
            dto.put("totalCompletedSessions", completed);
            dto.put("presentCount", present);
            dto.put("absentCount", absent);
            dto.put("attendancePercentage", denom > 0 ? round1(present * 100.0 / denom) : 0.0);
            result.add(dto);
        }
        return result;
    }

    public Map<String, Object> getSubjectById(CloudUserPrincipal actor, String idOrSubjectId) {
        Map<String, Object> student = requireStudentProfile(actor);
        Map<String, Object> sub = repo.findSubjectWithFaculty(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        String sid = StudentRepository.str(sub.get("subject_id"), "");
        if (!"ACTIVE".equalsIgnoreCase(StudentRepository.str(sub.get("status"), ""))
                || !isEligibleForSubject(actor.userId(), student, sub, repo.findActiveAssignmentsForSubject(sid), null)) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not enrolled in this subject.");
        }
        return getSubjects(actor).stream()
                .filter(s -> sid.equals(String.valueOf(s.get("subjectId"))))
                .findFirst()
                .orElseThrow(() -> new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "You are not enrolled in this subject."));
    }

    // ================= ACTIVE ELIGIBLE SESSIONS =================

    public List<Map<String, Object>> getLiveSessions(CloudUserPrincipal actor) {
        Map<String, Object> student = requireStudentProfile(actor);
        if (!"ACTIVE".equalsIgnoreCase(StudentRepository.str(student.get("status"), ""))) {
            return List.of();
        }
        List<Map<String, Object>> candidates = reconcileOpenSessions();
        if (candidates.isEmpty()) return List.of();

        List<String> subIds = candidates.stream().map(c -> StudentRepository.str(c.get("subject_id"), "")).distinct().toList();
        Map<String, List<Map<String, Object>>> assignments = repo.findActiveAssignmentsBySubjectIds(subIds);
        Map<String, Map<String, Object>> subjectsMap = new HashMap<>();
        for (Map<String, Object> sub : repo.findAllActiveSubjectsWithFaculty()) {
            subjectsMap.put(StudentRepository.str(sub.get("subject_id"), ""), sub);
        }

        List<String> sessionIds = candidates.stream().map(c -> StudentRepository.str(c.get("session_id"), "")).toList();
        Map<String, Map<String, Object>> myRecords = repo.findStudentRecordsMapBySessionIds(actor.userId(), sessionIds);
        ZonedDateTime nowIst = facultyService.nowIst();

        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> s : candidates) {
            String status = StudentRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
            if (!"LIVE".equals(status) && !"ACTIVE".equals(status)) continue;
            if (isSessionExpired(s, nowIst) || isSessionFutureScheduled(s, nowIst)) continue;

            String subId = StudentRepository.str(s.get("subject_id"), "");
            Map<String, Object> sub = subjectsMap.get(subId);
            if (sub == null) continue;

            Instant createdAt = TimeUtils.toUtcInstant(s.get("created_at"));
            if (!isEligibleForSubject(actor.userId(), student, sub, assignments.getOrDefault(subId, List.of()), createdAt)) {
                continue;
            }
            String sessId = StudentRepository.str(s.get("session_id"), "");
            out.add(mapLiveSessionSafe(s, myRecords.get(sessId), nowIst));
        }
        return out;
    }

    public Map<String, Object> getLiveSessionByCode(CloudUserPrincipal actor, String idOrSessionId) {
        Map<String, Object> student = requireStudentProfile(actor);
        Map<String, Object> s = repo.findSessionSafeByIdentifier(idOrSessionId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Attendance session not found."));
        if (s.get("faculty_user_id") instanceof Number n) {
            facultyService.reconcileExpiredSessionsForFaculty(n.longValue());
        }
        s = repo.findSessionSafeByIdentifier(idOrSessionId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Attendance session not found."));

        String status = StudentRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        ZonedDateTime nowIst = facultyService.nowIst();
        if ((!"LIVE".equals(status) && !"ACTIVE".equals(status)) || isSessionExpired(s, nowIst) || isSessionFutureScheduled(s, nowIst)) {
            throw new CloudApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_LIVE", "Attendance session is closed, expired, not yet started, or cancelled.");
        }
        String subId = StudentRepository.str(s.get("subject_id"), "");
        Map<String, Object> sub = repo.findSubjectWithFaculty(subId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Subject is unavailable."));
        Instant createdAt = TimeUtils.toUtcInstant(s.get("created_at"));
        if (!"ACTIVE".equalsIgnoreCase(StudentRepository.str(sub.get("status"), ""))
                || !isEligibleForSubject(actor.userId(), student, sub, repo.findActiveAssignmentsForSubject(subId), createdAt)) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "STUDENT_INELIGIBLE", "You are not eligible for this attendance session.");
        }
        String sessId = StudentRepository.str(s.get("session_id"), "");
        Map<String, Object> rec = repo.findRecordForStudentSession(sessId, actor.userId()).orElse(null);
        return mapLiveSessionSafe(s, rec, nowIst);
    }

    // ================= QR & MANUAL CODE SUBMISSION =================

    public Map<String, Object> verifyQr(CloudUserPrincipal actor, VerifyQrRequest req) {
        Map<String, Object> student = requireActiveStudentAndPasswordReady(actor);
        String rawToken = req.qrToken().trim();
        String targetSessionId = (req.sessionId() != null && !req.sessionId().isBlank())
                ? req.sessionId().trim()
                : repo.findSessionIdByQrHash(sha256Hex(rawToken))
                        .orElseThrow(() -> new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_QR", "Invalid or unrecognized QR token."));

        Map<String, Object> session = reconcileAndLoadActiveSession(targetSessionId);
        String canonicalSessionId = StudentRepository.str(session.get("session_id"), targetSessionId);

        verifyEligibilityAndEnrollment(actor, student, session);
        ensureNotAlreadyFinalized(canonicalSessionId, actor.userId());

        if (!facultyService.validateActiveQrToken(canonicalSessionId, rawToken)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_QR", "QR token is invalid, expired, or does not match this session.");
        }

        return createOrReusePendingAttempt(canonicalSessionId, actor.userId());
    }

    public Map<String, Object> verifyCode(CloudUserPrincipal actor, VerifyCodeRequest req) {
        Map<String, Object> student = requireActiveStudentAndPasswordReady(actor);
        String code = req.attendanceCode().trim();
        if (!code.matches("^\\d{6}$")) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_MANUAL_CODE", "Attendance code must be exactly 6 digits.");
        }
        String studentKey = String.valueOf(actor.userId());
        String targetSessionId;
        if (req.sessionId() != null && !req.sessionId().isBlank()) {
            targetSessionId = req.sessionId().trim();
        } else {
            Optional<String> found = repo.findActiveSessionIdByManualCode(code);
            if (found.isEmpty()) {
                if (!unknownCodeRateLimiter.allow("GLOBAL|" + studentKey)) {
                    throw new CloudApiException(HttpStatus.TOO_MANY_REQUESTS, "CODE_RATE_LIMITED", "Too many invalid code attempts. Please wait.");
                }
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_MANUAL_CODE", "Invalid, closed, or expired attendance code.");
            }
            targetSessionId = found.get();
        }

        Map<String, Object> session = reconcileAndLoadActiveSession(targetSessionId);
        String canonicalSessionId = StudentRepository.str(session.get("session_id"), targetSessionId);

        verifyEligibilityAndEnrollment(actor, student, session);
        ensureNotAlreadyFinalized(canonicalSessionId, actor.userId());

        // Delegates constant-time check + per-session rate limiting to Phase 5E hook
        if (!facultyService.validateActiveManualCode(canonicalSessionId, studentKey, code)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_MANUAL_CODE", "Invalid, expired, or mismatched 6-digit attendance code.");
        }
        unknownCodeRateLimiter.reset("GLOBAL|" + studentKey);

        return createOrReusePendingAttempt(canonicalSessionId, actor.userId());
    }

    // ================= MANDATORY VERIFICATION ORCHESTRATION =================

    /**
     * Evaluates mandatory verification stages strictly OUTSIDE database transactions
     * so slow external biometric/ML providers never hold Hikari connections.
     * Commits final decisions in a short transaction after re-checking session status.
     * Fails closed (503 VERIFICATION_UNAVAILABLE) whenever any mandatory provider is unavailable.
     */
    public Map<String, Object> evaluateAttendance(CloudUserPrincipal actor, Map<String, Object> rawBody) {
        requireActiveStudentAndPasswordReady(actor);
        if (EvaluateAttendanceRequest.hasForbiddenClientClaim(rawBody)) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "CLIENT_VERIFICATION_FORBIDDEN",
                    "Client-supplied verification statuses, risk scores, or decisions are not trusted.");
        }
        String rawSessionId = rawBody != null && rawBody.get("sessionId") != null ? String.valueOf(rawBody.get("sessionId")).trim() : "";
        if (rawSessionId.isEmpty()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Session ID is required.");
        }
        Object bodyUserId = rawBody.get("studentUserId");
        if (bodyUserId != null && !String.valueOf(bodyUserId).isBlank() && !"null".equalsIgnoreCase(String.valueOf(bodyUserId))) {
            try {
                if (Long.parseLong(String.valueOf(bodyUserId)) != actor.userId()) {
                    throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Cannot evaluate attendance for another student.");
                }
            } catch (NumberFormatException nfe) {
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Invalid studentUserId parameter.");
            }
        }
        String attemptIdParam = rawBody.get("attemptId") != null ? String.valueOf(rawBody.get("attemptId")).trim() : null;

        Map<String, Object> student = requireStudentProfile(actor);
        Map<String, Object> session = reconcileAndLoadActiveSession(rawSessionId);
        String canonicalSessionId = StudentRepository.str(session.get("session_id"), rawSessionId);
        verifyEligibilityAndEnrollment(actor, student, session);
        ensureNotAlreadyFinalized(canonicalSessionId, actor.userId());

        Map<String, Object> attempt = resolveStudentAttempt(canonicalSessionId, attemptIdParam, actor.userId());
        String attemptId = StudentRepository.str(attempt.get("attempt_id"), "");
        String qrStatus = StudentRepository.str(attempt.get("qr_status"), "NOT_AVAILABLE");
        if (!"QR_VALID".equalsIgnoreCase(qrStatus)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "QR_VERIFICATION_REQUIRED",
                    "Valid QR or manual code verification is required before evaluating attendance.");
        }

        // Execute mandatory external checks OUTSIDE any database transaction
        VerificationStepResult faceRes = faceProvider.verifyFace(actor.userId(), canonicalSessionId, attemptId);
        VerificationStepResult locRes = locationProvider.verifyLocation(actor.userId(), canonicalSessionId, attemptId);
        VerificationStepResult devRes = deviceProvider.verifyDevice(actor.userId(), actor.email(), canonicalSessionId, attemptId);

        String faceStatus = faceRes.status();
        String locStatus = locRes.status();
        String devStatus = devRes.status();

        // Fail closed if any mandatory verification service is unavailable
        if (!faceRes.available() || !locRes.available() || !devRes.available()) {
            txTemplate.executeWithoutResult(st ->
                    repo.updateAttemptStatuses(attemptId, actor.userId(), qrStatus, faceStatus, locStatus, devStatus, "PENDING")
            );
            throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "VERIFICATION_UNAVAILABLE",
                    "One or more mandatory verification services are temporarily unavailable. Attendance was not marked.");
        }

        // Run fraud evaluation OUTSIDE DB transaction
        FraudDecisionResult fraudRes = fraudProvider.evaluate(new FraudEvaluationInput(
                attemptId, canonicalSessionId, actor.userId(), qrStatus, faceStatus, locStatus, devStatus
        ));
        if (!fraudRes.available()) {
            txTemplate.executeWithoutResult(st ->
                    repo.updateAttemptStatuses(attemptId, actor.userId(), qrStatus, faceStatus, locStatus, devStatus, "PENDING")
            );
            throw new CloudApiException(HttpStatus.SERVICE_UNAVAILABLE, "VERIFICATION_UNAVAILABLE",
                    "Fraud evaluation engine is temporarily unavailable. Attendance was not finalized.");
        }

        String decision = normalizeDecision(fraudRes.decision());
        String attendanceStatus = mapDecisionToAttendanceStatus(decision);

        // Short atomic commit transaction — rechecks session status/expiry & handles race safely
        return txTemplate.execute(status -> {
            Map<String, Object> freshStudent = repo.findStudentByUserId(actor.userId())
                    .orElseThrow(() -> new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Student account is unavailable."));
            if (!"ACTIVE".equalsIgnoreCase(StudentRepository.str(freshStudent.get("status"), ""))) {
                throw new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Student account was deactivated during verification.");
            }
            if (repo.isMustChangePassword(actor.userId())) {
                throw new CloudApiException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED", "Password change required before attendance submission.");
            }
            Map<String, Object> freshSession = repo.findSessionSafeByIdentifier(canonicalSessionId)
                    .orElseThrow(() -> new CloudApiException(HttpStatus.CONFLICT, "SESSION_EXPIRED", "Session is no longer available."));
            String freshSt = StudentRepository.str(freshSession.get("status"), "").toUpperCase(Locale.ROOT);
            if ((!"LIVE".equals(freshSt) && !"ACTIVE".equals(freshSt)) || isSessionExpired(freshSession, facultyService.nowIst())) {
                throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_EXPIRED", "Attendance session closed or expired before completion.");
            }

            Optional<Map<String, Object>> existingOpt = repo.findRecordForStudentSession(canonicalSessionId, actor.userId());
            if (existingOpt.isPresent()) {
                Map<String, Object> existing = existingOpt.get();
                String existingSt = StudentRepository.str(existing.get("attendance_status"), "").toUpperCase(Locale.ROOT);
                if (FINAL_RECORD_STATUSES.contains(existingSt)) {
                    throw new CloudApiException(HttpStatus.CONFLICT, "ALREADY_MARKED",
                            "Attendance has already been finalized for this session.");
                }
                repo.updateRecordIfPending(((Number) existing.get("id")).longValue(), attemptId, attendanceStatus, decision);
            } else {
                try {
                    repo.insertAttendanceRecord(canonicalSessionId, actor.userId(), attemptId, attendanceStatus, decision);
                } catch (DuplicateKeyException ex) {
                    throw new CloudApiException(HttpStatus.CONFLICT, "ALREADY_MARKED",
                            "Attendance was already recorded concurrently for this session.");
                }
            }

            repo.updateAttemptStatuses(attemptId, actor.userId(), qrStatus, faceStatus, locStatus, devStatus, decision);

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("verificationAttemptId", attemptId);
            res.put("attemptId", attemptId);
            res.put("sessionId", canonicalSessionId);
            res.put("qrStatus", qrStatus);
            res.put("faceStatus", faceStatus);
            res.put("locationStatus", locStatus);
            res.put("deviceStatus", devStatus);
            res.put("overallStatus", decision);
            res.put("decision", decision);
            res.put("attendanceStatus", attendanceStatus);
            res.put("riskLevel", fraudRes.riskLevel());
            res.put("mlAnomalyScore", fraudRes.mlAnomalyScore());
            res.put("mlAnomalyLabel", fraudRes.mlAnomalyLabel());
            res.put("message", switch (decision) {
                case "SAFE" -> "Multi-factor verification complete. Attendance recorded as PRESENT.";
                case "SUSPICIOUS" -> "Attendance flagged as SUSPICIOUS for faculty review.";
                case "REJECTED" -> "Attendance verification rejected.";
                default -> "Attendance verification remains pending.";
            });
            return res;
        });
    }

    // ================= HISTORY, CALENDAR & SUMMARY =================

    public List<Map<String, Object>> getHistory(
            CloudUserPrincipal actor, String subjectId, String dateFrom, String dateTo,
            String status, String search, Integer page, Integer size
    ) {
        requireStudentProfile(actor);
        reconcileOpenSessions();
        String q = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> filtered = getHistoryInternal(actor).stream()
                .filter(r -> subjectId == null || subjectId.isBlank()
                        || subjectId.trim().equalsIgnoreCase(String.valueOf(r.get("subjectId")))
                        || subjectId.trim().equalsIgnoreCase(String.valueOf(r.get("subjectCode"))))
                .filter(r -> dateFrom == null || dateFrom.isBlank() || String.valueOf(r.get("date")).compareTo(dateFrom.trim()) >= 0)
                .filter(r -> dateTo == null || dateTo.isBlank() || String.valueOf(r.get("date")).compareTo(dateTo.trim()) <= 0)
                .filter(r -> status == null || status.isBlank() || status.trim().equalsIgnoreCase(String.valueOf(r.get("attendanceStatus"))))
                .filter(r -> q.isEmpty()
                        || String.valueOf(r.get("subjectCode")).toLowerCase(Locale.ROOT).contains(q)
                        || String.valueOf(r.get("subjectName")).toLowerCase(Locale.ROOT).contains(q)
                        || String.valueOf(r.get("sessionId")).toLowerCase(Locale.ROOT).contains(q))
                .toList();
        int p = PaginationUtils.normalizePage(page);
        int sz = PaginationUtils.normalizeSize(size == null ? 50 : size);
        int from = Math.min(PaginationUtils.offset(p, sz), filtered.size());
        int to = Math.min(from + sz, filtered.size());
        return filtered.subList(from, to);
    }

    public Map<String, Object> getHistoryById(CloudUserPrincipal actor, long recordId) {
        requireStudentProfile(actor);
        reconcileOpenSessions();
        return getHistoryInternal(actor).stream()
                .filter(r -> String.valueOf(recordId).equals(String.valueOf(r.get("id"))))
                .findFirst()
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Attendance record not found."));
    }

    public Map<String, Object> getCalendarAndSummary(CloudUserPrincipal actor) {
        requireStudentProfile(actor);
        reconcileOpenSessions();
        List<Map<String, Object>> history = getHistoryInternal(actor);
        long present = countStatus(history, "PRESENT");
        long absent = countStatus(history, "ABSENT");
        long rejected = countStatus(history, "REJECTED");
        long suspicious = countStatus(history, "SUSPICIOUS");
        long total = history.size();

        Map<String, long[]> daily = new TreeMap<>();
        Map<String, long[]> monthly = new TreeMap<>();
        for (Map<String, Object> r : history) {
            String d = String.valueOf(r.get("date"));
            if (d.length() < 7) continue;
            boolean isP = "PRESENT".equalsIgnoreCase(String.valueOf(r.get("attendanceStatus")));
            long[] dc = daily.computeIfAbsent(d, k -> new long[2]); dc[1]++; if (isP) dc[0]++;
            long[] mc = monthly.computeIfAbsent(d.substring(0, 7), k -> new long[2]); mc[1]++; if (isP) mc[0]++;
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalRecords", total);
        out.put("presentCount", present);
        out.put("absentCount", absent);
        out.put("rejectedCount", rejected);
        out.put("suspiciousCount", suspicious);
        out.put("attendancePercentage", total > 0 ? round1(present * 100.0 / total) : 0.0);
        out.put("calendar", buildCalendar(history));
        out.put("dailySummary", daily.entrySet().stream().map(e -> Map.of("date", e.getKey(), "present", e.getValue()[0], "total", e.getValue()[1], "rate", round1(e.getValue()[0] * 100.0 / e.getValue()[1]))).toList());
        out.put("monthlySummary", monthly.entrySet().stream().map(e -> Map.of("month", e.getKey(), "present", e.getValue()[0], "total", e.getValue()[1], "rate", round1(e.getValue()[0] * 100.0 / e.getValue()[1]))).toList());
        return out;
    }

    // ================= INTERNAL HELPERS =================

    private List<Map<String, Object>> getHistoryInternal(CloudUserPrincipal actor) {
        return repo.findStudentHistoryRows(actor.userId()).stream().map(r -> {
            String ast = StudentRepository.str(r.get("attendance_status"), "PENDING").toUpperCase(Locale.ROOT);
            String attemptId = nullableTrim(r.get("verification_attempt_id"));
            String markedAt = TimeUtils.toIsoUtc(r.get("marked_at"));
            String date = StudentRepository.str(r.get("session_date"), markedAt.length() >= 10 ? markedAt.substring(0, 10) : "");
            String verifStatus = deriveVerificationStatus(ast, attemptId, r);

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", String.valueOf(r.get("id")));
            m.put("sessionId", StudentRepository.str(r.get("session_id"), ""));
            m.put("subjectId", StudentRepository.str(r.get("subject_id"), ""));
            m.put("subjectCode", StudentRepository.str(r.get("subject_code"), StudentRepository.str(r.get("session_id"), "")));
            m.put("subjectName", StudentRepository.str(r.get("subject_name"), "Class Session"));
            m.put("facultyName", StudentRepository.str(r.get("faculty_name"), "Assigned Faculty"));
            m.put("verificationAttemptId", attemptId);
            m.put("studentUserId", r.get("student_user_id"));
            m.put("date", date);
            m.put("time", markedAt.length() >= 16 ? markedAt.substring(11, 16) : "");
            m.put("markedAt", markedAt);
            m.put("attendanceStatus", ast);
            m.put("decision", StudentRepository.str(r.get("decision"), ast));
            m.put("verificationStatus", verifStatus);
            // Strip confidential fraud investigation rules/scores
            return m;
        }).toList();
    }

    private String deriveVerificationStatus(String attendanceStatus, String attemptId, Map<String, Object> row) {
        if (attemptId == null) {
            return "ABSENT".equals(attendanceStatus) ? "NOT_ATTEMPTED" : "PENDING";
        }
        String overall = StudentRepository.str(row.get("overall_status"), "").toUpperCase(Locale.ROOT);
        if ("SAFE".equals(overall) || "PRESENT".equals(attendanceStatus)) return "VERIFIED";
        if ("REJECTED".equals(overall) || "REJECTED".equals(attendanceStatus)) return "REJECTED";
        if ("SUSPICIOUS".equals(overall) || "SUSPICIOUS".equals(attendanceStatus)) return "SUSPICIOUS";
        return "PENDING";
    }

    private Map<String, Object> createOrReusePendingAttempt(String sessionId, long studentUserId) {
        return txTemplate.execute(status -> {
            // Recheck session is still LIVE right before persisting attempt
            Map<String, Object> fresh = repo.findSessionSafeByIdentifier(sessionId)
                    .orElseThrow(() -> new CloudApiException(HttpStatus.CONFLICT, "SESSION_EXPIRED", "Session is no longer active."));
            String st = StudentRepository.str(fresh.get("status"), "").toUpperCase(Locale.ROOT);
            if ((!"LIVE".equals(st) && !"ACTIVE".equals(st)) || isSessionExpired(fresh, facultyService.nowIst())) {
                throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_EXPIRED", "Attendance session has closed or expired.");
            }
            ensureNotAlreadyFinalized(sessionId, studentUserId);

            Optional<Map<String, Object>> existingOpt = repo.findLatestAttempt(sessionId, studentUserId);
            String attemptId;
            if (existingOpt.isPresent() && "PENDING".equalsIgnoreCase(StudentRepository.str(existingOpt.get().get("overall_status"), ""))) {
                attemptId = StudentRepository.str(existingOpt.get().get("attempt_id"), "");
                repo.updateAttemptStatuses(attemptId, studentUserId, "QR_VALID", "NOT_AVAILABLE", "NOT_AVAILABLE", "NOT_AVAILABLE", "PENDING");
            } else {
                attemptId = "ATTEMPT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase(Locale.ROOT);
                repo.insertAttempt(attemptId, sessionId, studentUserId, "QR_VALID", "NOT_AVAILABLE", "NOT_AVAILABLE", "NOT_AVAILABLE", "PENDING");
            }

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("verificationAttemptId", attemptId);
            res.put("attemptId", attemptId);
            res.put("sessionId", sessionId);
            res.put("qrStatus", "QR_VALID");
            res.put("faceStatus", "NOT_AVAILABLE");
            res.put("locationStatus", "NOT_AVAILABLE");
            res.put("deviceStatus", "NOT_AVAILABLE");
            res.put("overallStatus", "PENDING");
            res.put("attendanceStatus", "PENDING");
            res.put("message", "Code verified. Complete face, GPS, and device verification to finalize attendance.");
            return res;
        });
    }

    private Map<String, Object> resolveStudentAttempt(String sessionId, String attemptIdParam, long studentUserId) {
        if (attemptIdParam != null && !attemptIdParam.isBlank()) {
            Optional<Map<String, Object>> byId = repo.findAttemptByAttemptId(attemptIdParam, studentUserId);
            if (byId.isPresent() && sessionId.equalsIgnoreCase(StudentRepository.str(byId.get().get("session_id"), ""))) {
                return byId.get();
            }
            throw new CloudApiException(HttpStatus.NOT_FOUND, "ATTEMPT_NOT_FOUND", "Verification attempt not found for this student and session.");
        }
        return repo.findLatestAttempt(sessionId, studentUserId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.BAD_REQUEST, "QR_VERIFICATION_REQUIRED",
                        "Submit a valid QR token or 6-digit attendance code before evaluation."));
    }

    private List<Map<String, Object>> reconcileOpenSessions() {
        List<Map<String, Object>> candidates = repo.findOpenSessionsSafe();
        if (candidates.isEmpty()) return List.of();
        Set<Long> facultyIds = new HashSet<>();
        for (Map<String, Object> c : candidates) {
            if (c.get("faculty_user_id") instanceof Number n) facultyIds.add(n.longValue());
        }
        for (Long fid : facultyIds) facultyService.reconcileExpiredSessionsForFaculty(fid);
        return repo.findOpenSessionsSafe();
    }

    private Map<String, Object> reconcileAndLoadActiveSession(String idOrSessionId) {
        Map<String, Object> s = repo.findSessionSafeByIdentifier(idOrSessionId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Attendance session not found."));
        if (s.get("faculty_user_id") instanceof Number n) {
            facultyService.reconcileExpiredSessionsForFaculty(n.longValue());
        }
        s = repo.findSessionSafeByIdentifier(idOrSessionId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Attendance session not found."));
        String status = StudentRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if ("CANCELLED".equals(status)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_CANCELLED", "Attendance session was cancelled.");
        }
        ZonedDateTime nowIst = facultyService.nowIst();
        if ("CLOSED".equals(status) || "EXPIRED".equals(status) || "MISSED_REVIEW".equals(status) || isSessionExpired(s, nowIst)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_EXPIRED", "Attendance session has closed or expired.");
        }
        if (isSessionFutureScheduled(s, nowIst) || (!"LIVE".equals(status) && !"ACTIVE".equals(status))) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_NOT_LIVE", "Attendance session is not yet live.");
        }
        return s;
    }

    private void verifyEligibilityAndEnrollment(CloudUserPrincipal actor, Map<String, Object> student, Map<String, Object> session) {
        String subId = StudentRepository.str(session.get("subject_id"), "");
        Map<String, Object> sub = repo.findSubjectWithFaculty(subId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.FORBIDDEN, "STUDENT_INELIGIBLE", "Subject is unavailable."));
        Instant createdAt = TimeUtils.toUtcInstant(session.get("created_at"));
        if (!"ACTIVE".equalsIgnoreCase(StudentRepository.str(sub.get("status"), ""))
                || !isEligibleForSubject(actor.userId(), student, sub, repo.findActiveAssignmentsForSubject(subId), createdAt)) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "STUDENT_INELIGIBLE", "You are not eligible to submit attendance for this session.");
        }
        EnrollmentSnapshot enroll = buildEnrollmentSnapshot(actor, student);
        if (!enroll.enrollmentComplete()) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "ENROLLMENT_INCOMPLETE",
                    "Complete face and device enrollment before submitting attendance.");
        }
    }

    private void ensureNotAlreadyFinalized(String sessionId, long studentUserId) {
        repo.findRecordForStudentSession(sessionId, studentUserId).ifPresent(rec -> {
            String st = StudentRepository.str(rec.get("attendance_status"), "").toUpperCase(Locale.ROOT);
            if (FINAL_RECORD_STATUSES.contains(st)) {
                throw new CloudApiException(HttpStatus.CONFLICT, "ALREADY_MARKED",
                        "Attendance has already been recorded for this session (" + st + ").");
            }
        });
    }

    private Map<String, Object> requireStudentProfile(CloudUserPrincipal actor) {
        return repo.findStudentByUserId(actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student profile not found."));
    }

    private Map<String, Object> requireActiveStudentAndPasswordReady(CloudUserPrincipal actor) {
        Map<String, Object> student = requireStudentProfile(actor);
        if (!"ACTIVE".equalsIgnoreCase(StudentRepository.str(student.get("status"), ""))) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Student account is inactive.");
        }
        if (repo.isMustChangePassword(actor.userId())) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "PASSWORD_CHANGE_REQUIRED", "Complete mandatory password change first.");
        }
        return student;
    }

    private boolean isEligibleForSubject(
            long studentUserId, Map<String, Object> student, Map<String, Object> subject,
            List<Map<String, Object>> activeAssignments, Instant sessionCreatedAtCutoff
    ) {
        if (!activeAssignments.isEmpty()) {
            for (Map<String, Object> a : activeAssignments) {
                if (a.get("student_user_id") instanceof Number n && n.longValue() == studentUserId) {
                    Instant assignedAt = TimeUtils.toUtcInstant(a.get("assigned_at"));
                    if (sessionCreatedAtCutoff != null && assignedAt != null && assignedAt.isAfter(sessionCreatedAtCutoff)) {
                        return false; // Enrolled after session started
                    }
                    return true;
                }
            }
            return false;
        }
        String sDept = StudentRepository.str(student.get("department"), "");
        String sSem = StudentRepository.str(student.get("academic_year"), "");
        String sSec = StudentRepository.str(student.get("section"), "");
        String subDept = StudentRepository.str(subject.get("department"), "");
        String subSem = StudentRepository.str(subject.get("semester"), "");
        String subSec = StudentRepository.str(subject.get("section"), "");
        return !sDept.isEmpty() && !sSem.isEmpty() && !sSec.isEmpty()
                && sDept.equalsIgnoreCase(subDept)
                && sSem.equalsIgnoreCase(subSem)
                && sSec.equalsIgnoreCase(subSec);
    }

    private EnrollmentSnapshot buildEnrollmentSnapshot(CloudUserPrincipal actor, Map<String, Object> student) {
        long stuId = ((Number) student.get("id")).longValue();
        String email = StudentRepository.str(student.get("email"), actor.email());
        boolean mustChangePw = repo.isMustChangePassword(actor.userId());

        Map<String, Object> faceRow = repo.findLatestFaceEnrollmentSafe(stuId);
        String faceRaw = StudentRepository.str(faceRow.get("status"), "PENDING").toUpperCase(Locale.ROOT);
        boolean faceDone = ("COMPLETED".equals(faceRaw) || "REGISTERED".equals(faceRaw)) && StudentRepository.toBool(faceRow.get("has_tpl"));
        String faceStatus = faceDone ? "COMPLETED" : ("IN_PROGRESS".equals(faceRaw) ? "IN_PROGRESS" : "PENDING");

        Map<String, Object> devRow = repo.findLatestDeviceEnrollmentSafe(email);
        String devRaw = StudentRepository.str(devRow.get("status"), "PENDING").toUpperCase(Locale.ROOT);
        boolean devDone = "COMPLETED".equals(devRaw) && StudentRepository.toBool(devRow.get("has_hash"));
        String devStatus = devDone ? "COMPLETED" : ("IN_PROGRESS".equals(devRaw) ? "IN_PROGRESS" : ("RESET_REQUIRED".equals(devRaw) ? "RESET_REQUIRED" : "PENDING"));

        boolean active = "ACTIVE".equalsIgnoreCase(StudentRepository.str(student.get("status"), ""));
        boolean complete = faceDone && devDone;
        List<String> remaining = new ArrayList<>();
        if (mustChangePw) remaining.add("PASSWORD_CHANGE");
        if (!faceDone) remaining.add("FACE_ENROLLMENT");
        if (!devDone) remaining.add("DEVICE_ENROLLMENT");

        String persistedOverall = StudentRepository.str(student.get("enrollment_status"), "PENDING").toUpperCase(Locale.ROOT);
        String derivedOverall = complete ? "COMPLETED" : ("IN_PROGRESS".equals(persistedOverall) || faceDone || devDone ? "IN_PROGRESS" : "PENDING");

        return new EnrollmentSnapshot(
                derivedOverall, mustChangePw, faceStatus, faceDone, devStatus, devDone,
                nullableTrim(devRow.get("device_label")), TimeUtils.toIsoUtc(devRow.get("enrolled_at")),
                complete, active && complete && !mustChangePw, remaining
        );
    }

    private Map<String, Object> mapProfileSafe(Map<String, Object> s, EnrollmentSnapshot enroll) {
        String sem = StudentRepository.str(s.get("academic_year"), "");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", String.valueOf(s.get("id")));
        out.put("userId", s.get("user_id"));
        out.put("studentId", StudentRepository.str(s.get("student_id"), ""));
        out.put("rollNumber", StudentRepository.str(s.get("student_id"), ""));
        out.put("fullName", StudentRepository.str(s.get("full_name"), ""));
        out.put("name", StudentRepository.str(s.get("full_name"), ""));
        out.put("email", StudentRepository.str(s.get("email"), ""));
        out.put("phone", StudentRepository.str(s.get("phone"), ""));
        out.put("department", StudentRepository.str(s.get("department"), ""));
        out.put("course", StudentRepository.str(s.get("course"), ""));
        out.put("year", sem);
        out.put("semester", sem);
        out.put("section", StudentRepository.str(s.get("section"), ""));
        out.put("status", StudentRepository.str(s.get("status"), "ACTIVE"));
        out.put("enrollmentStatus", enroll.enrollmentStatus());
        out.put("faceEnrollmentStatus", enroll.faceStatus());
        out.put("deviceEnrollmentStatus", enroll.deviceStatus());
        out.put("faceRegistered", enroll.faceCompleted());
        out.put("deviceRegistered", enroll.deviceCompleted());
        out.put("enrollmentComplete", enroll.enrollmentComplete());
        out.put("eligibleForAttendance", enroll.eligibleForAttendance());
        return out;
    }

    private Map<String, Object> mapEnrollmentResponse(EnrollmentSnapshot e) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("enrollmentStatus", e.enrollmentStatus());
        out.put("personalDetailsConfirmed", true);
        out.put("mustChangePassword", e.mustChangePassword());
        out.put("faceEnrollmentStatus", e.faceStatus());
        out.put("deviceEnrollmentStatus", e.deviceStatus());
        out.put("enrollmentComplete", e.enrollmentComplete());
        out.put("eligibleForAttendance", e.eligibleForAttendance());
        out.put("remainingRequirements", e.remainingRequirements());
        out.put("authoritativeDeviceStore", "attendance_device_db.device_enrollments");
        return out;
    }

    private Map<String, Object> mapLiveSessionSafe(Map<String, Object> s, Map<String, Object> rec, ZonedDateTime nowIst) {
        String date = StudentRepository.str(s.get("session_date"), "");
        String start = StudentRepository.str(s.get("start_time"), "");
        String end = StudentRepository.str(s.get("end_time"), "");
        long remainingSec = computeRemainingSeconds(date, end, nowIst);
        String startAt = toIstIso(date, start);
        String endAt = toIstIso(date, end);
        String attStatus = rec != null ? StudentRepository.str(rec.get("attendance_status"), "PENDING") : "NOT_SUBMITTED";

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", String.valueOf(s.get("id")));
        out.put("sessionId", StudentRepository.str(s.get("session_id"), ""));
        out.put("subjectId", StudentRepository.str(s.get("subject_id"), ""));
        out.put("subjectCode", StudentRepository.str(s.get("subject_code"), ""));
        out.put("subjectName", StudentRepository.str(s.get("subject_name"), ""));
        out.put("facultyName", StudentRepository.str(s.get("faculty_name"), "Assigned Faculty"));
        out.put("sessionDate", date);
        out.put("startTime", start);
        out.put("endTime", end);
        out.put("startAt", startAt);
        out.put("endAt", endAt);
        out.put("serverNow", facultyService.nowUtc().toString());
        out.put("remainingSeconds", remainingSec);
        out.put("allowedRadiusMeters", s.get("allowed_radius_meters"));
        out.put("status", StudentRepository.str(s.get("status"), "LIVE"));
        out.put("attendanceStatus", attStatus);
        out.put("alreadySubmitted", rec != null && FINAL_RECORD_STATUSES.contains(attStatus.toUpperCase(Locale.ROOT)));
        out.put("eligible", true);
        out.put("createdAt", TimeUtils.toIsoUtc(s.get("created_at")));
        // NEVER include qrToken, attendanceCode, qrTokenHash, latitude, or longitude
        return out;
    }

    private List<Map<String, Object>> buildCalendar(List<Map<String, Object>> history) {
        Map<String, Map<String, Object>> byDate = new TreeMap<>();
        for (Map<String, Object> r : history) {
            String d = String.valueOf(r.get("date"));
            if (d.isBlank()) continue;
            Map<String, Object> entry = byDate.computeIfAbsent(d, k -> {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("date", k);
                m.put("present", 0L);
                m.put("absent", 0L);
                m.put("rejected", 0L);
                m.put("suspicious", 0L);
                m.put("total", 0L);
                return m;
            });
            entry.put("total", ((Number) entry.get("total")).longValue() + 1);
            String st = String.valueOf(r.get("attendanceStatus")).toUpperCase(Locale.ROOT);
            switch (st) {
                case "PRESENT" -> entry.put("present", ((Number) entry.get("present")).longValue() + 1);
                case "ABSENT" -> entry.put("absent", ((Number) entry.get("absent")).longValue() + 1);
                case "REJECTED" -> entry.put("rejected", ((Number) entry.get("rejected")).longValue() + 1);
                case "SUSPICIOUS" -> entry.put("suspicious", ((Number) entry.get("suspicious")).longValue() + 1);
                default -> {}
            }
        }
        return new ArrayList<>(byDate.values());
    }

    private boolean isSessionExpired(Map<String, Object> s, ZonedDateTime nowIst) {
        try {
            LocalDate d = LocalDate.parse(StudentRepository.str(s.get("session_date"), ""));
            String endRaw = StudentRepository.str(s.get("end_time"), "");
            LocalTime t = LocalTime.parse(endRaw.length() >= 5 ? endRaw.substring(0, 5) : endRaw);
            return !nowIst.isBefore(ZonedDateTime.of(d, t, IST));
        } catch (Exception ex) { return false; }
    }

    private boolean isSessionFutureScheduled(Map<String, Object> s, ZonedDateTime nowIst) {
        try {
            LocalDate d = LocalDate.parse(StudentRepository.str(s.get("session_date"), ""));
            String startRaw = StudentRepository.str(s.get("start_time"), "");
            LocalTime t = LocalTime.parse(startRaw.length() >= 5 ? startRaw.substring(0, 5) : startRaw);
            return ZonedDateTime.of(d, t, IST).isAfter(nowIst);
        } catch (Exception ex) { return false; }
    }

    private String toIstIso(String date, String timeRaw) {
        try {
            LocalDate d = LocalDate.parse(date);
            LocalTime t = LocalTime.parse(timeRaw.length() >= 5 ? timeRaw.substring(0, 5) : timeRaw);
            return ZonedDateTime.of(d, t, IST).toOffsetDateTime().toString();
        } catch (Exception ex) { return null; }
    }

    private long computeRemainingSeconds(String date, String endRaw, ZonedDateTime nowIst) {
        try {
            LocalDate d = LocalDate.parse(date);
            LocalTime t = LocalTime.parse(endRaw.length() >= 5 ? endRaw.substring(0, 5) : endRaw);
            long sec = Duration.between(nowIst, ZonedDateTime.of(d, t, IST)).getSeconds();
            return Math.max(0L, sec);
        } catch (Exception ex) { return 0L; }
    }

    private static String normalizeDecision(String raw) {
        if (raw == null) return "PENDING";
        String up = raw.trim().toUpperCase(Locale.ROOT);
        return switch (up) {
            case "SAFE", "SUSPICIOUS", "REJECTED", "PENDING" -> up;
            default -> "PENDING";
        };
    }

    private static String mapDecisionToAttendanceStatus(String decision) {
        return switch (decision) {
            case "SAFE" -> "PRESENT";
            case "SUSPICIOUS" -> "SUSPICIOUS";
            case "REJECTED" -> "REJECTED";
            default -> "PENDING";
        };
    }

    private static long countStatus(List<Map<String, Object>> history, String target) {
        return history.stream().filter(r -> target.equalsIgnoreCase(String.valueOf(r.get("attendanceStatus")))).count();
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException("SHA-256 unavailable.", e); }
    }

    private static double round1(double v) { return Math.round(v * 10.0) / 10.0; }

    private static String nullableTrim(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private record EnrollmentSnapshot(
            String enrollmentStatus,
            boolean mustChangePassword,
            String faceStatus,
            boolean faceCompleted,
            String deviceStatus,
            boolean deviceCompleted,
            String deviceLabel,
            String deviceEnrolledAt,
            boolean enrollmentComplete,
            boolean eligibleForAttendance,
            List<String> remainingRequirements
    ) {}
}
