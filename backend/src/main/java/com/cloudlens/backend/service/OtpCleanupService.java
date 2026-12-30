package com.cloudlens.backend.service;

import com.cloudlens.backend.repository.EmailOtpChallengeRepository;
import com.cloudlens.backend.repository.OtpRateLimitRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
public class OtpCleanupService {

    private static final Logger log = LoggerFactory.getLogger(OtpCleanupService.class);

    private final EmailOtpChallengeRepository challengeRepository;
    private final OtpRateLimitRepository rateLimitRepository;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;
    private final long retentionHours;
    private final int batchSize;
    private final long maxRateLimitWindowSeconds;

    @Autowired
    public OtpCleanupService(
            EmailOtpChallengeRepository challengeRepository,
            OtpRateLimitRepository rateLimitRepository,
            PlatformTransactionManager transactionManager,
            @Value("${cloudlens.otp.cleanup-retention-hours:24}") long retentionHours,
            @Value("${cloudlens.otp.cleanup-batch-size:100}") int batchSize,
            @Value("${cloudlens.otp.rate-limit.email-window-seconds:3600}") long emailWindowSeconds,
            @Value("${cloudlens.otp.rate-limit.ip-window-seconds:900}") long ipWindowSeconds,
            @Value("${cloudlens.otp.rate-limit.global-window-seconds:60}") long globalWindowSeconds) {
        this(
                challengeRepository,
                rateLimitRepository,
                new TransactionTemplate(transactionManager),
                Clock.systemUTC(),
                retentionHours,
                batchSize,
                Math.max(emailWindowSeconds, Math.max(ipWindowSeconds, globalWindowSeconds))
        );
    }

    public OtpCleanupService(
            EmailOtpChallengeRepository challengeRepository,
            OtpRateLimitRepository rateLimitRepository,
            Clock clock,
            long retentionHours,
            int batchSize,
            long maxRateLimitWindowSeconds) {
        this(
                challengeRepository,
                rateLimitRepository,
                null,
                clock,
                retentionHours,
                batchSize,
                maxRateLimitWindowSeconds
        );
    }

    public OtpCleanupService(
            EmailOtpChallengeRepository challengeRepository,
            OtpRateLimitRepository rateLimitRepository,
            TransactionTemplate transactionTemplate,
            Clock clock,
            long retentionHours,
            int batchSize,
            long maxRateLimitWindowSeconds) {
        this.challengeRepository = challengeRepository;
        this.rateLimitRepository = rateLimitRepository;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
        this.retentionHours = Math.max(1L, retentionHours);
        this.batchSize = Math.max(1, batchSize);
        this.maxRateLimitWindowSeconds = Math.max(60L, maxRateLimitWindowSeconds);
    }

    @Scheduled(fixedDelayString = "${cloudlens.otp.cleanup-interval-ms:3600000}")
    public void scheduledCleanup() {
        try {
            CleanupSummary summary = transactionTemplate != null
                    ? transactionTemplate.execute(status -> executeCleanupBatch())
                    : executeCleanupBatch();
            if (summary != null && (summary.challengesDeleted() > 0 || summary.rateLimitsDeleted() > 0)) {
                log.info("OTP cleanup deleted {} challenge(s) and {} rate-limit record(s).",
                        summary.challengesDeleted(), summary.rateLimitsDeleted());
            }
        } catch (Exception ex) {
            log.error("Scheduled OTP cleanup run encountered an error: {}", ex.getMessage());
        }
    }

    @Transactional
    public CleanupSummary cleanupExpiredRecords() {
        return executeCleanupBatch();
    }

    private CleanupSummary executeCleanupBatch() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime challengeCutoff = now.minusHours(retentionHours);
        LocalDateTime rateLimitCutoff = now.minusSeconds(maxRateLimitWindowSeconds).minusHours(retentionHours);

        int challengesDeleted = challengeRepository.deleteEligibleChallengesBatch(challengeCutoff, now, batchSize);
        int rateLimitsDeleted = rateLimitRepository.deleteExpiredBatch(rateLimitCutoff, batchSize);
        return new CleanupSummary(challengesDeleted, rateLimitsDeleted);
    }

    public record CleanupSummary(int challengesDeleted, int rateLimitsDeleted) {
    }
}
