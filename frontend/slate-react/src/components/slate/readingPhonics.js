// Pure phonics, decodable story bank, word-tracking, and mic-notice helpers for ReadingCoach.
// No React or browser globals required at import time (safe under Node unit tests).

export const DIGRAPHS = new Set(['sh', 'th', 'ch', 'ph', 'wh', 'ck']);
export const VOWEL_TEAMS = new Set(['oa', 'ee', 'ea', 'ai', 'ay', 'oo', 'ou', 'ow']);

const VOWELS = new Set(['a', 'e', 'i', 'o', 'u']);
const SILENT_E_EXCEPTIONS = new Set([
  'have', 'give', 'love', 'come', 'some', 'done', 'gone', 'none', 'were',
  'live', 'above', 'glove', 'shove', 'move', 'prove', 'are', 'one', 'eye', 'owe',
]);

// Text-to-speech reads bare letters as their names ("b" -> "bee") and spells out strings such as "shh",
// so every sound is a spelling that Microsoft's US voices were measured to pronounce as that sound.
// Browsers offer no phoneme input; recorded clips would be the next step up in quality.
const LETTER_SOUNDS = {
  a: 'ahh', b: 'buh', c: 'kuh', d: 'duh', e: 'eh', f: 'fuh', g: 'guh', h: 'huh', i: 'ihh',
  j: 'juh', k: 'kuh', l: 'luh', m: 'muh', n: 'nuh', o: 'ah', p: 'puh', q: 'kwuh', r: 'ruh',
  s: 'sih', t: 'tuh', u: 'uh', v: 'vuh', w: 'wuh', x: 'icks', y: 'yuh', z: 'zih',
};
const LONG_VOWELS = { a: 'eigh', e: 'e', i: 'eye', o: 'oh', u: 'you', y: 'eye' };

const CHUNK_SPOKEN_MAP = {
  sh: 'shuhh',
  th: 'thih',
  ch: 'chuh',
  ph: 'fuh',
  wh: 'wuh',
  ck: 'kuh',
  qu: 'kwuh',
  oa: 'oh',
  ee: 'e',
  ea: 'e',
  ai: 'eigh',
  ay: 'eigh',
  oo: 'ooh',
  ou: 'ow',
  ow: 'oh',
};
// "ow" as in cow rather than snow.
const OW_AS_IN_COW = /^(?:[chnvw]ow|plow|brow|owl|howl|growl|gown|town|down|brown|clown|crown|frown|drown|crowd|flower|power|tower|shower)$/;

const BAND_PACE = {
  '4-5': 0.78,
  '6-7': 0.86,
  '8-9': 0.94,
};

const BAND_BLEND_PACE = {
  '4-5': 0.72,
  '6-7': 0.78,
  '8-9': 0.85,
};

