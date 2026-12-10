package com.cloudlens.backend.service;

import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class S3PresignerVerificationTest {

    @Test
    void presignedPutObjectCryptographicallySignsContentLengthAndIfNoneMatch() {
        try (S3Presigner presigner = S3Presigner.builder()
                .region(Region.AP_SOUTH_1)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create("test-access", "test-secret")))
                .build()) {

            PutObjectRequest putObjectRequest = PutObjectRequest.builder()
                    .bucket("test-bucket")
                    .key("raw/1/sample.jpg")
                    .contentType("image/jpeg")
                    .contentLength(2048L)
                    .ifNoneMatch("*")
                    .build();

            PresignedPutObjectRequest presigned = presigner.presignPutObject(
                    PutObjectPresignRequest.builder()
                            .signatureDuration(Duration.ofMinutes(10))
                            .putObjectRequest(putObjectRequest)
                            .build()
            );

            assertEquals(List.of("2048"), presigned.signedHeaders().get("content-length"));
            assertEquals(List.of("*"), presigned.signedHeaders().get("if-none-match"));
            assertEquals(List.of("image/jpeg"), presigned.signedHeaders().get("content-type"));

            String query = presigned.url().getQuery();
            assertNotNull(query);
            assertTrue(query.contains("content-length"), "X-Amz-SignedHeaders must include content-length");
            assertTrue(query.contains("if-none-match"), "X-Amz-SignedHeaders must include if-none-match");
            assertTrue(query.contains("content-type"), "X-Amz-SignedHeaders must include content-type");
        }
    }
}
