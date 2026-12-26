import axios from 'axios';

// ─── Auth Storage Helpers (rememberMe: localStorage vs sessionStorage) ──────
export function getStoredToken() {
  try {
    return localStorage.getItem('olp_token') || sessionStorage.getItem('olp_token');
  } catch {
    return null;
  }
}

export function getStoredUser() {
  try {
    const raw = localStorage.getItem('olp_user') || sessionStorage.getItem('olp_user');
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

export function saveStoredAuth(token, user, remember = true) {
  clearStoredAuth();
  const target = remember ? localStorage : sessionStorage;
  if (token) target.setItem('olp_token', token);
  if (user) target.setItem('olp_user', JSON.stringify(user));
}

export function clearStoredAuth() {
  try {
    localStorage.removeItem('olp_token');
    localStorage.removeItem('olp_user');
    sessionStorage.removeItem('olp_token');
    sessionStorage.removeItem('olp_user');
  } catch {
    // Ignore storage errors in restricted browsing contexts.
  }
}

const PUBLIC_AUTH_401_EXCLUDED = [
  '/auth/login',
  '/auth/register',
  '/auth/google',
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
    const token = getStoredToken();
    if (token && !config.headers.Authorization) {
      config.headers.Authorization = `Bearer ${token}`;
    }
    if (config.data instanceof FormData && config.headers) {
      delete config.headers['Content-Type'];
    }
    return config;
  },
  (error) => Promise.reject(error)
);

// ─── Response Interceptor: handle 401 globally (BUG-31) ─────────────────────
api.interceptors.response.use(
  (response) => response,
  (error) => {
    if (error.response && error.response.status === 401) {
      const reqUrl = String(error.config?.url || '');
      const skipWipe = PUBLIC_AUTH_401_EXCLUDED.some((prefix) => reqUrl.includes(prefix));
      if (!skipWipe) {
        clearStoredAuth();
        if (window.location.pathname !== '/signin') {
          window.location.assign('/signin');
        }
      }
    }
    return Promise.reject(error);
  }
);

// ─── Auth API ───────────────────────────────────────────────────────────────
export const authAPI = {
  register: (data) => api.post('/auth/register', data),
  login: (data) => api.post('/auth/login', data),
  loginWithGoogle: (data) => api.post('/auth/google', data),
  sendPasswordResetOtp: (data) => api.post('/auth/password-reset/send-otp', data),
  resetPasswordWithOtp: (data) => api.post('/auth/password-reset/reset', data),
  confirmPasswordReset: (data) => api.post('/auth/password-reset/confirm', data),
  logout: () => api.post('/auth/logout'),
  me: () => api.get('/auth/me'),
  options: () => api.get('/auth/options'),
  demo: () => api.post('/auth/demo'),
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
  giveConsent: (policyVersion) => api.post('/parent/privacy/consent', { accepted: true, policyVersion }),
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

// Separate axios instance so child-token expiry NEVER clears the parent's olp_token.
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
  nextQuestion: (sessionId) => slateApi.get(`/slate/sessions/${sessionId}/next`),
  submitAnswer: (sessionId, data) => slateApi.post(`/slate/sessions/${sessionId}/answers`, data),
  submitProbe: (sessionId, data) => slateApi.post(`/slate/sessions/${sessionId}/probe`, data),
  completeSession: (sessionId) => slateApi.post(`/slate/sessions/${sessionId}/complete`),
  readingPrompts: () => slateApi.get('/slate/reading/prompts'),
  checkReading: (data) => slateApi.post('/slate/reading/check', data),
  writingPrompts: () => slateApi.get('/slate/writing/prompts'),
  checkWriting: (data) => slateApi.post('/slate/writing/check', data),
};

