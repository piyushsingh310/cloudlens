package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.OtpRateLimit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface OtpRateLimitRepository extends JpaRepository<OtpRateLimit, Long> {

    Optional<OtpRateLimit> findByRateKey(String rateKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM OtpRateLimit r WHERE r.rateKey = :rateKey")
    Optional<OtpRateLimit> findByRateKeyForUpdate(@Param("rateKey") String rateKey);

    @Modifying
    @Query(value = """
            INSERT INTO otp_rate_limits (rate_key, window_started_at, request_count, updated_at)
            VALUES (:rateKey, :windowStartedAt, 0, :now)
            ON CONFLICT (rate_key) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(@Param("rateKey") String rateKey,
                        @Param("windowStartedAt") LocalDateTime windowStartedAt,
                        @Param("now") LocalDateTime now);

    @Modifying
    @Query(value = """
            DELETE FROM otp_rate_limits
            WHERE id IN (
                SELECT id FROM otp_rate_limits
                WHERE window_started_at < :cutoff
                ORDER BY id
                LIMIT :batchSize
            )
            """, nativeQuery = true)
    int deleteExpiredBatch(@Param("cutoff") LocalDateTime cutoff, @Param("batchSize") int batchSize);
}
