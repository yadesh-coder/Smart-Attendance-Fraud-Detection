import React, { useState, useEffect } from 'react';
import { Outlet, NavLink } from 'react-router-dom';
import { LayoutDashboard, Radio, CalendarCheck, UserCircle } from 'lucide-react';
import { Sidebar } from './Sidebar';
import { Header } from './Header';
import { ToastContainer } from '../common/Toast';
import { PageTransition } from '../common/PageTransition';
import { useAuth } from '../../context/AuthContext';

const SIDEBAR_COLLAPSED_KEY = 'smart_attendance_sidebar_collapsed';

export const DashboardLayout = () => {
  const { user } = useAuth();
  const isStudent = user?.role === 'STUDENT';

  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [sidebarCollapsed, setSidebarCollapsed] = useState(() => {
    try {
      return localStorage.getItem(SIDEBAR_COLLAPSED_KEY) === 'true';
    } catch {
      return false;
    }
  });
  const [isDesktop, setIsDesktop] = useState(() =>
    typeof window !== 'undefined' ? window.innerWidth >= 1024 : true
  );

  useEffect(() => {
    try {
      localStorage.setItem(SIDEBAR_COLLAPSED_KEY, String(sidebarCollapsed));
    } catch {
      // Ignore storage write errors in restricted environments
    }
  }, [sidebarCollapsed]);

  useEffect(() => {
    const handleResize = () => {
      const desktop = window.innerWidth >= 1024;
      setIsDesktop(desktop);
      if (desktop) {
        setSidebarOpen(false);
      }
    };
    window.addEventListener('resize', handleResize);
    return () => window.removeEventListener('resize', handleResize);
  }, []);

  const handleToggleSidebar = () => {
    if (window.innerWidth >= 1024) {
      setSidebarCollapsed((prev) => !prev);
    } else {
      setSidebarOpen((prev) => !prev);
    }
  };

  const studentBottomNav = [
    { label: 'Home', path: '/student/dashboard', icon: <LayoutDashboard className="w-4 h-4" /> },
    { label: 'Live', path: '/student/live-sessions', icon: <Radio className="w-4 h-4" /> },
    { label: 'History', path: '/student/attendance', icon: <CalendarCheck className="w-4 h-4" /> },
    { label: 'Profile', path: '/student/profile', icon: <UserCircle className="w-4 h-4" /> },
  ];

  return (
    <div className="min-h-screen bg-[#0B0D0E] text-[#F5F5F5] flex overflow-x-hidden">
      <Sidebar
        isOpen={sidebarOpen}
        isCollapsed={sidebarCollapsed}
        onClose={() => setSidebarOpen(false)}
        onToggleSidebar={handleToggleSidebar}
      />

      <div
        className={`flex-1 flex flex-col min-w-0 transition-[padding] duration-200 ease-out ${
          sidebarCollapsed ? 'lg:pl-[72px]' : 'lg:pl-[240px]'
        }`}
      >
        <Header
          onToggleSidebar={handleToggleSidebar}
          isSidebarExpanded={isDesktop ? !sidebarCollapsed : sidebarOpen}
        />

        {import.meta.env?.VITE_BACKEND_MODE === 'cloud_demo' && (
          <div className="border-b border-[#303236] bg-[#14170D] px-4 sm:px-6 lg:px-8 py-1.5 text-[11px] text-[#D4FF00] flex items-center justify-between gap-2">
            <span>Read-only cloud demo · Write, biometric, GPS &amp; ML actions are available during a live demonstration.</span>
          </div>
        )}

        <main
          className={`flex-1 p-4 sm:p-6 lg:p-8 max-w-7xl w-full mx-auto min-w-0 ${
            isStudent ? 'pb-24 lg:pb-8' : ''
          }`}
        >
          <PageTransition direction="top-right">
            <Outlet />
          </PageTransition>
        </main>
      </div>

      {/* Primary Student Bottom Navigation (Mobile only, 44px touch targets, safe-area aware) */}
      {isStudent && (
        <nav
          aria-label="Mobile student navigation"
          className="lg:hidden fixed bottom-0 left-0 right-0 z-30 bg-[#090B0C]/95 backdrop-blur-md border-t border-[#303236] safe-bottom"
        >
          <div className="grid grid-cols-4 h-16">
            {studentBottomNav.map((item) => (
              <NavLink
                key={item.path}
                to={item.path}
                className={({ isActive }) =>
                  `flex flex-col items-center justify-center gap-1 min-h-[44px] text-[11px] font-medium transition-colors ${
                    isActive ? 'text-[#D4FF00]' : 'text-[#858B92] hover:text-[#F5F5F5]'
                  }`
                }
              >
                {({ isActive }) => (
                  <>
                    <span
                      className={`relative px-2.5 py-1 rounded-lg transition-colors ${
                        isActive ? 'bg-[#191F09] text-[#D4FF00]' : ''
                      }`}
                    >
                      {isActive && (
                        <span
                          aria-hidden="true"
                          className="absolute -top-[7px] left-1/2 -translate-x-1/2 w-5 h-[2px] rounded-full bg-[#D4FF00]"
                        />
                      )}
                      {item.icon}
                    </span>
                    <span className="leading-none">{item.label}</span>
                  </>
                )}
              </NavLink>
            ))}
          </div>
        </nav>
      )}

      <ToastContainer />
    </div>
  );
};
