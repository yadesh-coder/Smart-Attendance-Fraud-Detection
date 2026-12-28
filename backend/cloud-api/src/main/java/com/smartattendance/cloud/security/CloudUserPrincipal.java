package com.smartattendance.cloud.security;

import java.time.Instant;

public record CloudUserPrincipal(
        long userId,
        String email,
        String role,
        String name,
        boolean mustChangePassword,
        String jti,
        Instant expiresAt
) {}
