package com.cloudlens.backend.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import java.io.IOException;

final class SecurityJsonErrorWriter {

    private SecurityJsonErrorWriter() {
    }

    static void writeError(HttpServletRequest request,
                           HttpServletResponse response,
                           HttpStatus status,
                           String message) throws IOException {
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setStatus(status.value());

        String escapedMessage = escapeJson(message);
        String escapedPath = escapeJson(request.getRequestURI());

        String json = String.format(
                "{\"status\":%d,\"message\":\"%s\",\"path\":\"%s\"}",
                status.value(),
                escapedMessage,
                escapedPath
        );

        response.getWriter().write(json);
    }

    static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
