package com.cloudlens.backend.service;

import com.cloudlens.backend.dto.CustomerGalleryResponse;
import com.cloudlens.backend.dto.CustomerMediaResponse;
import com.cloudlens.backend.dto.GalleryRequest;
import com.cloudlens.backend.dto.PartnerGalleryResponse;
import com.cloudlens.backend.dto.PartnerMediaResponse;
import com.cloudlens.backend.entity.Gallery;
import com.cloudlens.backend.entity.MediaUpload;
import com.cloudlens.backend.entity.User;
import com.cloudlens.backend.enums.GalleryVisibility;
import com.cloudlens.backend.enums.UploadStatus;
import com.cloudlens.backend.repository.GalleryRepository;
import com.cloudlens.backend.repository.MediaUploadRepository;
import com.cloudlens.backend.repository.UserRepository;
import com.cloudlens.backend.security.AuthenticatedUserHelper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class GalleryService {

    private final GalleryRepository galleryRepository;
    private final MediaUploadRepository mediaUploadRepository;
    private final UserRepository userRepository;
    private final MediaService mediaService;

    public GalleryService(GalleryRepository galleryRepository,
                          MediaUploadRepository mediaUploadRepository,
                          UserRepository userRepository,
                          MediaService mediaService) {
        this.galleryRepository = galleryRepository;
        this.mediaUploadRepository = mediaUploadRepository;
        this.userRepository = userRepository;
        this.mediaService = mediaService;
    }

    @Transactional
    public PartnerGalleryResponse createGallery(GalleryRequest request) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        User partner = userRepository.findById(partnerId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));

        Gallery gallery = new Gallery();
        gallery.setPartner(partner);
        gallery.setName(request.getName().trim());
        gallery.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);
        gallery.setVisibility(request.getVisibility());

        String rawShareToken = null;
        if (request.getVisibility() == GalleryVisibility.PRIVATE) {
            rawShareToken = ShareTokenUtil.generateRawToken();
            gallery.setShareTokenHash(ShareTokenUtil.sha256Hex(rawShareToken));
        }

        Gallery saved = galleryRepository.save(gallery);
        return toPartnerGalleryResponse(saved, rawShareToken, false);
    }

    @Transactional(readOnly = true)
    public List<PartnerGalleryResponse> getPartnerGalleries() {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        return galleryRepository.findByPartnerIdOrderByCreatedAtDesc(partnerId).stream()
                .map(gallery -> toPartnerGalleryResponse(gallery, null, false))
                .toList();
    }

    @Transactional(readOnly = true)
    public PartnerGalleryResponse getPartnerGalleryDetail(Long galleryId) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        Gallery gallery = requireOwnedGallery(galleryId, partnerId);
        return toPartnerGalleryResponse(gallery, null, true);
    }

    @Transactional
    public PartnerGalleryResponse updateGallery(Long galleryId, GalleryRequest request) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        Gallery gallery = requireOwnedGallery(galleryId, partnerId);

        gallery.setName(request.getName().trim());
        gallery.setDescription(request.getDescription() != null ? request.getDescription().trim() : null);

        GalleryVisibility previousVisibility = gallery.getVisibility();
        GalleryVisibility newVisibility = request.getVisibility();
        gallery.setVisibility(newVisibility);

        String newlyIssuedToken = null;
        if (newVisibility == GalleryVisibility.PUBLIC) {
            gallery.setShareTokenHash(null);
        } else if (previousVisibility == GalleryVisibility.PUBLIC || gallery.getShareTokenHash() == null) {
            newlyIssuedToken = ShareTokenUtil.generateRawToken();
            gallery.setShareTokenHash(ShareTokenUtil.sha256Hex(newlyIssuedToken));
        }

        Gallery saved = galleryRepository.save(gallery);
        return toPartnerGalleryResponse(saved, newlyIssuedToken, false);
    }

    @Transactional
    public PartnerGalleryResponse regenerateShareToken(Long galleryId) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        Gallery gallery = requireOwnedGallery(galleryId, partnerId);

        if (gallery.getVisibility() != GalleryVisibility.PRIVATE) {
            throw new IllegalArgumentException("Share links are only applicable to PRIVATE galleries.");
        }

        String rawToken = ShareTokenUtil.generateRawToken();
        gallery.setShareTokenHash(ShareTokenUtil.sha256Hex(rawToken));
        Gallery saved = galleryRepository.save(gallery);
        return toPartnerGalleryResponse(saved, rawToken, false);
    }

    @Transactional
    public void revokeShareToken(Long galleryId) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        Gallery gallery = requireOwnedGallery(galleryId, partnerId);
        gallery.setShareTokenHash(null);
        galleryRepository.save(gallery);
    }

    @Transactional
    public void deleteGallery(Long galleryId) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        Gallery gallery = requireOwnedGallery(galleryId, partnerId);
        mediaUploadRepository.clearGalleryReference(gallery.getId());
        galleryRepository.delete(gallery);
    }

    @Transactional
    public PartnerMediaResponse assignMediaToGallery(Long galleryId, Long mediaId) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        Gallery gallery = requireOwnedGallery(galleryId, partnerId);

        MediaUpload media = mediaUploadRepository.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (!media.getUser().getId().equals(partnerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to assign this media.");
        }

        if (media.getDeletedAt() != null || media.getReceivedAt() == null || media.getStatus() == UploadStatus.FAILED) {
            throw new IllegalArgumentException("Only confirmed uploaded media can be assigned to a gallery.");
        }

        media.setGallery(gallery);
        MediaUpload saved = mediaUploadRepository.save(media);
        return mediaService.toPartnerMediaResponse(saved);
    }

    @Transactional
    public PartnerMediaResponse removeMediaFromGallery(Long galleryId, Long mediaId) {
        Long partnerId = AuthenticatedUserHelper.requireAuthenticatedUserId();
        requireOwnedGallery(galleryId, partnerId);

        MediaUpload media = mediaUploadRepository.findById(mediaId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Media not found"));

        if (!media.getUser().getId().equals(partnerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to modify this media.");
        }

        if (media.getGallery() != null && media.getGallery().getId().equals(galleryId)) {
            media.setGallery(null);
            media = mediaUploadRepository.save(media);
        }

        return mediaService.toPartnerMediaResponse(media);
    }

    @Transactional(readOnly = true)
    public List<CustomerGalleryResponse> getPublicGalleries() {
        return galleryRepository.findByVisibilityOrderByCreatedAtDesc(GalleryVisibility.PUBLIC).stream()
                .map(this::toCustomerGalleryResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public CustomerGalleryResponse getPublicGalleryById(Long galleryId) {
        Gallery gallery = galleryRepository.findPublicById(galleryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Public gallery not found"));
        return toCustomerGalleryResponse(gallery);
    }

    @Transactional(readOnly = true)
    public CustomerGalleryResponse getPrivateGalleryByShareToken(String rawToken) {
        String tokenHash = ShareTokenUtil.sha256Hex(rawToken);
        if (tokenHash == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Invalid or expired gallery share link.");
        }

        Gallery gallery = galleryRepository.findByShareTokenHash(tokenHash)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Invalid or expired gallery share link."));

        if (gallery.getVisibility() != GalleryVisibility.PRIVATE) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Invalid or expired gallery share link.");
        }

        return toCustomerGalleryResponse(gallery);
    }

    private Gallery requireOwnedGallery(Long galleryId, Long partnerId) {
        Gallery gallery = galleryRepository.findById(galleryId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Gallery not found"));

        if (!gallery.getPartner().getId().equals(partnerId)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "You do not have permission to access this gallery.");
        }
        return gallery;
    }

    private PartnerGalleryResponse toPartnerGalleryResponse(Gallery gallery, String rawShareToken, boolean includeMedia) {
        PartnerGalleryResponse dto = new PartnerGalleryResponse();
        dto.setId(gallery.getId());
        dto.setName(gallery.getName());
        dto.setDescription(gallery.getDescription());
        dto.setVisibility(gallery.getVisibility());
        dto.setHasActiveShareLink(gallery.getVisibility() == GalleryVisibility.PRIVATE && gallery.getShareTokenHash() != null);
        dto.setShareToken(rawShareToken);
        dto.setCreatedAt(gallery.getCreatedAt());
        dto.setUpdatedAt(gallery.getUpdatedAt());

        if (includeMedia) {
            List<PartnerMediaResponse> items = mediaUploadRepository.findVisibleByGalleryId(gallery.getId()).stream()
                    .map(mediaService::toPartnerMediaResponse)
                    .toList();
            dto.setMedia(items);
            dto.setItemCount(items.size());
        } else {
            dto.setItemCount(mediaUploadRepository.countVisibleByGalleryId(gallery.getId()));
        }
        return dto;
    }

    private CustomerGalleryResponse toCustomerGalleryResponse(Gallery gallery) {
        List<CustomerMediaResponse> mediaList = mediaUploadRepository.findVisibleByGalleryId(gallery.getId()).stream()
                .map(mediaService::toCustomerMediaResponse)
                .toList();

        CustomerGalleryResponse dto = new CustomerGalleryResponse();
        dto.setId(gallery.getId());
        dto.setName(gallery.getName());
        dto.setDescription(gallery.getDescription());
        dto.setPartnerName(gallery.getPartner().getName());
        dto.setVisibility(gallery.getVisibility());
        dto.setItemCount(mediaList.size());
        dto.setMedia(mediaList);
        return dto;
    }
}
