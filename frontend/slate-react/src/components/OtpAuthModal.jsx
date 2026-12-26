import { authErrorMessage } from '../utils/authError';
import React, { useState } from 'react';
import { Eye, EyeOff } from 'lucide-react';
import api from '../services/api';

/**
 * Password reset with a code sent by email.
 */
export default function OtpAuthModal({
  email,
  onResetDone, // callback with (email) once the new password is saved
  onCancel,
  setAlertMessage,
  startCooldown,
  resendCooldown,
}) {
  // Common states
  const [isLoading, setIsLoading] = useState(false);

  // Password reset states
  const [resetEmail, setResetEmail] = useState(email || '');
  const [resetOtpSent, setResetOtpSent] = useState(false);
  const [resetOtpCode, setResetOtpCode] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showNewPassword, setShowNewPassword] = useState(false);

  const handleSendResetOtp = async (e) => {
    e.preventDefault();
    const targetEmail = resetEmail.trim();
    if (!targetEmail) {
      setAlertMessage({ type: 'error', text: 'Please enter your registered email address.' });
      return;
    }

    setIsLoading(true);
    setAlertMessage(null);

    try {
      await api.sendPasswordResetOtp(targetEmail);
      setResetOtpSent(true);
      startCooldown(60);
      setAlertMessage(null);
    } catch (err) {
      const msg = authErrorMessage(err);
      setAlertMessage({ type: 'error', text: msg });
    } finally {
      setIsLoading(false);
    }
  };

  const handleResetPassword = async (e) => {
    e.preventDefault();
    const targetEmail = resetEmail.trim();
    if (newPassword.length < 8) {
      setAlertMessage({ type: 'error', text: 'New password must be at least 8 characters.' });
      return;
    }

    if (newPassword !== confirmPassword) {
      setAlertMessage({ type: 'error', text: 'New password and confirmation do not match.' });
      return;
    }

    setIsLoading(true);
    setAlertMessage(null);

    try {
      await api.resetPasswordWithOtp(targetEmail, resetOtpCode.trim(), newPassword, confirmPassword);
      onResetDone(targetEmail);
    } catch (err) {
      const msg = authErrorMessage(err);
      setAlertMessage({ type: 'error', text: msg });
    } finally {
      setIsLoading(false);
    }
  };

  // Styled by ./auth/auth.css (.au scope); rendered inside SignInPage.
  const spinner = <span className="au-spin" aria-hidden="true" />;

  return (
    <div className="au-form">
      {!resetOtpSent ? (
        <form onSubmit={handleSendResetOtp} className="au-form">
          <div className="au-field">
            <label htmlFor="reset-email">Email you signed up with</label>
            <input id="reset-email" className="au-input" autoComplete="email" type="email" required autoFocus value={resetEmail} onChange={(e) => setResetEmail(e.target.value)} placeholder="you@example.com" />
          </div>
          <button type="submit" className="au-go" disabled={isLoading || !resetEmail.trim()}>{isLoading ? spinner : null}{isLoading ? 'Sending…' : 'Send reset code'}</button>
        </form>
      ) : (
        <form onSubmit={handleResetPassword} className="au-form">
          <p className="au-note">If <strong>{resetEmail}</strong> has an account, a 6-digit code is on its way. It works for 10 minutes. If you can’t see it, look in your spam folder.</p>
          <div className="au-field">
            <label htmlFor="reset-code">Reset code</label>
            <input id="reset-code" className="au-input au-code" autoComplete="one-time-code" inputMode="numeric" type="text" maxLength="6" required autoFocus
              value={resetOtpCode} onChange={(e) => setResetOtpCode(e.target.value.replace(/\D/g, ''))} />
          </div>
          <div className="au-field">
            <label htmlFor="reset-password">New password</label>
            <div className="au-pass">
              <input id="reset-password" className="au-input" autoComplete="new-password" type={showNewPassword ? 'text' : 'password'} required minLength={8} value={newPassword} onChange={(e) => setNewPassword(e.target.value)} aria-describedby="reset-password-hint" />
              <button type="button" className="au-eye" onClick={() => setShowNewPassword(!showNewPassword)} aria-label={showNewPassword ? 'Hide password' : 'Show password'}>{showNewPassword ? <EyeOff size={19} /> : <Eye size={19} />}</button>
            </div>
            <span id="reset-password-hint" className="au-hint">At least 8 characters.</span>
          </div>
          <div className="au-field">
            <label htmlFor="reset-confirm">Confirm new password</label>
            <input id="reset-confirm" className="au-input" autoComplete="new-password" type="password" required minLength={8} value={confirmPassword} onChange={(e) => setConfirmPassword(e.target.value)} />
          </div>
          <button type="submit" className="au-go" disabled={isLoading || resetOtpCode.length !== 6}>{isLoading ? spinner : null}{isLoading ? 'Saving…' : 'Set new password'}</button>
          <button type="button" className="au-link" onClick={handleSendResetOtp} disabled={isLoading || resendCooldown > 0} style={{ justifySelf: 'start' }}>{resendCooldown > 0 ? `Send a new code in ${resendCooldown}s` : 'Send a new code'}</button>
        </form>
      )}
      <p className="au-switch"><button type="button" className="au-link" onClick={onCancel}>Back to sign in</button></p>
    </div>
  );
}
