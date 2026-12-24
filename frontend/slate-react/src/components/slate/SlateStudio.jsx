import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  ArrowRight,
  Award,
  CheckCircle2,
  Heart,
  LogOut,
  Mic,
  PenTool,
  Sparkles,
  Star,
  Sun,
  Volume2,
  VolumeX,
} from 'lucide-react';
import { clearSlateSession, getSlateSession, slateAPI } from '../../services/api';
import BaseTenBlocks from './BaseTenBlocks';
import NumberLineSlider from './NumberLineSlider';
import RegroupingCard, { parseArithmeticExpression } from './RegroupingCard';
import { canSpeak, isAutoReadOn, setAutoReadOn, speakText, stopSpeaking, toSpokenMath } from './speech';
import './slate.css';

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

const STICKERS = [
  { key: 'sunbeam', emoji: '🌞', label: 'Sunny Start' },
  { key: 'rocket', emoji: '🚀', label: 'Number Explorer' },
  { key: 'blocks', emoji: '🧱', label: 'Block Builder' },
  { key: 'owl', emoji: '🦉', label: 'Wise Thinker' },
  { key: 'rainbow', emoji: '🌈', label: 'Keep Going Star' },
  { key: 'trophy', emoji: '🏅', label: 'Calm Finisher' },
];

// Reading and writing have their own cards and screens, so they are not also listed as quiz courses.
const STUDIO_CATEGORIES = ['K-3 Reading', 'K-3 Writing'];

const PRAISE = 'Awesome thinking! You got it!';
const RETRY = 'Nice try! Let’s look at one tiny step together.';
const PROBE_RIGHT = 'Ooh, nice catch! That was just a quick slip!';
const PROBE_WRONG = 'Great clue! Now I know just how to help next.';

const NO_REWARDS = { streakDays: 0, practiceDays: 0 };

/** One sticker per day of practice, in order. */
const stickerCount = (rewards) => Math.min(rewards.practiceDays, STICKERS.length);

function parseOptions(optionsJson) {
  if (!optionsJson) return [];
  try {
    const parsed = JSON.parse(optionsJson);
    if (Array.isArray(parsed)) return parsed.map((x) => (typeof x === 'object' ? x.text || x.label || String(x.value) : String(x)));
  } catch {
    return [];
  }
  return [];
}

function pickScaffoldMode(questionText) {
  const q = String(questionText || '').toLowerCase();
  if (q.includes('count') || q.includes('after') || q.includes('before') || q.includes('hop') || q.includes('number line')) {
    return 'numberline';
  }
  return 'blocks';
}

function questionSpeech(question) {
  const options = parseOptions(question?.optionsJson);
  const choices = options.length > 1
    ? ` Is it ${options.slice(0, -1).join(', ')}, or ${options[options.length - 1]}?`
    : '';
  return toSpokenMath(question?.questionText) + choices;
}

function feedbackSpeech(feedback, probeResult) {
  if (probeResult) {
    return probeResult.gentleHint || (probeResult.probeCorrect ? PROBE_RIGHT : PROBE_WRONG);
  }
  const right = feedback.evaluationStatus === 'CORRECT' || feedback.attemptEvidence === 'SCAFFOLD';
  const message = right ? feedback.feedback || PRAISE : feedback.gentleHint || feedback.feedback || RETRY;
  return toSpokenMath(feedback.followUpProbe
    ? `${message} Quick detective question! ${feedback.followUpProbe}`
    : message);
}

