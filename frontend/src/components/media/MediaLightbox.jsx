import { useEffect, useState } from 'react';
import { X, Download, Bookmark, BookmarkCheck, Trash2, ShieldAlert } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import Button from '../common/Button';
import LoginModal from '../common/LoginModal';
import styles from './MediaLightbox.module.css';

function MediaLightbox({ isOpen, onClose, media, role }) {
  const { user, isMediaSaved, toggleSavedMedia } = useAuth();
  const [showLoginModal, setShowLoginModal] = useState(false);

  useEffect(() => {
    if (isOpen) {
      document.body.style.overflow = 'hidden';
    } else {
      document.body.style.overflow = 'unset';
    }
    return () => {
      document.body.style.overflow = 'unset';
    };
  }, [isOpen]);

  if (!isOpen || !media) return null;

  const isFlagged = media.safetyState === 'FLAGGED';
  const saved = isMediaSaved(media.id);

  const handleAction = (actionFn) => {
    if (!user && role === 'CUSTOMER') {
      setShowLoginModal(true);
    } else {
      actionFn();
    }
  };

  const handleDownload = () => alert('Demo: Download started');
  const handleSave = () => toggleSavedMedia(media.id);

  return (
    <>
      <div className={styles.overlay} onClick={onClose}>
        <div className={styles.viewer} onClick={(e) => e.stopPropagation()}>
          
          <div className={styles.header}>
            <div className={styles.fileInfo}>
              <span className={styles.filename}>{media.originalName}</span>
              {role === 'PARTNER' && (
                <span className={styles.filesize}>{media.optimizedSize || media.originalSize}</span>
              )}
            </div>
            <button className={styles.closeBtn} onClick={onClose} aria-label="Close">
              <X size={24} />
            </button>
          </div>

          <div className={styles.imageContainer}>
            <img 
              src={media.url} 
              alt={media.originalName}
              className={`${styles.image} ${isFlagged ? styles.flagged : ''}`}
            />
            {isFlagged && (
              <div className={styles.flaggedOverlay}>
                <ShieldAlert size={48} className={styles.warningIcon} />
                <h3 className={styles.warningTitle}>Content Safety Warning</h3>
                <p className={styles.warningDesc}>This media has been flagged by automated safety checks.</p>
              </div>
            )}
          </div>

          <div className={styles.toolbar}>
            <div className={styles.toolbarLeft}>
              <Button variant="secondary" size="sm" onClick={() => handleAction(handleDownload)}>
                <Download size={16} /> Download
              </Button>
              {role === 'CUSTOMER' && (
                <Button variant={saved ? "primary" : "secondary"} size="sm" onClick={() => handleAction(handleSave)}>
                  {saved ? <BookmarkCheck size={16} /> : <Bookmark size={16} />} 
                  {saved ? 'Saved' : 'Save'}
                </Button>
              )}
              {role === 'PARTNER' && (
                <Button variant="secondary" size="sm" onClick={() => handleAction(handleSave)}>
                  <Bookmark size={16} /> Save
                </Button>
              )}
            </div>
            
            {role === 'PARTNER' && (
              <div className={styles.toolbarRight}>
                <Button variant="danger" size="sm" onClick={() => {
                  alert('Demo: Media deleted');
                  onClose();
                }}>
                  <Trash2 size={16} /> Delete
                </Button>
              </div>
            )}
          </div>
        </div>
      </div>

      <LoginModal 
        isOpen={showLoginModal} 
        onClose={() => setShowLoginModal(false)} 
      />
    </>
  );
}

export default MediaLightbox;
