import assert from 'node:assert/strict';
import { test } from 'node:test';
import { nextPromptIndex } from '../../src/components/slate/promptQueue.js';
import { pickVoice, toSpokenMath } from '../../src/components/slate/speech.js';

test('toSpokenMath says operators as words', () => {
  assert.equal(toSpokenMath('42 - 17 = ?'), '42 minus 17 equals what?');
  assert.equal(toSpokenMath('What is 19 + 14?'), 'What is 19 plus 14?');
  assert.equal(toSpokenMath('What is 6 x 4?'), 'What is 6 times 4?');
  assert.equal(toSpokenMath('What is 24 / 6?'), 'What is 24 divided by 6?');
  assert.equal(toSpokenMath('Carry the ten: 1 + 1 + 1 = 3'), 'Carry the ten: 1 plus 1 plus 1 equals 3');
});

test('toSpokenMath leaves words alone and does not read out counting pictures', () => {
  assert.equal(toSpokenMath('Count the blocks: # # # #. How many blocks?'), 'Count the blocks. How many blocks?');
  assert.equal(toSpokenMath('Count the dots: o o o. How many dots?'), 'Count the dots. How many dots?');
  const words = 'Which number is biggest: 3, 8, or 5?';
  assert.equal(toSpokenMath(words), words);
  assert.equal(toSpokenMath(null), '');
});

test('pickVoice prefers the voice the letter sounds were checked with, then US English', () => {
  const zira = { name: 'Microsoft Zira - English (United States)', lang: 'en-US' };
  const other = { name: 'Other', lang: 'en_US' };
  const uk = { name: 'Hazel', lang: 'en-GB' };
  assert.equal(pickVoice([uk, other, zira]), zira);
  assert.equal(pickVoice([uk, other]), other);
  assert.equal(pickVoice([{ name: 'Lekha', lang: 'hi-IN' }, uk]), uk);
  assert.equal(pickVoice([]), null);
});

test('nextPromptIndex follows server order, skips seen prompts, then starts over without repeating', () => {
  const prompts = [{ questionId: 5 }, { questionId: 3 }, { questionId: 9 }];
  assert.equal(nextPromptIndex(prompts, []), 0);
  assert.equal(nextPromptIndex(prompts, [5]), 1);
  assert.equal(nextPromptIndex(prompts, [3, 9, 5]), 1);
  assert.equal(nextPromptIndex([{ word: 'boy' }], ['boy']), 0);
});
