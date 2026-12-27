import React from 'react';
import { Menu } from 'lucide-react';
import { SmartAttendanceLogo } from '../brand/SmartAttendanceLogo';

/**
 * Compact mobile-only header (hidden on desktop >= 1024px where the shared
 * sidebar holds branding, collapse toggle, single profile summary, and logout).
 */
export const Header = ({ onToggleSidebar, isSidebarExpanded = false }) => (
  <header className="lg:hidden sticky top-0 z-30 h-14 bg-[#0B0D0E]/95 backdrop-blur-md border-b border-[#1F2225] px-4 flex items-center justify-between gap-3">
    <div className="flex items-center gap-2.5 min-w-0">
      <button
        type="button"
        onClick={onToggleSidebar}
        className="p-2 -ml-1 rounded-lg text-[#A1A1AA] hover:text-[#F5F5F5] hover:bg-[#1A1D20] transition-colors cursor-pointer min-h-[42px] min-w-[42px] flex items-center justify-center"
        aria-label="Open navigation menu"
        aria-expanded={isSidebarExpanded}
      >
        <Menu className="w-5 h-5" />
      </button>

      <div className="flex items-center gap-2 min-w-0">
        <SmartAttendanceLogo size={24} />
        <span className="font-display text-[13px] font-bold text-[#F5F5F5] tracking-tight truncate">
          SMART ATTENDANCE
        </span>
      </div>
    </div>
  </header>
);
