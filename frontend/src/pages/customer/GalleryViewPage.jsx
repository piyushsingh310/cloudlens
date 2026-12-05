import { useState } from 'react';
import { useParams, Link, Navigate } from 'react-router-dom';
import { ChevronLeft } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import MediaLightbox from '../../components/media/MediaLightbox';
import MediaThumbnail from '../../components/media/MediaThumbnail';
import Button from '../../components/common/Button';
import LoginModal from '../../components/common/LoginModal';
import { mockGalleries, mockMedia, mockPartners } from '../../data/mockData';
import styles from './GalleryViewPage.module.css';

function GalleryViewPage() {
  const { id } = useParams();
  const [selectedMedia, setSelectedMedia] = useState(null);
  const { user } = useAuth();
  const [showLoginModal, setShowLoginModal] = useState(false);

  const gallery = mockGalleries.find(g => g.id === id);
  
  if (!gallery) {
    return (
      <div className="container section">
        <h2>Gallery not found</h2>
        <Link to="/explore">Return to Explore</Link>
      </div>
    );
  }

  // Private gallery auth check
  if (!gallery.isPublic && (!user || user.role !== 'CUSTOMER')) {
    return (
      <div className="container section">
        <div className={styles.emptyState}>
          <h2>Private Gallery</h2>
          <p>You must be signed in to view this gallery.</p>
          <Button onClick={() => setShowLoginModal(true)}>Sign In</Button>
        </div>
        <LoginModal 
          isOpen={showLoginModal} 
          onClose={() => setShowLoginModal(false)} 
          title="Sign in to view gallery" 
          message="This is a private gallery. Sign in or create an account to view its contents." 
        />
      </div>
    );
  }

  const partner = mockPartners.find(p => p.id === gallery.partnerId);
  const galleryMedia = mockMedia.filter(m => m.galleryId === gallery.id);

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div className="container">
          <Link to="/explore" className={styles.backLink}>
            <ChevronLeft size={16} /> Back to Explore
          </Link>
          <div className={styles.headerContent}>
            <div>
              <h1 className={styles.title}>{gallery.name}</h1>
              <p className={styles.subtitle}>By {partner?.name}</p>
            </div>
            <Button variant="secondary" onClick={() => alert('Demo: Share link copied!')}>
              Share Gallery
            </Button>
          </div>
        </div>
      </div>

      <div className="container">
        <div className={styles.mediaGrid}>
          {galleryMedia.map(media => (
            <MediaThumbnail 
              key={media.id} 
              item={media} 
              showStatus={false}
              onClick={() => setSelectedMedia(media)} 
            />
          ))}
        </div>
        {galleryMedia.length === 0 && (
          <div className={styles.emptyState}>No media available in this gallery.</div>
        )}
      </div>

      <MediaLightbox 
        isOpen={!!selectedMedia} 
        onClose={() => setSelectedMedia(null)} 
        media={selectedMedia} 
        role="CUSTOMER" 
      />
    </div>
  );
}

export default GalleryViewPage;
