import { useState } from 'react';
import { mockMedia, mockPartners } from '../../data/mockData';
import StatusBadge from '../../components/common/StatusBadge';
import SafetyBadge from '../../components/common/SafetyBadge';
import MediaLightbox from '../../components/media/MediaLightbox';
import styles from './PartnerHistory.module.css';

function PartnerHistory() {
  const [selectedMedia, setSelectedMedia] = useState(null);
  const partnerId = mockPartners[0].id;
  const myMedia = mockMedia.filter(m => m.partnerId === partnerId);

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h1 className={styles.title}>Media History</h1>
        <p className={styles.subtitle}>All assets uploaded to CloudLens.</p>
      </div>

      <div className={styles.tableWrapper}>
        <table className={styles.table}>
          <thead>
            <tr>
              <th>File Name</th>
              <th>Upload Status</th>
              <th>Content Safety</th>
              <th>Optimization</th>
            </tr>
          </thead>
          <tbody>
            {myMedia.map(media => (
              <tr key={media.id} className={styles.clickableRow} onClick={() => setSelectedMedia(media)}>
                <td className={styles.fileName}>
                  <div className={styles.fileThumbnail}>
                    <img 
                      src={media.url} 
                      alt="" 
                      className={media.safetyState === 'FLAGGED' ? styles.blurredImg : ''} 
                    />
                  </div>
                  {media.originalName}
                </td>
                <td><StatusBadge status={media.status} /></td>
                <td><SafetyBadge state={media.safetyState} /></td>
                <td>
                  {media.optimizedSize ? (
                    <span className={styles.savings}>
                      {media.originalSize} → {media.optimizedSize}
                    </span>
                  ) : (
                    <span className={styles.pendingSize}>--</span>
                  )}
                </td>
              </tr>
            ))}
            {myMedia.length === 0 && (
              <tr>
                <td colSpan="4" className={styles.emptyState}>No media found.</td>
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
      />
    </div>
  );
}

export default PartnerHistory;
