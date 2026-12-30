package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.SendSignupOtpResponse;
import com.cloudlens.backend.dto.VerifySignupOtpResponse;
import com.cloudlens.backend.entity.EmailOtpChallenge;
import com.cloudlens.backend.exception.EmailVerificationRequiredException;
import com.cloudlens.backend.exception.InvalidOtpException;
import com.cloudlens.backend.exception.OtpAttemptsExceededException;
import com.cloudlens.backend.exception.OtpCooldownException;
import com.cloudlens.backend.repository.EmailOtpChallengeRepository;
import com.cloudlens.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;

@Service
public class EmailOtpService {

    public static final int OTP_EXPIRY_MINUTES = 10;
    public static final int RESEND_COOLDOWN_SECONDS = 60;
    public static final int MAX_ATTEMPTS = 5;
    public static final int VERIFICATION_VALIDITY_MINUTES = 15;

    static final String GENERIC_SEND_MESSAGE =
            "If this email is eligible for registration, a 6-digit verification code has been sent.";
    private static final String PLACEHOLDER_HASH = "PENDING";
    private static final LocalDateTime EPOCH = LocalDateTime.of(1970, 1, 1, 0, 0);

    private final EmailOtpChallengeRepository challengeRepository;
    private final UserRepository userRepository;
    private final EmailService emailService;
    private final OtpHashService otpHashService;
    private final OtpRateLimitService otpRateLimitService;
    private final Clock clock;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public EmailOtpService(EmailOtpChallengeRepository challengeRepository,
                           UserRepository userRepository,
                           EmailService emailService,
                           OtpHashService otpHashService,
                           OtpRateLimitService otpRateLimitService) {
        this(
                challengeRepository,
                userRepository,
                emailService,
                otpHashService,
                otpRateLimitService,
                Clock.systemUTC()
        );
    }

    public EmailOtpService(EmailOtpChallengeRepository challengeRepository,
                           UserRepository userRepository,
                           EmailService emailService,
                           OtpHashService otpHashService,
                           OtpRateLimitService otpRateLimitService,
                           Clock clock) {
        this.challengeRepository = challengeRepository;
        this.userRepository = userRepository;
        this.emailService = emailService;
        this.otpHashService = otpHashService;
        this.otpRateLimitService = otpRateLimitService;
        this.clock = clock;
    }

    public SendSignupOtpResponse sendSignupOtp(String rawEmail) {
        return sendSignupOtp(rawEmail, "unknown");
    }

    /**
     * Generates and sends a 6-digit OTP for manual signup.
     * Enforces shared PostgreSQL rate limits, 60-second per-email cooldown, and consistent
     * observable responses for both registered and unregistered addresses without sending emails
     * to existing accounts.
     */
    @Transactional
    public SendSignupOtpResponse sendSignupOtp(String rawEmail, String clientIp) {
        String normalizedEmail = normalizeEmail(rawEmail);

        LocalDateTime now = LocalDateTime.now(clock);
        challengeRepository.insertPlaceholderIfAbsent(normalizedEmail, PLACEHOLDER_HASH, EPOCH, EPOCH, now);

        EmailOtpChallenge challenge = challengeRepository.findByEmailForUpdate(normalizedEmail)
                .orElseGet(() -> createPlaceholderChallenge(normalizedEmail, now));

        if (challenge.getLastSentAt() != null && challenge.getLastSentAt().isAfter(EPOCH)) {
            LocalDateTime cooldownEndsAt = challenge.getLastSentAt().plusSeconds(RESEND_COOLDOWN_SECONDS);
            if (now.isBefore(cooldownEndsAt)) {
                long remainingSeconds = Math.max(1L, ChronoUnit.SECONDS.between(now, cooldownEndsAt));
                throw new OtpCooldownException(
                        "Please wait " + remainingSeconds + " seconds before requesting another verification code.",
                        remainingSeconds
                );
            }
        }

        // Enforce shared PostgreSQL rate limits identically for registered and unregistered emails.
        otpRateLimitService.checkAndConsumeSendQuota(normalizedEmail, clientIp);

        // Record cooldown timestamp identically for existing accounts without leaking existence or sending mail.
        if (userRepository.existsByEmail(normalizedEmail)) {
            challenge.setOtpHash(PLACEHOLDER_HASH);
            challenge.setExpiresAt(EPOCH);
            challenge.setLastSentAt(now);
            challenge.setAttemptCount(0);
            challenge.setInvalidated(true);
            challenge.setVerifiedAt(null);
            challenge.setVerificationExpiresAt(null);
            challenge.setConsumedAt(null);
            challengeRepository.save(challenge);

            return new SendSignupOtpResponse(
                    GENERIC_SEND_MESSAGE,
                    RESEND_COOLDOWN_SECONDS,
                    OTP_EXPIRY_MINUTES * 60
            );
        }

        String otp = generateSixDigitOtp();
        String hashedOtp = otpHashService.hashOtp(normalizedEmail, otp);

        challenge.setOtpHash(hashedOtp);
        challenge.setExpiresAt(now.plusMinutes(OTP_EXPIRY_MINUTES));
        challenge.setLastSentAt(now);
        challenge.setAttemptCount(0);
        challenge.setInvalidated(false);
        challenge.setVerifiedAt(null);
        challenge.setVerificationExpiresAt(null);
        challenge.setConsumedAt(null);

        challengeRepository.save(challenge);

        // If SMTP delivery fails, EmailDeliveryException rolls back the transaction
        // so there is no active challenge or 60-second cooldown after a failed send.
        emailService.sendSignupOtpEmail(normalizedEmail, otp, OTP_EXPIRY_MINUTES);

        return new SendSignupOtpResponse(
                GENERIC_SEND_MESSAGE,
                RESEND_COOLDOWN_SECONDS,
                OTP_EXPIRY_MINUTES * 60
        );
    }

