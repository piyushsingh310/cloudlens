package com.cloudlens.backend.integration;

import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.repository.GalleryRepository;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.SavedMediaRepository;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.JwtService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.http.AbortableInputStream;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectResponse;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class PartnerAndCustomerFlowIntegrationTest {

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
    private GalleryRepository galleryRepository;

    @Autowired
    private SavedMediaRepository savedMediaRepository;

    @MockitoBean
    private S3Client s3Client;

    @MockitoBean
    private S3Presigner s3Presigner;

    private User partnerA;
    private User partnerB;
    private User customer;
    private String tokenPartnerA;
    private String tokenPartnerB;
    private String tokenCustomer;

    private final List<Long> createdMediaIds = new ArrayList<>();
    private final List<Long> createdGalleryIds = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        partnerA = userRepository.findByEmail("flow.partner.a@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Partner A", "flow.partner.a@cloudlens.com", "hash", Role.PARTNER, AuthProvider.LOCAL)));
        partnerB = userRepository.findByEmail("flow.partner.b@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Partner B", "flow.partner.b@cloudlens.com", "hash", Role.PARTNER, AuthProvider.LOCAL)));
        customer = userRepository.findByEmail("flow.customer@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Customer C", "flow.customer@cloudlens.com", "hash", Role.CUSTOMER, AuthProvider.LOCAL)));

        tokenPartnerA = jwtService.generateToken(partnerA);
        tokenPartnerB = jwtService.generateToken(partnerB);
        tokenCustomer = jwtService.generateToken(customer);

        PresignedPutObjectRequest putPresigned = mock(PresignedPutObjectRequest.class);
        when(putPresigned.url()).thenReturn(URI.create("https://s3.test.local/put-url").toURL());
        when(s3Presigner.presignPutObject(any(PutObjectPresignRequest.class))).thenReturn(putPresigned);

        PresignedGetObjectRequest getPresigned = mock(PresignedGetObjectRequest.class);
        when(getPresigned.url()).thenReturn(URI.create("https://s3.test.local/get-url").toURL());
        when(s3Presigner.presignGetObject(any(GetObjectPresignRequest.class))).thenReturn(getPresigned);

        when(s3Client.deleteObject(any(DeleteObjectRequest.class)))
                .thenReturn(DeleteObjectResponse.builder().build());
    }

    @AfterEach
    void tearDown() {
        for (Long mediaId : createdMediaIds) {
            savedMediaRepository.findByUserIdAndMediaId(customer.getId(), mediaId)
                    .ifPresent(savedMediaRepository::delete);
        }
        if (!createdMediaIds.isEmpty()) {
            mediaUploadRepository.deleteAllById(createdMediaIds);
            createdMediaIds.clear();
        }
        if (!createdGalleryIds.isEmpty()) {
            galleryRepository.deleteAllById(createdGalleryIds);
            createdGalleryIds.clear();
        }
    }

    private long uploadAndConfirmAs(String partnerToken, String fileName) throws Exception {
        String reqJson = String.format("{\"fileName\":\"%s\",\"fileType\":\"image/png\",\"fileSize\":2048}", fileName);
        MvcResult reserveRes = mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(reqJson))
                .andExpect(status().isOk())
                .andReturn();

        long mediaId = objectMapper.readTree(reserveRes.getResponse().getContentAsString()).get("mediaId").asLong();
        createdMediaIds.add(mediaId);

        byte[] pngHeader = new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0};
        when(s3Client.headObject(any(HeadObjectRequest.class)))
                .thenReturn(HeadObjectResponse.builder().contentLength(2048L).build());
        when(s3Client.getObject(any(GetObjectRequest.class)))
                .thenAnswer(inv -> new ResponseInputStream<>(
                        GetObjectResponse.builder().build(),
                        AbortableInputStream.create(new ByteArrayInputStream(pngHeader))
                ));

        mockMvc.perform(post("/api/media/" + mediaId + "/confirm")
                        .header("Authorization", "Bearer " + partnerToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.uploadedToS3").value(true))
                .andExpect(jsonPath("$.originalSizeBytes").value(2048));

        return mediaId;
    }

    @Test
    void testPartnerHistoryStatsAndCrossPartnerIsolation() throws Exception {
        long mediaA = uploadAndConfirmAs(tokenPartnerA, "a_photo.png");

        // Partner A sees their own upload and real DB stats
        mockMvc.perform(get("/api/partner/media")
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem((int) mediaA)))
                .andExpect(jsonPath("$[0].previewUrl").value("https://s3.test.local/get-url"));

        mockMvc.perform(get("/api/partner/stats")
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalUploads").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.receivedUploads").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.processedImages").value(nullValue()));

        // Partner B does NOT see Partner A's media and cannot confirm/delete it
        mockMvc.perform(get("/api/partner/media")
                        .header("Authorization", "Bearer " + tokenPartnerB))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem((int) mediaA))));

        mockMvc.perform(delete("/api/media/" + mediaA)
                        .header("Authorization", "Bearer " + tokenPartnerB))
                .andExpect(status().isForbidden());

        // Customer cannot access partner endpoints
        mockMvc.perform(get("/api/partner/stats")
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isForbidden());
    }

    @Test
    void testGalleryLifecyclePublicDiscoveryPrivateShareLinksSavedMediaDownloadAndDelete() throws Exception {
        long publicMediaId = uploadAndConfirmAs(tokenPartnerA, "public_img.png");
        long privateMediaId = uploadAndConfirmAs(tokenPartnerA, "private_img.png");

        // Partner A creates PUBLIC gallery and PRIVATE gallery
        MvcResult pubRes = mockMvc.perform(post("/api/partner/galleries")
                        .header("Authorization", "Bearer " + tokenPartnerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Public Showcase\",\"description\":\"Open\",\"visibility\":\"PUBLIC\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visibility").value("PUBLIC"))
                .andReturn();
        long publicGalleryId = objectMapper.readTree(pubRes.getResponse().getContentAsString()).get("id").asLong();
        createdGalleryIds.add(publicGalleryId);

        MvcResult privRes = mockMvc.perform(post("/api/partner/galleries")
                        .header("Authorization", "Bearer " + tokenPartnerA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Secret Client\",\"description\":\"Invite only\",\"visibility\":\"PRIVATE\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.visibility").value("PRIVATE"))
                .andExpect(jsonPath("$.shareToken").isString())
                .andReturn();
        JsonNode privJson = objectMapper.readTree(privRes.getResponse().getContentAsString());
        long privateGalleryId = privJson.get("id").asLong();
        String initialShareToken = privJson.get("shareToken").asText();
        createdGalleryIds.add(privateGalleryId);

        // Partner B cannot modify Partner A's gallery or assign Partner A's media
        mockMvc.perform(put("/api/partner/galleries/" + publicGalleryId)
                        .header("Authorization", "Bearer " + tokenPartnerB)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Hijack\",\"visibility\":\"PUBLIC\"}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/partner/galleries/" + publicGalleryId + "/media/" + publicMediaId)
                        .header("Authorization", "Bearer " + tokenPartnerB))
                .andExpect(status().isForbidden());

        // Partner A assigns media to galleries
        mockMvc.perform(post("/api/partner/galleries/" + publicGalleryId + "/media/" + publicMediaId)
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/partner/galleries/" + privateGalleryId + "/media/" + privateMediaId)
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isOk());

        // Public discovery returns ONLY public gallery, NEVER private gallery
        mockMvc.perform(get("/api/galleries/public"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem((int) publicGalleryId)))
                .andExpect(jsonPath("$[*].id", not(hasItem((int) privateGalleryId))));

        mockMvc.perform(get("/api/galleries/public/" + privateGalleryId))
                .andExpect(status().isNotFound());

        // Valid private share link succeeds; invalid share link fails
        mockMvc.perform(get("/api/galleries/shared/" + initialShareToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(privateGalleryId))
                .andExpect(jsonPath("$.media[0].id").value(privateMediaId));

        mockMvc.perform(get("/api/galleries/shared/invalid-token-123"))
                .andExpect(status().isNotFound());

        // Customer saves authorized public media & shared private media; unauthorized private media without token fails
        mockMvc.perform(post("/api/saved/" + publicMediaId)
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isCreated());

        mockMvc.perform(post("/api/saved/" + privateMediaId)
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/saved/" + privateMediaId + "?shareToken=" + initialShareToken)
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isCreated());

        mockMvc.perform(get("/api/saved")
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItems((int) publicMediaId, (int) privateMediaId)));

        // Partner cannot use customer saved endpoint
        mockMvc.perform(get("/api/saved")
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isForbidden());

        // Unauthenticated download fails (401), authorized download succeeds (200)
        mockMvc.perform(get("/api/media/" + publicMediaId + "/download"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/media/" + publicMediaId + "/download")
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.downloadUrl").value("https://s3.test.local/get-url"));

        // Revoking share link blocks old token AND hides saved private media!
        mockMvc.perform(delete("/api/partner/galleries/" + privateGalleryId + "/share-token")
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/galleries/shared/" + initialShareToken))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/saved")
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem((int) privateMediaId))));

        // Unauthorized download of revoked private media fails with 403
        mockMvc.perform(get("/api/media/" + privateMediaId + "/download?shareToken=" + initialShareToken)
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isForbidden());

        // Unsave public media
        mockMvc.perform(delete("/api/saved/" + publicMediaId)
                        .header("Authorization", "Bearer " + tokenCustomer))
                .andExpect(status().isNoContent());

        // Safe gallery deletion preserves partner's media
        mockMvc.perform(delete("/api/partner/galleries/" + publicGalleryId)
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isNoContent());
        createdGalleryIds.remove(publicGalleryId);

        mockMvc.perform(get("/api/partner/media")
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem((int) publicMediaId)));

        // Partner A deletes own media: immediately disappears from partner history & customer downloads,
        // while staying PENDING_CLEANUP until upload URL + grace expires.
        mockMvc.perform(delete("/api/media/" + publicMediaId)
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/partner/media")
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", not(hasItem((int) publicMediaId))));

        mockMvc.perform(get("/api/media/" + publicMediaId + "/download")
                        .header("Authorization", "Bearer " + tokenPartnerA))
                .andExpect(status().isNotFound());
    }
}
