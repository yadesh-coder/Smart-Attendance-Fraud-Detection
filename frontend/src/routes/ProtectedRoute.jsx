import React, { useEffect } from 'react';
import { Navigate, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../context/AuthContext';
import { LoadingSpinner } from '../components/common/LoadingSpinner';
import { SESSION_EXPIRED_MESSAGE, isJwtExpiredClientSide } from '../utils/authSession';

export const ProtectedRoute = () => {
  const { isAuthenticated, isLoading, isLoggingOut, authStatus, sessionExpiredNotice, expireSession } = useAuth();
  const location = useLocation();
  const storedToken = typeof localStorage !== 'undefined' ? localStorage.getItem('smart_attendance_token') : null;
  const tokenExpired = Boolean(storedToken && isJwtExpiredClientSide(storedToken));

  useEffect(() => {
    if (!isLoading && !isLoggingOut && tokenExpired) {
      expireSession(SESSION_EXPIRED_MESSAGE);
    }
  }, [isLoading, isLoggingOut, tokenExpired, location.pathname, expireSession]);

  if (isLoading || authStatus === 'INITIALIZING') {
    return (
      <div className="min-h-screen flex items-center justify-center bg-slate-50 dark:bg-slate-950">
        <LoadingSpinner label="Verifying session credentials..." size="lg" />
      </div>
    );
  }

  if (isLoggingOut || authStatus === 'LOGGING_OUT') {
    return <Outlet />;
  }

  if (!isAuthenticated || tokenExpired) {
    const msg = sessionExpiredNotice || (tokenExpired ? SESSION_EXPIRED_MESSAGE : '');
    return (
      <Navigate
        to="/login"
        replace
        state={msg ? { sessionExpiredMessage: msg } : undefined}
      />
    );
  }

  return <Outlet />;
};
