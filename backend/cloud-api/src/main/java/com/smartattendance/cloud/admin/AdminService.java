package com.smartattendance.cloud.admin;

import com.smartattendance.cloud.admin.AdminDtos.*;
import com.smartattendance.cloud.audit.AuditLogService;
import com.smartattendance.cloud.common.PaginationUtils;
import com.smartattendance.cloud.common.TimeUtils;
import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.faculty.FacultyService;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Pattern;

@Service
public class AdminService {

    private static final Pattern COLLEGE_EMAIL = Pattern.compile("^[a-z0-9._%+-]+@college\\.edu$");
    private static final Pattern SEMESTER_PATTERN = Pattern.compile("^[1-8]$");
    private static final Pattern SECTION_PATTERN = Pattern.compile("^[A-Za-z0-9]{1,5}$");
    private static final Pattern ADMIN_PHONE_PATTERN = Pattern.compile("^\\+?[0-9][0-9\\s-]*[0-9]$");

    private static final Set<String> ALLOWED_SETTINGS = Set.of(
            "geoFencingRadiusMeters",
            "faceRecognitionThreshold",
            "qrCodeValiditySeconds",
            "requireDeviceVerification",
            "allowProxyAppeal",
            "notifyOnCriticalFraud"
    );

    private final AdminRepository repo;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService audit;

    public AdminService(AdminRepository repo, PasswordEncoder passwordEncoder, AuditLogService audit) {
        this.repo = repo;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
    }

    // ================= DASHBOARD =================

    public Map<String, Object> getMetrics() {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalFaculty", repo.count("attendance_faculty_db", "faculty"));
        res.put("totalStudents", repo.count("attendance_student_db", "students"));
        res.put("totalSubjects", repo.count("attendance_faculty_db", "subjects"));
        res.put("totalDepartments", repo.count("attendance_faculty_db", "departments"));
        res.put("activeAccounts", repo.countUsersByStatus("ACTIVE"));
        res.put("inactiveAccounts", repo.countUsersByStatus("INACTIVE"));
        res.put("fraudAlertsCount", repo.countActiveFraudAlerts());
        return res;
    }

