import React, { useState, useEffect } from 'react';
import { useNavigate, Navigate, Link, useLocation } from 'react-router-dom';
import { User, AlertCircle, ArrowRight, ArrowLeft } from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { consumeSessionExpiredMessage } from '../../utils/authSession';
import { FormInput } from '../../components/forms/FormInput';
import { PasswordInput } from '../../components/forms/PasswordInput';
import { Button } from '../../components/common/Button';
import { PageTransition } from '../../components/common/PageTransition';
import { SmartAttendanceLogo } from '../../components/brand/SmartAttendanceLogo';
import { WireframeTerrain } from '../../components/brand/WireframeTerrain';
import {
  COLLEGE_EMAIL_LABEL,
  COLLEGE_EMAIL_PLACEHOLDER,
  validateCollegeEmail,
} from '../../utils/emailValidation';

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
  const location = useLocation();
  const { login, isAuthenticated, user, isLoading, error, clearError, sessionExpiredNotice, clearSessionNotice } = useAuth();

  const [identifier, setIdentifier] = useState('');
  const [password, setPassword] = useState('');
  const [formError, setFormError] = useState('');
  const [expiredMessage, setExpiredMessage] = useState('');

  useEffect(() => {
    const incoming = location.state?.sessionExpiredMessage || sessionExpiredNotice || consumeSessionExpiredMessage();
    if (incoming) {
      setExpiredMessage(incoming);
      clearSessionNotice();
    }
  }, [location.state?.sessionExpiredMessage, sessionExpiredNotice]);

  // If already logged in, redirect directly to verified role dashboard
  if (isAuthenticated && user) {
    return <Navigate to={getRoleRedirectPath(user)} replace />;
  }

  const handleSubmit = async (e) => {
    e.preventDefault();
    setFormError('');
    setExpiredMessage('');
    clearError();
    clearSessionNotice();

    const emailCheck = validateCollegeEmail(identifier);
    if (!emailCheck.valid) {
      setFormError(emailCheck.error);
      return;
    }

    if (!password) {
      setFormError('Please enter your password.');
      return;
    }

    try {
      const authenticatedUser = await login({ email: emailCheck.email, password });
      navigate(getRoleRedirectPath(authenticatedUser), { replace: true });
    } catch {
      // Error handled via AuthContext error state
    }
  };

  return (
    <PageTransition>
      <div className="min-h-screen bg-[#0B0D0E] text-[#F5F5F5] grid grid-cols-1 lg:grid-cols-12">
        {/* Left Brand Panel (Desktop) — balanced vertical rhythm with edge-to-edge blended waves */}
        <div className="hidden lg:flex lg:col-span-6 xl:col-span-7 bg-[#090B0C] border-r border-[#1F2225] relative flex-col justify-between p-12 xl:p-14 overflow-hidden">
          <div className="relative z-10 flex items-center justify-between">
            <Link to="/" className="flex items-center gap-3">
              <SmartAttendanceLogo size={36} />
              <span className="font-display text-base font-bold tracking-tight text-[#F5F5F5]">
                SMART ATTENDANCE
              </span>
            </Link>
          </div>

          <div className="relative z-10 max-w-lg space-y-5 my-auto pb-28 pt-10">
            <p className="text-[11px] font-semibold uppercase tracking-[0.16em] text-[#D4FF00]">
              Verified Access
            </p>
            <h1 className="font-display text-4xl xl:text-[48px] font-bold tracking-tight leading-[1.06] text-[#F5F5F5]">
              Attendance you can verify.
            </h1>
            <p className="text-[15px] text-[#A1A1AA] leading-relaxed">
              Sign in with your registered institutional account. Your authorized
              Student, Faculty, or Admin workspace is assigned automatically after
              authentication.
            </p>
          </div>

          <div className="relative z-10 text-xs text-[#9CA3AF]">
            QR · Face Recognition · GPS Geofencing · Device Binding · Fraud Detection
          </div>

          <div
            aria-hidden="true"
            className="absolute inset-x-0 bottom-0 h-[380px] pointer-events-none"
            style={{
              maskImage: 'linear-gradient(to bottom, transparent 0%, black 32%, black 100%)',
              WebkitMaskImage: 'linear-gradient(to bottom, transparent 0%, black 32%, black 100%)',
            }}
          >
            <WireframeTerrain
              variant="wide"
              opacity={0.46}
              className="w-full h-full"
            />
          </div>
        </div>

        {/* Right Form Panel */}
        <div className="lg:col-span-6 xl:col-span-5 flex flex-col justify-center items-center p-6 sm:p-10 relative">
          <div className="w-full max-w-md space-y-7">
            <div className="flex items-center justify-between">
              <Link
                to="/"
                className="inline-flex items-center gap-1.5 text-xs font-medium text-[#858B92] hover:text-[#F5F5F5] transition-colors"
              >
                <ArrowLeft className="w-3.5 h-3.5" />
                <span>Back to home</span>
              </Link>
              <div className="flex items-center gap-2 lg:hidden">
                <SmartAttendanceLogo size={26} />
                <span className="font-display text-xs font-bold text-[#F5F5F5] tracking-tight">
                  SMART ATTENDANCE
                </span>
              </div>
            </div>

            <div className="space-y-1.5">
              <h2 className="font-display text-2xl sm:text-[28px] font-bold tracking-tight text-[#F5F5F5]">
                Sign In
              </h2>
              <p className="text-[13px] text-[#A1A1AA]">
                Enter your registered account credentials to continue.
              </p>
            </div>

            <div className="bg-[#17191B] border border-[#303236] rounded-2xl p-6 sm:p-7 space-y-5">
              {import.meta.env?.VITE_BACKEND_MODE === 'public' && !import.meta.env?.VITE_API_BASE_URL && (
                <div className="p-3.5 rounded-xl bg-[#D4FF00]/8 border border-[#D4FF00]/25 text-[#D4FF00] text-xs flex items-start gap-2.5">
                  <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                  <span>
                    Public preview — backend services are offline between scheduled demonstrations. Live sign-in requires an active demonstration session.
                  </span>
                </div>
              )}

              {import.meta.env?.VITE_BACKEND_MODE === 'cloud_demo' && (
                <div className="p-3.5 rounded-xl bg-[#D4FF00]/8 border border-[#D4FF00]/25 text-[#D4FF00] text-xs flex items-start gap-2.5">
                  <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                  <span>
                    Read-only cloud demo — explore dashboards with synthetic data. Write, biometric, GPS, and ML actions are available during a live demonstration.
                  </span>
                </div>
              )}

              {(expiredMessage && !formError && !error) && (
                <div role="alert" className="p-3.5 rounded-xl bg-amber-500/10 border border-amber-500/35 text-amber-300 text-xs flex items-start gap-2.5">
                  <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                  <span>{expiredMessage}</span>
                </div>
              )}

              {(formError || error) && (
                <div className="p-3.5 rounded-xl bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-start gap-2.5">
                  <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
                  <span>{formError || error}</span>
                </div>
              )}

              <form onSubmit={handleSubmit} className="space-y-4">
                <FormInput
                  label={COLLEGE_EMAIL_LABEL}
                  type="text"
                  placeholder={COLLEGE_EMAIL_PLACEHOLDER}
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
                  className="w-full mt-2"
                  isLoading={isLoading}
                  icon={<ArrowRight className="w-4 h-4" />}
                >
                  {isLoading && import.meta.env?.VITE_BACKEND_MODE === 'cloud_demo'
                    ? 'Starting demo server...'
                    : 'Sign In'}
                </Button>
              </form>
            </div>

            <p className="text-[11px] text-center text-[#858B92]">
              Smart Attendance Platform &copy; 2026
            </p>
          </div>
        </div>
      </div>
    </PageTransition>
  );
};
