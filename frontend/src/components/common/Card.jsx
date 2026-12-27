import React from 'react';

export const Card = ({ children, className = '', title, subtitle, action, padding = true }) => {
  return (
    <div
      className={`bg-[#14171A] border border-[#272A2E] rounded-2xl transition-colors ${
        padding ? 'p-5' : ''
      } ${className}`}
    >
      {(title || action) && (
        <div
          className={`flex items-center justify-between gap-3 pb-4 mb-4 border-b border-[#25282B] ${
            padding ? '' : 'px-5 pt-5'
          }`}
        >
          <div className="min-w-0">
            {title && (
              <h3 className="font-display text-[15px] font-semibold text-[#F5F5F5] tracking-tight truncate">
                {title}
              </h3>
            )}
            {subtitle && (
              <p className="text-xs text-[#858B92] mt-0.5">{subtitle}</p>
            )}
          </div>
          {action && <div className="shrink-0">{action}</div>}
        </div>
      )}
      {children}
    </div>
  );
};
