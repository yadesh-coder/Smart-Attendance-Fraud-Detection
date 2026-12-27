package com.smartattendance.faculty.controller;

import com.smartattendance.faculty.repository.FacultyRepository;
import com.smartattendance.faculty.repository.SubjectRepository;
import com.smartattendance.faculty.service.AdminActivityService;
import com.smartattendance.faculty.service.SystemSettingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
public class AdminDashboardController {

    private static final Logger log = LoggerFactory.getLogger(AdminDashboardController.class);

    private final FacultyRepository facultyRepository;
    private final SubjectRepository subjectRepository;
    private final JdbcTemplate jdbcTemplate;
    private AdminActivityService activityService;
    private SystemSettingService systemSettingService;

    @Value("${db.schema.prefix:}")
    private String dbSchemaPrefix = "";

    public AdminDashboardController(FacultyRepository facultyRepository, SubjectRepository subjectRepository, JdbcTemplate jdbcTemplate) {
        this.facultyRepository = facultyRepository;
        this.subjectRepository = subjectRepository;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Autowired
    public void setActivityService(AdminActivityService activityService) {
        this.activityService = activityService;
    }

    @Autowired
    public void setSystemSettingService(SystemSettingService systemSettingService) {
        this.systemSettingService = systemSettingService;
    }

    private String schema(String base) {
        String p = dbSchemaPrefix != null ? dbSchemaPrefix.replaceAll("[^a-zA-Z0-9_]", "") : "";
        return p + base;
    }

    @GetMapping("/metrics")
    public ResponseEntity<Map<String, Object>> getMetrics() {
        org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AdminDashboardController.class);
        long facultyCount = facultyRepository.count();
        long subjectCount = subjectRepository.count();
        Long studentCount = null;
        Long fraudCount = null;

        try {
            studentCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + schema("attendance_student_db") + ".students", Long.class);
        } catch (Exception e) {
            log.warn("Admin metrics: failed to query student count ({})", e.getClass().getSimpleName());
        }

