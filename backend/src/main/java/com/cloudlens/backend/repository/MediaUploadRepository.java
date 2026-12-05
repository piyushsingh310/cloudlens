package com.cloudlens.backend.repository;

import com.cloudlens.backend.entity.MediaUpload;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MediaUploadRepository
        extends JpaRepository<MediaUpload, Long> {
}