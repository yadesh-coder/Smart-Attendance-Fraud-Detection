import React from 'react';

export const Button = ({
  children,
  variant = 'primary',
  size = 'md',
  isLoading = false,
  icon,
  className = '',
  disabled,
  ...props
}) => {
  const baseStyles =
    'inline-flex items-center justify-center font-semibold transition-all duration-150 rounded-[10px] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#D4FF00] disabled:opacity-45 disabled:cursor-not-allowed select-none cursor-pointer';

  const sizeStyles = {
    sm: 'px-3 py-1.5 text-xs gap-1.5 min-h-[34px]',
    md: 'px-4 py-2 text-[13px] gap-2 min-h-[40px]',
    lg: 'px-5 py-2.5 text-sm gap-2 min-h-[44px]',
  };

  const variantStyles = {
    primary: 'bg-[#D4FF00] hover:bg-[#C1EB00] text-[#0B0D0E] font-semibold active:scale-[0.98]',
    secondary: 'bg-[#1D2022] hover:bg-[#25282B] text-[#F5F5F5] border border-[#303236] active:scale-[0.98]',
    outline: 'bg-[#17191B] border border-[#303236] hover:bg-[#25282B] hover:border-[#42464B] text-[#F5F5F5] active:scale-[0.98]',
    danger: 'bg-[#F87171]/15 hover:bg-[#F87171]/25 text-[#F87171] border border-[#F87171]/35 active:scale-[0.98]',
    ghost: 'bg-transparent hover:bg-[#1D2022] text-[#A1A1AA] hover:text-[#F5F5F5] active:scale-[0.98]',
  };

  return (
    <button
      className={`${baseStyles} ${sizeStyles[size]} ${variantStyles[variant] || variantStyles.primary} ${className}`}
      disabled={disabled || isLoading}
      {...props}
    >
      {isLoading ? (
        <svg className="animate-spin h-4 w-4 shrink-0" fill="none" viewBox="0 0 24 24">
          <circle className="opacity-25" cx="12" cy="12" r="10" stroke="currentColor" strokeWidth="4" />
          <path className="opacity-75" fill="currentColor" d="M4 12a8 8 0 018-8V0C5.373 0 0 5.373 0 12h4zm2 5.291A7.962 7.962 0 014 12H0c0 3.042 1.135 5.824 3 7.938l3-2.647z" />
        </svg>
      ) : icon ? (
        <span className="shrink-0">{icon}</span>
      ) : null}
      <span>{children}</span>
    </button>
  );
};
