// Free-tier Render web services sleep when idle and take 30-60 s to wake. The static
// frontend never sleeps, so on page load we fire one request at the backend's health
// endpoint: the cold start then overlaps with the parent reading the landing page
// instead of landing on their first sign-in click.
//
// Fire-and-forget by design: `no-cors` gives an opaque response we never read, which
// still wakes the instance regardless of CORS or auth on the endpoint. Any failure is
// ignored; this must never affect the page.

export function backendHealthUrl(apiBaseUrl) {
  if (!apiBaseUrl || !/^https?:\/\//i.test(apiBaseUrl)) return null; // relative /api: same-origin dev proxy, nothing to warm
  const origin = apiBaseUrl.replace(/\/+$/, '').replace(/\/api$/i, '');
  return `${origin}/actuator/health`;
}

export function warmBackend(apiBaseUrl = import.meta.env.VITE_API_BASE_URL) {
  const url = backendHealthUrl(apiBaseUrl);
  if (!url || typeof fetch !== 'function') return;
  try {
    fetch(url, { mode: 'no-cors', cache: 'no-store', credentials: 'omit', keepalive: true }).catch(() => {});
  } catch {
    // never let a warm-up attempt surface to the user
  }
}
