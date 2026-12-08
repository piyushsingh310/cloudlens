package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.StorageQuota;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface StorageQuotaRepository extends JpaRepository<StorageQuota, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT q FROM StorageQuota q WHERE q.id = :id")
    Optional<StorageQuota> findByIdForUpdate(@Param("id") Long id);

    @Modifying
    @Query(value = "INSERT INTO storage_quota (id, updated_at) VALUES (:id, CURRENT_TIMESTAMP) ON CONFLICT (id) DO NOTHING", nativeQuery = true)
    void insertIfAbsent(@Param("id") Long id);
}
