package com.smartattendance.demo.service;

import com.smartattendance.demo.exception.DemoApiException;
import com.smartattendance.demo.repository.DemoReadRepository;
import com.smartattendance.demo.security.JwtTokenService;
import com.smartattendance.demo.security.LoginRateLimiter;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class DemoAuthService {

    private static final Pattern COLLEGE_EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@college\\.edu$", Pattern.CASE_INSENSITIVE);
    private static final String INVALID_CREDS_MSG = "Invalid email or password.";

    private final DemoReadRepository repo;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenService jwtTokenService;
    private final LoginRateLimiter rateLimiter;

    public DemoAuthService(
            DemoReadRepository repo,
            PasswordEncoder passwordEncoder,
            JwtTokenService jwtTokenService,
            LoginRateLimiter rateLimiter
    ) {
        this.repo = repo;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenService = jwtTokenService;
        this.rateLimiter = rateLimiter;
    }

    public Map<String, Object> login(String rawEmail, String rawPassword, String clientKey) {
        String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase();
        String password = rawPassword == null ? "" : rawPassword;

        if (!rateLimiter.allow(clientKey + "|" + email)) {
            throw new DemoApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "RATE_LIMITED",
                    "Too many login attempts. Please wait a few minutes before retrying."
            );
        }

        if (!COLLEGE_EMAIL_PATTERN.matcher(email).matches()) {
            throw new DemoApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", INVALID_CREDS_MSG);
        }

        Map<String, Object> user = repo.findAuthUserByEmail(email)
                .orElseThrow(() -> new DemoApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", INVALID_CREDS_MSG));

        String accountStatus = DemoReadRepository.strVal(user.get("account_status"), "INACTIVE").toUpperCase();
        if (!"ACTIVE".equals(accountStatus)) {
            throw new DemoApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Account is inactive.");
        }

        String hash = DemoReadRepository.strVal(user.get("password_hash"), "");
        if (hash.isEmpty() || !passwordEncoder.matches(password, hash)) {
            throw new DemoApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", INVALID_CREDS_MSG);
        }

        rateLimiter.reset(clientKey + "|" + email);

        long userId = ((Number) user.get("id")).longValue();
        String role = DemoReadRepository.strVal(user.get("role"), "").toUpperCase();
        String name = DemoReadRepository.strVal(user.get("name"), email);
        String token = jwtTokenService.generateToken(userId, email, role, name);

        Map<String, Object> userDto = new LinkedHashMap<>();
        userDto.put("id", userId);
        userDto.put("userId", userId);
        userDto.put("email", email);
        userDto.put("name", name);
        userDto.put("fullName", name);
        userDto.put("role", role);
        userDto.put("mustChangePassword", false);
        userDto.put("demoReadOnly", true);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("accessToken", token);
        res.put("token", token);
        res.put("tokenType", "Bearer");
        res.put("mustChangePassword", false);
        res.put("demoReadOnly", true);
        res.put("user", userDto);
        return res;
    }
}
