import { ShieldAlert } from 'lucide-react';
import StatusBadge from '../common/StatusBadge';
import styles from './MediaThumbnail.module.css';

function MediaThumbnail({ item, onClick, showStatus = true }) {
  const isFlagged = item.safetyState === 'FLAGGED';

  return (
    <div className={styles.container} onClick={onClick}>
      <div className={`${styles.imageWrapper} ${isFlagged ? styles.flagged : ''}`}>
        <img 
          src={item.url} 
          alt={item.originalName} 
          className={styles.image}
        />
        
        {isFlagged && (
          <div className={styles.flaggedOverlay}>
            <ShieldAlert size={32} className={styles.warningIcon} />
            <span className={styles.warningText}>Content Safety Warning</span>
          </div>
        )}
      </div>

      <div className={styles.metadata}>
        <div className={styles.titleRow}>
          <span className={styles.title} title={item.originalName}>
            {item.originalName}
          </span>
          {showStatus && <StatusBadge status={item.status} />}
        </div>
      </div>
    </div>
  );
}

export default MediaThumbnail;
