import { useState, useEffect } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { Menu, X, LogOut, User } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import styles from './Navbar.module.css';

function Navbar() {
  const [isMenuOpen, setIsMenuOpen] = useState(false);
  const location = useLocation();
  const navigate = useNavigate();
  const { user, logout } = useAuth();

  useEffect(() => {
    setIsMenuOpen(false);
  }, [location.pathname, location.hash]);

  const toggleMenu = () => setIsMenuOpen(!isMenuOpen);

  const handleLogout = () => {
    logout();
    navigate('/');
  };

  return (
    <header className={styles.header}>
      <div className={`container ${styles.navContainer}`}>
        <Link to="/" className={styles.logo}>
          <span className={styles.logoText}>CloudLens</span>
        </Link>
        
        {/* Desktop Nav */}
        <nav className={styles.navLinks}>
          <Link to="/" className={styles.link}>Home</Link>
          <a href="/#how-it-works" className={styles.link}>How It Works</a>
          <Link to="/explore" className={styles.link}>Explore</Link>
          {user?.role === 'CUSTOMER' && (
            <Link to="/saved" className={styles.link}>Saved</Link>
          )}
          {(!user || user?.role === 'PARTNER') && (
            <Link to="/demo" className={styles.demoLink}>Demo</Link>
          )}
        </nav>
        
        <div className={styles.navActions}>
          {!user ? (
            <Link to="/login" className={styles.loginBtn}>Login</Link>
          ) : (
            <div className={styles.userActions}>
              {user.role === 'PARTNER' && (
                <Link to="/partner" className={styles.link}>Dashboard</Link>
              )}
              <span className={styles.userName}><User size={16}/> {user.name}</span>
              <button onClick={handleLogout} className={styles.logoutBtn} aria-label="Logout">
                <LogOut size={16} />
              </button>
            </div>
          )}
        </div>

        {/* Mobile Toggle */}
        <button className={styles.mobileToggle} onClick={toggleMenu} aria-label="Toggle menu">
          {isMenuOpen ? <X size={24} /> : <Menu size={24} />}
        </button>
      </div>

      {/* Mobile Menu */}
      {isMenuOpen && (
        <div className={styles.mobileMenu}>
          <nav className={styles.mobileNavLinks}>
            <Link to="/" className={styles.mobileLink} onClick={toggleMenu}>Home</Link>
            <a href="/#how-it-works" className={styles.mobileLink} onClick={toggleMenu}>How It Works</a>
            <Link to="/explore" className={styles.mobileLink} onClick={toggleMenu}>Explore</Link>
            
            {user?.role === 'CUSTOMER' && (
              <Link to="/saved" className={styles.mobileLink} onClick={toggleMenu}>Saved</Link>
            )}
            {(!user || user?.role === 'PARTNER') && (
              <Link to="/demo" className={styles.mobileLink} onClick={toggleMenu}>Demo</Link>
            )}
            
            <div className={styles.mobileDivider}></div>
            
            {!user ? (
              <Link to="/login" className={styles.mobileLoginBtn} onClick={toggleMenu}>Login</Link>
            ) : (
              <>
                {user.role === 'PARTNER' && (
                  <Link to="/partner" className={styles.mobileLink} onClick={toggleMenu}>Dashboard</Link>
                )}
                <div className={styles.mobileUserInfo}>
                  <User size={16} /> {user.name}
                </div>
                <button onClick={handleLogout} className={styles.mobileLogoutBtn}>
                  <LogOut size={16} /> Logout
                </button>
              </>
            )}
          </nav>
        </div>
      )}
    </header>
  );
}

export default Navbar;
