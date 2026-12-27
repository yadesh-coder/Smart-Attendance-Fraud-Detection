package com.smartattendance.faculty.controller;

import com.smartattendance.faculty.dto.SubjectResponse;
import com.smartattendance.faculty.entity.FacultyEntity;
import com.smartattendance.faculty.repository.FacultyRepository;
import com.smartattendance.faculty.service.SubjectService;
import com.smartattendance.faculty.service.SystemSettingService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Private internal controller for service-to-service subject eligibility and faculty name lookups.
 * Protected by InternalServiceAuthFilter (X-Service-Auth) and ROLE_INTERNAL_SERVICE.
 * Not routed through the public API Gateway.
 */
@RestController
@RequestMapping("/api/faculty/internal")
@PreAuthorize("hasRole('INTERNAL_SERVICE')")
public class InternalSubjectController {

    private final SubjectService subjectService;
    private FacultyRepository facultyRepository;
    private SystemSettingService systemSettingService;

    public InternalSubjectController(SubjectService subjectService) {
        this.subjectService = subjectService;
    }

    @Autowired(required = false)
    public void setFacultyRepository(FacultyRepository facultyRepository) {
        this.facultyRepository = facultyRepository;
    }

    @Autowired(required = false)
    public void setSystemSettingService(SystemSettingService systemSettingService) {
        this.systemSettingService = systemSettingService;
    }

    @GetMapping("/subjects/{subjectId}/eligibility")
    public ResponseEntity<Map<String, Object>> getSubjectEligibility(@PathVariable String subjectId) {
        SubjectResponse subject = subjectService.getSubjectBySubjectId(subjectId);
        List<Long> assignedStudentUserIds = subjectService.getAssignedStudentUserIds(subject.getSubjectId(), null);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("subjectId", subject.getSubjectId());
        body.put("subjectCode", subject.getSubjectCode());
        body.put("subjectName", subject.getSubjectName());
        body.put("department", subject.getDepartment());
        body.put("semester", subject.getSemester());
        body.put("section", subject.getSection());
        body.put("status", subject.getStatus());
        body.put("facultyUserId", subject.getFacultyUserId());
        body.put("assignedStudentUserIds", assignedStudentUserIds != null ? assignedStudentUserIds : List.of());
        return ResponseEntity.ok(body);
    }

    @PostMapping("/faculty/names")
    public ResponseEntity<Map<String, String>> getFacultyNamesByUserIds(@RequestBody(required = false) Map<String, List<Long>> body) {
        Map<String, String> names = new LinkedHashMap<>();
        if (body == null || facultyRepository == null) {
            return ResponseEntity.ok(names);
        }
        List<Long> userIds = body.get("userIds");
        if (userIds == null || userIds.isEmpty()) {
            return ResponseEntity.ok(names);
        }
        Collection<Long> distinctIds = userIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .limit(200)
                .toList();
        if (distinctIds.isEmpty()) {
            return ResponseEntity.ok(names);
        }
        List<FacultyEntity> found = facultyRepository.findByUserIdIn(distinctIds);
        for (FacultyEntity f : found) {
            if (f.getUserId() != null && f.getFullName() != null && !f.getFullName().isBlank()) {
                names.put(String.valueOf(f.getUserId()), f.getFullName().trim());
            }
        }
        return ResponseEntity.ok(names);
    }

    @GetMapping("/settings")
    public ResponseEntity<Map<String, Object>> getSystemSettingsInternal() {
        if (systemSettingService == null) {
            return ResponseEntity.status(503).body(Map.of("message", "System settings service unavailable."));
        }
        return ResponseEntity.ok(systemSettingService.getSettings());
    }
}
