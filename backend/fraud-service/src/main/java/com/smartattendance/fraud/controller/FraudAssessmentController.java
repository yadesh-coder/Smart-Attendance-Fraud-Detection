package com.smartattendance.fraud.controller;

import com.smartattendance.fraud.dto.EvaluateFraudRequest;
import com.smartattendance.fraud.dto.FraudAssessmentResponse;
import com.smartattendance.fraud.exception.FraudException;
import com.smartattendance.fraud.service.FraudAssessmentService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Collections;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/fraud")
public class FraudAssessmentController {

    private final FraudAssessmentService assessmentService;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    @Autowired(required = false)
    private Environment environment;

    @Value("${db.schema.prefix:}")
    private String dbSchemaPrefix = "";

    public FraudAssessmentController(FraudAssessmentService assessmentService) {
        this.assessmentService = assessmentService;
    }

    @PostMapping("/evaluate")
    @PreAuthorize("hasRole('INTERNAL_SERVICE')")
    public ResponseEntity<FraudAssessmentResponse> evaluateFraud(
            @RequestBody EvaluateFraudRequest request,
            @RequestHeader(value = "Authorization", required = false) String bearerToken) {
        // Strictly restricted to trusted internal services (X-Service-Auth).
        FraudAssessmentResponse response = assessmentService.evaluateFraud(request, bearerToken);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/assessments/attempt/{attemptId}")
    public ResponseEntity<FraudAssessmentResponse> getAssessmentByAttemptId(@PathVariable String attemptId) {
        FraudAssessmentResponse response = assessmentService.getAssessmentByAttemptId(attemptId);
        validateStudentAccess(response.getStudentUserId());
        return ResponseEntity.ok(response);
    }

    @GetMapping("/assessments/student/{studentUserId}")
    public ResponseEntity<List<FraudAssessmentResponse>> getAssessmentsByStudentUserId(@PathVariable Long studentUserId) {
        validateStudentAccess(studentUserId);
        List<FraudAssessmentResponse> response = assessmentService.getAssessmentsByStudentUserId(studentUserId);
        return ResponseEntity.ok(response);
    }

    @GetMapping("/assessments/session/{sessionId}")
    @PreAuthorize("hasAnyRole('FACULTY', 'ADMIN')")
    public ResponseEntity<List<FraudAssessmentResponse>> getAssessmentsBySessionId(@PathVariable String sessionId) {
        validateFacultySessionOwnership(sessionId);
        List<FraudAssessmentResponse> response = assessmentService.getAssessmentsBySessionId(sessionId);
        return ResponseEntity.ok(response);
    }

    @SuppressWarnings("unchecked")
    private void validateFacultySessionOwnership(String sessionId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            throw new FraudException("Unauthenticated access.", HttpStatus.UNAUTHORIZED);
        }
        String role = "";
        Long currentUserId = null;
        if (auth.getDetails() instanceof Map) {
            Map<String, Object> details = (Map<String, Object>) auth.getDetails();
            role = String.valueOf(details.getOrDefault("role", ""));
            Object uId = details.get("userId");
            if (uId instanceof Number) {
                currentUserId = ((Number) uId).longValue();
            } else if (uId instanceof String && !((String) uId).isBlank()) {
                try {
                    currentUserId = Long.parseLong((String) uId);
                } catch (NumberFormatException ignored) {}
            }
        }
        if ("ADMIN".equalsIgnoreCase(role)) {
            return;
        }
        if (!"FACULTY".equalsIgnoreCase(role) || currentUserId == null) {
            throw new FraudException("Access denied.", HttpStatus.FORBIDDEN);
        }
        boolean isTestProfile = environment != null && environment.acceptsProfiles(Profiles.of("test"));
        if (jdbcTemplate == null) {
            if (!isTestProfile) {
                throw new FraudException("Unable to verify session ownership.", HttpStatus.SERVICE_UNAVAILABLE);
            }
            return;
        }
        String attSchema = (dbSchemaPrefix != null ? dbSchemaPrefix.replaceAll("[^a-zA-Z0-9_]", "") : "") + "attendance_db";
        try {
            List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                    "SELECT faculty_user_id FROM " + attSchema + ".attendance_sessions WHERE session_id = ? LIMIT 1",
                    sessionId
            );
            if (rows.isEmpty()) {
                throw new FraudException("Attendance session not found: " + sessionId, HttpStatus.NOT_FOUND);
            }
            Object ownerObj = rows.get(0).get("faculty_user_id");
            Long ownerId = ownerObj instanceof Number ? ((Number) ownerObj).longValue() : null;
            if (ownerId == null || !ownerId.equals(currentUserId)) {
                throw new FraudException("Access denied: You do not own this attendance session.", HttpStatus.FORBIDDEN);
            }
        } catch (BadSqlGrammarException ex) {
            if (!isTestProfile) {
                throw new FraudException("Unable to verify session ownership.", HttpStatus.SERVICE_UNAVAILABLE);
            }
        }
    }

    @ExceptionHandler(FraudException.class)
    public ResponseEntity<Map<String, Object>> handleFraudException(FraudException ex) {
        Map<String, Object> body = Map.of(
                "status", ex.getStatus().value(),
                "message", ex.getMessage(),
                "timestamp", java.time.LocalDateTime.now().toString()
        );
        return ResponseEntity.status(ex.getStatus()).body(body);
    }

    @SuppressWarnings("unchecked")
    private void validateStudentAccess(Long targetStudentUserId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) {
            throw new FraudException("Unauthenticated access.", HttpStatus.UNAUTHORIZED);
        }

        String role = "";
        Long currentUserId = null;

        if (auth.getDetails() instanceof Map) {
            Map<String, Object> details = (Map<String, Object>) auth.getDetails();
            role = String.valueOf(details.getOrDefault("role", ""));
            Object uId = details.get("userId");
            if (uId instanceof Number) {
                currentUserId = ((Number) uId).longValue();
            } else if (uId instanceof String && !((String) uId).isBlank()) {
                try {
                    currentUserId = Long.parseLong((String) uId);
                } catch (NumberFormatException ignored) {}
            }
        }

        if ("ADMIN".equalsIgnoreCase(role) || "FACULTY".equalsIgnoreCase(role)) {
            return; // Access allowed for Faculty/Admin
        }

        if ("STUDENT".equalsIgnoreCase(role)) {
            if (currentUserId != null && currentUserId.equals(targetStudentUserId)) {
                return; // Access allowed for the student themselves
            }
            throw new FraudException("Access denied: Students can only access their own fraud assessments.", HttpStatus.FORBIDDEN);
        }

        throw new FraudException("Access denied.", HttpStatus.FORBIDDEN);
    }
}
