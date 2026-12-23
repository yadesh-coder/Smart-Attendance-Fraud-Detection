package com.smartattendance.auth.config;

import com.smartattendance.auth.entity.AccountStatus;
import com.smartattendance.auth.entity.UserEntity;
import com.smartattendance.auth.repository.UserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Collections;
import java.util.Optional;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;

    public JwtAuthenticationFilter(JwtTokenProvider tokenProvider, UserRepository userRepository) {
        this.tokenProvider = tokenProvider;
        this.userRepository = userRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        try {
            String jwt = getJwtFromRequest(request);

            if (StringUtils.hasText(jwt) && tokenProvider.validateToken(jwt)) {
                String email = tokenProvider.getEmailFromToken(jwt);
                Optional<UserEntity> userOpt = userRepository.findByEmailIgnoreCase(email);

                if (userOpt.isEmpty() || userOpt.get().getAccountStatus() != AccountStatus.ACTIVE) {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"status\":401,\"message\":\"User account does not exist or is inactive.\"}");
                    return;
                }

                UserEntity user = userOpt.get();
                boolean mustChangePassword = user.isMustChangePassword() || tokenProvider.isMustChangePasswordFromToken(jwt);

                String path = request.getRequestURI();
                if (mustChangePassword && !isAllowedDuringPasswordChange(path)) {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.getWriter().write("{\"status\":403,\"message\":\"Password change required before accessing this resource.\"}");
                    return;
                }

                SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + user.getRole().name());

                UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                        user.getEmail(), null, Collections.singletonList(authority));
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

                SecurityContextHolder.getContext().setAuthentication(authentication);
            }
        } catch (Exception ex) {
            // Unauthenticated context will be handled by SecurityEntryPoint/AccessDeniedHandler
        }

        filterChain.doFilter(request, response);
    }

    private boolean isAllowedDuringPasswordChange(String path) {
        if (path == null) return false;
        return path.equals("/api/auth/me")
                || path.equals("/api/auth/password")
                || path.equals("/api/auth/logout")
                || path.equals("/api/auth/login")
                || path.startsWith("/actuator/");
    }

    private String getJwtFromRequest(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }
}
