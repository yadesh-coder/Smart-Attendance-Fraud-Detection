package com.smartattendance.cloud.face;

import com.smartattendance.cloud.security.CloudUserPrincipal;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/student/face")
@PreAuthorize("hasRole('STUDENT')")
public class FaceController {

    private final FaceService service;

    public FaceController(FaceService service) {
        this.service = service;
    }

    @PostMapping(value = "/enroll", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> enrollMultipart(
            @RequestParam(value = "file", required = false) MultipartFile file,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.enrollSingle((CloudUserPrincipal) auth.getPrincipal(), file, null));
    }

    @PostMapping(value = "/enroll", consumes = MediaType.APPLICATION_JSON_VALUE)
    @SuppressWarnings("unchecked")
    public ResponseEntity<Map<String, Object>> enrollJson(
            @RequestBody(required = false) Map<String, Object> body,
            Authentication auth
    ) {
        CloudUserPrincipal actor = (CloudUserPrincipal) auth.getPrincipal();
        if (body != null && body.get("frames") instanceof List<?> rawFrames) {
            return ResponseEntity.ok(service.enrollMulti(actor, (List<String>) rawFrames));
        }
        String frame = firstNonBlank(body, "frameBase64", "frame", "image");
        return ResponseEntity.ok(service.enrollSingle(actor, null, frame));
    }

    @PostMapping(value = "/verify", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> verifyMultipart(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "sessionId", required = false) String sessionId,
            @RequestParam(value = "attemptId", required = false) String attemptId,
            Authentication auth
    ) {
        return ResponseEntity.ok(service.verifyFaceEndpoint((CloudUserPrincipal) auth.getPrincipal(), file, null, sessionId, attemptId));
    }

    @PostMapping(value = "/verify", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> verifyJson(
            @RequestBody(required = false) Map<String, Object> body,
            Authentication auth
    ) {
        String frame = firstNonBlank(body, "frameBase64", "frame", "image");
        String sid = body != null && body.get("sessionId") != null ? String.valueOf(body.get("sessionId")) : null;
        String aid = body != null && body.get("attemptId") != null ? String.valueOf(body.get("attemptId")) : null;
        return ResponseEntity.ok(service.verifyFaceEndpoint((CloudUserPrincipal) auth.getPrincipal(), null, frame, sid, aid));
    }

    private static String firstNonBlank(Map<String, Object> body, String... keys) {
        if (body == null) return null;
        for (String k : keys) {
            Object v = body.get(k);
            if (v != null && !String.valueOf(v).isBlank()) return String.valueOf(v);
        }
        return null;
    }
}
