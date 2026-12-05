import styles from './StatusBadge.module.css';
import { Clock, Loader, CheckCircle2, XCircle } from 'lucide-react';

function StatusBadge({ status }) {
  // PENDING, PROCESSING, COMPLETED, FAILED
  const normalizedStatus = status?.toUpperCase() || 'PENDING';
  
  const config = {
    PENDING: { color: styles.pending, label: 'Pending', icon: <Clock size={14} /> },
    PROCESSING: { color: styles.processing, label: 'Processing', icon: <Loader size={14} className={styles.spin} /> },
    COMPLETED: { color: styles.completed, label: 'Completed', icon: <CheckCircle2 size={14} /> },
    FAILED: { color: styles.failed, label: 'Failed', icon: <XCircle size={14} /> }
  };

  const current = config[normalizedStatus] || config.PENDING;

  return (
    <span className={`${styles.badge} ${current.color}`}>
      {current.icon}
      {current.label}
    </span>
  );
}

export default StatusBadge;
