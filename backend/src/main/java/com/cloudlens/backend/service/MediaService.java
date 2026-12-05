package com.cloudlens.backend.service;

import java.time.Duration;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.cloudlens.backend.dto.UploadRequest;
import com.cloudlens.backend.dto.UploadResponse;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.security.UserPrincipal;

import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

@Service
public class MediaService {

    private final MediaUploadRepository mediaUploadRepo;
    private final UserRepository userRepo;
    private final S3Presigner s3Presigner;

    @Value("${aws.s3.bucket-name}")
    private String bucketName;

    public MediaService(MediaUploadRepository mediaUploadRepo,
                        UserRepository userRepo,
                        S3Presigner s3Presigner) {
        this.mediaUploadRepo = mediaUploadRepo;
        this.userRepo = userRepo;
        this.s3Presigner = s3Presigner;
    }

    public UploadResponse requestUpload(UploadRequest uploadRequest) {

        Long authenticatedUserId = resolveAuthenticatedUserId();

        User user = userRepo.findById(authenticatedUserId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        MediaUpload mediaUpload = new MediaUpload();

        String objectKey = "raw/" + UUID.randomUUID() + "/" + uploadRequest.getFileName();

        PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                .bucket(bucketName)
                .key(objectKey)
                .contentType(uploadRequest.getFileType())
                .build();

        PutObjectPresignRequest presignRequest = PutObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(10))
                .putObjectRequest(putObjectRequest)
                .build();

        PresignedPutObjectRequest presignedRequest = s3Presigner.presignPutObject(presignRequest);

        String uploadUrl = presignedRequest.url().toString();

        mediaUpload.setRawObjectKey(objectKey);
        mediaUpload.setUser(user);
        mediaUpload.setOriginalName(uploadRequest.getFileName());
        mediaUpload.setFileType(uploadRequest.getFileType());
        mediaUpload.setStatus(UploadStatus.PENDING);

        MediaUpload savedMedia = mediaUploadRepo.save(mediaUpload);

        UploadResponse response = new UploadResponse();
        response.setMediaId(savedMedia.getId());
        response.setUploadUrl(uploadUrl);

        return response;
    }

    private Long resolveAuthenticatedUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || !authentication.isAuthenticated() || "anonymousUser".equals(authentication.getPrincipal())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "User is not authenticated");
        }

        if (authentication.getPrincipal() instanceof UserPrincipal userPrincipal) {
            return userPrincipal.getId();
        }

        try {
            return Long.parseLong(authentication.getName());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid authenticated user identity");
        }
    }
}
