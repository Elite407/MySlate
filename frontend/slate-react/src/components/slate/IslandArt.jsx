import React from 'react';

/** Small drawings for Pip's island, each in a 100 by 100 box. Decorative: the buttons around them carry the words. */
const wood = '#b45309';
const woodLight = '#f0b46a';
const leaf = '#16a34a';
const line = { fill: 'none', strokeLinecap: 'round', strokeLinejoin: 'round' };

const Duck = ({ x, y }) => (
  <g transform={`translate(${x} ${y})`}>
    <path d="M-12 2q12 14 22 0q2-6-4-6-10 2-18-3z" fill="#fde047" /><circle cx="8" cy="-8" r="6" fill="#fde047" />
    <path d="M13-9l7 2-7 3z" fill="#f97316" /><circle cx="9" cy="-9" r="1.4" fill="#1b243b" />
  </g>
);
const Flower = ({ x, y, c }) => (
  <g transform={`translate(${x} ${y})`}>
    <path {...line} d="M0 0v34M0 22q-10-2-12-10" stroke={leaf} strokeWidth="4" />
    {[0, 72, 144, 216, 288].map((a) => <circle key={a} r="7" cy="-9" fill={c} transform={`rotate(${a})`} />)}
    <circle r="6" fill="#fde047" />
  </g>
);
const Butterfly = ({ x, y, c, r }) => (
  <g transform={`translate(${x} ${y}) rotate(${r})`}>
    <ellipse cx="-10" cy="-7" rx="10" ry="12" fill={c} /><ellipse cx="10" cy="-7" rx="10" ry="12" fill={c} />
    <ellipse cx="-8" cy="9" rx="7" ry="8" fill={c} opacity=".75" /><ellipse cx="8" cy="9" rx="7" ry="8" fill={c} opacity=".75" />
    <path {...line} d="M0-10v24M0-10l-5-8M0-10l5-8" stroke="#1b243b" strokeWidth="3" />
  </g>
);
const Bird = ({ x, y, c, flip }) => (
  <g transform={`translate(${x} ${y}) scale(${flip ? -1 : 1} 1)`}>
    <path d="M-16 0q2-16 16-15 14 1 14 15-2 13-15 13T-16 0z" fill={c} /><path d="M12-6l12 4-11 5z" fill="#f59e0b" />
    <circle cx="5" cy="-6" r="2.4" fill="#1b243b" /><path d="M-14-2q8 12 17 4-6-8-17-4z" fill="#fff" opacity=".6" />
  </g>
);
const Kite = ({ x, y, c, r }) => (
  <g transform={`translate(${x} ${y}) rotate(${r})`}>
    <path d="M0-24 17 0 0 26-17 0z" fill={c} /><path {...line} d="M0-24v50M-17 0h34" stroke="#fff" strokeWidth="2.5" />
    <path {...line} d="M0 26q10 8 0 16t2 14" stroke="#64748b" strokeWidth="2.5" />
  </g>
);

