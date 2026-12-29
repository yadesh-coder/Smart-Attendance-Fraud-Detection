import React, { useState, useEffect } from 'react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { ChangePasswordModal } from '../../components/common/ChangePasswordModal';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { StatusBadge } from '../../components/common/StatusBadge';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../../context/ToastContext';
import { studentService } from '../../services/studentService';
import { Lock, KeyRound, AlertCircle, ShieldCheck } from 'lucide-react';

export const StudentProfile = () => {
  const { user, updateUser } = useAuth();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [enrollmentStatus, setEnrollmentStatus] = useState(null);
  const [profile, setProfile] = useState(null);
  const [loading, setLoading] = useState(true);
  const [profileError, setProfileError] = useState(null);
  const [passwordModalOpen, setPasswordModalOpen] = useState(false);

  useEffect(() => {
    let isMounted = true;

    const loadProfileData = async () => {
      setLoading(true);
      setProfileError(null);
      try {
        const [statusRes, profileRes] = await Promise.all([
          studentService.getEnrollmentStatus(),
          studentService.getStudentProfile(),
        ]);

        if (!isMounted) return;

        if (!profileRes) {
          setProfileError('Student academic record could not be retrieved from the backend.');
        } else {
          setProfile(profileRes);
        }

        if (statusRes) {
          setEnrollmentStatus(statusRes);
          if (statusRes.enrollmentCompleted && !user?.isFirstTimeSetupComplete) {
            updateUser({ isFirstTimeSetupComplete: true });
          }
        }
      } catch (err) {
        if (isMounted) {
          setProfileError(err?.message || 'Failed to load student profile from backend server.');
        }
      } finally {
        if (isMounted) {
          setLoading(false);
        }
      }
    };

    loadProfileData();
    return () => {
      isMounted = false;
    };
  }, []);

  const isFaceRegistered = enrollmentStatus?.faceEnrollmentCompleted || profile?.faceRegistered === true;
  const isDeviceRegistered = enrollmentStatus?.deviceRegistrationCompleted || profile?.deviceRegistered === true;
  const isEnrollmentCompleted =
    enrollmentStatus?.enrollmentCompleted ||
    profile?.enrollmentStatus === 'COMPLETED' ||
    (isFaceRegistered && isDeviceRegistered);

  const handlePasswordSubmit = async (currentPassword, newPassword) => {
    const res = await studentService.changePassword(currentPassword, newPassword);
    if (res && res.success === false) {
      return res;
    }
    addToast('success', 'Password Updated', 'Password updated successfully.');
    return { success: true };
  };

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <PageHeader
        title="Student Profile & Security"
        subtitle="View read-only academic enrollment details and manage your account password."
        action={
          <Button
            type="button"
            variant="outline"
            size="sm"
            icon={<KeyRound className="w-4 h-4" />}
            disabled={cloudDemo}
            title={cloudDemo ? 'Available during a live demonstration.' : undefined}
            onClick={() => setPasswordModalOpen(true)}
          >
            Change Password
          </Button>
        }
      />

      {cloudDemo && (
        <CloudDemoBanner compact feature="Password modification" />
      )}

      <Card title="Read-Only Academic Enrollment Details">
        {loading ? (
          <div className="py-12 text-center text-xs text-slate-400">
            Loading student academic profile...
          </div>
        ) : profileError ? (
          <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center space-x-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{profileError}</span>
          </div>
        ) : (
          <div className="space-y-4 text-xs">
            <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
              <div>
                <label className="block text-[11px] font-semibold text-slate-500 mb-1">
                  Student ID / Roll Number
                </label>
                <div className="flex items-center space-x-2 px-3 py-2.5 bg-slate-100 dark:bg-slate-800 rounded-lg border border-slate-200 dark:border-slate-700 text-slate-500 font-mono font-bold">
                  <Lock className="w-3.5 h-3.5" />
                  <span>{profile?.rollNumber || 'Not Available'}</span>
                </div>
              </div>

              <div>
                <label className="block text-[11px] font-semibold text-slate-500 mb-1">
                  Account Role
                </label>
                <div className="flex items-center space-x-2 px-3 py-2.5 bg-slate-100 dark:bg-slate-800 rounded-lg border border-slate-200 dark:border-slate-700 text-slate-500 font-bold uppercase">
                  <ShieldCheck className="w-3.5 h-3.5 text-[#D4FF00]" />
                  <span>STUDENT</span>
                </div>
              </div>
            </div>

            <div>
              <label className="block text-[11px] font-semibold text-slate-500 mb-1">
                Full Name
              </label>
              <input
                type="text"
                value={profile?.name || user?.name || 'Not Available'}
                disabled
                className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-slate-500 cursor-not-allowed font-semibold"
              />
            </div>

            <div>
              <label className="block text-[11px] font-semibold text-slate-500 mb-1">
                Student Official Email
              </label>
              <input
                type="email"
                value={profile?.email || user?.email || 'Not Available'}
                disabled
                className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-slate-500 cursor-not-allowed font-medium"
              />
            </div>

            <div className="grid grid-cols-1 sm:grid-cols-3 gap-4">
              <div>
                <label className="block text-[11px] font-semibold text-slate-500 mb-1">
                  Department
                </label>
                <input
                  type="text"
                  value={profile?.department || user?.department || 'Not Available'}
                  disabled
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-slate-500 cursor-not-allowed font-medium"
                />
              </div>

              <div>
                <label className="block text-[11px] font-semibold text-slate-500 mb-1">
                  Year & Semester
                </label>
                <input
                  type="text"
                  value={profile?.semester ? `Semester ${profile.semester}` : 'Not Available'}
                  disabled
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-slate-500 cursor-not-allowed font-medium"
                />
              </div>

              <div>
                <label className="block text-[11px] font-semibold text-slate-500 mb-1">
                  Section
                </label>
                <input
                  type="text"
                  value={profile?.section ? `Section ${profile.section}` : 'Not Available'}
                  disabled
                  className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-slate-500 cursor-not-allowed font-medium"
                />
              </div>
            </div>

            <div className="p-4 rounded-xl border border-slate-200 dark:border-slate-800 bg-slate-50 dark:bg-slate-800/40 space-y-3">
              <h4 className="text-xs font-bold text-slate-800 dark:text-slate-200 flex items-center space-x-1.5">
                <ShieldCheck className="w-4 h-4 text-emerald-500" />
                <span>First-Time Enrollment & Security Status</span>
              </h4>
              <div className="grid grid-cols-1 sm:grid-cols-3 gap-3">
                <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                  <span className="text-[10px] text-slate-400 font-semibold block">Enrollment Status</span>
                  <StatusBadge status={isEnrollmentCompleted ? 'ACTIVE' : 'PENDING'} label={isEnrollmentCompleted ? 'Completed' : 'Pending'} />
                </div>
                <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                  <span className="text-[10px] text-slate-400 font-semibold block">Biometric Face Registration</span>
                  <StatusBadge status={isFaceRegistered ? 'ACTIVE' : 'PENDING'} label={isFaceRegistered ? 'Registered' : 'Pending'} />
                </div>
                <div className="p-2.5 rounded-lg bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                  <span className="text-[10px] text-slate-400 font-semibold block">Bound Hardware Device</span>
                  <StatusBadge status={isDeviceRegistered ? 'ACTIVE' : 'PENDING'} label={isDeviceRegistered ? 'Registered' : 'Not Registered'} />
                </div>
              </div>
            </div>

            <div className="pt-2 flex flex-wrap items-center justify-between gap-3">
              <p className="text-[11px] text-slate-400 italic">
                Note: Academic details are locked for student security. Contact your Academic Administrator for corrections.
              </p>
            </div>
          </div>
        )}
      </Card>

      <ChangePasswordModal
        isOpen={passwordModalOpen}
        onClose={() => setPasswordModalOpen(false)}
        onSubmit={handlePasswordSubmit}
        disabled={cloudDemo}
      />
    </div>
  );
};
