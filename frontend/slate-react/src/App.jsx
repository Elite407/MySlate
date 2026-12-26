import React, { useEffect, lazy } from 'react';
import { Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import SignInPage from './components/SignInPage';
import LandingPage from './components/landing/LandingPage';
import { ConsentConfirmPage, PrivacyPage, StopWeeklyNotePage, TermsPage } from './components/legal/LegalPages';
import { useAuth } from './context/AuthContext';
import { authAPI } from './services/api';

const ParentPortal = lazy(() => import('./components/parent/ParentPortal'));
const SlateStudio = lazy(() => import('./components/slate/SlateStudio'));
const ReadingCoach = lazy(() => import('./components/slate/ReadingCoach'));
const WritingStudio = lazy(() => import('./components/slate/WritingStudio'));
const InternalSkillsPage = lazy(() => import('./components/admin/InternalSkillsPage'));

/** Links in emails sent by the backend still use # addresses. */
function resolveHashLink(hash) {
  const match = /^#(signin|signup|verify-email|reset-password|dashboard)(?:[/?]|$)/.exec(hash || '');
  if (!match) return null;
  const query = hash.includes('?') ? `?${hash.split('?')[1]}` : '';
  return `/${match[1]}${query}`;
}

function NotAFamilyAccount({ onLogout }) {
  return (
    <main className="p-6" style={{ maxWidth: 560, margin: '10vh auto' }}>
      <h1 className="text-headline-lg">This isn’t a family account</h1>
      <p className="mt-3">MySlate is now only for children aged 4 to 9 and their parents. Please sign out and create a family account to carry on.</p>
      <button type="button" className="mt-6 underline font-semibold" onClick={onLogout}>Sign out</button>
    </main>
  );
}

function RequireRole({ allowedRoles, children }) {
  const { isAuthenticated, user, authReady } = useAuth();
  if (!authReady) {
    return <main role="status" className="p-6">Checking your session…</main>;
  }
  if (!isAuthenticated) {
    return <Navigate to="/signin" replace />;
  }
  if (!allowedRoles.includes(user?.role)) {
    return <Navigate to="/dashboard" replace />;
  }
  return children;
}

/** Sends each signed-in person to their own home: parents to the family dashboard, staff to the skills page. */
function HomeForRole({ onLogout }) {
  const { user, isAuthenticated, authReady } = useAuth();
  if (!authReady) {
    return <main role="status" className="p-6">Checking your session…</main>;
  }
  if (!isAuthenticated) return <Navigate to="/signin" replace />;
  if (user?.role === 'parent') return <Navigate to="/parent" replace />;
  if (['admin', 'sub_admin'].includes(user?.role)) return <Navigate to="/internal/skills" replace />;
  return <NotAFamilyAccount onLogout={onLogout} />;
}

export default function App() {
  const { isAuthenticated, logout, setSession } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();

  useEffect(() => {
    const target = resolveHashLink(location.hash);
    if (target && location.pathname === '/') navigate(target, { replace: true });
  }, [location.hash, location.pathname, navigate]);

  const navigateHome = () => {
    navigate('/');
    window.scrollTo({ top: 0, behavior: 'smooth' });
  };

  const navigateDashboard = () => {
    navigate('/dashboard');
    window.scrollTo({ top: 0, behavior: 'smooth' });
  };

  const signOut = () => {
    logout();
    navigateHome();
  };

  const openDemo = async () => {
    try {
      const { data } = await authAPI.demo();
      setSession(data.token, data.user, false);
      navigate('/parent');
    } catch {
      navigate('/signin');
    }
  };

  const signInPage = (key, mode = 'signin') => (
    <SignInPage key={key} initialMode={mode} onNavigateHome={navigateHome} onNavigateDashboard={navigateDashboard} />
  );

  return (
    <Routes>
      <Route
        path="/"
        element={(
          <LandingPage
            isAuthenticated={isAuthenticated}
            onLogout={signOut}
            onSignIn={() => navigate('/signin')}
            onSignUp={() => navigate('/signup')}
            onDemo={openDemo}
            onDashboard={navigateDashboard}
          />
        )}
      />

      <Route path="/signin" element={signInPage('signin')} />
      <Route path="/verify-email" element={signInPage('verify-email')} />
      <Route path="/reset-password" element={signInPage('reset-password')} />
      <Route path="/signup" element={signInPage('signup', 'signup')} />
      <Route path="/privacy" element={<PrivacyPage />} />
      <Route path="/terms" element={<TermsPage />} />
      <Route path="/consent/confirm" element={<ConsentConfirmPage />} />
      <Route path="/weekly-note/stop" element={<StopWeeklyNotePage />} />

      <Route path="/dashboard" element={<HomeForRole onLogout={signOut} />} />

      <Route
        path="/parent/*"
        element={(
          <RequireRole allowedRoles={['parent']}>
            <ParentPortal onNavigateHome={navigateHome} />
          </RequireRole>
        )}
      />

      <Route path="/slate/reading" element={<ReadingCoach />} />
      <Route path="/slate/writing" element={<WritingStudio />} />
      <Route path="/slate/*" element={<SlateStudio />} />

      <Route
        path="/internal/skills/*"
        element={(
          <RequireRole allowedRoles={['admin', 'sub_admin']}>
            <InternalSkillsPage onHome={navigateHome} />
          </RequireRole>
        )}
      />

      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