export const ART = {
  stones: <>{[[18, 76, 13], [40, 62, 14], [62, 46, 14], [84, 30, 12]].map(([x, y, r]) => <g key={x}><ellipse cx={x} cy={y + 4} rx={r} ry={r * 0.6} fill="#64748b" /><ellipse cx={x} cy={y} rx={r} ry={r * 0.6} fill="#cbd5e1" /></g>)}</>,
  boats: <><path d="M8 58h50l-9 18H17z" fill="#e11d48" /><path d="M33 16v42M36 20l20 32H36z" fill="#fff" stroke="#94a3b8" strokeWidth="2" /><path d="M66 70h28l-6 12H72z" fill="#f59e0b" /><path d="M80 48v22M82 50l10 16H82z" fill="#fff" stroke="#94a3b8" strokeWidth="2" /></>,
  jetty: <><path d="M20 50v36M50 50v36M80 50v36" stroke={wood} strokeWidth="8" strokeLinecap="round" />{[8, 25, 42, 59, 76].map((x) => <rect key={x} x={x} y="38" width="15" height="18" rx="3" fill={woodLight} stroke={wood} strokeWidth="2" />)}</>,
  rod: <><path {...line} d="M18 88 74 16" stroke={wood} strokeWidth="6" /><path {...line} d="M74 16q10 26 6 44" stroke="#64748b" strokeWidth="2.5" /><path d="M66 72q12-14 24 0-12 14-24 0zM66 72l-10-8v16z" fill="#fb923c" /><circle cx="82" cy="70" r="2" fill="#1b243b" /></>,
  lighthouse: <><path d="M36 36h28l8 54H28z" fill="#fff" stroke="#cbd5e1" strokeWidth="2" /><path d="M34.5 47h31l2 14h-35zM31 74h38l2.5 16h-43z" fill="#e11d48" /><rect x="38" y="20" width="24" height="17" rx="3" fill="#fde047" stroke="#1b243b" strokeWidth="2.5" /><path d="M34 20 50 7l16 13z" fill="#e11d48" /><path d="M64 26l28-8v20zM36 26 8 18v20z" fill="#fde047" opacity=".5" /></>,
  sailboat: <><path d="M10 66h80L77 88H24z" fill="#2563eb" /><path d="M48 8v58" stroke={wood} strokeWidth="5" /><path d="M54 12q30 20 32 48H54z" fill="#fff" stroke="#cbd5e1" strokeWidth="2" /><path d="M42 22v38H16z" fill="#fde047" /></>,
  bridge: <><path {...line} d="M6 74q44-54 88 0" stroke={wood} strokeWidth="10" /><path {...line} d="M6 48q44-48 88 0" stroke={woodLight} strokeWidth="6" />{[14, 32, 50, 68, 86].map((x) => { const d = Math.abs(x - 50); return <path key={x} d={`M${x} ${25 + d * 0.48}V${50 + d * 0.5}`} stroke={wood} strokeWidth="5" />; })}</>,
  lantern: <><path {...line} d="M50 92V44M34 92h32" stroke="#475569" strokeWidth="7" /><circle cx="50" cy="28" r="26" fill="#fde047" opacity=".35" /><rect x="36" y="14" width="28" height="32" rx="7" fill="#fde047" stroke="#475569" strokeWidth="4" /><path d="M34 14 50 4l16 10z" fill="#475569" /></>,
  ducks: <><Duck x={26} y={36} /><Duck x={68} y={36} /><Duck x={26} y={72} /><Duck x={68} y={72} /></>,
  picnic: <><path d="M10 60 50 42l40 18-40 24z" fill="#fff" stroke="#e11d48" strokeWidth="3" /><path d="M30 51l40 24M70 51 30 72" stroke="#fda4af" strokeWidth="5" /><rect x="34" y="34" width="32" height="24" rx="5" fill={woodLight} stroke={wood} strokeWidth="3" /><path {...line} d="M38 34q12-24 24 0" stroke={wood} strokeWidth="4" /></>,
  chest: <><rect x="14" y="48" width="72" height="38" rx="5" fill={wood} /><path d="M14 46q0-26 36-26t36 26z" fill="#92400e" /><path d="M22 47q28-20 56 0z" fill="#fde047" /><rect x="43" y="46" width="14" height="17" rx="3" fill="#fbbf24" stroke="#92400e" strokeWidth="2" /></>,
  flowers: <><Flower x={22} y={46} c="#f472b6" /><Flower x={50} y={34} c="#a78bfa" /><Flower x={78} y={48} c="#fb7185" /></>,
  mushroom: <><path d="M32 50h36l5 40H27z" fill="#fff7ed" stroke="#e7d3b8" strokeWidth="2" /><path d="M8 54q4-44 42-44t42 44q-42 12-84 0z" fill="#e11d48" /><circle cx="32" cy="34" r="7" fill="#fff" /><circle cx="60" cy="25" r="8" fill="#fff" /><circle cx="76" cy="44" r="5" fill="#fff" /><path d="M42 90V74q8-11 16 0v16z" fill={wood} /></>,
  owlTree: <><path d="M42 58h16l5 34H37z" fill={wood} /><circle cx="30" cy="42" r="23" fill={leaf} /><circle cx="70" cy="42" r="23" fill={leaf} /><circle cx="50" cy="26" r="24" fill="#22c55e" /><ellipse cx="50" cy="46" rx="14" ry="17" fill="#a16207" /><circle cx="44" cy="40" r="6" fill="#fff" /><circle cx="56" cy="40" r="6" fill="#fff" /><circle cx="44" cy="40" r="2.5" fill="#1b243b" /><circle cx="56" cy="40" r="2.5" fill="#1b243b" /><path d="M47 46h6l-3 6z" fill="#f59e0b" /></>,
  birds: <><path {...line} d="M6 74q44 14 88 0" stroke={wood} strokeWidth="6" /><Bird x={28} y={58} c="#38bdf8" /><Bird x={72} y={58} c="#f472b6" flip /><path {...line} d="M45 32v-14l12-4v14" stroke="#7c3aed" strokeWidth="3.5" /><circle cx="42" cy="33" r="4.5" fill="#7c3aed" /><circle cx="54" cy="29" r="4.5" fill="#7c3aed" /></>,
  butterflies: <><Butterfly x={30} y={58} c="#f59e0b" r={-14} /><Butterfly x={70} y={38} c="#8b5cf6" r={16} /></>,
  bookNook: <><path {...line} d="M20 92V62M80 92V62" stroke={wood} strokeWidth="7" /><rect x="8" y="56" width="84" height="12" rx="5" fill={woodLight} stroke={wood} strokeWidth="2" /><path d="M50 52Q34 38 14 44V16q20-6 36 8 16-14 36-8v28q-20-6-36 8z" fill="#fff" stroke="#2563eb" strokeWidth="4" strokeLinejoin="round" /><path {...line} d="M50 24v26M24 26q8-1 16 4M76 26q-8-1-16 4" stroke="#93c5fd" strokeWidth="3" /></>,
  paints: <>{[['#2563eb', 8], ['#e11d48', 37], ['#f59e0b', 66]].map(([c, x]) => <g key={x}><path d={`M${x} 56h26l-3 32h-20z`} fill="#e2e8f0" stroke="#94a3b8" strokeWidth="2" /><ellipse cx={x + 13} cy="56" rx="13" ry="6" fill={c} /></g>)}<path {...line} d="M50 54 66 16" stroke={wood} strokeWidth="5" /><path d="M63 20l5-14 6 16z" fill="#e11d48" /></>,
  kites: <><Kite x={30} y={34} c="#e11d48" r={-14} /><Kite x={70} y={34} c="#2563eb" r={14} /></>,
  bench: <><path d="M18 56v34M82 56v34" stroke={wood} strokeWidth="8" strokeLinecap="round" /><rect x="6" y="46" width="88" height="13" rx="4" fill={woodLight} stroke={wood} strokeWidth="2.5" /><rect x="18" y="26" width="20" height="20" rx="4" fill="#60a5fa" /><rect x="40" y="26" width="20" height="20" rx="4" fill="#34d399" /><rect x="29" y="6" width="20" height="20" rx="4" fill="#fbbf24" /><path {...line} d="M72 45V22" stroke={wood} strokeWidth="5" /><rect x="62" y="14" width="22" height="11" rx="3" fill="#64748b" /></>,
  postbox: <><path d="M50 62v30" stroke="#475569" strokeWidth="9" /><path d="M22 64V34q0-18 18-18h24q18 0 18 18v30z" fill="#e11d48" /><rect x="32" y="36" width="30" height="6" rx="3" fill="#1b243b" /><rect x="37" y="22" width="22" height="16" rx="2" fill="#fff" stroke="#cbd5e1" strokeWidth="1.5" /><path {...line} d="M38 24l10 8 10-8" stroke="#94a3b8" strokeWidth="2" /></>,
  windmill: <><path d="M38 40h24l8 52H30z" fill="#fff7ed" stroke="#e7d3b8" strokeWidth="2" /><path d="M35 41 50 24l15 17z" fill="#7c3aed" /><path d="M43 92V74q7-9 14 0v18z" fill={wood} /><g className="isl-spin">{[45, 135, 225, 315].map((a) => <path key={a} d="M47 36 44 4h12l-3 32z" fill="#93c5fd" stroke="#2563eb" strokeWidth="2" transform={`rotate(${a} 50 36)`} />)}</g><circle cx="50" cy="36" r="5" fill="#1b243b" /></>,
};