// Covers all V24 K-3 Reading Foundations words plus extra decodable story lines per band.
export const DECODABLE_STORY_BANK = {
  '4-5': [
    {
      targetWord: 'cat',
      sentence: 'The cat sat on the mat.',
      storyTitle: 'Mat Nap',
      skillName: 'CVC Short Vowels',
      band: '4-5',
    },
    {
      targetWord: 'hop',
      sentence: 'A red fox can hop fast.',
      storyTitle: 'Fox Run',
      skillName: 'CVC Short Vowels',
      band: '4-5',
    },
    {
      targetWord: 'red',
      sentence: 'A red hen ran to bed.',
      storyTitle: 'Red Hen',
      skillName: 'Letter Sounds',
      band: '4-5',
    },
    {
      targetWord: 'sun',
      sentence: 'The warm sun is up today.',
      storyTitle: 'Sun Day',
      skillName: 'Letter Sounds',
      band: '4-5',
    },
    {
      targetWord: 'dog',
      sentence: 'My big dog can wag and run.',
      storyTitle: 'Happy Pup',
      skillName: 'CVC Short Vowels',
      band: '4-5',
    },
    {
      targetWord: 'map',
      sentence: 'We look at the fun map.',
      storyTitle: 'Park Walk',
      skillName: 'CVC Short Vowels',
      band: '4-5',
    },
    {
      targetWord: 'cup',
      sentence: 'Tip the little cup with care.',
      storyTitle: 'Tea Time',
      skillName: 'Letter Sounds',
      band: '4-5',
    },
    {
      targetWord: 'hat',
      sentence: 'Dad put on a tan hat.',
      storyTitle: 'Sunny Walk',
      skillName: 'CVC Short Vowels',
      band: '4-5',
    },
  ],
  '6-7': [
    {
      targetWord: 'cake',
      sentence: 'Sam will bake a cake at home.',
      storyTitle: 'Bake Day',
      skillName: 'Silent-E Words',
      band: '6-7',
    },
    {
      targetWord: 'cape',
      sentence: 'She put on a bright red cape.',
      storyTitle: 'Red Cape',
      skillName: 'Silent-E Words',
      band: '6-7',
    },
    {
      targetWord: 'ship',
      sentence: 'We wave at the big white ship.',
      storyTitle: 'Harbor Wave',
      skillName: 'Digraphs (sh, th, ch)',
      band: '6-7',
    },
    {
      targetWord: 'thin',
      sentence: 'She drew a thin shape on the page.',
      storyTitle: 'Shape Book',
      skillName: 'Digraphs (sh, th, ch)',
      band: '6-7',
    },
    {
      targetWord: 'chat',
      sentence: 'Two pals stop to chat at lunch.',
      storyTitle: 'Lunch Pals',
      skillName: 'Digraphs (sh, th, ch)',
      band: '6-7',
    },
    {
      targetWord: 'duck',
      sentence: 'A yellow duck swam by the dock.',
      storyTitle: 'Pond Swim',
      skillName: 'Digraphs (sh, th, ch)',
      band: '6-7',
    },
    {
      targetWord: 'whip',
      sentence: 'Mom will whip up cream for pie.',
      storyTitle: 'Kitchen Help',
      skillName: 'Digraphs (sh, th, ch)',
      band: '6-7',
    },
    {
      targetWord: 'bike',
      sentence: 'We ride our blue bike down the lane.',
      storyTitle: 'Lane Ride',
      skillName: 'Silent-E Words',
      band: '6-7',
    },
  ],
  '8-9': [
    {
      targetWord: 'boat',
      sentence: 'We sail the little boat across the calm bay.',
      storyTitle: 'Bay Sail',
      skillName: 'Vowel Teams (oa, ee, ea)',
      band: '8-9',
    },
    {
      targetWord: 'seed',
      sentence: 'Plant a tiny seed in warm garden soil.',
      storyTitle: 'Garden Sprout',
      skillName: 'Vowel Teams (oa, ee, ea)',
      band: '8-9',
    },
    {
      targetWord: 'bright',
      sentence: 'A bright beam lit the morning trail.',
      storyTitle: 'Morning Trail',
      skillName: 'Reading Fluency',
      band: '8-9',
    },
    {
      targetWord: 'beach',
      sentence: 'We read our favorite book on the sunny beach.',
      storyTitle: 'Sunny Beach',
      skillName: 'Reading Fluency',
      band: '8-9',
    },
    {
      targetWord: 'rain',
      sentence: 'Soft rain taps the window near our desk.',
      storyTitle: 'Rainy Desk',
      skillName: 'Vowel Teams (oa, ee, ea)',
      band: '8-9',
    },
    {
      targetWord: 'play',
      sentence: 'After lunch we play a gentle team game.',
      storyTitle: 'Team Game',
      skillName: 'Reading Fluency',
      band: '8-9',
    },
    {
      targetWord: 'moon',
      sentence: 'The silver moon glows above the quiet pine trees.',
      storyTitle: 'Night Sky',
      skillName: 'Vowel Teams (oa, ee, ea)',
      band: '8-9',
    },
    {
      targetWord: 'cloud',
      sentence: 'A puffy cloud drifted past the hillside.',
      storyTitle: 'Sky Watch',
      skillName: 'Reading Fluency',
      band: '8-9',
    },
    {
      targetWord: 'snow',
      sentence: 'Fresh snow rests on the wooden fence rail.',
      storyTitle: 'Winter Rail',
      skillName: 'Vowel Teams (oa, ee, ea)',
      band: '8-9',
    },
    {
      targetWord: 'phone',
      sentence: 'Dad took a short call on his desk phone.',
      storyTitle: 'Desk Call',
      skillName: 'Digraphs (sh, th, ch)',
      band: '8-9',
    },
  ],
};

// Direct word -> story entry lookup across all bands.
export const STORY_ENTRY_BY_WORD = Object.values(DECODABLE_STORY_BANK)
  .flat()
  .reduce((acc, entry) => {
    if (!acc[entry.targetWord]) acc[entry.targetWord] = entry;
    return acc;
  }, {});

// Direct word -> decodable sentence lookup covering all V24 words + story bank words.
export const SENTENCE_BY_WORD = Object.values(DECODABLE_STORY_BANK)
  .flat()
  .reduce((acc, entry) => {
    if (!acc[entry.targetWord]) acc[entry.targetWord] = entry.sentence;
    return acc;
  }, {});

