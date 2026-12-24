import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  DECODABLE_STORY_BANK,
  SENTENCE_BY_WORD,
  buildBlendSequence,
  buildTrackedTokens,
  cleanWord,
  computeMicNotice,
  getBandFallbackPrompts,
  getBandPace,
  getDecodableSentence,
  normalizeBand,
  normalizeReadingPrompt,
  splitIntoPhonemeChunks,
} from '../../src/components/slate/readingPhonics.js';

const V24_READING_WORDS = [
  'red',
  'sun',
  'cat',
  'hop',
  'cake',
  'cape',
  'ship',
  'thin',
  'boat',
  'seed',
  'bright',
  'beach',
];

const simplify = (chunks) => chunks.map((c) => `${c.text}:${c.kind}`);

test('DECODABLE_STORY_BANK covers bands 4-5, 6-7, 8-9 and maps all V24 reading words', () => {
  for (const band of ['4-5', '6-7', '8-9']) {
    assert.ok(Array.isArray(DECODABLE_STORY_BANK[band]));
    assert.ok(DECODABLE_STORY_BANK[band].length >= 6, `expected rich entries for band ${band}`);
    for (const entry of DECODABLE_STORY_BANK[band]) {
      assert.equal(entry.band, band);
      assert.ok(entry.storyTitle.length > 0);
      assert.ok(entry.skillName.length > 0);
      const tokens = buildTrackedTokens(entry.sentence, entry.targetWord);
      assert.ok(
        tokens.some((t) => t.isTarget),
        `sentence "${entry.sentence}" must contain targetWord "${entry.targetWord}"`,
      );
      const joined = splitIntoPhonemeChunks(entry.targetWord).map((c) => c.text).join('');
      assert.equal(joined, cleanWord(entry.targetWord));
    }
  }

  for (const word of V24_READING_WORDS) {
    assert.ok(SENTENCE_BY_WORD[word], `missing V24 word "${word}" in SENTENCE_BY_WORD`);
    const tokens = buildTrackedTokens(SENTENCE_BY_WORD[word], word);
    assert.ok(tokens.some((t) => t.isTarget), `V24 sentence for "${word}" must contain "${word}"`);
  }
});

test('getDecodableSentence uses V24 map, keeps rich prompts, and builds clean V26 fallbacks', () => {
  assert.equal(getDecodableSentence('boat', 'Read aloud: "boat"', '8-9'), SENTENCE_BY_WORD.boat);
  assert.equal(
    getDecodableSentence('whale', 'Watch the blue whale swim past.', '6-7'),
    'Watch the blue whale swim past.',
  );

  for (const band of ['4-5', '6-7', '8-9']) {
    const fallback = getDecodableSentence('frog', 'Read aloud: "frog"', band);
    assert.ok(fallback.length > 10);
    assert.ok(!/^read aloud:/i.test(fallback));
    assert.ok(buildTrackedTokens(fallback, 'frog').some((t) => t.isTarget));
  }

  // Deterministic across repeated calls
  assert.equal(
    getDecodableSentence('lamp', '', '4-5'),
    getDecodableSentence('lamp', '', '4-5'),
  );
});

test('getBandFallbackPrompts and normalizeReadingPrompt normalize safely', () => {
  const prompts45 = getBandFallbackPrompts('4-5');
  assert.ok(prompts45.length >= 6);
  assert.equal(prompts45[0].questionId, null);
  assert.equal(prompts45[0].band, '4-5');

  assert.equal(normalizeBand('unknown'), '6-7');
  assert.equal(getBandFallbackPrompts('unknown')[0].band, '6-7');

  const normV24 = normalizeReadingPrompt(
    { questionId: 42, targetWord: 'Ship!', promptText: 'Read aloud: "ship"', band: '6-7', skillName: 'Digraphs' },
    '4-5',
  );
  assert.deepEqual(normV24, {
    questionId: 42,
    targetWord: 'ship',
    sentence: SENTENCE_BY_WORD.ship,
    storyTitle: 'Harbor Wave',
    band: '6-7',
    skillName: 'Digraphs',
  });

  const normV26 = normalizeReadingPrompt(
    { questionId: 99, targetWord: 'quack', promptText: 'Read aloud: "quack"', band: '6-7' },
    '6-7',
  );
  assert.equal(normV26.questionId, 99);
  assert.equal(normV26.targetWord, 'quack');
  assert.ok(buildTrackedTokens(normV26.sentence, 'quack').some((t) => t.isTarget));

  assert.equal(normalizeReadingPrompt({ targetWord: '' }), null);
});

