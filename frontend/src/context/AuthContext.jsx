import React, { createContext, useContext, useState, useEffect } from 'react';
import { authService } from '../services/authService';

const AuthContext = createContext(undefined);

export const AuthProvider = ({ children }) => {
  const [user, setUser] = useState(null);
  const [isLoading, setIsLoading] = useState(true);
  const [isLoggingOut, setIsLoggingOut] = useState(false);
  const [error, setError] = useState(null);

  useEffect(() => {
    let isMounted = true;

    const initializeAuth = async () => {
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
        const verifiedUser = await authService.getCurrentUser();
        if (isMounted && verifiedUser && verifiedUser.role) {
          setUser(verifiedUser);
          localStorage.setItem('smart_attendance_user', JSON.stringify(verifiedUser));
        } else if (isMounted) {
          localStorage.removeItem('smart_attendance_token');
          localStorage.removeItem('smart_attendance_user');
          setUser(null);
        }
      } catch {
        localStorage.removeItem('smart_attendance_token');
        localStorage.removeItem('smart_attendance_user');
        if (isMounted) {
          setUser(null);
        }
      } finally {
        if (isMounted) {
          setIsLoading(false);
        }
      }
    };

    initializeAuth();

    const handleStorageChange = (event) => {
      if (event.key === 'smart_attendance_token' || event.key === 'smart_attendance_user' || event.key === null) {
        initializeAuth();
      }
    };
    window.addEventListener('storage', handleStorageChange);

    return () => {
      isMounted = false;
      window.removeEventListener('storage', handleStorageChange);
    };
  }, []);

  const login = async (credentials) => {
    setIsLoading(true);
    setError(null);
    try {
      const response = await authService.login(credentials);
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
    // 1. Mark as logging out so ProtectedRoute does not redirect to /login
    setIsLoggingOut(true);

    // 2. Call backend logout asynchronously without blocking local transition
    authService.logout().catch(() => {});

    // 3. Smooth transition to landing page directly with replace: true
    if (navigateFn) {
      navigateFn('/', { replace: true });
    } else {
      window.location.href = '/';
    }

    // 4. Clear local user and session state after navigation has initiated
    setTimeout(() => {
      setUser(null);
      localStorage.removeItem('smart_attendance_user');
      setIsLoggingOut(false);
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
