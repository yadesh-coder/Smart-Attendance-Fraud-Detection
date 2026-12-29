import React from 'react';

export const StatusBadge = ({ status, className = '' }) => {
  const s = String(status || 'UNKNOWN').toUpperCase();

  let styles = 'bg-[#1D2022] text-[#A1A1AA] border-[#303236]';
  let dot = null;
  let label = s.replace(/_/g, ' ');

  if (['LIVE', 'ACTIVE'].includes(s)) {
    styles = 'bg-[#D4FF00]/12 text-[#D4FF00] border-[#D4FF00]/35';
    dot = <span className="w-1.5 h-1.5 rounded-full bg-[#D4FF00] animate-pulse shrink-0" />;
  } else if (['PRESENT', 'VERIFIED', 'SAFE', 'COMPLETED', 'FACE_MATCH', 'DEVICE_RECOGNIZED', 'LOCATION_VALID', 'QR_VALID', 'RESOLVED'].includes(s)) {
    styles = 'bg-[#4ADE80]/12 text-[#4ADE80] border-[#4ADE80]/30';
  } else if (['SUSPICIOUS', 'WARNING', 'MEDIUM', 'PENDING_REVIEW', 'NEW_DEVICE', 'REVIEW', 'MISSED_REVIEW'].includes(s)) {
    styles = 'bg-[#F59E0B]/12 text-[#F59E0B] border-[#F59E0B]/30';
  } else if (['ABSENT'].includes(s)) {
    styles = 'bg-[#F87171]/10 text-[#F87171]/90 border-[#F87171]/25';
  } else if (['REJECTED', 'CRITICAL', 'HIGH', 'FAILED', 'FACE_MISMATCH', 'DEVICE_MISMATCH', 'LOCATION_OUTSIDE_RADIUS', 'FRAUD'].includes(s)) {
    styles = 'bg-[#F87171]/15 text-[#F87171] border-[#F87171]/40';
  } else if (['PENDING', 'SCHEDULED', 'CREATED', 'IN_PROGRESS'].includes(s)) {
    styles = 'bg-[#60A5FA]/12 text-[#60A5FA] border-[#60A5FA]/30';
  } else if (['CLOSED', 'EXPIRED', 'INACTIVE', 'CANCELLED'].includes(s)) {
    styles = 'bg-[#1D2022] text-[#858B92] border-[#303236]';
  } else if (['NOT_ATTEMPTED', 'NOT_AVAILABLE', 'UNAVAILABLE'].includes(s)) {
    styles = 'bg-[#1D2022] text-[#858B92] border-[#272A2E]';
  }

  return (
    <span
      className={`inline-flex items-center gap-1.5 px-2.5 py-0.5 rounded-md text-[11px] font-semibold tracking-wide border whitespace-nowrap ${styles} ${className}`}
    >
      {dot}
      <span>{label}</span>
    </span>
  );
};
