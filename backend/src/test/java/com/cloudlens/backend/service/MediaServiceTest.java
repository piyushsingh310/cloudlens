package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.DownloadResponse;
import com.cloudlens.backend.dto.PartnerMediaResponse;
import com.cloudlens.backend.dto.UploadRequest;
import com.cloudlens.backend.dto.UploadResponse;
import com.cloudlens.backend.entity.Gallery;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.GalleryVisibility;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.SavedMediaRepository;
import com.cloudlens.backend.security.UserPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MediaServiceTest {

    @Mock
    private MediaUploadRepository mediaUploadRepo;

    @Mock
    private SavedMediaRepository savedMediaRepo;

    @Mock
    private StorageQuotaService storageQuotaService;

    @Mock
    private MediaCleanupService mediaCleanupService;

    @Mock
    private S3Presigner s3Presigner;

    @Mock
    private S3Client s3Client;

    @Mock
    private PresignedPutObjectRequest presignedPutObjectRequest;

    @Mock
    private PresignedGetObjectRequest presignedGetObjectRequest;

    private MediaService mediaService;

    @BeforeEach
    void setUp() {
        mediaService = new MediaService(
                mediaUploadRepo, savedMediaRepo, storageQuotaService, mediaCleanupService, s3Presigner, s3Client
        );
        ReflectionTestUtils.setField(mediaService, "bucketName", "test-bucket");
        ReflectionTestUtils.setField(mediaService, "maxFileSizeBytes", 10L * 1024L * 1024L);
        ReflectionTestUtils.setField(mediaService, "presignExpiryMinutes", 10L);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateAs(User user) {
        UserPrincipal principal = UserPrincipal.create(user);
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @Test
    void testRequestUploadBindsContentLengthAndIfNoneMatchToPresignedPut() throws Exception {
        User partner = new User(10L, "Alice", "alice@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);
        authenticateAs(partner);

        byte[] jpegHeader = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        UploadRequest request = new UploadRequest();
        request.setFileName("photo.jpg");
        request.setFileType("image/jpeg");
        request.setFileSize(2048L);
        request.setFileHeaderBase64(Base64.getEncoder().encodeToString(jpegHeader));

        MediaUpload reserved = new MediaUpload();
        reserved.setId(99L);
        reserved.setUser(partner);
        reserved.setOriginalName("photo.jpg");
        reserved.setFileType("image/jpeg");
        reserved.setOriginalSizeBytes(2048L);
        reserved.setReservedBytes(2048L);
        reserved.setReservationStatus(ReservationStatus.RESERVED);
        reserved.setUploadUrlExpiresAt(LocalDateTime.now().plusMinutes(10));
        reserved.setReservationExpiresAt(LocalDateTime.now().plusMinutes(12));
        reserved.setRawObjectKey("raw/99/abc.jpg");
        reserved.setStatus(UploadStatus.PENDING);

        when(storageQuotaService.reserveUpload(eq(10L), any())).thenReturn(reserved);
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(presignedPutObjectRequest);
        when(presignedPutObjectRequest.url()).thenReturn(URI.create("https://s3.amazonaws.com/test-bucket/raw/99/abc.jpg").toURL());

        UploadResponse response = mediaService.requestUpload(request);

        ArgumentCaptor<PutObjectPresignRequest> captor = ArgumentCaptor.forClass(PutObjectPresignRequest.class);
        verify(s3Presigner).presignPutObject(captor.capture());
        PutObjectRequest signedPut = captor.getValue().putObjectRequest();

        assertEquals(2048L, signedPut.contentLength());
        assertEquals("*", signedPut.ifNoneMatch());
        assertEquals("image/jpeg", signedPut.contentType());
        assertEquals("*", response.getRequiredHeaders().get("If-None-Match"));
        assertEquals("image/jpeg", response.getRequiredHeaders().get("Content-Type"));
        assertEquals(99L, response.getMediaId());
    }

    @Test
    void testRequestUploadRejectsOversizedHeaderPayloadEmptyFileAndInvalidMime() {
        User partner = new User(10L, "Alice", "alice@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);
        authenticateAs(partner);

        UploadRequest empty = new UploadRequest();
        empty.setFileName("photo.jpg");
        empty.setFileType("image/jpeg");
        empty.setFileSize(0L);
        assertThrows(IllegalArgumentException.class, () -> mediaService.requestUpload(empty));

        ReflectionTestUtils.setField(mediaService, "maxFileSizeBytes", 5L * 1024L * 1024L);
        UploadRequest tooBig = new UploadRequest();
        tooBig.setFileName("photo.jpg");
        tooBig.setFileType("image/jpeg");
        tooBig.setFileSize((5L * 1024L * 1024L) + 1L);
        IllegalArgumentException sizeEx = assertThrows(IllegalArgumentException.class, () -> mediaService.requestUpload(tooBig));
        assertTrue(sizeEx.getMessage().contains("5 MiB"), "Error should reflect configured size limit");

        UploadRequest oversizedHeader = new UploadRequest();
        oversizedHeader.setFileName("photo.jpg");
        oversizedHeader.setFileType("image/jpeg");
        oversizedHeader.setFileSize(1024L);
        oversizedHeader.setFileHeaderBase64("A".repeat(40));
        assertThrows(IllegalArgumentException.class, () -> mediaService.requestUpload(oversizedHeader));

        UploadRequest spoofedHeader = new UploadRequest();
        spoofedHeader.setFileName("photo.png");
        spoofedHeader.setFileType("image/png");
        spoofedHeader.setFileSize(1024L);
        spoofedHeader.setFileHeaderBase64(Base64.getEncoder().encodeToString("<html>not-png</html>".getBytes()));
        assertThrows(IllegalArgumentException.class, () -> mediaService.requestUpload(spoofedHeader));

        verifyNoInteractions(storageQuotaService);
    }

    @Test
    void testConfirmUploadMarksInvalidContentPendingCleanupWithoutReleasingQuotaImmediately() throws Exception {
        User partner = new User(10L, "Alice", "alice@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);
        authenticateAs(partner);

        MediaUpload media = new MediaUpload();
        media.setId(55L);
        media.setUser(partner);
        media.setOriginalName("photo.webp");
        media.setFileType("image/webp");
        media.setOriginalSizeBytes(5000L);
        media.setReservedBytes(5000L);
        media.setReservationStatus(ReservationStatus.RESERVED);
        media.setReservationExpiresAt(LocalDateTime.now().plusMinutes(10));
        media.setRawObjectKey("raw/55/uuid.webp");
        media.setStatus(UploadStatus.PENDING);

        when(mediaUploadRepo.findByIdWithGalleryAndUser(55L)).thenReturn(Optional.of(media));
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(5000L).build());

        byte[] invalidBytes = "MZ_NOT_A_WEBP".getBytes();
        ResponseInputStream<GetObjectResponse> badStream = new ResponseInputStream<>(
                GetObjectResponse.builder().build(),
                AbortableInputStream.create(new ByteArrayInputStream(invalidBytes))
        );
        when(s3Client.getObject(any(GetObjectRequest.class))).thenReturn(badStream);

        assertThrows(IllegalArgumentException.class, () -> mediaService.confirmUpload(55L));
        // Must mark PENDING_CLEANUP (deferred until URL expiry + grace) rather than releasing quota immediately
        verify(storageQuotaService).markUploadPendingCleanup(eq(55L), anyString());
        verify(s3Client, never()).deleteObject(any(software.amazon.awssdk.services.s3.model.DeleteObjectRequest.class));
    }

    @Test
    void testConfirmUploadIsIdempotentWithAssignedGallery() throws Exception {
        User partner = new User(10L, "Alice", "alice@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);
        authenticateAs(partner);

        Gallery gallery = new Gallery();
        gallery.setId(7L);
        gallery.setName("Showcase");

        MediaUpload confirmed = new MediaUpload();
        confirmed.setId(56L);
        confirmed.setUser(partner);
        confirmed.setGallery(gallery);
        confirmed.setOriginalName("hero.webp");
        confirmed.setFileType("image/webp");
        confirmed.setOriginalSizeBytes(4096L);
        confirmed.setReservedBytes(4096L);
        confirmed.setReservationStatus(ReservationStatus.RETAINED);
        confirmed.setReceivedAt(LocalDateTime.now());
        confirmed.setRawObjectKey("raw/56/uuid.webp");
        confirmed.setCompressedObjectKey("compressed/56/hero.webp");
        confirmed.setStatus(UploadStatus.PENDING);

        when(mediaUploadRepo.findByIdWithGalleryAndUser(56L)).thenReturn(Optional.of(confirmed));
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presignedGetObjectRequest);
        when(presignedGetObjectRequest.url()).thenReturn(URI.create("https://s3.amazonaws.com/signed-compressed").toURL());

        PartnerMediaResponse response = mediaService.confirmUpload(56L);

        assertEquals(56L, response.getId());
        assertEquals(7L, response.getGalleryId());
        assertEquals("Showcase", response.getGalleryName());
        assertEquals("https://s3.amazonaws.com/signed-compressed", response.getPreviewUrl());
        verifyNoInteractions(s3Client);
    }

    @Test
    void testDeletePartnerMediaMarksPendingCleanupAndDelegatesToSafeCleanup() {
        User partner = new User(10L, "Alice", "alice@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);
        authenticateAs(partner);

        MediaUpload marked = new MediaUpload();
        marked.setId(77L);
        marked.setUser(partner);
        marked.setReservationStatus(ReservationStatus.PENDING_CLEANUP);

        when(storageQuotaService.markPartnerDeletionPendingCleanup(77L, 10L)).thenReturn(marked);

        mediaService.deletePartnerMedia(77L);

        verify(storageQuotaService).markPartnerDeletionPendingCleanup(77L, 10L);
        verify(mediaCleanupService).tryImmediateCleanupIfEligible(marked);
    }

    @Test
    void testDownloadAuthorizedForPublicAndPrivateWithValidShareToken() throws Exception {
        User partner = new User(10L, "Alice", "alice@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);
        User customer = new User(20L, "Bob", "bob@example.com", "hash", Role.CUSTOMER, AuthProvider.LOCAL);
        authenticateAs(customer);

        String rawToken = ShareTokenUtil.generateRawToken();
        Gallery privateGallery = new Gallery();
        privateGallery.setId(3L);
        privateGallery.setPartner(partner);
        privateGallery.setVisibility(GalleryVisibility.PRIVATE);
        privateGallery.setShareTokenHash(ShareTokenUtil.sha256Hex(rawToken));

        MediaUpload media = new MediaUpload();
        media.setId(88L);
        media.setUser(partner);
        media.setGallery(privateGallery);
        media.setOriginalName("secret.png");
        media.setFileType("image/png");
        media.setRawObjectKey("raw/88/abc.png");
        media.setReceivedAt(LocalDateTime.now());
        media.setStatus(UploadStatus.PENDING);

        when(mediaUploadRepo.findByIdWithGalleryAndUser(88L)).thenReturn(Optional.of(media));
        when(savedMediaRepo.findByUserIdAndMediaId(20L, 88L)).thenReturn(Optional.empty());
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(presignedGetObjectRequest);
        when(presignedGetObjectRequest.url()).thenReturn(URI.create("https://s3.amazonaws.com/signed-download").toURL());

        assertThrows(ResponseStatusException.class, () -> mediaService.getAuthorizedDownloadUrl(88L, null));
        assertThrows(ResponseStatusException.class, () -> mediaService.getAuthorizedDownloadUrl(88L, "wrong-token"));

        DownloadResponse allowed = mediaService.getAuthorizedDownloadUrl(88L, rawToken);
        assertEquals("https://s3.amazonaws.com/signed-download", allowed.getDownloadUrl());
        assertEquals("secret.png", allowed.getOriginalName());
    }
}
