package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.OtpRateLimit;
import com.cloudlens.backend.exception.OtpRateLimitException;
import com.cloudlens.backend.repository.OtpRateLimitRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;

@ExtendWith(MockitoExtension.class)
class OtpRateLimitServiceTest {

    private static final String RATE_SECRET = "test-rate-limit-secret-minimum-32-bytes-long-001";

    @Mock
    private OtpRateLimitRepository rateLimitRepository;

    private MutableClock clock;
    private Map<String, OtpRateLimit> store;
    private OtpRateLimitService rateLimitService;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(Instant.parse("2026-12-28T10:00:00Z"));
        store = new ConcurrentHashMap<>();

        lenient().when(rateLimitRepository.findByRateKeyForUpdate(anyString()))
                .thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(0))));
        lenient().when(rateLimitRepository.save(any(OtpRateLimit.class)))
                .thenAnswer(inv -> {
                    OtpRateLimit entry = inv.getArgument(0);
                    store.put(entry.getRateKey(), entry);
                    return entry;
                });

        rateLimitService = new OtpRateLimitService(
                rateLimitRepository,
                RATE_SECRET,
                clock,
                2,   // email max
                3600,
                3,   // ip max
                900,
                4,   // global max
                60
        );
    }

    @Test
    void testMissingOrWeakRateLimitSecretFailsStartup() {
        assertThrows(IllegalArgumentException.class, () -> new OtpRateLimitService(
                rateLimitRepository, "", clock, 5, 3600, 15, 900, 200, 60));
        assertThrows(IllegalArgumentException.class, () -> new OtpRateLimitService(
                rateLimitRepository, "short", clock, 5, 3600, 15, 900, 200, 60));
    }

    @Test
    void testPerEmailLimitEnforcedAndResetsAfterWindow() {
        rateLimitService.checkAndConsumeSendQuota("a@example.com", "198.51.100.1");
        rateLimitService.checkAndConsumeSendQuota("a@example.com", "198.51.100.2");

        OtpRateLimitException ex = assertThrows(OtpRateLimitException.class,
                () -> rateLimitService.checkAndConsumeSendQuota("a@example.com", "198.51.100.3"));
        assertTrue(ex.getRetryAfterSeconds() > 0);

        clock.advanceSeconds(3601);
        assertDoesNotThrow(() -> rateLimitService.checkAndConsumeSendQuota("a@example.com", "198.51.100.3"));
    }

    @Test
    void testPerIpLimitEnforcedAndIsolatedByIpWithoutStoringRawIp() {
        rateLimitService.checkAndConsumeSendQuota("u1@example.com", "198.51.100.10");
        rateLimitService.checkAndConsumeSendQuota("u2@example.com", "198.51.100.10");
        rateLimitService.checkAndConsumeSendQuota("u3@example.com", "198.51.100.10");

        assertThrows(OtpRateLimitException.class,
                () -> rateLimitService.checkAndConsumeSendQuota("u4@example.com", "198.51.100.10"));

        // Different IP is still allowed (global max is 4, currently at 3)
        assertDoesNotThrow(() -> rateLimitService.checkAndConsumeSendQuota("u4@example.com", "198.51.100.11"));

        // Raw IP must not appear in stored rateLimit keys
        assertTrue(store.keySet().stream().noneMatch(k -> k.contains("198.51.100.10")));
    }

    @Test
    void testGlobalLimitEnforcedAndResetsAfterWindow() {
        rateLimitService.checkAndConsumeSendQuota("g1@example.com", "198.51.100.21");
        rateLimitService.checkAndConsumeSendQuota("g2@example.com", "198.51.100.22");
        rateLimitService.checkAndConsumeSendQuota("g3@example.com", "198.51.100.23");
        rateLimitService.checkAndConsumeSendQuota("g4@example.com", "198.51.100.24");

        OtpRateLimitException ex = assertThrows(OtpRateLimitException.class,
                () -> rateLimitService.checkAndConsumeSendQuota("g5@example.com", "198.51.100.25"));
        assertTrue(ex.getRetryAfterSeconds() <= 60);

        clock.advanceSeconds(61);
        assertDoesNotThrow(() -> rateLimitService.checkAndConsumeSendQuota("g5@example.com", "198.51.100.25"));
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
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
