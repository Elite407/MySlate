import React from 'react';

/** Pip, a friendly school slate, guides every child screen. Moods: hello, happy, think, rest. */
export default function Pip({ mood = 'hello', size = 96 }) {
  const chalk = { fill: 'none', stroke: '#ffffff', strokeWidth: 4.5, strokeLinecap: 'round', strokeLinejoin: 'round' };
  const limb = { fill: 'none', stroke: '#d97706', strokeWidth: 6.5, strokeLinecap: 'round' };
  return (
    <svg className={`pip pip-${mood}`} width={size} height={size} viewBox="0 0 120 120" aria-hidden="true">
      <path {...limb} d="M46 98v12h-6M74 98v12h6" />
      <path {...limb} className="pip-arm" d={mood === 'rest' ? 'M16 66 6 82' : 'M16 66 3 48'} />
      <path {...limb} d="M104 66l12 12" />
      <rect x="109" y="70" width="8" height="20" rx="3" fill="#ffffff" stroke="#b4c8ea" strokeWidth="1.5" transform="rotate(18 113 80)" />
      <rect x="14" y="10" width="92" height="90" rx="24" fill="#fbbf24" />
      <rect x="14" y="10" width="92" height="90" rx="24" fill="none" stroke="#d97706" strokeWidth="3" />
      <rect x="23" y="19" width="74" height="72" rx="16" fill="#0d9488" />
      <ellipse cx="38" cy="64" rx="7" ry="4.5" fill="#fb7185" opacity=".82" />
      <ellipse cx="82" cy="64" rx="7" ry="4.5" fill="#fb7185" opacity=".82" />
      {mood === 'happy' && <path {...chalk} d="M41 52c2-5 8-5 10 0M69 52c2-5 8-5 10 0M48 63c3 11 21 11 24 0z" fill="#ffffff" />}
      {mood === 'hello' && <><circle cx="46" cy="50" r="5" fill="#ffffff" /><circle cx="74" cy="50" r="5" fill="#ffffff" /><path {...chalk} d="M49 65c5 6 17 6 22 0" /></>}
      {mood === 'think' && <><circle cx="49" cy="47" r="5" fill="#ffffff" /><circle cx="77" cy="47" r="5" fill="#ffffff" /><path {...chalk} d="M56 66c3 2 9 1 11-2" /></>}
      {mood === 'rest' && <path {...chalk} d="M40 50c3 4 8 4 11 0M69 50c3 4 8 4 11 0M53 66c4 3 10 3 14 0" />}
    </svg>
  );
}
