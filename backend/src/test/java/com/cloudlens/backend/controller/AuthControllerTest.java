package com.cloudlens.backend.controller;

import com.cloudlens.backend.dto.AuthResponse;
import com.cloudlens.backend.dto.SendSignupOtpResponse;
import com.cloudlens.backend.dto.VerifySignupOtpResponse;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import com.cloudlens.backend.exception.EmailAlreadyExistsException;
import com.cloudlens.backend.exception.EmailDeliveryException;
import com.cloudlens.backend.exception.EmailVerificationRequiredException;
import com.cloudlens.backend.exception.GlobalExceptionHandler;
import com.cloudlens.backend.exception.InvalidOtpException;
import com.cloudlens.backend.exception.OtpAttemptsExceededException;
import com.cloudlens.backend.exception.OtpCooldownException;
import com.cloudlens.backend.exception.OtpRateLimitException;
import com.cloudlens.backend.security.ClientIpResolver;
import com.cloudlens.backend.security.JwtService;
import com.cloudlens.backend.service.AuthService;
import com.cloudlens.backend.service.EmailOtpService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
@Import(GlobalExceptionHandler.class)
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private EmailOtpService emailOtpService;

    @MockitoBean
    private ClientIpResolver clientIpResolver;

    @MockitoBean
    private JwtService jwtService;

    @Test
    void sendOtpRejectsInvalidEmail() throws Exception {
        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"not-an-email\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Email must be valid"));
    }

    @Test
    void sendOtpReturnsCooldown429WithRetryAfterHeader() throws Exception {
        when(clientIpResolver.resolveClientIp(any())).thenReturn("127.0.0.1");
        when(emailOtpService.sendSignupOtp("alice@example.com", "127.0.0.1"))
                .thenThrow(new OtpCooldownException("Please wait 45 seconds before requesting another verification code.", 45));

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "45"))
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    void sendOtpReturnsRateLimit429WithRetryAfterHeader() throws Exception {
        when(clientIpResolver.resolveClientIp(any())).thenReturn("127.0.0.1");
        when(emailOtpService.sendSignupOtp("alice@example.com", "127.0.0.1"))
                .thenThrow(new OtpRateLimitException("Too many verification code requests.", 300));

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "300"))
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    void sendOtpReturns503OnSmtpFailure() throws Exception {
        when(clientIpResolver.resolveClientIp(any())).thenReturn("127.0.0.1");
        when(emailOtpService.sendSignupOtp("alice@example.com", "127.0.0.1"))
                .thenThrow(new EmailDeliveryException("Unable to send verification email right now."));

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }

    @Test
    void sendOtpReturns200WhenSuccessful() throws Exception {
        when(clientIpResolver.resolveClientIp(any())).thenReturn("198.51.100.2");
        when(emailOtpService.sendSignupOtp(eq("alice@example.com"), anyString()))
                .thenReturn(new SendSignupOtpResponse("Verification code sent.", 60, 600));

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cooldownSeconds").value(60))
                .andExpect(jsonPath("$.expiresInSeconds").value(600));
    }

    @Test
    void verifyOtpRejectsNonSixDigitFormat() throws Exception {
        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"otp\":\"12ab\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("OTP must be a 6-digit code"));
    }

    @Test
    void verifyOtpMapsInvalidAndAttemptLimitErrors() throws Exception {
        when(emailOtpService.verifySignupOtp("alice@example.com", "123456"))
                .thenThrow(new InvalidOtpException("Invalid verification code. 4 attempt(s) remaining."))
                .thenThrow(new OtpAttemptsExceededException("Maximum verification attempts exceeded."));

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"otp\":\"123456\"}"))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void verifyOtpReturns200WhenValid() throws Exception {
        when(emailOtpService.verifySignupOtp("alice@example.com", "654321"))
                .thenReturn(new VerifySignupOtpResponse(true, "Email verified successfully.", 900));

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"otp\":\"654321\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true))
                .andExpect(jsonPath("$.verificationExpiresInSeconds").value(900));
    }

    @Test
    void sendAndVerifyOtpNormalizeWhitespaceAndMixedCaseBeforeValidation() throws Exception {
        when(clientIpResolver.resolveClientIp(any())).thenReturn("198.51.100.2");
        when(emailOtpService.sendSignupOtp("alice.smith+tag@example.com", "198.51.100.2"))
                .thenReturn(new SendSignupOtpResponse("Verification code sent.", 60, 600));
        when(emailOtpService.verifySignupOtp("alice.smith+tag@example.com", "654321"))
                .thenReturn(new VerifySignupOtpResponse(true, "Email verified successfully.", 900));

        mockMvc.perform(post("/api/auth/signup/send-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"  Alice.Smith+Tag@Example.COM \"}"))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"  ALICE.SMITH+tag@example.com \",\"otp\":\"654321\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verified").value(true));

        mockMvc.perform(post("/api/auth/signup/verify-otp")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"   \",\"otp\":\"654321\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Email is required"));
    }

    @Test
    void signupRequiresEmailVerificationAndPreservesConflictAndCreated() throws Exception {
        when(authService.signup(any()))
                .thenThrow(new EmailVerificationRequiredException("Email verification is required before creating an account."))
                .thenThrow(new EmailAlreadyExistsException("Email is already registered"))
                .thenReturn(new AuthResponse("jwt-token", 1L, "Alice", "alice@example.com", Role.PARTNER, AuthProvider.LOCAL));

        String signupPayload = """
                {
                  "name": "Alice",
                  "email": "alice@example.com",
                  "password": "password123",
                  "role": "PARTNER"
                }
                """;

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupPayload))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupPayload))
                .andExpect(status().isConflict());

        mockMvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(signupPayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.token").value("jwt-token"))
                .andExpect(jsonPath("$.authProvider").value("LOCAL"));
    }
}
