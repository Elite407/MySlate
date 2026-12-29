import axios from 'axios';

// ─── The parent's sign-in ───────────────────────────────────────────────────
// The access token lives only in this page's memory, where injected scripts have much less chance to take it.
// An HttpOnly cookie, which no script can read, fetches a new one after a reload or when it runs out.
const SIGNED_IN_KEY = 'olp_signed_in'; // Not a secret: only says it is worth asking the server.
let accessToken = null;
let signedInUserId = null;
let renewing = null;

export function mayBeSignedIn() {
  try {
    return !!(localStorage.getItem(SIGNED_IN_KEY) || sessionStorage.getItem(SIGNED_IN_KEY));
  } catch {
    return false;
  }
}

export function startSession(token, user, remember = true) {
  accessToken = token;
  signedInUserId = user?.id ?? null;
  try {
    (remember ? localStorage : sessionStorage).setItem(SIGNED_IN_KEY, '1');
    (remember ? sessionStorage : localStorage).removeItem(SIGNED_IN_KEY);
  } catch {
    // Without storage they stay signed in until the page is reloaded.
  }
}

export function endSession() {
  accessToken = null;
  signedInUserId = null;
  try {
    localStorage.removeItem(SIGNED_IN_KEY);
    sessionStorage.removeItem(SIGNED_IN_KEY);
  } catch {
    // Ignore storage errors in restricted browsing contexts.
  }
}

// Earlier versions kept the token itself here.
try {
  for (const storage of [localStorage, sessionStorage]) {
    storage.removeItem('olp_token');
    storage.removeItem('olp_user');
  }
} catch {
  // Ignore storage errors in restricted browsing contexts.
}

/** Fetches a new access token with the cookie and returns the user. Tries once however many callers ask together. */
export function renewSession() {
  renewing ??= api
    // A sleeping server can take a minute to wake; giving up sooner would look like being signed out.
    .post('/auth/refresh', null, { ...sameSite, timeout: 75000 })
    .then(({ data }) => {
      // The cookie belongs to the whole browser, so another tab may have signed in as someone else.
      if (signedInUserId !== null && data.user.id !== signedInUserId) {
        throw Object.assign(new Error('Signed in as someone else'), { signedOut: true });
      }
      accessToken = data.token;
      signedInUserId = data.user.id;
      return data.user;
    })
    .catch((error) => {
      if (error.response?.status === 401) error.signedOut = true;
      throw error;
    })
    .finally(() => { renewing = null; });
  return renewing;
}

function goToSignIn() {
  endSession();
  if (window.location.pathname !== '/signin') window.location.assign('/signin');
}

// Signing out in one tab signs out the others.
if (typeof window !== 'undefined') {
  window.addEventListener('storage', (event) => {
    if (event.key === SIGNED_IN_KEY && !event.newValue && accessToken && !mayBeSignedIn()) goToSignIn();
  });
}

// The cookie must belong to this site, or browsers refuse it, so these calls never use VITE_API_BASE_URL.
// Vite, nginx and vercel.json all pass /api/auth on to the backend.
const sameSite = { baseURL: '/api' };
const signingIn = (remember) => ({ ...sameSite, headers: { 'X-Keep-Signed-In': String(remember) } });

export const PARENT_LOCKED_EVENT = 'myslate:parent-locked';

const PUBLIC_AUTH_401_EXCLUDED = [
  '/auth/login',
  '/auth/register',
  '/auth/google',
  '/auth/refresh',
  '/auth/password-reset',
  '/auth/verify-email',
  '/auth/otp',
];

// ─── Base Axios Instance ────────────────────────────────────────────────────
// In development Vite proxies /api → http://localhost:8080
// In production or custom setup, VITE_API_BASE_URL can override it
const api = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  headers: {
    'Content-Type': 'application/json',
  },
  timeout: 10000,
});

// ─── Request Interceptor: attach JWT token ──────────────────────────────────
api.interceptors.request.use(
  (config) => {
    if (accessToken && !config.headers.Authorization && !String(config.url).includes('/auth/refresh')) {
      config.headers.Authorization = `Bearer ${accessToken}`;
    }
    if (config.data instanceof FormData && config.headers) {
      delete config.headers['Content-Type'];
    }
    return config;
  },
  (error) => Promise.reject(error)
);

