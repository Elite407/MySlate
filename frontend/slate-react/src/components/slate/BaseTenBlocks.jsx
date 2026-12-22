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
    <div className="sl-manip" aria-label="Base-10 blocks">
      <div className="sl-manip-head">
        <span>Base-10 Blocks</span>
        <span className="sl-pill sl-pill-hands">
          {tens} {tens === 1 ? 'ten' : 'tens'} · {ones} {ones === 1 ? 'one' : 'ones'} = {total}
        </span>
      </div>

      <div className="sl-manip-tray" role="group" aria-label="Block tray">
        {tens === 0 && ones === 0 && (
          <span style={{ color: 'var(--muted)', fontWeight: 600, fontSize: '0.92rem' }}>
            Tap the buttons below to build your number!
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
        <button type="button" className="sl-mini-btn" onClick={() => commit(tens + 1, ones)}>+ 10 rod</button>
        <button type="button" className="sl-mini-btn" onClick={() => commit(tens, ones + 1)}>+ 1 cube</button>
        {ones >= 10 && (
          <button type="button" className="sl-mini-btn" style={{ borderColor: '#10b981', color: '#047857' }} onClick={() => commit(tens + 1, ones - 10)}>
            Group 10 → 1 ten
          </button>
        )}
        {tens >= 1 && (
          <button type="button" className="sl-mini-btn" style={{ borderColor: '#0284c7', color: '#0369a1' }} onClick={() => commit(tens - 1, ones + 10)}>
            Break 1 ten → 10 ones
          </button>
        )}
        <button type="button" className="sl-mini-btn" onClick={() => commit(0, 0)}>Clear</button>
      </div>
    </div>
  );
}
