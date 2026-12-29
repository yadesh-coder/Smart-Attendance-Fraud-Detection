package com.smartattendance.cloud.auth;

import com.smartattendance.cloud.exception.CloudApiException;
import org.springframework.http.HttpStatus;

import java.nio.charset.StandardCharsets;

/**
 * Shared password policy for Phase 5I.4 password changes:
 *  - Minimum 8 characters
 *  - Maximum 72 UTF-8 bytes (BCrypt safe limit; also bounded at 128 chars)
 *  - At least one uppercase letter (A-Z)
 *  - At least one digit (0-9)
 *  - At least one special character (non-alphanumeric)
 */
public final class PasswordPolicy {

    public static final int MIN_LENGTH = 8;
    public static final int MAX_BCRYPT_BYTES = 72;

    private PasswordPolicy() {}

    public static void validate(String password) {
        if (password == null || password.isEmpty()) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "New password is required.");
        }
        if (password.length() < MIN_LENGTH) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD",
                    "New password must be at least 8 characters long.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_BCRYPT_BYTES) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD",
                    "New password exceeds the maximum supported length of 72 UTF-8 bytes.");
        }
        boolean hasUpper = false;
        boolean hasDigit = false;
        boolean hasSpecial = false;
        for (int i = 0; i < password.length(); i++) {
            char c = password.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                hasUpper = true;
            } else if (c >= '0' && c <= '9') {
                hasDigit = true;
            } else if (!(c >= 'a' && c <= 'z')) {
                hasSpecial = true;
            }
        }
        if (!hasUpper) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD",
                    "New password must contain at least one uppercase letter (A-Z).");
        }
        if (!hasDigit) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD",
                    "New password must contain at least one number (0-9).");
        }
        if (!hasSpecial) {
            throw new CloudApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD",
                    "New password must contain at least one special character.");
        }
    }
}
