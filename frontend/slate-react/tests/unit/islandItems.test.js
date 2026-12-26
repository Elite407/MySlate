import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { ISLAND_ITEMS, drawableItems, itemSpeech, markIslandSeen, newlyBuilt } from '../../src/components/slate/islandItems.js';

const memory = () => { const m = new Map(); return { getItem: (k) => m.get(k) ?? null, setItem: (k, v) => m.set(k, v) }; };

test('every skill has its own drawing and no two items sit on top of each other', () => {
  const items = Object.values(ISLAND_ITEMS);
  assert.equal(items.length, 22);
  const art = readFileSync(new URL('../../src/components/slate/IslandArt.jsx', import.meta.url), 'utf8');
  assert.equal(new Set(items.map((i) => i.art)).size, 22);
  for (const i of items) assert.match(art, new RegExp(`^  ${i.art}: <>`, 'm'));
  for (const a of items) for (const b of items) {
    if (a !== b) assert.ok(Math.hypot((a.x - b.x) * 7.2, (a.y - b.y) * 4.6) >= 60, `${a.art} overlaps ${b.art}`);
  }
});

test('new things sparkle once per child, and unknown skills are ignored', () => {
  const storage = memory();
  const items = [{ skill: 'counting-to-10', stage: 'BUILT' }, { skill: 'letter-sounds', stage: 'STARTED' }, { skill: 'future-skill', stage: 'BUILT' }];
  assert.equal(drawableItems(items).length, 2);
  assert.deepEqual(newlyBuilt(items, 1, storage), ['counting-to-10']);
  markIslandSeen(items, 1, storage);
  assert.deepEqual(newlyBuilt(items, 1, storage), []);
  assert.deepEqual(newlyBuilt(items, 2, storage), ['counting-to-10']);
});

test('Pip never tells a child off for something unfinished', () => {
  const [stones] = drawableItems([{ skill: 'counting-to-10', stage: 'BUILT' }]);
  assert.equal(itemSpeech(stones), 'The stepping stones! You built this by learning to count to 10.');
  assert.equal(itemSpeech({ ...stones, stage: 'STARTED' }), 'We’ve started the stepping stones. A bit more practice will finish the job!');
});
