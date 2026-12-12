package com.cloudlens.backend.entity;

import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "media_uploads")
public class MediaUpload {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
            name = "user_id",
            nullable = false
    )
    private User user;

    @Column(nullable = false)
    private String originalName;

    @Column(nullable = false)
    private String fileType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UploadStatus status;

    @Column(length = 1000)
    private String rawObjectKey;

    @Column(name = "compressed_object_key", length = 1000)
    private String compressedObjectKey;

    private Double nsfwScore;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "original_size_bytes")
    private Long originalSizeBytes;

    @Column(name = "compressed_size_bytes")
    private Long compressedSizeBytes;

    @Column(name = "reserved_bytes")
    private Long reservedBytes;

    @Enumerated(EnumType.STRING)
    @Column(name = "reservation_status", length = 20)
    private ReservationStatus reservationStatus;

    @Column(name = "reservation_expires_at")
    private LocalDateTime reservationExpiresAt;

    @Column(name = "upload_url_expires_at")
    private LocalDateTime uploadUrlExpiresAt;

    @Column(name = "cleanup_eligible_at")
    private LocalDateTime cleanupEligibleAt;

    @Column(name = "cleanup_lease_until")
    private LocalDateTime cleanupLeaseUntil;

    @Column(name = "cleanup_attempts")
    private Integer cleanupAttempts = 0;

    @Column(name = "last_cleanup_error", length = 500)
    private String lastCleanupError;

    @Column(name = "received_at")
    private LocalDateTime receivedAt;

    @Column(name = "processing_started_at")
    private LocalDateTime processingStartedAt;

    @Column(name = "processing_lease_until")
    private LocalDateTime processingLeaseUntil;

    @Column(name = "processing_attempt_token", length = 64)
    private String processingAttemptToken;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @Column(name = "legacy_raw_url", length = 2000)
    private String legacyRawUrl;

    @Column(name = "legacy_compressed_url", length = 2000)
    private String legacyCompressedUrl;

    @Column(name = "storage_accounting_unresolved")
    private Boolean storageAccountingUnresolved;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "gallery_id")
    private Gallery gallery;

    public MediaUpload() {
    }

    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now();
        createdAt = now;
        updatedAt = now;
        if (status == null) {
            status = UploadStatus.PENDING;
        }
        if (cleanupAttempts == null) {
            cleanupAttempts = 0;
        }
    }

    @PreUpdate
    public void preUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    public String getFileType() {
        return fileType;
    }

    public void setFileType(String fileType) {
        this.fileType = fileType;
    }

    public UploadStatus getStatus() {
        return status;
    }

    public void setStatus(UploadStatus status) {
        this.status = status;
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

    public Double getNsfwScore() {
        return nsfwScore;
    }

    public void setNsfwScore(Double nsfwScore) {
        this.nsfwScore = nsfwScore;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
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

    public ReservationStatus getReservationStatus() {
        return reservationStatus;
    }

    public void setReservationStatus(ReservationStatus reservationStatus) {
        this.reservationStatus = reservationStatus;
    }

    public LocalDateTime getReservationExpiresAt() {
        return reservationExpiresAt;
    }

    public void setReservationExpiresAt(LocalDateTime reservationExpiresAt) {
        this.reservationExpiresAt = reservationExpiresAt;
    }

    public LocalDateTime getUploadUrlExpiresAt() {
        return uploadUrlExpiresAt;
    }

    public void setUploadUrlExpiresAt(LocalDateTime uploadUrlExpiresAt) {
        this.uploadUrlExpiresAt = uploadUrlExpiresAt;
    }

    public LocalDateTime getCleanupEligibleAt() {
        return cleanupEligibleAt;
    }

    public void setCleanupEligibleAt(LocalDateTime cleanupEligibleAt) {
        this.cleanupEligibleAt = cleanupEligibleAt;
    }

    public LocalDateTime getCleanupLeaseUntil() {
        return cleanupLeaseUntil;
    }

    public void setCleanupLeaseUntil(LocalDateTime cleanupLeaseUntil) {
        this.cleanupLeaseUntil = cleanupLeaseUntil;
    }

    public Integer getCleanupAttempts() {
        return cleanupAttempts;
    }

    public void setCleanupAttempts(Integer cleanupAttempts) {
        this.cleanupAttempts = cleanupAttempts;
    }

    public String getLastCleanupError() {
        return lastCleanupError;
    }

    public void setLastCleanupError(String lastCleanupError) {
        this.lastCleanupError = lastCleanupError;
    }

    public LocalDateTime getReceivedAt() {
        return receivedAt;
    }

    public void setReceivedAt(LocalDateTime receivedAt) {
        this.receivedAt = receivedAt;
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

    public String getProcessingAttemptToken() {
        return processingAttemptToken;
    }

    public void setProcessingAttemptToken(String processingAttemptToken) {
        this.processingAttemptToken = processingAttemptToken;
    }

    public LocalDateTime getDeletedAt() {
        return deletedAt;
    }

    public void setDeletedAt(LocalDateTime deletedAt) {
        this.deletedAt = deletedAt;
    }

    public String getLegacyRawUrl() {
        return legacyRawUrl;
    }

    public void setLegacyRawUrl(String legacyRawUrl) {
        this.legacyRawUrl = legacyRawUrl;
    }

    public String getLegacyCompressedUrl() {
        return legacyCompressedUrl;
    }

    public void setLegacyCompressedUrl(String legacyCompressedUrl) {
        this.legacyCompressedUrl = legacyCompressedUrl;
    }

    public Boolean getStorageAccountingUnresolved() {
        return storageAccountingUnresolved;
    }

    public void setStorageAccountingUnresolved(Boolean storageAccountingUnresolved) {
        this.storageAccountingUnresolved = storageAccountingUnresolved;
    }

    public Gallery getGallery() {
        return gallery;
    }

    public void setGallery(Gallery gallery) {
        this.gallery = gallery;
    }
}
