package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.StorageQuota;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.exception.StorageQuotaExceededException;
import com.cloudlens.backend.exception.UnresolvedStorageAccountingException;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.SavedMediaRepository;
import com.cloudlens.backend.repository.StorageQuotaRepository;
import com.cloudlens.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class StorageQuotaService {

    private final StorageQuotaRepository storageQuotaRepository;
    private final MediaUploadRepository mediaUploadRepository;
    private final SavedMediaRepository savedMediaRepository;
    private final UserRepository userRepository;

    @Value("${aws.s3.bucket-name:}")
    private String bucketName;

    @Value("${cloudlens.storage.global-quota-bytes:524288000}")
    private long globalQuotaBytes;

    @Value("${cloudlens.upload.presign-expiry-minutes:10}")
    private long presignExpiryMinutes;

    @Value("${cloudlens.upload.reservation-expiry-minutes:12}")
    private long reservationExpiryMinutes;

    @Value("${cloudlens.upload.cleanup-grace-period-minutes:2}")
    private long cleanupGracePeriodMinutes;

    public StorageQuotaService(StorageQuotaRepository storageQuotaRepository,
                               MediaUploadRepository mediaUploadRepository,
                               SavedMediaRepository savedMediaRepository,
                               UserRepository userRepository) {
        this.storageQuotaRepository = storageQuotaRepository;
        this.mediaUploadRepository = mediaUploadRepository;
        this.savedMediaRepository = savedMediaRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public MediaUpload reserveUpload(Long userId,
                                     ImageValidationUtil.ValidatedUploadMetadata metadata) {
        acquireGlobalQuotaLock();
        LocalDateTime now = LocalDateTime.now();
        transitionExpiredReservationsInternal(now);

        long unresolvedCount = mediaUploadRepository.countUnreconciledLegacyRecords();
        if (unresolvedCount > 0) {
            throw new UnresolvedStorageAccountingException(
                    "New uploads are blocked because " + unresolvedCount
                            + " existing storage record(s) have unresolved accounting and must be reconciled before uploads can continue."
            );
        }

        long currentlyUsedBytes = mediaUploadRepository.sumActiveReservedBytes();
        if (currentlyUsedBytes + metadata.fileSize() > globalQuotaBytes) {
            throw new StorageQuotaExceededException(
                    "Global storage quota exceeded. Please delete existing media before uploading."
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        LocalDateTime uploadUrlExpiresAt = now.plusMinutes(presignExpiryMinutes);
        LocalDateTime reservationExpiresAt = now.plusMinutes(reservationExpiryMinutes);

        MediaUpload mediaUpload = new MediaUpload();
        mediaUpload.setUser(user);
        mediaUpload.setOriginalName(metadata.sanitizedOriginalName());
        mediaUpload.setFileType(metadata.canonicalMimeType());
        mediaUpload.setOriginalSizeBytes(metadata.fileSize());
        mediaUpload.setReservedBytes(metadata.fileSize());
        mediaUpload.setReservationStatus(ReservationStatus.RESERVED);
        mediaUpload.setStorageAccountingUnresolved(false);
        mediaUpload.setUploadUrlExpiresAt(uploadUrlExpiresAt);
        mediaUpload.setReservationExpiresAt(reservationExpiresAt);
        mediaUpload.setStatus(UploadStatus.PENDING);

        MediaUpload saved = mediaUploadRepository.save(mediaUpload);
        saved.setRawObjectKey(ImageValidationUtil.buildSafeRawObjectKey(saved.getId(), metadata.canonicalExtension()));
        return mediaUploadRepository.save(saved);
    }

    @Transactional
    public MediaUpload confirmRetainedUpload(Long mediaId, long actualObjectSizeBytes) {
        acquireGlobalQuotaLock();
        LocalDateTime now = LocalDateTime.now();
        transitionExpiredReservationsInternal(now);

        MediaUpload media = mediaUploadRepository.findByIdWithGalleryAndUser(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (media.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found");
        }

        if (media.getReservationStatus() == ReservationStatus.RETAINED && media.getReceivedAt() != null) {
            return media;
        }

        if (media.getCleanupLeaseUntil() != null && media.getCleanupLeaseUntil().isAfter(now)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Upload cleanup is currently in progress. Please start a new upload."
            );
        }

        if (media.getReservationStatus() != ReservationStatus.RESERVED) {
            throw new IllegalArgumentException("Upload reservation has expired or is no longer active.");
        }

        long currentReserved = media.getReservedBytes() != null ? media.getReservedBytes() : 0L;
        long totalActiveReserved = mediaUploadRepository.sumActiveReservedBytes();
        long projectedTotal = (totalActiveReserved - currentReserved) + actualObjectSizeBytes;
        if (projectedTotal > globalQuotaBytes) {
            throw new StorageQuotaExceededException(
                    "Global storage quota exceeded while finalizing upload."
            );
        }

        media.setOriginalSizeBytes(actualObjectSizeBytes);
        media.setReservedBytes(actualObjectSizeBytes);
        media.setReservationStatus(ReservationStatus.RETAINED);
        media.setStorageAccountingUnresolved(false);
        media.setReservationExpiresAt(null);
        media.setCleanupEligibleAt(null);
        media.setReceivedAt(now);
        media.setStatus(UploadStatus.PENDING);

        return mediaUploadRepository.save(media);
    }

    @Transactional
    public void releaseImmediatePresignFailure(Long mediaId) {
        acquireGlobalQuotaLock();
        mediaUploadRepository.findById(mediaId).ifPresent(media -> {
            media.setStatus(UploadStatus.FAILED);
            media.setReservationStatus(ReservationStatus.RELEASED);
            media.setStorageAccountingUnresolved(false);
            media.setReservedBytes(0L);
            media.setReservationExpiresAt(null);
            media.setUploadUrlExpiresAt(null);
            media.setCleanupEligibleAt(null);
            mediaUploadRepository.save(media);
        });
    }

    @Transactional
    public void markUploadPendingCleanup(Long mediaId, String reason) {
        acquireGlobalQuotaLock();
        LocalDateTime now = LocalDateTime.now();
        mediaUploadRepository.findById(mediaId).ifPresent(media -> {
            if (media.getReservationStatus() == ReservationStatus.RELEASED) {
                return;
            }
            media.setStatus(UploadStatus.FAILED);
            media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
            media.setReservationExpiresAt(null);
            media.setCleanupEligibleAt(computeCleanupEligibleAt(media.getUploadUrlExpiresAt(), now));
            media.setLastCleanupError(truncateError(reason));
            mediaUploadRepository.save(media);
        });
    }

    @Transactional
    public MediaUpload markPartnerDeletionPendingCleanup(Long mediaId, Long partnerId) {
        acquireGlobalQuotaLock();
        LocalDateTime now = LocalDateTime.now();
        MediaUpload media = mediaUploadRepository.findByIdWithGalleryAndUser(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (!media.getUser().getId().equals(partnerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to delete this media.");
        }

        boolean alreadyDeleted = media.getDeletedAt() != null;
        if (!alreadyDeleted) {
            savedMediaRepository.deleteByMediaId(mediaId);
            media.setGallery(null);
            media.setDeletedAt(now);
            media.setReservationExpiresAt(null);
        } else if (media.getReservationStatus() == ReservationStatus.PENDING_CLEANUP
                || Boolean.TRUE.equals(media.getStorageAccountingUnresolved())) {
            return media;
        }

        if (hasMissingOrAmbiguousStorageKeys(media) || Boolean.TRUE.equals(media.getStorageAccountingUnresolved())) {
            media.setStorageAccountingUnresolved(true);
            if (media.getReservationStatus() == ReservationStatus.RELEASED) {
                media.setReservationStatus(null);
            }
            media.setLastCleanupError("Manual reconciliation required: missing or ambiguous S3 object key.");
            return mediaUploadRepository.save(media);
        }

        if (media.getReservationStatus() != ReservationStatus.PENDING_CLEANUP) {
            media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
            media.setCleanupEligibleAt(computeCleanupEligibleAt(media.getUploadUrlExpiresAt(), now));
        }

        return mediaUploadRepository.save(media);
    }

    @Transactional
    public int transitionExpiredReservations() {
        acquireGlobalQuotaLock();
        return transitionExpiredReservationsInternal(LocalDateTime.now());
    }

    @Transactional
    public List<MediaUpload> claimPendingCleanupBatch(int batchSize) {
        acquireGlobalQuotaLock();
        LocalDateTime now = LocalDateTime.now();
        transitionExpiredReservationsInternal(now);

        List<MediaUpload> claimable = mediaUploadRepository.findClaimablePendingCleanup(
                now,
                PageRequest.of(0, batchSize)
        );
        if (claimable.isEmpty()) {
            return List.of();
        }

        LocalDateTime leaseUntil = now.plusMinutes(5);
        for (MediaUpload item : claimable) {
            item.setCleanupLeaseUntil(leaseUntil);
            int attempts = item.getCleanupAttempts() != null ? item.getCleanupAttempts() : 0;
            item.setCleanupAttempts(attempts + 1);
        }
        return mediaUploadRepository.saveAll(claimable);
    }

    @Transactional
    public boolean claimSingleForImmediateCleanup(Long mediaId) {
        acquireGlobalQuotaLock();
        LocalDateTime now = LocalDateTime.now();
        MediaUpload media = mediaUploadRepository.findById(mediaId).orElse(null);
        if (media == null) {
            return false;
        }
        boolean claimableStatus = media.getReservationStatus() == ReservationStatus.PENDING_CLEANUP
                || (media.getReservationStatus() == ReservationStatus.RELEASED && media.getDeletedAt() != null);
        if (!claimableStatus || Boolean.TRUE.equals(media.getStorageAccountingUnresolved())) {
            return false;
        }
        if (media.getCleanupEligibleAt() != null && media.getCleanupEligibleAt().isAfter(now)) {
            return false;
        }
        if (media.getCleanupLeaseUntil() != null && media.getCleanupLeaseUntil().isAfter(now)) {
            return false;
        }
        media.setCleanupLeaseUntil(now.plusMinutes(5));
        int attempts = media.getCleanupAttempts() != null ? media.getCleanupAttempts() : 0;
        media.setCleanupAttempts(attempts + 1);
        mediaUploadRepository.save(media);
        return true;
    }

    @Transactional
    public void completeCleanupAndRelease(Long mediaId) {
        acquireGlobalQuotaLock();
        MediaUpload media = mediaUploadRepository.findById(mediaId).orElse(null);
        if (media == null) {
            return;
        }
        if (hasMissingOrAmbiguousStorageKeys(media)) {
            markMediaUnresolvedInternal(
                    media,
                    "Manual reconciliation required: cannot release storage without verified S3 object keys."
            );
            return;
        }

        if (media.getDeletedAt() != null) {
            savedMediaRepository.deleteByMediaId(mediaId);
            media.setGallery(null);
            mediaUploadRepository.delete(media);
        } else {
            media.setReservationStatus(ReservationStatus.RELEASED);
            media.setStorageAccountingUnresolved(false);
            media.setReservedBytes(0L);
            media.setCleanupLeaseUntil(null);
            media.setProcessingLeaseUntil(null);
            media.setLastCleanupError(null);
            mediaUploadRepository.save(media);
        }
    }

    @Transactional
    public void recordCleanupFailure(Long mediaId, String errorMessage) {
        acquireGlobalQuotaLock();
        mediaUploadRepository.findById(mediaId).ifPresent(media -> {
            if (media.getReservationStatus() == ReservationStatus.RELEASED && media.getDeletedAt() == null) {
                return;
            }
            if (media.getReservationStatus() != ReservationStatus.PENDING_CLEANUP
                    && media.getReservationStatus() != null) {
                media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
            }
            media.setCleanupLeaseUntil(null);
            media.setLastCleanupError(truncateError(errorMessage));
            mediaUploadRepository.save(media);
        });
    }

    @Transactional
    public void recordCleanupUnresolved(Long mediaId, String errorMessage) {
        acquireGlobalQuotaLock();
        mediaUploadRepository.findById(mediaId).ifPresent(media -> markMediaUnresolvedInternal(media, errorMessage));
    }

    public record ProcessingFailureResult(MediaUpload media, boolean idempotentReplay) {
    }

    @Transactional
    public MediaUpload persistProcessingResult(Long mediaId,
                                               String expectedRawKey,
                                               String compressedKey,
                                               long originalSizeBytes,
                                               long compressedSizeBytes,
                                               Double nsfwScore,
                                               String attemptToken) {
        acquireGlobalQuotaLock();
        MediaUpload media = mediaUploadRepository.findByIdForUpdate(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (media.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.GONE, "Media has been deleted.");
        }

        if (media.getStatus() == UploadStatus.COMPLETED && media.getRawObjectKey() == null) {
            if (!hasMatchingAttemptToken(media, attemptToken)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Stale or invalid processing attempt token."
                );
            }
            if (!compressedKey.equals(media.getCompressedObjectKey())
                    || !Long.valueOf(compressedSizeBytes).equals(media.getCompressedSizeBytes())
                    || !Long.valueOf(originalSizeBytes).equals(media.getOriginalSizeBytes())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Conflicting completion payload for already completed media."
                );
            }
            return media;
        }

        if (media.getStatus() == UploadStatus.FAILED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Media processing has already failed.");
        }

        if (media.getStatus() != UploadStatus.PROCESSING
                || media.getReservationStatus() != ReservationStatus.RETAINED
                || media.getReceivedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Media is not in a valid processing state.");
        }

        if (!hasMatchingAttemptToken(media, attemptToken)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stale or invalid processing attempt token.");
        }

        if (media.getRawObjectKey() == null || !media.getRawObjectKey().equals(expectedRawKey)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Media rawObjectKey does not match active processing record."
            );
        }

        if (media.getCompressedObjectKey() != null && !media.getCompressedObjectKey().equals(compressedKey)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Conflicting compressedObjectKey for media awaiting completion."
            );
        }

        if (media.getCompressedSizeBytes() != null && !media.getCompressedSizeBytes().equals(compressedSizeBytes)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Conflicting compressedSizeBytes for media awaiting completion."
            );
        }

        if (media.getCompressedObjectKey() != null
                && media.getOriginalSizeBytes() != null
                && !media.getOriginalSizeBytes().equals(originalSizeBytes)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Conflicting originalSizeBytes for media awaiting completion."
            );
        }

        long currentReserved = media.getReservedBytes() != null ? media.getReservedBytes() : 0L;
        if (compressedSizeBytes > currentReserved) {
            long totalActiveReserved = mediaUploadRepository.sumActiveReservedBytes();
            long projectedTotal = (totalActiveReserved - currentReserved) + compressedSizeBytes;
            if (projectedTotal > globalQuotaBytes) {
                throw new StorageQuotaExceededException(
                        "Global storage quota exceeded while persisting processed media."
                );
            }
            media.setReservedBytes(compressedSizeBytes);
        }

        media.setCompressedObjectKey(compressedKey);
        media.setOriginalSizeBytes(originalSizeBytes);
        media.setCompressedSizeBytes(compressedSizeBytes);
        if (nsfwScore != null) {
            media.setNsfwScore(nsfwScore);
        }

        return mediaUploadRepository.save(media);
    }

    @Transactional
    public MediaUpload finalizeCompletedProcessing(Long mediaId,
                                                   String compressedKey,
                                                   long compressedSizeBytes,
                                                   String attemptToken) {
        acquireGlobalQuotaLock();
        MediaUpload media = mediaUploadRepository.findByIdForUpdate(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (media.getDeletedAt() != null) {
            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "Media was deleted during processing completion."
            );
        }

        if (media.getStatus() == UploadStatus.COMPLETED && media.getRawObjectKey() == null) {
            if (!hasMatchingAttemptToken(media, attemptToken)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Stale or invalid processing attempt token."
                );
            }
            if (!compressedKey.equals(media.getCompressedObjectKey())
                    || !Long.valueOf(compressedSizeBytes).equals(media.getCompressedSizeBytes())) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Conflicting completion payload for already completed media."
                );
            }
            return media;
        }

        if (media.getStatus() != UploadStatus.PROCESSING
                || media.getReservationStatus() != ReservationStatus.RETAINED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Media state changed before completion could be finalized."
            );
        }

        if (!hasMatchingAttemptToken(media, attemptToken)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stale or invalid processing attempt token.");
        }

        if (!compressedKey.equals(media.getCompressedObjectKey())
                || !Long.valueOf(compressedSizeBytes).equals(media.getCompressedSizeBytes())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Persisted processing metadata does not match completion payload."
            );
        }

        media.setRawObjectKey(null);
        media.setStatus(UploadStatus.COMPLETED);
        media.setReservedBytes(compressedSizeBytes);
        media.setProcessingLeaseUntil(null);
        media.setStorageAccountingUnresolved(false);
        media.setLastCleanupError(null);

        return mediaUploadRepository.save(media);
    }

    @Transactional
    public ProcessingFailureResult markProcessingFailedPendingCleanup(String rawObjectKey,
                                                                      String reason,
                                                                      Double nsfwScore,
                                                                      String attemptToken) {
        acquireGlobalQuotaLock();
        LocalDateTime now = LocalDateTime.now();
        MediaUpload media = mediaUploadRepository.findByRawObjectKeyForUpdate(rawObjectKey)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Media record not found for rawObjectKey."
                ));

        if (media.getDeletedAt() != null) {
            if (media.getStatus() == UploadStatus.FAILED) {
                if (!hasMatchingAttemptToken(media, attemptToken)) {
                    throw new ResponseStatusException(
                            HttpStatus.CONFLICT,
                            "Stale or invalid processing attempt token."
                    );
                }
                return new ProcessingFailureResult(media, true);
            }
            throw new ResponseStatusException(HttpStatus.GONE, "Media has been deleted.");
        }

        if (media.getStatus() == UploadStatus.COMPLETED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot fail media that is already COMPLETED.");
        }

        if (media.getStatus() == UploadStatus.FAILED) {
            if (!hasMatchingAttemptToken(media, attemptToken)) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Stale or invalid processing attempt token."
                );
            }
            return new ProcessingFailureResult(media, true);
        }

        if (media.getStatus() != UploadStatus.PROCESSING
                || media.getReservationStatus() != ReservationStatus.RETAINED
                || media.getReceivedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Media is not in a valid processing state.");
        }

        if (!hasMatchingAttemptToken(media, attemptToken)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stale or invalid processing attempt token.");
        }

        media.setStatus(UploadStatus.FAILED);
        if (nsfwScore != null) {
            media.setNsfwScore(nsfwScore);
        }
        media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
        media.setReservationExpiresAt(null);
        media.setCleanupLeaseUntil(null);
        media.setProcessingLeaseUntil(null);
        media.setCleanupEligibleAt(computeCleanupEligibleAt(media.getUploadUrlExpiresAt(), now));
        String sanitizedReason = (reason != null && !reason.isBlank()) ? reason.trim() : "Processing failed";
        media.setLastCleanupError(truncateError(sanitizedReason));

        MediaUpload saved = mediaUploadRepository.save(media);
        return new ProcessingFailureResult(saved, false);
    }

    private boolean hasMatchingAttemptToken(MediaUpload media, String providedToken) {
        String currentToken = media.getProcessingAttemptToken();
        if (currentToken == null || currentToken.isBlank() || providedToken == null || providedToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                currentToken.getBytes(StandardCharsets.UTF_8),
                providedToken.trim().getBytes(StandardCharsets.UTF_8)
        );
    }

    @Transactional
    public long getGlobalUsedBytes() {
        acquireGlobalQuotaLock();
        transitionExpiredReservationsInternal(LocalDateTime.now());
        return mediaUploadRepository.sumActiveReservedBytes();
    }

    public long getGlobalQuotaBytes() {
        return globalQuotaBytes;
    }

    private void markMediaUnresolvedInternal(MediaUpload media, String errorMessage) {
        media.setStorageAccountingUnresolved(true);
        if (media.getReservationStatus() == ReservationStatus.RELEASED) {
            media.setReservationStatus(null);
        }
        media.setCleanupLeaseUntil(null);
        media.setLastCleanupError(truncateError(errorMessage));
        mediaUploadRepository.save(media);
    }

    private boolean hasMissingOrAmbiguousStorageKeys(MediaUpload media) {
        S3KeyNormalizer.NormalizationResult rawResult = resolveNormalizedResult(
                media.getRawObjectKey(),
                media.getLegacyRawUrl()
        );
        S3KeyNormalizer.NormalizationResult compressedResult = resolveNormalizedResult(
                media.getCompressedObjectKey(),
                media.getLegacyCompressedUrl()
        );
        if (compressedResult.status() == S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS) {
            return true;
        }
        if (rawResult.status() == S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS) {
            return true;
        }
        if (rawResult.isValidKey()) {
            return false;
        }
        return !(media.getStatus() == UploadStatus.COMPLETED && compressedResult.isValidKey());
    }

    private S3KeyNormalizer.NormalizationResult resolveNormalizedResult(String keyColumn, String legacyUrlColumn) {
        if (keyColumn != null && !keyColumn.isBlank()) {
            return S3KeyNormalizer.normalize(keyColumn, bucketName);
        }
        if (legacyUrlColumn != null && !legacyUrlColumn.isBlank()) {
            return S3KeyNormalizer.normalize(legacyUrlColumn, bucketName);
        }
        return S3KeyNormalizer.NormalizationResult.empty();
    }

    private int transitionExpiredReservationsInternal(LocalDateTime now) {
        List<MediaUpload> expired = mediaUploadRepository.findExpiredReservations(now);
        if (expired.isEmpty()) {
            return 0;
        }
        for (MediaUpload media : expired) {
            // Keep reservedBytes intact! Quota may only be released after S3 absence/deletion is verified.
            media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
            media.setReservationExpiresAt(null);
            media.setCleanupEligibleAt(computeCleanupEligibleAt(media.getUploadUrlExpiresAt(), now));
            if (media.getReceivedAt() == null && media.getStatus() == UploadStatus.PENDING) {
                media.setStatus(UploadStatus.FAILED);
            }
        }
        mediaUploadRepository.saveAll(expired);
        return expired.size();
    }

    private LocalDateTime computeCleanupEligibleAt(LocalDateTime uploadUrlExpiresAt, LocalDateTime now) {
        if (uploadUrlExpiresAt == null) {
            return now;
        }
        LocalDateTime eligibleWithGrace = uploadUrlExpiresAt.plusMinutes(cleanupGracePeriodMinutes);
        return eligibleWithGrace.isAfter(now) ? eligibleWithGrace : now;
    }

    private void acquireGlobalQuotaLock() {
        if (storageQuotaRepository.findByIdForUpdate(StorageQuota.GLOBAL_ROW_ID).isEmpty()) {
            storageQuotaRepository.insertIfAbsent(StorageQuota.GLOBAL_ROW_ID);
            storageQuotaRepository.findByIdForUpdate(StorageQuota.GLOBAL_ROW_ID)
                    .orElseThrow(() -> new IllegalStateException("Unable to acquire global storage quota lock."));
        }
    }

    private String truncateError(String message) {
        if (message == null) {
            return null;
        }
        return message.length() <= 500 ? message : message.substring(0, 500);
    }
}
