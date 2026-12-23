import React, { useState, useEffect } from 'react';
import { NavLink } from 'react-router-dom';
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
  ShieldCheck,
  Building2,
  FileText,
  Camera,
  Smartphone,
  Menu,
  X,
} from 'lucide-react';
import { useAuth } from '../../context/AuthContext';

export const Sidebar = ({ isOpen, isCollapsed = false, onClose, onToggleSidebar }) => {
  const { user } = useAuth();
  const role = user?.role || 'STUDENT';
  const [hoveredTooltip, setHoveredTooltip] = useState(null);

  useEffect(() => {
    if (!isOpen) return undefined;
    const handleKeyDown = (e) => {
      if (e.key === 'Escape') {
        onClose?.();
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, onClose]);

  useEffect(() => {
    if (!isCollapsed) {
      setHoveredTooltip(null);
    }
  }, [isCollapsed]);

  const adminNavItems = [
    { label: 'Dashboard', path: '/admin/dashboard', icon: <LayoutDashboard className="w-4 h-4" /> },
    { label: 'Faculty Management', path: '/admin/faculty', icon: <Users className="w-4 h-4" /> },
    { label: 'Student Management', path: '/admin/students', icon: <GraduationCap className="w-4 h-4" /> },
    { label: 'Subject Management', path: '/admin/subjects', icon: <BookOpen className="w-4 h-4" /> },
    { label: 'Departments', path: '/admin/departments', icon: <Building2 className="w-4 h-4" /> },
    { label: 'Fraud Detection', path: '/admin/fraud', icon: <ShieldAlert className="w-4 h-4" /> },
    { label: 'Settings', path: '/admin/settings', icon: <Settings className="w-4 h-4" /> },
    { label: 'Profile', path: '/admin/profile', icon: <UserCircle className="w-4 h-4" /> },
  ];

  const facultyNavItems = [
    { label: 'Dashboard', path: '/faculty/dashboard', icon: <LayoutDashboard className="w-4 h-4" /> },
    { label: 'My Subjects', path: '/faculty/subjects', icon: <BookOpen className="w-4 h-4" /> },
    { label: 'Attendance Sessions', path: '/faculty/sessions', icon: <Radio className="w-4 h-4" /> },
    { label: 'Attendance History', path: '/faculty/reports', icon: <FileText className="w-4 h-4" /> },
    { label: 'Student Management', path: '/faculty/students', icon: <GraduationCap className="w-4 h-4" /> },
    { label: 'Fraud Detection', path: '/faculty/fraud-alerts', icon: <ShieldAlert className="w-4 h-4" /> },
    { label: 'Reports', path: '/faculty/analytics', icon: <BarChart3 className="w-4 h-4" /> },
    { label: 'Profile', path: '/faculty/profile', icon: <UserCircle className="w-4 h-4" /> },
  ];

  const studentNavItems = [
    { label: 'Dashboard', path: '/student/dashboard', icon: <LayoutDashboard className="w-4 h-4" /> },
    { label: 'My Attendance', path: '/student/live-sessions', icon: <Radio className="w-4 h-4" /> },
    { label: 'Face Enrollment', path: '/student/first-time-setup', icon: <Camera className="w-4 h-4" /> },
    { label: 'Attendance History', path: '/student/attendance', icon: <CalendarCheck className="w-4 h-4" /> },
    { label: 'Device Verification', path: '/student/verification/device', icon: <Smartphone className="w-4 h-4" /> },
    { label: 'Profile', path: '/student/profile', icon: <UserCircle className="w-4 h-4" /> },
  ];

  const getNavItemsByRole = (r) => {
    switch (r) {
      case 'ADMIN':
        return adminNavItems;
      case 'FACULTY':
        return facultyNavItems;
      case 'STUDENT':
      default:
        return studentNavItems;
    }
  };

  const navItems = getNavItemsByRole(role);
  const roleLabel = role === 'ADMIN' ? 'Admin' : role === 'FACULTY' ? 'Faculty' : 'Student';

  const handleNavMouseEnter = (e, label) => {
    if (!isCollapsed || window.innerWidth < 1024) return;
    const rect = e.currentTarget.getBoundingClientRect();
    setHoveredTooltip({
      label,
      top: rect.top + rect.height / 2,
      left: rect.right + 10,
    });
  };

  const handleNavMouseLeave = () => {
    setHoveredTooltip(null);
  };

  const handleNavClick = () => {
    setHoveredTooltip(null);
    onClose?.();
  };

  return (
    <>
      {/* Mobile Backdrop */}
      <div
        onClick={onClose}
        aria-hidden="true"
        className={`fixed inset-0 z-40 bg-slate-950/60 lg:hidden backdrop-blur-xs transition-opacity duration-300 ${
          isOpen ? 'opacity-100 pointer-events-auto' : 'opacity-0 pointer-events-none'
        }`}
      />

      <aside
        data-collapsed={isCollapsed ? 'true' : 'false'}
        className={`fixed top-0 left-0 z-40 h-full w-64 ${
          isCollapsed ? 'lg:w-[68px]' : 'lg:w-64'
        } bg-[#0F172A] border-r border-slate-800 text-slate-300 flex flex-col transition-[width,transform] duration-300 ease-in-out lg:translate-x-0 ${
          isOpen ? 'translate-x-0' : '-translate-x-full'
        }`}
      >
        {/* Brand Header */}
        <div
          className={`flex items-center justify-between h-16 px-5 border-b border-slate-800 transition-all duration-300 ${
            isCollapsed ? 'lg:justify-center lg:px-0' : ''
          }`}
        >
          <div className={`flex items-center space-x-2.5 ${isCollapsed ? 'lg:space-x-0' : ''}`}>
            <div className="p-2 rounded-lg bg-blue-600 text-white shadow-xs shrink-0">
              <ShieldCheck className="w-5 h-5" />
            </div>
            <div className={`overflow-hidden whitespace-nowrap ${isCollapsed ? 'lg:hidden' : ''}`}>
              <h2 className="text-sm font-bold text-white tracking-wide leading-tight">Smart Attendance</h2>
              <span className="text-[10px] text-blue-400 font-semibold tracking-wider uppercase">Fraud Guard</span>
            </div>
          </div>
          <button
            type="button"
            onClick={onClose}
            className="p-1 rounded-md text-slate-400 hover:text-white lg:hidden"
            aria-label="Close Sidebar"
          >
            <X className="w-5 h-5" />
          </button>
        </div>

        {/* Role & Sidebar Toggle Section */}
        <div
          className={`px-5 py-3 border-b border-slate-800/60 bg-slate-950/40 ${
            isCollapsed ? 'lg:px-2 lg:flex lg:justify-center' : ''
          }`}
          title={isCollapsed ? roleLabel : undefined}
        >
          <div className={`flex items-center justify-between text-xs ${isCollapsed ? 'lg:justify-center' : ''}`}>
            <span className={`text-slate-400 text-[11px] font-medium ${isCollapsed ? 'lg:hidden' : ''}`}>
              {roleLabel}
            </span>
            <button
              type="button"
              onClick={onToggleSidebar}
              className="p-1 rounded-md text-slate-400 hover:text-white hover:bg-slate-800/80 transition-colors cursor-pointer"
              aria-label="Toggle Sidebar"
              aria-expanded={!isCollapsed}
              title={isCollapsed ? 'Expand Sidebar' : 'Collapse Sidebar'}
            >
              <Menu className="w-4 h-4" />
            </button>
          </div>
        </div>

        {/* Navigation Menu */}
        <nav
          className={`flex-1 py-4 space-y-1 overflow-y-auto overflow-x-hidden ${
            isCollapsed ? 'px-3 lg:px-2' : 'px-3'
          }`}
        >
          {navItems.map((item) => (
            <NavLink
              key={item.label}
              to={item.path}
              onClick={handleNavClick}
              onMouseEnter={(e) => handleNavMouseEnter(e, item.label)}
              onMouseLeave={handleNavMouseLeave}
              title={isCollapsed ? item.label : undefined}
              aria-label={item.label}
              className={({ isActive }) =>
                `flex items-center space-x-3 px-3 py-2.5 rounded-lg text-xs font-medium transition-all ${
                  isCollapsed
                    ? 'lg:w-10 lg:h-10 lg:mx-auto lg:p-0 lg:justify-center lg:items-center lg:space-x-0'
                    : ''
                } ${
                  isActive
                    ? 'bg-blue-600 text-white font-semibold shadow-xs shadow-blue-600/30'
                    : 'text-slate-400 hover:text-slate-100 hover:bg-slate-800/60'
                }`
              }
            >
              <span className="shrink-0 flex items-center justify-center">{item.icon}</span>
              <span className={`truncate ${isCollapsed ? 'lg:hidden' : ''}`}>{item.label}</span>
            </NavLink>
          ))}
        </nav>

        {/* User Info Footer */}
        <div
          className={`p-4 border-t border-slate-800 bg-slate-950/50 ${
            isCollapsed ? 'lg:px-2 lg:flex lg:justify-center' : ''
          }`}
          title={isCollapsed ? `${user?.name || 'User'}${user?.email ? ` (${user.email})` : ''}` : undefined}
        >
          <div className={`flex items-center space-x-3 ${isCollapsed ? 'lg:space-x-0 lg:justify-center' : ''}`}>
            <div className="w-8 h-8 rounded-full bg-slate-700 flex items-center justify-center text-xs font-bold text-white uppercase shrink-0">
              {user?.name?.charAt(0) || 'U'}
            </div>
            <div className={`min-w-0 flex-1 ${isCollapsed ? 'lg:hidden' : ''}`}>
              <p className="text-xs font-semibold text-slate-200 truncate">{user?.name || 'User'}</p>
              <p className="text-[11px] text-slate-400 truncate">{user?.email || ''}</p>
            </div>
          </div>
        </div>
      </aside>

      {/* Desktop Collapsed Floating Tooltip */}
      {isCollapsed && hoveredTooltip && (
        <div
          role="tooltip"
          style={{ top: hoveredTooltip.top, left: hoveredTooltip.left }}
          className="hidden lg:block fixed z-50 -translate-y-1/2 px-2.5 py-1.5 rounded-md bg-slate-900 text-white text-xs font-medium border border-slate-700 shadow-lg whitespace-nowrap pointer-events-none"
        >
          {hoveredTooltip.label}
        </div>
      )}
    </>
  );
};
