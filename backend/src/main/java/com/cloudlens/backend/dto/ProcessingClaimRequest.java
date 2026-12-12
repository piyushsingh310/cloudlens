package com.cloudlens.backend.dto;

import jakarta.validation.constraints.NotBlank;

public class ProcessingClaimRequest {

    @NotBlank(message = "rawObjectKey is required.")
    private String rawObjectKey;

    public String getRawObjectKey() {
        return rawObjectKey;
    }

    public void setRawObjectKey(String rawObjectKey) {
        this.rawObjectKey = rawObjectKey;
    }
}