    /**
     * Validates an OTP code, enforcing 10-minute UTC expiry, 5-attempt lockout, and single-use verification.
     * Failed attempt increments are committed even when an exception is thrown.
     */
    @Transactional(noRollbackFor = {InvalidOtpException.class, OtpAttemptsExceededException.class})
    public VerifySignupOtpResponse verifySignupOtp(String rawEmail, String rawOtp) {
        String normalizedEmail = normalizeEmail(rawEmail);
        String otp = rawOtp != null ? rawOtp.trim() : "";

        if (userRepository.existsByEmail(normalizedEmail)) {
            throw new InvalidOtpException("Invalid or expired verification code.");
        }

        Optional<EmailOtpChallenge> challengeOpt = challengeRepository.findByEmailForUpdate(normalizedEmail);
        if (challengeOpt.isEmpty()) {
            throw new InvalidOtpException("Invalid or expired verification code.");
        }

        EmailOtpChallenge challenge = challengeOpt.get();
        LocalDateTime now = LocalDateTime.now(clock);

        if (challenge.getConsumedAt() != null || challenge.getVerifiedAt() != null) {
            throw new InvalidOtpException("This verification code has already been used. Please request a new code.");
        }

        if (challenge.getAttemptCount() >= MAX_ATTEMPTS) {
            throw new OtpAttemptsExceededException(
                    "Maximum verification attempts exceeded. Please request a new verification code."
            );
        }

        if (challenge.isInvalidated() || PLACEHOLDER_HASH.equals(challenge.getOtpHash())) {
            throw new InvalidOtpException("Invalid or expired verification code.");
        }

        if (now.isAfter(challenge.getExpiresAt())) {
            throw new InvalidOtpException("Verification code has expired. Please request a new code.");
        }

        if (!otpHashService.verifyOtp(normalizedEmail, otp, challenge.getOtpHash())) {
            int updatedAttempts = challenge.getAttemptCount() + 1;
            challenge.setAttemptCount(updatedAttempts);
            if (updatedAttempts >= MAX_ATTEMPTS) {
                challenge.setInvalidated(true);
                challengeRepository.save(challenge);
                throw new OtpAttemptsExceededException(
                        "Maximum verification attempts exceeded. Please request a new verification code."
                );
            }
            challengeRepository.save(challenge);
            int remainingAttempts = MAX_ATTEMPTS - updatedAttempts;
            throw new InvalidOtpException(
                    "Invalid verification code. " + remainingAttempts + " attempt(s) remaining."
            );
        }

        challenge.setVerifiedAt(now);
        challenge.setVerificationExpiresAt(now.plusMinutes(VERIFICATION_VALIDITY_MINUTES));
        challengeRepository.save(challenge);

        return new VerifySignupOtpResponse(
                true,
                "Email verified successfully.",
                VERIFICATION_VALIDITY_MINUTES * 60L
        );
    }

    /**
     * Atomically verifies and consumes the verified OTP state for the normalized signup email.
     * Must be called inside the signup transaction.
     */
    @Transactional
    public void consumeVerifiedSignup(String rawOrNormalizedEmail) {
        String normalizedEmail = normalizeEmail(rawOrNormalizedEmail);
        EmailOtpChallenge challenge = challengeRepository.findByEmailForUpdate(normalizedEmail)
                .orElseThrow(() -> new EmailVerificationRequiredException(
                        "Email verification is required before creating an account."
                ));

        if (!normalizedEmail.equals(challenge.getEmail())) {
            throw new EmailVerificationRequiredException(
                    "Verified email does not match the signup email."
            );
        }

        if (challenge.getConsumedAt() != null) {
            throw new EmailVerificationRequiredException(
                    "Email verification has already been used. Please request and verify a new OTP."
            );
        }

        if (challenge.isInvalidated() || challenge.getVerifiedAt() == null) {
            throw new EmailVerificationRequiredException(
                    "Email verification is required before creating an account."
            );
        }

        LocalDateTime now = LocalDateTime.now(clock);
        if (challenge.getVerificationExpiresAt() == null || now.isAfter(challenge.getVerificationExpiresAt())) {
            throw new EmailVerificationRequiredException(
                    "Email verification has expired. Please request and verify a new OTP."
            );
        }

        challenge.setConsumedAt(now);
        challenge.setInvalidated(true);
        challengeRepository.save(challenge);
    }

    public static String normalizeEmail(String rawEmail) {
        if (rawEmail == null || rawEmail.trim().isEmpty()) {
            throw new IllegalArgumentException("Email is required");
        }
        return rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    private EmailOtpChallenge createPlaceholderChallenge(String normalizedEmail, LocalDateTime now) {
        EmailOtpChallenge challenge = new EmailOtpChallenge();
        challenge.setEmail(normalizedEmail);
        challenge.setOtpHash(PLACEHOLDER_HASH);
        challenge.setExpiresAt(EPOCH);
        challenge.setLastSentAt(EPOCH);
        challenge.setAttemptCount(0);
        challenge.setInvalidated(true);
        challenge.setCreatedAt(now);
        challenge.setUpdatedAt(now);
        return challenge;
    }

    private String generateSixDigitOtp() {
        int code = secureRandom.nextInt(1_000_000);
        return String.format("%06d", code);
    }
}
