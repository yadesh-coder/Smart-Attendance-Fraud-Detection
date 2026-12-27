import React from 'react';

export const RiskBadge = ({ riskLevel, size = 'sm' }) => {
  const sizeClasses = size === 'sm' ? 'px-2 py-0.5 text-[10px]' : 'px-2.5 py-1 text-xs';

  if (!riskLevel) {
    return (
      <span
        className={`inline-flex items-center font-medium rounded-md border bg-[#1D2022] text-[#858B92] border-[#303236] ${sizeClasses}`}
        aria-label="Risk Level: Not Available"
      >
        N/A
      </span>
    );
  }

  const normalized = String(riskLevel).toUpperCase();
  let cls = 'bg-[#1D2022] text-[#A1A1AA] border-[#303236]';
  if (normalized === 'HIGH' || normalized === 'CRITICAL') {
    cls = 'bg-[#F87171]/15 text-[#F87171] border-[#F87171]/40';
  } else if (normalized === 'MEDIUM') {
    cls = 'bg-[#F59E0B]/15 text-[#F59E0B] border-[#F59E0B]/35';
  } else if (normalized === 'LOW') {
    cls = 'bg-[#4ADE80]/12 text-[#4ADE80] border-[#4ADE80]/30';
  }

  const label = normalized.charAt(0) + normalized.slice(1).toLowerCase();

  return (
    <span
      className={`inline-flex items-center font-semibold rounded-md border uppercase tracking-wider whitespace-nowrap ${sizeClasses} ${cls}`}
      aria-label={`Risk Level: ${label}`}
    >
      {label}
    </span>
  );
};
