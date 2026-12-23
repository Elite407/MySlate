/**
 * On-device letter-shape check for b / d / p / q. Only the one-word summary leaves the browser,
 * never the points (COPPA zero-PII).
 *
 * Each of these letters is a tall stem with a round bowl on one side, so the check finds the stem
 * and looks at where the rest of the ink sits. It uses every stroke, so stroke order and pen lifts
 * do not matter.
 */
const LETTER_SHAPES = {
  b: { bowlSide: 'right', bowlLow: true },
  d: { bowlSide: 'left', bowlLow: true },
  p: { bowlSide: 'right', bowlLow: false },
  q: { bowlSide: 'left', bowlLow: false },
};

const MIN_HEIGHT_PX = 40;
const MIN_WIDTH_TO_HEIGHT = 0.2;
const MAX_WIDTH_TO_HEIGHT = 1.6;
const STEM_WINDOW = 0.25; // share of the letter's width
const STEM_MIN_EXTENT = 0.85; // share of the letter's height
const STEM_MAX_SPREAD = 0.5; // a wider "stem" is a scribble
const BOWL_MIN_SHARE = 0.75;
const BOWL_MIN_INK = 0.2;

/** Evenly spaced points, so a slowly drawn section does not outweigh a quick one. */
function samplePath(strokes, spacing) {
  const samples = [];
  strokes.forEach(({ points }) => {
    if (points.length < 2) return;
    samples.push(points[0]);
    for (let i = 1; i < points.length; i += 1) {
      const from = points[i - 1];
      const to = points[i];
      const steps = Math.ceil(Math.hypot(to.x - from.x, to.y - from.y) / spacing);
      for (let s = 1; s <= steps; s += 1) {
        samples.push({ x: from.x + ((to.x - from.x) * s) / steps, y: from.y + ((to.y - from.y) * s) / steps });
      }
    }
  });
  return samples;
}

/** Centre of the tall stem (0 = left edge, 1 = right edge), or null when there is no single stem. */
function findStem(points) {
  const centers = [];
  for (let left = 0; left <= 1 - STEM_WINDOW + 1e-9; left += 0.05) {
    const ys = points.filter((p) => p.x >= left && p.x <= left + STEM_WINDOW).map((p) => p.y);
    if (ys.length && Math.max(...ys) - Math.min(...ys) >= STEM_MIN_EXTENT) {
      centers.push(left + STEM_WINDOW / 2);
    }
  }
  if (!centers.length) return null;
  const first = centers[0];
  const last = centers[centers.length - 1];
  return last - first > STEM_MAX_SPREAD ? null : (first + last) / 2;
}

/**
 * @returns {'' | 'forward' | 'reversed' | 'unclear'} '' means nothing was drawn; 'unclear' means the
 * ink does not look like the letter or its mirror image.
 */
export function summarizeStrokes(strokes, letter) {
  const shape = LETTER_SHAPES[letter];
  const ink = samplePath(strokes, 3);
  if (!shape || ink.length === 0) return '';

  const xs = ink.map((p) => p.x);
  const ys = ink.map((p) => p.y);
  const minX = Math.min(...xs);
  const minY = Math.min(...ys);
  const width = Math.max(...xs) - minX;
  const height = Math.max(...ys) - minY;
  const ratio = width / height;
  if (height < MIN_HEIGHT_PX || ratio < MIN_WIDTH_TO_HEIGHT || ratio > MAX_WIDTH_TO_HEIGHT) return 'unclear';

  const points = ink.map((p) => ({ x: (p.x - minX) / width, y: (p.y - minY) / height }));
  const stem = findStem(points);
  if (stem === null) return 'unclear';

  const right = points.filter((p) => p.x > stem + STEM_WINDOW / 2);
  const left = points.filter((p) => p.x < stem - STEM_WINDOW / 2);
  const bowlSide = right.length >= left.length ? 'right' : 'left';
  const bowl = bowlSide === 'right' ? right : left;
  if (bowl.length < BOWL_MIN_INK * points.length
    || bowl.length < BOWL_MIN_SHARE * (left.length + right.length)) return 'unclear';

  // b vs p and d vs q differ by height, not direction: a different letter is not a mirror image.
  const bowlLow = bowl.reduce((sum, p) => sum + p.y, 0) / bowl.length > 0.5;
  if (bowlLow !== shape.bowlLow) return 'unclear';

  return bowlSide === shape.bowlSide ? 'forward' : 'reversed';
}

export { analyzeWordSpacing } from './letterGuides.js';
