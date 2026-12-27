package com.smartattendance.fraud.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;

    @Autowired(required = false)
    private JdbcTemplate jdbcTemplate;

    @Autowired(required = false)
    private Environment environment;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider) {
        this.tokenProvider = tokenProvider;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path != null && path.equals("/api/fraud/evaluate");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        try {
            String jwt = getJwtFromRequest(request);

            if (StringUtils.hasText(jwt) && tokenProvider.validateToken(jwt)) {
                String email = tokenProvider.getEmailFromToken(jwt);
                String role = tokenProvider.getRoleFromToken(jwt);
                String userId = tokenProvider.getUserIdFromToken(jwt);
                boolean mustChangePassword = tokenProvider.isMustChangePasswordFromToken(jwt);

                boolean isTestProfile = environment != null && environment.acceptsProfiles(Profiles.of("test"));
                if (jdbcTemplate != null && !isTestProfile) {
                    try {
                        String authSchema = (environment != null ? environment.getProperty("db.schema.prefix", "") : "").replaceAll("[^a-zA-Z0-9_]", "") + "attendance_auth_db";
                        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                                "SELECT account_status, must_change_password FROM " + authSchema + ".users WHERE LOWER(email) = LOWER(?) LIMIT 1",
                                email
                        );
                        if (rows.isEmpty() || !"ACTIVE".equalsIgnoreCase(String.valueOf(rows.get(0).get("account_status")))) {
                            writeJsonError(response, HttpServletResponse.SC_UNAUTHORIZED, "User account does not exist or is inactive.");
                            return;
                        }
                        if (isTrueFlag(rows.get(0).get("must_change_password"))) {
                            mustChangePassword = true;
                        }
                    } catch (BadSqlGrammarException ignored) {
                    }
                }

                String path = request.getRequestURI();
                if (mustChangePassword && (path == null || !path.startsWith("/actuator/"))) {
                    writeJsonError(response, HttpServletResponse.SC_FORBIDDEN, "Password change required before accessing this resource.");
                    return;
                }

                SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + role);

                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                        email, null, Collections.singletonList(authority));

                Map<String, Object> detailsMap = new HashMap<>();
                detailsMap.put("userId", userId);
                detailsMap.put("email", email);
                detailsMap.put("role", role);
                authentication.setDetails(detailsMap);

                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        } catch (Exception ex) {
            // Unauthenticated context
        }

        filterChain.doFilter(request, response);
    }

    private boolean isTrueFlag(Object val) {
        if (val instanceof Boolean) return (Boolean) val;
        if (val instanceof Number) return ((Number) val).intValue() != 0;
        if (val instanceof byte[]) {
            byte[] b = (byte[]) val;
            return b.length > 0 && b[0] != 0;
        }
        return false;
    }

    private void writeJsonError(HttpServletResponse response, int status, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"status\":" + status + ",\"message\":\"" + message + "\"}");
    }

    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}
