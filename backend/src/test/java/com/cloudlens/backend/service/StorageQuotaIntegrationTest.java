package com.cloudlens.backend.service;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.exception.StorageQuotaExceededException;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "cloudlens.storage.global-quota-bytes=12582912",
        "cloudlens.upload.max-file-size-bytes=10485760"
})
class StorageQuotaIntegrationTest {

    @Autowired
    private StorageQuotaService storageQuotaService;

    @Autowired
    private MediaUploadRepository mediaUploadRepository;

    @Autowired
    private UserRepository userRepository;

    private User partnerA;
    private User partnerB;
    private final List<Long> createdMediaIds = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() {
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

        // Reserve nearly all available space (within 10 MiB per file)
        long firstChunk = Math.min(available, 8L * 1024L * 1024L);
        if (firstChunk > 0) {
            MediaUpload first = storageQuotaService.reserveUpload(
                    partnerA.getId(),
                    ImageValidationUtil.validateUploadMetadata("one.jpg", "image/jpeg", firstChunk, 10L * 1024L * 1024L)
            );
            createdMediaIds.add(first.getId());
        }

        long remaining = quota - storageQuotaService.getGlobalUsedBytes();
        long overRemaining = Math.min(10L * 1024L * 1024L, remaining + 1024L);
        if (overRemaining <= remaining) {
            // Fill remaining first
            MediaUpload filler = storageQuotaService.reserveUpload(
                    partnerA.getId(),
                    ImageValidationUtil.validateUploadMetadata("fill.jpg", "image/jpeg", remaining, 10L * 1024L * 1024L)
            );
            createdMediaIds.add(filler.getId());
            overRemaining = 1024L;
        }

        long requestOverflow = overRemaining;
        assertThrows(StorageQuotaExceededException.class, () -> storageQuotaService.reserveUpload(
                partnerB.getId(),
                ImageValidationUtil.validateUploadMetadata("overflow.jpg", "image/jpeg", requestOverflow, 10L * 1024L * 1024L)
        ));
    }

    @Test
    void testSimultaneousUploadReservationsRespectGlobalQuotaAtomically() throws Exception {
        long baseline = storageQuotaService.getGlobalUsedBytes();
        long available = storageQuotaService.getGlobalQuotaBytes() - baseline;
        // Request 60% of remaining space in two concurrent threads -> strictly one succeeds, one fails!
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
    void testExpiredReservationReleasesQuotaForSubsequentUpload() {
        long baseline = storageQuotaService.getGlobalUsedBytes();
        long available = storageQuotaService.getGlobalQuotaBytes() - baseline;
        long size = Math.min(available, 8L * 1024L * 1024L);

        MediaUpload expired = storageQuotaService.reserveUpload(
                partnerA.getId(),
                ImageValidationUtil.validateUploadMetadata("stale.png", "image/png", size, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(expired.getId());

        // Force expiration in past
        expired.setReservationExpiresAt(LocalDateTime.now().minusMinutes(5));
        mediaUploadRepository.save(expired);

        int released = storageQuotaService.releaseExpiredReservations();
        assertEquals(1, released);

        MediaUpload refreshed = mediaUploadRepository.findById(expired.getId()).orElseThrow();
        assertEquals(ReservationStatus.EXPIRED, refreshed.getReservationStatus());
        assertEquals(0L, refreshed.getReservedBytes());
        assertEquals(UploadStatus.FAILED, refreshed.getStatus());

        // Now full space is available again
        MediaUpload next = storageQuotaService.reserveUpload(
                partnerB.getId(),
                ImageValidationUtil.validateUploadMetadata("fresh.png", "image/png", size, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(next.getId());
        assertEquals(ReservationStatus.RESERVED, next.getReservationStatus());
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
