package com.cloudlens.backend.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HexFormat;

@Service
public class OtpHashService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_BYTES = 32;
    private static final int SALT_BYTES = 16;

    private final SecretKeySpec hmacKey;
    private final SecureRandom secureRandom = new SecureRandom();

    public OtpHashService(@Value("${cloudlens.otp.hash-secret:}") String otpHashSecret) {
        if (otpHashSecret == null || otpHashSecret.isBlank()) {
            throw new IllegalArgumentException(
                    "OTP hash secret is missing. Please configure 'cloudlens.otp.hash-secret' / OTP_HASH_SECRET."
            );
        }

        byte[] keyBytes = otpHashSecret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException(
                    "OTP hash secret is too weak. It must contain at least 32 bytes (256 bits) of key material, but found "
                            + keyBytes.length + " bytes."
            );
        }

        this.hmacKey = new SecretKeySpec(keyBytes, HMAC_ALGORITHM);
    }

    /**
     * Computes a per-record salted HMAC-SHA256 digest binding salt, normalized email, and six-digit OTP.
     */
    public String hashOtp(String normalizedEmail, String otp) {
        if (normalizedEmail == null || normalizedEmail.isBlank() || otp == null || otp.isBlank()) {
            throw new IllegalArgumentException("Email and OTP must not be blank.");
        }
        byte[] saltBytes = new byte[SALT_BYTES];
        secureRandom.nextBytes(saltBytes);
        String saltHex = HexFormat.of().formatHex(saltBytes);
        byte[] macBytes = computeHmacBytes(saltHex + ":" + normalizedEmail + ":" + otp);
        return saltHex + ":" + HexFormat.of().formatHex(macBytes);
    }

    /**
     * Verifies a candidate OTP in constant time against the stored salted HMAC-SHA256 value.
     */
    public boolean verifyOtp(String normalizedEmail, String candidateOtp, String storedValue) {
        if (normalizedEmail == null || normalizedEmail.isBlank()
                || candidateOtp == null || candidateOtp.isBlank()
                || storedValue == null || !storedValue.contains(":")) {
            return false;
        }
        String[] parts = storedValue.split(":", 2);
        if (parts.length != 2 || parts[0].isBlank() || parts[1].isBlank()) {
            return false;
        }

        byte[] expectedMacBytes;
        try {
            expectedMacBytes = HexFormat.of().parseHex(parts[1]);
        } catch (IllegalArgumentException ex) {
            return false;
        }

        byte[] actualMacBytes = computeHmacBytes(parts[0] + ":" + normalizedEmail + ":" + candidateOtp);
        return MessageDigest.isEqual(actualMacBytes, expectedMacBytes);
    }

    private byte[] computeHmacBytes(String input) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(hmacKey);
            return mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 computation failed", ex);
        }
    }
}
