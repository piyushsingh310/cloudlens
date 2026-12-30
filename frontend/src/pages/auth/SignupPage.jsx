import { useEffect, useState } from 'react';
import { useLocation, useNavigate, Link } from 'react-router-dom';
import { useAuth } from '../../context/AuthContext';
import { CloudLightning, CheckCircle2, Eye, EyeOff } from 'lucide-react';
import Button from '../../components/common/Button';
import { resolvePostAuthDestination, sanitizeInternalRedirect } from '../../utils/mediaUtils';
import styles from './Auth.module.css';

const EMAIL_REGEX = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

function SignupPage() {
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);
  const [role, setRole] = useState('PARTNER'); // CUSTOMER or PARTNER
  const [otp, setOtp] = useState('');
  const [otpSent, setOtpSent] = useState(false);
  const [otpTargetEmail, setOtpTargetEmail] = useState('');
  const [isEmailVerified, setIsEmailVerified] = useState(false);
  const [verificationExpiresAt, setVerificationExpiresAt] = useState(null);
  const [cooldownSeconds, setCooldownSeconds] = useState(0);
  const [isSendingOtp, setIsSendingOtp] = useState(false);
  const [isVerifyingOtp, setIsVerifyingOtp] = useState(false);
  const [statusMessage, setStatusMessage] = useState('');
  const [error, setError] = useState('');
  const [isSubmitting, setIsSubmitting] = useState(false);
  
  const { signup, sendSignupOtp, verifySignupOtp } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const redirectTarget = sanitizeInternalRedirect(location.state?.from);

  useEffect(() => {
    if (cooldownSeconds <= 0) {
      return undefined;
    }
    const timer = setInterval(() => {
      setCooldownSeconds((prev) => (prev > 1 ? prev - 1 : 0));
    }, 1000);
    return () => clearInterval(timer);
  }, [cooldownSeconds]);

  useEffect(() => {
    if (!isEmailVerified || !verificationExpiresAt) {
      return undefined;
    }
    const delayMs = Math.max(0, verificationExpiresAt - Date.now());
    const expiryTimer = setTimeout(() => {
      setIsEmailVerified(false);
      setVerificationExpiresAt(null);
      setOtpSent(false);
      setOtp('');
      setStatusMessage('');
      setError('Email verification has expired. Please request and verify a new OTP.');
    }, delayMs);
    return () => clearTimeout(expiryTimer);
  }, [isEmailVerified, verificationExpiresAt]);

  const normalizedEmail = email.trim().toLowerCase();
  const emailVerifiedForCurrentInput =
    isEmailVerified &&
    verificationExpiresAt !== null &&
    normalizedEmail !== '' &&
    normalizedEmail === otpTargetEmail;

  const handleEmailChange = (e) => {
    const nextEmail = e.target.value;
    setEmail(nextEmail);
    if (nextEmail.trim().toLowerCase() !== otpTargetEmail) {
      setOtpSent(false);
      setIsEmailVerified(false);
      setVerificationExpiresAt(null);
      setOtp('');
      setOtpTargetEmail('');
      setStatusMessage('');
      setError('');
      setCooldownSeconds(0);
    }
  };

  const handleSendOtp = async () => {
    if (isSendingOtp || isVerifyingOtp || isSubmitting || cooldownSeconds > 0) {
      return;
    }

    setError('');
    setStatusMessage('');

    if (!normalizedEmail || !EMAIL_REGEX.test(normalizedEmail)) {
      setError('Please enter a valid email address before requesting an OTP.');
      return;
    }

    setIsSendingOtp(true);
    try {
      const response = await sendSignupOtp(normalizedEmail);
      setOtpTargetEmail(normalizedEmail);
      setOtpSent(true);
      setIsEmailVerified(false);
      setVerificationExpiresAt(null);
      setOtp('');
      setCooldownSeconds(Number(response?.cooldownSeconds) > 0 ? Number(response.cooldownSeconds) : 60);
      setStatusMessage(response?.message || 'Verification code sent. Check your inbox (valid for 10 minutes).');
    } catch (err) {
      setError(err.message || 'Unable to send verification code. Please try again.');
    } finally {
      setIsSendingOtp(false);
    }
  };

  const handleVerifyOtp = async () => {
    if (isVerifyingOtp || isSendingOtp || isSubmitting || emailVerifiedForCurrentInput) {
      return;
    }

    setError('');
    setStatusMessage('');

    if (!normalizedEmail || !EMAIL_REGEX.test(normalizedEmail)) {
      setError('Please enter a valid email address.');
      return;
    }

    const trimmedOtp = otp.trim();
    if (!/^\d{6}$/.test(trimmedOtp)) {
      setError('Please enter the 6-digit verification code.');
      return;
    }

    setIsVerifyingOtp(true);
    try {
      const response = await verifySignupOtp(normalizedEmail, trimmedOtp);
      const isVerified = Boolean(response?.verified ?? true);
      const expiresInSeconds = Number(response?.verificationExpiresInSeconds) > 0
        ? Number(response.verificationExpiresInSeconds)
        : 900;

      setOtpTargetEmail(normalizedEmail);
      setIsEmailVerified(isVerified);
      setVerificationExpiresAt(isVerified ? Date.now() + expiresInSeconds * 1000 : null);
      const expiryMinutes = Math.max(1, Math.round(expiresInSeconds / 60));
      setStatusMessage(
        response?.message
          ? `${response.message} Complete signup within ${expiryMinutes} minutes.`
          : `Email verified successfully. Complete signup within ${expiryMinutes} minutes.`
      );
    } catch (err) {
      setError(err.message || 'Invalid or expired verification code.');
    } finally {
      setIsVerifyingOtp(false);
    }
  };

  const handleSignup = async (e) => {
    e.preventDefault();
    if (isSubmitting) {
      return;
    }
    setError('');

    if (!emailVerifiedForCurrentInput) {
      setError('Please verify your email address with an OTP before creating an account.');
      return;
    }

    if (verificationExpiresAt && Date.now() >= verificationExpiresAt) {
      setIsEmailVerified(false);
      setVerificationExpiresAt(null);
      setOtpSent(false);
      setOtp('');
      setStatusMessage('');
      setError('Email verification has expired. Please request and verify a new OTP.');
      return;
    }

    if (password.length < 8) {
      setError('Password must be at least 8 characters long');
      return;
    }

    if (password !== confirmPassword) {
      setError('Passwords do not match');
      return;
    }

    setIsSubmitting(true);
    try {
      const signedUpUser = await signup(name, normalizedEmail, password, role);
      navigate(resolvePostAuthDestination(signedUpUser, redirectTarget), { replace: true });
    } catch (err) {
      const errMsg = err?.message || 'Unable to create account. Please try again.';
      const lowerMsg = errMsg.toLowerCase();
      if (err?.status === 400 && (lowerMsg.includes('verification') || lowerMsg.includes('otp') || lowerMsg.includes('expired'))) {
        setIsEmailVerified(false);
        setVerificationExpiresAt(null);
        setOtpSent(false);
        setOtp('');
        setStatusMessage('');
      }
      setError(errMsg);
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
          {statusMessage && (
            <div className={styles.successBanner} role="status">
              <CheckCircle2 size={16} className={styles.statusIcon} />
              <span>{statusMessage}</span>
            </div>
          )}
          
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
            <div className={styles.inlineActionRow}>
              <input 
                type="email" 
                id="email" 
                required 
                value={email}
                onChange={handleEmailChange}
                placeholder="name@example.com"
              />
              <Button
                type="button"
                variant="secondary"
                size="sm"
                className={styles.inlineActionBtn}
                onClick={handleSendOtp}
                disabled={isSendingOtp || isVerifyingOtp || isSubmitting || cooldownSeconds > 0 || !normalizedEmail || emailVerifiedForCurrentInput}
              >
                {emailVerifiedForCurrentInput
                  ? 'Verified'
                  : isSendingOtp
                    ? 'Sending...'
                    : cooldownSeconds > 0
                      ? `Resend (${cooldownSeconds}s)`
                      : otpSent
                        ? 'Resend OTP'
                        : 'Send OTP'}
              </Button>
            </div>
          </div>

          {otpSent && !emailVerifiedForCurrentInput && (
            <div className={styles.inputGroup}>
              <label htmlFor="otp">Verification Code</label>
              <div className={styles.inlineActionRow}>
                <input
                  type="text"
                  id="otp"
                  inputMode="numeric"
                  autoComplete="one-time-code"
                  maxLength={6}
                  value={otp}
                  onChange={(e) => setOtp(e.target.value.replace(/\D/g, '').slice(0, 6))}
                  placeholder="Enter 6-digit OTP"
                />
                <Button
                  type="button"
                  variant="secondary"
                  size="sm"
                  className={styles.inlineActionBtn}
                  onClick={handleVerifyOtp}
                  disabled={isVerifyingOtp || isSendingOtp || isSubmitting || otp.trim().length !== 6}
                >
                  {isVerifyingOtp ? 'Verifying...' : 'Verify OTP'}
                </Button>
              </div>
              <p className={styles.helperText}>
                Enter the 6-digit code sent to your email. Expires in 10 minutes.
              </p>
            </div>
          )}
          
          <div className={styles.inputRow}>
            <div className={styles.inputGroup}>
              <label htmlFor="password">Password</label>
              <div className={styles.passwordInputWrapper}>
                <input 
                  type={showPassword ? 'text' : 'password'} 
                  id="password" 
                  required 
                  minLength={8}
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
            
            <div className={styles.inputGroup}>
              <label htmlFor="confirmPassword">Confirm Password</label>
              <div className={styles.passwordInputWrapper}>
                <input 
                  type={showConfirmPassword ? 'text' : 'password'} 
                  id="confirmPassword" 
                  required 
                  minLength={8}
                  value={confirmPassword}
                  onChange={(e) => setConfirmPassword(e.target.value)}
                  placeholder="••••••••"
                />
                <button
                  type="button"
                  className={styles.passwordToggleBtn}
                  onClick={() => setShowConfirmPassword((prev) => !prev)}
                  aria-label={showConfirmPassword ? 'Hide confirm password' : 'Show confirm password'}
                  aria-pressed={showConfirmPassword}
                >
                  {showConfirmPassword ? <EyeOff size={18} aria-hidden="true" /> : <Eye size={18} aria-hidden="true" />}
                </button>
              </div>
            </div>
          </div>

          <Button
            type="submit"
            className={styles.submitBtn}
            disabled={isSubmitting || !emailVerifiedForCurrentInput}
          >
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
