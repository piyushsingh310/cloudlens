import { useEffect, useRef, useState } from 'react';
import { useLocation, useNavigate, Link } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { CloudLightning, Eye, EyeOff } from 'lucide-react';
import Button from '../../components/common/Button';
import { resolvePostAuthDestination, sanitizeInternalRedirect } from '../../utils/mediaUtils';
import styles from './Auth.module.css';

const GOOGLE_GSI_SRC = 'https://accounts.google.com/gsi/client';

function LoginPage() {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [error, setError] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  const [googleLoadFailed, setGoogleLoadFailed] = useState(false);
  const { login, googleLogin } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const redirectTarget = sanitizeInternalRedirect(location.state?.from);
  const googleButtonRef = useRef(null);
  const googleCredentialHandlerRef = useRef(null);

  const googleClientId = import.meta.env.VITE_GOOGLE_CLIENT_ID?.trim() || '';

  useEffect(() => {
    googleCredentialHandlerRef.current = async (credentialResponse) => {
      const idToken = credentialResponse?.credential;
      if (!idToken) {
        setError('Google Sign-In did not return a valid credential.');
        return;
      }

      setError('');
      setIsSubmitting(true);

      try {
        const loggedInUser = await googleLogin(idToken);
        navigate(resolvePostAuthDestination(loggedInUser, redirectTarget), { replace: true });
      } catch (err) {
        setError(err.message || 'Unable to sign in with Google. Please try again.');
      } finally {
        setIsSubmitting(false);
      }
    };
  }, [googleLogin, navigate, redirectTarget]);

  useEffect(() => {
    if (!googleClientId) {
      return undefined;
    }

    let isCancelled = false;
    let pollTimer = null;

    const renderGoogleButton = () => {
      if (isCancelled || !googleButtonRef.current || !window.google?.accounts?.id) {
        return false;
      }

      window.google.accounts.id.initialize({
        client_id: googleClientId,
        callback: (response) => {
          googleCredentialHandlerRef.current?.(response);
        },
      });

      const container = googleButtonRef.current;
      container.innerHTML = '';
      const buttonWidth = Math.min(container.offsetWidth || 346, 400);

      window.google.accounts.id.renderButton(container, {
        type: 'standard',
        theme: 'outline',
        size: 'large',
        text: 'signin_with',
        shape: 'rectangular',
        width: buttonWidth,
      });

      return true;
    };

    if (renderGoogleButton()) {
      return undefined;
    }

    const scriptEl = document.querySelector(`script[src="${GOOGLE_GSI_SRC}"]`);

    const handleScriptLoad = () => {
      if (renderGoogleButton() && pollTimer) {
        clearInterval(pollTimer);
        pollTimer = null;
      }
    };

    const handleScriptError = () => {
      if (!isCancelled) {
        setGoogleLoadFailed(true);
      }
    };

    if (scriptEl) {
      scriptEl.addEventListener('load', handleScriptLoad);
      scriptEl.addEventListener('error', handleScriptError);
    }

    // Fallback check in case the async GIS script finished loading right before listeners attached
    let attempts = 0;
    pollTimer = setInterval(() => {
      attempts += 1;
      if (renderGoogleButton() || attempts >= 100) {
        clearInterval(pollTimer);
        pollTimer = null;
      }
    }, 100);

    return () => {
      isCancelled = true;
      if (pollTimer) {
        clearInterval(pollTimer);
      }
      if (scriptEl) {
        scriptEl.removeEventListener('load', handleScriptLoad);
        scriptEl.removeEventListener('error', handleScriptError);
      }
    };
  }, [googleClientId]);

  const handleLogin = async (e) => {
    e.preventDefault();
    setError('');
    setIsSubmitting(true);

    try {
      const loggedInUser = await login(email, password);
      navigate(resolvePostAuthDestination(loggedInUser, redirectTarget), { replace: true });
    } catch (err) {
      setError(err.message || 'Unable to sign in. Please try again.');
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div className={styles.container}>
      <div className={styles.authCard}>
        <div className={styles.header}>
          <CloudLightning size={40} className={styles.logo} />
          <h1 className={styles.title}>Welcome back</h1>
          <p className={styles.subtitle}>Sign in to your CloudLens account</p>
        </div>

        <form className={styles.form} onSubmit={handleLogin}>
          {error && <div className={styles.errorBanner} role="alert">{error}</div>}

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
          
          <div className={styles.inputGroup}>
            <label htmlFor="password">Password</label>
            <div className={styles.passwordInputWrapper}>
              <input 
                type={showPassword ? 'text' : 'password'} 
                id="password" 
                required 
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                placeholder="••••••••"
              />
              <button
                type="button"
                className={styles.passwordToggleBtn}
                onClick={() => setShowPassword((prev) => !prev)}
                aria-label={showPassword ? 'Hide password' : 'Show password'}
                aria-pressed={showPassword}
              >
                {showPassword ? <EyeOff size={18} aria-hidden="true" /> : <Eye size={18} aria-hidden="true" />}
              </button>
            </div>
          </div>

          <Button type="submit" className={styles.submitBtn} disabled={isSubmitting}>
            {isSubmitting ? 'Signing In...' : 'Sign In'}
          </Button>
        </form>

        <div className={styles.divider}>
          <span>or</span>
        </div>

        {googleClientId ? (
          googleLoadFailed ? (
            <p className={styles.googleFallbackNote}>
              Unable to load Google Sign-In. Please refresh or use email and password.
            </p>
          ) : (
            <div
              ref={googleButtonRef}
              className={`${styles.googleButtonWrapper} ${isSubmitting ? styles.googleButtonDisabled : ''}`}
            />
          )
        ) : (
          <p className={styles.googleFallbackNote}>
            Google Sign-In is unavailable because VITE_GOOGLE_CLIENT_ID is not configured.
          </p>
        )}

        <p className={styles.footerText}>
          Don't have an account?{' '}
          <Link to="/signup" state={redirectTarget ? { from: redirectTarget } : undefined} className={styles.link}>
            Sign up
          </Link>
        </p>
      </div>
    </div>
  );
}

export default LoginPage;
