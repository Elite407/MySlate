import React, { useState, useEffect, lazy } from 'react';
import { Navigate, Route, Routes, useLocation, useNavigate } from 'react-router-dom';
import CourseModal from './components/CourseModal';
import SignInPage from './components/SignInPage';
import LandingPage from './components/landing/LandingPage';
import { ConsentConfirmPage, PrivacyPage, TermsPage } from './components/legal/LegalPages';
import { useAuth } from './context/AuthContext';
import { authAPI } from './services/api';

const PaymentSimulation = lazy(() => import('./components/PaymentSimulation'));
const StudentPortal = lazy(() => import('./components/student/StudentPortal'));
const InstructorPortal = lazy(() => import('./components/instructor/InstructorPortal'));
const AdminPortal = lazy(() => import('./components/admin/AdminPortal'));
const ParentPortal = lazy(() => import('./components/parent/ParentPortal'));
const SlateStudio = lazy(() => import('./components/slate/SlateStudio'));
const ReadingCoach = lazy(() => import('./components/slate/ReadingCoach'));
const WritingStudio = lazy(() => import('./components/slate/WritingStudio'));
const InternalSkillsPage = lazy(() => import('./components/admin/InternalSkillsPage'));

const LEGACY_HASH_ROUTES = {
  '#payments': '/payments',
  '#signin': '/signin',
  '#signup': '/signup',
  '#signup-teach': '/signup-teach',
  '#dashboard': '/dashboard',
};

function resolveLegacyHash(hash) {
  if (!hash) return null;
  if (LEGACY_HASH_ROUTES[hash]) return LEGACY_HASH_ROUTES[hash];
  if (hash.startsWith('#verify-email')) {
    const query = hash.includes('?') ? `?${hash.split('?')[1]}` : '';
    return `/verify-email${query}`;
  }
  if (hash.startsWith('#reset-password')) {
    const query = hash.includes('?') ? `?${hash.split('?')[1]}` : '';
    return `/reset-password${query}`;
  }
  if (/^#dashboard(?:[/?]|$)/.test(hash)) {
    return '/dashboard';
  }
  return null;
}

function RequireRole({ allowedRoles, children }) {
  const { isAuthenticated, user, authReady } = useAuth();
  if (!authReady) {
    return <main role="status" className="p-6">Checking your session…</main>;
  }
  if (!isAuthenticated) {
    return <Navigate to="/signin" replace />;
  }
  if (allowedRoles && !allowedRoles.includes(user?.role)) {
    return <Navigate to="/dashboard" replace />;
  }
  return children;
}

export default function App() {
  const { isAuthenticated, user, logout, setSession, authReady } = useAuth();
  const navigate = useNavigate();
  const location = useLocation();
  const [modalCourseId, setModalCourseId] = useState(null);
  const [isModalOpen, setIsModalOpen] = useState(false);

  // Redirect legacy hash routes and Stripe checkout returns cleanly to BrowserRouter paths.
  useEffect(() => {
    if (location.search.includes('stripe_session_id') || location.hash.includes('stripe_session_id')) {
      if (location.pathname !== '/dashboard') {
        navigate(`/dashboard${location.search}`, { replace: true });
      }
      return;
    }
    const target = resolveLegacyHash(location.hash);
    if (target && location.pathname === '/') {
      navigate(target, { replace: true });
    }
  }, [location.hash, location.pathname, location.search, navigate]);

  const navigateHome = () => {
    navigate('/');
    window.scrollTo({ top: 0, behavior: 'smooth' });
  };

  const navigateDashboard = () => {
    if (user?.role === 'parent') {
      navigate('/parent');
    } else {
      navigate('/dashboard');
    }
    window.scrollTo({ top: 0, behavior: 'smooth' });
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

  const handleOpenCourse = (courseId) => {
    setModalCourseId(courseId);
    setIsModalOpen(true);
  };

  const handleCloseCourse = () => {
    setIsModalOpen(false);
  };

  const dashboardElement = () => {
    if (!authReady) {
      return <main role="status" className="p-6">Checking your session…</main>;
    }
    if (!isAuthenticated) {
      return (
        <SignInPage
          onNavigateHome={navigateHome}
          onNavigateDashboard={() => navigate('/dashboard')}
          initialNotice="Please sign in to access your portal."
        />
      );
    }
    if (user?.role === 'instructor') {
      return <InstructorPortal onNavigateHome={navigateHome} />;
    }
    if (['admin', 'sub_admin'].includes(user?.role)) {
      return <AdminPortal onNavigateHome={navigateHome} />;
    }
    if (user?.role === 'parent') {
      return <Navigate to="/parent" replace />;
    }
    return <StudentPortal onNavigateHome={navigateHome} />;
  };

  return (
    <Routes>
      <Route
        path="/"
        element={(
          <>
            <LandingPage
              user={user}
              isAuthenticated={isAuthenticated}
              onLogout={() => { logout(); navigateHome(); }}
              onSignIn={() => navigate('/signin')}
              onSignUp={() => navigate('/signup')}
              onDemo={openDemo}
              onDashboard={navigateDashboard}
              onOpenCourse={handleOpenCourse}
            />
            <CourseModal
              courseId={modalCourseId}
              isOpen={isModalOpen}
              onClose={handleCloseCourse}
              onSignIn={() => { handleCloseCourse(); navigate('/signin'); }}
            />
          </>
        )}
      />

      <Route
        path="/signin"
        element={(
          <SignInPage
            key="signin"
            initialMode="signin"
            onNavigateHome={navigateHome}
            onNavigateDashboard={() => navigate('/dashboard')}
          />
        )}
      />
      <Route
        path="/verify-email"
        element={(
          <SignInPage
            key="verify-email"
            initialMode="signin"
            onNavigateHome={navigateHome}
            onNavigateDashboard={() => navigate('/dashboard')}
          />
        )}
      />
      <Route
        path="/reset-password"
        element={(
          <SignInPage
            key="reset-password"
            initialMode="signin"
            onNavigateHome={navigateHome}
            onNavigateDashboard={() => navigate('/dashboard')}
          />
        )}
      />
      <Route
        path="/signup"
        element={(
          <SignInPage
            key="signup"
            initialMode="signup"
            onNavigateHome={navigateHome}
            onNavigateDashboard={() => navigate('/dashboard')}
          />
        )}
      />
      <Route path="/signup-teach" element={<Navigate to="/signup" replace />} />
      <Route path="/privacy" element={<PrivacyPage />} />
      <Route path="/terms" element={<TermsPage />} />
      <Route path="/consent/confirm" element={<ConsentConfirmPage />} />

      <Route path="/dashboard/*" element={dashboardElement()} />

      <Route
        path="/parent/*"
        element={(
          <RequireRole allowedRoles={['parent', 'admin', 'sub_admin']}>
            <ParentPortal onNavigateHome={navigateHome} />
          </RequireRole>
        )}
      />

      <Route
        path="/slate/reading"
        element={<ReadingCoach />}
      />

      <Route
        path="/slate/writing"
        element={<WritingStudio />}
      />

      <Route
        path="/slate/*"
        element={<SlateStudio />}
      />

      <Route
        path="/internal/skills/*"
        element={(
          <RequireRole allowedRoles={['admin', 'sub_admin']}>
            <InternalSkillsPage onHome={navigateHome} />
          </RequireRole>
        )}
      />

      <Route
        path="/payments"
        element={(
          <RequireRole allowedRoles={['admin', 'sub_admin']}>
            <PaymentSimulation user={user} />
          </RequireRole>
        )}
      />

      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
