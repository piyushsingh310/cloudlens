import { useState } from 'react';
import UploadDropzone from '../../components/media/UploadDropzone';
import StatusBadge from '../../components/common/StatusBadge';
import { mockPartners } from '../../data/mockData';
import styles from './PartnerUpload.module.css';

function PartnerUpload() {
  const partnerId = mockPartners[0].id;
  
  // Upload State
  const [uploadStatus, setUploadStatus] = useState('READY'); // READY, REQUESTING, UPLOADING, ERROR, SUCCESS
  const [uploadProgress, setUploadProgress] = useState(0);
  const [uploadError, setUploadError] = useState(null);
  const [currentFile, setCurrentFile] = useState(null);
  
  // Local session uploads
  const [sessionUploads, setSessionUploads] = useState([]);

  const handleFileSelected = async (file) => {
    setCurrentFile(file);
    setUploadError(null);
    setUploadStatus('REQUESTING');
    setUploadProgress(0);

    try {
      // Request upload permission
      const requestPayload = {
        fileName: file.name,
        fileType: file.type,
        fileSize: file.size
      };

      const response = await fetch('http://localhost:8080/api/media/request-upload', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(requestPayload)
      });

      if (!response.ok) {
        throw new Error('Failed to request upload from backend. Check if backend is running and CORS is configured.');
      }

      const { uploadUrl, mediaId } = await response.json();

      // Direct browser -> S3 upload using XHR for progress
      setUploadStatus('UPLOADING');
      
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
          setUploadStatus('READY');
          
          const newMedia = {
            id: mediaId || Date.now(),
            originalName: file.name,
            url: URL.createObjectURL(file),
            status: 'PROCESSING', // Backend pipeline not yet implemented
            originalSize: (file.size / (1024 * 1024)).toFixed(2) + ' MB'
          };
          
          setSessionUploads([newMedia, ...sessionUploads]);
          setCurrentFile(null);
        } else {
          setUploadStatus('ERROR');
          setUploadError('S3 Upload failed: ' + xhr.statusText);
        }
      };

      xhr.onerror = () => {
        setUploadStatus('ERROR');
        setUploadError('Network error during S3 upload.');
      };

      xhr.send(file);

    } catch (err) {
      setUploadStatus('ERROR');
      setUploadError(err.message);
    }
  };

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h1 className={styles.title}>Upload Media</h1>
        <p className={styles.subtitle}>Upload new assets to your CloudLens pipeline.</p>
      </div>

      <div className={styles.uploadSection}>
        <UploadDropzone onFileSelected={handleFileSelected} disabled={uploadStatus === 'REQUESTING' || uploadStatus === 'UPLOADING'} />
        
        {uploadStatus !== 'READY' && (
          <div className={styles.uploadProgressBox}>
            <div className={styles.uploadStatusHeader}>
              <span className={styles.uploadFilename}>{currentFile?.name}</span>
              <span className={styles.uploadStateText}>
                {uploadStatus === 'REQUESTING' && 'Preparing upload...'}
                {uploadStatus === 'UPLOADING' && `Uploading... ${uploadProgress}%`}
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

      {sessionUploads.length > 0 && (
        <div className={styles.sessionUploads}>
          <h2 className={styles.sectionTitle}>Uploaded in this session</h2>
          <div className={styles.tableWrapper}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th>File Name</th>
                  <th>Upload Status</th>
                  <th>Size</th>
                </tr>
              </thead>
              <tbody>
                {sessionUploads.map(media => (
                  <tr key={media.id}>
                    <td className={styles.fileName}>
                      <div className={styles.fileThumbnail}>
                        <img src={media.url} alt="" />
                      </div>
                      {media.originalName}
                    </td>
                    <td><StatusBadge status={media.status} /></td>
                    <td className={styles.size}>{media.originalSize}</td>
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
