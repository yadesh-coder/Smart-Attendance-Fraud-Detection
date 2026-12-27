import React, { useState } from 'react';
import { Eye, EyeOff, Lock } from 'lucide-react';

export const PasswordInput = React.forwardRef(
  ({ label = 'Password', error, helperText, className = '', id, ...props }, ref) => {
    const [showPassword, setShowPassword] = useState(false);
    const inputId = id || 'password';

    return (
      <div className="w-full space-y-1.5">
        {label && (
          <label htmlFor={inputId} className="block text-xs font-medium text-[#A1A1AA]">
            {label}
          </label>
        )}
        <div className="relative">
          <div className="absolute inset-y-0 left-0 pl-3.5 flex items-center pointer-events-none text-[#858B92]">
            <Lock className="w-4 h-4" />
          </div>
          <input
            id={inputId}
            ref={ref}
            type={showPassword ? 'text' : 'password'}
            className={`w-full text-sm rounded-[10px] border bg-[#111315] text-[#F5F5F5] placeholder-[#6B7077] focus:outline-none focus:ring-2 transition-all duration-150 pl-10 pr-11 py-2.5 min-h-[44px] ${
              error
                ? 'border-[#F87171]/60 focus:ring-[#F87171]/20 focus:border-[#F87171]'
                : 'border-[#303236] hover:border-[#42464B] focus:ring-[#D4FF00]/20 focus:border-[#D4FF00]'
            } ${className}`}
            {...props}
          />
          <button
            type="button"
            onClick={() => setShowPassword(!showPassword)}
            className="absolute inset-y-0 right-0 pr-3 flex items-center text-[#858B92] hover:text-[#F5F5F5] transition-colors cursor-pointer"
            aria-label={showPassword ? 'Hide password' : 'Show password'}
            title={showPassword ? 'Hide password' : 'Show password'}
          >
            {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
          </button>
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

PasswordInput.displayName = 'PasswordInput';
