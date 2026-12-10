package com.cloudlens.backend.security;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class UploadSecurityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private MediaUploadRepository mediaUploadRepository;

    private User partnerUser;
    private User customerUser;
    private String partnerToken;
    private String customerToken;
    private final List<Long> createdMediaIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        partnerUser = userRepository.findByEmail("partner.upload.test@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Partner Tester",
                        "partner.upload.test@cloudlens.com",
                        "hashedPassword",
                        Role.PARTNER,
                        AuthProvider.LOCAL
                )));

        customerUser = userRepository.findByEmail("customer.upload.test@cloudlens.com")
                .orElseGet(() -> userRepository.save(new User(
                        "Customer Tester",
                        "customer.upload.test@cloudlens.com",
                        "hashedPassword",
                        Role.CUSTOMER,
                        AuthProvider.LOCAL
                )));

        partnerToken = jwtService.generateToken(partnerUser);
        customerToken = jwtService.generateToken(customerUser);
    }

    @AfterEach
    void tearDown() {
        if (!createdMediaIds.isEmpty()) {
            mediaUploadRepository.deleteAllById(createdMediaIds);
            createdMediaIds.clear();
        }
    }

    @Test
    void testUploadUnauthenticatedReturns401() throws Exception {
        String requestJson = "{\"fileName\":\"photo.jpg\",\"fileType\":\"image/jpeg\",\"fileSize\":1024}";

        mockMvc.perform(post("/api/media/request-upload")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.message").value("Unauthorized: Authentication token is missing or invalid"));
    }

    @Test
    void testUnauthenticatedUriWithQuotesProducesValidJson() throws Exception {
        mockMvc.perform(post("/api/media/\"quoted\""))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").isString());
    }

    @Test
    void testUploadCustomerRoleReturns403() throws Exception {
        String requestJson = "{\"fileName\":\"photo.jpg\",\"fileType\":\"image/jpeg\",\"fileSize\":1024}";

        mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + customerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message").value("Forbidden: You do not have permission to access this resource"));
    }

    @Test
    void testUploadPartnerRoleSucceedsForJpegJpgPngAndWebp() throws Exception {
        String[] payloads = {
                "{\"fileName\":\"photo.jpg\",\"fileType\":\"image/jpeg\",\"fileSize\":1024}",
                "{\"fileName\":\"photo.jpeg\",\"fileType\":\"image/jpeg\",\"fileSize\":2048}",
                "{\"fileName\":\"graphic.png\",\"fileType\":\"image/png\",\"fileSize\":3072}",
                "{\"fileName\":\"modern.webp\",\"fileType\":\"image/webp\",\"fileSize\":4096}"
        };

        for (String payload : payloads) {
            MvcResult result = mockMvc.perform(post("/api/media/request-upload")
                            .header("Authorization", "Bearer " + partnerToken)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.mediaId").isNumber())
                    .andExpect(jsonPath("$.uploadUrl").isString())
                    .andReturn();

            String body = result.getResponse().getContentAsString();
            int idx = body.indexOf("\"mediaId\":");
            if (idx != -1) {
                int end = body.indexOf(',', idx);
                long id = Long.parseLong(body.substring(idx + 10, end).trim());
                createdMediaIds.add(id);
            }
        }
    }

    @Test
    void testUploadPartnerRejectsInvalidFormatAndOversize() throws Exception {
        String invalidExt = "{\"fileName\":\"photo.gif\",\"fileType\":\"image/gif\",\"fileSize\":1024}";
        mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidExt))
                .andExpect(status().isBadRequest());

        String overLimit = "{\"fileName\":\"huge.jpg\",\"fileType\":\"image/jpeg\",\"fileSize\":10485761}";
        mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overLimit))
                .andExpect(status().isBadRequest());
    }

    @Test
    void testUploadPartnerIsBlockedWith409WhenUnresolvedLegacyRecordExists() throws Exception {
        MediaUpload unresolved = new MediaUpload();
        unresolved.setUser(partnerUser);
        unresolved.setOriginalName("legacy-unreconciled.jpg");
        unresolved.setFileType("image/jpeg");
        unresolved.setRawObjectKey("raw/legacy/unreconciled.jpg");
        unresolved.setStatus(UploadStatus.PENDING);
        unresolved = mediaUploadRepository.save(unresolved);
        createdMediaIds.add(unresolved.getId());

        String validRequest = "{\"fileName\":\"new-photo.jpg\",\"fileType\":\"image/jpeg\",\"fileSize\":2048}";
        mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validRequest))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }
}
