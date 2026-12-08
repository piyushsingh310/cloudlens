package com.cloudlens.backend.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

@Entity
@Table(name = "storage_quota")
public class StorageQuota {

    public static final long GLOBAL_ROW_ID = 1L;

    @Id
    private Long id;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public StorageQuota() {
    }

    public StorageQuota(Long id) {
        this.id = id;
    }

    @PrePersist
    @PreUpdate
    public void touch() {
        this.updatedAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
