package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.enums.UploadStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.util.List;

@Service
public class MediaCleanupService {

    private static final Logger log = LoggerFactory.getLogger(MediaCleanupService.class);
    private static final int DEFAULT_BATCH_SIZE = 25;

    private final StorageQuotaService storageQuotaService;
    private final S3Client s3Client;

    @Value("${aws.s3.bucket-name}")
    private String bucketName;

    public MediaCleanupService(StorageQuotaService storageQuotaService, S3Client s3Client) {
        this.storageQuotaService = storageQuotaService;
        this.s3Client = s3Client;
    }

    @Scheduled(fixedDelayString = "${cloudlens.upload.cleanup-interval-ms:60000}")
    public void scheduledCleanup() {
        try {
            int processed = processPendingCleanupBatch();
            if (processed > 0) {
                log.info("Processed {} pending S3 cleanup record(s).", processed);
            }
        } catch (Exception ex) {
            log.error("Scheduled S3 cleanup run encountered an error: {}", ex.getMessage());
        }
    }

    public int processPendingCleanupBatch() {
        List<MediaUpload> claimed = storageQuotaService.claimPendingCleanupBatch(DEFAULT_BATCH_SIZE);
        for (MediaUpload media : claimed) {
            executeClaimedCleanup(media);
        }
        return claimed.size();
    }

    public boolean tryImmediateCleanupIfEligible(MediaUpload media) {
        if (!storageQuotaService.claimSingleForImmediateCleanup(media.getId())) {
            return false;
        }
        return executeClaimedCleanup(media);
    }

    private boolean executeClaimedCleanup(MediaUpload media) {
        S3KeyNormalizer.NormalizationResult rawResult = resolveObjectKey(
                media.getRawObjectKey(),
                media.getLegacyRawUrl()
        );
        S3KeyNormalizer.NormalizationResult compressedResult = resolveObjectKey(
                media.getCompressedObjectKey(),
                media.getLegacyCompressedUrl()
        );

        if (compressedResult.status() == S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS) {
            String message = "Manual reconciliation required: compressed S3 object key or legacy URL is ambiguous ("
                    + compressedResult.reason() + ").";
            log.warn("Cannot cleanup mediaId={} due to unresolved compressed reference: {}",
                    media.getId(), compressedResult.reason());
            storageQuotaService.recordCleanupUnresolved(media.getId(), message);
            return false;
        }

        boolean completedWithValidCompressedOnly = media.getStatus() == UploadStatus.COMPLETED
                && rawResult.status() == S3KeyNormalizer.Status.EMPTY
                && compressedResult.isValidKey();

        if (!rawResult.isValidKey() && !completedWithValidCompressedOnly) {
            String message = "Manual reconciliation required: raw S3 object key is missing or ambiguous ("
                    + rawResult.reason() + ").";
            log.warn("Cannot cleanup mediaId={} due to unresolved raw key: {}", media.getId(), rawResult.reason());
            storageQuotaService.recordCleanupUnresolved(media.getId(), message);
            return false;
        }

        try {
            String verifiedRawKey = rawResult.isValidKey() ? rawResult.normalizedKey() : null;
            if (verifiedRawKey != null) {
                deleteVerifiedObjectIfPresent(verifiedRawKey);
            }

            if (compressedResult.isValidKey()) {
                String verifiedCompressedKey = compressedResult.normalizedKey();
                if (!verifiedCompressedKey.equals(verifiedRawKey)) {
                    deleteVerifiedObjectIfPresent(verifiedCompressedKey);
                }
            }

            storageQuotaService.completeCleanupAndRelease(media.getId());
            return true;
        } catch (Exception ex) {
            log.warn("S3 cleanup failed for mediaId={} (will retry): {}", media.getId(), ex.getMessage());
            storageQuotaService.recordCleanupFailure(media.getId(), ex.getMessage());
            return false;
        }
    }

    private S3KeyNormalizer.NormalizationResult resolveObjectKey(String keyColumn, String legacyUrlColumn) {
        if (keyColumn != null && !keyColumn.isBlank()) {
            return S3KeyNormalizer.normalize(keyColumn, bucketName);
        }
        if (legacyUrlColumn != null && !legacyUrlColumn.isBlank()) {
            return S3KeyNormalizer.normalize(legacyUrlColumn, bucketName);
        }
        return S3KeyNormalizer.NormalizationResult.empty();
    }

    private void deleteVerifiedObjectIfPresent(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalStateException("Verified non-blank S3 object key is required for deletion.");
        }
        if (!objectExistsInS3(objectKey)) {
            return;
        }
        s3Client.deleteObject(DeleteObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .build());
    }

    private boolean objectExistsInS3(String objectKey) {
        try {
            s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucketName)
                    .key(objectKey)
                    .build());
            return true;
        } catch (NoSuchKeyException e) {
            return false;
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return false;
            }
            throw e;
        } catch (SdkException e) {
            throw e;
        }
    }
}
