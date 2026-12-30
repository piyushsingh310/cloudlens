package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.OtpRateLimit;
import com.cloudlens.backend.exception.OtpRateLimitException;
import com.cloudlens.backend.repository.OtpRateLimitRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;

@Service
public class OtpRateLimitService {

    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final int MIN_SECRET_BYTES = 32;
    private static final String GLOBAL_SIGNUP_OTP_KEY = "GLOBAL:SIGNUP_OTP";

    private final OtpRateLimitRepository rateLimitRepository;
    private final SecretKeySpec hmacKey;
    private final Clock clock;
    private final int emailMaxRequests;
    private final long emailWindowSeconds;
    private final int ipMaxRequests;
    private final long ipWindowSeconds;
    private final int globalMaxRequests;
    private final long globalWindowSeconds;

    @Autowired
    public OtpRateLimitService(
            OtpRateLimitRepository rateLimitRepository,
            @Value("${cloudlens.rate-limit.hash-secret:}") String rateLimitHashSecret,
            @Value("${cloudlens.otp.rate-limit.email-max-requests:5}") int emailMaxRequests,
            @Value("${cloudlens.otp.rate-limit.email-window-seconds:3600}") long emailWindowSeconds,
            @Value("${cloudlens.otp.rate-limit.ip-max-requests:15}") int ipMaxRequests,
            @Value("${cloudlens.otp.rate-limit.ip-window-seconds:900}") long ipWindowSeconds,
            @Value("${cloudlens.otp.rate-limit.global-max-requests:200}") int globalMaxRequests,
            @Value("${cloudlens.otp.rate-limit.global-window-seconds:60}") long globalWindowSeconds) {
        this(
                rateLimitRepository,
                rateLimitHashSecret,
                Clock.systemUTC(),
                emailMaxRequests,
                emailWindowSeconds,
                ipMaxRequests,
                ipWindowSeconds,
                globalMaxRequests,
                globalWindowSeconds
        );
    }

    public OtpRateLimitService(
            OtpRateLimitRepository rateLimitRepository,
            String rateLimitHashSecret,
            Clock clock,
            int emailMaxRequests,
            long emailWindowSeconds,
            int ipMaxRequests,
            long ipWindowSeconds,
            int globalMaxRequests,
            long globalWindowSeconds) {
        if (rateLimitHashSecret == null || rateLimitHashSecret.isBlank()) {
            throw new IllegalArgumentException(
                    "Rate-limit hash secret is missing. Please configure 'cloudlens.rate-limit.hash-secret' / RATE_LIMIT_HASH_SECRET."
            );
        }
        byte[] keyBytes = rateLimitHashSecret.getBytes(StandardCharsets.UTF_8);
        if (keyBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalArgumentException(
                    "Rate-limit hash secret is too weak. It must contain at least 32 bytes (256 bits) of key material, but found "
                            + keyBytes.length + " bytes."
            );
        }
        this.rateLimitRepository = rateLimitRepository;
        this.hmacKey = new SecretKeySpec(keyBytes, HMAC_ALGORITHM);
        this.clock = clock;
        this.emailMaxRequests = emailMaxRequests;
        this.emailWindowSeconds = emailWindowSeconds;
        this.ipMaxRequests = ipMaxRequests;
        this.ipWindowSeconds = ipWindowSeconds;
        this.globalMaxRequests = globalMaxRequests;
        this.globalWindowSeconds = globalWindowSeconds;
    }

    /**
     * Atomically enforces per-email, per-IP, and global OTP sending limits in PostgreSQL
     * so rate limits hold across multiple Cloud Run instances without storing raw client IPs.
     */
    @Transactional
    public void checkAndConsumeSendQuota(String normalizedEmail, String clientIp) {
        LocalDateTime now = LocalDateTime.now(clock);
        String emailKey = "EMAIL:" + hmacHex("email:" + normalizedEmail);
        String safeIp = (clientIp != null && !clientIp.isBlank()) ? clientIp.trim() : "unknown";
        String ipKey = "IP:" + hmacHex("ip:" + safeIp);

        // Always acquire locks in deterministic EMAIL -> IP -> GLOBAL order to prevent deadlocks.
        enforceBucket(
                emailKey,
                emailMaxRequests,
                emailWindowSeconds,
                now,
                "Too many verification code requests for this email. Please try again later."
        );
        enforceBucket(
                ipKey,
                ipMaxRequests,
                ipWindowSeconds,
                now,
                "Too many verification code requests from this network. Please try again later."
        );
        enforceBucket(
                GLOBAL_SIGNUP_OTP_KEY,
                globalMaxRequests,
                globalWindowSeconds,
                now,
                "Verification service is currently busy. Please try again shortly."
        );
    }

    public String hashIpForRateLimitKey(String clientIp) {
        String safeIp = (clientIp != null && !clientIp.isBlank()) ? clientIp.trim() : "unknown";
        return "IP:" + hmacHex("ip:" + safeIp);
    }

    private void enforceBucket(String rateKey,
                               int maxRequests,
                               long windowSeconds,
                               LocalDateTime now,
                               String errorMessage) {
        rateLimitRepository.insertIfAbsent(rateKey, now, now);
        OtpRateLimit bucket = rateLimitRepository.findByRateKeyForUpdate(rateKey)
                .orElseGet(() -> {
                    OtpRateLimit fallback = new OtpRateLimit();
                    fallback.setRateKey(rateKey);
                    fallback.setWindowStartedAt(now);
                    fallback.setRequestCount(0);
                    return fallback;
                });

        LocalDateTime windowEnd = bucket.getWindowStartedAt().plusSeconds(windowSeconds);
        if (!now.isBefore(windowEnd)) {
            bucket.setWindowStartedAt(now);
            bucket.setRequestCount(1);
            bucket.setUpdatedAt(now);
            rateLimitRepository.save(bucket);
            return;
        }

        if (bucket.getRequestCount() >= maxRequests) {
            long retryAfter = Math.max(1L, ChronoUnit.SECONDS.between(now, windowEnd));
            throw new OtpRateLimitException(errorMessage, retryAfter);
        }

        bucket.setRequestCount(bucket.getRequestCount() + 1);
        bucket.setUpdatedAt(now);
        rateLimitRepository.save(bucket);
    }

    private String hmacHex(String input) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(hmacKey);
            byte[] digest = mac.doFinal(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 computation failed", ex);
        }
    }
}
