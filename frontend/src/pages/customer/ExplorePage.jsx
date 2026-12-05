import { useState } from 'react';
import { Link } from 'react-router-dom';
import HorizontalGallery from '../../components/media/HorizontalGallery';
import MediaLightbox from '../../components/media/MediaLightbox';
import Button from '../../components/common/Button';
import { mockPartners, mockMedia, mockGalleries } from '../../data/mockData';
import styles from './ExplorePage.module.css';

function ExplorePage() {
  const [selectedMedia, setSelectedMedia] = useState(null);

  // Group public galleries by partner
  const publicGalleries = mockGalleries.filter(g => g.isPublic);

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div className="container">
          <h1 className={styles.title}>Explore CloudLens</h1>
          <p className={styles.subtitle}>Discover how leading platforms deliver optimized, safe media to millions of users.</p>
        </div>
      </div>

      <div className="container">
        <div className={styles.galleries}>
          {publicGalleries.map(gallery => {
            const partner = mockPartners.find(p => p.id === gallery.partnerId);
            const galleryMedia = mockMedia.filter(m => m.galleryId === gallery.id);
            
            if (galleryMedia.length === 0) return null;

            return (
              <div key={gallery.id} className={styles.gallerySection}>
                <div className={styles.galleryHeader}>
                  <div>
                    <h2 className={styles.partnerName}>{partner?.name}</h2>
                    <span className={styles.partnerType}>{partner?.type}</span>
                  </div>
                  <Link to={`/gallery/${gallery.id}`}>
                    <Button variant="secondary" size="sm">View Gallery</Button>
                  </Link>
                </div>
                
                {/* Horizontal gallery, hiding internal statuses */}
                <HorizontalGallery 
                  items={galleryMedia} 
                  showStatus={false} 
                  onImageClick={(item) => setSelectedMedia(item)} 
                />
              </div>
            );
          })}
        </div>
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

export default ExplorePage;
