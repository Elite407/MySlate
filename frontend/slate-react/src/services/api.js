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
  sendRegistrationOtp: (data) => api.post('/auth/register/send-otp', data),
  verifyRegistrationOtp: (data) => api.post('/auth/register/verify-otp', data),
  resendRegistrationOtp: (data) => api.post('/auth/register/resend-otp', data),
  login: (data) => api.post('/auth/login', data),
  loginWithGoogle: (data) => api.post('/auth/google', data),
  sendPasswordResetOtp: (data) => api.post('/auth/password-reset/send-otp', data),
  resetPasswordWithOtp: (data) => api.post('/auth/password-reset/reset', data),
  confirmPasswordReset: (data) => api.post('/auth/password-reset/confirm', data),
  sendMobilePasswordResetOtp: (data) => api.post('/auth/password-reset/send-mobile-otp', data),
  resetPasswordWithMobileOtp: (data) => api.post('/auth/password-reset/reset-mobile', data),
  logout: () => api.post('/auth/logout'),
  me: () => api.get('/auth/me'),
  options: () => api.get('/auth/options'),
  demo: () => api.post('/auth/demo'),
  confirmConsent: (token) => api.post('/auth/parent-consent/confirm', { token }),
  verifyEmail: (token) => api.get(`/auth/verify-email?token=${token}`),
};

// ─── Convenience Helpers on api Object ──────────────────────────────────────
api.login = async (email, password) => {
  const res = await authAPI.login({ email, password });
  return res.data;
};

api.sendRegistrationOtp = async (name, email, password, role = 'student') => {
  const res = await authAPI.sendRegistrationOtp({ name, email, password, role });
  return res.data;
};

api.verifyRegistrationOtp = async (email, otpCode) => {
  const res = await authAPI.verifyRegistrationOtp({ email, otpCode });
  return res.data;
};

