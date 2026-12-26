import React, { useEffect, useState } from 'react';
import { parentAPI } from '../../services/api';

/** This week's note, and the switch that also sends it by email. Off until the parent turns it on. */
export default function WeeklyNote({ childId, isDemo }) {
  const [note, setNote] = useState(null);
  const [failed, setFailed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    let alive = true;
    parentAPI.getWeeklyNote()
      .then((res) => alive && setNote(res.data))
      .catch(() => alive && setFailed(true));
    return () => { alive = false; };
  }, []);

  if (failed) return <section className="pr-card"><h2>This week</h2><p className="pr-quiet">We couldn’t load this week’s note. Please try again later.</p></section>;
  if (!note) return null;
  const lines = note.children?.find((c) => c.childId === childId)?.lines || [];

  const toggle = async (e) => {
    const enabled = e.target.checked;
    setBusy(true);
    setError('');
    try {
      await parentAPI.setWeeklyNoteEmail(enabled);
      setNote((prev) => ({ ...prev, emailEnabled: enabled }));
    } catch (err) {
      setError(err.response?.data?.message || 'We couldn’t save that. Please try again.');
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="pr-card" aria-labelledby="weekly-note">
      <h2 id="weekly-note">This week</h2>
      {lines.length === 0 && <p className="pr-quiet">No practice in the last 7 days. A note will show here after the next one.</p>}
      {lines.map((line) => <p key={line}>{line}</p>)}
      {!isDemo && (note.emailAvailable || note.emailEnabled) && (
        <>
          <label className="pr-check">
            <input type="checkbox" checked={note.emailEnabled} disabled={busy} onChange={toggle} />
            <span>Email me this note each week
              <span className="pr-quiet" style={{ display: 'block' }}>It includes your child’s nickname and what they practised. Weeks without practice are skipped.</span>
            </span>
          </label>
          {error && <p role="alert" className="pr-alert is-bad">{error}</p>}
        </>
      )}
    </section>
  );
}
