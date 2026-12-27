import React from 'react';
import { ShieldCheck, ShieldAlert, AlertTriangle, XCircle, Clock } from 'lucide-react';

export const FraudStatusBadge = ({ status = 'PENDING', size = 'sm' }) => {
  const normalized = String(status ?? 'PENDING').trim().toUpperCase();

  const getBadgeConfig = () => {
    switch (normalized) {
      case 'SAFE':
      case 'PRESENT':
        return {
          label: normalized === 'SAFE' ? 'Safe' : 'Present',
          icon: ShieldCheck,
          className: 'bg-[#4ADE80]/12 text-[#4ADE80] border-[#4ADE80]/30',
        };
      case 'SUSPICIOUS':
        return {
          label: 'Suspicious',
          icon: ShieldAlert,
          className: 'bg-[#F59E0B]/12 text-[#F59E0B] border-[#F59E0B]/30',
        };
      case 'HIGH_RISK':
        return {
          label: 'High Risk',
          icon: AlertTriangle,
          className: 'bg-[#F87171]/15 text-[#F87171] border-[#F87171]/40',
        };
      case 'REJECTED':
      case 'FAILED':
        return {
          label: normalized === 'REJECTED' ? 'Rejected' : 'Failed',
          icon: XCircle,
          className: 'bg-[#F87171]/15 text-[#F87171] border-[#F87171]/40',
        };
      case 'ABSENT':
        return {
          label: 'Absent',
          icon: XCircle,
          className: 'bg-[#F87171]/10 text-[#F87171]/90 border-[#F87171]/25',
        };
      case 'PENDING':
      case 'PENDING_REVIEW':
      case '':
        return {
          label: 'Pending Review',
          icon: Clock,
          className: 'bg-[#1D2022] text-[#A1A1AA] border-[#303236]',
        };
      default:
        return {
          label: normalized.replace(/_/g, ' '),
          icon: Clock,
          className: 'bg-[#1D2022] text-[#A1A1AA] border-[#303236]',
        };
    }
  };

  const config = getBadgeConfig();
  const Icon = config.icon;
  const sizeClasses = size === 'sm' ? 'px-2 py-0.5 text-[11px]' : 'px-2.5 py-1 text-xs';

  return (
    <span
      className={`inline-flex items-center gap-1 font-semibold rounded-md border tracking-tight whitespace-nowrap ${sizeClasses} ${config.className}`}
      aria-label={`Fraud status: ${config.label}`}
    >
      <Icon className={size === 'sm' ? 'w-3 h-3' : 'w-3.5 h-3.5'} aria-hidden="true" />
      <span>{config.label}</span>
    </span>
  );
};
