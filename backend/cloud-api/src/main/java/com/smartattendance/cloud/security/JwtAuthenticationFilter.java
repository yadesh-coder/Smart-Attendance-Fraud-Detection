package com.smartattendance.cloud.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartattendance.cloud.auth.AuthRepository;
import com.smartattendance.cloud.common.CorrelationIdFilter;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

/**
 * Authenticates Bearer JWTs and validates live database state on every request:
 * 1. Signature, issuer, audience, expiry, and non-demo claim checks.
 * 2. Revocation list check for logged-out jti.
 * 3. Live DB check for account_status == ACTIVE and matching pwdVer (invalidates
 *    all previous tokens immediately on password change or deactivation).
 * 4. Enforces must_change_password=1 so users can access ONLY /api/auth/password,
 *    /api/auth/logout, and /api/auth/me until their password is updated.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Set<String> ALLOWED_ROLES = Set.of("ADMIN", "FACULTY", "STUDENT");
    private static final Set<String> PUBLIC_PATHS = Set.of(
            "/api/health", "/api/ready", "/api/auth/login"
    );
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final JwtTokenService jwtTokenService;
    private final TokenRevocationStore revocationStore;
    private final AuthRepository authRepository;

    public JwtAuthenticationFilter(
            JwtTokenService jwtTokenService,
            TokenRevocationStore revocationStore,
            AuthRepository authRepository
    ) {
        this.jwtTokenService = jwtTokenService;
        this.revocationStore = revocationStore;
        this.authRepository = authRepository;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String path = request.getRequestURI();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod()) || PUBLIC_PATHS.contains(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            filterChain.doFilter(request, response);
            return;
        }

        String token = header.substring(7).trim();
        try {
            Claims claims = jwtTokenService.parseAndValidate(token);
            String jti = claims.getId();
            if (revocationStore.isRevoked(jti)) {
                writeJsonError(response, 401, "TOKEN_REVOKED", "Session has been logged out.");
                return;
            }

            String email = claims.getSubject();
            Number userIdNum = claims.get("userId", Number.class);
            String role = claims.get("role", String.class);
            String pwdVer = claims.get("pwdVer", String.class);
            Date expDate = claims.getExpiration();

            if (email == null || email.isBlank() || userIdNum == null || role == null
                    || !ALLOWED_ROLES.contains(role.toUpperCase()) || pwdVer == null || pwdVer.isBlank()) {
                writeJsonError(response, 401, "INVALID_TOKEN", "Invalid authentication token.");
                return;
            }

            Optional<Map<String, Object>> liveOpt = authRepository.findAuthStateById(userIdNum.longValue());
            if (liveOpt.isEmpty()) {
                writeJsonError(response, 401, "INVALID_TOKEN", "Account no longer exists.");
                return;
            }

            Map<String, Object> live = liveOpt.get();
            String liveStatus = AuthRepository.str(live.get("account_status"), "INACTIVE").toUpperCase();
            if (!"ACTIVE".equals(liveStatus)) {
                writeJsonError(response, 403, "ACCOUNT_DISABLED", "Your account is currently inactive.");
                return;
            }

            String liveHash = AuthRepository.str(live.get("password_hash"), "");
            String expectedPwdVer = jwtTokenService.computePasswordVersion(liveHash);
            if (!expectedPwdVer.equals(pwdVer)) {
                writeJsonError(response, 401, "SESSION_INVALIDATED", "Session invalidated due to password update. Please sign in again.");
                return;
            }

            String liveRole = AuthRepository.str(live.get("role"), "").toUpperCase();
            String liveName = AuthRepository.str(live.get("name"), email);
            boolean mustChange = AuthRepository.bool(live.get("must_change_password"));

            if (!ALLOWED_ROLES.contains(liveRole)) {
                writeJsonError(response, 403, "FORBIDDEN", "Unauthorized account role.");
                return;
            }

            CloudUserPrincipal principal = new CloudUserPrincipal(
                    userIdNum.longValue(),
                    AuthRepository.str(live.get("email"), email),
                    liveRole,
                    liveName,
                    mustChange,
                    jti,
                    expDate != null ? expDate.toInstant() : Instant.now().plusSeconds(3600)
            );

            // Enforce mandatory first-login password change before allowing any non-auth route
            if (mustChange && !isAllowedDuringPasswordChange(request.getMethod(), path)) {
                writeJsonError(
                        response,
                        403,
                        "PASSWORD_CHANGE_REQUIRED",
                        "You must change your initial password before accessing this resource."
                );
                return;
            }

            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + liveRole))
            );
            SecurityContextHolder.getContext().setAuthentication(auth);
        } catch (JwtException | IllegalArgumentException ex) {
            SecurityContextHolder.clearContext();
            writeJsonError(response, 401, "UNAUTHORIZED", "Invalid or expired authentication token.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static boolean isAllowedDuringPasswordChange(String method, String path) {
        if ("PUT".equalsIgnoreCase(method) && "/api/auth/password".equals(path)) return true;
        if ("POST".equalsIgnoreCase(method) && "/api/auth/logout".equals(path)) return true;
        return "GET".equalsIgnoreCase(method) && "/api/auth/me".equals(path);
    }

    private static void writeJsonError(HttpServletResponse res, int status, String code, String message) throws IOException {
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status);
        body.put("code", code);
        body.put("message", message);
        String reqId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (reqId != null && !reqId.isBlank()) {
            body.put("requestId", reqId);
        }
        body.put("timestamp", Instant.now().toString());
        MAPPER.writeValue(res.getOutputStream(), body);
    }
}
