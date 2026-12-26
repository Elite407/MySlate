import React, { useEffect, useRef, useState } from 'react';
import { authAPI } from '../../services/api';

const SCRIPT = 'https://accounts.google.com/gsi/client';
let loading = null;
let initializedFor = null;
let handler = null;

/** Google's script is fetched only where a grown-up signs in, never on a child's screen. */
function loadGoogle() {
  loading ||= new Promise((resolve, reject) => {
    const script = document.createElement('script');
    script.src = SCRIPT;
    script.async = true;
    script.onload = () => resolve(window.google.accounts.id);
    script.onerror = () => { loading = null; reject(new Error('Google sign-in could not load')); };
    document.head.appendChild(script);
  });
  return loading;
}

/** What this server offers: Google sign-in and the demo family. Retries while a sleeping server wakes up. */
export function useSignInOptions() {
  const [options, setOptions] = useState({ googleClientId: import.meta.env.VITE_GOOGLE_CLIENT_ID || '', demo: false });
  useEffect(() => {
    let timer = null;
    let live = true;
    const ask = (triesLeft) => authAPI.options()
      .then(({ data }) => live && setOptions(data))
      .catch(() => { if (live && triesLeft > 0) timer = setTimeout(() => ask(triesLeft - 1), 5000); });
    ask(6);
    return () => { live = false; clearTimeout(timer); };
  }, []);
  return options;
}

export default function GoogleButton({ clientId, text = 'continue_with', onCredential }) {
  const box = useRef(null);
  useEffect(() => { handler = onCredential; });
  useEffect(() => {
    if (!clientId) return undefined;
    let live = true;
    loadGoogle().then((google) => {
      if (!live || !box.current) return;
      if (initializedFor !== clientId) {
        google.initialize({ client_id: clientId, callback: (response) => handler?.(response.credential) });
        initializedFor = clientId;
      }
      box.current.replaceChildren();
      google.renderButton(box.current, {
        theme: 'outline', size: 'large', shape: 'pill', text, width: Math.min(360, box.current.offsetWidth || 280),
      });
    }).catch(() => { /* Email and password still work without Google. */ });
    return () => { live = false; };
  }, [clientId, text]);
  return clientId ? <div ref={box} style={{ display: 'flex', justifyContent: 'center', minHeight: 44, width: '100%' }} /> : null;
}
