package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.CustomerMediaResponse;
import com.cloudlens.backend.entity.Gallery;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.SavedMedia;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.GalleryVisibility;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.SavedMediaRepository;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.AuthenticatedUserHelper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class SavedMediaService {

    private final SavedMediaRepository savedMediaRepository;
    private final MediaUploadRepository mediaUploadRepository;
    private final UserRepository userRepository;
    private final MediaService mediaService;

    public SavedMediaService(SavedMediaRepository savedMediaRepository,
                             MediaUploadRepository mediaUploadRepository,
                             UserRepository userRepository,
                             MediaService mediaService) {
        this.savedMediaRepository = savedMediaRepository;
        this.mediaUploadRepository = mediaUploadRepository;
        this.userRepository = userRepository;
        this.mediaService = mediaService;
    }

    @Transactional(readOnly = true)
    public List<CustomerMediaResponse> getSavedMedia() {
        Long customerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        return savedMediaRepository.findByUserIdWithMediaOrderByCreatedAtDesc(customerId).stream()
                .filter(this::isSavedEntryStillAuthorized)
                .map(SavedMedia::getMedia)
                .map(mediaService::toCustomerMediaResponse)
                .toList();
    }

    @Transactional
    public void saveMedia(Long mediaId, String shareToken) {
        Long customerId = AuthenticatedUserHelper.requireAuthenticatedUserId();

        MediaUpload media = mediaUploadRepository.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (media.getDeletedAt() != null || media.getReceivedAt() == null || media.getStatus() == UploadStatus.FAILED) {
            throw new IllegalArgumentException("This media cannot be saved.");
        }

        if (!isMediaAccessibleToCustomer(media, shareToken)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to save this media.");
        }

        String grantedShareHash = (media.getGallery().getVisibility() == GalleryVisibility.PRIVATE)
                ? media.getGallery().getShareTokenHash()
                : null;

        SavedMedia existing = savedMediaRepository.findByUserIdAndMediaId(customerId, mediaId).orElse(null);
        if (existing != null) {
            if (grantedShareHash != null && !grantedShareHash.equals(existing.getShareTokenHash())) {
                existing.setShareTokenHash(grantedShareHash);
                savedMediaRepository.save(existing);
            }
            return;
        }

        User customer = userRepository.findById(customerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        savedMediaRepository.save(new SavedMedia(customer, media, grantedShareHash));
    }

    @Transactional
    public void unsaveMedia(Long mediaId) {
        Long customerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        savedMediaRepository.deleteByUserIdAndMediaId(customerId, mediaId);
    }

    private boolean isMediaAccessibleToCustomer(MediaUpload media, String shareToken) {
        Gallery gallery = media.getGallery();
        if (gallery == null) {
            return false;
        }
        if (gallery.getVisibility() == GalleryVisibility.PUBLIC) {
            return true;
        }
        if (gallery.getVisibility() == GalleryVisibility.PRIVATE && gallery.getShareTokenHash() != null) {
            String candidateHash = ShareTokenUtil.sha256Hex(shareToken);
            return candidateHash != null && gallery.getShareTokenHash().equals(candidateHash);
        }
        return false;
    }

    private boolean isSavedEntryStillAuthorized(SavedMedia saved) {
        MediaUpload media = saved.getMedia();
        if (media == null || media.getDeletedAt() != null
                || media.getReceivedAt() == null || media.getStatus() == UploadStatus.FAILED) {
            return false;
        }
        Gallery gallery = media.getGallery();
        if (gallery == null) {
            return false;
        }
        if (gallery.getVisibility() == GalleryVisibility.PUBLIC) {
            return true;
        }
        return gallery.getVisibility() == GalleryVisibility.PRIVATE
                && gallery.getShareTokenHash() != null
                && gallery.getShareTokenHash().equals(saved.getShareTokenHash());
    }
}
