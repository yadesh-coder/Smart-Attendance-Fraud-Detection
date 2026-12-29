import React, { useState, useEffect, useMemo } from 'react';
import { Modal } from './Modal';
import { Button } from './Button';
import { PasswordInput } from '../forms/PasswordInput';
import { evaluatePasswordRules, isPasswordPolicyValid } from '../../utils/passwordValidation';
import { CheckCircle2, Circle, AlertCircle, Lock } from 'lucide-react';

/**
 * Shared accessible Change Password modal used by Admin, Faculty, and Student profiles.
 * Clears all password fields whenever closed or submitted successfully.
 * Enforces exact Phase 5I.4 requirements matching backend PasswordPolicy.
 */
export const ChangePasswordModal = ({
  isOpen,
  onClose,
  onSubmit,
  disabled = false,
}) => {
  const [currentPassword, setCurrentPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState(null);

  const resetFields = () => {
    setCurrentPassword('');
    setNewPassword('');
    setConfirmPassword('');
    setError(null);
  };

  useEffect(() => {
    if (!isOpen) {
      resetFields();
      setSubmitting(false);
    }
  }, [isOpen]);

  const rules = useMemo(() => evaluatePasswordRules(newPassword), [newPassword]);
  const policyValid = useMemo(() => isPasswordPolicyValid(newPassword), [newPassword]);
  const passwordsMatch = confirmPassword.length > 0 && newPassword === confirmPassword;
  const mismatchError = confirmPassword.length > 0 && newPassword !== confirmPassword;
  const sameAsCurrent = currentPassword.length > 0 && newPassword.length > 0 && currentPassword === newPassword;

  const canSubmit =
    !disabled &&
    !submitting &&
    currentPassword.length > 0 &&
    policyValid &&
    passwordsMatch &&
    !sameAsCurrent;

  const handleClose = () => {
    if (submitting) return;
    resetFields();
    onClose();
  };

  const handleSubmit = async (e) => {
    e.preventDefault();
    if (!canSubmit) return;
    setError(null);
    setSubmitting(true);
    try {
      const res = await onSubmit(currentPassword, newPassword);
      if (res === false || (res && typeof res === 'object' && res.success === false)) {
        setError(res?.message || 'Could not update password. Please verify your current password.');
        return;
      }
      resetFields();
      onClose();
    } catch (err) {
      setError(err?.data?.message || err?.response?.data?.message || err?.message || 'Could not update password.');
    } finally {
      setSubmitting(false);
    }
  };

  const requirementItems = [
    { key: 'minLength', label: 'At least 8 characters.', met: rules.minLength },
    { key: 'hasUppercase', label: 'At least one uppercase letter (A-Z).', met: rules.hasUppercase },
    { key: 'hasNumber', label: 'At least one number (0-9).', met: rules.hasNumber },
    { key: 'hasSpecial', label: 'At least one special character.', met: rules.hasSpecial },
  ];

  return (
    <Modal
      isOpen={isOpen}
      onClose={handleClose}
      title="Change Password"
      subtitle="Update your account password securely."
      maxWidth="md"
    >
      <form onSubmit={handleSubmit} className="space-y-4">
        {error && (
          <div className="p-3 rounded-lg bg-[#F87171]/10 border border-[#F87171]/35 text-[#F87171] text-xs flex items-start gap-2">
            <AlertCircle className="w-4 h-4 shrink-0 mt-0.5" />
            <span>{error}</span>
          </div>
        )}

        <PasswordInput
          id="cp-current-password"
          label="Current Password"
          placeholder="Enter current password"
          value={currentPassword}
          onChange={(e) => {
            setCurrentPassword(e.target.value);
            if (error) setError(null);
          }}
          autoComplete="current-password"
          required
        />

        <div className="space-y-2">
          <PasswordInput
            id="cp-new-password"
            label="New Password"
            placeholder="Enter new password"
            value={newPassword}
            onChange={(e) => {
              setNewPassword(e.target.value);
              if (error) setError(null);
            }}
            autoComplete="new-password"
            error={
              !rules.withinByteLimit
                ? 'Password exceeds the maximum supported length of 72 UTF-8 bytes.'
                : sameAsCurrent
                ? 'New password must differ from current password.'
                : undefined
            }
            required
          />

          <div className="p-3 rounded-xl bg-[#0F1113] border border-[#272A2E] space-y-1.5">
            <p className="text-[11px] font-semibold text-[#A1A1AA]">Password must contain:</p>
            <ul className="space-y-1">
              {requirementItems.map((item) => (
                <li
                  key={item.key}
                  className={`flex items-center gap-2 text-xs transition-colors ${
                    item.met ? 'text-[#4ADE80]' : 'text-[#858B92]'
                  }`}
                >
                  {item.met ? (
                    <CheckCircle2 className="w-3.5 h-3.5 text-[#4ADE80] shrink-0" />
                  ) : (
                    <Circle className="w-3.5 h-3.5 text-[#52525B] shrink-0" />
                  )}
                  <span>{item.label}</span>
                </li>
              ))}
            </ul>
          </div>
        </div>

        <PasswordInput
          id="cp-confirm-password"
          label="Confirm New Password"
          placeholder="Re-enter new password"
          value={confirmPassword}
          onChange={(e) => {
            setConfirmPassword(e.target.value);
            if (error) setError(null);
          }}
          autoComplete="new-password"
          error={mismatchError ? 'New password and confirmation do not match.' : undefined}
          required
        />

        <div className="flex items-center justify-end gap-2.5 pt-3 border-t border-[#232629]">
          <Button
            type="button"
            variant="outline"
            size="sm"
            onClick={handleClose}
            disabled={submitting}
          >
            Cancel
          </Button>
          <Button
            type="submit"
            variant="primary"
            size="sm"
            icon={<Lock className="w-3.5 h-3.5" />}
            isLoading={submitting}
            disabled={!canSubmit}
          >
            {submitting ? 'Updating...' : 'Update Password'}
          </Button>
        </div>
      </form>
    </Modal>
  );
};
