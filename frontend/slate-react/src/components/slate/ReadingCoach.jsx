import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { BookOpen, Mic, MicOff, Sparkles, Volume2 } from 'lucide-react';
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
import HomeHint from './HomeHint';
import { nextPromptIndex, promptKey } from './promptQueue';
import { speakText, stopSpeaking } from './speech';
import { readableStories } from './stories';
import StoryTime from './StoryTime';
import { PausedCard, PipSays, StudioHeader } from './StudioKit';
import './slate.css';

export default function ReadingCoach() {
  const navigate = useNavigate();
  const learner = getSlateSession()?.child || null;
  const band = normalizeBand(learner?.ageBand);
  const fallbackPrompts = useMemo(() => getBandFallbackPrompts(band), [band]);
  const micNotice = useMemo(() => computeMicNotice(), []);

  const [prompts, setPrompts] = useState(fallbackPrompts);
  const [ready, setReady] = useState(false);
  const [promptIdx, setPromptIdx] = useState(0);
  const [cursorIdx, setCursorIdx] = useState(0);
  const [activeChunkIdx, setActiveChunkIdx] = useState(null);
  const [isBlending, setIsBlending] = useState(false);
  const [listening, setListening] = useState(false);
  const [spokenInput, setSpokenInput] = useState('');
  const [result, setResult] = useState(null);
  const [busy, setBusy] = useState(false);
  const [paused, setPaused] = useState(false);
  const [stories, setStories] = useState([]);
  const [inStories, setInStories] = useState(false);
  const recogRef = useRef(null);
  const blendTimersRef = useRef([]);
  const seenRef = useRef([]);
  const promptShownAtRef = useRef(Date.now());

  const cancelBlending = useCallback(() => {
    blendTimersRef.current.forEach((id) => clearTimeout(id));
    blendTimersRef.current = [];
    setIsBlending(false);
    setActiveChunkIdx(null);
    stopSpeaking();
  }, []);

  useEffect(() => {
    setPrompts(fallbackPrompts);
    setPromptIdx(0);
  }, [fallbackPrompts]);

  /** The server's best-first list for this child, or null to keep the prompts already on screen. */
  const loadPrompts = useCallback(async () => {
    try {
      const res = await slateAPI.readingPrompts();
      const normalized = (Array.isArray(res?.data) ? res.data : [])
        .map((item) => normalizeReadingPrompt(item, band))
        .filter(Boolean);
      return normalized.length > 0 ? normalized : null;
    } catch {
      return null; // Offline or unseeded: keep the local decodable stories.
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

  // Stories open once this child has learned the sounds in them. Without them, word practice carries on.
  useEffect(() => {
    let active = true;
    slateAPI.island().then((res) => active && setStories(readableStories(res.data))).catch(() => {});
    return () => { active = false; };
  }, []);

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
    stopSpeaking();
  }, []);

  const safeCursorIdx = tokens.length > 0 ? Math.min(cursorIdx, tokens.length - 1) : 0;
  const focusedToken = tokens[safeCursorIdx] || null;
  const focusedWord = focusedToken?.clean || targetWord;
  const chunks = useMemo(() => splitIntoPhonemeChunks(focusedWord), [focusedWord]);

  const focusAndSpeakWord = (idx) => {
    const token = tokens[idx];
    if (!token) return;
    cancelBlending();
    setCursorIdx(idx);
    if (token.clean) speakText(token.clean, getBandPace(band, 'word'));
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
        gentleHint: 'I can’t hear you on this device. Read it out loud, then type the word below.',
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
            gentleHint: 'The microphone is switched off. Read it out loud, then type the word below.',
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
        gentleHint: 'I couldn’t hear that. Read it out loud, then type the word below.',
      });
    }
  };

  const nextWord = async () => {
    cancelBlending();
    seenRef.current.push(promptKey(activePrompt));
    setBusy(true);
    // The last answer changed what this child should practise, so ask for a fresh order.
    const latest = (await loadPrompts()) || prompts;
    setPrompts(latest);
    setPromptIdx(nextPromptIndex(latest, seenRef.current));
    setResult(null);
    setSpokenInput('');
    setBusy(false);
  };

  if (paused) {
    return <main className="sl-shell"><div className="sl-main"><PausedCard onExit={() => navigate('/parent')} /></div></main>;
  }

  // Wait for this child's own list, so the first word never changes under them.
  if (!ready) {
    return (
      <div className="sl-shell">
        <StudioHeader title="Reading" onBack={() => navigate('/slate')} />
        <main className="sl-main"><PipSays>Let me find a good one for you…</PipSays></main>
      </div>
    );
  }

  if (inStories) {
    return (
      <div className="sl-shell">
        <StudioHeader title="Stories" onBack={() => setInStories(false)} />
        <main className="sl-main"><StoryTime stories={stories} rate={getBandPace(band, 'word')} /></main>
      </div>
    );
  }

  const done = Boolean(result?.correct);

  return (
    <div className="sl-shell">
      <StudioHeader title="Reading" onBack={() => navigate('/slate')} />

      <main className="sl-main">
        {stories.length > 0 && (
          <button type="button" className="sl-btn" onClick={() => { cancelBlending(); recogRef.current?.abort?.(); setInStories(true); }}>
            <BookOpen size={24} aria-hidden="true" /> Read a story
          </button>
        )}
        <section className="sl-card">
          {result
            ? <PipSays mood={done ? 'happy' : 'think'} tone={done ? 'good' : 'hint'}>{result.gentleHint}</PipSays>
            : <PipSays>{listening ? 'I’m listening…' : 'Can you read the big word?'}</PipSays>}

          {result && !done && !result.guardrailBlocked && <HomeHint tag={result.misconceptionTag} language={learner?.hintLanguage} rate={getBandPace(band, 'word')} />}

          <p className="sl-sentence" aria-label="Sentence to read">
            {tokens.map((token) => (
              <button
                key={`${token.text}-${token.index}`}
                type="button"
                className={`sl-word ${token.isTarget ? 'is-target' : ''} ${token.index === safeCursorIdx ? 'is-here' : ''}`}
                aria-label={`Hear ${token.text}${token.isTarget ? ' (the big word)' : ''}`}
                onClick={() => focusAndSpeakWord(token.index)}
              >
                {token.text}
              </button>
            ))}
          </p>

          <div className="sl-chunks" role="group" aria-label={`Sounds in ${focusedWord}`}>
            {chunks.map((chunk, idx) => (
              <button
                key={`${focusedWord}-${chunk.text}-${idx}`}
                type="button"
                className={`sl-chunk is-${chunk.kind} ${activeChunkIdx === idx ? 'is-now' : ''}`}
                aria-label={`${chunk.text}${chunk.kind !== 'letter' ? ` (${chunk.label})` : ''}`}
                onClick={() => speakChunk(chunk, idx)}
              >
                {chunk.text}
              </button>
            ))}
          </div>

          {done ? (
            <button type="button" className="sl-btn sl-btn-primary" disabled={busy} onClick={nextWord}>Next word</button>
          ) : (
            <>
              <div className="sl-actions3">
                <button type="button" className="sl-btn" onClick={() => { cancelBlending(); speakText(targetWord, getBandPace(band, 'word')); }}>
                  <Volume2 size={28} aria-hidden="true" /> Hear “{targetWord}”
                </button>
                <button type="button" className="sl-btn" onClick={soundItOut} disabled={chunks.length === 0}>
                  <Sparkles size={28} aria-hidden="true" /> {isBlending ? 'Stop' : 'Sound it out'}
                </button>
                <button type="button" className={`sl-btn sl-btn-primary ${listening ? 'is-listening' : ''}`} onClick={toggleMic} disabled={busy}>
                  {listening ? <MicOff size={28} aria-hidden="true" /> : <Mic size={28} aria-hidden="true" />} {listening ? 'Stop' : 'I’ll read it'}
                </button>
              </div>

              <details className="sl-more" open={!micNotice.supported}>
                <summary>Type it instead</summary>
                <form className="sl-more-body" onSubmit={handleFormSubmit}>
                  <div className="sl-row">
                    <input type="text" className="sl-answer-input" style={{ flex: '1 1 200px' }} aria-label="Or type what you read" placeholder="Type the big word" value={spokenInput} autoComplete="off" autoCapitalize="none" autoCorrect="off" spellCheck={false} onChange={(e) => setSpokenInput(e.target.value)} />
                    <button type="submit" className="sl-btn" disabled={busy || !spokenInput.trim()}>Check word</button>
                  </div>
                  <p>For grown-ups: {micNotice.message} {micNotice.audioHint}</p>
                </form>
              </details>

              {result && <button type="button" className="sl-mini-btn" style={{ alignSelf: 'flex-start' }} disabled={busy} onClick={nextWord}>Try a different word</button>}
            </>
          )}
        </section>
      </main>
    </div>
  );
}
