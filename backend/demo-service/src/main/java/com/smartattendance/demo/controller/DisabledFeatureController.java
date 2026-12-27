package com.smartattendance.demo.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Explicitly rejects unsupported live verification, biometric, ML, and write
 * mutation operations with structured machine-readable JSON error codes.
 * Never silently reports success for disabled features.
 */
@RestController
public class DisabledFeatureController {

    private static final String LIVE_DEMO_MSG = "Available during a live demonstration.";

    @RequestMapping(
            value = {
                    "/api/student/face/**",
                    "/api/student/location/**",
                    "/api/student/device/**",
                    "/api/student/enrollment/start",
                    "/api/student/enrollment/face",
                    "/api/student/enrollment/device",
                    "/api/student/attendance/verify-qr",
                    "/api/student/attendance/verify-code",
                    "/api/student/attendance/evaluate",
                    "/api/ml/**"
            },
            method = {RequestMethod.GET, RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE}
    )
    public ResponseEntity<Map<String, Object>> unavailableFeature() {
        return errorResponse(
                HttpStatus.SERVICE_UNAVAILABLE,
                "DEMO_FEATURE_UNAVAILABLE",
                "Live verification, biometric, GPS, device, and ML features are disabled in the cloud demo. " + LIVE_DEMO_MSG
        );
    }

    @RequestMapping(
            value = {
                    "/api/auth/password",
                    "/api/admin/**",
                    "/api/faculty/**",
                    "/api/student/**",
                    "/api/subjects/**",
                    "/api/fraud/**"
            },
            method = {RequestMethod.POST, RequestMethod.PUT, RequestMethod.PATCH, RequestMethod.DELETE}
    )
    public ResponseEntity<Map<String, Object>> readOnlyMutation() {
        return errorResponse(
                HttpStatus.FORBIDDEN,
                "DEMO_READ_ONLY",
                "Cloud demonstration mode is read-only. Modifications are disabled. " + LIVE_DEMO_MSG
        );
    }

    private static ResponseEntity<Map<String, Object>> errorResponse(HttpStatus status, String code, String message) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.value());
        body.put("code", code);
        body.put("demoReadOnly", true);
        body.put("message", message);
        body.put("timestamp", Instant.now().toString());
        return ResponseEntity.status(status).body(body);
    }
}
