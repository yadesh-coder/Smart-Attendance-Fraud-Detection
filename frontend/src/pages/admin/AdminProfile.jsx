import React, { useState, useEffect, useRef } from 'react';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { ChangePasswordModal } from '../../components/common/ChangePasswordModal';
import { CloudDemoBanner, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { FormInput } from '../../components/forms/FormInput';
import { StatusBadge } from '../../components/common/StatusBadge';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../../context/ToastContext';
import { adminService } from '../../services/adminService';
import { Shield, Save, Lock, ShieldAlert } from 'lucide-react';

export const AdminProfile = () => {
  const navigate = useNavigate();
  const { user, updateUser } = useAuth();
  const { addToast } = useToast();
  const cloudDemo = isCloudDemoMode();

  const [profileData, setProfileData] = useState({
    name: user?.name || 'System Administrator',
    email: user?.email || '',
    phone: '',
  });

  const [profileSaving, setProfileSaving] = useState(false);
  const [profileError, setProfileError] = useState('');
  const [phoneError, setPhoneError] = useState('');
  const [passwordModalOpen, setPasswordModalOpen] = useState(false);

  const requestSeqRef = useRef(0);
  const dirtyRef = useRef(false);

  useEffect(() => {
    const controller = new AbortController();
    const seq = ++requestSeqRef.current;

    adminService.getAdminProfile({ forceRefresh: true, signal: controller.signal }).then((profile) => {
      if (controller.signal.aborted || seq !== requestSeqRef.current || dirtyRef.current || !profile) {
        return;
      }
      setProfileData({
        name: profile.name || user?.name || 'System Administrator',
        email: profile.email || user?.email || '',
        phone: profile.phone ?? '',
      });
    }).catch(() => {});

    return () => {
      controller.abort();
    };
  }, []);

  const validatePhone = (value) => {
    const trimmed = (value || '').trim();
    if (!trimmed) return '';
    if (trimmed.length > 20 || !/^\+?[0-9][0-9\s-]*[0-9]$/.test(trimmed) || trimmed.includes('  ')) {
      return 'Please enter a valid phone number (8 to 15 digits, optional leading + or +91).';
    }
    const compact = trimmed.replace(/[\s-]+/g, '');
    const digitsOnly = compact.startsWith('+') ? compact.slice(1) : compact;
    if (digitsOnly.length < 8 || digitsOnly.length > 15 || (compact.startsWith('+91') && digitsOnly.length !== 12)) {
      return 'Please enter a valid phone number (8 to 15 digits, optional leading + or +91).';
    }
    return '';
  };

  // Auto-open modal once if first-login password update is mandatory.
  useEffect(() => {
    if (user?.mustChangePassword && !cloudDemo) {
      setPasswordModalOpen(true);
    }
  }, [user?.mustChangePassword, cloudDemo]);

  const handleProfileSave = async (e) => {
    e.preventDefault();
    if (profileSaving) return;

    const trimmedName = (profileData.name || '').trim();
    const trimmedPhone = (profileData.phone || '').trim();
    setProfileError('');
    setPhoneError('');

    if (trimmedName.length < 2) {
      setProfileError('Display name must be at least 2 characters.');
      return;
    }

    const pErr = validatePhone(trimmedPhone);
    if (pErr) {
      setPhoneError(pErr);
      return;
    }

    setProfileSaving(true);
    const saveSeq = ++requestSeqRef.current;
    try {
      const updated = await adminService.updateAdminProfile({
        name: trimmedName,
        phone: trimmedPhone,
      });
      if (saveSeq !== requestSeqRef.current) return;
      dirtyRef.current = false;
      const canonicalName = updated?.name || trimmedName;
      setProfileData((prev) => ({
        name: canonicalName,
        email: updated?.email || prev.email,
        phone: updated?.phone ?? '',
      }));
      updateUser({ name: canonicalName });
      addToast('success', 'Profile Updated', 'Administrator contact details updated.');
    } catch (err) {
      const msg = err?.data?.message || err?.response?.data?.message || err?.message || 'Unable to update profile info.';
      setProfileError(msg);
      addToast('error', 'Update Failed', msg);
    } finally {
      setProfileSaving(false);
    }
  };

  const handlePasswordSubmit = async (currentPassword, newPassword) => {
    await adminService.changePassword(currentPassword, newPassword);
    const wasForced = Boolean(user?.mustChangePassword);
    updateUser({ mustChangePassword: false });
    addToast('success', 'Password Changed', 'Administrator password updated successfully.');
    if (wasForced) {
      navigate('/admin/dashboard', { replace: true });
    }
    return { success: true };
  };

  return (
    <div className="space-y-6 max-w-3xl">
      <PageHeader
        title="Admin Profile"
        subtitle="View and manage administrative profile, access credentials, and security settings."
      />

      {user?.mustChangePassword && (
        <div className="p-4 rounded-xl bg-amber-50 dark:bg-amber-950/60 border border-amber-200 dark:border-amber-800/80 text-amber-800 dark:text-amber-300 text-xs flex items-start justify-between gap-3">
          <div className="flex items-start space-x-3">
            <ShieldAlert className="w-5 h-5 shrink-0 text-amber-600 dark:text-amber-400 mt-0.5" />
            <div>
              <p className="font-bold">First-Login Password Update Mandatory</p>
              <p className="mt-0.5 text-[11px] text-amber-700 dark:text-amber-300/90">
                For security reasons, you must change your initial administrator password before accessing the Admin Dashboard or managing accounts.
              </p>
            </div>
          </div>
          {!cloudDemo && (
            <Button
              type="button"
              variant="primary"
              size="sm"
              icon={<Lock className="w-3.5 h-3.5" />}
              onClick={() => setPasswordModalOpen(true)}
              className="shrink-0"
            >
              Change Password
            </Button>
          )}
        </div>
      )}

      <div className="grid grid-cols-1 md:grid-cols-3 gap-6">
        <Card className="md:col-span-1 text-center py-6">
          <div className="w-20 h-20 rounded-full bg-[#191F09] text-[#D4FF00] border border-[#D4FF00]/30 font-display font-bold text-2xl flex items-center justify-center mx-auto mb-3">
            {profileData.name.charAt(0) || 'A'}
          </div>
          <h3 className="text-base font-bold text-slate-900 dark:text-slate-100">{profileData.name}</h3>
          <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">{profileData.email}</p>
          <div className="mt-4 flex flex-col items-center gap-1.5">
            <StatusBadge status="ACTIVE" label="System Administrator" />
            <span className="text-[11px] font-semibold text-slate-400 uppercase tracking-wider">
              Role: {user?.role || 'ADMIN'}
            </span>
          </div>
        </Card>

        <Card className="md:col-span-2" title="Administrative Profile Details" subtitle="Authorized account contact info">
          <form onSubmit={handleProfileSave} className="space-y-4">
            <FormInput
              label="Full Name"
              value={profileData.name}
              onChange={(e) => {
                dirtyRef.current = true;
                setProfileError('');
                setProfileData((prev) => ({ ...prev, name: e.target.value }));
              }}
            />

            <FormInput
              label="Username / Institutional Email"
              type="text"
              value={profileData.email}
              readOnly
            />

            <FormInput
              label="Phone Number"
              value={profileData.phone}
              error={phoneError}
              onChange={(e) => {
                dirtyRef.current = true;
                setPhoneError('');
                setProfileError('');
                setProfileData((prev) => ({ ...prev, phone: e.target.value }));
              }}
            />

            {profileError && (
              <p className="text-xs font-medium text-red-500">{profileError}</p>
            )}

            <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-800/50 border border-slate-200 dark:border-slate-800 flex items-center justify-between text-xs">
              <div className="flex items-center space-x-2.5">
                <Shield className="w-4 h-4 text-[#D4FF00]" />
                <div>
                  <p className="font-semibold text-slate-800 dark:text-slate-200">System Role</p>
                  <p className="text-slate-500 text-[11px]">Role modification is restricted</p>
                </div>
              </div>
              <span className="px-2.5 py-1 rounded bg-[#191F09] text-[#D4FF00] border border-[#D4FF00]/25 font-bold text-[10px] uppercase">
                {user?.role || 'ADMIN'}
              </span>
            </div>

            <div className="flex flex-wrap items-center gap-2.5 pt-2">
              <Button
                type="submit"
                variant="primary"
                size="sm"
                disabled={profileSaving || cloudDemo}
                icon={<Save className="w-3.5 h-3.5" />}
              >
                {profileSaving ? 'Saving Profile...' : 'Save Profile Changes'}
              </Button>
              <Button
                type="button"
                variant="outline"
                size="sm"
                disabled={cloudDemo}
                title={cloudDemo ? 'Available during a live demonstration.' : undefined}
                icon={<Lock className="w-3.5 h-3.5" />}
                onClick={() => setPasswordModalOpen(true)}
              >
                Change Password
              </Button>
            </div>

            {cloudDemo && (
              <CloudDemoBanner compact feature="Profile and password modification" />
            )}
          </form>
        </Card>
      </div>

      <ChangePasswordModal
        isOpen={passwordModalOpen}
        onClose={() => setPasswordModalOpen(false)}
        onSubmit={handlePasswordSubmit}
        disabled={cloudDemo}
      />
    </div>
  );
};
