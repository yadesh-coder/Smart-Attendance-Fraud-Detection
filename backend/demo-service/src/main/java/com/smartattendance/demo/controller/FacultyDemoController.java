package com.smartattendance.demo.controller;

import com.smartattendance.demo.security.DemoUserPrincipal;
import com.smartattendance.demo.service.DemoQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/faculty")
@PreAuthorize("hasRole('FACULTY')")
public class FacultyDemoController {

    private final DemoQueryService queryService;

    public FacultyDemoController(DemoQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/profile")
    public ResponseEntity<Map<String, Object>> profile(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultyProfile(p.userId()));
    }

    @GetMapping("/subjects")
    public ResponseEntity<List<Map<String, Object>>> subjects(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultySubjects(p.userId()));
    }

    @GetMapping("/subjects/{id}")
    public ResponseEntity<Map<String, Object>> subjectById(@PathVariable long id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultySubjectById(p.userId(), id));
    }

    @GetMapping("/students")
    public ResponseEntity<List<Map<String, Object>>> students(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultyStudents(p.userId()));
    }

    @GetMapping("/students/{id}")
    public ResponseEntity<Map<String, Object>> studentById(@PathVariable long id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultyStudentById(p.userId(), id));
    }

    @GetMapping("/attendance/sessions")
    public ResponseEntity<List<Map<String, Object>>> sessions(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultySessions(p.userId()));
    }

    @GetMapping("/attendance/sessions/{id}")
    public ResponseEntity<Map<String, Object>> sessionById(@PathVariable String id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultySessionById(p.userId(), id));
    }

    @GetMapping("/attendance/sessions/{id}/participants")
    public ResponseEntity<List<Map<String, Object>>> participants(@PathVariable String id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultySessionParticipants(p.userId(), id));
    }

    @GetMapping("/attendance/sessions/{id}/attendance")
    public ResponseEntity<List<Map<String, Object>>> sessionAttendance(@PathVariable String id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultySessionParticipants(p.userId(), id));
    }

    @GetMapping("/attendance/reports")
    public ResponseEntity<List<Map<String, Object>>> reports(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultyAttendanceReports(p.userId()));
    }

    @GetMapping("/analytics")
    public ResponseEntity<Map<String, Object>> analytics(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFacultyAnalytics(p.userId()));
    }

    @GetMapping("/fraud-alerts")
    public ResponseEntity<List<Map<String, Object>>> fraudAlerts(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFraudAlerts(p.userId()));
    }

    @GetMapping("/fraud-alerts/{id}")
    public ResponseEntity<Map<String, Object>> fraudAlertById(@PathVariable String id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getFraudAlertById(id, p.userId()));
    }
}
