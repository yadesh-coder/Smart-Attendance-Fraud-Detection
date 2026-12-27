package com.smartattendance.student.controller;

import com.smartattendance.student.dto.StudentResponse;
import com.smartattendance.student.service.StudentService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * Private internal controller for service-to-service eligible student roster lookups.
 * Protected by InternalServiceAuthFilter (X-Service-Auth) and ROLE_INTERNAL_SERVICE.
 * Not routed through the public API Gateway.
 */
@RestController
@RequestMapping("/api/student/internal")
@PreAuthorize("hasRole('INTERNAL_SERVICE')")
public class InternalStudentController {

    private final StudentService studentService;

    public InternalStudentController(StudentService studentService) {
        this.studentService = studentService;
    }

    @GetMapping("/eligible-students")
    public ResponseEntity<List<Map<String, Object>>> getEligibleStudents(
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String semester,
            @RequestParam(required = false) String section,
            @RequestParam(required = false) String studentUserIds) {

        Set<Long> explicitIds = null;
        if (studentUserIds != null && !studentUserIds.isBlank()) {
            explicitIds = new HashSet<>();
            for (String part : studentUserIds.split(",")) {
                String trimmed = part.trim();
                if (!trimmed.isEmpty()) {
                    try {
                        explicitIds.add(Long.parseLong(trimmed));
                    } catch (NumberFormatException ignored) {}
                }
            }
            if (explicitIds.isEmpty()) {
                return ResponseEntity.ok(List.of());
            }
        }

        List<com.smartattendance.student.entity.StudentEntity> students = studentService.getActiveStudentsForEligibility(explicitIds);
        List<Map<String, Object>> result = new ArrayList<>();

        for (com.smartattendance.student.entity.StudentEntity st : students) {
            if (st == null || st.getUserId() == null) {
                continue;
            }

            if (explicitIds == null) {
                String stDept = st.getDepartment() != null ? st.getDepartment().trim() : "";
                String stSem = st.getYear() != null ? st.getYear().trim() : "";
                String stSec = st.getSection() != null ? st.getSection().trim() : "";

                if (!isDepartmentCompatible(department, stDept)
                        || !isSemesterCompatible(semester, stSem)
                        || !isSectionCompatible(section, stSec)) {
                    continue;
                }
            }

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("userId", st.getUserId());
            item.put("studentId", st.getStudentId());
            item.put("department", st.getDepartment());
            item.put("semester", st.getYear());
            item.put("section", st.getSection());
            item.put("status", st.getStatus());
            result.add(item);
        }

        result.sort(Comparator.comparingLong(m -> ((Number) m.get("userId")).longValue()));
        return ResponseEntity.ok(result);
    }

    @PostMapping("/enrollment/face")
    public ResponseEntity<Map<String, Object>> completeFaceEnrollmentInternal(@RequestBody Map<String, String> body) {
        String email = body != null ? body.get("studentEmail") : null;
        String templateReference = body != null ? body.get("templateReference") : null;
        if (email == null || email.isBlank() || templateReference == null || templateReference.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("status", 400, "message", "studentEmail and templateReference are required."));
        }
        studentService.completeFaceStep(email.trim(), templateReference);
        return ResponseEntity.ok(Map.of("status", "COMPLETED", "registered", true));
    }

    @GetMapping("/enrollment/face/stored-template")
    public ResponseEntity<Map<String, Object>> getStoredFaceTemplateInternal(@RequestParam("email") String email) {
        if (email == null || email.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("status", 400, "message", "email parameter is required."));
        }
        Map<String, Object> response = studentService.getStoredFaceTemplate(email.trim());
        return ResponseEntity.ok(response);
    }

    @PostMapping("/enrollment/device")
    public ResponseEntity<Map<String, Object>> completeDeviceEnrollmentInternal(@RequestBody Map<String, String> body) {
        String email = body != null ? body.get("studentEmail") : null;
        String deviceLabel = body != null ? body.get("deviceLabel") : null;
        String deviceFingerprintHash = body != null ? body.get("deviceFingerprintHash") : null;
        if (email == null || email.isBlank() || deviceFingerprintHash == null || deviceFingerprintHash.isBlank()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(Map.of("status", 400, "message", "studentEmail and deviceFingerprintHash are required."));
        }
        studentService.completeDeviceStep(email.trim(), deviceLabel, deviceFingerprintHash);
        return ResponseEntity.ok(Map.of("status", "COMPLETED", "registered", true));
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
        return normalizeDeptCode(s).equals(normalizeDeptCode(st));
    }

    private String normalizeDeptCode(String dept) {
        if (dept.contains("EEE") || dept.contains("ELECTRICAL")) return "EEE";
        if (dept.contains("CSE") || dept.contains("COMPUTER")) return "CSE";
        if (dept.contains("ECE") || dept.contains("ELECTRONICS") || dept.contains("COMMUNICATION")) return "ECE";
        if (dept.contains("MECH") || dept.contains("MECHANICAL")) return "MECH";
        if (dept.contains("CIVIL")) return "CIVIL";
        return dept;
    }
}
