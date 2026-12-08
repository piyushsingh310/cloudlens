package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.GalleryRequest;
import com.cloudlens.backend.dto.PartnerGalleryResponse;
import com.cloudlens.backend.dto.PartnerMediaResponse;
import com.cloudlens.backend.dto.PartnerStatsResponse;
import com.cloudlens.backend.service.GalleryService;
import com.cloudlens.backend.service.MediaService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/partner")
public class PartnerController {

    private final MediaService mediaService;
    private final GalleryService galleryService;

    public PartnerController(MediaService mediaService, GalleryService galleryService) {
        this.mediaService = mediaService;
        this.galleryService = galleryService;
    }

    @GetMapping("/media")
    public List<PartnerMediaResponse> getPartnerMedia() {
        return mediaService.getPartnerMedia();
    }

    @GetMapping("/stats")
    public PartnerStatsResponse getPartnerStats() {
        return mediaService.getPartnerStats();
    }

    @GetMapping("/galleries")
    public List<PartnerGalleryResponse> getPartnerGalleries() {
        return galleryService.getPartnerGalleries();
    }

    @PostMapping("/galleries")
    public ResponseEntity<PartnerGalleryResponse> createGallery(@Valid @RequestBody GalleryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(galleryService.createGallery(request));
    }

    @GetMapping("/galleries/{id}")
    public PartnerGalleryResponse getPartnerGalleryDetail(@PathVariable Long id) {
        return galleryService.getPartnerGalleryDetail(id);
    }

    @PutMapping("/galleries/{id}")
    public PartnerGalleryResponse updateGallery(@PathVariable Long id,
                                                @Valid @RequestBody GalleryRequest request) {
        return galleryService.updateGallery(id, request);
    }

    @DeleteMapping("/galleries/{id}")
    public ResponseEntity<Void> deleteGallery(@PathVariable Long id) {
        galleryService.deleteGallery(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/galleries/{id}/share-token")
    public PartnerGalleryResponse regenerateShareToken(@PathVariable Long id) {
        return galleryService.regenerateShareToken(id);
    }

    @DeleteMapping("/galleries/{id}/share-token")
    public ResponseEntity<Void> revokeShareToken(@PathVariable Long id) {
        galleryService.revokeShareToken(id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/galleries/{galleryId}/media/{mediaId}")
    public PartnerMediaResponse assignMediaToGallery(@PathVariable Long galleryId,
                                                     @PathVariable Long mediaId) {
        return galleryService.assignMediaToGallery(galleryId, mediaId);
    }

    @DeleteMapping("/galleries/{galleryId}/media/{mediaId}")
    public PartnerMediaResponse removeMediaFromGallery(@PathVariable Long galleryId,
                                                       @PathVariable Long mediaId) {
        return galleryService.removeMediaFromGallery(galleryId, mediaId);
    }
}
