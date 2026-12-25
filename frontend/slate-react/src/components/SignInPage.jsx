import React, { useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import { Eye, EyeOff } from 'lucide-react';
import { useAuth } from '../context/AuthContext';
import { authAPI } from '../services/api';
import { authErrorMessage } from '../utils/authError';
import GoogleButton, { useSignInOptions } from './auth/GoogleButton';
import OtpAuthModal from './OtpAuthModal';
import Pip from './Pip';
import './auth/auth.css';

const TONES = { success: 'ok', pending_approval: 'wait', error: 'bad' };

/** Sign in, create a family account, and recover a password. New accounts are always parent accounts. */
export default function SignInPage({ onNavigateHome, onNavigateDashboard, initialNotice, initialMode = 'signin' }) {
  const { login, register, setSession } = useAuth();
  const options = useSignInOptions();
  const [isSignUp, setIsSignUp] = useState(initialMode === 'signup');
  const [isForgotPassword, setIsForgotPassword] = useState(false);
  const [showPassword, setShowPassword] = useState(false);
  const [fullname, setFullname] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [rememberMe, setRememberMe] = useState(true);
  const [isLoading, setIsLoading] = useState(false);
  const [alertMessage, setAlertMessage] = useState(initialNotice ? { type: 'info', text: initialNotice } : null);
  const [resendCooldown, setResendCooldown] = useState(0);
  const [resetToken, setResetToken] = useState('');
  const [resetNewPassword, setResetNewPassword] = useState('');
  const [resetConfirmPassword, setResetConfirmPassword] = useState('');
  const cooldownRef = useRef(null);

  useEffect(() => () => clearInterval(cooldownRef.current), []);
  useEffect(() => { setPassword(''); setShowPassword(false); }, [isSignUp, isForgotPassword]);

  const startCooldown = (seconds = 30) => {
    clearInterval(cooldownRef.current);
    setResendCooldown(seconds);
    cooldownRef.current = setInterval(() => setResendCooldown((left) => {
      if (left <= 1) clearInterval(cooldownRef.current);
      return Math.max(0, left - 1);
    }), 1000);
  };

  // Links from verification and password-reset emails land here, as a path or an older # address.
  useEffect(() => {
    const { pathname, search, hash } = window.location;
    const isVerify = pathname === '/verify-email' || hash.startsWith('#verify-email');
    const isReset = pathname === '/reset-password' || hash.startsWith('#reset-password');
    if (!isVerify && !isReset) return;
    const params = new URLSearchParams(search || (hash.includes('?') ? hash.split('?')[1] : ''));
    const token = params.get('token');
    if (isReset) {
      if (token) setResetToken(token);
      else setAlertMessage({ type: 'error', text: 'This reset link is incomplete. Please ask for a new one.' });
    } else if (params.get('verified') === '1') {
      setAlertMessage({ type: 'pending_approval', text: params.get('message') || 'Your email is confirmed.' });
    } else if (params.get('verify_error')) {
      setAlertMessage({ type: 'error', text: params.get('verify_error') });
    } else if (token) {
      setIsLoading(true);
      authAPI.verifyEmail(token)
        .then((res) => setAlertMessage({ type: 'pending_approval', text: res.data?.message || 'Your email is confirmed.' }))
        .catch((err) => setAlertMessage({ type: 'error', text: authErrorMessage(err, 'This link has expired or was already used.') }))
        .finally(() => setIsLoading(false));
    }
  }, []);

  const run = async (action) => {
    setIsLoading(true);
    setAlertMessage(null);
    try {
      await action();
    } catch (err) {
      setAlertMessage({ type: 'error', text: authErrorMessage(err, 'We couldn’t do that just now. Please try again shortly.') });
    } finally {
      setIsLoading(false);
    }
  };

  const openSession = ({ token, user, message }, remember) => {
    if (!token) {
      setAlertMessage({ type: 'pending_approval', text: message });
      return;
    }
    setSession(token, user, remember);
    onNavigateDashboard?.();
  };

  const submit = (e) => {
    e.preventDefault();
    run(async () => {
      const result = isSignUp
        ? await register(fullname, email, password, 'parent')
        : await login(email, password, rememberMe);
      if (result.success) onNavigateDashboard?.();
      else setAlertMessage({ type: 'error', text: result.message });
    });
  };

  // The role only applies when Google brings someone new; an existing account keeps its own.
  const withGoogle = (idToken) => run(async () => openSession((await authAPI.loginWithGoogle({ idToken, role: 'parent' })).data, true));
  const withDemo = () => run(async () => openSession((await authAPI.demo()).data, false));

  const saveNewPassword = (e) => {
    e.preventDefault();
    if (resetNewPassword !== resetConfirmPassword) {
      setAlertMessage({ type: 'error', text: 'Those two passwords don’t match.' });
      return;
    }
    run(async () => {
      const res = await authAPI.confirmPasswordReset({ token: resetToken, newPassword: resetNewPassword, confirmPassword: resetConfirmPassword });
      setResetToken('');
      setIsSignUp(false);
      window.history.replaceState(null, '', '/signin');
      setAlertMessage({ type: 'success', text: res.data?.message || 'Your password is changed. Please sign in.' });
    });
  };

  const switchMode = () => { setIsSignUp(!isSignUp); setAlertMessage(null); };
  const title = resetToken ? 'Choose a new password' : isForgotPassword ? 'Reset your password' : isSignUp ? 'Create your family account' : 'Sign in';

  return (
    <div className="au">
      <aside className="au-side">
        <button type="button" className="brand" style={{ alignSelf: 'flex-start' }} onClick={onNavigateHome}><img src="/slate.svg" alt="" />MySlate</button>
        <h2>{isSignUp ? 'Hello! I’m Pip.' : 'Welcome back.'}</h2>
        <p>{isSignUp ? 'I’ll sit with your child while they practise. You set things up first.' : 'See what your child has been practising, or open their slate.'}</p>
        <Pip mood="hello" size={150} />
        <div className="au-shelf" aria-hidden="true"><i /><i /><i /></div>
      </aside>

      <main className="au-main">
        <div className="au-top">
          <button type="button" className="brand" onClick={onNavigateHome}><img src="/slate.svg" alt="" />MySlate</button>
          <button type="button" className="au-link" onClick={onNavigateHome}>Back to home</button>
        </div>

        <div className="au-card">
          <h1 className="au-title">{title}</h1>
          {alertMessage && (
            <div role={alertMessage.type === 'error' ? 'alert' : 'status'} className={`au-alert au-alert-${TONES[alertMessage.type] || 'info'}`}>{alertMessage.text}</div>
          )}

          {resetToken && (
            <form className="au-form" onSubmit={saveNewPassword}>
              <div className="au-field">
                <label htmlFor="au-new-pass">New password</label>
                <input id="au-new-pass" className="au-input" type="password" required minLength={8} value={resetNewPassword} onChange={(e) => setResetNewPassword(e.target.value)} autoComplete="new-password" />
              </div>
              <div className="au-field">
                <label htmlFor="au-confirm-pass">Type it again</label>
                <input id="au-confirm-pass" className="au-input" type="password" required minLength={8} value={resetConfirmPassword} onChange={(e) => setResetConfirmPassword(e.target.value)} autoComplete="new-password" />
              </div>
              <button type="submit" disabled={isLoading} className="au-go">Save new password</button>
            </form>
          )}

          {!resetToken && isForgotPassword && (
            <OtpAuthModal mode="forgot-password" email={email} onCancel={() => { setIsForgotPassword(false); setAlertMessage(null); }}
              onResetDone={(address) => { setEmail(address); setIsForgotPassword(false); setAlertMessage({ type: 'success', text: 'Your password is changed. Please sign in with the new one.' }); }}
              setAlertMessage={setAlertMessage} startCooldown={startCooldown} resendCooldown={resendCooldown} />
          )}

          {!resetToken && !isForgotPassword && (
            <>
              {options.googleClientId && (
                <>
                  <GoogleButton clientId={options.googleClientId} text={isSignUp ? 'signup_with' : 'signin_with'} onCredential={withGoogle} />
                  <div className="au-or">or use your email</div>
                </>
              )}
              <form onSubmit={submit} className="au-form">
                {isSignUp && (
                  <div className="au-field">
                    <label htmlFor="auth-name">Your name</label>
                    <input id="auth-name" className="au-input" autoComplete="name" required value={fullname} onChange={(e) => setFullname(e.target.value)} />
                  </div>
                )}
                <div className="au-field">
                  <label htmlFor="auth-email">Email</label>
                  <input id="auth-email" className="au-input" autoComplete="username" type="email" required value={email} onChange={(e) => setEmail(e.target.value)} />
                </div>
                <div className="au-field">
                  <div className="au-label-row">
                    <label htmlFor="auth-password">Password</label>
                    {!isSignUp && <button type="button" className="au-link" onClick={() => { setIsForgotPassword(true); setAlertMessage(null); }}>Forgot password?</button>}
                  </div>
                  <div className="au-pass">
                    <input id="auth-password" className="au-input" autoComplete={isSignUp ? 'new-password' : 'current-password'} type={showPassword ? 'text' : 'password'} required minLength={8} value={password} onChange={(e) => setPassword(e.target.value)} aria-describedby={isSignUp ? 'auth-pass-hint' : undefined} />
                    <button type="button" className="au-eye" onClick={() => setShowPassword(!showPassword)} aria-label={showPassword ? 'Hide password' : 'Show password'}>{showPassword ? <EyeOff size={19} /> : <Eye size={19} />}</button>
                  </div>
                  {isSignUp && <span id="auth-pass-hint" className="au-hint">At least 8 characters.</span>}
                </div>
                {!isSignUp && (
                  <label className="au-check"><input type="checkbox" checked={rememberMe} onChange={(e) => setRememberMe(e.target.checked)} />Keep me signed in on this device</label>
                )}
                <button type="submit" disabled={isLoading} className="au-go">
                  {isLoading && <span className="au-spin" aria-hidden="true" />}
                  {isSignUp ? 'Create account' : 'Sign in'}
                </button>
              </form>
              {options.demo && <button type="button" className="au-soft" disabled={isLoading} onClick={withDemo}>Look around the demo family</button>}
              <p className="au-switch">
                {isSignUp ? 'Already have an account? ' : 'New here? '}
                <button type="button" className="au-link" onClick={switchMode}>{isSignUp ? 'Sign in instead' : 'Create a family account'}</button>
              </p>
              {isSignUp && (
                <p className="au-fine">By creating an account you accept the <Link to="/terms">terms</Link> and <Link to="/privacy">privacy policy</Link>.</p>
              )}
            </>
          )}
        </div>
      </main>
    </div>
  );
}
