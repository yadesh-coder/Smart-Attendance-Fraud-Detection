package com.smartattendance.demo.controller;

import com.smartattendance.demo.dto.LoginRequest;
import com.smartattendance.demo.exception.DemoApiException;
import com.smartattendance.demo.security.DemoUserPrincipal;
import com.smartattendance.demo.service.DemoAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final DemoAuthService authService;

    public AuthController(DemoAuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@Valid @RequestBody LoginRequest req, HttpServletRequest httpReq) {
        String forwarded = httpReq.getHeader("X-Forwarded-For");
        String clientIp = (forwarded != null && !forwarded.isBlank())
                ? forwarded.split(",")[0].trim()
                : httpReq.getRemoteAddr();
        return ResponseEntity.ok(authService.login(req.email(), req.password(), clientIp));
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof DemoUserPrincipal p)) {
            throw new DemoApiException(HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required.");
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", p.userId());
        out.put("userId", p.userId());
        out.put("email", p.email());
        out.put("name", p.name());
        out.put("fullName", p.name());
        out.put("role", p.role());
        out.put("mustChangePassword", false);
        out.put("demoReadOnly", true);
        return ResponseEntity.ok(out);
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, Object>> logout() {
        return ResponseEntity.ok(Map.of("message", "Signed out successfully."));
    }
}
