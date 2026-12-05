package com.cloudlens.backend.service;

import com.cloudlens.backend.exception.InvalidGoogleTokenException;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.json.gson.GsonFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.security.GeneralSecurityException;
import java.util.Collections;

@Service
public class GoogleTokenVerifierService {

    private static final Logger log = LoggerFactory.getLogger(GoogleTokenVerifierService.class);

    private final String clientId;
    private final GoogleIdTokenVerifier verifier;

    @Autowired
    public GoogleTokenVerifierService(@Value("${google.client-id}") String clientId) {
        this.clientId = clientId;
        this.verifier = createVerifier(clientId);
    }

    public GoogleTokenVerifierService(String clientId, GoogleIdTokenVerifier verifier) {
        this.clientId = clientId;
        this.verifier = verifier;
    }

    private GoogleIdTokenVerifier createVerifier(String clientId) {
        try {
            HttpTransport transport = GoogleNetHttpTransport.newTrustedTransport();
            return new GoogleIdTokenVerifier.Builder(transport, GsonFactory.getDefaultInstance())
                    .setAudience(Collections.singletonList(clientId))
                    .build();
        } catch (GeneralSecurityException | IOException e) {
            log.error("Failed to initialize Google ID token verifier: {}", e.getMessage());
            throw new IllegalStateException("Failed to initialize Google ID token verifier", e);
        }
    }

    public GoogleIdToken.Payload verifyToken(String idTokenString) {
        if (idTokenString == null || idTokenString.trim().isEmpty()) {
            throw new InvalidGoogleTokenException("Google ID token cannot be empty.");
        }

        GoogleIdToken idToken;
        try {
            idToken = verifier.verify(idTokenString);
        } catch (Exception e) {
            // Log technical detail server-side without logging the actual token
            log.error("Google ID token verification failed with error: {}", e.getMessage());
            throw new InvalidGoogleTokenException("Invalid or unverified Google ID token.");
        }

        if (idToken == null) {
            log.warn("Google ID token verification failed: token is null or expired.");
            throw new InvalidGoogleTokenException("Invalid or unverified Google ID token.");
        }

        GoogleIdToken.Payload payload = idToken.getPayload();

        // Verify audience matches configured Google Client ID
        if (!payload.getAudienceAsList().contains(clientId)) {
            log.warn("Google ID token verification failed: audience does not match configured Google Client ID.");
            throw new InvalidGoogleTokenException("Invalid or unverified Google ID token.");
        }

        // Verify email is verified
        Boolean emailVerified = Boolean.valueOf(payload.getEmailVerified());
        if (!Boolean.TRUE.equals(emailVerified)) {
            log.warn("Google ID token verification failed: email is not verified.");
            throw new InvalidGoogleTokenException("Google email account is not verified.");
        }

        return payload;
    }
}
