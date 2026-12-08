import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import { api } from '../../services/api';
import { formatBytes } from '../../utils/mediaUtils';
import styles from './PartnerDashboard.module.css';

function PartnerDashboard() {
  const [stats, setStats] = useState(null);
  const [isLoading, setIsLoading] = useState(true);
  const [error, setError] = useState('');

  useEffect(() => {
    let cancelled = false;
    (async () => {
      try {
        const data = await api.get('/api/partner/stats');
        if (!cancelled) {
          setStats(data);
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

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div>
          <h1 className={styles.title}>Dashboard</h1>
          <p className={styles.subtitle}>Real-time overview of your uploads and global storage quota.</p>
        </div>
        <Link to="/partner/upload">
          <Button>Upload Media</Button>
        </Link>
      </div>

      {error && (
        <div style={{ marginBottom: '1.25rem', padding: '0.75rem 1rem', background: '#fef2f2', color: '#b91c1c', borderRadius: '8px' }}>
          {error}
        </div>
      )}

      <div className={styles.grid}>
        <Card className={styles.statCard}>
          <span className={styles.label}>Total Uploads</span>
          <span className={styles.value}>{isLoading ? '...' : (stats?.totalUploads ?? 0)}</span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Confirmed in S3</span>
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

        <Card className={`${styles.statCard} ${styles.successCard}`}>
          <span className={styles.label}>Global Quota Used</span>
          <span className={styles.value}>
            {isLoading
              ? '...'
              : `${formatBytes(stats?.globalStorageUsedBytes ?? 0)} / ${formatBytes(stats?.globalStorageQuotaBytes ?? 524288000)}`}
          </span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Processed &amp; Safety Checks</span>
          <span className={styles.value} style={{ fontSize: '1.1rem', color: 'var(--text-secondary)' }}>
            Pending (Phase 4)
          </span>
        </Card>
      </div>
    </div>
  );
}

export default PartnerDashboard;