const FALLBACK_TEMPLATES_BY_BAND = {
  '4-5': [
    (w) => `I can read the word ${w}.`,
    (w) => `Say ${w} slowly with me.`,
    (w) => `Point and read ${w} out loud.`,
    (w) => `We see ${w} right here.`,
  ],
  '6-7': [
    (w) => `Can you read the word ${w}?`,
    (w) => `Sound out ${w} nice and clear.`,
    (w) => `We found ${w} in our book.`,
    (w) => `Read ${w} smoothly out loud.`,
  ],
  '8-9': [
    (w) => `Read ${w} clearly inside this line.`,
    (w) => `Listen to every sound inside ${w}.`,
    (w) => `Practice reading ${w} with a steady voice.`,
    (w) => `We spotted ${w} on our reading page.`,
  ],
};

export function normalizeBand(band) {
  if (band === '4-5' || band === '6-7' || band === '8-9') return band;
  return '6-7';
}

export function cleanWord(raw) {
  return String(raw || '').toLowerCase().replace(/[^a-z]/g, '');
}

export function getBandPace(band, mode = 'word') {
  const safeBand = normalizeBand(band);
  return mode === 'blend' ? BAND_BLEND_PACE[safeBand] : BAND_PACE[safeBand];
}

function stableHash(str) {
  let hash = 0;
  for (let i = 0; i < str.length; i += 1) {
    hash = ((hash << 5) - hash + str.charCodeAt(i)) | 0;
  }
  return Math.abs(hash);
}

/**
 * Returns a decodable sentence for any target word:
 * 1) Known V24 / story-bank sentence if mapped
 * 2) Supplied promptText if it is a full sentence (not "Read aloud: ...")
 * 3) Clean, band-appropriate fallback template for any new V26 reading word
 */
export function getDecodableSentence(targetWord, promptText = '', band = '6-7') {
  const word = cleanWord(targetWord);
  if (!word) return String(promptText || '').trim();
  if (SENTENCE_BY_WORD[word]) return SENTENCE_BY_WORD[word];

  const trimmedPrompt = String(promptText || '').trim();
  const isBarePrompt =
    !trimmedPrompt ||
    /^read\s+aloud\s*:/i.test(trimmedPrompt) ||
    cleanWord(trimmedPrompt) === word;
  if (!isBarePrompt && trimmedPrompt.includes(' ')) {
    return trimmedPrompt;
  }

  const templates = FALLBACK_TEMPLATES_BY_BAND[normalizeBand(band)];
  return templates[stableHash(word) % templates.length](word);
}

export function getBandFallbackPrompts(band = '6-7') {
  const safeBand = normalizeBand(band);
  return DECODABLE_STORY_BANK[safeBand].map((entry) => ({
    questionId: null,
    targetWord: entry.targetWord,
    sentence: entry.sentence,
    storyTitle: entry.storyTitle,
    band: entry.band,
    skillName: entry.skillName,
  }));
}

export function normalizeReadingPrompt(raw, fallbackBand = '6-7') {
  const word = cleanWord(raw?.targetWord);
  if (!word) return null;
  const entry = STORY_ENTRY_BY_WORD[word];
  const band = normalizeBand(raw?.band || entry?.band || fallbackBand);
  return {
    questionId: raw?.questionId ?? null,
    targetWord: word,
    sentence: getDecodableSentence(word, raw?.promptText, band),
    storyTitle: entry?.storyTitle || 'Reading Practice',
    band,
    skillName: raw?.skillName || entry?.skillName || 'Reading Practice',
  };
}

function isVowel(ch) {
  return VOWELS.has(ch);
}

function hasSilentE(word) {
  const len = word.length;
  if (len < 3 || word[len - 1] !== 'e') return false;
  if (SILENT_E_EXCEPTIONS.has(word)) return false;

  const prev = word[len - 2];
  const beforePrev = word[len - 3];
  if (isVowel(prev)) return false;
  if (!isVowel(beforePrev)) return false;

  // Avoid marking vowel-team words like "house", "cheese", "leave" as silent-e.
  if (len >= 4 && isVowel(word[len - 4])) return false;

  return true;
}

/** The sound a single letter makes at this spot in the word. */
function letterSound(word, i, silentE) {
  const ch = word[i];
  const next = word[i + 1];
  if (ch === 'c' && 'eiy'.includes(next || '-')) return LETTER_SOUNDS.s;
  if (ch === 'g' && silentE && i === word.length - 2) return LETTER_SOUNDS.j;
  if (ch === 'y' && i > 0) return [...word.slice(0, i)].some(isVowel) ? LONG_VOWELS.e : LONG_VOWELS.y;
  if (isVowel(ch)) {
    const longBySilentE = silentE && i === word.length - 3;
    // An open syllable such as "me" or "go" also says the vowel's name.
    const openSyllable = i > 0 && i === word.length - 1 && ![...word.slice(0, i)].some(isVowel);
    if (longBySilentE || (openSyllable && word !== 'the')) return LONG_VOWELS[ch];
    if (openSyllable) return LETTER_SOUNDS.u;
  }
  return LETTER_SOUNDS[ch] || ch;
}

