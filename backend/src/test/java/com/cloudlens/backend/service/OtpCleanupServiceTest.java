package com.cloudlens.backend.service;

import com.cloudlens.backend.repository.EmailOtpChallengeRepository;
import com.cloudlens.backend.repository.OtpRateLimitRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OtpCleanupServiceTest {

    @Mock
    private EmailOtpChallengeRepository challengeRepository;

    @Mock
    private OtpRateLimitRepository rateLimitRepository;

    @Mock
    private PlatformTransactionManager transactionManager;

    @Test
    void testCleanupUsesUtcCutoffsAndBoundedBatchSize() {
        Clock fixedUtc = Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC);
        OtpCleanupService cleanupService = new OtpCleanupService(
                challengeRepository,
                rateLimitRepository,
                fixedUtc,
                24,
                50,
                3600
        );

        LocalDateTime expectedNow = LocalDateTime.of(2026, 12, 28, 12, 0, 0);
        LocalDateTime expectedChallengeCutoff = expectedNow.minusHours(24);
        LocalDateTime expectedRateLimitCutoff = expectedNow.minusSeconds(3600).minusHours(24);

        when(challengeRepository.deleteEligibleChallengesBatch(expectedChallengeCutoff, expectedNow, 50)).thenReturn(3);
        when(rateLimitRepository.deleteExpiredBatch(expectedRateLimitCutoff, 50)).thenReturn(2);

        OtpCleanupService.CleanupSummary summary = cleanupService.cleanupExpiredRecords();

        assertEquals(3, summary.challengesDeleted());
        assertEquals(2, summary.rateLimitsDeleted());
        verify(challengeRepository).deleteEligibleChallengesBatch(expectedChallengeCutoff, expectedNow, 50);
        verify(rateLimitRepository).deleteExpiredBatch(expectedRateLimitCutoff, 50);
    }

    @Test
    void testScheduledCleanupExecutesInsideTransactionAndRollsBackOnFailure() {
        Clock fixedUtc = Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC);
        TransactionStatus status = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(status);

        OtpCleanupService cleanupService = new OtpCleanupService(
                challengeRepository,
                rateLimitRepository,
                new TransactionTemplate(transactionManager),
                fixedUtc,
                24,
                50,
                3600
        );

        LocalDateTime expectedNow = LocalDateTime.of(2026, 12, 28, 12, 0, 0);
        LocalDateTime expectedChallengeCutoff = expectedNow.minusHours(24);
        LocalDateTime expectedRateLimitCutoff = expectedNow.minusSeconds(3600).minusHours(24);

        when(challengeRepository.deleteEligibleChallengesBatch(expectedChallengeCutoff, expectedNow, 50)).thenReturn(1);
        when(rateLimitRepository.deleteExpiredBatch(expectedRateLimitCutoff, 50)).thenReturn(1);

        cleanupService.scheduledCleanup();

        verify(transactionManager).getTransaction(any(TransactionDefinition.class));
        verify(challengeRepository).deleteEligibleChallengesBatch(expectedChallengeCutoff, expectedNow, 50);
        verify(rateLimitRepository).deleteExpiredBatch(expectedRateLimitCutoff, 50);
        verify(transactionManager).commit(status);

        // Verify failure inside transaction rolls back instead of committing partial deletes
        reset(transactionManager);
        TransactionStatus failingStatus = new SimpleTransactionStatus();
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(failingStatus);
        when(rateLimitRepository.deleteExpiredBatch(expectedRateLimitCutoff, 50))
                .thenThrow(new RuntimeException("Simulated DB failure"));

        cleanupService.scheduledCleanup();

        verify(transactionManager).rollback(failingStatus);
        verify(transactionManager, never()).commit(failingStatus);
    }
}
