package com.cloudlens.backend.security;

import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.AuthProvider;
import com.cloudlens.backend.enums.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

class JwtServiceTest {

    private JwtService jwtService;
    private final String testSecret = "404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970"; // 64 chars = 64 bytes
    private final long expirationMs = 3600000; // 1 hour

    @BeforeEach
    void setUp() {
        jwtService = new JwtService(testSecret, expirationMs);
    }

    @Test
    void testGenerateAndValidateTokenExplicitHs256() {
        User user = new User(10L, "John Doe", "john@example.com", "hash", Role.PARTNER, AuthProvider.LOCAL);

        String token = jwtService.generateToken(user);
        assertNotNull(token);
        assertTrue(jwtService.validateToken(token));

        assertEquals(10L, jwtService.extractUserId(token));
        assertEquals("PARTNER", jwtService.extractRole(token));
        assertEquals("john@example.com", jwtService.extractEmail(token));

        // Verify explicitly signed with HS256
        Jws<Claims> jws = Jwts.parser()
                .verifyWith(Keys.hmacShaKeyFor(testSecret.getBytes(StandardCharsets.UTF_8)))
                .build()
                .parseSignedClaims(token);
        assertEquals("HS256", jws.getHeader().getAlgorithm());
    }

    @Test
    void testRejectMissingOrWeakSecret() {
        // Missing secret (null)
        IllegalArgumentException exNull = assertThrows(IllegalArgumentException.class,
                () -> new JwtService(null, expirationMs));
        assertTrue(exNull.getMessage().contains("missing"));

        // Missing secret (blank/empty)
        IllegalArgumentException exEmpty = assertThrows(IllegalArgumentException.class,
                () -> new JwtService("   ", expirationMs));
        assertTrue(exEmpty.getMessage().contains("missing"));

        // Weak secret (< 32 bytes)
        IllegalArgumentException exWeak = assertThrows(IllegalArgumentException.class,
                () -> new JwtService("short-secret-under-32-bytes", expirationMs));
        assertTrue(exWeak.getMessage().contains("too weak"));
    }

    @Test
    void testValidateInvalidToken() {
        assertFalse(jwtService.validateToken("invalid.token.here"));
        assertFalse(jwtService.validateToken(""));
        assertFalse(jwtService.validateToken(null));
    }

    @Test
    void testExpiredToken() {
        // Expiration of -1000 ms (already expired)
        JwtService expiredJwtService = new JwtService(testSecret, -1000);
        User user = new User(20L, "Jane Doe", "jane@example.com", "hash", Role.CUSTOMER, AuthProvider.LOCAL);

        String token = expiredJwtService.generateToken(user);
        assertFalse(expiredJwtService.validateToken(token));
    }
}
