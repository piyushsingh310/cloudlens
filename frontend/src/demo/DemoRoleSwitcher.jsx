import { useDemo } from './DemoContext';
import styles from './DemoRoleSwitcher.module.css';
import { UserCircle, Store, Shield } from 'lucide-react';

function DemoRoleSwitcher() {
  const { currentRole, setCurrentRole } = useDemo();

  return (
    <div className={styles.container}>
      <div className={styles.header}>
        <span className={styles.badge}>DEMO ENVIRONMENT</span>
        <span className={styles.label}>Select Role:</span>
      </div>
      <div className={styles.buttons}>
        <button 
          className={`${styles.roleBtn} ${currentRole === 'PARTNER' ? styles.active : ''}`}
          onClick={() => setCurrentRole('PARTNER')}
        >
          <Store size={16} /> Partner
        </button>
        <button 
          className={`${styles.roleBtn} ${currentRole === 'CUSTOMER' ? styles.active : ''}`}
          onClick={() => setCurrentRole('CUSTOMER')}
        >
          <UserCircle size={16} /> Customer
        </button>

      </div>
    </div>
  );
}

export default DemoRoleSwitcher;
