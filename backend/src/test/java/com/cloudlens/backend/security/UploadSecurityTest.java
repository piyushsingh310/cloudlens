package com.cloudlens.backend.security;

import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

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

    private User partnerUser;
    private User customerUser;
    private String partnerToken;
    private String customerToken;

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
    void testUploadPartnerRoleSucceeds() throws Exception {
        String requestJson = "{\"fileName\":\"photo.jpg\",\"fileType\":\"image/jpeg\",\"fileSize\":1024}";

        mockMvc.perform(post("/api/media/request-upload")
                        .header("Authorization", "Bearer " + partnerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mediaId").isNumber())
                .andExpect(jsonPath("$.uploadUrl").isString());
    }
}
