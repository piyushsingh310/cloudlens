package com.cloudlens.backend.service;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizes and validates S3 object keys and recognized legacy S3 URLs without
 * mutating legitimate key characters via form-style URL decoding.
 */
public final class S3KeyNormalizer {

    public enum Status {
        EMPTY,
        VALID_KEY,
        INVALID_OR_AMBIGUOUS
    }

    public record NormalizationResult(Status status, String normalizedKey, String reason) {
        public boolean isValidKey() {
            return status == Status.VALID_KEY && normalizedKey != null && !normalizedKey.isBlank();
        }

        public static NormalizationResult empty() {
            return new NormalizationResult(Status.EMPTY, null, "Key or URL is empty");
        }

        public static NormalizationResult valid(String key) {
            return new NormalizationResult(Status.VALID_KEY, key, null);
        }

        public static NormalizationResult ambiguous(String reason) {
            return new NormalizationResult(Status.INVALID_OR_AMBIGUOUS, null, reason);
        }
    }

    private static final String AWS_REGION_REGEX = "[a-z]{2}(?:-[a-z0-9]+)+-\\d+";
    private static final Pattern PATH_STYLE_HOST_PATTERN = Pattern.compile(
            "^s3(?:\\.dualstack)?(?:[.-]" + AWS_REGION_REGEX + ")?\\.amazonaws\\.com$"
    );
    private static final Pattern SCHEME_PREFIX_PATTERN = Pattern.compile("^[a-zA-Z][a-zA-Z0-9+.-]*:.*");

    private S3KeyNormalizer() {
    }

    public static NormalizationResult normalize(String rawValue, String expectedBucketName) {
        if (rawValue == null || rawValue.isBlank()) {
            return NormalizationResult.empty();
        }

        String trimmed = rawValue.trim();
        if (containsControlChars(trimmed)) {
            return NormalizationResult.ambiguous("Value contains control characters");
        }

        if (trimmed.contains("://")) {
            return normalizeUri(trimmed, expectedBucketName);
        }

        if (SCHEME_PREFIX_PATTERN.matcher(trimmed).matches()) {
            return NormalizationResult.ambiguous("Unsupported URI format without authority");
        }

        if (trimmed.contains("?") || trimmed.contains("#")) {
            return NormalizationResult.ambiguous("Plain key contains query or fragment delimiter");
        }

        return validatePlainKey(trimmed);
    }

    private static NormalizationResult normalizeUri(String rawUri, String expectedBucketName) {
        URI uri;
        try {
            uri = URI.create(rawUri);
        } catch (IllegalArgumentException ex) {
            return NormalizationResult.ambiguous("Malformed URI syntax");
        }

        String scheme = uri.getScheme();
        if (scheme == null) {
            return NormalizationResult.ambiguous("Missing URI scheme");
        }
        String lowerScheme = scheme.toLowerCase(Locale.ROOT);
        if (!lowerScheme.equals("http") && !lowerScheme.equals("https") && !lowerScheme.equals("s3")) {
            return NormalizationResult.ambiguous("Unsupported URI scheme");
        }

        if (uri.getRawUserInfo() != null || uri.getPort() != -1) {
            return NormalizationResult.ambiguous("Unexpected credentials or port in S3 URI");
        }

        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            return NormalizationResult.ambiguous("Missing host or bucket in S3 URI");
        }
        String lowerHost = host.toLowerCase(Locale.ROOT);

        if (expectedBucketName == null || expectedBucketName.isBlank()) {
            return NormalizationResult.ambiguous("Configured bucket name is unavailable for verification");
        }
        String lowerBucket = expectedBucketName.trim().toLowerCase(Locale.ROOT);

        String rawPath = uri.getRawPath();
        if (rawPath == null || !rawPath.startsWith("/")) {
            return NormalizationResult.ambiguous("S3 URI path is empty");
        }

        String rawKeySegment;
        if (lowerScheme.equals("s3")) {
            if (!lowerHost.equals(lowerBucket)) {
                return NormalizationResult.ambiguous("s3:// URI bucket does not match configured bucket");
            }
            rawKeySegment = rawPath.substring(1);
        } else if (isVirtualHostedBucketHost(lowerHost, lowerBucket)) {
            rawKeySegment = rawPath.substring(1);
        } else if (PATH_STYLE_HOST_PATTERN.matcher(lowerHost).matches()) {
            String bucketPrefix = "/" + expectedBucketName.trim() + "/";
            String lowerBucketPrefix = "/" + lowerBucket + "/";
            if (rawPath.startsWith(bucketPrefix)) {
                rawKeySegment = rawPath.substring(bucketPrefix.length());
            } else if (rawPath.toLowerCase(Locale.ROOT).startsWith(lowerBucketPrefix)) {
                rawKeySegment = rawPath.substring(lowerBucketPrefix.length());
            } else {
                return NormalizationResult.ambiguous("Path-style S3 URI does not target the configured bucket");
            }
        } else {
            return NormalizationResult.ambiguous("HTTP URL host is not a recognized S3 endpoint for configured bucket");
        }

        if (rawKeySegment.isBlank()) {
            return NormalizationResult.ambiguous("Extracted object key from S3 URI is empty");
        }

        // Decode RFC 3986 percent-escapes in path only without converting '+' into spaces
        String decodedKey;
        try {
            URI pathOnlyUri = URI.create("s3://h/" + rawKeySegment);
            decodedKey = pathOnlyUri.getPath().substring(1);
        } catch (IllegalArgumentException ex) {
            return NormalizationResult.ambiguous("Invalid percent-encoding in S3 URI path");
        }

        return validatePlainKey(decodedKey);
    }

    private static boolean isVirtualHostedBucketHost(String lowerHost, String lowerBucket) {
        Pattern virtualHostedPattern = Pattern.compile(
                "^" + Pattern.quote(lowerBucket)
                        + "\\.s3(?:\\.dualstack)?(?:[.-]" + AWS_REGION_REGEX + ")?\\.amazonaws\\.com$"
        );
        return virtualHostedPattern.matcher(lowerHost).matches();
    }

    private static NormalizationResult validatePlainKey(String key) {
        if (key == null || key.isBlank()) {
            return NormalizationResult.ambiguous("Extracted object key is blank");
        }
        if (key.startsWith("/") || key.contains("\\") || containsControlChars(key)) {
            return NormalizationResult.ambiguous("Object key contains invalid leading slash or path separator");
        }
        if (key.contains("//")) {
            return NormalizationResult.ambiguous("Object key contains empty path segment");
        }
        String[] segments = key.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                return NormalizationResult.ambiguous("Object key contains invalid or traversal path segment");
            }
        }
        return NormalizationResult.valid(key);
    }

    private static boolean containsControlChars(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7F) {
                return true;
            }
        }
        return false;
    }
}
