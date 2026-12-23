import React, { useState } from 'react';
import { Lock, LogOut } from 'lucide-react';
import { parentAPI } from '../../services/api';
import './parent.css';

export default function ParentGateModal({ parentName, parentEmail, onVerified, onSignOut }) {
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!password.trim()) {
      setError('Please enter your parent account password.');
      return;
    }
    setBusy(true);
    setError('');
    try {
      const res = await parentAPI.verifyParentExit(password);
      if (res?.data?.verified) {
        setPassword('');
        onVerified?.();
      } else {
        setError('Could not verify your password. Please try again.');
      }
    } catch (err) {
      setError(
        err.response?.data?.message
        || 'That password doesn’t match. If you signed in with Google, choose “Sign out & re-authenticate” below.'
      );
      setPassword('');
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="pr-shell" style={{ display: 'block' }}>
      <div
        className="pr-backdrop"
        role="dialog"
        aria-modal="true"
        aria-labelledby="parent-gate-title"
        aria-describedby="parent-gate-desc"
      >
        <form className="pr-modal" onSubmit={handleSubmit}>
          <div style={{ display: 'flex', alignItems: 'center', gap: 12 }}>
            <div
              className="pr-avatar"
              aria-hidden="true"
              style={{ width: 46, height: 46, borderRadius: 14, flexShrink: 0 }}
            >
              <Lock size={22} color="#b52603" />
            </div>
            <div>
              <h2 id="parent-gate-title">Grown-up check</h2>
              <span style={{ fontSize: '0.82rem', color: 'var(--muted)', fontWeight: 600 }}>
                {parentName ? `${parentName}` : 'Parent account'}
                {parentEmail ? ` · ${parentEmail}` : ''}
              </span>
            </div>
          </div>

          <p id="parent-gate-desc" style={{ margin: 0, fontSize: '0.92rem', color: 'var(--muted)', lineHeight: 1.5 }}>
            Enter your parent password to leave the learning studio and return to the Family Dashboard.
          </p>

          {error && <div role="alert" className="pr-alert is-bad">{error}</div>}

          <div className="pr-field">
            <label htmlFor="parent-gate-password">Parent password</label>
            <input
              id="parent-gate-password"
              type="password"
              autoComplete="current-password"
              required
              autoFocus
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="Enter your password"
            />
          </div>

          <p style={{ margin: 0, fontSize: '0.8rem', color: 'var(--muted)', lineHeight: 1.45 }}>
            Signed in with Google or forgot your password? Sign out and re-authenticate to confirm you’re the grown-up.
          </p>

          <div style={{ display: 'flex', flexDirection: 'column', gap: 10 }}>
            <button type="submit" className="pr-btn pr-btn-primary" disabled={busy || !password.trim()}>
              {busy ? 'Checking…' : 'Unlock Parent Dashboard'}
            </button>
            <button type="button" className="pr-btn pr-btn-ghost" disabled={busy} onClick={onSignOut}>
              <LogOut size={15} aria-hidden="true" />
              Sign out &amp; re-authenticate
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
