import { useEffect, useRef, useState } from 'react';
import { useDemo } from '../DemoContext';
import StatusBadge from '../../components/common/StatusBadge';
import SafetyBadge from '../../components/common/SafetyBadge';
import UploadDropzone from '../../components/media/UploadDropzone';
import MediaLightbox from '../../components/media/MediaLightbox';
import { validateClientImageFile, formatBytes } from '../../utils/mediaUtils';
import styles from './DemoPartnerView.module.css';

function DemoPartnerView() {
  const { demoMedia, demoPartners } = useDemo();
  const [selectedMedia, setSelectedMedia] = useState(null);
  const [simulatedUploads, setSimulatedUploads] = useState([]);

  // Simulated Upload State
  const [uploadStatus, setUploadStatus] = useState('READY'); // READY, UPLOADING, ERROR
  const [uploadProgress, setUploadProgress] = useState(0);
  const [uploadError, setUploadError] = useState(null);
  const [currentFile, setCurrentFile] = useState(null);
  const timerRef = useRef(null);

  useEffect(() => {
    return () => {
      if (timerRef.current) {
        clearInterval(timerRef.current);
      }
    };
  }, []);

  // Filter media for the first partner to simulate their dashboard
  const partnerId = demoPartners[0].id;
  const myMedia = demoMedia.filter(m => m.partnerId === partnerId);

  // Combine simulated uploads with static demo media
  const displayMedia = [...simulatedUploads, ...myMedia];

  const handleFileSelected = (file) => {
    const validationError = validateClientImageFile(file);
    if (validationError) {
      setCurrentFile(file);
      setUploadStatus('ERROR');
      setUploadError(validationError);
      return;
    }

    if (timerRef.current) {
      clearInterval(timerRef.current);
    }

    setCurrentFile(file);
    setUploadError(null);
    setUploadStatus('UPLOADING');
    setUploadProgress(10);

    let progress = 10;
    timerRef.current = setInterval(() => {
      progress = Math.min(progress + 30, 100);
      setUploadProgress(progress);

      if (progress >= 100) {
        clearInterval(timerRef.current);
        timerRef.current = null;
        setUploadStatus('READY');

        const simulatedMedia = {
          id: `demo-${Date.now()}`,
          originalName: file.name,
          url: URL.createObjectURL(file),
          status: 'PENDING',
          safetyState: 'SAFE',
          partnerId,
          originalSize: formatBytes(file.size),
          optimizedSize: null,
          isRealUpload: false,
          isSimulated: true,
        };

        setSimulatedUploads((prev) => [simulatedMedia, ...prev]);
        setCurrentFile(null);
      }
    }, 180);
  };

  const handleDemoDelete = (mediaId) => {
    setSimulatedUploads((prev) => prev.filter((item) => item.id !== mediaId));
    setSelectedMedia(null);
  };

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h1 className={styles.title}>Partner Dashboard (Demo)</h1>
        <p className={styles.subtitle}>
          Welcome back, {demoPartners[0].name}. Uploads here are simulated locally and do not use S3 storage.
        </p>
      </div>

      <div className={styles.uploadSection}>
        <UploadDropzone onFileSelected={handleFileSelected} disabled={uploadStatus === 'UPLOADING'} />

        {uploadStatus !== 'READY' && (
          <div className={styles.uploadProgressBox}>
            <div className={styles.uploadStatusHeader}>
              <span className={styles.uploadFilename}>{currentFile?.name}</span>
              <span className={styles.uploadStateText}>
                {uploadStatus === 'UPLOADING' && `Simulating upload... ${uploadProgress}%`}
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
                <tr key={media.id} className={`${styles.clickableRow} ${media.isSimulated ? styles.realUploadRow : ''}`} onClick={() => setSelectedMedia(media)}>
                  <td className={styles.fileName}>
                    <div className={styles.fileThumbnail}>
                      <img src={media.url} alt="" className={media.safetyState === 'FLAGGED' ? styles.blurredImg : ''} />
                    </div>
                    {media.originalName}
                    {media.isSimulated && <span className={styles.realBadge}>Simulated</span>}
                  </td>
                  <td><StatusBadge status={media.status} /></td>
                  <td>
                    {media.isSimulated ? <span className={styles.pendingSize}>Pending (Phase 4)</span> : <SafetyBadge state={media.safetyState} />}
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
        isDemo
        onDelete={handleDemoDelete}
      />
    </div>
  );
}

export default DemoPartnerView;
