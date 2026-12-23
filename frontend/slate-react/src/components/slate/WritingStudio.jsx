import React, { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Eraser, Heart, ImagePlus, Undo2 } from 'lucide-react';
import { getSlateSession, slateAPI } from '../../services/api';
import { summarizeStrokes } from './strokeAnalysis';
import './slate.css';

const CUE_BY_WORD = {
  boy: { letter: 'b', cue: 'Tall bat down first, then bounce the ball to the right!' },
  dog: { letter: 'd', cue: 'Make the round curve to the left first, then the tall stick up!' },
  pen: { letter: 'p', cue: 'Straight line down, then hop around to the right!' },
  quit: { letter: 'q', cue: 'Curve left first, then drop the tail straight down!' },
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

export default function WritingStudio() {
  const navigate = useNavigate();
  const learner = getSlateSession()?.child || null;
  const band = learner?.ageBand || '6-7';

  const canvasRef = useRef(null);
  const drawingRef = useRef(false);
  const promptShownAtRef = useRef(Date.now());
  const [prompts, setPrompts] = useState(FALLBACK_PROMPTS);
  const [strokes, setStrokes] = useState([]);
  const [color, setColor] = useState(COLORS[0]);
  const [promptIdx, setPromptIdx] = useState(0);
  const [writtenText, setWrittenText] = useState('');
  const [localPreview, setLocalPreview] = useState(null);
  const [result, setResult] = useState(null);
  const [paused, setPaused] = useState(false);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    let active = true;
    slateAPI.writingPrompts?.()
      .then((res) => {
        if (!active || !Array.isArray(res?.data) || res.data.length === 0) return;
        const normalized = res.data
          .filter((p) => p?.targetWord)
          .map((p) => {
            const word = String(p.targetWord).trim().toLowerCase();
            const meta = CUE_BY_WORD[word];
            return {
              questionId: p.questionId ?? null,
              letter: meta?.letter || word.charAt(0),
              word,
              cue: meta?.cue || p.promptText || `Trace and spell "${word}"`,
              band: p.band || band,
            };
          });
        if (normalized.length === 0) return;
        const matchingBand = normalized.filter((p) => p.band === band);
        const others = normalized.filter((p) => p.band !== band);
        setPrompts([...matchingBand, ...others]);
        setPromptIdx(0);
      })
      .catch(() => {
        // Keep local fallback prompts when offline or unseeded.
      });
    return () => { active = false; };
  }, [band]);

  const prompt = prompts[promptIdx % prompts.length] || FALLBACK_PROMPTS[0];
  const hasSomethingToCheck = strokes.some((st) => st.points.length > 1) || Boolean(writtenText.trim());

  useEffect(() => {
    promptShownAtRef.current = Date.now();
  }, [promptIdx, prompt.questionId, prompt.word]);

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

    // Ghost guide letter
    ctx.save();
    ctx.fillStyle = 'rgba(181, 38, 3, 0.14)';
    ctx.font = '800 130px "Plus Jakarta Sans", sans-serif';
    ctx.textAlign = 'center';
    ctx.textBaseline = 'middle';
    ctx.fillText(prompt.letter, canvas.width / 2, 118);
    ctx.restore();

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
  }, [strokes, promptIdx, prompt.letter]);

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
        strokeSummary: summarizeStrokes(strokes, prompt.letter),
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

  const nextLetter = () => {
    setPromptIdx((i) => (i + 1) % prompts.length);
    setStrokes([]);
    setWrittenText('');
    setResult(null);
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
            <span className="sl-pill sl-pill-hands">Trace “{prompt.letter}” for “{prompt.word}”</span>
            {result?.reversalDetected && (
              <span className="sl-pill sl-pill-star">Direction tip: check which side the round part is on!</span>
            )}
          </div>

          <p style={{ margin: 0, fontWeight: 700, color: 'var(--muted)' }}>{prompt.cue}</p>

          <canvas
            ref={canvasRef}
            width={520}
            height={230}
            aria-label={`Tracing pad for letter ${prompt.letter}`}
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
              Trace the letter or spell the word first, then check it!
            </p>
          )}

          {result && (
            result.correct ? (
              <div className="sl-good-box">
                <CheckCircle2 size={20} style={{ display: 'inline', marginRight: 8 }} aria-hidden="true" />
                {result.gentleHint}
                <div style={{ marginTop: 12 }}>
                  <button type="button" className="sl-btn sl-btn-primary" onClick={nextLetter}>Next letter</button>
                </div>
              </div>
            ) : (
              <div className="sl-hint-box">
                <div>{result.gentleHint}</div>
                {result.strokeTip && <div style={{ marginTop: 6, fontSize: '0.94rem' }}>{result.strokeTip}</div>}
              </div>
            )
          )}
        </section>
      </main>
    </div>
  );
}
