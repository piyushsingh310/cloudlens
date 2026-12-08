package com.cloudlens.backend.dto;

import com.cloudlens.backend.enums.GalleryVisibility;

import java.util.List;

public class CustomerGalleryResponse {
    private Long id;
    private String name;
    private String description;
    private String partnerName;
    private GalleryVisibility visibility;
    private long itemCount;
    private List<CustomerMediaResponse> media;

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

    public String getPartnerName() {
        return partnerName;
    }

    public void setPartnerName(String partnerName) {
        this.partnerName = partnerName;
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

    public List<CustomerMediaResponse> getMedia() {
        return media;
    }

    public void setMedia(List<CustomerMediaResponse> media) {
        this.media = media;
    }
}
