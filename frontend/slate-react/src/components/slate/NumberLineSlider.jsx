import React, { useState } from 'react';

/**
 * Interactive hopping number line manipulative for counting, adding, and subtracting.
 */
export default function NumberLineSlider({ start = 0, max = 20, onValueChange, onInteract }) {
  const windowStart = Math.max(0, start - (start > 10 ? 5 : 0));
  const [pos, setPos] = useState(Math.min(max, Math.max(0, start)));
  const [hops, setHops] = useState(0);

  const visibleStart = Math.max(0, Math.min(Math.max(0, max - 10), Math.floor(pos / 10) * 10 - (pos > 0 && pos % 10 === 0 ? 10 : 0)));
  const ticks = Array.from({ length: 11 }, (_, i) => visibleStart + i).filter((n) => n <= Math.max(max, windowStart + 10));

  const move = (next) => {
    const clamped = Math.max(0, Math.min(Math.max(max, 100), next));
    setPos(clamped);
    setHops((h) => h + 1);
    onInteract?.();
    onValueChange?.(clamped);
  };

  return (
    <div className="sl-manip sl-nline" aria-label="Number line">
      <div className="sl-manip-head">
        <span>Number Line Jumper</span>
        <span className="sl-pill sl-pill-hands">At {pos} · {hops} {hops === 1 ? 'hop' : 'hops'}</span>
      </div>

      <div className="sl-nline-track" role="group" aria-label="Number line ticks">
        {ticks.map((n) => (
          <button
            key={n}
            type="button"
            className={`sl-nline-tick ${pos === n ? 'is-here' : ''} ${start === n ? 'is-start' : ''}`}
            onClick={() => move(n)}
            aria-label={`Jump to ${n}`}
          >
            {n}
          </button>
        ))}
      </div>

      <div className="sl-manip-controls">
        <button type="button" className="sl-mini-btn" onClick={() => move(pos - 10)}>−10 hop</button>
        <button type="button" className="sl-mini-btn" onClick={() => move(pos - 1)}>−1 hop</button>
        <button type="button" className="sl-mini-btn" onClick={() => move(pos + 1)}>+1 hop</button>
        <button type="button" className="sl-mini-btn" onClick={() => move(pos + 10)}>+10 hop</button>
      </div>
    </div>
  );
}
