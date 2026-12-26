import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { Eraser, Undo2 } from 'lucide-react';
import { getSlateSession, slateAPI } from '../../services/api';
import HomeHint from './HomeHint';
import { nextPromptIndex, promptKey } from './promptQueue';
import { summarizeStrokes } from './strokeAnalysis';
import {
  analyzeWordSpacing,
  DIGIT_CHARS,
  getGuideForPrompt,
  LETTER_CHARS,
  LETTER_GUIDES,
  REVERSAL_BUDDIES,
} from './letterGuides';
import { PausedCard, PipSays, StudioHeader } from './StudioKit';
import './slate.css';

const CUE_BY_WORD = {
  boy: { letter: 'b', cue: LETTER_GUIDES.b.cue },
  dog: { letter: 'd', cue: LETTER_GUIDES.d.cue },
  pen: { letter: 'p', cue: LETTER_GUIDES.p.cue },
  quit: { letter: 'q', cue: LETTER_GUIDES.q.cue },
  cat: { letter: 'c', cue: 'Listen to all three sounds: c-a-t.' },
  pin: { letter: 'p', cue: 'Straight line down for p, then short i and n.' },
  phone: { letter: 'p', cue: 'ph makes the /f/ sound at the start!' },
  school: { letter: 's', cue: 'sch makes the /sk/ sound here.' },
  hope: { letter: 'h', cue: 'Add silent e at the end so o says its name.' },
  cake: { letter: 'c', cue: 'Add silent e at the end for long a.' },
};

const FALLBACK_PROMPTS = [
  { questionId: null, letter: 'b', word: 'boy', cue: CUE_BY_WORD.boy.cue, band: '4-5' },
  { questionId: null, letter: 'd', word: 'dog', cue: CUE_BY_WORD.dog.cue, band: '4-5' },
  { questionId: null, letter: 'p', word: 'pen', cue: CUE_BY_WORD.pen.cue, band: '4-5' },
  { questionId: null, letter: 'q', word: 'quit', cue: CUE_BY_WORD.quit.cue, band: '4-5' },
];

const PENS = [
  ['#2c2a33', 'Black'],
  ['#3f6593', 'Blue'],
  ['#4b7759', 'Green'],
  ['#b4533f', 'Red'],
];

