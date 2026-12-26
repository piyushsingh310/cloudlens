import { useEffect, useState } from 'react';
import { X, Download, Bookmark, BookmarkCheck, Trash2, ShieldAlert } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { api } from '../../services/api';
import Button from '../common/Button';
import LoginModal from '../common/LoginModal';
import styles from './MediaLightbox.module.css';

function MediaLightbox({
  isOpen,
  onClose,
  media,
  role,
  isDemo = false,
  shareToken = null,
  onDelete = null,
}) {
  const { user, isMediaSaved, toggleSavedMedia } = useAuth();
  const [showLoginModal, setShowLoginModal] = useState(false);
  const [demoSavedIds, setDemoSavedIds] = useState(() => new Set());
  const [actionError, setActionError] = useState('');
  const [isBusy, setIsBusy] = useState(false);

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
  const saved = isDemo ? demoSavedIds.has(media.id) : isMediaSaved(media.id);
  const previewSrc = media.previewUrl || media.url;

  const handleAction = (actionFn) => {
    if (!isDemo && !user) {
      setShowLoginModal(true);
      return;
    }
    actionFn();
  };

  const handleDownload = async () => {
    if (isDemo) {
      alert('Demo: Download started');
      return;
    }
    setActionError('');
    setIsBusy(true);
    try {
      const query = shareToken ? `?shareToken=${encodeURIComponent(shareToken)}` : '';
      const result = await api.get(`/api/media/${media.id}/download${query}`);
      const link = document.createElement('a');
      link.href = result.downloadUrl;
      link.download = result.originalName || media.originalName || 'download';
      link.rel = 'noopener noreferrer';
      document.body.appendChild(link);
      link.click();
      document.body.removeChild(link);
    } catch (err) {
      setActionError(err.message || 'Unable to download media.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleSave = async () => {
    if (isDemo) {
      setDemoSavedIds((prev) => {
        const next = new Set(prev);
        if (next.has(media.id)) {
          next.delete(media.id);
        } else {
          next.add(media.id);
        }
        return next;
      });
      return;
    }
    if (user?.role !== 'CUSTOMER') {
      return;
    }
    setActionError('');
    setIsBusy(true);
    try {
      await toggleSavedMedia(media, shareToken);
    } catch (err) {
      setActionError(err.message || 'Unable to update saved status.');
    } finally {
      setIsBusy(false);
    }
  };

  const handleDeleteClick = async () => {
    if (isDemo) {
      if (onDelete) {
        onDelete(media.id);
      } else {
        alert('Demo: Media deleted');
        onClose();
      }
      return;
    }
    if (!onDelete) return;
    setActionError('');
    setIsBusy(true);
    try {
      await onDelete(media.id);
      onClose();
    } catch (err) {
      setActionError(err.message || 'Unable to delete media.');
    } finally {
      setIsBusy(false);
    }
  };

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
            {previewSrc ? (
              <img
                src={previewSrc}
                alt={media.originalName}
                className={`${styles.image} ${isFlagged ? styles.flagged : ''}`}
              />
            ) : (
              <div style={{ padding: '3rem', color: 'var(--text-secondary)' }}>
                Preview unavailable (upload not confirmed in S3).
              </div>
            )}
            {isFlagged && (
              <div className={styles.flaggedOverlay}>
                <ShieldAlert size={48} className={styles.warningIcon} />
                <h3 className={styles.warningTitle}>Content Safety Warning</h3>
                <p className={styles.warningDesc}>This media has been flagged by automated safety checks.</p>
              </div>
            )}
          </div>

          {actionError && (
            <div style={{ padding: '0.65rem 1.25rem', backgroundColor: 'var(--error-bg)', color: 'var(--error-banner-text)', fontSize: '0.875rem' }}>
              {actionError}
            </div>
          )}

          <div className={styles.toolbar}>
            <div className={styles.toolbarLeft}>
              <Button variant="secondary" size="sm" onClick={() => handleAction(handleDownload)} disabled={isBusy || !previewSrc}>
                <Download size={16} /> Download
              </Button>
              {role === 'CUSTOMER' && (!user || user.role === 'CUSTOMER' || isDemo) && (
                <Button variant={saved ? 'primary' : 'secondary'} size="sm" onClick={() => handleAction(handleSave)} disabled={isBusy}>
                  {saved ? <BookmarkCheck size={16} /> : <Bookmark size={16} />}
                  {saved ? 'Saved' : 'Save'}
                </Button>
              )}
            </div>

            {role === 'PARTNER' && (
              <div className={styles.toolbarRight}>
                <Button variant="danger" size="sm" onClick={handleDeleteClick} disabled={isBusy}>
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
