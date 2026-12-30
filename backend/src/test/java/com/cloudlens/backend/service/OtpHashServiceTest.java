package com.cloudlens.backend.service;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class OtpHashServiceTest {

    private static final String SECRET_A = "test-otp-hash-secret-a-minimum-32-bytes-long-001";
    private static final String SECRET_B = "test-otp-hash-secret-b-minimum-32-bytes-long-002";

    @Test
    void testMissingOrWeakSecretFailsStartupValidation() {
        assertThrows(IllegalArgumentException.class, () -> new OtpHashService(null));
        assertThrows(IllegalArgumentException.class, () -> new OtpHashService("   "));
        assertThrows(IllegalArgumentException.class, () -> new OtpHashService("too-short-secret"));
    }

    @Test
    void testCorrectAndIncorrectOtpVerification() {
        OtpHashService service = new OtpHashService(SECRET_A);
        String hash = service.hashOtp("alice@example.com", "004819");

        assertTrue(hash.contains(":"));
        assertFalse(hash.contains("004819"));
        assertTrue(service.verifyOtp("alice@example.com", "004819", hash));
        assertFalse(service.verifyOtp("alice@example.com", "004818", hash));
        assertFalse(service.verifyOtp("bob@example.com", "004819", hash));
    }

    @Test
    void testDifferentSecretCannotVerifyHash() {
        OtpHashService serviceA = new OtpHashService(SECRET_A);
        OtpHashService serviceB = new OtpHashService(SECRET_B);

        String hash = serviceA.hashOtp("alice@example.com", "123456");

        assertTrue(serviceA.verifyOtp("alice@example.com", "123456", hash));
        assertFalse(serviceB.verifyOtp("alice@example.com", "123456", hash));
    }

    @Test
    void testPerRecordSaltProducesUniqueHashesAndIsBoundToMac() {
        OtpHashService service = new OtpHashService(SECRET_A);
        String hash1 = service.hashOtp("alice@example.com", "123456");
        String hash2 = service.hashOtp("alice@example.com", "123456");

        assertNotEquals(hash1, hash2);

        String[] parts = hash1.split(":", 2);
        String tamperedSalt = "00".repeat(16) + ":" + parts[1];
        assertFalse(service.verifyOtp("alice@example.com", "123456", tamperedSalt));
        assertFalse(service.verifyOtp("alice@example.com", "123456", "not-hex:not-hex"));
        assertFalse(service.verifyOtp("alice@example.com", "123456", "invalid-format"));
    }

    @Test
    void testSecretLengthMeasuredInUtf8Bytes() {
        String thirtyOneBytes = "a".repeat(31);
        assertEquals(31, thirtyOneBytes.getBytes(StandardCharsets.UTF_8).length);
        assertThrows(IllegalArgumentException.class, () -> new OtpHashService(thirtyOneBytes));

        String thirtyTwoBytes = "a".repeat(32);
        assertDoesNotThrow(() -> new OtpHashService(thirtyTwoBytes));
    }
}
