// Feature flag for UI that has no backend yet (mock data / static mockups).
//
// Preview-only UI is shown in local dev (`npm run dev`) and hidden in production
// builds (e.g. Vercel). To override either way, set VITE_SHOW_PREVIEW=true|false.
//
// Convention: every gated block is marked `@preview-only` with the missing endpoint,
// so `grep -rn "@preview-only" src/` lists everything left to wire up.
const flag = import.meta.env.VITE_SHOW_PREVIEW;

export const SHOW_PREVIEW = flag !== undefined ? flag === 'true' : import.meta.env.DEV;
