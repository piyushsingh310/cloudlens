package com.cloudlens.backend.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class S3KeyNormalizerTest {

    private static final String BUCKET = "test-cloudlens-bucket";

    @Test
    void normalizesVirtualHostedS3UrlsAndStripsQueryAndFragment() {
        S3KeyNormalizer.NormalizationResult regional = S3KeyNormalizer.normalize(
                "https://test-cloudlens-bucket.s3.ap-south-1.amazonaws.com/raw/12/photo.jpg?X-Amz-Algorithm=AWS4-HMAC-SHA256&X-Amz-Signature=dummy#top",
                BUCKET
        );
        assertTrue(regional.isValidKey());
        assertEquals("raw/12/photo.jpg", regional.normalizedKey());

        S3KeyNormalizer.NormalizationResult legacyDash = S3KeyNormalizer.normalize(
                "https://test-cloudlens-bucket.s3-ap-south-1.amazonaws.com/compressed/12/hero.webp#preview",
                BUCKET
        );
        assertTrue(legacyDash.isValidKey());
        assertEquals("compressed/12/hero.webp", legacyDash.normalizedKey());

        S3KeyNormalizer.NormalizationResult global = S3KeyNormalizer.normalize(
                "http://test-cloudlens-bucket.s3.amazonaws.com/raw/abc/pic.png?versionId=123",
                BUCKET
        );
        assertTrue(global.isValidKey());
        assertEquals("raw/abc/pic.png", global.normalizedKey());
    }

    @Test
    void normalizesPathStyleS3UrlsAndValidatesBucketPrefix() {
        S3KeyNormalizer.NormalizationResult valid = S3KeyNormalizer.normalize(
                "https://s3.ap-south-1.amazonaws.com/test-cloudlens-bucket/raw/5/img.png?v=1#frag",
                BUCKET
        );
        assertTrue(valid.isValidKey());
        assertEquals("raw/5/img.png", valid.normalizedKey());

        S3KeyNormalizer.NormalizationResult wrongBucket = S3KeyNormalizer.normalize(
                "https://s3.ap-south-1.amazonaws.com/other-bucket/raw/5/img.png",
                BUCKET
        );
        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS, wrongBucket.status());

        S3KeyNormalizer.NormalizationResult missingKey = S3KeyNormalizer.normalize(
                "https://s3.ap-south-1.amazonaws.com/test-cloudlens-bucket/",
                BUCKET
        );
        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS, missingKey.status());
    }

    @Test
    void normalizesS3SchemeUrisAndRejectsOtherBuckets() {
        S3KeyNormalizer.NormalizationResult valid = S3KeyNormalizer.normalize(
                "s3://test-cloudlens-bucket/raw/9/sample.webp?ignored=1#frag",
                BUCKET
        );
        assertTrue(valid.isValidKey());
        assertEquals("raw/9/sample.webp", valid.normalizedKey());

        S3KeyNormalizer.NormalizationResult wrongBucket = S3KeyNormalizer.normalize(
                "s3://wrong-bucket/raw/9/sample.webp",
                BUCKET
        );
        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS, wrongBucket.status());
    }

    @Test
    void preservesLegitimateKeyCharactersWithoutBlindFormDecoding() {
        S3KeyNormalizer.NormalizationResult withPlusUrl = S3KeyNormalizer.normalize(
                "https://test-cloudlens-bucket.s3.ap-south-1.amazonaws.com/raw/7/photo+v1%20final.jpg",
                BUCKET
        );
        assertTrue(withPlusUrl.isValidKey());
        assertEquals("raw/7/photo+v1 final.jpg", withPlusUrl.normalizedKey());

        S3KeyNormalizer.NormalizationResult encodedPlusUrl = S3KeyNormalizer.normalize(
                "https://test-cloudlens-bucket.s3.ap-south-1.amazonaws.com/raw/7/photo%2Bv2.jpg",
                BUCKET
        );
        assertTrue(encodedPlusUrl.isValidKey());
        assertEquals("raw/7/photo+v2.jpg", encodedPlusUrl.normalizedKey());

        S3KeyNormalizer.NormalizationResult plainKeyWithPercent = S3KeyNormalizer.normalize(
                "raw/7/100%off+sale.jpg",
                BUCKET
        );
        assertTrue(plainKeyWithPercent.isValidKey());
        assertEquals("raw/7/100%off+sale.jpg", plainKeyWithPercent.normalizedKey());
    }

    @Test
    void rejectsAmbiguousOrMaliciousValuesSafely() {
        assertEquals(S3KeyNormalizer.Status.EMPTY, S3KeyNormalizer.normalize(null, BUCKET).status());
        assertEquals(S3KeyNormalizer.Status.EMPTY, S3KeyNormalizer.normalize("   ", BUCKET).status());

        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS,
                S3KeyNormalizer.normalize("https://cdn.example.com/raw/1/cat.jpg", BUCKET).status());
        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS,
                S3KeyNormalizer.normalize("https://other-bucket.s3.ap-south-1.amazonaws.com/raw/1/cat.jpg", BUCKET).status());
        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS,
                S3KeyNormalizer.normalize("https://test-cloudlens-bucket.s3.ap-south-1.amazonaws.com/raw/../secret.jpg", BUCKET).status());
        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS,
                S3KeyNormalizer.normalize("/raw/1/leading-slash.jpg", BUCKET).status());
        assertEquals(S3KeyNormalizer.Status.INVALID_OR_AMBIGUOUS,
                S3KeyNormalizer.normalize("raw/1/bad.jpg?X-Amz-Signature=leak", BUCKET).status());
    }
}
