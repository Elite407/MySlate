import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { homeHint } from '../../src/components/slate/hintTranslations.js';
import { findVoiceFor } from '../../src/components/slate/speech.js';

test('every mistake the tutor can name has a hint in both languages, in the right script', () => {
  const { rules } = JSON.parse(readFileSync(new URL('../../../../backend/src/main/resources/k3/k3-misconception-rules.v1.json', import.meta.url), 'utf8'));
  for (const tag of Object.keys(rules)) {
    assert.match(homeHint(tag, 'hi'), /[\u0900-\u097F]/, `${tag} hi`);
    assert.doesNotMatch(homeHint(tag, 'hi'), /[\u0A80-\u0AFF]/, `${tag} hi`);
    assert.match(homeHint(tag, 'gu'), /[\u0A80-\u0AFF]/, `${tag} gu`);
    assert.doesNotMatch(homeHint(tag, 'gu'), /[\u0900-\u0963\u0966-\u097F]/, `${tag} gu`);
  }
  assert.equal(homeHint('DIGRAPH_CONFUSION_SH', 'hi'), homeHint('DIGRAPH_CONFUSION', 'hi'));
});

test('English families, right answers and unknown codes get nothing extra', () => {
  assert.equal(homeHint('LETTER_REVERSAL_BD', 'en'), '');
  assert.equal(homeHint('LETTER_REVERSAL_BD', undefined), '');
  assert.equal(homeHint(null, 'hi'), '');
  assert.equal(homeHint('READING_RETRY', 'hi'), '');
});

test('a voice is used only for its own language', () => {
  const voices = [{ lang: 'en-US' }, { lang: 'hi_IN', name: 'Hindi' }];
  assert.equal(findVoiceFor('hi', voices).name, 'Hindi');
  assert.equal(findVoiceFor('gu', voices), null);
});
