package com.smartattendance.cloud.auth;

import com.smartattendance.cloud.audit.AuditLogService;
import com.smartattendance.cloud.exception.CloudApiException;
import com.smartattendance.cloud.security.CloudUserPrincipal;
import com.smartattendance.cloud.security.JwtTokenService;
import com.smartattendance.cloud.security.LoginRateLimiter;
import com.smartattendance.cloud.security.TokenRevocationStore;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class AuthService {

    private static final Pattern COLLEGE_EMAIL = Pattern.compile("^[a-z0-9._%+-]+@college\\.edu$");
    private static final String INVALID_CREDS = "Invalid email or password.";

    private final AuthRepository repo;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final LoginRateLimiter rateLimiter;
    private final TokenRevocationStore revocationStore;
    private final AuditLogService auditLogService;

    public AuthService(
            AuthRepository repo,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService,
            LoginRateLimiter rateLimiter,
            TokenRevocationStore revocationStore,
            AuditLogService auditLogService
    ) {
        this.repo = repo;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.rateLimiter = rateLimiter;
        this.revocationStore = revocationStore;
        this.auditLogService = auditLogService;
    }

    public Map<String, Object> login(LoginRequest request, String clientKey) {
        String email = request.email() == null ? "" : request.email().trim().toLowerCase(Locale.ROOT);
        String password = request.password() == null ? "" : request.password();
        String rateKey = clientKey + "|" + email;

        if (!rateLimiter.allow(rateKey)) {
            throw new CloudApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMITED",
                    "Too many login attempts. Please wait a few minutes before retrying."
            );
        }

        if (!COLLEGE_EMAIL.matcher(email).matches()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_EMAIL", "Only college email addresses ending in @college.edu are allowed.");
        }

        Map<String, Object> user = repo.findByEmail(email)
                .orElseThrow(() -> new CloudApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", INVALID_CREDS));

        String hash = AuthRepository.str(user.get("password_hash"), "");
        if (hash.isEmpty() || !passwordEncoder.matches(password, hash)) {
            throw new CloudApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", INVALID_CREDS);
        }

        String status = AuthRepository.str(user.get("account_status"), "INACTIVE").toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(status)) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Your account is currently inactive. Please contact administration.");
        }

        rateLimiter.reset(rateKey);

        long userId = ((Number) user.get("id")).longValue();
        String role = AuthRepository.str(user.get("role"), "").toUpperCase(Locale.ROOT);
        String name = AuthRepository.str(user.get("name"), email);
        boolean mustChange = AuthRepository.bool(user.get("must_change_password"));
        String token = jwtTokenService.generateToken(userId, email, role, name, mustChange, hash);

        Map<String, Object> userDto = buildUserDto(userId, email, name, role, mustChange);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("accessToken", token);
        res.put("token", token);
        res.put("tokenType", "Bearer");
        res.put("mustChangePassword", mustChange);
        res.put("user", userDto);
        return res;
    }

    public Map<String, Object> getCurrentUser(CloudUserPrincipal principal) {
        Map<String, Object> user = repo.findAuthStateById(principal.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User account not found."));
        String status = AuthRepository.str(user.get("account_status"), "INACTIVE").toUpperCase(Locale.ROOT);
        if (!"ACTIVE".equals(status)) {
            throw new CloudApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "User account is inactive.");
        }
        return buildUserDto(
                principal.userId(),
                AuthRepository.str(user.get("email"), principal.email()),
                AuthRepository.str(user.get("name"), principal.name()),
                AuthRepository.str(user.get("role"), principal.role()).toUpperCase(Locale.ROOT),
                AuthRepository.bool(user.get("must_change_password"))
        );
    }

    public void logout(CloudUserPrincipal principal) {
        if (principal != null && principal.jti() != null) {
            revocationStore.revoke(principal.jti(), principal.expiresAt(), principal.userId());
        }
    }

    @Transactional
    public Map<String, Object> changePassword(CloudUserPrincipal principal, ChangePasswordRequest request) {
        PasswordPolicy.validate(request.newPassword());
        if (request.currentPassword().equals(request.newPassword())) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "SAME_PASSWORD", "New password must differ from current password.");
        }

        Map<String, Object> user = repo.findAuthStateById(principal.userId())
                .orElseThrow(() -> new CloudApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "User account not found."));

        String existingHash = AuthRepository.str(user.get("password_hash"), "");
        if (existingHash.isEmpty() || !passwordEncoder.matches(request.currentPassword(), existingHash)) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INCORRECT_PASSWORD", "Incorrect current password.");
        }

        String newHash = passwordEncoder.encode(request.newPassword());
        repo.updatePasswordAndClearFlag(principal.userId(), newHash);

        // Append-only audit log entry within the same transaction (never logs passwords/hashes)
        auditLogService.record(
                principal,
                "PASSWORD_CHANGED",
                "USER",
                String.valueOf(principal.userId()),
                "User changed account password and invalidated prior sessions."
        );

        // Revoke current token jti as well (all prior tokens also fail live pwdVer check)
        revocationStore.revoke(principal.jti(), principal.expiresAt(), principal.userId());

        String freshToken = jwtTokenService.generateToken(
                principal.userId(),
                principal.email(),
                principal.role(),
                principal.name(),
                false,
                newHash
        );

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("message", "Password changed successfully.");
        res.put("accessToken", freshToken);
        res.put("token", freshToken);
        res.put("tokenType", "Bearer");
        res.put("mustChangePassword", false);
        return res;
    }

    private Map<String, Object> buildUserDto(long userId, String email, String name, String role, boolean mustChange) {
        String department = "ADMIN".equals(role) ? null : repo.findDepartmentForUser(role, email);
        boolean setupComplete = !"STUDENT".equals(role) || repo.isStudentSetupComplete(email);

        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("id", userId);
        dto.put("userId", userId);
        dto.put("email", email);
        dto.put("name", name);
        dto.put("fullName", name);
        dto.put("role", role);
        dto.put("department", department);
        dto.put("isFirstTimeSetupComplete", setupComplete);
        dto.put("mustChangePassword", mustChange);
        return dto;
    }
}