    public List<Map<String, Object>> getActivities(Integer page, Integer size) {
        int p = PaginationUtils.normalizePage(page);
        int s = PaginationUtils.normalizeSize(size == null ? 50 : size);
        return repo.findActivities(s, PaginationUtils.offset(p, s)).stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.get("id"));
            m.put("actorUserId", r.get("actor_user_id"));
            m.put("actorEmail", r.get("actor_email"));
            m.put("actorRole", r.get("actor_role"));
            m.put("actionType", r.get("action_type"));
            m.put("entityType", r.get("entity_type"));
            m.put("entityId", r.get("entity_id"));
            m.put("description", r.get("description"));
            m.put("createdAt", TimeUtils.toIsoUtc(r.get("created_at")));
            return m;
        }).toList();
    }

    // ================= PROFILE =================

    public Map<String, Object> getAdminProfile(CloudUserPrincipal actor) {
        Map<String, Object> u = repo.findAdminProfileById(actor.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Administrator account not found."));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", String.valueOf(u.get("id")));
        out.put("name", u.get("name"));
        out.put("fullName", u.get("name"));
        out.put("email", u.get("email"));
        out.put("phone", u.get("phone"));
        out.put("role", u.get("role"));
        out.put("accountStatus", u.get("account_status"));
        return out;
    }

    @Transactional
    public Map<String, Object> updateAdminProfile(CloudUserPrincipal actor, UpdateAdminProfileRequest req) {
        String cleanName = req.name().trim();
        boolean updatePhone = req.phone() != null;
        String storedPhone = null;
        if (updatePhone) {
            String normalized = normalizeAndValidateAdminPhone(req.phone());
            storedPhone = normalized.isEmpty() ? null : normalized;
        }
        repo.updateAdminProfile(actor.userId(), cleanName, storedPhone, updatePhone);
        audit.record(actor, "ADMIN_PROFILE_UPDATED", "ADMIN_PROFILE", String.valueOf(actor.userId()),
                updatePhone ? "Updated administrator profile details." : "Updated administrator display name.");
        return getAdminProfile(actor);
    }

    private static String normalizeAndValidateAdminPhone(String rawPhone) {
        String trimmed = rawPhone.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        if (trimmed.length() > 20 || !ADMIN_PHONE_PATTERN.matcher(trimmed).matches() || trimmed.contains("  ")) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE",
                    "Please enter a valid phone number (8 to 15 digits, optional leading + or +91).");
        }
        String compact = trimmed.replaceAll("[\\s-]+", "");
        String digitsOnly = compact.startsWith("+") ? compact.substring(1) : compact;
        if (digitsOnly.length() < 8 || digitsOnly.length() > 15
                || (compact.startsWith("+91") && digitsOnly.length() != 12)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PHONE",
                    "Please enter a valid phone number (8 to 15 digits, optional leading + or +91).");
        }
        return trimmed;
    }

    // ================= DEPARTMENTS =================

    public List<Map<String, Object>> listDepartments(String search, Integer page, Integer size) {
        int p = PaginationUtils.normalizePage(page);
        int s = PaginationUtils.normalizeSize(size == null ? 100 : size);
        return repo.findDepartments(search, s, PaginationUtils.offset(p, s)).stream().map(this::mapDept).toList();
    }

    public Map<String, Object> getDepartment(long id) {
        Map<String, Object> d = repo.findDepartmentById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Department not found."));
        Map<String, Object> m = mapDept(d);
        long[] refs = repo.departmentRefBreakdown(AdminRepository.str(d.get("name"), ""), AdminRepository.str(d.get("code"), ""));
        m.put("facultyCount", refs[0]);
        m.put("subjectCount", refs[1]);
        m.put("studentCount", refs[2]);
        return m;
    }

    @Transactional
    public Map<String, Object> createDepartment(CloudUserPrincipal actor, DepartmentRequest req) {
        String name = req.name().trim();
        String code = (req.code() == null || req.code().isBlank())
                ? name.substring(0, Math.min(4, name.length())).toUpperCase(Locale.ROOT)
                : req.code().trim().toUpperCase(Locale.ROOT);
        if (repo.findDepartmentByNameOrCode(name).isPresent() || repo.findDepartmentByNameOrCode(code).isPresent()) {
            throw new CloudApiException(HttpStatus.CONFLICT, "DUPLICATE_DEPARTMENT", "A department with this name or code already exists.");
        }
        long id = repo.insertDepartment(name, code);
        audit.record(actor, "DEPARTMENT_CREATED", "DEPARTMENT", String.valueOf(id),
                "Created department '" + name + "' (" + code + ").");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("name", name);
        out.put("code", code);
        return out;
    }

    @Transactional
    public Map<String, Object> updateDepartment(CloudUserPrincipal actor, long id, DepartmentRequest req) {
        Map<String, Object> existing = repo.findDepartmentById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Department not found."));
        String oldName = AdminRepository.str(existing.get("name"), "");
        String oldCode = AdminRepository.str(existing.get("code"), "");
        String newName = req.name().trim();
        String newCode = (req.code() == null || req.code().isBlank()) ? oldCode : req.code().trim().toUpperCase(Locale.ROOT);

        if ((!newName.equalsIgnoreCase(oldName) && repo.findDepartmentByNameOrCode(newName).isPresent())
                || (!newCode.equalsIgnoreCase(oldCode) && repo.findDepartmentByNameOrCode(newCode).isPresent())) {
            throw new CloudApiException(HttpStatus.CONFLICT, "DUPLICATE_DEPARTMENT", "Another department with this name or code already exists.");
        }
        repo.updateDepartment(id, newName, newCode);
        audit.record(actor, "DEPARTMENT_UPDATED", "DEPARTMENT", String.valueOf(id),
                "Updated department '" + newName + "' (" + newCode + ").");
        return getDepartment(id);
    }

    @Transactional
    public Map<String, String> deleteDepartment(CloudUserPrincipal actor, long id) {
        Map<String, Object> existing = repo.findDepartmentById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Department not found."));
        String name = AdminRepository.str(existing.get("name"), "");
        String code = AdminRepository.str(existing.get("code"), "");
        long[] refs = repo.departmentRefBreakdown(name, code);
        if (refs[0] + refs[1] + refs[2] > 0) {
            throw new CloudApiException(HttpStatus.CONFLICT, "DEPARTMENT_IN_USE",
                    String.format("Department cannot be removed because it is referenced by existing records (%d faculty, %d subjects, %d students).", refs[0], refs[1], refs[2]));
        }
        repo.deleteDepartment(id);
        audit.record(actor, "DEPARTMENT_DELETED", "DEPARTMENT", String.valueOf(id),
                "Deleted department '" + name + "' (" + code + ").");
        return Map.of("message", "Department successfully removed.");
    }

    // ================= FACULTY CRUD =================

    public List<Map<String, Object>> listFaculty(String search, String department, String status, Integer page, Integer size) {
        int p = PaginationUtils.normalizePage(page);
        int s = PaginationUtils.normalizeSize(size == null ? 100 : size);
        return repo.findFacultyList(search, department, status, s, PaginationUtils.offset(p, s)).stream().map(this::mapFaculty).toList();
    }

    public Map<String, Object> getFaculty(long id) {
        Map<String, Object> f = repo.findFacultyById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty record not found."));
        return mapFaculty(f);
    }

    @Transactional
    public Map<String, Object> createFaculty(CloudUserPrincipal actor, CreateFacultyRequest req) {
        String email = validateCollegeEmail(req.email());
        String fullName = req.resolvedName();
        String empId = req.employeeId().trim();
        String dept = requireExistingDepartment(req.department());
        String designation = (req.designation() == null || req.designation().isBlank()) ? "Professor" : req.designation().trim();
        String phone = req.phone() == null ? null : req.phone().trim();
        String status = (req.status() == null || req.status().isBlank()) ? "ACTIVE" : req.status().trim().toUpperCase(Locale.ROOT);

        if (repo.findUserByEmail(email).isPresent()) {
            throw new CloudApiException(HttpStatus.CONFLICT, "DUPLICATE_EMAIL", "An account with this email already exists.");
        }

        String hash = passwordEncoder.encode(req.password());
        long userId = repo.insertUser(email, fullName, hash, "FACULTY", status, true);
        long facultyId = repo.insertFaculty(userId, empId, fullName, email, dept, designation, phone, status);

        audit.record(actor, "FACULTY_CREATED", "FACULTY", String.valueOf(facultyId),
                "Created faculty '" + empId + "' in department '" + dept + "'.");
        return getFaculty(facultyId);
    }

    @Transactional
    public Map<String, Object> updateFaculty(CloudUserPrincipal actor, long id, UpdateFacultyRequest req) {
        Map<String, Object> ex = repo.findFacultyById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty record not found."));
        long userId = ((Number) ex.get("user_id")).longValue();
        String newName = req.resolvedName() != null ? req.resolvedName() : AdminRepository.str(ex.get("full_name"), "");
        String newEmp = (req.employeeId() != null && !req.employeeId().isBlank()) ? req.employeeId().trim() : AdminRepository.str(ex.get("employee_id"), "");
        String newDept = (req.department() != null && !req.department().isBlank()) ? requireExistingDepartment(req.department()) : AdminRepository.str(ex.get("department"), "");
        String newDesig = (req.designation() != null && !req.designation().isBlank()) ? req.designation().trim() : AdminRepository.str(ex.get("designation"), "Professor");
        String newPhone = req.phone() != null ? req.phone().trim() : (ex.get("phone") != null ? String.valueOf(ex.get("phone")) : null);
        String newStatus = (req.status() != null && !req.status().isBlank()) ? req.status().trim().toUpperCase(Locale.ROOT) : AdminRepository.str(ex.get("status"), "ACTIVE");

        repo.updateFaculty(id, newEmp, newName, newDept, newDesig, newPhone, newStatus);
        repo.updateUserName(userId, newName);
        repo.updateUserStatus(userId, newStatus);

        audit.record(actor, "FACULTY_UPDATED", "FACULTY", String.valueOf(id),
                "Updated faculty '" + newEmp + "' (status=" + newStatus + ").");
        return getFaculty(id);
    }

    @Transactional
    public Map<String, Object> setFacultyStatus(CloudUserPrincipal actor, long id, String status) {
        String norm = validateStatus(status);
        Map<String, Object> ex = repo.findFacultyById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty record not found."));
        long userId = ((Number) ex.get("user_id")).longValue();
        repo.updateFaculty(id, AdminRepository.str(ex.get("employee_id"), ""), AdminRepository.str(ex.get("full_name"), ""),
                AdminRepository.str(ex.get("department"), ""), AdminRepository.str(ex.get("designation"), ""),
                ex.get("phone") != null ? String.valueOf(ex.get("phone")) : null, norm);
        repo.updateUserStatus(userId, norm);
        audit.record(actor, "FACULTY_STATUS_" + norm, "FACULTY", String.valueOf(id),
                "Set faculty account status to " + norm + ".");
        return getFaculty(id);
    }

    @Transactional
    public Map<String, String> deleteFaculty(CloudUserPrincipal actor, long id) {
        Map<String, Object> ex = repo.findFacultyById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Faculty record not found."));
        long userId = ((Number) ex.get("user_id")).longValue();
        long sessions = repo.countSessionsForFaculty(userId);
        long subjects = repo.countSubjectsForFaculty(userId);
        if (sessions > 0 || subjects > 0) {
            throw new CloudApiException(HttpStatus.CONFLICT, "FACULTY_HAS_DEPENDENCIES",
                    String.format("Faculty cannot be permanently deleted (%d subjects, %d sessions). Deactivate the account instead to preserve history.", subjects, sessions));
        }
        repo.deleteFacultyById(id);
        repo.deleteUserById(userId);
        audit.record(actor, "FACULTY_DELETED", "FACULTY", String.valueOf(id),
                "Permanently removed unreferenced faculty record '" + AdminRepository.str(ex.get("employee_id"), "") + "'.");
        return Map.of("message", "Faculty member removed successfully.");
    }

    // ================= STUDENT CRUD =================

    public List<Map<String, Object>> listStudents(String search, String department, String semester, String section, String status, Integer page, Integer size) {
        int p = PaginationUtils.normalizePage(page);
        int s = PaginationUtils.normalizeSize(size == null ? 100 : size);
        Map<Long, String> face = repo.findLatestFaceStatuses();
        Map<String, String> dev = repo.findLatestDeviceStatusesByEmail();
        return repo.findStudents(search, department, semester, section, status, s, PaginationUtils.offset(p, s)).stream()
                .map(row -> mapStudent(row, face, dev))
                .toList();
    }

    public Map<String, Object> getStudent(long id) {
        Map<String, Object> stu = repo.findStudentById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student record not found."));
        return mapStudent(stu, repo.findLatestFaceStatuses(), repo.findLatestDeviceStatusesByEmail());
    }

    @Transactional
    public Map<String, Object> createStudent(CloudUserPrincipal actor, CreateStudentRequest req) {
        String email = validateCollegeEmail(req.email());
        String fullName = req.resolvedName();
        String studentId = req.resolvedStudentId();
        if (studentId.isEmpty()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_STUDENT_ID", "Student ID / register number is required.");
        }
        String dept = requireExistingDepartment(req.department());
        // Always store semester (1..8) into students.academic_year to avoid Sem 2026 mismatches!
        String rawSem = (req.semester() != null && !req.semester().isBlank()) ? req.semester() : req.academicYear();
        String semester = validateSemester(rawSem);
        String section = validateSection(req.section());
        String course = (req.course() == null || req.course().isBlank()) ? "B.Tech" : req.course().trim();
        String phone = req.phone() == null ? null : req.phone().trim();
        String status = (req.status() == null || req.status().isBlank()) ? "ACTIVE" : req.status().trim().toUpperCase(Locale.ROOT);

        if (repo.findUserByEmail(email).isPresent()) {
            throw new CloudApiException(HttpStatus.CONFLICT, "DUPLICATE_EMAIL", "An account with this email already exists.");
        }

        String hash = passwordEncoder.encode(req.password());
        long userId = repo.insertUser(email, fullName, hash, "STUDENT", status, true);
        long profileId = repo.insertStudent(userId, studentId, fullName, email, phone, dept, course, semester, section, status);

        audit.record(actor, "STUDENT_CREATED", "STUDENT", String.valueOf(profileId),
                "Created student '" + studentId + "' (" + dept + ", Sem " + semester + ", Sec " + section + ").");
        return getStudent(profileId);
    }

    @Transactional
    public Map<String, Object> updateStudent(CloudUserPrincipal actor, long id, UpdateStudentRequest req) {
        Map<String, Object> ex = repo.findStudentById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student record not found."));
        long userId = ((Number) ex.get("user_id")).longValue();
        String newName = req.resolvedName() != null ? req.resolvedName() : AdminRepository.str(ex.get("full_name"), "");
        String newSid = (req.studentId() != null && !req.studentId().isBlank()) ? req.studentId().trim() : AdminRepository.str(ex.get("student_id"), "");
        String newDept = (req.department() != null && !req.department().isBlank()) ? requireExistingDepartment(req.department()) : AdminRepository.str(ex.get("department"), "");
        String newCourse = (req.course() != null && !req.course().isBlank()) ? req.course().trim() : AdminRepository.str(ex.get("course"), "B.Tech");
        String rawSem = (req.semester() != null && !req.semester().isBlank()) ? req.semester() : req.academicYear();
        String newSem = (rawSem != null && !rawSem.isBlank()) ? validateSemester(rawSem) : AdminRepository.str(ex.get("academic_year"), "1");
        String newSec = (req.section() != null && !req.section().isBlank()) ? validateSection(req.section()) : AdminRepository.str(ex.get("section"), "A");
        String newPhone = req.phone() != null ? req.phone().trim() : (ex.get("phone") != null ? String.valueOf(ex.get("phone")) : null);
        String newStatus = (req.status() != null && !req.status().isBlank()) ? req.status().trim().toUpperCase(Locale.ROOT) : AdminRepository.str(ex.get("status"), "ACTIVE");

        repo.updateStudent(id, newSid, newName, newPhone, newDept, newCourse, newSem, newSec, newStatus);
        repo.updateUserName(userId, newName);
        repo.updateUserStatus(userId, newStatus);

        audit.record(actor, "STUDENT_UPDATED", "STUDENT", String.valueOf(id),
                "Updated student '" + newSid + "' (Sem " + newSem + ", Sec " + newSec + ", status=" + newStatus + ").");
        return getStudent(id);
    }

    @Transactional
    public Map<String, Object> setStudentStatus(CloudUserPrincipal actor, long id, String status) {
        String norm = validateStatus(status);
        Map<String, Object> ex = repo.findStudentById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student record not found."));
        long userId = ((Number) ex.get("user_id")).longValue();
        repo.updateStudent(id, AdminRepository.str(ex.get("student_id"), ""), AdminRepository.str(ex.get("full_name"), ""),
                ex.get("phone") != null ? String.valueOf(ex.get("phone")) : null,
                AdminRepository.str(ex.get("department"), ""), AdminRepository.str(ex.get("course"), ""),
                AdminRepository.str(ex.get("academic_year"), "1"), AdminRepository.str(ex.get("section"), "A"), norm);
        repo.updateUserStatus(userId, norm);
        audit.record(actor, "STUDENT_STATUS_" + norm, "STUDENT", String.valueOf(id),
                "Set student account status to " + norm + ".");
        return getStudent(id);
    }

    @Transactional
    public Map<String, String> deleteStudent(CloudUserPrincipal actor, long id) {
        Map<String, Object> ex = repo.findStudentById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student record not found."));
        long userId = ((Number) ex.get("user_id")).longValue();
        long historyCount = repo.countHistoryForStudent(userId);
        if (historyCount > 0) {
            throw new CloudApiException(HttpStatus.CONFLICT, "STUDENT_HAS_HISTORY",
                    "Student cannot be permanently deleted because historical attendance/fraud records exist. Deactivate the account instead.");
        }
        String email = AdminRepository.str(ex.get("email"), "");
        repo.deleteStudentAndEnrollments(id, userId, email);
        repo.deleteUserById(userId);
        audit.record(actor, "STUDENT_DELETED", "STUDENT", String.valueOf(id),
                "Permanently removed unreferenced student '" + AdminRepository.str(ex.get("student_id"), "") + "'.");
        return Map.of("message", "Student record removed successfully.");
    }

    // ================= SUBJECT CRUD & ASSIGNMENTS =================

    public List<Map<String, Object>> listSubjects(String search, String department, String semester, String section, String status, Integer page, Integer size) {
        int p = PaginationUtils.normalizePage(page);
        int s = PaginationUtils.normalizeSize(size == null ? 100 : size);
        return repo.findSubjects(search, department, semester, section, status, s, PaginationUtils.offset(p, s)).stream()
                .map(this::mapSubject).toList();
    }

    public Map<String, Object> getSubject(String idOrSubjectId) {
        Map<String, Object> s = repo.findSubjectByIdOrCode(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        return mapSubject(s);
    }

    @Transactional
    public Map<String, Object> createSubject(CloudUserPrincipal actor, CreateSubjectRequest req) {
        String code = req.subjectCode().trim().toUpperCase(Locale.ROOT);
        String name = req.subjectName().trim();
        String dept = requireExistingDepartment(req.department());
        String sem = validateSemester(req.semester());
        String sec = validateSection(req.section());
        String course = (req.course() == null || req.course().isBlank()) ? "B.Tech" : req.course().trim();
        String acadYear = (req.academicYear() == null || req.academicYear().isBlank()) ? String.valueOf(java.time.Year.now().getValue()) : req.academicYear().trim();
        String status = (req.status() == null || req.status().isBlank()) ? "ACTIVE" : req.status().trim().toUpperCase(Locale.ROOT);
        long facultyUserId = resolveValidFacultyUserId(req.facultyUserId());

        if (repo.existsDuplicateSubject(code, dept, sem, sec, null)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "DUPLICATE_SUBJECT", "A subject with this code already exists for the same department, semester, and section.");
        }
        String subjectId = (req.subjectId() != null && !req.subjectId().isBlank())
                ? req.subjectId().trim().toUpperCase(Locale.ROOT)
                : (dept.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT) + "-" + code + "-S" + sem + sec);

        long id = repo.insertSubject(subjectId, code, name, dept, course, acadYear, sem, sec, facultyUserId, status);
        audit.record(actor, "SUBJECT_CREATED", "SUBJECT", subjectId,
                "Created subject '" + code + "' (" + dept + ", Sem " + sem + ", Sec " + sec + ").");
        return getSubject(String.valueOf(id));
    }

    @Transactional
    public Map<String, Object> updateSubject(CloudUserPrincipal actor, String idOrSubjectId, UpdateSubjectRequest req) {
        Map<String, Object> ex = repo.findSubjectByIdOrCode(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        long id = ((Number) ex.get("id")).longValue();
        String subjectId = AdminRepository.str(ex.get("subject_id"), "");
        String code = (req.subjectCode() != null && !req.subjectCode().isBlank()) ? req.subjectCode().trim().toUpperCase(Locale.ROOT) : AdminRepository.str(ex.get("subject_code"), "");
        String name = (req.subjectName() != null && !req.subjectName().isBlank()) ? req.subjectName().trim() : AdminRepository.str(ex.get("subject_name"), "");
        String dept = (req.department() != null && !req.department().isBlank()) ? requireExistingDepartment(req.department()) : AdminRepository.str(ex.get("department"), "");
        String course = (req.course() != null && !req.course().isBlank()) ? req.course().trim() : AdminRepository.str(ex.get("course"), "B.Tech");
        String acadYear = (req.academicYear() != null && !req.academicYear().isBlank()) ? req.academicYear().trim() : AdminRepository.str(ex.get("academic_year"), "");
        String sem = (req.semester() != null && !req.semester().isBlank()) ? validateSemester(req.semester()) : AdminRepository.str(ex.get("semester"), "1");
        String sec = (req.section() != null && !req.section().isBlank()) ? validateSection(req.section()) : AdminRepository.str(ex.get("section"), "A");
        String status = (req.status() != null && !req.status().isBlank()) ? req.status().trim().toUpperCase(Locale.ROOT) : AdminRepository.str(ex.get("status"), "ACTIVE");
        long facultyUserId = req.facultyUserId() != null ? resolveValidFacultyUserId(req.facultyUserId()) : ((Number) ex.get("faculty_user_id")).longValue();

        if (repo.existsDuplicateSubject(code, dept, sem, sec, id)) {
            throw new CloudApiException(HttpStatus.CONFLICT, "DUPLICATE_SUBJECT", "Another subject with this code exists for the same department, semester, and section.");
        }

        repo.updateSubject(id, code, name, dept, course, acadYear, sem, sec, facultyUserId, status);
        repo.syncSessionSubjectMetadata(subjectId, code, name);
        audit.record(actor, "SUBJECT_UPDATED", "SUBJECT", subjectId,
                "Updated subject '" + code + "' (status=" + status + ").");
        return getSubject(String.valueOf(id));
    }

    @Transactional
    public Map<String, Object> assignFacultyToSubject(CloudUserPrincipal actor, String idOrSubjectId, long facultyUserId) {
        Map<String, Object> ex = repo.findSubjectByIdOrCode(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        long validFacUserId = resolveValidFacultyUserId(facultyUserId);
        if (validFacUserId <= 0) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_FACULTY", "A valid FACULTY user ID is required.");
        }
        long id = ((Number) ex.get("id")).longValue();
        String subjectId = AdminRepository.str(ex.get("subject_id"), "");
        repo.updateSubject(id, AdminRepository.str(ex.get("subject_code"), ""), AdminRepository.str(ex.get("subject_name"), ""),
                AdminRepository.str(ex.get("department"), ""), AdminRepository.str(ex.get("course"), "B.Tech"),
                AdminRepository.str(ex.get("academic_year"), ""), AdminRepository.str(ex.get("semester"), "1"),
                AdminRepository.str(ex.get("section"), "A"), validFacUserId, AdminRepository.str(ex.get("status"), "ACTIVE"));
        audit.record(actor, "FACULTY_ASSIGNED", "SUBJECT", subjectId,
                "Assigned faculty userId=" + validFacUserId + " to subject '" + subjectId + "'.");
        return getSubject(String.valueOf(id));
    }

    @Transactional
    public Map<String, String> deleteSubject(CloudUserPrincipal actor, String idOrSubjectId) {
        Map<String, Object> ex = repo.findSubjectByIdOrCode(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        long id = ((Number) ex.get("id")).longValue();
        String subjectId = AdminRepository.str(ex.get("subject_id"), "");
        long sessions = repo.countSessionsForSubject(subjectId);
        if (sessions > 0) {
            throw new CloudApiException(HttpStatus.CONFLICT, "SUBJECT_HAS_SESSIONS",
                    "Subject cannot be permanently deleted because historical attendance sessions exist. Set status to INACTIVE instead.");
        }
        repo.deleteSubjectAndAssignments(id, subjectId);
        audit.record(actor, "SUBJECT_DELETED", "SUBJECT", subjectId,
                "Deleted unreferenced subject '" + subjectId + "'.");
        return Map.of("message", "Subject removed successfully.");
    }

    public List<Map<String, Object>> listSubjectEnrollments(String idOrSubjectId) {
        Map<String, Object> s = repo.findSubjectByIdOrCode(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        return repo.findSubjectEnrollments(AdminRepository.str(s.get("subject_id"), ""));
    }

    @Transactional
    public Map<String, String> enrollStudent(CloudUserPrincipal actor, String idOrSubjectId, long studentUserId) {
        Map<String, Object> sub = repo.findSubjectByIdOrCode(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        Map<String, Object> u = repo.findUserById(studentUserId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Student account not found."));
        if (!"STUDENT".equalsIgnoreCase(AdminRepository.str(u.get("role"), ""))) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "Only STUDENT accounts can be enrolled in subjects.");
        }
        String subjectId = AdminRepository.str(sub.get("subject_id"), "");
        repo.upsertStudentSubjectAssignment(subjectId, studentUserId);
        audit.record(actor, "STUDENT_ENROLLED", "SUBJECT_ASSIGNMENT", subjectId,
                "Enrolled student userId=" + studentUserId + " in subject '" + subjectId + "'.");
        return Map.of("message", "Student enrolled successfully.");
    }

    @Transactional
    public Map<String, String> unenrollStudent(CloudUserPrincipal actor, String idOrSubjectId, long studentUserId) {
        Map<String, Object> sub = repo.findSubjectByIdOrCode(idOrSubjectId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Subject not found."));
        String subjectId = AdminRepository.str(sub.get("subject_id"), "");
        int removed = repo.removeStudentSubjectAssignment(subjectId, studentUserId);
        if (removed == 0) {
            throw new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Enrollment not found.");
        }
        audit.record(actor, "STUDENT_UNENROLLED", "SUBJECT_ASSIGNMENT", subjectId,
                "Removed student userId=" + studentUserId + " from subject '" + subjectId + "'.");
        return Map.of("message", "Student removed from subject.");
    }

    // ================= USER ACCOUNT LIFECYCLE =================

    public List<Map<String, Object>> listUsers(String role, String status, String search, Integer page, Integer size) {
        int p = PaginationUtils.normalizePage(page);
        int s = PaginationUtils.normalizeSize(size == null ? 50 : size);
        return repo.findUsers(role, status, search, s, PaginationUtils.offset(p, s)).stream().map(u -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.get("id"));
            m.put("email", u.get("email"));
            m.put("name", u.get("name"));
            m.put("role", u.get("role"));
            m.put("accountStatus", u.get("account_status"));
            m.put("mustChangePassword", AdminRepository.toBool(u.get("must_change_password")));
            m.put("createdAt", TimeUtils.toIsoUtc(u.get("created_at")));
            return m;
        }).toList();
    }

    @Transactional
    public Map<String, Object> updateUserStatus(CloudUserPrincipal actor, long userId, String status) {
        String norm = validateStatus(status);
        Map<String, Object> u = repo.findUserById(userId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User account not found."));
        String targetRole = AdminRepository.str(u.get("role"), "").toUpperCase(Locale.ROOT);
        String currentStatus = AdminRepository.str(u.get("account_status"), "ACTIVE").toUpperCase(Locale.ROOT);

        if ("INACTIVE".equals(norm)) {
            if (userId == actor.userId()) {
                throw new CloudApiException(HttpStatus.CONFLICT, "SELF_DEACTIVATION_FORBIDDEN", "Administrators cannot deactivate their own account.");
            }
            if ("ADMIN".equals(targetRole) && "ACTIVE".equals(currentStatus) && repo.countActiveAdmins() <= 1) {
                throw new CloudApiException(HttpStatus.CONFLICT, "LAST_ADMIN_PROTECTED", "Cannot deactivate the last active administrator account.");
            }
        }
        repo.updateUserStatus(userId, norm);
        audit.record(actor, "USER_STATUS_" + norm, "USER", String.valueOf(userId),
                "Updated account status of " + targetRole + " userId=" + userId + " to " + norm + ".");
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", userId);
        out.put("accountStatus", norm);
        out.put("role", targetRole);
        return out;
    }

    @Transactional
    public Map<String, Object> resetUserPassword(CloudUserPrincipal actor, long userId, String newPassword) {
        Map<String, Object> u = repo.findUserById(userId)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User account not found."));
        String newHash = passwordEncoder.encode(newPassword);
        repo.resetUserPassword(userId, newHash);
        // pwdVer claim in JWT changes automatically -> ALL existing sessions invalidated immediately!
        audit.record(actor, "USER_PASSWORD_RESET", "USER", String.valueOf(userId),
                "Administrator reset password for userId=" + userId + " (must_change_password=1).");
        return Map.of(
                "id", userId,
                "mustChangePassword", true,
                "message", "Password reset successfully. Existing sessions invalidated."
        );
    }

    // ================= SYSTEM SETTINGS =================

    public Map<String, Object> getSettings() {
        Map<String, Object> out = new LinkedHashMap<>();
        long maxVersion = 0;
        for (Map<String, Object> row : repo.findAllSettings()) {
            String key = AdminRepository.str(row.get("setting_key"), "");
            String val = AdminRepository.str(row.get("setting_value"), "");
            if ("true".equalsIgnoreCase(val) || "false".equalsIgnoreCase(val)) {
                out.put(key, Boolean.parseBoolean(val));
            } else if ("faceRecognitionThreshold".equals(key)) {
                out.put(key, Double.parseDouble(val));
            } else if ("qrCodeValiditySeconds".equals(key)) {
                int stored = Integer.parseInt(val);
                if (stored != FacultyService.QR_ROTATION_INTERVAL_SECONDS) {
                    out.put("storedQrCodeValiditySeconds", stored);
                }
                out.put(key, FacultyService.QR_ROTATION_INTERVAL_SECONDS);
            } else {
                out.put(key, Integer.parseInt(val));
            }
            if (row.get("version") instanceof Number n) maxVersion = Math.max(maxVersion, n.longValue());
        }
        out.put("qrCodeValiditySeconds", FacultyService.QR_ROTATION_INTERVAL_SECONDS);
        out.put("effectiveQrRotationSeconds", FacultyService.QR_ROTATION_INTERVAL_SECONDS);
        out.put("version", maxVersion);
        return out;
    }

    @Transactional
    public Map<String, Object> updateSettings(CloudUserPrincipal actor, Map<String, Object> incoming) {
        if (incoming == null || incoming.isEmpty()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "EMPTY_SETTINGS", "No settings provided.");
        }
        List<String> changed = new ArrayList<>();
        for (Map.Entry<String, Object> e : incoming.entrySet()) {
            String key = e.getKey();
            if ("version".equals(key)) continue;
            if (!ALLOWED_SETTINGS.contains(key)) {
                throw new CloudApiException(HttpStatus.BAD_REQUEST, "UNKNOWN_SETTING_KEY", "Unsupported setting key: " + key);
            }
            String validatedValue = validateSettingValue(key, e.getValue());
            int updated = repo.updateSetting(key, validatedValue, actor.email());
            if (updated > 0) changed.add(key);
        }
        if (!changed.isEmpty()) {
            audit.record(actor, "SYSTEM_SETTINGS_UPDATED", "SYSTEM_SETTINGS", "global",
                    "Updated settings keys: " + String.join(", ", changed));
        }
        return getSettings();
    }

    // ================= FRAUD MONITORING (READ-ONLY) =================

    public List<Map<String, Object>> listFraudAlerts(String riskLevel, String decision, String department, Integer page, Integer size) {
        int p = PaginationUtils.normalizePage(page);
        int s = PaginationUtils.normalizeSize(size == null ? 50 : size);
        return repo.findFraudAlerts(riskLevel, decision, department, s, PaginationUtils.offset(p, s)).stream()
                .map(this::mapFraud).toList();
    }

    public Map<String, Object> getFraudAlertById(String id) {
        Map<String, Object> r = repo.findFraudAlertById(id)
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Fraud assessment not found."));
        Map<String, Object> dto = mapFraud(r);
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("qrStatus", dto.get("qrStatus"));
        summary.put("faceStatus", dto.get("faceStatus"));
        summary.put("locationStatus", dto.get("locationStatus"));
        summary.put("deviceStatus", dto.get("deviceStatus"));
        dto.put("verificationSummary", summary);

        String assessmentId = String.valueOf(dto.get("assessmentId"));
        dto.put("triggeredRules", repo.findTriggeredRules(assessmentId).stream().map(tr -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ruleCode", tr.get("rule_code"));
            m.put("ruleDescription", tr.get("rule_description"));
            m.put("severity", tr.get("severity"));
            return m;
        }).toList());
        return dto;
    }

    // ================= VALIDATION & MAPPERS =================

    private String validateCollegeEmail(String raw) {
        String norm = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (!COLLEGE_EMAIL.matcher(norm).matches()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "Only college email addresses ending in @college.edu are allowed.");
        }
        return norm;
    }

    private String requireExistingDepartment(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_DEPARTMENT", "Department is required.");
        }
        String trimmed = raw.trim();
        Map<String, Object> dept = repo.findDepartmentByNameOrCode(trimmed)
                .orElseThrow(() -> new CloudApiException(HttpStatus.BAD_REQUEST, "DEPARTMENT_NOT_FOUND", "Specified department does not exist."));
        return AdminRepository.str(dept.get("code"), trimmed);
    }

    private String validateSemester(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (!SEMESTER_PATTERN.matcher(s).matches()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_SEMESTER", "Semester must be a number between 1 and 8.");
        }
        return s;
    }

    private String validateSection(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!SECTION_PATTERN.matcher(s).matches()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_SECTION", "Section must be 1 to 5 alphanumeric characters.");
        }
        return s;
    }

    private String validateStatus(String raw) {
        String s = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(s) && !"INACTIVE".equals(s)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "Status must be ACTIVE or INACTIVE.");
        }
        return s;
    }

    private long resolveValidFacultyUserId(Long candidate) {
        if (candidate == null || candidate == 0L) return 0L;
        Map<String, Object> u = repo.findUserById(candidate)
                .orElseThrow(() -> new CloudApiException(HttpStatus.BAD_REQUEST, "FACULTY_NOT_FOUND", "Assigned faculty user does not exist."));
        if (!"FACULTY".equalsIgnoreCase(AdminRepository.str(u.get("role"), ""))) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_FACULTY_ROLE", "Assigned user must have FACULTY role.");
        }
        return candidate;
    }

    private String validateSettingValue(String key, Object value) {
        if (value == null) throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_SETTING_VALUE", key + " cannot be null.");
        String str = String.valueOf(value).trim();
        try {
            return switch (key) {
                case "geoFencingRadiusMeters" -> {
                    int n = Integer.parseInt(str);
                    if (n < 10 || n > 500) throw new IllegalArgumentException();
                    yield String.valueOf(n);
                }
                case "faceRecognitionThreshold" -> {
                    double d = Double.parseDouble(str);
                    if (d < 0.50 || d > 0.99) throw new IllegalArgumentException();
                    yield String.valueOf(d);
                }
                case "qrCodeValiditySeconds" -> {
                    int n = Integer.parseInt(str);
                    if (n != FacultyService.QR_ROTATION_INTERVAL_SECONDS) {
                        throw new CloudApiException(
                                HttpStatus.BAD_REQUEST,
                                "INVALID_SETTING_VALUE",
                                "Dynamic QR rotation interval is fixed to the authoritative " + FacultyService.QR_ROTATION_INTERVAL_SECONDS + "-second backend policy."
                        );
                    }
                    yield String.valueOf(FacultyService.QR_ROTATION_INTERVAL_SECONDS);
                }
                case "requireDeviceVerification", "allowProxyAppeal", "notifyOnCriticalFraud" -> {
                    if (!"true".equalsIgnoreCase(str) && !"false".equalsIgnoreCase(str)) throw new IllegalArgumentException();
                    yield str.toLowerCase(Locale.ROOT);
                }
                default -> throw new IllegalArgumentException();
            };
        } catch (CloudApiException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_SETTING_VALUE", "Invalid type or out-of-range value for " + key + ".");
        }
    }

    private Map<String, Object> mapDept(Map<String, Object> d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(d.get("id")));
        m.put("name", d.get("name"));
        m.put("code", d.get("code"));
        m.put("createdAt", TimeUtils.toIsoUtc(d.get("created_at")));
        return m;
    }

    private Map<String, Object> mapFaculty(Map<String, Object> f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(f.get("id")));
        m.put("userId", f.get("user_id"));
        m.put("employeeId", f.get("employee_id"));
        m.put("fullName", f.get("full_name"));
        m.put("name", f.get("full_name"));
        m.put("email", f.get("email"));
        m.put("department", f.get("department"));
        m.put("designation", f.get("designation"));
        m.put("phone", f.get("phone") != null ? f.get("phone") : "");
        m.put("status", f.get("status"));
        m.put("assignedSubjectsCount", f.get("assigned_subjects_count") instanceof Number n ? n.intValue() : 0);
        return m;
    }

    private Map<String, Object> mapStudent(Map<String, Object> s, Map<Long, String> faceStatuses, Map<String, String> deviceStatuses) {
        long id = ((Number) s.get("id")).longValue();
        String email = AdminRepository.str(s.get("email"), "").toLowerCase(Locale.ROOT);
        String faceSt = faceStatuses.getOrDefault(id, "PENDING");
        String devSt = deviceStatuses.getOrDefault(email, "PENDING");
        String sem = AdminRepository.str(s.get("academic_year"), "1");

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", String.valueOf(id));
        m.put("userId", s.get("user_id"));
        m.put("studentId", s.get("student_id"));
        m.put("rollNumber", s.get("student_id"));
        m.put("fullName", s.get("full_name"));
        m.put("name", s.get("full_name"));
        m.put("email", s.get("email"));
        m.put("phone", s.get("phone") != null ? s.get("phone") : "");
        m.put("department", s.get("department"));
        m.put("course", s.get("course"));
        m.put("semester", sem);
        m.put("academicYear", sem);
        m.put("section", s.get("section"));
        m.put("status", s.get("status"));
        m.put("enrollmentStatus", s.get("enrollment_status"));
        m.put("faceEnrollmentStatus", faceSt);
        m.put("deviceEnrollmentStatus", devSt);
        m.put("faceRegistered", "COMPLETED".equalsIgnoreCase(faceSt) || "REGISTERED".equalsIgnoreCase(faceSt));
        m.put("deviceRegistered", "COMPLETED".equalsIgnoreCase(devSt));
        return m;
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
        m.put("facultyUserId", s.get("faculty_user_id"));
        m.put("assignedFacultyName", s.get("faculty_name"));
        m.put("facultyName", s.get("faculty_name"));
        m.put("status", s.get("status"));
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
        m.put("facultyName", r.get("faculty_name"));
        m.put("subjectName", r.get("subject_name"));
        m.put("subjectCode", r.get("subject_code"));
        m.put("sessionDate", r.get("session_date"));
        m.put("sessionTime", r.get("session_time"));
        m.put("attendanceStatus", r.get("attendance_status"));
        m.put("fraudStatus", r.get("decision"));
        m.put("decision", r.get("decision"));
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
}
