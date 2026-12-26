import { useCallback, useEffect, useState } from 'react';
import { Share2, Lock, Globe, Trash2, RefreshCw, Plus, Image as ImageIcon } from 'lucide-react';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import Modal from '../../components/common/Modal';
import { api } from '../../services/api';
import { formatBytes } from '../../utils/mediaUtils';
import styles from './PartnerGalleries.module.css';

function PartnerGalleries() {
  const [galleries, setGalleries] = useState([]);
  const [allPartnerMedia, setAllPartnerMedia] = useState([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState('');
  const [shareTokensByGallery, setShareTokensByGallery] = useState({});
  const [copiedGalleryId, setCopiedGalleryId] = useState(null);

  // Create Modal State
  const [isCreateOpen, setIsCreateOpen] = useState(false);
  const [newName, setNewName] = useState('');
  const [newDescription, setNewDescription] = useState('');
  const [newVisibility, setNewVisibility] = useState('PUBLIC');
  const [formBusy, setFormBusy] = useState(false);

  // Manage Modal State
  const [managingGallery, setManagingGallery] = useState(null);
  const [editName, setEditName] = useState('');
  const [editDescription, setEditDescription] = useState('');
  const [editVisibility, setEditVisibility] = useState('PUBLIC');

  const loadData = useCallback(async () => {
    try {
      const [galleryList, mediaList] = await Promise.all([
        api.get('/api/partner/galleries'),
        api.get('/api/partner/media'),
      ]);
      setGalleries(Array.isArray(galleryList) ? galleryList : []);
      setAllPartnerMedia(Array.isArray(mediaList) ? mediaList : []);
      setError('');
    } catch (err) {
      setError(err.message || 'Unable to load galleries.');
    } finally {
      setIsLoading(false);
    }
  }, []);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const [galleryList, mediaList] = await Promise.all([
          api.get('/api/partner/galleries'),
          api.get('/api/partner/media'),
        ]);
        if (!cancelled) {
          setGalleries(Array.isArray(galleryList) ? galleryList : []);
          setAllPartnerMedia(Array.isArray(mediaList) ? mediaList : []);
          setError('');
        }
      } catch (err) {
        if (!cancelled) {
          setError(err.message || 'Unable to load galleries.');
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

  const buildShareUrl = (gallery, explicitToken = null) => {
    if (gallery.visibility === 'PUBLIC') {
      return `${window.location.origin}/gallery/${gallery.id}`;
    }
    const token = explicitToken || shareTokensByGallery[gallery.id];
    return token ? `${window.location.origin}/gallery/shared/${token}` : null;
  };

  const copyText = async (text, galleryId) => {
    try {
      await navigator.clipboard.writeText(text);
      setCopiedGalleryId(galleryId);
      setTimeout(() => setCopiedGalleryId(null), 2000);
    } catch {
      setError(`Share URL: ${text}`);
    }
  };

  const handleCreateGallery = async (e) => {
    e.preventDefault();
    setFormBusy(true);
    setError('');
    try {
      const created = await api.post('/api/partner/galleries', {
        name: newName,
        description: newDescription,
        visibility: newVisibility,
      });
      if (created.shareToken) {
        setShareTokensByGallery((prev) => ({ ...prev, [created.id]: created.shareToken }));
      }
      setGalleries((prev) => [created, ...prev]);
      setNewName('');
      setNewDescription('');
      setNewVisibility('PUBLIC');
      setIsCreateOpen(false);
    } catch (err) {
      setError(err.message || 'Failed to create gallery.');
    } finally {
      setFormBusy(false);
    }
  };

  const openManageModal = async (gallery) => {
    setError('');
    setFormBusy(true);
    try {
      const detail = await api.get(`/api/partner/galleries/${gallery.id}`);
      setManagingGallery(detail);
      setEditName(detail.name);
      setEditDescription(detail.description || '');
      setEditVisibility(detail.visibility);
    } catch (err) {
      setError(err.message || 'Failed to load gallery details.');
    } finally {
      setFormBusy(false);
    }
  };

  const handleUpdateGallery = async (e) => {
    e.preventDefault();
    if (!managingGallery) return;
    setFormBusy(true);
    setError('');
    try {
      const updated = await api.put(`/api/partner/galleries/${managingGallery.id}`, {
        name: editName,
        description: editDescription,
        visibility: editVisibility,
      });
      if (updated.shareToken) {
        setShareTokensByGallery((prev) => ({ ...prev, [updated.id]: updated.shareToken }));
      } else if (updated.visibility === 'PUBLIC') {
        setShareTokensByGallery((prev) => {
          const next = { ...prev };
          delete next[updated.id];
          return next;
        });
      }
      setManagingGallery((prev) => ({ ...prev, ...updated }));
      await loadData();
    } catch (err) {
      setError(err.message || 'Failed to update gallery.');
    } finally {
      setFormBusy(false);
    }
  };

  const handleDeleteGallery = async (galleryId) => {
    setFormBusy(true);
    setError('');
    try {
      await api.delete(`/api/partner/galleries/${galleryId}`);
      setGalleries((prev) => prev.filter((g) => g.id !== galleryId));
      if (managingGallery?.id === galleryId) {
        setManagingGallery(null);
      }
      await loadData();
    } catch (err) {
      setError(err.message || 'Failed to delete gallery.');
    } finally {
      setFormBusy(false);
    }
  };

  const handleAssignMedia = async (mediaId) => {
    if (!managingGallery) return;
    setFormBusy(true);
    setError('');
    try {
      await api.post(`/api/partner/galleries/${managingGallery.id}/media/${mediaId}`);
      const detail = await api.get(`/api/partner/galleries/${managingGallery.id}`);
      setManagingGallery(detail);
      await loadData();
    } catch (err) {
      setError(err.message || 'Failed to assign media.');
    } finally {
      setFormBusy(false);
    }
  };

  const handleRemoveMedia = async (mediaId) => {
    if (!managingGallery) return;
    setFormBusy(true);
    setError('');
    try {
      await api.delete(`/api/partner/galleries/${managingGallery.id}/media/${mediaId}`);
      const detail = await api.get(`/api/partner/galleries/${managingGallery.id}`);
      setManagingGallery(detail);
      await loadData();
    } catch (err) {
      setError(err.message || 'Failed to remove media.');
    } finally {
      setFormBusy(false);
    }
  };

  const handleRegenerateAndCopyLink = async (gallery) => {
    if (gallery.visibility === 'PUBLIC') {
      await copyText(buildShareUrl(gallery), gallery.id);
      return;
    }

    const cachedUrl = buildShareUrl(gallery);
    if (cachedUrl) {
      await copyText(cachedUrl, gallery.id);
      return;
    }

    setError('');
    try {
      const res = await api.post(`/api/partner/galleries/${gallery.id}/share-token`);
      if (res.shareToken) {
        setShareTokensByGallery((prev) => ({ ...prev, [gallery.id]: res.shareToken }));
        const url = buildShareUrl(gallery, res.shareToken);
        await copyText(url, gallery.id);
      }
      await loadData();
    } catch (err) {
      setError(err.message || 'Failed to generate share link.');
    }
  };

  const handleForceRegenerateToken = async (galleryId) => {
    setFormBusy(true);
    setError('');
    try {
      const res = await api.post(`/api/partner/galleries/${galleryId}/share-token`);
      if (res.shareToken) {
        setShareTokensByGallery((prev) => ({ ...prev, [galleryId]: res.shareToken }));
        setManagingGallery((prev) => (prev ? { ...prev, hasActiveShareLink: true, shareToken: res.shareToken } : prev));
      }
      await loadData();
    } catch (err) {
      setError(err.message || 'Failed to regenerate share token.');
    } finally {
      setFormBusy(false);
    }
  };

  const handleRevokeShareToken = async (galleryId) => {
    setFormBusy(true);
    setError('');
    try {
      await api.delete(`/api/partner/galleries/${galleryId}/share-token`);
      setShareTokensByGallery((prev) => {
        const next = { ...prev };
        delete next[galleryId];
        return next;
      });
      setManagingGallery((prev) => (prev ? { ...prev, hasActiveShareLink: false, shareToken: null } : prev));
      await loadData();
    } catch (err) {
      setError(err.message || 'Failed to revoke share link.');
    } finally {
      setFormBusy(false);
    }
  };

  const assignableMedia = managingGallery
    ? allPartnerMedia.filter(
        (m) => m.uploadedToS3 && m.status !== 'FAILED' && m.galleryId !== managingGallery.id
      )
    : [];

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div>
          <h1 className={styles.title}>Galleries</h1>
          <p className={styles.subtitle}>Manage your media collections, visibility, and private share links.</p>
        </div>
        <Button onClick={() => setIsCreateOpen(true)}>
          <Plus size={16} /> Create Gallery
        </Button>
      </div>

      {error && (
        <div style={{ marginBottom: '1.25rem', padding: '0.75rem 1rem', background: 'var(--error-bg)', border: '1px solid var(--error-border)', color: 'var(--error-banner-text)', borderRadius: '4px' }}>
          {error}
        </div>
      )}

      {isLoading ? (
        <p style={{ color: 'var(--text-secondary)' }}>Loading galleries...</p>
      ) : galleries.length === 0 ? (
        <Card className={styles.card}>
          <p style={{ color: 'var(--text-secondary)', marginBottom: '1rem' }}>
            You have not created any galleries yet.
          </p>
          <Button onClick={() => setIsCreateOpen(true)} size="sm">Create your first gallery</Button>
        </Card>
      ) : (
        <div className={styles.grid}>
          {galleries.map((gallery) => (
            <Card key={gallery.id} className={styles.card}>
              <div className={styles.cardHeader}>
                <h3 className={styles.galleryName}>{gallery.name}</h3>
                {gallery.visibility === 'PUBLIC' ? (
                  <span className={`${styles.badge} ${styles.publicBadge}`}><Globe size={12} /> Public</span>
                ) : (
                  <span className={`${styles.badge} ${styles.privateBadge}`}><Lock size={12} /> Private</span>
                )}
              </div>

              {gallery.description && (
                <p style={{ fontSize: '0.85rem', color: 'var(--text-secondary)', marginBottom: '0.5rem' }}>
                  {gallery.description}
                </p>
              )}

              <p className={styles.count}>{gallery.itemCount} items</p>

              <div className={styles.actions}>
                <Button variant="secondary" size="sm" onClick={() => openManageModal(gallery)}>Manage</Button>
                <Button
                  variant="ghost"
                  size="sm"
                  onClick={() => handleRegenerateAndCopyLink(gallery)}
                >
                  <Share2 size={16} />
                  {copiedGalleryId === gallery.id
                    ? 'Copied!'
                    : (gallery.visibility === 'PRIVATE' && !shareTokensByGallery[gallery.id])
                      ? 'New Share Link'
                      : 'Copy Link'}
                </Button>
              </div>
            </Card>
          ))}
        </div>
      )}

      <Modal isOpen={isCreateOpen} onClose={() => setIsCreateOpen(false)} title="Create Gallery">
        <form onSubmit={handleCreateGallery} style={{ display: 'flex', flexDirection: 'column', gap: '1rem' }}>
          <div>
            <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
              Gallery Name
            </label>
            <input
              type="text"
              required
              maxLength={120}
              value={newName}
              onChange={(e) => setNewName(e.target.value)}
              placeholder="e.g., Spring Product Shoot"
              style={{ width: '100%', padding: '0.6rem', borderRadius: '4px', border: '1px solid var(--border-color)', background: 'var(--surface-color)', color: 'var(--text-primary)' }}
            />
          </div>

          <div>
            <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
              Description (optional)
            </label>
            <input
              type="text"
              maxLength={500}
              value={newDescription}
              onChange={(e) => setNewDescription(e.target.value)}
              placeholder="Brief overview for viewers"
              style={{ width: '100%', padding: '0.6rem', borderRadius: '4px', border: '1px solid var(--border-color)', background: 'var(--surface-color)', color: 'var(--text-primary)' }}
            />
          </div>

          <div>
            <label style={{ display: 'block', fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
              Visibility
            </label>
            <select
              value={newVisibility}
              onChange={(e) => setNewVisibility(e.target.value)}
              style={{ width: '100%', padding: '0.6rem', borderRadius: '4px', border: '1px solid var(--border-color)', background: 'var(--surface-color)', color: 'var(--text-primary)' }}
            >
              <option value="PUBLIC">Public (visible in Explore)</option>
              <option value="PRIVATE">Private (accessible via exact share link only)</option>
            </select>
          </div>

          <div style={{ display: 'flex', justifyContent: 'flex-end', gap: '0.5rem', marginTop: '0.5rem' }}>
            <Button type="button" variant="secondary" onClick={() => setIsCreateOpen(false)}>Cancel</Button>
            <Button type="submit" disabled={formBusy}>{formBusy ? 'Creating...' : 'Create Gallery'}</Button>
          </div>
        </form>
      </Modal>

      <Modal
        isOpen={!!managingGallery}
        onClose={() => setManagingGallery(null)}
        title={managingGallery ? `Manage: ${managingGallery.name}` : 'Manage Gallery'}
      >
        {managingGallery && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: '1.25rem', maxHeight: '70vh', overflowY: 'auto' }}>
            <form onSubmit={handleUpdateGallery} style={{ display: 'flex', flexDirection: 'column', gap: '0.75rem' }}>
              <input
                type="text"
                required
                maxLength={120}
                value={editName}
                onChange={(e) => setEditName(e.target.value)}
                style={{ width: '100%', padding: '0.55rem', borderRadius: '4px', border: '1px solid var(--border-color)', background: 'var(--surface-color)', color: 'var(--text-primary)' }}
              />
              <input
                type="text"
                maxLength={500}
                value={editDescription}
                onChange={(e) => setEditDescription(e.target.value)}
                placeholder="Description"
                style={{ width: '100%', padding: '0.55rem', borderRadius: '4px', border: '1px solid var(--border-color)', background: 'var(--surface-color)', color: 'var(--text-primary)' }}
              />
              <select
                value={editVisibility}
                onChange={(e) => setEditVisibility(e.target.value)}
                style={{ width: '100%', padding: '0.55rem', borderRadius: '4px', border: '1px solid var(--border-color)', background: 'var(--surface-color)', color: 'var(--text-primary)' }}
              >
                <option value="PUBLIC">Public</option>
                <option value="PRIVATE">Private (Share Link Only)</option>
              </select>
              <div style={{ display: 'flex', justifyContent: 'space-between', gap: '0.5rem' }}>
                <Button
                  type="button"
                  variant="danger"
                  size="sm"
                  onClick={() => handleDeleteGallery(managingGallery.id)}
                  disabled={formBusy}
                >
                  <Trash2 size={14} /> Delete Gallery
                </Button>
                <Button type="submit" size="sm" disabled={formBusy}>Save Changes</Button>
              </div>
            </form>

            {managingGallery.visibility === 'PRIVATE' && (
              <div style={{ padding: '0.75rem', background: 'var(--bg-subtle)', borderRadius: '4px', border: '1px solid var(--border-color)' }}>
                <div style={{ fontSize: '0.85rem', fontWeight: 600, marginBottom: '0.35rem' }}>
                  Private Share Link {managingGallery.hasActiveShareLink ? '(Active)' : '(Revoked)'}
                </div>
                {shareTokensByGallery[managingGallery.id] ? (
                  <div style={{ fontSize: '0.8rem', wordBreak: 'break-all', marginBottom: '0.5rem', color: 'var(--text-secondary)' }}>
                    {buildShareUrl(managingGallery)}
                  </div>
                ) : (
                  <div style={{ fontSize: '0.8rem', marginBottom: '0.5rem', color: 'var(--text-secondary)' }}>
                    Share token is stored hashed for security. Regenerate to obtain a new copyable link (this invalidates previous links).
                  </div>
                )}
                <div style={{ display: 'flex', gap: '0.5rem', flexWrap: 'wrap' }}>
                  <Button size="sm" variant="secondary" onClick={() => handleForceRegenerateToken(managingGallery.id)} disabled={formBusy}>
                    <RefreshCw size={14} /> Regenerate Link
                  </Button>
                  {managingGallery.hasActiveShareLink && (
                    <Button size="sm" variant="danger" onClick={() => handleRevokeShareToken(managingGallery.id)} disabled={formBusy}>
                      Revoke Link
                    </Button>
                  )}
                </div>
              </div>
            )}

            <div>
              <h4 style={{ fontSize: '0.9rem', fontWeight: 700, marginBottom: '0.5rem' }}>
                Assigned Media ({managingGallery.media?.length || 0})
              </h4>
              {(!managingGallery.media || managingGallery.media.length === 0) ? (
                <p style={{ fontSize: '0.85rem', color: 'var(--text-secondary)' }}>No media assigned yet.</p>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.45rem' }}>
                  {managingGallery.media.map((item) => (
                    <div key={item.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '0.45rem 0.6rem', border: '1px solid var(--border-color)', borderRadius: '3px' }}>
                      <span style={{ fontSize: '0.85rem' }}>
                        {item.originalName} ({formatBytes(item.originalSizeBytes)})
                      </span>
                      <Button size="sm" variant="ghost" onClick={() => handleRemoveMedia(item.id)} disabled={formBusy}>
                        Remove
                      </Button>
                    </div>
                  ))}
                </div>
              )}
            </div>

            <div>
              <h4 style={{ fontSize: '0.9rem', fontWeight: 700, marginBottom: '0.5rem' }}>
                Add Your Uploaded Media
              </h4>
              {assignableMedia.length === 0 ? (
                <p style={{ fontSize: '0.85rem', color: 'var(--text-secondary)' }}>
                  No other confirmed uploads available to assign.
                </p>
              ) : (
                <div style={{ display: 'flex', flexDirection: 'column', gap: '0.45rem' }}>
                  {assignableMedia.map((item) => (
                    <div key={item.id} style={{ display: 'flex', justifyContent: 'space-between', alignItems: 'center', padding: '0.45rem 0.6rem', border: '1px solid var(--border-color)', borderRadius: '3px' }}>
                      <span style={{ fontSize: '0.85rem', display: 'inline-flex', alignItems: 'center', gap: '0.4rem' }}>
                        <ImageIcon size={14} />
                        {item.originalName}
                        {item.galleryName ? ` (currently in ${item.galleryName})` : ''}
                      </span>
                      <Button size="sm" variant="secondary" onClick={() => handleAssignMedia(item.id)} disabled={formBusy}>
                        Assign
                      </Button>
                    </div>
                  ))}
                </div>
              )}
            </div>
          </div>
        )}
      </Modal>
    </div>
  );
}

export default PartnerGalleries;
