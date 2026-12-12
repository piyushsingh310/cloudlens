package com.cloudlens.backend.dto;

import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;

public class ProcessingCallbackResponse {

    private Long mediaId;
    private UploadStatus status;
    private ReservationStatus reservationStatus;
    private String rawObjectKey;
    private String compressedObjectKey;
    private Long originalSizeBytes;
    private Long compressedSizeBytes;
    private Long reservedBytes;
    private Double nsfwScore;
    private String attemptToken;
    private boolean idempotentReplay;
    private boolean cleanupScheduled;
    private String message;

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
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

    public String getRawObjectKey() {
        return rawObjectKey;
    }

    public void setRawObjectKey(String rawObjectKey) {
        this.rawObjectKey = rawObjectKey;
    }

    public String getCompressedObjectKey() {
        return compressedObjectKey;
    }

    public void setCompressedObjectKey(String compressedObjectKey) {
        this.compressedObjectKey = compressedObjectKey;
    }

    public Long getOriginalSizeBytes() {
        return originalSizeBytes;
    }

    public void setOriginalSizeBytes(Long originalSizeBytes) {
        this.originalSizeBytes = originalSizeBytes;
    }

    public Long getCompressedSizeBytes() {
        return compressedSizeBytes;
    }

    public void setCompressedSizeBytes(Long compressedSizeBytes) {
        this.compressedSizeBytes = compressedSizeBytes;
    }

    public Long getReservedBytes() {
        return reservedBytes;
    }

    public void setReservedBytes(Long reservedBytes) {
        this.reservedBytes = reservedBytes;
    }

    public Double getNsfwScore() {
        return nsfwScore;
    }

    public void setNsfwScore(Double nsfwScore) {
        this.nsfwScore = nsfwScore;
    }

    public String getAttemptToken() {
        return attemptToken;
    }

    public void setAttemptToken(String attemptToken) {
        this.attemptToken = attemptToken;
    }

    public boolean isIdempotentReplay() {
        return idempotentReplay;
    }

    public void setIdempotentReplay(boolean idempotentReplay) {
        this.idempotentReplay = idempotentReplay;
    }

    public boolean isCleanupScheduled() {
        return cleanupScheduled;
    }

    public void setCleanupScheduled(boolean cleanupScheduled) {
        this.cleanupScheduled = cleanupScheduled;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
