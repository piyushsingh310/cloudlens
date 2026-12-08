package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.CustomerMediaResponse;
import com.cloudlens.backend.service.SavedMediaService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/saved")
public class SavedMediaController {

    private final SavedMediaService savedMediaService;

    public SavedMediaController(SavedMediaService savedMediaService) {
        this.savedMediaService = savedMediaService;
    }

    @GetMapping
    public List<CustomerMediaResponse> getSavedMedia() {
        return savedMediaService.getSavedMedia();
    }

    @PostMapping("/{mediaId}")
    public ResponseEntity<Void> saveMedia(@PathVariable Long mediaId,
                                          @RequestParam(required = false) String shareToken) {
        savedMediaService.saveMedia(mediaId, shareToken);
        return ResponseEntity.status(HttpStatus.CREATED).build();
    }

    @DeleteMapping("/{mediaId}")
    public ResponseEntity<Void> unsaveMedia(@PathVariable Long mediaId) {
        savedMediaService.unsaveMedia(mediaId);
        return ResponseEntity.noContent().build();
    }
}
