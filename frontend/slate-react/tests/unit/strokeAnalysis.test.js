import assert from 'node:assert/strict';
import { test } from 'node:test';
import { summarizeStrokes } from '../../src/components/slate/strokeAnalysis.js';

const stroke = (...points) => ({ points: points.map(([x, y]) => ({ x, y })) });
const line = (x1, y1, x2, y2, n = 12) => stroke(
  ...Array.from({ length: n + 1 }, (_, i) => [x1 + ((x2 - x1) * i) / n, y1 + ((y2 - y1) * i) / n]));
const circle = (cx, cy, r) => stroke(
  ...Array.from({ length: 33 }, (_, i) => [cx + r * Math.cos((i * Math.PI) / 16), cy + r * Math.sin((i * Math.PI) / 16)]));

const LETTERS = {
  b: [line(240, 50, 240, 170), circle(270, 140, 30)],
  d: [circle(250, 140, 30), line(280, 50, 280, 170)],
  p: [line(240, 60, 240, 180), circle(270, 90, 30)],
  q: [circle(250, 90, 30), line(280, 60, 280, 180)],
};
const MIRROR = { b: 'd', d: 'b', p: 'q', q: 'p' };
const FLIPPED = { b: 'p', d: 'q', p: 'b', q: 'd' };

for (const letter of Object.keys(LETTERS)) {
  test(`${letter}: correct shape is forward, mirror image is reversed`, () => {
    assert.equal(summarizeStrokes(LETTERS[letter], letter), 'forward');
    assert.equal(summarizeStrokes(LETTERS[MIRROR[letter]], letter), 'reversed');
  });

  test(`${letter}: a different letter is unclear, not reversed`, () => {
    assert.equal(summarizeStrokes(LETTERS[FLIPPED[letter]], letter), 'unclear');
  });

  test(`${letter}: stroke order and direction do not matter`, () => {
    const redrawn = [...LETTERS[letter]].reverse().map((s) => ({ points: [...s.points].reverse() }));
    assert.equal(summarizeStrokes(redrawn, letter), 'forward');
  });
}

test('a slanted, wobbly b drawn without lifting is still forward', () => {
  const wobble = (s) => s.points.map((p, i) => ({ x: p.x + (170 - p.y) * 0.12 + (i % 3) * 2, y: p.y + (i % 2) * 2 }));
  assert.equal(summarizeStrokes([{ points: [...wobble(LETTERS.b[0]), ...wobble(LETTERS.b[1])] }], 'b'), 'forward');
});

test('a q with a tail flick is still forward', () => {
  assert.equal(summarizeStrokes([...LETTERS.q, line(280, 180, 300, 168)], 'q'), 'forward');
});

test('nothing drawn, or only a tap, has no summary', () => {
  assert.equal(summarizeStrokes([], 'b'), '');
  assert.equal(summarizeStrokes([stroke([200, 100])], 'b'), '');
});

test('ink that is not letter-shaped is unclear', () => {
  assert.equal(summarizeStrokes([line(400, 115, 100, 117)], 'b'), 'unclear', 'horizontal line');
  assert.equal(summarizeStrokes([LETTERS.b[0]], 'b'), 'unclear', 'stem only');
  assert.equal(summarizeStrokes([circle(250, 110, 60)], 'b'), 'unclear', 'circle only');
  assert.equal(summarizeStrokes([line(240, 100, 250, 110)], 'b'), 'unclear', 'tiny mark');
  const zigzag = stroke(...Array.from({ length: 13 }, (_, i) => [200 + i * 8, i % 2 ? 170 : 50]));
  assert.equal(summarizeStrokes([zigzag], 'b'), 'unclear', 'scribble');
});

test('undoing the bowl drops the earlier result', () => {
  const reversed = LETTERS.d.slice().reverse();
  assert.equal(summarizeStrokes(reversed, 'b'), 'reversed');
  assert.equal(summarizeStrokes(reversed.slice(0, -1), 'b'), 'unclear');
  assert.equal(summarizeStrokes([], 'b'), '');
});
