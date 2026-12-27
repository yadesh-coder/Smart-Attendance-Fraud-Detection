package com.smartattendance.attendance.service;



import com.smartattendance.attendance.dto.*;

import com.smartattendance.attendance.entity.*;

import com.smartattendance.attendance.exception.AttendanceException;

import com.smartattendance.attendance.repository.*;

import org.springframework.beans.factory.annotation.Autowired;

import org.springframework.dao.DataIntegrityViolationException;

import org.springframework.http.HttpStatus;

import org.springframework.stereotype.Service;

import org.springframework.transaction.PlatformTransactionManager;

import org.springframework.transaction.TransactionDefinition;

import org.springframework.transaction.annotation.Transactional;

import org.springframework.transaction.support.TransactionSynchronization;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import org.springframework.transaction.support.TransactionTemplate;



import java.nio.charset.StandardCharsets;

import java.security.MessageDigest;

import java.security.NoSuchAlgorithmException;

import java.security.SecureRandom;

import java.time.LocalDateTime;

import java.time.ZoneId;

import java.time.ZonedDateTime;

import java.util.*;

import java.util.stream.Collectors;

import org.springframework.scheduling.annotation.Scheduled;



@Service

public class AttendanceService {



    private final AttendanceSessionRepository sessionRepository;

    private final AttendanceVerificationAttemptRepository verificationAttemptRepository;

    private final AttendanceRecordRepository recordRepository;

    private final FacultyServiceClient facultyServiceClient;

    private final StudentServiceClient studentServiceClient;

    private final FraudServiceClient fraudServiceClient;

