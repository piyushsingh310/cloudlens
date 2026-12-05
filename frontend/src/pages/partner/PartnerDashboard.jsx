import { Link } from 'react-router-dom';
import { mockPartnerStats } from '../../data/mockData';
import Card from '../../components/common/Card';
import Button from '../../components/common/Button';
import styles from './PartnerDashboard.module.css';

function PartnerDashboard() {
  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <div>
          <h1 className={styles.title}>Dashboard</h1>
          <p className={styles.subtitle}>Overview of your media processing pipeline.</p>
        </div>
        <Link to="/partner/upload">
          <Button>Upload Media</Button>
        </Link>
      </div>

      <div className={styles.grid}>
        <Card className={styles.statCard}>
          <span className={styles.label}>Total Media</span>
          <span className={styles.value}>{mockPartnerStats.totalMedia}</span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Images Optimized</span>
          <span className={styles.value}>{mockPartnerStats.processedImages}</span>
        </Card>

        <Card className={`${styles.statCard} ${styles.warningCard}`}>
          <span className={styles.label}>Flagged for Safety</span>
          <span className={styles.value}>{mockPartnerStats.flaggedImages}</span>
        </Card>

        <Card className={`${styles.statCard} ${styles.successCard}`}>
          <span className={styles.label}>Storage Saved</span>
          <span className={styles.value}>{mockPartnerStats.storageSavings}</span>
        </Card>
      </div>
    </div>
  );
}

export default PartnerDashboard;
