import { useEffect, useState } from 'react';
import UploadDropzone from '../../components/media/UploadDropzone';
import StatusBadge from '../../components/common/StatusBadge';
import { api } from '../../services/api';
import {
  formatBytes,
  mapMediaToViewItem,
  readFileHeaderBase64,
  validateClientImageFile,
} from '../../utils/mediaUtils';
import styles from './PartnerUpload.module.css';

function PartnerUpload() {
  const [uploadStatus, setUploadStatus] = useState('READY'); // READY, REQUESTING, UPLOADING, CONFIRMING, ERROR
  const [uploadProgress, setUploadProgress] = useState(0);
  const [uploadError, setUploadError] = useState(null);
  const [currentFile, setCurrentFile] = useState(null);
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

  const handleFileSelected = async (file) => {
    const clientError = validateClientImageFile(file);
    if (clientError) {
      setCurrentFile(file);
      setUploadStatus('ERROR');
      setUploadError(clientError);
      return;
    }

    setCurrentFile(file);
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

      const { uploadUrl, mediaId } = await api.post('/api/media/request-upload', requestPayload);

      // Direct browser -> S3 upload using XHR for progress (never attach CloudLens JWT)
      setUploadStatus('UPLOADING');

      await new Promise((resolve, reject) => {
        const xhr = new XMLHttpRequest();
        xhr.open('PUT', uploadUrl, true);
        xhr.setRequestHeader('Content-Type', file.type);

        xhr.upload.onprogress = (e) => {
          if (e.lengthComputable) {
            const percentComplete = Math.round((e.loaded / e.total) * 100);
            setUploadProgress(percentComplete);
          }
        };

        xhr.onload = () => {
          if (xhr.status >= 200 && xhr.status < 300) {
            resolve();
          } else {
            reject(new Error(`S3 Upload failed: ${xhr.statusText || xhr.status}`));
          }
        };

        xhr.onerror = () => {
          reject(new Error('Network error during S3 upload.'));
        };

        xhr.send(file);
      });

      setUploadStatus('CONFIRMING');
      const confirmed = await api.post(`/api/media/${mediaId}/confirm`);
      const mapped = mapMediaToViewItem(confirmed);

      setUploads((prev) => [mapped, ...prev.filter((item) => item.id !== mapped.id)]);
      setUploadStatus('READY');
      setCurrentFile(null);
    } catch (err) {
      setUploadStatus('ERROR');
      setUploadError(err.message || 'Upload failed.');
    }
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
                {uploadStatus === 'ERROR' && 'Upload Failed'}
              </span>
            </div>

            {uploadStatus === 'UPLOADING' && (
              <div className={styles.progressBarBg}>
                <div className={styles.progressBarFill} style={{ width: `${uploadProgress}%` }}></div>
              </div>
            )}

            {uploadError && (
              <div className={styles.uploadError}>
                {uploadError}
                <button onClick={() => setUploadStatus('READY')} className={styles.retryBtn}>Dismiss</button>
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
    </div>
  );
}

export default PartnerUpload;
