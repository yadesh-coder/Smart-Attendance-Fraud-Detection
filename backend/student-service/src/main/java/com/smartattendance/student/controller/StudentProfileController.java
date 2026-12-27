package com.smartattendance.student.controller;

import com.smartattendance.student.dto.EnrollmentStatusResponse;
import com.smartattendance.student.dto.StudentResponse;
import com.smartattendance.student.service.StudentService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/student")
@PreAuthorize("hasRole('STUDENT')")
public class StudentProfileController {

    private final StudentService studentService;

    public StudentProfileController(StudentService studentService) {
        this.studentService = studentService;
    }

    @GetMapping("/profile")
    public ResponseEntity<StudentResponse> getProfile() {
        String email = getAuthenticatedEmail();
        StudentResponse profile = studentService.getStudentProfile(email);
        return ResponseEntity.ok(profile);
    }

    @PostMapping("/enrollment/start")
    public ResponseEntity<EnrollmentStatusResponse> startEnrollment() {
        String email = getAuthenticatedEmail();
        EnrollmentStatusResponse status = studentService.startEnrollment(email);
        return ResponseEntity.ok(status);
    }

    @GetMapping("/enrollment/status")
    public ResponseEntity<EnrollmentStatusResponse> getEnrollmentStatus() {
        String email = getAuthenticatedEmail();
        EnrollmentStatusResponse status = studentService.getEnrollmentStatus(email);
        return ResponseEntity.ok(status);
    }

    @PostMapping("/enrollment/face")
    public ResponseEntity<Map<String, Object>> completeFaceStep(@RequestBody(required = false) Map<String, String> body) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "status", 403,
                "message", "Direct client submission of biometric face templates is not permitted. Use Face Service."
        ));
    }

    @GetMapping("/enrollment/face/stored-template")
    public ResponseEntity<Map<String, Object>> getStoredFaceTemplate() {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "status", 403,
                "message", "Direct client retrieval of raw biometric face templates is not permitted."
        ));
    }

    @PostMapping("/enrollment/device")
    public ResponseEntity<Map<String, Object>> completeDeviceStep(@RequestBody(required = false) Map<String, String> body) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of(
                "status", 403,
                "message", "Direct client submission of device fingerprint hashes is not permitted. Use Device Service."
        ));
    }

    private String getAuthenticatedEmail() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
            throw new com.smartattendance.student.exception.StudentException("Authentication token is missing or invalid.", HttpStatus.UNAUTHORIZED);
        }
        return (String) authentication.getPrincipal();
    }
}
