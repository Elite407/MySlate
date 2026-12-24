import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  analyzeWordSpacing as analyzeWordSpacingFromStrokeAnalysis,
  summarizeStrokes,
} from '../../src/components/slate/strokeAnalysis.js';
import { LETTER_TEMPLATES } from '../../src/components/slate/letterShapes.js';
import {
  analyzeWordSpacing,
  CANVAS_HEIGHT,
  CANVAS_WIDTH,
  DIGIT_CHARS,
  getGuideForPrompt,
  LETTER_CHARS,
  LETTER_GUIDES,
  REVERSAL_BUDDIES,
} from '../../src/components/slate/letterGuides.js';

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

test('letterGuides provides all 36 lowercase letters (a-z) and digits (0-9) inside canvas bounds', () => {
  const allChars = [...LETTER_CHARS, ...DIGIT_CHARS];
  assert.equal(LETTER_CHARS.length, 26);
  assert.equal(DIGIT_CHARS.length, 10);
  assert.equal(Object.keys(LETTER_GUIDES).length, 36);
  assert.deepEqual(REVERSAL_BUDDIES, ['b', 'd', 'p', 'q']);

  for (const ch of allChars) {
    const guide = LETTER_GUIDES[ch];
    assert.ok(guide, `missing guide for ${ch}`);
    assert.equal(guide.char, ch);
    assert.equal(typeof guide.startDot.x, 'number');
    assert.equal(typeof guide.startDot.y, 'number');
    assert.ok(guide.startDot.x > 16 && guide.startDot.x < CANVAS_WIDTH - 16, `${ch} startDot.x out of bounds`);
    assert.ok(guide.startDot.y > 16 && guide.startDot.y < CANVAS_HEIGHT - 16, `${ch} startDot.y out of bounds`);
    assert.equal(typeof guide.cue, 'string');
    assert.ok(guide.cue.trim().length > 10, `${ch} cue should be descriptive`);
    assert.equal(guide.isReversalRisk, REVERSAL_BUDDIES.includes(ch), `${ch} reversal flag mismatch`);
  }
});

test('getGuideForPrompt resolves words, digits, fallbacks, and empty values safely', () => {
  assert.equal(getGuideForPrompt('dog').char, 'd');
  assert.equal(getGuideForPrompt('  Quit  ').char, 'q');
  assert.equal(getGuideForPrompt('7').char, '7');
  assert.equal(getGuideForPrompt('42').char, '4');
  assert.equal(getGuideForPrompt('!!!', 'z').char, 'z');
  assert.equal(getGuideForPrompt('', '9').char, '9');
  assert.equal(getGuideForPrompt('', '').char, 'a');
  assert.equal(getGuideForPrompt(null, undefined).char, 'a');
  assert.equal(getGuideForPrompt('cat', 'b').char, 'c');
});

test('strokeAnalysis re-exports analyzeWordSpacing', () => {
  assert.equal(analyzeWordSpacingFromStrokeAnalysis, analyzeWordSpacing);
});

const boxLetter = (x1, x2) => [line(x1, 90, x1, 150), line(x1, 120, x2, 120), line(x2, 90, x2, 150)];

test('analyzeWordSpacing returns insufficient for empty, single, or overlapping single-letter strokes', () => {
  assert.equal(analyzeWordSpacing([]).status, 'insufficient');
  assert.equal(analyzeWordSpacing([stroke([100, 100])]).status, 'insufficient');
  assert.equal(analyzeWordSpacing([line(100, 80, 100, 160)]).status, 'insufficient');
  assert.equal(analyzeWordSpacing(LETTERS.b).status, 'insufficient');
  assert.equal(analyzeWordSpacing(LETTERS.d).status, 'insufficient');
});

test('analyzeWordSpacing detects even spacing across stroke groups', () => {
  const evenThree = [
    ...boxLetter(40, 70),
    ...boxLetter(92, 122),
    ...boxLetter(144, 174),
  ];
  const resThree = analyzeWordSpacing(evenThree);
  assert.equal(resThree.status, 'even');
  assert.ok(resThree.tip.length > 0);

  const evenTwo = [...boxLetter(40, 70), ...boxLetter(94, 124)];
  assert.equal(analyzeWordSpacing(evenTwo).status, 'even');
});

