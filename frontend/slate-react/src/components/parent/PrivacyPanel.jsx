import React, { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { Download, Trash2 } from 'lucide-react';
import { parentAPI } from '../../services/api';

const problem = (err) => err.response?.data?.message || 'We couldn’t do that just now. Please try again.';

/** Download, permanent deletion, withdrawing consent and closing the account. */
export default function PrivacyPanel({ consent, isDemo, onChanged, onAccountDeleted }) {
  const [children, setChildren] = useState([]);
  const [asking, setAsking] = useState(null); // { title, text, action }
  const [error, setError] = useState('');

  const load = useCallback(() => parentAPI.listStoredChildren()
    .then((res) => setChildren(res.data)).catch((err) => setError(problem(err))), []);
  useEffect(() => { load(); }, [load]);

  const download = async (child) => {
    setError('');
    try {
      const { data } = await parentAPI.exportChild(child.id);
      const url = URL.createObjectURL(new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' }));
      const link = Object.assign(document.createElement('a'), { href: url, download: `myslate-${child.nickname}.json` });
      link.click();
      URL.revokeObjectURL(url);
    } catch (err) {
      setError(problem(err));
    }
  };

  const finish = async (message) => {
    setAsking(null);
    await load();
    onChanged(message);
  };

  return (
    <>
      {error && <p role="alert" className="pr-alert is-bad">{error}</p>}
      <section className="pr-card">
        <h2>Your children’s information</h2>
        {children.length === 0 && <p className="pr-quiet">We aren’t holding information about any children.</p>}
        {children.map((child) => (
          <div key={child.id} className="pr-line">
            <strong>{child.nickname}{!child.active && <span className="pr-quiet"> (archived)</span>}</strong>
            <span className="pr-actions">
              <button type="button" className="pr-btn pr-btn-soft" onClick={() => download(child)}><Download size={16} aria-hidden="true" /> Download</button>
              {!isDemo && (
                <button type="button" className="pr-btn pr-btn-danger" onClick={() => setAsking({
                  title: `Delete ${child.nickname}’s information?`,
                  text: `Their profile, progress and alerts will be permanently deleted. This can’t be undone.`,
                  action: async (word) => { await parentAPI.deleteChildData(child.id, word); await finish(`${child.nickname}’s information was permanently deleted.`); },
                })}><Trash2 size={16} aria-hidden="true" /> Delete</button>
              )}
            </span>
          </div>
        ))}
      </section>

      <section className="pr-card">
        <h2>Your consent and account</h2>
        <p>{consent?.status === 'GRANTED'
          ? `You gave consent on ${new Date(consent.grantedAt).toLocaleDateString(undefined, { day: 'numeric', month: 'long', year: 'numeric' })}.`
          : 'You haven’t given consent, so children can’t use MySlate.'}{' '}<Link to="/privacy">Privacy policy</Link> · <Link to="/terms">Terms</Link></p>
        {!isDemo && (
          <div className="pr-actions">
            {consent?.status === 'GRANTED' && (
              <button type="button" className="pr-btn pr-btn-ghost" onClick={() => setAsking({
                title: 'Withdraw your consent?',
                text: 'Every child on this account, and everything we hold about them, will be permanently deleted. This can’t be undone. Your own account stays open.',
                action: async (word) => { await parentAPI.withdrawConsent(word); await finish('Your consent is withdrawn and your children’s information is deleted.'); },
              })}>Withdraw consent</button>
            )}
            <button type="button" className="pr-btn pr-btn-danger" onClick={() => setAsking({
              title: 'Delete your account?',
              text: 'Your account and everything about your children will be permanently deleted. This can’t be undone.',
              action: async (word) => { await parentAPI.deleteAccount(word); await onAccountDeleted(); },
            })}>Delete my account</button>
          </div>
        )}
      </section>

      {asking && <ConfirmDelete {...asking} onCancel={() => setAsking(null)} />}
    </>
  );
}

function ConfirmDelete({ title, text, action, onCancel }) {
  const [word, setWord] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      await action(word);
    } catch (err) {
      setError(problem(err));
      setBusy(false);
    }
  };

  return (
    <div className="pr-backdrop" role="dialog" aria-modal="true" aria-labelledby="confirm-title">
      <form className="pr-modal" onSubmit={submit}>
        <h2 id="confirm-title">{title}</h2>
        <p>{text}</p>
        {error && <p role="alert" className="pr-alert is-bad">{error}</p>}
        <div className="pr-field">
          <label htmlFor="confirm-word">Type DELETE to confirm</label>
          <input id="confirm-word" autoFocus autoComplete="off" value={word} onChange={(e) => setWord(e.target.value)} />
        </div>
        <div className="pr-modal-foot">
          <button type="button" className="pr-btn pr-btn-ghost" onClick={onCancel}>Keep everything</button>
          <button type="submit" className="pr-btn pr-btn-danger" disabled={busy || word !== 'DELETE'}>{busy ? 'Deleting…' : 'Delete permanently'}</button>
        </div>
      </form>
    </div>
  );
}
