package com.smartattendance.cloud.faculty;

import com.smartattendance.cloud.audit.AuditLogService;
import com.smartattendance.cloud.common.PaginationUtils;
import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.faculty.FacultyDtos.*;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.security.LoginRateLimiter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Timestamp;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
public class FacultyService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final int MAX_MANUAL_CODE_ATTEMPTS = 8;
    public static final int QR_ROTATION_INTERVAL_SECONDS = 60;

    private final FacultyRepository repo;
    private final AuditLogService audit;
    private final TransactionTemplate txTemplate;
    private final LoginRateLimiter codeRateLimiter = new LoginRateLimiter(MAX_MANUAL_CODE_ATTEMPTS, 300);
    private volatile Clock clock = Clock.systemUTC();

    public FacultyService(FacultyRepository repo, AuditLogService audit) {
        this(repo, audit, null);
    }

    @Autowired
    public FacultyService(FacultyRepository repo, AuditLogService audit, TransactionTemplate txTemplate) {
        this.repo = repo;
        this.audit = audit;
        this.txTemplate = txTemplate;
    }

    /** Test hook for controllable deterministic clocks; never exposed via HTTP. */
    public void setClock(Clock clock) {
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    public Instant nowUtc() {
        return currentInstant();
    }

    public ZonedDateTime nowIst() {
        return currentIst();
    }

    private Instant currentInstant() {
        return clock.instant();
    }

    private ZonedDateTime currentIst() {
        return ZonedDateTime.ofInstant(currentInstant(), IST);
    }

    private int inTxInt(java.util.function.IntSupplier work) {
        if (txTemplate == null) return work.getAsInt();
        Integer res = txTemplate.execute(st -> work.getAsInt());
        return res != null ? res : 0;
    }

    // ================= PROFILE =================

    public Map<String, Object> getProfile(CloudUserPrincipal actor) {
        Map<String, Object> f = repo.findFacultyProfileByUserId(actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty profile not found."));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", String.valueOf(f.get("id")));
        out.put("userId", f.get("user_id"));
        out.put("employeeId", f.get("employee_id"));
        out.put("fullName", f.get("full_name"));
        out.put("name", f.get("full_name"));
        out.put("email", f.get("email"));
        out.put("department", f.get("department"));
        out.put("designation", f.get("designation"));
        out.put("phone", f.get("phone") != null ? f.get("phone") : "");
        out.put("status", f.get("status"));
        out.put("assignedSubjectsCount", repo.findSubjectsByFaculty(actor.userId(), null, null, null, null).size());
        return out;
    }

    @Transactional
    public Map<String, Object> updateProfile(CloudUserPrincipal actor, UpdateFacultyProfileRequest req) {
        repo.findFacultyProfileByUserId(actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty profile not found."));
        String name = req.resolvedName();
        String phone = req.phone() == null ? "" : req.phone().trim();
        repo.updateFacultyContact(actor.userId(), name, phone);
        audit.record(actor, "FACULTY_PROFILE_UPDATED", "FACULTY", String.valueOf(actor.userId()),
                "Faculty updated permitted contact profile fields.");
        return getProfile(actor);
    }

    // ================= SUBJECTS =================

    public List<Map<String, Object>> listSubjects(CloudUserPrincipal actor, String search, String department, String semester, String section) {
        return repo.findSubjectsByFaculty(actor.userId(), search, department, semester, section).stream()
                .map(this::mapSubject).toList();
    }

    public Map<String, Object> getSubject(CloudUserPrincipal actor, String idOrSubjectId) {
        Map<String, Object> s = requireOwnedSubject(actor, idOrSubjectId);
        Map<String, Object> out = mapSubject(s);
        List<Map<String, Object>> eligible = resolveEligibleStudents(s, true, null);
        out.put("eligibleStudentsCount", eligible.size());
        return out;
    }

    public List<Map<String, Object>> getSubjectStudents(CloudUserPrincipal actor, String idOrSubjectId, boolean includeInactive) {
        Map<String, Object> s = requireOwnedSubject(actor, idOrSubjectId);
        Map<Long, String> face = repo.findLatestFaceStatuses();
        Map<String, String> dev = repo.findLatestDeviceStatusesByEmail();
        return resolveEligibleStudents(s, !includeInactive, null).stream()
                .map(st -> mapStudentSafe(st, face, dev)).toList();
    }

    public Map<String, Object> getSubjectAnalytics(CloudUserPrincipal actor, String idOrSubjectId) {
        Map<String, Object> sub = requireOwnedSubject(actor, idOrSubjectId);
        reconcileExpiredSessionsForFaculty(actor.userId());
        String subjectId = FacultyRepository.str(sub.get("subject_id"), "");
        List<Map<String, Object>> sessions = repo.findSessionsByFaculty(actor.userId()).stream()
                .filter(s -> subjectId.equals(FacultyRepository.str(s.get("subject_id"), "")))
                .filter(s -> !"CANCELLED".equalsIgnoreCase(FacultyRepository.str(s.get("status"), "")))
                .toList();
        List<String> sids = sessions.stream().map(s -> String.valueOf(s.get("session_id"))).toList();
        List<Map<String, Object>> recs = repo.findRecordsBySessionIds(sids);
        long present = countByStatus(recs, "PRESENT");
        long absent = countByStatus(recs, "ABSENT");
        double rate = recs.isEmpty() ? 0.0 : round1(present * 100.0 / recs.size());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("subjectId", subjectId);
        out.put("totalSessions", sessions.size());
        out.put("presentCount", present);
        out.put("absentCount", absent);
        out.put("totalRecords", recs.size());
        out.put("attendanceRate", rate);
        return out;
    }

    // ================= STUDENT ROSTER =================

    public List<Map<String, Object>> listAssignedStudents(CloudUserPrincipal actor, String search, String department, String semester, String section, boolean includeInactive) {
        List<Map<String, Object>> subjects = repo.findSubjectsByFaculty(actor.userId(), null, null, null, null);
        if (subjects.isEmpty()) return List.of();
        Map<Long, Map<String, Object>> byUserId = new LinkedHashMap<>();
        for (Map<String, Object> sub : subjects) {
            for (Map<String, Object> st : resolveEligibleStudents(sub, !includeInactive, null)) {
                if (st.get("user_id") instanceof Number n) byUserId.putIfAbsent(n.longValue(), st);
            }
        }
        Map<Long, String> face = repo.findLatestFaceStatuses();
        Map<String, String> dev = repo.findLatestDeviceStatusesByEmail();
        String q = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        return byUserId.values().stream()
                .filter(st -> department == null || department.isBlank() || department.trim().equalsIgnoreCase(FacultyRepository.str(st.get("department"), "")))
                .filter(st -> semester == null || semester.isBlank() || semester.trim().equals(FacultyRepository.str(st.get("academic_year"), "")))
                .filter(st -> section == null || section.isBlank() || section.trim().equalsIgnoreCase(FacultyRepository.str(st.get("section"), "")))
                .filter(st -> q.isEmpty()
                        || FacultyRepository.str(st.get("full_name"), "").toLowerCase(Locale.ROOT).contains(q)
                        || FacultyRepository.str(st.get("student_id"), "").toLowerCase(Locale.ROOT).contains(q)
                        || FacultyRepository.str(st.get("email"), "").toLowerCase(Locale.ROOT).contains(q))
                .map(st -> mapStudentSafe(st, face, dev))
                .toList();
    }

    public Map<String, Object> getAssignedStudent(CloudUserPrincipal actor, long studentProfileId) {
        Map<String, Object> stu = repo.findStudentById(studentProfileId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student not found."));
        long studentUserId = ((Number) stu.get("user_id")).longValue();
        boolean visible = listAssignedStudents(actor, null, null, null, null, true).stream()
                .anyMatch(s -> s.get("userId") instanceof Number n && n.longValue() == studentUserId);
        if (!visible) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Student is not assigned to any of your subjects.");
        }
        return mapStudentSafe(stu, repo.findLatestFaceStatuses(), repo.findLatestDeviceStatusesByEmail());
    }

    public List<Map<String, Object>> getStudentAttendanceHistory(CloudUserPrincipal actor, long studentProfileId) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> stu = getAssignedStudent(actor, studentProfileId);
        long studentUserId = ((Number) stu.get("userId")).longValue();
        List<Map<String, Object>> sessions = repo.findSessionsByFaculty(actor.userId());
        List<String> sids = sessions.stream().map(s -> String.valueOf(s.get("session_id"))).toList();
        Map<String, Map<String, Object>> sessMap = new HashMap<>();
        for (Map<String, Object> s : sessions) sessMap.put(String.valueOf(s.get("session_id")), s);

        return repo.findRecordsBySessionIds(sids).stream()
                .filter(r -> r.get("student_user_id") instanceof Number n && n.longValue() == studentUserId)
                .map(r -> {
                    Map<String, Object> s = sessMap.get(String.valueOf(r.get("session_id")));
                    Map<String, Object> out = new LinkedHashMap<>();
                    out.put("id", r.get("id"));
                    out.put("sessionId", r.get("session_id"));
                    out.put("subjectCode", s != null ? s.get("subject_code") : "");
                    out.put("subjectName", s != null ? s.get("subject_name") : "");
                    out.put("date", s != null ? s.get("session_date") : "");
                    out.put("attendanceStatus", r.get("attendance_status"));
                    out.put("decision", r.get("decision"));
                    out.put("markedAt", TimeUtils.toIsoUtc(r.get("marked_at")));
                    return out;
                }).toList();
    }

    // ================= ATTENDANCE SESSIONS & QR/CODE =================

    @Transactional
    public Map<String, Object> createSession(CloudUserPrincipal actor, CreateSessionRequest req) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> subject = requireOwnedSubject(actor, req.subjectId());
        String subjectId = FacultyRepository.str(subject.get("subject_id"), "");

        // Validate GPS coordinates & accuracy
        if (req.latitude() == null || req.longitude() == null || !Double.isFinite(req.latitude()) || !Double.isFinite(req.longitude())
                || req.latitude() < -90 || req.latitude() > 90 || req.longitude() < -180 || req.longitude() > 180) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_LOCATION", "Valid classroom latitude and longitude are required.");
        }
        if (req.locationAccuracyMeters() != null && (req.locationAccuracyMeters() < 0 || req.locationAccuracyMeters() > 200)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "POOR_LOCATION_ACCURACY", "Classroom GPS accuracy must be <= 200 meters.");
        }

        Map<String, String> settings = repo.findSettingsMap();
        double defaultRadius = parseDouble(settings.get("geoFencingRadiusMeters"), 50.0);
        double radius = req.allowedRadiusMeters() != null ? req.allowedRadiusMeters() : defaultRadius;
        if (radius < 10 || radius > 500) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_RADIUS", "Allowed geofence radius must be between 10 and 500 meters.");
        }

        ZonedDateTime nowIst = currentIst();
        int duration = req.durationMinutes() != null ? req.durationMinutes() : 60;
        if (duration < 5 || duration > 240) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION", "Session duration must be between 5 and 240 minutes.");
        }

        String sessionDate = (req.sessionDate() != null && !req.sessionDate().isBlank()) ? req.sessionDate().trim() : nowIst.toLocalDate().format(DATE_FMT);
        String startTime = (req.startTime() != null && !req.startTime().isBlank()) ? req.startTime().trim() : nowIst.toLocalTime().format(TIME_FMT);
        String endTime;
        if (req.endTime() != null && !req.endTime().isBlank()) {
            endTime = req.endTime().trim();
        } else {
            LocalTime st = parseLocalTime(startTime);
            endTime = st.plusMinutes(duration).format(TIME_FMT);
        }
        ScheduleWindow window = validateSessionSchedule(sessionDate, startTime, endTime, nowIst);
        String normDate = window.date();
        String normStart = window.startTime();
        String normEnd = window.endTime();

        // Overlap validation for same subject OR same faculty + classroom group (dept/sem/sec)
        checkNoOverlappingSession(actor.userId(), subject, window.startDt(), window.endDt(), null);

        String sessionId = "SESS-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
        String subCode = FacultyRepository.str(subject.get("subject_code"), subjectId);
        String subName = FacultyRepository.str(subject.get("subject_name"), subCode);
        String locSource = (req.locationSource() == null || req.locationSource().isBlank())
                ? "BROWSER_GPS" : req.locationSource().trim();

        boolean startNow = !window.startDt().isAfter(nowIst);
        String initialStatus = startNow ? "LIVE" : "SCHEDULED";
        Instant nowUtc = currentInstant().truncatedTo(ChronoUnit.MILLIS);

        String qrHash;
        String plainQr;
        String manualCode;
        Timestamp qrIssuedAt;
        Timestamp qrExpiresAt;
        if (startNow) {
            plainQr = generateQrToken();
            qrHash = sha256Hex(plainQr);
            manualCode = generateManualCode();
            qrIssuedAt = Timestamp.from(nowUtc);
            qrExpiresAt = Timestamp.from(nowUtc.plusSeconds(QR_ROTATION_INTERVAL_SECONDS));
        } else {
            // Do not activate QR or manual code before the scheduled start time.
            qrHash = sha256Hex("SCHEDULED_INACTIVE:" + sessionId);
            plainQr = null;
            manualCode = null;
            qrIssuedAt = null;
            qrExpiresAt = null;
        }

        long id = repo.insertSession(
                sessionId, subjectId, subCode, subName, actor.userId(),
                normDate, normStart, normEnd, initialStatus,
                req.latitude(), req.longitude(), req.locationAccuracyMeters(),
                locSource, req.locationTimestamp(), radius, qrHash, plainQr, manualCode,
                qrIssuedAt, qrExpiresAt
        );

        audit.record(actor, startNow ? "SESSION_CREATED_LIVE" : "SESSION_SCHEDULED", "ATTENDANCE_SESSION", sessionId,
                (startNow ? "Created live" : "Scheduled future") + " attendance session for subject '" + subCode +
                        "' (" + normDate + " " + normStart + "-" + normEnd + " IST, loc=" + locSource + ").");
        return getSession(actor, String.valueOf(id));
    }

    public List<Map<String, Object>> listSessions(CloudUserPrincipal actor) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        List<Map<String, Object>> sessions = repo.findSessionsByFaculty(actor.userId());
        if (sessions.isEmpty()) return List.of();
        List<String> sids = sessions.stream().map(s -> String.valueOf(s.get("session_id"))).toList();
        Map<String, List<Map<String, Object>>> recsBySession = groupRecords(repo.findRecordsBySessionIds(sids));
        List<Map<String, Object>> out = new ArrayList<>(sessions.size());
        for (Map<String, Object> s : sessions) {
            String sid = String.valueOf(s.get("session_id"));
            List<Map<String, Object>> recs = recsBySession.getOrDefault(sid, List.of());
            out.add(mapSessionForOwner(s, recs, false, actor.name()));
        }
        return out;
    }

    public Map<String, Object> getSession(CloudUserPrincipal actor, String idOrSessionId) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> s = requireOwnedSession(actor, idOrSessionId);
        String st = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if ("LIVE".equals(st) || "ACTIVE".equals(st)) {
            maybeRotateQrIfExpired(s);
            s = requireOwnedSession(actor, idOrSessionId);
        }
        List<Map<String, Object>> recs = repo.findRecordsBySessionIds(List.of(String.valueOf(s.get("session_id"))));
        return mapSessionForOwner(s, recs, true, actor.name());
    }

    @Transactional
    public Map<String, Object> updateSession(CloudUserPrincipal actor, String idOrSessionId, UpdateSessionRequest req) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> s = requireOwnedSession(actor, idOrSessionId);
        String status = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if (!"SCHEDULED".equals(status) && !"CREATED".equals(status) && !"LIVE".equals(status) && !"ACTIVE".equals(status)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_NOT_EDITABLE", "Closed, expired, missed, or cancelled sessions cannot be edited.");
        }
        long id = ((Number) s.get("id")).longValue();
        boolean isLive = "LIVE".equals(status) || "ACTIVE".equals(status);
        String origDate = FacultyRepository.str(s.get("session_date"), "");
        String origStart = FacultyRepository.str(s.get("start_time"), "");
        String date = (!isLive && req.sessionDate() != null && !req.sessionDate().isBlank()) ? req.sessionDate().trim() : origDate;
        String start = (!isLive && req.startTime() != null && !req.startTime().isBlank()) ? req.startTime().trim() : origStart;
        String end = FacultyRepository.str(s.get("end_time"), "");
        if (req.endTime() != null && !req.endTime().isBlank()) {
            end = req.endTime().trim();
        } else if (req.durationMinutes() != null) {
            if (req.durationMinutes() < 5 || req.durationMinutes() > 240) {
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_DURATION", "Session duration must be between 5 and 240 minutes.");
            }
            end = parseLocalTime(start).plusMinutes(req.durationMinutes()).format(TIME_FMT);
        }
        ZonedDateTime nowIst = currentIst();
        ScheduleWindow window = validateSessionSchedule(date, start, end, nowIst);

        String subjectId = FacultyRepository.str(s.get("subject_id"), "");
        Map<String, Object> subject = repo.findSubjectByIdentifier(subjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        checkNoOverlappingSession(actor.userId(), subject, window.startDt(), window.endDt(), id);

        double radius = req.allowedRadiusMeters() != null ? req.allowedRadiusMeters()
                : (s.get("allowed_radius_meters") instanceof Number n ? n.doubleValue() : 50.0);
        if (radius < 10 || radius > 500) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_RADIUS", "Allowed geofence radius must be between 10 and 500 meters.");
        }

        Double newLat = null, newLon = null, newAcc = null;
        String newSource = null;
        Long newLocTs = null;
        if (!isLive && (req.latitude() != null || req.longitude() != null)) {
            if (req.latitude() == null || req.longitude() == null || !Double.isFinite(req.latitude()) || !Double.isFinite(req.longitude())
                    || req.latitude() < -90 || req.latitude() > 90 || req.longitude() < -180 || req.longitude() > 180) {
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_LOCATION", "Valid classroom latitude and longitude are required.");
            }
            if (req.locationAccuracyMeters() != null && (req.locationAccuracyMeters() < 0 || req.locationAccuracyMeters() > 200)) {
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "POOR_LOCATION_ACCURACY", "Classroom GPS accuracy must be <= 200 meters.");
            }
            newLat = req.latitude();
            newLon = req.longitude();
            newAcc = req.locationAccuracyMeters();
            newSource = (req.locationSource() == null || req.locationSource().isBlank()) ? "MANUAL_MAP" : req.locationSource().trim();
            newLocTs = req.locationTimestamp();
        }

        repo.updateSessionEditableFieldsFull(id, window.date(), window.startTime(), window.endTime(), radius,
                newLat, newLon, newAcc, newSource, newLocTs);

        if ("SCHEDULED".equals(status) && !window.startDt().isAfter(nowIst)) {
            Instant nowUtc = currentInstant().truncatedTo(ChronoUnit.MILLIS);
            String qr = generateQrToken();
            int started = repo.activateSessionAtomic(
                    id, List.of("SCHEDULED"),
                    sha256Hex(qr), qr, generateManualCode(),
                    Timestamp.from(nowUtc),
                    Timestamp.from(nowUtc.plusSeconds(QR_ROTATION_INTERVAL_SECONDS)),
                    Timestamp.from(nowUtc)
            );
            if (started > 0) {
                audit.record(null, "SESSION_AUTO_STARTED", "ATTENDANCE_SESSION", String.valueOf(s.get("session_id")),
                        "Activated scheduled session after start time moved to <= now.");
            }
        }
        audit.record(actor, "SESSION_UPDATED", "ATTENDANCE_SESSION", String.valueOf(s.get("session_id")),
                "Updated session " + window.date() + " " + window.startTime() + "-" + window.endTime() + " IST, radius=" + radius + "m.");
        return getSession(actor, String.valueOf(id));
    }

    @Transactional
    public Map<String, Object> startSession(CloudUserPrincipal actor, String idOrSessionId) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> s = requireOwnedSession(actor, idOrSessionId);
        long id = ((Number) s.get("id")).longValue();
        String status = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if ("LIVE".equals(status) || "ACTIVE".equals(status)) {
            maybeRotateQrIfExpired(s);
            return getSession(actor, String.valueOf(id));
        }
        if ("SCHEDULED".equals(status)) {
            ZonedDateTime startDt = parseSessionDateTime(s, "start_time");
            if (startDt != null && startDt.isAfter(currentIst())) {
                throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_NOT_STARTED",
                        "Scheduled sessions activate automatically at their scheduled start time. Edit the start time to launch earlier.");
            }
        }
        if (!"CREATED".equals(status) && !"SCHEDULED".equals(status)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "INVALID_STATE", "Only CREATED or due SCHEDULED sessions can be started.");
        }
        Instant nowUtc = currentInstant().truncatedTo(ChronoUnit.MILLIS);
        String qr = generateQrToken();
        int updated = repo.activateSessionAtomic(
                id, List.of("CREATED", "SCHEDULED"),
                sha256Hex(qr), qr, generateManualCode(),
                Timestamp.from(nowUtc),
                Timestamp.from(nowUtc.plusSeconds(QR_ROTATION_INTERVAL_SECONDS)),
                Timestamp.from(nowUtc)
        );
        if (updated == 0) {
            throw new CloudApiException(HttpStatus.CONFLICT, "INVALID_STATE", "Session state changed concurrently.");
        }
        audit.record(actor, "SESSION_STARTED", "ATTENDANCE_SESSION", String.valueOf(s.get("session_id")),
                "Started live attendance session.");
        return getSession(actor, String.valueOf(id));
    }

    @Transactional
    public Map<String, Object> rotateQr(CloudUserPrincipal actor, String idOrSessionId) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> s = requireOwnedSession(actor, idOrSessionId);
        String status = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if (!"LIVE".equals(status) && !"ACTIVE".equals(status)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_NOT_LIVE", "QR credentials can only be rotated for LIVE sessions.");
        }
        long id = ((Number) s.get("id")).longValue();
        rotateCredentialsNow(id);
        return getSession(actor, String.valueOf(id));
    }

    @Transactional
    public Map<String, Object> closeSession(CloudUserPrincipal actor, String idOrSessionId) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> s = requireOwnedSession(actor, idOrSessionId);
        long id = ((Number) s.get("id")).longValue();
        String sessionId = String.valueOf(s.get("session_id"));
        String currentStatus = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if ("SCHEDULED".equals(currentStatus)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_NOT_LIVE",
                    "Scheduled sessions have not started yet. Cancel the session instead of closing it.");
        }
        if ("CANCELLED".equals(currentStatus)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "INVALID_STATE", "Cancelled sessions cannot be closed.");
        }
        int closed = repo.updateSessionStatusConditional(id, "CLOSED", List.of("CREATED", "LIVE", "ACTIVE"));
        if (closed > 0) {
            audit.record(actor, "SESSION_CLOSED", "ATTENDANCE_SESSION", sessionId,
                    "Closed attendance session and invalidated QR/manual codes.");
        }
        int markedAbsent = "MISSED_REVIEW".equals(currentStatus) ? 0 : markAbsentIdempotently(s);
        Map<String, Object> res = getSession(actor, String.valueOf(id));
        res.put("newlyMarkedAbsentCount", markedAbsent);
        return res;
    }

    @Transactional
    public Map<String, Object> cancelSession(CloudUserPrincipal actor, String idOrSessionId) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> s = requireOwnedSession(actor, idOrSessionId);
        long id = ((Number) s.get("id")).longValue();
        String sessionId = String.valueOf(s.get("session_id"));
        int cancelled = repo.updateSessionStatusConditional(id, "CANCELLED", List.of("CREATED", "SCHEDULED", "LIVE", "ACTIVE"));
        if (cancelled == 0) {
            throw new CloudApiException(HttpStatus.CONFLICT, "INVALID_STATE", "Only open or scheduled sessions can be cancelled.");
        }
        audit.record(actor, "SESSION_CANCELLED", "ATTENDANCE_SESSION", sessionId,
                "Cancelled attendance session without marking students absent.");
        return getSession(actor, String.valueOf(id));
    }

    /** Authoritative lifecycle sweep for all open/scheduled sessions across all faculty. */
    public int reconcileAllOpenSessions() {
        ZonedDateTime nowIst = currentIst();
        int absentMarked = 0;
        for (Map<String, Object> row : repo.findAllOpenSessionsForReconciliation()) {
            absentMarked += reconcileSingleSession(row, nowIst);
        }
        return absentMarked;
    }

    /** Sleep/restart-safe database-backed lifecycle sweep for a faculty owner. */
    public int reconcileExpiredSessionsForFaculty(long facultyUserId) {
        ZonedDateTime nowIst = currentIst();
        int absentMarked = 0;
        for (Map<String, Object> active : repo.findActiveSessionsForFaculty(facultyUserId)) {
            absentMarked += reconcileSingleSession(active, nowIst);
        }
        return absentMarked;
    }

    private int reconcileSingleSession(Map<String, Object> row, ZonedDateTime nowIst) {
        long id = ((Number) row.get("id")).longValue();
        String sessionId = FacultyRepository.str(row.get("session_id"), "");
        String status = FacultyRepository.str(row.get("status"), "").toUpperCase(Locale.ROOT);
        Long ownerId = row.get("faculty_user_id") instanceof Number n ? n.longValue() : null;
        ZonedDateTime startDt = parseSessionDateTime(row, "start_time");
        ZonedDateTime endDt = parseSessionDateTime(row, "end_time");

        if ("SCHEDULED".equals(status)) {
            if (endDt != null && !nowIst.isBefore(endDt)) {
                // Entire window elapsed while backend was offline — flag for review without auto-absent!
                return inTxInt(() -> {
                    int flagged = repo.updateSessionStatusConditional(id, "MISSED_REVIEW", List.of("SCHEDULED"));
                    if (flagged > 0 && audit != null) {
                        audit.record(null, "SESSION_MISSED_FOR_REVIEW", "ATTENDANCE_SESSION", sessionId,
                                "Scheduled session window elapsed before activation (no students marked absent; review required).");
                    }
                    return 0;
                });
            }
            if (startDt != null && !nowIst.isBefore(startDt)) {
                // Single atomic conditional UPDATE transitions SCHEDULED -> LIVE and issues QR + code together.
                return inTxInt(() -> {
                    Instant nowUtc = currentInstant().truncatedTo(ChronoUnit.MILLIS);
                    String qr = generateQrToken();
                    int started = repo.activateSessionAtomic(
                            id, List.of("SCHEDULED"),
                            sha256Hex(qr), qr, generateManualCode(),
                            Timestamp.from(nowUtc),
                            Timestamp.from(nowUtc.plusSeconds(QR_ROTATION_INTERVAL_SECONDS)),
                            Timestamp.from(nowUtc)
                    );
                    if (started > 0 && audit != null) {
                        audit.record(null, "SESSION_AUTO_STARTED", "ATTENDANCE_SESSION", sessionId,
                                "Automatically activated scheduled session at start time (owner userId=" + ownerId + ").");
                    }
                    return 0;
                });
            }
            return 0;
        }

        if (endDt != null && !nowIst.isBefore(endDt)) {
            if ("CREATED".equals(status)) {
                // Legacy CREATED sessions are NEVER auto-activated to LIVE; close cleanly if expired.
                return inTxInt(() -> {
                    int closed = repo.updateSessionStatusConditional(id, "CLOSED", List.of("CREATED"));
                    return closed > 0 ? markAbsentIdempotently(row) : 0;
                });
            }
            if ("LIVE".equals(status) || "ACTIVE".equals(status)) {
                return inTxInt(() -> {
                    int closed = repo.updateSessionStatusConditional(id, "CLOSED", List.of("LIVE", "ACTIVE"));
                    if (closed > 0) {
                        if (audit != null) {
                            audit.record(null, "SESSION_AUTO_CLOSED", "ATTENDANCE_SESSION", sessionId,
                                    "Automatically closed session at scheduled end time.");
                        }
                        return markAbsentIdempotently(row);
                    }
                    return 0;
                });
            }
        }
        return 0;
    }

    /** Idempotent absent marking — NEVER overwrites existing decisions or newly enrolled students. */
    public int markAbsentIdempotently(Map<String, Object> sessionRow) {
        String sessionId = String.valueOf(sessionRow.get("session_id"));
        String subjectId = FacultyRepository.str(sessionRow.get("subject_id"), "");
        Optional<Map<String, Object>> subOpt = repo.findSubjectByIdentifier(subjectId);
        if (subOpt.isEmpty()) return 0;

        Instant sessionCreatedAt = TimeUtils.toUtcInstant(sessionRow.get("created_at"));
        List<Map<String, Object>> eligible = resolveEligibleStudents(subOpt.get(), true, sessionCreatedAt);
        if (eligible.isEmpty()) return 0;

        Set<Long> existing = repo.findExistingStudentIdsInSession(sessionId);
        int inserted = 0;
        for (Map<String, Object> st : eligible) {
            if (!(st.get("user_id") instanceof Number n)) continue;
            long studentUserId = n.longValue();
            if (existing.contains(studentUserId)) continue;
            try {
                inserted += repo.insertAbsentRecordIfMissing(sessionId, studentUserId);
            } catch (DuplicateKeyException ignored) {
                // Concurrent check-in beat absent marking; existing record preserved!
            }
        }
        return inserted;
    }

    /** Reusable server-side QR validation (for Phase 5F/5G check-in; never exposes secrets). */
    public boolean validateActiveQrToken(String sessionId, String submittedToken) {
        if (submittedToken == null || submittedToken.isBlank()) return false;
        Optional<Map<String, Object>> opt = repo.findSessionByIdentifier(sessionId);
        if (opt.isEmpty()) return false;
        Map<String, Object> s = opt.get();
        String status = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if (!"LIVE".equals(status) && !"ACTIVE".equals(status)) return false;
        ZonedDateTime nowIst = currentIst();
        if (isSessionNotStarted(s, nowIst) || isSessionExpired(s, nowIst)) return false;
        if (isQrExpired(s)) return false;
        String storedHash = FacultyRepository.str(s.get("qr_token_hash"), "");
        return !storedHash.isEmpty() && MessageDigest.isEqual(
                storedHash.getBytes(StandardCharsets.UTF_8),
                sha256Hex(submittedToken.trim()).getBytes(StandardCharsets.UTF_8)
        );
    }

    /** Reusable rate-limited 6-digit code validation (for Phase 5F/5G check-in). */
    public boolean validateActiveManualCode(String sessionId, String studentKey, String submittedCode) {
        if (!codeRateLimiter.allow(sessionId + "|" + studentKey)) {
            throw new CloudApiException(HttpStatus.TOO_MANY_REQUESTS, "CODE_RATE_LIMITED", "Too many invalid code attempts. Please wait.");
        }
        if (submittedCode == null || !submittedCode.trim().matches("^\\d{6}$")) return false;
        Optional<Map<String, Object>> opt = repo.findSessionByIdentifier(sessionId);
        if (opt.isEmpty()) return false;
        Map<String, Object> s = opt.get();
        String status = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
        if (!"LIVE".equals(status) && !"ACTIVE".equals(status)) return false;
        ZonedDateTime nowIst = currentIst();
        if (isSessionNotStarted(s, nowIst) || isSessionExpired(s, nowIst) || isQrExpired(s)) return false;
        String stored = FacultyRepository.str(s.get("attendance_code"), "");
        boolean match = !stored.isEmpty() && MessageDigest.isEqual(
                stored.getBytes(StandardCharsets.UTF_8),
                submittedCode.trim().getBytes(StandardCharsets.UTF_8)
        );
        if (match) codeRateLimiter.reset(sessionId + "|" + studentKey);
        return match;
    }

    // ================= PARTICIPANTS & MANUAL CORRECTIONS =================

    public List<Map<String, Object>> getSessionParticipants(CloudUserPrincipal actor, String idOrSessionId) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        Map<String, Object> s = requireOwnedSession(actor, idOrSessionId);
        String sid = String.valueOf(s.get("session_id"));
        return repo.findRecordsBySessionIds(List.of(sid)).stream().map(this::mapParticipant).toList();
    }

    @Transactional
    public Map<String, Object> correctAttendanceRecord(CloudUserPrincipal actor, long recordId, AttendanceCorrectionRequest req) {
        Map<String, Object> rec = repo.findRecordById(recordId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Attendance record not found."));
        String sessionId = String.valueOf(rec.get("session_id"));
        Map<String, Object> session = requireOwnedSession(actor, sessionId);
        String sessionStatus = FacultyRepository.str(session.get("status"), "").toUpperCase(Locale.ROOT);
        if (!"CLOSED".equals(sessionStatus) && !"EXPIRED".equals(sessionStatus)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SESSION_STILL_OPEN", "Manual corrections are permitted only for closed or expired sessions.");
        }
        String prevStatus = FacultyRepository.str(rec.get("attendance_status"), "");
        String newStatus = req.newStatus().trim().toUpperCase(Locale.ROOT);
        if (prevStatus.equalsIgnoreCase(newStatus)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "NO_CHANGE", "New status matches existing status.");
        }
        long studentUserId = ((Number) rec.get("student_user_id")).longValue();
        repo.updateRecordStatus(recordId, newStatus);
        repo.insertAttendanceCorrection(recordId, sessionId, studentUserId, prevStatus, newStatus, req.reason().trim(),
                actor.userId(), actor.email(), actor.role());
        audit.record(actor, "ATTENDANCE_CORRECTED", "ATTENDANCE_RECORD", String.valueOf(recordId),
                "Corrected record " + recordId + " (" + prevStatus + " -> " + newStatus + ") for session " + sessionId + ".");

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("recordId", recordId);
        out.put("sessionId", sessionId);
        out.put("previousStatus", prevStatus);
        out.put("newStatus", newStatus);
        out.put("reason", req.reason().trim());
        out.put("correctedBy", actor.email());
        return out;
    }

    public List<Map<String, Object>> getRecordCorrections(CloudUserPrincipal actor, long recordId) {
        Map<String, Object> rec = repo.findRecordById(recordId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Attendance record not found."));
        requireOwnedSession(actor, String.valueOf(rec.get("session_id")));
        return repo.findCorrectionsByRecordId(recordId).stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.get("id"));
            m.put("recordId", c.get("attendance_record_id"));
            m.put("sessionId", c.get("session_id"));
            m.put("previousStatus", c.get("previous_status"));
            m.put("newStatus", c.get("new_status"));
            m.put("reason", c.get("reason"));
            m.put("correctedByEmail", c.get("corrected_by_email"));
            m.put("correctedByRole", c.get("corrected_by_role"));
            m.put("createdAt", TimeUtils.toIsoUtc(c.get("created_at")));
            return m;
        }).toList();
    }

    // ================= HISTORY, REPORTS, ANALYTICS & EXPORT =================

    public List<Map<String, Object>> getReports(CloudUserPrincipal actor) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        List<Map<String, Object>> sessions = repo.findSessionsByFaculty(actor.userId()).stream()
                .filter(s -> {
                    String st = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
                    return !"CANCELLED".equals(st) && !"SCHEDULED".equals(st) && !"MISSED_REVIEW".equals(st);
                })
                .toList();
        if (sessions.isEmpty()) return List.of();
        List<String> sids = sessions.stream().map(s -> String.valueOf(s.get("session_id"))).toList();
        Map<String, List<Map<String, Object>>> recsBySession = groupRecords(repo.findRecordsBySessionIds(sids));

        List<Map<String, Object>> reports = new ArrayList<>(sessions.size());
        for (Map<String, Object> s : sessions) {
            String sid = String.valueOf(s.get("session_id"));
            List<Map<String, Object>> recs = recsBySession.getOrDefault(sid, List.of());
            long present = countByStatus(recs, "PRESENT");
            int total = recs.size();
            String start = FacultyRepository.str(s.get("start_time"), "");
            String end = FacultyRepository.str(s.get("end_time"), "");
            Map<String, Object> rep = new LinkedHashMap<>();
            rep.put("sessionId", sid);
            rep.put("subjectId", s.get("subject_id"));
            rep.put("subjectCode", FacultyRepository.str(s.get("subject_code"), FacultyRepository.str(s.get("subject_id"), "")));
            rep.put("subjectName", FacultyRepository.str(s.get("subject_name"), "Class Session"));
            rep.put("department", nullableTrim(s.get("department")));
            rep.put("semester", nullableTrim(s.get("semester")));
            rep.put("section", nullableTrim(s.get("section")));
            rep.put("date", FacultyRepository.str(s.get("session_date"), ""));
            rep.put("startTime", start);
            rep.put("endTime", end);
            rep.put("durationMinutes", computeDurationMinutes(start, end));
            rep.put("status", FacultyRepository.str(s.get("status"), "CLOSED"));
            rep.put("attendedCount", present);
            rep.put("eligibleCount", total);
            rep.put("attendancePercentage", total > 0 ? round1(present * 100.0 / total) : 0.0);
            rep.put("participants", recs.stream().map(this::mapParticipant).toList());
            reports.add(rep);
        }
        return reports;
    }

    public List<Map<String, Object>> getHistory(
            CloudUserPrincipal actor, String subjectId, String dateFrom, String dateTo,
            String department, String semester, String section, String status, String search, Integer page, Integer size
    ) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        List<Map<String, Object>> sessions = repo.findSessionsByFaculty(actor.userId());
        Map<String, Map<String, Object>> sessMap = new HashMap<>();
        List<String> sids = new ArrayList<>();
        for (Map<String, Object> s : sessions) {
            String sid = String.valueOf(s.get("session_id"));
            sessMap.put(sid, s);
            sids.add(sid);
        }
        String q = search == null ? "" : search.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> filtered = repo.findRecordsBySessionIds(sids).stream()
                .filter(r -> {
                    Map<String, Object> s = sessMap.get(String.valueOf(r.get("session_id")));
                    if (s == null) return false;
                    String d = FacultyRepository.str(s.get("session_date"), "");
                    if (subjectId != null && !subjectId.isBlank() && !subjectId.trim().equalsIgnoreCase(FacultyRepository.str(s.get("subject_id"), ""))) return false;
                    if (dateFrom != null && !dateFrom.isBlank() && d.compareTo(dateFrom.trim()) < 0) return false;
                    if (dateTo != null && !dateTo.isBlank() && d.compareTo(dateTo.trim()) > 0) return false;
                    if (department != null && !department.isBlank() && !department.trim().equalsIgnoreCase(FacultyRepository.str(s.get("department"), ""))) return false;
                    if (semester != null && !semester.isBlank() && !semester.trim().equals(FacultyRepository.str(s.get("semester"), ""))) return false;
                    if (section != null && !section.isBlank() && !section.trim().equalsIgnoreCase(FacultyRepository.str(s.get("section"), ""))) return false;
                    if (status != null && !status.isBlank() && !status.trim().equalsIgnoreCase(FacultyRepository.str(r.get("attendance_status"), ""))) return false;
                    if (!q.isEmpty()) {
                        String hay = (FacultyRepository.str(r.get("student_name"), "") + " " +
                                FacultyRepository.str(r.get("student_roll_number"), "") + " " +
                                FacultyRepository.str(s.get("subject_code"), "") + " " +
                                FacultyRepository.str(s.get("subject_name"), "")).toLowerCase(Locale.ROOT);
                        return hay.contains(q);
                    }
                    return true;
                })
                .map(r -> {
                    Map<String, Object> s = sessMap.get(String.valueOf(r.get("session_id")));
                    Map<String, Object> m = mapParticipant(r);
                    m.put("sessionId", r.get("session_id"));
                    m.put("date", s.get("session_date"));
                    m.put("subjectCode", s.get("subject_code"));
                    m.put("subjectName", s.get("subject_name"));
                    return m;
                }).toList();
        int p = PaginationUtils.normalizePage(page);
        int sz = PaginationUtils.normalizeSize(size == null ? 50 : size);
        int from = Math.min(PaginationUtils.offset(p, sz), filtered.size());
        int to = Math.min(from + sz, filtered.size());
        return filtered.subList(from, to);
    }

    public Map<String, Object> getAnalytics(CloudUserPrincipal actor) {
        reconcileExpiredSessionsForFaculty(actor.userId());
        List<Map<String, Object>> subjects = repo.findSubjectsByFaculty(actor.userId(), null, null, null, null);
        List<Map<String, Object>> allSessions = repo.findSessionsByFaculty(actor.userId());
        List<Map<String, Object>> validSessions = allSessions.stream()
                .filter(s -> {
                    String st = FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT);
                    return !"CANCELLED".equals(st) && !"SCHEDULED".equals(st) && !"MISSED_REVIEW".equals(st);
                })
                .toList();
        long activeCount = validSessions.stream()
                .filter(s -> Set.of("LIVE", "ACTIVE").contains(FacultyRepository.str(s.get("status"), "").toUpperCase(Locale.ROOT)))
                .count();
        List<String> sids = validSessions.stream().map(s -> String.valueOf(s.get("session_id"))).toList();
        List<Map<String, Object>> recs = repo.findRecordsBySessionIds(sids);
        long present = countByStatus(recs, "PRESENT");
        long absent = countByStatus(recs, "ABSENT");
        long rejected = countByStatus(recs, "REJECTED") + countByStatus(recs, "FAILED");
        long fraudFlags = repo.findFraudAlertsForFaculty(actor.userId()).size();
        double avgRate = recs.isEmpty() ? 0.0 : round1(present * 100.0 / recs.size());

        // Low-attendance students (<75%)
        Map<Long, long[]> perStudent = new HashMap<>();
        Map<Long, String> stuNames = new HashMap<>();
        for (Map<String, Object> r : recs) {
            if (!(r.get("student_user_id") instanceof Number n)) continue;
            long uid = n.longValue();
            stuNames.putIfAbsent(uid, FacultyRepository.str(r.get("student_name"), "Student"));
            long[] counts = perStudent.computeIfAbsent(uid, k -> new long[2]);
            counts[1]++;
            if ("PRESENT".equalsIgnoreCase(FacultyRepository.str(r.get("attendance_status"), ""))) counts[0]++;
        }
        List<Map<String, Object>> lowAttendance = new ArrayList<>();
        for (Map.Entry<Long, long[]> e : perStudent.entrySet()) {
            double pct = round1(e.getValue()[0] * 100.0 / e.getValue()[1]);
            if (pct < 75.0) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("studentUserId", e.getKey());
                m.put("studentName", stuNames.get(e.getKey()));
                m.put("present", e.getValue()[0]);
                m.put("total", e.getValue()[1]);
                m.put("attendancePercentage", pct);
                lowAttendance.add(m);
            }
        }

        // Daily & Monthly trends
        Map<String, long[]> daily = new TreeMap<>();
        Map<String, long[]> monthly = new TreeMap<>();
        Map<String, String> sessDateMap = new HashMap<>();
        for (Map<String, Object> s : validSessions) sessDateMap.put(String.valueOf(s.get("session_id")), FacultyRepository.str(s.get("session_date"), ""));
        for (Map<String, Object> r : recs) {
            String d = sessDateMap.getOrDefault(String.valueOf(r.get("session_id")), "");
            if (d.length() >= 7) {
                boolean isP = "PRESENT".equalsIgnoreCase(FacultyRepository.str(r.get("attendance_status"), ""));
                long[] dc = daily.computeIfAbsent(d, k -> new long[2]); dc[1]++; if (isP) dc[0]++;
                long[] mc = monthly.computeIfAbsent(d.substring(0, 7), k -> new long[2]); mc[1]++; if (isP) mc[0]++;
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("averageAttendanceRate", avgRate);
        out.put("totalClassesConducted", (long) validSessions.size());
        out.put("activeSessionsCount", activeCount);
        out.put("assignedSubjectsCount", subjects.size());
        out.put("totalEligibleStudents", listAssignedStudents(actor, null, null, null, null, false).size());
        out.put("totalFlaggedProxies", fraudFlags);
        out.put("verifiedAttendanceCount", present);
        out.put("absentCount", absent);
        out.put("suspiciousAttemptsCount", fraudFlags);
        out.put("failedVerificationCount", rejected);
        out.put("lowAttendanceStudents", lowAttendance);
        out.put("dailyTrends", daily.entrySet().stream().map(e -> Map.of("date", e.getKey(), "present", e.getValue()[0], "total", e.getValue()[1], "rate", round1(e.getValue()[0] * 100.0 / e.getValue()[1]))).toList());
        out.put("monthlyTrends", monthly.entrySet().stream().map(e -> Map.of("month", e.getKey(), "present", e.getValue()[0], "total", e.getValue()[1], "rate", round1(e.getValue()[0] * 100.0 / e.getValue()[1]))).toList());
        out.put("recentActivities", repo.findRecentActivitiesForFaculty(actor.userId(), 15));
        return out;
    }

    public String exportReportsCsv(CloudUserPrincipal actor) {
        StringBuilder sb = new StringBuilder("Session ID,Subject Code,Subject Name,Department,Semester,Section,Date,Start,End,Status,Present,Total,Attendance %\n");
        for (Map<String, Object> r : getReports(actor)) {
            sb.append(csv(r.get("sessionId"))).append(',')
              .append(csv(r.get("subjectCode"))).append(',')
              .append(csv(r.get("subjectName"))).append(',')
              .append(csv(r.get("department"))).append(',')
              .append(csv(r.get("semester"))).append(',')
              .append(csv(r.get("section"))).append(',')
              .append(csv(r.get("date"))).append(',')
              .append(csv(r.get("startTime"))).append(',')
              .append(csv(r.get("endTime"))).append(',')
              .append(csv(r.get("status"))).append(',')
              .append(csv(r.get("attendedCount"))).append(',')
              .append(csv(r.get("eligibleCount"))).append(',')
              .append(csv(r.get("attendancePercentage"))).append('\n');
        }
        return sb.toString();
    }

    // ================= FRAUD ALERTS (READ-ONLY) =================

    public List<Map<String, Object>> getFraudAlerts(CloudUserPrincipal actor) {
        return repo.findFraudAlertsForFaculty(actor.userId()).stream().map(this::mapFraud).toList();
    }

    public Map<String, Object> getFraudAlertById(CloudUserPrincipal actor, String id) {
        Map<String, Object> r = repo.findFraudAlertByIdForFaculty(id, actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Fraud assessment not found for your subjects."));
        Map<String, Object> dto = mapFraud(r);
        dto.put("triggeredRules", repo.findTriggeredRules(String.valueOf(dto.get("assessmentId"))).stream().map(tr -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ruleCode", tr.get("rule_code"));
            m.put("ruleDescription", tr.get("rule_description"));
            m.put("severity", tr.get("severity"));
            return m;
        }).toList());
        return dto;
    }

    // ================= INTERNAL HELPERS =================

    private Map<String, Object> requireOwnedSubject(CloudUserPrincipal actor, String idOrSubjectId) {
        Map<String, Object> s = repo.findSubjectByIdentifier(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        long owner = ((Number) s.get("faculty_user_id")).longValue();
        if (owner != actor.userId()) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied for unassigned subject.");
        }
        return s;
    }

    private Map<String, Object> requireOwnedSession(CloudUserPrincipal actor, String idOrSessionId) {
        Map<String, Object> s = repo.findSessionByIdentifier(idOrSessionId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Attendance session not found."));
        long owner = ((Number) s.get("faculty_user_id")).longValue();
        if (owner != actor.userId()) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied for another faculty member's session.");
        }
        return s;
    }

    private List<Map<String, Object>> resolveEligibleStudents(Map<String, Object> subject, boolean activeOnly, Instant sessionCreatedAtCutoff) {
        String subjectId = FacultyRepository.str(subject.get("subject_id"), "");
        List<Map<String, Object>> explicit = repo.findExplicitAssignments(subjectId);
        if (!explicit.isEmpty()) {
            List<Long> ids = new ArrayList<>();
            for (Map<String, Object> a : explicit) {
                Instant assignedAt = TimeUtils.toUtcInstant(a.get("assigned_at"));
                if (sessionCreatedAtCutoff != null && assignedAt != null && assignedAt.isAfter(sessionCreatedAtCutoff)) {
                    continue; // Do not retroactively mark newly enrolled students absent
                }
                if (a.get("student_user_id") instanceof Number n) ids.add(n.longValue());
            }
            return repo.findStudentsByUserIds(ids, activeOnly);
        }
        String dept = FacultyRepository.str(subject.get("department"), "");
        String sem = FacultyRepository.str(subject.get("semester"), "");
        String sec = FacultyRepository.str(subject.get("section"), "");
        if (dept.isEmpty() || sem.isEmpty() || sec.isEmpty()) return List.of();
        return repo.findStudentsByCohort(dept, sem, sec, activeOnly);
    }

    private void rotateCredentialsNow(long id) {
        String qr = generateQrToken();
        Instant now = currentInstant().truncatedTo(ChronoUnit.MILLIS);
        repo.rotateSessionCredentials(
                id,
                sha256Hex(qr),
                qr,
                generateManualCode(),
                Timestamp.from(now),
                Timestamp.from(now.plusSeconds(QR_ROTATION_INTERVAL_SECONDS))
        );
    }

    private void maybeRotateQrIfExpired(Map<String, Object> s) {
        if (isQrExpired(s) || FacultyRepository.str(s.get("plaintext_qr_token"), "").isEmpty()) {
            long id = ((Number) s.get("id")).longValue();
            String qr = generateQrToken();
            Instant now = currentInstant().truncatedTo(ChronoUnit.MILLIS);
            repo.rotateSessionQrIfExpired(
                    id,
                    sha256Hex(qr),
                    qr,
                    Timestamp.from(now),
                    Timestamp.from(now.plusSeconds(QR_ROTATION_INTERVAL_SECONDS)),
                    Timestamp.from(now)
            );
        }
    }

    private boolean isQrExpired(Map<String, Object> s) {
        Instant exp = TimeUtils.toUtcInstant(s.get("qr_expires_at"));
        return exp == null || !currentInstant().isBefore(exp);
    }

    private ZonedDateTime parseSessionDateTime(Map<String, Object> s, String timeKey) {
        try {
            LocalDate d = LocalDate.parse(FacultyRepository.str(s.get("session_date"), ""));
            LocalTime t = parseLocalTime(FacultyRepository.str(s.get(timeKey), ""));
            return ZonedDateTime.of(d, t, IST);
        } catch (Exception ex) {
            return null;
        }
    }

    private LocalTime parseLocalTime(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        return LocalTime.parse(trimmed.length() >= 5 ? trimmed.substring(0, 5) : trimmed);
    }

    private boolean isSessionNotStarted(Map<String, Object> s, ZonedDateTime nowIst) {
        ZonedDateTime startDt = parseSessionDateTime(s, "start_time");
        return startDt != null && startDt.isAfter(nowIst);
    }

    private boolean isSessionExpired(Map<String, Object> s, ZonedDateTime nowIst) {
        ZonedDateTime endDt = parseSessionDateTime(s, "end_time");
        return endDt != null && !nowIst.isBefore(endDt);
    }

    private record ScheduleWindow(String date, String startTime, String endTime, ZonedDateTime startDt, ZonedDateTime endDt) {}

    private ScheduleWindow validateSessionSchedule(String date, String start, String end, ZonedDateTime nowIst) {
        try {
            LocalDate d = LocalDate.parse(date.trim());
            LocalTime st = parseLocalTime(start);
            LocalTime en = parseLocalTime(end);
            if (!en.isAfter(st)) {
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_TIME_RANGE", "End time must be later than start time.");
            }
            ZonedDateTime startDt = ZonedDateTime.of(d, st, IST);
            ZonedDateTime endDt = ZonedDateTime.of(d, en, IST);
            if (!endDt.isAfter(nowIst)) {
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "EXPIRED_SESSION_TIME",
                        "Cannot schedule or save an attendance session that has already ended (IST).");
            }
            return new ScheduleWindow(d.format(DATE_FMT), st.format(TIME_FMT), en.format(TIME_FMT), startDt, endDt);
        } catch (CloudApiException e) {
            throw e;
        } catch (Exception ex) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_DATETIME", "Use YYYY-MM-DD date and HH:mm time formats (IST).");
        }
    }

    private void checkNoOverlappingSession(long facultyUserId, Map<String, Object> targetSubject,
                                           ZonedDateTime newStart, ZonedDateTime newEnd, Long excludeId) {
        String targetSubId = FacultyRepository.str(targetSubject.get("subject_id"), "");
        String targetDept = FacultyRepository.str(targetSubject.get("department"), "");
        String targetSem = FacultyRepository.str(targetSubject.get("semester"), "");
        String targetSec = FacultyRepository.str(targetSubject.get("section"), "");

        for (Map<String, Object> other : repo.findOverlappingCandidatesForFaculty(facultyUserId, excludeId)) {
            ZonedDateTime otherStart = parseSessionDateTime(other, "start_time");
            ZonedDateTime otherEnd = parseSessionDateTime(other, "end_time");
            if (otherStart == null || otherEnd == null) continue;
            boolean overlaps = newStart.isBefore(otherEnd) && newEnd.isAfter(otherStart);
            if (!overlaps) continue;

            String otherSubId = FacultyRepository.str(other.get("subject_id"), "");
            boolean sameSubject = targetSubId.equalsIgnoreCase(otherSubId);
            boolean sameCohort = !targetDept.isEmpty() && !targetSem.isEmpty() && !targetSec.isEmpty()
                    && targetDept.equalsIgnoreCase(FacultyRepository.str(other.get("department"), ""))
                    && targetSem.equalsIgnoreCase(FacultyRepository.str(other.get("semester"), ""))
                    && targetSec.equalsIgnoreCase(FacultyRepository.str(other.get("section"), ""));
            if (sameSubject || sameCohort) {
                throw new CloudApiException(HttpStatus.CONFLICT, "ACTIVE_SESSION_EXISTS",
                        "An overlapping session already exists for " + FacultyRepository.str(other.get("subject_code"), otherSubId) +
                                " on " + FacultyRepository.str(other.get("session_date"), "") +
                                " (" + FacultyRepository.str(other.get("start_time"), "") + "-" + FacultyRepository.str(other.get("end_time"), "") + " IST).");
            }
        }
    }

    private double parseDouble(String raw, double fallback) {
        try { return raw == null || raw.isBlank() ? fallback : Double.parseDouble(raw.trim()); }
        catch (Exception e) { return fallback; }
    }

    private static String generateQrToken() {
        byte[] bytes = new byte[24];
        SECURE_RANDOM.nextBytes(bytes);
        return "QR_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String generateManualCode() {
        return String.format("%06d", SECURE_RANDOM.nextInt(1_000_000));
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable.", e);
        }
    }

    private static String csv(Object v) {
        String s = v == null ? "" : String.valueOf(v);
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private Map<String, Object> mapSubject(Map<String, Object> s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(s.get("id")));
        m.put("subjectId", s.get("subject_id"));
        m.put("subjectCode", s.get("subject_code"));
        m.put("code", s.get("subject_code"));
        m.put("subjectName", s.get("subject_name"));
        m.put("name", s.get("subject_name"));
        m.put("department", s.get("department"));
        m.put("course", s.get("course"));
        m.put("academicYear", s.get("academic_year"));
        m.put("semester", s.get("semester"));
        m.put("section", s.get("section"));
        m.put("status", s.get("status"));
        return m;
    }

    private Map<String, Object> mapStudentSafe(Map<String, Object> s, Map<Long, String> face, Map<String, String> dev) {
        long id = ((Number) s.get("id")).longValue();
        String email = FacultyRepository.str(s.get("email"), "").toLowerCase(Locale.ROOT);
        String faceSt = face.getOrDefault(id, "PENDING");
        String devSt = dev.getOrDefault(email, "PENDING");
        String sem = FacultyRepository.str(s.get("academic_year"), "1");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(id));
        m.put("userId", s.get("user_id"));
        m.put("studentId", s.get("student_id"));
        m.put("rollNumber", s.get("student_id"));
        m.put("fullName", s.get("full_name"));
        m.put("name", s.get("full_name"));
        m.put("email", s.get("email"));
        m.put("department", s.get("department"));
        m.put("course", s.get("course"));
        m.put("year", sem);
        m.put("semester", sem);
        m.put("section", s.get("section"));
        m.put("status", s.get("status"));
        m.put("enrollmentStatus", s.get("enrollment_status"));
        m.put("faceEnrollmentStatus", faceSt);
        m.put("deviceEnrollmentStatus", devSt);
        m.put("faceRegistered", "COMPLETED".equalsIgnoreCase(faceSt) || "REGISTERED".equalsIgnoreCase(faceSt));
        m.put("deviceRegistered", "COMPLETED".equalsIgnoreCase(devSt));
        return m;
    }

    private Map<String, Object> mapSessionForOwner(Map<String, Object> s, List<Map<String, Object>> recs, boolean includeSecretsIfOpen, String ownerName) {
        String st = FacultyRepository.str(s.get("status"), "SCHEDULED").toUpperCase(Locale.ROOT);
        boolean live = "LIVE".equals(st) || "ACTIVE".equals(st);
        long present = countByStatus(recs, "PRESENT");
        long absent = countByStatus(recs, "ABSENT");
        long pending = countByStatus(recs, "PENDING");
        long rejected = countByStatus(recs, "REJECTED");
        long suspicious = countByStatus(recs, "SUSPICIOUS");

        ZonedDateTime nowIst = currentIst();
        Instant nowUtc = currentInstant();
        ZonedDateTime startDt = parseSessionDateTime(s, "start_time");
        ZonedDateTime endDt = parseSessionDateTime(s, "end_time");
        long remainingSeconds = endDt != null ? Math.max(0L, Duration.between(nowIst, endDt).getSeconds()) : 0L;
        long secondsUntilStart = startDt != null ? Math.max(0L, Duration.between(nowIst, startDt).getSeconds()) : 0L;

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(s.get("id")));
        m.put("sessionId", s.get("session_id"));
        m.put("subjectId", s.get("subject_id"));
        m.put("subjectCode", s.get("subject_code"));
        m.put("subjectName", s.get("subject_name"));
        m.put("facultyName", ownerName != null && !ownerName.isBlank() ? ownerName : null);
        m.put("department", nullableTrim(s.get("department")));
        m.put("semester", nullableTrim(s.get("semester")));
        m.put("section", nullableTrim(s.get("section")));
        m.put("sessionDate", s.get("session_date"));
        m.put("startTime", s.get("start_time"));
        m.put("endTime", s.get("end_time"));
        m.put("startAt", startDt != null ? startDt.toOffsetDateTime().toString() : null);
        m.put("endAt", endDt != null ? endDt.toOffsetDateTime().toString() : null);
        m.put("serverNow", nowUtc.toString());
        m.put("remainingSeconds", remainingSeconds);
        m.put("secondsUntilStart", secondsUntilStart);
        m.put("status", st);
        m.put("allowedRadiusMeters", s.get("allowed_radius_meters"));
        m.put("locationSource", s.get("location_source"));
        m.put("locationAccuracyMeters", s.get("location_accuracy_meters"));
        if (includeSecretsIfOpen) {
            m.put("latitude", s.get("latitude"));
            m.put("longitude", s.get("longitude"));
        }
        m.put("attendedCount", present);
        m.put("absentCount", absent);
        m.put("pendingCount", pending);
        m.put("rejectedCount", rejected);
        m.put("suspiciousCount", suspicious);
        m.put("totalStudents", recs.size());
        m.put("eligibleCountAvailable", true);
        m.put("attendancePercentage", recs.isEmpty() ? 0.0 : round1(present * 100.0 / recs.size()));
        if (includeSecretsIfOpen && live) {
            Instant qrExp = TimeUtils.toUtcInstant(s.get("qr_expires_at"));
            long qrRemainingSeconds = qrExp != null
                    ? Math.max(0L, (long) Math.ceil(Duration.between(nowUtc, qrExp).toMillis() / 1000.0))
                    : 0L;
            m.put("qrToken", s.get("plaintext_qr_token"));
            m.put("attendanceCode", s.get("attendance_code"));
            m.put("qrIssuedAt", TimeUtils.toIsoUtc(s.get("qr_issued_at")));
            m.put("qrExpiresAt", TimeUtils.toIsoUtc(s.get("qr_expires_at")));
            m.put("qrRotationIntervalSeconds", QR_ROTATION_INTERVAL_SECONDS);
            m.put("qrRemainingSeconds", qrRemainingSeconds);
        }
        m.put("createdAt", TimeUtils.toIsoUtc(s.get("created_at")));
        return m;
    }

    private Map<String, Object> mapParticipant(Map<String, Object> r) {
        String markedAt = TimeUtils.toIsoUtc(r.get("marked_at"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(r.get("id")));
        m.put("studentUserId", r.get("student_user_id"));
        m.put("studentName", r.get("student_name"));
        m.put("studentRollNumber", r.get("student_roll_number"));
        m.put("department", r.get("department"));
        m.put("semester", r.get("semester"));
        m.put("section", r.get("section"));
        m.put("attendanceStatus", r.get("attendance_status"));
        m.put("decision", r.get("decision"));
        m.put("markedAt", markedAt);
        m.put("time", markedAt.length() >= 16 ? markedAt.substring(11, 16) : "");
        return m;
    }

    private Map<String, Object> mapFraud(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.get("id"));
        m.put("assessmentId", r.get("assessment_id"));
        m.put("attemptId", r.get("attempt_id"));
        m.put("sessionId", r.get("session_id"));
        m.put("studentUserId", r.get("student_user_id"));
        m.put("studentName", r.get("student_name"));
        m.put("studentRoll", r.get("student_roll"));
        m.put("department", r.get("department"));
        m.put("subjectName", r.get("subject_name"));
        m.put("subjectCode", r.get("subject_code"));
        m.put("sessionDate", r.get("session_date"));
        m.put("sessionTime", r.get("session_time"));
        m.put("attendanceStatus", r.get("attendance_status"));
        m.put("decision", r.get("decision"));
        m.put("fraudStatus", r.get("decision"));
        m.put("riskLevel", r.get("risk_level"));
        m.put("timestamp", TimeUtils.toIsoUtc(r.get("created_at")));
        m.put("qrStatus", r.get("qr_status"));
        m.put("faceStatus", r.get("face_status"));
        m.put("locationStatus", r.get("location_status"));
        m.put("deviceStatus", r.get("device_status"));
        m.put("mlAnomalyScore", r.get("ml_anomaly_score"));
        m.put("mlAnomalyLabel", r.get("ml_anomaly_label"));
        return m;
    }

    private static Map<String, List<Map<String, Object>>> groupRecords(List<Map<String, Object>> recs) {
        Map<String, List<Map<String, Object>>> map = new HashMap<>();
        for (Map<String, Object> r : recs) map.computeIfAbsent(String.valueOf(r.get("session_id")), k -> new ArrayList<>()).add(r);
        return map;
    }

    private static long countByStatus(List<Map<String, Object>> recs, String target) {
        return recs.stream().filter(r -> target.equalsIgnoreCase(FacultyRepository.str(r.get("attendance_status"), ""))).count();
    }

    private static double round1(double v) { return Math.round(v * 10.0) / 10.0; }

    private static String nullableTrim(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static Integer computeDurationMinutes(String start, String end) {
        try {
            if (start.isBlank() || end.isBlank()) return null;
            LocalTime st = LocalTime.parse(start.length() >= 5 ? start.substring(0, 5) : start);
            LocalTime en = LocalTime.parse(end.length() >= 5 ? end.substring(0, 5) : end);
            long mins = Duration.between(st, en).toMinutes();
            return mins >= 0 ? (int) mins : null;
        } catch (Exception ex) { return null; }
    }
}
