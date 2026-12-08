import { useEffect, useState } from 'react';
import { Navigate, Link } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import MediaLightbox from '../../components/media/MediaLightbox';
import MediaThumbnail from '../../components/media/MediaThumbnail';
import Button from '../../components/common/Button';
import styles from './SavedPage.module.css';

function SavedPage() {
  const { user, savedMediaItems, refreshSavedMedia } = useAuth();
  const [selectedMedia, setSelectedMedia] = useState(null);

  useEffect(() => {
    if (user?.role === 'CUSTOMER') {
      refreshSavedMedia();
    }
  }, [user?.role, refreshSavedMedia]);

  if (!user || user.role !== 'CUSTOMER') {
    return <Navigate to="/login" replace />;
  }

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div className="container">
          <h1 className={styles.title}>Saved Media</h1>
          <p className={styles.subtitle}>Media you've bookmarked for easy access.</p>
        </div>
      </div>

      <div className="container">
        {savedMediaItems.length > 0 ? (
          <div className={styles.mediaGrid}>
            {savedMediaItems.map((media) => (
              <MediaThumbnail
                key={media.id}
                item={media}
                showStatus={false}
                onClick={() => setSelectedMedia(media)}
              />
            ))}
          </div>
        ) : (
          <div className={styles.emptyState}>
            <h2>No saved media yet</h2>
            <p>Browse galleries and click the bookmark icon on any image to save it here.</p>
            <Link to="/explore">
              <Button className={styles.exploreBtn}>Explore Galleries</Button>
            </Link>
          </div>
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

export default SavedPage;
