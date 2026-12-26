import assert from 'node:assert/strict';
import { test } from 'node:test';
import { SIGHT_WORDS, STORIES, readableStories } from '../../src/components/slate/stories.js';

const C = '[bcdfghjklmnprstvwyz]';
const IRREGULAR = ['put', 'son', 'have', 'give', 'come', 'some', 'done', 'gone', 'one', 'love', 'live', 'move', 'head', 'bread', 'dead', 'said'];

/** Whether a word can be sounded out with these skills alone. Each word uses at most one new idea. */
function canSoundOut(word, needs) {
  if (IRREGULAR.includes(word)) return false;
  const pairs = needs.includes('digraphs-sh-th-ch') ? '(?:sh|th|ch)' : '(?!)';
  const cons = `(?:${pairs}|${C})`;
  const shapes = [`${cons}?[aeiou](?:${pairs}|[bdgklmnpstx])s?`];
  if (needs.includes('silent-e-words')) shapes.push(`${cons}?[aiou](?:${pairs}|${C})es?`);
  if (needs.includes('vowel-teams')) shapes.push(`${cons}?(?:oa|ee|ea|ai)(?:${pairs}|${C})?s?`);
  return new RegExp(`^(?:${shapes.join('|')})$`).test(word);
}

test('every word in every story uses only the sounds the story says it needs', () => {
  for (const story of STORIES) {
    const text = [story.title, ...story.pages.map((p) => p[1]), ...story.choices].join(' ');
    for (const word of text.toLowerCase().match(/[a-z]+/g)) {
      assert.ok(SIGHT_WORDS.includes(word) || canSoundOut(word, story.needs), `"${word}" in ${story.id}`);
    }
    assert.ok(story.choices.includes(story.answer));
    assert.equal(story.pages.length, 6);
  }
  assert.equal(new Set(STORIES.map((s) => s.id)).size, STORIES.length);
});

test('the checker itself refuses words that are too hard', () => {
  const easy = ['letter-sounds', 'cvc-short-vowels'];
  for (const word of ['ship', 'cake', 'boat', 'frog', 'put']) assert.equal(canSoundOut(word, easy), false, word);
  assert.ok(canSoundOut('cat', easy));
});

test('stories open only when their sounds are built', () => {
  const built = (...skills) => skills.map((skill) => ({ skill, stage: 'BUILT' }));
  assert.equal(readableStories([]).length, 0);
  assert.equal(readableStories([{ skill: 'cvc-short-vowels', stage: 'STARTED' }, ...built('letter-sounds')]).length, 0);
  assert.deepEqual(readableStories(built('letter-sounds', 'cvc-short-vowels')).map((s) => s.id), ['red-hat', 'pip-mud', 'big-bus']);
  const older = readableStories(built('vowel-teams')).map((s) => s.id);
  assert.ok(older.includes('goat-boat') && older.includes('red-hat') && !older.includes('red-kite'));
});
