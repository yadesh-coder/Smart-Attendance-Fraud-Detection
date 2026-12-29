import React, { useState } from 'react';
import { CloudDemoRestrictionCard, isCloudDemoMode } from '../../components/common/CloudDemoRestrictionCard';
import { useNavigate } from 'react-router-dom';
import { PageHeader } from '../../components/layout/PageHeader';
import { Card } from '../../components/common/Card';
import { Button } from '../../components/common/Button';
import { PasswordInput } from '../../components/forms/PasswordInput';
import { evaluatePasswordRules, isPasswordPolicyValid } from '../../utils/passwordValidation';
import { useAuth } from '../../context/AuthContext';
import { useToast } from '../../context/ToastContext';
import { studentService } from '../../services/studentService';
import { KeyRound, ShieldAlert, AlertCircle, CheckCircle2, Circle } from 'lucide-react';

const StudentChangePasswordPageInner = () => {
  const navigate = useNavigate();
  const { user, updateUser } = useAuth();
  const { addToast } = useToast();

  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');

  const [isSubmitting, setIsSubmitting] = useState(false);
  const [error, setError] = useState(null);

  const handleSubmit = async (e) => {
    e.preventDefault();
    setError(null);

    if (!currentPassword.trim() || !newPassword.trim() || !confirmPassword.trim()) {
      setError('Please fill in all password fields.');
      return;
    }

    if (newPassword !== confirmPassword) {
      setError('New password and confirmation do not match.');
      return;
    }

    if (!isPasswordPolicyValid(newPassword)) {
      setError('New password must satisfy all required security rules.');
      return;
    }

    if (currentPassword === newPassword) {
      setError('New password must differ from current password.');
      return;
    }

    setIsSubmitting(true);

    try {
      const res = await studentService.changePassword(currentPassword, newPassword);
      if (res && res.success === false) {
        setError(res.message || 'Failed to change password. Please check your current password.');
        return;
      }

      // Update local auth context state
      updateUser({ mustChangePassword: false });

      addToast('success', 'Password Updated', 'Your initial password has been changed successfully.');

      // Proceed to first-time setup as required by student workflow
      navigate('/student/first-time-setup', { replace: true });
    } catch (err) {
      const msg = err?.message || err?.response?.data?.message || 'Failed to change password. Please check your current password.';
      setError(msg);
    } finally {
      setIsSubmitting(false);
    }
  };

  return (
    <div className="space-y-6 max-w-xl mx-auto py-4 sm:py-8">
      <PageHeader
        title="Required Security Update — Change Initial Password"
        subtitle="Your account was provisioned with an initial password. Please set a new secure password to proceed."
      />

      <div className="p-4 rounded-xl bg-amber-50 dark:bg-amber-950/60 border border-amber-200 dark:border-amber-800/80 text-amber-800 dark:text-amber-300 text-xs flex items-start space-x-3">
        <ShieldAlert className="w-5 h-5 shrink-0 text-amber-600 dark:text-amber-400 mt-0.5" />
        <div>
          <p className="font-bold">First-Login Password Update Mandatory</p>
          <p className="mt-0.5 text-[11px] text-amber-700 dark:text-amber-300/90">
            For security reasons, you must change your initial password before accessing your student dashboard or completing biometric enrollment.
          </p>
        </div>
      </div>

      {error && (
        <div className="p-4 rounded-xl bg-red-50 dark:bg-red-950/50 border border-red-200 dark:border-red-800 text-red-700 dark:text-red-300 text-xs flex items-center space-x-2">
          <AlertCircle className="w-4 h-4 shrink-0" />
          <span>{error}</span>
        </div>
      )}

      <Card title="Account Security" subtitle={`Logged in as ${user?.email || 'Student'}`}>
        <form onSubmit={handleSubmit} className="space-y-4">
          <PasswordInput
            label="Current Password *"
            placeholder="Enter initial password"
            value={currentPassword}
            onChange={(e) => setCurrentPassword(e.target.value)}
            required
          />

          <div className="space-y-2">
            <PasswordInput
              label="New Password *"
              placeholder="Enter new password"
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
              required
            />
            {(() => {
              const r = evaluatePasswordRules(newPassword);
              const items = [
                { key: 'len', label: 'At least 8 characters.', met: r.minLength },
                { key: 'up', label: 'At least one uppercase letter (A-Z).', met: r.hasUppercase },
                { key: 'num', label: 'At least one number (0-9).', met: r.hasNumber },
                { key: 'sp', label: 'At least one special character.', met: r.hasSpecial },
              ];
              return (
                <div className="p-3 rounded-xl bg-[#0F1113] border border-[#272A2E] space-y-1.5">
                  <p className="text-[11px] font-semibold text-[#A1A1AA]">Password must contain:</p>
                  <ul className="space-y-1">
                    {items.map((item) => (
                      <li key={item.key} className={`flex items-center gap-2 text-xs ${item.met ? 'text-[#4ADE80]' : 'text-[#858B92]'}`}>
                        {item.met ? <CheckCircle2 className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" /> : <Circle className="w-3.5 h-3.5 text-[#52525B] shrink-0" />}
                        <span>{item.label}</span>
                      </li>
                    ))}
                  </ul>
                </div>
              );
            })()}
          </div>

          <PasswordInput
            label="Confirm New Password *"
            placeholder="Confirm new password"
            value={confirmPassword}
            onChange={(e) => setConfirmPassword(e.target.value)}
            required
          />

          <div className="pt-3">
            <Button
              type="submit"
              variant="primary"
              size="md"
              icon={<KeyRound className="w-4 h-4" />}
              disabled={isSubmitting}
              className="w-full justify-center"
            >
              {isSubmitting ? 'Updating Password...' : 'Change Password & Proceed'}
            </Button>
          </div>
        </form>
      </Card>
    </div>
  );
};

export const StudentChangePasswordPage = () =>
  isCloudDemoMode() ? (
    <CloudDemoRestrictionCard
      title="Change Password"
      subtitle="Account password updates."
      feature="Password modification"
      backPath="/student/profile"
      backLabel="Back to Profile"
    />
  ) : (
    <StudentChangePasswordPageInner />
  );
