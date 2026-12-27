import { useEffect, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import HorizontalGallery from '../../components/media/HorizontalGallery';
import MediaLightbox from '../../components/media/MediaLightbox';
import Button from '../../components/common/Button';
import { api } from '../../services/api';
import { mapMediaToViewItem } from '../../utils/mediaUtils';
import styles from './ExplorePage.module.css';

function extractShareToken(input) {
  const trimmed = input.trim();
  if (!trimmed) return '';
  const sharedMarker = '/gallery/shared/';
  const idx = trimmed.indexOf(sharedMarker);
  if (idx !== -1) {
    return trimmed.slice(idx + sharedMarker.length).split(/[?#]/)[0].trim();
  }
  return trimmed;
}

function ExplorePage() {
  const [selectedMedia, setSelectedMedia] = useState(null);
  const [publicGalleries, setPublicGalleries] = useState([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState('');
  const [shareInput, setShareInput] = useState('');
  const navigate = useNavigate();

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const data = await api.get('/api/galleries/public', { skipAuth: true });
        if (!cancelled) {
          const normalized = Array.isArray(data)
            ? data.map((g) => ({
                ...g,
                media: Array.isArray(g.media) ? g.media.map(mapMediaToViewItem) : [],
              }))
            : [];
          setPublicGalleries(normalized);
        }
      } catch (err) {
        if (!cancelled) {
          setError(err.message || 'Unable to load public galleries.');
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
  }, []);

  const handleOpenPrivateLink = (e) => {
    e.preventDefault();
    const token = extractShareToken(shareInput);
    if (token) {
      navigate(`/gallery/shared/${encodeURIComponent(token)}`);
    }
  };

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div className="container">
          <h1 className={styles.title}>Explore CloudLens</h1>
          <p className={styles.subtitle}>Discover public galleries from CloudLens partners, or open a private share link.</p>

          <form onSubmit={handleOpenPrivateLink} style={{ display: 'flex', gap: '0.65rem', marginTop: '1.25rem', maxWidth: '520px', flexWrap: 'wrap' }}>
            <input
              type="text"
              value={shareInput}
              onChange={(e) => setShareInput(e.target.value)}
              placeholder="Paste a private gallery share link or token..."
              style={{
                flex: 1,
                minWidth: '220px',
                padding: '0.6rem 0.85rem',
                borderRadius: '4px',
                border: '1px solid var(--border-color)',
                background: 'var(--surface-color)',
                color: 'var(--text-primary)',
              }}
            />
            <Button type="submit" variant="secondary" size="sm">Open Private Gallery</Button>
          </form>
        </div>
      </div>

      <div className="container">
        {error && (
          <div style={{ marginBottom: '1.5rem', padding: '0.75rem 1rem', background: 'var(--error-bg)', border: '1px solid var(--error-border)', color: 'var(--error-banner-text)', borderRadius: '4px' }}>
            {error}
          </div>
        )}

        {isLoading ? (
          <p style={{ color: 'var(--text-secondary)' }}>Loading public galleries...</p>
        ) : publicGalleries.length === 0 ? (
          <p style={{ color: 'var(--text-secondary)' }}>No public galleries available yet.</p>
        ) : (
          <div className={styles.galleries}>
            {publicGalleries.map((gallery) => (
              <div key={gallery.id} className={styles.gallerySection}>
                <div className={styles.galleryHeader}>
                  <div>
                    <h2 className={styles.partnerName}>{gallery.name}</h2>
                    <span className={styles.partnerType}>By {gallery.partnerName}</span>
                  </div>
                  <Link to={`/gallery/${gallery.id}`}>
                    <Button variant="secondary" size="sm">View Gallery</Button>
                  </Link>
                </div>

                {gallery.media.length > 0 ? (
                  <HorizontalGallery
                    items={gallery.media}
                    showStatus={false}
                    onImageClick={(item) => setSelectedMedia(item)}
                  />
                ) : (
                  <p style={{ color: 'var(--text-secondary)', fontSize: '0.9rem' }}>
                    No uploaded media in this gallery yet.
                  </p>
                )}
              </div>
            ))}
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

export default ExplorePage;
