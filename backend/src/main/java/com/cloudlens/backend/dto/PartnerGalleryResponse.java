package com.cloudlens.backend.dto;

import com.cloudlens.backend.enums.GalleryVisibility;

import java.time.LocalDateTime;
import java.util.List;

public class PartnerGalleryResponse {
    private Long id;
    private String name;
    private String description;
    private GalleryVisibility visibility;
    private long itemCount;
    private boolean hasActiveShareLink;
    private String shareToken;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private List<PartnerMediaResponse> media;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public GalleryVisibility getVisibility() {
        return visibility;
    }

    public void setVisibility(GalleryVisibility visibility) {
        this.visibility = visibility;
    }

    public long getItemCount() {
        return itemCount;
    }

    public void setItemCount(long itemCount) {
        this.itemCount = itemCount;
    }

    public boolean isHasActiveShareLink() {
        return hasActiveShareLink;
    }

    public void setHasActiveShareLink(boolean hasActiveShareLink) {
        this.hasActiveShareLink = hasActiveShareLink;
    }

    public String getShareToken() {
        return shareToken;
    }

    public void setShareToken(String shareToken) {
        this.shareToken = shareToken;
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

    public List<PartnerMediaResponse> getMedia() {
        return media;
    }

    public void setMedia(List<PartnerMediaResponse> media) {
        this.media = media;
    }
}
