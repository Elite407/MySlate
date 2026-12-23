/**
 * On-device handwriting guide metadata for lowercase letters (a-z) and digits (0-9),
 * plus horizontal word-spacing feedback. Zero stroke points leave the browser (COPPA zero-PII).
 */

export const CANVAS_WIDTH = 520;
export const CANVAS_HEIGHT = 230;

export const LETTER_CHARS = 'abcdefghijklmnopqrstuvwxyz'.split('');
export const DIGIT_CHARS = '0123456789'.split('');
export const REVERSAL_BUDDIES = ['b', 'd', 'p', 'q'];

const GUIDE_ENTRIES = [
  { char: 'a', startDot: { x: 282, y: 92 }, cue: 'Start near the middle line, curve left like a “c”, go up, then pull straight down!', isReversalRisk: false },
  { char: 'b', startDot: { x: 232, y: 66 }, cue: 'Tall bat down first, then bounce the ball to the right!', isReversalRisk: true },
  { char: 'c', startDot: { x: 285, y: 94 }, cue: 'Start near the top right and curve left like an open moon!', isReversalRisk: false },
  { char: 'd', startDot: { x: 274, y: 92 }, cue: 'Make the round curve to the left first, then zoom up for the tall stick and back down!', isReversalRisk: true },
  { char: 'e', startDot: { x: 236, y: 122 }, cue: 'Zip across the middle, then loop up and around to the left!', isReversalRisk: false },
  { char: 'f', startDot: { x: 276, y: 70 }, cue: 'Curve over the top hook, pull straight down, then give it a little crossbar!', isReversalRisk: false },
  { char: 'g', startDot: { x: 276, y: 92 }, cue: 'Curve left like a “c”, close it up, then drop down and hook left below the line!', isReversalRisk: false },
  { char: 'h', startDot: { x: 232, y: 66 }, cue: 'Tall stick straight down, bounce back up to the middle, and hop over to the right!', isReversalRisk: false },
  { char: 'i', startDot: { x: 260, y: 90 }, cue: 'Little stick straight down, then tap a friendly dot on top!', isReversalRisk: false },
  { char: 'j', startDot: { x: 262, y: 90 }, cue: 'Straight down past the line, curl left like an umbrella handle, then add a dot!', isReversalRisk: false },
  { char: 'k', startDot: { x: 232, y: 66 }, cue: 'Tall stick down, then slant in from the middle and kick out to the bottom!', isReversalRisk: false },
  { char: 'l', startDot: { x: 260, y: 66 }, cue: 'One smooth tall stick straight down from top to bottom!', isReversalRisk: false },
  { char: 'm', startDot: { x: 218, y: 90 }, cue: 'Short stick down, bounce up for one rainbow hump, then one more hump!', isReversalRisk: false },
  { char: 'n', startDot: { x: 232, y: 90 }, cue: 'Short stick down, bounce back up, and draw one smooth arch to the right!', isReversalRisk: false },
  { char: 'o', startDot: { x: 260, y: 86 }, cue: 'Start at the top and trace a big round circle going left all the way home!', isReversalRisk: false },
  { char: 'p', startDot: { x: 232, y: 90 }, cue: 'Straight line down below the line, then hop up and around to the right!', isReversalRisk: true },
  { char: 'q', startDot: { x: 278, y: 92 }, cue: 'Curve left first for the round head, then drop the tail straight down!', isReversalRisk: true },
  { char: 'r', startDot: { x: 240, y: 90 }, cue: 'Short stick down, trace back up, and add a tiny curve to the right!', isReversalRisk: false },
  { char: 's', startDot: { x: 280, y: 94 }, cue: 'Curve left like a small “c”, slide down right, then curve back left!', isReversalRisk: false },
  { char: 't', startDot: { x: 256, y: 68 }, cue: 'Tall stick straight down, then zip a friendly belt across the middle!', isReversalRisk: false },
  { char: 'u', startDot: { x: 232, y: 90 }, cue: 'Pull down, curve right like a smile, go up, and pull straight down!', isReversalRisk: false },
  { char: 'v', startDot: { x: 230, y: 90 }, cue: 'Slide down to the bottom point, then zoom straight up to the right!', isReversalRisk: false },
  { char: 'w', startDot: { x: 214, y: 90 }, cue: 'Slide down, bounce up, slide down, bounce up — two happy valleys!', isReversalRisk: false },
  { char: 'x', startDot: { x: 232, y: 90 }, cue: 'Slant down to the right first, then lift and cross down to the left!', isReversalRisk: false },
  { char: 'y', startDot: { x: 232, y: 90 }, cue: 'Slant down to the middle, lift, then slant down past the bottom line!', isReversalRisk: false },
  { char: 'z', startDot: { x: 232, y: 90 }, cue: 'Zip across the top right, slide down left, and zip across the bottom!', isReversalRisk: false },
  { char: '0', startDot: { x: 260, y: 70 }, cue: 'Start at the top and curve left all the way around to close the tall oval!', isReversalRisk: false },
  { char: '1', startDot: { x: 256, y: 70 }, cue: 'One straight stick from the very top down to the bottom line!', isReversalRisk: false },
  { char: '2', startDot: { x: 234, y: 84 }, cue: 'Curve up and around to the right, slide down left, then zip straight across the bottom!', isReversalRisk: false },
  { char: '3', startDot: { x: 234, y: 80 }, cue: 'Curve around right to the middle, pause, then make another round curve right!', isReversalRisk: false },
  { char: '4', startDot: { x: 268, y: 70 }, cue: 'Slant down left to the middle, slide right, lift, then pull a straight stick down!', isReversalRisk: false },
  { char: '5', startDot: { x: 240, y: 70 }, cue: 'Short stick down, big belly curving right, then add the top hat!', isReversalRisk: false },
  { char: '6', startDot: { x: 274, y: 72 }, cue: 'Curve down to the left, roll along the bottom, and tuck a snug circle inside!', isReversalRisk: false },
  { char: '7', startDot: { x: 232, y: 70 }, cue: 'Zip straight across the top to the right, then slide down to the bottom left!', isReversalRisk: false },
  { char: '8', startDot: { x: 264, y: 72 }, cue: 'Make an “S” sliding down, then loop back up right to close the figure eight!', isReversalRisk: false },
  { char: '9', startDot: { x: 276, y: 90 }, cue: 'Draw a neat circle at the top starting left, close it up, then pull a straight stick down!', isReversalRisk: false },
];

