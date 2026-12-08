package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.CustomerGalleryResponse;
import com.cloudlens.backend.service.GalleryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/galleries")
public class GalleryController {

    private final GalleryService galleryService;

    public GalleryController(GalleryService galleryService) {
        this.galleryService = galleryService;
    }

    @GetMapping("/public")
    public List<CustomerGalleryResponse> getPublicGalleries() {
        return galleryService.getPublicGalleries();
    }

    @GetMapping("/public/{id}")
    public CustomerGalleryResponse getPublicGalleryById(@PathVariable Long id) {
        return galleryService.getPublicGalleryById(id);
    }

    @GetMapping("/shared/{token}")
    public CustomerGalleryResponse getSharedPrivateGallery(@PathVariable String token) {
        return galleryService.getPrivateGalleryByShareToken(token);
    }
}
