import { apiClient } from './apiClient';

export const departmentService = {
  async getDepartments() {
    try {
      const data = await apiClient.get('/api/departments');
      if (Array.isArray(data)) return data;
      return [];
    } catch {
      try {
        const fallback = await apiClient.get('/api/admin/departments');
        if (Array.isArray(fallback)) return fallback;
        return [];
      } catch {
        return [];
      }
    }
  },
};
