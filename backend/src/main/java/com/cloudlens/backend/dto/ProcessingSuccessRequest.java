package com.cloudlens.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public class ProcessingSuccessRequest {

    @NotBlank(message = "rawObjectKey is required.")
    private String rawObjectKey;

    @NotBlank(message = "compressedObjectKey is required.")
    private String compressedObjectKey;

    @NotNull(message = "originalSizeBytes is required.")
    @Positive(message = "originalSizeBytes must be positive.")
    private Long originalSizeBytes;

    @NotNull(message = "compressedSizeBytes is required.")
    @Positive(message = "compressedSizeBytes must be positive.")
    private Long compressedSizeBytes;

    @NotBlank(message = "attemptToken is required.")
    private String attemptToken;

    private Double nsfwScore;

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

    public String getAttemptToken() {
        return attemptToken;
    }

    public void setAttemptToken(String attemptToken) {
        this.attemptToken = attemptToken;
    }

    public Double getNsfwScore() {
        return nsfwScore;
    }

    public void setNsfwScore(Double nsfwScore) {
        this.nsfwScore = nsfwScore;
    }
}