test('splitIntoPhonemeChunks highlights all 6 digraphs', () => {
  assert.deepEqual(simplify(splitIntoPhonemeChunks('ship')), ['sh:digraph', 'i:letter', 'p:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('thin')), ['th:digraph', 'i:letter', 'n:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('chat')), ['ch:digraph', 'a:letter', 't:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('graph')), ['g:letter', 'r:letter', 'a:letter', 'ph:digraph']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('whip')), ['wh:digraph', 'i:letter', 'p:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('duck')), ['d:letter', 'u:letter', 'ck:digraph']);
});

test('splitIntoPhonemeChunks highlights all 8 vowel teams', () => {
  assert.deepEqual(simplify(splitIntoPhonemeChunks('boat')), ['b:letter', 'oa:vowel-team', 't:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('seed')), ['s:letter', 'ee:vowel-team', 'd:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('beach')), ['b:letter', 'ea:vowel-team', 'ch:digraph']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('rain')), ['r:letter', 'ai:vowel-team', 'n:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('play')), ['p:letter', 'l:letter', 'ay:vowel-team']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('moon')), ['m:letter', 'oo:vowel-team', 'n:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('cloud')), ['c:letter', 'l:letter', 'ou:vowel-team', 'd:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('snow')), ['s:letter', 'n:letter', 'ow:vowel-team']);
});

test('splitIntoPhonemeChunks handles silent-e and avoids false positives', () => {
  const cake = splitIntoPhonemeChunks('cake');
  assert.deepEqual(simplify(cake), ['c:letter', 'a:letter', 'k:letter', 'e:silent-e']);
  assert.equal(cake[3].spoken, false);
  assert.equal(cake[3].say, '');

  assert.deepEqual(simplify(splitIntoPhonemeChunks('cape')), ['c:letter', 'a:letter', 'p:letter', 'e:silent-e']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('phone')), ['ph:digraph', 'o:letter', 'n:letter', 'e:silent-e']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('shape')), ['sh:digraph', 'a:letter', 'p:letter', 'e:silent-e']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks('whale')), ['wh:digraph', 'a:letter', 'l:letter', 'e:silent-e']);

  for (const nonSilentE of ['the', 'she', 'tree', 'house', 'cheese', 'have', 'give', 'love', 'come', 'apple']) {
    const chunks = splitIntoPhonemeChunks(nonSilentE);
    assert.ok(
      chunks.every((c) => c.kind !== 'silent-e'),
      `"${nonSilentE}" should not flag silent-e, got ${JSON.stringify(simplify(chunks))}`,
    );
  }
});

test('splitIntoPhonemeChunks handles CVC words, punctuation, and empty inputs', () => {
  assert.deepEqual(simplify(splitIntoPhonemeChunks('cat')), ['c:letter', 'a:letter', 't:letter']);
  assert.deepEqual(simplify(splitIntoPhonemeChunks(' "Ship!" ')), ['sh:digraph', 'i:letter', 'p:letter']);
  assert.deepEqual(splitIntoPhonemeChunks(''), []);
  assert.deepEqual(splitIntoPhonemeChunks(null), []);
  assert.deepEqual(splitIntoPhonemeChunks('123!'), []);
});

test('buildBlendSequence omits silent-e so slow blending speaks sounded chunks only', () => {
  const cakeSeq = buildBlendSequence('cake');
  assert.deepEqual(cakeSeq.map((s) => s.chunkIndex), [0, 1, 2]);
  assert.deepEqual(cakeSeq.map((s) => s.text), ['c', 'a', 'k']);

  const shipSeq = buildBlendSequence('ship');
  assert.deepEqual(shipSeq.map((s) => s.text), ['sh', 'i', 'p']);
  assert.deepEqual(shipSeq.map((s) => s.say), ['shuhh', 'ihh', 'puh']);

  assert.deepEqual(buildBlendSequence(''), []);
});

