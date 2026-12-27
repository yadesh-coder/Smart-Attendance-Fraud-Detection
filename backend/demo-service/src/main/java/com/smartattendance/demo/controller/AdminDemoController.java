package com.smartattendance.demo.controller;

import com.smartattendance.demo.security.DemoUserPrincipal;
import com.smartattendance.demo.service.DemoQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
public class AdminDemoController {

    private final DemoQueryService queryService;

    public AdminDemoController(DemoQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/api/departments")
    public ResponseEntity<List<Map<String, Object>>> publicDepartments() {
        return ResponseEntity.ok(queryService.getDepartments());
    }

    @GetMapping("/api/admin/metrics")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> metrics() {
        return ResponseEntity.ok(queryService.getAdminMetrics());
    }

    @GetMapping("/api/admin/activities")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> activities(@RequestParam(defaultValue = "50") int size) {
        return ResponseEntity.ok(queryService.getAdminActivities(size));
    }

    @GetMapping("/api/admin/faculty")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> faculty() {
        return ResponseEntity.ok(queryService.getAllFaculty());
    }

    @GetMapping("/api/admin/faculty/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> facultyById(@PathVariable long id) {
        return ResponseEntity.ok(queryService.getFacultyByIdAdmin(id));
    }

    @GetMapping("/api/admin/students")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> students() {
        return ResponseEntity.ok(queryService.getAllStudentsAdmin());
    }

    @GetMapping("/api/admin/students/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> studentById(@PathVariable long id) {
        return ResponseEntity.ok(queryService.getStudentByIdAdmin(id));
    }

    @GetMapping("/api/admin/subjects")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> subjects() {
        return ResponseEntity.ok(queryService.getAllSubjectsAdmin());
    }

    @GetMapping("/api/admin/subjects/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> subjectById(@PathVariable long id) {
        return ResponseEntity.ok(queryService.getSubjectByIdAdmin(id));
    }

    @GetMapping("/api/admin/departments")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> adminDepartments() {
        return ResponseEntity.ok(queryService.getDepartments());
    }

    @GetMapping("/api/admin/settings")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> settings() {
        return ResponseEntity.ok(queryService.getSystemSettings());
    }

    @GetMapping("/api/admin/profile")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> profile(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", p.userId());
        out.put("name", p.name());
        out.put("fullName", p.name());
        out.put("email", p.email());
        out.put("role", p.role());
        out.put("demoReadOnly", true);
        return ResponseEntity.ok(out);
    }

    @GetMapping("/api/admin/fraud")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> adminFraud() {
        return ResponseEntity.ok(queryService.getFraudAlerts(null));
    }

    @GetMapping("/api/admin/fraud/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> adminFraudById(@PathVariable String id) {
        return ResponseEntity.ok(queryService.getFraudAlertById(id, null));
    }

    @GetMapping("/api/fraud/alerts")
    @PreAuthorize("hasAnyRole('FACULTY', 'ADMIN')")
    public ResponseEntity<List<Map<String, Object>>> fraudAlerts(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        Long scope = "FACULTY".equals(p.role()) ? p.userId() : null;
        return ResponseEntity.ok(queryService.getFraudAlerts(scope));
    }

    @GetMapping("/api/fraud/alerts/{id}")
    @PreAuthorize("hasAnyRole('FACULTY', 'ADMIN')")
    public ResponseEntity<Map<String, Object>> fraudAlertById(@PathVariable String id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        Long scope = "FACULTY".equals(p.role()) ? p.userId() : null;
        return ResponseEntity.ok(queryService.getFraudAlertById(id, scope));
    }
}
