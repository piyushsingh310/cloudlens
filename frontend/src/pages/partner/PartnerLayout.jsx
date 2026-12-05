import { NavLink, Outlet, Navigate } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import styles from './PartnerLayout.module.css';

function PartnerLayout() {
  const { user } = useAuth();

  // Basic role check
  if (!user || user.role !== 'PARTNER') {
    return <Navigate to="/login" replace />;
  }

  return (
    <div className={styles.layout}>
      <div className={styles.sidebar}>
        <div className={styles.sidebarHeader}>
          <h2>Partner Portal</h2>
          <span className={styles.badge}>{user.name}</span>
        </div>
        <nav className={styles.nav}>
          <NavLink to="/partner" end className={({isActive}) => isActive ? styles.activeLink : styles.link}>
            Dashboard
          </NavLink>
          <NavLink to="/partner/upload" className={({isActive}) => isActive ? styles.activeLink : styles.link}>
            Upload Media
          </NavLink>
          <NavLink to="/partner/history" className={({isActive}) => isActive ? styles.activeLink : styles.link}>
            Media History
          </NavLink>
          <NavLink to="/partner/galleries" className={({isActive}) => isActive ? styles.activeLink : styles.link}>
            Galleries
          </NavLink>
        </nav>
      </div>
      <div className={styles.content}>
        <Outlet />
      </div>
    </div>
  );
}

export default PartnerLayout;
