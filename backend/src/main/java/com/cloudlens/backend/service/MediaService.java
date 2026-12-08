package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.CustomerMediaResponse;
import com.cloudlens.backend.dto.DownloadResponse;
import com.cloudlens.backend.dto.PartnerMediaResponse;
import com.cloudlens.backend.dto.PartnerStatsResponse;
import com.cloudlens.backend.dto.UploadRequest;
import com.cloudlens.backend.dto.UploadResponse;
import com.cloudlens.backend.entity.Gallery;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.SavedMedia;
import com.cloudlens.backend.enums.GalleryVisibility;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.exception.StorageQuotaExceededException;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.SavedMediaRepository;
import com.cloudlens.backend.security.AuthenticatedUserHelper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.IOException;
import java.time.Duration;
import java.util.List;

@Service
public class MediaService {

    private static final Logger log = LoggerFactory.getLogger(MediaService.class);

    private final MediaUploadRepository mediaUploadRepo;
    private final SavedMediaRepository savedMediaRepo;
    private final StorageQuotaService storageQuotaService;
    private final S3Presigner s3Presigner;
    private final S3Client s3Client;

    @Value("${aws.s3.bucket-name}")
    private String bucketName;

    @Value("${cloudlens.upload.max-file-size-bytes:10485760}")
    private long maxFileSizeBytes;

    public MediaService(MediaUploadRepository mediaUploadRepo,
                        SavedMediaRepository savedMediaRepo,
                        StorageQuotaService storageQuotaService,
                        S3Presigner s3Presigner,
                        S3Client s3Client) {
        this.mediaUploadRepo = mediaUploadRepo;
        this.savedMediaRepo = savedMediaRepo;
        this.storageQuotaService = storageQuotaService;
        this.s3Presigner = s3Presigner;
        this.s3Client = s3Client;
    }

    public UploadResponse requestUpload(UploadRequest uploadRequest) {
        if (uploadRequest == null) {
            throw new IllegalArgumentException("Upload request is required.");
        }

        Long authenticatedUserId = AuthenticatedUserHelper.requireAuthenticatedUserId();

        ImageValidationUtil.ValidatedUploadMetadata metadata =
                ImageValidationUtil.validateUploadMetadata(
                        uploadRequest.getFileName(),
                        uploadRequest.getFileType(),
                        uploadRequest.getFileSize(),
                        maxFileSizeBytes
                );

        ImageValidationUtil.validateOptionalHeaderBase64(
                uploadRequest.getFileHeaderBase64(),
                metadata.canonicalMimeType()
        );

        MediaUpload savedMedia = storageQuotaService.reserveUpload(authenticatedUserId, metadata);

        try {
            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket(bucketName)
                    .key(savedMedia.getRawObjectKey())
                    .contentType(metadata.canonicalMimeType())
                    .build();

            PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                    .signatureDuration(Duration.ofMinutes(10))
                    .putObjectRequest(putObjectRequest)
                    .build();

            PresignedPutObjectRequest presignedRequest = s3Presigner.presignPutObject(presignRequest);

            UploadResponse response = new UploadResponse();
            response.setMediaId(savedMedia.getId());
            response.setUploadUrl(presignedRequest.url().toString());
            response.setReservedBytes(savedMedia.getReservedBytes());
            response.setExpiresAt(savedMedia.getReservationExpiresAt());
            return response;
        } catch (RuntimeException ex) {
            storageQuotaService.markFailedAndRelease(savedMedia.getId());
            throw ex;
        }
    }

