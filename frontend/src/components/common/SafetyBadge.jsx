import styles from './SafetyBadge.module.css';
import { ShieldCheck, ShieldAlert, AlertTriangle } from 'lucide-react';

function SafetyBadge({ state }) {
  // SAFE, FLAGGED, REVIEW
  const normalizedState = state?.toUpperCase() || 'SAFE';
  
  const config = {
    SAFE: { color: styles.safe, label: 'Safe', icon: <ShieldCheck size={14} /> },
    FLAGGED: { color: styles.flagged, label: 'Flagged', icon: <ShieldAlert size={14} /> },
    REVIEW: { color: styles.review, label: 'Needs Review', icon: <AlertTriangle size={14} /> }
  };

  const current = config[normalizedState] || config.SAFE;

  return (
    <span className={`${styles.badge} ${current.color}`}>
      {current.icon}
      {current.label}
    </span>
  );
}

export default SafetyBadge;
