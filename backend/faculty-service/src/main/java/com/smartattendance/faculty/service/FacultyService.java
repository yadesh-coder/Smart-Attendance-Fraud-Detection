package com.smartattendance.faculty.service;

import com.smartattendance.faculty.dto.CreateFacultyRequest;
import com.smartattendance.faculty.dto.FacultyResponse;
import com.smartattendance.faculty.dto.UpdateFacultyProfileRequest;
import com.smartattendance.faculty.dto.UpdateFacultyRequest;
import com.smartattendance.faculty.entity.FacultyEntity;
import com.smartattendance.faculty.entity.SubjectEntity;
import com.smartattendance.faculty.exception.FacultyException;
import com.smartattendance.faculty.repository.FacultyRepository;
import com.smartattendance.faculty.repository.StudentSubjectAssignmentRepository;
import com.smartattendance.faculty.repository.SubjectRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class FacultyService {

    private static final Logger log = LoggerFactory.getLogger(FacultyService.class);

    private final FacultyRepository facultyRepository;
    private final SubjectRepository subjectRepository;
    private final StudentSubjectAssignmentRepository studentSubjectAssignmentRepository;
    private final AuthServiceClient authServiceClient;
    private final org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;
    private AdminActivityService adminActivityService;

    @Value("${db.schema.prefix:}")
    private String dbSchemaPrefix = "";

    public FacultyService(FacultyRepository facultyRepository,
                          SubjectRepository subjectRepository,
                          StudentSubjectAssignmentRepository studentSubjectAssignmentRepository,
                          AuthServiceClient authServiceClient,
                          org.springframework.jdbc.core.JdbcTemplate jdbcTemplate) {
        this.facultyRepository = facultyRepository;
        this.subjectRepository = subjectRepository;
        this.studentSubjectAssignmentRepository = studentSubjectAssignmentRepository;
        this.authServiceClient = authServiceClient;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Autowired(required = false)
    public void setAdminActivityService(AdminActivityService adminActivityService) {
        this.adminActivityService = adminActivityService;
    }

    private void recordActivity(String actionType, String entityId, String description) {
        if (adminActivityService != null) {
            adminActivityService.recordCurrentActorActivity(actionType, "FACULTY", entityId, description);
        }
    }

    @Transactional
    public FacultyResponse createFaculty(CreateFacultyRequest request, String bearerToken) {
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new FacultyException("Email is required.", HttpStatus.BAD_REQUEST);
        }
        if (request.getEmployeeId() == null || request.getEmployeeId().isBlank()) {
            throw new FacultyException("Employee ID is required.", HttpStatus.BAD_REQUEST);
        }
        if (request.getFullName() == null || request.getFullName().isBlank()) {
            throw new FacultyException("Full name is required.", HttpStatus.BAD_REQUEST);
        }
        if (request.getPassword() == null || request.getPassword().isBlank()) {
            throw new FacultyException("Initial password is required.", HttpStatus.BAD_REQUEST);
        }

        String email = request.getEmail().trim().toLowerCase();
        if (!java.util.regex.Pattern.matches("^[a-z0-9._%+-]+@college\\.edu$", email)) {
            throw new FacultyException("Only college email addresses ending in @college.edu are allowed.", HttpStatus.BAD_REQUEST);
        }
        String employeeId = request.getEmployeeId().trim().toUpperCase();

        log.info("[FACULTY CREATION TRACE] source=API_ENDPOINT caller=AdminFacultyController endpoint=POST /api/admin/faculty timestamp={} employeeId={} email={}",
                 java.time.LocalDateTime.now(), employeeId, email);

        if (facultyRepository.existsByEmailIgnoreCase(email)) {
            throw new FacultyException("A faculty with this email already exists.", HttpStatus.CONFLICT);
        }
        if (facultyRepository.existsByEmployeeIdIgnoreCase(employeeId)) {
            throw new FacultyException("A faculty with this employee ID already exists.", HttpStatus.CONFLICT);
        }

        // 1. Create auth account in Auth Service via HTTP
        Long userId = authServiceClient.createAuthUser(email, request.getPassword(), request.getFullName(), bearerToken);

        // 2. Create Faculty entity record with compensating rollback if profile save fails
        try {
            FacultyEntity entity = new FacultyEntity(
                    userId,
                    employeeId,
                    request.getFullName(),
                    email,
                    request.getPhone(),
                    request.getDepartment() != null ? request.getDepartment() : "Computer Science & Engineering",
                    request.getDesignation() != null ? request.getDesignation() : "Assistant Professor",
                    "ACTIVE"
            );

            FacultyEntity saved = facultyRepository.save(entity);
            recordActivity("FACULTY_CREATED", String.valueOf(saved.getId()),
                    "Provisioned faculty account '" + saved.getFullName() + "' (" + saved.getEmployeeId() + ").");
            return mapToResponse(saved, 0L);
        } catch (Exception ex) {
            try {
                authServiceClient.deactivateAuthUser(email, bearerToken);
            } catch (Exception ignored) {}
            throw new FacultyException("Failed to save faculty profile: " + ex.getMessage(), HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @Transactional(readOnly = true)
    public List<FacultyResponse> getAllFaculty() {
        Map<Long, Long> subjectCounts = new HashMap<>();
        for (Object[] row : subjectRepository.countActiveSubjectsGroupedByFacultyUserId()) {
            if (row != null && row.length >= 2 && row[0] instanceof Number uid && row[1] instanceof Number cnt) {
                subjectCounts.put(uid.longValue(), cnt.longValue());
            }
        }
        return facultyRepository.findAll().stream()
                .map(f -> mapToResponse(f, f.getUserId() != null ? subjectCounts.getOrDefault(f.getUserId(), 0L) : 0L))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public FacultyResponse getFacultyById(Long id) {
        FacultyEntity entity = facultyRepository.findById(id)
                .orElseThrow(() -> new FacultyException("Faculty record not found for ID: " + id, HttpStatus.NOT_FOUND));
        return mapToResponse(entity, countActiveSubjects(entity.getUserId()));
    }

    @Transactional(readOnly = true)
    public FacultyResponse getFacultyProfile(String email) {
        FacultyEntity entity = facultyRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new FacultyException("Faculty profile not found for email: " + email, HttpStatus.NOT_FOUND));
        return mapToResponse(entity, countActiveSubjects(entity.getUserId()));
    }

    @Transactional
    public FacultyResponse updateOwnProfile(String email, UpdateFacultyProfileRequest request, String bearerToken) {
        if (email == null || email.isBlank()) {
            throw new FacultyException("Authenticated faculty email is required.", HttpStatus.UNAUTHORIZED);
        }
        if (request == null) {
            throw new FacultyException("Profile update payload is required.", HttpStatus.BAD_REQUEST);
        }
        FacultyEntity entity = facultyRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new FacultyException("Faculty profile not found for email: " + email, HttpStatus.NOT_FOUND));

        String newName = request.getFullName() != null ? request.getFullName().trim() : null;
        if (newName == null || newName.isBlank()) {
            throw new FacultyException("Full name is required and cannot be blank.", HttpStatus.BAD_REQUEST);
        }
        if (newName.length() < 2 || newName.length() > 120) {
            throw new FacultyException("Full name must be between 2 and 120 characters.", HttpStatus.BAD_REQUEST);
        }

        String newPhone = request.getPhone() != null ? request.getPhone().trim() : null;
        if (newPhone != null && !newPhone.isEmpty()) {
            if (newPhone.length() > 20 || !newPhone.matches("^[0-9+()\\-\\s]{6,20}$")) {
                throw new FacultyException("Phone number format is invalid.", HttpStatus.BAD_REQUEST);
            }
        }

        boolean nameChanged = !newName.equals(entity.getFullName());
        entity.setFullName(newName);
        if (newPhone != null) {
            entity.setPhone(newPhone);
        }

        FacultyEntity updated = facultyRepository.save(entity);

        if (nameChanged) {
            try {
                authServiceClient.updateAuthUser(updated.getEmail(), updated.getFullName(), bearerToken);
            } catch (Exception ex) {
                log.warn("Failed to sync faculty display name to auth-service for {}: {}", updated.getEmail(), ex.getMessage());
            }
        }

        return mapToResponse(updated, countActiveSubjects(updated.getUserId()));
    }

    @Transactional
    public FacultyResponse updateFaculty(Long id, UpdateFacultyRequest request) {
        FacultyEntity entity = facultyRepository.findById(id)
                .orElseThrow(() -> new FacultyException("Faculty record not found for ID: " + id, HttpStatus.NOT_FOUND));

        String previousStatus = entity.getStatus();
        if (request.getFullName() != null && !request.getFullName().isBlank()) {
            entity.setFullName(request.getFullName().trim());
        }
        if (request.getPhone() != null) {
            entity.setPhone(request.getPhone().trim());
        }
        if (request.getDepartment() != null && !request.getDepartment().isBlank()) {
            entity.setDepartment(request.getDepartment().trim());
        }
        if (request.getDesignation() != null && !request.getDesignation().isBlank()) {
            entity.setDesignation(request.getDesignation().trim());
        }
        if (request.getStatus() != null && !request.getStatus().isBlank()) {
            entity.setStatus(request.getStatus().toUpperCase());
        }

        FacultyEntity updated = facultyRepository.save(entity);

        if (request.getFullName() != null && !request.getFullName().isBlank()) {
            try {
                authServiceClient.updateAuthUser(updated.getEmail(), updated.getFullName(), null);
            } catch (Exception ignored) {}
        }

        boolean statusChanged = previousStatus != null && !previousStatus.equalsIgnoreCase(updated.getStatus());
        if (statusChanged) {
            recordActivity("FACULTY_STATUS_CHANGED", String.valueOf(updated.getId()),
                    "Changed faculty '" + updated.getFullName() + "' status from " + previousStatus + " to " + updated.getStatus() + ".");
        } else {
            recordActivity("FACULTY_UPDATED", String.valueOf(updated.getId()),
                    "Updated faculty profile '" + updated.getFullName() + "' (" + updated.getEmployeeId() + ").");
        }

        return mapToResponse(updated, countActiveSubjects(updated.getUserId()));
    }

    @Transactional
    public void deleteFaculty(Long id, String bearerToken) {
        FacultyEntity entity = facultyRepository.findById(id)
                .orElseThrow(() -> new FacultyException("Faculty record not found for ID: " + id, HttpStatus.NOT_FOUND));

        String email = entity.getEmail();
        Long facultyUserId = entity.getUserId();

        // 1. Find all subjects owned by this faculty
        List<SubjectEntity> subjects = subjectRepository.findByFacultyUserId(facultyUserId);
        for (SubjectEntity s : subjects) {
            String subjectId = s.getSubjectId();

            // a. Delete student-subject assignments for this subject
            try {
                studentSubjectAssignmentRepository.deleteBySubjectId(subjectId);
            } catch (Exception ex) {
                log.warn("Failed to delete assignments for subjectId {}: {}", subjectId, ex.getMessage());
            }

            // b. Clean up attendance sessions and records for this subject/faculty in attendance_db
            String attSchema = (dbSchemaPrefix != null ? dbSchemaPrefix.replaceAll("[^a-zA-Z0-9_]", "") : "") + "attendance_db";
            try {
                jdbcTemplate.update("DELETE FROM " + attSchema + ".attendance_records WHERE session_id IN (SELECT session_id FROM " + attSchema + ".attendance_sessions WHERE subject_id = ? OR faculty_user_id = ?)", subjectId, facultyUserId);
                jdbcTemplate.update("DELETE FROM " + attSchema + ".attendance_verification_attempts WHERE session_id IN (SELECT session_id FROM " + attSchema + ".attendance_sessions WHERE subject_id = ? OR faculty_user_id = ?)", subjectId, facultyUserId);
                jdbcTemplate.update("DELETE FROM " + attSchema + ".attendance_sessions WHERE subject_id = ? OR faculty_user_id = ?", subjectId, facultyUserId);
            } catch (Exception ex) {
                log.warn("Failed to clean up attendance sessions for subjectId {}: {}", subjectId, ex.getMessage());
            }

            // c. Delete the subject entity
            subjectRepository.delete(s);
        }

        // 2. Clean up any remaining sessions in attendance_db associated with facultyUserId
        String attSchema2 = (dbSchemaPrefix != null ? dbSchemaPrefix.replaceAll("[^a-zA-Z0-9_]", "") : "") + "attendance_db";
        try {
            jdbcTemplate.update("DELETE FROM " + attSchema2 + ".attendance_records WHERE session_id IN (SELECT session_id FROM " + attSchema2 + ".attendance_sessions WHERE faculty_user_id = ?)", facultyUserId);
            jdbcTemplate.update("DELETE FROM " + attSchema2 + ".attendance_verification_attempts WHERE session_id IN (SELECT session_id FROM " + attSchema2 + ".attendance_sessions WHERE faculty_user_id = ?)", facultyUserId);
            jdbcTemplate.update("DELETE FROM " + attSchema2 + ".attendance_sessions WHERE faculty_user_id = ?", facultyUserId);
        } catch (Exception ignored) {}

        // 3. Delete faculty profile entity from attendance_faculty_db.faculty
        String deletedName = entity.getFullName();
        String deletedEmployeeId = entity.getEmployeeId();
        facultyRepository.delete(entity);
        recordActivity("FACULTY_DELETED", String.valueOf(id),
                "Removed faculty account '" + deletedName + "' (" + deletedEmployeeId + ").");

        // 4. Delete Auth user record from attendance_auth_db.users
        try {
            authServiceClient.deleteAuthUser(email, bearerToken);
        } catch (Exception ex) {
            log.error("Failed to delete auth user for email {}: {}", email, ex.getMessage());
        }
    }

    private long countActiveSubjects(Long facultyUserId) {
        if (facultyUserId == null) return 0L;
        return subjectRepository.countByFacultyUserIdAndStatusIgnoreCase(facultyUserId, "ACTIVE");
    }

    private FacultyResponse mapToResponse(FacultyEntity entity, long assignedSubjectsCount) {
        return new FacultyResponse(
                entity.getId(),
                entity.getUserId(),
                entity.getEmployeeId(),
                entity.getFullName(),
                entity.getEmail(),
                entity.getPhone(),
                entity.getDepartment(),
                entity.getDesignation(),
                entity.getStatus(),
                assignedSubjectsCount,
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
