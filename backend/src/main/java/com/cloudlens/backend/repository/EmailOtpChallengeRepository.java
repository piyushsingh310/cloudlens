package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.EmailOtpChallenge;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;

public interface EmailOtpChallengeRepository extends JpaRepository<EmailOtpChallenge, Long> {

    Optional<EmailOtpChallenge> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM EmailOtpChallenge c WHERE c.email = :email")
    Optional<EmailOtpChallenge> findByEmailForUpdate(@Param("email") String email);

    @Modifying
    @Query(value = """
            INSERT INTO email_otp_challenges
                (email, otp_hash, expires_at, last_sent_at, attempt_count, invalidated, created_at, updated_at)
            VALUES
                (:email, :otpHash, :expiresAt, :lastSentAt, 0, true, :now, :now)
            ON CONFLICT (email) DO NOTHING
            """, nativeQuery = true)
    void insertPlaceholderIfAbsent(@Param("email") String email,
                                   @Param("otpHash") String otpHash,
                                   @Param("expiresAt") LocalDateTime expiresAt,
                                   @Param("lastSentAt") LocalDateTime lastSentAt,
                                   @Param("now") LocalDateTime now);

    /**
     * Deletes a bounded batch of expired, consumed, or abandoned invalidated challenges.
     * Never deletes active OTP challenges or valid, unconsumed verifications.
     */
    @Modifying
    @Query(value = """
            DELETE FROM email_otp_challenges
            WHERE id IN (
                SELECT id FROM email_otp_challenges
                WHERE (
                    (consumed_at IS NOT NULL AND consumed_at < :cutoff)
                    OR (verified_at IS NULL AND expires_at < :cutoff)
                    OR (verified_at IS NOT NULL AND consumed_at IS NULL AND verification_expires_at < :cutoff)
                    OR (invalidated = TRUE AND updated_at < :cutoff)
                )
                  AND NOT (
                    (consumed_at IS NULL AND invalidated = FALSE AND verified_at IS NULL AND expires_at >= :now)
                    OR (consumed_at IS NULL AND invalidated = FALSE AND verified_at IS NOT NULL AND verification_expires_at >= :now)
                  )
                ORDER BY id
                LIMIT :batchSize
            )
            """, nativeQuery = true)
    int deleteEligibleChallengesBatch(@Param("cutoff") LocalDateTime cutoff,
                                      @Param("now") LocalDateTime now,
                                      @Param("batchSize") int batchSize);
}