export default function SlateStudio() {
  const navigate = useNavigate();

  const [learner, setLearner] = useState(() => getSlateSession()?.child || null);
  const [authState, setAuthState] = useState(() => (getSlateSession()?.token ? 'loading' : 'locked'));
  const [courses, setCourses] = useState([]);
  const [rewards, setRewards] = useState(NO_REWARDS);
  const [earnedSticker, setEarnedSticker] = useState(false);
  const [autoRead, setAutoRead] = useState(isAutoReadOn);
  const [showStickers, setShowStickers] = useState(false);

  // Studio view: 'hub' | 'session' | 'rest' | 'paused' | 'summary'
  const [view, setView] = useState('hub');
  const [session, setSession] = useState(null);
  const [countedDone, setCountedDone] = useState(0);
  const [question, setQuestion] = useState(null);
  const [draftAnswer, setDraftAnswer] = useState('');
  const [manipulated, setManipulated] = useState(false);
  const [feedback, setFeedback] = useState(null); // AdaptiveAnswerResponse
  const [probeAnswer, setProbeAnswer] = useState('');
  const [probeResult, setProbeResult] = useState(null); // AdaptiveProbeResponse
  const [summary, setSummary] = useState(null);
  const [busy, setBusy] = useState(false);
  const [errorMsg, setErrorMsg] = useState('');

  const questionStartRef = useRef(Date.now());
  const rate = learner?.ageBand === '4-5' ? 0.8 : 0.9;

  /** Streaks are a bonus: if they cannot load, practice carries on without them. */
  const loadRewards = useCallback(async () => {
    try {
      const res = await slateAPI.rewards();
      const latest = { ...NO_REWARDS, ...res.data };
      setRewards(latest);
      return latest;
    } catch {
      return null;
    }
  }, []);

  const bootstrap = useCallback(async () => {
    const stored = getSlateSession();
    if (!stored?.token) {
      setAuthState('locked');
      return;
    }
    try {
      const [meRes, courseRes] = await Promise.all([slateAPI.me(), slateAPI.listCourses()]);
      setLearner(meRes.data);
      setCourses(Array.isArray(courseRes.data) ? courseRes.data : []);
      loadRewards();
      setAuthState('ready');
    } catch {
      clearSlateSession();
      setAuthState('locked');
    }
  }, [loadRewards]);

  useEffect(() => { bootstrap(); }, [bootstrap]);

  // Read each new question, hint and calm message aloud: many 4-6 year olds cannot read them yet.
  useEffect(() => {
    if (!autoRead) return;
    if (view === 'session' && feedback) speakText(feedbackSpeech(feedback, probeResult), rate);
    else if (view === 'session' && question) speakText(questionSpeech(question), rate);
    else if (view === 'rest') speakText('Let’s take a cozy break! You worked really hard today.', rate);
    else if (view === 'paused') speakText('It’s okay to pause. Grab a grown-up if you’d like a hug or a hand.', rate);
    else stopSpeaking();
  }, [autoRead, view, question, feedback, probeResult, rate]);

  useEffect(() => stopSpeaking, []);

  const toggleAutoRead = () => {
    const next = !autoRead;
    if (!next) stopSpeaking();
    setAutoReadOn(next);
    setAutoRead(next);
  };

  const handleExitToParent = () => {
    clearSlateSession();
    try {
      sessionStorage.setItem('olp_parent_gate_locked', '1');
    } catch {
      // Ignore storage errors in restricted contexts.
    }
    navigate('/parent');
  };

  const showSummary = useCallback(async (sessionId) => {
    const done = await slateAPI.completeSession(sessionId);
    setSummary(done.data);
    const before = stickerCount(rewards);
    const latest = await loadRewards();
    setEarnedSticker(Boolean(latest) && stickerCount(latest) > before);
    setView('summary');
  }, [loadRewards, rewards]);

  const fetchNext = useCallback(async (sessionId) => {
    setBusy(true);
    setErrorMsg('');
    try {
      const res = await slateAPI.nextQuestion(sessionId);
      setQuestion(res.data);
      setDraftAnswer('');
      setManipulated(false);
      setFeedback(null);
      setProbeAnswer('');
      setProbeResult(null);
      questionStartRef.current = Date.now();
    } catch (err) {
      if (err.response?.status === 409) {
        await showSummary(sessionId);
      } else {
        setErrorMsg('Oops, let’s ask a grown-up to try again.');
      }
    } finally {
      setBusy(false);
    }
  }, [showSummary]);

  const startCourse = async (courseId) => {
    setBusy(true);
    setErrorMsg('');
    try {
      const targetLength = learner?.ageBand === '4-5' ? 5 : 6;
      const res = await slateAPI.startSession(courseId, targetLength);
      setSession(res.data);
      setCountedDone(0);
      setSummary(null);
      setView('session');
      await fetchNext(res.data.sessionId);
    } catch {
      setErrorMsg('We couldn’t start your practice right now. Let’s ask a grown-up!');
      setBusy(false);
    }
  };

  const submitAnswer = async () => {
    if (!session || !question) return;
    const elapsed = Math.max(1, Math.round((Date.now() - questionStartRef.current) / 1000));
    const isScaffold = Boolean(question.scaffold);
    if (isScaffold && !manipulated) {
      setErrorMsg('Tap the blocks or number line first, then press Done!');
      return;
    }
    if (!isScaffold && !String(draftAnswer).trim()) return;

    setBusy(true);
    setErrorMsg('');
    try {
      const payload = isScaffold
        ? { questionId: question.questionId, interactionCompleted: true, responseSeconds: elapsed }
        : { questionId: question.questionId, submittedAnswer: String(draftAnswer).trim(), responseSeconds: elapsed };
      const res = await slateAPI.submitAnswer(session.sessionId, payload);
      const data = res.data;
      setFeedback(data);

      // Easy-win items (countsTowardLength: false) NEVER advance the progress bar.
      if (question.countsTowardLength !== false && !data.guardrailBlocked) {
        setCountedDone((c) => c + 1);
      }

      if (data.sessionPaused) {
        setView('paused');
        return;
      }
      if (data.restSuggested) {
        setView('rest');
        return;
      }
      if (data.sessionCompleted && !data.followUpProbe) {
        await showSummary(session.sessionId);
      }
    } catch {
      setErrorMsg('That didn’t go through. Let’s try tapping once more!');
    } finally {
      setBusy(false);
    }
  };

  const submitProbe = async () => {
    if (!session || !question || !probeAnswer.trim()) return;
    setBusy(true);
    setErrorMsg('');
    try {
      const res = await slateAPI.submitProbe(session.sessionId, {
        questionId: question.questionId,
        submittedAnswer: probeAnswer.trim(),
      });
      setProbeResult(res.data);
      if (res.data.sessionPaused) {
        setView('paused');
      }
    } catch {
      setErrorMsg('Let’s skip to the next star question!');
    } finally {
      setBusy(false);
    }
  };

  const handleNextOrFinish = async () => {
    if (!session) return;
    if (feedback?.sessionCompleted) {
      setBusy(true);
      try {
        await showSummary(session.sessionId);
      } finally {
        setBusy(false);
      }
      return;
    }
    await fetchNext(session.sessionId);
  };

  if (authState === 'loading') {
    return (
      <main className="sl-shell" style={{ alignItems: 'center', justifyContent: 'center' }}>
        <p style={{ fontSize: '1.2rem', fontWeight: 800 }}>Getting your slate ready…</p>
      </main>
    );
  }

  if (authState === 'locked') {
    return (
      <main className="sl-shell">
        <div className="sl-main" style={{ justifyContent: 'center' }}>
          <section className="sl-calm-card">
            <div style={{ fontSize: '3.2rem' }} aria-hidden="true">🦉</div>
            <h1 style={{ margin: 0, fontSize: '1.8rem', fontWeight: 800 }}>Ask a grown-up to unlock MySlate</h1>
            <p style={{ margin: 0, maxWidth: 420, color: 'var(--muted)', fontWeight: 600 }}>
              A parent opens your learning session from the Family Dashboard so everything stays safe and ad-free.
            </p>
            <button type="button" className="sl-btn sl-btn-primary" onClick={() => navigate('/parent')}>
              Go to Parent Dashboard
            </button>
          </section>
        </div>
      </main>
    );
  }

  const targetTotal = session?.targetLength || 6;
  const progressPct = Math.min(100, Math.round((countedDone / Math.max(1, targetTotal)) * 100));
  const options = parseOptions(question?.optionsJson);
  const expr = parseArithmeticExpression(question?.questionText);
  const isScaffold = Boolean(question?.scaffold);
  const isConfidenceRestore = question?.countsTowardLength === false;
  const needsProbe = Boolean(feedback?.followUpProbe) && !probeResult;

  return (
    <div className="sl-shell">
      {/* Zero external links, zero ads, zero leaderboards */}
      <header className="sl-top">
        <div className="sl-who">
          <div className="sl-avatar" aria-hidden="true">{AVATAR_EMOJI[learner?.avatarKey] || '🦉'}</div>
          <div>
            <strong>Hi, {learner?.nickname}!</strong>
            <small>Ages {learner?.ageBand} · {learner?.dailyGoalMinutes} min today</small>
          </div>
        </div>

        <div className="sl-top-right">
          <span className="sl-chip sl-chip-calm">
            <Sun size={16} aria-hidden="true" />
            {rewards.streakDays} day streak
          </span>
          <button type="button" className="sl-chip sl-chip-btn" onClick={() => setShowStickers((s) => !s)}>
            <Star size={16} aria-hidden="true" />
            {stickerCount(rewards)} stickers
          </button>
          {canSpeak() && (
            <button type="button" className="sl-chip sl-chip-btn" aria-pressed={autoRead} onClick={toggleAutoRead}>
              {autoRead ? <Volume2 size={16} aria-hidden="true" /> : <VolumeX size={16} aria-hidden="true" />}
              {autoRead ? 'Reading aloud' : 'Read aloud off'}
            </button>
          )}
          <button type="button" className="sl-btn sl-btn-ghost" style={{ minHeight: 44, padding: '8px 14px', fontSize: '0.88rem' }} onClick={handleExitToParent}>
            <LogOut size={16} aria-hidden="true" />
            Grown-up exit
          </button>
        </div>
      </header>

      <main className="sl-main">
        {showStickers && (
          <section className="sl-card" aria-label="My stickers">
            <h2 style={{ margin: 0, fontSize: '1.2rem' }}>Your Sticker Book</h2>
            <div className="sl-stickers">
              {STICKERS.map((st, i) => {
                const earned = i < stickerCount(rewards);
                return (
                  <div key={st.key} className="sl-sticker" style={{ opacity: earned ? 1 : 0.35 }}>
                    <span aria-hidden="true" style={{ fontSize: '1.4rem' }}>{st.emoji}</span>
                    <span>{st.label}</span>
                  </div>
                );
              })}
            </div>
          </section>
        )}

        {errorMsg && (
          <div role="alert" className="sl-hint-box">{errorMsg}</div>
        )}

        {view === 'hub' && (
          <section className="sl-card">
            <h1 style={{ margin: 0, fontSize: 'clamp(1.6rem, 3vw, 2.2rem)', fontWeight: 800 }}>
              What do you want to play and learn today?
            </h1>
            <div className="sl-hub-grid">
              {courses.filter((c) => !STUDIO_CATEGORIES.includes(c.category)).map((course) => (
                <button
                  key={course.id}
                  type="button"
                  className="sl-hub-card"
                  disabled={busy}
                  onClick={() => startCourse(course.id)}
                >
                  <div className="sl-hub-icon" aria-hidden="true">🧮</div>
                  <strong style={{ fontSize: '1.2rem' }}>{course.title}</strong>
                  <span style={{ color: 'var(--muted)', fontSize: '0.94rem', fontWeight: 600 }}>
                    {course.skillCount} fun skills · Base-10 blocks &amp; number lines
                  </span>
                  <span className="sl-pill sl-pill-star" style={{ marginTop: 'auto', alignSelf: 'flex-start' }}>
                    Play now <ArrowRight size={14} aria-hidden="true" />
                  </span>
                </button>
              ))}

              <button type="button" className="sl-hub-card" onClick={() => navigate('/slate/reading')}>
                <div className="sl-hub-icon" aria-hidden="true"><Mic size={28} color="#b52603" /></div>
                <strong style={{ fontSize: '1.2rem' }}>Reading Coach</strong>
                <span style={{ color: 'var(--muted)', fontSize: '0.94rem', fontWeight: 600 }}>
                  Read aloud with friendly phonics cues &amp; word tracking
                </span>
              </button>

              <button type="button" className="sl-hub-card" onClick={() => navigate('/slate/writing')}>
                <div className="sl-hub-icon" aria-hidden="true"><PenTool size={28} color="#b52603" /></div>
                <strong style={{ fontSize: '1.2rem' }}>Writing Slate</strong>
                <span style={{ color: 'var(--muted)', fontSize: '0.94rem', fontWeight: 600 }}>
                  Trace letters &amp; practice spelling on your touch pad
                </span>
              </button>
            </div>
          </section>
        )}

        {view === 'session' && question && (
          <section className="sl-card" aria-label="Practice activity">
            <div className="sl-progress-wrap">
              <div className="sl-progress-meta">
                <span>
                  {isConfidenceRestore
                    ? 'Warm-up star! (Bonus — does not move the bar)'
                    : `Step ${Math.min(countedDone, targetTotal)} of ${targetTotal}`}
                </span>
                <span>{progressPct}%</span>
              </div>
              <div
                className="sl-progress-bar"
                role="progressbar"
                aria-valuenow={progressPct}
                aria-valuemin={0}
                aria-valuemax={100}
              >
                <i style={{ width: `${progressPct}%` }} />
              </div>
            </div>

            <div className="sl-badge-row">
              {isConfidenceRestore && (
                <span className="sl-pill sl-pill-star">
                  <Star size={14} aria-hidden="true" /> Warm-up star
                </span>
              )}
              {isScaffold && (
                <span className="sl-pill sl-pill-hands">
                  <Sparkles size={14} aria-hidden="true" /> Hands-on blocks mode
                </span>
              )}
              {question.remediationMode && !isScaffold && (
                <span className="sl-pill sl-pill-focus">
                  Let’s zoom in on {question.isolatedConcept || 'this trick'}
                </span>
              )}
            </div>

            <div style={{ display: 'flex', alignItems: 'center', gap: 12, flexWrap: 'wrap' }}>
              <h1 className="sl-question">{question.questionText}</h1>
              {canSpeak() && (
                <button
                  type="button"
                  className="sl-btn sl-btn-ghost"
                  onClick={() => speakText(feedback ? feedbackSpeech(feedback, probeResult) : questionSpeech(question), rate)}
                >
                  <Volume2 size={20} aria-hidden="true" /> {feedback ? 'Hear the hint' : 'Hear it'}
                </button>
              )}
            </div>

            {/* Step regrouping visual helper for 2-digit carry/borrow */}
            {expr && !feedback && (
              <RegroupingCard a={expr.a} op={expr.op} b={expr.b} onInteract={() => setManipulated(true)} />
            )}

            {/* Level-3 scaffold manipulative (scaffold: true) */}
            {isScaffold && !feedback && (
              pickScaffoldMode(question.questionText) === 'numberline' ? (
                <NumberLineSlider
                  start={expr?.a || 0}
                  max={learner?.ageBand === '4-5' ? 20 : 100}
                  onInteract={() => setManipulated(true)}
                  onValueChange={(v) => setDraftAnswer(String(v))}
                />
              ) : (
                <BaseTenBlocks
                  initialTens={expr ? Math.floor(expr.a / 10) : 1}
                  initialOnes={expr ? expr.a % 10 : 2}
                  onInteract={() => setManipulated(true)}
                  onValueChange={(v) => setDraftAnswer(String(v))}
                />
              )
            )}

            {/* Regular MCQ or input when not yet answered */}
            {!feedback && !isScaffold && (
              options.length > 0 ? (
                <div className="sl-options" role="radiogroup" aria-label="Answer choices">
                  {options.map((opt) => (
                    <button
                      key={opt}
                      type="button"
                      className={`sl-option ${draftAnswer === opt ? 'is-picked' : ''}`}
                      onClick={() => { setDraftAnswer(opt); if (autoRead) speakText(toSpokenMath(opt), rate); }}
                    >
                      {opt}
                    </button>
                  ))}
                </div>
              ) : (
                <input
                  type="text"
                  className="sl-answer-input"
                  aria-label="Your answer"
                  placeholder="Type your answer here"
                  value={draftAnswer}
                  onChange={(e) => setDraftAnswer(e.target.value)}
                  onKeyDown={(e) => { if (e.key === 'Enter') submitAnswer(); }}
                />
              )
            )}

            {/* Optional manipulative tray even on regular arithmetic questions */}
            {!feedback && !isScaffold && expr && (
              <details>
                <summary style={{ cursor: 'pointer', fontWeight: 700, color: 'var(--coral-dark)' }}>
                  Need blocks to think? Open Base-10 Blocks
                </summary>
                <div style={{ marginTop: 10 }}>
                  <BaseTenBlocks onValueChange={(v) => setDraftAnswer(String(v))} />
                </div>
              </details>
            )}

            {!feedback && (
              <button
                type="button"
                className="sl-btn sl-btn-primary"
                disabled={busy || (isScaffold ? !manipulated : !draftAnswer.trim())}
                onClick={submitAnswer}
              >
                {busy ? 'Checking…' : isScaffold ? 'I tried it with blocks!' : 'Check my answer'}
              </button>
            )}

            {/* Feedback area */}
            {feedback && (
              <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
                {feedback.evaluationStatus === 'CORRECT' || feedback.attemptEvidence === 'SCAFFOLD' ? (
                  <div className="sl-good-box">
                    <CheckCircle2 size={20} style={{ display: 'inline', marginRight: 8 }} aria-hidden="true" />
                    {feedback.feedback || PRAISE}
                  </div>
                ) : (
                  <div className="sl-hint-box">
                    {feedback.gentleHint || feedback.feedback || RETRY}
                  </div>
                )}

                {/* Disambiguating follow-up probe */}
                {needsProbe && (
                  <div className="sl-probe-box" aria-label="Quick detective question">
                    <strong style={{ fontSize: '1.08rem', color: '#4c1d95' }}>Quick detective question!</strong>
                    <p style={{ margin: 0, fontSize: '1.15rem', fontWeight: 800 }}>{feedback.followUpProbe}</p>
                    <input
                      type="text"
                      className="sl-answer-input"
                      aria-label="Detective answer"
                      placeholder="Your quick guess"
                      value={probeAnswer}
                      onChange={(e) => setProbeAnswer(e.target.value)}
                    />
                    <button
                      type="button"
                      className="sl-btn sl-btn-primary"
                      disabled={busy || !probeAnswer.trim()}
                      onClick={submitProbe}
                    >
                      Send detective answer
                    </button>
                  </div>
                )}

                {probeResult && (
                  <div className="sl-good-box">
                    {probeResult.gentleHint || (probeResult.probeCorrect ? PROBE_RIGHT : PROBE_WRONG)}
                  </div>
                )}

                {!needsProbe && (
                  <button type="button" className="sl-btn sl-btn-primary" disabled={busy} onClick={handleNextOrFinish}>
                    {feedback.sessionCompleted ? 'See my stars!' : 'Next question'}
                    <ArrowRight size={18} aria-hidden="true" />
                  </button>
                )}
              </div>
            )}
          </section>
        )}

        {/* Calm Fatigue Break screen (restSuggested: true) */}
        {view === 'rest' && (
          <section className="sl-calm-card" aria-label="Cozy break">
            <div style={{ fontSize: '3.6rem' }} aria-hidden="true">🧸</div>
            <h1 style={{ margin: 0, fontSize: '2rem', fontWeight: 800 }}>Let’s take a cozy break!</h1>
            <p style={{ margin: 0, maxWidth: 460, fontSize: '1.08rem', color: '#115e59', fontWeight: 600, lineHeight: 1.55 }}>
              You worked really hard today, {learner?.nickname}! Stretch your arms up high, grab a sip of water, and come back whenever you feel fresh.
            </p>
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12, justifyContent: 'center' }}>
              <button type="button" className="sl-btn sl-btn-calm" onClick={() => setView('hub')}>
                Back to Studio
              </button>
              <button type="button" className="sl-btn sl-btn-ghost" onClick={handleExitToParent}>
                Ask a grown-up
              </button>
            </div>
          </section>
        )}

        {/* Calm Distress Pause screen (sessionPaused: true / PAUSED) */}
        {view === 'paused' && (
          <section className="sl-calm-card" aria-label="Session paused">
            <Heart size={48} color="#0f766e" aria-hidden="true" />
            <h1 style={{ margin: 0, fontSize: '2rem', fontWeight: 800 }}>It’s okay to pause.</h1>
            <p style={{ margin: 0, maxWidth: 460, fontSize: '1.08rem', color: '#115e59', fontWeight: 600, lineHeight: 1.55 }}>
              We saved your spot. Take a slow deep breath — and grab a grown-up if you’d like a hug or a hand.
            </p>
            <button type="button" className="sl-btn sl-btn-calm" onClick={handleExitToParent}>
              Return to Grown-up View
            </button>
          </section>
        )}

        {/* Session complete summary */}
        {view === 'summary' && (
          <section className="sl-calm-card" style={{ background: 'var(--surface)', borderColor: '#ffd5c2' }} aria-label="Session complete">
            <Award size={54} color="#ff5a36" aria-hidden="true" />
            <h1 style={{ margin: 0, fontSize: '2.1rem', fontWeight: 800 }}>You did it, {learner?.nickname}!</h1>
            <p style={{ margin: 0, fontSize: '1.08rem', color: 'var(--muted)', fontWeight: 600 }}>
              {earnedSticker && 'You earned a new sticker! '}
              {rewards.streakDays > 1
                ? `That’s ${rewards.streakDays} days of practice in a row!`
                : 'Great practice today!'}
            </p>
            {summary?.strengthsSummary?.length > 0 && (
              <div className="sl-badge-row" style={{ justifyContent: 'center' }}>
                {summary.strengthsSummary.map((s) => (
                  <span key={s} className="sl-chip sl-chip-calm">{s}</span>
                ))}
              </div>
            )}
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 12 }}>
              <button type="button" className="sl-btn sl-btn-primary" onClick={() => setView('hub')}>
                Play another round
              </button>
              <button type="button" className="sl-btn sl-btn-ghost" onClick={handleExitToParent}>
                Done for today
              </button>
            </div>
          </section>
        )}
      </main>
    </div>
  );
}
