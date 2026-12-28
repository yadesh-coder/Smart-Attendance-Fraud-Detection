package com.smartattendance.cloud.student;

import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.student.StudentDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/student")
@PreAuthorize("hasRole('STUDENT')")
public class StudentController {

    private final StudentService service;

    public StudentController(StudentService service) {
        this.service = service;
    }

    // ================= DASHBOARD & PROFILE =================

    @GetMapping("/dashboard")
    public ResponseEntity<Map<String, Object>> dashboard(Authentication auth) {
        return ResponseEntity.ok(service.getDashboard((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/profile")
    public ResponseEntity<Map<String, Object>> profile(Authentication auth) {
        return ResponseEntity.ok(service.getProfile((CloudUserPrincipal) auth.getPrincipal()));
    }

    @PutMapping("/profile")
    public ResponseEntity<Map<String, Object>> updateProfile(
            @Valid @RequestBody UpdateStudentProfileRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateProfile((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    // ================= ENROLLMENT & READ-ONLY VERIFICATION STATUS =================

    @GetMapping("/enrollment/status")
    public ResponseEntity<Map<String, Object>> enrollmentStatus(Authentication auth) {
        return ResponseEntity.ok(service.getEnrollmentStatus((CloudUserPrincipal) auth.getPrincipal()));
    }

    @PostMapping("/enrollment/start")
    public ResponseEntity<Map<String, Object>> startEnrollment(Authentication auth) {
        return ResponseEntity.ok(service.startEnrollment((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/face/status")
    public ResponseEntity<Map<String, Object>> faceStatus(Authentication auth) {
        return ResponseEntity.ok(service.getFaceStatus((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/device/status")
    public ResponseEntity<Map<String, Object>> deviceStatus(Authentication auth) {
        return ResponseEntity.ok(service.getDeviceStatus((CloudUserPrincipal) auth.getPrincipal()));
    }

    // Direct client submission/extraction of biometric templates & device hashes is forbidden
    @PostMapping("/enrollment/face")
    public ResponseEntity<Map<String, Object>> rejectDirectFaceTemplate() {
        throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                "Direct client submission of biometric face templates is not permitted.");
    }

    @GetMapping("/enrollment/face/stored-template")
    public ResponseEntity<Map<String, Object>> rejectStoredFaceTemplateRead() {
        throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                "Direct client retrieval of biometric face templates is not permitted.");
    }

    @PostMapping("/enrollment/device")
    public ResponseEntity<Map<String, Object>> rejectDirectDeviceHash() {
        throw new CloudApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                "Direct client submission of device fingerprint hashes is not permitted.");
    }

    // ================= SUBJECTS =================

    @GetMapping("/subjects")
    public ResponseEntity<List<Map<String, Object>>> subjects(Authentication auth) {
        return ResponseEntity.ok(service.getSubjects((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/subjects/{id}")
    public ResponseEntity<Map<String, Object>> subjectById(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.getSubjectById((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    // ================= LIVE SESSIONS & SUBMISSIONS =================

    @GetMapping("/attendance/live-sessions")
    public ResponseEntity<List<Map<String, Object>>> liveSessions(Authentication auth) {
        return ResponseEntity.ok(service.getLiveSessions((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/attendance/sessions/by-code/{id}")
    public ResponseEntity<Map<String, Object>> sessionByCode(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.getLiveSessionByCode((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @PostMapping("/attendance/verify-qr")
    public ResponseEntity<Map<String, Object>> verifyQr(
            @Valid @RequestBody VerifyQrRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.verifyQr((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PostMapping("/attendance/verify-code")
    public ResponseEntity<Map<String, Object>> verifyCode(
            @Valid @RequestBody VerifyCodeRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.verifyCode((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @PostMapping("/attendance/evaluate")
    public ResponseEntity<Map<String, Object>> evaluate(
            @RequestBody(required = false) Map<String, Object> body,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.evaluateAttendance((CloudUserPrincipal) auth.getPrincipal(), body));
    }

    @PutMapping("/attendance/location-status")
    public ResponseEntity<Map<String, Object>> updateLocationStatus(
            @RequestBody(required = false) Map<String, Object> body,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.evaluateAttendance((CloudUserPrincipal) auth.getPrincipal(), body));
    }

    // ================= HISTORY, CALENDAR & SUMMARY =================

    @GetMapping("/attendance/history")
    public ResponseEntity<List<Map<String, Object>>> history(
            @RequestParam(required = false) String subjectId,
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "50") Integer size,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.getHistory((CloudUserPrincipal) auth.getPrincipal(),
                subjectId, dateFrom, dateTo, status, search, page, size));
    }

    @GetMapping("/attendance/history/{id}")
    public ResponseEntity<Map<String, Object>> historyById(@PathVariable long id, Authentication auth) {
        return ResponseEntity.ok(service.getHistoryById((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @GetMapping({"/attendance/calendar", "/attendance/summary"})
    public ResponseEntity<Map<String, Object>> calendarAndSummary(Authentication auth) {
        return ResponseEntity.ok(service.getCalendarAndSummary((CloudUserPrincipal) auth.getPrincipal()));
    }
}
