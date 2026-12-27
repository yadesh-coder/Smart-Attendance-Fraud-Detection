package com.smartattendance.demo.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

/**
 * Independent JWT issuer/validator strictly scoped to the cloud demo service.
 * Enforces >=32-byte DEMO_JWT_SECRET, explicit issuer, and explicit audience
 * so demo tokens can never authenticate against the original 11-service stack
 * (and vice versa).
 */
@Service
public class JwtTokenService {

    private final SecretKey signingKey;
    private final long expirationMs;
    private final String issuer;
    private final String audience;

    public JwtTokenService(
            @Value("${demo.jwt.secret:}") String secret,
            @Value("${demo.jwt.expiration-ms:3600000}") long expirationMs,
            @Value("${demo.jwt.issuer:smart-attendance-demo}") String issuer,
            @Value("${demo.jwt.audience:smart-attendance-cloud-demo}") String audience
    ) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException(
                    "DEMO_JWT_SECRET must be set and at least 32 UTF-8 bytes long."
            );
        }
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
        this.issuer = issuer;
        this.audience = audience;
    }

    public String generateToken(long userId, String email, String role, String name) {
        Instant now = Instant.now();
        Instant exp = now.plusMillis(expirationMs);
        return Jwts.builder()
                .issuer(issuer)
                .audience().add(audience).and()
                .subject(email)
                .claim("userId", userId)
                .claim("role", role)
                .claim("name", name)
                .claim("demoReadOnly", true)
                .claim("mustChangePassword", false)
                .issuedAt(Date.from(now))
                .expiration(Date.from(exp))
                .signWith(signingKey)
                .compact();
    }

    public Claims parseAndValidate(String token) throws JwtException {
        return Jwts.parser()
                .verifyWith(signingKey)
                .requireIssuer(issuer)
                .requireAudience(audience)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}
