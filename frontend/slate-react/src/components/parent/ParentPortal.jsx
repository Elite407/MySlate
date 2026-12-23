import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Archive,
  CheckCircle2,
  CreditCard,
  Home,
  Lock,
  LogOut,
  Pencil,
  Play,
  Plus,
  ShieldAlert,
  ShieldCheck,
  TrendingUp,
  Users,
} from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { clearSlateSession, parentAPI, saveSlateSession } from '../../services/api';
import ParentGateModal from './ParentGateModal';
import './parent.css';

const PARENT_GATE_LOCK_KEY = 'olp_parent_gate_locked';

function isParentGateLocked() {
  try {
    return sessionStorage.getItem(PARENT_GATE_LOCK_KEY) === '1';
  } catch {
    return false;
  }
}

function setParentGateLocked(locked) {
  try {
    if (locked) sessionStorage.setItem(PARENT_GATE_LOCK_KEY, '1');
    else sessionStorage.removeItem(PARENT_GATE_LOCK_KEY);
  } catch {
    // Ignore storage errors in restricted contexts.
  }
}

const AVATAR_EMOJI = {
  owl: '🦉',
  fox: '🦊',
  panda: '🐼',
  rocket: '🚀',
  star: '⭐',
  turtle: '🐢',
  whale: '🐳',
  dino: '🦕',
};

const AVATAR_KEYS = Object.keys(AVATAR_EMOJI);
const BANDS = [
  { code: '4-5', label: 'Ages 4–5' },
  { code: '6-7', label: 'Ages 6–7' },
  { code: '8-9', label: 'Ages 8–9' },
];

