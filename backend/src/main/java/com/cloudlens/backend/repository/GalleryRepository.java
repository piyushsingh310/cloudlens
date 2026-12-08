package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.Gallery;
import com.cloudlens.backend.enums.GalleryVisibility;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface GalleryRepository extends JpaRepository<Gallery, Long> {

    @Query("""
            SELECT g
            FROM Gallery g
            JOIN FETCH g.partner
            WHERE g.partner.id = :partnerId
            ORDER BY g.createdAt DESC
            """)
    List<Gallery> findByPartnerIdOrderByCreatedAtDesc(@Param("partnerId") Long partnerId);

    @Query("""
            SELECT g
            FROM Gallery g
            JOIN FETCH g.partner
            WHERE g.visibility = :visibility
            ORDER BY g.createdAt DESC
            """)
    List<Gallery> findByVisibilityOrderByCreatedAtDesc(@Param("visibility") GalleryVisibility visibility);

    @Query("""
            SELECT g
            FROM Gallery g
            JOIN FETCH g.partner
            WHERE g.id = :id AND g.visibility = com.cloudlens.backend.enums.GalleryVisibility.PUBLIC
            """)
    Optional<Gallery> findPublicById(@Param("id") Long id);

    @Query("""
            SELECT g
            FROM Gallery g
            JOIN FETCH g.partner
            WHERE g.shareTokenHash = :shareTokenHash
            """)
    Optional<Gallery> findByShareTokenHash(@Param("shareTokenHash") String shareTokenHash);
}
