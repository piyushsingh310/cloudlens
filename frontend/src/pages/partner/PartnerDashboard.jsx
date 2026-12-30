import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import { api } from '../../services/api';
import { formatBytes } from '../../utils/mediaUtils';
import styles from './PartnerDashboard.module.css';

function PartnerDashboard() {
  const [stats, setStats] = useState(null);
  const [mediaList, setMediaList] = useState([]);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState('');

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const [statsResult, mediaResult] = await Promise.allSettled([
          api.get('/api/partner/stats'),
          api.get('/api/partner/media'),
        ]);

        if (!cancelled) {
          if (statsResult.status === 'fulfilled') {
            setStats(statsResult.value);
          } else {
            throw statsResult.reason;
          }

          if (mediaResult.status === 'fulfilled') {
            setMediaList(Array.isArray(mediaResult.value) ? mediaResult.value : []);
          }
        }
      } catch (err) {
        if (!cancelled) {
          setError(err.message || 'Unable to load dashboard statistics.');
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

  const processedCount =
    stats?.processedImages ??
    mediaList.filter((item) => item?.status?.toUpperCase() === 'COMPLETED').length;

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div>
          <h1 className={styles.title}>Dashboard</h1>
          <p className={styles.subtitle}>Real-time overview of your uploads and storage usage.</p>
        </div>
        <Link to="/partner/upload">
          <Button>Upload Media</Button>
        </Link>
      </div>

      {error && (
        <div style={{ marginBottom: '1.25rem', padding: '0.75rem 1rem', background: 'var(--error-bg)', border: '1px solid var(--error-border)', color: 'var(--error-banner-text)', borderRadius: '4px' }}>
          {error}
        </div>
      )}

      {!isLoading && stats && stats.quotaAccountingReliable === false && (
        <div style={{ marginBottom: '1.25rem', padding: '0.75rem 1rem', background: 'var(--warning-bg)', border: '1px solid var(--warning-border)', color: 'var(--warning-banner-text)', borderRadius: '4px', fontSize: '0.9rem' }}>
          Global storage quota accounting is provisional: {stats.unreconciledLegacyCount} legacy media record(s) have not yet been reconciled against S3.
        </div>
      )}

      <div className={styles.grid}>
        <Card className={styles.statCard}>
          <span className={styles.label}>Total Uploads</span>
          <span className={styles.value}>{isLoading ? '...' : (stats?.totalUploads ?? 0)}</span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Successfully Uploaded</span>
          <span className={styles.value}>{isLoading ? '...' : (stats?.receivedUploads ?? 0)}</span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Pending Processing</span>
          <span className={styles.value}>{isLoading ? '...' : (stats?.pendingUploads ?? 0)}</span>
        </Card>

        <Card className={`${styles.statCard} ${styles.warningCard}`}>
          <span className={styles.label}>Failed Uploads</span>
          <span className={styles.value}>{isLoading ? '...' : (stats?.failedUploads ?? 0)}</span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Your Upload Volume</span>
          <span className={styles.value}>{isLoading ? '...' : formatBytes(stats?.totalOriginalSizeBytes ?? 0)}</span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Processed &amp; Safety Checks</span>
          <span className={styles.value}>{isLoading ? '...' : processedCount}</span>
        </Card>
      </div>
    </div>
  );
}

export default PartnerDashboard;