// ─── Response Interceptor: renew once on a 401, then sign out (BUG-31) ──────
api.interceptors.response.use(
  (response) => response,
  async (error) => {
    const request = error.config;
    const reqUrl = String(request?.url || '');
    // A child is practising on this sign-in, perhaps in another tab, so the server wants the grown-up check first.
    if (error.response?.status === 423) window.dispatchEvent(new Event(PARENT_LOCKED_EVENT));
    if (error.response?.status !== 401 || PUBLIC_AUTH_401_EXCLUDED.some((prefix) => reqUrl.includes(prefix))) {
      return Promise.reject(error);
    }
    if (request.renewed) {
      goToSignIn();
      return Promise.reject(error);
    }
    try {
      await renewSession();
    } catch (renewError) {
      // Being offline is not being signed out.
      if (renewError.signedOut) goToSignIn();
      return Promise.reject(error);
    }
    request.headers.delete('Authorization');
    return api({ ...request, renewed: true });
  }
);

// These wait for the server to hand an email to its provider, which it allows 15 seconds.
const EMAIL_TIMEOUT = 25000;

// ─── Auth API ───────────────────────────────────────────────────────────────
export const authAPI = {
  register: (data) => api.post('/auth/register', data, signingIn(true)),
  login: (data, remember = true) => api.post('/auth/login', data, signingIn(remember)),
  loginWithGoogle: (data) => api.post('/auth/google', data, signingIn(true)),
  sendPasswordResetOtp: (data) => api.post('/auth/password-reset/send-otp', data, { timeout: EMAIL_TIMEOUT }),
  resetPasswordWithOtp: (data) => api.post('/auth/password-reset/reset', data),
  logout: () => api.post('/auth/logout', null, sameSite),
  me: () => api.get('/auth/me'),
  options: () => api.get('/auth/options'),
  demo: () => api.post('/auth/demo', null, signingIn(false)),
  stopWeeklyNote: (token) => api.post('/auth/weekly-note/stop', { token }),
  confirmConsent: (token) => api.post('/auth/parent-consent/confirm', { token }),
  verifyEmail: (token) => api.get(`/auth/verify-email?token=${token}`),
};

// ─── Convenience Helpers on api Object ──────────────────────────────────────
api.login = async (email, password) => {
  const res = await authAPI.login({ email, password });
  return res.data;
};

api.loginWithGoogle = async (email, name = '', idToken = '') => {
  const res = await authAPI.loginWithGoogle({ email, name, idToken });
  return res.data;
};

api.sendPasswordResetOtp = async (email) => {
  const res = await authAPI.sendPasswordResetOtp({ email });
  return res.data;
};

api.resetPasswordWithOtp = async (email, otpCode, newPassword, confirmPassword) => {
  const res = await authAPI.resetPasswordWithOtp({
    email,
    otpCode,
    newPassword,
    confirmPassword: confirmPassword || newPassword,
  });
  return res.data;
};

export default api;

// ─── Option B: Parent Family Dashboard API ──────────────────────────────────
export const parentAPI = {
  listChildren: () => api.get('/parent/children'),
  createChild: (data) => api.post('/parent/children', data),
  updateChild: (childId, data) => api.patch(`/parent/children/${childId}`, data),
  archiveChild: (childId) => api.delete(`/parent/children/${childId}`),
  startChildSession: (childId, pin = null) =>
    api.post(`/parent/children/${childId}/session`, pin ? { pin } : {}),
  listK3Courses: () => api.get('/parent/courses'),
  getChildMastery: (childId, courseId = null) =>
    api.get(`/parent/children/${childId}/mastery`, { params: courseId ? { courseId } : undefined }),
  recordDigestOpen: (childId, understood = null) =>
    api.post(`/parent/children/${childId}/digest-open`, understood === null ? {} : { understood }),
  getWeeklyNote: () => api.get('/parent/weekly-note'),
  setWeeklyNoteEmail: (enabled) => api.put('/parent/weekly-note/email', { enabled }),
  listSafetyEvents: () => api.get('/parent/safety-events'),
  acknowledgeSafetyEvent: (eventId) => api.post(`/parent/safety-events/${eventId}/acknowledge`),
  getSubscription: () => api.get('/parent/subscription'),
  payForPlan: (method) => api.post('/parent/subscription/pay', { method }),
  cancelPlan: () => api.post('/parent/subscription/cancel'),
  keepPlan: () => api.post('/parent/subscription/keep'),
  skipPlanAhead: () => api.post('/parent/subscription/skip-ahead'),
  verifyParentExit: (password, googleIdToken = null) =>
    api.post('/parent/verify-exit', googleIdToken ? { googleIdToken } : { password }),
  getConsent: () => api.get('/parent/privacy/consent'),
  giveConsent: (policyVersion) => api.post('/parent/privacy/consent', { accepted: true, policyVersion }, { timeout: EMAIL_TIMEOUT }),
  listStoredChildren: () => api.get('/parent/privacy/children'),
  exportChild: (childId) => api.get(`/parent/privacy/children/${childId}/export`),
  deleteChildData: (childId, confirm) => api.post(`/parent/privacy/children/${childId}/delete`, { confirm }),
  withdrawConsent: (confirm) => api.post('/parent/privacy/withdraw-consent', { confirm }),
  deleteAccount: (confirm) => api.post('/parent/privacy/delete-account', { confirm }),
};

