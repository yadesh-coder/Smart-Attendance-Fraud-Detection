package com.smartattendance.cloud.faculty;

import com.smartattendance.cloud.faculty.FacultyDtos.*;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/faculty")
@PreAuthorize("hasRole('FACULTY')")
public class FacultyController {

    private final FacultyService service;

    public FacultyController(FacultyService service) {
        this.service = service;
    }

    // ================= PROFILE =================

    @GetMapping("/profile")
    public ResponseEntity<Map<String, Object>> profile(Authentication auth) {
        return ResponseEntity.ok(service.getProfile((CloudUserPrincipal) auth.getPrincipal()));
    }

    @PutMapping("/profile")
    public ResponseEntity<Map<String, Object>> updateProfile(
            @Valid @RequestBody UpdateFacultyProfileRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateProfile((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    // ================= SUBJECTS =================

    @GetMapping("/subjects")
    public ResponseEntity<List<Map<String, Object>>> listSubjects(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String semester,
            @RequestParam(required = false) String section,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.listSubjects((CloudUserPrincipal) auth.getPrincipal(), search, department, semester, section));
    }

    @GetMapping("/subjects/{id}")
    public ResponseEntity<Map<String, Object>> getSubject(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.getSubject((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @GetMapping("/subjects/{id}/students")
    public ResponseEntity<List<Map<String, Object>>> getSubjectStudents(
            @PathVariable String id,
            @RequestParam(defaultValue = "false") boolean includeInactive,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.getSubjectStudents((CloudUserPrincipal) auth.getPrincipal(), id, includeInactive));
    }

    @GetMapping("/subjects/{id}/analytics")
    public ResponseEntity<Map<String, Object>> getSubjectAnalytics(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.getSubjectAnalytics((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    // ================= STUDENT ROSTER =================

    @GetMapping("/students")
    public ResponseEntity<List<Map<String, Object>>> listStudents(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String semester,
            @RequestParam(required = false) String section,
            @RequestParam(defaultValue = "false") boolean includeInactive,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.listAssignedStudents((CloudUserPrincipal) auth.getPrincipal(), search, department, semester, section, includeInactive));
    }

    @GetMapping("/students/{id}")
    public ResponseEntity<Map<String, Object>> getStudent(@PathVariable long id, Authentication auth) {
        return ResponseEntity.ok(service.getAssignedStudent((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @GetMapping("/students/{id}/attendance")
    public ResponseEntity<List<Map<String, Object>>> getStudentHistory(@PathVariable long id, Authentication auth) {
        return ResponseEntity.ok(service.getStudentAttendanceHistory((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    // ================= SESSIONS & QR =================

    @PostMapping("/attendance/sessions")
    public ResponseEntity<Map<String, Object>> createSession(
            @Valid @RequestBody CreateSessionRequest req,
            Authentication auth
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(service.createSession((CloudUserPrincipal) auth.getPrincipal(), req));
    }

    @GetMapping("/attendance/sessions")
    public ResponseEntity<List<Map<String, Object>>> listSessions(Authentication auth) {
        return ResponseEntity.ok(service.listSessions((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/attendance/sessions/{id}")
    public ResponseEntity<Map<String, Object>> getSession(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.getSession((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @PutMapping("/attendance/sessions/{id}")
    public ResponseEntity<Map<String, Object>> updateSession(
            @PathVariable String id,
            @Valid @RequestBody UpdateSessionRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.updateSession((CloudUserPrincipal) auth.getPrincipal(), id, req));
    }

    @PostMapping("/attendance/sessions/{id}/start")
    public ResponseEntity<Map<String, Object>> startSession(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.startSession((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @PostMapping("/attendance/sessions/{id}/rotate-qr")
    public ResponseEntity<Map<String, Object>> rotateQr(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.rotateQr((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @PostMapping("/attendance/sessions/{id}/close")
    public ResponseEntity<Map<String, Object>> closeSession(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.closeSession((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @PostMapping("/attendance/sessions/{id}/cancel")
    public ResponseEntity<Map<String, Object>> cancelSession(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.cancelSession((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @PostMapping("/attendance/sessions/reconcile")
    public ResponseEntity<Map<String, Object>> reconcile(Authentication auth) {
        int marked = service.reconcileExpiredSessionsForFaculty(((CloudUserPrincipal) auth.getPrincipal()).userId());
        return ResponseEntity.ok(Map.of("newlyMarkedAbsentCount", marked));
    }

    // ================= PARTICIPANTS & CORRECTIONS =================

    @GetMapping({"/attendance/sessions/{id}/participants", "/attendance/sessions/{id}/attendance"})
    public ResponseEntity<List<Map<String, Object>>> participants(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.getSessionParticipants((CloudUserPrincipal) auth.getPrincipal(), id));
    }

    @RequestMapping(value = "/attendance/records/{recordId}/correction", method = {RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<Map<String, Object>> correctRecord(
            @PathVariable long recordId,
            @Valid @RequestBody AttendanceCorrectionRequest req,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.correctAttendanceRecord((CloudUserPrincipal) auth.getPrincipal(), recordId, req));
    }

    @GetMapping("/attendance/records/{recordId}/corrections")
    public ResponseEntity<List<Map<String, Object>>> recordCorrections(@PathVariable long recordId, Authentication auth) {
        return ResponseEntity.ok(service.getRecordCorrections((CloudUserPrincipal) auth.getPrincipal(), recordId));
    }

    // ================= HISTORY, REPORTS, ANALYTICS & EXPORT =================

    @GetMapping("/attendance/reports")
    public ResponseEntity<List<Map<String, Object>>> reports(Authentication auth) {
        return ResponseEntity.ok(service.getReports((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/attendance/history")
    public ResponseEntity<List<Map<String, Object>>> history(
            @RequestParam(required = false) String subjectId,
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo,
            @RequestParam(required = false) String department,
            @RequestParam(required = false) String semester,
            @RequestParam(required = false) String section,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") Integer page,
            @RequestParam(defaultValue = "50") Integer size,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.getHistory((CloudUserPrincipal) auth.getPrincipal(),
                subjectId, dateFrom, dateTo, department, semester, section, status, search, page, size));
    }

    @GetMapping("/analytics")
    public ResponseEntity<Map<String, Object>> analytics(Authentication auth) {
        return ResponseEntity.ok(service.getAnalytics((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping(value = "/reports/export", produces = "text/csv")
    public ResponseEntity<String> exportCsv(Authentication auth) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"attendance-reports.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(service.exportReportsCsv((CloudUserPrincipal) auth.getPrincipal()));
    }

    // ================= FRAUD MONITORING (READ-ONLY) =================

    @GetMapping("/fraud-alerts")
    public ResponseEntity<List<Map<String, Object>>> fraudAlerts(Authentication auth) {
        return ResponseEntity.ok(service.getFraudAlerts((CloudUserPrincipal) auth.getPrincipal()));
    }

    @GetMapping("/fraud-alerts/{id}")
    public ResponseEntity<Map<String, Object>> fraudAlertById(@PathVariable String id, Authentication auth) {
        return ResponseEntity.ok(service.getFraudAlertById((CloudUserPrincipal) auth.getPrincipal(), id));
    }
}
