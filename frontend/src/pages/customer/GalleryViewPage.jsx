import { useEffect, useState } from 'react';
import { useParams, Link } from 'react-router-dom';
import { ChevronLeft } from 'lucide-react';
import MediaLightbox from '../../components/media/MediaLightbox';
import MediaThumbnail from '../../components/media/MediaThumbnail';
import Button from '../../components/common/Button';
import { api } from '../../services/api';
import { mapMediaToViewItem } from '../../utils/mediaUtils';
import styles from './GalleryViewPage.module.css';

function GalleryViewPage() {
  const { id, token } = useParams();
  const [selectedMedia, setSelectedMedia] = useState(null);
  const [gallery, setGallery] = useState(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState('');
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const endpoint = token
          ? `/api/galleries/shared/${encodeURIComponent(token)}`
          : `/api/galleries/public/${encodeURIComponent(id)}`;
        const data = await api.get(endpoint, { skipAuth: true });
        if (!cancelled) {
          setGallery({
            ...data,
            media: Array.isArray(data.media) ? data.media.map(mapMediaToViewItem) : [],
          });
          setError('');
        }
      } catch (err) {
        if (!cancelled) {
          setError(err.message || 'Gallery not found or share link is invalid.');
          setGallery(null);
        }
      } finally {
        if (!cancelled) {
          setIsLoading(false);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [id, token]);

  const handleCopyShareLink = async () => {
    try {
      await navigator.clipboard.writeText(window.location.href);
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch {
      // Fallback if clipboard unavailable
    }
  };

  if (isLoading) {
    return (
      <div className="container section">
        <p style={{ color: 'var(--text-secondary)' }}>Loading gallery...</p>
      </div>
    );
  }

  if (error || !gallery) {
    return (
      <div className="container section">
        <div className={styles.emptyState}>
          <h2>{token ? 'Invalid or Expired Share Link' : 'Gallery Not Found'}</h2>
          <p>{error || 'The requested gallery is unavailable.'}</p>
          <Link to="/explore">
            <Button variant="secondary">Return to Explore</Button>
          </Link>
        </div>
      </div>
    );
  }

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
              <p className={styles.subtitle}>
                By {gallery.partnerName}
                {gallery.visibility === 'PRIVATE' ? ' • Shared Private Gallery' : ''}
              </p>
              {gallery.description && (
                <p style={{ color: 'var(--text-secondary)', marginTop: '0.35rem', fontSize: '0.95rem' }}>
                  {gallery.description}
                </p>
              )}
            </div>
            <Button variant="secondary" onClick={handleCopyShareLink}>
              {copied ? 'Link Copied!' : 'Share Gallery'}
            </Button>
          </div>
        </div>
      </div>

      <div className="container">
        <div className={styles.mediaGrid}>
          {gallery.media.map((media) => (
            <MediaThumbnail
              key={media.id}
              item={media}
              showStatus={false}
              onClick={() => setSelectedMedia(media)}
            />
          ))}
        </div>
        {gallery.media.length === 0 && (
          <div className={styles.emptyState}>No media available in this gallery.</div>
        )}
      </div>

      <MediaLightbox
        isOpen={!!selectedMedia}
        onClose={() => setSelectedMedia(null)}
        media={selectedMedia}
        role="CUSTOMER"
        shareToken={token || null}
      />
    </div>
  );
}

export default GalleryViewPage;
