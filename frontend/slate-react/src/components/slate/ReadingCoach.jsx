import React, { useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Heart, Mic, MicOff, Volume2 } from 'lucide-react';
import { getSlateSession, slateAPI } from '../../services/api';
import './slate.css';

const SENTENCE_BY_WORD = {
  red: 'A red fox can hop fast',
  sun: 'The warm sun is up today',
  cat: 'The cat sat on the mat',
  hop: 'A red fox can hop fast',
  cake: 'Sam will bake a cake at home',
  cape: 'She put on a red cape',
  ship: 'We sail the boat to the ship',
  thin: 'She drew a thin shape on the phone',
  boat: 'We sail the boat to the ship',
  seed: 'Read the bright seed book on the beach',
  bright: 'Read the bright seed book on the beach',
  beach: 'Read the bright seed book on the beach',
};

const FALLBACK_PROMPTS_BY_BAND = {
  '4-5': [
    { questionId: null, targetWord: 'cat', sentence: 'The cat sat on the mat', band: '4-5', skillName: 'CVC Short Vowels' },
    { questionId: null, targetWord: 'hop', sentence: 'A red fox can hop fast', band: '4-5', skillName: 'CVC Short Vowels' },
    { questionId: null, targetWord: 'red', sentence: 'A red fox can hop fast', band: '4-5', skillName: 'Letter Sounds' },
  ],
  '6-7': [
    { questionId: null, targetWord: 'boat', sentence: 'We sail the boat to the ship', band: '6-7', skillName: 'Vowel Teams' },
    { questionId: null, targetWord: 'ship', sentence: 'We sail the boat to the ship', band: '6-7', skillName: 'Digraphs (sh, th, ch)' },
    { questionId: null, targetWord: 'cake', sentence: 'Sam will bake a cake at home', band: '6-7', skillName: 'Silent-E Words' },
  ],
  '8-9': [
    { questionId: null, targetWord: 'seed', sentence: 'Read the bright seed book on the beach', band: '8-9', skillName: 'Vowel Teams' },
    { questionId: null, targetWord: 'beach', sentence: 'Read the bright seed book on the beach', band: '8-9', skillName: 'Reading Fluency' },
    { questionId: null, targetWord: 'thin', sentence: 'She drew a thin shape on the phone', band: '8-9', skillName: 'Digraphs (sh, th, ch)' },
  ],
};

function speakWord(text, band) {
  if (typeof window === 'undefined' || !window.speechSynthesis) return;
  try {
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    utter.rate = band === '4-5' ? 0.78 : band === '6-7' ? 0.86 : 0.94;
    utter.pitch = 1.05;
    window.speechSynthesis.speak(utter);
  } catch {
    // Web Speech synthesis unavailable in this browser.
  }
}

export default function ReadingCoach() {
  const navigate = useNavigate();
  const learner = getSlateSession()?.child || null;
  const band = learner?.ageBand || '6-7';
  const fallbackPrompts = FALLBACK_PROMPTS_BY_BAND[band] || FALLBACK_PROMPTS_BY_BAND['6-7'];

  const [prompts, setPrompts] = useState(fallbackPrompts);
  const [promptIdx, setPromptIdx] = useState(0);
  const [listening, setListening] = useState(false);
  const [spokenInput, setSpokenInput] = useState('');
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [paused, setPaused] = useState(false);
  const recogRef = useRef(null);
  const promptShownAtRef = useRef(Date.now());

  useEffect(() => {
    let active = true;
    slateAPI.readingPrompts?.()
      .then((res) => {
        if (!active || !Array.isArray(res?.data) || res.data.length === 0) return;
        const normalized = res.data
          .filter((p) => p?.targetWord)
          .map((p) => {
            const word = String(p.targetWord).trim().toLowerCase();
            return {
              questionId: p.questionId ?? null,
              targetWord: word,
              sentence: SENTENCE_BY_WORD[word] || p.promptText || `Read aloud: ${word}`,
              band: p.band || band,
              skillName: p.skillName || 'Reading Practice',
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

  const activePrompt = prompts[promptIdx % prompts.length] || fallbackPrompts[0];
  const tokens = useMemo(() => activePrompt.sentence.split(' '), [activePrompt.sentence]);
  const targetWord = activePrompt.targetWord;

  useEffect(() => {
    promptShownAtRef.current = Date.now();
  }, [promptIdx, activePrompt.questionId, targetWord]);

  const checkWord = async (rawText) => {
    const text = String(rawText || '').trim();
    if (!text) return;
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

  const toggleMic = () => {
    const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
    if (!SpeechRecognition) {
      setResult({ correct: false, gentleHint: 'Mic reading isn’t available here — type the word you read below!' });
      return;
    }
    if (listening && recogRef.current) {
      recogRef.current.stop();
      setListening(false);
      return;
    }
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
    recog.onerror = () => setListening(false);
    recog.onend = () => setListening(false);
    recogRef.current = recog;
    setListening(true);
    recog.start();
  };

  const nextWord = () => {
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
          <button type="button" className="sl-btn sl-btn-ghost" style={{ minHeight: 44, padding: '8px 14px' }} onClick={() => navigate('/slate')}>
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
          <span className="sl-pill sl-pill-hands" style={{ alignSelf: 'flex-start' }}>
            Read aloud &amp; track every word
          </span>

          <p className="sl-question" aria-label="Sentence to read">
            {tokens.map((word, idx) => {
              const clean = word.toLowerCase().replace(/[^a-z]/g, '');
              const isActive = clean === targetWord;
              return (
                <button
                  key={`${word}-${idx}`}
                  type="button"
                  onClick={() => speakWord(clean, band)}
                  style={{
                    border: 0,
                    background: isActive ? '#ffe4d6' : 'transparent',
                    color: isActive ? '#b52603' : 'inherit',
                    borderRadius: 12,
                    padding: '4px 8px',
                    margin: '0 2px',
                    font: 'inherit',
                    cursor: 'pointer',
                  }}
                >
                  {word}
                </button>
              );
            })}
          </p>

          <div className="sl-manip-controls">
            <button type="button" className="sl-btn sl-btn-soft" onClick={() => speakWord(targetWord, band)}>
              <Volume2 size={20} aria-hidden="true" /> Hear “{targetWord}”
            </button>
            <button type="button" className="sl-btn sl-btn-primary" onClick={toggleMic} disabled={busy}>
              {listening ? <MicOff size={20} aria-hidden="true" /> : <Mic size={20} aria-hidden="true" />}
              {listening ? 'Listening… tap to stop' : 'Tap to read aloud'}
            </button>
          </div>

          <div style={{ display: 'flex', flexWrap: 'wrap', gap: 10 }}>
            <input
              type="text"
              className="sl-answer-input"
              style={{ flex: '1 1 220px' }}
              aria-label="Or type what you read"
              placeholder={`Try typing or reading "${targetWord}"`}
              value={spokenInput}
              onChange={(e) => setSpokenInput(e.target.value)}
            />
            <button type="button" className="sl-btn sl-btn-soft" disabled={busy || !spokenInput.trim()} onClick={() => checkWord(spokenInput)}>
              Check word
            </button>
          </div>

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
