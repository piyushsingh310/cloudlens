package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LegacyStorageReconciliationServiceTest {

    @Mock
    private MediaUploadRepository mediaUploadRepository;

    @Mock
    private S3Client s3Client;

    @Test
    void testReconcilesExistingAbsentAndUnrecoverableLegacyRecordsSafely() {
        LegacyStorageReconciliationService service =
                new LegacyStorageReconciliationService(mediaUploadRepository, s3Client);
        ReflectionTestUtils.setField(service, "bucketName", "test-bucket");

        User user = new User(1L, "Legacy", "legacy@example.com", "h", Role.PARTNER, AuthProvider.LOCAL);

        MediaUpload existingInS3 = new MediaUpload();
        existingInS3.setId(1L);
        existingInS3.setUser(user);
        existingInS3.setRawObjectKey("raw/uuid/cat.png");
        existingInS3.setStatus(UploadStatus.PENDING);
        existingInS3.setCreatedAt(LocalDateTime.now().minusDays(2));

        MediaUpload absentInS3 = new MediaUpload();
        absentInS3.setId(2L);
        absentInS3.setUser(user);
        absentInS3.setRawObjectKey("raw/uuid/missing.jpg");
        absentInS3.setStatus(UploadStatus.PENDING);

        MediaUpload missingKey = new MediaUpload();
        missingKey.setId(3L);
        missingKey.setUser(user);
        missingKey.setRawObjectKey(null);
        missingKey.setStatus(UploadStatus.PENDING);

        when(mediaUploadRepository.findUnreconciledLegacyRecords())
                .thenReturn(List.of(existingInS3, absentInS3, missingKey));
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "raw/uuid/cat.png".equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(54321L).build());
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "raw/uuid/missing.jpg".equals(req.key()))))
                .thenThrow(NoSuchKeyException.builder().message("Not found").build());

        LegacyStorageReconciliationService.ReconciliationSummary summary = service.reconcileLegacyRecords();

        assertEquals(3, summary.totalInspected());
        assertEquals(1, summary.retainedInS3());
        assertEquals(1, summary.absentInS3Released());
        assertEquals(1, summary.unrecoverableKeyCount());
        assertEquals(0, summary.s3LookupErrorCount());

        assertEquals(54321L, existingInS3.getOriginalSizeBytes());
        assertEquals(54321L, existingInS3.getReservedBytes());
        assertEquals(ReservationStatus.RETAINED, existingInS3.getReservationStatus());
        assertEquals(Boolean.FALSE, existingInS3.getStorageAccountingUnresolved());

        assertEquals(0L, absentInS3.getReservedBytes());
        assertEquals(ReservationStatus.RELEASED, absentInS3.getReservationStatus());
        assertEquals(UploadStatus.FAILED, absentInS3.getStatus());
        assertEquals(Boolean.FALSE, absentInS3.getStorageAccountingUnresolved());

        assertNull(missingKey.getReservationStatus());
        assertNull(missingKey.getReservedBytes());
        assertEquals(Boolean.TRUE, missingKey.getStorageAccountingUnresolved());
    }

    @Test
    void testNormalizesLegacyUrlsAndNeverMarksAmbiguousUrlsReleased() {
        LegacyStorageReconciliationService service =
                new LegacyStorageReconciliationService(mediaUploadRepository, s3Client);
        ReflectionTestUtils.setField(service, "bucketName", "test-bucket");

        User user = new User(1L, "Legacy", "legacy@example.com", "h", Role.PARTNER, AuthProvider.LOCAL);

        MediaUpload legacyCompressedPresent = new MediaUpload();
        legacyCompressedPresent.setId(10L);
        legacyCompressedPresent.setUser(user);
        legacyCompressedPresent.setLegacyRawUrl("https://s3.ap-south-1.amazonaws.com/test-bucket/raw/10/pic.jpg?v=1#frag");
        legacyCompressedPresent.setLegacyCompressedUrl("https://test-bucket.s3.ap-south-1.amazonaws.com/compressed/10/pic.webp?sig=abc");
        legacyCompressedPresent.setStatus(UploadStatus.COMPLETED);

        MediaUpload ambiguousUrl = new MediaUpload();
        ambiguousUrl.setId(11L);
        ambiguousUrl.setUser(user);
        ambiguousUrl.setLegacyRawUrl("https://unrelated-cdn.example.com/uploads/pic.jpg");
        ambiguousUrl.setReservationStatus(ReservationStatus.RELEASED);
        ambiguousUrl.setStatus(UploadStatus.PENDING);

        MediaUpload ambiguousCompressed = new MediaUpload();
        ambiguousCompressed.setId(12L);
        ambiguousCompressed.setUser(user);
        ambiguousCompressed.setRawObjectKey("raw/12/ok.jpg");
        ambiguousCompressed.setCompressedObjectKey("https://other-bucket.s3.ap-south-1.amazonaws.com/compressed/12/ok.webp");
        ambiguousCompressed.setStatus(UploadStatus.COMPLETED);

        when(mediaUploadRepository.findUnreconciledLegacyRecords())
                .thenReturn(List.of(legacyCompressedPresent, ambiguousUrl, ambiguousCompressed));
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "raw/10/pic.jpg".equals(req.key()))))
                .thenThrow(NoSuchKeyException.builder().message("Raw already cleaned").build());
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "compressed/10/pic.webp".equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(12345L).build());

        LegacyStorageReconciliationService.ReconciliationSummary summary = service.reconcileLegacyRecords();

        assertEquals(3, summary.totalInspected());
        assertEquals(1, summary.retainedInS3());
        assertEquals(0, summary.absentInS3Released());
        assertEquals(2, summary.unrecoverableKeyCount());

        // Legacy compressed object counted even though raw object was 404
        assertEquals("raw/10/pic.jpg", legacyCompressedPresent.getRawObjectKey());
        assertEquals("compressed/10/pic.webp", legacyCompressedPresent.getCompressedObjectKey());
        assertEquals(12345L, legacyCompressedPresent.getReservedBytes());
        assertEquals(ReservationStatus.RETAINED, legacyCompressedPresent.getReservationStatus());
        assertEquals(Boolean.FALSE, legacyCompressedPresent.getStorageAccountingUnresolved());

        // Ambiguous URLs never queried against S3 and never marked RELEASED
        assertNull(ambiguousUrl.getReservationStatus());
        assertEquals(Boolean.TRUE, ambiguousUrl.getStorageAccountingUnresolved());
        assertEquals(Boolean.TRUE, ambiguousCompressed.getStorageAccountingUnresolved());
        verify(s3Client, never()).headObject(argThat((HeadObjectRequest req) ->
                req != null && (req.key().contains("unrelated-cdn") || req.key().contains("other-bucket") || "raw/12/ok.jpg".equals(req.key()))));
    }
}
