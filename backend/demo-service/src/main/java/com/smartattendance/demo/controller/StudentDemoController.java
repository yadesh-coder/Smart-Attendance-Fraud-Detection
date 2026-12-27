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
@RequestMapping("/api/student")
@PreAuthorize("hasRole('STUDENT')")
public class StudentDemoController {

    private final DemoQueryService queryService;

    public StudentDemoController(DemoQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/profile")
    public ResponseEntity<Map<String, Object>> profile(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getStudentProfile(p.userId()));
    }

    @GetMapping("/enrollment/status")
    public ResponseEntity<Map<String, Object>> enrollmentStatus(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getStudentEnrollmentStatus(p.userId()));
    }

    @GetMapping("/attendance/live-sessions")
    public ResponseEntity<List<Map<String, Object>>> liveSessions(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getStudentLiveSessions(p.userId()));
    }

    @GetMapping("/attendance/history")
    public ResponseEntity<List<Map<String, Object>>> history(Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(queryService.getStudentAttendanceHistory(p.userId()));
    }

    @GetMapping("/attendance/sessions/by-code/{id}")
    public ResponseEntity<Map<String, Object>> sessionByCode(@PathVariable String id, Authentication auth) {
        DemoUserPrincipal p = (DemoUserPrincipal) auth.getPrincipal();
        return queryService.getStudentLiveSessions(p.userId()).stream()
                .filter(s -> id.equals(String.valueOf(s.get("sessionId"))) || id.equals(String.valueOf(s.get("id"))))
                .findFirst()
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