/**
 * Splits a word into readable sound chunks highlighting:
 * - digraphs: sh, th, ch, ph, wh, ck
 * - vowel teams: oa, ee, ea, ai, ay, oo, ou, ow
 * - silent-e: final magic e in CVCe/CCVCe words (marked spoken: false)
 * - single letters (a doubled consonant such as "ll" is one sound; "qu" stays together)
 */
export function splitIntoPhonemeChunks(word) {
  const clean = cleanWord(word);
  if (!clean) return [];

  const silentE = hasSilentE(clean);
  const chunks = [];
  let i = 0;

  while (i < clean.length) {
    const pair = clean.slice(i, i + 2);
    if (pair.length === 2 && DIGRAPHS.has(pair)) {
      chunks.push({
        text: pair,
        kind: 'digraph',
        label: 'digraph',
        say: CHUNK_SPOKEN_MAP[pair] || pair,
        spoken: true,
      });
      i += 2;
      continue;
    }

    if (pair.length === 2 && VOWEL_TEAMS.has(pair)) {
      chunks.push({
        text: pair,
        kind: 'vowel-team',
        label: 'vowel team',
        say: pair === 'ow' && OW_AS_IN_COW.test(clean) ? 'ow' : CHUNK_SPOKEN_MAP[pair] || pair,
        spoken: true,
      });
      i += 2;
      continue;
    }

    const doubled = pair.length === 2 && pair[0] === pair[1] && !isVowel(pair[0]);
    if (pair === 'qu' || doubled) {
      chunks.push({
        text: pair,
        kind: 'letter',
        label: pair,
        say: CHUNK_SPOKEN_MAP[pair] || LETTER_SOUNDS[pair[0]],
        spoken: true,
      });
      i += 2;
      continue;
    }

    if (silentE && i === clean.length - 1) {
      chunks.push({
        text: clean[i],
        kind: 'silent-e',
        label: 'silent e',
        say: '',
        spoken: false,
      });
      i += 1;
      continue;
    }

    const ch = clean[i];
    chunks.push({
      text: ch,
      kind: 'letter',
      label: ch,
      say: letterSound(clean, i, silentE),
      spoken: true,
    });
    i += 1;
  }

  return chunks;
}

/**
 * Returns the spoken slow-blend sequence (chunk indexes + speech text) for a word.
 * Silent-e chunks are omitted from spoken steps so pre-readers hear only sounded parts.
 */
export function buildBlendSequence(word) {
  const chunks = splitIntoPhonemeChunks(word);
  return chunks
    .map((chunk, chunkIndex) => ({ chunkIndex, ...chunk }))
    .filter((item) => item.spoken);
}

/**
 * Builds tracked sentence tokens for live word-by-word highlighting & tap-to-hear.
 * Each token has { text, clean, isTarget, index }.
 */
export function buildTrackedTokens(sentence, targetWord) {
  const raw = String(sentence || '').trim();
  if (!raw) return [];
  const normalizedTarget = cleanWord(targetWord);

  return raw
    .split(/\s+/)
    .filter(Boolean)
    .map((text, index) => {
      const clean = cleanWord(text);
      return {
        text,
        clean,
        isTarget: Boolean(normalizedTarget) && clean === normalizedTarget,
        index,
      };
    });
}

/**
 * Returns an honest, child-friendly microphone notice explaining when Web Speech API
 * is unavailable or may auto-correct young children's sounds.
 */
export function computeMicNotice(env) {
  const hasSpeechRecognition =
    env && typeof env.hasSpeechRecognition === 'boolean'
      ? env.hasSpeechRecognition
      : typeof window !== 'undefined' &&
        Boolean(window.SpeechRecognition || window.webkitSpeechRecognition);

  const speechSynthesisSupported =
    env && typeof env.hasSpeechSynthesis === 'boolean'
      ? env.hasSpeechSynthesis
      : typeof window !== 'undefined' && Boolean(window.speechSynthesis);

  const audioHint = speechSynthesisSupported
    ? ''
    : 'Read-aloud voice isn’t available in this browser — tap each sound chunk to read together.';

  if (!hasSpeechRecognition) {
    return {
      supported: false,
      tone: 'fallback',
      title: 'Typing & listening mode',
      message:
        'Microphone reading isn’t available in this browser. Read the word aloud with a grown-up and type what you read below — no audio is ever saved.',
      speechSynthesisSupported,
      audioHint,
    };
  }

  return {
    supported: true,
    tone: 'info',
    title: 'Heads up about the mic',
    message:
      'Browser speech recognition can sometimes auto-correct young children’s sounds. If a word looks different from what was said, type what you read or listen together with a grown-up. No audio is saved.',
    speechSynthesisSupported,
    audioHint,
  };
}
