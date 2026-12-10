package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.exception.StorageQuotaExceededException;
import com.cloudlens.backend.exception.UnresolvedStorageAccountingException;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "cloudlens.storage.global-quota-bytes=12582912",
        "cloudlens.upload.max-file-size-bytes=10485760",
        "cloudlens.scheduling.enabled=false"
})
class StorageQuotaIntegrationTest {

    @Autowired
    private StorageQuotaService storageQuotaService;

    @Autowired
    private MediaCleanupService mediaCleanupService;

    @Autowired
    private LegacyStorageReconciliationService legacyStorageReconciliationService;

    @Autowired
    private MediaUploadRepository mediaUploadRepository;

    @Autowired
    private UserRepository userRepository;

    @MockitoBean
    private S3Client s3Client;

    private User partnerA;
    private User partnerB;
    private final List<Long> createdMediaIds = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() {
        reset(s3Client);
        partnerA = userRepository.findByEmail("quota.partner.a@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Quota Partner A",
                        "quota.partner.a@cloudlens.com",
                        "hash",
                        Role.PARTNER,
                        AuthProvider.LOCAL
                )));
        partnerB = userRepository.findByEmail("quota.partner.b@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Quota Partner B",
                        "quota.partner.b@cloudlens.com",
                        "hash",
                        Role.PARTNER,
                        AuthProvider.LOCAL
                )));
    }

    @AfterEach
    void tearDown() {
        if (!createdMediaIds.isEmpty()) {
            mediaUploadRepository.deleteAllById(createdMediaIds);
            createdMediaIds.clear();
        }
    }

    @Test
    void testGlobalQuotaExceededRejectsReservation() {
        long baseline = storageQuotaService.getGlobalUsedBytes();
        long quota = storageQuotaService.getGlobalQuotaBytes();
        long available = quota - baseline;

        long firstChunk = Math.min(available, 8L * 1024L * 1024L);
        if (firstChunk > 0) {
            MediaUpload first = storageQuotaService.reserveUpload(
                    partnerA.getId(),
                    ImageValidationUtil.validateUploadMetadata("one.jpg", "image/jpeg", firstChunk, 10L * 1024L * 1024L)
            );
            createdMediaIds.add(first.getId());
        }

        long remaining = quota - storageQuotaService.getGlobalUsedBytes();
        if (remaining > 0) {
            MediaUpload filler = storageQuotaService.reserveUpload(
                    partnerA.getId(),
                    ImageValidationUtil.validateUploadMetadata("fill.jpg", "image/jpeg", remaining, 10L * 1024L * 1024L)
            );
            createdMediaIds.add(filler.getId());
        }

        assertThrows(StorageQuotaExceededException.class, () -> storageQuotaService.reserveUpload(
                partnerB.getId(),
                ImageValidationUtil.validateUploadMetadata("overflow.jpg", "image/jpeg", 1024L, 10L * 1024L * 1024L)
        ));
    }

    @Test
    void testSimultaneousUploadReservationsRespectGlobalQuotaAtomically() throws Exception {
        long baseline = storageQuotaService.getGlobalUsedBytes();
        long available = storageQuotaService.getGlobalQuotaBytes() - baseline;
        long eachSize = Math.max(1024L, (long) (available * 0.6));
        assertTrue(eachSize <= 10L * 1024L * 1024L);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Future<Boolean> f1 = pool.submit(() -> runConcurrentReserve(partnerA.getId(), "a.jpg", eachSize, ready, start));
        Future<Boolean> f2 = pool.submit(() -> runConcurrentReserve(partnerB.getId(), "b.jpg", eachSize, ready, start));

        ready.await();
        start.countDown();

        int successes = (f1.get() ? 1 : 0) + (f2.get() ? 1 : 0);
        pool.shutdown();

        assertEquals(1, successes, "Only one of two concurrent 60% quota reservations may succeed");
        assertTrue(storageQuotaService.getGlobalUsedBytes() <= storageQuotaService.getGlobalQuotaBytes());
    }

    @Test
    void testExpiredReservationRetainsQuotaUntilS3CleanupSucceedsAndRetriesOnFailure() {
        long size = 4L * 1024L * 1024L;
        long before = storageQuotaService.getGlobalUsedBytes();

        MediaUpload expired = storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("stale.png", "image/png", size, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(expired.getId());

        // Force both URL expiry + grace and reservation expiry into the past
        expired.setUploadUrlExpiresAt(LocalDateTime.now().minusMinutes(5));
        expired.setReservationExpiresAt(LocalDateTime.now().minusMinutes(3));
        mediaUploadRepository.save(expired);

        int transitioned = storageQuotaService.transitionExpiredReservations();
        assertEquals(1, transitioned);

        // Quota MUST remain counted while S3 object may still exist
        MediaUpload pendingCleanup = mediaUploadRepository.findById(expired.getId()).orElseThrow();
        assertEquals(ReservationStatus.PENDING_CLEANUP, pendingCleanup.getReservationStatus());
        assertEquals(size, pendingCleanup.getReservedBytes());
        assertEquals(before + size, storageQuotaService.getGlobalUsedBytes());

        // 1. Simulate S3 deletion failure -> quota stays reserved and record remains retryable
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(size).build());
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(SdkClientException.create("Temporary S3 outage"));

        int claimed = mediaCleanupService.processPendingCleanupBatch();
        assertEquals(1, claimed);

        MediaUpload afterFailure = mediaUploadRepository.findById(expired.getId()).orElseThrow();
        assertEquals(ReservationStatus.PENDING_CLEANUP, afterFailure.getReservationStatus());
        assertEquals(size, afterFailure.getReservedBytes());
        assertNotNull(afterFailure.getLastCleanupError());
        assertEquals(before + size, storageQuotaService.getGlobalUsedBytes());

        // 2. Retry when S3 succeeds -> quota is finally released!
        reset(s3Client);
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(size).build());
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());

        int retried = mediaCleanupService.processPendingCleanupBatch();
        assertEquals(1, retried);

        MediaUpload afterSuccess = mediaUploadRepository.findById(expired.getId()).orElseThrow();
        assertEquals(ReservationStatus.RELEASED, afterSuccess.getReservationStatus());
        assertEquals(0L, afterSuccess.getReservedBytes());
        assertEquals(before, storageQuotaService.getGlobalUsedBytes());
    }

    @Test
    void testInvalidUploadAndPartnerDeletionWaitForGracePeriodAndS3CleanupBeforeReleasingQuota() {
        long size = 2L * 1024L * 1024L;
        long before = storageQuotaService.getGlobalUsedBytes();

        MediaUpload media = storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("bad.png", "image/png", size, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(media.getId());

        // Mark invalid while upload URL is still active -> cleanup must wait until uploadUrlExpiresAt + grace!
        storageQuotaService.markUploadPendingCleanup(media.getId(), "Magic bytes mismatch");
        assertEquals(before + size, storageQuotaService.getGlobalUsedBytes());

        int skippedWhileUrlActive = mediaCleanupService.processPendingCleanupBatch();
        assertEquals(0, skippedWhileUrlActive);
        assertEquals(before + size, storageQuotaService.getGlobalUsedBytes());

        // Advance past cleanupEligibleAt -> absent S3 object is verified and quota released
        MediaUpload marked = mediaUploadRepository.findById(media.getId()).orElseThrow();
        marked.setCleanupEligibleAt(LocalDateTime.now().minusMinutes(1));
        mediaUploadRepository.save(marked);

        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("Not found").build());

        int cleaned = mediaCleanupService.processPendingCleanupBatch();
        assertEquals(1, cleaned);
        assertEquals(before, storageQuotaService.getGlobalUsedBytes());
    }

    @Test
    void testPartnerDeletionWhileUploadUrlActiveHidesMediaImmediatelyAndRetainsQuotaUntilCleaned() {
        long size = 3L * 1024L * 1024L;
        long before = storageQuotaService.getGlobalUsedBytes();

        MediaUpload media = storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("recent.jpg", "image/jpeg", size, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(media.getId());

        // Partner deletes while presigned upload URL is still valid
        MediaUpload marked = storageQuotaService.markPartnerDeletionPendingCleanup(media.getId(), partnerA.getId());
        assertNotNull(marked.getDeletedAt());
        assertEquals(ReservationStatus.PENDING_CLEANUP, marked.getReservationStatus());
        assertEquals(size, marked.getReservedBytes());

        // Hidden from user-facing queries immediately, yet quota still counted
        assertTrue(mediaUploadRepository.findByUserIdWithGalleryOrderByCreatedAtDesc(partnerA.getId())
                .stream().noneMatch(m -> m.getId().equals(media.getId())));
        assertEquals(before + size, storageQuotaService.getGlobalUsedBytes());

        // Idempotent retry
        storageQuotaService.markPartnerDeletionPendingCleanup(media.getId(), partnerA.getId());

        // Cannot be cleaned up before cleanupEligibleAt
        assertFalse(mediaCleanupService.tryImmediateCleanupIfEligible(marked));
        assertEquals(before + size, storageQuotaService.getGlobalUsedBytes());

        // Once eligible and S3 delete succeeds, DB row is deleted and quota released
        marked.setCleanupEligibleAt(LocalDateTime.now().minusSeconds(5));
        mediaUploadRepository.save(marked);
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(size).build());
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());

        assertTrue(mediaCleanupService.tryImmediateCleanupIfEligible(marked));
        assertTrue(mediaUploadRepository.findById(media.getId()).isEmpty());
        createdMediaIds.remove(media.getId());
        assertEquals(before, storageQuotaService.getGlobalUsedBytes());
    }

    @Test
    void testConfirmUploadRejectsExpiredReservationAndConcurrentConfirmCannotCorruptState() throws Exception {
        long size = 2L * 1024L * 1024L;
        MediaUpload media = storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("race.jpg", "image/jpeg", size, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(media.getId());

        media.setReservationExpiresAt(LocalDateTime.now().minusSeconds(10));
        mediaUploadRepository.save(media);

        // Simulate concurrent sweeper + confirmation race under global quota lock
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> sweepFuture = executor.submit(() -> {
                ready.countDown();
                start.await();
                return storageQuotaService.transitionExpiredReservations();
            });
            Future<Throwable> confirmFuture = executor.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    storageQuotaService.confirmRetainedUpload(media.getId(), size);
                    return null;
                } catch (Throwable ex) {
                    return ex;
                }
            });
            ready.await();
            start.countDown();

            int transitioned = sweepFuture.get();
            Throwable confirmError = confirmFuture.get();
            assertEquals(1, transitioned);
            assertNotNull(confirmError);
            assertInstanceOf(IllegalArgumentException.class, confirmError);
        } finally {
            executor.shutdownNow();
        }

        // Subsequent confirm attempt is also deterministically rejected
        assertThrows(IllegalArgumentException.class, () -> storageQuotaService.confirmRetainedUpload(media.getId(), size));

        MediaUpload refreshed = mediaUploadRepository.findById(media.getId()).orElseThrow();
        assertEquals(ReservationStatus.PENDING_CLEANUP, refreshed.getReservationStatus());
        assertEquals(size, refreshed.getReservedBytes());
    }

    @Test
    void testUnresolvedLegacyNullPendingAndSoftDeletedRecordsBlockUploadsUntilReconciled() {
        long beforeCount = mediaUploadRepository.count();

        MediaUpload legacyNullStatus = new MediaUpload();
        legacyNullStatus.setUser(partnerA);
        legacyNullStatus.setOriginalName("legacy-1.jpg");
        legacyNullStatus.setFileType("image/jpeg");
        legacyNullStatus.setRawObjectKey("raw/legacy/legacy-1.jpg");
        legacyNullStatus.setStatus(UploadStatus.PENDING);
        legacyNullStatus = mediaUploadRepository.save(legacyNullStatus);
        createdMediaIds.add(legacyNullStatus.getId());

        MediaUpload pendingNullBytes = new MediaUpload();
        pendingNullBytes.setUser(partnerB);
        pendingNullBytes.setOriginalName("legacy-2.png");
        pendingNullBytes.setFileType("image/png");
        pendingNullBytes.setRawObjectKey("raw/legacy/legacy-2.png");
        pendingNullBytes.setStatus(UploadStatus.PENDING);
        pendingNullBytes.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
        pendingNullBytes.setReservedBytes(null);
        pendingNullBytes = mediaUploadRepository.save(pendingNullBytes);
        createdMediaIds.add(pendingNullBytes.getId());

        assertEquals(2L, mediaUploadRepository.countUnreconciledLegacyRecords());
        assertThrows(UnresolvedStorageAccountingException.class, () -> storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("blocked.jpg", "image/jpeg", 2048L, 10L * 1024L * 1024L)
        ));
        assertEquals(beforeCount + 2L, mediaUploadRepository.count());

        // Soft-deleting an unresolved record must NOT make accounting reliable
        storageQuotaService.markPartnerDeletionPendingCleanup(legacyNullStatus.getId(), partnerA.getId());
        assertEquals(2L, mediaUploadRepository.countUnreconciledLegacyRecords());
        assertThrows(UnresolvedStorageAccountingException.class, () -> storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("still-blocked.jpg", "image/jpeg", 2048L, 10L * 1024L * 1024L)
        ));

        // After reconciling both records against S3, accounting becomes reliable and uploads resume
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "raw/legacy/legacy-1.jpg".equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(4096L).build());
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "raw/legacy/legacy-2.png".equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(8192L).build());

        LegacyStorageReconciliationService.ReconciliationSummary summary =
                legacyStorageReconciliationService.reconcileLegacyRecords();
        assertEquals(2, summary.totalInspected());
        assertEquals(2, summary.retainedInS3());
        assertEquals(0L, mediaUploadRepository.countUnreconciledLegacyRecords());

        MediaUpload resumed = storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("resumed.jpg", "image/jpeg", 2048L, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(resumed.getId());
        assertEquals(ReservationStatus.RESERVED, resumed.getReservationStatus());
    }

    @Test
    void testMissingRawKeyDoesNotReleaseQuotaOrHardDeleteSoftDeletedRecord() {
        MediaUpload missingRawWithCompressed = new MediaUpload();
        missingRawWithCompressed.setUser(partnerA);
        missingRawWithCompressed.setOriginalName("broken.jpg");
        missingRawWithCompressed.setFileType("image/jpeg");
        missingRawWithCompressed.setRawObjectKey(null);
        missingRawWithCompressed.setCompressedObjectKey("compressed/broken.webp");
        missingRawWithCompressed.setStatus(UploadStatus.FAILED);
        missingRawWithCompressed.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
        missingRawWithCompressed.setReservedBytes(1024L);
        missingRawWithCompressed.setDeletedAt(LocalDateTime.now().minusMinutes(5));
        missingRawWithCompressed.setCleanupEligibleAt(LocalDateTime.now().minusMinutes(1));
        missingRawWithCompressed = mediaUploadRepository.save(missingRawWithCompressed);
        createdMediaIds.add(missingRawWithCompressed.getId());

        long usedBefore = storageQuotaService.getGlobalUsedBytes();
        int claimed = mediaCleanupService.processPendingCleanupBatch();
        assertEquals(1, claimed);

        // Must NOT release quota, must NOT hard-delete DB row, must NOT call S3 deleteObject
        MediaUpload persisted = mediaUploadRepository.findById(missingRawWithCompressed.getId()).orElseThrow();
        assertEquals(1024L, persisted.getReservedBytes());
        assertEquals(Boolean.TRUE, persisted.getStorageAccountingUnresolved());
        assertNotNull(persisted.getLastCleanupError());
        assertTrue(persisted.getLastCleanupError().contains("Manual reconciliation required"));
        assertEquals(usedBefore, storageQuotaService.getGlobalUsedBytes());
        assertTrue(mediaUploadRepository.countUnreconciledLegacyRecords() >= 1L);
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void testLegacyCompressedUrlIsNormalizedAndCleanedInsteadOfSkipped() {
        MediaUpload media = new MediaUpload();
        media.setUser(partnerA);
        media.setOriginalName("legacy-compressed.jpg");
        media.setFileType("image/jpeg");
        media.setRawObjectKey("raw/50/raw.jpg");
        media.setCompressedObjectKey("https://test-cloudlens-bucket.s3.ap-south-1.amazonaws.com/compressed/50/out.webp?sig=redacted");
        media.setStatus(UploadStatus.COMPLETED);
        media.setReservationStatus(ReservationStatus.PENDING_CLEANUP);
        media.setReservedBytes(5000L);
        media.setCleanupEligibleAt(LocalDateTime.now().minusMinutes(1));
        media = mediaUploadRepository.save(media);
        createdMediaIds.add(media.getId());

        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "raw/50/raw.jpg".equals(req.key()))))
                .thenThrow(NoSuchKeyException.builder().message("Missing").build());
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "compressed/50/out.webp".equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(3000L).build());
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());

        int claimed = mediaCleanupService.processPendingCleanupBatch();
        assertEquals(1, claimed);

        verify(s3Client).deleteObject(argThat((DeleteObjectRequest req) -> req != null && "compressed/50/out.webp".equals(req.key())));
        MediaUpload cleaned = mediaUploadRepository.findById(media.getId()).orElseThrow();
        assertEquals(ReservationStatus.RELEASED, cleaned.getReservationStatus());
        assertEquals(0L, cleaned.getReservedBytes());
    }

    @Test
    void testAlreadyReleasedRecordIsVerifiedAndHardDeletedWhenPartnerDeletes() {
        MediaUpload released = new MediaUpload();
        released.setUser(partnerA);
        released.setOriginalName("old-failed.png");
        released.setFileType("image/png");
        released.setRawObjectKey("raw/77/old-failed.png");
        released.setStatus(UploadStatus.FAILED);
        released.setReservationStatus(ReservationStatus.RELEASED);
        released.setReservedBytes(0L);
        released = mediaUploadRepository.save(released);
        createdMediaIds.add(released.getId());

        MediaUpload marked = storageQuotaService.markPartnerDeletionPendingCleanup(released.getId(), partnerA.getId());
        assertEquals(ReservationStatus.PENDING_CLEANUP, marked.getReservationStatus());
        assertNotNull(marked.getDeletedAt());

        // Repeated delete while awaiting cleanup remains idempotent
        MediaUpload idempotent = storageQuotaService.markPartnerDeletionPendingCleanup(released.getId(), partnerA.getId());
        assertEquals(ReservationStatus.PENDING_CLEANUP, idempotent.getReservationStatus());

        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "raw/77/old-failed.png".equals(req.key()))))
                .thenThrow(NoSuchKeyException.builder().message("Absent").build());

        assertTrue(mediaCleanupService.tryImmediateCleanupIfEligible(marked));
        assertTrue(mediaUploadRepository.findById(released.getId()).isEmpty());
        createdMediaIds.remove(released.getId());
    }

    private boolean runConcurrentReserve(Long userId,
                                         String fileName,
                                         long fileSize,
                                         CountDownLatch ready,
                                         CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            MediaUpload reserved = storageQuotaService.reserveUpload(
                    userId,
                    ImageValidationUtil.validateUploadMetadata(fileName, "image/jpeg", fileSize, 10L * 1024L * 1024L)
            );
            createdMediaIds.add(reserved.getId());
            return true;
        } catch (StorageQuotaExceededException ex) {
            return false;
        }
    }
}
