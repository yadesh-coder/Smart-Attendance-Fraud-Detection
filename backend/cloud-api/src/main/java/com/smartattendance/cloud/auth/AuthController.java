package com.smartattendance.cloud.auth;

import com.smartattendance.cloud.security.CloudUserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpReq
    ) {
        String clientKey = resolveClientKey(httpReq);
        return ResponseEntity.ok(authService.login(request, clientKey));
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(Authentication auth) {
        CloudUserPrincipal principal = (CloudUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(authService.getCurrentUser(principal));
    }

    @PostMapping("/logout")
    public ResponseEntity<Map<String, String>> logout(Authentication auth) {
        if (auth != null && auth.getPrincipal() instanceof CloudUserPrincipal principal) {
            authService.logout(principal);
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.ok(Map.of("message", "Logged out successfully."));
    }

    @PutMapping("/password")
    public ResponseEntity<Map<String, Object>> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            Authentication auth
    ) {
        CloudUserPrincipal principal = (CloudUserPrincipal) auth.getPrincipal();
        return ResponseEntity.ok(authService.changePassword(principal, request));
    }

    private static String resolveClientKey(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) {
            return fwd.split(",")[0].trim();
        }
        return req.getRemoteAddr() == null ? "unknown" : req.getRemoteAddr();
    }
}
