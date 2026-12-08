package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.StorageQuota;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.exception.StorageQuotaExceededException;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.SavedMediaRepository;
import com.cloudlens.backend.repository.StorageQuotaRepository;
import com.cloudlens.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class StorageQuotaService {

    private final StorageQuotaRepository storageQuotaRepository;
    private final MediaUploadRepository mediaUploadRepository;
    private final SavedMediaRepository savedMediaRepository;
    private final UserRepository userRepository;

    @Value("${cloudlens.storage.global-quota-bytes:524288000}")
    private long globalQuotaBytes;

    @Value("${cloudlens.upload.reservation-expiry-minutes:15}")
    private long reservationExpiryMinutes;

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
        releaseExpiredReservationsInternal(LocalDateTime.now());

        long currentlyUsedBytes = mediaUploadRepository.sumActiveReservedBytes();
        if (currentlyUsedBytes + metadata.fileSize() > globalQuotaBytes) {
            throw new StorageQuotaExceededException(
                    "Global storage quota exceeded. Please delete existing media before uploading."
            );
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        LocalDateTime now = LocalDateTime.now();

        MediaUpload mediaUpload = new MediaUpload();
        mediaUpload.setUser(user);
        mediaUpload.setOriginalName(metadata.sanitizedOriginalName());
        mediaUpload.setFileType(metadata.canonicalMimeType());
        mediaUpload.setOriginalSizeBytes(metadata.fileSize());
        mediaUpload.setReservedBytes(metadata.fileSize());
        mediaUpload.setReservationStatus(ReservationStatus.RESERVED);
        mediaUpload.setReservationExpiresAt(now.plusMinutes(reservationExpiryMinutes));
        mediaUpload.setStatus(UploadStatus.PENDING);

        MediaUpload saved = mediaUploadRepository.save(mediaUpload);
        saved.setRawObjectKey(ImageValidationUtil.buildSafeRawObjectKey(saved.getId(), metadata.canonicalExtension()));
        return mediaUploadRepository.save(saved);
    }

    @Transactional
    public MediaUpload confirmRetainedUpload(Long mediaId, long actualObjectSizeBytes) {
        acquireGlobalQuotaLock();
        releaseExpiredReservationsInternal(LocalDateTime.now());

        MediaUpload media = mediaUploadRepository.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (media.getReservationStatus() == ReservationStatus.RETAINED && media.getReceivedAt() != null) {
            return media;
        }

        if (media.getStatus() == UploadStatus.FAILED || media.getReservationStatus() == ReservationStatus.RELEASED) {
            throw new IllegalArgumentException("Upload reservation has already been released.");
        }

        long currentReserved = (media.getReservationStatus() == ReservationStatus.RESERVED
                && media.getReservedBytes() != null) ? media.getReservedBytes() : 0L;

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
        media.setReservationExpiresAt(null);
        media.setReceivedAt(LocalDateTime.now());
        media.setStatus(UploadStatus.PENDING);

        return mediaUploadRepository.save(media);
    }

    @Transactional
    public void markFailedAndRelease(Long mediaId) {
        acquireGlobalQuotaLock();
        mediaUploadRepository.findById(mediaId).ifPresent(media -> {
            media.setStatus(UploadStatus.FAILED);
            media.setReservationStatus(ReservationStatus.RELEASED);
            media.setReservedBytes(0L);
            media.setReservationExpiresAt(null);
            mediaUploadRepository.save(media);
        });
    }

    @Transactional
    public void deleteMediaRecord(Long mediaId) {
        acquireGlobalQuotaLock();
        MediaUpload media = mediaUploadRepository.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));
        savedMediaRepository.deleteByMediaId(mediaId);
        media.setGallery(null);
        mediaUploadRepository.delete(media);
    }

    @Transactional
    public int releaseExpiredReservations() {
        acquireGlobalQuotaLock();
        return releaseExpiredReservationsInternal(LocalDateTime.now());
    }

    @Transactional
    public long getGlobalUsedBytes() {
        acquireGlobalQuotaLock();
        releaseExpiredReservationsInternal(LocalDateTime.now());
        return mediaUploadRepository.sumActiveReservedBytes();
    }

    public long getGlobalQuotaBytes() {
        return globalQuotaBytes;
    }

    private int releaseExpiredReservationsInternal(LocalDateTime cutoff) {
        List<MediaUpload> expired = mediaUploadRepository.findExpiredReservations(cutoff);
        if (expired.isEmpty()) {
            return 0;
        }
        for (MediaUpload media : expired) {
            media.setReservationStatus(ReservationStatus.EXPIRED);
            media.setReservedBytes(0L);
            if (media.getReceivedAt() == null && media.getStatus() == UploadStatus.PENDING) {
                media.setStatus(UploadStatus.FAILED);
            }
        }
        mediaUploadRepository.saveAll(expired);
        return expired.size();
    }

    private void acquireGlobalQuotaLock() {
        if (storageQuotaRepository.findByIdForUpdate(StorageQuota.GLOBAL_ROW_ID).isEmpty()) {
            storageQuotaRepository.insertIfAbsent(StorageQuota.GLOBAL_ROW_ID);
            storageQuotaRepository.findByIdForUpdate(StorageQuota.GLOBAL_ROW_ID)
                    .orElseThrow(() -> new IllegalStateException("Unable to acquire global storage quota lock."));
        }
    }
}
