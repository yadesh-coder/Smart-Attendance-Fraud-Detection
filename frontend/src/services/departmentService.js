import { apiClient } from './apiClient';

export const departmentService = {
  async getDepartments(options = {}) {
    try {
      const data = await apiClient.getCached('/api/departments', {
        staleTimeMs: apiClient.CACHE_TTL.DEPARTMENTS,
        forceRefresh: options.forceRefresh,
        signal: options.signal,
      });
      if (Array.isArray(data)) return data;
      return [];
    } catch {
      try {
        const fallback = await apiClient.getCached('/api/admin/departments', {
          staleTimeMs: apiClient.CACHE_TTL.DEPARTMENTS,
          forceRefresh: options.forceRefresh,
          signal: options.signal,
        });
        if (Array.isArray(fallback)) return fallback;
        return [];
      } catch {
        return [];
      }
    }
  },
};
