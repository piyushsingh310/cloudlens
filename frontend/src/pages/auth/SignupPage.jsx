import { useState } from 'react';
import { useLocation, useNavigate, Link } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { CloudLightning, CheckCircle2 } from 'lucide-react';
import Button from '../../components/common/Button';
import { resolvePostAuthDestination, sanitizeInternalRedirect } from '../../utils/mediaUtils';
import styles from './Auth.module.css';

function SignupPage() {
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [role, setRole] = useState('CUSTOMER'); // CUSTOMER or PARTNER
  const [error, setError] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  
  const { signup } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const redirectTarget = sanitizeInternalRedirect(location.state?.from);

  const handleSignup = async (e) => {
    e.preventDefault();
    setError('');

    if (password !== confirmPassword) {
      setError('Passwords do not match');
      return;
    }

    setIsSubmitting(true);
    try {
      const signedUpUser = await signup(name, email, password, role);
      navigate(resolvePostAuthDestination(signedUpUser, redirectTarget), { replace: true });
    } catch (err) {
      setError(err.message || 'Unable to create account. Please try again.');
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div className={styles.container}>
      <div className={`${styles.authCard} ${styles.signupCard}`}>
        <div className={styles.header}>
          <CloudLightning size={40} className={styles.logo} />
          <h1 className={styles.title}>Create an account</h1>
          <p className={styles.subtitle}>Join CloudLens to manage or explore media.</p>
        </div>

        <form className={styles.form} onSubmit={handleSignup}>
          {error && <div className={styles.errorBanner} role="alert">{error}</div>}
          
          <div className={styles.roleSelection}>
            <label className={styles.roleLabel}>I want to...</label>
            <div className={styles.roleCards}>
              <div 
                className={`${styles.roleCard} ${role === 'CUSTOMER' ? styles.roleActive : ''}`}
                onClick={() => setRole('CUSTOMER')}
              >
                <div className={styles.roleIcon}>
                  {role === 'CUSTOMER' && <CheckCircle2 size={16} />}
                </div>
                <h3>Explore & Save</h3>
                <p>Browse public galleries and save media that matters to you.</p>
              </div>
              
              <div 
                className={`${styles.roleCard} ${role === 'PARTNER' ? styles.roleActive : ''}`}
                onClick={() => setRole('PARTNER')}
              >
                <div className={styles.roleIcon}>
                  {role === 'PARTNER' && <CheckCircle2 size={16} />}
                </div>
                <h3>Manage Media</h3>
                <p>Upload, optimize, and share galleries with your audience.</p>
              </div>
            </div>
          </div>

          <div className={styles.inputGroup}>
            <label htmlFor="name">Full Name</label>
            <input 
              type="text" 
              id="name" 
              required 
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder="Jane Doe"
            />
          </div>

          <div className={styles.inputGroup}>
            <label htmlFor="email">Email</label>
            <input 
              type="email" 
              id="email" 
              required 
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="name@example.com"
            />
          </div>
          
          <div className={styles.inputRow}>
            <div className={styles.inputGroup}>
              <label htmlFor="password">Password</label>
              <input 
                type="password" 
                id="password" 
                required 
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="••••••••"
              />
            </div>
            
            <div className={styles.inputGroup}>
              <label htmlFor="confirmPassword">Confirm Password</label>
              <input 
                type="password" 
                id="confirmPassword" 
                required 
                value={confirmPassword}
                onChange={(e) => setConfirmPassword(e.target.value)}
                placeholder="••••••••"
              />
            </div>
          </div>

          <Button type="submit" className={styles.submitBtn} disabled={isSubmitting}>
            {isSubmitting ? 'Creating Account...' : 'Create Account'}
          </Button>
        </form>

        <p className={styles.footerText}>
          Already have an account?{' '}
          <Link to="/login" state={redirectTarget ? { from: redirectTarget } : undefined} className={styles.link}>
            Sign in
          </Link>
        </p>
      </div>
    </div>
  );
}

export default SignupPage;
