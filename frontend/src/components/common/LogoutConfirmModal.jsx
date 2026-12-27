import React, { useEffect, useRef } from 'react';
import { LogOut } from 'lucide-react';
import { Button } from './Button';

/**
 * Reusable accessible logout confirmation modal matching the black & electric-lime theme.
 * Used exclusively for manual logout actions — never for automatic expiry or forced logout.
 */
export const LogoutConfirmModal = ({
  isOpen,
  isLoggingOut = false,
  onCancel,
  onConfirm,
}) => {
  const cancelBtnRef = useRef(null);
  const dialogRef = useRef(null);

  useEffect(() => {
    if (!isOpen) return undefined;

    // Focus Cancel by default for safety and keyboard accessibility
    const timer = setTimeout(() => {
      cancelBtnRef.current?.focus();
    }, 0);

    const handleKeyDown = (e) => {
      if (e.key === 'Escape' && !isLoggingOut) {
        e.preventDefault();
        onCancel?.();
        return;
      }
      if (e.key === 'Tab' && dialogRef.current) {
        const focusables = dialogRef.current.querySelectorAll(
          'button:not([disabled]), [tabindex]:not([tabindex="-1"])'
        );
        if (focusables.length === 0) return;
        const first = focusables[0];
        const last = focusables[focusables.length - 1];
        if (e.shiftKey && document.activeElement === first) {
          e.preventDefault();
          last.focus();
        } else if (!e.shiftKey && document.activeElement === last) {
          e.preventDefault();
          first.focus();
        }
      }
    };

    window.addEventListener('keydown', handleKeyDown);
    return () => {
      clearTimeout(timer);
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [isOpen, isLoggingOut, onCancel]);

  if (!isOpen) return null;

  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/75 backdrop-blur-[2px]"
      onClick={() => {
        if (!isLoggingOut) onCancel?.();
      }}
    >
      <div
        ref={dialogRef}
        role="dialog"
        aria-modal="true"
        aria-labelledby="logout-modal-title"
        aria-describedby="logout-modal-desc"
        className="w-full max-w-sm rounded-2xl bg-[#14171A] border border-[#2A2E33] p-6 space-y-5"
        onClick={(e) => e.stopPropagation()}
      >
        <div className="flex items-start gap-3.5">
          <div className="w-10 h-10 rounded-xl bg-[#F87171]/12 border border-[#F87171]/25 text-[#F87171] flex items-center justify-center shrink-0">
            <LogOut className="w-5 h-5" />
          </div>
          <div className="space-y-1 min-w-0">
            <h2
              id="logout-modal-title"
              className="font-display text-base font-semibold text-[#F5F5F5]"
            >
              Confirm Logout
            </h2>
            <p id="logout-modal-desc" className="text-[13px] text-[#A1A1AA] leading-relaxed">
              Are you sure you want to log out of your account?
            </p>
          </div>
        </div>

        <div className="flex items-center justify-end gap-2.5 pt-2 border-t border-[#232629]">
          <Button
            ref={cancelBtnRef}
            type="button"
            variant="secondary"
            size="sm"
            disabled={isLoggingOut}
            onClick={onCancel}
            className="min-w-[84px]"
          >
            Cancel
          </Button>
          <Button
            type="button"
            variant="danger"
            size="sm"
            isLoading={isLoggingOut}
            disabled={isLoggingOut}
            icon={<LogOut className="w-3.5 h-3.5" />}
            onClick={onConfirm}
            className="min-w-[96px]"
          >
            Logout
          </Button>
        </div>
      </div>
    </div>
  );
};
