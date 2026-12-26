import React from 'react';
import { ArrowLeft } from 'lucide-react';
import Pip from '../Pip';

/** Pieces every child screen shares: the top bar, Pip talking, and the calm pause. */
export function StudioHeader({ title, onBack, children }) {
  return (
    <header className="sl-top">
      {onBack && (
        <button type="button" className="sl-icon-btn" aria-label="Back to all activities" onClick={onBack}><ArrowLeft size={24} aria-hidden="true" /></button>
      )}
      <strong className="sl-title">{title}</strong>
      <div className="sl-top-right">{children}</div>
    </header>
  );
}

/** tone: say (default), good or hint. */
export function PipSays({ mood = 'hello', tone = 'say', children }) {
  return (
    <div className="sl-pip" role={tone === 'say' ? undefined : 'status'}>
      <Pip mood={mood} size={92} />
      <div className={`sl-${tone}-box`}>{children}</div>
      {tone === 'good' && <span className="sl-stars" aria-hidden="true">{[0, 1, 2, 3, 4].map((i) => <i key={i} />)}</span>}
    </div>
  );
}

export function PausedCard({ onExit }) {
  return (
    <section className="sl-calm-card" aria-label="Session paused">
      <Pip mood="rest" size={140} />
      <h1>It’s okay to pause.</h1>
      <p>Take a slow, deep breath. Then find a grown-up you trust for a hug or a chat.</p>
      <button type="button" className="sl-btn sl-btn-primary" onClick={onExit}>Return to Grown-up View</button>
    </section>
  );
}
