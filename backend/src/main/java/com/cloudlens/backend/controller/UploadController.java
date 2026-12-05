package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.UploadRequest;
import com.cloudlens.backend.dto.UploadResponse;
import com.cloudlens.backend.service.MediaService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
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

}