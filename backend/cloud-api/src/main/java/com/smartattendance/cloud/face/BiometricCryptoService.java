package com.smartattendance.cloud.face;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Optional application-layer AES-256-GCM encryption for stored biometric face templates.
 * - Uses unique 12-byte random IV per encryption and 128-bit GCM authentication tag.
 * - Binds ciphertext to studentProfileId via GCM AAD to prevent cross-student template swapping.
 * - Versioned format: "enc:v1:<base64(iv || ciphertext+tag)>".
 * - Validates key length (32 bytes decoded) at startup when configured; never uses hardcoded keys.
 * - Fails closed when decrypting an encrypted record with a missing/wrong key or corrupted tag.
 */
@Component
public class BiometricCryptoService {

    public static final String ENC_PREFIX = "enc:v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RNG = new SecureRandom();

    private final SecretKey key;
    private final boolean requireEncryption;

    @Autowired
    public BiometricCryptoService(
            @Value("${cloud.biometric.encryption-key:}") String base64Key,
            @Value("${cloud.biometric.require-encryption:true}") boolean requireEncryption,
            @Value("${cloud.ml.enabled:false}") boolean mlEnabled
    ) {
        this.requireEncryption = requireEncryption;
        String trimmed = base64Key == null ? "" : base64Key.trim();
        if (trimmed.isEmpty()) {
            if (requireEncryption && mlEnabled) {
                throw new IllegalStateException(
                        "BIOMETRIC_ENCRYPTION_KEY is required when ML biometric operations are enabled and BIOMETRIC_REQUIRE_ENCRYPTION=true."
                );
            }
            this.key = null;
        } else {
            byte[] decoded;
            try {
                decoded = Base64.getDecoder().decode(trimmed);
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("BIOMETRIC_ENCRYPTION_KEY must be valid Base64.");
            }
            if (decoded.length != 32) {
                throw new IllegalStateException("BIOMETRIC_ENCRYPTION_KEY must decode to exactly 32 bytes (AES-256).");
            }
            this.key = new SecretKeySpec(decoded, "AES");
        }
    }

    /** Convenience constructor for isolated unit tests. */
    public BiometricCryptoService(String base64Key) {
        this(base64Key, true, false);
    }

    public boolean isEncryptionEnabled() {
        return key != null;
    }

    public boolean isEncryptionRequired() {
        return requireEncryption;
    }

    public String protect(String plaintextTemplate, long studentProfileId) {
        if (plaintextTemplate == null || plaintextTemplate.isBlank()) {
            throw new IllegalArgumentException("Template cannot be empty.");
        }
        if (key == null) {
            if (requireEncryption) {
                throw new IllegalStateException("Biometric encryption key is not configured; refusing plaintext template write.");
            }
            return plaintextTemplate;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            RNG.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(studentProfileId));
            byte[] ct = cipher.doFinal(plaintextTemplate.getBytes(StandardCharsets.UTF_8));
            ByteBuffer buf = ByteBuffer.allocate(IV_LENGTH + ct.length);
            buf.put(iv).put(ct);
            return ENC_PREFIX + Base64.getEncoder().encodeToString(buf.array());
        } catch (Exception ex) {
            throw new IllegalStateException("Biometric template encryption failed.", ex);
        }
    }

    public String unprotect(String storedValue, long studentProfileId) {
        if (storedValue == null || storedValue.isBlank()) {
            return null;
        }
        if (!storedValue.startsWith(ENC_PREFIX)) {
            return storedValue; // Legacy plaintext JSON template compatibility
        }
        if (key == null) {
            throw new IllegalStateException("Encrypted biometric template cannot be decrypted without BIOMETRIC_ENCRYPTION_KEY.");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(storedValue.substring(ENC_PREFIX.length()));
            if (combined.length <= IV_LENGTH + 16) {
                throw new IllegalStateException("Encrypted biometric template payload is truncated.");
            }
            byte[] iv = new byte[IV_LENGTH];
            System.arraycopy(combined, 0, iv, 0, IV_LENGTH);
            byte[] ct = new byte[combined.length - IV_LENGTH];
            System.arraycopy(combined, IV_LENGTH, ct, 0, ct.length);

            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
            cipher.updateAAD(aad(studentProfileId));
            return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
        } catch (Exception ex) {
            throw new IllegalStateException("Biometric template decryption/authentication failed.", ex);
        }
    }

    private static byte[] aad(long studentProfileId) {
        return ("student_id:" + studentProfileId).getBytes(StandardCharsets.UTF_8);
    }
}
