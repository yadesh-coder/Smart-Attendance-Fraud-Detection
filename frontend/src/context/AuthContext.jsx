import React, { createContext, useContext, useState, useEffect } from 'react';
import { authService } from '../services/authService';
import { BACKEND_MODE_STORAGE_KEY, getBackendMode } from '../utils/backendMode';
import { clearQueryCache, setCacheUserScope } from '../utils/queryCache';
import { releaseAllActiveSensors } from '../utils/mediaCleanup';

const AuthContext = createContext(undefined);

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(null);
  const [isLoading, setIsLoading] = useState(true);
  const [isLoggingOut, setIsLoggingOut] = useState(false);
  const [error, setError] = useState(null);

  useEffect(() => {
    let isMounted = true;
    let activeController = null;

    const initializeAuth = async () => {
      if (activeController) {
        activeController.abort();
      }
      const controller = new AbortController();
      activeController = controller;

      const currentMode = getBackendMode();
      const storedMode = localStorage.getItem(BACKEND_MODE_STORAGE_KEY);
      if (storedMode && storedMode !== currentMode) {
        // Prevent reusing tokens/users issued by a different backend mode (e.g. cloud_demo -> production).
        clearQueryCache();
        setCacheUserScope(null);
        localStorage.removeItem('smart_attendance_token');
        localStorage.removeItem('smart_attendance_user');
      }
      localStorage.setItem(BACKEND_MODE_STORAGE_KEY, currentMode);

      const token = localStorage.getItem('smart_attendance_token');
      if (!token || token.startsWith('demo-token-')) {
        localStorage.removeItem('smart_attendance_token');
        localStorage.removeItem('smart_attendance_user');
        if (isMounted) {
          setUser(null);
          setIsLoading(false);
        }
        return;
      }

      try {
        const verifiedUser = await authService.getCurrentUser({ signal: controller.signal });
        if (controller.signal.aborted || !isMounted) return;
        if (verifiedUser && verifiedUser.role) {
          setCacheUserScope(verifiedUser);
          setUser(verifiedUser);
          localStorage.setItem('smart_attendance_user', JSON.stringify(verifiedUser));
        } else {
          clearQueryCache();
          setCacheUserScope(null);
          localStorage.removeItem('smart_attendance_token');
          localStorage.removeItem('smart_attendance_user');
          setUser(null);
        }
      } catch (err) {
        if (err?.name === 'AbortError' || controller.signal.aborted || !isMounted) {
          return;
        }
        const errCode = String(err?.data?.code || '').toUpperCase();
        const isAccountDisabled = ['ACCOUNT_DISABLED', 'ACCOUNT_INACTIVE', 'USER_DISABLED', 'USER_INACTIVE'].includes(errCode);
        if (err?.status === 401 || (err?.status === 403 && isAccountDisabled)) {
          clearQueryCache();
          setCacheUserScope(null);
          localStorage.removeItem('smart_attendance_token');
          localStorage.removeItem('smart_attendance_user');
          setUser(null);
        } else if (err?.status === 403 && errCode === 'PASSWORD_CHANGE_REQUIRED') {
          try {
            const cached = localStorage.getItem('smart_attendance_user');
            if (cached) {
              const parsed = JSON.parse(cached);
              if (parsed && parsed.role) {
                setUser({ ...parsed, mustChangePassword: true });
                return;
              }
            }
          } catch {}
          setUser(null);
        } else {
          // Preserve valid session during transient backend restarts / network hiccups
          try {
            const cached = localStorage.getItem('smart_attendance_user');
            if (cached) {
              const parsed = JSON.parse(cached);
              if (parsed && parsed.role) {
                setUser(parsed);
                return;
              }
            }
          } catch {}
          setUser(null);
        }
      } finally {
        if (isMounted && !controller.signal.aborted) {
          setIsLoading(false);
        }
      }
    };

    initializeAuth();

    const handleStorageChange = (event) => {
      if (event.key === 'smart_attendance_token' || event.key === null) {
        initializeAuth();
      }
    };
    window.addEventListener('storage', handleStorageChange);

    return () => {
      isMounted = false;
      if (activeController) {
        activeController.abort();
      }
      window.removeEventListener('storage', handleStorageChange);
    };
  }, []);

  const logoutTimerRef = React.useRef(null);

  const login = async (credentials) => {
    if (logoutTimerRef.current) {
      clearTimeout(logoutTimerRef.current);
      logoutTimerRef.current = null;
    }
    setIsLoggingOut(false);
    setIsLoading(true);
    setError(null);
    try {
      const response = await authService.login(credentials);
      localStorage.setItem(BACKEND_MODE_STORAGE_KEY, getBackendMode());
      setCacheUserScope(response.user);
      setUser(response.user);
      localStorage.setItem('smart_attendance_user', JSON.stringify(response.user));
      return response.user;
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Invalid credentials or login failed';
      setError(msg);
      throw err;
    } finally {
      setIsLoading(false);
    }
  };

  const updateUser = (updatedFields) => {
    setUser((prev) => {
      if (!prev) return null;
      const updated = { ...prev, ...updatedFields };
      localStorage.setItem('smart_attendance_user', JSON.stringify(updated));
      return updated;
    });
  };

  const logout = (navigateFn) => {
    // 0. Immediately release any active camera streams or GPS watchers on logout.
    releaseAllActiveSensors();
    // 1. Mark as logging out and clear credentials + cache synchronously so no request can re-hydrate old scope
    setIsLoggingOut(true);
    clearQueryCache();
    setCacheUserScope(null);
    localStorage.removeItem('smart_attendance_user');
    localStorage.removeItem('smart_attendance_token');

    // 2. Call backend logout asynchronously without blocking local transition
    authService.logout().catch(() => {});

    // 3. Smooth transition to landing page directly with replace: true
    if (navigateFn) {
      navigateFn('/', { replace: true });
    } else {
      window.location.href = '/';
    }

    // 4. Clear React user state after navigation has initiated
    if (logoutTimerRef.current) clearTimeout(logoutTimerRef.current);
    logoutTimerRef.current = setTimeout(() => {
      setUser(null);
      setIsLoggingOut(false);
      logoutTimerRef.current = null;
    }, 850);
  };

  const clearError = () => setError(null);

  const authStatus = isLoading
    ? 'INITIALIZING'
    : isLoggingOut
    ? 'LOGGING_OUT'
    : user
    ? 'AUTHENTICATED'
    : 'UNAUTHENTICATED';

  return (
    <AuthContext.Provider
      value={{
        user,
        role: user ? user.role : null,
        isAuthenticated: !!user,
        isLoading,
        isLoggingOut,
        authStatus,
        error,
        login,
        logout,
        clearError,
        updateUser,
      }}
    >
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) {
    throw new Error('useAuth must be used within an AuthProvider');
  }
  return context;
};
