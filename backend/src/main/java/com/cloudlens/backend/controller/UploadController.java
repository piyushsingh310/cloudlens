package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.DownloadResponse;
import com.cloudlens.backend.dto.PartnerMediaResponse;
import com.cloudlens.backend.dto.UploadRequest;
import com.cloudlens.backend.dto.UploadResponse;
import com.cloudlens.backend.service.MediaService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/media")
public class UploadController {

    private final MediaService mediaService;

    public UploadController(MediaService mediaService) {
        this.mediaService = mediaService;
    }

    @PostMapping("/request-upload")
    public UploadResponse requestUpload(@RequestBody UploadRequest uploadRequest) {
        return mediaService.requestUpload(uploadRequest);
    }

    @PostMapping("/{id}/confirm")
    public PartnerMediaResponse confirmUpload(@PathVariable Long id) {
        return mediaService.confirmUpload(id);
    }

    @GetMapping("/{id}/download")
    public DownloadResponse downloadMedia(@PathVariable Long id,
                                          @RequestParam(required = false) String shareToken) {
        return mediaService.getAuthorizedDownloadUrl(id, shareToken);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteMedia(@PathVariable Long id) {
        mediaService.deletePartnerMedia(id);
        return ResponseEntity.noContent().build();
    }
}