    public PartnerMediaResponse confirmUpload(Long mediaId) {
        Long authenticatedUserId = AuthenticatedUserHelper.requireAuthenticatedUserId();

        MediaUpload media = mediaUploadRepo.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (!media.getUser().getId().equals(authenticatedUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to confirm this upload.");
        }

        if (media.getReservationStatus() == ReservationStatus.RETAINED && media.getReceivedAt() != null) {
            return toPartnerMediaResponse(media);
        }

        if (media.getStatus() == UploadStatus.FAILED || media.getReservationStatus() == ReservationStatus.RELEASED) {
            throw new IllegalArgumentException("Upload reservation is no longer active.");
        }

        HeadObjectResponse head;
        try {
            head = s3Client.headObject(HeadObjectRequest.builder()
                    .bucket(bucketName)
                    .key(media.getRawObjectKey())
                    .build());
        } catch (NoSuchKeyException e) {
            throw new IllegalArgumentException("Uploaded file was not found in S3.");
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                throw new IllegalArgumentException("Uploaded file was not found in S3.");
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to verify uploaded object in S3.");
        }

        long actualSize = head.contentLength() != null ? head.contentLength() : 0L;
        if (actualSize <= 0 || actualSize > maxFileSizeBytes) {
            cleanupInvalidS3Object(media);
            throw new IllegalArgumentException("Uploaded file size is invalid or exceeds 10 MiB.");
        }

        byte[] magicHeader = readObjectHeaderBytes(media.getRawObjectKey());
        if (!ImageValidationUtil.hasValidMagicBytes(magicHeader, media.getFileType())) {
            cleanupInvalidS3Object(media);
            throw new IllegalArgumentException("Uploaded file content does not match a valid JPEG, PNG, or WebP image.");
        }

        try {
            MediaUpload confirmed = storageQuotaService.confirmRetainedUpload(mediaId, actualSize);
            return toPartnerMediaResponse(confirmed);
        } catch (StorageQuotaExceededException ex) {
            cleanupInvalidS3Object(media);
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public List<PartnerMediaResponse> getPartnerMedia() {
        Long authenticatedUserId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        return mediaUploadRepo.findByUserIdWithGalleryOrderByCreatedAtDesc(authenticatedUserId).stream()
                .map(this::toPartnerMediaResponse)
                .toList();
    }

    @Transactional
    public PartnerStatsResponse getPartnerStats() {
        Long authenticatedUserId = AuthenticatedUserHelper.requireAuthenticatedUserId();

        long globalUsed = storageQuotaService.getGlobalUsedBytes();
        long globalQuota = storageQuotaService.getGlobalQuotaBytes();
        long globalRemaining = Math.max(0L, globalQuota - globalUsed);

        PartnerStatsResponse stats = new PartnerStatsResponse();
        stats.setTotalUploads(mediaUploadRepo.countByUserId(authenticatedUserId));
        stats.setPendingUploads(mediaUploadRepo.countByUserIdAndStatus(authenticatedUserId, UploadStatus.PENDING));
        stats.setFailedUploads(mediaUploadRepo.countByUserIdAndStatus(authenticatedUserId, UploadStatus.FAILED));
        stats.setReceivedUploads(mediaUploadRepo.countByUserIdAndReceivedAtIsNotNull(authenticatedUserId));
        stats.setTotalOriginalSizeBytes(mediaUploadRepo.sumConfirmedOriginalSizeBytesByUserId(authenticatedUserId));
        stats.setPartnerReservedBytes(mediaUploadRepo.sumReservedBytesByUserIdAndStatuses(
                authenticatedUserId,
                List.of(ReservationStatus.RESERVED, ReservationStatus.RETAINED)
        ));
        stats.setGlobalStorageUsedBytes(globalUsed);
        stats.setGlobalStorageQuotaBytes(globalQuota);
        stats.setGlobalStorageRemainingBytes(globalRemaining);

        // Phase 4 fields intentionally left null until automated pipeline exists
        stats.setProcessedImages(null);
        stats.setFlaggedImages(null);
        stats.setCompressedStorageBytes(null);
        stats.setStorageSavingsBytes(null);
        return stats;
    }

    @Transactional(readOnly = true)
    public DownloadResponse getAuthorizedDownloadUrl(Long mediaId, String shareToken) {
        Long authenticatedUserId = AuthenticatedUserHelper.requireAuthenticatedUserId();

        MediaUpload media = mediaUploadRepo.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (media.getReceivedAt() == null || media.getStatus() == UploadStatus.FAILED) {
            throw new IllegalArgumentException("Media is not available for download.");
        }

        if (!isAuthorizedForDownload(media, authenticatedUserId, shareToken)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to download this media.");
        }

        String objectKey = resolveDisplayObjectKey(media);
        if (objectKey == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Media storage key not found.");
        }

        String safeAttachmentName = sanitizeDownloadFilename(media.getOriginalName());
        GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .responseContentDisposition("attachment; filename=\"" + safeAttachmentName + "\"")
                .responseContentType(media.getFileType())
                .build();

        GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(10))
                .getObjectRequest(getObjectRequest)
                .build();

        PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
        return new DownloadResponse(media.getId(), media.getOriginalName(), presigned.url().toString());
    }

    public void deletePartnerMedia(Long mediaId) {
        Long authenticatedUserId = AuthenticatedUserHelper.requireAuthenticatedUserId();

        MediaUpload media = mediaUploadRepo.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (!media.getUser().getId().equals(authenticatedUserId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to delete this media.");
        }

        deleteS3ObjectsOrThrow(media);
        storageQuotaService.deleteMediaRecord(mediaId);
    }

    public PartnerMediaResponse toPartnerMediaResponse(MediaUpload media) {
        PartnerMediaResponse dto = new PartnerMediaResponse();
        dto.setId(media.getId());
        dto.setOriginalName(media.getOriginalName());
        dto.setFileType(media.getFileType());
        dto.setOriginalSizeBytes(media.getOriginalSizeBytes());
        dto.setCompressedSizeBytes(media.getCompressedSizeBytes());
        dto.setStatus(media.getStatus());
        dto.setReservationStatus(media.getReservationStatus());
        dto.setUploadedToS3(media.getReceivedAt() != null);
        if (media.getGallery() != null) {
            dto.setGalleryId(media.getGallery().getId());
            dto.setGalleryName(media.getGallery().getName());
        }
        dto.setPreviewUrl(presignPreviewUrlIfAvailable(media));
        dto.setCreatedAt(media.getCreatedAt());
        dto.setUpdatedAt(media.getUpdatedAt());
        return dto;
    }

    public CustomerMediaResponse toCustomerMediaResponse(MediaUpload media) {
        CustomerMediaResponse dto = new CustomerMediaResponse();
        dto.setId(media.getId());
        dto.setOriginalName(media.getOriginalName());
        dto.setFileType(media.getFileType());
        dto.setOriginalSizeBytes(media.getOriginalSizeBytes());
        dto.setCompressedSizeBytes(media.getCompressedSizeBytes());
        dto.setStatus(media.getStatus());
        if (media.getGallery() != null) {
            dto.setGalleryId(media.getGallery().getId());
            dto.setGalleryName(media.getGallery().getName());
            if (media.getGallery().getPartner() != null) {
                dto.setPartnerName(media.getGallery().getPartner().getName());
            }
        }
        dto.setPreviewUrl(presignPreviewUrlIfAvailable(media));
        dto.setCreatedAt(media.getCreatedAt());
        return dto;
    }

    public String presignPreviewUrlIfAvailable(MediaUpload media) {
        if (media.getReceivedAt() == null || media.getStatus() == UploadStatus.FAILED) {
            return null;
        }
        String key = resolveDisplayObjectKey(media);
        if (key == null) {
            return null;
        }
        try {
            GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                    .bucket(bucketName)
                    .key(key)
                    .build();

            GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                    .signatureDuration(Duration.ofMinutes(15))
                    .getObjectRequest(getObjectRequest)
                    .build();

            PresignedGetObjectRequest presigned = s3Presigner.presignGetObject(presignRequest);
            return presigned.url().toString();
        } catch (RuntimeException ex) {
            log.warn("Failed to presign preview URL for mediaId {}: {}", media.getId(), ex.getMessage());
            return null;
        }
    }

    private String resolveDisplayObjectKey(MediaUpload media) {
        // Phase 4 forward compatibility: prefer compressed object key if stored as an S3 key
        String compressed = media.getCompressedS3Url();
        if (compressed != null && !compressed.isBlank()
                && !compressed.startsWith("http://") && !compressed.startsWith("https://")) {
            return compressed;
        }
        return media.getRawObjectKey();
    }

    private boolean isAuthorizedForDownload(MediaUpload media, Long authenticatedUserId, String shareToken) {
        if (media.getUser() != null && media.getUser().getId().equals(authenticatedUserId)) {
            return true;
        }
        Gallery gallery = media.getGallery();
        if (gallery == null) {
            return false;
        }
        if (gallery.getVisibility() == GalleryVisibility.PUBLIC) {
            return true;
        }
        if (gallery.getVisibility() == GalleryVisibility.PRIVATE && gallery.getShareTokenHash() != null) {
            String candidateHash = ShareTokenUtil.sha256Hex(shareToken);
            if (candidateHash != null && gallery.getShareTokenHash().equals(candidateHash)) {
                return true;
            }
            SavedMedia saved = savedMediaRepo.findByUserIdAndMediaId(authenticatedUserId, media.getId()).orElse(null);
            return saved != null && gallery.getShareTokenHash().equals(saved.getShareTokenHash());
        }
        return false;
    }

    private byte[] readObjectHeaderBytes(String objectKey) {
        try (ResponseInputStream<GetObjectResponse> stream = s3Client.getObject(GetObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .range("bytes=0-15")
                .build())) {
            return stream.readAllBytes();
        } catch (IOException | SdkException e) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to read uploaded file header from S3.");
        }
    }

    private void cleanupInvalidS3Object(MediaUpload media) {
        try {
            if (media.getRawObjectKey() != null) {
                s3Client.deleteObject(DeleteObjectRequest.builder()
                        .bucket(bucketName)
                        .key(media.getRawObjectKey())
                        .build());
            }
        } catch (SdkException ex) {
            log.error("Failed to delete rejected S3 object {}: {}", media.getRawObjectKey(), ex.getMessage());
        } finally {
            storageQuotaService.markFailedAndRelease(media.getId());
        }
    }

    private void deleteS3ObjectsOrThrow(MediaUpload media) {
        try {
            if (media.getRawObjectKey() != null && !media.getRawObjectKey().isBlank()) {
                s3Client.deleteObject(DeleteObjectRequest.builder()
                        .bucket(bucketName)
                        .key(media.getRawObjectKey())
                        .build());
            }
            String compressed = media.getCompressedS3Url();
            if (compressed != null && !compressed.isBlank()
                    && !compressed.startsWith("http://") && !compressed.startsWith("https://")
                    && !compressed.equals(media.getRawObjectKey())) {
                s3Client.deleteObject(DeleteObjectRequest.builder()
                        .bucket(bucketName)
                        .key(compressed)
                        .build());
            }
        } catch (SdkException ex) {
            log.error("Failed to delete S3 object for mediaId {}: {}", media.getId(), ex.getMessage());
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Failed to delete media from S3 storage.");
        }
    }

    private String sanitizeDownloadFilename(String name) {
        if (name == null || name.isBlank()) {
            return "cloudlens-media";
        }
        return name.replace("\"", "").replace("\r", "").replace("\n", "");
    }
}
