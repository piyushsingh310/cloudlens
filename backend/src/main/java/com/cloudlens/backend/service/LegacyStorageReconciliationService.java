package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class LegacyStorageReconciliationService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(LegacyStorageReconciliationService.class);

    public record ReconciliationSummary(
            int totalInspected,
            int retainedInS3,
            int absentInS3Released,
            int unrecoverableKeyCount,
            int s3LookupErrorCount
    ) {
    }

    private record HeadCheckResult(boolean exists, long sizeBytes, boolean lookupError) {
    }

    private final MediaUploadRepository mediaUploadRepository;
    private final S3Client s3Client;

    @Value("${aws.s3.bucket-name}")
    private String bucketName;

    @Value("${cloudlens.storage.reconcile-legacy-on-startup:false}")
    private boolean reconcileOnStartup;

    public LegacyStorageReconciliationService(MediaUploadRepository mediaUploadRepository, S3Client s3Client) {
        this.mediaUploadRepository = mediaUploadRepository;
        this.s3Client = s3Client;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!reconcileOnStartup) {
            return;
        }
        ReconciliationSummary summary = reconcileLegacyRecords();
        log.info("Legacy storage reconciliation summary: {}", summary);
    }

    @Transactional
    public ReconciliationSummary reconcileLegacyRecords() {
        List<MediaUpload> legacyRecords = mediaUploadRepository.findUnreconciledLegacyRecords();
        int retained = 0;
        int released = 0;
        int unrecoverable = 0;
        int errors = 0;

        for (MediaUpload media : legacyRecords) {
            S3KeyNormalizer.NormalizationResult rawResult = resolveCandidate(
                    media.getRawObjectKey(),
                    media.getLegacyRawUrl()
            );
            if (!rawResult.isValidKey()) {
                markUnrecoverable(media, "Manual reconciliation required: raw S3 object key is missing or ambiguous (" + rawResult.reason() + ").");
                unrecoverable++;
                continue;
            }

            S3KeyNormalizer.NormalizationResult compressedResult = resolveCandidate(
                    media.getCompressedObjectKey(),
                    media.getLegacyCompressedUrl()
            );
            if (compressedResult.status() == S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS) {
                markUnrecoverable(media, "Manual reconciliation required: compressed S3 reference is ambiguous (" + compressedResult.reason() + ").");
                unrecoverable++;
                continue;
            }

            String normalizedRawKey = rawResult.normalizedKey();
            HeadCheckResult rawHead = inspectObjectInS3(media.getId(), normalizedRawKey);
            if (rawHead.lookupError()) {
                errors++;
                continue;
            }

            String normalizedCompressedKey = compressedResult.isValidKey() ? compressedResult.normalizedKey() : null;
            HeadCheckResult compressedHead = new HeadCheckResult(false, 0L, false);
            if (normalizedCompressedKey != null && !normalizedCompressedKey.equals(normalizedRawKey)) {
                compressedHead = inspectObjectInS3(media.getId(), normalizedCompressedKey);
                if (compressedHead.lookupError()) {
                    errors++;
                    continue;
                }
            }

            // Persist validated, normalized keys cleanly
            media.setRawObjectKey(normalizedRawKey);
            if (normalizedCompressedKey != null) {
                media.setCompressedObjectKey(normalizedCompressedKey);
            }

            if (rawHead.exists() || compressedHead.exists()) {
                long totalRetainedBytes = (rawHead.exists() ? rawHead.sizeBytes() : 0L)
                        + (compressedHead.exists() ? compressedHead.sizeBytes() : 0L);

                if (rawHead.exists() || media.getOriginalSizeBytes() == null) {
                    media.setOriginalSizeBytes(rawHead.exists() ? rawHead.sizeBytes() : compressedHead.sizeBytes());
                }
                if (compressedHead.exists()) {
                    media.setCompressedSizeBytes(compressedHead.sizeBytes());
                }
                media.setReservedBytes(totalRetainedBytes);
                media.setStorageAccountingUnresolved(false);
                media.setLastCleanupError(null);

                if (media.getDeletedAt() != null) {
                    media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
                    if (media.getCleanupEligibleAt() == null) {
                        media.setCleanupEligibleAt(LocalDateTime.now());
                    }
                } else {
                    media.setReservationStatus(ReservationStatus.RETAINED);
                    if (media.getReceivedAt() == null) {
                        media.setReceivedAt(media.getCreatedAt() != null ? media.getCreatedAt() : LocalDateTime.now());
                    }
                }
                mediaUploadRepository.save(media);
                retained++;
            } else {
                markAbsentLegacyRecordReleased(media);
                released++;
            }
        }

        return new ReconciliationSummary(legacyRecords.size(), retained, released, unrecoverable, errors);
    }

    private S3KeyNormalizer.NormalizationResult resolveCandidate(String keyColumn, String legacyUrlColumn) {
        if (keyColumn != null && !keyColumn.isBlank()) {
            return S3KeyNormalizer.normalize(keyColumn, bucketName);
        }
        if (legacyUrlColumn != null && !legacyUrlColumn.isBlank()) {
            return S3KeyNormalizer.normalize(legacyUrlColumn, bucketName);
        }
        return S3KeyNormalizer.NormalizationResult.empty();
    }

    private HeadCheckResult inspectObjectInS3(Long mediaId, String key) {
        try {
            HeadObjectResponse head = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key)
                    .build());
            long size = head.contentLength() != null ? head.contentLength() : 0L;
            return new HeadCheckResult(true, size, false);
        } catch (NoSuchKeyException e) {
            return new HeadCheckResult(false, 0L, false);
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return new HeadCheckResult(false, 0L, false);
            }
            log.warn("S3 error checking legacy mediaId={}: {}", mediaId, e.getMessage());
            return new HeadCheckResult(false, 0L, true);
        } catch (SdkException e) {
            log.warn("SDK error checking legacy mediaId={}: {}", mediaId, e.getMessage());
            return new HeadCheckResult(false, 0L, true);
        }
    }

    private void markUnrecoverable(MediaUpload media, String errorMessage) {
        media.setStorageAccountingUnresolved(true);
        if (media.getReservationStatus() == ReservationStatus.RELEASED) {
            media.setReservationStatus(null);
        }
        media.setLastCleanupError(errorMessage != null && errorMessage.length() > 500
                ? errorMessage.substring(0, 500) : errorMessage);
        mediaUploadRepository.save(media);
    }

    private void markAbsentLegacyRecordReleased(MediaUpload media) {
        media.setReservedBytes(0L);
        media.setStorageAccountingUnresolved(false);
        media.setLastCleanupError(null);
        if (media.getReceivedAt() == null && media.getStatus() == UploadStatus.PENDING) {
            media.setStatus(UploadStatus.FAILED);
        }
        if (media.getDeletedAt() != null) {
            // Soft-deleted and verified absent: schedule immediate cleanup sweep so row does not stay orphaned
            media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
            if (media.getCleanupEligibleAt() == null) {
                media.setCleanupEligibleAt(LocalDateTime.now());
            }
        } else {
            media.setReservationStatus(ReservationStatus.RELEASED);
        }
        mediaUploadRepository.save(media);
    }
}
