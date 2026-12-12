package com.cloudlens.backend.dto;

import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;

import java.time.LocalDateTime;

public class ProcessingClaimResponse {

    private boolean claimed;
    private boolean retryable;
    private String outcome;
    private Long mediaId;
    private String rawObjectKey;
    private String fileType;
    private Long originalSizeBytes;
    private UploadStatus status;
    private ReservationStatus reservationStatus;
    private String attemptToken;
    private LocalDateTime processingStartedAt;
    private LocalDateTime processingLeaseUntil;
    private boolean finalizationPending;
    private String compressedObjectKey;
    private Long compressedSizeBytes;
    private String message;

    public boolean isClaimed() {
        return claimed;
    }

    public void setClaimed(boolean claimed) {
        this.claimed = claimed;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public void setRetryable(boolean retryable) {
        this.retryable = retryable;
    }

    public String getOutcome() {
        return outcome;
    }

    public void setOutcome(String outcome) {
        this.outcome = outcome;
    }

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
    }

    public String getRawObjectKey() {
        return rawObjectKey;
    }

    public void setRawObjectKey(String rawObjectKey) {
        this.rawObjectKey = rawObjectKey;
    }

    public String getFileType() {
        return fileType;
    }

    public void setFileType(String fileType) {
        this.fileType = fileType;
    }

    public Long getOriginalSizeBytes() {
        return originalSizeBytes;
    }

    public void setOriginalSizeBytes(Long originalSizeBytes) {
        this.originalSizeBytes = originalSizeBytes;
    }

    public UploadStatus getStatus() {
        return status;
    }

    public void setStatus(UploadStatus status) {
        this.status = status;
    }

    public ReservationStatus getReservationStatus() {
        return reservationStatus;
    }

    public void setReservationStatus(ReservationStatus reservationStatus) {
        this.reservationStatus = reservationStatus;
    }

    public String getAttemptToken() {
        return attemptToken;
    }

    public void setAttemptToken(String attemptToken) {
        this.attemptToken = attemptToken;
    }

    public LocalDateTime getProcessingStartedAt() {
        return processingStartedAt;
    }

    public void setProcessingStartedAt(LocalDateTime processingStartedAt) {
        this.processingStartedAt = processingStartedAt;
    }

    public LocalDateTime getProcessingLeaseUntil() {
        return processingLeaseUntil;
    }

    public void setProcessingLeaseUntil(LocalDateTime processingLeaseUntil) {
        this.processingLeaseUntil = processingLeaseUntil;
    }

    public boolean isFinalizationPending() {
        return finalizationPending;
    }

    public void setFinalizationPending(boolean finalizationPending) {
        this.finalizationPending = finalizationPending;
    }

    public String getCompressedObjectKey() {
        return compressedObjectKey;
    }

    public void setCompressedObjectKey(String compressedObjectKey) {
        this.compressedObjectKey = compressedObjectKey;
    }

    public Long getCompressedSizeBytes() {
        return compressedSizeBytes;
    }

    public void setCompressedSizeBytes(Long compressedSizeBytes) {
        this.compressedSizeBytes = compressedSizeBytes;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
