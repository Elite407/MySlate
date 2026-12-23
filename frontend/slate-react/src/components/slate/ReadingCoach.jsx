import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import {
  ArrowLeft,
  BookOpen,
  CheckCircle2,
  ChevronLeft,
  ChevronRight,
  Heart,
  Info,
  Mic,
  MicOff,
  Sparkles,
  Volume2,
} from 'lucide-react';
import { getSlateSession, slateAPI } from '../../services/api';
import {
  buildBlendSequence,
  buildTrackedTokens,
  computeMicNotice,
  getBandFallbackPrompts,
  getBandPace,
  normalizeBand,
  normalizeReadingPrompt,
  splitIntoPhonemeChunks,
} from './readingPhonics';
import './slate.css';

const CHUNK_STYLES = {
  digraph: {
    background: '#e0f2fe',
    color: '#0369a1',
    border: '2px solid #bae6fd',
  },
  'vowel-team': {
    background: '#fef3c7',
    color: '#92400e',
    border: '2px solid #fde68a',
  },
  'silent-e': {
    background: '#ede9fe',
    color: '#5b21b6',
    border: '2px dashed #c4b5fd',
  },
  letter: {
    background: '#faf2ee',
    color: '#5b403a',
    border: '2px solid #e8d6ca',
  },
};

function speakText(text, rate = 0.86, onEnd) {
  if (!text || typeof window === 'undefined' || !window.speechSynthesis) {
    return false;
  }
  try {
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    utter.rate = rate;
    utter.pitch = 1.05;
    if (typeof onEnd === 'function') {
      utter.onend = onEnd;
      utter.onerror = onEnd;
    }
    window.speechSynthesis.speak(utter);
    return true;
  } catch {
    return false;
  }
}

