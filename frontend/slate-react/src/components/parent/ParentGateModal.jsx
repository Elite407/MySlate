import React, { useState } from 'react';
import { parentAPI } from '../../services/api';
import GoogleButton, { useSignInOptions } from '../auth/GoogleButton';
import './parent.css';

/** Keeps a child from wandering into the dashboard: password, or Google for parents who sign in that way. */
export default function ParentGateModal({ parentEmail, isDemo, onVerified, onSignOut }) {
  const { googleClientId } = useSignInOptions();
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const verify = async (googleIdToken = null) => {
    setBusy(true);
    setError('');
    try {
      const res = await parentAPI.verifyParentExit(password, googleIdToken);
      if (res?.data?.verified) onVerified?.();
      else setError('We couldn’t check that. Please try again.');
    } catch (err) {
      setError(err.response?.data?.message || 'That password doesn’t match. Please try again.');
      setPassword('');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="pr-shell pr-gate">
      <form className="pr-modal" role="dialog" aria-modal="true" aria-labelledby="parent-gate-title" onSubmit={(e) => { e.preventDefault(); verify(); }}>
        <h2 id="parent-gate-title">Grown-up check</h2>
        {isDemo ? (
          <p>With your own account, this is where you’d enter your password. The demo family doesn’t need one.</p>
        ) : (
          <>
            <p>Enter the password for <strong>{parentEmail || 'your account'}</strong> to go back to the dashboard.</p>
            <div className="pr-field">
              <label htmlFor="parent-gate-password">Password</label>
              <input id="parent-gate-password" type="password" autoComplete="current-password" autoFocus value={password} onChange={(e) => setPassword(e.target.value)} />
            </div>
          </>
        )}
        {error && <div role="alert" className="pr-alert is-bad">{error}</div>}
        <button type="submit" className="pr-btn pr-btn-primary" disabled={busy || (!isDemo && !password.trim())}>
          {busy ? 'Checking…' : 'Unlock Parent Dashboard'}
        </button>
        {!isDemo && googleClientId && (
          <>
            <p className="pr-quiet" style={{ textAlign: 'center' }}>or, if you sign in with Google</p>
            <GoogleButton clientId={googleClientId} onCredential={verify} />
          </>
        )}
        <button type="button" className="pr-btn pr-btn-ghost" disabled={busy} onClick={onSignOut}>Sign out</button>
      </form>
    </div>
  );
}
