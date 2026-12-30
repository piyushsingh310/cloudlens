package com.cloudlens.backend.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class ClientIpResolver {

    private static final Pattern IPV4_LITERAL = Pattern.compile("^\\d{1,3}(?:\\.\\d{1,3}){3}$");
    private static final Pattern IPV6_LITERAL = Pattern.compile("^[0-9a-fA-F:]+(?:%[a-zA-Z0-9._-]+)?$");

    private final boolean trustForwardedHeaders;
    private final int trustedProxyHops;

    public ClientIpResolver(
            @Value("${cloudlens.security.trust-forwarded-headers:false}") boolean trustForwardedHeaders,
            @Value("${cloudlens.security.trusted-proxy-hops:1}") int trustedProxyHops) {
        if (trustedProxyHops < 1) {
            throw new IllegalArgumentException("cloudlens.security.trusted-proxy-hops must be >= 1");
        }
        this.trustForwardedHeaders = trustForwardedHeaders;
        this.trustedProxyHops = trustedProxyHops;
    }

    /**
     * Resolves the client IP safely. Untrusted X-Forwarded-For headers are ignored unless
     * forwarded-header trust is enabled AND the immediate peer is a trusted proxy address.
     */
    public String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return "unknown";
        }
        String remoteAddr = normalizeIpLiteral(request.getRemoteAddr());
        String fallback = remoteAddr != null ? remoteAddr : "unknown";

        if (!trustForwardedHeaders || remoteAddr == null || !isTrustedProxyPeer(remoteAddr)) {
            return fallback;
        }

        String xForwardedFor = request.getHeader("X-Forwarded-For");
        if (xForwardedFor == null || xForwardedFor.isBlank()) {
            return fallback;
        }

        List<String> hops = Arrays.stream(xForwardedFor.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();

        if (hops.size() < trustedProxyHops) {
            return fallback;
        }

        // Read from the right so a client-supplied leftmost X-Forwarded-For entry cannot spoof IP.
        String candidate = hops.get(hops.size() - trustedProxyHops);
        String normalizedCandidate = normalizeIpLiteral(candidate);
        return normalizedCandidate != null ? normalizedCandidate : fallback;
    }

    private boolean isTrustedProxyPeer(String normalizedIp) {
        try {
            InetAddress address = InetAddress.getByName(normalizedIp);
            return address.isLoopbackAddress()
                    || address.isSiteLocalAddress()
                    || address.isLinkLocalAddress()
                    || isUniqueLocalIpv6(address);
        } catch (UnknownHostException ex) {
            return false;
        }
    }

    private boolean isUniqueLocalIpv6(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
    }

    private String normalizeIpLiteral(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        // Reject hostnames to guarantee InetAddress.getByName never performs DNS lookups.
        if (!IPV4_LITERAL.matcher(trimmed).matches() && !(trimmed.contains(":") && IPV6_LITERAL.matcher(trimmed).matches())) {
            return null;
        }
        try {
            return InetAddress.getByName(trimmed).getHostAddress();
        } catch (UnknownHostException ex) {
            return null;
        }
    }
}
