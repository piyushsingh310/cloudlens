package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface MediaUploadRepository extends JpaRepository<MediaUpload, Long> {

    Optional<MediaUpload> findByRawObjectKey(String rawObjectKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MediaUpload m WHERE m.rawObjectKey = :rawObjectKey")
    Optional<MediaUpload> findByRawObjectKeyForUpdate(@Param("rawObjectKey") String rawObjectKey);

    Optional<MediaUpload> findByCompressedObjectKey(String compressedObjectKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM MediaUpload m WHERE m.id = :id")
    Optional<MediaUpload> findByIdForUpdate(@Param("id") Long id);

    @Query("""
            SELECT m
            FROM MediaUpload m
            LEFT JOIN FETCH m.gallery
            LEFT JOIN FETCH m.user
            WHERE m.id = :id
            """)
    Optional<MediaUpload> findByIdWithGalleryAndUser(@Param("id") Long id);

    @Query("""
            SELECT COALESCE(SUM(m.reservedBytes), 0)
            FROM MediaUpload m
            WHERE m.reservationStatus IN (
                com.cloudlens.backend.enums.ReservationStatus.RESERVED,
                com.cloudlens.backend.enums.ReservationStatus.RETAINED,
                com.cloudlens.backend.enums.ReservationStatus.PENDING_CLEANUP,
                com.cloudlens.backend.enums.ReservationStatus.EXPIRED
            )
              AND m.reservedBytes IS NOT NULL
            """)
    long sumActiveReservedBytes();

    @Query("""
            SELECT m
            FROM MediaUpload m
            WHERE m.deletedAt IS NULL
              AND m.reservationStatus = com.cloudlens.backend.enums.ReservationStatus.RESERVED
              AND m.reservationExpiresAt IS NOT NULL
              AND m.reservationExpiresAt < :cutoff
            """)
    List<MediaUpload> findExpiredReservations(@Param("cutoff") LocalDateTime cutoff);

    @Query("""
            SELECT m
            FROM MediaUpload m
            WHERE (m.reservationStatus = com.cloudlens.backend.enums.ReservationStatus.PENDING_CLEANUP
                   OR (m.reservationStatus = com.cloudlens.backend.enums.ReservationStatus.RELEASED
                       AND m.deletedAt IS NOT NULL))
              AND (m.storageAccountingUnresolved IS NULL OR m.storageAccountingUnresolved = false)
              AND (m.cleanupEligibleAt IS NULL OR m.cleanupEligibleAt <= :now)
              AND (m.cleanupLeaseUntil IS NULL OR m.cleanupLeaseUntil < :now)
            ORDER BY m.cleanupEligibleAt ASC, m.id ASC
            """)
    List<MediaUpload> findClaimablePendingCleanup(@Param("now") LocalDateTime now, Pageable pageable);

    @Query("""
            SELECT m
            FROM MediaUpload m
            WHERE m.reservationStatus IS NULL
               OR m.storageAccountingUnresolved = true
               OR (m.reservationStatus IN (
                       com.cloudlens.backend.enums.ReservationStatus.RESERVED,
                       com.cloudlens.backend.enums.ReservationStatus.RETAINED,
                       com.cloudlens.backend.enums.ReservationStatus.PENDING_CLEANUP,
                       com.cloudlens.backend.enums.ReservationStatus.EXPIRED
                   ) AND m.reservedBytes IS NULL)
               OR ((m.rawObjectKey IS NULL OR TRIM(m.rawObjectKey) = '')
                   AND NOT (m.status = com.cloudlens.backend.enums.UploadStatus.COMPLETED
                            AND m.compressedObjectKey IS NOT NULL
                            AND TRIM(m.compressedObjectKey) <> ''))
               OR (m.legacyRawUrl IS NOT NULL AND TRIM(m.legacyRawUrl) <> ''
                   AND (m.rawObjectKey IS NULL OR TRIM(m.rawObjectKey) = ''))
               OR (m.legacyCompressedUrl IS NOT NULL AND TRIM(m.legacyCompressedUrl) <> ''
                   AND (m.compressedObjectKey IS NULL OR TRIM(m.compressedObjectKey) = ''))
               OR (m.rawObjectKey IS NOT NULL AND (m.rawObjectKey LIKE '%://%' OR m.rawObjectKey LIKE '%?%' OR m.rawObjectKey LIKE '%#%' OR m.rawObjectKey LIKE '/%'))
               OR (m.compressedObjectKey IS NOT NULL AND TRIM(m.compressedObjectKey) <> ''
                   AND (m.compressedObjectKey LIKE '%://%' OR m.compressedObjectKey LIKE '%?%' OR m.compressedObjectKey LIKE '%#%' OR m.compressedObjectKey LIKE '/%'))
            ORDER BY m.id ASC
            """)
    List<MediaUpload> findUnreconciledLegacyRecords();

    @Query("""
            SELECT COUNT(m)
            FROM MediaUpload m
            WHERE m.reservationStatus IS NULL
               OR m.storageAccountingUnresolved = true
               OR (m.reservationStatus IN (
                       com.cloudlens.backend.enums.ReservationStatus.RESERVED,
                       com.cloudlens.backend.enums.ReservationStatus.RETAINED,
                       com.cloudlens.backend.enums.ReservationStatus.PENDING_CLEANUP,
                       com.cloudlens.backend.enums.ReservationStatus.EXPIRED
                   ) AND m.reservedBytes IS NULL)
               OR ((m.rawObjectKey IS NULL OR TRIM(m.rawObjectKey) = '')
                   AND NOT (m.status = com.cloudlens.backend.enums.UploadStatus.COMPLETED
                            AND m.compressedObjectKey IS NOT NULL
                            AND TRIM(m.compressedObjectKey) <> ''))
               OR (m.legacyRawUrl IS NOT NULL AND TRIM(m.legacyRawUrl) <> ''
                   AND (m.rawObjectKey IS NULL OR TRIM(m.rawObjectKey) = ''))
               OR (m.legacyCompressedUrl IS NOT NULL AND TRIM(m.legacyCompressedUrl) <> ''
                   AND (m.compressedObjectKey IS NULL OR TRIM(m.compressedObjectKey) = ''))
               OR (m.rawObjectKey IS NOT NULL AND (m.rawObjectKey LIKE '%://%' OR m.rawObjectKey LIKE '%?%' OR m.rawObjectKey LIKE '%#%' OR m.rawObjectKey LIKE '/%'))
               OR (m.compressedObjectKey IS NOT NULL AND TRIM(m.compressedObjectKey) <> ''
                   AND (m.compressedObjectKey LIKE '%://%' OR m.compressedObjectKey LIKE '%?%' OR m.compressedObjectKey LIKE '%#%' OR m.compressedObjectKey LIKE '/%'))
            """)
    long countUnreconciledLegacyRecords();

    @Query("""
            SELECT m
            FROM MediaUpload m
            LEFT JOIN FETCH m.gallery
            WHERE m.user.id = :userId
              AND m.deletedAt IS NULL
            ORDER BY m.createdAt DESC
            """)
    List<MediaUpload> findByUserIdWithGalleryOrderByCreatedAtDesc(@Param("userId") Long userId);

    @Query("""
            SELECT m
            FROM MediaUpload m
            WHERE m.gallery.id = :galleryId
              AND m.deletedAt IS NULL
              AND m.receivedAt IS NOT NULL
              AND m.status <> com.cloudlens.backend.enums.UploadStatus.FAILED
            ORDER BY m.createdAt DESC
            """)
    List<MediaUpload> findVisibleByGalleryId(@Param("galleryId") Long galleryId);

    @Query("""
            SELECT COUNT(m)
            FROM MediaUpload m
            WHERE m.gallery.id = :galleryId
              AND m.deletedAt IS NULL
              AND m.receivedAt IS NOT NULL
              AND m.status <> com.cloudlens.backend.enums.UploadStatus.FAILED
            """)
    long countVisibleByGalleryId(@Param("galleryId") Long galleryId);

    @Modifying
    @Query("UPDATE MediaUpload m SET m.gallery = null WHERE m.gallery.id = :galleryId")
    void clearGalleryReference(@Param("galleryId") Long galleryId);

    long countByUserIdAndDeletedAtIsNull(Long userId);

    long countByUserIdAndDeletedAtIsNullAndStatus(Long userId, UploadStatus status);

    long countByUserIdAndDeletedAtIsNullAndReceivedAtIsNotNull(Long userId);

    @Query("""
            SELECT COALESCE(SUM(m.originalSizeBytes), 0)
            FROM MediaUpload m
            WHERE m.user.id = :userId
              AND m.deletedAt IS NULL
              AND m.receivedAt IS NOT NULL
              AND m.status <> com.cloudlens.backend.enums.UploadStatus.FAILED
            """)
    long sumConfirmedOriginalSizeBytesByUserId(@Param("userId") Long userId);

    @Query("""
            SELECT COALESCE(SUM(m.reservedBytes), 0)
            FROM MediaUpload m
            WHERE m.user.id = :userId
              AND m.deletedAt IS NULL
              AND m.reservationStatus IN :statuses
            """)
    long sumReservedBytesByUserIdAndStatuses(@Param("userId") Long userId,
                                             @Param("statuses") List<ReservationStatus> statuses);
}
