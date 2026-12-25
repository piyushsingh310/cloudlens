import { useEffect, useState } from 'react';
import UploadDropzone from '../../components/media/UploadDropzone';
import StatusBadge from '../../components/common/StatusBadge';
import Modal from '../../components/common/Modal';
import Button from '../../components/common/Button';
import { api } from '../../services/api';
import {
  formatBytes,
  GLOBAL_QUOTA_EXCEEDED_MESSAGE,
  isGlobalQuotaExceededError,
  mapMediaToViewItem,
  readFileHeaderBase64,
  validateClientImageFile,
} from '../../utils/mediaUtils';
import styles from './PartnerUpload.module.css';

function PartnerUpload() {
  const [uploadStatus, setUploadStatus] = useState('READY'); // READY, REQUESTING, UPLOADING, CONFIRMING, ERROR
  const [uploadProgress, setUploadProgress] = useState(0);
  const [uploadError, setUploadError] = useState(null);
  const [isQuotaModalOpen, setIsQuotaModalOpen] = useState(false);
  const [currentFile, setCurrentFile] = useState(null);
  const [pendingUpload, setPendingUpload] = useState(null); // { mediaId, uploadUrl, requiredHeaders, file, stage: 'PRESIGNED' | 'S3_UPLOADED' }
  const [uploads, setUploads] = useState([]);
  const [isLoadingHistory, setIsLoadingHistory] = useState(true);

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const data = await api.get('/api/partner/media');
        if (!cancelled) {
          setUploads(Array.isArray(data) ? data.map(mapMediaToViewItem) : []);
        }
      } catch {
        // Handled gracefully; if 401, api.js clears session
      } finally {
        if (!cancelled) {
          setIsLoadingHistory(false);
        }
      }
    })();
    return () => {
      cancelled = true;
    };
  }, []);

    const hasActiveUploads = uploads.some((media) =>
    ['PENDING', 'PROCESSING'].includes(media.status?.toUpperCase())
  );

  useEffect(() => {
    if (!hasActiveUploads) return;

    let cancelled = false;
    let refreshing = false;

    const refreshUploads = async () => {
      if (refreshing) return;
      refreshing = true;

      try {
        const data = await api.get('/api/partner/media');
        if (!cancelled) {
          setUploads(Array.isArray(data) ? data.map(mapMediaToViewItem) : []);
        }
      } catch {
        // Keep the current list; the next polling attempt can retry.
      } finally {
        refreshing = false;
      }
    };

    const intervalId = setInterval(refreshUploads, 5000);

    return () => {
      cancelled = true;
      clearInterval(intervalId);
    };
  }, [hasActiveUploads]);

  const handleUploadFailure = (err, fallbackMessage) => {
    if (isGlobalQuotaExceededError(err)) {
      setIsQuotaModalOpen(true);
      setUploadStatus('READY');
      setUploadError(null);
      setPendingUpload(null);
      setCurrentFile(null);
      return;
    }
    setUploadStatus('ERROR');
    setUploadError(err?.message || fallbackMessage);
  };

  const confirmWithBackend = async (mediaId) => {
    setUploadStatus('CONFIRMING');
    setUploadError(null);
    const confirmed = await api.post(`/api/media/${mediaId}/confirm`);
    const mapped = mapMediaToViewItem(confirmed);

    setUploads((prev) => [mapped, ...prev.filter((item) => item.id !== mapped.id)]);
    setPendingUpload(null);
    setUploadStatus('READY');
    setCurrentFile(null);
  };

  const uploadFileToS3 = (uploadUrl, file, requiredHeaders = {}) => {
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      xhr.open('PUT', uploadUrl, true);
      xhr.setRequestHeader('Content-Type', requiredHeaders['Content-Type'] || file.type);
      xhr.setRequestHeader('If-None-Match', requiredHeaders['If-None-Match'] || '*');

      xhr.upload.onprogress = (e) => {
        if (e.lengthComputable) {
          const percentComplete = Math.round((e.loaded / e.total) * 100);
          setUploadProgress(percentComplete);
        }
      };

      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) {
          resolve({ alreadyPresent: false });
        } else if (xhr.status === 412 || xhr.status === 409) {
          // Conditional PUT rejected because this object key already exists in S3; attempt confirmation
          resolve({ alreadyPresent: true });
        } else {
          const err = new Error(`S3 Upload failed (${xhr.status}${xhr.statusText ? ` ${xhr.statusText}` : ''}).`);
          err.status = xhr.status;
          reject(err);
        }
      };

      xhr.onerror = () => {
        reject(new Error('Network error during S3 upload.'));
      };

      xhr.send(file);
    });
  };

  const handleFileSelected = async (file) => {
    const clientError = validateClientImageFile(file);
    if (clientError) {
      setCurrentFile(file);
      setPendingUpload(null);
      setUploadStatus('ERROR');
      setUploadError(clientError);
      return;
    }

    setCurrentFile(file);
    setPendingUpload(null);
    setUploadError(null);
    setUploadStatus('REQUESTING');
    setUploadProgress(0);

    try {
      const fileHeaderBase64 = await readFileHeaderBase64(file);
      const requestPayload = {
        fileName: file.name,
        fileType: file.type,
        fileSize: file.size,
        fileHeaderBase64,
      };

      const reservation = await api.post('/api/media/request-upload', requestPayload);
      const activePending = {
        mediaId: reservation.mediaId,
        uploadUrl: reservation.uploadUrl,
        requiredHeaders: reservation.requiredHeaders || {
          'Content-Type': file.type,
          'If-None-Match': '*',
        },
        file,
        stage: 'PRESIGNED',
      };
      setPendingUpload(activePending);

      setUploadStatus('UPLOADING');
      await uploadFileToS3(activePending.uploadUrl, file, activePending.requiredHeaders);

      setPendingUpload({ ...activePending, stage: 'S3_UPLOADED' });
      await confirmWithBackend(activePending.mediaId);
    } catch (err) {
      handleUploadFailure(err, 'Upload failed.');
    }
  };

  const handleRetryS3Upload = async () => {
    if (!pendingUpload || pendingUpload.stage !== 'PRESIGNED') return;
    setUploadError(null);
    setUploadStatus('UPLOADING');
    setUploadProgress(0);
    try {
      await uploadFileToS3(
        pendingUpload.uploadUrl,
        pendingUpload.file,
        pendingUpload.requiredHeaders
      );
      setPendingUpload({ ...pendingUpload, stage: 'S3_UPLOADED' });
      await confirmWithBackend(pendingUpload.mediaId);
    } catch (err) {
      handleUploadFailure(err, 'Retry S3 upload failed.');
    }
  };

  const handleRetryConfirm = async () => {
    if (!pendingUpload) return;
    try {
      await confirmWithBackend(pendingUpload.mediaId);
    } catch (err) {
      handleUploadFailure(err, 'Verification failed. Please retry.');
    }
  };

  const handleDismissError = () => {
    setUploadStatus('READY');
    setUploadError(null);
    setPendingUpload(null);
    setCurrentFile(null);
  };

  const isBusy = uploadStatus === 'REQUESTING' || uploadStatus === 'UPLOADING' || uploadStatus === 'CONFIRMING';

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h1 className={styles.title}>Upload Media</h1>
        <p className={styles.subtitle}>Upload JPEG, PNG, or WebP images (max 10 MiB) to your CloudLens storage.</p>
      </div>

      <div className={styles.uploadSection}>
        <UploadDropzone onFileSelected={handleFileSelected} disabled={isBusy} />

        {uploadStatus !== 'READY' && (
          <div className={styles.uploadProgressBox}>
            <div className={styles.uploadStatusHeader}>
              <span className={styles.uploadFilename}>{currentFile?.name}</span>
              <span className={styles.uploadStateText}>
                {uploadStatus === 'REQUESTING' && 'Validating & reserving quota...'}
                {uploadStatus === 'UPLOADING' && `Uploading to S3... ${uploadProgress}%`}
                {uploadStatus === 'CONFIRMING' && 'Verifying upload in S3...'}
                {uploadStatus === 'ERROR' && 'Upload Attention Required'}
              </span>
            </div>

            {uploadStatus === 'UPLOADING' && (
              <div className={styles.progressBarBg}>
                <div className={styles.progressBarFill} style={{ width: `${uploadProgress}%` }}></div>
              </div>
            )}

            {uploadError && (
              <div className={styles.uploadError}>
                <div>
                  <div>{uploadError}</div>
                  {pendingUpload?.stage === 'S3_UPLOADED' && (
                    <div style={{ fontSize: '0.8rem', marginTop: '0.25rem' }}>
                      Your file reached S3. Retry verification without re-uploading.
                    </div>
                  )}
                </div>
                <div style={{ display: 'flex', gap: '0.5rem', flexShrink: 0 }}>
                  {pendingUpload?.stage === 'PRESIGNED' && (
                    <button onClick={handleRetryS3Upload} className={styles.retryBtn}>
                      Retry Upload
                    </button>
                  )}
                  {pendingUpload?.stage === 'S3_UPLOADED' && (
                    <button onClick={handleRetryConfirm} className={styles.retryBtn}>
                      Retry Verification
                    </button>
                  )}
                  <button onClick={handleDismissError} className={styles.retryBtn}>
                    Dismiss
                  </button>
                </div>
              </div>
            )}
          </div>
        )}
      </div>

      {!isLoadingHistory && uploads.length > 0 && (
        <div className={styles.sessionUploads}>
          <h2 className={styles.sectionTitle}>Your Uploaded Media</h2>
          <div className={styles.tableWrapper}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th>File Name</th>
                  <th>Status</th>
                  <th>Size</th>
                </tr>
              </thead>
              <tbody>
                {uploads.map((media) => (
                  <tr key={media.id}>
                    <td className={styles.fileName}>
                      <div className={styles.fileThumbnail}>
                        {media.url ? <img src={media.url} alt="" /> : null}
                      </div>
                      {media.originalName}
                    </td>
                    <td><StatusBadge status={media.status} /></td>
                    <td className={styles.size}>{formatBytes(media.originalSizeBytes)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </div>
      )}
      <Modal
        isOpen={isQuotaModalOpen}
        onClose={() => setIsQuotaModalOpen(false)}
        title="Storage Capacity Reached"
      >
        <p style={{ color: 'var(--text-secondary)', lineHeight: 1.65, marginBottom: '1.5rem' }}>
          {GLOBAL_QUOTA_EXCEEDED_MESSAGE}
        </p>
        <div style={{ display: 'flex', justifyContent: 'flex-end' }}>
          <Button onClick={() => setIsQuotaModalOpen(false)}>Got it</Button>
        </div>
      </Modal>
    </div>
  );
}

export default PartnerUpload;
