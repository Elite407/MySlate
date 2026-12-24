import { LETTER_TEMPLATES } from './letterShapes.js';

/**
 * On-device letter-shape check for a-z and 0-9. Only the one-word summary leaves the browser,
 * never the points (COPPA zero-PII).
 *
 * b / d / p / q get their own check because telling them apart is the whole exercise; everything else
 * is compared with a shape template further down. Each of these four is a tall stem with a round bowl on one side, so the check finds the stem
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

const TEMPLATE_SPACING = 0.03; // template characters are about 1 high
const MIN_THIN_RATIO = 0.3; // below this (l, 1, i) width is wobble, not shape
const MAX_STRETCH = 1.7; // how far a child's proportions may differ from the template's
const NEAR = 0.14;
const MIN_NEAR_SHARE = 0.85;
const MAX_DISTANCE = 0.085;
const MIRROR_MARGIN = 0.008; // a backwards 6 differs only in its tail
const SYMMETRICAL = 'ilmotuvwx018'; // cannot be written backwards
const LOOKALIKE_MARGIN = 0.02;
const SAME_SHAPE = ['il1', 'o0']; // drawn alike, so never held against each other
const MAX_INK_TO_TEMPLATE = 3.2; // retracing a line is fine, filling the box is not

/** Points at equal distances along each stroke, however densely the screen reported them. */
function resample(strokes, spacing) {
  const samples = [];
  strokes.forEach(({ points }) => {
    if (points.length < 2) return;
    samples.push(points[0]);
    let untilNext = spacing;
    for (let i = 1; i < points.length; i += 1) {
      const from = points[i - 1];
      const to = points[i];
      const length = Math.hypot(to.x - from.x, to.y - from.y);
      let along = untilNext;
      for (; along <= length; along += spacing) {
        samples.push({ x: from.x + ((to.x - from.x) * along) / length, y: from.y + ((to.y - from.y) * along) / length });
      }
      untilNext = along - length;
    }
    samples.push(points[points.length - 1]);
  });
  return samples;
}

const toStrokes = (variant) => variant.map((points) => ({ points: points.map(([x, y]) => ({ x, y })) }));

function boundsOf(points) {
  const xs = points.map((p) => p.x);
  const ys = points.map((p) => p.y);
  const minX = Math.min(...xs);
  const minY = Math.min(...ys);
  return { minX, minY, width: Math.max(...xs) - minX, height: Math.max(...ys) - minY };
}

const TEMPLATES = Object.entries(LETTER_TEMPLATES).flatMap(([char, variants]) => variants.map((variant) => {
  const points = resample(toStrokes(variant), TEMPLATE_SPACING);
  return { char, points, bounds: boundsOf(points) };
}));

/** Moves and scales the ink onto the template, forgiving a letter drawn somewhat too wide or narrow. */
function fitToTemplate(ink, inkBounds, { bounds }) {
  const scaleY = bounds.height / inkBounds.height;
  let scaleX = scaleY;
  if (bounds.width / bounds.height >= MIN_THIN_RATIO && inkBounds.width > 0) {
    const wanted = bounds.width / inkBounds.width;
    scaleX = Math.min(scaleY * MAX_STRETCH, Math.max(scaleY / MAX_STRETCH, wanted));
  }
  const offsetX = bounds.minX + bounds.width / 2 - (inkBounds.minX + inkBounds.width / 2) * scaleX;
  const offsetY = bounds.minY - inkBounds.minY * scaleY;
  return ink.map((p) => ({ x: p.x * scaleX + offsetX, y: p.y * scaleY + offsetY }));
}

function nearest(from, to) {
  let total = 0;
  let near = 0;
  from.forEach((a) => {
    let best = Infinity;
    to.forEach((b) => {
      const d = (a.x - b.x) ** 2 + (a.y - b.y) ** 2;
      if (d < best) best = d;
    });
    const distance = Math.sqrt(best);
    total += distance;
    if (distance <= NEAR) near += 1;
  });
  return { mean: total / from.length, nearShare: near / from.length };
}

/** Compares both ways, so missing parts and extra ink each count against the match. */
function matchTemplate(ink, inkBounds, template) {
  const fitted = fitToTemplate(ink, inkBounds, template);
  const extra = nearest(fitted, template.points);
  const missing = nearest(template.points, fitted);
  const distance = (extra.mean + missing.mean) / 2;
  return {
    distance,
    ok: distance <= MAX_DISTANCE && extra.nearShare >= MIN_NEAR_SHARE && missing.nearShare >= MIN_NEAR_SHARE,
  };
}

const bestMatch = (ink, inkBounds, templates) => templates
  .map((template) => matchTemplate(ink, inkBounds, template))
  .reduce((best, m) => (Number(m.ok) - Number(best.ok) || best.distance - m.distance) > 0 ? m : best);

function summarizeByTemplate(strokes, letter) {
  const raw = resample(strokes, 3);
  if (raw.length === 0) return '';
  const { height, width } = boundsOf(raw);
  if (Math.max(height, width) < MIN_HEIGHT_PX || height === 0) return 'unclear';

  // Resample relative to size so a big and a small letter are compared with equal detail.
  const ink = resample(strokes, Math.max(1, height * TEMPLATE_SPACING));
  const own = TEMPLATES.filter((t) => t.char === letter);
  if (ink.length > MAX_INK_TO_TEMPLATE * Math.max(...own.map((t) => t.points.length / t.bounds.height))) return 'unclear';

  const direct = bestMatch(ink, boundsOf(ink), own);
  const flipped = ink.map((p) => ({ x: -p.x, y: p.y }));
  const mirror = bestMatch(flipped, boundsOf(flipped), own);
  if (!SYMMETRICAL.includes(letter) && mirror.ok && mirror.distance < direct.distance - MIRROR_MARGIN) return 'reversed';
  if (!direct.ok) return 'unclear';

  // A clearly better match for another character means the child drew that one instead.
  const inkBounds = boundsOf(ink);
  const twins = SAME_SHAPE.find((group) => group.includes(letter)) || letter;
  const other = Math.min(...TEMPLATES.filter((t) => !twins.includes(t.char))
    .map((t) => matchTemplate(ink, inkBounds, t).distance));
  return other < direct.distance - LOOKALIKE_MARGIN ? 'unclear' : 'forward';
}

/**
 * @returns {'' | 'forward' | 'reversed' | 'unclear'} '' means nothing was drawn; 'unclear' means the
 * ink does not look like the letter or its mirror image.
 */
export function summarizeStrokes(strokes, letter) {
  const shape = LETTER_SHAPES[letter];
  if (!shape && LETTER_TEMPLATES[letter]) return summarizeByTemplate(strokes, letter);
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
