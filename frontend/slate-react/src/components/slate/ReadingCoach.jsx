import React, { useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ArrowLeft, CheckCircle2, Heart, Mic, MicOff, Volume2 } from 'lucide-react';
import { getSlateSession, slateAPI } from '../../services/api';
import './slate.css';

const STORIES_BY_BAND = {
  '4-5': [
    { sentence: 'The cat sat on the mat', words: ['cat', 'sat', 'mat'] },
    { sentence: 'A red fox can hop fast', words: ['fox', 'hop', 'red'] },
  ],
  '6-7': [
    { sentence: 'We sail the boat to the ship', words: ['boat', 'ship', 'sail'] },
    { sentence: 'Sam will bake a cake at home', words: ['bake', 'cake', 'home'] },
  ],
  '8-9': [
    { sentence: 'Read the bright seed book on the beach', words: ['read', 'seed', 'beach'] },
    { sentence: 'She drew a thin shape on the phone', words: ['thin', 'shape', 'phone'] },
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
  const stories = STORIES_BY_BAND[band] || STORIES_BY_BAND['6-7'];

  const [storyIdx, setStoryIdx] = useState(0);
  const [wordIdx, setWordIdx] = useState(0);
  const [listening, setListening] = useState(false);
  const [spokenInput, setSpokenInput] = useState('');
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [paused, setPaused] = useState(false);
  const recogRef = useRef(null);

  const story = stories[storyIdx % stories.length];
  const tokens = useMemo(() => story.sentence.split(' '), [story.sentence]);
  const targetWord = story.words[wordIdx % story.words.length];

  const checkWord = async (rawText) => {
    const text = String(rawText || '').trim();
    if (!text) return;
    setBusy(true);
    try {
      const res = await slateAPI.checkReading({ targetWord, spokenText: text });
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
    if (wordIdx + 1 < story.words.length) {
      setWordIdx(wordIdx + 1);
    } else {
      setStoryIdx((storyIdx + 1) % stories.length);
      setWordIdx(0);
    }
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
