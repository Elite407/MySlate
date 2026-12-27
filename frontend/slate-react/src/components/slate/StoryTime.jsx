import React, { useEffect, useState } from 'react';
import { ArrowLeft, ArrowRight, Volume2 } from 'lucide-react';
import { PipSays } from './StudioKit';
import { canSpeak, isAutoReadOn, speakText, stopSpeaking } from './speech';

/** The child reads; Pip only helps with a word or a page when asked, and asks one question at the end. */
export default function StoryTime({ stories, rate }) {
  const [story, setStory] = useState(null);
  const [page, setPage] = useState(0);
  const [picked, setPicked] = useState([]);

  const open = (next) => { setStory(next); setPage(0); setPicked([]); };
  const atQuestion = story && page === story.pages.length;
  const right = atQuestion && picked.includes(story.answer);

  const says = !story ? 'Which story shall we read?'
    : !atQuestion ? 'You read it to me! Tap a word if you get stuck.'
      : right ? 'Yes! What lovely reading.'
        : picked.length > 0 ? 'Hmm, have another look at the story.' : story.question;

  useEffect(() => {
    if ((!story || atQuestion) && isAutoReadOn()) speakText(says, rate);
    else stopSpeaking();
  }, [says, story, atQuestion, rate]);
  useEffect(() => stopSpeaking, []);

  if (!story) {
    return (
      <>
        <PipSays>{says}</PipSays>
        <div className="sl-story-grid">
          {stories.map((s) => (
            <button key={s.id} type="button" className="sl-story-card" onClick={() => open(s)}>
              <span aria-hidden="true">{s.picture}</span><b>{s.title}</b>
            </button>
          ))}
        </div>
      </>
    );
  }

  const [picture, sentence] = story.pages[page] || [story.picture, ''];

  return (
    <section className="sl-card" aria-label={story.title}>
      <PipSays mood={right ? 'happy' : atQuestion && picked.length > 0 ? 'think' : 'hello'} tone={right ? 'good' : 'say'}><span role="status">{says}</span></PipSays>
      <span className="sl-story-picture" aria-hidden="true">{picture}</span>

      {atQuestion ? (
        <div className="sl-options" role="group" aria-label={story.question}>
          {story.choices.map((choice) => (
            <button key={choice} type="button" className={`sl-option ${right && choice === story.answer ? 'is-picked' : ''}`} disabled={right || picked.includes(choice)} onClick={() => setPicked([...picked, choice])}>{choice}</button>
          ))}
        </div>
      ) : (
        <p className="sl-sentence" aria-label="Story page">
          {sentence.split(' ').map((word, i) => (
            <button key={`${page}-${i}`} type="button" className="sl-word is-story" aria-label={`Hear ${word}`} onClick={() => speakText(word.replace(/[^A-Za-z]/g, ''), rate)}>{word}</button>
          ))}
        </p>
      )}

      {right ? (
        <button type="button" className="sl-btn sl-btn-primary" onClick={() => setStory(null)}>Pick another story</button>
      ) : (
        <div className="sl-row sl-center">
          <button type="button" className="sl-btn" onClick={() => (page === 0 ? setStory(null) : setPage(page - 1))}><ArrowLeft size={22} aria-hidden="true" /> Back</button>
          {canSpeak() && !atQuestion && <button type="button" className="sl-btn" onClick={() => speakText(sentence, rate)}><Volume2 size={22} aria-hidden="true" /> Read it to me</button>}
          {!atQuestion && <button type="button" className="sl-btn sl-btn-primary" onClick={() => setPage(page + 1)}>Next <ArrowRight size={22} aria-hidden="true" /></button>}
        </div>
      )}
      {!atQuestion && <p className="sl-story-count">Page {page + 1} of {story.pages.length}</p>}
    </section>
  );
}
