package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.UploadRequest;
import com.cloudlens.backend.dto.UploadResponse;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MediaServiceTest {

    @Mock
    private MediaUploadRepository mediaUploadRepo;

    @Mock
    private UserRepository userRepo;

    @Mock
    private S3Presigner s3Presigner;

    @Mock
    private PresignedPutObjectRequest presignedPutObjectRequest;

    private MediaService mediaService;

    @BeforeEach
    void setUp() {
        mediaService = new MediaService(mediaUploadRepo, userRepo, s3Presigner);
        ReflectionTestUtils.setField(mediaService, "bucketName", "test-bucket");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void testRequestUploadAuthenticated() throws Exception {
        User user = new User(10L, "Alice", "alice@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);
        UserPrincipal principal = UserPrincipal.create(user);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(auth);

        UploadRequest request = new UploadRequest();
        request.setFileName("photo.jpg");
        request.setFileType("image/jpeg");
        request.setFileSize(1024L);

        when(userRepo.findById(10L)).thenReturn(Optional.of(user));
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(presignedPutObjectRequest);
        when(presignedPutObjectRequest.url()).thenReturn(URI.create("https://s3.amazonaws.com/test-bucket/raw/photo.jpg").toURL());
        when(mediaUploadRepo.save(any(MediaUpload.class))).thenAnswer(invocation -> {
            MediaUpload upload = invocation.getArgument(0);
            upload.setId(99L);
            return upload;
        });

        UploadResponse response = mediaService.requestUpload(request);

        assertNotNull(response);
        assertEquals(99L, response.getMediaId());
        assertEquals("https://s3.amazonaws.com/test-bucket/raw/photo.jpg", response.getUploadUrl());

        verify(mediaUploadRepo).save(argThat(upload ->
                upload.getUser().getId().equals(10L) &&
                upload.getOriginalName().equals("photo.jpg") &&
                upload.getFileType().equals("image/jpeg") &&
                upload.getStatus() == UploadStatus.PENDING
        ));
    }

    @Test
    void testRequestUploadUnauthenticatedThrowsUnauthorized() {
        SecurityContextHolder.clearContext();

        UploadRequest request = new UploadRequest();
        request.setFileName("photo.jpg");
        request.setFileType("image/jpeg");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class, () -> mediaService.requestUpload(request));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        verify(mediaUploadRepo, never()).save(any());
    }
}