export default function ParentPortal({ onNavigateHome }) {
  const { user, logout } = useAuth();
  const navigate = useNavigate();

  const [tab, setTab] = useState('children');
  const [gateLocked, setGateLocked] = useState(() => isParentGateLocked());
  const [children, setChildren] = useState([]);
  const [safetyEvents, setSafetyEvents] = useState([]);
  const [subscription, setSubscription] = useState(null);
  const [selectedChildId, setSelectedChildId] = useState(null);
  const [mastery, setMastery] = useState(null);
  const [digestFeedback, setDigestFeedback] = useState({});
  const [loading, setLoading] = useState(true);
  const [notice, setNotice] = useState(null);

  const [editingChild, setEditingChild] = useState(null); // null | 'new' | child obj
  const [pinModalChild, setPinModalChild] = useState(null);
  const [pinInput, setPinInput] = useState('');
  const [busy, setBusy] = useState(false);

  const loadAll = useCallback(async () => {
    setLoading(true);
    try {
      const [kidsRes, safetyRes, subRes] = await Promise.all([
        parentAPI.listChildren(),
        parentAPI.listSafetyEvents(),
        parentAPI.getSubscription(),
      ]);
      const kids = Array.isArray(kidsRes.data) ? kidsRes.data : [];
      setChildren(kids);
      setSafetyEvents(Array.isArray(safetyRes.data) ? safetyRes.data : []);
      setSubscription(subRes.data || null);
      setSelectedChildId((prev) => (prev && kids.some((k) => k.id === prev) ? prev : kids[0]?.id || null));
    } catch (err) {
      setNotice({ type: 'bad', text: err.response?.data?.message || 'Could not load your family dashboard.' });
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    const syncGate = () => setGateLocked(isParentGateLocked());
    window.addEventListener('pageshow', syncGate);
    return () => window.removeEventListener('pageshow', syncGate);
  }, []);

  useEffect(() => {
    if (!gateLocked) loadAll();
  }, [gateLocked, loadAll]);

  useEffect(() => {
    if (gateLocked || !selectedChildId) { setMastery(null); return; }
    let alive = true;
    parentAPI.getChildMastery(selectedChildId)
      .then((res) => alive && setMastery(res.data))
      .catch(() => alive && setMastery(null));
    return () => { alive = false; };
  }, [gateLocked, selectedChildId]);

  useEffect(() => {
    if (gateLocked || tab !== 'progress' || !selectedChildId) return;
    parentAPI.recordDigestOpen?.(selectedChildId).catch(() => {
      // Telemetry is best-effort and must never interrupt the parent dashboard.
    });
  }, [gateLocked, tab, selectedChildId]);

  const handleDigestCheck = async (understood) => {
    if (!selectedChildId) return;
    try {
      await parentAPI.recordDigestOpen?.(selectedChildId, understood);
      setDigestFeedback((prev) => ({ ...prev, [selectedChildId]: understood ? 'yes' : 'no' }));
    } catch {
      // Ignore telemetry failures cleanly.
    }
  };

  const handleLaunchChild = async (child, pin = null) => {
    setBusy(true);
    setNotice(null);
    try {
      const res = await parentAPI.startChildSession(child.id, pin);
      saveSlateSession(res.data.token, res.data.child);
      setParentGateLocked(true);
      setGateLocked(true);
      setPinModalChild(null);
      setPinInput('');
      navigate('/slate');
    } catch (err) {
      setNotice({
        type: 'bad',
        text: err.response?.data?.message || 'Could not start the learning studio. Please check the PIN.',
      });
    } finally {
      setBusy(false);
    }
  };

  const handleArchiveChild = async (child) => {
    if (!window.confirm(`Archive ${child.nickname}'s profile? Their active learning session will stop.`)) return;
    try {
      await parentAPI.archiveChild(child.id);
      setNotice({ type: 'ok', text: `${child.nickname}'s profile was archived.` });
      await loadAll();
    } catch (err) {
      setNotice({ type: 'bad', text: err.response?.data?.message || 'Could not archive profile.' });
    }
  };

  const handleAcknowledge = async (eventId) => {
    try {
      await parentAPI.acknowledgeSafetyEvent(eventId);
      setSafetyEvents((prev) => prev.filter((e) => e.id !== eventId));
      setNotice({ type: 'ok', text: 'Safety alert acknowledged.' });
    } catch (err) {
      setNotice({ type: 'bad', text: err.response?.data?.message || 'Could not acknowledge alert.' });
    }
  };

  const selectedChild = children.find((k) => k.id === selectedChildId) || null;

  if (gateLocked) {
    return (
      <ParentGateModal
        parentName={user?.name}
        parentEmail={user?.email}
        onVerified={() => {
          setParentGateLocked(false);
          setGateLocked(false);
        }}
        onSignOut={() => {
          setParentGateLocked(false);
          clearSlateSession();
          logout();
          navigate('/signin');
        }}
      />
    );
  }

  return (
    <div className="pr-shell">
      <aside className="pr-rail" aria-label="Parent navigation">
        <div className="pr-brand">
          <span className="pr-mark" aria-hidden="true">M</span>
          <span>MySlate Family</span>
        </div>

        <nav className="pr-nav">
          <button type="button" className={tab === 'children' ? 'is-on' : ''} onClick={() => setTab('children')}>
            <Users size={18} aria-hidden="true" />
            Children
          </button>
          <button type="button" className={tab === 'progress' ? 'is-on' : ''} onClick={() => setTab('progress')}>
            <TrendingUp size={18} aria-hidden="true" />
            Progress
          </button>
          <button type="button" className={tab === 'safety' ? 'is-on' : ''} onClick={() => setTab('safety')}>
            <ShieldAlert size={18} aria-hidden="true" />
            Safety alerts
            {safetyEvents.length > 0 && <span className="pr-badge">{safetyEvents.length}</span>}
          </button>
          <button type="button" className={tab === 'plan' ? 'is-on' : ''} onClick={() => setTab('plan')}>
            <CreditCard size={18} aria-hidden="true" />
            Family plan
          </button>
        </nav>

        <div className="pr-rail-foot">
          <button type="button" className="pr-btn pr-btn-ghost" onClick={onNavigateHome}>
            <Home size={16} aria-hidden="true" /> Home
          </button>
          <button type="button" className="pr-btn pr-btn-ghost" onClick={() => { setParentGateLocked(false); logout(); onNavigateHome?.(); }}>
            <LogOut size={16} aria-hidden="true" /> Sign out
          </button>
        </div>
      </aside>

      <main className="pr-main">
        <header className="pr-head">
          <div>
            <h1>
              {tab === 'children' && `Hi, ${user?.name?.split(' ')[0] || 'Parent'}`}
              {tab === 'progress' && 'Learning progress'}
              {tab === 'safety' && 'Child-safety alerts'}
              {tab === 'plan' && 'Family plan & privacy'}
            </h1>
            <p>
              {tab === 'children' && 'Zero-PII learner profiles. Launch the distraction-free studio whenever your child is ready.'}
              {tab === 'progress' && 'Plain-language summary of what feels strong and what MySlate is practicing next.'}
              {tab === 'safety' && 'Distress pauses and privacy checks appear here — never your child’s raw words.'}
              {tab === 'plan' && 'Transparent household status and built-in COPPA safeguards.'}
            </p>
          </div>
          {tab === 'children' && children.length < 4 && (
            <button type="button" className="pr-btn pr-btn-primary" onClick={() => setEditingChild('new')}>
              <Plus size={16} aria-hidden="true" /> Add child
            </button>
          )}
        </header>

        {notice && (
          <div role={notice.type === 'bad' ? 'alert' : 'status'} className={`pr-alert ${notice.type === 'ok' ? 'is-ok' : notice.type === 'bad' ? 'is-bad' : ''}`}>
            {notice.text}
          </div>
        )}

        {loading && <p>Loading your family space…</p>}

        {!loading && tab === 'children' && (
          children.length === 0 ? (
            <section className="pr-card" style={{ alignItems: 'flex-start', padding: 28 }}>
              <h2 style={{ margin: 0 }}>Create your first learner profile</h2>
              <p style={{ margin: 0, color: 'var(--muted)' }}>
                Use a first name or nickname only (letters only — no email, birthdate, or phone number required).
              </p>
              <button type="button" className="pr-btn pr-btn-primary" onClick={() => setEditingChild('new')}>
                <Plus size={16} aria-hidden="true" /> Add child profile
              </button>
            </section>
          ) : (
            <div className="pr-grid">
              {children.map((child) => (
                <article key={child.id} className="pr-card">
                  <div className="pr-child-top">
                    <div className="pr-avatar" aria-hidden="true">{AVATAR_EMOJI[child.avatarKey] || '🦉'}</div>
                    <div className="pr-child-meta">
                      <h3>{child.nickname}</h3>
                      <span>Ages {child.ageBand} · {child.dailyGoalMinutes} min/day</span>
                    </div>
                  </div>
                  <div className="pr-pills">
                    <span className={`pr-pill ${child.hasPin ? 'pr-pill-good' : ''}`}>
                      <Lock size={11} style={{ display: 'inline', marginRight: 4 }} />
                      {child.hasPin ? 'PIN enabled' : 'No PIN'}
                    </span>
                    <span className="pr-pill pr-pill-coral">Leaderboards off</span>
                  </div>
                  <div className="pr-actions">
                    <button
                      type="button"
                      className="pr-btn pr-btn-primary"
                      disabled={busy}
                      onClick={() => (child.hasPin ? setPinModalChild(child) : handleLaunchChild(child))}
                    >
                      <Play size={15} aria-hidden="true" /> Open Slate
                    </button>
                    <button type="button" className="pr-btn pr-btn-soft" onClick={() => { setSelectedChildId(child.id); setTab('progress'); }}>
                      Progress
                    </button>
                    <button type="button" className="pr-btn pr-btn-ghost" aria-label={`Edit ${child.nickname}`} onClick={() => setEditingChild(child)}>
                      <Pencil size={15} aria-hidden="true" />
                    </button>
                    <button type="button" className="pr-btn pr-btn-danger" aria-label={`Archive ${child.nickname}`} onClick={() => handleArchiveChild(child)}>
                      <Archive size={15} aria-hidden="true" />
                    </button>
                  </div>
                </article>
              ))}
            </div>
          )
        )}

        {!loading && tab === 'progress' && (
          <section style={{ display: 'flex', flexDirection: 'column', gap: 18 }}>
            {children.length > 1 && (
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8 }}>
                {children.map((c) => (
                  <button
                    key={c.id}
                    type="button"
                    className={`pr-btn ${selectedChildId === c.id ? 'pr-btn-primary' : 'pr-btn-soft'}`}
                    onClick={() => setSelectedChildId(c.id)}
                  >
                    {AVATAR_EMOJI[c.avatarKey] || '🦉'} {c.nickname}
                  </button>
                ))}
              </div>
            )}

            {!selectedChild && <div className="pr-card">Add a child profile first to track mastery.</div>}

            {selectedChild && (
              <div className="pr-card" style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap', padding: '14px 18px' }}>
                <span style={{ fontSize: '0.88rem', fontWeight: 600, color: 'var(--muted)' }}>
                  Was this progress summary clear and easy to follow?
                </span>
                <div style={{ display: 'flex', gap: 8 }}>
                  <button
                    type="button"
                    className={`pr-btn ${digestFeedback[selectedChild.id] === 'yes' ? 'pr-btn-primary' : 'pr-btn-soft'}`}
                    onClick={() => handleDigestCheck(true)}
                  >
                    Yes, clear
                  </button>
                  <button
                    type="button"
                    className={`pr-btn ${digestFeedback[selectedChild.id] === 'no' ? 'pr-btn-primary' : 'pr-btn-ghost'}`}
                    onClick={() => handleDigestCheck(false)}
                  >
                    Needs detail
                  </button>
                </div>
              </div>
            )}

            {selectedChild && mastery?.courses?.length > 0 && mastery.courses.map((course) => (
              <article key={course.courseId} className="pr-card">
                <div style={{ display: 'flex', justifyContent: 'space-between', flexWrap: 'wrap', gap: 8 }}>
                  <h2 style={{ margin: 0, fontSize: '1.2rem' }}>{course.courseTitle}</h2>
                  <span className="pr-pill">Band {mastery.ageBand}</span>
                </div>

                <div className="pr-pills">
                  {course.strengths.map((s) => (
                    <span key={s} className="pr-pill pr-pill-good">{s}</span>
                  ))}
                  {course.focusGaps.map((g) => (
                    <span key={g} className="pr-pill pr-pill-warn">{g}</span>
                  ))}
                  {course.strengths.length === 0 && course.focusGaps.length === 0 && (
                    <span className="pr-pill">No completed practice items yet — launch Slate to start!</span>
                  )}
                </div>

                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fill, minmax(220px, 1fr))', gap: 10 }}>
                  {course.skills.map((sk) => (
                    <div key={sk.subtopicId} className="pr-skill-row">
                      <div className="pr-skill-top">
                        <span>{sk.name}</span>
                        <span style={{ color: 'var(--muted)', fontSize: '0.8rem' }}>{sk.attempts} tries</span>
                      </div>
                      <div className={`pr-bar ${sk.status === 'STRONG' ? 'is-good' : ''}`}>
                        <i style={{ width: `${Math.max(6, sk.masteryPercent)}%` }} />
                      </div>
                      <span style={{ fontSize: '0.74rem', color: 'var(--muted)', fontWeight: 600 }}>
                        Band {sk.band} · {sk.status === 'STRONG' ? 'Strong grasp' : sk.status === 'PRACTICING_NEXT' ? 'Practicing next' : sk.status === 'GROWING' ? 'Building confidence' : 'Ready to explore'}
                      </span>
                    </div>
                  ))}
                </div>
              </article>
            ))}
          </section>
        )}

        {!loading && tab === 'safety' && (
          safetyEvents.length === 0 ? (
            <div className="pr-card" style={{ flexDirection: 'row', alignItems: 'center', gap: 14 }}>
              <CheckCircle2 size={28} color="#10b981" aria-hidden="true" />
              <div>
                <h3 style={{ margin: 0 }}>All clear</h3>
                <p style={{ margin: '4px 0 0', color: 'var(--muted)', fontSize: '0.9rem' }}>
                  No unacknowledged distress or privacy alerts for your family.
                </p>
              </div>
            </div>
          ) : (
            <div style={{ display: 'flex', flexDirection: 'column', gap: 12 }}>
              {safetyEvents.map((ev) => (
                <article key={ev.id} className="pr-card" style={{ flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', flexWrap: 'wrap' }}>
                  <div style={{ maxWidth: 560 }}>
                    <div className="pr-pills" style={{ marginBottom: 8 }}>
                      <span className="pr-pill pr-pill-coral">{ev.category}</span>
                      <span className="pr-pill">{ev.childNickname}</span>
                      <span className="pr-pill">{ev.source}</span>
                    </div>
                    <p style={{ margin: 0, fontWeight: 600, fontSize: '0.95rem' }}>{ev.guidance}</p>
                  </div>
                  <button type="button" className="pr-btn pr-btn-primary" onClick={() => handleAcknowledge(ev.id)}>
                    Acknowledge
                  </button>
                </article>
              ))}
            </div>
          )
        )}

        {!loading && tab === 'plan' && (
          <div className="pr-grid">
            <article className="pr-card">
              <div className="pr-pills">
                <span className="pr-pill pr-pill-good">{subscription?.status || 'PILOT'}</span>
                <span className="pr-pill">{subscription?.planCode || 'FAMILY_FREE_PILOT'}</span>
              </div>
              <h2 style={{ margin: 0 }}>
                {subscription?.hasSubscription
                  ? `${subscription.currency} ${subscription.priceAmount} / month`
                  : 'Free Early Family Pilot'}
              </h2>
              <p style={{ margin: 0, color: 'var(--muted)', fontSize: '0.92rem' }}>
                Supports up to {subscription?.maxChildren || 4} zero-PII child profiles with adaptive remediation, parent mastery digests, and safety alerts.
              </p>
            </article>

            <article className="pr-card">
              <ShieldCheck size={28} color="#10b981" aria-hidden="true" />
              <h3 style={{ margin: 0 }}>COPPA Safeguards Active</h3>
              <ul style={{ margin: 0, paddingLeft: 18, color: 'var(--muted)', fontSize: '0.9rem', lineHeight: 1.6 }}>
                <li>Nicknames only (letters, spaces, hyphens, apostrophes)</li>
                <li>Age band stored instead of birthdate</li>
                <li>Child tokens restricted strictly to <code>/api/slate/**</code></li>
                <li>Leaderboards and external ads permanently disabled</li>
              </ul>
            </article>
          </div>
        )}
      </main>

      <aside className="pr-aside" aria-label="Family snapshot">
        <div className="pr-aside-card">
          <h3>Active learners</h3>
          <div className="pr-stat">{children.length} <span style={{ fontSize: '0.9rem', color: 'var(--muted)', fontWeight: 600 }}>/ 4</span></div>
          <span style={{ fontSize: '0.82rem', color: 'var(--muted)' }}>
            Daily goals tailored to ages 4–5, 6–7, and 8–9.
          </span>
        </div>

        <div className="pr-aside-card">
          <h3>Safety alerts</h3>
          <div className="pr-stat" style={{ color: safetyEvents.length ? 'var(--coral-dark)' : '#059669' }}>
            {safetyEvents.length}
          </div>
          <span style={{ fontSize: '0.82rem', color: 'var(--muted)' }}>
            {safetyEvents.length ? 'Review in Safety alerts tab.' : 'Everything looks calm today.'}
          </span>
        </div>

        <div className="pr-aside-card">
          <h3>Family plan</h3>
          <strong style={{ fontSize: '1rem' }}>{subscription?.status || 'PILOT'}</strong>
          <span style={{ fontSize: '0.82rem', color: 'var(--muted)' }}>
            Zero-PII storage · No ads · No leaderboards
          </span>
        </div>
      </aside>

      {editingChild && (
        <ChildFormModal
          initial={editingChild === 'new' ? null : editingChild}
          onClose={() => setEditingChild(null)}
          onSaved={async (msg) => {
            setEditingChild(null);
            setNotice({ type: 'ok', text: msg });
            await loadAll();
          }}
        />
      )}

      {pinModalChild && (
        <div className="pr-backdrop" role="dialog" aria-modal="true" aria-labelledby="pin-title">
          <form
            className="pr-modal"
            onSubmit={(e) => {
              e.preventDefault();
              handleLaunchChild(pinModalChild, pinInput);
            }}
          >
            <h2 id="pin-title">Enter {pinModalChild.nickname}’s 4-digit PIN</h2>
            <div className="pr-field">
              <label htmlFor="child-pin-input">PIN</label>
              <input
                id="child-pin-input"
                type="password"
                inputMode="numeric"
                pattern="\d{4}"
                maxLength={4}
                required
                autoFocus
                value={pinInput}
                onChange={(e) => setPinInput(e.target.value.replace(/\D/g, '').slice(0, 4))}
                placeholder="••••"
              />
            </div>
            <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
              <button type="button" className="pr-btn pr-btn-ghost" onClick={() => { setPinModalChild(null); setPinInput(''); }}>
                Cancel
              </button>
              <button type="submit" className="pr-btn pr-btn-primary" disabled={busy || pinInput.length !== 4}>
                {busy ? 'Opening…' : 'Open Slate'}
              </button>
            </div>
          </form>
        </div>
      )}
    </div>
  );
}

function ChildFormModal({ initial, onClose, onSaved }) {
  const [nickname, setNickname] = useState(initial?.nickname || '');
  const [ageBand, setAgeBand] = useState(initial?.ageBand || '6-7');
  const [avatarKey, setAvatarKey] = useState(initial?.avatarKey || 'owl');
  const [dailyGoalMinutes, setDailyGoalMinutes] = useState(initial?.dailyGoalMinutes || 10);
  const [pin, setPin] = useState('');
  const [clearPin, setClearPin] = useState(false);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setError('');
    if (!/^[A-Za-zÀ-ÿ][A-Za-zÀ-ÿ '\-]{0,23}$/.test(nickname.trim())) {
      setError('Use letters only (1–24 characters) — no numbers, emails, or links.');
      return;
    }
    if (pin && !/^\d{4}$/.test(pin)) {
      setError('PIN must be exactly 4 digits.');
      return;
    }
    setSaving(true);
    try {
      const payload = {
        nickname: nickname.trim(),
        ageBand,
        avatarKey,
        dailyGoalMinutes: Number(dailyGoalMinutes),
        ...(clearPin ? { clearPin: true } : pin ? { pin } : {}),
      };
      if (initial) {
        await parentAPI.updateChild(initial.id, payload);
        onSaved(`${payload.nickname}'s profile updated.`);
      } else {
        await parentAPI.createChild(payload);
        onSaved(`${payload.nickname}'s profile created.`);
      }
    } catch (err) {
      setError(err.response?.data?.message || 'Could not save child profile.');
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="pr-backdrop" role="dialog" aria-modal="true" aria-labelledby="child-form-title">
      <form className="pr-modal" onSubmit={submit}>
        <h2 id="child-form-title">{initial ? `Edit ${initial.nickname}` : 'Add child profile'}</h2>
        {error && <div role="alert" className="pr-alert is-bad">{error}</div>}

        <div className="pr-field">
          <label htmlFor="cf-nick">Nickname (letters only)</label>
          <input id="cf-nick" required maxLength={24} value={nickname} onChange={(e) => setNickname(e.target.value)} placeholder="e.g. Mia" />
        </div>

        <div className="pr-field">
          <label htmlFor="cf-band">Age band</label>
          <select id="cf-band" value={ageBand} onChange={(e) => setAgeBand(e.target.value)}>
            {BANDS.map((b) => <option key={b.code} value={b.code}>{b.label}</option>)}
          </select>
        </div>

        <div className="pr-field">
          <label>Pick a buddy</label>
          <div className="pr-avatar-grid">
            {AVATAR_KEYS.map((k) => (
              <button
                key={k}
                type="button"
                className={`pr-avatar-pick ${avatarKey === k ? 'is-on' : ''}`}
                aria-label={k}
                onClick={() => setAvatarKey(k)}
              >
                {AVATAR_EMOJI[k]}
              </button>
            ))}
          </div>
        </div>

        <div className="pr-field">
          <label htmlFor="cf-goal">Daily goal (minutes: {dailyGoalMinutes})</label>
          <input
            id="cf-goal"
            type="range"
            min={5}
            max={30}
            step={5}
            value={dailyGoalMinutes}
            onChange={(e) => setDailyGoalMinutes(Number(e.target.value))}
          />
        </div>

        <div className="pr-field">
          <label htmlFor="cf-pin">{initial?.hasPin ? 'New 4-digit PIN (optional)' : 'Optional 4-digit PIN'}</label>
          <input
            id="cf-pin"
            type="password"
            inputMode="numeric"
            maxLength={4}
            disabled={clearPin}
            value={pin}
            onChange={(e) => setPin(e.target.value.replace(/\D/g, '').slice(0, 4))}
            placeholder="••••"
          />
          {initial?.hasPin && (
            <label style={{ fontWeight: 500, fontSize: '0.82rem', display: 'flex', gap: 6, alignItems: 'center' }}>
              <input type="checkbox" checked={clearPin} onChange={(e) => { setClearPin(e.target.checked); setPin(''); }} />
              Remove existing PIN
            </label>
          )}
        </div>

        <div style={{ display: 'flex', justifyContent: 'flex-end', gap: 10 }}>
          <button type="button" className="pr-btn pr-btn-ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="pr-btn pr-btn-primary" disabled={saving}>
            {saving ? 'Saving…' : initial ? 'Save changes' : 'Create profile'}
          </button>
        </div>
      </form>
    </div>
  );
}
