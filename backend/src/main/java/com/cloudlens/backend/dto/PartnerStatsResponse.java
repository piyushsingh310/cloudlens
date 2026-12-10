package com.cloudlens.backend.dto;

public class PartnerStatsResponse {
    private long totalUploads;
    private long pendingUploads;
    private long failedUploads;
    private long receivedUploads;
    private long totalOriginalSizeBytes;
    private long partnerReservedBytes;
    private long globalStorageUsedBytes;
    private long globalStorageQuotaBytes;
    private long globalStorageRemainingBytes;
    private boolean quotaAccountingReliable;
    private long unreconciledLegacyCount;

    // Phase 4 fields remain null until automated processing is implemented
    private Long processedImages;
    private Long flaggedImages;
    private Long compressedStorageBytes;
    private Long storageSavingsBytes;

    public long getTotalUploads() {
        return totalUploads;
    }

    public void setTotalUploads(long totalUploads) {
        this.totalUploads = totalUploads;
    }

    public long getPendingUploads() {
        return pendingUploads;
    }

    public void setPendingUploads(long pendingUploads) {
        this.pendingUploads = pendingUploads;
    }

    public long getFailedUploads() {
        return failedUploads;
    }

    public void setFailedUploads(long failedUploads) {
        this.failedUploads = failedUploads;
    }

    public long getReceivedUploads() {
        return receivedUploads;
    }

    public void setReceivedUploads(long receivedUploads) {
        this.receivedUploads = receivedUploads;
    }

    public long getTotalOriginalSizeBytes() {
        return totalOriginalSizeBytes;
    }

    public void setTotalOriginalSizeBytes(long totalOriginalSizeBytes) {
        this.totalOriginalSizeBytes = totalOriginalSizeBytes;
    }

    public long getPartnerReservedBytes() {
        return partnerReservedBytes;
    }

    public void setPartnerReservedBytes(long partnerReservedBytes) {
        this.partnerReservedBytes = partnerReservedBytes;
    }

    public long getGlobalStorageUsedBytes() {
        return globalStorageUsedBytes;
    }

    public void setGlobalStorageUsedBytes(long globalStorageUsedBytes) {
        this.globalStorageUsedBytes = globalStorageUsedBytes;
    }

    public long getGlobalStorageQuotaBytes() {
        return globalStorageQuotaBytes;
    }

    public void setGlobalStorageQuotaBytes(long globalStorageQuotaBytes) {
        this.globalStorageQuotaBytes = globalStorageQuotaBytes;
    }

    public long getGlobalStorageRemainingBytes() {
        return globalStorageRemainingBytes;
    }

    public void setGlobalStorageRemainingBytes(long globalStorageRemainingBytes) {
        this.globalStorageRemainingBytes = globalStorageRemainingBytes;
    }

    public boolean isQuotaAccountingReliable() {
        return quotaAccountingReliable;
    }

    public void setQuotaAccountingReliable(boolean quotaAccountingReliable) {
        this.quotaAccountingReliable = quotaAccountingReliable;
    }

    public long getUnreconciledLegacyCount() {
        return unreconciledLegacyCount;
    }

    public void setUnreconciledLegacyCount(long unreconciledLegacyCount) {
        this.unreconciledLegacyCount = unreconciledLegacyCount;
    }

    public Long getProcessedImages() {
        return processedImages;
    }

    public void setProcessedImages(Long processedImages) {
        this.processedImages = processedImages;
    }

    public Long getFlaggedImages() {
        return flaggedImages;
    }

    public void setFlaggedImages(Long flaggedImages) {
        this.flaggedImages = flaggedImages;
    }

    public Long getCompressedStorageBytes() {
        return compressedStorageBytes;
    }

    public void setCompressedStorageBytes(Long compressedStorageBytes) {
        this.compressedStorageBytes = compressedStorageBytes;
    }

    public Long getStorageSavingsBytes() {
        return storageSavingsBytes;
    }

    public void setStorageSavingsBytes(Long storageSavingsBytes) {
        this.storageSavingsBytes = storageSavingsBytes;
    }
}
