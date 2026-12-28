package com.smartattendance.cloud.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

/**
 * Production-scoped JWT issuer and validator.
 * - Requires >= 32 UTF-8 byte JWT_SECRET.
 * - Rejects demo-service issuer/audience values outright.
 * - Embeds a keyed HMAC-SHA256 pwdVer tag (never the raw hash) so changing a
 *   password immediately invalidates all previously issued tokens across restarts.
 */
@Service
public class JwtTokenService {

    private static final Set<String> FORBIDDEN_DEMO_ISSUERS = Set.of("smart-attendance-demo");
    private static final Set<String> FORBIDDEN_DEMO_AUDIENCES = Set.of("smart-attendance-cloud-demo");

    private final SecretKey signingKey;
    private final byte[] secretBytes;
    private final long expirationMs;
    private final String issuer;
    private final String audience;

    public JwtTokenService(
            @Value("${cloud.jwt.secret:}") String secret,
            @Value("${cloud.jwt.expiration-ms:3600000}") long expirationMs,
            @Value("${cloud.jwt.issuer:smart-attendance-prod}") String issuer,
            @Value("${cloud.jwt.audience:smart-attendance-cloud-api}") String audience
    ) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must be set and at least 32 UTF-8 bytes long.");
        }
        String normIssuer = issuer == null ? "" : issuer.trim();
        String normAudience = audience == null ? "" : audience.trim();
        if (normIssuer.isEmpty() || FORBIDDEN_DEMO_ISSUERS.contains(normIssuer)) {
            throw new IllegalStateException("Invalid JWT_ISSUER configuration. Production cannot use demo-service issuer.");
        }
        if (normAudience.isEmpty() || FORBIDDEN_DEMO_AUDIENCES.contains(normAudience)) {
            throw new IllegalStateException("Invalid JWT_AUDIENCE configuration. Production cannot use demo-service audience.");
        }
        this.secretBytes = secret.getBytes(StandardCharsets.UTF_8);
        this.signingKey = Keys.hmacShaKeyFor(this.secretBytes);
        this.expirationMs = expirationMs > 0 ? expirationMs : 3600000L;
        this.issuer = normIssuer;
        this.audience = normAudience;
    }

    public String computePasswordVersion(String passwordHash) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secretBytes, "HmacSHA256"));
            byte[] full = mac.doFinal((passwordHash == null ? "" : passwordHash).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(full, 0, 8); // 16 hex chars, non-reversible
        } catch (Exception ex) {
            throw new IllegalStateException("Unable to compute password version tag.", ex);
        }
    }

    public String generateToken(
            long userId,
            String email,
            String role,
            String name,
            boolean mustChangePassword,
            String passwordHash
    ) {
        Instant now = Instant.now();
        Instant exp = now.plusMillis(expirationMs);
        String jti = UUID.randomUUID().toString();
        String pwdVer = computePasswordVersion(passwordHash);

        return Jwts.builder()
                .id(jti)
                .issuer(issuer)
                .audience().add(audience).and()
                .subject(email)
                .claim("userId", userId)
                .claim("role", role)
                .claim("name", name)
                .claim("mustChangePassword", mustChangePassword)
                .claim("pwdVer", pwdVer)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(signingKey)
                .compact();
    }

    public Claims parseAndValidate(String token) throws JwtException {
        Claims claims = Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(issuer)
                .requireAudience(audience)
                .build()
                .parseSignedClaims(token)
                .getPayload();
        // Double-reject any demo token claims even if someone somehow misconfigured signing keys
        if (Boolean.TRUE.equals(claims.get("demoReadOnly", Boolean.class))) {
            throw new JwtException("Demo tokens are rejected by production cloud-api.");
        }
        return claims;
    }

    public String getIssuer() {
        return issuer;
    }

    public String getAudience() {
        return audience;
    }
}
