import React from 'react';
import { CheckCircle2, XCircle, ShieldAlert, Clock, MinusCircle } from 'lucide-react';

export const VerificationStatus = ({ status = 'PENDING', size = 'sm' }) => {
  const normalized = String(status ?? 'PENDING').trim().toUpperCase();

  const getConfig = () => {
    switch (normalized) {
      case 'VERIFIED':
      case 'VALID':
      case 'QR_VALID':
      case 'FACE_MATCH':
      case 'DEVICE_VALID':
      case 'DEVICE_RECOGNIZED':
      case 'LOCATION_VALID':
        return {
          label: 'Verified',
          icon: CheckCircle2,
          className: 'bg-emerald-50 dark:bg-emerald-950/60 text-emerald-700 dark:text-emerald-300 border-emerald-200 dark:border-emerald-800',
        };
      case 'SUSPICIOUS':
      case 'NEW_DEVICE':
        return {
          label: 'Suspicious',
          icon: ShieldAlert,
          className: 'bg-amber-50 dark:bg-amber-950/60 text-amber-800 dark:text-amber-300 border-amber-200 dark:border-amber-800',
        };
      case 'FAILED':
      case 'REJECTED':
      case 'INVALID':
      case 'QR_INVALID':
      case 'QR_EXPIRED':
      case 'FACE_MISMATCH':
      case 'FACE_NOT_DETECTED':
      case 'NO_FACE_DETECTED':
      case 'MULTIPLE_FACES':
      case 'MULTIPLE_FACES_DETECTED':
      case 'FACE_INVALID':
      case 'INVALID_FACE_FRAME':
      case 'NOT_ENROLLED':
      case 'FACE_ENROLLMENT_REQUIRED':
      case 'DEVICE_MISMATCH':
      case 'OUT_OF_BOUNDS':
      case 'LOCATION_OUT_OF_BOUNDS':
      case 'LOCATION_OUTSIDE_RADIUS':
      case 'LOCATION_INVALID':
      case 'LOCATION_STALE':
      case 'LOCATION_UNCERTAIN':
      case 'SESSION_LOCATION_UNAVAILABLE':
      case 'LOCATION_SPOOFED':
        return {
          label: 'Failed',
          icon: XCircle,
          className: 'bg-red-50 dark:bg-red-950/60 text-red-800 dark:text-red-300 border-red-200 dark:border-red-800',
        };
      case 'SERVICE_UNAVAILABLE':
        return {
          label: 'Unavailable',
          icon: Clock,
          className: 'bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-300 border-slate-200 dark:border-slate-700',
        };
      case 'NOT_ATTEMPTED':
      case 'ABSENT':
        return {
          label: 'Not Attempted',
          icon: MinusCircle,
          className: 'bg-slate-100 dark:bg-slate-800/80 text-slate-500 dark:text-slate-400 border-slate-200 dark:border-slate-700',
        };
      case 'PENDING':
      case 'NOT_AVAILABLE':
      default:
        return {
          label: 'Pending',
          icon: Clock,
          className: 'bg-slate-100 dark:bg-slate-800 text-slate-600 dark:text-slate-300 border-slate-200 dark:border-slate-700',
        };
    }
  };

  const config = getConfig();
  const Icon = config.icon;
  const sizeClasses = size === 'sm' ? 'px-2 py-0.5 text-[11px]' : 'px-2.5 py-1 text-xs';

  return (
    <span
      className={`inline-flex items-center space-x-1 font-semibold rounded border ${sizeClasses} ${config.className}`}
      aria-label={`Verification Status: ${config.label}`}
    >
      <Icon className={size === 'sm' ? 'w-3 h-3' : 'w-3.5 h-3.5'} aria-hidden="true" />
      <span>{config.label}</span>
    </span>
  );
};
