/** Read-aloud helpers shared by the child studios. Safe to import without a browser. */

const SOUND_KEY = 'myslate_sound_off';

// The letter-sound spellings in readingPhonics.js were checked against Microsoft Zira, so she comes
// first. Other voices are the usual clear US English ones on Apple, Android and Chrome.
const PREFERRED_VOICES = ['Microsoft Zira', 'Samantha', 'Google US English'];

export function pickVoice(voices) {
  const list = Array.isArray(voices) ? voices : [];
  for (const name of PREFERRED_VOICES) {
    const match = list.find((v) => v.name?.startsWith(name));
    if (match) return match;
  }
  const lang = (v) => String(v.lang || '').replace('_', '-').toLowerCase();
  return list.find((v) => lang(v) === 'en-us') || list.find((v) => lang(v).startsWith('en')) || null;
}

export function canSpeak() {
  return typeof window !== 'undefined' && Boolean(window.speechSynthesis);
}

export function stopSpeaking() {
  if (!canSpeak()) return;
  try {
    window.speechSynthesis.cancel();
  } catch {
    // Ignore browser speech cancel errors.
  }
}

export function speakText(text, rate = 0.86) {
  if (!text || !canSpeak()) return false;
  try {
    window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    const voice = pickVoice(Array.from(window.speechSynthesis.getVoices?.() || []));
    if (voice) utter.voice = voice;
    utter.lang = voice?.lang || 'en-US';
    utter.rate = rate;
    utter.pitch = 1.05;
    window.speechSynthesis.speak(utter);
    return true;
  } catch {
    return false;
  }
}

/** This device's voice for a home language such as "hi", if it has one. */
export function findVoiceFor(language, voices) {
  return (Array.isArray(voices) ? voices : []).find((v) => String(v.lang || '').toLowerCase().split(/[-_]/)[0] === language) || null;
}

const voiceFor = (language) => (canSpeak() ? findVoiceFor(language, Array.from(window.speechSynthesis.getVoices?.() || [])) : null);

export const hasVoiceFor = (language) => Boolean(voiceFor(language));

/** Says a home-language hint. With `after`, it waits for the English one to finish. Silent without the right voice. */
export function speakInLanguage(text, language, rate = 0.86, { after = false } = {}) {
  const voice = voiceFor(language);
  if (!text || !voice) return false;
  try {
    if (!after) window.speechSynthesis.cancel();
    const utter = new SpeechSynthesisUtterance(text);
    utter.voice = voice;
    utter.lang = voice.lang;
    utter.rate = rate;
    window.speechSynthesis.speak(utter);
    return true;
  } catch {
    return false;
  }
}

/** Whether questions read themselves out. The speaker button works either way. */
export function isAutoReadOn() {
  try {
    return localStorage.getItem(SOUND_KEY) !== '1';
  } catch {
    return true;
  }
}

export function setAutoReadOn(on) {
  try {
    if (on) localStorage.removeItem(SOUND_KEY);
    else localStorage.setItem(SOUND_KEY, '1');
  } catch {
    // Ignore restricted storage errors.
  }
}

/**
 * Turns on-screen maths into words a voice says properly: "42 - 17 = ?" -> "42 minus 17 equals what?".
 * Rows of counting pictures are dropped, because reading them out would give the answer away.
 */
export function toSpokenMath(text) {
  return String(text || '')
    .replace(/:\s*(?:[#*o●■★]\s+)+[#*o●■★](?=\W|$)/g, '')
    .replace(/(\d)\s*[-−–]\s*(?=\d)/g, '$1 minus ')
    .replace(/(\d)\s*\+\s*(?=[\d?_])/g, '$1 plus ')
    .replace(/(\d)\s*[x×*]\s*(?=[\d?_])/gi, '$1 times ')
    .replace(/(\d)\s*[/÷]\s*(?=[\d?_])/g, '$1 divided by ')
    .replace(/\s*=\s*(?:\?|_+)/g, ' equals what?')
    .replace(/\s*=\s*/g, ' equals ')
    .replace(/->|→/g, ', ')
    .replace(/_+/g, ' what ')
    .replace(/\s+/g, ' ')
    .trim();
}
