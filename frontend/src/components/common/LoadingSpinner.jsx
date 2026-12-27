import React from 'react';

export const LoadingSpinner = ({ label = 'Loading...', size = 'md', className = '' }) => {
  const sizes = {
    sm: 'w-4 h-4 border-2',
    md: 'w-6 h-6 border-2',
    lg: 'w-8 h-8 border-[3px]',
  };

  return (
    <div className={`flex flex-col items-center justify-center gap-3 ${className}`}>
      <div
        className={`${sizes[size] || sizes.md} rounded-full border-[#303236] border-t-[#D4FF00] animate-spin`}
        role="status"
        aria-label={label}
      />
      {label && <p className="text-xs font-medium text-[#858B92]">{label}</p>}
    </div>
  );
};
