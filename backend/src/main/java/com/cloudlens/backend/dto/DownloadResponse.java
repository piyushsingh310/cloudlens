package com.cloudlens.backend.dto;

public class DownloadResponse {
    private Long mediaId;
    private String originalName;
    private String downloadUrl;

    public DownloadResponse() {
    }

    public DownloadResponse(Long mediaId, String originalName, String downloadUrl) {
        this.mediaId = mediaId;
        this.originalName = originalName;
        this.downloadUrl = downloadUrl;
    }

    public Long getMediaId() {
        return mediaId;
    }

    public void setMediaId(Long mediaId) {
        this.mediaId = mediaId;
    }

    public String getOriginalName() {
        return originalName;
    }

    public void setOriginalName(String originalName) {
        this.originalName = originalName;
    }

    public String getDownloadUrl() {
        return downloadUrl;
    }

    public void setDownloadUrl(String downloadUrl) {
        this.downloadUrl = downloadUrl;
    }
}
