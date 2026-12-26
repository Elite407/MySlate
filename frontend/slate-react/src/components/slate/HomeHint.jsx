import React, { useEffect, useState } from 'react';
import { Volume2 } from 'lucide-react';
import { HINT_LANGUAGES, homeHint } from './hintTranslations';
import { hasVoiceFor, speakInLanguage } from './speech';

/** The same hint in the language spoken at home. Text always; a speaker only when this device has the voice. */
export default function HomeHint({ tag, language, rate }) {
  const [canHear, setCanHear] = useState(() => hasVoiceFor(language));
  useEffect(() => {
    const update = () => setCanHear(hasVoiceFor(language));
    update();
    // Browsers load their voices a moment after the page.
    window.speechSynthesis?.addEventListener?.('voiceschanged', update);
    return () => window.speechSynthesis?.removeEventListener?.('voiceschanged', update);
  }, [language]);

  const text = homeHint(tag, language);
  if (!text) return null;
  const { voice, hear } = HINT_LANGUAGES[language];
  return (
    <div className="sl-home-hint" lang={voice}>
      <p>{text}</p>
      {canHear && <button type="button" className="sl-icon-btn" aria-label={hear} onClick={() => speakInLanguage(text, language, rate)}><Volume2 size={24} aria-hidden="true" /></button>}
    </div>
  );
}
