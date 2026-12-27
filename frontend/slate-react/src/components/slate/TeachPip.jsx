import React, { useCallback, useEffect, useState } from 'react';
import { Volume2 } from 'lucide-react';
import { slateAPI } from '../../services/api';
import { PipSays } from './StudioKit';
import { canSpeak, speakText, toSpokenMath } from './speech';

const same = (a, b) => String(a).trim().toLowerCase() === String(b).trim().toLowerCase();

/** Pip gets something wrong and the child is the teacher: first put it right, then tell him how. Nothing is scored. */
export default function TeachPip({ lesson: first, autoRead, rate, onDone }) {
  const [lesson, setLesson] = useState(first);
  const [step, setStep] = useState('fix'); // fix | explain | done
  const [answer, setAnswer] = useState('');
  const [misses, setMisses] = useState(0);
  const [tried, setTried] = useState([]);
  const [busy, setBusy] = useState(false);

  const { example, retry, spelling } = lesson;
  const task = spelling ? `I tried to write the word ${example.rightAnswer}.` : `${toSpokenMath(example.question)} I said ${example.pipAnswer}.`;

  let says = 'I think I got this wrong. Can you put it right?';
  if (step === 'fix' && misses === 1) says = 'Hmm, not quite. Have one more try!';
  if (step === 'explain') {
    says = tried.length > 0 ? 'I tried that, and it didn’t work. What else could I do?'
      : misses > 1 ? `It was a tricky one! The answer is ${example.rightAnswer}. What should I remember?`
        : 'Oh, thank you! What should I remember next time?';
  }
  if (step === 'done') says = 'Now I get it! Look, I did this one all by myself. You’re a great teacher!';

  const speak = useCallback(() => {
    const parts = [says];
    if (step === 'fix' && misses === 0) parts.unshift(task);
    if (step === 'explain') parts.push(lesson.choices.join(' Or: '));
    speakText(parts.join(' '), rate);
  }, [says, step, misses, task, lesson, rate]);

  useEffect(() => { if (autoRead) speak(); }, [autoRead, speak]);

  const check = (e) => {
    e.preventDefault();
    if (!answer.trim()) return;
    if (same(answer, example.rightAnswer)) { setStep('explain'); return; }
    setMisses(misses + 1);
    setAnswer('');
    if (misses >= 1) setStep('explain'); // Two tries is enough: show it and carry on together.
  };

  const again = async () => {
    setBusy(true);
    try {
      const res = await slateAPI.teachPip();
      if (!res.data?.example) { onDone(); return; }
      setLesson(res.data);
      setStep('fix');
      setAnswer('');
      setMisses(0);
      setTried([]);
    } catch {
      onDone();
    } finally {
      setBusy(false);
    }
  };

  const shown = step === 'done' ? retry : example;
  const written = step === 'fix' ? example.pipAnswer : shown.rightAnswer;

  return (
    <section className="sl-card" aria-label="Teach Pip">
      <PipSays mood={step === 'fix' ? 'think' : 'happy'} tone={step === 'done' ? 'good' : 'say'}><span role="status">{says}</span></PipSays>

      <div className="sl-row sl-center">
        <div className="sl-pip-work">
          <span>{spelling ? <span className="sl-pip-picture" role="img" aria-label="The word’s picture">{shown.picture}</span> : shown.question}</span>
          <strong className={step === 'fix' ? 'is-wrong' : 'is-right'}>{written}</strong>
        </div>
        {canSpeak() && <button type="button" className="sl-icon-btn" aria-label="Hear it" onClick={speak}><Volume2 size={24} aria-hidden="true" /></button>}
      </div>
      {step === 'fix' && spelling && !canSpeak() && <p style={{ textAlign: 'center' }}>{task}</p>}

      {step === 'fix' && (
        <form className="sl-field" onSubmit={check}>
          <input type="text" className="sl-answer-input" aria-label="The right answer" placeholder="What should it be?" autoComplete="off" autoCapitalize="none" spellCheck={false} maxLength={12} inputMode={spelling ? 'text' : 'numeric'} value={answer} onChange={(e) => setAnswer(e.target.value)} />
          <button type="submit" className="sl-btn sl-btn-primary" disabled={!answer.trim()}>Show Pip</button>
        </form>
      )}

      {step === 'explain' && (
        <div className="sl-field" role="group" aria-label="What should Pip remember?">
          {lesson.choices.map((choice) => (
            <button key={choice} type="button" className="sl-btn" disabled={tried.includes(choice)} onClick={() => (choice === lesson.tip ? setStep('done') : setTried([...tried, choice]))}>{choice}</button>
          ))}
        </div>
      )}

      {step === 'done' && (
        <div className="sl-row sl-center">
          <button type="button" className="sl-btn sl-btn-primary" disabled={busy} onClick={again}>Teach Pip again</button>
          <button type="button" className="sl-btn" onClick={onDone}>All done</button>
        </div>
      )}
    </section>
  );
}
