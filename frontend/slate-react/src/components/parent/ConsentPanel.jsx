import React, { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { parentAPI } from '../../services/api';

/** Shown until the parent has given consent. The server refuses child profiles and sessions without it. */
export default function ConsentPanel({ consent, email, onChange }) {
  const [agreed, setAgreed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [message, setMessage] = useState('');
  const waiting = consent.status === 'PENDING';

  // The link in the email often opens in another tab, so look again when the parent comes back.
  useEffect(() => {
    if (!waiting) return undefined;
    const check = () => parentAPI.getConsent().then((res) => onChange(res.data)).catch(() => {});
    window.addEventListener('focus', check);
    return () => window.removeEventListener('focus', check);
  }, [waiting, onChange]);

  const run = async (action) => {
    setBusy(true);
    setMessage('');
    try {
      const { data } = await action();
      onChange(data);
      return data;
    } catch (err) {
      setMessage(err.response?.data?.message || 'We couldn’t do that just now. Please try again.');
      return null;
    } finally {
      setBusy(false);
    }
  };

  const recheck = async () => {
    const latest = await run(() => parentAPI.getConsent());
    if (latest?.status === 'PENDING') setMessage('We haven’t seen your confirmation yet. Please open the link in the email first.');
  };

  if (waiting) {
    return (
      <section className="pr-card pr-consent" aria-labelledby="consent-title">
        <h2 id="consent-title">Check your email</h2>
        <p>We sent a link to <strong>{email}</strong>. Open it and confirm, and you can add your child. It works for 48 hours.</p>
        {message && <p role="status" className="pr-alert">{message}</p>}
        <div className="pr-actions">
          <button type="button" className="pr-btn pr-btn-primary" disabled={busy} onClick={recheck}>I’ve confirmed it</button>
          <button type="button" className="pr-btn pr-btn-ghost" disabled={busy} onClick={() => run(() => parentAPI.giveConsent(consent.policyVersion))}>Send it again</button>
        </div>
      </section>
    );
  }

  return (
    <section className="pr-card pr-consent" aria-labelledby="consent-title">
      <h2 id="consent-title">Before your child starts</h2>
      <p>We need your consent to keep a little information about them:</p>
      <ul>
        <li>a nickname, an age range and a cartoon picture</li>
        <li>their answers and which skills they’re finding easy or hard</li>
        <li>a note of any safety concern, without the words they used</li>
      </ul>
      <p>We don’t save recordings or drawings, show ads or sell information. You can download or delete everything at any time. <Link to="/privacy">Read the privacy policy</Link></p>
      <label className="pr-check">
        <input type="checkbox" checked={agreed} onChange={(e) => setAgreed(e.target.checked)} />
        I’m the parent or legal guardian, and I agree to this.
      </label>
      {consent.emailConfirmationRequired && <p className="pr-quiet">We’ll email you a link to confirm.</p>}
      {message && <p role="alert" className="pr-alert is-bad">{message}</p>}
      <div className="pr-actions">
        <button type="button" className="pr-btn pr-btn-primary" disabled={!agreed || busy} onClick={() => run(() => parentAPI.giveConsent(consent.policyVersion))}>Give consent</button>
      </div>
    </section>
  );
}