test('buildTrackedTokens tracks punctuation, case, indices, and edge cases', () => {
  const tokens = buildTrackedTokens('  The   Cake!  sat  near cake. ', 'cake');
  assert.deepEqual(tokens, [
    { text: 'The', clean: 'the', isTarget: false, index: 0 },
    { text: 'Cake!', clean: 'cake', isTarget: true, index: 1 },
    { text: 'sat', clean: 'sat', isTarget: false, index: 2 },
    { text: 'near', clean: 'near', isTarget: false, index: 3 },
    { text: 'cake.', clean: 'cake', isTarget: true, index: 4 },
  ]);

  assert.deepEqual(buildTrackedTokens('', 'cat'), []);
  assert.deepEqual(buildTrackedTokens(null, 'cat'), []);
  assert.ok(buildTrackedTokens('The cat sat', '').every((t) => t.isTarget === false));
});

test('computeMicNotice reports honest fallback and auto-correct guidance', () => {
  const unavailable = computeMicNotice({ hasSpeechRecognition: false, hasSpeechSynthesis: true });
  assert.equal(unavailable.supported, false);
  assert.equal(unavailable.tone, 'fallback');
  assert.match(unavailable.message, /isn’t available/i);
  assert.match(unavailable.message, /grown-up/i);
  assert.match(unavailable.message, /type/i);
  assert.match(unavailable.message, /no audio/i);
  assert.equal(unavailable.audioHint, '');

  const available = computeMicNotice({ hasSpeechRecognition: true, hasSpeechSynthesis: true });
  assert.equal(available.supported, true);
  assert.equal(available.tone, 'info');
  assert.match(available.message, /auto-correct/i);
  assert.match(available.message, /grown-up/i);
  assert.match(available.message, /type/i);

  const noSynth = computeMicNotice({ hasSpeechRecognition: false, hasSpeechSynthesis: false });
  assert.equal(noSynth.speechSynthesisSupported, false);
  assert.ok(noSynth.audioHint.length > 0);

  // Safe default call in Node environment (no window)
  const nodeDefault = computeMicNotice();
  assert.equal(nodeDefault.supported, false);
  assert.equal(nodeDefault.speechSynthesisSupported, false);
});

test('getBandPace scales gently from ages 4-5 up to 8-9', () => {
  assert.ok(getBandPace('4-5') < getBandPace('6-7'));
  assert.ok(getBandPace('6-7') < getBandPace('8-9'));
  assert.ok(getBandPace('4-5', 'blend') < getBandPace('4-5', 'word'));
  assert.equal(getBandPace('unknown'), getBandPace('6-7'));
});

test('every letter is spoken as a sound, never as its name or a string a voice would spell out', () => {
  for (const ch of 'abcdefghijklmnopqrstuvwxyz') {
    const [{ say }] = splitIntoPhonemeChunks(`${ch}`);
    assert.ok(say.length > 1 && /[aeiou]/.test(say), `${ch} -> "${say}"`);
  }
  for (const word of ['ship', 'thin', 'chat', 'phone', 'whip', 'duck', 'moon', 'rain', 'cloud']) {
    for (const { say, spoken } of splitIntoPhonemeChunks(word)) {
      if (spoken) assert.ok(/[aeiou]/.test(say), `${word}: "${say}" would be spelled out`);
    }
  }
});

test('letter sounds follow the word they are in', () => {
  const says = (word) => buildBlendSequence(word).map((s) => s.say);
  assert.deepEqual(says('cat'), ['kuh', 'ahh', 'tuh']);
  assert.deepEqual(says('cake'), ['kuh', 'eigh', 'kuh'], 'silent e makes the vowel long');
  assert.deepEqual(says('cage'), ['kuh', 'eigh', 'juh'], 'soft g before silent e');
  assert.deepEqual(says('ice'), ['eye', 'sih'], 'soft c');
  assert.deepEqual(says('she'), ['shuhh', 'e']);
  assert.deepEqual(says('the'), ['thih', 'uh']);
  assert.deepEqual(says('my'), ['muh', 'eye']);
  assert.deepEqual(says('happy'), ['huh', 'ahh', 'puh', 'e'], 'pp is one sound');
  assert.deepEqual(says('quit'), ['kwuh', 'ihh', 'tuh'], 'qu stays together');
  assert.deepEqual(says('snow').at(-1), 'oh');
  assert.deepEqual(says('owl'), ['ow', 'luh']);
});
