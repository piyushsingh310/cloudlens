import { useDemo } from '../DemoContext';
import Card from '../../components/common/Card';
import styles from './DemoAdminView.module.css';

function DemoAdminView() {
  const { demoAdminStats } = useDemo();

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <h1 className={styles.title}>System Overview</h1>
        <p className={styles.subtitle}>High-level metrics for recruiter demonstration.</p>
      </div>

      <div className={styles.grid}>
        <Card className={styles.statCard}>
          <span className={styles.label}>Total Media Processed</span>
          <span className={styles.value}>{demoAdminStats.totalMedia}</span>
        </Card>
        
        <Card className={styles.statCard}>
          <span className={styles.label}>Active Partners</span>
          <span className={styles.value}>{demoAdminStats.totalPartners}</span>
        </Card>

        <Card className={styles.statCard}>
          <span className={styles.label}>Images Optimized</span>
          <span className={styles.value}>{demoAdminStats.processedImages}</span>
        </Card>

        <Card className={`${styles.statCard} ${styles.warningCard}`}>
          <span className={styles.label}>Flagged for Safety</span>
          <span className={styles.value}>{demoAdminStats.flaggedImages}</span>
        </Card>

        <Card className={`${styles.statCard} ${styles.successCard}`}>
          <span className={styles.label}>Total Storage Saved</span>
          <span className={styles.value}>{demoAdminStats.storageSavings}</span>
        </Card>
      </div>
    </div>
  );
}

export default DemoAdminView;
