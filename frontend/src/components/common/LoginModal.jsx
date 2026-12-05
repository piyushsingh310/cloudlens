import { X } from 'lucide-react';
import { Link, useNavigate } from 'react-router-dom';
import Button from './Button';
import styles from './LoginModal.module.css';

function LoginModal({ isOpen, onClose, title = "Sign in to continue", message = "Create an account or sign in to save and access your CloudLens media." }) {
  const navigate = useNavigate();

  if (!isOpen) return null;

  const handleLoginClick = () => {
    onClose();
    navigate('/login');
  };

  const handleSignupClick = () => {
    onClose();
    navigate('/signup');
  };

  return (
    <div className={styles.overlay} onClick={onClose}>
      <div className={styles.modal} onClick={e => e.stopPropagation()}>
        <button className={styles.closeBtn} onClick={onClose} aria-label="Close">
          <X size={20} />
        </button>
        
        <div className={styles.content}>
          <h2 className={styles.title}>{title}</h2>
          <p className={styles.message}>{message}</p>
          
          <div className={styles.actions}>
            <Button onClick={handleLoginClick} className={styles.actionBtn}>
              Login
            </Button>
            <Button variant="secondary" onClick={handleSignupClick} className={styles.actionBtn}>
              Create Account
            </Button>
          </div>
        </div>
      </div>
    </div>
  );
}

export default LoginModal;
