package com.cloudlens.backend.service;

import java.util.Base64;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class ImageValidationUtil {

    public static final long MAX_FILE_SIZE_BYTES = 10L * 1024L * 1024L;
    public static final int MAX_FILENAME_LENGTH = 200;
    public static final int MAX_HEADER_BYTES = 16;
    // Base64 length for up to 16 bytes: ceil(16 / 3) * 4 = 24 characters
    public static final int MAX_HEADER_BASE64_LENGTH = 24;

    private static final Map<String, Set<String>> ALLOWED_MIME_TO_EXTENSIONS = Map.of(
            "image/jpeg", Set.of("jpg", "jpeg"),
            "image/png", Set.of("png"),
            "image/webp", Set.of("webp")
    );

    private static final Map<String, String> CANONICAL_EXTENSION = Map.of(
            "image/jpeg", "jpg",
            "image/png", "png",
            "image/webp", "webp"
    );

    private ImageValidationUtil() {
    }

    public record ValidatedUploadMetadata(
            String sanitizedOriginalName,
            String canonicalMimeType,
            String canonicalExtension,
            long fileSize
    ) {
    }

    public static ValidatedUploadMetadata validateUploadMetadata(String fileName,
                                                                 String fileType,
                                                                 long fileSize,
                                                                 long maxFileSizeBytes) {
        if (fileSize <= 0) {
            throw new IllegalArgumentException("File size must be greater than zero.");
        }
        if (fileSize > maxFileSizeBytes) {
            throw new IllegalArgumentException(
                    "File size exceeds the maximum allowed limit of " + formatSizeLimit(maxFileSizeBytes) + "."
            );
        }

        if (fileName == null || fileName.isBlank()) {
            throw new IllegalArgumentException("File name is required.");
        }

        String trimmedName = fileName.trim();
        if (trimmedName.length() > MAX_FILENAME_LENGTH) {
            throw new IllegalArgumentException("File name exceeds maximum allowed length of 200 characters.");
        }
        if (containsSuspiciousCharacters(trimmedName)) {
            throw new IllegalArgumentException("File name contains invalid or unsafe characters.");
        }

        int lastDot = trimmedName.lastIndexOf('.');
        if (lastDot <= 0 || lastDot >= trimmedName.length() - 1) {
            throw new IllegalArgumentException("File name must include a valid image extension (.jpg, .jpeg, .png, or .webp).");
        }
        String extension = trimmedName.substring(lastDot + 1).toLowerCase(Locale.ROOT);

        if (fileType == null || fileType.isBlank()) {
            throw new IllegalArgumentException("File MIME type is required.");
        }
        String normalizedMime = fileType.trim().toLowerCase(Locale.ROOT);
        Set<String> allowedExtensions = ALLOWED_MIME_TO_EXTENSIONS.get(normalizedMime);
        if (allowedExtensions == null) {
            throw new IllegalArgumentException("Unsupported MIME type. Only image/jpeg, image/png, and image/webp are allowed.");
        }
        if (!allowedExtensions.contains(extension)) {
            throw new IllegalArgumentException("File extension does not match declared MIME type.");
        }

        return new ValidatedUploadMetadata(
                trimmedName,
                normalizedMime,
                CANONICAL_EXTENSION.get(normalizedMime),
                fileSize
        );
    }

    public static void validateOptionalHeaderBase64(String fileHeaderBase64, String canonicalMimeType) {
        if (fileHeaderBase64 == null || fileHeaderBase64.isBlank()) {
            return;
        }
        String trimmed = fileHeaderBase64.trim();
        if (trimmed.length() > MAX_HEADER_BASE64_LENGTH) {
            throw new IllegalArgumentException("Image header payload exceeds the maximum allowed 16 bytes.");
        }
        byte[] headerBytes;
        try {
            headerBytes = Base64.getDecoder().decode(trimmed);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Malformed image header payload.");
        }
        if (headerBytes.length > MAX_HEADER_BYTES) {
            throw new IllegalArgumentException("Image header payload exceeds the maximum allowed 16 bytes.");
        }
        if (!hasValidMagicBytes(headerBytes, canonicalMimeType)) {
            throw new IllegalArgumentException("File content does not match the declared JPEG, PNG, or WebP format.");
        }
    }

    public static boolean hasValidMagicBytes(byte[] bytes, String canonicalMimeType) {
        if (bytes == null || canonicalMimeType == null) {
            return false;
        }
        return switch (canonicalMimeType.toLowerCase(Locale.ROOT)) {
            case "image/jpeg" -> bytes.length >= 3
                    && (bytes[0] & 0xFF) == 0xFF
                    && (bytes[1] & 0xFF) == 0xD8
                    && (bytes[2] & 0xFF) == 0xFF;
            case "image/png" -> bytes.length >= 8
                    && (bytes[0] & 0xFF) == 0x89
                    && (bytes[1] & 0xFF) == 0x50
                    && (bytes[2] & 0xFF) == 0x4E
                    && (bytes[3] & 0xFF) == 0x47
                    && (bytes[4] & 0xFF) == 0x0D
                    && (bytes[5] & 0xFF) == 0x0A
                    && (bytes[6] & 0xFF) == 0x1A
                    && (bytes[7] & 0xFF) == 0x0A;
            case "image/webp" -> bytes.length >= 12
                    && bytes[0] == 'R' && bytes[1] == 'I' && bytes[2] == 'F' && bytes[3] == 'F'
                    && bytes[8] == 'W' && bytes[9] == 'E' && bytes[10] == 'B' && bytes[11] == 'P';
            default -> false;
        };
    }

    public static String buildSafeRawObjectKey(Long mediaId, String canonicalExtension) {
        String safeFile = UUID.randomUUID().toString().replace("-", "");
        return "raw/" + mediaId + "/" + safeFile + "." + canonicalExtension;
    }

    public static String formatSizeLimit(long bytes) {
        if (bytes >= 1024L * 1024L && bytes % (1024L * 1024L) == 0) {
            return (bytes / (1024L * 1024L)) + " MiB";
        }
        if (bytes >= 1024L && bytes % 1024L == 0) {
            return (bytes / 1024L) + " KiB";
        }
        return bytes + " bytes";
    }

    private static boolean containsSuspiciousCharacters(String name) {
        if (name.contains("..") || name.contains("/") || name.contains("\\")) {
            return true;
        }
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }
}
