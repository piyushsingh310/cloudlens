package com.cloudlens.backend.entity;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(
        name = "saved_media",
        uniqueConstraints = @UniqueConstraint(columnNames = {"user_id", "media_id"})
)
public class SavedMedia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "media_id", nullable = false)
    private MediaUpload media;

    @Column(name = "share_token_hash", length = 64)
    private String shareTokenHash;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public SavedMedia() {
    }

    public SavedMedia(User user, MediaUpload media, String shareTokenHash) {
        this.user = user;
        this.media = media;
        this.shareTokenHash = shareTokenHash;
    }

    @PrePersist
    public void prePersist() {
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public User getUser() {
        return user;
    }

    public void setUser(User user) {
        this.user = user;
    }

    public MediaUpload getMedia() {
        return media;
    }

    public void setMedia(MediaUpload media) {
        this.media = media;
    }

    public String getShareTokenHash() {
        return shareTokenHash;
    }

    public void setShareTokenHash(String shareTokenHash) {
        this.shareTokenHash = shareTokenHash;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
