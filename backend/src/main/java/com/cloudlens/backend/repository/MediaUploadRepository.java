package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.enums.ReservationStatus;
import com.cloudlens.backend.enums.UploadStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface MediaUploadRepository extends JpaRepository<MediaUpload, Long> {

    @Query("""
            SELECT COALESCE(SUM(m.reservedBytes), 0)
            FROM MediaUpload m
            WHERE m.reservationStatus IN (
                com.cloudlens.backend.enums.ReservationStatus.RESERVED,
                com.cloudlens.backend.enums.ReservationStatus.RETAINED
            )
            """)
    long sumActiveReservedBytes();

    @Query("""
            SELECT m
            FROM MediaUpload m
            WHERE m.reservationStatus = com.cloudlens.backend.enums.ReservationStatus.RESERVED
              AND m.reservationExpiresAt IS NOT NULL
              AND m.reservationExpiresAt < :cutoff
            """)
    List<MediaUpload> findExpiredReservations(@Param("cutoff") LocalDateTime cutoff);

    @Query("""
            SELECT m
            FROM MediaUpload m
            LEFT JOIN FETCH m.gallery
            WHERE m.user.id = :userId
            ORDER BY m.createdAt DESC
            """)
    List<MediaUpload> findByUserIdWithGalleryOrderByCreatedAtDesc(@Param("userId") Long userId);

    @Query("""
            SELECT m
            FROM MediaUpload m
            WHERE m.gallery.id = :galleryId
              AND m.receivedAt IS NOT NULL
              AND m.status <> com.cloudlens.backend.enums.UploadStatus.FAILED
            ORDER BY m.createdAt DESC
            """)
    List<MediaUpload> findVisibleByGalleryId(@Param("galleryId") Long galleryId);

    @Query("""
            SELECT COUNT(m)
            FROM MediaUpload m
            WHERE m.gallery.id = :galleryId
              AND m.receivedAt IS NOT NULL
              AND m.status <> com.cloudlens.backend.enums.UploadStatus.FAILED
            """)
    long countVisibleByGalleryId(@Param("galleryId") Long galleryId);

    @Modifying
    @Query("UPDATE MediaUpload m SET m.gallery = null WHERE m.gallery.id = :galleryId")
    void clearGalleryReference(@Param("galleryId") Long galleryId);

    long countByUserId(Long userId);

    long countByUserIdAndStatus(Long userId, UploadStatus status);

    long countByUserIdAndReceivedAtIsNotNull(Long userId);

    @Query("""
            SELECT COALESCE(SUM(m.originalSizeBytes), 0)
            FROM MediaUpload m
            WHERE m.user.id = :userId
              AND m.receivedAt IS NOT NULL
              AND m.status <> com.cloudlens.backend.enums.UploadStatus.FAILED
            """)
    long sumConfirmedOriginalSizeBytesByUserId(@Param("userId") Long userId);

    @Query("""
            SELECT COALESCE(SUM(m.reservedBytes), 0)
            FROM MediaUpload m
            WHERE m.user.id = :userId
              AND m.reservationStatus IN :statuses
            """)
    long sumReservedBytesByUserIdAndStatuses(@Param("userId") Long userId,
                                             @Param("statuses") List<ReservationStatus> statuses);
}
