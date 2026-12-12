package com.cloudlens.backend.integration;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.InternalProcessorAuthFilter;
import com.cloudlens.backend.security.JwtService;
import com.cloudlens.backend.service.MediaCleanupService;
import com.cloudlens.backend.service.MediaProcessingService;
import com.cloudlens.backend.service.StorageQuotaService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.ByteArrayInputStream;
import java.net.URI;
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
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "cloudlens.scheduling.enabled=false"
})
@AutoConfigureMockMvc
class InternalProcessingIntegrationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MediaUploadRepository mediaUploadRepository;

    @Autowired
    private StorageQuotaService storageQuotaService;

    @Autowired
    private MediaCleanupService mediaCleanupService;

    @Value("${cloudlens.internal.processor-secret}")
    private String internalProcessorSecret;

    @MockitoBean
    private S3Client s3Client;

    @MockitoBean
    private S3Presigner s3Presigner;

    private User partner;
    private User customer;
    private String partnerToken;
    private String customerToken;
    private final List<Long> createdMediaIds = Collections.synchronizedList(new ArrayList<>());

    @BeforeEach
    void setUp() throws Exception {
        reset(s3Client, s3Presigner);

        partner = userRepository.findByEmail("processing.partner@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Processing Partner",
                        "processing.partner@cloudlens.com",
                        "hash",
                        Role.PARTNER,
                        AuthProvider.LOCAL
                )));

        customer = userRepository.findByEmail("processing.customer@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Processing Customer",
                        "processing.customer@cloudlens.com",
                        "hash",
                        Role.CUSTOMER,
                        AuthProvider.LOCAL
                )));

        partnerToken = jwtService.generateToken(partner);
        customerToken = jwtService.generateToken(customer);

        PresignedPutObjectRequest putPresigned = mock(PresignedPutObjectRequest.class);
        when(putPresigned.url()).thenReturn(URI.create("https://s3.test.local/put-url").toURL());
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(putPresigned);

        PresignedGetObjectRequest getPresigned = mock(PresignedGetObjectRequest.class);
        when(getPresigned.url()).thenReturn(URI.create("https://s3.test.local/get-url").toURL());
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(getPresigned);
    }

    @AfterEach
    void tearDown() {
        if (!createdMediaIds.isEmpty()) {
            mediaUploadRepository.deleteAllById(createdMediaIds);
            createdMediaIds.clear();
        }
    }

    @Test
    void testInternalEndpointsRejectMissingWrongSecretAndUserJwts() throws Exception {
        String body = "{\"rawObjectKey\":\"raw/1/test.png\"}";

        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"raw/1/a.png\",\"compressedObjectKey\":\"compressed/1/a.webp\",\"originalSizeBytes\":100,\"compressedSizeBytes\":50,\"attemptToken\":\"tok\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/internal/media/processing/fail")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, "wrong-secret")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"raw/1/test.png\",\"attemptToken\":\"tok\"}"))
                .andExpect(status().isUnauthorized());

        // Internal secret must NOT grant access to Partner endpoints
        mockMvc.perform(post("/api/media/request-upload")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileName\":\"a.png\",\"fileType\":\"image/png\",\"fileSize\":1024}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void testFullLifecycleClaimCompleteQuotaReconciliationReplayAndPartnerDelete() throws Exception {
        long baselineUsed = storageQuotaService.getGlobalUsedBytes();
        long rawSize = 8192L;
        long compressedSize = 2048L;

        MediaUpload confirmed = reserveAndConfirm(rawSize);
        String rawKey = confirmed.getRawObjectKey();
        String compressedKey = "compressed/" + confirmed.getId() + "/optimized.webp";
        assertEquals(baselineUsed + rawSize, storageQuotaService.getGlobalUsedBytes());

        // 1. Valid processing claim
        MvcResult claimRes = mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimed").value(true))
                .andExpect(jsonPath("$.outcome").value(MediaProcessingService.OUTCOME_CLAIMED))
                .andExpect(jsonPath("$.status").value("PROCESSING"))
                .andExpect(jsonPath("$.attemptToken").isString())
                .andExpect(jsonPath("$.processingLeaseUntil").isString())
                .andReturn();
        String attemptToken = objectMapper.readTree(claimRes.getResponse().getContentAsString()).get("attemptToken").asText();

        // 2. Duplicate claim while valid lease exists -> ALREADY_PROCESSING, no attemptToken leaked
        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimed").value(false))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.outcome").value(MediaProcessingService.OUTCOME_ALREADY_PROCESSING))
                .andExpect(jsonPath("$.attemptToken").isEmpty());

        // 3. Complete processing (verify compressed S3 object -> persist -> delete raw -> finalize COMPLETED + reconcile quota)
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(compressedSize).build());
        when(s3Client.deleteObject(argThat((DeleteObjectRequest req) -> req != null && rawKey.equals(req.key()))))
                .thenReturn(DeleteObjectResponse.builder().build());

        String completeJson = String.format(
                "{\"rawObjectKey\":\"%s\",\"compressedObjectKey\":\"%s\",\"originalSizeBytes\":%d,\"compressedSizeBytes\":%d,\"nsfwScore\":0.02,\"attemptToken\":\"%s\"}",
                rawKey, compressedKey, rawSize, compressedSize, attemptToken
        );

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.compressedObjectKey").value(compressedKey))
                .andExpect(jsonPath("$.compressedSizeBytes").value(compressedSize))
                .andExpect(jsonPath("$.reservedBytes").value(compressedSize))
                .andExpect(jsonPath("$.attemptToken").value(attemptToken))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        MediaUpload afterComplete = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        assertEquals(UploadStatus.COMPLETED, afterComplete.getStatus());
        assertNull(afterComplete.getRawObjectKey());
        assertNull(afterComplete.getProcessingLeaseUntil());
        assertEquals(compressedKey, afterComplete.getCompressedObjectKey());
        assertEquals(compressedSize, afterComplete.getReservedBytes());
        assertEquals(0.02, afterComplete.getNsfwScore());
        assertEquals(baselineUsed + compressedSize, storageQuotaService.getGlobalUsedBytes());
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest req) -> req != null && rawKey.equals(req.key())));

        // Completed record with rawObjectKey = null must NOT block new uploads!
        assertEquals(0L, mediaUploadRepository.countUnreconciledLegacyRecords());
        MvcResult nextUpload = mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileName\":\"next.png\",\"fileType\":\"image/png\",\"fileSize\":1024}"))
                .andExpect(status().isOk())
                .andReturn();
        long nextMediaId = objectMapper.readTree(nextUpload.getResponse().getContentAsString()).get("mediaId").asLong();
        createdMediaIds.add(nextMediaId);

        // 4. Duplicate success callback after raw deletion is idempotent for same token and does not touch S3 again
        clearInvocations(s3Client);
        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.reservedBytes").value(compressedSize));
        verifyNoInteractions(s3Client);

        // 5. Partner deleting COMPLETED media cleans up compressed S3 object and releases compressed quota
        mockMvc.perform(delete("/api/media/" + confirmed.getId())
                        .header("Authorization", "Bearer " + partnerToken))
                .andExpect(status().isNoContent());

        MediaUpload pendingDelete = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        pendingDelete.setCleanupEligibleAt(LocalDateTime.now().minusSeconds(5));
        mediaUploadRepository.save(pendingDelete);

        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(compressedSize).build());
        when(s3Client.deleteObject(argThat((DeleteObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(DeleteObjectResponse.builder().build());

        assertTrue(mediaCleanupService.tryImmediateCleanupIfEligible(pendingDelete));
        assertTrue(mediaUploadRepository.findById(confirmed.getId()).isEmpty());
        createdMediaIds.remove(confirmed.getId());
        assertEquals(baselineUsed + 1024L, storageQuotaService.getGlobalUsedBytes());
    }

    @Test
    void testConcurrentClaimsAllowOnlyOneWinner() throws Exception {
        MediaUpload confirmed = reserveAndConfirm(4096L);
        String rawKey = confirmed.getRawObjectKey();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<MvcResult> f1 = pool.submit(() -> runConcurrentClaim(rawKey, ready, start));
            Future<MvcResult> f2 = pool.submit(() -> runConcurrentClaim(rawKey, ready, start));
            ready.await();
            start.countDown();

            MvcResult r1 = f1.get();
            MvcResult r2 = f2.get();
            assertEquals(200, r1.getResponse().getStatus());
            assertEquals(200, r2.getResponse().getStatus());

            boolean c1 = objectMapper.readTree(r1.getResponse().getContentAsString()).get("claimed").asBoolean();
            boolean c2 = objectMapper.readTree(r2.getResponse().getContentAsString()).get("claimed").asBoolean();
            assertEquals(1, (c1 ? 1 : 0) + (c2 ? 1 : 0), "Exactly one concurrent Lambda invocation may claim");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void testLeaseExpiryAllowsConcurrentReclaimByOnlyOneWinnerAndRejectsOldAttemptToken() throws Exception {
        long baselineUsed = storageQuotaService.getGlobalUsedBytes();
        long rawSize = 4096L;
        long compressedSize = 1024L;

        MediaUpload confirmed = reserveAndConfirm(rawSize);
        String rawKey = confirmed.getRawObjectKey();
        String compressedKey = "compressed/" + confirmed.getId() + "/reclaimed.webp";

        // Attempt 1 claims
        MvcResult firstClaim = mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimed").value(true))
                .andReturn();
        String oldToken = objectMapper.readTree(firstClaim.getResponse().getContentAsString()).get("attemptToken").asText();

        // Simulate lease expiry (e.g. Lambda 1 crashed / timed out)
        MediaUpload expiredLease = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        expiredLease.setProcessingLeaseUntil(LocalDateTime.now().minusSeconds(10));
        mediaUploadRepository.save(expiredLease);

        // Two Lambdas race to reclaim after lease expiry -> exactly one wins RECLAIMED!
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        String newToken;
        try {
            Future<MvcResult> f1 = pool.submit(() -> runConcurrentClaim(rawKey, ready, start));
            Future<MvcResult> f2 = pool.submit(() -> runConcurrentClaim(rawKey, ready, start));
            ready.await();
            start.countDown();

            JsonNode n1 = objectMapper.readTree(f1.get().getResponse().getContentAsString());
            JsonNode n2 = objectMapper.readTree(f2.get().getResponse().getContentAsString());
            boolean c1 = n1.get("claimed").asBoolean();
            boolean c2 = n2.get("claimed").asBoolean();
            assertEquals(1, (c1 ? 1 : 0) + (c2 ? 1 : 0), "Only one concurrent reclaim may take ownership");

            JsonNode winner = c1 ? n1 : n2;
            JsonNode loser = c1 ? n2 : n1;
            assertEquals(MediaProcessingService.OUTCOME_RECLAIMED, winner.get("outcome").asText());
            assertEquals(MediaProcessingService.OUTCOME_ALREADY_PROCESSING, loser.get("outcome").asText());
            assertTrue(loser.get("attemptToken").isNull());
            newToken = winner.get("attemptToken").asText();
            assertNotEquals(oldToken, newToken);
        } finally {
            pool.shutdownNow();
        }

        // Old attempt token must be rejected on both /complete and /fail!
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(compressedSize).build());

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"rawObjectKey\":\"%s\",\"compressedObjectKey\":\"%s\",\"originalSizeBytes\":%d,\"compressedSizeBytes\":%d,\"attemptToken\":\"%s\"}",
                                rawKey, compressedKey, rawSize, compressedSize, oldToken)))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/internal/media/processing/fail")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"rawObjectKey\":\"%s\",\"reason\":\"Late timeout\",\"attemptToken\":\"%s\"}",
                                rawKey, oldToken)))
                .andExpect(status().isConflict());

        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));
        assertEquals(baselineUsed + rawSize, storageQuotaService.getGlobalUsedBytes());

        // New attempt token completes successfully
        when(s3Client.deleteObject(argThat((DeleteObjectRequest req) -> req != null && rawKey.equals(req.key()))))
                .thenReturn(DeleteObjectResponse.builder().build());

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"rawObjectKey\":\"%s\",\"compressedObjectKey\":\"%s\",\"originalSizeBytes\":%d,\"compressedSizeBytes\":%d,\"attemptToken\":\"%s\"}",
                                rawKey, compressedKey, rawSize, compressedSize, newToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.reservedBytes").value(compressedSize));

        assertEquals(baselineUsed + compressedSize, storageQuotaService.getGlobalUsedBytes());
    }

    @Test
    void testUnconfirmedUploadReturnsRetryableAndDoesNotLoseUpload() throws Exception {
        MvcResult reserveRes = mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fileName\":\"early.png\",\"fileType\":\"image/png\",\"fileSize\":2048}"))
                .andExpect(status().isOk())
                .andReturn();
        long mediaId = objectMapper.readTree(reserveRes.getResponse().getContentAsString()).get("mediaId").asLong();
        createdMediaIds.add(mediaId);
        MediaUpload reserved = mediaUploadRepository.findById(mediaId).orElseThrow();

        // S3 event arrives before /confirm -> retryable 409 response, status stays PENDING/RESERVED
        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + reserved.getRawObjectKey() + "\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.claimed").value(false))
                .andExpect(jsonPath("$.retryable").value(true))
                .andExpect(jsonPath("$.outcome").value(MediaProcessingService.OUTCOME_AWAITING_CONFIRMATION));

        MediaUpload untouched = mediaUploadRepository.findById(mediaId).orElseThrow();
        assertEquals(UploadStatus.PENDING, untouched.getStatus());
        assertEquals(ReservationStatus.RESERVED, untouched.getReservationStatus());

        // Browser confirms -> subsequent claim retry succeeds
        stubS3ConfirmMocks(2048L);
        mockMvc.perform(post("/api/media/" + mediaId + "/confirm")
                        .header("Authorization", "Bearer " + partnerToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + reserved.getRawObjectKey() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimed").value(true))
                .andExpect(jsonPath("$.status").value("PROCESSING"))
                .andExpect(jsonPath("$.attemptToken").isString());
    }

    @Test
    void testOriginalDeletionFailureAndExpiredLeaseRecoveryPreservesQuotaAndCompletes() throws Exception {
        long baselineUsed = storageQuotaService.getGlobalUsedBytes();
        long rawSize = 6144L;
        long compressedSize = 1536L;

        MediaUpload confirmed = reserveAndConfirm(rawSize);
        String rawKey = confirmed.getRawObjectKey();
        String compressedKey = "compressed/" + confirmed.getId() + "/retry.webp";

        MvcResult claim1 = mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token1 = objectMapper.readTree(claim1.getResponse().getContentAsString()).get("attemptToken").asText();

        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(compressedSize).build());
        when(s3Client.deleteObject(argThat((DeleteObjectRequest req) -> req != null && rawKey.equals(req.key()))))
                .thenThrow(SdkClientException.create("Temporary S3 delete failure"));

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"rawObjectKey\":\"%s\",\"compressedObjectKey\":\"%s\",\"originalSizeBytes\":%d,\"compressedSizeBytes\":%d,\"attemptToken\":\"%s\"}",
                                rawKey, compressedKey, rawSize, compressedSize, token1)))
                .andExpect(status().isBadGateway());

        // Processing metadata persisted, yet rawObjectKey & original quota are retained!
        MediaUpload partial = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        assertEquals(UploadStatus.PROCESSING, partial.getStatus());
        assertEquals(rawKey, partial.getRawObjectKey());
        assertEquals(compressedKey, partial.getCompressedObjectKey());
        assertEquals(rawSize, partial.getReservedBytes());
        assertEquals(baselineUsed + rawSize, storageQuotaService.getGlobalUsedBytes());

        // Lease expires -> Attempt 2 reclaims and sees finalizationPending=true without needing raw download!
        partial.setProcessingLeaseUntil(LocalDateTime.now().minusSeconds(15));
        mediaUploadRepository.save(partial);

        MvcResult reclaim = mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimed").value(true))
                .andExpect(jsonPath("$.outcome").value(MediaProcessingService.OUTCOME_RECLAIMED))
                .andExpect(jsonPath("$.finalizationPending").value(true))
                .andExpect(jsonPath("$.compressedObjectKey").value(compressedKey))
                .andExpect(jsonPath("$.compressedSizeBytes").value(compressedSize))
                .andReturn();
        String token2 = objectMapper.readTree(reclaim.getResponse().getContentAsString()).get("attemptToken").asText();
        assertNotEquals(token1, token2);

        // Quota still reflects original rawSize until finalization succeeds
        assertEquals(baselineUsed + rawSize, storageQuotaService.getGlobalUsedBytes());

        // Retry with token2 when S3 delete recovers
        reset(s3Client);
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(compressedSize).build());
        when(s3Client.deleteObject(argThat((DeleteObjectRequest req) -> req != null && rawKey.equals(req.key()))))
                .thenReturn(DeleteObjectResponse.builder().build());

        String completeToken2Json = String.format(
                "{\"rawObjectKey\":\"%s\",\"compressedObjectKey\":\"%s\",\"originalSizeBytes\":%d,\"compressedSizeBytes\":%d,\"attemptToken\":\"%s\"}",
                rawKey, compressedKey, rawSize, compressedSize, token2);

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeToken2Json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.reservedBytes").value(compressedSize));

        MediaUpload finalized = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        assertEquals(UploadStatus.COMPLETED, finalized.getStatus());
        assertNull(finalized.getRawObjectKey());
        assertEquals(compressedSize, finalized.getReservedBytes());
        assertEquals(baselineUsed + compressedSize, storageQuotaService.getGlobalUsedBytes());

        // Duplicate completion after recovery is idempotent for token2 and rejects stale token1
        clearInvocations(s3Client);
        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(completeToken2Json))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.idempotentReplay").value(true));
        verifyNoInteractions(s3Client);

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"rawObjectKey\":\"%s\",\"compressedObjectKey\":\"%s\",\"originalSizeBytes\":%d,\"compressedSizeBytes\":%d,\"attemptToken\":\"%s\"}",
                                rawKey, compressedKey, rawSize, compressedSize, token1)))
                .andExpect(status().isConflict());
    }

    @Test
    void testRecoveryWhenRawAlreadyDeletedButFinalDbTransactionPreviouslyFailed() throws Exception {
        long baselineUsed = storageQuotaService.getGlobalUsedBytes();
        long rawSize = 7168L;
        long compressedSize = 1792L;

        MediaUpload confirmed = reserveAndConfirm(rawSize);
        String rawKey = confirmed.getRawObjectKey();
        String compressedKey = "compressed/" + confirmed.getId() + "/post-delete.webp";

        // Simulate state where Attempt 1 persisted compressed metadata, deleted raw in S3,
        // and then crashed before Transaction 2 committed (so DB still has PROCESSING + rawKey + original quota)
        MvcResult claim1 = mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String token1 = objectMapper.readTree(claim1.getResponse().getContentAsString()).get("attemptToken").asText();

        storageQuotaService.persistProcessingResult(
                confirmed.getId(), rawKey, compressedKey, rawSize, compressedSize, 0.01, token1);

        MediaUpload crashedAfterRawDelete = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        crashedAfterRawDelete.setProcessingLeaseUntil(LocalDateTime.now().minusSeconds(20));
        mediaUploadRepository.save(crashedAfterRawDelete);

        // Quota must STILL reflect rawSize before recovery completes
        assertEquals(baselineUsed + rawSize, storageQuotaService.getGlobalUsedBytes());

        // Attempt 2 reclaims and resumes finalization
        MvcResult reclaim = mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.claimed").value(true))
                .andExpect(jsonPath("$.outcome").value(MediaProcessingService.OUTCOME_RECLAIMED))
                .andExpect(jsonPath("$.finalizationPending").value(true))
                .andExpect(jsonPath("$.compressedObjectKey").value(compressedKey))
                .andExpect(jsonPath("$.compressedSizeBytes").value(compressedSize))
                .andReturn();
        String token2 = objectMapper.readTree(reclaim.getResponse().getContentAsString()).get("attemptToken").asText();

        // In S3: compressed object exists with matching size, while raw object is ALREADY GONE (NoSuchKeyException)!
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(compressedSize).build());
        when(s3Client.deleteObject(argThat((DeleteObjectRequest req) -> req != null && rawKey.equals(req.key()))))
                .thenThrow(NoSuchKeyException.builder().message("Raw object already deleted").build());

        mockMvc.perform(post("/api/internal/media/processing/complete")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"rawObjectKey\":\"%s\",\"compressedObjectKey\":\"%s\",\"originalSizeBytes\":%d,\"compressedSizeBytes\":%d,\"attemptToken\":\"%s\"}",
                                rawKey, compressedKey, rawSize, compressedSize, token2)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.reservedBytes").value(compressedSize));

        MediaUpload finalized = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        assertEquals(UploadStatus.COMPLETED, finalized.getStatus());
        assertNull(finalized.getRawObjectKey());
        assertEquals(compressedSize, finalized.getReservedBytes());
        assertEquals(baselineUsed + compressedSize, storageQuotaService.getGlobalUsedBytes());
    }

    @Test
    void testFailureAfterCompressedPersistenceAndDuplicateFailureCleansUpBothObjectsAndRetainsQuotaUntilCleaned() throws Exception {
        long baselineUsed = storageQuotaService.getGlobalUsedBytes();
        long rawSize = 5120L;
        long compressedSize = 1280L;

        MediaUpload confirmed = reserveAndConfirm(rawSize);
        String rawKey = confirmed.getRawObjectKey();
        String compressedKey = "compressed/" + confirmed.getId() + "/flagged.webp";

        MvcResult claimRes = mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String attemptToken = objectMapper.readTree(claimRes.getResponse().getContentAsString()).get("attemptToken").asText();

        // Simulate compressed metadata persisted before failure callback
        storageQuotaService.persistProcessingResult(
                confirmed.getId(), rawKey, compressedKey, rawSize, compressedSize, 0.94, attemptToken);

        String failJson = String.format(
                "{\"rawObjectKey\":\"%s\",\"reason\":\"Image failed content safety check\",\"nsfwScore\":0.94,\"attemptToken\":\"%s\"}",
                rawKey, attemptToken
        );

        mockMvc.perform(post("/api/internal/media/processing/fail")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(failJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.reservationStatus").value("PENDING_CLEANUP"))
                .andExpect(jsonPath("$.reservedBytes").value(rawSize))
                .andExpect(jsonPath("$.cleanupScheduled").value(true))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        // Quota MUST remain counted until S3 cleanup runs
        assertEquals(baselineUsed + rawSize, storageQuotaService.getGlobalUsedBytes());

        // Duplicate failure callback with same attempt token is safe & idempotent
        mockMvc.perform(post("/api/internal/media/processing/fail")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(failJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.idempotentReplay").value(true))
                .andExpect(jsonPath("$.reservedBytes").value(rawSize));

        // Advance cleanup eligibility and run MediaCleanupService -> both raw & compressed deleted and quota released
        MediaUpload failed = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        failed.setCleanupEligibleAt(LocalDateTime.now().minusSeconds(5));
        mediaUploadRepository.save(failed);

        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && rawKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(rawSize).build());
        when(s3Client.headObject(argThat((HeadObjectRequest req) -> req != null && compressedKey.equals(req.key()))))
                .thenReturn(HeadObjectResponse.builder().contentLength(compressedSize).build());
        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());

        int cleaned = mediaCleanupService.processPendingCleanupBatch();
        assertEquals(1, cleaned);

        verify(s3Client).deleteObject(argThat((DeleteObjectRequest req) -> req != null && rawKey.equals(req.key())));
        verify(s3Client).deleteObject(argThat((DeleteObjectRequest req) -> req != null && compressedKey.equals(req.key())));

        MediaUpload afterCleanup = mediaUploadRepository.findById(confirmed.getId()).orElseThrow();
        assertEquals(ReservationStatus.RELEASED, afterCleanup.getReservationStatus());
        assertEquals(0L, afterCleanup.getReservedBytes());
        assertEquals(baselineUsed, storageQuotaService.getGlobalUsedBytes());
    }

    @Test
    void testExpiredAndDeletedUploadsCannotBeClaimed() throws Exception {
        MediaUpload expired = storageQuotaService.reserveUpload(
                partner.getId(),
                com.cloudlens.backend.service.ImageValidationUtil.validateUploadMetadata(
                        "expired.png", "image/png", 2048L, 10L * 1024L * 1024L)
        );
        createdMediaIds.add(expired.getId());
        expired.setReservationExpiresAt(LocalDateTime.now().minusMinutes(1));
        mediaUploadRepository.save(expired);

        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + expired.getRawObjectKey() + "\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.claimed").value(false))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.outcome").value(MediaProcessingService.OUTCOME_RESERVATION_EXPIRED));

        MediaUpload confirmedToDelete = reserveAndConfirm(2048L);
        String deletedKey = confirmedToDelete.getRawObjectKey();
        mockMvc.perform(delete("/api/media/" + confirmedToDelete.getId())
                        .header("Authorization", "Bearer " + partnerToken))
                .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + deletedKey + "\"}"))
                .andExpect(status().isGone())
                .andExpect(jsonPath("$.claimed").value(false))
                .andExpect(jsonPath("$.retryable").value(false))
                .andExpect(jsonPath("$.outcome").value(MediaProcessingService.OUTCOME_MEDIA_DELETED));
    }

    private MediaUpload reserveAndConfirm(long sizeBytes) throws Exception {
        String reqJson = String.format("{\"fileName\":\"img.png\",\"fileType\":\"image/png\",\"fileSize\":%d}", sizeBytes);
        MvcResult reserveRes = mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isOk())
                .andReturn();

        long mediaId = objectMapper.readTree(reserveRes.getResponse().getContentAsString()).get("mediaId").asLong();
        createdMediaIds.add(mediaId);

        stubS3ConfirmMocks(sizeBytes);

        mockMvc.perform(post("/api/media/" + mediaId + "/confirm")
                        .header("Authorization", "Bearer " + partnerToken))
                .andExpect(status().isOk());

        return mediaUploadRepository.findById(mediaId).orElseThrow();
    }

    private void stubS3ConfirmMocks(long sizeBytes) {
        byte[] pngHeader = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(sizeBytes).build());
        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenAnswer(inv -> new ResponseInputStream<>(
                        GetObjectResponse.builder().build(),
                        AbortableInputStream.create(new ByteArrayInputStream(pngHeader))
                ));
    }

    private MvcResult runConcurrentClaim(String rawKey, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        return mockMvc.perform(post("/api/internal/media/processing/claim")
                        .header(InternalProcessorAuthFilter.PROCESSOR_SECRET_HEADER, internalProcessorSecret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rawObjectKey\":\"" + rawKey + "\"}"))
                .andReturn();
    }
}
