package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.ProcessingCallbackResponse;
import com.cloudlens.backend.dto.ProcessingClaimRequest;
import com.cloudlens.backend.dto.ProcessingClaimResponse;
import com.cloudlens.backend.dto.ProcessingFailureRequest;
import com.cloudlens.backend.dto.ProcessingSuccessRequest;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.S3Exception;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class MediaProcessingService {

    private static final Logger log = LoggerFactory.getLogger(MediaProcessingService.class);
    private static final long DEFAULT_LEASE_DURATION_SECONDS = 360L;

    public static final String OUTCOME_CLAIMED = "CLAIMED";
    public static final String OUTCOME_RECLAIMED = "RECLAIMED";
    public static final String OUTCOME_ALREADY_PROCESSING = "ALREADY_PROCESSING";
    public static final String OUTCOME_ALREADY_COMPLETED = "ALREADY_COMPLETED";
    public static final String OUTCOME_ALREADY_FAILED = "ALREADY_FAILED";
    public static final String OUTCOME_AWAITING_CONFIRMATION = "AWAITING_CONFIRMATION";
    public static final String OUTCOME_MEDIA_DELETED = "MEDIA_DELETED";
    public static final String OUTCOME_RESERVATION_EXPIRED = "RESERVATION_EXPIRED";
    public static final String OUTCOME_CLEANUP_IN_PROGRESS = "CLEANUP_IN_PROGRESS";

    private final MediaUploadRepository mediaUploadRepository;
    private final StorageQuotaService storageQuotaService;
    private final S3Client s3Client;

    @Value("${aws.s3.bucket-name}")
    private String bucketName;

    @Value("${cloudlens.processing.lease-duration-seconds:360}")
    private long processingLeaseDurationSeconds = DEFAULT_LEASE_DURATION_SECONDS;

    public MediaProcessingService(MediaUploadRepository mediaUploadRepository,
                                  StorageQuotaService storageQuotaService,
                                  S3Client s3Client) {
        this.mediaUploadRepository = mediaUploadRepository;
        this.storageQuotaService = storageQuotaService;
        this.s3Client = s3Client;
    }

    @Transactional
    public ProcessingClaimResponse claimProcessing(ProcessingClaimRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Claim request is required.");
        }
        String rawKey = validatePlainS3Key(request.getRawObjectKey(), "rawObjectKey");

        MediaUpload media = mediaUploadRepository.findByRawObjectKeyForUpdate(rawKey)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Media record not found for rawObjectKey."
                ));

        LocalDateTime now = LocalDateTime.now();

        if (media.getDeletedAt() != null) {
            return buildClaimResponse(media, false, false, OUTCOME_MEDIA_DELETED,
                    "Media has been deleted and must not be processed.");
        }

        if (media.getStatus() == UploadStatus.COMPLETED) {
            return buildClaimResponse(media, false, false, OUTCOME_ALREADY_COMPLETED,
                    "Media processing is already completed.");
        }

        if (media.getStatus() == UploadStatus.FAILED) {
            return buildClaimResponse(media, false, false, OUTCOME_ALREADY_FAILED,
                    "Media processing has already failed.");
        }

        if (media.getStatus() == UploadStatus.PROCESSING) {
            boolean leaseExpired = media.getProcessingLeaseUntil() != null
                    && !media.getProcessingLeaseUntil().isAfter(now);
            if (!leaseExpired) {
                return buildClaimResponse(media, false, false, OUTCOME_ALREADY_PROCESSING,
                        "Media is currently being processed under an active lease.");
            }
            media.setProcessingStartedAt(now);
            media.setProcessingLeaseUntil(now.plusSeconds(effectiveLeaseDurationSeconds()));
            media.setProcessingAttemptToken(generateAttemptToken());
            MediaUpload reclaimed = mediaUploadRepository.save(media);
            String message = hasPersistedCompressedResult(reclaimed)
                    ? "Expired processing lease reclaimed; compressed result already persisted, resume finalization."
                    : "Expired processing lease reclaimed for processing.";
            return buildClaimResponse(reclaimed, true, false, OUTCOME_RECLAIMED, message);
        }

        ReservationStatus reservationStatus = media.getReservationStatus();
        if (reservationStatus == null
                || reservationStatus == ReservationStatus.PENDING_CLEANUP
                || reservationStatus == ReservationStatus.RELEASED
                || reservationStatus == ReservationStatus.EXPIRED) {
            return buildClaimResponse(media, false, false, OUTCOME_RESERVATION_EXPIRED,
                    "Upload reservation has expired or is scheduled for cleanup.");
        }

        if (reservationStatus == ReservationStatus.RESERVED) {
            if (media.getReservationExpiresAt() != null && media.getReservationExpiresAt().isBefore(now)) {
                return buildClaimResponse(media, false, false, OUTCOME_RESERVATION_EXPIRED,
                        "Upload reservation has expired before confirmation.");
            }
            return buildClaimResponse(media, false, true, OUTCOME_AWAITING_CONFIRMATION,
                    "Upload has not been confirmed by the client yet; retry shortly.");
        }

        if (media.getReceivedAt() == null) {
            return buildClaimResponse(media, false, true, OUTCOME_AWAITING_CONFIRMATION,
                    "Upload confirmation timestamp is not yet recorded; retry shortly.");
        }

        if (media.getCleanupLeaseUntil() != null && media.getCleanupLeaseUntil().isAfter(now)) {
            return buildClaimResponse(media, false, false, OUTCOME_CLEANUP_IN_PROGRESS,
                    "Upload cleanup is currently in progress.");
        }

        media.setStatus(UploadStatus.PROCESSING);
        media.setProcessingStartedAt(now);
        media.setProcessingLeaseUntil(now.plusSeconds(effectiveLeaseDurationSeconds()));
        media.setProcessingAttemptToken(generateAttemptToken());
        MediaUpload saved = mediaUploadRepository.save(media);
        return buildClaimResponse(saved, true, false, OUTCOME_CLAIMED,
                "Media claimed for processing.");
    }

    public ProcessingCallbackResponse completeProcessing(ProcessingSuccessRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Completion request is required.");
        }
        String rawKey = validatePlainS3Key(request.getRawObjectKey(), "rawObjectKey");
        String compressedKey = validatePlainS3Key(request.getCompressedObjectKey(), "compressedObjectKey");
        if (rawKey.equals(compressedKey)) {
            throw new IllegalArgumentException("compressedObjectKey must differ from rawObjectKey.");
        }
        long originalSizeBytes = requirePositiveSize(request.getOriginalSizeBytes(), "originalSizeBytes");
        long compressedSizeBytes = requirePositiveSize(request.getCompressedSizeBytes(), "compressedSizeBytes");
        String attemptToken = requireNonBlank(request.getAttemptToken(), "attemptToken");
        validateOptionalNsfwScore(request.getNsfwScore());

        MediaUpload existing = mediaUploadRepository.findByRawObjectKey(rawKey).orElse(null);
        if (existing == null) {
            MediaUpload completedByCompressed = mediaUploadRepository.findByCompressedObjectKey(compressedKey)
                    .orElse(null);
            if (completedByCompressed != null
                    && completedByCompressed.getDeletedAt() == null
                    && completedByCompressed.getStatus() == UploadStatus.COMPLETED
                    && completedByCompressed.getRawObjectKey() == null) {
                requireMatchingAttemptToken(completedByCompressed, attemptToken);
                validateCompletedReplayPayload(completedByCompressed, compressedKey, originalSizeBytes, compressedSizeBytes);
                return toCallbackResponse(completedByCompressed, true, false,
                        "Processing already completed.");
            }
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Media record not found for rawObjectKey.");
        }

        if (existing.getDeletedAt() != null) {
            throw new ResponseStatusException(HttpStatus.GONE, "Media has been deleted.");
        }

        if (existing.getStatus() == UploadStatus.COMPLETED && existing.getRawObjectKey() == null) {
            requireMatchingAttemptToken(existing, attemptToken);
            validateCompletedReplayPayload(existing, compressedKey, originalSizeBytes, compressedSizeBytes);
            return toCallbackResponse(existing, true, false, "Processing already completed.");
        }

        if (existing.getStatus() == UploadStatus.FAILED) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Media processing has already failed.");
        }

        if (existing.getStatus() != UploadStatus.PROCESSING
                || existing.getReservationStatus() != ReservationStatus.RETAINED
                || existing.getReceivedAt() == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Media is not in a valid processing state.");
        }

        requireMatchingAttemptToken(existing, attemptToken);
        if (hasPersistedCompressedResult(existing)) {
            validateCompletedReplayPayload(existing, compressedKey, originalSizeBytes, compressedSizeBytes);
        }

        // 1. Verify compressed object exists in S3 and matches the reported size before any DB mutation.
        verifyCompressedObjectInS3(compressedKey, compressedSizeBytes);

        // 2. Persist processing metadata safely under the global quota lock (keeping rawObjectKey and PROCESSING until raw deletion).
        MediaUpload persisted = storageQuotaService.persistProcessingResult(
                existing.getId(),
                rawKey,
                compressedKey,
                originalSizeBytes,
                compressedSizeBytes,
                request.getNsfwScore(),
                attemptToken
        );
        if (persisted.getStatus() == UploadStatus.COMPLETED && persisted.getRawObjectKey() == null) {
            return toCallbackResponse(persisted, true, false, "Processing already completed.");
        }

        // 3. Delete original raw S3 object only after compressed object verification and DB persistence succeed.
        deleteRawObjectFromS3(persisted.getId(), rawKey);

        // 4. Only after raw deletion succeeds: null out rawObjectKey, mark COMPLETED, and reconcile reservation to compressed size.
        MediaUpload completed = storageQuotaService.finalizeCompletedProcessing(
                persisted.getId(),
                compressedKey,
                compressedSizeBytes,
                attemptToken
        );
        return toCallbackResponse(completed, false, false,
                "Processing completed and original raw object cleaned up.");
    }

    public ProcessingCallbackResponse failProcessing(ProcessingFailureRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Failure request is required.");
        }
        String rawKey = validatePlainS3Key(request.getRawObjectKey(), "rawObjectKey");
        String attemptToken = requireNonBlank(request.getAttemptToken(), "attemptToken");
        validateOptionalNsfwScore(request.getNsfwScore());

        StorageQuotaService.ProcessingFailureResult result = storageQuotaService.markProcessingFailedPendingCleanup(
                rawKey,
                request.getReason(),
                request.getNsfwScore(),
                attemptToken
        );
        MediaUpload media = result.media();
        boolean cleanupScheduled = media.getReservationStatus() == ReservationStatus.PENDING_CLEANUP;
        String message = result.idempotentReplay()
                ? "Processing failure already recorded."
                : "Processing marked FAILED and raw object scheduled for cleanup.";
        return toCallbackResponse(media, result.idempotentReplay(), cleanupScheduled, message);
    }

    private void verifyCompressedObjectInS3(String compressedKey, long expectedSizeBytes) {
        HeadObjectResponse head;
        try {
            head = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucketName)
                    .key(compressedKey)
                    .build());
        } catch (NoSuchKeyException ex) {
            throw new IllegalArgumentException("Compressed object was not found in S3.");
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                throw new IllegalArgumentException("Compressed object was not found in S3.");
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to verify compressed object in S3.");
        } catch (SdkException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to verify compressed object in S3.");
        }

        Long actualSize = head.contentLength();
        if (actualSize == null || actualSize != expectedSizeBytes) {
            throw new IllegalArgumentException("Compressed object size in S3 does not match reported compressedSizeBytes.");
        }
    }

    private void deleteRawObjectFromS3(Long mediaId, String rawKey) {
        try {
            s3Client.deleteObject(DeleteObjectRequest.builder()
                    .bucket(bucketName)
                    .key(rawKey)
                    .build());
        } catch (NoSuchKeyException ex) {
            // Raw object is already absent; safe to finalize completion.
        } catch (S3Exception ex) {
            if (ex.statusCode() == 404) {
                return;
            }
            log.warn("Failed to delete raw S3 object for mediaId={}: {}", mediaId, ex.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Failed to delete original object from S3; retry completion."
            );
        } catch (SdkException ex) {
            log.warn("Failed to delete raw S3 object for mediaId={}: {}", mediaId, ex.getMessage());
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Failed to delete original object from S3; retry completion."
            );
        }
    }

    private void validateCompletedReplayPayload(MediaUpload completed,
                                                String compressedKey,
                                                long originalSizeBytes,
                                                long compressedSizeBytes) {
        if (!compressedKey.equals(completed.getCompressedObjectKey())
                || !Long.valueOf(compressedSizeBytes).equals(completed.getCompressedSizeBytes())
                || !Long.valueOf(originalSizeBytes).equals(completed.getOriginalSizeBytes())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Conflicting completion payload for already completed media."
            );
        }
    }

    private String validatePlainS3Key(String rawValue, String fieldName) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required.");
        }
        String trimmed = rawValue.trim();
        if (trimmed.contains("://")) {
            throw new IllegalArgumentException(fieldName + " must be a plain S3 object key, not a URL.");
        }
        S3KeyNormalizer.NormalizationResult result = S3KeyNormalizer.normalize(trimmed, bucketName);
        if (!result.isValidKey()) {
            throw new IllegalArgumentException(fieldName + " is invalid: " + result.reason());
        }
        return result.normalizedKey();
    }

    private long requirePositiveSize(Long size, String fieldName) {
        if (size == null || size <= 0) {
            throw new IllegalArgumentException(fieldName + " must be greater than zero.");
        }
        return size;
    }

    private void validateOptionalNsfwScore(Double nsfwScore) {
        if (nsfwScore == null) {
            return;
        }
        if (!Double.isFinite(nsfwScore) || nsfwScore < 0.0 || nsfwScore > 1.0) {
            throw new IllegalArgumentException("nsfwScore must be a finite value between 0.0 and 1.0.");
        }
    }

    private void requireMatchingAttemptToken(MediaUpload media, String providedToken) {
        String currentToken = media.getProcessingAttemptToken();
        if (currentToken == null || currentToken.isBlank() || providedToken == null || providedToken.isBlank()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stale or invalid processing attempt token.");
        }
        boolean matches = MessageDigest.isEqual(
                currentToken.getBytes(StandardCharsets.UTF_8),
                providedToken.trim().getBytes(StandardCharsets.UTF_8)
        );
        if (!matches) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Stale or invalid processing attempt token.");
        }
    }

    private boolean hasPersistedCompressedResult(MediaUpload media) {
        return media.getCompressedObjectKey() != null
                && !media.getCompressedObjectKey().isBlank()
                && media.getOriginalSizeBytes() != null
                && media.getCompressedSizeBytes() != null;
    }

    private long effectiveLeaseDurationSeconds() {
        return processingLeaseDurationSeconds > 0 ? processingLeaseDurationSeconds : DEFAULT_LEASE_DURATION_SECONDS;
    }

    private String generateAttemptToken() {
        return UUID.randomUUID().toString();
    }

    private String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " is required.");
        }
        return value.trim();
    }

    private ProcessingClaimResponse buildClaimResponse(MediaUpload media,
                                                       boolean claimed,
                                                       boolean retryable,
                                                       String outcome,
                                                       String message) {
        ProcessingClaimResponse response = new ProcessingClaimResponse();
        response.setClaimed(claimed);
        response.setRetryable(retryable);
        response.setOutcome(outcome);
        response.setMediaId(media.getId());
        response.setRawObjectKey(media.getRawObjectKey());
        response.setFileType(media.getFileType());
        response.setOriginalSizeBytes(media.getOriginalSizeBytes());
        response.setStatus(media.getStatus());
        response.setReservationStatus(media.getReservationStatus());
        response.setProcessingStartedAt(media.getProcessingStartedAt());
        response.setProcessingLeaseUntil(media.getProcessingLeaseUntil());
        if (claimed) {
            response.setAttemptToken(media.getProcessingAttemptToken());
            boolean finalizationPending = hasPersistedCompressedResult(media);
            response.setFinalizationPending(finalizationPending);
            if (finalizationPending) {
                response.setCompressedObjectKey(media.getCompressedObjectKey());
                response.setCompressedSizeBytes(media.getCompressedSizeBytes());
            }
        } else {
            response.setAttemptToken(null);
            response.setFinalizationPending(false);
        }
        response.setMessage(message);
        return response;
    }

    private ProcessingCallbackResponse toCallbackResponse(MediaUpload media,
                                                          boolean idempotentReplay,
                                                          boolean cleanupScheduled,
                                                          String message) {
        ProcessingCallbackResponse response = new ProcessingCallbackResponse();
        response.setMediaId(media.getId());
        response.setStatus(media.getStatus());
        response.setReservationStatus(media.getReservationStatus());
        response.setRawObjectKey(media.getRawObjectKey());
        response.setCompressedObjectKey(media.getCompressedObjectKey());
        response.setOriginalSizeBytes(media.getOriginalSizeBytes());
        response.setCompressedSizeBytes(media.getCompressedSizeBytes());
        response.setReservedBytes(media.getReservedBytes());
        response.setNsfwScore(media.getNsfwScore());
        response.setAttemptToken(media.getProcessingAttemptToken());
        response.setIdempotentReplay(idempotentReplay);
        response.setCleanupScheduled(cleanupScheduled);
        response.setMessage(message);
        return response;
    }
}
