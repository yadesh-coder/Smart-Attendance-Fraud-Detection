import React from 'react';

export const FormInput = React.forwardRef(
  ({ label, error, helperText, leftIcon, className = '', id, ...props }, ref) => {
    const inputId = id || props.name;

    return (
      <div className="w-full space-y-1.5">
        {label && (
          <label htmlFor={inputId} className="block text-xs font-medium text-[#A1A1AA]">
            {label}
          </label>
        )}
        <div className="relative">
          {leftIcon && (
            <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-[#858B92]">
              {leftIcon}
            </div>
          )}
          <input
            id={inputId}
            ref={ref}
            className={`w-full text-sm rounded-[10px] border bg-[#111315] text-[#F5F5F5] placeholder-[#6B7077] focus:outline-none focus:ring-2 transition-all duration-150 min-h-[44px] ${
              leftIcon ? 'pl-10' : 'pl-3.5'
            } pr-3.5 py-2.5 ${
              error
                ? 'border-[#F87171]/60 focus:ring-[#F87171]/20 focus:border-[#F87171]'
                : 'border-[#303236] hover:border-[#42464B] focus:ring-[#D4FF00]/20 focus:border-[#D4FF00]'
            } ${className}`}
            {...props}
          />
        </div>
        {error ? (
          <p className="text-xs text-[#F87171] font-medium">{error}</p>
        ) : helperText ? (
          <p className="text-xs text-[#858B92]">{helperText}</p>
        ) : null}
      </div>
    );
  }
);

FormInput.displayName = 'FormInput';
