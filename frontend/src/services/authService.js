import { apiClient } from './apiClient';
import { normalizeCollegeEmail } from '../utils/emailValidation';

export const authService = {
  /**
   * Authenticates user with credentials against backend POST /api/auth/login.
   * Role and identity are strictly derived from the authenticated backend response.
   */
  async login(credentials) {
    const response = await apiClient.post('/api/auth/login', {
      email: normalizeCollegeEmail(credentials?.email),
      password: credentials?.password,
    });

    const token = response.accessToken || response.token;
    if (!token || !response.user?.role) {
      throw new Error('Authentication failed: invalid server response.');
    }

    localStorage.setItem('smart_attendance_token', token);

    const mustChange = response.mustChangePassword ?? response.user?.mustChangePassword ?? false;
    const userPayload = {
      ...response.user,
      mustChangePassword: mustChange,
    };

    return {
      user: userPayload,
      token,
    };
  },

  async getCurrentUser(options) {
    return await apiClient.get('/api/auth/me', undefined, options);
  },

  async logout() {
    try {
      await apiClient.post('/api/auth/logout');
    } catch {
      // ignore offline logout errors
    } finally {
      localStorage.removeItem('smart_attendance_token');
      localStorage.removeItem('smart_attendance_user');
    }
  },
};
