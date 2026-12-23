import React, { useState } from 'react';
import { useNavigate, Navigate } from 'react-router-dom';
import { ShieldCheck, User, AlertCircle, ArrowRight } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { FormInput } from '../../components/forms/FormInput';
import { PasswordInput } from '../../components/forms/PasswordInput';
import { Button } from '../../components/common/Button';
import { PageTransition } from '../../components/common/PageTransition';

function getRoleRedirectPath(user) {
  if (!user) return '/login';
  if (user.mustChangePassword) {
    if (user.role === 'ADMIN') return '/admin/profile';
    if (user.role === 'STUDENT') return '/student/change-password';
    if (user.role === 'FACULTY') return '/faculty/profile';
  }
  switch (user.role) {
    case 'ADMIN':
      return '/admin/dashboard';
    case 'FACULTY':
      return '/faculty/dashboard';
    case 'STUDENT':
      return '/student/dashboard';
    default:
      return '/login';
  }
}

export const LoginPage = () => {
  const navigate = useNavigate();
  const { login, isAuthenticated, user, isLoading, error, clearError } = useAuth();

  const [identifier, setIdentifier] = useState('');
  const [password, setPassword] = useState('');
  const [formError, setFormError] = useState('');

  // If already logged in, redirect directly to verified role dashboard
  if (isAuthenticated && user) {
    return <Navigate to={getRoleRedirectPath(user)} replace />;
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    setFormError('');
    clearError();

    const trimmedIdentifier = identifier.trim();
    if (!trimmedIdentifier) {
      setFormError('Please enter your username or email address.');
      return;
    }

    if (!password) {
      setFormError('Please enter your password.');
      return;
    }

    try {
      const authenticatedUser = await login({ email: trimmedIdentifier, password });
      navigate(getRoleRedirectPath(authenticatedUser), { replace: true });
    } catch {
      // Error handled via AuthContext error state
    }
  };

  return (
    <PageTransition>
      <div className="min-h-screen bg-slate-950 text-slate-100 flex flex-col justify-center items-center p-4 sm:p-6 relative overflow-hidden">
        {/* Background Glow */}
        <div className="absolute inset-0 bg-[radial-gradient(circle_at_top,_var(--tw-gradient-stops))] from-slate-900 via-slate-950 to-slate-950 pointer-events-none" />
        <div className="absolute -top-32 -left-32 w-96 h-96 rounded-full blur-3xl bg-blue-600/15 pointer-events-none" />
        <div className="absolute -bottom-32 -right-32 w-96 h-96 rounded-full blur-3xl bg-indigo-600/15 pointer-events-none" />

        <div className="w-full max-w-md space-y-6 relative z-10">
          {/* Header Branding */}
          <div className="text-center space-y-2">
            <div className="inline-flex p-3 rounded-2xl bg-blue-600 text-white shadow-xl shadow-blue-600/30 mb-1 ring-1 ring-white/20">
              <ShieldCheck className="w-8 h-8" />
            </div>
            <h1 className="text-2xl font-bold tracking-tight text-white">Smart Attendance</h1>
            <p className="text-xs text-slate-400 max-w-xs mx-auto">
              AI-Powered Biometric & Geolocation Fraud Prevention
            </p>
          </div>

          {/* Central Login Card */}
          <div className="bg-slate-900/90 border border-slate-800 rounded-3xl p-6 sm:p-8 shadow-2xl backdrop-blur-md space-y-6">
            <div className="space-y-1">
              <h2 className="text-base font-bold text-white">Sign In</h2>
              <p className="text-xs text-slate-400">
                Enter your account credentials to access your authorized workspace.
              </p>
            </div>

            {/* ERROR DISPLAY */}
            {(formError || error) && (
              <div className="p-3.5 rounded-xl bg-rose-950/60 border border-rose-800/80 text-rose-300 text-xs flex items-start space-x-2.5 animate-in fade-in duration-200">
                <AlertCircle className="w-4 h-4 shrink-0 mt-0.5 text-rose-400" />
                <span>{formError || error}</span>
              </div>
            )}

            {/* FORM INPUTS */}
            <form onSubmit={handleSubmit} className="space-y-4">
              <FormInput
                label="Username or Email"
                type="text"
                placeholder="Enter username or email"
                value={identifier}
                onChange={(e) => setIdentifier(e.target.value)}
                leftIcon={<User className="w-4 h-4" />}
                autoComplete="username"
                required
              />

              <PasswordInput
                label="Password"
                placeholder="••••••••"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="current-password"
                required
              />

              <Button
                type="submit"
                variant="primary"
                size="lg"
                className="w-full mt-2 font-semibold transition-all duration-300 shadow-lg bg-blue-600 hover:bg-blue-500 text-white shadow-blue-600/30"
                isLoading={isLoading}
                icon={<ArrowRight className="w-4 h-4" />}
              >
                Sign In
              </Button>
            </form>
          </div>

          {/* Footer info */}
          <p className="text-[11px] text-center text-slate-500">
            Smart Attendance Platform &copy; 2026. All rights reserved.
          </p>
        </div>
      </div>
    </PageTransition>
  );
};