test('analyzeWordSpacing detects crowded spacing', () => {
  const crowdedThree = [
    ...boxLetter(40, 70),
    ...boxLetter(74, 104),
    ...boxLetter(108, 138),
  ];
  const res = analyzeWordSpacing(crowdedThree);
  assert.equal(res.status, 'crowded');
  assert.ok(res.tip.toLowerCase().includes('finger-space'));

  const crowdedTwo = [...boxLetter(40, 70), ...boxLetter(73, 103)];
  assert.equal(analyzeWordSpacing(crowdedTwo).status, 'crowded');
});

test('analyzeWordSpacing detects wide and inconsistent spacing', () => {
  const wideThree = [
    ...boxLetter(40, 70),
    ...boxLetter(140, 170),
    ...boxLetter(240, 270),
  ];
  const resWide = analyzeWordSpacing(wideThree);
  assert.equal(resWide.status, 'wide');
  assert.ok(resWide.tip.toLowerCase().includes('finger-space'));

  const unevenThree = [
    ...boxLetter(40, 70),
    ...boxLetter(85, 115),
    ...boxLetter(160, 190),
  ];
  assert.equal(analyzeWordSpacing(unevenThree).status, 'wide');
});

// Hand-drawn stand-in: a template at canvas size, slanted and wobbly, with points as dense as a touchscreen's.
const handDrawn = (variant, { slant = 0.08, wobble = 0.02, perStep = 6 } = {}) => variant.map((path) => {
  const dense = path.slice(1).flatMap(([x, y], i) => Array.from({ length: perStep }, (_, k) => [
    path[i][0] + ((x - path[i][0]) * k) / perStep, path[i][1] + ((y - path[i][1]) * k) / perStep]));
  return stroke(...[...dense, path.at(-1)].map(([x, y], i) => [
    200 + 110 * (x - slant * y + wobble * Math.sin(i / 5)), 60 + 110 * (y + wobble * Math.cos(i / 7))]));
});
const wobbles = [0.01, 0.02, 0.03];
const mirrored = (strokes) => strokes.map((s) => ({ points: s.points.map((p) => ({ x: 520 - p.x, y: p.y })) }));
const OTHER_CHARS = [...LETTER_CHARS, ...DIGIT_CHARS].filter((ch) => !REVERSAL_BUDDIES.includes(ch));

test('every other letter and digit is recognised, however densely the screen reports points', () => {
  for (const ch of OTHER_CHARS) {
    assert.ok(LETTER_TEMPLATES[ch], `missing shape for ${ch}`);
    for (const variant of LETTER_TEMPLATES[ch]) {
      for (const perStep of [1, 6, 30]) {
        assert.equal(summarizeStrokes(handDrawn(variant, { perStep }), ch), 'forward', `${ch} at density ${perStep}`);
      }
    }
  }
});

test('backwards letters and digits are reversed; symmetrical ones never are', () => {
  for (const ch of 'cfhjkrsz2345679') for (const wobble of wobbles) for (const slant of [0, 0.1, 0.2]) {
    assert.equal(summarizeStrokes(handDrawn(LETTER_TEMPLATES[ch][0], { wobble, slant }), ch), 'forward', `${ch} ${wobble} ${slant}`);
  }
  for (const ch of 'cfhjkrsz2345679') {
    assert.equal(summarizeStrokes(mirrored(handDrawn(LETTER_TEMPLATES[ch][0])), ch), 'reversed', ch);
  }
  for (const ch of 'ilmotuvwx018') {
    assert.equal(summarizeStrokes(mirrored(handDrawn(LETTER_TEMPLATES[ch][0])), ch), 'forward', ch);
  }
});

test('a different character, a scribble, or a stray line is unclear for any letter', () => {
  for (const [drawn, wanted] of ['ks', 'xo', 'mc', 'va', 'wz', '7e', '4g', 'lo', 'cs', 'hu']) {
    assert.equal(summarizeStrokes(handDrawn(LETTER_TEMPLATES[drawn][0]), wanted), 'unclear', `${drawn} for ${wanted}`);
  }
  const scribble = stroke(...Array.from({ length: 80 }, (_, i) => [200 + (i % 2) * 80, 60 + i * 1.4]));
  for (const ch of OTHER_CHARS) {
    assert.equal(summarizeStrokes([scribble], ch), 'unclear', `scribble for ${ch}`);
    assert.equal(summarizeStrokes([line(100, 100, 300, 102)], ch), 'unclear', `flat line for ${ch}`);
    assert.equal(summarizeStrokes([], ch), '');
  }
});