export const LETTER_GUIDES = Object.freeze(
  Object.fromEntries(GUIDE_ENTRIES.map((entry) => [entry.char, Object.freeze({
    ...entry,
    startDot: Object.freeze({ ...entry.startDot }),
  })])),
);

function firstGuideChar(value) {
  if (typeof value !== 'string') return null;
  const cleaned = value.trim().toLowerCase();
  for (const ch of cleaned) {
    if (LETTER_GUIDES[ch]) return ch;
  }
  return null;
}

/**
 * Returns guide metadata for a prompt word or fallback letter, always returning a valid guide.
 */
export function getGuideForPrompt(word, fallbackLetter) {
  const key = firstGuideChar(word) || firstGuideChar(fallbackLetter) || 'a';
  return LETTER_GUIDES[key];
}

function getHorizontalSpan(stroke) {
  if (!stroke || !Array.isArray(stroke.points) || stroke.points.length < 2) return null;
  let minX = Infinity;
  let maxX = -Infinity;
  let validCount = 0;
  for (const pt of stroke.points) {
    if (!pt || !Number.isFinite(pt.x) || !Number.isFinite(pt.y)) continue;
    validCount += 1;
    if (pt.x < minX) minX = pt.x;
    if (pt.x > maxX) maxX = pt.x;
  }
  return validCount >= 2 ? { minX, maxX } : null;
}

/**
 * Measures horizontal gap consistency across non-overlapping stroke groups on a word-tracing canvas.
 * Overlapping or touching strokes (such as a stem + bowl in "b" or a crossbar in "t") merge into
 * one group so single multi-stroke letters report "insufficient" rather than "crowded".
 *
 * @returns {{ status: 'even' | 'crowded' | 'wide' | 'insufficient', tip: string }}
 */
export function analyzeWordSpacing(strokes) {
  const insufficient = {
    status: 'insufficient',
    tip: 'Trace 2 or more letters side by side to check your spacing!',
  };
  if (!Array.isArray(strokes) || strokes.length === 0) return insufficient;

  const spans = strokes
    .map(getHorizontalSpan)
    .filter(Boolean)
    .sort((a, b) => a.minX - b.minX);
  if (spans.length < 2) return insufficient;

  const groups = [{ ...spans[0] }];
  for (let i = 1; i < spans.length; i += 1) {
    const curr = groups[groups.length - 1];
    const next = spans[i];
    if (next.minX <= curr.maxX) {
      curr.maxX = Math.max(curr.maxX, next.maxX);
    } else {
      groups.push({ ...next });
    }
  }
  if (groups.length < 2) return insufficient;

  const rawAvgWidth = groups.reduce((sum, g) => sum + (g.maxX - g.minX), 0) / groups.length;
  const avgWidth = Math.max(20, rawAvgWidth);
  const gaps = [];
  for (let i = 1; i < groups.length; i += 1) {
    gaps.push(groups[i].minX - groups[i - 1].maxX);
  }

  const minGap = Math.min(...gaps);
  const maxGap = Math.max(...gaps);
  const avgGap = gaps.reduce((sum, g) => sum + g, 0) / gaps.length;

  const crowdedThreshold = Math.max(8, avgWidth * 0.25);
  const wideThreshold = Math.max(52, avgWidth * 1.35);

  if (minGap < crowdedThreshold) {
    return {
      status: 'crowded',
      tip: 'Letters are cozy close — try leaving one gentle finger-space between them!',
    };
  }
  if (maxGap > wideThreshold || (gaps.length >= 2 && maxGap > avgGap * 1.45 && maxGap - minGap > 24)) {
    return {
      status: 'wide',
      tip: 'Big jump between letters — try keeping a steady finger-space!',
    };
  }
  return {
    status: 'even',
    tip: 'Nice, even spaces between your letters!',
  };
}