api.resendRegistrationOtp = async (email) => {
  const res = await authAPI.resendRegistrationOtp({ email });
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

api.sendMobilePasswordResetOtp = async (phoneNumber) => {
  const res = await authAPI.sendMobilePasswordResetOtp({ phoneNumber });
  return res.data;
};

api.resetPasswordWithMobileOtp = async (phoneNumber, otpCode, newPassword, confirmPassword) => {
  const res = await authAPI.resetPasswordWithMobileOtp({
    phoneNumber,
    otpCode,
    newPassword,
    confirmPassword: confirmPassword || newPassword,
  });
  return res.data;
};

export default api;

// ─── User / Profile API ─────────────────────────────────────────────────────
export const userAPI = {
  getProfile: () => api.get('/users/profile'),
  updateProfile: (data) => api.put('/users/profile', data),
};

// ─── Student API ────────────────────────────────────────────────────────────
export const studentAPI = {
  getProfile: () => api.get('/student/profile'),
  updateProfile: (data) => api.put('/student/profile', data),
  getMyCourses: () => api.get('/students/my-courses'),
  getBookmarks: () => api.get('/students/bookmarks'),
  enroll: (courseId) => api.post(`/courses/${courseId}/enroll`),
};

// ─── Course API (Public & Student) ──────────────────────────────────────────
export const courseAPI = {
  getAll: (params) => api.get('/courses', { params }),
  getById: (id) => api.get(`/courses/${id}`),
  getLectures: (courseId) => api.get(`/courses/${courseId}/lectures`),
  enroll: (courseId) => api.post(`/courses/${courseId}/enroll`),
  getReviews: (courseId) => api.get(`/courses/${courseId}/reviews`),
  addReview: (courseId, data) => api.post(`/courses/${courseId}/reviews`, data),
  addBookmark: (courseId) => api.post(`/courses/${courseId}/bookmark`),
  removeBookmark: (courseId) => api.delete(`/courses/${courseId}/bookmark`),
};

// ─── Notification Centre API (Step 5 / FR-I70) ──────────────────────────────
export const notificationAPI = {
  getAll: (unreadOnly = false) =>
    api.get('/notifications', { params: { unreadOnly } }),
  getUnreadCount: () => api.get('/notifications/unread-count'),
  markAsRead: (id) => api.patch(`/notifications/${id}/read`),
  markAllAsRead: () => api.patch('/notifications/read-all'),
};

// ─── Instructor API ─────────────────────────────────────────────────────────
export const instructorAPI = {
  getCourses: () => api.get('/instructor/courses'),
  createCourse: (data) => api.post('/instructor/courses', data),
  updateCourse: (courseId, data) => api.put(`/instructor/courses/${courseId}`, data),
  updateCourseStatus: (courseId, data) =>
    api.patch(`/instructor/courses/${courseId}/status`, data),
  getLectures: (courseId) => api.get(`/instructor/courses/${courseId}/lectures`),
  createLecture: (courseId, data) =>
    api.post(`/instructor/courses/${courseId}/lectures`, data),
  updateLecture: (courseId, lectureId, data) =>
    api.put(`/instructor/courses/${courseId}/lectures/${lectureId}`, data),
  deleteLecture: (courseId, lectureId) =>
    api.delete(`/instructor/courses/${courseId}/lectures/${lectureId}`),
  reorderLectures: (courseId, data) =>
    api.patch(`/instructor/courses/${courseId}/lectures/reorder`, data),
  getProfile: () => api.get('/instructor/profile'),
  updateProfile: (data) => api.put('/instructor/profile', data),
  getEarnings: () => api.get('/payments/instructor/earnings'),
  withdrawEarnings: (bank) => api.post('/payments/instructor/payouts/withdraw-all', bank),
  getPayoutHistory: () => api.get('/payments/instructor/payouts/history'),
  getNotifications: (unreadOnly = false) =>
    api.get('/instructor/notifications', { params: { unreadOnly } }),
  getUnreadNotificationCount: () => api.get('/instructor/notifications/unread-count'),
  markNotificationRead: (id) => api.patch(`/instructor/notifications/${id}/read`),
  markAllNotificationsRead: () => api.patch('/instructor/notifications/read-all'),
  getCourseAnnouncements: (courseId) =>
    api.get(`/instructor/courses/${courseId}/announcements`),
  createCourseAnnouncement: (courseId, data) =>
    api.post(`/instructor/courses/${courseId}/announcements`, data),
  updateCourseAnnouncement: (courseId, announcementId, data) =>
    api.put(`/instructor/courses/${courseId}/announcements/${announcementId}`, data),
  deleteCourseAnnouncement: (courseId, announcementId) =>
    api.delete(`/instructor/courses/${courseId}/announcements/${announcementId}`),
};

// ─── Admin API ──────────────────────────────────────────────────────────────
export const adminAPI = {
  getUsers: (params) => api.get('/admin/users', { params }),
  getPendingInstructors: (params) => api.get('/admin/instructors/pending', { params }),
  approveInstructor: (id) => api.put(`/admin/instructors/${id}/approve`),
  rejectInstructor: (id) => api.put(`/admin/instructors/${id}/reject`),
  suspendUser: (id) => api.put(`/admin/users/${id}/suspend`),
  activateUser: (id) => api.put(`/admin/users/${id}/activate`),
  deleteUser: (id) => api.delete(`/admin/users/${id}`),
  getCourses: (params) => api.get('/admin/courses', { params }),
  getPendingCourses: (params) => api.get('/admin/courses/pending', { params }),
  approveCourse: (id) => api.put(`/admin/courses/${id}/approve`),
  rejectCourse: (id, data) => api.put(`/admin/courses/${id}/reject`, data),
  unpublishCourse: (id) => api.put(`/admin/courses/${id}/unpublish`),
  deleteCourse: (id) => api.delete(`/admin/courses/${id}`),
  getAllTransactions: () => api.get('/payments/admin/all'),
  getAllRefunds: () => api.get('/payments/refunds/all'),
  getAllInstructorPayouts: () => api.get('/payments/instructor/admin/all'),
  settlePayout: (earningId) => api.post(`/payments/instructor/payouts/${earningId}/settle`),
  haltPayout: (earningId, reason) => api.post(`/payments/instructor/payouts/${earningId}/halt`, { reason }),
  unhaltPayout: (earningId, reason) => api.post(`/payments/instructor/payouts/${earningId}/unhalt`, { reason }),
  getAllCoupons: () => api.get('/payments/coupons/admin/all'),
  createCoupon: (coupon) => api.post('/payments/coupons/create', coupon),
  toggleCoupon: (couponId) => api.patch(`/payments/coupons/${couponId}/toggle`),
  processExceptionalRefund: (paymentId, reason) =>
    api.post('/payments/refunds/exceptions', { paymentId, reason }),
  getRefundExceptions: () => api.get('/payments/refunds/exceptions'),
  getRefundQueue: (params, signal) => api.get('/payments/refunds/exceptions/queue', { params, signal }),
  decideRefundException: (id, decision, reason, approvedAmount = null) => api.post(`/payments/refunds/exceptions/${id}/decision`, {decision, reason, approvedAmount}),
  getReconciliation: () => api.get('/payments/reconciliation/report'),
  getAuditLogs: (params) => api.get('/admin/audit-logs', { params }),
};

// ─── Payment Gateway API (QR Code Flow) ────────────────────────────────────
export const paymentAPI = {
  requestException: (paymentId, reason) => api.post('/payments/refunds/exceptions', {paymentId, reason}),
  createOrder: (courseId, amount, currency = 'INR', couponCode = null, useWallet = false, paymentMethod = null, policyAcceptedVersion = null, settlementCurrency = 'INR') =>
    api.post('/payments/create-order', { courseId, amount, currency, couponCode, useWallet, paymentMethod, policyAcceptedVersion, settlementCurrency }),
  confirmPayment: (orderId, paymentMethod) =>
    api.post(`/payments/confirm/${orderId}`, paymentMethod ? { paymentMethod } : {}),
  failPayment: (orderId) => api.post(`/payments/fail/${orderId}`),
  getUpiQr: (orderId) => api.get(`/payments/upi-qr/${orderId}`),
  getOrderStatus: (orderId) => api.get(`/payments/status/${orderId}`),
  simulatePay: (orderId) => api.post(`/payments/confirm/${orderId}`),
  verify: (orderId, paymentId, signature, paymentMethod) =>
    api.post('/payments/verify', { orderId, paymentId, signature, paymentMethod }),
  sandboxSign: (orderId, paymentId) =>
    Promise.resolve({ data: { orderId, paymentId, signature: 'sig_ok' } }),
  applyCoupon: (code, orderAmount) =>
    api.post('/payments/coupons/apply', { code, orderAmount }),
  getWallet: () =>
    api.get('/payments/wallet'),
  getMyTransactions: () => api.get('/payments/my-transactions'),
  getInvoice: (orderId) => api.get(`/payments/invoices/${orderId}`),
  requestRefund: (paymentId, reason = 'Student requested course refund', amount = null) =>
    api.post('/payments/refunds/initiate', { paymentId, reason, amount }),
  createStripeSession: (courseId, amount) => api.post('/payments/stripe/create-session', { courseId, amount }),
  verifyStripeSession: (sessionId) => api.post('/payments/stripe/verify-session', { sessionId }),
};

export const paymentSimulationAPI = {
  methods: () => api.get('/payments/methods'),
  saveMethod: (method, consent, details = {}) => api.post('/payments/methods', { method, consent, ...details }),
  revokeMethod: token => api.delete(`/payments/methods/${token}`),
  pay: (token, orderId) => api.post(`/payments/methods/${token}/pay`, {orderId}),
  requestRefund: (paymentId, amount, reason) => api.post('/payments/refunds/request', {paymentId, amount, reason}),
  event: body => api.post('/payments/simulator/events', body),
};

export const subscriptionAPI = {
  getSubscriptions: () => api.get('/payments/subscriptions'),
  createSubscription: (data) => api.post('/payments/subscriptions', data),
  cancelSubscription: (id) => api.delete(`/payments/subscriptions/${id}`),
  getQuote: (id) => api.get(`/payments/subscriptions/${id}/quote`),
  approveRenewal: (id, data) => api.post(`/payments/subscriptions/${id}/approve`, data),
};

export const aiLectureSynthesisAPI = {
  uploadNotesDocument: (lessonId, formData) =>
    api.post(`/instructor/lessons/${lessonId}/notes-documents`, formData, {
      headers: { 'Content-Type': 'multipart/form-data' },
    }),
  getNotesDocuments: (lessonId) =>
    api.get(`/instructor/lessons/${lessonId}/notes-documents`),
  triggerSynthesis: (lessonId, data = {}) =>
    api.post(`/instructor/lessons/${lessonId}/ai-synthesis`, data),
  getLatestSynthesis: (lessonId) =>
    api.get(`/instructor/lessons/${lessonId}/ai-synthesis`),
  updateDraft: (synthesisId, data) =>
    api.put(`/instructor/ai-syntheses/${synthesisId}`, data),
  publishSynthesis: (synthesisId, data = {}) =>
    api.post(`/instructor/ai-syntheses/${synthesisId}/publish`, data),
  getStudentStudyGuide: (lessonId) =>
    api.get(`/student/lessons/${lessonId}/study-guide`),
};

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

