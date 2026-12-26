import React, { useState } from 'react';

/**
 * Interactive Base-10 Blocks manipulative (tens rods + ones cubes).
 * Kids can add/remove blocks, bundle 10 ones into 1 ten, or break 1 ten into 10 ones.
 */
export default function BaseTenBlocks({ onValueChange, onInteract, initialTens = 0, initialOnes = 0 }) {
  const [tens, setTens] = useState(initialTens);
  const [ones, setOnes] = useState(initialOnes);

  const commit = (nextTens, nextOnes) => {
    const safeT = Math.max(0, Math.min(9, nextTens));
    const safeO = Math.max(0, Math.min(20, nextOnes));
    setTens(safeT);
    setOnes(safeO);
    onInteract?.();
    onValueChange?.(safeT * 10 + safeO);
  };

  const total = tens * 10 + ones;

  return (
    <div className="sl-manip" aria-label="Blocks">
      <div className="sl-manip-head">
        <span>Blocks</span>
        <span className="sl-pill">
          {tens} {tens === 1 ? 'ten' : 'tens'} · {ones} {ones === 1 ? 'one' : 'ones'} = {total}
        </span>
      </div>

      <div className="sl-manip-tray" role="group" aria-label="Block tray">
        {tens === 0 && ones === 0 && (
          <span style={{ color: 'var(--muted)' }}>
            Tap a button to build your number.
          </span>
        )}
        {Array.from({ length: tens }).map((_, i) => (
          <button
            key={`t-${i}`}
            type="button"
            className="sl-ten-rod"
            title="Tap to remove one ten-rod"
            aria-label={`Remove ten rod ${i + 1}`}
            onClick={() => commit(tens - 1, ones)}
          />
        ))}
        {Array.from({ length: ones }).map((_, i) => (
          <button
            key={`o-${i}`}
            type="button"
            className="sl-one-cube"
            title="Tap to remove one cube"
            aria-label={`Remove one cube ${i + 1}`}
            onClick={() => commit(tens, ones - 1)}
          />
        ))}
      </div>

      <div className="sl-manip-controls">
        <button type="button" className="sl-mini-btn" onClick={() => commit(tens + 1, ones)}>+ 10</button>
        <button type="button" className="sl-mini-btn" onClick={() => commit(tens, ones + 1)}>+ 1</button>
        {ones >= 10 && (
          <button type="button" className="sl-mini-btn" onClick={() => commit(tens + 1, ones - 10)}>
            Swap 10 ones for a ten
          </button>
        )}
        {tens >= 1 && (
          <button type="button" className="sl-mini-btn" onClick={() => commit(tens - 1, ones + 10)}>
            Swap a ten for 10 ones
          </button>
        )}
        <button type="button" className="sl-mini-btn" onClick={() => commit(0, 0)}>Start again</button>
      </div>
    </div>
  );
}