    private final MlFeatureClient mlFeatureClient;
    private final AbsentMarkingService absentMarkingService;
    private TransactionTemplate writeTx;
    private TransactionTemplate readTx;

    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired(required = false)
    public void setTransactionManager(PlatformTransactionManager transactionManager) {
        if (transactionManager != null) {
            this.writeTx = new TransactionTemplate(transactionManager);
            this.writeTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            this.readTx = new TransactionTemplate(transactionManager);
            this.readTx.setReadOnly(true);
            this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_SUPPORTS);
        }
    }

    private <T> T inWriteTx(java.util.function.Supplier<T> action) {
        if (writeTx == null) {
            return action.get();
        }
        return writeTx.execute(status -> action.get());
    }

    private <T> T inReadTx(java.util.function.Supplier<T> action) {
        if (readTx == null) {
            return action.get();
        }
        return readTx.execute(status -> action.get());
    }



    public AttendanceService(AttendanceSessionRepository sessionRepository,

                              AttendanceVerificationAttemptRepository verificationAttemptRepository,

                              AttendanceRecordRepository recordRepository,

                              FacultyServiceClient facultyServiceClient,

                              StudentServiceClient studentServiceClient,

                              FraudServiceClient fraudServiceClient) {

        this(sessionRepository, verificationAttemptRepository, recordRepository,

                facultyServiceClient, studentServiceClient, fraudServiceClient, null, null);

    }

    public AttendanceService(AttendanceSessionRepository sessionRepository,

                              AttendanceVerificationAttemptRepository verificationAttemptRepository,

                              AttendanceRecordRepository recordRepository,

                              FacultyServiceClient facultyServiceClient,

                              StudentServiceClient studentServiceClient,

                              FraudServiceClient fraudServiceClient,

                              MlFeatureClient mlFeatureClient) {

        this(sessionRepository, verificationAttemptRepository, recordRepository,

                facultyServiceClient, studentServiceClient, fraudServiceClient, mlFeatureClient, null);

    }

    @Autowired

    public AttendanceService(AttendanceSessionRepository sessionRepository,

                              AttendanceVerificationAttemptRepository verificationAttemptRepository,

                              AttendanceRecordRepository recordRepository,

                              FacultyServiceClient facultyServiceClient,

                              StudentServiceClient studentServiceClient,

                              FraudServiceClient fraudServiceClient,

                              MlFeatureClient mlFeatureClient,

                              AbsentMarkingService absentMarkingService) {

        this.sessionRepository = sessionRepository;

        this.verificationAttemptRepository = verificationAttemptRepository;

        this.recordRepository = recordRepository;

        this.facultyServiceClient = facultyServiceClient;

        this.studentServiceClient = studentServiceClient;

        this.fraudServiceClient = fraudServiceClient;

        this.mlFeatureClient = mlFeatureClient;

        this.absentMarkingService = absentMarkingService;

    }



    @Transactional

    public AttendanceSessionResponse createSession(CreateSessionRequest request, Long facultyUserId, String bearerToken) {

        if (request.getSubjectId() == null || request.getSubjectId().isBlank()) {

            throw new AttendanceException("Subject ID is required.", HttpStatus.BAD_REQUEST);

        }

        // ONE Authoritative Server Timestamp & End Calculation

        ZoneId istZone = ZoneId.of("Asia/Kolkata");

        ZonedDateTime nowServer = ZonedDateTime.now(istZone);

        String sessionDate;

        String startTime;

        String endTime;

        ZonedDateTime endServer;



        if (request.getDurationMinutes() != null) {

            int dur = request.getDurationMinutes();

            if (dur <= 0 || dur > 480) {

                throw new AttendanceException("Session duration must be between 1 and 480 minutes.", HttpStatus.BAD_REQUEST);

            }

            // Always derive sessionDate, startTime, endTime from the authoritative IST server clock
            // so a client UTC date (e.g. between 00:00 and 05:30 IST) cannot shift sessionDate back a day.
            endServer = nowServer.plusMinutes(dur);

            sessionDate = nowServer.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"));

            startTime = nowServer.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));

            endTime = endServer.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));

        } else {

            String rawDate = request.getSessionDate();

            String rawStart = request.getStartTime();

            String rawEnd = request.getEndTime();

            if (rawStart == null || rawStart.isBlank()) {

                throw new AttendanceException("Start time is required when durationMinutes is not specified.", HttpStatus.BAD_REQUEST);

            }

            if (rawEnd == null || rawEnd.isBlank()) {

                throw new AttendanceException("End time is required when durationMinutes is not specified.", HttpStatus.BAD_REQUEST);

            }

            java.time.LocalDate parsedDate;

            if (rawDate != null && !rawDate.isBlank()) {

                try {

                    parsedDate = java.time.LocalDate.parse(rawDate.trim());

                } catch (Exception ex) {

                    throw new AttendanceException("Invalid sessionDate format. Expected yyyy-MM-dd.", HttpStatus.BAD_REQUEST);

                }

            } else {

                parsedDate = nowServer.toLocalDate();

            }

            java.time.LocalTime parsedStart;

            java.time.LocalTime parsedEnd;

            try {

                parsedStart = java.time.LocalTime.parse(rawStart.trim());

                parsedEnd = java.time.LocalTime.parse(rawEnd.trim());

            } catch (Exception ex) {

                throw new AttendanceException("Invalid startTime or endTime format. Expected HH:mm.", HttpStatus.BAD_REQUEST);

            }

            if (!parsedEnd.isAfter(parsedStart)) {

                throw new AttendanceException("Session endTime must be strictly after startTime.", HttpStatus.BAD_REQUEST);

            }

            long spanMinutes = java.time.Duration.between(parsedStart, parsedEnd).toMinutes();

            if (spanMinutes <= 0 || spanMinutes > 480) {

                throw new AttendanceException("Session duration must be between 1 and 480 minutes.", HttpStatus.BAD_REQUEST);

            }

            endServer = ZonedDateTime.of(parsedDate, parsedEnd, istZone);

            sessionDate = parsedDate.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd"));

            startTime = parsedStart.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));

            endTime = parsedEnd.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));

        }



        if (request.getLatitude() != null && (request.getLatitude() < -90.0 || request.getLatitude() > 90.0)) {

            throw new AttendanceException("Latitude must be between -90 and 90 degrees.", HttpStatus.BAD_REQUEST);

        }

        if (request.getLongitude() != null && (request.getLongitude() < -180.0 || request.getLongitude() > 180.0)) {

            throw new AttendanceException("Longitude must be between -180 and 180 degrees.", HttpStatus.BAD_REQUEST);

        }

        if (request.getAllowedRadiusMeters() != null && (request.getAllowedRadiusMeters() <= 0 || request.getAllowedRadiusMeters() > 50000.0)) {

            throw new AttendanceException("Allowed radius must be positive and reasonable (max 50km).", HttpStatus.BAD_REQUEST);

        }



        // Validate faculty profile active

        Map<String, Object> facultyProfile = facultyServiceClient.getFacultyProfile(bearerToken);

        if (facultyProfile == null || !"ACTIVE".equalsIgnoreCase(String.valueOf(facultyProfile.get("status")))) {

            throw new AttendanceException("Inactive faculty members cannot create attendance sessions.", HttpStatus.FORBIDDEN);

        }



        // Validate Subject with Faculty Service

        Map<String, Object> subjectDetails = facultyServiceClient.getSubjectDetails(request.getSubjectId(), bearerToken);

        if (subjectDetails == null) {

            throw new AttendanceException("Subject record not found.", HttpStatus.NOT_FOUND);

        }



        String subjectStatus = String.valueOf(subjectDetails.get("status"));

        if (!"ACTIVE".equalsIgnoreCase(subjectStatus)) {

            throw new AttendanceException("Subject is INACTIVE. Cannot create session for inactive subject.", HttpStatus.BAD_REQUEST);

        }



        Object ownerUserIdObj = subjectDetails.get("facultyUserId");

        Long ownerUserId = ownerUserIdObj instanceof Number ? ((Number) ownerUserIdObj).longValue() : Long.parseLong(String.valueOf(ownerUserIdObj));

        if (!ownerUserId.equals(facultyUserId)) {

            throw new AttendanceException("Access denied: You do not own this subject.", HttpStatus.FORBIDDEN);

        }



        String subjectName = String.valueOf(subjectDetails.get("subjectName"));

        String subjectCode = subjectDetails.get("subjectCode") != null ? String.valueOf(subjectDetails.get("subjectCode")) : request.getSubjectId();



        // Prevent Duplicate Active/Scheduled Sessions for the same Faculty, Subject, Date, and Time Slot

        List<String> activeStatuses = Arrays.asList("LIVE", "ACTIVE", "CREATED", "SCHEDULED");

        List<AttendanceSessionEntity> existingSessions = sessionRepository.findByFacultyUserIdAndSubjectIdAndSessionDateAndStartTimeAndEndTimeAndStatusIn(

                facultyUserId, request.getSubjectId(), sessionDate, startTime, endTime, activeStatuses);

        if (!existingSessions.isEmpty()) {

            throw new AttendanceException("A session with the same faculty, subject, date, and time slot already exists.", HttpStatus.BAD_REQUEST);

        }



        String sessionId = "SESS_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();

        String plaintextQrToken = "QR_" + UUID.randomUUID().toString();

        // 1. Strict Server-Side Validation for Faculty Session GPS

        Double lat = request.getLatitude();

        Double lon = request.getLongitude();

        Double radius = request.getAllowedRadiusMeters();

        if (radius == null) {

            radius = resolveDefaultGeofenceRadiusMeters();

        }



        if (lat == null || Double.isNaN(lat) || Double.isInfinite(lat) || lat < -90.0 || lat > 90.0 ||

            lon == null || Double.isNaN(lon) || Double.isInfinite(lon) || lon < -180.0 || lon > 180.0) {

            throw new AttendanceException("Valid faculty GPS coordinates (latitude and longitude) are required to create an attendance session.", HttpStatus.BAD_REQUEST);

        }



        if (radius <= 0.0 || Double.isNaN(radius) || Double.isInfinite(radius)) {

            throw new AttendanceException("Allowed radius must be greater than 0 meters.", HttpStatus.BAD_REQUEST);

        }



        String locationSource = "MANUAL_MAP".equalsIgnoreCase(request.getLocationSource())
                ? "MANUAL_MAP"
                : "BROWSER_GPS";

        if ("BROWSER_GPS".equals(locationSource)) {
            if (request.getLocationAccuracyMeters() != null) {
                Double acc = request.getLocationAccuracyMeters();
                if (Double.isNaN(acc) || Double.isInfinite(acc) || acc < 0.0 || acc > 200.0) {
                    throw new AttendanceException("Faculty GPS accuracy is too low (must be <= 200m) to establish session reference location. Retry outdoors or select the classroom on the map.", HttpStatus.BAD_REQUEST);
                }
            }
            if (request.getLocationTimestamp() != null) {
                long currentMs = System.currentTimeMillis();
                long ageMs = currentMs - request.getLocationTimestamp();
                if (request.getLocationTimestamp() < 0 || ageMs > 300000 || ageMs < -60000) {
                    throw new AttendanceException("Faculty GPS reading is stale (> 5 minutes old). Please refresh your location.", HttpStatus.BAD_REQUEST);
                }
            }
        }



        String qrTokenHash = hashQrToken(plaintextQrToken);

        String attendanceCode = String.format("%06d", secureRandom.nextInt(1000000));



        AttendanceSessionEntity session = new AttendanceSessionEntity(

                sessionId,

                facultyUserId,

                request.getSubjectId(),

                subjectName,

                sessionDate,

                startTime,

                endTime,

                qrTokenHash

        );



        session.setSubjectCode(subjectCode);



        session.setPlaintextQrToken(plaintextQrToken);

        session.setAttendanceCode(attendanceCode);

        session.setStatus("LIVE");

        session.setQrIssuedAt(nowServer.toLocalDateTime());

        session.setQrExpiresAt(endServer.toLocalDateTime());



        session.setLatitude(lat);

        session.setLongitude(lon);

        session.setAllowedRadiusMeters(radius);

        // Never fabricate GPS accuracy: MANUAL_MAP has null accuracy, BROWSER_GPS stores actual reported accuracy
        session.setLocationAccuracyMeters("MANUAL_MAP".equals(locationSource) ? null : request.getLocationAccuracyMeters());

        session.setLocationTimestamp(request.getLocationTimestamp() != null ? request.getLocationTimestamp() : System.currentTimeMillis());

        session.setLocationSource(locationSource);



        AttendanceSessionEntity saved = sessionRepository.save(session);

        return mapToResponse(saved, plaintextQrToken, subjectCode, true);

    }



    @Transactional(readOnly = true)

    public List<AttendanceSessionResponse> getFacultySessions(Long facultyUserId) {

        return getFacultySessions(facultyUserId, null);

    }

    @Transactional(readOnly = true)

    public List<AttendanceSessionResponse> getFacultySessions(Long facultyUserId, String bearerToken) {

        Optional<List<Map<String, Object>>> studentRosterOpt = Optional.empty();

        if (bearerToken != null && !bearerToken.isBlank()) {

            try {

                Optional<List<Map<String, Object>>> fetched = studentServiceClient.fetchAllStudents(bearerToken);

                studentRosterOpt = fetched != null ? fetched : Optional.empty();

            } catch (Exception ignored) {

                studentRosterOpt = Optional.empty();

            }

        }

        final Optional<List<Map<String, Object>>> rosterSnapshot = studentRosterOpt;
        final Map<String, Map<String, Object>> subjectDetailsCache = new HashMap<>();

        List<AttendanceSessionEntity> sessions = sessionRepository.findByFacultyUserId(facultyUserId);
        if (sessions == null || sessions.isEmpty()) {
            return new ArrayList<>();
        }

        // Batch-load attendance records for all faculty sessions in ONE SQL query (avoids N+1 countPresentStudents)
        Set<String> allSessionKeys = new HashSet<>();
        Map<String, String> keyToCanonical = new HashMap<>();
        for (AttendanceSessionEntity s : sessions) {
            if (s.getSessionId() != null) {
                allSessionKeys.add(s.getSessionId());
                keyToCanonical.put(s.getSessionId(), s.getSessionId());
            }
            if (s.getId() != null) {
                String numKey = String.valueOf(s.getId());
                allSessionKeys.add(numKey);
                keyToCanonical.putIfAbsent(numKey, s.getSessionId());
            }
        }
        Map<String, Map<Long, AttendanceRecordEntity>> recordsBySession = new HashMap<>();
        if (!allSessionKeys.isEmpty()) {
            for (AttendanceRecordEntity r : recordRepository.findBySessionIdIn(allSessionKeys)) {
                if (r.getStudentUserId() == null) continue;
                String canonical = keyToCanonical.getOrDefault(r.getSessionId(), r.getSessionId());
                recordsBySession
                        .computeIfAbsent(canonical, k -> new LinkedHashMap<>())
                        .merge(r.getStudentUserId(), r, this::pickPreferredRecord);
            }
        }

        // Sort newest sessions first by date, startTime, and id
        List<AttendanceSessionEntity> sortedSessions = new ArrayList<>(sessions);
        sortedSessions.sort((a, b) -> {
            String da = a.getSessionDate() != null ? a.getSessionDate() : "";
            String db = b.getSessionDate() != null ? b.getSessionDate() : "";
            int cDate = db.compareTo(da);
            if (cDate != 0) return cDate;
            String ta = a.getStartTime() != null ? a.getStartTime() : "";
            String tb = b.getStartTime() != null ? b.getStartTime() : "";
            int cTime = tb.compareTo(ta);
            if (cTime != 0) return cTime;
            long ia = a.getId() != null ? a.getId() : 0L;
            long ib = b.getId() != null ? b.getId() : 0L;
            return Long.compare(ib, ia);
        });

        return sortedSessions.stream()

                .map(s -> {

                    Map<String, Object> subjectDetails = fetchSubjectDetailsCached(s.getSubjectId(), bearerToken, subjectDetailsCache);
                    String resolvedCode = extractSubjectField(subjectDetails, "subjectCode", s.getSubjectCode());
                    String resolvedName = extractSubjectField(subjectDetails, "subjectName", s.getSubjectName());

                    AttendanceSessionResponse res = mapToResponse(s, s.getPlaintextQrToken(), resolvedCode, resolvedName, true);

                    int presentCount = (int) recordsBySession
                            .getOrDefault(s.getSessionId(), Collections.emptyMap())
                            .values().stream()
                            .filter(r -> "PRESENT".equalsIgnoreCase(r.getAttendanceStatus()))
                            .map(AttendanceRecordEntity::getStudentUserId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .count();

                    Optional<Integer> eligibleOpt = computeEligibleCount(s, subjectDetails, rosterSnapshot);

                    res.setAttendedCount(presentCount);

                    if (eligibleOpt.isPresent()) {

                        res.setTotalStudents(eligibleOpt.get());

                        res.setEligibleCountAvailable(true);

                    } else {

                        res.setTotalStudents(null);

                        res.setEligibleCountAvailable(false);

                    }

                    return res;

                })

                .collect(Collectors.toList());

    }



    private AttendanceSessionEntity findSessionByIdOrSessionId(String idOrSessionId) {

        if (idOrSessionId == null || idOrSessionId.isBlank()) {

            throw new AttendanceException("Session ID is required.", HttpStatus.BAD_REQUEST);

        }

        String clean = idOrSessionId.trim();

        try {

            Long numericId = Long.parseLong(clean);

            var opt = sessionRepository.findById(numericId);

            if (opt.isPresent()) return opt.get();

        } catch (NumberFormatException ignored) {}



        var optSession = sessionRepository.findBySessionId(clean);

        if (optSession.isPresent()) return optSession.get();



        var optCode = sessionRepository.findByAttendanceCode(clean);

        if (optCode.isPresent()) return optCode.get();



        throw new AttendanceException("Attendance session not found for: " + idOrSessionId, HttpStatus.NOT_FOUND);

    }



    @Transactional(readOnly = true)

    public AttendanceSessionResponse getFacultySessionById(Long id, Long facultyUserId) {

        return getFacultySessionById(String.valueOf(id), facultyUserId);

    }



    @Transactional(readOnly = true)

    public AttendanceSessionResponse getFacultySessionById(String idOrSessionId, Long facultyUserId) {

        return getFacultySessionById(idOrSessionId, facultyUserId, null);

    }

    @Transactional(readOnly = true)

    public AttendanceSessionResponse getFacultySessionById(String idOrSessionId, Long facultyUserId, String bearerToken) {

        AttendanceSessionEntity session = findSessionByIdOrSessionId(idOrSessionId);



        if (!session.getFacultyUserId().equals(facultyUserId)) {

            throw new AttendanceException("Access denied: You do not own this attendance session.", HttpStatus.FORBIDDEN);

        }



        Map<String, Object> subjectDetails = fetchSubjectDetailsCached(session.getSubjectId(), bearerToken, null);
        String resolvedCode = extractSubjectField(subjectDetails, "subjectCode", session.getSubjectCode());
        String resolvedName = extractSubjectField(subjectDetails, "subjectName", session.getSubjectName());

        AttendanceSessionResponse res = mapToResponse(session, session.getPlaintextQrToken(), resolvedCode, resolvedName, true);

        int presentCount = countPresentStudents(session);

        Optional<List<Map<String, Object>>> allStudentsOpt = Optional.empty();

        if (bearerToken != null && !bearerToken.isBlank()) {

            try {

                Optional<List<Map<String, Object>>> fetched = studentServiceClient.fetchAllStudents(bearerToken);

                allStudentsOpt = fetched != null ? fetched : Optional.empty();

            } catch (Exception ignored) {

                allStudentsOpt = Optional.empty();

            }

        }

        Optional<Integer> eligibleOpt = computeEligibleCount(session, subjectDetails, allStudentsOpt);

        res.setAttendedCount(presentCount);

        if (eligibleOpt.isPresent()) {

            res.setTotalStudents(eligibleOpt.get());

            res.setEligibleCountAvailable(true);

        } else {

            res.setTotalStudents(null);

            res.setEligibleCountAvailable(false);

        }

        return res;

    }



    @Transactional(readOnly = true)

    public List<AttendanceRecordResponse> getSessionAttendanceRecordsForFaculty(String idOrSessionId, Long facultyUserId) {

        return getSessionParticipants(idOrSessionId, facultyUserId, null);

    }



    @Transactional(readOnly = true)

    public List<AttendanceRecordResponse> getSessionParticipants(String idOrSessionId, Long facultyUserId, String bearerToken) {

        AttendanceSessionEntity session = findSessionByIdOrSessionId(idOrSessionId);



        if (!session.getFacultyUserId().equals(facultyUserId)) {

            throw new AttendanceException("Access denied: You do not own this attendance session.", HttpStatus.FORBIDDEN);

        }



        List<AttendanceRecordEntity> records = findMergedRecordsForSession(session);

        // Batch-fetch student roster ONCE to avoid sequential per-record HTTP calls
        Map<Long, Map<String, Object>> studentsByUserId = new HashMap<>();
        try {
            List<Map<String, Object>> allStudents = studentServiceClient.getAllStudents(bearerToken);
            if (allStudents != null) {
                for (Map<String, Object> st : allStudents) {
                    Object uidObj = st.get("userId");
                    Object idObj = st.get("id");
                    if (uidObj != null) {
                        try {
                            studentsByUserId.put(Long.parseLong(String.valueOf(uidObj)), st);
                        } catch (NumberFormatException ignored) {}
                    }
                    if (idObj != null) {
                        try {
                            studentsByUserId.putIfAbsent(Long.parseLong(String.valueOf(idObj)), st);
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        } catch (Exception ignored) {}

        return records.stream().map(r -> {
            AttendanceRecordResponse res = new AttendanceRecordResponse(
                    r.getId(),
                    session.getSessionId(),
                    r.getStudentUserId(),
                    r.getVerificationAttemptId(),
                    r.getAttendanceStatus(),
                    r.getDecision(),
                    r.getMarkedAt()
            );
            if (r.getMarkedAt() != null) {
                res.setDate(r.getMarkedAt().toLocalDate().toString());
                res.setTime(r.getMarkedAt().toLocalTime().toString().substring(0, 5));
            }
            Map<String, Object> profile = studentsByUserId.get(r.getStudentUserId());
            if (profile != null) {
                res.setStudentName(String.valueOf(profile.getOrDefault("fullName", profile.getOrDefault("name", ""))));
                res.setStudentRollNumber(String.valueOf(profile.getOrDefault("studentId", profile.getOrDefault("rollNumber", ""))));
                res.setDepartment(String.valueOf(profile.getOrDefault("department", "")));
                res.setSemester(String.valueOf(profile.getOrDefault("semester", profile.getOrDefault("year", ""))));
                res.setSection(String.valueOf(profile.getOrDefault("section", "")));
            } else {
                res.setStudentName("Student #" + r.getStudentUserId());
                res.setStudentRollNumber(String.valueOf(r.getStudentUserId()));
            }
            return res;
        }).collect(Collectors.toList());

    }

    private int statusPriority(String status) {

        if ("PRESENT".equalsIgnoreCase(status)) return 5;

        if ("SUSPICIOUS".equalsIgnoreCase(status)) return 4;

        if ("REJECTED".equalsIgnoreCase(status) || "FAILED".equalsIgnoreCase(status)) return 3;

        if ("PENDING".equalsIgnoreCase(status) || "PENDING_REVIEW".equalsIgnoreCase(status)) return 2;

        if ("ABSENT".equalsIgnoreCase(status)) return 1;

        return 0;

    }

    private AttendanceRecordEntity pickPreferredRecord(AttendanceRecordEntity a, AttendanceRecordEntity b) {

        int pA = statusPriority(a.getAttendanceStatus());

        int pB = statusPriority(b.getAttendanceStatus());

        if (pA != pB) return pA > pB ? a : b;

        if (a.getMarkedAt() != null && b.getMarkedAt() != null && !a.getMarkedAt().equals(b.getMarkedAt())) {

            return a.getMarkedAt().isAfter(b.getMarkedAt()) ? a : b;

        }

        return (a.getId() != null && b.getId() != null && a.getId() >= b.getId()) ? a : b;

    }

    private List<AttendanceRecordEntity> findMergedRecordsForSession(AttendanceSessionEntity session) {

        List<AttendanceRecordEntity> combined = new ArrayList<>(recordRepository.findBySessionId(session.getSessionId()));

        if (session.getId() != null) {

            String numericKey = String.valueOf(session.getId());

            if (!numericKey.equals(session.getSessionId())) {

                combined.addAll(recordRepository.findBySessionId(numericKey));

            }

        }

        Map<Long, AttendanceRecordEntity> byStudent = new LinkedHashMap<>();

        for (AttendanceRecordEntity r : combined) {

            if (r.getStudentUserId() == null) continue;

            byStudent.merge(r.getStudentUserId(), r, this::pickPreferredRecord);

        }

        return new ArrayList<>(byStudent.values());

    }

    private int countPresentStudents(AttendanceSessionEntity session) {

        return (int) findMergedRecordsForSession(session).stream()

                .filter(r -> "PRESENT".equalsIgnoreCase(r.getAttendanceStatus()))

                .map(AttendanceRecordEntity::getStudentUserId)

                .filter(Objects::nonNull)

                .distinct()

                .count();

    }

    private Optional<Integer> computeEligibleCount(AttendanceSessionEntity session, Map<String, Object> subjectDetails, Optional<List<Map<String, Object>>> allStudentsOpt) {

        if (allStudentsOpt == null || allStudentsOpt.isEmpty() || subjectDetails == null || subjectDetails.isEmpty()) {

            return Optional.empty();

        }

        String dept = subjectDetails.get("department") != null ? String.valueOf(subjectDetails.get("department")).trim() : "";

        String sem = subjectDetails.get("semester") != null ? String.valueOf(subjectDetails.get("semester")).trim() : "";

        String sec = subjectDetails.get("section") != null ? String.valueOf(subjectDetails.get("section")).trim() : "";

        if (dept.isBlank() || sem.isBlank() || sec.isBlank()) {

            return Optional.empty();

        }

        List<Map<String, Object>> allStudents = allStudentsOpt.get();

        int eligibleCount = 0;

        for (Map<String, Object> st : allStudents) {

            if (st == null) continue;

            Object statusObj = st.get("status");

            if (statusObj != null && !"ACTIVE".equalsIgnoreCase(String.valueOf(statusObj).trim())) {

                continue;

            }

            String stDept = String.valueOf(st.getOrDefault("department", ""));

            String stSem = String.valueOf(st.getOrDefault("semester", st.getOrDefault("year", "")));

            String stSec = String.valueOf(st.getOrDefault("section", ""));

            if (isDepartmentCompatible(dept, stDept) && isSemesterCompatible(sem, stSem) && isSectionCompatible(sec, stSec)) {

                eligibleCount++;

            }

        }

        return Optional.of(eligibleCount);

    }



    private AttendanceRecordResponse mapToRecordResponse(AttendanceRecordEntity r) {

        return mapToRecordResponseWithStudent(r, null);

    }



    private AttendanceRecordResponse mapToRecordResponseWithStudent(AttendanceRecordEntity r, String bearerToken) {

        AttendanceRecordResponse res = new AttendanceRecordResponse(

                r.getId(),

                r.getSessionId(),

                r.getStudentUserId(),

                r.getVerificationAttemptId(),

                r.getAttendanceStatus(),

                r.getDecision(),

                r.getMarkedAt()

        );



        if (r.getMarkedAt() != null) {

            res.setDate(r.getMarkedAt().toLocalDate().toString());

            res.setTime(r.getMarkedAt().toLocalTime().toString().substring(0, 5));

        }



        try {

            Map<String, Object> profile = studentServiceClient.getStudentById(r.getStudentUserId(), bearerToken);

            if (profile != null) {

                res.setStudentName(String.valueOf(profile.getOrDefault("fullName", profile.getOrDefault("name", ""))));

                res.setStudentRollNumber(String.valueOf(profile.getOrDefault("studentId", profile.getOrDefault("rollNumber", ""))));

                res.setDepartment(String.valueOf(profile.getOrDefault("department", "")));

                res.setSemester(String.valueOf(profile.getOrDefault("semester", profile.getOrDefault("year", ""))));

                res.setSection(String.valueOf(profile.getOrDefault("section", "")));

            }

        } catch (Exception ignored) {}



        return res;

    }



    @Transactional(readOnly = true)
    public List<FacultyReportResponse> getFacultyAttendanceReports(Long facultyUserId, String bearerToken) {
        List<AttendanceSessionEntity> sessions = sessionRepository.findByFacultyUserId(facultyUserId);
        if (sessions == null || sessions.isEmpty()) {
            return new ArrayList<>();
        }

        // 1. Fetch all students ONCE and index by userId/id for fast in-memory enrichment
        List<Map<String, Object>> allStudents = null;
        try {
            allStudents = studentServiceClient.getAllStudents(bearerToken);
        } catch (Exception ignored) {}

        Map<Long, Map<String, Object>> studentsByUserId = new HashMap<>();
        if (allStudents != null) {
            for (Map<String, Object> st : allStudents) {
                Object uidObj = st.get("userId");
                Object idObj = st.get("id");
                if (uidObj != null) {
                    try {
                        studentsByUserId.put(Long.parseLong(String.valueOf(uidObj)), st);
                    } catch (NumberFormatException ignored) {}
                }
                if (idObj != null) {
                    try {
                        studentsByUserId.putIfAbsent(Long.parseLong(String.valueOf(idObj)), st);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }

        // 2. Batch fetch ALL attendance records for all faculty-owned sessions in ONE SQL query
        Set<String> allSessionKeys = new HashSet<>();
        Map<String, String> keyToCanonical = new HashMap<>();
        for (AttendanceSessionEntity s : sessions) {
            if (s.getSessionId() != null) {
                allSessionKeys.add(s.getSessionId());
                keyToCanonical.put(s.getSessionId(), s.getSessionId());
            }
            if (s.getId() != null) {
                String numKey = String.valueOf(s.getId());
                allSessionKeys.add(numKey);
                keyToCanonical.putIfAbsent(numKey, s.getSessionId());
            }
        }

        List<AttendanceRecordEntity> allRecords = allSessionKeys.isEmpty()
                ? new ArrayList<>()
                : recordRepository.findBySessionIdIn(allSessionKeys);

        // Merge duplicate canonical/numeric rows per (session, student) using existing priority rule
        Map<String, Map<Long, AttendanceRecordEntity>> recordsBySession = new HashMap<>();
        for (AttendanceRecordEntity r : allRecords) {
            if (r.getStudentUserId() == null) continue;
            String canonical = keyToCanonical.getOrDefault(r.getSessionId(), r.getSessionId());
            recordsBySession
                    .computeIfAbsent(canonical, k -> new LinkedHashMap<>())
                    .merge(r.getStudentUserId(), r, this::pickPreferredRecord);
        }

        // 3. Cache subject details per distinct subjectId (eliminates N redundant HTTP calls)
        Map<String, Map<String, Object>> subjectCache = new HashMap<>();
        List<FacultyReportResponse> reports = new ArrayList<>(sessions.size());

        // Sort newest sessions first by date, startTime, and numeric id
        List<AttendanceSessionEntity> sortedSessions = new ArrayList<>(sessions);
        sortedSessions.sort((a, b) -> {
            String da = a.getSessionDate() != null ? a.getSessionDate() : "";
            String db = b.getSessionDate() != null ? b.getSessionDate() : "";
            int cDate = db.compareTo(da);
            if (cDate != 0) return cDate;
            String ta = a.getStartTime() != null ? a.getStartTime() : "";
            String tb = b.getStartTime() != null ? b.getStartTime() : "";
            int cTime = tb.compareTo(ta);
            if (cTime != 0) return cTime;
            long ia = a.getId() != null ? a.getId() : 0L;
            long ib = b.getId() != null ? b.getId() : 0L;
            return Long.compare(ib, ia);
        });

        for (AttendanceSessionEntity s : sortedSessions) {
            String subKey = s.getSubjectId() != null ? s.getSubjectId() : "";
            Map<String, Object> subjectDetails = subjectCache.computeIfAbsent(subKey, k -> {
                if (k.isBlank()) return null;
                try {
                    return facultyServiceClient.getSubjectDetails(k, bearerToken);
                } catch (Exception ignored) {
                    return null;
                }
            });

            String dept = subjectDetails != null && subjectDetails.get("department") != null ? String.valueOf(subjectDetails.get("department")) : "";
            String sem = subjectDetails != null && subjectDetails.get("semester") != null ? String.valueOf(subjectDetails.get("semester")) : "";
            String sec = subjectDetails != null && subjectDetails.get("section") != null ? String.valueOf(subjectDetails.get("section")) : "";

            Collection<AttendanceRecordEntity> merged = recordsBySession
                    .getOrDefault(s.getSessionId(), Collections.emptyMap())
                    .values();

            List<AttendanceRecordResponse> participants = new ArrayList<>(merged.size());
            for (AttendanceRecordEntity r : merged) {
                AttendanceRecordResponse res = new AttendanceRecordResponse(
                        r.getId(),
                        s.getSessionId(),
                        r.getStudentUserId(),
                        r.getVerificationAttemptId(),
                        r.getAttendanceStatus(),
                        r.getDecision(),
                        r.getMarkedAt()
                );
                if (r.getMarkedAt() != null) {
                    res.setDate(r.getMarkedAt().toLocalDate().toString());
                    res.setTime(r.getMarkedAt().toLocalTime().toString().substring(0, 5));
                }
                Map<String, Object> profile = studentsByUserId.get(r.getStudentUserId());
                if (profile != null) {
                    res.setStudentName(String.valueOf(profile.getOrDefault("fullName", profile.getOrDefault("name", ""))));
                    res.setStudentRollNumber(String.valueOf(profile.getOrDefault("studentId", profile.getOrDefault("rollNumber", ""))));
                    res.setDepartment(String.valueOf(profile.getOrDefault("department", "")));
                    res.setSemester(String.valueOf(profile.getOrDefault("semester", profile.getOrDefault("year", ""))));
                    res.setSection(String.valueOf(profile.getOrDefault("section", "")));
                } else {
                    res.setStudentName("Student #" + r.getStudentUserId());
                    res.setStudentRollNumber(String.valueOf(r.getStudentUserId()));
                    res.setDepartment(dept);
                    res.setSemester(sem);
                    res.setSection(sec);
                }
                participants.add(res);
            }

            int attended = (int) participants.stream()
                    .filter(p -> "PRESENT".equalsIgnoreCase(p.getAttendanceStatus()))
                    .map(AttendanceRecordResponse::getStudentUserId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .count();

            int eligibleCount = 0;
            if (allStudents != null && !allStudents.isEmpty() && !dept.isBlank()) {
                for (Map<String, Object> st : allStudents) {
                    String stDept = String.valueOf(st.getOrDefault("department", ""));
                    String stSem = String.valueOf(st.getOrDefault("semester", st.getOrDefault("year", "")));
                    String stSec = String.valueOf(st.getOrDefault("section", ""));
                    if (isDepartmentCompatible(dept, stDept) && isSemesterCompatible(sem, stSem) && isSectionCompatible(sec, stSec)) {
                        eligibleCount++;
                    }
                }
            }
            if (eligibleCount == 0) {
                eligibleCount = Math.max(attended, participants.size());
            } else if (eligibleCount < attended) {
                eligibleCount = attended;
            }

            double percentage = eligibleCount > 0
                    ? Math.round((attended * 100.0 / eligibleCount) * 10.0) / 10.0
                    : 0.0;

            String realSubjectCode = (s.getSubjectCode() != null && !s.getSubjectCode().isBlank())
                    ? s.getSubjectCode()
                    : (subjectDetails != null && subjectDetails.get("subjectCode") != null
                            ? String.valueOf(subjectDetails.get("subjectCode"))
                            : (s.getSubjectId() != null ? s.getSubjectId() : ""));

            int durationMins = computeSessionDurationMinutes(s.getStartTime(), s.getEndTime());
            reports.add(new FacultyReportResponse(
                    s.getSessionId(),
                    s.getSubjectId(),
                    realSubjectCode,
                    s.getSubjectName() != null ? s.getSubjectName() : realSubjectCode,
                    s.getSessionDate(),
                    s.getStartTime(),
                    s.getEndTime(),
                    durationMins,
                    dept,
                    sem,
                    sec,
                    s.getStatus(),
                    attended,
                    eligibleCount,
                    percentage,
                    participants
            ));
        }

        return reports;
    }

    private int computeSessionDurationMinutes(String startTime, String endTime) {
        if (startTime == null || endTime == null || startTime.isBlank() || endTime.isBlank()) {
            return 0;
        }
        try {
            java.time.LocalTime st = java.time.LocalTime.parse(startTime.length() >= 5 ? startTime.substring(0, 5) : startTime);
            java.time.LocalTime et = java.time.LocalTime.parse(endTime.length() >= 5 ? endTime.substring(0, 5) : endTime);
            long mins = java.time.Duration.between(st, et).toMinutes();
            if (mins < 0) mins += 24 * 60;
            return (int) mins;
        } catch (Exception ignored) {
            return 0;
        }
    }



    @Transactional

    public AttendanceSessionResponse startSession(Long id, Long facultyUserId) {

        return startSession(String.valueOf(id), facultyUserId);

    }



    @Transactional

    public AttendanceSessionResponse startSession(String idOrSessionId, Long facultyUserId) {

        AttendanceSessionEntity session = findSessionByIdOrSessionId(idOrSessionId);



        if (!session.getFacultyUserId().equals(facultyUserId)) {

            throw new AttendanceException("Access denied: You do not own this attendance session.", HttpStatus.FORBIDDEN);

        }



        if (session.getPlaintextQrToken() == null || session.getPlaintextQrToken().isBlank()) {

            String newPlaintext = "QR_" + UUID.randomUUID().toString();

            session.setPlaintextQrToken(newPlaintext);

            session.setQrTokenHash(hashQrToken(newPlaintext));

        }



        session.setStatus("LIVE");

        LocalDateTime nowIst = LocalDateTime.now(ZoneId.of("Asia/Kolkata"));

        session.setQrIssuedAt(nowIst);

        session.setQrExpiresAt(nowIst.plusMinutes(60));

        AttendanceSessionEntity saved = sessionRepository.save(session);



        return mapToResponse(saved, saved.getPlaintextQrToken(), null, true);

    }



    public AttendanceSessionResponse closeSession(Long id, Long facultyUserId) {

        return closeSession(String.valueOf(id), facultyUserId);

    }



    /**
     * Atomically closes a session in a short write transaction and runs ABSENT marking
     * strictly AFTER the transaction commits and releases its JDBC connection.
     * Prevents Hikari pool deadlocks when concurrent closes arrive and avoids redundant
     * roster lookups for already-closed sessions.
     */
    public AttendanceSessionResponse closeSession(String idOrSessionId, Long facultyUserId) {

        AttendanceSessionEntity session = inReadTx(() -> findSessionByIdOrSessionId(idOrSessionId));

        if (!session.getFacultyUserId().equals(facultyUserId)) {

            throw new AttendanceException("Access denied: You do not own this attendance session.", HttpStatus.FORBIDDEN);

        }

        LocalDateTime nowLocal = LocalDateTime.now();

        Integer updated = inWriteTx(() -> sessionRepository.closeSessionIfActive(session.getId(), nowLocal));

        boolean wonClose = (updated != null && updated > 0);

        AttendanceSessionEntity latest = inReadTx(() -> findSessionByIdOrSessionId(idOrSessionId));

        if (wonClose && absentMarkingService != null) {

            // Runs outside any DB transaction so remote HTTP roster lookups hold zero Hikari connections.
            try {

                absentMarkingService.markAbsentForSession(latest);

            } catch (Exception ignored) {}

        }

        return mapToResponse(latest, null, null, true);

    }



    public boolean isStudentEligibleForSubject(Long studentUserId, Map<String, Object> subjectDetails, String bearerToken) {

        return isStudentEligibleForSubject(studentUserId, subjectDetails, bearerToken, null);

    }

    private boolean isStudentEligibleForSubject(Long studentUserId, Map<String, Object> subjectDetails, String bearerToken, Map<String, Object> cachedStudentProfile) {

        if (studentUserId == null || bearerToken == null || bearerToken.isBlank()) {

            return false;

        }

        if (subjectDetails == null || subjectDetails.isEmpty()) {

            return false;

        }



        Map<String, Object> studentProfile = (cachedStudentProfile != null && !cachedStudentProfile.isEmpty())

                ? cachedStudentProfile

                : studentServiceClient.getStudentProfile(bearerToken);

        if (studentProfile == null || studentProfile.isEmpty()) {

            return false;

        }



        // 1. Department match

        String subjectDept = subjectDetails.get("department") != null ? String.valueOf(subjectDetails.get("department")).trim() : "";

        String studentDept = studentProfile.get("department") != null ? String.valueOf(studentProfile.get("department")).trim() : "";

        if (!isDepartmentCompatible(subjectDept, studentDept)) {

            return false;

        }



        // 2. Semester match

        String subjectSem = subjectDetails.get("semester") != null ? String.valueOf(subjectDetails.get("semester")).trim() : "";

        String studentSem = (studentProfile.get("semester") != null && !String.valueOf(studentProfile.get("semester")).isBlank())

                ? String.valueOf(studentProfile.get("semester")).trim()

                : (studentProfile.get("year") != null ? String.valueOf(studentProfile.get("year")).trim()

                : (studentProfile.get("academicYear") != null ? String.valueOf(studentProfile.get("academicYear")).trim() : ""));

        if (!isSemesterCompatible(subjectSem, studentSem)) {

            return false;

        }



        // 3. Section match

        String subjectSec = subjectDetails.get("section") != null ? String.valueOf(subjectDetails.get("section")).trim() : "";

        String studentSec = studentProfile.get("section") != null ? String.valueOf(studentProfile.get("section")).trim() : "";

        if (!isSectionCompatible(subjectSec, studentSec)) {

            return false;

        }



        return true;

    }



    private boolean isSemesterCompatible(String subjectSem, String studentSem) {

        if (subjectSem == null || studentSem == null || subjectSem.isBlank() || studentSem.isBlank()) {

            return false;

        }

        return subjectSem.trim().equalsIgnoreCase(studentSem.trim());

    }



    private boolean isSectionCompatible(String subjectSec, String studentSec) {

        if (subjectSec == null || studentSec == null || subjectSec.isBlank() || studentSec.isBlank()) {

            return false;

        }

        return subjectSec.trim().equalsIgnoreCase(studentSec.trim());

    }



    private boolean isDepartmentCompatible(String subjectDept, String studentDept) {

        if (subjectDept == null || studentDept == null || subjectDept.isBlank() || studentDept.isBlank()) {

            return false;

        }

        String s = subjectDept.trim().toUpperCase();

        String st = studentDept.trim().toUpperCase();



        if (s.equals(st)) {

            return true;

        }



        String normS = normalizeDeptCode(s);

        String normSt = normalizeDeptCode(st);



        return normS.equals(normSt);

    }



    private String normalizeDeptCode(String dept) {

        if (dept.contains("EEE") || dept.contains("ELECTRICAL")) return "EEE";

        if (dept.contains("CSE") || dept.contains("COMPUTER")) return "CSE";

        if (dept.contains("ECE") || dept.contains("ELECTRONICS") || dept.contains("COMMUNICATION")) return "ECE";

        if (dept.contains("MECH") || dept.contains("MECHANICAL")) return "MECH";

        if (dept.contains("CIVIL")) return "CIVIL";

        return dept;

    }



    @Transactional

    public List<AttendanceSessionResponse> getStudentLiveSessions(Long studentUserId, String bearerToken) {

        ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));

        List<AttendanceSessionEntity> candidates = sessionRepository.findByStatusIn(Arrays.asList("LIVE", "ACTIVE", "CREATED"));

        List<AttendanceSessionEntity> validSessions = new ArrayList<>();



        for (AttendanceSessionEntity s : candidates) {

            if (s.isExpired(nowIst)) {

                s.setStatus("CLOSED");

                sessionRepository.save(s);

            } else if (!s.isScheduled(nowIst)) {

                if ("CREATED".equals(s.getStatus())) {

                    s.setStatus("LIVE");

                    sessionRepository.save(s);

                }

                validSessions.add(s);

            }

        }



        Map<String, Object> cachedProfile = null;

        try {

            cachedProfile = studentServiceClient.getStudentProfile(bearerToken);

        } catch (Exception ignored) {}

        Map<String, Map<String, Object>> subjectDetailsCache = new HashMap<>();

        List<AttendanceSessionResponse> eligibleSessions = new ArrayList<>();

        for (AttendanceSessionEntity s : validSessions) {

            try {

                Map<String, Object> subjectDetails = fetchSubjectDetailsCached(s.getSubjectId(), bearerToken, subjectDetailsCache);

                if (isStudentEligibleForSubject(studentUserId, subjectDetails, bearerToken, cachedProfile)) {

                    String liveCode = extractSubjectField(subjectDetails, "subjectCode", s.getSubjectCode());
                    eligibleSessions.add(mapToResponse(s, null, liveCode, false));

                }

            } catch (Exception ex) {

                // If subject detail resolution fails, fallback safely

            }

        }



        return eligibleSessions;

    }



    public QrValidationResponse verifyQr(VerifyQrRequest request, Long studentUserId, String bearerToken) {

        if (request.getQrToken() == null || request.getQrToken().isBlank()) {

            throw new AttendanceException("QR token is required for verification.", HttpStatus.BAD_REQUEST);

        }



        String inputHash = hashQrToken(request.getQrToken().trim());



        AttendanceSessionEntity session = inReadTx(() -> sessionRepository.findTopByQrTokenHashOrderByIdDesc(inputHash)

                .orElseThrow(() -> new AttendanceException("Invalid or unrecognized QR token.", HttpStatus.BAD_REQUEST)));



        if (request.getSessionId() != null && !request.getSessionId().isBlank()) {

            if (!session.getSessionId().equalsIgnoreCase(request.getSessionId().trim())) {

                throw new AttendanceException("QR token does not belong to the specified session.", HttpStatus.BAD_REQUEST);

            }

        }



        // Remote HTTP eligibility check runs OUTSIDE any DB transaction (holds zero Hikari connections).
        verifyStudentSubjectEligibility(session.getSubjectId(), studentUserId, bearerToken);



        return processAttendanceEntry(session.getId(), studentUserId, bearerToken);

    }



    public QrValidationResponse verifyCode(VerifyCodeRequest request, Long studentUserId, String bearerToken) {

        if (request.getAttendanceCode() == null || request.getAttendanceCode().isBlank()) {

            throw new AttendanceException("Attendance code is required.", HttpStatus.BAD_REQUEST);

        }



        String inputCode = request.getAttendanceCode().trim();



        AttendanceSessionEntity session = inReadTx(() -> sessionRepository.findTopByAttendanceCodeAndStatusInOrderByIdDesc(

                        inputCode, Arrays.asList("LIVE", "ACTIVE"))

                .orElseThrow(() -> new AttendanceException("Invalid, closed, or expired attendance code.", HttpStatus.BAD_REQUEST)));



        if (request.getSessionId() != null && !request.getSessionId().isBlank()) {

            if (!session.getSessionId().equalsIgnoreCase(request.getSessionId().trim())) {

                throw new AttendanceException("Attendance code does not belong to the specified session.", HttpStatus.BAD_REQUEST);

            }

        }



        // Remote HTTP eligibility check runs OUTSIDE any DB transaction (holds zero Hikari connections).
        verifyStudentSubjectEligibility(session.getSubjectId(), studentUserId, bearerToken);



        return processAttendanceEntry(session.getId(), studentUserId, bearerToken);

    }



    private void verifyStudentSubjectEligibility(String subjectId, Long studentUserId, String bearerToken) {

        Map<String, Object> subjectDetails = facultyServiceClient.getSubjectDetails(subjectId, bearerToken);

        if (!isStudentEligibleForSubject(studentUserId, subjectDetails, bearerToken)) {

            throw new AttendanceException("Access Denied: You are not enrolled or eligible to attend sessions for this subject/department.", HttpStatus.FORBIDDEN);

        }

    }



    private QrValidationResponse processAttendanceEntry(Long sessionDbId, Long studentUserId, String bearerToken) {

        AttendanceVerificationAttemptEntity attempt;
        String canonicalSessionId;

        try {
            // Short write transaction: re-read session state (guards against concurrent closure race)
            // and persist attempt + PENDING record atomically without holding a connection during HTTP calls.
            AttendanceVerificationAttemptEntity savedAttempt = inWriteTx(() -> {
                AttendanceSessionEntity current = sessionRepository.findById(sessionDbId)
                        .orElseThrow(() -> new AttendanceException("Attendance session not found.", HttpStatus.NOT_FOUND));

                ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));

                if (current.isExpired(nowIst) || "CLOSED".equalsIgnoreCase(current.getStatus()) || "EXPIRED".equalsIgnoreCase(current.getStatus())) {
                    if (!"CLOSED".equals(current.getStatus())) {
                        current.setStatus("CLOSED");
                        sessionRepository.save(current);
                    }
                    throw new AttendanceException("Attendance session has expired.", HttpStatus.BAD_REQUEST);
                }

                if (!"LIVE".equals(current.getStatus()) && !"ACTIVE".equals(current.getStatus())) {
                    throw new AttendanceException("Attendance session is not active (Status: " + current.getStatus() + ").", HttpStatus.BAD_REQUEST);
                }

                if (current.getQrExpiresAt() != null && nowIst.toLocalDateTime().isAfter(current.getQrExpiresAt())) {
                    current.setStatus("EXPIRED");
                    sessionRepository.save(current);
                    throw new AttendanceException("Attendance session / code has expired.", HttpStatus.BAD_REQUEST);
                }

                if (recordRepository.existsBySessionIdAndStudentUserId(current.getSessionId(), studentUserId)) {
                    throw new AttendanceException("Duplicate attendance attempt: You have already submitted attendance for this session.", HttpStatus.CONFLICT);
                }

                String attemptId = "ATTEMPT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
                AttendanceVerificationAttemptEntity newAttempt = new AttendanceVerificationAttemptEntity(
                        attemptId,
                        current.getSessionId(),
                        studentUserId
                );
                verificationAttemptRepository.saveAndFlush(newAttempt);

                AttendanceRecordEntity record = new AttendanceRecordEntity(
                        current.getSessionId(),
                        studentUserId,
                        attemptId
                );
                recordRepository.saveAndFlush(record);
                return newAttempt;
            });
            attempt = savedAttempt;
            canonicalSessionId = savedAttempt.getSessionId();
        } catch (DataIntegrityViolationException dupEx) {
            throw new AttendanceException("Duplicate attendance attempt: You have already submitted attendance for this session.", HttpStatus.CONFLICT);
        }

        // Initial fraud evaluation runs OUTSIDE the write transaction so Hikari is not held during HTTP calls.
        Map<String, Object> evalRes = evaluateAndUpdateRecordInternal(attempt, bearerToken);
        return buildQrValidationResponse(attempt, canonicalSessionId, evalRes);

    }



    @Transactional
    public QrValidationResponse updateServerVerifiedSignal(String sessionId, String attemptId, Long studentUserId,
                                                             String signalType, String status, String bearerToken) {
        AttendanceSessionEntity session = findSessionByIdOrSessionId(sessionId);
        String canonicalSessionId = session.getSessionId();
        ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        if (session.isExpired(nowIst)) {
            throw new AttendanceException("Attendance session has closed or expired. Cannot submit attendance.", HttpStatus.BAD_REQUEST);
        }

        AttendanceVerificationAttemptEntity attempt = resolveAttemptForUpdate(canonicalSessionId, sessionId, attemptId, studentUserId);

        if ("FACE".equalsIgnoreCase(signalType)) {
            attempt.setFaceStatus(status);
        } else if ("DEVICE".equalsIgnoreCase(signalType)) {
            attempt.setDeviceStatus(status);
        } else if ("LOCATION".equalsIgnoreCase(signalType)) {
            String existingLoc = attempt.getLocationStatus();
            boolean isExistingConfirmedFailure = existingLoc != null && (
                    "LOCATION_OUTSIDE_RADIUS".equalsIgnoreCase(existingLoc)
                    || "LOCATION_OUT_OF_BOUNDS".equalsIgnoreCase(existingLoc)
                    || "OUT_OF_BOUNDS".equalsIgnoreCase(existingLoc)
                    || "LOCATION_SPOOFED".equalsIgnoreCase(existingLoc)
            );
            boolean isIncomingRetryable = status != null && (
                    "LOCATION_UNCERTAIN".equalsIgnoreCase(status)
                    || "LOCATION_STALE".equalsIgnoreCase(status)
                    || "SESSION_LOCATION_UNAVAILABLE".equalsIgnoreCase(status)
            );
            boolean isIncomingValid = "LOCATION_VALID".equalsIgnoreCase(status);
            // Never let a retryable signal overwrite a confirmed out-of-bounds/spoofed outcome
            if (isExistingConfirmedFailure && (isIncomingRetryable || isIncomingValid)) {
                return buildQrValidationResponse(attempt, attempt.getSessionId(), null);
            }
            attempt.setLocationStatus(status);
        } else {
            throw new AttendanceException("Unsupported verification signal type: " + signalType, HttpStatus.BAD_REQUEST);
        }

        attempt.setUpdatedAt(LocalDateTime.now(ZoneId.of("Asia/Kolkata")));
        AttendanceVerificationAttemptEntity saved = verificationAttemptRepository.save(attempt);

        Map<String, Object> evalRes = evaluateAndUpdateRecordInternal(saved, bearerToken);

        return buildQrValidationResponse(saved, saved.getSessionId(), evalRes);
    }

    @Transactional
    public QrValidationResponse evaluateAttemptFromServerSignals(String sessionId, String attemptId,
                                                                     Long studentUserId, String bearerToken) {
        AttendanceSessionEntity session = findSessionByIdOrSessionId(sessionId);
        String canonicalSessionId = session.getSessionId();
        ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        if (session.isExpired(nowIst)) {
            throw new AttendanceException("Attendance session has closed or expired. Cannot submit attendance.", HttpStatus.BAD_REQUEST);
        }

        AttendanceVerificationAttemptEntity attempt = resolveAttemptForUpdate(canonicalSessionId, sessionId, attemptId, studentUserId);
        attempt.setUpdatedAt(LocalDateTime.now(ZoneId.of("Asia/Kolkata")));
        AttendanceVerificationAttemptEntity saved = verificationAttemptRepository.save(attempt);

        Map<String, Object> evalRes = evaluateAndUpdateRecordInternal(saved, bearerToken);

        return buildQrValidationResponse(saved, saved.getSessionId(), evalRes);
    }

    private AttendanceVerificationAttemptEntity resolveAttemptForUpdate(String canonicalSessionId, String rawSessionId,
                                                                        String attemptId, Long studentUserId) {
        Optional<AttendanceVerificationAttemptEntity> byAttemptId = Optional.empty();
        if (attemptId != null && !attemptId.isBlank()) {
            byAttemptId = verificationAttemptRepository.findByAttemptId(attemptId.trim())
                    .filter(a -> studentUserId.equals(a.getStudentUserId())
                            && (canonicalSessionId.equals(a.getSessionId()) || rawSessionId.equals(a.getSessionId())));
        }

        AttendanceVerificationAttemptEntity attempt = byAttemptId
                .or(() -> verificationAttemptRepository.findTopBySessionIdAndStudentUserIdOrderByIdDesc(canonicalSessionId, studentUserId))
                .or(() -> verificationAttemptRepository.findTopBySessionIdAndStudentUserIdOrderByIdDesc(rawSessionId, studentUserId))
                .orElseGet(() -> {
                    String newAttemptId = "ATTEMPT_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12).toUpperCase();
                    AttendanceVerificationAttemptEntity newAttempt = new AttendanceVerificationAttemptEntity(newAttemptId, canonicalSessionId, studentUserId);
                    newAttempt.setQrStatus("NOT_AVAILABLE");
                    return verificationAttemptRepository.save(newAttempt);
                });

        if (!canonicalSessionId.equals(attempt.getSessionId())) {
            attempt.setSessionId(canonicalSessionId);
        }
        return attempt;
    }

    @Transactional
    public QrValidationResponse updateVerificationAttemptSignals(String sessionId, Long studentUserId,
                                                                   String faceStatus, String deviceStatus, String locationStatus,
                                                                   String bearerToken) {
        AttendanceSessionEntity session = findSessionByIdOrSessionId(sessionId);
        String canonicalSessionId = session.getSessionId();
        ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));
        if (session.isExpired(nowIst)) {
            throw new AttendanceException("Attendance session has closed or expired. Cannot submit attendance.", HttpStatus.BAD_REQUEST);
        }

        AttendanceVerificationAttemptEntity attempt = resolveAttemptForUpdate(canonicalSessionId, sessionId, null, studentUserId);

        if (faceStatus != null) attempt.setFaceStatus(faceStatus);
        if (deviceStatus != null) attempt.setDeviceStatus(deviceStatus);
        if (locationStatus != null) attempt.setLocationStatus(locationStatus);

        attempt.setUpdatedAt(LocalDateTime.now(ZoneId.of("Asia/Kolkata")));
        AttendanceVerificationAttemptEntity saved = verificationAttemptRepository.save(attempt);

        Map<String, Object> evalRes = evaluateAndUpdateRecordInternal(saved, bearerToken);

        return buildQrValidationResponse(saved, saved.getSessionId(), evalRes);
    }



    @Transactional

    public QrValidationResponse updateLocationStatus(String sessionId, Long studentUserId, String locationStatus, String bearerToken) {

        return updateVerificationAttemptSignals(sessionId, studentUserId, null, null, locationStatus, bearerToken);

    }



    private QrValidationResponse buildQrValidationResponse(AttendanceVerificationAttemptEntity attempt, String sessionId, Map<String, Object> evalRes) {

        QrValidationResponse res = new QrValidationResponse(

                attempt.getAttemptId(),

                sessionId,

                attempt.getQrStatus(),

                attempt.getFaceStatus(),

                attempt.getLocationStatus(),

                attempt.getDeviceStatus(),

                attempt.getOverallStatus()

        );

        if (evalRes != null) {

            Object scoreObj = evalRes.get("mlAnomalyScore");

            if (scoreObj instanceof Number) {

                double score = ((Number) scoreObj).doubleValue();

                if (Double.isFinite(score)) {

                    res.setMlAnomalyScore(score);

                }

            }

            Object labelObj = evalRes.get("mlAnomalyLabel");

            if (labelObj != null && !String.valueOf(labelObj).isBlank() && !"null".equalsIgnoreCase(String.valueOf(labelObj))) {

                res.setMlAnomalyLabel(String.valueOf(labelObj));

            }

        }

        return res;

    }



    public void evaluateAndUpdateRecord(AttendanceVerificationAttemptEntity attempt, String bearerToken) {

        evaluateAndUpdateRecordInternal(attempt, bearerToken);

    }



    private Map<String, Object> evaluateAndUpdateRecordInternal(AttendanceVerificationAttemptEntity attempt, String bearerToken) {

        Map<String, Object> req = Map.of(

                "attemptId", attempt.getAttemptId(),

                "sessionId", attempt.getSessionId(),

                "studentUserId", attempt.getStudentUserId(),

                "qrStatus", attempt.getQrStatus() != null ? attempt.getQrStatus() : "NOT_AVAILABLE",

                "faceStatus", attempt.getFaceStatus() != null ? attempt.getFaceStatus() : "NOT_AVAILABLE",

                "deviceStatus", attempt.getDeviceStatus() != null ? attempt.getDeviceStatus() : "NOT_AVAILABLE",

                "locationStatus", attempt.getLocationStatus() != null ? attempt.getLocationStatus() : "NOT_AVAILABLE"

        );



        Map<String, Object> evalRes = fraudServiceClient.evaluateFraud(req, bearerToken);

        String decision = String.valueOf(evalRes.getOrDefault("decision", "PENDING"));



        attempt.setOverallStatus(decision);

        verificationAttemptRepository.save(attempt);



        Optional<AttendanceRecordEntity> recordOpt = recordRepository.findTopBySessionIdAndStudentUserIdOrderByIdDesc(attempt.getSessionId(), attempt.getStudentUserId())

                .or(() -> recordRepository.findByVerificationAttemptId(attempt.getAttemptId()));



        if (recordOpt.isPresent()) {

            AttendanceRecordEntity record = recordOpt.get();

            record.setDecision(decision);

            if ("SAFE".equalsIgnoreCase(decision)) {

                record.setAttendanceStatus("PRESENT");

            } else if ("SUSPICIOUS".equalsIgnoreCase(decision)) {

                record.setAttendanceStatus("SUSPICIOUS");

            } else if ("REJECTED".equalsIgnoreCase(decision)) {

                record.setAttendanceStatus("REJECTED");

            } else {

                record.setAttendanceStatus("PENDING");

            }

            recordRepository.save(record);

        } else {

            try {

                AttendanceRecordEntity newRec = new AttendanceRecordEntity(attempt.getSessionId(), attempt.getStudentUserId(), attempt.getAttemptId());

                newRec.setDecision(decision);

                newRec.setAttendanceStatus("SAFE".equalsIgnoreCase(decision) ? "PRESENT" : ("REJECTED".equalsIgnoreCase(decision) ? "REJECTED" : ("SUSPICIOUS".equalsIgnoreCase(decision) ? "SUSPICIOUS" : "PENDING")));

                recordRepository.save(newRec);

            } catch (Exception ex) {

                recordRepository.findTopBySessionIdAndStudentUserIdOrderByIdDesc(attempt.getSessionId(), attempt.getStudentUserId()).ifPresent(rec -> {

                    rec.setDecision(decision);

                    rec.setAttendanceStatus("SAFE".equalsIgnoreCase(decision) ? "PRESENT" : ("REJECTED".equalsIgnoreCase(decision) ? "REJECTED" : ("SUSPICIOUS".equalsIgnoreCase(decision) ? "SUSPICIOUS" : "PENDING")));

                    recordRepository.save(rec);

                });

            }

        }



        if (mlFeatureClient != null && isAllSignalsComplete(attempt)) {

            final String completedAttemptId = attempt.getAttemptId();

            if (TransactionSynchronizationManager.isSynchronizationActive()) {

                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {

                    @Override

                    public void afterCommit() {

                        mlFeatureClient.triggerFeatureGeneration(completedAttemptId, bearerToken);

                    }

                });

            } else {

                mlFeatureClient.triggerFeatureGeneration(completedAttemptId, bearerToken);

            }

        }



        return evalRes;

    }



    private boolean isAllSignalsComplete(AttendanceVerificationAttemptEntity attempt) {

        return isSignalComplete(attempt.getQrStatus())

                && isSignalComplete(attempt.getFaceStatus())

                && isSignalComplete(attempt.getDeviceStatus())

                && isSignalComplete(attempt.getLocationStatus());

    }



    private boolean isSignalComplete(String signal) {

        return signal != null

                && !signal.isBlank()

                && !"NOT_AVAILABLE".equalsIgnoreCase(signal)

                && !"SERVICE_UNAVAILABLE".equalsIgnoreCase(signal);

    }



    @Transactional(readOnly = true)

    public List<AttendanceRecordResponse> getStudentHistory(Long studentUserId) {

        List<AttendanceRecordEntity> rawRecords = recordRepository.findByStudentUserId(studentUserId);

        // Batch-load all sessions referenced by sessionId strings in ONE query (eliminates N+1)
        Map<String, AttendanceSessionEntity> sessionCache = new HashMap<>();
        Set<String> sessionIdKeys = new LinkedHashSet<>();
        for (AttendanceRecordEntity r : rawRecords) {
            if (r.getSessionId() != null && !r.getSessionId().isBlank()) {
                sessionIdKeys.add(r.getSessionId());
            }
        }
        if (!sessionIdKeys.isEmpty()) {
            for (AttendanceSessionEntity s : sessionRepository.findBySessionIdIn(sessionIdKeys)) {
                if (s.getSessionId() != null) sessionCache.put(s.getSessionId(), s);
                if (s.getId() != null) sessionCache.put(String.valueOf(s.getId()), s);
            }
            for (String key : sessionIdKeys) {
                if (!sessionCache.containsKey(key)) {
                    try {
                        sessionRepository.findById(Long.parseLong(key)).ifPresent(s -> {
                            sessionCache.put(key, s);
                            if (s.getSessionId() != null) sessionCache.put(s.getSessionId(), s);
                        });
                    } catch (NumberFormatException ignored) {}
                }
            }
        }

        Map<String, AttendanceRecordEntity> deduped = new LinkedHashMap<>();

        for (AttendanceRecordEntity r : rawRecords) {
            String canonicalSid = r.getSessionId() != null ? r.getSessionId() : String.valueOf(r.getId());
            AttendanceSessionEntity cached = r.getSessionId() != null ? sessionCache.get(r.getSessionId()) : null;
            if (cached != null) {
                canonicalSid = cached.getSessionId();
            }
            deduped.merge(canonicalSid, r, this::pickPreferredRecord);
        }

        // Batch-load all referenced verification attempts in ONE query (eliminates N+1)
        Set<String> attemptIds = new LinkedHashSet<>();
        for (AttendanceRecordEntity r : deduped.values()) {
            if (r.getVerificationAttemptId() != null && !r.getVerificationAttemptId().isBlank()) {
                attemptIds.add(r.getVerificationAttemptId());
            }
        }
        Map<String, AttendanceVerificationAttemptEntity> attemptsById = new HashMap<>();
        if (!attemptIds.isEmpty()) {
            for (AttendanceVerificationAttemptEntity a : verificationAttemptRepository.findByAttemptIdIn(attemptIds)) {
                if (a.getAttemptId() != null) {
                    attemptsById.put(a.getAttemptId(), a);
                }
            }
        }

        // Batch-resolve faculty names in a single internal call (zero N+1)
        Set<Long> facultyUserIds = new LinkedHashSet<>();
        for (String canonicalSid : deduped.keySet()) {
            AttendanceSessionEntity s = sessionCache.get(canonicalSid);
            if (s != null && s.getFacultyUserId() != null) {
                facultyUserIds.add(s.getFacultyUserId());
            }
        }
        Map<Long, String> facultyNamesByUserId = facultyUserIds.isEmpty()
                ? Collections.emptyMap()
                : facultyServiceClient.getFacultyNamesByUserIdsInternal(facultyUserIds);

        return deduped.entrySet().stream()

                .map(entry -> {

                    String canonicalSid = entry.getKey();

                    AttendanceRecordEntity r = entry.getValue();

                    String subjectCode = canonicalSid;

                    String subjectName = "Class Session";

                    String facultyName = null;

                    String date = r.getMarkedAt() != null ? r.getMarkedAt().toLocalDate().toString() : "";

                    String time = r.getMarkedAt() != null ? r.getMarkedAt().toLocalTime().toString().substring(0, 5) : "";

                    String verStatus = "PENDING";

                    String fraudStatus = r.getDecision() != null ? r.getDecision() : "PENDING";



                    AttendanceSessionEntity s = sessionCache.get(canonicalSid);

                    if (s == null && r.getSessionId() != null) {

                        s = sessionCache.get(r.getSessionId());

                    }

                    if (s != null) {

                        subjectCode = (s.getSubjectCode() != null && !s.getSubjectCode().isBlank()) ? s.getSubjectCode() : resolveSubjectCode(s.getSubjectId(), null);

                        subjectName = s.getSubjectName() != null ? s.getSubjectName() : subjectCode;

                        if (s.getFacultyUserId() != null) {

                            facultyName = facultyNamesByUserId.get(s.getFacultyUserId());

                        }

                        if (s.getSessionDate() != null) date = s.getSessionDate();

                        if (s.getStartTime() != null) time = s.getStartTime();

                    }



                    if (r.getVerificationAttemptId() != null) {

                        AttendanceVerificationAttemptEntity att = attemptsById.get(r.getVerificationAttemptId());

                        if (att != null) {

                            verStatus = att.getOverallStatus() != null ? att.getOverallStatus() : "PENDING";

                            if ("SAFE".equalsIgnoreCase(verStatus) || "PRESENT".equalsIgnoreCase(r.getAttendanceStatus())) {

                                verStatus = "VERIFIED";

                            }

                        } else if ("PRESENT".equalsIgnoreCase(r.getAttendanceStatus())) {

                            verStatus = "VERIFIED";

                        }

                    } else if ("PRESENT".equalsIgnoreCase(r.getAttendanceStatus())) {

                        verStatus = "VERIFIED";

                    }



                    AttendanceRecordResponse resp = new AttendanceRecordResponse(

                            r.getId(),

                            canonicalSid,

                            r.getStudentUserId(),

                            r.getVerificationAttemptId(),

                            r.getAttendanceStatus(),

                            r.getDecision(),

                            subjectCode,

                            subjectName,

                            verStatus,

                            fraudStatus,

                            date,

                            time,

                            r.getMarkedAt()

                    );

                    resp.setFacultyName(facultyName);

                    return resp;

                })

                .collect(Collectors.toList());

    }



    private Double resolveDefaultGeofenceRadiusMeters() {
        try {
            Optional<Map<String, Object>> settingsOpt = facultyServiceClient.getSystemSettingsInternal();
            if (settingsOpt.isPresent()) {
                Object raw = settingsOpt.get().get("geoFencingRadiusMeters");
                if (raw != null) {
                    double parsed = Double.parseDouble(String.valueOf(raw).trim());
                    if (Double.isFinite(parsed) && parsed >= 10.0 && parsed <= 5000.0) {
                        return parsed;
                    }
                }
            }
        } catch (Exception ignored) {}
        return 100.0;
    }

    private String resolveSubjectCode(String subjectId, String bearerToken) {

        if (subjectId == null || subjectId.isBlank()) return "";

        try {

            Map<String, Object> details = facultyServiceClient.getSubjectDetails(subjectId, bearerToken);

            if (details != null && details.get("subjectCode") != null) {

                String code = String.valueOf(details.get("subjectCode")).trim();

                if (!code.isBlank()) return code;

            }

        } catch (Exception ignored) {}

        return subjectId;

    }



    @Transactional(readOnly = true)

    public AttendanceSessionResponse getSessionBySessionId(String idOrSessionId) {

        AttendanceSessionEntity session = findSessionByIdOrSessionId(idOrSessionId);

        return mapToResponse(session, null, null, false);

    }



    private String hashQrToken(String token) {

        try {

            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));

            StringBuilder hexString = new StringBuilder();

            for (byte b : hash) {

                String hex = Integer.toHexString(0xff & b);

                if (hex.length() == 1) hexString.append('0');

                hexString.append(hex);

            }

            return hexString.toString();

        } catch (NoSuchAlgorithmException e) {

            throw new RuntimeException("SHA-256 algorithm not available", e);

        }

    }



    private Map<String, Object> fetchSubjectDetailsCached(String subjectId, String bearerToken, Map<String, Map<String, Object>> cache) {
        if (subjectId == null || subjectId.isBlank() || bearerToken == null || bearerToken.isBlank()) {
            return null;
        }
        if (cache != null && cache.containsKey(subjectId)) {
            return cache.get(subjectId);
        }
        Map<String, Object> details = null;
        try {
            details = facultyServiceClient.getSubjectDetails(subjectId, bearerToken);
        } catch (Exception ignored) {}
        if (cache != null) {
            cache.put(subjectId, details);
        }
        return details;
    }

    private String extractSubjectField(Map<String, Object> details, String key, String fallback) {
        if (details != null && details.get(key) != null) {
            String value = String.valueOf(details.get(key)).trim();
            if (!value.isBlank()) {
                return value;
            }
        }
        return (fallback != null && !fallback.isBlank()) ? fallback : null;
    }

    private AttendanceSessionResponse mapToResponse(AttendanceSessionEntity entity, String plaintextQrToken, String subjectCode, boolean isFacultyOwner) {
        return mapToResponse(entity, plaintextQrToken, subjectCode, null, isFacultyOwner);
    }

    private AttendanceSessionResponse mapToResponse(AttendanceSessionEntity entity, String plaintextQrToken, String subjectCode, String subjectName, boolean isFacultyOwner) {

        String tokenToReturn = isFacultyOwner
                ? (plaintextQrToken != null ? plaintextQrToken : entity.getPlaintextQrToken())
                : null;

        String resolvedCode = (subjectCode != null && !subjectCode.isBlank())
                ? subjectCode
                : (entity.getSubjectCode() != null && !entity.getSubjectCode().isBlank()
                        ? entity.getSubjectCode()
                        : resolveSubjectCode(entity.getSubjectId(), null));

        String resolvedName = (subjectName != null && !subjectName.isBlank()) ? subjectName : entity.getSubjectName();

        AttendanceSessionResponse res = new AttendanceSessionResponse(

                entity.getId(),

                entity.getSessionId(),

                entity.getFacultyUserId(),

                entity.getSubjectId(),

                resolvedCode,

                resolvedName,

                entity.getSessionDate(),

                entity.getStartTime(),

                entity.getEndTime(),

                entity.getStatus(),

                tokenToReturn,

                isFacultyOwner ? entity.getAttendanceCode() : null,

                entity.getLatitude(),

                entity.getLongitude(),

                entity.getAllowedRadiusMeters(),

                entity.getQrExpiresAt(),

                entity.getCreatedAt()

        );

        res.setLocationAccuracyMeters(entity.getLocationAccuracyMeters());
        res.setLocationSource(entity.getLocationSource());



        if (entity.getQrExpiresAt() != null) {

            ZonedDateTime expZdt = entity.getQrExpiresAt().atZone(ZoneId.of("Asia/Kolkata"));

            res.setEndAt(expZdt.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME));

        } else if (entity.calculateEndDateTime() != null) {

            res.setEndAt(entity.calculateEndDateTime().format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME));

        }



        if (entity.getCreatedAt() != null) {

            ZonedDateTime createZdt = entity.getCreatedAt().atZone(ZoneId.of("Asia/Kolkata"));

            res.setStartAt(createZdt.format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME));

        } else if (entity.calculateStartDateTime() != null) {

            res.setStartAt(entity.calculateStartDateTime().format(java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME));

        }



        return res;

    }



    @Scheduled(fixedDelayString = "${session.expiration.check.interval.ms:5000}")

    public void autoExpireSessions() {

        try {

            if (absentMarkingService != null) {

                absentMarkingService.expireAndMarkAbsent();

                return;

            }

            ZonedDateTime nowIst = ZonedDateTime.now(ZoneId.of("Asia/Kolkata"));

            List<AttendanceSessionEntity> activeSessions = sessionRepository.findByStatusIn(Arrays.asList("LIVE", "ACTIVE", "CREATED"));

            for (AttendanceSessionEntity s : activeSessions) {

                if (s.isExpired(nowIst)) {

                    s.setStatus("CLOSED");

                    sessionRepository.save(s);

                }

            }

        } catch (Exception ignored) {}

    }

}
