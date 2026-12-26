import { useEffect, useState } from 'react';
import StatusBadge from '../../components/common/StatusBadge';
import MediaLightbox from '../../components/media/MediaLightbox';
import { api } from '../../services/api';
import { formatBytes, mapMediaToViewItem } from '../../utils/mediaUtils';
import styles from './PartnerHistory.module.css';

function PartnerHistory() {
  const [selectedMedia, setSelectedMedia] = useState(null);
  const [myMedia, setMyMedia] = useState([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState('');

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const data = await api.get('/api/partner/media');
        if (!cancelled) {
          setMyMedia(Array.isArray(data) ? data.map(mapMediaToViewItem) : []);
          setError('');
        }
      } catch (err) {
        if (!cancelled) {
          setError(err.message || 'Unable to load upload history.');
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

    const hasActiveUploads = myMedia.some((media) =>
    ['PENDING', 'PROCESSING'].includes(media.status?.toUpperCase())
  );

  useEffect(() => {
    if (!hasActiveUploads) return;

    let cancelled = false;
    let refreshing = false;

    const refreshMedia = async () => {
      if (refreshing) return;
      refreshing = true;

      try {
        const data = await api.get('/api/partner/media');

        if (!cancelled) {
          const updatedMedia = Array.isArray(data) ? data.map(mapMediaToViewItem) : [];
          setMyMedia(updatedMedia);
          setSelectedMedia((prev) =>
            prev ? updatedMedia.find((media) => media.id === prev.id) || prev : prev
          );
          setError('');
        }
      } catch {
        // Keep the current list; the next polling attempt can retry.
      } finally {
        refreshing = false;
      }
    };

    const intervalId = setInterval(refreshMedia, 5000);

    return () => {
      cancelled = true;
      clearInterval(intervalId);
    };
  }, [hasActiveUploads]);

  const handleDeleteMedia = async (mediaId) => {
    await api.delete(`/api/media/${mediaId}`);
    setMyMedia((prev) => prev.filter((item) => item.id !== mediaId));
    setSelectedMedia(null);
  };

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h1 className={styles.title}>Media History</h1>
        <p className={styles.subtitle}>All assets uploaded from your CloudLens Partner account.</p>
      </div>

      {error && (
        <div style={{ marginBottom: '1rem', padding: '0.75rem 1rem', background: 'var(--error-bg)', border: '1px solid var(--error-border)', color: 'var(--error-banner-text)', borderRadius: '4px' }}>
          {error}
        </div>
      )}

      <div className={styles.tableWrapper}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th>File Name</th>
              <th>Upload Status</th>
              <th>Original Size</th>
              <th>Gallery</th>
              <th>Optimization</th>
            </tr>
          </thead>
          <tbody>
            {!isLoading && myMedia.map((media) => (
              <tr key={media.id} className={styles.clickableRow} onClick={() => setSelectedMedia(media)}>
                <td className={styles.fileName}>
                  <div className={styles.fileThumbnail}>
                    {media.url ? <img src={media.url} alt="" /> : null}
                  </div>
                  {media.originalName}
                </td>
                <td><StatusBadge status={media.status} /></td>
                <td>{formatBytes(media.originalSizeBytes)}</td>
                <td>{media.galleryName || <span className={styles.pendingSize}>Unassigned</span>}</td>
                <td>
                  {media.compressedSizeBytes != null ? (
                    <span className={styles.savings}>
                      {formatBytes(media.originalSizeBytes)} → {formatBytes(media.compressedSizeBytes)}
                    </span>
                  ) : (
                    <span className={styles.pendingSize}>Pending (Phase 4)</span>
                  )}
                </td>
              </tr>
            ))}
            {isLoading && (
              <tr>
                <td colSpan="5" className={styles.emptyState}>Loading media history...</td>
              </tr>
            )}
            {!isLoading && myMedia.length === 0 && (
              <tr>
                <td colSpan="5" className={styles.emptyState}>No media found.</td>
              </tr>
            )}
          </tbody>
        </table>
      </div>

      <MediaLightbox
        isOpen={!!selectedMedia}
        onClose={() => setSelectedMedia(null)}
        media={selectedMedia}
        role="PARTNER"
        onDelete={handleDeleteMedia}
      />
    </div>
  );
}

export default PartnerHistory;
