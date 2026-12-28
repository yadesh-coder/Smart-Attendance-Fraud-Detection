package com.smartattendance.cloud.admin;

import com.smartattendance.cloud.admin.AdminDtos.*;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
public class AdminController {

    private final AdminService service;

    public AdminController(AdminService service) {
        this.service = service;
    }

    // Public read-only department dropdown list (compatible with departmentService.js)
    @GetMapping("/api/departments")
    public ResponseEntity<List<Map<String, Object>>> publicDepartments() {
        return ResponseEntity.ok(service.listDepartments(null, 0, 100));
    }

    // ================= DASHBOARD & PROFILE =================

    @GetMapping("/api/admin/metrics")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> metrics() {
        return ResponseEntity.ok(service.getMetrics());
    }

    @GetMapping("/api/admin/activities")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> activities(
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "50") Integer size
    ) {
        return ResponseEntity.ok(service.getActivities(page, size));
    }

    @GetMapping("/api/admin/profile")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> profile(Authentication auth) {
        return ResponseEntity.ok(service.getAdminProfile((CloudUserPrincipal) auth.getPrincipal()));
    }

    @PutMapping("/api/admin/profile")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> updateProfile(
            @Valid @RequestBody UpdateAdminProfileRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateAdminProfile((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    // ================= DEPARTMENTS =================

    @GetMapping("/api/admin/departments")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listDepartments(
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "100") Integer size
    ) {
        return ResponseEntity.ok(service.listDepartments(search, page, size));
    }

    @GetMapping("/api/admin/departments/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getDepartment(@PathVariable long id) {
        return ResponseEntity.ok(service.getDepartment(id));
    }

    @PostMapping("/api/admin/departments")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> createDepartment(
            @Valid @RequestBody DepartmentRequest req,
            Authentication auth
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createDepartment((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PutMapping("/api/admin/departments/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> updateDepartment(
            @PathVariable long id,
            @Valid @RequestBody DepartmentRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateDepartment((CloudUserPrincipal) auth.getPrincipal(), id, req));
    }

    @DeleteMapping("/api/admin/departments/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> deleteDepartment(@PathVariable long id, Authentication auth) {
        return ResponseEntity.ok(service.deleteDepartment((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    // ================= FACULTY =================

    @GetMapping("/api/admin/faculty")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listFaculty(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "100") Integer size
    ) {
        return ResponseEntity.ok(service.listFaculty(search, department, status, page, size));
    }

    @GetMapping("/api/admin/faculty/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getFaculty(@PathVariable long id) {
        return ResponseEntity.ok(service.getFaculty(id));
    }

    @PostMapping("/api/admin/faculty")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> createFaculty(
            @Valid @RequestBody CreateFacultyRequest req,
            Authentication auth
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createFaculty((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PutMapping("/api/admin/faculty/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> updateFaculty(
            @PathVariable long id,
            @Valid @RequestBody UpdateFacultyRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateFaculty((CloudUserPrincipal) auth.getPrincipal(), id, req));
    }

    @PutMapping("/api/admin/faculty/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> setFacultyStatus(
            @PathVariable long id,
            @Valid @RequestBody UpdateUserStatusRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.setFacultyStatus((CloudUserPrincipal) auth.getPrincipal(), id, req.status()));
    }

    @DeleteMapping("/api/admin/faculty/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> deleteFaculty(@PathVariable long id, Authentication auth) {
        return ResponseEntity.ok(service.deleteFaculty((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    // ================= STUDENTS =================

    @GetMapping("/api/admin/students")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listStudents(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String semester,
            @RequestParam(required = false) String section,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "100") Integer size
    ) {
        return ResponseEntity.ok(service.listStudents(search, department, semester, section, status, page, size));
    }

    @GetMapping("/api/admin/students/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getStudent(@PathVariable long id) {
        return ResponseEntity.ok(service.getStudent(id));
    }

    @PostMapping("/api/admin/students")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> createStudent(
            @Valid @RequestBody CreateStudentRequest req,
            Authentication auth
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createStudent((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PutMapping("/api/admin/students/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> updateStudent(
            @PathVariable long id,
            @Valid @RequestBody UpdateStudentRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateStudent((CloudUserPrincipal) auth.getPrincipal(), id, req));
    }

    @PutMapping("/api/admin/students/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> setStudentStatus(
            @PathVariable long id,
            @Valid @RequestBody UpdateUserStatusRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.setStudentStatus((CloudUserPrincipal) auth.getPrincipal(), id, req.status()));
    }

    @DeleteMapping("/api/admin/students/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> deleteStudent(@PathVariable long id, Authentication auth) {
        return ResponseEntity.ok(service.deleteStudent((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    // ================= SUBJECTS & ASSIGNMENTS =================

    @GetMapping("/api/admin/subjects")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listSubjects(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String semester,
            @RequestParam(required = false) String section,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "100") Integer size
    ) {
        return ResponseEntity.ok(service.listSubjects(search, department, semester, section, status, page, size));
    }

    @GetMapping("/api/admin/subjects/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getSubject(@PathVariable String id) {
        return ResponseEntity.ok(service.getSubject(id));
    }

    @PostMapping("/api/admin/subjects")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> createSubject(
            @Valid @RequestBody CreateSubjectRequest req,
            Authentication auth
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createSubject((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PutMapping("/api/admin/subjects/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> updateSubject(
            @PathVariable String id,
            @Valid @RequestBody UpdateSubjectRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateSubject((CloudUserPrincipal) auth.getPrincipal(), id, req));
    }

    @PutMapping("/api/admin/subjects/{id}/faculty")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> assignFaculty(
            @PathVariable String id,
            @Valid @RequestBody AssignFacultyRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.assignFacultyToSubject((CloudUserPrincipal) auth.getPrincipal(), id, req.facultyUserId()));
    }

    @DeleteMapping("/api/admin/subjects/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> deleteSubject(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.deleteSubject((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @GetMapping("/api/admin/subjects/{id}/students")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listSubjectEnrollments(@PathVariable String id) {
        return ResponseEntity.ok(service.listSubjectEnrollments(id));
    }

    @PostMapping("/api/admin/subjects/{id}/students")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> enrollStudent(
            @PathVariable String id,
            @Valid @RequestBody EnrollStudentRequest req,
            Authentication auth
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.enrollStudent((CloudUserPrincipal) auth.getPrincipal(), id, req.studentUserId()));
    }

    @DeleteMapping("/api/admin/subjects/{id}/students/{studentUserId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, String>> unenrollStudent(
            @PathVariable String id,
            @PathVariable long studentUserId,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.unenrollStudent((CloudUserPrincipal) auth.getPrincipal(), id, studentUserId));
    }

    // ================= USERS LIFECYCLE =================

    @GetMapping("/api/admin/users")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listUsers(
            @RequestParam(required = false) String role,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "50") Integer size
    ) {
        return ResponseEntity.ok(service.listUsers(role, status, search, page, size));
    }

    @PutMapping("/api/admin/users/{userId}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> updateUserStatus(
            @PathVariable long userId,
            @Valid @RequestBody UpdateUserStatusRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateUserStatus((CloudUserPrincipal) auth.getPrincipal(), userId, req.status()));
    }

    @PostMapping("/api/admin/users/{userId}/reset-password")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> resetUserPassword(
            @PathVariable long userId,
            @Valid @RequestBody ResetPasswordRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.resetUserPassword((CloudUserPrincipal) auth.getPrincipal(), userId, req.newPassword()));
    }

    // ================= SYSTEM SETTINGS =================

    @GetMapping("/api/admin/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getSettings() {
        return ResponseEntity.ok(service.getSettings());
    }

    @PutMapping("/api/admin/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> updateSettings(
            @RequestBody Map<String, Object> body,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateSettings((CloudUserPrincipal) auth.getPrincipal(), body));
    }

    // ================= FRAUD MONITORING (READ-ONLY) =================

    @GetMapping("/api/admin/fraud")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> listFraudAlerts(
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) String decision,
            @RequestParam(required = false) String department,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "50") Integer size
    ) {
        return ResponseEntity.ok(service.listFraudAlerts(riskLevel, decision, department, page, size));
    }

    @GetMapping("/api/admin/fraud/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getFraudAlert(@PathVariable String id) {
        return ResponseEntity.ok(service.getFraudAlertById(id));
    }
}
