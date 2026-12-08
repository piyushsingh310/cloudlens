package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.SavedMedia;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SavedMediaRepository extends JpaRepository<SavedMedia, Long> {

    @Query("""
            SELECT s
            FROM SavedMedia s
            JOIN FETCH s.media m
            LEFT JOIN FETCH m.gallery g
            LEFT JOIN FETCH g.partner
            WHERE s.user.id = :userId
            ORDER BY s.createdAt DESC
            """)
    List<SavedMedia> findByUserIdWithMediaOrderByCreatedAtDesc(@Param("userId") Long userId);

    Optional<SavedMedia> findByUserIdAndMediaId(Long userId, Long mediaId);

    boolean existsByUserIdAndMediaId(Long userId, Long mediaId);

    void deleteByUserIdAndMediaId(Long userId, Long mediaId);

    @Modifying
    @Query("DELETE FROM SavedMedia s WHERE s.media.id = :mediaId")
    void deleteByMediaId(@Param("mediaId") Long mediaId);
}