export default function WritingStudio() {
  const navigate = useNavigate();
  const learner = getSlateSession()?.child || null;
  const band = learner?.ageBand || '6-7';

  const canvasRef = useRef(null);
  const drawingRef = useRef(false);
  const promptShownAtRef = useRef(Date.now());
  const seenRef = useRef([]);
  const [prompts, setPrompts] = useState(FALLBACK_PROMPTS);
  const [ready, setReady] = useState(false);
  const [strokes, setStrokes] = useState([]);
  const [color, setColor] = useState(PENS[0][0]);
  const [promptIdx, setPromptIdx] = useState(0);
  const [practiceChar, setPracticeChar] = useState(null);
  const [pickerTab, setPickerTab] = useState('letters');
  const [wordSpaceMode, setWordSpaceMode] = useState(false);
  const [writtenText, setWrittenText] = useState('');
  const [result, setResult] = useState(null);
  const [paused, setPaused] = useState(false);
  const [busy, setBusy] = useState(false);

  /** The server's best-first list for this child, or null to keep the prompts already on screen. */
  const loadPrompts = useCallback(async () => {
    try {
      const res = await slateAPI.writingPrompts();
      const normalized = (Array.isArray(res?.data) ? res.data : [])
        .filter((p) => p?.targetWord)
        .map((p) => {
          const word = String(p.targetWord).trim().toLowerCase();
          const meta = CUE_BY_WORD[word];
          const fallbackGuide = getGuideForPrompt(word, meta?.letter);
          return {
            questionId: p.questionId ?? null,
            letter: meta?.letter || fallbackGuide.char,
            word,
            cue: meta?.cue || fallbackGuide.cue || p.promptText || `Trace and spell "${word}"`,
            band: p.band || band,
          };
        });
      return normalized.length > 0 ? normalized : null;
    } catch {
      return null; // Offline or unseeded: keep the local fallback prompts.
    }
  }, [band]);

  useEffect(() => {
    let active = true;
    loadPrompts().then((loaded) => {
      if (!active) return;
      if (loaded) {
        setPrompts(loaded);
        setPromptIdx(0);
      }
      setReady(true);
    });
    return () => { active = false; };
  }, [loadPrompts]);

  const basePrompt = prompts[promptIdx % prompts.length] || FALLBACK_PROMPTS[0];
  const prompt = practiceChar
    ? {
        questionId: null,
        letter: practiceChar,
        word: practiceChar,
        cue: getGuideForPrompt(practiceChar).cue,
        band,
      }
    : basePrompt;
  const guide = useMemo(
    () => getGuideForPrompt(prompt.letter, prompt.word),
    [prompt.letter, prompt.word],
  );
  const spacing = useMemo(() => analyzeWordSpacing(strokes), [strokes]);
  const showWordGhost = wordSpaceMode && prompt.word.length > 1;
  // Whole-word tracing only gives spacing tips, so there the spelling is what gets checked.
  const hasSomethingToCheck = (!showWordGhost && strokes.some((st) => st.points.length > 1))
    || Boolean(writtenText.trim());

  useEffect(() => {
    promptShownAtRef.current = Date.now();
  }, [promptIdx, prompt.questionId, prompt.word, practiceChar]);

  const redraw = (allStrokes) => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    ctx.clearRect(0, 0, canvas.width, canvas.height);

    // Dotted handwriting baselines
    ctx.save();
    ctx.strokeStyle = '#ddd2be';
    ctx.setLineDash([6, 6]);
    ctx.lineWidth = 2;
    [55, 115, 175].forEach((y) => {
      ctx.beginPath();
      ctx.moveTo(16, y);
      ctx.lineTo(canvas.width - 16, y);
      ctx.stroke();
    });
    ctx.restore();

    if (showWordGhost) {
      // Multi-letter word-spacing guide with subtle vertical finger-space markers
      const chars = prompt.word.split('');
      const slotWidth = Math.min(96, (canvas.width - 64) / Math.max(chars.length, 1));
      const startX = (canvas.width - slotWidth * chars.length) / 2;
      ctx.save();
      ctx.font = `800 ${Math.min(104, Math.round(slotWidth * 1.15))}px "Plus Jakarta Sans", sans-serif`;
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      chars.forEach((ch, idx) => {
        const cx = startX + slotWidth * idx + slotWidth / 2;
        ctx.fillStyle = 'rgba(63, 101, 147, 0.17)';
        ctx.fillText(ch, cx, 120);
        if (idx > 0) {
          const dividerX = startX + slotWidth * idx;
          ctx.save();
          ctx.strokeStyle = '#cbd5e1';
          ctx.setLineDash([4, 6]);
          ctx.lineWidth = 1.5;
          ctx.beginPath();
          ctx.moveTo(dividerX, 64);
          ctx.lineTo(dividerX, 168);
          ctx.stroke();
          ctx.restore();
        }
      });
      ctx.restore();
    } else {
      // Ghost guide character
      ctx.save();
      ctx.fillStyle = 'rgba(63, 101, 147, 0.17)';
      ctx.font = '800 130px "Plus Jakarta Sans", sans-serif';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText(prompt.letter, canvas.width / 2, 118);
      ctx.restore();

      // Green numbered "1" start dot for pre-readers
      const dotX = Math.max(20, Math.min(canvas.width - 20, guide.startDot.x));
      const dotY = Math.max(20, Math.min(canvas.height - 20, guide.startDot.y));
      ctx.save();
      ctx.beginPath();
      ctx.arc(dotX, dotY, 11, 0, Math.PI * 2);
      ctx.fillStyle = '#4b7759';
      ctx.fill();
      ctx.lineWidth = 2.5;
      ctx.strokeStyle = '#ffffff';
      ctx.stroke();
      ctx.fillStyle = '#ffffff';
      ctx.font = '800 13px "Plus Jakarta Sans", sans-serif';
      ctx.textAlign = 'center';
      ctx.textBaseline = 'middle';
      ctx.fillText('1', dotX, dotY + 0.5);
      ctx.restore();
    }

    // Child's ink strokes
    allStrokes.forEach((st) => {
      if (st.points.length < 2) return;
      ctx.save();
      ctx.strokeStyle = st.color;
      ctx.lineWidth = 8;
      ctx.lineCap = 'round';
      ctx.lineJoin = 'round';
      ctx.beginPath();
      ctx.moveTo(st.points[0].x, st.points[0].y);
      st.points.slice(1).forEach((p) => ctx.lineTo(p.x, p.y));
      ctx.stroke();
      ctx.restore();
    });
  };

  useEffect(() => {
    redraw(strokes);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [ready, strokes, promptIdx, prompt.letter, prompt.word, guide, showWordGhost]);

  const getPoint = (e) => {
    const rect = canvasRef.current.getBoundingClientRect();
    const scaleX = canvasRef.current.width / rect.width;
    const scaleY = canvasRef.current.height / rect.height;
    return { x: (e.clientX - rect.left) * scaleX, y: (e.clientY - rect.top) * scaleY };
  };

  const handleDown = (e) => {
    e.currentTarget.setPointerCapture?.(e.pointerId);
    const pt = getPoint(e);
    drawingRef.current = true;
    setResult(null);
    setStrokes((prev) => [...prev, { color, points: [pt] }]);
  };

  const handleMove = (e) => {
    if (!drawingRef.current) return;
    const pt = getPoint(e);
    setStrokes((prev) => {
      const next = [...prev];
      const last = next[next.length - 1];
      if (!last) return prev;
      next[next.length - 1] = { ...last, points: [...last.points, pt] };
      return next;
    });
  };

  const handleUp = () => {
    drawingRef.current = false;
  };

  const handleUndo = () => {
    setStrokes((prev) => prev.slice(0, -1));
    setResult(null);
  };
  const handleClear = () => {
    setStrokes([]);
    setResult(null);
  };

  const selectPracticeChar = (ch) => {
    const matchIdx = prompts.findIndex((p) => p.letter === ch);
    setWordSpaceMode(false);
    setStrokes([]);
    setWrittenText('');
    setResult(null);
    if (matchIdx >= 0) {
      setPracticeChar(null);
      setPromptIdx(matchIdx);
    } else {
      setPracticeChar(ch);
    }
    setPickerTab(DIGIT_CHARS.includes(ch) ? 'digits' : 'letters');
  };

  const toggleWordSpaceMode = () => {
    setPracticeChar(null);
    setWordSpaceMode((prev) => !prev);
    setStrokes([]);
    setResult(null);
  };

  const checkAttempt = async () => {
    if (!hasSomethingToCheck) return;
    const responseSeconds = Math.max(1, Math.min(3600, Math.round((Date.now() - promptShownAtRef.current) / 1000)));
    setBusy(true);
    try {
      const payload = {
        targetWord: prompt.word,
        writtenText: writtenText.trim(),
        strokeSummary: showWordGhost ? '' : summarizeStrokes(strokes, prompt.letter),
        responseSeconds,
      };
      if (prompt.questionId != null) {
        payload.questionId = prompt.questionId;
      }
      const res = await slateAPI.checkWriting(payload);
      setResult(res.data);
      if (res.data.sessionPaused) setPaused(true);
    } catch {
      setResult({ correct: false, gentleHint: 'That didn’t go through. Let’s try checking once more!' });
    } finally {
      setBusy(false);
    }
  };

  const nextLetter = async () => {
    // A letter picked for free practice does not use up the word that was waiting.
    if (!practiceChar) seenRef.current.push(promptKey(basePrompt));
    setBusy(true);
    // The last answer changed what this child should practise, so ask for a fresh order.
    const latest = (await loadPrompts()) || prompts;
    setPrompts(latest);
    setPromptIdx(nextPromptIndex(latest, seenRef.current));
    setPracticeChar(null);
    setStrokes([]);
    setWrittenText('');
    setResult(null);
    setBusy(false);
  };

  if (paused) {
    return <main className="sl-shell"><div className="sl-main"><PausedCard onExit={() => navigate('/parent')} /></div></main>;
  }

  // Wait for this child's own list, so the first letter never changes under them.
  if (!ready) {
    return (
      <div className="sl-shell">
        <StudioHeader title="Writing" onBack={() => navigate('/slate')} />
        <main className="sl-main"><PipSays>Let me find a good one for you…</PipSays></main>
      </div>
    );
  }

  const done = Boolean(result?.correct);
  const spelling = band !== '4-5' || showWordGhost;
  const pick = (ch) => (
    <button key={ch} type="button" className="sl-mini-btn" aria-label={`Practice letter ${ch}`} aria-pressed={!showWordGhost && prompt.letter === ch} onClick={() => selectPracticeChar(ch)}>{ch}</button>
  );

  return (
    <div className="sl-shell">
      <StudioHeader title="Writing" onBack={() => navigate('/slate')} />

      <main className="sl-main">
        <section className="sl-card">
          {result ? (
            <PipSays mood={done ? 'happy' : 'think'} tone={done ? 'good' : 'hint'}>
              {result.gentleHint}
              {!done && result.strokeTip && <div>{result.strokeTip}</div>}
            </PipSays>
          ) : (
            <PipSays>{showWordGhost ? 'Trace each letter, and leave a little gap in between.' : prompt.cue}</PipSays>
          )}

          {result && !done && !result.guardrailBlocked && <HomeHint tag={result.misconceptionTag} language={learner?.hintLanguage} />}

          <canvas
            ref={canvasRef}
            className="sl-pad"
            width={520}
            height={230}
            aria-label={showWordGhost ? `Word spacing pad for ${prompt.word}` : `Tracing pad for letter ${prompt.letter}`}
            onPointerDown={handleDown}
            onPointerMove={handleMove}
            onPointerUp={handleUp}
            onPointerCancel={handleUp}
          />
          {wordSpaceMode && spacing.status !== 'insufficient' && <p className="sl-pill" data-testid="spacing-feedback-pill">{spacing.tip}</p>}

          {done ? (
            <button type="button" className="sl-btn sl-btn-primary" disabled={busy} onClick={nextLetter}>Next letter</button>
          ) : (
            <>
              <div className="sl-row sl-center">
                {PENS.map(([value, name]) => (
                  <button key={value} type="button" className="sl-pen" aria-label={`${name} pen`} aria-pressed={color === value} style={{ background: value }} onClick={() => setColor(value)} />
                ))}
                <button type="button" className="sl-mini-btn" onClick={handleUndo}><Undo2 size={18} aria-hidden="true" /> Undo</button>
                <button type="button" className="sl-mini-btn" onClick={handleClear}><Eraser size={18} aria-hidden="true" /> Clear</button>
              </div>

              {spelling && (
                <label className="sl-field">
                  <span>{showWordGhost ? 'Now type the word' : 'You can type the word too'}</span>
                  <input type="text" className="sl-answer-input" aria-label="Spell the word" placeholder={`Type "${prompt.word}"`} autoComplete="off" autoCapitalize="none" autoCorrect="off" spellCheck={false} value={writtenText} onChange={(e) => { setWrittenText(e.target.value); setResult(null); }} />
                </label>
              )}

              <button type="button" className="sl-btn sl-btn-primary" disabled={busy || !hasSomethingToCheck} onClick={checkAttempt}>Check my writing</button>
              {result && <button type="button" className="sl-mini-btn" style={{ alignSelf: 'flex-start' }} disabled={busy} onClick={nextLetter}>Try a different one</button>}
            </>
          )}

          <details className="sl-more">
            <summary>Choose what to write</summary>
            <div className="sl-more-body">
              <div className="sl-row">
                <button type="button" className="sl-mini-btn" aria-pressed={pickerTab === 'letters'} onClick={() => setPickerTab('letters')}>Letters</button>
                <button type="button" className="sl-mini-btn" aria-pressed={pickerTab === 'digits'} onClick={() => setPickerTab('digits')}>Numbers</button>
                <button type="button" className="sl-mini-btn" aria-pressed={wordSpaceMode} onClick={toggleWordSpaceMode}>A whole word</button>
              </div>
              <div className="sl-chars">{(pickerTab === 'digits' ? DIGIT_CHARS : [...REVERSAL_BUDDIES, ...LETTER_CHARS.filter((ch) => !REVERSAL_BUDDIES.includes(ch))]).map(pick)}</div>
            </div>
          </details>
        </section>
      </main>
    </div>
  );
}
