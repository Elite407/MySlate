import { authErrorMessage } from '../utils/authError';
import React, { createContext, useContext, useState, useEffect, useCallback } from 'react';
import { authAPI, clearStoredAuth, getStoredToken, getStoredUser, saveStoredAuth } from '../services/api';

// ─── Context ────────────────────────────────────────────────────────────────
const AuthContext = createContext(null);

// ─── Provider ───────────────────────────────────────────────────────────────
export function AuthProvider({ children }) {
  const [user, setUser] = useState(() => getStoredUser());
  const [token, setToken] = useState(() => getStoredToken());
  const [authReady, setAuthReady] = useState(() => !getStoredToken());
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  const persistSession = useCallback((jwt, userData, remember = true) => {
    if (jwt && userData) {
      saveStoredAuth(jwt, userData, remember);
    } else if (!jwt) {
      clearStoredAuth();
    }
    setToken(jwt || null);
    setUser(userData || null);
  }, []);

  // ── Always re-validate cached token on mount (BUG-31) ─────────────────────
  useEffect(() => {
    const existingToken = getStoredToken();
    if (!existingToken) {
      setAuthReady(true);
      return;
    }
    let active = true;
    setLoading(true);
    authAPI
      .me()
      .then((res) => {
        if (!active) return;
        const keepInLocal = !!localStorage.getItem('olp_token');
        saveStoredAuth(existingToken, res.data, keepInLocal);
        setToken(existingToken);
        setUser(res.data);
      })
      .catch(() => {
        if (!active) return;
        clearStoredAuth();
        setToken(null);
        setUser(null);
      })
      .finally(() => {
        if (active) {
          setLoading(false);
          setAuthReady(true);
        }
      });
    return () => {
      active = false;
    };
  }, []);

  // ── Login ─────────────────────────────────────────────────────────────────
  const login = useCallback(async (email, password, rememberMe = true) => {
    setLoading(true);
    setError(null);
    try {
      const res = await authAPI.login({ email, password });
      const { token: jwt, user: userData, message } = res.data;
      persistSession(jwt, userData, rememberMe);
      return { success: true, message, user: userData };
    } catch (err) {
      const msg =
        authErrorMessage(err, 'Login failed. Please check your email and password.');
      setError(msg);
      return { success: false, message: msg };
    } finally {
      setLoading(false);
    }
  }, [persistSession]);

  // ── Register ──────────────────────────────────────────────────────────────
  const register = useCallback(async (name, email, password, role = 'student', extra = {}, deferSession = false) => {
    setLoading(true);
    setError(null);
    try {
      const payload = typeof extra === 'object'
        ? { name, email, password, role, ...extra }
        : { name, email, password, role };
      const res = await authAPI.register(payload);
      const { token: jwt, user: userData, message, verificationLink } = res.data;

      // For pending instructors, do not auto-login to active dashboard
      if (!deferSession && (role !== 'instructor' || (userData && userData.accountStatus === 'active'))) {
        persistSession(jwt, userData, true);
      }
      return { success: true, message, user: userData, token: jwt, verificationLink };
    } catch (err) {
      const msg =
        authErrorMessage(err, 'Registration failed. Please try again.');
      setError(msg);
      return { success: false, message: msg };
    } finally {
      setLoading(false);
    }
  }, [persistSession]);

  // ── Logout ────────────────────────────────────────────────────────────────
  const logout = useCallback(async () => {
    try {
      await authAPI.logout();
    } catch {
      // Ignore errors — we're clearing local state anyway
    }
    clearStoredAuth();
    setToken(null);
    setUser(null);
    setError(null);
  }, []);

  // ── Refresh user data ─────────────────────────────────────────────────────
  const refreshUser = useCallback(async () => {
    const activeToken = getStoredToken() || token;
    if (!activeToken) return;
    try {
      const res = await authAPI.me();
      const keepInLocal = !!localStorage.getItem('olp_token');
      saveStoredAuth(activeToken, res.data, keepInLocal);
      setUser(res.data);
    } catch {
      clearStoredAuth();
      setToken(null);
      setUser(null);
    }
  }, [token]);

  // ── Set Session directly (e.g. after OTP or Google verification) ──────────
  const setSession = useCallback((jwt, userData, rememberMe = true) => {
    persistSession(jwt, userData, rememberMe);
    setError(null);
  }, [persistSession]);

  // ── Login with Google ─────────────────────────────────────────────────────
  const loginWithGoogle = useCallback(async (email, name, idToken) => {
    setLoading(true);
    setError(null);
    try {
      const res = await authAPI.loginWithGoogle({ email, name, idToken });
      const { token: jwt, user: userData, message } = res.data;
      persistSession(jwt, userData, true);
      return { success: true, message, user: userData };
    } catch (err) {
      const msg =
        err.response?.data?.message || err.response?.data?.error || 'Google login failed. Please try again.';
      setError(msg);
      return { success: false, message: msg };
    } finally {
      setLoading(false);
    }
  }, [persistSession]);

  const isAuthenticated = !!token && !!user;
  const isStudent = user?.role === 'student';
  const isParent = user?.role === 'parent';
  const isInstructor = user?.role === 'instructor';
  const isAdmin = user?.role === 'admin' || user?.role === 'sub_admin';

  const value = {
    user,
    token,
    authReady,
    loading,
    error,
    isAuthenticated,
    isStudent,
    isParent,
    isInstructor,
    isAdmin,
    login,
    register,
    loginWithGoogle,
    setSession,
    logout,
    refreshUser,
    setError,
  };

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

// ─── Hook ───────────────────────────────────────────────────────────────────
export function useAuth() {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
}
