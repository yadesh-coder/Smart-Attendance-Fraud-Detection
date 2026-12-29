import React, { useState, useEffect } from 'react';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { ChangePasswordModal } from '../../components/common/ChangePasswordModal';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../../context/ToastContext';
import { facultyService } from '../../services/facultyService';
import { Save, Lock, ShieldCheck, KeyRound, AlertCircle } from 'lucide-react';

export const FacultyProfile = () => {
  const { user, updateUser } = useAuth();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [profileData, setProfileData] = useState({
    name: user?.name || 'Faculty Member',
    email: user?.email || '',
    phone: '',
    department: user?.department || 'Computer Science & Engineering',
    employeeId: '',
  });

  const [isUpdatingProfile, setIsUpdatingProfile] = useState(false);
  const [profileError, setProfileError] = useState(null);
  const [passwordModalOpen, setPasswordModalOpen] = useState(false);

  useEffect(() => {
    facultyService.getFacultyProfile().then((p) => {
      if (p) {
        setProfileData({
          name: p.name || user?.name || 'Faculty Member',
          email: p.email || user?.email || '',
          phone: p.phone || '',
          department: p.department || user?.department || 'Computer Science & Engineering',
          employeeId: p.employeeId || '',
        });
        if (p.name && p.name !== user?.name) {
          updateUser({ name: p.name, department: p.department });
        }
      }
    }).catch(() => {});
  }, []);

  useEffect(() => {
    if (user?.mustChangePassword && !cloudDemo) {
      setPasswordModalOpen(true);
    }
  }, [user?.mustChangePassword, cloudDemo]);

  const handleProfileChange = (e) => {
    const { name, value } = e.target;
    setProfileData((prev) => ({ ...prev, [name]: value }));
  };

  const handleSaveProfile = async (e) => {
    e.preventDefault();
    if (isUpdatingProfile) return;

    const trimmedName = (profileData.name || '').trim();
    if (trimmedName.length < 2) {
      setProfileError('Full name must be at least 2 characters.');
      return;
    }

    setIsUpdatingProfile(true);
    setProfileError(null);

    try {
      const updated = await facultyService.updateFacultyProfile({
        name: trimmedName,
        phone: (profileData.phone || '').trim(),
      });
      setProfileData((prev) => ({
        ...prev,
        name: updated.name || trimmedName,
        phone: updated.phone ?? prev.phone,
      }));
      updateUser({ name: updated.name || trimmedName });
      addToast('success', 'Profile Updated', 'Faculty profile updated successfully.');
    } catch (err) {
      const msg = err?.message || err?.response?.data?.message || 'Failed to update profile on backend.';
      setProfileError(msg);
    } finally {
      setIsUpdatingProfile(false);
    }
  };

  const handlePasswordSubmit = async (currentPassword, newPassword) => {
    await facultyService.changePassword(currentPassword, newPassword);
    updateUser({ mustChangePassword: false });
    addToast('success', 'Password Changed', 'Password changed successfully.');
    return { success: true };
  };

  return (
    <div className="space-y-6 max-w-3xl mx-auto">
      <PageHeader
        title="Faculty Profile & Settings"
        subtitle="Manage your personal information, department assignment, and account security."
      />

      {user?.mustChangePassword && (
        <div className="p-4 rounded-xl bg-amber-50 dark:bg-amber-950/60 border border-amber-200 dark:border-amber-800/80 text-amber-800 dark:text-amber-300 text-xs flex items-start justify-between gap-3 shadow-sm">
          <div className="flex items-start space-x-3">
            <KeyRound className="w-5 h-5 shrink-0 text-amber-600 dark:text-amber-400 mt-0.5" />
            <div>
              <p className="font-bold text-sm">Required Security Update — Change Initial Password</p>
              <p className="mt-1 text-xs text-amber-700 dark:text-amber-300/90 leading-relaxed">
                Your faculty account was provisioned with an initial temporary password. Update your password before accessing the rest of the faculty workspace.
              </p>
            </div>
          </div>
          {!cloudDemo && (
            <Button
              type="button"
              variant="primary"
              size="sm"
              icon={<KeyRound className="w-3.5 h-3.5" />}
              onClick={() => setPasswordModalOpen(true)}
              className="shrink-0"
            >
              Change Password
            </Button>
          )}
        </div>
      )}

      <Card title="Personal Information">
        {profileError && (
          <div className="mb-4 p-3 rounded-lg bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center space-x-2">
            <AlertCircle className="w-4 h-4 shrink-0" />
            <span>{profileError}</span>
          </div>
        )}

        <form onSubmit={handleSaveProfile} className="space-y-4">
          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div>
              <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
                Employee / Faculty ID
              </label>
              <div className="flex items-center space-x-2 px-3 py-2 bg-slate-100 dark:bg-slate-800 rounded-lg border border-slate-200 dark:border-slate-700 text-slate-500 text-xs font-mono font-bold">
                <Lock className="w-3.5 h-3.5" />
                <span>{profileData.employeeId || '—'}</span>
              </div>
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
                Account Role
              </label>
              <div className="flex items-center space-x-2 px-3 py-2 bg-slate-100 dark:bg-slate-800 rounded-lg border border-slate-200 dark:border-slate-700 text-slate-500 text-xs font-bold uppercase">
                <ShieldCheck className="w-3.5 h-3.5 text-[#D4FF00]" />
                <span>FACULTY</span>
              </div>
            </div>
          </div>

          <div>
            <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
              Full Name
            </label>
            <input
              type="text"
              name="name"
              value={profileData.name}
              onChange={handleProfileChange}
              required
              className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
            />
          </div>

          <div className="grid grid-cols-1 sm:grid-cols-2 gap-4">
            <div>
              <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
                Official Email
              </label>
              <input
                type="email"
                name="email"
                value={profileData.email}
                disabled
                readOnly
                title="Official email is managed by the administrator"
                className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-slate-500 cursor-not-allowed"
              />
            </div>

            <div>
              <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
                Phone Number
              </label>
              <input
                type="text"
                name="phone"
                value={profileData.phone}
                onChange={handleProfileChange}
                className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 focus:outline-none focus:ring-2 focus:ring-[#D4FF00]/25 focus:border-[#D4FF00]/70"
              />
            </div>
          </div>

          <div>
            <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
              Department Assignment
            </label>
            <input
              type="text"
              name="department"
              value={profileData.department}
              disabled
              className="w-full px-3 py-2 text-xs rounded-lg border border-slate-200 dark:border-slate-700 bg-slate-100 dark:bg-slate-800 text-slate-500"
            />
          </div>

          <div className="pt-3 flex flex-col gap-2 items-end">
            {cloudDemo && (
              <div className="w-full">
                <CloudDemoBanner compact feature="Profile and password modification" />
              </div>
            )}
            <div className="flex flex-wrap items-center gap-2.5">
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
              <Button
                type="submit"
                variant="primary"
                size="sm"
                icon={<Save className="w-4 h-4" />}
                disabled={isUpdatingProfile || cloudDemo}
              >
                {isUpdatingProfile ? 'Saving...' : 'Save Profile'}
              </Button>
            </div>
          </div>
        </form>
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
