package com.cloudlens.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;

@Component
public class InternalProcessorAuthFilter extends OncePerRequestFilter {

    public static final String PROCESSOR_SECRET_HEADER = "X-Internal-Secret";
    public static final String ROLE_INTERNAL_PROCESSOR = "ROLE_INTERNAL_PROCESSOR";
    private static final String INTERNAL_API_PREFIX = "/api/internal/";

    private final String configuredSecret;

    public InternalProcessorAuthFilter(
            @Value("${cloudlens.internal.processor-secret:}") String configuredSecret) {
        this.configuredSecret = configuredSecret;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = resolveApplicationPath(request);
        return !path.startsWith(INTERNAL_API_PREFIX) && !path.equals("/api/internal");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String providedSecret = request.getHeader(PROCESSOR_SECRET_HEADER);
        if (isValidSecret(configuredSecret, providedSecret)) {
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            "internal-processor",
                            null,
                            List.of(new SimpleGrantedAuthority(ROLE_INTERNAL_PROCESSOR))
                    );
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
            SecurityContextHolder.getContext().setAuthentication(authentication);
        }

        filterChain.doFilter(request, response);
    }

    static boolean isValidSecret(String expected, String provided) {
        if (!StringUtils.hasText(expected) || !StringUtils.hasText(provided)) {
            return false;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] expectedDigest = digest.digest(expected.getBytes(StandardCharsets.UTF_8));
            byte[] providedDigest = digest.digest(provided.getBytes(StandardCharsets.UTF_8));
            return MessageDigest.isEqual(expectedDigest, providedDigest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }

    private static String resolveApplicationPath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (StringUtils.hasText(servletPath)) {
            return servletPath;
        }
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (StringUtils.hasText(contextPath) && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri != null ? uri : "";
    }
}
