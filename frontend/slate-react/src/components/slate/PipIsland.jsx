import React, { useEffect, useMemo, useState } from 'react';
import Pip from '../Pip';
import { ART } from './IslandArt';
import { drawableItems, itemSpeech, markIslandSeen, newlyBuilt } from './islandItems';
import { PipSays } from './StudioKit';
import { speakText } from './speech';
import './island.css';

/** Pip's island. Every skill the child masters builds one thing, and nothing is ever taken away. */
export default function PipIsland({ items, childId, autoRead, rate }) {
  const things = useMemo(() => drawableItems(items), [items]);
  // Fixed on arrival, so the sparkle stays while the child looks around.
  const [fresh] = useState(() => newlyBuilt(items, childId));
  const built = things.filter((t) => t.stage === 'BUILT').length;
  const [says, setSays] = useState(() => {
    if (fresh.length > 0) return 'Look, something new! Tap the sparkles.';
    return built > 0 ? 'Welcome to our island! Tap something you built.' : 'This is our island. When you learn something, we’ll build something!';
  });

  useEffect(() => { markIslandSeen(items, childId); }, [items, childId]);
  useEffect(() => { if (autoRead) speakText(says, rate); }, [says, autoRead, rate]);

  return (
    <>
      <PipSays mood={fresh.length > 0 ? 'happy' : 'hello'}><span role="status">{says}</span></PipSays>
      <section className="isl-scroll" aria-label="Pip’s island" tabIndex={0}>
        <div className="isl-scene">
          <svg className="isl-land" viewBox="0 0 1000 640" preserveAspectRatio="none" aria-hidden="true">
            <path d="M150 96Q330 10 560 44T900 120q90 110 62 268T786 580q-190 60-380 36T170 520q-14-60 40-128t10-140Q90 190 150 96z" fill="#fde9b8" />
            <path d="M172 112Q340 36 556 66T878 138q78 100 54 238T768 556q-180 52-352 32T206 508q-6-52 44-116t8-150Q124 190 172 112z" fill="#bbe7a5" />
            <path d="M414 300q60-70 160-50t96 130q-20 130-140 146T390 440q-20-80 24-140z" fill="#a3dc8d" />
            <path d="M676 262q70-40 156-10t60 140q-14 96-110 100T652 420q-26-100 24-158z" fill="#f6dfb0" />
            <path d="M0 412q120-26 236 14t180-10" fill="none" stroke="#7cc8f5" strokeWidth="46" strokeLinecap="round" />
            {[[60, 60], [930, 560], [70, 600], [120, 250]].map(([x, y]) => <path key={x + y} d={`M${x} ${y}q12-10 24 0t24 0`} fill="none" stroke="#fff" strokeWidth="5" strokeLinecap="round" opacity=".7" />)}
          </svg>
          {things.map((thing) => (
            <button
              key={thing.skill}
              type="button"
              className={`isl-item is-${thing.stage.toLowerCase()} ${fresh.includes(thing.skill) ? 'is-new' : ''}`}
              style={{ left: `${thing.x}%`, top: `${thing.y}%` }}
              aria-label={itemSpeech(thing)}
              onClick={() => { const words = itemSpeech(thing); if (words === says && autoRead) speakText(words, rate); setSays(words); }}
            >
              {thing.stage === 'NONE'
                ? <span className="isl-empty" aria-hidden="true">?</span>
                : <svg viewBox="0 0 100 100" aria-hidden="true">{ART[thing.art]}</svg>}
            </button>
          ))}
          <span className="isl-pip"><Pip mood="happy" size={84} /></span>
        </div>
      </section>
      <p className="isl-count">{built === 1 ? '1 thing built' : `${built} things built`}</p>
    </>
  );
}
