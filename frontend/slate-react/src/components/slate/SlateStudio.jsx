import React, { useCallback, useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowRight, BookOpen, Calculator, LogOut, PenLine, Volume2, VolumeX } from 'lucide-react';
import { clearSlateSession, getSlateSession, slateAPI } from '../../services/api';
import Pip from '../Pip';
import { subjectName } from '../subjects';
import BaseTenBlocks from './BaseTenBlocks';
import HomeHint from './HomeHint';
import NumberLineSlider from './NumberLineSlider';
import PipIsland from './PipIsland';
import RegroupingCard, { parseArithmeticExpression } from './RegroupingCard';
import TeachPip from './TeachPip';
import { canSpeak, isAutoReadOn, setAutoReadOn, speakInLanguage, speakText, stopSpeaking, toSpokenMath } from './speech';
import { homeHint } from './hintTranslations';
import { newlyBuilt } from './islandItems';
import { PausedCard, PipSays, StudioHeader } from './StudioKit';
import './slate.css';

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
  const message = right ? PRAISE : feedback.gentleHint || RETRY;
  return toSpokenMath(feedback.followUpProbe
    ? `${message} Quick detective question! ${feedback.followUpProbe}`
    : message);
}

/** The mistake to explain in the home language, or null once the child has it right. */
function hintTag(feedback, probeResult) {
  if (probeResult) return probeResult.probeCorrect ? null : probeResult.misconceptionTag;
  const right = !feedback || feedback.evaluationStatus === 'CORRECT' || feedback.attemptEvidence === 'SCAFFOLD';
  return right || feedback.guardrailBlocked ? null : feedback.misconceptionTag;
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
  const [island, setIsland] = useState([]);
  const [lesson, setLesson] = useState(null); // Something Pip got wrong that this child can put right.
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

  /** The island is a treat, not a must: without it, practice carries on. */
  const loadIsland = useCallback(async () => {
    try {
      const res = await slateAPI.island();
      setIsland(Array.isArray(res.data) ? res.data : []);
    } catch {
      // Keep showing what we last knew.
    }
  }, []);

  const loadLesson = useCallback(async () => {
    try {
      const res = await slateAPI.teachPip();
      setLesson(res.data?.example ? res.data : null);
    } catch {
      setLesson(null);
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
      loadIsland();
      loadLesson();
      setAuthState('ready');
    } catch {
      clearSlateSession();
      setAuthState('locked');
    }
  }, [loadIsland, loadLesson, loadRewards]);

  useEffect(() => { bootstrap(); }, [bootstrap]);

  const homeLanguage = learner?.hintLanguage;
  const speakFeedback = useCallback(() => {
    speakText(feedbackSpeech(feedback, probeResult), rate);
    speakInLanguage(homeHint(hintTag(feedback, probeResult), homeLanguage), homeLanguage, rate, { after: true });
  }, [feedback, probeResult, rate, homeLanguage]);

  // Read each new question, hint and calm message aloud: many 4-6 year olds cannot read them yet.
  useEffect(() => {
    if (!autoRead) return;
    if (view === 'session' && feedback) speakFeedback();
    else if (view === 'session' && question) speakText(questionSpeech(question), rate);
    else if (view === 'rest') speakText('Let’s take a cozy break! You worked really hard today.', rate);
    else if (view === 'paused') speakText('It’s okay to pause. Take a slow, deep breath. Then find a grown-up you trust for a hug or a chat.', rate);
    else if (!['island', 'teach'].includes(view)) stopSpeaking(); // Pip does his own talking there.
  }, [autoRead, view, question, feedback, speakFeedback, rate]);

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
    if (done.data?.status === 'PAUSED') {
      setView('paused'); // It stopped for the child's wellbeing, and that reply was the one that got lost.
      return;
    }
    setSummary(done.data);
    const before = stickerCount(rewards);
    const [latest] = await Promise.all([loadRewards(), loadIsland(), loadLesson()]);
    setEarnedSticker(Boolean(latest) && stickerCount(latest) > before);
    setView('summary');
  }, [loadIsland, loadLesson, loadRewards, rewards]);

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
      // Opening the same slate on two devices at once can clash the first time; trying again settles it.
      const res = await slateAPI.startSession(courseId, targetLength)
        .catch((err) => (err.response?.status === 409 ? slateAPI.startSession(courseId, targetLength) : Promise.reject(err)));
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
      if (data.evaluationStatus === 'INVALID_SUBMISSION' && !data.attemptEvidence) {
        // Words where a number belongs: nothing was marked (no evidence recorded), so they can simply try again.
        setErrorMsg(data.gentleHint);
        if (autoRead) speakText(data.gentleHint, rate);
        return;
      }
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
    } catch (err) {
      if (err.response?.status === 409) {
        // The first tap was saved but its reply got lost, so the answer counts and practice moves on.
        if (question.countsTowardLength !== false) setCountedDone((c) => c + 1);
        await fetchNext(session.sessionId);
        return;
      }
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
      // Without this question the Next button comes back.
      setFeedback((f) => ({ ...f, followUpProbe: null }));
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

  if (authState !== 'ready') {
    return (
      <main className="sl-shell">
        <div className="sl-main">
          {authState === 'loading' ? <p style={{ margin: 'auto' }}>Getting your slate ready…</p> : (
            <section className="sl-calm-card">
              <Pip mood="rest" size={130} />
              <h1>Ask a grown-up to open your slate</h1>
              <button type="button" className="sl-btn sl-btn-primary" onClick={() => navigate('/parent')}>I’m a grown-up</button>
            </section>
          )}
        </div>
      </main>
    );
  }

  const islandNews = newlyBuilt(island, learner?.childProfileId).length > 0;
  const targetTotal = session?.targetLength || 6;
  const progressPct = Math.min(100, Math.round((countedDone / Math.max(1, targetTotal)) * 100));
  const options = parseOptions(question?.optionsJson);
  const expr = parseArithmeticExpression(question?.questionText);
  const isScaffold = Boolean(question?.scaffold);
  const isConfidenceRestore = question?.countsTowardLength === false;
  const needsProbe = Boolean(feedback?.followUpProbe) && !probeResult;

  const right = feedback && (feedback.evaluationStatus === 'CORRECT' || feedback.attemptEvidence === 'SCAFFOLD');

  return (
    <div className="sl-shell">
      <StudioHeader title={{ session: 'Maths', island: 'Pip’s island', teach: 'Teach Pip' }[view] || `Hi, ${learner?.nickname}!`} onBack={['session', 'island', 'teach'].includes(view) ? () => setView('hub') : null}>
        {canSpeak() && (
          <button type="button" className="sl-icon-btn" aria-label="Read everything aloud" aria-pressed={autoRead} onClick={toggleAutoRead}>
            {autoRead ? <Volume2 size={24} aria-hidden="true" /> : <VolumeX size={24} aria-hidden="true" />}
          </button>
        )}
        <button type="button" className="sl-icon-btn" aria-label="Grown-up exit" title="Grown-up exit" onClick={handleExitToParent}><LogOut size={22} aria-hidden="true" /></button>
      </StudioHeader>

      <main className="sl-main">
        {errorMsg && <div role="alert" className="sl-hint-box">{errorMsg}</div>}

        {view === 'hub' && (
          <>
            <PipSays>What shall we do today?</PipSays>
            <div className="sl-hub-grid">
              {courses.filter((c) => !STUDIO_CATEGORIES.includes(c.category)).map((course) => (
                <button key={course.id} type="button" className="sl-hub-card" disabled={busy} onClick={() => startCourse(course.id)}>
                  <Calculator size={44} aria-hidden="true" /><b>{subjectName(course.title)}</b>
                </button>
              ))}
              <button type="button" className="sl-hub-card is-reading" onClick={() => navigate('/slate/reading')}><BookOpen size={44} aria-hidden="true" /><b>Reading</b></button>
              <button type="button" className="sl-hub-card is-writing" onClick={() => navigate('/slate/writing')}><PenLine size={44} aria-hidden="true" /><b>Writing</b></button>
            </div>
            {island.length > 0 && (
              <button type="button" className="sl-island-card" onClick={() => setView('island')}>
                <span style={{ fontSize: '2.6rem' }} aria-hidden="true">🏝️</span>
                <b>Pip’s island</b>
                {islandNews && <span className="sl-pill sl-pill-star">Something new!</span>}
              </button>
            )}
            {lesson && (
              <button type="button" className="sl-island-card is-teach" onClick={() => setView('teach')}>
                <Pip mood="think" size={64} /><b>Teach Pip</b>
              </button>
            )}
            <div className="sl-hub-foot">
              <span className="sl-chip"><span aria-hidden="true">🌞</span> {rewards.streakDays} day streak</span>
              <button type="button" className="sl-chip" aria-expanded={showStickers} onClick={() => setShowStickers((v) => !v)}><span aria-hidden="true">⭐</span> {stickerCount(rewards)} stickers</button>
            </div>
            {showStickers && (
              <section className="sl-card" aria-label="My stickers">
                <div className="sl-stickers">
                  {STICKERS.map((st, i) => (
                    <div key={st.key} className={`sl-sticker ${i < stickerCount(rewards) ? '' : 'is-locked'}`}>
                      <span aria-hidden="true">{st.emoji}</span><span>{st.label}</span>
                    </div>
                  ))}
                </div>
              </section>
            )}
          </>
        )}

        {view === 'session' && question && (
          <section className="sl-card" aria-label="Practice activity">
            <div>
              <div className="sl-progress-meta">
                {isConfidenceRestore ? <span className="sl-pill sl-pill-star">Warm-up star</span> : `${Math.min(countedDone, targetTotal)} of ${targetTotal} done`}
              </div>
              <div className="sl-progress-bar" role="progressbar" aria-label="Questions done" aria-valuenow={progressPct} aria-valuemin={0} aria-valuemax={100}>
                <i style={{ width: `${progressPct}%` }} />
              </div>
            </div>

            <div className="sl-row">
              <h1 className="sl-question">{question.questionText}</h1>
              {canSpeak() && (
                <button type="button" className="sl-icon-btn" aria-label={feedback ? 'Hear the hint' : 'Hear it'} onClick={() => (feedback ? speakFeedback() : speakText(questionSpeech(question), rate))}>
                  <Volume2 size={24} aria-hidden="true" />
                </button>
              )}
            </div>

            {isScaffold && !feedback && <PipSays>Let’s use {pickScaffoldMode(question.questionText) === 'numberline' ? 'the number line' : 'blocks'}. Have a play!</PipSays>}

            {expr && !feedback && <RegroupingCard a={expr.a} op={expr.op} b={expr.b} onInteract={() => setManipulated(true)} />}

            {isScaffold && !feedback && (
              pickScaffoldMode(question.questionText) === 'numberline' ? (
                <NumberLineSlider start={expr?.a || 0} max={learner?.ageBand === '4-5' ? 20 : 100} onInteract={() => setManipulated(true)} onValueChange={(v) => setDraftAnswer(String(v))} />
              ) : (
                <BaseTenBlocks initialTens={expr ? Math.floor(expr.a / 10) : 1} initialOnes={expr ? expr.a % 10 : 2} onInteract={() => setManipulated(true)} onValueChange={(v) => setDraftAnswer(String(v))} />
              )
            )}

            {!feedback && !isScaffold && (
              options.length > 0 ? (
                <div className="sl-options" role="group" aria-label="Answer choices">
                  {options.map((opt) => (
                    <button key={opt} type="button" aria-pressed={draftAnswer === opt} className={`sl-option ${draftAnswer === opt ? 'is-picked' : ''}`} onClick={() => { setDraftAnswer(opt); if (autoRead) speakText(toSpokenMath(opt), rate); }}>{opt}</button>
                  ))}
                </div>
              ) : (
                <input type="text" className="sl-answer-input" aria-label="Your answer" placeholder="Your answer" autoComplete="off" value={draftAnswer} onChange={(e) => setDraftAnswer(e.target.value)} onKeyDown={(e) => { if (e.key === 'Enter') submitAnswer(); }} />
              )
            )}

            {!feedback && !isScaffold && expr && (
              <details className="sl-more" key={question.questionId}>
                <summary>Use blocks to help</summary>
                <BaseTenBlocks onValueChange={(v) => setDraftAnswer(String(v))} />
              </details>
            )}

            {!feedback && (
              <button type="button" className="sl-btn sl-btn-primary" disabled={busy || (isScaffold ? !manipulated : !draftAnswer.trim())} onClick={submitAnswer}>
                {busy ? 'Checking…' : isScaffold ? 'I tried it!' : 'Check my answer'}
              </button>
            )}

            {feedback && (
              <>
                <PipSays mood={right || probeResult ? 'happy' : 'think'} tone={right || probeResult ? 'good' : 'hint'}>
                  {probeResult
                    ? probeResult.gentleHint || (probeResult.probeCorrect ? PROBE_RIGHT : PROBE_WRONG)
                    : right ? PRAISE : feedback.gentleHint || RETRY}
                </PipSays>
                <HomeHint tag={hintTag(feedback, probeResult)} language={homeLanguage} rate={rate} />

                {needsProbe ? (
                  <div className="sl-probe-box">
                    <strong>Quick detective question!</strong>
                    <p>{feedback.followUpProbe}</p>
                    <input type="text" className="sl-answer-input" aria-label="Detective answer" placeholder="Your guess" autoComplete="off" value={probeAnswer} onChange={(e) => setProbeAnswer(e.target.value)} />
                    <button type="button" className="sl-btn sl-btn-primary" disabled={busy || !probeAnswer.trim()} onClick={submitProbe}>Send my guess</button>
                  </div>
                ) : (
                  <button type="button" className="sl-btn sl-btn-primary" disabled={busy} onClick={handleNextOrFinish}>
                    {feedback.sessionCompleted ? 'Finish' : 'Next question'} <ArrowRight size={22} aria-hidden="true" />
                  </button>
                )}
              </>
            )}
          </section>
        )}

        {view === 'island' && <PipIsland items={island} childId={learner?.childProfileId} autoRead={autoRead} rate={rate} />}

        {view === 'teach' && lesson && <TeachPip lesson={lesson} autoRead={autoRead} rate={rate} onDone={() => { setView('hub'); loadLesson(); }} />}

        {view === 'rest' && (
          <section className="sl-calm-card" aria-label="Cozy break">
            <Pip mood="rest" size={140} />
            <h1>Let’s take a cozy break!</h1>
            <p>You worked really hard today. Stretch up high, have a drink of water, and come back when you feel fresh.</p>
            <div className="sl-row sl-center">
              <button type="button" className="sl-btn sl-btn-primary" onClick={handleExitToParent}>I’m done for today</button>
              <button type="button" className="sl-btn" onClick={() => setView('hub')}>Keep playing</button>
            </div>
          </section>
        )}

        {view === 'paused' && <PausedCard onExit={handleExitToParent} />}

        {view === 'summary' && (
          <section className="sl-calm-card" aria-label="Session complete">
            <Pip mood="happy" size={150} />
            <h1>You did it, {learner?.nickname}!</h1>
            <p>
              {earnedSticker && 'You earned a new sticker! '}
              {rewards.streakDays > 1 ? `That’s ${rewards.streakDays} days of practice in a row!` : 'Great practice today!'}
            </p>
            {summary?.strengthsSummary?.length > 0 && (
              <div className="sl-row sl-center">{summary.strengthsSummary.map((text) => <span key={text} className="sl-chip">{text}</span>)}</div>
            )}
            <div className="sl-row sl-center">
              {islandNews && <button type="button" className="sl-btn sl-btn-primary" onClick={() => setView('island')}>See what’s new on Pip’s island</button>}
              <button type="button" className={`sl-btn ${islandNews ? '' : 'sl-btn-primary'}`} onClick={() => setView('hub')}>Play again</button>
              <button type="button" className="sl-btn" onClick={handleExitToParent}>I’m done for today</button>
            </div>
          </section>
        )}
      </main>
    </div>
  );
}
