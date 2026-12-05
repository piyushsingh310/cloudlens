package com.cloudlens.backend.service;

import com.cloudlens.backend.exception.InvalidGoogleTokenException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GoogleTokenVerifierServiceTest {

    private final String clientId = "test-client-id.apps.googleusercontent.com";

    @Mock
    private GoogleIdTokenVerifier verifier;

    @Mock
    private GoogleIdToken idToken;

    private GoogleTokenVerifierService service;

    @BeforeEach
    void setUp() {
        service = new GoogleTokenVerifierService(clientId, verifier);
    }

    @Test
    void testVerifyTokenValid() throws Exception {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setAudience(Collections.singletonList(clientId));
        payload.setEmailVerified(true);
        payload.setEmail("verified@gmail.com");
        payload.set("name", "Verified User");

        when(verifier.verify("valid-token")).thenReturn(idToken);
        when(idToken.getPayload()).thenReturn(payload);

        GoogleIdToken.Payload result = service.verifyToken("valid-token");
        assertNotNull(result);
        assertEquals("verified@gmail.com", result.getEmail());
    }

    @Test
    void testVerifyTokenEmptyThrowsSafeError() {
        InvalidGoogleTokenException exNull = assertThrows(InvalidGoogleTokenException.class,
                () -> service.verifyToken(null));
        assertEquals("Google ID token cannot be empty.", exNull.getMessage());

        InvalidGoogleTokenException exEmpty = assertThrows(InvalidGoogleTokenException.class,
                () -> service.verifyToken("   "));
        assertEquals("Google ID token cannot be empty.", exEmpty.getMessage());
    }

    @Test
    void testVerifyTokenLibraryExceptionProducesSafeErrorWithoutInternalDetails() throws Exception {
        when(verifier.verify("bad-format-token"))
                .thenThrow(new GeneralSecurityException("Internal library crypto error: key length 0 invalid"));

        InvalidGoogleTokenException ex = assertThrows(InvalidGoogleTokenException.class,
                () -> service.verifyToken("bad-format-token"));

        assertEquals("Invalid or unverified Google ID token.", ex.getMessage());
        assertFalse(ex.getMessage().contains("crypto error"));
        assertFalse(ex.getMessage().contains("key length"));
    }

    @Test
    void testVerifyTokenNullOrExpiredProducesSafeError() throws Exception {
        when(verifier.verify("expired-token")).thenReturn(null);

        InvalidGoogleTokenException ex = assertThrows(InvalidGoogleTokenException.class,
                () -> service.verifyToken("expired-token"));

        assertEquals("Invalid or unverified Google ID token.", ex.getMessage());
    }

    @Test
    void testVerifyTokenAudienceMismatchProducesSafeError() throws Exception {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setAudience(Collections.singletonList("different-client-id"));
        payload.setEmailVerified(true);

        when(verifier.verify("token-wrong-audience")).thenReturn(idToken);
        when(idToken.getPayload()).thenReturn(payload);

        InvalidGoogleTokenException ex = assertThrows(InvalidGoogleTokenException.class,
                () -> service.verifyToken("token-wrong-audience"));

        assertEquals("Invalid or unverified Google ID token.", ex.getMessage());
    }

    @Test
    void testVerifyTokenUnverifiedEmailProducesSafeError() throws Exception {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setAudience(Collections.singletonList(clientId));
        payload.setEmailVerified(false);

        when(verifier.verify("token-unverified-email")).thenReturn(idToken);
        when(idToken.getPayload()).thenReturn(payload);

        InvalidGoogleTokenException ex = assertThrows(InvalidGoogleTokenException.class,
                () -> service.verifyToken("token-unverified-email"));

        assertEquals("Google email account is not verified.", ex.getMessage());
    }
}
