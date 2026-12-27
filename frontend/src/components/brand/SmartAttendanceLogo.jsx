import React from 'react';

/**
 * Original minimal geometric Smart Attendance logo:
 * two offset angular bars forming a clean S-silhouette in neon lime.
 */
export const SmartAttendanceLogo = ({ size = 32, className = '' }) => (
  <svg
    width={size}
    height={size}
    viewBox="0 0 36 36"
    fill="none"
    xmlns="http://www.w3.org/2000/svg"
    aria-hidden="true"
    className={`shrink-0 ${className}`}
  >
    <rect x="0.5" y="0.5" width="35" height="35" rx="9.5" fill="#17191B" stroke="#303236" />
    <path
      d="M10 12C10 10.067 11.567 8.5 13.5 8.5H24.5C25.328 8.5 26 9.172 26 10V13.5C26 14.328 25.328 15 24.5 15H15.75C14.784 15 14 15.784 14 16.75V17.5H10V12Z"
      fill="#D4FF00"
    />
    <path
      d="M26 24C26 25.933 24.433 27.5 22.5 27.5H11.5C10.672 27.5 10 26.828 10 26V22.5C10 21.672 10.672 21 11.5 21H20.25C21.216 21 22 20.216 22 19.25V18.5H26V24Z"
      fill="#D4FF00"
      fillOpacity="0.68"
    />
  </svg>
);
