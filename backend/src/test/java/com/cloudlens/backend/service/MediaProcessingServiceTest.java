package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.ProcessingCallbackResponse;
import com.cloudlens.backend.dto.ProcessingClaimRequest;
import com.cloudlens.backend.dto.ProcessingClaimResponse;
import com.cloudlens.backend.dto.ProcessingFailureRequest;
import com.cloudlens.backend.dto.ProcessingSuccessRequest;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.security.InternalProcessorAuthFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MediaProcessingServiceTest {

    @Mock
    private MediaUploadRepository mediaUploadRepository;

    @Mock
    private StorageQuotaService storageQuotaService;

    @Mock
    private S3Client s3Client;

    private MediaProcessingService mediaProcessingService;

    @BeforeEach
    void setUp() {
        mediaProcessingService = new MediaProcessingService(mediaUploadRepository, storageQuotaService, s3Client);
        ReflectionTestUtils.setField(mediaProcessingService, "bucketName", "test-bucket");
        ReflectionTestUtils.setField(mediaProcessingService, "processingLeaseDurationSeconds", 360L);
    }

    @Test
    void testValidProcessingClaimTransitionsPendingToProcessingAndSetsLeaseAndToken() {
        MediaUpload media = buildMedia(10L, "raw/10/photo.jpg", UploadStatus.PENDING, ReservationStatus.RETAINED);
        media.setReceivedAt(LocalDateTime.now().minusSeconds(10));

        when(mediaUploadRepository.findByRawObjectKeyForUpdate("raw/10/photo.jpg")).thenReturn(Optional.of(media));
        when(mediaUploadRepository.save(any(MediaUpload.class))).thenAnswer(inv -> inv.getArgument(0));

        ProcessingClaimRequest request = new ProcessingClaimRequest();
        request.setRawObjectKey("raw/10/photo.jpg");

        ProcessingClaimResponse response = mediaProcessingService.claimProcessing(request);

        assertTrue(response.isClaimed());
        assertFalse(response.isRetryable());
        assertEquals(MediaProcessingService.OUTCOME_CLAIMED, response.getOutcome());
        assertEquals(UploadStatus.PROCESSING, response.getStatus());
        assertEquals(UploadStatus.PROCESSING, media.getStatus());
        assertNotNull(response.getAttemptToken());
        assertEquals(media.getProcessingAttemptToken(), response.getAttemptToken());
        assertNotNull(response.getProcessingStartedAt());
        assertNotNull(response.getProcessingLeaseUntil());
        assertTrue(response.getProcessingLeaseUntil().isAfter(response.getProcessingStartedAt()));
        assertFalse(response.isFinalizationPending());
        verify(mediaUploadRepository).save(media);
    }

    @Test
    void testDuplicateClaimWhileValidLeaseExistsReturnsAlreadyProcessingWithoutLeakingToken() {
        MediaUpload media = buildMedia(11L, "raw/11/photo.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        media.setReceivedAt(LocalDateTime.now().minusSeconds(10));
        media.setProcessingStartedAt(LocalDateTime.now().minusSeconds(5));
        media.setProcessingLeaseUntil(LocalDateTime.now().plusMinutes(5));
        media.setProcessingAttemptToken("active-token-11");

        when(mediaUploadRepository.findByRawObjectKeyForUpdate("raw/11/photo.jpg")).thenReturn(Optional.of(media));

        ProcessingClaimRequest request = new ProcessingClaimRequest();
        request.setRawObjectKey("raw/11/photo.jpg");

        ProcessingClaimResponse response = mediaProcessingService.claimProcessing(request);

        assertFalse(response.isClaimed());
        assertFalse(response.isRetryable());
        assertEquals(MediaProcessingService.OUTCOME_ALREADY_PROCESSING, response.getOutcome());
        assertNull(response.getAttemptToken());
        verify(mediaUploadRepository, never()).save(any());
    }

    @Test
    void testReclaimAfterLeaseExpiryIssuesNewAttemptTokenAndFlagsPartialCompletion() {
        MediaUpload media = buildMedia(110L, "raw/110/photo.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        media.setReceivedAt(LocalDateTime.now().minusMinutes(10));
        media.setProcessingStartedAt(LocalDateTime.now().minusMinutes(8));
        media.setProcessingLeaseUntil(LocalDateTime.now().minusSeconds(5));
        media.setProcessingAttemptToken("expired-token-1");
        media.setCompressedObjectKey("compressed/110/out.webp");
        media.setOriginalSizeBytes(4096L);
        media.setCompressedSizeBytes(1024L);

        when(mediaUploadRepository.findByRawObjectKeyForUpdate("raw/110/photo.jpg")).thenReturn(Optional.of(media));
        when(mediaUploadRepository.save(any(MediaUpload.class))).thenAnswer(inv -> inv.getArgument(0));

        ProcessingClaimRequest request = new ProcessingClaimRequest();
        request.setRawObjectKey("raw/110/photo.jpg");

        ProcessingClaimResponse response = mediaProcessingService.claimProcessing(request);

        assertTrue(response.isClaimed());
        assertFalse(response.isRetryable());
        assertEquals(MediaProcessingService.OUTCOME_RECLAIMED, response.getOutcome());
        assertNotNull(response.getAttemptToken());
        assertNotEquals("expired-token-1", response.getAttemptToken());
        assertEquals(media.getProcessingAttemptToken(), response.getAttemptToken());
        assertTrue(response.getProcessingLeaseUntil().isAfter(LocalDateTime.now()));
        assertTrue(response.isFinalizationPending());
        assertEquals("compressed/110/out.webp", response.getCompressedObjectKey());
        assertEquals(1024L, response.getCompressedSizeBytes());
        verify(mediaUploadRepository).save(media);
    }

    @Test
    void testClaimAfterCompletionReturnsAlreadyCompleted() {
        MediaUpload media = buildMedia(12L, "raw/12/photo.jpg", UploadStatus.COMPLETED, ReservationStatus.RETAINED);
        media.setReceivedAt(LocalDateTime.now().minusMinutes(1));

        when(mediaUploadRepository.findByRawObjectKeyForUpdate("raw/12/photo.jpg")).thenReturn(Optional.of(media));

        ProcessingClaimRequest request = new ProcessingClaimRequest();
        request.setRawObjectKey("raw/12/photo.jpg");

        ProcessingClaimResponse response = mediaProcessingService.claimProcessing(request);

        assertFalse(response.isClaimed());
        assertFalse(response.isRetryable());
        assertEquals(MediaProcessingService.OUTCOME_ALREADY_COMPLETED, response.getOutcome());
        assertNull(response.getAttemptToken());
        verify(mediaUploadRepository, never()).save(any());
    }

    @Test
    void testClaimForUnconfirmedUploadReturnsRetryable() {
        MediaUpload media = buildMedia(13L, "raw/13/photo.jpg", UploadStatus.PENDING, ReservationStatus.RESERVED);
        media.setReservationExpiresAt(LocalDateTime.now().plusMinutes(5));

        when(mediaUploadRepository.findByRawObjectKeyForUpdate("raw/13/photo.jpg")).thenReturn(Optional.of(media));

        ProcessingClaimRequest request = new ProcessingClaimRequest();
        request.setRawObjectKey("raw/13/photo.jpg");

        ProcessingClaimResponse response = mediaProcessingService.claimProcessing(request);

        assertFalse(response.isClaimed());
        assertTrue(response.isRetryable());
        assertEquals(MediaProcessingService.OUTCOME_AWAITING_CONFIRMATION, response.getOutcome());
        assertEquals(UploadStatus.PENDING, media.getStatus());
        verify(mediaUploadRepository, never()).save(any());
    }

    @Test
    void testClaimForExpiredOrDeletedUploadIsRejected() {
        MediaUpload expired = buildMedia(14L, "raw/14/expired.jpg", UploadStatus.PENDING, ReservationStatus.RESERVED);
        expired.setReservationExpiresAt(LocalDateTime.now().minusSeconds(30));

        when(mediaUploadRepository.findByRawObjectKeyForUpdate("raw/14/expired.jpg")).thenReturn(Optional.of(expired));

        ProcessingClaimRequest expiredReq = new ProcessingClaimRequest();
        expiredReq.setRawObjectKey("raw/14/expired.jpg");
        ProcessingClaimResponse expiredRes = mediaProcessingService.claimProcessing(expiredReq);

        assertFalse(expiredRes.isClaimed());
        assertFalse(expiredRes.isRetryable());
        assertEquals(MediaProcessingService.OUTCOME_RESERVATION_EXPIRED, expiredRes.getOutcome());

        MediaUpload deleted = buildMedia(15L, "raw/15/deleted.jpg", UploadStatus.PENDING, ReservationStatus.PENDING_CLEANUP);
        deleted.setDeletedAt(LocalDateTime.now().minusSeconds(10));

        when(mediaUploadRepository.findByRawObjectKeyForUpdate("raw/15/deleted.jpg")).thenReturn(Optional.of(deleted));

        ProcessingClaimRequest deletedReq = new ProcessingClaimRequest();
        deletedReq.setRawObjectKey("raw/15/deleted.jpg");
        ProcessingClaimResponse deletedRes = mediaProcessingService.claimProcessing(deletedReq);

        assertFalse(deletedRes.isClaimed());
        assertFalse(deletedRes.isRetryable());
        assertEquals(MediaProcessingService.OUTCOME_MEDIA_DELETED, deletedRes.getOutcome());
        verify(mediaUploadRepository, never()).save(any());
    }

    @Test
    void testValidSuccessCallbackExecutesVerificationPersistDeleteFinalizeInOrder() {
        MediaUpload processing = buildMedia(20L, "raw/20/orig.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        processing.setReceivedAt(LocalDateTime.now().minusSeconds(30));
        processing.setOriginalSizeBytes(4000L);
        processing.setReservedBytes(4000L);
        processing.setProcessingAttemptToken("attempt-20");

        MediaUpload persisted = buildMedia(20L, "raw/20/orig.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        persisted.setReceivedAt(processing.getReceivedAt());
        persisted.setCompressedObjectKey("compressed/20/out.webp");
        persisted.setOriginalSizeBytes(4000L);
        persisted.setCompressedSizeBytes(1200L);
        persisted.setReservedBytes(4000L);
        persisted.setNsfwScore(0.05);
        persisted.setProcessingAttemptToken("attempt-20");

        MediaUpload completed = buildMedia(20L, null, UploadStatus.COMPLETED, ReservationStatus.RETAINED);
        completed.setReceivedAt(processing.getReceivedAt());
        completed.setCompressedObjectKey("compressed/20/out.webp");
        completed.setOriginalSizeBytes(4000L);
        completed.setCompressedSizeBytes(1200L);
        completed.setReservedBytes(1200L);
        completed.setNsfwScore(0.05);
        completed.setProcessingAttemptToken("attempt-20");

        when(mediaUploadRepository.findByRawObjectKey("raw/20/orig.jpg")).thenReturn(Optional.of(processing));
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(1200L).build());
        when(storageQuotaService.persistProcessingResult(
                20L, "raw/20/orig.jpg", "compressed/20/out.webp", 4000L, 1200L, 0.05, "attempt-20"))
                .thenReturn(persisted);
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());
        when(storageQuotaService.finalizeCompletedProcessing(20L, "compressed/20/out.webp", 1200L, "attempt-20"))
                .thenReturn(completed);

        ProcessingSuccessRequest request = new ProcessingSuccessRequest();
        request.setRawObjectKey("raw/20/orig.jpg");
        request.setCompressedObjectKey("compressed/20/out.webp");
        request.setOriginalSizeBytes(4000L);
        request.setCompressedSizeBytes(1200L);
        request.setNsfwScore(0.05);
        request.setAttemptToken("attempt-20");

        ProcessingCallbackResponse response = mediaProcessingService.completeProcessing(request);

        assertEquals(UploadStatus.COMPLETED, response.getStatus());
        assertNull(response.getRawObjectKey());
        assertEquals("compressed/20/out.webp", response.getCompressedObjectKey());
        assertEquals(1200L, response.getReservedBytes());
        assertEquals(0.05, response.getNsfwScore());
        assertEquals("attempt-20", response.getAttemptToken());
        assertFalse(response.isIdempotentReplay());

        InOrder inOrder = inOrder(s3Client, storageQuotaService);
        inOrder.verify(s3Client).headObject(argThat((HeadObjectRequest req) ->
                req != null && "compressed/20/out.webp".equals(req.key())));
        inOrder.verify(storageQuotaService).persistProcessingResult(
                20L, "raw/20/orig.jpg", "compressed/20/out.webp", 4000L, 1200L, 0.05, "attempt-20");
        inOrder.verify(s3Client).deleteObject(argThat((DeleteObjectRequest req) ->
                req != null && "raw/20/orig.jpg".equals(req.key())));
        inOrder.verify(storageQuotaService).finalizeCompletedProcessing(
                20L, "compressed/20/out.webp", 1200L, "attempt-20");
    }

    @Test
    void testStaleAttemptTokenIsRejectedOnCompleteWithoutTouchingS3() {
        MediaUpload processing = buildMedia(201L, "raw/201/orig.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        processing.setReceivedAt(LocalDateTime.now().minusSeconds(30));
        processing.setProcessingAttemptToken("newer-attempt-token");

        when(mediaUploadRepository.findByRawObjectKey("raw/201/orig.jpg")).thenReturn(Optional.of(processing));

        ProcessingSuccessRequest staleReq = new ProcessingSuccessRequest();
        staleReq.setRawObjectKey("raw/201/orig.jpg");
        staleReq.setCompressedObjectKey("compressed/201/out.webp");
        staleReq.setOriginalSizeBytes(4096L);
        staleReq.setCompressedSizeBytes(1024L);
        staleReq.setAttemptToken("stale-attempt-token");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> mediaProcessingService.completeProcessing(staleReq));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        verifyNoInteractions(s3Client, storageQuotaService);
    }

    @Test
    void testCompressedObjectMissingOrSizeMismatchAbortsWithoutMutatingOrDeletingRaw() {
        MediaUpload processing = buildMedia(21L, "raw/21/orig.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        processing.setReceivedAt(LocalDateTime.now().minusSeconds(30));
        processing.setProcessingAttemptToken("attempt-21");

        when(mediaUploadRepository.findByRawObjectKey("raw/21/orig.jpg")).thenReturn(Optional.of(processing));

        ProcessingSuccessRequest request = new ProcessingSuccessRequest();
        request.setRawObjectKey("raw/21/orig.jpg");
        request.setCompressedObjectKey("compressed/21/out.webp");
        request.setOriginalSizeBytes(5000L);
        request.setCompressedSizeBytes(1500L);
        request.setAttemptToken("attempt-21");

        // Missing compressed object
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenThrow(NoSuchKeyException.builder().message("Missing").build());
        assertThrows(IllegalArgumentException.class, () -> mediaProcessingService.completeProcessing(request));

        // Size mismatch
        reset(s3Client);
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(999L).build());
        assertThrows(IllegalArgumentException.class, () -> mediaProcessingService.completeProcessing(request));

        verifyNoInteractions(storageQuotaService);
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void testOriginalDeletionFailureLeavesRawKeyIntactAndReclaimedRetryCompletesSafely() {
        MediaUpload processing = buildMedia(22L, "raw/22/orig.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        processing.setReceivedAt(LocalDateTime.now().minusSeconds(30));
        processing.setOriginalSizeBytes(5000L);
        processing.setReservedBytes(5000L);
        processing.setProcessingAttemptToken("attempt-22-a");

        MediaUpload persisted = buildMedia(22L, "raw/22/orig.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        persisted.setReceivedAt(processing.getReceivedAt());
        persisted.setCompressedObjectKey("compressed/22/out.webp");
        persisted.setOriginalSizeBytes(5000L);
        persisted.setCompressedSizeBytes(1400L);
        persisted.setReservedBytes(5000L);
        persisted.setProcessingAttemptToken("attempt-22-b");

        when(mediaUploadRepository.findByRawObjectKey("raw/22/orig.jpg")).thenReturn(Optional.of(processing));
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(1400L).build());
        when(storageQuotaService.persistProcessingResult(
                22L, "raw/22/orig.jpg", "compressed/22/out.webp", 5000L, 1400L, null, "attempt-22-a"))
                .thenReturn(persisted);
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenThrow(SdkClientException.create("S3 delete error"));

        ProcessingSuccessRequest firstReq = new ProcessingSuccessRequest();
        firstReq.setRawObjectKey("raw/22/orig.jpg");
        firstReq.setCompressedObjectKey("compressed/22/out.webp");
        firstReq.setOriginalSizeBytes(5000L);
        firstReq.setCompressedSizeBytes(1400L);
        firstReq.setAttemptToken("attempt-22-a");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> mediaProcessingService.completeProcessing(firstReq));
        assertEquals(HttpStatus.BAD_GATEWAY, ex.getStatusCode());
        verify(storageQuotaService, never()).finalizeCompletedProcessing(any(), any(), anyLong(), any());

        // Reclaimed attempt (attempt-22-b) recovers when S3 delete succeeds
        MediaUpload completed = buildMedia(22L, null, UploadStatus.COMPLETED, ReservationStatus.RETAINED);
        completed.setCompressedObjectKey("compressed/22/out.webp");
        completed.setOriginalSizeBytes(5000L);
        completed.setCompressedSizeBytes(1400L);
        completed.setReservedBytes(1400L);
        completed.setProcessingAttemptToken("attempt-22-b");

        reset(s3Client);
        when(mediaUploadRepository.findByRawObjectKey("raw/22/orig.jpg")).thenReturn(Optional.of(persisted));
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(1400L).build());
        when(storageQuotaService.persistProcessingResult(
                22L, "raw/22/orig.jpg", "compressed/22/out.webp", 5000L, 1400L, null, "attempt-22-b"))
                .thenReturn(persisted);
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());
        when(storageQuotaService.finalizeCompletedProcessing(22L, "compressed/22/out.webp", 1400L, "attempt-22-b"))
                .thenReturn(completed);

        ProcessingSuccessRequest retryReq = new ProcessingSuccessRequest();
        retryReq.setRawObjectKey("raw/22/orig.jpg");
        retryReq.setCompressedObjectKey("compressed/22/out.webp");
        retryReq.setOriginalSizeBytes(5000L);
        retryReq.setCompressedSizeBytes(1400L);
        retryReq.setAttemptToken("attempt-22-b");

        ProcessingCallbackResponse retryRes = mediaProcessingService.completeProcessing(retryReq);
        assertEquals(UploadStatus.COMPLETED, retryRes.getStatus());
        assertNull(retryRes.getRawObjectKey());
        assertEquals(1400L, retryRes.getReservedBytes());
        assertEquals("attempt-22-b", retryRes.getAttemptToken());
    }

    @Test
    void testRecoveryWhenRawAlreadyDeletedInS3CompletesWithoutError() {
        MediaUpload partiallyCompleted = buildMedia(220L, "raw/220/orig.jpg", UploadStatus.PROCESSING, ReservationStatus.RETAINED);
        partiallyCompleted.setReceivedAt(LocalDateTime.now().minusMinutes(5));
        partiallyCompleted.setCompressedObjectKey("compressed/220/out.webp");
        partiallyCompleted.setOriginalSizeBytes(5000L);
        partiallyCompleted.setCompressedSizeBytes(1300L);
        partiallyCompleted.setReservedBytes(5000L);
        partiallyCompleted.setProcessingAttemptToken("reclaimed-220");

        MediaUpload completed = buildMedia(220L, null, UploadStatus.COMPLETED, ReservationStatus.RETAINED);
        completed.setCompressedObjectKey("compressed/220/out.webp");
        completed.setOriginalSizeBytes(5000L);
        completed.setCompressedSizeBytes(1300L);
        completed.setReservedBytes(1300L);
        completed.setProcessingAttemptToken("reclaimed-220");

        when(mediaUploadRepository.findByRawObjectKey("raw/220/orig.jpg")).thenReturn(Optional.of(partiallyCompleted));
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && "compressed/220/out.webp".equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(1300L).build());
        when(storageQuotaService.persistProcessingResult(
                220L, "raw/220/orig.jpg", "compressed/220/out.webp", 5000L, 1300L, null, "reclaimed-220"))
                .thenReturn(partiallyCompleted);
        when(s3Client.deleteObject(argThat((DeleteObjectRequest req) -> req != null && "raw/220/orig.jpg".equals(req.key()))))
                .thenThrow(NoSuchKeyException.builder().message("Already deleted").build());
        when(storageQuotaService.finalizeCompletedProcessing(220L, "compressed/220/out.webp", 1300L, "reclaimed-220"))
                .thenReturn(completed);

        ProcessingSuccessRequest request = new ProcessingSuccessRequest();
        request.setRawObjectKey("raw/220/orig.jpg");
        request.setCompressedObjectKey("compressed/220/out.webp");
        request.setOriginalSizeBytes(5000L);
        request.setCompressedSizeBytes(1300L);
        request.setAttemptToken("reclaimed-220");

        ProcessingCallbackResponse response = mediaProcessingService.completeProcessing(request);
        assertEquals(UploadStatus.COMPLETED, response.getStatus());
        assertNull(response.getRawObjectKey());
        assertEquals(1300L, response.getReservedBytes());
    }

    @Test
    void testDuplicateSuccessCallbackAfterRawDeletionIsIdempotentForOwnerAndRejectsStaleToken() {
        MediaUpload completed = buildMedia(23L, null, UploadStatus.COMPLETED, ReservationStatus.RETAINED);
        completed.setCompressedObjectKey("compressed/23/out.webp");
        completed.setOriginalSizeBytes(5000L);
        completed.setCompressedSizeBytes(1100L);
        completed.setReservedBytes(1100L);
        completed.setProcessingAttemptToken("winner-23");

        when(mediaUploadRepository.findByRawObjectKey("raw/23/orig.jpg")).thenReturn(Optional.empty());
        when(mediaUploadRepository.findByCompressedObjectKey("compressed/23/out.webp")).thenReturn(Optional.of(completed));

        ProcessingSuccessRequest ownerReplay = new ProcessingSuccessRequest();
        ownerReplay.setRawObjectKey("raw/23/orig.jpg");
        ownerReplay.setCompressedObjectKey("compressed/23/out.webp");
        ownerReplay.setOriginalSizeBytes(5000L);
        ownerReplay.setCompressedSizeBytes(1100L);
        ownerReplay.setAttemptToken("winner-23");

        ProcessingCallbackResponse response = mediaProcessingService.completeProcessing(ownerReplay);
        assertTrue(response.isIdempotentReplay());
        assertEquals(UploadStatus.COMPLETED, response.getStatus());
        assertEquals(1100L, response.getReservedBytes());
        verifyNoInteractions(s3Client, storageQuotaService);

        ProcessingSuccessRequest staleReplay = new ProcessingSuccessRequest();
        staleReplay.setRawObjectKey("raw/23/orig.jpg");
        staleReplay.setCompressedObjectKey("compressed/23/out.webp");
        staleReplay.setOriginalSizeBytes(5000L);
        staleReplay.setCompressedSizeBytes(1100L);
        staleReplay.setAttemptToken("stale-23");

        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> mediaProcessingService.completeProcessing(staleReplay));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
    }

    @Test
    void testFailureAndDuplicateFailureCallbacksDelegateToPendingCleanupWithAttemptToken() {
        MediaUpload failed = buildMedia(24L, "raw/24/nsfw.jpg", UploadStatus.FAILED, ReservationStatus.PENDING_CLEANUP);
        failed.setReservedBytes(4096L);
        failed.setNsfwScore(0.96);
        failed.setProcessingAttemptToken("attempt-24");

        when(storageQuotaService.markProcessingFailedPendingCleanup(
                "raw/24/nsfw.jpg", "NSFW threshold exceeded", 0.96, "attempt-24"))
                .thenReturn(new StorageQuotaService.ProcessingFailureResult(failed, false))
                .thenReturn(new StorageQuotaService.ProcessingFailureResult(failed, true));

        ProcessingFailureRequest request = new ProcessingFailureRequest();
        request.setRawObjectKey("raw/24/nsfw.jpg");
        request.setReason("NSFW threshold exceeded");
        request.setNsfwScore(0.96);
        request.setAttemptToken("attempt-24");

        ProcessingCallbackResponse first = mediaProcessingService.failProcessing(request);
        assertEquals(UploadStatus.FAILED, first.getStatus());
        assertEquals(ReservationStatus.PENDING_CLEANUP, first.getReservationStatus());
        assertEquals(4096L, first.getReservedBytes());
        assertTrue(first.isCleanupScheduled());
        assertFalse(first.isIdempotentReplay());

        ProcessingCallbackResponse second = mediaProcessingService.failProcessing(request);
        assertTrue(second.isIdempotentReplay());
        assertEquals(4096L, second.getReservedBytes());
    }

    @Test
    void testConstantTimeSecretValidationRejectsBlankAndMismatchedValues() throws Exception {
        Method isValidSecret = InternalProcessorAuthFilter.class.getDeclaredMethod(
                "isValidSecret", String.class, String.class);
        isValidSecret.setAccessible(true);

        assertFalse((Boolean) isValidSecret.invoke(null, "", ""));
        assertFalse((Boolean) isValidSecret.invoke(null, "   ", "   "));
        assertFalse((Boolean) isValidSecret.invoke(null, "my-secret", null));
        assertFalse((Boolean) isValidSecret.invoke(null, "my-secret", ""));
        assertFalse((Boolean) isValidSecret.invoke(null, "my-secret", "wrong-secret"));
        assertFalse((Boolean) isValidSecret.invoke(null, "my-secret", "my-secre"));
        assertTrue((Boolean) isValidSecret.invoke(null, "my-secret", "my-secret"));
    }

    private MediaUpload buildMedia(Long id, String rawKey, UploadStatus status, ReservationStatus reservationStatus) {
        MediaUpload media = new MediaUpload();
        media.setId(id);
        media.setOriginalName("photo.jpg");
        media.setFileType("image/jpeg");
        media.setRawObjectKey(rawKey);
        media.setStatus(status);
        media.setReservationStatus(reservationStatus);
        media.setOriginalSizeBytes(4096L);
        media.setReservedBytes(4096L);
        return media;
    }
}
