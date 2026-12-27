package com.smartattendance.demo;

import com.smartattendance.demo.security.JwtTokenService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;

class JwtTokenServiceTest {

    private static final String SECRET = "test-demo-jwt-secret-key-at-least-32-bytes-long-001";
    private static final String OTHER_SECRET = "other-original-app-secret-key-at-least-32-bytes-002";

    @Test
    void rejectsShortOrBlankSecret() {
        assertThrows(IllegalStateException.class, () -> new JwtTokenService("", 3600_000, "iss", "aud"));
        assertThrows(IllegalStateException.class, () -> new JwtTokenService("too-short", 3600_000, "iss", "aud"));
    }

    @Test
    void generatesAndValidatesTokenWithIssuerAndAudience() {
        JwtTokenService svc = new JwtTokenService(SECRET, 3600_000, "smart-attendance-demo", "smart-attendance-cloud-demo");
        String tok = svc.generateToken(3L, "student.demo@college.edu", "STUDENT", "Demo Student");
        Claims c = svc.parseAndValidate(tok);
        assertEquals("student.demo@college.edu", c.getSubject());
        assertEquals("STUDENT", c.get("role", String.class));
        assertEquals(3L, c.get("userId", Number.class).longValue());
        assertTrue(c.get("demoReadOnly", Boolean.class));
    }

    @Test
    void rejectsExpiredToken() {
        JwtTokenService svc = new JwtTokenService(SECRET, -5000, "smart-attendance-demo", "smart-attendance-cloud-demo");
        String expired = svc.generateToken(1L, "admin.demo@college.edu", "ADMIN", "Admin");
        assertThrows(JwtException.class, () -> svc.parseAndValidate(expired));
    }

    @Test
    void rejectsTokenWithWrongSecretOrIssuerOrAudience() {
        JwtTokenService svc = new JwtTokenService(SECRET, 3600_000, "smart-attendance-demo", "smart-attendance-cloud-demo");
        String wrongKeyTok = Jwts.builder()
                .issuer("smart-attendance-demo")
                .audience().add("smart-attendance-cloud-demo").and()
                .subject("admin.demo@college.edu")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(OTHER_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertThrows(JwtException.class, () -> svc.parseAndValidate(wrongKeyTok));

        String wrongIssTok = Jwts.builder()
                .issuer("original-auth-service")
                .audience().add("smart-attendance-cloud-demo").and()
                .subject("admin.demo@college.edu")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertThrows(JwtException.class, () -> svc.parseAndValidate(wrongIssTok));

        String wrongAudTok = Jwts.builder()
                .issuer("smart-attendance-demo")
                .audience().add("original-backend").and()
                .subject("admin.demo@college.edu")
                .expiration(Date.from(Instant.now().plusSeconds(60)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        assertThrows(JwtException.class, () -> svc.parseAndValidate(wrongAudTok));
    }
}
