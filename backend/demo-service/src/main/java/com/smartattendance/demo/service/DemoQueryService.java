package com.smartattendance.demo.service;

import com.smartattendance.demo.exception.DemoApiException;
import com.smartattendance.demo.repository.DemoReadRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalTime;
import java.util.*;

@Service
public class DemoQueryService {

    private final DemoReadRepository repo;

    public DemoQueryService(DemoReadRepository repo) {
        this.repo = repo;
    }

    // =========================================================================
    // STUDENT READ-ONLY
    // =========================================================================

    public Map<String, Object> getStudentProfile(long userId) {
        Map<String, Object> stu = repo.findStudentByUserId(userId)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student profile not found."));
        Map<Long, String> faceStatuses = repo.findLatestFaceStatuses();
        Map<String, String> deviceStatuses = repo.findLatestDeviceStatusesByEmail();
        return mapStudentDto(stu, faceStatuses, deviceStatuses, false);
    }

    public Map<String, Object> getStudentEnrollmentStatus(long userId) {
        Map<String, Object> stu = getStudentProfile(userId);
        String face = String.valueOf(stu.get("faceEnrollmentStatus"));
        String device = String.valueOf(stu.get("deviceEnrollmentStatus"));
        boolean faceDone = "COMPLETED".equalsIgnoreCase(face) || "REGISTERED".equalsIgnoreCase(face);
        boolean devDone = "COMPLETED".equalsIgnoreCase(device) || "REGISTERED".equalsIgnoreCase(device);
        boolean complete = "COMPLETED".equalsIgnoreCase(String.valueOf(stu.get("enrollmentStatus"))) || (faceDone && devDone);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("personalDetailsConfirmed", true);
        out.put("faceEnrollmentStatus", face);
        out.put("deviceEnrollmentStatus", device);
        out.put("enrollmentStatus", stu.get("enrollmentStatus"));
        out.put("enrollmentComplete", complete);
        return out;
    }

