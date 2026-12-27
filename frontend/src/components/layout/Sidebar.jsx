import React, { useState, useEffect } from 'react';
import { NavLink, useNavigate } from 'react-router-dom';
import {
  LayoutDashboard,
  Users,
  GraduationCap,
  BookOpen,
  ShieldAlert,
  Settings,
  UserCircle,
  Radio,
  BarChart3,
  CalendarCheck,
  Building2,
  FileText,
  Camera,
  Smartphone,
  PanelLeftClose,
  PanelLeftOpen,
  LogOut,
  X,
} from 'lucide-react';
import { useAuth } from '../../context/AuthContext';
import { SmartAttendanceLogo } from '../brand/SmartAttendanceLogo';
import { LogoutConfirmModal } from '../common/LogoutConfirmModal';

export const Sidebar = ({ isOpen, isCollapsed = false, onClose, onToggleSidebar }) => {
  const { user, logout } = useAuth();
  const navigate = useNavigate();
  const role = user?.role || 'STUDENT';
  const [hoveredTooltip, setHoveredTooltip] = useState(null);
  const [showLogoutModal, setShowLogoutModal] = useState(false);
  const [isLoggingOut, setIsLoggingOut] = useState(false);

  const handleConfirmLogout = async () => {
    if (isLoggingOut) return;
    setIsLoggingOut(true);
    try {
      await logout(navigate);
    } finally {
      setIsLoggingOut(false);
      setShowLogoutModal(false);
    }
  };

  useEffect(() => {
    if (!isOpen) return undefined;
    const handleKeyDown = (e) => {
      if (e.key === 'Escape') onClose?.();
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  useEffect(() => {
    if (!isCollapsed) setHoveredTooltip(null);
  }, [isCollapsed]);

  const adminSections = [
    {
      heading: 'Overview',
      items: [
        { label: 'Dashboard', path: '/admin/dashboard', icon: LayoutDashboard },
      ],
    },
    {
      heading: 'Management',
      items: [
        { label: 'Faculty', path: '/admin/faculty', icon: Users },
        { label: 'Students', path: '/admin/students', icon: GraduationCap },
        { label: 'Subjects', path: '/admin/subjects', icon: BookOpen },
        { label: 'Departments', path: '/admin/departments', icon: Building2 },
      ],
    },
    {
      heading: 'Monitoring',
      items: [
        { label: 'Fraud Detection', path: '/admin/fraud', icon: ShieldAlert },
      ],
    },
    {
      heading: 'System',
      items: [
        { label: 'Settings', path: '/admin/settings', icon: Settings },
        { label: 'Profile', path: '/admin/profile', icon: UserCircle },
      ],
    },
  ];

  const facultySections = [
    {
      heading: 'Overview',
      items: [
        { label: 'Dashboard', path: '/faculty/dashboard', icon: LayoutDashboard },
      ],
    },
    {
      heading: 'Teaching',
      items: [
        { label: 'My Subjects', path: '/faculty/subjects', icon: BookOpen },
        { label: 'Attendance Sessions', path: '/faculty/sessions', icon: Radio },
        { label: 'Attendance History', path: '/faculty/reports', icon: FileText },
        { label: 'Students', path: '/faculty/students', icon: GraduationCap },
      ],
    },
    {
      heading: 'Monitoring',
      items: [
        { label: 'Fraud Detection', path: '/faculty/fraud-alerts', icon: ShieldAlert },
        { label: 'Reports', path: '/faculty/analytics', icon: BarChart3 },
      ],
    },
    {
      heading: 'Account',
      items: [
        { label: 'Profile', path: '/faculty/profile', icon: UserCircle },
      ],
    },
  ];

  const studentSections = [
    {
      heading: 'Overview',
      items: [
        { label: 'Dashboard', path: '/student/dashboard', icon: LayoutDashboard },
      ],
    },
    {
      heading: 'Attendance',
      items: [
        { label: 'My Attendance', path: '/student/live-sessions', icon: Radio },
        { label: 'Attendance History', path: '/student/attendance', icon: CalendarCheck },
      ],
    },
    {
      heading: 'Security',
      items: [
        { label: 'Face Enrollment', path: '/student/first-time-setup', icon: Camera },
        { label: 'Device Verification', path: '/student/verification/device', icon: Smartphone },
      ],
    },
    {
      heading: 'Account',
      items: [
        { label: 'Profile', path: '/student/profile', icon: UserCircle },
      ],
    },
  ];

  const sections =
    role === 'ADMIN' ? adminSections : role === 'FACULTY' ? facultySections : studentSections;
  const roleLabel = role === 'ADMIN' ? 'Admin' : role === 'FACULTY' ? 'Faculty' : 'Student';
  const profilePath =
    role === 'ADMIN' ? '/admin/profile' : role === 'FACULTY' ? '/faculty/profile' : '/student/profile';

  const initials = (user?.name || 'U')
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p[0]?.toUpperCase())
    .join('');

  const handleNavMouseEnter = (e, label) => {
    if (!isCollapsed || window.innerWidth < 1024) return;
    const rect = e.currentTarget.getBoundingClientRect();
    setHoveredTooltip({
      label,
      top: rect.top + rect.height / 2,
      left: rect.right + 12,
    });
  };

  return (
    <>
      {/* Mobile Backdrop */}
      <div
        onClick={onClose}
        aria-hidden="true"
        className={`fixed inset-0 z-40 bg-black/75 lg:hidden backdrop-blur-[2px] transition-opacity duration-200 ${
          isOpen ? 'opacity-100 pointer-events-auto' : 'opacity-0 pointer-events-none'
        }`}
      />

      <aside
        data-collapsed={isCollapsed ? 'true' : 'false'}
        className={`fixed top-0 left-0 z-40 h-full w-[240px] ${
          isCollapsed ? 'lg:w-[72px]' : 'lg:w-[240px]'
        } bg-[#090B0C] border-r border-[#1F2225] text-[#A1A1AA] flex flex-col transition-[width,transform] duration-200 ease-out lg:translate-x-0 ${
          isOpen ? 'translate-x-0' : '-translate-x-full'
        }`}
      >
        {/* Compact Brand Header + Single Collapse Control */}
        <div
          className={`flex items-center h-16 px-4 border-b border-[#1F2225] shrink-0 ${
            isCollapsed ? 'lg:justify-center lg:px-0' : 'justify-between gap-2'
          }`}
        >
          <div className={`flex items-center gap-2.5 min-w-0 ${isCollapsed ? 'lg:hidden' : ''}`}>
            <SmartAttendanceLogo size={28} />
            <span className="font-display text-[13px] font-bold text-[#F5F5F5] tracking-tight truncate">
              SMART ATTENDANCE
            </span>
          </div>

          {isCollapsed && (
            <button
              type="button"
              onClick={onToggleSidebar}
              onMouseEnter={(e) => handleNavMouseEnter(e, 'Expand Sidebar')}
              onMouseLeave={() => setHoveredTooltip(null)}
              className="hidden lg:flex items-center justify-center w-10 h-10 rounded-xl hover:bg-[#1A1D20] transition-colors cursor-pointer"
              aria-label="Expand Sidebar"
              aria-expanded={false}
              title="Expand Sidebar"
            >
              <PanelLeftOpen className="w-[18px] h-[18px] text-[#A1A1AA] hover:text-[#F5F5F5]" />
            </button>
          )}

          {!isCollapsed && (
            <button
              type="button"
              onClick={onToggleSidebar}
              className="hidden lg:flex items-center justify-center w-8 h-8 rounded-lg text-[#71717A] hover:text-[#F5F5F5] hover:bg-[#1A1D20] transition-colors cursor-pointer shrink-0"
              aria-label="Collapse Sidebar"
              aria-expanded={true}
              title="Collapse Sidebar"
            >
              <PanelLeftClose className="w-4 h-4" />
            </button>
          )}

          <button
            type="button"
            onClick={onClose}
            className="p-1.5 rounded-lg text-[#858B92] hover:text-[#F5F5F5] hover:bg-[#1D2022] lg:hidden min-h-[36px] min-w-[36px] flex items-center justify-center"
            aria-label="Close Sidebar"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Grouped Navigation Menu */}
        <nav
          aria-label="Main navigation"
          className={`flex-1 py-4 overflow-y-auto overflow-x-hidden ${
            isCollapsed ? 'px-3 lg:px-0 space-y-3' : 'px-3 space-y-5'
          }`}
        >
          {sections.map((section, sIdx) => (
            <div key={section.heading} className="space-y-1">
              {/* Uppercase section heading (expanded) or subtle divider (collapsed) */}
              {!isCollapsed ? (
                <p className="px-3 pb-1 text-[10px] font-semibold uppercase tracking-[0.14em] text-[#5E636A]">
                  {section.heading}
                </p>
              ) : (
                <>
                  <p className="lg:hidden px-3 pb-1 text-[10px] font-semibold uppercase tracking-[0.14em] text-[#5E636A]">
                    {section.heading}
                  </p>
                  {sIdx > 0 && (
                    <div className="hidden lg:block w-6 h-px bg-[#232629] mx-auto mb-2" />
                  )}
                </>
              )}

              {section.items.map((item) => {
                const Icon = item.icon;
                return (
                  <NavLink
                    key={item.path}
                    to={item.path}
                    onClick={() => {
                      setHoveredTooltip(null);
                      onClose?.();
                    }}
                    onMouseEnter={(e) => handleNavMouseEnter(e, item.label)}
                    onMouseLeave={() => setHoveredTooltip(null)}
                    title={isCollapsed ? item.label : undefined}
                    aria-label={item.label}
                    className={({ isActive }) =>
                      `relative group flex items-center gap-3 px-3 py-2 rounded-lg text-[13px] transition-colors duration-150 min-h-[38px] ${
                        isCollapsed
                          ? 'lg:w-11 lg:h-10 lg:mx-auto lg:p-0 lg:justify-center lg:gap-0'
                          : ''
                      } ${
                        isActive
                          ? 'bg-[#191F09] text-[#D4FF00] font-medium'
                          : 'text-[#8E939A] hover:text-[#F5F5F5] hover:bg-[#14171A] font-normal'
                      }`
                    }
                  >
                    {({ isActive }) => (
                      <>
                        {isActive && (
                          <span
                            aria-hidden="true"
                            className="absolute left-0 top-1.5 bottom-1.5 w-[3px] rounded-r bg-[#D4FF00]"
                          />
                        )}
                        <Icon
                          className={`w-[17px] h-[17px] shrink-0 transition-colors ${
                            isActive ? 'text-[#D4FF00]' : 'text-[#6E737B] group-hover:text-[#D4D4D8]'
                          }`}
                        />
                        <span className={`truncate ${isCollapsed ? 'lg:hidden' : ''}`}>
                          {item.label}
                        </span>
                      </>
                    )}
                  </NavLink>
                );
              })}
            </div>
          ))}
        </nav>

        {/* Single Bottom User Profile + Single Logout Control */}
        <div
          className={`p-3 border-t border-[#1F2225] shrink-0 space-y-1.5 ${
            isCollapsed ? 'lg:px-0 lg:flex lg:flex-col lg:items-center' : ''
          }`}
        >
          <button
            type="button"
            onClick={() => {
              onClose?.();
              navigate(profilePath);
            }}
            onMouseEnter={(e) =>
              handleNavMouseEnter(e, `${user?.name || 'User'} · ${roleLabel}`)
            }
            onMouseLeave={() => setHoveredTooltip(null)}
            title={isCollapsed ? `${user?.name || 'User'} (${roleLabel})` : 'Open profile'}
            className={`w-full flex items-center gap-2.5 px-2.5 py-2 rounded-lg hover:bg-[#14171A] transition-colors cursor-pointer text-left ${
              isCollapsed ? 'lg:w-10 lg:h-10 lg:p-0 lg:justify-center lg:gap-0' : ''
            }`}
          >
            <div className="w-8 h-8 rounded-full bg-[#191F09] border border-[#D4FF00]/25 flex items-center justify-center text-[11px] font-bold text-[#D4FF00] uppercase shrink-0">
              {initials || 'U'}
            </div>
            <div className={`min-w-0 flex-1 leading-tight ${isCollapsed ? 'lg:hidden' : ''}`}>
              <p className="text-[12.5px] font-semibold text-[#F5F5F5] truncate">
                {user?.name || 'User'}
              </p>
              <p className="text-[11px] text-[#7A8087] truncate mt-0.5">{roleLabel}</p>
            </div>
          </button>

          <button
            type="button"
            onClick={() => {
              setHoveredTooltip(null);
              setShowLogoutModal(true);
            }}
            onMouseEnter={(e) => handleNavMouseEnter(e, 'Logout')}
            onMouseLeave={() => setHoveredTooltip(null)}
            aria-label="Logout"
            title={isCollapsed ? 'Logout' : undefined}
            className={`w-full flex items-center gap-3 px-3 py-2 rounded-lg text-[12.5px] font-medium text-[#858B92] hover:text-[#F87171] hover:bg-[#1C1414] transition-colors cursor-pointer min-h-[38px] ${
              isCollapsed ? 'lg:w-10 lg:h-10 lg:p-0 lg:justify-center lg:gap-0' : ''
            }`}
          >
            <LogOut className="w-4 h-4 shrink-0" />
            <span className={isCollapsed ? 'lg:hidden' : ''}>Logout</span>
          </button>
        </div>
      </aside>

      {/* Desktop Collapsed Floating Tooltip */}
      {isCollapsed && hoveredTooltip && (
        <div
          role="tooltip"
          style={{ top: hoveredTooltip.top, left: hoveredTooltip.left }}
          className="hidden lg:block fixed z-50 -translate-y-1/2 px-2.5 py-1.5 rounded-lg bg-[#1D2022] text-[#F5F5F5] text-xs font-medium border border-[#303236] whitespace-nowrap pointer-events-none"
        >
          {hoveredTooltip.label}
        </div>
      )}

      {/* Accessible Manual Logout Confirmation Modal (never used for automatic expiry / forced logout) */}
      <LogoutConfirmModal
        isOpen={showLogoutModal}
        isLoggingOut={isLoggingOut}
        onCancel={() => {
          if (!isLoggingOut) setShowLogoutModal(false);
        }}
        onConfirm={handleConfirmLogout}
      />
    </>
  );
};
