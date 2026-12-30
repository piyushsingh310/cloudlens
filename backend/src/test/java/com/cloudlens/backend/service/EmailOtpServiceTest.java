package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.SendSignupOtpResponse;
import com.cloudlens.backend.dto.VerifySignupOtpResponse;
import com.cloudlens.backend.entity.EmailOtpChallenge;
import com.cloudlens.backend.exception.EmailDeliveryException;
import com.cloudlens.backend.exception.EmailVerificationRequiredException;
import com.cloudlens.backend.exception.InvalidOtpException;
import com.cloudlens.backend.exception.OtpAttemptsExceededException;
import com.cloudlens.backend.exception.OtpCooldownException;
import com.cloudlens.backend.repository.EmailOtpChallengeRepository;
import com.cloudlens.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class EmailOtpServiceTest {

    private static final String TEST_HMAC_SECRET = "test-otp-hmac-secret-at-least-32-bytes-long-001";

    @Mock
    private EmailOtpChallengeRepository challengeRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private EmailService emailService;

    @Mock
    private OtpRateLimitService otpRateLimitService;

    private OtpHashService otpHashService;
    private MutableClock clock;
    private EmailOtpService emailOtpService;
    private Map<String, EmailOtpChallenge> challengeStore;

    @BeforeEach
    void setUp() {
        otpHashService = new OtpHashService(TEST_HMAC_SECRET);
        clock = new MutableClock(Instant.parse("2026-12-28T10:00:00Z"));
        emailOtpService = new EmailOtpService(
                challengeRepository,
                userRepository,
                emailService,
                otpHashService,
                otpRateLimitService,
                clock
        );
        challengeStore = new ConcurrentHashMap<>();

        lenient().when(challengeRepository.findByEmailForUpdate(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(challengeStore.get(inv.getArgument(0))));
        lenient().when(challengeRepository.save(any(EmailOtpChallenge.class)))
                .thenAnswer(inv -> {
                    EmailOtpChallenge saved = inv.getArgument(0);
                    challengeStore.put(saved.getEmail(), saved);
                    return saved;
                });
    }

    @Test
    void testSendAndVerifyOtpWithLocaleRootNormalizationPreservingDotsAndPlus() {
        String rawEmail = " Alice.Smith+Signup@Example.COM ";
        String normalized = "alice.smith+signup@example.com";
        when(userRepository.existsByEmail(normalized)).thenReturn(false);
        when(userRepository.existsByEmail("alice.smith+tag@example.com")).thenReturn(false);

        Locale previousDefault = Locale.getDefault();
        try {
            // Turkish locale tests Locale.ROOT safety (uppercase I -> i, not dotless ı)
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            SendSignupOtpResponse sendResponse = emailOtpService.sendSignupOtp("ALICE.SMITH+TAG@EXAMPLE.COM", "198.51.100.1");
            assertNotNull(sendResponse);
            assertTrue(challengeStore.containsKey("alice.smith+tag@example.com"));
        } finally {
            Locale.setDefault(previousDefault);
        }

        SendSignupOtpResponse sendResponse = emailOtpService.sendSignupOtp(rawEmail, "198.51.100.1");
        assertEquals(60, sendResponse.getCooldownSeconds());
        assertEquals(600, sendResponse.getExpiresInSeconds());

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendSignupOtpEmail(eq(normalized), otpCaptor.capture(), eq(10));
        String sentOtp = otpCaptor.getValue();
        assertTrue(sentOtp.matches("\\d{6}"));

        EmailOtpChallenge saved = challengeStore.get(normalized);
        assertNotNull(saved);
        assertNotEquals(sentOtp, saved.getOtpHash());
        assertFalse(saved.getOtpHash().contains(sentOtp));

        VerifySignupOtpResponse verifyResponse = emailOtpService.verifySignupOtp("  ALICE.SMITH+Signup@example.com ", sentOtp);
        assertTrue(verifyResponse.isVerified());
        assertEquals(900L, verifyResponse.getVerificationExpiresInSeconds());
        assertNotNull(challengeStore.get(normalized).getVerifiedAt());
        assertNotNull(challengeStore.get(normalized).getVerificationExpiresAt());
    }

    @Test
    void testRegisteredAndUnregisteredEmailsBehaveConsistentlyAcrossRepeatedRequests() {
        String registered = "registered@example.com";
        String unregistered = "unregistered@example.com";
        when(userRepository.existsByEmail(registered)).thenReturn(true);
        when(userRepository.existsByEmail(unregistered)).thenReturn(false);

        SendSignupOtpResponse regFirst = emailOtpService.sendSignupOtp(registered, "198.51.100.10");
        SendSignupOtpResponse unregFirst = emailOtpService.sendSignupOtp(unregistered, "198.51.100.10");

        assertEquals(unregFirst.getMessage(), regFirst.getMessage());
        assertEquals(unregFirst.getCooldownSeconds(), regFirst.getCooldownSeconds());
        assertEquals(unregFirst.getExpiresInSeconds(), regFirst.getExpiresInSeconds());

        // Email must NEVER be sent to registered address
        verify(emailService, never()).sendSignupOtpEmail(eq(registered), anyString(), anyInt());
        verify(emailService, times(1)).sendSignupOtpEmail(eq(unregistered), anyString(), eq(10));

        // Repeated request within 60s must enforce identical cooldown for BOTH registered and unregistered
        clock.advanceSeconds(20);
        OtpCooldownException regSecond = assertThrows(OtpCooldownException.class,
                () -> emailOtpService.sendSignupOtp(registered, "198.51.100.10"));
        OtpCooldownException unregSecond = assertThrows(OtpCooldownException.class,
                () -> emailOtpService.sendSignupOtp(unregistered, "198.51.100.10"));

        assertEquals(unregSecond.getRetryAfterSeconds(), regSecond.getRetryAfterSeconds());
        assertEquals(unregSecond.getMessage(), regSecond.getMessage());

        // Verify OTP on registered email returns generic rejection
        assertThrows(InvalidOtpException.class, () -> emailOtpService.verifySignupOtp(registered, "123456"));
    }

    @Test
    void testSendOtpPropagatesSmtpFailure() {
        when(userRepository.existsByEmail("smtpfail@example.com")).thenReturn(false);
        doThrow(new EmailDeliveryException("SMTP failed"))
                .when(emailService).sendSignupOtpEmail(eq("smtpfail@example.com"), anyString(), eq(10));

        assertThrows(EmailDeliveryException.class,
                () -> emailOtpService.sendSignupOtp("smtpfail@example.com", "198.51.100.1"));
    }

    @Test
    void testResendCooldownAndInvalidationOfPreviousOtp() {
        when(userRepository.existsByEmail("user@example.com")).thenReturn(false);

        emailOtpService.sendSignupOtp("user@example.com", "198.51.100.1");
        ArgumentCaptor<String> firstOtpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendSignupOtpEmail(eq("user@example.com"), firstOtpCaptor.capture(), eq(10));
        String firstOtp = firstOtpCaptor.getValue();

        clock.advanceSeconds(30);
        OtpCooldownException cooldownEx = assertThrows(OtpCooldownException.class,
                () -> emailOtpService.sendSignupOtp("user@example.com", "198.51.100.1"));
        assertEquals(30L, cooldownEx.getRetryAfterSeconds());
        verify(emailService, times(1)).sendSignupOtpEmail(anyString(), anyString(), anyInt());

        clock.advanceSeconds(31);
        emailOtpService.sendSignupOtp("user@example.com", "198.51.100.1");
        ArgumentCaptor<String> secondOtpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService, times(2)).sendSignupOtpEmail(eq("user@example.com"), secondOtpCaptor.capture(), eq(10));
        String secondOtp = secondOtpCaptor.getAllValues().get(1);

        if (!firstOtp.equals(secondOtp)) {
            assertThrows(InvalidOtpException.class, () -> emailOtpService.verifySignupOtp("user@example.com", firstOtp));
        }
        VerifySignupOtpResponse verifyResponse = emailOtpService.verifySignupOtp("user@example.com", secondOtp);
        assertTrue(verifyResponse.isVerified());
    }

    @Test
    void testExpiredOtpIsRejected() {
        when(userRepository.existsByEmail("exp@example.com")).thenReturn(false);

        emailOtpService.sendSignupOtp("exp@example.com", "198.51.100.1");
        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendSignupOtpEmail(eq("exp@example.com"), otpCaptor.capture(), eq(10));
        String otp = otpCaptor.getValue();

        clock.advanceSeconds(10 * 60 + 1);
        assertThrows(InvalidOtpException.class, () -> emailOtpService.verifySignupOtp("exp@example.com", otp));
    }

    @Test
    void testFiveAttemptLimitLocksOutChallenge() {
        when(userRepository.existsByEmail("lock@example.com")).thenReturn(false);

        emailOtpService.sendSignupOtp("lock@example.com", "198.51.100.1");
        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendSignupOtpEmail(eq("lock@example.com"), otpCaptor.capture(), eq(10));
        String validOtp = otpCaptor.getValue();
        String wrongOtp = validOtp.equals("000000") ? "999999" : "000000";

        for (int i = 0; i < 4; i++) {
            assertThrows(InvalidOtpException.class, () -> emailOtpService.verifySignupOtp("lock@example.com", wrongOtp));
        }
        assertThrows(OtpAttemptsExceededException.class,
                () -> emailOtpService.verifySignupOtp("lock@example.com", wrongOtp));
        assertTrue(challengeStore.get("lock@example.com").isInvalidated());

        assertThrows(OtpAttemptsExceededException.class,
                () -> emailOtpService.verifySignupOtp("lock@example.com", validOtp));
    }

    @Test
    void testConsumeVerificationIsSingleUseAndExpires() {
        when(userRepository.existsByEmail("once@example.com")).thenReturn(false);

        emailOtpService.sendSignupOtp("once@example.com", "198.51.100.1");
        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendSignupOtpEmail(eq("once@example.com"), otpCaptor.capture(), eq(10));
        String otp = otpCaptor.getValue();

        emailOtpService.verifySignupOtp("once@example.com", otp);

        assertThrows(InvalidOtpException.class, () -> emailOtpService.verifySignupOtp("once@example.com", otp));

        emailOtpService.consumeVerifiedSignup("once@example.com");
        assertNotNull(challengeStore.get("once@example.com").getConsumedAt());

        assertThrows(EmailVerificationRequiredException.class,
                () -> emailOtpService.consumeVerifiedSignup("once@example.com"));
    }

    @Test
    void testExpiredVerificationWindowRejectedOnConsume() {
        when(userRepository.existsByEmail("win@example.com")).thenReturn(false);

        emailOtpService.sendSignupOtp("win@example.com", "198.51.100.1");
        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailService).sendSignupOtpEmail(eq("win@example.com"), otpCaptor.capture(), eq(10));
        emailOtpService.verifySignupOtp("win@example.com", otpCaptor.getValue());

        clock.advanceSeconds(15 * 60 + 1);
        assertThrows(EmailVerificationRequiredException.class,
                () -> emailOtpService.consumeVerifiedSignup("win@example.com"));
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant initialInstant) {
            this.instant = initialInstant;
        }

        void advanceSeconds(long seconds) {
            this.instant = this.instant.plusSeconds(seconds);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
