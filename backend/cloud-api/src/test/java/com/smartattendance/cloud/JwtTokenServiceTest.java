package com.smartattendance.cloud;

import com.smartattendance.cloud.security.JwtTokenService;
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

    private static final String SECRET = "prod-jwt-unit-test-secret-minimum-32-bytes-ok!!";
    private final JwtTokenService svc = new JwtTokenService(SECRET, 3600_000, "smart-attendance-prod", "smart-attendance-cloud-api");

    @Test
    void generatesAndValidatesProductionToken() {
        String token = svc.generateToken(1L, "admin@college.edu", "ADMIN", "Admin", false, "$2a$10$hashA");
        Claims c = svc.parseAndValidate(token);
        assertEquals("admin@college.edu", c.getSubject());
        assertEquals("ADMIN", c.get("role", String.class));
        assertNotNull(c.getId());
        assertNotEquals(svc.computePasswordVersion("$2a$10$hashA"), svc.computePasswordVersion("$2a$10$hashB"));
    }

    @Test
    void rejectsExpiredWrongIssuerWrongAudienceAndDemoTokens() {
        var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();

        String expired = Jwts.builder().id("j1").issuer("smart-attendance-prod").audience().add("smart-attendance-cloud-api").and()
                .subject("a@college.edu").issuedAt(Date.from(now.minusSeconds(120))).expiration(Date.from(now.minusSeconds(60)))
                .signWith(key).compact();
        assertThrows(JwtException.class, () -> svc.parseAndValidate(expired));

        String wrongIss = Jwts.builder().id("j2").issuer("smart-attendance-demo").audience().add("smart-attendance-cloud-api").and()
                .subject("a@college.edu").issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(600)))
                .signWith(key).compact();
        assertThrows(JwtException.class, () -> svc.parseAndValidate(wrongIss));

        String wrongAud = Jwts.builder().id("j3").issuer("smart-attendance-prod").audience().add("smart-attendance-cloud-demo").and()
                .subject("a@college.edu").issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(600)))
                .signWith(key).compact();
        assertThrows(JwtException.class, () -> svc.parseAndValidate(wrongAud));

        String demoFlag = Jwts.builder().id("j4").issuer("smart-attendance-prod").audience().add("smart-attendance-cloud-api").and()
                .subject("a@college.edu").claim("demoReadOnly", true).issuedAt(Date.from(now)).expiration(Date.from(now.plusSeconds(600)))
                .signWith(key).compact();
        assertThrows(JwtException.class, () -> svc.parseAndValidate(demoFlag));
    }
}
