import React, { useEffect, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Eraser, Heart, ImagePlus, Undo2 } from 'lucide-react';
import { getSlateSession, slateAPI } from '../../services/api';
import './slate.css';

const PROMPTS = [
  { letter: 'b', word: 'boy', cue: 'Tall bat down first, then bounce the ball to the right!' },
  { letter: 'd', word: 'dog', cue: 'Make the round curve to the left first, then the tall stick up!' },
  { letter: 'p', word: 'pen', cue: 'Straight line down, then hop around to the right!' },
  { letter: 'q', word: 'quit', cue: 'Curve left first, then drop the tail straight down!' },
];

const COLORS = ['#1e1b19', '#ff5a36', '#0284c7', '#10b981'];

export default function WritingStudio() {
  const navigate = useNavigate();
  const learner = getSlateSession()?.child || null;
  const band = learner?.ageBand || '6-7';

  const canvasRef = useRef(null);
  const drawingRef = useRef(false);
  const strokeStartRef = useRef(null);
  const [strokes, setStrokes] = useState([]);
  const [color, setColor] = useState(COLORS[0]);
  const [promptIdx, setPromptIdx] = useState(0);
  const [writtenText, setWrittenText] = useState('');
  const [strokeSummary, setStrokeSummary] = useState('');
  const [localPreview, setLocalPreview] = useState(null);
  const [result, setResult] = useState(null);
  const [paused, setPaused] = useState(false);
  const [busy, setBusy] = useState(false);

  const prompt = PROMPTS[promptIdx % PROMPTS.length];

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
  }, [strokes, promptIdx]);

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
    strokeStartRef.current = pt;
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

  const handleUp = (e) => {
    if (!drawingRef.current) return;
    drawingRef.current = false;
    const start = strokeStartRef.current;
    const end = getPoint(e);
    if (start && strokes.length === 0) {
      // First stroke directionality check (bat vs curve)
      const dx = end.x - start.x;
      const dy = end.y - start.y;
      if ((prompt.letter === 'b' || prompt.letter === 'p') && dx < -35 && Math.abs(dy) < 55) {
        setStrokeSummary('reversed');
      } else if ((prompt.letter === 'd' || prompt.letter === 'q') && dx > 35 && Math.abs(dy) < 55) {
        setStrokeSummary('reversed');
      } else {
        setStrokeSummary('forward');
      }
    }
  };

  const handleUndo = () => setStrokes((prev) => prev.slice(0, -1));
  const handleClear = () => {
    setStrokes([]);
    setStrokeSummary('');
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
    const text = writtenText.trim() || prompt.word;
    setBusy(true);
    try {
      const res = await slateAPI.checkWriting({
        targetWord: prompt.word,
        writtenText: text,
        strokeSummary,
      });
      setResult(res.data);
      if (res.data.sessionPaused) setPaused(true);
    } catch {
      setResult({ correct: false, gentleHint: 'Nice drawing! Let’s try spelling the word once more.' });
    } finally {
      setBusy(false);
    }
  };

  const nextLetter = () => {
    setPromptIdx((i) => (i + 1) % PROMPTS.length);
    setStrokes([]);
    setStrokeSummary('');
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
            {strokeSummary === 'reversed' && (
              <span className="sl-pill sl-pill-star">Direction tip: check the starting dot!</span>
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
              onChange={(e) => setWrittenText(e.target.value)}
            />
            <button type="button" className="sl-btn sl-btn-primary" disabled={busy} onClick={checkAttempt}>
              Check my writing
            </button>
          </div>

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