// ─── Option B: Isolated Child Studio Session Storage & Client (/slate/*) ────
const SLATE_TOKEN_KEY = 'olp_slate_token';
const SLATE_CHILD_KEY = 'olp_slate_child';

export function getSlateSession() {
  try {
    const token = sessionStorage.getItem(SLATE_TOKEN_KEY);
    const childRaw = sessionStorage.getItem(SLATE_CHILD_KEY);
    if (!token) return null;
    return { token, child: childRaw ? JSON.parse(childRaw) : null };
  } catch {
    return null;
  }
}

export function saveSlateSession(token, child) {
  try {
    sessionStorage.setItem(SLATE_TOKEN_KEY, token);
    if (child) sessionStorage.setItem(SLATE_CHILD_KEY, JSON.stringify(child));
  } catch {
    // Ignore storage errors in restricted contexts.
  }
}

export function clearSlateSession() {
  try {
    sessionStorage.removeItem(SLATE_TOKEN_KEY);
    sessionStorage.removeItem(SLATE_CHILD_KEY);
  } catch {
    // Ignore storage errors in restricted contexts.
  }
}

// Separate axios instance so child-token expiry NEVER signs the parent out.
export const slateApi = axios.create({
  baseURL: import.meta.env.VITE_API_BASE_URL || '/api',
  headers: { 'Content-Type': 'application/json' },
  timeout: 12000,
});

slateApi.interceptors.request.use(
  (config) => {
    const session = getSlateSession();
    if (session?.token && !config.headers.Authorization) {
      config.headers.Authorization = `Bearer ${session.token}`;
    }
    return config;
  },
  (error) => Promise.reject(error)
);

export const slateAPI = {
  me: () => slateApi.get('/slate/me'),
  listCourses: () => slateApi.get('/slate/courses'),
  rewards: () =>
    slateApi.get('/slate/rewards', { params: { tz: Intl.DateTimeFormat().resolvedOptions().timeZone } }),
  teachPip: () => slateApi.get('/slate/teach'),
  island: () => slateApi.get('/slate/island'),
  startSession: (courseId, targetLength = 6) =>
    slateApi.post('/slate/sessions', { courseId, targetLength }),
  // The site and the server are deployed separately. A server from before December 28 2026 only knows the old address
  // and answers 404 or 500 to the new one. Remove the fallback once the server is up to date.
  nextQuestion: (sessionId) => slateApi.post(`/slate/sessions/${sessionId}/questions`)
    .catch((err) => ([404, 405, 500].includes(err.response?.status)
      ? slateApi.get(`/slate/sessions/${sessionId}/next`)
      : Promise.reject(err))),
  submitAnswer: (sessionId, data) => slateApi.post(`/slate/sessions/${sessionId}/answers`, data),
  submitProbe: (sessionId, data) => slateApi.post(`/slate/sessions/${sessionId}/probe`, data),
  completeSession: (sessionId) => slateApi.post(`/slate/sessions/${sessionId}/complete`),
  readingPrompts: () => slateApi.get('/slate/reading/prompts'),
  checkReading: (data) => slateApi.post('/slate/reading/check', data),
  writingPrompts: () => slateApi.get('/slate/writing/prompts'),
  checkWriting: (data) => slateApi.post('/slate/writing/check', data),
};