        try {
            fraudCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + schema("attendance_fraud_db") + ".fraud_assessments WHERE decision IN ('SUSPICIOUS', 'REJECTED')", Long.class);
        } catch (Exception e) {
            log.warn("Admin metrics: failed to query fraud alert count ({})", e.getClass().getSimpleName());
        }

        Map<String, Object> res = new HashMap<>();
        res.put("totalFaculty", facultyCount);
        res.put("totalStudents", studentCount);
        res.put("totalSubjects", subjectCount);
        res.put("fraudAlertsCount", fraudCount);

        return ResponseEntity.ok(res);
    }

    @GetMapping("/activities")
    public ResponseEntity<List<Map<String, Object>>> getActivities(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(activityService.getRecentActivities(page, size));
    }

    @GetMapping("/fraud")
    public ResponseEntity<List<Map<String, Object>>> getFraudAlerts() {
        return ResponseEntity.ok(FraudAlertQueryHelper.findAlerts(jdbcTemplate, null, dbSchemaPrefix));
    }

    @GetMapping("/fraud/{id}")
    public ResponseEntity<Map<String, Object>> getFraudAlertById(@PathVariable String id) {
        Map<String, Object> record = FraudAlertQueryHelper.findAlertById(jdbcTemplate, id, null, dbSchemaPrefix);
        if (record == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(record);
    }

    @GetMapping("/students")
    public ResponseEntity<List<Map<String, Object>>> getStudents() {
        List<Map<String, Object>> rows;
        try {
            rows = jdbcTemplate.queryForList(
                    "SELECT id, user_id AS userId, student_id AS studentId, student_id AS rollNumber, " +
                    "full_name AS name, full_name AS fullName, email, phone, department, course, " +
                    "academic_year AS semester, section, status, enrollment_status AS enrollmentStatus " +
                    "FROM " + schema("attendance_student_db") + ".students ORDER BY id DESC"
            );
        } catch (Exception ex) {
            log.warn("Unable to query student directory: {}", ex.getMessage());
            return ResponseEntity.status(503).body(Collections.emptyList());
        }
        List<Map<String, Object>> normalized = normalizeStudentRows(rows);
        enrichStudentEnrollmentFlags(normalized);
        return ResponseEntity.ok(normalized);
    }

    @GetMapping("/students/{id}")
    public ResponseEntity<?> getStudentById(@PathVariable String id) {
        if (id == null || id.isBlank()) {
            return ResponseEntity.badRequest().body(Collections.singletonMap("message", "Student ID is required."));
        }
        long entityId;
        try {
            entityId = Long.parseLong(id.trim());
        } catch (NumberFormatException ex) {
            return ResponseEntity.badRequest().body(Collections.singletonMap("message", "Invalid student ID format."));
        }

        List<Map<String, Object>> rows;
        try {
            rows = jdbcTemplate.queryForList(
                    "SELECT id, user_id AS userId, student_id AS studentId, student_id AS rollNumber, " +
                    "full_name AS name, full_name AS fullName, email, phone, department, course, " +
                    "academic_year AS semester, section, status, enrollment_status AS enrollmentStatus, " +
                    "created_at AS createdAt, updated_at AS updatedAt " +
                    "FROM " + schema("attendance_student_db") + ".students WHERE id = ? LIMIT 1",
                    entityId
            );
        } catch (Exception ex) {
            log.warn("Unable to query student details for id={}: {}", entityId, ex.getMessage());
            return ResponseEntity.status(503).body(Collections.singletonMap("message", "Student directory is currently unavailable."));
        }

        if (rows.isEmpty()) {
            return ResponseEntity.status(404).body(Collections.singletonMap("message", "Student record not found for ID: " + entityId));
        }

        List<Map<String, Object>> normalized = normalizeStudentRows(rows);
        enrichStudentEnrollmentFlags(normalized);
        return ResponseEntity.ok(normalized.get(0));
    }

    private List<Map<String, Object>> normalizeStudentRows(List<Map<String, Object>> rawRows) {
        List<Map<String, Object>> result = new ArrayList<>(rawRows.size());
        for (Map<String, Object> raw : rawRows) {
            Map<String, Object> ci = new HashMap<>();
            for (Map.Entry<String, Object> e : raw.entrySet()) {
                if (e.getKey() != null) {
                    ci.put(e.getKey().toLowerCase(), e.getValue());
                }
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", ci.get("id"));
            m.put("userId", ci.get("userid"));
            m.put("studentId", ci.get("studentid"));
            m.put("rollNumber", ci.get("rollnumber"));
            m.put("name", ci.get("name"));
            m.put("fullName", ci.get("fullname"));
            m.put("email", ci.get("email"));
            m.put("phone", ci.get("phone"));
            m.put("department", ci.get("department"));
            m.put("course", ci.get("course"));
            m.put("semester", ci.get("semester"));
            m.put("section", ci.get("section"));
            m.put("status", ci.get("status"));
            m.put("enrollmentStatus", ci.get("enrollmentstatus"));
            if (ci.containsKey("createdat")) m.put("createdAt", ci.get("createdat"));
            if (ci.containsKey("updatedat")) m.put("updatedAt", ci.get("updatedat"));
            result.add(m);
        }
        return result;
    }

    private Object getCI(Map<String, Object> row, String key) {
        if (row.containsKey(key)) return row.get(key);
        for (Map.Entry<String, Object> e : row.entrySet()) {
            if (e.getKey() != null && e.getKey().equalsIgnoreCase(key)) {
                return e.getValue();
            }
        }
        return null;
    }

    /**
     * Batch-resolves real face and device enrollment indicators without N+1 queries.
     * - Face enrollment source: attendance_student_db.face_enrollments (latest row per student_id).
     *   Active only when status is COMPLETED/REGISTERED and template_reference is non-empty.
     * - Device enrollment source (authoritative): attendance_device_db.device_enrollments (by LOWER(student_email)).
     *   Active only when status is COMPLETED and device_fingerprint_hash is non-empty and not RESET_PENDING_*.
     * - Never exposes raw face embeddings or device fingerprint hashes.
     * - Sets null + "UNAVAILABLE" status if the underlying enrollment query fails.
     */
    private void enrichStudentEnrollmentFlags(List<Map<String, Object>> students) {
        if (students == null || students.isEmpty()) return;

        Map<Long, String> faceStatusByStudentId = null;
        Map<Long, Boolean> faceRegisteredByStudentId = null;
        try {
            List<Map<String, Object>> faceRows = jdbcTemplate.queryForList(
                    "SELECT fe.student_id AS studentId, fe.status AS status, " +
                    "CASE WHEN fe.template_reference IS NOT NULL AND CHAR_LENGTH(TRIM(fe.template_reference)) > 0 THEN 1 ELSE 0 END AS hasTemplate " +
                    "FROM " + schema("attendance_student_db") + ".face_enrollments fe " +
                    "ORDER BY fe.id ASC"
            );
            faceStatusByStudentId = new HashMap<>();
            faceRegisteredByStudentId = new HashMap<>();
            for (Map<String, Object> fr : faceRows) {
                Object sidObj = getCI(fr, "studentId");
                if (!(sidObj instanceof Number n)) continue;
                long sid = n.longValue();
                Object stObj = getCI(fr, "status");
                String status = stObj != null ? String.valueOf(stObj).trim().toUpperCase() : "PENDING";
                boolean hasTemplate = toBooleanFlag(getCI(fr, "hasTemplate"));
                boolean active = ("COMPLETED".equals(status) || "REGISTERED".equals(status)) && hasTemplate;
                faceStatusByStudentId.put(sid, status);
                faceRegisteredByStudentId.put(sid, active);
            }
        } catch (Exception ex) {
            log.warn("Face enrollment status lookup unavailable: {}", ex.getMessage());
        }

        Map<String, String> deviceStatusByEmail = null;
        Map<String, Boolean> deviceRegisteredByEmail = null;
        try {
            List<Map<String, Object>> deviceRows = jdbcTemplate.queryForList(
                    "SELECT LOWER(student_email) AS emailKey, status AS status, " +
                    "CASE WHEN device_fingerprint_hash IS NOT NULL " +
                    "AND CHAR_LENGTH(TRIM(device_fingerprint_hash)) > 0 " +
                    "AND UPPER(device_fingerprint_hash) NOT LIKE 'RESET_PENDING_%' THEN 1 ELSE 0 END AS hasActiveHash " +
                    "FROM " + schema("attendance_device_db") + ".device_enrollments " +
                    "ORDER BY id ASC"
            );
            deviceStatusByEmail = new HashMap<>();
            deviceRegisteredByEmail = new HashMap<>();
            for (Map<String, Object> dr : deviceRows) {
                Object emObj = getCI(dr, "emailKey");
                if (emObj == null) continue;
                String emailKey = String.valueOf(emObj).trim().toLowerCase();
                Object stObj = getCI(dr, "status");
                String status = stObj != null ? String.valueOf(stObj).trim().toUpperCase() : "PENDING";
                boolean hasActiveHash = toBooleanFlag(getCI(dr, "hasActiveHash"));
                boolean active = "COMPLETED".equals(status) && hasActiveHash;
                deviceStatusByEmail.put(emailKey, status);
                deviceRegisteredByEmail.put(emailKey, active);
            }
        } catch (Exception ex) {
            log.warn("Device enrollment status lookup unavailable: {}", ex.getMessage());
        }

        for (Map<String, Object> student : students) {
            Long sid = null;
            Object idObj = student.get("id");
            if (idObj instanceof Number n) {
                sid = n.longValue();
            } else if (idObj != null) {
                try { sid = Long.parseLong(String.valueOf(idObj)); } catch (NumberFormatException ignored) {}
            }
            String emailKey = student.get("email") != null ? String.valueOf(student.get("email")).trim().toLowerCase() : "";

            if (faceRegisteredByStudentId == null) {
                student.put("faceRegistered", null);
                student.put("faceEnrollmentStatus", "UNAVAILABLE");
            } else {
                boolean fReg = sid != null && Boolean.TRUE.equals(faceRegisteredByStudentId.get(sid));
                String fStatus = sid != null ? faceStatusByStudentId.getOrDefault(sid, "PENDING") : "PENDING";
                student.put("faceRegistered", fReg);
                student.put("faceEnrollmentStatus", fStatus);
            }

            if (deviceRegisteredByEmail == null) {
                student.put("deviceRegistered", null);
                student.put("deviceEnrollmentStatus", "UNAVAILABLE");
            } else {
                boolean dReg = !emailKey.isEmpty() && Boolean.TRUE.equals(deviceRegisteredByEmail.get(emailKey));
                String dStatus = !emailKey.isEmpty() ? deviceStatusByEmail.getOrDefault(emailKey, "PENDING") : "PENDING";
                student.put("deviceRegistered", dReg);
                student.put("deviceEnrollmentStatus", dStatus);
            }
        }
    }

    private boolean toBooleanFlag(Object val) {
        if (val == null) return false;
        if (val instanceof Boolean b) return b;
        if (val instanceof Number n) return n.intValue() != 0;
        return "1".equals(String.valueOf(val)) || "true".equalsIgnoreCase(String.valueOf(val));
    }

    @GetMapping("/subjects")
    public ResponseEntity<List<Map<String, Object>>> getSubjects() {
        Map<Long, String> facultyNames = new HashMap<>();
        facultyRepository.findAll().forEach(f -> {
            if (f.getUserId() != null) {
                facultyNames.put(f.getUserId(), f.getFullName());
            }
        });

        List<Map<String, Object>> list = new ArrayList<>();
        subjectRepository.findAll().forEach(s -> {
            list.add(mapAdminSubject(s, facultyNames.get(s.getFacultyUserId())));
        });
        return ResponseEntity.ok(list);
    }

    @GetMapping("/subjects/{id}")
    public ResponseEntity<Map<String, Object>> getSubjectById(@PathVariable String id) {
        Optional<com.smartattendance.faculty.entity.SubjectEntity> opt = subjectRepository.findBySubjectId(id);
        if (opt.isEmpty()) {
            try {
                opt = subjectRepository.findById(Long.parseLong(id));
            } catch (NumberFormatException ignored) {}
        }
        if (opt.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        com.smartattendance.faculty.entity.SubjectEntity s = opt.get();
        String facultyName = s.getFacultyUserId() != null
                ? facultyRepository.findByUserId(s.getFacultyUserId()).map(f -> f.getFullName()).orElse(null)
                : null;
        return ResponseEntity.ok(mapAdminSubject(s, facultyName));
    }

    private Map<String, Object> mapAdminSubject(com.smartattendance.faculty.entity.SubjectEntity s, String facultyName) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", String.valueOf(s.getId()));
        m.put("subjectId", s.getSubjectId());
        m.put("code", s.getSubjectCode());
        m.put("subjectCode", s.getSubjectCode());
        m.put("name", s.getSubjectName());
        m.put("subjectName", s.getSubjectName());
        m.put("department", s.getDepartment());
        m.put("course", s.getCourse());
        m.put("academicYear", s.getAcademicYear());
        m.put("semester", s.getSemester());
        m.put("section", s.getSection());
        m.put("status", s.getStatus());
        m.put("facultyUserId", s.getFacultyUserId());
        m.put("assignedFacultyName", facultyName != null ? facultyName : "Not Assigned");
        return m;
    }

    @GetMapping("/settings")
    public ResponseEntity<Map<String, Object>> getSettings() {
        return ResponseEntity.ok(systemSettingService.getSettings());
    }

    @PutMapping("/settings")
    public ResponseEntity<Map<String, Object>> updateSettings(@RequestBody Map<String, Object> body) {
        String principal = getAuthenticatedAdminPrincipal();
        return ResponseEntity.ok(systemSettingService.updateSettings(body, principal));
    }

    @GetMapping("/profile")
    public ResponseEntity<Map<String, Object>> getProfile() {
        String principal = getAuthenticatedAdminPrincipal();
        Map<String, Object> profile = new HashMap<>();
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT id, name, email, role, account_status AS accountStatus FROM " + schema("attendance_auth_db") + ".users WHERE LOWER(email) = LOWER(?) LIMIT 1",
                    principal
            );
            if (!rows.isEmpty()) {
                Map<String, Object> row = rows.get(0);
                profile.put("id", String.valueOf(row.get("id")));
                profile.put("name", row.get("name"));
                profile.put("email", row.get("email"));
                profile.put("role", row.get("role"));
                profile.put("accountStatus", row.get("accountStatus"));
                return ResponseEntity.ok(profile);
            }
        } catch (Exception ignored) {}

        profile.put("id", "");
        profile.put("name", "System Administrator");
        profile.put("email", principal);
        profile.put("role", "ADMIN");
        profile.put("accountStatus", "ACTIVE");
        return ResponseEntity.ok(profile);
    }

    @PutMapping("/profile")
    public ResponseEntity<Map<String, Object>> updateProfile(@RequestBody Map<String, Object> body) {
        String principal = getAuthenticatedAdminPrincipal();
        String newName = body != null && body.get("name") != null ? String.valueOf(body.get("name")).trim() : null;
        if (newName != null && !newName.isBlank() && !principal.isBlank()) {
            try {
                jdbcTemplate.update(
                        "UPDATE " + schema("attendance_auth_db") + ".users SET name = ?, updated_at = NOW() WHERE LOWER(email) = LOWER(?) AND role = 'ADMIN'",
                        newName, principal
                );
                if (activityService != null) {
                    activityService.recordCurrentActorActivity(
                            "ADMIN_PROFILE_UPDATED",
                            "ADMIN_PROFILE",
                            principal,
                            "Updated administrator display name to '" + newName + "'."
                    );
                }
            } catch (Exception ignored) {}
        }
        return getProfile();
    }

    private String getAuthenticatedAdminPrincipal() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
            return String.valueOf(auth.getPrincipal());
        }
        return "";
    }

    @GetMapping("/departments")
    public ResponseEntity<List<Map<String, Object>>> getDepartments() {
        ensureDepartmentsTableExists();
        List<Map<String, Object>> list = jdbcTemplate.queryForList("SELECT id, name, code, created_at AS createdAt FROM departments ORDER BY id ASC");
        return ResponseEntity.ok(list);
    }

    @PostMapping("/departments")
    public ResponseEntity<Map<String, Object>> createDepartment(@RequestBody Map<String, String> body) {
        ensureDepartmentsTableExists();
        String name = body != null ? body.get("name") : null;
        String code = body != null ? body.get("code") : null;
        if (name == null || name.isBlank()) {
            return ResponseEntity.badRequest().body(Collections.singletonMap("message", "Department name is required."));
        }
        name = name.trim();
        code = code != null ? code.trim().toUpperCase() : name.substring(0, Math.min(4, name.length())).toUpperCase();

        try {
            jdbcTemplate.update("INSERT INTO departments (name, code) VALUES (?, ?)", name, code);
            Long id = jdbcTemplate.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
            if (activityService != null) {
                activityService.recordCurrentActorActivity(
                        "DEPARTMENT_CREATED",
                        "DEPARTMENT",
                        id != null ? String.valueOf(id) : code,
                        "Created department '" + name + "' (" + code + ")."
                );
            }
            Map<String, Object> res = new HashMap<>();
            res.put("id", id);
            res.put("name", name);
            res.put("code", code);
            return ResponseEntity.status(201).body(res);
        } catch (Exception ex) {
            return ResponseEntity.status(409).body(Collections.singletonMap("message", "A department with this name or code already exists."));
        }
    }

    @DeleteMapping("/departments/{id}")
    public ResponseEntity<Map<String, String>> deleteDepartment(@PathVariable Long id) {
        ensureDepartmentsTableExists();
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT name FROM departments WHERE id = ?", id);
        if (rows.isEmpty()) {
            return ResponseEntity.status(404).body(Collections.singletonMap("message", "Department not found."));
        }
        String deptName = String.valueOf(rows.get(0).get("name"));

        long facCount = 0, subCount = 0, stuCount = 0;
        try {
            Long c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM faculty WHERE LOWER(department) = LOWER(?)", Long.class, deptName);
            if (c != null) facCount = c;
        } catch (Exception ignored) {}

        try {
            Long c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM subjects WHERE LOWER(department) = LOWER(?)", Long.class, deptName);
            if (c != null) subCount = c;
        } catch (Exception ignored) {}

        try {
            Long c = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + schema("attendance_student_db") + ".students WHERE LOWER(department) = LOWER(?)", Long.class, deptName);
            if (c != null) stuCount = c;
        } catch (Exception ignored) {}

        if (facCount > 0 || subCount > 0 || stuCount > 0) {
            return ResponseEntity.status(409).body(Collections.singletonMap("message",
                    String.format("Department cannot be removed because it is still referenced by existing records (%d faculty, %d subjects, %d students).", facCount, subCount, stuCount)));
        }

        jdbcTemplate.update("DELETE FROM departments WHERE id = ?", id);
        if (activityService != null) {
            activityService.recordCurrentActorActivity(
                    "DEPARTMENT_DELETED",
                    "DEPARTMENT",
                    String.valueOf(id),
                    "Removed department '" + deptName + "'."
            );
        }
        return ResponseEntity.ok(Collections.singletonMap("message", "Department successfully removed."));
    }

    private void ensureDepartmentsTableExists() {
        // Departments schema is provisioned via database initialization/migration; no runtime DDL executed per request.
    }
}
