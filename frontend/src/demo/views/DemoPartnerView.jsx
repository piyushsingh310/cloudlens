import { useState } from 'react';
import { useDemo } from '../DemoContext';
import Card from '../../components/common/Card';
import StatusBadge from '../../components/common/StatusBadge';
import SafetyBadge from '../../components/common/SafetyBadge';
import UploadDropzone from '../../components/media/UploadDropzone';
import MediaLightbox from '../../components/media/MediaLightbox';
import styles from './DemoPartnerView.module.css';

function DemoPartnerView() {
  const { demoMedia, demoPartners } = useDemo();
  const [selectedMedia, setSelectedMedia] = useState(null);
  const [realUploadedMedia, setRealUploadedMedia] = useState([]);
  
  // Upload State
  const [uploadStatus, setUploadStatus] = useState('READY'); // READY, REQUESTING, UPLOADING, ERROR
  const [uploadProgress, setUploadProgress] = useState(0);
  const [uploadError, setUploadError] = useState(null);
  const [currentFile, setCurrentFile] = useState(null);

  // Filter media for the first partner to simulate their dashboard
  const partnerId = demoPartners[0].id;
  const myMedia = demoMedia.filter(m => m.partnerId === partnerId);
  
  // Combine real uploaded media with static demo media
  const displayMedia = [...realUploadedMedia, ...myMedia];

  const handleFileSelected = async (file) => {
    setCurrentFile(file);
    setUploadError(null);
    setUploadStatus('REQUESTING');
    setUploadProgress(0);

    try {
      // STEP A: Request upload permission
      const requestPayload = {
        fileName: file.name,
        fileType: file.type,
        fileSize: file.size
      };

      const response = await fetch('http://localhost:8080/api/media/request-upload', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json'
        },
        body: JSON.stringify(requestPayload)
      });

      if (!response.ok) {
        throw new Error('Failed to request upload from backend. Check if backend is running (CORS may be an issue).');
      }

      const { uploadUrl, mediaId } = await response.json();

      // STEP B & C: Direct browser -> S3 upload using XHR for progress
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
          // Add to local UI as "PROCESSING" since backend pipeline isn't finished
          const newMedia = {
            id: mediaId || Date.now(),
            originalName: file.name,
            url: URL.createObjectURL(file), // temporary local URL for display
            status: 'PROCESSING', // Backend Lambda not yet implemented
            safetyState: 'SAFE', // Unknown yet
            partnerId: partnerId,
            originalSize: (file.size / (1024 * 1024)).toFixed(2) + ' MB',
            optimizedSize: null,
            isRealUpload: true
          };
          setRealUploadedMedia([newMedia, ...realUploadedMedia]);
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
        <h1 className={styles.title}>Partner Dashboard</h1>
        <p className={styles.subtitle}>Welcome back, {demoPartners[0].name}. Manage your media pipeline.</p>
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

      <div className={styles.historySection}>
        <h2 className={styles.sectionTitle}>Recent Uploads</h2>
        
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
              {displayMedia.map(media => (
                <tr key={media.id} className={`${styles.clickableRow} ${media.isRealUpload ? styles.realUploadRow : ''}`} onClick={() => setSelectedMedia(media)}>
                  <td className={styles.fileName}>
                    <div className={styles.fileThumbnail}>
                      <img src={media.url} alt="" className={media.safetyState === 'FLAGGED' ? styles.blurredImg : ''} />
                    </div>
                    {media.originalName}
                    {media.isRealUpload && <span className={styles.realBadge}>Real Upload</span>}
                  </td>
                  <td><StatusBadge status={media.status} /></td>
                  <td>
                    {media.isRealUpload ? <span className={styles.pendingSize}>Pending Check</span> : <SafetyBadge state={media.safetyState} />}
                  </td>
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
            </tbody>
          </table>
        </div>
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

export default DemoPartnerView;
