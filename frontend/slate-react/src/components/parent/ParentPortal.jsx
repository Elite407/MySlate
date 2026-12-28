import React, { useCallback, useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  Archive,
  CreditCard,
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
import { clearSlateSession, PARENT_LOCKED_EVENT, parentAPI, saveSlateSession } from '../../services/api';
import Pip from '../Pip';
import { subjectName } from '../subjects';
import ConsentPanel from './ConsentPanel';
import ParentGateModal from './ParentGateModal';
import PlanPanel from './PlanPanel';
import { HINT_LANGUAGES } from '../slate/hintTranslations';
import WeeklyNote from './WeeklyNote';
import PrivacyPanel from './PrivacyPanel';
import './parent.css';

// Only so the check appears at once. The lock itself is on the server, which refuses every tab until it is passed.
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

const DEMO_EMAIL = 'demo.parent@myslate.example';

const ALERT_KIND = {
  CHILD_DISTRESS: 'Seemed upset',
  PERSONAL_INFO: 'Shared something private',
  UNSAFE_CONTENT: 'Used unsafe words',
  PROMPT_INJECTION: 'Tried to trick the tutor',
};
const ALERT_PLACE = { TUTOR_INPUT: 'Maths', VOICE_INPUT: 'Reading', WRITING_INPUT: 'Writing' };

const SKILL_STATUS = { STRONG: 'Feels easy now', PRACTICING_NEXT: 'Practising next', GROWING: 'Getting there' };

const TABS = [
  ['children', 'Children', Users],
  ['progress', 'Progress', TrendingUp],
  ['safety', 'Safety alerts', ShieldAlert],
  ['privacy', 'Privacy', ShieldCheck],
  ['plan', 'Family plan', CreditCard],
];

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
  const [consent, setConsent] = useState(null);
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
      const [kidsRes, safetyRes, subRes, consentRes] = await Promise.all([
        parentAPI.listChildren(),
        parentAPI.listSafetyEvents(),
        parentAPI.getSubscription(),
        parentAPI.getConsent(),
      ]);
      setConsent(consentRes.data);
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
    const lock = () => { setParentGateLocked(true); setGateLocked(true); };
    window.addEventListener('pageshow', syncGate);
    window.addEventListener(PARENT_LOCKED_EVENT, lock);
    return () => {
      window.removeEventListener('pageshow', syncGate);
      window.removeEventListener(PARENT_LOCKED_EVENT, lock);
    };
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
    if (!window.confirm(`Archive ${child.nickname}’s profile? It will be hidden, and any open session will stop. Their information is kept until you delete it under Privacy.`)) return;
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

  const isDemo = user?.email === DEMO_EMAIL;
  const needsConsent = Boolean(consent) && consent.status !== 'GRANTED';
  const selectedChild = children.find((k) => k.id === selectedChildId) || null;

  if (gateLocked) {
    return (
      <ParentGateModal
        parentEmail={user?.email}
        isDemo={isDemo}
        onVerified={() => {
          setParentGateLocked(false);
          setGateLocked(false);
        }}
        onSignOut={async () => {
          clearSlateSession();
          await logout(); // Unlock only once the session is gone, so signing out is not a way past the check.
          setParentGateLocked(false);
          navigate('/signin');
        }}
      />
    );
  }

  return (
    <div className="pr-shell">
      <aside className="pr-rail" aria-label="Parent navigation">
        <button type="button" className="brand" onClick={onNavigateHome}><img src="/slate.svg" alt="" />MySlate</button>
        <nav className="pr-nav">
          {TABS.map(([key, label, Icon]) => (
            <button key={key} type="button" className={tab === key ? 'is-on' : ''} aria-current={tab === key ? 'page' : undefined} onClick={() => setTab(key)}>
              <Icon size={18} aria-hidden="true" />
              {label}
              {key === 'safety' && safetyEvents.length > 0 && <span className="pr-badge">{safetyEvents.length}</span>}
            </button>
          ))}
        </nav>
        <div className="pr-rail-foot">
          <button type="button" onClick={async () => { await logout(); setParentGateLocked(false); onNavigateHome?.(); }}>
            <LogOut size={18} aria-hidden="true" /> Sign out
          </button>
        </div>
      </aside>

      <main className="pr-main">
        {isDemo && (
          <div className="pr-demo">
            <span>This is a shared demo family, so nothing here can be changed.</span>
            <button type="button" className="pr-btn pr-btn-ghost" onClick={async () => { await logout(); navigate('/signup'); }}>Create your own account</button>
          </div>
        )}
        <header className="pr-head">
          <div>
            <h1>{tab === 'children' ? `Hi, ${user?.name?.split(' ')[0] || 'there'}` : TABS.find(([key]) => key === tab)[1]}</h1>
            <p>
              {tab === 'children' && !needsConsent && children.length > 0 && 'Open a slate when your child is ready to practise.'}
              {tab === 'progress' && 'What feels easy now, and what comes next.'}
              {tab === 'safety' && 'When something your child typed or said worries us, it shows up here.'}
              {tab === 'privacy' && 'See, download or delete what we hold.'}
              {tab === 'plan' && 'What you’re on, and what it costs.'}
            </p>
          </div>
          {tab === 'children' && !needsConsent && !isDemo && children.length > 0 && children.length < 4 && (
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

        {!loading && needsConsent && (tab === 'children' || tab === 'progress') && (
          <ConsentPanel consent={consent} email={user?.email} onChange={setConsent} />
        )}

        {!loading && tab === 'children' && !needsConsent && (
          children.length === 0 ? (
            <section className="pr-card" style={{ alignItems: 'flex-start' }}>
              <Pip mood="hello" size={96} />
              <h2>Who’s going to practise?</h2>
              <p>All we need is a nickname and an age range.</p>
              <button type="button" className="pr-btn pr-btn-primary" onClick={() => setEditingChild('new')}>
                <Plus size={16} aria-hidden="true" /> Add child
              </button>
            </section>
          ) : (
            <div className="pr-grid">
              {children.map((child) => (
                <article key={child.id} className="pr-card">
                  <div className="pr-child-top">
                    <div className="pr-avatar" aria-hidden="true">{AVATAR_EMOJI[child.avatarKey] || '🦉'}</div>
                    <div>
                      <h3>{child.nickname}</h3>
                      <span className="pr-quiet">
                        Ages {child.ageBand.replace('-', '–')}, {child.dailyGoalMinutes} minutes a day
                        {child.hasPin && <Lock size={13} role="img" aria-label="Has a PIN" style={{ display: 'inline', marginLeft: 6 }} />}
                      </span>
                    </div>
                  </div>
                  <div className="pr-actions">
                    <button type="button" className="pr-btn pr-btn-primary" disabled={busy} onClick={() => (child.hasPin ? setPinModalChild(child) : handleLaunchChild(child))}>
                      <Play size={15} aria-hidden="true" /> Open Slate
                    </button>
                    {!isDemo && (
                      <>
                        <button type="button" className="pr-btn pr-btn-ghost pr-btn-icon" aria-label={`Edit ${child.nickname}`} onClick={() => setEditingChild(child)}>
                          <Pencil size={16} aria-hidden="true" />
                        </button>
                        <button type="button" className="pr-btn pr-btn-ghost pr-btn-icon" aria-label={`Archive ${child.nickname}`} onClick={() => handleArchiveChild(child)}>
                          <Archive size={16} aria-hidden="true" />
                        </button>
                      </>
                    )}
                  </div>
                </article>
              ))}
            </div>
          )
        )}

        {!loading && tab === 'progress' && !needsConsent && (
          <>
            {children.length > 1 && (
              <div className="pr-actions" role="group" aria-label="Choose a child">
                {children.map((c) => (
                  <button key={c.id} type="button" aria-pressed={selectedChildId === c.id} className={`pr-btn ${selectedChildId === c.id ? 'pr-btn-primary' : 'pr-btn-ghost'}`} onClick={() => setSelectedChildId(c.id)}>
                    <span aria-hidden="true">{AVATAR_EMOJI[c.avatarKey] || '🦉'}</span> {c.nickname}
                  </button>
                ))}
              </div>
            )}
            {!selectedChild && <p className="pr-card">Add a child first, and their progress will show here.</p>}
            {selectedChild && <WeeklyNote childId={selectedChild.id} isDemo={isDemo} />}
            {selectedChild && mastery?.courses?.map((course) => <SubjectProgress key={course.courseId} course={course} name={selectedChild.nickname} />)}
            {selectedChild && mastery && (
              <div className="pr-card pr-card-row">
                <span>Was this easy to understand?</span>
                <div className="pr-actions">
                  {[[true, 'yes', 'Yes, clear'], [false, 'no', 'Not really']].map(([value, key, label]) => (
                    <button key={key} type="button" aria-pressed={digestFeedback[selectedChild.id] === key} className={`pr-btn ${digestFeedback[selectedChild.id] === key ? 'pr-btn-primary' : 'pr-btn-ghost'}`} onClick={() => handleDigestCheck(value)}>{label}</button>
                  ))}
                </div>
              </div>
            )}
          </>
        )}

        {!loading && tab === 'safety' && (
          safetyEvents.length === 0 ? (
            <section className="pr-card pr-card-row" style={{ justifyContent: 'flex-start' }}>
              <Pip mood="rest" size={84} />
              <div><h2>All clear</h2><p className="pr-quiet">There’s nothing you need to look at.</p></div>
            </section>
          ) : safetyEvents.map((ev) => (
            <article key={ev.id} className="pr-card">
              <div className="pr-pills">
                <span className={`pr-pill ${ev.category === 'CHILD_DISTRESS' ? 'pr-pill-warn' : ''}`}>{ALERT_KIND[ev.category] || 'Safety note'}</span>
                <span className="pr-pill">{ev.childNickname}{ALERT_PLACE[ev.source] ? `, in ${ALERT_PLACE[ev.source]}` : ''}</span>
              </div>
              <p>{ev.guidance}</p>
              <div className="pr-actions">
                <button type="button" className="pr-btn pr-btn-primary" onClick={() => handleAcknowledge(ev.id)}>I’ve seen this</button>
              </div>
            </article>
          ))
        )}

        {!loading && tab === 'privacy' && (
          <PrivacyPanel
            consent={consent}
            isDemo={isDemo}
            onChanged={async (text) => { await loadAll(); setNotice({ type: 'ok', text }); }}
            onAccountDeleted={async () => { await logout(); onNavigateHome?.(); }}
          />
        )}

        {!loading && tab === 'plan' && <PlanPanel plan={subscription} isDemo={isDemo} onChange={setSubscription} />}
      </main>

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
            <div className="pr-modal-foot">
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

function SubjectProgress({ course, name }) {
  const started = course.skills.filter((sk) => sk.attempts > 0);
  const later = course.skills.filter((sk) => sk.attempts === 0);
  return (
    <article className="pr-card">
      <h2>{subjectName(course.courseTitle)}</h2>
      {started.length === 0 && <p className="pr-quiet">{name} hasn’t tried this yet.</p>}
      <div className="pr-skills">
        {started.map((sk) => (
          <div key={sk.subtopicId} className="pr-skill-row">
            <div className="pr-skill-top"><span>{sk.name}</span><span>{sk.attempts} {sk.attempts === 1 ? 'try' : 'tries'}</span></div>
            <div className={`pr-bar ${sk.status === 'STRONG' ? 'is-good' : ''}`}><i style={{ width: `${Math.max(6, sk.masteryPercent)}%` }} /></div>
            <span className="pr-quiet">{SKILL_STATUS[sk.status] || 'Just starting'}</span>
          </div>
        ))}
      </div>
      {later.length > 0 && (
        <details className="pr-more">
          <summary>Still to come ({later.length})</summary>
          <ul>{later.map((sk) => <li key={sk.subtopicId}>{sk.name}</li>)}</ul>
        </details>
      )}
    </article>
  );
}

function ChildFormModal({ initial, onClose, onSaved }) {
  const [nickname, setNickname] = useState(initial?.nickname || '');
  const [ageBand, setAgeBand] = useState(initial?.ageBand || '6-7');
  const [avatarKey, setAvatarKey] = useState(initial?.avatarKey || 'owl');
  const [dailyGoalMinutes, setDailyGoalMinutes] = useState(initial?.dailyGoalMinutes || 10);
  const [hintLanguage, setHintLanguage] = useState(initial?.hintLanguage || 'en');
  const [pin, setPin] = useState('');
  const [clearPin, setClearPin] = useState(false);
  const [error, setError] = useState('');
  const [saving, setSaving] = useState(false);

  const submit = async (e) => {
    e.preventDefault();
    setError('');
    if (!/^[A-Za-zÀ-ÿ][A-Za-zÀ-ÿ '\-]{0,23}$/.test(nickname.trim())) {
      setError('Please use letters only, up to 24.');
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
        hintLanguage,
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
        <h2 id="child-form-title">{initial ? `Edit ${initial.nickname}` : 'Add a child'}</h2>
        {error && <div role="alert" className="pr-alert is-bad">{error}</div>}

        <div className="pr-field">
          <label htmlFor="cf-nick">Nickname</label>
          <input id="cf-nick" required maxLength={24} value={nickname} onChange={(e) => setNickname(e.target.value)} placeholder="e.g. Mia" />
        </div>

        <div className="pr-field">
          <label htmlFor="cf-band">Age</label>
          <select id="cf-band" value={ageBand} onChange={(e) => setAgeBand(e.target.value)}>
            {BANDS.map((b) => <option key={b.code} value={b.code}>{b.label}</option>)}
          </select>
        </div>

        <div className="pr-field">
          <label htmlFor="cf-language">Hints</label>
          <select id="cf-language" value={hintLanguage} onChange={(e) => setHintLanguage(e.target.value)}>
            <option value="en">English</option>
            {Object.entries(HINT_LANGUAGES).map(([code, { name }]) => <option key={code} value={code}>English and {name}</option>)}
          </select>
          {hintLanguage !== 'en' && <span className="pr-quiet">Questions stay in English. Hints are read aloud too if this device has the voice.</span>}
        </div>

        <div className="pr-field">
          <span id="cf-buddy" style={{ fontWeight: 700 }}>Picture</span>
          <div className="pr-avatar-grid" role="group" aria-labelledby="cf-buddy">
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
          <label htmlFor="cf-goal">Daily goal: {dailyGoalMinutes} minutes</label>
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
          <label htmlFor="cf-pin">{initial?.hasPin ? 'New 4-digit PIN (optional)' : '4-digit PIN (optional)'}</label>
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

        <div className="pr-modal-foot">
          <button type="button" className="pr-btn pr-btn-ghost" onClick={onClose}>Cancel</button>
          <button type="submit" className="pr-btn pr-btn-primary" disabled={saving}>
            {saving ? 'Saving…' : initial ? 'Save changes' : 'Create profile'}
          </button>
        </div>
      </form>
    </div>
  );
}
