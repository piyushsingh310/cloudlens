package com.cloudlens.backend.security;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.junit.jupiter.api.Assertions.*;

class ClientIpResolverTest {

    @Test
    void testUntrustedForwardedHeaderIgnoredWhenDisabled() {
        ClientIpResolver resolver = new ClientIpResolver(false, 1);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "198.51.100.77");

        assertEquals("127.0.0.1", resolver.resolveClientIp(request));
    }

    @Test
    void testUntrustedDirectPublicPeerCannotSpoofXForwardedFor() {
        ClientIpResolver resolver = new ClientIpResolver(true, 1);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.99");
        request.addHeader("X-Forwarded-For", "198.51.100.10");

        assertEquals("203.0.113.99", resolver.resolveClientIp(request));
    }

    @Test
    void testTrustedProxyUsesRightmostHopAndIgnoresLeftmostSpoof() {
        ClientIpResolver resolver = new ClientIpResolver(true, 1);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Forwarded-For", "9.9.9.9, 198.51.100.42");

        assertEquals("198.51.100.42", resolver.resolveClientIp(request));
    }

    @Test
    void testMalformedForwardedHeaderFallsBackToRemoteAddr() {
        ClientIpResolver resolver = new ClientIpResolver(true, 1);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("10.0.0.8");
        request.addHeader("X-Forwarded-For", "evil.attacker.example");

        assertEquals("10.0.0.8", resolver.resolveClientIp(request));
    }
}
