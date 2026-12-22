import React, { useState } from 'react';

/**
 * Extracts a two-operand + or - arithmetic expression from a question string if present.
 */
export function parseArithmeticExpression(text) {
  if (!text) return null;
  const match = String(text).match(/(\d{1,2})\s*([+\-−])\s*(\d{1,2})/);
  if (!match) return null;
  const a = Number(match[1]);
  const op = match[2] === '−' ? '-' : match[2];
  const b = Number(match[3]);
  if (a < 10 && b < 10) return null;
  return { a, op, b };
}

/**
 * Step-by-step vertical regrouping card for two-digit addition/subtraction.
 */
export default function RegroupingCard({ a, op, b, onInteract }) {
  const [step, setStep] = useState(0);
  const aTens = Math.floor(a / 10);
  const aOnes = a % 10;
  const bTens = Math.floor(b / 10);
  const bOnes = b % 10;

  const needsBorrow = op === '-' && aOnes < bOnes;
  const needsCarry = op === '+' && aOnes + bOnes >= 10;

  if (!needsBorrow && !needsCarry) return null;

  const handleToggle = () => {
    setStep((s) => (s === 0 ? 1 : 0));
    onInteract?.();
  };

  return (
    <div className="sl-manip" aria-label="Step regrouping card">
      <div className="sl-manip-head">
        <span>{needsBorrow ? 'Trade a Ten Card' : 'Bundle a Ten Card'}</span>
        <button type="button" className="sl-mini-btn" onClick={handleToggle}>
          {step === 0 ? (needsBorrow ? 'Show borrow step' : 'Show carry step') : 'Hide step'}
        </button>
      </div>

      <div style={{ display: 'flex', alignItems: 'center', gap: 18, flexWrap: 'wrap' }}>
        <div className="sl-regroup">
          <small>Tens</small>
          <small>Ones</small>

          <span className="sl-regroup-borrow">
            {step === 1 && needsBorrow ? `${aTens - 1}` : step === 1 && needsCarry ? '+1' : ''}
          </span>
          <span className="sl-regroup-borrow">
            {step === 1 && needsBorrow ? `${aOnes + 10}` : ''}
          </span>

          <span style={{ textDecoration: step === 1 && needsBorrow ? 'line-through' : 'none', opacity: step === 1 && needsBorrow ? 0.45 : 1 }}>
            {aTens}
          </span>
          <span style={{ textDecoration: step === 1 && needsBorrow ? 'line-through' : 'none', opacity: step === 1 && needsBorrow ? 0.45 : 1 }}>
            {aOnes}
          </span>

          <span className="sl-regroup-op">{op}</span>
          <span>{bTens || ''}</span>
          <span>{bOnes}</span>

          <div className="sl-regroup-line" />
          <span style={{ color: 'var(--coral-dark)' }}>?</span>
          <span style={{ color: 'var(--coral-dark)' }}>?</span>
        </div>

        <p style={{ margin: 0, maxWidth: 280, fontWeight: 600, color: 'var(--muted)', lineHeight: 1.5 }}>
          {step === 0
            ? needsBorrow
              ? `${aOnes} ones is smaller than ${bOnes} ones. Tap “Show borrow step” to trade 1 ten for 10 ones!`
              : `${aOnes} + ${bOnes} makes ${aOnes + bOnes}! Tap “Show carry step” to bundle 10 ones into the tens column.`
            : needsBorrow
              ? `Now you have ${aTens - 1} tens and ${aOnes + 10} ones. Try subtracting ones first, then tens!`
              : `Put ${(aOnes + bOnes) % 10} in the ones place and carry +1 ten to the tens column!`}
        </p>
      </div>
    </div>
  );
}
