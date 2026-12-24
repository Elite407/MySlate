import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Eraser, Heart, ImagePlus, Undo2 } from 'lucide-react';
import { getSlateSession, slateAPI } from '../../services/api';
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

const COLORS = ['#1e1b19', '#ff5a36', '#0284c7', '#10b981'];

const SPACING_PILL_STYLE = {
  even: { background: '#ecfdf5', color: '#047857' },
  crowded: { background: '#fef3c7', color: '#92400e' },
  wide: { background: '#fef3c7', color: '#92400e' },
  insufficient: { background: '#e0f2fe', color: '#0369a1' },
};

const MINI_PICK_STYLE = (active, reversal) => ({
  minWidth: 32,
  minHeight: 32,
  padding: '4px 9px',
  borderRadius: 999,
  border: active ? '2px solid var(--coral)' : reversal ? '2px solid #f59e0b' : '1.5px solid var(--border)',
  background: active ? 'var(--tint)' : reversal ? '#fef3c7' : '#fff',
  color: active ? 'var(--coral-dark)' : reversal ? '#92400e' : 'var(--ink)',
  font: 'inherit',
  fontSize: '0.86rem',
  fontWeight: 800,
  cursor: 'pointer',
  lineHeight: 1.1,
});

export default function WritingStudio() {
  const navigate = useNavigate();
  const learner = getSlateSession()?.child || null;
  const band = learner?.ageBand || '6-7';

  const canvasRef = useRef(null);
  const drawingRef = useRef(false);
  const promptShownAtRef = useRef(Date.now());
  const seenRef = useRef([]);
  const [prompts, setPrompts] = useState(FALLBACK_PROMPTS);
  const [strokes, setStrokes] = useState([]);
  const [color, setColor] = useState(COLORS[0]);
  const [promptIdx, setPromptIdx] = useState(0);
  const [practiceChar, setPracticeChar] = useState(null);
  const [pickerTab, setPickerTab] = useState('letters');
  const [wordSpaceMode, setWordSpaceMode] = useState(false);
  const [writtenText, setWrittenText] = useState('');
  const [localPreview, setLocalPreview] = useState(null);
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
      if (!active || !loaded) return;
      setPrompts(loaded);
      setPromptIdx(0);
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
  const showSpacingPill = wordSpaceMode || spacing.status !== 'insufficient';
  const showWordGhost = wordSpaceMode && prompt.word.length > 1;
  // Whole-word tracing only gives spacing tips, so there the spelling is what gets checked.
  const hasSomethingToCheck = (!showWordGhost && strokes.some((st) => st.points.length > 1))
    || Boolean(writtenText.trim());

  useEffect(() => {
    promptShownAtRef.current = Date.now();
  }, [promptIdx, prompt.questionId, prompt.word, practiceChar]);

  useEffect(() => () => {
    if (localPreview) URL.revokeObjectURL(localPreview);
  }, [localPreview]);

  const redraw = (allStrokes) => {
    const canvas = canvasRef.current;
    if (!canvas) return;
    const ctx = canvas.getContext('2d');
    ctx.clearRect(0, 0, canvas.width, canvas.height);

    // Dotted handwriting baselines
    ctx.save();
    ctx.strokeStyle = '#e6d7ce';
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
        ctx.fillStyle = 'rgba(181, 38, 3, 0.14)';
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
      ctx.fillStyle = 'rgba(181, 38, 3, 0.14)';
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
      ctx.fillStyle = '#10b981';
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
  }, [strokes, promptIdx, prompt.letter, prompt.word, guide, showWordGhost]);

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

  const handleSnapshot = (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    if (localPreview) URL.revokeObjectURL(localPreview);
    // Kept strictly on device — never uploaded to the server (COPPA zero-PII).
    setLocalPreview(URL.createObjectURL(file));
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
    return (
      <main className="sl-shell">
        <div className="sl-main" style={{ justifyContent: 'center' }}>
          <section className="sl-calm-card">
            <Heart size={48} color="#0f766e" aria-hidden="true" />
            <h1 style={{ margin: 0, fontSize: '2rem', fontWeight: 800 }}>It’s okay to pause.</h1>
            <p style={{ margin: 0, maxWidth: 440, color: '#115e59', fontWeight: 600 }}>
              We saved your slate. Grab a grown-up if you’d like a cozy break or a hug.
            </p>
            <button type="button" className="sl-btn sl-btn-calm" onClick={() => navigate('/parent')}>
              Return to Grown-up View
            </button>
          </section>
        </div>
      </main>
    );
  }

  const stripChars = pickerTab === 'digits' ? DIGIT_CHARS : LETTER_CHARS;

  return (
    <div className="sl-shell">
      <header className="sl-top">
        <div className="sl-who">
          <button type="button" className="sl-btn sl-btn-ghost" style={{ minHeight: 44, padding: '8px 14px' }} onClick={() => navigate('/slate')}>
            <ArrowLeft size={16} aria-hidden="true" /> Studio
          </button>
          <div>
            <strong>Writing Slate</strong>
            <small>Ages {band} · Drawings stay on device</small>
          </div>
        </div>
      </header>

      <main className="sl-main">
        <section className="sl-card">
          <div className="sl-badge-row">
            <span className="sl-pill sl-pill-hands">
              {showWordGhost
                ? `Word spacing: “${prompt.word}”`
                : prompt.word === prompt.letter
                  ? `Trace “${prompt.letter}”`
                  : `Trace “${prompt.letter}” for “${prompt.word}”`}
            </span>
            {guide.isReversalRisk && !showWordGhost && (
              <span className="sl-pill sl-pill-star">Reversal buddy: start at green dot 1</span>
            )}
            {result?.reversalDetected && (
              <span className="sl-pill sl-pill-star">Direction tip: check which side the round part is on!</span>
            )}
            {showSpacingPill && (
              <span className="sl-pill" style={SPACING_PILL_STYLE[spacing.status]} data-testid="spacing-feedback-pill">
                Spacing: {spacing.tip}
              </span>
            )}
          </div>

          <div
            aria-label="Practice letter picker"
            style={{
              display: 'flex',
              flexDirection: 'column',
              gap: 8,
              padding: '10px 12px',
              background: 'var(--inset)',
              borderRadius: 18,
              border: '1px solid var(--border)',
            }}
          >
            <div style={{ display: 'flex', flexWrap: 'wrap', alignItems: 'center', gap: 6 }}>
              <span style={{ fontSize: '0.8rem', fontWeight: 800, color: 'var(--muted)', marginRight: 2 }}>
                Practice letter
              </span>
              <span style={{ fontSize: '0.78rem', fontWeight: 700, color: '#92400e', marginLeft: 4 }}>
                Reversal buddies:
              </span>
              {REVERSAL_BUDDIES.map((ch) => (
                <button
                  key={`buddy-${ch}`}
                  type="button"
                  aria-label={`Practice reversal buddy ${ch}`}
                  aria-pressed={!showWordGhost && prompt.letter === ch}
                  style={MINI_PICK_STYLE(!showWordGhost && prompt.letter === ch, true)}
                  onClick={() => selectPracticeChar(ch)}
                >
                  {ch}
                </button>
              ))}
              <div style={{ display: 'inline-flex', flexWrap: 'wrap', gap: 6, marginLeft: 'auto' }}>
                <button
                  type="button"
                  aria-pressed={pickerTab === 'letters'}
                  style={MINI_PICK_STYLE(pickerTab === 'letters', false)}
                  onClick={() => setPickerTab('letters')}
                >
                  a–z
                </button>
                <button
                  type="button"
                  aria-pressed={pickerTab === 'digits'}
                  style={MINI_PICK_STYLE(pickerTab === 'digits', false)}
                  onClick={() => setPickerTab('digits')}
                >
                  0–9
                </button>
                <button
                  type="button"
                  aria-pressed={wordSpaceMode}
                  style={MINI_PICK_STYLE(wordSpaceMode, false)}
                  onClick={toggleWordSpaceMode}
                >
                  Word spacing
                </button>
              </div>
            </div>

            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 4 }}>
              {stripChars.map((ch) => (
                <button
                  key={ch}
                  type="button"
                  aria-label={`Practice letter ${ch}`}
                  aria-pressed={!showWordGhost && prompt.letter === ch}
                  style={MINI_PICK_STYLE(!showWordGhost && prompt.letter === ch, REVERSAL_BUDDIES.includes(ch))}
                  onClick={() => selectPracticeChar(ch)}
                >
                  {ch}
                </button>
              ))}
            </div>
          </div>

          <p style={{ margin: 0, fontWeight: 700, color: 'var(--muted)' }}>
            {showWordGhost
              ? 'Trace each letter softly between the dashed guides, leaving one cozy finger-space!'
              : prompt.cue}
          </p>

          <canvas
            ref={canvasRef}
            width={520}
            height={230}
            aria-label={showWordGhost ? `Word spacing pad for ${prompt.word}` : `Tracing pad for letter ${prompt.letter}`}
            onPointerDown={handleDown}
            onPointerMove={handleMove}
            onPointerUp={handleUp}
            onPointerCancel={handleUp}
            style={{
              width: '100%',
              maxWidth: 520,
              touchAction: 'none',
              background: '#fff',
              borderRadius: 24,
              border: '2px solid #e4d1c5',
              cursor: 'crosshair',
            }}
          />

          <div className="sl-manip-controls" style={{ alignItems: 'center' }}>
            {COLORS.map((c) => (
              <button
                key={c}
                type="button"
                aria-label={`Pick color ${c}`}
                onClick={() => setColor(c)}
                style={{
                  width: 34,
                  height: 34,
                  borderRadius: 999,
                  background: c,
                  border: color === c ? '4px solid #ffb4a3' : '2px solid #fff',
                  boxShadow: '0 2px 6px rgba(0,0,0,0.18)',
                  cursor: 'pointer',
                }}
              />
            ))}
            <button type="button" className="sl-mini-btn" onClick={handleUndo}>
              <Undo2 size={15} style={{ display: 'inline', marginRight: 4 }} /> Undo
            </button>
            <button type="button" className="sl-mini-btn" onClick={handleClear}>
              <Eraser size={15} style={{ display: 'inline', marginRight: 4 }} /> Clear
            </button>
            <label className="sl-mini-btn" style={{ display: 'inline-flex', alignItems: 'center', gap: 6 }}>
              <ImagePlus size={15} /> Paper preview
              <input type="file" accept="image/*" onChange={handleSnapshot} hidden />
            </label>
            <small style={{ color: 'var(--muted)', fontWeight: 600 }}>
              Stays on this device only — not uploaded or graded yet
            </small>
          </div>

          {localPreview && (
            <img
              src={localPreview}
              alt="Local paper preview (never uploaded)"
              style={{ maxWidth: 260, borderRadius: 16, border: '2px solid var(--border)' }}
            />
          )}

          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10 }}>
            <input
              type="text"
              className="sl-answer-input"
              style={{ flex: '1 1 220px' }}
              aria-label="Spell the word"
              placeholder={`Type "${prompt.word}"`}
              value={writtenText}
              onChange={(e) => { setWrittenText(e.target.value); setResult(null); }}
            />
            <button type="button" className="sl-btn sl-btn-primary" disabled={busy || !hasSomethingToCheck} onClick={checkAttempt}>
              Check my writing
            </button>
          </div>

          {!hasSomethingToCheck && (
            <p style={{ margin: 0, fontWeight: 600, color: 'var(--muted)' }}>
              {showWordGhost
                ? 'Now type the word below, then check it!'
                : 'Trace the letter or spell the word first, then check it!'}
            </p>
          )}

          {result && (
            result.correct ? (
              <div className="sl-good-box">
                <CheckCircle2 size={20} style={{ display: 'inline', marginRight: 8 }} aria-hidden="true" />
                {result.gentleHint}
                <div style={{ marginTop: 12 }}>
                  <button type="button" className="sl-btn sl-btn-primary" disabled={busy} onClick={nextLetter}>Next letter</button>
                </div>
              </div>
            ) : (
              <div className="sl-hint-box">
                <div>{result.gentleHint}</div>
                {result.strokeTip && <div style={{ marginTop: 6, fontSize: '0.94rem' }}>{result.strokeTip}</div>}
                <button type="button" className="sl-mini-btn" style={{ marginTop: 10 }} disabled={busy} onClick={nextLetter}>
                  Try a different one
                </button>
              </div>
            )
          )}
        </section>
      </main>
    </div>
  );
}
