package com.smartattendance.demo.security;

public record DemoUserPrincipal(long userId, String email, String role, String name) {}
