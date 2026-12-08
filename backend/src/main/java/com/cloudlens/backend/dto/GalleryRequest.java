package com.cloudlens.backend.dto;

import com.cloudlens.backend.enums.GalleryVisibility;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class GalleryRequest {

    @NotBlank(message = "Gallery name is required")
    @Size(max = 120, message = "Gallery name cannot exceed 120 characters")
    private String name;

    @Size(max = 500, message = "Description cannot exceed 500 characters")
    private String description;

    @NotNull(message = "Visibility is required (PUBLIC or PRIVATE)")
    private GalleryVisibility visibility;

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
}
