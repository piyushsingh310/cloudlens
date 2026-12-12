package com.cloudlens.backend.dto;

import jakarta.validation.constraints.NotBlank;

public class ProcessingFailureRequest {

    @NotBlank(message = "rawObjectKey is required.")
    private String rawObjectKey;

    @NotBlank(message = "attemptToken is required.")
    private String attemptToken;

    private String reason;

    private Double nsfwScore;

    public String getRawObjectKey() {
        return rawObjectKey;
    }

    public void setRawObjectKey(String rawObjectKey) {
        this.rawObjectKey = rawObjectKey;
    }

    public String getAttemptToken() {
        return attemptToken;
    }

    public void setAttemptToken(String attemptToken) {
        this.attemptToken = attemptToken;
    }

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Double getNsfwScore() {
        return nsfwScore;
    }

    public void setNsfwScore(Double nsfwScore) {
        this.nsfwScore = nsfwScore;
    }
}
