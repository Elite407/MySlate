import { authErrorMessage } from '../utils/authError';
import React, { createContext, useContext, useState, useEffect, useCallback } from 'react';
import { authAPI, endSession, mayBeSignedIn, renewSession, startSession } from '../services/api';

// ─── Context ────────────────────────────────────────────────────────────────
const AuthContext = createContext(null);

// ─── Provider ───────────────────────────────────────────────────────────────
export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [authReady, setAuthReady] = useState(() => !mayBeSignedIn());
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  const persistSession = useCallback((jwt, userData, remember = true) => {
    if (jwt && userData) startSession(jwt, userData, remember);
    else endSession();
    setUser(jwt && userData ? userData : null);
  }, []);

  // ── After a reload, the sign-in cookie brings the session back (BUG-31) ───
  useEffect(() => {
    if (!mayBeSignedIn()) return undefined;
    let active = true;
    renewSession()
      .then((userData) => { if (active) setUser(userData); })
      // If the server could not be reached, the cookie may still be good, so the next reload tries again.
      .catch((err) => { if (err.signedOut) endSession(); })
      .finally(() => { if (active) setAuthReady(true); });
    return () => { active = false; };
  }, []);

  // ── Login ─────────────────────────────────────────────────────────────────
  const login = useCallback(async (email, password, rememberMe = true) => {
    setLoading(true);
    setError(null);
    try {
      const res = await authAPI.login({ email, password }, rememberMe);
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
  const register = useCallback(async (name, email, password, role = 'parent') => {
    setLoading(true);
    setError(null);
    try {
      const payload = { name, email, password, role };
      const res = await authAPI.register(payload);
      const { token: jwt, user: userData, message } = res.data;

      persistSession(jwt, userData, true);
      return { success: true, message, user: userData, token: jwt };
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
    endSession();
    setUser(null);
    setError(null);
  }, []);

  // ── Refresh user data ─────────────────────────────────────────────────────
  const refreshUser = useCallback(async () => {
    if (!mayBeSignedIn()) return;
    try {
      setUser((await authAPI.me()).data);
    } catch {
      // A sign-in that has ended is handled by the API client.
    }
  }, []);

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

  const isAuthenticated = !!user;
  const isParent = user?.role === 'parent';
  const isAdmin = user?.role === 'admin' || user?.role === 'sub_admin';

  const value = {
    user,
    authReady,
    loading,
    error,
    isAuthenticated,
    isParent,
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