    public List<Map<String, Object>> getStudentLiveSessions(long studentUserId) {
        Set<String> assigned = new HashSet<>(repo.findAssignedSubjectIdsForStudent(studentUserId));
        if (assigned.isEmpty()) return List.of();
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> s : repo.findLiveSessions()) {
            String subId = DemoReadRepository.strVal(s.get("subject_id"), "");
            if (!assigned.contains(subId)) continue;
            // Never expose plaintext QR tokens, hashes, or classroom GPS coordinates
            out.add(mapSessionDto(s, 0, null));
        }
        return out;
    }

    public List<Map<String, Object>> getStudentAttendanceHistory(long studentUserId) {
        List<Map<String, Object>> rows = repo.findAttendanceHistoryByStudentUserId(studentUserId);
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> r : rows) {
            String markedAt = formatTs(r.get("marked_at"));
            String date = DemoReadRepository.strVal(r.get("session_date"), markedAt.length() >= 10 ? markedAt.substring(0, 10) : "");
            String time = markedAt.length() >= 16 ? markedAt.substring(11, 16) : DemoReadRepository.strVal(r.get("start_time"), "");
            String attStatus = DemoReadRepository.strVal(r.get("attendance_status"), "PENDING");
            String attemptId = r.get("verification_attempt_id") != null ? String.valueOf(r.get("verification_attempt_id")) : null;
            String verStatus = DemoReadRepository.strVal(r.get("verification_status"), "");
            if (verStatus.isEmpty() || "NOT_AVAILABLE".equalsIgnoreCase(verStatus)) {
                verStatus = ("ABSENT".equalsIgnoreCase(attStatus) && attemptId == null)
                        ? "NOT_ATTEMPTED"
                        : ("PRESENT".equalsIgnoreCase(attStatus) ? "VERIFIED" : "PENDING");
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", r.get("id"));
            item.put("sessionId", r.get("session_id"));
            item.put("studentUserId", r.get("student_user_id"));
            item.put("verificationAttemptId", attemptId);
            item.put("subjectId", r.get("subject_id"));
            item.put("subjectCode", DemoReadRepository.strVal(r.get("subject_code"), DemoReadRepository.strVal(r.get("subject_id"), "")));
            item.put("subjectName", DemoReadRepository.strVal(r.get("subject_name"), "Class Session"));
            item.put("facultyName", r.get("faculty_name"));
            item.put("date", date);
            item.put("time", time);
            item.put("markedAt", markedAt);
            item.put("attendanceStatus", attStatus);
            item.put("decision", DemoReadRepository.strVal(r.get("decision"), "PENDING"));
            item.put("verificationStatus", verStatus);
            item.put("fraudStatus", DemoReadRepository.strVal(r.get("decision"), "PENDING"));
            out.add(item);
        }
        return out;
    }

    // =========================================================================
    // FACULTY READ-ONLY
    // =========================================================================

    public Map<String, Object> getFacultyProfile(long userId) {
        Map<String, Object> f = repo.findFacultyByUserId(userId)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty profile not found."));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", f.get("id"));
        out.put("userId", f.get("user_id"));
        out.put("employeeId", f.get("employee_id"));
        out.put("fullName", f.get("full_name"));
        out.put("name", f.get("full_name"));
        out.put("email", f.get("email"));
        out.put("department", f.get("department"));
        out.put("designation", f.get("designation"));
        out.put("phone", "");
        out.put("status", f.get("status"));
        return out;
    }

    public List<Map<String, Object>> getFacultySubjects(long facultyUserId) {
        return repo.findSubjectsByFacultyUserId(facultyUserId).stream().map(this::mapSubjectDto).toList();
    }

    public Map<String, Object> getFacultySubjectById(long facultyUserId, long subjectId) {
        Map<String, Object> s = repo.findSubjectById(subjectId)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        long ownerId = s.get("faculty_user_id") instanceof Number n ? n.longValue() : -1L;
        if (ownerId != facultyUserId) {
            throw new DemoApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied for unassigned subject.");
        }
        return mapSubjectDto(s);
    }

    public List<Map<String, Object>> getFacultyStudents(long facultyUserId) {
        Map<Long, String> faceStatuses = repo.findLatestFaceStatuses();
        Map<String, String> deviceStatuses = repo.findLatestDeviceStatusesByEmail();
        return repo.findAssignedStudentsForFaculty(facultyUserId).stream()
                .map(s -> mapStudentDto(s, faceStatuses, deviceStatuses, false))
                .toList();
    }

    public Map<String, Object> getFacultyStudentById(long facultyUserId, long studentId) {
        List<Map<String, Object>> assigned = repo.findAssignedStudentsForFaculty(facultyUserId);
        Optional<Map<String, Object>> found = assigned.stream()
                .filter(s -> s.get("id") instanceof Number n && n.longValue() == studentId)
                .findFirst();
        Map<String, Object> stu = found.orElseThrow(() ->
                new DemoApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Student is not assigned to this faculty account."));
        return mapStudentDto(stu, repo.findLatestFaceStatuses(), repo.findLatestDeviceStatusesByEmail(), false);
    }

    public List<Map<String, Object>> getFacultySessions(long facultyUserId) {
        List<Map<String, Object>> sessions = repo.findSessionsByFacultyUserId(facultyUserId);
        List<Map<String, Object>> out = new ArrayList<>(sessions.size());
        for (Map<String, Object> s : sessions) {
            int attended = s.get("attended_count") instanceof Number n ? n.intValue() : 0;
            out.add(mapSessionDto(s, attended, null));
        }
        return out;
    }

    public Map<String, Object> getFacultySessionById(long facultyUserId, String idOrSessionId) {
        Map<String, Object> s = repo.findSessionByIdentifier(idOrSessionId)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Session not found."));
        long owner = s.get("faculty_user_id") instanceof Number n ? n.longValue() : -1L;
        if (owner != facultyUserId) {
            throw new DemoApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied for unassigned session.");
        }
        String sid = String.valueOf(s.get("session_id"));
        List<Map<String, Object>> recs = repo.findAttendanceRecordsBySessionIds(List.of(sid));
        int attended = (int) recs.stream()
                .filter(r -> "PRESENT".equalsIgnoreCase(DemoReadRepository.strVal(r.get("attendance_status"), "")))
                .count();
        return mapSessionDto(s, attended, recs.size());
    }

    public List<Map<String, Object>> getFacultySessionParticipants(long facultyUserId, String idOrSessionId) {
        Map<String, Object> s = repo.findSessionByIdentifier(idOrSessionId)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Session not found."));
        long owner = s.get("faculty_user_id") instanceof Number n ? n.longValue() : -1L;
        if (owner != facultyUserId) {
            throw new DemoApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Access denied for unassigned session.");
        }
        String sid = String.valueOf(s.get("session_id"));
        return repo.findAttendanceRecordsBySessionIds(List.of(sid)).stream().map(this::mapParticipantDto).toList();
    }

    public List<Map<String, Object>> getFacultyAttendanceReports(long facultyUserId) {
        List<Map<String, Object>> sessions = repo.findSessionsByFacultyUserId(facultyUserId);
        if (sessions.isEmpty()) return List.of();

        List<String> sessionIds = sessions.stream().map(s -> String.valueOf(s.get("session_id"))).toList();
        List<Map<String, Object>> allRecs = repo.findAttendanceRecordsBySessionIds(sessionIds);
        Map<String, List<Map<String, Object>>> bySession = new HashMap<>();
        for (Map<String, Object> r : allRecs) {
            bySession.computeIfAbsent(String.valueOf(r.get("session_id")), k -> new ArrayList<>()).add(r);
        }

        List<Map<String, Object>> reports = new ArrayList<>(sessions.size());
        for (Map<String, Object> s : sessions) {
            String sid = String.valueOf(s.get("session_id"));
            List<Map<String, Object>> recs = bySession.getOrDefault(sid, List.of());
            int attended = (int) recs.stream()
                    .filter(r -> "PRESENT".equalsIgnoreCase(DemoReadRepository.strVal(r.get("attendance_status"), "")))
                    .count();
            int total = recs.size();
            double pct = total > 0 ? Math.round((attended * 100.0 / total) * 10.0) / 10.0 : 0.0;
            String startTime = DemoReadRepository.strVal(s.get("start_time"), "");
            String endTime = DemoReadRepository.strVal(s.get("end_time"), "");

            Map<String, Object> rep = new LinkedHashMap<>();
            rep.put("sessionId", sid);
            rep.put("subjectId", s.get("subject_id"));
            rep.put("subjectCode", DemoReadRepository.strVal(s.get("subject_code"), DemoReadRepository.strVal(s.get("subject_id"), "")));
            rep.put("subjectName", DemoReadRepository.strVal(s.get("subject_name"), "Class Session"));
            rep.put("department", nullableTrim(s.get("department")));
            rep.put("semester", nullableTrim(s.get("semester")));
            rep.put("section", nullableTrim(s.get("section")));
            rep.put("date", DemoReadRepository.strVal(s.get("session_date"), ""));
            rep.put("startTime", startTime);
            rep.put("endTime", endTime);
            rep.put("durationMinutes", computeDurationMinutes(startTime, endTime));
            rep.put("status", DemoReadRepository.strVal(s.get("status"), "CLOSED"));
            rep.put("attendedCount", attended);
            rep.put("eligibleCount", total);
            rep.put("attendancePercentage", pct);
            rep.put("participants", recs.stream().map(this::mapParticipantDto).toList());
            reports.add(rep);
        }
        return reports;
    }

    public Map<String, Object> getFacultyAnalytics(long facultyUserId) {
        List<Map<String, Object>> sessions = repo.findSessionsByFacultyUserId(facultyUserId);
        List<String> sessionIds = sessions.stream().map(s -> String.valueOf(s.get("session_id"))).toList();
        List<Map<String, Object>> recs = repo.findAttendanceRecordsBySessionIds(sessionIds);
        long present = recs.stream()
                .filter(r -> "PRESENT".equalsIgnoreCase(DemoReadRepository.strVal(r.get("attendance_status"), "")))
                .count();
        long rejected = recs.stream()
                .filter(r -> {
                    String st = DemoReadRepository.strVal(r.get("attendance_status"), "").toUpperCase();
                    return "REJECTED".equals(st) || "FAILED".equals(st);
                })
                .count();
        long proxies = repo.findFraudAlerts(facultyUserId).size();
        double avgRate = recs.isEmpty() ? 0.0 : Math.round((present * 100.0 / recs.size()) * 10.0) / 10.0;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("averageAttendanceRate", avgRate);
        out.put("totalClassesConducted", (long) sessions.size());
        out.put("totalFlaggedProxies", proxies);
        out.put("verifiedAttendanceCount", present);
        out.put("suspiciousAttemptsCount", proxies);
        out.put("failedVerificationCount", rejected);
        return out;
    }

    // =========================================================================
    // ADMIN & FRAUD READ-ONLY
    // =========================================================================

    public Map<String, Object> getAdminMetrics() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("totalFaculty", repo.countTable("attendance_faculty_db", "faculty"));
        out.put("totalStudents", repo.countTable("attendance_student_db", "students"));
        out.put("totalSubjects", repo.countTable("attendance_faculty_db", "subjects"));
        out.put("fraudAlertsCount", repo.countActiveFraudAlerts());
        out.put("demoReadOnly", true);
        out.put("platformStatusNote", "Lightweight read-only cloud demo service; local 11-service backend is offline.");
        return out;
    }

    public List<Map<String, Object>> getAdminActivities(int size) {
        return repo.findAdminActivities(size).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.get("id"));
            m.put("actorEmail", r.get("actor_email"));
            m.put("actorRole", r.get("actor_role"));
            m.put("actionType", r.get("action_type"));
            m.put("entityType", r.get("entity_type"));
            m.put("entityId", r.get("entity_id"));
            m.put("description", r.get("description"));
            m.put("createdAt", formatTs(r.get("created_at")));
            return m;
        }).toList();
    }

    public List<Map<String, Object>> getAllFaculty() {
        return repo.findAllFacultyWithSubjectCounts().stream().map(f -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", f.get("id"));
            m.put("employeeId", f.get("employee_id"));
            m.put("fullName", f.get("full_name"));
            m.put("name", f.get("full_name"));
            m.put("email", f.get("email"));
            m.put("department", f.get("department"));
            m.put("designation", f.get("designation"));
            m.put("status", f.get("status"));
            m.put("phone", "");
            m.put("assignedSubjectsCount", f.get("assigned_subjects_count") instanceof Number n ? n.intValue() : 0);
            return m;
        }).toList();
    }

    public Map<String, Object> getFacultyByIdAdmin(long id) {
        Map<String, Object> f = repo.findFacultyById(id)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty record not found."));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.get("id"));
        m.put("employeeId", f.get("employee_id"));
        m.put("fullName", f.get("full_name"));
        m.put("name", f.get("full_name"));
        m.put("email", f.get("email"));
        m.put("department", f.get("department"));
        m.put("designation", f.get("designation"));
        m.put("status", f.get("status"));
        m.put("phone", "");
        m.put("assignedSubjectsCount", repo.findSubjectsByFacultyUserId(((Number) f.get("user_id")).longValue()).size());
        return m;
    }

    public List<Map<String, Object>> getAllStudentsAdmin() {
        Map<Long, String> faceStatuses = repo.findLatestFaceStatuses();
        Map<String, String> deviceStatuses = repo.findLatestDeviceStatusesByEmail();
        return repo.findAllStudents().stream()
                .map(s -> mapStudentDto(s, faceStatuses, deviceStatuses, false))
                .toList();
    }

    public Map<String, Object> getStudentByIdAdmin(long id) {
        Map<String, Object> stu = repo.findStudentById(id)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student record not found."));
        return mapStudentDto(stu, repo.findLatestFaceStatuses(), repo.findLatestDeviceStatusesByEmail(), false);
    }

    public List<Map<String, Object>> getAllSubjectsAdmin() {
        return repo.findAllSubjects().stream().map(this::mapSubjectDto).toList();
    }

    public Map<String, Object> getSubjectByIdAdmin(long id) {
        Map<String, Object> s = repo.findSubjectById(id)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        return mapSubjectDto(s);
    }

    public List<Map<String, Object>> getDepartments() {
        return repo.findAllDepartments().stream().map(d -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.get("id"));
            m.put("name", d.get("name"));
            m.put("code", d.get("code"));
            m.put("createdAt", formatTs(d.get("created_at")));
            return m;
        }).toList();
    }

    public Map<String, Object> getSystemSettings() {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map<String, Object> row : repo.findSystemSettings()) {
            String key = DemoReadRepository.strVal(row.get("setting_key"), "");
            String val = DemoReadRepository.strVal(row.get("setting_value"), "");
            if ("true".equalsIgnoreCase(val) || "false".equalsIgnoreCase(val)) {
                out.put(key, Boolean.parseBoolean(val));
            } else {
                out.put(key, val);
            }
        }
        return out;
    }

    public List<Map<String, Object>> getFraudAlerts(Long facultyUserIdOrNull) {
        return repo.findFraudAlerts(facultyUserIdOrNull).stream().map(this::mapFraudDto).toList();
    }

    public Map<String, Object> getFraudAlertById(String id, Long facultyUserIdOrNull) {
        Map<String, Object> row = repo.findFraudAlertById(id, facultyUserIdOrNull)
                .orElseThrow(() -> new DemoApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Fraud assessment not found."));
        Map<String, Object> dto = mapFraudDto(row);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("qrStatus", dto.get("qrStatus"));
        summary.put("faceStatus", dto.get("faceStatus"));
        summary.put("locationStatus", dto.get("locationStatus"));
        summary.put("deviceStatus", dto.get("deviceStatus"));
        dto.put("verificationSummary", summary);

        String assessmentId = String.valueOf(dto.get("assessmentId"));
        List<Map<String, Object>> rules = repo.findTriggeredRulesByAssessmentId(assessmentId).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ruleCode", r.get("rule_code"));
            m.put("ruleDescription", r.get("rule_description"));
            m.put("severity", r.get("severity"));
            return m;
        }).toList();
        dto.put("triggeredRules", rules);
        return dto;
    }

    // =========================================================================
    // MAPPERS (No raw passwords, templates, hashes, or GPS coordinates)
    // =========================================================================

    private Map<String, Object> mapStudentDto(
            Map<String, Object> s,
            Map<Long, String> faceStatuses,
            Map<String, String> deviceStatuses,
            boolean includePhone
    ) {
        long sid = s.get("id") instanceof Number n ? n.longValue() : -1L;
        String email = DemoReadRepository.strVal(s.get("email"), "").toLowerCase();
        String faceStatus = faceStatuses.getOrDefault(sid, "PENDING");
        String deviceStatus = deviceStatuses.getOrDefault(email, "PENDING");
        boolean faceDone = "COMPLETED".equalsIgnoreCase(faceStatus) || "REGISTERED".equalsIgnoreCase(faceStatus);
        boolean devDone = "COMPLETED".equalsIgnoreCase(deviceStatus) || "REGISTERED".equalsIgnoreCase(deviceStatus);
        String sem = DemoReadRepository.strVal(s.get("academic_year"), "1");

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.get("id"));
        m.put("userId", s.get("user_id"));
        m.put("studentId", s.get("student_id"));
        m.put("rollNumber", s.get("student_id"));
        m.put("fullName", s.get("full_name"));
        m.put("name", s.get("full_name"));
        m.put("email", s.get("email"));
        m.put("phone", includePhone ? s.get("phone") : "");
        m.put("department", s.get("department"));
        m.put("course", s.get("course"));
        m.put("year", sem);
        m.put("semester", sem);
        m.put("section", s.get("section"));
        m.put("status", s.get("status"));
        m.put("enrollmentStatus", s.get("enrollment_status"));
        m.put("faceEnrollmentStatus", faceStatus);
        m.put("deviceEnrollmentStatus", deviceStatus);
        m.put("faceRegistered", faceDone);
        m.put("deviceRegistered", devDone);
        return m;
    }

    private Map<String, Object> mapSubjectDto(Map<String, Object> s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.get("id"));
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
        m.put("facultyUserId", s.get("faculty_user_id"));
        if (s.containsKey("faculty_name")) {
            m.put("facultyName", s.get("faculty_name"));
        }
        m.put("status", s.get("status"));
        return m;
    }

    private Map<String, Object> mapSessionDto(Map<String, Object> s, int attendedCount, Integer totalStudents) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.get("id"));
        m.put("sessionId", s.get("session_id"));
        m.put("subjectId", s.get("subject_id"));
        m.put("subjectCode", DemoReadRepository.strVal(s.get("subject_code"), DemoReadRepository.strVal(s.get("subject_id"), "")));
        m.put("subjectName", DemoReadRepository.strVal(s.get("subject_name"), "Class Session"));
        if (s.containsKey("department")) {
            m.put("department", nullableTrim(s.get("department")));
        }
        if (s.containsKey("semester")) {
            m.put("semester", nullableTrim(s.get("semester")));
        }
        if (s.containsKey("section")) {
            m.put("section", nullableTrim(s.get("section")));
        }
        m.put("sessionDate", s.get("session_date"));
        m.put("startTime", s.get("start_time"));
        m.put("endTime", s.get("end_time"));
        m.put("status", s.get("status"));
        m.put("allowedRadiusMeters", s.get("allowed_radius_meters"));
        m.put("attendedCount", attendedCount);
        m.put("totalStudents", totalStudents);
        m.put("eligibleCountAvailable", totalStudents != null);
        m.put("createdAt", formatTs(s.get("created_at")));
        return m;
    }

    private Map<String, Object> mapParticipantDto(Map<String, Object> r) {
        String markedAt = formatTs(r.get("marked_at"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.get("id"));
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

    private Map<String, Object> mapFraudDto(Map<String, Object> r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", r.get("id"));
        m.put("assessmentId", r.get("assessment_id"));
        m.put("attemptId", r.get("attempt_id"));
        m.put("sessionId", r.get("session_id"));
        m.put("studentUserId", r.get("student_user_id"));
        m.put("studentName", r.get("student_name"));
        m.put("studentRoll", r.get("student_roll"));
        m.put("department", r.get("department"));
        m.put("facultyName", r.get("faculty_name"));
        m.put("subjectName", r.get("subject_name"));
        m.put("subjectCode", r.get("subject_code"));
        m.put("sessionDate", r.get("session_date"));
        m.put("sessionTime", r.get("session_time"));
        m.put("attendanceStatus", r.get("attendance_status"));
        m.put("fraudStatus", r.get("decision"));
        m.put("decision", r.get("decision"));
        m.put("riskLevel", r.get("risk_level"));
        m.put("timestamp", formatTs(r.get("created_at")));
        m.put("qrStatus", r.get("qr_status"));
        m.put("faceStatus", r.get("face_status"));
        m.put("locationStatus", r.get("location_status"));
        m.put("deviceStatus", r.get("device_status"));
        m.put("mlAnomalyScore", r.get("ml_anomaly_score"));
        m.put("mlAnomalyLabel", r.get("ml_anomaly_label"));
        return m;
    }

    private static String nullableTrim(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }

    private static String formatTs(Object v) {
        if (v == null) return "";
        if (v instanceof java.sql.Timestamp ts) return ts.toLocalDateTime().toString();
        if (v instanceof java.sql.Date d) return d.toLocalDate().toString();
        return String.valueOf(v).replace(' ', 'T');
    }

    private static Integer computeDurationMinutes(String start, String end) {
        try {
            if (start.isBlank() || end.isBlank()) return null;
            LocalTime st = LocalTime.parse(start.length() == 5 ? start + ":00" : start);
            LocalTime en = LocalTime.parse(end.length() == 5 ? end + ":00" : end);
            long mins = Duration.between(st, en).toMinutes();
            return mins >= 0 ? (int) mins : null;
        } catch (Exception ex) {
            return null;
        }
    }
}