export default function ReadingCoach() {
  const navigate = useNavigate();
  const learner = getSlateSession()?.child || null;
  const band = normalizeBand(learner?.ageBand);
  const fallbackPrompts = useMemo(() => getBandFallbackPrompts(band), [band]);
  const micNotice = useMemo(() => computeMicNotice(), []);

  const [prompts, setPrompts] = useState(fallbackPrompts);
  const [promptIdx, setPromptIdx] = useState(0);
  const [cursorIdx, setCursorIdx] = useState(0);
  const [activeChunkIdx, setActiveChunkIdx] = useState(null);
  const [isBlending, setIsBlending] = useState(false);
  const [listening, setListening] = useState(false);
  const [spokenInput, setSpokenInput] = useState('');
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [paused, setPaused] = useState(false);
  const recogRef = useRef(null);
  const blendTimersRef = useRef([]);
  const promptShownAtRef = useRef(Date.now());

  const cancelBlending = useCallback(() => {
    blendTimersRef.current.forEach((id) => clearTimeout(id));
    blendTimersRef.current = [];
    setIsBlending(false);
    setActiveChunkIdx(null);
    if (typeof window !== 'undefined' && window.speechSynthesis) {
      try {
        window.speechSynthesis.cancel();
      } catch {
        // Ignore browser speech cancel errors.
      }
    }
  }, []);

  useEffect(() => {
    setPrompts(fallbackPrompts);
    setPromptIdx(0);
  }, [fallbackPrompts]);

  useEffect(() => {
    let active = true;
    slateAPI.readingPrompts?.()
      .then((res) => {
        if (!active || !Array.isArray(res?.data) || res.data.length === 0) return;
        const normalized = res.data
          .map((item) => normalizeReadingPrompt(item, band))
          .filter(Boolean);
        if (normalized.length === 0) return;
        const matchingBand = normalized.filter((p) => p.band === band);
        const others = normalized.filter((p) => p.band !== band);
        setPrompts([...matchingBand, ...others]);
        setPromptIdx(0);
      })
      .catch(() => {
        // Keep local decodable story prompts when offline or unseeded.
      });
    return () => { active = false; };
  }, [band]);

  const activePrompt = prompts[promptIdx % prompts.length] || fallbackPrompts[0];
  const targetWord = activePrompt.targetWord;
  const tokens = useMemo(
    () => buildTrackedTokens(activePrompt.sentence, targetWord),
    [activePrompt.sentence, targetWord],
  );
  const targetTokenIdx = useMemo(() => {
    const found = tokens.findIndex((t) => t.isTarget);
    return found >= 0 ? found : 0;
  }, [tokens]);

  useEffect(() => {
    promptShownAtRef.current = Date.now();
    cancelBlending();
    setCursorIdx(targetTokenIdx);
  }, [promptIdx, activePrompt.questionId, targetWord, targetTokenIdx, cancelBlending]);

  useEffect(() => () => {
    blendTimersRef.current.forEach((id) => clearTimeout(id));
    blendTimersRef.current = [];
    if (recogRef.current) {
      try {
        recogRef.current.stop();
      } catch {
        // Ignore stop errors during unmount.
      }
    }
    if (typeof window !== 'undefined' && window.speechSynthesis) {
      try {
        window.speechSynthesis.cancel();
      } catch {
        // Ignore cancel errors during unmount.
      }
    }
  }, []);

  const safeCursorIdx = tokens.length > 0 ? Math.min(cursorIdx, tokens.length - 1) : 0;
  const focusedToken = tokens[safeCursorIdx] || null;
  const focusedWord = focusedToken?.clean || targetWord;
  const chunks = useMemo(() => splitIntoPhonemeChunks(focusedWord), [focusedWord]);
  const hasSpecialChunk = chunks.some((c) => c.kind !== 'letter');
  const progressPct = tokens.length > 0 ? Math.round(((safeCursorIdx + 1) / tokens.length) * 100) : 0;

  const focusAndSpeakWord = (idx) => {
    const token = tokens[idx];
    if (!token) return;
    cancelBlending();
    setCursorIdx(idx);
    if (token.clean) speakText(token.clean, getBandPace(band, 'word'));
  };

  const stepCursor = (delta) => {
    if (tokens.length === 0) return;
    const nextIdx = Math.max(0, Math.min(tokens.length - 1, safeCursorIdx + delta));
    focusAndSpeakWord(nextIdx);
  };

  const speakChunk = (chunk, idx) => {
    cancelBlending();
    setActiveChunkIdx(idx);
    const phrase = chunk.spoken ? chunk.say : 'silent e';
    speakText(phrase, getBandPace(band, 'blend'));
    const clearId = setTimeout(() => setActiveChunkIdx(null), 700);
    blendTimersRef.current.push(clearId);
  };

  const soundItOut = () => {
    if (isBlending) {
      cancelBlending();
      return;
    }
    const sequence = buildBlendSequence(focusedWord);
    if (sequence.length === 0) return;

    cancelBlending();
    setIsBlending(true);
    const blendRate = getBandPace(band, 'blend');
    const stepMs = band === '4-5' ? 820 : band === '6-7' ? 720 : 620;

    sequence.forEach((step, order) => {
      const id = setTimeout(() => {
        setActiveChunkIdx(step.chunkIndex);
        speakText(step.say, blendRate);
      }, order * stepMs);
      blendTimersRef.current.push(id);
    });

    const blendWholeId = setTimeout(() => {
      setActiveChunkIdx(null);
      speakText(focusedWord, getBandPace(band, 'word'));
    }, sequence.length * stepMs + 180);
    blendTimersRef.current.push(blendWholeId);

    const finishId = setTimeout(() => {
      setIsBlending(false);
    }, sequence.length * stepMs + 1000);
    blendTimersRef.current.push(finishId);
  };

  const checkWord = async (rawText) => {
    const text = String(rawText || '').trim();
    if (!text) return;
    cancelBlending();
    const responseSeconds = Math.max(1, Math.min(3600, Math.round((Date.now() - promptShownAtRef.current) / 1000)));
    setBusy(true);
    try {
      const payload = { targetWord, spokenText: text, responseSeconds };
      if (activePrompt.questionId != null) {
        payload.questionId = activePrompt.questionId;
      }
      const res = await slateAPI.checkReading(payload);
      setResult(res.data);
      if (res.data.sessionPaused) setPaused(true);
    } catch {
      setResult({ correct: false, gentleHint: 'Let’s try reading that word once more!' });
    } finally {
      setBusy(false);
    }
  };

  const handleFormSubmit = (e) => {
    e.preventDefault();
    if (busy || !spokenInput.trim()) return;
    checkWord(spokenInput);
  };

  const toggleMic = () => {
    cancelBlending();
    const SpeechRecognition =
      typeof window !== 'undefined' ? (window.SpeechRecognition || window.webkitSpeechRecognition) : null;
    if (!SpeechRecognition) {
      setResult({
        correct: false,
        gentleHint: 'Mic reading isn’t available here — read aloud with a grown-up and type the word below!',
      });
      return;
    }
    if (listening && recogRef.current) {
      try {
        recogRef.current.stop();
      } catch {
        // Ignore stop errors.
      }
      setListening(false);
      return;
    }
    try {
      const recog = new SpeechRecognition();
      recog.lang = 'en-US';
      recog.interimResults = false;
      recog.maxAlternatives = 1;
      recog.onresult = (event) => {
        const transcript = event.results?.[0]?.[0]?.transcript || '';
        setSpokenInput(transcript);
        setListening(false);
        checkWord(transcript);
      };
      recog.onerror = (event) => {
        setListening(false);
        if (event?.error === 'not-allowed' || event?.error === 'service-not-allowed') {
          setResult({
            correct: false,
            gentleHint: 'Microphone permission is off — you can read aloud with a grown-up and type the word below!',
          });
        }
      };
      recog.onend = () => setListening(false);
      recogRef.current = recog;
      setListening(true);
      recog.start();
    } catch {
      setListening(false);
      setResult({
        correct: false,
        gentleHint: 'We couldn’t start the mic right now — type the word you read below!',
      });
    }
  };

  const nextWord = () => {
    cancelBlending();
    setResult(null);
    setSpokenInput('');
    setPromptIdx((idx) => (idx + 1) % prompts.length);
  };

  if (paused) {
    return (
      <main className="sl-shell">
        <div className="sl-main" style={{ justifyContent: 'center' }}>
          <section className="sl-calm-card">
            <Heart size={48} color="#0f766e" aria-hidden="true" />
            <h1 style={{ margin: 0, fontSize: '2rem', fontWeight: 800 }}>It’s okay to pause.</h1>
            <p style={{ margin: 0, maxWidth: 440, color: '#115e59', fontWeight: 600 }}>
              We stopped right here. Grab a grown-up if you’d like a cozy break or a hug.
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
          <button
            type="button"
            className="sl-btn sl-btn-ghost"
            style={{ minHeight: 44, padding: '8px 14px' }}
            onClick={() => navigate('/slate')}
          >
            <ArrowLeft size={16} aria-hidden="true" /> Studio
          </button>
          <div>
            <strong>Reading Coach</strong>
            <small>Ages {band} · No audio saved</small>
          </div>
        </div>
      </header>

      <main className="sl-main">
        <section className="sl-card">
          <div className="sl-badge-row" style={{ justifyContent: 'space-between' }}>
            <div className="sl-badge-row">
              <span className="sl-pill sl-pill-hands">
                Read aloud &amp; track every word
              </span>
              {activePrompt.storyTitle && (
                <span className="sl-pill">
                  <BookOpen size={14} aria-hidden="true" /> {activePrompt.storyTitle}
                </span>
              )}
            </div>
            {activePrompt.skillName && (
              <span className="sl-pill sl-pill-star">{activePrompt.skillName}</span>
            )}
          </div>

          <div className="sl-progress-wrap" aria-label="Word reading progress">
            <div className="sl-progress-meta">
              <span>Tap any word to hear it &amp; see its sounds</span>
              <span>Word {tokens.length > 0 ? safeCursorIdx + 1 : 0} of {tokens.length}</span>
            </div>
            <div
              className="sl-progress-bar"
              role="progressbar"
              aria-valuemin={0}
              aria-valuemax={tokens.length}
              aria-valuenow={tokens.length > 0 ? safeCursorIdx + 1 : 0}
              aria-label="Sentence cursor progress"
            >
              <i style={{ width: `${progressPct}%` }} />
            </div>
          </div>

          <p className="sl-question" aria-label="Sentence to read" style={{ display: 'flex', flexWrap: 'wrap', gap: 6, alignItems: 'center' }}>
            {tokens.map((token) => {
              const isCursor = token.index === safeCursorIdx;
              const isTarget = token.isTarget;
              return (
                <button
                  key={`${token.text}-${token.index}`}
                  type="button"
                  onClick={() => focusAndSpeakWord(token.index)}
                  aria-current={isCursor ? 'step' : undefined}
                  aria-label={`${token.text}${isTarget ? ' (target word)' : ''}`}
                  style={{
                    border: isCursor
                      ? '3px solid #ff5a36'
                      : isTarget
                        ? '2px solid #ffb89e'
                        : '2px solid transparent',
                    background: isTarget
                      ? '#ffe4d6'
                      : isCursor
                        ? '#e0f2fe'
                        : 'transparent',
                    color: isTarget
                      ? '#b52603'
                      : isCursor
                        ? '#0369a1'
                        : 'inherit',
                    borderRadius: 14,
                    padding: '4px 10px',
                    font: 'inherit',
                    cursor: 'pointer',
                    boxShadow: isCursor ? '0 4px 12px rgba(255, 90, 54, 0.2)' : 'none',
                    transform: isCursor ? 'translateY(-1px)' : 'none',
                    transition: 'background 0.15s ease, border-color 0.15s ease, transform 0.15s ease',
                  }}
                >
                  {token.text}
                </button>
              );
            })}
          </p>

          {tokens.length > 1 && (
            <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, alignItems: 'center' }}>
              <button
                type="button"
                className="sl-mini-btn"
                aria-label="Move cursor back"
                disabled={safeCursorIdx <= 0}
                onClick={() => stepCursor(-1)}
                style={{ display: 'inline-flex', alignItems: 'center', gap: 4, opacity: safeCursorIdx <= 0 ? 0.45 : 1 }}
              >
                <ChevronLeft size={16} aria-hidden="true" /> Back
              </button>
              <button
                type="button"
                className="sl-mini-btn"
                aria-label="Move cursor forward"
                disabled={safeCursorIdx >= tokens.length - 1}
                onClick={() => stepCursor(1)}
                style={{ display: 'inline-flex', alignItems: 'center', gap: 4, opacity: safeCursorIdx >= tokens.length - 1 ? 0.45 : 1 }}
              >
                Forward <ChevronRight size={16} aria-hidden="true" />
              </button>
              {focusedWord !== targetWord && (
                <button
                  type="button"
                  className="sl-mini-btn"
                  onClick={() => focusAndSpeakWord(targetTokenIdx)}
                  style={{ borderColor: '#ffb89e', color: '#b52603', background: '#fff1e8' }}
                >
                  Back to “{targetWord}”
                </button>
              )}
            </div>
          )}

          {chunks.length > 0 && (
            <div
              aria-label={`Sound chunks for ${focusedWord}`}
              style={{
                background: '#faf2ee',
                border: '2px solid #f0e3da',
                borderRadius: 22,
                padding: '14px 16px',
                display: 'flex',
                flexDirection: 'column',
                gap: 10,
              }}
            >
              <div style={{ display: 'flex', flexWrap: 'wrap', justifyContent: 'space-between', alignItems: 'center', gap: 8 }}>
                <span style={{ fontSize: '0.9rem', fontWeight: 800, color: '#5b403a' }}>
                  Sound chunks in “{focusedWord}”
                </span>
                {hasSpecialChunk && (
                  <span style={{ fontSize: '0.78rem', fontWeight: 700, color: '#5b403a' }}>
                    Tap any chunk to hear its sound
                  </span>
                )}
              </div>

              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 8, alignItems: 'center' }}>
                {chunks.map((chunk, idx) => {
                  const styleSpec = CHUNK_STYLES[chunk.kind] || CHUNK_STYLES.letter;
                  const isHighlighted = activeChunkIdx === idx;
                  return (
                    <button
                      key={`${focusedWord}-${chunk.text}-${idx}`}
                      type="button"
                      onClick={() => speakChunk(chunk, idx)}
                      aria-label={`${chunk.text}${chunk.kind !== 'letter' ? ` (${chunk.label})` : ''}`}
                      style={{
                        ...styleSpec,
                        minWidth: chunk.kind === 'letter' ? 46 : 64,
                        minHeight: 54,
                        borderRadius: 16,
                        padding: '6px 12px',
                        display: 'inline-flex',
                        flexDirection: 'column',
                        alignItems: 'center',
                        justifyContent: 'center',
                        gap: 2,
                        cursor: 'pointer',
                        font: 'inherit',
                        transform: isHighlighted ? 'scale(1.08) translateY(-2px)' : 'none',
                        boxShadow: isHighlighted ? '0 0 0 3px #ff5a36' : 'none',
                        transition: 'transform 0.14s ease, box-shadow 0.14s ease',
                      }}
                    >
                      <span style={{ fontSize: '1.25rem', fontWeight: 800, lineHeight: 1.1 }}>
                        {chunk.text}
                      </span>
                      {chunk.kind !== 'letter' && (
                        <span style={{ fontSize: '0.68rem', fontWeight: 800, opacity: 0.9, letterSpacing: '0.02em' }}>
                          {chunk.label}
                        </span>
                      )}
                    </button>
                  );
                })}
              </div>
            </div>
          )}

          <div className="sl-manip-controls">
            <button
              type="button"
              className="sl-btn sl-btn-soft"
              onClick={() => {
                cancelBlending();
                speakText(targetWord, getBandPace(band, 'word'));
              }}
            >
              <Volume2 size={20} aria-hidden="true" /> Hear “{targetWord}”
            </button>
            <button
              type="button"
              className={`sl-btn ${band === '4-5' ? 'sl-btn-primary' : 'sl-btn-ghost'}`}
              onClick={soundItOut}
              disabled={chunks.length === 0}
            >
              <Sparkles size={20} aria-hidden="true" /> {isBlending ? 'Stop sounding out' : 'Sound it out'}
            </button>
            <button
              type="button"
              className={`sl-btn ${band === '4-5' ? 'sl-btn-soft' : 'sl-btn-primary'}`}
              onClick={toggleMic}
              disabled={busy}
            >
              {listening ? <MicOff size={20} aria-hidden="true" /> : <Mic size={20} aria-hidden="true" />}
              {listening ? 'Listening… tap to stop' : 'Tap to read aloud'}
            </button>
          </div>

          <form onSubmit={handleFormSubmit} style={{ display: 'flex', flexWrap: 'wrap', gap: 10 }}>
            <input
              type="text"
              className="sl-answer-input"
              style={{ flex: '1 1 220px' }}
              aria-label="Or type what you read"
              placeholder={`Try typing or reading "${targetWord}"`}
              value={spokenInput}
              autoComplete="off"
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              onChange={(e) => setSpokenInput(e.target.value)}
            />
            <button
              type="submit"
              className="sl-btn sl-btn-soft"
              disabled={busy || !spokenInput.trim()}
            >
              Check word
            </button>
          </form>

          <aside
            role="note"
            aria-label={micNotice.title}
            style={{
              background: micNotice.tone === 'fallback' ? '#f0f9f7' : '#fff7ed',
              border: micNotice.tone === 'fallback' ? '1.5px solid #bfe5dc' : '1.5px solid #fed7aa',
              color: micNotice.tone === 'fallback' ? '#115e59' : '#9a3412',
              borderRadius: 18,
              padding: '12px 16px',
              display: 'flex',
              alignItems: 'flex-start',
              gap: 10,
              fontSize: '0.9rem',
              lineHeight: 1.45,
              fontWeight: 600,
            }}
          >
            <Info size={18} style={{ flexShrink: 0, marginTop: 2 }} aria-hidden="true" />
            <div>
              <strong style={{ display: 'block', fontWeight: 800 }}>{micNotice.title}</strong>
              <span>{micNotice.message}</span>
              {micNotice.audioHint && (
                <span style={{ display: 'block', marginTop: 4 }}>{micNotice.audioHint}</span>
              )}
            </div>
          </aside>

          {result && (
            result.correct ? (
              <div className="sl-good-box">
                <CheckCircle2 size={20} style={{ display: 'inline', marginRight: 8 }} aria-hidden="true" />
                {result.gentleHint}
                <div style={{ marginTop: 12 }}>
                  <button type="button" className="sl-btn sl-btn-primary" onClick={nextWord}>Next word</button>
                </div>
              </div>
            ) : (
              <div className="sl-hint-box">
                <div>{result.gentleHint}</div>
                {result.phonemeTip && <div style={{ marginTop: 6, fontSize: '0.94rem', opacity: 0.9 }}>{result.phonemeTip}</div>}
              </div>
            )
          )}
        </section>
      </main>
    </div>
  );
}
